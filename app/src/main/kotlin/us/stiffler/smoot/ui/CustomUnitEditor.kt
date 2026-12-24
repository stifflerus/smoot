package us.stiffler.smoot.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.R
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.core.Completer
import us.stiffler.smoot.core.CustomCheck
import us.stiffler.smoot.core.CustomCheck.Field
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.UnitCatalog.Kind
import us.stiffler.smoot.core.cleaned
import us.stiffler.smoot.customUnit
import us.stiffler.smoot.toJson

/** A text being entered. */
private class FormField(text: String) {
    var value by mutableStateOf(TextFieldValue(text, TextRange(text.length)))

    // As on the entry pages: until the text field has taken over a picked name, the keyboard may
    // still report its unfinished word, which would undo the pick.
    var replacing by mutableStateOf(false)
    val text get() = value.text

    fun replace(new: TextFieldValue) {
        replacing = true
        value = new
    }
}

/** A custom unit being entered: the fields of all kinds, of which each uses its own. */
private class CustomForm(unit: CustomUnit) {
    val kind = unit.kind
    val name = FormField(unit.name)
    val definition = FormField(unit.definition)
    val note = FormField(unit.note)
    val inputs = mutableStateListOf<Pair<FormField, FormField>>().apply {
        for ((name, unit) in unit.inputs) add(FormField(name) to FormField(unit))
    }
    val resultUnit = FormField(unit.resultUnit)
    val inverse = FormField(unit.inverse)
    val list = mutableStateListOf<String>().apply { addAll(unit.list) }

    /** The next unit of [list], which counts before it is added too. */
    val nextInList = FormField("")
    val points = mutableStateListOf<Pair<FormField, FormField>>().apply {
        for ((x, y) in unit.points) add(FormField(x) to FormField(y))
        while (kind == Kind.TABLE && size < 2) add(FormField("") to FormField(""))
    }

    fun unit() = CustomUnit(
        kind, name.text, definition.text, note.text, (list + nextInList.text.trim()).filter { it.isNotEmpty() },
        inputs.map { (name, unit) -> name.text to unit.text }, resultUnit.text,
        // Its field is there for one input only. The text is kept in case the others are removed.
        if (inputs.size == 1) inverse.text else "", points.map { (x, y) -> x.text to y.text },
    )

    companion object {
        val Saver = Saver<CustomForm, String>(
            save = { it.unit().toJson().toString() }, restore = { s -> customUnit(JSONObject(s))?.let(::CustomForm) },
        )
    }
}

