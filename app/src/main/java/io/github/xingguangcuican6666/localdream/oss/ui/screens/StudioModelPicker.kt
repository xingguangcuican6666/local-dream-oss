package io.github.xingguangcuican6666.localdream.oss.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.ExternalModel
import io.github.xingguangcuican6666.localdream.oss.data.Model
import io.github.xingguangcuican6666.localdream.oss.remote.ImageApi
import io.github.xingguangcuican6666.localdream.oss.remote.imageEndpoint
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun StudioModelPicker(
    state: StudioState,
    models: List<Model>,
    selected: Model?,
    localLabel: String,
    onLibrary: () -> Unit,
    close: () -> Unit,
) {
    var editing by remember { mutableStateOf(state.active?.takeIf { it.needsKey }) }
    val entry = editing
    if (entry != null) {
        key(entry.id) {
            ProfileEditor(entry, state, onCancel = { editing = null }, onCopy = {
                editing = it.copy(id = UUID.randomUUID().toString(), label = "", model = "")
            }, close = close)
        }
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.studio_choose)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth()) {
                item {
                    Text(stringResource(R.string.studio_external), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                items(state.profiles, key = { it.id }) { profile ->
                    ModelRow(
                        profile.title,
                        if (profile.needsKey) stringResource(R.string.studio_enter_key) else imageEndpoint(profile.base).host,
                        state.active?.id == profile.id,
                        onClick = {
                            if (profile.needsKey) {
                                editing = profile
                            } else {
                                state.select(profile.id)
                                close()
                            }
                        },
                        edit = { editing = profile },
                    )
                }
                item {
                    TextButton({ editing = ExternalModel() }) {
                        Icon(Icons.Default.Add, null)
                        Text(stringResource(R.string.studio_add_api))
                    }
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text(localLabel, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                items(models, key = { "model:" + it.id }) { model ->
                    ModelRow(
                        model.name,
                        when {
                            model.isDit -> "DiT"
                            model.runOnCpu -> "CPU / GPU"
                            else -> "NPU"
                        },
                        state.active == null && selected?.id == model.id,
                        onClick = {
                            state.select(model.id)
                            close()
                        },
                    )
                }
                item {
                    TextButton({
                        close()
                        onLibrary()
                    }) { Text(stringResource(R.string.available_models)) }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ModelRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, edit: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (edit != null) IconButton(edit) { Icon(Icons.Default.Edit, stringResource(R.string.studio_edit_api), Modifier.size(20.dp)) }
    }
}

@Composable
private fun ProfileEditor(entry: ExternalModel, state: StudioState, onCancel: () -> Unit, onCopy: (ExternalModel) -> Unit, close: () -> Unit) {
    val existing = state.profiles.any { it.id == entry.id }
    var draft by remember { mutableStateOf(entry) }
    var visible by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val wide = Modifier.fillMaxWidth()
    val endpoint = remember(draft.base) { runCatching { imageEndpoint(draft.base) }.getOrNull() }
    val valid = endpoint != null && endpoint.query == null && draft.model.isNotBlank()
    fun persist(remove: Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                if (remove) {
                    state.deleteProfile(entry.id)
                } else {
                    state.saveProfile(
                        draft.copy(
                            label = draft.label.trim(),
                            base = draft.base.trim(),
                            model = draft.model.trim(),
                            key = draft.key.trim(),
                            needsKey = false,
                        ),
                    )
                }
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure = true
                saving = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onCancel() },
        title = { Text(stringResource(if (existing) R.string.studio_edit_api else R.string.studio_add_api)) },
        text = {
            Column(wide.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    draft.label,
                    { draft = draft.copy(label = it) },
                    wide,
                    singleLine = true,
                    label = { Text(stringResource(R.string.studio_alias)) },
                    shape = MaterialTheme.shapes.medium,
                )
                OutlinedTextField(
                    draft.base,
                    { if (it != draft.base) draft = draft.copy(base = it, key = "") },
                    wide,
                    label = { Text("Base URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = endpoint == null || endpoint.query != null,
                    shape = MaterialTheme.shapes.medium,
                )
                if (endpoint?.isHttps == false) Text(stringResource(R.string.studio_plain), color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    draft.key, { draft = draft.copy(key = it) }, wide, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    label = { Text("API Key") }, shape = MaterialTheme.shapes.medium,
                    trailingIcon = {
                        IconButton({ visible = !visible }) {
                            Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, stringResource(R.string.studio_visibility))
                        }
                    },
                )
                Row(wide.clickable { draft = draft.copy(rememberKey = !draft.rememberKey) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(draft.rememberKey, null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.studio_remember), style = MaterialTheme.typography.bodyMedium)
                }
                key(draft.base, draft.key) {
                    ModelIdField(draft, endpoint != null && endpoint.query == null) { draft = draft.copy(model = it) }
                }
                Text(stringResource(R.string.studio_notice), style = MaterialTheme.typography.bodySmall)
                if (failure) Text(stringResource(R.string.studio_profile_error), color = MaterialTheme.colorScheme.error)
                if (existing) {
                    Row(wide, horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ onCopy(draft) }, enabled = !saving) { Text(stringResource(R.string.studio_copy)) }
                        TextButton({ deleting = true }, enabled = !saving) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ persist(false) }, enabled = valid && !saving) { Text(stringResource(R.string.studio_apply)) } },
        dismissButton = { TextButton(onCancel, enabled = !saving) { Text(stringResource(R.string.cancel)) } },
    )
    if (deleting) {
        ModelRunConfirmDialog(
            title = stringResource(R.string.delete_model),
            text = entry.title,
            onConfirm = {
                deleting = false
                persist(true)
            },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun ModelIdField(draft: ExternalModel, valid: Boolean, change: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val client = remember { ImageApi() }
    DisposableEffect(client) { onDispose { client.cancel() } }
    var choices by remember { mutableStateOf(emptyList<String>()) }
    var searching by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    OutlinedTextField(
        draft.model,
        change,
        Modifier.fillMaxWidth(),
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        label = { Text(stringResource(R.string.studio_model)) },
        placeholder = { Text("gpt-image-1") },
    )
    TextButton({
        busy = true
        failed = false
        scope.launch {
            try {
                choices = client.models(draft.base, draft.key)
                failed = choices.isEmpty()
                searching = !failed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }, enabled = valid && !busy) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp)) else Icon(Icons.Default.Refresh, null)
        Text(stringResource(R.string.studio_fetch))
    }
    if (failed) Text(stringResource(R.string.studio_manual), style = MaterialTheme.typography.bodySmall)
    if (searching) {
        var query by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { searching = false },
            title = { Text(stringResource(R.string.studio_choose)) },
            text = {
                Column {
                    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.studio_search)) })
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(choices.filter { it.contains(query, true) }) { id ->
                            Text(
                                id,
                                Modifier.fillMaxWidth().clickable {
                                    change(id)
                                    searching = false
                                }.padding(vertical = 14.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton({ searching = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun StudioApiParameters(state: StudioState, profile: ExternalModel, close: () -> Unit) {
    var size by remember { mutableStateOf(state.size) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.advanced_settings_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(profile.title, style = MaterialTheme.typography.titleMedium)
                Text(imageEndpoint(profile.base).host, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text(stringResource(R.string.resolution), style = MaterialTheme.typography.bodyMedium)
                listOf("", "1024x1024", "1536x1024", "1024x1536", "512x512").forEach { value ->
                    Row(Modifier.fillMaxWidth().clickable { size = value }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(size == value, null)
                        Spacer(Modifier.width(12.dp))
                        Text(value.ifEmpty { stringResource(R.string.studio_auto) })
                    }
                }
            }
        },
        dismissButton = { TextButton({ size = "" }) { Text(stringResource(R.string.reset)) } },
        confirmButton = {
            TextButton({
                state.size = size
                close()
            }) { Text(stringResource(R.string.confirm)) }
        },
    )
}
