package io.github.sadami3066.sora.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.design.DdThemeVisualFamily
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.LocalDdThemeVisualFamily
import io.github.sadami3066.sora.design.soraColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class AmbientParticle(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val phaseOffset: Float,
    val glint: Boolean = false,
)

private val SORA_SKY_STARS = listOf(
    AmbientParticle(0.08f, 0.09f, 1.25f, 0.05f),
    AmbientParticle(0.16f, 0.17f, 0.95f, 0.31f),
    AmbientParticle(0.24f, 0.07f, 1.55f, 0.62f, glint = true),
    AmbientParticle(0.32f, 0.22f, 0.90f, 0.14f),
    AmbientParticle(0.41f, 0.11f, 1.15f, 0.78f),
    AmbientParticle(0.49f, 0.19f, 0.85f, 0.44f),
    AmbientParticle(0.58f, 0.06f, 1.30f, 0.88f),
    AmbientParticle(0.67f, 0.15f, 1.05f, 0.23f),
    AmbientParticle(0.76f, 0.09f, 1.60f, 0.51f, glint = true),
    AmbientParticle(0.86f, 0.18f, 1.10f, 0.72f),
    AmbientParticle(0.93f, 0.08f, 0.90f, 0.19f),
    AmbientParticle(0.11f, 0.31f, 1.05f, 0.57f),
    AmbientParticle(0.21f, 0.38f, 0.85f, 0.82f),
    AmbientParticle(0.35f, 0.34f, 1.20f, 0.39f),
    AmbientParticle(0.46f, 0.29f, 0.95f, 0.66f),
    AmbientParticle(0.62f, 0.28f, 1.15f, 0.12f),
    AmbientParticle(0.73f, 0.35f, 0.85f, 0.91f),
    AmbientParticle(0.84f, 0.30f, 1.45f, 0.27f, glint = true),
    AmbientParticle(0.91f, 0.41f, 0.95f, 0.61f),
    AmbientParticle(0.14f, 0.50f, 0.90f, 0.47f),
    AmbientParticle(0.29f, 0.48f, 1.05f, 0.09f),
    AmbientParticle(0.53f, 0.46f, 0.85f, 0.74f),
    AmbientParticle(0.78f, 0.52f, 1.00f, 0.33f),
    AmbientParticle(0.89f, 0.58f, 0.85f, 0.84f),
)

private val OCEANIC_BIO_MOTES = listOf(
    AmbientParticle(0.12f, 0.18f, 1.45f, 0.08f),
    AmbientParticle(0.26f, 0.30f, 1.15f, 0.34f),
    AmbientParticle(0.42f, 0.14f, 1.70f, 0.61f, glint = true),
    AmbientParticle(0.60f, 0.25f, 1.20f, 0.19f),
    AmbientParticle(0.78f, 0.16f, 1.85f, 0.43f, glint = true),
    AmbientParticle(0.89f, 0.34f, 1.15f, 0.87f),
    AmbientParticle(0.18f, 0.56f, 1.35f, 0.52f),
    AmbientParticle(0.48f, 0.64f, 1.15f, 0.14f),
    AmbientParticle(0.74f, 0.54f, 1.40f, 0.68f),
    AmbientParticle(0.84f, 0.72f, 1.30f, 0.91f),
)

/**
 * Curated per-theme structural atmospheric canvas behind Chat and Sora screens:
 * - [DdThemeVisualFamily.SORA]: Light "白云" (sculpted pure-white cumulus banks on crisp sky, zero yellow)
 *                               & Dark "星空" (celestial zenith aurora + twinkling constellations).
 * - [DdThemeVisualFamily.OCEAN]: Light "晴海潮汐" (diagonal caustic sunlight rays + flowing wave contours)
 *                                & Dark "深海微光" (underwater light shafts + abyssal waves + bioluminescent motes).
 * - [DdThemeVisualFamily.VIOLET]: Light "东京晴昼" (diagonal daylight shafts + minimalist Tokyo skyline silhouette)
 *                                 & Dark "东京雨夜" (neon skyline glow + Tokyo Tower silhouette + diagonal rain streaks).
 * - [DdThemeVisualFamily.MONO] (Minimal) & [DdThemeVisualFamily.CUSTOM]: crisp distraction-free `colors.paper`.
 */
