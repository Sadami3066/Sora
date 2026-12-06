package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.HistoryWireCodec
import io.github.sadami3066.sora.data.relay.RelayFrames
import io.github.sadami3066.sora.data.relay.RemoteCallCodes
import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import io.github.sadami3066.sora.runtime.AssistantMessage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class RemoteBotSummary(
    val id: String,
    val name: String,
    val avatar: String? = null,
    val enabledInSuper: Boolean? = null,
    val customCwd: String? = null,
)

data class RemoteBotArchiveItem(
    val archiveId: String,
    val archivedAt: Long,
    val messageCount: Int = 0,
    val preview: String = "",
)

data class RemoteArchiveResetResult(
    val botId: String,
    val newSessionId: String,
    val archivedId: String? = null,
)

sealed interface RemoteAdminResult<out T> {
    data class Ok<T>(val value: T) : RemoteAdminResult<T>
    data class Error(val code: String, val message: String) : RemoteAdminResult<Nothing>
}

class RemoteBotAdminClient(
    private val transport: RemoteAgentTransport,
) {
    suspend fun createBot(
        deviceId: String,
        name: String,
        avatarDataUrl: String? = null,
        intro: String? = null,
        enabledInSuper: Boolean? = null,
        customCwd: String? = null,
    ): RemoteAdminResult<RemoteBotSummary> {
        checkReady(deviceId, CAP_BOT_MANAGE)?.let { return it }
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            return RemoteAdminResult.Error("bad_request", "name is required")
        }
        val params = buildJsonObject {
            put("name", cleanName)
            avatarDataUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { put("avatar", it) }
            intro?.trim()?.takeIf { it.isNotEmpty() }?.let { put("intro", it) }
            enabledInSuper?.let { put("enabledInSuper", it) }
            customCwd?.trim()?.takeIf { it.isNotEmpty() }?.let { put("cwd", it) }
        }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.create", params)) {
            is RemoteCallOutcome.Ok -> {
                val bot = parseBot(outcome.result?.get("bot") as? JsonObject)
                    ?: return RemoteAdminResult.Error("bad_response", "invalid bot response")
                RemoteAdminResult.Ok(bot)
            }
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun updateBot(
        deviceId: String,
        botId: String,
        name: String? = null,
        avatarDataUrl: String? = null,
        clearAvatar: Boolean = false,
        intro: String? = null,
        clearIntro: Boolean = false,
        enabledInSuper: Boolean? = null,
        customCwd: String? = null,
        clearCustomCwd: Boolean = false,
    ): RemoteAdminResult<RemoteBotSummary> {
        checkReady(deviceId, CAP_BOT_MANAGE)?.let { return it }
        val params = buildJsonObject {
            put("botId", botId)
            name?.trim()?.let { put("name", it) }
            if (clearAvatar) {
                put("avatar", JsonNull)
            } else {
                avatarDataUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { put("avatar", it) }
            }
            if (clearIntro) {
                put("intro", JsonNull)
            } else {
                intro?.trim()?.let { put("intro", it) }
            }
            enabledInSuper?.let { put("enabledInSuper", it) }
            if (clearCustomCwd) {
                put("cwd", JsonNull)
            } else {
                customCwd?.trim()?.takeIf { it.isNotEmpty() }?.let { put("cwd", it) }
            }
        }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.update", params)) {
            is RemoteCallOutcome.Ok -> {
                val bot = parseBot(outcome.result?.get("bot") as? JsonObject)
                    ?: return RemoteAdminResult.Error("bad_response", "invalid bot response")
                RemoteAdminResult.Ok(bot)
            }
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun deleteBot(deviceId: String, botId: String): RemoteAdminResult<Boolean> {
        if (botId == "home") {
            return RemoteAdminResult.Error("permission_denied", "default bot cannot be deleted")
        }
        checkReady(deviceId, CAP_BOT_MANAGE)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.delete", buildJsonObject { put("botId", botId) })) {
            is RemoteCallOutcome.Ok -> RemoteAdminResult.Ok(true)
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun listArchives(
        deviceId: String,
        botId: String,
    ): RemoteAdminResult<List<RemoteBotArchiveItem>> {
        if (deviceId !in transport.onlineDevices.value) {
            return RemoteAdminResult.Error(RemoteCallCodes.NOT_CONNECTED, "device is offline")
        }
        val params = buildJsonObject { put("botId", botId) }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.archives", params)) {
            is RemoteCallOutcome.Ok -> {
                val parsed = RelayFrames.parseArchivedSessions(outcome.result).map { dto ->
                    RemoteBotArchiveItem(
                        archiveId = dto.archiveId,
                        archivedAt = dto.archivedAt,
                        messageCount = dto.messageCount,
                        preview = dto.preview,
                    )
                }
                RemoteAdminResult.Ok(parsed)
            }
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun archiveAndReset(
        deviceId: String,
        botId: String,
    ): RemoteAdminResult<RemoteArchiveResetResult> {
        checkReady(deviceId, CAP_BOT_MANAGE)?.let { return it }
        val params = buildJsonObject { put("botId", botId) }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.archive_reset", params)) {
            is RemoteCallOutcome.Ok -> {
                val obj = outcome.result
                val newSessionId = obj.stringOrNull("newSessionId")
                    ?: return RemoteAdminResult.Error("bad_response", "missing newSessionId")
                RemoteAdminResult.Ok(
                    RemoteArchiveResetResult(
                        botId = obj.stringOrNull("botId") ?: botId,
                        newSessionId = newSessionId,
                        archivedId = obj.stringOrNull("archivedId"),
                    ),
                )
            }
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun readArchiveHistory(
        deviceId: String,
        botId: String,
        archiveId: String,
    ): RemoteAdminResult<List<AssistantMessage>> {
        if (deviceId !in transport.onlineDevices.value) {
            return RemoteAdminResult.Error(RemoteCallCodes.NOT_CONNECTED, "device is offline")
        }
        val params = buildJsonObject {
            put("botId", botId)
            put("archiveId", archiveId)
        }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.archive_history", params)) {
            is RemoteCallOutcome.Ok -> RemoteAdminResult.Ok(
                HistoryWireCodec.decodeMessages(outcome.result?.get("messages") as? JsonArray),
            )
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun rewind(
        deviceId: String,
        botId: String,
        beforeUserTurnIndex: Int,
    ): RemoteAdminResult<Boolean> {
        checkReady(deviceId, CAP_BOT_MANAGE)?.let { return it }
        if (beforeUserTurnIndex < 0) {
            return RemoteAdminResult.Error("bad_request", "beforeUserTurnIndex must be non-negative")
        }
        val params = buildJsonObject {
            put("botId", botId)
            put("beforeUserTurnIndex", beforeUserTurnIndex)
        }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.rewind", params)) {
            is RemoteCallOutcome.Ok -> RemoteAdminResult.Ok(true)
            is RemoteCallOutcome.Failed -> RemoteAdminResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private fun checkReady(deviceId: String, capability: String): RemoteAdminResult.Error? {
        if (deviceId !in transport.onlineDevices.value) {
            return RemoteAdminResult.Error(RemoteCallCodes.NOT_CONNECTED, "device is offline")
        }
        if (!transport.supportsPeerCapability(deviceId, capability)) {
            return RemoteAdminResult.Error(CAPABILITY_UNAVAILABLE, "peer upgrade required")
        }
        return null
    }

    private fun parseBot(json: JsonObject?): RemoteBotSummary? {
        val obj = json ?: return null
        val id = obj.stringOrNull("id") ?: return null
        return RemoteBotSummary(
            id = id,
            name = obj.stringOrNull("name") ?: id,
            avatar = obj.stringOrNull("avatar"),
            enabledInSuper = obj["enabledInSuper"]?.jsonPrimitive?.booleanOrNull,
            customCwd = obj.stringOrNull("customCwd"),
        )
    }

    private fun JsonObject?.stringOrNull(key: String): String? =
        (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }

    companion object {
        const val CAP_BOT_MANAGE = "bot-manage"
        const val CAPABILITY_UNAVAILABLE = "capability_unavailable"
    }
}
