package us.stiffler.smoot.core

/**
 * Suggests unit, prefix, function and unit-list names for the word being typed, the way
 * GNU units completes names with Tab (readline), for an autocomplete menu.
 *
 * Built once per [Database]; [complete] scans the ~7,000 names, which takes well under a
 * millisecond. Ranking: names starting with the typed text in the same case first, then
 * case-insensitive matches; within each group an exact match, then commoner names, then
 * shorter, then alphabetical. "Common" is how often a name is used in the definitions of
 * other units: `m`, `inch`, `pound` and `gallon` appear in hundreds, obscure units in none.
 * The user's own names come right after an exact match.
 */
class Completer(private val db: Database) {
    enum class Kind {
        UNIT, PREFIX, UNIT_LIST,

        /** A function from the data files, such as `tempF`, whose bare name can be converted to. */
        FUNCTION,

        /** A function of the parser, such as `sqrt`, which means nothing without its parentheses. */
        BUILTIN_FUNCTION,
    }

    data class Suggestion(
        /** The name, as it is typed. */
        val name: String,
        val kind: Kind,
        /** The definition as written in the data file, or a short description. */
        val definition: String,
        /** Whether it is conformable with the units passed to [complete]. */
        val compatible: Boolean = false,
        /** Whether it is one of the user's own, or uses one as its prefix or unit. */
        val custom: Boolean = false,
    )

    private class Entry(val name: String, val lower: String, val kind: Kind, val uses: Int, val custom: Boolean)

    private val entries: List<Entry>

    init {
        val uses = HashMap<String, Int>()
        fun count(def: String) {
            for (token in TOKEN.findAll(def)) uses.merge(token.value, 1, Int::plus)
        }
        db.units.values.forEach(::count)
        db.prefixes.values.forEach(::count)
        for (f in db.functions.values) { f.forward.def?.let(::count); f.forward.params.forEach { it.dimen?.let(::count) }; f.tableUnit?.let(::count) }
        db.aliases.values.forEach { count(it.definition) }

        val list = ArrayList<Entry>(db.unitCount + db.prefixCount + db.functionCount + db.aliases.size + BuiltinFunction.descriptions.size)
        // The parser reads a built-in function's name before looking in the database.
        fun add(name: String, kind: Kind) {
            if (kind == Kind.BUILTIN_FUNCTION || name !in BuiltinFunction.descriptions) {
                val custom = if (kind == Kind.PREFIX) "$name-" else name
                list.add(Entry(name, name.lowercase(), kind, uses[name] ?: 0, custom in db.customUnits))
            }
        }
        BuiltinFunction.descriptions.keys.forEach { add(it, Kind.BUILTIN_FUNCTION) }
        db.units.keys.forEach { add(it, Kind.UNIT) }
        // A prefix that is also a unit name (e.g. "k", "micro"?) is listed once, as a unit.
        db.prefixes.keys.filter { it !in db.units }.forEach { add(it, Kind.PREFIX) }
        db.functions.keys.forEach { add(it, Kind.FUNCTION) }
        db.aliases.keys.forEach { add(it, Kind.UNIT_LIST) }
        entries = list
    }

    /**
     * Up to [limit] names starting with [prefix], those in [compatible] first (everyday ones
     * leading), then the others in whatever room is left. An empty prefix gives the best known
     * compatible names.
     */
    fun complete(prefix: String, compatible: Compatible, limit: Int = 8): List<Suggestion> {
        val everyday = compatible.everyday.filter { it.startsWith(prefix) }
        val exactFirst = everyday.filter { it == prefix } + everyday.filter { it != prefix }
        val rest = if (prefix.isEmpty()) {
            entries.filter { it.name in compatible.names && !isDimensionName(it.name) }
                .sortedWith(compareBy<Entry> { !it.custom }.thenByDescending { it.uses }.thenBy { it.name.length }.thenBy { it.name })
                .take(limit).map(::suggestion)
        } else {
            complete(prefix, limit) { it in compatible.names }
        }
        val fitting = (exactFirst.map(::suggestion) + rest).distinctBy { it.name }.take(limit).map { it.copy(compatible = true) }
        val seen = fitting.mapTo(HashSet()) { it.name }
        return (fitting + complete(prefix, limit).filter { it.name !in seen }).take(limit)
    }

