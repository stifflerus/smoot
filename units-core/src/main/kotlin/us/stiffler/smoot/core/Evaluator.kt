package us.stiffler.smoot.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Parser options matching GNU units command line flags. */
data class ParserFlags(
    /** `--oldstar`: '*' binds as tightly as juxtaposition. */
    val oldStar: Boolean = false,
    /** `--product`: '-' between units means multiplication, not subtraction. */
    val minusIsProduct: Boolean = false,
)

/** State shared by nested evaluations: the previous result `_` and parser flags. */
class EvalContext(
    val flags: ParserFlags = ParserFlags(),
    var lastUnit: Quantity? = null,
)

/**
 * Recursive-descent port of GNU units' yacc grammar (parse.y), with the same lexer rules,
 * operator precedence and semantic actions. [parse] returns the expression value, possibly
 * with unreduced unit names (call [Database.completeReduce] to finish, as C's processunit does).
 *
 * As in C, the parameter of the function being evaluated is dynamic state on the database
 * ([Database.functionParameters]), so it is visible to nested parses.
 */
class Evaluator(
    private val db: Database,
    private val text: String,
    private val ctx: EvalContext = EvalContext(),
) {
    // ------------------------------------------------------------------ tokens

    private sealed class Tok {
        data class Real(val v: Double) : Tok()
        data class UnitName(val name: String, val count: Int) : Tok()
        class Value(val q: Quantity) : Tok()
        data class RealFunc(val f: BuiltinFunction) : Tok()
        data class Log(val base: Int) : Tok()
        data class UnitFunc(val f: UnitFunction) : Tok()
        data class Bad(val code: UnitsError) : Tok()
        object Exponent : Tok()
        object MultStar : Tok()   // '*'
        object Multiply : Tok()   // '*' with --oldstar
        object Divide : Tok()
        object NumDiv : Tok()
        object Add : Tok()
        object Minus : Tok()
        object MultMinus : Tok()  // '-' with --product
        object LParen : Tok()
        object RParen : Tok()
        object Comma : Tok()
        object FuncInv : Tok()
        object Sqrt : Tok()
        object Cuberoot : Tok()
        object Eol : Tok()
        object Invalid : Tok()    // yylex returned 0
    }

    private var location = 0
    private var ended = false
    private var tok: Tok = Tok.Eol

    private fun lex(): Tok {
        if (ended) return Tok.Invalid
        while (location < text.length && text[location] == ' ') location++
        if (location >= text.length) { ended = true; return Tok.Eol }
        val c = text[location]
        if (text.startsWith("**", location)) { location += 2; return Tok.Exponent }
        if (c == '-') { location++; return if (ctx.flags.minusIsProduct) Tok.MultMinus else Tok.Minus }
        if (c == '*') { location++; return if (ctx.flags.oldStar) Tok.Multiply else Tok.MultStar }
        when (c) {
            '/' -> { location++; return Tok.Divide }
            '|' -> { location++; return Tok.NumDiv }
            '+' -> { location++; return Tok.Add }
            '(' -> { location++; return Tok.LParen }
            ')' -> { location++; return Tok.RParen }
            ',' -> { location++; return Tok.Comma }
            '^' -> { location++; return Tok.Exponent }
            '~' -> { location++; return Tok.FuncInv }
        }
        if (NUMBER_START.indexOf(c) >= 0) {
            val p = CNumbers.strtod(text, location)
            if (p != null && p.end > location) {
                location = p.end
                return when {
                    p.end < text.length && NUMBER_START.indexOf(text[p.end]) >= 0 -> Tok.Bad(UnitsError.BADNUM)
                    p.overflow -> Tok.Bad(UnitsError.OVERFLOW)
                    p.underflow -> Tok.Bad(UnitsError.UNDERFLOW)
                    else -> Tok.Real(p.value)
                }
            }
        }
        var end = location
        while (end < text.length && NON_UNIT_CHARS.indexOf(text[end]) < 0) end++
        var length = end - location
        if (length == 0) { location++; return Tok.Invalid }

        if (c == LAST_UNIT && (length == 1 || (length == 2 && "23456789".indexOf(text[location + 1]) >= 0))) {
            location++
            val last = ctx.lastUnit ?: return Tok.Bad(UnitsError.LASTUNSET)
            val q = last.copy()
            if (length == 2) { q.expUnit(text[location] - '0'); location++ }
            return Tok.Value(q)
        }
        if (c == '.') { location++; return Tok.Invalid }
        if ("._".indexOf(text[end - 1]) >= 0) { location += length; return Tok.Invalid }

        val name = text.substring(location, end)
        when (name) {
            "sqrt" -> { location += length; return Tok.Sqrt }
            "cuberoot" -> { location += length; return Tok.Cuberoot }
            "per" -> { location += length; return Tok.Divide }
        }
        BuiltinFunction.byName[name]?.let { location += length; return Tok.RealFunc(it) }
        if (name.startsWith("log") && name.length > 3 && name.substring(3).all { it in '0'..'9' }) {
            val base = name.substring(3).toIntOrNull() ?: 0
            if (base > 1) { location += length; return Tok.Log(base) }
        }
        val param = db.functionParameters.indexOfFirst { it.name == name }
        if (param >= 0) { location += length; return Tok.Value(db.parameterValues[param].copy()) }
        db.function(name)?.let { location += length; return Tok.UnitFunc(it) }

        location += length
        var count = 1
        if ("23456789".indexOf(name.last()) >= 0 && !Database.hasSubscript(name)) {
            count = name.last() - '0'
            length--
            if (NUMBER_START.indexOf(name[length - 1]) >= 0) return Tok.Bad(UnitsError.UNITEND)
        }
        return Tok.UnitName(name.substring(0, length), count)
    }

    private fun advance() { tok = lex() }

    private fun fail(code: UnitsError): Nothing = throw UnitsException(code)

    private fun parseError(): Nothing = fail(UnitsError.PARSE)

    // ------------------------------------------------------------------ grammar

    /** Parses the whole input. Errors carry the position where parsing stopped. */
    fun parse(): Quantity {
        try {
            advance()
            if (tok == Tok.Eol) return Quantity.number(1.0)
            val v = if (tok == Tok.Divide) parseDivList() else parseExpr()
            if (tok != Tok.Eol) parseError()
            // parseunit() moves the result into a fresh unit, closing any gaps.
            val out = Quantity()
            out.multiply(v)
            return out
        } catch (e: UnitsException) {
            // Nested parses (definitions, function bodies) also pass through here; the
            // outermost parse runs last, so its position is the one reported.
            e.position = if (ended) text.length else location
            e.duringParse = true
            throw e
        } catch (e: StackOverflowError) {
            throw UnitsException(UnitsError.PARSEMEM).also { it.position = location; it.duringParse = true }
        }
    }

    private fun parseDivList(): Quantity {
        var v: Quantity? = null
        while (tok == Tok.Divide) {
            advance()
            val l = parseList()
            l.invert()
            if (v == null) v = l else v.multiply(l)
        }
        return v!!
    }

    private fun parseExpr(): Quantity {
        val left = parseTerm()
        while (tok == Tok.Add || tok == Tok.Minus) {
            val minus = tok == Tok.Minus
            advance()
            val right = parseTerm()
            if (minus) right.factor *= -1
            addUnit(left, right)
        }
        return left
    }

    private fun parseTerm(): Quantity {
        val left = parseUnary()
        while (tok == Tok.MultStar || tok == Tok.Divide) {
            val div = tok == Tok.Divide
            advance()
            val right = parseUnary()
            if (div) left.divide(right) else left.multiply(right)
        }
        return left
    }

    private fun parseUnary(): Quantity {
        if (tok == Tok.Minus || tok == Tok.MultMinus) {
            advance()
            val v = parseList()
            v.factor *= -1
            return v
        }
        return parseList()
    }

    private fun startsPrimary(t: Tok) = when (t) {
        is Tok.Real, is Tok.UnitName, is Tok.Value, is Tok.RealFunc, is Tok.Log, is Tok.UnitFunc, is Tok.Bad,
        Tok.LParen, Tok.Sqrt, Tok.Cuberoot, Tok.FuncInv -> true
        else -> false
    }

    private fun parseList(): Quantity {
        val v = parsePower()
        while (true) {
            if (tok == Tok.MultMinus || tok == Tok.Multiply) {
                advance()
                v.multiply(parsePower())
            } else if (startsPrimary(tok)) {
                v.multiply(parsePower())
            } else break
        }
        return v
    }

    private fun parsePower(): Quantity {
        val base = parsePrimary()
        if (tok != Tok.Exponent) return base
        advance()
        var neg = false
        if (tok == Tok.Minus || tok == Tok.MultMinus) { neg = true; advance() }
        val e = parsePower()
        if (neg) e.factor *= -1
        unitPower(base, e)
        return base
    }

    /** One or more expressions in parentheses, separated by commas. */
    private fun parseArguments(): List<Quantity> {
        if (tok != Tok.LParen) parseError()
        val args = ArrayList<Quantity>(1)
        do {
            advance()
            args += parseExpr()
        } while (tok == Tok.Comma)
        if (tok != Tok.RParen) parseError()
        advance()
        return args
    }

    /** onearg(): exactly one expression in parentheses; more are the error [otherwise]. */
    private fun parsePExpr(otherwise: UnitsError = UnitsError.TOOMANYARGS): Quantity =
        parseArguments().also { if (it.size > 1) fail(otherwise) }[0]

    private fun parsePrimary(): Quantity {
        when (val t = tok) {
            is Tok.Real -> {
                var v = t.v
                advance()
                while (tok == Tok.NumDiv) {
                    advance()
                    val d = tok as? Tok.Real ?: parseError()
                    v /= d.v
                    advance()
                }
                return Quantity.number(v)
            }
            is Tok.UnitName -> { advance(); return Quantity.named(t.name, t.count) }
            is Tok.Value -> { advance(); return t.q }
            is Tok.Bad -> fail(t.code)
            Tok.LParen -> return parsePExpr(UnitsError.ARGSNOFUNC)
            Tok.Sqrt -> { advance(); return parsePExpr().also { rootUnit(db, it, 2) } }
            Tok.Cuberoot -> { advance(); return parsePExpr().also { rootUnit(db, it, 3) } }
            is Tok.RealFunc -> { advance(); return parsePExpr().also { funcUnit(it, t.f) } }
            is Tok.Log -> { advance(); return parsePExpr().also { logUnit(it, t.base) } }
            is Tok.UnitFunc -> { advance(); return evalFunc(db, ctx, parseArguments(), t.f, inverse = false) }
            Tok.FuncInv -> {
                advance()
                when (val f = tok) {
                    is Tok.UnitFunc -> { advance(); return evalFunc(db, ctx, parseArguments(), f.f, inverse = true) }
                    is Tok.UnitName -> fail(UnitsError.NOTAFUNC)
                    else -> parseError()
                }
            }
            else -> parseError()
        }
    }

    // ------------------------------------------------------------------ semantic actions

    private fun addUnit(a: Quantity, b: Quantity) {
        db.completeReduce(a)
        db.completeReduce(b)
        if (!db.conformable(a, b, ignoreDimless = false)) fail(UnitsError.BADSUM)
        a.factor += b.factor
    }

    private fun unitPower(base: Quantity, exponent: Quantity) {
        try {
            unit2num(db, exponent)
        } catch (ex: UnitsException) {
            if (ex.code == UnitsError.NOTANUMBER) fail(UnitsError.DIMEXPONENT) else throw ex
        }
        val baseIsNumber = try {
            unit2num(db, base); true
        } catch (ex: UnitsException) {
            if (ex.code != UnitsError.NOTANUMBER) throw ex
            false
        }
        if (baseIsNumber) {
            base.factor = checkedMath(base.factor.pow(exponent.factor), base.factor, exponent.factor)
            return
        }
        val rat = float2rat(exponent.factor)
        if (rat == null) {
            if (unitDimless(db, base)) {
                base.factor = checkedMath(base.factor.pow(exponent.factor), base.factor, exponent.factor)
                return
            }
            fail(UnitsError.IRRATIONAL_EXPONENT)
        }
        val (p, q) = rat
        if (q != 1) {
            try {
                rootUnit(db, base, q)
            } catch (ex: UnitsException) {
                if (ex.code == UnitsError.NOTROOT) fail(UnitsError.BASE_NOTROOT) else throw ex
            }
        }
        base.expUnit(abs(p))
        if (p < 0) base.invert()
    }

    private fun funcUnit(q: Quantity, f: BuiltinFunction) {
        when (f.type) {
            BuiltinFunction.Type.ANGLE_IN -> {
                try {
                    unit2num(db, q)
                } catch (ex: UnitsException) {
                    if (ex.code != UnitsError.NOTANUMBER) throw ex
                    q.multiply(Quantity(1.0, ArrayList(), mutableListOf("radian")))
                    unit2num(db, q)
                }
            }
            BuiltinFunction.Type.NATURAL -> {
                unit2num(db, q)
                if (q.factor < 0 || kotlin.math.truncate(q.factor) != q.factor) fail(UnitsError.NOTINDOMAIN)
            }
            else -> unit2num(db, q)
        }
        q.factor = if (f.checksItself) f.fn(q.factor) else checkedMath(f.fn(q.factor), q.factor)
        if (f.type == BuiltinFunction.Type.ANGLE_OUT) {
            q.numerator.clear()
            q.numerator.add("radian")
        }
    }

    private fun logUnit(q: Quantity, base: Int) {
        unit2num(db, q)
        val x = q.factor
        val y = when (base) {
            2 -> kotlin.math.log2(x)
            10 -> log10(x)
            else -> ln(x) / ln(base.toDouble())
        }
        q.factor = checkedMath(y, x)
    }

    companion object {
        private const val NON_UNIT_CHARS = ",~;+-*/|\t\n^ ()"
        private const val NUMBER_START = ".0123456789"
        private const val LAST_UNIT = '_'
        private const val MAX_FUNC_DEPTH = 100

        /** Emulates errno checks after a libm call: NaN means EDOM, a new infinity ERANGE. */
        internal fun checkedMath(result: Double, vararg inputs: Double): Double {
            if (result.isNaN() && inputs.none { it.isNaN() }) throw UnitsException(UnitsError.FUNC, detail = UnitsException.EDOM)
            if (result.isInfinite() && inputs.none { it.isInfinite() }) throw UnitsException(UnitsError.FUNC, detail = UnitsException.ERANGE)
            return result
        }

        /** unit2num(): reduces in place; must be a plain number (names are then dropped). */
        internal fun unit2num(db: Database, q: Quantity) {
            db.completeReduce(q)
            if (!q.isNumber) throw UnitsException(UnitsError.NOTANUMBER)
            q.clearNames()
        }

        /** unitdimless(): only dimensionless primitives remain? If so they are dropped. */
        internal fun unitDimless(db: Database, q: Quantity): Boolean {
            if (!db.conformable(q, Quantity(), ignoreDimless = true)) return false
            q.clearNames()
            return true
        }

        /** float2rat(): continued fraction approximation p/q with q < 100, exact to machine precision. */
        internal fun float2rat(y: Double): Pair<Int, Int>? {
            val coef = IntArray(20)
            var x = y
            var termCount = 0
            while (true) {
                coef[termCount] = floor(x).toInt()
                val frac = x - coef[termCount]
                if (frac < .001 || termCount == 19) break
                x = 1 / frac
                termCount++
            }
            var p = 0
            var q = 1
            for (i in termCount downTo 1) {
                val saveQ = q
                q = coef[i] * q + p
                p = saveQ
            }
            p += q * coef[0]
            return if (q < Quantity.MAXSUBUNITS && abs(p.toDouble() / q.toDouble() - y) < Math.ulp(1.0)) p to q else null
        }

        /** subunitroot(): nth root of a sorted name list. */
        private fun subUnitRoot(db: Database, n: Int, current: List<String>, out: MutableList<String>) {
            var c = 0
            while (c < current.size && current[c].isEmpty()) c++
            var ptr = c
            var count = 0
            while (ptr < current.size) {
                while (ptr < current.size) {
                    if (current[ptr].isNotEmpty()) {
                        if (current[c] != current[ptr]) break
                        count++
                    }
                    ptr++
                }
                if (count % n != 0) {
                    if (!db.isDimless(current[c])) throw UnitsException(UnitsError.NOTROOT)
                } else {
                    count /= n
                    while (count > 0) { out.add(current[c]); count-- }
                }
                c = ptr
            }
        }

        /** rootunit(): replaces [q] by its nth root. */
        internal fun rootUnit(db: Database, q: Quantity, n: Int) {
            db.completeReduce(q)
            if (q.factor < 0) throw UnitsException(UnitsError.NOTROOT)
            val out = Quantity(q.factor.pow(1.0 / n))
            subUnitRoot(db, n, q.numerator, out.numerator)
            subUnitRoot(db, n, q.denominator, out.denominator)
            q.factor = 1.0
            q.clearNames()
            q.multiply(out)
        }

        /**
         * evalfunc(): the nonlinear unit [f] (function or table), or its inverse, applied to [args].
         * The result replaces the first of them, which is returned.
         */
        fun evalFunc(db: Database, ctx: EvalContext, args: List<Quantity>, f: UnitFunction, inverse: Boolean, allErrors: Boolean = false): Quantity {
            val table = f.table
            val arg = args[0]
            val result: Quantity
            if (table != null) {
                if (args.size > 1) throw UnitsException(UnitsError.TOOMANYARGS)
                result = try {
                    Evaluator(db, f.tableUnit ?: "", ctx).parse()
                } catch (e: UnitsException) {
                    throw UnitsException(UnitsError.BADFUNCDIMEN)
                }
                if (inverse) {
                    arg.divide(result)
                    try {
                        unit2num(db, arg)
                    } catch (e: UnitsException) {
                        if (e.code == UnitsError.NOTANUMBER) throw UnitsException(UnitsError.BADFUNCARG)
                        throw e
                    }
                    // A falling table is searched as a rising one of the negated values.
                    val sign = if (table.last().second > table.first().second) 1 else -1
                    val points = table.map { (location, value) -> sign * value to location }
                    arg.factor = interpolate(points, sign * arg.factor)
                    return arg
                }
                unit2num(db, arg)
                result.factor *= interpolate(table, arg.factor)
            } else {
                val side = if (inverse) f.inverse else f.forward
                if (side.def == null) throw UnitsException(UnitsError.NOINVERSE)
                if (args.size < side.params.size) throw UnitsException(UnitsError.TOOFEWARGS)
                if (args.size > side.params.size) throw UnitsException(UnitsError.TOOMANYARGS)
                args.forEach(db::completeReduce)
                for ((param, given) in side.params.zip(args)) {
                    var value = given.factor
                    if (param.dimen != null) {
                        val dim = try {
                            Evaluator(db, param.dimen, ctx).parse().also { db.completeReduce(it) }
                        } catch (e: UnitsException) {
                            throw UnitsException(UnitsError.BADFUNCDIMEN)
                        }
                        if (!db.conformable(dim, given, ignoreDimless = false)) throw UnitsException(UnitsError.BADFUNCARG)
                        value /= dim.factor
                    }
                    if (value !in param.domain) throw UnitsException(UnitsError.NOTINDOMAIN)
                }

                if (db.evalDepth >= MAX_FUNC_DEPTH) throw UnitsException(UnitsError.PARSEMEM)
                val saveValues = db.parameterValues
                val saveParams = db.functionParameters
                db.parameterValues = args
                db.functionParameters = side.params
                db.evalDepth++
                try {
                    result = Evaluator(db, side.def, ctx).parse()
                } catch (e: UnitsException) {
                    if (allErrors || e.code in PASSTHROUGH_ERRORS) throw UnitsException(e.code, e.unitName, e.detail)
                    throw UnitsException(UnitsError.FUNARGDEF)
                } finally {
                    db.evalDepth--
                    db.functionParameters = saveParams
                    db.parameterValues = saveValues
                }
            }
            arg.factor = 1.0
            arg.clearNames()
            arg.multiply(result)
            return arg
        }

        /**
         * The value at [x] on the line through [points], which rise in their first coordinate. An [x]
         * that rounding put just outside the table counts as its end.
         */
        private fun interpolate(points: List<Pair<Double, Double>>, x: Double): Double {
            val (first, atFirst) = points.first()
            val (last, atLast) = points.last()
            if (x <= first && x > first - Math.ulp(1.0)) return atFirst
            if (x >= last && x < last + Math.ulp(1.0)) return atLast
            for (i in 0 until points.size - 1) {
                val (x0, y0) = points[i]
                val (x1, y1) = points[i + 1]
                if (x0 <= x && x <= x1) return linearInterp(x0, x1, y0, y1, x)
            }
            throw UnitsException(UnitsError.NOTINDOMAIN)
        }

        private val PASSTHROUGH_ERRORS = setOf(UnitsError.PARSEMEM, UnitsError.PRODOVERFLOW, UnitsError.NOTROOT, UnitsError.BADFUNCTYPE)

        private fun linearInterp(a: Double, b: Double, aval: Double, bval: Double, c: Double): Double {
            val lambda = (b - c) / (b - a)
            return lambda * aval + (1 - lambda) * bval
        }
    }
}

