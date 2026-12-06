package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.runtime.testing.FakeAgentRuntime
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimerServiceTest {
    @Test
    fun deliversDueReminderIntoTargetBotConversation() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val created = fixture.timer(
                name = "写周报",
                prompt = "提交本周周报",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            assertEquals(1, fixture.runtime.deliveries.size)
            val delivery = fixture.runtime.deliveries.single()
            assertEquals("bot-1", delivery.botId)
            assertEquals("bot:bot-1", delivery.sessionId)
            assertEquals("写周报", delivery.reminder)
            assertEquals(
                "[Reminder] 写周报\nThis is a reminder you set; it is due now.\n\n提交本周周报",
                delivery.text,
            )
            assertEquals(listOf("bot-1"), fixture.runtime.openedBots)

            val updated = fixture.store.list().single()
            assertEquals(fixture.clock.millis(), updated.lastDeliveredAt)
            assertNull(updated.lastError)
            assertTrue(updated.enabled)
            assertEquals(fixture.epoch(2026, 10, 25, 9, 0), updated.nextRunAt)
            assertEquals(updated, fixture.service.timers.value.single())
            assertEquals(created.id, updated.id)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun batchesDueRemindersForTheSameTargetBot() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "甲",
                prompt = "a",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.timer(
                name = "乙",
                prompt = "b",
                trigger = TimerTrigger.Daily(LocalTime.of(10, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            assertEquals(1, fixture.runtime.deliveries.size)
            val delivery = fixture.runtime.deliveries.single()
            assertEquals("2 reminders", delivery.reminder)
            assertEquals(
                "[Reminder] 2 reminders\nThis is a reminder you set; it is due now.\n\n1. 甲\na\n\n2. 乙\nb",
                delivery.text,
            )
            val updated = fixture.store.list()
            assertEquals(2, updated.size)
            assertTrue(updated.all { it.lastDeliveredAt == fixture.clock.millis() })
            assertTrue(updated.all { it.nextRunAt != null })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun groupsDueRemindersByTargetBot() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "One",
                prompt = "first",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.timer(
                name = "Two",
                prompt = "second",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-2",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            assertEquals(2, fixture.runtime.deliveries.size)
            assertEquals(
                setOf("bot-1", "bot-2"),
                fixture.runtime.deliveries.map { it.botId }.toSet(),
            )
            assertTrue(fixture.runtime.deliveries.none { it.text.contains("reminders") })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun skipsDisabledTimers() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Paused",
                prompt = "paused",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
                enabled = false,
            )
            fixture.timer(
                name = "Active",
                prompt = "active",
                trigger = TimerTrigger.Daily(LocalTime.of(10, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            assertEquals(1, fixture.runtime.deliveries.size)
            assertTrue(fixture.runtime.deliveries.single().text.contains("Active"))
            val paused = fixture.store.list().first { it.name == "Paused" }
            assertFalse(paused.enabled)
            assertNull(paused.lastDeliveredAt)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun missingBotRecordsSessionMissingAndAdvances() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.registerBot("bot-existing")
            val created = fixture.timer(
                name = "Missing",
                prompt = "x",
                trigger = TimerTrigger.Once(LocalDate.of(2026, 10, 24), LocalTime.of(9, 0)),
                targetBotId = "bot-gone",
                registerWorkspace = false,
            )
            fixture.clock.advance(Duration.ofDays(2))
            fixture.service.deliverDue()

            assertTrue(fixture.runtime.deliveries.isEmpty())
            val updated = fixture.store.list().single()
            assertEquals(TimerError.SESSION_MISSING, updated.lastError)
            assertFalse(updated.enabled)
            assertNull(updated.nextRunAt)
            assertEquals(created.id, updated.id)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun openFailureRecordsOpenFailedAndAdvances() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Open fails",
                prompt = "x",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.runtime.openFailure = NoSuchElementException("bot not found")
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            val updated = fixture.store.list().single()
            assertEquals(TimerError.SESSION_MISSING, updated.lastError)
            assertEquals(fixture.epoch(2026, 10, 25, 9, 0), updated.nextRunAt)
            assertTrue(fixture.runtime.deliveries.isEmpty())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun deliveryFailureRecordsDeliveryFailedAndAdvances() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Delivery fails",
                prompt = "x",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.runtime.deliveryFailure = IllegalStateException("boom")
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            val updated = fixture.store.list().single()
            assertEquals(TimerError.DELIVERY_FAILED, updated.lastError)
            assertEquals(fixture.epoch(2026, 10, 25, 9, 0), updated.nextRunAt)
            assertNull(updated.lastDeliveredAt)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun onceTimerTransientFailureDefersAndRecoversOnRetry() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Once transient",
                prompt = "retry me",
                trigger = TimerTrigger.Once(LocalDate.of(2026, 10, 24), LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.runtime.deliveryFailure = IllegalStateException("temporary failure")
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            val deferred = fixture.store.list().single()
            assertTrue(deferred.enabled)
            assertEquals(TimerError.DELIVERY_FAILED, deferred.lastError)
            assertEquals(fixture.clock.millis() + 30_000L, deferred.nextRunAt)
            assertNull(deferred.lastDeliveredAt)

            fixture.runtime.deliveryFailure = null
            fixture.clock.advance(Duration.ofSeconds(30))
            fixture.service.deliverDue()

            val recovered = fixture.store.list().single()
            assertFalse(recovered.enabled)
            assertNull(recovered.nextRunAt)
            assertNull(recovered.lastError)
            assertEquals(fixture.clock.millis(), recovered.lastDeliveredAt)
            assertEquals(1, fixture.runtime.deliveries.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun onceTimerTransientFailureDisablesAfterThreeRetries() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Once exhaust",
                prompt = "give up eventually",
                trigger = TimerTrigger.Once(LocalDate.of(2026, 10, 24), LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.runtime.deliveryFailure = IllegalStateException("still broken")
            fixture.clock.advance(Duration.ofDays(1))

            fixture.service.deliverDue()
            val after1 = fixture.store.list().single()
            assertTrue(after1.enabled)
            assertEquals(fixture.clock.millis() + 30_000L, after1.nextRunAt)

            fixture.clock.advance(Duration.ofSeconds(30))
            fixture.service.deliverDue()
            val after2 = fixture.store.list().single()
            assertTrue(after2.enabled)
            assertEquals(fixture.clock.millis() + 120_000L, after2.nextRunAt)

            fixture.clock.advance(Duration.ofSeconds(120))
            fixture.service.deliverDue()
            val after3 = fixture.store.list().single()
            assertTrue(after3.enabled)
            assertEquals(fixture.clock.millis() + 300_000L, after3.nextRunAt)

            fixture.clock.advance(Duration.ofSeconds(300))
            fixture.service.deliverDue()
            val exhausted = fixture.store.list().single()
            assertFalse(exhausted.enabled)
            assertNull(exhausted.nextRunAt)
            assertEquals(TimerError.DELIVERY_FAILED, exhausted.lastError)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun runNowDoesNotChangeNextRunAt() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val created = fixture.timer(
                name = "Manual",
                prompt = "do it",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            val result = fixture.service.runNow(created.id)
            assertTrue(result.isSuccess)
            assertEquals(1, fixture.runtime.deliveries.size)
            assertEquals(
                "[Reminder] Manual\nThis is a reminder you set; it is due now.\n\ndo it",
                fixture.runtime.deliveries.single().text,
            )
            val updated = fixture.store.list().single()
            assertEquals(created.nextRunAt, updated.nextRunAt)
            assertTrue(updated.enabled)
            assertEquals(fixture.clock.millis(), updated.lastDeliveredAt)
            assertNull(updated.lastError)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun runNowReturnsErrorCodeWithoutTouchingNextRunAt() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.registerBot("bot-existing")
            val created = fixture.timer(
                name = "Manual",
                prompt = "do it",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-gone",
                registerWorkspace = false,
            )
            val result = fixture.service.runNow(created.id)
            assertTrue(result.isFailure)
            val exception = result.exceptionOrNull() as TimerDeliveryException
            assertEquals(TimerError.SESSION_MISSING, exception.error)
            val updated = fixture.store.list().single()
            assertEquals(created.nextRunAt, updated.nextRunAt)
            assertNull(updated.lastDeliveredAt)
            assertEquals(TimerError.SESSION_MISSING, updated.lastError)
            assertTrue(fixture.runtime.deliveries.isEmpty())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun unknownRunNowIdFails() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            assertTrue(fixture.service.runNow("missing").isFailure)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun routesSoraTargetToExternalReminderHandlerAndSurvivesBotReset() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val externalCalls = mutableListOf<Triple<String, String, String?>>()
            fixture.service.externalReminderHandler = { targetBotId, text, reminder ->
                externalCalls += Triple(targetBotId, text, reminder)
                true
            }
            fixture.timer(
                name = "Sora brief",
                prompt = "morning check",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = SuperRuntime.SORA_TIMER_TARGET,
                registerWorkspace = false,
            )
            fixture.timer(
                name = "Bot brief",
                prompt = "bot check",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.runtime.archiveAndResetBot("bot-1")
            val resetSessionId = fixture.runtime.botSessionId("bot-1")!!

            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            assertEquals(1, externalCalls.size)
            assertEquals(SuperRuntime.SORA_TIMER_TARGET, externalCalls.single().first)
            assertEquals(1, fixture.runtime.deliveries.size)
            assertEquals(resetSessionId, fixture.runtime.deliveries.single().sessionId)
            assertEquals("bot-1", fixture.runtime.deliveries.single().botId)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun deliversGroupTimersWithoutCoalescingDistinctMemberSubsets() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val deliveries = mutableListOf<Triple<String, List<String>, String>>()
            fixture.service.groupReminderHandler = { groupId, members, text, _ ->
                if (groupId == "grp_missing") {
                    false
                } else {
                    deliveries += Triple(groupId, members, text)
                    true
                }
            }
            fixture.timer(
                name = "Subset A",
                prompt = "check api",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = SuperRuntime.groupTimerTarget("grp_1"),
                registerWorkspace = false,
            ).let { created ->
                fixture.service.update(
                    created.id,
                    TimerPatch(targetMemberBotRefs = listOf("bot:pc:api")),
                )
            }
            fixture.timer(
                name = "Broadcast All",
                prompt = "check all",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = SuperRuntime.groupTimerTarget("grp_1"),
                registerWorkspace = false,
            )
            val missing = fixture.timer(
                name = "Deleted Group",
                prompt = "missing",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = SuperRuntime.groupTimerTarget("grp_missing"),
                registerWorkspace = false,
            )

            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()

            assertEquals(2, deliveries.size)
            assertTrue(deliveries.any { it.first == "grp_1" && it.second == listOf("bot:pc:api") && it.third.contains("check api") })
            assertTrue(deliveries.any { it.first == "grp_1" && it.second.isEmpty() && it.third.contains("check all") })
            val updatedMissing = fixture.service.list().first { it.id == missing.id }
            assertEquals(TimerError.SESSION_MISSING, updatedMissing.lastError)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun deleteByTargetRemovesAllTimersForBot() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer("One", "a", TimerTrigger.Daily(LocalTime.of(9, 0)), targetBotId = "bot-1")
            fixture.timer("Two", "b", TimerTrigger.Daily(LocalTime.of(9, 0)), targetBotId = "bot-2")
            assertTrue(fixture.service.deleteByTarget("bot-1"))
            assertEquals(listOf("Two"), fixture.service.list().map { it.name })
            assertEquals(listOf("Two"), fixture.service.timers.value.map { it.name })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun createUpdateDeletePublishTimers() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val created = fixture.service.create(
                NewTimer(
                    name = "Draft",
                    prompt = "draft",
                    trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                    targetBotId = "bot-1",
                ),
            )
            assertEquals(created, fixture.service.timers.value.single())
            val updated = fixture.service.update(created.id, TimerPatch(name = "Renamed"))
            assertEquals("Renamed", updated?.name)
            assertEquals("Renamed", fixture.service.list().single().name)
            assertTrue(fixture.service.delete(created.id))
            assertTrue(fixture.service.timers.value.isEmpty())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun startDeliversCatchUpAndPublishesTimers() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Catch up",
                prompt = "late",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.start()
            awaitStoreIo {
                fixture.runtime.deliveries.size == 1 &&
                    fixture.service.timers.value.singleOrNull()?.lastDeliveredAt != null
            }

            assertEquals(1, fixture.runtime.deliveries.size)
            assertEquals("Catch up", fixture.runtime.deliveries.single().reminder)
            assertNotNull(fixture.service.timers.value.single().lastDeliveredAt)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun startSurvivesCorruptTimerData() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val file = File(fixture.directory, "timers.json")
            file.writeText("{not json")
            fixture.service.start()
            awaitStoreIo {
                File(fixture.directory, "timers.json.corrupt").isFile &&
                    file.readText().contains("\"schemaVersion\":4")
            }
            fixture.service.stop()

            assertTrue(fixture.runtime.deliveries.isEmpty())
            assertTrue(fixture.service.timers.value.isEmpty())
            assertEquals("{not json", File(fixture.directory, "timers.json.corrupt").readText())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun recoversInterruptedDeliveryExactlyOnce() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val created = fixture.timer(
                name = "Recover",
                prompt = "resume",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.writeIntent(created, fixture.clock.millis())

            val restarted = fixture.restarted()
            try {
                restarted.start()
                awaitStoreIo {
                    fixture.runtime.deliveries.size == 1 &&
                        fixture.pendingIntentCount() == 0 &&
                        restarted.timers.value.singleOrNull()?.lastDeliveredAt != null
                }
            } finally {
                restarted.stop()
            }

            assertEquals(1, fixture.runtime.deliveries.size)
            assertEquals("Recover", fixture.runtime.deliveries.single().reminder)
            assertEquals(fixture.clock.millis(), fixture.store.list().single().lastDeliveredAt)
            assertEquals(0, fixture.pendingIntentCount())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun alreadyDeliveredIntentIsNotDeliveredAgain() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val created = fixture.timer(
                name = "No duplicate",
                prompt = "once",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.service.deliverDue()
            assertEquals(1, fixture.runtime.deliveries.size)
            val deliveredAt = fixture.store.list().single().lastDeliveredAt!!
            fixture.writeIntent(created, deliveredAt)

            val restarted = fixture.restarted()
            try {
                restarted.start()
                awaitStoreIo {
                    fixture.pendingIntentCount() == 0 && fixture.service.timers.value.isNotEmpty()
                }
            } finally {
                restarted.stop()
            }

            assertEquals(1, fixture.runtime.deliveries.size)
            assertEquals(0, fixture.pendingIntentCount())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun consecutiveStartsDeliverPendingIntentOnlyOnce() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val created = fixture.timer(
                name = "Idempotent",
                prompt = "once",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofDays(1))
            fixture.writeIntent(created, fixture.clock.millis())

            fixture.service.start()
            awaitStoreIo {
                fixture.runtime.deliveries.size == 1 &&
                    fixture.pendingIntentCount() == 0 &&
                    fixture.service.timers.value.isNotEmpty()
            }
            fixture.service.stop()
            fixture.service.start()
            awaitStoreIo { fixture.service.timers.value.isNotEmpty() }
            fixture.service.stop()

            assertEquals(1, fixture.runtime.deliveries.size)
            assertEquals(0, fixture.pendingIntentCount())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun corruptIntentFileIsRebuilt() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Corrupt",
                prompt = "x",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.intentsFile.writeText("{not json")

            fixture.service.start()
            runCurrent()
            fixture.service.stop()

            assertTrue(fixture.runtime.deliveries.isEmpty())
            assertEquals(0, fixture.pendingIntentCount())
            val root = Json.parseToJsonElement(fixture.intentsFile.readText()) as JsonObject
            assertEquals("3", root["schemaVersion"].toString())
            assertEquals(JsonArray(emptyList()), root["intents"])
        } finally {
            fixture.close()
        }
    }

    @Test
    fun recomputesTargetsOnStartupAfterTimezoneChangeWhileStopped() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.timer(
                name = "Morning",
                prompt = "standup",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = "bot-1",
            )
            fixture.clock.advance(Duration.ofHours(22))
            val traveledZone = ZoneId.of("America/New_York")
            val expectedTarget = ZonedDateTime.of(2026, 10, 24, 9, 0, 0, 0, traveledZone)
                .toInstant()
                .toEpochMilli()
            val restartedStore = TimerStore(fixture.directory, fixture.clock) { traveledZone }
            val restartedService = TimerService(
                runtime = fixture.runtime,
                store = restartedStore,
                scope = backgroundScope,
                clock = fixture.clock,
                intentsFile = fixture.intentsFile,
                ioDispatcher = Dispatchers.IO,
            )
            try {
                restartedService.start()
                awaitStoreIo {
                    restartedService.timers.value.singleOrNull()?.nextRunAt == expectedTarget
                }
            } finally {
                restartedService.stop()
            }
            assertTrue(fixture.runtime.deliveries.isEmpty())
            assertEquals(expectedTarget, restartedStore.list().single().nextRunAt)
        } finally {
            fixture.close()
        }
    }

    private fun kotlinx.coroutines.test.TestScope.awaitStoreIo(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            runCurrent()
            if (condition()) return
            Thread.sleep(2)
        }
        runCurrent()
        if (!condition()) error("awaitStoreIo 超时：条件在 3000ms 内未成立")
    }

    private class Fixture(
        private val scope: CoroutineScope,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        val zone: ZoneId = ZoneId.of("Asia/Shanghai")
        val clock = MutableTestClock(Instant.parse("2026-10-23T04:00:00Z"), zone)
        val directory: File = Files.createTempDirectory("sora-timer-service").toFile()
        val intentsFile = File(directory, "delivery-intents.json")
        val runtime = FakeAgentRuntime()
        val store = TimerStore(directory, clock) { zone }
        val service = TimerService(runtime, store, scope, clock, intentsFile, ioDispatcher)

        fun restarted(): TimerService = TimerService(runtime, store, scope, clock, intentsFile, ioDispatcher)

        fun registerBot(botId: String) {
            if (runtime.workspaceList.none { it.id == botId }) {
                runtime.workspaceList += RuntimeWorkspace(
                    id = botId,
                    name = botId,
                    cwd = File(directory, botId).absolutePath,
                )
            }
        }

        fun writeIntent(timer: Timer, createdAt: Long) {
            val root = buildJsonObject {
                put("schemaVersion", 3)
                putJsonArray("intents") {
                    add(buildJsonObject {
                        put("dedupeKey", "${timer.id}@${timer.nextRunAt ?: "run-now-$createdAt"}")
                        put("timerId", timer.id)
                        put("targetBotId", timer.targetBotId)
                        put("createdAt", createdAt)
                    })
                }
            }
            intentsFile.writeText(root.toString())
        }

        fun pendingIntentCount(): Int {
            if (!intentsFile.isFile) return 0
            val root = Json.parseToJsonElement(intentsFile.readText()) as? JsonObject ?: return 0
            return (root["intents"] as? JsonArray)?.size ?: 0
        }

        fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
            ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

        suspend fun timer(
            name: String,
            prompt: String,
            trigger: TimerTrigger,
            targetBotId: String,
            enabled: Boolean = true,
            registerWorkspace: Boolean = true,
        ): Timer {
            if (registerWorkspace && targetBotId != SuperRuntime.SORA_TIMER_TARGET) {
                registerBot(targetBotId)
            }
            return store.create(
                NewTimer(
                    name = name,
                    prompt = prompt,
                    trigger = trigger,
                    enabled = enabled,
                    targetBotId = targetBotId,
                ),
            )
        }

        fun close() {
            service.stop()
            directory.deleteRecursively()
        }
    }
}
