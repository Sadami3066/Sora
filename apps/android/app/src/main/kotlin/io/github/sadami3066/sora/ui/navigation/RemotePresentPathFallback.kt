package io.github.sadami3066.sora.ui.navigation

import io.github.sadami3066.sora.remote.RemoteFileResult
import io.github.sadami3066.sora.remote.RemotePresentFetcher
import java.io.File

internal object RemotePresentPathFallback {
    fun workspaceRelativePath(rawPath: String, botId: String): String? {
        val clean = rawPath.trim()
        if (clean.isEmpty()) return null
        val normalized = clean.replace('\\', '/')
        val prefixed = when {
            normalized.startsWith("/workspace/") -> normalized.removePrefix("/workspace/").trimStart('/')
            normalized.startsWith("workspace/") -> normalized.removePrefix("workspace/").trimStart('/')
            else -> null
        }
        if (prefixed != null) {
            return prefixed.takeIf { isSafeRelativePath(it) }
        }
        return RemotePresentFetcher.extractWorkspaceRelativePath(clean, botId)
    }

    fun isAbsolutePath(rawPath: String): Boolean {
        val norm = rawPath.trim().replace('\\', '/')
        if (norm.startsWith("/workspace/") || norm.startsWith("workspace/")) return false
        return RemotePresentFetcher.isAbsoluteRemotePath(rawPath)
    }

    fun cachedFile(
        rawPath: String,
        deviceId: String,
        botId: String,
        attachmentRoot: File,
        supportsDeviceFs: Boolean,
        supportsWorkspaceFiles: Boolean,
        cachedDeviceFile: (String, String, File) -> File?,
        cachedWorkspaceFile: (String, String, String, File) -> File?,
    ): File? {
        val clean = rawPath.trim()
        if (clean.isEmpty()) return null
        val rel = workspaceRelativePath(clean, botId)
        val isAbs = isAbsolutePath(clean)
        if (isAbs && supportsDeviceFs) {
            cachedDeviceFile(deviceId, clean, attachmentRoot)?.let { return it }
            if (supportsWorkspaceFiles && rel != null) {
                return cachedWorkspaceFile(deviceId, botId, rel, attachmentRoot)
            }
            return null
        }
        if (!supportsWorkspaceFiles) return null
        val fallbackRel = (rel ?: clean.replace('\\', '/')).trimStart('/')
        return fallbackRel.takeIf { it.isNotEmpty() }?.let {
            cachedWorkspaceFile(deviceId, botId, it, attachmentRoot)
        }
    }

    suspend fun fetchByPath(
        cleanPath: String,
        deviceId: String,
        botId: String,
        attachmentRoot: File,
        supportsDeviceFs: Boolean,
        supportsWorkspaceFiles: Boolean,
        actionFailedMsg: String,
        peerUpgradeMsg: String,
        mapErrorMessage: (String) -> String,
        downloadDevice: suspend (String, String, File, (Long, Long) -> Unit) -> RemoteFileResult<File>,
        downloadWorkspace: suspend (String, String, String, File, (Long, Long) -> Unit) -> RemoteFileResult<File>,
        onProgress: (Long, Long) -> Unit,
    ): Result<File> {
        val clean = cleanPath.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalStateException(actionFailedMsg))
        }
        val wsRel = workspaceRelativePath(clean, botId)
        val isAbs = isAbsolutePath(clean)
        var lastError: RemoteFileResult.Error? = null

        if (isAbs && supportsDeviceFs) {
            when (val res = downloadDevice(deviceId, clean, attachmentRoot, onProgress)) {
                is RemoteFileResult.Ok -> return Result.success(res.value)
                is RemoteFileResult.Error -> lastError = res
            }
            if (supportsWorkspaceFiles && wsRel != null && botId.isNotBlank()) {
                when (val wsRes = downloadWorkspace(deviceId, botId, wsRel, attachmentRoot, onProgress)) {
                    is RemoteFileResult.Ok -> return Result.success(wsRes.value)
                    is RemoteFileResult.Error -> lastError = wsRes
                }
            }
            return Result.failure(
                IllegalStateException(mapErrorMessage(lastError?.code ?: "action_failed")),
            )
        }

        if (supportsWorkspaceFiles) {
            val rel = (wsRel ?: clean.replace('\\', '/')).trimStart('/')
            val wsRes = if (rel.isEmpty() || botId.isBlank()) {
                RemoteFileResult.Error("bad_request", "Invalid path")
            } else {
                downloadWorkspace(deviceId, botId, rel, attachmentRoot, onProgress)
            }
            return when (wsRes) {
                is RemoteFileResult.Ok -> Result.success(wsRes.value)
                is RemoteFileResult.Error -> Result.failure(IllegalStateException(mapErrorMessage(wsRes.code)))
            }
        }

        return Result.failure(IllegalStateException(peerUpgradeMsg))
    }

    private fun isSafeRelativePath(rel: String): Boolean {
        if (rel.isEmpty() || rel.contains('\u0000') || rel.contains(':')) return false
        val segments = rel.split('/').filter { it.isNotEmpty() }
        return segments.isNotEmpty() && segments.none { it == "." || it == ".." }
    }
}