@Composable
internal fun SoraAtmosphereSurface(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = soraColors()
    val family = LocalDdThemeVisualFamily.current
    val motionEnabled = LocalDdMotionEnabled.current
    val atmosphereActive = family == DdThemeVisualFamily.SORA ||
        family == DdThemeVisualFamily.OCEAN ||
        family == DdThemeVisualFamily.VIOLET

    val driftPhase: State<Float>?
    val sparklePhase: State<Float>?
    if (atmosphereActive && motionEnabled) {
        val transition = rememberInfiniteTransition(label = "sora-atmosphere")
        driftPhase = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 20_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sora-atmosphere-drift",
        )
        sparklePhase = if (colors.dark) {
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 6_400, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "sora-atmosphere-sparkle",
            )
        } else {
            null
        }
    } else {
        driftPhase = null
        sparklePhase = null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.paper),
    ) {
        if (atmosphereActive) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas
                val drift = driftPhase?.value ?: 0f
                val driftX = sin(drift * 2.0 * PI).toFloat() * w * 0.042f
                val driftY = cos(drift * 2.0 * PI).toFloat() * h * 0.014f
                val sparkle = sparklePhase?.value ?: 0.25f

                when (family) {
                    DdThemeVisualFamily.SORA -> if (colors.dark) {
                        drawSoraStarfield(w, h, driftX, driftY, sparkle)
                    } else {
                        drawSoraCloudscape(w, h, driftX, driftY)
                    }

                    DdThemeVisualFamily.OCEAN -> if (colors.dark) {
                        drawOceanicAbyss(w, h, driftX, driftY, sparkle)
                    } else {
                        drawOceanicReef(w, h, driftX, driftY)
                    }

                    DdThemeVisualFamily.VIOLET -> if (colors.dark) {
                        drawTokyoNeonNight(w, h, driftX, driftY, sparkle)
                    } else {
                        drawTokyoDaylight(w, h, driftX, driftY)
                    }

                    else -> Unit
                }
            }
        }
        content()
    }
}

private fun DrawScope.drawSoraCloudscape(w: Float, h: Float, driftX: Float, driftY: Float) {
    // 白云 — Crisp crystal high-altitude sky top (ZERO yellow!) + sculpted pure-white cumulus cloud banks
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFFC4E0FC).copy(alpha = 0.42f),
                0.18f to Color(0xFFE2F0FE).copy(alpha = 0.22f),
                0.36f to Color(0xFFF5F9FF).copy(alpha = 0.06f),
                0.54f to Color.Transparent,
            ),
            startY = 0f,
            endY = h,
        ),
    )
    // Cool silver-sky distant cloud shadow deck (gives white clouds clear volumetric relief)
    val shadowPath = Path().apply {
        val dx = driftX * 0.55f
        moveTo(-w * 0.1f + dx, h * 0.22f)
        cubicTo(w * 0.12f + dx, h * 0.15f, w * 0.26f + dx, h * 0.14f, w * 0.40f + dx, h * 0.17f)
        cubicTo(w * 0.52f + dx, h * 0.11f, w * 0.72f + dx, h * 0.12f, w * 0.86f + dx, h * 0.17f)
        cubicTo(w * 0.96f + dx, h * 0.15f, w * 1.06f + dx, h * 0.17f, w * 1.12f + dx, h * 0.20f)
        lineTo(w * 1.12f + dx, h * 0.30f)
        lineTo(-w * 0.1f + dx, h * 0.30f)
        close()
    }
    drawPath(
        path = shadowPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFFCEE0F6).copy(alpha = 0.46f),
                Color(0xFFE3EEF9).copy(alpha = 0.14f),
                Color.Transparent,
            ),
            startY = h * 0.10f,
            endY = h * 0.30f,
        ),
    )
    // Layered sculpted pure-white cumulus cloud puffs (soft overlapping domes — pure white, zero yellow!)
    val puffs = listOf(
        Triple(0.14f, 0.15f, 0.26f),
        Triple(0.30f, 0.12f, 0.30f),
        Triple(0.46f, 0.16f, 0.24f),
        Triple(0.68f, 0.13f, 0.28f),
        Triple(0.86f, 0.15f, 0.26f),
    )
    puffs.forEachIndexed { idx, (xf, yf, rf) ->
        val dir = if (idx % 2 == 0) 1f else -0.8f
        val cx = w * xf + driftX * dir
        val cy = h * yf + driftY * 0.5f
        val r = w * rf
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.95f),
                    0.52f to Color.White.copy(alpha = 0.72f),
                    0.82f to Color.White.copy(alpha = 0.24f),
                    1.00f to Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = r,
            ),
            center = Offset(cx, cy),
            radius = r,
        )
    }
}

