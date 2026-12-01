package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.BotCapabilitiesSummary
import io.github.sadami3066.sora.runtime.MemoryAccessScope
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.ModelOption
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.ProviderSummary
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionOption
import io.github.sadami3066.sora.runtime.SessionUsage
import io.github.sadami3066.sora.runtime.SuperHostSnapshotData
import io.github.sadami3066.sora.runtime.SuperModelCatalog
import io.github.sadami3066.sora.runtime.SuperRouterExport
import io.github.sadami3066.sora.runtime.SuperRuntimeSettings
import io.github.sadami3066.sora.runtime.SuperSettingsPatch
import io.github.sadami3066.sora.runtime.SuperThreadState
import io.github.sadami3066.sora.runtime.SuperTimerExport
import io.github.sadami3066.sora.runtime.SuperTimerItem
import io.github.sadami3066.sora.runtime.SuperTimerSaveRequest
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.ToolActivityStatus
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.runtime.WorkerArtifactRef
import io.github.sadami3066.sora.runtime.WorkerCardRef
import io.github.sadami3066.sora.runtime.WorkerOutcome
import io.github.sadami3066.sora.runtime.WorkerRunRecord
import io.github.sadami3066.sora.runtime.WorkerSessionSnapshot
import io.github.sadami3066.sora.runtime.WorkerStatus
import io.github.sadami3066.sora.runtime.WorkerStepSnapshot
import io.github.sadami3066.sora.runtime.superagent.WorkerHistoryWireCodec
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object SuperWireCodec {
    const val MAX_SNAPSHOT_GZIP_BYTES: Int = 6 * 1024 * 1024
    private val JSON = Json { ignoreUnknownKeys = true }
    private val INLINE_BASE64_IMAGE_REGEX =
        Regex(""""data"\s*:\s*"[A-Za-z0-9+/=]{16384,}"\s*,\s*"mimeType"\s*:\s*"image/[^"]+"""")

    fun encodeThreadState(state: SuperThreadState, maxChars: Int = WorkerHistoryWireCodec.DEFAULT_WIRE_BUDGET_CHARS): JsonObject {
        val budgeted = WorkerHistoryWireCodec.encodeMessagesBudgeted(state.messages, maxChars = maxChars)
        return buildJsonObject {
            put("messages", budgeted.messages)
            put("busy", state.busy)
            put("streamingText", state.streamingText)
            put("streamingReasoning", state.streamingReasoning)
            if (state.streamingSteps.isNotEmpty()) {
                put("streamingSteps", WorkerHistoryWireCodec.encodeSteps(state.streamingSteps))
            }
            state.activeToolText?.let { put("activeToolText", it) }
            put("providerId", state.providerId)
            put("modelId", state.modelId)
            put("modelLabel", state.modelLabel)
            put("thinkingLevel", state.thinkingLevel.name)
            put("thinkingLevels", buildJsonArray { state.thinkingLevels.forEach { add(JsonPrimitive(it.name)) } })
            state.usage?.let { put("usage", encodeUsage(it)) }
            state.pendingQuestion?.let { put("pendingQuestion", encodePendingQuestion(it)) }
            put("ready", state.ready)
            state.error?.let { put("error", it) }
            put("archivedCount", state.archivedCount)
        }
    }

    fun decodeThreadState(obj: JsonObject): SuperThreadState {
        val messages = WorkerHistoryWireCodec.decodeMessages(obj["messages"] as? JsonArray)
        val levels = (obj["thinkingLevels"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::parseThinkingLevel) }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(ThinkingLevel.OFF)
        return SuperThreadState(
            messages = messages,
            busy = obj.bool("busy") ?: false,
            streamingText = obj.str("streamingText").orEmpty(),
            streamingReasoning = obj.str("streamingReasoning").orEmpty(),
            streamingSteps = WorkerHistoryWireCodec.decodeSteps(obj["streamingSteps"] as? JsonArray),
            activeToolText = obj.str("activeToolText"),
            providerId = obj.str("providerId").orEmpty(),
            modelId = obj.str("modelId").orEmpty(),
            modelLabel = obj.str("modelLabel").orEmpty(),
            thinkingLevel = parseThinkingLevel(obj.str("thinkingLevel")) ?: ThinkingLevel.OFF,
            thinkingLevels = levels,
            usage = (obj["usage"] as? JsonObject)?.let(::decodeUsage),
            pendingQuestion = (obj["pendingQuestion"] as? JsonObject)?.let(::decodePendingQuestion),
            ready = obj.bool("ready") ?: true,
            error = obj.str("error"),
            archivedCount = obj.int("archivedCount") ?: 0,
        )
    }

    fun encodeWorkerRecord(record: WorkerRunRecord): JsonObject = buildJsonObject {
        val deviceId = record.deviceId.trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
        val canonicalRef = SuperRuntime.toCanonicalBotRef(record.botRef, deviceId)
        val normalizedAvatar = AvatarCodec.normalizeToDataUrl(record.botAvatar)
        put("workerId", record.workerId)
        put("botRef", canonicalRef)
        put("botId", record.botId)
        put("botName", record.botName)
        normalizedAvatar?.let { put("botAvatar", it) }
        put("deviceId", deviceId)
        put("deviceName", record.deviceName)
        put("title", record.title)
        put("status", record.status.name)
        put("lastOutcome", record.lastOutcome.name)
        put("turnCount", record.turnCount)
        put("createdAt", record.createdAt)
        put("updatedAt", record.updatedAt)
        put("lastProgressAt", record.lastProgressAt)
        record.lastSummary?.let { put("lastSummary", it) }
        put("lastTurnSilent", record.lastTurnSilent)
        record.lastError?.let { put("lastError", it) }
        record.activeStepText?.let { put("activeStepText", it) }
        put("steps", buildJsonArray { record.steps.forEach { add(encodeStepSnapshot(it)) } })
        put("artifacts", buildJsonArray { record.artifacts.forEach { add(encodeArtifactRef(it)) } })
        put("cards", buildJsonArray { record.cards.forEach { add(encodeCardRef(it)) } })
        record.pendingQuestion?.let { put("pendingQuestion", encodePendingQuestion(it)) }
        put("remoteLastSeq", record.remoteLastSeq)
        if (record.linkOffline) put("linkOffline", true)
    }

    fun decodeWorkerRecord(obj: JsonObject): WorkerRunRecord? {
        val workerId = obj.str("workerId") ?: return null
        val rawBotRef = obj.str("botRef") ?: return null
        val botId = obj.str("botId") ?: return null
        val rawDeviceId = obj.str("deviceId")?.trim()?.takeIf { it.isNotEmpty() }
            ?: SuperRuntime.parseAnyBotRef(rawBotRef)?.first
            ?: SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
        val canonicalRef = SuperRuntime.toCanonicalBotRef(rawBotRef, rawDeviceId)
        return WorkerRunRecord(
            workerId = workerId,
            botRef = canonicalRef,
            botId = botId,
            botName = obj.str("botName") ?: botId,
            botAvatar = obj.str("botAvatar")?.let(AvatarCodec::normalizeToDataUrl),
            deviceId = rawDeviceId,
            deviceName = obj.str("deviceName").orEmpty(),
            title = obj.str("title").orEmpty(),
            status = obj.str("status")?.let { runCatching { WorkerStatus.valueOf(it) }.getOrNull() } ?: WorkerStatus.IDLE,
            lastOutcome = obj.str("lastOutcome")?.let { runCatching { WorkerOutcome.valueOf(it) }.getOrNull() } ?: WorkerOutcome.NONE,
            turnCount = obj.int("turnCount") ?: 0,
            createdAt = obj.long("createdAt") ?: 0L,
            updatedAt = obj.long("updatedAt") ?: 0L,
            lastProgressAt = obj.long("lastProgressAt") ?: 0L,
            lastSummary = obj.str("lastSummary"),
            lastTurnSilent = obj.bool("lastTurnSilent") ?: false,
            lastError = obj.str("lastError"),
            activeStepText = obj.str("activeStepText"),
            steps = (obj["steps"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::decodeStepSnapshot) }.orEmpty(),
            artifacts = (obj["artifacts"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::decodeArtifactRef) }.orEmpty(),
            cards = (obj["cards"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::decodeCardRef) }.orEmpty(),
            pendingQuestion = (obj["pendingQuestion"] as? JsonObject)?.let(::decodePendingQuestion),
            remoteLastSeq = obj.long("remoteLastSeq") ?: 0L,
            linkOffline = obj.bool("linkOffline") ?: false,
        )
    }

    fun encodeBlueprint(bp: BotBlueprint): JsonObject = buildJsonObject {
        val deviceId = bp.deviceId.trim().ifEmpty { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID }
        val canonicalRef = SuperRuntime.toCanonicalBotRef(bp.ref, deviceId)
        val normalizedAvatar = AvatarCodec.normalizeToDataUrl(bp.avatar)
        put("ref", canonicalRef)
        put("botId", bp.botId)
        put("name", bp.name)
        normalizedAvatar?.let { put("avatar", it) }
        put("intro", bp.intro)
        put("deviceId", deviceId)
        put("deviceName", bp.deviceName)
        put("online", bp.online)
        put("supportsSuperWorker", bp.supportsSuperWorker)
        put("enabledInSuper", bp.enabledInSuper)
        put("usedWorkerSlots", bp.usedWorkerSlots)
        put("maxWorkerSlots", bp.maxWorkerSlots)
        put(
            "capabilities",
            buildJsonObject {
                put("skills", buildJsonArray { bp.capabilities.skills.forEach { add(JsonPrimitive(it)) } })
                put("plugins", buildJsonArray { bp.capabilities.plugins.forEach { add(JsonPrimitive(it)) } })
                put("mcpServers", buildJsonArray { bp.capabilities.mcpServers.forEach { add(JsonPrimitive(it)) } })
                put("screenTools", bp.capabilities.screenTools)
                put("miniappTools", bp.capabilities.miniappTools)
                put("browserTools", bp.capabilities.browserTools)
                put("memoryDispatch", bp.capabilities.memoryDispatch)
                put("memoryScope", bp.capabilities.memoryScope.name)
                if (bp.capabilities.disabledBaseTools.isNotEmpty()) {
                    put(
                        "disabledBaseTools",
                        buildJsonArray { bp.capabilities.disabledBaseTools.forEach { add(JsonPrimitive(it)) } },
                    )
                }
            },
        )
    }

    fun decodeBlueprint(obj: JsonObject): BotBlueprint? {
        val ref = obj.str("ref") ?: return null
        val botId = obj.str("botId") ?: return null
        val capsObj = obj["capabilities"] as? JsonObject
        val caps = if (capsObj != null) {
            BotCapabilitiesSummary(
                skills = capsObj.stringList("skills"),
                plugins = capsObj.stringList("plugins"),
                mcpServers = capsObj.stringList("mcpServers"),
                screenTools = capsObj.bool("screenTools") ?: false,
                miniappTools = capsObj.bool("miniappTools") ?: false,
                browserTools = capsObj.bool("browserTools") ?: false,
                memoryDispatch = capsObj.bool("memoryDispatch") ?: false,
                memoryScope = capsObj.str("memoryScope")?.let { runCatching { MemoryAccessScope.valueOf(it) }.getOrNull() }
                    ?: MemoryAccessScope.PERSONAL,
                disabledBaseTools = capsObj.stringList("disabledBaseTools"),
            )
        } else {
            BotCapabilitiesSummary()
        }
        val rawDeviceId = obj.str("deviceId")?.trim()?.takeIf { it.isNotEmpty() }
            ?: SuperRuntime.parseAnyBotRef(ref)?.first
            ?: SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
        val canonicalRef = SuperRuntime.toCanonicalBotRef(ref, rawDeviceId)
        return BotBlueprint(
            ref = canonicalRef,
            botId = botId,
            name = obj.str("name") ?: botId,
            avatar = obj.str("avatar")?.let(AvatarCodec::normalizeToDataUrl),
            intro = obj.str("intro").orEmpty(),
            deviceId = rawDeviceId,
            deviceName = obj.str("deviceName").orEmpty(),
            online = obj.bool("online") ?: true,
            capabilities = caps,
            supportsSuperWorker = obj.bool("supportsSuperWorker") ?: true,
            enabledInSuper = obj.bool("enabledInSuper") ?: false,
            usedWorkerSlots = obj.int("usedWorkerSlots") ?: 0,
            maxWorkerSlots = obj.int("maxWorkerSlots") ?: 5,
        )
    }

    fun encodeWorkerSessionSnapshot(snapshot: WorkerSessionSnapshot): JsonObject {
        val budgeted = WorkerHistoryWireCodec.encodeMessagesBudgeted(snapshot.messages)
        return buildJsonObject {
            put("workerId", snapshot.workerId)
            put("messages", budgeted.messages)
            put("streaming", snapshot.streaming)
            snapshot.activeToolText?.let { put("activeToolText", it) }
            put("providerId", snapshot.providerId)
            put("modelId", snapshot.modelId)
            put("modelLabel", snapshot.modelLabel)
            put("thinkingLevel", snapshot.thinkingLevel.name)
            put("thinkingLevels", buildJsonArray { snapshot.thinkingLevels.forEach { add(JsonPrimitive(it.name)) } })
            snapshot.usage?.let { put("usage", encodeUsage(it)) }
            put("loaded", snapshot.loaded)
            snapshot.error?.let { put("error", it) }
        }
    }

    fun decodeWorkerSessionSnapshot(obj: JsonObject): WorkerSessionSnapshot? {
        val workerId = obj.str("workerId") ?: return null
        val levels = (obj["thinkingLevels"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::parseThinkingLevel) }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(ThinkingLevel.OFF)
        return WorkerSessionSnapshot(
            workerId = workerId,
            messages = WorkerHistoryWireCodec.decodeMessages(obj["messages"] as? JsonArray),
            streaming = obj.bool("streaming") ?: false,
            activeToolText = obj.str("activeToolText"),
            providerId = obj.str("providerId").orEmpty(),
            modelId = obj.str("modelId").orEmpty(),
            modelLabel = obj.str("modelLabel").orEmpty(),
            thinkingLevel = parseThinkingLevel(obj.str("thinkingLevel")) ?: ThinkingLevel.OFF,
            thinkingLevels = levels,
            usage = (obj["usage"] as? JsonObject)?.let(::decodeUsage),
            loaded = obj.bool("loaded") ?: true,
            error = obj.str("error"),
        )
    }

    fun encodeSettings(settings: SuperRuntimeSettings): JsonObject = buildJsonObject {
        put("maxConcurrentWorkers", settings.maxConcurrentWorkers)
        put("maxSlotsPerBot", settings.maxSlotsPerBot)
        put("stallTimeoutMs", settings.stallTimeoutMs)
        put("questionTimeoutMs", settings.questionTimeoutMs)
        put("workerJobWake", settings.workerJobWake)
        put("coalesceWindowMs", settings.coalesceWindowMs)
        put("receiptMaxChars", settings.receiptMaxChars)
        put("idleEvictMs", settings.idleEvictMs)
        put("workerCompactionOverrideEnabled", settings.workerCompactionOverrideEnabled)
        put("workerCompactionTriggerPercent", settings.workerCompactionTriggerPercent)
    }

    fun decodeSettings(obj: JsonObject): SuperRuntimeSettings = SuperRuntimeSettings(
        maxConcurrentWorkers = obj.int("maxConcurrentWorkers") ?: 5,
        maxSlotsPerBot = obj.int("maxSlotsPerBot") ?: SuperRuntime.MAX_WORKERS_PER_BOT,
        stallTimeoutMs = obj.long("stallTimeoutMs") ?: (10 * 60_000L),
        questionTimeoutMs = obj.long("questionTimeoutMs") ?: (3 * 60_000L),
        workerJobWake = obj.bool("workerJobWake") ?: true,
        coalesceWindowMs = obj.long("coalesceWindowMs") ?: 1_500L,
        receiptMaxChars = obj.int("receiptMaxChars") ?: 1_500,
        idleEvictMs = obj.long("idleEvictMs") ?: (5 * 60_000L),
        workerCompactionOverrideEnabled = obj.bool("workerCompactionOverrideEnabled") ?: false,
        workerCompactionTriggerPercent = obj.int("workerCompactionTriggerPercent") ?: 75,
    ).normalized()

    fun encodeSettingsPatch(patch: SuperSettingsPatch): JsonObject = buildJsonObject {
        patch.maxConcurrentWorkers?.let { put("maxConcurrentWorkers", it) }
        patch.maxSlotsPerBot?.let { put("maxSlotsPerBot", it) }
        patch.stallTimeoutMs?.let { put("stallTimeoutMs", it) }
        patch.questionTimeoutMs?.let { put("questionTimeoutMs", it) }
        patch.workerJobWake?.let { put("workerJobWake", it) }
        patch.coalesceWindowMs?.let { put("coalesceWindowMs", it) }
        patch.receiptMaxChars?.let { put("receiptMaxChars", it) }
        patch.idleEvictMs?.let { put("idleEvictMs", it) }
        patch.workerCompactionOverrideEnabled?.let { put("workerCompactionOverrideEnabled", it) }
        patch.workerCompactionTriggerPercent?.let { put("workerCompactionTriggerPercent", it) }
    }

    fun decodeSettingsPatch(obj: JsonObject): SuperSettingsPatch = SuperSettingsPatch(
        maxConcurrentWorkers = obj.int("maxConcurrentWorkers"),
        maxSlotsPerBot = obj.int("maxSlotsPerBot"),
        stallTimeoutMs = obj.long("stallTimeoutMs"),
        questionTimeoutMs = obj.long("questionTimeoutMs"),
        workerJobWake = obj.bool("workerJobWake"),
        coalesceWindowMs = obj.long("coalesceWindowMs"),
        receiptMaxChars = obj.int("receiptMaxChars"),
        idleEvictMs = obj.long("idleEvictMs"),
        workerCompactionOverrideEnabled = obj.bool("workerCompactionOverrideEnabled"),
        workerCompactionTriggerPercent = obj.int("workerCompactionTriggerPercent"),
    )

    fun encodeTimerItem(item: SuperTimerItem): JsonObject = buildJsonObject {
        put("id", item.id)
        put("name", item.name)
        put("prompt", item.prompt)
        put("triggerType", item.triggerType)
        item.date?.let { put("date", it) }
        item.time?.let { put("time", it) }
        if (item.days.isNotEmpty()) {
            put("days", buildJsonArray { item.days.forEach { add(JsonPrimitive(it)) } })
        }
        item.cronExpression?.let { put("cronExpression", it) }
        put("enabled", item.enabled)
        put("sessionId", item.sessionId)
        put("sessionFile", item.sessionFile)
        put("cwd", item.cwd)
        item.nextRunAt?.let { put("nextRunAt", it) }
        item.lastDeliveredAt?.let { put("lastDeliveredAt", it) }
        item.lastError?.let { put("lastError", it) }
        put("createdAt", item.createdAt)
        put("updatedAt", item.updatedAt)
    }

    fun decodeTimerItem(obj: JsonObject): SuperTimerItem? {
        val id = obj.str("id") ?: return null
        val name = obj.str("name") ?: return null
        val prompt = obj.str("prompt") ?: return null
        val triggerType = obj.str("triggerType") ?: return null
        val sessionId = obj.str("sessionId") ?: return null
        return SuperTimerItem(
            id = id,
            name = name,
            prompt = prompt,
            triggerType = triggerType,
            date = obj.str("date"),
            time = obj.str("time"),
            days = (obj["days"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty(),
            cronExpression = obj.str("cronExpression"),
            enabled = obj.bool("enabled") ?: true,
            sessionId = sessionId,
            sessionFile = obj.str("sessionFile").orEmpty(),
            cwd = obj.str("cwd").orEmpty(),
            nextRunAt = obj.long("nextRunAt"),
            lastDeliveredAt = obj.long("lastDeliveredAt"),
            lastError = obj.str("lastError"),
            createdAt = obj.long("createdAt") ?: 0L,
            updatedAt = obj.long("updatedAt") ?: 0L,
        )
    }

    fun encodeTimerSaveRequest(req: SuperTimerSaveRequest): JsonObject = buildJsonObject {
        put("name", req.name)
        put("prompt", req.prompt)
        put("triggerType", req.triggerType)
        req.date?.let { put("date", it) }
        req.time?.let { put("time", it) }
        if (req.days.isNotEmpty()) {
            put("days", buildJsonArray { req.days.forEach { add(JsonPrimitive(it)) } })
        }
        req.cronExpression?.let { put("cronExpression", it) }
        put("enabled", req.enabled)
        put("sessionId", req.sessionId)
    }

    fun decodeTimerSaveRequest(obj: JsonObject): SuperTimerSaveRequest? {
        val name = obj.str("name") ?: return null
        val prompt = obj.str("prompt") ?: return null
        val triggerType = obj.str("triggerType") ?: return null
        return SuperTimerSaveRequest(
            name = name,
            prompt = prompt,
            triggerType = triggerType,
            date = obj.str("date"),
            time = obj.str("time"),
            days = (obj["days"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty(),
            cronExpression = obj.str("cronExpression"),
            enabled = obj.bool("enabled") ?: true,
            sessionId = obj.str("sessionId") ?: SuperRuntime.SUPER_THREAD_SESSION_ID,
        )
    }

    fun encodeModelCatalog(catalog: SuperModelCatalog): JsonObject = buildJsonObject {
        put(
            "providers",
            buildJsonArray {
                catalog.providers.forEach { p ->
                    val models = catalog.modelsByProvider[p.id].orEmpty()
                    add(
                        buildJsonObject {
                            put("id", p.id)
                            put("name", p.name)
                            put("modelCount", models.size)
                            p.baseUrl?.let { put("baseUrl", it) }
                            put("hasOAuth", p.hasOAuth)
                            put("supportsApiKey", p.supportsApiKey)
                            put("models", buildJsonArray {
                                models.forEach { m ->
                                    add(
                                        buildJsonObject {
                                            put("providerId", m.providerId)
                                            put("id", m.id)
                                            put("displayName", m.displayName)
                                            put("thinkingLevels", buildJsonArray {
                                                m.thinkingLevels.forEach { add(JsonPrimitive(it.name)) }
                                            })
                                        },
                                    )
                                }
                            })
                        },
                    )
                }
            },
        )
    }

    fun decodeModelCatalog(obj: JsonObject): SuperModelCatalog {
        val providers = mutableListOf<ProviderSummary>()
        val modelsByProvider = LinkedHashMap<String, List<ModelOption>>()
        (obj["providers"] as? JsonArray).orEmpty().forEach { elem ->
            val pObj = elem as? JsonObject ?: return@forEach
            val id = pObj.str("id") ?: return@forEach
            val name = pObj.str("name") ?: id
            val models = (pObj["models"] as? JsonArray).orEmpty().mapNotNull { mElem ->
                val mObj = mElem as? JsonObject ?: return@mapNotNull null
                val mId = mObj.str("id") ?: return@mapNotNull null
                val levels = (mObj["thinkingLevels"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::parseThinkingLevel) }
                    ?.takeIf { it.isNotEmpty() }
                    ?: listOf(ThinkingLevel.OFF)
                ModelOption(
                    providerId = mObj.str("providerId") ?: id,
                    id = mId,
                    displayName = mObj.str("displayName") ?: mId,
                    thinkingLevels = levels,
                )
            }
            providers += ProviderSummary(
                id = id,
                name = name,
                modelCount = pObj.int("modelCount") ?: models.size,
                baseUrl = pObj.str("baseUrl"),
                hasOAuth = pObj.bool("hasOAuth") ?: false,
                supportsApiKey = pObj.bool("supportsApiKey") ?: true,
            )
            modelsByProvider[id] = models
        }
        return SuperModelCatalog(providers = providers, modelsByProvider = modelsByProvider)
    }

    fun encodeAnswers(answers: List<QuestionAnswer>): JsonArray = buildJsonArray {
        answers.forEach { ans ->
            add(
                buildJsonObject {
                    put("id", ans.questionId)
                    put("selected", buildJsonArray { ans.selected.forEach { add(JsonPrimitive(it)) } })
                    ans.custom?.let { put("custom", it) }
                    put("skipped", ans.skipped)
                },
            )
        }
    }

    fun decodeAnswers(array: JsonArray?): List<QuestionAnswer> =
        array.orEmpty().mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val qId = obj.str("id") ?: obj.str("questionId") ?: return@mapNotNull null
            QuestionAnswer(
                questionId = qId,
                selected = obj.stringList("selected"),
                custom = obj.str("custom"),
                skipped = obj.bool("skipped") ?: false,
            )
        }

    fun encodeSnapshotGzip(snapshot: SuperHostSnapshotData): ByteArray {
        val raw = encodeSnapshotJson(snapshot).toString().toByteArray(Charsets.UTF_8)
        val compressed = gzip(raw)
        if (compressed.size <= MAX_SNAPSHOT_GZIP_BYTES) return compressed
        val strippedJsonl = stripLargeInlineImages(snapshot.router.sessionJsonl)
        val trimmed = snapshot.copy(router = snapshot.router.copy(sessionJsonl = strippedJsonl))
        return gzip(encodeSnapshotJson(trimmed).toString().toByteArray(Charsets.UTF_8))
    }

    fun decodeSnapshotGzip(gzipBytes: ByteArray): SuperHostSnapshotData? {
        val text = runCatching { gunzip(gzipBytes).toString(Charsets.UTF_8) }.getOrNull() ?: return null
        val obj = runCatching { JSON.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return decodeSnapshotJson(obj)
    }

    fun encodeSnapshotJson(snapshot: SuperHostSnapshotData): JsonObject = buildJsonObject {
        put("schemaVersion", snapshot.schemaVersion)
        put("exportedAt", snapshot.exportedAt)
        put("sourceDeviceId", snapshot.sourceDeviceId)
        put("sourceDeviceName", snapshot.sourceDeviceName)
        put("epoch", snapshot.epoch)
        put(
            "router",
            buildJsonObject {
                put("sessionJsonl", snapshot.router.sessionJsonl)
                put("instructionsFileName", snapshot.router.instructionsFileName)
                snapshot.router.instructionsContent?.let { put("instructionsContent", it) }
                snapshot.router.modelPreference?.let { m ->
                    put(
                        "modelPreference",
                        buildJsonObject {
                            put("providerId", m.providerId)
                            put("modelId", m.modelId)
                            put("thinkingLevel", m.thinkingLevel.name)
                        },
                    )
                }
            },
        )
        put("settings", encodeSettings(snapshot.settings))
        put(
            "canonicalWhitelist",
            buildJsonObject {
                snapshot.canonicalWhitelist.forEach { (k, v) -> put(k, v) }
            },
        )
        put(
            "canonicalWorkers",
            buildJsonArray {
                snapshot.canonicalWorkers.forEach { add(encodeWorkerRecord(it)) }
            },
        )
        put(
            "timers",
            buildJsonArray {
                snapshot.timers.forEach { t ->
                    add(
                        buildJsonObject {
                            put("name", t.name)
                            put("prompt", t.prompt)
                            put("triggerJson", t.triggerJson)
                            put("enabled", t.enabled)
                        },
                    )
                }
            },
        )
        if (snapshot.blueprints.isNotEmpty()) {
            put(
                "blueprints",
                buildJsonArray {
                    snapshot.blueprints.forEach { add(encodeBlueprint(it)) }
                },
            )
        }
    }

    fun decodeSnapshotJson(obj: JsonObject): SuperHostSnapshotData? {
        val sourceDeviceId = obj.str("sourceDeviceId") ?: return null
        val routerObj = obj["router"] as? JsonObject ?: return null
        val prefObj = routerObj["modelPreference"] as? JsonObject
        val modelPref = prefObj?.let { p ->
            val providerId = p.str("providerId") ?: return@let null
            val modelId = p.str("modelId") ?: return@let null
            ModelConfig(
                providerId = providerId,
                modelId = modelId,
                thinkingLevel = parseThinkingLevel(p.str("thinkingLevel")) ?: ThinkingLevel.OFF,
            )
        }
        val whitelist = LinkedHashMap<String, Boolean>()
        (obj["canonicalWhitelist"] as? JsonObject)?.forEach { (k, v) ->
            (v as? JsonPrimitive)?.booleanOrNull?.let { whitelist[k] = it }
        }
        val workers = (obj["canonicalWorkers"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.let(::decodeWorkerRecord) }
            .orEmpty()
        val timers = (obj["timers"] as? JsonArray)?.mapNotNull { elem ->
            val tObj = elem as? JsonObject ?: return@mapNotNull null
            val name = tObj.str("name") ?: return@mapNotNull null
            val prompt = tObj.str("prompt") ?: return@mapNotNull null
            val triggerJson = tObj.str("triggerJson") ?: return@mapNotNull null
            SuperTimerExport(
                name = name,
                prompt = prompt,
                triggerJson = triggerJson,
                enabled = tObj.bool("enabled") ?: true,
            )
        }.orEmpty()
        return SuperHostSnapshotData(
            schemaVersion = obj.int("schemaVersion") ?: 1,
            exportedAt = obj.long("exportedAt") ?: 0L,
            sourceDeviceId = sourceDeviceId,
            sourceDeviceName = obj.str("sourceDeviceName") ?: sourceDeviceId,
            epoch = obj.long("epoch") ?: 1L,
            router = SuperRouterExport(
                sessionJsonl = routerObj.str("sessionJsonl").orEmpty(),
                instructionsFileName = routerObj.str("instructionsFileName") ?: "AGENTS.md",
                instructionsContent = routerObj.str("instructionsContent"),
                modelPreference = modelPref,
            ),
            settings = (obj["settings"] as? JsonObject)?.let(::decodeSettings) ?: SuperRuntimeSettings(),
            canonicalWhitelist = whitelist,
            canonicalWorkers = workers,
            timers = timers,
            blueprints = (obj["blueprints"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.let(::decodeBlueprint) }
                .orEmpty(),
        )
    }

    private fun stripLargeInlineImages(jsonl: String): String =
        INLINE_BASE64_IMAGE_REGEX.replace(jsonl, """"type":"text","text":"[Image omitted in backup snapshot]"""")

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun gunzip(bytes: ByteArray): ByteArray {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            return input.readBytes()
        }
    }

    private fun encodeUsage(u: SessionUsage): JsonObject = buildJsonObject {
        put("contextTokens", u.contextTokens)
        put("contextWindow", u.contextWindow)
        put("inputTokens", u.inputTokens)
        put("outputTokens", u.outputTokens)
        put("cacheReadTokens", u.cacheReadTokens)
        put("cacheWriteTokens", u.cacheWriteTokens)
        put("cost", u.cost)
    }

    private fun decodeUsage(obj: JsonObject): SessionUsage = SessionUsage(
        contextTokens = obj.long("contextTokens") ?: 0L,
        contextWindow = obj.long("contextWindow") ?: 0L,
        inputTokens = obj.long("inputTokens") ?: 0L,
        outputTokens = obj.long("outputTokens") ?: 0L,
        cacheReadTokens = obj.long("cacheReadTokens") ?: 0L,
        cacheWriteTokens = obj.long("cacheWriteTokens") ?: 0L,
        cost = (obj["cost"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
    )

    private fun encodePendingQuestion(pq: PendingQuestion): JsonObject = buildJsonObject {
        put("requestId", pq.requestId)
        put("sessionId", pq.sessionId)
        put("toolCallId", pq.toolCallId)
        put(
            "questions",
            buildJsonArray {
                pq.questions.forEach { q ->
                    add(
                        buildJsonObject {
                            put("id", q.id)
                            q.header?.let { put("header", it) }
                            put("question", q.question)
                            put("multiSelect", q.multiSelect)
                            put(
                                "options",
                                buildJsonArray {
                                    q.options.forEach { opt ->
                                        add(
                                            buildJsonObject {
                                                put("label", opt.label)
                                                opt.description?.let { put("description", it) }
                                            },
                                        )
                                    }
                                },
                            )
                        },
                    )
                }
            },
        )
    }

    private fun decodePendingQuestion(obj: JsonObject): PendingQuestion? {
        val requestId = obj.str("requestId") ?: return null
        val questions = (obj["questions"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val qObj = elem as? JsonObject ?: return@mapNotNull null
            val qId = qObj.str("id") ?: return@mapNotNull null
            val text = qObj.str("question") ?: return@mapNotNull null
            val options = (qObj["options"] as? JsonArray).orEmpty().mapNotNull { oElem ->
                val oObj = oElem as? JsonObject ?: return@mapNotNull null
                val label = oObj.str("label") ?: return@mapNotNull null
                QuestionOption(label = label, description = oObj.str("description"))
            }
            UserQuestion(
                id = qId,
                header = qObj.str("header"),
                question = text,
                options = options,
                multiSelect = qObj.bool("multiSelect") ?: false,
            )
        }
        return PendingQuestion(
            requestId = requestId,
            sessionId = obj.str("sessionId").orEmpty(),
            toolCallId = obj.str("toolCallId").orEmpty(),
            questions = questions,
        )
    }

    private fun encodeStepSnapshot(step: WorkerStepSnapshot): JsonObject = buildJsonObject {
        put("callId", step.callId)
        put("toolName", step.toolName)
        put("argsJson", step.argsJson)
        put("status", step.status.name)
        step.outputPreview?.let { put("outputPreview", it) }
        put("isError", step.isError)
        put("updatedAt", step.updatedAt)
    }

    private fun decodeStepSnapshot(obj: JsonObject): WorkerStepSnapshot? {
        val callId = obj.str("callId") ?: return null
        val toolName = obj.str("toolName") ?: return null
        return WorkerStepSnapshot(
            callId = callId,
            toolName = toolName,
            argsJson = obj.str("argsJson") ?: "{}",
            status = obj.str("status")?.let { runCatching { ToolActivityStatus.valueOf(it) }.getOrNull() }
                ?: ToolActivityStatus.DONE,
            outputPreview = obj.str("outputPreview"),
            isError = obj.bool("isError") ?: false,
            updatedAt = obj.long("updatedAt") ?: 0L,
        )
    }

    private fun encodeArtifactRef(art: WorkerArtifactRef): JsonObject = buildJsonObject {
        put("artifactId", art.artifactId)
        put("workerId", art.workerId)
        put("botRef", art.botRef)
        put("kind", art.kind)
        put("path", art.path)
        put("name", art.name)
        art.title?.let { put("title", it) }
        art.mimeType?.let { put("mimeType", it) }
        art.sizeBytes?.let { put("sizeBytes", it) }
        art.remoteDeviceId?.let { put("remoteDeviceId", it) }
        art.remoteBotId?.let { put("remoteBotId", it) }
        art.remoteArtifactId?.let { put("remoteArtifactId", it) }
        put("createdAt", art.createdAt)
    }

    private fun decodeArtifactRef(obj: JsonObject): WorkerArtifactRef? {
        val artifactId = obj.str("artifactId") ?: return null
        val workerId = obj.str("workerId") ?: return null
        return WorkerArtifactRef(
            artifactId = artifactId,
            workerId = workerId,
            botRef = obj.str("botRef").orEmpty(),
            kind = obj.str("kind") ?: "file",
            path = obj.str("path").orEmpty(),
            name = obj.str("name") ?: artifactId,
            title = obj.str("title"),
            mimeType = obj.str("mimeType"),
            sizeBytes = obj.long("sizeBytes"),
            remoteDeviceId = obj.str("remoteDeviceId"),
            remoteBotId = obj.str("remoteBotId"),
            remoteArtifactId = obj.str("remoteArtifactId"),
            createdAt = obj.long("createdAt") ?: 0L,
        )
    }

    private fun encodeCardRef(card: WorkerCardRef): JsonObject = buildJsonObject {
        put("cardId", card.cardId)
        put("workerId", card.workerId)
        put("botRef", card.botRef)
        put("toolName", card.toolName)
        card.title?.let { put("title", it) }
        put("argsJson", card.argsJson)
        put("outputText", card.outputText)
        put("detailsJson", card.detailsJson)
        put("payloadJson", card.payloadJson)
        put("createdAt", card.createdAt)
    }

    private fun decodeCardRef(obj: JsonObject): WorkerCardRef? {
        val cardId = obj.str("cardId") ?: return null
        val workerId = obj.str("workerId") ?: return null
        return WorkerCardRef(
            cardId = cardId,
            workerId = workerId,
            botRef = obj.str("botRef").orEmpty(),
            toolName = obj.str("toolName").orEmpty(),
            title = obj.str("title"),
            argsJson = obj.str("argsJson") ?: "{}",
            outputText = obj.str("outputText").orEmpty(),
            detailsJson = obj.str("detailsJson").orEmpty(),
            payloadJson = obj.str("payloadJson") ?: "{}",
            createdAt = obj.long("createdAt") ?: 0L,
        )
    }

    fun parseThinkingLevel(raw: String?): ThinkingLevel? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return ThinkingLevel.entries.firstOrNull { it.name.equals(clean, ignoreCase = true) }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.stringList(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
}
