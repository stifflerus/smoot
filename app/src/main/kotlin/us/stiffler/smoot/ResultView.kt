package us.stiffler.smoot

import us.stiffler.smoot.core.Answer

/**
 * An [Answer] arranged for display: a prominent [headline] (e.g. "91.44 cm"), optional
 * [details] lines, and the original GNU units text for copying.
 *
 * In the Full style the engine runs at verbosity 2 (`units -v`), whose lines read
 * "3 ft = 91.44 cm"; the part after the "have =" prefix becomes the headline. In the Number
 * only style it runs like `units -t`, whose lines are already just the number.
 */
data class ResultView(
    val kind: Answer.Kind,
    val headline: String,
    val details: List<String>,
    val label: String?,
    val fullText: String,
    val errorField: Answer.Field?,
    val errorPosition: Int,
) {
    val isError get() = kind == Answer.Kind.ERROR || kind == Answer.Kind.CONFORMABILITY_ERROR

    companion object {
        private const val DEFINITION = "Definition: "
        private val ROUNDED = Regex(""" \((rounded (?:up|down) to nearest .*)\)$""")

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
                        details = body.drop(1).map { afterEquals(it) },
                        label = if (a.kind == Answer.Kind.RECIPROCAL) "reciprocal conversion" else null,
                        fullText = a.text, errorField = null, errorPosition = -1,
                    )
                }
                Answer.Kind.UNIT_LIST -> {
                    // "5 ft + 7 in (rounded up to nearest in)": the note goes under the result, so
                    // that copying the result gives an expression.
                    val line = afterEquals(lines.getOrElse(0) { "" })
                    val note = ROUNDED.find(line)
                    ResultView(
                        a.kind, if (note != null) line.substring(0, note.range.first) else line,
                        listOfNotNull(note?.groupValues?.get(1)) + lines.drop(1), null, a.text, null, -1,
                    )
                }
                Answer.Kind.FUNCTION -> ResultView(
                    a.kind, afterEquals(lines.getOrElse(0) { "" }), lines.drop(1), null, a.text, null, -1,
                )
                Answer.Kind.DEFINITION -> {
                    val first = lines.getOrElse(0) { "" }.removePrefix(DEFINITION)
                    val parts = first.split(" = ")
                    if (lines.size == 1 && parts.size > 1) {
                        // "newton = kg m / s^2 = 1 kg m / s^2": show the reduced form big.
                        ResultView(a.kind, parts.last(), listOf(parts.dropLast(1).joinToString(" = ")), "definition", a.text, null, -1)
                    } else {
                        ResultView(a.kind, first, lines.drop(1), "definition", a.text, null, -1)
                    }
                }
                Answer.Kind.VARIABLE -> ResultView(a.kind, lines.firstOrNull() ?: "", emptyList(), "variable", a.text, null, -1)
                Answer.Kind.CONFORMABILITY_ERROR -> ResultView(
                    a.kind, lines.firstOrNull() ?: "conformability error", lines.drop(1).map { afterEquals(it) },
                    null, a.text, Answer.Field.WANT, -1,
                )
                Answer.Kind.ERROR -> ResultView(
                    a.kind, lines.joinToString("\n"), emptyList(), null, a.text, a.errorField, a.errorPosition,
                )
            }
        }
    }
}
