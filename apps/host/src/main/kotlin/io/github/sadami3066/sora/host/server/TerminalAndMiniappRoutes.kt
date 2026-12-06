package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.data.relay.RemoteTerminalSnapshot
import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.host.core.TerminalInfo
import io.github.sadami3066.sora.remote.RemoteTerminalClient
import io.github.sadami3066.sora.remote.RemoteTerminalResult
import io.github.sadami3066.sora.runtime.MiniappBridgeRouter
import io.ktor.server.application.ApplicationCall
import io.github.sadami3066.sora.runtime.MiniappEntry
import io.github.sadami3066.sora.runtime.SqliteMiniappData
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.cacheControl
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.ClosedWriteChannelException
import io.ktor.utils.io.writeStringUtf8
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CreateTerminalRequest(
    val botId: String? = null,
    val cwd: String? = null,
    val fresh: Boolean = false,
    val termId: String? = null,
    val cols: Int? = null,
    val rows: Int? = null,
)

@Serializable
data class TerminalInfoDto(
    val id: String,
    val botId: String = "",
    val cwd: String,
    val shell: String,
    val alive: Boolean,
    val createdAt: Long,
    val history: String = "",
    val isRemote: Boolean = false,
    val deviceId: String? = null,
)

@Serializable
data class TerminalErrorResponse(
    val error: String,
    val code: String? = null,
)

@Serializable
data class TerminalInputRequest(
    val data: String,
)

@Serializable
data class TerminalResizeRequest(
    val cols: Int,
    val rows: Int,
)

@Serializable
data class TerminalStreamFrame(
    val type: String,
    val data: String = "",
    val exitCode: Int? = null,
)

@Serializable
data class MiniappSummaryDto(
    val id: String,
    val name: String,
    val description: String = "",
    val icon: String = "",
    val entry: String = "index.html",
    val version: String = "1.0.0",
)

private const val MAX_TERMINAL_INPUT_CHARS = 64 * 1024
private const val MAX_MINIAPP_ENTRY_BYTES = 5L * 1024L * 1024L
private const val MAX_MINIAPP_BRIDGE_CHARS = 512 * 1024
private val termJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

