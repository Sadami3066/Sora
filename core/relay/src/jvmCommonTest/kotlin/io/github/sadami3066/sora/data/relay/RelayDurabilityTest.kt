package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.runtime.ConversationSummary
import io.github.sadami3066.sora.runtime.KeyValueStore
import io.github.sadami3066.sora.runtime.SecretStore
import io.github.sadami3066.sora.runtime.StoredPreference
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RelayDurabilityTest {
    private val defaultBots = listOf(RelayBot("home", "PI"))

    @Test
    fun botPromptDeduplicatesByClientRequestId() = runTest {
        val host = FakeAgentRuntime().apply {
            sessions = listOf(ConversationSummary("s-1", "Chat", 100L, "/s1.jsonl", "/home"))
        }
        val sent = mutableListOf<JsonObject>()
        val server = RemoteAgentServer(host, { defaultBots }, { sent.add(it); true }, backgroundScope)
        runCurrent()

        val params = buildJsonObject {
            put("botId", "home")
            put("sessionId", "s-1")
            put("text", "deploy once")
            put("clientRequestId", "req-dedupe-1")
        }

        server.handle(RelayServerFrame.Route(id = "r-1", from = "dev-2", method = "bot.prompt", params = params))
        runCurrent()
        server.handle(RelayServerFrame.Route(id = "r-2", from = "dev-2", method = "bot.prompt", params = params))
        runCurrent()

        assertEquals(listOf("deploy once"), host.sent)
        val okReplies = sent.filter { it["type"]?.jsonPrimitive?.content == "route_ok" }
        assertEquals(2, okReplies.size)
    }

    @Test
    fun botResumeIncludesPositiveHostEpoch() = runTest {
        val host = FakeAgentRuntime().apply {
            sessions = listOf(ConversationSummary("s-1", "Chat", 100L, "/s1.jsonl", "/home"))
        }
        val sent = mutableListOf<JsonObject>()
        val server = RemoteAgentServer(host, { defaultBots }, { sent.add(it); true }, backgroundScope)
        runCurrent()

        server.handle(
            RelayServerFrame.Route(
                id = "r-res",
                from = "dev-2",
                method = "bot.resume",
                params = buildJsonObject {
                    put("botId", "home")
                    put("sessionId", "s-1")
                    put("lastSeq", 0L)
                },
            ),
        )
        runCurrent()

        val ok = sent.first { it["type"]?.jsonPrimitive?.content == "route_ok" }
        val result = ok.getValue("result").jsonObject
        val epoch = result.getValue("hostEpoch").jsonPrimitive.long
        assertTrue("Expected positive hostEpoch in bot.resume response", epoch > 0L)
    }

    @Test
    fun clearRemoteBotPreviewClearsStalePreviewAndTimestamp() = runTest {
        val kv = object : KeyValueStore {
            private val state = MutableStateFlow<Map<String, StoredPreference>>(emptyMap())
            override val entries: Flow<Map<String, StoredPreference>> = state
            override suspend fun readAll(): Map<String, StoredPreference> = state.value
            override suspend fun edit(transform: (MutableMap<String, StoredPreference>) -> Unit) {
                state.value = state.value.toMutableMap().apply(transform)
            }
        }
        val secrets = object : SecretStore {
            private val map = MutableStateFlow<Map<String, String>>(emptyMap())
            override fun entries(prefix: String): Flow<Set<String>> = map.map { m ->
                m.keys.filter { it.startsWith("$prefix:") }.toSet()
            }
            override fun has(prefix: String, providerId: String): Flow<Boolean> = map.map { m ->
                m.containsKey("$prefix:$providerId")
            }
            override suspend fun read(prefix: String, providerId: String): String? = map.value["$prefix:$providerId"]
            override suspend fun readAll(prefix: String): Map<String, String> = map.value
            override suspend fun save(prefix: String, providerId: String, value: String?) {
                val next = map.value.toMutableMap()
                if (value == null) next.remove("$prefix:$providerId") else next["$prefix:$providerId"] = value
                map.value = next
            }
        }
        val relayStore = RelayStore(kv, secrets)
        relayStore.saveDevices(
            listOf(
                RelayDevice(
                    deviceId = "dev-remote",
                    name = "Workstation",
                    platform = "desktop",
                    online = true,
                    lastSeen = 100L,
                    bots = listOf(
                        RelayBot(
                            id = "bot-1",
                            name = "Coder",
                            lastMessagePreview = "Stale last message",
                            lastMessageAt = 9999L,
                        ),
                    ),
                ),
            ),
        )
        relayStore.save(
            RelayAccount(
                origin = "https://relay.example:8443",
                fingerprint = "ab".repeat(32),
                caPem = null,
                deviceId = "dev-local",
                deviceName = "Phone",
                accountId = "acct-1",
                enrolledAt = 1L,
            ),
            "tok-1",
        )
        val dispatcher = StandardTestDispatcher(testScheduler)
        val live = RelayLive(
            scope = backgroundScope,
            accounts = relayStore,
            host = FakeAgentRuntime(),
            appVersion = "0.1.2",
            io = dispatcher,
        )
        live.start()
        runCurrent()

        assertEquals("Stale last message", live.remoteBots.value.single().lastMessagePreview)
        live.clearRemoteBotPreview("dev-remote", "bot-1")
        runCurrent()

        val updatedBot = live.remoteBots.value.single()
        assertNull(updatedBot.lastMessagePreview)
        assertNull(updatedBot.lastMessageAt)
        val persistedBot = relayStore.readDevices().single().bots.single()
        assertNull(persistedBot.lastMessagePreview)
        assertNull(persistedBot.lastMessageAt)
        live.stop()
    }
}
