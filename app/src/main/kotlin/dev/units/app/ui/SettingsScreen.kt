package dev.units.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.units.app.AppSettings
import dev.units.app.R
import dev.units.core.CNumbers
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: AppSettings, onBack: () -> Unit) {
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
            DigitsSetting(settings)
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
            if (digits != AppSettings.DEFAULT_DIGITS) {
                TextButton(onClick = { settings.updateDigits(AppSettings.DEFAULT_DIGITS) }) {
                    Text(stringResource(R.string.reset_default, AppSettings.DEFAULT_DIGITS))
                }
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