/**
 * The built-in real functions of parse.y, with their argument conventions. C detects errors by
 * the errno its math library sets; [checksItself] is for functions that combine library calls
 * with plain arithmetic, which sets none (so `csc(0)` is infinite, not an error).
 */
class BuiltinFunction(val name: String, val type: Type, val fn: (Double) -> Double, val checksItself: Boolean = false) {
    enum class Type { DIMENSIONLESS, ANGLE_IN, ANGLE_OUT, NATURAL }

    companion object {
        val all = listOf(
            BuiltinFunction("sin", Type.ANGLE_IN, Math::sin),
            BuiltinFunction("cos", Type.ANGLE_IN, Math::cos),
            BuiltinFunction("tan", Type.ANGLE_IN, Math::tan),
            selfChecking("secant", Type.ANGLE_IN) { 1 / Math.cos(it) },
            selfChecking("csc", Type.ANGLE_IN) { 1 / Math.sin(it) },
            selfChecking("cot", Type.ANGLE_IN) { Math.cos(it) / Math.sin(it) },
            BuiltinFunction("ln", Type.DIMENSIONLESS, MathExtra::log),
            BuiltinFunction("log", Type.DIMENSIONLESS, Math::log10),
            BuiltinFunction("exp", Type.DIMENSIONLESS, Math::exp),
            BuiltinFunction("acos", Type.ANGLE_OUT, Math::acos),
            BuiltinFunction("atan", Type.ANGLE_OUT, Math::atan),
            BuiltinFunction("asin", Type.ANGLE_OUT, Math::asin),
            selfChecking("asecant", Type.ANGLE_OUT) { checked(1 / it, Math::acos) },
            selfChecking("acot", Type.ANGLE_OUT) { Math.atan(1 / it) },
            selfChecking("acsc", Type.ANGLE_OUT) { checked(1 / it, Math::asin) },
            BuiltinFunction("sinh", Type.DIMENSIONLESS, Math::sinh),
            BuiltinFunction("cosh", Type.DIMENSIONLESS, Math::cosh),
            BuiltinFunction("tanh", Type.DIMENSIONLESS, Math::tanh),
            BuiltinFunction("asinh", Type.DIMENSIONLESS, MathExtra::asinh),
            BuiltinFunction("acosh", Type.DIMENSIONLESS, MathExtra::acosh),
            BuiltinFunction("atanh", Type.DIMENSIONLESS, MathExtra::atanh),
            selfChecking("csch", Type.DIMENSIONLESS) { 1 / checked(it, Math::sinh) },
            selfChecking("sech", Type.DIMENSIONLESS) { 1 / checked(it, Math::cosh) },
            selfChecking("coth", Type.DIMENSIONLESS) { 1 / Math.tanh(it) },
            selfChecking("acsch", Type.DIMENSIONLESS) { x -> (1 / x).let { checked(it + sqrt(it * it + 1), MathExtra::log) } },
            selfChecking("asech", Type.DIMENSIONLESS) { x -> (1 / x).let { checked(it + checked(it * it - 1, ::sqrt), MathExtra::log) } },
            selfChecking("acoth", Type.DIMENSIONLESS) { checked(it + 1, MathExtra::log) / 2 - checked(it - 1, MathExtra::log) / 2 },
            BuiltinFunction("round", Type.DIMENSIONLESS, CNumbers::cRound),
            BuiltinFunction("floor", Type.DIMENSIONLESS, Math::floor),
            BuiltinFunction("ceil", Type.DIMENSIONLESS, Math::ceil),
            BuiltinFunction("erf", Type.DIMENSIONLESS, MathExtra::erf),
            BuiltinFunction("erfc", Type.DIMENSIONLESS, MathExtra::erfc),
            BuiltinFunction("Gamma", Type.DIMENSIONLESS, MathExtra::gamma),
            BuiltinFunction("lnGamma", Type.DIMENSIONLESS, MathExtra::lnGamma),
            BuiltinFunction("factorial", Type.NATURAL, { MathExtra.gamma(it + 1) }),
        )
        val byName = all.associateBy { it.name }

        /** What each function gives, by name, with the two roots, which also work on units. */
        val descriptions = mapOf(
            "sqrt" to "square root", "cuberoot" to "cube root",
            "sin" to "sine", "cos" to "cosine", "tan" to "tangent",
            "secant" to "secant", "csc" to "cosecant", "cot" to "cotangent",
            "asin" to "inverse sine", "acos" to "inverse cosine", "atan" to "inverse tangent",
            "asecant" to "inverse secant", "acsc" to "inverse cosecant", "acot" to "inverse cotangent",
            "sinh" to "hyperbolic sine", "cosh" to "hyperbolic cosine", "tanh" to "hyperbolic tangent",
            "sech" to "hyperbolic secant", "csch" to "hyperbolic cosecant", "coth" to "hyperbolic cotangent",
            "asinh" to "inverse hyperbolic sine", "acosh" to "inverse hyperbolic cosine",
            "atanh" to "inverse hyperbolic tangent", "asech" to "inverse hyperbolic secant",
            "acsch" to "inverse hyperbolic cosecant", "acoth" to "inverse hyperbolic cotangent",
            "ln" to "natural logarithm", "log" to "base 10 logarithm", "exp" to "e to a power",
            "round" to "nearest whole number", "floor" to "round down", "ceil" to "round up",
            "factorial" to "factorial", "Gamma" to "gamma function", "lnGamma" to "natural logarithm of the gamma function",
            "erf" to "error function", "erfc" to "complementary error function",
        )

        private fun selfChecking(name: String, type: Type, fn: (Double) -> Double) = BuiltinFunction(name, type, fn, checksItself = true)

        /** [fn] of [x], with the error C's math library would report. */
        private fun checked(x: Double, fn: (Double) -> Double) =
            fn(x).also { if (it.isNaN() && x.isInfinite()) throw UnitsException(UnitsError.FUNC, detail = UnitsException.EDOM) }
                .let { Evaluator.checkedMath(it, x) }
    }
}

