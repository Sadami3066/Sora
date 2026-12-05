package io.github.sadami3066.sora.ui.chat.testing

import io.github.sadami3066.sora.runtime.ActiveRunSnapshot
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ArchivedSessionSummary
import io.github.sadami3066.sora.runtime.AssistantMessage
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

const val HOME_ID = "home"
const val HOME_CWD = "/home"

class FakeAgentRuntime : AgentRuntime {
    private val flow = MutableSharedFlow<SessionRuntimeEvent>(extraBufferCapacity = 64)
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    val runId = "run-1"
    override val events: SharedFlow<SessionRuntimeEvent> = flow
    override val busySessionIds: StateFlow<Set<String>> = busy
    val interruptedRunState = MutableStateFlow<List<InterruptedRun>>(emptyList())
    override val interruptedRuns: StateFlow<List<InterruptedRun>> = interruptedRunState
    override val activeRuns = MutableStateFlow<Map<String, ActiveRunSnapshot>>(emptyMap())

    var histories: Map<String, List<AssistantMessage>> = emptyMap()
    var archives: MutableMap<String, MutableList<ArchivedSessionSummary>> = mutableMapOf()
    var archivedHistories: Map<String, List<AssistantMessage>> = emptyMap()
    var usages: Map<String, SessionUsage> = emptyMap()
    var sessionModels: MutableMap<String, SessionModelSnapshot> = mutableMapOf()
    val historyCalls = mutableMapOf<String, Int>()
    val openCalls = mutableListOf<String>()
    val resetCalls = mutableListOf<String>()
    val rewindCalls = mutableListOf<Pair<String, Int>>()
    val sent = mutableListOf<String>()
    val sentImages = mutableListOf<List<ImagePart>>()
    val steered = mutableListOf<String>()
    val followUps = mutableListOf<String>()
    var queued: List<QueuedInput> = emptyList()
    val removedQueued = mutableListOf<QueuedInput>()
    var stopDropped: List<String> = emptyList()
    val delivered = mutableListOf<Triple<String, String, String?>>()
    val stopped = mutableListOf<String>()
    var home = RuntimeWorkspace(HOME_ID, "Home", HOME_CWD, isHome = true)
    val extraProjects = mutableListOf<RuntimeWorkspace>()

    fun setBusy(ids: Set<String>) {
        busy.value = ids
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
            cwd = "/bots/workspace-$name",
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
        if (id == HOME_ID) {
            home = home.copy(avatar = avatar, intro = intro)
            return
        }
        val idx = extraProjects.indexOfFirst { it.id == id }
        if (idx >= 0) extraProjects[idx] = extraProjects[idx].copy(avatar = avatar, intro = intro)
    }

    override suspend fun updateWorkspaceSuperEnabled(id: String, enabled: Boolean) {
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
    }

    override suspend fun openBotSession(botId: String): OpenedSession {
        val normalized = botId.ifBlank { HOME_ID }
        val ws = workspaces().firstOrNull { it.id == normalized }
        val sessionId = AgentRuntime.botSessionId(normalized)
        val cwd = ws?.cwd ?: "/bots/$normalized"
        openCalls += normalized
        return OpenedSession(
            sessionId = sessionId,
            filePath = "$cwd/active.jsonl",
            cwd = cwd,
            botId = normalized,
        )
    }

    override suspend fun archiveAndResetBot(botId: String): OpenedSession {
        val normalized = botId.ifBlank { HOME_ID }
        resetCalls += normalized
        val sessionId = AgentRuntime.botSessionId(normalized)
        val list = archives.getOrPut(normalized) { mutableListOf() }
        val archiveId = "arch-${list.size + 1}"
        val ws = workspaces().firstOrNull { it.id == normalized }
        val cwd = ws?.cwd ?: "/bots/$normalized"
        list += ArchivedSessionSummary(
            archiveId = archiveId,
            botId = normalized,
            archivedAt = System.currentTimeMillis(),
            filePath = "$cwd/archive/$archiveId.jsonl",
            messageCount = histories[sessionId].orEmpty().size,
            preview = histories[sessionId].orEmpty().firstOrNull()?.text.orEmpty(),
        )
        histories = histories + (sessionId to emptyList())
        return OpenedSession(
            sessionId = sessionId,
            filePath = "$cwd/active.jsonl",
            cwd = cwd,
            botId = normalized,
        )
    }

    override suspend fun rewindBotSession(botId: String, beforeUserTurnIndex: Int) {
        rewindCalls += botId to beforeUserTurnIndex
    }

    override suspend fun dispatchToBot(
        botId: String,
        dispatchId: String,
        text: String,
        images: List<ImagePart>,
        source: io.github.sadami3066.sora.runtime.TurnSource,
        frontOfQueue: Boolean,
    ): DispatchAccepted {
        val sessionId = AgentRuntime.botSessionId(botId)
        sent += text
        sentImages += images
        return DispatchAccepted(dispatchId = dispatchId, botId = botId, sessionId = sessionId, runId = runId, queued = false)
    }

    override fun botSessionId(botId: String): String = AgentRuntime.botSessionId(botId.ifBlank { HOME_ID })

    override fun botIdForSession(sessionId: String): String? = AgentRuntime.parseBotSessionId(sessionId)

    override suspend fun archivedBotSessions(botId: String): List<ArchivedSessionSummary> =
        archives[botId].orEmpty()

    override suspend fun readArchivedHistory(botId: String, archiveId: String): List<AssistantMessage> =
        archivedHistories["$botId:$archiveId"] ?: archivedHistories[archiveId].orEmpty()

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

    override fun stopBot(botId: String, cancelQueuedDispatches: Boolean): List<String> =
        stop(AgentRuntime.botSessionId(botId))

    var historyDelay: Long = 0

    override suspend fun history(sessionId: String): List<AssistantMessage> {
        historyCalls[sessionId] = (historyCalls[sessionId] ?: 0) + 1
        if (historyDelay > 0) delay(historyDelay)
        return histories[sessionId].orEmpty()
    }

    override suspend fun usage(sessionId: String): SessionUsage? = usages[sessionId]

    override suspend fun deliverReminder(sessionId: String, text: String, reminder: String?) {
        delivered += Triple(sessionId, text, reminder)
    }

    override suspend fun deliverReminderForBot(botId: String, text: String, reminder: String?) {
        delivered += Triple(AgentRuntime.botSessionId(botId), text, reminder)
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

    override suspend fun currentConfig(): ModelConfig = ModelConfig()

    suspend fun emitFor(sessionId: String, event: RuntimeEvent) {
        flow.emit(SessionRuntimeEvent(sessionId, event))
    }
}
