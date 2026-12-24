package us.stiffler.smoot.core

import us.stiffler.smoot.core.CustomCheck.Field
import us.stiffler.smoot.core.UnitCatalog.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomUnitsTest {
    private val db = Database.loadBundled()
    private val units = Units(db, verbose = 2)

    private fun unit(name: String, definition: String, note: String = "") = CustomUnit(Kind.UNIT, name, definition, note)
    private fun prefix(name: String, definition: String) = CustomUnit(Kind.PREFIX, name, definition)
    private fun list(name: String, vararg of: String) = CustomUnit(Kind.UNIT_LIST, name, list = of.asList())
    private val swimpace = CustomUnit(
        Kind.FUNCTION, "swimpace", "100 m / t", inputs = listOf("t" to "s"), resultUnit = "m/s", inverse = "100 m / swimpace",
    )
    private val trainer = CustomUnit(Kind.TABLE, "trainer", resultUnit = "W", points = listOf("0" to "0", "10" to "45", "20" to "160", "30" to "420"))

    private fun convert(have: String, want: String = "") = units.convert(have, want, commit = false).text.trim()
    private fun add(unit: CustomUnit) = assertNull(db.addCustom(unit))
    private fun error(unit: CustomUnit, editing: CustomUnit? = null): Pair<Field, String> {
        val check = units.checkCustom(unit, editing)
        assertFalse(check.complete, "$unit")
        return check.errors.entries.single().toPair()
    }

    @Test fun eachTypeWorksInConversions() {
        listOf(unit("mug", "350 ml"), prefix("hella", "1e27"), list("roadtrip", "mile", "yd", "ft"), swimpace, trainer).forEach(::add)
        assertTrue("0.7 liter" in convert("2 mugs", "liter"), convert("2 mugs", "liter"))
        assertTrue("1e+24 kg" in convert("hellagram"))
        assertTrue("6 mile + 376 yd" in convert("10 km", "roadtrip"), convert("10 km", "roadtrip"))
        assertTrue("4 km/hr" in convert("swimpace(90 s)", "km/hr"), convert("swimpace(90 s)", "km/hr"))
        assertTrue("swimpace(50 s)" in convert("2 m/s", "swimpace"), convert("2 m/s", "swimpace"))
        assertTrue("290 W" in convert("trainer(25)", "W"))
        assertTrue("trainer(25)" in convert("290 W", "trainer"))
    }

    @Test fun removingBringsTheBuiltInBack() {
        add(unit("pace", "78 cm"))
        add(prefix("kilo", "1024"))
        add(list("mile", "yd", "ft")) // another type than the built-in one
        assertEquals("Definition: 78 cm = 0.78 m", convert("pace"))
        assertEquals(null, db.unitDefinition("mile"))
        add(unit("pace", "80 cm"))
        listOf("pace", "kilo-", "mile").forEach(db::removeCustom)
        assertEquals("Definition: 2.5 ft = 0.762 m", convert("pace"))
        assertTrue("1000 m" in convert("kilometer"))
        assertEquals(null, db.alias("mile"))
        assertNotNull(db.unitDefinition("mile"))
        assertTrue(db.customUnits.isEmpty() && db.replaced.isEmpty())
    }

    @Test fun checksShowWhatADefinitionDoes() {
        fun check(unit: CustomUnit) = units.checkCustom(unit).also { assertTrue(it.complete, "${it.errors}") }
        val pace = check(unit("pace", "78 cm"))
        assertEquals("2.5 ft", pace.replaces)
        assertEquals("1 pace = 0.78 m", pace.example)
        assertEquals("1 m = 1.2820513 pace", pace.reverse)
        assertEquals("1 hellagram = 1e+24 kg", check(prefix("hella", "1e27")).example)
        assertEquals("1.2345 mile = 1 mile + 412 yd + 2.16 ft", check(list("roadtrip", "mile", "yd", "ft")).example)
        val swim = check(swimpace)
        assertEquals("swimpace(1 s) = 100 m/s", swim.example)
        assertEquals("100 m/s = swimpace(1 s)", swim.reverse)
        assertNull(swim.warning)
        assertNotNull(check(swimpace.copy(inverse = "50 m / swimpace")).warning)
        assertEquals("trainer(25) = 290 W", check(trainer).example)
        assertEquals("290 W = trainer(25)", check(trainer).reverse)
        assertNull(check(unit("dozenish", "13")).reverse)
        assertEquals("person is a base unit", check(unit("person", "!")).example)
        // The first input tried need not fit the formula.
        assertEquals("f(2) = 1", check(CustomUnit(Kind.FUNCTION, "f", "1/(x-1)")).example)
        // km is not in the database by name, but it means something.
        assertEquals("kilo m", check(unit("km", "3 m")).replaces)
        assertNull(check(unit("mug", "350 ml")).replaces)
        // Checking leaves nothing behind.
        assertTrue(db.customUnits.isEmpty() && db.loadErrors.isEmpty())
        assertEquals("Definition: 2.5 ft = 0.762 m", convert("pace"))
    }

    @Test fun functionsCanHaveSeveralInputs() {
        val bmi = CustomUnit(Kind.FUNCTION, "bmi", "mass / height^2", inputs = listOf("mass" to "kg", "height" to "m"), resultUnit = "kg/m^2")
        val check = units.checkCustom(bmi)
        assertTrue(check.complete, "${check.errors}")
        assertEquals("bmi(1 kg, 2 m) = 0.25 kg/m^2", check.example)
        assertNull(check.reverse)
        add(bmi)
        assertTrue("22.857143 kg/m^2" in convert("bmi(70 kg, 175 cm)", "kg/m^2"), convert("bmi(70 kg, 175 cm)", "kg/m^2"))
        assertTrue(units.convert("bmi(70 kg)", "", commit = false).isError)
        db.removeCustom("bmi")

        assertEquals(Field.INVERSE, error(bmi.copy(inverse = "bmi")).first)
        assertEquals(Field.INPUT to "Two inputs are called mass", error(bmi.copy(inputs = listOf("mass" to "kg", "mass" to "m"))))
        assertEquals(Field.INPUT, error(bmi.copy(inputs = listOf("mass" to "kg", "" to "m"))).first)
        assertEquals(Field.INPUT_UNIT, error(bmi.copy(inputs = listOf("mass" to "kg", "height" to "nosuch"))).first)
        assertEquals(1, units.checkCustom(bmi.copy(inputs = listOf("mass" to "kg", "height" to "nosuch"))).errorInput)
        // One that was added and left empty doesn't count.
        assertTrue(units.checkCustom(bmi.copy(inputs = bmi.inputs + ("" to ""))).complete)
        // Any unit will do.
        val diagonal = CustomUnit(Kind.FUNCTION, "diag", "sqrt(a^2 + b^2)", inputs = listOf("a" to "*", "b" to "*"), resultUnit = "*")
        assertEquals("diag(1, 2) = 2.236068", units.checkCustom(diagonal).example)
        add(diagonal)
        assertTrue("5 m" in convert("diag(3 m, 4 m)", "m"))
    }

    @Test fun saysWhatIsWrongAndWhere() {
        assertEquals(Field.DEFINITION to "Unknown unit 'nosuch'", error(unit("mug", "350 nosuch")))
        assertEquals(Field.DEFINITION, error(unit("mug", "350 (ml")).first)
        assertEquals(Field.DEFINITION to "Circular unit definition", error(unit("mug", "2 mug")))
        assertEquals(Field.DEFINITION to "Circular unit definition", error(unit("m", "3 ft")))
        assertEquals(Field.DEFINITION, error(unit("mug", "2 _cup")).first)
        assertEquals(Field.DEFINITION, error(unit("", "350 nosuch")).first)
        assertEquals(Field.DEFINITION, error(prefix("hella", "3 m")).first)
        assertEquals(Field.LIST to "s and mile measure different things", error(list("trip", "mile", "s")))
        assertEquals(Field.INPUT, error(swimpace.copy(inputs = listOf("2t" to "s"))).first)
        assertEquals(Field.INPUT_UNIT, error(swimpace.copy(inputs = listOf("t" to "nosuch"))).first)
        assertEquals(Field.RESULT_UNIT to "The formula gives m / s", error(swimpace.copy(resultUnit = "kg", inverse = "")))
        assertEquals(Field.INVERSE to "Gives m s instead of s", error(swimpace.copy(inverse = "100 m^2 / swimpace")))
        assertEquals(Field.INVERSE, error(swimpace.copy(inverse = "100 m /")).first)
        assertEquals(Field.POINTS to "Row 2: inputs have to increase from row to row", error(trainer.copy(points = listOf("1" to "2", "1" to "3"))))
        assertEquals(Field.POINTS to "Row 1: the result is missing", error(trainer.copy(points = listOf("1" to "", "2" to "3"))))
        // The last row may still be being typed.
        for (points in listOf(listOf("1" to "2"), listOf("1" to "2", "2" to ""))) {
            val check = units.checkCustom(trainer.copy(points = points))
            assertTrue(!check.complete && check.errors.isEmpty())
        }
        assertEquals(Field.POINTS to "Row 1: 1,5 is not a number", error(trainer.copy(points = listOf("1,5" to "1", "2" to "3"))))
        for (name in listOf("my mug", "a-b", "2x", "_x", "x_", "x2", "sqrt", "per", "log10", "a#", "a=b", "f(x)")) {
            assertEquals(Field.NAME, error(unit(name, "3 m")).first, name)
            assertNotNull(db.addCustom(unit(name, "3 m")), name)
        }
        // A list of one unit is only unfinished.
        assertFalse(units.checkCustom(list("trip", "mile")).complete)
        assertTrue(units.checkCustom(list("trip", "mile")).errors.isEmpty())
        assertTrue(units.checkCustom(unit("", "")).errors.isEmpty())
    }

    @Test fun editingChecksInPlaceOfTheOldOne() {
        val mug = unit("mug", "350 ml")
        add(mug)
        add(unit("pot", "4 mug"))
        assertEquals(Field.NAME, error(unit("mug", "1 l")).first)
        assertTrue(units.checkCustom(unit("mug", "1 l"), editing = mug).complete)
        assertTrue(units.checkCustom(unit("cuppa", "1 l"), editing = mug).complete)
        // The pot would hold itself.
        assertEquals(Field.DEFINITION to "Circular unit definition", error(unit("mug", "pot / 4"), editing = mug))
        assertEquals(mug, db.customUnits["mug"])
        assertTrue("1.4 liter" in convert("pot", "liter"))
    }

    @Test fun theCatalogTellsThemApart() {
        add(unit("pace", "78 cm", note = "My own walking pace"))
        add(prefix("hella", "1e27"))
        add(unit("pot", "4 nosuchmug"))
        val catalog = UnitCatalog(units)
        assertEquals(listOf("hella-", "pace", "pot"), catalog.entries.take(3).map { it.name })
        assertEquals(listOf("pace"), catalog.search("walking", custom = true).map { it.entry.name })
        assertEquals(3, catalog.search("", custom = true).size)
        val pace = catalog.details(assertNotNull(catalog.find("pace")))
        assertEquals("0.78 m", pace.value)
        assertEquals("My own walking pace", pace.entry.note)
        val old = assertNotNull(pace.replaced)
        assertEquals("0.762 m", old.value)
        assertEquals("distance between points where alternate feet touch the ground", old.entry.note?.lines()?.joinToString(" "))
        assertEquals("Unknown unit 'nosuchmug'", catalog.details(assertNotNull(catalog.find("pot"))).problem)
        assertNull(assertNotNull(catalog.find("mile")).custom)
    }

    @Test fun suggestionsMarkThem() {
        add(unit("pacer", "78 cm"))
        add(prefix("hella", "1e27"))
        val completer = Completer(db)
        val pac = completer.list("pac", null)
        assertEquals("pacer", pac.first().name)
        assertTrue(pac.first().custom)
        assertFalse(pac.first { it.name == "pace" }.custom)
        assertTrue(completer.list("hellagra", null).first { it.name == "hellagram" }.custom)
        assertTrue(completer.list("kilopace", null).first { it.name == "kilopacer" }.custom)
        val fitting = assertNotNull(units.compatible("3 ft"))
        assertEquals("pacer", completer.list("", fitting).first().name)
    }

    @Test fun listsGoFromLargeToSmall() {
        assertEquals(listOf("mile", "yd", "ft", "nosuch"), units.largestFirst(listOf("ft", "nosuch", "mile", "yd")))
    }
}