/** libm functions missing from java.lang.Math. */
object MathExtra {
    fun log(x: Double): Double = if (x == 0.0) Double.NEGATIVE_INFINITY else Math.log(x)

    fun asinh(x: Double): Double =
        if (x.isInfinite()) x else if (x < 0) -asinh(-x) else ln(x + sqrt(x * x + 1))

    fun acosh(x: Double): Double = if (x < 1) Double.NaN else ln(x + sqrt(x * x - 1))

    fun atanh(x: Double): Double = when {
        abs(x) > 1 -> Double.NaN
        x == 1.0 -> Double.POSITIVE_INFINITY
        x == -1.0 -> Double.NEGATIVE_INFINITY
        else -> 0.5 * Math.log1p(2 * x / (1 - x))
    }

    // Lanczos approximation (g = 7, n = 9), accurate to ~1e-15 relative.
    private val LANCZOS = doubleArrayOf(
        0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6,
        1.5056327351493116e-7,
    )

    fun gamma(x: Double): Double {
        if (x.isNaN()) return x
        if (x == Double.POSITIVE_INFINITY) return x
        if (x <= 0 && x == floor(x)) return Double.NaN
        if (x == floor(x) && x <= 171) {
            var r = 1.0
            var i = 2.0
            while (i < x) { r *= i; i++ }
            return r
        }
        if (x < 0.5) return Math.PI / (Math.sin(Math.PI * x) * gamma(1 - x))
        if (x > 172) return Double.POSITIVE_INFINITY
        return PreciseGamma.gamma(x)
    }

