package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.remote.RemoteAdminResult
import io.github.sadami3066.sora.remote.RemoteArtifactResult
import io.github.sadami3066.sora.remote.RemoteFileResult
import io.github.sadami3066.sora.remote.RemotePresentFetcher
import io.github.sadami3066.sora.remote.RemoteSessionRegistry
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.HistoryMapper
import io.github.sadami3066.sora.runtime.SuperHostMode
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.ToolTrace
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal object WorkspacePathGuard {
    const val MAX_PREVIEW_BYTES = 512 * 1024
    const val MAX_DIFF_CHARS = 256 * 1024
    private const val GIT_TIMEOUT_MS = 3_000L

    sealed interface Resolution {
        data class Allowed(val rootReal: Path, val targetReal: Path, val relativePath: String) : Resolution
        data class Forbidden(val reason: String) : Resolution
        data class NotFound(val reason: String) : Resolution
    }

    fun isDotGitSegment(segment: String): Boolean = segment.equals(".git", ignoreCase = true)

    fun containsForbiddenSegment(relPath: String): Boolean =
        relPath.replace('\\', '/').split('/').any { seg ->
            seg == ".." || isDotGitSegment(seg) || seg.contains('\u0000')
        }

    fun resolveSafe(rootDir: File, requestedRelPath: String?): Resolution {
        val rootReal = runCatching { rootDir.toPath().toRealPath() }.getOrNull()
            ?: return Resolution.NotFound("Bot directory does not exist")
        val cleaned = requestedRelPath.orEmpty().trim().replace('\\', '/').trimStart('/')
        if (cleaned.isEmpty() || cleaned == ".") {
            return Resolution.Allowed(rootReal, rootReal, "")
        }
        if (containsForbiddenSegment(cleaned)) {
            return Resolution.Forbidden("Access to '$cleaned' is forbidden")
        }
        val candidate = try {
            rootReal.resolve(cleaned).normalize()
        } catch (_: InvalidPathException) {
            return Resolution.Forbidden("Invalid path")
        }
        if (!candidate.startsWith(rootReal)) {
            return Resolution.Forbidden("Path escapes workspace root")
        }
        if (!Files.exists(candidate)) {
            return Resolution.NotFound("Path does not exist: $cleaned")
        }
        val targetReal = runCatching { candidate.toRealPath() }.getOrNull()
            ?: return Resolution.Forbidden("Unable to resolve real path")
        if (!targetReal.startsWith(rootReal)) {
            return Resolution.Forbidden("Symlink escapes workspace root")
        }
        val relPath = rootReal.relativize(targetReal).toString().replace('\\', '/')
        if (containsForbiddenSegment(relPath)) {
            return Resolution.Forbidden("Access to .git is forbidden")
        }
        return Resolution.Allowed(rootReal, targetReal, relPath)
    }

    fun resolveSafeWriteTarget(rootDir: File, requestedRelPath: String?): Resolution {
        val rootReal = runCatching { rootDir.toPath().toRealPath() }.getOrNull()
            ?: return Resolution.NotFound("Bot directory does not exist")
        val cleaned = requestedRelPath.orEmpty().trim().replace('\\', '/').trimStart('/').trimEnd('/')
        if (cleaned.isEmpty() || cleaned == ".") {
            return Resolution.Forbidden("Cannot target workspace root directly")
        }
        if (containsForbiddenSegment(cleaned)) {
            return Resolution.Forbidden("Access to '$cleaned' is forbidden")
        }
        val candidate = try {
            rootReal.resolve(cleaned).normalize()
        } catch (_: InvalidPathException) {
            return Resolution.Forbidden("Invalid path")
        }
        if (!candidate.startsWith(rootReal) || candidate == rootReal) {
            return Resolution.Forbidden("Path escapes workspace root")
        }
        // Walk components from rootReal using NOFOLLOW_LINKS to block dangling symlink escapes & .git symlink writes
        var cursor = rootReal
        val relCandidate = rootReal.relativize(candidate)
        val count = relCandidate.nameCount
        for (i in 0 until count) {
            val seg = relCandidate.getName(i)
            val step = cursor.resolve(seg)
            if (Files.isSymbolicLink(step)) {
                return Resolution.Forbidden("Refusing to write through symbolic link")
            }
            if (Files.exists(step, LinkOption.NOFOLLOW_LINKS)) {
                val stepReal = runCatching { step.toRealPath() }.getOrNull()
                    ?: return Resolution.Forbidden("Unable to verify path segment")
                if (!stepReal.startsWith(rootReal)) {
                    return Resolution.Forbidden("Path escapes workspace root")
                }
                val stepRel = rootReal.relativize(stepReal).toString().replace('\\', '/')
                if (containsForbiddenSegment(stepRel)) {
                    return Resolution.Forbidden("Access to .git is forbidden")
                }
            }
            cursor = step
        }
        val relPath = rootReal.relativize(candidate).toString().replace('\\', '/')
        if (containsForbiddenSegment(relPath)) {
            return Resolution.Forbidden("Access to .git is forbidden")
        }
        return Resolution.Allowed(rootReal, candidate, relPath)
    }

    /**
     * Resolves an existing entry WITHOUT dereferencing the final segment (safe for delete, rename source,
     * and untracked git revert so symlinks themselves are unlinked/moved rather than their targets).
     */
    fun resolveSafeNoFollow(rootDir: File, requestedRelPath: String?): Resolution {
        val rootReal = runCatching { rootDir.toPath().toRealPath() }.getOrNull()
            ?: return Resolution.NotFound("Bot directory does not exist")
        val cleaned = requestedRelPath.orEmpty().trim().replace('\\', '/').trimStart('/').trimEnd('/')
        if (cleaned.isEmpty() || cleaned == ".") {
            return Resolution.Forbidden("Cannot target workspace root directly")
        }
        if (containsForbiddenSegment(cleaned)) {
            return Resolution.Forbidden("Access to '$cleaned' is forbidden")
        }
        val candidate = try {
            rootReal.resolve(cleaned).normalize()
        } catch (_: InvalidPathException) {
            return Resolution.Forbidden("Invalid path")
        }
        if (!candidate.startsWith(rootReal) || candidate == rootReal) {
            return Resolution.Forbidden("Path escapes workspace root")
        }
        val parent = candidate.parent ?: return Resolution.Forbidden("Invalid parent directory")
        val parentReal = runCatching { parent.toRealPath() }.getOrNull()
            ?: return Resolution.NotFound("Parent directory does not exist")
        if (!parentReal.startsWith(rootReal)) {
            return Resolution.Forbidden("Parent symlink escapes workspace root")
        }
        val parentRel = rootReal.relativize(parentReal).toString().replace('\\', '/')
        if (parentRel.isNotEmpty() && containsForbiddenSegment(parentRel)) {
            return Resolution.Forbidden("Access to .git is forbidden")
        }
        val nonDereferenced = parentReal.resolve(candidate.fileName)
        if (!Files.exists(nonDereferenced, LinkOption.NOFOLLOW_LINKS)) {
            return Resolution.NotFound("Path does not exist: $cleaned")
        }
        val relPath = rootReal.relativize(nonDereferenced).toString().replace('\\', '/')
        if (containsForbiddenSegment(relPath)) {
            return Resolution.Forbidden("Access to .git is forbidden")
        }
        return Resolution.Allowed(rootReal, nonDereferenced, relPath)
    }

    fun runGit(rootDir: File, args: List<String>, maxChars: Int = MAX_DIFF_CHARS + 1): Pair<Int, String> {
        val safeArgs = listOf("git", "--literal-pathspecs", "-c", "core.fsmonitor=false", "-c", "core.quotePath=false") + args
        val proc = try {
            ProcessBuilder(safeArgs)
                .directory(rootDir)
                .redirectErrorStream(true)
                .apply { environment()["GIT_TERMINAL_PROMPT"] = "0" }
                .start()
        } catch (_: IOException) {
            return -1 to ""
        }
        runCatching { proc.outputStream.close() }
        val buffer = StringBuilder()
        val reader = thread(isDaemon = true, name = "sora-git-reader") {
            try {
                proc.inputStream.reader(Charsets.UTF_8).use { r ->
                    val chunk = CharArray(4096)
                    while (true) {
                        val n = r.read(chunk)
                        if (n < 0) break
                        val remaining = maxChars - buffer.length
                        if (remaining > 0) {
                            buffer.append(chunk, 0, minOf(n, remaining))
                        }
                    }
                }
            } catch (_: IOException) {
            }
        }
        return try {
            val finished = proc.waitFor(GIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                runCatching { proc.inputStream.close() }
                reader.join(500)
                -1 to ""
            } else {
                reader.join(1_000)
                proc.exitValue() to buffer.toString()
            }
        } finally {
            if (proc.isAlive) proc.destroyForcibly()
            runCatching { proc.inputStream.close() }
        }
    }
}

internal sealed interface FileTarget {
    data class Local(val id: String, val rootDir: File) : FileTarget
    data class Remote(
        val workspaceId: String,
        val deviceId: String,
        val remoteBotId: String,
        val displayRoot: String,
    ) : FileTarget
}

internal suspend fun resolveWorkspaceFileTarget(
    controller: SoraController,
    rawId: String,
): FileTarget? {
    if (rawId.startsWith("group:")) {
        val groupId = rawId.removePrefix("group:").trim()
        val group = controller.groupCoordinator.getGroup(groupId) ?: return null
        val wd = group.workingDir ?: return null
        val selfId = controller.currentSelfDeviceId()
        return if (wd.deviceId == selfId || wd.deviceId == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) {
            FileTarget.Local(id = rawId, rootDir = File(wd.path))
        } else {
            val devName = if (controller.isRelayLiveInitialized) {
                controller.relayLive.devices.value.firstOrNull { it.deviceId == wd.deviceId }?.name ?: wd.deviceId
            } else {
                wd.deviceId
            }
            FileTarget.Remote(
                workspaceId = rawId,
                deviceId = wd.deviceId,
                remoteBotId = rawId,
                displayRoot = "$devName:${wd.path}",
            )
        }
    }
    controller.findRemoteBotByWorkspaceId(rawId)?.let { rb ->
        return FileTarget.Remote(
            workspaceId = rawId,
            deviceId = rb.deviceId,
            remoteBotId = rb.botId,
            displayRoot = rb.customCwd?.takeIf { it.isNotBlank() }?.let { "${rb.deviceName}:$it" }
                ?: "${rb.deviceName}:${rb.botName}",
        )
    }
    val bot = controller.botRegistry.findBotById(rawId) ?: return null
    val effectiveCwd = controller.groupCoordinator.resolveWorkingDirForLocalBot(bot.id, bot.defaultWorkingDir())
    return FileTarget.Local(id = bot.id, rootDir = File(effectiveCwd))
}

