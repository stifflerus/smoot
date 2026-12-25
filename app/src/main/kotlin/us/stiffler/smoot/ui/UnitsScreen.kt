package us.stiffler.smoot.ui

import android.content.ClipData
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.HistoryEntry
import us.stiffler.smoot.Variable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun UnitsScreen(
    vm: UnitsViewModel,
    onOpenSettings: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenUnits: () -> Unit = {},
    /** The field to open right away for typing, if any. */
    startIn: Answer.Field? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val copiedText = stringResource(R.string.copied)
    // The field open on its own page for typing, or null on the main screen.
    var editing by rememberSaveable { mutableStateOf(startIn) }
    // The suggestion whose details are open over the field's page. The holder keeps what that page
    // remembers, such as the cursor, meanwhile.
    var details by rememberSaveable { mutableStateOf<String?>(null) }
    val fieldPages = rememberSaveableStateHolder()
    var confirmClearHistory by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showVariables by rememberSaveable { mutableStateOf(false) }
    // The variable open in the editor: its name, or "" for a new one. The panel is back after it.
    var editingVariable by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept here because deleting in the editor offers Undo in the panel.
    val variablesSnackbar = remember { SnackbarHostState() }
    val offerVariableUndo = rememberUndo(variablesSnackbar)
    val resources = LocalResources.current
    val deleteVariable = { name: String -> offerVariableUndo(resources.getString(R.string.variable_deleted, name), vm.removeVariable(name)) }

    // Returning from a field's page to the main screen, with Enter or Back, records the query it
    // shows: a conversion, or a definition while "You want" is empty.
    val closeEditor = { vm.freeze(); editing = null }
    // Enter in "You have": its page shrinks back first, and then "You want" grows.
    var wantNext by rememberSaveable { mutableStateOf(false) }
    // Leaving the app records what the main screen shows, if it isn't recorded yet, but not a
    // query that is still being typed.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (editing == null) vm.freeze() }
    val openSettings = { vm.freeze(); onOpenSettings() }
    val copy = { text: String ->
        vm.freeze()
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("units", text)))
            snackbar.showSnackbar(copiedText)
        }
        Unit
    }

    details?.let {
        UnitDetailsScreen(vm, it, onBack = { details = null }, onUse = null)
        return
    }
    editingVariable?.let { name ->
        VariableEditor(vm, name.ifEmpty { null }, onDelete = { deleteVariable(name) }, onClose = { editingVariable = null })
        return
    }

    val pages = updateTransition(editing, label = "page")
    LaunchedEffect(wantNext) {
        if (!wantNext) return@LaunchedEffect
        delay(SHRINK_MS)
        wantNext = false
        if (editing == null) editing = Answer.Field.WANT
    }
    SharedTransitionLayout {
        pages.AnimatedContent(
            // Only the box moves, over a main screen that stays as it is.
            transitionSpec = { EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished using null },
        ) { field ->
            if (field != null) {
                fieldPages.SaveableStateProvider(field.name) {
                    FieldPage(
                        vm,
                        field,
                        // While the page shrinks, Enter does nothing more.
                        onNext = { if (editing == field) { fieldPages.removeState(field.name); wantNext = true; editing = null } },
                        onClose = { if (editing == field) { fieldPages.removeState(field.name); closeEditor() } },
                        onDetails = { details = it },
                        modifier = Modifier.growing(field, isPage = true, this@SharedTransitionLayout, this@AnimatedContent),
                        fieldModifier = Modifier.staying(field, this@SharedTransitionLayout, this@AnimatedContent),
                    )
                }
                return@AnimatedContent
            }
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { AppName(onClick = { showAbout = true }) },
                        actions = {
                            TooltipIconButton(Icons.AutoMirrored.Outlined.MenuBook, stringResource(R.string.units), onClick = { vm.freeze(); onOpenUnits() })
                            TooltipIconButton(Icons.AutoMirrored.Filled.HelpOutline, stringResource(R.string.help), onClick = onOpenHelp)
                            TooltipIconButton(Icons.Filled.Settings, stringResource(R.string.settings), onClick = openSettings)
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
                            onClearBoth = vm::clearFields, // opens neither field
                            onOpenHistory = { showHistory = true },
                            onOpenVariables = { showVariables = true },
                            boxModifier = { Modifier.growing(it, isPage = false, this@SharedTransitionLayout, this@AnimatedContent) },
                            fieldModifier = { Modifier.staying(it, this@SharedTransitionLayout, this@AnimatedContent) },
                        )
                    }
                    item {
                        StatusOrResult(vm, onCopy = copy)
                    }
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
            vm,
            variablesSnackbar,
            onEdit = { editingVariable = it },
            onDelete = deleteVariable,
            onDismiss = {
                variablesSnackbar.currentSnackbarData?.dismiss() // or it would wait for the panel to open again
                showVariables = false
            },
        )
    }
    if (showAbout) AboutSheet(onDismiss = { showAbout = false })
    if (confirmClearHistory) {
        ConfirmDialog(R.string.clear_history_confirm, onConfirm = { vm.clearHistory(); confirmClearHistory = false }, onDismiss = { confirmClearHistory = false })
    }
}

