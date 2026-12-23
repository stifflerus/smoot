package dev.units.app.ui

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.units.app.DatabaseStatus
import dev.units.app.HistoryEntry
import dev.units.app.R
import dev.units.app.ResultView
import dev.units.app.UnitSystem
import dev.units.app.UnitsViewModel
import dev.units.core.Answer
import dev.units.core.Completer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitsScreen(vm: UnitsViewModel, onOpenSettings: () -> Unit = {}) {
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (vm.history.isNotEmpty()) {
                        IconButton(onClick = vm::clearHistory) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.clear_history))
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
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
                item { UnitSystemBanner(vm.settings.unitSystem, onOpenSettings) }
            }
            item { QueryFields(vm) }
            item { StatusOrResult(vm, snackbar) }
            if (vm.history.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.history),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(vm.history) { entry -> HistoryRow(entry, onClick = { vm.restore(entry) }) }
            }
        }
    }

    vm.conformable?.let { list ->
        ConformableSheet(
            have = vm.have.trim(),
            entries = list,
            onPick = { name -> vm.onWantChange(name); vm.dismissConformable() },
            onDismiss = vm::dismissConformable,
        )
    }

    vm.searchTarget?.let { target ->
        SearchSheet(
            target = target,
            query = vm.searchQuery,
            results = vm.searchResults,
            onQueryChange = vm::onSearchQueryChange,
            onPick = vm::pickSearchResult,
            onDismiss = vm::dismissSearch,
        )
    }
}

@Composable
private fun QueryFields(vm: UnitsViewModel) {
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
            isError = haveError != null,
            supportingText = { SupportingLine(haveError) },
            trailingIcon = {
                Row {
                    SearchButton(R.string.search_have) { vm.openSearch(Answer.Field.HAVE) }
                    ClearButton(vm.have.isNotEmpty()) { vm.onHaveChange("") }
                }
            },
            keyboardOptions = unitKeyboard.copy(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { wantFocus.requestFocus() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(onClick = vm::swap) {
                Icon(Icons.Filled.SwapVert, contentDescription = stringResource(R.string.swap))
            }
            AssistChip(
                onClick = vm::loadConformable,
                enabled = vm.have.isNotBlank() && vm.status is DatabaseStatus.Ready,
                label = { Text(stringResource(R.string.conformable)) },
                leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
            )
        }
        UnitField(
            text = vm.want,
            onTextChange = vm::onWantChange,
            completer = vm.completer,
            label = { Text(stringResource(R.string.you_want)) },
            placeholder = { Text(stringResource(R.string.you_want_hint)) },
            isError = wantError != null,
            supportingText = { SupportingLine(wantError) },
            trailingIcon = {
                Row {
                    SearchButton(R.string.search_want) { vm.openSearch(Answer.Field.WANT) }
                    ClearButton(vm.want.isNotEmpty()) { vm.onWantChange("") }
                    IconButton(onClick = { vm.submit(); keyboard?.hide() }, enabled = vm.have.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            },
            keyboardOptions = unitKeyboard.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.submit(); keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().focusRequester(wantFocus),
        )
    }
}

/**
 * A "You have" / "You want" field with name suggestions: while typing, a dropdown under the
 * field lists unit, prefix and function names starting with the word at the cursor (like
 * GNU units' Tab completion). Picking one replaces only that word.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitField(
    text: String,
    onTextChange: (String) -> Unit,
    completer: Completer?,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    supportingText: @Composable () -> Unit = {},
    trailingIcon: @Composable () -> Unit = {},
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    // The field keeps its own cursor; text set from outside (search, swap, history) puts
    // the cursor at the end.
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length))
    var focused by remember { mutableStateOf(false) }

    val cursor = value.selection.start
    val prefix = if (value.selection.collapsed) Completer.prefixAt(value.text, cursor) else null
    val suggestions = remember(completer, prefix) { prefix?.let { completer?.complete(it) }.orEmpty() }
    // Dismissing (tapping outside, Back) hides the menu until the word or cursor changes.
    val key = "$cursor:$prefix"
    var dismissedFor by remember { mutableStateOf<String?>(null) }
    val onlyWhatIsTyped = suggestions.size == 1 && suggestions[0].name == prefix
    val expanded = focused && suggestions.isNotEmpty() && !onlyWhatIsTyped && dismissedFor != key

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { dismissedFor = if (it) null else key }) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                value = it
                if (it.text != text) onTextChange(it.text)
            },
            label = label,
            placeholder = placeholder,
            singleLine = true,
            isError = isError,
            supportingText = supportingText,
            trailingIcon = trailingIcon,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            modifier = modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .onFocusChanged { focused = it.isFocused },
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { dismissedFor = key }) {
            for (s in suggestions) {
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
                        dismissedFor = "$newCursor:${Completer.prefixAt(newText, newCursor)}"
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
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
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.system_active, stringResource(system.label)), style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(system.description),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun SearchButton(description: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(Icons.Filled.Search, contentDescription = stringResource(description)) }
}

@Composable
private fun StatusOrResult(vm: UnitsViewModel, snackbar: SnackbarHostState) {
    when (val s = vm.status) {
        DatabaseStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(12.dp))
            Text(stringResource(R.string.loading, "definitions.units"), style = MaterialTheme.typography.bodyMedium)
        }
        is DatabaseStatus.Ready -> {
            val r = vm.result?.takeUnless { it.isError }
            AnimatedVisibility(visible = r != null) {
                if (r != null) ResultCard(r, snackbar)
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
private fun ResultCard(r: ResultView, snackbar: SnackbarHostState) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedText = stringResource(R.string.copied)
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
            IconButton(onClick = {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("units", r.headline)))
                    snackbar.showSnackbar(copiedText)
                }
            }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy))
            }
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, onClick: () -> Unit) {
    ListItem(
        headlineContent = {
            Text(
                if (entry.want.isEmpty()) entry.have else "${entry.have}  →  ${entry.want}",
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = { Text(entry.result.headline, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.clickable(onClick = onClick),
    )
    HorizontalDivider()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConformableSheet(
    have: String,
    entries: List<dev.units.core.SearchEntry>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = remember(entries, filter) {
        if (filter.isBlank()) entries else entries.filter { it.name.contains(filter, ignoreCase = true) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.conformable_title, have), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                label = { Text(stringResource(R.string.search_units)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.conformable_none))
            }
        }
        LazyColumn {
            items(shown, key = { it.name }) { e ->
                ListItem(
                    headlineContent = { Text(e.name, fontFamily = FontFamily.Monospace) },
                    supportingContent = { Text(e.definition, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { onPick(e.name) },
                )
            }
        }
    }
}

/** GNU units' `search` command: units whose names contain the text, with their definitions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSheet(
    target: Answer.Field,
    query: String,
    results: List<dev.units.core.SearchEntry>?,
    onQueryChange: (String) -> Unit,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                stringResource(if (target == Answer.Field.HAVE) R.string.search_title_have else R.string.search_title_want),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text(stringResource(R.string.search_label)) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = { ClearButton(query.isNotEmpty()) { onQueryChange("") } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            val count = results?.size
            Text(
                when {
                    query.isEmpty() -> stringResource(R.string.search_hint)
                    count == null -> ""
                    count == 0 -> stringResource(R.string.search_none, query)
                    else -> pluralStringResource(R.plurals.search_count, count, count)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.imePadding()) {
            items(results.orEmpty(), key = { it.name }) { e ->
                ListItem(
                    headlineContent = { Text(e.name, fontFamily = FontFamily.Monospace) },
                    supportingContent = { Text(e.definition, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { onPick(e.name) },
                )
            }
        }
    }
}
