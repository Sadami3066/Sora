package io.github.sadami3066.sora.core

import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.data.AgentDocStore
import io.github.sadami3066.sora.data.AppPreferences
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.CustomProviderStore
import io.github.sadami3066.sora.data.crash.CrashLogStore
import io.github.sadami3066.sora.data.DevPackageManager
import io.github.sadami3066.sora.data.HostFiles
import io.github.sadami3066.sora.data.LinuxSettingsStore
import io.github.sadami3066.sora.data.OverlayEntryPreferences
import io.github.sadami3066.sora.data.PersonalizationStore
import io.github.sadami3066.sora.data.ShareStaging
import io.github.sadami3066.sora.data.SkillRepository
import io.github.sadami3066.sora.data.StorageMountStore
import io.github.sadami3066.sora.data.WorkspaceToolPolicyStore
import io.github.sadami3066.sora.data.VoicePreferences
import io.github.sadami3066.sora.data.WebSearchSettingsStore
import io.github.sadami3066.sora.data.update.UpdateManager
import io.github.sadami3066.sora.floating.FloatingWindowCaptureGate
import io.github.sadami3066.sora.market.MarketRepository
import io.github.sadami3066.sora.plugin.manager.PluginManagerFacade
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.host.AndroidHostAccessController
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

internal class FakeAppDependencies(
    override val homeDir: File = File("fake-home"),
) : AppDependencies {
    override val crashLogs: CrashLogStore = CrashLogStore(File(homeDir, "crash"))

    override val host: AgentRuntimeHost get() = unavailable("host")

    override val conversationStore: ConversationStore get() = unavailable("conversationStore")

    override val memory: MemoryStore get() = unavailable("memory")

    override val memoryAgent: MemoryAgentService get() = unavailable("memoryAgent")

    override val memoryPreferences: MemoryPreferencesStore get() = unavailable("memoryPreferences")

    override val memoryModelRouter: io.github.sadami3066.sora.runtime.memory.MemoryModelRouter
        get() = unavailable("memoryModelRouter")

    override val storageMounts: StorageMountStore get() = unavailable("storageMounts")

    override val workspaceToolPolicies: WorkspaceToolPolicyStore get() = unavailable("workspaceToolPolicies")

    override val relayController: io.github.sadami3066.sora.data.relay.RelayController get() = unavailable("relayController")

    override val relayLive: io.github.sadami3066.sora.data.relay.RelayLive get() = unavailable("relayLive")

    override val relayMemorySync: io.github.sadami3066.sora.data.relay.RelayMemorySync
        get() = unavailable("relayMemorySync")

    override val remoteTransport: io.github.sadami3066.sora.remote.RemoteAgentTransport get() = unavailable("remoteTransport")

    override val remoteBotAdminClient: io.github.sadami3066.sora.remote.RemoteBotAdminClient get() = unavailable("remoteBotAdminClient")

    override val remoteBotControlClient: io.github.sadami3066.sora.remote.RemoteBotControlClient get() = unavailable("remoteBotControlClient")

    override val remoteBotTimerClient: io.github.sadami3066.sora.remote.RemoteBotTimerClient get() = unavailable("remoteBotTimerClient")

    override val federatedTimerGateway: io.github.sadami3066.sora.remote.RelayFederatedTimerGateway get() = unavailable("federatedTimerGateway")

    override val remoteFileClient: io.github.sadami3066.sora.remote.RemoteFileClient get() = unavailable("remoteFileClient")

    override val remoteArtifactClient: io.github.sadami3066.sora.remote.RemoteArtifactClient get() = unavailable("remoteArtifactClient")

    override val superRuntime: io.github.sadami3066.sora.runtime.SuperRuntime get() = unavailable("superRuntime")

    override val updateManager: UpdateManager get() = unavailable("updateManager")

    override suspend fun prepare() {
        unavailable("prepare")
    }

    override val attachmentStore: AttachmentStore get() = unavailable("attachmentStore")

    override val hostFiles: HostFiles get() = unavailable("hostFiles")

    override val modelConfigStore: ModelSettings get() = unavailable("modelConfigStore")

    override val skillRepository: SkillRepository get() = unavailable("skillRepository")

    override val personalizationStore: PersonalizationStore get() = unavailable("personalizationStore")

    override val appPreferences: AppPreferences get() = unavailable("appPreferences")

    override val voicePreferences: VoicePreferences get() = unavailable("voicePreferences")

    override val overlayEntryPreferences: OverlayEntryPreferences
        get() = unavailable("overlayEntryPreferences")

    override val linuxSettings: LinuxSettingsStore get() = unavailable("linuxSettings")

    override val shareStaging: ShareStaging get() = unavailable("shareStaging")

    override val miniappStore: MiniappStore get() = unavailable("miniappStore")

    override val mcpConfigStore: McpConfigStore get() = unavailable("mcpConfigStore")

    override val agentDocStore: AgentDocStore get() = unavailable("agentDocStore")


    override val webSearchSettings: WebSearchSettingsStore get() = unavailable("webSearchSettings")

    override val linuxEnvironment: LinuxEnvironment get() = unavailable("linuxEnvironment")

    override val devPackageManager: DevPackageManager get() = unavailable("devPackageManager")

    override val skillCatalog: SkillCatalog get() = unavailable("skillCatalog")

    override val pluginManager: PluginManagerFacade get() = unavailable("pluginManager")

    override val themeController: ThemeController get() = unavailable("themeController")

    override val marketRepository: MarketRepository get() = unavailable("marketRepository")

    override val questionCenter: QuestionCenter get() = unavailable("questionCenter")

    override val goalService: GoalService get() = unavailable("goalService")

    override val floatingWindowCaptureGate: FloatingWindowCaptureGate
        get() = unavailable("floatingWindowCaptureGate")

    override val mainScreenCaptureService: MainScreenCaptureService
        get() = unavailable("mainScreenCaptureService")

    override val jobRegistry: JobRegistry get() = unavailable("jobRegistry")

    override val timerService: TimerService get() = unavailable("timerService")

    override val providerCatalog: ProviderDirectory get() = unavailable("providerCatalog")

    override val customProviderStore: CustomProviderStore get() = unavailable("customProviderStore")

    override fun configuredProviderIds(): Set<String> = unavailable("configuredProviderIds")

    override suspend fun reloadCustomProviders(): Nothing = unavailable("reloadCustomProviders")

    override val credentials: SdkCredentialStore get() = unavailable("credentials")

    override val providerOAuthService: ProviderOAuthService get() = unavailable("providerOAuthService")

    override val mcpServerProbe: McpServerProbe get() = unavailable("mcpServerProbe")

    override val mcpOAuthService: McpOAuthService get() = unavailable("mcpOAuthService")

    override val miniappAgentService: MiniappAgentService get() = unavailable("miniappAgentService")

    override val processRuntime: ProcessRuntime get() = unavailable("processRuntime")

    override val hostAccess: AndroidHostAccessController get() = unavailable("hostAccess")

    override val hostEnvironmentProvider: HostEnvironmentProvider
        get() = unavailable("hostEnvironmentProvider")

    override val rootfsBootstrap: RootfsBootstrap get() = unavailable("rootfsBootstrap")

    private fun unavailable(member: String): Nothing =
        error("FakeAppDependencies.$member 不可用；测试只应访问已注入的成员")
}