internal fun Route.installWorkspaceFileRoutes(controller: SoraController) {
    get("/v1/bots/{id}/files") {
        val botId = call.parameters["id"].orEmpty()
        val reqPath = call.request.queryParameters["path"]
        when (val target = resolveWorkspaceFileTarget(controller, botId)) {
            null -> {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
                return@get
            }
            is FileTarget.Remote -> {
                if (!reqPath.isNullOrBlank() && WorkspacePathGuard.containsForbiddenSegment(reqPath)) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden path"))
                    return@get
                }
                when (val res = controller.remoteFileClient.list(target.deviceId, target.remoteBotId, reqPath.orEmpty())) {
                    is RemoteFileResult.Ok -> {
                        val entries = res.value.entries
                            .filterNot { WorkspacePathGuard.isDotGitSegment(it.name) || WorkspacePathGuard.containsForbiddenSegment(it.path) }
                            .map { item ->
                                WorkspaceFileEntryDto(
                                    name = item.name,
                                    path = item.path,
                                    isDirectory = item.isDirectory,
                                    sizeBytes = item.size,
                                    modifiedAt = item.modifiedAt,
                                )
                            }
                            .sortedWith(compareByDescending<WorkspaceFileEntryDto> { it.isDirectory }.thenBy { it.name.lowercase() })
                        call.respond(
                            WorkspaceFileListResponse(
                                botId = target.workspaceId,
                                root = target.displayRoot,
                                path = res.value.path,
                                entries = entries,
                            ),
                        )
                    }
                    is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(res.message))
                }
                return@get
            }
            is FileTarget.Local -> {
                val resolved = withContext(Dispatchers.IO) {
                    WorkspacePathGuard.resolveSafe(target.rootDir, reqPath)
                }
                when (resolved) {
                    is WorkspacePathGuard.Resolution.Forbidden ->
                        call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
                    is WorkspacePathGuard.Resolution.NotFound ->
                        call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
                    is WorkspacePathGuard.Resolution.Allowed -> {
                        val dir = resolved.targetReal.toFile()
                        if (!dir.isDirectory) {
                            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a directory"))
                            return@get
                        }
                        val entries = withContext(Dispatchers.IO) {
                            dir.listFiles().orEmpty()
                                .mapNotNull { child ->
                                    if (WorkspacePathGuard.isDotGitSegment(child.name)) return@mapNotNull null
                                    val childReal = runCatching { child.toPath().toRealPath() }.getOrNull()
                                        ?: return@mapNotNull null
                                    if (!childReal.startsWith(resolved.rootReal)) return@mapNotNull null
                                    val rel = resolved.rootReal.relativize(childReal).toString().replace('\\', '/')
                                    if (WorkspacePathGuard.containsForbiddenSegment(rel)) return@mapNotNull null
                                    WorkspaceFileEntryDto(
                                        name = child.name,
                                        path = rel,
                                        isDirectory = child.isDirectory,
                                        sizeBytes = if (child.isFile) child.length() else 0L,
                                        modifiedAt = child.lastModified(),
                                    )
                                }
                                .sortedWith(compareByDescending<WorkspaceFileEntryDto> { it.isDirectory }.thenBy { it.name.lowercase() })
                        }
                        call.respond(
                            WorkspaceFileListResponse(
                                botId = target.id,
                                root = resolved.rootReal.toString(),
                                path = resolved.relativePath,
                                entries = entries,
                            ),
                        )
                    }
                }
            }
        }
    }

    get("/v1/bots/{id}/files/read") {
        val botId = call.parameters["id"].orEmpty()
        val reqPath = call.request.queryParameters["path"].orEmpty()
        if (reqPath.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
            return@get
        }
        when (val target = resolveWorkspaceFileTarget(controller, botId)) {
            null -> {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
                return@get
            }
            is FileTarget.Remote -> {
                if (WorkspacePathGuard.containsForbiddenSegment(reqPath)) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden path"))
                    return@get
                }
                val stat = controller.remoteFileClient.stat(target.deviceId, target.remoteBotId, reqPath)
                val totalSize = (stat as? RemoteFileResult.Ok)?.value?.size ?: 0L
                if ((stat as? RemoteFileResult.Ok)?.value?.isDirectory == true) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                val buffer = ByteArrayOutputStream()
                val capped = object : OutputStream() {
                    private var written = 0
                    var truncated = false
                    override fun write(b: Int) {
                        if (written < WorkspacePathGuard.MAX_PREVIEW_BYTES) {
                            buffer.write(b)
                            written++
                        } else {
                            truncated = true
                        }
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        val remain = WorkspacePathGuard.MAX_PREVIEW_BYTES - written
                        if (remain <= 0) {
                            truncated = true
                            return
                        }
                        val toWrite = minOf(len, remain)
                        buffer.write(b, off, toWrite)
                        written += toWrite
                        if (toWrite < len) truncated = true
                    }
                }
                when (
                    val dl = controller.remoteFileClient.downloadToStream(
                        deviceId = target.deviceId,
                        botId = target.remoteBotId,
                        remotePath = reqPath,
                        outputStream = capped,
                        maxBytes = (WorkspacePathGuard.MAX_PREVIEW_BYTES + 1).toLong(),
                    )
                ) {
                    is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(dl.message))
                    is RemoteFileResult.Ok -> {
                        val bytes = buffer.toByteArray()
                        val binary = bytes.take(8192).any { it == 0.toByte() }
                        val size = maxOf(totalSize, dl.value)
                        call.respond(
                            WorkspaceFileReadResponse(
                                botId = target.workspaceId,
                                path = reqPath,
                                content = if (binary) "" else String(bytes, Charsets.UTF_8),
                                sizeBytes = size,
                                truncated = capped.truncated || size > WorkspacePathGuard.MAX_PREVIEW_BYTES,
                                isBinary = binary,
                            ),
                        )
                    }
                }
                return@get
            }
            is FileTarget.Local -> {
                val resolved = withContext(Dispatchers.IO) {
                    WorkspacePathGuard.resolveSafe(target.rootDir, reqPath)
                }
                val botIdOut = target.id
        when (resolved) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val file = resolved.targetReal.toFile()
                if (!file.isFile) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val totalSize = file.length()
                        val toRead = totalSize.coerceAtMost(WorkspacePathGuard.MAX_PREVIEW_BYTES.toLong()).toInt()
                        val bytes = ByteArray(toRead)
                        var readTotal = 0
                        file.inputStream().use { input ->
                            while (readTotal < toRead) {
                                val r = input.read(bytes, readTotal, toRead - readTotal)
                                if (r < 0) break
                                readTotal += r
                            }
                        }
                        val slice = if (readTotal == bytes.size) bytes else bytes.copyOf(readTotal)
                        val mtimeMs = file.lastModified()
                        val binary = slice.take(8192).any { it == 0.toByte() }
                        if (binary) {
                            WorkspaceFileReadResponse(
                                botId = botIdOut,
                                path = resolved.relativePath,
                                content = "",
                                sizeBytes = totalSize,
                                truncated = false,
                                isBinary = true,
                                mtimeMs = mtimeMs,
                            )
                        } else {
                            WorkspaceFileReadResponse(
                                botId = botIdOut,
                                path = resolved.relativePath,
                                content = String(slice, Charsets.UTF_8),
                                sizeBytes = totalSize,
                                truncated = totalSize > WorkspacePathGuard.MAX_PREVIEW_BYTES,
                                isBinary = false,
                                mtimeMs = mtimeMs,
                            )
                        }
                    }
                }
                result.fold(
                    onSuccess = { call.respond(it) },
                    onFailure = { err ->
                        call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(err.message ?: "Unable to read file"))
                    },
                )
            }
        }
            }
        }
    }

    get("/v1/bots/{id}/files/raw") {
        val botId = call.parameters["id"].orEmpty()
        val reqPath = call.request.queryParameters["path"].orEmpty()
        val download = call.request.queryParameters["download"] == "1" ||
            call.request.queryParameters["download"].equals("true", ignoreCase = true)
        if (reqPath.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
            return@get
        }
        val target = resolveWorkspaceFileTarget(controller, botId)
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
            return@get
        }
        if (target is FileTarget.Remote) {
            if (WorkspacePathGuard.containsForbiddenSegment(reqPath)) {
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden path"))
                return@get
            }
            val stat = controller.remoteFileClient.stat(target.deviceId, target.remoteBotId, reqPath)
            val entry = (stat as? RemoteFileResult.Ok)?.value
            if (entry?.isDirectory == true) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                return@get
            }
            if (entry != null && entry.size > MAX_RAW_SERVE_BYTES) {
                call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
                return@get
            }
            val tmpFile = withContext(Dispatchers.IO) {
                Files.createTempFile("sora-remote-raw-", ".part").toFile()
            }
            try {
                val dl = withContext(Dispatchers.IO) {
                    tmpFile.outputStream().buffered().use { out ->
                        controller.remoteFileClient.downloadToStream(
                            deviceId = target.deviceId,
                            botId = target.remoteBotId,
                            remotePath = reqPath,
                            outputStream = out,
                            maxBytes = MAX_RAW_SERVE_BYTES + 1L,
                        )
                    }
                }
                when (dl) {
                    is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(dl.message))
                    is RemoteFileResult.Ok -> {
                        if (tmpFile.length() > MAX_RAW_SERVE_BYTES) {
                            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
                            return@get
                        }
                        val fileName = reqPath.substringAfterLast('/').ifBlank { "file" }
                        respondSafeRawFile(call, tmpFile, fileName, download)
                    }
                }
            } finally {
                runCatching { tmpFile.delete() }
            }
            return@get
        }
        val resolved = withContext(Dispatchers.IO) {
            WorkspacePathGuard.resolveSafe((target as FileTarget.Local).rootDir, reqPath)
        }
        when (resolved) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val file = resolved.targetReal.toFile()
                if (!file.isFile) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                if (file.length() > MAX_RAW_SERVE_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
                    return@get
                }
                if (!file.canRead()) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Unable to read file"))
                    return@get
                }
                respondSafeRawFile(call, file, file.name, download)
            }
        }
    }

    get("/v1/sessions/{sessionId}/artifact") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val rawPath = call.request.queryParameters["path"].orEmpty().trim()
        val rawArtifactId = call.request.queryParameters["artifactId"]?.trim()?.takeIf { it.isNotEmpty() }
        val download = call.request.queryParameters["download"] == "1" ||
            call.request.queryParameters["download"].equals("true", ignoreCase = true)
        if (sessionId.isEmpty() || (rawPath.isEmpty() && rawArtifactId == null)) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing sessionId or path"))
            return@get
        }
        if (rawPath.contains('\u0000') || (rawPath.isNotEmpty() && WorkspacePathGuard.containsForbiddenSegment(rawPath))) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden artifact path"))
            return@get
        }
        val archiveKey = parseArchiveSessionKey(sessionId)
        if (archiveKey != null) {
            val (botId, archiveId) = archiveKey
            val bot = findLocalOrRemoteBot(controller, botId)
            if (bot == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
                return@get
            }
            val remote = bot.remote
            if (remote != null) {
                val messages = when (
                    val res = controller.remoteBotAdminClient.readArchiveHistory(remote.deviceId, remote.botId, archiveId)
                ) {
                    is RemoteAdminResult.Error -> {
                        val status = when {
                            res.code == "not_found" -> HttpStatusCode.NotFound
                            res.code in setOf("not_connected", "disconnected", "unsupported", "capability_unsupported") ->
                                HttpStatusCode.Conflict
                            else -> HttpStatusCode.BadGateway
                        }
                        call.respond(status, ApiErrorResponse(res.message))
                        return@get
                    }
                    is RemoteAdminResult.Ok -> res.value
                }
                val match = findPresentedRemoteArtifact(messages, emptyList(), rawArtifactId, rawPath)
                if (match == null) {
                    call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Remote artifact not found or access denied"))
                    return@get
                }
                when (
                    val fetched = RemotePresentFetcher.fetch(
                        deviceId = remote.deviceId,
                        remoteBotId = remote.botId,
                        workspaceRoot = File(bot.cwd),
                        artifactId = match.artifactId ?: rawArtifactId,
                        path = match.path.ifEmpty { rawPath },
                        name = match.name,
                        expectedSize = match.sizeBytes,
                        remoteArtifactClient = controller.remoteArtifactClient,
                        remoteFileClient = controller.remoteFileClient,
                    )
                ) {
                    is RemoteArtifactResult.Ok -> {
                        if (fetched.file.length() > MAX_RAW_SERVE_BYTES) {
                            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Artifact exceeds 100 MB limit"))
                            return@get
                        }
                        respondSafeRawFile(call, fetched.file, match.name, download)
                    }
                    is RemoteArtifactResult.PeerUpgradeRequired -> {
                        call.respond(HttpStatusCode.Conflict, ApiErrorResponse("Remote device needs upgrade for artifacts"))
                    }
                    is RemoteArtifactResult.Error -> {
                        val status = when (fetched.code) {
                            "not_found" -> HttpStatusCode.NotFound
                            "peer_upgrade_required" -> HttpStatusCode.Conflict
                            else -> HttpStatusCode.BadGateway
                        }
                        call.respond(status, ApiErrorResponse(fetched.message))
                    }
                }
                return@get
            }
            val archivedMessages = runCatching { controller.runtimeHost.readArchivedHistory(bot.id, archiveId) }
                .getOrDefault(emptyList())
            val resolved = withContext(Dispatchers.IO) {
                resolveAuthorizedArtifactFile(
                    controller = controller,
                    sessionId = sessionId,
                    rawPath = rawPath,
                    overrideCwd = bot.cwd,
                    extraMessages = archivedMessages,
                )
            }
            if (resolved == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Artifact not found or access denied"))
                return@get
            }
            if (!resolved.isFile || !resolved.canRead()) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Artifact file is not readable"))
                return@get
            }
            if (resolved.length() > MAX_RAW_SERVE_BYTES) {
                call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Artifact exceeds 100 MB limit"))
                return@get
            }
            respondSafeRawFile(call, resolved, resolved.name, download)
            return@get
        }
        val sessionCwd = runCatching { controller.runtimeHost.sessionCwd(sessionId) }.getOrNull()
        if (!sessionCwd.isNullOrBlank() && controller.isRemoteCwd(sessionCwd)) {
            val target = controller.resolveRemoteTargetForCwd(sessionCwd)
            if (target == null || !target.isOnline()) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiErrorResponse("Remote bot is offline"))
                return@get
            }
            val messages = runCatching { controller.runtimeHost.history(sessionId) }
                .getOrDefault(emptyList())
                .ifEmpty {
                    runCatching {
                        controller.runtimeHost.sessionBranch(sessionId)?.second?.let(HistoryMapper::mapEntries)
                    }.getOrNull().orEmpty()
                }
            val liveTools = buildList {
                runCatching { controller.runtimeHost.liveRunSnapshot(sessionId)?.tools }.getOrNull()?.let(::addAll)
                RemoteSessionRegistry.activePassiveRun(sessionId)?.tools?.let(::addAll)
            }
            val match = findPresentedRemoteArtifact(messages, liveTools, rawArtifactId, rawPath)
            if (match == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Remote artifact not found or access denied"))
                return@get
            }
            when (
                val fetched = RemotePresentFetcher.fetch(
                    deviceId = target.deviceId,
                    remoteBotId = target.botId,
                    workspaceRoot = File(sessionCwd),
                    artifactId = match.artifactId ?: rawArtifactId,
                    path = match.path.ifEmpty { rawPath },
                    name = match.name,
                    expectedSize = match.sizeBytes,
                    remoteArtifactClient = controller.remoteArtifactClient,
                    remoteFileClient = controller.remoteFileClient,
                )
            ) {
                is RemoteArtifactResult.Ok -> {
                    if (fetched.file.length() > MAX_RAW_SERVE_BYTES) {
                        call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Artifact exceeds 100 MB limit"))
                        return@get
                    }
                    respondSafeRawFile(call, fetched.file, match.name, download)
                }
                is RemoteArtifactResult.PeerUpgradeRequired -> {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("Remote device needs upgrade for artifacts"))
                }
                is RemoteArtifactResult.Error -> {
                    val status = when (fetched.code) {
                        "not_found" -> HttpStatusCode.NotFound
                        "peer_upgrade_required" -> HttpStatusCode.Conflict
                        else -> HttpStatusCode.BadGateway
                    }
                    call.respond(status, ApiErrorResponse(fetched.message))
                }
            }
            return@get
        }
        val resolved = withContext(Dispatchers.IO) {
            resolveAuthorizedArtifactFile(controller, sessionId, rawPath)
        }
        if (resolved == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Artifact not found or access denied"))
            return@get
        }
        if (!resolved.isFile || !resolved.canRead()) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Artifact file is not readable"))
            return@get
        }
        if (resolved.length() > MAX_RAW_SERVE_BYTES) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Artifact exceeds 100 MB limit"))
            return@get
        }
        respondSafeRawFile(call, resolved, resolved.name, download)
    }

    post("/v1/bots/{id}/attachments") {
        val botId = call.parameters["id"].orEmpty()
        val req = call.receive<StageAttachmentRequest>()
        val cleanName = sanitizeAttachmentFileName(req.name)
        val rawB64 = req.dataBase64.substringAfter("base64,", req.dataBase64).trim()
        val maxEncodedLen = ((MAX_ATTACHMENT_BYTES + 2) / 3) * 4
        if (rawB64.length > maxEncodedLen) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 25 MB limit"))
            return@post
        }
        val decoded = try {
            if (rawB64.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(rawB64)
        } catch (_: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid base64 payload"))
            return@post
        }
        if (decoded.size > MAX_ATTACHMENT_BYTES) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 25 MB limit"))
            return@post
        }
        val mime = req.mimeType.trim().ifBlank { guessMimeForFileName(cleanName) }
        val kind = classifyAttachmentKind(mime, cleanName)
        val uniqueName = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(6)}-$cleanName"
        val relativePath = "$ATTACHMENTS_DIR_NAME/$uniqueName"

        val remote = controller.findRemoteBotByWorkspaceId(botId)
        if (remote != null) {
            val uploadRes = controller.remoteFileClient.uploadFromStream(
                deviceId = remote.deviceId,
                botId = remote.botId,
                remotePath = relativePath,
                inputStream = ByteArrayInputStream(decoded),
                totalBytes = decoded.size.toLong(),
                overwrite = true,
            )
            when (uploadRes) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(uploadRes.message))
                is RemoteFileResult.Ok -> {
                    call.respond(
                        HttpStatusCode.Created,
                        StagedAttachmentDto(
                            id = uniqueName,
                            name = cleanName,
                            mime = mime,
                            size = decoded.size.toLong(),
                            path = relativePath,
                            relativePath = relativePath,
                            kind = kind,
                        ),
                    )
                }
            }
            return@post
        }

        val bot = controller.botRegistry.findBotById(botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@post
        }
        val staged = withContext(Dispatchers.IO) {
            runCatching {
                val effectiveCwd = controller.groupCoordinator.resolveWorkingDirForLocalBot(bot.id, bot.cwd)
                val rootDir = File(effectiveCwd)
                val rootReal = rootDir.toPath().toRealPath()
                val attachDir = rootReal.resolve(ATTACHMENTS_DIR_NAME).toFile()
                if (!attachDir.exists()) attachDir.mkdirs()
                val attachDirReal = attachDir.toPath().toRealPath()
                if (!attachDirReal.startsWith(rootReal)) {
                    throw SecurityException("Attachments directory escapes workspace root")
                }
                val targetPath = attachDirReal.resolve(uniqueName).normalize()
                if (!targetPath.startsWith(attachDirReal)) {
                    throw SecurityException("Attachment path escapes attachments directory")
                }
                val targetFile = targetPath.toFile()
                writeBytesAtomically(targetFile, decoded)
                val finalReal = targetFile.toPath().toRealPath()
                if (!finalReal.startsWith(rootReal)) {
                    runCatching { targetFile.delete() }
                    throw SecurityException("Attachment target escapes workspace root")
                }
                StagedAttachmentDto(
                    id = uniqueName,
                    name = cleanName,
                    mime = mime,
                    size = decoded.size.toLong(),
                    path = finalReal.toString(),
                    relativePath = relativePath,
                    kind = kind,
                )
            }
        }
        staged.fold(
            onSuccess = { call.respond(HttpStatusCode.Created, it) },
            onFailure = { err ->
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Failed to stage attachment"))
            },
        )
    }

    post("/v1/bots/{id}/attachments/stream") {
        val botId = call.parameters["id"].orEmpty()
        val rawName = call.request.queryParameters["name"].orEmpty().ifBlank { "attachment" }
        val cleanName = sanitizeAttachmentFileName(rawName)
        val mime = call.request.queryParameters["mime"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: guessMimeForFileName(cleanName)
        val kind = classifyAttachmentKind(mime, cleanName)
        val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (contentLength != null && contentLength > MAX_STREAM_ATTACHMENT_BYTES) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 100 MB limit"))
            return@post
        }

        val remote = controller.findRemoteBotByWorkspaceId(botId)
        val bot = if (remote == null) controller.botRegistry.findBotById(botId) else null
        if (remote == null && bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@post
        }

        val uniqueName = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(6)}-$cleanName"
        val relativePath = "$ATTACHMENTS_DIR_NAME/$uniqueName"
        val channel = call.receiveChannel()

        if (remote != null) {
            val tmpFile = withContext(Dispatchers.IO) {
                Files.createTempFile("sora-remote-stage-", ".part").toFile()
            }
            try {
                var totalBytes = 0L
                var exceeded = false
                withContext(Dispatchers.IO) {
                    tmpFile.outputStream().buffered().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = channel.readAvailable(buf, 0, buf.size)
                            if (read < 0) break
                            if (read == 0) continue
                            totalBytes += read
                            if (totalBytes > MAX_STREAM_ATTACHMENT_BYTES) {
                                exceeded = true
                                break
                            }
                            out.write(buf, 0, read)
                        }
                    }
                }
                if (exceeded) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 100 MB limit"))
                    return@post
                }
                val uploadRes = withContext(Dispatchers.IO) {
                    FileInputStream(tmpFile).use { input ->
                        controller.remoteFileClient.uploadFromStream(
                            deviceId = remote.deviceId,
                            botId = remote.botId,
                            remotePath = relativePath,
                            inputStream = input,
                            totalBytes = totalBytes,
                            overwrite = true,
                        )
                    }
                }
                when (uploadRes) {
                    is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(uploadRes.message))
                    is RemoteFileResult.Ok -> {
                        call.respond(
                            HttpStatusCode.Created,
                            StagedAttachmentDto(
                                id = uniqueName,
                                name = cleanName,
                                mime = mime,
                                size = totalBytes,
                                path = relativePath,
                                relativePath = relativePath,
                                kind = kind,
                            ),
                        )
                    }
                }
            } finally {
                runCatching { tmpFile.delete() }
            }
            return@post
        }

        val localBot = bot!!
        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                val effectiveCwd = controller.groupCoordinator.resolveWorkingDirForLocalBot(localBot.id, localBot.cwd)
                val rootReal = File(effectiveCwd).toPath().toRealPath()
                val attachDir = rootReal.resolve(ATTACHMENTS_DIR_NAME).toFile()
                if (!attachDir.exists()) attachDir.mkdirs()
                val attachDirReal = attachDir.toPath().toRealPath()
                if (!attachDirReal.startsWith(rootReal)) {
                    throw SecurityException("Attachments directory escapes workspace root")
                }
                val targetPath = attachDirReal.resolve(uniqueName).normalize()
                if (!targetPath.startsWith(attachDirReal)) {
                    throw SecurityException("Attachment path escapes attachments directory")
                }
                val tmpPath = Files.createTempFile(attachDirReal, ".tmp-stream-", ".part")
                Triple(rootReal, targetPath, tmpPath)
            }
        }
        val (rootReal, targetPath, tmpPath) = prepared.getOrElse { err ->
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Failed to prepare attachment"))
            return@post
        }
        var totalBytes = 0L
        var exceeded = false
        try {
            withContext(Dispatchers.IO) {
                tmpPath.toFile().outputStream().buffered().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = channel.readAvailable(buf, 0, buf.size)
                        if (read < 0) break
                        if (read == 0) continue
                        totalBytes += read
                        if (totalBytes > MAX_STREAM_ATTACHMENT_BYTES) {
                            exceeded = true
                            break
                        }
                        out.write(buf, 0, read)
                    }
                }
            }
            if (exceeded) {
                call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 100 MB limit"))
                return@post
            }
            val finalReal = withContext(Dispatchers.IO) {
                try {
                    Files.move(
                        tmpPath,
                        targetPath,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmpPath, targetPath, StandardCopyOption.REPLACE_EXISTING)
                }
                val resolved = targetPath.toRealPath()
                if (!resolved.startsWith(rootReal)) {
                    runCatching { Files.deleteIfExists(targetPath) }
                    throw SecurityException("Attachment target escapes workspace root")
                }
                resolved
            }
            call.respond(
                HttpStatusCode.Created,
                StagedAttachmentDto(
                    id = uniqueName,
                    name = cleanName,
                    mime = mime,
                    size = totalBytes,
                    path = finalReal.toString(),
                    relativePath = relativePath,
                    kind = kind,
                ),
            )
        } catch (err: SecurityException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Failed to stage attachment"))
        } finally {
            runCatching { Files.deleteIfExists(tmpPath) }
        }
    }

    post("/v1/bots/{id}/attachments/folder") {
        val botId = call.parameters["id"].orEmpty()
        val req = call.receive<StageFolderAttachmentRequest>()
        val rawPath = req.path.trim()
        if (rawPath.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Folder path is required"))
            return@post
        }
        val dirFile = File(rawPath)
        val canonicalDir = runCatching { dirFile.toPath().toRealPath().toFile() }.getOrNull()
        if (canonicalDir == null || !canonicalDir.isDirectory) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Folder not found: $rawPath"))
            return@post
        }
        val folderName = sanitizeAttachmentFileName(canonicalDir.name.ifBlank { "folder" })
        val uniqueId = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(6)}-$folderName"

        val remote = controller.findRemoteBotByWorkspaceId(botId)
        if (remote != null) {
            val zipResult = withContext(Dispatchers.IO) {
                runCatching { zipFolderForRemote(canonicalDir, MAX_ATTACHMENT_BYTES) }
            }
            val zipBytes = zipResult.getOrElse { err ->
                val status = if (err is IllegalStateException && err.message?.contains("25 MB") == true) {
                    HttpStatusCode.PayloadTooLarge
                } else {
                    HttpStatusCode.BadRequest
                }
                call.respond(status, ApiErrorResponse(err.message ?: "Failed to package folder"))
                return@post
            }
            val zipName = "$folderName.zip"
            val relativePath = "$ATTACHMENTS_DIR_NAME/$uniqueId.zip"
            val uploadRes = controller.remoteFileClient.uploadFromStream(
                deviceId = remote.deviceId,
                botId = remote.botId,
                remotePath = relativePath,
                inputStream = ByteArrayInputStream(zipBytes),
                totalBytes = zipBytes.size.toLong(),
                overwrite = true,
            )
            when (uploadRes) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(uploadRes.message))
                is RemoteFileResult.Ok -> {
                    call.respond(
                        HttpStatusCode.Created,
                        StagedAttachmentDto(
                            id = "$uniqueId.zip",
                            name = zipName,
                            mime = "application/zip",
                            size = zipBytes.size.toLong(),
                            path = relativePath,
                            relativePath = relativePath,
                            kind = "folder",
                        ),
                    )
                }
            }
            return@post
        }

        val bot = controller.botRegistry.findBotById(botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@post
        }
        call.respond(
            HttpStatusCode.Created,
            StagedAttachmentDto(
                id = uniqueId,
                name = canonicalDir.name.ifBlank { folderName },
                mime = "inode/directory",
                size = 0L,
                path = canonicalDir.absolutePath,
                relativePath = canonicalDir.absolutePath,
                kind = "folder",
            ),
        )
    }

    post("/v1/bots/{id}/files/upload") {
        val botId = call.parameters["id"].orEmpty()
        val req = call.receive<UploadWorkspaceFileRequest>()
        val relTarget = req.path.trim().replace('\\', '/').trimStart('/')
        if (relTarget.isEmpty() || WorkspacePathGuard.containsForbiddenSegment(relTarget)) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty target path"))
            return@post
        }
        val rawB64 = req.dataBase64.substringAfter("base64,", req.dataBase64).trim()
        val maxEncodedLen = ((MAX_RAW_SERVE_BYTES + 2L) / 3L) * 4L
        if (rawB64.length.toLong() > maxEncodedLen) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 50 MB limit"))
            return@post
        }
        val bytes = try {
            if (rawB64.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(rawB64)
        } catch (_: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid base64 payload"))
            return@post
        }
        if (bytes.size.toLong() > MAX_RAW_SERVE_BYTES) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 50 MB limit"))
            return@post
        }
        val target = resolveWorkspaceFileTarget(controller, botId)
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
            return@post
        }
        if (target is FileTarget.Remote) {
            when (
                val up = controller.remoteFileClient.uploadFromStream(
                    deviceId = target.deviceId,
                    botId = target.remoteBotId,
                    remotePath = relTarget,
                    inputStream = ByteArrayInputStream(bytes),
                    totalBytes = bytes.size.toLong(),
                    overwrite = req.overwrite,
                )
            ) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(up.message))
                is RemoteFileResult.Ok -> call.respond(HttpStatusCode.Created, HealthResponse(ok = true))
            }
            return@post
        }
        val localRoot = (target as FileTarget.Local).rootDir
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeWriteTarget(localRoot, relTarget) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val targetFile = resolved.targetReal.toFile()
                if (targetFile.exists() && !req.overwrite) {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("File already exists"))
                    return@post
                }
                if (req.expectedMtimeMs != null && targetFile.exists() && targetFile.lastModified() != req.expectedMtimeMs) {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("File was modified externally"))
                    return@post
                }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        writeBytesAtomically(targetFile, bytes)
                        targetFile.lastModified()
                    }
                }
                res.fold(
                    onSuccess = { newMtime ->
                        call.respond(HttpStatusCode.Created, UploadWorkspaceFileResponse(ok = true, mtimeMs = newMtime))
                    },
                    onFailure = { err ->
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Upload failed"))
                    },
                )
            }
        }
    }

    post("/v1/bots/{id}/files/mkdir") {
        val botId = call.parameters["id"].orEmpty()
        val req = call.receive<WorkspaceMkdirRequest>()
        val relTarget = req.path.trim().replace('\\', '/').trimStart('/')
        if (relTarget.isEmpty() || WorkspacePathGuard.containsForbiddenSegment(relTarget)) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty directory path"))
            return@post
        }
        val target = resolveWorkspaceFileTarget(controller, botId)
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
            return@post
        }
        if (target is FileTarget.Remote) {
            when (val res = controller.remoteFileClient.mkdir(target.deviceId, target.remoteBotId, relTarget)) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(res.message))
                is RemoteFileResult.Ok -> call.respond(HttpStatusCode.Created, HealthResponse(ok = true))
            }
            return@post
        }
        val localRoot = (target as FileTarget.Local).rootDir
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeWriteTarget(localRoot, relTarget) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val created = withContext(Dispatchers.IO) {
                    runCatching {
                        Files.createDirectories(resolved.targetReal)
                    }
                }
                created.fold(
                    onSuccess = { call.respond(HttpStatusCode.Created, HealthResponse(ok = true)) },
                    onFailure = { err ->
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Failed to create folder"))
                    },
                )
            }
        }
    }

    post("/v1/bots/{id}/files/rename") {
        val botId = call.parameters["id"].orEmpty()
        val req = call.receive<WorkspaceRenameRequest>()
        val fromRel = req.from.trim().replace('\\', '/').trimStart('/')
        val toRel = req.to.trim().replace('\\', '/').trimStart('/')
        if (fromRel.isEmpty() || toRel.isEmpty() ||
            WorkspacePathGuard.containsForbiddenSegment(fromRel) ||
            WorkspacePathGuard.containsForbiddenSegment(toRel)
        ) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty path"))
            return@post
        }
        val target = resolveWorkspaceFileTarget(controller, botId)
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
            return@post
        }
        if (target is FileTarget.Remote) {
            when (val res = controller.remoteFileClient.rename(target.deviceId, target.remoteBotId, fromRel, toRel)) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(res.message))
                is RemoteFileResult.Ok -> call.respond(HealthResponse(ok = true))
            }
            return@post
        }
        val rootDir = (target as FileTarget.Local).rootDir
        val fromRes = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeNoFollow(rootDir, fromRel) }
        val toRes = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeWriteTarget(rootDir, toRel) }
        when {
            fromRes is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(fromRes.reason))
            fromRes is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(fromRes.reason))
            toRes is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(toRes.reason))
            toRes is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(toRes.reason))
            fromRes is WorkspacePathGuard.Resolution.Allowed && toRes is WorkspacePathGuard.Resolution.Allowed -> {
                if (fromRes.relativePath.isEmpty()) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Cannot rename workspace root"))
                    return@post
                }
                val moved = withContext(Dispatchers.IO) {
                    runCatching {
                        toRes.targetReal.parent?.let { Files.createDirectories(it) }
                        Files.move(fromRes.targetReal, toRes.targetReal)
                    }
                }
                moved.fold(
                    onSuccess = { call.respond(HealthResponse(ok = true)) },
                    onFailure = { err ->
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Rename failed"))
                    },
                )
            }
        }
    }

    delete("/v1/bots/{id}/files") {
        val botId = call.parameters["id"].orEmpty()
        val reqPath = call.request.queryParameters["path"].orEmpty().trim().replace('\\', '/').trimStart('/')
        val recursive = call.request.queryParameters["recursive"] == "true" ||
            call.request.queryParameters["recursive"] == "1"
        if (reqPath.isEmpty() || reqPath == "." || WorkspacePathGuard.containsForbiddenSegment(reqPath)) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty delete path"))
            return@delete
        }
        val target = resolveWorkspaceFileTarget(controller, botId)
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
            return@delete
        }
        if (target is FileTarget.Remote) {
            when (val res = controller.remoteFileClient.delete(target.deviceId, target.remoteBotId, reqPath, recursive)) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(res.message))
                is RemoteFileResult.Ok -> call.respond(HealthResponse(ok = true))
            }
            return@delete
        }
        val localRoot = (target as FileTarget.Local).rootDir
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeNoFollow(localRoot, reqPath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                if (resolved.relativePath.isEmpty() || resolved.targetReal == resolved.rootReal) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Cannot delete workspace root"))
                    return@delete
                }
                val isSym = Files.isSymbolicLink(resolved.targetReal)
                val file = resolved.targetReal.toFile()
                val deleted = withContext(Dispatchers.IO) {
                    runCatching {
                        if (!isSym && Files.isDirectory(resolved.targetReal, LinkOption.NOFOLLOW_LINKS)) {
                            if (!recursive && file.listFiles().orEmpty().isNotEmpty()) {
                                throw IllegalStateException("Directory is not empty")
                            }
                            deleteSafeRecursively(resolved.targetReal, resolved.rootReal)
                        } else {
                            Files.deleteIfExists(resolved.targetReal)
                        }
                    }
                }
                deleted.fold(
                    onSuccess = { call.respond(HealthResponse(ok = true)) },
                    onFailure = { err ->
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Delete failed"))
                    },
                )
            }
        }
    }

    get("/v1/bots/{id}/files/search") {
        val botId = call.parameters["id"].orEmpty()
        val query = call.request.queryParameters["q"].orEmpty().trim()
        val basePath = call.request.queryParameters["path"].orEmpty().trim()
        if (query.isEmpty()) {
            call.respond(WorkspaceSearchResponse(botId = botId, query = "", entries = emptyList()))
            return@get
        }
        val target = resolveWorkspaceFileTarget(controller, botId)
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Workspace not found: $botId"))
            return@get
        }
        if (target is FileTarget.Remote) {
            if (basePath.isNotEmpty() && WorkspacePathGuard.containsForbiddenSegment(basePath)) {
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden path"))
                return@get
            }
            when (val res = controller.remoteFileClient.list(target.deviceId, target.remoteBotId, basePath, query = query, limit = 200)) {
                is RemoteFileResult.Error -> call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(res.message))
                is RemoteFileResult.Ok -> {
                    val items = res.value.entries
                        .filterNot { WorkspacePathGuard.isDotGitSegment(it.name) || WorkspacePathGuard.containsForbiddenSegment(it.path) }
                        .map { item ->
                            WorkspaceFileEntryDto(
                                name = item.name,
                                path = item.path,
                                isDirectory = item.isDirectory,
                                sizeBytes = item.size,
                                modifiedAt = item.modifiedAt,
                            )
                        }
                    call.respond(WorkspaceSearchResponse(botId = target.workspaceId, query = query, entries = items))
                }
            }
            return@get
        }
        val localTarget = target as FileTarget.Local
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(localTarget.rootDir, basePath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val results = withContext(Dispatchers.IO) {
                    searchLocalWorkspace(resolved.rootReal, resolved.targetReal, query)
                }
                call.respond(WorkspaceSearchResponse(botId = localTarget.id, query = query, entries = results))
            }
        }
    }

    get("/v1/bots/{id}/git/status") {
        val botId = call.parameters["id"].orEmpty()
        val target = resolveWorkspaceFileTarget(controller, botId) as? FileTarget.Local
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Local workspace not found: $botId"))
            return@get
        }
        val status = withContext(Dispatchers.IO) { collectGitStatus(target.rootDir) }
        call.respond(status)
    }

    get("/v1/bots/{id}/git/diff") {
        val botId = call.parameters["id"].orEmpty()
        val target = resolveWorkspaceFileTarget(controller, botId) as? FileTarget.Local
        if (target == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Local workspace not found: $botId"))
            return@get
        }
        val rootDir = target.rootDir
        val reqPath = call.request.queryParameters["path"]?.trim()?.takeIf { it.isNotEmpty() }
        val staged = call.request.queryParameters["staged"] == "1" ||
            call.request.queryParameters["staged"].equals("true", ignoreCase = true)
        val safeRelPath = resolveSafeGitDiffPath(rootDir, reqPath) { statusCode, message ->
            call.respond(statusCode, ApiErrorResponse(message))
            return@get
        }
        val diffResp = withContext(Dispatchers.IO) { collectGitDiff(rootDir, safeRelPath, staged) }
        call.respond(diffResp)
    }
}

