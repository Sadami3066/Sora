package io.github.sadami3066.sora.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.soraColors

internal val LocalSoraAvatarPresetId = staticCompositionLocalOf {
    BotAvatarPresets.DEFAULT_SORA_PRESET_ID
}

@Composable
internal fun PiBrandMark(
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    forceDarkAsset: Boolean = false,
) {
    val colors = soraColors()
    val dark = forceDarkAsset || colors.dark
    val context = LocalContext.current
    val presetId = BotAvatarPresets.normalizeSoraPresetId(LocalSoraAvatarPresetId.current)
    val starBitmap by produceState<ImageBitmap?>(
        initialValue = remember(presetId, dark) { BotAvatarPresets.cachedImageBitmap(presetId, dark) },
        presetId,
        dark,
    ) {
        value = BotAvatarPresets.loadAssetImageBitmap(context, presetId, dark)
    }
    val shape = squircleShape(size)
    val clippedModifier = modifier
        .size(size)
        .clip(shape)
        .then(
            if (!dark) {
                Modifier.border(0.5.dp, colors.hairline, shape)
            } else {
                Modifier
            },
        )
    val bitmap = starBitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = clippedModifier,
            contentScale = ContentScale.Crop,
        )
    } else {
        Image(
            painter = painterResource(
                if (dark) R.drawable.pi_brand_bot_dark else R.drawable.pi_brand_bot_light,
            ),
            contentDescription = contentDescription,
            modifier = clippedModifier,
            contentScale = ContentScale.Crop,
        )
    }
}