    fun lnGamma(x: Double): Double {
        if (x.isNaN()) return x
        if (x <= 0 && x == floor(x)) return Double.POSITIVE_INFINITY
        if (x < 0.5) return ln(Math.PI / abs(Math.sin(Math.PI * x))) - lnGamma(1 - x)
        if (x < 100) return ln(abs(gamma(x)))
        val xx = x - 1
        var a = LANCZOS[0]
        val t = xx + 7.5
        for (i in 1 until 9) a += LANCZOS[i] / (xx + i)
        return 0.5 * ln(2 * Math.PI) + (xx + 0.5) * ln(t) - t + ln(a)
    }

    // erf/erfc: W. J. Cody's rational Chebyshev approximations.
    fun erf(x: Double): Double {
        if (x.isNaN()) return x
        val ax = abs(x)
        if (ax < 0.5) return x * erfSmall(x * x)
        val r = erfcPos(ax)
        return if (x > 0) 1 - r else r - 1
    }

    fun erfc(x: Double): Double {
        if (x.isNaN()) return x
        val ax = abs(x)
        if (ax < 0.5) return 1 - x * erfSmall(x * x)
        val r = erfcPos(ax)
        return if (x > 0) r else 2 - r
    }

    private fun erfSmall(z: Double): Double {
        val a = doubleArrayOf(3.16112374387056560e00, 1.13864154151050156e02, 3.77485237685302021e02, 3.20937758913846947e03, 1.85777706184603153e-1)
        val b = doubleArrayOf(2.36012909523441209e01, 2.44024637934444173e02, 1.28261652607737228e03, 2.84423683343917062e03)
        var num = a[4] * z
        var den = z
        for (i in 0 until 3) { num = (num + a[i]) * z; den = (den + b[i]) * z }
        return (num + a[3]) / (den + b[3])
    }

