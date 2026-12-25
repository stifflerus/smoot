package us.stiffler.smoot

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Captures how the search bars grow and shrink, frame by frame. */
@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class SearchBarFramesTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun editor(label: String) = hasContentDescription(label) and hasSetTextAction()
    private var n = 0
    private fun shot() = captureScreenRoboImage("screenshots/searchbar/%03d.png".format(n++))
    private fun frames(count: Int) = repeat(count) { rule.mainClock.advanceTimeBy(32); shot() }

    @Test
    fun growsAndShrinks() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 20_000)
        shot()
        rule.mainClock.autoAdvance = false
        rule.onNode(hasContentDescription("You have") and hasClickAction()).performClick()
        frames(24)
        rule.mainClock.autoAdvance = true
        rule.onNode(editor("You have")).performTextInput("3 fur")
        rule.waitUntilAtLeastOneExists(hasText("furlong"), 10_000)
        shot()
        rule.onNode(editor("You have")).performTextReplacement("3 furlong")
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNode(editor("You have")).performImeAction()
        frames(45)
        rule.mainClock.autoAdvance = true
        rule.waitUntilAtLeastOneExists(hasText("Compatible with", substring = true), 10_000)
        shot()
        rule.onNode(editor("You want")).performTextInput("m")
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNode(editor("You want")).performImeAction()
        frames(20)
        rule.mainClock.autoAdvance = true
        rule.waitUntilAtLeastOneExists(hasText("603.504 m"), 10_000)
        shot()
        // A long text grows the box while typing.
        rule.onNode(hasContentDescription("You have: ", substring = true) and hasClickAction()).performClick()
        rule.waitUntilAtLeastOneExists(editor("You have"), 10_000)
        rule.onNode(editor("You have")).performTextReplacement("150 lbf / 12 in^2 * 3 furlong^2 / (1500 W * 3 hours) + 27 kg * (3 m/s)^2 + ")
        rule.waitForIdle()
        shot()
    }
}
