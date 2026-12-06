package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.ai.Provider
import io.github.sadami3066.sora.sdk.coding.session.SessionEntry
import io.github.sadami3066.sora.sdk.coding.session.SessionEvent
import io.github.sadami3066.sora.sdk.coding.session.SessionManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath

class AgentRuntimeHost internal constructor(
    private val homeDir: File,
    private val botsDir: File,
    private val engineFactory: suspend (File, String?) -> SessionEngine,
    private val modelSettings: ModelSettings,
    private val workspaces: WorkspaceDirectory,
    private val providers: ProviderDirectory,
    private val backgroundScope: CoroutineScope,
    private val goalDriver: GoalDriver?,
    private val sessionCleaner: ((String) -> Unit)?,
    private val sessionArchived: ((String) -> Unit)?,
    private val runLedger: RunLedger = RunLedger(null),
    private val keepHandleAlive: (String) -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
    private val sessionMemoryExclusionChanged: ((String, Boolean) -> Unit)? = null,
    private val hasRunningWakeableJobs: (String) -> Boolean = { false },
    private val willAutoRetryFailure: (String, String?) -> Boolean = { _, _ -> false },
    private val selfDeviceIdProvider: () -> String = { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID },
    private val configuredProviderIds: (() -> Set<String>)? = null,
    private val resolveWorkingDir: suspend (RuntimeWorkspace) -> String = { it.defaultWorkingDir() },
    private val drainPendingGroupNotices: suspend (String) -> List<GroupLifecycleNotice> = { emptyList() },
    private val groupTurnLabelProvider: (String) -> String? = { null },
    private val peekPendingGroupNotices: (suspend (String) -> List<GroupLifecycleNotice>)? = null,
    private val ackPendingGroupNotices: (suspend (String, Int) -> Unit)? = null,
) : AgentRuntime {
    constructor(
        homeDir: File,
        botsDir: File,
        engineFactory: suspend (File, String?) -> SessionEngine,
        modelConfigStore: ModelSettings,
        workspaceStore: WorkspaceStore,
        providers: ProviderCatalog,
        backgroundScope: CoroutineScope,
        goalDriver: GoalDriver? = null,
        sessionCleaner: ((String) -> Unit)? = null,
        sessionArchived: ((String) -> Unit)? = null,
        runLedger: RunLedger = RunLedger(null),
        keepHandleAlive: (String) -> Boolean = { true },
        clock: () -> Long = System::currentTimeMillis,
        remoteWorkspaces: suspend () -> List<RuntimeWorkspace> = { emptyList() },
        sessionMemoryExclusionChanged: ((String, Boolean) -> Unit)? = null,
        hasRunningWakeableJobs: (String) -> Boolean = { false },
        willAutoRetryFailure: (String, String?) -> Boolean = { _, _ -> false },
        selfDeviceIdProvider: () -> String = { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID },
        configuredProviderIds: (() -> Set<String>)? = null,
        resolveWorkingDir: suspend (RuntimeWorkspace) -> String = { it.defaultWorkingDir() },
        drainPendingGroupNotices: suspend (String) -> List<GroupLifecycleNotice> = { emptyList() },
        groupTurnLabelProvider: (String) -> String? = { null },
        peekPendingGroupNotices: (suspend (String) -> List<GroupLifecycleNotice>)? = null,
        ackPendingGroupNotices: (suspend (String, Int) -> Unit)? = null,
    ) : this(
        homeDir = homeDir,
        botsDir = botsDir,
        engineFactory = engineFactory,
        modelSettings = modelConfigStore,
        workspaces = MergedWorkspaceDirectory(WorkspaceStoreDirectory(workspaceStore), remoteWorkspaces),
        providers = providers,
        backgroundScope = backgroundScope,
        goalDriver = goalDriver,
        sessionCleaner = sessionCleaner,
        sessionArchived = sessionArchived,
        runLedger = runLedger,
        keepHandleAlive = keepHandleAlive,
        clock = clock,
        sessionMemoryExclusionChanged = sessionMemoryExclusionChanged,
        hasRunningWakeableJobs = hasRunningWakeableJobs,
        willAutoRetryFailure = willAutoRetryFailure,
        selfDeviceIdProvider = selfDeviceIdProvider,
        configuredProviderIds = configuredProviderIds,
        resolveWorkingDir = resolveWorkingDir,
        drainPendingGroupNotices = drainPendingGroupNotices,
        groupTurnLabelProvider = groupTurnLabelProvider,
        peekPendingGroupNotices = peekPendingGroupNotices,
        ackPendingGroupNotices = ackPendingGroupNotices,
    )

    private val eventsBuffer = MutableSharedFlow<SessionRuntimeEvent>(
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    override val events: SharedFlow<SessionRuntimeEvent> = eventsBuffer.asSharedFlow()

    private val dispatchResultsBuffer = MutableSharedFlow<BotDispatchTurnResult>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    override val dispatchResults: SharedFlow<BotDispatchTurnResult> = dispatchResultsBuffer.asSharedFlow()

    private val dispatchStartedBuffer = MutableSharedFlow<BotDispatchStarted>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    override val dispatchStarted: SharedFlow<BotDispatchStarted> = dispatchStartedBuffer.asSharedFlow()

    private val sdkEventsBuffer = MutableSharedFlow<SessionSdkEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val sdkEvents: SharedFlow<SessionSdkEvent> = sdkEventsBuffer.asSharedFlow()

    private val sessionClosureBuffer = MutableSharedFlow<SessionClosure>(extraBufferCapacity = 32)
    val sessionClosures: SharedFlow<SessionClosure> = sessionClosureBuffer.asSharedFlow()

    private val busyState = MutableStateFlow<Set<String>>(emptySet())
    override val busySessionIds: StateFlow<Set<String>> = busyState.asStateFlow()

    private val activeRunState = MutableStateFlow<Map<String, ActiveRunSnapshot>>(emptyMap())
    override val activeRuns: StateFlow<Map<String, ActiveRunSnapshot>> = activeRunState.asStateFlow()

    private val botPreviewState = MutableStateFlow<Map<String, BotMessagePreview>>(emptyMap())
    override val botPreviews: StateFlow<Map<String, BotMessagePreview>> = botPreviewState.asStateFlow()

    override val interruptedRuns: StateFlow<List<InterruptedRun>> = runLedger.interruptedRuns

    private val mutex = Mutex()
    private val commands = SessionCommandPlane()
    private val handles = ConcurrentHashMap<String, RuntimeHandle>()
    private val botSessionIds = ConcurrentHashMap<String, String>()
    private val pendingInputsStore = PendingInputsStore(File(homeDir, "state"))
    private val mcp = RuntimeMcp(mutex, handles)

    private val workspaceAdmin = RuntimeWorkspaces(
        mutex = mutex,
        botsDir = botsDir,
        directories = workspaces,
        emitListChanged = { runs.emitListChanged() },
        emitRemoved = { sid -> runs.emitSessionRemoved(sid) },
        stopBot = { botId, cancelQueued -> runs.stopBot(botId, cancelQueued) },
        detachBot = { botId -> pool.detachBot(botId) },
        sessionCleaner = sessionCleaner,
    )

    private val runs: RuntimeRuns = RuntimeRuns(
        mutex = mutex,
        handles = handles,
        commands = commands,
        eventsBuffer = eventsBuffer,
        dispatchResultsBuffer = dispatchResultsBuffer,
        dispatchStartedBuffer = dispatchStartedBuffer,
        busyState = busyState,
        activeRunState = activeRunState,
        backgroundScope = backgroundScope,
        runLedger = runLedger,
        goalDriver = goalDriver,
        handleFor = ::handleFor,
        openBotSession = ::openBotSession,
        botSessionId = ::botSessionId,
        botArtifactsDir = workspaceAdmin::botArtifactsDir,
        selfDeviceIdProvider = selfDeviceIdProvider,
        awaitSessionReady = ::awaitSessionReady,
        isCurrentHandle = ::isCurrentHandle,
        sweepIdleHandles = ::sweepIdleHandles,
        reconfigureSession = ::reconfigureSession,
        pendingInputsStore = pendingInputsStore,
        hasRunningWakeableJobs = hasRunningWakeableJobs,
        willAutoRetryFailure = willAutoRetryFailure,
        clock = clock,
        ensureHandleModelConfigured = { handle -> pool.syncHandleModel(handle, forceDefaultForDraft = false) },
        updateBotPreview = ::setBotPreview,
        refreshBotPreviewFromDisk = ::refreshBotPreviewAsync,
        drainPendingGroupNotices = drainPendingGroupNotices,
        groupTurnLabelProvider = groupTurnLabelProvider,
        peekPendingGroupNotices = peekPendingGroupNotices,
        ackPendingGroupNotices = ackPendingGroupNotices,
    )

    private val translator: RuntimeEventTranslator = RuntimeEventTranslator(
        sdkEvents = sdkEventsBuffer,
        emit = runs::emit,
        emitActivity = runs::emitActivity,
        emitTerminal = runs::emitTerminal,
        emitUsage = runs::emitUsage,
        admitQueuedInput = runs::admitQueuedInput,
        onRunProgress = runs::recordRunProgress,
        onToolFinished = runs::recordDispatchToolFinished,
    )

    private val pool: RuntimePool = RuntimePool(
        mutex = mutex,
        handles = handles,
        botSessionIds = botSessionIds,
        commands = commands,
        workspaceOrNull = workspaceAdmin::findOrNull,
        botSessionFileFor = workspaceAdmin::botSessionFile,
        botArchiveDirFor = workspaceAdmin::botArchiveDir,
        engineFactory = engineFactory,
        modelSettings = modelSettings,
        keepHandleAlive = keepHandleAlive,
        translator = translator,
        mcp = mcp,
        publishBusy = runs::publishBusy,
        publishActiveRun = runs::publishActiveRun,
        clearActiveRun = runs::clearActiveRun,
        emitListChanged = runs::emitListChanged,
        emitBotReset = runs::emitBotReset,
        onSessionClosed = { sessionId, reason ->
            sessionClosureBuffer.tryEmit(SessionClosure(sessionId, reason))
        },
        onSessionArchived = sessionArchived,
        onBeforeRewind = sessionCleaner,
        clock = clock,
        resolveDefaultModel = { botId, cwd -> workspaceAdmin.defaultModelForBot(botId, cwd, modelSettings.read()) },
        pendingInputsStore = pendingInputsStore,
        providers = providers,
        configuredProviderIds = configuredProviderIds,
        resolveWorkingDir = resolveWorkingDir,
        onBotPreviewUpdated = ::setBotPreview,
    )

    init {
        backgroundScope.launch {
            while (isActive) {
                delay(HandleBudget.SWEEP_INTERVAL_MS)
                try {
                    sweepIdleHandles()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    logWarn(TAG, "idle handle sweep failed", error)
                }
            }
        }
        goalDriver?.terminalEvents?.let { terminalFlow ->
            backgroundScope.launch {
                terminalFlow.collect { evt ->
                    eventsBuffer.tryEmit(
                        SessionRuntimeEvent(
                            sessionId = evt.sessionId,
                            event = NoticeEvent(
                                runId = runs.activeRunId(evt.sessionId).orEmpty(),
                                notice = TurnNotice.GoalFinished(
                                    completed = evt.completed,
                                    objective = evt.objective,
                                    reason = evt.blockedReason,
                                ),
                            ),
                        ),
                    )
                }
            }
        }
    }

    private val models = RuntimeModels(
        mutex = mutex,
        handles = handles,
        modelSettings = modelSettings,
        providers = providers,
        emit = runs::emit,
    )

    private val sessionsAdmin = RuntimeSessions(
        mutex = mutex,
        handles = handles,
        directories = workspaces,
        archiveDirForBot = workspaceAdmin::botArchiveDir,
        botIdForSession = pool::botIdForSession,
        botSessionFileFor = workspaceAdmin::botSessionFile,
        workspaceOrNull = workspaceAdmin::findOrNull,
        emitListChanged = runs::emitListChanged,
    )

    private var started = false

    override suspend fun start() = mutex.withLock {
        if (started) return@withLock
        homeDir.mkdirs()
        botsDir.mkdirs()
        workspaceAdmin.botWorkspaceDir(HOME_ID).mkdirs()
        if (handles.isEmpty()) {
            try {
                runLedger.loadLeftovers()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logWarn(TAG, "run ledger load failed", error)
            }
        }
        started = true
        backgroundScope.launch(Dispatchers.IO) { seedLocalBotPreviews() }
        scheduleArmedGoalRecovery()
    }

    private fun setBotPreview(botId: String, preview: BotMessagePreview?) {
        val current = botPreviewState.value
        botPreviewState.value = if (preview == null) {
            current - botId
        } else {
            current + (botId to preview)
        }
    }

    private fun refreshBotPreviewAsync(botId: String) {
        backgroundScope.launch(Dispatchers.IO) {
            val preview = SessionJsonlHistoryOps.readLastMessagePreview(botSessionFile(botId))
            setBotPreview(botId, preview)
        }
    }

    private suspend fun seedLocalBotPreviews() {
        val list = runCatching { workspaceAdmin.list() }.getOrDefault(emptyList())
        val current = botPreviewState.value.toMutableMap()
        var changed = false
        for (ws in list) {
            if (ws.remote != null || current.containsKey(ws.id)) continue
            val parsed = SessionJsonlHistoryOps.readLastMessagePreview(botSessionFile(ws.id))
            if (parsed != null) {
                current[ws.id] = parsed
                changed = true
            }
        }
        if (changed) {
            botPreviewState.value = current
        }
    }

    override suspend fun ensureStarted() {
        if (!started) start()
    }

    override suspend fun dismissInterruptedRun(sessionId: String) {
        runLedger.dismiss(sessionId)
        pendingInputsStore.clear(sessionId)
    }

    override suspend fun resumeInterruptedRun(sessionId: String): Boolean =
        runs.resumeInterruptedRun(sessionId)

    fun liveRunSnapshot(sessionId: String): ActiveRunSnapshot? =
        runs.liveRunSnapshot(sessionId)

    suspend fun resumeArmedGoal(sessionId: String): Boolean = runs.resumeArmedGoal(sessionId)

    suspend fun resumeGoalAndRun(sessionId: String, extraRounds: Int? = null): GoalView? =
        runs.resumeGoalAndRun(sessionId, extraRounds)

    private fun scheduleArmedGoalRecovery() {
        val driver = goalDriver ?: return
        backgroundScope.launch {
            delay(1_500L)
            val sessionIds = runCatching { driver.armedActiveSessionIds() }.getOrDefault(emptyList())
            if (sessionIds.isEmpty()) return@launch
            val gate = Semaphore(ARMED_GOAL_RECOVERY_CONCURRENCY)
            for (sessionId in sessionIds) {
                if (!isActive) break
                launch {
                    gate.withPermit {
                        if (!isActive || busySessionIds.value.contains(sessionId)) return@withPermit
                        runCatching {
                            val resumed = runs.resumeArmedGoal(sessionId)
                            if (resumed) {
                                runLedger.dismiss(sessionId)
                            }
                        }.onFailure { error ->
                            logWarn(TAG, "armed goal recovery failed session=$sessionId", error)
                        }
                    }
                }
            }
        }
    }

    override suspend fun workspaces(): List<RuntimeWorkspace> {
        val list = workspaceAdmin.list()
        val cached = botPreviewState.value
        val missingLocal = list.filter { it.remote == null && !cached.containsKey(it.id) }
        val resolved = if (missingLocal.isNotEmpty()) {
            val loaded = withContext(Dispatchers.IO) {
                missingLocal.mapNotNull { ws ->
                    SessionJsonlHistoryOps.readLastMessagePreview(botSessionFile(ws.id))?.let { ws.id to it }
                }
            }
            if (loaded.isNotEmpty()) {
                val merged = cached + loaded
                botPreviewState.value = merged
                merged
            } else {
                cached
            }
        } else {
            cached
        }
        return list.map { ws ->
            if (ws.remote != null) {
                ws
            } else {
                val p = resolved[ws.id]
                if (p == null) ws else ws.copy(lastMessagePreview = p.text, lastMessageAt = p.timestamp)
            }
        }
    }

    fun botRootDir(botId: String): File = workspaceAdmin.botRootDir(botId)

    fun botWorkspaceDir(botId: String): File = workspaceAdmin.botWorkspaceDir(botId)

    fun botSessionFile(botId: String): File = workspaceAdmin.botSessionFile(botId)

    fun botArtifactsDir(botId: String): File = workspaceAdmin.botArtifactsDir(botId)

    override suspend fun createWorkspace(
        name: String,
        avatar: String?,
        intro: String?,
    ): RuntimeWorkspace = workspaceAdmin.create(name, avatar, intro)

    override suspend fun createWorkspaceWithCustomCwd(
        name: String,
        avatar: String?,
        intro: String?,
        customCwd: String?,
    ): RuntimeWorkspace = workspaceAdmin.create(name, avatar, intro, customCwd)

    override suspend fun renameWorkspace(id: String, name: String) = workspaceAdmin.rename(id, name)

    override suspend fun updateWorkspaceProfile(id: String, avatar: String?, intro: String?) {
        workspaceAdmin.updateProfile(id, avatar, intro)
    }

    override suspend fun updateWorkspaceDefaultModel(id: String, model: ModelConfig?) {
        workspaceAdmin.updateDefaultModel(id, model)
    }

    override suspend fun updateWorkspaceSuperEnabled(id: String, enabled: Boolean) {
        workspaceAdmin.updateSuperEnabled(id, enabled)
    }

    override suspend fun updateWorkspaceCustomCwd(id: String, customCwd: String?): RuntimeWorkspace? {
        val updated = workspaceAdmin.updateCustomCwd(id, customCwd) ?: return null
        reconfigureBotSession(updated.id, forceReattach = true)
        return updated
    }

    override suspend fun deleteWorkspace(id: String) {
        workspaceAdmin.delete(id)
        setBotPreview(id, null)
    }

    override suspend fun openBotSession(botId: String): OpenedSession = pool.openBotSession(botId)

    suspend fun openAdhocDirectorySession(cwd: File, sessionFile: File? = null): OpenedSession =
        pool.openAdhocDirectorySession(cwd, sessionFile)

    override suspend fun archiveAndResetBot(botId: String): OpenedSession =
        pool.archiveAndResetBot(botId)

    override suspend fun resetRemoteMirror(botId: String): OpenedSession =
        pool.resetRemoteMirror(botId)

    override suspend fun rewindBotSession(botId: String, beforeUserTurnIndex: Int) =
        pool.rewindBotSession(botId, beforeUserTurnIndex)

    override suspend fun dispatchToBot(
        botId: String,
        dispatchId: String,
        text: String,
        images: List<ImagePart>,
        source: TurnSource,
        frontOfQueue: Boolean,
    ): DispatchAccepted = runs.dispatchToBot(botId, dispatchId, text, images, source, frontOfQueue)

    override fun cancelQueuedDispatch(botId: String, dispatchId: String): Boolean =
        runs.cancelQueuedDispatch(botId, dispatchId)

    override fun promoteQueuedDispatch(botId: String, dispatchId: String): Boolean =
        runs.promoteQueuedDispatch(botId, dispatchId)

    override fun botSessionId(botId: String): String? = pool.botSessionId(botId)

    override fun botIdForSession(sessionId: String): String? = pool.botIdForSession(sessionId)

    override suspend fun archivedBotSessions(botId: String): List<ArchivedSessionSummary> =
        sessionsAdmin.archivedBotSessions(botId)

    override suspend fun readArchivedHistory(botId: String, archiveId: String): List<AssistantMessage> =
        sessionsAdmin.readArchivedHistory(botId, archiveId)

    override suspend fun closeSession(sessionId: String) = pool.close(sessionId)

    override suspend fun closeSessionWithoutMemory(sessionId: String) =
        pool.close(sessionId, captureMemory = false)

    suspend fun closeAllSessions() {
        handles.keys.toList().forEach { sid ->
            runCatching { pool.close(sid) }
        }
    }

    suspend fun closeRemoteDeviceSessions(deviceId: String? = null) {
        val cleanDeviceId = deviceId?.trim()?.takeIf { it.isNotEmpty() }
        val prefix = if (cleanDeviceId != null) "remote:$cleanDeviceId:" else "remote:"
        val targets = handles.values.mapNotNull { handle ->
            val bid = handle.botId ?: return@mapNotNull null
            if (bid.startsWith(prefix)) handle.session.sessionId to bid else null
        }
        for ((sid, botId) in targets) {
            runCatching { pool.close(sid, captureMemory = false) }
            runCatching { botSessionIds.remove(botId, sid) }
        }
    }

    override suspend fun reloadSession(sessionId: String): String = pool.reload(sessionId)

    override suspend fun reconfigureBotSession(botId: String, forceReattach: Boolean) {
        val sid = pool.botSessionId(botId) ?: return
        pool.reconfigureSession(sid, forceReattach = forceReattach)
    }

    suspend fun reloadMcp() {
        val needsReconfigure = mcp.reload()
        for (sessionId in needsReconfigure) {
            runCatching { pool.reconfigureSession(sessionId) }
                .onFailure { logWarn(TAG, "mcp reconfigure upgrade failed session=$sessionId", it) }
        }
    }

    suspend fun reconnectMcp(server: String) = mcp.reconnect(server)

    override suspend fun send(sessionId: String, text: String, images: List<ImagePart>) =
        runs.send(sessionId, text, images)

    override suspend fun steer(sessionId: String, text: String, images: List<ImagePart>) =
        runs.steer(sessionId, text, images)

    override suspend fun followUp(sessionId: String, text: String, images: List<ImagePart>) =
        runs.followUp(sessionId, text, images)

    override fun queuedInputs(sessionId: String): List<QueuedInput> = runs.queuedInputs(sessionId)

    override fun clearQueuedInputs(sessionId: String): List<String> = runs.clearQueuedInputs(sessionId)

    override fun removeQueuedInput(sessionId: String, kind: InputQueueKind, text: String): Boolean =
        runs.removeQueuedInput(sessionId, kind, text)

    override suspend fun retryLastTurn(sessionId: String) = runs.retryLastTurn(sessionId)

    override suspend fun deliverReminder(sessionId: String, text: String, reminder: String?) =
        runs.deliverReminder(sessionId, text, reminder)

    override suspend fun deliverReminderForBot(botId: String, text: String, reminder: String?) =
        runs.deliverReminderForBot(botId, text, reminder)

    override suspend fun deliverPluginTurn(sessionId: String, text: String, followUp: Boolean): PluginTurnResult =
        runs.deliverPluginTurn(sessionId, text, followUp)

    suspend fun deliverBackgroundTurn(
        sessionId: String,
        notice: TurnNotice?,
        prompt: String,
        source: TurnSource,
    ) = runs.deliverBackgroundTurn(sessionId, notice, prompt, source)

    override suspend fun activeRunId(sessionId: String): String? = runs.activeRunId(sessionId)

    fun activeTurnSource(sessionId: String): TurnSource? = runs.activeTurnSource(sessionId)

    override fun stop(sessionId: String): List<String> = runs.stop(sessionId)

    override fun stopBot(botId: String, cancelQueuedDispatches: Boolean): List<String> =
        runs.stopBot(botId, cancelQueuedDispatches)

    override suspend fun history(sessionId: String): List<AssistantMessage> = models.history(sessionId)

    override suspend fun historySnapshot(sessionId: String): List<AssistantMessage> =
        models.historySnapshot(sessionId)

    override suspend fun setSessionMemoryExcluded(id: String, excluded: Boolean) {
        sessionsAdmin.setMemoryExcluded(id, excluded)
        sessionMemoryExclusionChanged?.invoke(id, excluded)
    }

    suspend fun isSessionMemoryExcluded(id: String): Boolean = sessionsAdmin.isMemoryExcluded(id)

    suspend fun sessionCwd(sessionId: String): String? {
        val openCwd = mutex.withLock { handles[sessionId]?.cwd }
        return openCwd ?: sessionsAdmin.cwd(sessionId)
    }

    suspend fun sessionBranch(sessionId: String): Pair<String?, List<SessionEntry>>? {
        val openBranch = mutex.withLock {
            handles[sessionId]?.let { it.session.sessionFile to it.session.branchEntries() }
        }
        if (openBranch != null) return openBranch
        val filePath = sessionsAdmin.filePath(sessionId) ?: return null
        val entries = withContext(Dispatchers.IO) {
            try {
                val path = filePath.toPath()
                if (!FileSystem.SYSTEM.exists(path)) null else SessionManager.open(path, FileSystem.SYSTEM).getBranch()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } ?: return null
        return filePath to entries
    }

    override suspend fun sessionModel(sessionId: String): SessionModelSnapshot? = models.session(sessionId)

    override suspend fun setSessionModel(
        sessionId: String,
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel,
    ) = models.setSession(sessionId, providerId, modelId, thinkingLevel)

    override suspend fun setSessionThinkingLevel(sessionId: String, thinkingLevel: ThinkingLevel) =
        models.setThinking(sessionId, thinkingLevel)

    override suspend fun currentConfig(): ModelConfig = models.currentConfig()

    override suspend fun usage(sessionId: String): SessionUsage? = models.usage(sessionId)

    override suspend fun compact(sessionId: String): CompactionOutcome = models.compact(sessionId)

    suspend fun reconfigure() = pool.reconfigureAll()

    suspend fun reconfigureBot(botId: String) = pool.reconfigureBot(botId)

    suspend fun syncCustomProviders(providers: List<Provider>) = pool.syncCustomProviders(providers)

    suspend fun postPluginMessage(
        sessionId: String,
        customType: String,
        payloadJson: String,
        text: String,
        display: Boolean = true,
    ): Boolean = runs.postPluginMessage(sessionId, customType, payloadJson, text, display)

    private suspend fun handleFor(sessionId: String): RuntimeHandle = pool.handleFor(sessionId)

    private suspend fun awaitSessionReady(sessionId: String) = pool.awaitSessionReady(sessionId)

    private fun isCurrentHandle(sessionId: String, handle: RuntimeHandle): Boolean =
        pool.isCurrentHandle(sessionId, handle)

    private suspend fun sweepIdleHandles() = pool.sweepIdleHandles()

    private suspend fun reconfigureSession(sessionId: String) = pool.reconfigureSession(sessionId)

    companion object {
        const val HOME_ID = "home"
        const val HOME_NAME = "Sora"
        private const val ARMED_GOAL_RECOVERY_CONCURRENCY = 3
    }
}

internal const val TAG = "SoraRuntime"

data class SessionSdkEvent(
    val sessionId: String,
    val event: SessionEvent,
)
