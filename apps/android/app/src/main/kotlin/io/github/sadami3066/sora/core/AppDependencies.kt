package io.github.sadami3066.sora.core

import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.data.AgentDocStore
import io.github.sadami3066.sora.data.AppPreferences
import io.github.sadami3066.sora.data.CustomProviderStore
import io.github.sadami3066.sora.data.crash.CrashLogStore
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.DevPackageManager
import io.github.sadami3066.sora.data.HostFiles
import io.github.sadami3066.sora.data.LinuxSettingsStore
import io.github.sadami3066.sora.data.StorageMountStore
import io.github.sadami3066.sora.data.WorkspaceToolPolicyStore
import io.github.sadami3066.sora.data.OverlayEntryPreferences
import io.github.sadami3066.sora.data.PersonalizationStore
import io.github.sadami3066.sora.data.ShareStaging
import io.github.sadami3066.sora.data.SkillRepository
import io.github.sadami3066.sora.data.VoicePreferences
import io.github.sadami3066.sora.data.WebSearchSettingsStore
import io.github.sadami3066.sora.data.relay.RelayController
import io.github.sadami3066.sora.data.relay.RelayLive
import io.github.sadami3066.sora.data.update.UpdateManager
import io.github.sadami3066.sora.floating.FloatingWindowCaptureGate
import io.github.sadami3066.sora.market.MarketRepository
import io.github.sadami3066.sora.plugin.manager.PluginManagerFacade
import io.github.sadami3066.sora.host.AndroidHostAccessController
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.runtime.host.HostEnvironmentProvider
import io.github.sadami3066.sora.runtime.GoalService
import io.github.sadami3066.sora.runtime.JobRegistry
import io.github.sadami3066.sora.runtime.McpConfigStore
import io.github.sadami3066.sora.runtime.McpOAuthService
import io.github.sadami3066.sora.runtime.McpServerProbe
import io.github.sadami3066.sora.runtime.ModelSettings
import io.github.sadami3066.sora.runtime.ProviderDirectory
import io.github.sadami3066.sora.runtime.ProviderOAuthService
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.SdkCredentialStore
import io.github.sadami3066.sora.runtime.SkillCatalog
import io.github.sadami3066.sora.runtime.MiniappAgentService
import io.github.sadami3066.sora.runtime.MiniappStore
import io.github.sadami3066.sora.runtime.memory.MemoryAgentService
import io.github.sadami3066.sora.runtime.memory.MemoryPreferencesStore
import io.github.sadami3066.sora.runtime.memory.MemoryStore
import io.github.sadami3066.sora.screen.MainScreenCaptureService
import io.github.sadami3066.sora.service.ProcessRuntime
import io.github.sadami3066.sora.shell.LinuxEnvironment
import io.github.sadami3066.sora.shell.RootfsBootstrap
import io.github.sadami3066.sora.theme.ThemeController
import java.io.File

interface AppDependencies :
    RuntimeDependencies,
    StorageDependencies,
    FeatureDependencies,
    ServiceDependencies,
    AdvancedDependencies

interface AdvancedDependencies {
    val crashLogs: CrashLogStore

    val hostAccess: AndroidHostAccessController

    val hostEnvironmentProvider: HostEnvironmentProvider

    val rootfsBootstrap: RootfsBootstrap
}

interface RuntimeDependencies {
    val host: AgentRuntimeHost

    val conversationStore: ConversationStore

    suspend fun prepare()
}

interface StorageDependencies {
    val homeDir: File

    val agentDir: File
        get() = File(homeDir.parentFile ?: homeDir, "agent")

    val draftsDir: File
        get() = File(agentDir, "drafts")

    val attachmentStore: AttachmentStore

    val hostFiles: HostFiles

    val modelConfigStore: ModelSettings

    val skillRepository: SkillRepository

    val personalizationStore: PersonalizationStore

    val appPreferences: AppPreferences

    val voicePreferences: VoicePreferences

    val overlayEntryPreferences: OverlayEntryPreferences

    val linuxSettings: LinuxSettingsStore

    val storageMounts: StorageMountStore

    val workspaceToolPolicies: WorkspaceToolPolicyStore

    val shareStaging: ShareStaging

    val miniappStore: MiniappStore

    val mcpConfigStore: McpConfigStore

    val agentDocStore: AgentDocStore


    val webSearchSettings: WebSearchSettingsStore
}

interface FeatureDependencies {
    val linuxEnvironment: LinuxEnvironment

    val devPackageManager: DevPackageManager

    val skillCatalog: SkillCatalog

    val pluginManager: PluginManagerFacade

    val themeController: ThemeController

    val marketRepository: MarketRepository

    val questionCenter: QuestionCenter

    val goalService: GoalService

    val floatingWindowCaptureGate: FloatingWindowCaptureGate

    val mainScreenCaptureService: MainScreenCaptureService

    val jobRegistry: JobRegistry

    val timerService: TimerService

    val memory: MemoryStore

    val memoryAgent: MemoryAgentService

    val memoryPreferences: MemoryPreferencesStore

    val memoryModelRouter: io.github.sadami3066.sora.runtime.memory.MemoryModelRouter

    val relayController: RelayController

    val relayLive: RelayLive

    val relayMemorySync: io.github.sadami3066.sora.data.relay.RelayMemorySync

    val remoteTransport: io.github.sadami3066.sora.remote.RemoteAgentTransport

    val remoteBotAdminClient: io.github.sadami3066.sora.remote.RemoteBotAdminClient

    val remoteBotControlClient: io.github.sadami3066.sora.remote.RemoteBotControlClient

    val remoteBotTimerClient: io.github.sadami3066.sora.remote.RemoteBotTimerClient

    val federatedTimerGateway: io.github.sadami3066.sora.remote.RelayFederatedTimerGateway

    val remoteFileClient: io.github.sadami3066.sora.remote.RemoteFileClient

    val remoteArtifactClient: io.github.sadami3066.sora.remote.RemoteArtifactClient

    val superRuntime: io.github.sadami3066.sora.runtime.SuperRuntime

    val groupCoordinator: io.github.sadami3066.sora.remote.GroupCoordinator?
        get() = null

    val localDeviceFileSystem: io.github.sadami3066.sora.data.relay.DeviceFileSystemHandler?
        get() = null

    val superHostCandidates: kotlinx.coroutines.flow.StateFlow<List<io.github.sadami3066.sora.runtime.SuperHostCandidate>>
        get() = kotlinx.coroutines.flow.MutableStateFlow(emptyList())

    suspend fun switchSuperHost(
        targetDeviceId: String,
        abortIfBusy: Boolean = false,
    ): io.github.sadami3066.sora.runtime.SuperSwitchHostResult =
        io.github.sadami3066.sora.runtime.SuperSwitchHostResult.Failed("Not connected")

    suspend fun syncRemoteBotHistoryIfNeeded(
        bot: io.github.sadami3066.sora.runtime.RuntimeWorkspace,
    ): Boolean = false

    val updateManager: UpdateManager
}

interface ServiceDependencies {
    val providerCatalog: ProviderDirectory

    val customProviderStore: CustomProviderStore

    suspend fun reloadCustomProviders()

    fun configuredProviderIds(): Set<String>

    val credentials: SdkCredentialStore

    val providerOAuthService: ProviderOAuthService

    val mcpServerProbe: McpServerProbe

    val mcpOAuthService: McpOAuthService

    val miniappAgentService: MiniappAgentService

    val processRuntime: ProcessRuntime
}

internal fun resolveAttachmentRoot(cwd: String, homeDir: File): File =
    cwd.takeIf { it.isNotBlank() }?.let(::File) ?: homeDir
