package io.github.sadami3066.sora.ui.common.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.ui.common.PiBrandMark

@Composable
internal fun ActivityGifIcon(size: Dp = 15.dp) {
    val motionEnabled = LocalDdMotionEnabled.current
    if (!motionEnabled) {
        PiBrandMark(size = size)
        return
    }
    val transition = rememberInfiniteTransition(label = "activity-brand-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "activity-brand-pulse-value",
    )
    val scale = 0.94f + 0.08f * pulse
    val alpha = 0.68f + 0.32f * pulse
    Box(
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        },
    ) {
        PiBrandMark(size = size)
    }
}
