package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.*
import io.github.xingguangcuican6666.localdream.oss.remote.ImageApi
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class StudioState : ViewModel() {
    var prompt by mutableStateOf("")
    var api by mutableStateOf(false)
    var selected by mutableStateOf("")
    var base by mutableStateOf("https://api.openai.com/v1")
    var key by mutableStateOf("")
    var model by mutableStateOf("gpt-image-1")
    var size by mutableStateOf("")
    var result by mutableStateOf<File?>(null)
    var error by mutableStateOf<Int?>(null)
    var running by mutableStateOf(false)
    private var job: Job? = null
    private var client: ImageApi? = null

    fun cancel() {
        job?.cancel()
        client?.cancel()
    }

    override fun onCleared() = cancel()

    fun generate(context: Context) {
        if (running) return
        val request = ImageApi()
        client = request
        running = true
        result = null
        error = null
        val description = prompt.trim()
        val name = model.trim()
        job = viewModelScope.launch {
            try {
                val bitmap = request.generate(base, key.trim(), name, description, size)
                val params = GenerationParameters(
                    steps = 0, cfg = 0f, seed = null, prompt = description, negativePrompt = "",
                    generationTime = null, width = bitmap.width, height = bitmap.height,
                    runOnCpu = false, scheduler = "API", mode = GenerationMode.TXT2IMG,
                )
                val id = "API-" + name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100)
                result = HistoryManager(context).saveGeneratedImage(id, bitmap, params, GenerationMode.TXT2IMG)?.imageFile
                if (result == null) error = -1
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImageApi.HttpFailure) {
                error = e.status
            } catch (_: Exception) {
                error = 0
            } finally {
                running = false
                client = null
            }
        }
    }
}

@Composable
internal fun Studio(
    state: StudioState,
    models: List<Model>,
    remote: Boolean,
    onLibrary: () -> Unit,
    onHistory: () -> Unit,
    onRun: (Model) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val recent by remember(context) {
        HistoryManager(context).observeRecent(HistoryFilter(), 10)
    }.collectAsState(initial = emptyList())
    val selected = models.find { it.id == state.selected } ?: models.firstOrNull()
    var menu by remember { mutableStateOf(false) }
    val wide = Modifier.fillMaxWidth()
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(wide, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(stringResource(if (remote) R.string.studio_host else R.string.studio_device), "OpenAI API")
                .forEachIndexed { index, label ->
                    FilterChip(
                        selected = state.api == (index == 1),
                        enabled = !state.running,
                        onClick = { state.api = index == 1 },
                        label = { Text(label) },
                        modifier = Modifier.weight(1f),
                    )
                }
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.studio_prompt), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    state.prompt,
                    { state.prompt = it },
                    wide,
                    minLines = 4,
                    maxLines = 8,
                    placeholder = { Text(stringResource(R.string.studio_hint)) },
                )
                if (state.api) {
                    ApiFields(state)
                } else if (selected != null) {
                    Box {
                        OutlinedButton({ menu = true }, wide) { Text("▾  " + selected.name) }
                        DropdownMenu(menu, { menu = false }) {
                            models.forEach { model ->
                                DropdownMenuItem(text = { Text(model.name) }, onClick = {
                                    state.selected = model.id
                                    menu = false
                                })
                            }
                        }
                    }
                }
                if (state.running) {
                    LinearProgressIndicator(wide)
                    OutlinedButton(state::cancel, wide) { Text(stringResource(R.string.cancel)) }
                } else if (state.api) {
                    Button(
                        { state.generate(context) },
                        wide,
                        enabled = state.prompt.isNotBlank() && state.model.isNotBlank() && state.base.isNotBlank(),
                    ) { Text(stringResource(R.string.studio_generate)) }
                    state.error?.let {
                        Text(
                            when (it) {
                                -1 -> stringResource(R.string.studio_save_error)
                                0 -> stringResource(R.string.studio_error)
                                else -> stringResource(R.string.studio_http, it)
                            },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else if (selected == null) {
                    Button(onLibrary, wide) { Text(stringResource(R.string.available_models)) }
                } else {
                    Button({ onRun(selected) }, wide) { Text(stringResource(R.string.studio_next)) }
                }
            }
        }
        if (state.api && recent.any { it.imageFile == state.result }) {
            AsyncImage(state.result, stringResource(R.string.history_tab), wide.heightIn(max = 400.dp).clickable(onClick = onHistory))
        }
        if (recent.isNotEmpty()) {
            TextButton(onHistory) { Text(stringResource(R.string.history_tab) + "  →") }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(recent, key = { it.id }) { item ->
                    AsyncImage(
                        item.imageFile,
                        item.params.prompt,
                        Modifier.size(104.dp).clip(RoundedCornerShape(16.dp)).clickable { state.prompt = item.params.prompt },
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            Text(stringResource(R.string.studio_reuse), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ApiFields(state: StudioState) {
    var sizes by remember { mutableStateOf(false) }
    val wide = Modifier.fillMaxWidth()
    OutlinedTextField(
        state.base,
        {
            state.base = it
            state.key = ""
        },
        wide,
        enabled = !state.running,
        label = { Text("Base URL") },
        singleLine = true,
    )
    OutlinedTextField(
        state.model,
        { state.model = it },
        wide,
        enabled = !state.running,
        label = { Text(stringResource(R.string.studio_model)) },
        singleLine = true,
    )
    OutlinedTextField(
        state.key,
        { state.key = it },
        wide,
        enabled = !state.running,
        label = { Text("API Key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
    )
    Text(stringResource(R.string.studio_notice), style = MaterialTheme.typography.bodySmall)
    if (state.base.trim().startsWith("http:", true)) {
        Text(stringResource(R.string.studio_plain), color = MaterialTheme.colorScheme.error)
    }
    Box {
        OutlinedButton({ sizes = true }, wide, enabled = !state.running) {
            Text(state.size.ifEmpty { stringResource(R.string.studio_auto) } + "  ▾")
        }
        DropdownMenu(sizes, { sizes = false }) {
            listOf("", "1024x1024", "1536x1024", "1024x1536", "512x512").forEach { value ->
                DropdownMenuItem(text = { Text(value.ifEmpty { stringResource(R.string.studio_auto) }) }, onClick = {
                    state.size = value
                    sizes = false
                })
            }
        }
    }
}
