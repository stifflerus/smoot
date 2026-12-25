package us.stiffler.smoot

import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.UnitCatalog.Kind
import java.time.Duration

/** Deleting: what goes with it, how to take it back, and what the app warns of. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class UndoTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, 10_000)
    private fun waitGone(matcher: SemanticsMatcher) = rule.waitUntilDoesNotExist(matcher, 10_000)
    private fun click(matcher: SemanticsMatcher) { waitFor(matcher and hasClickAction()); rule.onNode(matcher and hasClickAction()).performClick() }
    private fun icon(name: String) = click(hasContentDescription(name))
    private fun waitLoaded() = rule.waitUntil(20_000) { vm().status is DatabaseStatus.Ready }
    private fun haves() = vm().history.map { it.have }
    private fun waitPrevious(value: String?) = rule.waitUntil(10_000) { vm().previousValue == value }
    private fun shot(name: String) = rule.onAllNodes(isRoot()).onLast().captureRoboImage("screenshots/$name.png")

    private fun query(have: String, want: String) {
        val before = vm().history.size
        rule.runOnUiThread { vm().tryExample(have, want) }
        rule.waitUntil(10_000) { vm().history.size == before + 1 }
    }

    private fun swipe(matcher: SemanticsMatcher) {
        rule.onNode(matcher and hasClickAction()).performTouchInput { swipeLeft() }
        waitGone(matcher and hasClickAction())
    }

    @Test
    fun deletingTheNewestQueryTakesThePreviousResultBack() {
        waitLoaded()
        query("3 ft", "cm")
        query("2 _", "m")
        query("5 kg", "lb")
        waitPrevious("5 kg")
        icon("History")
        waitFor(hasText("5 kg → lb"))
        swipe(hasText("5 kg → lb"))
        waitPrevious("1.8288 m")
        waitFor(hasText("Query deleted"))
        rule.waitForIdle()
        shot("95_history_undo")
        click(hasText("Undo"))
        waitFor(hasText("5 kg → lb"))
        waitPrevious("5 kg")
        assertEquals(listOf("5 kg", "2 _", "3 ft"), haves())
        // The row that came back can be deleted again.
        swipe(hasText("5 kg → lb"))
        waitPrevious("1.8288 m")

        // An older one leaves the result alone, and comes back where it was. All of it is saved.
        swipe(hasText("3 ft → cm"))
        click(hasText("Undo"))
        waitFor(hasText("3 ft → cm"))
        assertEquals(listOf("2 _", "3 ft"), haves())
        waitPrevious("1.8288 m")
        rule.waitUntil(10_000) { QueryStore(rule.activity).loadHistory(UnitSystem.DEFAULT).entries.map { it.value } == listOf("1.8288 m", "0.9144 m") }

        swipe(hasText("2 _ → m"))
        swipe(hasText("3 ft → cm"))
        waitPrevious(null)
    }

    @Test
    fun theResultOfAnEntryFromAnEarlierVersionIsWorkedOutAgain() {
        waitLoaded()
        query("3 ft", "cm")
        query("5 kg", "lb")
        rule.runOnUiThread { vm().history[1].value = null; vm().removeHistory(vm().history[0]) }
        waitPrevious("0.9144 m")
    }

    /** `_` in "You want" is what it was when the query was recorded, until the query changes. */
    @Test
    fun aRecordedResultStaysWhenItIsWorkedOutAgain() {
        waitLoaded()
        query("3 ft", "cm")
        query("6 ft", "_")
        rule.waitUntil(10_000) { vm().result?.headline?.startsWith("2 ") == true }
        rule.runOnUiThread { vm().saveVariable("_unrelated", "1") } // has the result worked out again
        later()
        assertTrue("${vm().result?.headline}", vm().result!!.headline.startsWith("2 "))
        rule.runOnUiThread { vm().onHaveChange("18 ft") }
        rule.waitUntil(10_000) { later(); vm().result?.headline?.startsWith("3 ") == true }
    }

    /** Lets the pause pass after which a result is worked out. */
    private fun later() {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        rule.waitForIdle()
    }

    @Test
    fun theSameQueryTwiceLosesOnlyTheOneDeleted() {
        waitLoaded()
        query("3 ft", "cm"); query("5 kg", "lb"); query("3 ft", "cm")
        rule.runOnUiThread { vm().removeHistory(vm().history[2]) }
        assertEquals(listOf("3 ft", "5 kg"), haves())
    }

    @Test
    fun aDeletedVariableCanBePutBack() {
        waitLoaded()
        rule.runOnUiThread { vm().saveVariable("_b", "4 ft"); vm().saveVariable("_a", "3 ft") }
        rule.waitUntil(10_000) { vm().variables.size == 2 }
        rule.runOnUiThread { vm().tryExample("2 _a", "ft") }
        icon("Variables")
        waitFor(hasText("_a"))
        swipe(hasText("_a"))
        waitFor(hasText("_a deleted"))
        rule.waitForIdle()
        shot("96_variable_undo")
        click(hasText("Undo"))
        waitFor(hasText("_a") and hasClickAction())
        assertEquals(listOf("_a", "_b"), vm().variables.map { it.name })
        // Delete in the editor can be undone too.
        click(hasText("_b"))
        icon("Delete")
        waitFor(hasText("_b deleted"))
        click(hasText("Undo"))
        waitFor(hasText("_b") and hasClickAction())
        // Closing the panel ends the offer.
        swipe(hasText("_b"))
        waitFor(hasText("_b deleted"))
        icon("Close sheet")
        waitGone(hasContentDescription("New variable"))
        icon("Variables")
        waitFor(hasText("_a") and hasClickAction())
        rule.waitForIdle()
        rule.onNode(hasText("_b deleted")).assertDoesNotExist()
        icon("Close sheet")
        waitFor(hasText("6 ft"))
    }

    private fun addMugAndBox() {
        waitLoaded()
        rule.runOnUiThread {
            vm().saveCustom(CustomUnit(Kind.UNIT, "mug", "350 ml"), null)
            vm().saveCustom(CustomUnit(Kind.UNIT, "box", "12 mugs"), null)
        }
        icon("Units")
        click(hasText("mug") and hasText("custom"))
        waitFor(hasContentDescription("Edit"))
    }

    private val warning = hasText("box uses mug and will stop working.")

    @Test
    fun deletingAUnitThatOthersUseBringsAWarning() {
        addMugAndBox()
        icon("Delete")
        waitFor(warning)
        rule.waitForIdle()
        shot("97_delete_used_unit")
        click(hasText("Cancel"))
        assertEquals(2, vm().customUnits.size)
    }

    @Test
    fun renamingAUnitThatOthersUseBringsAWarning() {
        addMugAndBox()
        icon("Edit")
        waitFor(hasSetTextAction() and hasText("Name"))
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("bigmug")
        waitFor(hasText("Save") and isEnabled())
        click(hasText("Save"))
        waitFor(warning)
        waitFor(hasText("Rename mug to bigmug?"))
        click(hasText("Rename"))
        rule.waitUntil(10_000) { vm().customUnits.map { it.name } == listOf("bigmug", "box") }
    }

    @Test
    fun theAppsNameOpensAbout() {
        // The version is set in app/build.gradle.kts only.
        val version = hasText("Version " + rule.activity.packageManager.getPackageInfo(rule.activity.packageName, 0).versionName)
        waitLoaded()
        click(hasText("Smoot"))
        waitFor(version)
        click(hasText("Source code"))
        assertEquals("https://github.com/stifflerus/smoot", shadowOf(rule.activity).nextStartedActivity.dataString)
        rule.activityRule.scenario.recreate()
        waitFor(version)
        rule.waitForIdle()
        shot("98_about")
    }

    /** About what a keyboard leaves of a phone on its side. */
    @Test
    @Config(qualifiers = "w800dp-h180dp-land-xhdpi")
    fun suggestionsHaveRoomAboveTheKeyboardOnAPhoneOnItsSide() {
        waitLoaded()
        rule.runOnUiThread { vm().tryExample("3 ft", "") }
        waitPrevious("0.9144 m")
        icon("You have: 3 ft")
        waitFor(hasSetTextAction())
        rule.onNode(hasSetTextAction()).performTextReplacement("")
        val chip = hasText("0.9144 m") and hasClickAction()
        waitFor(chip and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        rule.onNode(hasSetTextAction()).performTextReplacement("5 met")
        val row = hasText("meter") and hasClickAction() and !hasSetTextAction()
        waitFor(row)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/99_landscape_suggestions.png")
        val bounds = rule.onNode(row).fetchSemanticsNode().boundsInRoot
        assertTrue("$bounds", bounds.height >= with(rule.density) { 40.dpToPx() })
        rule.onNode(row).performClick()
        icon("Back")
        rule.waitUntil(10_000) { vm().result?.headline == "5 m" } // it is below the fields
    }

    private fun Int.dpToPx() = this * rule.density.density
}
