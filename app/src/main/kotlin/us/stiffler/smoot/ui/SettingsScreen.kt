package us.stiffler.smoot.ui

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import us.stiffler.smoot.R
import us.stiffler.smoot.ResultStyle
import us.stiffler.smoot.UnitSystem
import us.stiffler.smoot.core.CNumbers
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
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            UnitSystemSetting(settings)
            ResultStyleSetting(settings)
            DigitsSetting(settings)
            CurrencySetting(status, currencyRefresh, onRefreshCurrency)
        }
    }
}

@Composable
internal fun SettingSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

/** A dropdown of unit systems: names in the menu, the selected system's description under the field. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitSystemSetting(settings: AppSettings) {
    var expanded by remember { mutableStateOf(false) }
    val current = settings.unitSystem
    SettingSection(stringResource(R.string.system_title)) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = stringResource(current.label),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text(stringResource(R.string.system_title)) },
                supportingText = { Text(stringResource(current.description)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (system in UnitSystem.entries) {
                    DropdownMenuItem(
                        text = { Text(stringResource(system.label)) },
                        trailingIcon = if (system == current) {
                            { Icon(Icons.Filled.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            settings.updateUnitSystem(system)
                            expanded = false
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.system_summary),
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
            headlineContent = { Text(stringResource(R.string.show_reciprocal)) },
            supportingContent = {
                Text(stringResource(if (full) R.string.show_reciprocal_summary else R.string.show_reciprocal_disabled))
            },
            trailingContent = { Switch(checked = full && settings.showReciprocal, onCheckedChange = null, enabled = full) },
            colors = transparent,
            modifier = Modifier.toggleable(
                value = settings.showReciprocal,
                enabled = full,
                role = Role.Switch,
                onValueChange = settings::updateShowReciprocal,
            ),
        )
    }
}

@Composable
private fun DigitsSetting(settings: AppSettings) {
    val digits = settings.digits
    SettingSection(stringResource(R.string.digits_title)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (digits == AppSettings.MAX_DIGITS) stringResource(R.string.digits_value_max, digits)
                else digits.toString(),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            // Always present (disabled at the default) so the row never changes height.
            TextButton(
                onClick = { settings.updateDigits(AppSettings.DEFAULT_DIGITS) },
                enabled = digits != AppSettings.DEFAULT_DIGITS,
            ) {
                Text(stringResource(R.string.reset_default, AppSettings.DEFAULT_DIGITS))
            }
        }
        val label = stringResource(R.string.digits_title)
        Slider(
            value = digits.toFloat(),
            onValueChange = { settings.updateDigits(it.roundToInt()) },
            valueRange = 1f..AppSettings.MAX_DIGITS.toFloat(),
            steps = AppSettings.MAX_DIGITS - 2,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
        Text(
            "π = " + CNumbers.formatG(Math.PI, digits) + "    1/3 = " + CNumbers.formatG(1.0 / 3, digits),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.digits_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatTime(instant: java.time.Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(instant.atZone(ZoneId.systemDefault()))

@Composable
private fun CurrencySetting(status: DatabaseStatus, refresh: CurrencyRefresh, onRefresh: () -> Unit) {
    SettingSection(stringResource(R.string.currency_title)) {
        val ready = status as? DatabaseStatus.Ready
        val message = ready?.currencyMessage
        Text(message?.let { "$it." } ?: "", style = MaterialTheme.typography.bodyMedium)
        val cpiMessage = ready?.cpiMessage
        if (cpiMessage != null) {
            val month = ready.cpiMonth?.let { DateTimeFormatter.ofPattern("LLLL yyyy").format(it) }
            Text(
                if (month != null) stringResource(R.string.cpi_message, cpiMessage, month) else "$cpiMessage.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onRefresh, enabled = refresh != CurrencyRefresh.Running) {
                if (refresh == CurrencyRefresh.Running) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(18.dp))
                }
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.currency_refresh))
            }
        }
        val outcome = (refresh as? CurrencyRefresh.Finished)?.outcome
        if (outcome != null) {
            Text(
                when (outcome) {
                    is CurrencyRepository.Outcome.Updated -> listOfNotNull(
                        outcome.ratesCurrentUntil?.let { stringResource(R.string.currency_prices_only, formatTime(it)) }
                            ?: stringResource(R.string.currency_updated),
                        outcome.pricesProblem?.let { stringResource(R.string.currency_prices_failed, it) },
                    ).joinToString(" ")
                    is CurrencyRepository.Outcome.AlreadyCurrent -> stringResource(
                        R.string.currency_current,
                        formatTime(outcome.nextUpdate),
                    )
                    is CurrencyRepository.Outcome.Failed -> stringResource(R.string.currency_failed, outcome.message)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (outcome is CurrencyRepository.Outcome.Failed || (outcome as? CurrencyRepository.Outcome.Updated)?.pricesProblem != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        when (val cpi = (refresh as? CurrencyRefresh.Finished)?.cpi) {
            null -> {}
            else -> Text(
                when (cpi) {
                    CpiRepository.Outcome.Updated -> stringResource(R.string.cpi_updated)
                    is CpiRepository.Outcome.NotDue -> stringResource(
                        R.string.cpi_not_due,
                        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(cpi.nextDue),
                    )
                    is CpiRepository.Outcome.Failed -> stringResource(R.string.cpi_failed, cpi.message)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (cpi is CpiRepository.Outcome.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // exchangerate-api.com's terms for the open endpoint ask for this attribution link.
        val linkColor = MaterialTheme.colorScheme.primary
        Text(
            buildAnnotatedString {
                withLink(LinkAnnotation.Url("https://www.exchangerate-api.com", TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) {
                    append(stringResource(R.string.currency_attribution))
                }
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            buildAnnotatedString {
                withLink(LinkAnnotation.Url("https://services.packetizer.com/spotprices/", TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) {
                    append(stringResource(R.string.currency_prices_attribution))
                }
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            stringResource(R.string.currency_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
