package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.HistoryItem
import io.github.xingguangcuican6666.localdream.oss.ui.theme.Motion
import io.github.xingguangcuican6666.localdream.oss.utils.saveImageFromFile
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun StudioImageViewer(item: HistoryItem, onDismiss: () -> Unit, onReuse: () -> Unit, onEdit: (File, Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val versions = remember(item.id) { mutableStateListOf(item.imageFile) }
    val current = versions.last()
    var busy by remember { mutableStateOf(false) }
    var drawing by remember { mutableStateOf<Bitmap?>(null) }
    var ratio by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var cropMenu by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val work = remember(item.id) { File(context.cacheDir, "studio-edit-${UUID.randomUUID()}") }
    DisposableEffect(work) { onDispose { work.deleteRecursively() } }

    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(context.getString(R.string.save_failed_detail, e.localizedMessage ?: context.getString(R.string.unknown_error)))
            } finally {
                busy = false
            }
        }
    }

    suspend fun applyVersion(bitmap: Bitmap) {
        val file = withContext(Dispatchers.IO) {
            work.mkdirs()
            val file = File(work, "${UUID.randomUUID()}.png")
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            file
        }
        versions.add(file)
    }

    fun transform(mirror: Boolean) = runAction {
        val result = withContext(Dispatchers.Default) {
            val src = checkNotNull(BitmapFactory.decodeFile(current.path))
            val matrix = Matrix().apply { if (mirror) setScale(-1f, 1f) else setRotate(90f) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        }
        applyVersion(result)
    }

    fun download() = runAction {
        saveImageFromFile(context, current, { message(context.getString(R.string.image_saved)) }, { message(it) })
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) download() else message(context.getString(R.string.permission_storage_required))
    }

    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    var afterExit by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun exit(action: () -> Unit) {
        if (afterExit != null) return
        afterExit = action
        visible.targetState = false
    }
    LaunchedEffect(visible.isIdle, visible.currentState, visible.targetState) {
        if (visible.isIdle && !visible.currentState && !visible.targetState) afterExit?.invoke()
    }
    Dialog(
        onDismissRequest = { if (!busy) exit(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(Motion.Fade) + scaleIn(initialScale = 0.95f, animationSpec = Motion.Fade),
            exit = fadeOut(Motion.FadeOut) + scaleOut(targetScale = 0.96f, animationSpec = Motion.FadeOut),
        ) {
            val canvas = drawing
            val crop = ratio
            when {
                canvas != null -> DrawScreen(
                    originalBitmap = canvas,
                    onDrawingSaved = { result, _ ->
                        applyVersion(result)
                        drawing = null
                    },
                    onNavigateBack = { drawing = null },
                )

                crop != null -> CropImageScreen(
                    imageUri = Uri.fromFile(current),
                    width = crop.first,
                    height = crop.second,
                    onCropComplete = { _, bitmap, _ ->
                        runAction {
                            applyVersion(bitmap)
                            ratio = null
                        }
                    },
                    onCancel = { ratio = null },
                )

                else -> Surface(color = Color(0xFF101114), contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ exit(onDismiss) }, enabled = !busy) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                            AnimatedVisibility(versions.size > 1) {
                                IconButton({ versions.removeAt(versions.lastIndex) }, enabled = !busy && versions.size > 1) {
                                    Icon(Icons.Default.Undo, stringResource(R.string.undo))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton({
                                if (checkStoragePermission(context)) download() else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            }, enabled = !busy) { Icon(Icons.Default.Download, stringResource(R.string.save_image)) }
                            IconButton({ runAction { shareStudioImage(context, current) } }, enabled = !busy) {
                                Icon(Icons.Default.Share, stringResource(R.string.share))
                            }
                            Box {
                                IconButton({ menu = true }, enabled = !busy) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_options)) }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.studio_reuse)) }, onClick = {
                                        menu = false
                                        exit(onReuse)
                                    })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.studio_mirror)) }, onClick = {
                                        menu = false
                                        transform(true)
                                    })
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Crossfade(current, animationSpec = tween(Motion.DurationShort), label = "Image edit") { version ->
                                ZoomableStudioImage(version, item.params.prompt)
                            }
                            androidx.compose.animation.AnimatedVisibility(busy, enter = fadeIn(), exit = fadeOut()) {
                                CircularProgressIndicator()
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            ViewerAction(Icons.Default.AutoAwesome, R.string.studio_use_edit, !busy, primary = true) {
                                if (current == item.imageFile) {
                                    exit { onEdit(current, false) }
                                } else {
                                    runAction {
                                        val copy = withContext(Dispatchers.IO) {
                                            val dir = File(context.filesDir, "studio_uploads").apply { mkdirs() }
                                            current.copyTo(File(dir, "${UUID.randomUUID()}.png"))
                                        }
                                        exit { onEdit(copy, true) }
                                    }
                                }
                            }
                            ViewerAction(Icons.Default.Brush, R.string.studio_annotate, !busy) {
                                runAction {
                                    drawing = withContext(Dispatchers.IO) { checkNotNull(BitmapFactory.decodeFile(current.path)) }
                                }
                            }
                            Box {
                                ViewerAction(Icons.Default.Crop, R.string.studio_crop, !busy) { cropMenu = true }
                                DropdownMenu(cropMenu, { cropMenu = false }) {
                                    listOf(1 to 1, 3 to 4, 4 to 3, 9 to 16, 16 to 9).forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text("${option.first} : ${option.second}") },
                                            onClick = {
                                                cropMenu = false
                                                ratio = option
                                            },
                                        )
                                    }
                                }
                            }
                            ViewerAction(Icons.Default.RotateRight, R.string.studio_rotate, !busy) { transform(false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerAction(icon: ImageVector, label: Int, enabled: Boolean, primary: Boolean = false, action: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            onClick = action,
            enabled = enabled,
            shape = CircleShape,
            modifier = Modifier.size(50.dp),
            color = if (primary) MaterialTheme.colorScheme.primaryContainer else Color(0xFF2C2D32),
            contentColor = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, stringResource(label)) }
        }
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ZoomableStudioImage(file: File, description: String) {
    val scope = rememberCoroutineScope()
    var zoomJob by remember(file) { mutableStateOf<Job?>(null) }
    var scale by remember(file) { mutableFloatStateOf(1f) }
    var offset by remember(file) { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().graphicsLayer { clip = true }) {
        AsyncImage(
            file,
            description,
            Modifier.fillMaxSize().pointerInput(file) {
                detectTapGestures(onDoubleTap = { tap ->
                    zoomJob?.cancel()
                    val startScale = scale
                    val endScale = if (scale > 1f) 1f else 2f
                    val startOffset = offset
                    val endOffset = if (endScale == 1f) Offset.Zero else Offset(size.width / 2f, size.height / 2f) - tap
                    zoomJob = scope.launch {
                        animate(0f, 1f, animationSpec = tween(Motion.DurationMedium, easing = Motion.Emphasized)) { value, _ ->
                            scale = startScale + (endScale - startScale) * value
                            offset = startOffset + (endOffset - startOffset) * value
                        }
                    }
                })
            }.pointerInput(file) {
                detectTransformGestures { _, pan, zoom, _ ->
                    zoomJob?.cancel()
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    val x = size.width * (scale - 1f) / 2
                    val y = size.height * (scale - 1f) / 2
                    offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                }
            }.graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

private suspend fun shareStudioImage(context: Context, image: File) {
    val file = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "studio_share").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 86400000L
        folder.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        image.copyTo(File(folder, "${UUID.randomUUID()}.${image.extension}"))
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.studio.share", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = if (file.extension.equals("png", true)) "image/png" else "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.share)))
}