internal fun Route.installIndependentFsRoutes(controller: SoraController) {
    fun httpStatusForDeviceFileError(code: String): HttpStatusCode = when (code) {
        "not_found" -> HttpStatusCode.NotFound
        "permission_denied" -> HttpStatusCode.Forbidden
        "already_exists", "conflict" -> HttpStatusCode.Conflict
        "payload_too_large" -> HttpStatusCode.PayloadTooLarge
        "bad_request" -> HttpStatusCode.BadRequest
        else -> HttpStatusCode.BadGateway
    }

    fun resolveDevicePathOrNull(
        rawRoot: String?,
        rawPath: String?,
        allowEmptyBoth: Boolean = false,
    ): String? {
        val cleanRoot = rawRoot?.trim().orEmpty()
        val cleanPath = rawPath?.trim().orEmpty()
        if (cleanRoot.isEmpty() && cleanPath.isEmpty()) {
            return if (allowEmptyBoth) null else ""
        }
        val combined = when {
            cleanRoot.isEmpty() -> cleanPath
            cleanPath.isEmpty() || cleanPath == "." -> cleanRoot
            cleanPath.startsWith("/") || Regex("^[A-Za-z]:[/\\\\]").containsMatchIn(cleanPath) -> cleanPath
            else -> cleanRoot.trimEnd('/', '\\') + "/" + cleanPath.trimStart('/', '\\')
        }
        return io.github.sadami3066.sora.data.relay.RelayFrames.validateAbsoluteDevicePath(combined)
    }

    fun toRootRelativeOrAbsolute(entryAbsPath: String, rootPrefix: String): String {
        if (rootPrefix.isEmpty()) return entryAbsPath
        val normRoot = rootPrefix.trimEnd('/')
        if (entryAbsPath == normRoot) return ""
        val prefix = if (normRoot.isEmpty()) "/" else "$normRoot/"
        return if (entryAbsPath.startsWith(prefix)) entryAbsPath.removePrefix(prefix) else entryAbsPath
    }

    fun isAbsoluteDevicePathLike(path: String?): Boolean {
        val clean = path?.trim().orEmpty()
        if (clean.isEmpty()) return false
        return clean.startsWith("/") || (clean.length >= 3 && clean[0].isLetter() && clean[1] == ':' && (clean[2] == '/' || clean[2] == '\\'))
    }

    fun isDeviceMode(deviceId: String?, root: String?, path: String? = null): Boolean {
        val hasRemoteDevice = !deviceId.isNullOrBlank() && !controller.isLocalDeviceTarget(deviceId)
        val hasExplicitLocalDevice = !deviceId.isNullOrBlank() && controller.isLocalDeviceTarget(deviceId)
        return hasRemoteDevice ||
            (hasExplicitLocalDevice && root.isNullOrBlank()) ||
            (deviceId.isNullOrBlank() && root.isNullOrBlank() && isAbsoluteDevicePathLike(path))
    }

    fun parseRootOrNull(rawRoot: String?): Pair<File?, Pair<HttpStatusCode, String>?> {
        val clean = rawRoot?.trim().orEmpty()
        if (clean.isEmpty()) {
            return null to (HttpStatusCode.BadRequest to "Missing root parameter")
        }
        val dir = File(clean)
        if (!dir.isAbsolute) {
            return null to (HttpStatusCode.BadRequest to "Root path must be absolute")
        }
        val existsDir = runCatching { dir.isDirectory && dir.toPath().toRealPath().toFile().isDirectory }.getOrDefault(false)
        if (!existsDir) {
            return null to (HttpStatusCode.NotFound to "Directory does not exist: $clean")
        }
        return dir to null
    }

    get("/v1/fs/roots") {
        val deviceId = call.request.queryParameters["deviceId"]?.trim()
        if (controller.isLocalDeviceTarget(deviceId)) {
            val roots = withContext(Dispatchers.IO) { controller.deviceFileSystemHandler.roots() }
            call.respond(
                DeviceFsRootsResponse(
                    deviceId = controller.currentSelfDeviceId(),
                    roots = roots.map { DeviceFsRootDto(it.id, it.label, it.path, it.kind) },
                ),
            )
            return@get
        }
        when (val res = controller.remoteFileClient.deviceRoots(deviceId!!)) {
            is RemoteFileResult.Ok -> {
                call.respond(
                    DeviceFsRootsResponse(
                        deviceId = deviceId,
                        roots = res.value.map { DeviceFsRootDto(it.id, it.label, it.path, it.kind) },
                    ),
                )
            }
            is RemoteFileResult.Error -> {
                call.respond(httpStatusForDeviceFileError(res.code), ApiErrorResponse(res.message))
            }
        }
    }

    get("/v1/fs/list") {
        val deviceId = call.request.queryParameters["deviceId"]?.trim()
        val rawRoot = call.request.queryParameters["root"]?.trim().orEmpty()
        val reqPath = call.request.queryParameters["path"].orEmpty()
        if (isDeviceMode(deviceId, rawRoot, reqPath)) {
            val normalizedRoot = rawRoot.takeIf { it.isNotEmpty() }?.let {
                runCatching { io.github.sadami3066.sora.data.relay.RelayFrames.validateAbsoluteDevicePath(it) }.getOrNull()
            } ?: ""
            val targetPath = try {
                resolveDevicePathOrNull(rawRoot, reqPath, allowEmptyBoth = true)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@get
            }
            if (controller.isLocalDeviceTarget(deviceId)) {
                runCatching {
                    withContext(Dispatchers.IO) { controller.deviceFileSystemHandler.list(targetPath) }
                }.fold(
                    onSuccess = { (listedPath, items) ->
                        call.respond(
                            FsListResponse(
                                root = normalizedRoot.ifEmpty { listedPath },
                                path = if (normalizedRoot.isEmpty()) listedPath else toRootRelativeOrAbsolute(listedPath, normalizedRoot),
                                entries = items.map {
                                    WorkspaceFileEntryDto(
                                        name = it.name,
                                        path = toRootRelativeOrAbsolute(it.path, normalizedRoot),
                                        isDirectory = it.type == "directory",
                                        sizeBytes = it.size,
                                        modifiedAt = it.modifiedAt,
                                    )
                                },
                            ),
                        )
                    },
                    onFailure = { e ->
                        val status = if (e is io.github.sadami3066.sora.data.relay.RemoteFileException) {
                            httpStatusForDeviceFileError(e.code)
                        } else {
                            HttpStatusCode.BadRequest
                        }
                        call.respond(status, ApiErrorResponse(e.message ?: "Failed to list directory"))
                    },
                )
                return@get
            }
            when (val res = controller.remoteFileClient.listDevice(deviceId!!, targetPath)) {
                is RemoteFileResult.Ok -> {
                    val listedPath = res.value.path
                    call.respond(
                        FsListResponse(
                            root = normalizedRoot.ifEmpty { listedPath },
                            path = if (normalizedRoot.isEmpty()) listedPath else toRootRelativeOrAbsolute(listedPath, normalizedRoot),
                            entries = res.value.entries.map {
                                WorkspaceFileEntryDto(
                                    name = it.name,
                                    path = toRootRelativeOrAbsolute(it.path, normalizedRoot),
                                    isDirectory = it.isDirectory,
                                    sizeBytes = it.size,
                                    modifiedAt = it.modifiedAt,
                                )
                            },
                        ),
                    )
                }
                is RemoteFileResult.Error -> {
                    call.respond(httpStatusForDeviceFileError(res.code), ApiErrorResponse(res.message))
                }
            }
            return@get
        }

        val (rootDir, err) = parseRootOrNull(rawRoot)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@get
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(rootDir, reqPath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val dir = resolved.targetReal.toFile()
                if (!dir.isDirectory) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a directory"))
                    return@get
                }
                val entries = withContext(Dispatchers.IO) { listLocalDirectoryEntries(resolved.rootReal, dir) }
                call.respond(
                    FsListResponse(
                        root = resolved.rootReal.toString(),
                        path = resolved.relativePath,
                        entries = entries,
                    ),
                )
            }
        }
    }

    get("/v1/fs/read") {
        val deviceId = call.request.queryParameters["deviceId"]?.trim()
        val rawRoot = call.request.queryParameters["root"]?.trim().orEmpty()
        val reqPath = call.request.queryParameters["path"].orEmpty()
        if (isDeviceMode(deviceId, rawRoot, reqPath)) {
            val targetPath = try {
                resolveDevicePathOrNull(rawRoot, reqPath, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@get
            }.orEmpty()
            if (targetPath.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
                return@get
            }
            if (controller.isLocalDeviceTarget(deviceId)) {
                val file = File(targetPath)
                if (!file.exists()) {
                    call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Path not found: $targetPath"))
                    return@get
                }
                if (!file.isFile) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                val preview = withContext(Dispatchers.IO) { readLocalFilePreview(file) }
                call.respond(
                    FsReadResponse(
                        root = rawRoot.ifEmpty { targetPath.substringBeforeLast('/').ifEmpty { "/" } },
                        path = reqPath,
                        content = preview.content,
                        sizeBytes = preview.sizeBytes,
                        truncated = preview.truncated,
                        isBinary = preview.isBinary,
                        mtimeMs = preview.mtimeMs,
                    ),
                )
                return@get
            }
            when (val stat = controller.remoteFileClient.statDevice(deviceId!!, targetPath)) {
                is RemoteFileResult.Error -> {
                    call.respond(httpStatusForDeviceFileError(stat.code), ApiErrorResponse(stat.message))
                }
                is RemoteFileResult.Ok -> {
                    val item = stat.value
                    if (item.isDirectory) {
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                        return@get
                    }
                    when (val bytesRes = controller.remoteFileClient.readDeviceBytes(deviceId, targetPath, WorkspacePathGuard.MAX_PREVIEW_BYTES.toLong())) {
                        is RemoteFileResult.Error -> {
                            call.respond(httpStatusForDeviceFileError(bytesRes.code), ApiErrorResponse(bytesRes.message))
                        }
                        is RemoteFileResult.Ok -> {
                            val bytes = bytesRes.value
                            val isBinary = bytes.take(8192).any { it == 0.toByte() }
                            call.respond(
                                FsReadResponse(
                                    root = rawRoot.ifEmpty { targetPath.substringBeforeLast('/').ifEmpty { "/" } },
                                    path = reqPath,
                                    content = if (isBinary) "" else String(bytes, Charsets.UTF_8),
                                    sizeBytes = item.size,
                                    truncated = item.size > bytes.size,
                                    isBinary = isBinary,
                                    mtimeMs = item.modifiedAt,
                                ),
                            )
                        }
                    }
                }
            }
            return@get
        }

        val (rootDir, err) = parseRootOrNull(rawRoot)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@get
        }
        if (reqPath.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
            return@get
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(rootDir, reqPath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val file = resolved.targetReal.toFile()
                if (!file.isFile) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val preview = readLocalFilePreview(file)
                        FsReadResponse(
                            root = resolved.rootReal.toString(),
                            path = resolved.relativePath,
                            content = preview.content,
                            sizeBytes = preview.sizeBytes,
                            truncated = preview.truncated,
                            isBinary = preview.isBinary,
                            mtimeMs = preview.mtimeMs,
                        )
                    }
                }
                result.fold(
                    onSuccess = { call.respond(it) },
                    onFailure = { e -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(e.message ?: "Unable to read file")) },
                )
            }
        }
    }

    get("/v1/fs/raw") {
        val deviceId = call.request.queryParameters["deviceId"]?.trim()
        val rawRoot = call.request.queryParameters["root"]?.trim().orEmpty()
        val reqPath = call.request.queryParameters["path"].orEmpty()
        val download = call.request.queryParameters["download"] == "1" ||
            call.request.queryParameters["download"].equals("true", ignoreCase = true)
        if (isDeviceMode(deviceId, rawRoot, reqPath)) {
            val targetPath = try {
                resolveDevicePathOrNull(rawRoot, reqPath, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@get
            }.orEmpty()
            if (targetPath.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
                return@get
            }
            if (controller.isLocalDeviceTarget(deviceId)) {
                val file = File(targetPath)
                if (!file.exists()) {
                    call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Path not found: $targetPath"))
                    return@get
                }
                if (!file.isFile) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                if (file.length() > MAX_RAW_SERVE_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
                    return@get
                }
                respondSafeRawFile(call, file, file.name, download)
                return@get
            }
            when (val stat = controller.remoteFileClient.statDevice(deviceId!!, targetPath)) {
                is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(stat.code), ApiErrorResponse(stat.message))
                is RemoteFileResult.Ok -> {
                    if (stat.value.isDirectory) {
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                        return@get
                    }
                    when (val bytesRes = controller.remoteFileClient.readDeviceBytes(deviceId, targetPath)) {
                        is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(bytesRes.code), ApiErrorResponse(bytesRes.message))
                        is RemoteFileResult.Ok -> respondSafeRawBytes(call, bytesRes.value, stat.value.name, download)
                    }
                }
            }
            return@get
        }

        val (rootDir, err) = parseRootOrNull(rawRoot)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@get
        }
        if (reqPath.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
            return@get
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(rootDir, reqPath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val file = resolved.targetReal.toFile()
                if (!file.isFile) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Path is not a file"))
                    return@get
                }
                if (file.length() > MAX_RAW_SERVE_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
                    return@get
                }
                if (!file.canRead()) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Unable to read file"))
                    return@get
                }
                respondSafeRawFile(call, file, file.name, download)
            }
        }
    }

    post("/v1/fs/upload") {
        val req = call.receive<FsUploadRequest>()
        val rawB64 = req.dataBase64.substringAfter("base64,", req.dataBase64).trim()
        val maxEncodedLen = ((MAX_RAW_SERVE_BYTES + 2L) / 3L) * 4L
        if (rawB64.length.toLong() > maxEncodedLen) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
            return@post
        }
        val bytes = try {
            if (rawB64.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(rawB64)
        } catch (_: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid base64 payload"))
            return@post
        }
        if (bytes.size.toLong() > MAX_RAW_SERVE_BYTES) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("File exceeds 100 MB limit"))
            return@post
        }
        if (isDeviceMode(req.deviceId, req.root, req.path)) {
            val targetPath = try {
                resolveDevicePathOrNull(req.root, req.path, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@post
            }.orEmpty()
            if (targetPath.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
                return@post
            }
            if (controller.isLocalDeviceTarget(req.deviceId)) {
                val targetFile = File(targetPath)
                if (targetFile.exists() && !req.overwrite) {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("File already exists"))
                    return@post
                }
                if (req.expectedMtimeMs != null && targetFile.exists() && targetFile.lastModified() != req.expectedMtimeMs) {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("File was modified externally"))
                    return@post
                }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        writeBytesAtomically(targetFile, bytes)
                        targetFile.lastModified()
                    }
                }
                res.fold(
                    onSuccess = { call.respond(HttpStatusCode.Created, UploadWorkspaceFileResponse(ok = true, mtimeMs = it)) },
                    onFailure = { e -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Upload failed")) },
                )
                return@post
            }
            when (
                val up = controller.remoteFileClient.uploadDeviceFromStream(
                    deviceId = req.deviceId!!,
                    remotePath = targetPath,
                    inputStream = ByteArrayInputStream(bytes),
                    totalBytes = bytes.size.toLong(),
                    overwrite = req.overwrite,
                )
            ) {
                is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(up.code), ApiErrorResponse(up.message))
                is RemoteFileResult.Ok -> {
                    val mtime = (controller.remoteFileClient.statDevice(req.deviceId, targetPath) as? RemoteFileResult.Ok)?.value?.modifiedAt
                    call.respond(HttpStatusCode.Created, UploadWorkspaceFileResponse(ok = true, mtimeMs = mtime))
                }
            }
            return@post
        }

        val (rootDir, err) = parseRootOrNull(req.root)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@post
        }
        val relTarget = req.path.trim().replace('\\', '/').trimStart('/')
        if (relTarget.isEmpty() || WorkspacePathGuard.containsForbiddenSegment(relTarget)) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty target path"))
            return@post
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeWriteTarget(rootDir, relTarget) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val targetFile = resolved.targetReal.toFile()
                if (targetFile.exists() && !req.overwrite) {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("File already exists"))
                    return@post
                }
                if (req.expectedMtimeMs != null && targetFile.exists() && targetFile.lastModified() != req.expectedMtimeMs) {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("File was modified externally"))
                    return@post
                }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        writeBytesAtomically(targetFile, bytes)
                        targetFile.lastModified()
                    }
                }
                res.fold(
                    onSuccess = { newMtime ->
                        call.respond(HttpStatusCode.Created, UploadWorkspaceFileResponse(ok = true, mtimeMs = newMtime))
                    },
                    onFailure = { e ->
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Upload failed"))
                    },
                )
            }
        }
    }

    post("/v1/fs/mkdir") {
        val req = call.receive<FsMkdirRequest>()
        if (isDeviceMode(req.deviceId, req.root, req.path)) {
            val targetPath = try {
                resolveDevicePathOrNull(req.root, req.path, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@post
            }.orEmpty()
            if (targetPath.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
                return@post
            }
            if (controller.isLocalDeviceTarget(req.deviceId)) {
                runCatching { withContext(Dispatchers.IO) { controller.deviceFileSystemHandler.mkdir(targetPath) } }.fold(
                    onSuccess = { call.respond(HttpStatusCode.Created, HealthResponse(ok = true)) },
                    onFailure = { e ->
                        val status = if (e is io.github.sadami3066.sora.data.relay.RemoteFileException) {
                            httpStatusForDeviceFileError(e.code)
                        } else {
                            HttpStatusCode.BadRequest
                        }
                        call.respond(status, ApiErrorResponse(e.message ?: "Failed to create folder"))
                    },
                )
                return@post
            }
            when (val res = controller.remoteFileClient.mkdirDevice(req.deviceId!!, targetPath)) {
                is RemoteFileResult.Ok -> call.respond(HttpStatusCode.Created, HealthResponse(ok = true))
                is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(res.code), ApiErrorResponse(res.message))
            }
            return@post
        }

        val (rootDir, err) = parseRootOrNull(req.root)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@post
        }
        val relTarget = req.path.trim().replace('\\', '/').trimStart('/')
        if (relTarget.isEmpty() || WorkspacePathGuard.containsForbiddenSegment(relTarget)) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty directory path"))
            return@post
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeWriteTarget(rootDir, relTarget) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val created = withContext(Dispatchers.IO) {
                    runCatching { Files.createDirectories(resolved.targetReal) }
                }
                created.fold(
                    onSuccess = { call.respond(HttpStatusCode.Created, HealthResponse(ok = true)) },
                    onFailure = { e -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Failed to create folder")) },
                )
            }
        }
    }

    post("/v1/fs/rename") {
        val req = call.receive<FsRenameRequest>()
        if (isDeviceMode(req.deviceId, req.root, req.from)) {
            val fromPath = try {
                resolveDevicePathOrNull(req.root, req.from, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@post
            }.orEmpty()
            val toPath = try {
                resolveDevicePathOrNull(req.root, req.to, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@post
            }.orEmpty()
            if (fromPath.isEmpty() || toPath.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing from/to path"))
                return@post
            }
            if (controller.isLocalDeviceTarget(req.deviceId)) {
                runCatching { withContext(Dispatchers.IO) { controller.deviceFileSystemHandler.rename(fromPath, toPath) } }.fold(
                    onSuccess = { call.respond(HealthResponse(ok = true)) },
                    onFailure = { e ->
                        val status = if (e is io.github.sadami3066.sora.data.relay.RemoteFileException) {
                            httpStatusForDeviceFileError(e.code)
                        } else {
                            HttpStatusCode.BadRequest
                        }
                        call.respond(status, ApiErrorResponse(e.message ?: "Rename failed"))
                    },
                )
                return@post
            }
            when (val res = controller.remoteFileClient.renameDevice(req.deviceId!!, fromPath, toPath)) {
                is RemoteFileResult.Ok -> call.respond(HealthResponse(ok = true))
                is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(res.code), ApiErrorResponse(res.message))
            }
            return@post
        }

        val (rootDir, err) = parseRootOrNull(req.root)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@post
        }
        val fromRel = req.from.trim().replace('\\', '/').trimStart('/')
        val toRel = req.to.trim().replace('\\', '/').trimStart('/')
        if (fromRel.isEmpty() || toRel.isEmpty() ||
            WorkspacePathGuard.containsForbiddenSegment(fromRel) ||
            WorkspacePathGuard.containsForbiddenSegment(toRel)
        ) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty path"))
            return@post
        }
        val fromRes = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeNoFollow(rootDir, fromRel) }
        val toRes = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeWriteTarget(rootDir, toRel) }
        when {
            fromRes is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(fromRes.reason))
            fromRes is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(fromRes.reason))
            toRes is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(toRes.reason))
            toRes is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(toRes.reason))
            fromRes is WorkspacePathGuard.Resolution.Allowed && toRes is WorkspacePathGuard.Resolution.Allowed -> {
                if (fromRes.relativePath.isEmpty()) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Cannot rename workspace root"))
                    return@post
                }
                val moved = withContext(Dispatchers.IO) {
                    runCatching {
                        toRes.targetReal.parent?.let { Files.createDirectories(it) }
                        Files.move(fromRes.targetReal, toRes.targetReal)
                    }
                }
                moved.fold(
                    onSuccess = { call.respond(HealthResponse(ok = true)) },
                    onFailure = { e -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Rename failed")) },
                )
            }
        }
    }

    delete("/v1/fs") {
        val deviceId = call.request.queryParameters["deviceId"]?.trim()
        val rawRoot = call.request.queryParameters["root"]?.trim().orEmpty()
        val rawReqPath = call.request.queryParameters["path"].orEmpty()
        val recursive = call.request.queryParameters["recursive"] == "true" ||
            call.request.queryParameters["recursive"] == "1"
        if (isDeviceMode(deviceId, rawRoot, rawReqPath)) {
            val targetPath = try {
                resolveDevicePathOrNull(rawRoot, rawReqPath, allowEmptyBoth = false)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@delete
            }.orEmpty()
            if (targetPath.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing path parameter"))
                return@delete
            }
            if (controller.isLocalDeviceTarget(deviceId)) {
                runCatching { withContext(Dispatchers.IO) { controller.deviceFileSystemHandler.delete(targetPath, recursive) } }.fold(
                    onSuccess = { call.respond(HealthResponse(ok = true)) },
                    onFailure = { e ->
                        val status = if (e is io.github.sadami3066.sora.data.relay.RemoteFileException) {
                            httpStatusForDeviceFileError(e.code)
                        } else {
                            HttpStatusCode.BadRequest
                        }
                        call.respond(status, ApiErrorResponse(e.message ?: "Delete failed"))
                    },
                )
                return@delete
            }
            when (val res = controller.remoteFileClient.deleteDevice(deviceId!!, targetPath, recursive)) {
                is RemoteFileResult.Ok -> call.respond(HealthResponse(ok = true))
                is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(res.code), ApiErrorResponse(res.message))
            }
            return@delete
        }

        val (rootDir, err) = parseRootOrNull(rawRoot)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@delete
        }
        val reqPath = rawReqPath.trim().replace('\\', '/').trimStart('/')
        if (reqPath.isEmpty() || reqPath == "." || WorkspacePathGuard.containsForbiddenSegment(reqPath)) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden or empty delete path"))
            return@delete
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafeNoFollow(rootDir, reqPath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                if (resolved.relativePath.isEmpty() || resolved.targetReal == resolved.rootReal) {
                    call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Cannot delete workspace root"))
                    return@delete
                }
                val isSym = Files.isSymbolicLink(resolved.targetReal)
                val file = resolved.targetReal.toFile()
                val deleted = withContext(Dispatchers.IO) {
                    runCatching {
                        if (!isSym && Files.isDirectory(resolved.targetReal, LinkOption.NOFOLLOW_LINKS)) {
                            if (!recursive && file.listFiles().orEmpty().isNotEmpty()) {
                                throw IllegalStateException("Directory is not empty")
                            }
                            deleteSafeRecursively(resolved.targetReal, resolved.rootReal)
                        } else {
                            Files.deleteIfExists(resolved.targetReal)
                        }
                    }
                }
                deleted.fold(
                    onSuccess = { call.respond(HealthResponse(ok = true)) },
                    onFailure = { e -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Delete failed")) },
                )
            }
        }
    }

    get("/v1/fs/search") {
        val deviceId = call.request.queryParameters["deviceId"]?.trim()
        val rawRoot = call.request.queryParameters["root"]?.trim().orEmpty()
        val query = call.request.queryParameters["q"].orEmpty().trim()
        val basePath = call.request.queryParameters["path"].orEmpty().trim()
        if (isDeviceMode(deviceId, rawRoot, basePath)) {
            val normalizedRoot = rawRoot.takeIf { it.isNotEmpty() }?.let {
                runCatching { io.github.sadami3066.sora.data.relay.RelayFrames.validateAbsoluteDevicePath(it) }.getOrNull()
            } ?: ""
            if (query.isEmpty()) {
                call.respond(FsSearchResponse(root = normalizedRoot, query = "", entries = emptyList()))
                return@get
            }
            val targetPath = try {
                resolveDevicePathOrNull(rawRoot, basePath, allowEmptyBoth = true)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Invalid path"))
                return@get
            }
            if (controller.isLocalDeviceTarget(deviceId)) {
                runCatching {
                    withContext(Dispatchers.IO) { controller.deviceFileSystemHandler.list(targetPath, query = query, limit = 200) }
                }.fold(
                    onSuccess = { (listedPath, items) ->
                        call.respond(
                            FsSearchResponse(
                                root = normalizedRoot.ifEmpty { listedPath },
                                query = query,
                                entries = items.map {
                                    WorkspaceFileEntryDto(
                                        name = it.name,
                                        path = toRootRelativeOrAbsolute(it.path, normalizedRoot),
                                        isDirectory = it.type == "directory",
                                        sizeBytes = it.size,
                                        modifiedAt = it.modifiedAt,
                                    )
                                },
                            ),
                        )
                    },
                    onFailure = { e -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(e.message ?: "Search failed")) },
                )
                return@get
            }
            when (val res = controller.remoteFileClient.listDevice(deviceId!!, targetPath, query = query, limit = 200)) {
                is RemoteFileResult.Ok -> {
                    call.respond(
                        FsSearchResponse(
                            root = normalizedRoot.ifEmpty { res.value.path },
                            query = query,
                            entries = res.value.entries.map {
                                WorkspaceFileEntryDto(
                                    name = it.name,
                                    path = toRootRelativeOrAbsolute(it.path, normalizedRoot),
                                    isDirectory = it.isDirectory,
                                    sizeBytes = it.size,
                                    modifiedAt = it.modifiedAt,
                                )
                            },
                        ),
                    )
                }
                is RemoteFileResult.Error -> call.respond(httpStatusForDeviceFileError(res.code), ApiErrorResponse(res.message))
            }
            return@get
        }

        val (rootDir, err) = parseRootOrNull(rawRoot)
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@get
        }
        if (query.isEmpty()) {
            call.respond(FsSearchResponse(root = rootDir.absolutePath, query = "", entries = emptyList()))
            return@get
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(rootDir, basePath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val results = withContext(Dispatchers.IO) {
                    searchLocalWorkspace(resolved.rootReal, resolved.targetReal, query)
                }
                call.respond(FsSearchResponse(root = resolved.rootReal.toString(), query = query, entries = results))
            }
        }
    }

    get("/v1/fs/git/status") {
        val (rootDir, err) = parseRootOrNull(call.request.queryParameters["root"])
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@get
        }
        call.respond(withContext(Dispatchers.IO) { collectGitStatus(rootDir) })
    }

    get("/v1/fs/git/diff") {
        val (rootDir, err) = parseRootOrNull(call.request.queryParameters["root"])
        if (rootDir == null) {
            call.respond(err!!.first, ApiErrorResponse(err.second))
            return@get
        }
        val reqPath = call.request.queryParameters["path"]?.trim()?.takeIf { it.isNotEmpty() }
        val staged = call.request.queryParameters["staged"] == "1" ||
            call.request.queryParameters["staged"].equals("true", ignoreCase = true)
        val safeRelPath = resolveSafeGitDiffPath(rootDir, reqPath) { statusCode, message ->
            call.respond(statusCode, ApiErrorResponse(message))
            return@get
        }
        call.respond(withContext(Dispatchers.IO) { collectGitDiff(rootDir, safeRelPath, staged) })
    }
}

