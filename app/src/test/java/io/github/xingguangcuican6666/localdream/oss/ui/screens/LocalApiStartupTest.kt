package io.github.xingguangcuican6666.localdream.oss.ui.screens

import io.github.xingguangcuican6666.localdream.oss.data.Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalApiStartupTest {
    private val first = Model("first", "CPU", "", "", isDownloaded = true, runOnCpu = true)
    private val second = first.copy(id = "second", runOnCpu = false)

    @Test
    fun prefersSelectedLocalModel() {
        assertEquals(second, apiModel(listOf(first, second), second.id, npuSupported = true, ditInstalled = false))
    }

    @Test
    fun externalOrUnavailableSelectionUsesCompatibleLocalModel() {
        val models = listOf(second, first)
        assertEquals(first, apiModel(models, "external:api", npuSupported = false, ditInstalled = true))
        assertEquals(first, apiModel(models, second.id, npuSupported = false, ditInstalled = true))
    }

    @Test
    fun emptyCatalogUntilModelAndRequiredEngineAreInstalled() {
        val dit = second.copy(ditKind = "klein")
        val models = listOf(first.copy(isDownloaded = false), dit)
        assertNull(apiModel(models, dit.id, npuSupported = true, ditInstalled = false))
        assertEquals(dit, apiModel(models, dit.id, npuSupported = true, ditInstalled = true))
        assertNull(apiModel(emptyList(), "", npuSupported = true, ditInstalled = true))
    }
}