/** The app's name, which opens the About panel. */
@Composable
private fun AppName(onClick: () -> Unit) {
    Box(
        Modifier.offset(x = (-8).dp).clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.about_open), role = Role.Button, onClick = onClick)
            .minimumInteractiveComponentSize().padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(stringResource(R.string.app_name)) }
}

@Composable
private fun QueryFields(
    vm: UnitsViewModel,
    onEdit: (Answer.Field) -> Unit,
    onClearBoth: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenVariables: () -> Unit,
    boxModifier: @Composable (Answer.Field) -> Modifier,
    fieldModifier: @Composable (Answer.Field) -> Modifier,
) {
    // The box at fault is outlined in red; the message is below, in place of the result.
    val errorField = vm.result?.takeIf { it.isError }?.errorField
    Column {
        FieldButton(
            stringResource(R.string.you_have), vm.have, isError = errorField == Answer.Field.HAVE,
            onClick = { onEdit(Answer.Field.HAVE) }, onClear = { vm.onHaveChange("") },
            boxModifier = boxModifier(Answer.Field.HAVE), fieldModifier = fieldModifier(Answer.Field.HAVE),
        )
        // History and Variables open their sheets; Swap, the most used, is bigger in the middle.
        // Clear both sits at the end, in line with the fields' own clear buttons. The equal
        // weights on either side keep Swap centered whether or not it is shown.
        Row(
            Modifier.fillMaxWidth().padding(top = spaceAboveButtons(), bottom = ButtonGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            val history = stringResource(R.string.history)
            WithTooltip(history) {
                FilledTonalIconButton(onClick = onOpenHistory) { Icon(Icons.Filled.History, contentDescription = history) }
            }
            Spacer(Modifier.width(32.dp))
            val swap = stringResource(R.string.swap)
            WithTooltip(swap) {
                FilledIconButton(onClick = vm::swap, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SwapVert, contentDescription = swap, Modifier.size(28.dp))
                }
            }
            Spacer(Modifier.width(32.dp))
            val variables = stringResource(R.string.variables)
            WithTooltip(variables) {
                FilledTonalIconButton(onClick = onOpenVariables) { Icon(Icons.Outlined.Bookmarks, contentDescription = variables) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                // With one field filled, that field's own button already clears everything.
                if (vm.have.isNotEmpty() && vm.want.isNotEmpty()) {
                    TooltipIconButton(Icons.Filled.ClearAll, stringResource(R.string.clear_both), onClick = onClearBoth)
                }
            }
        }
        FieldButton(
            stringResource(R.string.you_want), vm.want, isError = errorField == Answer.Field.WANT,
            onClick = { onEdit(Answer.Field.WANT) }, onClear = vm::clearWant,
            boxModifier = boxModifier(Answer.Field.WANT), fieldModifier = fieldModifier(Answer.Field.WANT),
        )
    }
}

/**
 * Room above the buttons that puts them midway between the outlines of the two fields: "You want"
 * already has some above its outline, for half of its label, which follows the font size.
 */
@Composable
private fun spaceAboveButtons(): Dp =
    ButtonGap + with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }

