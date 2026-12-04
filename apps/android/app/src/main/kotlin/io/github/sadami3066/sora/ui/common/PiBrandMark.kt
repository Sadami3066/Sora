package io.github.sadami3066.sora.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.soraColors

@Composable
internal fun PiBrandMark(
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    forceDarkAsset: Boolean = false,
) {
    val dark = forceDarkAsset || soraColors().dark
    val context = LocalContext.current
    val starBitmap by produceState<ImageBitmap?>(initialValue = null, dark) {
        value = BotAvatarPresets.loadAssetImageBitmap(context, "02-star", dark)
    }
    val visualSize = size * 1.15f
    val bitmap = starBitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = modifier.size(visualSize),
            contentScale = ContentScale.Fit,
        )
    } else {
        Image(
            painter = painterResource(
                if (dark) R.drawable.pi_brand_bot_dark else R.drawable.pi_brand_bot_light,
            ),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit,
        )
    }
}
