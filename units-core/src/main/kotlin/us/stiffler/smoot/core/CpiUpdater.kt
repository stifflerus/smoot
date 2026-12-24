package us.stiffler.smoot.core

import java.time.LocalDate

/**
 * Rebuilds `cpi.units`, the US consumer price index table behind `USdollars_in(date)` and
 * `USinflation_since(date)`, from the US Bureau of Labor Statistics, as GNU units'
 * `units_cur` script does: series CUUR0000SA0 (CPI-U, all items, not seasonally adjusted)
 * from the BLS public API v2, requested in 10-year windows back to 1913 ([windows]).
 *
 * This class does no networking: the app POSTs [requestBody] for each window to [URL] and
 * passes the replies, in window order, to [generate].
 */
object CpiUpdater {
    const val URL = "https://api.bls.gov/publicAPI/v2/timeseries/data/"
    const val SERIES = "CUUR0000SA0"

    class FormatException(message: String) : Exception(message)

    /** One monthly value: [year] is units_cur's year + month/12, [value] the index as the reply wrote it. */
    class Point(val year: Double, val value: String)

    /**
     * The (start year, end year) windows units_cur requests, newest first: ten years each,
     * ending this year, and a last, shorter one starting in 1913.
     */
    fun windows(currentYear: Int): List<Pair<Int, Int>> {
        val ends = (currentYear downTo 1913 step 10).toMutableList()
        if (ends.last() > 1912) ends += 1912
        return (0 until ends.size - 1).map { ends[it + 1] + 1 to ends[it] }
    }

    /** The JSON request for one window, as units_cur sends it. */
    fun requestBody(start: Int, end: Int, key: String = ""): String = buildString {
        append("""{"seriesid": ["$SERIES"]""")
        if (key.isNotEmpty()) append(""", "registrationkey": "${key.replace("\\", "\\\\").replace("\"", "\\\"")}"""")
        append(""", "startyear": "$start", "endyear": "$end"}""")
    }

    /**
     * Reads one BLS reply: its monthly values in reply order (newest first). Annual averages
     * and other non-monthly periods, and months without a number, are skipped, as units_cur does. Throws [FormatException]
     * when BLS refused the request (e.g. over the daily limit) or the reply is unexpected.
     */
    fun parse(json: String): List<Point> {
        val reply = try {
            Json.parse(json) as? Map<*, *>
        } catch (e: Json.ParseException) {
            null
        } ?: throw FormatException("Unexpected reply from the BLS")
        val status = reply["status"]
        if (status == "REQUEST_NOT_PROCESSED") {
            throw FormatException(
                (reply["message"] as? List<*>)?.firstOrNull()?.toString()
                    ?: "Exceeded daily threshold for BLS requests",
            )
        }
        val series = ((reply["Results"] as? Map<*, *>)?.get("series") as? List<*>)
            ?: throw FormatException((reply["message"] as? List<*>)?.firstOrNull()?.toString() ?: "No data in BLS reply")
        val points = ArrayList<Point>()
        for (s in series) {
            for (item in ((s as? Map<*, *>)?.get("data") as? List<*>).orEmpty()) {
                val m = item as? Map<*, *> ?: continue
                val period = m["period"] as? String ?: continue
                if (!(period >= "M01" && period <= "M12")) continue
                // Months BLS has no value for (written "-", e.g. October 2025, not collected
                // during the 2025 government shutdown) are skipped, as units_cur 2.25 does.
                if (!Json.pyValidFloat(m["value"])) continue
                val year = (m["year"] as? String)?.toIntOrNull() ?: throw FormatException("Bad year in BLS reply")
                val month = period.substring(1).toIntOrNull() ?: throw FormatException("Bad period in BLS reply")
                // Python: int(year) + int(month)/12
                points += Point(year.toDouble() + month / 12.0, Json.pyStr(m["value"]))
            }
        }
        return points
    }

    /**
     * Writes `cpi.units` in units_cur's format from the [replies] to the [windows] requests,
     * in the same order, dated [date] (ISO yyyy-mm-dd).
     */
    fun generate(replies: List<List<Point>>, date: String): String {
        val points = replies.flatten()
        if (points.isEmpty()) throw FormatException("No CPI data in BLS replies")
        val last = points.first()
        val first = points.last()
        val maxInflation = Json.pyRepr(last.value.toDouble() / first.value.toDouble())
        val firstYear = Json.pyRepr(first.year)
        val lastYear = Json.pyRepr(last.year)
        return buildString {
            append("!message Consumer price index data from US BLS, ").append(date).append("\n\n")
            append("UScpi[1] noerror \\\n")
            for (p in points.asReversed()) append(" ".repeat(10)).append(Json.pyRepr(p.year)).append(' ').append(p.value).append(" \\\n")
            append('\n')
            append("UScpi_now          ").append(last.value).append('\n')
            append("UScpi_lastdate     ").append(lastYear).append("\n\n")
            append("USdollars_in(date) units=[1;$] domain=[$firstYear,$lastYear] \\\n")
            append("                               range=[1,$maxInflation] \\\n")
            append("                               US$ UScpi_now / UScpi(date) ;\\\n")
            append("                               ~UScpi(US$ UScpi_now / USdollars_in)\n")
            append("USinflation_since(date) units=[1;1] domain=[$firstYear,$lastYear] \\\n")
            append("                               range=[1,$maxInflation] \\\n")
            append("                                UScpi_now / UScpi(date) ;\\\n")
            append("                               ~UScpi(UScpi_now / USinflation_since)\n\n")
        }
    }

    /**
     * Whether a `cpi.units` written on [fetched] is due for an update on [today], by units_cur's
     * rule: BLS publishes monthly, so after the 18th of the following month.
     */
    fun isDue(fetched: LocalDate?, today: LocalDate): Boolean {
        if (fetched == null) return true
        val months = (today.monthValue - fetched.monthValue) + 12 * (today.year - fetched.year)
        return months > 1 || (months == 1 && today.dayOfMonth > 18)
    }

    /** The first day [isDue] is true for a file written on [fetched]. */
    fun nextDue(fetched: LocalDate): LocalDate = fetched.withDayOfMonth(1).plusMonths(1).withDayOfMonth(19)

    /** The "Consumer price index data from US BLS, …" line of a loaded database, if any. */
    fun message(db: Database): String? = db.messages.lastOrNull { it.startsWith("Consumer price index data") }

    /** The month of the newest index in a `cpi.units` file (from `UScpi_lastdate`), if any. */
    fun lastMonth(file: String): java.time.YearMonth? {
        val x = Regex("""^UScpi_lastdate\s+(\S+)""", RegexOption.MULTILINE).find(file)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: return null
        val total = Math.round(x * 12)
        // year + month/12: December is written as the next year + 0.
        return java.time.YearMonth.of(Math.floorDiv(total, 12L).toInt(), 1).plusMonths(Math.floorMod(total, 12L) - 1)
    }
}
