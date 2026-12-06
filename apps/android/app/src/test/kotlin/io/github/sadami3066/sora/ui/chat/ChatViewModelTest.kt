package io.github.sadami3066.sora.ui.chat

import io.github.sadami3066.sora.ui.common.chat.ScrollAnchor

import io.github.sadami3066.sora.ui.common.chat.QuotedMessage

import android.content.Intent
import android.net.Uri
import io.github.sadami3066.sora.conversation.ConversationState
import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.conversation.ConversationStrings
import io.github.sadami3066.sora.conversation.nextMessageId
import io.github.sadami3066.sora.data.AttachmentImport
import io.github.sadami3066.sora.data.AttachmentKind
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.SendWhileRunning
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.InterruptedQuestion
import io.github.sadami3066.sora.runtime.InterruptedRun
import io.github.sadami3066.sora.runtime.MessageStatus
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.ModelOption
import io.github.sadami3066.sora.runtime.ModelSettings
import io.github.sadami3066.sora.runtime.OpenedSession
import io.github.sadami3066.sora.runtime.ProviderDirectory
import io.github.sadami3066.sora.runtime.ProviderSummary
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.runtime.SkillExpander
import io.github.sadami3066.sora.runtime.SkillExpansion
import io.github.sadami3066.sora.runtime.SkillSummary
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.TurnNotice
import io.github.sadami3066.sora.runtime.TurnSource
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.ui.chat.testing.DelayedOpenRuntime
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import io.github.sadami3066.sora.ui.chat.testing.HOME_CWD
import io.github.sadami3066.sora.ui.chat.testing.HOME_ID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChatViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.settle() {
        runCurrent()
        advanceTimeBy(20)
        runCurrent()
        advanceUntilIdle()
    }

    private fun TestScope.viewModel(
        runtime: AgentRuntime,
        autoRetry: Boolean = false,
        skillExpander: SkillExpander? = null,
        settings: FakeSettings = FakeSettings(),
        attachmentStore: FakeAttachmentStore = FakeAttachmentStore(),
        interruptedQuestions: suspend (String) -> List<InterruptedQuestion> = { emptyList() },
        dismissInterruptedQuestions: suspend (String) -> Unit = {},
        interruptedRuns: suspend (String) -> List<InterruptedRun> = { emptyList() },
        dismissInterruptedRun: suspend (String) -> Unit = {},
    ): ChatViewModel {
        val store = ConversationStore(
            runtime = runtime,
            scope = backgroundScope,
            ioDispatcher = dispatcher,
            strings = { ConversationStrings.fallback() },
            decorate = { state, sessionId ->
                var next = state
                val questions = interruptedQuestions(sessionId)
                if (questions.isNotEmpty() && next.messages.none { it.notice is TurnNotice.InterruptedQuestions }) {
                    next = next.copy(
                        messages = next.messages + interruptedNotice(
                            next.messages,
                            TurnNotice.InterruptedQuestions(questions.size),
                        ),
                    )
                }
                val runs = interruptedRuns(sessionId)
                if (runs.isNotEmpty() && next.messages.none { it.notice is TurnNotice.InterruptedRun }) {
                    next = next.copy(
                        messages = next.messages + interruptedNotice(
                            next.messages,
                            TurnNotice.InterruptedRun(runs.size),
                        ),
                    )
                }
                next
            },
        )
        store.start()
        return ChatViewModel(
            runtime = runtime,
            store = store,
            providers = FakeProviders(),
            modelConfigStore = settings,
            attachmentStore = attachmentStore,
            prepareRuntime = {},
            autoRetry = kotlinx.coroutines.flow.flowOf(autoRetry),
            skillExpander = skillExpander,
            ioDispatcher = dispatcher,
            dismissInterruptedQuestions = dismissInterruptedQuestions,
            dismissInterruptedRun = dismissInterruptedRun,
        )
    }

    private fun interruptedNotice(messages: List<AssistantMessage>, notice: TurnNotice): AssistantMessage {
        val now = System.currentTimeMillis()
        return AssistantMessage(
            id = nextMessageId(messages),
            role = AssistantRole.ASSISTANT,
            text = "",
            status = MessageStatus.DONE,
            startedAt = now,
            finishedAt = now,
            notice = notice,
        )
    }

    private fun TurnNotice?.isInterruptedNoticeForTest(): Boolean =
        this is TurnNotice.InterruptedQuestions || this is TurnNotice.InterruptedRun

    private fun interruptedRun(sessionId: String) = InterruptedRun(
        sessionId = sessionId,
        runId = "run-$sessionId",
        startedAt = 2L,
        source = TurnSource.USER,
    )

    private fun bot(id: String, name: String = "Bot $id") = RuntimeWorkspace(
        id = id,
        name = name,
        cwd = HOME_CWD,
    )

    private fun interruptedQuestion(sessionId: String) = InterruptedQuestion(
        requestId = "req-$sessionId",
        sessionId = sessionId,
        toolCallId = "call-$sessionId",
        questions = listOf(UserQuestion(id = "q1", question = "Continue?")),
        createdAt = 1L,
    )

    @Test
    fun botTitleRemainsWorkspaceNameAcrossLanguageSwitchAndSend() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()

        viewModel.updateUiStrings(ConversationStrings.fallback().copy(newChatTitle = "新对话"))
        viewModel.onInputChange("hello")
        viewModel.send()

        assertEquals("Home", viewModel.state.value.conversationTitle)
        assertEquals("hello", viewModel.state.value.messages.first().text)
    }

    @Test
    fun sendShowsWorkingStateImmediatelyAndFinishes() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()

        viewModel.onInputChange("hello")
        viewModel.send()

        val sending = viewModel.state.value
        assertTrue(sending.sending)
        assertEquals(RuntimeActivity.Thinking, sending.activity)
        assertEquals(2, sending.messages.size)
        assertEquals(MessageStatus.RUNNING, sending.messages.last().status)
        assertTrue(sending.conversationTitle.isNotBlank())

        runtime.emitFor(viewModel.state.value.conversationId!!, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(viewModel.state.value.conversationId!!, RuntimeEvent.TextDelta(runtime.runId, "hi"))
        runtime.emitFor(viewModel.state.value.conversationId!!, RuntimeEvent.RunFinished(runtime.runId, "hi", RunStatus.DONE, 2000L))
        settle()

        val finished = viewModel.state.value
        assertFalse(finished.sending)
        assertEquals("hi", finished.messages.last().text)
        assertEquals(MessageStatus.DONE, finished.messages.last().status)
    }

    @Test
    fun externalRunWithPromptAppearsInActiveConversation() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()

        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L, prompt = "from overlay"))
        runCurrent()
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "answer"))
        runCurrent()
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished(runtime.runId, "answer", RunStatus.DONE, 2000L))
        advanceTimeBy(20)
        runCurrent()

        val messages = viewModel.state.value.messages
        assertEquals(listOf("from overlay", "answer"), messages.map { it.text })
        assertEquals(AssistantRole.USER, messages[0].role)
        assertEquals(AssistantRole.ASSISTANT, messages[1].role)
        assertEquals(MessageStatus.DONE, messages[1].status)
        assertFalse(viewModel.state.value.sending)
    }

    @Test
    fun updateUiStringsLocalizesSubsequentEvents() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.updateUiStrings(ConversationStrings.fallback().copy(requestFailed = "localized failure"))

        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.RunFailed(runtime.runId, "unexpected"))
        settle()

        assertEquals("localized failure", viewModel.state.value.messages.last().error)
    }

    @Test
    fun ignoresStaleRunEvents() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted("run-1", 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta("run-2", "stale"))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta("run-1", "fresh"))
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished("run-1", "fresh", RunStatus.DONE, 2000L))
        settle()
        assertEquals("fresh", viewModel.state.value.messages.last().text)
    }

    @Test
    fun keepsToolTextAndTrailingAnswerSteps() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("do it")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "starting"))
        runtime.emitFor(
            sessionId,
            RuntimeEvent.ToolStarted(
                runId = runtime.runId,
                callId = "call-1",
                name = "bash",
                arguments = mapOf("command" to "sleep 1"),
                startedAt = 1200L,
            ),
        )
        runtime.emitFor(
            sessionId,
            RuntimeEvent.ToolFinished(
                runId = runtime.runId,
                callId = "call-1",
                name = "bash",
                result = "ok",
                isError = false,
                durationMs = 1000L,
            ),
        )
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "done"))
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished(runtime.runId, "done", RunStatus.DONE, 3000L))
        settle()

        val message = viewModel.state.value.messages.last()
        assertEquals("done", message.text)
        assertEquals(3, message.steps.size)
        assertTrue(message.steps[0] is AssistantStep.Text)
        assertEquals("starting", (message.steps[0] as AssistantStep.Text).text)
        assertTrue(message.steps[1] is AssistantStep.Tool)
        assertEquals("done", (message.steps[2] as AssistantStep.Text).text)
    }

    @Test
    fun switchingBackShowsCachedMessagesBeforeBotOpens() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "from a")),
                "bot:bot-b" to listOf(AssistantMessage(2, AssistantRole.USER, "from b")),
            )
        }
        val viewModel = viewModel(runtime)
        settle()
        assertEquals("from a", viewModel.state.value.messages.single().text)

        viewModel.selectBot("bot-b")
        assertTrue(viewModel.state.value.switchingConversation)
        settle()
        assertEquals("from b", viewModel.state.value.messages.single().text)

        viewModel.selectBot(HOME_ID)
        assertFalse(viewModel.state.value.switchingConversation)
        assertEquals("bot:home", viewModel.state.value.conversationId)
        assertEquals("from a", viewModel.state.value.messages.single().text)
        settle()
        assertEquals("bot:home", viewModel.state.value.conversationId)
        assertEquals(HOME_ID, runtime.openCalls.last())
    }

    @Test
    fun insertsInterruptedQuestionNoticeAfterOpeningSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "hello")))
        }
        val queries = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedQuestions = { sessionId ->
                queries += sessionId
                if (sessionId == "bot:home") listOf(interruptedQuestion(sessionId)) else emptyList()
            },
        )
        settle()

        assertEquals(listOf("bot:home"), queries)
        val message = viewModel.state.value.messages.last()
        assertEquals(TurnNotice.InterruptedQuestions(1), message.notice)
        assertEquals(2, viewModel.state.value.messages.size)
    }

    @Test
    fun keepsInterruptedQuestionNoticeAcrossBotSwitches() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "from a")),
                "bot:bot-b" to listOf(AssistantMessage(2, AssistantRole.USER, "from b")),
            )
        }
        val queries = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedQuestions = { sessionId ->
                queries += sessionId
                if (sessionId == "bot:home") listOf(interruptedQuestion(sessionId)) else emptyList()
            },
        )
        settle()

        viewModel.selectBot("bot-b")
        settle()
        viewModel.selectBot(HOME_ID)
        settle()

        assertEquals(1, queries.count { it == "bot:home" })
        assertEquals(1, viewModel.state.value.messages.count { message ->
            message.notice is TurnNotice.InterruptedQuestions
        })
    }

    @Test
    fun dismissesInterruptedQuestionsOnNextMessage() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "hello")))
        }
        val dismissed = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedQuestions = { sessionId -> listOf(interruptedQuestion(sessionId)) },
            dismissInterruptedQuestions = { sessionId -> dismissed += sessionId },
        )
        settle()

        viewModel.onInputChange("continue please")
        viewModel.send()
        settle()

        assertEquals(listOf("bot:home"), dismissed)
        assertEquals("continue please", runtime.sent.single())
        assertTrue(viewModel.state.value.messages.none { message ->
            message.notice is TurnNotice.InterruptedQuestions
        })
    }

    @Test
    fun insertsInterruptedRunNoticeAfterOpeningSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "hello")))
        }
        val queries = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedRuns = { sessionId ->
                queries += sessionId
                if (sessionId == "bot:home") listOf(interruptedRun(sessionId)) else emptyList()
            },
        )
        settle()

        assertEquals(listOf("bot:home"), queries)
        val message = viewModel.state.value.messages.last()
        assertEquals(TurnNotice.InterruptedRun(1), message.notice)
        assertEquals(2, viewModel.state.value.messages.size)
    }

    @Test
    fun keepsInterruptedRunNoticeAcrossBotSwitches() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "from a")),
                "bot:bot-b" to listOf(AssistantMessage(2, AssistantRole.USER, "from b")),
            )
        }
        val queries = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedRuns = { sessionId ->
                queries += sessionId
                if (sessionId == "bot:home") listOf(interruptedRun(sessionId)) else emptyList()
            },
        )
        settle()

        viewModel.selectBot("bot-b")
        settle()
        viewModel.selectBot(HOME_ID)
        settle()

        assertEquals(1, queries.count { it == "bot:home" })
        assertEquals(1, viewModel.state.value.messages.count { message ->
            message.notice is TurnNotice.InterruptedRun
        })
    }

    @Test
    fun dismissesInterruptedRunOnNextMessage() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "hello")))
        }
        val dismissed = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedRuns = { sessionId -> listOf(interruptedRun(sessionId)) },
            dismissInterruptedRun = { sessionId -> dismissed += sessionId },
        )
        settle()

        viewModel.onInputChange("continue please")
        viewModel.send()
        settle()

        assertEquals(listOf("bot:home"), dismissed)
        assertEquals("continue please", runtime.sent.single())
        assertTrue(viewModel.state.value.messages.none { message ->
            message.notice is TurnNotice.InterruptedRun
        })
    }

    @Test
    fun removesBothInterruptedNoticesAfterSendingMessage() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "hello")))
        }
        val dismissedQuestions = mutableListOf<String>()
        val dismissedRuns = mutableListOf<String>()
        val viewModel = viewModel(
            runtime,
            interruptedQuestions = { sessionId -> listOf(interruptedQuestion(sessionId)) },
            dismissInterruptedQuestions = { sessionId -> dismissedQuestions += sessionId },
            interruptedRuns = { sessionId -> listOf(interruptedRun(sessionId)) },
            dismissInterruptedRun = { sessionId -> dismissedRuns += sessionId },
        )
        settle()
        assertEquals(2, viewModel.state.value.messages.count { message -> message.notice.isInterruptedNoticeForTest() })

        viewModel.onInputChange("continue please")
        viewModel.send()
        settle()

        assertTrue(viewModel.state.value.messages.none { message -> message.notice.isInterruptedNoticeForTest() })
        assertEquals(listOf("bot:home"), dismissedQuestions)
        assertEquals(listOf("bot:home"), dismissedRuns)
    }

    @Test
    fun doesNotRestoreInterruptedRunNoticeAfterSwitchingBack() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "from a")),
                "bot:bot-b" to listOf(AssistantMessage(2, AssistantRole.USER, "from b")),
            )
        }
        val interrupted = mutableListOf(interruptedRun("bot:home"))
        val viewModel = viewModel(
            runtime,
            interruptedRuns = { sessionId -> interrupted.filter { run -> run.sessionId == sessionId } },
            dismissInterruptedRun = { sessionId -> interrupted.removeAll { run -> run.sessionId == sessionId } },
        )
        settle()
        assertEquals(2, viewModel.state.value.messages.size)

        viewModel.onInputChange("continue please")
        viewModel.send()
        settle()
        assertTrue(viewModel.state.value.messages.none { message ->
            message.notice is TurnNotice.InterruptedRun
        })

        viewModel.selectBot("bot-b")
        settle()
        viewModel.selectBot(HOME_ID)
        settle()

        assertTrue(viewModel.state.value.messages.none { message ->
            message.notice is TurnNotice.InterruptedRun
        })
    }

    @Test
    fun insertsInterruptedQuestionAndRunNoticesTogether() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf("bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "hello")))
        }
        val viewModel = viewModel(
            runtime,
            interruptedQuestions = { sessionId -> listOf(interruptedQuestion(sessionId)) },
            interruptedRuns = { sessionId -> listOf(interruptedRun(sessionId)) },
        )
        settle()

        val messages = viewModel.state.value.messages
        assertEquals(3, messages.size)
        assertEquals(TurnNotice.InterruptedQuestions(1), messages[1].notice)
        assertEquals(TurnNotice.InterruptedRun(1), messages[2].notice)
    }

    @Test
    fun backgroundRunKeepsStreamingAfterSwitchingAway() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf(
                "bot:home" to emptyList(),
                "bot:bot-b" to listOf(AssistantMessage(1, AssistantRole.USER, "from b")),
            )
        }
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "partial"))

        viewModel.selectBot("bot-b")
        settle()
        assertEquals("from b", viewModel.state.value.messages.single().text)

        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, " more"))
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished(runtime.runId, "partial more", RunStatus.DONE, 2000L))
        settle()
        runtime.histories = runtime.histories + (sessionId to listOf(
            AssistantMessage(1, AssistantRole.USER, "hello"),
            AssistantMessage(2, AssistantRole.ASSISTANT, "partial more"),
        ))

        viewModel.selectBot(HOME_ID)
        settle()
        val finished = viewModel.state.value
        assertEquals("partial more", finished.messages.last().text)
        assertEquals(MessageStatus.DONE, finished.messages.last().status)
        assertFalse(finished.sending)
    }

    @Test
    fun attachmentImportedAfterSwitchingSessionIsDiscarded() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf("bot:home" to emptyList(), "bot:bot-b" to emptyList())
        }
        val store = FakeAttachmentStore()
        val viewModel = viewModel(runtime, attachmentStore = store)
        settle()
        val sessionA = viewModel.state.value.conversationId!!
        val root = java.nio.file.Files.createTempDirectory("sora-attachment").toFile()
        val ref = AttachmentRef(
            id = "att-1",
            name = "notes.txt",
            mime = "text/plain",
            size = 3L,
            path = "attachments/att-1_notes.txt",
            kind = io.github.sadami3066.sora.data.AttachmentKind.TEXT,
        )
        val file = store.file(ref, root)
        file.parentFile?.mkdirs()
        file.writeText("abc")
        val ready = CompletableDeferred<AttachmentImport>()
        store.ready = ready

        viewModel.launchAttachmentImport(sessionA, root) { ready.await() }
        advanceTimeBy(1L)
        viewModel.selectBot("bot-b")
        settle()
        ready.complete(AttachmentImport.Imported(ref))
        settle()

        assertEquals("bot:bot-b", viewModel.state.value.conversationId)
        assertTrue(viewModel.state.value.attachments.isEmpty())
        assertFalse(file.exists())
        root.deleteRecursively()
    }

    @Test
    fun anotherBotCanStartWhileFirstBotIsRunning() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
        }
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("first")
        viewModel.send()
        val firstSession = viewModel.state.value.conversationId!!
        runtime.emitFor(firstSession, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        assertTrue(viewModel.state.value.sending)

        viewModel.selectBot("bot-b")
        settle()
        val secondSession = viewModel.state.value.conversationId!!
        assertEquals("bot:bot-b", secondSession)
        assertTrue(secondSession != firstSession)
        assertFalse(viewModel.state.value.sending)

        runtime.emitFor(firstSession, RuntimeEvent.TextDelta(runtime.runId, "background"))
        runtime.emitFor(firstSession, RuntimeEvent.RunFinished(runtime.runId, "background", RunStatus.DONE, 2000L))
        runtime.histories = runtime.histories + (firstSession to listOf(
            AssistantMessage(1, AssistantRole.USER, "first"),
            AssistantMessage(2, AssistantRole.ASSISTANT, "background"),
        ))

        viewModel.openConversationById(firstSession)
        settle()
        assertEquals("background", viewModel.state.value.messages.last().text)
        assertEquals(MessageStatus.DONE, viewModel.state.value.messages.last().status)
    }

    @Test
    fun batchesRapidDeltasWithoutLosingText() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("stream")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "a"))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "b"))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "c"))
        settle()
        val streamed = viewModel.state.value.messages.last()
        assertEquals("abc", streamed.steps.filterIsInstance<AssistantStep.Text>().last().text)

        runtime.emitFor(sessionId, RuntimeEvent.RunFinished(runtime.runId, "abc", RunStatus.DONE, 2000L))
        settle()
        assertEquals("abc", viewModel.state.value.messages.last().text)
        assertEquals(MessageStatus.DONE, viewModel.state.value.messages.last().status)
    }

    @Test
    fun quotedReplyPrefixesPromptAndShowsInUserMessage() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()

        viewModel.quote(9, "**重点**内容")
        assertEquals("重点内容", viewModel.state.value.quote?.text)

        viewModel.onInputChange("展开说说")
        viewModel.send()
        settle()

        assertEquals("> 重点内容\n\n展开说说", runtime.sent.single())
        assertEquals("> 重点内容\n\n展开说说", viewModel.state.value.messages.first().text)
        assertNull(viewModel.state.value.quote)
    }


    @Test
    fun blankCachedConversationAlwaysReloadsHistory() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf("bot:bot-b" to emptyList())
        }
        val viewModel = viewModel(runtime)
        settle()
        viewModel.selectBot("bot-b")
        settle()
        val botBSessionId = viewModel.state.value.conversationId!!
        assertEquals("bot:bot-b", botBSessionId)
        assertTrue(viewModel.state.value.messages.isEmpty())

        runtime.histories = runtime.histories + (botBSessionId to listOf(
            AssistantMessage(1, AssistantRole.USER, "reminder body"),
        ))
        viewModel.selectBot(HOME_ID)
        settle()
        viewModel.selectBot("bot-b")
        settle()

        assertEquals(1, viewModel.state.value.messages.size)
        assertEquals("reminder body", viewModel.state.value.messages.single().text)
        assertTrue((runtime.historyCalls[botBSessionId] ?: 0) >= 1)
        assertTrue(viewModel.state.value.historyLoaded)
    }

    @Test
    fun turnInjectedCreatesPlaceholderAndStreams() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        val sessionId = viewModel.state.value.conversationId!!
        val raw = "[Reminder] 喝水\nThis is a reminder you set; it is due now.\n\n喝水提醒"

        runtime.emitFor(sessionId, RuntimeEvent.TurnInjected("run-t", raw, "喝水"))
        settle()

        val injected = viewModel.state.value
        assertTrue(injected.sending)
        assertEquals(2, injected.messages.size)
        val user = injected.messages[0]
        assertEquals(AssistantRole.USER, user.role)
        assertEquals("喝水提醒", user.text)
        assertEquals("喝水", user.reminder)
        val assistant = injected.messages[1]
        assertEquals(AssistantRole.ASSISTANT, assistant.role)
        assertTrue(assistant.streaming)
        assertEquals("run-t", assistant.runId)

        runtime.emitFor(sessionId, RuntimeEvent.TextDelta("run-t", "收到"))
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished("run-t", "收到", RunStatus.DONE, 2000L))
        settle()
        assertEquals("收到", viewModel.state.value.messages.last().text)
        assertFalse(viewModel.state.value.sending)
    }

    @Test
    fun retryRegeneratesReplyWithoutResendingUserText() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.RunFailed(runtime.runId, "402 Insufficient Balance"))
        settle()

        val failed = viewModel.state.value.messages.last()
        assertEquals(MessageStatus.FAILED, failed.status)
        assertEquals(ConversationStrings.fallback().withCode(ConversationStrings.fallback().insufficientBalance, "402"), failed.error)

        viewModel.retry(failed.id)
        settle()

        assertEquals(listOf("hello"), runtime.sent)
        assertEquals(1, runtime.retried)
        val messages = viewModel.state.value.messages
        assertEquals(2, messages.size)
        assertEquals(AssistantRole.USER, messages[0].role)
        assertTrue(messages[1].retrying)
        assertEquals(MessageStatus.RUNNING, messages[1].status)

        runtime.emitFor(sessionId, RuntimeEvent.RunStarted("run-2", 5000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta("run-2", "world"))
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished("run-2", "world", RunStatus.DONE, 6000L))
        settle()
        val finished = viewModel.state.value.messages.last()
        assertEquals(MessageStatus.DONE, finished.status)
        assertEquals("world", finished.text)
        assertFalse(finished.retrying)
        assertNull(finished.error)
    }

    @Test
    fun autoRetryRegeneratesAfterTransientFailure() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime, autoRetry = true)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.RunFailed(runtime.runId, "Network unreachable"))
        settle()

        assertEquals(1, runtime.retried)
        val messages = viewModel.state.value.messages
        assertEquals(2, messages.size)
        assertTrue(messages.last().retrying)
        assertEquals(MessageStatus.RUNNING, messages.last().status)
        assertTrue(viewModel.state.value.sending)
    }

    @Test
    fun autoRetryLabelSurvivesHostTerminalActivityClear() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime, autoRetry = true)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.RunFailed(runtime.runId, "Network unreachable"))
        runCurrent()
        advanceTimeBy(1L)

        runtime.emitFor(sessionId, RuntimeEvent.ActivityChanged(runtime.runId, null))
        runCurrent()
        advanceTimeBy(1L)

        val retrying = viewModel.state.value
        assertTrue(retrying.sending)
        assertEquals(RuntimeActivity.Retrying(1), retrying.activity)
        assertEquals(0, runtime.retried)

        advanceTimeBy(2_500L)
        settle()

        assertEquals(1, runtime.retried)
        assertEquals(RuntimeActivity.Thinking, viewModel.state.value.activity)
    }

    @Test
    fun stopCancelsPendingAutoRetry() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime, autoRetry = true)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.RunFailed(runtime.runId, "Network unreachable"))
        advanceTimeBy(1L)

        assertTrue(viewModel.state.value.sending)
        assertEquals(0, runtime.retried)

        viewModel.stop()
        advanceTimeBy(2_500L)
        settle()

        assertEquals(0, runtime.retried)
        assertFalse(viewModel.state.value.sending)
        assertEquals(listOf(sessionId), runtime.stopped)
    }

    @Test
    fun autoRetrySkipsTimeouts() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime, autoRetry = true)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.RunFailed(runtime.runId, "request timed out"))
        settle()

        assertEquals(0, runtime.retried)
        assertEquals(MessageStatus.FAILED, viewModel.state.value.messages.last().status)
        assertFalse(viewModel.state.value.sending)
    }

    @Test
    fun eachBotKeepsItsOwnModel() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf("bot:home" to emptyList(), "bot:bot-b" to emptyList())
            sessionModels = mutableMapOf(
                "bot:home" to SessionModelSnapshot("deepseek", "model", ThinkingLevel.OFF),
                "bot:bot-b" to SessionModelSnapshot("deepseek", "model", ThinkingLevel.OFF),
            )
        }
        val settings = FakeSettings()
        val viewModel = viewModel(runtime, settings = settings)
        settle()
        assertEquals("bot:home", viewModel.state.value.conversationId)
        assertEquals("model", viewModel.state.value.modelId)

        viewModel.selectBot("bot-b")
        settle()
        assertEquals("model", viewModel.state.value.modelId)

        viewModel.setModel("model-2")
        settle()
        assertEquals("model-2", viewModel.state.value.modelId)
        assertEquals("model-2", runtime.sessionModels["bot:bot-b"]?.modelId)
        assertEquals("model", runtime.sessionModels["bot:home"]?.modelId)
        assertTrue(settings.saved.isEmpty())

        viewModel.selectBot(HOME_ID)
        settle()
        assertEquals("bot:home", viewModel.state.value.conversationId)
        assertEquals("model", viewModel.state.value.modelId)
    }

    @Test
    fun lostTerminalReconcilesAfterBusyDisappears() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        settle()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "partial"))
        settle()
        assertTrue(viewModel.state.value.sending)

        runtime.setBusy(setOf(sessionId))
        settle()
        runtime.histories = mapOf(
            sessionId to listOf(
                AssistantMessage(1, AssistantRole.USER, "hello"),
                AssistantMessage(2, AssistantRole.ASSISTANT, "final from history"),
            ),
        )
        runtime.setBusy(emptySet())
        advanceTimeBy(600L)
        settle()

        assertFalse(viewModel.state.value.sending)
        assertEquals("final from history", viewModel.state.value.messages.last().text)
        assertEquals(MessageStatus.DONE, viewModel.state.value.messages.last().status)
    }

    @Test
    fun foregroundReconcilesStuckSending() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        settle()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "partial"))
        settle()
        assertTrue(viewModel.state.value.sending)

        runtime.histories = mapOf(
            sessionId to listOf(
                AssistantMessage(1, AssistantRole.USER, "hello"),
                AssistantMessage(2, AssistantRole.ASSISTANT, "finished elsewhere"),
            ),
        )
        viewModel.onAppForeground()
        settle()

        assertFalse(viewModel.state.value.sending)
        assertEquals("finished elsewhere", viewModel.state.value.messages.last().text)
    }

    @Test
    fun stopWithoutActiveRunReconcilesInsteadOfHanging() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("hello")
        viewModel.send()
        settle()
        val sessionId = viewModel.state.value.conversationId!!
        runtime.histories = mapOf(
            sessionId to listOf(AssistantMessage(1, AssistantRole.USER, "hello")),
        )
        viewModel.stop()
        advanceTimeBy(600L)
        settle()

        assertEquals(listOf(sessionId), runtime.stopped)
        assertFalse(viewModel.state.value.sending)
        assertEquals(1, viewModel.state.value.messages.size)
    }

    @Test
    fun runErrorMapsInsufficientBalance() {
        val strings = ConversationStrings.fallback()
        assertEquals(strings.withCode(strings.insufficientBalance, "402"), strings.runError("402 Insufficient Balance"))
        assertEquals(strings.insufficientBalance, strings.runError("insufficient_quota"))
        assertEquals(strings.withCode(strings.invalidApiKey, "401"), strings.runError("401 API key invalid"))
        assertEquals(strings.withCode(strings.modelUnavailable, "404"), strings.runError("404 model not found"))
        assertEquals(strings.withCode(strings.serviceUnavailable, "503"), strings.runError("HTTP 503"))
        assertEquals(strings.requestFailed, strings.runError("weird failure"))
        assertEquals(strings.timeout, strings.runError("request timed out"))
        assertEquals(strings.requestFailed, strings.runError(null))
    }

    @Test
    fun miniappSkillExpandsPromptBeforeSending() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(SkillExpansion("miniapp", SKILL_PROMPT))
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.onInputChange("/skill:miniapp build a todo app")
        viewModel.send()
        assertTrue(viewModel.state.value.sending)
        settle()

        assertEquals(listOf(Triple(HOME_CWD, "miniapp", "build a todo app")), expander.calls)
        assertEquals(SKILL_PROMPT, runtime.sent.single())
        assertEquals(SKILL_PROMPT, viewModel.state.value.messages.first().text)
        assertEquals("Home", viewModel.state.value.conversationTitle)
        assertEquals("", viewModel.state.value.input)
    }

    @Test
    fun miniappSkillWithoutArgsKeepsBotTitle() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(SkillExpansion("miniapp", SKILL_PROMPT))
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.onInputChange("/skill:miniapp")
        viewModel.send()
        settle()

        assertEquals(Triple(HOME_CWD, "miniapp", ""), expander.calls.single())
        assertEquals(SKILL_PROMPT, runtime.sent.single())
        assertEquals("Home", viewModel.state.value.conversationTitle)
    }

    @Test
    fun skillNamespaceExpandsNamedSkill() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(SkillExpansion("pdf-tools", SKILL_PROMPT))
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.onInputChange("/skill:pdf-tools extract tables")
        viewModel.send()
        settle()

        assertEquals(Triple(HOME_CWD, "pdf-tools", "extract tables"), expander.calls.single())
        assertEquals(SKILL_PROMPT, runtime.sent.single())
    }

    @Test
    fun trailingSkillMentionExpandsInlineBeforeSending() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(SkillExpansion("miniapp", SKILL_PROMPT))
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.onInputChange("使用一下这个skill /skill:miniapp")
        viewModel.send()
        assertTrue(viewModel.state.value.sending)
        settle()

        assertEquals(listOf(Triple(HOME_CWD, "miniapp", "")), expander.calls)
        assertEquals("$SKILL_PROMPT\n\n使用一下这个skill", runtime.sent.single())
        assertEquals("Home", viewModel.state.value.conversationTitle)
    }

    @Test
    fun trailingUnknownSkillShowsErrorWithoutSending() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(null)
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.onInputChange("使用一下这个skill /skill:miniapp")
        viewModel.send()
        settle()

        assertEquals(Triple(HOME_CWD, "miniapp", ""), expander.calls.single())
        assertFalse(viewModel.state.value.sending)
        assertTrue(runtime.sent.isEmpty())
        assertEquals(ConversationStrings.fallback().skillMissing("miniapp"), viewModel.state.value.error)
    }

    @Test
    fun refreshAvailableSkillsLoadsCwdSkills() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(
            result = null,
            available = listOf(SkillSummary("foo", "Foo helper")),
        )
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.refreshAvailableSkills()
        settle()

        assertEquals(listOf("foo"), viewModel.availableSkills.value.map { it.name })
        assertEquals(listOf(HOME_CWD), expander.listCalls)
    }

    @Test
    fun missingSkillExpanderShowsError() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()

        viewModel.onInputChange("/skill:nope do it")
        viewModel.send()
        settle()

        assertFalse(viewModel.state.value.sending)
        assertTrue(runtime.sent.isEmpty())
        assertEquals(ConversationStrings.fallback().skillMissing("nope"), viewModel.state.value.error)
        assertEquals("/skill:nope do it", viewModel.state.value.input)
    }

    @Test
    fun unknownSkillShowsErrorWithoutSending() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val expander = FakeSkillExpander(null)
        val viewModel = viewModel(runtime, skillExpander = expander)
        settle()

        viewModel.onInputChange("/skill:miniapp build something")
        viewModel.send()
        settle()

        assertEquals(Triple(HOME_CWD, "miniapp", "build something"), expander.calls.single())
        assertFalse(viewModel.state.value.sending)
        assertTrue(runtime.sent.isEmpty())
        assertEquals(ConversationStrings.fallback().skillMissing("miniapp"), viewModel.state.value.error)
    }

    @Test
    fun selectBotPrefillsInput() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
        }
        val viewModel = viewModel(runtime)
        settle()

        viewModel.selectBot("bot-b", initialInput = "/skill:miniapp build a todo app")
        settle()

        assertEquals("/skill:miniapp build a todo app", viewModel.state.value.input)
        assertTrue(viewModel.state.value.messages.isEmpty())
    }

    @Test
    fun sendWhileBusySteersCurrentInput() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("first")
        viewModel.send()
        settle()
        assertTrue(viewModel.state.value.sending)

        viewModel.onInputChange("change direction")
        viewModel.send()
        settle()

        assertEquals(listOf("change direction"), runtime.steered)
        assertEquals("", viewModel.state.value.input)
    }

    @Test
    fun sendWhileBusyRejectsCommands() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("first")
        viewModel.send()
        settle()

        viewModel.onInputChange("/compact")
        viewModel.send()
        settle()

        assertEquals(ConversationStrings.fallback().stopBeforeCommand, viewModel.state.value.error)
        assertTrue(runtime.steered.isEmpty())
    }

    @Test
    fun followUpNowQueuesWhileBusy() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("first")
        viewModel.send()
        settle()

        viewModel.onInputChange("after this")
        viewModel.followUpNow()
        settle()

        assertEquals(listOf("after this"), runtime.followUps)
        assertEquals("", viewModel.state.value.input)
    }

    @Test
    fun stopRestoresDroppedQueueText() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("first")
        viewModel.send()
        settle()
        runtime.stopDropped = listOf("queued one", "queued two")

        viewModel.stop()
        settle()

        assertEquals("queued one\n\nqueued two", viewModel.state.value.input)
        assertEquals(emptyList<QueuedInput>(), viewModel.state.value.queuedInputs)
    }

    @Test
    fun queuedInputEventsUpdateQueueAndDroppedTextsRestoreInput() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        val sessionId = viewModel.state.value.conversationId!!

        runtime.emitFor(
            sessionId,
            RuntimeEvent.QueueChanged(
                runtime.runId,
                steering = listOf("steer text"),
                followUp = listOf("follow text"),
            ),
        )
        settle()
        assertEquals(
            listOf(
                QueuedInput(InputQueueKind.STEER, "steer text"),
                QueuedInput(InputQueueKind.FOLLOW_UP, "follow text"),
            ),
            viewModel.state.value.queuedInputs,
        )

        runtime.emitFor(sessionId, RuntimeEvent.QueuedInputsDropped(listOf("lost text"), runtime.runId))
        settle()
        assertEquals(emptyList<QueuedInput>(), viewModel.state.value.queuedInputs)
        assertEquals("lost text", viewModel.state.value.input)
    }

    @Test
    fun userInputAdmittedSplitsAssistantMessage() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        viewModel.onInputChange("first")
        viewModel.send()
        settle()
        val sessionId = viewModel.state.value.conversationId!!

        runtime.emitFor(sessionId, RuntimeEvent.RunStarted(runtime.runId, 1000L))
        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "before steering"))
        runtime.emitFor(sessionId, RuntimeEvent.UserInputAdmitted(runtime.runId, "steer text"))
        settle()

        val messages = viewModel.state.value.messages
        assertEquals(4, messages.size)
        assertEquals(MessageStatus.DONE, messages[1].status)
        assertFalse(messages[1].streaming)
        assertEquals(AssistantRole.USER, messages[2].role)
        assertEquals("steer text", messages[2].text)
        assertEquals(AssistantRole.ASSISTANT, messages[3].role)
        assertTrue(messages[3].streaming)
        assertEquals(runtime.runId, messages[3].runId)
        assertTrue(viewModel.state.value.sending)

        runtime.emitFor(sessionId, RuntimeEvent.TextDelta(runtime.runId, "after steering"))
        runtime.emitFor(sessionId, RuntimeEvent.RunFinished(runtime.runId, "after steering", RunStatus.DONE, 4000L))
        settle()
        assertEquals("after steering", viewModel.state.value.messages.last().text)
        assertEquals(MessageStatus.DONE, viewModel.state.value.messages.last().status)
    }

    private fun multiBotRuntime(count: Int): FakeAgentRuntime {
        val extras = (2..count).map { index -> bot("bot-$index", "Bot $index") }
        return FakeAgentRuntime().apply {
            extraProjects += extras
            histories = (listOf(home) + extras).associate { ws ->
                AgentRuntime.botSessionId(ws.id) to listOf(AssistantMessage(1, AssistantRole.USER, ws.id))
            }
        }
    }

    @Test
    fun restoresDraftQuoteAndAttachmentsWhenSwitchingBack() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf(
                "bot:home" to listOf(AssistantMessage(1, AssistantRole.USER, "from a")),
                "bot:bot-b" to listOf(AssistantMessage(2, AssistantRole.USER, "from b")),
            )
        }
        val attachment = AttachmentRef(
            id = "att-1",
            name = "photo.png",
            mime = "image/png",
            size = 12L,
            path = "attachments/att-1_photo.png",
            kind = AttachmentKind.IMAGE,
        )
        val viewModel = viewModel(runtime)
        settle()

        viewModel.selectBot("bot-b")
        settle()
        viewModel.onInputChange("draft b")
        viewModel.quote(2L, "from b")
        viewModel.launchAttachmentImport("bot:bot-b", java.io.File(HOME_CWD)) {
            AttachmentImport.Imported(attachment)
        }
        settle()
        val quote = QuotedMessage(2L, "from b")
        assertEquals(quote, viewModel.state.value.quote)
        assertEquals(listOf(attachment), viewModel.state.value.attachments)

        viewModel.selectBot(HOME_ID)
        assertEquals("", viewModel.state.value.input)
        assertNull(viewModel.state.value.quote)
        assertTrue(viewModel.state.value.attachments.isEmpty())
        settle()

        viewModel.selectBot("bot-b")
        assertEquals("draft b", viewModel.state.value.input)
        assertEquals(quote, viewModel.state.value.quote)
        assertEquals(listOf(attachment), viewModel.state.value.attachments)
        settle()
    }

    @Test
    fun doesNotRestoreStaleQueuedInputsFromCachedSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf("bot:home" to emptyList(), "bot:bot-b" to emptyList())
        }
        val viewModel = viewModel(runtime)
        settle()
        viewModel.selectBot("bot-b")
        settle()
        val sessionB = viewModel.state.value.conversationId!!
        runtime.emitFor(
            sessionB,
            RuntimeEvent.QueueChanged(runtime.runId, steering = listOf("steer b"), followUp = listOf("follow b")),
        )
        settle()
        val queued = listOf(
            QueuedInput(InputQueueKind.STEER, "steer b"),
            QueuedInput(InputQueueKind.FOLLOW_UP, "follow b"),
        )
        assertEquals(queued, viewModel.state.value.queuedInputs)

        viewModel.selectBot(HOME_ID)
        settle()
        viewModel.selectBot("bot-b")
        assertEquals(emptyList<QueuedInput>(), viewModel.state.value.queuedInputs)
        settle()
    }

    @Test
    fun keepsScrollAnchorPerBotSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf("bot:home" to emptyList(), "bot:bot-b" to emptyList())
        }
        val viewModel = viewModel(runtime)
        settle()

        viewModel.updateScrollAnchor("bot:home", 6, 24)
        viewModel.updateScrollAnchor("bot:home", 7, 8, atBottom = true)
        assertEquals(ScrollAnchor(7, 8, atBottom = true), viewModel.scrollAnchorFor("bot:home"))
        assertNull(viewModel.scrollAnchorFor("bot:bot-b"))

        viewModel.selectBot("bot-b")
        settle()
        assertEquals(ScrollAnchor(7, 8, atBottom = true), viewModel.scrollAnchorFor("bot:home"))
        viewModel.updateScrollAnchor("bot:bot-b", 1, 0)

        viewModel.selectBot(HOME_ID)
        settle()
        assertEquals(ScrollAnchor(7, 8, atBottom = true), viewModel.scrollAnchorFor("bot:home"))
        assertEquals(ScrollAnchor(1, 0), viewModel.scrollAnchorFor("bot:bot-b"))
    }

    @Test
    fun evictsLeastRecentlyUsedSessionBeyondLimit() = runTest(dispatcher) {
        val runtime = multiBotRuntime(9)
        val viewModel = viewModel(runtime)
        settle()
        assertEquals("bot:home", viewModel.state.value.conversationId)
        viewModel.updateScrollAnchor("bot:home", 4, 12)

        for (index in 2..8) {
            viewModel.selectBot("bot-$index")
            settle()
        }

        viewModel.selectBot("bot-9")
        assertTrue(viewModel.state.value.switchingConversation)
        settle()
        assertNull(viewModel.scrollAnchorFor("bot:home"))

        viewModel.selectBot("bot-8")
        assertFalse(viewModel.state.value.switchingConversation)
        settle()

        viewModel.selectBot(HOME_ID)
        assertTrue(viewModel.state.value.switchingConversation)
        settle()
    }

    @Test
    fun keepsBusySessionWhenEvicting() = runTest(dispatcher) {
        val runtime = multiBotRuntime(9)
        val viewModel = viewModel(runtime)
        settle()
        runtime.setBusy(setOf("bot:home"))
        settle()

        for (index in 2..9) {
            viewModel.selectBot("bot-$index")
            settle()
        }

        viewModel.selectBot(HOME_ID)
        assertFalse(viewModel.state.value.switchingConversation)
        settle()

        viewModel.selectBot("bot-2")
        assertTrue(viewModel.state.value.switchingConversation)
        settle()
    }

    @Test
    fun onTrimMemoryClearsIdleSessionsAndKeepsCurrentAndBusy() = runTest(dispatcher) {
        val runtime = multiBotRuntime(9)
        val viewModel = viewModel(runtime)
        settle()
        runtime.setBusy(setOf("bot:home"))
        settle()
        for (index in 2..8) {
            viewModel.selectBot("bot-$index")
            settle()
        }
        viewModel.updateScrollAnchor("bot:bot-2", 3, 5)
        viewModel.updateScrollAnchor("bot:bot-3", 4, 6)

        viewModel.onTrimMemory(5)
        viewModel.selectBot("bot-2")
        assertFalse(viewModel.state.value.switchingConversation)
        settle()

        viewModel.onTrimMemory(10)
        assertEquals(ScrollAnchor(3, 5), viewModel.scrollAnchorFor("bot:bot-2"))
        assertNull(viewModel.scrollAnchorFor("bot:bot-3"))

        viewModel.updateScrollAnchor("bot:bot-4", 8, 1)
        viewModel.onTrimMemory(20)
        assertEquals(ScrollAnchor(8, 1), viewModel.scrollAnchorFor("bot:bot-4"))

        viewModel.selectBot("bot-3")
        assertTrue(viewModel.state.value.switchingConversation)
        settle()

        viewModel.selectBot(HOME_ID)
        assertFalse(viewModel.state.value.switchingConversation)
        settle()
    }

    private class FakeSkillExpander(
        private val result: SkillExpansion?,
        private val available: List<SkillSummary> = emptyList(),
    ) : SkillExpander {
        val calls = mutableListOf<Triple<String, String, String>>()
        val listCalls = mutableListOf<String>()

        override suspend fun expand(cwd: String, name: String, args: String): SkillExpansion? {
            calls += Triple(cwd, name, args)
            return result
        }

        override suspend fun list(cwd: String): List<SkillSummary> {
            listCalls += cwd
            return available
        }
    }

    @Test
    fun openSessionKeepsDeltasArrivingBeforeHistoryLands() = runTest(dispatcher) {
        val streaming = AssistantMessage(
            id = 0,
            role = AssistantRole.ASSISTANT,
            text = "",
            streaming = true,
            status = MessageStatus.RUNNING,
            startedAt = 1L,
            runId = "run-live",
        )
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
            histories = mapOf("bot:bot-b" to listOf(streaming))
        }
        val delayed = DelayedOpenRuntime(runtime)
        val viewModel = viewModel(delayed)
        settle()
        assertEquals("bot:home", viewModel.state.value.conversationId)

        delayed.gate = CompletableDeferred()
        viewModel.selectBot("bot-b")
        runCurrent()
        assertEquals("bot:bot-b", viewModel.state.value.conversationId)
        assertTrue(viewModel.state.value.switchingConversation)

        runtime.emitFor("bot:bot-b", RuntimeEvent.TextDelta("run-live", "late delta"))
        runCurrent()
        assertTrue(viewModel.state.value.messages.isEmpty())

        delayed.gate?.complete(Unit)
        runCurrent()
        assertFalse(viewModel.state.value.switchingConversation)
        settle()

        val streamed = viewModel.state.value.messages.single()
        assertEquals(
            "late delta",
            streamed.steps.filterIsInstance<AssistantStep.Text>().joinToString("") { it.text },
        )
    }

    @Test
    fun autoRetryCountdownSurvivesSwitchingAwayAndBack() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("bot-b", "B")
        }
        val viewModel = viewModel(runtime, autoRetry = true)
        settle()
        assertEquals("bot:home", viewModel.state.value.conversationId)

        viewModel.onInputChange("hello")
        viewModel.send()
        runtime.emitFor("bot:home", RuntimeEvent.RunStarted(runtime.runId, 1_000L))
        runtime.emitFor("bot:home", RuntimeEvent.RunFailed(runtime.runId, "Network unreachable"))
        advanceTimeBy(1L)
        assertTrue(viewModel.state.value.sending)
        assertEquals(0, runtime.retried)

        viewModel.selectBot("bot-b")
        runCurrent()
        assertEquals("bot:bot-b", viewModel.state.value.conversationId)
        viewModel.selectBot(HOME_ID)
        runCurrent()
        assertEquals("bot:home", viewModel.state.value.conversationId)
        assertEquals(0, runtime.retried)

        advanceTimeBy(2_500L)
        settle()

        assertEquals(1, runtime.retried)
        assertTrue(viewModel.state.value.sending)
    }

    @Test
    fun droppedQueuedInputsMergeInOrderWithExistingDraft() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime()
        val viewModel = viewModel(runtime)
        settle()
        val sessionId = viewModel.state.value.conversationId!!

        viewModel.onInputChange("draft text")
        runtime.emitFor(
            sessionId,
            RuntimeEvent.QueueChanged(runtime.runId, steering = listOf("s1", "s2"), followUp = listOf("f1")),
        )
        settle()
        assertEquals(3, viewModel.state.value.queuedInputs.size)

        runtime.emitFor(sessionId, RuntimeEvent.QueuedInputsDropped(listOf("first", "second"), runtime.runId))
        runtime.emitFor(sessionId, RuntimeEvent.QueuedInputsDropped(listOf("third"), runtime.runId))
        settle()

        assertEquals(emptyList<QueuedInput>(), viewModel.state.value.queuedInputs)
        assertEquals("draft text\n\nfirst\n\nsecond\n\nthird", viewModel.state.value.input)
    }

    @Test
    fun submitQueuedFailureRestoresDraftAndClearErrorClearsBanner() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            steerError = IllegalStateException("steer boom")
        }
        val viewModel = viewModel(runtime)
        settle()

        viewModel.onInputChange("first turn")
        viewModel.send()
        runCurrent()
        assertTrue(viewModel.state.value.sending)

        viewModel.quote(42L, "quoted context")
        viewModel.onInputChange("follow-up draft")
        viewModel.send(SendWhileRunning.STEER)
        settle()

        assertEquals("follow-up draft", viewModel.state.value.input)
        assertEquals("quoted context", viewModel.state.value.quote?.text)
        assertTrue(viewModel.state.value.error.orEmpty().contains("steer boom"))

        viewModel.clearError()
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun retryCurrentSessionRecoversAfterOpenBotSessionFailure() = runTest(dispatcher) {
        val base = FakeAgentRuntime()
        var failNextOpen = true
        val flakyRuntime = object : AgentRuntime by base {
            override suspend fun openBotSession(botId: String): OpenedSession {
                if (failNextOpen) {
                    failNextOpen = false
                    throw IllegalStateException("open boom")
                }
                return base.openBotSession(botId)
            }
        }
        val viewModel = viewModel(flakyRuntime)
        settle()

        assertEquals("bot:home", viewModel.state.value.conversationId)
        assertFalse(viewModel.state.value.historyLoaded)
        assertFalse(viewModel.state.value.switchingConversation)
        assertTrue(viewModel.state.value.error.orEmpty().contains("open boom"))

        viewModel.retryCurrentSession()
        settle()

        assertTrue(viewModel.state.value.historyLoaded)
        assertFalse(viewModel.state.value.switchingConversation)
        assertNull(viewModel.state.value.error)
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
        override fun models(providerId: String): List<ModelOption> = options.filter { it.providerId == providerId }

        override fun resolveConfig(config: ModelConfig): ModelConfig {
            val models = models(config.providerId).ifEmpty { options }
            val model = models.firstOrNull { it.id == config.modelId } ?: models.first()
            val thinking = config.thinkingLevel.takeIf { it in model.thinkingLevels } ?: ThinkingLevel.OFF
            return ModelConfig(model.providerId, model.id, thinking)
        }

        override fun sdkModel(providerId: String, modelId: String): io.github.sadami3066.sora.sdk.ai.Model? = null
        override fun modelReference(providerId: String, modelId: String): String = "$providerId/$modelId"
    }

    private class FakeAttachmentStore : AttachmentStore {
        var ready: CompletableDeferred<AttachmentImport>? = null

        override suspend fun import(uri: Uri, root: java.io.File): AttachmentImport =
            ready?.await() ?: AttachmentImport.Failed

        override fun file(ref: AttachmentRef, root: java.io.File): java.io.File = java.io.File(root, ref.path)

        override suspend fun materialize(ref: AttachmentRef, root: java.io.File): java.io.File? = file(ref, root)

        override suspend fun delete(ref: AttachmentRef, root: java.io.File): Boolean = file(ref, root).delete()

        override suspend fun shareIntent(ref: AttachmentRef, root: java.io.File): Intent? = null

        override suspend fun resolve(raw: String, root: java.io.File): AttachmentRef? = null

        override fun available(): Boolean = true
    }

    private class FakeSettings : ModelSettings {
        private val state = MutableStateFlow(ModelConfig())
        val saved = mutableListOf<ModelConfig>()
        override val config: Flow<ModelConfig> = state
        override suspend fun read(): ModelConfig = state.value

        override suspend fun save(config: ModelConfig) {
            saved += config
            state.value = config
        }
    }

    @Test
    fun rewindToUserMessageCallsRuntimeAndRestoresPromptToComposer() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(id = 1L, role = AssistantRole.USER, text = "first prompt", status = MessageStatus.DONE),
                    AssistantMessage(id = 2L, role = AssistantRole.ASSISTANT, text = "first reply", status = MessageStatus.DONE),
                    AssistantMessage(id = 3L, role = AssistantRole.USER, text = "second prompt", status = MessageStatus.DONE),
                    AssistantMessage(id = 4L, role = AssistantRole.ASSISTANT, text = "second reply", status = MessageStatus.DONE),
                ),
            )
        }
        val vm = viewModel(runtime)
        settle()
        assertEquals(4, vm.state.value.messages.size)

        // Simulate runtime returning truncated history after rewind
        runtime.histories = mapOf(
            "bot:home" to listOf(
                AssistantMessage(id = 1L, role = AssistantRole.USER, text = "first prompt", status = MessageStatus.DONE),
                AssistantMessage(id = 2L, role = AssistantRole.ASSISTANT, text = "first reply", status = MessageStatus.DONE),
            ),
        )
        var result: Boolean? = null
        vm.rewindToUserMessage(3L) { ok -> result = ok }
        settle()

        assertEquals(true, result)
        assertEquals(listOf(HOME_ID to 1), runtime.rewindCalls)
        assertEquals("second prompt", vm.state.value.input)
        assertEquals(2, vm.state.value.messages.size)
    }

    @Test
    fun archiveAndResetBotArchivesHistoryAndOpensFreshSession() = runTest(dispatcher) {
        val runtime = FakeAgentRuntime().apply {
            histories = mapOf(
                "bot:home" to listOf(
                    AssistantMessage(id = 1L, role = AssistantRole.USER, text = "first prompt", status = MessageStatus.DONE),
                    AssistantMessage(id = 2L, role = AssistantRole.ASSISTANT, text = "first reply", status = MessageStatus.DONE),
                ),
            )
        }
        val vm = viewModel(runtime)
        settle()
        assertEquals(2, vm.state.value.messages.size)

        var resetDone = false
        vm.archiveAndResetBot(HOME_ID) { resetDone = true }
        settle()

        assertTrue(resetDone)
        assertEquals(listOf(HOME_ID), runtime.resetCalls)
        assertEquals(1, runtime.archives[HOME_ID]?.size)
        assertEquals(1, vm.state.value.archivedBotSessions.size)
        assertTrue(vm.state.value.messages.isEmpty())
    }

    private companion object {
        const val SKILL_PROMPT =
            "<skill name=\"miniapp\" location=\"/home/skills/miniapp/SKILL.md\">\n# Miniapp\n</skill>\n\nbuild a todo app"
    }
}
