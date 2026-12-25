package us.stiffler.smoot

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the app tells screen readers, and how it looks in large text. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AccessibilityTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun described(text: String) = rule.onNode(hasContentDescription(text))
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, 10_000)
    private fun waitLoaded() = waitFor(hasText("nonlinear units", substring = true))
    private fun <T> SemanticsNodeInteraction.property(key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>) =
        fetchSemanticsNode().config.getOrNull(key)

    /** Records a query, as returning from typing it does. */
    private fun query(have: String, want: String) {
        rule.runOnUiThread { vm().tryExample(have, want) }
        rule.waitUntil(10_000) { vm().history.firstOrNull()?.let { it.have == have && it.want == want } == true }
    }

    private fun type(field: String, text: String) {
        rule.onNode((hasContentDescription(field) or hasContentDescription("$field: ", substring = true)) and hasClickAction()).performClick()
        waitFor(hasSetTextAction())
        rule.onNode(hasSetTextAction()).performTextReplacement(text)
    }

    private fun back() = described("Back").performClick()

    private fun delete(row: SemanticsMatcher) {
        val actions = rule.onNode(row and hasClickAction()).property(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Delete"), actions.map { it.label })
        rule.runOnUiThread { assertTrue(actions.single().action()) }
        rule.waitUntil(10_000) { rule.onAllNodes(row).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun rowsCanBeDeletedWithoutSwiping() {
        waitLoaded()
        query("3 ft", "cm")
        query("5 kg", "lb")
        described("History").performClick()
        waitFor(hasText("3 ft → cm"))
        delete(hasText("3 ft → cm"))
        rule.runOnUiThread { assertEquals(listOf("5 kg"), vm().history.map { it.have }) }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        rule.runOnUiThread { vm().saveVariable("_a", "3 ft"); vm().saveVariable("_b", "4 ft") }
        rule.waitUntil(10_000) { vm().variables.size == 2 }
        described("Variables").performClick()
        waitFor(hasText("_a"))
        delete(hasText("_a"))
        rule.runOnUiThread { assertEquals(listOf("_b"), vm().variables.map { it.name }) }
    }

    private fun announced(text: String) =
        hasContentDescription(text) and SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private val anyAnnounced = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)

    @Test
    fun theUnitsScreenSaysWhatChanges() {
        fun screen(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)
        fun heading(text: String) = hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        waitLoaded()
        described("Units").performClick()
        waitFor(screen("Units"))
        rule.onNode(heading("Units")).assertExists()
        val filter = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        assertEquals(true, rule.onNode(hasText("All") and filter).property(SemanticsProperties.Selected))
        assertEquals(false, rule.onNode(hasText("Prefixes") and filter).property(SemanticsProperties.Selected))
        waitFor(hasText("Base unit"))
        rule.onNode(hasSetTextAction()).performTextReplacement("nosuchname")
        waitFor(announced("Nothing in the database matches."))
        rule.onNode(hasSetTextAction()).performTextReplacement("smoot")
        waitFor(hasText("5 ft + 7 in"))
        rule.onNode(anyAnnounced).assertDoesNotExist()
        rule.onNode(hasText("5 ft + 7 in")).performClick()
        waitFor(screen("smoot"))
        rule.onNode(heading("smoot")).assertExists()
    }

    @Test
    fun theUnitFormSaysWhatIsWrongAndWhatTheUnitDoes() {
        fun said(text: String) = rule.waitUntil(10_000) {
            rule.onAllNodes(announced(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        waitLoaded()
        described("Units").performClick()
        waitFor(hasContentDescription("Add your own"))
        described("Add your own").performClick()
        waitFor(hasText("What do you want to add?"))
        rule.onNode(hasText("Unit") and hasClickAction()).performClick()
        waitFor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "New unit"))
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("pace")
        said("Replaces the built-in pace (2.5 ft) everywhere. Delete yours to get it back.")
        type("Definition", "78 nosuch")
        said("Unknown unit 'nosuch'")
        back()
        said("Unknown unit 'nosuch'")
        type("Definition", "78 cm")
        back()
        said("Preview\n1 pace = 0.78 m\n1 m = 1.2820513 pace")
    }

    @Test
    fun resultsAndErrorsAreAnnounced() {
        waitLoaded()
        rule.onNode(anyAnnounced).assertDoesNotExist() // the count of units isn't

        type("You have", "3 ft")
        back()
        waitFor(announced("Definition\n0.9144 m"))
        type("You want", "cm")
        rule.waitForIdle()
        rule.onNode(anyAnnounced).assertDoesNotExist() // nothing while typing
        back()
        waitFor(announced("Conversion\n91.44 cm\n(1 / 0.010936133) cm"))
        // The result is one stop; Copy stays its own.
        rule.onNode(announced("Conversion\n91.44 cm\n(1 / 0.010936133) cm") and hasText("91.44 cm")).assertExists()
        rule.onNode(hasContentDescription("Copy") and hasClickAction()).assertExists()

        type("You want", "kg")
        waitFor(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Conformability error: m vs kg"))
        back()
        waitFor(announced("Conformability error\nm vs kg"))
        described("Clear “You want”").performClick()
        waitFor(announced("Definition\n0.9144 m"))
        described("Clear “You have”").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(anyAnnounced).fetchSemanticsNodes().isEmpty() }
    }

    /**
     * Android tells screen readers to read out a live region by sending an event from it. Compose
     * sends none for an element that appears together with its text.
     */
    @Test
    fun returningWithAResultSendsAnEventFromIt() {
        val manager = shadowOf(rule.activity.getSystemService(AccessibilityManager::class.java))
        rule.runOnUiThread {
            manager.setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
            manager.setEnabled(true)
        }
        waitLoaded()
        type("You have", "3 ft")
        back()
        fun sent(text: String) = manager.sentAccessibilityEvents.any {
            it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                it.contentChangeTypes == AccessibilityEvent.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION &&
                it.contentDescription?.toString() == text
        }
        // Compose looks for changes on Android's clock, which has to move along with the test's.
        fun waitSent(text: String) = rule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            sent(text)
        }
        waitSent("Definition\n0.9144 m")
        type("You want", "cm")
        back()
        waitSent("Conversion\n91.44 cm\n(1 / 0.010936133) cm")
    }

    @Test
    fun theOutcomeOfAnUpdateIsAnnounced() {
        fun outcome(text: String) = hasText("Update all") and
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite) and
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)
        try {
            CurrencyRepository.fetch = { throw java.io.IOException("offline") }
            CpiRepository.post = { _, _ -> throw java.io.IOException("offline") }
            waitLoaded()
            described("Settings").performClick()
            assertEquals(null, rule.onNode(hasText("Update all")).property(SemanticsProperties.StateDescription))
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            waitFor(outcome("Could not update: Currency exchange rates, Cryptocurrency prices, Precious metal prices, Inflation"))
        } finally {
            CurrencyRepository.fetch = { error("no network in tests") }
            CpiRepository.post = { _, _ -> error("no network in tests") }
        }
    }

    @Test
    fun iconButtonsShowTheirNameWhenHeld() {
        waitLoaded()
        query("3 ft", "cm")
        waitFor(hasContentDescription("Copy"))
        fun check(name: String) {
            described(name).performTouchInput { longClick() }
            waitFor(hasText(name))
            rule.waitUntil(10_000) { rule.mainClock.advanceTimeBy(500); rule.onAllNodes(hasText(name)).fetchSemanticsNodes().isEmpty() }
        }
        for (name in listOf("Help", "Settings", "History", "Swap", "Variables", "Copy", "Clear “You have”", "Clear “You want”")) check(name)
        for (page in listOf("Help", "Settings", "You have: 3 ft")) {
            described(page).performClick()
            waitFor(hasContentDescription("Back"))
            check("Back")
            back()
        }
        described("Variables").performClick()
        waitFor(hasContentDescription("New variable"))
        check("New variable")
    }

    @Test
    fun settingsDescribeTheirState() {
        waitLoaded()
        rule.runOnUiThread { vm().settings.updateShowInverse(true); vm().settings.updateResultStyle(ResultStyle.NUMBER_ONLY) }
        described("Settings").performClick()
        rule.waitForIdle()
        assertEquals(ToggleableState.Off, rule.onNode(hasText("Show inverse")).property(SemanticsProperties.ToggleableState))
        for (title in listOf("Result style", "Numbers", "Precision", "Online data")) {
            rule.onNode(hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        }

        val slider = described("Significant digits")
        assertEquals("8", slider.property(SemanticsProperties.StateDescription))
        slider.performScrollTo() // bounds are cut off at the edge of the screen
        val height = with(rule.density) { slider.fetchSemanticsNode().boundsInRoot.height.toDp().value }
        assertTrue("$height dp", height >= 48f)

        rule.onNode(hasText("International System of Units (default)", substring = true)).performScrollTo().performClick()
        waitFor(hasText("Gaussian"))
        fun item(name: String) = rule.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        assertEquals(true, item("SI").property(SemanticsProperties.Selected))
        assertEquals(false, item("Gaussian").property(SemanticsProperties.Selected))
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    @Test
    fun tappableRowsAreButtonsAndHistoryHasAHeading() {
        waitLoaded()
        query("3 ft", "cm")
        rule.runOnUiThread { vm().settings.updateUnitSystem(UnitSystem.GAUSSIAN) }
        waitFor(hasText("Gaussian units") and isButton)
        rule.runOnUiThread { vm().settings.updateUnitSystem(UnitSystem.DEFAULT) }
        rule.waitUntil(10_000) { vm().history.isNotEmpty() }
        described("History").performClick()
        waitFor(hasText("3 ft → cm") and isButton)
        rule.onNode(hasText("History") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        rule.onNode(hasText("3 ft → cm")).performClick()
        type("You have", "fortn")
        waitFor(hasText("fortnight") and hasText("14 day") and isButton)
        back()
        described("Help").performClick()
        waitFor(hasText("= 91.44 cm") and isButton)
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Help")).assertExists()
        rule.onNode(hasText("Help") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 2f)
    fun longLinesGetASecondLineInLargeText() {
        waitLoaded()
        query("55 miles/hour + 3 km/hour", "meters/second")
        query("3 ft", "")
        described("History").performClick()
        waitFor(hasText("3 ft"))
        rule.waitForIdle()
        rule.onAllNodes(androidx.compose.ui.test.isRoot())[1].captureRoboImage("screenshots/50_history_large_text.png")
        val long = rule.onNode(hasText("miles/hour", substring = true)).fetchSemanticsNode().boundsInRoot.height
        val short = rule.onNode(hasText("0.9144 m") and hasClickAction()).fetchSemanticsNode().boundsInRoot.height
        assertTrue("$long > $short", long > short)
        rule.onNode(hasText("0.9144 m") and hasClickAction()).performClick()
        type("You have", "")
        waitFor(hasText("_") and hasText("0.9144 m"))
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/51_chip_large_text.png")
        rule.onNode(hasSetTextAction()).performTextReplacement("gravity")
        waitFor(hasText("gravity") and hasClickAction() and !hasSetTextAction())
        rule.onRoot().captureRoboImage("screenshots/52_units_large_text.png")
    }
}
