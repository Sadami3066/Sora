package io.github.sadami3066.sora.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun BotAvatar(
    workspace: RuntimeWorkspace,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    BotAvatar(
        name = workspace.name,
        avatar = workspace.avatar,
        isHome = workspace.isHome,
        modifier = modifier,
        size = size,
    )
}

@Composable
internal fun BotAvatar(
    name: String,
    avatar: String?,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    isHome: Boolean = false,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val explicitPresetId = BotAvatarPresets.detectPresetId(avatar)
    val hasCustomImage = !avatar.isNullOrBlank() && explicitPresetId == null
    val presetId = explicitPresetId ?: if (!hasCustomImage) {
        BotAvatarPresets.defaultPresetId(name, isHome)
    } else {
        null
    }

    val loadedPreset by produceState<ImageBitmap?>(initialValue = null, presetId, colors.dark) {
        value = if (presetId != null) {
            BotAvatarPresets.loadAssetImageBitmap(context, presetId, colors.dark)
        } else {
            null
        }
    }
    val loadedCustom by produceState<LoadedCustomAvatar?>(initialValue = null, avatar, hasCustomImage) {
        value = if (hasCustomImage) loadAvatarFile(avatar) else null
    }

    val shape = squircleShape(size)
    if (presetId != null && loadedPreset != null) {
        val imageMod = modifier
            .size(size)
            .clip(shape)
            .then(
                if (!colors.dark) {
                    Modifier.border(0.5.dp, colors.hairline, shape)
                } else {
                    Modifier
                },
            )
        Image(
            bitmap = loadedPreset!!,
            contentDescription = name,
            modifier = imageMod,
            contentScale = ContentScale.Crop,
        )
    } else if (loadedCustom != null) {
        val custom = loadedCustom!!
        if (custom.transparent) {
            Image(
                bitmap = custom.bitmap,
                contentDescription = name,
                modifier = modifier
                    .size(size)
                    .clip(shape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .border(0.5.dp, colors.hairline, shape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = custom.bitmap,
                    contentDescription = name,
                    modifier = Modifier.size(size).clip(shape),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    } else {
        PiBrandMark(
            size = size,
            modifier = modifier,
            contentDescription = name,
        )
    }
}

private data class LoadedCustomAvatar(
    val bitmap: ImageBitmap,
    val transparent: Boolean,
)

private fun hasTransparentCorners(bitmap: Bitmap): Boolean {
    if (!bitmap.hasAlpha() || bitmap.width < 2 || bitmap.height < 2) return false
    val w = bitmap.width - 1
    val h = bitmap.height - 1
    val corners = intArrayOf(
        bitmap.getPixel(0, 0),
        bitmap.getPixel(w, 0),
        bitmap.getPixel(0, h),
        bitmap.getPixel(w, h),
    )
    return corners.count { AndroidColor.alpha(it) < 24 } >= 3
}

private suspend fun loadAvatarFile(path: String?): LoadedCustomAvatar? {
    val file = path?.takeIf { it.isNotBlank() } ?: return null
    return withContext(Dispatchers.IO) {
        runCatching {
            val rawBitmap = if (file.startsWith("data:image/")) {
                val base64Marker = ";base64,"
                val markerIndex = file.indexOf(base64Marker)
                if (markerIndex <= 0) return@runCatching null
                val bytes = java.util.Base64.getDecoder().decode(file.substring(markerIndex + base64Marker.length))
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } else {
                BitmapFactory.decodeFile(file)
            } ?: return@runCatching null
            LoadedCustomAvatar(
                bitmap = rawBitmap.asImageBitmap(),
                transparent = hasTransparentCorners(rawBitmap),
            )
        }.getOrNull()
    }
}
