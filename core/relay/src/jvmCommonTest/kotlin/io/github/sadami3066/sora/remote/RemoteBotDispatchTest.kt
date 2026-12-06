package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RelayBot
import io.github.sadami3066.sora.data.relay.RelayServerFrame
import io.github.sadami3066.sora.data.relay.RemoteAgentServer
import io.github.sadami3066.sora.data.relay.RemoteCallError
import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import io.github.sadami3066.sora.data.relay.RemoteEvent
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.BotDispatchMilestone
import io.github.sadami3066.sora.runtime.BotDispatchProgressEvent
import io.github.sadami3066.sora.runtime.BotDispatchRecord
import io.github.sadami3066.sora.runtime.BotDispatchStatus
import io.github.sadami3066.sora.runtime.BotDispatchTurnResult
import io.github.sadami3066.sora.runtime.DispatchedArtifactRef
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.QuestionOption
import io.github.sadami3066.sora.runtime.QuestionOutcome
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.SessionUsage
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteBotDispatchTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class ServerBridgeTransport(
        private val scope: CoroutineScope,
        private val handleRoute: suspend (RelayServerFrame.Route) -> Unit,
    ) : RemoteAgentTransport {
        private val routeCounter = AtomicLong(1L)
        private val pendingCalls = ConcurrentHashMap<String, CompletableDeferred<RemoteCallOutcome>>()
        private var lastError: RemoteCallError? = null

        private val _remoteEvents = MutableSharedFlow<RemoteEvent>(extraBufferCapacity = 256)
        override val remoteEvents: SharedFlow<RemoteEvent> = _remoteEvents.asSharedFlow()

        private val _onlineDevices = MutableStateFlow(setOf(PEER_DEVICE_ID))
        override val onlineDevices: StateFlow<Set<String>> = _onlineDevices.asStateFlow()

        private val _isRelayOnline = MutableStateFlow(true)
        override val isRelayOnline: StateFlow<Boolean> = _isRelayOnline.asStateFlow()

        override fun supportsPeerCapability(deviceId: String, capability: String): Boolean =
            deviceId == PEER_DEVICE_ID

        override fun lastCallError(): RemoteCallError? = lastError

        fun onServerSend(frame: JsonObject): Boolean {
            val type = (frame["type"] as? JsonPrimitive)?.contentOrNull ?: return false
            val id = (frame["id"] as? JsonPrimitive)?.contentOrNull ?: return false
            when (type) {
                "route_ok" -> {
                    val result = frame["result"] as? JsonObject
                    pendingCalls.remove(id)?.complete(RemoteCallOutcome.Ok(result))
                }
                "route_error" -> {
                    val code = (frame["code"] as? JsonPrimitive)?.contentOrNull ?: "error"
                    val message = (frame["message"] as? JsonPrimitive)?.contentOrNull ?: "route failed"
                    val error = RemoteCallError(code, message)
                    lastError = error
                    pendingCalls.remove(id)?.complete(RemoteCallOutcome.Failed(error))
                }
                "route_event" -> {
                    val seq = (frame["seq"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val event = frame["event"]?.jsonObject ?: return false
                    _remoteEvents.tryEmit(RemoteEvent(routeId = id, seq = seq, event = event))
                }
            }
            return true
        }

        override suspend fun call(
            to: String,
            method: String,
            params: JsonObject,
            timeoutMillis: Long,
            onRouteId: (String) -> Unit,
        ): JsonObject? = when (val outcome = callWithOutcome(to, method, params, timeoutMillis, onRouteId)) {
            is RemoteCallOutcome.Ok -> outcome.result
            is RemoteCallOutcome.Failed -> null
        }

        override suspend fun callWithOutcome(
            to: String,
            method: String,
            params: JsonObject,
            timeoutMillis: Long,
            onRouteId: (String) -> Unit,
        ): RemoteCallOutcome {
            val routeId = "route-${routeCounter.getAndIncrement()}"
            val deferred = CompletableDeferred<RemoteCallOutcome>()
            pendingCalls[routeId] = deferred
            onRouteId(routeId)
            scope.launch {
                handleRoute(
                    RelayServerFrame.Route(
                        id = routeId,
                        from = HOST_DEVICE_ID,
                        method = method,
                        params = params,
                    ),
                )
            }
            return deferred.await()
        }
    }

    private data class Harness(
        val host: FakeAgentRuntime,
        val server: RemoteAgentServer,
        val transport: ServerBridgeTransport,
        val client: RemoteBotDispatchClient,
        val botId: String,
        val blueprint: BotBlueprint,
        val progress: MutableList<BotDispatchProgressEvent>,
        val milestones: MutableList<BotDispatchMilestone>,
    )

    private fun CoroutineScope.createHarness(
        questionCenter: QuestionCenter? = null,
        wsDir: File = temp.newFolder("bot-ws"),
        cacheDir: File = temp.newFolder("artifact-cache"),
    ): Harness {
        val host = FakeAgentRuntime(sessionDir = temp.newFolder("sessions"))
        val ws = host.createWorkspaceWithCwd("Coder", wsDir.absolutePath)
        lateinit var server: RemoteAgentServer
        val transport = ServerBridgeTransport(this) { frame -> server.handle(frame) }
        server = RemoteAgentServer(
            host = host,
            bots = { listOf(RelayBot("home", "PI"), RelayBot(ws.id, ws.name)) },
            send = { frame -> transport.onServerSend(frame) },
            scope = this,
            questionCenter = questionCenter,
        )
        val client = newClient(transport, cacheDir)
        val progress = mutableListOf<BotDispatchProgressEvent>()
        val milestones = mutableListOf<BotDispatchMilestone>()
        launch(UnconfinedTestDispatcher()) {
            client.progressEvents.collect { progress += it }
        }
        launch(UnconfinedTestDispatcher()) {
            client.milestones.collect { milestones += it }
        }
        val blueprint = BotBlueprint(
            ref = SuperRuntime.canonicalBotRef(PEER_DEVICE_ID, ws.id),
            botId = ws.id,
            name = ws.name,
            deviceId = PEER_DEVICE_ID,
            deviceName = "Pixel",
        )
        return Harness(host, server, transport, client, ws.id, blueprint, progress, milestones)
    }

    private fun CoroutineScope.newClient(
        transport: ServerBridgeTransport,
        cacheDir: File,
    ): RemoteBotDispatchClient = RemoteBotDispatchClient(
        transport = transport,
        remoteFileClient = RemoteFileClient(transport),
        remoteArtifactClient = RemoteArtifactClient(transport),
        artifactCacheDir = cacheDir,
        scope = this,
    )

    @Test
    fun immediateDispatchStreamsToolProgressAndCompletes() = runTest {
        val h = backgroundScope.createHarness()
        runCurrent()

        val record = h.client.dispatch(h.blueprint, "disp-1", "Run check")
        assertEquals(BotDispatchStatus.RUNNING, record.status)
        assertEquals(listOf(Triple(h.botId, "disp-1", "Run check")), h.host.dispatched)

        val sessionId = checkNotNull(h.host.botSessionId(h.botId))
        h.host.emitFor(
            sessionId,
            RuntimeEvent.ToolStarted(
                runId = "run-disp-1",
                callId = "tc-1",
                name = "bash",
                arguments = mapOf("command" to "ls"),
                startedAt = 100L,
            ),
        )
        runCurrent()

        val statusEvent = h.progress.filterIsInstance<BotDispatchProgressEvent.StatusChanged>().lastOrNull()
        assertNotNull(statusEvent)
        assertEquals(BotDispatchStatus.RUNNING, statusEvent?.status)
        assertEquals("Running bash", statusEvent?.activeStepText)

        h.host.emitDispatchResult(
            BotDispatchTurnResult(
                dispatchId = "disp-1",
                botId = h.botId,
                sessionId = sessionId,
                runId = "run-disp-1",
                status = RunStatus.DONE,
                summaryText = "All checks passed",
                finishedAt = 250L,
            ),
        )
        runCurrent()

        val completed = h.milestones.filterIsInstance<BotDispatchMilestone.Completed>().single()
        assertEquals("disp-1", completed.dispatchId)
        assertEquals(h.blueprint.ref, completed.botRef)
        assertEquals("All checks passed", completed.summary)
        assertEquals(250L, completed.timestamp)
    }

    @Test
    fun queuedDispatchPromotesOnRunStartedAndCompletes() = runTest {
        val h = backgroundScope.createHarness()
        h.host.dispatchQueuedResponse = true
        runCurrent()

        val record = h.client.dispatch(h.blueprint, "disp-q1", "Queued task")
        assertEquals(BotDispatchStatus.QUEUED, record.status)

        val sessionId = checkNotNull(h.host.botSessionId(h.botId))
        h.host.emitFor(sessionId, RuntimeEvent.RunStarted("run-disp-q1", 300L, "Queued task"))
        runCurrent()

        assertTrue(
            h.progress.filterIsInstance<BotDispatchProgressEvent.StatusChanged>().any {
                it.dispatchId == "disp-q1" && it.status == BotDispatchStatus.RUNNING
            },
        )

        h.host.emitDispatchResult(
            BotDispatchTurnResult(
                dispatchId = "disp-q1",
                botId = h.botId,
                sessionId = sessionId,
                runId = "run-disp-q1",
                status = RunStatus.DONE,
                summaryText = "Queued work done",
                finishedAt = 400L,
            ),
        )
        runCurrent()

        val completed = h.milestones.filterIsInstance<BotDispatchMilestone.Completed>().single()
        assertEquals("disp-q1", completed.dispatchId)
        assertEquals("Queued work done", completed.summary)
    }

    @Test
    fun bidirectionalAskUserQuestionAnswersAndDismissesOverBotApproval() = runTest {
        val questionCenter = QuestionCenter(persistScope = backgroundScope)
        val h = backgroundScope.createHarness(questionCenter = questionCenter)
        runCurrent()

        h.client.dispatch(h.blueprint, "disp-ask", "Deploy")
        val sessionId = checkNotNull(h.host.botSessionId(h.botId))

        val ask1 = async {
            questionCenter.ask(
                sessionId = sessionId,
                toolCallId = "tc-ask-1",
                questions = listOf(
                    UserQuestion(
                        id = "env",
                        header = "Environment",
                        question = "Which target?",
                        options = listOf(QuestionOption("staging"), QuestionOption("prod")),
                    ),
                ),
            )
        }
        runCurrent()

        val req1 = h.progress.filterIsInstance<BotDispatchProgressEvent.ApprovalRequested>().last()
        assertEquals("disp-ask", req1.dispatchId)
        assertEquals("env", req1.question.questions.single().id)

        h.client.answerQuestion(
            blueprint = h.blueprint,
            requestId = req1.question.requestId,
            answers = listOf(QuestionAnswer(questionId = "env", selected = listOf("staging"))),
            bySuper = true,
        )
        runCurrent()

        val outcome1 = ask1.await() as QuestionOutcome.Answered
        assertEquals(listOf("staging"), outcome1.answers.single().selected)
        assertTrue(
            h.progress.filterIsInstance<BotDispatchProgressEvent.ApprovalResolved>().any {
                it.dispatchId == "disp-ask" && it.requestId == req1.question.requestId
            },
        )

        val ask2 = async {
            questionCenter.ask(
                sessionId = sessionId,
                toolCallId = "tc-ask-2",
                questions = listOf(
                    UserQuestion(
                        id = "confirm",
                        question = "Proceed?",
                        options = listOf(QuestionOption("yes")),
                    ),
                ),
            )
        }
        runCurrent()

        val req2 = h.progress.filterIsInstance<BotDispatchProgressEvent.ApprovalRequested>().last()
        h.client.dismissQuestion(
            blueprint = h.blueprint,
            requestId = req2.question.requestId,
            bySuper = true,
        )
        runCurrent()

        assertEquals(QuestionOutcome.Cancelled, ask2.await())
        assertTrue(
            h.progress.filterIsInstance<BotDispatchProgressEvent.ApprovalResolved>().any {
                it.dispatchId == "disp-ask" && it.requestId == req2.question.requestId
            },
        )
    }

    @Test
    fun controlsAndInspectForwardSteerStopCompactAndHistory() = runTest {
        val h = backgroundScope.createHarness()
        var compactedSession: String? = null
        val customHost = object : io.github.sadami3066.sora.runtime.AgentRuntime by h.host {
            override suspend fun compact(sessionId: String): io.github.sadami3066.sora.runtime.CompactionOutcome {
                compactedSession = sessionId
                return io.github.sadami3066.sora.runtime.CompactionOutcome.Done(500L, 200L)
            }
        }
        lateinit var srv: RemoteAgentServer
        val transport = ServerBridgeTransport(backgroundScope) { frame -> srv.handle(frame) }
        srv = RemoteAgentServer(
            host = customHost,
            bots = { listOf(RelayBot(h.botId, h.blueprint.name)) },
            send = { frame -> transport.onServerSend(frame) },
            scope = backgroundScope,
        )
        val client = backgroundScope.newClient(transport, temp.newFolder("ctrl-cache"))
        val sessionId = h.host.openBotSession(h.botId).sessionId
        h.host.histories = mapOf(
            sessionId to listOf(
                AssistantMessage(id = 1L, role = AssistantRole.USER, text = "Status?"),
                AssistantMessage(id = 2L, role = AssistantRole.ASSISTANT, text = "Healthy"),
            ),
        )
        h.host.usages = mapOf(sessionId to SessionUsage(320L, 64_000L, 200L, 120L, 0L, 0L, 0.01))
        runCurrent()

        h.host.setBusy(setOf(sessionId))
        client.steer(h.blueprint, "Focus on tests")
        assertEquals(listOf("Focus on tests"), h.host.steered)

        client.stop(h.blueprint)
        assertEquals(listOf(h.botId to true), h.host.stoppedBots)

        h.host.emitFor(sessionId, RuntimeEvent.RunFinished("run-1", "done", RunStatus.DONE, 100L))
        h.host.setBusy(emptySet())
        runCurrent()
        client.compact(h.blueprint)
        assertEquals(sessionId, compactedSession)

        val inspected = client.inspect(h.blueprint, tail = 10)
        assertEquals(h.botId, inspected.botId)
        assertEquals(2, inspected.historyMessages.size)
        assertEquals("Status?", inspected.historyMessages[0].text)
        assertEquals("Healthy", inspected.historyMessages[1].text)
        assertEquals(320L, inspected.usage?.contextTokens)
    }

    @Test
    fun presentedArtifactDownloadsViaArtifactReadChunkRoundTrip() = runTest {
        val wsDir = temp.newFolder("art-ws")
        val cacheDir = temp.newFolder("art-cache")
        val payloadBytes = "binary-report-payload\nline-2".encodeToByteArray()
        File(wsDir, "report.txt").writeBytes(payloadBytes)

        val h = backgroundScope.createHarness(wsDir = wsDir, cacheDir = cacheDir)
        runCurrent()

        h.client.dispatch(h.blueprint, "disp-art", "Generate report")
        val sessionId = checkNotNull(h.host.botSessionId(h.botId))

        h.host.emitDispatchResult(
            BotDispatchTurnResult(
                dispatchId = "disp-art",
                botId = h.botId,
                sessionId = sessionId,
                runId = "run-disp-art",
                status = RunStatus.DONE,
                summaryText = "Attached report",
                artifacts = listOf(
                    DispatchedArtifactRef(
                        artifactId = "local-art-1",
                        botRef = h.blueprint.ref,
                        kind = "file",
                        path = "report.txt",
                        name = "report.txt",
                        mimeType = "text/plain",
                        sizeBytes = payloadBytes.size.toLong(),
                    ),
                ),
            ),
        )
        runCurrent()

        val completed = h.milestones.filterIsInstance<BotDispatchMilestone.Completed>().single()
        val artifact = completed.artifacts.single()
        assertEquals(h.botId, artifact.remoteBotId)
        assertNotNull(artifact.remoteArtifactId)

        val downloaded = h.client.resolveArtifactFile(artifact)
        assertNotNull(downloaded)
        assertArrayEquals(payloadBytes, downloaded!!.readBytes())
    }

    @Test
    fun reattachActiveDispatchesRecoversCompletedResultFromBotState() = runTest {
        val wsDir = temp.newFolder("reattach-ws")
        val h = backgroundScope.createHarness(wsDir = wsDir)
        runCurrent()

        val record = h.client.dispatch(h.blueprint, "disp-reattach", "Background job")
        val sessionId = checkNotNull(h.host.botSessionId(h.botId))

        h.host.emitDispatchResult(
            BotDispatchTurnResult(
                dispatchId = "disp-reattach",
                botId = h.botId,
                sessionId = sessionId,
                runId = "run-disp-reattach",
                status = RunStatus.DONE,
                summaryText = "Recovered after reconnect",
                finishedAt = 999L,
            ),
        )
        runCurrent()

        val reattachedClient = backgroundScope.newClient(h.transport, temp.newFolder("reattach-cache"))
        val recoveredMilestones = mutableListOf<BotDispatchMilestone>()
        backgroundScope.launch(UnconfinedTestDispatcher()) {
            reattachedClient.milestones.collect { recoveredMilestones += it }
        }
        runCurrent()

        reattachedClient.reattachActiveDispatches(listOf(record.copy(status = BotDispatchStatus.RUNNING)))
        runCurrent()

        val completed = recoveredMilestones.filterIsInstance<BotDispatchMilestone.Completed>().single()
        assertEquals("disp-reattach", completed.dispatchId)
        assertEquals("Recovered after reconnect", completed.summary)
        assertEquals(999L, completed.timestamp)
    }

    @Test
    fun remotePresentFetcherFallsBackFromDeviceFsErrorToWorkspaceFile() = runTest {
        val wsDir = temp.newFolder("fallback-ws")
        val nested = File(wsDir, "out/delivery.txt").apply {
            parentFile?.mkdirs()
            writeText("ws-fallback-ok")
        }
        val cacheDir = temp.newFolder("fallback-cache")
        val h = backgroundScope.createHarness(wsDir = wsDir, cacheDir = cacheDir)
        runCurrent()

        val simulatedTransport = object : RemoteAgentTransport by h.transport {
            override suspend fun callWithOutcome(
                to: String,
                method: String,
                params: JsonObject,
                timeoutMillis: Long,
                onRouteId: (String) -> Unit,
            ): RemoteCallOutcome = when (method) {
                "artifact.read_chunk" -> RemoteCallOutcome.Failed(RemoteCallError("not_found", "Missing artifact"))
                "fs.read_chunk" -> RemoteCallOutcome.Failed(RemoteCallError("permission_denied", "Protected path"))
                else -> h.transport.callWithOutcome(to, method, params, timeoutMillis, onRouteId)
            }
        }

        val remotePathInsideBotWs = "/storage/emulated/0/Sora/bots/${h.botId}/workspace/out/delivery.txt"
        val result = RemotePresentFetcher.fetch(
            deviceId = PEER_DEVICE_ID,
            remoteBotId = h.botId,
            workspaceRoot = cacheDir,
            artifactId = "art-missing",
            path = remotePathInsideBotWs,
            name = nested.name,
            remoteArtifactClient = RemoteArtifactClient(simulatedTransport),
            remoteFileClient = RemoteFileClient(simulatedTransport),
        )
        assertTrue(result is RemoteArtifactResult.Ok)
        assertEquals("ws-fallback-ok", (result as RemoteArtifactResult.Ok).file.readText())
    }

    private companion object {
        const val HOST_DEVICE_ID = "host-dev"
        const val PEER_DEVICE_ID = "peer-dev"
    }
}