internal fun Route.installTerminalAndMiniappRoutes(
    controller: SoraController,
    serverScope: CoroutineScope,
) {
    // ── Independent Workbench Terminals ──────────────────────────────────────
    get("/v1/terminals") {
        val botIdParam = call.request.queryParameters["botId"]?.trim()?.takeIf { it.isNotEmpty() }
        val cwdFilter = call.request.queryParameters["cwd"]?.trim()?.takeIf { it.isNotEmpty() }
        if (botIdParam != null) {
            val fileTarget = resolveWorkspaceFileTarget(controller, botIdParam)
            if (fileTarget == null && botIdParam.startsWith("remote:")) {
                call.respondMissingRemoteTerminalTarget(controller, botIdParam)
                return@get
            }
            if (fileTarget is FileTarget.Remote) {
                if (!controller.remoteTerminalClient.supportsRemoteTerminal(fileTarget.deviceId)) {
                    call.respond(
                        HttpStatusCode.Conflict,
                        TerminalErrorResponse(
                            error = RemoteTerminalClient.CODE_UNSUPPORTED,
                            code = RemoteTerminalClient.CODE_UNSUPPORTED,
                        ),
                    )
                    return@get
                }
                when (val res = controller.remoteTerminalClient.list(
                    deviceId = fileTarget.deviceId,
                    botId = fileTarget.remoteBotId,
                    cwd = cwdFilter,
                )) {
                    is RemoteTerminalResult.Ok -> call.respond(
                        res.value.map { it.toRemoteDto(fileTarget.deviceId, fileTarget.workspaceId) },
                    )
                    is RemoteTerminalResult.Error -> call.respondRemoteTerminalError(res)
                }
                return@get
            }
        }
        call.respond(
            controller.ptySessionManager.listAll(cwdFilter = cwdFilter, botIdFilter = botIdParam).map { it.toDto() },
        )
    }

    post("/v1/terminals") {
        val req = runCatching { call.receive<CreateTerminalRequest>() }.getOrDefault(CreateTerminalRequest())
        val botIdParam = req.botId?.trim()?.takeIf { it.isNotEmpty() }
        if (botIdParam != null) {
            val fileTarget = resolveWorkspaceFileTarget(controller, botIdParam)
            if (fileTarget == null && botIdParam.startsWith("remote:")) {
                call.respondMissingRemoteTerminalTarget(controller, botIdParam)
                return@post
            }
            if (fileTarget is FileTarget.Remote) {
                if (!controller.remoteTerminalClient.supportsRemoteTerminal(fileTarget.deviceId)) {
                    call.respond(
                        HttpStatusCode.Conflict,
                        TerminalErrorResponse(
                            error = RemoteTerminalClient.CODE_UNSUPPORTED,
                            code = RemoteTerminalClient.CODE_UNSUPPORTED,
                        ),
                    )
                    return@post
                }
                val requestedRemoteTermId = if (!req.fresh) {
                    req.termId?.trim()?.let { tid ->
                        parseRemoteTerminalId(tid)?.takeIf { it.deviceId == fileTarget.deviceId }?.remoteTermId
                    }
                } else {
                    null
                }
                if (requestedRemoteTermId != null) {
                    val existingList = controller.remoteTerminalClient.list(
                        deviceId = fileTarget.deviceId,
                        botId = fileTarget.remoteBotId,
                    )
                    if (existingList is RemoteTerminalResult.Ok) {
                        val hit = existingList.value.firstOrNull { it.id == requestedRemoteTermId && it.alive }
                        if (hit != null) {
                            val subCheck = controller.remoteTerminalClient.subscribe(
                                deviceId = fileTarget.deviceId,
                                terminalId = hit.id,
                                includeHistory = true,
                            )
                            val hydrated = if (subCheck is RemoteTerminalResult.Ok) {
                                val sub = subCheck.value
                                try {
                                    hit.copy(history = sub.initialHistory)
                                } finally {
                                    sub.cancel()
                                }
                            } else {
                                hit
                            }
                            call.respond(HttpStatusCode.Created, hydrated.toRemoteDto(fileTarget.deviceId, fileTarget.workspaceId))
                            return@post
                        }
                    }
                }
                val explicitCwd = req.cwd?.trim()?.takeIf { it.isNotEmpty() }
                when (val res = controller.remoteTerminalClient.open(
                    deviceId = fileTarget.deviceId,
                    botId = fileTarget.remoteBotId,
                    cwd = explicitCwd,
                    fresh = req.fresh,
                    cols = req.cols,
                    rows = req.rows,
                )) {
                    is RemoteTerminalResult.Ok -> call.respond(
                        HttpStatusCode.Created,
                        res.value.toRemoteDto(fileTarget.deviceId, fileTarget.workspaceId),
                    )
                    is RemoteTerminalResult.Error -> call.respondRemoteTerminalError(res)
                }
                return@post
            }
        }

        val requestedLocalTermId = if (!req.fresh) req.termId?.trim()?.takeIf { it.isNotEmpty() } else null
        if (requestedLocalTermId != null && parseRemoteTerminalId(requestedLocalTermId) == null) {
            val existingLocal = controller.ptySessionManager.getInfo(requestedLocalTermId)
            if (existingLocal != null && existingLocal.alive && (botIdParam == null || existingLocal.botId == botIdParam)) {
                call.respond(HttpStatusCode.Created, existingLocal.toDto())
                return@post
            }
        }
        val targetDir = controller.resolveLocalTerminalDirectory(botIdParam, req.cwd)
        if (!targetDir.isDirectory) {
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Directory does not exist: ${targetDir.path}"))
            return@post
        }
        try {
            val created = withContext(Dispatchers.IO) {
                controller.ptySessionManager.createOrReuse(
                    cwd = targetDir,
                    fresh = req.fresh,
                    botId = botIdParam.orEmpty(),
                    cols = req.cols,
                    rows = req.rows,
                )
            }
            call.respond(HttpStatusCode.Created, created.toDto())
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Unable to start terminal"))
        }
    }

    get("/v1/terminals/{termId}/stream") {
        val termId = call.parameters["termId"].orEmpty().trim()
        val remote = parseRemoteTerminalId(termId)
        if (remote != null) {
            if (!controller.remoteTerminalClient.supportsRemoteTerminal(remote.deviceId)) {
                call.respond(
                    HttpStatusCode.Conflict,
                    TerminalErrorResponse(
                        error = RemoteTerminalClient.CODE_UNSUPPORTED,
                        code = RemoteTerminalClient.CODE_UNSUPPORTED,
                    ),
                )
                return@get
            }
            val subRes = controller.remoteTerminalClient.subscribe(
                deviceId = remote.deviceId,
                terminalId = remote.remoteTermId,
                includeHistory = true,
            )
            when (subRes) {
                is RemoteTerminalResult.Error -> {
                    call.respondRemoteTerminalError(subRes)
                    return@get
                }
                is RemoteTerminalResult.Ok -> {
                    val sub = subRes.value
                    try {
                        call.respondTerminalSseStream(
                            serverScope = serverScope,
                            initialHistory = sub.initialHistory,
                            alive = sub.alive,
                            exitCode = sub.exitCode,
                            eventsFlow = sub.events,
                            typeOf = { it.type },
                            dataOf = { it.data },
                            exitCodeOf = { it.exitCode },
                        )
                    } finally {
                        sub.cancel()
                    }
                    return@get
                }
            }
        }

        val info = controller.ptySessionManager.getInfo(termId)
        val flow = controller.ptySessionManager.eventsFlow(termId)
        if (info == null || flow == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Terminal not found: $termId"))
            return@get
        }
        controller.ptySessionManager.attachSubscriber(termId)
        try {
            call.respondTerminalSseStream(
                serverScope = serverScope,
                initialHistory = info.history,
                alive = info.alive,
                exitCode = info.exitCode,
                eventsFlow = flow,
                typeOf = { it.type },
                dataOf = { it.data },
                exitCodeOf = { it.exitCode },
            )
        } finally {
            controller.ptySessionManager.detachSubscriber(termId)
        }
    }

    post("/v1/terminals/{termId}/input") {
        val termId = call.parameters["termId"].orEmpty().trim()
        val req = call.receive<TerminalInputRequest>()
        if (req.data.length > MAX_TERMINAL_INPUT_CHARS) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Terminal input exceeds 64 KB limit"))
            return@post
        }
        val remote = parseRemoteTerminalId(termId)
        if (remote != null) {
            when (val res = controller.remoteTerminalClient.input(remote.deviceId, remote.remoteTermId, req.data)) {
                is RemoteTerminalResult.Ok -> call.respond(HealthResponse(ok = true))
                is RemoteTerminalResult.Error -> call.respondRemoteTerminalError(res)
            }
            return@post
        }
        val ok = withContext(Dispatchers.IO) {
            controller.ptySessionManager.writeInput(termId, req.data)
        }
        if (!ok) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Terminal is closed or not found"))
        } else {
            call.respond(HealthResponse(ok = true))
        }
    }

    post("/v1/terminals/{termId}/resize") {
        val termId = call.parameters["termId"].orEmpty().trim()
        val req = call.receive<TerminalResizeRequest>()
        val remote = parseRemoteTerminalId(termId)
        if (remote != null) {
            when (val res = controller.remoteTerminalClient.resize(remote.deviceId, remote.remoteTermId, req.cols, req.rows)) {
                is RemoteTerminalResult.Ok -> call.respond(HealthResponse(ok = true))
                is RemoteTerminalResult.Error -> call.respondRemoteTerminalError(res)
            }
            return@post
        }
        val ok = withContext(Dispatchers.IO) {
            controller.ptySessionManager.resize(termId, req.cols, req.rows)
        }
        if (!ok) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Terminal is closed or not found"))
        } else {
            call.respond(HealthResponse(ok = true))
        }
    }

    delete("/v1/terminals/{termId}") {
        val termId = call.parameters["termId"].orEmpty().trim()
        val remote = parseRemoteTerminalId(termId)
        if (remote != null) {
            when (val res = controller.remoteTerminalClient.close(remote.deviceId, remote.remoteTermId)) {
                is RemoteTerminalResult.Ok -> call.respond(HealthResponse(ok = true))
                is RemoteTerminalResult.Error -> call.respondRemoteTerminalError(res)
            }
            return@delete
        }
        val ok = controller.ptySessionManager.kill(termId)
        if (!ok) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("Terminal not found: $termId"))
        } else {
            call.respond(HealthResponse(ok = true))
        }
    }

    // ── MiniApps Sandbox & Bridge ────────────────────────────────────────────
    get("/v1/miniapps") {
        val scan = withContext(Dispatchers.IO) { controller.miniappStore.scan() }
        val items = scan.creations.map { c ->
            MiniappSummaryDto(
                id = c.manifest.id,
                name = c.manifest.name,
                description = c.manifest.description,
                icon = c.manifest.icon,
                entry = c.manifest.entry,
                version = c.manifest.version,
            )
        }
        call.respond(items)
    }

    get("/v1/miniapps/{id}/entry") {
        val id = call.parameters["id"].orEmpty().trim()
        val loaded = withContext(Dispatchers.IO) { controller.miniappStore.load(id) } as? MiniappEntry.Valid
        if (loaded == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("MiniApp not found: $id"))
            return@get
        }
        val entryRes = withContext(Dispatchers.IO) {
            WorkspacePathGuard.resolveSafe(loaded.creation.directory, loaded.creation.manifest.entry)
        }
        val entryFile = (entryRes as? WorkspacePathGuard.Resolution.Allowed)?.targetReal?.toFile()
        if (entryFile == null || !entryFile.isFile || entryFile.length() > MAX_MINIAPP_ENTRY_BYTES) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("MiniApp entry file missing or too large"))
            return@get
        }
        val rawHtml = withContext(Dispatchers.IO) { entryFile.readText(Charsets.UTF_8) }
        val injected = injectMiniappBridgeShim(rawHtml, loaded.creation.manifest.id)
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header(
            "Content-Security-Policy",
            "sandbox allow-scripts allow-forms; default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; media-src data: blob:; form-action 'none';",
        )
        call.respondText(injected, ContentType.Text.Html)
    }

    get("/v1/miniapps/{id}/asset/{path...}") {
        val id = call.parameters["id"].orEmpty().trim()
        val relPath = call.parameters.getAll("path")?.joinToString("/").orEmpty()
        val loaded = withContext(Dispatchers.IO) { controller.miniappStore.load(id) } as? MiniappEntry.Valid
        if (loaded == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("MiniApp not found: $id"))
            return@get
        }
        when (val resolved = withContext(Dispatchers.IO) { WorkspacePathGuard.resolveSafe(loaded.creation.directory, relPath) }) {
            is WorkspacePathGuard.Resolution.Forbidden ->
                call.respond(HttpStatusCode.Forbidden, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.NotFound ->
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse(resolved.reason))
            is WorkspacePathGuard.Resolution.Allowed -> {
                val file = resolved.targetReal.toFile()
                if (!file.isFile || file.length() > 20L * 1024L * 1024L) {
                    call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("Asset unreadable or too large"))
                    return@get
                }
                val bytes = withContext(Dispatchers.IO) { Files.readAllBytes(file.toPath()) }
                respondSafeRawBytes(call, bytes, file.name, download = false)
            }
        }
    }

    post("/v1/miniapps/{id}/bridge") {
        val id = call.parameters["id"].orEmpty().trim()
        val loaded = withContext(Dispatchers.IO) { controller.miniappStore.load(id) } as? MiniappEntry.Valid
        if (loaded == null) {
            call.respond(HttpStatusCode.NotFound, ApiErrorResponse("MiniApp not found: $id"))
            return@post
        }
        val rawBody = call.receiveText()
        if (rawBody.length > MAX_MINIAPP_BRIDGE_CHARS) {
            call.respond(HttpStatusCode.PayloadTooLarge, ApiErrorResponse("Bridge request exceeds 512 KB limit"))
            return@post
        }
        val reply = withContext(Dispatchers.IO) {
            val dataFile = controller.miniappStore.dataFile(id)
            dataFile.parentFile?.mkdirs()
            val data = SqliteMiniappData(dataFile)
            try {
                val router = MiniappBridgeRouter(
                    manifest = loaded.creation.manifest,
                    data = data,
                    toast = {},
                )
                router.handle(rawBody) {}
            } finally {
                runCatching { data.close() }
            }
        }
        call.respondText(reply, ContentType.Application.Json)
    }
}

