package us.stiffler.smoot.core

/** One side (forward or inverse) of a nonlinear unit definition. */
class FuncSide(
    val param: String?,
    val def: String?,
    val dimen: String?,
    val domainMin: Double? = null,
    val domainMax: Double? = null,
    val domainMinOpen: Boolean = false,
    val domainMaxOpen: Boolean = false,
)

/** A nonlinear unit: either a function with optional inverse, or a piecewise linear table. */
class UnitFunction(
    val name: String,
    val forward: FuncSide,
    val inverse: FuncSide,
    /** Table points as (location, value); null for a function. */
    val table: List<Pair<Double, Double>>? = null,
    val tableUnit: String? = null,
    val noError: Boolean = false,
)

/** A unit-list alias such as `time := year;day;hr;min;sec`. */
class UnitListAlias(val name: String, val definition: String)

/**
 * The units database, read from GNU units data files (definitions.units and the files it
 * includes). Reading follows units.c readunits(): comments, line continuation, the
 * `!locale`, `!var`, `!varnot`, `!set`, `!utf8`, `!include`, `!unitlist`, `!message`
 * and `!prompt` commands, prefixes, functions, tables and unit definitions.
 */
class Database private constructor() {
    internal val units = HashMap<String, String>(8192)
    internal val prefixes = HashMap<String, String>(256)
    private var maxPrefixLen = 0
    internal val functions = HashMap<String, UnitFunction>(1024)
    internal val aliases = LinkedHashMap<String, UnitListAlias>()

    /** Lines from `!message` commands, in order. */
    val messages = mutableListOf<String>()

    /** Problems found while reading data files (bad lines are skipped, as in C). */
    val loadErrors = mutableListOf<String>()

    /** Value of the last `!prompt` command (e.g. "(SI)"), or null. */
    var promptPrefix: String? = null
        private set

    val unitCount get() = units.size
    val prefixCount get() = prefixes.size
    val functionCount get() = functions.size

    /** Names of all units, functions and unit lists, for search and completion. */
    fun allNames(): Sequence<String> = units.keys.asSequence() + functions.keys.asSequence() + aliases.keys.asSequence()
    fun unitNames(): Set<String> = units.keys
    fun functionNames(): Set<String> = functions.keys
    fun aliasNames(): Set<String> = aliases.keys

    fun unitDefinition(name: String): String? = units[name]
    fun function(name: String): UnitFunction? = functions[name]
    fun alias(name: String): UnitListAlias? = aliases[name]

    // ---------------------------------------------------------------- loading

    private class LoadState(val env: MutableMap<String, String>, val locale: String, val utf8: Boolean)

