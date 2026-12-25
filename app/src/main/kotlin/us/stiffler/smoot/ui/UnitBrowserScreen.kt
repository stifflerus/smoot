package us.stiffler.smoot.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.R
import us.stiffler.smoot.UnitsViewModel
import us.stiffler.smoot.core.Answer
import us.stiffler.smoot.core.CustomUsers
import us.stiffler.smoot.core.UnitCatalog
import us.stiffler.smoot.core.UnitCatalog.Kind

/** The kinds of definitions to narrow the list down to. */
private enum class KindFilter(@param:StringRes val label: Int, vararg val kinds: Kind) {
    ALL(R.string.filter_all),
    CUSTOM(R.string.filter_custom),
    UNITS(R.string.filter_units, Kind.UNIT),
    PREFIXES(R.string.filter_prefixes, Kind.PREFIX),
    UNIT_LISTS(R.string.filter_unit_lists, Kind.UNIT_LIST),
    FUNCTIONS(R.string.filter_functions, Kind.FUNCTION, Kind.BUILTIN_FUNCTION),
    TABLES(R.string.filter_tables, Kind.TABLE),
}

/**
 * Everything in the units database, to search and read about. Tapping an entry opens its details,
 * from where [onUse] puts it in a field on the main screen. The button adds the user's own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitBrowserScreen(vm: UnitsViewModel, onBack: () -> Unit, onUse: (UnitCatalog.Entry, Answer.Field) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(KindFilter.ALL) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf<Kind?>(null) }
    var results by remember { mutableStateOf<List<UnitCatalog.Match>?>(null) }
    // What the list was last scrolled to the top for, so that it stays put on return from the details.
    var listed by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    val catalog = vm.catalog
    LaunchedEffect(vm.status) { vm.loadCatalog() }
    LaunchedEffect(catalog, query, filter) {
        if (catalog == null) return@LaunchedEffect
        results = vm.searchCatalog(catalog, query, filter.kinds.toSet(), custom = filter == KindFilter.CUSTOM)
        val now = "$filter ${query.trim()}"
        if (listed.isNotEmpty() && listed != now) listState.requestScrollToItem(0)
        listed = now
    }

    open?.let { name ->
        UnitDetailsScreen(vm, name, onBack = { open = null }, onUse = onUse)
        return
    }

    adding?.let { kind ->
        CustomUnitEditor(
            vm, kind, editing = null,
            // The list then starts at the top, where the new unit is.
            onSaved = { adding = null; open = it.key; query = ""; filter = KindFilter.ALL; listed = JUST_ADDED },
            onClose = { adding = null },
        )
        return
    }

    BackHandler(onBack = onBack)
    if (choosing) KindSheet(onPick = { choosing = false; adding = it }, onDismiss = { choosing = false })
    val title = stringResource(R.string.units)
    Scaffold(
        Modifier.screen(title),
        floatingActionButton = {
            val name = stringResource(R.string.custom_add)
            WithTooltip(name) {
                FloatingActionButton(onClick = { choosing = true }) { Icon(Icons.Filled.Add, contentDescription = name) }
            }
        },
        topBar = {
            TopAppBar(title = { ScreenTitle(title) }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            SearchField(query, onChange = { query = it })
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (f in KindFilter.entries) {
                    FilterChip(
                        selected = f == filter, onClick = { filter = f }, label = { Text(stringResource(f.label)) },
                        modifier = Modifier.semantics { role = Role.RadioButton }, // one at a time, not a checkbox each
                    )
                }
            }
            val found = results
            when {
                found == null -> Loading()
                found.isEmpty() -> {
                    val none = if (filter == KindFilter.CUSTOM && vm.customUnits.isEmpty()) R.string.custom_none else R.string.units_none
                    EmptyListText(none, Modifier.announced(stringResource(none), afterPause = true, merge = false))
                }
                // Room at the end to scroll the last unit clear of the add button.
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
                    // While nothing is searched for, the custom ones are apart at the top.
                    val customs = if (query.isBlank() && filter != KindFilter.CUSTOM) found.count { it.entry.custom != null } else 0
                    val named = found.count { it.excerpt == null }
                    itemsIndexed(found, key = { _, m -> m.entry.name }) { i, match ->
                        Column {
                            if (i == 0 && customs > 0) ListHeading(stringResource(R.string.filter_custom))
                            if (i == customs && customs > 0) {
                                HorizontalDivider(Modifier.padding(top = 4.dp))
                                ListHeading(stringResource(R.string.built_in))
                            }
                            if (i == named) ListHeading(stringResource(R.string.found_in_notes))
                            val description = match.excerpt?.let { highlighted(it, query.trim()) } ?: AnnotatedString(describe(match.entry))
                            val kind = kindLabel(match.entry.kind)?.let { stringResource(it) }
                            NameRow(match.entry.name, description, kind, custom = match.entry.custom != null) { open = match.entry.name }
                        }
                    }
                }
            }
        }
    }
}

/** Stands for no list at all, so that the next one is scrolled to its top. */
private const val JUST_ADDED = "added"

