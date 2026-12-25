package us.stiffler.smoot

import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import us.stiffler.smoot.core.CpiUpdater
import us.stiffler.smoot.core.NumberFormat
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
        val button get() = rule.onNode(
            (hasContentDescription(label) or hasContentDescription("$label: ", substring = true)) and hasClickAction() and !hasSetTextAction(),
        )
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
        waitForPrevious("0.9144 m")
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
        rule.waitUntilAtLeastOneExists(hasText("Definition"), 10_000)
        rule.onAllNodes(hasText("1 kg m / s^2")).onFirst().assertExists() // result card and live row
        rule.onRoot().captureRoboImage("screenshots/03_definition.png")

        haveField().performTextReplacement("3 kg")
        wantField().performTextReplacement("m")
        rule.waitUntilAtLeastOneExists(hasText("kg vs m"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/04_conformability.png")

        haveField().performTextReplacement("furlong")
        wantField().performTextReplacement("")
        wantField().open()
        rule.waitUntilAtLeastOneExists(hasText("Compatible with furlong (631)"), 10_000)
        wantField().editor.performTextInput("parsec")
        rule.waitUntilAtLeastOneExists(suggestion("parsec", "au / tan(arcsec)"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/06_compatible_units.png")
        rule.onNode(suggestion("parsec", "au / tan(arcsec)")).performClick()
        back()
        rule.waitUntilAtLeastOneExists(hasText("6.5194109e-15 parsec", substring = true), 10_000)

        // An error takes the place of the result, without moving the fields.
        val haveBefore = haveField().fetchSemanticsNode().boundsInRoot
        val wantBefore = wantField().fetchSemanticsNode().boundsInRoot
        haveField().performTextReplacement("3 ft +")
        rule.waitUntilAtLeastOneExists(hasText("Parse error (at character 6)"), 10_000)
        assertEquals(haveBefore, haveField().fetchSemanticsNode().boundsInRoot)
        assertEquals(wantBefore, wantField().fetchSemanticsNode().boundsInRoot)
        rule.onNode(hasText("Error in “You have”")).assertExists()
        rule.onNode(hasContentDescription("Copy")).assertDoesNotExist()
        rule.onNode(hasText("Error in '", substring = true)).assertDoesNotExist()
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

    /** Fills in sample history and variables, and captures the main screen, the chips and the history. */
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
            rule.waitUntil(10_000) { vm().variables.any { it.name == name } }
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
        rule.onRoot().captureRoboImage("screenshots/15_main_with_variables.png")

        // The chips are on the fields' pages. Holding one shows its value.
        haveField().open()
        haveField().editor.performTextReplacement("")
        rule.waitUntilAtLeastOneExists(chip("_lambda"), 10_000)
        rule.onNode(chip("_lambda")).performTouchInput { longClick() }
        rule.waitUntilAtLeastOneExists(hasText("_lambda = 632.8 nm"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/16_chips.png")
        rule.onNode(chip("_lambda")).performTouchInput { click(androidx.compose.ui.geometry.Offset(5f, 5f)) }
        rule.waitForIdle()
        back()

        rule.onNode(hasContentDescription("History")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("1 mile → ft;in"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/18_history_sheet.png")
        // The result is below its query, so each has the row's whole width.
        val query = rule.onNode(hasText("1|2 gallon / 2 in → circlearea"), useUnmergedTree = true).fetchSemanticsNode()
        val result = rule.onNode(hasText("0.10890173 m", substring = true), useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(result.boundsInRoot.top >= query.boundsInRoot.bottom)
        assertEquals(query.boundsInRoot.left, result.boundsInRoot.left)
    }

    /** Waits until `_` stands for [value]. The main screen doesn't show it. */
    private fun waitForPrevious(value: String) = rule.waitUntil(10_000) { vm().previousValue == value }

    /** The `_` chip on a field's page, showing the value it stands for. */
    private fun previousChip(value: String) = hasText("_") and hasText(value) and hasClickAction()

    private fun chip(name: String) = hasText(name) and hasClickAction() and !hasSetTextAction()

    private fun confirmClearAll() {
        rule.waitUntilAtLeastOneExists(hasText("Clear all", substring = true) and hasText("?", substring = true), 10_000)
        rule.onNode(hasText("Clear all") and hasClickAction()).performClick()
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
        waitForPrevious("0.9144 m")
        rule.onNode(hasText("Variables")).assertDoesNotExist() // the main screen has only their button
        // _ is that query's "You have" value, as in GNU units.
        rule.onNode(hasContentDescription("Clear “You want”")).performClick()
        haveField().performTextReplacement("2 _")
        wantField().performTextReplacement("in")
        rule.waitUntilAtLeastOneExists(hasText("72 in"), 10_000)
        // Leaving the page recorded the query; Done on it unchanged records nothing more.
        wantField().performImeAction()
        waitForPrevious("1.8288 m")
        wantField().performImeAction()
        rule.waitForIdle()

        // After a function conversion _ is the result, 23.888889, not tempF(75) (checked with GNU units 2.27).
        haveField().performTextReplacement("tempF(75)")
        wantField().performTextReplacement("tempC")
        rule.waitUntilAtLeastOneExists(hasText("tempC(23.888889)"), 10_000)
        wantField().performImeAction()
        waitForPrevious("23.888889")
        // Holding its chip on a field's page shows the query it came from.
        haveField().open()
        haveField().editor.performTextReplacement("")
        rule.onNode(previousChip("23.888889")).performTouchInput { longClick() }
        rule.waitUntilAtLeastOneExists(hasText("_ = 23.888889"), 10_000)
        rule.onNode(hasText("tempF(75) → tempC")).assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntilAtLeastOneExists(hasContentDescription("Swap"), 10_000)
        haveField().performTextReplacement("2 in")
        wantField().performTextReplacement("cm")
        rule.waitUntilAtLeastOneExists(hasText("5.08 cm"), 10_000)
        wantField().performImeAction()
        waitForPrevious("0.0508 m")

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
        rule.onNode(hasContentDescription("Clear all")).performClick()
        confirmClearAll()
        rule.waitUntilAtLeastOneExists(hasText("No history yet", substring = true), 10_000)
        assertEquals(null, vm().previousValue) // clearing the history clears _ too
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
        rule.waitUntilAtLeastOneExists(hasText("m vs m^2"), 10_000)
        assertEquals(2, history().size)
    }

    @Test
    fun clearingYouWantOnTheMainScreenShowsAndRecordsTheDefinition() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        fun clearWant() = rule.onNode(hasContentDescription("Clear “You want”")).performClick()
        val conversion = HistoryEntry("3 ft", "cm", "91.44 cm")
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntil(10_000) { history() == listOf(conversion) }
        clearWant()
        rule.waitUntil(10_000) { history() == listOf(HistoryEntry("3 ft", "", "0.9144 m"), conversion) }
        rule.waitUntilAtLeastOneExists(hasText("Definition"), 10_000)
        waitGone("91.44 cm")

        // `_` in "You have" still means what it did in the conversion.
        haveField().performTextReplacement("2 _")
        wantField().performTextInput("in")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "in", "72 in") }
        clearWant()
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "", "1.8288 m") }
    }

    @Test
    fun swappingRecordsTheNewQuery() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        val conversion = HistoryEntry("3 ft", "cm", "91.44 cm")
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntil(10_000) { history() == listOf(conversion) }
        rule.onNode(hasContentDescription("Swap")).performClick()
        rule.waitUntil(10_000) { history().size == 2 }
        val swapped = HistoryEntry("cm", "3 ft", "0.010936133 * 3 ft")
        assertEquals(listOf(swapped, conversion), history())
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
        waitForPrevious("0.9144 m")
        haveField().performTextReplacement("2 _")
        waitForPrevious("1.8288 m")
        wantField().performTextInput("in")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "in", "72 in") }
        wantField().performTextReplacement("ft")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("2 _", "ft", "6 ft") }
        assertEquals(listOf("ft", "in", ""), history().map { it.want })
        waitForPrevious("1.8288 m")
        // Typed anew, it starts from the latest result.
        haveField().performTextReplacement("")
        haveField().performTextReplacement("2 _")
        waitForPrevious("3.6576 m")
    }

    /** The same through a variable, which otherwise follows the latest result. */
    @Test
    fun aVariableCanUseThePreviousResult() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        waitForPrevious("0.9144 m")
        rule.runOnUiThread { vm().saveVariable("_p", "2 _") }
        rule.waitUntil(10_000) { vm().variables.isNotEmpty() }
        haveField().performTextReplacement("_p")
        waitForPrevious("1.8288 m")
        wantField().performTextInput("in")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("_p", "in", "72 in") }
        waitForPrevious("1.8288 m")
        haveField().performTextReplacement("5 m")
        rule.waitUntil(10_000) { history().first().have == "5 m" }
        haveField().performTextReplacement("_p")
        wantField().performTextReplacement("m")
        rule.waitUntil(10_000) { history().first() == HistoryEntry("_p", "m", "10 m") }
    }

    /** Every error is readable in full on the entry pages, and none moves the list below it. */
    @Test
    fun errorsWrapInTheRoomKeptForThem() = checkErrorsWrap("41_error_wraps")

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi")
    fun errorsWrapInTheRoomKeptForThemOnASmallPhone() = checkErrorsWrap("42_error_wraps_small")

    /** Where the list of units starts, on an entry page. */
    private fun listTop() = rule.onNode(hasScrollToNodeAction()).fetchSemanticsNode().boundsInRoot.top

    private fun checkErrorsWrap(screenshot: String) {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        val before = listTop()
        for ((text, error) in listOf(
            "3 ft +" to "Parse error (at character 6)",
            "1 meter + 1 s" to "Invalid sum or difference of non-conformable units (at character 13)",
            "meter23" to "Unit name ends with a digit other than 0 or 1 without preceding '_'",
            "2^m + 1" to "Exponent not dimensionless",
        )) {
            haveField().editor.performTextReplacement(text)
            rule.waitUntilAtLeastOneExists(hasText(error, substring = true), 10_000)
            assertEquals(text, before, listTop())
            if (error.startsWith("Invalid")) rule.onRoot().captureRoboImage("screenshots/$screenshot.png")
        }
        back()
        haveField().performTextReplacement("newton meter / ampere second")
        wantField().open()
        wantField().editor.performTextReplacement("kg / mol candela")
        rule.waitUntilAtLeastOneExists(hasText("Conformability error: kg m^2 / A s^3 vs kg / cd mol"), 10_000)
        assertEquals(before, listTop())
    }

    /** Large text needs more than two lines: they are added, not cut off. */
    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 2f)
    fun errorsAreNotCutOffInLargeText() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        haveField().editor.performTextReplacement("1 meter") // the hint in an empty field wraps too
        rule.waitForIdle()
        val before = listTop()
        haveField().editor.performTextReplacement("1 meter + 1 s")
        rule.waitUntilAtLeastOneExists(hasText("(at character 13)", substring = true), 10_000)
        rule.onRoot().captureRoboImage("screenshots/43_error_large_text.png")
        assertTrue(listTop() > before)
        back()
        rule.onRoot().captureRoboImage("screenshots/44_error_large_text_main.png")
    }

    /** A function that doesn't fit reads like any other mismatch. */
    @Test
    fun mismatchWithAFunctionLooksLikeOthers() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 m")
        wantField().open()
        wantField().editor.performTextInput("tempF")
        val message = "Conformability error: m vs K"
        rule.waitUntilAtLeastOneExists(hasText(message), 10_000)
        back()
        rule.waitUntilAtLeastOneExists(hasText("m vs K"), 10_000)
        rule.onNode(hasText("Conformability error")).assertExists()
        rule.onRoot().captureRoboImage("screenshots/45_function_mismatch.png")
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
        waitForPrevious("0.9144 m")
        assertEquals("", vm().have)
        assertEquals("", vm().want)
        // Stays on the main screen, with neither field open for typing.
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        haveField().button.assertExists()
        wantField().button.assertExists()
        clearBoth.assertDoesNotExist()
        waitGone("91.44 cm")
        assertEquals(listOf("3 ft" to "cm"), vm().history.map { it.have to it.want })
    }

    @Test
    fun historyAndPreviousResultSurviveARestart() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        wantField().performImeAction()
        waitForPrevious("0.9144 m")

        restart()
        waitForPrevious("0.9144 m")
        haveField().performTextReplacement("_")
        wantField().performTextReplacement("in")
        rule.waitUntilAtLeastOneExists(hasText("36 in"), 10_000)
    }

    private fun openVariables() {
        rule.onNode(hasContentDescription("Variables")).performClick()
        rule.waitUntilAtLeastOneExists(hasContentDescription("New variable"), 10_000)
    }

    private fun closeVariables() {
        rule.onNode(hasContentDescription("Close sheet")).performClick()
        rule.waitUntilDoesNotExist(hasContentDescription("New variable"), 10_000)
    }

    private val nameField get() = rule.onNode(hasSetTextAction() and hasText("Name"))
    private val valueField get() = rule.onNode(hasSetTextAction() and hasContentDescription("Value"))

    /** Opens the page of the value in the form, which shows [current]. */
    private fun openValue(current: String = "") {
        rule.onNode(hasContentDescription(if (current.isEmpty()) "Value" else "Value: $current") and hasClickAction()).performClick()
        valueField.assertIsFocused()
    }

    /** From the page of the value to the form. */
    private fun closeValue() {
        valueField.performImeAction()
        rule.waitUntilAtLeastOneExists(hasContentDescription("Cancel"), 10_000)
    }
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun variable(name: String, value: String) = hasText(name) and hasText(value) and hasClickAction()

    /** Saving waits until both fields have been checked. */
    private fun save(button: String = "Save") {
        rule.waitUntilAtLeastOneExists(hasText(button) and hasClickAction() and isEnabled(), 10_000)
        button(button).performClick()
        rule.waitUntilAtLeastOneExists(hasContentDescription("New variable"), 10_000)
    }

    @Test
    fun variablesAreAddedEditedAndDeletedInTheirPanel() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        // Typing GNU units' assignment explains where to go instead.
        haveField().performTextInput("_x = 3 ft")
        rule.waitUntilAtLeastOneExists(hasText("To define a variable", substring = true), 10_000)
        haveField().performTextReplacement("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntil(10_000) { history().firstOrNull()?.want == "cm" }
        val before = history()

        openVariables()
        rule.waitUntilAtLeastOneExists(hasText("No variables yet", substring = true), 10_000)
        rule.onAllNodes(isRoot()).onLast().captureRoboImage("screenshots/17a_no_variables.png")
        rule.onNode(hasContentDescription("New variable")).performClick()
        nameField.assertIsFocused()
        nameField.performTextInput("lam2")
        rule.waitUntilAtLeastOneExists(hasText("Invalid variable name: _lam2"), 10_000)
        nameField.performTextReplacement("lambda")
        nameField.performImeAction()
        valueField.assertIsFocused()
        closeValue()
        button("Save").assertIsNotEnabled()
        openValue()
        valueField.performTextInput("632.8 nn")
        rule.waitUntilAtLeastOneExists(hasText("Unknown unit", substring = true), 10_000)
        closeValue()
        rule.waitUntilAtLeastOneExists(hasText("Unknown unit", substring = true), 10_000)
        button("Save").assertIsNotEnabled()
        openValue("632.8 nn")
        // Units are listed as on the entry pages.
        valueField.performTextReplacement("632.8 nanom")
        rule.waitUntilAtLeastOneExists(hasText("nanometer") and hasClickAction(), 10_000)
        rule.onRoot().captureRoboImage("screenshots/19_new_variable.png")
        rule.onNode(hasText("nanometer") and hasClickAction() and !hasSetTextAction()).performClick()
        waitForEditor("632.8 nanometer")
        closeValue()
        rule.onRoot().captureRoboImage("screenshots/19a_new_variable_form.png")
        save()
        rule.onNode(variable("_lambda", "632.8 nanometer")).assertExists()

        // A value can use other variables.
        rule.onNode(hasContentDescription("New variable")).performClick()
        nameField.performTextInput("nu")
        nameField.performImeAction()
        valueField.performTextInput("c / lam")
        rule.waitUntilAtLeastOneExists(variable("_lambda", "632.8 nanometer"), 10_000)
        rule.onNode(variable("_lambda", "632.8 nanometer")).performClick()
        waitForEditor("c / _lambda")
        closeValue()
        save()
        rule.waitUntilAtLeastOneExists(variable("_nu", "c / _lambda"), 10_000)
        rule.onAllNodes(isRoot()).onLast().captureRoboImage("screenshots/17_variables.png")

        // Tapping one edits its value, and the variables that use it follow.
        rule.onNode(variable("_lambda", "632.8 nanometer")).performClick()
        rule.waitUntilAtLeastOneExists(hasContentDescription("Cancel"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/18a_edit_variable.png")
        nameField.assertDoesNotExist() // shown, but it can't be typed in
        openValue("632.8 nanometer")
        rule.onNode(chip("_lambda")).assertDoesNotExist() // it can't use itself
        for (loop in listOf("2 _lambda", "c / _nu")) {
            valueField.performTextReplacement(loop)
            rule.waitUntilAtLeastOneExists(hasText("Circular unit definition"), 10_000)
            closeValue()
            button("Save").assertIsNotEnabled()
            openValue(loop)
            valueField.performTextReplacement("454.6 nm")
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Circular unit definition").fetchSemanticsNodes().isEmpty() }
        }
        closeValue()
        save()
        rule.onNode(variable("_lambda", "454.6 nm")).assertExists()

        // Adding one with a name already in use says so.
        rule.onNode(hasContentDescription("New variable")).performClick()
        nameField.performTextInput("nu")
        rule.waitUntilAtLeastOneExists(hasText("Replaces _nu = c / _lambda"), 10_000)
        button("Replace").assertIsNotEnabled()
        // Closing changes nothing.
        rule.onNode(hasContentDescription("Cancel")).performClick()
        rule.waitUntilAtLeastOneExists(variable("_nu", "c / _lambda"), 10_000)

        // None of this touched the query or the history.
        closeVariables()
        assertEquals(before, history())
        rule.onNode(shows("3 ft")).assertExists()
        rule.onNode(shows("cm")).assertExists()

        haveField().performTextReplacement("_nu")
        wantField().performTextReplacement("THz")
        rule.waitUntilAtLeastOneExists(hasText("659.46427 THz"), 10_000)

        // Variables are kept across restarts. Deleting one makes it unknown.
        restart()
        rule.waitUntilAtLeastOneExists(hasText("659.46427 THz"), 10_000)
        openVariables()
        rule.onNode(variable("_nu", "c / _lambda")).performTouchInput { swipeLeft() }
        rule.waitUntil(10_000) { rule.onAllNodes(variable("_nu", "c / _lambda")).fetchSemanticsNodes().isEmpty() }
        closeVariables()
        rule.waitUntilAtLeastOneExists(hasText("Unknown unit '_nu'", substring = true), 10_000)

        // So does the button in the editor. Clear all empties the list after confirming.
        rule.runOnUiThread { vm().saveVariable("_a", "1 m"); vm().saveVariable("_b", "2 m") }
        openVariables()
        rule.waitUntilAtLeastOneExists(variable("_a", "1 m"), 10_000)
        rule.onNode(variable("_a", "1 m")).performClick()
        rule.onNode(hasContentDescription("Delete")).performClick()
        rule.waitUntilAtLeastOneExists(variable("_b", "2 m"), 10_000)
        assertEquals(listOf("_b", "_lambda"), vm().variables.map { it.name })
        rule.onNode(hasContentDescription("Clear all")).performClick()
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
            rule.waitUntil(10_000) { vm().variables.firstOrNull() == Variable(name, expression) }
        }
        waitReady(UnitSystem.DEFAULT)
        haveField().performTextInput("3 ft")
        rule.waitUntilAtLeastOneExists(hasText("Definition"), 10_000)
        save("_len", "3 ft")
        waitForPrevious("0.9144 m")
        val siHistory = listOf(HistoryEntry("3 ft", "", "0.9144 m"))
        val siVariables = listOf(Variable("_len", "3 ft"))
        assertRecords(siHistory, siVariables)

        // Another system starts empty, and `_len` isn't defined there.
        switchTo(UnitSystem.GAUSSIAN)
        assertRecords(emptyList(), emptyList())
        assertEquals(null, vm().previousValue)

        // The query still in the fields can be recorded here too, with this system's result.
        rule.waitUntilAtLeastOneExists(hasText("91.44 sqrt_cm^2"), 10_000)
        save("_len", "5 cm")
        rule.runOnUiThread { vm().freeze() }
        waitForPrevious("91.44 sqrt_cm^2")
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
        waitForPrevious("0.9144 m")
        haveField().performTextReplacement("_len + _")
        wantField().performTextReplacement("ft")
        rule.waitUntilAtLeastOneExists(hasText("6 ft"), 10_000)

        // Clearing one system's records leaves the other's, also after a restart.
        rule.runOnUiThread { vm().clearFields() }
        // The definition is recorded first; the conversion that replaces it must be in before clearing.
        rule.waitUntil(10_000) { vm().history.toList() == listOf(HistoryEntry("_len + _", "ft", "6 ft")) + siHistory }
        rule.runOnUiThread { vm().clearHistory(); vm().clearVariables() }
        rule.waitForIdle()
        switchTo(UnitSystem.GAUSSIAN)
        restart()
        waitReady(UnitSystem.GAUSSIAN)
        assertRecords(gaussHistory, gaussVariables)
        waitForPrevious("91.44 sqrt_cm^2")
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
        rule.waitUntilAtLeastOneExists(hasText("Compatible with 3 ft (631)"), 10_000)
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

        // Picking a unit puts it in the field, and the page stays open. The name
        // is finished, so the list clears.
        rule.onNode(suggestion("yard", "3 ft")).performClick()
        waitForEditor("yard")
        waitForResult("1 yard")
        waitGone("3 irishfeet")
        rule.onNode(hasText("Compatible with", substring = true)).assertDoesNotExist()
        rule.onRoot().captureRoboImage("screenshots/23_picked.png")

        // On returning after Back, the list is there to pick another.
        back()
        rule.onNode(shows("yard")).assertExists()
        wantField().open()
        rule.waitUntilAtLeastOneExists(suggestion("irishyard", "3 irishfeet"), 10_000)
        rule.onNode(suggestion("irishyard", "3 irishfeet")).performClick()
        waitForEditor("irishyard")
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
        waitForEditor("m/year")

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

    /** A built-in function comes with parentheses, and typing the closing one doesn't double it. */
    @Test
    fun insertsBuiltInFunctionsWithParentheses() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        haveField().editor.performTextInput("sqr")
        rule.waitUntilAtLeastOneExists(suggestion("sqrt", "square root"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/46_builtin_function.png")
        rule.onNode(suggestion("sqrt", "square root")).performClick()
        waitForEditor("sqrt()")
        haveField().editor.performTextInput("9 m^2")
        waitForEditor("sqrt(9 m^2)")
        haveField().editor.performTextInput(")")
        haveField().editor.performTextInput(" + 1 m")
        waitForEditor("sqrt(9 m^2) + 1 m")
    }

    /** Variables can be put into an expression without leaving the page. */
    @Test
    fun insertsVariablesWhileTyping() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.runOnUiThread { vm().saveVariable("_lambda", "632.8 nm") }
        haveField().open()
        haveField().editor.performTextInput("c / ")
        rule.waitUntilAtLeastOneExists(chip("_lambda"), 10_000)
        rule.onNode(chip("_lambda")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("c / _lambda"), 10_000)
        waitForResult("4.737554")
        rule.onRoot().captureRoboImage("screenshots/22_have_page.png")

        // While typing, a variable is listed with the units, with or without its underscore.
        for (typed in listOf("lam", "_l")) {
            haveField().editor.performTextReplacement("c / $typed")
            rule.waitUntilAtLeastOneExists(variable("_lambda", "632.8 nm"), 10_000)
            rule.onRoot().captureRoboImage("screenshots/22_variable_typed_$typed.png")
            rule.onNode(variable("_lambda", "632.8 nm")).performClick()
            waitForEditor("c / _lambda")
        }
        // Only the start of the name counts, so that units aren't pushed down.
        haveField().editor.performTextReplacement("bda")
        rule.waitUntilAtLeastOneExists(hasText("lambda") and hasClickAction() and !hasSetTextAction(), 10_000)
        rule.onNode(variable("_lambda", "632.8 nm")).assertDoesNotExist()

        haveField().editor.performTextReplacement("3 ft")
        back()
        wantField().open()
        rule.waitUntilAtLeastOneExists(hasText("Compatible with 3 ft", substring = true), 10_000)
        rule.onNode(chip("_lambda") and !hasText("variable")).assertExists()
        // Being a length, it is also among the compatible units, with its value.
        rule.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Compatible with", substring = true)))
            .performScrollToNode(variable("_lambda", "632.8 nm") and hasText("variable"))
        rule.onNode(hasScrollToNodeAction() and hasAnyDescendant(variable("_lambda", "632.8 nm"))).performScrollToIndex(0)
        rule.onRoot().captureRoboImage("screenshots/22_want_page.png")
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
        rule.waitUntilAtLeastOneExists(hasText("123456.789 → 1.235e+05"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/08_settings.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // Same as units -d 4 -v '3 ft' cm
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.01094) cm"), 10_000)
        rule.onAllNodes(hasText("91.44 cm")).onFirst().assertExists()
        assertEquals(4, AppSettings(rule.activity).digits)

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasContentDescription("Significant digits")).performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        rule.waitUntilAtLeastOneExists(hasText("15 significant digits (max)"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.0109361329833771) cm"), 10_000)
        assertEquals(15, AppSettings(rule.activity).digits)
    }

    /** Picks a number format on the Settings screen, which must be open. */
    private fun chooseFormat(name: String) {
        rule.onNode(hasText("Format") and hasClickAction()).performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText(name) and hasClickAction() and !hasText("Format"), 10_000)
        rule.onNode(hasText(name) and hasClickAction() and !hasText("Format")).performClick()
        rule.waitForIdle()
    }

    @Test
    fun numberFormatSettingChangesResultsAndPersists() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("1234567.891 m")
        wantField().performTextInput("ft")
        rule.waitUntilAtLeastOneExists(hasText("4050419.6 ft"), 10_000)

        fun check(format: String, sample: String, result: String, inverse: String) {
            rule.onNode(hasContentDescription("Settings")).performClick()
            chooseFormat(format)
            rule.onNode(hasText("0.000012345678 → $sample")).performScrollTo()
            rule.onRoot().captureRoboImage("screenshots/08_format_${format.lowercase()}.png")
            rule.onNode(hasContentDescription("Back")).performClick()
            rule.waitUntilAtLeastOneExists(hasText("(1 / $inverse) ft"), 10_000)
            rule.onAllNodes(hasText(result)).onFirst().assertExists()
        }
        // Same as units -v with -e and with -o %.3f.
        check("Scientific", "1.2345678e-05", "4.0504196e+06 ft", "2.4688800e-07")
        check("Engineering", "12.345678e-06", "4.0504196e+06 ft", "246.88800e-09")
        check("Fixed", "0.000", "4050419.590 ft", "0.000")

        // Fixed has a precision of its own, in decimal places, so Float gets its digits back.
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("3 decimal places")).assertExists()
        rule.onNode(hasContentDescription("Decimal places")).performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        rule.waitUntilAtLeastOneExists(hasText("0 decimal places"), 10_000)
        rule.onNode(hasText("123456.789 → 123457")).assertExists()
        AppSettings(rule.activity).let {
            assertEquals(NumberFormat.FIXED, it.numberFormat)
            assertEquals(0, it.decimals)
            assertEquals(8, it.digits)
        }
        chooseFormat("Float")
        rule.onNode(hasText("8 significant digits")).assertExists()
        rule.onNode(hasContentDescription("Back")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("4050419.6 ft"), 10_000)
    }

    @Test
    fun roundListsSettingRoundsOnlyUnitLists() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("170 cm")
        wantField().performTextInput("ft;in")
        rule.waitUntilAtLeastOneExists(hasText("5 ft + 6.9291339 in"), 10_000)

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Round unit lists")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/24_round_lists.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // Same as units -r -v '170 cm' 'ft;in', with the note on its own line and left out of the copy.
        rule.waitUntilAtLeastOneExists(hasText("Rounded up to nearest in"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/25_rounded_list.png")
        rule.onNode(hasContentDescription("Copy")).performClick()
        val clip = rule.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
        assertEquals("5 ft + 7 in", clip.getItemAt(0).text.toString())
        assertTrue(AppSettings(rule.activity).roundLists)

        // A plain conversion keeps its decimals.
        wantField().performTextReplacement("in")
        rule.waitUntilAtLeastOneExists(hasText("66.929134 in"), 10_000)
    }

    @Test
    fun fractionsCanBeKeptAsWritten() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("1.75 cup")
        wantField().performTextInput("1|2 cup;1|4 cup")
        rule.waitUntilAtLeastOneExists(hasText("3|2 cup + 1|4 cup"), 10_000)

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Keep fractions as written")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/27_fractions.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // Same as units -S -v '1.75 cup' '1|2 cup;1|4 cup'
        rule.waitUntilAtLeastOneExists(hasText("3 * 1|2 cup + 1|4 cup"), 10_000)
        assertTrue(AppSettings(rule.activity).showFactor)
    }

    @Test
    fun everyResultSaysItsType() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        fun check(have: String, want: String, type: String, result: String, vararg below: String) {
            haveField().performTextReplacement(have)
            wantField().performTextReplacement(want)
            rule.waitUntilAtLeastOneExists(hasText(result), 10_000)
            // From top to bottom: type, result, inverse, notes.
            val parts = listOf(type, result, *below).map { rule.onAllNodesWithText(it).onLast().fetchSemanticsNode().boundsInRoot.top }
            assertEquals(parts.sorted(), parts)
            rule.onRoot().captureRoboImage("screenshots/40_type_${type.lowercase().replace(' ', '_')}.png")
        }
        check("3 ft", "cm", "Conversion", "91.44 cm", "(1 / 0.010936133) cm")
        check("30 miles/gallon", "liters/100 km", "Reciprocal conversion", "7.8404861 liters/100 km", "(1 / 0.12754311) liters/100 km")
        check("300 K", "tempF", "Nonlinear conversion", "tempF(80.33)")
        // A function on the other side is an ordinary conversion, as in GNU units.
        check("tempF(75)", "K", "Conversion", "297.03889 K", "(1 / 0.0033665626) K")
        check("1e17 ft + 1 in", "ft;in", "Unit list", "1e+17 ft", "At 15-digit precision limit")
        check("newton", "", "Definition", "1 kg m / s^2", "kg m / s^2")
    }

    @Test
    fun resultStyleSettingChangesResultsAndCopy() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.010936133) cm"), 10_000)

        // Full without the inverse (units -1 -v).
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Show inverse")).performScrollTo().performClick()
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

        // A reciprocal conversion says that it is one, as with units --compact -1.
        haveField().performTextReplacement("20 mph")
        wantField().performTextReplacement("sec/mile")
        rule.waitUntilAtLeastOneExists(hasText("180"), 10_000)
        rule.onNode(hasText("Reciprocal conversion")).assertExists()

        val saved = AppSettings(rule.activity)
        assertEquals(ResultStyle.NUMBER_ONLY, saved.resultStyle)
        assertEquals(false, saved.showInverse)
    }

    @Test
    fun reciprocalConversionsCanBeTurnedOff() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("20 mph")
        wantField().performTextInput("sec/mile")
        rule.waitUntilAtLeastOneExists(hasText("180 sec/mile"), 10_000)

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Reciprocal conversions")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/28_reciprocal.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // As with units -s, in either style. Ordinary conversions still show their inverse.
        rule.waitUntilAtLeastOneExists(hasText("m / s vs s / m"), 10_000)
        rule.runOnUiThread { vm().settings.updateResultStyle(ResultStyle.NUMBER_ONLY) }
        rule.waitForIdle()
        rule.waitUntilAtLeastOneExists(hasText("m / s vs s / m"), 10_000)
        rule.runOnUiThread { vm().settings.updateResultStyle(ResultStyle.FULL) }
        haveField().performTextReplacement("3 ft")
        wantField().performTextReplacement("cm")
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.010936133) cm"), 10_000)
        assertEquals(false, AppSettings(rule.activity).reciprocal)
    }

    @Test
    fun englishUnitsSettingKeepsHistoryAndVariables() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.runOnUiThread { vm().saveVariable("_tank", "10 gallon") }
        haveField().performTextInput("_tank")
        wantField().performTextInput("liter")
        rule.waitUntilAtLeastOneExists(hasText("37.854118 liter"), 10_000)
        val history = vm().history.toList()
        assertTrue(history.isNotEmpty())
        val previous = vm().previousValue

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Follows the phone’s region: now US", substring = true)).performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasText("British") and hasClickAction(), 10_000)
        rule.onNode(hasText("British") and hasClickAction()).performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/26_english_units.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // The variable is kept as text, so it now holds British gallons. What is recorded stays as it was.
        rule.waitUntilAtLeastOneExists(hasText("45.4609 liter"), 10_000)
        assertEquals(history, vm().history.toList())
        assertEquals(previous, vm().previousValue)
        assertEquals(listOf(Variable("_tank", "10 gallon")), vm().variables)
        assertEquals(EnglishUnits.BRITISH, AppSettings(rule.activity).englishUnits)
    }

    @Test
    fun automaticEnglishUnitsFollowThePhonesRegion() {
        val s = AppSettings(rule.activity)
        assertEquals(EnglishUnits.AUTOMATIC, s.englishUnits)
        for ((country, expected) in listOf("GB" to EnglishUnits.BRITISH, "US" to EnglishUnits.US, "AU" to EnglishUnits.US)) {
            s.phoneCountry = country
            assertEquals(expected, s.effectiveEnglish)
        }
        s.updateEnglishUnits(EnglishUnits.US)
        s.phoneCountry = "GB"
        assertEquals(EnglishUnits.US, s.effectiveEnglish)
    }

    @Test
    fun unitSystemSettingReloadsTheDatabase() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("statcoulomb")
        rule.waitUntilAtLeastOneExists(hasText("Definition"), 10_000)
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
        val crypto = us.stiffler.smoot.core.CurrencyUpdater.CRYPTO_URL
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
            rule.onNode(hasText("From exchangerate-api.com (USD base), Apr 1, 2026")).assertExists()
            rule.onNode(hasText("Cryptocurrency prices")).assertExists()
            rule.onNode(hasText("Bitcoin, ethereum and others, Apr 1, 2026")).assertExists()
            rule.onNode(hasText("Precious metal prices")).assertExists()
            rule.onNode(hasText("Gold, silver and platinum, Apr 1, 2026")).assertExists()
            rule.onNode(hasText("Inflation")).assertExists()
            rule.onNode(hasText("US consumer price index, Mar 28, 2026, through February 2026")).assertExists()

            // Offline: everything fails on its own line, and the bundled data stays.
            CurrencyRepository.fetch = { throw java.io.IOException("offline") }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Could not update: offline. Using the data above.")).fetchSemanticsNodes().size == 4 }

            // Only the rates fail: the others are saved.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    spot -> """{"gold":"2650.40","silver":"30.12","platinum":"1001.50"}"""
                    crypto -> """[{"name":"Bitcoin","symbol":"btc","current_price":98765.43,"market_cap":1961234567890}]"""
                    else -> throw java.io.IOException("HTTP 503")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Could not update: HTTP 503. Using the data above."), 10_000)
            assertEquals(2, rule.onAllNodes(hasText("Updated.")).fetchSemanticsNodes().size)

            // Everything works.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    "https://open.er-api.com/v6/latest/USD" -> rates
                    spot -> """{"date":"2025-12-22","gold":"2650.40","silver":"30.12","platinum":"1001.50"}"""
                    crypto -> """[{"name":"Bitcoin","symbol":"btc","current_price":98765.43,"market_cap":1961234567890}]"""
                    else -> error("unexpected $url")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Updated.")).fetchSemanticsNodes().size == 3 }
            rule.waitUntilAtLeastOneExists(hasText("From exchangerate-api.com (USD base), Dec 23, 2025"), 10_000)
            val today = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).format(java.time.LocalDate.now())
            rule.onNode(hasText("Gold, silver and platinum, $today")).assertExists()
            rule.onNode(hasText("Bitcoin, ethereum and others, $today")).assertExists()
            rule.onNode(hasText("Update all")).performScrollTo()
            rule.onRoot().captureRoboImage("screenshots/11_currency.png")

            // The rates server's next update is in the future: rates aren't downloaded again,
            // prices are. Bitcoin failing keeps its previous price.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    spot -> """{"gold":"2700","silver":"31","platinum":"1010"}"""
                    crypto -> throw java.io.IOException("HTTP 404")
                    else -> error("should not download $url")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Already the latest. The server updates once a day", substring = true), 10_000)
            rule.onNode(hasText("Could not update: HTTP 404. Using the data above.")).assertExists()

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

    /** What a version before GNU units 2.26 left behind: prices at the end of currency.units. */
    @Test
    fun pricesDownloadedByAnEarlierVersionAreKept() {
        val dir = rule.activity.filesDir
        val bundled = us.stiffler.smoot.core.Database.bundledFile("currency.units")!!
        fun old() = java.io.File(dir, "currency.units").writeText(
            bundled + "bitcoin   90000 US$ # From services.packetizer.com/btc\n\n\n# Precious metals prices from Packetizer\n\n" +
                "silverprice        29 US$/troyounce\ngoldprice          2600 US$/troyounce\nplatinumprice      990 US$/troyounce\n",
        )
        // Rates only: the prices came with the old app, and the new app's are newer.
        old()
        assertEquals(setOf("currency.units"), CurrencyRepository(rule.activity).downloadedFiles().keys)
        old()
        rule.activity.getSharedPreferences("currency", 0).edit().putLong("prices_date", java.time.LocalDate.of(2026, 12, 20).toEpochDay()).commit()
        val files = CurrencyRepository(rule.activity).downloadedFiles()
        assertEquals(setOf("currency.units", "crypto.units", "metal_prices.units"), files.keys)
        assertTrue("on 2026-12-20" in files.getValue("metal_prices.units"))
        val units = us.stiffler.smoot.core.Units(us.stiffler.smoot.core.Database.loadBundled(overrides = files), verbose = 0, oneLine = true)
        assertEquals("90000", units.convert("bitcoin", "US$").text)
        assertEquals("2600", units.convert("goldprice", "US$/troyounce").text)
    }

    /** `:=` in GNU units. */
    @Test
    fun aVariableCanKeepItsCurrentValue() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.runOnUiThread { vm().saveVariable("_a", "3 ft") }
        openVariables()
        rule.onNode(hasContentDescription("New variable")).performClick()
        rule.onNode(hasText("Name")).performTextInput("b")
        openValue()
        valueField.performTextInput("2 ft")
        closeValue()
        rule.onNode(hasText("Keep the current value")).assertDoesNotExist()
        openValue("2 ft")
        valueField.performTextReplacement("2 _a")
        closeValue()
        rule.waitUntilAtLeastOneExists(hasText("Keep the current value"), 10_000)
        rule.onNode(hasText("Keep the current value")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Save") and isEnabled(), 10_000)
        rule.onRoot().captureRoboImage("screenshots/20_keep_value.png")
        rule.onNode(hasText("Save")).performClick()
        rule.waitUntilAtLeastOneExists(variable("_b", "1.8288 m"), 10_000)

        // A variable can't use itself, but it can take a value worked out from its own.
        rule.onNode(variable("_b", "1.8288 m")).performClick()
        openValue("1.8288 m")
        valueField.performTextReplacement("2 _b")
        closeValue()
        rule.waitUntilAtLeastOneExists(hasText("Circular unit definition"), 10_000)
        rule.onNode(hasText("Save")).assertIsNotEnabled()
        rule.onNode(hasText("Keep the current value")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Save") and isEnabled(), 10_000)
        rule.onNode(hasText("Save")).performClick()
        rule.waitUntilAtLeastOneExists(variable("_b", "3.6576 m"), 10_000)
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
        waitForEditor("3 fortnight")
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
        waitForEditor("kilosecond")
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
        waitForEditor("ft*2lbf")
        // Typing goes on right after the name.
        haveField().editor.performTextInput("*f")
        rule.waitUntilAtLeastOneExists(suggestion("ft", "foot"), 10_000)
        rule.onNode(suggestion("ft", "foot")).performClick()
        waitForEditor("ft*2lbf*ft")
    }

    /** After a picked unit a space is added only once another name follows, and the list stays clear until then. */
    @Test
    fun addsASpaceAfterAPickedUnitOnlyBeforeAnotherName() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.runOnUiThread { vm().saveVariable("_lambda", "632.8 nm") }
        haveField().open()
        val editor = haveField().editor
        fun pickFoot() {
            editor.performTextReplacement("")
            editor.performTextInput("foo")
            rule.waitUntilAtLeastOneExists(suggestion("foot", "12 inch"), 10_000)
            rule.onNode(suggestion("foot", "12 inch")).performClick()
            waitForEditor("foot")
            waitGone("12 inch")
        }
        for ((typed, text) in listOf("^2" to "foot^2", "2" to "foot2", "/s" to "foot/s", ")" to "foot)", " s" to "foot s", "p" to "foot p")) {
            pickFoot()
            editor.performTextInput(typed)
            waitForEditor(text)
        }
        // The new name gets its own suggestions. Deleting the added space joins the two.
        rule.waitUntilAtLeastOneExists(suggestion("pound", "0.45359237 kg"), 10_000)
        editor.performTextReplacement("foot ")
        editor.performTextReplacement("foot")
        rule.waitUntilAtLeastOneExists(suggestion("foot", "12 inch"), 10_000)
        editor.performTextInput("s")
        waitForEditor("foots")

        // Changing the name, or going back into it, lists units again.
        pickFoot()
        editor.performTextInputSelection(TextRange(2))
        rule.waitUntilAtLeastOneExists(suggestion("foot", "12 inch"), 10_000)
        pickFoot()
        editor.performTextReplacement("foo")
        rule.waitUntilAtLeastOneExists(suggestion("foot", "12 inch"), 10_000)

        // A variable can follow right away, and is finished too.
        pickFoot()
        rule.onNode(chip("_lambda")).performClick()
        waitForEditor("foot _lambda")
        editor.performTextInput("m")
        waitForEditor("foot _lambda m")
    }

    /** A function comes with parentheses for its input. Backspace right away leaves its name alone (#73). */
    @Test
    fun aPickedFunctionGetsParenthesesThatBackspaceRemoves() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        val tempF = hasText("tempF") and hasText("function") and hasClickAction()
        fun pickTempF(typed: String = "temp") {
            rule.waitUntilAtLeastOneExists(tempF, 10_000)
            rule.onNode(tempF).performClick()
            waitForEditor(typed.removeSuffix("temp") + "tempF()")
        }
        fun backspace(times: Int = 1) {
            val keyboard = keyboard()
            rule.runOnUiThread { repeat(times) { keyboard.deleteSurroundingText(1, 0) } }
        }
        haveField().open()
        val have = haveField().editor
        have.performTextInput("temp")
        pickTempF()
        have.performTextInput("75")
        waitForEditor("tempF(75)")
        // With an input there, backspace is as usual, until the parentheses are empty again.
        backspace()
        waitForEditor("tempF(7)")
        backspace()
        waitForEditor("tempF()")
        backspace()
        waitForEditor("tempF")
        waitGone("function")
        // The name is like any picked one: it can be changed, and another name gets a space.
        have.performTextInput("m")
        waitForEditor("tempF m")
        // Inside a longer expression, only the parentheses go.
        have.performTextReplacement("2 temp")
        pickTempF("2 temp")
        backspace()
        waitForEditor("2 tempF")
        // Holding backspace goes on into the name, also when faster than the screen is redrawn.
        have.performTextReplacement("temp")
        pickTempF()
        backspace(times = 3)
        waitForEditor("tem")

        have.performTextReplacement("300 K")
        back()
        wantField().open()
        wantField().editor.performTextInput("temp")
        pickTempF()
        backspace()
        waitForEditor("tempF")
        back()
        rule.waitUntilAtLeastOneExists(hasText("tempF(80.33)"), 10_000)
    }

    /** Typing `(` adds `)`, which typing `)` steps over, however fast the keys come. */
    @Test
    fun aTypedParenthesisIsClosed() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        val have = haveField().editor
        for (c in "2 (3 ft") have.performTextInput(c.toString())
        waitForEditor("2 (3 ft)")
        for (c in ") + (") have.performTextInput(c.toString())
        waitForEditor("2 (3 ft) + ()")
        have.performTextReplacement("")
        fun fast(keys: String) {
            val keyboard = keyboard()
            rule.runOnUiThread { for (c in keys) if (c == '<') keyboard.deleteSurroundingText(1, 0) else keyboard.commitText(c.toString(), 1) }
        }
        for ((keys, text) in listOf("2 (3 ft) + 1 yd" to "2 (3 ft) + 1 yd", "((2 ft" to "((2 ft))", "ft (<" to "ft ", "ft (2<<m" to "ft m")) {
            fast(keys)
            waitForEditor(text)
            have.performTextReplacement("")
        }
        // Enclosing what is there: nothing is added.
        have.performTextInput("3 ft")
        have.performTextInputSelection(TextRange(0))
        have.performTextInput("(")
        waitForEditor("(3 ft")
    }

    /** Letters that come faster than the screen is redrawn all end up after the added space. */
    @Test
    fun fastTypingAfterAPickedUnitKeepsEveryLetter() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().open()
        haveField().editor.performTextInput("foo")
        rule.waitUntilAtLeastOneExists(suggestion("foot", "12 inch"), 10_000)
        rule.onNode(suggestion("foot", "12 inch")).performClick()
        waitForEditor("foot")
        val keyboard = keyboard()
        rule.runOnUiThread { for (s in listOf("p", "po", "pou")) keyboard.setComposingText(s, 1) }
        waitForEditor("foot pou")
        // A keyboard may also take up the picked name as its unfinished word.
        haveField().editor.performTextReplacement("foo")
        rule.waitUntilAtLeastOneExists(suggestion("foot", "12 inch"), 10_000)
        rule.onNode(suggestion("foot", "12 inch")).performClick()
        waitForEditor("foot")
        val again = keyboard()
        rule.runOnUiThread { again.setComposingRegion(0, 4); again.setComposingText("footp", 1) }
        waitForEditor("foot p")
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
            waitForEditor("joule")
            // Typing on adds to the picked name, and Back keeps it all.
            val restarted = keyboard()
            rule.runOnUiThread { restarted.commitText("*", 1); restarted.setComposingText("se", 1) }
            waitForEditor("joule*se")
            rule.waitUntilAtLeastOneExists(hasText("sec") and hasClickAction() and !hasSetTextAction(), 10_000)
            rule.onNode(hasText("sec") and hasClickAction() and !hasSetTextAction()).performClick()
            back()
            rule.runOnUiThread { restarted.finishComposingText() }
            rule.waitForIdle()
            rule.onNode(hasContentDescription("${field.label}: joule*sec")).assertExists()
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

    /**
     * Closing the keyboard is a "back", which Android gives to whichever of the app and the keyboard
     * registered for it last. So the app must not register again while the keyboard stays open (#95).
     */
    @Test
    fun closingTheKeyboardAfterEnterStaysOnYouWant() {
        val callbacks = mutableListOf<OnBackInvokedCallback>()
        rule.runOnUiThread {
            rule.activity.onBackPressedDispatcher.setOnBackInvokedDispatcher(object : OnBackInvokedDispatcher {
                override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) { callbacks += callback }
                override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) { callbacks -= callback }
            })
        }
        haveField().open()
        assertEquals(1, callbacks.size)
        val keyboard = OnBackInvokedCallback {}
        callbacks += keyboard
        haveField().editor.performImeAction()
        rule.waitUntilAtLeastOneExists(hasContentDescription("You want") and hasSetTextAction(), 10_000)
        assertEquals(2, callbacks.size)
        assertEquals(keyboard, callbacks.last())

        // With the keyboard closed, back leaves the page.
        callbacks -= keyboard
        rule.runOnUiThread { callbacks.last().onBackInvoked() }
        rule.waitForIdle()
        wantField().editor.assertDoesNotExist()
        wantField().button.assertExists()
        assertEquals(0, callbacks.size)
    }
}