private data class LocalFilePreview(
    val content: String,
    val sizeBytes: Long,
    val truncated: Boolean,
    val isBinary: Boolean,
    val mtimeMs: Long,
)

private fun listLocalDirectoryEntries(rootReal: Path, dir: File): List<WorkspaceFileEntryDto> =
    dir.listFiles().orEmpty()
        .mapNotNull { child ->
            if (WorkspacePathGuard.isDotGitSegment(child.name)) return@mapNotNull null
            val childReal = runCatching { child.toPath().toRealPath() }.getOrNull() ?: return@mapNotNull null
            if (!childReal.startsWith(rootReal)) return@mapNotNull null
            val rel = rootReal.relativize(childReal).toString().replace('\\', '/')
            if (WorkspacePathGuard.containsForbiddenSegment(rel)) return@mapNotNull null
            WorkspaceFileEntryDto(
                name = child.name,
                path = rel,
                isDirectory = child.isDirectory,
                sizeBytes = if (child.isFile) child.length() else 0L,
                modifiedAt = child.lastModified(),
            )
        }
        .sortedWith(compareByDescending<WorkspaceFileEntryDto> { it.isDirectory }.thenBy { it.name.lowercase() })

private fun readLocalFilePreview(file: File): LocalFilePreview {
    val totalSize = file.length()
    val toRead = totalSize.coerceAtMost(WorkspacePathGuard.MAX_PREVIEW_BYTES.toLong()).toInt()
    val bytes = ByteArray(toRead)
    var readTotal = 0
    file.inputStream().use { input ->
        while (readTotal < toRead) {
            val r = input.read(bytes, readTotal, toRead - readTotal)
            if (r < 0) break
            readTotal += r
        }
    }
    val slice = if (readTotal == bytes.size) bytes else bytes.copyOf(readTotal)
    val mtimeMs = file.lastModified()
    val binary = slice.take(8192).any { it == 0.toByte() }
    return if (binary) {
        LocalFilePreview(
            content = "",
            sizeBytes = totalSize,
            truncated = false,
            isBinary = true,
            mtimeMs = mtimeMs,
        )
    } else {
        LocalFilePreview(
            content = String(slice, Charsets.UTF_8),
            sizeBytes = totalSize,
            truncated = totalSize > WorkspacePathGuard.MAX_PREVIEW_BYTES,
            isBinary = false,
            mtimeMs = mtimeMs,
        )
    }
}

