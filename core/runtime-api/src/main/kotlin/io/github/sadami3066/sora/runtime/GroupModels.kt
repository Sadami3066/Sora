package io.github.sadami3066.sora.runtime

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

@Serializable
data class GroupWorkingDir(
    val deviceId: String,
    val path: String,
)

@Serializable
data class ProjectGroup(
    val id: String,
    val name: String,
    val projectBrief: String = "",
    val workingDir: GroupWorkingDir? = null,
    val memberBotRefs: List<String> = emptyList(),
    val enabledInSuper: Boolean = true,
    val version: Long = 1L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastMessagePreview: String? = null,
    val lastMessageAt: Long? = null,
)

enum class GroupReplyStatus {
    PENDING,
    QUEUED,
    RUNNING,
    DONE,
    OFFLINE,
    ERROR,
    ABORTED;

    val isTerminal: Boolean
        get() = this == DONE || this == OFFLINE || this == ERROR || this == ABORTED

    fun wireValue(): String = name.lowercase()

    companion object {
        fun fromWire(raw: String?): GroupReplyStatus =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: PENDING
    }
}

enum class GroupDispatchMode {
    QUEUE,
    STEER;

    fun wireValue(): String = name.lowercase()

    companion object {
        fun fromWire(raw: String?): GroupDispatchMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: QUEUE
    }
}

@Serializable
data class GroupReplyQuestionOption(
    val label: String,
    val description: String? = null,
)

@Serializable
data class GroupReplyUserQuestion(
    val id: String,
    val header: String? = null,
    val question: String,
    val options: List<GroupReplyQuestionOption> = emptyList(),
    val multiSelect: Boolean = false,
)

@Serializable
data class GroupReplyQuestion(
    val requestId: String,
    val sessionId: String,
    val toolCallId: String = "",
    val questions: List<GroupReplyUserQuestion> = emptyList(),
)

data class GroupReply(
    val messageId: String,
    val groupId: String,
    val botRef: String,
    val botName: String,
    val botAvatar: String? = null,
    val deviceId: String,
    val sessionId: String? = null,
    val runId: String? = null,
    val status: GroupReplyStatus = GroupReplyStatus.PENDING,
    val text: String = "",
    val cards: List<JsonElement> = emptyList(),
    val pendingQuestion: GroupReplyQuestion? = null,
    val error: String? = null,
    val updatedAt: Long = 0L,
    val attempt: Int = 1,
    val revision: Long = 0L,
    val stage: String? = null,
)

data class GroupMessageImage(
    val data: String,
    val mimeType: String,
    val name: String? = null,
)

@Serializable
data class GroupAttachmentMeta(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val sha256: String,
    val sourceDeviceId: String,
    val sourcePath: String,
    val kind: String = "file",
    val stagedDevices: Map<String, String> = emptyMap(),
)

data class GroupLocalAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val sha256: String,
    val localPath: String,
    val kind: String = "file",
)

data class GroupMessage(
    val id: String,
    val groupId: String,
    val seq: Long = 0L,
    val senderDeviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    val text: String = "",
    val images: List<GroupMessageImage> = emptyList(),
    val attachments: List<GroupAttachmentMeta> = emptyList(),
    val targetBotRefs: List<String> = emptyList(),
    val isBroadcast: Boolean = true,
    val createdAt: Long = 0L,
    val replies: List<GroupReply> = emptyList(),
)

data class GroupFeedPage(
    val messages: List<GroupMessage>,
    val hasMore: Boolean,
    val nextBefore: Long? = null,
)

sealed interface GroupRuntimeEvent {
    data class GroupsChanged(val groups: List<ProjectGroup>) : GroupRuntimeEvent
    data class GroupPreviewUpdated(
        val groupId: String,
        val lastMessagePreview: String?,
        val lastMessageAt: Long?,
    ) : GroupRuntimeEvent
    data class MessageAdded(val groupId: String, val message: GroupMessage) : GroupRuntimeEvent
    data class ReplyUpdated(
        val groupId: String,
        val messageId: String,
        val reply: GroupReply,
    ) : GroupRuntimeEvent

    data class ReplyTextDelta(
        val groupId: String,
        val messageId: String,
        val botRef: String,
        val delta: String,
        val runId: String? = null,
    ) : GroupRuntimeEvent

    data class AttachmentTransferProgress(
        val groupId: String,
        val messageId: String,
        val attachmentId: String,
        val targetDeviceId: String,
        val transferred: Long,
        val total: Long,
        val status: String,
        val error: String? = null,
    ) : GroupRuntimeEvent
}

fun PendingQuestion.toGroupReplyQuestion(): GroupReplyQuestion =
    GroupReplyQuestion(
        requestId = requestId,
        sessionId = sessionId,
        toolCallId = toolCallId,
        questions = questions.map { q ->
            GroupReplyUserQuestion(
                id = q.id,
                header = q.header,
                question = q.question,
                options = q.options.map { o -> GroupReplyQuestionOption(o.label, o.description) },
                multiSelect = q.multiSelect,
            )
        },
    )

fun JsonArray?.orEmptyJsonElements(): List<JsonElement> = this?.toList().orEmpty()
