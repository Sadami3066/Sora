package io.github.sadami3066.sora.ui.common.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.soraColors
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun ActivityGifIcon(size: Dp = 15.dp) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val progress = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "activity-dots-breathe")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "activity-dots-phase",
        )
        value
    } else {
        0f
    }
    val dotColor = colors.accent
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val baseR = minOf(w, h) * 0.095f
        val dots = arrayOf(
            Triple(0.50f, 0.25f, 0f),
            Triple(0.27f, 0.66f, 0.33f),
            Triple(0.73f, 0.66f, 0.66f),
        )
        for ((nx, ny, phaseOffset) in dots) {
            val wave = if (motionEnabled) {
                0.5f + 0.5f * sin((progress + phaseOffset) * 2.0 * PI).toFloat()
            } else {
                0.7f
            }
            val alpha = 0.35f + 0.65f * wave
            val r = baseR * (0.80f + 0.25f * wave)
            drawCircle(
                color = dotColor.copy(alpha = alpha),
                radius = r,
                center = Offset(w * nx, h * ny),
            )
        }
    }
}
