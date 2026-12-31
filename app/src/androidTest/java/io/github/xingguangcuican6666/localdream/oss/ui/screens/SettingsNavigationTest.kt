package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.xingguangcuican6666.localdream.oss.R
import io.github.xingguangcuican6666.localdream.oss.data.GenerationPreferences
import io.github.xingguangcuican6666.localdream.oss.data.ThemeState
import io.github.xingguangcuican6666.localdream.oss.ui.theme.LocalThemeController
import io.github.xingguangcuican6666.localdream.oss.ui.theme.ThemeController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsNavigationTest {
    @get:Rule
    val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("settings_navigation_test", Context.MODE_PRIVATE)
    private var dismissed = false

    private fun openSettings(startInAbout: Boolean = false) {
        prefs.edit().clear().apply()
        val generation = GenerationPreferences(context)
        val theme = ThemeController(ThemeState()) {}
        compose.setContent {
            CompositionLocalProvider(LocalThemeController provides theme) {
                MaterialTheme {
                    AppSettings(
                        visible = true,
                        startInAbout = startInAbout,
                        onDismiss = { dismissed = true },
                        preferences = prefs,
                        generationPreferences = generation,
                        onSourceChange = {},
                        onEmbeddings = {},
                        onFiles = {},
                        onBackup = {},
                        onCleanTemp = {},
                    )
                }
            }
        }
    }

    private fun row(id: Int) = compose.onNodeWithText(context.getString(id))

    @Test
    fun categoriesKeepControlsOffIndexAndBackReturnsToIndex() {
        openSettings()
        val sections = mapOf(
            R.string.appearance to R.string.dark_mode,
            R.string.settings_generation to R.string.settings_img2img,
            R.string.prompt_tab to R.string.tag_autocomplete,
            R.string.settings_models to R.string.source_huggingface,
            R.string.settings_memory to R.string.sdxl_lowram,
            R.string.settings_network to R.string.openai_compat_api,
            R.string.settings_data to R.string.backup_restore,
            R.string.settings_about to R.string.about_project,
        )
        for ((category, control) in sections) {
            row(control).assertDoesNotExist()
            row(category).performScrollTo().performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(context.getString(control)).fetchSemanticsNodes().isNotEmpty()
            }
            row(control).performScrollTo().assertIsDisplayed()
            Espresso.pressBack()
            row(category).assertIsDisplayed()
            assertFalse(dismissed)
        }
        Espresso.pressBack()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test
    fun aboutFromMainMenuReturnsDirectlyToStudio() {
        openSettings(startInAbout = true)
        row(R.string.app_name).assertExists()
        compose.onNodeWithText(appVersion).assertExists()
        row(R.string.about_project).performScrollTo().assertIsDisplayed()
        Espresso.pressBack()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test
    fun previewOptionsFollowPersistedSwitchAcrossPages() {
        openSettings()
        row(R.string.settings_generation).performScrollTo().performClick()
        row(R.string.preview_stride).assertDoesNotExist()
        row(R.string.show_process).performClick()
        row(R.string.preview_stride).assertExists()
        assertTrue(prefs.getBoolean("show_diffusion_process", false))
        compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
        row(R.string.settings_generation).performScrollTo().performClick()
        row(R.string.show_process).assertIsOn()
        row(R.string.preview_stride).assertExists()
    }
}