private fun collectGitStatus(rootDir: File): GitStatusResponse {
    if (!rootDir.isDirectory) return GitStatusResponse(isGitRepo = false)
    val (code, out) = WorkspacePathGuard.runGit(rootDir, listOf("status", "--porcelain=v1", "-b", "--", "."))
    if (code != 0) return GitStatusResponse(isGitRepo = false)
    val lines = out.lines().filter { it.isNotEmpty() }
    val branch = lines.firstOrNull()?.takeIf { it.startsWith("## ") }
        ?.removePrefix("## ")
        ?.substringBefore("...")
        ?.trim()
    val files = lines.dropWhile { it.startsWith("## ") }.mapNotNull { line ->
        if (line.length < 4) return@mapNotNull null
        val x = line[0].toString().trim()
        val y = line[1].toString().trim()
        val rawPath = line.substring(3).trim()
        val cleanPath = rawPath.substringAfter(" -> ", rawPath).trim('"')
        if (WorkspacePathGuard.containsForbiddenSegment(cleanPath)) return@mapNotNull null
        GitChangedFileDto(path = cleanPath, indexStatus = x, workTreeStatus = y)
    }
    return GitStatusResponse(isGitRepo = true, branch = branch, files = files)
}

private suspend inline fun resolveSafeGitDiffPath(
    rootDir: File,
    reqPath: String?,
    onReject: (HttpStatusCode, String) -> Unit,
): String? {
    if (reqPath == null) return null
    return when (val res = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(rootDir, reqPath) }) {
        is WorkspacePathGuard.Resolution.Forbidden -> {
            onReject(HttpStatusCode.Forbidden, res.reason)
            null
        }
        is WorkspacePathGuard.Resolution.NotFound -> {
            val cleaned = reqPath.replace('\\', '/').trimStart('/')
            if (cleaned.startsWith("-") ||
                cleaned.startsWith(":") ||
                WorkspacePathGuard.containsForbiddenSegment(cleaned)
            ) {
                onReject(HttpStatusCode.Forbidden, "Invalid diff path")
                null
            } else {
                cleaned
            }
        }
        is WorkspacePathGuard.Resolution.Allowed -> res.relativePath
    }
}

