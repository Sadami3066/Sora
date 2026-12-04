package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteHistoryDto
import io.github.sadami3066.sora.runtime.AtomicFileIo
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.sdk.agent.AgentMessage
import io.github.sadami3066.sora.sdk.agent.asAgentMessage
import io.github.sadami3066.sora.sdk.ai.AssistantMessage
import io.github.sadami3066.sora.sdk.ai.BlockContent
import io.github.sadami3066.sora.sdk.ai.Content
import io.github.sadami3066.sora.sdk.ai.ImageContent
import io.github.sadami3066.sora.sdk.ai.PlainTextContent
import io.github.sadami3066.sora.sdk.ai.StopReason
import io.github.sadami3066.sora.sdk.ai.TextContent
import io.github.sadami3066.sora.sdk.ai.ThinkingContent
import io.github.sadami3066.sora.sdk.ai.ToolCall
import io.github.sadami3066.sora.sdk.ai.ToolResultMessage
import io.github.sadami3066.sora.sdk.ai.Usage
import io.github.sadami3066.sora.sdk.ai.UserMessage
import io.github.sadami3066.sora.sdk.coding.paths.AgentPaths
import io.github.sadami3066.sora.sdk.coding.session.CustomEntry
import io.github.sadami3066.sora.sdk.coding.session.SessionEntry
import io.github.sadami3066.sora.sdk.coding.session.SessionHeader
import io.github.sadami3066.sora.sdk.coding.session.SessionManager
import io.github.sadami3066.sora.sdk.coding.session.SessionMessageEntry
import io.github.sadami3066.sora.sdk.coding.session.SessionStats
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * Lightweight read-only offline cache for a remote peer session stored locally
 * so conversation history remains browsable when the peer device is offline.
 */
