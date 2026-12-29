package io.github.xingguangcuican6666.localdream.oss.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.xingguangcuican6666.localdream.oss.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun StudioGenerating(loading: Boolean, progress: Float?, preview: Bitmap?) {
    val colors = MaterialTheme.colorScheme
    val motion = rememberInfiniteTransition(label = "Generation")
    val phase by motion.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(5600, easing = LinearEasing)),
        label = "Wave",
    )
    val fraction by animateFloatAsState(progress ?: 0f, tween(480), label = "Steps")
    val imageAlpha by animateFloatAsState(if (preview == null) 0f else 1f, tween(600), label = "Preview")
    val ratio = preview?.let { it.width.toFloat() / it.height } ?: 1.25f
    val aspect by animateFloatAsState(ratio.coerceIn(0.75f, 1.9f), tween(420), label = "Frame")
    Box(
        Modifier.fillMaxWidth(0.86f).aspectRatio(aspect).clip(RoundedCornerShape(22.dp))
            .background(colors.surfaceContainerHigh),
    ) {
        if (preview != null) {
            Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = imageAlpha)
        }
        Canvas(Modifier.matchParentSize()) {
            val glow = Offset(size.width * (0.5f + 0.32f * cos(phase)), size.height * (0.5f + 0.27f * sin(phase)))
            val opacity = 1f - 0.89f * imageAlpha
            drawRect(
                Brush.radialGradient(
                    listOf(colors.tertiary.copy(alpha = 0.26f), colors.primary.copy(alpha = 0.1f), Color.Transparent),
                    center = glow,
                    radius = size.maxDimension * 0.78f,
                ),
                alpha = opacity,
            )
            val gap = size.width / 31f
            val rows = (size.height / gap).toInt()
            for (column in 1..30) {
                val x = column * gap
                val crest = size.height * (0.5f + 0.21f * sin(phase + column * 0.18f) + 0.08f * cos(2 * phase - column * 0.3f))
                for (row in 1 until rows) {
                    val y = row * gap
                    val wave = (1f - kotlin.math.abs(y - crest) / (size.height * 0.35f)).coerceAtLeast(0f)
                    val light = wave * wave
                    drawCircle(
                        colors.primary.copy(alpha = (0.11f + 0.66f * light) * opacity),
                        radius = gap * (0.075f + 0.11f * light),
                        center = Offset(x, y + gap * wave * sin(phase + row * 0.4f)),
                    )
                }
            }
        }
        Surface(
            color = colors.surface.copy(alpha = 0.92f),
            shape = CircleShape,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (progress == null) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    CircularProgressIndicator(progress = { fraction }, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.width(8.dp))
                StudioSwap(loading) { preparing ->
                    Text(stringResource(if (preparing) R.string.loading_model else R.string.generating), style = MaterialTheme.typography.labelMedium)
                }
                if (progress != null) Text("  ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
