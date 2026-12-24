package us.stiffler.smoot.core

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/**
 * A small JSON reader for the data sources GNU units' `units_cur` script uses, and Python's
 * `str()` of the values its `json` module returns, so files written from them match
 * `units_cur`'s byte for byte. Objects keep their key order; numbers keep their text.
 */
object Json {
    /** A JSON number as written in the reply. */
    class Number(val text: String) {
        /** Python's json module reads a number without fraction or exponent as an int. */
        val isInteger: Boolean get() = text.none { it == '.' || it == 'e' || it == 'E' }
        fun toDouble(): Double = text.toDouble()
        override fun toString() = text
    }

    class ParseException(message: String) : Exception(message)

    /** Parses [text] into maps (in key order), lists, strings, [Number]s, booleans and nulls. */
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipSpace()
        val value = p.value()
        p.skipSpace()
        if (p.i != text.length) throw ParseException("Unexpected text at ${p.i}")
        return value
    }

    /** What Python's `str()` (and `format()`) prints for a value its json module returned. */
    fun pyStr(value: Any?): String = when (value) {
        is String -> value
        is Number -> if (value.isInteger) BigInteger(value.text).toString() else pyRepr(value.toDouble())
        is Boolean -> if (value) "True" else "False"
        null -> "None"
        else -> value.toString()
    }

    /** Python's `float(x)` succeeds for this value. */
    fun pyValidFloat(value: Any?): Boolean = when (value) {
        is Number -> true
        is Boolean -> true
        is String -> PY_FLOAT.matches(value.trim().replace("_", ""))
        else -> false
    }

    private val PY_FLOAT = Regex("""[-+]?(?:(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?|inf|infinity|nan)""", RegexOption.IGNORE_CASE)

    /**
     * Python's `repr()` of a float: the shortest decimal that reads back as [d], positional
     * for exponents -4..15 (always with a decimal point), scientific otherwise.
     */
    fun pyRepr(d: Double): String {
        if (d.isNaN()) return "nan"
        if (d.isInfinite()) return if (d > 0) "inf" else "-inf"
        if (d == 0.0) return if (1 / d < 0) "-0.0" else "0.0"
        val exact = BigDecimal(d)
        var shortest = exact
        for (digits in 1..17) {
            val rounded = exact.round(MathContext(digits, RoundingMode.HALF_EVEN))
            if (rounded.toDouble() == d) {
                shortest = rounded
                break
            }
        }
        shortest = shortest.stripTrailingZeros()
        val exponent = shortest.precision() - shortest.scale() - 1
        if (exponent in -4..15) {
            val plain = shortest.toPlainString()
            return if ('.' in plain) plain else "$plain.0"
        }
        val digits = shortest.unscaledValue().abs().toString()
        val mantissa = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
        val sign = if (d < 0) "-" else ""
        val expSign = if (exponent < 0) "-" else "+"
        return "$sign${mantissa}e$expSign${Math.abs(exponent).toString().padStart(2, '0')}"
    }

    private class Parser(val s: String) {
        var i = 0

        fun skipSpace() {
            while (i < s.length && s[i] in " \t\r\n") i++
        }

        fun value(): Any? {
            if (i >= s.length) throw ParseException("Unexpected end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw ParseException("Unexpected '$c' at $i")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw ParseException("Unexpected text at $i")
            i += word.length
            return v
        }

        private fun expect(c: Char) {
            skipSpace()
            if (i >= s.length || s[i] != c) throw ParseException("Expected '$c' at $i")
            i++
        }

        private fun obj(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            i++
            skipSpace()
            if (i < s.length && s[i] == '}') { i++; return map }
            while (true) {
                skipSpace()
                if (i >= s.length || s[i] != '"') throw ParseException("Expected a key at $i")
                val key = string()
                expect(':')
                skipSpace()
                map[key] = value()
                skipSpace()
                if (i < s.length && s[i] == ',') { i++; continue }
                expect('}')
                return map
            }
        }

        private fun array(): List<Any?> {
            val list = ArrayList<Any?>()
            i++
            skipSpace()
            if (i < s.length && s[i] == ']') { i++; return list }
            while (true) {
                skipSpace()
                list.add(value())
                skipSpace()
                if (i < s.length && s[i] == ',') { i++; continue }
                expect(']')
                return list
            }
        }

        private fun string(): String {
            val sb = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) throw ParseException("Unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) throw ParseException("Unterminated string")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw ParseException("Bad escape at $i")
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw ParseException("Bad escape '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun number(): Number {
            val m = NUMBER.matchAt(s, i) ?: throw ParseException("Bad number at $i")
            i += m.value.length
            return Number(m.value)
        }
    }

    private val NUMBER = Regex("""-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][-+]?\d+)?""")
}
