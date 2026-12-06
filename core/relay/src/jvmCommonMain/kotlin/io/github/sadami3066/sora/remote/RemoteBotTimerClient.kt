package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteCallCodes
import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import io.github.sadami3066.sora.data.relay.SuperWireCodec
import io.github.sadami3066.sora.runtime.SuperTimerItem
import io.github.sadami3066.sora.runtime.SuperTimerSaveRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * RPC client for managing bot-bound timers on a paired peer device over Relay (`bot.timers.*`).
 */
class RemoteBotTimerClient(
    private val transport: RemoteAgentTransport,
) {
    suspend fun list(deviceId: String): RemoteControlResult<List<SuperTimerItem>> {
        checkCapability(deviceId)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.timers.list", buildJsonObject {})) {
            is RemoteCallOutcome.Ok -> {
                val array = outcome.result?.get("timers") as? JsonArray
                    ?: return RemoteControlResult.Error("bad_response", "invalid bot timers response")
                val items = array.mapNotNull { (it as? JsonObject)?.let(SuperWireCodec::decodeTimerItem) }
                RemoteControlResult.Ok(items)
            }
            is RemoteCallOutcome.Failed -> RemoteControlResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun save(
        deviceId: String,
        id: String? = null,
        request: SuperTimerSaveRequest,
    ): RemoteControlResult<SuperTimerItem> {
        checkCapability(deviceId)?.let { return it }
        val params = buildJsonObject {
            id?.trim()?.takeIf { it.isNotEmpty() }?.let { put("id", it) }
            put("timer", SuperWireCodec.encodeTimerSaveRequest(request))
        }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.timers.save", params)) {
            is RemoteCallOutcome.Ok -> {
                val obj = outcome.result?.get("timer") as? JsonObject
                    ?: return RemoteControlResult.Error("bad_response", "invalid bot timer save response")
                val item = SuperWireCodec.decodeTimerItem(obj)
                    ?: return RemoteControlResult.Error("bad_response", "malformed bot timer item")
                RemoteControlResult.Ok(item)
            }
            is RemoteCallOutcome.Failed -> RemoteControlResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun toggle(
        deviceId: String,
        id: String,
        enabled: Boolean,
    ): RemoteControlResult<SuperTimerItem> {
        checkCapability(deviceId)?.let { return it }
        val params = buildJsonObject {
            put("id", id)
            put("enabled", enabled)
        }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.timers.toggle", params)) {
            is RemoteCallOutcome.Ok -> {
                val obj = outcome.result?.get("timer") as? JsonObject
                    ?: return RemoteControlResult.Error("bad_response", "invalid bot timer toggle response")
                val item = SuperWireCodec.decodeTimerItem(obj)
                    ?: return RemoteControlResult.Error("bad_response", "malformed bot timer item")
                RemoteControlResult.Ok(item)
            }
            is RemoteCallOutcome.Failed -> RemoteControlResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun delete(
        deviceId: String,
        id: String,
    ): RemoteControlResult<Boolean> {
        checkCapability(deviceId)?.let { return it }
        val params = buildJsonObject { put("id", id) }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.timers.delete", params)) {
            is RemoteCallOutcome.Ok -> {
                val deleted = (outcome.result?.get("deleted") as? JsonPrimitive)?.booleanOrNull == true
                RemoteControlResult.Ok(deleted)
            }
            is RemoteCallOutcome.Failed -> RemoteControlResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun runNow(
        deviceId: String,
        id: String,
    ): RemoteControlResult<Unit> {
        checkCapability(deviceId)?.let { return it }
        val params = buildJsonObject { put("id", id) }
        return when (val outcome = transport.callWithOutcome(deviceId, "bot.timers.run_now", params)) {
            is RemoteCallOutcome.Ok -> RemoteControlResult.Ok(Unit)
            is RemoteCallOutcome.Failed -> RemoteControlResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private fun checkCapability(deviceId: String): RemoteControlResult.Error? {
        if (!transport.isRelayOnline.value) {
            return RemoteControlResult.Error(RemoteCallCodes.NOT_CONNECTED, "relay is not connected")
        }
        if (deviceId !in transport.onlineDevices.value) {
            return RemoteControlResult.Error(RemoteCallCodes.NOT_CONNECTED, "device is offline")
        }
        if (!transport.supportsPeerCapability(deviceId, CAP_BOT_TIMERS)) {
            return RemoteControlResult.Error(RemoteBotControlClient.CAPABILITY_UNAVAILABLE, "upgrade required")
        }
        return null
    }

    companion object {
        const val CAP_BOT_TIMERS = "bot-timers"
    }
}
