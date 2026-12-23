package dev.units.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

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

    companion object {
        const val DEFAULT_DIGITS = 8

        /** GNU units' `--digits max`: the full precision of a double (DBL_DIG). */
        const val MAX_DIGITS = 15

        private const val KEY_DIGITS = "digits"
    }
}