    private fun readFile(name: String, opener: (String) -> String?, state: LoadState, depth: Int): Boolean {
        val text = opener(name)
        if (text == null) {
            loadErrors += "Unable to read units file '$name'"
            return false
        }
        var inLocale = false
        var wrongLocale = false
        var inUtf8 = false
        var inVar = false
        var wrongVar = false
        var ok = true
        fun err(msg: String) { ok = false; loadErrors += msg }

        val rawLines = text.split('\n')
        var idx = 0
        var lineNum = 0
        while (idx < rawLines.size) {
            // Join backslash-continued lines (fgetscont).
            val sb = StringBuilder(rawLines[idx].removeSuffix("\r"))
            idx++; lineNum++
            val startLine = lineNum
            while (sb.endsWith("\\") && idx < rawLines.size) {
                sb.setLength(sb.length - 1)
                sb.append(rawLines[idx].removeSuffix("\r"))
                idx++; lineNum++
            }
            var line = sb.toString()
            if (startLine == 1 && line.startsWith("\uFEFF")) line = " " + line.substring(1)
            val hash = line.indexOf('#')
            if (hash >= 0) line = line.substring(0, hash)
            line = replaceControlChars(line)
            line = replaceOperators(line)

            if (line.startsWith("!")) {
                val toks = Tokenizer(line, 1)
                val cmd = toks.next(" ")
                if (cmd == null) { err("error in units file '$name' line $startLine"); continue }
                when (cmd) {
                    "var", "varnot" -> {
                        val not = cmd == "varnot"
                        val varName = toks.next(" ")
                        val values = toks.rest()
                        when {
                            varName == null -> err("no variable name specified on line $startLine of '$name'")
                            values == null -> err("no value specified on line $startLine of '$name'")
                            inVar -> err("nested var statements not allowed, line $startLine of '$name'")
                            else -> {
                                inVar = true
                                val v = state.env[varName]
                                val check = if (v == null) 2 else if (values.split(' ').filter { it.isNotEmpty() }.contains(v)) 1 else 0
                                if (check == 2) {
                                    err("environment variable $varName not set at line $startLine of '$name'")
                                    wrongVar = true
                                } else if ((if (not) 1 else 0) xor check == 0) {
                                    wrongVar = true
                                }
                            }
                        }
                        continue
                    }
                    "endvar" -> {
                        if (!inVar) err("unmatched !endvar on line $startLine of '$name'")
                        wrongVar = false; inVar = false
                        continue
                    }
                    "locale" -> {
                        val loc = toks.next(" ")
                        when {
                            loc == null -> err("no locale specified on line $startLine of '$name'")
                            inLocale -> err("nested locales not allowed, line $startLine of '$name'")
                            else -> { inLocale = true; if (loc != state.locale) wrongLocale = true }
                        }
                        continue
                    }
                    "endlocale" -> {
                        if (!inLocale) err("unmatched !endlocale on line $startLine of '$name'")
                        wrongLocale = false; inLocale = false
                        continue
                    }
                    "utf8" -> {
                        if (inUtf8) err("nested utf8 not allowed, line $startLine of '$name'") else inUtf8 = true
                        continue
                    }
                    "endutf8" -> {
                        if (!inUtf8) err("unmatched !endutf8 on line $startLine of '$name'")
                        inUtf8 = false
                        continue
                    }
                }
                if (inUtf8 && !state.utf8) continue
                if (wrongLocale || wrongVar) continue
                when (cmd) {
                    "prompt" -> promptPrefix = toks.rest()
                    "message" -> messages += (toks.rest() ?: "")
                    "set" -> {
                        val varName = toks.next(" ")
                        val value = toks.next(" ")
                        when {
                            varName == null -> err("no variable name specified on line $startLine of '$name'")
                            value == null -> err("no value specified on line $startLine of '$name'")
                            else -> state.env.putIfAbsent(varName, value)
                        }
                    }
                    "unitlist" -> {
                        val (aname, adef) = splitLine(toks.rest() ?: "")
                        if (aname == null || adef == null) err("error in units file '$name' line $startLine")
                        else if (!newAlias(aname, adef, startLine, name)) ok = false
                    }
                    "include" -> {
                        if (depth > MAX_INCLUDE) {
                            err("max include depth of $MAX_INCLUDE exceeded in file '$name' line $startLine")
                        } else {
                            val inc = toks.next(" ")
                            if (inc == null) {
                                err("missing include filename on line $startLine of '$name'")
                            } else {
                                val path = if (inc.startsWith("/")) inc else name.substringBeforeLast('/', "").let { if (it.isEmpty()) inc else "$it/$inc" }
                                if (!readFile(path, opener, state, depth + 1)) ok = false
                            }
                        }
                    }
                    else -> err("error in units file '$name' line $startLine")
                }
                continue
            }
            if (inUtf8 && !state.utf8) continue
            if (wrongLocale || wrongVar) continue

            var (unitName, unitDef) = splitLine(line)
            if (unitName == null) continue
            if (unitName.startsWith("+")) {
                unitName = unitName.substring(1)
                if (unitName.isEmpty()) { err("expecting name of unit to redefine after '+' at line $startLine of '$name'"); continue }
            }
            if (unitName == "-") { err("expecting prefix name before '-' at line $startLine of '$name'"); continue }
            if (unitDef == null) { err("unit '$unitName' lacks a definition at line $startLine of '$name'"); continue }

            val good = when {
                unitName.endsWith("-") -> newPrefix(unitName.dropLast(1), unitDef, startLine, name)
                unitName.contains('[') -> newTable(unitName, unitDef, startLine, name)
                unitName.contains('(') -> newFunction(unitName, unitDef, startLine, name)
                else -> newUnit(unitName, unitDef, startLine, name, userUnit = false)
            }
            if (!good) ok = false
        }
        return ok
    }

