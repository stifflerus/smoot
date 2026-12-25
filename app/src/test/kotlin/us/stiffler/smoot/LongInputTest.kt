package us.stiffler.smoot

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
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
import us.stiffler.smoot.ui.BreakBetweenTokens
import us.stiffler.smoot.ui.MAY_BREAK
import us.stiffler.smoot.ui.NO_BREAK

/** Text too long for one line: where it breaks, and that the lines are only for show. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LongInputTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val vm get() = ViewModelProvider(rule.activity)[UnitsViewModel::class.java]
    private fun button(label: String) = rule.onNode((hasContentDescription(label) or hasContentDescription("$label: ", substring = true)) and hasClickAction() and !hasSetTextAction())
    private fun editor(label: String) = rule.onNode(hasContentDescription(label) and hasSetTextAction())

    private fun open(label: String) {
        button(label).performClick()
        rule.waitUntilAtLeastOneExists(hasContentDescription(label) and hasSetTextAction(), 10_000)
    }

    /** The lines that the editor shows, without the characters that control the breaks. */
    private fun lines(label: String): List<String> {
        val found = ArrayList<TextLayoutResult>()
        rule.runOnIdle { editor(label).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(found) }
        val layout = found.single()
        return (0 until layout.lineCount).map {
            layout.layoutInput.text.text.substring(layout.getLineStart(it), layout.getLineEnd(it)).filter { c -> c != MAY_BREAK && c != NO_BREAK }
        }
    }

    /** [text] with `·` where a line may end besides at a space, and `_` where it must not. */
    private fun marked(text: String) = BreakBetweenTokens.filter(AnnotatedString(text)).text.text.replace(MAY_BREAK, '·').replace(NO_BREAK, '_')

    @Test
    fun breaksAfterOperatorsOnly() {
        assertEquals("kilogram*·meter^2/·second^2", marked("kilogram*meter^2/second^2"))
        assertEquals("1.5e-3 m+·2e+3 ft-·5 in", marked("1.5e-3 m+2e+3 ft-5 in"))
        assertEquals("m^-_s*·-_kg", marked("m^-s*-kg"))
        assertEquals("-_x - y", marked("-x - y"))
        assertEquals("1|_3 cup", marked("1|3 cup"))
        assertEquals("hr;·min;·sec", marked("hr;min;sec"))
        assertEquals("2**·3", marked("2**3"))
        assertEquals("sqrt(2 m)·(3 m)^2", marked("sqrt(2 m)(3 m)^2"))
        assertEquals("H2O-·x1e-·3", marked("H2O-x1e-3")) // the end of a name, not an exponent
        assertEquals("kg×·m÷·s", marked("kg×m÷s"))
        assertEquals("foot", marked("foot"))
    }

    @Test
    fun cursorPositionsMatch() {
        val text = "a*b/(c-d)*-e;1|3"
        val shown = BreakBetweenTokens.filter(AnnotatedString(text))
        for (i in 0..text.length) {
            val at = shown.offsetMapping.originalToTransformed(i)
            assertEquals(i, shown.offsetMapping.transformedToOriginal(at))
            assertEquals(text.getOrNull(i), shown.text.text.getOrNull(at))
        }
        val all = (0..shown.text.length).map(shown.offsetMapping::transformedToOriginal)
        assertEquals(all.sorted(), all)
        assertEquals(text.length, all.last())
    }

    @Test
    fun longInputWrapsBetweenTokens() {
        val have = "3 kilogram*meter^2*second^-2/(1.5e-3 coulomb*kelvin)+2|3 millivolt/kelvin"
        val want = "microvolt/millikelvin*nanoampere/picoampere"
        val before = button("You have").fetchSemanticsNode().size.height
        open("You have")
        val short = editor("You have").fetchSemanticsNode().size.height
        editor("You have").performTextInput(have)
        val lines = lines("You have")
        assertTrue(lines.size >= 3)
        assertEquals(have, lines.joinToString(""))
        for (line in lines.dropLast(1)) assertTrue(line, line.last() in " */+-;)")
        assertTrue(editor("You have").fetchSemanticsNode().size.height > short)
        // Screen readers get the text as it is.
        assertEquals(have, editor("You have").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        rule.onRoot().captureRoboImage("screenshots/90_long_input_page.png")
        editor("You have").performTextInput("\n")
        rule.waitUntilAtLeastOneExists(hasContentDescription("You want") and hasSetTextAction(), 10_000)
        editor("You want").performTextInput(want)
        editor("You want").performTextInput("\n")
        rule.waitUntilAtLeastOneExists(hasContentDescription("You have: $have"), 10_000)
        assertEquals(have, vm.have)
        assertEquals(want, vm.want)
        assertTrue(button("You have").fetchSemanticsNode().size.height > before)
        rule.onRoot().captureRoboImage("screenshots/91_long_input_main.png")
    }

    @Test
    fun fieldsKeepTwoLines() {
        val empty = button("You have").fetchSemanticsNode().size.height
        open("You have")
        editor("You have").performTextInput("3 ft")
        editor("You have").performTextInput("\n")
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Back")).performClick()
        rule.waitForIdle()
        assertEquals(empty, button("You have").fetchSemanticsNode().size.height)
        rule.onRoot().captureRoboImage("screenshots/92_two_lines.png")
    }

    @Test
    fun pastedLineBreaksBecomeSpaces() {
        open("You have")
        editor("You have").performTextReplacement("3 ft\n+ 2 in")
        rule.waitForIdle()
        assertEquals("3 ft + 2 in", vm.have)
    }

    @Test
    fun enterOnAHardwareKeyboardFinishes() {
        open("You have")
        editor("You have").performTextInput("3 ft")
        rule.runOnIdle {
            val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        }
        rule.waitUntilAtLeastOneExists(hasContentDescription("You want") and hasSetTextAction(), 10_000)
        assertEquals("3 ft", vm.have)
    }

    @Test
    fun screenReadersMoveTheCursorInTheText() {
        open("You have")
        editor("You have").performTextInput("a*b*c*d")
        rule.runOnIdle { editor("You have").fetchSemanticsNode().config[SemanticsActions.SetSelection].action!!(6, 6, false) }
        rule.waitForIdle()
        assertEquals(TextRange(6), editor("You have").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        editor("You have").performTextInput("2 ")
        rule.waitForIdle()
        assertEquals("a*b*c*2 d", vm.have)
    }
}
