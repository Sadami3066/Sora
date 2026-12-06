package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.runtime.testing.FakeSessionEngine
import io.github.sadami3066.sora.runtime.testing.FakeSessionHandle
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SingleSessionBotTest {
    @Test
    fun oneBotEqualsOneSessionJsonlWithPrivateSandboxArchiveAndRewind() = runTest {
        val homeDir = Files.createTempDirectory("ssb-home").toFile()
        val botsDir = Files.createTempDirectory("ssb-bots").toFile()
        var now = 1_000_000L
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
            override suspend fun remove(id: String) {
                entries.removeAll { it.id == id }
            }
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
            clock = { now },
        )
        val emittedResets = mutableListOf<RuntimeEvent.BotSessionReset>()
        val sub = backgroundScope.launch {
            host.events.collect { scoped ->
                (scoped.event as? RuntimeEvent.BotSessionReset)?.let { emittedResets += it }
            }
        }
        try {
            runCurrent()
            val bot = host.createWorkspace("Architect")
            val expectedSandbox = File(botsDir, "${bot.id}/workspace").canonicalPath
            assertEquals(expectedSandbox, bot.cwd)
            assertTrue(File(bot.cwd).isDirectory)

            val sessionFile = host.botSessionFile(bot.id)
            sessionFile.parentFile?.mkdirs()
            sessionFile.writeText(
                listOf(
                    """{"type":"session","version":3,"id":"init-1","timestamp":"2026-01-01T00:00:00Z","cwd":"${bot.cwd}"}""",
                    """{"type":"message","id":"m-1","parentId":null,"timestamp":"2026-01-01T00:00:01Z","message":{"role":"user","content":"First turn question","timestamp":10}}""",
                    """{"type":"message","id":"m-2","parentId":"m-1","timestamp":"2026-01-01T00:00:02Z","message":{"role":"assistant","content":[{"type":"text","text":"First turn answer"}],"api":"fake","provider":"fake","model":"fake","usage":{"input":0,"output":0,"cacheRead":0,"cacheWrite":0,"totalTokens":0,"cost":{"input":0,"output":0,"cacheRead":0,"cacheWrite":0,"total":0}},"stopReason":"stop","timestamp":20}}""",
                ).joinToString("\n") + "\n",
            )

            val firstOpened = host.openBotSession(bot.id)
            assertEquals(sessionFile.absolutePath, firstOpened.filePath)
            assertEquals(firstOpened.sessionId, host.botSessionId(bot.id))
            assertEquals(bot.id, host.botIdForSession(firstOpened.sessionId))
            // Second open returns same single session
            assertEquals(firstOpened.sessionId, host.openBotSession(bot.id).sessionId)

            val beforeResetWs = host.workspaces().first { it.id == bot.id }
            assertEquals("First turn answer", beforeResetWs.lastMessagePreview)
            assertNotNull(beforeResetWs.lastMessageAt)
            assertNotNull(host.botPreviews.value[bot.id])

            // Archive and reset -> moves old JSONL into archive/, emits BotSessionReset, clears preview
            now = 2_000_000L
            val resetOpened = host.archiveAndResetBot(bot.id)
            runCurrent()
            assertEquals(1, emittedResets.size)
            assertEquals(bot.id, emittedResets.single().botId)
            assertEquals(resetOpened.sessionId, emittedResets.single().newSessionId)
            assertFalse(sessionFile.exists() && sessionFile.length() > 0L)
            assertNull(host.botPreviews.value[bot.id])
            val afterResetWs = host.workspaces().first { it.id == bot.id }
            assertNull(afterResetWs.lastMessagePreview)
            assertNull(afterResetWs.lastMessageAt)

            val archived = host.archivedBotSessions(bot.id)
            assertEquals(1, archived.size)
            assertEquals(2, archived.single().messageCount)
            assertTrue(archived.single().preview.contains("First turn question"))

            val archivedMsgs = host.readArchivedHistory(bot.id, archived.single().archiveId)
            assertEquals(2, archivedMsgs.size)
            assertEquals("First turn question", archivedMsgs[0].text)
            assertEquals("First turn answer", archivedMsgs[1].text)

            // Rewind current session
            sessionFile.writeText(
                listOf(
                    """{"type":"session","version":3,"id":"${resetOpened.sessionId}","timestamp":"2026-01-01T00:00:00Z","cwd":"${bot.cwd}"}""",
                    """{"type":"message","id":"u-0","message":{"role":"user","content":"Keep me"}}""",
                    """{"type":"message","id":"a-0","message":{"role":"assistant","content":"Kept"}}""",
                    """{"type":"message","id":"u-1","message":{"role":"user","content":"Drop me"}}""",
                    """{"type":"message","id":"a-1","message":{"role":"assistant","content":"Dropped"}}""",
                ).joinToString("\n") + "\n",
            )
            host.rewindBotSession(bot.id, beforeUserTurnIndex = 1)
            val remaining = sessionFile.readLines().filter { it.isNotBlank() }
            assertEquals(3, remaining.size)
            assertFalse(remaining.any { it.contains("Drop me") })
            assertEquals("Kept", host.workspaces().first { it.id == bot.id }.lastMessagePreview)

            // Idle eviction preserves botIdForSession and reconnects cleanly
            val homeOpened = host.openBotSession(AgentRuntimeHost.HOME_ID)
            assertNotEquals(resetOpened.sessionId, homeOpened.sessionId)
            val botHandle = engine.handles.first { it.sessionId == host.botSessionId(bot.id) }
            now += HandleBudget.IDLE_TTL_MS + 10_000L
            advanceTimeBy(HandleBudget.SWEEP_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(1, botHandle.closed.size)
            val evictedSessionId = botHandle.sessionId
            assertEquals(bot.id, host.botIdForSession(evictedSessionId))
            assertEquals(evictedSessionId, host.botSessionId(bot.id))
            val reloadedId = host.reloadSession(evictedSessionId)
            assertEquals(evictedSessionId, reloadedId)
        } finally {
            sub.cancel()
            homeDir.deleteRecursively()
            botsDir.deleteRecursively()
        }
    }

    @Test
    fun remoteBotUsesDeterministicMirrorFileAndStaleSessionFailsFast() = runTest {
        val homeDir = Files.createTempDirectory("ssb-rem-home").toFile()
        val botsDir = Files.createTempDirectory("ssb-rem-bots").toFile()
        val remoteMirrorDir = Files.createTempDirectory("ssb-rem-mirror").toFile()
        val engine = FakeSessionEngine()
        val remoteWs = RuntimeWorkspace(
            id = "remote:dev-1:bot-1",
            name = "RemoteBot",
            cwd = remoteMirrorDir.absolutePath,
            remote = RemoteBotRef(
                deviceId = "dev-1",
                deviceName = "Pixel",
                botId = "bot-1",
                botName = "RemoteBot",
                online = true,
            ),
        )
        val wsDir = object : WorkspaceDirectory {
            override suspend fun read(): List<RuntimeWorkspace> = listOf(remoteWs)
            override suspend fun add(workspace: RuntimeWorkspace) = Unit
            override suspend fun remove(id: String) = Unit
            override suspend fun readHomeDefaultModel(): ModelConfig? = null
            override suspend fun updateHomeDefaultModel(model: ModelConfig?) = Unit
            override suspend fun readHomeProfile(): HomeWorkspaceProfile = HomeWorkspaceProfile()
            override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) = Unit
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
        try {
            runCurrent()
            val expectedFile = File(remoteMirrorDir, "session.jsonl")
            val firstOpened = host.openBotSession(remoteWs.id)
            assertEquals(expectedFile.absolutePath, firstOpened.filePath)
            assertEquals(firstOpened.sessionId, host.openBotSession(remoteWs.id).sessionId)
            assertEquals(1, engine.createCount)

            engine.idsByFile.clear()
            val resetOpened = host.resetRemoteMirror(remoteWs.id)
            assertEquals(expectedFile.absolutePath, resetOpened.filePath)
            assertNotEquals(firstOpened.sessionId, resetOpened.sessionId)

            // Sending to the superseded sessionId must fail immediately without spinning in handleFor.
            var failedFast = false
            try {
                host.send(firstOpened.sessionId, "stale ping")
            } catch (_: IllegalStateException) {
                failedFast = true
            }
            assertTrue(failedFast)

            // resetRemoteMirror must reject local bots.
            var localRejected = false
            try {
                host.resetRemoteMirror(AgentRuntimeHost.HOME_ID)
            } catch (_: IllegalArgumentException) {
                localRejected = true
            }
            assertTrue(localRejected)
        } finally {
            homeDir.deleteRecursively()
            botsDir.deleteRecursively()
            remoteMirrorDir.deleteRecursively()
        }
    }
}
