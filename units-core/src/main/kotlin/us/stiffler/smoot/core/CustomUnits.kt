package us.stiffler.smoot.core

import us.stiffler.smoot.core.UnitCatalog.Kind
import kotlin.math.abs

/**
 * A definition of the user's own, as entered: what GNU units reads from a personal units file.
 * It goes before a built-in one of the same name, which is back when this one is removed. A unit,
 * unit list, function and table share their names; prefixes have theirs apart.
 */
data class CustomUnit(
    val kind: Kind,
    /** The name, a prefix without its dash. */
    val name: String,
    /** A unit's or prefix's definition, or a function's formula, for the input [parameter]. */
    val definition: String = "",
    val note: String = "",
    /** The units of a unit list. */
    val list: List<String> = emptyList(),
    val parameter: String = "x",
    /** The units of a function's input and of its or a table's result; blank for plain numbers. */
    val inputUnit: String = "",
    val resultUnit: String = "",
    /** The formula from a function's result, which has the function's name, back to its input. */
    val inverse: String = "",
    /** The points of a table, input and result, as entered. */
    val points: List<Pair<String, String>> = emptyList(),
) {
    /** The name in lists, where a prefix has a dash. */
    val key get() = if (kind == Kind.PREFIX) "$name-" else name
}

/** What there is to say about a [CustomUnit] while it is being entered. */
class CustomCheck(
    /** What is wrong, by field. Fields still empty are left out, but [complete] is false. */
    val errors: Map<Field, String>,
    /** True if it can be saved. */
    val complete: Boolean,
    /** What the name means without it, such as "2.5 ft", or null for a new name. Empty for a base unit. */
    val replaces: String?,
    /** An example of what it does, and the same in the other direction if there is one. */
    val example: String? = null,
    val reverse: String? = null,
    /** Something that is probably a mistake, but can be saved. */
    val warning: String? = null,
) {
    enum class Field { NAME, DEFINITION, LIST, PARAMETER, INPUT_UNIT, RESULT_UNIT, INVERSE, POINTS }
}

/** Checks a [CustomUnit] against the database of [units], leaving that as it was. */
internal class CustomChecker(private val units: Units, unit: CustomUnit, private val editing: CustomUnit?) {
    private val db = units.db
    private val errors = LinkedHashMap<CustomCheck.Field, String>()
    private val c = unit.cleaned()

    fun check(): CustomCheck {
        val replaces = db.meaningWithoutCustom(c)
        checkName()
        val named = c.name.isNotEmpty() && CustomCheck.Field.NAME !in errors
        // A definition can be checked before it has a name.
        val c = if (named) c else c.copy(name = PLACEHOLDER)
        var result = Example()
        var finished = true
        val filled = when (c.kind) {
            Kind.UNIT, Kind.PREFIX -> c.definition.isNotEmpty()
            Kind.UNIT_LIST -> c.list.isNotEmpty()
            Kind.FUNCTION -> c.definition.isNotEmpty() && c.parameter.isNotEmpty()
            else -> c.points.isNotEmpty()
        }
        if (filled) {
            result = try {
                when (c.kind) {
                    Kind.UNIT -> checkUnit(c)
                    Kind.PREFIX -> checkPrefix(c)
                    Kind.UNIT_LIST -> checkList(c)
                    Kind.FUNCTION -> checkFunction(c)
                    else -> checkTable(c)
                }
            } catch (e: Problem) {
                errors[e.field] = e.message!!
                Example()
            } catch (e: Unfinished) {
                finished = false
                Example()
            }
        }
        val complete = named && filled && errors.isEmpty() && finished
        return CustomCheck(
            errors, complete, replaces.takeIf { named },
            result.example.takeIf { complete }, result.reverse.takeIf { complete }, result.warning.takeIf { complete },
        )
    }

    private class Example(val example: String? = null, val reverse: String? = null, val warning: String? = null)

    private class Problem(val field: CustomCheck.Field, message: String) : Exception(message)

    /** Something is still missing, but nothing is wrong. */
    private class Unfinished : Exception()

    private fun fail(field: CustomCheck.Field, message: String): Nothing = throw Problem(field, message)

    private fun checkName() {
        if (c.name.isEmpty()) return
        val taken = db.customUnits[c.key]
        nameError(c.name, c.kind)?.let { errors[CustomCheck.Field.NAME] = it }
            ?: run { if (taken != null && taken.key != editing?.key) errors[CustomCheck.Field.NAME] = "You already have a custom ${c.key}" }
    }

    /** [block] with [c] in the database, in place of the one being edited. */
    private fun <T> defined(c: CustomUnit, field: CustomCheck.Field, block: () -> T): T =
        db.withCustom(c, editing, onError = { fail(field, it) }, block)