    /** Minimal strtok(): successive calls split on any of the given delimiters. */
    private class Tokenizer(val s: String, var pos: Int) {
        fun next(delims: String): String? {
            while (pos < s.length && delims.indexOf(s[pos]) >= 0) pos++
            if (pos >= s.length) return null
            val start = pos
            while (pos < s.length && delims.indexOf(s[pos]) < 0) pos++
            val tok = s.substring(start, pos)
            if (pos < s.length) pos++ // skip the delimiter, as strtok overwrites it
            return tok
        }

        fun rest(): String? = if (pos >= s.length) null else s.substring(pos).also { pos = s.length }
    }

    /** splitline(): first space-delimited word, then the trimmed remainder (or null). */
    private fun splitLine(line: String): Pair<String?, String?> {
        val t = Tokenizer(line, 0)
        val first = t.next(" ") ?: return null to null
        val second = t.rest()?.trim(' ')?.ifEmpty { null }
        return first to second
    }

    private fun checkUnitName(name: String, line: Int, file: String): Boolean {
        val bad = name.firstOrNull { "~;+-*/|^)".indexOf(it) >= 0 }
        if (bad != null) { loadErrors += "unit '$name' in units file '$file' on line $line ignored.  It contains invalid character '$bad'"; return false }
        if (name.isNotEmpty() && name[0].isDigit()) { loadErrors += "unit '$name' in units file '$file' on line $line ignored.  It starts with a digit"; return false }
        if (name in BUILTINS) { loadErrors += "redefinition of built-in function '$name' in file '$file' on line $line ignored."; return false }
        return true
    }

    private fun newUnit(name: String, def: String, line: Int, file: String, userUnit: Boolean): Boolean {
        if ((name.startsWith("_") && !userUnit) || name.endsWith("_")) {
            loadErrors += "unit '$name' on line $line of '$file' ignored.  It starts or ends with '_'"; return false
        }
        if (".,23456789".indexOf(name.last()) >= 0 && !hasSubscript(name)) {
            loadErrors += "unit '$name' on line $line of '$file' ignored.  ${UnitsError.UNITEND.message}"; return false
        }
        if (!checkUnitName(name, line, file)) return false
        units[name] = def
        return true
    }

    private fun newPrefix(name: String, def: String, line: Int, file: String): Boolean {
        if (!checkUnitName(name, line, file)) return false
        prefixes[name] = def
        if (name.length > maxPrefixLen) maxPrefixLen = name.length
        return true
    }

    private fun newAlias(name: String, def: String, line: Int, file: String): Boolean {
        if (!def.contains(';')) { loadErrors += "unit list missing ';' on line $line of '$file'"; return false }
        aliases[name] = UnitListAlias(name, def)
        return true
    }

    private fun newTable(nameSpec: String, def: String, line: Int, file: String): Boolean {
        val open = nameSpec.indexOf('[')
        val name = nameSpec.substring(0, open)
        if (!checkUnitName(name, line, file)) return false
        val close = nameSpec.indexOf(']')
        if (close < 0) { loadErrors += "missing ']' in units file '$file' line $line"; return false }
        if (close != nameSpec.length - 1) { loadErrors += "unexpected characters after ']' in units file '$file' line $line"; return false }
        val tableUnit = nameSpec.substring(open + 1, close)
        var s = def
        var noError = false
        if (s.startsWith(NOERROR_KEYWORD)) { noError = true; s = s.substring(NOERROR_KEYWORD.length).trim(' ') }
        val points = ArrayList<Pair<Double, Double>>()
        var pos = 0
        while (true) {
            val loc = CNumbers.strtod(s, pos)
            val locEnd = loc?.end ?: pos
            if (loc == null || (locEnd < s.length && s.substring(locEnd).isNotBlankSpace() && s[locEnd] != ' ')) {
                if (s.substring(pos).isNotBlankSpace()) {
                    loadErrors += "cannot parse table definition $name at '${s.substring(pos).take(15)}' on line $line of '$file'"
                    return false
                }
                break
            }
            if (points.isNotEmpty() && loc.value <= points.last().first) {
                loadErrors += "points don't increase in units file '$file' line $line"; return false
            }
            var p = locEnd
            while (p < s.length && s[p] == ' ') p++
            val v = CNumbers.strtod(s, p)
            if (v == null) { loadErrors += "missing value after ${loc.value} in units file '$file' line $line"; return false }
            points += loc.value to v.value
            p = v.end
            while (p < s.length && (s[p] == ' ' || s[p] == ',')) p++
            pos = p
        }
        functions[name] = UnitFunction(name, FuncSide(null, null, null), FuncSide(null, null, null), points, tableUnit, noError)
        return true
    }

