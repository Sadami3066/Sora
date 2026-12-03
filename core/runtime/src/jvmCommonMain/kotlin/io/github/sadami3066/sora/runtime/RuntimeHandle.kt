package io.github.sadami3066.sora.runtime

import kotlinx.serialization.json.JsonObject

internal class RuntimeHandle(
    val engine: SessionEngine,
    val session: SessionHandle,
    val cwd: String,
    val state: SessionCommandPlane.SessionState,
    val botId: String? = null,
    onPendingChange: ((PendingInputs.Snapshot) -> Unit)? = null,
) {
    val pending = PendingInputs(onPendingChange)

    var unsubscribe: (() -> Unit)? = null

    @Volatile
    var lastActiveAt: Long = System.currentTimeMillis()

    @Volatile
    var activity: RuntimeActivity? = null

    @Volatile
    var lastTerminalError: String? = null

    @Volatile
    var lastTerminalStatus: RunStatus? = null

    private val streamLock = Any()
    private val liveText = StringBuilder()
    private val liveReasoning = StringBuilder()
    private val liveTools = LinkedHashMap<String, ToolTrace>()
    private var liveToolSeq = 0L

    fun touch(now: Long = System.currentTimeMillis()) {
        lastActiveAt = now
    }

    fun resetLiveStream() {
        lastTerminalError = null
        lastTerminalStatus = null
        synchronized(streamLock) {
            liveText.setLength(0)
            liveReasoning.setLength(0)
            liveTools.clear()
            liveToolSeq = 0L
        }
    }

    fun appendLiveText(delta: String) {
        if (delta.isEmpty()) return
        synchronized(streamLock) {
            if (liveText.length < MAX_LIVE_BUFFER_CHARS) {
                val remain = MAX_LIVE_BUFFER_CHARS - liveText.length
                liveText.append(if (delta.length <= remain) delta else delta.substring(0, remain))
            }
        }
    }

    fun appendLiveReasoning(delta: String) {
        if (delta.isEmpty()) return
        synchronized(streamLock) {
            if (liveReasoning.length < MAX_LIVE_BUFFER_CHARS) {
                val remain = MAX_LIVE_BUFFER_CHARS - liveReasoning.length
                liveReasoning.append(if (delta.length <= remain) delta else delta.substring(0, remain))
            }
        }
    }

    fun recordLiveToolStart(
        callId: String,
        name: String,
        arguments: Map<String, String> = emptyMap(),
        startedAt: Long = System.currentTimeMillis(),
        rawArguments: JsonObject? = null,
    ) {
        val key = callId.ifBlank { "tool:${++liveToolSeq}" }
        synchronized(streamLock) {
            val existing = liveTools[key]
            liveTools[key] = if (existing != null) {
                existing.copy(
                    name = name.ifBlank { existing.name },
                    arguments = if (arguments.isNotEmpty()) arguments else existing.arguments,
                    rawArguments = rawArguments ?: existing.rawArguments,
                    status = ToolActivityStatus.RUNNING,
                )
            } else {
                ToolTrace(
                    id = ++liveToolSeq,
                    name = name,
                    arguments = arguments,
                    status = ToolActivityStatus.RUNNING,
                    toolCallId = callId,
                    startedAt = startedAt,
                    rawArguments = rawArguments,
                )
            }
        }
    }

    fun recordLiveToolFinish(
        callId: String,
        name: String,
        result: String,
        isError: Boolean,
        durationMs: Long,
        payload: ToolResultPayload?,
        details: JsonObject?,
    ) {
        val key = callId.ifBlank { return }
        synchronized(streamLock) {
            val existing = liveTools[key]
            val trace = (existing ?: ToolTrace(
                id = ++liveToolSeq,
                name = name,
                arguments = emptyMap(),
                toolCallId = callId,
                startedAt = System.currentTimeMillis(),
            )).copy(
                status = if (isError) ToolActivityStatus.FAILED else ToolActivityStatus.DONE,
                output = if (isError) null else result,
                error = if (isError) result else null,
                durationMs = durationMs,
                resultPayload = payload,
                resultDetails = details,
            )
            liveTools[key] = trace
        }
    }

    fun hadLiveToolCalls(): Boolean = synchronized(streamLock) { liveTools.isNotEmpty() }

    fun snapshotLiveRun(runId: String, startedAt: Long): ActiveRunSnapshot = synchronized(streamLock) {
        ActiveRunSnapshot(
            runId = runId,
            startedAt = startedAt,
            text = liveText.toString(),
            reasoning = liveReasoning.toString(),
            activity = activity,
            tools = liveTools.values.toList(),
        )
    }

    private companion object {
        const val MAX_LIVE_BUFFER_CHARS = 128 * 1024
    }
}
