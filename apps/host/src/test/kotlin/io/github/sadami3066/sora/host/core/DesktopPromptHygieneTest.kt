package io.github.sadami3066.sora.host.core

import io.github.sadami3066.sora.host.platform.HostPlatforms
import io.github.sadami3066.sora.runtime.presentTool
import io.github.sadami3066.sora.sdk.ai.TextContent
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPromptHygieneTest {
    private val tempDirs = mutableListOf<File>()

    private fun newTempDir(): File = createTempDirectory("sora-prompt-hygiene").toFile().also {
        tempDirs += it
    }

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `desktop host environment and super orchestrator contain zero Android phone leaks`() = runBlocking {
        val home = newTempDir()
        val controller = SoraController(HostPlatforms.detect(home))
        try {
            controller.bootstrap()
            val env = controller.hostEnvironmentProvider.current()
            assertFalse("Desktop HostEnvironment must disable Android sharedStorage", env.sharedStorageEnabled)
            val envText = (env.promptLines + listOfNotNull(env.shellToolProfile?.toolDescription) + (env.shellToolProfile?.guidelines ?: emptyList())).joinToString("\n")
            assertFalse("Desktop env must not mention Android", envText.contains("Android"))
            assertFalse("Desktop env must not mention proot", envText.contains("proot"))
            assertFalse("Desktop env must not mention /storage/emulated/0", envText.contains("/storage/emulated/0"))
            assertTrue("Desktop env preserves shell description", envText.isNotBlank())

            val opened = controller.runtimeHost.newSession("home")
            val sessions = controller.runtimeHost.sessions("home")
            assertFalse(
                "Empty newly created session must stay hidden from sessions(botId) until first message",
                sessions.any { it.id == opened.sessionId },
            )
            val homeBot = controller.botRegistry.listAllBots().first { it.id == "home" }
            assertTrue(opened.sessionId.isNotBlank())
            assertTrue(
                "Desktop host homeDir should match detected home",
                controller.paths.homeDir.absolutePath == home.absolutePath,
            )
            assertFalse(
                "Empty userNickname should not fall back to computer deviceName in settings",
                controller.settingsStore.current().userNickname == controller.settingsStore.current().deviceName &&
                    controller.settingsStore.current().userNickname.isNotBlank(),
            )
            assertTrue(homeBot.cwd.isNotBlank())

            val desktopPresent = presentTool(miniappsEnabled = false) { null }
            val typeEnum = desktopPresent.parameters.jsonObject
                .getValue("properties").jsonObject
                .getValue("items").jsonObject
                .getValue("items").jsonObject
                .getValue("properties").jsonObject
                .getValue("type").jsonObject
                .getValue("enum").jsonArray
                .map { (it as JsonPrimitive).content }
            assertFalse("Desktop present tool schema must omit miniapp", "miniapp" in typeEnum)
            assertFalse("Desktop present description must omit miniapps", desktopPresent.description.contains("miniapp"))

            controller.superOrchestrator.ensureStarted()
            val superThreadText = controller.superOrchestrator.threadState.value.error.orEmpty()
            assertFalse(superThreadText.contains("Android phone"))
        } finally {
            controller.shutdown()
        }
    }
}
