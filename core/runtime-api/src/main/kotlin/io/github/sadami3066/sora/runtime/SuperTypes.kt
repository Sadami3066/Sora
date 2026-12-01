package io.github.sadami3066.sora.runtime

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class SuperHostMode {
    LOCAL_STANDALONE,
    LOCAL_HOST,
    REMOTE_CLIENT,
    REMOTE_OFFLINE,
    HANDOVER_SWITCHING,
}

data class SuperHostStatus(
    val mode: SuperHostMode = SuperHostMode.LOCAL_STANDALONE,
    val selfDeviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    val hostDeviceId: String? = null,
    val hostDeviceName: String = "",
    val hostPlatform: String = "",
    val epoch: Long = 0L,
    val hostOnline: Boolean = true,
    val lastSyncedAt: Long? = null,
    val notice: String? = null,
    val error: String? = null,
) {
    val isReadOnlyOffline: Boolean
        get() = mode == SuperHostMode.REMOTE_OFFLINE || mode == SuperHostMode.HANDOVER_SWITCHING
}

data class SuperCallerContext(
    val deviceId: String,
    val deviceName: String,
    val platform: String,
)

data class SuperHostCandidate(
    val deviceId: String,
    val name: String,
    val platform: String,
    val online: Boolean,
    val supportsSuperHost: Boolean,
    val isSelf: Boolean,
    val isCurrentHost: Boolean,
    val lastSeen: Long = 0L,
)

data class SuperModelCatalog(
    val providers: List<ProviderSummary> = emptyList(),
    val modelsByProvider: Map<String, List<ModelOption>> = emptyMap(),
)

data class SuperRouterExport(
    val sessionJsonl: String = "",
    val instructionsFileName: String = "AGENTS.md",
    val instructionsContent: String? = null,
    val modelPreference: ModelConfig? = null,
)

data class SuperTimerExport(
    val name: String,
    val prompt: String,
    val triggerJson: String,
    val enabled: Boolean,
)

data class SuperHostSnapshotData(
    val schemaVersion: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val epoch: Long,
    val router: SuperRouterExport,
    val settings: SuperRuntimeSettings = SuperRuntimeSettings(),
    val canonicalWhitelist: Map<String, Boolean> = emptyMap(),
    val canonicalWorkers: List<WorkerRunRecord> = emptyList(),
    val timers: List<SuperTimerExport> = emptyList(),
    val blueprints: List<BotBlueprint> = emptyList(),
)

sealed interface SuperSwitchHostResult {
    data class Switched(
        val hostDeviceId: String,
        val epoch: Long,
        val modelFallbackNotice: String? = null,
    ) : SuperSwitchHostResult

    data class NeedsBusyConfirmation(val hostDeviceName: String) : SuperSwitchHostResult

    data class Failed(val message: String, val code: String = "error") : SuperSwitchHostResult
}

data class BotCapabilitiesSummary(
    val skills: List<String> = emptyList(),
    val plugins: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
    val screenTools: Boolean = false,
    val miniappTools: Boolean = false,
    val browserTools: Boolean = false,
    val memoryDispatch: Boolean = false,
    val memoryScope: MemoryAccessScope = MemoryAccessScope.PERSONAL,
    val disabledBaseTools: List<String> = emptyList(),
)

data class BotBlueprint(
    val ref: String,
    val botId: String,
    val name: String,
    val avatar: String? = null,
    val intro: String = "",
    val deviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    val deviceName: String = "",
    val online: Boolean = true,
    val capabilities: BotCapabilitiesSummary = BotCapabilitiesSummary(),
    val supportsSuperWorker: Boolean = true,
    val enabledInSuper: Boolean = false,
    val defaultModel: ModelConfig? = null,
    val usedWorkerSlots: Int = 0,
    val maxWorkerSlots: Int = SuperRuntime.MAX_WORKERS_PER_BOT,
) {
    fun isOnDevice(targetDeviceId: String): Boolean = deviceId == targetDeviceId
}

enum class WorkerStatus {
    QUEUED,
    RUNNING,
    WAITING_INPUT,
    STALLED,
    IDLE,
    FAILED,
}

