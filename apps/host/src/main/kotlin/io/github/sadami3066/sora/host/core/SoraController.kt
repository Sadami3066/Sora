package io.github.sadami3066.sora.host.core

import io.github.sadami3066.sora.data.CustomProviderStore
import io.github.sadami3066.sora.data.SkillRepository
import io.github.sadami3066.sora.data.WebSearchSettingsStore
import io.github.sadami3066.sora.data.WorkspaceToolPolicy
import io.github.sadami3066.sora.data.relay.AvatarCodec
import io.github.sadami3066.sora.data.relay.RelayAgentTransport
import io.github.sadami3066.sora.data.relay.RelayClient
import io.github.sadami3066.sora.data.relay.RelayController
import io.github.sadami3066.sora.data.relay.RelayLive
import io.github.sadami3066.sora.data.relay.RelayMemoryClient
import io.github.sadami3066.sora.data.relay.RelayMemorySync
import io.github.sadami3066.sora.data.relay.RelayStore
import io.github.sadami3066.sora.data.relay.RemoteBot
import io.github.sadami3066.sora.data.relay.RemoteCapabilitiesInventory
import io.github.sadami3066.sora.data.relay.RemoteCommandSpec
import io.github.sadami3066.sora.data.relay.RemoteWorkspaces
import io.github.sadami3066.sora.data.toProviderConfig
import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteArtifactClient
import io.github.sadami3066.sora.remote.RemoteBotAdminClient
import io.github.sadami3066.sora.remote.RemoteBotControlClient
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteSessionEngine
import io.github.sadami3066.sora.remote.RemoteSessionTarget
import io.github.sadami3066.sora.remote.RemoteWorkerClient
import io.github.sadami3066.sora.host.brand.AppBrand
import io.github.sadami3066.sora.host.config.BotRegistry
import io.github.sadami3066.sora.host.config.HostSettingsStore
import io.github.sadami3066.sora.host.extensions.ExtensionRegistry
import io.github.sadami3066.sora.host.market.HostMarketService
import io.github.sadami3066.sora.host.platform.HostPlatform
import io.github.sadami3066.sora.runtime.WorkerOutcome
import io.github.sadami3066.sora.runtime.WorkerProgressEvent
import io.github.sadami3066.sora.runtime.WorkerStatus
import io.github.sadami3066.sora.runtime.isActive
import io.github.sadami3066.sora.host.platform.HostSecretEnv
import io.github.sadami3066.sora.host.platform.PathLayout
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.runtime.AnswerCardPayload
import io.github.sadami3066.sora.runtime.ApiKeyStore
import io.github.sadami3066.sora.runtime.AppToolContext
import io.github.sadami3066.sora.runtime.BoundSession
import io.github.sadami3066.sora.runtime.EncryptedFileSecretStore
import io.github.sadami3066.sora.runtime.GoalPhase
import io.github.sadami3066.sora.runtime.GoalService
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.InstallationIdStore
import io.github.sadami3066.sora.runtime.JobRegistry
import io.github.sadami3066.sora.runtime.JobStatus
import io.github.sadami3066.sora.runtime.JsonFileKeyValueStore
import io.github.sadami3066.sora.runtime.McpConfigStore
import io.github.sadami3066.sora.runtime.McpOAuthService
import io.github.sadami3066.sora.runtime.McpServerProbe
import io.github.sadami3066.sora.runtime.MemoryAccessScope
import io.github.sadami3066.sora.runtime.MemoryModelMode
import io.github.sadami3066.sora.runtime.MiniappStore
import io.github.sadami3066.sora.runtime.OAuthCredentialStore
import io.github.sadami3066.sora.runtime.Personalization
import io.github.sadami3066.sora.runtime.PiSessionEngine
import io.github.sadami3066.sora.runtime.ProviderCatalog
import io.github.sadami3066.sora.runtime.ProviderOAuthService
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.QuestionPersistence
import io.github.sadami3066.sora.runtime.RunLedger
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.RuntimeHooks
import io.github.sadami3066.sora.runtime.SdkCredentialStore
import io.github.sadami3066.sora.runtime.SessionBinding
import io.github.sadami3066.sora.runtime.SessionCatalog
import io.github.sadami3066.sora.runtime.SessionCloseReason
import io.github.sadami3066.sora.runtime.SessionMetaStore
import io.github.sadami3066.sora.runtime.SkillCatalog
import io.github.sadami3066.sora.runtime.SkillSourceDir
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.superagent.SuperPlatformProfile
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.TimerStore
import io.github.sadami3066.sora.runtime.TimerToolScope
import io.github.sadami3066.sora.runtime.ToolApprovalCenter
import io.github.sadami3066.sora.runtime.TurnSource
import io.github.sadami3066.sora.runtime.WorkerJobSummary
import io.github.sadami3066.sora.runtime.WorkerTimerSummary
import io.github.sadami3066.sora.runtime.defaultExternalSkillDirs
import io.github.sadami3066.sora.runtime.goalTools
import io.github.sadami3066.sora.runtime.host.HostEnvironment
import io.github.sadami3066.sora.runtime.host.HostEnvironmentProvider
import io.github.sadami3066.sora.runtime.jobTools
import io.github.sadami3066.sora.runtime.logWarn
import io.github.sadami3066.sora.runtime.memory.CatalogMemoryAgentGateway
import io.github.sadami3066.sora.runtime.memory.ConsolidationLeaseResult
import io.github.sadami3066.sora.runtime.memory.MemoryAgentService
import io.github.sadami3066.sora.runtime.memory.MemoryConsolidationCoordinator
import io.github.sadami3066.sora.runtime.memory.MemoryModelRouter
import io.github.sadami3066.sora.runtime.memory.MemoryPreferencesStore
import io.github.sadami3066.sora.runtime.memory.MemoryStore
import kotlinx.coroutines.sync.withLock
import io.github.sadami3066.sora.runtime.memory.memoryTools
import io.github.sadami3066.sora.runtime.miniappLookup
import io.github.sadami3066.sora.runtime.presentTool
import io.github.sadami3066.sora.runtime.superagent.LocalWorkerBotSpec
import io.github.sadami3066.sora.runtime.superagent.LocalWorkerPool
import io.github.sadami3066.sora.runtime.superagent.SuperOrchestrator
import io.github.sadami3066.sora.runtime.superagent.SuperTaskStore
import io.github.sadami3066.sora.runtime.superagent.SuperThreadEngine
import io.github.sadami3066.sora.runtime.superagent.WorkerInspectExtras
import io.github.sadami3066.sora.runtime.timerTools
import io.github.sadami3066.sora.runtime.todoWriteTool
import io.github.sadami3066.sora.sdk.ai.http.defaultClient
import io.github.sadami3066.sora.sdk.ai.http.okHttpTransport
import io.github.sadami3066.sora.sdk.coding.tools.CodingTool
import io.github.sadami3066.sora.sdk.coding.settings.CompactionSettings
import io.github.sadami3066.sora.sdk.mcp.oauth.FileMcpTokenStore
import io.github.sadami3066.sora.web.DeepSeekWebProvider
import io.github.sadami3066.sora.web.RoutingWebProvider
import io.github.sadami3066.sora.web.braveBackend
import io.github.sadami3066.sora.web.exaBackend
import io.github.sadami3066.sora.web.serperBackend
import io.github.sadami3066.sora.web.tavilyBackend
import io.github.sadami3066.sora.web.webTools
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okio.Path.Companion.toPath

/**
 * Single business kernel shared by CLI modes (REPL, -p, json, rpc), `sora serve`,
 * and Stage 2/3 local HTTP/Web UI planes.
 */
