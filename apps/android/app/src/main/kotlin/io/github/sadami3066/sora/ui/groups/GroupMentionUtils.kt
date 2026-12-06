package io.github.sadami3066.sora.ui.groups

import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.ProjectGroup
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
    val nameCounts = members.groupingBy { it.name.trim().lowercase() }.eachCount()
    val nameDeviceCounts = members.groupingBy { ws ->
        val dev = resolveDeviceDisplayLabel(ws, selfDeviceId, localDeviceName)
        "${ws.name.trim().lowercase()}::${dev.trim().lowercase()}"
    }.eachCount()
    val used = mutableMapOf<String, Int>()
    return members.map { ws ->
        val nameKey = ws.name.trim().lowercase()
        val devName = resolveDeviceDisplayLabel(ws, selfDeviceId, localDeviceName)
        val ndKey = "$nameKey::${devName.trim().lowercase()}"
        val dupName = (nameCounts[nameKey] ?: 0) > 1
        val dupSameDevice = (nameDeviceCounts[ndKey] ?: 0) > 1
        val rawBotId = ws.remote?.botId ?: ws.id
        val shortId = (if (rawBotId.length <= 8) rawBotId else rawBotId.takeLast(4)).ifBlank { ws.id.takeLast(4) }
        var insertName = when {
            dupSameDevice && devName.isNotBlank() -> "${ws.name} ($devName · #$shortId)"
            dupSameDevice -> "${ws.name} (#$shortId)"
            dupName && devName.isNotBlank() -> "${ws.name} ($devName)"
            else -> ws.name
        }
        val k = insertName.lowercase()
        val count = (used[k] ?: 0) + 1
        used[k] = count
        if (count > 1) {
            val baseSuffix = rawBotId.ifBlank { count.toString() }
            var candidate = "${ws.name} (#$baseSuffix)"
            if (used.containsKey(candidate.lowercase())) {
                candidate = "${ws.name} (#$baseSuffix-$count)"
            }
            insertName = candidate
            used[candidate.lowercase()] = (used[candidate.lowercase()] ?: 0) + 1
        }
        GroupMentionOption(
            ref = canonicalBotRefForWorkspace(ws, selfDeviceId),
            label = insertName,
            insertName = insertName,
            workspace = ws,
        )
    }
}

private fun resolveDeviceDisplayLabel(
    ws: RuntimeWorkspace,
    selfDeviceId: String,
    localDeviceName: String,
): String {
    val remote = ws.remote
    if (remote != null) {
        return remote.deviceName.trim().takeIf {
            it.isNotEmpty() &&
                it != "local" &&
                it != remote.deviceId &&
                it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
        } ?: ""
    }
    return localDeviceName.trim().takeIf {
        it.isNotEmpty() &&
            it != "local" &&
            it != selfDeviceId &&
            it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
    } ?: ""
}

private fun isAsciiWordOrDot(ch: Char): Boolean =
    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-' || ch == '.'

private fun isCjkChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x4E00..0x9FFF ||
        code in 0x3400..0x4DBF ||
        code in 0x3040..0x30FF ||
        code in 0xAC00..0xD7AF
}

private fun isValidMentionLeftBoundary(text: String, atIndex: Int): Boolean {
    if (atIndex <= 0) return true
    return !isAsciiWordOrDot(text[atIndex - 1])
}

private fun isValidMentionRightBoundary(text: String, endIndex: Int): Boolean {
    if (endIndex >= text.length) return true
    val next = text[endIndex]
    return next.isWhitespace() ||
        next in ".,!?;:()[]{}\"'，。！？；：（）【】、/" ||
        isCjkChar(next)
}

