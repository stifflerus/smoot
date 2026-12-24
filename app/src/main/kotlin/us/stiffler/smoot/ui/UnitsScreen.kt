package us.stiffler.smoot.ui

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.HistoryEntry
import us.stiffler.smoot.Variable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import us.stiffler.smoot.R
import us.stiffler.smoot.ResultView
import us.stiffler.smoot.UnitSystem
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.core.Answer
import us.stiffler.smoot.core.Completer
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UnitsScreen(vm: UnitsViewModel, onOpenSettings: () -> Unit = {}, onOpenHelp: () -> Unit = {}) {
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val copiedText = stringResource(R.string.copied)
    val context = LocalContext.current
    // The field open on its own page for typing, or null on the main screen.
    var editing by rememberSaveable { mutableStateOf<Answer.Field?>(null) }
    // Where the cursor was left: a tapped variable goes in there.
    var lastEdited by rememberSaveable { mutableStateOf(Answer.Field.HAVE) }
    var lastCursor by remember { mutableStateOf<TextFieldValue?>(null) }
    // The "You have" expression the save-as-variable dialog is open for.
    var saving by remember { mutableStateOf<String?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showVariables by remember { mutableStateOf(false) }
    var confirmClearVariables by remember { mutableStateOf(false) }

    // Moving on from a query records it in the history (#20): leaving the app...
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.freeze() }
    // ...or finishing a field's page: with Done, or by choosing what to convert to. Going back
    // from "You have" isn't enough, since "You want" may be about to change too.
    val closeEditor = { done: Boolean ->
        if (done || editing == Answer.Field.WANT && vm.want.isNotBlank()) vm.freeze()
        editing = null
    }
    val insertVariable = { name: String ->
        val text = if (lastEdited == Answer.Field.HAVE) vm.have else vm.want
        val selection = lastCursor?.takeIf { it.text == text }?.selection ?: TextRange(text.length)
        val (newText, cursor) = insertName(text, selection, name)
        if (lastEdited == Answer.Field.HAVE) vm.onHaveChange(newText) else vm.onWantChange(newText)
        lastCursor = TextFieldValue(newText, TextRange(cursor))
        if (name != "_") vm.useVariable(name)
    }
    val openSettings = { vm.freeze(); onOpenSettings() }
    val copy = { text: String ->
        vm.freeze()
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("units", text)))
            snackbar.showSnackbar(copiedText)
        }
        Unit
    }

    editing?.let { field ->
        key(field) {
            FieldPage(
                vm,
                field,
                onCursor = { lastEdited = field; lastCursor = it },
                onNext = { editing = Answer.Field.WANT },
                onClose = closeEditor,
            )
        }
        return
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenHelp) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = stringResource(R.string.help))
                    }
                    IconButton(onClick = openSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (vm.settings.unitSystem != UnitSystem.DEFAULT) {
                item { UnitSystemBanner(vm.settings.unitSystem, openSettings) }
            }
            item {
                QueryFields(
                    vm,
                    onEdit = { editing = it },
                    // Opens neither field. A variable tapped next starts the new query in "You have".
                    onClearBoth = { vm.clearFields(); lastEdited = Answer.Field.HAVE },
                    onOpenHistory = { showHistory = true },
                    onOpenVariables = { showVariables = true },
                )
            }
            item {
                StatusOrResult(vm, onCopy = copy, onSave = { saving = vm.have.trim() })
            }
            if (vm.previousValue != null || vm.variables.isNotEmpty()) {
                item {
                    ReferenceChips(
                        previous = vm.previousValue,
                        previousQuery = vm.history.firstOrNull(),
                        variables = vm.variables,
                        onInsert = insertVariable,
                        onCopy = copy,
                        onDelete = vm::removeVariable,
                    )
                }
            }
        }
    }

    if (showHistory) {
        HistorySheet(
            entries = vm.history,
            onRestore = { vm.restore(it); showHistory = false },
            onDelete = vm::removeHistory,
            onClearAll = { confirmClearHistory = true },
            onDismiss = { showHistory = false },
        )
    }
    if (showVariables) {
        VariablesSheet(
            variables = vm.variables,
            onInsert = { name ->
                insertVariable(name)
                showVariables = false
            },
            onDelete = vm::removeVariable,
            onClearAll = { confirmClearVariables = true },
            onDismiss = { showVariables = false },
        )
    }

    saving?.let { expression ->
        SaveVariableSheet(
            expression = expression,
            existing = { name -> vm.variables.firstOrNull { it.name == name } },
            validate = vm::variableError,
            onSave = { name ->
                vm.saveVariable(name, expression)
                saving = null
                scope.launch { snackbar.showSnackbar(context.getString(R.string.variable_saved, name)) }
            },
            onDismiss = { saving = null },
        )
    }
    if (confirmClearHistory) {
        ConfirmDialog(R.string.clear_history_confirm, onConfirm = { vm.clearHistory(); confirmClearHistory = false }, onDismiss = { confirmClearHistory = false })
    }
    if (confirmClearVariables) {
        ConfirmDialog(R.string.clear_variables_confirm, onConfirm = { vm.clearVariables(); confirmClearVariables = false }, onDismiss = { confirmClearVariables = false })
    }
}

