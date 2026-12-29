package io.github.xingguangcuican6666.localdream.oss.ui.screens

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import kotlinx.coroutines.launch

@Composable
internal fun StudioDrawer(state: StudioState, drawer: DrawerState, enabled: Boolean, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<String?>(null) }
    fun close() {
        scope.launch { drawer.close() }
    }
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = enabled,
        drawerContent = {
            ModalDrawerSheet(drawerState = drawer) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Local Dream", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton({ close() }) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
                }
                FilledTonalButton(
                    onClick = {
                        state.switch()
                        close()
                    },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.studio_new))
                }
                HorizontalDivider()
                Text(stringResource(R.string.studio_chats), Modifier.padding(start = 24.dp, top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge)
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(state.chats, key = { it.id }) { chat ->
                        NavigationDrawerItem(
                            selected = state.chat == chat.id,
                            onClick = {
                                if (chat.id != state.chat) state.switch(chat.id)
                                close()
                            },
                            icon = {
                                AsyncImage(chat.turns.last().result.imageFile, null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                            },
                            label = {
                                Text(chat.turns.first().result.params.prompt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            badge = {
                                IconButton({ deleting = chat.id }) {
                                    Icon(Icons.Default.DeleteOutline, stringResource(R.string.studio_remove), Modifier.size(20.dp))
                                }
                            },
                        )
                    }
                }
            }
        },
        content = content,
    )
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
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
