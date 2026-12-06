package io.github.sadami3066.sora.runtime

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

class GroupStore(
    private val rootDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val storageDir: File
        get() = rootDir

    private val mutex = Mutex()
    private val groupsFile: File = File(rootDir, "groups.json")
    private val feedCache = HashMap<String, MutableList<GroupMessage>>()

    suspend fun listGroups(): List<ProjectGroup> = mutex.withLock {
        readGroupsLocked()
    }

    suspend fun getGroup(id: String): ProjectGroup? = mutex.withLock {
        readGroupsLocked().firstOrNull { it.id == id }
    }

    suspend fun replaceGroups(groups: List<ProjectGroup>) = mutex.withLock {
        writeGroupsLocked(groups)
    }

    suspend fun clearAll() = mutex.withLock {
        feedCache.clear()
        if (groupsFile.exists()) {
            runCatching { groupsFile.delete() }
        }
        rootDir.listFiles().orEmpty().forEach { child ->
            if (child.isDirectory && (GROUP_ID_REGEX.matches(child.name) || child.name == "pending_notices")) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    suspend fun createGroup(
        id: String? = null,
        name: String,
        projectBrief: String = "",
        workingDir: GroupWorkingDir? = null,
        memberBotRefs: List<String> = emptyList(),
        enabledInSuper: Boolean = true,
    ): ProjectGroup = mutex.withLock {
        val cleanName = name.trim().take(64)
        require(cleanName.isNotEmpty()) { "Group name is required" }
        val rawId = id?.trim().orEmpty()
        if (rawId.isNotEmpty()) {
            require(GROUP_ID_REGEX.matches(rawId)) { "Invalid group id: $rawId" }
        }
        val cleanId = rawId.ifEmpty { "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}" }
        val existing = readGroupsLocked().toMutableList()
        require(existing.none { it.id == cleanId }) { "Group already exists: $cleanId" }
        val normalizedRefs = normalizeMemberRefs(memberBotRefs)
        require(normalizedRefs.size <= 64) { "Group exceeds 64 members" }
        validateRefsAvailableLocked(cleanId, normalizedRefs, existing)
        val now = clock()
        val created = ProjectGroup(
            id = cleanId,
            name = cleanName,
            projectBrief = projectBrief.take(32 * 1024),
            workingDir = normalizeWorkingDir(workingDir),
            memberBotRefs = normalizedRefs,
            enabledInSuper = enabledInSuper,
            version = 1L,
            createdAt = now,
            updatedAt = now,
        )
        existing += created
        writeGroupsLocked(existing)
        created
    }

    suspend fun updateGroup(
        id: String,
        name: String? = null,
        projectBrief: String? = null,
        workingDir: GroupWorkingDir? = null,
        clearWorkingDir: Boolean = false,
        enabledInSuper: Boolean? = null,
    ): ProjectGroup = mutex.withLock {
        val existing = readGroupsLocked().toMutableList()
        val idx = existing.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Group not found: $id")
        val cur = existing[idx]
        val nextName = name?.let {
            val clean = it.trim().take(64)
            require(clean.isNotEmpty()) { "Group name must not be empty" }
            clean
        } ?: cur.name
        val nextBrief = projectBrief?.take(32 * 1024) ?: cur.projectBrief
        val nextWorkingDir = when {
            clearWorkingDir -> null
            workingDir != null -> normalizeWorkingDir(workingDir)
            else -> cur.workingDir
        }
        val updated = cur.copy(
            name = nextName,
            projectBrief = nextBrief,
            workingDir = nextWorkingDir,
            enabledInSuper = enabledInSuper ?: cur.enabledInSuper,
            version = cur.version + 1L,
            updatedAt = maxOf(clock(), cur.updatedAt),
        )
        existing[idx] = updated
        writeGroupsLocked(existing)
        updated
    }

    suspend fun deleteGroup(id: String): Boolean = mutex.withLock {
        val existing = readGroupsLocked()
        val filtered = existing.filterNot { it.id == id }
        if (filtered.size == existing.size) return@withLock false
        writeGroupsLocked(filtered)
        feedCache.remove(id)
        if (GROUP_ID_REGEX.matches(id)) {
            runCatching { File(rootDir, id).takeIf { it.exists() }?.deleteRecursively() }
        }
        true
    }

    suspend fun inviteMembers(groupId: String, botRefs: List<String>): ProjectGroup = mutex.withLock {
        val refs = normalizeMemberRefs(botRefs)
        val existing = readGroupsLocked().toMutableList()
        val idx = existing.indexOfFirst { it.id == groupId }
        if (idx < 0) throw NoSuchElementException("Group not found: $groupId")
        validateRefsAvailableLocked(groupId, refs, existing)
        val cur = existing[idx]
        val merged = (cur.memberBotRefs + refs).distinct()
        require(merged.size <= 64) { "Group exceeds 64 members" }
        val updated = cur.copy(
            memberBotRefs = merged,
            version = cur.version + 1L,
            updatedAt = maxOf(clock(), cur.updatedAt),
        )
        existing[idx] = updated
        writeGroupsLocked(existing)
        updated
    }

    suspend fun kickMember(groupId: String, botRef: String): ProjectGroup = mutex.withLock {
        val clean = botRef.trim()
        val existing = readGroupsLocked().toMutableList()
        val idx = existing.indexOfFirst { it.id == groupId }
        if (idx < 0) throw NoSuchElementException("Group not found: $groupId")
        val cur = existing[idx]
        val nextRefs = cur.memberBotRefs.filterNot { it == clean }
        if (nextRefs.size == cur.memberBotRefs.size) return@withLock cur
        val updated = cur.copy(
            memberBotRefs = nextRefs,
            version = cur.version + 1L,
            updatedAt = maxOf(clock(), cur.updatedAt),
        )
        existing[idx] = updated
        writeGroupsLocked(existing)
        updated
    }

    suspend fun removeBotFromAllGroups(botRef: String): List<ProjectGroup> = mutex.withLock {
        val clean = botRef.trim()
        val existing = readGroupsLocked()
        val now = clock()
        var changed = false
        val updated = existing.map { grp ->
            if (clean in grp.memberBotRefs) {
                changed = true
                grp.copy(
                    memberBotRefs = grp.memberBotRefs.filterNot { it == clean },
                    version = grp.version + 1L,
                    updatedAt = maxOf(now, grp.updatedAt),
                )
            } else {
                grp
            }
        }
        if (changed) writeGroupsLocked(updated)
        updated
    }

    suspend fun listMessages(groupId: String, limit: Int = 40, beforeSeq: Long? = null): GroupFeedPage = mutex.withLock {
        val all = readMessagesLocked(groupId)
        val clamped = limit.coerceIn(1, 100)
        val eligible = if (beforeSeq != null) all.filter { it.seq > 0L && it.seq < beforeSeq } else all
        val hasMore = eligible.size > clamped
        val slice = if (hasMore) eligible.takeLast(clamped) else eligible
        val nextBefore = if (hasMore && slice.isNotEmpty()) slice.first().seq else null
        GroupFeedPage(messages = slice, hasMore = hasMore, nextBefore = nextBefore)
    }

    suspend fun getMessage(groupId: String, messageId: String): GroupMessage? = mutex.withLock {
        readMessagesLocked(groupId).firstOrNull { it.id == messageId }
    }

    suspend fun mergeRemoteMessages(groupId: String, pageMessages: List<GroupMessage>): List<GroupMessage> = mutex.withLock {
        val existing = readMessagesLocked(groupId).associateBy { it.id }.toMutableMap()
        for (incoming in pageMessages) {
            val prev = existing[incoming.id]
            existing[incoming.id] = if (prev == null) incoming else mergeMessageLocked(prev, incoming)
        }
        val sorted = existing.values.sortedWith(MESSAGE_COMPARATOR)
        writeMessagesLocked(groupId, sorted, compactToCap = false)
        pageMessages.map { existing[it.id] ?: it }
    }

    suspend fun appendOrMergeMessage(message: GroupMessage, assignLocalSeq: Boolean = true): GroupMessage = mutex.withLock {
        val list = readMessagesLocked(message.groupId).toMutableList()
        val idx = list.indexOfFirst { it.id == message.id }
        if (idx >= 0) {
            val merged = mergeMessageLocked(list[idx], message)
            list[idx] = merged
            list.sortWith(MESSAGE_COMPARATOR)
            writeMessagesLocked(message.groupId, list)
            return@withLock merged
        }
        val nextSeq = when {
            message.seq > 0L -> message.seq
            !assignLocalSeq -> 0L
            else -> (list.maxOfOrNull { it.seq } ?: 0L) + 1L
        }
        val stored = message.copy(
            seq = nextSeq,
            replies = orderReplies(message.replies, message.targetBotRefs),
        )
        list += stored
        list.sortWith(MESSAGE_COMPARATOR)
        writeMessagesLocked(message.groupId, list)
        val snippet = SessionJsonlHistoryOps.normalizePreviewText(stored.text)
            .ifEmpty {
                when {
                    stored.images.isNotEmpty() -> "[图片]"
                    stored.attachments.isNotEmpty() -> "[文件]"
                    else -> ""
                }
            }
        if (snippet.isNotEmpty()) {
            updateGroupPreviewLocked(stored.groupId, snippet, stored.createdAt)
        }
        stored
    }

    suspend fun findAttachment(groupId: String, attachmentId: String): GroupAttachmentMeta? = mutex.withLock {
        val messages = readMessagesLocked(groupId)
        for (i in messages.indices.reversed()) {
            messages[i].attachments.firstOrNull { it.id == attachmentId }?.let { return@withLock it }
        }
        null
    }

    suspend fun updateMessageAttachmentStagedPath(
        groupId: String,
        messageId: String,
        attachmentId: String,
        deviceId: String,
        remotePath: String,
    ) = mutex.withLock {
        val list = readMessagesLocked(groupId).toMutableList()
        val msgIdx = list.indexOfFirst { it.id == messageId }
        if (msgIdx < 0) return@withLock
        val msg = list[msgIdx]
        var changed = false
        val nextAttachments = msg.attachments.map { att ->
            if (att.id == attachmentId && att.stagedDevices[deviceId] != remotePath) {
                changed = true
                att.copy(stagedDevices = att.stagedDevices + (deviceId to remotePath))
            } else {
                att
            }
        }
        if (!changed) return@withLock
        list[msgIdx] = msg.copy(attachments = nextAttachments)
        writeMessagesLocked(groupId, list)
    }

    suspend fun upsertReply(reply: GroupReply): GroupReply? = mutex.withLock {
        val list = readMessagesLocked(reply.groupId).toMutableList()
        val msgIdx = list.indexOfFirst { it.id == reply.messageId }
        if (msgIdx < 0) return@withLock null
        val msg = list[msgIdx]
        val replies = msg.replies.toMutableList()
        val rIdx = replies.indexOfFirst { it.botRef == reply.botRef }
        val resolved: GroupReply = if (rIdx >= 0) {
            val prev = replies[rIdx]
            if (shouldKeepCurrentReply(prev, reply)) {
                return@withLock prev
            }
            val nextTs = maxOf(reply.updatedAt, prev.updatedAt)
            val nextRev = if (reply.attempt != prev.attempt) {
                maxOf(1L, reply.revision)
            } else {
                maxOf(prev.revision, reply.revision)
            }
            val updated = reply.copy(updatedAt = nextTs, revision = nextRev)
            replies[rIdx] = updated
            updated
        } else {
            val initial = reply.copy(revision = maxOf(0L, reply.revision))
            replies += initial
            initial
        }
        val targetRefs = msg.targetBotRefs
        list[msgIdx] = msg.copy(replies = orderReplies(replies, targetRefs))
        writeMessagesLocked(reply.groupId, list)
        if (resolved.text.isNotBlank()) {
            val snippet = SessionJsonlHistoryOps.normalizePreviewText("${resolved.botName}: ${resolved.text}")
            if (snippet.isNotEmpty()) {
                updateGroupPreviewLocked(resolved.groupId, snippet, resolved.updatedAt)
            }
        }
        resolved
    }

    suspend fun markDeviceRepliesOffline(
        deviceId: String,
        now: Long,
    ): List<GroupReply> = mutex.withLock {
        val cleanId = deviceId.trim()
        if (cleanId.isEmpty()) return@withLock emptyList()
        val groups = readGroupsLocked()
        val updatedReplies = mutableListOf<GroupReply>()
        for (group in groups) {
            if (!GROUP_ID_REGEX.matches(group.id)) continue
            val messages = readMessagesLocked(group.id).toMutableList()
            var dirty = false
            for (mIdx in messages.indices) {
                val msg = messages[mIdx]
                var msgDirty = false
                val nextReplies = msg.replies.map { reply ->
                    val ownsReply = reply.deviceId == cleanId || reply.botRef.startsWith("bot:$cleanId:")
                    if (ownsReply && !reply.status.isTerminal) {
                        msgDirty = true
                        val updated = reply.copy(
                            status = GroupReplyStatus.OFFLINE,
                            pendingQuestion = null,
                            stage = null,
                            revision = maxOf(1L, reply.revision + 1L),
                            updatedAt = maxOf(now, reply.updatedAt + 1L),
                        )
                        updatedReplies += updated
                        updated
                    } else {
                        reply
                    }
                }
                if (msgDirty) {
                    messages[mIdx] = msg.copy(replies = nextReplies)
                    dirty = true
                }
            }
            if (dirty) {
                writeMessagesLocked(group.id, messages)
            }
        }
        updatedReplies
    }

    suspend fun stripRemovedDeviceFromGroups(deviceId: String, now: Long): List<ProjectGroup> = mutex.withLock {
        val cleanId = deviceId.trim()
        if (cleanId.isEmpty()) return@withLock readGroupsLocked()
        val prefix = "bot:$cleanId:"
        val current = readGroupsLocked()
        var changed = false
        val next = current.map { group ->
            val filteredMembers = group.memberBotRefs.filterNot { it.startsWith(prefix) }
            val nextWorkingDir = group.workingDir?.takeUnless { it.deviceId == cleanId }
            if (filteredMembers != group.memberBotRefs || nextWorkingDir != group.workingDir) {
                changed = true
                group.copy(
                    memberBotRefs = filteredMembers,
                    workingDir = nextWorkingDir,
                    updatedAt = maxOf(now, group.updatedAt),
                )
            } else {
                group
            }
        }
        if (changed) {
            writeGroupsLocked(next)
        }
        next
    }

    suspend fun markStaleLocalRepliesAborted(
        selfDeviceId: String,
        now: Long,
        reason: String,
    ): List<GroupReply> = mutex.withLock {
        val groups = readGroupsLocked()
        val aborted = mutableListOf<GroupReply>()
        for (group in groups) {
            if (!GROUP_ID_REGEX.matches(group.id)) continue
            val messages = readMessagesLocked(group.id).toMutableList()
            var dirty = false
            for (mIdx in messages.indices) {
                val msg = messages[mIdx]
                var msgDirty = false
                val nextReplies = msg.replies.map { reply ->
                    val ownsReply = reply.deviceId == selfDeviceId ||
                        reply.botRef.startsWith("bot:$selfDeviceId:")
                    if (ownsReply && !reply.status.isTerminal) {
                        msgDirty = true
                        val updated = reply.copy(
                            status = GroupReplyStatus.ABORTED,
                            error = reply.error?.takeIf { it.isNotBlank() } ?: reason,
                            pendingQuestion = null,
                            stage = null,
                            revision = maxOf(1L, reply.revision + 1L),
                            updatedAt = maxOf(now, reply.updatedAt + 1L),
                        )
                        aborted += updated
                        updated
                    } else {
                        reply
                    }
                }
                if (msgDirty) {
                    messages[mIdx] = msg.copy(replies = nextReplies)
                    dirty = true
                }
            }
            if (dirty) {
                writeMessagesLocked(group.id, messages)
            }
        }
        aborted
    }

    private fun updateGroupPreviewLocked(groupId: String, preview: String, ts: Long) {
        val groups = readGroupsLocked().toMutableList()
        val idx = groups.indexOfFirst { it.id == groupId }
        if (idx < 0) return
        val g = groups[idx]
        if ((g.lastMessageAt ?: 0L) > ts) return
        groups[idx] = g.copy(
            lastMessagePreview = preview,
            lastMessageAt = ts,
            updatedAt = maxOf(g.updatedAt, ts),
        )
        writeGroupsLocked(groups)
    }

    private fun mergeMessageLocked(prev: GroupMessage, incoming: GroupMessage): GroupMessage {
        val byRef = prev.replies.associateBy { it.botRef }.toMutableMap()
        for (incReply in incoming.replies) {
            val cur = byRef[incReply.botRef]
            byRef[incReply.botRef] = if (cur == null || !shouldKeepCurrentReply(cur, incReply)) {
                incReply
            } else {
                cur
            }
        }
        val mergedReplies = orderReplies(byRef.values.toList(), incoming.targetBotRefs)
        val prevAttsById = prev.attachments.associateBy { it.id }
        val mergedAttachments = if (incoming.attachments.isNotEmpty()) {
            incoming.attachments.map { incAtt ->
                val prevAtt = prevAttsById[incAtt.id]
                if (prevAtt == null) incAtt else incAtt.copy(stagedDevices = prevAtt.stagedDevices + incAtt.stagedDevices)
            }
        } else {
            prev.attachments
        }
        return incoming.copy(
            seq = if (incoming.seq > 0L) incoming.seq else prev.seq,
            attachments = mergedAttachments,
            replies = mergedReplies,
        )
    }

    private fun orderReplies(replies: List<GroupReply>, targetBotRefs: List<String>): List<GroupReply> {
        if (replies.size <= 1) return replies
        val indexByRef = HashMap<String, Int>(targetBotRefs.size)
        targetBotRefs.forEachIndexed { idx, ref -> indexByRef.putIfAbsent(ref, idx) }
        return replies.sortedWith(
            compareBy<GroupReply>(
                { indexByRef[it.botRef] ?: Int.MAX_VALUE },
                { it.botRef },
            ),
        )
    }

    private fun shouldKeepCurrentReply(cur: GroupReply, incoming: GroupReply): Boolean =
        !shouldPreferIncomingReply(cur, incoming)

    private fun validateRefsAvailableLocked(targetGroupId: String, refs: List<String>, allGroups: List<ProjectGroup>) {
        for (ref in refs) {
            val lower = ref.trim().lowercase()
            require(lower != "home" && !lower.endsWith(":home")) {
                "Default home bot cannot join a group: $ref"
            }
            val owner = allGroups.firstOrNull { it.id != targetGroupId && ref in it.memberBotRefs }
            if (owner != null) {
                throw IllegalStateException("Bot $ref already belongs to group ${owner.name}")
            }
        }
    }

    private fun normalizeWorkingDir(input: GroupWorkingDir?): GroupWorkingDir? {
        val dev = input?.deviceId?.trim().orEmpty()
        val p = input?.path?.trim().orEmpty()
        if (dev.isEmpty() || p.isEmpty()) return null
        return GroupWorkingDir(dev, p.take(4096))
    }

    private fun normalizeMemberRefs(refs: List<String>): List<String> =
        refs.map { it.trim() }.filter { it.isNotEmpty() && it.length <= 256 }.distinct()

    suspend fun hasBotReply(groupId: String, botRef: String): Boolean = mutex.withLock {
        if (!GROUP_ID_REGEX.matches(groupId)) return@withLock false
        val targetRef = botRef.trim()
        if (targetRef.isEmpty()) return@withLock false
        readMessagesLocked(groupId).any { msg ->
            msg.replies.any { it.botRef == targetRef } || targetRef in msg.targetBotRefs
        }
    }

    suspend fun enqueueLifecycleNotice(botId: String, notice: GroupLifecycleNotice) = mutex.withLock {
        val file = noticeFileLocked(botId) ?: return@withLock
        val existing = readNoticesLocked(file)
        val next = (existing + notice).takeLast(GroupLifecycleNotices.MAX_PENDING_PER_BOT)
        atomicWrite(file, GroupLifecycleNotices.encodeNotices(next).toString())
    }

    suspend fun peekLifecycleNotices(botId: String): List<GroupLifecycleNotice> = mutex.withLock {
        val file = noticeFileLocked(botId) ?: return@withLock emptyList()
        readNoticesLocked(file)
    }

    suspend fun ackLifecycleNotices(botId: String, consumedCount: Int) = mutex.withLock {
        if (consumedCount <= 0) return@withLock
        val file = noticeFileLocked(botId) ?: return@withLock
        val existing = readNoticesLocked(file)
        val remaining = existing.drop(consumedCount)
        if (remaining.isEmpty()) {
            if (file.exists()) {
                runCatching { file.delete() }
            }
        } else {
            atomicWrite(file, GroupLifecycleNotices.encodeNotices(remaining).toString())
        }
    }

    suspend fun drainLifecycleNotices(botId: String): List<GroupLifecycleNotice> = mutex.withLock {
        val file = noticeFileLocked(botId) ?: return@withLock emptyList()
        val notices = readNoticesLocked(file)
        if (file.exists()) {
            runCatching { file.delete() }
        }
        notices
    }

    private fun noticeFileLocked(botId: String): File? {
        val clean = botId.trim()
        if (clean.isEmpty()) return null
        val safe = clean.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        if (safe.isEmpty()) return null
        return File(File(rootDir, "pending_notices"), "$safe.json")
    }

    private fun readNoticesLocked(file: File): List<GroupLifecycleNotice> {
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        val parsed = runCatching { JSON.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        return GroupLifecycleNotices.decodeNotices(parsed)
    }

    private fun feedFile(groupId: String): File {
        require(GROUP_ID_REGEX.matches(groupId)) { "Invalid group id: $groupId" }
        return File(File(rootDir, groupId), "feed.json")
    }

    private fun readGroupsLocked(): List<ProjectGroup> {
        if (!groupsFile.isFile) return emptyList()
        val raw = runCatching { groupsFile.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        val arr = runCatching { JSON.parseToJsonElement(raw) as? JsonArray }.getOrNull()
        if (arr == null) {
            quarantineCorruptFile(groupsFile)
            return emptyList()
        }
        return arr.mapNotNull { el -> decodeGroup(el as? JsonObject ?: return@mapNotNull null) }
    }

    private fun writeGroupsLocked(groups: List<ProjectGroup>) {
        val arr = buildJsonArray {
            for (g in groups) add(encodeGroup(g))
        }
        atomicWrite(groupsFile, arr.toString())
    }

    private fun readMessagesLocked(groupId: String): List<GroupMessage> {
        feedCache[groupId]?.let { return it }
        val file = feedFile(groupId)
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        val arr = runCatching { JSON.parseToJsonElement(raw) as? JsonArray }.getOrNull()
        if (arr == null) {
            quarantineCorruptFile(file)
            return emptyList()
        }
        val parsed = arr.mapNotNull { el -> decodeMessage(el as? JsonObject ?: return@mapNotNull null) }
            .sortedWith(MESSAGE_COMPARATOR)
            .toMutableList()
        feedCache[groupId] = parsed
        return parsed
    }

    private fun writeMessagesLocked(groupId: String, messages: List<GroupMessage>, compactToCap: Boolean = true) {
        val next = if (compactToCap && messages.size > MAX_LOCAL_FEED_MESSAGES) {
            messages.takeLast(MAX_LOCAL_FEED_MESSAGES)
        } else {
            messages
        }
        feedCache[groupId] = next.toMutableList()
        val arr = buildJsonArray {
            for (m in next) add(encodeMessage(m))
        }
        atomicWrite(feedFile(groupId), arr.toString())
    }

    private fun quarantineCorruptFile(file: File) {
        runCatching {
            val backup = File(file.parentFile, "${file.name}.corrupt.${clock()}")
            Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun atomicWrite(target: File, content: String) {
        AtomicFileIo.writeTextAtomicallySync(target, content)
    }

    companion object {
        fun shouldPreferIncomingReply(current: GroupReply, incoming: GroupReply): Boolean =
            !shouldKeepCurrentReplyStatic(current, incoming)

        private fun shouldKeepCurrentReplyStatic(cur: GroupReply, incoming: GroupReply): Boolean {
            if (incoming.attempt < cur.attempt) return true
            if (incoming.attempt > cur.attempt) return false
            if (cur.status.isTerminal && !incoming.status.isTerminal) return true
            if (incoming.revision > 0L && cur.revision > 0L) {
                if (incoming.revision != cur.revision) return incoming.revision < cur.revision
                if (cur.status.isTerminal && incoming.status.isTerminal) {
                    return cur.text.length > incoming.text.length && incoming.updatedAt <= cur.updatedAt
                }
                return cur.updatedAt > incoming.updatedAt
            }
            if (incoming.revision == 0L && cur.revision > 0L && !incoming.status.isTerminal) {
                return true
            }
            if (cur.status.isTerminal && incoming.status.isTerminal && cur.updatedAt >= incoming.updatedAt) {
                return cur.updatedAt > incoming.updatedAt || cur.text.length > incoming.text.length
            }
            return cur.updatedAt > incoming.updatedAt && !(incoming.status.isTerminal && !cur.status.isTerminal)
        }

        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val GROUP_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
        private const val MAX_LOCAL_FEED_MESSAGES = 2000
        private val MESSAGE_COMPARATOR = compareBy<GroupMessage>(
            { if (it.seq > 0L) 0 else 1 },
            { it.seq },
            { it.createdAt },
            { it.id },
        )

        fun encodeGroup(g: ProjectGroup): JsonObject = buildJsonObject {
            put("id", g.id)
            put("name", g.name)
            put("projectBrief", g.projectBrief)
            val workingDir = g.workingDir
            if (workingDir != null) {
                put(
                    "workingDir",
                    buildJsonObject {
                        put("deviceId", workingDir.deviceId)
                        put("path", workingDir.path)
                    },
                )
            } else {
                put("workingDir", JsonNull)
            }
            put("memberBotRefs", buildJsonArray { g.memberBotRefs.forEach { add(JsonPrimitive(it)) } })
            put("enabledInSuper", g.enabledInSuper)
            put("version", g.version)
            put("createdAt", g.createdAt)
            put("updatedAt", g.updatedAt)
            g.lastMessagePreview?.takeIf { it.isNotBlank() }?.let { put("lastMessagePreview", it) }
            g.lastMessageAt?.takeIf { it > 0L }?.let { put("lastMessageAt", it) }
        }

        fun decodeGroup(obj: JsonObject): ProjectGroup? {
            val id = obj.str("id") ?: return null
            val name = obj.str("name") ?: return null
            val wdObj = obj["workingDir"] as? JsonObject
            val workingDir = wdObj?.let {
                val dev = it.str("deviceId")
                val p = it.str("path")
                if (dev != null && p != null) GroupWorkingDir(dev, p) else null
            }
            val refs = (obj["memberBotRefs"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .orEmpty()
            return ProjectGroup(
                id = id,
                name = name,
                projectBrief = obj["projectBrief"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                workingDir = workingDir,
                memberBotRefs = refs,
                enabledInSuper = obj["enabledInSuper"]?.jsonPrimitive?.booleanOrNull ?: true,
                version = obj["version"]?.jsonPrimitive?.longOrNull ?: 1L,
                createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                lastMessagePreview = obj.str("lastMessagePreview"),
                lastMessageAt = obj["lastMessageAt"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L },
            )
        }

        fun encodeReply(r: GroupReply): JsonObject = buildJsonObject {
            put("messageId", r.messageId)
            put("groupId", r.groupId)
            put("botRef", r.botRef)
            put("botName", r.botName)
            put("botAvatar", r.botAvatar?.let(::JsonPrimitive) ?: JsonNull)
            put("deviceId", r.deviceId)
            put("sessionId", r.sessionId?.let(::JsonPrimitive) ?: JsonNull)
            put("runId", r.runId?.let(::JsonPrimitive) ?: JsonNull)
            put("status", r.status.wireValue())
            put("text", r.text)
            put("cards", buildJsonArray { r.cards.forEach { add(it) } })
            put(
                "pendingQuestion",
                r.pendingQuestion?.let { JSON.encodeToJsonElement(GroupReplyQuestion.serializer(), it) } ?: JsonNull,
            )
            put("error", r.error?.let(::JsonPrimitive) ?: JsonNull)
            put("updatedAt", r.updatedAt)
            put("attempt", r.attempt)
            put("revision", r.revision)
            put("stage", r.stage?.let(::JsonPrimitive) ?: JsonNull)
        }

        fun decodeReply(obj: JsonObject): GroupReply? {
            val messageId = obj.str("messageId") ?: return null
            val groupId = obj.str("groupId") ?: return null
            val botRef = obj.str("botRef") ?: return null
            val deviceId = obj.str("deviceId") ?: return null
            val pqEl = obj["pendingQuestion"]
            val pq = if (pqEl != null && pqEl !is JsonNull) {
                runCatching { JSON.decodeFromJsonElement(GroupReplyQuestion.serializer(), pqEl) }.getOrNull()
            } else {
                null
            }
            return GroupReply(
                messageId = messageId,
                groupId = groupId,
                botRef = botRef,
                botName = obj["botName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                botAvatar = obj.str("botAvatar"),
                deviceId = deviceId,
                sessionId = obj.str("sessionId"),
                runId = obj.str("runId"),
                status = GroupReplyStatus.fromWire(obj.str("status")),
                text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                cards = (obj["cards"] as? JsonArray).orEmptyJsonElements(),
                pendingQuestion = pq,
                error = obj.str("error"),
                updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                attempt = (obj["attempt"]?.jsonPrimitive?.longOrNull ?: 1L).toInt().coerceAtLeast(1),
                revision = (obj["revision"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L),
                stage = obj.str("stage"),
            )
        }

        fun encodeMessage(m: GroupMessage): JsonObject = buildJsonObject {
            put("id", m.id)
            put("groupId", m.groupId)
            put("seq", m.seq)
            put("senderDeviceId", m.senderDeviceId)
            put("text", m.text)
            put("images", buildJsonArray {
                m.images.forEach { img ->
                    add(
                        buildJsonObject {
                            put("data", img.data)
                            put("mimeType", img.mimeType)
                            img.name?.let { put("name", it) }
                        },
                    )
                }
            })
            if (m.attachments.isNotEmpty()) {
                put("attachments", buildJsonArray {
                    m.attachments.forEach { att ->
                        add(
                            buildJsonObject {
                                put("id", att.id)
                                put("name", att.name)
                                put("mimeType", att.mimeType)
                                put("size", att.size)
                                put("sha256", att.sha256)
                                put("sourceDeviceId", att.sourceDeviceId)
                                put("sourcePath", att.sourcePath)
                                put("kind", att.kind)
                                if (att.stagedDevices.isNotEmpty()) {
                                    put(
                                        "stagedDevices",
                                        buildJsonObject {
                                            att.stagedDevices.forEach { (devId, path) ->
                                                put(devId, path)
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                })
            }
            put("targetBotRefs", buildJsonArray { m.targetBotRefs.forEach { add(JsonPrimitive(it)) } })
            put("isBroadcast", m.isBroadcast)
            put("createdAt", m.createdAt)
            put("replies", buildJsonArray { m.replies.forEach { add(encodeReply(it)) } })
        }

        fun decodeMessage(obj: JsonObject): GroupMessage? {
            val id = obj.str("id") ?: return null
            val groupId = obj.str("groupId") ?: return null
            val imgs = (obj["images"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val data = o.str("data") ?: return@mapNotNull null
                val mime = o.str("mimeType") ?: return@mapNotNull null
                GroupMessageImage(data = data, mimeType = mime, name = o.str("name"))
            }.orEmpty()
            val atts = (obj["attachments"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val attId = o.str("id") ?: return@mapNotNull null
                val attName = o.str("name") ?: return@mapNotNull null
                val mime = o.str("mimeType") ?: "application/octet-stream"
                val size = o["size"]?.jsonPrimitive?.longOrNull ?: 0L
                val sha256 = o["sha256"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val sourceDeviceId = o.str("sourceDeviceId") ?: return@mapNotNull null
                val sourcePath = o["sourcePath"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val kind = o.str("kind") ?: "file"
                val staged = (o["stagedDevices"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                    val pathVal = (v as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
                    if (k.isNotBlank() && !pathVal.isNullOrEmpty()) k to pathVal else null
                }?.toMap().orEmpty()
                GroupAttachmentMeta(
                    id = attId,
                    name = attName,
                    mimeType = mime,
                    size = size,
                    sha256 = sha256,
                    sourceDeviceId = sourceDeviceId,
                    sourcePath = sourcePath,
                    kind = kind,
                    stagedDevices = staged,
                )
            }.orEmpty()
            val targets = (obj["targetBotRefs"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .orEmpty()
            val replies = (obj["replies"] as? JsonArray)
                ?.mapNotNull { decodeReply(it as? JsonObject ?: return@mapNotNull null) }
                .orEmpty()
            return GroupMessage(
                id = id,
                groupId = groupId,
                seq = obj["seq"]?.jsonPrimitive?.longOrNull ?: 0L,
                senderDeviceId = obj.str("senderDeviceId") ?: SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
                text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                images = imgs,
                attachments = atts,
                targetBotRefs = targets,
                isBroadcast = obj["isBroadcast"]?.jsonPrimitive?.booleanOrNull ?: true,
                createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                replies = replies,
            )
        }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
