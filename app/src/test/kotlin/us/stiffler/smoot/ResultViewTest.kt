package us.stiffler.smoot

import org.junit.Assert.assertEquals
import org.junit.Test
import us.stiffler.smoot.core.Answer
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.Units

/** How the engine's text is split into the parts of a result. */
class ResultViewTest {
    private val units = Units(Database.loadBundled(), verbose = 2)

    private fun check(have: String, want: String, kind: Answer.Kind, headline: String, inverse: String?, vararg notes: String) {
        val r = ResultView.from(have, units.convert(have, want, commit = false))
        assertEquals(listOf(kind, headline, inverse, notes.toList()), listOf(r.kind, r.headline, r.inverse, r.notes))
    }

    @Test
    fun conversionsHaveAnInverse() {
        check("3 ft", "cm", Answer.Kind.CONVERSION, "91.44 cm", "(1 / 0.010936133) cm")
        check("1/2 inch", "mm", Answer.Kind.RECIPROCAL, "50.8 mm", "(1 / 0.019685039) mm")
        check("tempF(75)", "tempC", Answer.Kind.FUNCTION, "tempC(23.888889)", null)
        units.oneLine = true
        check("1/2 inch", "mm", Answer.Kind.RECIPROCAL, "50.8 mm", null)
    }

    @Test
    fun unitListNotesStayOutOfTheResult() {
        check("170 cm", "ft;in", Answer.Kind.UNIT_LIST, "5 ft + 6.9291339 in", null)
        // GNU units notes the precision limit after each unit it applies to.
        check(
            "123456789012345 mile", "mile;ft;in", Answer.Kind.UNIT_LIST, "1.2345679e+14 mile + 5000 ft", null,
            "At 15-digit precision limit",
        )
        units.round = true
        check("170 cm", "ft;in", Answer.Kind.UNIT_LIST, "5 ft + 7 in", null, "Rounded up to nearest in")
        check("170 cm", "ft;1|8 in", Answer.Kind.UNIT_LIST, "5 ft + 55|8 in", null, "Rounded down to nearest 1|8 in")
    }

    /** They all read like the first: "m vs kg". */
    @Test
    fun everyMismatchNamesBothSides() {
        for (verbose in listOf(2, 0)) {
            units.verbose = verbose
            fun sides(have: String, want: String) = ResultView.from(have, units.convert(have, want, commit = false)).let { Triple(it.kind, it.notes, it.errorField) }
            val error = Answer.Kind.CONFORMABILITY_ERROR
            assertEquals(Triple(error, listOf("1 m", "1 kg"), Answer.Field.WANT), sides("m", "kg"))
            assertEquals(Triple(error, listOf("3 m", "1 K"), Answer.Field.WANT), sides("3 m", "tempF"))
            assertEquals(Triple(error, listOf("0.3048 m", "1 kg"), Answer.Field.WANT), sides("3 m", "ft;kg"))
            assertEquals(Triple(error, listOf("3 kg", "0.3048 m"), Answer.Field.WANT), sides("3 kg", "ft;in"))
        }
    }

    @Test
    fun definitionsExplainThemselvesInNotes() {
        check("newton", "", Answer.Kind.DEFINITION, "1 kg m / s^2", null, "kg m / s^2")
        check("3 ft", "", Answer.Kind.DEFINITION, "0.9144 m", null)
        check("circlearea", "", Answer.Kind.DEFINITION, "circlearea(r) = pi r^2", null, "r has units m")
    }
}
