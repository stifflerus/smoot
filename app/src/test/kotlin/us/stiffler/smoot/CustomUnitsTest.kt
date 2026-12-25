package us.stiffler.smoot

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.UnitCatalog.Kind

/** Adds units of every kind through their forms, and uses, changes and deletes them. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CustomUnitsTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, 20_000)
    private fun screenshot(name: String) = rule.onAllNodes(isRoot()).onLast().captureRoboImage("screenshots/$name.png")
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())
    private fun icon(name: String) = rule.onNode(hasContentDescription(name) and hasClickAction())
    private fun field(label: String) = rule.onNode(hasSetTextAction() and (hasText(label) or hasContentDescription(label)))
    private fun fill(label: String, text: String) = field(label).performScrollTo().performTextReplacement(text)

    /** Opens the page of the expression [label] in the form. */
    private fun open(label: String) {
        rule.onNode(hasClickAction() and SemanticsMatcher("$label, with or without text") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == label || it.startsWith("$label: ") } == true
        }).performScrollTo().performClick()
        waitFor(hasContentDescription(label) and hasSetTextAction())
    }

    /** Types an expression on its page, and returns to the form with Enter. */
    private fun enter(label: String, text: String) {
        open(label)
        field(label).performTextReplacement(text)
        field(label).performImeAction()
        waitFor(hasText("Save"))
    }

    private fun back() {
        // Android sends it to the window in front, which is a dialog's while typing on the main screen.
        rule.runOnUiThread {
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
            dialog?.onBackPressed() ?: rule.activity.onBackPressedDispatcher.onBackPressed()
        }
        rule.waitForIdle()
    }

    private fun openBrowser() {
        waitFor(hasText("nonlinear units", substring = true))
        icon("Units").performClick()
        waitFor(hasText("Base unit"))
    }

    private fun new(kind: String) {
        icon("Add your own").performClick()
        waitFor(hasText("What do you want to add?"))
        rule.onNode(hasText(kind) and hasClickAction() and hasText(",", substring = true)).performClick()
        waitFor(hasText("Save"))
        button("Save").assertIsNotEnabled()
    }

    /** Waits for the preview [example], and saves. */
    private fun save(example: String, shot: String? = null) {
        waitFor(hasText(example))
        waitFor(hasText("Save") and isEnabled())
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        if (shot != null) screenshot(shot)
        button("Save").assertIsEnabled().performClick()
        waitFor(hasContentDescription("Edit"))
    }

    @Test
    fun addsAUnitInPlaceOfABuiltInOneAndDeletesIt() {
        openBrowser()
        icon("Add your own").performClick()
        waitFor(hasText("What do you want to add?"))
        rule.waitForIdle()
        screenshot("70_add_kind")
        rule.onNode(hasText("Prefix") and hasClickAction()).assertExists()
        rule.onNode(hasText("Unit") and hasClickAction()).performClick()
        field("Name").performTextInput("pace")
        waitFor(hasText("Replaces the built-in pace (2.5 ft) everywhere. Delete yours to get it back."))
        open("Definition")
        field("Definition").performTextInput("78 centime")
        waitFor(hasText("centimeter") and hasClickAction())
        screenshot("81_suggestions_in_form")
        button("centimeter").performClick()
        rule.waitUntilDoesNotExist(hasText("centimexicopeso"), 5_000)
        rule.onNode(hasSetTextAction() and hasText("78 centimeter")).assertExists()
        back()
        rule.onNode(hasContentDescription("Definition: 78 centimeter")).assertExists()
        enter("Definition", "78 nosuch")
        waitFor(hasText("Unknown unit 'nosuch'"))
        button("Save").assertIsNotEnabled()
        enter("Definition", "78 cm")
        fill("Note (optional)", "My own walking pace")
        save("1 pace = 0.78 m", "71_new_unit")
        rule.onNode(hasText("= 0.78 m")).assertExists()
        rule.onNode(hasText("Replaces the built-in pace")).assertExists()
        rule.onNode(hasText("= 0.762 m")).assertExists()
        screenshot("76_custom_details")

        back()
        waitFor(hasText("pace") and hasText("custom") and hasClickAction())
        rule.onNode(hasText("Built in")).assertExists()
        screenshot("77_custom_in_list")
        rule.onNode(hasText("pace") and hasText("custom") and hasClickAction()).performClick()
        waitFor(hasContentDescription("Delete"))
        icon("Delete").performClick()
        rule.onNode(hasText("The built-in pace comes back.")).assertExists()
        screenshot("78_delete")
        button("Delete").performClick()
        rule.waitUntilDoesNotExist(hasText("custom"), 20_000)
        button("Custom").performClick()
        waitFor(hasText("No custom units yet. Tap + to add one."))
        assertTrue(rule.runOnUiThread<Boolean> { vm().customUnits.isEmpty() })
    }

    @Test
    fun aCustomUnitWorksOnTheMainScreenAndIsMarkedWhileTyping() {
        rule.runOnUiThread { vm().saveCustom(CustomUnit(Kind.UNIT, "mug", "350 ml"), null) }
        waitFor(hasText("nonlinear units", substring = true))
        rule.onNode(hasContentDescription("You have") and hasClickAction()).performClick()
        val editor = hasContentDescription("You have") and hasSetTextAction()
        waitFor(editor)
        rule.onNode(editor).performTextInput("2 mu")
        waitFor(hasText("mug") and hasText("custom"))
        screenshot("79_custom_suggested")
        rule.onNode(hasText("mug") and hasText("custom")).performClick()
        back()
        rule.runOnUiThread { vm().onWantChange("liter") }
        waitFor(hasText("0.7 liter"))
        // Every unit system has it.
        rule.runOnUiThread { vm().settings.updateUnitSystem(UnitSystem.GAUSSIAN); vm().onHaveChange("4 mug"); vm().onWantChange("liter") }
        waitFor(hasText("1.4 liter"))
        // And it is there after a restart.
        rule.waitUntil(5_000) { QueryStore(rule.activity).loadCustomUnits().map { it.name } == listOf("mug") }
    }

    @Test
    fun addsAPrefixAndAUnitList() {
        openBrowser()
        new("Prefix")
        field("Name").performTextInput("hella")
        enter("Definition", "1e27")
        save("1 hellagram = 1e+24 kg", "72_new_prefix")
        back()
        new("Unit list")
        field("Name").performTextInput("roadtrip")
        for (unit in listOf("ft", "mile", "yd")) {
            button("Add a unit").performClick()
            waitFor(hasSetTextAction() and hasContentDescription("Add a unit"))
            field("Add a unit").performTextInput(unit)
            field("Add a unit").performImeAction()
            waitFor(hasContentDescription("Remove $unit"))
        }
        save("1.2345 mile = 1 mile + 412 yd + 2.16 ft", "73_new_list")
        assertEquals(listOf("mile", "yd", "ft"), rule.runOnUiThread<List<String>> { vm().customUnits.last().list })
    }

    @Test
    fun addsAFunctionAndChangesItsName() {
        openBrowser()
        new("Function")
        field("Name").performTextInput("swimpace")
        fill("Input", "t")
        enter("Input unit", "s")
        enter("Result unit", "kg")
        enter("Formula", "100 m / t")
        waitFor(hasText("The formula gives m / s"))
        enter("Result unit", "m/s")
        enter("Inverse (optional)", "100 m / swimpace")
        save("swimpace(1 s) = 100 m/s", "74_new_function")
        icon("Edit").performClick()
        waitFor(hasText("Edit function"))
        fill("Name", "pace100")
        waitFor(hasText("Unknown unit 'swimpace'"))
        enter("Inverse (optional)", "100 m / pace100")
        save("pace100(1 s) = 100 m/s")
        assertEquals(listOf("pace100"), rule.runOnUiThread<List<String>> { vm().customUnits.map { it.name } })
    }

    @Test
    fun addsAFunctionOfTwoInputs() {
        openBrowser()
        new("Function")
        field("Name").performTextInput("bmi")
        fill("Input", "mass")
        enter("Input unit", "kg")
        button("Add input").performScrollTo().performClick()
        fill("Input 2", "height")
        enter("Unit of input 2", "nosuch")
        enter("Result unit", "kg/m^2")
        enter("Formula", "mass / height^2")
        waitFor(hasText("Unknown unit 'nosuch'"))
        enter("Unit of input 2", "m")
        rule.onNode(hasContentDescription("Inverse (optional)")).assertDoesNotExist()
        save("bmi(1 kg, 2 m) = 0.25 kg/m^2", "82_two_inputs")
        rule.onNode(hasText("bmi(mass, height)")).assertExists()
        // Changing it starts with both, and one can go.
        icon("Edit").performClick()
        waitFor(hasText("Edit function"))
        icon("Remove input 1").performScrollTo().performClick()
        field("Input").assertExists()
        rule.onNode(hasContentDescription("Inverse (optional)")).assertExists()
    }

    @Test
    fun addsATable() {
        openBrowser()
        new("Table")
        field("Name").performTextInput("trainer")
        enter("Result unit", "W")
        listOf("0" to "0", "10" to "45", "20" to "160", "30" to "420").forEachIndexed { i, (x, y) ->
            if (i >= 2) button("Add row").performScrollTo().performClick()
            rule.waitForIdle()
            fill("Input, row ${i + 1}", x)
            fill("Result, row ${i + 1}", y)
        }
        save("trainer(25) = 290 W", "75_new_table")
        rule.onNode(hasContentDescription("trainer(10) = 45 W")).assertExists()
    }

    @Test
    fun asksBeforeDroppingWhatWasTyped() {
        openBrowser()
        new("Prefix")
        back()
        waitFor(hasContentDescription("Add your own"))
        new("Prefix")
        field("Name").performTextInput("hella")
        icon("Cancel").performClick()
        waitFor(isDialog())
        button("Cancel").performClick()
        field("Name").assertExists()
        icon("Cancel").performClick()
        button("Discard").performClick()
        waitFor(hasContentDescription("Add your own"))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 1.8f)
    fun theFormHasRoomForLargeText() {
        openBrowser()
        new("Function")
        rule.onNode(hasContentDescription("Input unit")).performScrollTo()
        screenshot("80_function_large_text")
    }

    @Test
    fun longTextsWrapInForms() {
        openBrowser()
        new("Function")
        fill("Name", "a_function_with_a_name_that_is_longer_than_a_line")
        fill("Input", "temperature")
        enter("Input unit", "kilogram*meter^2/second^2")
        enter("Result unit", "microjoule")
        enter("Formula", "temperature*(3 kilogram*meter^2)/(1.5e-3 second^2)*2|3")
        screenshot("93_long_form")
    }
}
