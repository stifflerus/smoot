package us.stiffler.smoot

import android.content.Context
import androidx.core.content.edit
import us.stiffler.smoot.core.CurrencyUpdater
import us.stiffler.smoot.core.Database
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset

/**
 * Downloads current exchange rates from exchangerate-api.com's open endpoint and bitcoin and
 * precious metal prices from Packetizer, writes a new `currency.units` (as GNU units'
 * units_cur does) to app storage, and hands it to the database in place of the bundled file.
 * Without a download the bundled file is used.
 */
class CurrencyRepository(context: Context) {
    private val file = File(context.filesDir, "currency.units")

    /** The last exchange-rate reply, reused to refresh prices while the rates are current. */
    private val ratesFile = File(context.filesDir, "currency-rates.json")
    private val prefs = context.getSharedPreferences("currency", Context.MODE_PRIVATE)

    sealed interface Outcome {
        /**
         * A new file was saved. [ratesCurrentUntil] is set when the saved exchange rates were
         * still the newest and only the prices were refreshed. [pricesProblem] says why bitcoin
         * or metal prices could not be updated (their previous values were kept), if so.
         */
        data class Updated(val ratesCurrentUntil: Instant? = null, val pricesProblem: String? = null) : Outcome

        /** The saved rates are the newest the server has; nothing was downloaded. */
        data class AlreadyCurrent(val nextUpdate: Instant) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** The downloaded `currency.units`, or null to use the bundled one. */
    fun downloadedFile(): String? = if (file.exists()) file.readText() else null

    suspend fun refresh(now: Instant = Instant.now()): Outcome = withContext(Dispatchers.IO) {
        try {
            // The open endpoint updates once a day and rate-limits clients that ask more often:
            // while the saved rates are current, reuse them and refresh only the prices.
            val next = prefs.getLong(KEY_NEXT_UPDATE, 0L)
            val ratesCurrent = file.exists() && now.epochSecond < next
            val ratesJson = when {
                !ratesCurrent -> fetch(CurrencyUpdater.SOURCE_URL)
                ratesFile.exists() -> ratesFile.readText()
                else -> return@withContext Outcome.AlreadyCurrent(Instant.ofEpochSecond(next))
            }
            val rates = CurrencyUpdater.parse(ratesJson)

            // Prices come from a different service; a failure there keeps the previous prices.
            val problems = mutableListOf<String>()
            fun <T> price(url: String, parse: (String) -> T): T? = try {
                parse(fetch(url))
            } catch (e: CurrencyUpdater.FormatException) {
                problems += e.message ?: "unexpected reply"
                null
            } catch (e: java.io.IOException) {
                problems += "no connection to Packetizer (${e.javaClass.simpleName})"
                null
            }
            val metals = price(CurrencyUpdater.SPOT_PRICES_URL, CurrencyUpdater::parseSpotPrices)
            val bitcoin = price(CurrencyUpdater.BITCOIN_URL, CurrencyUpdater::parseBitcoin)
            if (ratesCurrent && metals == null && bitcoin == null) {
                return@withContext Outcome.Failed(problems.distinct().joinToString("; "))
            }

            val date = Instant.ofEpochSecond(rates.lastUpdate).atZone(ZoneOffset.UTC).toLocalDate().toString()
            val bundled = Database.bundledFile("currency.units")!!
            val previous = if (file.exists()) file.readText() else bundled
            val text = CurrencyUpdater.generate(bundled, rates, date, metals, bitcoin, previous)
            // Check that the new file loads before replacing the old one.
            val check = Database.loadBundled(overrides = mapOf("currency.units" to text))
            if (check.loadErrors.isNotEmpty()) return@withContext Outcome.Failed(check.loadErrors.first())
            if (!replace(file, text)) return@withContext Outcome.Failed("Could not save the rates")
            if (!ratesCurrent) {
                replace(ratesFile, ratesJson)
                prefs.edit { putLong(KEY_NEXT_UPDATE, rates.nextUpdate) }
            }
            Outcome.Updated(
                ratesCurrentUntil = if (ratesCurrent) Instant.ofEpochSecond(next) else null,
                pricesProblem = problems.distinct().joinToString("; ").ifEmpty { null },
            )
        } catch (e: CurrencyUpdater.FormatException) {
            Outcome.Failed(e.message ?: "Unexpected reply")
        } catch (e: java.io.IOException) {
            Outcome.Failed("No connection to the rates server (${e.javaClass.simpleName})")
        }
    }

    private fun replace(target: File, text: String): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        return tmp.renameTo(target)
    }

    companion object {
        private const val KEY_NEXT_UPDATE = "next_update"

        /** Downloads a URL as text. Tests replace it to serve fixture data. */
        @Volatile
        var fetch: (String) -> String = ::httpGet

        private fun httpGet(url: String): String {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("Accept", "application/json")
                if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
                return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                conn.disconnect()
            }
        }
    }
}
