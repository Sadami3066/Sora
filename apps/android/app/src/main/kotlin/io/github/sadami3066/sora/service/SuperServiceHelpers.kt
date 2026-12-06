package io.github.sadami3066.sora.service

import io.github.sadami3066.sora.conversation.ActiveRunView
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.BotDispatchRecord
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.SuperThreadState
import io.github.sadami3066.sora.runtime.isActive

internal fun formatDispatchedBotTitle(
    botName: String,
    deviceName: String = "",
): String {
    val bot = botName.trim()
    val device = deviceName.trim()
    return when {
        bot.isNotEmpty() && device.isNotEmpty() -> "$bot · $device"
        bot.isNotEmpty() -> bot
        device.isNotEmpty() -> device
        else -> NotificationCenter.SUPER_DISPLAY_TITLE
    }
}

internal fun dispatchTargetSessionId(
    dispatch: BotDispatchRecord,
    selfDeviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
): String = if (dispatch.isOnDevice(selfDeviceId)) {
    AgentRuntime.botSessionId(dispatch.botId)
} else {
    dispatch.botRef
}

internal fun buildSuperActiveRuns(
    thread: SuperThreadState,
    dispatches: List<BotDispatchRecord>,
    selfDeviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    nowMs: () -> Long = System::currentTimeMillis,
): Map<String, ActiveRunView> {
    val map = LinkedHashMap<String, ActiveRunView>()
    if (thread.busy) {
        val toolName = thread.activeToolText?.takeIf { it.isNotBlank() }
        val activity = if (toolName != null) RuntimeActivity.RunningTool(toolName) else RuntimeActivity.Thinking
        val startedAt = thread.messages.lastOrNull()?.startedAt?.takeIf { it > 0L } ?: nowMs()
        map[SuperRuntime.SUPER_THREAD_SESSION_ID] = ActiveRunView(
            sessionId = SuperRuntime.SUPER_THREAD_SESSION_ID,
            title = NotificationCenter.SUPER_DISPLAY_TITLE,
            activity = activity,
            startedAt = startedAt,
        )
    }
    dispatches.filter { it.status.isActive }.forEach { dispatch ->
        val targetId = dispatchTargetSessionId(dispatch, selfDeviceId)
        val step = dispatch.activeStepText?.takeIf { it.isNotBlank() }
        val activity = if (step != null) RuntimeActivity.RunningTool(step) else RuntimeActivity.Thinking
        val deviceLabel = if (dispatch.isOnDevice(selfDeviceId)) "" else dispatch.deviceName
        map[targetId] = ActiveRunView(
            sessionId = targetId,
            title = formatDispatchedBotTitle(dispatch.botName, deviceLabel),
            activity = activity,
            startedAt = dispatch.updatedAt.takeIf { it > 0L } ?: dispatch.startedAt,
        )
    }
    return map
}

internal fun buildSuperPendingQuestions(
    thread: SuperThreadState,
    pendingBotQuestions: List<PendingQuestion>,
): List<PendingQuestion> {
    val superQ = thread.pendingQuestion?.copy(sessionId = SuperRuntime.SUPER_THREAD_SESSION_ID)
    return listOfNotNull(superQ) + pendingBotQuestions
}
