package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import io.github.xingguangcuican6666.localdream.oss.ui.theme.Motion
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class StudioDraft {
    var prompt by mutableStateOf("")
    var upload by mutableStateOf<File?>(null)
    var target by mutableStateOf<File?>(null)
    var ignoreLast by mutableStateOf(false)
    var reuseModel: String? = null
    var reuseSize by mutableStateOf<String?>(null)
    var reuse by mutableStateOf<StudioTurn?>(null)
}

internal class StudioDrafts {
    private val chats = mutableMapOf<String, StudioDraft>()
    private var gallery = StudioDraft()

    fun get(id: String, browsing: Boolean): StudioDraft = if (browsing) gallery else chats.getOrPut(id) { StudioDraft() }

    fun startFromGallery(): String {
        val id = UUID.randomUUID().toString()
        chats[id] = gallery
        gallery = StudioDraft()
        return id
    }

    fun discard(id: String) {
        chats.remove(id)?.upload?.delete()
    }
}

internal data class StudioLocation(val chat: String, val gallery: Boolean = false)

internal class StudioTrail {
    private val previous = mutableStateListOf<StudioLocation>()
    val canGoBack get() = previous.isNotEmpty()

    fun visit(from: StudioLocation, to: StudioLocation) {
        if (from == to) return
        previous.remove(to)
        previous.add(from)
    }

    fun pop(): StudioLocation? = if (previous.isEmpty()) null else previous.removeAt(previous.lastIndex)

    fun forget(id: String) {
        previous.removeAll { it.chat == id }
    }
}

internal fun apiHistoryId(name: String) = "API-" + name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100)

internal class StudioState(app: Application) : AndroidViewModel(app) {
    val store = StudioChats(app)
    var chat by mutableStateOf(store.current)
    var chats by mutableStateOf(emptyList<StudioChat>())
    var gallery by mutableStateOf(false)
        private set
    private val drafts = StudioDrafts()
    private val draft get() = drafts.get(chat, gallery)
    var prompt: String
        get() = draft.prompt
        set(value) {
            draft.prompt = value
        }
    var sentPrompt by mutableStateOf("")
        private set

    private val trail = StudioTrail()
    val canGoBack get() = trail.canGoBack
    val currentChat get() = chats.find { it.id == chat }
    val reused get() = draft.reuse

    private fun navigate(to: StudioLocation, remember: Boolean = true) {
        if (remember) trail.visit(StudioLocation(chat, gallery), to)
        gallery = to.gallery
        chat = to.chat
        store.current = chat
        draft.reuseModel?.let { selected = it }
        error = null
        localError = null
    }

    fun back() {
        if (!running && !loading) trail.pop()?.let { navigate(it, remember = false) }
    }

    fun browse(show: Boolean) {
        if (running || loading) return
        if (!show && gallery && canGoBack) back() else navigate(StudioLocation(chat, show))
    }

    fun rename(id: String, title: String) {
        val name = title.trim()
        if (name.isEmpty()) return
        store.rename(id, name)
        chats = chats.map { if (it.id == id) it.copy(name = name) else it }
    }

    fun removeChat(id: String) {
        drafts.discard(id)
        trail.forget(id)
        store.remove(id)
        chats = chats.filterNot { it.id == id }
        if (chat == id) {
            val fallback = chats.firstOrNull()?.id ?: UUID.randomUUID().toString()
            navigate(trail.pop() ?: StudioLocation(fallback), remember = false)
        }
    }

    fun fork(turn: StudioTurn) {
        val current = currentChat ?: return
        val index = current.turns.indexOfFirst { it.result.id == turn.result.id }
        if (index < 0) return
        val name = getApplication<Application>().getString(R.string.studio_branch_title, current.title.take(48))
        val id = store.fork(chat, turn.result.id, name)
        chats = listOf(StudioChat(id, current.turns.take(index + 1), name)) + chats
        switch(id)
    }

    fun reuse(turn: StudioTurn, models: List<Model>, remote: Boolean): Boolean {
        val image = turn.result
        val params = image.params
        if (turn.source?.isFile != true && image.mode in listOf(GenerationMode.IMG2IMG, GenerationMode.EDIT)) {
            localError = getApplication<Application>().getString(R.string.studio_bad_image)
            return false
        }
        val api = params.scheduler == "API"
        val modelId = if (api) {
            profiles.singleOrNull {
                (turn.profileId == null || turn.profileId == it.id) && apiHistoryId(it.model) == image.modelId
            }?.id
        } else {
            models.find { it.id == image.modelId && (turn.remote == null || turn.remote == remote) }?.id
        }
        if (modelId == null) {
            localError = getApplication<Application>().getString(R.string.studio_missing_model)
            return false
        }
        select(modelId)
        clearReference()
        draft.target = turn.source
        draft.reuseModel = modelId
        draft.reuse = turn
        prompt = params.prompt
        if (api) size = turn.apiSize ?: "${params.width}x${params.height}"
        return true
    }

