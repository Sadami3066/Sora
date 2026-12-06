package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.agent.AgentMessage
import io.github.sadami3066.sora.sdk.agent.asAssistantMessage
import io.github.sadami3066.sora.sdk.agent.asLlmMessage
import io.github.sadami3066.sora.sdk.ai.BlockContent
import io.github.sadami3066.sora.sdk.ai.PlainTextContent
import io.github.sadami3066.sora.sdk.ai.StopReason
import io.github.sadami3066.sora.sdk.ai.TextContent
import io.github.sadami3066.sora.sdk.ai.UserMessage
import io.github.sadami3066.sora.sdk.coding.session.QueueBehavior
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private data class TurnStart(
    val handle: RuntimeHandle,
    val start: SessionCommandPlane.Start,
)

private data class PendingSoraDispatch(
    val botId: String,
    val dispatchId: String,
    val text: String,
    val images: List<ImagePart>,
    val source: TurnSource = TurnSource.SORA_DISPATCH,
)

private class ActiveDispatchCapture(
    val dispatchId: String,
    val botId: String,
    val runId: String,
    val source: TurnSource = TurnSource.SORA_DISPATCH,
) {
    private val lock = Any()
    private val artifacts = mutableListOf<DispatchedArtifactRef>()
    private val cards = mutableListOf<DispatchedCardRef>()

    fun addArtifacts(items: List<DispatchedArtifactRef>) {
        if (items.isEmpty()) return
        synchronized(lock) { artifacts += items }
    }

    fun addCard(card: DispatchedCardRef) {
        synchronized(lock) { cards += card }
    }

    fun snapshot(): Pair<List<DispatchedArtifactRef>, List<DispatchedCardRef>> =
        synchronized(lock) { artifacts.toList() to cards.toList() }
}

