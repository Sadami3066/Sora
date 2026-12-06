package io.github.sadami3066.sora.ui.timers

import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.BotDispatchProgressEvent
import io.github.sadami3066.sora.runtime.BotDispatchRecord
import io.github.sadami3066.sora.runtime.BotInspectResult
import io.github.sadami3066.sora.runtime.DispatchedCardRef
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.NewTimer
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.SuperThreadState
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerPatch
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.TimerStore
import io.github.sadami3066.sora.runtime.TimerTrigger
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimersStateHolderTest {
    @Test
    fun loadPublishesItemsAndResolvesTargetTitles() = runTest {
        val source = FakeTimersSource()
        source.items.value = listOf(
            timer("morning", "Morning brief", targetBotId = "bot-a"),
            timer("clear", "Clear inbox", targetBotId = "bot-b"),
        )
        source.titles = mapOf("bot-a" to "Weekly planning", "bot-b" to null)
        val holder = TimersStateHolder(source, backgroundScope)

        holder.load()
        runCurrent()

        val state = holder.state.value
        assertFalse(state.loading)
        assertNull(state.errorRes)
        assertEquals(listOf("morning", "clear"), state.items.map { it.id })
        assertEquals("Sora", state.titles[SuperRuntime.SORA_TIMER_TARGET])
        assertEquals("Weekly planning", state.titles["bot-a"])
        assertNull(state.titles["bot-b"])
    }

    @Test
    fun loadFailureSetsErrorAndStopsLoading() = runTest {
        val source = FakeTimersSource()
        source.listFailure = IOException("boom")
        val holder = TimersStateHolder(source, backgroundScope)

        holder.load()

        val state = holder.state.value
        assertFalse(state.loading)
        assertEquals(R.string.chat_reload_failed, state.errorRes)
        assertTrue(state.items.isEmpty())
    }

    @Test
    fun saveFailureKeepsEditorOpenAndSetsError() = runTest {
        val source = FakeTimersSource()
        source.createFailure = IOException("disk full")
        val holder = TimersStateHolder(source, backgroundScope)
        holder.load()
        holder.openNew()

        holder.save(draft(targetBotId = "bot-a"))

        val state = holder.state.value
        assertTrue(state.editorOpen)
        assertFalse(state.busy)
        assertEquals(R.string.timer_error_save_failed, state.errorRes)
        assertEquals(1, source.createCalls)
    }

    @Test
    fun saveSuccessClosesEditor() = runTest {
        val source = FakeTimersSource()
        val holder = TimersStateHolder(source, backgroundScope)
        holder.load()
        holder.openNew()

        holder.save(draft(targetBotId = "bot-a"))
        runCurrent()

        val state = holder.state.value
        assertFalse(state.editorOpen)
        assertNull(state.errorRes)
        assertEquals(listOf("created"), state.items.map { it.id })
    }

    @Test
    fun setEnabledWritesTimerPatch() = runTest {
        val source = FakeTimersSource()
        source.items.value = listOf(timer("morning", "Morning brief"))
        val holder = TimersStateHolder(source, backgroundScope)
        holder.load()

        holder.setEnabled("morning", false)
        runCurrent()

        assertEquals(listOf("morning" to TimerPatch(enabled = false)), source.updates)
        assertFalse(holder.state.value.items.single().enabled)
        assertNull(holder.state.value.errorRes)
    }

    @Test
    fun setEnabledFailureSetsError() = runTest {
        val source = FakeTimersSource()
        source.items.value = listOf(timer("morning", "Morning brief"))
        source.updateFailure = IOException("read-only")
        val holder = TimersStateHolder(source, backgroundScope)
        holder.load()

        holder.setEnabled("morning", false)

        assertEquals(R.string.timer_error_save_failed, holder.state.value.errorRes)
    }

    @Test
    fun queryFiltersByNamePromptAndTargetTitle() = runTest {
        val source = FakeTimersSource()
        source.items.value = listOf(
            timer("morning", "Morning brief", prompt = "Summarize today's news", targetBotId = "bot-a"),
            timer("clear", "Clear inbox", prompt = "Triage unread mail", targetBotId = "bot-b"),
        )
        source.titles = mapOf("bot-a" to "Weekly planning")
        val holder = TimersStateHolder(source, backgroundScope)
        holder.load()

        holder.setQuery("planning")
        assertEquals(listOf("morning"), holder.state.value.filtered.map { it.id })

        holder.setQuery("triage")
        assertEquals(listOf("clear"), holder.state.value.filtered.map { it.id })

        holder.setQuery("  ")
        assertEquals(2, holder.state.value.filtered.size)
    }

    @Test
    fun loadIncludesSoraAndLocalBotsWhileOmittingRemoteBots() = runTest {
        val source = FakeTimersSource()
        source.workspaces = listOf(
            RuntimeWorkspace(id = "ws-1", name = "Work", cwd = "/bots/ws-1"),
            RuntimeWorkspace(
                id = "remote:phone-b:home",
                name = "PI",
                cwd = "/remote/phone-b/home",
                remote = RemoteBotRef(
                    deviceId = "phone-b",
                    deviceName = "Backup Phone",
                    botId = "home",
                    botName = "PI",
                    online = true,
                ),
            ),
        )
        val holder = TimersStateHolder(source, backgroundScope)

        holder.load()

        assertEquals(
            listOf(SuperRuntime.SORA_TIMER_TARGET, "ws-1"),
            holder.state.value.targets.map { it.botId },
        )
        assertTrue(holder.state.value.targets.first().isSora)
    }

    @Test
    fun concurrentRefreshCoalescesIntoOneLoad() = runTest {
        val source = FakeTimersSource()
        val holder = TimersStateHolder(source, backgroundScope)
        holder.load()
        assertEquals(1, source.listCalls)

        val gate = CompletableDeferred<Unit>()
        source.listGate = gate
        launch { holder.refresh() }
        runCurrent()
        launch { holder.refresh() }
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, source.listCalls)
        assertNull(holder.state.value.errorRes)
    }

    private fun draft(targetBotId: String = "bot-a") = TimerDraft(
        name = "Morning brief",
        prompt = "Summarize today's news",
        targetBotId = targetBotId,
        targetLabel = "Bot A",
    )

    @Test
    fun timerServiceDataSourceResolvesSoraAndLocalBotTitlesAndNullForMissingBot() = runTest {
        val dir = Files.createTempDirectory("timers-target-title").toFile()
        try {
            val agentRuntime = FakeAgentRuntime()
            val store = TimerStore(dir)
            val timerService = TimerService(agentRuntime, store, backgroundScope)
            val superRuntime = object : SuperRuntime {
                override val threadState: StateFlow<SuperThreadState> = MutableStateFlow(SuperThreadState())
                override val activeDispatches: StateFlow<List<BotDispatchRecord>> = MutableStateFlow(emptyList())
                override val blueprints: StateFlow<List<BotBlueprint>> = MutableStateFlow(emptyList())
                override val pendingBotQuestions: StateFlow<List<PendingQuestion>> = MutableStateFlow(emptyList())
                override val dispatchProgress: SharedFlow<BotDispatchProgressEvent> = MutableSharedFlow()
                override val superThreadEvents: SharedFlow<RuntimeEvent> = MutableSharedFlow()
                override fun bindTimerHandler() = Unit
                override suspend fun ensureStarted() = Unit
                override suspend fun send(text: String, images: List<ImagePart>) = Unit
                override suspend fun steer(text: String, images: List<ImagePart>) = Unit
                override fun abortSuper() = Unit
                override suspend fun compactSuper() = Unit
                override suspend fun archiveAndResetSuper() = Unit
                override suspend fun answerSuperQuestion(requestId: String, answers: List<QuestionAnswer>) = Unit
                override suspend fun cancelSuperQuestion(requestId: String) = Unit
                override suspend fun answerBotQuestion(botRef: String, requestId: String, answers: List<QuestionAnswer>) = Unit
                override suspend fun dismissBotQuestion(botRef: String, requestId: String) = Unit
                override suspend fun stopDispatchedBot(botRef: String) = Unit
                override suspend fun inspectBot(botRef: String, tail: Int): BotInspectResult? = null
                override suspend fun setBotEnabledInSuper(botRef: String, enabled: Boolean) = Unit
                override suspend fun refreshBlueprints() = Unit
                override suspend fun changeSuperModel(providerId: String, modelId: String, thinkingLevel: ThinkingLevel) = Unit
                override suspend fun changeSuperThinking(thinkingLevel: ThinkingLevel) = Unit
                override suspend fun resolveArtifactFile(refOrPath: String): File? = null
                override fun cardById(cardId: String): DispatchedCardRef? = null
                override fun dismissError() = Unit
            }
            val dataSource = TimerServiceDataSource(
                service = timerService,
                runtime = agentRuntime,
                superRuntime = superRuntime,
            )

            assertEquals("Sora", dataSource.targetTitle(SuperRuntime.SORA_TIMER_TARGET))
            assertEquals("Home", dataSource.targetTitle("home"))
            assertNull(dataSource.targetTitle("bot-missing"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun timer(id: String, name: String, prompt: String = "prompt", targetBotId: String = "home") = Timer(
        id = id,
        name = name,
        prompt = prompt,
        trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
        targetBotId = targetBotId,
    )

    private class FakeTimersSource : TimersDataSource {
        val items = MutableStateFlow<List<Timer>>(emptyList())
        override val timers: StateFlow<List<Timer>> = items
        var listCalls = 0
        var createCalls = 0
        val updates = mutableListOf<Pair<String, TimerPatch>>()
        var listFailure: Exception? = null
        var createFailure: Exception? = null
        var updateFailure: Exception? = null
        var listGate: CompletableDeferred<Unit>? = null
        var titles: Map<String, String?> = emptyMap()
        var workspaces: List<RuntimeWorkspace> = emptyList()

        override suspend fun list(): List<Timer> {
            listCalls++
            listGate?.await()
            listFailure?.let { throw it }
            return items.value
        }

        override suspend fun create(newTimer: NewTimer): Timer {
            createCalls++
            createFailure?.let { throw it }
            val created = Timer(
                id = "created",
                name = newTimer.name,
                prompt = newTimer.prompt,
                trigger = newTimer.trigger,
                enabled = newTimer.enabled,
                targetBotId = newTimer.targetBotId,
            )
            items.value = items.value + created
            return created
        }

        override suspend fun update(id: String, patch: TimerPatch): Timer? {
            updates += id to patch
            updateFailure?.let { throw it }
            items.value = items.value.map { timer ->
                if (timer.id != id) {
                    timer
                } else {
                    timer.copy(
                        name = patch.name ?: timer.name,
                        prompt = patch.prompt ?: timer.prompt,
                        enabled = patch.enabled ?: timer.enabled,
                        targetBotId = patch.targetBotId ?: timer.targetBotId,
                    )
                }
            }
            return items.value.firstOrNull { it.id == id }
        }

        override suspend fun delete(id: String): Boolean {
            items.value = items.value.filterNot { it.id == id }
            return true
        }

        override suspend fun runNow(id: String): Result<Unit> = Result.success(Unit)

        override suspend fun targetTitle(targetBotId: String): String? = titles[targetBotId]

        override suspend fun workspaces(): List<RuntimeWorkspace> = workspaces
    }
}