private fun collectGitDiff(rootDir: File, safeRelPath: String?, staged: Boolean = false): GitDiffResponse {
    val targetSpec = safeRelPath ?: "."
    val args = if (staged) {
        listOf("diff", "--cached", "--no-ext-diff", "--no-textconv", "--", targetSpec)
    } else {
        listOf("diff", "--no-ext-diff", "--no-textconv", "HEAD", "--", targetSpec)
    }
    var (code, out) = WorkspacePathGuard.runGit(rootDir, args)
    if (code != 0 && !staged) {
        val fallbackArgs = listOf("diff", "--no-ext-diff", "--no-textconv", "--", targetSpec)
        out = WorkspacePathGuard.runGit(rootDir, fallbackArgs).second
    }
    val truncated = out.length > WorkspacePathGuard.MAX_DIFF_CHARS
    val text = if (truncated) out.substring(0, WorkspacePathGuard.MAX_DIFF_CHARS) else out
    return GitDiffResponse(path = safeRelPath, diff = text, truncated = truncated)
}

internal const val MAX_RAW_SERVE_BYTES = 100L * 1024L * 1024L
private const val MAX_STREAM_ATTACHMENT_BYTES = 100L * 1024L * 1024L
private const val MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024
private const val ATTACHMENTS_DIR_NAME = ".sora-attachments"
private val ALLOWED_HOME_ARTIFACT_SUBDIRS = setOf("remote-artifacts", "artifacts", "attachments")

