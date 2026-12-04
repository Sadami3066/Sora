package io.github.sadami3066.sora.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.data.relay.RelayLiveState
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.ui.groups.GroupChatScreen
import io.github.sadami3066.sora.ui.groups.GroupCreateScreen
import io.github.sadami3066.sora.ui.groups.GroupSettingsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.sadami3066.sora.ui.mcp.McpScreen
import io.github.sadami3066.sora.ui.navigation.routes.AgentSettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.AndroidSettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.BotArchivesRoute
import io.github.sadami3066.sora.ui.navigation.routes.BotCreateRoute
import io.github.sadami3066.sora.ui.navigation.routes.ChatSettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.CustomProviderEditorRoute
import io.github.sadami3066.sora.ui.navigation.routes.FilesRoute
import io.github.sadami3066.sora.ui.navigation.routes.FontsRoute
import io.github.sadami3066.sora.ui.navigation.routes.MemoryRoute
import io.github.sadami3066.sora.ui.navigation.routes.MemorySettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.MiniappDetailRoute
import io.github.sadami3066.sora.ui.navigation.routes.MiniappRoute
import io.github.sadami3066.sora.ui.navigation.routes.PersonalizationRoute
import io.github.sadami3066.sora.ui.navigation.routes.PluginPageRoute
import io.github.sadami3066.sora.ui.navigation.routes.PluginsRoute
import io.github.sadami3066.sora.ui.navigation.routes.ProviderDetailRoute
import io.github.sadami3066.sora.ui.navigation.routes.ProvidersRoute
import io.github.sadami3066.sora.ui.navigation.routes.RelayRoute
import io.github.sadami3066.sora.ui.navigation.routes.RemoteFilesRoute
import io.github.sadami3066.sora.ui.navigation.routes.ScanSettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.SettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.SoftwareUpdateRoute
import io.github.sadami3066.sora.ui.navigation.routes.SuperSettingsRoute
import io.github.sadami3066.sora.ui.navigation.routes.SystemAccessRoute
import io.github.sadami3066.sora.ui.navigation.routes.ThemeRoute
import io.github.sadami3066.sora.ui.navigation.routes.TimersRoute
import io.github.sadami3066.sora.ui.navigation.routes.WebSearchRoute
import io.github.sadami3066.sora.ui.navigation.routes.WorkspaceSettingsRoute
import io.github.sadami3066.sora.ui.settings.AgreementScreen
import io.github.sadami3066.sora.ui.skills.SkillsScreen
import io.github.sadami3066.sora.ui.superagent.SuperTeamScreen

data class RouteSpec(
    val routeKey: String,
    val depth: Int,
    val parentRouteKey: String?,
)

private const val PLUGIN_DETAIL_PREFIX = "plugins/"
private const val MINIAPP_DETAIL_PREFIX = "miniapp/"

fun parentRouteKey(routeKey: String): String? = when {
    routeKey.startsWith(PLUGIN_DETAIL_PREFIX) -> "plugins"
    routeKey.startsWith(MINIAPP_DETAIL_PREFIX) -> "miniapp"
    else -> null
}

fun routeSpec(destination: AppDestination): RouteSpec =
    RouteSpec(destination.routeKey, destination.depth, parentRouteKey(destination.routeKey))

fun routeSpec(routeKey: String): RouteSpec? = AppDestination.fromRouteKey(routeKey)?.let(::routeSpec)

fun deepLinkStack(destination: AppDestination): List<AppDestination> {
    val parent = parentRouteKey(destination.routeKey)?.let(AppDestination::fromRouteKey)
    return if (parent == null) listOf(destination) else listOf(parent, destination)
}

fun deepLinkStack(routeKey: String): List<AppDestination> =
    AppDestination.fromRouteKey(routeKey)?.let(::deepLinkStack).orEmpty()

