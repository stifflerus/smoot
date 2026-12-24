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

    /** How one source went in a [refresh]. */
    sealed interface Step {
        /** New data was saved. [problem] says what part could not be fetched and kept its previous value. */
        data class Updated(val problem: String? = null) : Step

        /** The saved data is the newest the server has; checked again after [next]. */
        data class Current(val next: Instant) : Step
        data class Failed(val message: String) : Step
    }

    /** The result of a [refresh] for each of the two sources that make up `currency.units`. */
    data class Outcome(val rates: Step, val prices: Step) {
        val updated: Boolean get() = rates is Step.Updated || prices is Step.Updated
    }

    /** The downloaded `currency.units`, or null to use the bundled one. */
    fun downloadedFile(): String? = if (file.exists()) file.readText() else null

    /** When bitcoin and metal prices were last downloaded, or null if they are the bundled ones. */
    fun pricesDate(): LocalDate? = prefs.getLong(KEY_PRICES_DATE, -1L).takeIf { it >= 0 && file.exists() }?.let(LocalDate::ofEpochDay)

    /**
     * Updates the exchange rates (exchangerate-api.com) and the bitcoin and metal prices
     * (Packetizer). Each can fail on its own; the other is still saved.
     */
    suspend fun refresh(now: Instant = Instant.now(), today: LocalDate = LocalDate.now()): Outcome = withContext(Dispatchers.IO) {
        // Exchange rates. The open endpoint updates once a day and rate-limits clients that ask
        // more often: while the saved reply is current, reuse it.
        val next = prefs.getLong(KEY_NEXT_UPDATE, 0L)
        val saved = if (file.exists() && ratesFile.exists()) ratesFile.readText() else null
        var ratesJson: String? = null
        var newRates = false
        val ratesStep: Step = if (saved != null && now.epochSecond < next) {
            ratesJson = saved
            Step.Current(Instant.ofEpochSecond(next))
        } else {
            try {
                val json = fetch(CurrencyUpdater.SOURCE_URL)
                CurrencyUpdater.parse(json)
                ratesJson = json
                newRates = true
                Step.Updated()
            } catch (e: CurrencyUpdater.FormatException) {
                ratesJson = saved
                Step.Failed(e.message ?: "unexpected reply")
            } catch (e: java.io.IOException) {
                ratesJson = saved
                Step.Failed(e.message ?: e.javaClass.simpleName)
            }
        }

        // Prices, from a different service. A price that fails keeps its previous value.
        val problems = mutableListOf<String>()
        fun <T> price(url: String, parse: (String) -> T): T? = try {
            parse(fetch(url))
        } catch (e: CurrencyUpdater.FormatException) {
            problems += e.message ?: "unexpected reply"
            null
        } catch (e: java.io.IOException) {
            problems += e.message ?: e.javaClass.simpleName
            null
        }
        val metals = price(CurrencyUpdater.SPOT_PRICES_URL, CurrencyUpdater::parseSpotPrices)
        val bitcoin = price(CurrencyUpdater.BITCOIN_URL, CurrencyUpdater::parseBitcoin)
        val problem = problems.distinct().joinToString("; ").ifEmpty { null }
        val pricesStep: Step = when {
            metals == null && bitcoin == null -> Step.Failed(problem ?: "no prices")
            // currency.units is rebuilt from an exchange-rate reply: without one, prices can't be saved.
            ratesJson == null -> Step.Failed("needs the exchange rates to be downloaded once")
            else -> Step.Updated(problem)
        }
        if (!newRates && pricesStep !is Step.Updated) return@withContext Outcome(ratesStep, pricesStep)

        val rates = CurrencyUpdater.parse(ratesJson!!)
        val date = Instant.ofEpochSecond(rates.lastUpdate).atZone(ZoneOffset.UTC).toLocalDate().toString()
        val bundled = Database.bundledFile("currency.units")!!
        val previous = if (file.exists()) file.readText() else bundled
        val keepPrices = pricesStep !is Step.Updated
        val text = CurrencyUpdater.generate(
            bundled, rates, date, metals.takeUnless { keepPrices }, bitcoin.takeUnless { keepPrices }, previous,
        )
        // Check that the new file loads before replacing the old one.
        val check = Database.loadBundled(overrides = mapOf("currency.units" to text))
        val saveError = check.loadErrors.firstOrNull() ?: if (!replace(file, text)) "could not save the file" else null
        if (saveError != null) {
            return@withContext Outcome(
                if (newRates) Step.Failed(saveError) else ratesStep,
                if (pricesStep is Step.Updated) Step.Failed(saveError) else pricesStep,
            )
        }
        prefs.edit {
            if (newRates) {
                replace(ratesFile, ratesJson!!)
                putLong(KEY_NEXT_UPDATE, rates.nextUpdate)
            }
            if (pricesStep is Step.Updated) putLong(KEY_PRICES_DATE, today.toEpochDay())
        }
        Outcome(ratesStep, pricesStep)
    }

    private fun replace(target: File, text: String): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        return tmp.renameTo(target)
    }

    companion object {
        private const val KEY_NEXT_UPDATE = "next_update"
        private const val KEY_PRICES_DATE = "prices_date"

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
