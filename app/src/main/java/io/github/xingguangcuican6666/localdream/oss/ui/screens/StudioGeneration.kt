package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.GenerationMode
import io.github.xingguangcuican6666.localdream.oss.data.GenerationPrefs
import io.github.xingguangcuican6666.localdream.oss.data.Model
import io.github.xingguangcuican6666.localdream.oss.data.RemoteRepository
import io.github.xingguangcuican6666.localdream.oss.data.StudioTurn
import io.github.xingguangcuican6666.localdream.oss.service.BackendService
import io.github.xingguangcuican6666.localdream.oss.service.BackgroundGenerationService
import io.github.xingguangcuican6666.localdream.oss.service.BackgroundGenerationService.GenerationState
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class StudioResult(val bitmap: Bitmap, val params: GenerationParameters, val aspect: String? = null)

internal class StudioGeneration(private val context: Context) {
    suspend fun run(
        model: Model,
        remote: Boolean,
        imagesEnabled: Boolean,
        prompt: String,
        source: File?,
        reuse: StudioTurn?,
        onProgress: (GenerationState.Progress) -> Unit,
    ): StudioResult {
        val host = RemoteRepository.getInstance(context)
        val client = if (remote) checkNotNull(host.client()) { context.getString(R.string.remote_select_failed) } else null
        val (params, _) = loadStudioParameters(context, model, remote, reuse)
        val ratio = if (imagesEnabled) params.aspectRatio else "1:1"
        val target = computeAspectTargetSize(model.usesFixedCanvas, ratio) ?: (params.width to params.height)
        val mode = when {
            source == null -> GenerationMode.TXT2IMG
            model.ditKind == "klein" || model.ditKind == "qwen21" -> GenerationMode.EDIT
            else -> GenerationMode.IMG2IMG
        }
        check(!BackgroundGenerationService.isServiceRunning.value) { context.getString(R.string.generating) }
        var started = false
        var submitted = false
        var consumed = false
        val input = File(context.filesDir, "studio_image.txt")
        try {
            if (source != null) prepareImage(source, input, params, target)
            var ready = false
            if (client != null) {
                check(client.selectModel(model.id, params.width, params.height)) { context.getString(R.string.remote_select_failed) }
                started = true
                checkRemoteBackendHealth(client, model.id, params.width, params.height, { ready = true }, { ready = false })
            } else {
                context.startForegroundService(
                    Intent(context, BackendService::class.java).apply {
                        putExtra("modelId", model.id)
                        putExtra("backendType", model.backendType)
                        putExtra("width", params.width)
                        putExtra("height", params.height)
                        putExtra("use_opencl", params.useOpenCL)
                    },
                )
                started = true
                checkBackendHealth(
                    BackendService.backendState,
                    BackendService.servingModelId,
                    model.id,
                    onHealthy = { ready = true },
                    onUnhealthy = { ready = false },
                    expectedResolution = params.width to params.height,
                )
            }
            currentCoroutineContext().ensureActive()
            check(ready) { context.getString(R.string.backend_failed) }
            val begin = SystemClock.elapsedRealtime()
            BackgroundGenerationService.resetState()
            context.startForegroundService(
                Intent(context, BackgroundGenerationService::class.java).apply {
                    putExtra("prompt", prompt)
                    putExtra("negative_prompt", params.negativePrompt)
                    putExtra("steps", params.steps.roundToInt())
                    putExtra("cfg", params.cfg)
                    params.seed.toLongOrNull()?.let { putExtra("seed", it) }
                    putExtra("width", params.width)
                    putExtra("height", params.height)
                    putExtra("effective_width", target.first)
                    putExtra("effective_height", target.second)
                    putExtra("denoise_strength", params.denoiseStrength)
                    putExtra("use_opencl", params.useOpenCL)
                    putExtra("scheduler", params.scheduler)
                    putExtra("aspect_ratio", ratio)
                    putExtra("backend_host", client?.generationHost ?: BackgroundGenerationService.LOCAL_BACKEND_HOST)
                    putExtra("studio_image", source != null)
                },
            )
            submitted = true
            onProgress(GenerationState.Progress(0f))
            val result = awaitStudioResult(
                BackgroundGenerationService.generationState,
                BackgroundGenerationService.isServiceRunning,
                context.getString(R.string.generation_interrupted),
                onProgress,
            )
            BackgroundGenerationService.markBitmapConsumed()
            consumed = true
            return StudioResult(
                result.bitmap,
                GenerationParameters(
                    steps = params.steps.roundToInt(), cfg = params.cfg, seed = result.seed, prompt = prompt,
                    negativePrompt = params.negativePrompt, generationTime = "${SystemClock.elapsedRealtime() - begin}ms",
                    width = result.bitmap.width, height = result.bitmap.height, runOnCpu = model.runOnCpu,
                    denoiseStrength = params.denoiseStrength, useOpenCL = params.useOpenCL, scheduler = params.scheduler, mode = mode,
                ),
                aspect = ratio,
            )
        } finally {
            withContext(NonCancellable) {
                if (submitted) {
                    if (!consumed) runCatching { BackgroundGenerationService.stop(context) }
                    withTimeoutOrNull(5000L) { BackgroundGenerationService.isServiceRunning.first { !it } }
                    BackgroundGenerationService.resetState()
                }
                if (started) {
                    if (remote) {
                        host.stopHostBackendAsync(model.id)
                    } else {
                        runCatching {
                            context.startForegroundService(Intent(context, BackendService::class.java).setAction(BackendService.ACTION_RELEASE))
                        }
                    }
                }
                if (source != null) input.delete()
            }
        }
    }

    private suspend fun prepareImage(source: File, input: File, params: GenerationPrefs, target: Pair<Int, Int>) = withContext(Dispatchers.IO) {
        val bitmap = checkNotNull(BitmapFactory.decodeFile(source.path)) { context.getString(R.string.studio_bad_image) }
        val (w, h) = target
        val scale = minOf(bitmap.width.toFloat() / w, bitmap.height.toFloat() / h)
        val cw = (w * scale).roundToInt().coerceIn(1, bitmap.width)
        val ch = (h * scale).roundToInt().coerceIn(1, bitmap.height)
        val x = (bitmap.width - cw) / 2
        val y = (bitmap.height - ch) / 2
        val cropped = createBitmap(w, h)
        Canvas(cropped).drawBitmap(bitmap, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        bitmap.recycle()
        val padded = if (w == params.width && h == params.height) cropped else padBitmapToCanvas(cropped, params.width, params.height)
        input.writeText(bitmapToBase64Png(padded))
    }
}

internal suspend fun awaitStudioResult(
    states: StateFlow<GenerationState>,
    running: StateFlow<Boolean>,
    interrupted: String,
    onProgress: (GenerationState.Progress) -> Unit,
): GenerationState.Complete {
    // Only bound the service startup. Large models can generate for several minutes.
    val started = withTimeoutOrNull(30000L) {
        combine(states, running) { state, active -> active || state !is GenerationState.Idle }.first { it }
    }
    check(started == true) { interrupted }
    val terminal = combine(states, running) { state, active ->
        if (state is GenerationState.Progress) onProgress(state)
        when {
            state is GenerationState.Complete || state is GenerationState.Error -> state
            !active -> GenerationState.Error(interrupted)
            else -> null
        }
    }.first { it != null }
    if (terminal is GenerationState.Error) error(terminal.message)
    return terminal as GenerationState.Complete
}
