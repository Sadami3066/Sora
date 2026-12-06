package io.github.sadami3066.sora.ui.common

import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceRowMetaTest {
    private val local = RuntimeWorkspace(id = "ws-1", name = "Work", cwd = "/work")

    private fun remote(online: Boolean) = RuntimeWorkspace(
        id = "remote:phone-b:home",
        name = "PI",
        cwd = "/remote/phone-b/home",
        remote = RemoteBotRef(
            deviceId = "phone-b",
            deviceName = "Backup Phone",
            botId = "home",
            botName = "PI",
            online = online,
        ),
    )

    @Test
    fun localWorkspaceIsSelectableAndResettable() {
        val meta = workspaceRowMeta(local)

        assertEquals(true, meta.selectable)
        assertEquals(true, meta.canResetSession)
        assertEquals(true, meta.manageable)
        assertEquals(false, meta.offline)
        assertNull(meta.sourceDevice)
    }

    @Test
    fun onlineRemoteWorkspaceIsSelectableButNotManageable() {
        val meta = workspaceRowMeta(remote(online = true))

        assertEquals(true, meta.selectable)
        assertEquals(true, meta.canResetSession)
        assertEquals(false, meta.manageable)
        assertEquals(false, meta.offline)
        assertEquals("Backup Phone", meta.sourceDevice)
    }

    @Test
    fun offlineRemoteWorkspaceStaysSelectableButCannotResetSessions() {
        val meta = workspaceRowMeta(remote(online = false))

        assertEquals(true, meta.selectable)
        assertEquals(false, meta.canResetSession)
        assertEquals(false, meta.manageable)
        assertEquals(true, meta.offline)
        assertEquals("Backup Phone", meta.sourceDevice)
    }

    @Test
    fun menuActionsFollowWorkspaceKind() {
        val localHome = RuntimeWorkspace(id = "home", name = "PI", cwd = "/home", isHome = true)

        assertEquals(
            listOf(
                WorkspaceMenuAction.RESET_SESSION,
                WorkspaceMenuAction.FILES,
                WorkspaceMenuAction.RENAME,
                WorkspaceMenuAction.PIN,
                WorkspaceMenuAction.SETTINGS,
                WorkspaceMenuAction.DELETE,
            ),
            workspaceMenuActions(local),
        )
        assertEquals(
            listOf(
                WorkspaceMenuAction.RESET_SESSION,
                WorkspaceMenuAction.FILES,
                WorkspaceMenuAction.RENAME,
                WorkspaceMenuAction.PIN,
                WorkspaceMenuAction.SETTINGS,
            ),
            workspaceMenuActions(localHome),
        )
        assertEquals(
            listOf(WorkspaceMenuAction.RESET_SESSION, WorkspaceMenuAction.PIN),
            workspaceMenuActions(remote(online = true)),
        )
        assertEquals(listOf(WorkspaceMenuAction.PIN), workspaceMenuActions(remote(online = false)))
    }

    @Test
    fun remoteMenuActionsFollowPeerCapabilitiesAndDefaultProtection() {
        val defaultPi = remote(online = true)
        val customRemote = defaultPi.copy(
            id = "remote:phone-b:research",
            name = "Research",
            remote = defaultPi.remote!!.copy(botId = "research", botName = "Research"),
        )
        val offlineCustom = customRemote.copy(remote = customRemote.remote!!.copy(online = false))

        assertEquals(
            listOf(
                WorkspaceMenuAction.RESET_SESSION,
                WorkspaceMenuAction.FILES,
                WorkspaceMenuAction.PIN,
                WorkspaceMenuAction.SETTINGS,
            ),
            workspaceMenuActions(
                defaultPi,
                supportsBotManage = true,
                supportsWorkspaceFiles = true,
                supportsBotControls = true,
            ),
        )
        assertEquals(
            listOf(
                WorkspaceMenuAction.RESET_SESSION,
                WorkspaceMenuAction.FILES,
                WorkspaceMenuAction.PIN,
                WorkspaceMenuAction.SETTINGS,
                WorkspaceMenuAction.DELETE,
            ),
            workspaceMenuActions(
                customRemote,
                supportsBotManage = true,
                supportsWorkspaceFiles = true,
                supportsBotControls = true,
                supportsBotCapabilities = true,
            ),
        )
        assertEquals(
            listOf(
                WorkspaceMenuAction.RESET_SESSION,
                WorkspaceMenuAction.PIN,
                WorkspaceMenuAction.SETTINGS,
            ),
            workspaceMenuActions(
                customRemote,
                supportsBotCapabilities = true,
            ),
        )
        assertEquals(
            listOf(WorkspaceMenuAction.PIN),
            workspaceMenuActions(
                offlineCustom,
                supportsBotManage = true,
                supportsWorkspaceFiles = true,
                supportsBotControls = true,
                supportsBotCapabilities = true,
            ),
        )
    }
}
