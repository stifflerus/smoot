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
    fun aNewQueryStartsWhenAFieldIsEmptiedOrReplaced() {
        assertTrue(startsNewQuery("cm", ""))       // cleared or backspaced to empty
        assertTrue(startsNewQuery("cm", "inch"))   // select all and type, or paste
        assertFalse(startsNewQuery("cm", "cmm"))   // typing
        assertFalse(startsNewQuery("cmm", "cm"))   // backspace
        assertFalse(startsNewQuery("ft", "2 ft"))  // typing at the start
        assertFalse(startsNewQuery("3 ft", "3 m")) // editing the middle... keeps a common prefix
        assertFalse(startsNewQuery("", "cm"))      // a new query anyway; nothing to record
        assertFalse(startsNewQuery("cm", "cm"))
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
