package dev.units.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** How results are printed. */
enum class ResultStyle {
    /** `units -v`: "91.44 cm" with the reciprocal line under it. */
    FULL,

    /** `units -t`: just the number, e.g. "91.44"; no reciprocal conversions. */
    NUMBER_ONLY,
}

/**
 * User preferences, saved in SharedPreferences and exposed as Compose state so the screens
 * and the view model see changes at once.
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Significant digits in results, like `units -d`: 1 to [MAX_DIGITS]. */
    var digits by mutableIntStateOf(prefs.getInt(KEY_DIGITS, DEFAULT_DIGITS).coerceIn(1, MAX_DIGITS))
        private set

    fun updateDigits(value: Int) {
        digits = value.coerceIn(1, MAX_DIGITS)
        prefs.edit { putInt(KEY_DIGITS, digits) }
    }

    var resultStyle by mutableStateOf(
        ResultStyle.entries.firstOrNull { it.name == prefs.getString(KEY_STYLE, null) } ?: ResultStyle.FULL,
    )
        private set

    /** Show the second, reciprocal line of a conversion (off is `units -1`). Full style only. */
    var showReciprocal by mutableStateOf(prefs.getBoolean(KEY_RECIPROCAL, true))
        private set

    fun updateResultStyle(value: ResultStyle) {
        resultStyle = value
        prefs.edit { putString(KEY_STYLE, value.name) }
    }

    fun updateShowReciprocal(value: Boolean) {
        showReciprocal = value
        prefs.edit { putBoolean(KEY_RECIPROCAL, value) }
    }

    companion object {
        const val DEFAULT_DIGITS = 8

        /** GNU units' `--digits max`: the full precision of a double (DBL_DIG). */
        const val MAX_DIGITS = 15

        private const val KEY_DIGITS = "digits"
        private const val KEY_STYLE = "result_style"
        private const val KEY_RECIPROCAL = "show_reciprocal"
    }
}
