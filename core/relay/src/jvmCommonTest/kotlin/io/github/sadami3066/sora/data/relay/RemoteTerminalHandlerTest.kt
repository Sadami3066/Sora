package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteCallError
import io.github.sadami3066.sora.remote.RemoteCallOutcome
import io.github.sadami3066.sora.remote.RemoteEvent
import io.github.sadami3066.sora.remote.RemoteTerminalClient
import io.github.sadami3066.sora.remote.RemoteTerminalResult
import io.github.sadami3066.sora.remote.RemoteTerminalStreamEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteTerminalHandlerTest {
    private class FakeTerminalBackend : RemoteTerminalBackend {
        val outputFlow = MutableSharedFlow<RemoteTerminalOutput>(extraBufferCapacity = 64)
        var attachedCount = AtomicInteger(0)
        var detachedCount = AtomicInteger(0)
        val writtenInputs = mutableListOf<Pair<String, String>>()
        val resizes = mutableListOf<Triple<String, Int, Int>>()
        var closedTermId: String? = null
        private var alive = true

        private val baseSnap = RemoteTerminalSnapshot(
            id = "term-1",
            botId = "bot-1",
            cwd = "/tmp/ws",
            shell = "/bin/bash",
            alive = true,
            exitCode = null,
            createdAt = 100L,
            history = "boot>\n",
        )

        override fun list(botId: String?, cwd: String?): List<RemoteTerminalSnapshot> =
            listOf(baseSnap.copy(alive = alive))

        override suspend fun open(
            botId: String?,
            cwd: String?,
            fresh: Boolean,
            cols: Int?,
            rows: Int?,
        ): RemoteTerminalSnapshot = baseSnap.copy(
            botId = botId ?: "bot-1",
            cwd = cwd ?: "/tmp/ws",
            alive = alive,
        )

        override fun snapshot(terminalId: String): RemoteTerminalSnapshot? =
            if (terminalId == "term-1") baseSnap.copy(alive = alive) else null

        override fun events(terminalId: String): Flow<RemoteTerminalOutput>? =
            if (terminalId == "term-1") outputFlow else null

        override fun attachSubscriber(terminalId: String) {
            attachedCount.incrementAndGet()
        }

        override fun detachSubscriber(terminalId: String) {
            detachedCount.incrementAndGet()
        }

        override fun writeInput(terminalId: String, data: String): Boolean {
            if (terminalId != "term-1") return false
            writtenInputs += terminalId to data
            return true
        }

        override fun resize(terminalId: String, cols: Int, rows: Int): Boolean {
            if (terminalId != "term-1") return false
            resizes += Triple(terminalId, cols, rows)
            return true
        }

        override fun close(terminalId: String): Boolean {
            if (terminalId != "term-1") return false
            alive = false
            closedTermId = terminalId
            outputFlow.tryEmit(RemoteTerminalOutput(kind = "exit", exitCode = 0))
            return true
        }
    }

    private class BridgeTransport(
        private val scope: CoroutineScope,
        private val dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        private val onRoute: suspend (RelayServerFrame.Route) -> Unit,
    ) : RemoteAgentTransport {
        private val counter = AtomicLong(1L)
        private val pending = ConcurrentHashMap<String, CompletableDeferred<RemoteCallOutcome>>()
        private var lastError: RemoteCallError? = null

        private val _remoteEvents = MutableSharedFlow<RemoteEvent>(extraBufferCapacity = 128)
        override val remoteEvents: SharedFlow<RemoteEvent> = _remoteEvents.asSharedFlow()

        private val _onlineDevices = MutableStateFlow(setOf("peer-dev"))
        override val onlineDevices: StateFlow<Set<String>> = _onlineDevices.asStateFlow()

        private val _isRelayOnline = MutableStateFlow(true)
        override val isRelayOnline: StateFlow<Boolean> = _isRelayOnline.asStateFlow()

        override fun supportsPeerCapability(deviceId: String, capability: String): Boolean =
            deviceId == "peer-dev" && capability == RemoteTerminalClient.CAPABILITY_REMOTE_TERMINAL

        override fun lastCallError(): RemoteCallError? = lastError

        fun onSend(frame: JsonObject): Boolean {
            val type = (frame["type"] as? JsonPrimitive)?.contentOrNull ?: return false
            val id = (frame["id"] as? JsonPrimitive)?.contentOrNull ?: return false
            when (type) {
                "route_ok" -> pending.remove(id)?.complete(RemoteCallOutcome.Ok(frame["result"] as? JsonObject))
                "route_error" -> {
                    val err = RemoteCallError(
                        (frame["code"] as? JsonPrimitive)?.contentOrNull ?: "error",
                        (frame["message"] as? JsonPrimitive)?.contentOrNull ?: "failed",
                    )
                    lastError = err
                    pending.remove(id)?.complete(RemoteCallOutcome.Failed(err))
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
        ): JsonObject? = when (val out = callWithOutcome(to, method, params, timeoutMillis, onRouteId)) {
            is RemoteCallOutcome.Ok -> out.result
            is RemoteCallOutcome.Failed -> null
        }

        override suspend fun callWithOutcome(
            to: String,
            method: String,
            params: JsonObject,
            timeoutMillis: Long,
            onRouteId: (String) -> Unit,
        ): RemoteCallOutcome {
            val routeId = "rt-${counter.getAndIncrement()}"
            val deferred = CompletableDeferred<RemoteCallOutcome>()
            pending[routeId] = deferred
            onRouteId(routeId)
            scope.launch(dispatcher) {
                onRoute(
                    RelayServerFrame.Route(
                        id = routeId,
                        from = "host-dev",
                        method = method,
                        params = params,
                    ),
                )
            }
            return deferred.await()
        }
    }

    @Test
    fun openSubscribeInputResizeAndOfflineCleanupWorkEndToEnd() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val backend = FakeTerminalBackend()
        lateinit var handler: RemoteTerminalHandler
        val transport = BridgeTransport(backgroundScope, dispatcher) { frame -> handler.handle(frame) }
        handler = RemoteTerminalHandler(
            backend = backend,
            send = { frame -> transport.onSend(frame) },
            scope = backgroundScope,
            io = dispatcher,
        )
        val client = RemoteTerminalClient(transport, backgroundScope)

        val openRes = client.open("peer-dev", botId = "bot-1", cwd = "/tmp/ws")
        assertTrue(openRes is RemoteTerminalResult.Ok)
        assertEquals("term-1", (openRes as RemoteTerminalResult.Ok).value.id)

        val subRes = client.subscribe("peer-dev", terminalId = "term-1", includeHistory = true)
        assertTrue(subRes is RemoteTerminalResult.Ok)
        val sub = (subRes as RemoteTerminalResult.Ok).value
        assertEquals("boot>\n", sub.initialHistory)
        assertEquals(1, backend.attachedCount.get())

        val received = mutableListOf<RemoteTerminalStreamEvent>()
        val collectJob = backgroundScope.launch(dispatcher) {
            sub.events.collect { received += it }
        }
        runCurrent()

        val inputRes = client.input("peer-dev", "term-1", "pwd\n")
        assertTrue(inputRes is RemoteTerminalResult.Ok)
        assertEquals(listOf("term-1" to "pwd\n"), backend.writtenInputs)

        val resizeRes = client.resize("peer-dev", "term-1", 120, 40)
        assertTrue(resizeRes is RemoteTerminalResult.Ok)
        assertEquals(listOf(Triple("term-1", 120, 40)), backend.resizes)

        backend.outputFlow.tryEmit(RemoteTerminalOutput(kind = "chunk", data = "/tmp/ws\n"))
        advanceTimeBy(50)
        runCurrent()
        assertTrue(received.any { it.type == "chunk" && it.data.contains("/tmp/ws") })

        handler.onPeerOffline("host-dev")
        runCurrent()
        assertEquals(1, backend.detachedCount.get())
        collectJob.cancel()

        val closeRes = client.close("peer-dev", "term-1")
        assertTrue(closeRes is RemoteTerminalResult.Ok)
        assertEquals("term-1", backend.closedTermId)
        assertFalse(backend.list(null, null).single().alive)
    }
}