@Composable
private fun QueryFields(
    vm: UnitsViewModel,
    onEdit: (Answer.Field) -> Unit,
    onClearBoth: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenVariables: () -> Unit,
) {
    val error = vm.result?.takeIf { it.isError }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FieldButton(
            stringResource(R.string.you_have), vm.have, error?.takeIf { it.errorField == Answer.Field.HAVE },
            onClick = { onEdit(Answer.Field.HAVE) }, onClear = { vm.onHaveChange("") },
        )
        // History and Variables open their sheets; Swap, the most used, is bigger in the middle.
        // Clear both sits at the end, in line with the fields' own clear buttons. The equal
        // weights on either side keep Swap centered whether or not it is shown.
        Row(
            Modifier.fillMaxWidth().padding(bottom = spaceBelowButtons()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            FilledTonalIconButton(onClick = onOpenHistory) {
                Icon(Icons.Filled.History, contentDescription = stringResource(R.string.history))
            }
            Spacer(Modifier.width(32.dp))
            FilledIconButton(onClick = vm::swap, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SwapVert, contentDescription = stringResource(R.string.swap), Modifier.size(28.dp))
            }
            Spacer(Modifier.width(32.dp))
            FilledTonalIconButton(onClick = onOpenVariables) {
                Icon(Icons.Outlined.Bookmarks, contentDescription = stringResource(R.string.variables))
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                // With one field filled, that field's own button already clears everything.
                if (vm.have.isNotEmpty() && vm.want.isNotEmpty()) {
                    ClearBothButton(onClearBoth)
                }
            }
        }
        FieldButton(
            stringResource(R.string.you_want), vm.want, error?.takeIf { it.errorField == Answer.Field.WANT },
            onClick = { onEdit(Answer.Field.WANT) }, onClear = { vm.onWantChange("") },
        )
    }
}

/**
 * Extra room below the buttons, so they sit midway between the outlines of the two fields: the
 * error line kept under "You have", less the room "You want" already has above its outline for
 * half of its label. Both follow the font size.
 */
@Composable
private fun spaceBelowButtons(): Dp = with(LocalDensity.current) {
    val text = LocalTextStyle.current
    // Large font sizes scale unevenly; text keeps its line height in proportion to its font size.
    val errorLine = text.fontSize.toDp() * (text.lineHeight.value / text.fontSize.value)
    val labelHalf = MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2
    SupportingLineTop + errorLine - labelHalf
}

private val SupportingLineTop = 4.dp

/**
 * "You have" or "You want" on the main screen. It looks like a text field but opens
 * [FieldPage], where the suggestions have room above the keyboard.
 */
