package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.host.platform.LinuxHostPlatform
import io.github.sadami3066.sora.host.platform.PathLayout
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.ToolActivityStatus
import io.github.sadami3066.sora.runtime.ToolTrace
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RemoteArtifactAndTerminalRoutesTest {
    private lateinit var tempDir: File
    private lateinit var controller: SoraController
    private lateinit var server: LocalControlServer
    private val http = OkHttpClient()

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("sora-remote-routes-test").toFile()
        val home = File(tempDir, ".sora")
        controller = SoraController(LinuxHostPlatform(PathLayout(home)))
        runBlocking { controller.bootstrap() }
        server = LocalControlServer(controller = controller, requestedPort = 0)
    }

    @After
    fun tearDown() {
        server.stop()
        runBlocking { controller.shutdown() }
        tempDir.deleteRecursively()
    }

    @Test
    fun parsesArchiveSessionKeysIncludingColonRemoteBotIds() {
        assertEquals(
            "remote:dev-1:bot-abc" to "arch-42",
            parseArchiveSessionKey("archive:remote:dev-1:bot-abc:arch-42"),
        )
        assertEquals(
            "local-bot" to "arch-1",
            parseArchiveSessionKey("archive:local-bot:arch-1"),
        )
        assertNull(parseArchiveSessionKey("session-123"))
        assertNull(parseArchiveSessionKey("archive:missingcolon"))
    }

    @Test
    fun findsPresentedArtifactAcrossLiveToolsAndNullableArtifactIdsAndBackslashes() {
        val histMsg = AssistantMessage(
            id = 1L,
            role = AssistantRole.ASSISTANT,
            text = "",
            steps = listOf(
                AssistantStep.Tool(
                    ToolTrace(
                        id = 1L,
                        toolCallId = "tc-hist",
                        name = "present",
                        arguments = emptyMap(),
                        output = """{"items":[{"type":"file","path":"C:\\work\\out\\old.txt"}]}""",
                        status = ToolActivityStatus.DONE,
                    ),
                ),
            ),
        )
        val liveTrace = ToolTrace(
            id = 2L,
            toolCallId = "tc-live",
            name = "present",
            arguments = emptyMap(),
            output = """{"items":[{"type":"image","path":"/tmp/live.png","name":"live.png"}]}""",
            status = ToolActivityStatus.DONE,
        )

        val liveHit = findPresentedRemoteArtifact(
            messages = listOf(histMsg),
            liveTools = listOf(liveTrace),
            requestedArtifactId = null,
            requestedPath = "/tmp/live.png",
        )
        assertNotNull(liveHit)
        assertNull(liveHit!!.artifactId)
        assertEquals("live.png", liveHit.name)

        val slashNormHit = findPresentedRemoteArtifact(
            messages = listOf(histMsg),
            liveTools = emptyList(),
            requestedArtifactId = null,
            requestedPath = "C:/work/out/old.txt",
        )
        assertNotNull(slashNormHit)
        assertEquals("old.txt", slashNormHit!!.name)
    }

    @Test
    fun terminalRouteUsesLocalBotCwdAndReturns503ForOfflineRemoteBot() = runBlocking {
        val port = server.start()
        val botWs = File(tempDir, "bot-cwd-repo").apply { mkdirs() }
        val createBotReq = Request.Builder()
            .url("http://127.0.0.1:$port/api/v1/bots")
            .header("Authorization", "Bearer ${server.bearerToken}")
            .post("""{"customCwd":"${botWs.absolutePath}","name":"TermBot"}""".toRequestBody("application/json".toMediaType()))
            .build()
        val createdBotId = http.newCall(createBotReq).execute().use { resp ->
            assertEquals(201, resp.code)
            Json.parseToJsonElement(resp.body.string()).jsonObject.getValue("id").jsonPrimitive.content
        }

        // Local bot terminal opens in the bot's working directory
        val openLocalTermReq = Request.Builder()
            .url("http://127.0.0.1:$port/api/v1/terminals")
            .header("Authorization", "Bearer ${server.bearerToken}")
            .post("""{"botId":"$createdBotId"}""".toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(openLocalTermReq).execute().use { resp ->
            assertEquals(201, resp.code)
            val json = Json.parseToJsonElement(resp.body.string()).jsonObject
            assertEquals(botWs.canonicalPath, File(json.getValue("cwd").jsonPrimitive.content).canonicalPath)
            assertEquals(createdBotId, json.getValue("botId").jsonPrimitive.content)
            val termId = json.getValue("id").jsonPrimitive.content
            // Close PTY cleanly
            val closeReq = Request.Builder()
                .url("http://127.0.0.1:$port/api/v1/terminals/$termId")
                .header("Authorization", "Bearer ${server.bearerToken}")
                .delete()
                .build()
            http.newCall(closeReq).execute().close()
        }

        // Offline / unknown remote bot terminal must return 503 with device_offline
        val openOfflineRemoteReq = Request.Builder()
            .url("http://127.0.0.1:$port/api/v1/terminals")
            .header("Authorization", "Bearer ${server.bearerToken}")
            .post("""{"botId":"remote:offline-dev:bot-1"}""".toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(openOfflineRemoteReq).execute().use { resp ->
            assertEquals(503, resp.code)
            val body = resp.body.string()
            assertTrue(body.contains("device_offline"))
        }
    }
}
