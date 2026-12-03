package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun relayOfflineForcesRemoteGroupsOfflineAndSuppressesCreateButton() {
        val entries = buildDrawerEntries(
            workspaces = listOf(remoteWorkspace),
            relayOnline = false,
            canCreateRemoteBotDeviceIds = setOf("dev-1"),
        )

        val header = entries.filterIsInstance<DrawerEntry.RemoteDeviceHeader>().single()
        assertEquals(false, header.online)
        assertEquals(false, header.expanded)
        assertEquals(false, header.canCreateBot)
        assertEquals("android", header.devicePlatform)
        assertTrue(entries.filterIsInstance<DrawerEntry.WorkspaceEntry>().isEmpty())
    }

    @Test
    fun expandedOfflineDeviceStillShowsCachedRemoteBotsAndFallsBackBlankDeviceNameToId() {
        val namelessOffline = remoteWorkspace.copy(
            remote = remoteWorkspace.remote!!.copy(deviceName = "", online = false),
        )
        val entries = buildDrawerEntries(
            workspaces = listOf(namelessOffline),
            relayOnline = true,
            expandedOfflineRemoteDeviceIds = setOf("dev-1"),
        )

        val header = entries.filterIsInstance<DrawerEntry.RemoteDeviceHeader>().single()
        assertEquals("dev-1", header.deviceName)
        assertEquals(true, header.expanded)
        val bots = entries.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf("remote:dev-1:bot-1"), bots.map { it.workspace.id })
        assertEquals(listOf(true), bots.map { it.first })
    }
}
