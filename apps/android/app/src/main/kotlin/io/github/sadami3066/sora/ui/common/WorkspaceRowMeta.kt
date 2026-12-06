package io.github.sadami3066.sora.ui.common

import io.github.sadami3066.sora.runtime.RuntimeWorkspace

internal enum class WorkspaceMenuAction {
    RESET_SESSION,
    FILES,
    RENAME,
    PIN,
    SETTINGS,
    DELETE,
}

internal data class WorkspaceRowMeta(
    val selectable: Boolean,
    val canResetSession: Boolean,
    val manageable: Boolean,
    val sourceDevice: String?,
    val offline: Boolean,
)

internal fun workspaceRowMeta(workspace: RuntimeWorkspace): WorkspaceRowMeta {
    val remote = workspace.remote
    return WorkspaceRowMeta(
        selectable = true,
        canResetSession = remote?.online != false,
        manageable = remote == null,
        sourceDevice = remote?.deviceName,
        offline = remote != null && !remote.online,
    )
}

internal fun workspaceMenuActions(
    workspace: RuntimeWorkspace,
    supportsBotManage: Boolean = false,
    supportsWorkspaceFiles: Boolean = false,
    supportsBotControls: Boolean = false,
    supportsBotCapabilities: Boolean = false,
): List<WorkspaceMenuAction> {
    val meta = workspaceRowMeta(workspace)
    val remote = workspace.remote
    val isProtectedDefault = remote?.botId == "home"
    val canOpenRemoteSettings = remote != null &&
        remote.online &&
        (supportsBotManage || supportsBotCapabilities || supportsBotControls)
    return buildList {
        if (meta.canResetSession) add(WorkspaceMenuAction.RESET_SESSION)
        if (meta.manageable || (remote != null && remote.online && supportsWorkspaceFiles)) {
            add(WorkspaceMenuAction.FILES)
        }
        if (meta.manageable) add(WorkspaceMenuAction.RENAME)
        add(WorkspaceMenuAction.PIN)
        if (meta.manageable || canOpenRemoteSettings) add(WorkspaceMenuAction.SETTINGS)
        val canDeleteRemote = remote != null && remote.online && supportsBotManage && !isProtectedDefault
        if ((!workspace.isHome && meta.manageable) || canDeleteRemote) {
            add(WorkspaceMenuAction.DELETE)
        }
    }
}
