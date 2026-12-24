package us.stiffler.smoot.core

/**
 * Rebuilds the data files that GNU units' `units_cur` script does, from the same sources:
 *
 * - `currency.units`: exchange rates from exchangerate-api.com's open endpoint, no key needed
 *   ([SOURCE_URL]). The list of currencies, their names and the fixed definitions (euro legacy
 *   currencies, pegged aliases) come from the bundled file, which `units_cur` wrote from the same
 *   table. As in `units_cur`, a currency the server has no rate for is dropped.
 * - `crypto.units`: cryptocurrency prices from CoinGecko ([CRYPTO_URL]).
 * - `metal_prices.units`: precious metal prices from Packetizer ([SPOT_PRICES_URL]).
 *
 * This class does no networking: the app downloads the JSON and passes it in.
 */
object CurrencyUpdater {
    const val SOURCE_URL = "https://open.er-api.com/v6/latest/USD"
    const val SOURCE_NAME = "exchangerate-api.com (USD base)"
    const val SPOT_PRICES_URL = "https://services.packetizer.com/spotprices/?f=json"
    private const val COINGECKO = "https://api.coingecko.com/api/v3/coins/markets"

    /** The coins `units_cur` asks for. */
    const val CRYPTO_URL = COINGECKO + "?ids=" +
        "bitcoin,ethereum,tether,usd-coin,binancecoin,solana,ripple,cardano,dogecoin,polkadot,avalanche-2,chainlink," +
        "polygon-ecosystem-token,litecoin,bitcoin-cash,stellar,monero,uniswap,aave,maker,dai,arbitrum,optimism," +
        "shiba-inu,cosmos,algorand,hedera-hashgraph,tron,ethereum-classic,filecoin,aptos" +
        "&vs_currency=usd&order=market_cap_desc&sparkline=false"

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

    /** A cryptocurrency: its unit name, its code, and its price and market capitalization in US$. */
    class Coin(val name: String, val symbol: String, val price: String, val marketCap: Double)

    /**
     * Reads CoinGecko's market data as `units_cur` does, naming the units after the coins
     * ("Bitcoin Cash" is `bitcoin_cash`). A coin without a price is skipped. Throws
     * [FormatException] for a reply that is not a list of coins or has no prices.
     */
    fun parseCoins(json: String): List<Coin> {
        val list = parseJson(json, "cryptocurrency") as? List<*> ?: throw FormatException("Unexpected cryptocurrency reply")
        val coins = list.mapNotNull { item ->
            val coin = item as? Map<*, *> ?: return@mapNotNull null
            val name = (coin["name"] as? String)?.lowercase()?.replace(Regex(""" *\(.*\)"""), "")?.replace(Regex("[^a-z]"), "_")
            val symbol = (coin["symbol"] as? String)?.uppercase()
            val price = coin["current_price"] as? Json.Number
            if (name.isNullOrEmpty() || symbol.isNullOrEmpty() || price == null) return@mapNotNull null
            Coin(name, symbol, Json.pyStr(price), Math.rint((coin["market_cap"] as? Json.Number)?.toDouble() ?: 0.0))
        }
        if (coins.isEmpty()) throw FormatException("No cryptocurrency prices in reply")
        return coins
    }

    private fun parseJson(json: String, what: String): Any? = try {
        Json.parse(json)
    } catch (e: Json.ParseException) {
        throw FormatException("Unreadable $what reply")
    }

    private fun jsonObject(json: String, what: String): Map<String, Any?> {
        val value = parseJson(json, what)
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
     * and [rates], dated [date] (ISO yyyy-mm-dd).
     */
    fun generate(template: String, rates: Rates, date: String): String {
        val lines = template.lines()
        val ratesStart = lines.indexOfFirst { it.startsWith("# Currency exchange rates") }
        if (ratesStart < 0) throw FormatException("Unexpected currency.units layout")

        fun pairs(part: List<String>) = part
            .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("!") }
            .map { it.substringBefore(' ') to it.substringAfter(' ').trim(' ') }
        val codes = pairs(lines.subList(0, ratesStart))
        val definitions = pairs(lines.subList(ratesStart, lines.size)).toMap()

        val currencies = codes.map { (code, name) -> Currency(code, name, definitions[name] ?: "") }
        for (c in currencies) {
            when {
                c.code == rates.base -> c.definition = PRIMITIVE
                c.definition.contains('!') || FETCHED.matches(c.definition) || c.definition.isEmpty() ->
                    c.definition = rates.rates[c.code]?.let { "1|$it ${rates.base}" } ?: ""
            }
        }
        val kept = currencies.filter { it.definition.isNotEmpty() }

        val maxLen = kept.maxOf { it.name.length } + 2
        return buildString {
            append("# ISO Currency Codes\n\n")
            for (c in kept) append(c.code.padEnd(23)).append(c.name).append('\n')
            append("\n# Currency exchange rates \n\n")
            append("!message Currency exchange rates from ").append(SOURCE_NAME).append(" on ").append(date).append("\n\n")
            for (c in kept) append(c.name.padEnd(maxLen)).append(c.definition).append('\n')
            append('\n')
        }
    }

