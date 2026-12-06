package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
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
    fun emitsEmptyGroupActionBeforeWorkspacesHeaderWhenNoGroups() {
        val result = buildDrawerEntries(workspaces = listOf(localHome, localCustom))

        assertEquals(
            listOf(
                DrawerEntry.GroupsHeader,
                DrawerEntry.EmptyGroupAction,
                DrawerEntry.WorkspacesHeader,
            ),
            result.take(3),
        )
        val entries = result.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf("home", "bot-1"), entries.map { it.workspace.id })
        assertEquals(listOf(true, false), entries.map { it.first })
    }

    @Test
    fun remoteAndLocalBotsAppearInOneFlatListWithoutDeviceHeaders() {
        val remote = remoteWorkspace(online = true, botId = "ops", botName = "Ops")
        val result = buildDrawerEntries(workspaces = listOf(localCustom, remote))

        assertEquals(DrawerEntry.GroupsHeader, result.first())
        val entries = result.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf(localCustom.id, remote.id), entries.map { it.workspace.id })
        assertEquals(listOf(true, false), entries.map { it.first })
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }

    @Test
    fun ordersPinnedOnlineAndMostRecentBotsAndFormatsTimestamps() {
        val offlinePhone = remoteWorkspace("dev-off", "Aaron Tablet", online = false)
        val zetaPhone = remoteWorkspace("dev-zeta", "Zeta Phone", online = true)
            .copy(lastMessagePreview = "Recent reply", lastMessageAt = 2_000L)
        val alphaPhone = remoteWorkspace("dev-alpha", "Alpha Phone", online = true)
            .copy(lastMessageAt = 1_000L)
        val pinnedOffline = remoteWorkspace("dev-pin", "Pinned Offline", online = false)
        val result = buildDrawerEntries(
            workspaces = listOf(localHome, offlinePhone, alphaPhone, zetaPhone, pinnedOffline),
            pinnedWorkspaceIds = setOf(pinnedOffline.id),
        )

        assertEquals(
            listOf(
                pinnedOffline.id,
                zetaPhone.id,
                alphaPhone.id,
                localHome.id,
                offlinePhone.id,
            ),
            result.filterIsInstance<DrawerEntry.WorkspaceEntry>().map { it.workspace.id },
        )
        assertEquals(result.size, result.map { it.key }.toSet().size)
        val nowMs = 1_764_800_000_000L
        assertEquals(
            "Yesterday",
            formatCompactRelativeTimestamp(
                timestamp = nowMs - 86_400_000L,
                yesterdayLabel = "Yesterday",
                nowMs = nowMs,
                zoneId = java.time.ZoneOffset.UTC,
            ),
        )
    }

    @Test
    fun hidesGroupedBotsOutsideKeepsHomeAndShowsGroupEntries() {
        val remoteOps = remoteWorkspace("pc-1", "Desktop", botId = "ops", botName = "Ops")
        val group = ProjectGroup(
            id = "grp-1",
            name = "Backend",
            memberBotRefs = listOf(
                SuperRuntime.canonicalBotRef("local", "bot-1"),
                SuperRuntime.canonicalBotRef("pc-1", "ops"),
                SuperRuntime.canonicalBotRef("local", "home"),
            ),
        )
        val result = buildDrawerEntries(
            workspaces = listOf(localHome, localCustom, remoteOps),
            groups = listOf(group),
            selfDeviceId = "local",
        )

        assertEquals(DrawerEntry.GroupsHeader, result.first())
        val groupEntries = result.filterIsInstance<DrawerEntry.GroupEntry>()
        assertEquals(listOf("grp-1"), groupEntries.map { it.group.id })
        val workspaceEntries = result.filterIsInstance<DrawerEntry.WorkspaceEntry>()
        assertEquals(listOf("home"), workspaceEntries.map { it.workspace.id })
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }
}
