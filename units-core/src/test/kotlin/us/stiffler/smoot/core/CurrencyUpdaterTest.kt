package us.stiffler.smoot.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CurrencyUpdaterTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val fixture = resource("er-api-latest-usd.json")

    /**
     * The units_cur-*.units files are what the units_cur script of GNU units 2.27 wrote for the same
     * replies (its network calls stubbed to serve the JSON fixtures). The exchange rate fixture
     * drops ZWL and adds an unknown code, XYZ.
     */
    @Test fun generatesTheSameFilesAsUnitsCur() {
        assertEquals(resource("units_cur-currency.units"), CurrencyUpdater.generate(bundled("currency.units"), CurrencyUpdater.parse(fixture), "2026-12-23"))
        assertEquals(resource("units_cur-crypto.units"), CurrencyUpdater.generateCrypto(coins, "2026-12-23", previous = ""))
        val metals = CurrencyUpdater.parseSpotPrices(resource("packetizer-spotprices.json"))
        assertEquals(mapOf("gold" to "2650.40", "silver" to "30.12", "platinum" to "1001.50"), metals)
        assertEquals(resource("units_cur-metal_prices.units"), CurrencyUpdater.generateMetals(metals, "2026-12-23", previous = ""))
    }

    private fun bundled(name: String) = Database.bundledFile(name)!!
    private val coins get() = CurrencyUpdater.parseCoins(resource("coingecko-markets.json"))

    private fun load(vararg files: Pair<String, String>) = Database.loadBundled(locale = "C", overrides = mapOf(*files))
        .also { assertTrue(it.loadErrors.isEmpty(), it.loadErrors.joinToString()) }

    private fun Database.price(have: String, want: String = "US$") =
        Units(this, verbose = 0, oneLine = true).convert(have, want).text

    @Test fun downloadedPricesReplaceTheBundledOnes() {
        val db = load(
            "crypto.units" to CurrencyUpdater.generateCrypto(coins, "2026-12-23", bundled("crypto.units")),
            "metal_prices.units" to CurrencyUpdater.generateMetals(mapOf("gold" to "2650.40"), "2026-12-23", bundled("metal_prices.units")),
        )
        assertEquals("98765", db.price("bitcoin"))
        assertEquals("98765", db.price("BTC"))
        assertEquals("6.02e-06", db.price("shiba_inu"))
        assertEquals("2650.4", db.price("troyounce goldprice"))
        assertEquals("2026-12-23", CurrencyUpdater.cryptoDate(db))
        assertEquals("2026-12-23", CurrencyUpdater.metalsDate(db))
        // Those the replies lack keep their previous prices, and still do after another update.
        assertEquals("70", db.price("troyounce silverprice"))
        assertEquals("81.79", db.price("SOL"))
        val again = CurrencyUpdater.generateCrypto(coins, "2026-12-24", CurrencyUpdater.generateCrypto(coins, "2026-12-23", bundled("crypto.units")))
        assertEquals("81.79", load("crypto.units" to again).price("SOL"))
    }

    @Test fun tinyPricesKeepTheirExponent() {
        val reply = """[{"name":"Tiny","symbol":"tny","current_price":1.5e-10,"market_cap":null},{"name":"Gone","symbol":"gon","current_price":null}]"""
        val coins = CurrencyUpdater.parseCoins(reply)
        assertEquals(listOf("tiny"), coins.map { it.name })
        assertEquals("1.5e-10", load("crypto.units" to CurrencyUpdater.generateCrypto(coins, "2026-12-23", "")).price("tiny"))
    }

    /** Until 2.26, currency.units also had the prices. */
    @Test fun pricesMoveOutOfAnOldDownload() {
        val old = """
            |# ISO Currency Codes
            |
            |USD                    US$
            |EUR                    euro
            |
            |# Currency exchange rates source 
            |
            |!message Currency exchange rates from exchangerate-api.com (USD base) on 2026-12-20
            |
            |US$                       !        # Base unit, the primitive unit of currency
            |euro                      1|0.8 USD
            |bitcoin                   90000 US$ # From services.packetizer.com/btc
            |
            |
            |# Precious metals prices from Packetizer (services.packetizer.com/spotprices)
            |
            |silverprice        29 US$/troyounce
            |goldprice          2600 US$/troyounce
            |platinumprice      990 US$/troyounce
            |
            |
        """.trimMargin()
        val split = CurrencyUpdater.splitOldFile(old, "2026-12-21", bundled("crypto.units"), bundled("metal_prices.units"))!!
        assertNull(CurrencyUpdater.splitOldFile(split.currency, "2026-12-21", bundled("crypto.units"), bundled("metal_prices.units")))
        assertTrue("price" !in split.currency && "bitcoin" !in split.currency, split.currency)
        val db = Database.loadBundled(locale = "C", overrides = mapOf("currency.units" to split.currency, "crypto.units" to split.crypto, "metal_prices.units" to split.metals))
        assertEquals("1.25", db.price("euro"))
        assertEquals("90000", db.price("bitcoin"))
        assertEquals("2155.27", db.price("ethereum"))
        assertEquals("2600", db.price("troyounce goldprice"))
        assertEquals("2026-12-21", CurrencyUpdater.metalsDate(db))
        assertEquals("2026-04-01", CurrencyUpdater.cryptoDate(db))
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
        assertFailsWith<CurrencyUpdater.FormatException> { CurrencyUpdater.parseCoins("""{"status":{"error_code":429}}""") }
        assertFailsWith<CurrencyUpdater.FormatException> { CurrencyUpdater.parseCoins("[]") }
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
            "Currency exchange rates from exchangerate-api.com (USD base) on 2026-04-01",
            assertNotNull(CurrencyUpdater.ratesMessage(bundled)),
        )
    }
}
