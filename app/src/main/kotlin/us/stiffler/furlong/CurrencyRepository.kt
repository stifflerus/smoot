package us.stiffler.furlong

import android.content.Context
import androidx.core.content.edit
import us.stiffler.furlong.core.CurrencyUpdater
import us.stiffler.furlong.core.Database
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset

/**
 * Downloads current exchange rates from exchangerate-api.com's open endpoint, writes a new
 * `currency.units` (as GNU units' units_cur does) to app storage, and hands it to the
 * database in place of the bundled file. Without a download the bundled file is used.
 */
class CurrencyRepository(context: Context) {
    private val file = File(context.filesDir, "currency.units")
    private val prefs = context.getSharedPreferences("currency", Context.MODE_PRIVATE)

    sealed interface Outcome {
        /** New rates were downloaded and saved. */
        data object Updated : Outcome

        /** The saved rates are the newest the server has; nothing was downloaded. */
        data class AlreadyCurrent(val nextUpdate: Instant) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** The downloaded `currency.units`, or null to use the bundled one. */
    fun downloadedFile(): String? = if (file.exists()) file.readText() else null

    suspend fun refresh(now: Instant = Instant.now()): Outcome = withContext(Dispatchers.IO) {
        // The open endpoint updates once a day and rate-limits clients that ask more often.
        val next = prefs.getLong(KEY_NEXT_UPDATE, 0L)
        if (file.exists() && now.epochSecond < next) return@withContext Outcome.AlreadyCurrent(Instant.ofEpochSecond(next))
        try {
            val rates = CurrencyUpdater.parse(fetch(CurrencyUpdater.SOURCE_URL))
            val date = Instant.ofEpochSecond(rates.lastUpdate).atZone(ZoneOffset.UTC).toLocalDate().toString()
            val text = CurrencyUpdater.generate(Database.bundledFile("currency.units")!!, rates, date)
            // Check that the new file loads before replacing the old one.
            val check = Database.loadBundled(overrides = mapOf("currency.units" to text))
            if (check.loadErrors.isNotEmpty()) return@withContext Outcome.Failed(check.loadErrors.first())
            val tmp = File(file.parentFile, "currency.units.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) return@withContext Outcome.Failed("Could not save the rates")
            prefs.edit { putLong(KEY_NEXT_UPDATE, rates.nextUpdate) }
            Outcome.Updated
        } catch (e: CurrencyUpdater.FormatException) {
            Outcome.Failed(e.message ?: "Unexpected reply")
        } catch (e: java.io.IOException) {
            Outcome.Failed("No connection to the rates server (${e.javaClass.simpleName})")
        }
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
