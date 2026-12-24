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

    /** Accepted and refused as by GNU units 2.27, which calls some of these "Unit reduction error". */
    @Test
    fun aVariableCannotBeDefinedInTermsOfItself() {
        val circular = "Circular unit definition"
        assertNull(units.defineVariable("_a", "3 m"))
        assertNull(units.defineVariable("_b", "2 _a"))
        assertNull(units.defineVariable("_c", "1 m + _b"))
        for (value in listOf("2 _a", "_a", "_a + 1 m", "sqrt(_a^2)", "2 _b", "_c", "m^2 / _b")) {
            assertEquals(circular, units.variableError("_a", value), value)
            assertEquals(circular, units.defineVariable("_a", value), value)
            assertEquals(circular, units.convert("_a = $value").text, value)
            assertEquals("Definition: 3 m", definition("_a"))
        }
        assertEquals("Definition: 1 m + _b = 7 m", definition("_c"))
        // A new variable has no old value to refer to.
        assertEquals("Unknown unit '_new'", units.variableError("_new", "2 _new"))
        // One saved in a loop by an earlier version can still be given a good value.
        units.restoreVariable("_a", "2 _b")
        assertEquals(circular, definition("_c").substringAfter("': "))
        assertNull(units.defineVariable("_a", "4 m"))
        assertEquals("Definition: 2 _a = 8 m", definition("_b"))
    }

    @Test
    fun aVariableCanUseThePreviousResult() {
        assertEquals("Error in '_': No previous result; '_' not set", units.variableError("_p", "_"))
        units.convert("5 m")
        assertNull(units.defineVariable("_p", "_"))
        assertNull(units.defineVariable("_sum", "_p + 1 m"))
        assertEquals("Definition: _ = 5 m", definition("_p"))
        assertEquals("Definition: _p + 1 m = 6 m", definition("_sum"))
        assertTrue(units.compatible("3 ft")!!.entries.any { it.name == "_p" })
        // It follows the latest result, also its own.
        units.convert("7 s")
        assertEquals("Definition: _ = 7 s", definition("_p"))
        units.convert("2 _p")
        assertEquals("Definition: _ = 14 s", definition("_p"))
        units.previous = null
        assertEquals("No previous result; '_' not set", definition("_p"))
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
