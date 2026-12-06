package io.github.sadami3066.sora.runtime

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

const val GROUP_LIFECYCLE_NOTICE_CUSTOM_TYPE = "sora.group_lifecycle_notice"

enum class GroupLifecycleEventKind {
    JOINED,
    MEMBER_JOINED,
    MEMBER_REMOVED,
    SETTINGS_UPDATED,
    REMOVED_FROM_GROUP,
    GROUP_DISBANDED;

    fun wireValue(): String = name.lowercase()

    companion object {
        fun fromWire(raw: String?): GroupLifecycleEventKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SETTINGS_UPDATED
    }
}

data class GroupLifecycleNotice(
    val kind: GroupLifecycleEventKind,
    val groupId: String,
    val groupName: String,
    val summary: String,
    val timestamp: Long = 0L,
)

object GroupLifecycleNotices {
    const val MAX_PENDING_PER_BOT = 20

    fun formatNoticeMessage(notices: List<GroupLifecycleNotice>): String {
        if (notices.isEmpty()) return ""
        return buildString {
            appendLine("<group_lifecycle_updates>")
            appendLine("Group membership or settings changed since your previous turn (for context only; do not reply separately to this notice):")
            for (notice in notices) {
                appendLine("- [${notice.kind.wireValue()}] ${notice.groupName} (${notice.groupId}): ${notice.summary}")
            }
            append("</group_lifecycle_updates>")
        }.trim()
    }

    fun encodeNotice(notice: GroupLifecycleNotice): JsonObject = buildJsonObject {
        put("kind", notice.kind.wireValue())
        put("groupId", notice.groupId)
        put("groupName", notice.groupName)
        put("summary", notice.summary)
        put("timestamp", notice.timestamp)
    }

    fun encodeNotices(notices: List<GroupLifecycleNotice>): JsonArray = buildJsonArray {
        for (notice in notices) add(encodeNotice(notice))
    }

    fun decodeNotices(element: JsonElement?): List<GroupLifecycleNotice> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val groupId = (obj["groupId"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val groupName = (obj["groupName"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifEmpty { groupId }
            val summary = (obj["summary"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val kind = GroupLifecycleEventKind.fromWire((obj["kind"] as? JsonPrimitive)?.contentOrNull)
            val timestamp = (obj["timestamp"] as? JsonPrimitive)?.longOrNull ?: 0L
            GroupLifecycleNotice(
                kind = kind,
                groupId = groupId,
                groupName = groupName,
                summary = summary,
                timestamp = timestamp,
            )
        }
    }
}
