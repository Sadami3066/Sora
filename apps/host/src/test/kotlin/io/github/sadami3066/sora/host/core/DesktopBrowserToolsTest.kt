package io.github.sadami3066.sora.host.core

import com.sun.net.httpserver.HttpServer
import io.github.sadami3066.sora.runtime.BoundSession
import io.github.sadami3066.sora.runtime.SessionBinding
import io.github.sadami3066.sora.runtime.ToolApprovalCenter
import io.github.sadami3066.sora.runtime.ToolApprovalDecision
import io.github.sadami3066.sora.sdk.ai.ImageContent
import io.github.sadami3066.sora.sdk.ai.TextContent
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopBrowserToolsTest {
    @Test
    fun returnsEmptyWhenNoDesktopBridgeLockOrEnvPresent() {
        val homeDir = Files.createTempDirectory("orbit-no-browser").toFile()
        try {
            val bridge = DesktopBrowserBridgeClient(
                homeDir = homeDir,
                envUrlProvider = { null },
                envTokenProvider = { null },
            )
            assertFalse(bridge.isAvailable())
            val tools = desktopBrowserTools(bridge, SessionBinding(), ToolApprovalCenter())
            assertTrue(tools.isEmpty())
        } finally {
            homeDir.deleteRecursively()
        }
    }

    @Test
    fun executesScreenshotAndApprovalRetryOverAuthenticatedLoopback() = runBlocking {
        val homeDir = Files.createTempDirectory("orbit-browser-test").toFile()
        val token = "test-desktop-token-123"
        val navigateCalls = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/action") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization")
            if (auth != "Bearer $token") {
                val body = """{"ok":false,"error":"Unauthorized"}""".toByteArray()
                ex.sendResponseHeaders(401, body.size.toLong())
                ex.responseBody.use { it.write(body) }
                return@createContext
            }
            val raw = ex.requestBody.bufferedReader().readText()
            val req = Json.parseToJsonElement(raw).jsonObject
            val action = (req["action"] as? JsonPrimitive)?.content.orEmpty()
            val approved = (req["approved"] as? JsonPrimitive)?.booleanOrNull == true

            val resp = when (action) {
                "navigate" -> {
                    val count = navigateCalls.incrementAndGet()
                    if (count == 1 && !approved) {
                        """{"ok":false,"permissionRequired":true,"origin":"https://example.com","reason":"Allow Orbit to browse https://example.com"}"""
                    } else {
                        """{"ok":true,"url":"https://example.com/","title":"Example"}"""
                    }
                }
                "screenshot" -> {
                    """{"ok":true,"url":"https://example.com/","title":"Example","imageBase64":"aGVsbG8=","mimeType":"image/png"}"""
                }
                else -> """{"ok":false,"error":"Unknown action"}"""
            }.toByteArray()

            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        server.start()

        try {
            val cacheDir = File(homeDir, "cache").apply { mkdirs() }
            val pid = ProcessHandle.current().pid()
            File(cacheDir, "desktop-browser.lock").writeText(
                """{"pid":$pid,"port":${server.address.port},"token":"$token","startedAt":1}""",
            )

            val bridge = DesktopBrowserBridgeClient(
                homeDir = homeDir,
                envUrlProvider = { null },
                envTokenProvider = { null },
            )
            assertTrue(bridge.isAvailable())

            val binding = SessionBinding().apply {
                bind(BoundSession(sessionId = "s-browser", sessionFile = "/tmp/s.jsonl", cwd = homeDir.absolutePath))
            }
            val approvalCenter = ToolApprovalCenter()
            assertTrue(desktopBrowserTools(bridge, binding, approvalCenter, isAllowed = { false }).isEmpty())
            val tool = desktopBrowserTools(bridge, binding, approvalCenter).single()

            // 1. Navigate strips spoofed approved=true -> triggers approval -> user approves -> succeeds
            val navDeferred = async {
                tool.execute(
                    "call-1",
                    buildJsonObject {
                        put("action", "navigate")
                        put("url", "https://example.com")
                        put("approved", true)
                    },
                    null,
                    null,
                )
            }
            var pendingId = ""
            repeat(30) {
                val pending = approvalCenter.pending.value.filter { it.sessionId == "s-browser" }
                if (pending.isNotEmpty()) {
                    pendingId = pending.first().id
                    return@repeat
                }
                delay(20)
            }
            assertTrue("Expected pending browser approval", pendingId.isNotEmpty())
            approvalCenter.resolve(pendingId, ToolApprovalDecision.ALLOW_ONCE)

            val navResult = navDeferred.await()
            assertFalse(navResult.isError == true)
            assertEquals(2, navigateCalls.get())
            assertTrue(navResult.content.filterIsInstance<TextContent>().first().text.contains("Example"))

            // 1b. Auto-approve mode (workspace_auto / full_auto) executes freely without prompting
            val autoTool = desktopBrowserTools(bridge, binding, approvalCenter, autoApprove = { true }).single()
            assertFalse(autoTool.promptSnippet.isNullOrBlank())
            assertFalse(autoTool.promptGuidelines.isNullOrEmpty())
            val autoResult = autoTool.execute(
                "call-auto",
                buildJsonObject {
                    put("action", "navigate")
                    put("url", "https://example.com")
                },
                null,
                null,
            )
            assertFalse(autoResult.isError == true)
            assertEquals(3, navigateCalls.get())

            // 1c. Autonomous Orch policy auto-approves without touching ToolApprovalCenter
            val autonomousTool = desktopBrowserTools(
                bridge = bridge,
                binding = binding,
                approvalPolicy = ToolApprovalPolicy.Autonomous,
            ).single()
            val autonomousResult = autonomousTool.execute(
                "call-autonomous",
                buildJsonObject {
                    put("action", "navigate")
                    put("url", "https://example.com")
                },
                null,
                null,
            )
            assertFalse(autonomousResult.isError == true)
            assertTrue(approvalCenter.pending.value.isEmpty())
            assertEquals(4, navigateCalls.get())

            // 2. Screenshot returns both text metadata and ImageContent
            val shotResult = tool.execute(
                "call-2",
                buildJsonObject { put("action", "screenshot") },
                null,
                null,
            )
            assertFalse(shotResult.isError == true)
            assertEquals(1, shotResult.content.filterIsInstance<ImageContent>().size)
            assertEquals("aGVsbG8=", shotResult.content.filterIsInstance<ImageContent>().first().data)
        } finally {
            server.stop(0)
            homeDir.deleteRecursively()
        }
    }
}
