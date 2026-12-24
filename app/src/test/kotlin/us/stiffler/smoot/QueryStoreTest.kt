package us.stiffler.smoot

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.UnitCatalog.Kind
import java.io.File

/** Files written by versions that kept one history and one set of variables. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QueryStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val entry = HistoryEntry("3 ft", "cm", "91.44 cm")
    private val variable = Variable("_len", "3 ft")

    private fun writeOldFiles(system: String) {
        File(context.filesDir, "history.json")
            .writeText("""{"entries":[{"have":"3 ft","want":"cm","result":"91.44 cm"}],"previous":"0.9144 m"}""")
        File(context.filesDir, "variables.json")
            .writeText("""{"system":"$system","variables":[{"name":"_len","expression":"3 ft"}]}""")
    }

    @Test
    fun oldRecordsGoToTheSelectedSystem() {
        writeOldFiles("gaussian")
        QueryStore(context).migrate(UnitSystem.GAUSSIAN)
        // Later starts, in whatever system, leave them there.
        val store = QueryStore(context).apply { migrate(UnitSystem.DEFAULT) }
        assertEquals(listOf(entry), store.loadHistory(UnitSystem.GAUSSIAN).entries)
        assertEquals("0.9144 m", store.loadHistory(UnitSystem.GAUSSIAN).previous)
        assertEquals(listOf(variable), store.loadVariables(UnitSystem.GAUSSIAN))
        assertEquals(emptyList<HistoryEntry>(), store.loadHistory(UnitSystem.DEFAULT).entries)
        assertNull(store.loadHistory(UnitSystem.DEFAULT).previous)
        assertEquals(emptyList<Variable>(), store.loadVariables(UnitSystem.DEFAULT))
    }

    /** GNU units 2.25 stopped allowing commas in names, to separate the arguments of functions. */
    @Test
    fun namesWithCommasGetUnderscores() {
        val system = UnitSystem.DEFAULT
        QueryStore(context).run {
            saveVariables(system, listOf(Variable("_a,b", "3 ft"), Variable("_a_b", "2 _a,b + lambda_C,p"), Variable("_c", "hypot(_a_b,4 m)")))
            saveHistory(system, listOf(HistoryEntry("2 _a,b", "lambda_C,mu", "1"), HistoryEntry("hypot(_a_b,_c)", "", "2")), "3 m")
        }
        // Repeated on later starts, without changing anything more.
        repeat(2) { QueryStore(context).migrate(system) }
        val store = QueryStore(context)
        assertEquals(
            listOf(Variable("_a_bx", "3 ft"), Variable("_a_b", "2 _a_bx + lambda_C_p"), Variable("_c", "hypot(_a_b,4 m)")),
            store.loadVariables(system),
        )
        val history = store.loadHistory(system)
        assertEquals(listOf(HistoryEntry("2 _a_bx", "lambda_C_mu", "1"), HistoryEntry("hypot(_a_b,_c)", "", "2")), history.entries)
        assertEquals("3 m", history.previous)
    }

    @Test
    fun migratingNeverReplacesNewerRecords() {
        val store = QueryStore(context)
        val newer = HistoryEntry("1 mile", "km", "1.609344 km")
        store.saveHistory(UnitSystem.DEFAULT, listOf(newer), null)
        writeOldFiles("default")
        store.migrate(UnitSystem.DEFAULT)
        assertEquals(listOf(newer), store.loadHistory(UnitSystem.DEFAULT).entries)
    }

    @Test
    fun customUnitsComeBackAsTheyWere() {
        val units = listOf(
            CustomUnit(Kind.UNIT, "mug", "350 ml", "The blue one"),
            CustomUnit(Kind.UNIT_LIST, "trip", list = listOf("mile", "yd")),
            CustomUnit(Kind.FUNCTION, "swimpace", "100 m / t", inputs = listOf("t" to "s"), resultUnit = "m/s", inverse = "100 m / swimpace"),
            CustomUnit(Kind.FUNCTION, "area", "a b", inputs = listOf("a" to "m", "b" to "m"), resultUnit = "m^2"),
            CustomUnit(Kind.TABLE, "trainer", resultUnit = "W", points = listOf("0" to "0", "10" to "45")),
        )
        QueryStore(context).saveCustomUnits(units)
        assertEquals(units, QueryStore(context).loadCustomUnits())
    }

    /** As the first test version wrote them. */
    @Test
    fun aFunctionSavedWithItsOnlyInputApartIsRead() {
        File(context.filesDir, "custom-units.json").writeText(
            """{"units":[{"kind":"FUNCTION","name":"f","definition":"2 t","parameter":"t","inputUnit":"s","resultUnit":"s","inverse":"f/2"}]}""",
        )
        val f = CustomUnit(Kind.FUNCTION, "f", "2 t", inputs = listOf("t" to "s"), resultUnit = "s", inverse = "f/2")
        assertEquals(listOf(f), QueryStore(context).loadCustomUnits())
    }
}
