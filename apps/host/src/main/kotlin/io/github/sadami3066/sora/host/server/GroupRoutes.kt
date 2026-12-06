package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.remote.RemoteArtifactResult
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteFileResult
import io.github.sadami3066.sora.runtime.GroupDispatchMode
import io.github.sadami3066.sora.runtime.GroupLocalAttachment
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.utils.io.readAvailable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Route.installGroupRoutes(controller: SoraController) {
    get("/v1/groups") {
        val refresh = call.request.queryParameters["refresh"] == "1" ||
            call.request.queryParameters["refresh"].equals("true", ignoreCase = true)
        val groups = if (refresh) {
            runCatching { controller.groupCoordinator.syncGroupsFromRelay() }
                .getOrElse { controller.groupCoordinator.listGroups() }
        } else {
            controller.groupCoordinator.listGroups()
        }
        call.respond(groups.map { it.toDto() })
    }

    post("/v1/groups") {
        handleGroupCall(call) {
            val req = call.receive<CreateGroupRequest>()
            val wd = req.workingDir?.let { GroupWorkingDir(it.deviceId.trim(), it.path.trim()) }
            val created = controller.groupCoordinator.createGroup(
                name = req.name,
                projectBrief = req.projectBrief,
                workingDir = wd,
                memberBotRefs = req.memberBotRefs,
                enabledInSuper = req.enabledInSuper,
            )
            call.respond(HttpStatusCode.Created, created.toDto())
        }
    }

    get("/v1/groups/{id}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val group = controller.groupCoordinator.getGroup(id)
                ?: throw NoSuchElementException("Group not found: $id")
            call.respond(group.toDto())
        }
    }

    patch("/v1/groups/{id}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<UpdateGroupRequest>()
            val wd = req.workingDir?.let { GroupWorkingDir(it.deviceId.trim(), it.path.trim()) }
            val updated = controller.groupCoordinator.updateGroup(
                groupId = id,
                name = req.name,
                projectBrief = req.projectBrief,
                workingDir = wd,
                clearWorkingDir = req.clearWorkingDir,
                enabledInSuper = req.enabledInSuper,
            )
            call.respond(updated.toDto())
        }
    }

    delete("/v1/groups/{id}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            controller.groupCoordinator.deleteGroup(id)
            call.respond(HealthResponse(ok = true))
        }
    }

    post("/v1/groups/{id}/members") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<InviteGroupMembersRequest>()
            val updated = controller.groupCoordinator.inviteMembers(id, req.botRefs)
            call.respond(updated.toDto())
        }
    }

    delete("/v1/groups/{id}/members/{botRef}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val botRef = call.parameters["botRef"].orEmpty()
            val updated = controller.groupCoordinator.kickMember(id, botRef)
            call.respond(updated.toDto())
        }
    }

    get("/v1/groups/{id}/messages") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 40
            val before = call.request.queryParameters["before"]?.toLongOrNull()
            val page = controller.groupCoordinator.listMessages(id, limit = limit, beforeSeq = before)
            call.respond(page.toDto())
        }
    }

    post("/v1/groups/{id}/attachments/stream") {
        val groupId = call.parameters["id"].orEmpty()
        val group = controller.groupCoordinator.getGroup(groupId)
        if (group == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Group not found: $groupId"))
            return@post
        }
        val rawName = call.request.queryParameters["name"].orEmpty().ifBlank { "attachment" }
        val cleanName = sanitizeAttachmentFileName(rawName)
        val mime = call.request.queryParameters["mimeType"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: call.request.queryParameters["mime"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: guessMimeForFileName(cleanName)
        val kind = classifyAttachmentKind(mime, cleanName)
        val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (contentLength != null && contentLength > RemoteFileClient.MAX_TRANSFER_BYTES) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 50 MB limit"))
            return@post
        }
        val attId = "gatt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val attachDir = File(controller.paths.homeDir, "groups/$groupId/attachments")
        val targetFile = withContext(Dispatchers.IO) {
            attachDir.mkdirs()
            val dirReal = attachDir.toPath().toRealPath()
            val destPath = dirReal.resolve("${attId}_$cleanName").normalize()
            if (!destPath.startsWith(dirReal)) {
                throw SecurityException("Attachment path escapes group attachments directory")
            }
            destPath.toFile()
        }
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        val channel = call.receiveChannel()
        var totalBytes = 0L
        var exceeded = false
        try {
            withContext(Dispatchers.IO) {
                partFile.outputStream().buffered().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = channel.readAvailable(buf, 0, buf.size)
                        if (read < 0) break
                        if (read == 0) continue
                        totalBytes += read
                        if (totalBytes > RemoteFileClient.MAX_TRANSFER_BYTES) {
                            exceeded = true
                            break
                        }
                        digest.update(buf, 0, read)
                        out.write(buf, 0, read)
                    }
                }
            }
            if (exceeded) {
                withContext(Dispatchers.IO) { partFile.delete() }
                call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Attachment exceeds 50 MB limit"))
                return@post
            }
            val finalPath = withContext(Dispatchers.IO) {
                try {
                    Files.move(partFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(partFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                targetFile.canonicalPath
            }
            val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
            val selfDevId = controller.currentSelfDeviceId()
            call.respond(
                HttpStatusCode.Created,
                GroupAttachmentMetaDto(
                    id = attId,
                    name = cleanName,
                    mimeType = mime,
                    size = totalBytes,
                    sha256 = shaHex,
                    sourceDeviceId = selfDevId,
                    sourcePath = finalPath,
                    kind = kind,
                    stagedDevices = mapOf(selfDevId to finalPath),
                ),
            )
        } catch (cancelled: CancellationException) {
            withContext(Dispatchers.IO) { partFile.delete() }
            throw cancelled
        } catch (err: Exception) {
            withContext(Dispatchers.IO) { partFile.delete() }
            call.respond(HttpStatusCode.InternalServerError, ApiErrorResponse(err.message ?: "Failed to stage attachment"))
        }
    }

    get("/v1/groups/{id}/attachments/{attachmentId}") {
        val groupId = call.parameters["id"].orEmpty()
        val attachmentId = call.parameters["attachmentId"].orEmpty().trim()
        if (!SAFE_GROUP_ID_SEGMENT.matches(groupId) || !SAFE_GROUP_ID_SEGMENT.matches(attachmentId)) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid group or attachment id"))
            return@get
        }
        val download = call.request.queryParameters["download"] == "1" ||
            call.request.queryParameters["download"].equals("true", ignoreCase = true)
        if (controller.groupCoordinator.getGroup(groupId) == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Group not found: $groupId"))
            return@get
        }
        val att = controller.groupStore.findAttachment(groupId, attachmentId)
        val selfDevId = controller.currentSelfDeviceId()
        val attachDir = File(controller.paths.homeDir, "groups/$groupId/attachments")
        val localFile = withContext(Dispatchers.IO) {
            val attachDirReal = runCatching { attachDir.toPath().toRealPath() }.getOrNull()
            val candidatePaths = buildList {
                if (att != null && (att.sourceDeviceId == selfDevId || att.sourceDeviceId.isBlank()) && att.sourcePath.isNotBlank()) {
                    add(att.sourcePath)
                }
                att?.stagedDevices?.get(selfDevId)?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            var found: File? = null
            for (path in candidatePaths) {
                val real = runCatching { File(path).toPath().toRealPath() }.getOrNull() ?: continue
                val f = real.toFile()
                if (f.isFile && f.canRead() && (attachDirReal == null || real.startsWith(attachDirReal))) {
                    found = f
                    break
                }
            }
            if (found == null && attachDir.isDirectory) {
                found = attachDir.listFiles()?.firstOrNull { f ->
                    f.isFile && f.canRead() && f.name.startsWith("${attachmentId}_")
                }
            }
            found
        }
        if (localFile != null) {
            respondSafeRawFile(call, localFile, att?.name ?: localFile.name.substringAfter("${attachmentId}_", localFile.name), download)
            return@get
        }
        if (att == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Attachment not found: $attachmentId"))
            return@get
        }
        val cacheDir = File(controller.paths.homeDir, "groups/$groupId/attachment-cache/$attachmentId")
        val remoteSources = buildList {
            if (att.sourceDeviceId.isNotBlank() && att.sourceDeviceId != selfDevId && att.sourcePath.isNotBlank()) {
                add(att.sourceDeviceId to att.sourcePath)
            }
            for ((devId, path) in att.stagedDevices) {
                if (devId != selfDevId && path.isNotBlank()) {
                    add(devId to path)
                }
            }
        }
        var lastError: String? = null
        for ((devId, remotePath) in remoteSources) {
            when (val res = controller.remoteFileClient.downloadDeviceToCacheFile(devId, remotePath, cacheDir)) {
                is RemoteFileResult.Ok -> {
                    respondSafeRawFile(call, res.value, att.name, download)
                    return@get
                }
                is RemoteFileResult.Error -> {
                    lastError = res.message
                }
            }
        }
        call.respond(HttpStatusCode.NotFound, ApiErrorResponse(lastError ?: "Attachment unavailable"))
    }

    get("/v1/groups/{id}/artifacts/{botRef}/{artifactId}") {
        val groupId = call.parameters["id"].orEmpty()
        val rawBotRef = call.parameters["botRef"].orEmpty()
        val artifactId = call.parameters["artifactId"].orEmpty().trim()
        val rawPath = call.request.queryParameters["path"]?.trim().orEmpty()
        val rawName = call.request.queryParameters["name"]?.trim()?.takeIf { it.isNotEmpty() }
        val download = call.request.queryParameters["download"] == "1" ||
            call.request.queryParameters["download"].equals("true", ignoreCase = true)

        if (!SAFE_GROUP_ID_SEGMENT.matches(groupId) || rawBotRef.isBlank() || artifactId.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid artifact request"))
            return@get
        }
        if (rawPath.contains('\u0000') || (rawPath.isNotEmpty() && WorkspacePathGuard.containsForbiddenSegment(rawPath))) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Forbidden artifact path"))
            return@get
        }
        val group = controller.groupCoordinator.getGroup(groupId)
        if (group == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Group not found: $groupId"))
            return@get
        }
        val selfDevId = controller.currentSelfDeviceId()
        val parsed = SuperRuntime.parseAnyBotRef(rawBotRef, selfDevId)
        if (parsed == null) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid botRef: $rawBotRef"))
            return@get
        }
        val (deviceId, botId) = parsed
        val canonicalRef = SuperRuntime.canonicalBotRef(deviceId, botId)
        val isMemberOrParticipant =
            canonicalRef in group.memberBotRefs ||
                rawBotRef in group.memberBotRefs ||
                controller.groupCoordinator.hasBotParticipated(groupId, canonicalRef)
        if (!isMemberOrParticipant) {
            call.respond(HttpStatusCode.Forbidden, ApiErrorResponse("Bot is not a member of group $groupId"))
            return@get
        }

        if (deviceId == selfDevId) {
            if (artifactId != "_path") {
                controller.relayLive.readPresentedArtifact(botId, artifactId)?.let { snap ->
                    respondSafeRawBytes(call, snap.bytes, rawName ?: snap.name, download)
                    return@get
                }
            }
            if (rawPath.isNotBlank()) {
                val bot = controller.botRegistry.findBotById(botId)
                val resolved = withContext(Dispatchers.IO) {
                    val allowedRoots = buildList {
                        if (bot != null) {
                            add(controller.groupCoordinator.resolveWorkingDirForLocalBot(botId, bot.defaultWorkingDir()))
                            bot.customCwd?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                            add(bot.cwd)
                        }
                        controller.groupCoordinator.resolveWorkingDirForGroup(groupId)?.let { add(it) }
                    }.distinct()
                    var match: File? = null
                    val candidateInput = File(rawPath)
                    for (rootPath in allowedRoots) {
                        val rootReal = runCatching { File(rootPath).toPath().toRealPath() }.getOrNull() ?: continue
                        val targetPath = if (candidateInput.isAbsolute) {
                            candidateInput.toPath()
                        } else {
                            rootReal.resolve(rawPath)
                        }
                        val real = runCatching { targetPath.toRealPath() }.getOrNull() ?: continue
                        val file = real.toFile()
                        if (real.startsWith(rootReal) &&
                            !WorkspacePathGuard.containsForbiddenSegment(real.toString()) &&
                            file.isFile &&
                            file.canRead()
                        ) {
                            match = file
                            break
                        }
                    }
                    match
                }
                if (resolved != null) {
                    respondSafeRawFile(call, resolved, rawName ?: resolved.name, download)
                    return@get
                }
            }
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Artifact not found or access denied"))
            return@get
        }

        val cacheRoot = File(controller.paths.homeDir, "groups/$groupId/artifacts/$deviceId/$botId")
        if (artifactId != "_path") {
            val fetched = controller.remoteArtifactClient.fetch(
                deviceId = deviceId,
                botId = botId,
                workspaceRoot = cacheRoot,
                artifactId = artifactId,
                name = rawName ?: "artifact",
            )
            when (fetched) {
                is RemoteArtifactResult.Ok -> {
                    respondSafeRawFile(call, fetched.file, rawName ?: fetched.file.name, download)
                    return@get
                }
                is RemoteArtifactResult.PeerUpgradeRequired -> {
                    call.respond(HttpStatusCode.Conflict, ApiErrorResponse("Remote device needs upgrade for artifacts"))
                    return@get
                }
                is RemoteArtifactResult.Error -> {
                    if (rawPath.isBlank()) {
                        val status = if (fetched.code == "not_found") HttpStatusCode.NotFound else HttpStatusCode.BadGateway
                        call.respond(status, ApiErrorResponse(fetched.message))
                        return@get
                    }
                }
            }
        }
        if (rawPath.isNotBlank()) {
            val normalizedRaw = rawPath.replace('\\', '/')
            val workspaceRelative = when {
                normalizedRaw.startsWith("/workspace/") -> normalizedRaw.removePrefix("/workspace/").trimStart('/')
                normalizedRaw.startsWith("workspace/") -> normalizedRaw.removePrefix("workspace/").trimStart('/')
                else -> null
            }
            val isAbsPath = workspaceRelative == null &&
                (rawPath.startsWith("/") || (rawPath.length >= 3 && rawPath[1] == ':' && (rawPath[2] == '\\' || rawPath[2] == '/')))
            val supportsDeviceFs = controller.remoteTransport.supportsPeerCapability(deviceId, RemoteFileClient.CAP_DEVICE_FS)
            val dl = if (isAbsPath && supportsDeviceFs) {
                controller.remoteFileClient.downloadDeviceToCacheFile(deviceId, rawPath, cacheRoot)
            } else {
                val relPath = (workspaceRelative ?: normalizedRaw).trimStart('/')
                if (relPath.isNotEmpty()) {
                    controller.remoteFileClient.downloadToCacheFile(deviceId, botId, relPath, cacheRoot)
                } else {
                    RemoteFileResult.Error("bad_request", "Invalid artifact path")
                }
            }
            when (dl) {
                is RemoteFileResult.Ok -> respondSafeRawFile(call, dl.value, rawName ?: dl.value.name, download)
                is RemoteFileResult.Error -> {
                    val status = if (dl.code == "not_found") HttpStatusCode.NotFound else HttpStatusCode.BadGateway
                    call.respond(status, ApiErrorResponse(dl.message))
                }
            }
            return@get
        }
        call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Artifact not found"))
    }

    post("/v1/groups/{id}/messages") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<SendGroupMessageRequest>()
            val images = req.images.map { GroupMessageImage(data = it.data, mimeType = it.mimeType, name = it.name) }
            val selfDevId = controller.currentSelfDeviceId()
            val attachDir = File(controller.paths.homeDir, "groups/$id/attachments")
            val localAttachments = withContext(Dispatchers.IO) {
                val attachDirReal = runCatching { attachDir.toPath().toRealPath() }.getOrNull()
                req.attachments.map { dto ->
                    val rawPath = dto.sourcePath.trim()
                    require(rawPath.isNotEmpty()) { "Attachment sourcePath is required" }
                    val file = File(rawPath)
                    val fileReal = runCatching { file.toPath().toRealPath() }.getOrNull()
                        ?: throw IllegalArgumentException("Staged attachment file not found: ${dto.name}")
                    require(attachDirReal != null && fileReal.startsWith(attachDirReal)) {
                        "Attachment path escapes group staging directory"
                    }
                    val diskFile = fileReal.toFile()
                    require(diskFile.isFile && diskFile.length() <= RemoteFileClient.MAX_TRANSFER_BYTES) {
                        "Invalid staged attachment file: ${dto.name}"
                    }
                    val cleanName = sanitizeAttachmentFileName(dto.name)
                    val mime = dto.mimeType.trim().ifBlank { guessMimeForFileName(cleanName) }
                    GroupLocalAttachment(
                        id = dto.id.trim().takeIf { SAFE_GROUP_ID_SEGMENT.matches(it) }
                            ?: "gatt_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                        name = cleanName,
                        mimeType = mime,
                        size = diskFile.length(),
                        sha256 = dto.sha256.trim().ifBlank { computeSha256Hex(diskFile) },
                        localPath = fileReal.toString(),
                        kind = dto.kind.trim().ifBlank { classifyAttachmentKind(mime, cleanName) },
                    )
                }
            }
            val created = controller.groupCoordinator.sendMessage(
                groupId = id,
                text = req.text,
                images = images,
                targetBotRefs = req.targetBotRefs,
                mode = GroupDispatchMode.fromWire(req.mode),
                attachments = localAttachments,
            )
            call.respond(HttpStatusCode.Created, created.toDto())
        }
    }

    post("/v1/groups/{id}/stop") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = runCatching { call.receive<StopGroupRequest?>() }.getOrNull() ?: StopGroupRequest()
            controller.groupCoordinator.stopGroup(
                groupId = id,
                botRef = req.botRef,
                messageId = req.messageId,
                cancelQueued = req.cancelQueued,
            )
            call.respond(HealthResponse(ok = true))
        }
    }

    delete("/v1/groups/{id}/queue/{messageId}/{botRef}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val botRef = call.parameters["botRef"].orEmpty()
            val updated = controller.groupCoordinator.cancelQueuedReply(id, messageId, botRef)
            call.respond(updated.toDto())
        }
    }

    post("/v1/groups/{id}/queue/{messageId}/{botRef}/promote") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val botRef = call.parameters["botRef"].orEmpty()
            val updated = controller.groupCoordinator.promoteQueuedReply(id, messageId, botRef)
            call.respond(updated.toDto())
        }
    }

    post("/v1/groups/{id}/messages/{messageId}/retry") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val req = call.receive<RetryGroupReplyRequest>()
            val retried = controller.groupCoordinator.retryReply(id, messageId, req.botRef)
            call.respond(retried.toDto())
        }
    }

    post("/v1/groups/{id}/messages/{messageId}/questions/{requestId}/answer") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val requestId = call.parameters["requestId"].orEmpty()
            val req = call.receive<AnswerGroupQuestionRequest>()
            val answers = req.answers.map {
                QuestionAnswer(
                    questionId = it.questionId,
                    selected = it.selected,
                    custom = it.custom,
                    skipped = it.skipped,
                )
            }
            controller.groupCoordinator.answerReplyQuestion(
                groupId = id,
                messageId = messageId,
                botRef = req.botRef,
                requestId = requestId,
                answers = answers,
            )
            call.respond(HealthResponse(ok = true))
        }
    }

    post("/v1/groups/{id}/messages/{messageId}/questions/{requestId}/cancel") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val requestId = call.parameters["requestId"].orEmpty()
            val req = call.receive<CancelGroupQuestionRequest>()
            controller.groupCoordinator.cancelReplyQuestion(
                groupId = id,
                messageId = messageId,
                botRef = req.botRef,
                requestId = requestId,
            )
            call.respond(HealthResponse(ok = true))
        }
    }
}

private val SAFE_GROUP_ID_SEGMENT = Regex("^[a-zA-Z0-9_-]{1,96}$")

private fun computeSha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private suspend inline fun handleGroupCall(
    call: ApplicationCall,
    block: () -> Unit,
) {
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (err: IllegalArgumentException) {
        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid request"))
    } catch (err: NoSuchElementException) {
        call.respond(HttpStatusCode.NotFound, ApiErrorResponse(err.message ?: "Not found"))
    } catch (err: IllegalStateException) {
        call.respond(HttpStatusCode.Conflict, ApiErrorResponse(err.message ?: "Conflict"))
    }
}
