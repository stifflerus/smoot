package us.stiffler.smoot.core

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

    /**
     * units_cur-currency-prices.units is what units_cur wrote with the same exchange rates and
     * its Packetizer calls stubbed to serve packetizer-spotprices.json and packetizer-btc.json.
     */
    @Test fun writesPacketizerPricesAsUnitsCur() {
        val metals = CurrencyUpdater.parseSpotPrices(resource("packetizer-spotprices.json"))
        val bitcoin = CurrencyUpdater.parseBitcoin(resource("packetizer-btc.json"))
        assertEquals(mapOf("gold" to "2650.40", "silver" to "30.12", "platinum" to "1001.50"), metals)
        assertEquals("98765.43", bitcoin)
        val generated = CurrencyUpdater.generate(
            Database.bundledFile("currency.units")!!, CurrencyUpdater.parse(fixture), "2026-12-23", metals, bitcoin,
        )
        assertEquals(resource("units_cur-currency-prices.units"), generated)

        val u = Units(Database.loadBundled(locale = "C", overrides = mapOf("currency.units" to generated)), verbose = 2)
        assertEquals("\t1 bitcoin = 98765.43 US$\n\t1 bitcoin = (1 / 1.0125e-05) US$", u.convert("1 bitcoin", "US$").text)
        assertTrue(u.convert("1 troyounce goldprice", "US$").text.startsWith("\t1 troyounce goldprice = 2650.4 US$"))
    }

    @Test fun pricesThatCouldNotBeFetchedKeepTheirPreviousLines() {
        val template = Database.bundledFile("currency.units")!!
        val rates = CurrencyUpdater.parse(fixture)
        val previous = CurrencyUpdater.generate(template, rates, "2026-12-22", mapOf("silver" to "29", "gold" to "2600", "platinum" to "990"), "90000")
        // Only gold came back, and no bitcoin price.
        val next = CurrencyUpdater.generate(template, rates, "2026-12-23", mapOf("gold" to "2650.40"), null, previous)
        assertTrue("silverprice        29 US$/troyounce\ngoldprice          2650.40 US$/troyounce\nplatinumprice      990 US$/troyounce\n" in next, next)
        assertTrue("90000 US$ # From services.packetizer.com/btc" in next)
        // With nothing fetched and no previous download, the bundled prices stay.
        val fallback = CurrencyUpdater.generate(template, rates, "2026-12-23")
        assertEquals(resource("units_cur-currency.units"), fallback)
    }

    @Test fun readsPricesAsPythonWould() {
        // JSON numbers print as Python prints the floats and ints its json module returns.
        assertEquals(
            mapOf("silver" to "30.1", "gold" to "2650", "platinum" to "1001.5"),
            CurrencyUpdater.parseSpotPrices("""{"silver": 30.10, "gold": 2650, "platinum": 1001.50, "palladium": "1000", "date": "x"}"""),
        )
        // An invalid price is skipped, like units_cur does; a reply with none is an error.
        assertEquals(mapOf("gold" to "1"), CurrencyUpdater.parseSpotPrices("""{"silver": "n/a", "gold": "1"}"""))
        assertFailsWith<CurrencyUpdater.FormatException> { CurrencyUpdater.parseSpotPrices("""{"date": "x"}""") }
        assertFailsWith<CurrencyUpdater.FormatException> { CurrencyUpdater.parseSpotPrices("<html>") }
        assertEquals("98765.4", CurrencyUpdater.parseBitcoin("""{"usd": 98765.40}"""))
        assertFailsWith<CurrencyUpdater.FormatException> { CurrencyUpdater.parseBitcoin("""{"eur": "1"}""") }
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
