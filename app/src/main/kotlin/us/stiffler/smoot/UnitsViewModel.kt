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
import us.stiffler.smoot.core.CustomCheck
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.CustomUsers
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.NumberFormat
import us.stiffler.smoot.core.UnitCatalog
import us.stiffler.smoot.core.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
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

    /** Bumped when downloaded data or [customUnits] change, to reload the database. */
    private var dataVersion by mutableIntStateOf(0)

    /** The user's own units, prefixes, unit lists, functions and tables. Every unit system has them. */
    val customUnits: List<CustomUnit> get() = custom
    private val custom = mutableStateListOf<CustomUnit>().apply { addAll(store.loadCustomUnits()) }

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

    /** The history and variables of every unit system used so far, read from [store] when first needed. */
    private val recordsBySystem = mutableMapOf<UnitSystem, Records>()

    private fun recordsOf(system: UnitSystem) = recordsBySystem.getOrPut(system) {
        val h = store.loadHistory(system)
        Records(system, h.entries, h.previous, store.loadVariables(system))
    }

    /**
     * The records of the current unit system. Work that suspends holds on to the one it started
     * with, so a query recorded just before a switch still goes to the system it was made in.
     */
    private var records by mutableStateOf(store.migrate(settings.unitSystem).let { recordsOf(settings.unitSystem) })

    /**
     * Recorded queries, newest first. A query is recorded ("frozen") when the user finishes
     * typing it: see [freeze]. The newest entry is the previous result `_`.
     */
    val history: List<HistoryEntry> get() = records.history

    /**
     * The value `_` holds, as GNU units prints its definition (e.g. "0.9144 m" after
     * `3 ft` → `cm`, "23.888889" after `tempF(75)` → `tempC`), or null if `_` isn't set.
     * Like GNU units, `_` is the previous *result*, not the "You have" text.
     */
    val previousValue: String? get() = records.previousValue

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

    /**
     * What `_` stood for when the query was recorded, while its text is unchanged. Recording a
     * query changes `_`, but filling in or changing "You want" afterwards goes on with the same
     * query: `2 _` must not double again. If only "You want" uses `_`, both texts must stay, so
     * that `6 ft` to `_` keeps its result when it is worked out again, as after a changed setting.
     * Null if neither uses `_`, itself or through a variable.
     */
    private var pinned: PinnedPrevious?
        get() = saved.get<String>(KEY_PINNED_HAVE)?.let { PinnedPrevious(it, saved[KEY_PINNED_WANT], saved[KEY_PINNED_PREVIOUS]) }
        set(value) {
            saved[KEY_PINNED_HAVE] = value?.have
            saved[KEY_PINNED_WANT] = value?.want
            saved[KEY_PINNED_PREVIOUS] = value?.previous
        }

    /** Run-time variables `_name = expression`, most recently defined or inserted first. */
    val variables: List<Variable> get() = records.variables

    /** Bumped when a variable changes, to re-run the live result. */
    private var variablesVersion by mutableIntStateOf(0)

    /**
     * Units compatible with "You have" (GNU units' `?`), for the "You want" list. Null while "You have" is blank, invalid or still being worked out.
     */
    var compatible by mutableStateOf<Compatible?>(null)
        private set

    /**
     * Units to choose from for the word being typed (see [listMatches]). The previous list stays
     * until the next one is ready, so it doesn't blink with every keystroke.
     */
    var matches by mutableStateOf<List<Completer.Suggestion>>(emptyList())
        private set
    private var matching: Job? = null

    /** Everything in the loaded database with its notes, for browsing, or null until [loadCatalog] has read it. */
    var catalog by mutableStateOf<UnitCatalog?>(null)
        private set

    init {
        viewModelScope.launch {
            // Changing the unit system, or US to British units, reloads the database; collectLatest cancels the
            // previous preview loop below and starts a new one with the new engine.
            snapshotFlow { Triple(settings.unitSystem, settings.effectiveEnglish, dataVersion) }.collectLatest { (system, english, _) ->
                units = null
                if (records.system != system) {
                    // Opening Settings has already recorded the query in the system it was made in.
                    // In this one the fields are a new query, with its own result.
                    frozenFor = null
                    pinned = null
                    freezeWhenLoaded = null
                    records = recordsOf(system)
                }
                val r = records
                completer = null
                catalog = null
                compatible = null
                status = DatabaseStatus.Loading
                var names: Completer? = null
                val own = custom.toList()
                var cpiMonth: java.time.YearMonth? = null
                val loaded = withContext(engineDispatcher) {
                    val l = Locale.getDefault()
                    val env = buildMap {
                        if (system != UnitSystem.DEFAULT) put("UNITS_SYSTEM", system.value)
                        put("UNITS_ENGLISH", if (english == EnglishUnits.BRITISH) "GB" else "US")
                    }
                    val cpiFile = cpi.downloadedFile()
                    cpiMonth = CpiUpdater.lastMonth(cpiFile ?: Database.bundledFile("cpi.units").orEmpty())
                    val overrides = buildMap {
                        putAll(currency.downloadedFiles())
                        cpiFile?.let { put("cpi.units", it) }
                    }
                    val db = Database.loadBundled(locale = "${l.language}_${l.country}", env = env, overrides = overrides)
                    own.forEach(db::addCustom)
                    names = Completer(db)
                    Units(db, verbose = 2)
                }
                val vars = r.variables.toList()
                val prev = r.previous
                withContext(engineDispatcher) {
                    for (variable in vars) loaded.restoreVariable(variable.name, variable.expression)
                    loaded.previous = prev
                }
                showPrevious(loaded, r)
                units = loaded
                if (freezeWhenLoaded == have.trim() to want.trim()) freeze()
                freezeWhenLoaded = null
                completer = names
                status = DatabaseStatus.Ready(
                    loaded.db.unitCount, loaded.db.prefixCount, loaded.db.functionCount, system,
                    CurrencyUpdater.ratesMessage(loaded.db),
                    CpiUpdater.message(loaded.db),
                    cpiMonth,
                    CurrencyUpdater.cryptoDate(loaded.db)?.let(java.time.LocalDate::parse),
                    CurrencyUpdater.metalsDate(loaded.db)?.let(java.time.LocalDate::parse),
                )
                coroutineScope {
                    launch { followCompatible(loaded) }
                    // `_` is shown in the number format and precision of the results.
                    launch { snapshotFlow { EngineOptions.from(settings) }.drop(1).collectLatest { showPrevious(loaded, r) } }
                    // collectLatest cancels the pending evaluation whenever a field changes, so the
                    // delays act as a debounce. Errors wait longer: a half-typed expression is usually
                    // invalid, and the last good result stays up until the user pauses.
                    // Reading settings here re-runs the preview when a setting changes.
                    snapshotFlow { Triple(have, want, EngineOptions.from(settings) to variablesVersion) }
                        .collectLatest { (h, w, _) ->
                            if (h.isBlank()) {
                                result = null
                                shown = null
                                return@collectLatest
                            }
                            delay(PREVIEW_DELAY_MS)
                            if (shown == previewKey(h, w)) return@collectLatest
                            val r = evaluate(loaded, h, w)
                            if (r?.isError == true) delay(ERROR_DELAY_MS - PREVIEW_DELAY_MS)
                            result = r
                            shown = null
                        }
                }
            }
        }
    }

    fun onHaveChange(value: String) {
        have = value
        saved[KEY_HAVE] = value
        fieldsChanged()
    }

    fun onWantChange(value: String) {
        want = value
        saved[KEY_WANT] = value
        fieldsChanged()
    }

    private fun fieldsChanged() {
        if (frozenFor != null && (have.trim() to want.trim()) != frozenFor) frozenFor = null
        if (pinned?.isFor(have.trim(), want.trim()) == false) pinned = null
    }

    /** Exchanges the fields, and records the query that makes. */
    fun swap() {
        freeze()
        val h = have
        onHaveChange(want)
        onWantChange(h)
        freeze()
    }

    /** Empties "You want" on the main screen, which shows and records the definition of "You have". */
    fun clearWant() {
        onWantChange("")
        freeze()
    }

    /** Empties both fields, recording the query once. */
    fun clearFields() {
        freeze()
        onHaveChange("")
        onWantChange("")
    }

    /** The query [freeze] was called for while the database was loading; recorded once it is ready. */
    private var freezeWhenLoaded: Pair<String, String>? = null

    /**
     * Records the current query in the history and makes it the previous result `_`, if it is
     * valid and not recorded yet. Called on explicit steps only, never while typing: returning
     * to the main screen from a field's page, changing the query there (Swap, "You want"
     * cleared), trying a help example, and using or replacing the query shown there.
     */
    fun freeze() {
        val h = have
        val w = want
        val key = h.trim() to w.trim()
        val u = units
        if (u == null) {
            freezeWhenLoaded = key
            return
        }
        if (h.isBlank() || key == frozenFor) return
        frozenFor = key
        val preview = previewKey(h, w)
        val r = records
        if (pinned == null) {
            if (usesPrevious(h, r.variables)) pinned = PinnedPrevious(key.first, null, r.previous)
            else if (usesPrevious(w, r.variables)) pinned = PinnedPrevious(key.first, key.second, r.previous)
        }
        val pin = pinned
        viewModelScope.launch {
            val now = evaluate(u, h, w, pin) ?: return@launch
            // Recording changes `_`, so a query using it must be shown as it was evaluated here,
            // not again by the preview still waiting to run.
            if (preview == previewKey(have, want)) {
                result = now
                shown = preview
            }
            if (!now.isError) record(u, r, HistoryEntry(key.first, key.second, now.headline), pin)
        }
    }

    /** What the preview's result depends on, apart from `_`. */
    private fun previewKey(h: String, w: String) = listOf(h, w, EngineOptions.from(settings), variablesVersion, units)

    /** The [previewKey] whose result [freeze] has already put in [result]. */
    private var shown: List<Any?>? = null

    private suspend fun record(u: Units, r: Records, entry: HistoryEntry, pin: PinnedPrevious?) {
        val options = EngineOptions.from(settings)
        // Running the query as committed sets `_` exactly as GNU units does after Enter.
        val (prev, value) = withContext(engineDispatcher) {
            options.applyTo(u)
            val before = u.previous
            if (pin != null) u.previous = pin.previous
            if (u.convert(entry.have, entry.want, commit = true).isError) {
                u.previous = before
                null
            } else u.previous to describePrevious(u)
        } ?: return
        r.previous = prev
        r.previousValue = value
        entry.value = prev
        val newest = r.history.firstOrNull()
        if (newest != null && completesDefinition(newest, entry)) {
            r.history[0] = entry
        } else if (newest != entry) {
            r.history.add(0, entry)
            if (r.history.size > MAX_HISTORY) r.history.removeRange(MAX_HISTORY, r.history.size)
        } else {
            newest.value = prev
        }
        saveHistory(r)
    }

    /** Puts a recorded query back into the fields, like recalling a line in GNU units. */
    fun restore(entry: HistoryEntry) = show(entry.have, entry.want)

    /** Puts an example from the help page into the fields and records it, as if it had been typed. */
    fun tryExample(have: String, want: String) {
        show(have, want)
        freeze()
    }

    /** Replaces both fields, recording the query that was there. */
    private fun show(have: String, want: String) {
        freeze()
        onHaveChange(have)
        onWantChange(want)
    }

    /** Deletes [entry]. Without the newest one, `_` goes back to the result before it. Returns what puts it back. */
    fun removeHistory(entry: HistoryEntry): () -> Unit {
        val r = records
        // Not by its text: the same query can be there twice.
        val i = r.history.indexOfFirst { it.id == entry.id }
        if (i < 0) return {}
        r.history.removeAt(i)
        historyEdited(r, newestChanged = i == 0)
        return {
            val at = minOf(i, r.history.size)
            r.history.add(at, entry)
            historyEdited(r, newestChanged = at == 0)
        }
    }

    /** Saves the history of [r], after making `_` the result of its newest query if that is another one now. */
    private fun historyEdited(r: Records, newestChanged: Boolean) {
        val newest = r.history.firstOrNull()
        if (newestChanged) r.previous = newest?.value
        viewModelScope.launch {
            val u = units
            if (newestChanged && u != null && r === records) {
                val (prev, value) = withContext(engineDispatcher) {
                    u.previous = newest?.value
                    // An entry from an earlier version: its query says what the value was, unless it used `_` itself.
                    if (newest != null && newest.value == null) u.convert(newest.have, newest.want, commit = true)
                    u.previous to describePrevious(u)
                }
                // Another edit or query may have come in between.
                if (r.history.firstOrNull() === newest) {
                    newest?.value = prev
                    r.previous = prev
                    r.previousValue = value
                }
            }
            saveHistory(r)
        }
    }

    /** Clears the history and `_` with it. */
    fun clearHistory() {
        val r = records
        r.history.clear()
        pinned = null
        r.previous = null
        r.previousValue = null
        viewModelScope.launch {
            units?.let { u -> withContext(engineDispatcher) { u.previous = null } }
            saveHistory(r)
        }
    }

    /** Works out [previousValue] with the current settings. */
    private suspend fun showPrevious(u: Units, r: Records) {
        val options = EngineOptions.from(settings)
        r.previousValue = withContext(engineDispatcher) { options.applyTo(u); describePrevious(u) }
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

    /** Why [expression] can't be the value of the variable [name], which may still be unfinished, or null if it can. */
    suspend fun variableValueError(name: String, expression: String): String? {
        val u = units ?: return null
        return withContext(engineDispatcher) { u.variableValueError(name, expression) }
    }

    /**
     * Defines the variable [name] (with its underscore) as the text [expression], or as what that
     * comes to now if [present] (`:=` in GNU units). Queries and results play no part in it.
     */
    fun saveVariable(name: String, expression: String, present: Boolean = false) {
        viewModelScope.launch {
            val u = units ?: return@launch
            val r = records
            val text = withContext(engineDispatcher) {
                val text = (if (present) u.presentValue(expression) else expression.trim()) ?: return@withContext null
                if (u.defineVariable(name, text) == null) text else null
            } ?: return@launch
            r.variables.removeAll { it.name == name }
            r.variables.add(0, Variable(name, text))
            variablesVersion++
            saveVariables(r)
        }
    }

    /** Moves a variable to the front after its name was inserted, so recent ones come first. */
    fun useVariable(name: String) {
        val r = records
        val i = r.variables.indexOfFirst { it.name == name }
        if (i <= 0) return
        r.variables.add(0, r.variables.removeAt(i))
        viewModelScope.launch { saveVariables(r) }
    }

    /** Deletes the variable [name]. Returns what puts it back, unless there is a new one of that name by then. */
    fun removeVariable(name: String): () -> Unit {
        val r = records
        val i = r.variables.indexOfFirst { it.name == name }
        if (i < 0) return {}
        val variable = r.variables.removeAt(i)
        variablesVersion++
        viewModelScope.launch {
            units?.let { u -> withContext(engineDispatcher) { u.removeVariable(name) } }
            saveVariables(r)
        }
        return { if (r.variables.none { it.name == name }) putBack(r, variable, i) }
    }

    private fun putBack(r: Records, variable: Variable, index: Int) {
        r.variables.add(minOf(index, r.variables.size), variable)
        viewModelScope.launch {
            units?.takeIf { r === records }?.let { u -> withContext(engineDispatcher) { u.restoreVariable(variable.name, variable.expression) } }
            variablesVersion++
            saveVariables(r)
        }
    }

    fun clearVariables() {
        val r = records
        val names = r.variables.map { it.name }
        r.variables.clear()
        variablesVersion++
        viewModelScope.launch {
            units?.let { u -> withContext(engineDispatcher) { names.forEach(u::removeVariable) } }
            saveVariables(r)
        }
    }

    private suspend fun saveHistory(r: Records) {
        val entries = r.history.toList()
        val prev = r.previous
        storeLock.withLock { withContext(Dispatchers.IO) { store.saveHistory(r.system, entries, prev) } }
    }

    private suspend fun saveVariables(r: Records) {
        val vars = r.variables.toList()
        storeLock.withLock { withContext(Dispatchers.IO) { store.saveVariables(r.system, vars) } }
    }

    /** Keeps [compatible] up to date, once per "You have" value rather than per keystroke in "You want". */
    private suspend fun followCompatible(u: Units) {
        // `_` and the variables can change what the same text means.
        snapshotFlow { have to if ('_' in have) variablesVersion to previousValue else null }.collectLatest { (h, _) ->
            compatible = null
            if (h.isBlank() || h.contains('=')) return@collectLatest
            delay(COMPATIBLE_DELAY_MS)
            val pin = pinned
            compatible = withContext(engineDispatcher) { u.withPrevious(pin) { u.compatible(h) } }
        }
    }

    /**
     * Updates the online data, as one units_cur run does: exchange rates, cryptocurrency and
     * metal prices, and (when BLS has published a new month) the consumer price index. Then reloads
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

    /** Lists in [matches] the units for [word], those in [fitting] first; none for a null word. */
    fun listMatches(word: String?, fitting: Compatible?) {
        matching?.cancel()
        val names = completer
        matching = viewModelScope.launch {
            matches = if (names == null || word == null) emptyList() else withContext(Dispatchers.Default) { names.list(word, fitting) }
        }
    }

    /** Reads the notes in the database for [catalog], once it is loaded. They are only needed for browsing. */
    suspend fun loadCatalog() {
        val u = units ?: return
        if (catalog != null) return
        val read = withContext(engineDispatcher) { UnitCatalog(u) }
        if (units === u) catalog = read
    }

    suspend fun searchCatalog(from: UnitCatalog, text: String, kinds: Set<UnitCatalog.Kind>, custom: Boolean): List<UnitCatalog.Match> =
        withContext(Dispatchers.Default) { from.search(text, kinds, custom) }

    /** What is right and wrong with [unit], entered in place of [editing] if given. Null while the database is loading. */
    suspend fun checkCustom(unit: CustomUnit, editing: CustomUnit?): CustomCheck? {
        val options = EngineOptions.from(settings)
        val u = units ?: return null
        return withContext(engineDispatcher) {
            options.applyTo(u)
            u.checkCustom(unit, editing)
        }
    }

    /** The user's other units that use [unit], and whether its name still means something without it. */
    suspend fun usersOf(unit: CustomUnit): CustomUsers {
        val u = units ?: return CustomUsers(emptyList(), false)
        return withContext(engineDispatcher) { u.usersOf(unit) }
    }

    /** The units of a unit list in the order it needs. */
    suspend fun largestFirst(list: List<String>): List<String> {
        val u = units ?: return list
        return withContext(engineDispatcher) { u.largestFirst(list) }
    }

    /** Adds [unit], which [checkCustom] has found complete, in place of [editing] if given. Reloads the database with it. */
    fun saveCustom(unit: CustomUnit, editing: CustomUnit?) {
        val i = custom.indexOfFirst { it.key == editing?.key }
        if (i >= 0) custom[i] = unit else custom.add(unit)
        customChanged()
    }

    fun removeCustom(unit: CustomUnit) {
        custom.removeAll { it.key == unit.key }
        customChanged()
    }

    private fun customChanged() {
        dataVersion++
        val all = custom.toList()
        viewModelScope.launch { storeLock.withLock { withContext(Dispatchers.IO) { store.saveCustomUnits(all) } } }
    }

    /** All about the [name] of a unit, prefix (with its dash), function or unit list, or null if there is none. */
    suspend fun unitDetails(from: UnitCatalog, name: String): UnitCatalog.Details? {
        val options = EngineOptions.from(settings)
        val u = units ?: return null
        return withContext(engineDispatcher) {
            options.applyTo(u)
            from.find(name)?.let(from::details)
        }
    }

    /**
     * Puts [entry] in [field] in place of what was there, and records the query that makes. A
     * function in "You have" still needs its input; returns true if so, for the field to be opened.
     */
    fun use(entry: UnitCatalog.Entry, field: Answer.Field): Boolean {
        freeze()
        val needsInput = field == Answer.Field.HAVE &&
            entry.kind in setOf(UnitCatalog.Kind.FUNCTION, UnitCatalog.Kind.TABLE, UnitCatalog.Kind.BUILTIN_FUNCTION)
        val text = if (needsInput) "${entry.typed}()" else entry.typed
        if (field == Answer.Field.HAVE) onHaveChange(text) else onWantChange(text)
        if (!needsInput) freeze()
        return needsInput
    }

    fun clearMatches() {
        matching?.cancel()
        matches = emptyList()
    }

    private suspend fun evaluate(u: Units, h: String, w: String, pin: PinnedPrevious? = pinned): ResultView? {
        if (h.isBlank()) return null
        // GNU units' typed `_name = expression` needs an explicit Enter; here variables are
        // defined on their own screen instead.
        if (h.contains('=')) {
            val msg = getApplication<Application>().getString(R.string.variable_typed)
            return ResultView(Answer.Kind.ERROR, msg, null, emptyList(), msg, Answer.Field.HAVE, -1)
        }
        // Settings are Compose state, read on the main thread and handed to the engine thread.
        val options = EngineOptions.from(settings)
        return withContext(engineDispatcher) {
            options.applyTo(u)
            val answer: Answer = u.withPrevious(pin) { u.convert(h, w, commit = false) }
            ResultView.from(h.trim(), answer)
        }
    }

    private companion object {
        const val KEY_HAVE = "have"
        const val KEY_WANT = "want"
        const val KEY_FROZEN_HAVE = "frozen_have"
        const val KEY_FROZEN_WANT = "frozen_want"
        const val KEY_PINNED_HAVE = "pinned_have"
        const val KEY_PINNED_WANT = "pinned_want"
        const val KEY_PINNED_PREVIOUS = "pinned_previous"
        const val MAX_HISTORY = 1000
        const val PREVIEW_DELAY_MS = 500L
        const val ERROR_DELAY_MS = 1200L
        const val COMPATIBLE_DELAY_MS = 200L
    }
}