private fun applyRawFileHeaders(
    call: ApplicationCall,
    fileName: String,
    download: Boolean,
): ContentType {
    val mime = guessMimeForFileName(fileName)
    call.response.header("X-Content-Type-Options", "nosniff")
    if (mime == "text/html") {
        call.response.header(
            "Content-Security-Policy",
            "sandbox allow-scripts; default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; form-action 'none';",
        )
    } else if (mime == "image/svg+xml" || mime == "application/xml" || mime == "text/xml") {
        call.response.header(
            "Content-Security-Policy",
            "sandbox; default-src 'none'; img-src data:; style-src 'unsafe-inline';",
        )
    }
    if (download) {
        val safeName = sanitizeAttachmentFileName(fileName)
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(
                ContentDisposition.Parameters.FileName,
                safeName,
            ).toString(),
        )
    }
    return runCatching { ContentType.parse(mime) }.getOrDefault(ContentType.Application.OctetStream)
}

internal suspend fun respondSafeRawBytes(
    call: ApplicationCall,
    bytes: ByteArray,
    fileName: String,
    download: Boolean,
) {
    val contentType = applyRawFileHeaders(call, fileName, download)
    call.respondBytes(bytes = bytes, contentType = contentType)
}

internal suspend fun respondSafeRawFile(
    call: ApplicationCall,
    file: File,
    fileName: String,
    download: Boolean,
) {
    val contentType = applyRawFileHeaders(call, fileName, download)
    call.respondOutputStream(contentType = contentType) {
        file.inputStream().buffered().use { input ->
            input.copyTo(this, 64 * 1024)
        }
    }
}

