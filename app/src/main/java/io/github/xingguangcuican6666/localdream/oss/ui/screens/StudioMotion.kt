package io.github.xingguangcuican6666.localdream.oss.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.xingguangcuican6666.localdream.oss.ui.theme.Motion

// Keep fixed chrome and the input field outside page transitions.
@Composable
internal fun <T> StudioPage(
    target: T,
    modifier: Modifier = Modifier,
    forward: (T) -> Boolean,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = target,
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            val sign = if (forward(targetState)) 1 else -1
            val enter = slideInHorizontally(Motion.Slide) { sign * it / 8 } + fadeIn(Motion.Fade)
            val exit = slideOutHorizontally(tween(Motion.DurationShort, easing = Motion.Standard)) { -sign * it / 12 } + fadeOut(Motion.FadeOut)
            enter togetherWith exit
        },
        contentAlignment = Alignment.Center,
        label = "Studio page",
    ) { page -> content(page) }
}

@Composable
internal fun <T> StudioSwap(target: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = {
            val enter = fadeIn(tween(Motion.DurationShort)) + scaleIn(initialScale = 0.88f, animationSpec = Motion.Fade)
            val exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.92f, animationSpec = Motion.FadeOut)
            enter togetherWith exit
        },
        contentAlignment = Alignment.Center,
        label = "Studio control",
    ) { value -> content(value) }
}
