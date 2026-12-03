package io.github.sadami3066.sora.floating

import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.SessionRuntimeEvent
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.conversation.ActiveRunView
import io.github.sadami3066.sora.data.ProcessDetail
import io.github.sadami3066.sora.service.NotificationCenter
import io.github.sadami3066.sora.ui.common.chat.displayToolName
import io.github.sadami3066.sora.ui.common.chat.parsePresentedItems
import io.github.sadami3066.sora.ui.common.chat.toolProgressLabel
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

internal const val FLOATING_TRACKING_TEXT_THROTTLE_MS = 200L
internal const val FLOATING_TRACKED_TEXT_LIMIT = 4096

class FloatingFeed(
    private val runtime: ConversationQueries,
    private val activeRuns: StateFlow<Map<String, ActiveRunView>>,
    private val pendingQuestions: StateFlow<List<PendingQuestion>>,
    private val scope: CoroutineScope,
    private val isForeground: () -> Boolean = { false },
    private val events: kotlinx.coroutines.flow.SharedFlow<SessionRuntimeEvent> = runtime.events,
    private val processDetail: () -> ProcessDetail = { ProcessDetail.DETAILED },
) {
    private val mutableState = MutableStateFlow(
        FloatingFeedState(lastEventAt = System.currentTimeMillis()),
    )
    val state: StateFlow<FloatingFeedState> = mutableState.asStateFlow()

    private val jobs = mutableListOf<Job>()
    private val detailedToolLabels = ConcurrentHashMap<String, Pair<String, String>>()
    private val textStream = TrackedStream { sessionId, text ->
        dispatch(FloatingFeedEvent.TrackingText(sessionId, text))
    }
    private val reasoningStream = TrackedStream { sessionId, text ->
        dispatch(FloatingFeedEvent.TrackingReasoning(sessionId, text))
    }

    fun start() {
        if (jobs.isNotEmpty()) return
        jobs += scope.launch {
            activeRuns.collect { runs ->
                dispatch(FloatingFeedEvent.RunsChanged(runs.values.map(ActiveRunView::toFloatingRun)))
            }
        }
        jobs += scope.launch {
            pendingQuestions.collect { questions ->
                dispatch(FloatingFeedEvent.QuestionsChanged(questions))
            }
        }
        jobs += scope.launch {
            events.collect(::onRuntimeEvent)
        }
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        textStream.stop()
        reasoningStream.stop()
    }

    fun dismissCard(key: String) {
        dispatch(FloatingFeedEvent.DismissCard(key))
    }

    fun removeCompleted(key: String) {
        dispatch(FloatingFeedEvent.RemoveCompleted(key))
    }

    fun subscribe(sessionId: String) {
        dispatch(FloatingFeedEvent.Subscribe(sessionId))
    }

    private suspend fun onRuntimeEvent(event: SessionRuntimeEvent) {
        val sessionId = event.sessionId.takeIf { it.isNotBlank() } ?: return
        when (val runtimeEvent = event.event) {
            is RuntimeEvent.RunStarted -> {
                detailedToolLabels.remove(sessionId)
                resetTrackedText(sessionId)
            }

            is RuntimeEvent.UserInputAdmitted -> {
                detailedToolLabels.remove(sessionId)
                resetTrackedText(sessionId)
            }

            is RuntimeEvent.ActivityChanged -> {
                val resolved = when (val activity = runtimeEvent.activity) {
                    is RuntimeActivity.RunningTool -> {
                        val remembered = detailedToolLabels[sessionId]
                        if (
                            remembered != null &&
                            (activity.name == remembered.first || activity.name.startsWith("${remembered.first}: "))
                        ) {
                            RuntimeActivity.RunningTool(remembered.second)
                        } else {
                            val toolToken = activity.name.substringBefore(": ")
                            val label = if (processDetail() == ProcessDetail.DETAILED && activity.name.contains(": ")) {
                                val hint = activity.name.substringAfter(": ").trim()
                                val formattedTool = displayToolName(toolToken)
                                if (hint.isEmpty()) formattedTool else "$formattedTool $hint"
                            } else {
                                displayToolName(toolToken)
                            }
                            RuntimeActivity.RunningTool(label)
                        }
                    }

                    else -> {
                        detailedToolLabels.remove(sessionId)
                        activity
                    }
                }
                trackActivity(sessionId, resolved)
            }

            is RuntimeEvent.ToolCallStarted -> {
                val label = displayToolName(runtimeEvent.name)
                detailedToolLabels[sessionId] = runtimeEvent.name to label
                trackActivity(sessionId, RuntimeActivity.RunningTool(label))
                trackTool(sessionId, label)
            }

            is RuntimeEvent.ToolStarted -> {
                val label = if (processDetail() == ProcessDetail.DETAILED) {
                    toolProgressLabel(runtimeEvent.name, runtimeEvent.rawArguments, runtimeEvent.arguments)
                } else {
                    displayToolName(runtimeEvent.name)
                }
                detailedToolLabels[sessionId] = runtimeEvent.name to label
                trackActivity(sessionId, RuntimeActivity.RunningTool(label))
                trackTool(sessionId, label)
            }

            is RuntimeEvent.ReasoningDelta -> appendTrackedReasoning(sessionId, runtimeEvent.text)

            is RuntimeEvent.TextDelta -> appendTrackedText(sessionId, runtimeEvent.text)

            is RuntimeEvent.ToolFinished -> {
                if (runtimeEvent.isError || runtimeEvent.name != "present") return
                val items = parsePresentedItems(runtimeEvent.result) ?: return
                dispatch(FloatingFeedEvent.Delivered(sessionId = sessionId, items = items))
            }

            is RuntimeEvent.RunFinished -> {
                detailedToolLabels.remove(sessionId)
                dispatch(
                    FloatingFeedEvent.Completed(
                        sessionId = sessionId,
                        title = resolveTitle(sessionId),
                        status = runtimeEvent.status,
                        text = runtimeEvent.text,
                        error = null,
                        whileForeground = isForeground(),
                    ),
                )
            }

            is RuntimeEvent.RunFailed -> {
                detailedToolLabels.remove(sessionId)
                dispatch(
                    FloatingFeedEvent.Completed(
                        sessionId = sessionId,
                        title = resolveTitle(sessionId),
                        status = RunStatus.FAILED,
                        text = "",
                        error = runtimeEvent.message,
                        whileForeground = isForeground(),
                    ),
                )
            }

            else -> Unit
        }
    }

    private suspend fun resolveTitle(sessionId: String): String {
        mutableState.value.sessionTitles[sessionId]?.takeIf { it.isNotBlank() }?.let { return it }
        activeRuns.value[sessionId]?.title?.takeIf { it.isNotBlank() }?.let { return it }
        if (sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID) return NotificationCenter.SUPER_DISPLAY_TITLE
        val botId = runtime.botIdForSession(sessionId)
            ?: AgentRuntime.parseBotSessionId(sessionId)
            ?: SuperRuntime.parseCanonicalBotRef(sessionId)?.second
            ?: return ""
        return runCatching { runtime.workspaces() }.getOrNull()
            ?.firstOrNull { it.id == botId }
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?: ""
    }

    private fun trackActivity(sessionId: String, activity: RuntimeActivity?) {
        if (mutableState.value.subscription?.sessionId != sessionId) return
        dispatch(FloatingFeedEvent.TrackingActivity(sessionId, activity))
    }

    private fun trackTool(sessionId: String, tool: String) {
        if (mutableState.value.subscription?.sessionId != sessionId) return
        dispatch(FloatingFeedEvent.TrackingTool(sessionId, tool))
    }

    private fun appendTrackedText(sessionId: String, delta: String) {
        if (mutableState.value.subscription?.sessionId != sessionId) return
        textStream.append(sessionId, delta)
    }

    private fun appendTrackedReasoning(sessionId: String, delta: String) {
        if (mutableState.value.subscription?.sessionId != sessionId) return
        reasoningStream.append(sessionId, delta)
    }

    private fun resetTrackedText(sessionId: String) {
        detailedToolLabels.remove(sessionId)
        if (mutableState.value.subscription?.sessionId != sessionId) return
        textStream.reset(sessionId)
        reasoningStream.reset(sessionId)
        dispatch(FloatingFeedEvent.TrackingReset(sessionId))
    }

    private fun dispatch(event: FloatingFeedEvent) {
        val next = mutableState.updateAndGet { current ->
            reduceFloatingFeed(current, event, System.currentTimeMillis())
        }
        val subscriptionId = next.subscription?.sessionId
        textStream.select(subscriptionId)
        reasoningStream.select(subscriptionId)
    }

    private inner class TrackedStream(
        private val emit: (sessionId: String, text: String) -> Unit,
    ) {
        private val lock = Any()
        private var sessionId: String? = null
        private var buffer = ""
        private var job: Job? = null

        fun append(sessionId: String, delta: String) {
            synchronized(lock) {
                if (this.sessionId != sessionId) {
                    this.sessionId = sessionId
                    buffer = ""
                }
                buffer = (buffer + delta).takeLast(FLOATING_TRACKED_TEXT_LIMIT)
            }
            if (job?.isActive == true) return
            job = scope.launch {
                delay(FLOATING_TRACKING_TEXT_THROTTLE_MS)
                val active = mutableState.value.subscription?.sessionId ?: return@launch
                val text = synchronized(lock) {
                    if (this@TrackedStream.sessionId == active) buffer else null
                }
                if (!text.isNullOrEmpty()) emit(active, text)
            }
        }

        fun reset(sessionId: String) {
            synchronized(lock) {
                if (this.sessionId == sessionId) buffer = ""
            }
        }

        fun select(sessionId: String?) {
            synchronized(lock) {
                if (this.sessionId != sessionId) {
                    this.sessionId = sessionId
                    buffer = ""
                }
            }
        }

        fun stop() {
            job?.cancel()
            job = null
        }
    }
}

internal fun ActiveRunView.toFloatingRun(): FloatingRun = FloatingRun(
    sessionId = sessionId,
    title = title,
    activity = activity,
    startedAt = startedAt,
)
