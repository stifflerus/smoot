package us.stiffler.smoot

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.UnitCatalog.Kind

/** Turning the phone recreates the activity, which must not close anything. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class RotationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, 10_000)
    private fun click(matcher: SemanticsMatcher) { waitFor(matcher and hasClickAction()); rule.onNode(matcher and hasClickAction()).performClick() }
    private fun icon(name: String) = click(hasContentDescription(name))
    private fun waitLoaded() = rule.waitUntil(20_000) { vm().status is DatabaseStatus.Ready }
    private fun rotate() { rule.waitForIdle(); rule.activityRule.scenario.recreate(); rule.waitForIdle() }

    /** Goes to the page of the field called [label], types [text] and turns the phone, which leaves the page as it was. */
    private fun typeAndRotate(label: String, text: String) {
        waitFor(hasContentDescription(label))
        rule.onNode(hasContentDescription(label)).performClick()
        val field = hasSetTextAction() and hasContentDescription(label)
        waitFor(field)
        rule.onNode(field).performTextReplacement(text)
        rotate()
        waitFor(field and hasText(text))
        waitFor(hasContentDescription("Back"))
    }

    private fun newCustom(kind: String, name: String) {
        waitLoaded()
        icon("Units")
        icon("Add your own")
        click(hasText(kind) and hasText(",", substring = true)) // in the sheet, with a description
        val field = hasSetTextAction() and hasText("Name")
        waitFor(field)
        rule.onNode(field).performTextReplacement(name)
    }

    @Test
    fun historyStaysOpen() {
        waitLoaded()
        rule.runOnUiThread { vm().tryExample("3 ft", "cm") }
        rule.waitUntil(10_000) { vm().history.size == 1 }
        icon("History")
        waitFor(hasText("3 ft → cm"))
        rotate()
        waitFor(hasText("3 ft → cm"))
        icon("Clear all")
        waitFor(hasText("Cancel"))
        rotate()
        click(hasText("Cancel"))
        click(hasText("3 ft → cm"))
        rule.waitUntilDoesNotExist(hasText("3 ft → cm"), 10_000)
        rotate()
        rule.onNode(hasText("3 ft → cm")).assertDoesNotExist()
    }

    @Test
    fun aUnitBeingDefinedStaysOpen() {
        newCustom("Unit", "mug")
        typeAndRotate("Definition", "350 ml")
        icon("Back")
        click(hasText("Save"))
        rule.waitUntil(10_000) { vm().customUnits.map { it.name to it.definition } == listOf("mug" to "350 ml") }
    }

    @Test
    fun aUnitForAListStaysOutOfItUntilItIsDone() {
        newCustom("Unit list", "tall")
        click(hasText("Add a unit"))
        val field = hasSetTextAction() and hasContentDescription("Add a unit")
        waitFor(field)
        rule.onNode(field).performTextReplacement("ft")
        rotate()
        waitFor(field and hasText("ft"))
        rule.onNode(field).performTextReplacement("inch")
        icon("Back")
        waitFor(hasContentDescription("Remove inch"))
        rule.onNode(hasContentDescription("Remove ft")).assertDoesNotExist()
    }

    @Test
    fun theFieldsOfAFunctionStayOpen() {
        waitLoaded()
        val twice = CustomUnit(Kind.FUNCTION, "twice", "2 x", inputs = listOf("x" to "m"), resultUnit = "m", inverse = "twice / 2")
        rule.runOnUiThread { vm().saveCustom(twice, null) }
        icon("Units")
        click(hasText("twice", substring = true) and hasText("custom"))
        icon("Edit")
        for ((label, old, new) in listOf(
            Triple("Input unit", "m", "ft"), Triple("Result unit", "m", "ft"), Triple("Formula", "2 x", "3 x"), Triple("Inverse (optional)", "twice / 2", "twice / 3"),
        )) {
            click(hasContentDescription("$label: $old", substring = true))
            val field = hasSetTextAction() and hasText(old)
            waitFor(field)
            rule.onNode(field).performTextReplacement(new)
            rotate()
            waitFor(hasSetTextAction() and hasText(new))
            icon("Back")
        }
        click(hasText("Save"))
        rule.waitUntil(10_000) { vm().customUnits.single().definition == "3 x" }
        val saved = vm().customUnits.single()
        assertEquals(listOf("x" to "ft"), saved.inputs)
        assertEquals("ft", saved.resultUnit)
        assertEquals("twice / 3", saved.inverse)
    }

    @Test
    fun theVariablesAndTheValueOfANewOneStayOpen() {
        waitLoaded()
        icon("Variables")
        waitFor(hasContentDescription("New variable"))
        rotate()
        icon("New variable")
        typeAndRotate("Value", "3 ft")
        // The panel is still there behind the editor.
        icon("Back")
        icon("Cancel")
        waitFor(hasContentDescription("New variable"))
    }
}
