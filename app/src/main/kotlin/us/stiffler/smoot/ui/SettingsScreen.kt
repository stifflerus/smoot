package us.stiffler.smoot.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.AppSettings
import us.stiffler.smoot.CpiRepository
import us.stiffler.smoot.CurrencyRefresh
import us.stiffler.smoot.CurrencyRepository
import us.stiffler.smoot.DatabaseStatus
import us.stiffler.smoot.EnglishUnits
import us.stiffler.smoot.R
import us.stiffler.smoot.ResultStyle
import us.stiffler.smoot.UnitSystem
import us.stiffler.smoot.core.CNumbers
import us.stiffler.smoot.core.NumberFormat
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    status: DatabaseStatus = DatabaseStatus.Loading,
    currencyRefresh: CurrencyRefresh = CurrencyRefresh.Idle,
    onRefreshCurrency: () -> Unit = {},
) {
    val title = stringResource(R.string.settings)
    Scaffold(
        Modifier.screen(title),
        topBar = {
            TopAppBar(
                title = { ScreenTitle(title) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            UnitSystemSetting(settings)
            EnglishUnitsSetting(settings)
            ResultStyleSetting(settings)
            NumbersSetting(settings)
            UnitListsSetting(settings)
            OnlineDataSetting(status, currencyRefresh, onRefreshCurrency)
            About()
        }
    }
}

@Composable
internal fun SettingSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
        content()
    }
}

/** A dropdown of [options], with the [description] of the selected one, [current], under the field. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceField(
    label: String,
    options: List<T>,
    current: T,
    name: @Composable (T) -> String,
    description: String?,
    onChoose: (T) -> Unit,
    /** Shown under each name in the menu. */
    example: ((T) -> String)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = name(current),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            supportingText = description?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(
                    text = {
                        if (example == null) Text(name(option))
                        else Column(Modifier.padding(vertical = 6.dp)) {
                            Text(name(option))
                            Text(
                                example(option),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingIcon = if (option == current) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else null,
                    onClick = {
                        onChoose(option)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    modifier = Modifier.semantics { selected = option == current },
                )
            }
        }
    }
}

