package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.*
import io.github.xingguangcuican6666.localdream.oss.remote.ImageApi
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class StudioState(app: Application) : AndroidViewModel(app) {
    val store = StudioChats(app)
    var chat by mutableStateOf(store.current)
    var chats by mutableStateOf(emptyList<StudioChat>())
    var showChats by mutableStateOf(false)
    var prompt by mutableStateOf("")
    var api by mutableStateOf(false)
    var selected by mutableStateOf("")
    var base by mutableStateOf("https://api.openai.com/v1")
    var key by mutableStateOf("")
    var model by mutableStateOf("gpt-image-1")
    var size by mutableStateOf("")
    var steps by mutableStateOf<Float?>(null)
    var cfg by mutableStateOf<Float?>(null)
    var strength by mutableStateOf<Float?>(null)
    var upload by mutableStateOf<File?>(null)
    var target by mutableStateOf<File?>(null)
    var ignoreLast by mutableStateOf(false)
    var error by mutableStateOf<Int?>(null)
    var running by mutableStateOf(false)
    var loading by mutableStateOf(true)
    val turns get() = chats.find { it.id == chat }?.turns.orEmpty()
    val reference get() = upload ?: target ?: if (ignoreLast) null else turns.lastOrNull()?.result?.imageFile
    private var job: Job? = null
    private var client: ImageApi? = null

    suspend fun refresh() {
        chats = store.read()
        loading = false
    }

    fun clearReference() {
        upload?.delete()
        upload = null
        target = null
        ignoreLast = true
    }

    fun switch(id: String = UUID.randomUUID().toString()) {
        clearReference()
        ignoreLast = false
        chat = id
        store.current = id
        prompt = ""
        error = null
        showChats = false
    }

    fun attach(uri: Uri) {
        loading = true
        viewModelScope.launch {
            try {
                val file = store.importImage(uri)
                clearReference()
                upload = file
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = -2
            } finally {
                loading = false
            }
        }
    }

    fun completed() {
        prompt = ""
        upload = null
        target = null
        ignoreLast = false
        error = null
    }

    fun cancel() {
        job?.cancel()
        client?.cancel()
    }

    override fun onCleared() = cancel()

    fun generate() {
        if (running) return
        val request = ImageApi()
        client = request
        running = true
        error = null
        val description = prompt.trim()
        val name = model.trim()
        val source = reference
        val mode = if (source == null) GenerationMode.TXT2IMG else GenerationMode.EDIT
        job = viewModelScope.launch {
            try {
                val bitmap = request.generate(base, key.trim(), name, description, size, source)
                val params = GenerationParameters(
                    steps = 0, cfg = 0f, seed = null, prompt = description, negativePrompt = "",
                    generationTime = null, width = bitmap.width, height = bitmap.height,
                    runOnCpu = false, scheduler = "API", mode = mode,
                )
                val id = "API-" + name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100)
                val item = HistoryManager(getApplication()).saveGeneratedImage(id, bitmap, params, mode)
                if (item == null) {
                    error = -1
                } else {
                    store.append(chat, item, source)
                    store.current = chat
                    completed()
                    refresh()
                }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Studio(
    state: StudioState,
    models: List<Model>,
    remote: Boolean,
    onLibrary: () -> Unit,
    onRun: (Model) -> Unit,
) {
    val selected = models.find { it.id == state.selected } ?: models.firstOrNull()
    val localLabel = stringResource(if (remote) R.string.studio_host else R.string.studio_device)
    val focus = LocalFocusManager.current
    var settings by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<HistoryItem?>(null) }
    val wide = Modifier.fillMaxWidth()
    val list = rememberLazyListState()
    val turns = state.turns
    val reference = state.reference
    val idle = !state.running && !state.loading
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) state.attach(uri)
    }
    LaunchedEffect(Unit) { state.refresh() }
    LaunchedEffect(state.chat, turns.size, state.running) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (turns.isEmpty() && !state.running) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.studio_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = list,
                reverseLayout = true,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (state.running) {
                    item {
                        Column(wide) {
                            MessageBubble(state.prompt, reference)
                            LinearProgressIndicator(wide.padding(top = 16.dp))
                        }
                    }
                }
                items(turns.asReversed(), key = { it.result.id }) { turn ->
                    val image = turn.result
                    Column(wide, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        MessageBubble(image.params.prompt, turn.source)
                        Text(image.modelId, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AsyncImage(
                            image.imageFile,
                            image.params.prompt,
                            Modifier.fillMaxWidth(0.84f).aspectRatio(image.params.width.coerceAtLeast(1).toFloat() / image.params.height.coerceAtLeast(1))
                                .clip(RoundedCornerShape(20.dp)).clickable(enabled = idle) {
                                    focus.clearFocus()
                                    preview = image
                                },
                        )
                    }
                }
            }
        }
        Surface(
            modifier = wide.padding(horizontal = 10.dp, vertical = 8.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 3.dp,
        ) {
            Column(Modifier.padding(8.dp)) {
                state.error?.let { code ->
                    Text(
                        when (code) {
                            -3 -> stringResource(R.string.studio_disabled)
                            -2 -> stringResource(R.string.studio_bad_image)
                            -1 -> stringResource(R.string.studio_save_error)
                            0 -> stringResource(R.string.studio_error)
                            else -> stringResource(R.string.studio_http, code)
                        },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (reference != null && !state.running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(reference, null, Modifier.padding(start = 10.dp).size(48.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                        Text(stringResource(R.string.studio_reference), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.labelMedium)
                        IconButton({ state.clearReference() }, enabled = idle) { Icon(Icons.Default.Close, stringResource(R.string.studio_clear)) }
                    }
                }
                TextField(
                    if (state.running) "" else state.prompt,
                    { state.prompt = it },
                    wide,
                    enabled = idle,
                    maxLines = 4,
                    placeholder = { Text(stringResource(if (reference == null) R.string.studio_hint else R.string.studio_edit_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                )
                Row(wide, verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ picker.launch("image/*") }, enabled = idle) {
                        Icon(Icons.Default.Add, stringResource(R.string.studio_upload))
                    }
                    IconButton({
                        focus.clearFocus()
                        settings = true
                    }, enabled = idle) {
                        Icon(Icons.Default.Tune, stringResource(R.string.studio_tune))
                    }
                    TextButton({
                        focus.clearFocus()
                        settings = true
                    }, Modifier.weight(1f), enabled = idle) {
                        Text(if (state.api) "API · " + state.model else selected?.name ?: localLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.running) {
                        FilledIconButton(state::cancel) { Icon(Icons.Default.Stop, stringResource(R.string.cancel)) }
                    } else {
                        FilledIconButton(
                            onClick = {
                                focus.clearFocus()
                                when {
                                    state.api && (state.model.isBlank() || state.base.isBlank()) -> settings = true
                                    state.api -> state.generate()
                                    selected == null -> settings = true
                                    else -> onRun(selected)
                                }
                            },
                            enabled = idle && state.prompt.isNotBlank(),
                        ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.studio_generate)) }
                    }
                }
            }
        }
    }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.studio_delete_confirm)) },
            confirmButton = {
                TextButton({
                    state.store.remove(id)
                    state.chats = state.chats.filterNot { it.id == id }
                    if (state.chat == id) state.switch()
                    deleting = null
                }) { Text(stringResource(R.string.studio_remove)) }
            },
            dismissButton = {
                TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (state.showChats) {
        ModalBottomSheet(onDismissRequest = { state.showChats = false }) {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                item {
                    FilledTonalButton({ state.switch() }, wide) { Text(stringResource(R.string.studio_new)) }
                }
                items(state.chats, key = { it.id }) { chat ->
                    ListItem(
                        headlineContent = { Text(chat.turns.first().result.params.prompt, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { AsyncImage(chat.turns.last().result.imageFile, null, Modifier.size(44.dp)) },
                        modifier = Modifier.clickable { if (chat.id == state.chat) state.showChats = false else state.switch(chat.id) },
                        trailingContent = {
                            IconButton({ deleting = chat.id }) { Icon(Icons.Default.Delete, stringResource(R.string.studio_remove)) }
                        },
                    )
                }
            }
        }
    }
    if (settings) {
        ModalBottomSheet(
            onDismissRequest = { settings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(wide.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(wide, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!state.api, { state.api = false }, { Text(localLabel) })
                    FilterChip(state.api, { state.api = true }, { Text("OpenAI API") })
                }
                if (state.api) {
                    ApiFields(state)
                } else {
                    selected?.let {
                        val defaults = it.defaults
                        val steps = state.steps ?: defaults.steps
                        val cfg = state.cfg ?: defaults.cfg
                        val strength = state.strength ?: defaults.denoiseStrength
                        Text(stringResource(R.string.studio_steps, steps.toInt()))
                        Slider(steps, { value -> state.steps = value.roundToInt().toFloat() }, valueRange = 1f..100f)
                        Text("CFG · " + "%.1f".format(cfg))
                        Slider(cfg, { value -> state.cfg = value }, valueRange = 0f..20f)
                        if (reference != null) {
                            Text(stringResource(R.string.studio_strength, (strength * 100).roundToInt()))
                            Slider(strength, { value -> state.strength = value }, valueRange = 0.01f..1f)
                        }
                    }
                    models.forEach { model ->
                        Row(
                            wide.clickable {
                                state.selected = model.id
                                state.steps = null
                                state.cfg = null
                                state.strength = null
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(model.id == selected?.id, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(model.name)
                        }
                    }
                    OutlinedButton({
                        settings = false
                        onLibrary()
                    }, wide) { Text(stringResource(R.string.available_models)) }
                }
                Button({ settings = false }, wide) { Text(stringResource(R.string.studio_done)) }
            }
        }
    }
    preview?.let { item ->
        AlertDialog(
            onDismissRequest = { preview = null },
            text = { AsyncImage(item.imageFile, item.params.prompt, wide.heightIn(max = 460.dp)) },
            confirmButton = {
                Button({
                    state.clearReference()
                    state.target = item.imageFile
                    preview = null
                }) { Text(stringResource(R.string.studio_edit)) }
            },
            dismissButton = {
                TextButton({
                    state.prompt = item.params.prompt
                    preview = null
                }) { Text(stringResource(R.string.studio_reuse)) }
            },
        )
    }
}

@Composable
private fun MessageBubble(prompt: String, source: File?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.widthIn(max = 300.dp).padding(14.dp)) {
                if (source != null) {
                    AsyncImage(source, null, Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.height(8.dp))
                }
                Text(prompt)
            }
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
