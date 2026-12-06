package io.github.sadami3066.sora.graph

import android.content.Context
import io.github.sadami3066.sora.sdk.ai.http.HttpTransport
import io.github.sadami3066.sora.sdk.coding.tools.CodingTool
import io.github.sadami3066.sora.conversation.ConversationState
import io.github.sadami3066.sora.data.AppPreferences
import io.github.sadami3066.sora.data.LinuxSettingsStore
import io.github.sadami3066.sora.data.StorageMountStore
import io.github.sadami3066.sora.data.SkillRepository
import io.github.sadami3066.sora.data.WorkspaceToolPolicyStore
import io.github.sadami3066.sora.data.PersonalizationStore
import io.github.sadami3066.sora.plugin.manager.PluginHostManager
import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.GoalService
import io.github.sadami3066.sora.runtime.JobRegistry
import io.github.sadami3066.sora.runtime.MiniappStore
import io.github.sadami3066.sora.runtime.McpConfigStore
import io.github.sadami3066.sora.runtime.ModelConfigStore
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.ProviderCatalog
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteSessionTarget
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SdkCredentialStore
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.WorkspaceStore
import io.github.sadami3066.sora.runtime.host.HostAccessController
import io.github.sadami3066.sora.runtime.host.HostEnvironmentProvider
import io.github.sadami3066.sora.runtime.superagent.RemoteBotDispatchGateway
import java.io.File
import kotlinx.coroutines.CoroutineScope

internal class RuntimeGraphDeps(
    val appContext: Context,
    val scope: CoroutineScope,
    val homeDir: File,
    val botsDir: File,
    val agentDir: File,
    val modelConfigStore: ModelConfigStore,
    val workspaceStore: WorkspaceStore,
    val providerCatalog: ProviderCatalog,
    val credentials: SdkCredentialStore,
    val configuredProviderIds: () -> Set<String>,
    val httpTransport: HttpTransport,
    val personalizationStore: PersonalizationStore,
    val linuxSettings: LinuxSettingsStore,
    val storageMountStore: StorageMountStore,
    val workspaceToolPolicies: WorkspaceToolPolicyStore,
    val skillRepository: SkillRepository,
    val mcpConfigStore: McpConfigStore,
    val questionCenter: QuestionCenter,
    val goalService: GoalService,
    val miniappStore: MiniappStore,
    val pluginManager: () -> PluginHostManager,
    val hostAccess: HostAccessController,
    val hostEnvironment: HostEnvironmentProvider,
    val decorateInterrupted: suspend (ConversationState, String) -> ConversationState,
    val timerService: () -> TimerService,
    val jobRegistry: () -> JobRegistry,
    val appPreferences: AppPreferences,
    val remoteWorkspaces: suspend () -> List<RuntimeWorkspace>,
    val remoteRoot: File,
    val remoteTarget: (String) -> RemoteSessionTarget?,
    val remoteTransport: RemoteAgentTransport,
    val apiKeyProvider: suspend () -> String?,
    val webSearchKeyProvider: suspend (String) -> String?,
    val postCustomMessage: suspend (String, String, String, String) -> Boolean,
    val screenTools: () -> List<CodingTool>,
    val virtualScreenTools: () -> List<CodingTool>,
    val remoteDispatchGateway: () -> RemoteBotDispatchGateway? = { null },
    val remoteBotsProvider: suspend () -> List<BotBlueprint> = { emptyList() },
    val localDeviceNameProvider: () -> String = { "This phone" },
    val selfDeviceIdProvider: () -> String = { "local" },
    val memoryDeviceIdProvider: () -> String? = { null },
    val multiDeviceSuperModeProvider: () -> Boolean = { false },
    val activeSuperHostNameProvider: () -> String = { "This phone" },
    val memoryConsolidationCoordinator: () -> io.github.sadami3066.sora.runtime.memory.MemoryConsolidationCoordinator = {
        io.github.sadami3066.sora.runtime.memory.MemoryConsolidationCoordinator.NOOP
    },
    val federatedTimerGateway: () -> io.github.sadami3066.sora.runtime.FederatedTimerGateway? = { null },
    val resolveWorkingDir: suspend (botId: String, defaultCwd: String) -> String = { _, cwd -> cwd },
    val groupPromptSections: suspend (botId: String, sandboxDir: String) -> Map<String, String> = { _, _ -> emptyMap() },
    val groupExtraTools: (botId: String, localCwd: String) -> List<CodingTool> = { _, _ -> emptyList() },
    val groupInfoForBotRef: (botRef: String) -> ProjectGroup? = { null },
    val drainPendingGroupNotices: suspend (botId: String) -> List<io.github.sadami3066.sora.runtime.GroupLifecycleNotice> = { emptyList() },
    val peekPendingGroupNotices: (suspend (botId: String) -> List<io.github.sadami3066.sora.runtime.GroupLifecycleNotice>)? = null,
    val ackPendingGroupNotices: (suspend (botId: String, count: Int) -> Unit)? = null,
    val groupSuperGateway: () -> io.github.sadami3066.sora.runtime.superagent.GroupSuperGateway? = { null },
    val groupReminderDelivery: (suspend (groupId: String, targetMemberBotRefs: List<String>, text: String, reminderName: String?) -> Boolean)? = null,
)
