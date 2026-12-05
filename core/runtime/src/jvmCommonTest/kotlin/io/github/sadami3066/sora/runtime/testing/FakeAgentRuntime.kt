package io.github.sadami3066.sora.runtime.testing

import io.github.sadami3066.sora.runtime.ActiveRunSnapshot
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ArchivedSessionSummary
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.BotDispatchTurnResult
import io.github.sadami3066.sora.runtime.CompactionOutcome
import io.github.sadami3066.sora.runtime.DispatchAccepted
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.InterruptedRun
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.OpenedSession
import io.github.sadami3066.sora.runtime.PluginTurnResult
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.runtime.SessionRuntimeEvent
import io.github.sadami3066.sora.runtime.SessionUsage
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.TurnSource
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

data class DeliveryRecord(
    val sessionId: String,
    val text: String,
    val reminder: String?,
    val botId: String? = null,
)

data class DispatchRecord(
    val botId: String,
    val dispatchId: String,
    val text: String,
    val images: List<ImagePart>,
)

class FakeAgentRuntime : AgentRuntime {
    override val events = MutableSharedFlow<SessionRuntimeEvent>(extraBufferCapacity = 64)
    override val dispatchResults = MutableSharedFlow<BotDispatchTurnResult>(extraBufferCapacity = 64)
    override val busySessionIds = MutableStateFlow<Set<String>>(emptySet())
    override val activeRuns = MutableStateFlow<Map<String, ActiveRunSnapshot>>(emptyMap())
    override val interruptedRuns = MutableStateFlow<List<InterruptedRun>>(emptyList())

    val deliveries = mutableListOf<DeliveryRecord>()
    val dispatches = mutableListOf<DispatchRecord>()
    val steered = mutableListOf<Pair<String, String>>()
    val stoppedBots = mutableListOf<Pair<String, Boolean>>()
    val openedBots = mutableListOf<String>()
    var openFailure: Exception? = null
    var deliveryFailure: Exception? = null
    var histories: Map<String, List<AssistantMessage>> = emptyMap()
    var workspaceList: MutableList<RuntimeWorkspace> = mutableListOf()
    var archivedSummaries: Map<String, List<ArchivedSessionSummary>> = emptyMap()
    var archivedHistories: Map<Pair<String, String>, List<AssistantMessage>> = emptyMap()
    var usageResult: SessionUsage? = null
    var compactionOutcome: CompactionOutcome = CompactionOutcome.Unavailable
    var dispatchHandler: (suspend (botId: String, dispatchId: String, text: String, images: List<ImagePart>) -> DispatchAccepted)? = null

    private val botToSession = ConcurrentHashMap<String, String>()
    private val sessionToBot = ConcurrentHashMap<String, String>()

    fun bindBotSession(botId: String, sessionId: String) {
        botToSession[botId] = sessionId
        sessionToBot[sessionId] = botId
    }

    fun setBusy(ids: Set<String>) {
        busySessionIds.value = ids
    }

    override suspend fun dismissInterruptedRun(sessionId: String) = Unit

    override suspend fun start() = Unit

    override suspend fun ensureStarted() = Unit

    override suspend fun workspaces(): List<RuntimeWorkspace> = workspaceList.toList()

    override suspend fun createWorkspace(
        name: String,
        avatar: String?,
        intro: String?,
    ): RuntimeWorkspace {
        val created = RuntimeWorkspace(
            id = "bot-${workspaceList.size + 1}",
            name = name,
            cwd = "/tmp/${name.lowercase()}",
            avatar = avatar,
            intro = intro,
            enabledInSuper = true,
        )
        workspaceList += created
        return created
    }

    override suspend fun renameWorkspace(id: String, name: String) {
        val idx = workspaceList.indexOfFirst { it.id == id }
        if (idx >= 0) workspaceList[idx] = workspaceList[idx].copy(name = name)
    }

    override suspend fun updateWorkspaceProfile(id: String, avatar: String?, intro: String?) {
        val idx = workspaceList.indexOfFirst { it.id == id }
        if (idx >= 0) workspaceList[idx] = workspaceList[idx].copy(avatar = avatar, intro = intro)
    }

    override suspend fun updateWorkspaceSuperEnabled(id: String, enabled: Boolean) {
        val idx = workspaceList.indexOfFirst { it.id == id }
        if (idx >= 0) workspaceList[idx] = workspaceList[idx].copy(enabledInSuper = enabled)
    }

    override suspend fun deleteWorkspace(id: String) {
        workspaceList.removeAll { it.id == id }
    }

    override suspend fun openBotSession(botId: String): OpenedSession {
        openFailure?.let { throw it }
        openedBots += botId
        val sessionId = botToSession.getOrPut(botId) { AgentRuntime.botSessionId(botId) }
        sessionToBot[sessionId] = botId
        val cwd = workspaceList.firstOrNull { it.id == botId }?.cwd ?: "/tmp/$botId/workspace"
        return OpenedSession(
            sessionId = sessionId,
            filePath = "/tmp/$botId/session.jsonl",
            cwd = cwd,
            botId = botId,
        )
    }

