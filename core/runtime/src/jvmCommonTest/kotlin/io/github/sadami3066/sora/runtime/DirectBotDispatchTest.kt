package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.runtime.testing.FakeSessionEngine
import io.github.sadami3066.sora.runtime.testing.FakeSessionHandle
import io.github.sadami3066.sora.sdk.agent.AgentEvent
import io.github.sadami3066.sora.sdk.agent.AgentToolResult
import io.github.sadami3066.sora.sdk.ai.PlainTextContent
import io.github.sadami3066.sora.sdk.ai.TextContent
import io.github.sadami3066.sora.sdk.ai.UserMessage
import io.github.sadami3066.sora.sdk.coding.session.SessionEvent
import io.github.sadami3066.sora.sdk.coding.session.SessionMessageEntry
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DirectBotDispatchTest {
    @Test
    fun busyBotFifoQueuesIsolateUserTurnRepliesAndHarvestArtifacts() = runTest {
        val homeDir = Files.createTempDirectory("dbd-home").toFile()
        val botsDir = Files.createTempDirectory("dbd-bots").toFile()
        val engine = FakeSessionEngine()
        val wsDir = object : WorkspaceDirectory {
            val entries = mutableListOf<RuntimeWorkspace>()
            var homeProfile = HomeWorkspaceProfile()
            var homeDefault: ModelConfig? = null
            override suspend fun read(): List<RuntimeWorkspace> = entries.toList()
            override suspend fun add(workspace: RuntimeWorkspace) {
                entries.removeAll { it.id == workspace.id }
                entries += workspace
            }
            override suspend fun remove(id: String) { entries.removeAll { it.id == id } }
            override suspend fun readHomeDefaultModel(): ModelConfig? = homeDefault
            override suspend fun updateHomeDefaultModel(model: ModelConfig?) { homeDefault = model }
            override suspend fun readHomeProfile(): HomeWorkspaceProfile = homeProfile
            override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) { homeProfile = profile }
        }
        val settings = object : ModelSettings {
            private val state = MutableStateFlow(ModelConfig())
            override val config: Flow<ModelConfig> = state
            override suspend fun read(): ModelConfig = state.value
            override suspend fun save(config: ModelConfig) { state.value = config }
        }
        val providers = object : ProviderDirectory {
            override val summaries: List<ProviderSummary> = emptyList()
            override fun summary(providerId: String): ProviderSummary? = null
            override fun models(providerId: String): List<ModelOption> = emptyList()
            override fun resolveConfig(config: ModelConfig): ModelConfig = config
            override fun sdkModel(providerId: String, modelId: String): io.github.sadami3066.sora.sdk.ai.Model? = null
            override fun modelReference(providerId: String, modelId: String): String = "$providerId/$modelId"
        }
        val host = AgentRuntimeHost(
            homeDir = homeDir,
            botsDir = botsDir,
            engineFactory = { _, _ -> engine },
            modelSettings = settings,
            workspaces = wsDir,
            providers = providers,
            backgroundScope = backgroundScope,
            goalDriver = null,
            sessionCleaner = null,
            sessionArchived = null,
            keepHandleAlive = { false },
        )
        val results = mutableListOf<BotDispatchTurnResult>()
        val events = mutableListOf<RuntimeEvent>()
        val resSub = backgroundScope.launch { host.dispatchResults.collect { results += it } }
        val evtSub = backgroundScope.launch { host.events.collect { events += it.event } }
        try {
            runCurrent()
            val bot = host.createWorkspace("Workerless")
            val opened = host.openBotSession(bot.id)
            val handle = engine.handles.last()
            val producedFile = File(bot.cwd, "output.txt").apply { writeText("built ok") }

            // Start an active USER turn first and hold it open
            val userGate = CompletableDeferred<Unit>()
            handle.suspendPrompt = false
            handle.onPrompt = { text ->
                when {
                    text == "User message" -> {
                        handle.lastAssistantTextValue = "User chat reply"
                        userGate.await()
                    }
                    text.contains("First Sora task") -> {
                        handle.emit(
                            SessionEvent.AgentEventReceived(
                                AgentEvent.ToolExecutionEnd(
                                    toolCallId = "call-present-1",
                                    toolName = "present",
                                    result = AgentToolResult(
                                        content = listOf(
                                            TextContent(
                                                """{"items":[{"type":"file","path":"${producedFile.absolutePath}","name":"output.txt"}]}""",
                                            ),
                                        ),
                                    ),
                                    isError = false,
                                ),
                            ),
                        )
                        handle.lastAssistantTextValue = "First dispatch answer"
                    }
                    text.contains("Second Sora task") -> {
                        handle.lastAssistantTextValue = "Second dispatch answer"
                    }
                }
            }

            backgroundScope.launch { host.send(opened.sessionId, "User message") }
            repeat(10) { runCurrent() }
            assertTrue(opened.sessionId in host.busySessionIds.value)

            // Queue two Sora dispatches while USER turn is busy
            val acc1 = host.dispatchToBot(bot.id, "disp-1", "First Sora task")
            val acc2 = host.dispatchToBot(bot.id, "disp-2", "Second Sora task")
            assertTrue(acc1.queued)
            assertTrue(acc2.queued)

            // Finish user turn -> no dispatch result emitted for USER turn!
            userGate.complete(Unit)
            repeat(30) { runCurrent() }

            assertEquals(2, results.size)
            assertEquals("disp-1", results[0].dispatchId)
            assertEquals("First dispatch answer", results[0].summaryText)
            assertEquals(RunStatus.DONE, results[0].status)
            assertEquals(1, results[0].artifacts.size)
            assertEquals("output.txt", results[0].artifacts.single().name)

            assertEquals("disp-2", results[1].dispatchId)
            assertEquals("Second dispatch answer", results[1].summaryText)
            assertEquals(RunStatus.DONE, results[1].status)
            assertFalse(results.any { it.summaryText == "User chat reply" })

            // Verify TurnInjected events carried clean text + SORA_DISPATCH source, while prompt carried [From Sora]
            val soraInjected = events.filterIsInstance<RuntimeEvent.TurnInjected>()
                .filter { it.source == TurnSource.SORA_DISPATCH }
            assertEquals(listOf("First Sora task", "Second Sora task"), soraInjected.map { it.text })
            assertTrue(handle.prompts[1].text.startsWith(SessionJsonlHistoryOps.SORA_DISPATCH_PREFIX))
        } finally {
            resSub.cancel()
            evtSub.cancel()
            homeDir.deleteRecursively()
            botsDir.deleteRecursively()
        }
    }

    @Test
    fun stopBotWithCancelQueuedDispatchesCancelsWaitingTasksAndHistoryMapperStripsTags() = runTest {
        val homeDir = Files.createTempDirectory("dbd-stop-home").toFile()
        val botsDir = Files.createTempDirectory("dbd-stop-bots").toFile()
        val engine = FakeSessionEngine()
        val wsDir = object : WorkspaceDirectory {
            val entries = mutableListOf<RuntimeWorkspace>()
            var homeProfile = HomeWorkspaceProfile()
            var homeDefault: ModelConfig? = null
            override suspend fun read(): List<RuntimeWorkspace> = entries.toList()
            override suspend fun add(workspace: RuntimeWorkspace) {
                entries.removeAll { it.id == workspace.id }
                entries += workspace
            }
            override suspend fun remove(id: String) { entries.removeAll { it.id == id } }
            override suspend fun readHomeDefaultModel(): ModelConfig? = homeDefault
            override suspend fun updateHomeDefaultModel(model: ModelConfig?) { homeDefault = model }
            override suspend fun readHomeProfile(): HomeWorkspaceProfile = homeProfile
            override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) { homeProfile = profile }
        }
        val settings = object : ModelSettings {
            private val state = MutableStateFlow(ModelConfig())
            override val config: Flow<ModelConfig> = state
            override suspend fun read(): ModelConfig = state.value
            override suspend fun save(config: ModelConfig) { state.value = config }
        }
        val providers = object : ProviderDirectory {
            override val summaries: List<ProviderSummary> = emptyList()
            override fun summary(providerId: String): ProviderSummary? = null
            override fun models(providerId: String): List<ModelOption> = emptyList()
            override fun resolveConfig(config: ModelConfig): ModelConfig = config
            override fun sdkModel(providerId: String, modelId: String): io.github.sadami3066.sora.sdk.ai.Model? = null
            override fun modelReference(providerId: String, modelId: String): String = "$providerId/$modelId"
        }
        val host = AgentRuntimeHost(
            homeDir = homeDir,
            botsDir = botsDir,
            engineFactory = { _, _ -> engine },
            modelSettings = settings,
            workspaces = wsDir,
            providers = providers,
            backgroundScope = backgroundScope,
            goalDriver = null,
            sessionCleaner = null,
            sessionArchived = null,
            keepHandleAlive = { false },
        )
        val results = mutableListOf<BotDispatchTurnResult>()
        val resSub = backgroundScope.launch { host.dispatchResults.collect { results += it } }
        try {
            runCurrent()
            val bot = host.createWorkspace("StopTest")
            val opened = host.openBotSession(bot.id)
            val handle = engine.handles.last()
            handle.suspendPrompt = true

            val d1 = host.dispatchToBot(bot.id, "d-run", "Run long")
            val d2 = host.dispatchToBot(bot.id, "d-q", "Wait in queue")
            assertFalse(d1.queued)
            assertTrue(d2.queued)
            runCurrent()

            host.stopBot(bot.id, cancelQueuedDispatches = true)
            handle.promptGate.complete(Unit)
            repeat(20) { runCurrent() }

            val byId = results.associateBy { it.dispatchId }
            assertEquals(RunStatus.STOPPED, byId["d-q"]?.status)
            assertEquals(RunStatus.STOPPED, byId["d-run"]?.status)

            // Verify HistoryMapper strips [From Sora] & skips [Bot update]
            val entries = listOf(
                SessionMessageEntry("e1", null, "2026-01-01T00:00:00Z", UserMessage(PlainTextContent("[From Sora]\nBuild apk"), 1L)),
                SessionMessageEntry("e2", "e1", "2026-01-01T00:00:01Z", UserMessage(PlainTextContent("[Bot update]\ndisp-1"), 2L)),
            )
            val mapped = HistoryMapper.mapEntries(entries)
            assertEquals(1, mapped.size)
            assertEquals("Build apk", mapped.single().text)
            assertEquals(TurnSource.SORA_DISPATCH, mapped.single().injectedSource)
        } finally {
            resSub.cancel()
            homeDir.deleteRecursively()
            botsDir.deleteRecursively()
        }
    }
}