    private fun erfcPos(y: Double): Double {
        if (y <= 4.0) {
            val c = doubleArrayOf(5.64188496988670089e-1, 8.88314979438837594e00, 6.61191906371416295e01, 2.98635138197400131e02, 8.81952221241769090e02, 1.71204761263407058e03, 2.05107837782607147e03, 1.23033935479799725e03, 2.15311535474403846e-8)
            val d = doubleArrayOf(1.57449261107098347e01, 1.17693950891312499e02, 5.37181101862009858e02, 1.62138957456669019e03, 3.29079923573345963e03, 4.36261909014324716e03, 3.43936767414372164e03, 1.23033935480374942e03)
            var num = c[8] * y
            var den = y
            for (i in 0 until 7) { num = (num + c[i]) * y; den = (den + d[i]) * y }
            val r = (num + c[7]) / (den + d[7])
            return expTail(y) * r
        }
        if (y >= 26.6) return 0.0
        val p = doubleArrayOf(3.05326634961232344e-1, 3.60344899949804439e-1, 1.25781726111229246e-1, 1.60837851487422766e-2, 6.58749161529837803e-4, 1.63153871373020978e-2)
        val q = doubleArrayOf(2.56852019228982242e00, 1.87295284992346725e00, 5.27905102951428412e-1, 6.05183413124413191e-2, 2.33520497626869185e-3)
        val z = 1 / (y * y)
        var num = p[5] * z
        var den = z
        for (i in 0 until 4) { num = (num + p[i]) * z; den = (den + q[i]) * z }
        var r = z * (num + p[4]) / (den + q[4])
        r = (1 / sqrt(Math.PI) - r) / y
        return expTail(y) * r
    }