class RemoteSessionCache internal constructor(
    private var manager: SessionManager,
) {
    val sessionId: String get() = manager.sessionId

    val sessionFile: String? get() = manager.sessionFile?.toString()

    var peerSessionId: String? = null
        private set

    var historyDigest: String? = null
        private set

    var historySeq: Long? = null
        private set

    var remoteProviderId: String? = null
        private set

    var remoteModelId: String? = null
        private set

    var remoteThinkingLevel: String? = null
        private set

    init {
        val mapping = manager.getEntries().asReversed()
            .filterIsInstance<CustomEntry>()
            .firstOrNull { it.customType == CUSTOM_TYPE }
        val data = mapping?.data as? JsonObject
        peerSessionId = (data?.get("peerSessionId") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        historyDigest = (data?.get("historyDigest") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        historySeq = (data?.get("historySeq") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        remoteProviderId = (data?.get("providerId") as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() && !it.equals("remote", ignoreCase = true) }
        remoteModelId = (data?.get("modelId") as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() && !it.equals("remote", ignoreCase = true) }
        remoteThinkingLevel = (data?.get("thinkingLevel") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    fun hasUnconfirmedTailUserMessage(): Boolean {
        val lastMessage = manager.getBranch()
            .filterIsInstance<SessionMessageEntry>()
            .lastOrNull()
            ?.message
            ?.asAgentMessage()
            ?: return false
        return lastMessage.role == "user"
    }

    suspend fun appendUserMessage(text: String, images: List<ImagePart> = emptyList()) {
        val content = if (images.isEmpty()) {
            PlainTextContent(text)
        } else {
            BlockContent(
                buildList<Content> {
                    if (text.isNotEmpty()) add(TextContent(text))
                    images.forEach { image -> add(ImageContent(image.data, image.mimeType)) }
                },
            )
        }
        manager.appendMessage(UserMessage(content = content, timestamp = System.currentTimeMillis()))
    }

    suspend fun hydrateRemoteHistory(
        deviceId: String,
        botId: String,
        history: RemoteHistoryDto,
        digest: String? = null,
    ) {
        appendRemoteMapping(
            deviceId = deviceId,
            botId = botId,
            peerSessionId = history.sessionId,
            historyDigest = digest,
            historySeq = history.seq,
            providerId = history.providerId,
            modelId = history.modelId,
            thinkingLevel = history.thinkingLevel,
        )
        historySeq = history.seq
        history.title?.trim()?.takeIf { it.isNotBlank() }?.let { appendName(it) }
        for (item in history.messages) {
            appendHistoryItem(botId, item)
        }
    }

    suspend fun replaceWithRemoteHistory(
        deviceId: String,
        botId: String,
        history: RemoteHistoryDto,
        digest: String? = null,
    ): Boolean {
        val filePath = manager.sessionFile?.toString() ?: return false
        val file = File(filePath)
        val header = manager.getHeader()
        val cwd = File(header.cwd)
        val currentId = manager.sessionId
        manager.close()
        val fs = FileSystem.SYSTEM
        val path = file.absolutePath.toPath()
        fs.createDirectories(checkNotNull(path.parent))
        val freshHeader = SessionHeader(
            version = 3,
            id = currentId,
            timestamp = java.time.Instant.now().toString(),
            cwd = cwd.absolutePath,
        )
        AtomicFileIo.writeTextAtomicallySync(
            file,
            sessionHeaderJson.encodeToString(SessionHeader.serializer(), freshHeader) + "\n",
        )
        manager = SessionManager.open(path, fs)
        hydrateRemoteHistory(deviceId, botId, history, digest)
        return true
    }

    private suspend fun appendHistoryItem(botId: String, item: JsonObject) {
        val role = item.str("role") ?: return
        val timestamp = (item["timestamp"] as? JsonPrimitive)?.longOrNull ?: 0L
        when (role) {
            "user" -> {
                val blocks = parseContentBlocks(item["content"])
                val textOnly = blocks.isNotEmpty() && blocks.all { it is TextContent }
                val messageContent = when {
                    blocks.isEmpty() -> {
                        val rawText = (item["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (rawText.isEmpty()) return
                        PlainTextContent(rawText)
                    }

                    textOnly -> PlainTextContent(blocks.filterIsInstance<TextContent>().joinToString("") { it.text })
                    else -> BlockContent(blocks)
                }
                manager.appendMessage(UserMessage(content = messageContent, timestamp = timestamp))
            }

            "assistant" -> {
                val blocks = parseContentBlocks(item["content"])
                val errorMessage = item.str("errorMessage")
                if (blocks.isEmpty() && errorMessage == null) return
                val hasTools = blocks.any { it is ToolCall }
                val itemProvider = item.str("provider")
                    ?.takeIf { !it.equals(RemoteTurnState.REMOTE_PROVIDER, ignoreCase = true) }
                    ?: RemoteTurnState.REMOTE_PROVIDER
                val itemModel = item.str("model")
                    ?.takeIf { !it.equals("remote", ignoreCase = true) }
                    ?: botId
                manager.appendMessage(
                    AssistantMessage(
                        content = blocks,
                        api = "",
                        provider = itemProvider,
                        model = itemModel,
                        usage = Usage.empty(),
                        stopReason = when {
                            errorMessage != null -> StopReason.Error
                            hasTools -> StopReason.ToolUse
                            else -> StopReason.Stop
                        },
                        errorMessage = errorMessage,
                        timestamp = timestamp,
                    ),
                )
            }

            "toolResult" -> {
                val toolCallId = item.str("toolCallId") ?: item.str("callId").orEmpty()
                val toolName = item.str("toolName") ?: item.str("name").orEmpty()
                val isError = (item["isError"] as? JsonPrimitive)?.booleanOrNull ?: false
                val blocks = parseContentBlocks(item["content"]).ifEmpty {
                    listOf(TextContent((item["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()))
                }
                manager.appendMessage(
                    ToolResultMessage(
                        toolCallId = toolCallId,
                        toolName = toolName,
                        content = blocks,
                        details = item["details"]?.takeUnless { it is JsonNull },
                        isError = isError,
                        timestamp = timestamp,
                    ),
                )
            }

            "custom" -> {
                val customType = item.str("customType") ?: return
                val text = item.str("text").orEmpty()
                val payload = item.str("payload")
                val display = (item["display"] as? JsonPrimitive)?.booleanOrNull ?: true
                appendCustomMessage(customType, text, payload, display)
            }
        }
    }

    private fun parseContentBlocks(element: kotlinx.serialization.json.JsonElement?): MutableList<Content> {
        val out = mutableListOf<Content>()
        if (element is JsonPrimitive) {
            element.contentOrNull?.takeIf { it.isNotEmpty() }?.let { out += TextContent(it) }
            return out
        }
        val array = element as? JsonArray ?: return out
        for (rawBlock in array) {
            val block = rawBlock as? JsonObject ?: continue
            when (block.str("type")) {
                "thinking" -> {
                    val thinking = block.str("thinking") ?: block.str("text").orEmpty()
                    if (thinking.isNotEmpty()) out += ThinkingContent(thinking)
                }

                "text" -> {
                    val text = block.str("text").orEmpty()
                    if (text.isNotEmpty()) out += TextContent(text)
                }

                "image" -> {
                    val data = block.str("data")
                    val mimeType = block.str("mimeType")?.lowercase()
                    if (!data.isNullOrEmpty() &&
                        mimeType in ALLOWED_IMAGE_MIMES &&
                        data.length <= MAX_MIRROR_IMAGE_CHARS
                    ) {
                        out += ImageContent(data = data, mimeType = mimeType!!)
                    }
                }

                "toolCall", "tool_call" -> {
                    val id = block.str("id") ?: block.str("callId") ?: ""
                    val name = block.str("name") ?: ""
                    val args = block["arguments"] as? JsonObject
                        ?: block["args"] as? JsonObject
                        ?: JsonObject(emptyMap())
                    if (id.isNotEmpty() || name.isNotEmpty()) {
                        out += ToolCall(id = id, name = name, arguments = args)
                    }
                }
            }
        }
        return out
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    suspend fun appendAssistantMessage(message: AssistantMessage) {
        manager.appendMessage(message)
    }

    suspend fun appendToolResult(message: ToolResultMessage) {
        manager.appendMessage(message)
    }

    suspend fun appendRemoteMapping(
        deviceId: String,
        botId: String,
        peerSessionId: String,
        historyDigest: String? = null,
        historySeq: Long? = null,
        providerId: String? = null,
        modelId: String? = null,
        thinkingLevel: String? = null,
    ) {
        val nextProvider = providerId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("remote", ignoreCase = true) }
            ?: this.remoteProviderId
        val nextModel = modelId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("remote", ignoreCase = true) }
            ?: this.remoteModelId
        val nextThinking = thinkingLevel?.trim()?.takeIf { it.isNotEmpty() } ?: this.remoteThinkingLevel
        val nextDigest = historyDigest ?: this.historyDigest
        val nextSeq = historySeq ?: this.historySeq
        manager.appendCustomEntry(
            CUSTOM_TYPE,
            buildJsonObject {
                put("deviceId", deviceId)
                put("botId", botId)
                put("peerSessionId", peerSessionId)
                nextDigest?.let { put("historyDigest", it) }
                nextSeq?.let { put("historySeq", it) }
                nextProvider?.let { put("providerId", it) }
                nextModel?.let { put("modelId", it) }
                nextThinking?.let { put("thinkingLevel", it) }
            },
        )
        this.peerSessionId = peerSessionId
        if (historyDigest != null) this.historyDigest = historyDigest
        if (historySeq != null) this.historySeq = historySeq
        if (nextProvider != null) this.remoteProviderId = nextProvider
        if (nextModel != null) this.remoteModelId = nextModel
        if (nextThinking != null) this.remoteThinkingLevel = nextThinking
    }

    suspend fun appendRemoteModel(
        deviceId: String,
        botId: String,
        providerId: String?,
        modelId: String?,
        thinkingLevel: String?,
    ) {
        val nextProvider = providerId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("remote", ignoreCase = true) }
            ?: this.remoteProviderId
        val nextModel = modelId?.trim()?.takeIf { it.isNotEmpty() && !it.equals("remote", ignoreCase = true) }
            ?: this.remoteModelId
        val nextThinking = thinkingLevel?.trim()?.takeIf { it.isNotEmpty() } ?: this.remoteThinkingLevel
        manager.appendCustomEntry(
            CUSTOM_TYPE,
            buildJsonObject {
                put("deviceId", deviceId)
                put("botId", botId)
                peerSessionId?.let { put("peerSessionId", it) }
                historyDigest?.let { put("historyDigest", it) }
                historySeq?.let { put("historySeq", it) }
                nextProvider?.let { put("providerId", it) }
                nextModel?.let { put("modelId", it) }
                nextThinking?.let { put("thinkingLevel", it) }
            },
        )
        this.remoteProviderId = nextProvider
        this.remoteModelId = nextModel
        this.remoteThinkingLevel = nextThinking
    }

    suspend fun clearRemoteMapping(deviceId: String, botId: String) {
        manager.appendCustomEntry(
            CUSTOM_TYPE,
            buildJsonObject {
                put("deviceId", deviceId)
                put("botId", botId)
                put("peerSessionId", JsonNull)
            },
        )
        peerSessionId = null
        historyDigest = null
        historySeq = null
        remoteProviderId = null
        remoteModelId = null
        remoteThinkingLevel = null
    }

    suspend fun appendName(name: String) {
        manager.appendSessionInfo(name)
    }

    suspend fun appendCustomMessage(customType: String, text: String, payloadJson: String?, display: Boolean) {
        val details = payloadJson?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
        manager.appendCustomMessageEntry(customType, PlainTextContent(text), display, details)
    }

    suspend fun appendCustomEntry(customType: String, dataJson: String) {
        val data = runCatching { Json.parseToJsonElement(dataJson) }.getOrNull()
        manager.appendCustomEntry(customType, data)
    }

    fun messages(): List<AgentMessage> = manager.getBranch()
        .filterIsInstance<SessionMessageEntry>()
        .map { entry -> entry.message.asAgentMessage() }

    fun entries(): List<SessionEntry> = manager.getBranch()

    fun name(): String? = manager.getSessionName()

    fun stats(): SessionStats = manager.getSessionStats()

    suspend fun close() {
        manager.close()
    }

    companion object {
        internal const val CUSTOM_TYPE = "sora.remote"
        private const val MAX_MIRROR_IMAGE_CHARS = 8_000_000
        private val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
        private val sessionHeaderJson = Json { encodeDefaults = true }
        private val lineJson = Json { ignoreUnknownKeys = true }

        fun isCacheFile(file: File): Boolean {
            if (!file.isFile) return false
            return runCatching {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.any { line ->
                        if (!line.contains(CUSTOM_TYPE)) return@any false
                        val obj = runCatching { lineJson.parseToJsonElement(line).jsonObject }.getOrNull()
                            ?: return@any false
                        (obj["customType"] as? JsonPrimitive)?.contentOrNull == CUSTOM_TYPE
                    }
                }
            }.getOrDefault(false)
        }

        suspend fun create(
            cwd: File,
            agentDir: File,
            persistEmpty: Boolean = false,
        ): RemoteSessionCache {
            val paths = AgentPaths(cwd.absolutePath.toPath(), agentDir.absolutePath.toPath())
            val fs = FileSystem.SYSTEM
            val manager = SessionManager.create(paths, fs)
            if (!persistEmpty) return RemoteSessionCache(manager)

            val file = checkNotNull(manager.sessionFile)
            fs.createDirectories(checkNotNull(file.parent))
            fs.write(file, mustCreate = true) {
                writeUtf8(sessionHeaderJson.encodeToString(SessionHeader.serializer(), manager.getHeader()))
                writeByte('\n'.code)
            }
            manager.close()
            return RemoteSessionCache(SessionManager.open(file, fs))
        }

        suspend fun open(file: File): RemoteSessionCache =
            RemoteSessionCache(SessionManager.open(file.absolutePath.toPath(), FileSystem.SYSTEM))

        suspend fun openOrCreate(file: File, cwd: File): RemoteSessionCache {
            if (file.isFile && file.length() > 0L) {
                val opened = runCatching { open(file) }.getOrNull()
                if (opened != null) return opened
            }
            return recreateInPlace(file, java.util.UUID.randomUUID().toString(), cwd)
        }

        suspend fun recreateInPlace(
            file: File,
            sessionId: String,
            cwd: File,
        ): RemoteSessionCache {
            val fs = FileSystem.SYSTEM
            val path = file.absolutePath.toPath()
            fs.createDirectories(checkNotNull(path.parent))
            val header = SessionHeader(
                version = 3,
                id = sessionId,
                timestamp = java.time.Instant.now().toString(),
                cwd = cwd.absolutePath,
            )
            AtomicFileIo.writeTextAtomicallySync(
                file,
                sessionHeaderJson.encodeToString(SessionHeader.serializer(), header) + "\n",
            )
            return RemoteSessionCache(SessionManager.open(path, fs))
        }
    }
}
