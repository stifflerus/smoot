package us.stiffler.smoot

import us.stiffler.smoot.core.Answer

/**
 * An [Answer] arranged for display. Every result has the same parts, from top to bottom: its
 * [kind], a prominent [headline] (e.g. "91.44 cm"), which is also what Copy copies, the [inverse]
 * (e.g. "(1 / 0.010936133) cm") if there is one, and [notes], such as how a list was rounded or
 * how a unit is defined.
 *
 * In the Full style the engine runs at verbosity 2 (`units -v`), whose lines read
 * "3 ft = 91.44 cm"; the part after the "have =" prefix becomes the headline. In the Number
 * only style it runs like `units -t`, whose lines are already just the number.
 */
data class ResultView(
    val kind: Answer.Kind,
    val headline: String,
    val inverse: String?,
    /** For a conformability error: the reduced forms of both sides. */
    val notes: List<String>,
    val fullText: String,
    val errorField: Answer.Field?,
    val errorPosition: Int,
) {
    val isError get() = kind == Answer.Kind.ERROR || kind == Answer.Kind.CONFORMABILITY_ERROR

    companion object {
        private const val DEFINITION = "Definition: "
        private val ROUNDED = Regex(""" \((rounded (?:up|down) to nearest .*)\)$""")
        private val PRECISION_LIMIT = Regex(""" \((at 15-digit precision limit)\)""")

        fun from(have: String, a: Answer): ResultView {
            val lines = a.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            fun afterEquals(line: String): String {
                for (prefix in listOf("$have = ", "1 / $have = ", "1 / ($have) = ")) {
                    if (line.startsWith(prefix)) return line.substring(prefix.length)
                }
                val i = line.indexOf(" = ")
                return if (i >= 0) line.substring(i + 3) else line
            }
            return when (a.kind) {
                Answer.Kind.CONVERSION, Answer.Kind.RECIPROCAL -> {
                    val body = if (a.kind == Answer.Kind.RECIPROCAL) lines.drop(1) else lines
                    ResultView(
                        a.kind,
                        headline = afterEquals(body.getOrElse(0) { "" }),
                        inverse = body.getOrNull(1)?.let(::afterEquals),
                        notes = emptyList(),
                        fullText = a.text, errorField = null, errorPosition = -1,
                    )
                }
                Answer.Kind.UNIT_LIST -> {
                    // "5 ft + 7 in (rounded up to nearest in)": notes go under the result, so that
                    // copying the result gives an expression. The precision limit can be noted
                    // after several of the units, and is shown once.
                    val line = afterEquals(lines.getOrElse(0) { "" })
                    val notes = listOfNotNull(ROUNDED.find(line), PRECISION_LIMIT.find(line))
                        .map { it.groupValues[1].replaceFirstChar(Char::uppercaseChar) }
                    ResultView(
                        a.kind, line.replace(ROUNDED, "").replace(PRECISION_LIMIT, ""), null,
                        notes + lines.drop(1), a.text, null, -1,
                    )
                }
                Answer.Kind.FUNCTION -> ResultView(
                    a.kind, afterEquals(lines.getOrElse(0) { "" }), null, lines.drop(1), a.text, null, -1,
                )
                Answer.Kind.DEFINITION -> {
                    val first = lines.getOrElse(0) { "" }.removePrefix(DEFINITION)
                    val parts = first.split(" = ")
                    if (lines.size == 1 && parts.size > 1) {
                        // "newton = kg m / s^2 = 1 kg m / s^2": show the reduced form big.
                        ResultView(a.kind, parts.last(), null, listOf(parts.dropLast(1).joinToString(" = ")), a.text, null, -1)
                    } else {
                        ResultView(a.kind, first, null, lines.drop(1), a.text, null, -1)
                    }
                }
                Answer.Kind.VARIABLE -> ResultView(a.kind, lines.firstOrNull() ?: "", null, emptyList(), a.text, null, -1)
                Answer.Kind.CONFORMABILITY_ERROR -> ResultView(
                    a.kind, lines.firstOrNull() ?: "conformability error", null, lines.drop(1).map { afterEquals(it) },
                    a.text, Answer.Field.WANT, -1,
                )
                // A function or a mixed unit list in "You want" also names two sides that don't fit.
                Answer.Kind.ERROR if lines.size == 3 && lines[0].startsWith("conformability error") -> ResultView(
                    Answer.Kind.CONFORMABILITY_ERROR, lines[0], null, lines.drop(1).map { afterEquals(it) },
                    a.text, a.errorField, a.errorPosition,
                )
                Answer.Kind.ERROR -> ResultView(
                    a.kind, lines.joinToString("\n"), null, emptyList(), a.text, a.errorField, a.errorPosition,
                )
            }
        }
    }
}