private fun injectMiniappBridgeShim(html: String, miniappId: String): String {
    val safeId = miniappId.replace(Regex("[^a-zA-Z0-9_-]"), "")
    val cspMeta =
        """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; media-src data: blob:; form-action 'none';">"""
    val shim = """
$cspMeta
<script>
(function(){
  if (window.sora) return;
  var nextId = 1;
  var pending = {};
  window.addEventListener("message", function(ev) {
    if (ev.source !== window.parent) return;
    var msg = ev.data;
    if (!msg || msg.__soraBridgeReply !== true) return;
    var cb = pending[msg.id];
    if (!cb) return;
    delete pending[msg.id];
    if (msg.error) cb.reject(new Error(msg.error.message || msg.error.code || "Bridge error"));
    else cb.resolve(msg.result);
  });
  function call(method, params) {
    return new Promise(function(resolve, reject) {
      var id = nextId++;
      pending[id] = { resolve: resolve, reject: reject };
      window.parent.postMessage({
        __soraBridgeRequest: true,
        miniappId: "$safeId",
        payload: JSON.stringify({ id: id, method: method, params: params || {} })
      }, "*");
    });
  }
  var sora = {
    call: call,
    info: function(){ return call("info"); },
    data: {
      get: function(key){ return call("data.get", { key: key }); },
      set: function(key, value){ return call("data.set", { key: key, value: value }); },
      remove: function(key){ return call("data.remove", { key: key }); },
      keys: function(){ return call("data.keys"); }
    },
    ui: {
      toast: function(text){ return call("ui.toast", { text: String(text || "") }); }
    }
  };
  window.sora = sora;
})();
</script>
""".trimIndent()
    val headOpen = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
    return if (headOpen != null) {
        val insertAt = headOpen.range.last + 1
        html.substring(0, insertAt) + "\n" + shim + "\n" + html.substring(insertAt)
    } else {
        shim + "\n" + html
    }
}

