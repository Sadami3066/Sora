package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.GroupDispatchMode
import io.github.sadami3066.sora.runtime.GroupLocalAttachment
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.superagent.GroupSuperGateway
import io.github.sadami3066.sora.runtime.superagent.GroupSuperInspectResult
import io.github.sadami3066.sora.runtime.superagent.GroupSuperSendResult
import io.github.sadami3066.sora.runtime.superagent.findGroupByQuery
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GroupCoordinatorSuperGateway(
    private val coordinatorProvider: () -> GroupCoordinator,
    private val coordinatorInitialized: () -> Boolean = { true },
    private val selfDeviceIdProvider: () -> String = { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID },
    private val blueprintsProvider: () -> List<BotBlueprint> = { emptyList() },
    private val attachmentRootProvider: () -> File,
    private val artifactResolver: (suspend (String) -> File?)? = null,
    private val imageNormalizer: suspend (File) -> GroupMessageImage? = { null },
) : GroupSuperGateway {

    override fun currentGroups(): List<ProjectGroup> =
        if (coordinatorInitialized()) coordinatorProvider().groups.value else emptyList()

    override suspend fun sendToGroup(
        groupQuery: String,
        message: String,
        mentionBotQueries: List<String>,
        attachmentPaths: List<String>,
    ): GroupSuperSendResult {
        val coord = coordinatorProvider()
        val group = resolveGroup(coord.groups.value, groupQuery)
        if (!group.enabledInSuper) {
            throw IllegalStateException(
                "Team '${group.name}' (${group.id}) is disabled for Sora dispatch.",
            )
        }
        val selfId = selfDeviceIdProvider().trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
        val resolvedMentions = resolveTargetRefs(group, mentionBotQueries, selfId)
        val (images, attachments) = stageAttachments(group.id, attachmentPaths)
        val created = coord.sendMessage(
            groupId = group.id,
            text = message,
            images = images,
            targetBotRefs = resolvedMentions,
            mode = GroupDispatchMode.QUEUE,
            attachments = attachments,
        )
        return GroupSuperSendResult(
            group = group,
            messageId = created.id,
            targetBotRefs = created.targetBotRefs,
            isBroadcast = created.isBroadcast,
        )
    }

    override suspend fun inspectGroup(groupQuery: String, tail: Int): GroupSuperInspectResult {
        val coord = coordinatorProvider()
        val group = resolveGroup(coord.groups.value, groupQuery)
        val page = coord.listMessages(group.id, limit = tail.coerceIn(1, 30))
        return GroupSuperInspectResult(group = group, recentMessages = page.messages)
    }

    override suspend fun stopGroup(groupQuery: String): Int {
        val coord = coordinatorProvider()
        val group = resolveGroup(coord.groups.value, groupQuery)
        val activeCount = coord.listMessages(group.id, limit = 100).messages.sumOf { msg ->
            msg.replies.count { !it.status.isTerminal }
        }
        coord.stopGroup(groupId = group.id, cancelQueued = true)
        return activeCount
    }

    private fun resolveGroup(groups: List<ProjectGroup>, query: String): ProjectGroup =
        findGroupByQuery(groups, query)
            ?: throw IllegalArgumentException("Team '$query' not found.")

    private fun resolveTargetRefs(
        group: ProjectGroup,
        queries: List<String>,
        selfDeviceId: String,
    ): List<String> {
        if (queries.isEmpty()) return emptyList()
        val blueprints = blueprintsProvider()
        val out = ArrayList<String>(queries.size)
        for (raw in queries) {
            val clean = raw.trim().removePrefix("@").trim()
            if (clean.isEmpty()) continue
            val canonical = SuperRuntime.toCanonicalBotRef(clean, selfDeviceId)
            val matchedRef = group.memberBotRefs.firstOrNull { memberRef ->
                memberRef.equals(clean, ignoreCase = true) ||
                    memberRef.equals(canonical, ignoreCase = true) ||
                    memberRef.substringAfterLast(':', memberRef).equals(clean, ignoreCase = true) ||
                    blueprints.firstOrNull { it.ref == memberRef }?.let { bp ->
                        bp.name.equals(clean, ignoreCase = true) || bp.botId.equals(clean, ignoreCase = true)
                    } == true
            } ?: throw IllegalArgumentException("Member '$raw' does not belong to team '${group.name}'.")
            if (matchedRef !in out) out += matchedRef
        }
        return out
    }

    private suspend fun stageAttachments(
        groupId: String,
        paths: List<String>,
    ): Pair<List<GroupMessageImage>, List<GroupLocalAttachment>> {
        if (paths.isEmpty()) return emptyList<GroupMessageImage>() to emptyList()
        val images = mutableListOf<GroupMessageImage>()
        val attachments = mutableListOf<GroupLocalAttachment>()
        val stagedDir = File(attachmentRootProvider(), "super-staged/$groupId").apply { mkdirs() }
        for (raw in paths) {
            val clean = raw.trim()
            if (clean.isEmpty()) continue
            val sourceFile = if (clean.startsWith("bot-artifact://")) {
                artifactResolver?.invoke(clean)
            } else {
                File(clean)
            }
            if (sourceFile == null || !sourceFile.isFile || !sourceFile.canRead()) {
                throw IllegalArgumentException("Attachment file not accessible: $clean")
            }
            if (sourceFile.length() > MAX_STAGE_ATTACHMENT_BYTES) {
                throw IllegalArgumentException("Attachment exceeds 50 MiB limit: $clean")
            }
            val mime = guessAttachmentMime(sourceFile.name)
            if (mime.startsWith("image/") && images.size < 6) {
                val normalized = imageNormalizer(sourceFile)
                if (normalized != null) {
                    images += normalized
                    continue
                }
            }
            val attId = "gatt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val safeName = sourceFile.name.replace("..", "_").ifBlank { "attachment.bin" }
            val durable = File(stagedDir, "${attId}_$safeName")
            val (size, sha256) = withContext(Dispatchers.IO) {
                stagedDir.mkdirs()
                sourceFile.inputStream().buffered().use { input ->
                    durable.outputStream().buffered().use { output -> input.copyTo(output) }
                }
                durable.length() to sha256Hex(durable)
            }
            attachments += GroupLocalAttachment(
                id = attId,
                name = safeName,
                mimeType = mime,
                size = size,
                sha256 = sha256,
                localPath = durable.canonicalPath,
                kind = if (mime.startsWith("text/")) "text" else "file",
            )
        }
        return images to attachments
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun guessAttachmentMime(name: String): String =
        when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "txt", "md", "log", "json", "csv", "xml", "yaml", "yml" -> "text/plain"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }

    companion object {
        private const val MAX_STAGE_ATTACHMENT_BYTES = 50L * 1024 * 1024
    }
}
