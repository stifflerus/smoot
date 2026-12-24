package us.stiffler.smoot.core

/**
 * Everything the database defines, to browse and read about: each name with its definition and
 * the comments about it in the data files.
 *
 * Reading the comments takes a moment, so a catalog is built when it is first needed, and off the
 * main thread. Custom units are part of it, run-time variables aren't.
 */
class UnitCatalog(private val units: Units) {
    private val db = units.db

    enum class Kind { UNIT, PREFIX, UNIT_LIST, FUNCTION, TABLE, BUILTIN_FUNCTION }

    class Entry internal constructor(
        /** The name, a prefix with its dash. */
        val name: String,
        val kind: Kind,
        /** One line for a list: the definition as written, or a short description. Empty for a base unit. */
        val definition: String,
        /** What the data file says about this definition. */
        val note: String? = null,
        /** What it says about the definitions around it, this one included. */
        val group: String? = null,
        /** The user's own definition behind it, or null if it is built in. */
        val custom: CustomUnit? = null,
    ) {
        internal val lower = name.lowercase()

        /** [name] as it is typed. */
        val typed get() = if (kind == Kind.PREFIX) name.dropLast(1) else name
    }

    /** A name found by [search]. [excerpt] is the part of the note with the text, if it isn't in the name. */
    class Match(val entry: Entry, val excerpt: String?)

    /** A piece of a definition: [text], and the name it stands for if that has an entry to go to. */
    data class Piece(val text: String, val target: String?)

    /** An entry in full. */
    class Details internal constructor(
        val entry: Entry,
        /** The definition, or a function's formula. Empty for a base unit, a table or a built-in function. */
        val definition: List<Piece>,
        /** The value in base units, or null if the definition already says it. */
        val value: String? = null,
        /** The formula to convert to a function. */
        val inverse: List<Piece> = emptyList(),
        /** What a function accepts. */
        val parameters: List<String> = emptyList(),
        /** The points of a table: the input, and the value in [pointUnit]. */
        val points: List<Pair<String, String>> = emptyList(),
        /** What the values of [points] are in, such as `degR` or `* 0.99717g/cm^3`, or empty for plain numbers. */
        val pointUnit: String = "",
        /** Why a custom unit has no value, if what it uses is gone. */
        val problem: String? = null,
        /** The built-in entry that a custom one replaces. */
        val replaced: Details? = null,
    ) {
        /** A function with its parameters, such as `tempF(x)`; for others the name. */
        var title: String = entry.name
            internal set
    }

    private val comments = HashMap<String, DatabaseComments?>()

    private fun entry(name: String, kind: Kind, definition: String, builtin: Boolean = false): Entry {
        db.customUnits[name]?.takeUnless { builtin }?.let { return Entry(name, kind, definition, it.note.ifEmpty { null }, custom = it) }
        val comment = db.origins[name]?.let { origin ->
            comments.getOrPut(origin.file) { db.openFile(origin.file)?.let(::DatabaseComments) }?.get(origin.line)
        }
        return Entry(name, kind, definition, comment?.note, comment?.group)
    }

    private fun unitEntry(name: String, def: String, builtin: Boolean = false) = entry(name, Kind.UNIT, if ('!' in def) "" else tight(def), builtin)

    private fun functionEntry(name: String, f: UnitFunction, builtin: Boolean = false) =
        if (f.table != null) entry(name, Kind.TABLE, f.tableUnit.orEmpty().trim().takeIf { it != "1" }.orEmpty(), builtin)
        else entry(name, Kind.FUNCTION, "(${parameters(f)}) = ${tight(f.forward.def.orEmpty())}", builtin)

    /** All entries, by name: the custom ones, then the others. Those that start with a letter come first. */
    val entries: List<Entry> = buildList {
        for ((name, def) in db.units) if (!name.startsWith("_")) add(unitEntry(name, def))
        for ((name, def) in db.prefixes) add(entry("$name-", Kind.PREFIX, tight(def)))
        for ((name, alias) in db.aliases) add(entry(name, Kind.UNIT_LIST, tight(alias.definition)))
        for ((name, f) in db.functions) add(functionEntry(name, f))
        for ((name, description) in BuiltinFunction.descriptions) add(Entry(name, Kind.BUILTIN_FUNCTION, description))
    }.sortedWith(compareBy<Entry> { it.custom == null }.thenBy { !it.name.first().isLetter() }.thenBy { it.lower }.thenBy { it.name })

    private val byName = entries.associateBy { it.name }

    /**
     * The entry for a [name] as used in an expression, or null. One that isn't in the database but
     * is a unit with a prefix, such as `km`, gets an entry of its own; a plural goes to its singular.
     */
    fun find(name: String): Entry? {
        byName[name]?.let { return it }
        if (name in db.units) return null // a variable
        val definition = db.lookupUnit(name) ?: return null
        byName[definition]?.takeIf { it.kind == Kind.UNIT && isPlural(name, definition) }?.let { return it }
        val (prefix, _) = db.prefixLookup(name) ?: return null
        val unit = name.substring(prefix.length)
        if (unit.isEmpty()) return byName["$prefix-"]
        return Entry(name, Kind.UNIT, "$prefix- $unit")
    }

    private fun isPlural(name: String, singular: String) =
        name.endsWith("s") && name.startsWith(singular.removeSuffix("y"))

