package us.stiffler.smoot.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.R
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.usesVariables

/**
 * The variables of the current unit system, most recently used first. Tap one to edit it, swipe
 * it away to delete it, or add one with the button. They are apart from queries and results:
 * nothing here reads or changes the fields on the main screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VariablesScreen(vm: UnitsViewModel, onBack: () -> Unit) {
    // The variable open in the editor: its name, or "" for a new one.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    editing?.let { name ->
        VariableEditor(vm, name.ifEmpty { null }, onClose = { editing = null })
        return
    }

    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.variables)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (vm.variables.isNotEmpty()) {
                        TooltipIconButton(Icons.Filled.ClearAll, stringResource(R.string.clear_all)) { confirmClear = true }
                    }
                },
            )
        },
        floatingActionButton = {
            val name = stringResource(R.string.variable_new)
            WithTooltip(name) {
                FloatingActionButton(onClick = { editing = "" }) { Icon(Icons.Filled.Add, contentDescription = name) }
            }
        },
    ) { padding ->
        // Room at the end to scroll the last variable clear of the add button.
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 88.dp)) {
            if (vm.variables.isEmpty()) item(key = "empty") { EmptyListText(R.string.variables_empty) }
            items(vm.variables, key = { it.name }) { v ->
                SwipeToDelete(onDelete = { vm.removeVariable(v.name) }) {
                    NameRow(v.name, v.expression, null) { editing = v.name }
                }
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog(R.string.clear_variables_confirm, onConfirm = { vm.clearVariables(); confirmClear = false }, onDismiss = { confirmClear = false })
    }
}

/**
 * Adds a variable, or edits the value of the variable [editing]. Both fields are checked while
 * typing. While the value is being typed, units and other variables to insert are listed below it,
 * as on the "You have" page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VariableEditor(vm: UnitsViewModel, editing: String?, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(editing?.drop(1).orEmpty()) }
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = vm.variables.firstOrNull { it.name == editing }?.expression.orEmpty()
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    // As on the entry pages: until the text field has taken over a picked name, the keyboard may
    // still report its unfinished word, which would undo the pick.
    var replacing by remember { mutableStateOf(false) }
    if (replacing) SideEffect { replacing = false }
    var valueFocused by remember { mutableStateOf(false) }

    val fullName = "_" + name.trim().removePrefix("_")
    val expression = value.text.trim()
    val replaces = if (editing == null) vm.variables.firstOrNull { it.name == fullName } else null
    val ready = vm.status is DatabaseStatus.Ready
    // Only a value that uses variables or `_` can come to something else later.
    val canKeep = usesVariables(expression)
    var keepOn by rememberSaveable { mutableStateOf(false) }
    val keep = keepOn && canKeep
    // What was last found valid, so Save never acts on an outdated check.
    var valid by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var valueError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(fullName, expression, keep, ready) {
        if (!ready) return@LaunchedEffect
        // A number is a valid value, so this checks the name alone.
        val badName = if (name.isBlank()) null else vm.variableError(fullName, "1")
        // The current value of an expression can replace a variable used in it: that makes no loop.
        val badValue = if (expression.isEmpty()) null else vm.variableValueError(if (keep) "" else fullName, expression)
        if (badName == null) nameError = null
        if (badValue == null) valueError = null
        if (name.isNotBlank() && expression.isNotEmpty() && badName == null && badValue == null) valid = Triple(fullName, expression, keep)
        // A half-typed value is usually invalid, so its error waits for a pause.
        delay(ERROR_DELAY_MS)
        nameError = badName
        valueError = badValue?.substringAfter("': ")
    }
    val canSave = ready && valid == Triple(fullName, expression, keep)
    val save = { if (canSave) { vm.saveVariable(fullName, expression, present = keep); onClose() } }

    val nameFocus = remember { FocusRequester() }
    val valueFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { (if (editing == null) nameFocus else valueFocus).requestFocus() }
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (editing == null) R.string.variable_new else R.string.variable_edit)) },
                navigationIcon = {
                    // Not an arrow: on the entry pages that keeps what was typed.
                    val name = stringResource(R.string.cancel)
                    WithTooltip(name) {
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = name) }
                    }
                },
                actions = {
                    if (editing != null) {
                        TooltipIconButton(Icons.Filled.Delete, stringResource(R.string.delete)) { vm.removeVariable(editing); onClose() }
                    }
                    TextButton(onClick = save, enabled = canSave) {
                        Text(stringResource(if (replaces != null) R.string.replace else R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            val textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)
            val keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.variable_name)) },
                prefix = { Text("_", fontFamily = FontFamily.Monospace) },
                singleLine = true,
                // The name is how expressions refer to the variable, so it stays.
                enabled = editing == null,
                isError = nameError != null,
                supportingText = {
                    SupportingText(nameError ?: replaces?.let { stringResource(R.string.variable_replaces, it.name, it.expression) })
                },
                textStyle = textStyle,
                keyboardOptions = keyboard.copy(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { valueFocus.requestFocus() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(nameFocus),
            )
            OutlinedTextField(
                value = value,
                onValueChange = { if (!replacing) value = it },
                label = { Text(stringResource(R.string.variable_value)) },
                placeholder = { Text(stringResource(R.string.variable_value_hint)) },
                singleLine = true,
                isError = valueError != null,
                supportingText = { SupportingText(valueError) },
                textStyle = textStyle,
                keyboardOptions = keyboard.copy(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(valueFocus)
                    .onFocusChanged { valueFocused = it.isFocused },
            )
            if (canKeep) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.variable_present)) },
                    supportingContent = { Text(stringResource(R.string.variable_present_desc)) },
                    trailingContent = { Switch(checked = keepOn, onCheckedChange = null) },
                    modifier = Modifier.toggleable(value = keepOn, role = Role.Switch, onValueChange = { keepOn = it }),
                )
            }
            if (valueFocused) {
                NameList(
                    vm, value, fitting = false, onReplace = { replacing = true; value = it },
                    Modifier.fillMaxWidth().weight(1f), exclude = fullName,
                )
            }
        }
    }
}

/**
 * The line under a field, always there so that nothing moves when a short message comes and goes.
 * A long one, or one in large text, wraps rather than being cut off.
 */
@Composable
private fun SupportingText(text: String?) = Text(text.orEmpty(), maxLines = 4, overflow = TextOverflow.Ellipsis)

private const val ERROR_DELAY_MS = 700L
