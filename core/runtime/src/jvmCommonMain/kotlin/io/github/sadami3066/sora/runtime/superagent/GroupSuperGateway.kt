package io.github.sadami3066.sora.runtime.superagent

import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.ProjectGroup

data class GroupSuperSendResult(
    val group: ProjectGroup,
    val messageId: String,
    val targetBotRefs: List<String>,
    val isBroadcast: Boolean,
)

data class GroupSuperInspectResult(
    val group: ProjectGroup,
    val recentMessages: List<GroupMessage>,
)

interface GroupSuperGateway {
    fun currentGroups(): List<ProjectGroup> = emptyList()

    suspend fun sendToGroup(
        groupQuery: String,
        message: String,
        mentionBotQueries: List<String> = emptyList(),
        attachmentPaths: List<String> = emptyList(),
    ): GroupSuperSendResult

    suspend fun inspectGroup(
        groupQuery: String,
        tail: Int = 10,
    ): GroupSuperInspectResult

    suspend fun stopGroup(groupQuery: String): Int
}

fun findGroupByQuery(groups: List<ProjectGroup>, query: String): ProjectGroup? {
    val clean = query.trim()
    if (clean.isEmpty()) return null
    groups.firstOrNull { it.id.equals(clean, ignoreCase = true) }?.let { return it }
    val exactName = groups.filter { it.name.trim().equals(clean, ignoreCase = true) }
    if (exactName.size == 1) return exactName.first()
    if (exactName.size > 1) {
        val ids = exactName.joinToString(", ") { "${it.name} (${it.id})" }
        throw IllegalArgumentException("Ambiguous group '$clean'. Use exact id: $ids")
    }
    val prefixMatches = groups.filter { it.name.trim().startsWith(clean, ignoreCase = true) }
    if (prefixMatches.size == 1) return prefixMatches.first()
    return null
}
