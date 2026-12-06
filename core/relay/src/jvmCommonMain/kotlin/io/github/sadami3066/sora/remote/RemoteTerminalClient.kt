package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import io.github.sadami3066.sora.data.relay.RemoteTerminalSnapshot
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class RemoteTerminalStreamEvent(
    val type: String, // "chunk" | "exit"
    val data: String = "",
    val exitCode: Int? = null,
)

data class RemoteTerminalSubscription(
    val terminalId: String,
    val routeId: String,
    val initialHistory: String,
    val alive: Boolean,
    val exitCode: Int? = null,
    val events: Flow<RemoteTerminalStreamEvent>,
    val cancel: suspend () -> Unit,
)

sealed interface RemoteTerminalResult<out T> {
    data class Ok<T>(val value: T) : RemoteTerminalResult<T>
    data class Error(val code: String, val message: String) : RemoteTerminalResult<Nothing>
}

class RemoteTerminalClient(
    private val transport: RemoteAgentTransport,
    private val scope: CoroutineScope,
) {
    fun supportsRemoteTerminal(deviceId: String): Boolean =
        transport.supportsPeerCapability(deviceId, CAPABILITY_REMOTE_TERMINAL)

    suspend fun list(
        deviceId: String,
        botId: String? = null,
        cwd: String? = null,
    ): RemoteTerminalResult<List<RemoteTerminalSnapshot>> {
        if (!supportsRemoteTerminal(deviceId)) {
            return RemoteTerminalResult.Error(CODE_UNSUPPORTED, "peer does not support remote terminal")
        }
        val params = buildJsonObject {
            botId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("botId", it) }
            cwd?.trim()?.takeIf { it.isNotEmpty() }?.let { put("cwd", it) }
        }
        return when (val outcome = transport.callWithOutcome(to = deviceId, method = "terminal.list", params = params)) {
            is RemoteCallOutcome.Ok -> {
                val arr = outcome.result?.get("terminals") as? JsonArray
                val list = arr?.mapNotNull { el -> (el as? JsonObject)?.let(::parseSnapshot) }.orEmpty()
                RemoteTerminalResult.Ok(list)
            }
            is RemoteCallOutcome.Failed -> RemoteTerminalResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun open(
        deviceId: String,
        botId: String? = null,
        cwd: String? = null,
        fresh: Boolean = false,
        cols: Int? = null,
        rows: Int? = null,
    ): RemoteTerminalResult<RemoteTerminalSnapshot> {
        if (!supportsRemoteTerminal(deviceId)) {
            return RemoteTerminalResult.Error(CODE_UNSUPPORTED, "peer does not support remote terminal")
        }
        val params = buildJsonObject {
            botId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("botId", it) }
            cwd?.trim()?.takeIf { it.isNotEmpty() }?.let { put("cwd", it) }
            put("fresh", fresh)
            cols?.let { put("cols", it) }
            rows?.let { put("rows", it) }
        }
        return when (val outcome = transport.callWithOutcome(to = deviceId, method = "terminal.open", params = params)) {
            is RemoteCallOutcome.Ok -> {
                val obj = outcome.result?.get("terminal") as? JsonObject
                val parsed = obj?.let(::parseSnapshot)
                    ?: return RemoteTerminalResult.Error("internal", "invalid terminal.open payload")
                RemoteTerminalResult.Ok(parsed)
            }
            is RemoteCallOutcome.Failed -> RemoteTerminalResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun subscribe(
        deviceId: String,
        terminalId: String,
        includeHistory: Boolean = true,
    ): RemoteTerminalResult<RemoteTerminalSubscription> {
        if (!supportsRemoteTerminal(deviceId)) {
            return RemoteTerminalResult.Error(CODE_UNSUPPORTED, "peer does not support remote terminal")
        }
        val eventsChannel = Channel<RemoteTerminalStreamEvent>(capacity = 512)
        val terminated = AtomicBoolean(false)
        val routeIdRef = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val jobs = ArrayList<Job>(2)

        fun terminateWithExit(exitCode: Int?) {
            if (terminated.compareAndSet(false, true)) {
                eventsChannel.trySend(RemoteTerminalStreamEvent(type = "exit", exitCode = exitCode))
                eventsChannel.close()
                jobs.forEach { it.cancel() }
            }
        }

        // Start collecting route events before sending terminal.subscribe so nothing emitted
        // right after route_ok is dropped before downstream collects.
        val eventsJob = scope.launch {
            transport.remoteEvents.collect { remoteEvent ->
                val activeRoute = routeIdRef.get() ?: return@collect
                if (remoteEvent.routeId != activeRoute || terminated.get()) return@collect
                val eventObj = remoteEvent.event
                val type = eventObj["type"]?.jsonPrimitive?.contentOrNull ?: return@collect
                when (type) {
                    "terminal_event" -> {
                        val tid = eventObj["terminalId"]?.jsonPrimitive?.contentOrNull
                        if (tid != null && tid != terminalId) return@collect
                        val kind = eventObj["kind"]?.jsonPrimitive?.contentOrNull ?: return@collect
                        when (kind) {
                            "chunk" -> {
                                val data = eventObj["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                if (data.isNotEmpty()) {
                                    eventsChannel.send(RemoteTerminalStreamEvent(type = "chunk", data = data))
                                }
                            }
                            "exit" -> {
                                val code = eventObj["exitCode"]?.jsonPrimitive?.intOrNull ?: -1
                                terminateWithExit(code)
                            }
                        }
                    }
                    "agent_settled" -> terminateWithExit(-1)
                }
            }
        }
        jobs += eventsJob

        val closuresJob = scope.launch {
            transport.streamClosures.collect { closure ->
                val activeRoute = routeIdRef.get() ?: return@collect
                val closedForThis = when (closure) {
                    is RemoteStreamClosed.TransportDisconnected -> true
                    is RemoteStreamClosed.PeerOffline -> closure.deviceId == deviceId
                    is RemoteStreamClosed.PeerReconnected -> closure.deviceId == deviceId
                    is RemoteStreamClosed.RouteRejected -> closure.routeId == activeRoute
                }
                if (closedForThis) terminateWithExit(-1)
            }
        }
        jobs += closuresJob

        val params = buildJsonObject {
            put("terminalId", terminalId)
            put("includeHistory", includeHistory)
        }
        val outcome = transport.callWithOutcome(
            to = deviceId,
            method = "terminal.subscribe",
            params = params,
            onRouteId = { rid -> routeIdRef.set(rid) },
        )
        return when (outcome) {
            is RemoteCallOutcome.Ok -> {
                val res = outcome.result
                val history = (res?.get("history") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val alive = (res?.get("alive") as? JsonPrimitive)?.booleanOrNull ?: true
                val exitCode = (res?.get("exitCode") as? JsonPrimitive)?.intOrNull
                val assignedRoute = routeIdRef.get().orEmpty()
                RemoteTerminalResult.Ok(
                    RemoteTerminalSubscription(
                        terminalId = terminalId,
                        routeId = assignedRoute,
                        initialHistory = history,
                        alive = alive,
                        exitCode = exitCode,
                        events = eventsChannel.receiveAsFlow(),
                        cancel = {
                            val wasAlreadyTerminated = !terminated.compareAndSet(false, true)
                            eventsChannel.close()
                            jobs.forEach { it.cancel() }
                            if (!wasAlreadyTerminated) {
                                runCatching {
                                    transport.callWithOutcome(
                                        to = deviceId,
                                        method = "terminal.unsubscribe",
                                        params = buildJsonObject { put("terminalId", terminalId) },
                                    )
                                }
                            }
                        },
                    ),
                )
            }
            is RemoteCallOutcome.Failed -> {
                terminated.set(true)
                eventsChannel.close()
                jobs.forEach { it.cancel() }
                RemoteTerminalResult.Error(outcome.error.code, outcome.error.message)
            }
        }
    }

    suspend fun input(deviceId: String, terminalId: String, data: String): RemoteTerminalResult<Unit> {
        if (!supportsRemoteTerminal(deviceId)) {
            return RemoteTerminalResult.Error(CODE_UNSUPPORTED, "peer does not support remote terminal")
        }
        val params = buildJsonObject {
            put("terminalId", terminalId)
            put("data", data)
        }
        return mapUnitOutcome(transport.callWithOutcome(to = deviceId, method = "terminal.input", params = params))
    }

    suspend fun resize(deviceId: String, terminalId: String, cols: Int, rows: Int): RemoteTerminalResult<Unit> {
        if (!supportsRemoteTerminal(deviceId)) {
            return RemoteTerminalResult.Error(CODE_UNSUPPORTED, "peer does not support remote terminal")
        }
        val params = buildJsonObject {
            put("terminalId", terminalId)
            put("cols", cols)
            put("rows", rows)
        }
        return mapUnitOutcome(transport.callWithOutcome(to = deviceId, method = "terminal.resize", params = params))
    }

    suspend fun close(deviceId: String, terminalId: String): RemoteTerminalResult<Unit> {
        if (!supportsRemoteTerminal(deviceId)) {
            return RemoteTerminalResult.Error(CODE_UNSUPPORTED, "peer does not support remote terminal")
        }
        val params = buildJsonObject { put("terminalId", terminalId) }
        return mapUnitOutcome(transport.callWithOutcome(to = deviceId, method = "terminal.close", params = params))
    }

    private fun mapUnitOutcome(outcome: RemoteCallOutcome): RemoteTerminalResult<Unit> = when (outcome) {
        is RemoteCallOutcome.Ok -> RemoteTerminalResult.Ok(Unit)
        is RemoteCallOutcome.Failed -> RemoteTerminalResult.Error(outcome.error.code, outcome.error.message)
    }

    private fun parseSnapshot(obj: JsonObject): RemoteTerminalSnapshot? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
        return RemoteTerminalSnapshot(
            id = id,
            botId = obj["botId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            cwd = obj["cwd"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            shell = obj["shell"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            alive = obj["alive"]?.jsonPrimitive?.booleanOrNull ?: false,
            exitCode = obj["exitCode"]?.jsonPrimitive?.intOrNull,
            createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            history = obj["history"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    companion object {
        const val CAPABILITY_REMOTE_TERMINAL = "remote-terminal"
        const val CODE_UNSUPPORTED = "remote_terminal_unsupported"
    }
}