internal class RuntimeRuns(
    private val mutex: Mutex,
    private val handles: ConcurrentHashMap<String, RuntimeHandle>,
    private val commands: SessionCommandPlane,
    private val eventsBuffer: MutableSharedFlow<SessionRuntimeEvent>,
    private val dispatchResultsBuffer: MutableSharedFlow<BotDispatchTurnResult>,
    private val dispatchStartedBuffer: MutableSharedFlow<BotDispatchStarted>? = null,
    private val busyState: MutableStateFlow<Set<String>>,
    private val activeRunState: MutableStateFlow<Map<String, ActiveRunSnapshot>>,
    private val backgroundScope: CoroutineScope,
    private val runLedger: RunLedger,
    private val goalDriver: GoalDriver?,
    private val handleFor: suspend (String) -> RuntimeHandle,
    private val openBotSession: suspend (String) -> OpenedSession,
    private val botSessionId: (String) -> String?,
    private val botArtifactsDir: (String) -> File,
    private val selfDeviceIdProvider: () -> String = { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID },
    private val awaitSessionReady: suspend (String) -> Unit,
    private val isCurrentHandle: (String, RuntimeHandle) -> Boolean,
    private val sweepIdleHandles: suspend () -> Unit,
    private val reconfigureSession: suspend (String) -> Unit,
    private val pendingInputsStore: PendingInputsStore? = null,
    private val hasRunningWakeableJobs: (String) -> Boolean = { false },
    private val willAutoRetryFailure: (String, String?) -> Boolean = { _, _ -> false },
    private val clock: () -> Long = System::currentTimeMillis,
    private val ensureHandleModelConfigured: suspend (RuntimeHandle) -> Unit = {},
    private val updateBotPreview: (String, BotMessagePreview?) -> Unit = { _, _ -> },
    private val refreshBotPreviewFromDisk: (String) -> Unit = {},
    private val drainPendingGroupNotices: suspend (String) -> List<GroupLifecycleNotice> = { emptyList() },
    private val groupTurnLabelProvider: (String) -> String? = { null },
    private val peekPendingGroupNotices: (suspend (String) -> List<GroupLifecycleNotice>)? = null,
    private val ackPendingGroupNotices: (suspend (String, Int) -> Unit)? = null,
) {
    private val dispatchQueueLock = Any()
    private val pendingDispatches = ConcurrentHashMap<String, ArrayDeque<PendingSoraDispatch>>()
    private val activeDispatchBySession = ConcurrentHashMap<String, ActiveDispatchCapture>()

    suspend fun send(sessionId: String, text: String, images: List<ImagePart>) {
        val turn = beginTurn(sessionId, TurnSource.USER, promptPreview = text) ?: error("Agent session is busy")
        runTurn(turn.handle, turn.start.runId, text, images)
    }

    suspend fun steer(sessionId: String, text: String, images: List<ImagePart>) {
        submitQueuedInput(sessionId, InputQueueKind.STEER, text, images)
    }

    suspend fun followUp(sessionId: String, text: String, images: List<ImagePart>) {
        submitQueuedInput(sessionId, InputQueueKind.FOLLOW_UP, text, images)
    }

    suspend fun dispatchToBot(
        botId: String,
        dispatchId: String,
        text: String,
        images: List<ImagePart>,
        source: TurnSource = TurnSource.SORA_DISPATCH,
        frontOfQueue: Boolean = false,
    ): DispatchAccepted {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty() || images.isNotEmpty()) { "Dispatch message must not be empty" }
        val opened = openBotSession(botId)
        val turn = beginTurn(opened.sessionId, source, promptPreview = cleanText)
        if (turn != null) {
            launchDispatchTurn(turn.handle, turn.start.runId, botId, dispatchId, cleanText, images, source)
            return DispatchAccepted(
                dispatchId = dispatchId,
                botId = botId,
                sessionId = opened.sessionId,
                runId = turn.start.runId,
                queued = false,
            )
        }
        synchronized(dispatchQueueLock) {
            val queue = pendingDispatches.getOrPut(botId) { ArrayDeque() }
            val item = PendingSoraDispatch(botId, dispatchId, cleanText, images, source)
            if (frontOfQueue) queue.addFirst(item) else queue.addLast(item)
        }
        val retryTurn = beginTurn(opened.sessionId, source, promptPreview = cleanText)
        if (retryTurn != null) {
            val head = synchronized(dispatchQueueLock) {
                pendingDispatches[botId]?.removeFirstOrNull()
            }
            if (head != null) {
                if (head.source != source) {
                    commands.setTurnSource(opened.sessionId, retryTurn.start.runId, head.source)
                }
                launchDispatchTurn(
                    handle = retryTurn.handle,
                    runId = retryTurn.start.runId,
                    botId = head.botId,
                    dispatchId = head.dispatchId,
                    cleanText = head.text,
                    images = head.images,
                    source = head.source,
                )
                return DispatchAccepted(
                    dispatchId = dispatchId,
                    botId = botId,
                    sessionId = opened.sessionId,
                    runId = if (head.dispatchId == dispatchId) retryTurn.start.runId else null,
                    queued = head.dispatchId != dispatchId,
                )
            }
            release(retryTurn.handle, retryTurn.start.runId)
        }
        if (frontOfQueue && activeDispatchBySession[opened.sessionId]?.dispatchId != dispatchId) {
            stopBot(botId, cancelQueuedDispatches = false)
        }
        return DispatchAccepted(
            dispatchId = dispatchId,
            botId = botId,
            sessionId = opened.sessionId,
            runId = null,
            queued = true,
        )
    }

    private fun launchDispatchTurn(
        handle: RuntimeHandle,
        runId: String,
        botId: String,
        dispatchId: String,
        cleanText: String,
        images: List<ImagePart>,
        source: TurnSource = TurnSource.SORA_DISPATCH,
    ) {
        val sessionId = handle.session.sessionId
        activeDispatchBySession[sessionId] = ActiveDispatchCapture(dispatchId, botId, runId, source)
        dispatchStartedBuffer?.let { buffer ->
            val started = BotDispatchStarted(dispatchId, botId, sessionId, runId, source)
            if (!buffer.tryEmit(started)) {
                backgroundScope.launch { buffer.emit(started) }
            }
        }
        emit(
            handle,
            RuntimeEvent.TurnInjected(
                runId = runId,
                text = cleanText,
                reminder = null,
                source = source,
                dispatchId = if (source == TurnSource.GROUP) dispatchId else null,
            ),
        )
        val wirePrompt = when (source) {
            TurnSource.SORA_DISPATCH -> formatSoraWirePrompt(cleanText)
            TurnSource.GROUP -> formatGroupWirePrompt(cleanText, groupTurnLabelProvider(botId))
            else -> cleanText
        }
        backgroundScope.launch {
            runTurn(handle, runId, wirePrompt, images)
        }
    }

    fun recordDispatchToolFinished(
        handle: RuntimeHandle,
        runId: String,
        callId: String,
        toolName: String,
        rawArgsJson: String,
        resultText: String,
        isError: Boolean,
        details: JsonObject?,
    ) {
        if (isError) return
        val capture = activeDispatchBySession[handle.session.sessionId]?.takeIf { it.runId == runId } ?: return
        val nowMs = clock()
        val selfId = selfDeviceIdProvider().trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
        val botRef = SuperRuntime.canonicalBotRef(selfId, capture.botId)
        if (toolName == "present") {
            val artifacts = harvestPresentedArtifacts(
                botId = capture.botId,
                botRef = botRef,
                dispatchId = capture.dispatchId,
                rawOutput = resultText,
                nowMs = nowMs,
            )
            capture.addArtifacts(artifacts)
        } else {
            val card = harvestRichCard(
                botRef = botRef,
                callId = callId,
                toolName = toolName,
                rawArgsJson = rawArgsJson,
                rawText = resultText,
                details = details,
                nowMs = nowMs,
            )
            if (card != null) {
                capture.addCard(card)
            }
        }
    }

    fun queuedInputs(sessionId: String): List<QueuedInput> {
        val snapshot = handles[sessionId]?.pending?.snapshot()
            ?: pendingInputsStore?.get(sessionId)
            ?: return emptyList()
        return snapshot.steering.map { QueuedInput(InputQueueKind.STEER, it) } +
            snapshot.followUp.map { QueuedInput(InputQueueKind.FOLLOW_UP, it) }
    }

    fun clearQueuedInputs(sessionId: String): List<String> {
        val handle = handles[sessionId]
        if (handle != null) return clearQueuedInputs(handle)
        val restored = pendingInputsStore?.consume(sessionId) ?: return emptyList()
        return restored.steering + restored.followUp
    }

    fun removeQueuedInput(sessionId: String, kind: InputQueueKind, text: String): Boolean {
        val handle = handles[sessionId]
        if (handle == null) {
            val restored = pendingInputsStore?.get(sessionId) ?: return false
            val nextSteering = if (kind == InputQueueKind.STEER) restored.steering.filterNot { it == text } else restored.steering
            val nextFollowUp = if (kind == InputQueueKind.FOLLOW_UP) restored.followUp.filterNot { it == text } else restored.followUp
            val changed = nextSteering.size != restored.steering.size || nextFollowUp.size != restored.followUp.size
            if (changed) pendingInputsStore.save(sessionId, PendingInputs.Snapshot(nextSteering, nextFollowUp))
            return changed
        }
        val behavior = when (kind) {
            InputQueueKind.STEER -> QueueBehavior.Steer
            InputQueueKind.FOLLOW_UP -> QueueBehavior.FollowUp
        }
        val removed = runCatching { handle.session.removeQueuedInput(text, behavior) }.getOrDefault(false)
        val discarded = handle.pending.discard(kind, text)
        if (removed || discarded) emitQueueChanged(handle, handle.state.runId.orEmpty())
        return removed || discarded
    }

    fun liveRunSnapshot(sessionId: String): ActiveRunSnapshot? {
        val handle = handles[sessionId] ?: return null
        val snapshot = commands.snapshot(sessionId) ?: return null
        val runId = snapshot.runId ?: return null
        return handle.snapshotLiveRun(runId, snapshot.runStartedAt)
    }

    fun recordRunProgress(handle: RuntimeHandle, runId: String, phase: String, toolName: String?) {
        if (runId.isBlank()) return
        backgroundScope.launch {
            runCatching { runLedger.updateProgress(runId, phase, toolName) }
        }
    }

    suspend fun resumeInterruptedRun(sessionId: String): Boolean {
        val interrupted = runLedger.interruptedRuns.value.lastOrNull { it.sessionId == sessionId }
        val restoredQueue = pendingInputsStore?.consume(sessionId)
        if (interrupted == null && restoredQueue == null) return false
        runLedger.dismiss(sessionId)
        val prompt = buildInterruptedResumePrompt(interrupted, restoredQueue)
        send(sessionId, prompt, emptyList())
        return true
    }

    suspend fun resumeArmedGoal(sessionId: String): Boolean {
        val driver = goalDriver ?: return false
        val handle = runCatching { handleFor(sessionId) }.getOrNull() ?: return false
        val round = driver.nextRound(sessionId, TurnSource.GOAL, succeeded = true) ?: return false
        val start = commands.begin(sessionId, TurnSource.GOAL) ?: return false
        afterBegin(handle, TurnSource.GOAL, promptPreview = round.objective)
        val committed = try {
            driver.commitRound(sessionId, round.goalId, round.revision)
        } catch (cancelled: CancellationException) {
            release(handle, start.runId)
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (committed == null || handle.state.stopRequested) {
            release(handle, start.runId)
            return false
        }
        emit(
            handle,
            BackgroundTurnStarted(
                start.runId,
                TurnNotice.GoalRound(committed.round, committed.maxRounds, committed.objective),
            ),
        )
        runTurn(handle, start.runId, committed.prompt)
        return true
    }

    suspend fun resumeGoalAndRun(sessionId: String, extraRounds: Int? = null): GoalView? {
        val driver = goalDriver ?: return null
        val view = driver.resumeGoal(sessionId, extraRounds) ?: return null
        val isBusy = commands.snapshot(sessionId)?.busy == true
        if (!isBusy) {
            backgroundScope.launch {
                runCatching { resumeArmedGoal(sessionId) }
                    .onFailure { logWarn(TAG, "resumeGoalAndRun launch failed session=$sessionId", it) }
            }
        }
        return view
    }

    suspend fun retryLastTurn(sessionId: String) {
        val turn = beginTurn(sessionId, TurnSource.RETRY) ?: error("Agent session is busy")
        val handle = turn.handle
        val start = turn.start
        if (!handle.session.canRetryLastAssistant()) {
            release(handle, start.runId)
            error("Nothing to retry")
        }
        try {
            runCatching { ensureHandleModelConfigured(handle) }
            publishCapabilityChanges(handle, start.runId)
            emit(handle, RuntimeEvent.RunStarted(start.runId, System.currentTimeMillis()))
            emitActivity(handle, start.runId, RuntimeActivity.Thinking)
            logInfo(TAG, "retry session=${handle.session.sessionId} run=${start.runId}")
            handle.session.retryLastAssistant()
            if (!handle.state.stopRequested) {
                val (status, errorMessage) = if (handle.state.terminalEmitted) {
                    (handle.lastTerminalStatus ?: RunStatus.FAILED) to handle.lastTerminalError
                } else {
                    finishRun(handle, start.runId)
                }
                maybeContinueGoal(handle, status, errorMessage)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!handle.state.stopRequested) {
                emitTerminal(
                    handle = handle,
                    runId = start.runId,
                    text = handle.session.lastAssistantText().orEmpty(),
                    status = RunStatus.FAILED,
                    message = error.message,
                )
                maybeContinueGoal(handle, RunStatus.FAILED, error.message)
            }
        } finally {
            release(handle, start.runId)
        }
    }

    suspend fun deliverReminder(sessionId: String, text: String, reminder: String?) {
        val (handle, delivery) = deliverCurrentCommand(sessionId, TurnSource.REMINDER)
            ?: error("Agent session is busy")
        when (delivery) {
            is SessionCommandPlane.Delivery.Started -> {
                val start = delivery.start
                afterBegin(handle, TurnSource.REMINDER)
                emit(
                    handle,
                    RuntimeEvent.TurnInjected(start.runId, text, reminder, TurnSource.REMINDER),
                )
                emitListChanged()
                backgroundScope.launch { runTurn(handle, start.runId, text) }
            }

            is SessionCommandPlane.Delivery.Injected -> {
                handle.touch()
                emit(
                    handle,
                    RuntimeEvent.TurnInjected(delivery.runId, text, reminder, TurnSource.REMINDER),
                )
                handle.session.prompt(text, behavior = QueueBehavior.FollowUp)
                emitListChanged()
            }
        }
    }

    suspend fun deliverReminderForBot(botId: String, text: String, reminder: String?) {
        val opened = openBotSession(botId)
        deliverReminder(opened.sessionId, text, reminder)
    }

    suspend fun deliverPluginTurn(sessionId: String, text: String, followUp: Boolean = false): PluginTurnResult {
        val (handle, delivery) = deliverCurrentCommand(sessionId, TurnSource.PLUGIN)
            ?: error("Agent session is busy")
        return when (delivery) {
            is SessionCommandPlane.Delivery.Started -> {
                val start = delivery.start
                afterBegin(handle, TurnSource.PLUGIN)
                emit(
                    handle,
                    RuntimeEvent.TurnInjected(start.runId, text, null, TurnSource.PLUGIN),
                )
                emitListChanged()
                backgroundScope.launch { runTurn(handle, start.runId, text) }
                PluginTurnResult.Started(start.runId)
            }

            is SessionCommandPlane.Delivery.Injected -> {
                handle.touch()
                emit(
                    handle,
                    RuntimeEvent.TurnInjected(delivery.runId, text, null, TurnSource.PLUGIN),
                )
                handle.session.prompt(text, behavior = if (followUp) QueueBehavior.FollowUp else QueueBehavior.Steer)
                emitListChanged()
                PluginTurnResult.Queued(delivery.runId)
            }
        }
    }

    suspend fun deliverBackgroundTurn(
        sessionId: String,
        notice: TurnNotice?,
        prompt: String,
        source: TurnSource,
    ) {
        val started = try {
            deliverCurrentCommand(sessionId, source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return
        val (handle, delivery) = started
        when (delivery) {
            is SessionCommandPlane.Delivery.Started -> {
                val start = delivery.start
                afterBegin(handle, source)
                emit(handle, BackgroundTurnStarted(start.runId, notice))
                backgroundScope.launch { runTurn(handle, start.runId, prompt) }
            }

            is SessionCommandPlane.Delivery.Injected -> {
                handle.touch()
                if (notice != null) emit(handle, NoticeEvent(delivery.runId, notice))
                handle.session.prompt(prompt, behavior = QueueBehavior.FollowUp)
            }
        }
    }

    fun activeRunId(sessionId: String): String? = activeRunState.value[sessionId]?.runId

    fun activeTurnSource(sessionId: String): TurnSource? =
        if (activeRunState.value[sessionId] == null) null else commands.snapshot(sessionId)?.turnSource

    fun stop(sessionId: String): List<String> {
        val handle = handles[sessionId]
        val droppedInputs = if (handle != null) clearQueuedInputs(handle) else emptyList()
        if (handle != null) {
            handle.lastTerminalStatus = RunStatus.STOPPED
            handle.lastTerminalError = null
        }
        val stopped = if (handle != null) {
            commands.stop(sessionId) { stop ->
                val text = runCatching { handle.session.lastAssistantText().orEmpty() }.getOrDefault("")
                emit(
                    handle,
                    RuntimeEvent.RunFinished(
                        runId = stop.runId,
                        text = text,
                        status = RunStatus.STOPPED,
                        finishedAt = System.currentTimeMillis(),
                    ),
                )
            }
        } else {
            null
        }
        goalDriver?.let { driver -> backgroundScope.launch { driver.pauseOnStop(sessionId) } }
        if (stopped == null) return droppedInputs
        forgetRunRecord(stopped.runId)
        handle?.session?.abort()
        return droppedInputs
    }

    fun stopBot(botId: String, cancelQueuedDispatches: Boolean): List<String> {
        if (cancelQueuedDispatches) {
            val drained = synchronized(dispatchQueueLock) {
                pendingDispatches.remove(botId)?.toList().orEmpty()
            }
            val sessionId = botSessionId(botId).orEmpty()
            drained.forEach { queued ->
                val result = BotDispatchTurnResult(
                    dispatchId = queued.dispatchId,
                    botId = queued.botId,
                    sessionId = sessionId,
                    runId = "",
                    status = RunStatus.STOPPED,
                    summaryText = "",
                    finishedAt = clock(),
                    source = queued.source,
                )
                if (!dispatchResultsBuffer.tryEmit(result)) {
                    backgroundScope.launch { dispatchResultsBuffer.emit(result) }
                }
            }
        }
        val sessionId = botSessionId(botId) ?: return emptyList()
        return stop(sessionId)
    }

    fun cancelQueuedDispatch(botId: String, dispatchId: String): Boolean {
        val removed = synchronized(dispatchQueueLock) {
            val queue = pendingDispatches[botId] ?: return@synchronized null
            val idx = queue.indexOfFirst { it.dispatchId == dispatchId }
            if (idx < 0) {
                null
            } else {
                val item = queue.elementAt(idx)
                queue.remove(item)
                if (queue.isEmpty()) pendingDispatches.remove(botId)
                item
            }
        } ?: return false
        val sessionId = botSessionId(botId).orEmpty()
        val result = BotDispatchTurnResult(
            dispatchId = removed.dispatchId,
            botId = removed.botId,
            sessionId = sessionId,
            runId = "",
            status = RunStatus.STOPPED,
            summaryText = "",
            finishedAt = clock(),
            source = removed.source,
        )
        if (!dispatchResultsBuffer.tryEmit(result)) {
            backgroundScope.launch { dispatchResultsBuffer.emit(result) }
        }
        return true
    }

    fun promoteQueuedDispatch(botId: String, dispatchId: String): Boolean {
        val found = synchronized(dispatchQueueLock) {
            val queue = pendingDispatches[botId] ?: return@synchronized false
            val idx = queue.indexOfFirst { it.dispatchId == dispatchId }
            if (idx < 0) return@synchronized false
            if (idx > 0) {
                val item = queue.elementAt(idx)
                queue.remove(item)
                queue.addFirst(item)
            }
            true
        }
        val sessionId = botSessionId(botId)
        if (!found) {
            return sessionId != null && activeDispatchBySession[sessionId]?.dispatchId == dispatchId
        }
        if (sessionId != null && activeDispatchBySession[sessionId]?.dispatchId != dispatchId) {
            if (commands.snapshot(sessionId)?.busy == true) {
                stopBot(botId, cancelQueuedDispatches = false)
            } else {
                val next = synchronized(dispatchQueueLock) { pendingDispatches[botId]?.removeFirstOrNull() }
                if (next != null) {
                    launchNextQueuedDispatch(sessionId, next)
                }
            }
        }
        return true
    }

    suspend fun postPluginMessage(
        sessionId: String,
        customType: String,
        payloadJson: String,
        text: String,
        display: Boolean = true,
    ): Boolean {
        val handle = mutex.withLock { handles[sessionId] } ?: return false
        return runCatching {
            handle.session.appendCustomMessage(customType, payloadJson, text, display)
            emit(
                handle,
                RuntimeEvent.PluginCustomMessage(
                    runId = handle.state.runId.orEmpty(),
                    customType = customType,
                    payload = payloadJson,
                    text = text,
                    display = display,
                ),
            )
            true
        }.getOrDefault(false)
    }

    internal fun publishBusy() {
        busyState.value = commands.busySessionIds()
    }

    internal fun publishActiveRun(handle: RuntimeHandle) {
        val sessionId = handle.session.sessionId
        val snapshot = commands.snapshot(sessionId)
        activeRunState.update { current ->
            val runId = snapshot?.runId
            if (runId == null) {
                current - sessionId
            } else {
                current + (sessionId to handle.snapshotLiveRun(runId, snapshot.runStartedAt))
            }
        }
    }

    internal fun clearActiveRun(sessionId: String) {
        activeRunState.update { it - sessionId }
    }

    private suspend fun submitQueuedInput(
        sessionId: String,
        kind: InputQueueKind,
        text: String,
        images: List<ImagePart>,
    ) {
        var spin = 0
        while (true) {
            val turn = beginTurn(sessionId, TurnSource.USER, promptPreview = text)
            if (turn != null) {
                runTurn(turn.handle, turn.start.runId, text, images)
                return
            }
            val handle = handleFor(sessionId)
            if (commands.snapshot(sessionId)?.busy != true || !handle.session.isBusy) {
                if (++spin <= 20) yield() else delay(5L)
                continue
            }
            handle.pending.enqueue(kind, text)
            emitQueueChanged(handle, handle.state.runId.orEmpty())
            try {
                if (commands.snapshot(sessionId)?.busy != true || !handle.session.isBusy) {
                    handle.pending.discard(kind, text)
                    emitQueueChanged(handle, handle.state.runId.orEmpty())
                    if (++spin <= 20) yield() else delay(5L)
                    continue
                }
                handle.session.prompt(text, images, kind.behavior())
                recordPromptPreview(handle.botId, text)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                handle.pending.discard(kind, text)
                emitQueueChanged(handle, handle.state.runId.orEmpty())
                if (commands.snapshot(sessionId)?.busy != true) {
                    if (++spin <= 20) yield() else delay(5L)
                    continue
                }
                throw error
            }
        }
    }

    private suspend fun deliverCurrentCommand(
        sessionId: String,
        source: TurnSource,
    ): Pair<RuntimeHandle, SessionCommandPlane.Delivery>? {
        while (true) {
            val handle = handleFor(sessionId)
            val delivery = commands.deliver(sessionId, source) { handle.session.isBusy }
            if (delivery == null) {
                if (commands.snapshot(sessionId)?.reconfiguring == true) {
                    awaitSessionReady(sessionId)
                    continue
                }
                return null
            }
            if (isCurrentHandle(sessionId, handle)) return handle to delivery
            if (delivery is SessionCommandPlane.Delivery.Started) {
                val stale = commands.finish(sessionId, delivery.start.runId)
                if (stale.reconfigure) {
                    backgroundScope.launch { runCatching { reconfigureSession(sessionId) } }
                }
            }
            awaitSessionReady(sessionId)
        }
    }

    private suspend fun beginTurn(
        sessionId: String,
        source: TurnSource,
        promptPreview: String? = null,
    ): TurnStart? {
        while (true) {
            val handle = handleFor(sessionId)
            val start = commands.begin(sessionId, source)
            if (start == null) {
                if (commands.snapshot(sessionId)?.reconfiguring == true) {
                    awaitSessionReady(sessionId)
                    continue
                }
                return null
            }
            if (!isCurrentHandle(sessionId, handle)) {
                val stale = commands.finish(sessionId, start.runId)
                if (stale.reconfigure) {
                    backgroundScope.launch { runCatching { reconfigureSession(sessionId) } }
                }
                awaitSessionReady(sessionId)
                continue
            }
            afterBegin(handle, source, promptPreview)
            return TurnStart(handle, start)
        }
    }

    private suspend fun afterBegin(
        handle: RuntimeHandle,
        source: TurnSource,
        promptPreview: String? = null,
    ) {
        handle.lastTerminalStatus = null
        handle.lastTerminalError = null
        handle.resetLiveStream()
        handle.touch()
        publishBusy()
        publishActiveRun(handle)
        recordRunStart(handle, source, promptPreview)
        if (!promptPreview.isNullOrBlank()) {
            recordPromptPreview(handle.botId, promptPreview)
        }
        goalDriver?.noteTurn(handle.session.sessionId, source)
    }

    private fun recordPromptPreview(botId: String?, rawText: String) {
        val id = botId?.takeIf { it.isNotBlank() } ?: return
        if (rawText.trimStart().startsWith(SessionJsonlHistoryOps.BOT_UPDATE_PREFIX)) return
        val normalized = SessionJsonlHistoryOps.normalizePreviewText(rawText)
        if (normalized.isNotEmpty()) {
            updateBotPreview(id, BotMessagePreview(normalized, clock()))
        }
    }

    private suspend fun recordRunStart(
        handle: RuntimeHandle,
        source: TurnSource,
        promptPreview: String? = null,
    ) {
        val sessionId = handle.session.sessionId
        val snapshot = commands.snapshot(sessionId) ?: return
        val runId = snapshot.runId ?: return
        try {
            runLedger.begin(sessionId, runId, snapshot.runStartedAt, source, promptPreview)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "run ledger begin failed session=$sessionId", error)
        }
    }

    private fun forgetRunRecord(runId: String) {
        backgroundScope.launch {
            try {
                runLedger.clear(runId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logWarn(TAG, "run ledger clear failed run=$runId", error)
            }
        }
    }

    private suspend fun release(handle: RuntimeHandle, runId: String) {
        val sessionId = handle.session.sessionId
        val wasStopRequested = commands.snapshot(sessionId)?.stopRequested == true
        val terminalStatus = handle.lastTerminalStatus ?: if (wasStopRequested) RunStatus.STOPPED else RunStatus.DONE
        val terminalError = handle.lastTerminalError
        val summaryText = runCatching { handle.session.lastAssistantText().orEmpty() }.getOrDefault("")
        val capture = activeDispatchBySession[sessionId]?.takeIf { it.runId == runId }?.also {
            activeDispatchBySession.remove(sessionId, it)
        }

        val finish = commands.finish(sessionId, runId)
        if (!finish.released) return

        val droppedInputs = dropPendingInputs(handle, runId)
        if (droppedInputs.isNotEmpty()) {
            emit(handle, RuntimeEvent.QueuedInputsDropped(droppedInputs, runId))
        }
        handle.touch()
        publishBusy()
        publishActiveRun(handle)
        emitActivity(handle, runId, null)
        handle.botId?.let { botId ->
            val cleanSummary = SessionJsonlHistoryOps.normalizePreviewText(summaryText)
            if (cleanSummary.isNotEmpty()) {
                updateBotPreview(botId, BotMessagePreview(cleanSummary, clock()))
            } else {
                refreshBotPreviewFromDisk(botId)
            }
        }
        emit(handle, RuntimeEvent.SessionListChanged())
        try {
            runLedger.clear(runId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "run ledger clear failed run=$runId", error)
        }

        if (capture != null) {
            val (artifacts, cards) = capture.snapshot()
            val result = BotDispatchTurnResult(
                dispatchId = capture.dispatchId,
                botId = capture.botId,
                sessionId = sessionId,
                runId = runId,
                status = terminalStatus,
                summaryText = summaryText,
                errorMessage = terminalError,
                artifacts = artifacts,
                cards = cards,
                finishedAt = clock(),
                source = capture.source,
            )
            if (!dispatchResultsBuffer.tryEmit(result)) {
                backgroundScope.launch { dispatchResultsBuffer.emit(result) }
            }
        }

        val nextDispatch = if (handle.botId != null) {
            synchronized(dispatchQueueLock) {
                pendingDispatches[handle.botId]?.removeFirstOrNull()
            }
        } else {
            null
        }

        backgroundScope.launch { sweepIdleHandles() }
        if (finish.reconfigure) {
            backgroundScope.launch {
                runCatching { reconfigureSession(sessionId) }
                    .onFailure { logError(TAG, "deferred reconfigure failed session=$sessionId", it) }
            }
        }
        if (nextDispatch != null) {
            launchNextQueuedDispatch(sessionId, nextDispatch)
        }
    }

    private fun launchNextQueuedDispatch(sessionId: String, nextDispatch: PendingSoraDispatch) {
        backgroundScope.launch {
            runCatching {
                val turn = beginTurn(sessionId, nextDispatch.source, promptPreview = nextDispatch.text)
                if (turn != null) {
                    launchDispatchTurn(
                        handle = turn.handle,
                        runId = turn.start.runId,
                        botId = nextDispatch.botId,
                        dispatchId = nextDispatch.dispatchId,
                        cleanText = nextDispatch.text,
                        images = nextDispatch.images,
                        source = nextDispatch.source,
                    )
                } else {
                    synchronized(dispatchQueueLock) {
                        pendingDispatches.getOrPut(nextDispatch.botId) { ArrayDeque() }.addFirst(nextDispatch)
                    }
                }
            }.onFailure { err ->
                logWarn(TAG, "queued dispatch launch failed bot=${nextDispatch.botId}", err)
                dispatchResultsBuffer.tryEmit(
                    BotDispatchTurnResult(
                        dispatchId = nextDispatch.dispatchId,
                        botId = nextDispatch.botId,
                        sessionId = sessionId,
                        runId = "",
                        status = RunStatus.FAILED,
                        summaryText = "",
                        errorMessage = err.message ?: "Failed to launch queued dispatch",
                        finishedAt = clock(),
                        source = nextDispatch.source,
                    ),
                )
            }
        }
    }

    private suspend fun runTurn(
        handle: RuntimeHandle,
        runId: String,
        text: String,
        images: List<ImagePart> = emptyList(),
    ) {
        try {
            runCatching { ensureHandleModelConfigured(handle) }
            publishCapabilityChanges(handle, runId)
            publishPendingGroupLifecycleNotices(handle)
            val prompt = if (handle.state.turnSource == TurnSource.USER) text else ""
            emit(handle, RuntimeEvent.RunStarted(runId, System.currentTimeMillis(), prompt))
            emitActivity(handle, runId, RuntimeActivity.Thinking)
            logInfo(TAG, "run session=${handle.session.sessionId} run=$runId chars=${text.length}")
            handle.session.prompt(text, images)
            if (!handle.state.stopRequested) {
                val (status, errorMessage) = if (handle.state.terminalEmitted) {
                    (handle.lastTerminalStatus ?: RunStatus.FAILED) to handle.lastTerminalError
                } else {
                    finishRun(handle, runId)
                }
                maybeContinueGoal(handle, status, errorMessage)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!handle.state.stopRequested) {
                emitTerminal(
                    handle = handle,
                    runId = runId,
                    text = handle.session.lastAssistantText().orEmpty(),
                    status = RunStatus.FAILED,
                    message = error.message,
                )
                maybeContinueGoal(handle, RunStatus.FAILED, error.message)
            }
        } finally {
            release(handle, runId)
        }
    }

    private suspend fun publishCapabilityChanges(handle: RuntimeHandle, runId: String) {
        val session = handle.session
        val current = try {
            session.capabilitySnapshot()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "capability snapshot failed session=${session.sessionId}", error)
            return
        }
        val baseline = try {
            session.capabilityBaseline()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "capability baseline read failed session=${session.sessionId}", error)
            null
        }
        if (baseline == null) {
            writeCapabilityBaseline(handle, current)
            return
        }
        val delta = CapabilityNotices.diff(baseline, current) ?: return
        try {
            session.appendCustomMessage(
                CAPABILITIES_NOTICE_CUSTOM_TYPE,
                CapabilityNotices.encodeDelta(delta).toString(),
                CapabilityNotices.message(delta),
                display = true,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "capability notice append failed session=${session.sessionId}", error)
        }
        emit(handle, RuntimeEvent.CapabilitiesChanged(runId, delta))
        writeCapabilityBaseline(handle, current)
    }

    private suspend fun publishPendingGroupLifecycleNotices(handle: RuntimeHandle) {
        val botId = handle.botId?.takeIf { it.isNotBlank() } ?: return
        val peekFn = peekPendingGroupNotices
        val ackFn = ackPendingGroupNotices
        val notices = try {
            if (peekFn != null) peekFn(botId) else drainPendingGroupNotices(botId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "read group lifecycle notices failed bot=$botId", error)
            return
        }
        if (notices.isEmpty()) return
        val message = GroupLifecycleNotices.formatNoticeMessage(notices)
        if (message.isBlank()) {
            if (peekFn != null && ackFn != null) {
                runCatching { ackFn(botId, notices.size) }
            }
            return
        }
        try {
            handle.session.appendCustomMessage(
                GROUP_LIFECYCLE_NOTICE_CUSTOM_TYPE,
                GroupLifecycleNotices.encodeNotices(notices).toString(),
                message,
                display = false,
            )
            if (peekFn != null && ackFn != null) {
                runCatching { ackFn(botId, notices.size) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "group lifecycle notice append failed session=${handle.session.sessionId}", error)
        }
    }

    private suspend fun writeCapabilityBaseline(handle: RuntimeHandle, snapshot: CapabilitySnapshot) {
        try {
            handle.session.appendCustomEntry(
                CAPABILITIES_BASELINE_CUSTOM_TYPE,
                CapabilityNotices.encodeSnapshot(snapshot).toString(),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logWarn(TAG, "capability baseline append failed session=${handle.session.sessionId}", error)
        }
    }

    internal fun emit(handle: RuntimeHandle, event: RuntimeEvent) {
        val scoped = SessionRuntimeEvent(handle.session.sessionId, event)
        if (eventsBuffer.tryEmit(scoped)) return
        if (event is RuntimeEvent.TextDelta || event is RuntimeEvent.ReasoningDelta) {
            logWarn(TAG, "drop delta: event buffer full session=${scoped.sessionId} run=${event.runId}")
            return
        }
        logWarn(TAG, "event buffer full, deferring ${event::class.simpleName} session=${scoped.sessionId}")
        backgroundScope.launch { eventsBuffer.emit(scoped) }
    }

    internal fun emitActivity(handle: RuntimeHandle, runId: String, activity: RuntimeActivity?) {
        if (handle.activity == activity) return
        handle.activity = activity
        emit(handle, RuntimeEvent.ActivityChanged(runId, activity))
    }

    internal suspend fun emitListChanged() {
        eventsBuffer.emit(SessionRuntimeEvent("", RuntimeEvent.SessionListChanged()))
    }

    internal suspend fun emitSessionRemoved(sessionId: String) {
        eventsBuffer.emit(SessionRuntimeEvent(sessionId, RuntimeEvent.SessionRemoved()))
    }

    internal suspend fun emitBotReset(botId: String, newSessionId: String) {
        refreshBotPreviewFromDisk(botId)
        eventsBuffer.emit(SessionRuntimeEvent(newSessionId, RuntimeEvent.BotSessionReset(botId, newSessionId)))
    }

    internal suspend fun emitUsage(handle: RuntimeHandle, runId: String) {
        val current = handle.session.usage() ?: return
        emit(handle, UsageChanged(runId, current))
    }

    internal suspend fun emitTerminal(
        handle: RuntimeHandle,
        runId: String,
        text: String,
        status: RunStatus,
        message: String? = null,
    ) {
        if (!commands.claimTerminal(handle.session.sessionId, runId)) return
        handle.lastTerminalStatus = status
        handle.lastTerminalError = if (status == RunStatus.FAILED) message else null
        if (status == RunStatus.FAILED) {
            emit(handle, RuntimeEvent.RunFailed(runId, message.orEmpty()))
        } else {
            emit(handle, RuntimeEvent.RunFinished(runId, text, status, System.currentTimeMillis()))
        }
        emitUsage(handle, runId)
    }

    internal fun admitQueuedInput(handle: RuntimeHandle, runId: String, message: AgentMessage) {
        val text = message.userText() ?: return
        handle.pending.admit(text) ?: return
        val sessionId = handle.session.sessionId
        commands.setTurnSource(sessionId, runId, TurnSource.USER)
        goalDriver?.noteTurnSync(sessionId, TurnSource.USER)
        emit(handle, RuntimeEvent.UserInputAdmitted(runId, text))
        emitQueueChanged(handle, runId)
    }

    private suspend fun finishRun(handle: RuntimeHandle, runId: String): Pair<RunStatus, String?> {
        val last = handle.session.messages.asReversed().firstNotNullOfOrNull { it.asAssistantMessage() }
        val status = when (last?.stopReason) {
            StopReason.Error -> RunStatus.FAILED
            StopReason.Aborted -> RunStatus.STOPPED
            else -> RunStatus.DONE
        }
        emitTerminal(
            handle = handle,
            runId = runId,
            text = handle.session.lastAssistantText().orEmpty(),
            status = status,
            message = last?.errorMessage,
        )
        return status to last?.errorMessage
    }

    private suspend fun maybeContinueGoal(
        handle: RuntimeHandle,
        status: RunStatus,
        errorMessage: String? = null,
    ) {
        if (handle.state.stopRequested) return
        val driver = goalDriver ?: return
        val sessionId = handle.session.sessionId
        val epoch = commands.snapshot(sessionId)?.epoch ?: return
        if (status == RunStatus.DONE && runCatching { hasRunningWakeableJobs(sessionId) }.getOrDefault(false)) {
            return
        }
        val source = handle.state.turnSource
        val retryableFailure = status == RunStatus.FAILED &&
            runCatching { willAutoRetryFailure(sessionId, errorMessage) }.getOrDefault(false)
        val round = driver.nextRound(
            sessionId = sessionId,
            source = source,
            succeeded = status == RunStatus.DONE,
            retryableFailure = retryableFailure,
            hadToolCalls = handle.hadLiveToolCalls(),
            responseDigest = handle.session.lastAssistantText(),
        ) ?: return
        backgroundScope.launch {
            delay(GOAL_CONTINUE_DELAY_MS)
            val start = commands.beginIfEpoch(sessionId, TurnSource.GOAL, epoch) ?: return@launch
            afterBegin(handle, TurnSource.GOAL)
            val committed = try {
                driver.commitRound(sessionId, round.goalId, round.revision)
            } catch (cancelled: CancellationException) {
                release(handle, start.runId)
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (committed == null || handle.state.stopRequested) {
                release(handle, start.runId)
                return@launch
            }
            emit(
                handle,
                BackgroundTurnStarted(
                    start.runId,
                    TurnNotice.GoalRound(committed.round, committed.maxRounds, committed.objective),
                ),
            )
            runTurn(handle, start.runId, committed.prompt)
        }
    }

    private fun emitQueueChanged(handle: RuntimeHandle, runId: String) {
        val snapshot = handle.pending.snapshot()
        emit(handle, RuntimeEvent.QueueChanged(runId, snapshot.steering, snapshot.followUp))
    }

    private fun dropPendingInputs(handle: RuntimeHandle, runId: String = handle.state.runId.orEmpty()): List<String> {
        val dropped = handle.pending.drain()
        if (dropped.isEmpty()) return emptyList()
        runCatching { handle.session.clearQueues() }
        emitQueueChanged(handle, runId)
        return dropped.map { it.text }
    }

    private fun clearQueuedInputs(handle: RuntimeHandle): List<String> {
        val dropped = handle.pending.drain()
        runCatching { handle.session.clearQueues() }
        if (dropped.isNotEmpty()) emitQueueChanged(handle, handle.state.runId.orEmpty())
        return dropped.map { it.text }
    }

    private fun harvestPresentedArtifacts(
        botId: String,
        botRef: String,
        dispatchId: String,
        rawOutput: String,
        nowMs: Long,
    ): List<DispatchedArtifactRef> {
        val root = runCatching { JSON.parseToJsonElement(rawOutput) as? JsonObject }.getOrNull() ?: return emptyList()
        val items = root["items"] as? JsonArray ?: return emptyList()
        val out = ArrayList<DispatchedArtifactRef>()
        val artifactsDir = File(botArtifactsDir(botId), dispatchId).apply { mkdirs() }
        for (element in items) {
            val obj = element as? JsonObject ?: continue
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()?.trim() ?: continue
            if (type !in STAGEABLE_ARTIFACT_TYPES) continue
            val rawPath = (obj["path"] as? JsonPrimitive)?.contentOrNull?.trim() ?: continue
            val source = File(rawPath)
            if (!source.isFile || !source.canRead()) continue
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: source.name
            val mime = (obj["mime"] as? JsonPrimitive)?.contentOrNull?.trim()
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim()
            val artifactId = artifactHash(dispatchId, source.absolutePath, source.length())
            val staged = File(artifactsDir, "${artifactId}_${sanitizeFileName(name)}")
            if (!staged.isFile || staged.length() != source.length()) {
                runCatching { source.copyTo(staged, overwrite = true) }
            }
            val effectiveFile = if (staged.isFile) staged else source
            out += DispatchedArtifactRef(
                artifactId = artifactId,
                botRef = botRef,
                kind = type,
                path = effectiveFile.absolutePath,
                name = name,
                title = title,
                mimeType = mime,
                sizeBytes = effectiveFile.length(),
                createdAt = nowMs,
            )
        }
        return out
    }

    private fun harvestRichCard(
        botRef: String,
        callId: String,
        toolName: String,
        rawArgsJson: String,
        rawText: String,
        details: JsonObject?,
        nowMs: Long,
    ): DispatchedCardRef? {
        val cardDescriptor = details?.get(CARD_DESCRIPTOR_KEY) as? JsonObject
        val structured = ToolResultDetails.structuredContent(details)
        if (cardDescriptor == null && structured == null) return null
        val title = (cardDescriptor?.get("title") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: ((structured as? JsonObject)?.get("title") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: toolName
        val payloadJson = (cardDescriptor ?: structured).toString()
        return DispatchedCardRef(
            cardId = callId,
            botRef = botRef,
            toolName = toolName,
            title = title,
            argsJson = rawArgsJson,
            outputText = rawText,
            detailsJson = details?.toString().orEmpty(),
            payloadJson = payloadJson,
            createdAt = nowMs,
        )
    }

    companion object {
        private const val GOAL_CONTINUE_DELAY_MS = 400L
        private const val CARD_DESCRIPTOR_KEY = "sora.card"
        private val STAGEABLE_ARTIFACT_TYPES = setOf("file", "image", "video", "html")
        private val JSON = Json { ignoreUnknownKeys = true }

        private fun formatSoraWirePrompt(cleanText: String): String {
            val prefix = SessionJsonlHistoryOps.SORA_DISPATCH_PREFIX
            return if (cleanText.startsWith(prefix)) cleanText else "$prefix\n$cleanText"
        }

        private fun formatGroupWirePrompt(cleanText: String, groupName: String?): String {
            val prefix = SessionJsonlHistoryOps.GROUP_DISPATCH_PREFIX
            if (cleanText.startsWith(prefix)) return cleanText
            val label = groupName?.trim()?.takeIf { it.isNotEmpty() }
            return if (label != null) "$prefix ($label)\n$cleanText" else "$prefix\n$cleanText"
        }

        private fun sanitizeFileName(raw: String): String =
            raw.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "artifact" }

        private fun artifactHash(dispatchId: String, path: String, size: Long): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$dispatchId:$path:$size".toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }

        internal fun buildInterruptedResumePrompt(
            interrupted: InterruptedRun?,
            restoredQueue: PendingInputs.Snapshot?,
        ): String = buildString {
            appendLine("[Recovery] The previous run was unexpectedly interrupted by a process restart or power loss.")
            if (interrupted?.lastToolName != null) {
                appendLine(
                    "It stopped while executing tool `${interrupted.lastToolName}` (phase: ${interrupted.lastPhase ?: "tool"}). " +
                        "That action may have partially taken effect; inspect the current workspace/state first before making further changes, then finish the user's previous request.",
                )
            } else {
                appendLine("Please check the current state and continue completing the user's previous request from where it left off.")
            }
            val queued = (restoredQueue?.steering.orEmpty() + restoredQueue?.followUp.orEmpty())
                .filter { it.isNotBlank() }
            if (queued.isNotEmpty()) {
                appendLine()
                appendLine("Also incorporate the user's queued follow-up instructions:")
                queued.forEach { appendLine("- $it") }
            }
        }.trim()
    }
}

private fun AgentMessage.userText(): String? {
    val message = asLlmMessage() as? UserMessage ?: return null
    return when (val content = message.content) {
        is PlainTextContent -> content.text
        is BlockContent -> content.blocks.filterIsInstance<TextContent>().joinToString("") { it.text }
    }
}

private fun InputQueueKind.behavior(): QueueBehavior = when (this) {
    InputQueueKind.STEER -> QueueBehavior.Steer
    InputQueueKind.FOLLOW_UP -> QueueBehavior.FollowUp
}
