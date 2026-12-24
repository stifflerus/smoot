package us.stiffler.smoot

import android.content.Context
import androidx.annotation.StringRes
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
 * Unit systems from `definitions.units` (`units -u`, the UNITS_SYSTEM variable). [value] is
 * what the data file tests with `!var UNITS_SYSTEM`; `si` (the default with an "(SI)" prompt)
 * and `gauss` (an alias of `gaussian`) are left out as duplicates.
 */
enum class UnitSystem(val value: String, @StringRes val label: Int, @StringRes val description: Int) {
    DEFAULT("default", R.string.system_si, R.string.system_si_desc),
    GAUSSIAN("gaussian", R.string.system_gaussian, R.string.system_gaussian_desc),
    ESU("esu", R.string.system_esu, R.string.system_esu_desc),
    EMU("emu", R.string.system_emu, R.string.system_emu_desc),
    HLU("hlu", R.string.system_hlu, R.string.system_hlu_desc),
    NATURAL("natural", R.string.system_natural, R.string.system_natural_desc),
    NATURAL_GAUSS("natural-gauss", R.string.system_natural_gauss, R.string.system_natural_gauss_desc),
    PLANCK("planck", R.string.system_planck, R.string.system_planck_desc),
    PLANCK_RED("planck-red", R.string.system_planck_red, R.string.system_planck_red_desc),
    HARTREE("hartree", R.string.system_hartree, R.string.system_hartree_desc),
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

    /** Round the last unit of a unit list to a whole number, like `units -r`. */
    var roundLists by mutableStateOf(prefs.getBoolean(KEY_ROUND_LISTS, false))
        private set

    fun updateRoundLists(value: Boolean) {
        roundLists = value
        prefs.edit { putBoolean(KEY_ROUND_LISTS, value) }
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

    /** The unit system the database is loaded with. Changing it reloads the database. */
    var unitSystem by mutableStateOf(
        UnitSystem.entries.firstOrNull { it.value == prefs.getString(KEY_SYSTEM, null) } ?: UnitSystem.DEFAULT,
    )
        private set

    fun updateUnitSystem(value: UnitSystem) {
        unitSystem = value
        prefs.edit { putString(KEY_SYSTEM, value.value) }
    }

    companion object {
        const val DEFAULT_DIGITS = 8

        /** GNU units' `--digits max`: the full precision of a double (DBL_DIG). */
        const val MAX_DIGITS = 15

        private const val KEY_DIGITS = "digits"
        private const val KEY_ROUND_LISTS = "round_lists"
        private const val KEY_STYLE = "result_style"
        private const val KEY_RECIPROCAL = "show_reciprocal"
        private const val KEY_SYSTEM = "unit_system"
    }
}
