package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.coding.session.SessionManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath

internal class RuntimeSessions(
    private val mutex: Mutex,
    private val handles: ConcurrentHashMap<String, RuntimeHandle>,
    private val directories: WorkspaceDirectory,
    private val archiveDirForBot: (String) -> File,
    private val botIdForSession: (String) -> String? = { null },
    private val botSessionFileFor: ((String) -> File)? = null,
    private val workspaceOrNull: (suspend (String) -> RuntimeWorkspace?)? = null,
    private val emitListChanged: suspend () -> Unit,
) {
    suspend fun archivedBotSessions(botId: String): List<ArchivedSessionSummary> = withContext(Dispatchers.IO) {
        val archiveDir = archiveDirForBot(botId)
        if (!archiveDir.isDirectory) return@withContext emptyList()
        archiveDir.listFiles { file -> file.isFile && file.name.endsWith(".jsonl") }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val digest = SessionJsonlHistoryOps.summarizeArchiveFile(file)
                val archiveId = file.name.removeSuffix(".jsonl")
                val parsedEpoch = archiveId.substringBefore('-').toLongOrNull()
                ArchivedSessionSummary(
                    archiveId = archiveId,
                    botId = botId,
                    archivedAt = parsedEpoch ?: file.lastModified(),
                    filePath = file.absolutePath,
                    messageCount = digest.messageCount,
                    preview = digest.preview,
                )
            }
    }

    suspend fun readArchivedHistory(botId: String, archiveId: String): List<AssistantMessage> = withContext(Dispatchers.IO) {
        val cleanId = archiveId.trim()
        require(cleanId.isNotEmpty() && !cleanId.contains('/') && !cleanId.contains('\\') && !cleanId.contains("..")) {
            "invalid archiveId: $archiveId"
        }
        val archiveDir = archiveDirForBot(botId)
        val file = File(archiveDir, "$cleanId.jsonl")
        if (!file.isFile) return@withContext emptyList()
        val entries = try {
            SessionManager.open(file.absolutePath.toPath(), FileSystem.SYSTEM).getBranch()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        HistoryMapper.mapEntries(entries, settleUnfinishedTools = true)
    }

    suspend fun setMemoryExcluded(id: String, excluded: Boolean) {
        directories.setMemoryExcluded(id, excluded)
        emitListChanged()
    }

    suspend fun isMemoryExcluded(id: String): Boolean = directories.isMemoryExcluded(id)

    suspend fun filePath(sessionId: String): String? {
        mutex.withLock { handles[sessionId]?.session?.sessionFile }?.let { return it }
        val botId = botIdForSession(sessionId) ?: AgentRuntime.parseBotSessionId(sessionId) ?: return null
        val file = botSessionFileFor?.invoke(botId) ?: return null
        return file.takeIf { it.isFile }?.absolutePath ?: file.absolutePath
    }

    suspend fun cwd(sessionId: String): String? {
        mutex.withLock { handles[sessionId]?.cwd }?.let { return it }
        val botId = botIdForSession(sessionId) ?: AgentRuntime.parseBotSessionId(sessionId) ?: return null
        return workspaceOrNull?.invoke(botId)?.cwd
    }
}
