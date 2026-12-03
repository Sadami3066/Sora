package io.github.sadami3066.sora.assistant

import android.content.Intent
import android.net.Uri
import io.github.sadami3066.sora.data.AttachmentImport
import io.github.sadami3066.sora.data.AttachmentKind
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.NormalizedImage
import io.github.sadami3066.sora.runtime.ActiveRunSnapshot
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.MessageStatus
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.ModelOption
import io.github.sadami3066.sora.runtime.ProviderDirectory
import io.github.sadami3066.sora.runtime.ProviderSummary
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.ToolActivityStatus
import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.conversation.ConversationStrings
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import io.github.sadami3066.sora.ui.chat.testing.HOME_CWD
import io.github.sadami3066.sora.ui.chat.testing.HOME_ID
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantOverlayControllerTest {
    private val dispatcher = StandardTestDispatcher()
    private val strings = ConversationStrings.fallback()
    private val providers = FakeProviders()

    private fun bot(id: String) = RuntimeWorkspace(
        id = id,
        name = "Bot $id",
        cwd = "/bots/$id",
    )

    private fun controller(
        runtime: FakeAgentRuntime,
        active: String?,
        scope: CoroutineScope,
        requested: String? = null,
        configuredProviders: () -> Set<String> = { setOf("deepseek") },
        attachmentStore: AttachmentStore = FakeAttachmentStore(),
        normalizeImage: suspend (File, String) -> NormalizedImage? = { _, _ -> null },
        onSelected: (String) -> Unit = {},
    ): AssistantOverlayController {
        val store = ConversationStore(
            runtime = runtime,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            strings = { strings },
        )
        store.start()
        return AssistantOverlayController(
            runtime = runtime,
            store = store,
            activeSessionId = { active },
            homeWorkspaceId = HOME_ID,
            scope = scope,
            providers = providers,
            attachmentStore = attachmentStore,
            homeDir = File(HOME_CWD),
            configuredProviders = configuredProviders,
            defaultModel = { ModelConfig("deepseek", "model", ThinkingLevel.OFF) },
            onSessionSelected = onSelected,
            initialSessionId = { requested },
            ioDispatcher = dispatcher,
            normalizeImage = normalizeImage,
        )
    }

    private fun ref(
        id: String = "a1",
        name: String = "photo.png",
        mime: String = "image/png",
        kind: AttachmentKind = AttachmentKind.IMAGE,
    ) = AttachmentRef(
        id = id,
        name = name,
        mime = mime,
        size = 10L,
        path = "attachments/$id",
        kind = kind,
    )

    @Test
    fun startOpensActiveSessionAndSeedsHistory() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(0, AssistantRole.USER, "hi"),
                    AssistantMessage(1, AssistantRole.ASSISTANT, "hello"),
                ),
            )
        }
        val controller = controller(runtime, "bot:home", this)

        controller.start()
        runCurrent()

        assertEquals("bot:home", controller.state.value.sessionId)
        assertTrue(controller.state.value.conversation.loaded)
        assertEquals(2, controller.state.value.conversation.messages.size)
        assertEquals("hello", controller.state.value.conversation.messages[1].text)
        assertEquals(listOf(HOME_ID), runtime.openCalls)
        controller.reset()
    }

    @Test
    fun startPrefersSessionWithActiveRun() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
            histories = mapOf(
                "bot:bot-2" to listOf(
                    AssistantMessage(0, AssistantRole.USER, "running"),
                    AssistantMessage(1, AssistantRole.ASSISTANT, ""),
                ),
            )
            activeRuns.value = mapOf(
                "bot:bot-2" to ActiveRunSnapshot("run-9", 5L),
                "bot:home" to ActiveRunSnapshot("run-8", 1L),
            )
        }
        val selected = mutableListOf<String>()
        val controller = controller(runtime, "bot:home", this) { selected += it }

        controller.start()
        runCurrent()

        assertEquals("bot:bot-2", controller.state.value.sessionId)
        assertEquals(listOf("bot:bot-2"), selected)
        assertTrue(controller.state.value.conversation.sending)
        controller.reset()
    }

    @Test
    fun startPrefersExplicitRequestOverActiveRun() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += listOf(bot("bot-2"), bot("bot-3"))
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(0, AssistantRole.USER, "requested")),
            )
            activeRuns.value = mapOf(
                "bot:bot-2" to ActiveRunSnapshot("run-9", 50L),
                "bot:bot-3" to ActiveRunSnapshot("run-8", 60L),
            )
        }
        val selected = mutableListOf<String>()
        val controller = controller(runtime, "bot:bot-2", this, requested = "bot:home") { selected += it }

        controller.start()
        runCurrent()

        assertEquals("bot:home", controller.state.value.sessionId)
        assertEquals("requested", controller.state.value.conversation.messages.single().text)
        assertEquals(listOf("bot:home"), selected)
        assertFalse(controller.state.value.conversation.sending)
        controller.reset()
    }

    @Test
    fun startPrefersExplicitRequestOverActiveAppSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(0, AssistantRole.USER, "requested")),
                "bot:bot-2" to listOf(AssistantMessage(0, AssistantRole.USER, "active")),
            )
        }
        val selected = mutableListOf<String>()
        val controller = controller(runtime, "bot:bot-2", this, requested = "bot:home") { selected += it }

        controller.start()
        runCurrent()

        assertEquals("bot:home", controller.state.value.sessionId)
        assertEquals(listOf("bot:home"), selected)
        controller.reset()
    }

    @Test
    fun startFallsBackWhenRequestedSessionIsGone() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
            activeRuns.value = mapOf("bot:bot-2" to ActiveRunSnapshot("run-9", 5L))
        }
        val selected = mutableListOf<String>()
        val controller = controller(runtime, null, this, requested = "bot:missing") { selected += it }

        controller.start()
        runCurrent()

        assertEquals("bot:bot-2", controller.state.value.sessionId)
        assertEquals(listOf("bot:bot-2"), selected)
        controller.reset()
    }

    @Test
    fun initialSessionCandidatesKeepRequestedFirstThenActiveRunThenAppSession() {
        assertEquals(
            listOf("requested", "run", "active"),
            initialSessionCandidates("requested", "run", "active"),
        )
        assertEquals(listOf("run", "active"), initialSessionCandidates(null, "run", "active"))
        assertEquals(listOf("run", "active"), initialSessionCandidates("  ", "run", "active"))
        assertEquals(listOf("run"), initialSessionCandidates(null, "run", "run"))
        assertTrue(initialSessionCandidates(null, null, null).isEmpty())
    }

    @Test
    fun startOpensHomeBotOnColdStart() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(0, AssistantRole.USER, "old"),
                    AssistantMessage(1, AssistantRole.ASSISTANT, "answer"),
                ),
            )
        }
        val controller = controller(runtime, null, this)

        controller.start()
        runCurrent()

        assertEquals("bot:home", controller.state.value.sessionId)
        assertEquals(listOf(HOME_ID), runtime.openCalls)
        assertEquals(listOf("bot:home"), runtime.historyCalls.keys.toList())
        assertEquals(2, controller.state.value.conversation.messages.size)
        controller.reset()
    }

    @Test
    fun startSeedsQueuedInputsFromRuntime() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            queued = listOf(QueuedInput(InputQueueKind.STEER, "queued"))
        }
        val controller = controller(runtime, "bot:home", this)

        controller.start()
        runCurrent()

        assertEquals(
            listOf(QueuedInput(InputQueueKind.STEER, "queued")),
            controller.state.value.conversation.queuedInputs,
        )
        controller.reset()
    }

    @Test
    fun sendBeginsTurnThenSendsOptimistically() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply { onSend = { _, _ -> } }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertTrue(controller.send("  hello  "))
        runCurrent()

        assertEquals(listOf("hello"), runtime.sent)
        val messages = controller.state.value.conversation.messages
        assertEquals(2, messages.size)
        assertEquals(AssistantRole.USER, messages[0].role)
        assertEquals("hello", messages[0].text)
        assertTrue(messages[1].streaming)
        assertTrue(controller.state.value.conversation.sending)
        controller.reset()
    }

    @Test
    fun sendStreamsToDone() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            onSend = { sessionId, _ ->
                emitFor(sessionId, RuntimeEvent.RunStarted("run-1", 100L, prompt = "hello"))
                emitFor(sessionId, RuntimeEvent.ReasoningDelta("run-1", "think"))
                emitFor(sessionId, RuntimeEvent.TextDelta("run-1", "world"))
                emitFor(sessionId, RuntimeEvent.RunFinished("run-1", "world", RunStatus.DONE, 200L))
            }
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertTrue(controller.send("hello"))
        runCurrent()

        assertEquals(listOf("hello"), runtime.sent)
        val tail = controller.state.value.conversation.messages.last()
        assertEquals("world", tail.text)
        assertEquals(MessageStatus.DONE, tail.status)
        assertFalse(controller.state.value.conversation.sending)
        controller.reset()
    }

    @Test
    fun sendWhileBusySteersWithoutOptimisticMessage() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            onSend = { sessionId, _ -> emitFor(sessionId, RuntimeEvent.RunStarted("run-1", 100L, prompt = "one")) }
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertTrue(controller.send("one"))
        runCurrent()
        val messageCount = controller.state.value.conversation.messages.size

        assertTrue(controller.send("two"))
        runCurrent()

        assertEquals(listOf("one"), runtime.sent)
        assertEquals(listOf("two"), runtime.steered)
        assertTrue(runtime.followUps.isEmpty())
        assertEquals(messageCount, controller.state.value.conversation.messages.size)
        assertNull(controller.state.value.error)
        controller.reset()
    }

    @Test
    fun sendWhileBusyLongPressQueues() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            onSend = { sessionId, _ -> emitFor(sessionId, RuntimeEvent.RunStarted("run-1", 100L, prompt = "one")) }
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()
        controller.send("one")
        runCurrent()

        controller.send("later", followUp = true)
        runCurrent()

        assertEquals(listOf("later"), runtime.followUps)
        assertTrue(runtime.steered.isEmpty())
        controller.reset()
    }

    @Test
    fun sendSteersWhenRuntimeRunsSessionExternally() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        runtime.activeRuns.value = mapOf("bot:home" to ActiveRunSnapshot("run-9", 0L))

        assertTrue(controller.send("hi"))
        runCurrent()

        assertTrue(runtime.sent.isEmpty())
        assertEquals(listOf("hi"), runtime.steered)
        controller.reset()
    }

    @Test
    fun externalTurnEventsAppearInConversation() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        runtime.emitFor("bot:home", RuntimeEvent.RunStarted("run-7", 1_000L, prompt = "from main"))
        runCurrent()

        val seeded = controller.state.value.conversation.messages
        assertEquals(2, seeded.size)
        assertEquals(AssistantRole.USER, seeded[0].role)
        assertEquals("from main", seeded[0].text)
        assertTrue(seeded[1].streaming)

        runtime.emitFor("bot:home", RuntimeEvent.ReasoningDelta("run-7", "plan"))
        runtime.emitFor(
            "bot:home",
            RuntimeEvent.ToolStarted("run-7", "call-1", "bash", mapOf("command" to "date"), 1_100L),
        )
        runtime.emitFor(
            "bot:home",
            RuntimeEvent.ToolFinished("run-7", "call-1", "bash", "output", isError = false, durationMs = 20L),
        )
        runtime.emitFor("bot:home", RuntimeEvent.TextDelta("run-7", "working"))
        runCurrent()

        val messages = controller.state.value.conversation.messages
        val tail = messages.last()
        assertTrue(tail.streaming)
        val reasoning = tail.steps.filterIsInstance<AssistantStep.Reasoning>().first()
        assertEquals("plan", reasoning.text)
        val tool = tail.steps.filterIsInstance<AssistantStep.Tool>().first()
        assertEquals("bash", tool.trace.name)
        assertEquals(ToolActivityStatus.DONE, tool.trace.status)
        controller.reset()
    }

    @Test
    fun stopForwardsToRuntime() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.stop()

        assertEquals(listOf("bot:home"), runtime.stopped)
        controller.reset()
    }

    @Test
    fun retryOnlyAcceptsFailedTail() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(0, AssistantRole.USER, "hi"),
                    AssistantMessage(
                        id = 1,
                        role = AssistantRole.ASSISTANT,
                        text = "partial",
                        status = MessageStatus.FAILED,
                        rawError = "failed",
                        startedAt = 1L,
                        finishedAt = 2L,
                    ),
                ),
            )
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.retry(0L)
        controller.retry(99L)
        assertEquals(0, runtime.retried)

        controller.retry(1L)
        runCurrent()

        assertEquals(1, runtime.retried)
        assertTrue(controller.state.value.conversation.messages.last().retrying)
        controller.reset()
    }

    @Test
    fun retryIgnoresCompletedTail() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(0, AssistantRole.USER, "hi"),
                    AssistantMessage(id = 1, role = AssistantRole.ASSISTANT, text = "ok"),
                ),
            )
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.retry(1L)
        runCurrent()

        assertEquals(0, runtime.retried)
        controller.reset()
    }

    @Test
    fun sendFailureMarksTailFailed() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            onSend = { _, _ -> error("boom") }
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertTrue(controller.send("hello"))
        runCurrent()

        val tail = controller.state.value.conversation.messages.last()
        assertEquals(MessageStatus.FAILED, tail.status)
        assertEquals(strings.runError("boom"), tail.error)
        assertFalse(controller.state.value.conversation.sending)
        controller.reset()
    }

    @Test
    fun toggleStepExpandsReasoning() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(
                        id = 1,
                        role = AssistantRole.ASSISTANT,
                        text = "answer",
                        steps = listOf(AssistantStep.Reasoning(0L, "reasoning")),
                    ),
                ),
            )
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.toggleStep(1L, 0L)
        runCurrent()

        val step = controller.state.value.conversation.messages.first()
            .steps.filterIsInstance<AssistantStep.Reasoning>().first()
        assertTrue(step.expanded)
        controller.reset()
    }

    @Test
    fun openSessionSwitchesProjectionAndSelection() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
            histories = mapOf(
                "bot:home" to emptyList(),
                "bot:bot-2" to listOf(AssistantMessage(0, AssistantRole.USER, "second")),
            )
        }
        val selected = mutableListOf<String>()
        val controller = controller(runtime, "bot:home", this) { selected += it }
        controller.start()
        runCurrent()

        controller.openSession("bot:bot-2")
        runCurrent()

        assertEquals("bot:bot-2", controller.state.value.sessionId)
        assertEquals("second", controller.state.value.conversation.messages.single().text)
        assertEquals("bot:bot-2", selected.last())
        assertTrue(runtime.openCalls.contains("bot-2"))
        controller.reset()
    }

    @Test
    fun startExposesAllWorkspacesForSwitcher() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertEquals(
            listOf(HOME_ID, "bot-2"),
            controller.state.value.workspaces.map { it.id },
        )
        controller.reset()
    }

    @Test
    fun resetBotUsesRequestedBot() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("workspace-x")
        }
        val controller = controller(runtime, null, this)
        controller.start()
        runCurrent()

        controller.resetBot("workspace-x")
        runCurrent()

        assertEquals("workspace-x", runtime.resetCalls.last())
        assertEquals("bot:workspace-x", controller.state.value.sessionId)
        controller.reset()
    }

    @Test
    fun resetBotArchivesAndReopensFreshSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(0, AssistantRole.USER, "old")))
        }
        val selected = mutableListOf<String>()
        val controller = controller(runtime, null, this) { selected += it }
        controller.start()
        runCurrent()

        controller.resetBot(HOME_ID)
        runCurrent()

        assertEquals("bot:home", controller.state.value.sessionId)
        assertEquals("bot:home", selected.last())
        assertEquals(HOME_ID, runtime.resetCalls.last())
        assertEquals(1, runtime.archives[HOME_ID]?.size)
        assertTrue(controller.state.value.conversation.messages.isEmpty())
        controller.reset()
    }

    @Test
    fun selectModelCallsRuntimeAndReflectsTruth() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            sessionModels["bot:home"] = SessionModelSnapshot("deepseek", "model", ThinkingLevel.OFF)
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertEquals("model", controller.state.value.modelId)
        assertEquals(listOf(ThinkingLevel.OFF, ThinkingLevel.HIGH), controller.state.value.thinkingLevels)

        controller.selectModel("model-2")
        runCurrent()

        assertEquals("model-2", controller.state.value.modelId)
        assertEquals("DeepSeek 2", controller.state.value.modelLabel)
        assertEquals(
            SessionModelSnapshot("deepseek", "model-2", ThinkingLevel.OFF),
            runtime.sessionModels["bot:home"],
        )
        controller.reset()
    }

    @Test
    fun selectThinkingCallsRuntimeAndReflectsTruth() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            sessionModels["bot:home"] = SessionModelSnapshot("deepseek", "model", ThinkingLevel.OFF)
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.selectThinking(ThinkingLevel.HIGH)
        runCurrent()

        assertEquals(ThinkingLevel.HIGH, controller.state.value.thinkingLevel)
        assertEquals(
            SessionModelSnapshot("deepseek", "model", ThinkingLevel.HIGH),
            runtime.sessionModels["bot:home"],
        )
        controller.reset()
    }

    @Test
    fun modelSwitchWorksWhileBusy() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            sessionModels["bot:home"] = SessionModelSnapshot("deepseek", "model", ThinkingLevel.OFF)
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        runtime.activeRuns.value = mapOf("bot:home" to ActiveRunSnapshot("run-9", 0L))
        controller.selectModel("model-2")
        runCurrent()

        assertEquals("model-2", controller.state.value.modelId)
        assertEquals(
            SessionModelSnapshot("deepseek", "model-2", ThinkingLevel.OFF),
            runtime.sessionModels["bot:home"],
        )
        controller.reset()
    }

    @Test
    fun clearQueueReturnsDroppedTexts() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            queued = listOf(
                QueuedInput(InputQueueKind.STEER, "s1"),
                QueuedInput(InputQueueKind.FOLLOW_UP, "f1"),
            )
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        assertEquals(listOf("s1", "f1"), controller.clearQueue())
        controller.reset()
    }

    @Test
    fun sendBeforeStartIsIgnored() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, null, this)

        assertFalse(controller.send("hi"))
        assertTrue(runtime.sent.isEmpty())
        controller.reset()
    }

    @Test
    fun resetClearsStateWithoutStoppingRun() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()
        controller.send("hi")
        runCurrent()

        controller.reset()

        assertEquals(AssistantOverlayState(), controller.state.value)
        assertTrue(runtime.stopped.isEmpty())
    }

    @Test
    fun importedAttachmentAppendsAndClearsImportingFlag() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        val pending = CompletableDeferred<AttachmentImport>()
        controller.importAttachment("bot:home", File(HOME_CWD)) { pending.await() }
        runCurrent()
        assertTrue(controller.state.value.importingAttachment)

        pending.complete(AttachmentImport.Imported(ref()))
        runCurrent()

        assertFalse(controller.state.value.importingAttachment)
        assertEquals(listOf(ref()), controller.state.value.attachments)
        assertNull(controller.state.value.error)
        controller.reset()
    }

    @Test
    fun importStopsAtTwentyAttachments() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        repeat(20) { index ->
            controller.importAttachment("bot:home", File(HOME_CWD)) {
                AttachmentImport.Imported(ref(id = "a$index", name = "file$index.txt", mime = "text/plain", kind = AttachmentKind.TEXT))
            }
        }
        runCurrent()
        assertEquals(20, controller.state.value.attachments.size)

        controller.importAttachment("bot:home", File(HOME_CWD)) {
            AttachmentImport.Imported(ref(id = "over"))
        }
        runCurrent()

        assertEquals(20, controller.state.value.attachments.size)
        assertEquals(AssistantOverlayError.AttachmentLimit, controller.state.value.error)
        controller.reset()
    }

    @Test
    fun tooLargeAttachmentReportsTooLarge() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.TooLarge }
        runCurrent()

        assertEquals(AssistantOverlayError.AttachmentTooLarge, controller.state.value.error)
        assertTrue(controller.state.value.attachments.isEmpty())
        controller.reset()
    }

    @Test
    fun failedAttachmentReportsFailed() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()

        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.UnsupportedImage }
        runCurrent()

        assertEquals(AssistantOverlayError.AttachmentFailed, controller.state.value.error)
        assertTrue(controller.state.value.attachments.isEmpty())
        controller.reset()
    }

    @Test
    fun removeAttachmentDropsIt() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()

        controller.removeAttachment("a1")

        assertTrue(controller.state.value.attachments.isEmpty())
        controller.reset()
    }

    @Test
    fun sendIncludesAttachmentBlockAndImages() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply { onSend = { _, _ -> } }
        val controller = controller(
            runtime = runtime,
            active = "bot:home",
            scope = this,
            normalizeImage = { _, _ -> NormalizedImage("BASE64", "image/jpeg", 1, 1) },
        )
        controller.start()
        runCurrent()
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()

        assertTrue(controller.send("hello"))
        runCurrent()

        val prompt = runtime.sent.single()
        assertTrue(prompt.startsWith("<attachments>"))
        assertTrue(prompt.contains("- $HOME_CWD/attachments/a1 |"))
        assertTrue(prompt.endsWith("hello"))
        assertEquals(listOf(ImagePart("BASE64", "image/jpeg", path = "$HOME_CWD/attachments/a1")), runtime.sentImages.single())
        assertTrue(controller.state.value.attachments.isEmpty())
        controller.reset()
    }

    @Test
    fun sendWhileBusySteersWithAttachments() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            onSend = { sessionId, _ -> emitFor(sessionId, RuntimeEvent.RunStarted("run-1", 100L, prompt = "one")) }
        }
        val controller = controller(
            runtime = runtime,
            active = "bot:home",
            scope = this,
            normalizeImage = { _, _ -> NormalizedImage("BASE64", "image/jpeg", 1, 1) },
        )
        controller.start()
        runCurrent()
        controller.send("one")
        runCurrent()
        assertTrue(controller.state.value.conversation.sending)
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()

        assertTrue(controller.send("two"))
        runCurrent()

        val steer = runtime.steered.single()
        assertTrue(steer.startsWith("<attachments>"))
        assertTrue(steer.endsWith("two"))
        assertEquals(listOf(ImagePart("BASE64", "image/jpeg", path = "$HOME_CWD/attachments/a1")), runtime.sentImages.last())
        controller.reset()
    }

    @Test
    fun switchingSessionDuringImagePreparationKeepsOriginalRecipient() = runTest(dispatcher) {
        val recipients = mutableListOf<String>()
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
            onSend = { sessionId, _ -> recipients += sessionId }
        }
        val image = CompletableDeferred<NormalizedImage?>()
        val controller = controller(runtime, "bot:home", this, normalizeImage = { _, _ -> image.await() })
        controller.start()
        runCurrent()
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()
        assertTrue(controller.send("photo"))
        runCurrent()
        assertTrue(controller.state.value.conversation.sending)
        controller.openSession("bot:bot-2")
        runCurrent()
        image.complete(NormalizedImage("BASE64", "image/jpeg", 1, 1))
        runCurrent()

        assertEquals(listOf("bot:home"), recipients)
        assertEquals("bot:bot-2", controller.state.value.sessionId)
        assertTrue(controller.state.value.conversation.messages.isEmpty())
        controller.reset()
    }

    @Test
    fun stopDuringImagePreparationPreventsLateSend() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val image = CompletableDeferred<NormalizedImage?>()
        val controller = controller(runtime, "bot:home", this, normalizeImage = { _, _ -> image.await() })
        controller.start()
        runCurrent()
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()
        assertTrue(controller.send("photo"))
        runCurrent()
        controller.stop()
        image.complete(NormalizedImage("BASE64", "image/jpeg", 1, 1))
        runCurrent()

        assertTrue(runtime.sent.isEmpty())
        assertFalse(controller.state.value.conversation.sending)
        assertEquals(MessageStatus.STOPPED, controller.state.value.conversation.messages.last().status)
        assertEquals(listOf("bot:home"), runtime.stopped)
        controller.reset()
    }

    @Test
    fun stopDuringQueuedImagePreparationPreventsLateSteer() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            activeRuns.value = mapOf("bot:home" to ActiveRunSnapshot("run-live", 1L))
        }
        val image = CompletableDeferred<NormalizedImage?>()
        val controller = controller(runtime, "bot:home", this, normalizeImage = { _, _ -> image.await() })
        controller.start()
        runCurrent()
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()
        assertTrue(controller.send("photo"))
        runCurrent()
        controller.stop()
        image.complete(NormalizedImage("BASE64", "image/jpeg", 1, 1))
        runCurrent()

        assertTrue(runtime.steered.isEmpty())
        assertTrue(runtime.followUps.isEmpty())
        assertEquals(listOf("bot:home"), runtime.stopped)
        controller.reset()
    }

    @Test
    fun switchingSessionClearsAttachments() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
        }
        val controller = controller(runtime, "bot:home", this)
        controller.start()
        runCurrent()
        controller.importAttachment("bot:home", File(HOME_CWD)) { AttachmentImport.Imported(ref()) }
        runCurrent()
        assertEquals(1, controller.state.value.attachments.size)

        controller.openSession("bot:bot-2")
        runCurrent()

        assertEquals("bot:bot-2", controller.state.value.sessionId)
        assertTrue(controller.state.value.attachments.isEmpty())
        assertFalse(controller.state.value.importingAttachment)
        controller.reset()
    }

    @Test
    fun switchingSessionDiscardsLateImport() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-2")
        }
        val store = FakeAttachmentStore()
        val controller = controller(runtime, "bot:home", this, attachmentStore = store)
        controller.start()
        runCurrent()
        val pending = CompletableDeferred<AttachmentImport>()
        controller.importAttachment("bot:home", File(HOME_CWD)) { pending.await() }
        runCurrent()

        controller.openSession("bot:bot-2")
        runCurrent()
        pending.complete(AttachmentImport.Imported(ref()))
        runCurrent()

        assertTrue(controller.state.value.attachments.isEmpty())
        assertEquals(listOf("attachments/a1"), store.deletedPaths)
        controller.reset()
    }

    @Test
    fun unconfiguredProvidersHideDefaultDeepSeekModelLabel() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(
            runtime = runtime,
            active = "bot:home",
            scope = this,
            configuredProviders = { emptySet() },
        )

        controller.start()
        runCurrent()

        assertFalse(controller.state.value.modelConfigured)
        assertEquals("", controller.state.value.modelLabel)
        assertEquals("", controller.state.value.providerId)
        assertTrue(controller.state.value.providers.isEmpty())
        assertTrue(controller.state.value.models.isEmpty())
        controller.reset()
    }

    @Test
    fun unconfiguredSessionProviderHidesModelLabelWhenAnotherProviderConfigured() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val controller = controller(
            runtime = runtime,
            active = "bot:home",
            scope = this,
            configuredProviders = { setOf("openai") },
        )

        controller.start()
        runCurrent()

        assertFalse(controller.state.value.modelConfigured)
        assertEquals("", controller.state.value.modelLabel)
        assertEquals("", controller.state.value.providerId)
        controller.reset()
    }

    @Test
    fun attachBeforeSessionReadyQueuesAndImportsOnceStartCompletes() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to emptyList())
        }
        val expectedRef = ref(id = "screen-1", name = "screen.png")
        val controller = controller(
            runtime = runtime,
            active = "bot:home",
            scope = CoroutineScope(SupervisorJob() + dispatcher),
        )

        // Attach before sessionId is populated
        controller.attachWithLoader { AttachmentImport.Imported(expectedRef) }
        assertNull(controller.state.value.sessionId)
        assertTrue(controller.state.value.importingAttachment)

        controller.start()
        runCurrent()

        assertEquals("bot:home", controller.state.value.sessionId)
        assertEquals(listOf(expectedRef), controller.state.value.attachments)
        assertFalse(controller.state.value.importingAttachment)
        controller.reset()
    }

    private class FakeAttachmentStore : AttachmentStore {
        val deletedPaths = mutableListOf<String>()

        override suspend fun import(uri: Uri, root: File): AttachmentImport = AttachmentImport.Failed

        override fun file(ref: AttachmentRef, root: File): File = File(root, ref.path)

        override suspend fun materialize(ref: AttachmentRef, root: File): File? = file(ref, root)

        override suspend fun delete(ref: AttachmentRef, root: File): Boolean {
            deletedPaths += ref.path
            return true
        }

        override suspend fun shareIntent(ref: AttachmentRef, root: File): Intent? = null

        override suspend fun resolve(raw: String, root: File): AttachmentRef? = null

        override fun available(): Boolean = true
    }

    private class FakeProviders(
        private val options: List<ModelOption> = listOf(
            ModelOption("deepseek", "model", "DeepSeek", listOf(ThinkingLevel.OFF, ThinkingLevel.HIGH)),
            ModelOption("deepseek", "model-2", "DeepSeek 2", listOf(ThinkingLevel.OFF, ThinkingLevel.HIGH)),
        ),
    ) : ProviderDirectory {
        override val summaries: List<ProviderSummary> = options
            .map { it.providerId }
            .distinct()
            .map { providerId ->
                ProviderSummary(
                    id = providerId,
                    name = providerId,
                    modelCount = options.count { it.providerId == providerId },
                    baseUrl = null,
                    hasOAuth = false,
                    supportsApiKey = true,
                )
            }

        override fun summary(providerId: String): ProviderSummary? = summaries.firstOrNull { it.id == providerId }

        override fun models(providerId: String): List<ModelOption> =
            options.filter { it.providerId == providerId }

        override fun resolveConfig(config: ModelConfig): ModelConfig {
            val models = models(config.providerId)
            val model = models.firstOrNull { it.id == config.modelId } ?: models.firstOrNull() ?: return config
            val thinking = config.thinkingLevel.takeIf { it in model.thinkingLevels } ?: ThinkingLevel.OFF
            return ModelConfig(model.providerId, model.id, thinking)
        }

        override fun sdkModel(providerId: String, modelId: String): io.github.sadami3066.sora.sdk.ai.Model? = null

        override fun modelReference(providerId: String, modelId: String): String = "$providerId/$modelId"
    }
}
