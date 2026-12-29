package io.github.xingguangcuican6666.localdream.oss.ui.screens

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import java.io.File

@Suppress("DEPRECATION")
@Composable
internal fun MessageBubble(
    prompt: String,
    source: File?,
    expanded: Boolean = false,
    onMenu: ((Boolean) -> Unit)? = null,
    idle: Boolean = false,
    onPrompt: () -> Unit = {},
    onReuse: () -> Unit = {},
    onFork: () -> Unit = {},
) {
    var selecting by remember { mutableStateOf(false) }
    var ownMenu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    fun menu(show: Boolean) {
        if (onMenu != null) onMenu(show) else ownMenu = show
    }
    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box {
            Surface(shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Column(
                    Modifier.widthIn(max = 300.dp).combinedClickable(
                        onClickLabel = stringResource(R.string.studio_select_text),
                        onClick = { selecting = true },
                        onLongClickLabel = stringResource(R.string.more_options),
                        onLongClick = { menu(true) },
                    ).padding(14.dp),
                ) {
                    if (source != null) {
                        AsyncImage(source, null, Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(prompt)
                }
            }
            DropdownMenu(expanded || ownMenu, { menu(false) }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.studio_select_text)) },
                    leadingIcon = { Icon(Icons.Default.TextFields, null) },
                    onClick = {
                        menu(false)
                        selecting = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.studio_copy_text)) },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                    onClick = {
                        menu(false)
                        copy(prompt)
                    },
                )
                if (idle) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.studio_reuse)) },
                        leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = {
                            menu(false)
                            onPrompt()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.studio_reuse_config)) },
                        leadingIcon = { Icon(Icons.Default.Tune, null) },
                        onClick = {
                            menu(false)
                            onReuse()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.studio_fork)) },
                        leadingIcon = { Icon(Icons.Default.CallSplit, null) },
                        onClick = {
                            menu(false)
                            onFork()
                        },
                    )
                }
            }
        }
    }
    if (selecting) {
        val focus = remember { FocusRequester() }
        var value by remember(prompt) { mutableStateOf(TextFieldValue(prompt, TextRange(0, prompt.length))) }
        AlertDialog(
            onDismissRequest = { selecting = false },
            title = { Text(stringResource(R.string.studio_select_text)) },
            text = {
                OutlinedTextField(
                    value,
                    { value = it },
                    readOnly = true,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            },
            confirmButton = {
                TextButton({
                    copy(prompt.substring(value.selection.min, value.selection.max))
                    selecting = false
                }, enabled = !value.selection.collapsed) { Text(stringResource(android.R.string.copy)) }
            },
            dismissButton = { TextButton({ selecting = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}
