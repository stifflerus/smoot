package us.stiffler.smoot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import us.stiffler.smoot.core.Answer
import us.stiffler.smoot.core.Completer
import us.stiffler.smoot.core.CpiUpdater
import us.stiffler.smoot.core.CurrencyUpdater
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.SearchEntry
import us.stiffler.smoot.core.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** A submitted query and its result, shown in the history list. */
data class HistoryEntry(val have: String, val want: String, val result: ResultView)

/**
 * Holds the "You have" / "You want" fields and runs the GNU units engine.
 *
 * The engine keeps mutable state (the previous result, function parameters), so every call
 * runs on one single-threaded dispatcher.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UnitsViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val settings = AppSettings(app)
    private val currency = CurrencyRepository(app)
    private val cpi = CpiRepository(app)

    /** Bumped when downloaded data changes, to reload the database. */
    private var dataVersion by mutableIntStateOf(0)

    /** State of a currency rate download started from Settings. */
    var currencyRefresh by mutableStateOf<CurrencyRefresh>(CurrencyRefresh.Idle)
        private set
    private val engineDispatcher = Dispatchers.Default.limitedParallelism(1)
    private var units: Units? = null

    var have by mutableStateOf(saved.get<String>(KEY_HAVE) ?: "")
        private set
    var want by mutableStateOf(saved.get<String>(KEY_WANT) ?: "")
        private set

    /** Live result for the current fields, or null while empty or loading. */
    var result by mutableStateOf<ResultView?>(null)
        private set

    /** Name suggestions for the loaded database, or null while loading. */
    var completer by mutableStateOf<Completer?>(null)
        private set

    /** Database summary line, e.g. "3069 units, 109 prefixes, 125 nonlinear units". */
    var status by mutableStateOf<DatabaseStatus>(DatabaseStatus.Loading)
        private set

    val history = mutableStateListOf<HistoryEntry>()

    /** Units compatible with "You have", once requested. */
    var conformable by mutableStateOf<List<SearchEntry>?>(null)
        private set

    /** The field a unit search was opened from, or null while the search sheet is closed. */
    var searchTarget by mutableStateOf<Answer.Field?>(null)
        private set
    var searchQuery by mutableStateOf("")
        private set

    /** Units whose names contain [searchQuery] (GNU units' `search`), or null while searching. */
    var searchResults by mutableStateOf<List<SearchEntry>?>(emptyList())
        private set

    init {
        viewModelScope.launch {
            snapshotFlow { searchQuery }
                .collectLatest { q ->
                    if (q.isEmpty()) {
                        searchResults = emptyList()
                        return@collectLatest
                    }
                    searchResults = null
                    delay(SEARCH_DELAY_MS)
                    val u = units ?: return@collectLatest
                    searchResults = withContext(engineDispatcher) { u.search(q) }
                }
        }
        viewModelScope.launch {
            // Changing the unit system reloads the database; collectLatest cancels the
            // previous preview loop below and starts a new one with the new engine.
            snapshotFlow { settings.unitSystem to dataVersion }.collectLatest { (system, _) ->
                units = null
                completer = null
                status = DatabaseStatus.Loading
                var names: Completer? = null
                var cpiMonth: java.time.YearMonth? = null
                var pricesDate: java.time.LocalDate? = null
                val loaded = withContext(engineDispatcher) {
                    val l = Locale.getDefault()
                    val env = if (system == UnitSystem.DEFAULT) emptyMap() else mapOf("UNITS_SYSTEM" to system.value)
                    val cpiFile = cpi.downloadedFile()
                    cpiMonth = CpiUpdater.lastMonth(cpiFile ?: Database.bundledFile("cpi.units").orEmpty())
                    // Prices downloaded with the rates, or else those units_cur wrote with the bundled rates.
                    pricesDate = currency.pricesDate() ?: Regex("""rates from .* on (\d{4}-\d\d-\d\d)""")
                        .find(Database.bundledFile("currency.units").orEmpty())?.let { java.time.LocalDate.parse(it.groupValues[1]) }
                    val overrides = buildMap {
                        currency.downloadedFile()?.let { put("currency.units", it) }
                        cpiFile?.let { put("cpi.units", it) }
                    }
                    val db = Database.loadBundled(locale = "${l.language}_${l.country}", env = env, overrides = overrides)
                    names = Completer(db)
                    Units(db, verbose = 2)
                }
                units = loaded
                completer = names
                status = DatabaseStatus.Ready(
                    loaded.db.unitCount, loaded.db.prefixCount, loaded.db.functionCount, system,
                    CurrencyUpdater.ratesMessage(loaded.db),
                    CpiUpdater.message(loaded.db),
                    cpiMonth,
                    pricesDate,
                )
                // collectLatest cancels the pending evaluation whenever a field changes, so the
                // delays act as a debounce. Errors wait longer: a half-typed expression is usually
                // invalid, and the last good result stays up until the user pauses.
                // Reading settings here re-runs the preview when a setting changes.
                snapshotFlow { Triple(have, want, EngineOptions.from(settings)) }
                    .collectLatest { (h, w, _) ->
                        if (h.isBlank()) {
                            result = null
                            return@collectLatest
                        }
                        delay(PREVIEW_DELAY_MS)
                        val r = evaluate(h, w, commit = false)
                        if (r?.isError == true) delay(ERROR_DELAY_MS - PREVIEW_DELAY_MS)
                        result = r
                    }
            }
        }
    }

    fun onHaveChange(value: String) {
        have = value
        saved[KEY_HAVE] = value
    }

    fun onWantChange(value: String) {
        want = value
        saved[KEY_WANT] = value
    }

    fun swap() {
        val h = have
        onHaveChange(want)
        onWantChange(h)
    }

    /** Runs the query as if Enter were pressed in GNU units: records it and sets `_`. */
    fun submit() {
        val h = have
        val w = want
        if (h.isBlank()) return
        viewModelScope.launch {
            val r = evaluate(h, w, commit = true) ?: return@launch
            result = r
            if (!r.isError) {
                history.add(0, HistoryEntry(h.trim(), w.trim(), r))
                if (history.size > MAX_HISTORY) history.removeAt(history.lastIndex)
            }
        }
    }

    fun restore(entry: HistoryEntry) {
        onHaveChange(entry.have)
        onWantChange(entry.want)
    }

    fun clearHistory() = history.clear()

    fun loadConformable() {
        val h = have
        val options = EngineOptions.from(settings)
        conformable = null
        viewModelScope.launch {
            val u = units ?: return@launch
            conformable = withContext(engineDispatcher) {
                options.applyTo(u)
                u.conformable(h)
            } ?: emptyList()
        }
    }

    fun dismissConformable() {
        conformable = null
    }

    /**
     * Updates the online data, as one units_cur run does: exchange rates, bitcoin and metal
     * prices, and (when BLS has published a new month) the consumer price index. Then reloads
     * the database with them.
     */
    fun refreshCurrency() {
        if (currencyRefresh == CurrencyRefresh.Running) return
        currencyRefresh = CurrencyRefresh.Running
        viewModelScope.launch {
            val outcome = currency.refresh()
            val cpiOutcome = cpi.refresh()
            if (outcome.updated || cpiOutcome == CpiRepository.Outcome.Updated) dataVersion++
            currencyRefresh = CurrencyRefresh.Finished(outcome, cpiOutcome)
        }
    }

    /** Opens unit search; a picked name goes into [field]. */
    fun openSearch(field: Answer.Field) {
        searchQuery = ""
        searchTarget = field
    }

    fun onSearchQueryChange(value: String) {
        searchQuery = value
    }

    fun pickSearchResult(name: String) {
        when (searchTarget) {
            Answer.Field.HAVE -> onHaveChange(name)
            Answer.Field.WANT -> onWantChange(name)
            null -> {}
        }
        dismissSearch()
    }

    fun dismissSearch() {
        searchTarget = null
        searchQuery = ""
    }

    private suspend fun evaluate(h: String, w: String, commit: Boolean): ResultView? {
        val u = units ?: return null
        if (h.isBlank()) return null
        // Settings are Compose state, read on the main thread and handed to the engine thread.
        val options = EngineOptions.from(settings)
        return withContext(engineDispatcher) {
            options.applyTo(u)
            val answer: Answer = u.convert(h, w, commit)
            ResultView.from(h.trim(), answer)
        }
    }

    private companion object {
        const val KEY_HAVE = "have"
        const val KEY_WANT = "want"
        const val MAX_HISTORY = 100
        const val PREVIEW_DELAY_MS = 500L
        const val ERROR_DELAY_MS = 1200L
        const val SEARCH_DELAY_MS = 150L
    }
}