/**
 * The form for a new custom unit of the given [kind], or for changing [editing]. Everything is
 * checked while typing, and what the unit does is shown below. [onSaved] gets the unit after it was
 * saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomUnitEditor(vm: UnitsViewModel, kind: Kind, editing: CustomUnit?, onSaved: (CustomUnit) -> Unit, onClose: () -> Unit) {
    val form = rememberSaveable(saver = CustomForm.Saver) { CustomForm(editing ?: CustomUnit(kind, "")) }
    val unit = form.unit()
    val initial = remember { CustomForm(editing ?: CustomUnit(kind, "")).unit() }
    val ready = vm.status is DatabaseStatus.Ready
    // The unit that was last checked, so Save never acts on an outdated check.
    var checked by remember { mutableStateOf<Pair<CustomUnit, CustomCheck>?>(null) }
    var errors by remember { mutableStateOf<Map<Field, String>>(emptyMap()) }
    var errorInput by remember { mutableStateOf(-1) }
    LaunchedEffect(unit, ready) {
        val check = vm.checkCustom(unit, editing) ?: return@LaunchedEffect
        checked = unit to check
        errors = errors.filterKeys { it in check.errors }
        // Half-typed text is usually wrong, so its error waits for a pause.
        delay(ERROR_DELAY_MS)
        errors = check.errors
        errorInput = check.errorInput
    }
    val check = checked?.second
    val canSave = ready && check?.complete == true && checked?.first == unit

    var discarding by remember { mutableStateOf(false) }
    val close = { if (unit == initial) onClose() else discarding = true }
    BackHandler(onBack = close)
    if (discarding) {
        ConfirmDialog(stringResource(R.string.custom_discard), null, R.string.discard, onConfirm = onClose, onDismiss = { discarding = false })
    }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (editing == null) nameFocus.requestFocus() }
    // The field with an expression that the suggestions are for.
    var typing by remember { mutableStateOf<FormField?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title(kind, editing != null))) },
                // Not an arrow: on the entry pages that keeps what was typed.
                navigationIcon = { TooltipIconButton(Icons.Filled.Close, stringResource(R.string.cancel), onClick = close) },
                actions = {
                    TextButton(onClick = { val saved = unit.cleaned(); vm.saveCustom(saved, editing); onSaved(saved) }, enabled = canSave) {
                        Text(stringResource(R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                val onFocus = { field: FormField, focused: Boolean -> if (focused) typing = field else if (typing == field) typing = null }
                NameField(form, errors[Field.NAME], check?.replaces, Modifier.focusRequester(nameFocus))
                when (kind) {
                    Kind.UNIT, Kind.PREFIX -> ExpressionField(
                        form.definition, stringResource(R.string.custom_definition), errors[Field.DEFINITION], onFocus,
                        hint = stringResource(if (kind == Kind.UNIT) R.string.custom_definition_hint else R.string.custom_prefix_hint),
                    )
                    Kind.UNIT_LIST -> ListFields(vm, form, errors[Field.LIST], onFocus)
                    Kind.FUNCTION -> FunctionFields(form, errors, errorInput, onFocus)
                    else -> TableFields(form, errors, onFocus)
                }
                OutlinedTextField(
                    value = form.note.value,
                    onValueChange = { form.note.value = it },
                    label = { Text(stringResource(R.string.custom_note)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                )
                if (check?.example != null) Preview(check)
            }
            typing?.let { SuggestionBar(vm, it) }
        }
    }
}

@StringRes
private fun title(kind: Kind, editing: Boolean): Int = when (kind) {
    Kind.UNIT -> if (editing) R.string.custom_edit_unit else R.string.custom_new_unit
    Kind.PREFIX -> if (editing) R.string.custom_edit_prefix else R.string.custom_new_prefix
    Kind.UNIT_LIST -> if (editing) R.string.custom_edit_list else R.string.custom_new_list
    Kind.FUNCTION, Kind.BUILTIN_FUNCTION -> if (editing) R.string.custom_edit_function else R.string.custom_new_function
    Kind.TABLE -> if (editing) R.string.custom_edit_table else R.string.custom_new_table
}

private val PlainText = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next)

@Composable
private fun monospace() = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)

/** The name, with a warning if it is taken by something built in. */
@Composable
private fun NameField(form: CustomForm, error: String?, replaces: String?, modifier: Modifier) {
    OutlinedTextField(
        value = form.name.value,
        onValueChange = { form.name.value = it },
        label = { Text(stringResource(R.string.variable_name)) },
        suffix = if (form.kind == Kind.PREFIX) { { Text("-", style = monospace()) } } else null,
        singleLine = true,
        isError = error != null,
        supportingText = {
            if (error == null && replaces != null) {
                val name = form.name.text.trim() + if (form.kind == Kind.PREFIX) "-" else ""
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Text(
                        if (replaces.isEmpty()) stringResource(R.string.custom_replaces_base, name) else stringResource(R.string.custom_replaces, name, replaces),
                        minLines = 2, color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            } else {
                SupportingText(error)
            }
        },
        textStyle = monospace(),
        keyboardOptions = PlainText,
        modifier = modifier.fillMaxWidth().errorMessage(error),
    )
}

/** A field for an expression, for which [SuggestionBar] lists units. [below] is there while nothing is wrong. */
@Composable
private fun ExpressionField(
    field: FormField,
    label: String,
    error: String?,
    onFocus: (FormField, Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    hint: String? = null,
    below: String? = null,
    message: Boolean = true,
    onDone: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    if (field.replacing) SideEffect { field.replacing = false }
    DisposableEffect(field) { onDispose { onFocus(field, false) } }
    OutlinedTextField(
        value = field.value,
        onValueChange = { if (!field.replacing) field.value = typed(field.value, it) },
        label = { Text(label, maxLines = 1) },
        placeholder = hint?.let { { Text(it) } },
        singleLine = true,
        isError = error != null,
        supportingText = if (message) { { SupportingText(error ?: below) } } else null,
        trailingIcon = trailing,
        textStyle = monospace(),
        keyboardOptions = if (onDone == null) PlainText else PlainText.copy(imeAction = ImeAction.Done),
        keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { onDone() }),
        modifier = modifier.onFocusChanged { onFocus(field, it.isFocused) }.errorMessage(error),
    )
}

/** Units that match the word being typed in [field], in one line above the keyboard. */
@Composable
private fun SuggestionBar(vm: UnitsViewModel, field: FormField) {
    val value = field.value
    val cursor = value.selection.start
    val word = if (value.selection.collapsed) Completer.prefixAt(value.text, cursor) else null
    DisposableEffect(Unit) { onDispose { vm.clearMatches() } }
    LaunchedEffect(vm.completer, word) { vm.listMatches(word, null) }
    if (word == null || vm.matches.isEmpty()) return
    HorizontalDivider()
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(vm.matches.take(MAX_SUGGESTIONS), key = { it.name }) { s ->
            SuggestionChip(
                onClick = {
                    val (text, at) = Completer.insertPicked(value.text, cursor, s)
                    field.replace(TextFieldValue(text, TextRange(at)))
                },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (s.kind == Completer.Kind.PREFIX) "${s.name}-" else s.name, fontFamily = FontFamily.Monospace)
                        if (s.custom) CustomMark()
                    }
                },
            )
        }
    }
}

