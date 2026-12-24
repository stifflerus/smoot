package us.stiffler.smoot.ui

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.HistoryEntry
import us.stiffler.smoot.Variable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import us.stiffler.smoot.R
import us.stiffler.smoot.ResultView
import us.stiffler.smoot.SearchResults
import us.stiffler.smoot.UnitSystem
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.core.Answer
import us.stiffler.smoot.core.Compatible
import us.stiffler.smoot.core.Completer
import us.stiffler.smoot.core.SearchEntry
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UnitsScreen(vm: UnitsViewModel, onOpenSettings: () -> Unit = {}) {
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val copiedText = stringResource(R.string.copied)
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    // The field a tapped variable or a search result goes into: the one focused, or else the last one focused.
    var lastFocused by remember { mutableStateOf(Answer.Field.HAVE) }
    var insertion by remember { mutableStateOf<Insertion?>(null) }
    // The "You have" expression the save-as-variable dialog is open for.
    var saving by remember { mutableStateOf<String?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showVariables by remember { mutableStateOf(false) }
    var showCompatible by rememberSaveable { mutableStateOf(false) }
    var confirmClearVariables by remember { mutableStateOf(false) }

    // Moving on from a query records it in the history (#20): leaving the app...
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.freeze() }
    // ...or hiding the keyboard.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    // The keyboard of a unit list page also hides, but that says nothing about the query.
    val pageOpen = vm.searchTarget != null || showCompatible
    var imeOfPage by remember { mutableStateOf(false) }
    if (pageOpen) imeOfPage = true
    LaunchedEffect(imeVisible, pageOpen) {
        if (imeWasVisible && !imeVisible && !imeOfPage) vm.freeze()
        if (!imeVisible && !pageOpen) imeOfPage = false
        imeWasVisible = imeVisible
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

    vm.searchTarget?.let { target ->
        SearchPage(
            target = target,
            query = vm.searchQuery,
            results = vm.searchResults,
            onTargetChange = vm::retargetSearch,
            onQueryChange = vm::onSearchQueryChange,
            onPick = vm::pickSearchResult,
            onBack = vm::dismissSearch,
        )
        return
    }
    if (showCompatible) {
        CompatiblePage(
            have = vm.have.trim(),
            entries = vm.compatible?.entries.orEmpty(),
            onPick = { name -> vm.onWantChange(name); showCompatible = false },
            onBack = { showCompatible = false },
        )
        return
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { focusManager.clearFocus(); vm.openSearch(lastFocused) }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_title))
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
                    insertion = insertion,
                    onInserted = { insertion = null },
                    onFocused = { lastFocused = it; imeOfPage = false },
                    onOpenHistory = { focusManager.clearFocus(); showHistory = true },
                    onOpenVariables = { focusManager.clearFocus(); showVariables = true },
                    onShowCompatible = { focusManager.clearFocus(); showCompatible = true },
                )
            }
            item {
                StatusOrResult(vm, onCopy = copy, onSave = { focusManager.clearFocus(); saving = vm.have.trim() })
            }
            if (vm.previousValue != null || vm.variables.isNotEmpty()) {
                item {
                    ReferenceChips(
                        previous = vm.previousValue,
                        previousQuery = vm.history.firstOrNull(),
                        variables = vm.variables,
                        onInsert = { name ->
                            insertion = Insertion(lastFocused, name)
                            if (name != "_") vm.useVariable(name)
                        },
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
                insertion = Insertion(lastFocused, name)
                vm.useVariable(name)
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

/** A variable name to insert at the cursor of [field]. */
private data class Insertion(val field: Answer.Field, val name: String)

@Composable
private fun QueryFields(
    vm: UnitsViewModel,
    insertion: Insertion?,
    onInserted: () -> Unit,
    onFocused: (Answer.Field) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenVariables: () -> Unit,
    onShowCompatible: () -> Unit,
) {
    val haveFocus = remember { FocusRequester() }
    val wantFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val result = vm.result
    val haveError = result?.takeIf { it.isError && it.errorField == Answer.Field.HAVE }
    val wantError = result?.takeIf { it.isError && it.errorField == Answer.Field.WANT }
    val unitKeyboard = KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        UnitField(
            text = vm.have,
            onTextChange = vm::onHaveChange,
            completer = vm.completer,
            label = { Text(stringResource(R.string.you_have)) },
            insertion = insertion?.takeIf { it.field == Answer.Field.HAVE }?.name,
            onInserted = onInserted,
            onFocused = { onFocused(Answer.Field.HAVE) },
            focusRequester = haveFocus,
            isError = haveError != null,
            supportingText = { SupportingLine(haveError) },
            keyboardOptions = unitKeyboard.copy(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { wantFocus.requestFocus() }),
            modifier = Modifier.fillMaxWidth().focusRequester(haveFocus),
        )
        // History and Variables open their sheets; Swap, the most used, is bigger in the middle.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
        ) {
            FilledTonalIconButton(onClick = onOpenHistory) {
                Icon(Icons.Filled.History, contentDescription = stringResource(R.string.history))
            }
            FilledIconButton(onClick = vm::swap, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SwapVert, contentDescription = stringResource(R.string.swap), Modifier.size(28.dp))
            }
            FilledTonalIconButton(onClick = onOpenVariables) {
                Icon(Icons.Outlined.Bookmarks, contentDescription = stringResource(R.string.variables))
            }
        }
        UnitField(
            text = vm.want,
            onTextChange = vm::onWantChange,
            completer = vm.completer,
            compatible = vm.compatible,
            compatibleWith = vm.have.trim(),
            onShowCompatible = onShowCompatible,
            label = { Text(stringResource(R.string.you_want)) },
            placeholder = { Text(stringResource(R.string.you_want_hint)) },
            insertion = insertion?.takeIf { it.field == Answer.Field.WANT }?.name,
            onInserted = onInserted,
            onFocused = { onFocused(Answer.Field.WANT) },
            focusRequester = wantFocus,
            isError = wantError != null,
            supportingText = { SupportingLine(wantError) },
            keyboardOptions = unitKeyboard.copy(imeAction = ImeAction.Done),
            // Done just hides the keyboard, which records the query (#20).
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); vm.freeze() }),
            modifier = Modifier.fillMaxWidth().focusRequester(wantFocus),
        )
    }
}