private val ButtonGap = 8.dp

/**
 * "You have" or "You want" on the main screen. It looks like a text field but opens
 * [FieldPage], where the suggestions have room above the keyboard.
 */
@Composable
private fun FieldButton(
    label: String, text: String, isError: Boolean, onClick: () -> Unit, onClear: () -> Unit, boxModifier: Modifier, fieldModifier: Modifier,
) {
    val description = if (text.isEmpty()) label else "$label: $text"
    Box {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            minLines = EXPRESSION_LINES,
            isError = isError,
            trailingIcon = if (text.isEmpty()) null else { { Spacer(Modifier.size(48.dp)) } },
            textStyle = monospace(),
            visualTransformation = BreakBetweenTokens,
            modifier = Modifier.fillMaxWidth().then(fieldModifier).focusProperties { canFocus = false }.clearAndSetSemantics {},
        )
        // The outline starts 8 dp down, below the room for the label.
        Box(Modifier.matchParentSize().padding(top = 8.dp).then(boxModifier))
        Box(
            Modifier.matchParentSize().padding(top = 8.dp).clip(MaterialTheme.shapes.extraSmall)
                .clickable(onClickLabel = stringResource(R.string.edit), role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
        )
        Box(Modifier.align(Alignment.CenterEnd).padding(top = 8.dp)) { ClearButton(label, text.isNotEmpty(), onClear) }
    }
}

/**
 * How long "You have" shrinks before "You want" grows. The spring looks finished by then but still
 * settles, so the first page is there to hand the keyboard over, which would otherwise close and reopen.
 */
private const val SHRINK_MS = 350L

/** Leaves the clipping to the page itself: the clip in the overlay is a frame behind and would cut off the outline. */
@OptIn(ExperimentalSharedTransitionApi::class)
private object NoOverlayClip : SharedTransitionScope.OverlayClip {
    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState, bounds: Rect, layoutDirection: LayoutDirection, density: Density,
    ): Path? = null
}

/** The box of [field] on the main screen and its page, which grow and shrink into each other. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.growing(field: Answer.Field, isPage: Boolean, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope): Modifier = with(shared) {
    val shape = MaterialTheme.shapes.extraSmall
    // The page has the color of the main screen, so its edge shows only by an outline.
    val moving = visibility.transition.run { currentState != targetState }
    val edge = if (moving) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape) else Modifier
    // The page covers the main screen from the start; only what is on it fades.
    this@growing.sharedBounds(
        rememberSharedContentState("page " + field.name), visibility, EnterTransition.None, ExitTransition.None,
        resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds, clipInOverlayDuringTransition = NoOverlayClip,
    )
        .clip(shape)
        .then(if (isPage) Modifier.background(MaterialTheme.colorScheme.background).then(edge) else Modifier)
        .then(with(visibility) { Modifier.animateEnterExit(fadeIn(), fadeOut()) })
}

/** The text field of [field], which moves between its place on the main screen and on its page. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.staying(field: Answer.Field, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope): Modifier = with(shared) {
    this@staying.sharedBounds(
        rememberSharedContentState("field " + field.name), visibility,
        resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds, zIndexInOverlay = 1f,
    )
}

/** Typing "You have" or "You want" on its [ExpressionPage]. */
@Composable
private fun FieldPage(
    vm: UnitsViewModel,
    field: Answer.Field,
    onNext: () -> Unit,
    onClose: () -> Unit,
    onDetails: (String) -> Unit,
    modifier: Modifier,
    fieldModifier: Modifier,
) {
    val isHave = field == Answer.Field.HAVE
    val error = vm.result?.takeIf { it.isError && it.errorField == field }
    ExpressionPage(
        vm,
        title = stringResource(if (isHave) R.string.you_have else R.string.you_want),
        text = if (isHave) vm.have else vm.want,
        onChange = if (isHave) vm::onHaveChange else vm::onWantChange,
        // Errors only: the answer is for the main screen.
        error = error?.let { errorParts(it).message },
        hint = stringResource(if (isHave) R.string.you_have_hint else R.string.you_want_hint),
        onClose = onClose,
        // With "You want" filled in, a changed "You have" can be all there is to do.
        onNext = onNext.takeIf { isHave && vm.want.isBlank() },
        fitting = !isHave,
        onDetails = onDetails,
        modifier = modifier,
        fieldModifier = fieldModifier,
    )
}

