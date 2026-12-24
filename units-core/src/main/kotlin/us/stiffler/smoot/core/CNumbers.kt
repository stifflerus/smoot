package us.stiffler.smoot.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** How results are written. All but [ENGINEERING] are conversions of C's printf, as GNU units uses them. */
enum class NumberFormat {
    /** `%g`, GNU units' default: plain, or scientific when very large or small, without trailing zeros. */
    GENERAL,

    /** `%f`, `units -o %.3f`: a fixed number of decimals, e.g. 12.000. */
    FIXED,

    /** `%e`, `units -e`: always scientific, e.g. 1.200e+01. */
    SCIENTIFIC,

    /** Like [SCIENTIFIC] with an exponent that is a multiple of three, e.g. 123.5e+03. Not in GNU units. */
    ENGINEERING,
}

/** Number parsing and printing that behave like the C library calls GNU units relies on. */
object CNumbers {

    /**
     * Formats [value] as GNU units does with [format]. [digits] counts significant digits, as
     * `units -d` does, or decimals for [NumberFormat.FIXED].
     */
    fun format(value: Double, format: NumberFormat, digits: Int): String = when (format) {
        NumberFormat.GENERAL -> formatG(value, digits)
        NumberFormat.SCIENTIFIC -> formatE(value, digits - 1)
        NumberFormat.ENGINEERING -> formatEngineering(value, digits)
        NumberFormat.FIXED -> formatF(value, digits)
    }

    /** "nan", "inf" or "-inf" as printf writes them, or null for a finite [value]. */
    private fun nonFinite(value: Double): String? = when {
        value.isNaN() -> "nan"
        value.isInfinite() -> if (value > 0) "inf" else "-inf"
        else -> null
    }

    /** Like printf, keeps the sign of a negative number that rounds to zero, and of -0. */
    private fun sign(value: Double) = if (value < 0 || 1.0 / value < 0) "-" else ""

    /** Formats like C's printf("%.<decimals>e"), rounding as [formatG] does. */
    fun formatE(value: Double, decimals: Int): String = exponential(value, max(decimals, 0) + 1, 1)

    /**
     * Engineering notation with [digits] significant digits: one to three of them before the point.
     * Fewer digits than that are filled up with zeros, so 123456 with one digit is 100e+03.
     */
    fun formatEngineering(value: Double, digits: Int): String = exponential(value, max(digits, 1), 3)

    /** [value] rounded to [digits] significant digits, with an exponent that is a multiple of [step]. */
    private fun exponential(value: Double, digits: Int, step: Int): String {
        nonFinite(value)?.let { return it }
        val bd = BigDecimal(abs(value)).round(MathContext(digits, RoundingMode.HALF_EVEN))
        val zero = bd.signum() == 0
        val magnitude = if (zero) 0 else bd.precision() - bd.scale() - 1
        val exp = Math.floorDiv(magnitude, step) * step
        val whole = magnitude - exp + 1
        val all = (if (zero) "" else bd.unscaledValue().toString()).padEnd(max(digits, whole), '0')
        val mantissa = if (all.length == whole) all else all.substring(0, whole) + "." + all.substring(whole)
        return sign(value) + mantissa + (if (exp < 0) "e-" else "e+") + abs(exp).toString().padStart(2, '0')
    }

    /** Formats like C's printf("%.<decimals>f"), rounding as [formatG] does. */
    fun formatF(value: Double, decimals: Int): String =
        nonFinite(value) ?: (sign(value) + BigDecimal(abs(value)).setScale(max(decimals, 0), RoundingMode.HALF_EVEN).toPlainString())

    /**
     * Formats like C's printf("%.<precision>g"). Rounds the exact binary value half-even,
     * as glibc does.
     */
    fun formatG(value: Double, precision: Int = 8): String {
        nonFinite(value)?.let { return it }
        val p = if (precision <= 0) 1 else precision
        if (value == 0.0) return if (1.0 / value < 0) "-0" else "0"

        val bd = BigDecimal(value).round(MathContext(p, RoundingMode.HALF_EVEN))
        val exp = bd.precision() - bd.scale() - 1
        return if (exp < -4 || exp >= p) {
            val digits = bd.unscaledValue().abs().toString().trimEnd('0').ifEmpty { "0" }
            val sb = StringBuilder()
            if (bd.signum() < 0) sb.append('-')
            sb.append(digits[0])
            if (digits.length > 1) sb.append('.').append(digits, 1, digits.length)
            sb.append('e').append(if (exp < 0) '-' else '+')
            val e = abs(exp).toString()
            if (e.length < 2) sb.append('0')
            sb.append(e)
            sb.toString()
        } else {
            var s = bd.setScale(max(p - 1 - exp, 0), RoundingMode.HALF_EVEN).toPlainString()
            if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
            s
        }
    }

