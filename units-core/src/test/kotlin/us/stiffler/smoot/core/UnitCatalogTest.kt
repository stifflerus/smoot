package us.stiffler.smoot.core

import us.stiffler.smoot.core.UnitCatalog.Kind
import us.stiffler.smoot.core.UnitCatalog.Piece
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnitCatalogTest {
    private val units = Units(Database.loadBundled(locale = "en_US"), verbose = 2)
    private val catalog = UnitCatalog(units)

    private fun entry(name: String) = assertNotNull(catalog.find(name), name)
    private fun details(name: String) = catalog.details(entry(name))
    private fun note(name: String) = entry(name).note
    private fun group(name: String) = entry(name).group

    @Test fun notesAreTheCommentsBesideADefinition() {
        assertEquals("Intended to be an hour's walk", note("league"))
        val smoot = assertNotNull(note("smoot"))
        assertTrue(smoot.startsWith("Created as part of an MIT fraternity prank. In 1958 Oliver Smoot was"), smoot)
        assertTrue(smoot.endsWith("rather than at the customary 6 ft spacing."), smoot)
        assertNull(note("statutemile"))
    }

    @Test fun aNoteWrittenAcrossDefinitionsBelongsToEach() {
        val palm = "The palm is a unit defined as either the width or the length of the hand"
        assertEquals(palm, note("palmwidth"))
        assertEquals(palm, note("palmlength"))
        assertEquals("width of hand", note("hand"))
        assertEquals("PS=Pferdestaerke in Germany", note("metrichorsepower"))
        assertNull(note("electrichorsepower"))
    }

    @Test fun quotationsRunOnButFormulasKeepTheirLines() {
        assertTrue("a mixture of sal ammoniac or sea salt, ice, and water" in assertNotNull(group("tempF")))
        assertTrue(catalog.entries.any { it.group.orEmpty().contains("299 792 458 m/s,\n*  the Planck") })
        assertTrue("gasmark<=1\n25 (gasmark-1)" in assertNotNull(note("gasmark")))
    }

    @Test fun theListsOfNamesMatchTheDataFiles() {
        assertEquals(emptyList(), DatabaseComments.runOnNames.filter { name -> catalog.entries.none { it.name == name } })
    }

    @Test fun aCommentDirectlyAboveADefinitionIsItsNote() {
        assertEquals("sound intensity level", note("dBSIL"))
        assertNull(group("dBSIL"))
        // "area_unitedkingdom is covered below" is about neither neighbor.
        assertNull(note("area_uganda"))
    }

    @Test fun groupsAreTheCommentsThatStandApart() {
        assertTrue(group("tempF")!!.startsWith("Fahrenheit defined his temperature scale"))
        assertNull(group("degrankine"))
        assertEquals("Shoe measures", group("shoeiron"))
        assertEquals("Cooking measures\n\nCommon abbreviations", group("tbsp"))
        // Not the definitions above it that were turned into comments.
        assertTrue(group("hms")!!.startsWith("Unit list aliases"))
        assertEquals("hydrogen: H (1) std atomic weight: [1.00784,1.00811]", group("hydrogen_1"))
        assertNull(note("hydrogen_1"))
    }

    @Test fun aGroupOfOneIsANote() {
        assertTrue(note("gasmark")!!.contains("\n25 (gasmark-1) + k_f  gasmark>=1\n"), note("gasmark"))
        assertNull(group("gasmark"))
        assertTrue(note("bmi")!!.startsWith("Body mass index"))
    }

    @Test fun formulasInNotesKeepTheirLines() {
        assertTrue("\n1/lambda = R (1/m^2 - 1/n^2).\n" in note("Rinfinity")!!, note("Rinfinity"))
    }

    @Test fun commentsFollowTheDefinitionInUse() {
        val british = UnitCatalog(Units(Database.loadBundled(locale = "en_GB")))
        assertEquals("brgallon", british.find("gallon")!!.definition)
        assertEquals("usgallon", entry("gallon").definition)
    }

    @Test fun detailsOfAUnit() {
        val smoot = details("smoot")
        assertEquals("1.7018 m", smoot.value)
        assertEquals(listOf(Piece("5 ", null), Piece("ft", "ft"), Piece(" + 7 ", null), Piece("in", "in")), smoot.definition)
        // A base unit has no definition, and what is already in base units isn't repeated.
        assertEquals(emptyList(), details("m").definition)
        assertNull(details("m").value)
        assertNull(details("catty").value)
    }

    @Test fun detailsOfOtherKinds() {
        val tempF = details("tempF")
        assertEquals(Kind.FUNCTION, tempF.entry.kind)
        assertEquals("tempF(x)", tempF.title)
        assertEquals("(x+(-32)) degF + stdtemp", tempF.definition.joinToString("") { it.text })
        assertEquals(listOf("degF", "stdtemp"), tempF.definition.mapNotNull { it.target })
        assertEquals("(tempF+(-stdtemp))/degF + 32", tempF.inverse.joinToString("") { it.text })
        assertEquals(listOf("stdtemp", "degF"), tempF.inverse.mapNotNull { it.target })
        assertEquals(listOf("defined for x >= -459.67"), tempF.parameters)

        val gasmark = details("gasmark")
        assertEquals(Kind.TABLE, gasmark.entry.kind)
        assertEquals("0.0625" to "634.67", gasmark.points.first())
        assertEquals("degR", gasmark.pointUnit)
        assertEquals("* 0.99717g/cm^3", details("brix").pointUnit)

        assertEquals(Kind.PREFIX, entry("kilo-").kind)
        assertEquals("1000", details("kilo-").value)
        assertEquals(listOf("hr", "min", "sec"), details("hms").definition.mapNotNull { it.target })
        assertEquals("square root", entry("sqrt").definition)
    }

    @Test fun everyEntryHasDetails() {
        assertEquals(catalog.entries.size, catalog.entries.distinctBy { it.name }.size)
        for (e in catalog.entries) {
            for (piece in catalog.details(e).let { it.definition + it.inverse }) {
                piece.target?.let { assertNotNull(catalog.find(it), "$it in ${e.name}") }
            }
            assertEquals(e.name, catalog.find(e.name)?.name)
        }
    }

    @Test fun findsNamesAsTheyAreUsed() {
        assertEquals("mile", entry("miles").name)
        assertEquals("century", entry("centuries").name)
        assertEquals("feet", entry("feet").name)
        val km = details("km")
        assertEquals("km", km.entry.name)
        assertEquals("1000 m", km.value)
        assertEquals(listOf("k-", "m"), km.definition.mapNotNull { it.target })
        assertNull(catalog.find("nosuchunit"))
        units.defineVariable("_x", "3 m")
        assertNull(catalog.find("_x"))
    }

    @Test fun searchesNamesThenNotes() {
        val walk = catalog.search("walk")
        assertEquals(listOf("flag", "league", "smoot"), walk.map { it.entry.name })
        assertEquals("Intended to be an hour's walk", walk[1].excerpt)
        val mile = catalog.search(" Mile ")
        assertEquals("mile", mile.first().entry.name)
        assertNull(mile.first().excerpt)
        assertTrue(mile.indexOfFirst { it.excerpt != null } > mile.indexOfLast { it.excerpt == null })
        assertEquals(listOf("hms"), catalog.search("hms", setOf(Kind.UNIT_LIST)).map { it.entry.name })
        assertTrue(catalog.search("", setOf(Kind.PREFIX)).all { it.entry.kind == Kind.PREFIX })
        assertEquals("k-", catalog.search("k").first { it.entry.kind == Kind.PREFIX }.entry.name)
    }

    @Test fun listsNamesWithLettersFirst() {
        assertEquals("A", catalog.entries.first().name)
        assertTrue(!catalog.entries.last().name.first().isLetter())
    }
}