/** Asks which of the five kinds of units to add. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindSheet(onPick: (Kind) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.custom_choose), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            )
            for ((kind, icon, description) in listOf(
                Triple(Kind.UNIT, Icons.Filled.Straighten, R.string.custom_unit_desc),
                Triple(Kind.PREFIX, Icons.Filled.TextFields, R.string.custom_prefix_desc),
                Triple(Kind.UNIT_LIST, Icons.AutoMirrored.Filled.FormatListBulleted, R.string.custom_list_desc),
                Triple(Kind.FUNCTION, Icons.Filled.Functions, R.string.custom_function_desc),
                Triple(Kind.TABLE, Icons.Filled.TableChart, R.string.custom_table_desc),
            )) {
                ListItem(
                    headlineContent = { Text(stringResource(kindName(kind))) },
                    supportingContent = { Text(stringResource(description)) },
                    leadingContent = { Icon(icon, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(role = Role.Button) { onPick(kind) },
                )
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.search_units)
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else { { TooltipIconButton(Icons.Filled.Clear, stringResource(R.string.clear_search)) { onChange("") } } },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search,
        ),
        // The list is already up to date; this makes room for it.
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics { contentDescription = label },
    )
}

/**
 * All about the entry [name]: its definition, value and the notes in the database. Tapping a name in
 * the definition goes on to that one, and Back returns. [onUse] is null where there is no field to
 * put it in; a custom unit can't be changed there either.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnitDetailsScreen(
    vm: UnitsViewModel,
    name: String,
    onBack: () -> Unit,
    onUse: ((UnitCatalog.Entry, Answer.Field) -> Unit)?,
) {
    // The names gone through, the one shown last.
    var path by rememberSaveable { mutableStateOf(listOf(name)) }
    val shown = path.last()
    val back = { if (path.size > 1) path = path.dropLast(1) else onBack() }
    BackHandler(onBack = back)
    LaunchedEffect(vm.status) { vm.loadCatalog() }
    val catalog = vm.catalog
    key(shown) {
        val details by produceState<UnitCatalog.Details?>(null, catalog) { value = catalog?.let { vm.unitDetails(it, shown) } }
        val custom = if (onUse == null) null else details?.entry?.custom
        var editing by rememberSaveable { mutableStateOf(false) }
        var deleting by remember { mutableStateOf(false) }
        if (editing) {
            // The database may still be loading if the app was restarted here.
            val unit = custom ?: vm.customUnits.firstOrNull { it.key == shown }
            if (unit != null) {
                CustomUnitEditor(
                    vm, unit.kind, unit,
                    onSaved = { editing = false; path = path.dropLast(1) + it.key }, onClose = { editing = false },
                )
                return
            }
        }
        val users by produceState<CustomUsers?>(null, custom, vm.status) { value = custom?.let { vm.usersOf(it) } }
        if (deleting && custom != null) {
            val restores = if (details?.replaced == null) null else stringResource(R.string.custom_delete_restores, custom.key)
            ConfirmDialog(
                stringResource(R.string.custom_delete_confirm, custom.key),
                listOfNotNull(restores, users?.let { usersWarning(custom.key, it) }).joinToString("\n\n").ifEmpty { null }, R.string.delete,
                onConfirm = { deleting = false; vm.removeCustom(custom); back() }, onDismiss = { deleting = false },
            )
        }
        Scaffold(
            Modifier.screen(shown),
            topBar = {
                TopAppBar(
                    title = { ScreenTitle(details?.title ?: shown, FontFamily.Monospace) },
                    navigationIcon = { BackButton(back) },
                    actions = {
                        if (custom != null) {
                            TooltipIconButton(Icons.Filled.Edit, stringResource(R.string.edit)) { editing = true }
                            TooltipIconButton(Icons.Filled.Delete, stringResource(R.string.delete)) { deleting = true }
                        }
                    },
                )
            },
        ) { padding ->
            val d = details
            if (d == null) {
                Box(Modifier.padding(padding)) { Loading() }
            } else {
                DetailsList(d, padding, onOpen = { path = path + it }, onUse = onUse)
            }
        }
    }
}

/** What happens to the units that use the custom unit [name] once it is gone, or null if none do. */
@Composable
internal fun usersWarning(name: String, users: CustomUsers): String? {
    if (users.names.isEmpty()) return null
    val text = if (users.stillDefined) R.plurals.custom_users_change else R.plurals.custom_users_break
    return pluralStringResource(text, users.names.size, name, users.names.joinToString())
}