    /** Result of [strtod]: the value, the index just past the number, and range error flags. */
    data class Parsed(val value: Double, val end: Int, val overflow: Boolean, val underflow: Boolean)

    /**
     * Parses a floating point number starting at [start], like C's strtod: optional leading
     * spaces, optional sign, decimal or hex digits, optional exponent. Returns null when no
     * number could be read.
     */
    fun strtod(s: String, start: Int = 0): Parsed? {
        var i = start
        while (i < s.length && s[i] == ' ') i++
        val numStart = i
        if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
        val bodyStart = i

        // inf / nan
        val rest = s.substring(i).lowercase()
        if (rest.startsWith("inf") || rest.startsWith("nan")) {
            val neg = numStart < bodyStart && s[numStart] == '-'
            val len = if (rest.startsWith("infinity")) 8 else 3
            val v = if (rest.startsWith("nan")) Double.NaN else if (neg) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
            return Parsed(v, i + len, overflow = false, underflow = false)
        }

        // hexadecimal
        if (i + 1 < s.length && s[i] == '0' && (s[i + 1] == 'x' || s[i + 1] == 'X')) {
            var j = i + 2
            var mant = 0.0
            var any = false
            while (j < s.length && s[j].digitToIntOrNull(16) != null) {
                mant = mant * 16 + s[j].digitToInt(16); j++; any = true
            }
            if (j < s.length && s[j] == '.') {
                var scale = 1.0 / 16
                var k = j + 1
                while (k < s.length && s[k].digitToIntOrNull(16) != null) {
                    mant += s[k].digitToInt(16) * scale; scale /= 16; k++; any = true
                }
                if (any) j = k
            }
            if (any) {
                if (j < s.length && (s[j] == 'p' || s[j] == 'P')) {
                    var k = j + 1
                    var eneg = false
                    if (k < s.length && (s[k] == '+' || s[k] == '-')) { eneg = s[k] == '-'; k++ }
                    if (k < s.length && s[k].isAsciiDigit()) {
                        var e = 0
                        while (k < s.length && s[k].isAsciiDigit()) { e = minOf(e * 10 + (s[k] - '0'), 100000); k++ }
                        mant = Math.scalb(mant, if (eneg) -e else e)
                        j = k
                    }
                }
                val neg = numStart < bodyStart && s[numStart] == '-'
                val v = if (neg) -mant else mant
                return Parsed(v, j, v.isInfinite(), false)
            }
            // "0x" with no hex digits: just the 0
        }

        var j = i
        var digits = false
        var nonzero = false
        while (j < s.length && s[j].isAsciiDigit()) { if (s[j] != '0') nonzero = true; j++; digits = true }
        if (j < s.length && s[j] == '.') {
            var k = j + 1
            var frac = false
            while (k < s.length && s[k].isAsciiDigit()) { if (s[k] != '0') nonzero = true; k++; frac = true }
            if (digits || frac) { j = k; digits = true }
        }
        if (!digits) return null
        if (j < s.length && (s[j] == 'e' || s[j] == 'E')) {
            var k = j + 1
            if (k < s.length && (s[k] == '+' || s[k] == '-')) k++
            if (k < s.length && s[k].isAsciiDigit()) {
                while (k < s.length && s[k].isAsciiDigit()) k++
                j = k
            }
        }
        val text = s.substring(numStart, j)
        val v = text.toDouble()
        val overflow = v.isInfinite()
        val underflow = nonzero && (v == 0.0 || abs(v) < java.lang.Double.MIN_NORMAL)
        return Parsed(v, j, overflow, underflow)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    /** C's round(): halves go away from zero. */
    fun cRound(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val t = if (x < 0) -floor(-x) else floor(x)
        val diff = abs(x - t)
        return if (diff >= 0.5) t + (if (x < 0) -1.0 else 1.0) else t
    }
}