@Composable
internal fun AppRouteContent(destination: AppDestination, host: AppRouteHost) {
    val dependencies = host.dependencies
    val onBack = host::back
    when (destination) {
        AppDestination.Chat -> Box(Modifier.fillMaxSize())

        is AppDestination.Files -> FilesRoute(
            rootPath = destination.rootPath,
            initialDeviceId = destination.deviceId,
            dependencies = dependencies,
            selfDeviceId = host.selfDeviceId,
            localDeviceName = host.localDeviceName,
            onOpenFile = host.onOpenFile,
            onBack = onBack,
        )

        is AppDestination.RemoteFiles -> RemoteFilesRoute(
            destination = destination,
            dependencies = dependencies,
            onBack = onBack,
        )

        AppDestination.Settings -> SettingsRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            scope = host.scope,
            ui = host.ui,
            onBack = onBack,
        )

        AppDestination.Providers -> ProvidersRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            configuredProviderIds = host.ui.configuredProviderIds,
            onBack = onBack,
        )

        is AppDestination.CustomProviderEditor -> CustomProviderEditorRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            providerId = destination.id,
            onBack = onBack,
        )

        AppDestination.SystemAccess -> SystemAccessRoute(dependencies, host.scope, onBack)

        AppDestination.AndroidSettings -> AndroidSettingsRoute(dependencies, host.scope, onBack)

        AppDestination.AgentSettings -> AgentSettingsRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            configuredProviderIds = host.ui.configuredProviderIds,
            onBack = onBack,
        )

        AppDestination.SuperSettings -> SuperSettingsRoute(
            dependencies = dependencies,
            scope = host.scope,
            onBack = onBack,
            onOpenTeam = { host.navigator.push(AppDestination.SuperTeam) },
        )

        AppDestination.MemorySettings -> MemorySettingsRoute(
            dependencies = dependencies,
            scope = host.scope,
            configuredProviderIds = host.ui.configuredProviderIds,
            onBack = onBack,
        )

        AppDestination.WebSearch -> WebSearchRoute(dependencies, onBack)

        AppDestination.Update -> SoftwareUpdateRoute(dependencies, onBack)

        AppDestination.Personalization -> PersonalizationRoute(dependencies, host.scope, onBack)

        AppDestination.Privacy -> AgreementScreen(onBack = onBack)

        AppDestination.Theme -> ThemeRoute(dependencies, onBack)

        AppDestination.Fonts -> FontsRoute(host.ui, onBack)

        AppDestination.ChatSettings -> ChatSettingsRoute(dependencies, host.scope, onBack)

        AppDestination.Scan -> ScanSettingsRoute(onBack = onBack)

        is AppDestination.ProviderDetail -> ProviderDetailRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            providerId = destination.id,
            configuredProviderIds = host.ui.configuredProviderIds,
            onBack = onBack,
        )

        AppDestination.Mcp -> McpScreen(
            store = dependencies.mcpConfigStore,
            probe = dependencies.mcpServerProbe,
            oauth = dependencies.mcpOAuthService,
            marketRepository = dependencies.marketRepository,
            onBack = onBack,
            onReloadSessions = { dependencies.host.reloadMcp() },
            onReconnect = { server -> dependencies.host.reconnectMcp(server) },
        )

        AppDestination.Plugins -> PluginsRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            onBack = onBack,
            pendingImportUri = host.pluginImportUri,
            onPendingImportHandled = host.onPluginImportHandled,
        )

        is AppDestination.PluginPage -> PluginPageRoute(
            destination = destination,
            manager = dependencies.pluginManager,
            onBack = onBack,
        )

        is AppDestination.BotCreate -> BotCreateRoute(
            dependencies = dependencies,
            chatViewModel = host.chatViewModel,
            workspaces = host.chat.workspaces,
            initialTargetDeviceId = destination.initialTargetDeviceId,
            onSelectBot = host.onSelectBot,
            onBack = onBack,
        )

        is AppDestination.BotArchives -> BotArchivesRoute(
            dependencies = dependencies,
            chatViewModel = host.chatViewModel,
            workspaces = host.chat.workspaces,
            botId = destination.botId,
            onSelectBot = host.onSelectBot,
            onOpenChat = host.onOpenChat,
            onBack = onBack,
        )

        AppDestination.Skills -> SkillsScreen(
            repository = dependencies.skillRepository,
            marketRepository = dependencies.marketRepository,
            onBack = onBack,
        )

        AppDestination.Timers -> TimersRoute(
            dependencies = dependencies,
            initialTargetBotId = if (host.ui.isSoraActive) {
                SuperRuntime.SORA_TIMER_TARGET
            } else {
                host.chat.currentWorkspaceId
            },
            onSelectSora = host.onSelectSora,
            onSelectBot = host.onSelectBot,
            navigator = host.navigator,
            onBack = onBack,
        )

        AppDestination.Memory -> MemoryRoute(
            dependencies = dependencies,
            chatViewModel = host.chatViewModel,
            navigator = host.navigator,
            onBack = onBack,
        )

        AppDestination.Relay -> RelayRoute(
            dependencies = dependencies,
            onBack = onBack,
        )

        is AppDestination.WorkspaceSettings -> WorkspaceSettingsRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            chatViewModel = host.chatViewModel,
            workspaces = host.chat.workspaces,
            workspaceId = destination.workspaceId,
            configuredProviderIds = host.ui.configuredProviderIds,
            globalModelConfig = host.ui.modelConfig,
            onUpdateProfile = host.chatViewModel::updateWorkspaceProfile,
            onUpdateDefaultModel = host.chatViewModel::updateWorkspaceDefaultModel,
            onRenameWorkspace = host.chatViewModel::renameWorkspace,
            onBack = onBack,
        )

        AppDestination.Miniapp -> MiniappRoute(
            dependencies = dependencies,
            navigator = host.navigator,
            onOpenMiniappCreate = host.onOpenMiniappCreate,
            onBack = onBack,
        )

        is AppDestination.MiniappDetail -> MiniappDetailRoute(
            dependencies = dependencies,
            creationId = destination.id,
            onBack = onBack,
        )

        AppDestination.SuperTeam -> SuperTeamScreen(
            superRuntime = dependencies.superRuntime,
            onBack = onBack,
        )

        AppDestination.GroupCreate -> {
            val coordinator = dependencies.groupCoordinator
            val groupsFlow = remember(coordinator) { coordinator?.groups ?: MutableStateFlow(emptyList<ProjectGroup>()) }
            val groups by groupsFlow.collectAsStateWithLifecycle()
            val remoteDevices by dependencies.remoteTransport.devices.collectAsStateWithLifecycle()
            GroupCreateScreen(
                coordinator = coordinator,
                workspaces = host.chat.workspaces,
                groups = groups,
                selfDeviceId = host.selfDeviceId,
                localDeviceName = host.localDeviceName,
                remoteDevices = remoteDevices,
                localDeviceFileSystem = dependencies.localDeviceFileSystem,
                remoteFileClient = dependencies.remoteFileClient,
                onCreated = { groupId ->
                    host.onSelectGroup(groupId)
                },
                onBack = onBack,
            )
        }

        is AppDestination.GroupMemberChat -> Box(Modifier.fillMaxSize())

        is AppDestination.GroupChat -> {
            val coordinator = dependencies.groupCoordinator
            val groupsFlow = remember(coordinator) { coordinator?.groups ?: MutableStateFlow(emptyList<ProjectGroup>()) }
            val groups by groupsFlow.collectAsStateWithLifecycle()
            val relayState by dependencies.relayLive.state.collectAsStateWithLifecycle()
            val group = groups.firstOrNull { it.id == destination.groupId }
            GroupChatScreen(
                group = group,
                coordinator = coordinator,
                workspaces = host.chat.workspaces,
                selfDeviceId = host.selfDeviceId,
                localDeviceName = host.localDeviceName,
                relayState = relayState,
                remoteTransport = dependencies.remoteTransport,
                remoteArtifactClient = dependencies.remoteArtifactClient,
                onOpenMemberBot = host.onOpenBotFromGroup,
                onOpenWorkingDir = { devId, path ->
                    host.navigator.push(
                        AppDestination.Files(
                            rootPath = path,
                            deviceId = devId.takeIf { it.isNotBlank() && it != host.selfDeviceId && it != "local" },
                        ),
                    )
                },
                onOpenSettings = { groupId -> host.navigator.push(AppDestination.GroupSettings(groupId)) },
                onOpenFile = host.onOpenFile,
                onBack = onBack,
            )
        }

        is AppDestination.GroupSettings -> {
            val coordinator = dependencies.groupCoordinator
            val groupsFlow = remember(coordinator) { coordinator?.groups ?: MutableStateFlow(emptyList<ProjectGroup>()) }
            val groups by groupsFlow.collectAsStateWithLifecycle()
            val remoteDevices by dependencies.remoteTransport.devices.collectAsStateWithLifecycle()
            val group = groups.firstOrNull { it.id == destination.groupId }
            GroupSettingsScreen(
                group = group,
                coordinator = coordinator,
                workspaces = host.chat.workspaces,
                groups = groups,
                selfDeviceId = host.selfDeviceId,
                localDeviceName = host.localDeviceName,
                remoteDevices = remoteDevices,
                localDeviceFileSystem = dependencies.localDeviceFileSystem,
                remoteFileClient = dependencies.remoteFileClient,
                onDisbanded = { host.onSelectBot(AgentRuntimeHost.HOME_ID) },
                onBack = onBack,
            )
        }
    }
}
