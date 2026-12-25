package us.stiffler.smoot.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setSelection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import us.stiffler.smoot.core.Database

/** Lines that a field for an expression or name has room for even while it is empty. */
internal const val EXPRESSION_LINES = 2

/**
 * A text field for an expression, name or number, which grows by lines as its text gets longer,
 * from [minLines] up to [maxLines]. The lines are only for show ([BreakBetweenTokens]): the text itself is always
 * one line. Enter does [onEnter], or goes to the next field if that is null, and line breaks in a
 * pasted text become spaces.
 */
@Composable
internal fun WrappingTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    onEnter: (() -> Unit)? = null,
    minLines: Int = EXPRESSION_LINES,
    maxLines: Int = Int.MAX_VALUE,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = PlainText,
    /** Leaves the background and outline to the search bar around it. */
    inSearchBar: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val enter = onEnter ?: { focus.moveFocus(FocusDirection.Next); Unit }
    val change = { new: TextFieldValue -> if (isEnter(value, new)) enter() else onValueChange(onOneLine(new)) }
    val actions = KeyboardActions { enter() }
    val keys = modifier
        // In a field with several lines, these keys of a hardware keyboard would type a line break and a tab.
        .onPreviewKeyEvent {
            val pressed = it.type == KeyEventType.KeyDown
            when (it.key) {
                Key.Enter, Key.NumPadEnter -> { if (pressed) enter(); true }
                Key.Tab -> { if (pressed) focus.moveFocus(if (it.isShiftPressed) FocusDirection.Previous else FocusDirection.Next); true }
                else -> false
            }
        }
        // Screen readers get the text without the invisible characters, and so count positions in it.
        .semantics {
            editableText = AnnotatedString(value.text)
            if (enabled) {
                setSelection { start, end, _ ->
                    val inText = start in 0..value.text.length && end in 0..value.text.length
                    if (inText) onValueChange(value.copy(selection = TextRange(start, end)))
                    inText
                }
            }
        }
    if (inSearchBar) TextField(
        value = value,
        onValueChange = change,
        minLines = minLines,
        maxLines = maxLines,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        enabled = enabled,
        isError = isError,
        textStyle = monospace(),
        visualTransformation = BreakBetweenTokens,
        keyboardOptions = keyboardOptions,
        keyboardActions = actions,
        colors = searchBarFieldColors(),
        modifier = keys,
    ) else OutlinedTextField(
        value = value,
        onValueChange = change,
        minLines = minLines,
        maxLines = maxLines,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        enabled = enabled,
        isError = isError,
        textStyle = monospace(),
        visualTransformation = BreakBetweenTokens,
        keyboardOptions = keyboardOptions,
        keyboardActions = actions,
        modifier = keys,
    )
}

/** Lets the search bar's own background show through the text field in it. */
@Composable
internal fun searchBarFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, errorContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
)

/** True if the edit from [old] to [new] only typed a line break, as some keyboards do for Enter. */
internal fun isEnter(old: TextFieldValue, new: TextFieldValue): Boolean =
    new.text == old.text.replaceRange(old.selection.min, old.selection.max, "\n")

private fun onOneLine(value: TextFieldValue): TextFieldValue =
    if (value.text.none { it == '\n' || it == '\r' }) value else value.copy(text = value.text.replace('\n', ' ').replace('\r', ' '))

/**
 * Lets a long expression continue on the next line after an operator, rather than in the middle of
 * a name or number, and keeps together what reads as one: `m^-s`, `1|3`. A name too long for a
 * line of its own is still broken.
 *
 * Android on its own only knows the rules for prose: it breaks after spaces, `/`, `|` and most
 * hyphens. So this shows invisible characters that allow or forbid a break where that is wrong.
 */
internal object BreakBetweenTokens : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val marks = breakMarks(text.text)
        if (marks.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val shown = buildString {
            var from = 0
            for ((at, mark) in marks) { append(text.text, from, at).append(mark); from = at }
            append(text.text, from, text.length)
        }
        return TransformedText(AnnotatedString(shown), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + marks.count { it.first <= offset }
            override fun transformedToOriginal(offset: Int) = offset - marks.withIndex().count { (i, mark) -> mark.first + i < offset }
        })
    }
}

internal const val MAY_BREAK = '\u200B' // zero width space
internal const val NO_BREAK = '\u2060' // word joiner

/** Where in [text] to put a [MAY_BREAK] or [NO_BREAK], in order. */
internal fun breakMarks(text: String): List<Pair<Int, Char>> {
    val marks = ArrayList<Pair<Int, Char>>()
    // The last character that isn't a space, before the one at i. An operator after another one,
    // or at the start, is a sign.
    var last: Char? = null
    var i = 0
    while (i < text.length) {
        val number = if (last?.let(::isNamePart) == true && text[i - 1] == last) null else NUMBER.matchAt(text, i)
        if (number != null) i = number.range.last // its exponent may have a sign
        val c = operator(text[i])
        val next = text.getOrNull(i + 1)?.let(::operator)
        if (next != null && !next.isWhitespace()) {
            val mark = when (c) {
                '*', '/' -> MAY_BREAK.takeIf { next != '*' && next != '/' }
                ',', ';' -> MAY_BREAK
                '+', '-' -> if (last == null || last in BEFORE_SIGN) NO_BREAK else MAY_BREAK
                '|' -> NO_BREAK
                ')' -> MAY_BREAK.takeIf { next == '(' || isNamePart(next) }
                else -> null
            }
            if (mark != null) marks += i + 1 to mark
        }
        if (!c.isWhitespace()) last = text[i]
        i++
    }
    return marks
}

private val NUMBER = Regex("""(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")
private const val OPERATORS = "*/+-^|()[],;=~:!"

/** What an operator or sign can't end an operand in. */
private const val BEFORE_SIGN = "*/+-^|([,;=~:"

private fun isNamePart(c: Char) = !c.isWhitespace() && operator(c) !in OPERATORS

/** `*` for `×` and so on; any other character as it is. */
private fun operator(c: Char): Char = Database.replaceOperators(c.toString()).firstOrNull() ?: c