@Composable
private fun FieldButton(label: String, text: String, error: ResultView?, onClick: () -> Unit, onClear: () -> Unit) {
    val description = if (text.isEmpty()) label else "$label: $text"
    Column {
        Box {
            OutlinedTextField(
                value = text,
                onValueChange = {},
                readOnly = true,
                label = { Text(label) },
                singleLine = true,
                isError = error != null,
                trailingIcon = if (text.isEmpty()) null else { { Spacer(Modifier.size(48.dp)) } },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics {},
            )
            // The outline starts 8 dp down, below the room for the label.
            Box(
                Modifier.matchParentSize().padding(top = 8.dp).clip(MaterialTheme.shapes.extraSmall)
                    .clickable(onClickLabel = stringResource(R.string.edit), role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = description },
            )
            Box(Modifier.align(Alignment.CenterEnd).padding(top = 8.dp)) { ClearButton(text.isNotEmpty(), onClear) }
        }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = SupportingLineTop)) { SupportingLine(error) }
    }
}

/**
 * Typing "You have" or "You want", on a page of its own: the text, its result or error, and the
 * units that match in all the space above the keyboard.
 *
 * The list holds names starting with or containing the word at the cursor. For "You want" those
 * that fit "You have" come first, and all of them are listed while the field is empty. Picking
 * one replaces only that word, followed by a space, which ends the word and so clears the list.
 * The page stays open to go on typing, until the keyboard's Enter or Back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldPage(
    vm: UnitsViewModel,
    field: Answer.Field,
    onCursor: (TextFieldValue) -> Unit,
    onNext: () -> Unit,
    onClose: (done: Boolean) -> Unit,
) {
    val isHave = field == Answer.Field.HAVE
    val title = stringResource(if (isHave) R.string.you_have else R.string.you_want)
    val text = if (isHave) vm.have else vm.want
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val change = { new: TextFieldValue ->
        val edited = new.text != value.text
        value = new
        onCursor(new)
        if (edited) { if (isHave) vm.onHaveChange(new.text) else vm.onWantChange(new.text) }
    }
    // Changes the text other than by typing, such as with a picked unit. Until the text field has
    // taken it over, on the next recomposition, the keyboard may still report its unfinished word
    // ("jou"), which would undo the pick ("joule").
    var replacing by remember { mutableStateOf(false) }
    val replace = { new: TextFieldValue -> replacing = true; change(new) }
    if (replacing) SideEffect { replacing = false }
    // As the page closes, the text field reports the keyboard's unfinished word once more, which
    // must not change the text any more.
    var closed by remember { mutableStateOf(false) }
    val leave = {
        // Without the space after a picked unit, coming back lists units for that word again.
        val trimmed = value.text.trimEnd()
        if (trimmed != value.text) change(TextFieldValue(trimmed, TextRange(minOf(value.selection.end, trimmed.length))))
        closed = true
    }
    val close = { done: Boolean -> leave(); onClose(done) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus(); onCursor(value) }
    BackHandler { close(false) }

    val cursor = value.selection.start
    val word = if (value.selection.collapsed) Completer.prefixAt(value.text, cursor) else null
    val whole = value.selection.collapsed && Completer.isWholeUnit(value.text, cursor)
    val fitting = vm.compatible.takeIf { !isHave && whole }
    val completer = vm.completer
    val units = vm.matches
    val listState = rememberLazyListState()
    DisposableEffect(Unit) { onDispose { vm.clearMatches() } }
    LaunchedEffect(completer, word, fitting) { vm.listMatches(word ?: if (fitting != null) "" else null, fitting) }
    LaunchedEffect(units) { listState.scrollToItem(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { close(false) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            val result = vm.result
            val error = result?.takeIf { it.isError && it.errorField == field }
            // With "You want" filled in, a changed "You have" can be all there is to do.
            val next = isHave && vm.want.isBlank()
            OutlinedTextField(
                value = value,
                onValueChange = { if (!closed && !replacing) change(it) },
                placeholder = { Text(stringResource(if (isHave) R.string.you_have_hint else R.string.you_want_hint)) },
                singleLine = true,
                isError = error != null,
                supportingText = {
                    // Always one line, so the list below doesn't move.
                    if (error != null || result == null || result.isError) SupportingLine(error)
                    else Text("= ${result.headline}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                trailingIcon = { ClearButton(value.text.isNotEmpty()) { replace(TextFieldValue("")) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = if (next) ImeAction.Next else ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onNext = { leave(); onNext() }, onDone = { close(true) }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus)
                    .semantics { contentDescription = title },
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
                // Between words, or at the start of a variable's name.
                if ((word == null || word.startsWith("_")) && (vm.previousValue != null || vm.variables.isNotEmpty())) {
                    item(key = "variables") {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            ReferenceChips(
                                previous = vm.previousValue,
                                previousQuery = vm.history.firstOrNull(),
                                variables = vm.variables,
                                onInsert = { name ->
                                    val (newText, newCursor) =
                                        if (word == null) insertName(value.text, value.selection, name)
                                        else Completer.replaceWord(value.text, cursor, name)
                                    replace(TextFieldValue(newText, TextRange(newCursor)))
                                    if (name != "_") vm.useVariable(name)
                                },
                                onCopy = null,
                                onDelete = vm::removeVariable,
                            )
                        }
                    }
                }
                val fits = units.count { it.compatible }
                if (fits > 0) {
                    item(key = "compatible") {
                        val count = vm.compatible?.entries?.size ?: 0
                        val have = vm.have.trim()
                        ListHeading(
                            if (word == null) stringResource(R.string.compatible_with_count, have, count)
                            else stringResource(R.string.compatible_with, have),
                        )
                    }
                }
                itemsIndexed(units, key = { _, s -> "unit " + s.name }) { i, s ->
                    Column {
                        if (i == fits && fits > 0) {
                            HorizontalDivider(Modifier.padding(top = 4.dp))
                            ListHeading(stringResource(R.string.other_units))
                        }
                        SuggestionRow(s) {
                            val (newText, newCursor) = Completer.insertPicked(value.text, cursor, s)
                            replace(TextFieldValue(newText, TextRange(newCursor)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(s: Completer.Suggestion, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (s.kind == Completer.Kind.PREFIX) "${s.name}-" else s.name,
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                s.definition,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        kindLabel(s.kind)?.let {
            Text(stringResource(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun kindLabel(kind: Completer.Kind): Int? = when (kind) {
    Completer.Kind.UNIT -> null
    Completer.Kind.PREFIX -> R.string.kind_prefix
    Completer.Kind.FUNCTION -> R.string.kind_function
    Completer.Kind.UNIT_LIST -> R.string.kind_unit_list
}

/**
 * The line under a text field. It is always present, blank when there is no error, so the
 * field keeps the same height and nothing below it moves when an error comes and goes.
 */
