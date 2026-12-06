package io.github.sadami3066.sora.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class BotAvatarPreset(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val launcherAlias: String,
)

internal fun squircleShape(size: Dp): RoundedCornerShape =
    RoundedCornerShape((size * 0.26f).coerceAtLeast(5.dp))

internal object BotAvatarPresets {
    const val DEFAULT_SORA_PRESET_ID = "01-star"

    val ALL: List<BotAvatarPreset> = listOf(
        BotAvatarPreset("01-star", "星辰", "Star", "LauncherStar"),
        BotAvatarPreset("02-cloud", "云朵", "Cloud", "LauncherCloud"),
        BotAvatarPreset("03-star2", "星光", "Starlight", "LauncherStar2"),
        BotAvatarPreset("04-cute", "萌芽", "Cute", "LauncherCute"),
        BotAvatarPreset("05-terminal", "终端", "Terminal", "LauncherTerminal"),
        BotAvatarPreset("06-bird", "青鸟", "Bird", "LauncherBird"),
        BotAvatarPreset("07-balloon", "气球", "Balloon", "LauncherBalloon"),
        BotAvatarPreset("08-evil", "恶魔", "Evil", "LauncherEvil"),
        BotAvatarPreset("09-leaf", "绿叶", "Leaf", "LauncherLeaf"),
        BotAvatarPreset("10-lunar", "新月", "Lunar", "LauncherLunar"),
        BotAvatarPreset("11-solar", "晴日", "Solar", "LauncherSolar"),
        BotAvatarPreset("12-aurora", "极光", "Aurora", "LauncherAurora"),
        BotAvatarPreset("13-lightning", "闪电", "Lightning", "LauncherLightning"),
        BotAvatarPreset("14-meteor", "流星", "Meteor", "LauncherMeteor"),
        BotAvatarPreset("15-rainbow", "彩虹", "Rainbow", "LauncherRainbow"),
        BotAvatarPreset("16-snow", "雪花", "Snow", "LauncherSnow"),
    )

    private val PRESET_IDS: Set<String> = ALL.mapTo(HashSet()) { it.id }

    private val LEGACY_PRESET_REMAP: Map<String, String> = mapOf(
        "01-cloud" to "02-cloud",
        "02-star" to "01-star",
        "03-house" to "04-cute",
        "04-moon" to "10-lunar",
        "05-raindrop" to "16-snow",
        "06-flower" to "15-rainbow",
        "07-heart" to "08-evil",
        "08-umbrella" to "07-balloon",
        "09-bell" to "13-lightning",
        "10-sailboat" to "06-bird",
        "11-balloon" to "07-balloon",
        "12-leaf" to "09-leaf",
    )

    // Matches Web's botAvatarPresets.ts FNV-1a 32-bit hashes of the 32 bundled 192x192 dual-theme PNG data URLs.
    private val DATA_URL_HASH_TO_ID: Map<String, String> = mapOf(
        "0c42c292" to "01-star",
        "dddc65d8" to "01-star",
        "f75dd26e" to "02-cloud",
        "cee522a0" to "02-cloud",
        "4a8d4648" to "03-star2",
        "2df974f9" to "03-star2",
        "92dba694" to "04-cute",
        "cef4bce2" to "04-cute",
        "838a1df4" to "05-terminal",
        "2dbc1d3d" to "05-terminal",
        "1198e451" to "06-bird",
        "39aeb946" to "06-bird",
        "1f3ec08d" to "07-balloon",
        "d5c2781a" to "07-balloon",
        "2278c780" to "08-evil",
        "7147ab0a" to "08-evil",
        "bb0a3604" to "09-leaf",
        "298a17b0" to "09-leaf",
        "bb40fcfc" to "10-lunar",
        "4c15a74d" to "10-lunar",
        "6f8c418c" to "11-solar",
        "d0c59ee4" to "11-solar",
        "0af21158" to "12-aurora",
        "f6622ecc" to "12-aurora",
        "56c9081b" to "13-lightning",
        "3b3b1991" to "13-lightning",
        "495bd686" to "14-meteor",
        "47abf47a" to "14-meteor",
        "0c61df30" to "15-rainbow",
        "f206ebbc" to "15-rainbow",
        "64e9db93" to "16-snow",
        "2300cae2" to "16-snow",
    )

    private val FILE_OR_URL_REGEX = Regex("""(?:^|[/\\])(?:preset-)?(\d{2}-[a-z0-9]+)-(?:aether|astra)\.png(?:$|\?)""", RegexOption.IGNORE_CASE)
    private val bitmapCache = ConcurrentHashMap<String, ImageBitmap>()

    private fun fnv1a32(input: String): UInt {
        var h = 0x811c9dc5u
        for (i in input.indices) {
            h = h xor input[i].code.toUInt()
            h *= 16777619u
        }
        return h
    }

