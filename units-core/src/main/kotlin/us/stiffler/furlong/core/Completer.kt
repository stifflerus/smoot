package us.stiffler.furlong.core

/**
 * Suggests unit, prefix, function and unit-list names for the word being typed, the way
 * GNU units completes names with Tab (readline), for an autocomplete menu.
 *
 * Built once per [Database]; [complete] scans the ~7,000 names, which takes well under a
 * millisecond. Ranking: names starting with the typed text in the same case first, then
 * case-insensitive matches; within each group an exact match, then commoner names, then
 * shorter, then alphabetical. "Common" is how often a name is used in the definitions of
 * other units: `m`, `inch`, `pound` and `gallon` appear in hundreds, obscure units in none.
 */
class Completer(private val db: Database) {
    enum class Kind { UNIT, PREFIX, FUNCTION, UNIT_LIST }

    data class Suggestion(
        /** The name, as it is typed. */
        val name: String,
        val kind: Kind,
        /** The definition as written in the data file, or a short description. */
        val definition: String,
    )

    private class Entry(val name: String, val lower: String, val kind: Kind, val uses: Int)

    private val entries: List<Entry>

    init {
        val uses = HashMap<String, Int>()
        fun count(def: String) {
            for (token in TOKEN.findAll(def)) uses.merge(token.value, 1, Int::plus)
        }
        db.units.values.forEach(::count)
        db.prefixes.values.forEach(::count)
        for (f in db.functions.values) { f.forward.def?.let(::count); f.forward.dimen?.let(::count); f.tableUnit?.let(::count) }
        db.aliases.values.forEach { count(it.definition) }

        val list = ArrayList<Entry>(db.unitCount + db.prefixCount + db.functionCount + db.aliases.size)
        fun add(name: String, kind: Kind) = list.add(Entry(name, name.lowercase(), kind, uses[name] ?: 0))
        db.units.keys.forEach { add(it, Kind.UNIT) }
        // A prefix that is also a unit name (e.g. "k", "micro"?) is listed once, as a unit.
        db.prefixes.keys.filter { it !in db.units }.forEach { add(it, Kind.PREFIX) }
        db.functions.keys.forEach { add(it, Kind.FUNCTION) }
        db.aliases.keys.forEach { add(it, Kind.UNIT_LIST) }
        entries = list
    }

    /** Up to [limit] names starting with [prefix], best first. Empty for an empty prefix. */
    fun complete(prefix: String, limit: Int = 8): List<Suggestion> {
        if (prefix.isEmpty()) return emptyList()
        val lowerPrefix = prefix.lowercase()
        val matches = entries.filter { it.lower.startsWith(lowerPrefix) }
        val ranked = matches.sortedWith(
            compareBy<Entry> { if (it.name.startsWith(prefix)) 0 else 1 }
                .thenBy { if (it.name == prefix) 0 else 1 }
                .thenByDescending { it.uses }
                .thenBy { it.name.length }
                .thenBy { it.name },
        )
        val result = ranked.take(limit).mapTo(ArrayList()) { Suggestion(it.name, it.kind, describe(it)) }
        // "kilosec": a prefix followed by the start of a unit name completes to "kilosecond".
        if (result.size < limit) {
            val seen = result.mapTo(HashSet()) { it.name }
            for (p in prefixesByLength) {
                if (result.size >= limit) break
                if (prefix.length <= p.length || !prefix.startsWith(p)) continue
                for (unit in complete(prefix.substring(p.length), limit)) {
                    // Skip what is already typed ("kilosec" from prefix kilo and unit sec).
                    if (unit.kind != Kind.UNIT || p + unit.name == prefix || !seen.add(p + unit.name)) continue
                    result += Suggestion(p + unit.name, Kind.UNIT, "$p- ${unit.definition}")
                    if (result.size >= limit) break
                }
            }
        }
        return result
    }

    /** Prefix names, longest first ("kilo" before "k"). */
    private val prefixesByLength = db.prefixes.keys.sortedByDescending { it.length }

    private fun describe(e: Entry): String = when (e.kind) {
        Kind.UNIT -> db.units[e.name]!!.let { if (it.contains('!')) "<primitive unit>" else it.trim() }
        Kind.PREFIX -> db.prefixes[e.name]!!.trim()
        Kind.FUNCTION -> db.functions[e.name]!!.let { f ->
            if (f.table != null) "<piecewise linear>" else "(${f.forward.param}) = ${f.forward.def}"
        }
        Kind.UNIT_LIST -> db.aliases[e.name]!!.definition
    }

    companion object {
        /** Characters that end a name in an expression (GNU units' operators and grouping). */
        private const val DELIMITERS = " \t*/+-^|()[],;=~:!"

        private val TOKEN = Regex("""[^\s*/+\-^|()\[\],;=~:!0-9.][^\s*/+\-^|()\[\],;=~:!]*""")

        /** A number at the start of a word, as GNU units reads it: "2", "3.5", ".5", "1e3", "2.5E-3". */
        private val LEADING_NUMBER = Regex("""^(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")

        /**
         * The name containing the cursor (start inclusive, end exclusive), or null. A number
         * written against a unit is not part of it: in "2lbf" the name is "lbf".
         */
        fun wordAt(text: String, cursor: Int): IntRange? {
            val c = cursor.coerceIn(0, text.length)
            var start = c
            while (start > 0 && text[start - 1] !in DELIMITERS) start--
            var end = c
            while (end < text.length && text[end] !in DELIMITERS) end++
            LEADING_NUMBER.find(text.substring(start, end))?.let { start += it.value.length }
            return if (start >= end || c < start) null else start until end
        }

        /**
         * The part of the name before the cursor to complete, or null if the cursor is not in
         * a name (e.g. in a number such as "3" or "2.5").
         */
        fun prefixAt(text: String, cursor: Int): String? {
            val word = wordAt(text, cursor) ?: return null
            val c = cursor.coerceIn(0, text.length)
            if (c <= word.first) return null
            return text.substring(word.first, c)
        }

        /**
         * Replaces the word at [cursor] with [name]. Returns the new text and cursor position
         * (just after the name).
         */
        fun replaceWord(text: String, cursor: Int, name: String): Pair<String, Int> {
            val word = wordAt(text, cursor) ?: return (text.substring(0, cursor) + name + text.substring(cursor)) to cursor + name.length
            return (text.substring(0, word.first) + name + text.substring(word.last + 1)) to word.first + name.length
        }
    }
}