private data class ParsedRemoteTerminalId(
    val deviceId: String,
    val remoteTermId: String,
)

private fun parseRemoteTerminalId(termId: String): ParsedRemoteTerminalId? {
    if (!termId.startsWith("rt:")) return null
    val rest = termId.removePrefix("rt:")
    val sep = rest.indexOf(':')
    if (sep <= 0 || sep >= rest.lastIndex) return null
    return ParsedRemoteTerminalId(
        deviceId = rest.substring(0, sep),
        remoteTermId = rest.substring(sep + 1),
    )
}

private suspend fun ApplicationCall.respondMissingRemoteTerminalTarget(
    controller: SoraController,
    botIdParam: String,
) {
    val parsedDevice = botIdParam.removePrefix("remote:").substringBefore(':').trim()
    val online = parsedDevice.isNotEmpty() && controller.isRelayLiveInitialized &&
        controller.relayLive.devices.value.any { it.deviceId == parsedDevice && it.online }
    if (!online) {
        respond(
            HttpStatusCode.ServiceUnavailable,
            TerminalErrorResponse(error = "Device is offline", code = "device_offline"),
        )
    } else if (!controller.remoteTerminalClient.supportsRemoteTerminal(parsedDevice)) {
        respond(
            HttpStatusCode.Conflict,
            TerminalErrorResponse(
                error = RemoteTerminalClient.CODE_UNSUPPORTED,
                code = RemoteTerminalClient.CODE_UNSUPPORTED,
            ),
        )
    } else {
        respond(
            HttpStatusCode.NotFound,
            TerminalErrorResponse(error = "Remote bot not found: $botIdParam", code = "bot_not_found"),
        )
    }
}

