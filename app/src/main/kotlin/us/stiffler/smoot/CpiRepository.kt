package us.stiffler.smoot

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import us.stiffler.smoot.core.CpiUpdater
import us.stiffler.smoot.core.Database
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * Downloads the US consumer price index from the BLS, writes a new `cpi.units` (as GNU units'
 * units_cur does) to app storage, and hands it to the database in place of the bundled file.
 * As in units_cur, it only downloads once BLS has had time to publish a new month.
 */
class CpiRepository(context: Context) {
    private val file = File(context.filesDir, "cpi.units")
    private val prefs = context.getSharedPreferences("cpi", Context.MODE_PRIVATE)

    sealed interface Outcome {
        data object Updated : Outcome

        /** The saved data is recent: BLS publishes monthly. Checked again from [nextDue]. */
        data class NotDue(val nextDue: LocalDate) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** The downloaded `cpi.units`, or null to use the bundled one. */
    fun downloadedFile(): String? = if (file.exists()) file.readText() else null

    suspend fun refresh(today: LocalDate = LocalDate.now()): Outcome = withContext(Dispatchers.IO) {
        val fetched = prefs.getLong(KEY_FETCHED, -1L).takeIf { it >= 0 && file.exists() }?.let(LocalDate::ofEpochDay)
        if (!CpiUpdater.isDue(fetched, today)) return@withContext Outcome.NotDue(CpiUpdater.nextDue(fetched!!))
        try {
            // About 12 requests, newest first, like units_cur.
            val replies = CpiUpdater.windows(today.year).map { (start, end) ->
                CpiUpdater.parse(post(CpiUpdater.URL, CpiUpdater.requestBody(start, end)))
            }
            val text = CpiUpdater.generate(replies, today.toString())
            // Check that the new file loads before replacing the old one.
            val check = Database.loadBundled(overrides = mapOf("cpi.units" to text))
            if (check.loadErrors.isNotEmpty()) return@withContext Outcome.Failed(check.loadErrors.first())
            val tmp = File(file.parentFile, "cpi.units.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) return@withContext Outcome.Failed("Could not save the data")
            prefs.edit { putLong(KEY_FETCHED, today.toEpochDay()) }
            Outcome.Updated
        } catch (e: CpiUpdater.FormatException) {
            Outcome.Failed(e.message ?: "Unexpected reply")
        } catch (e: java.io.IOException) {
            Outcome.Failed("No connection to the BLS (${e.javaClass.simpleName})")
        }
    }

    companion object {
        private const val KEY_FETCHED = "fetched"

        /** POSTs a JSON body and returns the reply as text. Tests replace it to serve fixture data. */
        @Volatile
        var post: (url: String, body: String) -> String = ::httpPost

        private fun httpPost(url: String, body: String): String {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 20_000
                conn.readTimeout = 30_000
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
                return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                conn.disconnect()
            }
        }
    }
}
