package io.github.sadami3066.sora.remote

import java.io.File

object RemotePresentFetcher {
    private val WIN_ABS_REGEX = Regex("^[A-Za-z]:[/\\\\].*")

    fun isAbsoluteRemotePath(raw: String): Boolean {
        val clean = raw.trim()
        return clean.startsWith("/") || clean.startsWith("\\\\") || WIN_ABS_REGEX.matches(clean)
    }

    fun extractWorkspaceRelativePath(rawPath: String, remoteBotId: String? = null): String? {
        val norm = rawPath.trim().replace('\\', '/')
        val markers = buildList {
            if (!remoteBotId.isNullOrBlank()) {
                add("/bots/${remoteBotId.trim()}/workspace/")
            }
            add("/workspace/")
        }
        for (marker in markers) {
            val idx = norm.indexOf(marker)
            if (idx >= 0) {
                val tail = norm.substring(idx + marker.length).trimStart('/')
                if (tail.isNotEmpty()) return sanitizeRelPath(tail)
            }
        }
        return null
    }

    private fun sanitizeRelPath(rel: String): String? {
        val clean = rel.replace('\\', '/').trim().trimStart('/')
        if (clean.isEmpty() || clean.contains('\u0000') || clean.contains(':')) return null
        val segments = clean.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.any { it == "." || it == ".." }) return null
        return segments.joinToString("/")
    }

    suspend fun fetch(
        deviceId: String,
        remoteBotId: String,
        workspaceRoot: File,
        artifactId: String?,
        path: String?,
        name: String,
        expectedSize: Long? = null,
        remoteArtifactClient: RemoteArtifactClient? = null,
        remoteFileClient: RemoteFileClient? = null,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): RemoteArtifactResult {
        var lastError: RemoteArtifactResult.Error? = null
        val cleanArtifactId = artifactId?.trim()?.takeIf { it.isNotEmpty() && it != "_path" }
        if (cleanArtifactId != null && remoteArtifactClient != null) {
            when (
                val artRes = remoteArtifactClient.fetch(
                    deviceId = deviceId,
                    botId = remoteBotId,
                    workspaceRoot = workspaceRoot,
                    artifactId = cleanArtifactId,
                    name = name,
                    expectedSize = expectedSize,
                    onProgress = onProgress,
                )
            ) {
                is RemoteArtifactResult.Ok -> return artRes
                is RemoteArtifactResult.PeerUpgradeRequired -> {
                    lastError = RemoteArtifactResult.Error("peer_upgrade_required", "peer upgrade required")
                }
                is RemoteArtifactResult.Error -> {
                    lastError = artRes
                }
            }
        }

        val cleanPath = stripFileUriPrefix(path)
        if (cleanPath != null && remoteFileClient != null) {
            val isAbs = isAbsoluteRemotePath(cleanPath)
            if (isAbs) {
                when (
                    val fsRes = remoteFileClient.downloadDeviceToCacheFile(
                        deviceId = deviceId,
                        remotePath = cleanPath,
                        cacheDir = workspaceRoot,
                        onProgress = { p -> onProgress(p.transferred, p.total) },
                    )
                ) {
                    is RemoteFileResult.Ok -> return RemoteArtifactResult.Ok(fsRes.value)
                    is RemoteFileResult.Error -> {
                        lastError = RemoteArtifactResult.Error(fsRes.code, fsRes.message)
                    }
                }
            }

            val relPath = if (!isAbs) {
                sanitizeRelPath(cleanPath.removePrefix("workspace/"))
            } else {
                extractWorkspaceRelativePath(cleanPath, remoteBotId)
            }
            if (relPath != null && remoteBotId.isNotBlank()) {
                when (
                    val fileRes = remoteFileClient.downloadToCacheFile(
                        deviceId = deviceId,
                        botId = remoteBotId,
                        remotePath = relPath,
                        cacheDir = workspaceRoot,
                        onProgress = { p -> onProgress(p.transferred, p.total) },
                    )
                ) {
                    is RemoteFileResult.Ok -> return RemoteArtifactResult.Ok(fileRes.value)
                    is RemoteFileResult.Error -> {
                        lastError = RemoteArtifactResult.Error(fileRes.code, fileRes.message)
                    }
                }
            }
        }

        return lastError ?: RemoteArtifactResult.Error("not_found", "Remote artifact unavailable")
    }

    private fun stripFileUriPrefix(rawPath: String?): String? {
        val trimmed = rawPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!trimmed.startsWith("file:", ignoreCase = true)) return trimmed
        return runCatching {
            val uri = java.net.URI(trimmed)
            if (!uri.scheme.equals("file", ignoreCase = true)) return@runCatching null
            uri.path?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
