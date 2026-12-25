package us.stiffler.smoot.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.R
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.core.Completer
import us.stiffler.smoot.core.CustomCheck.Field

/** A text being entered. */
internal class FormField(text: String) {
    var value by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    var text
        get() = value.text
        set(new) { value = TextFieldValue(new, TextRange(new.length)) }
}

/**
 * An expression in a form. It looks like a text field but opens [EntryPage], as the fields on the
 * main screen do. [below] is there while nothing is wrong; null leaves the message to the caller.
 */
@Composable
internal fun ExpressionField(entry: Entry, error: String?, onOpen: (Entry) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), below: String? = "") {
    val text = entry.field.text
    val description = if (text.isEmpty()) entry.label else "${entry.label}: $text"
    Column(modifier) {
        Box {
            OutlinedTextField(
                value = text,
                onValueChange = {},
                readOnly = true,
                label = { Text(entry.label, maxLines = 1) },
                minLines = EXPRESSION_LINES,
                isError = error != null,
                textStyle = monospace(),
                visualTransformation = BreakBetweenTokens,
                modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics {},
            )
            // The outline starts 8 dp down, below the room for the label.
            Box(
                Modifier.matchParentSize().padding(top = 8.dp).clip(MaterialTheme.shapes.extraSmall)
                    .clickable(onClickLabel = stringResource(R.string.edit), role = Role.Button) { onOpen(entry) }
                    .semantics { contentDescription = description }.errorMessage(error),
            )
        }
        if (below != null) FieldsMessage(error, below)
    }
}

/** An expression of a form, to be typed on its page: the [field], and which error is about it. */
internal class Entry(val field: FormField, val label: String, val error: Field? = null, val input: Int = -1, val hint: String? = null, val onDone: () -> Unit = {})

/** Typing an expression of a form on its [ExpressionPage]. */
@Composable
internal fun EntryPage(
    vm: UnitsViewModel,
    entry: Entry,
    error: String?,
    withVariables: Boolean = false,
    exclude: String? = null,
    onClose: () -> Unit,
) = ExpressionPage(
    vm, entry.label, entry.field.text, onChange = { entry.field.text = it }, error, entry.hint,
    onClose = { entry.onDone(); onClose() }, withVariables = withVariables, exclude = exclude,
)

/**
 * Typing an expression or a unit, anywhere in the app, on a page of its own: the text, its error
 * if any, and the names that match in all the space above the keyboard. See [NameList] for
 * [fitting], [withVariables], [exclude] and [onDetails].
 *
 * Picking a name leaves the page open to go on typing, until the keyboard's Enter or Back. Enter
 * calls [onNext] instead of [onClose] if given.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpressionPage(
    vm: UnitsViewModel,
    title: String,
    text: String,
    onChange: (String) -> Unit,
    error: String?,
    hint: String?,
    onClose: () -> Unit,
    onNext: (() -> Unit)? = null,
    fitting: Boolean = false,
    withVariables: Boolean = true,
    exclude: String? = null,
    onDetails: ((String) -> Unit)? = null,
) {
    val edit = rememberExpressionEdit(text, onChange)
    val value = edit.value
    val close = { edit.leave(); onClose() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler { close() }

    // On a phone on its side the keyboard leaves little height, which has to do for the names too.
    val low = LocalConfiguration.current.screenHeightDp < LOW_SCREEN_DP
    val field = @Composable { modifier: Modifier ->
        WrappingTextField(
            value = value,
            onValueChange = edit::onType,
            label = if (low) { { Text(title) } } else null,
            placeholder = hint?.let { { Text(it) } },
            minLines = if (low) 1 else EXPRESSION_LINES,
            // A longer text scrolls, to leave room for the names.
            maxLines = if (low) 2 else 6,
            isError = error != null,
            supportingText = { SupportingText(error, minLines = if (low) 1 else 2) },
            trailingIcon = { ClearButton(title, value.text.isNotEmpty()) { edit.replace(TextFieldValue(""), null) } },
            keyboardOptions = PlainText.copy(imeAction = if (onNext != null) ImeAction.Next else ImeAction.Done),
            onEnter = { if (onNext != null) { edit.leave(); onNext() } else close() },
            modifier = modifier.focusRequester(focus).semantics { contentDescription = title }.errorMessage(error),
        )
    }
    Scaffold(
        topBar = { if (!low) TopAppBar(title = { ScreenTitle(title) }, navigationIcon = { BackButton(onClick = { close() }) }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (low) {
                Row(Modifier.padding(start = 4.dp, end = 16.dp)) {
                    Box(Modifier.padding(top = 12.dp)) { BackButton(onClick = { close() }) }
                    field(Modifier.weight(1f))
                }
            } else {
                field(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            NameList(vm, value, edit.picked, fitting, onReplace = edit::replace, Modifier.fillMaxWidth().weight(1f), exclude, withVariables, onDetails)
        }
    }
}

/** The text while an expression is being typed. [onChange] gets every change of it. */
internal class ExpressionEdit(value: MutableState<TextFieldValue>, picked: MutableState<String?>) {
    var onChange: (String) -> Unit = {}