    private fun String.isNotBlankSpace() = any { it != ' ' }

    private fun newFunction(nameSpec: String, defIn: String, line: Int, file: String): Boolean {
        if (nameSpec.startsWith("(")) { loadErrors += "unit '$nameSpec' on line $line of '$file' ignored.  It starts with a '('"; return false }
        val open = nameSpec.indexOf('(')
        val close = nameSpec.indexOf(')')
        val name = nameSpec.substring(0, open)
        if (!checkUnitName(name, line, file)) return false
        if (close == open + 1) return copyFunction(name, defIn, line, file)
        if (close < 0 || close != nameSpec.length - 1) { loadErrors += "bad function definition of '$name' in '$file' line $line"; return false }
        val param = nameSpec.substring(open + 1, close)

        var def = defIn
        var fwdDim: String? = null
        var invDim: String? = null
        var dMin: Double? = null; var dMax: Double? = null
        var rMin: Double? = null; var rMax: Double? = null
        var dMinOpen = false; var dMaxOpen = false; var rMinOpen = false; var rMaxOpen = false
        var noError = false
        var looking = true
        while (looking) {
            looking = false
            for ((kw, delim, checkOpen) in FN_KEYWORDS) {
                if (!def.startsWith(kw)) continue
                looking = true
                def = def.substring(kw.length)
                if (kw == NOERROR_KEYWORD) { noError = true; continue }
                val pair = parsePair(def, delim, checkOpen, name, line, file) ?: return false
                def = pair.rest.trim(' ')
                when (kw) {
                    "units=" -> {
                        if (fwdDim != null || invDim != null) { loadErrors += "keyword '$kw' repeated in definition of '$name' on line $line of '$file'."; return false }
                        fwdDim = pair.first; invDim = pair.second
                    }
                    "domain=", "range=" -> {
                        val isDomain = kw == "domain="
                        if (if (isDomain) (dMin != null || dMax != null) else (rMin != null || rMax != null)) {
                            loadErrors += "keyword '$kw' repeated in definition of '$name' on line $line of '$file'."; return false
                        }
                        val lo = if (pair.first.isEmpty()) null else parseWhole(pair.first) ?: run { loadErrors += "malformed ${kw.dropLast(1)} in definition of '$name' in '$file' line $line"; return false }
                        val hi = if (pair.second.isNullOrEmpty()) null else parseWhole(pair.second) ?: run { loadErrors += "malformed ${kw.dropLast(1)} in definition of '$name' in '$file' line $line"; return false }
                        if (lo != null && hi != null && lo >= hi) { loadErrors += "second endpoint for ${kw.dropLast(1)} must be greater than the first in definition of '$name' in '$file' line $line"; return false }
                        if (isDomain) { dMin = lo; dMax = hi; dMinOpen = pair.firstOpen; dMaxOpen = pair.secondOpen }
                        else { rMin = lo; rMax = hi; rMinOpen = pair.firstOpen; rMaxOpen = pair.secondOpen }
                    }
                }
            }
        }
        if (def.isBlank()) { loadErrors += "function '$name' lacks a definition at line $line of '$file'"; return false }
        if (def.startsWith("[")) { loadErrors += "function '$name' missing keyword before '[' on line $line of '$file'"; return false }
        if (fwdDim == null && ((dMin != null && dMin != 0.0) || (dMax != null && dMax != 0.0))) { loadErrors += "function '$name' defined on line $line of '$file' has domain with no units."; return false }
        if (invDim == null && ((rMin != null && rMin != 0.0) || (rMax != null && rMax != 0.0))) { loadErrors += "function '$name' defined on line $line of '$file' has range with no units."; return false }

        val semi = def.indexOf(';')
        val fwdDef = (if (semi >= 0) def.substring(0, semi) else def).trim(' ')
        val invDef = if (semi >= 0) def.substring(semi + 1).trim(' ') else null
        functions[name] = UnitFunction(
            name,
            FuncSide(param, fwdDef, fwdDim, dMin, dMax, dMinOpen, dMaxOpen),
            FuncSide(if (invDef != null) name else null, invDef, invDim, rMin, rMax, rMinOpen, rMaxOpen),
            noError = noError,
        )
        return true
    }

