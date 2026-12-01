package io.github.sadami3066.sora.runtime.superagent

import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.NewTimer
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.ProviderDirectory
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.SuperCallerContext
import io.github.sadami3066.sora.runtime.SuperHostSnapshotData
import io.github.sadami3066.sora.runtime.SuperModelCatalog
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.SuperRuntimeSettings
import io.github.sadami3066.sora.runtime.SuperSettingsPatch
import io.github.sadami3066.sora.runtime.SuperThreadState
import io.github.sadami3066.sora.runtime.SuperTimerExport
import io.github.sadami3066.sora.runtime.SuperTimerItem
import io.github.sadami3066.sora.runtime.SuperTimerSaveRequest
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerPatch
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.TimerTrigger
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.runtime.validationError
import io.github.sadami3066.sora.runtime.WorkerArtifactRef
import io.github.sadami3066.sora.runtime.WorkerCardRef
import io.github.sadami3066.sora.runtime.WorkerInspectResult
import io.github.sadami3066.sora.runtime.WorkerMilestone
import io.github.sadami3066.sora.runtime.WorkerNotFoundException
import io.github.sadami3066.sora.runtime.WorkerOutcome
import io.github.sadami3066.sora.runtime.WorkerPoolFullException
import io.github.sadami3066.sora.runtime.WorkerProgressEvent
import io.github.sadami3066.sora.runtime.WorkerRunRecord
import io.github.sadami3066.sora.runtime.WorkerSessionSnapshot
import io.github.sadami3066.sora.runtime.WorkerSlotSummary
import io.github.sadami3066.sora.runtime.WorkerTimerSummary
import io.github.sadami3066.sora.runtime.isBusyForCommands
import io.github.sadami3066.sora.runtime.logWarn
import io.github.sadami3066.sora.runtime.timerTriggerFromJsonObject
import io.github.sadami3066.sora.runtime.toJsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SuperOrchestrator(
    private val taskStore: SuperTaskStore,
    private val localWorkerPool: LocalWorkerPool,
    private val remoteWorkerGateway: RemoteWorkerGateway? = null,
    private val localBotsProvider: suspend () -> List<BotBlueprint>,
    private val remoteBotsProvider: suspend () -> List<BotBlueprint> = { emptyList() },
    private val timerService: (() -> TimerService)? = null,
    private val imageNormalizer: suspend (File) -> ImagePart? = { null },
    private val scope: CoroutineScope,
    private val coalesceWindowMs: Long = DEFAULT_COALESCE_WINDOW_MS,
    private val settingsProvider: (() -> SuperRuntimeSettings)? = null,
    private val settingsUpdater: (suspend (SuperRuntimeSettings) -> SuperRuntimeSettings)? = null,
    private val providerDirectory: ProviderDirectory? = null,
    private val configuredProviderIdsProvider: (() -> Set<String>)? = null,
    private val selfDeviceIdProvider: () -> String = { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID },
    threadEngineFactory: (
        gateway: WorkerOrchestrationGateway,
        cardExists: (String) -> Boolean,
        artifactResolver: suspend (String) -> File?,
    ) -> SuperThreadEngine,
) : SuperRuntime {

    private val workerGateway = object : WorkerOrchestrationGateway {
        override fun selfDeviceId(): String = currentSelfDeviceId()

        override fun isDeviceOnline(deviceId: String): Boolean =
            deviceId == currentSelfDeviceId() || _blueprints.value.any { it.deviceId == deviceId && it.online }

        override suspend fun listWorkers(botQuery: String?): List<WorkerRunRecord> =
            gatewayListWorkers(botQuery)

        override suspend fun startWorker(
            botQuery: String,
            task: String,
            attachmentPaths: List<String>,
        ): WorkerRunRecord = gatewayStartWorker(botQuery, task, attachmentPaths, modelOverride = null)

        override suspend fun startWorker(
            botQuery: String,
            task: String,
            attachmentPaths: List<String>,
            modelOverride: ModelConfig?,
        ): WorkerRunRecord = gatewayStartWorker(botQuery, task, attachmentPaths, modelOverride)

        override suspend fun startWorker(
            botQuery: String,
            task: String,
            attachmentPaths: List<String>,
            modelOverride: ModelConfig?,
            name: String?,
        ): WorkerRunRecord = gatewayStartWorker(botQuery, task, attachmentPaths, modelOverride, name)

        override suspend fun continueWorker(
            workerId: String,
            message: String,
            attachmentPaths: List<String>,
        ): WorkerRunRecord = gatewayContinueWorker(workerId, message, attachmentPaths)

        override suspend fun steerWorker(workerId: String, message: String): WorkerRunRecord =
            gatewaySteerWorker(workerId, message)

        override suspend fun inspectWorker(workerId: String, tail: Int): WorkerInspectResult =
            gatewayInspectWorker(workerId, tail)

        override suspend fun stopWorker(workerId: String): WorkerRunRecord =
            gatewayStopWorker(workerId)

        override suspend fun deleteWorker(workerId: String) {
            this@SuperOrchestrator.deleteWorker(workerId)
        }

        override suspend fun compactWorker(workerId: String): WorkerRunRecord =
            gatewayCompactWorker(workerId)

        override suspend fun setWorkerModel(
            workerId: String,
            providerId: String,
            modelId: String,
            thinkingLevel: ThinkingLevel,
        ): WorkerRunRecord = gatewaySetWorkerModel(workerId, providerId, modelId, thinkingLevel)

        override suspend fun answerWorkerQuestion(
            workerId: String,
            requestId: String,
            answers: List<QuestionAnswer>,
        ): WorkerRunRecord = gatewayAnswerWorkerQuestionBySuper(workerId, requestId, answers)

        override suspend fun dismissWorkerQuestion(
            workerId: String,
            requestId: String,
        ): WorkerRunRecord = gatewayDismissWorkerQuestionBySuper(workerId, requestId)
    }

    private val threadEngine: SuperThreadEngine = threadEngineFactory(
        workerGateway,
        { cardId -> cardById(cardId) != null },
        ::resolveArtifactFile,
    )

    override val threadState: StateFlow<SuperThreadState> = threadEngine.state
    override val workers: StateFlow<List<WorkerRunRecord>> = taskStore.workers

    private val _blueprints = MutableStateFlow<List<BotBlueprint>>(emptyList())
    override val blueprints: StateFlow<List<BotBlueprint>> = _blueprints.asStateFlow()

    override val pendingWorkerQuestions: StateFlow<List<PendingQuestion>> = taskStore.workers
        .map { list -> list.mapNotNull { it.pendingQuestion } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _workerProgress = MutableSharedFlow<WorkerProgressEvent>(extraBufferCapacity = PROGRESS_BUFFER)
    override val workerProgress: SharedFlow<WorkerProgressEvent> = _workerProgress.asSharedFlow()

    override val superThreadEvents: SharedFlow<RuntimeEvent> = threadEngine.events

    private val _stateDirty = MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val stateDirty: SharedFlow<Unit> = _stateDirty.asSharedFlow()

    private val hostActive = AtomicBoolean(true)
    @Volatile
    private var pausedTimerIdsForHandover: List<String> = emptyList()
    private val started = AtomicBoolean(false)
    private val initMutex = Mutex()
    private val milestoneMutex = Mutex()
    private val settingsMutex = Mutex()
    private val pendingMilestones = mutableListOf<WorkerMilestone>()
    private var coalesceJob: Job? = null
    private val remoteSlotCounts = ConcurrentHashMap<String, Int>()
    private val queriedRemoteDevices = ConcurrentHashMap.newKeySet<String>()
    private val observedWorkerSessions = ConcurrentHashMap<String, StateFlow<WorkerSessionSnapshot>>()

    override fun bindTimerHandler() {
        registerTimerHandler()
    }

    override suspend fun ensureStarted() = withContext(Dispatchers.IO) {
        if (!started.get()) {
            initMutex.withLock {
                if (!started.get()) {
                    taskStore.ensure()
                    taskStore.migrateCanonicalIdentity(currentSelfDeviceId())
                    localWorkerPool.initialize()
                    registerTimerHandler()
                    startCollectors()
                    rebuildBlueprints()
                    reconcileUndeliveredMilestonesNow()
                    try {
                        remoteWorkerGateway?.reattachOnlineWorkers()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        logWarn("SuperOrchestrator", "Failed to reattach remote workers on start", error)
                    }
                    started.set(true)
                }
            }
        }
        threadEngine.ensureLoaded()
    }

    private fun currentSelfDeviceId(): String =
        selfDeviceIdProvider().trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }

    private fun WorkerRunRecord.isRemoteToHost(): Boolean = !isOnDevice(currentSelfDeviceId())

    private fun BotBlueprint.isRemoteToHost(): Boolean = !isOnDevice(currentSelfDeviceId())

    suspend fun migrateIdentity(newDeviceId: String) {
        taskStore.migrateCanonicalIdentity(newDeviceId)
        rebuildBlueprints()
    }

    fun isHostActive(): Boolean = hostActive.get()

    fun setHostActive(active: Boolean) {
        val prev = hostActive.getAndSet(active)
        if (active && !prev && started.get()) {
            registerTimerHandler()
            scope.launch { runCatching { rebuildBlueprints() } }
        }
    }

    fun routerWorkspaceDir(): File = threadEngine.workspaceDir

    override suspend fun send(text: String, images: List<ImagePart>) {
        send(text, images, caller = null)
    }

    override suspend fun send(
        text: String,
        images: List<ImagePart>,
        caller: SuperCallerContext?,
    ) {
        ensureStarted()
        threadEngine.send(text, images, caller)
    }

    override suspend fun steer(text: String, images: List<ImagePart>) {
        steer(text, images, caller = null)
    }

    override suspend fun steer(
        text: String,
        images: List<ImagePart>,
        caller: SuperCallerContext?,
    ) {
        ensureStarted()
        threadEngine.steer(text, images, caller)
    }

    override fun abortSuper() {
        threadEngine.abort()
    }

    override suspend fun compactSuper() {
        ensureStarted()
        threadEngine.compact()
    }

    override suspend fun archiveAndResetSuper() {
        ensureStarted()
        threadEngine.archiveAndReset()
    }

    override suspend fun answerSuperQuestion(requestId: String, answers: List<QuestionAnswer>) {
        ensureStarted()
        threadEngine.answerQuestion(requestId, answers)
    }

    override suspend fun cancelSuperQuestion(requestId: String) {
        ensureStarted()
        threadEngine.cancelQuestion(requestId)
    }

    override suspend fun answerWorkerQuestion(
        workerId: String,
        requestId: String,
        answers: List<QuestionAnswer>,
    ) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            val remote = requireRemoteGateway()
            remote.answerApproval(record, requestId, answers)
        } else {
            localWorkerPool.answerQuestion(workerId, requestId, answers)
        }
        val summary = formatAnswerSummary(answers)
        threadEngine.appendContextNote(
            "User directly answered approval request for worker $workerId (${record.botName}): $summary",
        )
    }

    override suspend fun dismissWorkerQuestion(workerId: String, requestId: String) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            val remote = requireRemoteGateway()
            remote.dismissApproval(record, requestId)
        } else {
            localWorkerPool.dismissQuestion(workerId, requestId)
        }
        threadEngine.appendContextNote(
            "User dismissed approval request for worker $workerId (${record.botName}).",
        )
    }

    override suspend fun stopWorker(workerId: String) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().stopWorker(record)
        } else {
            localWorkerPool.stop(record.botId, workerId)
        }
    }

    override suspend fun deleteWorker(workerId: String) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().deleteWorker(record)
            updateRemoteSlotCountDelta(record.botRef, delta = -1)
        } else {
            localWorkerPool.delete(record.botId, workerId)
        }
        deleteLocalWorkerTimers(workerId)
        observedWorkerSessions.remove(workerId)
        rebuildBlueprints()
    }

    override suspend fun compactWorker(workerId: String) {
        ensureStarted()
        gatewayCompactWorker(workerId)
    }

    override suspend fun inspectWorker(workerId: String, tail: Int): WorkerInspectResult? {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: return null
        return if (record.isRemoteToHost()) {
            enrichRemoteInspect(workerId, requireRemoteGateway().inspectWorker(record, tail))
        } else {
            localWorkerPool.inspect(workerId, tail)
        }
    }

    private suspend fun deleteLocalWorkerTimers(workerId: String) {
        val service = timerService?.invoke() ?: return
        service.deleteBySession(SuperRuntime.workerSessionId(workerId))
    }

    private suspend fun enrichRemoteInspect(workerId: String, result: WorkerInspectResult): WorkerInspectResult {
        if (result.activeTimers.isNotEmpty()) return result
        val service = timerService?.invoke() ?: return result
        val targetSessionId = SuperRuntime.workerSessionId(workerId)
        val timers = try {
            service.list()
                .filter { it.sessionId == targetSessionId }
                .map { t ->
                    WorkerTimerSummary(
                        id = t.id,
                        name = t.name,
                        enabled = t.enabled,
                        nextRunAt = t.nextRunAt,
                    )
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn("SuperOrchestrator", "Failed to read timers during remote inspect for $workerId", error)
            emptyList()
        }
        return if (timers.isEmpty()) result else result.copy(activeTimers = timers)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeWorkerSession(workerId: String): StateFlow<WorkerSessionSnapshot> {
        val remote = remoteWorkerGateway ?: return localWorkerPool.observeSession(workerId)
        val record = taskStore.currentWorker(workerId)
        if (record != null) {
            return if (record.isRemoteToHost()) {
                remote.observeWorkerSession(workerId)
            } else {
                localWorkerPool.observeSession(workerId)
            }
        }
        return observedWorkerSessions.computeIfAbsent(workerId) {
            taskStore.workers
                .map { list -> list.firstOrNull { it.workerId == workerId }?.isRemoteToHost() }
                .distinctUntilChanged()
                .flatMapLatest { isRemote ->
                    if (isRemote == true) {
                        remote.observeWorkerSession(workerId)
                    } else {
                        localWorkerPool.observeSession(workerId)
                    }
                }
                .stateIn(scope, SharingStarted.WhileSubscribed(5_000L), WorkerSessionSnapshot(workerId = workerId))
        }
    }

    override suspend fun loadWorkerSession(workerId: String) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: return
        if (record.isRemoteToHost()) {
            remoteWorkerGateway?.loadWorkerSession(record)
        } else {
            localWorkerPool.loadSession(workerId)
        }
    }

    override suspend fun sendToWorker(
        workerId: String,
        text: String,
        images: List<ImagePart>,
    ) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        val cleanText = text.trim()
        require(cleanText.isNotEmpty() || images.isNotEmpty()) { "message must not be empty" }
        if (record.isRemoteToHost()) {
            val blueprint = blueprintForRecord(record)
            if (!blueprint.online) {
                throw IllegalStateException("Remote device '${blueprint.deviceName}' is currently offline.")
            }
            val remote = requireRemoteGateway()
            if (record.status.isBusyForCommands) {
                remote.steerWorker(record, cleanText, images)
            } else {
                remote.continueWorker(
                    blueprint = blueprint,
                    worker = record,
                    message = cleanText,
                    images = images,
                    notifySuper = false,
                )
            }
        } else {
            if (record.status.isBusyForCommands) {
                localWorkerPool.steer(record.botId, workerId, cleanText, images)
            } else {
                localWorkerPool.continueWorker(
                    botId = record.botId,
                    workerId = workerId,
                    message = cleanText,
                    images = images,
                    originCaller = LocalWorkerPool.USER_DIRECT_CALLER,
                )
            }
        }
    }

    override suspend fun changeWorkerModel(
        workerId: String,
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel,
    ) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().setWorkerModel(record, providerId, modelId, thinkingLevel)
        } else {
            localWorkerPool.changeModel(workerId, providerId, modelId, thinkingLevel)
        }
    }

    override suspend fun changeWorkerThinking(
        workerId: String,
        thinkingLevel: ThinkingLevel,
    ) {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().setWorkerThinking(record, thinkingLevel)
        } else {
            localWorkerPool.changeThinking(workerId, thinkingLevel)
        }
    }

    override fun workerWorkspaceDir(workerId: String): File? {
        val record = taskStore.currentWorker(workerId) ?: return null
        if (record.isRemoteToHost()) return null
        return localWorkerPool.workerWorkspaceDirFor(workerId)
    }

    override suspend fun setBotEnabledInSuper(botRef: String, enabled: Boolean) {
        ensureStarted()
        val canonical = SuperRuntime.toCanonicalBotRef(botRef, currentSelfDeviceId())
        taskStore.setBotEnabled(canonical, enabled)
        rebuildBlueprints()
        emitDirtyIfActive()
    }

    override suspend fun listSuperModels(): SuperModelCatalog? {
        val dir = providerDirectory ?: return null
        val configured = configuredProviderIdsProvider?.invoke()
        val summaries = if (configured != null) {
            dir.summaries.filter { it.id in configured }
        } else {
            dir.summaries
        }
        val models = summaries.associate { summary ->
            summary.id to dir.models(summary.id)
        }
        return SuperModelCatalog(providers = summaries, modelsByProvider = models)
    }

    override suspend fun readSuperSettings(): SuperRuntimeSettings? =
        settingsProvider?.invoke()

    override suspend fun updateSuperSettings(settings: SuperRuntimeSettings): SuperRuntimeSettings? =
        settingsMutex.withLock {
            val normalized = settings.normalized()
            val updated = settingsUpdater?.invoke(normalized) ?: normalized
            rebuildBlueprints()
            emitDirtyIfActive()
            updated
        }

    override suspend fun patchSuperSettings(patch: SuperSettingsPatch): SuperRuntimeSettings? =
        settingsMutex.withLock {
            val base = settingsProvider?.invoke() ?: SuperRuntimeSettings()
            val next = patch.applyTo(base)
            val updated = settingsUpdater?.invoke(next) ?: next
            rebuildBlueprints()
            emitDirtyIfActive()
            updated
        }

    override suspend fun listSuperTimers(): List<SuperTimerItem> {
        val service = timerService?.invoke() ?: return emptyList()
        return service.list()
            .filter { SuperRuntime.isSuperManagedSessionId(it.sessionId) }
            .map { it.toSuperTimerItem() }
    }

    override suspend fun saveSuperTimer(id: String?, request: SuperTimerSaveRequest): SuperTimerItem? {
        val service = timerService?.invoke()
            ?: throw IllegalStateException("Timers are unavailable on the Super host")
        val targetSessionId = request.sessionId.trim().ifEmpty { SuperRuntime.SUPER_THREAD_SESSION_ID }
        require(SuperRuntime.isSuperManagedSessionId(targetSessionId)) {
            "Timer session must belong to Sora"
        }
        val (sessionFile, cwd) = resolveSuperManagedTimerTarget(targetSessionId)
            ?: throw IllegalArgumentException("Target Super session not found: $targetSessionId")
        val trigger = parseSuperTimerTrigger(request)
        if (request.enabled) {
            trigger.validationError(ZonedDateTime.now())?.let { err ->
                throw IllegalArgumentException(err)
            }
        }
        val cleanName = request.name.trim().also { require(it.isNotEmpty()) { "Timer name is required" } }
        val cleanPrompt = request.prompt.trim().also { require(it.isNotEmpty()) { "Timer prompt is required" } }
        val cleanId = id?.trim()?.takeIf { it.isNotEmpty() }
        val saved = if (cleanId == null) {
            service.create(
                NewTimer(
                    name = cleanName,
                    prompt = cleanPrompt,
                    trigger = trigger,
                    enabled = request.enabled,
                    sessionId = targetSessionId,
                    sessionFile = sessionFile,
                    cwd = cwd,
                ),
            )
        } else {
            val existing = service.list().firstOrNull {
                it.id == cleanId && SuperRuntime.isSuperManagedSessionId(it.sessionId)
            } ?: return null
            service.update(
                existing.id,
                TimerPatch(
                    name = cleanName,
                    prompt = cleanPrompt,
                    trigger = trigger,
                    enabled = request.enabled,
                    sessionId = targetSessionId,
                    sessionFile = sessionFile,
                    cwd = cwd,
                ),
            ) ?: return null
        }
        emitDirtyIfActive()
        return saved.toSuperTimerItem()
    }

    override suspend fun toggleSuperTimer(id: String, enabled: Boolean): SuperTimerItem? {
        val service = timerService?.invoke()
            ?: throw IllegalStateException("Timers are unavailable on the Super host")
        val existing = service.list().firstOrNull {
            it.id == id && SuperRuntime.isSuperManagedSessionId(it.sessionId)
        } ?: return null
        val updated = service.update(existing.id, TimerPatch(enabled = enabled)) ?: return null
        emitDirtyIfActive()
        return updated.toSuperTimerItem()
    }

    override suspend fun deleteSuperTimer(id: String): Boolean {
        val service = timerService?.invoke() ?: return false
        val existing = service.list().firstOrNull {
            it.id == id && SuperRuntime.isSuperManagedSessionId(it.sessionId)
        } ?: return false
        val deleted = service.delete(existing.id)
        if (deleted) emitDirtyIfActive()
        return deleted
    }

    override suspend fun runSuperTimerNow(id: String): Boolean {
        val service = timerService?.invoke()
            ?: throw IllegalStateException("Timers are unavailable on the Super host")
        val existing = service.list().firstOrNull {
            it.id == id && SuperRuntime.isSuperManagedSessionId(it.sessionId)
        } ?: return false
        return service.runNow(existing.id).isSuccess
    }

    private suspend fun resolveSuperManagedTimerTarget(sessionId: String): Pair<String, String>? {
        val workerId = SuperRuntime.parseWorkerSessionId(sessionId)
        if (workerId == null) {
            return threadEngine.sessionFile.absolutePath to threadEngine.workspaceDir.absolutePath
        }
        val record = taskStore.currentWorker(workerId) ?: return null
        val filePath = if (!record.isRemoteToHost()) {
            localWorkerPool.workerSessionFile(record.botId, record.workerId).absolutePath
        } else {
            threadEngine.sessionFile.absolutePath
        }
        val cwd = localWorkerPool.workerWorkspaceDirFor(record.workerId)?.absolutePath
            ?: threadEngine.workspaceDir.absolutePath
        return filePath to cwd
    }

    private fun parseSuperTimerTrigger(req: SuperTimerSaveRequest): TimerTrigger = when (req.triggerType.trim().lowercase()) {
        "once" -> TimerTrigger.Once(
            date = LocalDate.parse(req.date?.trim().orEmpty()),
            time = LocalTime.parse(req.time?.trim().orEmpty()),
        )
        "daily" -> TimerTrigger.Daily(LocalTime.parse(req.time?.trim().orEmpty()))
        "weekly" -> TimerTrigger.Weekly(
            days = req.days.map { DayOfWeek.of(it) }.toSet(),
            time = LocalTime.parse(req.time?.trim().orEmpty()),
        )
        "cron" -> TimerTrigger.Cron(req.cronExpression?.trim().orEmpty())
        else -> throw IllegalArgumentException("Invalid triggerType: ${req.triggerType}")
    }

    private fun Timer.toSuperTimerItem(): SuperTimerItem = when (val tr = trigger) {
        is TimerTrigger.Once -> SuperTimerItem(
            id = id,
            name = name,
            prompt = prompt,
            triggerType = "once",
            date = tr.date.toString(),
            time = tr.time.toString(),
            enabled = enabled,
            sessionId = sessionId,
            sessionFile = sessionFile,
            cwd = cwd,
            nextRunAt = nextRunAt,
            lastDeliveredAt = lastDeliveredAt,
            lastError = lastError?.name,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
        is TimerTrigger.Daily -> SuperTimerItem(
            id = id,
            name = name,
            prompt = prompt,
            triggerType = "daily",
            time = tr.time.toString(),
            enabled = enabled,
            sessionId = sessionId,
            sessionFile = sessionFile,
            cwd = cwd,
            nextRunAt = nextRunAt,
            lastDeliveredAt = lastDeliveredAt,
            lastError = lastError?.name,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
        is TimerTrigger.Weekly -> SuperTimerItem(
            id = id,
            name = name,
            prompt = prompt,
            triggerType = "weekly",
            days = tr.days.map { it.value }.sorted(),
            time = tr.time.toString(),
            enabled = enabled,
            sessionId = sessionId,
            sessionFile = sessionFile,
            cwd = cwd,
            nextRunAt = nextRunAt,
            lastDeliveredAt = lastDeliveredAt,
            lastError = lastError?.name,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
        is TimerTrigger.Cron -> SuperTimerItem(
            id = id,
            name = name,
            prompt = prompt,
            triggerType = "cron",
            cronExpression = tr.expression,
            enabled = enabled,
            sessionId = sessionId,
            sessionFile = sessionFile,
            cwd = cwd,
            nextRunAt = nextRunAt,
            lastDeliveredAt = lastDeliveredAt,
            lastError = lastError?.name,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    override suspend fun readSuperInstructions(): String =
        threadEngine.readInstructions()

    override suspend fun writeSuperInstructions(content: String) {
        threadEngine.writeInstructions(content)
        emitDirtyIfActive()
    }

    suspend fun disableSuperTimers() {
        val service = timerService?.invoke() ?: return
        runCatching { service.disableBySession(SuperRuntime.SUPER_THREAD_SESSION_ID) }
    }

    suspend fun exportHostSnapshot(
        selfDeviceId: String,
        selfDeviceName: String,
        epoch: Long,
    ): SuperHostSnapshotData {
        taskStore.ensure()
        val routerExport = threadEngine.exportSnapshot()
        return buildHostSnapshot(routerExport, selfDeviceId, selfDeviceName, epoch)
    }

    suspend fun pauseAndExportForHandover(
        selfDeviceId: String,
        selfDeviceName: String,
        epoch: Long,
        abortIfBusy: Boolean,
    ): SuperHostSnapshotData {
        taskStore.ensure()
        val routerExport = threadEngine.pauseAndExport(abortIfBusy)
        val service = timerService?.invoke()
        pausedTimerIdsForHandover = if (service != null) {
            runCatching {
                service.list()
                    .filter { it.sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID && it.enabled }
                    .map { it.id }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val snapshot = buildHostSnapshot(routerExport, selfDeviceId, selfDeviceName, epoch)
        setHostActive(false)
        disableSuperTimers()
        return snapshot
    }

    suspend fun resumeAfterFailedHandover() {
        val toRestore = pausedTimerIdsForHandover
        pausedTimerIdsForHandover = emptyList()
        setHostActive(true)
        val service = timerService?.invoke() ?: return
        for (timerId in toRestore) {
            runCatching { service.update(timerId, TimerPatch(enabled = true)) }
        }
    }

    suspend fun importHostSnapshot(
        snapshot: SuperHostSnapshotData,
        selfDeviceId: String,
        archiveExistingLocal: Boolean,
    ): String? {
        ensureStarted()
        val cleanSelfId = selfDeviceId.trim().ifEmpty { currentSelfDeviceId() }
        val mappedWhitelist = LinkedHashMap<String, Boolean>()
        snapshot.canonicalWhitelist.forEach { (rawRef, enabled) ->
            mappedWhitelist[SuperRuntime.toCanonicalBotRef(rawRef, snapshot.sourceDeviceId)] = enabled
        }
        val mappedWorkers = snapshot.canonicalWorkers.map { worker ->
            val ownerDevice = worker.deviceId
                .trim()
                .takeIf { it.isNotEmpty() && it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
                ?: SuperRuntime.parseAnyBotRef(worker.botRef, snapshot.sourceDeviceId)?.first
                ?: snapshot.sourceDeviceId
            val isLocalOnNewHost = ownerDevice == cleanSelfId
            val canonicalRef = SuperRuntime.canonicalBotRef(ownerDevice, worker.botId)
            val mappedArtifacts = worker.artifacts.map { art ->
                if (isLocalOnNewHost) {
                    art.copy(botRef = canonicalRef, remoteDeviceId = null, remoteBotId = null)
                } else {
                    art.copy(
                        botRef = canonicalRef,
                        remoteDeviceId = art.remoteDeviceId ?: ownerDevice,
                        remoteBotId = art.remoteBotId ?: worker.botId,
                        remoteArtifactId = art.remoteArtifactId ?: art.artifactId,
                    )
                }
            }
            val mappedCards = worker.cards.map { card -> card.copy(botRef = canonicalRef) }
            worker.copy(
                botRef = canonicalRef,
                deviceId = ownerDevice,
                artifacts = mappedArtifacts,
                cards = mappedCards,
            )
        }
        taskStore.replaceAllState(mappedWhitelist, mappedWorkers)
        // Reassign active local workers that were previously started remotely by the old host.
        mappedWorkers.filter { it.isOnDevice(cleanSelfId) }.forEach { localRec ->
            runCatching { localWorkerPool.reassignCaller(localRec.workerId, LocalWorkerPool.LOCAL_CALLER) }
        }
        runCatching { settingsUpdater?.invoke(snapshot.settings) }
        val configured = configuredProviderIdsProvider?.invoke().orEmpty()
        val modelFallback = threadEngine.importSnapshot(
            export = snapshot.router,
            archiveExistingLocal = archiveExistingLocal,
            configuredProviderIds = configured,
        )
        // Replace Super-level timers on this device with migrated timers.
        timerService?.invoke()?.let { service ->
            val migratedTimers = snapshot.timers.mapNotNull { t ->
                val trigger = runCatching {
                    timerTriggerFromJsonObject(SNAPSHOT_JSON.parseToJsonElement(t.triggerJson).jsonObject)
                }.getOrNull() ?: return@mapNotNull null
                NewTimer(
                    name = t.name,
                    prompt = t.prompt,
                    trigger = trigger,
                    enabled = t.enabled,
                    sessionId = SuperRuntime.SUPER_THREAD_SESSION_ID,
                    sessionFile = threadEngine.sessionFile.absolutePath,
                    cwd = threadEngine.workspaceDir.absolutePath,
                )
            }
            runCatching { service.replaceBySession(SuperRuntime.SUPER_THREAD_SESSION_ID, migratedTimers) }
        }
        setHostActive(true)
        rebuildBlueprints()
        runCatching { remoteWorkerGateway?.reattachOnlineWorkers() }
        return modelFallback
    }

    private suspend fun buildHostSnapshot(
        routerExport: io.github.sadami3066.sora.runtime.SuperRouterExport,
        selfDeviceId: String,
        selfDeviceName: String,
        epoch: Long,
    ): SuperHostSnapshotData {
        val canonicalWhitelist = LinkedHashMap<String, Boolean>()
        taskStore.currentWhitelist().forEach { (ref, enabled) ->
            canonicalWhitelist[SuperRuntime.toCanonicalBotRef(ref, selfDeviceId)] = enabled
        }
        val canonicalWorkers = taskStore.workers.value.map { worker ->
            val ownerDeviceId = worker.deviceId
                .trim()
                .takeIf { it.isNotEmpty() && it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
                ?: SuperRuntime.parseAnyBotRef(worker.botRef, selfDeviceId)?.first
                ?: selfDeviceId
            val canonicalRef = SuperRuntime.canonicalBotRef(ownerDeviceId, worker.botId)
            worker.copy(
                botRef = canonicalRef,
                deviceId = ownerDeviceId,
                deviceName = worker.deviceName.ifBlank { selfDeviceName },
                cards = worker.cards.map { it.copy(botRef = canonicalRef) },
                artifacts = worker.artifacts.map { art ->
                    art.copy(
                        botRef = canonicalRef,
                        remoteDeviceId = art.remoteDeviceId ?: ownerDeviceId,
                        remoteBotId = art.remoteBotId ?: worker.botId,
                        remoteArtifactId = art.remoteArtifactId ?: art.artifactId,
                    )
                },
            )
        }
        val canonicalBlueprints = _blueprints.value.map { bp ->
            val bpDeviceId = bp.deviceId
                .trim()
                .takeIf { it.isNotEmpty() && it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
                ?: SuperRuntime.parseAnyBotRef(bp.ref, selfDeviceId)?.first
                ?: selfDeviceId
            val bpRef = SuperRuntime.canonicalBotRef(bpDeviceId, bp.botId)
            bp.copy(
                ref = bpRef,
                deviceId = bpDeviceId,
                deviceName = bp.deviceName.ifBlank { if (bpDeviceId == selfDeviceId) selfDeviceName else bpDeviceId },
            )
        }
        val timers = timerService?.invoke()?.let { service ->
            runCatching {
                service.list()
                    .filter { it.sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID }
                    .map { timer ->
                        SuperTimerExport(
                            name = timer.name,
                            prompt = timer.prompt,
                            triggerJson = timer.trigger.toJsonObject().toString(),
                            enabled = timer.enabled,
                        )
                    }
            }.getOrDefault(emptyList())
        }.orEmpty()
        return SuperHostSnapshotData(
            schemaVersion = 1,
            exportedAt = System.currentTimeMillis(),
            sourceDeviceId = selfDeviceId,
            sourceDeviceName = selfDeviceName,
            epoch = epoch,
            router = routerExport,
            settings = settingsProvider?.invoke() ?: SuperRuntimeSettings(),
            canonicalWhitelist = canonicalWhitelist,
            canonicalWorkers = canonicalWorkers,
            timers = timers,
            blueprints = canonicalBlueprints,
        )
    }

    private fun emitDirtyIfActive() {
        if (hostActive.get()) {
            _stateDirty.tryEmit(Unit)
        }
    }

    override suspend fun refreshBlueprints() {
        taskStore.ensure()
        rebuildBlueprints()
        refreshRemoteSlotCountsAsync()
    }

    override suspend fun changeSuperModel(
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel,
    ) {
        ensureStarted()
        threadEngine.changeModel(providerId, modelId, thinkingLevel)
    }

    override suspend fun changeSuperThinking(thinkingLevel: ThinkingLevel) {
        ensureStarted()
        threadEngine.changeThinking(thinkingLevel)
    }

    suspend fun syncDefaultModel(config: ModelConfig) {
        threadEngine.syncDefaultModel(config)
    }

    override suspend fun resolveArtifactFile(refOrPath: String): File? {
        val cleaned = refOrPath.trim().trim('<', '>', '"', '\'')
        if (cleaned.isEmpty()) return null
        if (cleaned.startsWith(SuperRuntime.WORKER_ARTIFACT_SCHEME)) {
            val rest = cleaned.removePrefix(SuperRuntime.WORKER_ARTIFACT_SCHEME)
            val slash = rest.indexOf('/')
            val artifact = if (slash > 0 && slash < rest.lastIndex) {
                val workerId = rest.substring(0, slash)
                val artifactId = rest.substring(slash + 1)
                taskStore.findArtifact(workerId, artifactId) ?: taskStore.findArtifactById(artifactId)
            } else {
                taskStore.findArtifactById(rest)
            } ?: return null
            if (artifact.path.isNotBlank()) {
                val local = File(artifact.path)
                if (local.isFile) return local
            }
            if (artifact.remoteDeviceId != null) {
                return remoteWorkerGateway?.resolveArtifactFile(artifact)
            }
            return null
        }
        return File(cleaned).takeIf { it.isFile }
    }

    override fun cardById(cardId: String): WorkerCardRef? = taskStore.cardById(cardId)

    override fun dismissError() {
        threadEngine.dismissError()
    }

    override fun dismissWorkerError(workerId: String) {
        val record = taskStore.currentWorker(workerId) ?: return
        if (record.isRemoteToHost()) {
            remoteWorkerGateway?.dismissWorkerError(workerId)
        } else {
            scope.launch { localWorkerPool.dismissError(workerId) }
        }
    }

    private suspend fun gatewayListWorkers(botQuery: String?): List<WorkerRunRecord> {
        ensureStarted()
        val query = botQuery?.trim()?.takeIf { it.isNotEmpty() }
        val all = taskStore.workers.value
        val filtered = if (query == null) {
            all
        } else {
            all.filter { worker ->
                worker.botRef.equals(query, ignoreCase = true) ||
                    worker.botId.equals(query, ignoreCase = true) ||
                    worker.botName.equals(query, ignoreCase = true)
            }
        }
        return filtered.sortedByDescending { it.updatedAt }
    }

    private suspend fun gatewayStartWorker(
        botQuery: String,
        task: String,
        attachmentPaths: List<String> = emptyList(),
        modelOverride: ModelConfig? = null,
        name: String? = null,
    ): WorkerRunRecord {
        ensureStarted()
        if (_blueprints.value.isEmpty()) {
            rebuildBlueprints()
        }
        val blueprint = resolveEnabledBlueprint(botQuery)
        if (blueprint.isRemoteToHost()) {
            if (!blueprint.supportsSuperWorker) {
                throw IllegalArgumentException(
                    "Remote device '${blueprint.deviceName}' does not support Super workers yet.",
                )
            }
            if (!blueprint.online) {
                throw IllegalStateException(
                    "Remote device '${blueprint.deviceName}' is currently offline.",
                )
            }
            val prepared = prepareWorkerAttachments(
                basePrompt = task,
                attachmentPaths = attachmentPaths,
                localBotId = null,
                localWorkerId = null,
                remoteBlueprint = blueprint,
            )
            val startedRemote = requireRemoteGateway().startWorker(
                blueprint = blueprint,
                task = prepared.prompt,
                images = prepared.images,
                modelOverride = modelOverride,
                title = name,
            )
            updateRemoteSlotCountDelta(blueprint.ref, delta = 1)
            rebuildBlueprints()
            return startedRemote
        }
        val preallocatedId = if (attachmentPaths.isNotEmpty()) {
            val existing = localWorkerPool.list(blueprint.botId)
            val maxSlots = localWorkerPool.maxSlotsPerBot()
            if (existing.size >= maxSlots) {
                throw WorkerPoolFullException(
                    botId = blueprint.botId,
                    existing = existing.map {
                        WorkerSlotSummary(
                            workerId = it.workerId,
                            title = it.title,
                            status = it.status,
                            updatedAt = it.updatedAt,
                        )
                    },
                    maxSlots = maxSlots,
                )
            }
            "wrk-" + UUID.randomUUID().toString().replace("-", "").take(12)
        } else {
            null
        }
        val prepared = try {
            prepareWorkerAttachments(
                basePrompt = task,
                attachmentPaths = attachmentPaths,
                localBotId = blueprint.botId.takeIf { preallocatedId != null },
                localWorkerId = preallocatedId,
            )
        } catch (error: Throwable) {
            if (preallocatedId != null) {
                localWorkerPool.cleanupStagedWorkerDir(blueprint.botId, preallocatedId)
            }
            throw error
        }
        val startedLocal = try {
            localWorkerPool.start(
                botId = blueprint.botId,
                task = prepared.prompt,
                requestedWorkerId = preallocatedId,
                images = prepared.images,
                originCaller = LocalWorkerPool.LOCAL_CALLER,
                modelOverride = modelOverride,
                title = name,
            )
        } catch (error: Throwable) {
            if (preallocatedId != null) {
                localWorkerPool.cleanupStagedWorkerDir(blueprint.botId, preallocatedId)
            }
            throw error
        }
        rebuildBlueprints()
        return startedLocal
    }

    private suspend fun gatewayContinueWorker(
        workerId: String,
        message: String,
        attachmentPaths: List<String> = emptyList(),
    ): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            val blueprint = blueprintForRecord(record)
            if (!blueprint.online) {
                throw IllegalStateException("Remote device '${blueprint.deviceName}' is currently offline.")
            }
            val prepared = prepareWorkerAttachments(
                basePrompt = message,
                attachmentPaths = attachmentPaths,
                localBotId = null,
                localWorkerId = null,
                remoteBlueprint = blueprint,
            )
            return requireRemoteGateway().continueWorker(blueprint, record, prepared.prompt, prepared.images)
        }
        val prepared = prepareWorkerAttachments(
            basePrompt = message,
            attachmentPaths = attachmentPaths,
            localBotId = record.botId,
            localWorkerId = workerId,
        )
        return localWorkerPool.continueWorker(
            botId = record.botId,
            workerId = workerId,
            message = prepared.prompt,
            images = prepared.images,
            originCaller = LocalWorkerPool.LOCAL_CALLER,
        )
    }

    private data class PreparedWorkerInput(
        val prompt: String,
        val images: List<ImagePart>,
    )

    private suspend fun prepareWorkerAttachments(
        basePrompt: String,
        attachmentPaths: List<String>,
        localBotId: String?,
        localWorkerId: String?,
        remoteBlueprint: BotBlueprint? = null,
    ): PreparedWorkerInput {
        val cleanBase = basePrompt.trim()
        if (attachmentPaths.isEmpty()) {
            return PreparedWorkerInput(prompt = cleanBase, images = emptyList())
        }
        val images = mutableListOf<ImagePart>()
        val extraBlocks = mutableListOf<String>()
        for (rawPath in attachmentPaths) {
            val resolved = resolveArtifactFile(rawPath)
            if (resolved == null) {
                extraBlocks += """<attached_file path="$rawPath" note="File could not be resolved" />"""
                continue
            }
            val ext = resolved.extension.lowercase(Locale.ROOT)
            if (ext in IMAGE_EXTENSIONS) {
                val normalized = runCatching { imageNormalizer(resolved) }.getOrNull()
                if (normalized != null) {
                    images += normalized
                    continue
                }
            }
            if (localBotId != null && localWorkerId != null) {
                val staged = localWorkerPool.stageInputFile(localBotId, localWorkerId, resolved) ?: resolved
                extraBlocks += """<file path="${staged.absolutePath}" name="${staged.name}" />"""
            } else {
                val gateway = remoteWorkerGateway
                val stagedRemote = if (remoteBlueprint != null && gateway != null) {
                    val safeName = resolved.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "attachment" }
                    val relPath = "attachments/super_${UUID.randomUUID().toString().replace("-", "").take(8)}_$safeName"
                    runCatching {
                        gateway.stageWorkerInputFile(
                            deviceId = remoteBlueprint.deviceId,
                            botId = remoteBlueprint.botId,
                            relativePath = relPath,
                            file = resolved,
                        )
                    }.getOrNull()
                } else {
                    null
                }
                if (!stagedRemote.isNullOrBlank()) {
                    extraBlocks += """<file path="$stagedRemote" name="${resolved.name}" />"""
                } else {
                    val inlineContent = readSmallTextAttachment(resolved)
                    if (inlineContent != null) {
                        extraBlocks += "<attached_file name=\"${resolved.name}\">\n$inlineContent\n</attached_file>"
                    } else {
                        extraBlocks += """<attached_file name="${resolved.name}" note="File on controller device (${resolved.length()} bytes) was not transferred" />"""
                    }
                }
            }
        }
        val prompt = buildString {
            append(cleanBase)
            if (extraBlocks.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("<attachments>\n")
                extraBlocks.forEach { block ->
                    append(block)
                    append('\n')
                }
                append("</attachments>")
            }
        }
        return PreparedWorkerInput(prompt = prompt, images = images)
    }

    private fun readSmallTextAttachment(file: File): String? {
        if (!file.isFile || !file.canRead()) return null
        val size = file.length()
        if (size <= 0L || size > MAX_REMOTE_INLINE_ATTACHMENT_BYTES) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.any { it == 0.toByte() }) null else bytes.toString(Charsets.UTF_8)
        }.getOrNull()
    }

    private suspend fun gatewaySteerWorker(workerId: String, message: String): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            val blueprint = blueprintForRecord(record)
            if (!blueprint.online || record.linkOffline) {
                throw IllegalStateException(
                    "Remote device '${record.deviceName.ifBlank { record.deviceId }}' is currently offline.",
                )
            }
            requireRemoteGateway().steerWorker(record, message)
            return taskStore.currentWorker(workerId) ?: record
        }
        return localWorkerPool.steer(record.botId, workerId, message)
    }

    private suspend fun gatewayInspectWorker(workerId: String, tail: Int): WorkerInspectResult {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        return if (record.isRemoteToHost()) {
            enrichRemoteInspect(workerId, requireRemoteGateway().inspectWorker(record, tail))
        } else {
            localWorkerPool.inspect(workerId, tail)
        }
    }

    private suspend fun gatewayStopWorker(workerId: String): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().stopWorker(record)
            return taskStore.currentWorker(workerId) ?: record
        }
        return localWorkerPool.stop(record.botId, workerId)
    }

    private suspend fun gatewayCompactWorker(workerId: String): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            return requireRemoteGateway().compactWorker(record)
        }
        return localWorkerPool.compact(workerId)
    }

    private suspend fun gatewaySetWorkerModel(
        workerId: String,
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel,
    ): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().setWorkerModel(record, providerId, modelId, thinkingLevel)
        } else {
            localWorkerPool.changeModel(workerId, providerId, modelId, thinkingLevel)
        }
        return taskStore.currentWorker(workerId) ?: record
    }

    private suspend fun gatewayAnswerWorkerQuestionBySuper(
        workerId: String,
        requestId: String,
        answers: List<QuestionAnswer>,
    ): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().answerApproval(record, requestId, answers, bySuper = true)
        } else {
            localWorkerPool.answerQuestion(workerId, requestId, answers, bySuper = true)
        }
        val summary = formatAnswerSummary(answers)
        threadEngine.appendContextNote(
            "Super answered timed-out approval request $requestId for worker $workerId (${record.botName}): $summary",
        )
        return taskStore.currentWorker(workerId) ?: record
    }

    private fun formatAnswerSummary(answers: List<QuestionAnswer>): String =
        answers.joinToString("; ") { ans ->
            if (ans.skipped) {
                "${ans.questionId}: skipped"
            } else {
                val parts = ans.selected + listOfNotNull(ans.custom?.trim()?.takeIf { it.isNotEmpty() })
                val values = parts.joinToString(", ").ifBlank { "(empty)" }
                "${ans.questionId}: $values"
            }
        }.take(240)

    private suspend fun gatewayDismissWorkerQuestionBySuper(
        workerId: String,
        requestId: String,
    ): WorkerRunRecord {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: throw WorkerNotFoundException(workerId)
        if (record.isRemoteToHost()) {
            requireRemoteGateway().dismissApproval(record, requestId, bySuper = true)
        } else {
            localWorkerPool.dismissQuestion(workerId, requestId, bySuper = true)
        }
        threadEngine.appendContextNote(
            "Super dismissed timed-out approval request $requestId for worker $workerId (${record.botName}).",
        )
        return taskStore.currentWorker(workerId) ?: record
    }

    private fun resolveEnabledBlueprint(query: String): BotBlueprint {
        val clean = query.trim()
        require(clean.isNotEmpty()) { "bot is required" }
        val all = _blueprints.value
        val byExactRef = all.firstOrNull { it.ref.equals(clean, ignoreCase = true) }
        val canonicalQuery = SuperRuntime.toCanonicalBotRef(clean, currentSelfDeviceId())
        val byRef = byExactRef ?: all.firstOrNull { it.ref.equals(canonicalQuery, ignoreCase = true) }
        if (byRef != null) {
            if (!byRef.enabledInSuper) {
                throw IllegalArgumentException("Bot '${byRef.name}' (${byRef.ref}) is not enabled in Super mode.")
            }
            return byRef
        }
        val enabled = all.filter { it.enabledInSuper }
        val byId = enabled.filter { it.botId.equals(clean, ignoreCase = true) }
        if (byId.size == 1) return byId.first()
        if (byId.size > 1) {
            val refs = byId.joinToString(", ") { it.ref }
            throw IllegalArgumentException("Ambiguous bot '$clean'. Use exact ref: $refs")
        }
        val byName = enabled.filter { it.name.equals(clean, ignoreCase = true) }
        if (byName.size == 1) return byName.first()
        if (byName.size > 1) {
            val refs = byName.joinToString(", ") { "${it.name} (${it.ref})" }
            throw IllegalArgumentException("Multiple bots named '$clean' are enabled. Use exact ref: $refs")
        }
        throw IllegalArgumentException("Bot '$clean' is not available or not enabled in <available_bots>.")
    }

    private fun blueprintForRecord(record: WorkerRunRecord): BotBlueprint {
        val canonicalRef = SuperRuntime.toCanonicalBotRef(record.botRef, record.deviceId)
        val existing = _blueprints.value.firstOrNull { it.ref == canonicalRef || it.ref == record.botRef }
        if (existing != null) return existing
        return BotBlueprint(
            ref = canonicalRef,
            botId = record.botId,
            name = record.botName,
            avatar = record.botAvatar,
            deviceId = record.deviceId,
            deviceName = record.deviceName,
            online = !record.isRemoteToHost(),
            supportsSuperWorker = true,
            enabledInSuper = taskStore.isBotEnabled(canonicalRef, currentSelfDeviceId()),
        )
    }

    private fun registerTimerHandler() {
        val service = timerService?.invoke() ?: return
        service.externalReminderHandler = { sessionId, prompt, reminderName ->
            when {
                !SuperRuntime.isSuperManagedSessionId(sessionId) -> false
                threadEngine.ownsSessionId(sessionId) -> {
                    if (!hostActive.get()) {
                        false
                    } else {
                        ensureStarted()
                        threadEngine.deliverReminder(prompt, reminderName)
                        true
                    }
                }
                else -> {
                    val workerId = SuperRuntime.parseWorkerSessionId(sessionId)
                    if (workerId != null) {
                        deliverWorkerTimerReminder(workerId, prompt, reminderName)
                    } else {
                        false
                    }
                }
            }
        }
    }

    private suspend fun deliverWorkerTimerReminder(
        workerId: String,
        prompt: String,
        reminderName: String?,
    ): Boolean {
        ensureStarted()
        val record = taskStore.currentWorker(workerId) ?: return false
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) return false
        val baseReminder = when {
            cleanPrompt.startsWith("[Reminder]") -> cleanPrompt
            reminderName.isNullOrBlank() -> "[Reminder] $cleanPrompt"
            else -> "[Reminder] $reminderName: $cleanPrompt"
        }
        val wrapped = buildString {
            append(baseReminder)
            append("\n\n[Scheduled background check: if nothing new requires Super or user attention, reply ONLY with ")
            append(LocalWorkerPool.NO_UPDATE_MARKER)
            append(".]")
        }
        val blueprint = _blueprints.value.firstOrNull { it.ref == record.botRef } ?: BotBlueprint(
            ref = SuperRuntime.toCanonicalBotRef(record.botRef, record.deviceId),
            botId = record.botId,
            name = record.botName,
            avatar = record.botAvatar,
            deviceId = record.deviceId,
            deviceName = record.deviceName,
            online = !record.isRemoteToHost(),
            supportsSuperWorker = true,
            enabledInSuper = taskStore.isBotEnabled(record.botRef, currentSelfDeviceId()),
        )
        return if (!record.isRemoteToHost()) {
            localWorkerPool.deliverTimerReminder(workerId, wrapped, reminderName = null)
        } else {
            val blueprint = blueprintForRecord(record)
            if (!blueprint.online) return false
            val remote = remoteWorkerGateway ?: return false
            runCatching {
                if (record.status.isBusyForCommands) {
                    remote.steerWorker(record, wrapped, silentPolling = true)
                } else {
                    remote.continueWorker(
                        blueprint = blueprint,
                        worker = record,
                        message = wrapped,
                        notifySuper = true,
                        silentPolling = true,
                    )
                }
                true
            }.getOrDefault(false)
        }
    }

    private fun startCollectors() {
        scope.launch {
            localWorkerPool.progressEvents.collect { event ->
                _workerProgress.tryEmit(event)
            }
        }
        remoteWorkerGateway?.let { remote ->
            scope.launch {
                remote.progressEvents.collect { event ->
                    _workerProgress.tryEmit(event)
                }
            }
            scope.launch {
                remote.milestones.collect { milestone ->
                    enqueueMilestone(milestone)
                }
            }
        }
        scope.launch {
            localWorkerPool.milestones.collect { event ->
                if (hostActive.get() && event.originCaller == LocalWorkerPool.LOCAL_CALLER) {
                    enqueueMilestone(event.milestone)
                }
            }
        }
        scope.launch {
            threadEngine.dirty.collect {
                emitDirtyIfActive()
            }
        }
        scope.launch {
            val selfId = currentSelfDeviceId()
            taskStore.workers
                .map { workers -> workers.map { Triple(it.botRef, !it.isOnDevice(selfId), it.status) } }
                .distinctUntilChanged()
                .collect {
                    rebuildBlueprints()
                    emitDirtyIfActive()
                }
        }
        scope.launch {
            taskStore.whitelist.collect {
                rebuildBlueprints()
            }
        }
    }

    private suspend fun enqueueMilestone(milestone: WorkerMilestone) {
        if (milestone is WorkerMilestone.Aborted) return
        val windowMs = effectiveCoalesceWindowMs()
        milestoneMutex.withLock {
            pendingMilestones.removeAll { it.workerId == milestone.workerId }
            pendingMilestones += milestone
            if (coalesceJob?.isActive == true) return
            coalesceJob = scope.launch {
                if (windowMs > 0L) delay(windowMs)
                flushMilestones()
            }
        }
    }

    private suspend fun flushMilestones() {
        val batch = milestoneMutex.withLock {
            if (pendingMilestones.isEmpty()) {
                coalesceJob = null
                return
            }
            val drained = pendingMilestones.toList()
            pendingMilestones.clear()
            coalesceJob = null
            drained
        }
        val latestByWorker = LinkedHashMap<String, WorkerMilestone>()
        for (item in batch) {
            latestByWorker[item.workerId] = item
        }
        val message = formatMilestoneReceipt(latestByWorker.values.toList())
        if (message.isNotBlank()) {
            try {
                threadEngine.followUp(message)
                latestByWorker.keys.forEach { workerId ->
                    runCatching { taskStore.markMilestoneDelivered(workerId) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logWarn("SuperOrchestrator", "Failed to deliver worker update to Super thread", error)
            }
        }
    }

    private suspend fun reconcileUndeliveredMilestonesNow() {
        if (!hostActive.get()) return
        val undelivered = runCatching {
            taskStore.listUndeliveredMilestones(currentSelfDeviceId())
        }.getOrDefault(emptyList())
        for (item in undelivered) {
            if (!hostActive.get()) break
            val worker = item.worker
            val milestone: WorkerMilestone = when (worker.lastOutcome) {
                WorkerOutcome.FAILED -> WorkerMilestone.Failed(
                    workerId = worker.workerId,
                    botRef = worker.botRef,
                    botName = worker.botName,
                    error = worker.lastError.orEmpty().ifBlank { "Failed." },
                    timestamp = worker.updatedAt,
                )
                else -> WorkerMilestone.Completed(
                    workerId = worker.workerId,
                    botRef = worker.botRef,
                    botName = worker.botName,
                    summary = item.summary,
                    artifacts = worker.artifacts,
                    cards = worker.cards,
                    timestamp = worker.updatedAt,
                )
            }
            enqueueMilestone(milestone)
        }
    }

    private fun formatMilestoneReceipt(milestones: List<WorkerMilestone>): String {
        val visible = milestones.filter { it !is WorkerMilestone.Aborted }
        if (visible.isEmpty()) return ""
        val maxReceiptChars = effectiveReceiptMaxChars()
        data class MilestoneParts(
            val header: String,
            val bodyLabel: String?,
            val rawBody: String,
            val footer: String,
        )
        val parts = visible.map { milestone ->
            val workerTitle = taskStore.currentWorker(milestone.workerId)
                ?.title
                ?.takeIf { it.isNotBlank() && it != milestone.workerId }
            val nameSegment = if (workerTitle != null) " | name: $workerTitle" else ""
            when (milestone) {
                is WorkerMilestone.Completed -> MilestoneParts(
                    header = "worker_id: ${milestone.workerId}$nameSegment | bot: ${milestone.botName} (${milestone.botRef}) | status: completed",
                    bodyLabel = "\nsummary: ",
                    rawBody = milestone.summary.trim(),
                    footer = buildString { appendArtifactsAndCards(milestone.artifacts, milestone.cards) },
                )

                is WorkerMilestone.Failed -> MilestoneParts(
                    header = "worker_id: ${milestone.workerId}$nameSegment | bot: ${milestone.botName} (${milestone.botRef}) | status: failed",
                    bodyLabel = "\nerror: ",
                    rawBody = milestone.error.trim(),
                    footer = buildString { appendArtifactsAndCards(milestone.artifacts, milestone.cards) },
                )

                is WorkerMilestone.Stalled -> MilestoneParts(
                    header = "worker_id: ${milestone.workerId}$nameSegment | bot: ${milestone.botName} (${milestone.botRef}) | status: stalled (no progress for ${milestone.elapsedMs / 1000L}s)",
                    bodyLabel = "\nlast_step: ",
                    rawBody = milestone.lastStepText?.trim().orEmpty(),
                    footer = "\nnote: The worker is still active without recent output; avoid stopping unless needed — inspect or steer first.",
                )

                is WorkerMilestone.WaitingInputTimeout -> MilestoneParts(
                    header = "[Worker waiting-input timeout] worker_id: ${milestone.workerId}$nameSegment | bot: ${milestone.botName} (${milestone.botRef}) | request_id: ${milestone.requestId} | waited: ${milestone.waitedMs / 1000L}s",
                    bodyLabel = "\nquestions:\n",
                    rawBody = formatEscalatedQuestions(milestone.questions),
                    footer = "\naction_hint: User did not answer within timeout. Review and decide with worker(action=answer|dismiss) or worker(action=stop), and report to the user.",
                )

                is WorkerMilestone.Aborted -> MilestoneParts("", null, "", "")
            }
        }
        val headerPrefix = "[Worker update]"
        return buildString {
            append(headerPrefix)
            for (part in parts) {
                append("\n\n")
                append(part.header)
                if (part.rawBody.isNotEmpty() && part.bodyLabel != null) {
                    val fixedChars = part.header.length + part.bodyLabel.length + part.footer.length
                    val bodyBudget = (maxReceiptChars - fixedChars)
                        .coerceAtLeast(MIN_MILESTONE_BODY_CHARS)
                    append(part.bodyLabel)
                    append(part.rawBody.take(bodyBudget))
                }
                append(part.footer)
            }
        }
    }

    private fun formatEscalatedQuestions(questions: List<UserQuestion>): String = buildString {
        questions.forEachIndexed { index, q ->
            if (index > 0) append('\n')
            append("- id: ").append(q.id).append(" | prompt: ").append(q.question.trim())
            if (q.options.isNotEmpty()) {
                val opts = q.options.joinToString(", ") { opt ->
                    if (opt.description.isNullOrBlank()) opt.label else "${opt.label} (${opt.description})"
                }
                append(" | options: [").append(opts).append(']')
            }
        }
    }

    private fun StringBuilder.appendArtifactsAndCards(
        artifacts: List<WorkerArtifactRef>,
        cards: List<WorkerCardRef>,
    ) {
        if (artifacts.isNotEmpty()) {
            val formatted = artifacts.joinToString(", ") { art ->
                val uri = SuperRuntime.workerArtifactUri(art.workerId, art.artifactId)
                "$uri (${art.kind}: ${art.name})"
            }
            append("\nartifact_uris: ").append(formatted)
        }
        if (cards.isNotEmpty()) {
            val formatted = cards.joinToString(", ") { card ->
                val title = card.title?.takeIf { it.isNotBlank() } ?: card.toolName
                "${card.cardId} (${card.toolName}: $title)"
            }
            append("\ncard_ids: ").append(formatted)
        }
    }

    private suspend fun rebuildBlueprints() {
        val selfId = currentSelfDeviceId()
        val local = runCatching { localBotsProvider() }.getOrDefault(emptyList())
        val remote = runCatching { remoteBotsProvider() }.getOrDefault(emptyList())
        val currentWorkers = taskStore.workers.value
        val localCounts = currentWorkers.filter { it.isOnDevice(selfId) }.groupingBy { it.botRef }.eachCount()
        val localCachedRemoteCounts = currentWorkers.filter { !it.isOnDevice(selfId) }.groupingBy { it.botRef }.eachCount()

        val maxSlots = effectiveMaxSlotsPerBot()
        val merged = buildList {
            local.forEach { bot ->
                val resolvedDevice = bot.deviceId
                    .trim()
                    .takeIf { it.isNotEmpty() && it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
                    ?: selfId
                val canonicalRef = SuperRuntime.canonicalBotRef(resolvedDevice, bot.botId)
                add(
                    bot.copy(
                        ref = canonicalRef,
                        deviceId = resolvedDevice,
                        enabledInSuper = taskStore.isBotEnabled(canonicalRef, selfId),
                        usedWorkerSlots = localCounts[canonicalRef] ?: 0,
                        maxWorkerSlots = maxSlots,
                    ),
                )
            }
            remote.forEach { bot ->
                val resolvedDevice = bot.deviceId.trim().ifEmpty {
                    SuperRuntime.parseAnyBotRef(bot.ref)?.first ?: SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
                }
                val canonicalRef = SuperRuntime.canonicalBotRef(resolvedDevice, bot.botId)
                val count = remoteSlotCounts[canonicalRef] ?: (localCachedRemoteCounts[canonicalRef] ?: 0)
                val remoteMax = remoteWorkerGateway?.maxSlotsForDevice(resolvedDevice) ?: maxSlots
                add(
                    bot.copy(
                        ref = canonicalRef,
                        deviceId = resolvedDevice,
                        enabledInSuper = taskStore.isBotEnabled(canonicalRef, selfId),
                        usedWorkerSlots = count,
                        maxWorkerSlots = remoteMax,
                    ),
                )
            }
        }
        _blueprints.value = merged
        threadEngine.updateBlueprints(merged)
    }

    private fun refreshRemoteSlotCountsAsync() {
        val remote = remoteWorkerGateway ?: return
        val selfId = currentSelfDeviceId()
        val onlineDevices = _blueprints.value
            .filter { !it.isOnDevice(selfId) && it.online && it.supportsSuperWorker }
            .map { it.deviceId }
            .distinct()
        for (deviceId in onlineDevices) {
            if (!queriedRemoteDevices.add(deviceId)) continue
            scope.launch {
                try {
                    val list = remote.listRemoteWorkers(deviceId, botId = null)
                    val grouped = list.groupingBy { it.botRef }.eachCount()
                    _blueprints.value
                        .filter { it.deviceId == deviceId }
                        .forEach { bp -> remoteSlotCounts[bp.ref] = grouped[bp.ref] ?: 0 }
                    rebuildBlueprints()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                } finally {
                    queriedRemoteDevices.remove(deviceId)
                }
            }
        }
    }

    private fun updateRemoteSlotCountDelta(botRef: String, delta: Int) {
        val current = remoteSlotCounts[botRef]
            ?: _blueprints.value.firstOrNull { it.ref == botRef }?.usedWorkerSlots
            ?: 0
        remoteSlotCounts[botRef] = (current + delta).coerceAtLeast(0)
    }

    private fun effectiveCoalesceWindowMs(): Long =
        (settingsProvider?.invoke()?.coalesceWindowMs ?: coalesceWindowMs).coerceAtLeast(0L)

    private fun effectiveReceiptMaxChars(): Int =
        (settingsProvider?.invoke()?.receiptMaxChars ?: DEFAULT_RECEIPT_MAX_CHARS)
            .coerceAtLeast(MIN_MILESTONE_BODY_CHARS)

    private fun effectiveMaxSlotsPerBot(): Int =
        (settingsProvider?.invoke()?.maxSlotsPerBot ?: SuperRuntime.MAX_WORKERS_PER_BOT)
            .coerceAtLeast(1)

    private fun requireRemoteGateway(): RemoteWorkerGateway =
        remoteWorkerGateway ?: error("Remote workers are not configured")

    companion object {
        const val DEFAULT_COALESCE_WINDOW_MS = 1_500L
        private val SNAPSHOT_JSON = Json { ignoreUnknownKeys = true }
        private const val PROGRESS_BUFFER = 512
        private const val DEFAULT_RECEIPT_MAX_CHARS = 1_500
        private const val MIN_MILESTONE_BODY_CHARS = 120
        private const val MAX_REMOTE_INLINE_ATTACHMENT_BYTES = 32_768L
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")
    }
}
