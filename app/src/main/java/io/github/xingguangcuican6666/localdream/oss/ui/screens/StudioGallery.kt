package io.github.xingguangcuican6666.localdream.oss.ui.screens

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.HistoryFilter
import io.github.xingguangcuican6666.localdream.oss.data.HistoryItem
import io.github.xingguangcuican6666.localdream.oss.data.HistoryManager
import io.github.xingguangcuican6666.localdream.oss.ui.theme.Motion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flatMapLatest

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun StudioGallery(
    grid: LazyStaggeredGridState,
    query: String,
    onQueryChange: (String) -> Unit,
    open: (HistoryItem) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val focus = LocalFocusManager.current
    val search by rememberUpdatedState(query.trim())
    var applied by remember { mutableStateOf(search) }
    // Keep a single paging collector so the old thumbnails stay visible while Room refreshes.
    val feed = remember(context) {
        val history = HistoryManager(context)
        snapshotFlow { search }.flatMapLatest { term ->
            if (term != applied && term.isNotEmpty()) delay(150)
            applied = term
            history.pager(HistoryFilter(promptSubstring = term.ifEmpty { null }))
        }
    }.collectAsLazyPagingItems()
    var lastTerm by remember { mutableStateOf(applied) }
    LaunchedEffect(applied) {
        if (lastTerm != applied) {
            lastTerm = applied
            grid.scrollToItem(0)
        }
    }
    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query, onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(22.dp), singleLine = true,
            placeholder = { Text(stringResource(R.string.studio_search_images)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                androidx.compose.animation.AnimatedVisibility(visible = query.isNotEmpty(), enter = fadeIn(Motion.Fade), exit = fadeOut(Motion.FadeOut)) {
                    IconButton({ onQueryChange("") }) { Icon(Icons.Default.Close, stringResource(R.string.studio_clear_search)) }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed((maxWidth / 184.dp).toInt().coerceAtLeast(2)),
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
                        model = remember(item.imageFile) {
                            ImageRequest.Builder(context).data(item.imageFile).crossfade(Motion.DurationShort).build()
                        },
                        contentDescription = item.params.prompt.ifBlank { item.modelId },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.animateItem(fadeInSpec = Motion.Fade, placementSpec = Motion.Slide, fadeOutSpec = Motion.FadeOut).fillMaxWidth().aspectRatio(ratio.coerceIn(0.35f, 3f))
                            .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { open(item) },
                    )
                }
                if (feed.loadState.append is LoadState.Error) {
                    item(span = StaggeredGridItemSpan.FullLine) {
                        TextButton({ feed.retry() }) { Text(stringResource(R.string.studio_retry)) }
                    }
                }
            }
            if (feed.itemCount == 0) {
                when (feed.loadState.refresh) {
                    is LoadState.Loading -> CircularProgressIndicator()

                    is LoadState.Error -> TextButton({ feed.retry() }) { Text(stringResource(R.string.studio_retry)) }

                    else -> StudioSwap(applied.isBlank()) { empty ->
                        Text(stringResource(if (empty) R.string.studio_no_images else R.string.studio_no_matches), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
