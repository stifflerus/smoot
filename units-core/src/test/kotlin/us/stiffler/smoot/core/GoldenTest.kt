package us.stiffler.smoot.core

import kotlin.test.Test
import kotlin.test.fail

/**
 * Replays output recorded from the GNU units 2.27 binary (tools/make_golden.py) and checks
 * that this port prints the same text for every query.
 */
class GoldenTest {
    private data class Case(val verbose: Int, val digits: Int, val flags: String, val system: String, val have: String, val want: String, val expected: String)

    private fun loadCases(): List<Case> {
        val text = javaClass.getResourceAsStream("/golden.txt")!!.readBytes().toString(Charsets.UTF_8)
        val cases = ArrayList<Case>()
        var header: List<String>? = null
        val body = StringBuilder()
        fun flush() {
            val h = header ?: return
            // "<verbose>[:<digits>[:<flags>[:<system>]]]": digits as units -d (default 8); flags "1"
            // for -1, "t" for -t (terse = compact, strict and one-line), "r" for -r, "e" for
            // -e, "f" for -o %.<digits>f,
            // "G" for UNITS_ENGLISH=GB,
            // "S" for -S (show factor),
            // "s" for -s (strict), "c1" for --compact -1 (terse, but with reciprocal conversions); system as units -u.
            val tag = h[0].split(':')
            cases += Case(tag[0].toInt(), tag.getOrNull(1)?.toInt() ?: 8, tag.getOrNull(2) ?: "", tag.getOrNull(3) ?: "", h[1], h.getOrElse(2) { "" }, body.toString().trimEnd('\n'))
        }
        for (line in text.split('\n')) {
            if (line.startsWith("@@ ")) {
                flush()
                header = line.substring(3).split('\t')
                body.setLength(0)
            } else {
                body.append(line).append('\n')
            }
        }
        flush()
        return cases
    }

    @Test
    fun matchesGnuUnits() {
        val engines = HashMap<String, Units>()
        fun engine(system: String, english: String?) = engines.getOrPut("$system $english") {
            val env = buildMap {
                if (system.isNotEmpty()) put("UNITS_SYSTEM", system)
                if (english != null) put("UNITS_ENGLISH", english)
            }
            Units(Database.loadBundled(locale = "C", env = env))
        }
        val failures = ArrayList<String>()
        val cases = loadCases()
        for (c in cases) {
            val units = engine(c.system, if ('G' in c.flags) "GB" else null)
            units.verbose = c.verbose
            units.precision = c.digits
            units.oneLine = '1' in c.flags || 't' in c.flags
            units.strict = 't' in c.flags || 's' in c.flags
            units.round = 'r' in c.flags
            units.format = when {
                'e' in c.flags -> NumberFormat.SCIENTIFIC
                'f' in c.flags -> NumberFormat.FIXED
                else -> NumberFormat.GENERAL
            }
            units.showFactor = 'S' in c.flags
            units.context.lastUnit = null
            val actual = try {
                units.convert(c.have, c.want).text
            } catch (e: Throwable) {
                "EXCEPTION $e"
            }
            if (actual != c.expected) {
                failures += "[verbose ${c.verbose} -d${c.digits} ${c.flags} -u ${c.system}] have='${c.have}' want='${c.want}'\n--- expected\n${c.expected}\n--- actual\n$actual"
            }
        }
        if (failures.isNotEmpty()) {
            fail("${failures.size} of ${cases.size} golden cases differ:\n\n" + failures.take(60).joinToString("\n\n"))
        }
    }
}
