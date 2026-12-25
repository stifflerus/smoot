package us.stiffler.smoot.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow

/** The result of one "You have / You want" query. */
data class Answer(
    val kind: Kind,
    /** Output text, formatted exactly as GNU units prints it at the chosen verbosity. */
    val text: String,
    /** For errors: character offset of the problem in the field named by [errorField], or -1. */
    val errorPosition: Int = -1,
    val errorField: Field? = null,
) {
    enum class Kind { CONVERSION, RECIPROCAL, DEFINITION, FUNCTION, UNIT_LIST, CONFORMABILITY_ERROR, ERROR, VARIABLE }
    enum class Field { HAVE, WANT }

    val isError get() = kind == Kind.ERROR || kind == Kind.CONFORMABILITY_ERROR
}

/** A unit found by [Units.conformable] or [Units.search]. */
data class SearchEntry(val name: String, val definition: String)

/** The units conformable with an expression, from [Units.compatible]. */
class Compatible(
    /** All of them, by name. */
    val entries: List<SearchEntry>,
    /** The names in [entries]. */
    val names: Set<String>,
    /** The best known ones, best first. Includes prefixed units such as `km`, which [entries] doesn't. */
    val everyday: List<String>,
)

/**
 * Units people convert to most, best known first within each kind of quantity. How often the
 * data files use a name is a poor guide here: it puts `oldpoint` before `mile`.
 */
internal val EVERYDAY_UNITS: List<String> = """
    m ft in cm mm km mile yd
    acre hectare
    liter gallon ml cup floz tbsp tsp pint quart
    kg lb g oz mg ton tonne stone
    s min hour day week month year ms
    mph kph knot
    tempC tempF K degC degF
    N lbf kgf
    J kJ cal kcal kWh btu eV
    W kW hp
    Pa kPa bar psi atm mmHg inHg
    degree radian percent ppm dozen
    A mA V mV ohm F uF C mAh
    Hz kHz MHz GHz rpm
    bit byte kB MB GB TB
    USD EUR GBP JPY CAD AUD CNY INR
""".split(Regex("\\s+")).filter(String::isNotEmpty)

/**
 * GNU units' conversion front end: the logic of units.c main() for a "You have" and
 * "You want" pair, including definitions, nonlinear units, unit lists and the
 * previous-result variable `_`.
 *
 * @param verbose 0 = compact (`-c`, numbers only), 1 = default, 2 = `-v` ("3 ft = 91.44 cm").
 * @param oneLine `-1`: omit the second (reciprocal) line of a conversion.
 * @param strict `-s`: no reciprocal conversions (e.g. Hz to s is a conformability error).
 * @param round `-r`: round the last unit of a unit list to a whole number.
 * @param format how numbers are written: general (default), scientific (`-e`), fixed decimals (`-o %.3f`)
 *   or engineering, which GNU units doesn't have.
 * @param precision `-d`: significant digits, or the number of decimals for [NumberFormat.FIXED].
 * @param showFactor `-S`: write several of a fraction as "3 * 1|2 cup" instead of "3|2 cup".
 *
 * GNU units' `-t` (terse) is `verbose = 0, oneLine = true, strict = true`.
 */