/** One unit system's history, previous result `_` and variables: expressions can mean something else in another system. */
private class Records(val system: UnitSystem, history: List<HistoryEntry>, var previous: String?, variables: List<Variable>) {
    val history = mutableStateListOf<HistoryEntry>().apply { addAll(history) }
    val variables = mutableStateListOf<Variable>().apply { addAll(variables) }
    var previousValue by mutableStateOf<String?>(null)
}

/** A snapshot of the settings that change engine output, applied on the engine thread. */
private data class EngineOptions(
    val format: NumberFormat,
    val precision: Int,
    val style: ResultStyle,
    val showInverse: Boolean,
    val roundLists: Boolean,
    val showFactor: Boolean,
    val reciprocal: Boolean,
) {
    fun applyTo(u: Units) {
        u.format = format
        u.precision = precision
        u.round = roundLists
        u.showFactor = showFactor
        u.strict = !reciprocal
        when (style) {
            ResultStyle.FULL -> { u.verbose = 2; u.oneLine = !showInverse }
            // units -t without its --strict, which is a setting of its own: --compact --one-line
            ResultStyle.NUMBER_ONLY -> { u.verbose = 0; u.oneLine = true }
        }
    }

    companion object {
        fun from(s: AppSettings) =
            EngineOptions(
                s.numberFormat, s.precision, s.resultStyle, s.showInverse, s.roundLists, s.showFactor, s.reciprocal,
            )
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
        /** e.g. "Currency exchange rates from exchangerate-api.com (USD base) on 2026-04-01". */
        val currencyMessage: String? = null,
        /** e.g. "Consumer price index data from US BLS, 2026-03-28". */
        val cpiMessage: String? = null,
        /** The newest month in the consumer price index data. */
        val cpiMonth: java.time.YearMonth? = null,
        /** When the cryptocurrency and the metal prices were fetched. */
        val cryptoDate: java.time.LocalDate? = null,
        val metalsDate: java.time.LocalDate? = null,
    ) : DatabaseStatus
}