@Composable
private fun UnitSystemSetting(settings: AppSettings) {
    SettingSection(stringResource(R.string.system_title)) {
        ChoiceField(
            label = stringResource(R.string.system_title),
            options = UnitSystem.entries,
            current = settings.unitSystem,
            name = { stringResource(it.label) },
            description = stringResource(settings.unitSystem.description),
            onChoose = settings::updateUnitSystem,
        )
        Text(
            stringResource(R.string.system_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EnglishUnitsSetting(settings: AppSettings) {
    val current = settings.englishUnits
    SettingSection(stringResource(R.string.english_title)) {
        ChoiceField(
            label = stringResource(R.string.english_title),
            options = EnglishUnits.entries,
            current = current,
            name = { stringResource(it.label) },
            description = if (current != EnglishUnits.AUTOMATIC) null else stringResource(
                if (settings.effectiveEnglish == EnglishUnits.BRITISH) R.string.english_auto_british else R.string.english_auto_us,
            ),
            onChoose = settings::updateEnglishUnits,
        )
        Text(
            stringResource(R.string.english_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ResultStyleSetting(settings: AppSettings) {
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    SettingSection(stringResource(R.string.style_title)) {
        Column(Modifier.selectableGroup()) {
            for ((style, title, example) in listOf(
                Triple(ResultStyle.FULL, R.string.style_full, R.string.style_full_example),
                Triple(ResultStyle.NUMBER_ONLY, R.string.style_number, R.string.style_number_example),
            )) {
                val selected = settings.resultStyle == style
                ListItem(
                    headlineContent = { Text(stringResource(title)) },
                    supportingContent = { Text(stringResource(example)) },
                    leadingContent = { RadioButton(selected = selected, onClick = null) },
                    colors = transparent,
                    modifier = Modifier.selectable(selected, role = Role.RadioButton) { settings.updateResultStyle(style) },
                )
            }
        }
        val full = settings.resultStyle == ResultStyle.FULL
        ListItem(
            headlineContent = { Text(stringResource(R.string.show_inverse)) },
            supportingContent = {
                Text(stringResource(if (full) R.string.show_inverse_summary else R.string.show_inverse_disabled))
            },
            trailingContent = { Switch(checked = full && settings.showInverse, onCheckedChange = null, enabled = full) },
            colors = transparent,
            modifier = Modifier.toggleable(
                value = full && settings.showInverse, // as the switch shows it
                enabled = full,
                role = Role.Switch,
                onValueChange = settings::updateShowInverse,
            ),
        )
        SwitchItem(R.string.reciprocal, R.string.reciprocal_summary, settings.reciprocal, settings::updateReciprocal)
    }
}

/** The name of a number format, and what it does. */
private fun describe(format: NumberFormat): Pair<Int, Int> = when (format) {
    NumberFormat.GENERAL -> R.string.format_float to R.string.format_float_desc
    NumberFormat.FIXED -> R.string.format_fixed to R.string.format_fixed_desc
    NumberFormat.SCIENTIFIC -> R.string.format_scientific to R.string.format_scientific_desc
    NumberFormat.ENGINEERING -> R.string.format_engineering to R.string.format_engineering_desc
}

/** How results are written: the format, then its precision, with samples of the two together. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NumbersSetting(settings: AppSettings) {
    val format = settings.numberFormat
    val fixed = format == NumberFormat.FIXED
    val precision = settings.precision
    SettingSection(stringResource(R.string.numbers_title)) {
        ChoiceField(
            label = stringResource(R.string.format_title),
            options = NumberFormat.entries,
            current = format,
            name = { stringResource(describe(it).first) },
            description = stringResource(describe(format).second),
            onChoose = settings::updateNumberFormat,
            example = {
                CNumbers.format(SAMPLES.first().toDouble(), it, if (it == NumberFormat.FIXED) settings.decimals else settings.digits)
            },
        )
        Text(
            stringResource(R.string.precision_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        val default = if (fixed) AppSettings.DEFAULT_DECIMALS else AppSettings.DEFAULT_DIGITS
        val update: (Int) -> Unit = if (fixed) settings::updateDecimals else settings::updateDigits
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (!fixed && precision == AppSettings.MAX_DIGITS) stringResource(R.string.digits_value_max, precision)
                else pluralStringResource(if (fixed) R.plurals.decimals_value else R.plurals.digits_value, precision, precision),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            // Always present (disabled at the default) so the row never changes height.
            TextButton(onClick = { update(default) }, enabled = precision != default) {
                Text(stringResource(R.string.reset_default, default))
            }
        }
        val label = stringResource(if (fixed) R.string.decimals_title else R.string.digits_title)
        val least = if (fixed) 0 else 1
        val interactions = remember { MutableInteractionSource() }
        Slider(
            value = precision.toFloat(),
            onValueChange = { update(it.roundToInt()) },
            valueRange = least.toFloat()..AppSettings.MAX_DIGITS.toFloat(),
            steps = AppSettings.MAX_DIGITS - least - 1,
            interactionSource = interactions,
            // The slider is as high as its thumb, 44 dp, but should be at least 48 dp to touch.
            thumb = {
                Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) { SliderDefaults.Thumb(interactions) }
            },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = precision.toString() // instead of "8.0"
            },
        )
        Column {
            for (sample in SAMPLES) {
                Text(
                    sample + " → " + CNumbers.format(sample.toDouble(), format, precision),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UnitListsSetting(settings: AppSettings) {
    SettingSection(stringResource(R.string.lists_title)) {
        SwitchItem(R.string.round_lists, R.string.round_lists_summary, settings.roundLists, settings::updateRoundLists)
        SwitchItem(R.string.show_factor, R.string.show_factor_summary, settings.showFactor, settings::updateShowFactor)
    }
}

@Composable
private fun SwitchItem(@StringRes title: Int, @StringRes summary: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(summary)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

/** A large, a round and a small number, which the formats write differently. */
private val SAMPLES = listOf("123456.789", "5", "0.000012345678")

private fun formatTime(instant: java.time.Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(instant.atZone(ZoneId.systemDefault()))

private fun formatDate(date: java.time.LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date)

/** The ISO date at the end of a data file's message, e.g. "… on 2024-02-18" or "…, 2024-02-18". */
private fun messageDate(message: String?): java.time.LocalDate? =
    message?.let { Regex("""(\d{4}-\d\d-\d\d)$""").find(it) }?.let { java.time.LocalDate.parse(it.groupValues[1]) }

/**
 * The online data, as GNU units' units_cur updates it: four sources, one button.
 */
@Composable
private fun OnlineDataSetting(status: DatabaseStatus, refresh: CurrencyRefresh, onRefresh: () -> Unit) {
    SettingSection(stringResource(R.string.data_title)) {
        val ready = status as? DatabaseStatus.Ready
        val finished = refresh as? CurrencyRefresh.Finished

        DataItem(
            title = stringResource(R.string.rates_title),
            status = ready?.currencyMessage?.let { msg ->
                val source = Regex("""rates from (.*) on """).find(msg)?.groupValues?.get(1) ?: ""
                messageDate(msg)?.let { stringResource(R.string.rates_status, source, formatDate(it)) }
            },
            result = finished?.outcome?.rates?.let { stepText(it) },
            failed = finished?.outcome?.rates is CurrencyRepository.Step.Failed,
            linkText = stringResource(R.string.currency_attribution),
            // exchangerate-api.com's terms for the open endpoint ask for this attribution link.
            linkUrl = "https://www.exchangerate-api.com",
        )
        DataItem(
            title = stringResource(R.string.crypto_title),
            status = ready?.cryptoDate?.let { stringResource(R.string.crypto_status, formatDate(it)) },
            result = finished?.outcome?.crypto?.let { stepText(it) },
            failed = finished?.outcome?.crypto is CurrencyRepository.Step.Failed,
            // CoinGecko's terms ask for this attribution link.
            linkText = stringResource(R.string.crypto_source),
            linkUrl = "https://www.coingecko.com",
        )
        DataItem(
            title = stringResource(R.string.metals_title),
            status = ready?.metalsDate?.let { stringResource(R.string.metals_status, formatDate(it)) },
            result = finished?.outcome?.metals?.let { stepText(it) },
            failed = finished?.outcome?.metals is CurrencyRepository.Step.Failed,
            linkText = stringResource(R.string.metals_source),
            linkUrl = "https://services.packetizer.com/spotprices/",
        )
        DataItem(
            title = stringResource(R.string.cpi_title),
            status = messageDate(ready?.cpiMessage)?.let { date ->
                val month = ready?.cpiMonth?.let { DateTimeFormatter.ofPattern("LLLL yyyy").format(it) }
                if (month != null) stringResource(R.string.cpi_status, formatDate(date), month) else formatDate(date)
            },
            result = when (val cpi = finished?.cpi) {
                null -> null
                CpiRepository.Outcome.Updated -> stringResource(R.string.data_updated)
                is CpiRepository.Outcome.NotDue -> stringResource(R.string.cpi_not_due, formatDate(cpi.nextDue))
                is CpiRepository.Outcome.Failed -> stringResource(R.string.data_failed, cpi.message)
            },
            failed = finished?.cpi is CpiRepository.Outcome.Failed,
            linkText = stringResource(R.string.cpi_source),
            linkUrl = "https://www.bls.gov/cpi/",
        )

        // The results show above, one for each source. The button, which was just tapped, has
        // screen readers read out how it went as a whole.
        val outcome = refreshOutcome(refresh)
        FilledTonalButton(
            onClick = onRefresh,
            enabled = refresh != CurrencyRefresh.Running,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                outcome?.let { stateDescription = it }
            },
        ) {
            if (refresh == CurrencyRefresh.Running) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(18.dp))
            }
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.data_refresh))
        }
        Text(
            stringResource(R.string.data_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How "Update all" is going or went, naming the sources that failed, or null before it is used. */
@Composable
private fun refreshOutcome(refresh: CurrencyRefresh): String? = when (refresh) {
    CurrencyRefresh.Idle -> null
    CurrencyRefresh.Running -> stringResource(R.string.data_updating)
    is CurrencyRefresh.Finished -> {
        val failed = listOfNotNull(
            R.string.rates_title.takeIf { refresh.outcome.rates is CurrencyRepository.Step.Failed },
            R.string.crypto_title.takeIf { refresh.outcome.crypto is CurrencyRepository.Step.Failed },
            R.string.metals_title.takeIf { refresh.outcome.metals is CurrencyRepository.Step.Failed },
            R.string.cpi_title.takeIf { refresh.cpi is CpiRepository.Outcome.Failed },
        ).map { stringResource(it) }
        if (failed.isEmpty()) stringResource(R.string.data_current)
        else stringResource(R.string.data_failed_sources, failed.joinToString())
    }
}

@Composable
private fun stepText(step: CurrencyRepository.Step): String = when (step) {
    is CurrencyRepository.Step.Updated -> stringResource(R.string.data_updated)
    is CurrencyRepository.Step.Current -> stringResource(R.string.rates_current, formatTime(step.next))
    is CurrencyRepository.Step.Failed -> stringResource(R.string.data_failed, step.message)
}

/** One data source: what it is, how current the data is, the last update's result, and its source link. */
@Composable
private fun DataItem(title: String, status: String?, result: String?, failed: Boolean, linkText: String, linkUrl: String) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(status ?: "", style = MaterialTheme.typography.bodyMedium)
        if (result != null) {
            Text(
                result,
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinkText(linkText, linkUrl)
    }
}

@Composable
private fun LinkText(text: String, url: String) {
    val color = MaterialTheme.colorScheme.primary
    Text(
        buildAnnotatedString {
            withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))) { append(text) }
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

/** The version, and what the license asks an app to say: its terms, and where to get the source. */
@Composable
private fun About() {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    SettingSection(stringResource(R.string.about_title)) {
        Text(stringResource(R.string.about_version, version), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.about_units), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodyMedium)
        LinkText(stringResource(R.string.about_license_link), "$SOURCE_URL/blob/main/LICENSE")
        LinkText(stringResource(R.string.about_source), SOURCE_URL)
    }
}

private const val SOURCE_URL = "https://github.com/stifflerus/smoot"
