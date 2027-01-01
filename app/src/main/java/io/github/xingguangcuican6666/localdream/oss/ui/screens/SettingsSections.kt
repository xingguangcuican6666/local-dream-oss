package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.*
import io.github.xingguangcuican6666.localdream.oss.utils.LocalNetworkPermission
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
private fun PreferenceSwitch(
    prefs: SharedPreferences,
    key: String,
    default: Boolean,
    @StringRes title: Int,
    @StringRes hint: Int,
    details: @Composable (() -> Unit)? = null,
) {
    var checked by remember(prefs, key) { mutableStateOf(prefs.getBoolean(key, default)) }
    SwitchSettingRow(stringResource(title), stringResource(hint), checked) {
        checked = it
        prefs.edit { putBoolean(key, it) }
    }
    if (details != null) {
        AnimatedVisibility(checked) {
            Column {
                SettingsDivider()
                details()
            }
        }
    }
}

@Composable
internal fun GenerationSettings(prefs: SharedPreferences) {
    SettingsGroup {
        PreferenceSwitch(prefs, "use_img2img", true, R.string.settings_img2img, R.string.img2img_hint)
    }
    SettingsGroup {
        PreferenceSwitch(prefs, "show_diffusion_process", false, R.string.show_process, R.string.show_process_hint) {
            var stride by remember { mutableIntStateOf(prefs.getInt("show_diffusion_stride", 1)) }
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.preview_stride), style = MaterialTheme.typography.titleSmall)
                Text(
                    pluralStringResource(R.plurals.preview_stride_hint, stride, stride),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = stride.toFloat(),
                    onValueChange = {
                        stride = it.roundToInt()
                        prefs.edit { putInt("show_diffusion_stride", stride) }
                    },
                    valueRange = 1f..10f,
                    steps = 8,
                )
            }
        }
    }
}

@Composable
internal fun MemorySettings(prefs: SharedPreferences) {
    SettingsGroup {
        PreferenceSwitch(prefs, "sdxl_lowram", true, R.string.sdxl_lowram, R.string.sdxl_lowram_hint)
    }
    SettingsGroup {
        PreferenceSwitch(prefs, "anima_lowram", true, R.string.anima_lowram, R.string.anima_lowram_hint) {
            PreferenceSwitch(prefs, "anima_seq_dit", false, R.string.anima_seq_dit, R.string.anima_seq_dit_hint)
        }
    }
    // Only ConvRot devices keep the DiT resident between stages.
    if (DitEngine.usesConvRotWeights()) {
        SettingsGroup {
            PreferenceSwitch(prefs, "dit_lowram", false, R.string.dit_lowram, R.string.dit_lowram_hint)
        }
    }
}

@Composable
internal fun NetworkSettings(prefs: SharedPreferences) {
    val context = LocalContext.current
    val granted = rememberLocalNetworkGranted()
    var listen by remember { mutableStateOf(prefs.getBoolean("listen_on_all_addresses", false)) }
    fun setListening(enabled: Boolean) {
        listen = enabled
        prefs.edit { putBoolean("listen_on_all_addresses", enabled) }
    }
    val enable = rememberLocalNetworkRequest { setListening(true) }
    val blocked = listen && !granted
    SettingsGroup {
        PreferenceSwitch(prefs, "enable_openai_api", true, R.string.openai_compat_api, R.string.openai_compat_api_hint) {
            var key by remember { mutableStateOf(prefs.getString("openai_api_key", "").orEmpty()) }
            var visible by remember { mutableStateOf(false) }
            fun update(value: String) {
                key = value
                prefs.edit { putString("openai_api_key", value) }
            }
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalApiStatus()
                OutlinedTextField(
                    value = key,
                    onValueChange = ::update,
                    label = { Text(stringResource(R.string.openai_api_key)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton({ visible = !visible }) {
                            Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, stringResource(R.string.studio_visibility))
                        }
                    },
                )
                Text(
                    stringResource(R.string.openai_api_key_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { update("") }, enabled = key.isNotEmpty(), modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.clear))
                }
            }
        }
    }
    SettingsGroup {
        SwitchSettingRow(
            title = stringResource(R.string.listen_on_all_addresses),
            description = stringResource(if (blocked) R.string.listen_on_all_addresses_blocked else R.string.listen_on_all_addresses_hint),
            checked = listen && granted,
        ) { if (it) enable() else setListening(false) }
        if (blocked) {
            TextButton(
                onClick = { context.startActivity(LocalNetworkPermission.settingsIntent(context)) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text(stringResource(R.string.open_settings))
            }
        }
    }
}

