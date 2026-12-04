package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteHistoryDto
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ConversationSummary
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

object RemoteSessionBrowser {
    private val lineJson = Json { ignoreUnknownKeys = true }
    private val workspaceLocks = ConcurrentHashMap<String, Mutex>()

    private fun workspaceLock(workspace: RuntimeWorkspace): Mutex =
        workspaceLocks.computeIfAbsent(workspace.id) { Mutex() }

    fun readPeerSessionId(file: File): String? {
        if (!file.isFile) return null
        return runCatching {
            var found: String? = null
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (!line.contains(RemoteSessionCache.CUSTOM_TYPE)) continue
                    val obj = runCatching { lineJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                    if ((obj["customType"] as? JsonPrimitive)?.contentOrNull != RemoteSessionCache.CUSTOM_TYPE) continue
                    val data = obj["data"] as? JsonObject ?: continue
                    val peer = (data["peerSessionId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    found = peer
                }
            }
            found
        }.getOrNull()
    }

    suspend fun ensureStubMirror(
        runtime: AgentRuntime,
        agentDir: File,
        workspace: RuntimeWorkspace,
        peerSessionId: String,
        title: String? = null,
        updatedAt: Long = System.currentTimeMillis(),
        pinned: Boolean = false,
        archived: Boolean = false,
    ): ConversationSummary = workspaceLock(workspace).withLock {
        val remote = workspace.remote ?: error("workspace is not remote")
        val opened = runtime.openBotSession(workspace.id)
        val filePath = opened.filePath ?: error("session cache file is unavailable")
        val existingFile = File(filePath)
        val existingPeer = readPeerSessionId(existingFile)
        if (existingPeer != peerSessionId) {
            runCatching { runtime.closeSessionWithoutMemory(opened.sessionId) }
            val cache = RemoteSessionCache.recreateInPlace(existingFile, opened.sessionId, File(workspace.cwd))
            try {
                cache.appendRemoteMapping(remote.deviceId, remote.botId, peerSessionId)
                title?.trim()?.takeIf { it.isNotEmpty() }?.let { cache.appendName(it) }
                cache.close()
            } catch (error: Exception) {
                runCatching { cache.close() }
                throw error
            }
        }
        ConversationSummary(
            id = opened.sessionId,
            title = title?.trim()?.takeIf { it.isNotEmpty() } ?: "New chat",
            updatedAt = updatedAt,
            filePath = existingFile.absolutePath,
            cwd = workspace.cwd,
            pinned = pinned,
            archived = archived,
        )
    }

    data class MaterializeInPlaceResult(
        val summary: ConversationSummary,
        val updated: Boolean,
    )

    suspend fun pruneStaleMirrors(
        runtime: AgentRuntime,
        workspace: RuntimeWorkspace,
        authoritativePeerSessionIds: Set<String>,
    ): List<String> = emptyList()

    suspend fun materializeHistoryInPlace(
        runtime: AgentRuntime,
        agentDir: File,
        workspace: RuntimeWorkspace,
        history: RemoteHistoryDto,
        existingSummary: ConversationSummary? = null,
    ): ConversationSummary =
        materializeHistoryInPlaceDetailed(runtime, agentDir, workspace, history, existingSummary).summary

    suspend fun materializeHistoryInPlaceDetailed(
        runtime: AgentRuntime,
        agentDir: File,
        workspace: RuntimeWorkspace,
        history: RemoteHistoryDto,
        existingSummary: ConversationSummary? = null,
    ): MaterializeInPlaceResult = workspaceLock(workspace).withLock {
        val remote = workspace.remote ?: error("workspace is not remote")
        val digest = computeDigest(history)
        val existing = existingSummary ?: run {
            val opened = runtime.openBotSession(workspace.id)
            ConversationSummary(
                id = opened.sessionId,
                title = history.title?.trim()?.takeIf { it.isNotEmpty() } ?: "New chat",
                updatedAt = System.currentTimeMillis(),
                filePath = opened.filePath.orEmpty(),
                cwd = opened.cwd,
            )
        }
        if (existing.filePath.isBlank()) {
            val created = checkNotNull(
                materializeHistoryLocked(
                    runtime = runtime,
                    agentDir = agentDir,
                    workspace = workspace,
                    history = history,
                    skipIfUnchanged = false,
                ),
            )
            return@withLock MaterializeInPlaceResult(created, updated = true)
        }
        val existingFile = File(existing.filePath)
        if (existingFile.isFile) {
            val existingCache = runCatching { RemoteSessionCache.open(existingFile) }.getOrNull()
            if (existingCache != null) {
                val (upToDate, preserveLocalTail) = try {
                    (existingCache.historyDigest == digest && existingCache.peerSessionId == history.sessionId) to
                        existingCache.hasUnconfirmedTailUserMessage()
                } finally {
                    runCatching { existingCache.close() }
                }
                if (upToDate || preserveLocalTail) {
                    syncRegistryFromHistory(existing.id, history)
                    return@withLock MaterializeInPlaceResult(existing, updated = false)
                }
            }
        }
        if (existing.id in runtime.busySessionIds.value || RemoteSessionRegistry.isPassiveStreaming(existing.id)) {
            return@withLock MaterializeInPlaceResult(existing, updated = false)
        }
        val closed = runCatching { runtime.closeSessionWithoutMemory(existing.id) }.isSuccess
        if (!closed) {
            return@withLock MaterializeInPlaceResult(existing, updated = false)
        }
        val cache = RemoteSessionCache.recreateInPlace(existingFile, existing.id, File(workspace.cwd))
        try {
            cache.hydrateRemoteHistory(remote.deviceId, remote.botId, history, digest)
            val title = history.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: cache.name()?.takeIf { it.isNotBlank() }
                ?: existing.title.ifBlank { "New chat" }
            cache.close()
            MaterializeInPlaceResult(
                summary = existing.copy(
                    title = title,
                    filePath = existingFile.absolutePath,
                    cwd = workspace.cwd,
                ),
                updated = true,
            )
        } catch (error: Exception) {
            runCatching { cache.close() }
            throw error
        }
    }

    suspend fun materializeHistory(
        runtime: AgentRuntime,
        agentDir: File,
        workspace: RuntimeWorkspace,
        history: RemoteHistoryDto,
        skipIfUnchanged: Boolean = false,
    ): ConversationSummary? = workspaceLock(workspace).withLock {
        materializeHistoryLocked(runtime, agentDir, workspace, history, skipIfUnchanged)
    }

    private suspend fun materializeHistoryLocked(
        runtime: AgentRuntime,
        agentDir: File,
        workspace: RuntimeWorkspace,
        history: RemoteHistoryDto,
        skipIfUnchanged: Boolean,
    ): ConversationSummary? {
        val remote = workspace.remote ?: error("workspace is not remote")
        val digest = computeDigest(history)
        val opened = runtime.openBotSession(workspace.id)
        val filePath = opened.filePath ?: error("session cache file is unavailable")
        val sessionFile = File(filePath)
        if (sessionFile.isFile) {
            val existingCache = runCatching { RemoteSessionCache.open(sessionFile) }.getOrNull()
            if (existingCache != null) {
                val (upToDate, preserveLocalTail, existingName) = try {
                    Triple(
                        existingCache.historyDigest == digest && existingCache.peerSessionId == history.sessionId,
                        existingCache.hasUnconfirmedTailUserMessage(),
                        existingCache.name(),
                    )
                } finally {
                    runCatching { existingCache.close() }
                }
                if (upToDate || preserveLocalTail) {
                    syncRegistryFromHistory(opened.sessionId, history)
                    return if (skipIfUnchanged) null else ConversationSummary(
                        id = opened.sessionId,
                        title = history.title?.trim()?.takeIf { it.isNotEmpty() }
                            ?: existingName?.takeIf { it.isNotBlank() }
                            ?: "New chat",
                        updatedAt = System.currentTimeMillis(),
                        filePath = filePath,
                        cwd = workspace.cwd,
                    )
                }
            }
        }
        if (opened.sessionId in runtime.busySessionIds.value || RemoteSessionRegistry.isPassiveStreaming(opened.sessionId)) {
            return null
        }
        runCatching { runtime.closeSessionWithoutMemory(opened.sessionId) }
        val cache = RemoteSessionCache.recreateInPlace(sessionFile, opened.sessionId, File(workspace.cwd))
        try {
            cache.hydrateRemoteHistory(remote.deviceId, remote.botId, history, digest)
            val title = history.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: cache.name()?.takeIf { it.isNotBlank() }
                ?: "New chat"
            cache.close()
            return ConversationSummary(
                id = opened.sessionId,
                title = title,
                updatedAt = System.currentTimeMillis(),
                filePath = filePath,
                cwd = workspace.cwd,
            )
        } catch (error: Exception) {
            runCatching { cache.close() }
            throw error
        }
    }

    suspend fun findMirrorByPeerSession(
        summaries: List<ConversationSummary>,
        peerSessionId: String,
    ): ConversationSummary? {
        val encodedId = JsonPrimitive(peerSessionId).toString()
        val needle = "\"peerSessionId\":$encodedId"
        for (summary in summaries) {
            val file = File(summary.filePath)
            if (!file.isFile) continue
            val candidate = runCatching {
                file.bufferedReader().useLines { lines ->
                    lines.any { it.contains(needle) }
                }
            }.getOrDefault(false)
            if (!candidate) continue
            val cache = runCatching { RemoteSessionCache.open(file) }.getOrNull() ?: continue
            val matched = try {
                cache.peerSessionId == peerSessionId
            } finally {
                runCatching { cache.close() }
            }
            if (matched) return summary
        }
        return null
    }

    private fun computeDigest(history: RemoteHistoryDto): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(history.sessionId.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update((history.title ?: "").toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(history.busy.toString().toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update((history.seq?.toString() ?: "").toByteArray(Charsets.UTF_8))
        digest.update(0)
        for (item in history.messages) {
            digest.update(item.toString().toByteArray(Charsets.UTF_8))
            digest.update('\n'.code.toByte())
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun syncRegistryFromHistory(sessionId: String, history: RemoteHistoryDto) {
        RemoteSessionRegistry.updateUsage(sessionId, history.usage)
        val thinking = history.thinkingLevel?.let { raw ->
            val clean = raw.trim()
            if (clean.equals("minimal", ignoreCase = true)) {
                io.github.sadami3066.sora.runtime.ThinkingLevel.LOW
            } else {
                io.github.sadami3066.sora.runtime.ThinkingLevel.entries.firstOrNull {
                    it.name.equals(clean, ignoreCase = true)
                }
            }
        }
        RemoteSessionRegistry.updateRemoteModel(
            sessionId = sessionId,
            providerId = history.providerId,
            modelId = history.modelId,
            thinkingLevel = thinking,
            peerSessionId = history.sessionId,
        )
    }
}
