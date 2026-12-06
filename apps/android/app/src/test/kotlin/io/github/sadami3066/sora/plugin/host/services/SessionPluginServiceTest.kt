package io.github.sadami3066.sora.plugin.host.services

import io.github.sadami3066.sora.runtime.ActiveRunSnapshot
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ArchivedSessionSummary
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.InterruptedRun
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.runtime.SessionRuntimeEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionPluginServiceTest {
    @Test
    fun activeReflectsBusyState() {
        val runtime = FakeConversationQueries()
        val active = MutableStateFlow<String?>("bot:b1")
        val service = SessionPluginService(runtime, commands = null, activeSessionId = active)

        assertFalse(service.active?.busy ?: true)

        runtime.busySessionIds.value = setOf("bot:b1")

        assertTrue(service.active?.busy ?: false)
    }

    @Test
    fun observeEmitsWhenActiveSessionStartsAndStopsRunning() = runTest {
        val runtime = FakeConversationQueries().apply {
            botList = listOf(RuntimeWorkspace("b1", "First", "/bots/b1"))
        }
        val active = MutableStateFlow<String?>("bot:b1")
        val service = SessionPluginService(runtime, commands = null, activeSessionId = active)
        val received = mutableListOf<io.github.sadami3066.sora.plugin.api.SessionInfo?>()
        val collector = launch { service.observe().take(3).toList(received) }
        runCurrent()

        runtime.busySessionIds.value = setOf("bot:b1")
        runCurrent()
        runtime.busySessionIds.value = emptySet()
        runCurrent()
        collector.join()

        assertEquals(listOf(false, true, false), received.map { it?.busy })
        assertEquals("First", received.first()?.title)
    }

    @Test
    fun observeEmitsWhenActiveSessionChanges() = runTest {
        val runtime = FakeConversationQueries().apply {
            botList = listOf(
                RuntimeWorkspace("b1", "First", "/bots/b1"),
                RuntimeWorkspace("b2", "Second", "/bots/b2"),
            )
        }
        val active = MutableStateFlow<String?>("bot:b1")
        val service = SessionPluginService(runtime, commands = null, activeSessionId = active)
        val received = mutableListOf<io.github.sadami3066.sora.plugin.api.SessionInfo?>()
        val collector = launch { service.observe().take(2).toList(received) }
        runCurrent()

        active.value = "bot:b2"
        runCurrent()
        collector.join()

        assertEquals(listOf("bot:b1", "bot:b2"), received.map { it?.id })
        assertEquals("Second", received.last()?.title)
    }

    @Test
    fun observeIgnoresBusyChangesOfOtherSessions() = runTest {
        val runtime = FakeConversationQueries()
        val active = MutableStateFlow<String?>("bot:b1")
        val service = SessionPluginService(runtime, commands = null, activeSessionId = active)
        val received = mutableListOf<io.github.sadami3066.sora.plugin.api.SessionInfo?>()
        val collector = launch { service.observe().take(2).toList(received) }
        runCurrent()

        runtime.busySessionIds.value = setOf("other-session")
        runCurrent()
        active.value = "bot:b2"
        runCurrent()
        collector.join()

        assertEquals(listOf("bot:b1", "bot:b2"), received.map { it?.id })
        assertEquals(listOf(false, false), received.map { it?.busy })
    }

    private class FakeConversationQueries : ConversationQueries {
        override val events = MutableSharedFlow<SessionRuntimeEvent>()

        override val busySessionIds: MutableStateFlow<Set<String>> = MutableStateFlow(emptySet())

        override val activeRuns = MutableStateFlow<Map<String, ActiveRunSnapshot>>(emptyMap())

        override val interruptedRuns = MutableStateFlow<List<InterruptedRun>>(emptyList())

        var botList: List<RuntimeWorkspace> = emptyList()

        override suspend fun workspaces(): List<RuntimeWorkspace> = botList

        override fun botSessionId(botId: String): String = AgentRuntime.botSessionId(botId)

        override fun botIdForSession(sessionId: String): String? = AgentRuntime.parseBotSessionId(sessionId)

        override suspend fun archivedBotSessions(botId: String): List<ArchivedSessionSummary> = emptyList()

        override suspend fun readArchivedHistory(botId: String, archiveId: String): List<AssistantMessage> = emptyList()

        override suspend fun history(sessionId: String): List<AssistantMessage> = emptyList()

        override suspend fun sessionModel(sessionId: String): SessionModelSnapshot? = null
    }
}
