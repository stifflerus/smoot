package us.stiffler.smoot.core

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Engineering notation, which GNU units doesn't have, so there is no recorded output to compare with. */
class EngineeringTest {
    private fun eng(value: Double, digits: Int) = CNumbers.formatEngineering(value, digits)

    @Test
    fun exponentIsAMultipleOfThree() {
        assertEquals("1.235e+00", eng(1.2345678, 4))
        assertEquals("12.35e+00", eng(12.345678, 4))
        assertEquals("123.5e+00", eng(123.45678, 4))
        assertEquals("1.235e+03", eng(1234.5678, 4))
        assertEquals("123.5e+03", eng(123456.789, 4))
        assertEquals("12.35e-06", eng(0.000012345678, 4))
        assertEquals("100.0e-03", eng(0.1, 4))
        assertEquals("5.0000000e+00", eng(5.0, 8))
        assertEquals("-1.609e+03", eng(-1609.344, 4))
        assertEquals("1.0e+300", eng(1e300, 2))
    }

    @Test
    fun roundingCarriesIntoTheNextExponent() {
        assertEquals("1.000e+06", eng(999999.0, 4))
        assertEquals("999.999e+03", eng(999999.0, 6))
        assertEquals("1.00e+00", eng(0.9999, 3))
        assertEquals("100e+00", eng(99.96, 3))
        assertEquals("1e+03", eng(999.0, 1))
    }

    @Test
    fun fewDigitsAreFilledUpWithZeros() {
        assertEquals("100e+03", eng(123456.0, 1))
        assertEquals("120e+03", eng(123456.0, 2))
        assertEquals("123e+03", eng(123456.0, 3))
        assertEquals("10e+00", eng(12.0, 1))
        assertEquals("12e+00", eng(12.0, 2))
        assertEquals("2e+00", eng(1.5, 1))
    }

    @Test
    fun zeroAndNonFinite() {
        assertEquals("0.000e+00", eng(0.0, 4))
        assertEquals("0e+00", eng(0.0, 1))
        assertEquals("-0.000e+00", eng(-0.0, 4))
        assertEquals("inf", eng(Double.POSITIVE_INFINITY, 4))
        assertEquals("nan", eng(Double.NaN, 4))
    }

    /** It must show exactly the number that scientific notation shows, for any value and precision. */
    @Test
    fun sameValueAsScientific() {
        val random = Random(1)
        repeat(20_000) {
            val v = Double.fromBits(random.nextLong())
            if (!v.isFinite()) return@repeat
            val digits = random.nextInt(1, 16)
            val text = eng(v, digits)
            assertEquals(CNumbers.formatE(v, digits - 1).toBigDecimal().stripTrailingZeros(), text.toBigDecimal().stripTrailingZeros(), "$v at $digits")
            val (mantissa, exponent) = text.split('e')
            assertEquals(0, exponent.toInt() % 3, text)
            assertTrue(abs(mantissa.toDouble()) in 1.0..<1000.0, text)
        }
    }

    @Test
    fun inConversionsAndUnitLists() {
        val units = Units(Database.loadBundled(), precision = 4, verbose = 2, format = NumberFormat.ENGINEERING)
        assertEquals("\t123456.789 m = 123.5e+03 m\n\t123456.789 m = (1 / 8.100e-06) m", units.convert("123456.789 m", "m").text)
        assertEquals("\t5.5 ft = 5.000e+00 ft + 6.000e+00 in", units.convert("5.5 ft", "ft;in").text)
        assertEquals("\t1.5 cup = 3.000e+00 * 1|2 cup", units.convert("1.5 cup", "1|2 cup").text.lines().first())
    }
}
