package io.github.sadami3066.sora.host.config

import io.github.sadami3066.sora.data.WorkspaceToolPolicy
import io.github.sadami3066.sora.host.platform.PathLayout
import io.github.sadami3066.sora.runtime.MemoryAccessScope
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BotRegistryTest {
    private lateinit var tempDir: File
    private lateinit var paths: PathLayout
    private lateinit var settingsStore: HostSettingsStore
    private lateinit var registry: BotRegistry

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("sora-bot-test").toFile()
        paths = PathLayout(File(tempDir, ".sora"))
        paths.ensureDirectories()
        settingsStore = HostSettingsStore(paths.settingsFile)
        registry = BotRegistry(paths = paths, settingsStore = settingsStore)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun ensureDefaultHomeBotCreatesWorkspaceAndAgentsMd() = runBlocking {
        registry.ensureDefaultHomeBot()
        assertTrue(paths.defaultWorkspaceDir.isDirectory)
        assertTrue(File(paths.defaultWorkspaceDir, "AGENTS.md").isFile)
        val bots = registry.listAllBots()
        assertEquals(1, bots.size)
        assertTrue(bots.first().isHome)
    }

    @Test
    fun resolvesRegisteredBotAndNestedSubdirWithoutPollutingUnregisteredDirs() = runBlocking {
        registry.ensureDefaultHomeBot()
        val added = registry.addBot(name = "MyRepo")
        val workspaceDir = File(added.cwd)
        val nested = File(workspaceDir, "sub/deep").apply { mkdirs() }
        val ephemeral = File(tempDir, "ephemeral").apply { mkdirs() }
        File(workspaceDir, "AGENTS.md").writeText("Project root rules", Charsets.UTF_8)
        File(ephemeral, "AGENTS.md").writeText("Base doc", Charsets.UTF_8)
        File(ephemeral, "AGENTS.override.md").writeText("Override doc", Charsets.UTF_8)

        assertTrue(workspaceDir.toPath().startsWith(paths.botsDir.toPath()))

        val exactMatch = registry.resolveForCwd(workspaceDir)
        assertTrue(exactMatch.isRegisteredBot)
        assertEquals(added.id, exactMatch.workspace?.id)
        assertEquals("Project root rules", exactMatch.agentDoc?.content)

        val subMatch = registry.resolveForCwd(nested)
        assertTrue(subMatch.isRegisteredBot)
        assertEquals(added.id, subMatch.workspace?.id)
        assertEquals("Project root rules", subMatch.agentDoc?.content)

        val beforeBotsJson = if (paths.botsFile.isFile) paths.botsFile.readText() else ""
        val ephMatch = registry.resolveForCwd(ephemeral)
        assertFalse(ephMatch.isRegisteredBot)
        assertNull(ephMatch.workspace)
        assertEquals("Override doc", ephMatch.agentDoc?.content)
        val afterBotsJson = if (paths.botsFile.isFile) paths.botsFile.readText() else ""
        assertEquals("Resolving unregistered dir must not mutate bots.json", beforeBotsJson, afterBotsJson)
    }

    @Test
    fun syncPolicyResolutionReflectsUpdatedWorkspaceToolPolicy() = runBlocking {
        registry.ensureDefaultHomeBot()
        val added = registry.addBot(name = "WorkBot")

        val canonical = paths.normalizePath(added.cwd)
        registry.policyStore.update(
            canonical,
            WorkspaceToolPolicy(
                allCapabilities = true,
                mcpServers = setOf("blocked-mcp"),
                memoryScope = MemoryAccessScope.WORK_ONLY,
                memoryDispatch = false,
            ),
        )

        val (policy, isHome) = registry.resolvePolicySync(added.cwd)
        assertFalse(isHome)
        assertEquals(MemoryAccessScope.WORK_ONLY, policy.effectiveMemoryScope())
        assertFalse(policy.effectiveMemoryDispatch(isHome))
        assertTrue("blocked-mcp" in policy.mcpServers)
        assertNotNull(registry.findBot("WorkBot"))
    }

    @Test
    fun customCwdOverridesWorkingDirWithoutAffectingPolicyOrSafeDelete() = runBlocking {
        registry.ensureDefaultHomeBot()
        val projectDir = File(tempDir, "user-project").apply { mkdirs() }
        val sentinelFile = File(projectDir, "keep-me.txt").apply { writeText("important") }

        val bot = registry.addBot(name = "ProjectBot", customCwd = projectDir.absolutePath)
        assertEquals(paths.normalizePath(projectDir.absolutePath), bot.customCwd)
        assertEquals(paths.normalizePath(projectDir.absolutePath), bot.defaultWorkingDir())
        assertTrue(File(bot.cwd).toPath().startsWith(paths.botsDir.toPath()))

        registry.policyStore.update(
            paths.normalizePath(bot.cwd),
            WorkspaceToolPolicy(
                allCapabilities = false,
                skills = setOf("my-skill"),
                memoryScope = MemoryAccessScope.WORK_ONLY,
            ),
        )
        val (policyFromCustom, _) = registry.resolvePolicySync(projectDir.absolutePath)
        assertEquals(MemoryAccessScope.WORK_ONLY, policyFromCustom.effectiveMemoryScope())
        assertTrue("my-skill" in policyFromCustom.skills)

        val homeUpdated = registry.updateBot(registry.homeBot().id, customCwd = projectDir.absolutePath)
        assertEquals(paths.normalizePath(projectDir.absolutePath), homeUpdated?.customCwd)
        val homeReset = registry.updateBot(registry.homeBot().id, clearCustomCwd = true)
        assertNull(homeReset?.customCwd)

        val clearedBot = registry.updateBot(bot.id, clearCustomCwd = true)
        assertNull(clearedBot?.customCwd)
        assertEquals(clearedBot?.cwd, clearedBot?.defaultWorkingDir())

        registry.updateBot(bot.id, customCwd = projectDir.absolutePath)
        registry.removeBot(bot.id, byIdOnly = true)
        assertFalse(File(paths.botsDir, bot.id).exists())
        assertTrue(projectDir.isDirectory)
        assertEquals("important", sentinelFile.readText())
    }
}
