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
import us.stiffler.smoot.core.Compatible
import us.stiffler.smoot.core.Completer
import us.stiffler.smoot.core.CpiUpdater
import us.stiffler.smoot.core.CurrencyUpdater
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.SearchEntry
import us.stiffler.smoot.core.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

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
    private val store = QueryStore(app)
    private val storeLock = Mutex()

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

    /**
     * Recorded queries, newest first. A query is recorded ("frozen") when the user moves on
     * from it: see [freeze]. The newest entry is the previous result `_`.
     */
    val history = mutableStateListOf<HistoryEntry>()

    /** The current query with its latest valid result: what [freeze] records if nothing newer is valid. */
    private var live by mutableStateOf<HistoryEntry?>(null)

    /** `_` as text (see [Units.previous]), kept across restarts and database reloads. */
    private var previous: String? = null

    /**
     * The value `_` holds, as GNU units prints its definition (e.g. "0.9144 m" after
     * `3 ft` → `cm`, "23.888889" after `tempF(75)` → `tempC`), or null if `_` isn't set.
     * Like GNU units, `_` is the previous *result*, not the "You have" text.
     */
    var previousValue by mutableStateOf<String?>(null)
        private set

    /**
     * The fields (trimmed) as they were last frozen, while they are unchanged: they are not
     * recorded again until edited, so `2 _` isn't doubled by repeated freezes.
     */
    private var frozenFor: Pair<String, String>?
        get() = saved.get<String>(KEY_FROZEN_HAVE)?.let { it to saved.get<String>(KEY_FROZEN_WANT).orEmpty() }
        set(value) {
            saved[KEY_FROZEN_HAVE] = value?.first
            saved[KEY_FROZEN_WANT] = value?.second
        }

    /** Run-time variables `_name = expression`, most recently defined or inserted first. */
    val variables = mutableStateListOf<Variable>()

    /** Bumped when a variable changes, to re-run the live result. */
    private var variablesVersion by mutableIntStateOf(0)

    /**
     * The unit system the saved variables belong to. Loading the database in another system
     * clears them, since their expressions may mean something else there.
     */
    private var storedSystem: String? = null

    /**
     * Units compatible with "You have" (GNU units' `?`), for the "You want" suggestions and the
     * full list. Null while "You have" is blank, invalid or still being worked out.
     */
    var compatible by mutableStateOf<Compatible?>(null)
        private set

    /** The field a picked search result goes into, or null while the search sheet is closed. */
    var searchTarget by mutableStateOf<Answer.Field?>(null)
        private set
    var searchQuery by mutableStateOf("")
        private set

    /**
     * The latest finished search (GNU units' `search`), or null before the first one. While a
     * new one runs the previous results stay, so the list doesn't blink with every keystroke.
     */
    var searchResults by mutableStateOf<SearchResults?>(null)
        private set

    init {
        val h = store.loadHistory()
        history.addAll(h.entries)
        previous = h.previous
        val v = store.loadVariables()
        variables.addAll(v.variables)
        storedSystem = v.system
        viewModelScope.launch {
            snapshotFlow { searchQuery }
                .collectLatest { q ->
                    if (q.isEmpty()) {
                        searchResults = null
                        return@collectLatest
                    }
                    delay(SEARCH_DELAY_MS)
                    val u = units ?: return@collectLatest
                    searchResults = SearchResults(q, withContext(engineDispatcher) { u.search(q) })
                }
        }
        viewModelScope.launch {
            // Changing the unit system reloads the database; collectLatest cancels the
            // previous preview loop below and starts a new one with the new engine.
            snapshotFlow { settings.unitSystem to dataVersion }.collectLatest { (system, _) ->
                units = null
                completer = null
                compatible = null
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
                if (variables.isNotEmpty() && storedSystem != system.value) {
                    variables.clear()
                    variablesVersion++
                }
                storedSystem = system.value
                saveVariables()
                val vars = variables.toList()
                val prev = previous
                withContext(engineDispatcher) {
                    for (variable in vars) loaded.restoreVariable(variable.name, variable.expression)
                    loaded.previous = prev
                }
                previousValue = withContext(engineDispatcher) { describePrevious(loaded) }
                units = loaded
                completer = names
                status = DatabaseStatus.Ready(
                    loaded.db.unitCount, loaded.db.prefixCount, loaded.db.functionCount, system,
                    CurrencyUpdater.ratesMessage(loaded.db),
                    CpiUpdater.message(loaded.db),
                    cpiMonth,
                    pricesDate,
                )
                coroutineScope {
                    launch { followCompatible(loaded) }
                    // collectLatest cancels the pending evaluation whenever a field changes, so the
                    // delays act as a debounce. Errors wait longer: a half-typed expression is usually
                    // invalid, and the last good result stays up until the user pauses.
                    // Reading settings here re-runs the preview when a setting changes.
                    snapshotFlow { Triple(have, want, EngineOptions.from(settings) to variablesVersion) }
                        .collectLatest { (h, w, _) ->
                            if (h.isBlank()) {
                                result = null
                                return@collectLatest
                            }
                            delay(PREVIEW_DELAY_MS)
                            val r = evaluate(h, w)
                            if (r?.isError == true) delay(ERROR_DELAY_MS - PREVIEW_DELAY_MS)
                            result = r
                            // The live row keeps the last valid result while the query is being edited.
                            if (r != null && !r.isError && (h.trim() to w.trim()) != frozenFor) {
                                live = HistoryEntry(h.trim(), w.trim(), r.headline)
                            }
                        }
                }
            }
        }
    }

    fun onHaveChange(value: String) {
        if (startsNewQuery(have, value)) freeze(current = false)
        have = value
        saved[KEY_HAVE] = value
        fieldsChanged()
    }

    fun onWantChange(value: String) {
        if (startsNewQuery(want, value)) freeze(current = false)
        want = value
        saved[KEY_WANT] = value
        fieldsChanged()
    }

    private fun fieldsChanged() {
        if (frozenFor != null && (have.trim() to want.trim()) != frozenFor) frozenFor = null
    }

    fun swap() {
        freeze()
        val h = have
        onHaveChange(want)
        onWantChange(h)
    }

    /**
     * Records the current query in the history and makes it the previous result `_`: called
     * when the user moves on from it (a field emptied or replaced, swap, keyboard hidden,
     * app left, result copied or saved, a history row restored).
     *
     * With [current], the fields as they are now are evaluated and recorded if valid;
     * otherwise (or if they aren't valid) the live row's last valid result is.
     */
    fun freeze(current: Boolean = true) {
        val fallback = live
        live = null
        val h = have
        val w = want
        val key = h.trim() to w.trim()
        val evaluateNow = current && h.isNotBlank() && key != frozenFor
        if (!evaluateNow && fallback == null) return
        if (evaluateNow) frozenFor = key
        viewModelScope.launch {
            val now = if (evaluateNow) evaluate(h, w)?.takeUnless { it.isError } else null
            record(now?.let { HistoryEntry(key.first, key.second, it.headline) } ?: fallback ?: return@launch)
        }
    }

    private suspend fun record(entry: HistoryEntry) {
        val u = units ?: return
        val options = EngineOptions.from(settings)
        // Running the query as committed sets `_` exactly as GNU units does after Enter.
        val (prev, value) = withContext(engineDispatcher) {
            options.applyTo(u)
            if (entry.have.contains('=') || u.convert(entry.have, entry.want, commit = true).isError) null
            else u.previous to describePrevious(u)
        } ?: return
        previous = prev
        previousValue = value
        if (history.firstOrNull() != entry) {
            history.add(0, entry)
            if (history.size > MAX_HISTORY) history.removeRange(MAX_HISTORY, history.size)
        }
        saveHistory()
    }

    /** Puts a recorded query back into the fields, like recalling a line in GNU units. */
    fun restore(entry: HistoryEntry) {
        freeze()
        onHaveChange(entry.have)
        onWantChange(entry.want)
    }

    fun removeHistory(entry: HistoryEntry) {
        history.remove(entry)
        viewModelScope.launch { saveHistory() }
    }

    /** Clears the history and `_` with it. */
    fun clearHistory() {
        history.clear()
        live = null
        previous = null
        previousValue = null
        viewModelScope.launch {
            units?.let { u -> withContext(engineDispatcher) { u.previous = null } }
            saveHistory()
        }
    }

    /** `_`'s value as `units` (default verbosity) prints its definition. Runs on the engine thread. */
    private fun describePrevious(u: Units): String? {
        if (u.previous == null) return null
        val saved = Triple(u.verbose, u.oneLine, u.strict)
        u.verbose = 1
        return try {
            val a = u.convert("_", "", commit = false)
            if (a.isError) null else a.text.trim().removePrefix("Definition:").trim()
        } finally {
            u.verbose = saved.first; u.oneLine = saved.second; u.strict = saved.third
        }
    }

    /** Why [expression] can't be saved as `_[name]`, or null if it can. */
    suspend fun variableError(name: String, expression: String): String? {
        val u = units ?: return null
        return withContext(engineDispatcher) { u.variableError(name, expression) }
    }

    /** Defines the variable [name] (with its underscore) as the text [expression]. */
    fun saveVariable(name: String, expression: String) {
        freeze()
        viewModelScope.launch {
            val u = units ?: return@launch
            val error = withContext(engineDispatcher) { u.defineVariable(name, expression.trim()) }
            if (error != null) return@launch
            variables.removeAll { it.name == name }
            variables.add(0, Variable(name, expression.trim()))
            variablesVersion++
            saveVariables()
        }
    }

    /** Moves a variable to the front after its name was inserted, so recent ones come first. */
    fun useVariable(name: String) {
        val i = variables.indexOfFirst { it.name == name }
        if (i <= 0) return
        variables.add(0, variables.removeAt(i))
        viewModelScope.launch { saveVariables() }
    }

    fun removeVariable(name: String) {
        variables.removeAll { it.name == name }
        variablesVersion++
        viewModelScope.launch {
            units?.let { u -> withContext(engineDispatcher) { u.removeVariable(name) } }
            saveVariables()
        }
    }

    fun clearVariables() {
        val names = variables.map { it.name }
        variables.clear()
        variablesVersion++
        viewModelScope.launch {
            units?.let { u -> withContext(engineDispatcher) { names.forEach(u::removeVariable) } }
            saveVariables()
        }
    }

    private suspend fun saveHistory() {
        val entries = history.toList()
        val prev = previous
        storeLock.withLock { withContext(Dispatchers.IO) { store.saveHistory(entries, prev) } }
    }

    private suspend fun saveVariables() {
        val system = storedSystem ?: settings.unitSystem.value
        val vars = variables.toList()
        storeLock.withLock { withContext(Dispatchers.IO) { store.saveVariables(system, vars) } }
    }

    /** Keeps [compatible] up to date, once per "You have" value rather than per keystroke in "You want". */
    private suspend fun followCompatible(u: Units) {
        // `_` and the variables can change what the same text means.
        snapshotFlow { have to if ('_' in have) variablesVersion to previousValue else null }.collectLatest { (h, _) ->
            compatible = null
            if (h.isBlank() || h.contains('=')) return@collectLatest
            delay(COMPATIBLE_DELAY_MS)
            compatible = withContext(engineDispatcher) { u.compatible(h) }
        }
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

    /** Opens unit search; a picked name goes into [field] unless [retargetSearch] changes it. */
    fun openSearch(field: Answer.Field) {
        searchQuery = ""
        searchTarget = field
    }

    fun retargetSearch(field: Answer.Field) {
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

    private suspend fun evaluate(h: String, w: String): ResultView? {
        val u = units ?: return null
        if (h.isBlank()) return null
        // GNU units' typed `_name = expression` needs an explicit Enter; here variables are
        // defined with the save-as-variable button instead.
        if (h.contains('=')) {
            val msg = getApplication<Application>().getString(R.string.variable_typed)
            return ResultView(Answer.Kind.ERROR, msg, emptyList(), null, msg, Answer.Field.HAVE, -1)
        }
        // Settings are Compose state, read on the main thread and handed to the engine thread.
        val options = EngineOptions.from(settings)
        return withContext(engineDispatcher) {
            options.applyTo(u)
            val answer: Answer = u.convert(h, w, commit = false)
            ResultView.from(h.trim(), answer)
        }
    }

    private companion object {
        const val KEY_HAVE = "have"
        const val KEY_WANT = "want"
        const val KEY_FROZEN_HAVE = "frozen_have"
        const val KEY_FROZEN_WANT = "frozen_want"
        const val MAX_HISTORY = 1000
        const val PREVIEW_DELAY_MS = 500L
        const val ERROR_DELAY_MS = 1200L
        const val SEARCH_DELAY_MS = 150L
        const val COMPATIBLE_DELAY_MS = 200L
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

/** Units whose names contain [query]. */
data class SearchResults(val query: String, val entries: List<SearchEntry>)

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

/**
 * True if changing a field from [old] to [new] starts a new query rather than editing the
 * current one: the field was emptied, or its whole text replaced (select all and type, or
 * paste), leaving nothing of the old text at either end.
 */
internal fun startsNewQuery(old: String, new: String): Boolean {
    if (old.isBlank() || old == new) return false
    if (new.isBlank()) return true
    return old.commonPrefixWith(new).isEmpty() && old.commonSuffixWith(new).isEmpty()
}