@Composable
private fun DetailsList(
    d: UnitCatalog.Details,
    padding: PaddingValues,
    onOpen: (String) -> Unit,
    onUse: ((UnitCatalog.Entry, Answer.Field) -> Unit)?,
) {
    val entry = d.entry
    val apart = Modifier.padding(bottom = 20.dp)
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        item { DefinitionCard(d, onOpen, apart) }
        // A prefix is nothing by itself, a list can only be converted to, and the parser's own
        // functions can't.
        val have = entry.kind != Kind.PREFIX && entry.kind != Kind.UNIT_LIST
        val want = entry.kind != Kind.PREFIX && entry.kind != Kind.BUILTIN_FUNCTION
        if (onUse != null && (have || want)) {
            item {
                Row(apart, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (have) {
                        Button(onClick = { onUse(entry, Answer.Field.HAVE) }, Modifier.weight(1f)) {
                            Text(stringResource(R.string.use_in_have), textAlign = TextAlign.Center)
                        }
                    }
                    if (want) {
                        OutlinedButton(onClick = { onUse(entry, Answer.Field.WANT) }, Modifier.weight(1f)) {
                            Text(stringResource(R.string.use_in_want), textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        if (d.inverse.isNotEmpty()) item { Section(R.string.unit_inverse, apart) { Definition(d.inverse, onOpen) } }
        entry.note?.let { item { Section(R.string.unit_note, apart) { Text(it, style = MaterialTheme.typography.bodyMedium) } } }
        entry.group?.let { item { Section(R.string.unit_group, apart) { Text(it, style = MaterialTheme.typography.bodyMedium) } } }
        d.replaced?.let { old ->
            item {
                Column(apart, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(Modifier.padding(bottom = 12.dp))
                    SectionTitle(stringResource(R.string.custom_replaced, old.entry.name))
                    if (old.definition.isEmpty()) Text(describe(old.entry), style = MaterialTheme.typography.bodyMedium)
                    else Definition(old.definition, onOpen)
                    old.value?.let { Text("= $it", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)) }
                    old.entry.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        if (d.points.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.unit_points), Modifier.padding(bottom = 6.dp)) }
            // The headings stay in view: some tables have hundreds of points.
            stickyHeader {
                PointRow(
                    entry.typed, d.pointUnit.ifEmpty { stringResource(R.string.unit_points_value) },
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest).semantics { heading() },
                    FontWeight.Bold,
                )
            }
            items(d.points) { (input, value) ->
                val spoken = "${entry.typed}($input) = $value ${d.pointUnit}".trim()
                PointRow(input, value, Modifier.clearAndSetSemantics { contentDescription = spoken })
                HorizontalDivider()
            }
        }
    }
}

/** A row of a table's points, or its headings. */
@Composable
private fun PointRow(input: String, value: String, modifier: Modifier = Modifier, weight: FontWeight? = null) {
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (cell in listOf(input, value)) {
            Text(
                cell,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = weight,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** What the entry is, laid out like a result on the main screen. */
@Composable
private fun DefinitionCard(d: UnitCatalog.Details, onOpen: (String) -> Unit, modifier: Modifier) {
    ElevatedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(kindName(d.entry.kind)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (d.entry.custom != null) CustomMark()
            }
            if (d.definition.isEmpty()) {
                Text(describe(d.entry), style = MaterialTheme.typography.titleLarge)
            } else {
                Definition(d.definition, onOpen, large = true)
            }
            for (line in listOfNotNull(d.value?.let { "= $it" }) + d.parameters) {
                Text(
                    line,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            d.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** A definition whose names are links to their own entries. */
@Composable
private fun Definition(pieces: List<UnitCatalog.Piece>, onOpen: (String) -> Unit, large: Boolean = false) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val text = buildAnnotatedString {
        for (piece in pieces) {
            val target = piece.target
            if (target == null) append(piece.text)
            else withLink(LinkAnnotation.Clickable(target, link) { onOpen(target) }) { append(piece.text) }
        }
    }
    val style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium
    Text(text, style = style, fontFamily = FontFamily.Monospace)
}

@Composable
private fun Section(@StringRes title: Int, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(stringResource(title))
        content()
    }
}

@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** The line below a name in the list. */
@Composable
private fun describe(entry: UnitCatalog.Entry): String = when {
    entry.kind == Kind.TABLE && entry.definition.isEmpty() -> stringResource(R.string.table_numbers)
    entry.kind == Kind.TABLE -> stringResource(R.string.table_in, entry.definition)
    entry.definition.isEmpty() -> stringResource(R.string.base_unit)
    else -> entry.definition
}

/** The kind at the end of a row, as in the suggestions, or null for a unit. */
@StringRes
private fun kindLabel(kind: Kind): Int? = when (kind) {
    Kind.UNIT -> null
    Kind.PREFIX -> R.string.kind_prefix
    Kind.UNIT_LIST -> R.string.kind_unit_list
    Kind.FUNCTION, Kind.BUILTIN_FUNCTION -> R.string.kind_function
    Kind.TABLE -> R.string.kind_table
}

@StringRes
private fun kindName(kind: Kind): Int = when (kind) {
    Kind.UNIT -> R.string.unit_kind_unit
    Kind.PREFIX -> R.string.unit_kind_prefix
    Kind.UNIT_LIST -> R.string.result_unit_list
    Kind.FUNCTION, Kind.BUILTIN_FUNCTION -> R.string.unit_kind_function
    Kind.TABLE -> R.string.unit_kind_table
}

/** [text] with the first [word] in bold. */
private fun highlighted(text: String, word: String): AnnotatedString = buildAnnotatedString {
    val at = if (word.isEmpty()) -1 else text.indexOf(word, ignoreCase = true)
    if (at < 0) {
        append(text)
        return@buildAnnotatedString
    }
    append(text.substring(0, at))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(at, at + word.length)) }
    append(text.substring(at + word.length))
}
