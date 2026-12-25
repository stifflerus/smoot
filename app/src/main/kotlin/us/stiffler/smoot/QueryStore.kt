package us.stiffler.smoot

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.UnitCatalog
import java.io.File

/** A query recorded in the history: both fields and the result as it was shown. */
data class HistoryEntry(val have: String, val want: String, val result: String) {
    /** A key for list rows; not part of equality, so equal queries still compare equal. */
    val id: Long = nextId.incrementAndGet()

    /**
     * The value `_` got from the query, exactly (e.g. "0.9144 m"), for when this is the newest one
     * again. Null if it isn't known: earlier versions didn't save it.
     */
    var value: String? = null

    private companion object {
        val nextId = java.util.concurrent.atomic.AtomicLong()
    }
}

/** A run-time variable `_name = expression`, kept as text like GNU units does. */
data class Variable(val name: String, val expression: String)

/**
 * Saves the history, the previous result `_` and the variables in the app's files, so they
 * survive restarts as GNU units' `~/.units_history` does. Each unit system has its own files. The
 * custom units, which GNU units has in `~/.units`, are shared by all.
 */
class QueryStore(context: Context) {
    private val dir = context.filesDir

    private fun historyFile(system: UnitSystem) = AtomicFile(File(dir, "history-${system.value}.json"))
    private fun variablesFile(system: UnitSystem) = AtomicFile(File(dir, "variables-${system.value}.json"))

    class History(val entries: List<HistoryEntry>, val previous: String?)

    /**
     * Earlier versions kept one history and one set of variables. Hands them to [selected], the
     * unit system in use when the app was updated (the variables' file names its own system).
     */
    fun migrate(selected: UnitSystem) {
        val history = AtomicFile(File(dir, "history.json"))
        if (read(history) != null) move(history, historyFile(selected))
        val variables = AtomicFile(File(dir, "variables.json"))
        read(variables)?.let { o ->
            val system = UnitSystem.entries.firstOrNull { it.value == o.optString("system") } ?: selected
            move(variables, variablesFile(system))
        }
        UnitSystem.entries.forEach(::renameCommas)
    }

    /**
     * Names could contain a comma until GNU units 2.25, which uses it between the arguments of a
     * function and renamed its own units with an underscore. Does the same for the variables, and
     * for the queries and variables that use either.
     */
    private fun renameCommas(system: UnitSystem) {
        val variables = loadVariables(system)
        val taken = variables.mapTo(HashSet()) { it.name }
        val names = RENAMED_UNITS + variables.map { it.name }.filter { ',' in it }.associateWith { old ->
            generateSequence(old.replace(',', '_')) { it + "x" }.first(taken::add)
        }
        fun rename(text: String) = if (',' in text) NAME_WITH_COMMA.replace(text) { names[it.value] ?: it.value } else text

        // The variables last: they are what the new names come from, should the app stop halfway.
        val history = loadHistory(system)
        val entries = history.entries.map { e -> HistoryEntry(rename(e.have), rename(e.want), e.result).also { it.value = e.value } }
        if (entries != history.entries) saveHistory(system, entries, history.previous)
        val renamed = variables.map { Variable(rename(it.name), rename(it.expression)) }
        if (renamed != variables) saveVariables(system, renamed)
    }

    /** Renames, so nothing is lost if the app stops halfway; never replaces a file already there. */
    private fun move(from: AtomicFile, to: AtomicFile) {
        if (!to.baseFile.exists()) from.baseFile.renameTo(to.baseFile)
    }

    fun loadHistory(system: UnitSystem): History {
        val o = read(historyFile(system)) ?: return History(emptyList(), null)
        val list = o.optJSONArray("entries") ?: JSONArray()
        val entries = (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.let { 
                HistoryEntry(it.optString("have"), it.optString("want"), it.optString("result")).apply { value = it.optString("value").ifEmpty { null } }
            }
        }
        val previous = o.optString("previous").ifEmpty { null }
        entries.firstOrNull()?.let { if (it.value == null) it.value = previous }
        return History(entries, previous)
    }

    fun saveHistory(system: UnitSystem, entries: List<HistoryEntry>, previous: String?) {
        val list = JSONArray()
        for (e in entries) list.put(JSONObject().put("have", e.have).put("want", e.want).put("result", e.result).putOpt("value", e.value))
        write(historyFile(system), JSONObject().put("entries", list).apply { if (previous != null) put("previous", previous) })
    }

    fun loadVariables(system: UnitSystem): List<Variable> {
        val o = read(variablesFile(system)) ?: return emptyList()
        val list = o.optJSONArray("variables") ?: JSONArray()
        return (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.let { Variable(it.optString("name"), it.optString("expression")) }
        }
    }

    fun saveVariables(system: UnitSystem, variables: List<Variable>) {
        val list = JSONArray()
        for (v in variables) list.put(JSONObject().put("name", v.name).put("expression", v.expression))
        write(variablesFile(system), JSONObject().put("variables", list))
    }

    private val customFile = AtomicFile(File(dir, "custom-units.json"))

    fun loadCustomUnits(): List<CustomUnit> {
        val list = read(customFile)?.optJSONArray("units") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::customUnit) }
    }

    fun saveCustomUnits(units: List<CustomUnit>) {
        write(customFile, JSONObject().put("units", JSONArray(units.map { it.toJson() })))
    }

    private fun read(file: AtomicFile): JSONObject? = try {
        JSONObject(file.readFully().toString(Charsets.UTF_8))
    } catch (e: Exception) {
        null // missing or unreadable: start empty
    }

    private fun write(file: AtomicFile, o: JSONObject) {
        val out = file.startWrite()
        try {
            out.write(o.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }

    private companion object {
        val RENAMED_UNITS = listOf("p", "n", "mu").associate { "lambda_C,$it" to "lambda_C_$it" }

        /** A name as GNU units read it when it could contain commas. */
        val NAME_WITH_COMMA = Regex("""[^~;+\-*/|\s^(),\d.][^~;+\-*/|\s^()]*,[^~;+\-*/|\s^()]*""")
    }
}

internal fun CustomUnit.toJson(): JSONObject = JSONObject().put("kind", kind.name).put("name", name).put("definition", definition).put("note", note)
    .put("list", JSONArray(list)).put("inputs", pairs(inputs)).put("resultUnit", resultUnit).put("inverse", inverse)
    .put("points", pairs(points))

private fun pairs(list: List<Pair<String, String>>) = JSONArray(list.map { (a, b) -> JSONArray(listOf(a, b)) })

private fun JSONObject.pairs(name: String): List<Pair<String, String>> {
    val list = optJSONArray(name) ?: JSONArray()
    return (0 until list.length()).mapNotNull { i -> list.optJSONArray(i)?.let { it.optString(0) to it.optString(1) } }
}

/** The unit that [toJson] wrote, or null if its kind is unknown. */
internal fun customUnit(o: JSONObject): CustomUnit? {
    val kind = UnitCatalog.Kind.entries.firstOrNull { it.name == o.optString("kind") } ?: return null
    val list = o.optJSONArray("list") ?: JSONArray()
    return CustomUnit(
        kind, o.optString("name"), o.optString("definition"), o.optString("note"),
        list = (0 until list.length()).map(list::optString),
        // The first test version had room for one input only.
        inputs = o.pairs("inputs").ifEmpty { listOf(o.optString("parameter", "x") to o.optString("inputUnit")) },
        resultUnit = o.optString("resultUnit"),
        inverse = o.optString("inverse"),
        points = o.pairs("points"),
    )
}