    private fun evaluate(expression: String, field: CustomCheck.Field): Quantity {
        if (VARIABLE.containsMatchIn(expression)) fail(field, "Variables can’t be used in a custom unit")
        if (';' in expression) fail(field, "Only one unit or expression is allowed here")
        return try {
            db.evaluate(expression, EvalContext(units.context.flags))
        } catch (e: UnitsException) {
            fail(field, e.describe())
        }
    }

    private fun checkUnit(c: CustomUnit): Example {
        val field = CustomCheck.Field.DEFINITION
        if ('!' in c.definition) {
            if (c.definition != "!" && c.definition != Database.NODIM) fail(field, "Use ! alone, to make a new base unit")
            return Example("${c.name} is a base unit")
        }
        return defined(c, field) {
            val q = evaluate(c.definition, field)
            evaluate(c.name, field)
            val value = units.unitString(q)
            val unit = value.substringAfter(' ', "").trimStart()
            // "0.78 m" also makes "1 m = 1.2820513 pace"; a plain number has no other side.
            val back = if (unit.isEmpty() || unit.startsWith("/") || q.factor == 0.0 || q.factor == 1.0) null
            else "1 $unit = ${units.fmt(1 / q.factor)} ${c.name}"
            Example("1 ${c.name} = $value", back)
        }
    }

    private fun checkPrefix(c: CustomUnit): Example {
        val field = CustomCheck.Field.DEFINITION
        return defined(c, field) {
            val q = evaluate(c.definition, field)
            if (!db.conformable(q, Quantity.number(1.0), ignoreDimless = true) || '!' in c.definition) fail(field, "A prefix has to be a plain number, without a unit")
            val gram = "${c.name}gram"
            Example(units.reducedForm(gram)?.let { "1 $gram = $it" })
        }
    }

    private fun checkList(c: CustomUnit): Example {
        val field = CustomCheck.Field.LIST
        val values = c.list.map { evaluate(it, field) }
        val other = values.indexOfFirst { !db.conformable(values.first(), it, ignoreDimless = true) }
        if (other > 0) fail(field, "${c.list[other]} and ${c.list.first()} measure different things")
        if (c.list.size < 2) throw Unfinished()
        return defined(c, field) {
            Example(example = units.withStyle { convert("$LIST_SAMPLE ${c.list.first()}", c.name, commit = false) }
                .takeUnless { it.isError }?.text?.trim()?.lines()?.first())
        }
    }

    private fun checkFunction(c: CustomUnit): Example {
        nameError(c.parameter, Kind.UNIT)?.let { fail(CustomCheck.Field.PARAMETER, it) }
        if (c.parameter == c.name) fail(CustomCheck.Field.PARAMETER, "Must be different from the function’s name")
        val input = unitOf(c.inputUnit, CustomCheck.Field.INPUT_UNIT)
        val result = unitOf(c.resultUnit, CustomCheck.Field.RESULT_UNIT)
        val field = CustomCheck.Field.DEFINITION
        for ((text, at) in listOf(c.definition to field, c.inverse to CustomCheck.Field.INVERSE)) {
            if (VARIABLE.containsMatchIn(text)) fail(at, "Variables can’t be used in a custom unit")
            if (';' in text) fail(at, "Only one expression is allowed here")
        }
        return defined(c, field) {
            // The formula may not accept every number, as log(x) or 1/(x-1) don't.
            var problem: UnitsException? = null
            for (x in SAMPLES) {
                val call = "${c.name}(${withUnit(units.fmt(x), c.inputUnit)})"
                val value = try {
                    db.evaluate(call, EvalContext(units.context.flags))
                } catch (e: UnitsException) {
                    if (problem == null) problem = e
                    continue
                }
                if (!value.factor.isFinite()) continue
                if (!db.conformable(value, result, ignoreDimless = true)) {
                    val gives = units.unitString(value).substringAfter(' ', "").ifEmpty { "a plain number" }
                    fail(CustomCheck.Field.RESULT_UNIT, "The formula gives $gives")
                }
                val y = value.factor / result.factor
                val shown = withUnit(units.fmt(y), c.resultUnit)
                return@defined if (c.inverse.isEmpty()) Example("$call = $shown") else inverse(c, input, x, y, "$call = $shown", shown)
            }
            fail(field, problem?.describe() ?: "Gives no number for any input tried")
        }
    }

    /** The other direction of an example where [x] gives [y]. */
    private fun inverse(c: CustomUnit, input: Quantity, x: Double, y: Double, example: String, shown: String): Example {
        val field = CustomCheck.Field.INVERSE
        val back = try {
            db.evaluate("~${c.name}(($y) ${unitFactor(c.resultUnit)})", EvalContext(units.context.flags))
        } catch (e: UnitsException) {
            fail(field, e.describe())
        }
        if (!db.conformable(back, input, ignoreDimless = true)) {
            val gives = units.unitString(back).substringAfter(' ', "").ifEmpty { "a plain number" }
            fail(field, "Gives $gives instead of ${c.inputUnit.ifEmpty { "a plain number" }}")
        }
        val z = back.factor / input.factor
        val reverse = "$shown = ${c.name}(${withUnit(units.fmt(z), c.inputUnit)})"
        val same = abs(z - x) <= 1e-6 * abs(x)
        return Example(example, reverse, if (same) null else "The inverse doesn’t lead back to the same input")
    }

