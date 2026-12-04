package io.github.sadami3066.sora.data.relay

import java.io.File
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeviceFileSystemHandlerTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun listsRootsCreatesReadsWritesRenamesAndDeletes() {
        val homeDir = temp.newFolder("user-home")
        val soraDir = temp.newFolder("sora-home")
        val projectDir = File(homeDir, "project").apply { mkdirs() }
        val readme = File(projectDir, "readme.txt").apply { writeText("hello device fs") }

        val handler = JvmDeviceFileSystemHandler(soraHomeDir = soraDir, userHomeDir = homeDir)
        val roots = handler.roots()
        assertTrue(roots.any { it.path == RelayFrames.validateAbsoluteDevicePath(homeDir.absolutePath) && it.kind == "home" })
        assertTrue(roots.any { it.path == RelayFrames.validateAbsoluteDevicePath(soraDir.absolutePath) && it.kind == "sora" })

        val (listedPath, entries) = handler.list(projectDir.absolutePath)
        assertEquals(RelayFrames.validateAbsoluteDevicePath(projectDir.absolutePath), listedPath)
        assertEquals(listOf("readme.txt"), entries.map { it.name })

        val chunk = handler.readChunk(readme.absolutePath, 0L, 1024)
        assertEquals("hello device fs", String(Base64.getDecoder().decode(chunk.data)))
        assertTrue(chunk.eof)

        val (createdDir, createdFlag) = handler.mkdir("${projectDir.absolutePath}/nested/sub")
        assertTrue(createdFlag)
        assertTrue(File(createdDir).isDirectory)

        val uploadPath = "$createdDir/note.md"
        val payload = "# Sora".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        val writeRes = handler.writeChunk(
            RemoteFileWriteChunkInput(
                path = uploadPath,
                transferId = "dev-ul-1",
                offset = 0L,
                data = Base64.getEncoder().encodeToString(payload),
                eof = true,
                overwrite = true,
                expectedSha256 = sha,
            ),
        )
        assertTrue(writeRes.eof)
        assertEquals("# Sora", File(uploadPath).readText())

        val renamedPath = "$createdDir/note-renamed.md"
        handler.rename(uploadPath, renamedPath)
        assertFalse(File(uploadPath).exists())
        assertTrue(File(renamedPath).isFile)

        val (deleted, _) = handler.delete("${projectDir.absolutePath}/nested", recursive = true)
        assertTrue(deleted)
        assertFalse(File("${projectDir.absolutePath}/nested").exists())
    }

    @Test
    fun rejectsTraversalAndRootDeletion() {
        val homeDir = temp.newFolder("home")
        val soraDir = temp.newFolder("sora")
        val handler = JvmDeviceFileSystemHandler(soraHomeDir = soraDir, userHomeDir = homeDir)

        assertThrows(IllegalArgumentException::class.java) {
            handler.stat("${homeDir.absolutePath}/../escape")
        }
        val err = assertThrows(RemoteFileException::class.java) {
            handler.delete("/", recursive = true)
        }
        assertEquals("permission_denied", err.code)
    }
}
