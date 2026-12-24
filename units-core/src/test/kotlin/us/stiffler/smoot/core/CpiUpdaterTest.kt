package us.stiffler.smoot.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CpiUpdaterTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes().toString(Charsets.UTF_8)

    /**
     * BLS replies by "start-end" window: the bundled index through January 2024, then made-up
     * months to November 2026, with October 2025 unavailable ("-") as in the real data.
     */
    private val replies = Json.parse(resource("bls-cpi-replies.json")) as Map<*, *>

    private fun replyText(window: Pair<Int, Int>): String = toJson(replies["${window.first}-${window.second}"])

    /** Re-serializes a parsed value (the fixture keeps all windows in one file). */
    private fun toJson(v: Any?): String = when (v) {
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { "\"${it.key}\":" + toJson(it.value) }
        is List<*> -> v.joinToString(",", "[", "]") { toJson(it) }
        is String -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        null -> "null"
        else -> v.toString()
    }

    @Test fun requestsTheSameWindowsAsUnitsCur() {
        val windows = CpiUpdater.windows(2026)
        assertEquals(12, windows.size)
        assertEquals(2017 to 2026, windows.first())
        assertEquals(1917 to 1926, windows[10])
        assertEquals(1913 to 1916, windows.last())
        assertEquals(listOf(2016 to 2025, 2006 to 2015), CpiUpdater.windows(2025).take(2))
        assertEquals(1913 to 1915, CpiUpdater.windows(2025).last())
        assertEquals(1913 to 1922, CpiUpdater.windows(2022).last())
        // What units_cur's json.dumps sends.
        assertEquals("""{"seriesid": ["CUUR0000SA0"], "startyear": "2017", "endyear": "2026"}""", CpiUpdater.requestBody(2017, 2026))
        assertEquals(
            """{"seriesid": ["CUUR0000SA0"], "registrationkey": "k", "startyear": "1913", "endyear": "1916"}""",
            CpiUpdater.requestBody(1913, 1916, "k"),
        )
    }

    /**
     * units_cur-cpi.units is what units_cur wrote with its BLS requests stubbed to serve
     * bls-cpi-replies.json. units_cur 2.23 copies "-" into the table, which units can't load;
     * 2.25 skips it ("units_cur now ignores invalid CPI data"). The reference comes from 2.23
     * with that check added: `if not validfloat(value): continue`.
     */
    @Test fun generatesTheSameFileAsUnitsCur() {
        val pages = CpiUpdater.windows(2026).map { CpiUpdater.parse(replyText(it)) }
        val generated = CpiUpdater.generate(pages, "2026-12-24")
        assertEquals(resource("units_cur-cpi.units"), generated)
        assertEquals(YearMonth.of(2026, 11), CpiUpdater.lastMonth(generated))

        val db = Database.loadBundled(locale = "C", overrides = mapOf("cpi.units" to generated))
        assertTrue(db.loadErrors.isEmpty(), db.loadErrors.joinToString())
        assertEquals("Consumer price index data from US BLS, 2026-12-24", CpiUpdater.message(db))
        val u = Units(db, verbose = 2)
        // 331.237 (Nov 2026) / 308.417 (Jan 2024)
        assertEquals("        Definition: 1.0739907", u.convert("USinflation_since(2024+1/12)", "").text)
    }

    @Test fun bundledFileMatchesItsMonth() {
        val bundled = Database.bundledFile("cpi.units")!!
        assertEquals(YearMonth.of(2024, 1), CpiUpdater.lastMonth(bundled))
        assertEquals("Consumer price index data from US BLS, 2024-02-18", CpiUpdater.message(Database.loadBundled(locale = "C")))
    }

    @Test fun skipsAnnualAveragesAndReportsRefusals() {
        val points = CpiUpdater.parse(replyText(2007 to 2016))
        assertEquals(120, points.size) // the M13 annual average is skipped
        assertEquals("2017.0", Json.pyRepr(points.first().year)) // December 2016
        // October 2025 has no value: skipped, so the table goes from September to November.
        val recent = CpiUpdater.parse(replyText(2017 to 2026)).map { Json.pyRepr(it.year) }
        assertTrue("2025.8333333333333" !in recent)
        assertTrue("2025.75" in recent && "2025.9166666666667" in recent)
        assertEquals(
            "Exceeded daily threshold for BLS requests",
            assertFailsWith<CpiUpdater.FormatException> { CpiUpdater.parse("""{"status":"REQUEST_NOT_PROCESSED","message":[]}""") }.message,
        )
        assertFailsWith<CpiUpdater.FormatException> { CpiUpdater.parse("<html>") }
        assertFailsWith<CpiUpdater.FormatException> { CpiUpdater.generate(listOf(emptyList()), "2026-12-24") }
    }

    @Test fun updatesMonthlyAfterThe18th() {
        val fetched = LocalDate.of(2026, 11, 3)
        assertTrue(CpiUpdater.isDue(null, fetched))
        assertFalse(CpiUpdater.isDue(fetched, LocalDate.of(2026, 11, 30)))
        assertFalse(CpiUpdater.isDue(fetched, LocalDate.of(2026, 12, 18)))
        assertTrue(CpiUpdater.isDue(fetched, LocalDate.of(2026, 12, 19)))
        assertTrue(CpiUpdater.isDue(fetched, LocalDate.of(2027, 1, 2)))
        assertEquals(LocalDate.of(2026, 12, 19), CpiUpdater.nextDue(fetched))
        assertEquals(LocalDate.of(2027, 1, 19), CpiUpdater.nextDue(LocalDate.of(2026, 12, 31)))
    }
}
