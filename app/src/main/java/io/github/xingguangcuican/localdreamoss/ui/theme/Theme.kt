package io.github.xingguangcuican.localdreamoss.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import io.github.xingguangcuican.localdreamoss.data.DarkModePreference
import io.github.xingguangcuican.localdreamoss.data.ThemePreferences
import io.github.xingguangcuican.localdreamoss.data.ThemeState
import io.github.xingguangcuican.localdreamoss.data.ThemeStyle

/**
 * Holds the live theme preferences plus a setter that also persists. Provided
 * via [LocalThemeController] so settings UIs can read and mutate without
 * threading state down through every screen.
 */
class ThemeController(initial: ThemeState, private val onPersist: (ThemeState) -> Unit) {
    var state: ThemeState by mutableStateOf(initial)
        private set

    fun update(transform: (ThemeState) -> ThemeState) {
        val next = transform(state)
        if (next != state) {
            state = next
            onPersist(next)
        }
    }
}

val LocalThemeController = compositionLocalOf<ThemeController> {
    error("ThemeController not provided")
}

@Composable
fun rememberThemeController(): ThemeController {
    val context = LocalContext.current
    val prefs = remember { ThemePreferences(context) }
    return remember { ThemeController(prefs.read(), prefs::write) }
}

private inline val ThemeState.systemFollowsDark: Boolean
    @Composable get() = when (darkMode) {
        DarkModePreference.SYSTEM -> isSystemInDarkTheme()
        DarkModePreference.LIGHT -> false
        DarkModePreference.DARK -> true
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LocalDreamTheme(themeState: ThemeState, content: @Composable () -> Unit) {
    val darkTheme = themeState.systemFollowsDark
    val colorScheme = when {
        themeState.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        themeState.style == ThemeStyle.CUSTOM &&
            themeState.customAccentArgb != null &&
            themeState.customBackgroundArgb != null -> {
            // The stored value is already packed ARGB; Color(Int) reinterprets
            // the bits as a color rather than taking it as a resource id.
            val accent = Color(themeState.customAccentArgb)
            val background = Color(themeState.customBackgroundArgb)
            themeState.preset.scheme(darkTheme).copy(
                primary = accent,
                secondaryContainer = accent.copy(alpha = 0.2f),
                tertiary = accent,
                background = background,
                surface = background,
            )
        }

        else -> themeState.preset.scheme(darkTheme)
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = Shapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/**
 * Legacy entry point: picks light/dark, dynamic color and an optional custom
 * accent/background pair without keeping a [ThemeController] around. Presets
 * and the custom palette from [ThemePreferences] still win through the
 * controller path used by [ThemeState] overload.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LocalDreamTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    customAccentColor: androidx.compose.ui.graphics.Color? = null,
    customBackgroundColor: androidx.compose.ui.graphics.Color? = null,
    content: @Composable () -> Unit,
) {
    val base = ThemeState(
        darkMode = if (darkTheme) DarkModePreference.DARK else DarkModePreference.LIGHT,
        dynamicColor = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        style = if (!dynamicColor && customAccentColor != null && customBackgroundColor != null) {
            ThemeStyle.CUSTOM
        } else {
            ThemeStyle.PRESET
        },
        customAccentArgb = customAccentColor?.toArgb(),
        customBackgroundArgb = customBackgroundColor?.toArgb(),
    )
    LocalDreamTheme(base, content)
}
