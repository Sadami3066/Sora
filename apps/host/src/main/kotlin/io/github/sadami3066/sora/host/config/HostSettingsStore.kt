package io.github.sadami3066.sora.host.config

import io.github.sadami3066.sora.host.brand.AppBrand
import io.github.sadami3066.sora.runtime.AtomicFileIo
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.ModelSettings
import io.github.sadami3066.sora.runtime.ProviderCatalog
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.SuperRuntimeSettings
import io.github.sadami3066.sora.runtime.ThinkingLevel
import java.io.File
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class HostSuperSettings(
    val stallTimeoutMinutes: Int = 10,
    val questionTimeoutMinutes: Int = 3,
    val coalesceWindowMs: Long = 1_500L,
    val receiptMaxChars: Int = 1_500,
) {
    fun toRuntime(): SuperRuntimeSettings = SuperRuntimeSettings(
        stallTimeoutMs = stallTimeoutMinutes * 60_000L,
        questionTimeoutMs = questionTimeoutMinutes * 60_000L,
        coalesceWindowMs = coalesceWindowMs,
        receiptMaxChars = receiptMaxChars,
    ).normalized()
}

@Serializable
data class HostSettings(
    val `$schema`: String = AppBrand.SETTINGS_SCHEMA_URL,
    val deviceName: String = defaultDeviceName(),
    val defaultProvider: String = ProviderCatalog.DEFAULT_PROVIDER_ID,
    val defaultModel: String = ProviderCatalog.DEFAULT_MODEL_ID,
    val defaultThinkingLevel: String = ThinkingLevel.OFF.name,
    val compactionTriggerPercent: Int = 75,
    val servePort: Int = 0,
    val language: String = "system",
    val sendKey: String = "enter",
    val sendWhileRunning: String = "steer",
    val chatFontScale: Int = 100,
    val processDetail: String = "detailed",
    val autoRetry: Boolean = true,
    val backgroundJobWake: Boolean = true,
    val userNickname: String = "",
    val userAvatar: String = "",
    val userProfileUpdatedAt: Long = 0L,
    val customSystemInstruction: String = "",
    val superMode: HostSuperSettings = HostSuperSettings(),
    val disabledExtensions: List<String> = emptyList(),
) {
    fun toModelConfig(): ModelConfig = ModelConfig(
        providerId = defaultProvider.trim().ifEmpty { ProviderCatalog.DEFAULT_PROVIDER_ID },
        modelId = defaultModel.trim().ifEmpty { ProviderCatalog.DEFAULT_MODEL_ID },
        thinkingLevel = ThinkingLevel.entries.firstOrNull {
            it.name.equals(defaultThinkingLevel.trim(), ignoreCase = true)
        } ?: ThinkingLevel.OFF,
    )

    companion object {
        fun defaultDeviceName(): String =
            runCatching { InetAddress.getLocalHost().hostName }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("localhost", ignoreCase = true) }
                ?: run {
                    val os = System.getProperty("os.name").orEmpty().lowercase()
                    when {
                        "mac" in os || "darwin" in os -> "macOS Host"
                        "win" in os -> "Windows Host"
                        else -> "Linux Host"
                    }
                }
    }
}

class HostSettingsStore(
    private val file: File,
) : ModelSettings {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
    private val mutex = Mutex()
    private val state = MutableStateFlow(readFromDisk())

    val settings: StateFlow<HostSettings> = state.asStateFlow()

    override val config: Flow<ModelConfig> = state
        .map { it.toModelConfig() }
        .distinctUntilChanged()

    fun current(): HostSettings = state.value

    override suspend fun read(): ModelConfig = state.value.toModelConfig()

    override suspend fun save(config: ModelConfig) {
        update { current ->
            current.copy(
                defaultProvider = config.providerId,
                defaultModel = config.modelId,
                defaultThinkingLevel = config.thinkingLevel.name,
            )
        }
    }

    suspend fun update(transform: (HostSettings) -> HostSettings): HostSettings = withContext(Dispatchers.IO) {
        mutex.withLock {
            val next = normalize(transform(state.value))
            writeToDisk(next)
            state.value = next
            next
        }
    }

    suspend fun ensureInitialized() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!file.isFile) {
                    val initial = normalize(state.value)
                    writeToDisk(initial)
                    state.value = initial
                }
            }
        }
    }

    suspend fun reload(): HostSettings = withContext(Dispatchers.IO) {
        mutex.withLock {
            val reloaded = readFromDisk()
            state.value = reloaded
            reloaded
        }
    }

    private fun readFromDisk(): HostSettings {
        if (!file.isFile) return HostSettings()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (raw.isBlank()) return HostSettings()
        return runCatching {
            normalize(json.decodeFromString(HostSettings.serializer(), raw))
        }.getOrDefault(HostSettings())
    }

    private fun normalize(value: HostSettings): HostSettings = value.copy(
        `$schema` = value.`$schema`.ifBlank { AppBrand.SETTINGS_SCHEMA_URL },
        deviceName = value.deviceName.trim().ifEmpty { HostSettings.defaultDeviceName() },
        defaultProvider = value.defaultProvider.trim().ifEmpty { ProviderCatalog.DEFAULT_PROVIDER_ID },
        defaultModel = value.defaultModel.trim().ifEmpty { ProviderCatalog.DEFAULT_MODEL_ID },
        defaultThinkingLevel = (ThinkingLevel.entries.firstOrNull {
            it.name.equals(value.defaultThinkingLevel.trim(), ignoreCase = true)
        } ?: ThinkingLevel.OFF).name,
        compactionTriggerPercent = value.compactionTriggerPercent.coerceIn(50, 95),
        servePort = value.servePort.coerceIn(0, 65535),
        language = when (value.language.trim().lowercase()) {
            "zh", "zh-cn", "zh_cn" -> "zh-CN"
            "en", "en-us", "en_us" -> "en"
            else -> "system"
        },
        sendKey = if (value.sendKey.trim().equals("mod_enter", ignoreCase = true)) "mod_enter" else "enter",
        sendWhileRunning = if (value.sendWhileRunning.trim().equals("queue", ignoreCase = true)) "queue" else "steer",
        chatFontScale = value.chatFontScale.coerceIn(85, 140),
        processDetail = if (value.processDetail.trim().equals("compact", ignoreCase = true)) "compact" else "detailed",
        userNickname = value.userNickname.trim().take(64),
        userAvatar = value.userAvatar.trim().take(262_144),
        userProfileUpdatedAt = value.userProfileUpdatedAt.coerceAtLeast(0L),
        customSystemInstruction = value.customSystemInstruction.trim().take(4_000),
        disabledExtensions = value.disabledExtensions.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    )

    private fun writeToDisk(value: HostSettings) {
        AtomicFileIo.writeTextAtomicallySync(
            file,
            json.encodeToString(HostSettings.serializer(), value) + "\n",
        )
    }
}