    private fun expTail(y: Double): Double {
        val ysq = floor(y * 16) / 16
        val del = (y - ysq) * (y + ysq)
        return Math.exp(-ysq * ysq) * Math.exp(-del)
    }
}

/**
 * Gamma(x) for x >= 0.5, computed with 50 significant digits and then rounded to a double,
 * so it is accurate to the last bit like C's tgamma(). (A double-precision Lanczos sum is
 * only good to about 1e-15, which shows at `units -d 15`.)
 *
 * Uses Gamma(x) = Gamma(x + n) / (x (x+1) ... (x+n-1)) to shift the argument to 30 or more,
 * then Stirling's series with Bernoulli numbers up to B30.
 */
internal object PreciseGamma {
    private val MC = java.math.MathContext(50)
    private fun bd(v: Double) = java.math.BigDecimal(v)
    private fun bd(v: Long) = java.math.BigDecimal.valueOf(v)

    private val PI = java.math.BigDecimal("3.14159265358979323846264338327950288419716939937510582097494")

    // B_2k as numerator / denominator, k = 1..15.
    private val BERNOULLI = listOf(
        "1" to "6", "-1" to "30", "1" to "42", "-1" to "30", "5" to "66", "-691" to "2730",
        "7" to "6", "-3617" to "510", "43867" to "798", "-174611" to "330", "854513" to "138",
        "-236364091" to "2730", "8553103" to "6", "-23749461029" to "870", "8615841276005" to "14322",
    ).map { (n, d) -> java.math.BigDecimal(n).divide(java.math.BigDecimal(d), MC) }