@Composable
private fun SupportingLine(error: ResultView?) {
    Text(error?.let(::errorMessage) ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private fun errorMessage(r: ResultView): String = when (r.kind) {
    Answer.Kind.CONFORMABILITY_ERROR -> {
        // details hold the reduced forms of both sides, e.g. "3 kg" and "1 m"; drop the numbers.
        // A pure denominator keeps its 1: "1 / s" stays "1 / s", not "/ s".
        val dims = r.details.map { d ->
            val units = d.substringBefore(' ').toDoubleOrNull()?.let { d.substringAfter(' ') } ?: d
            if (units.startsWith("/")) "1 $units" else units
        }
        if (dims.size == 2) "Conformability error: ${dims[0]} vs ${dims[1]}" else "Conformability error"
    }
    else -> {
        val where = if (r.errorPosition >= 0) " (at character ${r.errorPosition})" else ""
        r.headline.substringAfter("': ") + where
    }
}

@Composable
private fun ListHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
    )
}

@Composable
private fun ClearButton(visible: Boolean, onClick: () -> Unit) {
    if (visible) {
        IconButton(onClick = onClick) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear)) }
    }
}

/** Clears both fields. Holding it shows its name, since the icon alone may not say so. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClearBothButton(onClick: () -> Unit) {
    val name = stringResource(R.string.clear_both)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(name) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick = onClick) {
            Icon(Icons.Filled.ClearAll, contentDescription = name, tint = MaterialTheme.colorScheme.onSurfaceVariant) // as in the fields
        }
    }
}

/**
 * The active unit system on its own line above the fields, like the prompt prefix GNU units
 * shows ("(Gaussian) You have:"). Only shown for systems other than SI; tapping opens Settings.
 */
