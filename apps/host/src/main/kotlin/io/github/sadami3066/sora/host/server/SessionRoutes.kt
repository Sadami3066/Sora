package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.data.relay.RelaySyncEvent
import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.remote.RemoteAdminResult
import io.github.sadami3066.sora.remote.RemoteControlResult
import io.github.sadami3066.sora.remote.RemoteSessionRegistry
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.CompactionOutcome
import io.github.sadami3066.sora.runtime.GoalView
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.JobSnapshot
import io.github.sadami3066.sora.runtime.JobStatus
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.ktor.http.CacheControl
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.cacheControl
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.utils.io.ClosedWriteChannelException
import io.ktor.utils.io.writeStringUtf8
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class SseTicketStore(
    private val ttlMs: Long = 30_000L,
) {
    private val tickets = ConcurrentHashMap<String, Long>()
    private val random = SecureRandom()

    fun issue(): String {
        pruneExpired()
        if (tickets.size >= 256) {
            tickets.entries.minByOrNull { it.value }?.let { tickets.remove(it.key) }
        }
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        val ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        tickets[ticket] = System.currentTimeMillis() + ttlMs
        return ticket
    }

    fun consume(ticket: String?): Boolean {
        if (ticket.isNullOrBlank()) return false
        pruneExpired()
        val expiresAt = tickets.remove(ticket) ?: return false
        return expiresAt >= System.currentTimeMillis()
    }

    private fun pruneExpired() {
        val now = System.currentTimeMillis()
        tickets.entries.removeIf { it.value < now }
    }
}

