package io.github.sadami3066.sora.host.core

import com.sun.net.httpserver.HttpServer
import io.github.sadami3066.sora.runtime.BoundSession
import io.github.sadami3066.sora.runtime.SessionBinding
import io.github.sadami3066.sora.sdk.ai.ImageContent
import io.github.sadami3066.sora.sdk.ai.TextContent
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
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
            val tools = desktopBrowserTools(bridge, SessionBinding())
            assertTrue(tools.isEmpty())
        } finally {
            homeDir.deleteRecursively()
        }
    }

    @Test
    fun executesNavigateAndScreenshotOverAuthenticatedLoopback() = runBlocking {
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
                    navigateCalls.incrementAndGet()
                    if (!approved) {
                        """{"ok":false,"error":"Expected approved=true"}"""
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
            assertTrue(desktopBrowserTools(bridge, binding, isAllowed = { false }).isEmpty())
            val tool = desktopBrowserTools(bridge, binding).single()
            assertFalse(tool.promptSnippet.isNullOrBlank())
            assertFalse(tool.promptGuidelines.isNullOrEmpty())

            // 1. Navigate executes directly without interactive approval prompts
            val navResult = tool.execute(
                "call-1",
                buildJsonObject {
                    put("action", "navigate")
                    put("url", "https://example.com")
                },
                null,
                null,
            )
            assertFalse(navResult.isError == true)
            assertEquals(1, navigateCalls.get())
            assertTrue(navResult.content.filterIsInstance<TextContent>().first().text.contains("Example"))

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
