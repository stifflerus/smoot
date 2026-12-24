package us.stiffler.smoot.core

/**
 * The comments in a data file, matched to the definitions they describe.
 *
 * The files are written for people to read from top to bottom, so nothing says which definition a
 * comment belongs to. It follows from the layout:
 *
 * - A definition's [Comment.note] is the comment at the end of its line, with the indented comment
 *   lines below it. One written across several definitions (see [RUN_ON]) is the note of each.
 * - A comment on lines of its own directly between two definitions is about the next one, and is
 *   its note too.
 * - [Comment.group] is the last comment before the definition that stands apart, after or before
 *   an empty line. It is about all definitions up to the next such comment. If that is only one, it
 *   is part of the note instead.
 */
internal class DatabaseComments(text: String) {
    class Comment(val note: String?, val group: String?)

    private val byLine = HashMap<Int, Comment>()

    /** The comments of the definition that starts on [line], counted from 1. */
    operator fun get(line: Int): Comment? = byLine[line]

    private class Definition(val line: Int, val name: String, val group: String?, var own: List<String>) {
        /** The comment at the end of the definition's line and the lines that go on with it. */
        val beside = ArrayList<String>()
    }

    init {
        val definitions = read(text.split('\n').map { it.removeSuffix("\r") })
        val groupSizes = definitions.groupingBy { it.group }.eachCount()
        var i = 0
        while (i < definitions.size) {
            var end = i + 1
            while (end < definitions.size && definitions[end - 1].name in RUN_ON) end++
            val run = definitions.subList(i, end)
            val shared = paragraphs(run.flatMap { it.beside })
            for (d in run) {
                val beside = shared.takeIf { d.name !in RUN_ON_ONLY }.orEmpty()
                val alone = d.group != null && groupSizes[d.group] == 1
                val own = paragraphs(d.own)
                val note = listOf(d.group.takeIf { alone }.orEmpty(), own, beside.takeUnless(::isOnlyNumber).orEmpty())
                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                // A heading for the first of a few definitions, where the others have their own.
                val overridden = own.isNotEmpty() && d.group.orEmpty().length <= MAX_HEADING
                byLine[d.line] = Comment(note.ifEmpty { null }, d.group.takeUnless { alone || overridden })
            }
            i = end
        }
    }