    /**
     * Writes `metal_prices.units` in `units_cur`'s format from the [prices] of [parseSpotPrices],
     * dated [date]. A metal without a price keeps its definition from [previous], the file being replaced.
     */
    fun generateMetals(prices: Map<String, String>, date: String, previous: String): String {
        val old = definitions(previous)
        val lines = METALS.mapNotNull { metal ->
            val name = metal + "price"
            (prices[metal]?.let { "$it US$/troyounce" } ?: old[name])?.let { name.padEnd(19) + it }
        }
        return "# Precious metals prices from Packetizer (services.packetizer.com/spotprices)\n\n" +
            "!message Precious metals prices from packetizer.com on $date\n\n" +
            lines.joinToString("\n") + "\n\n"
    }

    /**
     * Writes `crypto.units` in `units_cur`'s format from [coins], dated [date]. A coin of [previous],
     * the file being replaced, that is missing from them keeps its definitions, so that no unit disappears.
     */
    fun generateCrypto(coins: List<Coin>, date: String, previous: String): String {
        // units_cur lines up the decimal points.
        val numbers = coins.map { coin ->
            // units_cur strips the zeros of an exponent too, which would turn 1.5e-10 into 1.5e-1.
            val fraction = coin.price.substringAfter('.', "").let { if ('e' in it) it else it.trimEnd('0') }
            coin.price.substringBefore('.') to fraction
        }
        val left = numbers.maxOf { it.first.length }
        val right = "US$".length + numbers.maxOf { it.second.length }
        val fresh = coins.flatMap { listOf(it.name, it.symbol) }.toSet()
        val old = definitions(previous).filterKeys { it !in fresh }
        return buildString {
            append("# From ").append(COINGECKO).append("\n\n")
            append("!message Crypto prices from coingecko.com on ").append(date).append("  \n\n")
            for (c in coins) append(c.symbol.padEnd(23)).append(' ').append(c.name).append('\n')
            append("\n# Selected crypto values with market capitalization\n")
            for ((coin, number) in coins.zip(numbers)) {
                val (whole, fraction) = number
                append('\n').append(coin.name.padEnd(23)).append(' ').append(whole.padStart(left))
                if (fraction.isEmpty()) append(' ').append("US$".padEnd(right + 1))
                else append('.').append(fraction).append(' ').append("US$".padEnd(right - fraction.length))
                append("    # $").append(rounded(coin.marketCap))
            }
            append("    \n")
            if (old.isNotEmpty()) {
                append("\n# Not in the latest reply\n\n")
                for ((name, definition) in old) append(name.padEnd(23)).append(' ').append(definition).append('\n')
            }
        }
    }

    /** An amount as `units_cur` rounds it for a comment, e.g. "1367 billion". */
    private fun rounded(n: Double): String = when {
        n < 1e6 -> Json.pyRepr(n)
        n < 1e9 -> "${Math.rint(n / 1e6).toLong()} million"
        n < 1e10 -> "${Json.pyRepr(Math.rint(n / 1e7) / 100)} billion"
        n < 1e11 -> "${Json.pyRepr(Math.rint(n / 1e8) / 10)} billion"
        else -> "${Math.rint(n / 1e9).toLong()} billion"
    }

    /** The definitions in a data file by unit name, without comments. */
    private fun definitions(file: String): Map<String, String> = file.lines()
        .map { it.substringBefore('#').trim() }
        .filter { ' ' in it && !it.startsWith("!") }
        .associate { it.substringBefore(' ') to it.substringAfter(' ').trim(' ') }

    /** The files a [splitOldFile] makes of one. */
    class SplitFile(val currency: String, val crypto: String, val metals: String)

    /**
     * Until GNU units 2.26, `currency.units` ended with the prices of bitcoin and the metals. The
     * database now reads those from files of their own, after `currency.units`, so prices left in
     * an old download would lose to the bundled ones. Moves them to such files: the metals dated
     * [pricesDate], and bitcoin among the coins of [bundledCrypto], which keeps the date of the others.
     * Null if [file] has the present layout.
     */
    fun splitOldFile(file: String, pricesDate: String, bundledCrypto: String, bundledMetals: String): SplitFile? {
        if ("# Precious metals prices" !in file) return null
        val old = definitions(file)
        val rates = file.substringBefore("# Precious metals prices").lines().filterNot { it.startsWith("bitcoin ") }
        val metals = METALS.mapNotNull { metal -> old[metal + "price"]?.let { metal to it.substringBefore(' ') } }.toMap()
        val bitcoin = old["bitcoin"]
        val crypto = if (bitcoin == null) bundledCrypto else bundledCrypto.lines()
            .joinToString("\n") { if (it.startsWith("bitcoin ")) "bitcoin".padEnd(24) + bitcoin else it }
        return SplitFile(
            rates.joinToString("\n").trimEnd('\n') + "\n\n",
            crypto,
            generateMetals(metals, pricesDate, bundledMetals),
        )
    }

    /** The "Currency exchange rates from … on …" line of a loaded database, if any. */
    fun ratesMessage(db: Database): String? = db.messages.lastOrNull { it.startsWith("Currency exchange rates from") }

    /** The date of the "Crypto prices from … on …" line of a loaded database, if any (ISO yyyy-mm-dd). */
    fun cryptoDate(db: Database): String? = priceDate(db, "Crypto prices from")

    /** The date of the "Precious metals prices from … on …" line of a loaded database, if any (ISO yyyy-mm-dd). */
    fun metalsDate(db: Database): String? = priceDate(db, "Precious metals prices from")

    private fun priceDate(db: Database, start: String): String? =
        db.messages.lastOrNull { it.startsWith(start) }?.let { Regex("""\d{4}-\d\d-\d\d""").find(it)?.value }
}