    private fun parseWhole(s: String): Double? {
        val p = CNumbers.strtod(s) ?: return null
        return if (p.end == s.length) p.value else null
    }

    private class PairResult(val first: String, val second: String?, val firstOpen: Boolean, val secondOpen: Boolean, val rest: String)

    /** parsepair(): reads `[first<delim>second]`, or with checkOpen also `(` / `)` ends. */
    private fun parsePair(input: String, delim: Char, checkOpen: Boolean, name: String, line: Int, file: String): PairResult? {
        val start = input.indexOfFirst { it == '[' || (checkOpen && it == '(') }
        if (start < 0) { loadErrors += "expecting '[' in definition of '$name' in '$file' line $line"; return null }
        if (input.substring(0, start).isNotBlankSpace()) { loadErrors += "unexpected characters before '${input[start]}' in definition of '$name' in '$file' line $line"; return null }
        val end = input.indexOfFirst(start + 1) { it == ']' || (checkOpen && it == ')') }
        if (end < 0) { loadErrors += "expecting ']' in definition of '$name' in '$file' line $line"; return null }
        val inner = input.substring(start + 1, end)
        val mid = inner.indexOf(delim)
        val first = (if (mid >= 0) inner.substring(0, mid) else inner).trim(' ')
        val second = if (mid >= 0) inner.substring(mid + 1).trim(' ') else null
        return PairResult(first, second, input[start] == '(', input[end] == ')', input.substring(end + 1))
    }

    private inline fun String.indexOfFirst(from: Int, pred: (Char) -> Boolean): Int {
        for (i in from until length) if (pred(this[i])) return i
        return -1
    }

    private fun copyFunction(name: String, srcIn: String, line: Int, file: String): Boolean {
        var src = srcIn.trim(' ')
        if (src.endsWith("()")) src = src.dropLast(2)
        val f = functions[src]
        if (f == null) {
            loadErrors += "bad definition for '$name' in '$file' line $line, function '$src' not defined"
            return false
        }
        functions[name] = UnitFunction(name, f.forward, f.inverse, f.table, f.tableUnit, f.noError)
        return true
    }

    // ---------------------------------------------------------------- user variables

    /** Defines `_name = definition` at run time, as the interactive prompt allows. */
    fun defineVariable(name: String, definition: String): Boolean {
        if (!name.startsWith("_")) return false
        val ok = newUnit(name, definition, 0, "", userUnit = true)
        return ok
    }

    /** Removes a run-time variable defined with [defineVariable]. */
    fun removeVariable(name: String) {
        if (name.startsWith("_")) units.remove(name)
    }

    // ---------------------------------------------------------------- lookup

    /** Longest prefix that begins [s] (plookup). */
    internal fun prefixLookup(s: String): Pair<String, String>? {
        for (len in minOf(maxPrefixLen, s.length) downTo 1) {
            val p = s.substring(0, len)
            prefixes[p]?.let { return p to it }
        }
        return null
    }

    /**
     * lookupunit(): the definition of a unit name, trying English plurals and then a
     * prefix. A plural returns the singular *name*; a prefix returns "prefixdef rest".
     */
    fun lookupUnit(unit: String, prefixOk: Boolean = true): String? {
        units[unit]?.let { return it }
        if (unit.codePointCount(0, unit.length) > 2 && unit.endsWith("s")) {
            var copy = unit.dropLast(1)
            if (lookupUnit(copy, prefixOk) != null) return copy
            if (copy.length > 2 && copy.endsWith("e")) {
                copy = copy.dropLast(1)
                if (lookupUnit(copy, prefixOk) != null) return copy
            }
            if (copy.length > 2 && copy.endsWith("i")) {
                copy = copy.dropLast(1) + "y"
                if (lookupUnit(copy, prefixOk) != null) return copy
            }
        }
        if (prefixOk) {
            val (p, pdef) = prefixLookup(unit) ?: return null
            val rest = unit.substring(p.length)
            if (rest.isEmpty() || lookupUnit(rest, false) != null) return "$pdef $rest"
        }
        return null
    }

    // ---------------------------------------------------------------- reduction

    /** Name of the last unit that could not be reduced (C's `irreducible`). */
    private var irreducible: String? = null

    /** The parameter of the function being evaluated, visible to every nested parse (C globals). */
    internal var functionParameter: String? = null
    internal var parameterValue: Quantity? = null

