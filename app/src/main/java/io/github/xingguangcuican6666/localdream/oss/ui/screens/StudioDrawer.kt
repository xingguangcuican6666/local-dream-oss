package io.github.xingguangcuican6666.localdream.oss.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.ui.theme.Motion
import kotlinx.coroutines.launch

@Composable
internal fun StudioDrawer(state: StudioState, drawer: DrawerState, enabled: Boolean, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    fun close() {
        scope.launch { drawer.close() }
    }
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = enabled,
        drawerContent = {
            val drawerWidth = (LocalConfiguration.current.screenWidthDp.dp * 0.82f).coerceAtMost(340.dp)
            ModalDrawerSheet(drawerState = drawer, modifier = Modifier.width(drawerWidth)) {
                val moreLabel = stringResource(R.string.more_options)
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton({ close() }) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
                }
                FilledTonalButton(
                    onClick = {
                        state.switch()
                        close()
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.studio_new), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton({
                    state.browse(true)
                    close()
                }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.studio_gallery))
                }
                HorizontalDivider(Modifier.padding(10.dp))
                Text(stringResource(R.string.studio_chats), Modifier.padding(start = 14.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge)
                LazyColumn(contentPadding = PaddingValues(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(state.chats, key = { it.id }) { chat ->
                        var menu by remember { mutableStateOf(false) }
                        val active = !state.gallery && state.chat == chat.id
                        val highlight by animateColorAsState(
                            if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0f),
                            label = "Selected conversation",
                        )
                        Surface(
                            modifier = Modifier.animateItem(fadeInSpec = Motion.Fade, placementSpec = Motion.Slide, fadeOutSpec = Motion.FadeOut),
                            shape = RoundedCornerShape(14.dp),
                            color = highlight,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().combinedClickable(
                                    onClick = {
                                        state.switch(chat.id)
                                        close()
                                    },
                                    onLongClickLabel = moreLabel,
                                    onLongClick = { menu = true },
                                ).padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(chat.turns.last().result.imageFile, null, Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(8.dp))
                                Text(chat.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Box {
                                    IconButton({ menu = true }) { Icon(Icons.Default.MoreHoriz, moreLabel) }
                                    DropdownMenu(menu, { menu = false }) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.rename)) },
                                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                                            onClick = {
                                                menu = false
                                                renaming = chat.id
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.studio_remove), color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                                            onClick = {
                                                menu = false
                                                deleting = chat.id
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        content = content,
    )
    renaming?.let { id ->
        var title by remember(id) { mutableStateOf(state.chats.find { it.id == id }?.title.orEmpty().take(100)) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.studio_rename)) },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.studio_title_label)) },
                )
            },
            confirmButton = {
                TextButton({
                    state.rename(id, title)
                    renaming = null
                }, enabled = title.isNotBlank()) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton({ renaming = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.studio_delete_confirm)) },
            confirmButton = {
                TextButton({
                    state.removeChat(id)
                    deleting = null
                }) { Text(stringResource(R.string.studio_remove)) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