private fun DrawScope.drawSoraStarfield(w: Float, h: Float, driftX: Float, driftY: Float, twinkle: Float) {
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF0E1B3A).copy(alpha = 0.72f),
                0.34f to Color(0xFF0B132B).copy(alpha = 0.36f),
                0.72f to Color.Transparent,
            ),
            startY = 0f,
            endY = h,
        ),
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF38BDF8).copy(alpha = 0.14f),
                Color(0xFF6366F1).copy(alpha = 0.08f),
                Color.Transparent,
            ),
            center = Offset(w * 0.80f + driftX, h * 0.10f + driftY),
            radius = w * 0.78f,
        ),
        center = Offset(w * 0.80f + driftX, h * 0.10f + driftY),
        radius = w * 0.78f,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF818CF8).copy(alpha = 0.13f),
                Color(0xFFA78BFA).copy(alpha = 0.06f),
                Color.Transparent,
            ),
            center = Offset(w * 0.18f - driftX * 0.8f, h * 0.18f - driftY),
            radius = w * 0.68f,
        ),
        center = Offset(w * 0.18f - driftX * 0.8f, h * 0.18f - driftY),
        radius = w * 0.68f,
    )
    drawParticles(SORA_SKY_STARS, w, h, twinkle, baseColor = Color(0xFFDCE8FF), glintColor = Color(0xFFE0F2FE))
}

private fun DrawScope.drawOceanicReef(w: Float, h: Float, driftX: Float, driftY: Float) {
    // 晴海潮汐 — Sunlit sea-glass wash + diagonal caustic rays + flowing wave ribbons
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFFB2ECEA).copy(alpha = 0.34f),
                0.28f to Color(0xFFD6F4F4).copy(alpha = 0.14f),
                0.56f to Color.Transparent,
            ),
            startY = 0f,
            endY = h,
        ),
    )
    // Diagonal sunlit caustic shafts
    drawCausticRay(w, h, topLeft = 0.56f, topRight = 0.74f, bottomLeft = 0.34f, bottomRight = 0.48f, color = Color(0xFF67E8F9), alpha = 0.16f)
    drawCausticRay(w, h, topLeft = 0.78f, topRight = 0.94f, bottomLeft = 0.60f, bottomRight = 0.72f, color = Color(0xFF5EEAD4), alpha = 0.14f)

    // Upper flowing wave ribbon 1
    drawWaveRibbon(
        w = w,
        yBase = h * 0.13f + driftY,
        amplitude = h * 0.028f,
        shiftX = driftX,
        fillTop = true,
        fillBrush = Brush.horizontalGradient(
            listOf(Color(0xFF5EEAD4).copy(alpha = 0.18f), Color(0xFF7DD3FC).copy(alpha = 0.14f), Color(0xFF99F6E4).copy(alpha = 0.20f)),
        ),
        crestColor = Color(0xFF0D9488).copy(alpha = 0.16f),
    )
    // Upper flowing wave ribbon 2
    drawWaveRibbon(
        w = w,
        yBase = h * 0.19f - driftY * 0.7f,
        amplitude = h * 0.024f,
        shiftX = -driftX * 0.8f,
        fillTop = true,
        fillBrush = Brush.horizontalGradient(
            listOf(Color(0xFFBAE6FD).copy(alpha = 0.14f), Color(0xFF5EEAD4).copy(alpha = 0.16f), Color(0xFFA5F3FC).copy(alpha = 0.12f)),
        ),
        crestColor = Color(0xFF0284C7).copy(alpha = 0.12f),
    )
    // Soft bottom coastal swell
    drawWaveRibbon(
        w = w,
        yBase = h * 0.90f + driftY * 0.6f,
        amplitude = h * 0.022f,
        shiftX = driftX * 0.7f,
        fillTop = false,
        fillBrush = Brush.horizontalGradient(
            listOf(Color(0xFF5EEAD4).copy(alpha = 0.14f), Color(0xFF7DD3FC).copy(alpha = 0.12f)),
        ),
        crestColor = Color(0xFF0D9488).copy(alpha = 0.14f),
    )
}

