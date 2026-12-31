package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.xingguangcuican6666.localdream.oss.BuildConfig
import io.github.xingguangcuican6666.localdream.oss.R

private const val PROJECT = "https://github.com/xingguangcuican6666/local-dream-oss"
internal val appVersion = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

@Composable
internal fun AboutPage() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(88.dp).clip(MaterialTheme.shapes.extraLarge).background(Color.White)
                .graphicsLayer {
                    scaleX = 1.5f
                    scaleY = 1.5f
                },
        )
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
        SelectionContainer {
            Text(appVersion, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    SettingsGroup {
        AboutLink(Icons.Default.Code, R.string.about_project, PROJECT)
        SettingsDivider(56.dp)
        AboutLink(Icons.Default.NewReleases, R.string.about_releases, "$PROJECT/releases")
        SettingsDivider(56.dp)
        AboutLink(Icons.Default.BugReport, R.string.about_issues, "$PROJECT/issues")
        SettingsDivider(56.dp)
        AboutLink(Icons.AutoMirrored.Filled.MenuBook, R.string.about_docs, "https://ld-guide.chino.icu")
    }
    SettingsGroup(R.string.about_credits) {
        AboutLink(Icons.Default.FavoriteBorder, R.string.about_upstream, "https://github.com/xororz/local-dream", "xororz/local-dream")
        SettingsDivider(56.dp)
        AboutLink(Icons.Default.Description, R.string.about_license, "$PROJECT/blob/dev/LICENSE-PolyForm-Noncommercial-1.0.0.txt", "PolyForm Noncommercial 1.0.0")
        SettingsDivider(56.dp)
        AboutLink(Icons.Default.Description, R.string.about_upstream_license, "$PROJECT/blob/dev/LICENSE", "CC BY-NC 4.0")
    }
    SettingsGroup(R.string.about_devices) {
        Text(
            stringResource(R.string.must_read),
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutLink(icon: ImageVector, @StringRes title: Int, url: String, summary: String? = null) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    SettingsLink(icon, title, summary) {
        try {
            handler.openUri(url)
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, R.string.about_link_error, Toast.LENGTH_SHORT).show()
        }
    }
}
