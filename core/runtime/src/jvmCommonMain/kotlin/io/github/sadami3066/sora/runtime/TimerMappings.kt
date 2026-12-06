package io.github.sadami3066.sora.runtime

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

fun SuperTimerSaveRequest.toTimerTrigger(): TimerTrigger =
    parseWireTimerTrigger(triggerType, date, time, days, cronExpression)

fun SuperTimerItem.toTimerTrigger(): TimerTrigger =
    parseWireTimerTrigger(triggerType, date, time, days, cronExpression)

fun TimerTrigger.toSuperTimerSaveRequest(
    name: String,
    prompt: String,
    enabled: Boolean,
    targetBotId: String,
    targetMemberBotRefs: List<String> = emptyList(),
): SuperTimerSaveRequest = when (this) {
    is TimerTrigger.Once -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "once",
        date = date.toString(),
        time = time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
    )
    is TimerTrigger.Daily -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "daily",
        time = time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
    )
    is TimerTrigger.Weekly -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "weekly",
        days = days.map { it.value }.sorted(),
        time = time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
    )
    is TimerTrigger.Cron -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "cron",
        cronExpression = expression,
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
    )
}

private fun parseWireTimerTrigger(
    triggerType: String,
    date: String?,
    time: String?,
    days: List<Int>,
    cronExpression: String?,
): TimerTrigger = when (triggerType.trim().lowercase(Locale.ROOT)) {
    "once" -> TimerTrigger.Once(
        date = LocalDate.parse(date?.trim().orEmpty()),
        time = LocalTime.parse(time?.trim().orEmpty()),
    )
    "daily" -> TimerTrigger.Daily(LocalTime.parse(time?.trim().orEmpty()))
    "weekly" -> TimerTrigger.Weekly(
        days = days.map { DayOfWeek.of(it) }.toSet(),
        time = LocalTime.parse(time?.trim().orEmpty()),
    )
    "cron" -> TimerTrigger.Cron(cronExpression?.trim().orEmpty())
    else -> throw IllegalArgumentException("Invalid triggerType: $triggerType")
}

fun Timer.toSuperTimerItem(): SuperTimerItem = when (val tr = trigger) {
    is TimerTrigger.Once -> SuperTimerItem(
        id = id,
        name = name,
        prompt = prompt,
        triggerType = "once",
        date = tr.date.toString(),
        time = tr.time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
        nextRunAt = nextRunAt,
        lastDeliveredAt = lastDeliveredAt,
        lastError = lastError?.name,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
    is TimerTrigger.Daily -> SuperTimerItem(
        id = id,
        name = name,
        prompt = prompt,
        triggerType = "daily",
        time = tr.time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
        nextRunAt = nextRunAt,
        lastDeliveredAt = lastDeliveredAt,
        lastError = lastError?.name,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
    is TimerTrigger.Weekly -> SuperTimerItem(
        id = id,
        name = name,
        prompt = prompt,
        triggerType = "weekly",
        days = tr.days.map { it.value }.sorted(),
        time = tr.time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
        nextRunAt = nextRunAt,
        lastDeliveredAt = lastDeliveredAt,
        lastError = lastError?.name,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
    is TimerTrigger.Cron -> SuperTimerItem(
        id = id,
        name = name,
        prompt = prompt,
        triggerType = "cron",
        cronExpression = tr.expression,
        enabled = enabled,
        targetBotId = targetBotId,
        targetMemberBotRefs = targetMemberBotRefs,
        nextRunAt = nextRunAt,
        lastDeliveredAt = lastDeliveredAt,
        lastError = lastError?.name,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
