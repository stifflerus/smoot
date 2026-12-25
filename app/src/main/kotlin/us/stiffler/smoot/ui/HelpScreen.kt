package us.stiffler.smoot.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.R

/** One piece of a help topic, in reading order. */
internal sealed interface HelpItem {
    data class Paragraph(@param:StringRes val text: Int) : HelpItem

    /**
     * A query that can be tapped to try it. [result] is what the main screen shows for it, or
     * null if it depends on downloaded data.
     */
    data class Example(val have: String, val want: String, val result: String?) : HelpItem

    /** An expression to read, not to try. */
    data class Code(val text: String) : HelpItem

    /** What a button does, next to the icon it has in the app. */
    data class Button(val icon: ImageVector, @param:StringRes val text: Int) : HelpItem
}

internal class HelpTopic(@param:StringRes val title: Int, vararg val items: HelpItem)

/** The help, from the basic workflow to the finer points. HelpTest checks the examples' results. */
internal val HelpTopics = listOf(
    HelpTopic(
        R.string.help_basics,
        HelpItem.Paragraph(R.string.help_basics_have),
        HelpItem.Paragraph(R.string.help_basics_want),
        HelpItem.Example("3 ft", "cm", "91.44 cm"),
        HelpItem.Paragraph(R.string.help_basics_result),
        HelpItem.Button(Icons.Filled.SwapVert, R.string.help_button_swap),
        HelpItem.Button(Icons.Filled.ClearAll, R.string.help_button_clear),
        HelpItem.Button(Icons.Filled.ContentCopy, R.string.help_button_copy),
    ),
    HelpTopic(
        R.string.help_finding,
        HelpItem.Paragraph(R.string.help_finding_typing),
        HelpItem.Paragraph(R.string.help_finding_compatible),
        HelpItem.Paragraph(R.string.help_finding_names),
        HelpItem.Button(Icons.AutoMirrored.Outlined.MenuBook, R.string.help_button_units),
        HelpItem.Paragraph(R.string.help_finding_hold),
    ),
    HelpTopic(
        R.string.help_temperature,
        HelpItem.Paragraph(R.string.help_temperature_reading),
        HelpItem.Example("tempF(75)", "tempC", "tempC(23.888889)"),
        HelpItem.Example("tempC(20)", "tempF", "tempF(68)"),
        HelpItem.Paragraph(R.string.help_temperature_difference),
        HelpItem.Example("10 degC", "degF", "18 degF"),
    ),
    HelpTopic(
        R.string.help_compound,
        HelpItem.Paragraph(R.string.help_compound_intro),
        HelpItem.Example("60 miles/hour", "km/hour", "96.56064 km/hour"),
        HelpItem.Example("1500 W * 3 hours", "kWh", "4.5 kWh"),
        HelpItem.Example("150 lbf / 12 in^2", "psi", "12.5 psi"),
        HelpItem.Paragraph(R.string.help_compound_space),
        HelpItem.Paragraph(R.string.help_compound_sum),
        HelpItem.Example("5 ft + 7 in", "cm", "170.18 cm"),
        HelpItem.Paragraph(R.string.help_compound_fraction),
        HelpItem.Example("1|2 inch", "mm", "12.7 mm"),
    ),
    HelpTopic(
        R.string.help_lists,
        HelpItem.Paragraph(R.string.help_lists_split),
        HelpItem.Example("170 cm", "ft;in", "5 ft + 6.9291339 in"),
        HelpItem.Example("100 days", "week;day", "14 week + 2 day"),
        HelpItem.Paragraph(R.string.help_lists_named),
        HelpItem.Example("10000 s", "hms", "2 hr + 46 min + 40 sec"),
        HelpItem.Paragraph(R.string.help_lists_round),
        HelpItem.Paragraph(R.string.help_lists_have),
        HelpItem.Paragraph(R.string.help_lists_fraction),
        HelpItem.Example("1.75 cup", "1|2 cup;1|4 cup", "3|2 cup + 1|4 cup"),
        HelpItem.Paragraph(R.string.help_lists_factor),
    ),
    HelpTopic(
        R.string.help_mismatch,
        HelpItem.Paragraph(R.string.help_mismatch_error),
        HelpItem.Paragraph(R.string.help_mismatch_reciprocal),
    ),
    HelpTopic(
        R.string.help_definition,
        HelpItem.Paragraph(R.string.help_definition_blank),
        HelpItem.Example("newton", "", "1 kg m / s^2"),
        HelpItem.Example("smoot", "", "1.7018 m"),
    ),
    HelpTopic(
        R.string.help_variables,
        HelpItem.Paragraph(R.string.help_variables_intro),
        HelpItem.Button(Icons.Outlined.Bookmarks, R.string.help_button_variables),
        HelpItem.Paragraph(R.string.help_variables_use),
        HelpItem.Code("_desk = 4 ft * 30 in"),
        HelpItem.Code("2 _desk → m^2"),
        HelpItem.Paragraph(R.string.help_variables_insert),
        HelpItem.Paragraph(R.string.help_variables_text),
    ),
    HelpTopic(
        R.string.help_custom,
        HelpItem.Paragraph(R.string.help_custom_intro),
        HelpItem.Paragraph(R.string.help_custom_kinds),
        HelpItem.Paragraph(R.string.help_custom_base),
        HelpItem.Paragraph(R.string.help_custom_replace),
        HelpItem.Paragraph(R.string.help_custom_shared),
    ),
    HelpTopic(
        R.string.help_history,
        HelpItem.Paragraph(R.string.help_history_recorded),
        HelpItem.Button(Icons.Filled.History, R.string.help_button_history),
        HelpItem.Paragraph(R.string.help_history_previous),
    ),
    HelpTopic(
        R.string.help_numbers,
        HelpItem.Paragraph(R.string.help_numbers_exponent),
        HelpItem.Example("1 au", "km", "1.4959787e+08 km"),
        HelpItem.Paragraph(R.string.help_numbers_format),
        HelpItem.Paragraph(R.string.help_numbers_only),
    ),
    HelpTopic(
        R.string.help_english,
        HelpItem.Paragraph(R.string.help_english_setting),
        HelpItem.Paragraph(R.string.help_english_names),
        HelpItem.Example("1 brgallon", "usgallon", "1.2009499 usgallon"),
    ),
    HelpTopic(
        R.string.help_systems,
        HelpItem.Paragraph(R.string.help_systems_what),
        HelpItem.Paragraph(R.string.help_systems_records),
    ),
    HelpTopic(
        R.string.help_online,
        HelpItem.Paragraph(R.string.help_online_update),
        HelpItem.Example("100 USD", "euro", null),
        HelpItem.Example("1 bitcoin", "USD", null),
        HelpItem.Example("goldounce", "USD", null),
        HelpItem.Example("100 USdollars_in(1970)", "USD", null),
    ),
)

/** How to use the app, on one page. Tapping an example calls [onTry] with its two fields. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit, onTry: (have: String, want: String) -> Unit) {
    val title = stringResource(R.string.help)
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
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Text(stringResource(R.string.help_intro), style = MaterialTheme.typography.bodyLarge)
            for (topic in HelpTopics) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(topic.title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { heading() },
                    )
                    for (item in topic.items) HelpItemView(item, onTry)
                }
            }
        }
    }
}

@Composable
private fun HelpItemView(item: HelpItem, onTry: (String, String) -> Unit) {
    when (item) {
        is HelpItem.Paragraph -> Text(stringResource(item.text), style = MaterialTheme.typography.bodyMedium)
        is HelpItem.Example -> ExampleRow(item) { onTry(item.have, item.want) }
        is HelpItem.Code -> Text(
            item.text,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        is HelpItem.Button -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(item.icon, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(item.text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ExampleRow(example: HelpItem.Example, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (example.want.isEmpty()) example.have else "${example.have} → ${example.want}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Monospace,
                )
                example.result?.let { Text("= $it", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace) }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}