private suspend fun ApplicationCall.respondRemoteTerminalError(err: RemoteTerminalResult.Error) {
    val status = when (err.code) {
        RemoteTerminalClient.CODE_UNSUPPORTED -> HttpStatusCode.Conflict
        "not_found" -> HttpStatusCode.NotFound
        "permission_denied" -> HttpStatusCode.Forbidden
        "device_offline" -> HttpStatusCode.ServiceUnavailable
        "payload_too_large" -> HttpStatusCode.PayloadTooLarge
        "bad_request" -> HttpStatusCode.BadRequest
        else -> HttpStatusCode.BadGateway
    }
    respond(status, TerminalErrorResponse(error = err.message, code = err.code))
}

private suspend fun <T> ApplicationCall.respondTerminalSseStream(
    serverScope: CoroutineScope,
    initialHistory: String,
    alive: Boolean,
    exitCode: Int?,
    eventsFlow: kotlinx.coroutines.flow.Flow<T>,
    typeOf: (T) -> String,
    dataOf: (T) -> String,
    exitCodeOf: (T) -> Int?,
) {
    response.cacheControl(CacheControl.NoCache(null))
    response.header(HttpHeaders.Connection, "keep-alive")
    response.header("X-Accel-Buffering", "no")
    respondBytesWriter(contentType = ContentType.Text.EventStream) {
        val outbound = Channel<String>(capacity = 256, onBufferOverflow = BufferOverflow.SUSPEND)
        try {
            coroutineScope {
                val parentJob = coroutineContext[Job]
                val shutdownWatcher = serverScope.coroutineContext[Job]?.invokeOnCompletion {
                    outbound.close()
                    parentJob?.cancel()
                }
                try {
                    val writerJob = launch {
                        for (frame in outbound) {
                            writeStringUtf8(frame)
                            flush()
                        }
                    }
                    if (initialHistory.isNotEmpty()) {
                        val initFrame = termJson.encodeToString(
                            TerminalStreamFrame.serializer(),
                            TerminalStreamFrame(type = "history", data = initialHistory),
                        )
                        outbound.send("event: history\ndata: $initFrame\n\n")
                    }
                    if (!alive) {
                        val exitFrame = termJson.encodeToString(
                            TerminalStreamFrame.serializer(),
                            TerminalStreamFrame(type = "exit", exitCode = exitCode ?: -1),
                        )
                        outbound.send("event: exit\ndata: $exitFrame\n\n")
                        outbound.close()
                        writerJob.join()
                        return@coroutineScope
                    }
                    val heartbeatJob = launch {
                        while (isActive) {
                            delay(15_000L)
                            outbound.trySend(": heartbeat\n\n")
                        }
                    }
                    val collectorJob = launch {
                        eventsFlow.transformWhile { ev ->
                            emit(ev)
                            typeOf(ev) != "exit"
                        }.collect { ev ->
                            val type = typeOf(ev)
                            val payload = termJson.encodeToString(
                                TerminalStreamFrame.serializer(),
                                TerminalStreamFrame(
                                    type = type,
                                    data = dataOf(ev),
                                    exitCode = exitCodeOf(ev),
                                ),
                            )
                            outbound.send("event: $type\ndata: $payload\n\n")
                        }
                        heartbeatJob.cancel()
                        outbound.close()
                    }
                    writerJob.join()
                    collectorJob.cancel()
                    heartbeatJob.cancel()
                } finally {
                    shutdownWatcher?.dispose()
                    outbound.close()
                }
            }
        } catch (_: ClosedWriteChannelException) {
        } catch (_: IOException) {
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }
}

private fun TerminalInfo.toDto() = TerminalInfoDto(
    id = id,
    botId = botId,
    cwd = cwd,
    shell = shell,
    alive = alive,
    createdAt = createdAt,
    history = history,
    isRemote = false,
    deviceId = null,
)

private fun RemoteTerminalSnapshot.toRemoteDto(
    deviceId: String,
    workspaceBotId: String,
) = TerminalInfoDto(
    id = "rt:$deviceId:$id",
    botId = workspaceBotId,
    cwd = cwd,
    shell = shell,
    alive = alive,
    createdAt = createdAt,
    history = history,
    isRemote = true,
    deviceId = deviceId,
)