enum class WorkerOutcome {
    NONE,
    SUCCEEDED,
    FAILED,
    ABORTED,
}

val WorkerStatus.isActive: Boolean
    get() = this == WorkerStatus.QUEUED ||
        this == WorkerStatus.RUNNING ||
        this == WorkerStatus.WAITING_INPUT ||
        this == WorkerStatus.STALLED

val WorkerStatus.isBusyForCommands: Boolean
    get() = isActive

data class SuperRuntimeSettings(
    val maxConcurrentWorkers: Int = 5,
    val maxSlotsPerBot: Int = SuperRuntime.MAX_WORKERS_PER_BOT,
    val stallTimeoutMs: Long = 10 * 60_000L,
    val questionTimeoutMs: Long = 3 * 60_000L,
    val workerJobWake: Boolean = true,
    val coalesceWindowMs: Long = 1_500L,
    val receiptMaxChars: Int = 1_500,
    val idleEvictMs: Long = 5 * 60_000L,
    val workerCompactionOverrideEnabled: Boolean = false,
    val workerCompactionTriggerPercent: Int = 75,
) {
    fun normalized(): SuperRuntimeSettings = copy(
        maxConcurrentWorkers = maxConcurrentWorkers.coerceIn(MIN_CONCURRENT_WORKERS, MAX_CONCURRENT_WORKERS),
        maxSlotsPerBot = maxSlotsPerBot.coerceIn(MIN_SLOTS_PER_BOT, MAX_SLOTS_PER_BOT),
        stallTimeoutMs = (stallTimeoutMs / 60_000L).toInt().coerceIn(0, MAX_STALL_TIMEOUT_MINUTES) * 60_000L,
        questionTimeoutMs = (questionTimeoutMs / 60_000L).toInt().coerceIn(0, MAX_QUESTION_TIMEOUT_MINUTES) * 60_000L,
        coalesceWindowMs = coalesceWindowMs.coerceIn(0L, MAX_COALESCE_WINDOW_MS),
        receiptMaxChars = receiptMaxChars.coerceIn(MIN_RECEIPT_CHARS, MAX_RECEIPT_CHARS),
        idleEvictMs = (idleEvictMs / 60_000L).toInt().coerceIn(MIN_IDLE_EVICT_MINUTES, MAX_IDLE_EVICT_MINUTES) * 60_000L,
        workerCompactionTriggerPercent = workerCompactionTriggerPercent.coerceIn(
            MIN_COMPACTION_PERCENT,
            MAX_COMPACTION_PERCENT,
        ),
    )

    companion object {
        const val MIN_CONCURRENT_WORKERS = 1
        const val MAX_CONCURRENT_WORKERS = 10
        const val MIN_SLOTS_PER_BOT = 1
        const val MAX_SLOTS_PER_BOT = 16
        const val MAX_STALL_TIMEOUT_MINUTES = 60
        const val MAX_QUESTION_TIMEOUT_MINUTES = 180
        const val MAX_COALESCE_WINDOW_MS = 10_000L
        const val MIN_RECEIPT_CHARS = 500
        const val MAX_RECEIPT_CHARS = 10_000
        const val MIN_IDLE_EVICT_MINUTES = 5
        const val MAX_IDLE_EVICT_MINUTES = 1440
        const val MIN_COMPACTION_PERCENT = 50
        const val MAX_COMPACTION_PERCENT = 95
    }
}

