package io.github.xingguangcuican6666.localdream.oss.ui.screens

import io.github.xingguangcuican6666.localdream.oss.service.BackgroundGenerationService.GenerationState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class StudioGenerationTest {
    @Test
    fun forwardsProgressAndReleasesComposerWhenServiceStops() = runBlocking {
        val states = MutableStateFlow<GenerationState>(GenerationState.Progress(0.42f))
        val running = MutableStateFlow(true)
        var progress = 0f
        val failure = runCatching {
            withTimeout(2000L) {
                awaitStudioResult(states, running, "interrupted") {
                    progress = it.progress
                    running.value = false
                }
            }
        }.exceptionOrNull()
        assertEquals(0.42f, progress, 0.001f)
        assertEquals("interrupted", failure?.message)
    }

    @Test
    fun reportsBackendFailureEvenIfServiceAlreadyStopped() = runBlocking {
        val states = MutableStateFlow<GenerationState>(GenerationState.Error("model error"))
        val failure = runCatching {
            awaitStudioResult(states, MutableStateFlow(false), "interrupted") {}
        }.exceptionOrNull()
        assertEquals("model error", failure?.message)
    }
}
