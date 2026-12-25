package us.stiffler.smoot

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Takes the screenshots in the README, which are also meant for F-Droid and Google Play. To retake them:
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*StoreScreenshotsTest' -PstoreScreenshots
 *
 * That writes them to `fastlane/metadata/android/en-US/images/phoneScreenshots/`, where F-Droid looks for
 * them. Without the property they go to `app/screenshots/store/`, so ordinary test runs change no tracked file.
 *
 * Google Play wants 2 to 8 PNG or JPEG files without transparency, and to promote an app at least four
 * of 1080 x 1920 or more in 9:16. The colors are those of Android 11, the app's own; from Android 12 on
 * they follow the wallpaper.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "en-rUS-w432dp-h768dp-400dpi")
class StoreScreenshotsTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, 20_000)
    private fun icon(name: String) = rule.onNode(hasContentDescription(name) and hasClickAction())

    private fun screenshot(name: String) {
        rule.mainClock.advanceTimeBy(1000) // let ripples and sheets finish
        rule.waitForIdle()
        val file = File(System.getProperty("smoot.storeScreenshots") ?: "screenshots/store", "$name.png")
        rule.onAllNodes(isRoot()).onLast().captureRoboImage(file.path)
        val image = BitmapFactory.decodeFile(file.path).copy(Bitmap.Config.ARGB_8888, true)
        image.setHasAlpha(false)
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val saved = BitmapFactory.decodeFile(file.path)
        assertEquals(1080 to 1920, saved.width to saved.height)
        assertFalse(saved.hasAlpha())
    }

    /** Fills in both fields on their pages, as a person does, which also records the query. */
    private fun convert(have: String, want: String, result: String) {
        for ((label, text) in listOf("You have" to have, "You want" to want)) {
            rule.onNode(
                (hasContentDescription(label) or hasContentDescription("$label: ", substring = true)) and hasClickAction() and !hasSetTextAction(),
            ).performClick()
            val editor = hasContentDescription(label) and hasSetTextAction()
            waitFor(editor)
            rule.onNode(editor).performTextReplacement(text)
            icon("Back").performClick()
            rule.waitForIdle()
        }
        waitFor(hasText(result))
        rule.waitUntil(20_000) { rule.runOnUiThread<Boolean> { vm().history.firstOrNull()?.let { it.have == have && it.want == want } == true } }
    }

    @Test
    fun takesTheScreenshots() {
        waitFor(hasText("nonlinear units", substring = true))
        convert("tempF(75)", "tempC", "tempC(23.888889)")
        convert("150 lbf / 12 in^2", "psi", "12.5 psi")
        convert("10000 s", "hms", "2 hr + 46 min + 40 sec")
        convert("170 cm", "ft;in", "5 ft + 6.9291339 in")
        convert("30 miles/gallon", "km/liter", "12.754311 km/liter")
        convert("1500 W * 3 hours", "kWh", "4.5 kWh")
        screenshot("1_conversion")

        icon("History").performClick()
        waitFor(hasText("tempF(75) → tempC"))
        screenshot("4_history")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()

        // Everything that fits "You have".
        convert("2 cup", "ml", "473.17647 ml")
        rule.onNode(hasContentDescription("You want: ml") and hasClickAction()).performClick()
        val want = hasContentDescription("You want") and hasSetTextAction()
        waitFor(want)
        rule.onNode(want).performTextReplacement("")
        rule.waitUntilDoesNotExist(hasText("mlegalcup"), 20_000) // the names with "ml" in them
        waitFor(hasText("Compatible with 2 cup", substring = true))
        screenshot("2_finding_units")
        icon("Back").performClick()

        icon("Units").performClick()
        waitFor(hasText("Base unit"))
        rule.onNode(hasSetTextAction()).performTextInput("smoot")
        waitFor(hasText("smoot") and hasText("5 ft + 7 in"))
        rule.onNode(hasText("smoot") and hasText("5 ft + 7 in") and hasClickAction()).performClick()
        waitFor(hasText("= 1.7018 m"))
        screenshot("3_unit_details")
    }
}
