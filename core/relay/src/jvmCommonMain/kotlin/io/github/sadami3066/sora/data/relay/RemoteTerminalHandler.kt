package io.github.sadami3066.sora.data.relay

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class RemoteTerminalSnapshot(
    val id: String,
    val botId: String = "",
    val cwd: String,
    val shell: String,
    val alive: Boolean,
    val exitCode: Int? = null,
    val createdAt: Long,
    val history: String = "",
)

data class RemoteTerminalOutput(
    val kind: String, // "chunk" | "exit"
    val data: String = "",
    val exitCode: Int? = null,
)

interface RemoteTerminalBackend {
    fun list(botId: String?, cwd: String?): List<RemoteTerminalSnapshot>
    suspend fun open(botId: String?, cwd: String?, fresh: Boolean, cols: Int?, rows: Int?): RemoteTerminalSnapshot
    fun snapshot(terminalId: String): RemoteTerminalSnapshot?
    fun events(terminalId: String): Flow<RemoteTerminalOutput>?
    fun attachSubscriber(terminalId: String)
    fun detachSubscriber(terminalId: String)
    fun writeInput(terminalId: String, data: String): Boolean
    fun resize(terminalId: String, cols: Int, rows: Int): Boolean
    fun close(terminalId: String): Boolean
}