/**
 * The units and variables to choose from while typing the expression [value].
 *
 * It holds the names starting with or containing the word at the cursor, variables first. With
 * [fitting], for "You want", units that fit "You have" come before the others, and all of them are
 * listed while the field is empty. Picking a name replaces only that word and calls [onReplace] with
 * the new value and, except for a prefix, the text up to the end of the name. While that is [picked]
 * and the cursor is still there, the name is finished and the list is clear, as it is between words.
 * Then `_` and the variables are in one line at the top. [exclude] is a variable to leave out: the one whose value is being typed. Without [withVariables]
 * there are only units. Holding a unit
 * calls [onDetails], if given, with its name.
 */
@Composable
internal fun NameList(
    vm: UnitsViewModel,
    value: TextFieldValue,
    picked: String?,
    fitting: Boolean,
    onReplace: (TextFieldValue, picked: String?) -> Unit,
    modifier: Modifier = Modifier,
    exclude: String? = null,
    withVariables: Boolean = true,
    onDetails: ((String) -> Unit)? = null,
) {
    val cursor = value.selection.start
    val typing = value.selection.collapsed && (picked == null || !Completer.isFinished(value.text, cursor, picked))
    val word = if (typing) Completer.prefixAt(value.text, cursor) else null
    val whole = typing && Completer.isWholeUnit(value.text, cursor)
    val compatible = vm.compatible.takeIf { fitting && whole }
    val completer = vm.completer
    val units = vm.matches
    val variables = if (withVariables) vm.variables.filter { it.name != exclude } else emptyList()
    val matching = if (word == null) emptyList() else variables.filter { matchesVariable(it.name, word) }
    val listState = rememberLazyListState()
    DisposableEffect(Unit) { onDispose { vm.clearMatches() } }
    LaunchedEffect(completer, word, compatible) { vm.listMatches(word ?: if (compatible != null) "" else null, compatible) }
    LaunchedEffect(units) { listState.scrollToItem(0) }
    val pick = { s: Completer.Suggestion ->
        val (newText, newCursor) = Completer.insertPicked(value.text, cursor, s)
        // For a function, the cursor is past its parenthesis.
        val upToName = newText.substring(0, newCursor).removeSuffix("(").trimEnd()
        onReplace(TextFieldValue(newText, TextRange(newCursor)), upToName.takeIf { s.kind != Completer.Kind.PREFIX })
    }

    LazyColumn(modifier, state = listState) {
        if (withVariables && word == null && (vm.previousValue != null || variables.isNotEmpty())) {
            item(key = "variables") {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    ReferenceChips(
                        previous = vm.previousValue,
                        previousQuery = vm.history.firstOrNull(),
                        variables = variables,
                        onInsert = { name ->
                            val (newText, newCursor) = insertName(value.text, value.selection, name)
                            onReplace(TextFieldValue(newText, TextRange(newCursor)), newText.substring(0, newCursor))
                            if (name != "_") vm.useVariable(name)
                        },
                    )
                }
            }
        }
        items(matching, key = { "variable " + it.name }) { v ->
            NameRow(v.name, v.expression, stringResource(R.string.kind_variable)) {
                pick(Completer.Suggestion(v.name, Completer.Kind.UNIT, v.expression))
                vm.useVariable(v.name)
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
                val name = if (s.kind == Completer.Kind.PREFIX) "${s.name}-" else s.name
                // A variable that fits is among the compatible names, which come without its value.
                val variable = variables.firstOrNull { it.name == s.name }
                val kind = if (variable != null) R.string.kind_variable else kindLabel(s.kind)
                val hold = if (onDetails == null || variable != null) null else { { onDetails(name) } }
                NameRow(name, AnnotatedString(variable?.expression ?: s.definition), kind?.let { stringResource(it) }, onHold = hold, custom = s.custom) { pick(s) }
            }
        }
    }
}

