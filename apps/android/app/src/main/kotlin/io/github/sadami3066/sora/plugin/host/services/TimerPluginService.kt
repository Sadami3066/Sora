package io.github.sadami3066.sora.plugin.host.services

import io.github.sadami3066.sora.plugin.api.TimerInfo
import io.github.sadami3066.sora.plugin.api.TimerRequest
import io.github.sadami3066.sora.plugin.api.TimerService
import io.github.sadami3066.sora.plugin.api.TimerTrigger as PluginTrigger
import io.github.sadami3066.sora.plugin.api.TimerTriggerKind
import io.github.sadami3066.sora.plugin.api.timerCron
import io.github.sadami3066.sora.plugin.api.timerOnce
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerService as RuntimeTimerService
import io.github.sadami3066.sora.runtime.TimerTrigger as RuntimeTrigger
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.StateFlow

internal class TimerPluginService(
    private val timers: RuntimeTimerService,
    private val sessions: ConversationQueries?,
    private val activeSessionId: StateFlow<String?>?,
) : TimerService {
    override suspend fun schedule(request: TimerRequest): TimerInfo? {
        val requested = request.sessionId ?: activeSessionId?.value
            ?: throw IllegalStateException("no active session; pass sessionId explicitly")
        val targetBotId = when (requested) {
            SuperRuntime.SUPER_THREAD_SESSION_ID, SuperRuntime.SORA_TIMER_TARGET -> SuperRuntime.SORA_TIMER_TARGET
            else -> {
                val botId = sessions?.botIdForSession(requested)
                    ?: AgentRuntime.parseBotSessionId(requested)
                    ?: requested
                val bot = sessions?.workspaces()?.firstOrNull { it.id == botId && it.remote == null }
                    ?: throw IllegalStateException("bot not found: $requested")
                bot.id
            }
        }
        val created = timers.create(
            name = request.name,
            prompt = request.prompt,
            trigger = request.trigger.toRuntimeTrigger(),
            enabled = request.enabled,
            targetBotId = targetBotId,
        )
        return created.toPluginInfo()
    }

    override suspend fun list(): List<TimerInfo> = timers.list().map { it.toPluginInfo() }

    override suspend fun cancel(id: String): Boolean = timers.delete(id)

    private fun PluginTrigger.toRuntimeTrigger(): RuntimeTrigger = when (kind) {
        TimerTriggerKind.ONCE -> {
            val millis = epochMillis ?: throw IllegalArgumentException("timer trigger is missing epochMillis")
            val dateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), systemZone())
            RuntimeTrigger.Once(dateTime.toLocalDate(), dateTime.toLocalTime())
        }

        TimerTriggerKind.CRON -> RuntimeTrigger.Cron(
            expression ?: throw IllegalArgumentException("timer trigger is missing cron expression"),
        )

        else -> throw IllegalArgumentException("unsupported timer trigger: $kind")
    }

    private fun Timer.toPluginInfo(): TimerInfo = TimerInfo(
        id = id,
        name = name,
        prompt = prompt,
        trigger = trigger.toPluginTrigger(),
        sessionId = if (targetBotId == SuperRuntime.SORA_TIMER_TARGET) {
            SuperRuntime.SUPER_THREAD_SESSION_ID
        } else {
            AgentRuntime.botSessionId(targetBotId)
        },
        enabled = enabled,
        nextRunAt = nextRunAt,
        lastError = lastError?.name,
    )

    private fun RuntimeTrigger.toPluginTrigger(): PluginTrigger = when (this) {
        is RuntimeTrigger.Once -> {
            val epochMillis = ZonedDateTime.of(date, time, systemZone()).toInstant().toEpochMilli()
            timerOnce(epochMillis)
        }

        is RuntimeTrigger.Daily -> timerCron("${time.minute} ${time.hour} * * *")

        is RuntimeTrigger.Weekly -> {
            val daysPart = days.sortedBy { it.value }.joinToString(",") { day ->
                if (day.value == 7) "0" else day.value.toString()
            }.ifEmpty { "*" }
            timerCron("${time.minute} ${time.hour} * * $daysPart")
        }

        is RuntimeTrigger.Cron -> timerCron(expression)
    }

    private fun systemZone(): ZoneId = ZoneId.systemDefault()
}
