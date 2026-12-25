package us.stiffler.smoot.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import us.stiffler.smoot.BuildConfig
import us.stiffler.smoot.R

/**
 * What the app is, whose it is, and where to get its source, which its license asks an app to say.
 * A build that isn't a release has a [commit], which stands in for the [version] and links to GitHub.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutSheet(version: String = BuildConfig.VERSION_NAME, commit: String = BuildConfig.COMMIT, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Logo()
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.app_name), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                if (commit.isEmpty()) {
                    Text(
                        stringResource(R.string.about_version, version),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Link(stringResource(R.string.about_version, commit.take(7)), "$SOURCE_URL/commit/$commit")
                }
            }
            Paragraph(R.string.about_description)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Link(stringResource(R.string.about_source), SOURCE_URL)
                Link(stringResource(R.string.about_license_link), "$SOURCE_URL/blob/main/LICENSE")
            }
            Paragraph(R.string.about_copyright)
            Paragraph(R.string.about_database)
            Paragraph(R.string.about_license)
        }
    }
}

/** The launcher icon. Its picture has a margin for launchers to cut into, of which little is kept. */
@Composable
private fun Logo() {
    Box(
        Modifier.size(96.dp).clip(MaterialTheme.shapes.extraLarge).background(colorResource(R.color.ic_launcher_background)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, Modifier.requiredSize(144.dp))
    }
}

@Composable
private fun Paragraph(@StringRes text: Int) =
    Text(stringResource(text), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)

@Composable
private fun Link(text: String, url: String) {
    val browser = LocalUriHandler.current
    // Without a browser there is nothing to open it with.
    TextButton(onClick = { try { browser.openUri(url) } catch (_: IllegalArgumentException) {} }) { Text(text) }
}

private const val SOURCE_URL = "https://github.com/stifflerus/smoot"
