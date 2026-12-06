package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteCallCodes
import io.github.sadami3066.sora.data.relay.SuperWireCodec
import io.github.sadami3066.sora.runtime.SuperTimerItem
import io.github.sadami3066.sora.runtime.SuperTimerSaveRequest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteBotTimerClientTest {
    @Test
    fun supportsCrudAndRejectsMissingCapability() = runTest {
        val transport = FakeRemoteTransport(
            online = true,
            capabilities = listOf(RemoteBotTimerClient.CAP_BOT_TIMERS),
        )
        val client = RemoteBotTimerClient(transport)

        val sample = SuperTimerItem(
            id = "tmr-1",
            name = "Morning",
            prompt = "Report",
            triggerType = "daily",
            time = "09:00",
            enabled = true,
            targetBotId = "home",
            createdAt = 100L,
            updatedAt = 100L,
        )

        transport.result = { call ->
            when (call.method) {
                "bot.timers.list" -> buildJsonObject {
                    put("timers", buildJsonArray { add(SuperWireCodec.encodeTimerItem(sample)) })
                }
                "bot.timers.save" -> {
                    val timerObj = call.params.getValue("timer").jsonObject
                    assertEquals("home", timerObj.getValue("targetBotId").jsonPrimitive.content)
                    buildJsonObject {
                        put("timer", SuperWireCodec.encodeTimerItem(sample.copy(id = "tmr-2")))
                    }
                }
                "bot.timers.toggle" -> {
                    val enabled = call.params.getValue("enabled").jsonPrimitive.content.toBoolean()
                    buildJsonObject {
                        put("timer", SuperWireCodec.encodeTimerItem(sample.copy(enabled = enabled)))
                    }
                }
                "bot.timers.delete" -> buildJsonObject { put("deleted", true) }
                "bot.timers.run_now" -> buildJsonObject { put("ok", true) }
                else -> buildJsonObject {}
            }
        }

        val listed = client.list(FakeRemoteTransport.DEVICE_ID) as RemoteControlResult.Ok
        assertEquals(listOf("tmr-1"), listed.value.map { it.id })

        val saved = client.save(
            deviceId = FakeRemoteTransport.DEVICE_ID,
            id = null,
            request = SuperTimerSaveRequest(
                name = "Morning",
                prompt = "Report",
                triggerType = "daily",
                time = "09:00",
                enabled = true,
                targetBotId = "home",
            ),
        ) as RemoteControlResult.Ok
        assertEquals("tmr-2", saved.value.id)

        val toggled = client.toggle(FakeRemoteTransport.DEVICE_ID, "tmr-1", false) as RemoteControlResult.Ok
        assertEquals(false, toggled.value.enabled)

        val runRes = client.runNow(FakeRemoteTransport.DEVICE_ID, "tmr-1")
        assertTrue(runRes is RemoteControlResult.Ok)

        val deleted = client.delete(FakeRemoteTransport.DEVICE_ID, "tmr-1") as RemoteControlResult.Ok
        assertEquals(true, deleted.value)

        val legacyTransport = FakeRemoteTransport(online = true, capabilities = emptyList())
        val unsupported = RemoteBotTimerClient(legacyTransport).list(FakeRemoteTransport.DEVICE_ID)
        assertTrue(unsupported is RemoteControlResult.Error)
        assertEquals(RemoteBotControlClient.CAPABILITY_UNAVAILABLE, (unsupported as RemoteControlResult.Error).code)

        val offlineTransport = FakeRemoteTransport(online = false, capabilities = listOf(RemoteBotTimerClient.CAP_BOT_TIMERS))
        val offline = RemoteBotTimerClient(offlineTransport).list(FakeRemoteTransport.DEVICE_ID)
        assertEquals(RemoteCallCodes.NOT_CONNECTED, (offline as RemoteControlResult.Error).code)
    }
}
