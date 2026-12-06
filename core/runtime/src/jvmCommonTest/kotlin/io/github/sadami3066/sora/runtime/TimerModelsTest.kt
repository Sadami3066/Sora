package io.github.sadami3066.sora.runtime

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerModelsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 10, 23, 12, 0, 0, 0, zone)

    @Test
    fun onceFiresOnlyInTheFuture() {
        val future = TimerTrigger.Once(LocalDate.of(2026, 10, 24), LocalTime.of(9, 0)).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 24, 9, 0, 0, 0, zone), future)

        val past = TimerTrigger.Once(LocalDate.of(2026, 10, 22), LocalTime.of(9, 0)).nextRun(now)
        assertNull(past)
    }

    @Test
    fun onceIsStrictlyAfterNow() {
        val trigger = TimerTrigger.Once(now.toLocalDate(), now.toLocalTime())
        assertNull(trigger.nextRun(now))
    }

    @Test
    fun dailyMovesToNextDayWhenTimePassed() {
        val passed = TimerTrigger.Daily(LocalTime.of(9, 0)).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 24, 9, 0, 0, 0, zone), passed)

        val upcoming = TimerTrigger.Daily(LocalTime.of(13, 30)).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 23, 13, 30, 0, 0, zone), upcoming)

        val exactlyNow = TimerTrigger.Daily(now.toLocalTime()).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 24, 12, 0, 0, 0, zone), exactlyNow)
    }

    @Test
    fun weeklyPicksNextMatchingWeekday() {
        assertEquals(DayOfWeek.FRIDAY, now.dayOfWeek)

        val laterToday = TimerTrigger.Weekly(setOf(DayOfWeek.FRIDAY), LocalTime.of(18, 0)).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 23, 18, 0, 0, 0, zone), laterToday)

        val nextWeek = TimerTrigger.Weekly(setOf(DayOfWeek.FRIDAY), LocalTime.of(9, 0)).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 30, 9, 0, 0, 0, zone), nextWeek)

        val monday = TimerTrigger.Weekly(setOf(DayOfWeek.MONDAY), LocalTime.of(9, 0)).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 26, 9, 0, 0, 0, zone), monday)

        val multiple = TimerTrigger.Weekly(
            setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY),
            LocalTime.of(8, 0),
        ).nextRun(now)
        assertEquals(ZonedDateTime.of(2026, 10, 25, 8, 0, 0, 0, zone), multiple)
    }

    @Test
    fun emptyWeeklyDaysNeverFires() {
        assertNull(TimerTrigger.Weekly(emptySet(), LocalTime.of(9, 0)).nextRun(now))
    }

    @Test
    fun triggerJsonRoundTrip() {
        val triggers = listOf(
            TimerTrigger.Once(LocalDate.of(2026, 12, 1), LocalTime.of(9, 30)),
            TimerTrigger.Daily(LocalTime.of(7, 5)),
            TimerTrigger.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(18, 0)),
        )
        triggers.forEach { trigger ->
            assertEquals(trigger, timerTriggerFromJsonObject(trigger.toJsonObject()))
        }
    }

    @Test
    fun weeklyDaysAreStoredAsIsoNumbers() {
        val json = TimerTrigger.Weekly(
            setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
            LocalTime.of(9, 0),
        ).toJsonObject()
        val days = json["days"] as kotlinx.serialization.json.JsonArray
        assertEquals(listOf("1", "5"), days.map { (it as JsonPrimitive).content })
    }

    @Test
    fun timerJsonRoundTrip() {
        val timer = Timer(
            id = "timer-1",
            name = "Morning brief",
            prompt = "Summarize my notes",
            trigger = TimerTrigger.Daily(LocalTime.of(8, 0)),
            enabled = false,
            targetBotId = "home",
            nextRunAt = 1_800_000_000_000L,
            lastDeliveredAt = 1_700_000_000_000L,
            lastError = TimerError.DELIVERY_FAILED,
            createdAt = 100,
            updatedAt = 200,
        )
        assertEquals(timer, timerFromJsonObject(timer.toJsonObject()))
        assertEquals(ZonedDateTime.of(2026, 10, 24, 8, 0, 0, 0, zone), timer.nextRun(now))
    }

    @Test
    fun lastErrorIsStoredAsEnumName() {
        val timer = Timer(
            id = "id",
            name = "name",
            prompt = "prompt",
            trigger = TimerTrigger.Daily(LocalTime.of(8, 0)),
            targetBotId = "sora",
            lastError = TimerError.SESSION_MISSING,
        )
        val json = timer.toJsonObject()
        assertEquals("SESSION_MISSING", (json["lastError"] as JsonPrimitive).content)
        assertEquals(TimerError.SESSION_MISSING, timerFromJsonObject(json).lastError)
    }

    @Test
    fun missingOptionalFieldsDecodeAsNull() {
        val json = buildJsonObject {
            put("id", "id-1")
            put("name", "name")
            put("prompt", "prompt")
            put("trigger", TimerTrigger.Daily(LocalTime.of(8, 0)).toJsonObject())
            put("enabled", true)
            put("targetBotId", "home")
            put("createdAt", 1)
            put("updatedAt", 2)
        }
        val timer = timerFromJsonObject(json)
        assertNull(timer.nextRunAt)
        assertNull(timer.lastDeliveredAt)
        assertNull(timer.lastError)
    }

    @Test
    fun invalidJsonThrowsCorruptException() {
        val errors = listOf(
            runCatching { timerFromJsonObject(buildJsonObject { }) }.exceptionOrNull(),
            runCatching {
                timerFromJsonObject(
                    buildJsonObject {
                        put("id", "x")
                    },
                )
            }.exceptionOrNull(),
            runCatching { timerTriggerFromJsonObject(buildJsonObject { }) }.exceptionOrNull(),
            runCatching {
                timerTriggerFromJsonObject(
                    buildJsonObject {
                        put("type", "weekly")
                        put("time", "09:00")
                        put("days", buildJsonArray { add(JsonPrimitive(9)) })
                    },
                )
            }.exceptionOrNull(),
            runCatching {
                timerTriggerFromJsonObject(
                    buildJsonObject {
                        put("type", "weekly")
                        put("time", "09:00")
                        put("days", buildJsonArray { add(JsonPrimitive("MONDAY")) })
                    },
                )
            }.exceptionOrNull(),
            runCatching {
                timerFromJsonObject(
                    buildJsonObject {
                        put("id", "x")
                        put("name", "n")
                        put("prompt", "p")
                        put("trigger", TimerTrigger.Daily(LocalTime.of(8, 0)).toJsonObject())
                        put("enabled", true)
                        put("targetBotId", "sora")
                        put("lastError", "NOT_AN_ERROR")
                        put("createdAt", 1)
                        put("updatedAt", 2)
                    },
                )
            }.exceptionOrNull(),
        )
        assertTrue(errors.all { it is CorruptTimerDataException })
    }

    @Test
    fun cronPicksTheNextMatchingMinute() {
        assertEquals(
            ZonedDateTime.of(2026, 10, 26, 9, 0, 0, 0, zone),
            TimerTrigger.Cron("0 9 * * 1-5").nextRun(now),
        )
        assertEquals(
            ZonedDateTime.of(2026, 10, 23, 12, 15, 0, 0, zone),
            TimerTrigger.Cron("*/15 * * * *").nextRun(now),
        )
    }

    @Test
    fun validationRejectsInvalidTriggers() {
        assertNotNull(TimerTrigger.Weekly(emptySet(), LocalTime.of(9, 0)).validationError(now))
        assertNotNull(TimerTrigger.Cron("not a cron").validationError(now))
        assertNotNull(TimerTrigger.Cron("0 0 30 2 *").validationError(now))
        assertNull(TimerTrigger.Cron("0 9 * * 1-5").validationError(now))
    }

    @Test
    fun cronTriggerJsonRoundTrip() {
        val trigger = TimerTrigger.Cron("0 9 * * 1-5")
        assertEquals(trigger, timerTriggerFromJsonObject(trigger.toJsonObject()))
    }
}