/**
 * The field after an edit from [old] to [new], with parentheses as in code editors: typing a `(`
 * adds its `)`, typing a `)` that is already there steps over it, and deleting the `(` of an empty
 * pair deletes both. The text up to the cursor is always that of [new].
 */
internal fun typed(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    val at = old.selection.min
    return when {
        Completer.opensParentheses(old.text, at, old.selection.max, new.text) ->
            TextFieldValue(new.text.replaceRange(at + 1, at + 1, ")"), TextRange(at + 1))
        !old.selection.collapsed -> new
        Completer.closesTwice(old.text, at, new.text) -> TextFieldValue(old.text, TextRange(at + 1))
        Completer.opensNothing(old.text, at, new.text) -> TextFieldValue(old.text.removeRange(at - 1, at + 1), TextRange(at - 1))
        else -> new
    }
}

/** True if [word], being typed, is the start of the variable [name], with or without its underscore. */
private fun matchesVariable(name: String, word: String) =
    name.startsWith(word, ignoreCase = true) || name.drop(1).startsWith(word, ignoreCase = true)

@Composable
internal fun NameRow(name: String, definition: String, kind: String?, modifier: Modifier = Modifier, onClick: () -> Unit) =
    NameRow(name, AnnotatedString(definition), kind, modifier, onClick = onClick)

