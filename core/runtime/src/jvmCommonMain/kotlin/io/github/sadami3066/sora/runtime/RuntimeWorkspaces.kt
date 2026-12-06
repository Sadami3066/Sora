package io.github.sadami3066.sora.runtime

import java.io.File
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class RuntimeWorkspaces(
    private val mutex: Mutex,
    private val botsDir: File,
    private val directories: WorkspaceDirectory,
    private val emitListChanged: suspend () -> Unit,
    private val emitRemoved: suspend (String) -> Unit,
    private val stopBot: (String, Boolean) -> List<String>,
    private val detachBot: suspend (String) -> String?,
    private val sessionCleaner: ((String) -> Unit)?,
) {
    fun botRootDir(botId: String): File {
        val clean = botId.trim().ifEmpty { AgentRuntimeHost.HOME_ID }
        require(!clean.contains('/') && !clean.contains('\\') && clean != "." && clean != "..") {
            "invalid bot id: $botId"
        }
        return File(botsDir, clean)
    }

    fun botWorkspaceDir(botId: String): File = File(botRootDir(botId), "workspace")

    fun botSessionFile(botId: String): File = File(botRootDir(botId), "session.jsonl")

    fun botArchiveDir(botId: String): File = File(botRootDir(botId), "archive")

    fun botArtifactsDir(botId: String): File = File(botRootDir(botId), "artifacts")

    suspend fun list(): List<RuntimeWorkspace> = buildList {
        add(homeWorkspace())
        addAll(directories.read().filter { it.id != AgentRuntimeHost.HOME_ID })
    }

    suspend fun create(
        name: String,
        avatar: String? = null,
        intro: String? = null,
        customCwd: String? = null,
    ): RuntimeWorkspace = mutex.withLock {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "bot name must not be empty" }
        val normalizedCustomCwd = normalizeCustomCwd(customCwd)
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        val sandbox = botWorkspaceDir(id)
        if (!sandbox.isDirectory) sandbox.mkdirs()
        require(sandbox.isDirectory) { "cannot create bot sandbox directory" }
        val workspace = RuntimeWorkspace(
            id = id,
            name = trimmed,
            cwd = canonicalOrAbsolute(sandbox.absolutePath),
            createdAt = System.currentTimeMillis(),
            isHome = false,
            avatar = normalizeAvatar(avatar),
            intro = normalizeIntro(intro),
            enabledInSuper = true,
            customCwd = normalizedCustomCwd,
        )
        directories.add(workspace)
        emitListChanged()
        workspace
    }

    suspend fun rename(id: String, name: String) = mutex.withLock {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withLock
        if (id == AgentRuntimeHost.HOME_ID) {
            val current = directories.readHomeProfile()
            directories.updateHomeProfile(current.copy(name = trimmed))
            emitListChanged()
            return@withLock
        }
        val workspace = directories.read().firstOrNull { it.id == id } ?: return@withLock
        directories.add(workspace.copy(name = trimmed))
        emitListChanged()
    }

    suspend fun updateProfile(id: String, avatar: String?, intro: String?): RuntimeWorkspace? =
        mutex.withLock {
            if (id == AgentRuntimeHost.HOME_ID) {
                val current = directories.readHomeProfile()
                directories.updateHomeProfile(
                    current.copy(
                        avatar = normalizeAvatar(avatar),
                        intro = normalizeIntro(intro),
                    ),
                )
                val updated = homeWorkspace()
                emitListChanged()
                return@withLock updated
            }
            val workspace = directories.read().firstOrNull { it.id == id } ?: return@withLock null
            val updated = workspace.copy(
                avatar = normalizeAvatar(avatar),
                intro = normalizeIntro(intro),
            )
            directories.add(updated)
            emitListChanged()
            updated
        }

    suspend fun updateDefaultModel(id: String, model: ModelConfig?): RuntimeWorkspace? =
        mutex.withLock {
            val normalized = normalizeModelConfig(model)
            if (id == AgentRuntimeHost.HOME_ID || id.isBlank()) {
                directories.updateHomeDefaultModel(normalized)
                val updated = homeWorkspace().copy(defaultModel = normalized)
                emitListChanged()
                return@withLock updated
            }
            val workspace = directories.read().firstOrNull { it.id == id } ?: return@withLock null
            val updated = workspace.copy(defaultModel = normalized)
            directories.add(updated)
            emitListChanged()
            updated
        }

    suspend fun updateSuperEnabled(id: String, enabled: Boolean): RuntimeWorkspace? =
        mutex.withLock {
            if (id == AgentRuntimeHost.HOME_ID || id.isBlank()) {
                val current = directories.readHomeProfile()
                directories.updateHomeProfile(current.copy(enabledInSuper = enabled))
                val updated = homeWorkspace()
                emitListChanged()
                return@withLock updated
            }
            val workspace = directories.read().firstOrNull { it.id == id } ?: return@withLock null
            val updated = workspace.copy(enabledInSuper = enabled)
            directories.add(updated)
            emitListChanged()
            updated
        }

    suspend fun updateCustomCwd(id: String, customCwd: String?): RuntimeWorkspace? =
        mutex.withLock {
            val normalizedCustomCwd = normalizeCustomCwd(customCwd)
            if (id == AgentRuntimeHost.HOME_ID || id.isBlank()) {
                val current = directories.readHomeProfile()
                directories.updateHomeProfile(current.copy(customCwd = normalizedCustomCwd))
                val updated = homeWorkspace()
                emitListChanged()
                return@withLock updated
            }
            val workspace = directories.read().firstOrNull { it.id == id } ?: return@withLock null
            val updated = workspace.copy(customCwd = normalizedCustomCwd)
            directories.add(updated)
            emitListChanged()
            updated
        }

    suspend fun defaultModelForBot(botId: String?, cwd: String, fallback: ModelConfig): ModelConfig {
        val cleanId = botId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanId != null) {
            if (cleanId == AgentRuntimeHost.HOME_ID) {
                return directories.readHomeDefaultModel() ?: fallback
            }
            directories.read().firstOrNull { it.id == cleanId }?.defaultModel?.let { return it }
        }
        val target = canonicalOrAbsolute(cwd)
        if (target == canonicalOrAbsolute(botWorkspaceDir(AgentRuntimeHost.HOME_ID).absolutePath)) {
            return directories.readHomeDefaultModel() ?: fallback
        }
        return directories.read().firstOrNull {
            canonicalOrAbsolute(it.cwd) == target ||
                it.customCwd?.let { cc -> canonicalOrAbsolute(cc) } == target
        }?.defaultModel ?: fallback
    }

    suspend fun delete(id: String) {
        if (id == AgentRuntimeHost.HOME_ID) return
        directories.read().firstOrNull { it.id == id } ?: return
        runCatching { stopBot(id, true) }
        val detachedSessionId = detachBot(id)
        if (detachedSessionId != null) {
            sessionCleaner?.invoke(detachedSessionId)
            emitRemoved(detachedSessionId)
        }
        val root = botRootDir(id)
        if (ownsBotRoot(root)) {
            runCatching { root.deleteRecursively() }
        }
        directories.remove(id)
        emitListChanged()
    }

    suspend fun find(botId: String): RuntimeWorkspace =
        if (botId == AgentRuntimeHost.HOME_ID || botId.isBlank()) {
            homeWorkspace()
        } else {
            directories.read().firstOrNull { it.id == botId } ?: homeWorkspace()
        }

    suspend fun findOrNull(botId: String): RuntimeWorkspace? =
        if (botId == AgentRuntimeHost.HOME_ID) {
            homeWorkspace()
        } else {
            directories.read().firstOrNull { it.id == botId }
        }

    private fun ownsBotRoot(dir: File): Boolean {
        val root = runCatching { botsDir.canonicalPath }.getOrElse { botsDir.absolutePath }
        val candidate = runCatching { dir.canonicalPath }.getOrElse { return false }
        return candidate.startsWith(root + File.separator)
    }

    private fun normalizeAvatar(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (clean.startsWith("data:image/")) {
            clean.takeIf { it.length <= MAX_AVATAR_DATA_URL_LENGTH && it.contains(";base64,") }
        } else {
            clean.take(MAX_AVATAR_PATH_LENGTH)
        }
    }

    private fun normalizeIntro(raw: String?): String? =
        raw?.trim().takeUnless { it.isNullOrEmpty() }?.take(MAX_INTRO_LENGTH)

    private fun normalizeModelConfig(model: ModelConfig?): ModelConfig? {
        val provider = model?.providerId?.trim().orEmpty()
        val modelId = model?.modelId?.trim().orEmpty()
        if (provider.isEmpty() || modelId.isEmpty()) return null
        return ModelConfig(providerId = provider, modelId = modelId, thinkingLevel = model!!.thinkingLevel)
    }

    private fun normalizeCustomCwd(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        require('\u0000' !in trimmed) { "Working directory path contains null byte" }
        val segments = trimmed.split('/', '\\')
        require(segments.none { it == ".." }) { "Working directory path must not contain '..'" }
        val file = File(trimmed)
        require(file.isAbsolute) { "Working directory path must be absolute" }
        require(file.isDirectory) { "Working directory does not exist: $trimmed" }
        return canonicalOrAbsolute(file.absolutePath)
    }

    private fun canonicalOrAbsolute(path: String): String =
        runCatching { File(path).canonicalPath }.getOrElse { File(path).absolutePath }

    private suspend fun homeWorkspace(): RuntimeWorkspace {
        val profile = directories.readHomeProfile()
        val sandbox = botWorkspaceDir(AgentRuntimeHost.HOME_ID)
        if (!sandbox.isDirectory) sandbox.mkdirs()
        return RuntimeWorkspace(
            id = AgentRuntimeHost.HOME_ID,
            name = profile.name.trim().ifEmpty { AgentRuntimeHost.HOME_NAME },
            cwd = canonicalOrAbsolute(sandbox.absolutePath),
            isHome = true,
            avatar = normalizeAvatar(profile.avatar),
            intro = normalizeIntro(profile.intro),
            defaultModel = directories.readHomeDefaultModel(),
            enabledInSuper = profile.enabledInSuper,
            customCwd = profile.customCwd?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    companion object {
        private const val MAX_AVATAR_PATH_LENGTH = 512
        private const val MAX_AVATAR_DATA_URL_LENGTH = 65_536
        const val MAX_INTRO_LENGTH = 200
    }
}
