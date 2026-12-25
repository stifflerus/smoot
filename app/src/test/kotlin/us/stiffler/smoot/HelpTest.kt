package us.stiffler.smoot

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import us.stiffler.smoot.core.Answer
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.Units
import us.stiffler.smoot.ui.HelpItem
import us.stiffler.smoot.ui.HelpTopics

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class HelpTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val units by lazy { Units(Database.loadBundled(), verbose = 2) }

    private fun result(have: String, want: String) = ResultView.from(have, units.convert(have, want, commit = false))

    @Test
    fun examplesGiveTheResultsShown() {
        for (example in HelpTopics.flatMap { it.items.asList() }.filterIsInstance<HelpItem.Example>()) {
            val result = result(example.have, example.want)
            assertFalse("${example.have} → ${example.want}: ${result.headline}", result.isError)
            example.result?.let { assertEquals(it, result.headline) }
        }
    }

    /** What the paragraphs say about expressions that aren't tappable examples. */
    @Test
    fun claimsInTheTextHold() {
        assertEquals("41.666667 degC", result("75 degF", "degC").headline)
        assertEquals("5 m/s", result("10 m / 2 s", "m/s").headline)
        assertEquals("0.2709672 m^2", result("5 ft 7 in", "m^2").headline)
        assertEquals("45 deg + 30 arcmin + 45 arcsec", result("45.5125 deg", "dms").headline)
        assertEquals("176 lb + 5.916956 oz", result("80 kg", "uswt").headline)
        assertTrue(result("5 ft;7 in", "cm").isError)
        units.round = true
        assertEquals("5 ft + 7 in", result("170 cm", "ft;in").headline)
        assertEquals("67 in", result("170 cm", "in;").headline)
        units.round = false
        units.showFactor = true
        assertEquals("3 * 1|2 cup + 1|4 cup", result("1.75 cup", "1|2 cup;1|4 cup").headline)
        units.showFactor = false
        assertEquals("1.5e+08 km", result("1.5e8 km", "km").headline)
        val british = Units(Database.loadBundled(env = mapOf("UNITS_ENGLISH" to "GB")), verbose = 2)
        for (unit in listOf("gallon", "pint", "ton")) {
            for ((prefix, set) in listOf("us" to units, "br" to british)) {
                assertEquals(1.0, set.convert(unit, "$prefix$unit", commit = false).let { ResultView.from(unit, it).headline }.substringBefore(' ').toDouble(), 0.0)
            }
            assertNotEquals("1 br$unit", result("us$unit", "br$unit").headline)
        }
        assertEquals(Answer.Kind.RECIPROCAL, result("1/2 inch", "mm").kind)
        assertEquals(Answer.Kind.RECIPROCAL, result("30 miles/gallon", "liters/100 km").kind)
        assertEquals(Answer.Kind.FUNCTION, result("300 K", "tempF").kind)
        assertEquals(Answer.Kind.FUNCTION, result("300 K", "tempC").kind)
        assertEquals(null, units.defineVariable("_desk", "4 ft * 30 in"))
        assertEquals("1.8580608 m^2", result("2 _desk", "m^2").headline)
    }

    @Test
    fun opensFromTheMainScreenAndTriesAnExample() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.onRoot().captureRoboImage("screenshots/30_help_button.png")
        rule.onNode(hasContentDescription("Help")).performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("screenshots/31_help.png")
        for ((i, title) in listOf("60 miles/hour", "10000 s", "History", "1 brgallon", "100 USdollars_in").withIndex()) {
            rule.onNode(hasText(title, substring = title != "History")).performScrollTo()
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("screenshots/${32 + i}_help.png")
        }
        // Back returns to the main screen without changing the fields.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntilAtLeastOneExists(hasContentDescription("You have"), 10_000)

        rule.onNode(hasContentDescription("Help")).performClick()
        rule.onNode(hasText("tempF(75) → tempC")).performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasContentDescription("You have: tempF(75)"), 10_000)
        rule.waitUntilAtLeastOneExists(hasText("tempC(23.888889)"), 10_000)

        // Each example goes to the history as soon as it is tapped.
        fun history() = rule.runOnUiThread<List<HistoryEntry>> { ViewModelProvider(rule.activity)[UnitsViewModel::class.java].history.toList() }
        val temperature = HistoryEntry("tempF(75)", "tempC", "tempC(23.888889)")
        rule.waitUntil(10_000) { history() == listOf(temperature) }
        rule.onNode(hasContentDescription("Help")).performClick()
        rule.onNode(hasText("smoot") and hasText("1.7018 m", substring = true)).performScrollTo().performClick()
        rule.waitUntil(10_000) { history() == listOf(HistoryEntry("smoot", "", "1.7018 m"), temperature) }
    }
}
