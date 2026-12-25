package us.stiffler.smoot.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.R
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.core.CustomCheck
import us.stiffler.smoot.core.CustomCheck.Field
import us.stiffler.smoot.core.CustomUnit
import us.stiffler.smoot.core.CustomUsers
import us.stiffler.smoot.core.Database
import us.stiffler.smoot.core.UnitCatalog.Kind
import us.stiffler.smoot.core.cleaned
import us.stiffler.smoot.customUnit
import us.stiffler.smoot.toJson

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

    /** Adds [nextInList] to [list]. */
    fun addNextToList() {
        val new = nextInList.text.trim()
        nextInList.text = ""
        if (new.isNotEmpty()) list.add(new)
    }

    /** Keeps which entry of this form is being typed, if any. */
    val entrySaver = listSaver<Entry?, Any?>(
        save = { e -> if (e == null) emptyList() else listOf(e.error?.name, e.input, e.label, e.hint) },
        restore = { (error, input, label, hint) ->
            val about = Field.valueOf(error as String)
            field(about, input as Int)?.let { entry(it, label as String, about, input, hint as String?) }
        },
    )

    /** The expression that an error [about] it belongs to, for the given one of [inputs]. */
    private fun field(about: Field, input: Int): FormField? = when (about) {
        Field.DEFINITION -> definition
        Field.LIST -> nextInList
        Field.INPUT_UNIT -> inputs.getOrNull(input)?.second
        Field.RESULT_UNIT -> resultUnit
        Field.INVERSE -> inverse
        else -> null
    }

    private fun entry(field: FormField, label: String, about: Field, input: Int, hint: String?) =
        Entry(field, label, about, input, hint, onDone = if (about == Field.LIST) ::addNextToList else { {} })

    companion object {
        // unit() leaves out or merges what the form still keeps apart, so that goes along.
        val Saver = listSaver<CustomForm, String>(
            save = { form ->
                val unit = form.unit().copy(list = form.list.toList(), inverse = form.inverse.text)
                listOf(unit.toJson().toString(), form.nextInList.text)
            },
            restore = { (unit, next) -> customUnit(JSONObject(unit))?.let(::CustomForm)?.apply { nextInList.text = next } },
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

    var discarding by rememberSaveable { mutableStateOf(false) }
    val close = { if (unit == initial) onClose() else discarding = true }
    BackHandler(onBack = close)
    if (discarding) {
        ConfirmDialog(stringResource(R.string.custom_discard), null, R.string.discard, onConfirm = onClose, onDismiss = { discarding = false })
    }
    // Units that use this one go by its name.
    val users by produceState<CustomUsers?>(null, editing, ready) { value = editing?.let { vm.usersOf(it) } }
    val save = { val saved = unit.cleaned(); vm.saveCustom(saved, editing); onSaved(saved) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    val renameWarning = if (editing == null || unit.cleaned().key == editing.key) null else users?.let { usersWarning(editing.key, it) }
    if (renaming && editing != null) {
        ConfirmDialog(
            stringResource(R.string.custom_rename_confirm, editing.key, unit.cleaned().key), null, R.string.rename,
            onConfirm = { renaming = false; save() }, onDismiss = { renaming = false }, warning = renameWarning,
        )
    }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (editing == null) nameFocus.requestFocus() }
    val scroll = rememberScrollState()
    // The expression being typed on its page, in place of the form.
    var entry by rememberSaveable(stateSaver = form.entrySaver) { mutableStateOf(null) }
    val errorOf = { e: Entry -> errors[e.error].takeIf { e.input < 0 || e.input == errorInput } }
    entry?.let { return EntryPage(vm, it, errorOf(it), onClose = { entry = null }) }

    val title = stringResource(title(kind, editing != null))
    Scaffold(
        Modifier.screen(title),
        topBar = {
            TopAppBar(
                title = { ScreenTitle(title) },
                // Not an arrow: on the entry pages that keeps what was typed.
                navigationIcon = { TooltipIconButton(Icons.Filled.Close, stringResource(R.string.cancel), onClick = close) },
                actions = {
                    TextButton(onClick = { if (renameWarning != null) renaming = true else save() }, enabled = canSave) {
                        Text(stringResource(R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                val open = { e: Entry -> entry = e }
                val definition = Entry(
                    form.definition, stringResource(R.string.custom_definition), Field.DEFINITION,
                    hint = stringResource(if (kind == Kind.UNIT) R.string.custom_definition_hint else R.string.custom_prefix_hint),
                )
                val simple = kind == Kind.UNIT || kind == Kind.PREFIX
                // From the name straight on to the definition, if that is all there is.
                NameField(form, errors[Field.NAME], check?.replaces, if (simple) { { open(definition) } } else null, Modifier.focusRequester(nameFocus))
                when (kind) {
                    Kind.UNIT, Kind.PREFIX -> ExpressionField(definition, errorOf(definition), open)
                    Kind.UNIT_LIST -> ListFields(vm, form, errors[Field.LIST], open)
                    Kind.FUNCTION -> FunctionFields(form, errors, errorOf, open)
                    else -> TableFields(form, errors, open)
                }
                OutlinedTextField(
                    value = form.note.value,
                    onValueChange = { form.note.value = it },
                    label = { Text(stringResource(R.string.custom_note)) },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                )
                Preview(check?.takeIf { it.example != null })
            }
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

/** The name, with a warning if it is taken by something built in. */
@Composable
private fun NameField(form: CustomForm, error: String?, replaces: String?, onNext: (() -> Unit)?, modifier: Modifier) {
    WrappingTextField(
        value = form.name.value,
        onValueChange = { form.name.value = it },
        label = { Text(stringResource(R.string.variable_name)) },
        suffix = if (form.kind == Kind.PREFIX) { { Text("-", style = monospace()) } } else null,
        isError = error != null,
        supportingText = {
            if (error == null && replaces != null) {
                val name = form.name.text.trim() + if (form.kind == Kind.PREFIX) "-" else ""
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                    val warning = if (replaces.isEmpty()) stringResource(R.string.custom_replaces_base, name) else stringResource(R.string.custom_replaces, name, replaces)
                    Text(
                        warning, minLines = 2, color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.announced(warning, afterPause = true, merge = false),
                    )
                }
            } else {
                SupportingText(error)
            }
        },
        onEnter = onNext,
        modifier = modifier.fillMaxWidth().errorMessage(error),
    )
}

/** The units of a list. Adding one puts it in its place by size, which is the order the list needs. */
@Composable
private fun ColumnScope.ListFields(vm: UnitsViewModel, form: CustomForm, error: String?, onOpen: (Entry) -> Unit) {
    LaunchedEffect(form.list.toList()) {
        val sorted = vm.largestFirst(form.list.toList())
        if (sorted != form.list.toList()) { form.list.clear(); form.list.addAll(sorted) }
    }
    SectionTitle(stringResource(R.string.custom_list_units), Modifier.padding(bottom = 4.dp))
    form.list.forEachIndexed { i, unit ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(unit, style = monospace(), modifier = Modifier.weight(1f))
            TooltipIconButton(Icons.Filled.Close, stringResource(R.string.custom_remove, unit)) { form.list.removeAt(i) }
        }
        HorizontalDivider()
    }
    val entry = Entry(form.nextInList, stringResource(R.string.custom_list_add), Field.LIST, hint = stringResource(R.string.custom_list_hint), onDone = form::addNextToList)
    AddButton(R.string.custom_list_add) { onOpen(entry) }
    FieldsMessage(error, stringResource(R.string.custom_list_least))
}

@Composable
private fun ColumnScope.FunctionFields(form: CustomForm, errors: Map<Field, String>, errorOf: (Entry) -> String?, onOpen: (Entry) -> Unit) {
    // Side by side there is no room for large text.
    val large = LocalDensity.current.fontScale > 1.3f
    val several = form.inputs.size > 1
    form.inputs.forEachIndexed { i, input ->
        key(input) {
            val nameLabel = if (several) stringResource(R.string.custom_input_n, i + 1) else stringResource(R.string.custom_input)
            val unitLabel = if (several) stringResource(R.string.custom_input_n_unit, i + 1) else stringResource(R.string.custom_input_unit)
            val nameError = errorOf(Entry(input.first, nameLabel, Field.INPUT, i))
            val name = @Composable { m: Modifier ->
                WrappingTextField(
                    value = input.first.value, onValueChange = { input.first.value = it }, label = { Text(nameLabel, maxLines = 1) },
                    isError = nameError != null, modifier = m.errorMessage(nameError),
                )
            }
            val unitEntry = Entry(input.second, unitLabel, Field.INPUT_UNIT, i)
            val unit = @Composable { m: Modifier -> ExpressionField(unitEntry, errorOf(unitEntry), onOpen, m, below = null) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (large) {
                    Column(Modifier.weight(1f)) { name(Modifier.fillMaxWidth()); unit(Modifier.fillMaxWidth()) }
                } else {
                    name(Modifier.weight(1f))
                    unit(Modifier.weight(1f))
                }
                if (several) {
                    Box(Modifier.align(Alignment.CenterVertically)) {
                        TooltipIconButton(Icons.Filled.Close, stringResource(R.string.custom_input_remove, i + 1)) { form.inputs.remove(input) }
                    }
                }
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
    val field = @Composable { field: FormField, label: Int, error: Field, hint: String?, below: String ->
        ExpressionField(Entry(field, stringResource(label), error, hint = hint), errors[error], onOpen, below = below)
    }
    field(form.resultUnit, R.string.custom_result_unit, Field.RESULT_UNIT, null, "")
    val first = form.inputs.first().first.text.trim().ifEmpty { "x" }
    field(form.definition, R.string.custom_formula, Field.DEFINITION, stringResource(R.string.custom_formula_hint, first), "")
    if (several) return FieldsMessage(null, stringResource(R.string.custom_inverse_none))
    val name = form.name.text.trim()
    field(
        form.inverse, R.string.custom_inverse, Field.INVERSE, null,
        if (name.isEmpty()) stringResource(R.string.custom_inverse_unnamed) else stringResource(R.string.custom_inverse_desc, name),
    )
}

@Composable
private fun AddButton(@StringRes label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Filled.Add, contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun ColumnScope.TableFields(form: CustomForm, errors: Map<Field, String>, onOpen: (Entry) -> Unit) {
    ExpressionField(
        Entry(form.resultUnit, stringResource(R.string.custom_result_unit), Field.RESULT_UNIT), errors[Field.RESULT_UNIT], onOpen,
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
    WrappingTextField(
        value = field.value,
        onValueChange = { field.value = it },
        minLines = 1, // to keep the table compact
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        onEnter = onNext,
        modifier = modifier.semantics { contentDescription = description },
    )
}

/** What the unit does, laid out like a result, once there is a [check] of a valid one. */
@Composable
private fun Preview(check: CustomCheck?) {
    val title = stringResource(R.string.custom_preview)
    val spoken = check?.let { listOfNotNull(title, it.example, it.reverse, it.warning).joinToString("\n") }
    Box(Modifier.announced(spoken, afterPause = true)) { if (check != null) PreviewCard(title, check) }
}

@Composable
private fun PreviewCard(title: String, check: CustomCheck) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(check.example.orEmpty(), style = MaterialTheme.typography.titleLarge)
            check.reverse?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            check.warning?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private const val ERROR_DELAY_MS = 700L

