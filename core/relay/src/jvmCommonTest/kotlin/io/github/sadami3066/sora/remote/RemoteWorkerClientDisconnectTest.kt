package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteCallCodes
import io.github.sadami3066.sora.data.relay.RemoteCallError
import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.WorkerMilestone
import io.github.sadami3066.sora.runtime.WorkerOutcome
import io.github.sadami3066.sora.runtime.WorkerProgressEvent
import io.github.sadami3066.sora.runtime.WorkerStatus
import io.github.sadami3066.sora.runtime.isActive
import io.github.sadami3066.sora.runtime.superagent.SuperTaskStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteWorkerClientDisconnectTest {
    private lateinit var root: File
    private var nowMs = 1_760_000_000_000L

    private val blueprint = BotBlueprint(
        ref = SuperRuntime.remoteBotRef(FakeRemoteTransport.DEVICE_ID, "home"),
        botId = "home",
        name = "Remote PI",
        deviceId = FakeRemoteTransport.DEVICE_ID,
        deviceName = "Desktop",
    )

    @Before
    fun setUp() {
        root = Files.createTempDirectory("remote-worker-disconnect-test").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun workerSummaryJson(
        workerId: String,
        status: WorkerStatus = WorkerStatus.RUNNING,
        outcome: WorkerOutcome = WorkerOutcome.NONE,
        summary: String? = null,
    ) = buildJsonObject {
        put("workerId", workerId)
        put("botId", "home")
        put("botName", "Remote PI")
        put("title", "Disconnect test")
        put("status", status.name)
        put("lastOutcome", outcome.name)
        if (summary != null) put("lastSummary", summary)
        put("turnCount", 1)
        put("createdAt", nowMs)
        put("updatedAt", nowMs)
        put("lastProgressAt", nowMs)
    }

    @Test
    fun peerOfflineMarksLinkOfflineClearsStreamingAndFailsWithMilestoneAfterGrace() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = SuperTaskStore(File(root, "super-grace"), clock = { nowMs }, ioDispatcher = dispatcher)
        val transport = FakeRemoteTransport(online = true)
        transport.result = { call ->
            when (call.method) {
                "worker.start" -> {
                    val workerId = call.params["workerId"]?.jsonPrimitive?.content.orEmpty()
                    buildJsonObject { put("worker", workerSummaryJson(workerId)) }
                }
                else -> buildJsonObject {}
            }
        }
        val client = RemoteWorkerClient(
            transport = transport,
            taskStore = taskStore,
            artifactClient = RemoteArtifactClient(transport),
            remoteCacheRoot = File(root, "cache-grace"),
            scope = backgroundScope,
            stallTimeoutMs = 0L,
            clock = { nowMs },
            disconnectGraceMs = 200L,
        )
        runCurrent()

        val milestones = mutableListOf<WorkerMilestone>()
        val collectJob = launch { client.milestones.toList(milestones) }

        val started = client.startWorker(blueprint, "Run long task", emptyList(), null)
        val routeId = transport.latestRouteId()
        transport.emit(routeId, 1L, FakeEvents.agentStart())
        transport.emit(routeId, 2L, FakeEvents.toolCall("call-1", "bash"))
        runCurrent()
        assertTrue(client.observeWorkerSession(started.workerId).value.streaming)

        transport.emitStreamClosure(RemoteStreamClosed.PeerOffline(FakeRemoteTransport.DEVICE_ID))
        transport.setOnline(false)
        runCurrent()

        val offlineRecord = taskStore.currentWorker(started.workerId)
        assertNotNull(offlineRecord)
        assertEquals(WorkerStatus.RUNNING, offlineRecord?.status)
        assertTrue(offlineRecord?.linkOffline == true)
        assertFalse(client.observeWorkerSession(started.workerId).value.streaming)
        assertTrue(milestones.isEmpty())

        nowMs += 250L
        advanceTimeBy(250L)
        runCurrent()

        val failedRecord = taskStore.currentWorker(started.workerId)
        assertEquals(WorkerStatus.FAILED, failedRecord?.status)
        assertEquals(WorkerOutcome.FAILED, failedRecord?.lastOutcome)
        assertFalse(failedRecord?.linkOffline == true)
        assertEquals(1, milestones.size)
        assertTrue(milestones.single() is WorkerMilestone.Failed)
        assertEquals(1, taskStore.listUndeliveredMilestones().size)

        collectJob.cancel()
        taskStore.close()
    }

    @Test
    fun reconnectWithinGraceResumesClearsLinkOfflineAndDeduplicatesSettlementMilestones() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = SuperTaskStore(File(root, "super-recover"), clock = { nowMs }, ioDispatcher = dispatcher)
        val transport = FakeRemoteTransport(online = true)
        transport.result = { call ->
            val workerId = call.params["workerId"]?.jsonPrimitive?.content.orEmpty()
            when (call.method) {
                "worker.start" -> buildJsonObject { put("worker", workerSummaryJson(workerId)) }
                "worker.resume" -> buildJsonObject {
                    put("evictedBefore", false)
                    put("seq", 3L)
                    put("worker", workerSummaryJson(workerId))
                }
                else -> buildJsonObject {}
            }
        }
        val client = RemoteWorkerClient(
            transport = transport,
            taskStore = taskStore,
            artifactClient = RemoteArtifactClient(transport),
            remoteCacheRoot = File(root, "cache-recover"),
            scope = backgroundScope,
            stallTimeoutMs = 0L,
            clock = { nowMs },
            disconnectGraceMs = 200L,
        )
        runCurrent()

        val milestones = mutableListOf<WorkerMilestone>()
        val collectJob = launch { client.milestones.toList(milestones) }

        val started = client.startWorker(blueprint, "Build project", emptyList(), null)
        transport.emitStreamClosure(RemoteStreamClosed.PeerOffline(FakeRemoteTransport.DEVICE_ID))
        transport.setOnline(false)
        runCurrent()
        assertTrue(taskStore.currentWorker(started.workerId)?.linkOffline == true)

        nowMs += 50L
        advanceTimeBy(50L)
        transport.setOnline(true)
        runCurrent()

        assertFalse(taskStore.currentWorker(started.workerId)?.linkOffline == true)
        val resumeCall = transport.calls.lastOrNull { it.method == "worker.resume" }
        assertNotNull(resumeCall)
        val resumeRoute = resumeCall?.routeId.orEmpty()

        // Advance past original grace deadline to ensure the timer was cancelled on reconnect
        nowMs += 300L
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(WorkerStatus.RUNNING, taskStore.currentWorker(started.workerId)?.status)

        transport.emit(resumeRoute, 4L, FakeEvents.textDelta("Done"))
        transport.emit(resumeRoute, 5L, FakeEvents.agentEnd("done"))
        transport.emit(resumeRoute, 6L, FakeEvents.settled())
        runCurrent()

        assertEquals(WorkerStatus.IDLE, taskStore.currentWorker(started.workerId)?.status)
        assertEquals(1, milestones.size)

        // Duplicate settlement for same turn must be deduplicated
        transport.emit(resumeRoute, 7L, FakeEvents.settled())
        runCurrent()
        assertEquals(1, milestones.size)

        collectJob.cancel()
        taskStore.close()
    }

    @Test
    fun peerReconnectedWithoutOfflineTriggersImmediateResume() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = SuperTaskStore(File(root, "super-fast"), clock = { nowMs }, ioDispatcher = dispatcher)
        val transport = FakeRemoteTransport(online = true)
        transport.result = { call ->
            val workerId = call.params["workerId"]?.jsonPrimitive?.content.orEmpty()
            when (call.method) {
                "worker.start" -> buildJsonObject { put("worker", workerSummaryJson(workerId)) }
                "worker.resume" -> buildJsonObject {
                    put("evictedBefore", false)
                    put("seq", 2L)
                    put("worker", workerSummaryJson(workerId))
                }
                else -> buildJsonObject {}
            }
        }
        val client = RemoteWorkerClient(
            transport = transport,
            taskStore = taskStore,
            artifactClient = RemoteArtifactClient(transport),
            remoteCacheRoot = File(root, "cache-fast"),
            scope = backgroundScope,
            stallTimeoutMs = 0L,
            clock = { nowMs },
            disconnectGraceMs = 200L,
        )
        runCurrent()

        val started = client.startWorker(blueprint, "Quick reconnect", emptyList(), null)
        transport.emitStreamClosure(RemoteStreamClosed.PeerReconnected(FakeRemoteTransport.DEVICE_ID))
        runCurrent()

        assertEquals(1, transport.calls.count { it.method == "worker.resume" })
        assertFalse(taskStore.currentWorker(started.workerId)?.linkOffline == true)
        assertEquals(WorkerStatus.RUNNING, taskStore.currentWorker(started.workerId)?.status)
        taskStore.close()
    }

    @Test
    fun terminalErrorOnResumeFailsWorkerImmediatelyWithMilestone() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = SuperTaskStore(File(root, "super-term"), clock = { nowMs }, ioDispatcher = dispatcher)
        val transport = FakeRemoteTransport(online = true)
        transport.result = { call ->
            val workerId = call.params["workerId"]?.jsonPrimitive?.content.orEmpty()
            when (call.method) {
                "worker.start" -> buildJsonObject { put("worker", workerSummaryJson(workerId)) }
                else -> buildJsonObject {}
            }
        }
        val client = RemoteWorkerClient(
            transport = transport,
            taskStore = taskStore,
            artifactClient = RemoteArtifactClient(transport),
            remoteCacheRoot = File(root, "cache-term"),
            scope = backgroundScope,
            stallTimeoutMs = 0L,
            clock = { nowMs },
            disconnectGraceMs = 5_000L,
        )
        runCurrent()

        val milestones = mutableListOf<WorkerMilestone>()
        val collectJob = launch { client.milestones.toList(milestones) }

        val started = client.startWorker(blueprint, "Missing remote worker", emptyList(), null)
        transport.setOnline(false)
        runCurrent()
        transport.failNext = RemoteCallError("not_found", "worker_not_found: gone")
        transport.setOnline(true)
        runCurrent()

        val failed = taskStore.currentWorker(started.workerId)
        assertEquals(WorkerStatus.FAILED, failed?.status)
        assertFalse(failed?.linkOffline == true)
        assertEquals(1, milestones.size)
        assertEquals(1, taskStore.listUndeliveredMilestones().size)

        collectJob.cancel()
        taskStore.close()
    }

    @Test
    fun stopAndDeleteWorkerSucceedLocallyWhenPeerIsOffline() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val taskStore = SuperTaskStore(File(root, "super-offline-ops"), clock = { nowMs }, ioDispatcher = dispatcher)
        val transport = FakeRemoteTransport(online = true)
        transport.result = { call ->
            val workerId = call.params["workerId"]?.jsonPrimitive?.content.orEmpty()
            when (call.method) {
                "worker.start" -> buildJsonObject { put("worker", workerSummaryJson(workerId)) }
                else -> buildJsonObject {}
            }
        }
        val client = RemoteWorkerClient(
            transport = transport,
            taskStore = taskStore,
            artifactClient = RemoteArtifactClient(transport),
            remoteCacheRoot = File(root, "cache-offline-ops"),
            scope = backgroundScope,
            stallTimeoutMs = 0L,
            clock = { nowMs },
            disconnectGraceMs = 5_000L,
        )
        runCurrent()

        val events = mutableListOf<WorkerProgressEvent>()
        val collectJob = launch { client.progressEvents.toList(events) }

        val started = client.startWorker(blueprint, "Stop while offline", emptyList(), null)
        transport.setOnline(false)
        transport.failNext = RemoteCallError(RemoteCallCodes.NOT_CONNECTED, "peer offline")
        runCurrent()

        client.stopWorker(started)
        val stopped = taskStore.currentWorker(started.workerId)!!
        assertFalse(stopped.status.isActive)
        assertFalse(stopped.linkOffline)

        client.deleteWorker(stopped)
        assertTrue(taskStore.workers.value.none { it.workerId == started.workerId })

        collectJob.cancel()
        taskStore.close()
    }
}