/** The value [previous] that `_` keeps for the "You have" text [have], and only with the "You want" text [want] if given. */
private class PinnedPrevious(val have: String, val want: String?, val previous: String?) {
    fun isFor(have: String, want: String) = have == this.have && (this.want == null || want == this.want)
}

/** Runs [block] with `_` as [pin] has it, if given. Runs on the engine thread. */
private inline fun <T> Units.withPrevious(pin: PinnedPrevious?, block: () -> T): T {
    if (pin == null) return block()
    val current = previous
    previous = pin.previous
    return try { block() } finally { previous = current }
}

private val PreviousName = Regex("""(?<![A-Za-z_])_[2-9]?(?!\w)""")

/** True if [expression] refers to a variable such as `_x`, or to the previous result `_`, so its value can change. */
internal fun usesVariables(expression: String) = VariableName.containsMatchIn(expression)

private val VariableName = Regex("""(?<![^\s\d.,;~*/+\-^|()])_""")

/** True if [expression] refers to the previous result `_`, not just to a variable such as `_x`. */
internal fun usesPrevious(expression: String) = PreviousName.containsMatchIn(expression)

/**
 * True if [expression] refers to `_` itself or through [variables]. A variable counts as used if its
 * name appears at all, so `_ab` also counts as `_a`: a needless yes does no harm.
 */
internal fun usesPrevious(expression: String, variables: List<Variable>): Boolean {
    if (usesPrevious(expression)) return true
    val (used, others) = variables.partition { it.name in expression }
    return used.any { usesPrevious(it.expression, others) }
}

/**
 * True if [entry] is the query of [newest], a definition, with "You want" now filled in. It takes
 * the definition's place in the history, so one query typed in two steps is one entry.
 */
internal fun completesDefinition(newest: HistoryEntry, entry: HistoryEntry) =
    newest.want.isEmpty() && entry.want.isNotEmpty() && newest.have == entry.have