/** The units of a list. Adding one puts it in its place by size, which is the order the list needs. */
@Composable
private fun ColumnScope.ListFields(vm: UnitsViewModel, form: CustomForm, error: String?, onFocus: (FormField, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val add = {
        val new = form.nextInList.text.trim()
        if (new.isNotEmpty()) {
            form.nextInList.replace(TextFieldValue(""))
            form.list.add(new)
            scope.launch {
                val sorted = vm.largestFirst(form.list.toList())
                if (sorted.size == form.list.size) { form.list.clear(); form.list.addAll(sorted) }
            }
        }
    }
    SectionTitle(stringResource(R.string.custom_list_units), Modifier.padding(bottom = 4.dp))
    form.list.forEachIndexed { i, unit ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(unit, style = monospace(), modifier = Modifier.weight(1f))
            TooltipIconButton(Icons.Filled.Close, stringResource(R.string.custom_remove, unit)) { form.list.removeAt(i) }
        }
        HorizontalDivider()
    }
    ExpressionField(
        form.nextInList, stringResource(R.string.custom_list_add), error, onFocus, Modifier.fillMaxWidth().padding(top = 8.dp),
        hint = stringResource(R.string.custom_list_hint).takeIf { form.list.isEmpty() }, onDone = add,
        trailing = if (form.nextInList.text.isBlank()) null else { { TooltipIconButton(Icons.Filled.Add, stringResource(R.string.custom_list_add), onClick = add) } },
    )
}