    /**
     * Everything worth choosing from for [prefix], for a scrolling list: names starting with it
     * as [complete] ranks them, then those only containing it (GNU units' `search`), then units
     * with a prefix (`kilosec`). Names in [compatible] come before all others, of which there are
     * at most [maxOthers]. An empty prefix lists every compatible name, the user's own and everyday ones first.
     */
    fun list(prefix: String, compatible: Compatible?, maxOthers: Int = 100): List<Suggestion> {
        val names = compatible?.names.orEmpty()
        val everyday = compatible?.everyday.orEmpty().filter { it.startsWith(prefix) }.sortedByDescending { it == prefix }
        if (prefix.isEmpty()) {
            val (custom, others) = names.sortedWith(compareBy<String> { isDimensionName(it) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it }.thenBy { it })
                .partition { it in db.customUnits }
            return (custom + everyday + others).distinct().map { suggestion(it).copy(compatible = true) }
        }
        val lower = prefix.lowercase()
        val ranked = entries.filter { it.lower.contains(lower) }.sortedWith(
            compareBy<Entry> { if (it.lower.startsWith(lower)) 0 else 1 }
                .thenBy { if (it.name.startsWith(prefix)) 0 else 1 }
                .thenBy { if (it.name == prefix) 0 else 1 }
                .thenBy { !it.custom }
                .thenByDescending { it.uses }.thenBy { it.name.length }.thenBy { it.name },
        )
        val (fitting, others) = ranked.partition { it.name in names }
        // A made-up "yarabicfeet" (yocto-arabicfeet) is less likely meant than any real name.
        fun prefixed(accept: (String) -> Boolean) = complete(prefix, 8, accept).filter { it.name !in byName }
        val fits = (everyday.map(::suggestion) + fitting.map(::suggestion) + prefixed { it in names }).distinctBy { it.name }
        return fits.map { it.copy(compatible = true) } +
            (others.take(maxOthers).map(::suggestion) + prefixed { it !in names }).take(maxOthers)
    }

    /** `LENGTH`, `AREA`, ...: names the data files give to dimensions, for use in definitions. */
    private fun isDimensionName(name: String) = name.length >= 4 && name.all { it in 'A'..'Z' || it == '_' }

    /** Up to [limit] names starting with [prefix], best first. Empty for an empty prefix. */
    fun complete(prefix: String, limit: Int = 8): List<Suggestion> = complete(prefix, limit) { true }

    /** [complete] with only the names (without a prefix such as `kilo`) that [accept] passes. */
    private fun complete(prefix: String, limit: Int, accept: (String) -> Boolean): List<Suggestion> {
        if (prefix.isEmpty()) return emptyList()
        val lowerPrefix = prefix.lowercase()
        val matches = entries.filter { it.lower.startsWith(lowerPrefix) && accept(it.name) }
        val ranked = matches.sortedWith(
            compareBy<Entry> { if (it.name.startsWith(prefix)) 0 else 1 }
                .thenBy { if (it.name == prefix) 0 else 1 }
                .thenBy { !it.custom }
                .thenByDescending { it.uses }
                .thenBy { it.name.length }
                .thenBy { it.name },
        )
        val result = ranked.take(limit).mapTo(ArrayList(), ::suggestion)
        // "kilosec": a prefix followed by the start of a unit name completes to "kilosecond".
        if (result.size < limit) {
            val seen = result.mapTo(HashSet()) { it.name }
            for (p in prefixesByLength) {
                if (result.size >= limit) break
                if (prefix.length <= p.length || !prefix.startsWith(p)) continue
                for (unit in complete(prefix.substring(p.length), limit, accept)) {
                    // Skip what is already typed ("kilosec" from prefix kilo and unit sec).
                    if (unit.kind != Kind.UNIT || p + unit.name == prefix || !seen.add(p + unit.name)) continue
                    result += Suggestion(p + unit.name, Kind.UNIT, "$p- ${unit.definition}", custom = unit.custom || "$p-" in db.customUnits)
                    if (result.size >= limit) break
                }
            }
        }
        return result
    }

    /** Prefix names, longest first ("kilo" before "k"). */
    private val prefixesByLength = db.prefixes.keys.sortedByDescending { it.length }

    private fun suggestion(e: Entry) = Suggestion(e.name, e.kind, describe(e), custom = e.custom)

    /**
     * The function to convert to if [text] is only its name with empty parentheses, which are an
     * error: `tempF` for `tempF()`. Otherwise [text], also for built-in functions, whose name alone
     * is an error too.
     */
    fun conversionTarget(text: String): String {
        val name = text.removeSuffix("()")
        return if (name != text && byName[name]?.kind == Kind.FUNCTION) name else text
    }

    private val byName by lazy { entries.associateBy { it.name } }

    /** A name from the database, or a prefixed unit such as `km`, described as "kilo- m". */
    private fun suggestion(name: String): Suggestion {
        byName[name]?.let { return suggestion(it) }
        val p = prefixesByLength.firstOrNull { name.startsWith(it) && name.substring(it.length) in db.units }
            ?: return Suggestion(name, Kind.UNIT, "")
        val long = db.prefixes[p]!!.trim().takeIf { it in db.prefixes } ?: p
        val unit = name.substring(p.length)
        return Suggestion(name, Kind.UNIT, "$long- $unit", custom = unit in db.customUnits || "$p-" in db.customUnits)
    }