data class SuperSettingsPatch(
    val maxConcurrentWorkers: Int? = null,
    val maxSlotsPerBot: Int? = null,
    val stallTimeoutMs: Long? = null,
    val questionTimeoutMs: Long? = null,
    val workerJobWake: Boolean? = null,
    val coalesceWindowMs: Long? = null,
    val receiptMaxChars: Int? = null,
    val idleEvictMs: Long? = null,
    val workerCompactionOverrideEnabled: Boolean? = null,
    val workerCompactionTriggerPercent: Int? = null,
) {
    fun hasAnyField(): Boolean =
        maxConcurrentWorkers != null ||
            maxSlotsPerBot != null ||
            stallTimeoutMs != null ||
            questionTimeoutMs != null ||
            workerJobWake != null ||
            coalesceWindowMs != null ||
            receiptMaxChars != null ||
            idleEvictMs != null ||
            workerCompactionOverrideEnabled != null ||
            workerCompactionTriggerPercent != null

    fun applyTo(base: SuperRuntimeSettings): SuperRuntimeSettings = base.copy(
        maxConcurrentWorkers = maxConcurrentWorkers ?: base.maxConcurrentWorkers,
        maxSlotsPerBot = maxSlotsPerBot ?: base.maxSlotsPerBot,
        stallTimeoutMs = stallTimeoutMs ?: base.stallTimeoutMs,
        questionTimeoutMs = questionTimeoutMs ?: base.questionTimeoutMs,
        workerJobWake = workerJobWake ?: base.workerJobWake,
        coalesceWindowMs = coalesceWindowMs ?: base.coalesceWindowMs,
        receiptMaxChars = receiptMaxChars ?: base.receiptMaxChars,
        idleEvictMs = idleEvictMs ?: base.idleEvictMs,
        workerCompactionOverrideEnabled = workerCompactionOverrideEnabled ?: base.workerCompactionOverrideEnabled,
        workerCompactionTriggerPercent = workerCompactionTriggerPercent ?: base.workerCompactionTriggerPercent,
    ).normalized()
}