    private fun read(lines: List<String>): List<Definition> {
        val definitions = ArrayList<Definition>()
        var group: String? = null
        var heading = "" // a short comment with no definitions of its own, which the next one goes on from
        var current: Definition? = null // the one that an indented comment line goes on from
        var own = emptyList<String>()
        var afterDefinition = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.isBlank() -> { current = null; own = emptyList(); afterDefinition = false; i++ }
                line.trimStart().startsWith("#") -> {
                    if (current != null && !line.startsWith("#")) {
                        current.beside += line.trimStart().drop(1)
                        i++
                        continue
                    }
                    val start = i
                    while (i < lines.size && lines[i].trimStart().startsWith("#")) i++
                    val block = lines.subList(start, i).map { it.trim().dropWhile { c -> c == '#' }.trimEnd('#', ' ') }
                    if (block.all { it.isBlank() || DISABLED.matches(it) }) {
                        // Says nothing, so an earlier comment still holds.
                    } else if (afterDefinition && i < lines.size && lines[i].isNotBlank()) {
                        own = block.takeUnless(::isRemark).orEmpty()
                    } else {
                        val body = paragraphs(block)
                        val whole = if (heading.isEmpty()) body else "$heading\n\n$body"
                        group = whole.takeUnless { body in MEANINGLESS }
                        heading = if (body.length <= MAX_HEADING) whole else ""
                        own = emptyList()
                    }
                    current = null
                    afterDefinition = false
                }
                line.startsWith("!") && !line.startsWith("!unitlist") -> { current = null; own = emptyList(); afterDefinition = false; i++ }
                else -> {
                    val start = i
                    var full = lines[i++]
                    while (full.endsWith("\\") && i < lines.size) full = full.dropLast(1) + " " + lines[i++]
                    val words = full.substringBefore('#').split(' ', '\t').filter { it.isNotEmpty() }
                    val name = if (words[0] == "!unitlist") words.getOrElse(1) { "" } else words[0].removePrefix("+")
                    val bare = name.substringBefore('(').substringBefore('[')
                    if (bare in GROUP_ENDS) group = null
                    val definition = Definition(start + 1, bare, group, own)
                    val comment = full.substringAfter('#', "")
                    if (comment.isNotBlank()) definition.beside += comment
                    definitions += definition
                    current = definition
                    heading = ""
                    own = emptyList()
                    afterDefinition = true
                }
            }
        }
        return definitions
    }

    companion object {
        /** The longest comment without definitions that is taken as a heading of the next comment. */
        private const val MAX_HEADING = 80

        /** Comments on their own that say nothing about the definitions after them. */
        private val MEANINGLESS = setOf("or", "Localization", "For consistency", "Abbreviations")

        /** A definition that was turned into a comment, such as `₺      turkeylira  # fails under MacOS`. */
        private val DISABLED = Regex("""\s*(\S+\s{3,}|\S\s{2,}|U\+)\S.*""")

        /** True for a comment between two definitions that isn't about the next one. */
        private fun isRemark(block: List<String>) = block.any { "is covered below" in it || DISABLED.matches(it) }

        /** The mole fraction beside an isotope, or the market value beside a cryptocurrency, which say nothing by themselves. */
        private fun isOnlyNumber(note: String) = Regex("""\$?[\d.]+( [mb]illion)?""").matches(note)

        /** Numbers of sources at the end, such as `[18]`, whose list isn't shown. */
        private val SOURCES = Regex("""\s*\[\d+(,\s?E?\d+)*]\.?$""")

        /**
         * The text of comment [lines], without their `#`. Lines are joined into paragraphs, since
         * their breaks only suit the file, except those indented further, such as formulas.
         */
        private fun paragraphs(lines: List<String>): String {
            // The first line can follow a definition, with other spacing than the rest.
            val margin = lines.drop(1).filter { it.isNotBlank() }.minOfOrNull(::indent) ?: 0
            val out = StringBuilder()
            var apart = true // whether the next line starts on a line of its own
            for ((i, line) in lines.withIndex()) {
                if (line.isBlank()) {
                    if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append(if (out.endsWith("\n")) "\n" else "\n\n")
                    apart = true
                    continue
                }
                val indented = i > 0 && indent(line) >= margin + 2 || COLUMNS.containsMatchIn(line)
                // An indented quotation runs on too: its lines are full, unlike a formula's.
                val before = lines.getOrNull(i - 1)
                val quoted = indented && before != null && indent(before) == indent(line) &&
                    before.trim().length >= FULL_LINE && !line.trim().startsWith("* ") && listOf(before, line).none(COLUMNS::containsMatchIn)
                if (out.isNotEmpty() && !out.endsWith("\n")) out.append(if ((indented || apart) && !quoted) "\n" else " ")
                out.append(line.trim().replace(Regex("""\s{2,}"""), if (indented) "  " else " "))
                apart = indented
            }
            return out.toString().trim().replace(SOURCES, "")
        }

        /** Wide gaps inside a line, as between a formula and when it applies. */
        private val COLUMNS = Regex("""\S {3,}\S""")

        /** The length from which a line was probably broken only for its width. */
        private const val FULL_LINE = 55

        private fun indent(line: String) = line.length - line.trimStart().length

        /**
         * Definitions whose comment goes on beside the next one, as "The palm is a unit defined as
         * either the width" (palmwidth) "or the length of the hand" (palmlength) does. Nothing in the
         * layout tells these from separate comments, so they are listed, found by reading them all.
         */
        private val RUN_ON = """
            s m meter kg K ampere mol cd sr kibi- mebi- gibi- tebi- zebi- henry liter oldliter L siegbahn
            xunit_cu jansky katal dunam degreesrankine degrankine pi atomicmassunit u amu dalton
            molarvolume loschmidt stefanboltzmann K_J90 R_K90 normaltemp Hg10C Hg20C Hg23C hartree Rinfinity
            deuteronmass alphaparticlemass tritonmass helionmass bohrmagneton nuclearmagneton eV lightyear
            parsec amagat cminv Gal statcoulomb esu stattesla abampere abamp gauss intampere faraday
            faraday_phys faraday_chem copperconductivity copperdensity ouncecopper candle lumen lumberg
            lux lx nox nit siderealday siderealhour siderealminute nodicalmonth draconicmonth synodicmonth
            lunation lune islamicyear GMsun lunarparallax US US- int gurleychain wingchain pennyweight
            usgallon quart petroleumbarrel usbushel clarkdegree brnauticalmile brknot brwinehogshead UKpole
            fingerbreadth palmwidth etto cakeflour_sifted cakeflour_spooned cakeflour_scooped flour_sifted
            flour_spooned flour_scooped breadflour_sifted breadflour_spooned slinch retmaunit U flightlevel
            calorie_th thermcalorie calorie_IT tonoil naturalgas_HHV naturalgas_LHV metrichorsepower
            A0paper A1paper B0paper C0paper poundbiblepaper poundbondpaper lbbond poundwritingpaper oldpoint
            printerspoint texscaledpoint computerpica didotpoint hartley byte meg jiffy tex silkmomme
            shilling oldpence hoppusfoot hoppusboardfoot sccm hardtranslucentarkansas extrafineindia
            finecrystolon curie sievert Sv sieve frenchfoot pied frenchfeet frenchinch frenchthumb
            frenchline irishpole irishperch irishchain irishlink newhaytruss newhayload romanfoot pes
            romaninch romandigit romanpalm sextarius libra librae romanpound uncia unciae doubleremen
            greekfoot greekfeet olympiccubit greekkotyle xestes metretes silverdirhem
        """.split(' ', '\n').filterTo(HashSet()) { it.isNotEmpty() }

        /**
         * Definitions that the comment before them isn't about any more, though no other follows. Like
         * [RUN_ON], found by reading.
         */
        private val GROUP_ENDS = setOf(
            "LENGTH", "bit", "degreesrankine", "mercurysundist_min", "fermicoupling", "landarea", "moongravity",
            "chain", "marineleague", "duty", "kWh", "ken",
        )

        /** Definitions beside the end of another's comment, which isn't about them. */
        private val RUN_ON_ONLY = setOf("electrichorsepower")

        /** The names listed here, to check that they are still in the data files. */
        internal val runOnNames: Set<String> get() = RUN_ON + GROUP_ENDS
    }
}