/**
 * A "You have" / "You want" field with name suggestions: while typing, a dropdown under the
 * field lists unit, prefix and function names starting with the word at the cursor (like
 * GNU units' Tab completion). Picking one replaces only that word.
 *
 * With [compatible] units (those that fit [compatibleWith], the other field), they are listed
 * first, also while the field is still empty, under a heading that leads to the full list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitField(
    text: String,
    onTextChange: (String) -> Unit,
    completer: Completer?,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    compatible: Compatible? = null,
    compatibleWith: String = "",
    onShowCompatible: () -> Unit = {},
    insertion: String? = null,
    onInserted: () -> Unit = {},
    onFocused: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    placeholder: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    supportingText: @Composable () -> Unit = {},
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    // The field keeps its own cursor; text set from outside (search, swap, history) puts
    // the cursor at the end.
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    // The word and cursor whose menu is hidden, see menuKey.
    var dismissedFor by remember { mutableStateOf<String?>(null) }
    if (value.text != text) {
        value = TextFieldValue(text, TextRange(text.length))
        // Text set from outside isn't typing, so it doesn't open the menu (#27).
        dismissedFor = menuKey(text, text.length)
    }
    var focused by remember { mutableStateOf(false) }

    // A tapped variable goes in at the cursor, replacing any selection.
    LaunchedEffect(insertion) {
        if (insertion == null) return@LaunchedEffect
        val (newText, newCursor) = insertName(value.text, value.selection, insertion)
        value = TextFieldValue(newText, TextRange(newCursor))
        onTextChange(newText)
        onInserted()
        focusRequester?.requestFocus()
    }

    val cursor = value.selection.start
    val prefix = if (value.selection.collapsed) Completer.prefixAt(value.text, cursor) else null
    val fitting = compatible?.takeIf { value.selection.collapsed && Completer.isWholeUnit(value.text, cursor) }
    val suggestions = remember(completer, prefix, fitting) {
        when {
            completer == null -> emptyList()
            fitting != null -> completer.complete(prefix.orEmpty(), fitting)
            else -> prefix?.let { completer.complete(it) }.orEmpty()
        }
    }
    // Dismissing (tapping outside, Back) hides the menu until the word or cursor changes.
    val key = "$cursor:$prefix"
    val onlyWhatIsTyped = suggestions.size == 1 && suggestions[0].name == prefix
    val expanded = focused && suggestions.isNotEmpty() && !onlyWhatIsTyped && dismissedFor != key

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { dismissedFor = if (it) null else key }) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                value = it
                if (it.text != text) {
                    dismissedFor = null // typing brings the menu back
                    onTextChange(it.text)
                }
            },
            label = label,
            placeholder = placeholder,
            singleLine = true,
            isError = isError,
            supportingText = supportingText,
            trailingIcon = {
                ClearButton(text.isNotEmpty()) { // like typing, so an empty "You want" suggests again
                    value = TextFieldValue("")
                    dismissedFor = null
                    onTextChange("")
                }
            },
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            modifier = modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocused()
                },
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { dismissedFor = key }) {
            if (fitting != null && suggestions.any { it.compatible }) {
                CompatibleHeader(compatibleWith, fitting.entries.size, onShowCompatible)
            }
            suggestions.forEachIndexed { i, s ->
                if (i > 0 && !s.compatible && suggestions[i - 1].compatible) {
                    HorizontalDivider()
                    MenuHeading(stringResource(R.string.other_units), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                if (s.kind == Completer.Kind.PREFIX) "${s.name}-" else s.name,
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
                    },
                    trailingIcon = kindLabel(s.kind)?.let { res ->
                        { Text(stringResource(res), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                    },
                    onClick = {
                        val (newText, newCursor) = Completer.replaceWord(value.text, cursor, s.name)
                        value = TextFieldValue(newText, TextRange(newCursor))
                        onTextChange(newText)
                        // Stay closed after a pick, even if the name starts longer ones
                        // ("foot" of "footcandle"), until the user types or moves the cursor.
                        dismissedFor = menuKey(newText, newCursor)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

/** Identifies the suggestions menu for the word at [cursor], to remember that it was dismissed. */
private fun menuKey(text: String, cursor: Int) = "$cursor:${Completer.prefixAt(text, cursor)}"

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

