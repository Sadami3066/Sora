package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import org.junit.Assert.assertEquals
import org.junit.Test

class SoraDrawerEntriesTest {
    private val localHome = RuntimeWorkspace(id = "home", name = "Sora", cwd = "/bots/home", isHome = true)
    private val localCustom = RuntimeWorkspace(id = "bot-1", name = "Research", cwd = "/bots/bot-1")

    private fun remoteWorkspace(
        deviceId: String = "phone-b",
        deviceName: String = "Backup Phone",
        botId: String = "home",
        botName: String = "Helper",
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
    }

    @Test
    fun remoteAndLocalBotsAppearInOneFlatListWithoutDeviceHeaders() {
        val remote = remoteWorkspace(online = true, botId = "ops", botName = "Ops")
        val result = buildDrawerEntries(workspaces = listOf(localCustom, remote))

        assertEquals(DrawerEntry.WorkspacesHeader, result.first())
        val entries = result.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf(localCustom.id, remote.id), entries.map { it.workspace.id })
        assertEquals(listOf(true, false), entries.map { it.first })
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }

    @Test
    fun ordersOnlineRemotesBeforeOfflineAndKeepsAllVisible() {
        val offlinePhone = remoteWorkspace("dev-off", "Aaron Tablet", online = false)
        val zetaPhone = remoteWorkspace("dev-zeta", "Zeta Phone", online = true)
        val alphaPhone = remoteWorkspace("dev-alpha", "Alpha Phone", online = true)
        val result = buildDrawerEntries(
            workspaces = listOf(localHome, offlinePhone, zetaPhone, alphaPhone),
        )

        assertEquals(
            listOf("home", "remote:dev-alpha:home", "remote:dev-zeta:home", "remote:dev-off:home"),
            result.filterIsInstance<DrawerEntry.WorkspaceEntry>().map { it.workspace.id },
        )
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }
}