private fun DrawScope.drawOceanicAbyss(w: Float, h: Float, driftX: Float, driftY: Float, twinkle: Float) {
    // 深海微光 — Abyssal trench depth + descending caustic shafts + deep current wave + bioluminescent motes
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF0A3040).copy(alpha = 0.78f),
                0.44f to Color(0xFF082230).copy(alpha = 0.36f),
                0.84f to Color.Transparent,
            ),
            startY = 0f,
            endY = h,
        ),
    )
    drawCausticRay(w, h, topLeft = 0.52f, topRight = 0.72f, bottomLeft = 0.28f, bottomRight = 0.44f, color = Color(0xFF2DD4BF), alpha = 0.15f)
    drawCausticRay(w, h, topLeft = 0.76f, topRight = 0.94f, bottomLeft = 0.56f, bottomRight = 0.70f, color = Color(0xFF0EA5E9), alpha = 0.13f)

    drawWaveRibbon(
        w = w,
        yBase = h * 0.87f + driftY,
        amplitude = h * 0.026f,
        shiftX = driftX,
        fillTop = false,
        fillBrush = Brush.horizontalGradient(
            listOf(Color(0xFF0EA5E9).copy(alpha = 0.16f), Color(0xFF2DD4BF).copy(alpha = 0.18f), Color(0xFF0284C7).copy(alpha = 0.12f)),
        ),
        crestColor = Color(0xFF3CD6C9).copy(alpha = 0.24f),
    )
    drawParticles(OCEANIC_BIO_MOTES, w, h, twinkle, baseColor = Color(0xFF5EEAD4), glintColor = Color(0xFFCCFBF1))
}

private fun DrawScope.drawTokyoDaylight(w: Float, h: Float, driftX: Float, driftY: Float) {
    // 东京晴昼 — Crisp cool indigo morning sky + diagonal glass-tower shafts + minimalist Tokyo skyline
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFFC4CEF8).copy(alpha = 0.36f),
                0.26f to Color(0xFFE2E6FA).copy(alpha = 0.16f),
                0.56f to Color.Transparent,
            ),
            startY = 0f,
            endY = h,
        ),
    )
    drawCausticRay(w, h, topLeft = 0.10f, topRight = 0.26f, bottomLeft = 0.30f, bottomRight = 0.44f, color = Color(0xFF818CF8), alpha = 0.13f)
    drawCausticRay(w, h, topLeft = 0.32f, topRight = 0.44f, bottomLeft = 0.50f, bottomRight = 0.60f, color = Color(0xFFA5B4FC), alpha = 0.10f)

    // Minimalist Tokyo skyline + spire silhouette at whisper opacity along bottom edge
    drawTokyoSkyline(
        w = w,
        h = h,
        fillColor = Color(0xFF6366F1).copy(alpha = 0.085f),
        beaconColor = null,
    )
}