class Units(
    val db: Database,
    flags: ParserFlags = ParserFlags(),
    var precision: Int = 8,
    var verbose: Int = 1,
    var oneLine: Boolean = false,
    var strict: Boolean = false,
    var round: Boolean = false,
    var format: NumberFormat = NumberFormat.GENERAL,
    var showFactor: Boolean = false,
) {
    val context = EvalContext(flags)

    /**
     * Converts [haveIn] to [wantIn] (blank [wantIn] shows the definition).
     *
     * With [commit] (the default) this is a submitted query: a success becomes the previous
     * result `_` and `_name = expr` defines a variable. Without it the query is a preview
     * (e.g. while typing) that changes no state.
     */
    fun convert(haveIn: String, wantIn: String = "", commit: Boolean = true): Answer {
        if (commit) return convertImpl(haveIn, wantIn, true)
        val saved = context.lastUnit
        try {
            return convertImpl(haveIn, wantIn, false)
        } finally {
            context.lastUnit = saved
        }
    }

    private fun convertImpl(haveIn: String, wantIn: String, commit: Boolean): Answer {
        val have = clean(haveIn)
        val want = clean(wantIn)
        val out = StringBuilder()

        // _name = expression, or _name := expression for its present value (interactive variable definition)
        val equals = have.indexOf('=')
        if (equals >= 0 && have.getOrNull(equals + 1) != '=' && have.getOrNull(equals - 1)?.let { it in "<>" } != true) {
            val present = have.getOrNull(equals - 1) == ':'
            val name = have.substring(0, if (present) equals - 1 else equals).trim(' ')
            val text = have.substring(equals + 1).trim(' ')
            val q = processUnitValue(text, out, Answer.Field.HAVE) ?: return lastError!!
            val value = if (present) asExpression(q) else text
            redefinitionError(name, value)?.let { return it }
            if (!commit) return Answer(Answer.Kind.VARIABLE, "$name = $value")
            return if (name.startsWith("_") && db.defineVariable(name, value)) Answer(Answer.Kind.VARIABLE, "$name = $value")
            else Answer(Answer.Kind.ERROR, "Invalid variable name: $name", 0, Answer.Field.HAVE)
        }

        db.function(have)?.let { showFuncDefinition(it, false, out); return Answer(Answer.Kind.DEFINITION, out.finish()) }
        if (have.startsWith("~")) {
            db.function(have.substring(1).trim(' '))?.let { showFuncDefinition(it, true, out); return Answer(Answer.Kind.DEFINITION, out.finish()) }
        }
        db.alias(have)?.let {
            out.append(defText).append("unit list, ").append(tight(it.definition)).append('\n')
            return Answer(Answer.Kind.DEFINITION, out.finish())
        }

        val haveQ = processUnitValue(have, out, Answer.Field.HAVE) ?: return lastError!!

        if (want.isEmpty()) {
            showDefinition(have, haveQ, out)
            context.lastUnit = haveQ
            return Answer(Answer.Kind.DEFINITION, out.finish())
        }

        var wantStr = want
        db.alias(wantStr)?.let { a ->
            if (!checkUnitList(a.definition, null)) return Answer(Answer.Kind.ERROR, "Unit list definition contains errors.", -1, Answer.Field.WANT)
            wantStr = a.definition
        }

        db.function(wantStr)?.let { f ->
            val r = showFunc(have, haveQ, f, out)
            if (r != null) context.lastUnit = r
            return Answer(if (r != null) Answer.Kind.FUNCTION else Answer.Kind.ERROR, out.finish(), -1, if (r != null) null else Answer.Field.WANT)
        }

        if (wantStr.contains(';')) {
            if (!checkUnitList(wantStr, out)) return Answer(Answer.Kind.ERROR, out.finish(), -1, Answer.Field.WANT)
            val ok = showUnitList(have, haveQ, wantStr, out)
            if (ok) context.lastUnit = haveQ
            return Answer(if (ok) Answer.Kind.UNIT_LIST else Answer.Kind.CONFORMABILITY_ERROR, out.finish())
        }

        val wantQ = processUnitValue(wantStr, out, Answer.Field.WANT) ?: return lastError!!
        val kind = showAnswer(have, haveQ, wantStr, wantQ, out)
        if (kind != Answer.Kind.CONFORMABILITY_ERROR) context.lastUnit = haveQ
        return Answer(kind, out.finish())
    }

    // ------------------------------------------------------------ run-time variables

    /**
     * Why `_name = expression` would be refused, in GNU units' words, or null if it is fine.
     * [name] includes the leading underscore.
     */
    fun variableError(name: String, expression: String): String? {
        val valid = name.length > 1 && name.startsWith("_") && !name.endsWith("_") &&
            name.none { it.isWhitespace() || it in INVALID_NAME_CHARS } &&
            (".,23456789".indexOf(name.last()) < 0 || Database.hasSubscript(name))
        if (!valid) return "Invalid variable name: $name"
        return variableValueError(name, expression)
    }

    /** The part of [variableError] about [expression]; [name] may be invalid or unfinished. */
    fun variableValueError(name: String, expression: String): String? {
        if (expression.isBlank()) return "No value"
        val value = clean(expression)
        return (if (processUnitValue(value, StringBuilder(), Answer.Field.HAVE) == null) lastError else redefinitionError(name, value))?.text
    }

    /**
     * Why the variable [name] can't change to [value], itself a valid expression: with the old
     * value gone, it may be defined in terms of itself. That is the only way it can fail, however
     * the loop shows up in the reduction. Leaves the old value in place. A new variable needs no
     * such check, since a value that leads back to it has an unknown unit.
     */
    private fun redefinitionError(name: String, value: String): Answer? {
        if (!name.startsWith("_")) return null
        val old = db.unitDefinition(name) ?: return null
        db.defineVariable(name, value)
        try {
            db.evaluate(name, context)
            return null
        } catch (e: UnitsException) {
            return Answer(Answer.Kind.ERROR, UnitsError.CIRCULARDEF.message, -1, Answer.Field.HAVE)
        } finally {
            db.defineVariable(name, old)
        }
    }

    /**
     * Defines the run-time variable [name] (with its underscore) as the text [expression],
     * like `_name = expression` at GNU units' prompt: the text is evaluated anew on each use.
     * Returns the reason it was refused, or null.
     */
    fun defineVariable(name: String, expression: String): String? {
        variableError(name, expression)?.let { return it }
        return if (db.defineVariable(name, clean(expression))) null else "Invalid variable name: $name"
    }

    /** Defines a variable saved earlier without checking its expression, which may refer to others. */
    fun restoreVariable(name: String, expression: String): Boolean = db.defineVariable(name, clean(expression))

    /**
     * What [expression] comes to at present, as text without variables (e.g. "2.7432 m" for `3 _a`),
     * or null if it is invalid. Saving it as a variable is `_name := expression` at GNU units' prompt.
     */
    fun presentValue(expression: String): String? =
        processUnitValue(clean(expression), StringBuilder(), Answer.Field.HAVE)?.let(::asExpression)

    /** [q] as text that evaluates to exactly the same quantity, e.g. "9.80665 m / s^2". */
    internal fun asExpression(q: Quantity): String {
        fun product(names: List<String>) = names.filter { it.isNotEmpty() }.groupingBy { it }.eachCount()
            .entries.joinToString("") { (name, n) -> if (n > 1) " $name^$n" else " $name" }
        val denominator = product(q.denominator)
        return q.factor.toString().removeSuffix(".0") + product(q.numerator) + if (denominator.isEmpty()) "" else " /$denominator"
    }

    fun removeVariable(name: String) = db.removeVariable(name)

    /**
     * The previous result `_` as an expression that evaluates to it (e.g. "0.9144 m"), or
     * null if unset. Setting it evaluates the text; a text that fails leaves `_` unset.
     */
    var previous: String?
        get() = context.lastUnit?.let(::asExpression)
        set(value) {
            context.lastUnit = value?.let { try { db.evaluate(it, EvalContext(context.flags)) } catch (e: UnitsException) { null } }
        }

    /**
     * Every unit, function and unit list with the quantity it measures. Evaluating the ~7,000
     * names takes a while on a phone, so it is done once, on the first [conformable] call.
     * Run-time variables are left to [compatible], since they are defined and removed at any time.
     */
    private val measured: List<Pair<SearchEntry, Quantity>> by lazy {
        val list = ArrayList<Pair<SearchEntry, Quantity>>()
        fun add(name: String, unitExpr: String?, def: String) {
            if (unitExpr == null) return
            val q = try { db.evaluate(unitExpr, context) } catch (e: UnitsException) { return }
            list += SearchEntry(name, if (def.contains('!')) "<primitive unit>" else def) to q
        }
        for ((name, def) in db.units) if (!name.startsWith("_")) add(name, name, def)
        for ((name, f) in db.functions) {
            if (f.table != null) add(name, f.tableUnit, "<piecewise linear>") else add(name, f.inverse.params[0].dimen, "<nonlinear>")
        }
        for ((name, a) in db.aliases) add(name, a.definition.substringBefore(';'), a.definition)
        list.sortBy { it.first.name }
        list
    }

    /**
     * Units conformable with [haveIn], like typing `?` at the "You want" prompt.
     * Returns null if [haveIn] is not a valid unit expression.
     */
    fun conformable(haveIn: String): List<SearchEntry>? = compatible(haveIn)?.entries

    /** [conformable] with the everyday units among them picked out, for suggestions. */
    fun compatible(haveIn: String): Compatible? {
        val have = processUnitValue(clean(haveIn), StringBuilder(), Answer.Field.HAVE) ?: return null
        val variables = db.units.filterKeys { it.startsWith("_") }.mapNotNull { (name, def) ->
            try { SearchEntry(name, def) to db.evaluate(name, context) } catch (e: UnitsException) { null }
        }
        val entries = (variables + measured).filter { (_, q) -> db.conformable(have, q, ignoreDimless = true) }.map { it.first }
        val names = entries.mapTo(HashSet()) { it.name }
        val everyday = EVERYDAY_UNITS.filter { name ->
            name in names || name !in db.functions && try {
                db.conformable(have, db.evaluate(name, context), ignoreDimless = true)
            } catch (e: UnitsException) { false }
        }
        return Compatible(entries, names, everyday)
    }

    /** Unit, function and unit-list names containing [text], like the `search` command. */
    fun search(text: String): List<SearchEntry> {
        val list = ArrayList<SearchEntry>()
        for ((name, def) in db.units) if (name.contains(text)) list += SearchEntry(name, if (def.contains('!')) "<primitive unit>" else def)
        for ((name, f) in db.functions) if (name.contains(text)) list += SearchEntry(name, if (f.table != null) "<piecewise linear>" else "<nonlinear>")
        for ((name, a) in db.aliases) if (name.contains(text)) list += SearchEntry(name, a.definition)
        list.sortBy { it.name }
        return list
    }

    /** Reduced form of a unit expression, e.g. "1 kg m / s^2", or null if invalid. */
    fun reducedForm(expr: String): String? =
        processUnitValue(clean(expr), StringBuilder(), Answer.Field.HAVE)?.let { unitString(it) }

    /** What the parameters of [f] accept, a line for each, such as "defined for x >= -459.67". */
    internal fun parameterNotes(f: UnitFunction): List<String> {
        return f.forward.params.flatMap { p -> StringBuilder().also { showParameter(p, it) }.lines().map(String::trim).filter(String::isNotEmpty) }
    }

    /**
     * What is right and wrong with [unit] while it is being entered, in place of [editing] if that
     * is being changed. Leaves the database as it is.
     */
    fun checkCustom(unit: CustomUnit, editing: CustomUnit? = null): CustomCheck = CustomChecker(this, unit, editing).check()

    /** The other custom units that use [unit], for a warning before it is deleted or renamed. */
    fun usersOf(unit: CustomUnit) = CustomUsers(db.customUnitsUsing(unit.key), db.meaningWithoutCustom(unit) != null)

    /** [list] with the largest unit first, as a unit list needs it. What can't be compared goes last. */
    fun largestFirst(list: List<String>): List<String> = list.sortedByDescending {
        try { abs(db.evaluate(clean(it), EvalContext(context.flags)).factor) } catch (e: UnitsException) { Double.NEGATIVE_INFINITY }
    }

    /** Runs [block] with the wording of examples, whatever is set for results. */
    internal fun <T> withStyle(block: Units.() -> T): T {
        val saved = Triple(verbose, oneLine, round)
        verbose = 2; oneLine = true; round = false
        return try { block() } finally { verbose = saved.first; oneLine = saved.second; round = saved.third }
    }

    // ------------------------------------------------------------------ helpers

    /** C's deftext: compact output (`-c`, `-t`) leaves out the "Definition: " label. */
    private val defText get() = if (verbose > 0) DEFTEXT else ""

    internal fun fmt(v: Double) = CNumbers.format(v, format, precision)

    private fun StringBuilder.finish() = toString().trimEnd('\n')

    private fun clean(s: String) = Database.replaceOperators(Database.replaceControlChars(s)).trim(' ')

    private fun tight(s: String) = s.replace(Regex(" {2,}"), " ")

    private var lastError: Answer? = null

    /** processunit(): parse and reduce, formatting errors as C does with NOPOINT. */
    private fun processUnitValue(s: String, out: StringBuilder, field: Answer.Field): Quantity? {
        if (s.contains(';')) {
            lastError = Answer(Answer.Kind.ERROR, "Unit list not allowed", -1, field)
            return null
        }
        return try {
            db.evaluate(s, context)
        } catch (e: UnitsException) {
            val msg = if (e.duringParse) "Error in '$s': ${e.describe()}" else e.describe()
            out.append(msg).append('\n')
            lastError = Answer(Answer.Kind.ERROR, out.finish(), if (e.duringParse) e.position else -1, field)
            null
        }
    }

    /** showunit() / buildunitstr(): "factor name^n ... / name^n ..." for a reduced quantity. */
    fun unitString(q: Quantity): String {
        val sb = StringBuilder(fmt(q.factor))
        fun product(list: List<String>, isDen: Boolean) {
            var counter = 1
            var slash = false
            for (i in list.indices) {
                val name = list[i]
                if (i > 0 && name.isNotEmpty() && name == list[i - 1]) {
                    counter++
                } else {
                    if (counter > 1) sb.append('^').append(counter)
                    if (name.isNotEmpty()) {
                        if (isDen && !slash) { sb.append(" /"); slash = true }
                        sb.append(' ').append(name)
                    }
                    counter = 1
                }
            }
            if (counter > 1) sb.append('^').append(counter)
        }
        product(q.numerator, false)
        product(q.denominator, true)
        return sb.toString()
    }

    /** strwcmp() == 0: are the texts equal apart from spaces? Like C, spaces only at the end of one do count. */
    private fun sameButSpaces(a: String, b: String): Boolean {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            while (i < a.length && a[i] == ' ') i++
            while (j < b.length && b[j] == ' ') j++
            if (a.getOrNull(i) != b.getOrNull(j) || i >= a.length) break
            i++
            j++
        }
        return a.getOrNull(i) == b.getOrNull(j)
    }

    private fun showDefinition(unitStr: String, q: Quantity, out: StringBuilder) {
        out.append(defText)
        val show = unitString(q)
        var buf = ""
        var s: String? = unitStr
        while (true) {
            s = db.lookupUnit(s!!, true)
            if (s == null || s.all { it in DIGITS } || s.contains('!')) break
            buf = tight(s)
            out.append(buf)
            if (!sameButSpaces(buf, show)) out.append(" = ")
        }
        // A definition that differs from the reduced form only in its spaces isn't repeated.
        if (!sameButSpaces(buf, show)) out.append(show)
        out.append('\n')
    }

    private fun showFunctionSide(f: FuncSide, out: StringBuilder) {
        if (f.def == null) { out.append(" is undefined"); return }
        out.append(f.params.joinToString(",", "(", ")") { it.name }).append(" = ").append(f.def)
        for (p in f.params) showParameter(p, out)
        out.append('\n')
    }

    /** The line with a parameter's units and domain, if it has either. */
    private fun showParameter(p: FuncParam, out: StringBuilder) {
        val dimen = p.dimen
        var notDimless = false
        var dimFactor = 1.0
        if (dimen != null) {
            // C: not_dimensionless = unit2num(&unit); unit.factor is read afterwards either way.
            var r: Quantity? = null
            try {
                r = Evaluator(db, dimen, context).parse()
                Evaluator.unit2num(db, r)
            } catch (_: UnitsException) {
                notDimless = true
            }
            dimFactor = r?.factor ?: 1.0
        }
        val pad = " ".repeat(defText.length)
        fun dimSuffix() {
            if (dimen == null || !(notDimless || dimFactor != 1.0)) return
            if (dimen.isNotEmpty() && dimen[0] in DIGITS) out.append(" *")
            out.append(' ').append(dimen)
        }
        val d = p.domain
        if (d.min.isFinite() || d.max.isFinite()) {
            out.append('\n').append(pad).append("defined for ")
            if (d.min.isFinite() && d.max.isFinite()) {
                out.append(fmt(d.min))
                dimSuffix()
                out.append(if (d.minOpen) " < " else " <= ")
            }
            out.append(p.name)
            if (d.max.isFinite()) {
                out.append(if (d.maxOpen) " < " else " <= ").append(fmt(d.max))
            } else {
                out.append(if (d.minOpen) " > " else " >= ").append(fmt(d.min))
            }
            dimSuffix()
            if (dimen == null) out.append(" (any units)")
        } else if (dimen != null) {
            out.append('\n').append(pad)
            if (notDimless) out.append(p.name).append(" has units ").append(dimen)
            else out.append(p.name).append(" is dimensionless")
        }
    }

    private fun showFuncDefinition(f: UnitFunction, inverse: Boolean, out: StringBuilder) {
        val table = f.table
        if (table != null) {
            out.append(defText).append("interpolated table with points\n")
            val tu = f.tableUnit ?: ""
            val star = if (tu.isNotEmpty() && tu[0] in DIGITS) " *" else ""
            val indent = if (verbose > 0) "\t\t    " else ""
            if (inverse) {
                val reverse = table.first().second > table.last().second
                for (i in table.indices) {
                    val (loc, v) = table[if (reverse) table.size - 1 - i else i]
                    out.append(indent).append('~').append(f.name).append('(').append(fmt(v)).append(star).append(' ').append(tu)
                        .append(") = ").append(fmt(loc)).append('\n')
                }
            } else {
                for ((loc, v) in table) {
                    out.append(indent).append(f.name).append('(').append(fmt(loc)).append(") = ").append(fmt(v)).append(star).append(' ').append(tu).append('\n')
                }
            }
        } else {
            out.append(defText).append(if (inverse) "~" else "").append(f.name)
            showFunctionSide(if (inverse) f.inverse else f.forward, out)
        }
    }

    /** showfunc(): converts to a nonlinear unit by applying its inverse. Returns the result or null. */
    private fun showFunc(haveStr: String, have: Quantity, f: UnitFunction, out: StringBuilder): Quantity? {
        // C clobbers 'have' here; the clobbered value is what error messages and '_' show.
        val result = have.copy()
        try {
            Evaluator.evalFunc(db, context, listOf(result), f, inverse = true)
            db.completeReduce(result)
        } catch (e: UnitsException) {
            when (e.code) {
                UnitsError.BADFUNCARG -> {
                    out.append("conformability error")
                    var dimen = if (f.table != null) f.tableUnit else f.inverse.params[0].dimen
                    if (dimen == null) out.append('\n')
                    else {
                        if (dimen.isBlank()) dimen = "1"
                        out.append(": conversion requires dimensions of '").append(dimen).append("'\n")
                        when (verbose) { 2 -> out.append('\t').append(haveStr).append(" = "); 1 -> out.append('\t') }
                        out.append(unitString(result))
                        when (verbose) { 2 -> out.append("\n\t").append(dimen).append(" = "); 1 -> out.append("\n\t"); else -> out.append('\n') }
                        val w = try { db.evaluate(dimen, context) } catch (_: UnitsException) { Quantity() }
                        out.append(unitString(w)).append('\n')
                    }
                }
                UnitsError.NOTINDOMAIN -> out.append("Value '").append(haveStr).append("' is not in the function's range\n")
                UnitsError.NOINVERSE -> out.append("Inverse of the function '").append(f.name).append("' is not defined\n")
                else -> out.append("Function evaluation error (bad function definition)\n")
            }
            return null
        }
        when (verbose) { 2 -> out.append('\t').append(haveStr).append(" = ").append(f.name).append('('); 1 -> out.append('\t') }
        out.append(unitString(result))
        if (verbose == 2) out.append(')')
        out.append('\n')
        return result
    }

    private fun showConformabilityErr(haveStr: String, have: Quantity, wantStr: String, want: Quantity, out: StringBuilder, verb: Int = verbose) {
        out.append("conformability error\n")
        when (verb) { 2 -> out.append('\t').append(haveStr).append(" = "); 1 -> out.append('\t') }
        out.append(unitString(have))
        when (verb) { 2 -> out.append("\n\t").append(wantStr).append(" = "); 1 -> out.append("\n\t"); else -> out.append('\n') }
        out.append(unitString(want)).append('\n')
    }

    /** displays_as(): does [value] print as [reference]? Second: output has non-digit chars. */
    private fun displaysAs(reference: Double, value: Double): Pair<Boolean, Boolean> {
        if (!value.isFinite()) return false to true
        val s = fmt(value)
        val nonDigits = s.any { it !in '0'..'9' }
        val back = CNumbers.strtod(s)?.value ?: 0.0
        return (back == reference) to nonDigits
    }

    private fun isFract(unitStr: String): Boolean {
        var i = 0
        while (i < unitStr.length && unitStr[i].isDigit()) i++
        if (i < unitStr.length && unitStr[i] == '|') {
            val rest = unitStr.substring(i + 1)
            val d = CNumbers.strtod(rest)?.end ?: 0
            var l = 0
            while (l < rest.length && rest[l] == ' ') l++
            if (l < rest.length && (rest[l] == '+' || rest[l] == '-')) l++
            val ds = l
            while (l < rest.length && rest[l].isDigit()) l++
            val longEnd = if (l == ds) 0 else l
            return d == longEnd
        }
        return false
    }

    /** showunitname(): prints value and unit with the punctuation GNU units uses. */
    private fun showUnitName(value: Double, unitStr: String, printNum: Boolean, out: StringBuilder) {
        val (isOne, hasNonDigits) = displaysAs(1.0, value)
        val startsDecimal = unitStr.isNotEmpty() && unitStr[0] in DIGITS
        if (printNum && !(isOne && startsDecimal)) out.append(fmt(value))
        when {
            unitStr.any { it == '+' || it == '-' } -> out.append(" (").append(unitStr).append(')')
            printNum && !showFactor && unitStr.startsWith("1|") && isFract(unitStr) && !isOne && !hasNonDigits -> out.append(unitStr.substring(1))
            isOne && startsDecimal -> out.append(unitStr)
            startsDecimal -> out.append(" * ").append(unitStr)
            else -> out.append(' ').append(unitStr)
        }
    }

    /** showanswer(): the conversion factors, a reciprocal conversion, or a conformability error. */
    private fun showAnswer(haveStr: String, haveIn: Quantity, wantStr: String, want: Quantity, out: StringBuilder): Answer.Kind {
        var have = haveIn
        var rec = false
        if (!db.conformable(have, want, ignoreDimless = true)) {
            val inv = have.copy().apply { invert() }
            if (strict || !db.conformable(inv, want, ignoreDimless = true)) {
                showConformabilityErr(haveStr, have, wantStr, want, out)
                return Answer.Kind.CONFORMABILITY_ERROR
            }
            if (verbose > 0) out.append('\t')
            out.append("reciprocal conversion\n")
            have = inv
            rec = true
        }
        var left = ""
        var right = ""
        if (verbose == 2 && rec) {
            if (haveStr.contains('/')) { left = "1 / ("; right = ")" } else left = "1 / "
        }
        when (verbose) {
            2 -> out.append('\t').append(left).append(haveStr).append(right).append(" = ")
            1 -> out.append("\t* ")
        }
        if (verbose == 2) showUnitName(have.factor / want.factor, wantStr, true, out)
        else out.append(fmt(have.factor / want.factor))
        if (oneLine) {
            out.append('\n')
            return if (rec) Answer.Kind.RECIPROCAL else Answer.Kind.CONVERSION
        }
        when (verbose) {
            2 -> out.append("\n\t").append(left).append(haveStr).append(right).append(" = (1 / ")
            1 -> out.append("\n\t/ ")
            else -> out.append('\n')
        }
        out.append(fmt(want.factor / have.factor))
        if (verbose == 2) { out.append(')'); showUnitName(0.0, wantStr, false, out) }
        out.append('\n')
        return if (rec) Answer.Kind.RECIPROCAL else Answer.Kind.CONVERSION
    }

    /** checkunitlist(): every entry parses and all are conformable. Errors go to [out] if given. */
    private fun checkUnitList(list: String, out: StringBuilder?): Boolean {
        val parts = list.split(';')
        var first: Quantity? = null
        var firstStr = ""
        for ((i, raw) in parts.withIndex()) {
            if (raw.isBlank()) {
                if (i == parts.size - 1) return true
                out?.append("Error: blank unit not allowed\n")
                return false
            }
            val q = try {
                db.evaluate(raw, context)
            } catch (e: UnitsException) {
                if (out != null) {
                    out.append(if (e.duringParse) "Error in '$raw': ${e.describe()}" else e.describe()).append('\n')
                    out.append("Error in unit list entry: ").append(raw).append('\n')
                }
                return false
            }
            if (out == null && !db.onlyPrimitive(q)) return false
            if (first == null) { first = q; firstStr = raw.trim(' ') }
            else if (!db.conformable(first, q, ignoreDimless = true)) {
                if (out != null) showConformabilityErr(firstStr, first, raw.trim(' '), q, out, 2)
                return false
            }
        }
        return true
    }

    private fun getSigDigits(original: Double, remainder: Double, base: Int): Int {
        val maxDigits = if (base == 2) 53.0 else 53 * log10(2.0)
        if (original == 0.0) return floor(maxDigits).toInt()
        if (remainder == 0.0) return 0
        val lg = if (base == 2) log2(abs(original / remainder)) else log10(abs(original / remainder))
        return maxOf(floor(maxDigits - lg).toInt(), 0)
    }

    private fun roundDigits(value: Double, digitsIn: Int, base: Int): Double {
        if (digitsIn == 0) return 0.0
        var digits = digitsIn
        if (value != 0.0) digits -= ceil(if (base == 2) log2(abs(value)) else log10(abs(value))).toInt()
        val mult = base.toDouble().pow(digits)
        return CNumbers.cRound(value * mult) / mult
    }

    /** showunitlist(): expresses [have] as a sum of the units in a ';' list. */
    private fun showUnitList(haveStr: String, have: Quantity, wantList: String, out: StringBuilder): Boolean {
        var remainder = abs(have.factor)
        val sign = if (have.factor < 0) '-' else '+'
        var lastUnitStr = ""
        var first = true
        var valueShown = false
        var roundDir = 0.0
        // When rounding, a final ';' doesn't repeat the last unit: "in;" rounds to whole inches.
        val parts = (if (round) wantList.removeSuffix(";") else wantList).split(';').map { it.trim(' ') }
        var idx = 0
        while (idx < parts.size) {
            var wantStr = parts[idx]
            val hasNext = idx < parts.size - 1
            if (wantStr.isEmpty()) wantStr = lastUnitStr
            val want = try {
                db.evaluate(wantStr, context)
            } catch (e: UnitsException) {
                out.append(if (e.duringParse) "Error in '$wantStr': ${e.describe()}" else e.describe()).append('\n')
                return false
            }
            if (first) {
                if (!db.conformable(have, want, ignoreDimless = true)) {
                    showConformabilityErr(haveStr, have, wantStr, want, out)
                    return false
                }
                if (round) {
                    val lastFactor = if (parts.size == 1) want.factor else try {
                        db.evaluate(parts.last(), context).factor
                    } catch (e: UnitsException) {
                        return false // not reached: checkUnitList() evaluated every entry
                    }
                    val exact = remainder
                    remainder = CNumbers.cRound(remainder / lastFactor) * lastFactor
                    roundDir = remainder - exact
                }
                when (verbose) { 2 -> out.append('\t').append(haveStr.trim(' ')).append(" = "); 1 -> out.append('\t') }
            }
            val sigDigits = getSigDigits(have.factor, remainder, 10)
            if (sigDigits == 0) break
            remainder = roundDigits(remainder, getSigDigits(have.factor, remainder, 2), 2)
            var value: Double
            if (hasNext) {
                val x = remainder / want.factor
                value = if (x < 0) -floor(-x) else floor(x)
                remainder = want.factor * (x - value)
            } else {
                value = remainder / want.factor
            }
            if (hasNext) {
                val roundedNext = roundDigits(remainder / want.factor, getSigDigits(have.factor, remainder / want.factor, 10), 10)
                if (displaysAs(1.0, roundedNext).first) { value++; remainder = 0.0 }
            }
            value = roundDigits(value, sigDigits, 10)
            if (!hasNext && displaysAs(0.0, value).first) value = 0.0
            if (verbose == 0) {
                if (!first) out.append(';')
                out.append(fmt(value))
                valueShown = true
            } else if (value != 0.0) {
                if (valueShown) out.append(' ').append(sign).append(' ')
                else if (sign == '-') out.append('-')
                showUnitName(value, wantStr, true, out)
                if (sigDigits <= floor(log10(value)) + 1) out.append(" (at 15-digit precision limit)")
                valueShown = true
            }
            lastUnitStr = wantStr
            first = false
            idx++
        }
        if (!valueShown) {
            // Everything rounded to zero before the first unit. GNU units crashes here (2.23 to 2.27).
            if (lastUnitStr.isEmpty()) lastUnitStr = parts.last()
            if (verbose == 0) {
                out.append('0')
            } else {
                out.append("0 ")
                if (lastUnitStr[0] in DIGITS) out.append("* ")
                out.append(lastUnitStr)
            }
        }
        if (roundDir != 0.0) {
            if (verbose == 0) out.append(';').append(if (roundDir > 0) '-' else '+')
            else out.append(" (rounded ").append(if (roundDir > 0) "up" else "down").append(" to nearest ").append(lastUnitStr).append(") ")
        }
        out.append('\n')
        return true
    }

    companion object {
        const val DEFTEXT = "        Definition: "
        private const val DIGITS = "0123456789.,"
        /** Characters an expression gives a meaning, which can't be part of a variable name. */
        private const val INVALID_NAME_CHARS = ",~;+-*/|^()=#\"'"
    }
}
