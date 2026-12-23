package us.stiffler.furlong.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompleterTest {
    private val completer = Completer(Database.loadBundled(locale = "en_US"))

    private fun names(prefix: String) = completer.complete(prefix).map { it.name }

    @Test fun suggestsNamesStartingWithTheWord() {
        val fort = completer.complete("fortn")
        assertEquals("fortnight", fort.first().name)
        assertEquals("14 day", fort.first().definition)
        assertTrue(names("britishth").all { it.startsWith("britishth") })
        assertTrue("britishthermalunit" in names("britishth"))
    }

    @Test fun ranksCommonUnitsFirst() {
        // Many units are defined in terms of these, so they come before rarer names.
        assertEquals(listOf("gal", "gallon"), names("gal").take(2)) // "gal" (galileo) matches exactly
        assertEquals("inch", names("inc").first())
        assertEquals("meter", names("met").first())
        assertEquals("pound", names("pou").first())
        // An exact match comes first.
        assertEquals("m", names("m").first())
    }

    @Test fun includesPrefixesFunctionsAndUnitLists() {
        val kilo = completer.complete("kilo").first { it.name == "kilo" }
        assertEquals(Completer.Kind.PREFIX, kilo.kind)
        assertEquals(Completer.Kind.FUNCTION, completer.complete("tempF").first { it.name == "tempF" }.kind)
        assertEquals(Completer.Kind.UNIT_LIST, completer.complete("time").first { it.name == "time" }.kind)
    }

    @Test fun completesUnitsAfterAPrefix() {
        val s = completer.complete("kilosec").first()
        assertEquals("kilosecond", s.name)
        assertEquals("kilo- s", s.definition)
        assertEquals("millimeter", names("millimet").first())
    }

    @Test fun matchesCaseInsensitivelyAfterExactCase() {
        val hz = names("hz")
        assertTrue("Hz" in hz)
        assertTrue(names("Hz").first() == "Hz")
    }

    @Test fun findsTheWordAtTheCursor() {
        assertEquals("fort", Completer.prefixAt("3 fort", 6))
        assertEquals("ft", Completer.prefixAt("3 ft/fort", 4))
        assertEquals("fo", Completer.prefixAt("3 ft/fort", 7))
        assertNull(Completer.prefixAt("3", 1))
        assertNull(Completer.prefixAt("2.5 ", 4))
        assertNull(Completer.prefixAt("(", 1))
        assertEquals("tempF", Completer.prefixAt("tempF(75", 5))
        // A number written against a unit is not part of the name.
        assertEquals("lb", Completer.prefixAt("2lb", 3))
        assertEquals("f", Completer.prefixAt("2lbf*f", 6))
        assertEquals("kg", Completer.prefixAt("3.5kg", 5))
        assertEquals("m", Completer.prefixAt("1e3m", 4))
        assertNull(Completer.prefixAt("1e3", 3))
        assertNull(Completer.prefixAt("2lb", 1)) // cursor inside the number
    }

    @Test fun replacesOnlyTheCurrentWord() {
        assertEquals("3 fortnight" to 11, Completer.replaceWord("3 fort", 6, "fortnight"))
        // Cursor in the middle of a word: the whole word is replaced; the rest stays.
        assertEquals("furlongs per fortnight + 1" to 22, Completer.replaceWord("furlongs per fo + 1", 14, "fortnight"))
        assertEquals("tempF(75)" to 5, Completer.replaceWord("tem(75)", 3, "tempF"))
        assertEquals("2lbf*ft" to 4, Completer.replaceWord("2lb*ft", 3, "lbf"))
    }

    @Test fun isFast() {
        val start = System.nanoTime()
        repeat(1000) { completer.complete("m"); completer.complete("st") }
        val perCall = (System.nanoTime() - start) / 2000 / 1000
        assertTrue(perCall < 5_000, "completion took $perCall µs")
    }
}
