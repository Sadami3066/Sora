package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteCallError
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteBotAdminClientTest {
    @Test
    fun createsUpdatesDeletesBotsAndProtectsDefaultIds() = runTest {
        val transport = FakeRemoteTransport(online = true)
        val client = RemoteBotAdminClient(transport)

        transport.result = { call ->
            when (call.method) {
                "bot.create" -> buildJsonObject {
                    put("bot", buildJsonObject { put("id", "research"); put("name", "Research") })
                }
                "bot.update" -> buildJsonObject {
                    put("bot", buildJsonObject { put("id", "research"); put("name", "Research Pro") })
                }
                else -> buildJsonObject { put("deleted", true); put("botId", "research") }
            }
        }

        val created = client.createBot(FakeRemoteTransport.DEVICE_ID, "Research")
        assertTrue(created is RemoteAdminResult.Ok)
        assertEquals("research", (created as RemoteAdminResult.Ok).value.id)

        val updated = client.updateBot(FakeRemoteTransport.DEVICE_ID, "research", name = "Research Pro")
        assertEquals("Research Pro", (updated as RemoteAdminResult.Ok).value.name)

        val delHome = client.deleteBot(FakeRemoteTransport.DEVICE_ID, "home")
        assertEquals("permission_denied", (delHome as RemoteAdminResult.Error).code)

        val deleted = client.deleteBot(FakeRemoteTransport.DEVICE_ID, "research")
        assertTrue(deleted is RemoteAdminResult.Ok)
    }

    @Test
    fun managesArchivesAndRewindAndPropagatesRemoteErrors() = runTest {
        val transport = FakeRemoteTransport(online = true)
        val client = RemoteBotAdminClient(transport)

        transport.result = { call ->
            when (call.method) {
                "bot.archives" -> buildJsonObject {
                    put(
                        "archives",
                        kotlinx.serialization.json.buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("archiveId", "arch-1")
                                    put("archivedAt", 100L)
                                    put("messageCount", 2)
                                    put("preview", "Draft")
                                },
                            )
                        },
                    )
                }
                "bot.archive_reset" -> buildJsonObject {
                    put("botId", "home")
                    put("newSessionId", "s-2")
                    put("archivedId", "arch-2")
                }
                "bot.archive_history" -> buildJsonObject {
                    put("archiveId", "arch-1")
                    put("messages", kotlinx.serialization.json.buildJsonArray {})
                }
                else -> buildJsonObject { put("ok", true) }
            }
        }

        val archives = client.listArchives(FakeRemoteTransport.DEVICE_ID, "home") as RemoteAdminResult.Ok
        assertEquals("arch-1", archives.value.single().archiveId)

        val reset = client.archiveAndReset(FakeRemoteTransport.DEVICE_ID, "home") as RemoteAdminResult.Ok
        assertEquals("s-2", reset.value.newSessionId)
        assertEquals("arch-2", reset.value.archivedId)

        val hist = client.readArchiveHistory(FakeRemoteTransport.DEVICE_ID, "home", "arch-1") as RemoteAdminResult.Ok
        assertTrue(hist.value.isEmpty())

        transport.failNext = RemoteCallError("conflict", "busy")
        val conflict = client.rewind(FakeRemoteTransport.DEVICE_ID, "home", 1) as RemoteAdminResult.Error
        assertEquals("conflict", conflict.code)
        assertEquals("bot.rewind", transport.calls.last().method)
        assertEquals(1, transport.calls.last().params.getValue("beforeUserTurnIndex").jsonPrimitive.content.toInt())
    }
}