    override suspend fun archiveAndResetBot(botId: String): OpenedSession {
        val nextSessionId = "${AgentRuntime.botSessionId(botId)}#${System.nanoTime()}"
        bindBotSession(botId, nextSessionId)
        val cwd = workspaceList.firstOrNull { it.id == botId }?.cwd ?: "/tmp/$botId/workspace"
        return OpenedSession(
            sessionId = nextSessionId,
            filePath = "/tmp/$botId/session.jsonl",
            cwd = cwd,
            botId = botId,
        )
    }

    override suspend fun rewindBotSession(botId: String, beforeUserTurnIndex: Int) = Unit

    val promotedDispatches = mutableListOf<Pair<String, String>>()

    override suspend fun dispatchToBot(
        botId: String,
        dispatchId: String,
        text: String,
        images: List<ImagePart>,
        source: TurnSource,
        frontOfQueue: Boolean,
    ): DispatchAccepted {
        dispatches += DispatchRecord(botId, dispatchId, text, images)
        dispatchHandler?.let { return it(botId, dispatchId, text, images) }
        val opened = openBotSession(botId)
        return DispatchAccepted(
            dispatchId = dispatchId,
            botId = botId,
            sessionId = opened.sessionId,
            runId = "run-$dispatchId",
            queued = opened.sessionId in busySessionIds.value,
        )
    }

    override fun promoteQueuedDispatch(botId: String, dispatchId: String): Boolean {
        promotedDispatches += botId to dispatchId
        return true
    }

    override fun botSessionId(botId: String): String? = botToSession[botId]

    override fun botIdForSession(sessionId: String): String? =
        sessionToBot[sessionId] ?: AgentRuntime.parseBotSessionId(sessionId)

    override suspend fun archivedBotSessions(botId: String): List<ArchivedSessionSummary> =
        archivedSummaries[botId].orEmpty()

    override suspend fun readArchivedHistory(botId: String, archiveId: String): List<AssistantMessage> =
        archivedHistories[botId to archiveId].orEmpty()

    override suspend fun closeSession(sessionId: String) = Unit

    override suspend fun reloadSession(sessionId: String): String = sessionId

    override suspend fun send(sessionId: String, text: String, images: List<ImagePart>) = Unit

    override suspend fun steer(sessionId: String, text: String, images: List<ImagePart>) {
        steered += sessionId to text
    }

    override suspend fun followUp(sessionId: String, text: String, images: List<ImagePart>) = Unit

    override fun queuedInputs(sessionId: String): List<QueuedInput> = emptyList()

    override fun clearQueuedInputs(sessionId: String): List<String> = emptyList()

    override fun removeQueuedInput(
        sessionId: String,
        kind: InputQueueKind,
        text: String,
    ): Boolean = kind in InputQueueKind.entries && text.isNotEmpty()

    override suspend fun retryLastTurn(sessionId: String) = Unit

    override suspend fun deliverReminder(sessionId: String, text: String, reminder: String?) {
        deliveryFailure?.let { throw it }
        deliveries += DeliveryRecord(sessionId, text, reminder, botIdForSession(sessionId))
    }

    override suspend fun deliverReminderForBot(botId: String, text: String, reminder: String?) {
        deliveryFailure?.let { throw it }
        openFailure?.let { throw it }
        val opened = openBotSession(botId)
        deliveries += DeliveryRecord(opened.sessionId, text, reminder, botId)
    }

    override suspend fun deliverPluginTurn(
        sessionId: String,
        text: String,
        followUp: Boolean,
    ): PluginTurnResult {
        deliveryFailure?.let { throw it }
        deliveries += DeliveryRecord(sessionId, text, null, botIdForSession(sessionId))
        return PluginTurnResult.Started("run")
    }

    override suspend fun activeRunId(sessionId: String): String? = activeRuns.value[sessionId]?.runId

    override fun stop(sessionId: String): List<String> = emptyList()

    override fun stopBot(botId: String, cancelQueuedDispatches: Boolean): List<String> {
        stoppedBots += botId to cancelQueuedDispatches
        return emptyList()
    }

    override suspend fun history(sessionId: String): List<AssistantMessage> = histories[sessionId].orEmpty()

    override suspend fun sessionModel(sessionId: String): SessionModelSnapshot? = null

    override suspend fun setSessionModel(
        sessionId: String,
        providerId: String,
        modelId: String,
        thinkingLevel: ThinkingLevel,
    ) = Unit

    override suspend fun setSessionThinkingLevel(sessionId: String, thinkingLevel: ThinkingLevel) = Unit

    override suspend fun currentConfig(): ModelConfig = ModelConfig()

    override suspend fun usage(sessionId: String): SessionUsage? = usageResult

    override suspend fun compact(sessionId: String): CompactionOutcome = compactionOutcome
}
