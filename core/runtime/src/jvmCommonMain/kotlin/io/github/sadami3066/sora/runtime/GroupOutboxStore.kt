package io.github.sadami3066.sora.runtime

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray

@Serializable
enum class GroupOutboxOpKind {
    CREATE_GROUP,
    UPDATE_GROUP,
    DELETE_GROUP,
    INVITE_MEMBERS,
    KICK_MEMBER,
    CREATE_MESSAGE,
    UPSERT_REPLY,
}

@Serializable
data class GroupOutboxOp(
    val clientOpId: String = "op_${UUID.randomUUID().toString().replace("-", "").take(16)}",
    val kind: GroupOutboxOpKind,
    val groupId: String,
    val messageId: String? = null,
    val botRef: String? = null,
    val name: String? = null,
    val projectBrief: String? = null,
    val workingDir: GroupWorkingDir? = null,
    val clearWorkingDir: Boolean = false,
    val memberBotRefs: List<String> = emptyList(),
    val enabledInSuper: Boolean? = null,
    val targetBotRef: String? = null,
    val messageJson: String? = null,
    val replyJson: String? = null,
    val attempt: Int = 1,
    val revision: Long = 0L,
    val createdAt: Long = 0L,
    val retryCount: Int = 0,
)

/**
 * Durable FIFO outbox for offline Group structural mutations, messages, and reply updates.
 * Replay order is preserved; reply syncs for the same (groupId, messageId, botRef) coalesce
 * to the highest monotonic (attempt, revision).
 */
class GroupOutboxStore(
    private val rootDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val outboxFile: File = File(rootDir, "outbox.json")
    private var cache: MutableList<GroupOutboxOp>? = null

    suspend fun list(): List<GroupOutboxOp> = mutex.withLock {
        readLocked().toList()
    }

    suspend fun enqueue(op: GroupOutboxOp): GroupOutboxOp = mutex.withLock {
        val list = readLocked()
        if (list.any { it.clientOpId == op.clientOpId }) return@withLock op
        val stored = if (op.createdAt > 0L) op else op.copy(createdAt = clock())
        list += stored
        writeLocked(list)
        stored
    }

    suspend fun coalesceReply(reply: GroupReply): GroupOutboxOp = mutex.withLock {
        val list = readLocked()
        val encoded = GroupStore.encodeReply(reply).toString()
        val idx = list.indexOfFirst {
            it.kind == GroupOutboxOpKind.UPSERT_REPLY &&
                it.groupId == reply.groupId &&
                it.messageId == reply.messageId &&
                it.botRef == reply.botRef
        }
        val op = GroupOutboxOp(
            kind = GroupOutboxOpKind.UPSERT_REPLY,
            groupId = reply.groupId,
            messageId = reply.messageId,
            botRef = reply.botRef,
            replyJson = encoded,
            attempt = reply.attempt,
            revision = reply.revision,
            createdAt = clock(),
        )
        if (idx >= 0) {
            val prev = list[idx]
            if (prev.attempt > reply.attempt || (prev.attempt == reply.attempt && prev.revision > reply.revision)) {
                return@withLock prev
            }
            val merged = prev.copy(
                replyJson = encoded,
                attempt = reply.attempt,
                revision = reply.revision,
            )
            list[idx] = merged
            writeLocked(list)
            return@withLock merged
        }
        list += op
        writeLocked(list)
        op
    }

    suspend fun remove(clientOpId: String): Boolean = mutex.withLock {
        val list = readLocked()
        val removed = list.removeAll { it.clientOpId == clientOpId }
        if (removed) writeLocked(list)
        removed
    }

    suspend fun incrementRetry(clientOpId: String) = mutex.withLock {
        val list = readLocked()
        val idx = list.indexOfFirst { it.clientOpId == clientOpId }
        if (idx >= 0) {
            list[idx] = list[idx].copy(retryCount = list[idx].retryCount + 1)
            writeLocked(list)
        }
    }

    suspend fun removeAllForGroup(groupId: String) = mutex.withLock {
        val list = readLocked()
        val removed = list.removeAll { it.groupId == groupId }
        if (removed) writeLocked(list)
    }

    fun decodeMessage(op: GroupOutboxOp): GroupMessage? {
        val raw = op.messageJson ?: return null
        val obj = runCatching { JSON.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        return GroupStore.decodeMessage(obj)
    }

    fun decodeReply(op: GroupOutboxOp): GroupReply? {
        val raw = op.replyJson ?: return null
        val obj = runCatching { JSON.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        return GroupStore.decodeReply(obj)
    }

    private fun readLocked(): MutableList<GroupOutboxOp> {
        cache?.let { return it }
        if (!outboxFile.isFile) {
            return mutableListOf<GroupOutboxOp>().also { cache = it }
        }
        val raw = runCatching { outboxFile.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        val parsed = runCatching {
            val arr = JSON.parseToJsonElement(raw) as? JsonArray ?: return@runCatching null
            arr.mapNotNull { el: JsonElement ->
                runCatching { JSON.decodeFromJsonElement(GroupOutboxOp.serializer(), el) }.getOrNull()
            }.toMutableList()
        }.getOrNull()
        if (parsed == null) {
            runCatching {
                val backup = File(outboxFile.parentFile, "${outboxFile.name}.corrupt.${clock()}")
                Files.move(outboxFile.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return mutableListOf<GroupOutboxOp>().also { cache = it }
        }
        cache = parsed
        return parsed
    }

    private fun writeLocked(list: MutableList<GroupOutboxOp>) {
        cache = list
        val arr = buildJsonArray {
            for (op in list) {
                add(JSON.encodeToJsonElement(GroupOutboxOp.serializer(), op))
            }
        }
        outboxFile.parentFile?.mkdirs()
        val tmp = File(outboxFile.parentFile, "${outboxFile.name}.${UUID.randomUUID().toString().take(8)}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        try {
            Files.move(
                tmp.toPath(),
                outboxFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), outboxFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