@Composable
internal fun DataSettings(prefs: SharedPreferences, onFiles: () -> Unit, onBackup: () -> Unit, onCleanTemp: () -> Unit) {
    SettingsGroup {
        SettingsLink(Icons.Default.FolderOpen, R.string.file_manager, onClick = onFiles)
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.SettingsBackupRestore, R.string.backup_restore, onClick = onBackup)
        SettingsDivider(56.dp)
        SettingsLink(Icons.Default.CleaningServices, R.string.clean_temp_files, onClick = onCleanTemp)
    }
    SettingsGroup {
        PreferenceSwitch(prefs, "enable_log_capture", false, R.string.capture_logs, R.string.capture_logs_hint)
    }
}

@Composable
internal fun PromptSettings(prefs: SharedPreferences, onEmbeddings: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { TagAutocompleteRepository.getInstance(context) }
    val state by repository.state.collectAsState()
    var importing by remember { mutableStateOf(false) }
    var translation by rememberSaveable { mutableStateOf(false) }
    val failed = stringResource(R.string.tag_import_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = getFileNameFromUri(context, uri)
        importing = true
        scope.launch {
            val result = if (translation) repository.importTranslationCsv(uri, name) else repository.importMainCsv(uri, name)
            importing = false
            val message = when (result) {
                is ImportResult.Success -> resources.getQuantityString(R.plurals.tag_import_success, result.lineCount, result.lineCount)
                is ImportResult.Error -> failed
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    SettingsGroup {
        PreferenceSwitch(prefs, "enable_tag_autocomplete", true, R.string.tag_autocomplete, R.string.tag_autocomplete_hint) {
            DictionaryRow(
                R.string.tag_main_dictionary,
                R.string.tag_main_dictionary_hint,
                state.mainImported,
                state.mainFileName,
                state.mainEntryCount,
                importing,
                onImport = {
                    translation = false
                    picker.launch("*/*")
                },
                onClear = repository::clearMainCsv,
            )
            SettingsDivider()
            DictionaryRow(
                R.string.tag_translation_dictionary,
                R.string.tag_translation_dictionary_hint,
                state.translationImported,
                state.translationFileName,
                state.translationEntryCount,
                importing,
                onImport = {
                    translation = true
                    picker.launch("*/*")
                },
                onClear = repository::clearTranslationCsv,
            )
        }
    }
    SettingsGroup {
        SettingsLink(Icons.Default.Description, R.string.embedding_manager, onClick = onEmbeddings)
    }
}

@Composable
private fun DictionaryRow(
    @StringRes title: Int,
    @StringRes hint: Int,
    imported: Boolean,
    filename: String?,
    count: Int,
    busy: Boolean,
    onImport: () -> Unit,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        Text(
            if (imported) pluralStringResource(R.plurals.tag_imported_status, count, filename.orEmpty(), count) else stringResource(hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onImport, enabled = !busy) {
                Text(stringResource(if (imported) R.string.tag_reimport else R.string.tag_import))
            }
            if (imported) {
                TextButton(onClick = onClear, enabled = !busy) { Text(stringResource(R.string.tag_clear)) }
            }
        }
    }
}

@Composable
internal fun DownloadSettings(current: DownloadSource, onChange: (DownloadSource) -> Unit) {
    var custom by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsGroup(R.string.download_source) {
        Column(Modifier.selectableGroup()) {
            PresetSource(R.string.source_huggingface, DownloadSource.HuggingFace, current, onChange)
            SettingsDivider()
            PresetSource(R.string.source_hf_mirror, DownloadSource.Mirror, current, onChange)
            SettingsDivider()
            val active = current.id == "custom"
            SettingsRadioRow(stringResource(R.string.source_custom), current.url.takeIf { active }, active) {
                custom = if (active) current.url else "https://"
            }
        }
    }
    custom?.let { draft ->
        val url = draft.trim()
        AlertDialog(
            onDismissRequest = { custom = null },
            title = { Text(stringResource(R.string.source_custom)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { custom = it },
                    label = { Text(stringResource(R.string.download_from)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = url.toHttpUrlOrNull() != null,
                    onClick = {
                        onChange(DownloadSource("custom", url))
                        custom = null
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { custom = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun PresetSource(@StringRes label: Int, preset: DownloadSource, current: DownloadSource, onChange: (DownloadSource) -> Unit) {
    SettingsRadioRow(stringResource(label), preset.url, current.id == preset.id) {
        if (current != preset) onChange(preset)
    }
}
