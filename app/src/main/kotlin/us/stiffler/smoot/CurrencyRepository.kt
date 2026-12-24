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
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Downloads exchange rates from exchangerate-api.com's open endpoint, cryptocurrency prices from
 * CoinGecko and precious metal prices from Packetizer, writes each to a data file of its own in app
 * storage (as GNU units' units_cur does), and hands these to the database in place of the bundled
 * files. A file that hasn't been downloaded is the bundled one.
 */
class CurrencyRepository(context: Context) {
    private val dir = context.filesDir
    private val prefs = context.getSharedPreferences("currency", Context.MODE_PRIVATE)

    /** How one source went in a [refresh]. */
    sealed interface Step {
        /** New data was saved. */
        data object Updated : Step

        /** The saved data is the newest the server has; checked again after [next]. */
        data class Current(val next: Instant) : Step
        data class Failed(val message: String) : Step
    }

    /** The result of a [refresh] for each source. */
    data class Outcome(val rates: Step, val crypto: Step, val metals: Step) {
        val updated: Boolean get() = rates is Step.Updated || crypto is Step.Updated || metals is Step.Updated
    }

    /** The downloaded data files by name. */
    fun downloadedFiles(): Map<String, String> {
        splitOldFile()
        return FILES.map { it to File(dir, it) }.filter { (_, file) -> file.exists() }.associate { (name, file) -> name to file.readText() }
    }

    /** Gives the prices that earlier versions kept in currency.units files of their own. */
    private fun splitOldFile() {
        val file = File(dir, CURRENCY)
        if (!file.exists()) return
        val crypto = Database.bundledFile(CRYPTO)!!
        val metals = Database.bundledFile(METALS)!!
        // Not set if only exchange rates were ever downloaded: the prices are then older than the bundled ones.
        val pricesDate = prefs.getLong(KEY_PRICES_DATE, -1L).takeIf { it >= 0 }?.let(LocalDate::ofEpochDay)
        val split = CurrencyUpdater.splitOldFile(file.readText(), pricesDate.toString(), crypto, metals) ?: return
        if (pricesDate != null) {
            if (!File(dir, CRYPTO).exists()) replace(File(dir, CRYPTO), split.crypto)
            if (!File(dir, METALS).exists()) replace(File(dir, METALS), split.metals)
        }
        File(dir, "currency-rates.json").delete() // was needed to rebuild the file with new prices
        // Last, so that this is done again if the app stops halfway.
        replace(file, split.currency)
    }

    /** Updates the data from each source. Each can fail on its own; the others are still saved. */
    suspend fun refresh(now: Instant = Instant.now(), today: LocalDate = LocalDate.now()): Outcome = withContext(Dispatchers.IO) {
        splitOldFile()
        // The open endpoint updates once a day and rate-limits clients that ask more often.
        val next = prefs.getLong(KEY_NEXT_UPDATE, 0L)
        val rates = if (File(dir, CURRENCY).exists() && now.epochSecond < next) {
            Step.Current(Instant.ofEpochSecond(next))
        } else {
            var newNext = 0L
            update(CURRENCY, CurrencyUpdater.SOURCE_URL) { json, _ ->
                val rates = CurrencyUpdater.parse(json)
                newNext = rates.nextUpdate
                val date = Instant.ofEpochSecond(rates.lastUpdate).atZone(ZoneOffset.UTC).toLocalDate()
                CurrencyUpdater.generate(Database.bundledFile(CURRENCY)!!, rates, date.toString())
            }.also { if (it is Step.Updated) prefs.edit { putLong(KEY_NEXT_UPDATE, newNext) } }
        }
        val crypto = update(CRYPTO, CurrencyUpdater.CRYPTO_URL) { json, previous ->
            CurrencyUpdater.generateCrypto(CurrencyUpdater.parseCoins(json), today.toString(), previous)
        }
        val metals = update(METALS, CurrencyUpdater.SPOT_PRICES_URL) { json, previous ->
            CurrencyUpdater.generateMetals(CurrencyUpdater.parseSpotPrices(json), today.toString(), previous)
        }
        Outcome(rates, crypto, metals)
    }

    /** Downloads [url] and saves what [generate] makes of the reply and the present file as the data file [name]. */
    private fun update(name: String, url: String, generate: (reply: String, previous: String) -> String): Step = try {
        val file = File(dir, name)
        val text = generate(fetch(url), if (file.exists()) file.readText() else Database.bundledFile(name)!!)
        // Check that the new file loads before replacing the old one.
        val error = Database.loadBundled(overrides = mapOf(name to text)).loadErrors.firstOrNull()
            ?: if (replace(file, text)) null else "could not save the file"
        if (error == null) Step.Updated else Step.Failed(error)
    } catch (e: CurrencyUpdater.FormatException) {
        Step.Failed(e.message ?: "unexpected reply")
    } catch (e: java.io.IOException) {
        Step.Failed(e.message ?: e.javaClass.simpleName)
    }

    private fun replace(target: File, text: String): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        return tmp.renameTo(target)
    }

    companion object {
        private const val KEY_NEXT_UPDATE = "next_update"

        /** When earlier versions last downloaded prices. */
        private const val KEY_PRICES_DATE = "prices_date"

        private const val CURRENCY = "currency.units"
        private const val CRYPTO = "crypto.units"
        private const val METALS = "metal_prices.units"
        private val FILES = listOf(CURRENCY, CRYPTO, METALS)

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