/** A unit or variable: its name, its definition below, and at the end what [kind] it is and whether it is the user's own. Holding it calls [onHold], which shows its details. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NameRow(
    name: String,
    definition: AnnotatedString,
    kind: String?,
    modifier: Modifier = Modifier,
    onHold: (() -> Unit)? = null,
    custom: Boolean = false,
    onClick: () -> Unit,
) {
    val clicks = if (onHold == null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.combinedClickable(
        role = Role.Button, onLongClickLabel = stringResource(R.string.show_details), onLongClick = onHold, onClick = onClick,
    )
    Row(
        modifier.fillMaxWidth().then(clicks).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Monospace,
                maxLines = compactLines(),
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                definition,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = compactLines(),
                overflow = TextOverflow.Ellipsis,
            )
        }
        kind?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
        if (custom) CustomMark(Modifier.padding(start = 8.dp))
    }
}

/** Marks one of the user's own units among the built-in ones. */
@Composable
internal fun CustomMark(modifier: Modifier = Modifier) {
    Surface(
        modifier, shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(stringResource(R.string.kind_custom), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

private fun kindLabel(kind: Completer.Kind): Int? = when (kind) {
    Completer.Kind.UNIT -> null
    Completer.Kind.PREFIX -> R.string.kind_prefix
    Completer.Kind.FUNCTION, Completer.Kind.BUILTIN_FUNCTION -> R.string.kind_function
    Completer.Kind.UNIT_LIST -> R.string.kind_unit_list
}

/**
 * The message under a text field. Two lines are always kept for it, even when there is none, so
 * nothing below moves as an error comes, wraps and goes. One that needs more, as in very large
 * text, gets it rather than being cut off.
 */
@Composable
internal fun SupportingText(text: String?, minLines: Int = 2, maxLines: Int = Int.MAX_VALUE) =
    Text(
        text.orEmpty(), minLines = minLines, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.announced(text, afterPause = true, merge = false),
    )

/** Has screen readers say what is wrong in a text field, instead of only that something is. */
internal fun Modifier.errorMessage(message: String?): Modifier =
    if (message == null) this else semantics { error(message) }

/**
 * The most lines for a text that is cut off to keep its list compact. Large text, which fits
 * fewer characters on a line, gets a second one.
 */
@Composable
private fun compactLines(): Int = if (LocalDensity.current.fontScale >= LARGE_FONT_SCALE) 2 else 1

private const val LARGE_FONT_SCALE = 1.3f

/** An error in the parts that a result has: its [type], [text] and [notes]. */
private class ErrorParts(@param:StringRes val type: Int, val text: String, val notes: List<String>, val message: String)

/** [ErrorParts.message] is the short form for the entry pages, where the field itself is in view. */
private fun errorParts(r: ResultView): ErrorParts {
    if (r.kind == Answer.Kind.CONFORMABILITY_ERROR) {
        // notes hold the reduced forms of both sides, e.g. "3 kg" and "1 m"; drop the numbers.
        // A pure denominator keeps its 1: "1 / s" stays "1 / s", not "/ s".
        val sides = r.notes.joinToString(" vs ") { d ->
            val units = d.substringBefore(' ').toDoubleOrNull()?.let { d.substringAfter(' ') } ?: d
            if (units.startsWith("/")) "1 $units" else units
        }
        return ErrorParts(R.string.error_conformability, sides, emptyList(), "Conformability error: $sides")
    }
    // The first line says what is wrong. Others, such as the units a list can't mix, are details.
    val lines = r.headline.substringAfter("': ").lines()
    val where = if (r.errorPosition >= 0) " (at character ${r.errorPosition})" else ""
    val text = lines.first().replaceFirstChar(Char::uppercaseChar) + where
    val type = if (r.errorField == Answer.Field.WANT) R.string.error_in_want else R.string.error_in_have
    return ErrorParts(type, text, lines.drop(1), text)
}

@Composable
internal fun ListHeading(text: String) {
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
internal fun ClearButton(field: String, visible: Boolean, onClick: () -> Unit) {
    if (visible) TooltipIconButton(Icons.Filled.Clear, stringResource(R.string.clear_field, field), onClick = onClick)
}

/** The title in a screen's top bar, which screen readers can jump to as a heading. */
@Composable
internal fun ScreenTitle(text: String, fontFamily: FontFamily? = null) =
    Text(text, fontFamily = fontFamily, modifier = Modifier.semantics { heading() })

/** Has screen readers say [title] when this screen takes the place of another. */
internal fun Modifier.screen(title: String): Modifier = semantics { paneTitle = title }

@Composable
internal fun BackButton(onClick: () -> Unit) {
    TooltipIconButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = LocalContentColor.current, onClick = onClick)
}

/** Shows [name] when [button] is held, since an icon alone may not say what it does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WithTooltip(name: String, button: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(name) } },
        state = rememberTooltipState(),
        content = button,
    )
}

@Composable
internal fun TooltipIconButton(
    icon: ImageVector,
    name: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, // as in the fields
    onClick: () -> Unit,
) {
    WithTooltip(name) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = name, tint = tint)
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
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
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
private fun StatusOrResult(vm: UnitsViewModel, onCopy: (String) -> Unit) {
    when (val s = vm.status) {
        DatabaseStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(12.dp))
            Text(stringResource(R.string.loading, "definitions.units"), style = MaterialTheme.typography.bodyMedium)
        }
        is DatabaseStatus.Ready -> {
            val r = vm.result
            Box(Modifier.announced(r?.let { spokenResult(it) })) {
                // The box has to be there before the result, so AnimatedVisibility goes inside it.
                AnimatedVisibility(visible = r != null) {
                    if (r != null) ResultCard(r, onCopy)
                }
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

/** The name of a kind of result, shown above every one, or null for errors, which [errorParts] names. */
@StringRes
private fun resultType(kind: Answer.Kind): Int? = when (kind) {
    Answer.Kind.CONVERSION -> R.string.result_conversion
    Answer.Kind.RECIPROCAL -> R.string.result_reciprocal
    Answer.Kind.FUNCTION -> R.string.result_nonlinear
    Answer.Kind.UNIT_LIST -> R.string.result_unit_list
    Answer.Kind.DEFINITION -> R.string.result_definition
    // Variables are defined on their own screen, never by a query.
    Answer.Kind.VARIABLE, Answer.Kind.CONFORMABILITY_ERROR, Answer.Kind.ERROR -> null
}

/** Everything [ResultCard] shows, as one text for screen readers. */
@Composable
private fun spokenResult(r: ResultView): String {
    val error = if (r.isError) errorParts(r) else null
    val type = (error?.type ?: resultType(r.kind))?.let { stringResource(it) }
    val lines = error?.notes ?: (listOfNotNull(r.inverse) + r.notes)
    return (listOfNotNull(type, error?.text ?: r.headline) + lines).joinToString("\n")
}

/**
 * Has screen readers read out [text] when it changes, without interrupting other speech, and
 * makes the content one stop that reads as [text]. Buttons inside stay stops of their own.
 *
 * Compose reports changes only of elements that are already on screen. So when this appears
 * together with its text, as on returning from typing, the text is set a moment later.
 *
 * With [afterPause], for what changes while typing, it is read once the text stays the same for a
 * while. [merge] is for content of several elements; a single text needs none.
 */
@Composable
internal fun Modifier.announced(text: String?, afterPause: Boolean = false, merge: Boolean = true): Modifier {
    var spoken by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(text) {
        if (afterPause) spoken = null // so that the old text isn't read in place of the new one
        if (spoken == null && text != null) delay(if (afterPause) ANNOUNCE_PAUSE_MS else ANNOUNCE_DELAY_MS)
        spoken = text
    }
    return semantics(mergeDescendants = merge) {
        spoken?.let {
            liveRegion = LiveRegionMode.Polite
            contentDescription = it
        }
    }
}

// Compose looks for changes to report every 100 ms.
private const val ANNOUNCE_DELAY_MS = 300L
private const val ANNOUNCE_PAUSE_MS = 700L

/** The result, or in the same place and layout, the error. */
@Composable
private fun ResultCard(r: ResultView, onCopy: (String) -> Unit) {
    val error = if (r.isError) errorParts(r) else null
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (error?.type ?: resultType(r.kind))?.let {
                    val color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    Text(stringResource(it), style = MaterialTheme.typography.labelMedium, color = color)
                }
                Text(error?.text ?: r.headline, style = MaterialTheme.typography.headlineSmall)
                for (line in error?.notes ?: (listOfNotNull(r.inverse) + r.notes)) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (error == null) {
                TooltipIconButton(Icons.Filled.ContentCopy, stringResource(R.string.copy), tint = LocalContentColor.current) {
                    onCopy(r.headline)
                }
            }
        }
    }
}

/**
 * A row that is deleted by swiping it away in either direction. For those who can't swipe,
 * [content] gets a modifier that adds Delete to the actions screen readers offer. It must go on
 * the clickable row itself, because that is what they focus.
 */
@Composable
internal fun SwipeToDelete(onDelete: () -> Unit, content: @Composable (Modifier) -> Unit) {
    // Not saved: a row that is put back would still be swiped away.
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    val delete = stringResource(R.string.delete)
    val action = Modifier.semantics { customActions = listOf(CustomAccessibilityAction(delete) { onDelete(); true }) }
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterEnd) {
                Text(delete, color = MaterialTheme.colorScheme.error)
            }
        },
        onDismiss = { onDelete() },
    ) { Surface { Column { content(action) } } }
}

