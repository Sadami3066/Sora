package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.runtime.superagent.BotOrchestrationGateway
import io.github.sadami3066.sora.runtime.superagent.botOrchestrationTool
import io.github.sadami3066.sora.runtime.testing.FakeAgentRuntime
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okio.FileSystem
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPromptToolsTest {
    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `desktop-configured tools and paths emit zero Android phone strings`() {
        val home = createTempDirectory("sora-desktop-tools").toFile().also { tempDirs += it }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val timerService = TimerService(FakeAgentRuntime(), TimerStore(File(home, "timers")), scope = scope)
            val dummyGateway = object : BotOrchestrationGateway {
                override suspend fun sendToBot(
                    botQuery: String,
                    message: String,
                    attachmentPaths: List<String>,
                ): BotDispatchRecord = error("unused")
                override suspend fun steerBot(botQuery: String, message: String): BotDispatchRecord? = error("unused")
                override suspend fun stopBot(botQuery: String) = Unit
                override suspend fun inspectBot(botQuery: String, tail: Int): BotInspectResult = error("unused")
                override suspend fun compactBot(botQuery: String) = Unit
                override suspend fun answerBotQuestion(
                    botQuery: String,
                    requestId: String,
                    answers: List<QuestionAnswer>,
                ) = Unit
                override suspend fun dismissBotQuestion(botQuery: String, requestId: String) = Unit
            }
            val tools = listOf(
                soraLsTool(FileSystem.SYSTEM, supportsRootAccess = false),
                soraGrepTool(FileSystem.SYSTEM, supportsRootAccess = false),
                soraFindTool(FileSystem.SYSTEM, supportsRootAccess = false),
                presentTool(miniappLookup = null, session = { null }, cardExists = { false }),
                botOrchestrationTool(dummyGateway),
            ) + timerTools(timerService, SessionBinding(), hasCalendarTool = false)

            val toolText = tools.joinToString("\n") { "${it.name}: ${it.description} ${it.parameters}" }
            assertFalse("Tools must not contain Android", toolText.contains("Android"))
            assertFalse("Tools must not contain phone", toolText.contains("phone"))
            assertFalse("Tools must not contain Root access", toolText.contains("Root access"))

            val paths = buildPathsSection(
                skillsDir = File(home, "skills").absolutePath,
                appDataDir = home.absolutePath,
                sharedStorage = false,
                mounts = emptyList(),
                readOnly = false,
                sharedStorageRoot = null,
            )
            assertFalse("Desktop paths must not contain /storage/emulated/0", paths.contains("/storage/emulated/0"))
            assertTrue("Require Windows drive paths", requireAbsolutePath("C:/Users/demo/file.txt").isNotEmpty())
        } finally {
            scope.cancel()
        }
    }
}
