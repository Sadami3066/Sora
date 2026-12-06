package io.github.sadami3066.sora.ui.common

import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime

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
