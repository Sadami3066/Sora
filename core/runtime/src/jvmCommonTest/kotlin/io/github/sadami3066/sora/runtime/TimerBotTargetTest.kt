package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.runtime.testing.FakeSessionEngine
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimerBotTargetTest {
    @Test
    fun botTargetedTimerSurvivesArchiveAndResetAndDeliversToResetSession() = runTest {
        val homeDir = Files.createTempDirectory("tbt-home").toFile()
        val botsDir = Files.createTempDirectory("tbt-bots").toFile()
        val timerDir = Files.createTempDirectory("tbt-timers").toFile()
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
        val zone = ZoneId.of("Asia/Shanghai")
        val clock = MutableTestClock(Instant.parse("2026-10-23T04:00:00Z"), zone)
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
        val store = TimerStore(timerDir, clock) { zone }
        val service = TimerService(host, store, backgroundScope, clock, File(timerDir, "intents.json"))
        try {
            val bot = host.createWorkspace("DailyBot")
            val oldOpened = host.openBotSession(bot.id)
            val timer = service.create(
                name = "Check logs",
                prompt = "Inspect nightly logs",
                trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
                targetBotId = bot.id,
            )
            assertEquals(bot.id, timer.targetBotId)

            val newOpened = host.archiveAndResetBot(bot.id)
            assertTrue(store.list().any { it.id == timer.id })

            clock.advance(Duration.ofDays(1))
            service.deliverDue()
            repeat(20) { runCurrent() }

            val deliveredHandle = engine.handles.last { it.sessionId == newOpened.sessionId }
            assertTrue(deliveredHandle.prompts.any { it.text.contains("Inspect nightly logs") })
            assertEquals(newOpened.sessionId, host.botSessionId(bot.id))
            assertTrue(oldOpened.sessionId != newOpened.sessionId || engine.handles.first().closed.isNotEmpty())
        } finally {
            service.stop()
            homeDir.deleteRecursively()
            botsDir.deleteRecursively()
            timerDir.deleteRecursively()
        }
    }
}