/** A snapshot of the settings that change engine output, applied on the engine thread. */
private data class EngineOptions(val digits: Int, val style: ResultStyle, val showReciprocal: Boolean) {
    fun applyTo(u: Units) {
        u.precision = digits
        when (style) {
            ResultStyle.FULL -> { u.verbose = 2; u.oneLine = !showReciprocal; u.strict = false }
            // units -t: --compact --strict --one-line
            ResultStyle.NUMBER_ONLY -> { u.verbose = 0; u.oneLine = true; u.strict = true }
        }
    }

    companion object {
        fun from(s: AppSettings) = EngineOptions(s.digits, s.resultStyle, s.showReciprocal)
    }
}

sealed interface CurrencyRefresh {
    data object Idle : CurrencyRefresh
    data object Running : CurrencyRefresh
    data class Finished(val outcome: CurrencyRepository.Outcome, val cpi: CpiRepository.Outcome? = null) : CurrencyRefresh
}

sealed interface DatabaseStatus {
    data object Loading : DatabaseStatus
    data class Ready(
        val units: Int,
        val prefixes: Int,
        val functions: Int,
        val system: UnitSystem = UnitSystem.DEFAULT,
        /** e.g. "Currency exchange rates from exchangerate-api.com (USD base) on 2024-02-18". */
        val currencyMessage: String? = null,
        /** e.g. "Consumer price index data from US BLS, 2024-02-18". */
        val cpiMessage: String? = null,
        /** The newest month in the consumer price index data. */
        val cpiMonth: java.time.YearMonth? = null,
        /** When the bitcoin and metal prices were fetched. */
        val pricesDate: java.time.LocalDate? = null,
    ) : DatabaseStatus
}
