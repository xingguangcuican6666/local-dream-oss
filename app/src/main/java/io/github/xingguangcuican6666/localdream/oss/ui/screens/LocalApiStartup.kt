package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.DitEngine
import io.github.xingguangcuican6666.localdream.oss.data.Model
import io.github.xingguangcuican6666.localdream.oss.data.ModelRepository
import io.github.xingguangcuican6666.localdream.oss.data.ModelStorage
import io.github.xingguangcuican6666.localdream.oss.data.RemoteRepository
import io.github.xingguangcuican6666.localdream.oss.service.BackendService
import io.github.xingguangcuican6666.localdream.oss.service.BackgroundGenerationService
import io.github.xingguangcuican6666.localdream.oss.service.RemoteHostService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun apiModel(models: List<Model>, selected: String, npuSupported: Boolean, ditInstalled: Boolean): Model? {
    val installed = models.filter {
        it.isDownloaded && (it.runOnCpu || it.isCustom || npuSupported) && (!it.isDit || ditInstalled)
    }
    return installed.find { it.id == selected } ?: installed.firstOrNull()
}

private val backendSettings = setOf(
    "enable_openai_api",
    "openai_api_key",
    "listen_on_all_addresses",
    "use_img2img",
    "sdxl_lowram",
    "anima_lowram",
    "anima_seq_dit",
    "dit_lowram",
)

// Only the resumed studio can make an automatic selection. A model screen, a
// pending generation or the remote controller owns the backend while in use.
@Composable
internal fun LocalApiStartup(
    preferences: SharedPreferences,
    repository: ModelRepository,
    studio: StudioState,
    remote: Boolean,
    lanGranted: Boolean,
) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val hosting by RemoteHostService.isRunning.collectAsState()
    val generating by BackgroundGenerationService.isServiceRunning.collectAsState()
    val move by ModelStorage.moveState.collectAsState()
    var revision by remember { mutableIntStateOf(0) }
    var editingKey by remember { mutableStateOf(false) }
    var requested by remember { mutableStateOf(false) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in backendSettings) {
                editingKey = key == "openai_api_key"
                revision++
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    if (lifecycle != Lifecycle.State.RESUMED || !repository.isLoaded || hosting || generating || studio.running) return
    val models = repository.models
    val selected = studio.selected
    LaunchedEffect(models, selected, remote, move, lanGranted, revision) {
        val enabled = preferences.getBoolean("enable_openai_api", true)
        try {
            if (!enabled || remote || move is ModelStorage.MoveState.Moving || ModelStorage.pendingMove(context) != null) {
                if (requested || BackendService.backendState.value != BackendService.BackendState.Idle) {
                    context.startService(Intent(context, BackendService::class.java).setAction(BackendService.ACTION_STOP))
                    requested = false
                }
                return@LaunchedEffect
            }
            // The key field persists on every keystroke. Avoid reloading a model
            // for each character, including when the user pastes over a key.
            if (editingKey) {
                delay(600)
                editingKey = false
            }
            val model = if (ModelStorage.isAccessLost(context)) {
                null
            } else {
                apiModel(models, selected, Model.isDeviceSupported(), DitEngine.isInstalled(context))
            }
            val params = model?.let { loadStudioParameters(context, it, remote = false).first }
            if (studio.running || RemoteHostService.isRunning.value || BackgroundGenerationService.isServiceRunning.value) return@LaunchedEffect
            context.startForegroundService(
                Intent(context, BackendService::class.java).apply {
                    action = BackendService.ACTION_START_API
                    putExtra("modelId", model?.id.orEmpty())
                    putExtra("backendType", model?.backendType ?: BackendService.BACKEND_TYPE_EMPTY)
                    putExtra("width", params?.width ?: 512)
                    putExtra("height", params?.height ?: 512)
                },
            )
            requested = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LocalApi", "Could not start the local API", e)
            Toast.makeText(context, R.string.backend_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
internal fun LocalApiStatus() {
    val context = LocalContext.current
    val repository = ModelRepository.getInstance(context)
    val hosting by RemoteHostService.isRunning.collectAsState()
    val state by BackendService.backendState.collectAsState()
    val id by BackendService.servingModelId.collectAsState()
    val model = repository.models.find { it.id == id }
    val message = when {
        hosting -> stringResource(R.string.remote_link)

        RemoteRepository.getInstance(context).isActive -> stringResource(R.string.api_remote_paused)

        !repository.isLoaded -> stringResource(R.string.api_loading)

        ModelStorage.isAccessLost(context) -> stringResource(R.string.model_storage_access_lost)

        state is BackendService.BackendState.Error -> stringResource(R.string.backend_failed)

        state is BackendService.BackendState.Running && id != null -> {
            val expected = id.orEmpty()
            // Running means the child process exists. Wait for the native HTTP
            // server before advertising the model as available.
            var result by remember(expected) { mutableStateOf<Boolean?>(null) }
            LaunchedEffect(expected) {
                checkBackendHealth(
                    BackendService.backendState,
                    BackendService.servingModelId,
                    expected,
                    onHealthy = { result = true },
                    onUnhealthy = { result = false },
                )
            }
            when (result) {
                true -> if (model == null) stringResource(R.string.api_no_model) else stringResource(R.string.api_serving, model.name)
                false -> stringResource(R.string.backend_failed)
                null -> stringResource(R.string.api_loading)
            }
        }

        else -> stringResource(R.string.api_loading)
    }
    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}
