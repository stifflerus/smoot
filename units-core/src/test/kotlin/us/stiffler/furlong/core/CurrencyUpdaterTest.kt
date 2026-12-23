package us.stiffler.furlong.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CurrencyUpdaterTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val fixture = resource("er-api-latest-usd.json")

    /**
     * units_cur-currency.units is what GNU units' units_cur script wrote for the same JSON
     * (its network calls stubbed to serve er-api-latest-usd.json, and the bundled bitcoin and
     * metal prices). The fixture drops ZWL and adds an unknown code, XYZ.
     */
    @Test fun generatesTheSameFileAsUnitsCur() {
        val rates = CurrencyUpdater.parse(fixture)
        val generated = CurrencyUpdater.generate(Database.bundledFile("currency.units")!!, rates, "2026-12-23")
        assertEquals(resource("units_cur-currency.units"), generated)
    }

    @Test fun parsesTheOpenEndpoint() {
        val rates = CurrencyUpdater.parse(fixture)
        assertEquals("USD", rates.base)
        assertEquals("3.709225", rates.rates["AED"])
        assertEquals("1", rates.rates["USD"])
        assertEquals(1766448001L, rates.lastUpdate)
        assertEquals(1766534401L, rates.nextUpdate)
        val err = assertFailsWith<CurrencyUpdater.FormatException> {
            CurrencyUpdater.parse("""{"result":"error","error-type":"unsupported-code"}""")
        }
        assertEquals("Currency server error: unsupported-code", err.message)
    }

    @Test fun downloadedFileReplacesTheBundledOne() {
        val file = CurrencyUpdater.generate(Database.bundledFile("currency.units")!!, CurrencyUpdater.parse(fixture), "2026-12-23")
        val db = Database.loadBundled(locale = "C", overrides = mapOf("currency.units" to file))
        assertTrue(db.loadErrors.isEmpty(), db.loadErrors.joinToString())
        assertEquals("Currency exchange rates from exchangerate-api.com (USD base) on 2026-12-23", CurrencyUpdater.ratesMessage(db))
        val u = Units(db, verbose = 2)
        assertEquals("\t1 US$ = 3.709225 uaedirham\n\t1 US$ = (1 / 0.2695981) uaedirham", u.convert("1 US$", "uaedirham").text)
        // Unchanged fixed definitions still work: the euro is defined in definitions.units' terms.
        assertTrue(u.convert("1 francefranc", "euro").text.contains("0.15244902 euro"))

        val bundled = Database.loadBundled(locale = "C")
        assertEquals(
            "Currency exchange rates from exchangerate-api.com (USD base) on 2024-02-18",
            assertNotNull(CurrencyUpdater.ratesMessage(bundled)),
        )
    }
}
