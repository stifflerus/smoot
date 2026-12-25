package us.stiffler.smoot.core

import us.stiffler.smoot.core.UnitCatalog.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CustomUsersTest {
    private val units = Units(Database.loadBundled(locale = "en_US"))

    private fun add(unit: CustomUnit) = unit.also { assertEquals(null, units.db.addCustom(it)) }

    @Test
    fun findsTheUnitsThatUseAnother() {
        val mug = add(CustomUnit(Kind.UNIT, "mug", "350 ml"))
        add(CustomUnit(Kind.UNIT, "box", "12 mugs"))
        add(CustomUnit(Kind.UNIT, "crate", "4 box"))
        add(CustomUnit(Kind.UNIT, "barrel", "kilomug"))
        add(CustomUnit(Kind.UNIT, "cube", "mug^2 / mug2 * 2mug"))
        add(CustomUnit(Kind.UNIT_LIST, "drinks", list = listOf("mug", "ml")))
        add(CustomUnit(Kind.FUNCTION, "fill", "x", inputs = listOf("x" to "mug"), resultUnit = "mug"))
        add(CustomUnit(Kind.TABLE, "level", resultUnit = "mug", points = listOf("0" to "0", "1" to "2")))
        // Its input only has the same name.
        add(CustomUnit(Kind.FUNCTION, "twice", "2 mug", inputs = listOf("mug" to "")))
        val users = units.usersOf(mug)
        assertEquals(listOf("box", "barrel", "cube", "drinks", "fill", "level"), users.names)
        assertFalse(users.stillDefined)
    }

    @Test
    fun knowsWhetherThereIsABuiltInOneToGoOnWith() {
        val pace = add(CustomUnit(Kind.UNIT, "pace", "78 cm"))
        val walk = add(CustomUnit(Kind.UNIT, "walk", "1000 paces"))
        assertEquals(listOf("walk"), units.usersOf(pace).names)
        assertTrue(units.usersOf(pace).stillDefined)
        assertEquals(emptyList(), units.usersOf(walk).names)
    }

    @Test
    fun findsUsesOfAPrefixAndAFunction() {
        val hella = add(CustomUnit(Kind.PREFIX, "hella", "1e27"))
        val double = add(CustomUnit(Kind.FUNCTION, "double", "2 x"))
        add(CustomUnit(Kind.UNIT, "lots", "3 hellagrams"))
        add(CustomUnit(Kind.UNIT, "eight", "double(4)"))
        assertEquals(listOf("lots"), units.usersOf(hella).names)
        assertEquals(listOf("eight"), units.usersOf(double).names)
    }
}
