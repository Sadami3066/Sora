package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.host.platform.LinuxHostPlatform
import io.github.sadami3066.sora.host.platform.PathLayout
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GroupRoutesApiTest {
    private lateinit var tempDir: File
    private lateinit var controller: SoraController
    private lateinit var server: LocalControlServer
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("sora-group-api-test").toFile()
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

    private fun authReq(port: Int, path: String): Request.Builder =
        Request.Builder()
            .url("http://127.0.0.1:$port$path")
            .header("Authorization", "Bearer ${server.bearerToken}")

    private fun jsonBody(raw: String) = raw.toRequestBody("application/json".toMediaType())

    @Test
    fun groupCrudMembershipValidationWorkbenchAndDisbandKeepBotsIntact() {
        val port = runBlocking { server.start() }
        val projectDir = File(tempDir, "shared-repo").apply {
            mkdirs()
            File(this, "README.md").writeText("# Shared Repo")
        }

        // Create two non-home bots via /api/v1/bots
        val bot1Resp = http.newCall(
            authReq(port, "/api/v1/bots").post(jsonBody("""{"name":"Coder"}""")).build(),
        ).execute()
        assertEquals(201, bot1Resp.code)
        val bot1 = json.parseToJsonElement(bot1Resp.body!!.string()).jsonObject
        val bot1Id = bot1["id"]!!.jsonPrimitive.content
        val bot1Ref = "bot:${controller.currentSelfDeviceId()}:$bot1Id"

        val bot2Resp = http.newCall(
            authReq(port, "/api/v1/bots").post(jsonBody("""{"name":"Reviewer"}""")).build(),
        ).execute()
        assertEquals(201, bot2Resp.code)
        val bot2 = json.parseToJsonElement(bot2Resp.body!!.string()).jsonObject
        val bot2Id = bot2["id"]!!.jsonPrimitive.content
        val bot2Ref = "bot:${controller.currentSelfDeviceId()}:$bot2Id"

        // Home bot cannot join a group (400)
        val homeReject = http.newCall(
            authReq(port, "/api/v1/groups").post(
                jsonBody("""{"name":"Invalid","memberBotRefs":["bot:${controller.currentSelfDeviceId()}:home"]}"""),
            ).build(),
        ).execute()
        assertEquals(400, homeReject.code)

        // Create Group 1 with bot1 + shared workingDir
        val escapedPath = projectDir.absolutePath.replace("\\", "\\\\").replace("\"", "\\\"")
        val createResp = http.newCall(
            authReq(port, "/api/v1/groups").post(
                jsonBody(
                    """
                    {
                      "name":"CoreProject",
                      "projectBrief":"Keep API clean",
                      "workingDir":{"deviceId":"${controller.currentSelfDeviceId()}","path":"$escapedPath"},
                      "memberBotRefs":["$bot1Ref"]
                    }
                    """.trimIndent(),
                ),
            ).build(),
        ).execute()
        assertEquals(201, createResp.code)
        val group1 = json.parseToJsonElement(createResp.body!!.string()).jsonObject
        val group1Id = group1["id"]!!.jsonPrimitive.content
        assertEquals("CoreProject", group1["name"]!!.jsonPrimitive.content)

        // Create Group 2 and verify occupied bot returns 409
        val group2Resp = http.newCall(
            authReq(port, "/api/v1/groups").post(jsonBody("""{"name":"OtherGroup"}""")).build(),
        ).execute()
        assertEquals(201, group2Resp.code)
        val group2Id = json.parseToJsonElement(group2Resp.body!!.string()).jsonObject["id"]!!.jsonPrimitive.content

        val conflictResp = http.newCall(
            authReq(port, "/api/v1/groups/$group2Id/members").post(jsonBody("""{"botRefs":["$bot1Ref"]}""")).build(),
        ).execute()
        assertEquals(409, conflictResp.code)

        // Invite bot2 to Group 1
        val inviteResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/members").post(jsonBody("""{"botRefs":["$bot2Ref"]}""")).build(),
        ).execute()
        assertEquals(200, inviteResp.code)

        // Verify /api/v1/bots reflects groupId and groupName
        val botsAfterInvite = http.newCall(authReq(port, "/api/v1/bots").get().build()).execute()
        assertEquals(200, botsAfterInvite.code)
        val botArray = json.parseToJsonElement(botsAfterInvite.body!!.string()).jsonArray
        val bot1Dto = botArray.first { it.jsonObject["id"]!!.jsonPrimitive.content == bot1Id }.jsonObject
        assertEquals(group1Id, bot1Dto["groupId"]!!.jsonPrimitive.content)
        assertEquals("CoreProject", bot1Dto["groupName"]!!.jsonPrimitive.content)

        // Verify Workbench files route works with group:<id>
        val filesResp = http.newCall(authReq(port, "/api/v1/bots/group:$group1Id/files").get().build()).execute()
        assertEquals(200, filesResp.code)
        val entries = json.parseToJsonElement(filesResp.body!!.string()).jsonObject["entries"]!!.jsonArray
        assertTrue(entries.any { it.jsonObject["name"]!!.jsonPrimitive.content == "README.md" })

        // Verify Group attachment staging stream, message send with attachment, attachment download, and local artifact fetch
        val attPayload = "hello pure-relay group attachment".toByteArray()
        val stageResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/attachments/stream?name=notes.txt&mimeType=text/plain")
                .post(attPayload.toRequestBody("application/octet-stream".toMediaType()))
                .build(),
        ).execute()
        assertEquals(201, stageResp.code)
        val stagedJson = json.parseToJsonElement(stageResp.body!!.string()).jsonObject
        val attId = stagedJson["id"]!!.jsonPrimitive.content
        assertEquals(attPayload.size.toLong(), stagedJson["size"]!!.jsonPrimitive.content.toLong())

        val msgWithAttResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/messages").post(
                jsonBody("""{"text":"Inspect notes","attachments":[$stagedJson],"targetBotRefs":["$bot1Ref"]}"""),
            ).build(),
        ).execute()
        assertEquals(201, msgWithAttResp.code)
        val msgWithAttObj = json.parseToJsonElement(msgWithAttResp.body!!.string()).jsonObject
        assertEquals(1, msgWithAttObj["attachments"]!!.jsonArray.size)

        val dlAttResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/attachments/$attId?download=1").get().build(),
        ).execute()
        assertEquals(200, dlAttResp.code)
        assertEquals("hello pure-relay group attachment", dlAttResp.body!!.string())

        val encodedBot1ForArtifact = URLEncoder.encode(bot1Ref, Charsets.UTF_8)
        val artResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/artifacts/$encodedBot1ForArtifact/_path?path=README.md").get().build(),
        ).execute()
        assertEquals(200, artResp.code)
        assertTrue(artResp.body!!.string().isNotEmpty())

        // Verify Send & List messages in Group (including explicit queue mode)
        val sendResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/messages").post(
                jsonBody("""{"text":"Hello group","targetBotRefs":["$bot1Ref"],"mode":"queue"}"""),
            ).build(),
        ).execute()
        assertEquals(201, sendResp.code)
        val sentMsg = json.parseToJsonElement(sendResp.body!!.string()).jsonObject
        val sentMsgId = sentMsg["id"]!!.jsonPrimitive.content
        assertFalse(sentMsg["isBroadcast"]!!.jsonPrimitive.content.toBoolean())

        val stopResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/stop").post(
                jsonBody("""{"botRef":"$bot1Ref","messageId":"$sentMsgId","cancelQueued":false}"""),
            ).build(),
        ).execute()
        assertEquals(200, stopResp.code)

        // Stop + queue cancel on pending slot returns 200, then promote on aborted returns 400
        val encodedBot1Ref = URLEncoder.encode(bot1Ref, Charsets.UTF_8)
        val cancelResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/queue/$sentMsgId/$encodedBot1Ref").delete().build(),
        ).execute()
        assertEquals(200, cancelResp.code)
        val promoteResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/queue/$sentMsgId/$encodedBot1Ref/promote").post(jsonBody("{}")).build(),
        ).execute()
        assertEquals(400, promoteResp.code)

        val feedResp = http.newCall(authReq(port, "/api/v1/groups/$group1Id/messages").get().build()).execute()
        assertEquals(200, feedResp.code)
        val feedMessages = json.parseToJsonElement(feedResp.body!!.string()).jsonObject["messages"]!!.jsonArray
        assertEquals(2, feedMessages.size)
        assertEquals("Hello group", feedMessages.last().jsonObject["text"]!!.jsonPrimitive.content)

        // Kick bot2
        val encodedRef = URLEncoder.encode(bot2Ref, Charsets.UTF_8)
        val kickResp = http.newCall(
            authReq(port, "/api/v1/groups/$group1Id/members/$encodedRef").delete().build(),
        ).execute()
        assertEquals(200, kickResp.code)

        // Disband Group 1 and verify bots still exist and groupId cleared
        val deleteResp = http.newCall(authReq(port, "/api/v1/groups/$group1Id").delete().build()).execute()
        assertEquals(200, deleteResp.code)

        val botsAfterDisband = http.newCall(authReq(port, "/api/v1/bots").get().build()).execute()
        val afterArray = json.parseToJsonElement(botsAfterDisband.body!!.string()).jsonArray
        val bot1After = afterArray.firstOrNull { it.jsonObject["id"]?.jsonPrimitive?.content == bot1Id }?.jsonObject
        val bot2After = afterArray.firstOrNull { it.jsonObject["id"]?.jsonPrimitive?.content == bot2Id }?.jsonObject
        assertTrue(bot1After != null && bot2After != null)
        assertNull(bot1After?.get("groupId")?.let { if (it is kotlinx.serialization.json.JsonNull) null else it })
    }
}
