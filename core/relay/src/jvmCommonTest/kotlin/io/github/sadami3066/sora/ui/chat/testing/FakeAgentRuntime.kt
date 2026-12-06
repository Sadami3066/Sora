package io.github.sadami3066.sora.ui.chat.testing

import io.github.sadami3066.sora.runtime.ActiveRunSnapshot
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ArchivedSessionSummary
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.BotDispatchStarted
import io.github.sadami3066.sora.runtime.BotDispatchTurnResult
import io.github.sadami3066.sora.runtime.ConversationSummary
import io.github.sadami3066.sora.runtime.DispatchAccepted
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.InterruptedRun
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.OpenedSession
import io.github.sadami3066.sora.runtime.PluginTurnResult
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.runtime.SessionRuntimeEvent
import io.github.sadami3066.sora.runtime.SessionUsage
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.TurnSource
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

const val HOME_ID = "home"
const val HOME_CWD = "/home"

class FakeAgentRuntime(
    private val sessionDir: File? = null,
) : AgentRuntime {
    private val flow = MutableSharedFlow<SessionRuntimeEvent>(extraBufferCapacity = 64)
    private val dispatchFlow = MutableSharedFlow<BotDispatchTurnResult>(extraBufferCapacity = 64)
    private val dispatchStartedFlow = MutableSharedFlow<BotDispatchStarted>(extraBufferCapacity = 64)
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    val runId = "run-1"
    override val events: SharedFlow<SessionRuntimeEvent> = flow
    override val dispatchResults: SharedFlow<BotDispatchTurnResult> = dispatchFlow
    override val dispatchStarted: SharedFlow<BotDispatchStarted> = dispatchStartedFlow
    override val busySessionIds: StateFlow<Set<String>> = busy
    val interruptedRunState = MutableStateFlow<List<InterruptedRun>>(emptyList())
    override val interruptedRuns: StateFlow<List<InterruptedRun>> = interruptedRunState
    override val activeRuns = MutableStateFlow<Map<String, ActiveRunSnapshot>>(emptyMap())
    var sessions: List<ConversationSummary> = emptyList()
    var histories: Map<String, List<AssistantMessage>> = emptyMap()
    var archivedSummaries: MutableMap<String, List<ArchivedSessionSummary>> = mutableMapOf()
    var archivedHistories: MutableMap<Pair<String, String>, List<AssistantMessage>> = mutableMapOf()
    val botSessions: MutableMap<String, String> = mutableMapOf()
    var usages: Map<String, SessionUsage> = emptyMap()
    var sessionModels: MutableMap<String, SessionModelSnapshot> = mutableMapOf()
    val historyCalls = mutableMapOf<String, Int>()
    val openCalls = mutableListOf<String>()
    val sent = mutableListOf<String>()
    val sentImages = mutableListOf<List<ImagePart>>()
    val steered = mutableListOf<String>()
    val followUps = mutableListOf<String>()
    val dispatched = mutableListOf<Triple<String, String, String>>()
    val rewinds = mutableListOf<Pair<String, Int>>()
    val archiveResets = mutableListOf<String>()
    val superEnabledUpdates = mutableListOf<Pair<String, Boolean>>()
    var dispatchQueuedResponse: Boolean = false
    var queued: List<QueuedInput> = emptyList()
    val removedQueued = mutableListOf<QueuedInput>()
    var stopDropped: List<String> = emptyList()
    val delivered = mutableListOf<Triple<String, String, String?>>()
    val stopped = mutableListOf<String>()
    val stoppedBots = mutableListOf<Pair<String, Boolean>>()
    private var createdCount = 0
    private var home = RuntimeWorkspace(HOME_ID, "Home", HOME_CWD, isHome = true)
    private val extraProjects = mutableListOf<RuntimeWorkspace>()
    val newSessionCalls = mutableListOf<String>()

    fun setBusy(ids: Set<String>) {
        busy.value = ids
    }

    fun registerBotSession(botId: String, sessionId: String) {
        botSessions[botId] = sessionId
        if (sessions.none { it.id == sessionId }) {
            sessions = sessions + ConversationSummary(sessionId, "", 1L, "$sessionId.jsonl", HOME_CWD)
        }
    }

    override suspend fun start() = Unit

    override suspend fun ensureStarted() = Unit

    val dismissedRuns = mutableListOf<String>()

    override suspend fun dismissInterruptedRun(sessionId: String) {
        dismissedRuns += sessionId
    }

    override suspend fun workspaces(): List<RuntimeWorkspace> = listOf(home) + extraProjects

    override suspend fun createWorkspace(
        name: String,
        avatar: String?,
        intro: String?,
    ): RuntimeWorkspace {
        val workspace = RuntimeWorkspace(
            id = "workspace-$name",
            name = name,
            cwd = "/workspaces/$name",
            createdAt = 1L,
            avatar = avatar,
            intro = intro,
        )
        extraProjects += workspace
        return workspace
    }

    fun createWorkspaceWithCwd(
        name: String,
        cwd: String,
        avatar: String? = null,
        intro: String? = null,
    ): RuntimeWorkspace {
        val workspace = RuntimeWorkspace(
            id = "workspace-$name",
            name = name,
            cwd = cwd,
            createdAt = 1L,
            avatar = avatar,
            intro = intro,
        )
        extraProjects += workspace
        return workspace
    }

    override suspend fun renameWorkspace(id: String, name: String) {
        if (id == HOME_ID) {
            home = home.copy(name = name)
            return
        }
        val idx = extraProjects.indexOfFirst { it.id == id }
        if (idx >= 0) extraProjects[idx] = extraProjects[idx].copy(name = name)
    }

    override suspend fun updateWorkspaceProfile(id: String, avatar: String?, intro: String?) {
        if (id == HOME_ID) return
        val idx = extraProjects.indexOfFirst { it.id == id }
        if (idx >= 0) extraProjects[idx] = extraProjects[idx].copy(avatar = avatar, intro = intro)
    }

    override suspend fun updateWorkspaceSuperEnabled(id: String, enabled: Boolean) {
        superEnabledUpdates += id to enabled
        if (id == HOME_ID) {
            home = home.copy(enabledInSuper = enabled)
            return
        }
        val idx = extraProjects.indexOfFirst { it.id == id }
        if (idx >= 0) extraProjects[idx] = extraProjects[idx].copy(enabledInSuper = enabled)
    }

    override suspend fun deleteWorkspace(id: String) {
        if (id == HOME_ID) return
        extraProjects.removeAll { it.id == id }
        botSessions.remove(id)
    }

    private fun defaultSessionFilePath(sessionId: String): String =
        sessionDir?.let { File(it, "$sessionId.jsonl").absolutePath } ?: "$sessionId.jsonl"

    override suspend fun openBotSession(botId: String): OpenedSession {
        openCalls += botId
        val existingId = botSessionId(botId) ?: run {
            createdCount += 1
            val id = "session-$createdCount"
            botSessions[botId] = id
            val path = defaultSessionFilePath(id)
            sessions = sessions + ConversationSummary(id, "", createdCount.toLong(), path, HOME_CWD)
            id
        }
        botSessions.putIfAbsent(botId, existingId)
        val filePath = sessions.firstOrNull { it.id == existingId }?.filePath ?: defaultSessionFilePath(existingId)
        return OpenedSession(existingId, filePath, HOME_CWD, botId = botId)
    }

    override suspend fun archiveAndResetBot(botId: String): OpenedSession {
        archiveResets += botId
        val oldId = botSessions[botId]
        createdCount += 1
        val archiveId = "arch-$createdCount"
        val prevList = archivedSummaries[botId].orEmpty()
        archivedSummaries[botId] = listOf(
            ArchivedSessionSummary(
                archiveId = archiveId,
                botId = botId,
                archivedAt = System.currentTimeMillis(),
                filePath = "/tmp/$archiveId.jsonl",
                messageCount = histories[oldId].orEmpty().size,
                preview = "archived",
            ),
        ) + prevList
        if (oldId != null) {
            archivedHistories[botId to archiveId] = histories[oldId].orEmpty()
        }
        val newId = "session-$createdCount"
        botSessions[botId] = newId
        newSessionCalls += botId
        val newPath = defaultSessionFilePath(newId)
        sessions = sessions + ConversationSummary(newId, "", createdCount.toLong(), newPath, HOME_CWD)
        return OpenedSession(newId, newPath, HOME_CWD, botId = botId)
    }

    override suspend fun rewindBotSession(botId: String, beforeUserTurnIndex: Int) {
        rewinds += botId to beforeUserTurnIndex
    }

    val dispatchedModes = mutableListOf<Boolean>()
    val cancelledDispatches = mutableListOf<Pair<String, String>>()
    val promotedDispatches = mutableListOf<Pair<String, String>>()

    override suspend fun dispatchToBot(
        botId: String,
        dispatchId: String,
        text: String,
        images: List<ImagePart>,
        source: TurnSource,
        frontOfQueue: Boolean,
    ): DispatchAccepted {
        val opened = openBotSession(botId)
        dispatched += Triple(botId, dispatchId, text)
        dispatchedModes += frontOfQueue
        sentImages += images
        val runId = "run-$dispatchId"
        if (!dispatchQueuedResponse) {
            dispatchStartedFlow.tryEmit(BotDispatchStarted(dispatchId, botId, opened.sessionId, runId, source))
        }
        return DispatchAccepted(
            dispatchId = dispatchId,
            botId = botId,
            sessionId = opened.sessionId,
            runId = if (dispatchQueuedResponse) null else runId,
            queued = dispatchQueuedResponse,
        )
    }

    override fun cancelQueuedDispatch(botId: String, dispatchId: String): Boolean {
        cancelledDispatches += botId to dispatchId
        return true
    }

    override fun promoteQueuedDispatch(botId: String, dispatchId: String): Boolean {
        promotedDispatches += botId to dispatchId
        return true
    }

    suspend fun emitDispatchStarted(started: BotDispatchStarted) {
        dispatchStartedFlow.emit(started)
    }

    override suspend fun closeSession(sessionId: String) = Unit

    override suspend fun reloadSession(sessionId: String): String = sessionId

    var onSend: (suspend (sessionId: String, text: String) -> Unit)? = null

    override suspend fun send(sessionId: String, text: String, images: List<ImagePart>) {
        sent += text
        sentImages += images
        onSend?.invoke(sessionId, text)
    }

    var steerError: Exception? = null

    override suspend fun steer(sessionId: String, text: String, images: List<ImagePart>) {
        steered += text
        sentImages += images
        steerError?.let { throw it }
    }

    override suspend fun followUp(sessionId: String, text: String, images: List<ImagePart>) {
        followUps += text
        sentImages += images
    }

    override fun queuedInputs(sessionId: String): List<QueuedInput> = queued

    override fun clearQueuedInputs(sessionId: String): List<String> {
        val dropped = queued.map { it.text }
        queued = emptyList()
        return dropped
    }

    override fun removeQueuedInput(sessionId: String, kind: InputQueueKind, text: String): Boolean {
        val input = QueuedInput(kind, text)
        val removed = queued.contains(input)
        if (removed) queued = queued - input
        removedQueued += input
        return removed
    }

    var retried = 0

    override suspend fun retryLastTurn(sessionId: String) {
        retried += 1
    }

    override fun stop(sessionId: String): List<String> {
        stopped += sessionId
        val dropped = stopDropped
        stopDropped = emptyList()
        return dropped
    }

    override fun stopBot(botId: String, cancelQueuedDispatches: Boolean): List<String> {
        stoppedBots += botId to cancelQueuedDispatches
        botSessions[botId]?.let { stopped += it }
        val dropped = stopDropped
        stopDropped = emptyList()
        return dropped
    }

    var historyDelay: Long = 0

    override suspend fun history(sessionId: String): List<AssistantMessage> {
        historyCalls[sessionId] = (historyCalls[sessionId] ?: 0) + 1
        if (historyDelay > 0) delay(historyDelay)
        return histories[sessionId].orEmpty()
    }

    override suspend fun archivedBotSessions(botId: String): List<ArchivedSessionSummary> =
        archivedSummaries[botId].orEmpty()

    override suspend fun readArchivedHistory(botId: String, archiveId: String): List<AssistantMessage> =
        archivedHistories[botId to archiveId].orEmpty()

    override fun botSessionId(botId: String): String? =
        botSessions[botId] ?: sessions.firstOrNull { !it.archived }?.id

    override fun botIdForSession(sessionId: String): String? =
        botSessions.entries.firstOrNull { it.value == sessionId }?.key
            ?: if (sessions.any { !it.archived && it.id == sessionId }) HOME_ID else null

    override suspend fun usage(sessionId: String): SessionUsage? = usages[sessionId]

    override suspend fun deliverReminder(sessionId: String, text: String, reminder: String?) {
        delivered += Triple(sessionId, text, reminder)
    }

    override suspend fun deliverReminderForBot(botId: String, text: String, reminder: String?) {
        delivered += Triple(botSessions[botId] ?: botId, text, reminder)
    }

    override suspend fun deliverPluginTurn(
        sessionId: String,
        text: String,
        followUp: Boolean,
    ): PluginTurnResult {
        delivered += Triple(sessionId, text, null)
        return PluginTurnResult.Started(runId)
    }

    override suspend fun activeRunId(sessionId: String): String? = activeRuns.value[sessionId]?.runId

    override suspend fun sessionModel(sessionId: String): SessionModelSnapshot? = sessionModels[sessionId]

    override suspend fun setSessionModel(
        sessionId: String,
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel,
    ) {
        sessionModels[sessionId] = SessionModelSnapshot(providerId, modelId, thinkingLevel)
    }

    override suspend fun setSessionThinkingLevel(sessionId: String, thinkingLevel: ThinkingLevel) {
        sessionModels[sessionId]?.let { sessionModels[sessionId] = it.copy(thinkingLevel = thinkingLevel) }
    }

    val reconfiguredBots = mutableListOf<Pair<String, Boolean>>()

    override suspend fun reconfigureBotSession(botId: String, forceReattach: Boolean) {
        reconfiguredBots += botId to forceReattach
    }

    override suspend fun currentConfig(): ModelConfig = ModelConfig()

    suspend fun emitFor(sessionId: String, event: RuntimeEvent) {
        flow.emit(SessionRuntimeEvent(sessionId, event))
    }

    suspend fun emitDispatchResult(result: BotDispatchTurnResult) {
        dispatchFlow.emit(result)
    }
}