class SoraController(
    val platform: HostPlatform,
) {
    val paths: PathLayout = platform.paths
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val hostEnv: HostEnvironment = platform.createHostEnvironment()
    val hostEnvironmentProvider: HostEnvironmentProvider = object : HostEnvironmentProvider {
        override fun current(): HostEnvironment = hostEnv
    }

    val settingsStore: HostSettingsStore = HostSettingsStore(paths.settingsFile)
    val secretStore = platform.createSecretStore()
    val apiKeyStore = ApiKeyStore(secretStore)
    val oauthCredentialStore = OAuthCredentialStore(secretStore)
    val credentials = SdkCredentialStore(apiKeyStore, oauthCredentialStore, scope)
    private val httpClient: OkHttpClient = defaultClient()
        .newBuilder()
        .readTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    internal val sharedHttpClient: OkHttpClient get() = httpClient
    val httpTransport = okHttpTransport(httpClient)
    private val cardJson = Json { ignoreUnknownKeys = true }

    val customProviderStore = CustomProviderStore(paths.customProvidersFile)
    val providerCatalog: ProviderCatalog = ProviderCatalog(
        httpTransport,
        credentials,
        customProviderStore.entries.value.map { it.toProviderConfig() },
    )
    val installationId = InstallationIdStore(paths.installationIdDir)
    val providerOAuthService = ProviderOAuthService(
        credentials = credentials,
        transport = httpTransport,
        deviceId = { installationId.get() },
    )

    val webSearchSettings = WebSearchSettingsStore(secretStore)
    private val webProvider by lazy {
        RoutingWebProvider(
            backends = listOf(
                exaBackend { webSearchSettings.key(WebSearchSettingsStore.EXA) },
                tavilyBackend { webSearchSettings.key(WebSearchSettingsStore.TAVILY) },
                braveBackend { webSearchSettings.key(WebSearchSettingsStore.BRAVE) },
                serperBackend { webSearchSettings.key(WebSearchSettingsStore.SERPER) },
            ),
            fallback = DeepSeekWebProvider(
                apiKeyProvider = { credentials.readApiKey("deepseek") },
            ),
        )
    }

    private val botsKvStore = JsonFileKeyValueStore(paths.botsFile)
    val botRegistry = BotRegistry(
        paths = paths,
        botsKvStore = botsKvStore,
        settingsStore = settingsStore,
    )

    val mcpConfigStore = McpConfigStore(paths.homeDir)
    val mcpTokenStore = FileMcpTokenStore(paths.mcpAuthFile.absolutePath.toPath())
    val mcpServerProbe = McpServerProbe(httpTransport, mcpTokenStore)
    val mcpOAuthService = McpOAuthService(httpTransport, mcpTokenStore)
    val externalSkillDirs: List<SkillSourceDir> = defaultExternalSkillDirs()
    val skillCatalog = SkillCatalog(paths.homeDir, externalSkillDirs)
    val skillRepository = SkillRepository(
        repoDir = paths.skillsRepoDir,
        agentDir = paths.homeDir,
        homeDir = paths.defaultWorkspaceDir,
        workspacesDir = paths.workspacesDir,
    )
    val extensionRegistry = ExtensionRegistry(
        paths = paths,
        settingsStore = settingsStore,
        mcpConfigStore = mcpConfigStore,
        mcpServerProbe = mcpServerProbe,
        skillCatalog = skillCatalog,
    )
    val marketService: HostMarketService by lazy {
        HostMarketService(
            marketDir = File(paths.homeDir, "market"),
            http = sharedHttpClient,
            skillRepository = skillRepository,
            mcpConfigStore = mcpConfigStore,
            onInstalled = { reloadAll() },
        )
    }

    private val sessionMetaKvStore = JsonFileKeyValueStore(paths.sessionMetaFile)
    val sessionMetaStore = SessionMetaStore(sessionMetaKvStore)
    val sessionCatalog = SessionCatalog(paths.homeDir, sessionMetaStore)
    private val stateDir: File = File(paths.homeDir, "state")
    val questionCenter = QuestionCenter(QuestionPersistence(paths.homeDir))
    val toolApprovalCenter = ToolApprovalCenter(directory = stateDir)
    val goalService = GoalService(directory = stateDir)
    val worktreeManager = WorktreeManager(File(paths.homeDir, "worktrees"))
    val checkpointStore = ShadowCheckpointStore(File(paths.homeDir, "checkpoints"))
    val ptySessionManager = PtySessionManager()
    val miniappStore = MiniappStore(File(paths.homeDir, "miniapps"))
    val inboxStore = AutomationInboxStore(File(paths.homeDir, "inbox.json"))

    @Volatile
    private var cachedDeviceId: String? = null
    @Volatile
    private var cachedRelayDeviceId: String? = null

    private val memoryPrefsKvStore = JsonFileKeyValueStore(paths.memoryPreferencesFile)
    val memoryPreferencesStore = MemoryPreferencesStore(
        store = memoryPrefsKvStore,
        onPauseModeChanged = { paused -> memoryAgentService.onPauseModeChanged(paused) },
        onInjectionBudgetChanged = { memoryStore.invalidateContextCache() },
    )
    val memoryStore: MemoryStore = MemoryStore(
        rootDir = paths.memoryDir,
        injectionBudgetProvider = { memoryPreferencesStore.read().injectionBudget() },
        deviceIdProvider = { cachedDeviceId },
    )
    private val memoryModelRouter = MemoryModelRouter(
        providers = providerCatalog,
        modelSettings = settingsStore,
        memorySettings = memoryPreferencesStore,
        configuredProviders = ::configuredProviderIds,
    )
    private val memoryGateway = CatalogMemoryAgentGateway(providerCatalog, memoryModelRouter)
    private val consolidationCoordinator = DeferredCoordinator { relayMemorySync }
    val memoryAgentService: MemoryAgentService = MemoryAgentService(
        store = memoryStore,
        gateway = memoryGateway,
        scope = scope,
        isSessionExcluded = ::isSessionMemoryDisabled,
        isPaused = { memoryPreferencesStore.read().mode == MemoryModelMode.PAUSED },
        settingsProvider = { memoryPreferencesStore.read() },
        userGuidanceProvider = ::readMemoryGuidance,
        consolidationCoordinator = consolidationCoordinator,
    )

    private val relayKvStore = JsonFileKeyValueStore(paths.relayFile)
    val relayStore: RelayStore = RelayStore(
        store = relayKvStore,
        secrets = secretStore,
    )
    val relayClient: RelayClient = RelayClient(
        platform = AppBrand.RELAY_PLATFORM_CLI,
        appVersion = AppBrand.VERSION,
    )
    val relayController: RelayController = RelayController(
        store = relayStore,
        enroller = relayClient,
        scope = scope,
    )

    val remoteWorkspaceRoot: File
        get() = RemoteWorkspaces.remoteRoot(paths.homeDir)

    private val _remoteBots = MutableStateFlow<List<RemoteBot>>(emptyList())
    val remoteBots: StateFlow<List<RemoteBot>> = _remoteBots.asStateFlow()

    private val _superThreadEventsBridge = MutableSharedFlow<RuntimeEvent>(extraBufferCapacity = 256)
    val superThreadEventsFlow: SharedFlow<RuntimeEvent> = _superThreadEventsBridge.asSharedFlow()

    private val _workerProgressBridge = MutableSharedFlow<io.github.sadami3066.sora.runtime.WorkerProgressEvent>(extraBufferCapacity = 256)
    val workerProgressFlow: SharedFlow<io.github.sadami3066.sora.runtime.WorkerProgressEvent> = _workerProgressBridge.asSharedFlow()

    private val _relayDevicesChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val relayDevicesChangedFlow: SharedFlow<String> = _relayDevicesChangedBridge.asSharedFlow()

    private val _passiveRemoteEventsBridge = MutableSharedFlow<io.github.sadami3066.sora.runtime.SessionRuntimeEvent>(extraBufferCapacity = 256)
    val passiveRemoteEventsFlow: SharedFlow<io.github.sadami3066.sora.runtime.SessionRuntimeEvent> = _passiveRemoteEventsBridge.asSharedFlow()

    suspend fun emitSessionActivity(sessionId: String, runId: String, activity: io.github.sadami3066.sora.runtime.RuntimeActivity?) {
        _passiveRemoteEventsBridge.emit(
            io.github.sadami3066.sora.runtime.SessionRuntimeEvent(
                sessionId = sessionId,
                event = RuntimeEvent.ActivityChanged(runId = runId, activity = activity),
            ),
        )
    }

    val autoRetryController: HostAutoRetryController by lazy {
        HostAutoRetryController(
            scope = scope,
            isEnabled = { settingsStore.current().autoRetry },
            isBusy = { sid -> sid in runtimeHost.busySessionIds.value },
            awaitIdle = { sid -> runtimeHost.busySessionIds.first { sid !in it } },
            emitRetrying = { sid, runId, attempt ->
                emitSessionActivity(sid, runId, io.github.sadami3066.sora.runtime.RuntimeActivity.Retrying(attempt))
            },
            retryTurn = { sid -> runtimeHost.retryLastTurn(sid) },
        )
    }

    private val autoRetryCollectorStarted = AtomicBoolean(false)

    fun ensureAutoRetryStarted() {
        if (!autoRetryCollectorStarted.compareAndSet(false, true)) return
        scope.launch {
            runtimeHost.events.collect { evt ->
                autoRetryController.onRuntimeEvent(evt.sessionId, evt.event)
            }
        }
    }

    suspend fun emitSessionError(sessionId: String, message: String) {
        _passiveRemoteEventsBridge.emit(
            io.github.sadami3066.sora.runtime.SessionRuntimeEvent(
                sessionId = sessionId,
                event = RuntimeEvent.RunFailed(runId = "host-${System.currentTimeMillis()}", message = message),
            ),
        )
    }

    suspend fun ensureConfiguredDefaultModel(preferredProviderId: String? = null) {
        val configured = configuredProviderIds()
        if (configured.isEmpty()) return
        val current = settingsStore.current()
        val currentValid = current.defaultProvider in configured &&
            providerCatalog.models(current.defaultProvider).any { it.id == current.defaultModel }
        if (currentValid) return
        val targetProvider = preferredProviderId
            ?.takeIf { it in configured && providerCatalog.models(it).isNotEmpty() }
            ?: configured.sorted().firstOrNull { providerCatalog.models(it).isNotEmpty() }
            ?: return
        val targetModel = providerCatalog.models(targetProvider).firstOrNull() ?: return
        settingsStore.update { cur ->
            cur.copy(
                defaultProvider = targetProvider,
                defaultModel = targetModel.id,
                defaultThinkingLevel = ThinkingLevel.OFF.name,
            )
        }
    }

    private val _superQuestionChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val superQuestionChangedFlow: SharedFlow<String> = _superQuestionChangedBridge.asSharedFlow()

    private val _superHostChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val superHostChangedFlow: SharedFlow<String> = _superHostChangedBridge.asSharedFlow()

    private val _superStateChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val superStateChangedFlow: SharedFlow<String> = _superStateChangedBridge.asSharedFlow()

    private val _settingsChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val settingsChangedFlow: SharedFlow<String> = _settingsChangedBridge.asSharedFlow()

    private val _botsChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val botsChangedFlow: SharedFlow<String> = _botsChangedBridge.asSharedFlow()

    @Volatile
    var activeSseSubscriberCheck: () -> Boolean = { true }

    @Volatile
    private var localSuperThreadEngine: SuperThreadEngine? = null

    private val _sessionUpdatedBridge = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val sessionUpdatedFlow: SharedFlow<String> = _sessionUpdatedBridge.asSharedFlow()

    private val _sessionListChangedBridge = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val sessionListChangedFlow: SharedFlow<String> = _sessionListChangedBridge.asSharedFlow()

    fun notifySettingsChanged(tag: String = "settings") {
        _settingsChangedBridge.tryEmit(tag)
    }

    fun notifyBotsChanged(tag: String = "bots") {
        _botsChangedBridge.tryEmit(tag)
    }

    suspend fun emitSessionUpdated(sessionId: String) {
        if (sessionId.isNotBlank()) {
            _sessionUpdatedBridge.emit(sessionId)
        }
    }

    suspend fun emitSessionListChanged(sessionId: String = "") {
        _sessionListChangedBridge.emit(sessionId)
    }

    fun pushUserProfileToRelay(
        nickname: String? = null,
        avatarDataUrl: String? = null,
        clearAvatar: Boolean = false,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        if (!relayLiveLazy.isInitialized()) return
        scope.launch {
            if (relayStore.read() == null) return@launch
            runCatching {
                relayLive.updateUserProfile(
                    nickname = nickname,
                    avatarDataUrl = avatarDataUrl,
                    clearAvatar = clearAvatar,
                    updatedAt = updatedAt,
                )
            }
        }
    }

    internal fun isRemoteCwd(cwd: String): Boolean {
        val normalized = runCatching { paths.normalizePath(cwd) }.getOrDefault(cwd)
        val root = runCatching { paths.normalizePath(remoteWorkspaceRoot.absolutePath) }
            .getOrDefault(remoteWorkspaceRoot.absolutePath)
            .trimEnd(File.separatorChar)
        return normalized == root || normalized.startsWith(root + File.separatorChar)
    }

    internal fun resolveRemoteTargetForCwd(cwd: String) = remoteTargetFor(cwd)

    val remoteTransport: RemoteAgentTransport by lazy {
        RelayAgentTransport(relayLive, scope)
    }
    val remoteBotAdminClient: RemoteBotAdminClient by lazy {
        RemoteBotAdminClient(remoteTransport)
    }
    val remoteBotControlClient: RemoteBotControlClient by lazy {
        RemoteBotControlClient(remoteTransport)
    }
    val remoteFileClient: RemoteFileClient by lazy {
        RemoteFileClient(remoteTransport)
    }
    val remoteArtifactClient: RemoteArtifactClient by lazy {
        RemoteArtifactClient(
            transport = remoteTransport,
            cacheRootForEviction = remoteWorkspaceRoot,
        )
    }
    private val remoteWorkerClientLazy = lazy {
        RemoteWorkerClient(
            transport = remoteTransport,
            taskStore = superTaskStore,
            artifactClient = remoteArtifactClient,
            remoteCacheRoot = File(paths.superDir, "remote-cache"),
            scope = scope,
            settingsProvider = { settingsStore.current().superMode.toRuntime() },
            selfDeviceIdProvider = ::currentSelfDeviceId,
        )
    }
    val remoteWorkerClient: RemoteWorkerClient by remoteWorkerClientLazy

    private val superTaskStoreLazy = lazy {
        SuperTaskStore(paths.superDir)
    }
    val superTaskStore: SuperTaskStore by superTaskStoreLazy

    private val runtimeHostLazy = lazy {
        AgentRuntimeHost(
            homeDir = paths.defaultWorkspaceDir,
            workspacesDir = paths.workspacesDir,
            engineFactory = { cwd ->
                val remoteTarget = remoteTargetFor(cwd.absolutePath)
                if (remoteTarget != null) {
                    RemoteSessionEngine(
                        workspace = cwd,
                        agentDir = paths.homeDir,
                        target = remoteTarget,
                        transport = remoteTransport,
                        scope = scope,
                        questionCenter = questionCenter,
                        onPassiveRuntimeEvent = { evt -> _passiveRemoteEventsBridge.emit(evt) },
                    )
                } else if (isRemoteCwd(cwd.absolutePath)) {
                    throw IllegalStateException("Remote bot is currently offline or unavailable.")
                } else {
                    buildLocalEngine(cwd)
                }
            },
            modelConfigStore = settingsStore,
            catalog = sessionCatalog,
            workspaceStore = botRegistry.workspaceStore,
            providers = providerCatalog,
            backgroundScope = scope,
            goalDriver = goalService,
            titleNamer = PcSessionTitleNamer(
                catalog = providerCatalog,
                configuredProviders = ::configuredProviderIds,
                isEnabled = { settingsStore.current().autoSessionTitle },
                preferredModelSpec = { settingsStore.current().sessionTitleModel },
            ),
            sessionCleaner = { sessionId ->
                toolApprovalCenter.cancelForSession(sessionId)
                toolApprovalCenter.clearSessionGrants(sessionId)
                if (jobRegistryLazy.isInitialized()) jobRegistry.clearSession(sessionId)
                scope.launch { goalService.clearSession(sessionId) }
                scope.launch { worktreeManager.clearSessionId(sessionId) }
            },
            sessionArchived = { sessionId ->
                toolApprovalCenter.cancelForSession(sessionId)
                toolApprovalCenter.clearSessionGrants(sessionId)
                if (jobRegistryLazy.isInitialized()) jobRegistry.clearSession(sessionId)
                scope.launch { goalService.pauseOnStop(sessionId) }
            },
            runLedger = RunLedger(paths.tasksDir),
            keepHandleAlive = { sessionId ->
                (timerServiceLazy.isInitialized() && timerService.timers.value.any { it.sessionId == sessionId && it.enabled && it.nextRunAt != null }) ||
                    goalService.goals.value[sessionId]?.goal?.phase == GoalPhase.ACTIVE ||
                    (jobRegistryLazy.isInitialized() && jobRegistry.jobs.value.any { it.sessionId == sessionId && it.status == JobStatus.RUNNING }) ||
                    questionCenter.pending.value.any { it.sessionId == sessionId } ||
                    toolApprovalCenter.pending.value.any { it.sessionId == sessionId } ||
                    io.github.sadami3066.sora.remote.RemoteSessionRegistry.isWatching(sessionId)
            },
            remoteWorkspaces = {
                RemoteWorkspaces.workspaces(remoteWorkspaceRoot, _remoteBots.value)
            },
            sessionMemoryExclusionChanged = { sessionId, excluded ->
                scope.launch {
                    val branch = if (!excluded) runtimeHost.sessionBranch(sessionId) else null
                    memoryAgentService.onSessionExclusionChanged(
                        sessionId = sessionId,
                        excluded = excluded,
                        sessionFile = branch?.first,
                        entries = branch?.second,
                    )
                }
            },
            extraVisibleCwds = {
                worktreeManager.listAll().map { it.worktreePath }
            },
            hasRunningWakeableJobs = { sessionId ->
                jobRegistryLazy.isInitialized() && jobRegistry.hasRunningWakeableJobs(sessionId)
            },
            willAutoRetryFailure = { _, message ->
                settingsStore.current().autoRetry &&
                    !message.isNullOrBlank() &&
                    HostAutoRetryController.isTransientFailure(message)
            },
        )
    }
    val runtimeHost: AgentRuntimeHost by runtimeHostLazy

    private val jobRegistryLazy = lazy {
        JobRegistry(
            scope = scope,
            notifier = { sessionId, notice, prompt ->
                scope.launch {
                    runCatching { runtimeHost.deliverBackgroundTurn(sessionId, notice, prompt, TurnSource.JOB) }
                }
            },
            wakeEnabled = { settingsStore.current().backgroundJobWake },
            runnerFactory = { cwd -> PcJobRunner(hostEnvironmentProvider, cwd) },
            maxRunningPerSession = { 6 },
            directory = File(stateDir, "jobs"),
        )
    }
    val jobRegistry: JobRegistry by jobRegistryLazy

    private val workerJobRegistryLazy = lazy {
        JobRegistry(
            scope = scope,
            notifier = { sessionId, _, prompt ->
                scope.launch {
                    localWorkerPool.deliverJobCompletion(sessionId, prompt)
                }
            },
            wakeEnabled = { settingsStore.current().superMode.workerJobWake },
            runnerFactory = { cwd -> PcJobRunner(hostEnvironmentProvider, cwd) },
            maxRunningPerSession = { 6 },
            directory = File(stateDir, "worker-jobs"),
        )
    }
    private val workerJobRegistry: JobRegistry by workerJobRegistryLazy

    private val timerServiceLazy = lazy {
        TimerService(
            runtime = runtimeHost,
            store = TimerStore(TimerStore.prepareDataDirectory(paths.timersDir)),
            scope = scope,
            intentsFile = File(paths.timersDir, "delivery-intents.json"),
        )
    }
    val timerService: TimerService by timerServiceLazy

    private val appToolContext: AppToolContext by lazy {
        AppToolContext(
            questionCenter = questionCenter,
            extraToolFactories = listOf({ _, binding -> builtInTools(binding) }),
            jobRegistryProvider = { jobRegistry },
            goalServiceProvider = { goalService },
            isBaseToolEnabled = { binding, toolName ->
                resolvePolicyForCwdSync(binding.current()?.cwd).first.isBaseToolEnabled(toolName)
            },
            supportsPlugins = false,
        )
    }

    private val localWorkerPoolLazy = lazy {
        LocalWorkerPool(
            workersRoot = paths.superWorkersDir,
            taskStore = superTaskStore,
            sessionFactory = { spec, workerId, workerWorkspaceDir, sessionFile, approvalCenter ->
                val resolved = botRegistry.resolveForCwd(spec.cwd)
                val disabledExt = settingsStore.current().disabledExtensions.toSet()
                val workerMemoryScope = if (resolved.policy.effectiveMemoryScope() == MemoryAccessScope.OFF) {
                    MemoryAccessScope.OFF
                } else {
                    MemoryAccessScope.WORK_ONLY
                }
                val toolContext = workerToolContext(
                    botCwd = spec.cwd.absolutePath,
                    workerMemoryKey = "worker:${spec.botId}:$workerId",
                    approvalCenter = approvalCenter,
                    workerId = workerId,
                    workerSessionFile = sessionFile,
                    memoryScope = workerMemoryScope,
                    disabledExtensions = disabledExt,
                )
                val exclusions = exclusionsForCwd(spec.cwd.absolutePath, resolved.policy, disabledExt)
                val engine = PiSessionEngine(
                    workspace = workerWorkspaceDir,
                    agentDir = paths.homeDir,
                    credentials = credentials,
                    transport = httpTransport,
                    hostEnvironment = hostEnvironmentProvider,
                    providers = providerCatalog,
                    personalization = { currentPersonalization() },
                    sharedStorage = { false },
                    excludedSkills = exclusions.skills,
                    excludedMcpServers = exclusions.mcpServers,
                    excludedSkillsProvider = {
                        val latestPolicy = resolvePolicyForCwdSync(spec.cwd.absolutePath).first
                        exclusionsForCwd(
                            spec.cwd.absolutePath,
                            latestPolicy,
                            settingsStore.current().disabledExtensions.toSet(),
                        ).skills
                    },
                    excludedMcpServersProvider = {
                        val latestPolicy = resolvePolicyForCwdSync(spec.cwd.absolutePath).first
                        exclusionsForCwd(
                            spec.cwd.absolutePath,
                            latestPolicy,
                            settingsStore.current().disabledExtensions.toSet(),
                        ).mcpServers
                    },
                    toolContext = toolContext,
                    supportsChatDelivery = true,
                    memory = memoryStore,
                    promptAppDataDir = paths.homeDir,
                    memoryScope = {
                        val latestScope = resolvePolicyForCwdSync(spec.cwd.absolutePath).first.effectiveMemoryScope()
                        if (latestScope == MemoryAccessScope.OFF) MemoryAccessScope.OFF else MemoryAccessScope.WORK_ONLY
                    },
                    compactionSettingsProvider = { currentWorkerCompactionSettings() },
                    promptResourceCwd = spec.cwd.absolutePath.toPath(),
                    captureMemoryOnClose = false,
                    enableReadOnlyQueryTools = true,
                    extraSkillDirs = externalSkillDirs,
                    toolInterceptor = ToolPermissionGuard.createInterceptor(
                        policy = ToolApprovalPolicy.Autonomous,
                        workspaceRoot = workerWorkspaceDir,
                    ),
                )
                engine.create(file = sessionFile.absolutePath, config = spec.defaultModel)
            },
            resolveBotSpec = { botId ->
                val workspace = botRegistry.listAllBots().firstOrNull { it.id == botId } ?: return@LocalWorkerPool null
                val defaultModel = workspace.defaultModel ?: settingsStore.read()
                LocalWorkerBotSpec(
                    botId = workspace.id,
                    name = workspace.name,
                    avatar = workspace.avatar,
                    cwd = File(workspace.cwd),
                    defaultModel = defaultModel,
                )
            },
            providers = providerCatalog,
            onWorkerSessionCleanup = { sessionId ->
                if (workerJobRegistryLazy.isInitialized()) workerJobRegistry.clearSession(sessionId)
            },
            settingsProvider = { settingsStore.current().superMode.toRuntime() },
            hasRunningJobs = { sid ->
                workerJobRegistryLazy.isInitialized() &&
                    workerJobRegistry.jobs.value.any { it.sessionId == sid && it.status == JobStatus.RUNNING }
            },
            onWorkerDeleted = { wid ->
                scope.launch { runCatching { timerService.deleteBySession(SuperRuntime.workerSessionId(wid)) } }
            },
            inspectExtrasProvider = ::buildWorkerInspectExtras,
            scope = scope,
            deviceNameProvider = { settingsStore.current().deviceName },
            deviceIdProvider = ::currentSelfDeviceId,
        )
    }
    val localWorkerPool: LocalWorkerPool by localWorkerPoolLazy
    val isLocalWorkerPoolInitialized: Boolean get() = localWorkerPoolLazy.isInitialized()

    private val localSuperOrchestratorLazy: Lazy<SuperOrchestrator> = lazy {
        SuperOrchestrator(
            taskStore = superTaskStore,
            localWorkerPool = localWorkerPool,
            remoteWorkerGateway = remoteWorkerClient,
            localBotsProvider = ::buildLocalBlueprints,
            remoteBotsProvider = ::buildRemoteBlueprints,
            timerService = { timerService },
            imageNormalizer = ::normalizeImageFile,
            scope = scope,
            selfDeviceIdProvider = ::currentSelfDeviceId,
            settingsProvider = { settingsStore.current().superMode.toRuntime() },
            settingsUpdater = { next ->
                val normalized = next.normalized()
                val updated = settingsStore.update { cur ->
                    cur.copy(
                        superMode = cur.superMode.copy(
                            maxConcurrentWorkers = normalized.maxConcurrentWorkers,
                            workerMaxSlotsPerBot = normalized.maxSlotsPerBot,
                            workerIdleCleanupMinutes = (normalized.idleEvictMs / 60_000L).toInt(),
                            workerStallTimeoutMinutes = (normalized.stallTimeoutMs / 60_000L).toInt(),
                            questionTimeoutMinutes = (normalized.questionTimeoutMs / 60_000L).toInt(),
                            coalesceWindowMs = normalized.coalesceWindowMs,
                            receiptMaxChars = normalized.receiptMaxChars,
                            workerJobWake = normalized.workerJobWake,
                            workerCompactionOverrideEnabled = normalized.workerCompactionOverrideEnabled,
                            workerCompactionTriggerPercent = normalized.workerCompactionTriggerPercent,
                        ),
                    )
                }
                if (localWorkerPoolLazy.isInitialized()) {
                    runCatching { localWorkerPool.onSettingsChanged() }
                }
                if (remoteWorkerClientLazy.isInitialized()) {
                    runCatching { remoteWorkerClient.onSettingsChanged() }
                }
                updated.superMode.toRuntime()
            },
            providerDirectory = providerCatalog,
            configuredProviderIdsProvider = ::configuredProviderIds,
            threadEngineFactory = { gateway, cardExists, artifactResolver ->
                SuperThreadEngine(
                    superDir = paths.superDir,
                    providers = providerCatalog,
                    initialModelConfig = { settingsStore.read() },
                    sessionFactory = SuperThreadEngine.defaultFactory(
                        agentDir = paths.homeDir,
                        credentials = credentials,
                        transport = httpTransport,
                        providers = providerCatalog,
                        personalization = { currentPersonalization() },
                        memoryStore = memoryStore,
                        timerService = { timerService },
                        miniappStore = miniappStore,
                        extraTools = {
                            val disabled = settingsStore.current().disabledExtensions.toSet()
                            if ("builtin:web" in disabled) emptyList() else webTools(webProvider)
                        },
                        workerGateway = gateway,
                        cardExists = cardExists,
                        artifactResolver = artifactResolver,
                        compactionSettingsProvider = {
                            CompactionSettings(
                                enabled = true,
                                triggerRatio = settingsStore.current().compactionTriggerPercent / 100.0,
                            )
                        },
                        hostEnvironment = hostEnvironmentProvider,
                        sharedStorage = { false },
                        timerFactory = { service, binding ->
                            val disabled = settingsStore.current().disabledExtensions.toSet()
                            if ("builtin:planning" in disabled) {
                                emptyList()
                            } else {
                                timerTools(
                                    service = service,
                                    binding = binding,
                                    scope = TimerToolScope.SUPER_AND_WORKERS,
                                    hasCalendarTool = false,
                                    targetResolver = { targetWorkerId ->
                                        val rec = superTaskStore.currentWorker(targetWorkerId) ?: return@timerTools null
                                        val file = localWorkerPool.workerSessionFile(rec.botId, rec.workerId)
                                        val cwd = localWorkerPool.workerWorkspaceDirFor(rec.workerId)?.absolutePath
                                            ?: File(paths.superDir, "router/workspace").absolutePath
                                        BoundSession(
                                            sessionId = SuperRuntime.workerSessionId(rec.workerId),
                                            sessionFile = file.absolutePath,
                                            cwd = cwd,
                                        )
                                    },
                                )
                            }
                        },
                        memoryAgent = memoryAgentService,
                        hostPlatformLabel = "${platform.profile.osName} Host",
                        platformProfile = DESKTOP_SUPER_PLATFORM_PROFILE,
                        promptAppDataDir = paths.homeDir,
                    ),
                    memoryStore = memoryStore,
                    memoryAgent = memoryAgentService,
                    scope = scope,
                    idleDebounceMsProvider = {
                        memoryPreferencesStore.read().hotIdleDebounceSeconds.coerceIn(15, 600) * 1_000L
                    },
                    maxSlotsProvider = { settingsStore.current().superMode.workerMaxSlotsPerBot.coerceIn(1, 16) },
                    localDeviceLabel = settingsStore.current().deviceName,
                    platformProfile = DESKTOP_SUPER_PLATFORM_PROFILE,
                    multiDeviceModeProvider = {
                        superOrchestratorLazy.isInitialized() && superOrchestrator.isMultiDeviceMode()
                    },
                    hostDeviceNameProvider = {
                        if (superOrchestratorLazy.isInitialized()) superOrchestrator.activeHostDeviceName()
                        else settingsStore.current().deviceName
                    },
                    selfDeviceIdProvider = ::currentSelfDeviceId,
                ).also { localSuperThreadEngine = it }
            },
        )
    }

    private val superOrchestratorLazy: Lazy<io.github.sadami3066.sora.remote.UnifiedSuperRuntime> = lazy {
        io.github.sadami3066.sora.remote.UnifiedSuperRuntime(
            localOrchestrator = localSuperOrchestratorLazy.value,
            relayLive = relayLive,
            relayAccounts = relayStore,
            superHostApi = relayClient,
            transport = remoteTransport,
            superDir = paths.superDir,
            localPlatform = AppBrand.RELAY_PLATFORM_CLI,
            localDeviceNameProvider = { settingsStore.current().deviceName },
            scope = scope,
        ).also { orch ->
            relayController.beforeSignOut = { orch.prepareForSignOut() }
            scope.launch {
                orch.superThreadEvents.collect { evt -> _superThreadEventsBridge.emit(evt) }
            }
            scope.launch {
                orch.hostStatus.collect { st ->
                    _superHostChangedBridge.tryEmit("${st.mode.name}:${st.hostDeviceId.orEmpty()}:${st.epoch}:${st.hostOnline}")
                }
            }
            scope.launch {
                orch.threadState.collect { st ->
                    _superStateChangedBridge.tryEmit("${st.busy}:${st.messages.size}:${st.streamingText.length}")
                }
            }
            scope.launch {
                orch.workers.collect { list ->
                    _superStateChangedBridge.tryEmit("workers:${list.size}:${list.maxOfOrNull { it.updatedAt } ?: 0L}")
                }
            }
            scope.launch {
                orch.blueprints.collect { list ->
                    _superStateChangedBridge.tryEmit("team:${list.size}:${list.count { it.enabledInSuper }}")
                }
            }
            scope.launch {
                orch.workerProgress.collect { evt ->
                    _workerProgressBridge.emit(evt)
                }
            }
            scope.launch {
                val lastRecordedWorkerTurn = ConcurrentHashMap<String, Long>()
                orch.workers.value.forEach { rec ->
                    if ((rec.status == WorkerStatus.IDLE && rec.lastOutcome == WorkerOutcome.SUCCEEDED) ||
                        rec.status == WorkerStatus.FAILED
                    ) {
                        lastRecordedWorkerTurn[rec.workerId] = rec.updatedAt
                    }
                }
                orch.workers.collect { list ->
                    for (rec in list) {
                        val isTerminalSuccess =
                            rec.status == WorkerStatus.IDLE && rec.lastOutcome == WorkerOutcome.SUCCEEDED
                        val isTerminalFailure = rec.status == WorkerStatus.FAILED
                        if (!isTerminalSuccess && !isTerminalFailure) continue
                        val stamp = rec.updatedAt
                        val prev = lastRecordedWorkerTurn.put(rec.workerId, stamp)
                        if (prev != stamp) {
                            inboxStore.record(
                                source = "worker",
                                title = rec.title.ifBlank { rec.botName },
                                summary = rec.lastSummary?.takeIf { it.isNotBlank() }
                                    ?: rec.lastError?.takeIf { it.isNotBlank() }
                                    ?: rec.activeStepText?.takeIf { it.isNotBlank() }
                                    ?: rec.status.name.lowercase(),
                                botId = rec.botId,
                                workerId = rec.workerId,
                            )
                        }
                    }
                }
            }
            scope.launch {
                var lastQid: String? = orch.threadState.value.pendingQuestion?.requestId
                orch.threadState.collect { st ->
                    val nextQid = st.pendingQuestion?.requestId
                    if (nextQid != lastQid) {
                        lastQid = nextQid
                        _superQuestionChangedBridge.emit(nextQid ?: "cleared")
                    }
                }
            }
        }
    }
    val superOrchestrator: io.github.sadami3066.sora.remote.UnifiedSuperRuntime by superOrchestratorLazy
    val isSuperOrchestratorInitialized: Boolean get() = superOrchestratorLazy.isInitialized()
    val isRemoteWorkerClientInitialized: Boolean get() = remoteWorkerClientLazy.isInitialized()

    private val relayMemorySyncLazy = lazy {
        val client = RelayMemoryClient(tokenProvider = relayStore::token)
        RelayMemorySync(
            scope = scope,
            accounts = relayStore,
            memory = memoryStore,
            client = client,
            relayCapabilities = {
                if (relayLiveLazy.isInitialized()) relayLive.relayCapabilities.value.toSet() else emptySet()
            },
            onConsolidationTrigger = { memoryAgentService.launchConsolidationIfDue() },
        )
    }
    val relayMemorySync: RelayMemorySync by relayMemorySyncLazy

    private val relayLiveLazy = lazy {
        RelayLive(
            scope = scope,
            accounts = relayStore,
            host = runtimeHost,
            appVersion = AppBrand.VERSION,
            questionCenter = questionCenter,
            avatarStorageDir = paths.botAvatarsDir,
            providerCatalog = { providerCatalog },
            configuredProviderIds = ::configuredProviderIds,
            agentDocStore = { botRegistry.agentDocStore },
            workspaceToolPolicies = { botRegistry.policyStore },
            installedCapabilities = { cwd ->
                val disabled = settingsStore.current().disabledExtensions.toSet()
                val ext = extensionRegistry.snapshot(cwd)
                val skills = ext.skills.map { it.name }.filterNot { "skill:$it" in disabled }.sorted()
                val mcpServers = ext.mcp.servers
                    .filterValues { it.enabled }
                    .keys
                    .filterNot { "mcp:$it" in disabled }
                    .sorted()
                RemoteCapabilitiesInventory(
                    skills = skills,
                    plugins = emptyList(),
                    mcpServers = mcpServers,
                    screenToolsSupported = false,
                    screenToolsReady = false,
                    miniappToolsSupported = false,
                    browserToolsSupported = true,
                    browserToolsReady = desktopBrowserBridge.isAvailable(),
                    availableBaseTools = io.github.sadami3066.sora.runtime.BaseToolCatalog.availableFor(
                        platform = io.github.sadami3066.sora.runtime.BaseToolPlatform.DESKTOP,
                    ),
                )
            },
            slashCommands = { cwd ->
                val resolvedCwd = resolveOwnerCwd(cwd) ?: paths.defaultWorkspaceDir.absolutePath
                val disabled = settingsStore.current().disabledExtensions.toSet()
                val (policy, _) = resolvePolicyForCwdSync(resolvedCwd)
                val ext = extensionRegistry.snapshot(resolvedCwd)
                val enabledSkills = policy.enabledSkills(ext.skills.map { it.name }.toSet())
                buildList {
                    add(RemoteCommandSpec("compact", "Compact conversation", "builtin"))
                    ext.skills
                        .filter { it.name in enabledSkills && "skill:${it.name}" !in disabled }
                        .forEach { skill ->
                            add(RemoteCommandSpec("skill:${skill.name}", skill.description, "skill"))
                        }
                    ext.prompts.filterNot { "prompt:${it.name}" in disabled }.forEach { prompt ->
                        add(RemoteCommandSpec(prompt.name, prompt.description, "prompt"))
                    }
                }
            },
            expandSkillPrompt = ::expandPromptCommand,
            localWorkerPool = localWorkerPool,
            onRemoteMemoryChanged = { version -> relayMemorySync.onRemoteVersionHint(version) },
            platform = AppBrand.RELAY_PLATFORM_CLI,
            osTag = platform.profile.os.id,
        ).also { live ->
            scope.launch {
                live.remoteBots.collect { bots ->
                    _remoteBots.value = bots
                    _relayDevicesChangedBridge.tryEmit("bots")
                    if (superOrchestratorLazy.isInitialized()) {
                        runCatching { superOrchestrator.refreshBlueprints() }
                    }
                }
            }
            scope.launch {
                live.devices.collect {
                    _relayDevicesChangedBridge.tryEmit("devices")
                }
            }
            scope.launch {
                var seededProfileAccountId: String? = null
                live.state.collect { state ->
                    _relayDevicesChangedBridge.tryEmit("state:${state.name.lowercase()}")
                    if (state == io.github.sadami3066.sora.data.relay.RelayLiveState.Online) {
                        val accId = live.currentAccount()?.accountId
                        if (accId != null && accId != seededProfileAccountId && live.userProfile.value == null) {
                            val cur = settingsStore.current()
                            if (cur.userNickname.isNotBlank() || cur.userAvatar.isNotBlank()) {
                                seededProfileAccountId = accId
                                val normalized = cur.userAvatar.takeIf { it.isNotBlank() }
                                    ?.let { io.github.sadami3066.sora.data.relay.AvatarCodec.normalizeToDataUrl(it) }
                                val ts = cur.userProfileUpdatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                                if (cur.userProfileUpdatedAt == 0L) {
                                    runCatching { settingsStore.update { it.copy(userProfileUpdatedAt = ts) } }
                                }
                                scope.launch {
                                    runCatching {
                                        live.updateUserProfile(
                                            nickname = cur.userNickname,
                                            avatarDataUrl = normalized,
                                            clearAvatar = false,
                                            updatedAt = ts,
                                        )
                                    }
                                }
                            }
                        }
                    } else if (state == io.github.sadami3066.sora.data.relay.RelayLiveState.Disabled) {
                        seededProfileAccountId = null
                    }
                }
            }
            scope.launch {
                live.userProfile.collect { profile ->
                    if (profile == null) return@collect
                    val current = settingsStore.current()
                    val incomingAvatar = profile.avatarDataUrl.orEmpty()
                    if (profile.updatedAt > current.userProfileUpdatedAt &&
                        (profile.nickname != current.userNickname || incomingAvatar != current.userAvatar)
                    ) {
                        runCatching {
                            settingsStore.update { cur ->
                                if (profile.updatedAt > cur.userProfileUpdatedAt) {
                                    cur.copy(
                                        userNickname = profile.nickname,
                                        userAvatar = incomingAvatar,
                                        userProfileUpdatedAt = profile.updatedAt,
                                    )
                                } else {
                                    cur
                                }
                            }
                        }
                        _settingsChangedBridge.tryEmit("profile:${profile.updatedAt}")
                    }
                }
            }
            scope.launch {
                live.syncEvents.collect { evt ->
                    _relayDevicesChangedBridge.tryEmit("sync:${evt.kind}:${evt.botId}:${evt.sessionId.orEmpty()}")
                }
            }
        }
    }
    val relayLive: RelayLive by relayLiveLazy
    val isRelayLiveInitialized: Boolean get() = relayLiveLazy.isInitialized()
    val isRelayMemorySyncInitialized: Boolean get() = relayMemorySyncLazy.isInitialized()

    private val bootstrapped = AtomicBoolean(false)
    private val daemonStarted = AtomicBoolean(false)
    private val shutdownStarted = AtomicBoolean(false)
    private val idleDebounceJobs = ConcurrentHashMap<String, Job>()
    private var memoryEventJob: Job? = null
    private var consolidationTickerJob: Job? = null

    suspend fun bootstrap() {
        if (!bootstrapped.compareAndSet(false, true)) return
        paths.ensureDirectories()
        settingsStore.ensureInitialized()
        botRegistry.ensureDefaultHomeBot()
        var previousLocalBots = botRegistry.listAllBots().associateBy { it.id }
        scope.launch {
            botsKvStore.entries.drop(1).collect {
                val currentBots = botRegistry.listAllBots()
                val currentIds = currentBots.mapTo(mutableSetOf()) { it.id }
                val removed = previousLocalBots.values.filter { !it.isHome && it.id !in currentIds }
                previousLocalBots = currentBots.associateBy { it.id }
                for (ws in removed) {
                    runCatching { botRegistry.policyStore.update(ws.cwd, WorkspaceToolPolicy(), emitCwdChange = false) }
                    runCatching { worktreeManager.removeAllForBot(ws.id) }
                    if (localWorkerPoolLazy.isInitialized()) {
                        runCatching { localWorkerPool.removeAllForBot(ws.id) }
                    }
                    if (superOrchestratorLazy.isInitialized()) {
                        runCatching {
                            superOrchestrator.setBotEnabledInSuper(
                                SuperRuntime.canonicalBotRef(currentSelfDeviceId(), ws.id),
                                false,
                            )
                        }
                    }
                }
                _relayDevicesChangedBridge.tryEmit("local_bots")
                notifyBotsChanged("local_bots")
                if (superOrchestratorLazy.isInitialized()) {
                    runCatching { superOrchestrator.refreshBlueprints() }
                }
                if (relayLiveLazy.isInitialized()) {
                    relayLive.refreshBots()
                }
            }
        }
        credentials.preloadAll()
        ensureConfiguredDefaultModel()
        val initialRelayAccount = relayStore.read()
        cachedRelayDeviceId = initialRelayAccount?.deviceId
        cachedDeviceId = initialRelayAccount?.deviceId ?: installationId.get()
        scope.launch {
            relayStore.account.collect { acc ->
                cachedRelayDeviceId = acc?.deviceId
                cachedDeviceId = acc?.deviceId ?: installationId.get()
                val remoteName = acc?.deviceName?.trim()?.takeIf { it.isNotEmpty() }
                if (remoteName != null && remoteName != settingsStore.current().deviceName) {
                    runCatching { settingsStore.update { it.copy(deviceName = remoteName) } }
                }
            }
        }
        memoryStore.ensure()
        runtimeHost.ensureStarted()
        extensionRegistry.refreshStaticCatalogs()
        startMemoryObservers()
    }

    suspend fun startDaemonServices() {
        bootstrap()
        if (!daemonStarted.compareAndSet(false, true)) return
        if (!relayKvStore.readAll().containsKey("allowRemote")) {
            relayStore.setAllowRemote(true)
        }
        superOrchestrator.bindTimerHandler()
        timerService.start()
        scope.launch {
            val seenDelivered = ConcurrentHashMap<String, Long>()
            timerService.timers.value.forEach { t ->
                t.lastDeliveredAt?.let { seenDelivered[t.id] = it }
            }
            timerService.timers.collect { list ->
                for (t in list) {
                    val delivered = t.lastDeliveredAt ?: continue
                    val prev = seenDelivered.put(t.id, delivered)
                    if (prev != null && delivered > prev || (prev == null && delivered > System.currentTimeMillis() - 30_000L)) {
                        inboxStore.record(
                            source = "timer",
                            title = t.name,
                            summary = t.prompt.take(240),
                            sessionId = t.sessionId,
                        )
                    }
                }
            }
        }
        scope.launch {
            goalService.terminalEvents.collect { evt ->
                val summary = when {
                    evt.completed -> "目标已完成：${evt.objective}"
                    evt.blockedReason == GoalService.ROUND_LIMIT_REASON -> "目标已达轮次上限：${evt.objective}"
                    !evt.blockedReason.isNullOrBlank() -> "目标等待处理（${evt.blockedReason}）：${evt.objective}"
                    else -> evt.objective
                }
                inboxStore.record(
                    source = "goal",
                    title = if (evt.completed) "目标已完成" else "目标已暂停",
                    summary = summary.take(240),
                    sessionId = evt.sessionId,
                )
            }
        }
        relayLive.start()
        relayMemorySync.start()
        scope.launch {
            runCatching {
                superTaskStore.ensure()
                val selfId = currentSelfDeviceId()
                val hasActiveRemoteOrUndelivered =
                    superTaskStore.workers.value.any { !it.isOnDevice(selfId) && it.status.isActive } ||
                        superTaskStore.listUndeliveredMilestones(selfId).isNotEmpty()
                if (hasActiveRemoteOrUndelivered) {
                    superOrchestrator.ensureStarted()
                }
            }
        }
        consolidationTickerJob = scope.launch {
            while (isActive) {
                val hours = memoryPreferencesStore.read().coldConsolidationHours.coerceIn(0, 168)
                if (hours > 0) {
                    memoryAgentService.launchConsolidationIfDue()
                }
                ptySessionManager.pruneIdleAndDead()
                delay(5 * 60_000L)
            }
        }
    }

    suspend fun onSystemWake() {
        if (relayLiveLazy.isInitialized()) {
            runCatching { relayLive.reconnectNow(forceCycle = true) }
        }
        if (timerServiceLazy.isInitialized()) {
            runCatching { timerService.onSystemWake() }
        }
        if (superOrchestratorLazy.isInitialized()) {
            runCatching { superOrchestrator.refreshBlueprints() }
        }
    }

    suspend fun reloadAll() {
        settingsStore.reload()
        botRegistry.reload()
        relayKvStore.reload()
        sessionMetaKvStore.reload()
        memoryPrefsKvStore.reload()
        (secretStore as? EncryptedFileSecretStore)?.reload()
        customProviderStore.reload()
        extensionRegistry.reload()
        providerCatalog.updateCustomProviders(customProviderStore.entries.value.map { it.toProviderConfig() })
        val customProviders = providerCatalog.customSdkProviders()
        credentials.preloadAll()
        ensureConfiguredDefaultModel()
        val relId = relayStore.read()?.deviceId
        cachedRelayDeviceId = relId
        cachedDeviceId = relId ?: installationId.get()
        if (runtimeHostLazy.isInitialized()) {
            runtimeHost.syncCustomProviders(customProviders)
            runtimeHost.reconfigure()
        }
        if (localWorkerPoolLazy.isInitialized()) {
            localWorkerPool.syncCustomProviders(customProviders)
            localWorkerPool.invalidateBot(null)
        }
        localSuperThreadEngine?.let { engine ->
            engine.syncCustomProviders(customProviders)
            engine.reconfigure()
        }
        if (relayLiveLazy.isInitialized()) {
            relayLive.refreshBots()
        }
        if (superOrchestratorLazy.isInitialized()) {
            runCatching { superOrchestrator.refreshBlueprints() }
            runCatching { superOrchestrator.syncDefaultModel(settingsStore.read()) }
        }
        notifySettingsChanged("reload")
        notifyBotsChanged("reload")
    }

    fun configuredProviderIds(): Set<String> {
        val stored = credentials.authKinds.value.keys
        val envSummaryDetected = providerCatalog.summaries.mapNotNull { summary ->
            val fallback = HostSecretEnv.envSecretFallback("api_key_", summary.id)
            summary.id.takeIf { !fallback.isNullOrBlank() }
        }.toSet()
        val envDynamicDetected = HostSecretEnv.envSecretEntries("api_key_").keys
        val custom = customProviderStore.entries.value.map { it.id }.toSet()
        return stored + envSummaryDetected + envDynamicDetected + custom
    }

    suspend fun expandPromptCommand(cwd: String, rawText: String): String {
        val text = rawText.trim()
        if (!text.startsWith("/")) return rawText
        val body = text.removePrefix("/").trim()
        val space = body.indexOf(' ')
        val commandName = if (space < 0) body else body.substring(0, space)
        val args = if (space < 0) "" else body.substring(space + 1).trim()
        val effectiveCwd = resolveOwnerCwd(cwd)?.takeIf { it.isNotBlank() }
            ?: paths.defaultWorkspaceDir.absolutePath
        val disabled = settingsStore.current().disabledExtensions.toSet()
        if (commandName.startsWith("skill:")) {
            val skillName = commandName.removePrefix("skill:")
            if ("skill:$skillName" in disabled) return rawText
            val (policy, _) = resolvePolicyForCwdSync(effectiveCwd)
            if (skillName !in policy.enabledSkills(setOf(skillName))) return rawText
            val expansion = skillCatalog.expand(effectiveCwd, skillName, args)
            if (expansion != null) return expansion.prompt
        }
        if ("prompt:$commandName" in disabled) return rawText
        extensionRegistry.findPromptTemplate(commandName)?.let { template ->
            return template.render(args)
        }
        return rawText
    }

    suspend fun shutdown() {
        if (!shutdownStarted.compareAndSet(false, true)) return
        runCatching { consolidationTickerJob?.cancel() }
        runCatching { memoryEventJob?.cancel() }
        idleDebounceJobs.values.forEach { runCatching { it.cancel() } }
        idleDebounceJobs.clear()
        if (relayMemorySyncLazy.isInitialized()) runCatching { relayMemorySync.stop() }
        if (relayLiveLazy.isInitialized()) runCatching { relayLive.stop() }
        if (timerServiceLazy.isInitialized()) runCatching { timerService.stop() }
        if (jobRegistryLazy.isInitialized()) {
            runCatching { jobRegistry.stopAllRunning() }
        }
        if (workerJobRegistryLazy.isInitialized()) {
            runCatching { workerJobRegistry.stopAllRunning() }
        }
        if (superOrchestratorLazy.isInitialized()) {
            runCatching { superOrchestrator.abortSuper() }
        }
        if (runtimeHostLazy.isInitialized()) {
            runCatching {
                runtimeHost.busySessionIds.value.forEach { sid -> runtimeHost.stop(sid) }
            }
            runCatching { runtimeHost.closeAllSessions() }
        }
        runCatching { ptySessionManager.shutdownAll() }
        platform.cleanupAllChildProcesses()
        scope.cancel()
        runCatching { memoryStore.close() }
        if (superTaskStoreLazy.isInitialized()) runCatching { superTaskStore.close() }
        runCatching {
            httpClient.dispatcher.executorService.shutdownNow()
            httpClient.connectionPool.evictAll()
        }
    }

    fun currentSelfDeviceId(): String =
        (if (relayLiveLazy.isInitialized()) relayLive.currentAccount()?.deviceId else null)
            ?.takeIf { it.isNotBlank() }
            ?: cachedRelayDeviceId?.takeIf { it.isNotBlank() }
            ?: SuperRuntime.DEFAULT_LOCAL_DEVICE_ID

    private fun currentPersonalization(): Personalization {
        val s = settingsStore.current()
        return Personalization(
            nickname = s.userNickname,
            instruction = s.customSystemInstruction,
        )
    }

    fun superRouterWorkspaceDir(): File = File(paths.superDir, "router/workspace")

    fun permissionModeForBot(botId: String?): PermissionMode {
        val raw = botId?.let { settingsStore.current().botPermissionModes[it] }
        return PermissionMode.fromWire(raw)
    }

    private suspend fun buildLocalEngine(cwd: File): PiSessionEngine {
        val ownerCwd = resolveOwnerCwd(cwd.absolutePath) ?: cwd.absolutePath
        val resolved = botRegistry.resolveForCwd(File(ownerCwd))
        val botIdForPermission = resolved.workspace?.id
            ?: worktreeManager.listAll()
                .firstOrNull { paths.normalizePath(it.worktreePath) == paths.normalizePath(cwd.absolutePath) }
                ?.botId
        val disabledExt = settingsStore.current().disabledExtensions.toSet()
        val exclusions = exclusionsForCwd(ownerCwd, resolved.policy, disabledExt)
        return PiSessionEngine(
            workspace = cwd,
            agentDir = paths.homeDir,
            credentials = credentials,
            transport = httpTransport,
            hostEnvironment = hostEnvironmentProvider,
            providers = providerCatalog,
            personalization = { currentPersonalization() },
            sharedStorage = { false },
            excludedSkills = exclusions.skills,
            excludedMcpServers = exclusions.mcpServers,
            excludedSkillsProvider = {
                val latestPolicy = resolvePolicyForCwdSync(ownerCwd).first
                exclusionsForCwd(
                    ownerCwd,
                    latestPolicy,
                    settingsStore.current().disabledExtensions.toSet(),
                ).skills
            },
            excludedMcpServersProvider = {
                val latestPolicy = resolvePolicyForCwdSync(ownerCwd).first
                exclusionsForCwd(
                    ownerCwd,
                    latestPolicy,
                    settingsStore.current().disabledExtensions.toSet(),
                ).mcpServers
            },
            toolContext = appToolContext,
            memory = memoryStore,
            memoryScope = { resolvePolicyForCwdSync(ownerCwd).first.effectiveMemoryScope() },
            awaitMemoryReady = { memoryAgentService.awaitHighPriority(1_500L) },
            enableReadOnlyQueryTools = true,
            hooks = RuntimeHooks(
                onSessionBound = {
                    memoryAgentService.launchConsolidationIfDue()
                    memoryAgentService.launchRetryPending()
                },
            ),
            compactionSettingsProvider = {
                CompactionSettings(enabled = true, triggerRatio = settingsStore.current().compactionTriggerPercent / 100.0)
            },
            promptAppDataDir = paths.homeDir,
            promptResourceCwd = cwd.absolutePath.toPath(),
            environmentLinesOverride = {
                val base = hostEnvironmentProvider.current().promptLines
                val accessLine = when (permissionModeForBot(botIdForPermission)) {
                    PermissionMode.READ_ONLY -> "Tool access: read-only mode (file edits and shell commands are disabled)."
                    PermissionMode.ASK_COMMANDS -> "Tool access: shell commands and writes outside the workspace ask for user approval."
                    PermissionMode.WORKSPACE_AUTO -> "Tool access: workspace auto-approve (destructive commands and writes outside the workspace ask for approval)."
                    PermissionMode.FULL_AUTO -> null
                }
                if (accessLine != null) base + accessLine else base
            },
            extraSkillDirs = externalSkillDirs,
            toolInterceptor = ToolPermissionGuard.createInterceptor(
                policy = ToolApprovalPolicy.Interactive(
                    modeProvider = { permissionModeForBot(botIdForPermission) },
                    toolApprovalCenter = toolApprovalCenter,
                    canPromptInteractively = { sid ->
                        !(relayLiveLazy.isInitialized() &&
                            relayLive.isRemoteControlledSession(sid) &&
                            !activeSseSubscriberCheck())
                    },
                ),
                workspaceRoot = cwd,
            ),
        )
    }

    private val desktopBrowserBridge = DesktopBrowserBridgeClient(paths.homeDir)

    fun isDesktopBrowserReady(): Boolean = desktopBrowserBridge.isAvailable()

    private fun isBrowserToolAllowedForCwd(cwd: String?): Boolean {
        val (policy, _) = resolvePolicyForCwdSync(cwd)
        return policy.effectiveBrowserTools(defaultEnabled = true)
    }

    fun resolveOwnerCwd(cwd: String?): String? {
        val clean = cwd?.takeIf { it.isNotBlank() } ?: return null
        val norm = runCatching { paths.normalizePath(clean) }.getOrDefault(clean)
        val wt = worktreeManager.listCached()
            .firstOrNull { runCatching { paths.normalizePath(it.worktreePath) }.getOrNull() == norm }
        if (wt != null) {
            return botRegistry.findCachedBotById(wt.botId)?.cwd ?: clean
        }
        return clean
    }

    fun resolvePolicyForCwdSync(cwd: String?): Pair<WorkspaceToolPolicy, Boolean> =
        botRegistry.resolvePolicySync(resolveOwnerCwd(cwd))

    fun cwdsForLocalBot(bot: io.github.sadami3066.sora.runtime.RuntimeWorkspace): Set<String> = buildSet {
        add(paths.normalizePath(bot.cwd))
        worktreeManager.listCached()
            .filter { it.botId == bot.id }
            .forEach { wt -> add(paths.normalizePath(wt.worktreePath)) }
    }

    private suspend fun isBrowserAutoApproveForCwd(cwd: String?): Boolean {
        val clean = cwd?.takeIf { it.isNotBlank() } ?: return false
        val botId = botRegistry.resolveForCwd(File(clean)).workspace?.id
            ?: worktreeManager.listAll()
                .firstOrNull { paths.normalizePath(it.worktreePath) == paths.normalizePath(clean) }
                ?.botId
        val mode = permissionModeForBot(botId)
        return mode == PermissionMode.WORKSPACE_AUTO || mode == PermissionMode.FULL_AUTO
    }

    private fun builtInTools(binding: SessionBinding): List<CodingTool> = buildList {
        val (policy, _) = resolvePolicyForCwdSync(binding.current()?.cwd)
        if (policy.isBaseToolEnabled("present")) {
            add(
                presentTool(
                    miniappLookup = miniappLookup(miniappStore),
                    miniappsEnabled = false,
                    session = { binding.current() },
                    cardExists = { cardId -> binding.hasCardToolResult(cardId) },
                ),
            )
        }
        if (policy.isBaseToolEnabled("todo_write")) {
            add(
                todoWriteTool(
                    sessionId = { binding.current()?.sessionId },
                    post = { sid, type, payload, text ->
                        runtimeHost.postPluginMessage(sid, type, payload, text, display = true)
                    },
                ),
            )
        }
        val disabled = settingsStore.current().disabledExtensions.toSet()
        if ("builtin:web" !in disabled) {
            addAll(webTools(webProvider).filter { policy.isBaseToolEnabled(it.name) })
            addAll(
                desktopBrowserTools(
                    bridge = desktopBrowserBridge,
                    binding = binding,
                    approvalPolicy = ToolApprovalPolicy.Interactive(
                        modeProvider = { PermissionMode.ASK_COMMANDS },
                        toolApprovalCenter = toolApprovalCenter,
                    ),
                    isAllowed = { isBrowserToolAllowedForCwd(binding.current()?.cwd) },
                    autoApprove = { isBrowserAutoApproveForCwd(binding.current()?.cwd) },
                ),
            )
        }
        if ("builtin:planning" !in disabled) {
            if (policy.isBaseToolEnabled("goal")) {
                addAll(
                    goalTools(
                        binding = binding,
                        service = goalService,
                        runningJobsCount = { sid ->
                            if (jobRegistryLazy.isInitialized()) jobRegistry.runningSnapshots(sid).size else 0
                        },
                    ),
                )
            }
            if (policy.isBaseToolEnabled("job")) {
                addAll(jobTools(binding, jobRegistry))
            }
            if (policy.isBaseToolEnabled("timer")) {
                addAll(timerTools(timerService, binding, hasCalendarTool = false))
            }
        }
        if ("builtin:memory" !in disabled) {
            addAll(
                memoryTools(
                    store = memoryStore,
                    agentService = memoryAgentService,
                    scope = {
                        resolvePolicyForCwdSync(binding.current()?.cwd).first.effectiveMemoryScope()
                    },
                    allowDispatch = {
                        val (p, isHome) = resolvePolicyForCwdSync(binding.current()?.cwd)
                        p.effectiveMemoryDispatch(isHome)
                    },
                    sessionId = { binding.current()?.sessionId },
                    isSessionExcluded = ::isSessionMemoryDisabled,
                ),
            )
        }
    }

    private fun workerToolContext(
        botCwd: String,
        workerMemoryKey: String,
        approvalCenter: QuestionCenter,
        workerId: String,
        workerSessionFile: File,
        memoryScope: MemoryAccessScope,
        disabledExtensions: Set<String>,
    ): AppToolContext {
        val workerTimerBinding = SessionBinding(supportsChatDelivery = true).apply {
            bind(
                BoundSession(
                    sessionId = SuperRuntime.workerSessionId(workerId),
                    sessionFile = workerSessionFile.absolutePath,
                    cwd = botCwd,
                ),
            )
        }
        return AppToolContext(
            questionCenter = approvalCenter,
            jobRegistryProvider = { workerJobRegistry },
            isBaseToolEnabled = { _, toolName ->
                resolvePolicyForCwdSync(botCwd).first.isBaseToolEnabled(toolName)
            },
            supportsPlugins = false,
            extraToolFactories = listOf(
                { _, binding ->
                    val (policy, _) = resolvePolicyForCwdSync(botCwd)
                    buildList {
                        if (policy.isBaseToolEnabled("present")) {
                            add(
                                presentTool(
                                    miniappLookup = miniappLookup(miniappStore),
                                    miniappsEnabled = false,
                                    session = { binding.current() },
                                    cardExists = { cardId -> binding.hasCardToolResult(cardId) },
                                ),
                            )
                        }
                        if (policy.isBaseToolEnabled("todo_write")) {
                            add(
                                todoWriteTool(
                                    sessionId = { binding.current()?.sessionId },
                                    post = { sid, type, payload, text ->
                                        localWorkerPool.postCustomMessage(sid, type, payload, text)
                                    },
                                ),
                            )
                        }
                        if ("builtin:planning" !in disabledExtensions) {
                            if (policy.isBaseToolEnabled("timer")) {
                                addAll(timerTools(timerService, workerTimerBinding, hasCalendarTool = false))
                            }
                            if (policy.isBaseToolEnabled("job")) {
                                addAll(jobTools(binding, workerJobRegistry))
                            }
                        }
                        if ("builtin:web" !in disabledExtensions) {
                            addAll(webTools(webProvider).filter { policy.isBaseToolEnabled(it.name) })
                            addAll(
                                desktopBrowserTools(
                                    bridge = desktopBrowserBridge,
                                    binding = binding,
                                    approvalPolicy = ToolApprovalPolicy.Autonomous,
                                    isAllowed = { isBrowserToolAllowedForCwd(botCwd) },
                                ),
                            )
                        }
                        if ("builtin:memory" !in disabledExtensions && memoryScope != MemoryAccessScope.OFF) {
                            addAll(
                                memoryTools(
                                    store = memoryStore,
                                    agentService = null,
                                    scope = { memoryScope },
                                    allowDispatch = { false },
                                    sessionId = { workerMemoryKey },
                                    isSessionExcluded = { false },
                                ),
                            )
                        }
                    }
                },
            ),
        )
    }

    fun findRemoteBotByWorkspaceId(workspaceId: String): RemoteBot? =
        _remoteBots.value.firstOrNull { RemoteWorkspaces.workspaceId(it) == workspaceId }

    suspend fun listMergedBots(): List<io.github.sadami3066.sora.runtime.RuntimeWorkspace> =
        botRegistry.listAllBots() + RemoteWorkspaces.workspaces(remoteWorkspaceRoot, _remoteBots.value)

    data class RemoteMirrorRef(
        val workspace: io.github.sadami3066.sora.runtime.RuntimeWorkspace,
        val peerSessionId: String,
        val filePath: String,
    )

    private val remoteMirrorRefs = java.util.concurrent.ConcurrentHashMap<String, RemoteMirrorRef>()
    private val remoteHydrateLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private val remoteBotListLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    fun forgetRemoteMirrorRef(sessionId: String) {
        remoteMirrorRefs.remove(sessionId)
        remoteHydrateLocks.remove(sessionId)
    }

    suspend fun resolveRemoteMirrorRef(sessionId: String): RemoteMirrorRef? {
        remoteMirrorRefs[sessionId]?.let { cached ->
            val currentWs = RemoteWorkspaces.workspaces(remoteWorkspaceRoot, _remoteBots.value)
                .firstOrNull { it.id == cached.workspace.id }
                ?: cached.workspace
            return cached.copy(workspace = currentWs)
        }
        val remoteWorkspaces = RemoteWorkspaces.workspaces(remoteWorkspaceRoot, _remoteBots.value)
        for (ws in remoteWorkspaces) {
            val summary = runCatching { runtimeHost.sessions(ws.id) }
                .getOrDefault(emptyList())
                .firstOrNull { it.id == sessionId }
                ?: continue
            val peerId = withContext(Dispatchers.IO) {
                io.github.sadami3066.sora.remote.RemoteSessionBrowser.readPeerSessionId(File(summary.filePath))
            } ?: io.github.sadami3066.sora.remote.RemoteSessionRegistry.peerSessionId(sessionId)
                ?: return null
            val ref = RemoteMirrorRef(ws, peerId, summary.filePath)
            remoteMirrorRefs[sessionId] = ref
            return ref
        }
        return null
    }

    suspend fun listRemoteBotSessions(
        workspace: io.github.sadami3066.sora.runtime.RuntimeWorkspace,
    ): List<io.github.sadami3066.sora.host.server.SessionSummaryDto> =
        remoteBotListLocks.computeIfAbsent(workspace.id) { kotlinx.coroutines.sync.Mutex() }.withLock {
            listRemoteBotSessionsLocked(workspace)
        }

    private suspend fun listRemoteBotSessionsLocked(
        workspace: io.github.sadami3066.sora.runtime.RuntimeWorkspace,
    ): List<io.github.sadami3066.sora.host.server.SessionSummaryDto> {
        val remote = workspace.remote ?: return emptyList()
        val busyIds = runtimeHost.busySessionIds.value
        val localSummaries = runCatching { runtimeHost.sessions(workspace.id) }.getOrDefault(emptyList())
        val peerToLocal = HashMap<String, io.github.sadami3066.sora.runtime.ConversationSummary>()
        withContext(Dispatchers.IO) {
            for (s in localSummaries) {
                val peerId = io.github.sadami3066.sora.remote.RemoteSessionBrowser.readPeerSessionId(File(s.filePath))
                    ?: io.github.sadami3066.sora.remote.RemoteSessionRegistry.peerSessionId(s.id)
                if (!peerId.isNullOrBlank()) {
                    peerToLocal.putIfAbsent(peerId, s)
                    remoteMirrorRefs[s.id] = RemoteMirrorRef(workspace, peerId, s.filePath)
                }
            }
        }
        if (remote.online) {
            val outcome = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                relayLive.listRemoteSessions(remote.deviceId, remote.botId, includeArchived = false)
            }
            if (outcome is io.github.sadami3066.sora.data.relay.RemoteSessionsOutcome.Ok) {
                val activePeerSessions = outcome.sessions.filterNot { it.archived }
                val authoritativePeerIds = activePeerSessions.mapTo(HashSet()) { it.id }
                val prunedIds = withContext(Dispatchers.IO) {
                    io.github.sadami3066.sora.remote.RemoteSessionBrowser.pruneStaleMirrors(
                        runtime = runtimeHost,
                        workspace = workspace,
                        authoritativePeerSessionIds = authoritativePeerIds,
                    )
                }
                prunedIds.forEach { prunedId -> forgetRemoteMirrorRef(prunedId) }
                val prunedSet = prunedIds.toSet()

                val matchedLocalIds = HashSet<String>()
                val merged = ArrayList<io.github.sadami3066.sora.host.server.SessionSummaryDto>(activePeerSessions.size)
                for (peer in activePeerSessions) {
                    val existingLocal = peerToLocal[peer.id]?.takeUnless { it.id in prunedSet }
                    val local = existingLocal ?: withContext(Dispatchers.IO) {
                        io.github.sadami3066.sora.remote.RemoteSessionBrowser.ensureStubMirror(
                            runtime = runtimeHost,
                            agentDir = paths.homeDir,
                            workspace = workspace,
                            peerSessionId = peer.id,
                            title = peer.title,
                            updatedAt = peer.updatedAt,
                            pinned = peer.pinned,
                            archived = false,
                        )
                    }
                    matchedLocalIds.add(local.id)
                    remoteMirrorRefs[local.id] = RemoteMirrorRef(workspace, peer.id, local.filePath)
                    merged.add(
                        io.github.sadami3066.sora.host.server.SessionSummaryDto(
                            id = local.id,
                            title = peer.title.takeIf { it.isNotBlank() && it != "Untitled" }
                                ?: local.title.ifBlank { peer.title },
                            updatedAt = peer.updatedAt.takeIf { it > 0L } ?: local.updatedAt,
                            filePath = local.filePath,
                            cwd = local.cwd.ifBlank { workspace.cwd },
                            pinned = peer.pinned,
                            archived = false,
                            memoryExcluded = local.memoryExcluded,
                            busy = peer.busy || local.id in busyIds,
                        ),
                    )
                }
                // Keep locally active/busy mirrors that may not yet have appeared in peer's session list
                for (s in localSummaries) {
                    if (s.id !in matchedLocalIds && s.id !in prunedSet && !s.archived && s.id in busyIds) {
                        merged.add(
                            io.github.sadami3066.sora.host.server.SessionSummaryDto(
                                id = s.id,
                                title = s.title,
                                updatedAt = s.updatedAt,
                                filePath = s.filePath,
                                cwd = s.cwd.ifBlank { workspace.cwd },
                                pinned = s.pinned,
                                archived = false,
                                memoryExcluded = s.memoryExcluded,
                                busy = true,
                            ),
                        )
                    }
                }
                return merged.sortedWith(
                    compareByDescending<io.github.sadami3066.sora.host.server.SessionSummaryDto> { it.pinned }
                        .thenByDescending { it.updatedAt },
                )
            }
        }
        return localSummaries
            .filterNot { it.archived }
            .sortedWith(
                compareByDescending<io.github.sadami3066.sora.runtime.ConversationSummary> { it.pinned }
                    .thenByDescending { it.updatedAt },
            )
            .map { s ->
                io.github.sadami3066.sora.host.server.SessionSummaryDto(
                    id = s.id,
                    title = s.title,
                    updatedAt = s.updatedAt,
                    filePath = s.filePath,
                    cwd = s.cwd.ifBlank { workspace.cwd },
                    pinned = s.pinned,
                    archived = false,
                    memoryExcluded = s.memoryExcluded,
                    busy = s.id in busyIds,
                )
            }
    }

    enum class RemoteSessionSyncResult { Ok, Deleted, Skipped }

    suspend fun syncRemoteSessionHistoryIfNeeded(sessionId: String): RemoteSessionSyncResult {
        val ref = resolveRemoteMirrorRef(sessionId) ?: return RemoteSessionSyncResult.Skipped
        val remote = ref.workspace.remote ?: return RemoteSessionSyncResult.Skipped
        val isOnline = _remoteBots.value.any {
            it.deviceId == remote.deviceId && it.botId == remote.botId && it.online
        }
        if (!isOnline) return RemoteSessionSyncResult.Skipped
        if (sessionId in runtimeHost.busySessionIds.value ||
            io.github.sadami3066.sora.remote.RemoteSessionRegistry.isPassiveStreaming(sessionId)
        ) {
            return RemoteSessionSyncResult.Skipped
        }
        val lock = remoteHydrateLocks.computeIfAbsent(sessionId) { kotlinx.coroutines.sync.Mutex() }
        return lock.withLock {
            if (sessionId in runtimeHost.busySessionIds.value ||
                io.github.sadami3066.sora.remote.RemoteSessionRegistry.isPassiveStreaming(sessionId)
            ) {
                return@withLock RemoteSessionSyncResult.Skipped
            }
            val outcome = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                relayLive.getRemoteHistory(remote.deviceId, remote.botId, ref.peerSessionId)
            } ?: return@withLock RemoteSessionSyncResult.Skipped
            when (outcome) {
                is io.github.sadami3066.sora.data.relay.RemoteHistoryOutcome.Failed -> {
                    if (outcome.error.code == "session_not_found") {
                        forgetRemoteMirrorRef(sessionId)
                        runCatching { runtimeHost.deleteSession(sessionId) }
                        return@withLock RemoteSessionSyncResult.Deleted
                    }
                    RemoteSessionSyncResult.Skipped
                }
                is io.github.sadami3066.sora.data.relay.RemoteHistoryOutcome.Ok -> {
                    val existingSummary = runCatching { runtimeHost.sessions(ref.workspace.id) }
                        .getOrDefault(emptyList())
                        .firstOrNull { it.id == sessionId }
                        ?: io.github.sadami3066.sora.runtime.ConversationSummary(
                            id = sessionId,
                            title = outcome.history.title.orEmpty(),
                            updatedAt = System.currentTimeMillis(),
                            filePath = ref.filePath,
                            cwd = ref.workspace.cwd,
                        )
                    withContext(Dispatchers.IO) {
                        io.github.sadami3066.sora.remote.RemoteSessionBrowser.materializeHistoryInPlace(
                            runtime = runtimeHost,
                            agentDir = paths.homeDir,
                            workspace = ref.workspace,
                            history = outcome.history,
                            existingSummary = existingSummary,
                        )
                    }
                    RemoteSessionSyncResult.Ok
                }
                else -> RemoteSessionSyncResult.Skipped
            }
        }
    }

    private fun remoteTargetFor(cwd: String): RemoteSessionTarget? {
        val normCwd = paths.normalizePath(cwd)
        val bot = _remoteBots.value.firstOrNull { candidate ->
            paths.normalizePath(RemoteWorkspaces.directory(remoteWorkspaceRoot, candidate).absolutePath) == normCwd
        } ?: return null
        return RemoteSessionTarget(
            deviceId = bot.deviceId,
            deviceName = bot.deviceName,
            botId = bot.botId,
            botName = bot.botName,
            isOnline = {
                _remoteBots.value.any { cur ->
                    cur.deviceId == bot.deviceId && cur.botId == bot.botId && cur.online
                }
            },
        )
    }

    private suspend fun normalizeImageFile(file: File): ImagePart? = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L || file.length() > 10L * 1024L * 1024L) return@withContext null
        val mime = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> return@withContext null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@withContext null
        ImagePart(
            data = Base64.getEncoder().encodeToString(bytes),
            mimeType = mime,
            path = file.absolutePath,
        )
    }

    private suspend fun buildRemoteBlueprints(): List<io.github.sadami3066.sora.runtime.BotBlueprint> {
        superTaskStore.ensure()
        val selfId = currentSelfDeviceId()
        return _remoteBots.value.map { rb ->
            val caps = rb.botCapabilities
            val supportsWorker = "super-worker" in rb.capabilities
            val canonicalRef = SuperRuntime.canonicalBotRef(rb.deviceId, rb.botId)
            io.github.sadami3066.sora.runtime.BotBlueprint(
                ref = canonicalRef,
                botId = rb.botId,
                name = rb.botName,
                avatar = AvatarCodec.normalizeToDataUrl(rb.avatar),
                intro = rb.intro,
                deviceId = rb.deviceId,
                deviceName = rb.deviceName,
                online = rb.online,
                capabilities = io.github.sadami3066.sora.runtime.BotCapabilitiesSummary(
                    skills = caps?.skills.orEmpty(),
                    plugins = caps?.plugins.orEmpty(),
                    mcpServers = caps?.mcpServers.orEmpty(),
                    screenTools = caps?.screenTools ?: false,
                    miniappTools = caps?.miniappTools ?: false,
                    browserTools = caps?.browserTools ?: false,
                    memoryDispatch = caps?.memoryDispatch ?: false,
                    memoryScope = caps?.memoryScope?.let { MemoryAccessScope.fromWire(it) }
                        ?: MemoryAccessScope.PERSONAL,
                    disabledBaseTools = caps?.disabledBaseTools.orEmpty(),
                ),
                supportsSuperWorker = supportsWorker,
                enabledInSuper = superTaskStore.isBotEnabled(canonicalRef, selfId),
            )
        }
    }

    private suspend fun buildLocalBlueprints(): List<io.github.sadami3066.sora.runtime.BotBlueprint> {
        superTaskStore.ensure()
        val selfId = currentSelfDeviceId()
        val bots = botRegistry.listAllBots()
        val deviceName = settingsStore.current().deviceName
        val disabledExt = settingsStore.current().disabledExtensions.toSet()
        return bots.map { ws ->
            val resolved = botRegistry.resolveForCwd(File(ws.cwd))
            val ext = extensionRegistry.snapshot(ws.cwd)
            val allSkills = ext.skills.map { it.name }.sorted()
            val allMcp = ext.mcp.servers.filterValues { it.enabled }.keys.sorted()
            val exclusions = exclusionsForCwd(ws.cwd, resolved.policy, disabledExt)
            val canonicalRef = SuperRuntime.canonicalBotRef(selfId, ws.id)
            io.github.sadami3066.sora.runtime.BotBlueprint(
                ref = canonicalRef,
                botId = ws.id,
                name = ws.name,
                avatar = AvatarCodec.normalizeToDataUrl(ws.avatar),
                intro = ws.intro.orEmpty(),
                deviceId = selfId,
                deviceName = deviceName,
                online = true,
                capabilities = io.github.sadami3066.sora.runtime.BotCapabilitiesSummary(
                    skills = allSkills.filterNot { it in exclusions.skills },
                    plugins = emptyList(),
                    mcpServers = allMcp.filterNot { it in exclusions.mcpServers },
                    screenTools = false,
                    miniappTools = false,
                    browserTools = desktopBrowserBridge.isAvailable() &&
                        resolved.policy.effectiveBrowserTools(defaultEnabled = true),
                    memoryDispatch = resolved.policy.effectiveMemoryDispatch(ws.isHome),
                    memoryScope = resolved.policy.effectiveMemoryScope(),
                    disabledBaseTools = resolved.policy.disabledBaseTools.sorted(),
                ),
                supportsSuperWorker = true,
                enabledInSuper = superTaskStore.isBotEnabled(canonicalRef, selfId),
                defaultModel = ws.defaultModel ?: settingsStore.read(),
            )
        }
    }

    fun resolveSuperTimerTarget(rawSessionId: String): Triple<String, String, String>? {
        val clean = rawSessionId.trim()
        if (clean == SuperRuntime.SUPER_THREAD_SESSION_ID) {
            val routerDir = File(paths.superDir, "router")
            val workspaceDir = File(routerDir, "workspace").apply { mkdirs() }
            val sessionFile = File(routerDir, "session.jsonl")
            return Triple(SuperRuntime.SUPER_THREAD_SESSION_ID, sessionFile.absolutePath, workspaceDir.absolutePath)
        }
        val workerId = SuperRuntime.parseWorkerSessionId(clean) ?: return null
        val rec = superTaskStore.currentWorker(workerId) ?: return null
        val sessionFile = localWorkerPool.workerSessionFile(rec.botId, rec.workerId)
        val workspaceDir = localWorkerPool.workerWorkspaceDirFor(rec.workerId)
            ?: File(paths.superDir, "router/workspace").apply { mkdirs() }
        return Triple(
            SuperRuntime.workerSessionId(rec.workerId),
            sessionFile.absolutePath,
            workspaceDir.absolutePath,
        )
    }

    private suspend fun buildWorkerInspectExtras(workerId: String, sdkSessionId: String?): WorkerInspectExtras {
        val targetTimerSessionId = SuperRuntime.workerSessionId(workerId)
        val activeTimers = runCatching {
            timerService.list()
                .filter { it.sessionId == targetTimerSessionId }
                .map { timer ->
                    WorkerTimerSummary(
                        id = timer.id,
                        name = timer.name,
                        enabled = timer.enabled,
                        nextRunAt = timer.nextRunAt,
                    )
                }
        }.getOrDefault(emptyList())
        val runningJobs = if (!sdkSessionId.isNullOrBlank()) {
            workerJobRegistry.jobs.value
                .filter { it.sessionId == sdkSessionId && it.status == JobStatus.RUNNING }
                .map { job -> WorkerJobSummary(jobId = job.id, command = job.command, status = job.status) }
        } else {
            emptyList()
        }
        return WorkerInspectExtras(activeTimers = activeTimers, runningJobs = runningJobs)
    }

    private data class ResolvedExclusions(
        val skills: Set<String>,
        val mcpServers: Set<String>,
    )

    private suspend fun exclusionsForCwd(
        cwd: String,
        policy: io.github.sadami3066.sora.data.WorkspaceToolPolicy,
        disabledExtensions: Set<String>,
    ): ResolvedExclusions {
        val skills = runCatching { skillCatalog.list(cwd).map { it.name }.toSet() }.getOrDefault(emptySet())
        val enabledSkills = policy.enabledSkills(skills).filterNot { "skill:$it" in disabledExtensions }.toSet()
        val mcpServers = runCatching { mcpConfigStore.load().servers.keys }.getOrDefault(emptySet())
        val enabledMcp = policy.enabledMcpServers(mcpServers).filterNot { "mcp:$it" in disabledExtensions }.toSet()
        return ResolvedExclusions(
            skills = skills - enabledSkills,
            mcpServers = mcpServers - enabledMcp,
        )
    }

    private fun currentWorkerCompactionSettings(): CompactionSettings {
        val superCfg = settingsStore.current().superMode
        val ratio = if (superCfg.workerCompactionOverrideEnabled) {
            superCfg.workerCompactionTriggerPercent
        } else {
            settingsStore.current().compactionTriggerPercent
        }
        return CompactionSettings(enabled = true, triggerRatio = ratio / 100.0)
    }

    private suspend fun isSessionMemoryDisabled(sessionId: String): Boolean {
        if (sessionId.startsWith(SuperRuntime.SUPER_THREAD_SESSION_ID) ||
            sessionId.startsWith(SuperRuntime.WORKER_SESSION_PREFIX)
        ) {
            return false
        }
        if (runtimeHost.isSessionMemoryExcluded(sessionId)) return true
        val cwd = runtimeHost.sessionCwd(sessionId) ?: return false
        val ownerCwd = resolveOwnerCwd(cwd) ?: cwd
        return botRegistry.policyForCwd(ownerCwd).effectiveMemoryScope() == MemoryAccessScope.OFF
    }

    suspend fun applyPolicyChangeForCwd(changedCwd: String, emitRelaySync: Boolean = true) {
        val normChanged = runCatching { paths.normalizePath(changedCwd) }.getOrDefault(changedCwd)
        val bot = botRegistry.listAllBots().firstOrNull {
            runCatching { paths.normalizePath(it.cwd) }.getOrDefault(it.cwd) == normChanged
        }
        val botCwds = bot?.let { cwdsForLocalBot(it) } ?: setOf(normChanged)
        val policy = resolvePolicyForCwdSync(changedCwd).first
        if (!policy.isBaseToolEnabled("goal")) {
            runCatching {
                val botSessionIds = runtimeHost.allSessions()
                    .filter { s -> runCatching { paths.normalizePath(s.cwd) }.getOrNull() in botCwds }
                    .map { it.id }
                goalService.pauseSessions(botSessionIds)
            }
        }
        if (runtimeHostLazy.isInitialized()) {
            runCatching { runtimeHost.reconfigureWorkspace(botCwds) }
        }
        if (localWorkerPoolLazy.isInitialized() && bot != null) {
            runCatching { localWorkerPool.invalidateBot(bot.id) }
        }
        if (superOrchestratorLazy.isInitialized()) {
            runCatching { superOrchestrator.refreshBlueprints() }
        }
        if (relayLiveLazy.isInitialized()) {
            relayLive.refreshBots()
            if (emitRelaySync && bot != null) {
                relayLive.emitSyncEvent(
                    io.github.sadami3066.sora.data.relay.RelaySyncEvent(
                        kind = "capabilities_changed",
                        botId = bot.id,
                    ),
                )
            }
        }
        notifyBotsChanged("policy:${bot?.id ?: "cwd"}")
    }

    private suspend fun readMemoryGuidance(): String? = withContext(Dispatchers.IO) {
        val docFile = listOf("AGENTS.override.md", "AGENTS.md")
            .map { File(paths.memoryDir, it) }
            .firstOrNull { it.isFile && it.canRead() }
            ?: return@withContext null
        runCatching { docFile.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() } }.getOrNull()
    }

    private fun startMemoryObservers() {
        scope.launch {
            botRegistry.policyStore.cwdChanges.collect { changedCwd ->
                runCatching { applyPolicyChangeForCwd(changedCwd, emitRelaySync = false) }
            }
        }
        memoryEventJob = scope.launch {
            runtimeHost.events.collect { sessionEvent ->
                when (val event = sessionEvent.event) {
                    is RuntimeEvent.PluginCustomMessage -> {
                        val card = runCatching {
                            cardJson.decodeFromString(AnswerCardPayload.serializer(), event.payload)
                        }.getOrNull()
                        if (card != null) {
                            extensionRegistry.emitAnswerCard(card)
                        }
                    }
                    is RuntimeEvent.RunStarted -> idleDebounceJobs.remove(sessionEvent.sessionId)?.cancel()
                    is RuntimeEvent.RunFinished -> {
                        val sid = sessionEvent.sessionId
                        idleDebounceJobs.remove(sid)?.cancel()
                        idleDebounceJobs[sid] = scope.launch {
                            val currentJob = kotlin.coroutines.coroutineContext[Job]
                            try {
                                val debounceMs = memoryPreferencesStore.read()
                                    .hotIdleDebounceSeconds
                                    .coerceIn(15, 600) * 1_000L
                                delay(debounceMs)
                                val branch = runtimeHost.sessionBranch(sid)
                                memoryAgentService.launchIdleSession(
                                    sessionId = sid,
                                    sessionFile = branch?.first,
                                    entries = branch?.second,
                                )
                            } finally {
                                if (currentJob != null) {
                                    idleDebounceJobs.remove(sid, currentJob)
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private class DeferredCoordinator(
        private val delegate: () -> MemoryConsolidationCoordinator,
    ) : MemoryConsolidationCoordinator {
        override suspend fun prepareForConsolidation(
            forceManual: Boolean,
            minIntervalMs: Long,
        ): ConsolidationLeaseResult = delegate().prepareForConsolidation(forceManual, minIntervalMs)

        override suspend fun onConsolidationCompleted(leaseId: String?, finishedAt: Long) {
            delegate().onConsolidationCompleted(leaseId, finishedAt)
        }

        override suspend fun onConsolidationFinished(leaseId: String?) {
            delegate().onConsolidationFinished(leaseId)
        }
    }

    private companion object {
        val DESKTOP_SUPER_PLATFORM_PROFILE = SuperPlatformProfile(
            deviceNoun = "this computer",
            hasCalendar = false,
            hasScreenAutomation = false,
            hasMiniapps = false,
            hasPlugins = false,
            isDesktop = true,
        )
    }
}
