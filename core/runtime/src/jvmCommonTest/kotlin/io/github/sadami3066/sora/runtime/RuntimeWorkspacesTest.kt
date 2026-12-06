package io.github.sadami3066.sora.runtime

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RuntimeWorkspacesTest {
    private lateinit var root: File
    private lateinit var botsDir: File
    private lateinit var directories: FakeWorkspaceDirectory
    private lateinit var workspaces: RuntimeWorkspaces
    private var listChanges = 0
    private var removedSessions = 0

    @Before
    fun setUp() {
        root = Files.createTempDirectory("sora-runtime-workspaces").toFile()
        botsDir = File(root, "bots").apply { mkdirs() }
        directories = FakeWorkspaceDirectory()
        listChanges = 0
        removedSessions = 0
        workspaces = RuntimeWorkspaces(
            mutex = Mutex(),
            botsDir = botsDir,
            directories = directories,
            emitListChanged = { listChanges += 1 },
            emitRemoved = { removedSessions += 1 },
            stopBot = { _, _ -> emptyList() },
            detachBot = { null },
            sessionCleaner = null,
        )
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun listStartsWithHomeSandbox() = runBlocking {
        val listed = workspaces.list()
        assertEquals(1, listed.size)
        assertTrue(listed.single().isHome)
        assertEquals(File(botsDir, "home/workspace").absolutePath, listed.single().cwd)
        assertTrue(File(listed.single().cwd).isDirectory)
    }

    @Test
    fun createUsesPrivateBotSandboxDirectoryWithoutExternalBinding() = runBlocking {
        val workspace = workspaces.create("Team")

        assertEquals("Team", workspace.name)
        assertEquals(File(botsDir, "${workspace.id}/workspace").absolutePath, workspace.cwd)
        assertTrue(File(workspace.cwd).isDirectory)
        assertTrue(workspace.enabledInSuper)
        assertEquals(listOf(workspace), workspaces.list().filterNot { it.isHome })
        assertEquals(1, listChanges)
    }

    @Test
    fun createRejectsBlankName() = runBlocking {
        val error = runCatching { workspaces.create("  ") }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun deleteRemovesBotRootDirectory() = runBlocking {
        val workspace = workspaces.create("Team")
        val directory = File(workspace.cwd)
        val rootDir = workspaces.botRootDir(workspace.id)
        File(rootDir, "session.jsonl").writeText("{}\n")
        assertTrue(directory.isDirectory)

        workspaces.delete(workspace.id)

        assertFalse(rootDir.exists())
        assertTrue(workspaces.list().none { it.id == workspace.id })
    }

    @Test
    fun createStoresAvatarAndIntroAndNormalizes() = runBlocking {
        val workspace = workspaces.create("Writer", avatar = "  /data/avatars/b.webp  ", intro = "  " + "x".repeat(250) + "  ")
        assertEquals("/data/avatars/b.webp", workspace.avatar)
        assertEquals("x".repeat(RuntimeWorkspaces.MAX_INTRO_LENGTH), workspace.intro)
    }

    @Test
    fun updateSuperEnabledTogglesHomeAndCustomBots() = runBlocking {
        workspaces.updateSuperEnabled(AgentRuntimeHost.HOME_ID, false)
        assertFalse(workspaces.find(AgentRuntimeHost.HOME_ID).enabledInSuper)

        val bot = workspaces.create("Coder")
        assertTrue(bot.enabledInSuper)
        workspaces.updateSuperEnabled(bot.id, false)
        assertFalse(workspaces.find(bot.id).enabledInSuper)
    }

    @Test
    fun renameAndUpdateProfileKeepIdentityConsistent() = runBlocking {
        val workspace = workspaces.create("Writer", avatar = "/data/avatars/c.webp", intro = "短句")

        workspaces.rename(workspace.id, "New Name")
        val renamed = workspaces.find(workspace.id)
        assertEquals("New Name", renamed.name)
        assertEquals("/data/avatars/c.webp", renamed.avatar)

        workspaces.updateProfile(workspace.id, null, "新简介")
        val updated = workspaces.find(workspace.id)
        assertEquals("New Name", updated.name)
        assertEquals(null, updated.avatar)
        assertEquals("新简介", updated.intro)
    }

    @Test
    fun homeWorkspaceSupportsCustomIdentityAndCannotDelete() = runBlocking {
        workspaces.rename(AgentRuntimeHost.HOME_ID, "Atlas")
        workspaces.updateProfile(AgentRuntimeHost.HOME_ID, "/tmp/atlas.jpg", "Main assistant")
        val updated = workspaces.find(AgentRuntimeHost.HOME_ID)

        assertTrue(updated.isHome)
        assertEquals("Atlas", updated.name)
        assertEquals("/tmp/atlas.jpg", updated.avatar)
        assertEquals("Main assistant", updated.intro)

        workspaces.delete(AgentRuntimeHost.HOME_ID)
        assertEquals("Atlas", workspaces.find(AgentRuntimeHost.HOME_ID).name)

        workspaces.rename(AgentRuntimeHost.HOME_ID, "   ")
        assertEquals("Atlas", workspaces.find(AgentRuntimeHost.HOME_ID).name)
        directories.homeProfile = HomeWorkspaceProfile(name = "   ")
        assertEquals(AgentRuntimeHost.HOME_NAME, workspaces.find(AgentRuntimeHost.HOME_ID).name)
    }

    @Test
    fun updateDefaultModelPersistsAndClearsForHomeAndCustomBots() = runBlocking {
        val global = ModelConfig("deepseek", "deepseek-chat", ThinkingLevel.OFF)
        val homeDefault = ModelConfig("anthropic", "claude-sonnet", ThinkingLevel.MEDIUM)
        val botDefault = ModelConfig("openai", "gpt-5", ThinkingLevel.HIGH)

        workspaces.updateDefaultModel(AgentRuntimeHost.HOME_ID, homeDefault)
        assertEquals(homeDefault, workspaces.list().single { it.isHome }.defaultModel)
        assertEquals(homeDefault, workspaces.defaultModelForBot(AgentRuntimeHost.HOME_ID, File(botsDir, "home/workspace").absolutePath, global))

        workspaces.updateDefaultModel(AgentRuntimeHost.HOME_ID, null)
        assertEquals(global, workspaces.defaultModelForBot(AgentRuntimeHost.HOME_ID, File(botsDir, "home/workspace").absolutePath, global))

        val bot = workspaces.create("Coder")
        workspaces.updateDefaultModel(bot.id, botDefault)
        assertEquals(botDefault, workspaces.find(bot.id).defaultModel)
        assertEquals(botDefault, workspaces.defaultModelForBot(bot.id, bot.cwd, global))

        workspaces.updateDefaultModel(bot.id, null)
        assertEquals(global, workspaces.defaultModelForBot(bot.id, bot.cwd, global))
    }

    @Test
    fun customCwdPersistsResetsAndDoesNotDeleteUserDirectory() = runBlocking {
        val externalDir = File(root, "external-repo").apply { mkdirs() }
        val sentinel = File(externalDir, "README.md").apply { writeText("keep") }

        val bot = workspaces.create("RepoBot", customCwd = externalDir.absolutePath)
        assertEquals(externalDir.absolutePath, bot.customCwd)
        assertEquals(externalDir.absolutePath, bot.defaultWorkingDir())
        assertEquals(File(botsDir, "${bot.id}/workspace").absolutePath, bot.cwd)

        workspaces.updateCustomCwd(AgentRuntimeHost.HOME_ID, externalDir.absolutePath)
        assertEquals(externalDir.absolutePath, workspaces.find(AgentRuntimeHost.HOME_ID).customCwd)
        workspaces.updateCustomCwd(AgentRuntimeHost.HOME_ID, null)
        assertEquals(null, workspaces.find(AgentRuntimeHost.HOME_ID).customCwd)

        val reset = workspaces.updateCustomCwd(bot.id, "   ")
        assertEquals(null, reset?.customCwd)
        assertEquals(bot.cwd, reset?.defaultWorkingDir())

        workspaces.updateCustomCwd(bot.id, externalDir.absolutePath)
        workspaces.delete(bot.id)
        assertFalse(workspaces.botRootDir(bot.id).exists())
        assertTrue(externalDir.isDirectory)
        assertEquals("keep", sentinel.readText())
    }

    private class FakeWorkspaceDirectory : WorkspaceDirectory {
        val entries = mutableListOf<RuntimeWorkspace>()
        var homeDefaultModel: ModelConfig? = null
        var homeProfile: HomeWorkspaceProfile = HomeWorkspaceProfile()

        override suspend fun read(): List<RuntimeWorkspace> = entries.toList()

        override suspend fun add(workspace: RuntimeWorkspace) {
            entries.removeAll { it.id == workspace.id }
            entries += workspace
        }

        override suspend fun remove(id: String) {
            entries.removeAll { it.id == id }
        }

        override suspend fun readHomeDefaultModel(): ModelConfig? = homeDefaultModel

        override suspend fun updateHomeDefaultModel(model: ModelConfig?) {
            homeDefaultModel = model
        }

        override suspend fun readHomeProfile(): HomeWorkspaceProfile = homeProfile

        override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) {
            homeProfile = profile
        }
    }
}