    internal fun fnv1aHex(input: String): String =
        fnv1a32(input).toString(16).padStart(8, '0')

    fun normalizeSoraPresetId(id: String?): String {
        val clean = id?.trim().orEmpty()
        if (clean in PRESET_IDS) return clean
        return LEGACY_PRESET_REMAP[clean] ?: DEFAULT_SORA_PRESET_ID
    }

    fun assetPath(presetId: String, dark: Boolean): String =
        "bots/$presetId-${if (dark) "astra" else "aether"}.png"

    fun defaultPresetId(name: String, isHome: Boolean = false): String {
        if (isHome) return "02-cloud"
        val seed = name.trim().ifEmpty { "bot" }
        val idx = (fnv1a32(seed) % ALL.size.toUInt()).toInt()
        return ALL[idx].id
    }

    fun detectPresetId(avatar: String?): String? {
        val clean = avatar?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (clean.startsWith("preset:")) {
            val id = clean.removePrefix("preset:")
            if (id in PRESET_IDS) return id
            return LEGACY_PRESET_REMAP[id]
        }
        val match = FILE_OR_URL_REGEX.find(clean)
        if (match != null) {
            val rawId = match.groupValues[1].lowercase(Locale.ROOT)
            if (rawId in PRESET_IDS) return rawId
            return LEGACY_PRESET_REMAP[rawId]
        }
        if (clean.startsWith("data:image/png;base64,")) {
            return DATA_URL_HASH_TO_ID[fnv1aHex(clean)]
        }
        return null
    }

    fun loadAssetBytes(context: Context, presetId: String, dark: Boolean): ByteArray? =
        runCatching {
            context.applicationContext.assets.open(assetPath(presetId, dark)).use { it.readBytes() }
        }.getOrNull()

    fun loadAssetDataUrl(context: Context, presetId: String, dark: Boolean): String? {
        val bytes = loadAssetBytes(context, presetId, dark) ?: return null
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes)
    }

    fun loadAssetAndroidBitmap(context: Context, presetId: String, dark: Boolean): Bitmap? {
        val bytes = loadAssetBytes(context, presetId, dark) ?: return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    fun cachedImageBitmap(presetId: String, dark: Boolean): ImageBitmap? =
        bitmapCache["$presetId:${if (dark) "astra" else "aether"}"]

    suspend fun loadAssetImageBitmap(context: Context, presetId: String, dark: Boolean): ImageBitmap? {
        val key = "$presetId:${if (dark) "astra" else "aether"}"
        bitmapCache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            val decoded = loadAssetAndroidBitmap(context, presetId, dark)?.asImageBitmap()
            if (decoded != null) bitmapCache[key] = decoded
            decoded
        }
    }
}

@Composable
internal fun BotPresetAvatarGrid(
    selectedPresetId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    columns: Int = 8,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isZh = (configuration.locales.get(0) ?: Locale.getDefault()).language.equals("zh", ignoreCase = true)
    val rows = BotAvatarPresets.ALL.chunked(columns.coerceAtLeast(4))

    Column(modifier = modifier.fillMaxWidth()) {
        val headerText = title ?: stringResource(R.string.bot_avatar_presets)
        if (headerText.isNotBlank()) {
            Text(
                text = headerText,
                style = DdType.bodySmall,
                color = colors.inkTertiary,
            )
            Spacer(Modifier.height(8.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowPresets ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowPresets.forEach { preset ->
                        val isSelected = selectedPresetId == preset.id
                        val label = if (isZh) preset.labelZh else preset.labelEn
                        val img by produceState<ImageBitmap?>(
                            initialValue = remember(preset.id, colors.dark) {
                                BotAvatarPresets.cachedImageBitmap(preset.id, colors.dark)
                            },
                            preset.id,
                            colors.dark,
                        ) {
                            value = BotAvatarPresets.loadAssetImageBitmap(context, preset.id, colors.dark)
                        }
                        val thumbSize = if (columns >= 8) 34.dp else 40.dp
                        val thumbShape = squircleShape(thumbSize)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (columns >= 8) 44.dp else 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) colors.accentSoft else Color.Transparent)
                                .border(
                                    width = if (isSelected) 1.5.dp else 0.dp,
                                    color = if (isSelected) colors.accent else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .semantics {
                                    contentDescription = label
                                    selected = isSelected
                                }
                                .clickable(role = Role.Button) { onSelect(preset.id) }
                                .testTag("bot_avatar_preset_${preset.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (img != null) {
                                val imageMod = Modifier
                                    .size(thumbSize)
                                    .clip(thumbShape)
                                    .then(
                                        if (!colors.dark) {
                                            Modifier.border(0.5.dp, colors.hairline, thumbShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                Image(
                                    bitmap = img!!,
                                    contentDescription = null,
                                    modifier = imageMod,
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                    repeat((columns - rowPresets.size).coerceAtLeast(0)) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
