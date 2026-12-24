package us.stiffler.smoot.core

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

/** Run-time variables and the previous result `_`, checked against GNU units 2.27's behavior. */
class VariablesTest {
    private val units = Units(Database.loadBundled())

    private fun definition(have: String) = units.convert(have, "", commit = false).text.trim()

    @Test
    fun variablesAreTextEvaluatedOnEachUse() {
        assertNull(units.defineVariable("_a", "3 ft"))
        assertNull(units.defineVariable("_b", "2 _a"))
        assertEquals("Definition: 2 _a = 1.8288 m", definition("_b"))
        // Redefining _a changes _b, as in GNU units.
        assertNull(units.defineVariable("_a", "1 m"))
        assertEquals("Definition: 2 _a = 2 m", definition("_b"))
        assertEquals("* 0.00029979246", units.convert("c / _a", "THz", commit = false).text.trim().lines()[0])
    }

    @Test
    fun invalidNamesAreRefusedLikeGnuUnits() {
        // Accepted by GNU units 2.27: _x, _a_b, _2x, _ft, _lam_2.
        for (ok in listOf("_x", "_a_b", "_2x", "_ft", "_lam_2")) assertNull(units.variableError(ok, "3 ft"), ok)
        // Refused: "Invalid variable name: _lam2" and so on.
        for (bad in listOf("_lam2", "_x_", "_a+b", "_", "x", "_a b", "_a=b", "_a,b")) {
            assertEquals("Invalid variable name: $bad", units.variableError(bad, "3 ft"))
        }
        assertEquals("Unknown unit 'nosuchunit'", units.variableError("_x", "nosuchunit"))
        assertEquals("No value", units.variableError("_x", " "))
    }

    @Test
    fun presentValueStopsFollowingOtherVariables() {
        assertNull(units.defineVariable("_a", "3 ft"))
        assertEquals("1.8288 m", units.presentValue("2 _a"))
        units.convert("_b := 2 _a")
        units.convert("_c = 2 _a")
        assertNull(units.defineVariable("_a", "1 m"))
        assertEquals("Definition: 1.8288 m", definition("_b"))
        assertEquals("Definition: 2 _a = 2 m", definition("_c"))
        assertEquals("9.80665 m / s^2", units.presentValue("gravity"))
        assertEquals("4", units.presentValue("2+2"))
        assertNull(units.presentValue("nosuchunit"))
        // Comparisons aren't definitions.
        assertTrue(units.convert("_a == 3").isError && units.convert("_a >= 3").isError)
    }

    @Test
    fun removedVariablesAreUnknown() {
        assertNull(units.defineVariable("_gone", "5 kg"))
        units.removeVariable("_gone")
        assertTrue(units.convert("_gone", "", commit = false).text.contains("Unknown unit '_gone'"))
        // Unit definitions can't be removed this way.
        units.removeVariable("ft")
        assertEquals("Definition: foot = 12 inch = 0.3048 m", definition("ft"))
    }

    @Test
    fun previousResultRoundTripsAsText() {
        assertNull(units.previous)
        units.convert("3 ft", "cm", commit = true)
        val saved = units.previous!!
        assertEquals("0.9144 m", saved)
        units.convert("17 USD/gallon", "", commit = true)
        val money = units.previous!!

        val fresh = Units(Database.loadBundled())
        fresh.previous = saved
        assertEquals("Definition: 1.8288 m", fresh.convert("2 _", "", commit = false).text.trim())
        fresh.previous = money
        assertEquals(units.convert("_", "USD/liter", commit = false).text, fresh.convert("_", "USD/liter", commit = false).text)
        fresh.previous = null
        assertTrue(fresh.convert("_", "", commit = false).text.contains("No previous result"))
    }
}
