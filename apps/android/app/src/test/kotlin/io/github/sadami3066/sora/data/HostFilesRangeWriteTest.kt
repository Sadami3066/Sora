package io.github.sadami3066.sora.data

import io.github.sadami3066.sora.runtime.host.HostAccess
import io.github.sadami3066.sora.runtime.host.HostCapabilities
import io.github.sadami3066.sora.runtime.host.HostEnvironment
import io.github.sadami3066.sora.runtime.host.HostEnvironmentProvider
import io.github.sadami3066.sora.sdk.ai.RunSignal
import io.github.sadami3066.sora.sdk.coding.tools.ShellExecutor
import io.github.sadami3066.sora.sdk.coding.tools.ShellResult
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import okio.FileSystem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HostFilesRangeWriteTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun newHostFiles(): HostFiles {
        val env = object : HostEnvironment {
            override val access: HostAccess = HostAccess.LOCAL
            override val capabilities: HostCapabilities = HostCapabilities()
            override val sharedStorageEnabled: Boolean = false
            override val files: FileSystem = FileSystem.SYSTEM
            override val system: ShellExecutor? = null
            override val promptLines: List<String> = emptyList()

            override fun bash(cwd: String): ShellExecutor = error("unused")
        }
        return HostFiles(
            hostEnvironment = {
                object : HostEnvironmentProvider {
                    override fun current(): HostEnvironment = env
                }
            },
            stagingRoot = temp.newFolder("staging"),
        )
    }

    @Test
    fun readRangeReadsExactSlicesInConstantTime() {
        val hostFiles = newHostFiles()
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val file = temp.newFile("slice.bin").apply { writeBytes(payload) }

        assertArrayEquals(payload.copyOfRange(0, 16), hostFiles.readRange(file, 0L, 16))
        assertArrayEquals(payload.copyOfRange(512, 640), hostFiles.readRange(file, 512L, 128))
        assertArrayEquals(payload.copyOfRange(1000, 1024), hostFiles.readRange(file, 1000L, 64))
        assertArrayEquals(ByteArray(0), hostFiles.readRange(file, 2000L, 16))

        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha, hostFiles.sha256(file))
    }

    @Test
    fun writePreservesExistingTargetWhenStreamExceedsLimit() {
        val hostFiles = newHostFiles()
        val target = File(temp.root, "important.txt")
        val initial = "original-content".encodeToByteArray()
        assertTrue(hostFiles.write(target, ByteArrayInputStream(initial), limitBytes = 64L))

        val oversized = ByteArray(128) { 'x'.code.toByte() }
        assertFalse(hostFiles.write(target, ByteArrayInputStream(oversized), limitBytes = 64L))
        assertNotNull(target.takeIf { it.exists() })
        assertArrayEquals(initial, target.readBytes())
        assertEquals(0, target.parentFile!!.listFiles { _, n -> n.startsWith(".sora-write-") }?.size ?: 0)
    }
}