@Composable
private fun UnitSystemBanner(system: UnitSystem, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Straighten, contentDescription = null, Modifier.size(18.dp))
            Text(
                stringResource(R.string.system_active, stringResource(system.label)),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun StatusOrResult(vm: UnitsViewModel, onCopy: (String) -> Unit, onSave: () -> Unit) {
    when (val s = vm.status) {
        DatabaseStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(12.dp))
            Text(stringResource(R.string.loading, "definitions.units"), style = MaterialTheme.typography.bodyMedium)
        }
        is DatabaseStatus.Ready -> {
            val r = vm.result?.takeUnless { it.isError }
            AnimatedVisibility(visible = r != null) {
                if (r != null) ResultCard(r, onCopy, onSave)
            }
            if (r == null) {
                Text(
                    stringResource(R.string.loaded, s.units, s.prefixes, s.functions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ResultCard(r: ResultView, onCopy: (String) -> Unit, onSave: () -> Unit) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                r.label?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text(r.headline, style = MaterialTheme.typography.headlineSmall)
                for (line in r.details) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { onCopy(r.headline) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy))
            }
            // Saves "You have" (never the conversion) as a variable, like GNU units' _name = expr.
            IconButton(onClick = onSave) {
                Icon(Icons.Outlined.BookmarkAdd, contentDescription = stringResource(R.string.save_variable))
            }
        }
    }
}

/** A row that is deleted by swiping it away in either direction. */
@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterEnd) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        onDismiss = { onDelete() },
    ) { Surface { Column { content() } } }
}

/**
 * `_` and the variables as one line of chips under the result, `_` first. Tapping a chip
 * inserts its name; holding it shows its value, with Copy (and Delete for a variable).
 */
@Composable
private fun ReferenceChips(
    previous: String?,
    previousQuery: HistoryEntry?,
    variables: List<Variable>,
    onInsert: (String) -> Unit,
    onCopy: ((String) -> Unit)?,
    onDelete: (String) -> Unit,
) {
    // GNU units calls these runtime variables, `_` included ("the special variable '_'").
    Column {
        Text(
            stringResource(R.string.variables),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (previous != null) {
                item(key = "_") {
                    // `_` is the previous result, as in GNU units; the menu says which query it came from.
                    val from = previousQuery?.let { if (it.want.isEmpty()) it.have else "${it.have} → ${it.want}" }
                    NameChip(
                        "_", "_ = $previous", from,
                        onInsert = { onInsert("_") }, onCopy = onCopy?.let { { it(previous) } }, onDelete = null,
                        value = previous,
                    )
                }
            }
            items(variables, key = { it.name }) { v ->
                NameChip(v.name, "${v.name} = ${v.expression}", null, onInsert = { onInsert(v.name) }, onCopy = onCopy?.let { { it(v.expression) } }, onDelete = { onDelete(v.name) })
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NameChip(
    name: String,
    definition: String,
    detail: String?,
    onInsert: () -> Unit,
    onCopy: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    value: String? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (name == "_") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.combinedClickable(onClick = onInsert, onLongClick = { menu = true }),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                // `_` alone looks like a blank chip, so it shows the value it stands for.
                value?.let {
                    Text(
                        it,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp),
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(definition, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            HorizontalDivider()
            onCopy?.let { DropdownMenuItem(text = { Text(stringResource(R.string.copy)) }, onClick = { menu = false; it() }) }
            onDelete?.let { DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; it() }) }
        }
    }
}

/** A bottom sheet's title with its Clear all button. */
@Composable
private fun SheetHeader(title: Int, onClearAll: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (onClearAll != null) {
            TextButton(onClick = onClearAll, contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
                Icon(Icons.Filled.ClearAll, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.clear_all))
            }
        }
    }
}

