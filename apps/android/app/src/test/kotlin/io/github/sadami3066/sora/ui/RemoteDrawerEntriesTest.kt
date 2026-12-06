package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteDrawerEntriesTest {
    private val remoteWorkspace = RuntimeWorkspace(
        id = "remote:dev-1:bot-1",
        name = "Helper Bot",
        cwd = "/tmp/remote/dev-1/bot-1",
        remote = RemoteBotRef(
            deviceId = "dev-1",
            deviceName = "Backup Phone",
            devicePlatform = "android",
            botId = "bot-1",
            botName = "Helper Bot",
            online = true,
        ),
    )

    @Test
    fun relayOfflineStillListsRemoteBotsFlatForStatusVisibility() {
        val onlineSecond = remoteWorkspace.copy(
            id = "remote:dev-2:bot-2",
            name = "Alpha Bot",
            remote = remoteWorkspace.remote!!.copy(deviceId = "dev-2", deviceName = "Alpha", botId = "bot-2", botName = "Alpha Bot"),
        )
        val entries = buildDrawerEntries(
            workspaces = listOf(remoteWorkspace, onlineSecond),
            relayOnline = false,
        )

        val bots = entries.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf("remote:dev-2:bot-2", "remote:dev-1:bot-1"), bots.map { it.workspace.id })
        assertEquals(listOf(true, false), bots.map { it.first })
    }

    @Test
    fun keepsBlankDeviceNameBotsWithUniqueKeysInFlatList() {
        val namelessOffline = remoteWorkspace.copy(
            remote = remoteWorkspace.remote!!.copy(deviceName = "", online = false),
        )
        val entries = buildDrawerEntries(
            workspaces = listOf(namelessOffline),
            relayOnline = true,
        )

        val bots = entries.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf("remote:dev-1:bot-1"), bots.map { it.workspace.id })
        assertEquals(listOf(true), bots.map { it.first })
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
    }
}