    /** The previous result `_` for the definitions of variables that use it, set by [evaluate]. */
    private var lastUnit: Quantity? = null

    /** How many definitions are being reduced inside one another, as `_a = 1 m + _b` nests `_b`. */
    private var definitionDepth = 0

    /**
     * reduceproduct(): replaces each non-primitive name in the numerator (or denominator,
     * if [flip]) by its definition. Returns flag bits as in C.
     *
     * C says "Unit reduction error" for a loop through a sum or function (`_a = _a + 1 m`) and
     * for a missing `_`, which it can't lose once set. Here both are reported as what they are.
     */
    private fun reduceProduct(unit: Quantity, flip: Boolean): Int {
        val product = if (flip) unit.denominator else unit.numerator
        var didSomething = NOREDUCTION
        var itCount = 0
        var i = 0
        while (i < product.size) {
            while (true) {
                val name = product[i]
                if (name.isEmpty()) break
                if (++itCount > MAXPRODUCTREDUCTIONS) return CIRCULARDEF_FLAG
                val toAdd = lookupUnit(name, true)
                if (toAdd == null) {
                    if (irreducible == null) irreducible = name
                    return REDUCTIONERROR
                }
                if (toAdd.contains('!')) break
                didSomething = DIDREDUCTION
                product[i] = Quantity.NULLUNIT
                if (definitionDepth >= MAXDEFINITIONDEPTH) return CIRCULARDEF_FLAG
                definitionDepth++
                val newUnit = try {
                    Evaluator(this, toAdd, EvalContext(lastUnit = lastUnit)).parse()
                } catch (e: UnitsException) {
                    if (e.code == UnitsError.CIRCULARDEF) return CIRCULARDEF_FLAG
                    if (e.code == UnitsError.LASTUNSET) throw UnitsException(e.code)
                    return REDUCTIONERROR
                } finally {
                    definitionDepth--
                }
                try {
                    if (flip) unit.divide(newUnit) else unit.multiply(newUnit)
                } catch (e: UnitsException) {
                    return REDUCTIONERROR
                }
            }
            i++
        }
        return didSomething
    }

    /** reduceunit(): reduces numerator and denominator to primitive units. */
    private fun reduceUnit(unit: Quantity) {
        irreducible = null
        var ret = DIDREDUCTION
        while (ret and DIDREDUCTION != 0) {
            ret = reduceProduct(unit, false)
            if (ret and REDUCTIONERROR == 0) ret = ret or reduceProduct(unit, true)
            if (ret and REDUCTIONERROR != 0) {
                val name = irreducible
                throw if (name != null) UnitsException(UnitsError.UNKNOWNUNIT, unitName = name) else UnitsException(UnitsError.REDUCE)
            } else if (ret and CIRCULARDEF_FLAG != 0) {
                throw UnitsException(UnitsError.CIRCULARDEF)
            }
        }
    }

    /** completereduce(): reduces [unit] in place, then sorts and cancels it. */
    fun completeReduce(unit: Quantity) {
        reduceUnit(unit)
        unit.sortAndCancel()
    }

    /** Parses and fully reduces an expression; returns a new reduced quantity. */
    fun evaluate(expr: String, ctx: EvalContext = EvalContext()): Quantity {
        lastUnit = ctx.lastUnit
        try {
            val q = Evaluator(this, expr, ctx).parse()
            completeReduce(q)
            return q
        } finally {
            lastUnit = null
        }
    }

    /** True if [name] is defined as `!dimensionless` (radian, sr). */
    fun isDimless(name: String): Boolean = units[name] == NODIM

    private fun isPrimitive(name: String): Boolean = units[name]?.contains('!') == true

    /** compareproducts(): do two sorted, cancelled name lists match? */
    private fun compareProducts(one: List<String>, two: List<String>, skip: (String) -> Boolean): Boolean {
        var i = 0
        var j = 0
        while (i < one.size || j < two.size) {
            val oneBlank = i < one.size && (one[i].isEmpty() || skip(one[i]))
            val twoBlank = j < two.size && (two[j].isEmpty() || skip(two[j]))
            if (i >= one.size && !twoBlank) return false
            if (j >= two.size && !oneBlank) return false
            when {
                oneBlank -> i++
                twoBlank -> j++
                one[i] != two[j] -> return false
                else -> { i++; j++ }
            }
        }
        return true
    }

