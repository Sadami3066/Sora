package io.github.sadami3066.sora.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRoutesTest {
    private val allDestinations = listOf(
        AppDestination.Chat,
        AppDestination.Settings,
        AppDestination.Providers,
        AppDestination.ProviderDetail("deepseek"),
        AppDestination.BotCreate(),
        AppDestination.BotCreate("dev-1"),
        AppDestination.BotArchives("home"),
        AppDestination.Mcp,
        AppDestination.SystemAccess,
        AppDestination.Personalization,
        AppDestination.Fonts,
        AppDestination.ChatSettings,
        AppDestination.Privacy,
        AppDestination.AndroidSettings,
        AppDestination.AgentSettings,
        AppDestination.MemorySettings,
        AppDestination.WebSearch,
        AppDestination.Skills,
        AppDestination.Timers,
        AppDestination.Plugins,
        AppDestination.Relay,
        AppDestination.Miniapp,
        AppDestination.MiniappDetail("demo-miniapp"),
        AppDestination.PluginPage("demo-plugin", "home"),
        AppDestination.WorkspaceSettings("workspace-1"),
        AppDestination.SuperTeam,
        AppDestination.GroupCreate,
        AppDestination.GroupChat("grp-1"),
        AppDestination.GroupMemberChat("grp-1", "bot-1"),
        AppDestination.GroupSettings("grp-1"),
    )
    private val detailDestinations = allDestinations.filter {
        it is AppDestination.PluginPage ||
            it is AppDestination.MiniappDetail
    }
    private val rootDestinations = allDestinations - detailDestinations.toSet()

    @Test
    fun allRoutesRoundTripThroughRouteKey() {
        assertEquals(30, allDestinations.size)
        allDestinations.forEach { assertEquals(it, AppDestination.fromRouteKey(it.routeKey)) }
    }

    @Test
    fun agentSettingsRouteUsesSettingsAgentKey() {
        assertEquals("settings/agent", AppDestination.AgentSettings.routeKey)
        assertEquals(AppDestination.AgentSettings, AppDestination.fromRouteKey("settings/agent"))
        assertEquals(listOf(AppDestination.AgentSettings), deepLinkStack(AppDestination.AgentSettings))
    }

    @Test
    fun routeSpecKeepsRouteKeyAndDepthForEveryRoute() {
        allDestinations.forEach { destination ->
            val spec = routeSpec(destination)
            assertEquals(destination.routeKey, spec.routeKey)
            assertEquals(destination.depth, spec.depth)
            assertEquals(spec, routeSpec(destination.routeKey))
        }
    }

    @Test
    fun detailRoutesDeclareParentRouteKey() {
        assertEquals("plugins", routeSpec(AppDestination.PluginPage("demo-plugin", "home")).parentRouteKey)
        assertEquals("miniapp", routeSpec(AppDestination.MiniappDetail("demo-miniapp")).parentRouteKey)
    }

    @Test
    fun rootRoutesDeclareNoParentRouteKey() {
        rootDestinations.forEach { assertNull(routeSpec(it).parentRouteKey) }
    }

    @Test
    fun pluginPageDeepLinkAddsPluginsParent() {
        assertEquals(
            listOf(AppDestination.Plugins, AppDestination.PluginPage("demo-plugin", "home")),
            deepLinkStack(AppDestination.PluginPage("demo-plugin", "home")),
        )
    }

    @Test
    fun miniappDetailDeepLinkAddsMiniappParent() {
        assertEquals(
            listOf(AppDestination.Miniapp, AppDestination.MiniappDetail("demo-miniapp")),
            deepLinkStack(AppDestination.MiniappDetail("demo-miniapp")),
        )
    }

    @Test
    fun rootRoutesDeepLinkToSingleEntry() {
        rootDestinations.forEach { assertEquals(listOf(it), deepLinkStack(it)) }
    }

    @Test
    fun unknownRouteKeyHasNoSpecAndEmptyDeepLinkStack() {
        assertNull(routeSpec("bogus/route"))
        assertTrue(deepLinkStack("bogus/route").isEmpty())
        assertNotNull(routeSpec(AppDestination.Chat.routeKey))
    }

    @Test
    fun remoteFilesRouteRoundTripsWithSpecialCharactersAndRejectsMalformedKeys() {
        val destination = AppDestination.RemoteFiles(
            deviceId = "dev-1",
            deviceName = "MacBook / Pro",
            botId = "pi",
            botName = "Sora",
        )
        assertEquals(destination, AppDestination.fromRouteKey(destination.routeKey))
        assertNull(AppDestination.fromRouteKey("remote-files/only-one"))
        assertNull(AppDestination.fromRouteKey("remote-files/a/b/c"))
    }

    @Test
    fun superAndBotRoutesRoundTripCleanly() {
        assertEquals(AppDestination.SuperTeam, AppDestination.fromRouteKey("super/team"))
        assertEquals(AppDestination.BotCreate(), AppDestination.fromRouteKey("bots/create"))
        val remoteCreate = AppDestination.BotCreate("dev-a/b")
        assertEquals(remoteCreate, AppDestination.fromRouteKey(remoteCreate.routeKey))
        val archives = AppDestination.BotArchives("remote:dev-1:bot-1")
        assertEquals(archives, AppDestination.fromRouteKey(archives.routeKey))
        assertNull(AppDestination.fromRouteKey("bots//archives"))
    }
}
