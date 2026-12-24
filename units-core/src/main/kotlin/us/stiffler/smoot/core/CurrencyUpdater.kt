package us.stiffler.smoot.core

/**
 * Rebuilds `currency.units` from current exchange rates, as GNU units' `units_cur` script
 * does with its default source, exchangerate-api.com's open endpoint
 * (`https://open.er-api.com/v6/latest/USD`, no key needed).
 *
 * The list of currencies, their names and the fixed definitions (euro legacy currencies,
 * pegged aliases) come from the bundled `currency.units`, which `units_cur` wrote from the
 * same table. As in `units_cur`, a currency the server has no rate for is dropped.
 *
 * Bitcoin and precious metal prices come from Packetizer, as in `units_cur`
 * ([SPOT_PRICES_URL], [BITCOIN_URL]). Each is optional: a price that could not be fetched keeps
 * its line from the previous file. This class does no networking: the app downloads the JSON
 * and passes it in.
 */
object CurrencyUpdater {
    const val SOURCE_URL = "https://open.er-api.com/v6/latest/USD"
    const val SOURCE_NAME = "exchangerate-api.com (USD base)"
    // units_cur 2.23 asks for /spotprices and /btc; Packetizer now answers those with 404 and
    // serves the same data with a trailing slash (the fix packagers apply to units_cur 2.25).
    const val SPOT_PRICES_URL = "https://services.packetizer.com/spotprices/?f=json"
    const val BITCOIN_URL = "https://services.packetizer.com/btc/?f=json"

    /** The metals `units_cur` takes from the spot prices, in the order it writes them. */
    val METALS = listOf("silver", "gold", "platinum")

    /** Exchange rates as served by the open endpoint: units of each currency per US dollar. */
    class Rates(
        val base: String,
        /** Rate per [base] by ISO code, kept as the server's number text. */
        val rates: Map<String, String>,
        /** Seconds since the epoch of the server's last and next update. */
        val lastUpdate: Long,
        val nextUpdate: Long,
    )

    class FormatException(message: String) : Exception(message)

    private val NUMBER = """-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?"""

