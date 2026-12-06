package io.github.xingguangcuican.localdreamoss.data

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import io.github.xingguangcuican.localdreamoss.ui.theme.ThemePreset

enum class DarkModePreference { SYSTEM, LIGHT, DARK }

/** Which fallback palette to use when dynamic color is off. */
enum class ThemeStyle { PRESET, CUSTOM }

data class ThemeState(
    val dynamicColor: Boolean = true,
    val preset: ThemePreset = ThemePreset.TANGERINE,
    val darkMode: DarkModePreference = DarkModePreference.SYSTEM,
    val style: ThemeStyle = ThemeStyle.PRESET,
    /** ARGB packed as a signed Int, or null when the user has not picked one. */
    val customAccentArgb: Int? = null,
    val customBackgroundArgb: Int? = null,
)

class ThemePreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): ThemeState {
        val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val dynamic = supportsDynamic && prefs.getBoolean(KEY_DYNAMIC, supportsDynamic)
        val preset = prefs.getString(KEY_PRESET, null)
            ?.let { name -> runCatching { ThemePreset.valueOf(name) }.getOrNull() }
            ?: ThemePreset.TANGERINE
        val darkMode = prefs.getString(KEY_DARK_MODE, null)
            ?.let { name -> runCatching { DarkModePreference.valueOf(name) }.getOrNull() }
            ?: DarkModePreference.SYSTEM
        val style = prefs.getString(KEY_STYLE, null)
            ?.let { name -> runCatching { ThemeStyle.valueOf(name) }.getOrNull() }
            ?: ThemeStyle.PRESET
        return ThemeState(
            dynamicColor = dynamic,
            preset = preset,
            darkMode = darkMode,
            style = style,
            customAccentArgb = prefs.getInt(KEY_CUSTOM_ACCENT, UNSET).takeIf { it != UNSET },
            customBackgroundArgb = prefs.getInt(KEY_CUSTOM_BACKGROUND, UNSET).takeIf { it != UNSET },
        )
    }

    fun write(state: ThemeState) {
        prefs.edit {
            putBoolean(KEY_DYNAMIC, state.dynamicColor)
            putString(KEY_PRESET, state.preset.name)
            putString(KEY_DARK_MODE, state.darkMode.name)
            putString(KEY_STYLE, state.style.name)
            state.customAccentArgb?.let { putInt(KEY_CUSTOM_ACCENT, it) }
                ?: remove(KEY_CUSTOM_ACCENT)
            state.customBackgroundArgb?.let { putInt(KEY_CUSTOM_BACKGROUND, it) }
                ?: remove(KEY_CUSTOM_BACKGROUND)
        }
    }

    companion object {
        private const val PREFS_NAME = "theme_prefs"
        private const val KEY_DYNAMIC = "dynamic_color"
        private const val KEY_PRESET = "preset"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_STYLE = "style"
        private const val KEY_CUSTOM_ACCENT = "custom_accent"
        private const val KEY_CUSTOM_BACKGROUND = "custom_background"
        private const val UNSET = Int.MIN_VALUE
    }
}