/** The whole history, newest first, one line per query. Tap restores a query; swipe deletes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    entries: List<HistoryEntry>,
    onRestore: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetHeader(R.string.history, onClearAll.takeIf { entries.isNotEmpty() })
        if (entries.isEmpty()) EmptySheetText(R.string.history_empty)
        LazyColumn {
            itemsIndexed(entries, key = { _, e -> e.id }) { i, e ->
                SwipeToDelete(onDelete = { onDelete(e) }) {
                    SheetRow(
                        tag = if (i == 0) "_" else "",
                        text = if (e.want.isEmpty()) e.have else "${e.have} → ${e.want}",
                        trailing = e.result,
                        onClick = { onRestore(e) },
                    )
                }
            }
        }
    }
}

/** Every variable, most recent first. Tap inserts its name; swipe deletes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VariablesSheet(
    variables: List<Variable>,
    onInsert: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetHeader(R.string.variables, onClearAll.takeIf { variables.isNotEmpty() })
        if (variables.isEmpty()) EmptySheetText(R.string.variables_empty)
        LazyColumn {
            items(variables, key = { it.name }) { v ->
                SwipeToDelete(onDelete = { onDelete(v.name) }) {
                    SheetRow(tag = null, text = "${v.name} = ${v.expression}", trailing = null, onClick = { onInsert(v.name) })
                }
            }
        }
    }
}

@Composable
private fun EmptySheetText(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

/** One dense line: an optional tag column, the text, and a right-aligned result. */
@Composable
private fun SheetRow(tag: String?, text: String, trailing: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (tag != null) {
            Text(
                tag,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(12.dp),
            )
        }
        Text(text, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/**
 * Names "You have"'s expression as a variable. The name is checked as it is typed, with
 * GNU units' messages; an existing name is replaced only with the Replace button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaveVariableSheet(
    expression: String,
    existing: (String) -> Variable?,
    validate: suspend (String, String) -> String?,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val full = "_" + name.trim().removePrefix("_")
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(full) { error = if (name.isBlank()) null else validate(full, expression) }
    val replaces = existing(full)
    val canSave = name.isNotBlank() && error == null
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.save_variable), style = MaterialTheme.typography.titleMedium)
            Text(
                "${if (name.isBlank()) "_name" else full} = $expression",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.save_variable_name)) },
                prefix = { Text("_", fontFamily = FontFamily.Monospace) },
                singleLine = true,
                isError = error != null,
                supportingText = {
                    Text(
                        error ?: replaces?.let { stringResource(R.string.variable_replaces, it.name, it.expression) }
                            ?: stringResource(R.string.variable_hint),
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(full) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = { onSave(full) }, enabled = canSave) {
                    Text(stringResource(if (replaces != null) R.string.replace else R.string.save))
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.clear_all)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * [text] with [name] put in place of [selection], and the cursor after it. A space goes
 * before the name unless it follows a space or `(` (after a unit name it is needed: `m_x`
 * would be one name, as GNU units reads it), and after it before a name or number.
 */
internal fun insertName(text: String, selection: TextRange, name: String): Pair<String, Int> {
    val before = text.substring(0, selection.min)
    val after = text.substring(selection.max)
    val lead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() != '(') " " else ""
    val trail = if (after.isNotEmpty() && (after.first().isLetterOrDigit() || after.first() == '_')) " " else ""
    return before + lead + name + trail + after to before.length + lead.length + name.length
}
