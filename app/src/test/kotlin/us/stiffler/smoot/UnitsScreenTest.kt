package us.stiffler.smoot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import us.stiffler.smoot.core.CpiUpdater
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the real screen on the JVM: type a query, check the result, save screenshots. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class UnitsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    /** "You have" or "You want": a button on the main screen that opens a page to type in. */
    private inner class Field(val label: String) {
        val button get() = rule.onNode(hasContentDescription(label, substring = true) and hasClickAction() and !hasSetTextAction())
        val editor get() = rule.onNode(hasContentDescription(label) and hasSetTextAction())

        fun open() {
            button.performClick()
            rule.waitUntilAtLeastOneExists(hasContentDescription(label) and hasSetTextAction(), 10_000)
        }

        /** Types on the page and goes back. */
        fun performTextInput(text: String) { open(); editor.performTextInput(text); back() }
        fun performTextReplacement(text: String) { open(); editor.performTextReplacement(text); back() }
        fun performImeAction() { open(); editor.performImeAction(); rule.waitForIdle() }
        fun fetchSemanticsNode() = button.fetchSemanticsNode()
    }

    private fun haveField() = Field("You have")
    private fun wantField() = Field("You want")

    private fun back() {
        rule.onNode(hasContentDescription("Back")).performClick()
        rule.waitForIdle()
    }

    /** A main screen field holding exactly [text]. */
    private fun shows(text: String) = hasContentDescription("You have: $text") or hasContentDescription("You want: $text")

    @Test
    fun convertsAndRecordsHistory() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.onRoot().captureRoboImage("screenshots/01_empty.png")

        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        rule.onNode(hasText("(1 / 0.010936133) cm")).assertExists()
        wantField().performImeAction()
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/02_conversion.png")

        haveField().performTextReplacement("tempF(75)")
        wantField().performTextReplacement("tempC")
        rule.waitUntilAtLeastOneExists(hasText("tempC(23.888889)"), 10_000)
        wantField().performImeAction()

        haveField().performTextReplacement("1 mile")
        wantField().performTextReplacement("ft;in")
        rule.waitUntilAtLeastOneExists(hasText("5280 ft"), 10_000)
        wantField().performImeAction()

        haveField().performTextReplacement("newton")
        wantField().performTextReplacement("")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        rule.onAllNodes(hasText("1 kg m / s^2")).onFirst().assertExists() // result card and live row
        rule.onRoot().captureRoboImage("screenshots/03_definition.png")

        haveField().performTextReplacement("3 kg")
        wantField().performTextReplacement("m")
        rule.waitUntilAtLeastOneExists(hasText("Conformability error: kg vs m"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/04_conformability.png")

        haveField().performTextReplacement("furlong")
        wantField().performTextReplacement("")
        wantField().open()
        rule.waitUntilAtLeastOneExists(hasText("Compatible with furlong (595)"), 10_000)
        wantField().editor.performTextInput("parsec")
        rule.waitUntilAtLeastOneExists(suggestion("parsec", "au / tan(arcsec)"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/06_compatible_units.png")
        rule.onNode(suggestion("parsec", "au / tan(arcsec)")).performClick()
        back()
        rule.waitUntilAtLeastOneExists(hasText("6.5194109e-15 parsec", substring = true), 10_000)

        // An error appears under the field without changing its height or moving what follows.
        val haveBefore = haveField().fetchSemanticsNode().boundsInRoot
        val wantBefore = wantField().fetchSemanticsNode().boundsInRoot
        haveField().performTextReplacement("3 ft +")
        rule.waitUntilAtLeastOneExists(hasText("Parse error (at character 6)"), 10_000)
        assertEquals(haveBefore, haveField().fetchSemanticsNode().boundsInRoot)
        assertEquals(wantBefore, wantField().fetchSemanticsNode().boundsInRoot)
        // The error is shown once, under the field, not again in a result card.
        rule.onNode(hasText("Error in", substring = true)).assertDoesNotExist()
        rule.onRoot().captureRoboImage("screenshots/05_parse_error.png")
    }

    private fun waitGone(text: String) = rule.waitUntil(10_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]

    /** Recreates the activity with a new view model, which reads everything back from disk. */
    private fun restart() {
        rule.activityRule.scenario.onActivity { it.viewModelStore.clear() }
        rule.activityRule.scenario.recreate()
        rule.waitUntilAtLeastOneExists(hasContentDescription("You have", substring = true), 10_000)
    }

    /** Fills in sample history and variables, and captures the chips, a chip's menu and both sheets. */
    @Test
    fun historyAndVariablesScreenshots() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        fun query(h: String, w: String, expect: String) {
            haveField().performTextReplacement(h)
            wantField().performTextReplacement(w)
            rule.waitUntilAtLeastOneExists(hasText(expect, substring = true), 10_000)
            rule.runOnUiThread { vm().freeze() }
            rule.waitForIdle()
        }
        fun variable(name: String, expr: String) {
            rule.runOnUiThread { vm().saveVariable(name, expr) }
            rule.waitUntilAtLeastOneExists(hasText(name), 10_000)
        }
        query("1|2 gallon / 2 in", "circlearea", "0.10890173 m")
        query("tempF(75)", "tempC", "23.888889")
        query("1 mile", "ft;in", "5280 ft")
        variable("_power", "550 uW")
        variable("_lambda", "632.8 nm")
        variable("_nu", "c / _lambda")
        variable("_photon_energy", "h * _nu")
        rule.runOnUiThread { vm().useVariable("_lambda") }
        query("3 ft", "cm", "91.44 cm")
        haveField().performTextReplacement("c / _lambda")
        wantField().performTextReplacement("THz ") // the space keeps the suggestions closed
        rule.waitUntilAtLeastOneExists(hasText("473.75546 THz"), 10_000)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/15_chips.png")

        rule.onNode(hasText("_lambda") and hasClickAction()).performTouchInput { longClick() }
        rule.waitUntilAtLeastOneExists(hasText("_lambda = 632.8 nm"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/16_chip_menu.png")
        rule.onNode(hasText("Copy") and hasClickAction()).performClick()
        rule.waitForIdle()

        rule.onNode(hasContentDescription("Variables")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("_nu = c / _lambda"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/17_variables_sheet.png")
        rule.onNode(hasText("_power = 550 uW")).performClick()
        waitGone("_power = 550 uW")

        rule.onNode(hasContentDescription("History")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("1 mile → ft;in"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/18_history_sheet.png")
    }

    /** The `_` chip under the result, showing the value it stands for. */
    private fun previousChip(value: String) = hasText("_") and hasText(value) and hasClickAction()

    private fun chip(name: String) = hasText(name) and hasClickAction() and !hasSetTextAction()

    private fun confirmClearAll() {
        rule.waitUntilAtLeastOneExists(hasText("Clear all", substring = true) and hasText("?", substring = true), 10_000)
        val buttons = rule.onAllNodes(hasText("Clear all") and hasClickAction())
        buttons[buttons.fetchSemanticsNodes().size - 1].performClick() // the dialog's, over the sheet's
    }

    @Test
    fun historyRecordsAQueryWhenYouReturnFromYouWant() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        haveField().editor.performTextInput("3 ft")
        waitForResult("0.9144 m")
        // The page never shows the answer.
        rule.onNode(hasText("0.9144 m", substring = true)).assertDoesNotExist()
        // Enter goes on to "You want" and records nothing yet, nor does typing or leaving the app.
        haveField().editor.performImeAction()
        rule.waitUntilAtLeastOneExists(hasContentDescription("You want") and hasSetTextAction(), 10_000)
        val want = wantField().editor
        want.performTextInput("cm")
        waitForResult("91.44 cm")
        rule.onNode(hasText("91.44", substring = true)).assertDoesNotExist()
        want.performTextInput("^2")
        rule.waitUntilAtLeastOneExists(hasText("Conformability error", substring = true), 10_000)
        want.performTextReplacement("")
        want.performTextReplacement("mm")
        want.performTextReplacement("cm")
        waitGone("Conformability error: m vs m^2")
        waitForResult("91.44 cm")
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        rule.waitForIdle()
        rule.runOnUiThread { assertTrue(vm().history.isEmpty()) }

        // Leaving the page finishes the query: it is recorded and becomes _.
        back()
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)
        // The chip row has a heading; the History and Variables buttons are icons, so it is the only text.
        val heading = rule.onNode(hasText("Variables")).fetchSemanticsNode().boundsInRoot
        assertTrue(heading.bottom <= rule.onNode(chip("_")).fetchSemanticsNode().boundsInRoot.top)

        // _ is that query's "You have" value, as in GNU units.
        rule.onAllNodes(hasContentDescription("Clear"))[1].performClick()
        haveField().performTextReplacement("2 _")
        wantField().performTextReplacement("in")
        rule.waitUntilAtLeastOneExists(hasText("72 in"), 10_000)
        // Leaving the page recorded the query; Done on it unchanged records nothing more.
        wantField().performImeAction()
        rule.waitUntilAtLeastOneExists(previousChip("1.8288 m"), 10_000)
        wantField().performImeAction()
        rule.waitForIdle()

        // After a function conversion _ is the result, 23.888889, not tempF(75) (checked with GNU units 2.23).
        haveField().performTextReplacement("tempF(75)")
        wantField().performTextReplacement("tempC")
        rule.waitUntilAtLeastOneExists(hasText("tempC(23.888889)"), 10_000)
        wantField().performImeAction()
        rule.waitUntilAtLeastOneExists(previousChip("23.888889"), 10_000)
        rule.onNode(chip("_")).performTouchInput { longClick() }
        rule.waitUntilAtLeastOneExists(hasText("_ = 23.888889"), 10_000)
        rule.onNode(hasText("tempF(75) → tempC")).assertExists()
        rule.onNode(hasText("Copy") and hasClickAction()).performClick()
        haveField().performTextReplacement("2 in")
        wantField().performTextReplacement("cm")
        rule.waitUntilAtLeastOneExists(hasText("5.08 cm"), 10_000)
        wantField().performImeAction()
        rule.waitUntilAtLeastOneExists(previousChip("0.0508 m"), 10_000)

        rule.onNode(hasContentDescription("History")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("2 _ → in"), 10_000)
        rule.onAllNodesWithText("2 _ → in").assertCountEquals(1)
        rule.onAllNodesWithText("3 ft → cm").assertCountEquals(1)
        rule.onNode(hasText("3 ft → cm + mm")).assertDoesNotExist()

        // A row puts its query back into the fields and closes the sheet.
        rule.onNode(hasText("3 ft → cm")).performClick()
        waitGone("tempF(75) → tempC")
        rule.onNode(shows("3 ft")).assertExists()
        rule.onNode(shows("cm")).assertExists()

        // Swipe deletes a row; Clear all empties the history after confirming.
        rule.onNode(hasContentDescription("History")).performClick()
        rule.onNode(hasText("2 _ → in")).performTouchInput { swipeLeft() }
        waitGone("2 _ → in")
        rule.onNode(hasText("Clear all")).performClick()
        confirmClearAll()
        rule.waitUntilAtLeastOneExists(hasText("No history yet", substring = true), 10_000)
        rule.onNode(chip("_")).assertDoesNotExist() // clearing the history clears _ too
    }

    /** Waits for the result while a field's page is open, where it isn't shown. */
    private fun waitForResult(start: String) = rule.waitUntil(10_000) {
        // Nothing on screen changes, so the delay before the evaluation has to be passed here.
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        vm().result?.headline?.startsWith(start) == true
    }

    private fun history() = rule.runOnUiThread<List<HistoryEntry>> { vm().history.toList() }

    @Test
    fun aDefinitionIsRecordedOnReturningAndReplacedByItsConversion() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        rule.waitUntil(10_000) { history() == listOf(HistoryEntry("3 ft", "", "0.9144 m")) }
        wantField().performTextInput("cm")
        rule.waitUntil(10_000) { history() == listOf(HistoryEntry("3 ft", "cm", "91.44 cm")) }
        // Another "You want" is another conversion.
        wantField().performTextReplacement("in")
        rule.waitUntil(10_000) { history().size == 2 }
        assertEquals(HistoryEntry("3 ft", "in", "36 in"), history().first())

        // Returning with an error records nothing, not even the last valid result while typing.
        wantField().open()
        wantField().editor.performTextReplacement("mm")
        waitForResult("914.4 mm")
        wantField().editor.performTextInput("^2")
        back()
        rule.waitUntilAtLeastOneExists(hasText("Conformability error: m vs m^2"), 10_000)
        assertEquals(2, history().size)
    }

    @Test
    fun clearingYouWantOnTheMainScreenShowsAndRecordsTheDefinition() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        fun clearWant() = rule.onAllNodes(hasContentDescription("Clear"))[1].performClick()
        val conversion = HistoryEntry("3 ft", "cm", "91.44 cm")
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntil(10_000) { history() == listOf(conversion) }
        clearWant()
        rule.waitUntil(10_000) { history() == listOf(HistoryEntry("3 ft", "", "0.9144 m"), conversion) }
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        waitGone("91.44 cm")

        // `_` in "You have" still means what it did in the conversion.
        haveField().performTextReplacement("2 _")
        wantField().performTextInput("in")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "in", "72 in") }
        clearWant()
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "", "1.8288 m") }
    }

    @Test
    fun swappingAndTappingAVariableOnTheMainScreenRecordTheNewQuery() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        val conversion = HistoryEntry("3 ft", "cm", "91.44 cm")
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntil(10_000) { history() == listOf(conversion) }
        rule.onNode(hasContentDescription("Swap")).performClick()
        rule.waitUntil(10_000) { history().size == 2 }
        val swapped = HistoryEntry("cm", "3 ft", "0.010936133 * 3 ft")
        assertEquals(listOf(swapped, conversion), history())

        // `_` is now 0.01 m. Tapped into "You have", it makes a new query.
        rule.waitUntilAtLeastOneExists(previousChip("0.01 m"), 10_000)
        wantField().performTextReplacement("")
        haveField().performTextReplacement("2")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2", "", "2") }
        rule.onNode(chip("_")).performClick()
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "", "4") }
    }

    /** The units take a moment to load, and a query can be finished before that. */
    @Test
    fun aQueryFinishedWhileLoadingIsRecordedOnceLoaded() {
        rule.runOnUiThread {
            vm().onHaveChange("3 ft")
            vm().onWantChange("cm")
            vm().freeze()
        }
        rule.waitUntil(10_000) { history() == listOf(HistoryEntry("3 ft", "cm", "91.44 cm")) }
    }

    /** Recording changes `_`, but not for the "You have" that was recorded with it. */
    @Test
    fun thePreviousResultStaysTheSameWhileYouWantIsFilledIn() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)
        haveField().performTextReplacement("2 _")
        rule.waitUntilAtLeastOneExists(previousChip("1.8288 m"), 10_000)
        wantField().performTextInput("in")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "in", "72 in") }
        wantField().performTextReplacement("ft")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "ft", "6 ft") }
        assertEquals(listOf("ft", "in", ""), history().map { it.want })
        rule.waitUntilAtLeastOneExists(previousChip("1.8288 m"), 10_000)
        // Typed anew, it starts from the latest result.
        haveField().performTextReplacement("")
        haveField().performTextReplacement("2 _")
        rule.waitUntilAtLeastOneExists(previousChip("3.6576 m"), 10_000)
    }

    @Test
    fun buttonsSitMidwayBetweenTheFields() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        val swap = rule.onNode(hasContentDescription("Swap")).fetchSemanticsNode().boundsInRoot
        val above = swap.top - haveField().fetchSemanticsNode().boundsInRoot.bottom
        val below = wantField().fetchSemanticsNode().boundsInRoot.top - swap.bottom
        assertEquals(above, below, 1.5f) // pixels, for rounding
    }

    @Test
    fun clearBothEmptiesBothFieldsAndRecordsTheQueryOnce() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        val clearBoth = rule.onNode(hasContentDescription("Clear both fields"))
        val swapBefore = rule.onNode(hasContentDescription("Swap")).fetchSemanticsNode().boundsInRoot
        clearBoth.assertDoesNotExist()
        haveField().performTextInput("3 ft")
        clearBoth.assertDoesNotExist() // the field's own button is enough
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        assertEquals(swapBefore, rule.onNode(hasContentDescription("Swap")).fetchSemanticsNode().boundsInRoot)
        rule.onRoot().captureRoboImage("screenshots/19_clear_both.png")

        // Holding it shows its name and clears nothing.
        clearBoth.performTouchInput { longClick() }
        rule.waitUntilAtLeastOneExists(hasText("Clear both fields"), 10_000)
        assertEquals("3 ft", vm().have)

        clearBoth.performClick()
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)
        assertEquals("", vm().have)
        assertEquals("", vm().want)
        // Stays on the main screen, with neither field open for typing.
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        haveField().button.assertExists()
        wantField().button.assertExists()
        clearBoth.assertDoesNotExist()
        waitGone("91.44 cm")
        assertEquals(listOf("3 ft" to "cm"), vm().history.map { it.have to it.want })

        // "You want" was edited last, but a new query starts in "You have".
        rule.onNode(previousChip("0.9144 m")).performClick()
        rule.waitForIdle()
        assertEquals("_", vm().have)
        assertEquals("", vm().want)
    }

    @Test
    fun historyAndPreviousResultSurviveARestart() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        wantField().performImeAction()
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)

        restart()
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)
        haveField().performTextReplacement("_")
        wantField().performTextReplacement("in")
        rule.waitUntilAtLeastOneExists(hasText("36 in"), 10_000)
    }

    @Test
    fun variablesAreSavedFromTheResultAndInsertedByTapping() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        // Typing GNU units' assignment explains the save button instead.
        haveField().performTextInput("_x = 3 ft")
        rule.waitUntilAtLeastOneExists(hasText("To define a variable", substring = true), 10_000)

        haveField().performTextReplacement("632.8 nm")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        rule.onNode(hasContentDescription("Save as variable")).performClick()
        rule.onNode(hasText("Name")).performTextInput("lam2")
        rule.waitUntilAtLeastOneExists(hasText("Invalid variable name: _lam2"), 10_000)
        rule.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
        rule.onNode(hasSetTextAction() and hasText("lam2")).performTextReplacement("lambda")
        rule.waitUntilAtLeastOneExists(hasText("_lambda = 632.8 nm"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/19_save_variable.png")
        rule.onNode(hasText("Save") and hasClickAction()).assertIsEnabled().performClick()
        rule.waitUntilAtLeastOneExists(chip("_lambda"), 10_000)

        // Tapping a chip inserts the name at the cursor of the field being typed in.
        haveField().performTextReplacement("c /")
        rule.onNode(chip("_lambda")).performClick()
        rule.waitUntilAtLeastOneExists(shows("c / _lambda"), 10_000)
        wantField().performTextReplacement("THz")
        rule.waitUntilAtLeastOneExists(hasText("473.75546 THz"), 10_000)

        // A conversion saves "You have", ignoring "You want": _nu is c / _lambda, kept as text.
        rule.onNode(hasContentDescription("Save as variable")).performClick()
        rule.onNode(hasText("Name")).performTextInput("nu")
        rule.onNode(hasText("Save") and hasClickAction()).performClick()
        rule.waitUntilAtLeastOneExists(chip("_nu"), 10_000)

        // Redefining _lambda asks to replace it, and _nu follows.
        haveField().performTextReplacement("454.6 nm")
        wantField().performTextReplacement("")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        rule.onNode(hasContentDescription("Save as variable")).performClick()
        rule.onNode(hasText("Name")).performTextInput("lambda")
        rule.waitUntilAtLeastOneExists(hasText("Replaces _lambda = 632.8 nm"), 10_000)
        rule.onNode(hasText("Replace") and hasClickAction()).performClick()
        haveField().performTextReplacement("_nu")
        wantField().performTextReplacement("THz")
        rule.waitUntilAtLeastOneExists(hasText("659.46427 THz"), 10_000)

        // The sheet lists every variable, most recent first, and inserts one when tapped.
        rule.onNode(hasContentDescription("Variables")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("_lambda = 454.6 nm"), 10_000)
        val lambda = rule.onNode(hasText("_lambda = 454.6 nm")).fetchSemanticsNode().boundsInRoot
        val nu = rule.onNode(hasText("_nu = c / _lambda")).fetchSemanticsNode().boundsInRoot
        assertTrue(lambda.top < nu.top)
        rule.onNode(hasText("_lambda = 454.6 nm")).performClick()
        waitGone("_lambda = 454.6 nm")
        rule.onNode(shows("THz _lambda")).assertExists()

        // Variables are kept across restarts.
        restart()
        rule.waitUntilAtLeastOneExists(chip("_nu"), 10_000)

        // Holding a chip shows its value, and Delete makes it unknown again.
        haveField().performTextReplacement("_nu")
        wantField().performTextReplacement("THz")
        rule.waitUntilAtLeastOneExists(hasText("659.46427 THz"), 10_000)
        rule.onNode(chip("_nu")).performTouchInput { longClick() }
        rule.waitUntilAtLeastOneExists(hasText("_nu = c / _lambda"), 10_000)
        rule.onNode(hasText("Delete") and hasClickAction()).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Unknown unit '_nu'", substring = true), 10_000)
        rule.onNode(chip("_nu")).assertDoesNotExist()

        // Swipe in the sheet deletes too; Clear all empties it after confirming.
        rule.onNode(hasContentDescription("Variables")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("_lambda = 454.6 nm"), 10_000)
        rule.onNode(hasText("Clear all")).performClick()
        confirmClearAll()
        rule.waitUntilAtLeastOneExists(hasText("No variables yet", substring = true), 10_000)
    }

    @Test
    fun eachUnitSystemKeepsItsOwnHistoryAndVariables() {
        fun switchTo(system: UnitSystem) {
            rule.runOnUiThread { vm().settings.updateUnitSystem(system) }
            waitReady(system)
        }
        fun assertRecords(history: List<HistoryEntry>, variables: List<Variable>) = rule.runOnUiThread {
            assertEquals(history, vm().history.toList())
            assertEquals(variables, vm().variables.toList())
        }
        fun save(name: String, expression: String) {
            rule.runOnUiThread { vm().saveVariable(name, expression) }
            rule.waitUntilAtLeastOneExists(chip(name), 10_000)
        }
        waitReady(UnitSystem.DEFAULT)
        haveField().performTextInput("3 ft")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        save("_len", "3 ft")
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000) // saving recorded the query
        val siHistory = listOf(HistoryEntry("3 ft", "", "0.9144 m"))
        val siVariables = listOf(Variable("_len", "3 ft"))
        assertRecords(siHistory, siVariables)

        // Another system starts empty, and `_len` isn't defined there.
        switchTo(UnitSystem.GAUSSIAN)
        assertRecords(emptyList(), emptyList())
        rule.onNode(chip("_len")).assertDoesNotExist()
        rule.onNode(previousChip("0.9144 m")).assertDoesNotExist()

        // The query still in the fields is recorded here too, with this system's result.
        rule.waitUntilAtLeastOneExists(hasText("91.44 sqrt_cm^2"), 10_000)
        save("_len", "5 cm")
        rule.waitUntilAtLeastOneExists(previousChip("91.44 sqrt_cm^2"), 10_000)
        val gaussHistory = listOf(HistoryEntry("3 ft", "", "91.44 sqrt_cm^2"))
        val gaussVariables = listOf(Variable("_len", "5 cm"))
        assertRecords(gaussHistory, gaussVariables)

        // Passing through a system records nothing in it.
        switchTo(UnitSystem.PLANCK)
        rule.waitUntil(10_000) { vm().result != null }
        assertRecords(emptyList(), emptyList())

        // Back in SI everything is as it was, and the engine uses SI's `_` and `_len`.
        switchTo(UnitSystem.DEFAULT)
        assertRecords(siHistory, siVariables)
        rule.waitUntilAtLeastOneExists(previousChip("0.9144 m"), 10_000)
        haveField().performTextReplacement("_len + _")
        wantField().performTextReplacement("ft")
        rule.waitUntilAtLeastOneExists(hasText("6 ft"), 10_000)

        // Clearing one system's records leaves the other's, also after a restart.
        rule.runOnUiThread { vm().clearFields() }
        rule.waitUntil(10_000) { vm().history.size == 2 }
        rule.runOnUiThread { vm().clearHistory(); vm().clearVariables() }
        rule.waitForIdle()
        switchTo(UnitSystem.GAUSSIAN)
        restart()
        waitReady(UnitSystem.GAUSSIAN)
        assertRecords(gaussHistory, gaussVariables)
        rule.waitUntilAtLeastOneExists(previousChip("91.44 sqrt_cm^2"), 10_000)
        switchTo(UnitSystem.DEFAULT)
        assertRecords(emptyList(), emptyList())
    }

    /** A query recorded just before the switch goes to the system it was made in. */
    @Test
    fun switchingRightAfterRecordingKeepsTheQueryInItsSystem() {
        waitReady(UnitSystem.DEFAULT)
        haveField().performTextInput("3 ft")
        rule.runOnUiThread {
            vm().freeze()
            vm().settings.updateUnitSystem(UnitSystem.GAUSSIAN)
        }
        waitReady(UnitSystem.GAUSSIAN)
        rule.runOnUiThread { assertEquals(emptyList<HistoryEntry>(), vm().history.toList()) }
        rule.runOnUiThread { vm().settings.updateUnitSystem(UnitSystem.DEFAULT) }
        waitReady(UnitSystem.DEFAULT)
        rule.runOnUiThread { assertEquals(listOf(HistoryEntry("3 ft", "", "0.9144 m")), vm().history.toList()) }
    }

    private fun waitReady(system: UnitSystem) =
        rule.waitUntil(10_000) { (vm().status as? DatabaseStatus.Ready)?.system == system }

    /** Waits for the open page's field to hold exactly [text]. */
    private fun waitForEditor(text: String) = rule.waitUntilAtLeastOneExists(
        SemanticsMatcher("field holds '$text'") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text }, 10_000,
    )

    private fun suggestion(name: String, definition: String) = hasText(name) and hasText(definition) and hasClickAction()

    @Test
    fun listsCompatibleUnitsForYouWant() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        // Next goes straight on to "You want", which lists everything that fits, everyday units first.
        haveField().open()
        haveField().editor.performTextInput("3 ft")
        haveField().editor.performImeAction()
        rule.waitUntilAtLeastOneExists(hasText("Compatible with 3 ft (595)"), 10_000)
        rule.onNode(suggestion("km", "kilo- m")).assertExists()
        val place = wantField().editor.fetchSemanticsNode().boundsInRoot
        rule.onRoot().captureRoboImage("screenshots/20_compatible_units.png")

        // Typing searches: names that fit come first, also those only containing the text.
        wantField().editor.performTextInput("yar")
        rule.waitUntilAtLeastOneExists(suggestion("irishyard", "3 irishfeet"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/21_compatible_first.png")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(suggestion("yarncut", "300 yard/pound"))
        val other = rule.onNode(hasText("Other units")).fetchSemanticsNode().boundsInRoot
        val yarn = rule.onNode(suggestion("yarncut", "300 yard/pound")).fetchSemanticsNode().boundsInRoot
        assertTrue(other.bottom <= yarn.top)
        assertEquals(place, wantField().editor.fetchSemanticsNode().boundsInRoot) // nothing moves
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(suggestion("yard", "3 ft"))

        // Picking a unit puts it in the field, and the page stays open. The space
        // after it ends the word, so the list clears.
        rule.onNode(suggestion("yard", "3 ft")).performClick()
        waitForEditor("yard ")
        waitForResult("1 yard")
        waitGone("3 irishfeet")
        rule.onNode(hasText("Compatible with", substring = true)).assertDoesNotExist()
        rule.onRoot().captureRoboImage("screenshots/23_picked.png")

        // Back drops the space, so on returning the list is there to pick another.
        back()
        rule.onNode(shows("yard")).assertExists()
        wantField().open()
        rule.waitUntilAtLeastOneExists(suggestion("irishyard", "3 irishfeet"), 10_000)
        rule.onNode(suggestion("irishyard", "3 irishfeet")).performClick()
        waitForEditor("irishyard ")
        wantField().editor.assertIsFocused()

        // Enter closes it.
        wantField().editor.performImeAction()
        rule.waitUntilAtLeastOneExists(shows("irishyard"), 10_000)
        rule.runOnUiThread { assertEquals("irishyard", vm().history.first().want) }

        // Within an expression a name need not fit "You have" by itself.
        wantField().open()
        wantField().editor.performTextReplacement("m/ye")
        rule.waitUntilAtLeastOneExists(suggestion("year", "tropicalyear"), 10_000)
        rule.onNode(hasText("Compatible with 3 ft")).assertDoesNotExist()
        rule.onNode(suggestion("year", "tropicalyear")).performClick()
        waitForEditor("m/year ")

        // System Back returns too, keeping the text.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntilAtLeastOneExists(shows("m/year"), 10_000)

        // Without a valid "You have" nothing is known to fit.
        wantField().performTextReplacement("")
        haveField().performTextReplacement("3 ft +")
        rule.waitUntilAtLeastOneExists(hasText("Parse error", substring = true), 10_000)
        wantField().open()
        rule.waitForIdle()
        rule.onNode(hasText("Compatible with", substring = true)).assertDoesNotExist()
    }

    /** Variables can be put into an expression without leaving the page. */
    @Test
    fun insertsVariablesWhileTyping() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.runOnUiThread { vm().saveVariable("_lambda", "632.8 nm") }
        rule.waitUntilAtLeastOneExists(chip("_lambda"), 10_000)
        haveField().open()
        haveField().editor.performTextInput("c / ")
        rule.onNode(chip("_lambda")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("c / _lambda"), 10_000)
        waitForResult("4.737554")
        rule.onRoot().captureRoboImage("screenshots/22_have_page.png")
    }

    @Test
    fun digitsSettingChangesResultsAndPersists() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.010936133) cm"), 10_000)

        rule.onNode(hasContentDescription("Settings")).performClick()
        // "Reset to 8" is always there, disabled at the default, so the layout never shifts.
        val reset = rule.onNode(hasText("Reset to 8"))
        reset.assertIsNotEnabled()
        reset.performScrollTo()
        rule.onRoot().captureRoboImage("screenshots/08a_digits_default.png")
        val sliderBefore = rule.onNode(hasContentDescription("Significant digits")).fetchSemanticsNode().boundsInRoot
        rule.onNode(hasContentDescription("Significant digits")).performSemanticsAction(SemanticsActions.SetProgress) { it(4f) }
        reset.assertIsEnabled()
        assertEquals(sliderBefore, rule.onNode(hasContentDescription("Significant digits")).fetchSemanticsNode().boundsInRoot)
        rule.waitUntilAtLeastOneExists(hasText("π = 3.142    1/3 = 0.3333"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/08_settings.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // Same as units -d 4 -v '3 ft' cm
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.01094) cm"), 10_000)
        rule.onAllNodes(hasText("91.44 cm")).onFirst().assertExists()
        assertEquals(4, AppSettings(rule.activity).digits)

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasContentDescription("Significant digits")).performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        rule.waitUntilAtLeastOneExists(hasText("15 (max)"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.0109361329833771) cm"), 10_000)
        assertEquals(15, AppSettings(rule.activity).digits)
    }

    @Test
    fun resultStyleSettingChangesResultsAndCopy() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.010936133) cm"), 10_000)

        // Full without the reciprocal line (units -1 -v).
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Show reciprocal line")).performScrollTo().performClick()
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("(1 / 0.010936133) cm")).fetchSemanticsNodes().isEmpty() }
        rule.onAllNodes(hasText("91.44 cm")).onFirst().assertExists()

        // Number only (units -t): just the number, and copy gives just the number.
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Number only")).performScrollTo().performClick()
        rule.onRoot().captureRoboImage("screenshots/09_result_style.png")
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("91.44"), 10_000)
        rule.onNode(hasContentDescription("Copy")).performClick()
        val clip = rule.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
        assertEquals("91.44", clip.getItemAt(0).text.toString())

        // Terse mode is strict: no reciprocal conversions, as with units -t.
        haveField().performTextReplacement("Hz")
        wantField().performTextReplacement("s")
        rule.waitUntilAtLeastOneExists(hasText("Conformability error: 1 / s vs s"), 10_000)

        val saved = AppSettings(rule.activity)
        assertEquals(ResultStyle.NUMBER_ONLY, saved.resultStyle)
        assertEquals(false, saved.showReciprocal)
    }

    @Test
    fun unitSystemSettingReloadsTheDatabase() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("statcoulomb")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        rule.onNode(hasText("Gaussian units")).assertDoesNotExist()

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("International System of Units (default)")).assertExists() // description of the selection
        rule.onNode(hasText("Unit system") and hasText("SI")).performClick() // opens the dropdown
        rule.waitUntilAtLeastOneExists(hasText("Gaussian") and hasClickAction(), 10_000)
        rule.onNode(hasText("CGS-Gaussian", substring = true)).assertDoesNotExist() // menu rows show names only
        rule.onRoot().captureRoboImage("screenshots/13_unit_system_menu.png")
        rule.onNode(hasText("Gaussian") and hasClickAction()).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Unit system") and hasText("Gaussian"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()

        // Same as units -u gaussian statcoulomb
        rule.waitUntilAtLeastOneExists(hasText("1 sqrt_cm^3 sqrt_g / s"), 10_000)
        rule.onNode(hasText("Gaussian units")).assertExists()
        // On its own line above "You have", not squeezed in next to "Compatible units".
        val banner = rule.onNode(hasText("Gaussian units")).fetchSemanticsNode().boundsInRoot
        val have = haveField().fetchSemanticsNode().boundsInRoot
        assertTrue(banner.bottom <= have.top)
        // The banner shows just the system's name.
        rule.onNode(hasText("CGS-Gaussian", substring = true)).assertDoesNotExist()
        rule.onRoot().captureRoboImage("screenshots/10_gaussian.png")
        assertEquals(UnitSystem.GAUSSIAN, AppSettings(rule.activity).unitSystem)

        // The chip opens Settings; back to SI.
        rule.onNode(hasText("Gaussian units")).performClick()
        rule.onNode(hasText("Unit system") and hasText("Gaussian")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("SI") and hasClickAction() and !hasText("Unit system"), 10_000)
        rule.onNode(hasText("SI") and hasClickAction() and !hasText("Unit system")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Unit system") and hasText("SI"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("3.335641e-10 A s"), 10_000)
        rule.onNode(hasText("Gaussian units")).assertDoesNotExist()
    }

    @Test
    fun onlineDataUpdatesFromSettings() {
        val rates = """{"result":"success","time_last_update_unix":1766448001,"time_next_update_unix":4102444800,
               "base_code":"USD","rates":{"USD":1,"AED":4,"EUR":0.85,"GBP":0.75}}"""
        val spot = "https://services.packetizer.com/spotprices/?f=json"
        val btc = "https://services.packetizer.com/btc/?f=json"
        try {
            CpiRepository.post = { _, _ -> throw java.io.IOException("offline") }
            rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
            haveField().performTextInput("10 US$")
            wantField().performTextInput("uaedirham")
            rule.waitUntilAtLeastOneExists(hasText("36.725 uaedirham"), 10_000)

            rule.onNode(hasContentDescription("Settings")).performClick()
            rule.onNode(hasText("Online data")).performScrollTo()
            // The bundled data, each item with its date.
            rule.onNode(hasText("Currency exchange rates")).assertExists()
            rule.onNode(hasText("From exchangerate-api.com (USD base), Feb 18, 2024")).assertExists()
            rule.onNode(hasText("Commodity prices")).assertExists()
            rule.onNode(hasText("Bitcoin, gold, silver and platinum, Feb 18, 2024")).assertExists()
            rule.onNode(hasText("Inflation")).assertExists()
            rule.onNode(hasText("US consumer price index, Feb 18, 2024, through January 2024")).assertExists()

            // Offline: everything fails on its own line, and the bundled data stays.
            CurrencyRepository.fetch = { throw java.io.IOException("offline") }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Could not update: offline. Using the data above.")).fetchSemanticsNodes().size == 3 }

            // Rates fail, prices succeed: with no saved rates, prices can't be written yet.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    spot -> """{"gold":"2650.40","silver":"30.12","platinum":"1001.50"}"""
                    btc -> """{"usd":"98765.43"}"""
                    else -> throw java.io.IOException("HTTP 503")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Could not update: HTTP 503. Using the data above."), 10_000)
            rule.onNode(hasText("needs the exchange rates to be downloaded once", substring = true)).assertExists()

            // Everything works.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    "https://open.er-api.com/v6/latest/USD" -> rates
                    spot -> """{"date":"2025-12-22","gold":"2650.40","silver":"30.12","platinum":"1001.50"}"""
                    btc -> """{"usd":"98765.43"}"""
                    else -> error("unexpected $url")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Updated.")).fetchSemanticsNodes().size == 2 }
            rule.waitUntilAtLeastOneExists(hasText("From exchangerate-api.com (USD base), Dec 23, 2025"), 10_000)
            val today = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).format(java.time.LocalDate.now())
            rule.onNode(hasText("Bitcoin, gold, silver and platinum, $today")).assertExists()
            rule.onNode(hasText("Update all")).performScrollTo()
            rule.onRoot().captureRoboImage("screenshots/11_currency.png")

            // The rates server's next update is in the future: rates aren't downloaded again,
            // prices are. Bitcoin failing keeps its previous price.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    spot -> """{"gold":"2700","silver":"31","platinum":"1010"}"""
                    btc -> throw java.io.IOException("HTTP 404")
                    else -> error("should not download $url")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Already the latest. The server updates once a day", substring = true), 10_000)
            rule.onNode(hasText("Partly updated (HTTP 404); the rest kept their previous prices.")).assertExists()

            rule.activity.onBackPressedDispatcher.onBackPressed()
            rule.waitUntilAtLeastOneExists(hasText("40 uaedirham"), 10_000)
            // Gold from the last update, bitcoin from the one before.
            haveField().performTextReplacement("1 troyounce goldprice")
            wantField().performTextReplacement("US$")
            rule.waitUntilAtLeastOneExists(hasText("2700 US$", substring = true), 10_000)
            haveField().performTextReplacement("1 bitcoin")
            rule.waitUntilAtLeastOneExists(hasText("98765.43 US$", substring = true), 10_000)
        } finally {
            CurrencyRepository.fetch = { error("no network in tests") }
            CpiRepository.post = { _, _ -> error("no network in tests") }
        }
    }

    @Test
    fun consumerPriceIndexUpdatesFromSettings() {
        val thisYear = java.time.LocalDate.now().year
        val requests = mutableListOf<String>()
        try {
            CurrencyRepository.fetch = { throw java.io.IOException("offline") }
            // A made-up index: one January value per year, rising 3 a year from 10 in 1913.
            CpiRepository.post = { url, body ->
                assertEquals("https://api.bls.gov/publicAPI/v2/timeseries/data/", url)
                requests += body
                val start = Regex(""""startyear": "(\d+)"""").find(body)!!.groupValues[1].toInt()
                val end = Regex(""""endyear": "(\d+)"""").find(body)!!.groupValues[1].toInt()
                val data = (end downTo start).joinToString(",") { y ->
                    """{"year":"$y","period":"M01","periodName":"January","value":"${10 + 3 * (y - 1913)}.5","footnotes":[{}]}"""
                }
                """{"status":"REQUEST_SUCCEEDED","responseTime":50,"message":[],"Results":{"series":[{"seriesID":"CUUR0000SA0","data":[$data]}]}}"""
            }
            rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
            rule.onNode(hasContentDescription("Settings")).performClick()
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Updated."), 10_000)
            rule.waitUntilAtLeastOneExists(hasText("through January $thisYear", substring = true), 10_000)
            assertEquals(CpiUpdater.windows(thisYear).size, requests.size)

            // Pressed again: BLS publishes monthly, so no new download.
            CpiRepository.post = { _, _ -> error("should not download again") }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("The BLS publishes monthly", substring = true), 10_000)

            rule.activity.onBackPressedDispatcher.onBackPressed()
            haveField().performTextInput("USinflation_since(1913+1/12)")
            // January this year over January 1913: (10 + 3 (thisYear - 1913) + 0.5) / 10.5
            val expected = (10 + 3 * (thisYear - 1913) + 0.5) / 10.5
            rule.waitUntilAtLeastOneExists(hasText(String.format(java.util.Locale.ROOT, "%.8g", expected).trimEnd('0').trimEnd('.'), substring = true), 10_000)
        } finally {
            CurrencyRepository.fetch = { error("no network in tests") }
            CpiRepository.post = { _, _ -> error("no network in tests") }
        }
    }

    @Test
    fun suggestsNamesWhileTypingAndReplacesOnlyTheWord() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        haveField().editor.performTextInput("3 fortn")
        rule.waitUntilAtLeastOneExists(suggestion("fortnight", "14 day"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/12_suggestions.png")
        rule.onNode(suggestion("fortnight", "14 day")).performClick()
        waitForEditor("3 fortnight ")
        back()
        rule.onNode(shows("3 fortnight")).assertExists()

        // Prefixes and functions are suggested too, with their kind.
        wantField().open()
        val want = wantField().editor
        want.performTextInput("kilo")
        rule.waitUntilAtLeastOneExists(hasText("kilo-") and hasText("prefix"), 10_000)
        rule.onNode(hasText("kilo-") and hasText("prefix")).performClick()
        want.performTextInput("sec")
        rule.waitUntilAtLeastOneExists(hasText("kilosecond") and hasClickAction(), 10_000)
        rule.onNode(hasText("kilosecond") and hasClickAction()).performClick()
        waitForEditor("kilosecond ")
        back()
        rule.waitUntilAtLeastOneExists(hasText("3628.8 kilosecond"), 10_000)
    }

    @Test
    fun suggestionsWorkInsideExpressions() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        // After an operator, and for a number written against a unit: "2lbf" completes "lbf".
        haveField().open()
        haveField().editor.performTextInput("ft*2lb")
        rule.waitUntilAtLeastOneExists(suggestion("lbf", "lb force"), 10_000)
        rule.onNode(suggestion("lbf", "lb force")).performClick()
        waitForEditor("ft*2lbf ")
        // Typing goes on right after the name.
        haveField().editor.performTextInput("*f")
        rule.waitUntilAtLeastOneExists(suggestion("ft", "foot"), 10_000)
        rule.onNode(suggestion("ft", "foot")).performClick()
        waitForEditor("ft*2lbf *ft ")
    }

    /**
     * A keyboard keeps the word being typed as unfinished ("composing") text, and hands it back
     * later. That must not undo the pick, neither while typing goes on nor when the page closes.
     */
    @Test
    fun pickingAUnitReplacesTheWordTheKeyboardIsComposing() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        for (field in listOf(haveField(), wantField())) {
            field.open()
            val keyboard = keyboard()
            rule.runOnUiThread { keyboard.setComposingText("jou", 1) }
            rule.waitUntilAtLeastOneExists(suggestion("joule", "N m"), 10_000)
            rule.onNode(suggestion("joule", "N m")).performClick()
            rule.runOnUiThread { keyboard.finishComposingText() }
            rule.waitForIdle()
            waitForEditor("joule ")
            // Typing on adds to the picked name, and Back keeps it all.
            val restarted = keyboard()
            rule.runOnUiThread { restarted.commitText("*", 1); restarted.setComposingText("se", 1) }
            waitForEditor("joule *se")
            rule.waitUntilAtLeastOneExists(hasText("sec") and hasClickAction() and !hasSetTextAction(), 10_000)
            rule.onNode(hasText("sec") and hasClickAction() and !hasSetTextAction()).performClick()
            back()
            rule.runOnUiThread { restarted.finishComposingText() }
            rule.waitForIdle()
            rule.onNode(hasContentDescription("${field.label}: joule *sec")).assertExists()
        }
    }

    /** The connection an on-screen keyboard would type through. */
    private fun keyboard(): android.view.inputmethod.InputConnection {
        fun find(v: android.view.View): android.view.inputmethod.InputConnection? =
            v.onCreateInputConnection(android.view.inputmethod.EditorInfo())
                ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        return rule.runOnUiThread<android.view.inputmethod.InputConnection?> { find(rule.activity.window.decorView) }!!
    }

    /** A recorded query's result is kept, not worked out again, but only while it is on screen. */
    @Test
    fun resultFollowsTheFieldsAfterRecording() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        haveField().performTextReplacement("")
        waitGone("91.44 cm")
        haveField().performTextInput("3 ft")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        haveField().performTextReplacement("6 ft")
        rule.waitUntilAtLeastOneExists(hasText("182.88 cm"), 10_000)
        haveField().performTextReplacement("3 ft")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
    }

    /** Swapping isn't typing: it exchanges the fields and opens nothing (#27). */
    @Test
    fun swapDoesNotOpenSuggestions() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.onNode(hasContentDescription("Swap")).performClick()
        rule.waitUntilAtLeastOneExists(hasContentDescription("You have: cm"), 10_000)
        rule.onNode(hasContentDescription("You want: 3 ft")).assertExists()
        rule.onNode(suggestion("ft", "foot")).assertDoesNotExist()
        rule.onNode(hasContentDescription("Back")).assertDoesNotExist()
    }
}