/** Shows a message in [snackbar] with a button that calls the second argument, which undoes what was done. */
@Composable
internal fun rememberUndo(snackbar: SnackbarHostState): (message: String, undo: () -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.undo)
    return { message, undo ->
        snackbar.currentSnackbarData?.dismiss() // only the last one can be undone
        scope.launch {
            if (snackbar.showSnackbar(message, label, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) undo()
        }
    }
}

/**
 * `_` and the variables as one line of chips, `_` first. Tapping a chip inserts its name;
 * holding it shows its value.
 */
@Composable
private fun ReferenceChips(
    previous: String?,
    previousQuery: HistoryEntry?,
    variables: List<Variable>,
    onInsert: (String) -> Unit,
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
                    NameChip("_", "_ = $previous", from, onInsert = { onInsert("_") }, value = previous)
                }
            }
            items(variables, key = { it.name }) { v ->
                NameChip(v.name, "${v.name} = ${v.expression}", null, onInsert = { onInsert(v.name) })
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
    value: String? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (name == "_") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.combinedClickable(
                role = Role.Button, onClick = onInsert, onLongClickLabel = stringResource(R.string.show_value), onLongClick = { menu = true },
            ),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                // `_` alone looks like a blank chip, so it shows the value it stands for.
                value?.let {
                    Text(
                        it,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = compactLines(),
                        overflow = TextOverflow.Ellipsis,
                        // Follows the font size, so that large text shows as much of the value.
                        modifier = Modifier.widthIn(max = with(LocalDensity.current) { 120.sp.toDp() }),
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(definition, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** A bottom sheet's title with its Clear all button, and then any other [actions]. */
@Composable
internal fun SheetHeader(title: Int, onClearAll: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
        if (onClearAll != null) {
            TooltipIconButton(Icons.Filled.ClearAll, stringResource(R.string.clear_all), onClick = onClearAll)
        }
        actions()
    }
}

/** The whole history, newest first, each query with its result below it. Tap restores a query; swipe deletes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    entries: List<HistoryEntry>,
    onRestore: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val offerUndo = rememberUndo(snackbar)
    val deleted = stringResource(R.string.history_deleted)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetHeader(R.string.history, onClearAll.takeIf { entries.isNotEmpty() })
        if (entries.isEmpty()) EmptyListText(R.string.history_empty)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            itemsIndexed(entries, key = { _, e -> e.id }) { i, e ->
                SwipeToDelete(onDelete = { offerUndo(deleted, onDelete(e)) }) { action ->
                    SheetRow(
                        tag = if (i == 0) "_" else "",
                        text = if (e.want.isEmpty()) e.have else "${e.have} → ${e.want}",
                        below = e.result,
                        modifier = action,
                        onClick = { onRestore(e) },
                    )
                }
            }
        }
        // In the sheet, since it covers the screen's own.
        SnackbarHost(snackbar)
    }
}

@Composable
internal fun EmptyListText(text: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(16.dp),
    )
}

/** An optional tag column and the text, with an optional second line below it. */
@Composable
private fun SheetRow(tag: String?, text: String, below: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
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
        Column(Modifier.weight(1f)) {
            Text(text, fontFamily = FontFamily.Monospace, maxLines = compactLines(), overflow = TextOverflow.Ellipsis)
            if (below != null) {
                Text(
                    below,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = compactLines(),
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ConfirmDialog(title: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) =
    ConfirmDialog(stringResource(title), null, R.string.clear_all, onConfirm, onDismiss)

/** Asks before doing something. The [warning], about what else it affects, is in red below the [text]. */
@Composable
internal fun ConfirmDialog(title: String, text: String?, confirm: Int, onConfirm: () -> Unit, onDismiss: () -> Unit, warning: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = if (text == null && warning == null) null else {
            {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (text != null) Text(text)
                    if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(confirm)) } },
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