    /**
     * The entries of [kinds] (all if empty) with [text] in their name, the best matches first, and
     * then those with it in their note. Only the custom ones if [custom].
     */
    fun search(text: String, kinds: Set<Kind> = emptySet(), custom: Boolean = false): List<Match> {
        val word = text.trim().lowercase()
        val from = entries.filter { (kinds.isEmpty() || it.kind in kinds) && (!custom || it.custom != null) }
        if (word.isEmpty()) return from.map { Match(it, null) }
        val (named, others) = from.partition { word in it.lower }
        val names = named.sortedWith(
            compareBy<Entry> { if (it.typed == text.trim()) 0 else if (it.typed.lowercase() == word) 1 else if (it.lower.startsWith(word)) 2 else 3 }
                .thenBy { it.custom == null }
                .thenBy { it.name.length }.thenBy { it.lower }.thenBy { it.name },
        )
        if (word.length < MIN_NOTE_SEARCH) return names.map { Match(it, null) }
        val notes = others.mapNotNull { e -> e.note?.let { excerpt(it, word) }?.let { Match(e, it) } }
        return names.map { Match(it, null) } + notes
    }

    /** Everything about [entry]. Evaluates it, so call this where the engine runs. */
    fun details(entry: Entry): Details {
        val replaced = if (entry.custom == null) null else db.replaced[entry.name]?.let { builtin(entry.name, it) }
        return when (entry.kind) {
            Kind.FUNCTION, Kind.TABLE -> functionDetails(entry, db.functions.getValue(entry.name), replaced)
            else -> {
                val problem = if (entry.custom == null) null else units.checkCustom(entry.custom, entry.custom).errors.values.firstOrNull()
                simpleDetails(entry, if (entry.kind == Kind.PREFIX) entry.definition else entry.name, problem, replaced)
            }
        }
    }

    /** The built-in entry with the name of a custom one. */
    private fun builtin(name: String, m: Database.Meaning): Details {
        m.function?.let { return functionDetails(functionEntry(name, it, builtin = true), it, null) }
        m.alias?.let { return simpleDetails(entry(name, Kind.UNIT_LIST, tight(it.definition), builtin = true), "") }
        m.prefix?.let { return simpleDetails(entry(name, Kind.PREFIX, tight(it), builtin = true), it) }
        val def = m.unit!!
        return simpleDetails(unitEntry(name, def, builtin = true), def)
    }

    /** Details of an entry without parameters, worth [expression]. */
    private fun simpleDetails(entry: Entry, expression: String, problem: String? = null, replaced: Details? = null): Details {
        val hasValue = entry.definition.isNotEmpty() && (entry.kind == Kind.UNIT || entry.kind == Kind.PREFIX)
        val value = if (hasValue && problem == null) units.reducedForm(expression) else null
        return Details(
            entry, if (entry.kind == Kind.BUILTIN_FUNCTION) emptyList() else pieces(entry.definition),
            value?.takeIf { it != entry.definition && it != "1 ${entry.definition}" }, problem = problem, replaced = replaced,
        )
    }

    private fun functionDetails(entry: Entry, f: UnitFunction, replaced: Details?): Details {
        val name = entry.name
        val problem = entry.custom?.let { units.checkCustom(it, it).errors.values.firstOrNull() }
        if (f.table != null) {
            val unit = f.tableUnit.orEmpty().trim().takeIf { it != "1" }.orEmpty()
            val star = if (unit.firstOrNull()?.isDigit() == true) "* " else ""
            val points = f.table.map { (x, y) -> number(x) to number(y) }
            return Details(entry, emptyList(), points = points, pointUnit = star + unit, problem = problem, replaced = replaced)
        }
        // Inside the formulas these stand for the input and the result.
        val own = f.forward.params.mapTo(hashSetOf(name)) { it.name }
        return Details(
            entry, pieces(tight(f.forward.def.orEmpty()), own), inverse = pieces(tight(f.inverse.def.orEmpty()), own),
            parameters = units.parameterNotes(f), problem = problem, replaced = replaced,
        ).apply { title = "$name(${parameters(f)})" }
    }

    private fun number(value: Double) = units.fmt(value)

    private fun parameters(f: UnitFunction) = f.forward.params.joinToString(", ") { it.name }

    private fun pieces(definition: String, own: Set<String> = emptySet()): List<Piece> = buildList {
        var at = 0
        for (m in NAME.findAll(definition)) {
            val name = m.value
            if (name in own) continue
            // "k- m" describes a unit with a prefix; elsewhere the dash is a minus.
            val prefix = "$name-".takeIf { definition.startsWith("$name- ") && m.range.first == 0 && it in byName }
            val target = prefix ?: find(name)?.name ?: "$name-".takeIf { it in byName } ?: continue
            val end = m.range.last + 1 + if (prefix != null) 1 else 0
            if (m.range.first > at) add(Piece(definition.substring(at, m.range.first), null))
            add(Piece(definition.substring(m.range.first, end), target))
            at = end
        }
        if (at < definition.length) add(Piece(definition.substring(at), null))
    }

    private companion object {
        /** Shorter texts are in most notes. */
        const val MIN_NOTE_SEARCH = 3
        const val EXCERPT_BEFORE = 30
        const val EXCERPT_LENGTH = 120

        /** A name in a definition, not the exponent of a number such as `1e3`. */
        val NAME = Regex("""(?<![\w.])[^\s*/+\-^|()\[\],;=~:!0-9.][^\s*/+\-^|()\[\],;=~:!]*""")

        fun tight(s: String) = s.trim().replace(Regex("""\s{2,}"""), " ")

        /** The part of [note] around [word], or null if it isn't there. */
        fun excerpt(note: String, word: String): String? {
            val line = note.replace(Regex("""\s+"""), " ")
            val at = line.lowercase().indexOf(word).takeIf { it >= 0 } ?: return null
            val start = if (at <= EXCERPT_BEFORE) 0 else line.indexOf(' ', at - EXCERPT_BEFORE).let { if (it in 0..<at) it + 1 else at }
            return (if (start > 0) "…" else "") + line.substring(start, minOf(line.length, start + EXCERPT_LENGTH))
        }
    }
}
