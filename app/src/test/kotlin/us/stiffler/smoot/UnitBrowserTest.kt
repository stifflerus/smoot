package us.stiffler.smoot

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Browses the units database, from the main screen and from the suggestions while typing. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class UnitBrowserTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun row(name: String, below: String) = hasText(name) and hasText(below) and hasClickAction()
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, 20_000)
    private fun screenshot(name: String) = rule.onRoot().captureRoboImage("screenshots/$name.png")
    private val search get() = rule.onNode(hasContentDescription("Search names and notes") and hasSetTextAction())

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
        rule.onNode(hasContentDescription("Units")).performClick()
        waitFor(row("a", "are"))
    }

    @Test
    fun searchesNamesAndNotes() {
        openBrowser()
        screenshot("60_units")
        search.performTextInput("walk")
        waitFor(row("league", "Intended to be an hour's walk"))
        rule.onNode(hasText("Found in notes")).assertExists()
        screenshot("61_units_search")

        search.performTextReplacement("temp")
        waitFor(row("tempF", "(x) = (x+(-32)) degF + stdtemp"))
        button("Units").performClick()
        rule.waitUntilDoesNotExist(hasText("tempF"), 10_000)
        waitFor(hasText("stdtemp"))
        button("Tables").performScrollTo().performClick()
        search.performTextReplacement("nosuchname")
        waitFor(hasText("Nothing in the database matches."))
        rule.onNode(hasContentDescription("Clear search")).performClick()
        waitFor(row("ansibonded", "Values in micron"))
        screenshot("62_units_tables")
    }

    @Test
    fun readsAboutAUnitAndTheOnesItIsDefinedBy() {
        openBrowser()
        search.performTextInput("smoot")
        waitFor(row("smoot", "5 ft + 7 in"))
        rule.onNode(row("smoot", "5 ft + 7 in")).performClick()
        waitFor(hasText("= 1.7018 m"))
        rule.onNode(hasText("Harvard Bridge", substring = true)).assertExists()
        screenshot("63_unit_details")

        rule.onNode(hasText("5 ft + 7 in")).performFirstLinkClick()
        waitFor(hasText("= 0.3048 m"))
        back()
        waitFor(hasText("= 1.7018 m"))
        // Back in the list, the search is as it was.
        back()
        waitFor(row("smoot", "5 ft + 7 in"))
        rule.onNode(hasSetTextAction() and hasText("smoot")).assertExists()
        back()
        waitFor(hasContentDescription("You have"))
    }

    @Test
    fun theListStaysWhereItWas() {
        openBrowser()
        val list = rule.onNode(hasScrollToNodeAction() and SemanticsMatcher("is the list") { it.config.none { p -> p.key.name == "HorizontalScrollAxisRange" } })
        list.performScrollToNode(row("abampere", "10 A"))
        rule.onNode(row("abampere", "10 A")).performClick()
        waitFor(hasText("Use in You have"))
        back()
        waitFor(row("abampere", "10 A"))
        rule.waitForIdle()
        rule.onNode(row("abampere", "10 A")).assertExists()
    }

    @Test
    fun showsFunctionsTablesAndLists() {
        fun open(name: String, wait: String) {
            search.performTextReplacement(name)
            waitFor(hasText(name) and hasClickAction() and !hasSetTextAction())
            rule.waitForIdle()
            rule.onAllNodes(hasText(name) and hasClickAction() and !hasSetTextAction())[0].performClick()
            waitFor(hasText(wait, substring = true))
        }
        openBrowser()
        open("tempF", "defined for x >= -459.67")
        rule.onNode(hasText("tempF(x)")).assertExists()
        rule.onNode(hasText("(tempF+(-stdtemp))/degF + 32")).assertExists()
        rule.onNode(hasText("Fahrenheit defined his", substring = true)).assertExists()
        screenshot("64_function_details")
        back()
        open("gasmark", "Values in degR")
        rule.onNode(hasText("gasmark") and hasText("degR")).assertExists() // the table's headings
        rule.onNode(hasContentDescription("gasmark(0.0625) = 634.67 degR")).assertExists()
        screenshot("65_table_details")
        back()
        open("brix", "Values in 0.99717g/cm^3")
        screenshot("68_long_table")
        back()
        open("hms", "Use in You want")
        button("Use in You have").assertDoesNotExist()
        back()
        open("kilo-", "= 1000")
        button("Use in You want").assertDoesNotExist()
    }

    @Test
    fun usingAUnitPutsItInAFieldAndRecordsTheQuery() {
        rule.runOnUiThread { vm().onHaveChange("6 ft") }
        waitFor(hasContentDescription("You have: 6 ft"))
        rule.waitForIdle()
        rule.waitUntil(20_000) { vm().status is DatabaseStatus.Ready }
        rule.onNode(hasContentDescription("Units")).performClick()
        waitFor(row("a", "are"))
        search.performTextInput("smoot")
        waitFor(row("smoot", "5 ft + 7 in"))
        rule.onNode(row("smoot", "5 ft + 7 in")).performClick()
        waitFor(hasText("Use in You want"))
        button("Use in You want").performClick()
        waitFor(hasContentDescription("You want: smoot"))
        waitFor(hasText("1.0746269 smoot"))
        rule.waitUntil(10_000) { vm().history.firstOrNull()?.want == "smoot" }
    }

    @Test
    fun usingAFunctionAsksForItsInput() {
        openBrowser()
        search.performTextInput("tempF")
        waitFor(row("tempF", "(x) = (x+(-32)) degF + stdtemp"))
        rule.onNode(row("tempF", "(x) = (x+(-32)) degF + stdtemp")).performClick()
        waitFor(hasText("Use in You have"))
        button("Use in You have").performClick()
        val editor = hasContentDescription("You have") and hasSetTextAction()
        waitFor(editor)
        rule.onNode(editor).performTextInput("75")
        rule.onNode(editor and hasText("tempF(75)")).assertExists()
        back()
        waitFor(hasContentDescription("You have: tempF(75)"))
        // Going elsewhere and back doesn't open the field again.
        rule.onNode(hasContentDescription("Help")).performClick()
        waitFor(hasText("The basics"))
        back()
        waitFor(hasContentDescription("You have: tempF(75)"))
        assertEquals("tempF(75)", rule.runOnUiThread<String> { vm().have })
    }

    @Test
    fun holdingASuggestionShowsItsDetailsAndKeepsYourPlace() {
        waitFor(hasText("nonlinear units", substring = true))
        rule.onNode(hasContentDescription("You have") and hasClickAction()).performClick()
        val editor = hasContentDescription("You have") and hasSetTextAction()
        waitFor(editor)
        rule.onNode(editor).performTextInput("3 smoo")
        waitFor(row("smoot", "5 ft + 7 in"))
        rule.onNode(row("smoot", "5 ft + 7 in")).performTouchInput { longClick() }
        waitFor(hasText("= 1.7018 m"))
        rule.onNode(hasText("Use in You have")).assertDoesNotExist()
        back()
        waitFor(editor and hasText("3 smoo"))
        rule.onNode(editor).assertIsFocused()
        waitFor(row("smoot", "5 ft + 7 in"))
        rule.onNode(row("smoot", "5 ft + 7 in")).performClick()
        rule.onNode(editor and hasText("3 smoot")).assertExists()

        // A unit with a prefix has details too, though it isn't in the database.
        rule.onNode(editor).performTextReplacement("kilosec")
        waitFor(row("kilosecond", "kilo- s"))
        rule.onNode(row("kilosecond", "kilo- s")).performTouchInput { longClick() }
        waitFor(hasText("= 1000 s"))
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 2f)
    fun fitsLargeText() {
        openBrowser()
        screenshot("66_units_large_text")
        search.performTextInput("smoot")
        waitFor(row("smoot", "5 ft + 7 in"))
        rule.onNode(row("smoot", "5 ft + 7 in")).performClick()
        waitFor(hasText("= 1.7018 m"))
        screenshot("67_unit_details_large_text")
    }
}