    private fun describe(e: Entry): String = when (e.kind) {
        Kind.UNIT -> db.units[e.name]!!.let { if (it.contains('!')) "<primitive unit>" else it.trim() }
        Kind.PREFIX -> db.prefixes[e.name]!!.trim()
        Kind.FUNCTION -> db.functions[e.name]!!.let { f ->
            if (f.table != null) "<piecewise linear>" else "(${f.forward.params.joinToString(", ") { it.name }}) = ${f.forward.def}"
        }
        Kind.BUILTIN_FUNCTION -> BuiltinFunction.descriptions[e.name]!!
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
         * True if the word at [cursor] stands alone as a unit, perhaps with a number or in a unit
         * list ("cm", "3 cm", "ft;in"), rather than being part of an expression such as "m/s",
         * where it need not have the dimensions of the whole.
         */
        fun isWholeUnit(text: String, cursor: Int): Boolean {
            val word = wordAt(text, cursor) ?: return text.isBlank()
            val before = text.substring(0, word.first).substringAfterLast(';')
            val after = text.substring(word.last + 1).substringBefore(';')
            return after.isBlank() && LEADING_NUMBER.replace(before.trim(), "").isEmpty()
        }

        /**
         * Replaces the word at [cursor] with [name]. Returns the new text and cursor position
         * (just after the name).
         */
        fun replaceWord(text: String, cursor: Int, name: String): Pair<String, Int> {
            val word = wordAt(text, cursor) ?: return (text.substring(0, cursor) + name + text.substring(cursor)) to cursor + name.length
            return (text.substring(0, word.first) + name + text.substring(word.last + 1)) to word.first + name.length
        }

        /**
         * [replaceWord] with a picked suggestion, and the cursor after it. A unit gets no space: see
         * [isFinished] and [separate] for how typing goes on. A function gets parentheses, with the
         * cursor inside, or uses the ones already there. See [opensNothing] for going without them.
         */
        fun insertPicked(text: String, cursor: Int, picked: Suggestion): Pair<String, Int> {
            val (new, end) = replaceWord(text, cursor, picked.name)
            if (picked.kind == Kind.FUNCTION || picked.kind == Kind.BUILTIN_FUNCTION) {
                val next = (end until new.length).firstOrNull { new[it] != ' ' }
                if (next != null && new[next] == '(') return new to next + 1
                return new.substring(0, end) + "()" + new.substring(end) to end + 1
            }
            return new to end
        }

        /**
         * True if the cursor is right after a name that was picked rather than typed, so that there is
         * nothing left to suggest for it. [picked] is the text up to the end of that name. A power
         * written against the name (`foot2`, which is `foot^2`) belongs to it.
         */
        fun isFinished(text: String, cursor: Int, picked: String): Boolean {
            if (!text.startsWith(picked) || cursor < picked.length) return false
            if (cursor < text.length && !endsName(text[cursor])) return false
            return when (cursor - picked.length) {
                0 -> true
                1 -> text[picked.length] in '2'..'9' && !picked.last().isDigit()
                else -> false
            }
        }

        /**
         * [new] with a space after the picked name if the edit from [old], with the cursor at
         * [cursor], typed another name right against it: `foot` and `p` give `foot p`, not `footp`.
         * Null if no space is needed, as before an operator or a power. See [isFinished] for [picked].
         */
        fun separate(old: String, cursor: Int, new: String, picked: String): String? {
            if (!isFinished(old, cursor, picked) || new.length <= old.length) return null
            val before = old.substring(0, cursor)
            if (!new.startsWith(before) || !new.endsWith(old.substring(cursor)) || !startsName(new[cursor])) return null
            return before + " " + new.substring(cursor)
        }

        /** Also for symbols such as `×`, which are read as operators. */
        private fun endsName(c: Char) = Database.replaceOperators(c.toString()).all { it in DELIMITERS }

        private fun startsName(c: Char) = !endsName(c) && !c.isDigit() && c != '.' && c.category != CharCategory.OTHER_NUMBER

        /**
         * True if the edit from [old] to [new] only typed a `)` in front of another, leaving one too
         * many. The cursor should then move past the one already there, such as the one that
         * [insertPicked] put in, for `sqrt(9)` typed in full.
         */
        fun closesTwice(old: String, cursor: Int, new: String): Boolean =
            old.getOrNull(cursor) == ')' && new == old.substring(0, cursor) + ")" + old.substring(cursor) &&
                new.count { it == ')' } > new.count { it == '(' }

        /**
         * True if the edit from [old] to [new] only deleted the `(` before the cursor of an empty `()`.
         * The `)` should then go too, as in code editors: that turns a picked `tempF()` into `tempF`,
         * for converting to it or looking up its definition.
         */
        fun opensNothing(old: String, cursor: Int, new: String): Boolean =
            cursor > 0 && old.startsWith("()", cursor - 1) && new == old.removeRange(cursor - 1, cursor)

        /**
         * True if the edit from [old] to [new] only typed a `(`, in place of [start] until [end], that
         * should get its `)` right away. Not directly before a name or number, which is probably
         * about to be enclosed, nor if a `)` without a `(` is already there.
         */
        fun opensParentheses(old: String, start: Int, end: Int, new: String): Boolean {
            if (new != old.replaceRange(start, end, "(")) return false
            val next = old.getOrNull(end)
            return (next == null || next != '(' && endsName(next)) && new.count { it == '(' } > new.count { it == ')' }
        }
    }
}
