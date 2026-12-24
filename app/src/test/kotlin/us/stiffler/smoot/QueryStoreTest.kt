package us.stiffler.smoot

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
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

    @Test
    fun migratingNeverReplacesNewerRecords() {
        val store = QueryStore(context)
        val newer = HistoryEntry("1 mile", "km", "1.609344 km")
        store.saveHistory(UnitSystem.DEFAULT, listOf(newer), null)
        writeOldFiles("default")
        store.migrate(UnitSystem.DEFAULT)
        assertEquals(listOf(newer), store.loadHistory(UnitSystem.DEFAULT).entries)
    }
}
