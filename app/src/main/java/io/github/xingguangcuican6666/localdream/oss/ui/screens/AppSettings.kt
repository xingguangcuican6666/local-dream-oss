package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.SharedPreferences
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.DownloadSource
import io.github.xingguangcuican6666.localdream.oss.data.GenerationPreferences
import io.github.xingguangcuican6666.localdream.oss.data.ModelStorage
import io.github.xingguangcuican6666.localdream.oss.navigation.popBackStackIfResumed
import io.github.xingguangcuican6666.localdream.oss.ui.theme.*
import kotlinx.coroutines.CancellationException

private enum class SettingsPage(@param:StringRes val title: Int) {
    HOME(R.string.settings),
    APPEARANCE(R.string.appearance),
    GENERATION(R.string.settings_generation),
    PROMPTS(R.string.prompt_tab),
    MODELS(R.string.settings_models),
    MEMORY(R.string.settings_memory),
    NETWORK(R.string.settings_network),
    DATA(R.string.settings_data),
    ABOUT(R.string.settings_about),
}

@Composable
internal fun AppSettings(
    visible: Boolean,
    onDismiss: () -> Unit,
    preferences: SharedPreferences,
    generationPreferences: GenerationPreferences,
    onSourceChange: (DownloadSource) -> Unit,
    onEmbeddings: () -> Unit,
    onFiles: () -> Unit,
    onBackup: () -> Unit,
    onCleanTemp: () -> Unit,
    startInAbout: Boolean = false,
) {
    // Keep the studio mounted while the settings overlay is open.
    val offset = remember { Animatable(if (visible) 0f else 1f) }
    val slide = tween<Float>(Motion.DurationLong, easing = Motion.Emphasized)
    LaunchedEffect(visible) {
        offset.animateTo(if (visible) 0f else 1f, slide)
    }
    if (!visible && offset.value >= 1f) return

    val start = if (startInAbout) SettingsPage.ABOUT else SettingsPage.HOME
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    // Detail pages use NavHost's predictive back. Only the entry page dismisses the overlay.
    PredictiveBackHandler(enabled = visible && entry?.destination?.route == start.name) { progress ->
        try {
            progress.collect { offset.snapTo(it.progress) }
            onDismiss()
        } catch (_: CancellationException) {
            offset.animateTo(0f, slide)
        }
    }
    NavHost(
        navController = nav,
        startDestination = start.name,
        modifier = Modifier.fillMaxSize()
            .graphicsLayer { translationX = size.width * offset.value }
            .background(MaterialTheme.colorScheme.surface),
        enterTransition = { sharedAxisXEnter() },
        exitTransition = { sharedAxisXExit() },
        popEnterTransition = { sharedAxisXPopEnter() },
        popExitTransition = { sharedAxisXPopExit() },
        predictivePopEnterTransition = { _ -> sharedAxisXPredictivePopEnter() },
        predictivePopExitTransition = { _ -> sharedAxisXPredictivePopExit() },
    ) {
        SettingsPage.entries.forEach { page ->
            composable(page.name) {
                SettingsLayout(
                    title = page.title,
                    onBack = {
                        if (page == start) onDismiss() else nav.popBackStackIfResumed()
                    },
                ) {
                    when (page) {
                        SettingsPage.HOME -> SettingsIndex { target ->
                            if (nav.currentDestination?.route == page.name) {
                                nav.navigate(target.name) { launchSingleTop = true }
                            }
                        }

                        SettingsPage.APPEARANCE -> AppearanceSection()

                        SettingsPage.GENERATION -> GenerationSettings(preferences)

                        SettingsPage.PROMPTS -> PromptSettings(preferences, onEmbeddings)

                        SettingsPage.MODELS -> {
                            val source by generationPreferences.downloadSource.collectAsState(initial = null)
                            source?.let {
                                DownloadSettings(it, onSourceChange)
                                if (ModelStorage.isChoiceShown(LocalContext.current)) ModelStorageSection()
                            }
                        }

                        SettingsPage.MEMORY -> MemorySettings(preferences)

                        SettingsPage.NETWORK -> NetworkSettings(preferences)

                        SettingsPage.DATA -> DataSettings(preferences, onFiles, onBackup, onCleanTemp)

                        SettingsPage.ABOUT -> AboutPage()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsLayout(@StringRes title: Int, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val behavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(behavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                scrollBehavior = behavior,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()
                    .imePadding().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SettingsIndex(open: (SettingsPage) -> Unit) {
    val storage = ModelStorage.isChoiceShown(LocalContext.current)
    SettingsGroup(R.string.settings_workspace) {
        SettingsLink(Icons.Default.Palette, SettingsPage.APPEARANCE.title, appearanceSummary()) { open(SettingsPage.APPEARANCE) }
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.Image, SettingsPage.GENERATION.title, stringResource(R.string.settings_generation_summary)) { open(SettingsPage.GENERATION) }
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.TextFields, SettingsPage.PROMPTS.title, stringResource(R.string.settings_prompts_summary)) { open(SettingsPage.PROMPTS) }
    }
    SettingsGroup(R.string.settings_system) {
        SettingsLink(
            Icons.Default.CloudDownload,
            SettingsPage.MODELS.title,
            stringResource(if (storage) R.string.settings_models_summary else R.string.download_source),
        ) { open(SettingsPage.MODELS) }
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.Memory, SettingsPage.MEMORY.title, stringResource(R.string.settings_memory_summary)) { open(SettingsPage.MEMORY) }
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.Lan, SettingsPage.NETWORK.title, stringResource(R.string.settings_network_summary)) { open(SettingsPage.NETWORK) }
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.FolderOpen, SettingsPage.DATA.title, stringResource(R.string.settings_data_summary)) { open(SettingsPage.DATA) }
    }
    SettingsGroup {
        SettingsLink(Icons.Default.Info, SettingsPage.ABOUT.title, appVersion) { open(SettingsPage.ABOUT) }
    }
}

@Composable
internal fun SettingsGroup(@StringRes label: Int? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null) {
            Text(
                stringResource(label),
                modifier = Modifier.padding(start = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(content = content)
        }
    }
}

@Composable
internal fun SettingsDivider(start: Dp = 16.dp) {
    HorizontalDivider(Modifier.padding(start = start, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
}

@Composable
internal fun SettingsLink(icon: ImageVector, @StringRes title: Int, summary: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SwitchSettingRow(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun SettingsRadioRow(
    title: String,
    description: String?,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
            )
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RadioButton(selected = selected, onClick = null, enabled = enabled)
    }
}
