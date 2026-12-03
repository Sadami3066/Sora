package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoraDrawerEntriesTest {
    private val localHome = RuntimeWorkspace(id = "home", name = "PI", cwd = "/bots/home", isHome = true)
    private val localCustom = RuntimeWorkspace(id = "bot-1", name = "Research", cwd = "/bots/bot-1")

    private fun remoteWorkspace(
        deviceId: String = "phone-b",
        deviceName: String = "Backup Phone",
        botId: String = "home",
        botName: String = "PI",
        online: Boolean = true,
        devicePlatform: String = "",
    ) = RuntimeWorkspace(
        id = "remote:$deviceId:$botId",
        name = botName,
        cwd = "/remote/$deviceId/$botId",
        remote = RemoteBotRef(
            deviceId = deviceId,
            deviceName = deviceName,
            devicePlatform = devicePlatform,
            botId = botId,
            botName = botName,
            online = online,
        ),
    )

    @Test
    fun emitsLocalWorkspacesFlatUnderHeaderWithFirstMarker() {
        val result = buildDrawerEntries(workspaces = listOf(localHome, localCustom))

        assertEquals(DrawerEntry.WorkspacesHeader, result.first())
        val entries = result.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf("home", "bot-1"), entries.map { it.workspace.id })
        assertEquals(listOf(true, false), entries.map { it.first })
        assertTrue(result.filterIsInstance<DrawerEntry.RemoteDeviceHeader>().isEmpty())
    }

    @Test
    fun remoteWorkspacesUseFlatBotEntriesUnderDeviceHeader() {
        val remote = remoteWorkspace(online = true, botId = "ops", botName = "Ops")
        val result = buildDrawerEntries(workspaces = listOf(localCustom, remote))

        assertEquals(
            listOf(localCustom.id, remote.id),
            result.filterIsInstance<DrawerEntry.WorkspaceEntry>().map { it.workspace.id },
        )
        assertEquals(listOf("phone-b"), result.filterIsInstance<DrawerEntry.RemoteDeviceHeader>().map { it.deviceId })
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }

    @Test
    fun offlineRemoteDeviceCollapsesByDefaultAndExpandsWhenRequested() {
        val remote = remoteWorkspace(online = false)
        val collapsedResult = buildDrawerEntries(workspaces = listOf(remote))
        val header = collapsedResult.filterIsInstance<DrawerEntry.RemoteDeviceHeader>().single()
        assertEquals(false, header.online)
        assertEquals(false, header.expanded)
        assertTrue(collapsedResult.filterIsInstance<DrawerEntry.WorkspaceEntry>().isEmpty())

        val expandedResult = buildDrawerEntries(
            workspaces = listOf(remote),
            expandedOfflineRemoteDeviceIds = setOf("phone-b"),
        )
        val expandedHeader = expandedResult.filterIsInstance<DrawerEntry.RemoteDeviceHeader>().single()
        assertEquals(true, expandedHeader.expanded)
        assertEquals(listOf(remote.id), expandedResult.filterIsInstance<DrawerEntry.WorkspaceEntry>().map { it.workspace.id })
    }

    @Test
    fun groupsThreePhonesOnlineFirstAlphabeticallyWithQuickCreateAndUniqueKeys() {
        val offlinePhone = remoteWorkspace("dev-off", "Aaron Tablet", online = false)
        val zetaPhone = remoteWorkspace("dev-zeta", "Zeta Phone", online = true)
        val alphaPhone = remoteWorkspace("dev-alpha", "Alpha Phone", online = true)
        val result = buildDrawerEntries(
            workspaces = listOf(localHome, offlinePhone, zetaPhone, alphaPhone),
            collapsedOnlineRemoteDeviceIds = setOf("dev-zeta"),
            canCreateRemoteBotDeviceIds = setOf("dev-alpha", "dev-zeta", "dev-off"),
        )

        val headers = result.filterIsInstance<DrawerEntry.RemoteDeviceHeader>()
        assertEquals(listOf("dev-alpha", "dev-zeta", "dev-off"), headers.map { it.deviceId })
        assertEquals(listOf(true, false, false), headers.map { it.expanded })
        assertEquals(listOf(true, true, false), headers.map { it.canCreateBot })
        assertEquals(
            listOf("home", "remote:dev-alpha:home"),
            result.filterIsInstance<DrawerEntry.WorkspaceEntry>().map { it.workspace.id },
        )
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }
}
