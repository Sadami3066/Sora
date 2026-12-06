package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.runtime.ModelConfig
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RemoteSessionEngineTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("remote-engine").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun loadMcpServersIsEmpty() = runTest {
        assertTrue(engine().loadMcpServers().isEmpty())
    }

    @Test
    fun createNewMirrorWithoutFileArgument() = runTest {
        val handle = engine().create(null, ModelConfig())

        assertTrue(handle.sessionId.isNotBlank())
        assertTrue(handle.sessionFile!!.endsWith(".jsonl"))
        assertTrue(handle.messages.isEmpty())
        handle.close()
    }

    private fun engine(): RemoteSessionEngine {
        val transport = FakeRemoteTransport()
        val target = RemoteSessionTarget(
            deviceId = FakeRemoteTransport.DEVICE_ID,
            deviceName = "Desktop",
            botId = "pi",
            botName = "PI",
            isOnline = { true },
        )
        return RemoteSessionEngine(File(root, "remote/device/pi"), File(root, "agent"), target, transport)
    }
}
