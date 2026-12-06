package io.github.sadami3066.sora.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.remoteDevicePlatformIcon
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

    val loadedPreset by produceState<ImageBitmap?>(
        initialValue = remember(presetId, colors.dark) {
            presetId?.let { BotAvatarPresets.cachedImageBitmap(it, colors.dark) }
        },
        presetId,
        colors.dark,
    ) {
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
        val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(colors.accentSoft)
                .border(0.5.dp, colors.hairline, shape)
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            if (initial.isNotEmpty() && size >= 18.dp) {
                Text(
                    text = initial,
                    fontSize = (size.value * 0.44f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun BotAvatarWithDeviceBadge(
    workspace: RuntimeWorkspace,
    relayOnline: Boolean,
    modifier: Modifier = Modifier,
    avatarSize: Dp = 36.dp,
    badgeRingColor: Color = soraColors().paper,
    statusRingColor: Color = soraColors().surface,
) {
    val colors = soraColors()
    val remote = workspace.remote
    val deviceOnline = remote == null || (relayOnline && remote.online)
    val platformIcon = if (remote != null) {
        remoteDevicePlatformIcon(remote.devicePlatform)
    } else {
        DdIcons.Mobile
    }
    val containerSize = avatarSize + 3.dp
    val badgeSize = (avatarSize * 0.40f).coerceIn(12.dp, 16.dp)
    val dotSize = (badgeSize * 0.44f).coerceIn(5.5.dp, 7.dp)
    Box(
        modifier = modifier.size(containerSize),
        contentAlignment = Alignment.Center,
    ) {
        BotAvatar(workspace = workspace, size = avatarSize)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(badgeSize + 1.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(statusRingColor)
                    .border(1.2.dp, badgeRingColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                DdIcon(
                    icon = platformIcon,
                    tint = if (deviceOnline) colors.inkSecondary else colors.inkTertiary.copy(alpha = 0.65f),
                    size = (badgeSize * 0.62f).coerceIn(8.dp, 11.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(if (deviceOnline) Color(0xFF22C55E) else Color(0xFF9CA3AF))
                    .border(1.2.dp, statusRingColor, CircleShape),
            )
        }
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