    /** Dimensions of two reduced quantities match (compareunits() == 0). */
    fun conformable(a: Quantity, b: Quantity, ignoreDimless: Boolean): Boolean {
        val skip: (String) -> Boolean = if (ignoreDimless) ::isDimless else { _ -> false }
        return compareProducts(a.numerator, b.numerator, skip) && compareProducts(a.denominator, b.denominator, skip)
    }

    /** Like [conformable] with a plain number, ignoring primitive units (ignore_primitive). */
    internal fun onlyPrimitive(a: Quantity): Boolean =
        compareProducts(a.numerator, emptyList(), ::isPrimitive) && compareProducts(a.denominator, emptyList(), ::isPrimitive)

    internal var evalDepth = 0

    companion object {
        const val NODIM = "!dimensionless"
        const val NOERROR_KEYWORD = "noerror "
        const val MAX_INCLUDE = 5
        private const val MAXPRODUCTREDUCTIONS = 1000
        private const val MAXDEFINITIONDEPTH = 100
        private const val DIDREDUCTION = 1
        private const val NOREDUCTION = 2
        private const val REDUCTIONERROR = 4
        private const val CIRCULARDEF_FLAG = 8
        val BUILTINS = setOf(
            "sin", "cos", "tan", "ln", "log", "exp", "acos", "atan", "asin", "sqrt", "cuberoot", "per",
            "sinh", "cosh", "tanh", "asinh", "atanh", "acosh",
        )
        private val FN_KEYWORDS = listOf(
            Triple("units=", ';', false),
            Triple("domain=", ',', true),
            Triple("range=", ',', true),
            Triple(NOERROR_KEYWORD, ' ', false),
        )

        /**
         * Loads a database. [opener] returns the text of a data file by path (null if missing);
         * includes are resolved relative to the including file. [locale] is matched against
         * `!locale` blocks (e.g. "en_US", "en_GB"); [env] supplies variables such as
         * UNITS_SYSTEM and UNITS_ENGLISH that `!var` blocks test.
         */
        fun load(
            mainFile: String,
            opener: (String) -> String?,
            locale: String = "en_US",
            env: Map<String, String> = emptyMap(),
            utf8: Boolean = true,
        ): Database {
            val db = Database()
            db.readFile(mainFile, opener, LoadState(env.toMutableMap(), locale, utf8), 0)
            return db
        }

        /**
         * Loads the copy of the GNU units data bundled in this library's resources.
         * [overrides] replaces bundled files by name, e.g. a freshly downloaded
         * "currency.units" (see [CurrencyUpdater]).
         */
        fun loadBundled(
            locale: String = "en_US",
            env: Map<String, String> = emptyMap(),
            overrides: Map<String, String> = emptyMap(),
        ): Database =
            load("definitions.units", { name -> overrides[name] ?: bundledFile(name) }, locale, env)

        /** Text of a data file bundled in this library (e.g. "currency.units"), or null. */
        fun bundledFile(name: String): String? =
            Database::class.java.getResourceAsStream("/us/stiffler/smoot/data/$name")?.use { it.readBytes().toString(Charsets.UTF_8) }

        /** hassubscript(): name ends in `_` followed by digits (or `.`/`,`). */
        fun hasSubscript(s: String): Boolean {
            var i = s.length - 1
            while (i > 0) {
                if ("0123456789.,".indexOf(s[i]) < 0) return false
                i--
                if (s[i] == '_') return true
            }
            return false
        }

        fun replaceControlChars(s: String): String =
            if (s.none { it.isISOControl() }) s else buildString { for (c in s) append(if (c.isISOControl()) ' ' else c) }

        private val OPERATOR_REPLACEMENTS = mapOf(
            '\u2012' to '-', '\u2013' to '-', '\u2212' to '-',
            '\u00D7' to '*', '\u2A09' to '*', '\u00B7' to '*', '\u22C5' to '*',
            '\u00F7' to '/', '\u2215' to '/', '\u2044' to '|',
        )

        /** replace_operators(): Unicode operator symbols to ASCII. */
        fun replaceOperators(s: String): String =
            if (s.none { it in OPERATOR_REPLACEMENTS }) s else buildString { for (c in s) append(OPERATOR_REPLACEMENTS[c] ?: c) }
    }
}