    fun validReuse(model: Model?, remote: Boolean): Boolean {
        val turn = reused ?: return true
        val valid = if (turn.result.params.scheduler == "API") {
            active?.let { apiHistoryId(it.model) == turn.result.modelId } == true
        } else {
            active == null && model?.id == turn.result.modelId && (turn.remote == null || turn.remote == remote)
        }
        if (!valid) localError = getApplication<Application>().getString(R.string.studio_missing_model)
        return valid
    }

    fun clearReuse() {
        draft.reuseModel = null
        draft.reuseSize = null
        draft.reuse = null
    }

    fun useImage(file: File, edited: Boolean) {
        clearReference()
        if (edited) draft.upload = file else draft.target = file
        error = null
        localError = null
    }

    private val modelStore = StudioModels(app)
    var profiles by mutableStateOf(emptyList<ExternalModel>())
        private set
    var selected by mutableStateOf(modelStore.selected)
        private set
    val active get() = profiles.find { it.id == selected }
    private val sizes = mutableStateMapOf<String, String>()
    var size: String
        get() = draft.reuseSize ?: sizes[selected].orEmpty()
        set(value) {
            if (reused != null) draft.reuseSize = value else sizes[selected] = value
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
        clearReuse()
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

    var error by mutableStateOf<Int?>(null)
    var running by mutableStateOf(false)
    var localError by mutableStateOf<String?>(null)
    var progress by mutableStateOf<Float?>(null)
    var intermediate by mutableStateOf<Bitmap?>(null)
    var loadingModel by mutableStateOf(false)
    var loading by mutableStateOf(true)
    val turns get() = currentChat?.turns.orEmpty()
    val reference get() = draft.upload ?: draft.target ?: if (gallery || draft.ignoreLast) null else turns.lastOrNull()?.result?.imageFile
    private var job: Job? = null
    private var client: ImageApi? = null

    suspend fun refresh() {
        chats = store.read()
        loading = false
    }

    fun clearReference() {
        draft.upload?.delete()
        draft.upload = null
        draft.target = null
        draft.ignoreLast = true
    }

    fun switch(id: String = UUID.randomUUID().toString()) {
        navigate(StudioLocation(id))
    }

    fun attach(uri: Uri) {
        loading = true
        viewModelScope.launch {
            try {
                val file = store.importImage(uri)
                useImage(file, edited = true)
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

    private fun completed() {
        clearReuse()
        draft.upload = null
        draft.target = null
        draft.ignoreLast = false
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
        generateTurn(model.id, remote) { description, source ->
            StudioGeneration(getApplication()).run(model, remote, imagesEnabled, description, source, reused) {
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
        val id = apiHistoryId(name)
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

    private fun generateTurn(modelId: String, remote: Boolean? = null, generate: suspend (String, File?) -> StudioResult) {
        if (gallery) switch(drafts.startFromGallery())
        running = true
        error = null
        localError = null
        val description = prompt.trim()
        sentPrompt = description
        prompt = ""
        val source = reference
        val session = chat
        val profileId = active?.id
        val requestedSize = if (profileId == null) null else size
        job = viewModelScope.launch {
            var delivered = false
            try {
                val result = generate(description, source)
                val (bitmap, params) = result
                val item = HistoryManager(getApplication()).saveGeneratedImage(modelId, bitmap, params, params.mode)
                if (item == null) {
                    error = -1
                } else {
                    store.append(session, StudioTurn(item, source, profileId, requestedSize, remote, result.aspect))
                    store.current = session
                    delivered = true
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
                if (!delivered && prompt.isEmpty()) prompt = description
                sentPrompt = ""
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
    val pages = rememberSaveableStateHolder()
    val galleryGrid = rememberLazyStaggeredGridState()
    var galleryQuery by rememberSaveable { mutableStateOf("") }
    val inputFocus = remember { FocusRequester() }
    val turns = state.turns
    val reference = state.reference
    val controls = IconButtonDefaults.iconButtonColors(disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
    val idle = !state.running && !state.loading && state.profilesLoaded
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) state.attach(uri)
    }
    LaunchedEffect(Unit) { state.refresh() }
    Column(Modifier.fillMaxSize().imePadding()) {
        StudioPage(if (state.gallery) "gallery" else state.chat, Modifier.weight(1f), forward = { it == "gallery" }) { page ->
            if (page == "gallery") {
                StudioGallery(galleryGrid, galleryQuery, { galleryQuery = it }) {
                    focus.clearFocus()
                    preview = it
                }
            } else {
                pages.SaveableStateProvider(page) {
                    val list = rememberLazyListState()
                    val messages = state.chats.find { it.id == page }?.turns.orEmpty()
                    val pending = state.running && state.chat == page
                    LaunchedEffect(pending) {
                        if (pending) list.animateScrollToItem(0)
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = messages.isEmpty() && !pending,
                            enter = fadeIn(Motion.Fade),
                            exit = fadeOut(Motion.FadeOut),
                        ) {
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
                            if (pending) {
                                item(key = "generating") {
                                    Column(wide.animateItem(fadeInSpec = Motion.Fade, placementSpec = Motion.Slide, fadeOutSpec = Motion.FadeOut)) {
                                        MessageBubble(state.sentPrompt, reference)
                                        Spacer(Modifier.height(16.dp))
                                        StudioGenerating(state.loadingModel, state.progress, state.intermediate)
                                    }
                                }
                            }
                            items(messages.asReversed(), key = { it.result.id }) { turn ->
                                val image = turn.result
                                Column(wide.animateItem(fadeInSpec = Motion.Fade, placementSpec = Motion.Slide, fadeOutSpec = Motion.FadeOut), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    var menu by remember { mutableStateOf(false) }
                                    val reuseConfig: () -> Unit = {
                                        if (state.reuse(turn, models, remote)) inputFocus.requestFocus()
                                    }
                                    MessageBubble(
                                        image.params.prompt,
                                        turn.source,
                                        expanded = menu,
                                        onMenu = { menu = it },
                                        idle = idle,
                                        onPrompt = {
                                            state.prompt = image.params.prompt
                                            inputFocus.requestFocus()
                                        },
                                        onReuse = reuseConfig,
                                        onFork = {
                                            focus.clearFocus()
                                            state.fork(turn)
                                        },
                                    )
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(image.modelId, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TextButton(reuseConfig, enabled = idle) {
                                            Icon(Icons.Default.Tune, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.studio_reuse_config))
                                        }
                                        IconButton({ menu = true }) { Icon(Icons.Default.MoreHoriz, stringResource(R.string.more_options)) }
                                    }
                                    AsyncImage(
                                        image.imageFile,
                                        image.params.prompt,
                                        Modifier.fillMaxWidth(0.84f).aspectRatio(image.params.width.coerceAtLeast(1).toFloat() / image.params.height.coerceAtLeast(1))
                                            .clip(RoundedCornerShape(20.dp)).combinedClickable(
                                                enabled = idle,
                                                onClick = {
                                                    focus.clearFocus()
                                                    preview = image
                                                },
                                                onLongClick = { menu = true },
                                            ),
                                    )
                                }
                            }
                        }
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
                Column(wide.animateContentSize(Motion.Expand)) {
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
                }
                AnimatedVisibility(
                    visible = reference != null && !state.running,
                    enter = expandVertically(Motion.Expand, expandFrom = Alignment.Bottom) + fadeIn(Motion.Fade),
                    exit = shrinkVertically(Motion.Shrink, shrinkTowards = Alignment.Bottom) + fadeOut(Motion.FadeOut),
                ) {
                    val previous = remember { mutableStateOf(reference) }
                    if (reference != null) SideEffect { previous.value = reference }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StudioSwap(reference ?: previous.value) { file ->
                            AsyncImage(file, null, Modifier.padding(start = 10.dp).size(48.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                        }
                        Text(stringResource(if (state.gallery) R.string.studio_new_reference else R.string.studio_reference), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.labelMedium)
                        IconButton({ state.clearReference() }, enabled = idle) { Icon(Icons.Default.Close, stringResource(R.string.studio_clear)) }
                    }
                }
                if (state.reused != null && idle) {
                    Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.studio_reused), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        TextButton({ settings = true }) { Text(stringResource(R.string.studio_tune)) }
                    }
                }
                TextField(
                    state.prompt,
                    { state.prompt = it },
                    wide.focusRequester(inputFocus).animateContentSize(Motion.Expand),
                    maxLines = 4,
                    placeholder = { Text(stringResource(if (reference == null || state.running) R.string.studio_hint else R.string.studio_edit_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                )
                Row(wide, verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ picker.launch("image/*") }, enabled = idle, colors = controls) {
                        Icon(Icons.Default.Add, stringResource(R.string.studio_upload))
                    }
                    IconButton({
                        focus.clearFocus()
                        if (profile == null && selected == null) choosing = true else settings = true
                    }, enabled = idle, colors = controls) {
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
                            StudioSwap(
                                profile?.title ?: selected?.name ?: stringResource(R.string.studio_choose),
                                Modifier.weight(1f, fill = false),
                            ) { name ->
                                Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    FilledIconButton(
                        onClick = {
                            focus.clearFocus()
                            when {
                                state.running -> state.cancel()
                                !state.validReuse(selected, remote) -> Unit
                                profile?.needsKey == true -> choosing = true
                                profile != null -> state.generate()
                                selected == null -> choosing = true
                                else -> onRun(selected)
                            }
                        },
                        enabled = state.running || (idle && state.prompt.isNotBlank()),
                    ) {
                        StudioSwap(state.running) { running ->
                            if (running) {
                                Icon(Icons.Default.Stop, stringResource(R.string.cancel))
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.studio_generate))
                            }
                        }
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
            StudioParameters(selected, remote, turns.lastOrNull { it.result.modelId == selected.id }?.result?.params?.seed, state.reused) {
                state.clearReuse()
                settings = false
            }
        }
    }
    preview?.let { item ->
        StudioImageViewer(
            item = item,
            onDismiss = { preview = null },
            onReuse = {
                state.prompt = item.params.prompt
                preview = null
                inputFocus.requestFocus()
            },
            onEdit = { file, edited ->
                state.useImage(file, edited)
                preview = null
                inputFocus.requestFocus()
            },
        )
    }
}