private fun DrawScope.drawTokyoNeonNight(w: Float, h: Float, driftX: Float, driftY: Float, twinkle: Float) {
    // 东京雨夜 — Midnight indigo + soft neon skyline glow + gossamer rain streaks + minimalist Tokyo skyline
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF181B34).copy(alpha = 0.72f),
                0.46f to Color(0xFF131422).copy(alpha = 0.18f),
                0.76f to Color.Transparent,
            ),
            startY = 0f,
            endY = h,
        ),
    )
    // Neon horizon mist rising gently behind the bottom skyline
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF7AA2F7).copy(alpha = 0.22f), Color.Transparent),
            center = Offset(w * 0.24f + driftX * 0.4f, h * 0.96f),
            radius = w * 0.62f,
        ),
        center = Offset(w * 0.24f + driftX * 0.4f, h * 0.96f),
        radius = w * 0.62f,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFBB9AF7).copy(alpha = 0.22f), Color(0xFFF7768E).copy(alpha = 0.11f), Color.Transparent),
            center = Offset(w * 0.78f - driftX * 0.4f, h * 0.96f),
            radius = w * 0.60f,
        ),
        center = Offset(w * 0.78f - driftX * 0.4f, h * 0.96f),
        radius = w * 0.60f,
    )
    // Fine diagonal rain-glint streaks in upper night sky
    val streaks = listOf(
        Triple(0.14f, 0.06f, 0.07f),
        Triple(0.32f, 0.14f, 0.055f),
        Triple(0.52f, 0.08f, 0.075f),
        Triple(0.72f, 0.16f, 0.06f),
        Triple(0.88f, 0.10f, 0.068f),
    )
    streaks.forEachIndexed { idx, (xf, yf, lf) ->
        val pulse = (sin((twinkle + idx * 0.21f) * 2.0 * PI) * 0.5 + 0.5).toFloat()
        val x1 = w * xf
        val y1 = h * yf + pulse * h * 0.012f
        val len = h * lf
        drawLine(
            color = (if (idx % 2 == 0) Color(0xFF7AA2F7) else Color(0xFFBB9AF7)).copy(alpha = 0.14f + 0.14f * pulse),
            start = Offset(x1, y1),
            end = Offset(x1 - len * 0.22f, y1 + len),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
    drawTokyoSkyline(
        w = w,
        h = h,
        fillColor = Color(0xFF0B0D18).copy(alpha = 0.60f),
        beaconColor = Color(0xFFF7768E).copy(alpha = 0.74f),
    )
}

private fun DrawScope.drawCausticRay(
    w: Float,
    h: Float,
    topLeft: Float,
    topRight: Float,
    bottomLeft: Float,
    bottomRight: Float,
    color: Color,
    alpha: Float,
) {
    val path = Path().apply {
        moveTo(w * topLeft, -h * 0.02f)
        lineTo(w * topRight, -h * 0.02f)
        lineTo(w * bottomRight, h * 0.52f)
        lineTo(w * bottomLeft, h * 0.52f)
        close()
    }
    drawPath(
        path = path,
        brush = Brush.verticalGradient(
            colors = listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), Color.Transparent),
            startY = 0f,
            endY = h * 0.52f,
        ),
    )
}

