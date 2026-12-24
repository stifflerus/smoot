package us.stiffler.smoot

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A query recorded in the history: both fields and the result as it was shown. */
data class HistoryEntry(val have: String, val want: String, val result: String) {
    /** A key for list rows; not part of equality, so equal queries still compare equal. */
    val id: Long = nextId.incrementAndGet()

    private companion object {
        val nextId = java.util.concurrent.atomic.AtomicLong()
    }
}

/** A run-time variable `_name = expression`, kept as text like GNU units does. */
data class Variable(val name: String, val expression: String)

/**
 * Saves the history, the previous result `_` and the variables in the app's files, so they
 * survive restarts as GNU units' `~/.units_history` does.
 */
class QueryStore(context: Context) {
    private val historyFile = AtomicFile(File(context.filesDir, "history.json"))
    private val variablesFile = AtomicFile(File(context.filesDir, "variables.json"))

    class History(val entries: List<HistoryEntry>, val previous: String?)

    class Variables(val system: String?, val variables: List<Variable>)

    fun loadHistory(): History {
        val o = read(historyFile) ?: return History(emptyList(), null)
        val list = o.optJSONArray("entries") ?: JSONArray()
        val entries = (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.let { HistoryEntry(it.optString("have"), it.optString("want"), it.optString("result")) }
        }
        return History(entries, o.optString("previous").ifEmpty { null })
    }

    fun saveHistory(entries: List<HistoryEntry>, previous: String?) {
        val list = JSONArray()
        for (e in entries) list.put(JSONObject().put("have", e.have).put("want", e.want).put("result", e.result))
        write(historyFile, JSONObject().put("entries", list).apply { if (previous != null) put("previous", previous) })
    }

    fun loadVariables(): Variables {
        val o = read(variablesFile) ?: return Variables(null, emptyList())
        val list = o.optJSONArray("variables") ?: JSONArray()
        val vars = (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.let { Variable(it.optString("name"), it.optString("expression")) }
        }
        return Variables(o.optString("system").ifEmpty { null }, vars)
    }

    fun saveVariables(system: String, variables: List<Variable>) {
        val list = JSONArray()
        for (v in variables) list.put(JSONObject().put("name", v.name).put("expression", v.expression))
        write(variablesFile, JSONObject().put("system", system).put("variables", list))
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
}
