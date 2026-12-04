package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.runtime.ActiveRunSnapshot
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.SessionEngine
import io.github.sadami3066.sora.runtime.SessionHandle
import io.github.sadami3066.sora.runtime.SessionRuntimeEvent
import io.github.sadami3066.sora.runtime.SessionUsage
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.sdk.mcp.config.McpServerConfig
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope

object RemoteMirrorRegistry {
    private val ids = ConcurrentHashMap.newKeySet<String>()

    fun register(sessionId: String) {
        if (sessionId.isNotBlank()) ids.add(sessionId)
    }

    fun contains(sessionId: String): Boolean = ids.contains(sessionId)
}

object RemoteSessionRegistry {
    private val handles = ConcurrentHashMap<String, RemoteSessionHandle>()

    internal fun register(handle: RemoteSessionHandle) {
        handles[handle.sessionId] = handle
    }

    internal fun unregister(handle: RemoteSessionHandle) {
        handles.remove(handle.sessionId, handle)
    }

    fun isWatching(sessionId: String): Boolean = handles[sessionId]?.isWatching() == true

    fun isPassiveStreaming(sessionId: String): Boolean = handles[sessionId]?.isPassiveStreaming() == true

    fun activePassiveRun(sessionId: String): ActiveRunSnapshot? = handles[sessionId]?.activePassiveRun()

    suspend fun sendQueued(
        sessionId: String,
        text: String,
        images: List<ImagePart>,
        followUp: Boolean,
    ): Boolean = handles[sessionId]?.enqueuePassiveInput(text, images, followUp) == true

    fun abort(sessionId: String): Boolean {
        val handle = handles[sessionId] ?: return false
        if (!handle.isPassiveStreaming()) return false
        handle.abort()
        return true
    }

    fun updateUsage(sessionId: String, usage: SessionUsage?) {
        handles[sessionId]?.updateRemoteUsage(usage)
    }

    fun updateRemoteModel(
        sessionId: String,
        providerId: String?,
        modelId: String?,
        thinkingLevel: ThinkingLevel?,
        peerSessionId: String? = null,
    ) {
        handles[sessionId]?.updateRemoteModel(providerId, modelId, thinkingLevel, peerSessionId)
    }

    fun bindPeerSession(sessionId: String, peerSessionId: String) {
        handles[sessionId]?.bindPeerSession(peerSessionId)
    }

    fun peerSessionId(sessionId: String): String? = handles[sessionId]?.currentPeerSessionId()

    fun setPendingModel(
        sessionId: String,
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel?,
    ) {
        handles[sessionId]?.setPendingModel(providerId, modelId, thinkingLevel)
    }

    fun setPendingThinking(sessionId: String, thinkingLevel: ThinkingLevel) {
        handles[sessionId]?.setPendingThinking(thinkingLevel)
    }

    fun pendingModelSelection(sessionId: String): RemotePendingModelSelection? =
        handles[sessionId]?.pendingModelSelection()
}

class RemoteSessionEngine(
    workspace: File,
    agentDir: File,
    private val target: RemoteSessionTarget,
    private val transport: RemoteAgentTransport,
    private val scope: CoroutineScope? = null,
    private val questionCenter: QuestionCenter? = null,
    private val onPassiveRuntimeEvent: (suspend (SessionRuntimeEvent) -> Unit)? = null,
) : SessionEngine {
    private val cwd: File = workspace.absoluteFile

    private val agentDirectory: File = agentDir.absoluteFile

    override suspend fun create(file: String?, config: ModelConfig): SessionHandle {
        val cache = if (file.isNullOrBlank()) {
            RemoteSessionCache.create(cwd, agentDirectory)
        } else {
            RemoteSessionCache.openOrCreate(File(file), cwd)
        }
        RemoteMirrorRegistry.register(cache.sessionId)
        return RemoteSessionHandle(
            target = target,
            transport = transport,
            mirror = cache,
            injectedScope = scope,
            questionCenter = questionCenter,
            onPassiveRuntimeEvent = onPassiveRuntimeEvent,
        )
    }

    override suspend fun loadMcpServers(): Map<String, McpServerConfig> = emptyMap()
}