private fun DrawScope.drawWaveRibbon(
    w: Float,
    yBase: Float,
    amplitude: Float,
    shiftX: Float,
    fillTop: Boolean,
    fillBrush: Brush,
    crestColor: Color,
) {
    val wavePath = Path().apply {
        moveTo(-w * 0.08f + shiftX, yBase)
        cubicTo(
            w * 0.22f + shiftX,
            yBase - amplitude,
            w * 0.48f + shiftX,
            yBase + amplitude,
            w * 0.76f + shiftX,
            yBase - amplitude * 0.45f,
        )
        cubicTo(
            w * 0.92f + shiftX,
            yBase - amplitude * 0.9f,
            w * 1.02f + shiftX,
            yBase + amplitude * 0.5f,
            w * 1.10f + shiftX,
            yBase,
        )
    }
    val closed = Path().apply {
        addPath(wavePath)
        val edgeY = if (fillTop) 0f else size.height
        lineTo(w * 1.10f + shiftX, edgeY)
        lineTo(-w * 0.08f + shiftX, edgeY)
        close()
    }
    drawPath(path = closed, brush = fillBrush)
    drawPath(path = wavePath, color = crestColor, style = Stroke(width = 1.dp.toPx()))
}

private fun DrawScope.drawTokyoSkyline(
    w: Float,
    h: Float,
    fillColor: Color,
    beaconColor: Color?,
) {
    val path = Path().apply {
        moveTo(0f, h)
        lineTo(0f, h * 0.91f)
        lineTo(w * 0.08f, h * 0.91f)
        lineTo(w * 0.08f, h * 0.88f)
        lineTo(w * 0.16f, h * 0.88f)
        lineTo(w * 0.16f, h * 0.92f)
        lineTo(w * 0.22f, h * 0.92f)
        lineTo(w * 0.22f, h * 0.84f)
        lineTo(w * 0.30f, h * 0.84f)
        lineTo(w * 0.30f, h * 0.90f)
        lineTo(w * 0.44f, h * 0.90f)
        lineTo(w * 0.44f, h * 0.87f)
        lineTo(w * 0.52f, h * 0.87f)
        lineTo(w * 0.52f, h * 0.92f)
        lineTo(w * 0.66f, h * 0.92f)
        lineTo(w * 0.66f, h * 0.83f)
        lineTo(w * 0.74f, h * 0.83f)
        lineTo(w * 0.74f, h * 0.90f)
        lineTo(w * 0.80f, h * 0.90f)
        lineTo(w * 0.825f, h * 0.79f)
        lineTo(w * 0.832f, h * 0.75f)
        lineTo(w * 0.839f, h * 0.79f)
        lineTo(w * 0.864f, h * 0.90f)
        lineTo(w * 0.92f, h * 0.90f)
        lineTo(w * 0.92f, h * 0.86f)
        lineTo(w, h * 0.86f)
        lineTo(w, h)
        close()
    }
    drawPath(path = path, color = fillColor)
    if (beaconColor != null) {
        drawCircle(color = beaconColor, radius = 2.dp.toPx(), center = Offset(w * 0.832f, h * 0.75f))
    }
}

private fun DrawScope.drawParticles(
    particles: List<AmbientParticle>,
    w: Float,
    h: Float,
    twinkle: Float,
    baseColor: Color,
    glintColor: Color,
) {
    particles.forEach { star ->
        val wave = (sin((twinkle + star.phaseOffset) * 2.0 * PI) * 0.5 + 0.5).toFloat()
        val alpha = if (star.glint) {
            0.22f + wave * 0.46f
        } else {
            0.12f + wave * 0.30f
        }
        val cx = w * star.xFraction
        val cy = h * star.yFraction
        val r = star.radiusDp.dp.toPx() * (0.82f + wave * 0.26f)
        val color = if (star.glint) glintColor else baseColor
        drawCircle(
            color = color.copy(alpha = alpha),
            radius = r,
            center = Offset(cx, cy),
        )
        if (star.glint) {
            val ray = r * 3.0f
            val rayAlpha = alpha * 0.52f
            drawLine(
                color = color.copy(alpha = rayAlpha),
                start = Offset(cx - ray, cy),
                end = Offset(cx + ray, cy),
                strokeWidth = 0.85.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = color.copy(alpha = rayAlpha),
                start = Offset(cx, cy - ray),
                end = Offset(cx, cy + ray),
                strokeWidth = 0.85.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