    /** Parses the open endpoint's JSON. Throws [FormatException] for an error or unexpected reply. */
    fun parse(json: String): Rates {
        fun field(name: String, valuePattern: String) =
            Regex(""""$name"\s*:\s*($valuePattern)""").find(json)?.groupValues?.get(1)
        val result = field("result", """"[^"]*"""")?.trim('"')
        if (result != "success") {
            val error = field("error-type", """"[^"]*"""")?.trim('"') ?: "unexpected reply"
            throw FormatException("Currency server error: $error")
        }
        val base = field("base_code", """"[A-Z]{3}"""")?.trim('"') ?: throw FormatException("No base currency in reply")
        val body = Regex(""""rates"\s*:\s*\{([^}]*)\}""").find(json)?.groupValues?.get(1)
            ?: throw FormatException("No rates in reply")
        val rates = LinkedHashMap<String, String>()
        for (m in Regex(""""([A-Z]{3})"\s*:\s*($NUMBER)""").findAll(body)) rates[m.groupValues[1]] = m.groupValues[2]
        if (rates.isEmpty()) throw FormatException("No rates in reply")
        return Rates(
            base,
            rates,
            field("time_last_update_unix", NUMBER)?.toLongOrNull() ?: 0L,
            field("time_next_update_unix", NUMBER)?.toLongOrNull() ?: 0L,
        )
    }

    /**
     * Reads Packetizer's spot prices (`{"date": …, "gold": "2013.78", …}`) as `units_cur` does:
     * the price text by metal, for the metals in [METALS] with a valid number. Throws
     * [FormatException] for a reply that is not a JSON object or has none of them.
     */
    fun parseSpotPrices(json: String): Map<String, String> {
        val obj = jsonObject(json, "spot prices")
        val prices = LinkedHashMap<String, String>()
        for ((metal, price) in obj) {
            if (metal in METALS && metal !in prices && Json.pyValidFloat(price)) prices[metal] = Json.pyStr(price)
        }
        if (prices.isEmpty()) throw FormatException("No metal prices in reply")
        return prices
    }

    /** Reads Packetizer's bitcoin price (`{"usd": "51884.75", …}`): the US$ price text. */
    fun parseBitcoin(json: String): String {
        val usd = jsonObject(json, "bitcoin price")["usd"]
        if (!Json.pyValidFloat(usd)) throw FormatException("No bitcoin price in reply")
        return Json.pyStr(usd)
    }

    private fun jsonObject(json: String, what: String): Map<String, Any?> {
        val value = try {
            Json.parse(json)
        } catch (e: Json.ParseException) {
            throw FormatException("Unreadable $what reply")
        }
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?> ?: throw FormatException("Unexpected $what reply")
    }

    /** One line of the code table and the rate section, in file order. */
    private class Currency(val code: String, val name: String, var definition: String)

    /** A rate units_cur fetched (the bundled file is USD based), not a fixed definition like "1|10000 BYN". */
    private val FETCHED = Regex("""^1\|$NUMBER US(?:D|\$)$""")
    private const val PRIMITIVE = "!        # Base unit, the primitive unit of currency"

    /**
     * Writes a new `currency.units` in `units_cur`'s format from [template] (the bundled file)
     * and [rates], dated [date] (ISO yyyy-mm-dd), with the Packetizer [metals] prices (by metal
     * name, see [parseSpotPrices]) and [bitcoin] price. A price that is null or missing keeps
     * its line from [previous], the file being replaced.
     */
    fun generate(
        template: String,
        rates: Rates,
        date: String,
        metals: Map<String, String>? = null,
        bitcoin: String? = null,
        previous: String = template,
    ): String {
        val lines = template.lines()
        val ratesStart = lines.indexOfFirst { it.startsWith("# Currency exchange rates source") }
        val metalsStart = lines.indexOfFirst { it.startsWith("# Precious metals prices") }
        if (ratesStart < 0 || metalsStart < ratesStart) throw FormatException("Unexpected currency.units layout")

        fun pairs(from: Int, to: Int) = lines.subList(from, to)
            .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("!") }
            .map { it.substringBefore(' ') to it.substringAfter(' ').trim(' ') }
        val codes = pairs(0, ratesStart)
        val definitions = pairs(ratesStart, metalsStart).toMap()

        val currencies = codes.map { (code, name) -> Currency(code, name, definitions[name] ?: "") }
        for (c in currencies) {
            when {
                c.code == rates.base -> c.definition = PRIMITIVE
                c.definition.contains('!') || FETCHED.matches(c.definition) || c.definition.isEmpty() ->
                    c.definition = rates.rates[c.code]?.let { "1|$it ${rates.base}" } ?: ""
            }
        }
        val kept = currencies.filter { it.definition.isNotEmpty() }
        val old = previousPrices(previous)
        val bitcoinLine = bitcoin?.let { "$it US$ # From services.packetizer.com/btc" } ?: old["bitcoin"]
        val metalLines = METALS.map { metal ->
            metals?.get(metal)?.let { "${metal}price".padEnd(19) + "$it US$/troyounce" } ?: old["${metal}price"]?.let { "${metal}price".padEnd(19) + it }
        }

        val maxLen = kept.maxOf { it.name.length } + 2
        return buildString {
            append("# ISO Currency Codes\n\n")
            for (c in kept) append(c.code.padEnd(23)).append(c.name).append('\n')
            append("\n# Currency exchange rates source \n\n")
            append("!message Currency exchange rates from ").append(SOURCE_NAME).append(" on ").append(date).append("\n\n")
            for (c in kept) append(c.name.padEnd(maxLen)).append(c.definition).append('\n')
            if (bitcoinLine != null) append("bitcoin".padEnd(maxLen)).append(bitcoinLine).append('\n')
            append("\n\n# Precious metals prices from Packetizer (services.packetizer.com/spotprices)\n\n")
            // As units_cur, which joins the three lines, leaving an empty line for a missing metal.
            append(metalLines.joinToString("\n") { it ?: "" })
            append("\n\n")
        }
    }

    /** The bitcoin and metal price definitions of a `currency.units` file, by unit name. */
    private fun previousPrices(file: String): Map<String, String> {
        val names = setOf("bitcoin") + METALS.map { "${it}price" }
        return file.lines()
            .filter { line -> names.any { line.startsWith("$it ") } }
            .associate { it.substringBefore(' ') to it.substringAfter(' ').trim(' ') }
    }

    /** The "Currency exchange rates from … on …" line of a loaded database, if any. */
    fun ratesMessage(db: Database): String? = db.messages.lastOrNull { it.startsWith("Currency exchange rates from") }
}
