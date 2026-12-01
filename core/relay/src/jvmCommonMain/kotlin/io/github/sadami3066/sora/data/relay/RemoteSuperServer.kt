package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.SuperCallerContext
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.WorkerNotFoundException
import io.github.sadami3066.sora.runtime.logWarn
import io.github.sadami3066.sora.runtime.superagent.SuperOrchestrator
import java.io.File
import java.io.RandomAccessFile
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

class RemoteSuperServer(
    private val orchestrator: SuperOrchestrator,
    private val send: (JsonObject) -> Boolean,
    private val scope: CoroutineScope,
    private val isActiveHost: () -> Boolean,
    private val currentEpoch: () -> Long,
    private val onPrepareHandover: suspend (abortIfBusy: Boolean) -> Pair<Long, Long>,
    private val deviceLookup: (String) -> RelayDevice? = { null },
) {
    private val subLock = Any()
    private val mainSubscribers = ConcurrentHashMap<String, Subscriber>()
    private val workerSubscribers = ConcurrentHashMap<String, MutableMap<String, Subscriber>>()
    private val workerRouteToId = ConcurrentHashMap<String, String>()
    private val workerWatchJobs = ConcurrentHashMap<String, Job>()
    private val uploadMutex = Mutex()
    private val activeUploads = HashMap<String, File>()
    private val seqCounter = AtomicLong(0L)
    private var mainBroadcastJob: Job? = null

    private data class Subscriber(
        val routeId: String,
        val deviceId: String,
    )

    init {
        startMainCollectors()
    }

    fun reset() {
        synchronized(subLock) {
            mainSubscribers.clear()
            workerSubscribers.clear()
            workerRouteToId.clear()
        }
        workerWatchJobs.values.forEach { it.cancel() }
        workerWatchJobs.clear()
    }

    fun notifyHostDemoted() {
        val event = buildSuperEvent("host_demoted", buildJsonObject { put("epoch", currentEpoch()) })
        broadcastMain(event)
        reset()
    }

    fun onPeerOffline(deviceId: String) {
        if (deviceId.isBlank()) return
        synchronized(subLock) {
            mainSubscribers.entries.removeIf { it.value.deviceId == deviceId }
            val iter = workerSubscribers.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                entry.value.entries.removeIf { (routeId, sub) ->
                    val remove = sub.deviceId == deviceId
                    if (remove) workerRouteToId.remove(routeId)
                    remove
                }
                if (entry.value.isEmpty()) {
                    iter.remove()
                    workerWatchJobs.remove(entry.key)?.cancel()
                }
            }
        }
    }

    fun onRouteRejected(routeId: String) {
        if (routeId.isBlank()) return
        synchronized(subLock) {
            mainSubscribers.remove(routeId)
            val workerId = workerRouteToId.remove(routeId) ?: return
            val map = workerSubscribers[workerId] ?: return
            map.remove(routeId)
            if (map.isEmpty()) {
                workerSubscribers.remove(workerId)
                workerWatchJobs.remove(workerId)?.cancel()
            }
        }
    }

    suspend fun handle(frame: RelayServerFrame.Route) {
        try {
            if (!isActiveHost()) {
                reject(frame, "conflict", "super_host_changed")
                return
            }
            val expectedEpoch = frame.params["expectedEpoch"]?.let { it as? JsonPrimitive }?.longOrNull
            val epoch = currentEpoch()
            if (expectedEpoch != null && epoch > 0L && expectedEpoch != epoch) {
                reject(frame, "conflict", "super_host_changed: expected epoch $expectedEpoch, active $epoch")
                return
            }
            when (frame.method) {
                "super.state" -> handleState(frame)
                "super.subscribe" -> handleSubscribe(frame)
                "super.prompt" -> handlePrompt(frame)
                "super.abort" -> {
                    orchestrator.abortSuper()
                    respondOk(frame.id, buildJsonObject { put("ok", true) })
                }
                "super.compact" -> {
                    orchestrator.compactSuper()
                    respondOk(frame.id, buildStatePayload())
                }
                "super.reset" -> {
                    orchestrator.archiveAndResetSuper()
                    respondOk(frame.id, buildStatePayload())
                }
                "super.question" -> handleQuestion(frame)
                "super.models" -> handleModels(frame)
                "super.set_model" -> handleSetModel(frame)
                "super.set_thinking" -> handleSetThinking(frame)
                "super.team.list" -> handleTeamList(frame)
                "super.team.set" -> handleTeamSet(frame)
                "super.settings.get" -> handleSettingsGet(frame)
                "super.settings.set" -> handleSettingsSet(frame)
                "super.instructions.get" -> handleInstructionsGet(frame)
                "super.instructions.set" -> handleInstructionsSet(frame)
                "super.upload_attachment" -> handleUploadAttachment(frame)
                "super.artifact.read_chunk" -> handleArtifactReadChunk(frame)
                "super.prepare_handover" -> handlePrepareHandover(frame)
                "super.timers.list" -> handleTimersList(frame)
                "super.timers.save" -> handleTimersSave(frame)
                "super.timers.delete" -> handleTimersDelete(frame)
                "super.timers.toggle" -> handleTimersToggle(frame)
                "super.timers.run_now" -> handleTimersRunNow(frame)
                "super.worker.snapshot" -> handleWorkerSnapshot(frame)
                "super.worker.subscribe" -> handleWorkerSubscribe(frame)
                "super.worker.prompt" -> handleWorkerPrompt(frame)
                "super.worker.stop" -> handleWorkerStop(frame)
                "super.worker.delete" -> handleWorkerDelete(frame)
                "super.worker.compact" -> handleWorkerCompact(frame)
                "super.worker.set_model" -> handleWorkerSetModel(frame)
                "super.worker.set_thinking" -> handleWorkerSetThinking(frame)
                "super.worker.question" -> handleWorkerQuestion(frame)
                else -> reject(frame, "bad_request", "unknown method ${frame.method}")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (notFound: WorkerNotFoundException) {
            reject(frame, "not_found", notFound.message ?: "worker not found")
        } catch (illegal: IllegalArgumentException) {
            reject(frame, "bad_request", illegal.message ?: "invalid request")
        } catch (stateErr: IllegalStateException) {
            val code = if (stateErr.message == "super_busy") "conflict" else "internal"
            reject(frame, code, stateErr.message ?: "invalid state")
        } catch (error: Exception) {
            logWarn("RemoteSuperServer", "Failed to handle ${frame.method}", error)
            reject(frame, "internal", error.message ?: "super request failed")
        }
    }

    private suspend fun handleState(frame: RelayServerFrame.Route) {
        orchestrator.ensureStarted()
        respondOk(frame.id, buildStatePayload())
    }

    private suspend fun handleSubscribe(frame: RelayServerFrame.Route) {
        orchestrator.ensureStarted()
        synchronized(subLock) {
            mainSubscribers.entries.removeIf { it.value.deviceId == frame.from }
            mainSubscribers[frame.id] = Subscriber(routeId = frame.id, deviceId = frame.from)
        }
        respondOk(frame.id, buildStatePayload())
    }

    private suspend fun handlePrompt(frame: RelayServerFrame.Route) {
        val text = frame.params.str("text").orEmpty()
        val images = RelayFrames.parseImages(frame.params).map { ImagePart(data = it.data, mimeType = it.mimeType) }
        val steer = frame.params.bool("steer") ?: false
        val callerId = frame.from
        val knownDevice = deviceLookup(callerId)
        val callerName = knownDevice?.name?.takeIf { it.isNotBlank() } ?: callerId
        val callerPlatform = knownDevice?.platform?.takeIf { it.isNotBlank() } ?: "unknown"
        val caller = SuperCallerContext(deviceId = callerId, deviceName = callerName, platform = callerPlatform)
        orchestrator.ensureStarted()
        if (steer && orchestrator.threadState.value.busy) {
            orchestrator.steer(text, images, caller)
        } else {
            orchestrator.send(text, images, caller)
        }
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleQuestion(frame: RelayServerFrame.Route) {
        val requestId = frame.params.str("requestId")
            ?: throw IllegalArgumentException("requestId is required")
        val dismissed = frame.params.bool("dismissed") ?: false
        orchestrator.ensureStarted()
        if (dismissed) {
            orchestrator.cancelSuperQuestion(requestId)
        } else {
            val answers = SuperWireCodec.decodeAnswers(frame.params["answers"] as? JsonArray)
            orchestrator.answerSuperQuestion(requestId, answers)
        }
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleModels(frame: RelayServerFrame.Route) {
        val catalog = orchestrator.listSuperModels()
        respondOk(
            frame.id,
            if (catalog != null) SuperWireCodec.encodeModelCatalog(catalog) else buildJsonObject { put("providers", buildJsonArray {}) },
        )
    }

    private suspend fun handleSetModel(frame: RelayServerFrame.Route) {
        val providerId = frame.params.str("providerId") ?: throw IllegalArgumentException("providerId is required")
        val modelId = frame.params.str("modelId") ?: throw IllegalArgumentException("modelId is required")
        val thinking = SuperWireCodec.parseThinkingLevel(frame.params.str("thinkingLevel")) ?: ThinkingLevel.OFF
        orchestrator.changeSuperModel(providerId, modelId, thinking)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleSetThinking(frame: RelayServerFrame.Route) {
        val thinking = SuperWireCodec.parseThinkingLevel(frame.params.str("thinkingLevel"))
            ?: throw IllegalArgumentException("invalid thinkingLevel")
        orchestrator.changeSuperThinking(thinking)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleTeamList(frame: RelayServerFrame.Route) {
        orchestrator.ensureStarted()
        orchestrator.refreshBlueprints()
        respondOk(
            frame.id,
            buildJsonObject {
                put("blueprints", buildJsonArray { orchestrator.blueprints.value.forEach { add(SuperWireCodec.encodeBlueprint(it)) } })
            },
        )
    }

    private suspend fun handleTeamSet(frame: RelayServerFrame.Route) {
        val botRef = frame.params.str("botRef") ?: throw IllegalArgumentException("botRef is required")
        val enabled = frame.params.bool("enabled") ?: throw IllegalArgumentException("enabled is required")
        orchestrator.setBotEnabledInSuper(botRef, enabled)
        respondOk(
            frame.id,
            buildJsonObject {
                put("blueprints", buildJsonArray { orchestrator.blueprints.value.forEach { add(SuperWireCodec.encodeBlueprint(it)) } })
            },
        )
    }

    private suspend fun handleSettingsGet(frame: RelayServerFrame.Route) {
        val settings = orchestrator.readSuperSettings() ?: io.github.sadami3066.sora.runtime.SuperRuntimeSettings()
        respondOk(frame.id, buildJsonObject { put("settings", SuperWireCodec.encodeSettings(settings)) })
    }

    private suspend fun handleSettingsSet(frame: RelayServerFrame.Route) {
        val patchObj = frame.params["patch"] as? JsonObject
        val updated = if (patchObj != null) {
            val patch = SuperWireCodec.decodeSettingsPatch(patchObj)
            if (!patch.hasAnyField()) {
                throw IllegalArgumentException("settings patch must include at least one field")
            }
            orchestrator.patchSuperSettings(patch)
                ?: patch.applyTo(orchestrator.readSuperSettings() ?: io.github.sadami3066.sora.runtime.SuperRuntimeSettings())
        } else {
            val settingsObj = frame.params["settings"] as? JsonObject
                ?: throw IllegalArgumentException("settings or patch object is required")
            val decoded = SuperWireCodec.decodeSettings(settingsObj)
            orchestrator.updateSuperSettings(decoded) ?: decoded
        }
        respondOk(frame.id, buildJsonObject { put("settings", SuperWireCodec.encodeSettings(updated)) })
    }

    private suspend fun handleInstructionsGet(frame: RelayServerFrame.Route) {
        val content = orchestrator.readSuperInstructions()
        respondOk(frame.id, buildJsonObject { put("content", content) })
    }

    private suspend fun handleInstructionsSet(frame: RelayServerFrame.Route) {
        val content = frame.params.str("content") ?: throw IllegalArgumentException("content is required")
        orchestrator.writeSuperInstructions(content)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleUploadAttachment(frame: RelayServerFrame.Route) {
        val transferId = frame.params.str("transferId") ?: throw IllegalArgumentException("transferId is required")
        require(SAFE_TRANSFER_ID_REGEX.matches(transferId)) { "invalid transferId" }
        val rawName = frame.params.str("name") ?: throw IllegalArgumentException("name is required")
        val safeName = RelayFrames.validateRelativeWorkspacePath(rawName, allowEmpty = false)
            .substringAfterLast('/')
            .ifBlank { "attachment" }
        val offset = frame.params.long("offset") ?: 0L
        val eof = frame.params.bool("eof") ?: false
        val data = frame.params.str("data").orEmpty()
        val bytes = if (data.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(data)

        val target = withContext(Dispatchers.IO) {
            uploadMutex.withLock {
                val attachmentsRoot = File(orchestrator.routerWorkspaceDir(), "attachments").canonicalFile
                attachmentsRoot.mkdirs()
                val baseDir = File(attachmentsRoot, transferId).canonicalFile
                require(baseDir.toPath().startsWith(attachmentsRoot.toPath()) && baseDir != attachmentsRoot) {
                    "invalid attachment directory"
                }
                baseDir.mkdirs()
                val candidate = File(baseDir, safeName).canonicalFile
                require(candidate.toPath().startsWith(baseDir.toPath()) && candidate != baseDir) {
                    "invalid attachment path"
                }
                val file = activeUploads.getOrPut(transferId) { candidate }
                require(file.canonicalFile.toPath().startsWith(baseDir.toPath())) {
                    "attachment path escaped upload root"
                }
                RandomAccessFile(file, "rw").use { raf ->
                    if (offset == 0L) raf.setLength(0L)
                    raf.seek(offset)
                    if (bytes.isNotEmpty()) raf.write(bytes)
                }
                if (eof) activeUploads.remove(transferId)
                file
            }
        }
        respondOk(
            frame.id,
            buildJsonObject {
                put("path", target.absolutePath)
                put("size", target.length())
                put("eof", eof)
            },
        )
    }

    private suspend fun handleArtifactReadChunk(frame: RelayServerFrame.Route) {
        val ref = frame.params.str("ref") ?: throw IllegalArgumentException("ref is required")
        val offset = frame.params.long("offset") ?: 0L
        val length = (frame.params.int("length") ?: RelayFrames.MAX_FILE_CHUNK_BYTES)
            .coerceIn(1, RelayFrames.MAX_FILE_CHUNK_BYTES)
        val file = resolveSafeRemoteArtifactFile(ref)
            ?: throw WorkerNotFoundException("artifact:$ref")
        val (chunkBytes, totalSize, eof) = withContext(Dispatchers.IO) {
            val total = file.length()
            if (offset >= total) {
                Triple(ByteArray(0), total, true)
            } else {
                val toRead = minOf(length.toLong(), total - offset).toInt()
                val buf = ByteArray(toRead)
                val read = RandomAccessFile(file, "r").use { raf ->
                    raf.seek(offset)
                    raf.read(buf)
                }.coerceAtLeast(0)
                val actual = if (read == buf.size) buf else buf.copyOf(read)
                Triple(actual, total, offset + read >= total)
            }
        }
        respondOk(
            frame.id,
            buildJsonObject {
                put("name", file.name)
                put("size", totalSize)
                put("offset", offset)
                put("eof", eof)
                put("data", Base64.getEncoder().encodeToString(chunkBytes))
            },
        )
    }

    private suspend fun handlePrepareHandover(frame: RelayServerFrame.Route) {
        val abortIfBusy = frame.params.bool("abortIfBusy") ?: false
        val (epoch, revision) = onPrepareHandover(abortIfBusy)
        respondOk(
            frame.id,
            buildJsonObject {
                put("epoch", epoch)
                put("revision", revision)
            },
        )
    }

    private suspend fun handleWorkerSnapshot(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        orchestrator.ensureStarted()
        orchestrator.loadWorkerSession(workerId)
        val snap = orchestrator.observeWorkerSession(workerId).value
        respondOk(frame.id, SuperWireCodec.encodeWorkerSessionSnapshot(snap))
    }

    private suspend fun handleWorkerSubscribe(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        orchestrator.ensureStarted()
        orchestrator.loadWorkerSession(workerId)
        synchronized(subLock) {
            val map = workerSubscribers.getOrPut(workerId) { LinkedHashMap() }
            map.entries.removeIf { (oldRoute, sub) ->
                val dup = sub.deviceId == frame.from
                if (dup) workerRouteToId.remove(oldRoute)
                dup
            }
            map[frame.id] = Subscriber(routeId = frame.id, deviceId = frame.from)
            workerRouteToId[frame.id] = workerId
            ensureWorkerWatcherLocked(workerId)
        }
        val snap = orchestrator.observeWorkerSession(workerId).value
        respondOk(frame.id, SuperWireCodec.encodeWorkerSessionSnapshot(snap))
    }

    private suspend fun handleWorkerPrompt(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        val text = frame.params.str("text").orEmpty()
        val images = RelayFrames.parseImages(frame.params).map { ImagePart(data = it.data, mimeType = it.mimeType) }
        orchestrator.sendToWorker(workerId, text, images)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleWorkerStop(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        orchestrator.stopWorker(workerId)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleWorkerDelete(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        orchestrator.deleteWorker(workerId)
        broadcastWorkerEvent(workerId, buildSuperEvent("worker_deleted", buildJsonObject { put("workerId", workerId) }))
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleWorkerCompact(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        orchestrator.compactWorker(workerId)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleWorkerSetModel(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        val providerId = frame.params.str("providerId") ?: throw IllegalArgumentException("providerId is required")
        val modelId = frame.params.str("modelId") ?: throw IllegalArgumentException("modelId is required")
        val thinking = SuperWireCodec.parseThinkingLevel(frame.params.str("thinkingLevel")) ?: ThinkingLevel.OFF
        orchestrator.changeWorkerModel(workerId, providerId, modelId, thinking)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleWorkerSetThinking(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        val thinking = SuperWireCodec.parseThinkingLevel(frame.params.str("thinkingLevel"))
            ?: throw IllegalArgumentException("invalid thinkingLevel")
        orchestrator.changeWorkerThinking(workerId, thinking)
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleWorkerQuestion(frame: RelayServerFrame.Route) {
        val workerId = frame.params.str("workerId") ?: throw IllegalArgumentException("workerId is required")
        val requestId = frame.params.str("requestId") ?: throw IllegalArgumentException("requestId is required")
        val dismissed = frame.params.bool("dismissed") ?: false
        if (dismissed) {
            orchestrator.dismissWorkerQuestion(workerId, requestId)
        } else {
            val answers = SuperWireCodec.decodeAnswers(frame.params["answers"] as? JsonArray)
            orchestrator.answerWorkerQuestion(workerId, requestId, answers)
        }
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private suspend fun handleTimersList(frame: RelayServerFrame.Route) {
        val timers = orchestrator.listSuperTimers()
        respondOk(
            frame.id,
            buildJsonObject {
                put("timers", buildJsonArray { timers.forEach { add(SuperWireCodec.encodeTimerItem(it)) } })
            },
        )
    }

    private suspend fun handleTimersSave(frame: RelayServerFrame.Route) {
        val id = frame.params.str("id")
        val timerObj = frame.params["timer"] as? JsonObject
            ?: throw IllegalArgumentException("timer object is required")
        val request = SuperWireCodec.decodeTimerSaveRequest(timerObj)
            ?: throw IllegalArgumentException("invalid timer payload")
        val saved = orchestrator.saveSuperTimer(id, request)
            ?: throw WorkerNotFoundException(id ?: "timer")
        respondOk(frame.id, buildJsonObject { put("timer", SuperWireCodec.encodeTimerItem(saved)) })
    }

    private suspend fun handleTimersToggle(frame: RelayServerFrame.Route) {
        val id = frame.params.str("id") ?: throw IllegalArgumentException("id is required")
        val enabled = frame.params.bool("enabled") ?: throw IllegalArgumentException("enabled is required")
        val saved = orchestrator.toggleSuperTimer(id, enabled)
            ?: throw WorkerNotFoundException("timer:$id")
        respondOk(frame.id, buildJsonObject { put("timer", SuperWireCodec.encodeTimerItem(saved)) })
    }

    private suspend fun handleTimersDelete(frame: RelayServerFrame.Route) {
        val id = frame.params.str("id") ?: throw IllegalArgumentException("id is required")
        val deleted = orchestrator.deleteSuperTimer(id)
        respondOk(frame.id, buildJsonObject { put("deleted", deleted) })
    }

    private suspend fun handleTimersRunNow(frame: RelayServerFrame.Route) {
        val id = frame.params.str("id") ?: throw IllegalArgumentException("id is required")
        val ok = orchestrator.runSuperTimerNow(id)
        if (!ok) {
            reject(frame, "not_found", "Timer not found or run failed: $id")
            return
        }
        respondOk(frame.id, buildJsonObject { put("ok", true) })
    }

    private fun startMainCollectors() {
        mainBroadcastJob?.cancel()
        mainBroadcastJob = scope.launch {
            launch {
                var pendingJob: Job? = null
                orchestrator.threadState.drop(1).collect { state ->
                    if (!isActiveHost() || mainSubscribers.isEmpty()) return@collect
                    if (state.busy) {
                        if (pendingJob?.isActive != true) {
                            pendingJob = launch {
                                delay(STREAM_COALESCE_MS)
                                if (isActiveHost() && mainSubscribers.isNotEmpty()) {
                                    broadcastMain(buildSuperEvent("thread_state", SuperWireCodec.encodeThreadState(orchestrator.threadState.value)))
                                }
                            }
                        }
                    } else {
                        pendingJob?.cancel()
                        broadcastMain(buildSuperEvent("thread_state", SuperWireCodec.encodeThreadState(state)))
                    }
                }
            }
            launch {
                orchestrator.workers.drop(1).collect { workers ->
                    if (!isActiveHost() || mainSubscribers.isEmpty()) return@collect
                    broadcastMain(
                        buildSuperEvent(
                            "workers",
                            buildJsonObject {
                                put("workers", buildJsonArray { workers.forEach { add(SuperWireCodec.encodeWorkerRecord(it)) } })
                            },
                        ),
                    )
                }
            }
            launch {
                orchestrator.blueprints.drop(1).collect { blueprints ->
                    if (!isActiveHost() || mainSubscribers.isEmpty()) return@collect
                    broadcastMain(
                        buildSuperEvent(
                            "blueprints",
                            buildJsonObject {
                                put("blueprints", buildJsonArray { blueprints.forEach { add(SuperWireCodec.encodeBlueprint(it)) } })
                            },
                        ),
                    )
                }
            }
        }
    }

    private fun ensureWorkerWatcherLocked(workerId: String) {
        if (workerWatchJobs[workerId]?.isActive == true) return
        val flow = orchestrator.observeWorkerSession(workerId)
        workerWatchJobs[workerId] = scope.launch {
            var pendingJob: Job? = null
            flow.drop(1).collect { snap ->
                if (!isActiveHost() || workerSubscribers[workerId].isNullOrEmpty()) return@collect
                if (snap.streaming) {
                    if (pendingJob?.isActive != true) {
                        pendingJob = launch {
                            delay(STREAM_COALESCE_MS)
                            if (isActiveHost() && !workerSubscribers[workerId].isNullOrEmpty()) {
                                broadcastWorkerEvent(
                                    workerId,
                                    buildSuperEvent("worker_snapshot", SuperWireCodec.encodeWorkerSessionSnapshot(flow.value)),
                                )
                            }
                        }
                    }
                } else {
                    pendingJob?.cancel()
                    broadcastWorkerEvent(
                        workerId,
                        buildSuperEvent("worker_snapshot", SuperWireCodec.encodeWorkerSessionSnapshot(snap)),
                    )
                }
            }
        }
    }

    private fun buildStatePayload(): JsonObject = buildJsonObject {
        put("epoch", currentEpoch())
        put("seq", seqCounter.get())
        put("threadState", SuperWireCodec.encodeThreadState(orchestrator.threadState.value))
        put("workers", buildJsonArray { orchestrator.workers.value.forEach { add(SuperWireCodec.encodeWorkerRecord(it)) } })
        put("blueprints", buildJsonArray { orchestrator.blueprints.value.forEach { add(SuperWireCodec.encodeBlueprint(it)) } })
    }

    private fun buildSuperEvent(kind: String, payload: JsonObject): JsonObject = buildJsonObject {
        put("type", "super_event")
        put("kind", kind)
        put("payload", payload)
    }

    private fun broadcastMain(event: JsonObject) {
        val subs = synchronized(subLock) { mainSubscribers.values.toList() }
        if (subs.isEmpty()) return
        val seq = seqCounter.incrementAndGet()
        subs.forEach { sub ->
            send(RelayFrames.routeEvent(sub.routeId, seq, event))
        }
    }

    private fun broadcastWorkerEvent(workerId: String, event: JsonObject) {
        val subs = synchronized(subLock) { workerSubscribers[workerId]?.values?.toList().orEmpty() }
        if (subs.isEmpty()) return
        val seq = seqCounter.incrementAndGet()
        subs.forEach { sub ->
            send(RelayFrames.routeEvent(sub.routeId, seq, event))
        }
    }

    private fun respondOk(routeId: String, result: JsonObject) {
        send(RelayFrames.routeOk(routeId, result))
    }

    private fun reject(frame: RelayServerFrame.Route, code: String, message: String) {
        send(RelayFrames.routeError(frame.id, code, message))
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private suspend fun resolveSafeRemoteArtifactFile(refOrPath: String): File? {
        val cleaned = refOrPath.trim().trim('<', '>', '"', '\'')
        require(cleaned.isNotEmpty()) { "ref is required" }
        if (cleaned.startsWith(SuperRuntime.WORKER_ARTIFACT_SCHEME)) {
            return orchestrator.resolveArtifactFile(cleaned)
        }
        require(!cleaned.startsWith("/") && !cleaned.startsWith("\\") && !File(cleaned).isAbsolute) {
            "artifact ref must be worker:// or workspace-relative path"
        }
        val workspaceRoot = orchestrator.routerWorkspaceDir().canonicalFile
        val resolved = File(workspaceRoot, cleaned).canonicalFile
        val rootPath = workspaceRoot.toPath()
        val resolvedPath = resolved.toPath()
        require(resolvedPath.startsWith(rootPath) && resolvedPath != rootPath) {
            "artifact path escapes workspace root"
        }
        return resolved.takeIf { it.isFile }
    }

    companion object {
        private const val STREAM_COALESCE_MS = 120L
        private val SAFE_TRANSFER_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
    }
}