class RemoteTerminalHandler(
    private val backend: RemoteTerminalBackend,
    private val send: (JsonObject) -> Boolean,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private class SubscriptionEntry(
        val routeId: String,
        val deviceId: String,
        val terminalId: String,
        val seq: AtomicLong = AtomicLong(0L),
        val finished: AtomicBoolean = AtomicBoolean(false),
        var job: Job? = null,
    )

    private val subscriptions = ConcurrentHashMap<String, SubscriptionEntry>()

    suspend fun handle(frame: RelayServerFrame.Route) {
        try {
            when (frame.method) {
                "terminal.list" -> handleList(frame)
                "terminal.open" -> handleOpen(frame)
                "terminal.subscribe" -> handleSubscribe(frame)
                "terminal.unsubscribe" -> handleUnsubscribe(frame)
                "terminal.input" -> handleInput(frame)
                "terminal.resize" -> handleResize(frame)
                "terminal.close" -> handleClose(frame)
                else -> send(RelayFrames.routeError(frame.id, "bad_request", "unknown terminal method ${frame.method}"))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (notFound: NoSuchElementException) {
            send(RelayFrames.routeError(frame.id, "not_found", notFound.message ?: "terminal not found"))
        } catch (illegal: IllegalArgumentException) {
            send(RelayFrames.routeError(frame.id, "bad_request", illegal.message ?: "invalid terminal request"))
        } catch (err: Exception) {
            send(RelayFrames.routeError(frame.id, "internal", err.message ?: "terminal operation failed"))
        }
    }

    fun onPeerOffline(deviceId: String) {
        if (deviceId.isBlank()) return
        val targets = subscriptions.values.filter { it.deviceId == deviceId }
        for (entry in targets) {
            stopSubscription(entry, sendExitAndSettle = false, exitCode = null)
        }
    }

    fun onRouteRejected(routeId: String) {
        val entry = subscriptions[routeId] ?: return
        stopSubscription(entry, sendExitAndSettle = false, exitCode = null)
    }

    fun reset() {
        val all = subscriptions.values.toList()
        for (entry in all) {
            stopSubscription(entry, sendExitAndSettle = false, exitCode = null)
        }
        subscriptions.clear()
    }

    private fun handleList(frame: RelayServerFrame.Route) {
        val botId = frame.params.str("botId")
        val cwd = frame.params.str("cwd")
        val items = backend.list(botId = botId, cwd = cwd)
        send(
            RelayFrames.routeOk(
                frame.id,
                buildJsonObject {
                    put(
                        "terminals",
                        JsonArray(items.map { it.toJson(includeHistory = false) }),
                    )
                },
            ),
        )
    }

    private suspend fun handleOpen(frame: RelayServerFrame.Route) {
        val botId = frame.params.str("botId")
        val cwd = frame.params.str("cwd")
        val fresh = frame.params.bool("fresh") ?: false
        val cols = frame.params.intVal("cols")
        val rows = frame.params.intVal("rows")
        val created = backend.open(botId = botId, cwd = cwd, fresh = fresh, cols = cols, rows = rows)
        send(
            RelayFrames.routeOk(
                frame.id,
                buildJsonObject {
                    put("terminal", created.toJson(includeHistory = true))
                },
            ),
        )
    }

    private fun handleSubscribe(frame: RelayServerFrame.Route) {
        val terminalId = frame.params.str("terminalId")
            ?: throw IllegalArgumentException("terminalId is required")
        val includeHistory = frame.params.bool("includeHistory") ?: true
        val snap = backend.snapshot(terminalId)
        val eventsFlow = backend.events(terminalId)
        if (snap == null || eventsFlow == null) {
            send(RelayFrames.routeError(frame.id, "not_found", "terminal not found: $terminalId"))
            return
        }

        // Cancel any prior subscription for the same peer + terminalId cleanly.
        val existing = subscriptions.values.filter {
            it.deviceId == frame.from && it.terminalId == terminalId && it.routeId != frame.id
        }
        for (old in existing) {
            stopSubscription(old, sendExitAndSettle = true, exitCode = null)
        }

        backend.attachSubscriber(terminalId)
        val entry = SubscriptionEntry(
            routeId = frame.id,
            deviceId = frame.from,
            terminalId = terminalId,
        )
        subscriptions[frame.id] = entry

        val historyText = if (includeHistory) capUtf8Tail(snap.history, MAX_INITIAL_HISTORY_BYTES) else ""
        val ok = send(
            RelayFrames.routeOk(
                frame.id,
                buildJsonObject {
                    put("terminalId", terminalId)
                    put("subscribed", true)
                    put("alive", snap.alive)
                    snap.exitCode?.let { put("exitCode", it) }
                    put("history", historyText)
                },
            ),
        )
        if (!ok) {
            subscriptions.remove(frame.id, entry)
            backend.detachSubscriber(terminalId)
            return
        }

        if (!snap.alive) {
            finishSubscriptionWithExit(entry, snap.exitCode ?: -1)
            return
        }

        entry.job = scope.launch(io) {
            val outChannel = Channel<RemoteTerminalOutput>(capacity = 256)
            val collectorJob = launch {
                try {
                    eventsFlow.transformWhile { ev ->
                        emit(ev)
                        ev.kind != "exit"
                    }.collect { ev ->
                        outChannel.send(ev)
                    }
                } finally {
                    outChannel.close()
                }
            }
            val pending = StringBuilder()
            var sawExit = false
            var finalExitCode: Int? = null
            try {
                while (true) {
                    val ev = if (pending.isEmpty()) {
                        outChannel.receiveCatching().getOrNull() ?: break
                    } else {
                        withTimeoutOrNull(COALESCE_WINDOW_MS) {
                            outChannel.receiveCatching().getOrNull()
                        }
                    }
                    if (ev == null) {
                        if (pending.isNotEmpty()) {
                            if (!sendCoalescedChunks(entry, pending.toString())) break
                            pending.setLength(0)
                        }
                        if (outChannel.isClosedForReceive) break
                        continue
                    }
                    when (ev.kind) {
                        "chunk" -> {
                            if (ev.data.isNotEmpty()) {
                                pending.append(ev.data)
                                if (pending.length >= COALESCE_MAX_CHARS) {
                                    if (!sendCoalescedChunks(entry, pending.toString())) break
                                    pending.setLength(0)
                                }
                            }
                        }
                        "exit" -> {
                            sawExit = true
                            finalExitCode = ev.exitCode
                            if (pending.isNotEmpty()) {
                                sendCoalescedChunks(entry, pending.toString())
                                pending.setLength(0)
                            }
                            break
                        }
                    }
                }
                if (pending.isNotEmpty()) {
                    sendCoalescedChunks(entry, pending.toString())
                    pending.setLength(0)
                }
                if (entry.finished.compareAndSet(false, true)) {
                    val code = if (sawExit) finalExitCode ?: -1 else backend.snapshot(terminalId)?.exitCode ?: -1
                    send(
                        RelayFrames.routeEvent(
                            entry.routeId,
                            entry.seq.incrementAndGet(),
                            RelayFrames.terminalEvent(terminalId = terminalId, kind = "exit", exitCode = code),
                        ),
                    )
                    send(
                        RelayFrames.routeEvent(
                            entry.routeId,
                            entry.seq.incrementAndGet(),
                            buildJsonObject { put("type", "agent_settled") },
                        ),
                    )
                }
            } finally {
                collectorJob.cancel()
                outChannel.close()
                subscriptions.remove(entry.routeId, entry)
                backend.detachSubscriber(terminalId)
            }
        }
    }

    private fun handleUnsubscribe(frame: RelayServerFrame.Route) {
        val terminalId = frame.params.str("terminalId")
            ?: throw IllegalArgumentException("terminalId is required")
        val matching = subscriptions.values.filter { it.deviceId == frame.from && it.terminalId == terminalId }
        for (entry in matching) {
            stopSubscription(entry, sendExitAndSettle = true, exitCode = null)
        }
        send(RelayFrames.routeOk(frame.id, buildJsonObject { put("ok", true) }))
    }

    private fun handleInput(frame: RelayServerFrame.Route) {
        val terminalId = frame.params.str("terminalId")
            ?: throw IllegalArgumentException("terminalId is required")
        val data = frame.params["data"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("data is required")
        val ok = backend.writeInput(terminalId, data)
        if (!ok) {
            send(RelayFrames.routeError(frame.id, "not_found", "terminal is closed or not found"))
        } else {
            send(RelayFrames.routeOk(frame.id, buildJsonObject { put("ok", true) }))
        }
    }

    private fun handleResize(frame: RelayServerFrame.Route) {
        val terminalId = frame.params.str("terminalId")
            ?: throw IllegalArgumentException("terminalId is required")
        val cols = frame.params.intVal("cols") ?: throw IllegalArgumentException("cols is required")
        val rows = frame.params.intVal("rows") ?: throw IllegalArgumentException("rows is required")
        val ok = backend.resize(terminalId, cols, rows)
        if (!ok) {
            send(RelayFrames.routeError(frame.id, "not_found", "terminal is closed or not found"))
        } else {
            send(RelayFrames.routeOk(frame.id, buildJsonObject { put("ok", true) }))
        }
    }

    private fun handleClose(frame: RelayServerFrame.Route) {
        val terminalId = frame.params.str("terminalId")
            ?: throw IllegalArgumentException("terminalId is required")
        val ok = backend.close(terminalId)
        val matching = subscriptions.values.filter { it.terminalId == terminalId }
        for (entry in matching) {
            stopSubscription(entry, sendExitAndSettle = true, exitCode = -1)
        }
        if (!ok) {
            send(RelayFrames.routeError(frame.id, "not_found", "terminal not found: $terminalId"))
        } else {
            send(RelayFrames.routeOk(frame.id, buildJsonObject { put("ok", true) }))
        }
    }

    private fun finishSubscriptionWithExit(entry: SubscriptionEntry, exitCode: Int) {
        try {
            if (entry.finished.compareAndSet(false, true)) {
                send(
                    RelayFrames.routeEvent(
                        entry.routeId,
                        entry.seq.incrementAndGet(),
                        RelayFrames.terminalEvent(terminalId = entry.terminalId, kind = "exit", exitCode = exitCode),
                    ),
                )
                send(
                    RelayFrames.routeEvent(
                        entry.routeId,
                        entry.seq.incrementAndGet(),
                        buildJsonObject { put("type", "agent_settled") },
                    ),
                )
            }
        } finally {
            subscriptions.remove(entry.routeId, entry)
            backend.detachSubscriber(entry.terminalId)
        }
    }

    private fun stopSubscription(entry: SubscriptionEntry, sendExitAndSettle: Boolean, exitCode: Int?) {
        subscriptions.remove(entry.routeId, entry)
        val firstFinish = entry.finished.compareAndSet(false, true)
        entry.job?.cancel()
        if (sendExitAndSettle && firstFinish) {
            if (exitCode != null) {
                send(
                    RelayFrames.routeEvent(
                        entry.routeId,
                        entry.seq.incrementAndGet(),
                        RelayFrames.terminalEvent(terminalId = entry.terminalId, kind = "exit", exitCode = exitCode),
                    ),
                )
            }
            send(
                RelayFrames.routeEvent(
                    entry.routeId,
                    entry.seq.incrementAndGet(),
                    buildJsonObject { put("type", "agent_settled") },
                ),
            )
        }
    }

    private fun sendCoalescedChunks(entry: SubscriptionEntry, rawText: String): Boolean {
        if (entry.finished.get() || rawText.isEmpty()) return !entry.finished.get()
        var offset = 0
        while (offset < rawText.length) {
            val end = minOf(rawText.length, offset + COALESCE_MAX_CHARS)
            val piece = rawText.substring(offset, end)
            val sent = send(
                RelayFrames.routeEvent(
                    entry.routeId,
                    entry.seq.incrementAndGet(),
                    RelayFrames.terminalEvent(terminalId = entry.terminalId, kind = "chunk", data = piece),
                ),
            )
            if (!sent) return false
            offset = end
        }
        return true
    }

    private fun RemoteTerminalSnapshot.toJson(includeHistory: Boolean): JsonObject = buildJsonObject {
        put("id", id)
        put("botId", botId)
        put("cwd", cwd)
        put("shell", shell)
        put("alive", alive)
        exitCode?.let { put("exitCode", it) }
        put("createdAt", createdAt)
        put("history", if (includeHistory) capUtf8Tail(history, MAX_INITIAL_HISTORY_BYTES) else "")
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.bool(key: String): Boolean? =
        this[key]?.jsonPrimitive?.booleanOrNull

    private fun JsonObject.intVal(key: String): Int? =
        this[key]?.jsonPrimitive?.intOrNull

    private companion object {
        private const val COALESCE_WINDOW_MS = 20L
        private const val COALESCE_MAX_CHARS = 32 * 1024
        private const val MAX_INITIAL_HISTORY_BYTES = 256 * 1024

        private fun capUtf8Tail(text: String, maxBytes: Int): String {
            if (text.isEmpty()) return ""
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (bytes.size <= maxBytes) return text
            var start = bytes.size - maxBytes
            while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) {
                start += 1
            }
            return String(bytes, start, bytes.size - start, Charsets.UTF_8)
        }
    }
}
