package us.stiffler.smoot.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompleterTest {
    private val db = Database.loadBundled(locale = "en_US")
    private val completer = Completer(db)
    private val units = Units(db)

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

    @Test fun includesBuiltInFunctions() {
        assertEquals("sqrt", names("sqr").first())
        assertEquals("sin", names("sin").first())
        val sqrt = completer.list("sqr", null).first()
        assertEquals(Completer.Suggestion("sqrt", Completer.Kind.BUILTIN_FUNCTION, "square root"), sqrt)
        assertEquals(BuiltinFunction.byName.keys + setOf("sqrt", "cuberoot"), BuiltinFunction.descriptions.keys)
        for (name in BuiltinFunction.descriptions.keys) {
            assertEquals(listOf(Completer.Kind.BUILTIN_FUNCTION), completer.list(name, null).filter { it.name == name }.map { it.kind }, name)
            // Why they get parentheses: the name alone is an error in either field.
            assertTrue(units.convert(name, commit = false).isError, name)
            assertTrue(units.convert("1", name, commit = false).isError, name)
            assertTrue(!units.convert("$name(1)", commit = false).text.contains("Parse error"), name)
        }
    }

    @Test fun aPickedFunctionGetsParentheses() {
        fun pick(text: String, cursor: Int, name: String = "sqrt", kind: Completer.Kind = Completer.Kind.BUILTIN_FUNCTION) =
            Completer.insertPicked(text, cursor, Completer.Suggestion(name, kind, ""))
        assertEquals("sqrt()" to 5, pick("sqr", 3))
        assertEquals("2 sqrt() + 1" to 7, pick("2 sq + 1", 4))
        // Parentheses already there are used.
        assertEquals("sqrt(9 m^2)" to 5, pick("sq(9 m^2)", 2))
        assertEquals("sqrt (9)" to 6, pick("sq (9)", 2))
        // Functions from the data files are no different.
        assertEquals("tempF()" to 6, pick("temp", 4, "tempF", Completer.Kind.FUNCTION))
        assertEquals("tempF(75)" to 6, pick("tem(75)", 3, "tempF", Completer.Kind.FUNCTION))
    }

    @Test fun deletingTheOpeningOfEmptyParenthesesLeavesTheClosingOne() {
        assertTrue(Completer.opensNothing("tempF()", 6, "tempF)"))
        assertTrue(Completer.opensNothing("2 bmi() + 1", 6, "2 bmi) + 1"))
        assertTrue(!Completer.opensNothing("tempF(75)", 6, "tempF75)")) // not empty
        assertTrue(!Completer.opensNothing("tempF()", 6, "tempF(")) // the closing one was deleted
        assertTrue(!Completer.opensNothing("tempF()", 7, "tempF(")) // likewise
        assertTrue(!Completer.opensNothing("tempF()", 6, "tempF(7)"))
        assertTrue(!Completer.opensNothing("", 0, ""))
    }

    @Test fun aFunctionToConvertToNeedsNoParentheses() {
        assertEquals("tempF", completer.conversionTarget("tempF()"))
        for (s in listOf("tempF", "tempF(75)", "2 tempF()", "sqrt()", "ft()", "()", "")) assertEquals(s, completer.conversionTarget(s))
    }

    @Test fun aTypedOpeningParenthesisGetsItsClosingOne() {
        fun opens(old: String, start: Int = old.length, end: Int = start) =
            Completer.opensParentheses(old, start, end, old.replaceRange(start, end, "("))
        assertTrue(opens(""))
        assertTrue(opens("tempF"))
        assertTrue(opens("3 * s", 1))
        assertTrue(opens("m/*s", 2))
        assertTrue(opens("m/×s", 2))
        assertTrue(opens("sqrt()", 5)) // nested
        assertTrue(opens("3 ft", 2, 4)) // in place of the selected "ft"
        assertTrue(!opens("3 ft", 0)) // about to enclose what follows
        assertTrue(!opens("3 ft", 2))
        assertTrue(!opens("(3 ft)", 0))
        assertTrue(!opens("ft)", 2)) // closed already
        assertTrue(!Completer.opensParentheses("", 0, 0, "(3")) // pasted
        assertTrue(!Completer.opensParentheses("((", 2, 2, "(")) // deleted
    }

    @Test fun aClosingParenthesisIsNotDoubled() {
        assertTrue(Completer.closesTwice("sqrt(9)", 6, "sqrt(9))"))
        assertTrue(!Completer.closesTwice("((9)", 3, "((9))")) // still needed
        assertTrue(!Completer.closesTwice("sqrt(9)", 6, "sqrt(92)"))
        assertTrue(!Completer.closesTwice("sqrt(9)", 7, "sqrt(9))")) // none after the cursor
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

    private fun fitting(prefix: String, have: String) = completer.complete(prefix, units.compatible(have)!!)

    @Test fun everydayUnitsExist() {
        assertEquals(emptyList(), EVERYDAY_UNITS.filter { units.convert(it, commit = false).isError })
    }

    @Test fun listsEverydayCompatibleUnitsBeforeTyping() {
        assertEquals(listOf("m", "ft", "in", "cm", "mm", "km", "mile", "yd"), fitting("", "3 ft").map { it.name })
        assertEquals("kilo- m", fitting("", "3 ft").first { it.name == "km" }.definition)
        assertEquals(listOf("tempC", "tempF"), fitting("", "tempF(75)").map { it.name }.take(2))
        // Beyond the everyday ones, the names the data files use most, without dimension names.
        val area = fitting("", "1 acre")
        assertEquals(8, area.size)
        assertTrue(area.all { it.compatible } && area.none { it.name == "AREA" })
    }

    @Test fun ranksCompatibleUnitsFirst() {
        val y = fitting("y", "3 ft")
        assertEquals(listOf("yd", "yard"), y.filter { it.compatible }.map { it.name })
        assertEquals(listOf("yd", "yard"), y.take(2).map { it.name })
        assertTrue(y.any { it.name == "year" && !it.compatible })
        assertEquals(y.size, y.distinctBy { it.name }.size)
        // Prefixed units count too, and an exact match leads.
        assertEquals("cm", fitting("cm", "3 ft").first().name)
        assertTrue(fitting("kilomet", "3 ft").first { it.name == "kilometer" }.compatible)
        assertTrue(fitting("kilosec", "3 ft").none { it.compatible })
    }

    @Test fun listsEveryMatchForScrolling() {
        val feet = units.compatible("3 ft")!!
        val all = completer.list("", feet)
        assertEquals(listOf("m", "ft", "in", "cm"), all.take(4).map { it.name })
        assertTrue(all.map { it.name }.containsAll(feet.names) && all.all { it.compatible })
        assertEquals(all.size, all.distinctBy { it.name }.size)

        val yar = completer.list("yar", feet)
        assertEquals("yard", yar.first().name)
        assertTrue(yar.first { it.name == "irishyard" }.compatible) // contains it
        assertTrue(!yar.first { it.name == "yarncut" }.compatible)
        assertEquals(yar.sortedByDescending { it.compatible }, yar)
        assertEquals(yar.size, yar.distinctBy { it.name }.size)
        // Real names come before made-up prefixed ones, which are still there for "kilosec".
        assertTrue(yar.indexOfFirst { it.name == "irishyard" } < yar.indexOfFirst { it.definition.startsWith("y- ") })
        assertEquals("kilosecond", completer.list("kilosec", null).first().name)
        assertEquals("cm", completer.list("cm", feet).first().name)

        // "You have" has nothing to fit.
        assertEquals("fortnight", completer.list("fortn", null).first().name)
        assertTrue(completer.list("gallon", null).any { it.name == "usgallon" })
        assertTrue(completer.list("m", null).size <= 100)
        assertTrue(completer.list("", null).isEmpty())
    }

    @Test fun compatibleUnitsNeedAValidExpression() {
        assertNull(units.compatible("3 ft +"))
        assertTrue("furlong" in units.compatible("3 ft")!!.names)
        assertTrue("acre" !in units.compatible("3 ft")!!.names)
        // Variables come and go after the names were first measured.
        units.defineVariable("_len", "2 m")
        assertTrue("_len" in units.compatible("3 ft")!!.names)
        units.removeVariable("_len")
        assertTrue("_len" !in units.compatible("3 ft")!!.names)
    }

    @Test fun tellsAWholeUnitFromPartOfAnExpression() {
        for (text in listOf("", "cm", "3 cm", "2.5cm", "ft;in")) assertTrue(Completer.isWholeUnit(text, text.length), text)
        assertTrue(Completer.isWholeUnit("ft;in", 1))
        for (text in listOf("m/s", "kg m", "2 (ft", "ft + in")) assertTrue(!Completer.isWholeUnit(text, text.length), text)
        assertTrue(!Completer.isWholeUnit("m/s", 1))
    }

    @Test fun isFast() {
        val start = System.nanoTime()
        repeat(1000) { completer.complete("m"); completer.complete("st") }
        val perCall = (System.nanoTime() - start) / 2000 / 1000
        assertTrue(perCall < 5_000, "completion took $perCall µs")
    }

    @Test
    fun aPickedUnitGetsNoSpace() {
        fun pick(text: String, cursor: Int, name: String, kind: Completer.Kind = Completer.Kind.UNIT) =
            Completer.insertPicked(text, cursor, Completer.Suggestion(name, kind, ""))
        assertEquals("foot" to 4, pick("foo", 3, "foot"))
        assertEquals("km" to 2, pick("", 0, "km"))
        assertEquals("joule*s" to 5, pick("jou*s", 3, "joule"))
        assertEquals("foot lbf" to 4, pick("foo lbf", 3, "foot"))
        assertEquals("kilo" to 4, pick("kil", 3, "kilo", Completer.Kind.PREFIX))
    }

    @Test
    fun aPickedNameIsFinishedWhileTheCursorIsAfterIt() {
        fun finished(text: String, cursor: Int = text.length, picked: String = "3 foot") = Completer.isFinished(text, cursor, picked)
        assertTrue(finished("3 foot"))
        assertTrue(finished("3 foot*s", 6))
        assertTrue(finished("3 foot×s", 6))
        assertTrue(finished("3 foot2")) // foot^2
        assertTrue(!finished("3 foot", 4)) // back inside the name
        assertTrue(!finished("3 foo"))
        assertTrue(!finished("3 foots", 6))
        assertTrue(!finished("3 foot*s"))
        assertTrue(!finished("3 foot23"))
        assertTrue(!finished("cm32", picked = "cm3"))
    }

    @Test
    fun aNameTypedAfterAPickedOneGetsASpace() {
        fun type(typed: String, old: String = "foot", cursor: Int = old.length) =
            Completer.separate(old, cursor, old.substring(0, cursor) + typed + old.substring(cursor), "foot")
        assertEquals("foot p", type("p"))
        assertEquals("foot _x", type("_x"))
        assertEquals("foot p*s", type("p", "foot*s", 4))
        assertEquals("foot2 p", type("p", "foot2")) // "foot2p" is no unit
        for (s in listOf("^", "*", "/", ")", " ", "+", ";", "2", ".", "×", "²")) assertEquals<String?>(null, type(s), s)
        // Only for what is typed there: not elsewhere, nor when deleting what was in between.
        assertEquals(null, type("p", "foot*s", 6))
        assertEquals(null, Completer.separate("foot*s", 5, "foots", "foot"))
        assertEquals(null, Completer.separate("foot", 4, "foo", "foot"))
    }
}
