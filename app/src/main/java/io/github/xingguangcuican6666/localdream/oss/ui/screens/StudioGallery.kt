package io.github.xingguangcuican6666.localdream.oss.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.HistoryFilter
import io.github.xingguangcuican6666.localdream.oss.data.HistoryItem
import io.github.xingguangcuican6666.localdream.oss.data.HistoryManager

@Composable
internal fun StudioGallery(grid: LazyStaggeredGridState, open: (HistoryItem) -> Unit) {
    val context = LocalContext.current.applicationContext
    val feed = remember(context) { HistoryManager(context).pager(HistoryFilter()) }.collectAsLazyPagingItems()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
                    model = item.imageFile,
                    contentDescription = item.params.prompt.ifBlank { item.modelId },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.35f, 3f))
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
                else -> Text(stringResource(R.string.studio_no_images), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