    var value by value
        private set

    /**
     * The text up to the end of the name picked last, unless it is a prefix. That name is finished:
     * nothing is suggested for it, and a name typed right after it gets a space in between.
     */
    var picked by picked
        private set

    // Changes the text other than by typing, such as with a picked unit. Until the text field has
    // taken it over, on the next recomposition, the keyboard may still report its unfinished word
    // ("jou"), which would undo the pick ("joule").
    private var replacing by mutableStateOf(false)

    // The value before the space after a picked name was added. Until the text field has taken over
    // the space, the keyboard's further letters come without it, as edits of this value. Afterwards
    // the name no longer counts as picked, so deleting the space joins the two.
    private var unspaced by mutableStateOf<TextFieldValue?>(null)

    // The text after the cursor as the keyboard has it, and as it is since [typed] added or removed
    // a parenthesis there. Until the text field has taken that over, further edits, as while
    // backspace is held, still come with the first.
    private var rest by mutableStateOf<Pair<String, String>?>(null)

    // As the page closes, the text field reports the keyboard's unfinished word once more, which
    // must not change the text any more.
    private var closed by mutableStateOf(false)

    /** To be called in the composition that shows the text field. */
    @Composable
    fun Settle() {
        if (replacing) SideEffect { replacing = false }
        if (unspaced != null) SideEffect { unspaced = null; picked = null }
        if (rest != null) SideEffect { rest = null }
    }

    private fun change(new: TextFieldValue) {
        val edited = new.text != value.text
        value = new
        if (edited) onChange(new.text)
    }

    fun replace(new: TextFieldValue, pick: String?) { replacing = true; picked = pick; change(new) }

    fun onType(sent: TextFieldValue) {
        if (closed || replacing) return
        val old = unspaced ?: value
        val new = rest?.takeIf { (theirs, _) -> sent.text.endsWith(theirs) }
            ?.let { (theirs, ours) -> TextFieldValue(sent.text.removeSuffix(theirs) + ours, sent.selection) } ?: sent
        val spaced = picked?.takeIf { old.selection.collapsed }?.let { Completer.separate(old.text, old.selection.start, new.text, it) }
        if (spaced != null) {
            unspaced = old
            change(TextFieldValue(spaced, TextRange(new.selection.start + 1, new.selection.end + 1)))
        } else {
            unspaced = null
            val result = typed(old, new)
            if (result != new) rest = sent.text.substring(sent.selection.max) to result.text.substring(result.selection.max)
            change(result)
            if (picked?.let { result.text.startsWith(it) } == false) picked = null
        }
    }

    /** Ends the typing. */
    fun leave() {
        // Without a space at the end, coming back lists units for the last word again.
        val trimmed = value.text.trimEnd()
        if (trimmed != value.text) change(TextFieldValue(trimmed, TextRange(minOf(value.selection.end, trimmed.length))))
        closed = true
    }
}

/** An [ExpressionEdit] that starts with [text]. */
@Composable
internal fun rememberExpressionEdit(text: String, onChange: (String) -> Unit): ExpressionEdit {
    val value = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        // A function that was put in without its input is ready for it.
        mutableStateOf(TextFieldValue(text, TextRange(if (text.endsWith("()")) text.length - 1 else text.length)))
    }
    val picked = rememberSaveable { mutableStateOf<String?>(null) }
    val edit = remember { ExpressionEdit(value, picked) }
    edit.onChange = onChange
    edit.Settle()
    return edit
}

/** Below this height, in dp, the page for typing an expression does without its title bar. */
internal const val LOW_SCREEN_DP = 480

/** A message for several fields at once, laid out as if it were below one. */
@Composable
internal fun FieldsMessage(error: String?, otherwise: String, minLines: Int = 2) {
    Text(
        error ?: otherwise, minLines = minLines, style = MaterialTheme.typography.bodySmall,
        color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp).announced(error, afterPause = true, merge = false),
    )
}

internal val PlainText = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next)

@Composable
internal fun monospace() = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)
