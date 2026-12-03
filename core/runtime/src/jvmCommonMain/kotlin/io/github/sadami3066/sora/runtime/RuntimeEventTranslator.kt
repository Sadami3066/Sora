package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.agent.AgentEvent
import io.github.sadami3066.sora.sdk.agent.AgentMessage
import io.github.sadami3066.sora.sdk.ai.TextDeltaEvent
import io.github.sadami3066.sora.sdk.ai.ToolCall
import io.github.sadami3066.sora.sdk.ai.ToolCallStartEvent
import io.github.sadami3066.sora.sdk.ai.ThinkingDeltaEvent
import io.github.sadami3066.sora.sdk.coding.session.SessionEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonObject

internal class RuntimeEventTranslator(
    private val sdkEvents: MutableSharedFlow<SessionSdkEvent>,
    private val emit: (RuntimeHandle, RuntimeEvent) -> Unit,
    private val emitActivity: (RuntimeHandle, String, RuntimeActivity?) -> Unit,
    private val emitTerminal: suspend (RuntimeHandle, String, String, RunStatus, String?) -> Unit,
    private val emitUsage: suspend (RuntimeHandle, String) -> Unit,
    private val admitQueuedInput: (RuntimeHandle, String, AgentMessage) -> Unit,
    private val onRunProgress: (RuntimeHandle, String, String, String?) -> Unit = { _, _, _, _ -> },
    private val onToolFinished: (
        handle: RuntimeHandle,
        runId: String,
        callId: String,
        toolName: String,
        rawArgsJson: String,
        resultText: String,
        isError: Boolean,
        details: JsonObject?,
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
) {
    suspend fun onSessionEvent(handle: RuntimeHandle, event: SessionEvent) {
        sdkEvents.tryEmit(SessionSdkEvent(handle.session.sessionId, event))
        val runId = handle.state.runId.orEmpty()
        val active = runId.isNotEmpty()
        when (event) {
            is SessionEvent.AgentEventReceived -> if (active) onAgentEvent(handle, runId, event.event)
            is SessionEvent.RetryScheduled -> if (active) {
                emitActivity(handle, runId, RuntimeActivity.Retrying(event.attempt))
            }

            is SessionEvent.RetrySucceeded -> if (active) {
                emitActivity(handle, runId, RuntimeActivity.Thinking)
            }

            is SessionEvent.RetryExhausted -> if (active) {
                emitTerminal(
                    handle,
                    runId,
                    handle.session.lastAssistantText().orEmpty(),
                    RunStatus.FAILED,
                    event.errorMessage.orEmpty(),
                )
            }

            is SessionEvent.CompactionStarted -> if (active) {
                emitActivity(handle, runId, RuntimeActivity.Compacting)
            }

            is SessionEvent.CompactionFinished -> {
                if (active) emitActivity(handle, runId, RuntimeActivity.Thinking)
                emit(handle, NoticeEvent(runId, TurnNotice.Compacted(event.tokensBefore, event.tokensAfter)))
                emitUsage(handle, runId)
            }

            is SessionEvent.CompactionFailed -> if (active) {
                emitActivity(handle, runId, RuntimeActivity.CompactionFailed)
            }

            is SessionEvent.SessionError -> if (active) {
                emitTerminal(
                    handle,
                    runId,
                    handle.session.lastAssistantText().orEmpty(),
                    RunStatus.FAILED,
                    event.message,
                )
            }

            is SessionEvent.McpServerStatusChanged -> logInfo(
                TAG,
                "mcp status ${event.name}=${event.status.state.name}/${event.status.toolCount}/${event.status.lastError.orEmpty()}",
            )

            else -> Unit
        }
    }

    suspend fun onAgentEvent(handle: RuntimeHandle, runId: String, event: AgentEvent) {
        when (event) {
            is AgentEvent.MessageStart -> {
                admitQueuedInput(handle, runId, event.message)
                emitActivity(handle, runId, RuntimeActivity.Thinking)
            }

            is AgentEvent.MessageUpdate -> when (val update = event.assistantMessageEvent) {
                is TextDeltaEvent -> {
                    handle.appendLiveText(update.delta)
                    emit(handle, RuntimeEvent.TextDelta(runId, update.delta))
                    emitActivity(handle, runId, RuntimeActivity.Thinking)
                }

                is ThinkingDeltaEvent -> {
                    handle.appendLiveReasoning(update.delta)
                    emit(handle, RuntimeEvent.ReasoningDelta(runId, update.delta))
                    emitActivity(handle, runId, RuntimeActivity.Thinking)
                }

                is ToolCallStartEvent -> {
                    val call = update.partial.content.getOrNull(update.contentIndex) as? ToolCall
                    if (call != null && call.id.isNotBlank() && call.name.isNotBlank()) {
                        val startedAt = System.currentTimeMillis()
                        handle.recordLiveToolStart(call.id, call.name, startedAt = startedAt)
                        emit(
                            handle,
                            RuntimeEvent.ToolCallStarted(
                                runId = runId,
                                callId = call.id,
                                name = call.name,
                                startedAt = startedAt,
                            ),
                        )
                        emitActivity(handle, runId, RuntimeActivity.RunningTool(call.name))
                    }
                }

                else -> Unit
            }

            is AgentEvent.ToolExecutionStart -> {
                val displayArgs = event.args.toDisplayArguments()
                val startedAt = System.currentTimeMillis()
                handle.recordLiveToolStart(event.toolCallId, event.toolName, displayArgs, startedAt, event.args)
                onRunProgress(handle, runId, "tool", event.toolName)
                emit(
                    handle,
                    RuntimeEvent.ToolStarted(
                        runId = runId,
                        callId = event.toolCallId,
                        name = event.toolName,
                        arguments = displayArgs,
                        startedAt = startedAt,
                        rawArguments = event.args,
                    ),
                )
                emitActivity(handle, runId, RuntimeActivity.RunningTool(event.toolName))
            }

            is AgentEvent.ToolExecutionEnd -> {
                val payload = event.result.toToolResultPayload()
                val resultText = payload.text()
                val details = event.result.details as? JsonObject
                handle.recordLiveToolFinish(
                    callId = event.toolCallId,
                    name = event.toolName,
                    result = resultText,
                    isError = event.isError,
                    durationMs = event.durationMs ?: 0L,
                    payload = payload,
                    details = details,
                )
                onToolFinished(
                    handle,
                    runId,
                    event.toolCallId,
                    event.toolName,
                    "{}",
                    resultText,
                    event.isError,
                    details,
                )
                onRunProgress(handle, runId, "thinking", event.toolName)
                emit(
                    handle,
                    RuntimeEvent.ToolFinished(
                        runId = runId,
                        callId = event.toolCallId,
                        name = event.toolName,
                        result = resultText,
                        isError = event.isError,
                        durationMs = event.durationMs,
                        payload = payload,
                        details = details,
                    ),
                )
                emitActivity(handle, runId, RuntimeActivity.Thinking)
                emitUsage(handle, runId)
            }

            else -> Unit
        }
    }
}