    private fun checkTable(c: CustomUnit): Example {
        val field = CustomCheck.Field.POINTS
        val result = c.resultUnit
        unitOf(result, CustomCheck.Field.RESULT_UNIT)
        val points = c.points.mapIndexed { i, (x, y) ->
            val row = "Row ${i + 1}: "
            fun number(s: String, what: String): Double {
                if (s.isEmpty() && i == c.points.lastIndex) throw Unfinished()
                if (s.isEmpty()) fail(field, "${row}the $what is missing")
                return CNumbers.strtod(s)?.takeIf { it.end == s.length }?.value ?: fail(field, "$row$s is not a number")
            }
            number(x, "input") to number(y, "result")
        }
        for (i in 1 until points.size) {
            if (points[i].first <= points[i - 1].first) fail(field, "Row ${i + 1}: inputs have to increase from row to row")
        }
        if (points.size < 2) throw Unfinished()
        return defined(c, field) {
            val (a, b) = points.takeLast(2)
            val x = (a.first + b.first) / 2
            val y = (a.second + b.second) / 2
            val call = "${c.name}(${units.fmt(x)})"
            val shown = withUnit(units.fmt(y), result)
            val back = try {
                db.evaluate("~${c.name}(($y) ${unitFactor(result)})", EvalContext(units.context.flags)).factor
            } catch (e: UnitsException) {
                null
            }
            // The same result can come from two places in a table that goes up and down.
            Example("$call = $shown", "$shown = $call".takeIf { back != null && abs(back - x) <= 1e-6 * abs(x) })
        }
    }

    private fun unitOf(unit: String, field: CustomCheck.Field): Quantity {
        // These end the unit in the way a data file is written.
        if (unit.any { it in "],[" }) fail(field, "Not a unit")
        return evaluate(unitFactor(unit), field).also { if (it.factor == 0.0) fail(field, "Can’t be zero") }
    }

    companion object {
        private const val PLACEHOLDER = "customunitwithoutname"
        private const val LIST_SAMPLE = "1.2345"
        private val SAMPLES = listOf(1.0, 2.0, 0.5, 10.0, 100.0, 1000.0, 0.0, -1.0)

        /** `_x`, or `_` itself: those belong to one unit system, and change. */
        private val VARIABLE = Regex("""(?<![^\s\d.,;~*/+\-^|()\[])_""")

        private fun unitFactor(unit: String) = if (unit.isEmpty()) "1" else "($unit)"

        /** "290 W", "290", or "1.02 * 0.99717g/cm^3". */
        private fun withUnit(number: String, unit: String) =
            if (unit.isEmpty() || unit == "1") number else if (unit.first().isDigit()) "$number * $unit" else "$number $unit"

        /** Why [name] can't be the name of a unit, or of a function's input, or null if it can. */
        fun nameError(name: String, kind: Kind): String? {
            val bad = name.firstOrNull { it in ",~;+-*/|^()[]!#=<>:?\"" || it.isWhitespace() }
            return when {
                bad != null && bad.isWhitespace() -> "A name can’t have spaces"
                bad != null -> "A name can’t contain $bad"
                name.first().isDigit() || name.first() == '.' -> "A name can’t start with a digit"
                name.startsWith("_") -> "Names that start with _ are for variables"
                name.endsWith("_") -> "A name can’t end with _"
                name in Database.BUILTINS || name in BuiltinFunction.descriptions || LOG.matches(name) -> "$name is part of the expression syntax"
                kind != Kind.PREFIX && name.last() in ".23456789" && !Database.hasSubscript(name) ->
                    "A name can’t end with ${name.last()}, which would be read as a power"
                else -> null
            }
        }

        private val LOG = Regex("""log\d+""")
    }
}

/** With the symbols and spaces that expressions allow in plain form, and nothing around the texts. */
fun CustomUnit.cleaned(): CustomUnit {
    fun clean(s: String) = Database.replaceOperators(Database.replaceControlChars(s)).trim(' ')
    return copy(
        name = clean(name), definition = clean(definition), note = note.trim(), list = list.map(::clean).filter { it.isNotEmpty() },
        parameter = clean(parameter), inputUnit = clean(inputUnit), resultUnit = clean(resultUnit), inverse = clean(inverse),
        points = points.map { (x, y) -> clean(x) to clean(y) }.filter { (x, y) -> x.isNotEmpty() || y.isNotEmpty() },
    )
}