internal fun Route.installSseEventRoute(
    hub: SseEventHub,
    serverScope: CoroutineScope,
) {
    get {
        val lastEventId = call.request.queryParameters["lastEventId"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: call.request.headers["Last-Event-ID"]?.trim()?.takeIf { it.isNotEmpty() }
        call.response.cacheControl(CacheControl.NoCache(null))
        call.response.header(HttpHeaders.Connection, "keep-alive")
        call.response.header("X-Accel-Buffering", "no")
        hub.ensureStarted()
        call.respondBytesWriter(contentType = ContentType.Text.EventStream) {
            val controlOutbound = Channel<String>(capacity = 256, onBufferOverflow = BufferOverflow.SUSPEND)
            val deltaOutbound = Channel<String>(capacity = 512, onBufferOverflow = BufferOverflow.DROP_OLDEST)
            fun closeChannels() {
                controlOutbound.close()
                deltaOutbound.close()
            }
            suspend fun enqueueFrame(frame: SseReplayFrame) {
                if (frame.lowPriority) {
                    deltaOutbound.trySend(frame.wireFrame)
                } else {
                    controlOutbound.send(frame.wireFrame)
                }
            }
            try {
                coroutineScope {
                    val parentJob = coroutineContext[Job]
                    val shutdownWatcher = serverScope.coroutineContext[Job]?.invokeOnCompletion {
                        closeChannels()
                        parentJob?.cancel()
                    }
                    val replayLock = Any()
                    var replayFinished = false
                    var lastReplayedSeq = 0L
                    val bufferedLive = ArrayDeque<SseReplayFrame>()
                    val subscriberJob = launch(start = CoroutineStart.UNDISPATCHED) {
                        hub.liveFrames.collect { frame ->
                            val deliverDirectly = synchronized(replayLock) {
                                if (replayFinished) {
                                    frame.seq > lastReplayedSeq
                                } else {
                                    bufferedLive.addLast(frame)
                                    false
                                }
                            }
                            if (deliverDirectly) {
                                enqueueFrame(frame)
                            }
                        }
                    }
                    val replayOutcome = hub.replaySince(lastEventId)
                    val initialSeq = when (replayOutcome) {
                        is SseReplayResult.NoReplayNeeded -> replayOutcome.latestSeq
                        is SseReplayResult.Replay -> replayOutcome.latestSeq
                        is SseReplayResult.ResyncRequired -> replayOutcome.latestSeq
                    }
                    val writerJob = launch {
                        writeStringUtf8(
                            "event: ready\ndata: {\"type\":\"ready\",\"hostEpoch\":${hub.hostEpoch},\"seq\":$initialSeq}\n\n",
                        )
                        when (replayOutcome) {
                            is SseReplayResult.NoReplayNeeded -> Unit
                            is SseReplayResult.Replay -> {
                                for (frame in replayOutcome.frames) {
                                    writeStringUtf8(frame.wireFrame)
                                }
                            }
                            is SseReplayResult.ResyncRequired -> {
                                writeStringUtf8(
                                    "event: resync_required\ndata: {\"type\":\"resync_required\",\"status\":\"${replayOutcome.reason}\"}\n\n",
                                )
                            }
                        }
                        val tailFrames = synchronized(replayLock) {
                            lastReplayedSeq = initialSeq
                            val drained = bufferedLive.filter { it.seq > lastReplayedSeq }
                            bufferedLive.clear()
                            replayFinished = true
                            drained
                        }
                        for (frame in tailFrames) {
                            writeStringUtf8(frame.wireFrame)
                        }
                        flush()
                        while (true) {
                            val next = controlOutbound.tryReceive().getOrNull()
                                ?: select<String?> {
                                    controlOutbound.onReceiveCatching { it.getOrNull() }
                                    deltaOutbound.onReceiveCatching { it.getOrNull() }
                                }
                                ?: break
                            writeStringUtf8(next)
                            flush()
                        }
                    }
                    val heartbeatJob = launch {
                        while (isActive) {
                            delay(15_000L)
                            deltaOutbound.trySend(": heartbeat\n\n")
                        }
                    }
                    try {
                        writerJob.join()
                    } finally {
                        shutdownWatcher?.dispose()
                        closeChannels()
                        heartbeatJob.cancel()
                        subscriberJob.cancel()
                        writerJob.cancel()
                    }
                }
            } catch (_: ClosedWriteChannelException) {
                // Normal client disconnect
            } catch (_: IOException) {
                // Normal client disconnect
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        }
    }
}

internal fun Route.installSessionRoutes(
    controller: SoraController,
    sseTickets: SseTicketStore,
) {
    val promptMutexes = ConcurrentHashMap<String, Mutex>()
    val activePromptReservations = ConcurrentHashMap.newKeySet<String>()

    post("/v1/auth/sse-ticket") {
        val ticket = sseTickets.issue()
        call.respond(SseTicketResponse(ticket = ticket, expiresInSeconds = 30))
    }

    // ── Single-Session Bot Endpoints ─────────────────────────────────────────
    get("/v1/bots/{id}/session") {
        val botId = call.parameters["id"].orEmpty().trim()
        val bot = findLocalOrRemoteBot(controller, botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@get
        }
        if (bot.remote != null) {
            controller.syncRemoteBotHistoryIfNeeded(bot)
        } else {
            controller.ensureConfiguredDefaultModel()
        }
        val opened = controller.runtimeHost.openBotSession(bot.id)
        val (limitParam, beforeParam) = call.parseHistoryPageParams()
        call.respond(
            buildSessionDetailDto(
                controller = controller,
                sessionId = opened.sessionId,
                botId = bot.id,
                limitParam = limitParam,
                beforeParam = beforeParam,
            ),
        )
    }

    post("/v1/bots/{id}/reset") {
        val botId = call.parameters["id"].orEmpty().trim()
        val bot = findLocalOrRemoteBot(controller, botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@post
        }
        val remote = bot.remote
        if (remote != null) {
            when (val res = controller.remoteBotAdminClient.archiveAndReset(remote.deviceId, remote.botId)) {
                is RemoteAdminResult.Error -> {
                    val status = if (res.code in setOf("not_connected", "disconnected", "unsupported", "capability_unsupported")) {
                        HttpStatusCode.Conflict
                    } else {
                        HttpStatusCode.BadGateway
                    }
                    call.respond(status, ApiErrorResponse(res.message))
                }
                is RemoteAdminResult.Ok -> {
                    if (controller.isRelayLiveInitialized) {
                        controller.relayLive.clearRemoteBotPreview(remote.deviceId, remote.botId)
                    }
                    val opened = controller.runtimeHost.resetRemoteMirror(bot.id)
                    res.value.newSessionId.takeIf { it.isNotBlank() }?.let { peerSid ->
                        RemoteSessionRegistry.bindPeerSession(opened.sessionId, peerSid)
                    }
                    call.respond(
                        ResetBotSessionResponse(
                            botId = bot.id,
                            newSessionId = opened.sessionId,
                            archivedId = res.value.archivedId,
                        ),
                    )
                }
            }
            return@post
        }
        val curSid = controller.runtimeHost.botSessionId(bot.id)
        if (curSid != null && curSid in controller.runtimeHost.busySessionIds.value) {
            call.respond(
                HttpStatusCode.Conflict,
                ApiErrorResponse("Cannot reset while response is still generating"),
            )
            return@post
        }
        if (curSid != null) controller.autoRetryController.cancel(curSid)
        val beforeArchiveIds = runCatching {
            controller.runtimeHost.archivedBotSessions(bot.id).mapTo(HashSet()) { it.archiveId }
        }.getOrDefault(emptySet())
        val opened = controller.runtimeHost.archiveAndResetBot(bot.id)
        val archivedId = runCatching {
            controller.runtimeHost.archivedBotSessions(bot.id)
                .firstOrNull { it.archiveId !in beforeArchiveIds }
                ?.archiveId
        }.getOrNull()
        call.respond(
            ResetBotSessionResponse(
                botId = bot.id,
                newSessionId = opened.sessionId,
                archivedId = archivedId,
            ),
        )
    }

    get("/v1/bots/{id}/archives") {
        val botId = call.parameters["id"].orEmpty().trim()
        val bot = findLocalOrRemoteBot(controller, botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@get
        }
        val remote = bot.remote
        if (remote != null) {
            when (val res = controller.remoteBotAdminClient.listArchives(remote.deviceId, remote.botId)) {
                is RemoteAdminResult.Error -> {
                    val status = if (res.code in setOf("not_connected", "disconnected", "unsupported", "capability_unsupported")) {
                        HttpStatusCode.Conflict
                    } else {
                        HttpStatusCode.BadGateway
                    }
                    call.respond(status, ApiErrorResponse(res.message))
                }
                is RemoteAdminResult.Ok -> {
                    call.respond(
                        res.value.map { item ->
                            ArchivedSessionSummaryDto(
                                archiveId = item.archiveId,
                                botId = bot.id,
                                archivedAt = item.archivedAt,
                                messageCount = item.messageCount,
                                preview = item.preview,
                            )
                        },
                    )
                }
            }
            return@get
        }
        val archives = controller.runtimeHost.archivedBotSessions(bot.id).map { item ->
            ArchivedSessionSummaryDto(
                archiveId = item.archiveId,
                botId = item.botId,
                archivedAt = item.archivedAt,
                messageCount = item.messageCount,
                preview = item.preview,
            )
        }
        call.respond(archives)
    }

    get("/v1/bots/{id}/archives/{archiveId}") {
        val botId = call.parameters["id"].orEmpty().trim()
        val archiveId = call.parameters["archiveId"].orEmpty().trim()
        if (archiveId.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing archiveId"))
            return@get
        }
        val bot = findLocalOrRemoteBot(controller, botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@get
        }
        val remote = bot.remote
        if (remote != null) {
            when (val res = controller.remoteBotAdminClient.readArchiveHistory(remote.deviceId, remote.botId, archiveId)) {
                is RemoteAdminResult.Error -> {
                    val status = if (res.code == "not_found") {
                        HttpStatusCode.NotFound
                    } else if (res.code in setOf("not_connected", "disconnected", "unsupported", "capability_unsupported")) {
                        HttpStatusCode.Conflict
                    } else {
                        HttpStatusCode.BadGateway
                    }
                    call.respond(status, ApiErrorResponse(res.message))
                }
                is RemoteAdminResult.Ok -> {
                    call.respond(
                        ArchivedSessionDetailDto(
                            archiveId = archiveId,
                            botId = bot.id,
                            messages = res.value.map { it.toDto() },
                        ),
                    )
                }
            }
            return@get
        }
        val exists = controller.runtimeHost.archivedBotSessions(bot.id).any { it.archiveId == archiveId }
        if (!exists) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Archive not found: $archiveId"))
            return@get
        }
        val messages = controller.runtimeHost.readArchivedHistory(bot.id, archiveId)
        call.respond(
            ArchivedSessionDetailDto(
                archiveId = archiveId,
                botId = bot.id,
                messages = messages.map { it.toDto() },
            ),
        )
    }

    post("/v1/bots/{id}/rewind") {
        val botId = call.parameters["id"].orEmpty().trim()
        val bot = findLocalOrRemoteBot(controller, botId)
        if (bot == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Bot not found: $botId"))
            return@post
        }
        val req = call.receive<RewindBotRequest>()
        if (req.beforeUserTurnIndex < 0) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("beforeUserTurnIndex must be non-negative"))
            return@post
        }
        val remote = bot.remote
        if (remote != null) {
            when (val res = controller.remoteBotAdminClient.rewind(remote.deviceId, remote.botId, req.beforeUserTurnIndex)) {
                is RemoteAdminResult.Error -> {
                    val status = if (res.code in setOf("not_connected", "disconnected", "unsupported", "capability_unsupported")) {
                        HttpStatusCode.Conflict
                    } else {
                        HttpStatusCode.BadGateway
                    }
                    call.respond(status, ApiErrorResponse(res.message))
                }
                is RemoteAdminResult.Ok -> {
                    controller.syncRemoteBotHistoryIfNeeded(bot)
                    call.respond(HealthResponse(ok = true))
                }
            }
            return@post
        }
        val curSid = controller.runtimeHost.botSessionId(bot.id)
        if (curSid != null && curSid in controller.runtimeHost.busySessionIds.value) {
            call.respond(
                HttpStatusCode.Conflict,
                ApiErrorResponse("Cannot rewind while response is still generating"),
            )
            return@post
        }
        try {
            controller.runtimeHost.rewindBotSession(bot.id, req.beforeUserTurnIndex)
            call.respond(HealthResponse(ok = true))
        } catch (err: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid rewind index"))
        } catch (err: IllegalStateException) {
            call.respond(HttpStatusCode.Conflict, ApiErrorResponse(err.message ?: "Unable to rewind session"))
        }
    }

    get("/v1/sessions/{sessionId}") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        if (sessionId.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing sessionId"))
            return@get
        }
        val resolvedBotId = controller.runtimeHost.botIdForSession(sessionId)
        val bot = resolvedBotId?.let { findLocalOrRemoteBot(controller, it) }
        if (bot?.remote != null) {
            controller.syncRemoteBotHistoryIfNeeded(bot)
        }
        val opened = ensureSessionOpen(controller, sessionId)
        if (!opened) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@get
        }
        val (limitParam, beforeParam) = call.parseHistoryPageParams()
        call.respond(
            buildSessionDetailDto(
                controller = controller,
                sessionId = sessionId,
                botId = controller.runtimeHost.botIdForSession(sessionId),
                limitParam = limitParam,
                beforeParam = beforeParam,
            ),
        )
    }

    get("/v1/sessions/{sessionId}/export") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        if (sessionId.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing sessionId"))
            return@get
        }
        val botId = controller.runtimeHost.botIdForSession(sessionId)
        val bot = botId?.let { findLocalOrRemoteBot(controller, it) }
        val file = when {
            bot?.remote != null -> File(bot.cwd, "session.jsonl")
            botId != null -> controller.runtimeHost.botSessionFile(botId)
            else -> null
        }
        if (file == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session file not found: $sessionId"))
            return@get
        }
        val homeReal = runCatching { controller.paths.homeDir.toPath().toRealPath() }.getOrNull()
        val fileReal = runCatching { file.toPath().toRealPath() }.getOrNull()
        if (homeReal == null || fileReal == null || !fileReal.startsWith(homeReal) || !file.isFile) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session file is not exportable locally"))
            return@get
        }
        val content = withContext(Dispatchers.IO) { file.readText(Charsets.UTF_8) }
        val safeName = sessionId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(
                ContentDisposition.Parameters.FileName,
                "session-$safeName.jsonl",
            ).toString(),
        )
        call.respondText(content, ContentType.Text.Plain)
    }

    post("/v1/sessions/{sessionId}/prompt") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        val req = call.receive<PromptRequest>()
        val rawText = req.text.trim()
        val images = try {
            req.images.toImageParts()
        } catch (err: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid image attachment"))
            return@post
        }
        if (rawText.isEmpty() && images.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Prompt text or image is required"))
            return@post
        }
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        controller.autoRetryController.cancel(sessionId)
        val cwd = controller.runtimeHost.sessionCwd(sessionId).orEmpty()
        if (!controller.isRemoteCwd(cwd)) {
            controller.ensureConfiguredDefaultModel()
        }
        val expanded = if (rawText.isNotEmpty() && !controller.isRemoteCwd(cwd)) {
            controller.expandPromptCommand(cwd, rawText)
        } else {
            rawText
        }
        val promptLock = promptMutexes.computeIfAbsent(sessionId) { Mutex() }
        val decision = promptLock.withLock {
            val isBusy = sessionId in controller.runtimeHost.busySessionIds.value
            when {
                req.steer && isBusy -> 1
                isBusy || !activePromptReservations.add(sessionId) -> 0
                else -> 2
            }
        }
        when (decision) {
            0 -> {
                call.respond(HttpStatusCode.Conflict, ApiErrorResponse("Agent session is busy"))
                return@post
            }
            1 -> {
                controller.scope.launch {
                    runCatching { controller.runtimeHost.steer(sessionId, expanded, images) }
                        .onFailure { err ->
                            if (err !is CancellationException) {
                                controller.emitSessionError(sessionId, err.message ?: "Failed to steer turn")
                            }
                        }
                }
            }
            else -> {
                try {
                    controller.scope.launch {
                        try {
                            controller.runtimeHost.send(sessionId, expanded, images)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (err: Throwable) {
                            controller.emitSessionError(sessionId, err.message ?: "Failed to send message")
                        } finally {
                            activePromptReservations.remove(sessionId)
                        }
                    }
                } catch (err: Throwable) {
                    activePromptReservations.remove(sessionId)
                    throw err
                }
            }
        }
        call.respond(HttpStatusCode.Accepted, HealthResponse(ok = true))
    }

    post("/v1/sessions/{sessionId}/steer") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        val req = call.receive<PromptRequest>()
        val images = try {
            req.images.toImageParts()
        } catch (err: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid image attachment"))
            return@post
        }
        if (req.text.isBlank() && images.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Text or image is required"))
            return@post
        }
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        controller.scope.launch {
            runCatching { controller.runtimeHost.steer(sessionId, req.text.trim(), images) }
                .onFailure { err ->
                    if (err !is CancellationException) {
                        controller.emitSessionError(sessionId, err.message ?: "Failed to steer turn")
                    }
                }
        }
        call.respond(HttpStatusCode.Accepted, HealthResponse(ok = true))
    }

    post("/v1/sessions/{sessionId}/followup") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        val req = call.receive<PromptRequest>()
        val images = try {
            req.images.toImageParts()
        } catch (err: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid image attachment"))
            return@post
        }
        if (req.text.isBlank() && images.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Text or image is required"))
            return@post
        }
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        controller.scope.launch {
            runCatching { controller.runtimeHost.followUp(sessionId, req.text.trim(), images) }
                .onFailure { err ->
                    if (err !is CancellationException) {
                        controller.emitSessionError(sessionId, err.message ?: "Failed to queue follow-up")
                    }
                }
        }
        call.respond(HttpStatusCode.Accepted, HealthResponse(ok = true))
    }

    delete("/v1/sessions/{sessionId}/queue") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        val req = runCatching { call.receive<RemoveQueueItemRequest>() }.getOrNull()
        if (req == null || req.clearAll || req.text.isNullOrBlank()) {
            controller.runtimeHost.clearQueuedInputs(sessionId)
        } else {
            val kind = when (req.kind?.trim()?.lowercase()) {
                "steer" -> InputQueueKind.STEER
                else -> InputQueueKind.FOLLOW_UP
            }
            controller.runtimeHost.removeQueuedInput(sessionId, kind, req.text)
        }
        call.respond(controller.runtimeHost.queuedInputs(sessionId).map { it.toDto() })
    }

    post("/v1/sessions/{sessionId}/queue/promote") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        val req = call.receive<PromoteQueueItemRequest>()
        val text = req.text.trim()
        if (text.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Text is required"))
            return@post
        }
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        val removed = controller.runtimeHost.removeQueuedInput(sessionId, InputQueueKind.FOLLOW_UP, req.text)
            || controller.runtimeHost.removeQueuedInput(sessionId, InputQueueKind.FOLLOW_UP, text)
        if (removed) {
            controller.scope.launch {
                runCatching { controller.runtimeHost.steer(sessionId, text, emptyList()) }
                    .onFailure { err ->
                        if (err !is CancellationException) {
                            controller.emitSessionError(sessionId, err.message ?: "Failed to promote queued message")
                        }
                    }
            }
        }
        call.respond(controller.runtimeHost.queuedInputs(sessionId).map { it.toDto() })
    }

    post("/v1/sessions/{sessionId}/retry") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        controller.scope.launch {
            runCatching { controller.runtimeHost.retryLastTurn(sessionId) }
                .onFailure { err ->
                    if (err !is CancellationException) {
                        controller.emitSessionError(sessionId, err.message ?: "Failed to retry turn")
                    }
                }
        }
        call.respond(HttpStatusCode.Accepted, HealthResponse(ok = true))
    }

    post("/v1/sessions/{sessionId}/abort") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        controller.autoRetryController.cancel(sessionId)
        controller.runtimeHost.stop(sessionId)
        RemoteSessionRegistry.abort(sessionId)
        call.respond(HealthResponse(ok = true))
    }

    post("/v1/sessions/{sessionId}/resume-interrupted") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        if (sessionId.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing sessionId"))
            return@post
        }
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        if (sessionId in controller.runtimeHost.busySessionIds.value) {
            call.respond(HttpStatusCode.Conflict, ApiErrorResponse("Agent session is busy"))
            return@post
        }
        controller.scope.launch {
            runCatching { controller.runtimeHost.resumeInterruptedRun(sessionId) }
                .onFailure { err ->
                    if (err !is CancellationException) {
                        controller.emitSessionError(sessionId, err.message ?: "Failed to resume interrupted task")
                    }
                }
        }
        call.respond(HttpStatusCode.Accepted, HealthResponse(ok = true))
    }

    post("/v1/sessions/{sessionId}/dismiss-interrupted") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        if (sessionId.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Missing sessionId"))
            return@post
        }
        controller.runtimeHost.dismissInterruptedRun(sessionId)
        call.respond(HealthResponse(ok = true))
    }

    // ── Goal Mode ────────────────────────────────────────────────────────────
    get("/v1/sessions/{sessionId}/goal") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val view = controller.goalService.goals.value[sessionId]
        call.respond(GoalResponse(goal = view?.toDto()))
    }

    post("/v1/sessions/{sessionId}/goal") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val sessionCwd = controller.runtimeHost.sessionCwd(sessionId)
        if (sessionCwd != null && controller.isRemoteCwd(sessionCwd)) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Goal mode is not supported for remote bots"))
            return@post
        }
        val req = call.receive<CreateGoalRequest>()
        val objective = req.objective.trim()
        if (sessionId.isEmpty() || objective.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Goal objective is required"))
            return@post
        }
        val created = controller.goalService.create(sessionId, objective, req.maxRounds)
        if (created == null) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Invalid goal objective"))
            return@post
        }
        call.respond(HttpStatusCode.Created, GoalResponse(goal = created.toDto()))
    }

    post("/v1/sessions/{sessionId}/goal/pause") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val updated = controller.goalService.pause(sessionId)
        call.respond(GoalResponse(goal = updated?.toDto()))
    }

    post("/v1/sessions/{sessionId}/goal/resume") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val sessionCwd = controller.runtimeHost.sessionCwd(sessionId)
        if (sessionCwd != null && controller.isRemoteCwd(sessionCwd)) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Goal mode is not supported for remote bots"))
            return@post
        }
        val req = runCatching { call.receive<ResumeGoalRequest>() }.getOrNull()
        val updated = controller.runtimeHost.resumeGoalAndRun(sessionId, req?.extraRounds)
        if (updated == null) {
            val current = controller.goalService.goals.value[sessionId]?.goal
            val reason = when {
                current == null -> "No goal exists for this session"
                current.phase == io.github.sadami3066.sora.runtime.GoalPhase.COMPLETE -> "Goal is already complete"
                current.maxRounds > 0 && current.roundsStarted >= current.maxRounds ->
                    "Goal has reached its round limit (${current.roundsStarted}/${current.maxRounds}). Extend rounds to continue."
                else -> "Goal is already active"
            }
            call.respond(HttpStatusCode.Conflict, ApiErrorResponse(reason))
            return@post
        }
        call.respond(GoalResponse(goal = updated.toDto()))
    }

    delete("/v1/sessions/{sessionId}/goal") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        controller.goalService.clear(sessionId)
        call.respond(GoalResponse(goal = null))
    }

    // ── Background Jobs ──────────────────────────────────────────────────────
    get("/v1/sessions/{sessionId}/jobs") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val items = controller.jobRegistry.jobs.value
            .filter { it.sessionId == sessionId }
            .map { it.toDto() }
        call.respond(items)
    }

    get("/v1/sessions/{sessionId}/jobs/{jobId}/output") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val jobId = call.parameters["jobId"].orEmpty().trim()
        val exists = controller.jobRegistry.jobs.value.any { it.id == jobId && it.sessionId == sessionId }
        if (!exists) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Job not found: $jobId"))
            return@get
        }
        try {
            val read = controller.jobRegistry.read(jobId)
            call.respond(
                JobOutputDto(
                    jobId = jobId,
                    output = read.output,
                    status = read.status.name.lowercase(),
                    exitCode = read.exitCode,
                    truncated = read.dropped,
                    logPath = read.logPath,
                ),
            )
        } catch (err: IllegalArgumentException) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse(err.message ?: "Job not found"))
        }
    }

    post("/v1/sessions/{sessionId}/jobs/{jobId}/kill") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val jobId = call.parameters["jobId"].orEmpty().trim()
        val exists = controller.jobRegistry.jobs.value.any { it.id == jobId && it.sessionId == sessionId }
        if (!exists) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Job not found: $jobId"))
            return@post
        }
        val ok = controller.jobRegistry.kill(jobId, "Stopped by user")
        call.respond(HealthResponse(ok = ok))
    }

    delete("/v1/sessions/{sessionId}/jobs/settled") {
        val sessionId = call.parameters["sessionId"].orEmpty().trim()
        val settledIds = controller.jobRegistry.jobs.value
            .filter { it.sessionId == sessionId && it.status != JobStatus.RUNNING }
            .map { it.id }
        settledIds.forEach { id -> controller.jobRegistry.remove(id) }
        call.respond(HealthResponse(ok = true))
    }

    post("/v1/sessions/{sessionId}/compact") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@post
        }
        when (val outcome = controller.runtimeHost.compact(sessionId)) {
            is CompactionOutcome.Done -> call.respond(
                CompactResponse(
                    ok = true,
                    status = "done",
                    tokensBefore = outcome.tokensBefore,
                    tokensAfter = outcome.tokensAfter,
                ),
            )
            CompactionOutcome.Empty -> call.respond(
                CompactResponse(ok = false, status = "empty", message = "Nothing to compact yet"),
            )
            CompactionOutcome.Busy -> call.respond(
                HttpStatusCode.Conflict,
                CompactResponse(ok = false, status = "busy", message = "Session is currently running"),
            )
            CompactionOutcome.Unavailable -> call.respond(
                HttpStatusCode.BadRequest,
                CompactResponse(ok = false, status = "unavailable", message = "Compaction unavailable for this session"),
            )
            is CompactionOutcome.Failed -> call.respond(
                HttpStatusCode.InternalServerError,
                CompactResponse(ok = false, status = "failed", message = outcome.message ?: "Compaction failed"),
            )
        }
    }

    put("/v1/sessions/{sessionId}/model") {
        val sessionId = call.parameters["sessionId"].orEmpty()
        val req = call.receive<SetModelRequest>()
        val providerId = req.providerId.trim()
        val modelId = req.modelId.trim()
        val thinking = ThinkingLevel.entries.firstOrNull {
            it.name.equals(req.thinkingLevel.trim(), ignoreCase = true)
        } ?: ThinkingLevel.OFF
        if (!ensureSessionOpen(controller, sessionId)) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Session not found: $sessionId"))
            return@put
        }
        val cwd = controller.runtimeHost.sessionCwd(sessionId).orEmpty()
        if (cwd.isNotEmpty() && controller.isRemoteCwd(cwd)) {
            val target = controller.resolveRemoteTargetForCwd(cwd)
            if (target == null) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiErrorResponse("Remote bot is currently offline"))
                return@put
            }
            val peerSessionId = RemoteSessionRegistry.peerSessionId(sessionId)
            when (
                val res = controller.remoteBotControlClient.setModel(
                    deviceId = target.deviceId,
                    botId = target.botId,
                    providerId = providerId,
                    modelId = modelId,
                    thinkingLevel = thinking,
                    sessionId = peerSessionId,
                )
            ) {
                is RemoteControlResult.Ok -> {
                    val ref = res.value.first
                    RemoteSessionRegistry.updateRemoteModel(
                        sessionId = sessionId,
                        providerId = ref?.providerId ?: providerId,
                        modelId = ref?.modelId ?: modelId,
                        thinkingLevel = res.value.second ?: thinking,
                        peerSessionId = ref?.sessionId,
                    )
                    call.respond(HealthResponse(ok = true))
                }
                is RemoteControlResult.Error -> {
                    if (res.code in setOf("unsupported", "capability_unsupported")) {
                        RemoteSessionRegistry.setPendingModel(sessionId, providerId, modelId, thinking)
                        call.respond(HealthResponse(ok = true))
                    } else if (res.code == "conflict") {
                        call.respond(HttpStatusCode.Conflict, ApiErrorResponse(res.message))
                    } else {
                        call.respond(HttpStatusCode.BadGateway, ApiErrorResponse(res.message))
                    }
                }
            }
            return@put
        }
        try {
            controller.runtimeHost.setSessionModel(
                sessionId = sessionId,
                providerId = providerId,
                modelId = modelId,
                thinkingLevel = thinking,
            )
            val configured = controller.configuredProviderIds()
            val curSettings = controller.settingsStore.current()
            if (providerId in configured && curSettings.defaultProvider !in configured) {
                controller.settingsStore.update { cur ->
                    cur.copy(
                        defaultProvider = providerId,
                        defaultModel = modelId,
                        defaultThinkingLevel = thinking.name,
                    )
                }
            }
            val localBotId = controller.runtimeHost.botIdForSession(sessionId)
            if (localBotId != null && controller.isRelayLiveInitialized) {
                controller.relayLive.emitSyncEvent(
                    RelaySyncEvent(
                        kind = "model_changed",
                        botId = localBotId,
                        sessionId = sessionId,
                        provider = providerId,
                        modelId = modelId,
                        thinkingLevel = thinking.name.lowercase(),
                    ),
                )
            }
            call.respond(HealthResponse(ok = true))
        } catch (err: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid model"))
        } catch (err: IllegalStateException) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Model not found"))
        }
    }
}

