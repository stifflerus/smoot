package us.stiffler.smoot

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import us.stiffler.smoot.ui.AboutSheet
import us.stiffler.smoot.ui.SmootTheme

/** The version in About, which depends on whether the build is a release. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AboutTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(commit: String) {
        rule.setContent { SmootTheme { AboutSheet(version = "1.2.3", commit = commit, onDismiss = {}) } }
        rule.waitForIdle()
    }

    private fun shot(name: String) = rule.onAllNodes(isRoot()).onLast().captureRoboImage("screenshots/$name.png")

    @Test
    fun aReleaseShowsItsVersion() {
        show(commit = "")
        rule.onNode(hasText("Version 1.2.3")).assertExists().assertHasNoClickAction()
        shot("100_about_release")
    }

    @Test
    fun anyOtherBuildLinksToItsCommit() {
        val commit = "0123456789abcdef0123456789abcdef01234567"
        show(commit)
        rule.onNode(hasText("Version 1.2.3")).assertDoesNotExist()
        shot("101_about_commit")
        rule.onNode(hasText("Version 0123456")).performClick()
        assertEquals("https://github.com/stifflerus/smoot/commit/$commit", shadowOf(rule.activity).nextStartedActivity.dataString)
    }
}