internal fun detectMentionTrigger(
    text: String,
    cursor: Int = text.length,
    options: List<GroupMentionOption> = emptyList(),
): MentionTrigger? {
    val safeCursor = cursor.coerceIn(0, text.length)
    val prefix = text.substring(0, safeCursor)
    val atIndex = prefix.lastIndexOf('@')
    if (atIndex < 0) return null
    if (!isValidMentionLeftBoundary(prefix, atIndex)) return null
    val query = prefix.substring(atIndex + 1)
    if (query.any { it == '\n' || it == '\r' || it == '@' }) return null
    if (query.any { it.isWhitespace() }) {
        if (options.isEmpty()) return null
        val qLower = query.lowercase()
        val matchesWithSpace = options.any { opt ->
            opt.label.lowercase().contains(qLower) || opt.workspace.name.lowercase().contains(qLower)
        }
        if (!matchesWithSpace) return null
    }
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
    boundRefs: Set<String> = emptySet(),
): List<String> {
    if (text.isBlank() || options.isEmpty()) return emptyList()
    val sorted = options.sortedByDescending { it.insertName.length }
    val spans = mutableListOf<IntRange>()
    val matched = linkedSetOf<String>()
    for (opt in sorted) {
        val token = "@${opt.insertName}"
        var idx = text.indexOf(token, ignoreCase = true)
        while (idx >= 0) {
            val end = idx + token.length
            val span = idx until end
            val overlaps = spans.any { existing -> span.first <= existing.last && span.last >= existing.first }
            if (!overlaps && isValidMentionLeftBoundary(text, idx) && isValidMentionRightBoundary(text, end)) {
                spans += span
                matched += opt.ref
                break
            }
            idx = text.indexOf(token, startIndex = idx + 1, ignoreCase = true)
        }
    }
    for (ref in boundRefs) {
        if (ref !in matched) {
            val opt = options.firstOrNull { it.ref == ref } ?: continue
            if (text.contains("@${opt.insertName}", ignoreCase = true)) {
                matched += ref
            }
        }
    }
    return matched.toList()
}

internal fun normalizedGroupedBotKeys(
    groups: List<ProjectGroup>,
    selfDeviceId: String,
): Set<String> {
    if (groups.isEmpty()) return emptySet()
    val cleanSelfId = selfDeviceId.trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
    val out = HashSet<String>()
    for (group in groups) {
        for (rawRef in group.memberBotRefs) {
            val trimmed = rawRef.trim()
            if (trimmed.isEmpty()) continue
            out += trimmed
            out += SuperRuntime.toCanonicalBotRef(trimmed, cleanSelfId)
            SuperRuntime.parseAnyBotRef(trimmed, cleanSelfId)?.let { (devId, botId) ->
                out += SuperRuntime.canonicalBotRef(devId, botId)
                if (devId == cleanSelfId || devId == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) {
                    out += SuperRuntime.canonicalBotRef(cleanSelfId, botId)
                    out += SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, botId)
                }
            }
        }
    }
    return out
}

internal fun isBlueprintGrouped(
    blueprint: BotBlueprint,
    groupedKeys: Set<String>,
    selfDeviceId: String,
): Boolean {
    if (groupedKeys.isEmpty()) return false
    if (blueprint.ref in groupedKeys) return true
    val canonical = SuperRuntime.canonicalBotRef(blueprint.deviceId, blueprint.botId)
    if (canonical in groupedKeys) return true
    val cleanSelfId = selfDeviceId.trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
    val isLocalDevice = blueprint.isOnDevice(cleanSelfId) || blueprint.isOnDevice(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID)
    return isLocalDevice && (
        SuperRuntime.canonicalBotRef(cleanSelfId, blueprint.botId) in groupedKeys ||
            SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, blueprint.botId) in groupedKeys
        )
}

internal fun isWorkspaceGrouped(
    workspace: RuntimeWorkspace,
    groupedKeys: Set<String>,
    selfDeviceId: String,
): Boolean {
    if (groupedKeys.isEmpty()) return false
    val cleanSelfId = selfDeviceId.trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
    val canonical = canonicalBotRefForWorkspace(workspace, cleanSelfId)
    if (canonical in groupedKeys) return true
    return workspace.remote == null &&
        SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, workspace.id) in groupedKeys
}

internal fun resolveGroupMemberWorkspaces(
    group: ProjectGroup,
    workspaces: List<RuntimeWorkspace>,
    selfDeviceId: String,
): List<RuntimeWorkspace> {
    if (group.memberBotRefs.isEmpty() || workspaces.isEmpty()) return emptyList()
    val cleanSelfId = selfDeviceId.trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
    val byRef = HashMap<String, RuntimeWorkspace>(workspaces.size * 2)
    for (ws in workspaces) {
        byRef[canonicalBotRefForWorkspace(ws, cleanSelfId)] = ws
        if (ws.remote == null) {
            byRef[SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, ws.id)] = ws
        }
    }
    return group.memberBotRefs.mapNotNull { rawRef ->
        val normalized = SuperRuntime.toCanonicalBotRef(rawRef.trim(), cleanSelfId)
        byRef[normalized] ?: byRef[rawRef.trim()]
    }
}
