package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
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

@OptIn(ExperimentalMaterial3Api::class)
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
    val feed = remember(context) { HistoryManager(context).pager(HistoryFilter()) }.collectAsLazyPagingItems()
    val grid = rememberLazyStaggeredGridState()
    val selected = models.find { it.id == state.selected } ?: models.firstOrNull()
    val localLabel = stringResource(if (remote) R.string.studio_host else R.string.studio_device)
    val focus = LocalFocusManager.current
    var settings by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<HistoryItem?>(null) }
    val wide = Modifier.fillMaxWidth()
    val latest = feed.itemSnapshotList.items.firstOrNull()?.imageFile
    LaunchedEffect(latest, state.result) {
        if (latest != null && latest == state.result) {
            grid.scrollToItem(0)
            state.result = null
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalItemSpacing = 8.dp,
            ) {
                items(count = feed.itemCount, key = feed.itemKey { it.id }) { index ->
                    val item = feed[index] ?: return@items
                    val ratio = item.params.width.coerceAtLeast(1).toFloat() / item.params.height.coerceAtLeast(1)
                    AsyncImage(
                        model = item.imageFile,
                        contentDescription = item.params.prompt.ifBlank { item.modelId },
                        contentScale = ContentScale.Crop,
                        modifier = wide.aspectRatio(ratio.coerceIn(0.4f, 2.5f))
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                focus.clearFocus()
                                preview = item
                            },
                    )
                }
            }
            if (feed.itemCount == 0) {
                when (feed.loadState.refresh) {
                    is LoadState.Loading -> CircularProgressIndicator()

                    is LoadState.Error -> TextButton({ feed.retry() }) { Text(stringResource(R.string.studio_retry)) }

                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.studio_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                if (state.running) LinearProgressIndicator(wide)
                if (state.api) {
                    state.error?.let { code ->
                        Text(
                            when (code) {
                                -1 -> stringResource(R.string.studio_save_error)
                                0 -> stringResource(R.string.studio_error)
                                else -> stringResource(R.string.studio_http, code)
                            },
                            modifier = Modifier.padding(horizontal = 10.dp),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextField(
                    state.prompt,
                    { state.prompt = it },
                    wide,
                    maxLines = 4,
                    placeholder = { Text(stringResource(R.string.studio_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                )
                Row(wide, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            focus.clearFocus()
                            settings = true
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !state.running,
                    ) {
                        val label = if (state.api) "API · " + state.model else selected?.let { localLabel + " · " + it.name } ?: localLabel
                        Text(label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.ExpandMore, null)
                    }
                    when {
                        state.running -> OutlinedButton(state::cancel) { Text(stringResource(R.string.cancel)) }

                        state.api -> Button(
                            onClick = {
                                focus.clearFocus()
                                if (state.model.isBlank() || state.base.isBlank()) settings = true else state.generate(context)
                            },
                            enabled = state.prompt.isNotBlank(),
                        ) { Text(stringResource(R.string.studio_generate)) }

                        selected == null -> Button(onLibrary) { Text(stringResource(R.string.studio_choose)) }

                        else -> Button({
                            focus.clearFocus()
                            onRun(selected)
                        }) { Text(stringResource(R.string.studio_next)) }
                    }
                }
            }
        }
    }

    if (settings) {
        ModalBottomSheet(
            onDismissRequest = { settings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                wide.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(wide, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!state.api, { state.api = false }, { Text(localLabel) })
                    FilterChip(state.api, { state.api = true }, { Text("OpenAI API") })
                }
                if (state.api) {
                    ApiFields(state)
                } else {
                    models.forEach { model ->
                        Row(
                            wide.clickable {
                                state.selected = model.id
                                settings = false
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
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncImage(item.imageFile, item.params.prompt, wide.heightIn(max = 420.dp), contentScale = ContentScale.Fit)
                    Text(item.params.prompt)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.prompt = item.params.prompt
                        preview = null
                    },
                    enabled = item.params.prompt.isNotBlank(),
                ) { Text(stringResource(R.string.studio_reuse)) }
            },
            dismissButton = {
                TextButton({
                    preview = null
                    onHistory()
                }) { Text(stringResource(R.string.history_tab)) }
            },
        )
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
