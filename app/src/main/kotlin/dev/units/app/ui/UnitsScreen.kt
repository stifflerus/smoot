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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.units.app.DatabaseStatus
import dev.units.app.HistoryEntry
import dev.units.app.R
import dev.units.app.ResultView
import dev.units.app.UnitsViewModel
import dev.units.core.Answer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitsScreen(vm: UnitsViewModel) {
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
        OutlinedTextField(
            value = vm.have,
            onValueChange = vm::onHaveChange,
            label = { Text(stringResource(R.string.you_have)) },
            singleLine = true,
            isError = haveError != null,
            supportingText = haveError?.let { { ErrorText(it) } },
            trailingIcon = { ClearButton(vm.have.isNotEmpty()) { vm.onHaveChange("") } },
            keyboardOptions = unitKeyboard.copy(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { wantFocus.requestFocus() }),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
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
        OutlinedTextField(
            value = vm.want,
            onValueChange = vm::onWantChange,
            label = { Text(stringResource(R.string.you_want)) },
            placeholder = { Text(stringResource(R.string.you_want_hint)) },
            singleLine = true,
            isError = wantError != null,
            supportingText = wantError?.takeIf { it.kind == Answer.Kind.ERROR }?.let { { ErrorText(it) } },
            trailingIcon = {
                Row {
                    ClearButton(vm.want.isNotEmpty()) { vm.onWantChange("") }
                    IconButton(onClick = { vm.submit(); keyboard?.hide() }, enabled = vm.have.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            },
            keyboardOptions = unitKeyboard.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.submit(); keyboard?.hide() }),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth().focusRequester(wantFocus),
        )
    }
}

@Composable
private fun ErrorText(r: ResultView) {
    val where = if (r.errorPosition >= 0) " (at character ${r.errorPosition})" else ""
    Text(r.headline.substringAfter("': ") + where)
}

@Composable
private fun ClearButton(visible: Boolean, onClick: () -> Unit) {
    if (visible) {
        IconButton(onClick = onClick) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear)) }
    }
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
            val r = vm.result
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
    val colors = if (r.isError) {
        CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
    } else {
        CardDefaults.elevatedCardColors()
    }
    ElevatedCard(colors = colors, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                r.label?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (r.isError) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(r.headline, style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    Text(r.headline, style = MaterialTheme.typography.headlineSmall)
                }
                for (line in r.details) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = if (r.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!r.isError) {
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