private fun GoalView.toDto(): GoalDto = GoalDto(
    id = goal.id,
    objective = goal.objective,
    phase = goal.phase.name.lowercase(),
    roundsStarted = goal.roundsStarted,
    maxRounds = goal.maxRounds,
    blockedReason = goal.blockedReason,
    armed = armed,
    createdAt = goal.createdAt,
    updatedAt = goal.updatedAt,
)

private fun JobSnapshot.toDto(): JobSnapshotDto = JobSnapshotDto(
    id = id,
    sessionId = sessionId,
    label = label,
    command = command,
    status = status.name.lowercase(),
    startedAt = startedAt,
    finishedAt = finishedAt,
    exitCode = exitCode,
    detail = detail,
    outputBytes = outputBytes,
    logPath = logPath,
)

private fun ApplicationCall.parseHistoryPageParams(): Pair<Int?, Int?> {
    val limitParam = request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 5_000)
    val beforeParam = request.queryParameters["before"]?.toIntOrNull()
    return limitParam to beforeParam
}

private suspend fun buildSessionDetailDto(
    controller: SoraController,
    sessionId: String,
    botId: String?,
    limitParam: Int?,
    beforeParam: Int?,
): SessionDetailDto {
    val history = runCatching { controller.runtimeHost.historySnapshot(sessionId) }.getOrDefault(emptyList())
    val total = history.size
    val sliceEnd = if (limitParam == null && beforeParam == null) total else (beforeParam ?: total).coerceIn(0, total)
    val sliceStart = if (limitParam == null && beforeParam == null) {
        0
    } else {
        (sliceEnd - (limitParam ?: 40)).coerceAtLeast(0)
    }
    val page = history.subList(sliceStart, sliceEnd)
    val userTurnOffset = history.subList(0, sliceStart).count {
        it.role == AssistantRole.USER && it.summary == null
    }
    val cwd = runCatching { controller.runtimeHost.sessionCwd(sessionId) }.getOrNull()
    val isRemote = !cwd.isNullOrBlank() && controller.isRemoteCwd(cwd)
    val configuredProviders = if (isRemote) null else controller.configuredProviderIds()
    val model = runCatching { controller.runtimeHost.sessionModel(sessionId) }.getOrNull()
        ?.takeIf {
            it.providerId.isNotBlank() &&
                !it.providerId.equals("remote", ignoreCase = true) &&
                it.modelId.isNotBlank() &&
                !it.modelId.equals("remote", ignoreCase = true) &&
                (configuredProviders == null || (configuredProviders.isNotEmpty() && it.providerId in configuredProviders))
        }
    val usage = runCatching { controller.runtimeHost.usage(sessionId) }.getOrNull()
    val resolvedBotId = botId ?: controller.runtimeHost.botIdForSession(sessionId)
    val title = resolvedBotId?.let { findLocalOrRemoteBot(controller, it)?.name }
    val triggerPct = controller.settingsStore.current().compactionTriggerPercent
    val queued = runCatching { controller.runtimeHost.queuedInputs(sessionId).map { it.toDto() } }
        .getOrDefault(emptyList())
    val pendingQuestion = controller.questionCenter.pending.value
        .firstOrNull { it.sessionId == sessionId }
        ?.toDto()
    val activeRunSnapshot = runCatching { controller.runtimeHost.liveRunSnapshot(sessionId)?.toDto() }.getOrNull()
    val interruptedRun = controller.runtimeHost.interruptedRuns.value
        .firstOrNull { it.sessionId == sessionId }
        ?.toDto()
    return SessionDetailDto(
        sessionId = sessionId,
        botId = botId,
        title = title,
        cwd = cwd,
        busy = sessionId in controller.runtimeHost.busySessionIds.value ||
            RemoteSessionRegistry.isPassiveStreaming(sessionId),
        model = model?.let {
            SessionModelDto(it.providerId, it.modelId, it.thinkingLevel.name)
        },
        usage = usage?.toDto(triggerPct),
        messages = page.map { it.toDto() },
        totalMessages = total,
        hasMore = sliceStart > 0,
        nextBefore = if (sliceStart > 0) sliceStart else null,
        userTurnOffset = userTurnOffset,
        queuedInputs = queued,
        pendingQuestion = pendingQuestion,
        activeRunSnapshot = activeRunSnapshot,
        interruptedRun = interruptedRun,
    )
}

internal suspend fun findLocalOrRemoteBot(
    controller: SoraController,
    botId: String,
): io.github.sadami3066.sora.runtime.RuntimeWorkspace? {
    controller.botRegistry.findBotById(botId)?.let { return it }
    return controller.listMergedBots().firstOrNull { it.id == botId }
}

private suspend fun ensureSessionOpen(controller: SoraController, sessionId: String): Boolean {
    if (runCatching { controller.runtimeHost.sessionModel(sessionId) }.getOrNull() != null) {
        return true
    }
    controller.runtimeHost.botIdForSession(sessionId)?.let { botId ->
        return runCatching { controller.runtimeHost.openBotSession(botId).sessionId == sessionId }.getOrDefault(false)
    }
    val bots = controller.listMergedBots()
    for (bot in bots) {
        if (controller.runtimeHost.botSessionId(bot.id) == sessionId) {
            return runCatching { controller.runtimeHost.openBotSession(bot.id).sessionId == sessionId }.getOrDefault(false)
        }
    }
    return false
}
