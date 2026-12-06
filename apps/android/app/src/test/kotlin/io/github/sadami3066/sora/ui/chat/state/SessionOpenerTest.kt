package io.github.sadami3066.sora.ui.chat.state

import io.github.sadami3066.sora.conversation.ConversationState
import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.conversation.ConversationStrings
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.MessageStatus
import io.github.sadami3066.sora.runtime.OpenedSession
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import io.github.sadami3066.sora.ui.common.chat.ChatUiState
import io.github.sadami3066.sora.ui.common.chat.state.SessionDraft
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionOpenerTest {
    private var state = ChatUiState(ready = true)
    private var store: ConversationStore? = null
    private val decorated = mutableListOf<String>()
    private val drafts = mutableMapOf<String, SessionDraft>()

    private fun bot(id: String): RuntimeWorkspace =
        RuntimeWorkspace(id = id, name = "Bot $id", cwd = "/bots/$id")

    private fun message(text: String): AssistantMessage =
        AssistantMessage(0, AssistantRole.USER, text)

    private fun opener(
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher,
        runtime: AgentRuntime = FakeAgentRuntime(),
        localizeError: (String?) -> String = { it ?: "" },
    ): SessionOpener {
        val conversationStore = ConversationStore(
            runtime = runtime,
            scope = scope,
            ioDispatcher = dispatcher,
            strings = { ConversationStrings.fallback() },
            localizeError = localizeError,
            decorate = { conversation, id ->
                decorated += id
                conversation
            },
        )
        store = conversationStore
        return SessionOpener(
            runtime = runtime,
            ioDispatcher = dispatcher,
            scope = scope,
            state = { state },
            update = { transform -> state = transform(state) },
            store = conversationStore,
            draftFor = { drafts[it] },
            moveDraft = { from, to -> drafts.remove(from)?.let { drafts[to] = it } },
            applySessionModel = {},
            refreshWorkspaces = {},
            userFacingError = { it },
            openFailedText = { "open failed" },
            startupFailedText = { "startup failed" },
            reloadBusyText = { "busy" },
            sessionNotReadyText = { "not ready" },
            reloadFailedText = { "reload failed" },
        )
    }

    @Test
    fun switchingToSameBotWhileLoadingStillCompletes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("b1")
            histories = mapOf("bot:b1" to listOf(message("hi")))
            historyDelay = 100
        }
        val opener = opener(this, dispatcher, runtime)

        opener.switchToBot(bot("b1"))
        runCurrent()
        opener.switchToBot(bot("b1"))
        advanceUntilIdle()

        assertEquals("bot:b1", state.conversationId)
        assertFalse(state.switchingConversation)
        assertTrue(state.historyLoaded)
        assertEquals(1, state.messages.size)
    }

    @Test
    fun cachedSessionRendersBeforeHistoryLands() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val opener = opener(this, dispatcher)
        store!!.put("bot:b1", ConversationState(messages = listOf(message("cached")), title = "Bot b1", loaded = true))

        opener.switchToBot(bot("b1"))

        assertEquals("bot:b1", state.conversationId)
        assertEquals("cached", state.messages.single().text)
        assertFalse(state.switchingConversation)
        assertTrue(state.historyLoaded)
    }

    @Test
    fun historyLandsWithQueuedInputs() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("b1")
            histories = mapOf("bot:b1" to listOf(message("from history")))
            queued = listOf(QueuedInput(InputQueueKind.STEER, "queued"))
        }
        val opener = opener(this, dispatcher, runtime)

        opener.switchToBot(bot("b1"))
        assertTrue(state.switchingConversation)

        advanceUntilIdle()

        assertEquals("from history", state.messages.single().text)
        assertTrue(state.historyLoaded)
        assertFalse(state.switchingConversation)
        assertEquals(1, state.queuedInputs.size)
        assertTrue(store!!.peek("bot:b1")!!.loaded)
        assertEquals(listOf("bot:b1"), decorated.distinct())
    }

    @Test
    fun staleOpenDiscardsLandingAfterSwitch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeAgentRuntime().apply {
            extraProjects += listOf(bot("b1"), bot("b2"))
            histories = mapOf("bot:b1" to listOf(message("first")), "bot:b2" to listOf(message("second")))
        }
        val opener = opener(this, dispatcher, runtime)

        opener.switchToBot(bot("b1"))
        opener.switchToBot(bot("b2"))
        advanceUntilIdle()

        assertEquals("bot:b2", state.conversationId)
        assertEquals("second", state.messages.single().text)
        assertNull(store!!.peek("bot:b1"))
        assertNotNull(store!!.peek("bot:b2"))
    }

    @Test
    fun selectingAlreadyLoadedBotSkipsRedundantOpen() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("b1")
            histories = mapOf("bot:b1" to emptyList())
        }
        val opener = opener(this, dispatcher, runtime)

        opener.switchToBot(bot("b1"))
        advanceUntilIdle()
        opener.openBotBySessionId("bot:b1")
        advanceUntilIdle()

        assertEquals(listOf("b1"), runtime.openCalls)
    }

    @Test
    fun failedHistoryLocalizesSummaryAndKeepsProviderDetails() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val strings = ConversationStrings.fallback()
        val raw = "413 Request Entity Too Large"
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("b1")
            histories = mapOf(
                "bot:b1" to listOf(
                    AssistantMessage(0, AssistantRole.USER, "看图"),
                    AssistantMessage(
                        id = 1,
                        role = AssistantRole.ASSISTANT,
                        text = "",
                        status = MessageStatus.FAILED,
                        rawError = raw,
                        startedAt = 2L,
                        finishedAt = 3L,
                    ),
                ),
            )
        }
        val opener = opener(this, dispatcher, runtime, localizeError = strings::runError)

        opener.switchToBot(bot("b1"))
        advanceUntilIdle()

        val failed = state.messages.last()
        assertEquals(MessageStatus.FAILED, failed.status)
        assertEquals(strings.requestTooLarge, failed.error)
        assertEquals(raw, failed.rawError)
    }

    @Test
    fun openFailureLeavesConversationWithError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = object : AgentRuntime by FakeAgentRuntime() {
            override suspend fun openBotSession(botId: String): OpenedSession =
                throw IllegalStateException("boom")
        }
        val opener = opener(this, dispatcher, runtime)

        opener.switchToBot(bot("b1"))
        advanceUntilIdle()

        assertEquals("bot:b1", state.conversationId)
        assertFalse(state.switchingConversation)
        assertEquals("boom", state.error)
    }

    @Test
    fun emptyCacheSessionReloadsHistory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeAgentRuntime().apply {
            extraProjects += bot("b1")
            histories = mapOf("bot:b1" to listOf(message("reloaded")))
        }
        val opener = opener(this, dispatcher, runtime)

        opener.switchToBot(bot("b1"))
        assertTrue(state.switchingConversation)
        assertFalse(state.historyLoaded)

        advanceUntilIdle()

        assertEquals("reloaded", state.messages.single().text)
        assertNotNull(store!!.peek("bot:b1"))
        assertEquals("bot:b1", decorated.last())
    }
}