private suspend fun resolveAuthorizedArtifactFile(
    controller: SoraController,
    sessionId: String,
    rawPath: String,
    overrideCwd: String? = null,
    extraMessages: List<AssistantMessage> = emptyList(),
): File? {
    val isSuperMain = sessionId == "super-main" ||
        sessionId == "__super__" ||
        sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID
    val isRemoteSuper = controller.isSuperOrchestratorInitialized &&
        controller.superOrchestrator.hostStatus.value.mode in setOf(
            SuperHostMode.REMOTE_CLIENT,
            SuperHostMode.REMOTE_OFFLINE,
        )
    if (controller.isSuperOrchestratorInitialized &&
        (rawPath.startsWith(SuperRuntime.BOT_ARTIFACT_SCHEME) ||
            (isSuperMain && (isRemoteSuper || !File(rawPath).isFile)))
    ) {
        val file = controller.superOrchestrator.resolveArtifactFile(rawPath)
        if (file != null && file.exists() && file.isFile) {
            val real = runCatching { file.toPath().toRealPath() }.getOrNull() ?: return null
            if (WorkspacePathGuard.containsForbiddenSegment(real.toString())) return null
            return real.toFile()
        }
        if (rawPath.startsWith(SuperRuntime.BOT_ARTIFACT_SCHEME) || (isSuperMain && isRemoteSuper)) {
            return null
        }
    }
    val candidateFile = File(rawPath)
    val sessionCwd = when {
        !overrideCwd.isNullOrBlank() -> overrideCwd
        isSuperMain -> controller.botRegistry.homeBot().cwd
        else -> runCatching { controller.runtimeHost.sessionCwd(sessionId) }.getOrNull()
    }

    val resolvedFile = if (candidateFile.isAbsolute) {
        candidateFile
    } else if (!sessionCwd.isNullOrBlank() && !controller.isRemoteCwd(sessionCwd)) {
        File(sessionCwd, rawPath)
    } else {
        return null
    }
    if (!resolvedFile.exists() || !resolvedFile.isFile) return null
    val targetReal = runCatching { resolvedFile.toPath().toRealPath() }.getOrNull() ?: return null
    if (WorkspacePathGuard.containsForbiddenSegment(targetReal.toString())) return null

    // 1. Inside session's local workspace root
    if (!sessionCwd.isNullOrBlank() && !controller.isRemoteCwd(sessionCwd)) {
        val cwdReal = runCatching { File(sessionCwd).toPath().toRealPath() }.getOrNull()
        if (cwdReal != null && targetReal.startsWith(cwdReal)) {
            return targetReal.toFile()
        }
    }

    // 2. Inside allowed artifact subdirectories of ~/.sora (never exposing miniapps/userdata/*.db!)
    val homeReal = runCatching { controller.paths.homeDir.toPath().toRealPath() }.getOrNull()
    if (homeReal != null && targetReal.startsWith(homeReal)) {
        val rel = homeReal.relativize(targetReal).toString().replace('\\', '/')
        val firstSeg = rel.substringBefore('/')
        if (firstSeg in ALLOWED_HOME_ARTIFACT_SUBDIRS || rel.startsWith("miniapps/apps/")) {
            return targetReal.toFile()
        }
    }

    // 3. Explicitly referenced by a completed `present` tool result in this session/super history
    val messages: List<AssistantMessage> = when {
        extraMessages.isNotEmpty() -> extraMessages
        isSuperMain && controller.isSuperOrchestratorInitialized ->
            controller.superOrchestrator.threadState.value.messages
        else -> runCatching { controller.runtimeHost.history(sessionId) }.getOrDefault(emptyList())
    }
    val liveTools = runCatching { controller.runtimeHost.liveRunSnapshot(sessionId)?.tools }.getOrNull().orEmpty()
    val presentedPaths = extractPresentedPaths(messages, liveTools)
    val allowedByPresent = presentedPaths.any { presented ->
        val pReal = runCatching { File(presented).toPath().toRealPath() }.getOrNull()
        pReal != null && pReal == targetReal
    }
    return if (allowedByPresent) targetReal.toFile() else null
}

internal fun parseArchiveSessionKey(sessionId: String): Pair<String, String>? {
    if (!sessionId.startsWith("archive:")) return null
    val rest = sessionId.removePrefix("archive:")
    val splitIdx = rest.lastIndexOf(':')
    if (splitIdx <= 0 || splitIdx >= rest.length - 1) return null
    return rest.substring(0, splitIdx) to rest.substring(splitIdx + 1)
}

internal data class PresentedRemoteArtifactMatch(
    val artifactId: String?,
    val path: String,
    val name: String,
    val sizeBytes: Long?,
)

internal fun findPresentedRemoteArtifact(
    messages: List<AssistantMessage>,
    liveTools: List<ToolTrace> = emptyList(),
    requestedArtifactId: String? = null,
    requestedPath: String = "",
): PresentedRemoteArtifactMatch? {
    val cleanReqPath = requestedPath.trim()
    val normReqPath = cleanReqPath.replace('\\', '/')
    fun matchTrace(trace: ToolTrace): PresentedRemoteArtifactMatch? {
        if (trace.name != "present") return null
        val output = trace.output?.takeIf { it.isNotBlank() } ?: return null
        val root = runCatching { Json.parseToJsonElement(output) as? JsonObject }.getOrNull() ?: return null
        val items = root["items"] as? JsonArray ?: return null
        for (el in items) {
            val obj = el as? JsonObject ?: continue
            val artId = (obj["artifactId"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val itemPath = (obj["path"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val matches = when {
                requestedArtifactId != null && artId != null -> artId == requestedArtifactId
                cleanReqPath.isNotEmpty() && itemPath.isNotEmpty() ->
                    itemPath == cleanReqPath || itemPath.replace('\\', '/') == normReqPath
                else -> false
            }
            if (!matches) continue
            val fallbackName = (itemPath.ifEmpty { artId.orEmpty() })
                .trimEnd('/', '\\')
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .ifBlank { "artifact" }
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackName
            val size = (obj["artifactSize"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
            return PresentedRemoteArtifactMatch(
                artifactId = artId,
                path = itemPath,
                name = name,
                sizeBytes = size,
            )
        }
        return null
    }

    for (trace in liveTools.asReversed()) {
        matchTrace(trace)?.let { return it }
    }
    for (msg in messages.asReversed()) {
        for (step in msg.steps.asReversed()) {
            val trace = (step as? AssistantStep.Tool)?.trace ?: continue
            matchTrace(trace)?.let { return it }
        }
    }
    return null
}

private fun extractPresentedPaths(
    messages: List<AssistantMessage>,
    liveTools: List<ToolTrace> = emptyList(),
): Set<String> {
    val result = LinkedHashSet<String>()
    fun collectTrace(trace: ToolTrace) {
        if (trace.name != "present") return
        val output = trace.output?.takeIf { it.isNotBlank() } ?: return
        val root = runCatching { Json.parseToJsonElement(output) as? JsonObject }.getOrNull() ?: return
        val items = root["items"] as? JsonArray ?: return
        for (el in items) {
            val obj = el as? JsonObject ?: continue
            val p = (obj["path"] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!p.isNullOrEmpty()) result += p
        }
    }
    liveTools.forEach(::collectTrace)
    for (msg in messages) {
        for (step in msg.steps) {
            val trace = (step as? AssistantStep.Tool)?.trace ?: continue
            collectTrace(trace)
        }
    }
    return result
}

internal fun sanitizeAttachmentFileName(raw: String): String {
    val normalized = raw.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_', '.')
    return normalized.take(96).ifBlank { "attachment" }
}

private fun deleteSafeRecursively(target: Path, rootReal: Path) {
    if (Files.isSymbolicLink(target)) {
        Files.deleteIfExists(target)
        return
    }
    val real = target.toRealPath()
    if (!real.startsWith(rootReal) || real == rootReal) {
        throw SecurityException("Delete target escapes workspace root")
    }
    if (Files.isDirectory(real)) {
        Files.list(real).use { stream ->
            for (child in stream) {
                deleteSafeRecursively(child, rootReal)
            }
        }
    }
    Files.deleteIfExists(real)
}

private val SEARCH_SKIP_DIRS = setOf(".git", "node_modules", ".sora-attachments", ".gradle", "build", "target", "dist")

private fun searchLocalWorkspace(rootReal: Path, startDir: Path, query: String): List<WorkspaceFileEntryDto> {
    val needle = query.lowercase(Locale.US)
    val matches = ArrayList<WorkspaceFileEntryDto>()
    val queue = ArrayDeque<Path>()
    queue.add(startDir)
    var visitedDirs = 0
    while (queue.isNotEmpty() && matches.size < 200 && visitedDirs < 2000) {
        val dir = queue.removeFirst()
        visitedDirs++
        val children = dir.toFile().listFiles() ?: continue
        for (child in children) {
            val name = child.name
            if (WorkspacePathGuard.isDotGitSegment(name)) continue
            if (Files.isSymbolicLink(child.toPath())) continue
            val childReal = runCatching { child.toPath().toRealPath() }.getOrNull() ?: continue
            if (!childReal.startsWith(rootReal)) continue
            val rel = rootReal.relativize(childReal).toString().replace('\\', '/')
            if (WorkspacePathGuard.containsForbiddenSegment(rel)) continue
            if (name.lowercase(Locale.US).contains(needle) || rel.lowercase(Locale.US).contains(needle)) {
                matches.add(
                    WorkspaceFileEntryDto(
                        name = name,
                        path = rel,
                        isDirectory = child.isDirectory,
                        sizeBytes = if (child.isFile) child.length() else 0L,
                        modifiedAt = child.lastModified(),
                    ),
                )
                if (matches.size >= 200) break
            }
            if (child.isDirectory && name !in SEARCH_SKIP_DIRS) {
                queue.add(childReal)
            }
        }
    }
    return matches.sortedWith(compareByDescending<WorkspaceFileEntryDto> { it.isDirectory }.thenBy { it.path.lowercase() })
}

internal fun classifyAttachmentKind(mime: String, name: String): String {
    if (mime.startsWith("image/")) return "image"
    if (mime.startsWith("text/")) return "text"
    if (mime in setOf("application/json", "application/xml", "application/javascript", "application/x-yaml")) {
        return "text"
    }
    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
    return when (ext) {
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "avif" -> "image"
        "txt", "md", "markdown", "json", "xml", "yaml", "yml", "toml", "kt", "kts", "java", "py", "js",
        "ts", "tsx", "jsx", "c", "h", "cpp", "hpp", "css", "html", "htm", "sh", "bash", "sql", "rs",
        "go", "swift", "rb", "log", "csv", "ini", "conf" -> "text"
        else -> "other"
    }
}

internal fun guessMimeForFileName(name: String): String =
    when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "svg" -> "image/svg+xml"
        "avif" -> "image/avif"
        "mp4" -> "video/mp4"
        "m4v" -> "video/x-m4v"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "txt", "log" -> "text/plain"
        "md", "markdown" -> "text/markdown"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "yaml", "yml" -> "application/x-yaml"
        "toml" -> "application/toml"
        "csv" -> "text/csv"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js" -> "application/javascript"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

private val REMOTE_FOLDER_IGNORED_DIRS = setOf(
    ".git",
    "node_modules",
    "build",
    "dist",
    ".gradle",
    ".idea",
    ".venv",
    "__pycache__",
    "target",
    ".next",
    ".nuxt",
)

private const val MAX_REMOTE_FOLDER_FILES = 2000

private fun zipFolderForRemote(rootDir: File, maxCompressedBytes: Int): ByteArray {
    val baos = ByteArrayOutputStream()
    var fileCount = 0
    val rootPath = rootDir.toPath().toRealPath()
    ZipOutputStream(baos).use { zos ->
        fun walk(dir: File) {
            val children = dir.listFiles()?.sortedBy { it.name } ?: return
            for (child in children) {
                if (Files.isSymbolicLink(child.toPath())) continue
                if (child.isDirectory) {
                    if (child.name in REMOTE_FOLDER_IGNORED_DIRS) continue
                    walk(child)
                } else if (child.isFile) {
                    fileCount++
                    if (fileCount > MAX_REMOTE_FOLDER_FILES) {
                        throw IllegalStateException("Folder contains more than $MAX_REMOTE_FOLDER_FILES files; select a smaller subfolder for remote upload")
                    }
                    val rel = rootPath.relativize(child.toPath().toRealPath()).toString().replace('\\', '/')
                    zos.putNextEntry(ZipEntry(rel))
                    child.inputStream().use { input ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            zos.write(buf, 0, read)
                            if (baos.size() > maxCompressedBytes) {
                                throw IllegalStateException("Packaged folder exceeds 25 MB limit for remote transfer")
                            }
                        }
                    }
                    zos.closeEntry()
                    if (baos.size() > maxCompressedBytes) {
                        throw IllegalStateException("Packaged folder exceeds 25 MB limit for remote transfer")
                    }
                }
            }
        }
        walk(rootDir)
    }
    if (fileCount == 0) {
        throw IllegalStateException("Folder has no files to transfer")
    }
    return baos.toByteArray()
}

internal fun writeBytesAtomically(targetFile: File, bytes: ByteArray) {
    val parent = targetFile.parentFile ?: error("Target file has no parent: ${targetFile.path}")
    parent.mkdirs()
    val tmpPath = Files.createTempFile(parent.toPath(), ".tmp-", ".part")
    try {
        tmpPath.toFile().writeBytes(bytes)
        try {
            Files.move(
                tmpPath,
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmpPath, targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        runCatching { Files.deleteIfExists(tmpPath) }
    }
}
