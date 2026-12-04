package io.github.sadami3066.sora.ui.groups

import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime

internal data class GroupMentionOption(
    val ref: String,
    val label: String,
    val insertName: String,
    val workspace: RuntimeWorkspace,
)

internal data class MentionTrigger(
    val startIndex: Int,
    val endIndex: Int,
    val query: String,
)

internal fun canonicalBotRefForWorkspace(
    workspace: RuntimeWorkspace,
    selfDeviceId: String,
): String {
    val remote = workspace.remote
    return if (remote != null) {
        SuperRuntime.canonicalBotRef(remote.deviceId, remote.botId)
    } else {
        SuperRuntime.canonicalBotRef(selfDeviceId.ifBlank { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }, workspace.id)
    }
}

internal fun buildGroupMentionOptions(
    members: List<RuntimeWorkspace>,
    selfDeviceId: String,
    localDeviceName: String = "",
): List<GroupMentionOption> {
    val counts = members.groupingBy { it.name.trim().lowercase() }.eachCount()
    return members.map { ws ->
        val dup = (counts[ws.name.trim().lowercase()] ?: 0) > 1
        val devName = ws.remote?.deviceName?.takeIf { it.isNotBlank() }
            ?: localDeviceName.takeIf { it.isNotBlank() }
            ?: ws.remote?.deviceId
            ?: selfDeviceId
        val insertName = if (dup && devName.isNotBlank()) "${ws.name}($devName)" else ws.name
        GroupMentionOption(
            ref = canonicalBotRefForWorkspace(ws, selfDeviceId),
            label = insertName,
            insertName = insertName,
            workspace = ws,
        )
    }
}

internal fun detectMentionTrigger(text: String, cursor: Int = text.length): MentionTrigger? {
    val safeCursor = cursor.coerceIn(0, text.length)
    val prefix = text.substring(0, safeCursor)
    val atIndex = prefix.lastIndexOf('@')
    if (atIndex < 0) return null
    if (atIndex > 0 && !prefix[atIndex - 1].isWhitespace()) return null
    val query = prefix.substring(atIndex + 1)
    if (query.any { it.isWhitespace() || it == '@' }) return null
    return MentionTrigger(startIndex = atIndex, endIndex = safeCursor, query = query)
}

internal fun filterMentionOptions(
    options: List<GroupMentionOption>,
    query: String,
): List<GroupMentionOption> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return options
    return options.filter { it.label.lowercase().contains(q) || it.workspace.name.lowercase().contains(q) }
}

internal fun insertMentionToken(
    text: String,
    trigger: MentionTrigger,
    option: GroupMentionOption,
): String {
    val before = text.substring(0, trigger.startIndex)
    val after = text.substring(trigger.endIndex)
    val token = "@${option.insertName} "
    return before + token + after
}

internal fun extractMentionTargets(
    text: String,
    options: List<GroupMentionOption>,
): List<String> {
    if (text.isBlank() || options.isEmpty()) return emptyList()
    val sorted = options.sortedByDescending { it.insertName.length }
    val matched = linkedSetOf<String>()
    for (opt in sorted) {
        val token = "@${opt.insertName}"
        var idx = text.indexOf(token, ignoreCase = false)
        while (idx >= 0) {
            val end = idx + token.length
            val leftOk = idx == 0 || text[idx - 1].isWhitespace()
            val rightOk = end == text.length || text[end].isWhitespace() || text[end] in ",.;:!?，。；：！？"
            if (leftOk && rightOk) {
                matched += opt.ref
                break
            }
            idx = text.indexOf(token, startIndex = idx + 1, ignoreCase = false)
        }
    }
    return matched.toList()
}
