package io.github.sadami3066.sora.host.config

import io.github.sadami3066.sora.data.AgentDoc
import io.github.sadami3066.sora.data.AgentDocStore
import io.github.sadami3066.sora.data.WorkspaceToolPolicy
import io.github.sadami3066.sora.data.WorkspaceToolPolicyStore
import io.github.sadami3066.sora.host.platform.PathLayout
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.runtime.HomeWorkspaceProfile
import io.github.sadami3066.sora.runtime.JsonFileKeyValueStore
import io.github.sadami3066.sora.runtime.MemoryAccessScope
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.WorkspaceStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ResolvedBotContext(
    val workspace: RuntimeWorkspace?,
    val effectiveCwd: String,
    val isRegisteredBot: Boolean,
    val isHome: Boolean,
    val policy: WorkspaceToolPolicy,
    val agentDoc: AgentDoc?,
)

/**
 * Unifies Sora's sandboxed Bot registry across CLI, Relay, and local Web/Tauri:
 * - Always provides a default Home bot (~/.sora/bots/home/workspace).
 * - Custom bots live under ~/.sora/bots/<id>/workspace/ (decoupled from external project folders).
 * - Unregistered ephemeral directories run via ad-hoc CLI/RPC sessions without mutating bots.json.
 */
class BotRegistry(
    private val paths: PathLayout,
    private val botsKvStore: JsonFileKeyValueStore = JsonFileKeyValueStore(paths.botsFile),
    val workspaceStore: WorkspaceStore = WorkspaceStore(botsKvStore),
    val policyStore: WorkspaceToolPolicyStore = WorkspaceToolPolicyStore(paths.botPoliciesFile),
    val agentDocStore: AgentDocStore = AgentDocStore(),
    private val settingsStore: HostSettingsStore,
) {
    @Volatile
    private var cachedBots: List<RuntimeWorkspace> = emptyList()
    private val mutationMutex = Mutex()

    suspend fun reload() {
        botsKvStore.reload()
        policyStore.reload()
        listAllBots()
    }

    suspend fun ensureDefaultHomeBot() {
        val homeDir = paths.defaultWorkspaceDir
        if (!homeDir.exists()) homeDir.mkdirs()
        val agentsFile = File(homeDir, "AGENTS.md")
        if (!agentsFile.exists()) {
            agentsFile.writeText(DEFAULT_HOME_AGENTS_MD, Charsets.UTF_8)
        }
        listAllBots()
    }

    suspend fun homeBot(): RuntimeWorkspace {
        val profile = workspaceStore.readHomeProfile()
        val homeModel = workspaceStore.readHomeDefaultModel()
        return RuntimeWorkspace(
            id = AgentRuntimeHost.HOME_ID,
            name = profile.name.ifBlank { AgentRuntimeHost.HOME_NAME },
            cwd = paths.normalizePath(paths.defaultWorkspaceDir.absolutePath),
            createdAt = 0L,
            isHome = true,
            avatar = profile.avatar,
            intro = profile.intro,
            enabledInSuper = profile.enabledInSuper,
            defaultModel = homeModel,
            customCwd = profile.customCwd,
        )
    }

    suspend fun listAllBots(): List<RuntimeWorkspace> {
        val home = homeBot()
        val extras = workspaceStore.read()
        return (listOf(home) + extras).also { cachedBots = it }
    }

    fun listCachedBots(): List<RuntimeWorkspace> = cachedBots

    suspend fun findBotById(id: String): RuntimeWorkspace? {
        val needle = id.trim()
        if (needle.isEmpty()) return null
        return listAllBots().firstOrNull { it.id.equals(needle, ignoreCase = true) }
    }

    fun findCachedBotById(id: String): RuntimeWorkspace? {
        val needle = id.trim()
        if (needle.isEmpty()) return null
        return cachedBots.firstOrNull { it.id.equals(needle, ignoreCase = true) }
    }

    suspend fun findBot(idOrNameOrPath: String): RuntimeWorkspace? {
        val needle = idOrNameOrPath.trim()
        if (needle.isEmpty()) return null
        val all = listAllBots()
        all.firstOrNull { it.id.equals(needle, ignoreCase = true) }?.let { return it }
        all.firstOrNull { it.name.equals(needle, ignoreCase = true) }?.let { return it }
        val canonicalNeedle = runCatching { paths.normalizePath(needle) }.getOrNull()
        if (canonicalNeedle != null) {
            return all.firstOrNull { paths.normalizePath(it.cwd) == canonicalNeedle }
                ?: all.firstOrNull { ws -> ws.customCwd?.let { paths.normalizePath(it) } == canonicalNeedle }
        }
        return null
    }

    suspend fun addBot(
        name: String,
        defaultModel: ModelConfig? = null,
        intro: String? = null,
        avatar: String? = null,
        enabledInSuper: Boolean = true,
        customCwd: String? = null,
    ): RuntimeWorkspace = mutationMutex.withLock {
        val cleanAvatar = avatar?.trim()?.takeIf { it.isNotEmpty() }?.also {
            require(it.length <= MAX_AVATAR_CHARS) { "Avatar exceeds maximum size." }
        }
        val normalizedCustomCwd = validateCustomCwd(customCwd)
        val existing = workspaceStore.read()
        val resolvedName = name.trim().ifEmpty { "Bot" }
        require(resolvedName.length <= 40) { "Bot name must be at most 40 characters." }

        val baseId = sanitizeBotId(resolvedName)
        val usedIds = existing.map { it.id }.toSet() + AgentRuntimeHost.HOME_ID
        var id = baseId
        var suffix = 2
        while (id in usedIds) {
            id = "$baseId-$suffix"
            suffix++
        }

        val targetDir = File(File(paths.botsDir, id), "workspace").apply { mkdirs() }
        val canonical = paths.normalizePath(targetDir.absolutePath)

        val workspace = RuntimeWorkspace(
            id = id,
            name = resolvedName,
            cwd = canonical,
            createdAt = System.currentTimeMillis(),
            isHome = false,
            avatar = cleanAvatar,
            intro = intro?.trim()?.take(200)?.takeIf { it.isNotEmpty() },
            enabledInSuper = enabledInSuper,
            defaultModel = defaultModel,
            customCwd = normalizedCustomCwd,
        )
        workspaceStore.add(workspace)
        policyStore.update(canonical, WorkspaceToolPolicy(allCapabilities = true))
        listAllBots()
        workspace
    }

    suspend fun updateBot(
        idOrName: String,
        name: String? = null,
        intro: String? = null,
        clearIntro: Boolean = false,
        avatar: String? = null,
        clearAvatar: Boolean = false,
        defaultModel: ModelConfig? = null,
        updateDefaultModel: Boolean = false,
        enabledInSuper: Boolean? = null,
        customCwd: String? = null,
        clearCustomCwd: Boolean = false,
        byIdOnly: Boolean = false,
    ): RuntimeWorkspace? = mutationMutex.withLock {
        val target = (if (byIdOnly) findBotById(idOrName) else findBot(idOrName)) ?: return@withLock null
        val nextName = name?.trim()?.takeIf { it.isNotEmpty() }?.also {
            require(it.length <= 40) { "Bot name must be at most 40 characters." }
        } ?: target.name
        val nextIntro = when {
            clearIntro -> null
            intro != null -> intro.trim().take(200).takeIf { it.isNotEmpty() }
            else -> target.intro
        }
        val nextAvatar = when {
            clearAvatar -> null
            avatar != null -> avatar.trim().takeIf { it.isNotEmpty() }?.also {
                require(it.length <= MAX_AVATAR_CHARS) { "Avatar exceeds maximum size." }
            }
            else -> target.avatar
        }
        val nextCustomCwd = when {
            clearCustomCwd -> null
            customCwd != null -> validateCustomCwd(customCwd)
            else -> target.customCwd
        }
        val nextEnabledInSuper = enabledInSuper ?: target.enabledInSuper
        if (target.isHome) {
            workspaceStore.updateHomeProfile(
                HomeWorkspaceProfile(
                    name = nextName,
                    avatar = nextAvatar,
                    intro = nextIntro,
                    enabledInSuper = nextEnabledInSuper,
                    customCwd = nextCustomCwd,
                ),
            )
            if (updateDefaultModel) {
                workspaceStore.updateHomeDefaultModel(defaultModel)
            }
            return@withLock homeBot().also { listAllBots() }
        }
        val updated = target.copy(
            name = nextName,
            intro = nextIntro,
            avatar = nextAvatar,
            enabledInSuper = nextEnabledInSuper,
            defaultModel = if (updateDefaultModel) defaultModel else target.defaultModel,
            customCwd = nextCustomCwd,
        )
        workspaceStore.add(updated)
        listAllBots()
        updated
    }

    suspend fun removeBot(idOrNameOrPath: String, byIdOnly: Boolean = false): RuntimeWorkspace? = mutationMutex.withLock {
        val target = (if (byIdOnly) findBotById(idOrNameOrPath) else findBot(idOrNameOrPath)) ?: return@withLock null
        require(!target.isHome) { "The default Home bot cannot be removed." }
        workspaceStore.remove(target.id)
        policyStore.update(target.cwd, WorkspaceToolPolicy())
        runCatching { File(paths.botsDir, target.id).deleteRecursively() }
        listAllBots()
        target
    }

    suspend fun setBotDefaultModel(idOrName: String, model: ModelConfig?): RuntimeWorkspace? = mutationMutex.withLock {
        val target = findBot(idOrName) ?: return@withLock null
        if (target.isHome) {
            workspaceStore.updateHomeDefaultModel(model)
            return@withLock homeBot().also { listAllBots() }
        }
        val updated = target.copy(defaultModel = model)
        workspaceStore.add(updated)
        listAllBots()
        updated
    }

    fun resolvePolicySync(cwd: String?): Pair<WorkspaceToolPolicy, Boolean> {
        val rawCwd = cwd?.trim().orEmpty()
        if (rawCwd.isEmpty()) {
            return WorkspaceToolPolicy(allCapabilities = true, memoryScope = MemoryAccessScope.PERSONAL) to false
        }
        val canonicalCwd = paths.normalizePath(rawCwd)
        val homeCanonical = paths.normalizePath(paths.defaultWorkspaceDir.absolutePath)
        val candidates = if (cachedBots.isNotEmpty()) {
            cachedBots
        } else {
            listOf(
                RuntimeWorkspace(
                    id = AgentRuntimeHost.HOME_ID,
                    name = AgentRuntimeHost.HOME_NAME,
                    cwd = homeCanonical,
                    createdAt = 0L,
                    isHome = true,
                ),
            )
        }
        val matched = (
            candidates.map { ws -> ws to paths.normalizePath(ws.cwd) } +
                candidates.mapNotNull { ws -> ws.customCwd?.trim()?.takeIf { it.isNotEmpty() }?.let { ws to paths.normalizePath(it) } }
            )
            .filter { (_, wsCwd) ->
                canonicalCwd == wsCwd || canonicalCwd.startsWith(wsCwd.trimEnd(File.separatorChar) + File.separatorChar)
            }
            .maxByOrNull { (_, wsCwd) -> wsCwd.length }
            ?.first
            ?: return WorkspaceToolPolicy(allCapabilities = true, memoryScope = MemoryAccessScope.PERSONAL) to false
        val wsCanonical = paths.normalizePath(matched.cwd)
        val stored = policyStore.policyForCwd(wsCanonical)
        val effective = if (matched.isHome) {
            stored.copy(allCapabilities = true)
        } else {
            stored
        }
        return effective to matched.isHome
    }

    suspend fun policyForCwd(cwd: String): WorkspaceToolPolicy {
        if (cwd.isBlank()) return WorkspaceToolPolicy(allCapabilities = true)
        val resolved = resolveForCwd(File(cwd))
        return resolved.policy
    }

    /**
     * Resolves [cwd] against registered bots by exact canonical match or longest registered ancestor.
     * Unregistered directories return an ephemeral context with global defaults (never polluting bots.json).
     */
    suspend fun resolveForCwd(cwd: File): ResolvedBotContext {
        val canonicalCwd = paths.normalizePath(cwd.absolutePath)
        val all = listAllBots()
        val matched = (
            all.map { ws -> ws to paths.normalizePath(ws.cwd) } +
                all.mapNotNull { ws -> ws.customCwd?.trim()?.takeIf { it.isNotEmpty() }?.let { ws to paths.normalizePath(it) } }
            )
            .filter { (_, wsCwd) ->
                canonicalCwd == wsCwd || canonicalCwd.startsWith(wsCwd.trimEnd(File.separatorChar) + File.separatorChar)
            }
            .maxByOrNull { (_, wsCwd) -> wsCwd.length }
            ?.first

        val policy = if (matched != null) {
            val wsCanonical = paths.normalizePath(matched.cwd)
            val stored = policyStore.policyForCwd(wsCanonical)
            if (matched.isHome) {
                stored.copy(allCapabilities = true)
            } else {
                stored
            }
        } else {
            WorkspaceToolPolicy(
                allCapabilities = true,
                memoryScope = MemoryAccessScope.PERSONAL,
            )
        }

        val doc = agentDocStore.read(canonicalCwd)
            ?: matched?.let { agentDocStore.read(it.cwd) }

        return ResolvedBotContext(
            workspace = matched,
            effectiveCwd = canonicalCwd,
            isRegisteredBot = matched != null,
            isHome = matched?.isHome == true,
            policy = policy,
            agentDoc = doc,
        )
    }

    suspend fun effectiveDefaultModel(cwd: String): ModelConfig {
        val resolved = resolveForCwd(File(cwd))
        return resolved.workspace?.defaultModel ?: settingsStore.read()
    }

    private fun validateCustomCwd(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        require('\u0000' !in trimmed) { "Working directory path contains null byte." }
        require(trimmed.split('/', '\\').none { it == ".." }) { "Working directory path must not contain '..'." }
        val dir = File(trimmed)
        require(dir.isAbsolute) { "Working directory must be an absolute path." }
        require(dir.isDirectory) { "Working directory does not exist: $trimmed" }
        return paths.normalizePath(dir.absolutePath)
    }

    private fun sanitizeBotId(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .take(36)
        return cleaned.ifEmpty { "bot-" + UUID.randomUUID().toString().take(8) }
    }

    private companion object {
        const val MAX_AVATAR_CHARS = 128 * 1024
        val DEFAULT_HOME_AGENTS_MD = """
            # Default Sora Home Bot

            This is the default Home bot sandbox for `sora` on this machine.
            Use `sora bot add <name>` to create another independent single-session bot.
        """.trimIndent() + "\n"
    }
}
