package us.stiffler.smoot

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import us.stiffler.smoot.core.NumberFormat
import java.util.Locale

/** How results are printed. */
enum class ResultStyle {
    /** `units -v`: "91.44 cm" with its inverse under it. */
    FULL,

    /** `units -t`: just the number, e.g. "91.44". Unlike -t, [AppSettings.reciprocal] still applies. */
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

/** Whether names such as `gallon` mean the US or the British unit (the UNITS_ENGLISH variable). */
enum class EnglishUnits(@StringRes val label: Int) {
    /** British in the United Kingdom, US everywhere else. */
    AUTOMATIC(R.string.english_auto),
    US(R.string.english_us),
    BRITISH(R.string.english_british),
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

    /** How numbers are written, like `units -e` and `-o`. */
    var numberFormat by mutableStateOf(
        NumberFormat.entries.firstOrNull { it.name == prefs.getString(KEY_FORMAT, null) } ?: NumberFormat.GENERAL,
    )
        private set

    fun updateNumberFormat(value: NumberFormat) {
        numberFormat = value
        prefs.edit { putString(KEY_FORMAT, value.name) }
    }

    /** Decimal places with [NumberFormat.FIXED], which [digits] doesn't apply to: 0 to [MAX_DIGITS]. */
    var decimals by mutableIntStateOf(prefs.getInt(KEY_DECIMALS, DEFAULT_DECIMALS).coerceIn(0, MAX_DIGITS))
        private set

    fun updateDecimals(value: Int) {
        decimals = value.coerceIn(0, MAX_DIGITS)
        prefs.edit { putInt(KEY_DECIMALS, decimals) }
    }

    /** The precision of the current [numberFormat]: its decimal places or its significant digits. */
    val precision: Int get() = if (numberFormat == NumberFormat.FIXED) decimals else digits

    /** Round the last unit of a unit list to a whole number, like `units -r`. */
    var roundLists by mutableStateOf(prefs.getBoolean(KEY_ROUND_LISTS, false))
        private set

    fun updateRoundLists(value: Boolean) {
        roundLists = value
        prefs.edit { putBoolean(KEY_ROUND_LISTS, value) }
    }

    /** Write several of a fraction as "3 * 1|2 cup" instead of "3|2 cup", like `units -S`. */
    var showFactor by mutableStateOf(prefs.getBoolean(KEY_SHOW_FACTOR, false))
        private set

    fun updateShowFactor(value: Boolean) {
        showFactor = value
        prefs.edit { putBoolean(KEY_SHOW_FACTOR, value) }
    }

    var resultStyle by mutableStateOf(
        ResultStyle.entries.firstOrNull { it.name == prefs.getString(KEY_STYLE, null) } ?: ResultStyle.FULL,
    )
        private set

    /** Show the second line of a conversion, its inverse (off is `units -1`). Full style only. */
    var showInverse by mutableStateOf(prefs.getBoolean(KEY_INVERSE, true))
        private set

    /** Convert between units that are each other's inverse, as 20 mph to sec/mile (off is `units -s`). Any style. */
    var reciprocal by mutableStateOf(prefs.getBoolean(KEY_RECIPROCAL, true))
        private set

    fun updateReciprocal(value: Boolean) {
        reciprocal = value
        prefs.edit { putBoolean(KEY_RECIPROCAL, value) }
    }

    fun updateResultStyle(value: ResultStyle) {
        resultStyle = value
        prefs.edit { putString(KEY_STYLE, value.name) }
    }

    fun updateShowInverse(value: Boolean) {
        showInverse = value
        prefs.edit { putBoolean(KEY_INVERSE, value) }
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

    /** US or British units. Changing it reloads the database, with the same history and variables. */
    var englishUnits by mutableStateOf(
        EnglishUnits.entries.firstOrNull { it.name == prefs.getString(KEY_ENGLISH, null) } ?: EnglishUnits.AUTOMATIC,
    )
        private set

    fun updateEnglishUnits(value: EnglishUnits) {
        englishUnits = value
        prefs.edit { putString(KEY_ENGLISH, value.name) }
    }

    /** The country of the phone's region, e.g. "GB". The activity updates it, since it can change while the app runs. */
    var phoneCountry: String by mutableStateOf(Locale.getDefault().country)

    /** [englishUnits] with [EnglishUnits.AUTOMATIC] worked out from the phone's region. */
    val effectiveEnglish: EnglishUnits
        get() = when {
            englishUnits != EnglishUnits.AUTOMATIC -> englishUnits
            phoneCountry == "GB" -> EnglishUnits.BRITISH
            else -> EnglishUnits.US
        }

    companion object {
        const val DEFAULT_DIGITS = 8
        const val DEFAULT_DECIMALS = 3

        /** GNU units' `--digits max`: the full precision of a double (DBL_DIG). */
        const val MAX_DIGITS = 15

        private const val KEY_DIGITS = "digits"
        private const val KEY_FORMAT = "number_format"
        private const val KEY_DECIMALS = "decimals"
        private const val KEY_ROUND_LISTS = "round_lists"
        private const val KEY_SHOW_FACTOR = "show_factor"
        private const val KEY_STYLE = "result_style"
        private const val KEY_INVERSE = "show_reciprocal"
        private const val KEY_ENGLISH = "english_units"
        private const val KEY_RECIPROCAL = "reciprocal_conversions"
        private const val KEY_SYSTEM = "unit_system"
    }
}