@Composable
private fun ColumnScope.FunctionFields(form: CustomForm, errors: Map<Field, String>, errorInput: Int, onFocus: (FormField, Boolean) -> Unit) {
    // Side by side there is no room for large text.
    val large = LocalDensity.current.fontScale > 1.3f
    val several = form.inputs.size > 1
    form.inputs.forEachIndexed { i, input ->
        key(input) {
            val nameLabel = if (several) stringResource(R.string.custom_input_n, i + 1) else stringResource(R.string.custom_input)
            val unitLabel = if (several) stringResource(R.string.custom_input_n_unit, i + 1) else stringResource(R.string.custom_input_unit)
            val name = @Composable { m: Modifier ->
                ExpressionField(input.first, nameLabel, errors[Field.INPUT].takeIf { i == errorInput }, { _, _ -> }, m, message = false)
            }
            val unit = @Composable { m: Modifier ->
                ExpressionField(input.second, unitLabel, errors[Field.INPUT_UNIT].takeIf { i == errorInput }, onFocus, m, message = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (large) {
                    Column(Modifier.weight(1f)) { name(Modifier.fillMaxWidth()); unit(Modifier.fillMaxWidth()) }
                } else {
                    name(Modifier.weight(1f))
                    unit(Modifier.weight(1f))
                }
                if (several) TooltipIconButton(Icons.Filled.Close, stringResource(R.string.custom_input_remove, i + 1)) { form.inputs.remove(input) }
            }
        }
    }
    FieldsMessage(errors[Field.INPUT] ?: errors[Field.INPUT_UNIT], stringResource(R.string.custom_units_empty_any))
    if (form.inputs.size < Database.MAX_FUNC_PARAMS) {
        AddButton(R.string.custom_input_add) {
            val taken = form.inputs.map { it.first.text.trim() }
            form.inputs.add(FormField(listOf("x", "y", "z").firstOrNull { it !in taken }.orEmpty()) to FormField(""))
        }
    }
    ExpressionField(form.resultUnit, stringResource(R.string.custom_result_unit), errors[Field.RESULT_UNIT], onFocus)
    val first = form.inputs.first().first.text.trim().ifEmpty { "x" }
    ExpressionField(
        form.definition, stringResource(R.string.custom_formula), errors[Field.DEFINITION], onFocus, hint = stringResource(R.string.custom_formula_hint, first),
    )
    if (several) return FieldsMessage(null, stringResource(R.string.custom_inverse_none))
    val name = form.name.text.trim()
    ExpressionField(
        form.inverse, stringResource(R.string.custom_inverse), errors[Field.INVERSE], onFocus,
        below = if (name.isEmpty()) stringResource(R.string.custom_inverse_unnamed) else stringResource(R.string.custom_inverse_desc, name),
    )
}

@Composable
private fun AddButton(@StringRes label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Filled.Add, contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
        Text(stringResource(label))
    }
}

/** A message for several fields at once, laid out as if it were below one. */
@Composable
private fun FieldsMessage(error: String?, otherwise: String) {
    Text(
        error ?: otherwise, minLines = 2, style = MaterialTheme.typography.bodySmall,
        color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
    )
}

@Composable
private fun ColumnScope.TableFields(form: CustomForm, errors: Map<Field, String>, onFocus: (FormField, Boolean) -> Unit) {
    ExpressionField(
        form.resultUnit, stringResource(R.string.custom_result_unit), errors[Field.RESULT_UNIT], onFocus,
        below = stringResource(R.string.custom_units_empty),
    )
    Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.custom_input), Modifier.weight(1f))
        val unit = form.resultUnit.text.trim()
        SectionTitle(if (unit.isEmpty()) stringResource(R.string.custom_result) else stringResource(R.string.custom_result_in, unit), Modifier.weight(1f))
        Spacer(Modifier.width(48.dp)) // above the buttons that remove rows
    }
    // The row whose input to go to once it is there.
    var added by remember { mutableStateOf<FormField?>(null) }
    val add = {
        val row = FormField("") to FormField("")
        form.points.add(row)
        added = row.first
    }
    form.points.forEachIndexed { i, row ->
        key(row) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(added) { if (added == row.first) { focus.requestFocus(); added = null } }
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NumberField(row.first, stringResource(R.string.custom_table_input, i + 1), Modifier.weight(1f).focusRequester(focus))
                // Enter in the last row goes on with a new one.
                NumberField(row.second, stringResource(R.string.custom_table_result, i + 1), Modifier.weight(1f), add.takeIf { i == form.points.lastIndex && row.second.text.isNotBlank() })
                TooltipIconButton(Icons.Filled.Close, stringResource(R.string.custom_table_remove, i + 1)) { form.points.remove(row) }
            }
        }
    }
    AddButton(R.string.custom_table_add, add)
    FieldsMessage(errors[Field.POINTS], stringResource(R.string.custom_table_rows))
}

@Composable
private fun NumberField(field: FormField, description: String, modifier: Modifier, onNext: (() -> Unit)? = null) {
    OutlinedTextField(
        value = field.value,
        onValueChange = { field.value = it },
        singleLine = true,
        textStyle = monospace(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        keyboardActions = if (onNext == null) KeyboardActions.Default else KeyboardActions(onNext = { onNext() }),
        modifier = modifier.semantics { contentDescription = description },
    )
}

/** What the unit does, laid out like a result. */
@Composable
private fun Preview(check: CustomCheck) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.custom_preview), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(check.example.orEmpty(), style = MaterialTheme.typography.titleLarge)
            check.reverse?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            check.warning?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private const val ERROR_DELAY_MS = 700L
private const val MAX_SUGGESTIONS = 30