data class SuperTimerItem(
    val id: String,
    val name: String,
    val prompt: String,
    val triggerType: String,
    val date: String? = null,
    val time: String? = null,
    val days: List<Int> = emptyList(),
    val cronExpression: String? = null,
    val enabled: Boolean = true,
    val sessionId: String,
    val sessionFile: String = "",
    val cwd: String = "",
    val nextRunAt: Long? = null,
    val lastDeliveredAt: Long? = null,
    val lastError: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class SuperTimerSaveRequest(
    val name: String,
    val prompt: String,
    val triggerType: String,
    val date: String? = null,
    val time: String? = null,
    val days: List<Int> = emptyList(),
    val cronExpression: String? = null,
    val enabled: Boolean = true,
    val sessionId: String = SuperRuntime.SUPER_THREAD_SESSION_ID,
)

data class WorkerTimerSummary(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val nextRunAt: Long? = null,
)

data class WorkerJobSummary(
    val jobId: String,
    val command: String,
    val status: JobStatus,
)

data class WorkerArtifactRef(
    val artifactId: String,
    val workerId: String,
    val botRef: String,
    val kind: String,
    val path: String,
    val name: String,
    val title: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val remoteDeviceId: String? = null,
    val remoteBotId: String? = null,
    val remoteArtifactId: String? = null,
    val createdAt: Long = 0L,
)

data class WorkerCardRef(
    val cardId: String,
    val workerId: String,
    val botRef: String,
    val toolName: String,
    val title: String? = null,
    val argsJson: String = "{}",
    val outputText: String = "",
    val detailsJson: String = "",
    val payloadJson: String = "{}",
    val createdAt: Long = 0L,
)

data class WorkerStepSnapshot(
    val callId: String,
    val toolName: String,
    val argsJson: String = "{}",
    val status: ToolActivityStatus = ToolActivityStatus.RUNNING,
    val outputPreview: String? = null,
    val isError: Boolean = false,
    val updatedAt: Long = 0L,
)

data class WorkerRunRecord(
    val workerId: String,
    val botRef: String,
    val botId: String,
    val botName: String,
    val botAvatar: String? = null,
    val deviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    val deviceName: String = "",
    val title: String,
    val status: WorkerStatus,
    val lastOutcome: WorkerOutcome = WorkerOutcome.NONE,
    val turnCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastProgressAt: Long = 0L,
    val lastSummary: String? = null,
    val lastTurnSilent: Boolean = false,
    val lastError: String? = null,
    val activeStepText: String? = null,
    val steps: List<WorkerStepSnapshot> = emptyList(),
    val artifacts: List<WorkerArtifactRef> = emptyList(),
    val cards: List<WorkerCardRef> = emptyList(),
    val pendingQuestion: PendingQuestion? = null,
    val remoteLastSeq: Long = 0L,
    val linkOffline: Boolean = false,
) {
    fun isOnDevice(targetDeviceId: String): Boolean = deviceId == targetDeviceId
}

sealed interface WorkerProgressEvent {
    val workerId: String

    data class StatusChanged(
        override val workerId: String,
        val status: WorkerStatus,
        val activeStepText: String? = null,
    ) : WorkerProgressEvent

    data class StepUpdated(
        override val workerId: String,
        val step: WorkerStepSnapshot,
    ) : WorkerProgressEvent

    data class ApprovalRequested(
        override val workerId: String,
        val question: PendingQuestion,
    ) : WorkerProgressEvent

    data class ApprovalResolved(
        override val workerId: String,
        val requestId: String,
    ) : WorkerProgressEvent
}

sealed interface WorkerMilestone {
    val workerId: String
    val botRef: String
    val botName: String
    val timestamp: Long

    data class Completed(
        override val workerId: String,
        override val botRef: String,
        override val botName: String,
        val summary: String,
        val artifacts: List<WorkerArtifactRef> = emptyList(),
        val cards: List<WorkerCardRef> = emptyList(),
        override val timestamp: Long = System.currentTimeMillis(),
    ) : WorkerMilestone

    data class Failed(
        override val workerId: String,
        override val botRef: String,
        override val botName: String,
        val error: String,
        val artifacts: List<WorkerArtifactRef> = emptyList(),
        val cards: List<WorkerCardRef> = emptyList(),
        override val timestamp: Long = System.currentTimeMillis(),
    ) : WorkerMilestone

    data class Stalled(
        override val workerId: String,
        override val botRef: String,
        override val botName: String,
        val elapsedMs: Long,
        val lastStepText: String? = null,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : WorkerMilestone

    data class WaitingInputTimeout(
        override val workerId: String,
        override val botRef: String,
        override val botName: String,
        val requestId: String,
        val questions: List<UserQuestion>,
        val waitedMs: Long,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : WorkerMilestone

    data class Aborted(
        override val workerId: String,
        override val botRef: String,
        override val botName: String,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : WorkerMilestone
}

data class SuperThreadState(
    val messages: List<AssistantMessage> = emptyList(),
    val busy: Boolean = false,
    val streamingText: String = "",
    val streamingReasoning: String = "",
    val streamingSteps: List<AssistantStep> = emptyList(),
    val activeToolText: String? = null,
    val providerId: String = "",
    val modelId: String = "",
    val modelLabel: String = "",
    val thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
    val thinkingLevels: List<ThinkingLevel> = listOf(ThinkingLevel.OFF),
    val usage: SessionUsage? = null,
    val pendingQuestion: PendingQuestion? = null,
    val ready: Boolean = false,
    val error: String? = null,
    val archivedCount: Int = 0,
)

data class WorkerSlotSummary(
    val workerId: String,
    val title: String,
    val status: WorkerStatus,
    val updatedAt: Long,
)

data class WorkerInspectResult(
    val record: WorkerRunRecord,
    val recentSteps: List<WorkerStepSnapshot>,
    val historyMessages: List<AssistantMessage> = emptyList(),
    val usage: SessionUsage? = null,
    val activeTimers: List<WorkerTimerSummary> = emptyList(),
    val runningJobs: List<WorkerJobSummary> = emptyList(),
    val questionEscalatedToSuper: Boolean = false,
)

data class WorkerSessionSnapshot(
    val workerId: String,
    val messages: List<AssistantMessage> = emptyList(),
    val streaming: Boolean = false,
    val activeToolText: String? = null,
    val providerId: String = "",
    val modelId: String = "",
    val modelLabel: String = "",
    val thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
    val thinkingLevels: List<ThinkingLevel> = listOf(ThinkingLevel.OFF),
    val usage: SessionUsage? = null,
    val loaded: Boolean = false,
    val error: String? = null,
)

class WorkerPoolFullException(
    val botId: String,
    val existing: List<WorkerSlotSummary>,
    val maxSlots: Int = SuperRuntime.MAX_WORKERS_PER_BOT,
) : IllegalStateException("Worker pool for bot $botId is full (max $maxSlots)")

class WorkerConflictException(
    val workerId: String,
    override val message: String,
) : IllegalStateException(message)

class WorkerNotFoundException(
    val workerId: String,
) : NoSuchElementException("Worker $workerId was not found")

interface SuperRuntime {
    val threadState: StateFlow<SuperThreadState>
    val workers: StateFlow<List<WorkerRunRecord>>
    val blueprints: StateFlow<List<BotBlueprint>>
    val pendingWorkerQuestions: StateFlow<List<PendingQuestion>>
    val workerProgress: SharedFlow<WorkerProgressEvent>
    val superThreadEvents: SharedFlow<RuntimeEvent>
    val hostStatus: StateFlow<SuperHostStatus>
        get() = DEFAULT_LOCAL_HOST_STATUS
    val selfDeviceId: String
        get() = hostStatus.value.selfDeviceId

    fun bindTimerHandler()
    suspend fun ensureStarted()
    suspend fun send(text: String, images: List<ImagePart> = emptyList())
    suspend fun send(
        text: String,
        images: List<ImagePart> = emptyList(),
        caller: SuperCallerContext?,
    ) = send(text, images)
    suspend fun steer(text: String, images: List<ImagePart> = emptyList())
    suspend fun steer(
        text: String,
        images: List<ImagePart> = emptyList(),
        caller: SuperCallerContext?,
    ) = steer(text, images)
    fun abortSuper()
    suspend fun compactSuper()
    suspend fun archiveAndResetSuper()
    suspend fun answerSuperQuestion(requestId: String, answers: List<QuestionAnswer>)
    suspend fun cancelSuperQuestion(requestId: String)
    suspend fun answerWorkerQuestion(workerId: String, requestId: String, answers: List<QuestionAnswer>)
    suspend fun dismissWorkerQuestion(workerId: String, requestId: String)
    suspend fun stopWorker(workerId: String)
    suspend fun deleteWorker(workerId: String)
    suspend fun compactWorker(workerId: String)
    suspend fun inspectWorker(workerId: String, tail: Int = 30): WorkerInspectResult?
    fun observeWorkerSession(workerId: String): StateFlow<WorkerSessionSnapshot>
    suspend fun loadWorkerSession(workerId: String)
    suspend fun sendToWorker(workerId: String, text: String, images: List<ImagePart> = emptyList())
    suspend fun changeWorkerModel(workerId: String, providerId: String, modelId: String, thinkingLevel: ThinkingLevel)
    suspend fun changeWorkerThinking(workerId: String, thinkingLevel: ThinkingLevel)
    fun workerWorkspaceDir(workerId: String): File?
    suspend fun setBotEnabledInSuper(botRef: String, enabled: Boolean)
    suspend fun refreshBlueprints()
    suspend fun changeSuperModel(providerId: String, modelId: String, thinkingLevel: ThinkingLevel)
    suspend fun changeSuperThinking(thinkingLevel: ThinkingLevel)
    suspend fun resolveArtifactFile(refOrPath: String): File?
    fun cardById(cardId: String): WorkerCardRef?
    fun dismissError()
    fun dismissWorkerError(workerId: String)
    fun dismissHostNotice() {}
    suspend fun listSuperModels(): SuperModelCatalog? = null
    suspend fun readSuperSettings(): SuperRuntimeSettings? = null
    suspend fun updateSuperSettings(settings: SuperRuntimeSettings): SuperRuntimeSettings? = null
    suspend fun patchSuperSettings(patch: SuperSettingsPatch): SuperRuntimeSettings? =
        updateSuperSettings(patch.applyTo(readSuperSettings() ?: SuperRuntimeSettings()))
    suspend fun readSuperInstructions(): String? = null
    suspend fun writeSuperInstructions(content: String) {}
    suspend fun listSuperTimers(): List<SuperTimerItem> = emptyList()
    suspend fun saveSuperTimer(id: String?, request: SuperTimerSaveRequest): SuperTimerItem? = null
    suspend fun toggleSuperTimer(id: String, enabled: Boolean): SuperTimerItem? = null
    suspend fun deleteSuperTimer(id: String): Boolean = false
    suspend fun runSuperTimerNow(id: String): Boolean = false
    suspend fun stageClientAttachment(name: String, file: File): String? = file.absolutePath
    suspend fun retryHostConnection() {}

    companion object {
        private val DEFAULT_LOCAL_HOST_STATUS: StateFlow<SuperHostStatus> =
            MutableStateFlow(SuperHostStatus())

        const val MAX_WORKERS_PER_BOT = 5
        const val DEFAULT_LOCAL_DEVICE_ID = "local"
        const val HOME_BOT_REF = "bot:$DEFAULT_LOCAL_DEVICE_ID:home"
        const val SUPER_THREAD_SESSION_ID = "super:router"
        const val WORKER_SESSION_PREFIX = "worker:"
        const val WORKER_ARTIFACT_SCHEME = "worker://"
        const val CANONICAL_BOT_PREFIX = "bot:"

        fun localBotRef(botId: String, selfDeviceId: String = DEFAULT_LOCAL_DEVICE_ID): String =
            canonicalBotRef(selfDeviceId, botId)

        fun remoteBotRef(deviceId: String, botId: String): String =
            canonicalBotRef(deviceId, botId)

        fun canonicalBotRef(deviceId: String, botId: String): String {
            val cleanDevice = deviceId.trim().ifEmpty { DEFAULT_LOCAL_DEVICE_ID }
            val cleanBot = botId.trim()
            return "$CANONICAL_BOT_PREFIX$cleanDevice:$cleanBot"
        }

        fun parseCanonicalBotRef(ref: String): Pair<String, String>? {
            val clean = ref.trim()
            if (!clean.startsWith(CANONICAL_BOT_PREFIX)) return null
            val rest = clean.removePrefix(CANONICAL_BOT_PREFIX)
            val colon = rest.indexOf(':')
            if (colon <= 0 || colon >= rest.lastIndex) return null
            val deviceId = rest.substring(0, colon).trim()
            val botId = rest.substring(colon + 1).trim()
            if (deviceId.isEmpty() || botId.isEmpty()) return null
            return deviceId to botId
        }

        fun parseAnyBotRef(
            ref: String,
            fallbackLocalDeviceId: String = DEFAULT_LOCAL_DEVICE_ID,
        ): Pair<String, String>? {
            parseCanonicalBotRef(ref)?.let { return it }
            val clean = ref.trim()
            if (clean.startsWith("local:")) {
                val botId = clean.removePrefix("local:").trim()
                if (botId.isNotEmpty()) {
                    return fallbackLocalDeviceId.trim().ifEmpty { DEFAULT_LOCAL_DEVICE_ID } to botId
                }
            }
            if (clean.startsWith("remote:")) {
                val rest = clean.removePrefix("remote:")
                val colon = rest.indexOf(':')
                if (colon > 0 && colon < rest.lastIndex) {
                    val dev = rest.substring(0, colon).trim()
                    val botId = rest.substring(colon + 1).trim()
                    if (dev.isNotEmpty() && botId.isNotEmpty()) return dev to botId
                }
            }
            return null
        }

        fun toCanonicalBotRef(botRef: String, hostDeviceId: String): String {
            val targetDevice = hostDeviceId.trim().ifEmpty { DEFAULT_LOCAL_DEVICE_ID }
            val parsed = parseAnyBotRef(botRef, targetDevice) ?: return botRef.trim()
            val resolvedDevice = if (parsed.first == DEFAULT_LOCAL_DEVICE_ID) targetDevice else parsed.first
            return canonicalBotRef(resolvedDevice, parsed.second)
        }

        fun fromCanonicalBotRef(canonicalRef: String, selfDeviceId: String): String =
            toCanonicalBotRef(canonicalRef, selfDeviceId)

        fun workerSessionId(workerId: String): String = "$WORKER_SESSION_PREFIX$workerId"

        fun parseWorkerSessionId(sessionId: String): String? =
            sessionId.removePrefix(WORKER_SESSION_PREFIX)
                .takeIf { sessionId.startsWith(WORKER_SESSION_PREFIX) && it.isNotBlank() }

        fun isSuperManagedSessionId(sessionId: String): Boolean =
            sessionId == SUPER_THREAD_SESSION_ID || parseWorkerSessionId(sessionId) != null

        fun workerArtifactUri(workerId: String, artifactId: String): String =
            "$WORKER_ARTIFACT_SCHEME$workerId/$artifactId"
    }
}
