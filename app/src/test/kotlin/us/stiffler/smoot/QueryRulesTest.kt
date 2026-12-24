package us.stiffler.smoot

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import us.stiffler.smoot.ui.insertName

/** The rules for when a query is recorded and how variable names are inserted. */
class QueryRulesTest {
    @Test
    fun aConversionReplacesOnlyItsOwnDefinition() {
        val definition = HistoryEntry("3 ft", "", "0.9144 m")
        val conversion = HistoryEntry("3 ft", "cm", "91.44 cm")
        assertTrue(completesDefinition(definition, conversion))
        assertFalse(completesDefinition(conversion, definition))
        assertFalse(completesDefinition(conversion, HistoryEntry("3 ft", "in", "36 in")))
        assertFalse(completesDefinition(definition, HistoryEntry("4 ft", "cm", "121.92 cm")))
    }

    @Test
    fun findsThePreviousResultInAnExpression() {
        for (e in listOf("_", "2 _", "2_", "(_)", "_ ft", "_^2", "_2")) assertTrue(e, usesPrevious(e))
        for (e in listOf("", "3 ft", "_x", "2 _x", "_2x", "US_foot", "m_")) assertFalse(e, usesPrevious(e))
    }

    @Test
    fun findsThePreviousResultThroughVariables() {
        val variables = listOf(Variable("_p", "_"), Variable("_q", "2 _p"), Variable("_k", "3 m"), Variable("_loop", "2 _loop"))
        for (e in listOf("_", "_p", "2 _q")) assertTrue(e, usesPrevious(e, variables))
        for (e in listOf("3 ft", "2 _k", "_loop")) assertFalse(e, usesPrevious(e, variables))
    }

    @Test
    fun insertedNamesGetTheSpacesGnuUnitsNeeds() {
        assertEquals("c / _x" to 6, insertName("c / ", TextRange(4), "_x"))
        assertEquals("2 _x" to 4, insertName("2", TextRange(1), "_x"))      // "2_x" also works, but reads badly
        assertEquals("m _x" to 4, insertName("m", TextRange(1), "_x"))      // "m_x" would be one name
        assertEquals("(_x)" to 3, insertName("()", TextRange(1), "_x"))
        assertEquals("c / _x" to 6, insertName("c /", TextRange(3), "_x"))
        assertEquals("_x m" to 2, insertName("m", TextRange(0), "_x"))
        assertEquals("3 _x" to 4, insertName("3 ft", TextRange(2, 4), "_x")) // replaces the selection
        assertEquals("_x" to 2, insertName("", TextRange(0), "_x"))
    }
}
