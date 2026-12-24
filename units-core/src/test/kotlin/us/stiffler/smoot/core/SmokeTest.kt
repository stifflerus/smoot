package us.stiffler.smoot.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SmokeTest {
    private val units = Units(Database.loadBundled(locale = "C"))

    @Test fun loadsWithoutErrors() {
        assertTrue(units.db.unitCount > 2000, "units: ${units.db.unitCount}")
        assertEquals(emptyList(), units.db.loadErrors)
    }

    @Test fun feetToCm() {
        assertEquals("\t* 91.44\n\t/ 0.010936133", units.convert("3 ft", "cm").text)
    }

    /** GNU units crashes on these (-r, everything rounds to zero), so the golden test can't cover them. */
    @Test fun unitListRoundedToZero() {
        val u = Units(Database.loadBundled(locale = "C"), verbose = 2, round = true)
        assertEquals("\t0.4 in = 0 in (rounded down to nearest in) ", u.convert("0.4 in", "ft;in").text)
        assertEquals("\t0.01 in = 0 * 1|8 in (rounded down to nearest 1|8 in) ", u.convert("0.01 in", "ft;1|8 in").text)
        assertEquals("\t0.4 in = 0 in (rounded down to nearest in) ", u.convert("0.4 in", "in;").text)
        u.verbose = 0
        assertEquals("0;+", u.convert("0.4 in", "ft;in").text)
    }

    /**
     * As GNU units 2.27 answers the same lines at its prompts. The golden test can't cover them,
     * since comments aren't recognized in command line arguments.
     */
    @Test fun commentsAreIgnored() {
        val u = Units(Database.loadBundled(locale = "C"), verbose = 2)
        fun check(expected: String, have: String, want: String = "") = assertEquals(expected, u.convert(have, want).text, "$have -> $want")
        check("\t3 ft = 91.44 cm\n\t3 ft = (1 / 0.010936133) cm", "3 ft # hi", "cm # there")
        check("\t3 ft = 91.44 cm\n\t3 ft = (1 / 0.010936133) cm", "3 ft#x", "cm#y")
        check("        Definition: 0.9144 m", "3 ft", "# only")
        check("        Definition: 3", "3 # ; a")
        check("\ttempF(75) = tempC(23.888889)", "tempF(75) # a;b", "tempC # c")
        check("\t170 cm = 5 ft + 6.9291339 in", "170 cm", "ft;in # z")
        assertEquals("Unknown unit 'foo'", u.convert("3 foo # x").text)
        // A comment isn't part of a variable's value.
        u.convert("_a = 3 ft # v")
        check("        Definition: 3 ft = 0.9144 m", "_a")
        u.convert("_c := 2 _a # now")
        check("        Definition: 1.8288 m", "_c")
        assertEquals(null, u.defineVariable("_d", "4 ft # desk = wide"))
        check("        Definition: 4 ft = 1.2192 m", "_d")
        assertEquals("No value", u.variableError("_e", "# x"))
    }

    @Test fun formatG() {
        assertEquals("0.010936133", CNumbers.formatG(1 / 91.44))
        assertEquals("1e+20", CNumbers.formatG(1e20))
        assertEquals("1.5e-07", CNumbers.formatG(1.5e-7))
        assertEquals("123456.79", CNumbers.formatG(123456.789))
        assertEquals("0.0001", CNumbers.formatG(1e-4))
    }

    @Test fun previousResult() {
        val u = Units(Database.loadBundled(locale = "C"))
        u.convert("3 ft", "cm")
        assertEquals("\t* 0.9144\n\t/ 1.0936133", u.convert("_", "m").text)
        assertEquals("\t* 1.8288\n\t/ 0.54680665", u.convert("2 _", "m").text)
        u.convert("tempF(212)", "tempC")
        assertEquals("        Definition: 100", u.convert("_", "").text)
    }

    @Test fun previewChangesNothing() {
        val u = Units(Database.loadBundled(locale = "C"))
        u.convert("3 ft", "cm")
        u.convert("5 kg", "", commit = false)
        assertEquals("\t* 0.9144\n\t/ 1.0936133", u.convert("_", "m").text)
        assertEquals(Answer.Kind.VARIABLE, u.convert("_v = 2 m", "", commit = false).kind)
        assertEquals("Unknown unit '_v'", u.convert("_v", "").text)
    }

    @Test fun variables() {
        val u = Units(Database.loadBundled(locale = "C"))
        assertEquals(Answer.Kind.VARIABLE, u.convert("_room = 12 ft 15 ft", "").kind)
        assertEquals("\t* 16.722547\n\t/ 0.059799502", u.convert("_room", "m^2").text)
        assertEquals(Answer.Kind.ERROR, u.convert("room = 3", "").kind)
    }

    @Test fun errorPositions() {
        val a = units.convert("3 ft +", "cm")
        assertEquals(Answer.Kind.ERROR, a.kind)
        assertEquals(Answer.Field.HAVE, a.errorField)
        assertEquals(6, a.errorPosition)
        val b = units.convert("3 ft", "foo")
        assertEquals("Unknown unit 'foo'", b.text)
        assertEquals(Answer.Field.WANT, b.errorField)
    }

    @Test fun britishEnglishUnits() {
        val gb = Units(Database.loadBundled(locale = "en_GB"))
        assertEquals("\t* 4.54609\n\t/ 0.21996925", gb.convert("gallon", "liter").text)
        val us = Units(Database.loadBundled(locale = "en_US"))
        assertEquals("\t* 3.7854118\n\t/ 0.26417205", us.convert("gallon", "liter").text)
    }

    @Test fun unitSystem() {
        val g = Units(Database.loadBundled(locale = "C", env = mapOf("UNITS_SYSTEM" to "gaussian")))
        assertEquals("        Definition: sqrt(dyne cm^2/k_C) = 1 sqrt_cm^3 sqrt_g / s", g.convert("statcoulomb").text)
        assertEquals("(Gaussian)", g.db.promptPrefix)
    }

    @Test fun conformableAndSearch() {
        val list = assertNotNull(units.conformable("ft"))
        val names = list.map { it.name }
        assertTrue("inch" in names && "parsec" in names && "m" in names)
        assertTrue("kg" !in names)
        assertTrue(units.search("gallon").any { it.name == "brgallon" })
    }

    @Test fun performance() {
        // Loading and conversion run on a phone; keep an eye on their cost on the JVM.
        val t0 = System.nanoTime()
        val db = Database.loadBundled(locale = "C")
        val t1 = System.nanoTime()
        val u = Units(db)
        repeat(200) { u.convert("furlongs per fortnight", "mph") }
        val t2 = System.nanoTime()
        u.conformable("J")
        val t3 = System.nanoTime()
        println("load %.0f ms, convert %.2f ms each, conformable %.0f ms".format((t1 - t0) / 1e6, (t2 - t1) / 200e6, (t3 - t2) / 1e6))
    }
}