/** Over the compatible units in the "You want" menu; "See all" opens [CompatiblePage]. */
@Composable
private fun CompatibleHeader(have: String, count: Int, onSeeAll: () -> Unit) {
    val description = pluralStringResource(R.plurals.see_all_description, count, count)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MenuHeading(stringResource(R.string.compatible_with, have), Modifier.weight(1f))
        TextButton(onClick = onSeeAll, modifier = Modifier.semantics { contentDescription = description }) {
            Text(stringResource(R.string.see_all, count))
        }
    }
}

@Composable
private fun MenuHeading(text: String, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun ClearButton(visible: Boolean, onClick: () -> Unit) {
    if (visible) {
        IconButton(onClick = onClick) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear)) }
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
    onCopy: (String) -> Unit,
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
                        onInsert = { onInsert("_") }, onCopy = { onCopy(previous) }, onDelete = null,
                        value = previous,
                    )
                }
            }
            items(variables, key = { it.name }) { v ->
                NameChip(v.name, "${v.name} = ${v.expression}", null, onInsert = { onInsert(v.name) }, onCopy = { onCopy(v.expression) }, onDelete = { onDelete(v.name) })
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
    onCopy: () -> Unit,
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
            DropdownMenuItem(text = { Text(stringResource(R.string.copy)) }, onClick = { menu = false; onCopy() })
            onDelete?.let { DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; it() }) }
        }
    }
}

/** A bottom sheet's title with its Clear all button. */
@Composable
private fun SheetHeader(title: Int, onClearAll: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (onClearAll != null) TextButton(onClick = onClearAll) { Text(stringResource(R.string.clear_all)) }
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

/** Every unit compatible with "You have", with a filter. */
@Composable
private fun CompatiblePage(
    have: String,
    entries: List<SearchEntry>,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = remember(entries, filter) {
        if (filter.isBlank()) entries else entries.filter { it.name.contains(filter, ignoreCase = true) }
    }
    UnitListPage(stringResource(R.string.conformable_title, have), shown, listFor = filter, onPick, onBack) {
        FilterField(filter, { filter = it }, R.string.search_units)
        ListSummary(
            if (shown.isEmpty()) stringResource(R.string.conformable_none)
            else pluralStringResource(R.plurals.search_count, shown.size, shown.size),
        )
    }
}

/** GNU units' `search` command: units whose names contain the text, with their definitions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchPage(
    target: Answer.Field,
    query: String,
    results: SearchResults?,
    onTargetChange: (Answer.Field) -> Unit,
    onQueryChange: (String) -> Unit,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    UnitListPage(stringResource(R.string.search_title), results?.entries.orEmpty(), listFor = results?.query, onPick, onBack) {
        // Which field a result goes into.
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val fields = listOf(Answer.Field.HAVE to R.string.you_have, Answer.Field.WANT to R.string.you_want)
            fields.forEachIndexed { i, (field, label) ->
                SegmentedButton(
                    selected = target == field,
                    onClick = { onTargetChange(field) },
                    shape = SegmentedButtonDefaults.itemShape(i, fields.size),
                ) { Text(stringResource(label)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        FilterField(query, onQueryChange, R.string.search_label, Modifier.focusRequester(focus))
        ListSummary(
            when {
                query.isEmpty() -> stringResource(R.string.search_hint)
                results == null -> ""
                results.entries.isEmpty() -> stringResource(R.string.search_none, results.query)
                else -> pluralStringResource(R.plurals.search_count, results.entries.size, results.entries.size)
            },
        )
    }
}

/**
 * A full-screen list of units to pick from, under its [controls]. It is a page rather than a
 * bottom sheet because a sheet's height follows its content, so it would jump while typing.
 *
 * @param listFor what the list was made for; when it changes the list goes back to the top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitListPage(
    title: String,
    entries: List<SearchEntry>,
    listFor: String?,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    val listState = rememberLazyListState()
    LaunchedEffect(listFor) { listState.scrollToItem(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            Column(Modifier.padding(horizontal = 16.dp), content = controls)
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
                items(entries, key = { it.name }) { e ->
                    ListItem(
                        headlineContent = { Text(e.name, fontFamily = FontFamily.Monospace) },
                        supportingContent = { Text(e.definition, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.clickable { onPick(e.name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterField(text: String, onTextChange: (String) -> Unit, label: Int, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = text,
        onValueChange = onTextChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = { ClearButton(text.isNotEmpty()) { onTextChange("") } },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        modifier = modifier.fillMaxWidth(),
    )
}

/** The line between the text field and the list. */
@Composable
private fun ListSummary(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}
