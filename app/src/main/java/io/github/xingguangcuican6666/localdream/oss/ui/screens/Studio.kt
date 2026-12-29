package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.app.Application
import android.graphics.Bitmap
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class StudioState(app: Application) : AndroidViewModel(app) {
    val store = StudioChats(app)
    var chat by mutableStateOf(store.current)
    var chats by mutableStateOf(emptyList<StudioChat>())
    var prompt by mutableStateOf("")
    private val modelStore = StudioModels(app)
    var profiles by mutableStateOf(emptyList<ExternalModel>())
        private set
    var selected by mutableStateOf(modelStore.selected)
        private set
    val active get() = profiles.find { it.id == selected }
    private val sizes = mutableStateMapOf<String, String>()
    var size: String
        get() = sizes[selected].orEmpty()
        set(value) {
            sizes[selected] = value
        }
    var profilesLoaded by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            profiles = modelStore.read()
            profilesLoaded = true
        }
    }

    fun select(id: String) {
        selected = id
        modelStore.selected = id
        error = null
        localError = null
    }

    suspend fun saveProfile(value: ExternalModel) {
        val next = profiles.filterNot { it.id == value.id } + value
        modelStore.write(next)
        profiles = next
        select(value.id)
    }

    suspend fun deleteProfile(id: String) {
        val next = profiles.filterNot { it.id == id }
        modelStore.write(next)
        profiles = next
        sizes.remove(id)
        if (selected == id) select("")
    }

    var upload by mutableStateOf<File?>(null)
    var target by mutableStateOf<File?>(null)
    var ignoreLast by mutableStateOf(false)
    var error by mutableStateOf<Int?>(null)
    var running by mutableStateOf(false)
    var localError by mutableStateOf<String?>(null)
    var progress by mutableStateOf<Float?>(null)
    var intermediate by mutableStateOf<Bitmap?>(null)
    var loadingModel by mutableStateOf(false)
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
        localError = null
    }

    fun attach(uri: Uri) {
        loading = true
        viewModelScope.launch {
            try {
                val file = store.importImage(uri)
                clearReference()
                upload = file
                error = null
                localError = null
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
        localError = null
    }

    fun cancel() {
        job?.cancel()
        client?.cancel()
    }

    override fun onCleared() = cancel()

    fun generateOnDevice(model: Model, remote: Boolean, imagesEnabled: Boolean) {
        if (running) return
        loadingModel = true
        generateTurn(model.id) { description, source ->
            StudioGeneration(getApplication()).run(model, remote, imagesEnabled, description, source) {
                loadingModel = false
                progress = it.progress.coerceIn(0f, 1f)
                if (it.intermediateImage != null) intermediate = it.intermediateImage
            }
        }
    }

    fun generate() {
        if (running) return
        val profile = active ?: return
        val request = ImageApi()
        client = request
        val name = profile.model
        val id = "API-" + name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100)
        generateTurn(id) { description, source ->
            val mode = if (source == null) GenerationMode.TXT2IMG else GenerationMode.EDIT
            val bitmap = request.generate(profile.base, profile.key, name, description, size, source)
            val params = GenerationParameters(
                steps = 0, cfg = 0f, seed = null, prompt = description, negativePrompt = "",
                generationTime = null, width = bitmap.width, height = bitmap.height,
                runOnCpu = false, scheduler = "API", mode = mode,
            )
            StudioResult(bitmap, params)
        }
    }

    private fun generateTurn(modelId: String, generate: suspend (String, File?) -> StudioResult) {
        running = true
        error = null
        localError = null
        val description = prompt.trim()
        val source = reference
        val session = chat
        job = viewModelScope.launch {
            try {
                val (bitmap, params) = generate(description, source)
                val item = HistoryManager(getApplication()).saveGeneratedImage(modelId, bitmap, params, params.mode)
                if (item == null) {
                    error = -1
                } else {
                    store.append(session, item, source)
                    store.current = session
                    completed()
                    refresh()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImageApi.HttpFailure) {
                error = e.status
            } catch (e: Exception) {
                if (client == null) {
                    localError = e.message ?: getApplication<Application>().getString(R.string.unknown_error)
                } else {
                    error = 0
                }
            } finally {
                intermediate = null
                loadingModel = false
                progress = null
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
    var choosing by remember { mutableStateOf(false) }
    val profile = state.active
    var preview by remember { mutableStateOf<HistoryItem?>(null) }
    val wide = Modifier.fillMaxWidth()
    val list = rememberLazyListState()
    val turns = state.turns
    val reference = state.reference
    val idle = !state.running && !state.loading && state.profilesLoaded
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
                            Spacer(Modifier.height(16.dp))
                            val fraction = state.progress
                            Text(
                                when {
                                    state.loadingModel -> stringResource(R.string.loading_model)
                                    fraction == null -> stringResource(R.string.generating)
                                    else -> stringResource(R.string.generating) + " · ${(fraction * 100).toInt()}%"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Spacer(Modifier.height(8.dp))
                            if (fraction == null) {
                                LinearProgressIndicator(wide)
                            } else {
                                LinearProgressIndicator(progress = { fraction }, modifier = wide)
                            }
                            state.intermediate?.let { bitmap ->
                                AsyncImage(bitmap, null, Modifier.fillMaxWidth(0.84f).padding(top = 12.dp).heightIn(max = 260.dp).clip(RoundedCornerShape(20.dp)))
                            }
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
                state.localError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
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
                        if (profile == null && selected == null) choosing = true else settings = true
                    }, enabled = idle) {
                        Icon(Icons.Default.Tune, stringResource(R.string.studio_tune))
                    }
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        onClick = {
                            focus.clearFocus()
                            choosing = true
                        },
                        enabled = idle,
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                profile?.title ?: selected?.name ?: stringResource(R.string.studio_choose),
                                Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    if (state.running) {
                        FilledIconButton(state::cancel) { Icon(Icons.Default.Stop, stringResource(R.string.cancel)) }
                    } else {
                        FilledIconButton(
                            onClick = {
                                focus.clearFocus()
                                when {
                                    profile?.needsKey == true -> choosing = true
                                    profile != null -> state.generate()
                                    selected == null -> choosing = true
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
    if (choosing) {
        StudioModelPicker(state, models, selected, localLabel, onLibrary) { choosing = false }
    }
    if (settings) {
        if (profile != null) {
            StudioApiParameters(state, profile) { settings = false }
        } else if (selected != null) {
            StudioParameters(selected, remote, turns.lastOrNull { it.result.modelId == selected.id }?.result?.params?.seed) { settings = false }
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
