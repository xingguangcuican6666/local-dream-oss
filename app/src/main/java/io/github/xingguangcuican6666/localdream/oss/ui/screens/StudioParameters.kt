package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.*
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Model.studioDefaults(): GenerationPrefs {
    val model = this
    val size = defaultGenerationSize(model.usesFixedCanvas, model.runOnCpu, model.isDit)
    return model.defaults.let {
        GenerationPrefs(
            steps = it.steps,
            cfg = it.cfg,
            seed = it.seed,
            scheduler = it.scheduler,
            negativePrompt = it.negativePrompt,
            denoiseStrength = it.denoiseStrength,
            width = size,
            height = size,
        )
    }
}

internal fun GenerationPrefs.reusing(turn: StudioTurn): GenerationPrefs {
    val p = turn.result.params
    return copy(
        negativePrompt = p.negativePrompt,
        steps = p.steps.toFloat(), cfg = p.cfg, seed = p.seed?.toString().orEmpty(),
        width = p.width, height = p.height, scheduler = p.scheduler, useOpenCL = p.useOpenCL,
        denoiseStrength = p.denoiseStrength,
        aspectRatio = turn.aspect ?: inferAspectRatioString(p.width, p.height),
    )
}

internal suspend fun loadStudioParameters(context: Context, model: Model, remote: Boolean, reuse: StudioTurn? = null): Pair<GenerationPrefs, List<Resolution>> {
    val defaults = model.studioDefaults()
    val prefs = GenerationPreferences(context)
    val host = RemoteRepository.getInstance(context)
    var resolutions = emptyList<Resolution>()
    if (!model.runOnCpu && !model.usesFixedCanvas && !model.isDit) {
        val patches = if (remote) {
            host.resolutionsFor(model.id)
        } else {
            withContext(Dispatchers.IO) {
                PatchScanner.scanAvailableResolutions(context, model.id)
            }
        }
        resolutions = (listOf(Resolution(512, 512)) + patches).distinct()
    }
    val saved = prefs.getPreferences(model.id).first()
    val initial = if (saved.hasSaved) saved else defaults.copy(prompt = model.defaults.prompt)
    val value = if (reuse?.result?.modelId == model.id) initial.reusing(reuse) else initial
    val resetSize = model.usesFixedCanvas || value.width < 1 || value.height < 1 ||
        (resolutions.isNotEmpty() && Resolution(value.width, value.height) !in resolutions)
    val resolved = when {
        resetSize -> value.copy(width = defaults.width, height = defaults.height)
        model.isDit -> value.copy(width = snapDitSize(value.width.toFloat()), height = snapDitSize(value.height.toFloat()))
        else -> value
    }
    return resolved to resolutions
}

@Composable
internal fun StudioParameters(model: Model, remote: Boolean, lastSeed: Long?, reuse: StudioTurn?, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { GenerationPreferences(context) }
    val host = remember { RemoteRepository.getInstance(context) }
    val images = if (remote) host.useImg2img else context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getBoolean("use_img2img", true)
    val defaults = model.studioDefaults()
    var draft by remember(model.id) { mutableStateOf<GenerationPrefs?>(null) }
    var resolutions by remember { mutableStateOf(emptyList<Resolution>()) }
    var custom by remember { mutableStateOf(false) }
    var gpu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(model.id) {
        val (params, options) = loadStudioParameters(context, model, remote, reuse)
        resolutions = options
        draft = params
    }
    val v = draft ?: return
    fun resize(w: Int, h: Int) {
        draft = v.copy(width = w, height = h, aspectRatio = inferAspectRatioString(w, h))
    }
    AdvancedSettingsDialog(
        isSdxl = model.usesFixedCanvas, isDit = model.isDit, runOnCpu = model.runOnCpu, useImg2img = images,
        isRunning = false, aspectRatio = v.aspectRatio, availableResolutions = resolutions,
        currentWidth = v.width, currentHeight = v.height, scheduler = v.scheduler, steps = v.steps, cfg = v.cfg,
        useOpenCL = v.useOpenCL, batchCounts = 1, denoiseStrength = v.denoiseStrength, seed = v.seed, returnedSeed = lastSeed,
        onAspectRatioSelected = { draft = v.copy(aspectRatio = it) },
        onCustomAspectRatioClick = { custom = true },
        onResolutionSelected = { resize(it.width, it.height) },
        onDitWidthChange = { resize(snapDitSize(it), v.height) },
        onDitHeightChange = { resize(v.width, snapDitSize(it)) },
        onSchedulerChange = { draft = v.copy(scheduler = it) },
        onStepsChange = { draft = v.copy(steps = it) },
        onCfgChange = { draft = v.copy(cfg = it) },
        onSizeChange = {
            val side = (it / 64).roundToInt() * 64
            resize(side, side)
        },
        onCpuSelected = { draft = v.copy(useOpenCL = false) },
        onGpuSelected = { gpu = true },
        onDenoiseStrengthChange = { draft = v.copy(denoiseStrength = it) },
        onSeedChange = { if (it.isEmpty() || it.toLongOrNull() != null) draft = v.copy(seed = it) },
        onUseLastSeed = { draft = v.copy(seed = lastSeed?.toString().orEmpty()) },
        negativePrompt = v.negativePrompt, onNegativeChange = { draft = v.copy(negativePrompt = it) },
        onReset = { draft = defaults.copy(prompt = v.prompt, batchCounts = v.batchCounts) },
        onDismiss = {
            if (!saving) {
                saving = true
                scope.launch {
                    prefs.saveAllFields(
                        modelId = model.id, prompt = v.prompt, negativePrompt = v.negativePrompt,
                        steps = v.steps, cfg = v.cfg, seed = v.seed, width = v.width, height = v.height,
                        denoiseStrength = v.denoiseStrength, useOpenCL = v.useOpenCL,
                        batchCounts = v.batchCounts, scheduler = v.scheduler, aspectRatio = v.aspectRatio,
                    )
                    close()
                }
            }
        },
    )
    if (gpu) {
        ModelRunConfirmDialog(
            title = stringResource(R.string.gpu_runtime_warning_title),
            text = stringResource(R.string.opencl_warning),
            onConfirm = {
                gpu = false
                draft = v.copy(useOpenCL = true)
            },
            onDismiss = { gpu = false },
        )
    }
    if (custom) {
        CustomAspectRatioDialog(
            onConfirm = {
                draft = v.copy(aspectRatio = it)
                custom = false
            },
            onDismiss = { custom = false },
        )
    }
}