    private val HALF_LN_2PI = ln(PI.multiply(bd(2), MC)).divide(bd(2), MC)

    fun gamma(x: Double): Double {
        var z = bd(x)
        var divisor = java.math.BigDecimal.ONE
        while (z < bd(30)) {
            divisor = divisor.multiply(z, MC)
            z = z.add(java.math.BigDecimal.ONE)
        }
        // ln Gamma(z) = (z - 1/2) ln z - z + ln(2 pi)/2 + sum B_2k / (2k (2k-1) z^(2k-1))
        var lg = z.subtract(java.math.BigDecimal("0.5")).multiply(ln(z), MC).subtract(z).add(HALF_LN_2PI)
        val z2 = z.multiply(z, MC)
        var zPow = z
        for ((i, b) in BERNOULLI.withIndex()) {
            val k = (i + 1).toLong()
            lg = lg.add(b.divide(bd(2 * k * (2 * k - 1)).multiply(zPow, MC), MC))
            zPow = zPow.multiply(z2, MC)
        }
        return exp(lg).divide(divisor, MC).toDouble()
    }

    /** Natural log: start from the double value and refine with Halley's method. */
    private fun ln(z: java.math.BigDecimal): java.math.BigDecimal {
        var y = bd(Math.log(z.toDouble()))
        repeat(3) {
            val e = exp(y)
            y = y.add(bd(2).multiply(z.subtract(e), MC).divide(z.add(e), MC))
        }
        return y
    }

    /** e^y: Taylor series of e^(y / 2^m), squared m times. */
    private fun exp(y: java.math.BigDecimal): java.math.BigDecimal {
        val m = 12
        val r = y.divide(bd(1L shl m), MC)
        var term = java.math.BigDecimal.ONE
        var sum = java.math.BigDecimal.ONE
        var n = 1L
        while (true) {
            term = term.multiply(r, MC).divide(bd(n), MC)
            if (term.signum() == 0 || term.abs() < java.math.BigDecimal("1e-60")) break
            sum = sum.add(term, MC)
            n++
        }
        repeat(m) { sum = sum.multiply(sum, MC) }
        return sum
    }
}
