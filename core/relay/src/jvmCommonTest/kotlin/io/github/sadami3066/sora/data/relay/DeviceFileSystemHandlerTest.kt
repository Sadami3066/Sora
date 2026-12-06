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

    @Test
    fun enforcesOptimisticSha256LocksCreateOnlyAndWriteCancel() {
        val homeDir = temp.newFolder("lock-home")
        val soraDir = temp.newFolder("lock-sora")
        val target = File(homeDir, "shared.txt").apply { writeText("v1") }
        val handler = JvmDeviceFileSystemHandler(soraHomeDir = soraDir, userHomeDir = homeDir)

        val v1Stat = handler.stat(target.absolutePath, includeSha256 = true)
        val v1Sha = v1Stat.sha256!!
        assertEquals(64, v1Sha.length)

        val wrongSha = "0".repeat(64)
        val mismatch = assertThrows(RemoteFileException::class.java) {
            handler.writeChunk(
                RemoteFileWriteChunkInput(
                    path = target.absolutePath,
                    transferId = "bad-lock",
                    offset = 0L,
                    data = Base64.getEncoder().encodeToString("v2".toByteArray()),
                    eof = true,
                    expectedBaseSha256 = wrongSha,
                ),
            )
        }
        assertEquals("conflict", mismatch.code)
        assertTrue(mismatch.message.contains("CONFLICT|mismatch|$v1Sha|"))
        assertEquals("v1", target.readText())

        val okRes = handler.writeChunk(
            RemoteFileWriteChunkInput(
                path = target.absolutePath,
                transferId = "good-lock",
                offset = 0L,
                data = Base64.getEncoder().encodeToString("v2".toByteArray()),
                eof = true,
                expectedBaseSha256 = v1Sha,
            ),
        )
        assertTrue(okRes.eof)
        assertEquals("v2", target.readText())

        val createExists = assertThrows(RemoteFileException::class.java) {
            handler.writeChunk(
                RemoteFileWriteChunkInput(
                    path = target.absolutePath,
                    transferId = "create-conflict",
                    offset = 0L,
                    data = Base64.getEncoder().encodeToString("v3".toByteArray()),
                    eof = true,
                    createOnly = true,
                ),
            )
        }
        assertEquals("already_exists", createExists.code)
        assertTrue(createExists.message.contains("CONFLICT|exists|${okRes.sha256}|"))

        handler.writeChunk(
            RemoteFileWriteChunkInput(
                path = "${homeDir.absolutePath}/partial.txt",
                transferId = "cancel-me",
                offset = 0L,
                data = Base64.getEncoder().encodeToString("part".toByteArray()),
                eof = false,
            ),
        )
        assertTrue(handler.cancelWrite("cancel-me"))
        assertFalse(handler.cancelWrite("cancel-me"))
        assertEquals(
            0,
            homeDir.listFiles { _, name -> isReservedFileTempName(name) }?.size ?: 0,
        )
    }

    @Test
    fun enforcesScopeRootProtectedRootsAndSymlinkSafeDelete() {
        val homeDir = temp.newFolder("scoped-home")
        val soraDir = temp.newFolder("scoped-sora")
        val scopedRoot = File(homeDir, "workspace").apply { mkdirs() }
        val insideFile = File(scopedRoot, "ok.txt").apply { writeText("ok") }
        val outsideFile = File(homeDir, "secret.txt").apply { writeText("secret") }
        val outsideTargetDir = temp.newFolder("outside-target")
        val outsideKeep = File(outsideTargetDir, "keep.txt").apply { writeText("keep") }

        val handler = JvmDeviceFileSystemHandler(soraHomeDir = soraDir, userHomeDir = homeDir)

        val escaped = assertThrows(RemoteFileException::class.java) {
            handler.list(homeDir.absolutePath, scopeRoot = scopedRoot.absolutePath)
        }
        assertEquals("permission_denied", escaped.code)

        val scopedList = handler.list(scopedRoot.absolutePath, scopeRoot = scopedRoot.absolutePath)
        assertEquals(listOf("ok.txt"), scopedList.second.map { it.name })
        assertTrue(insideFile.exists())
        assertTrue(outsideFile.exists())

        val deleteHome = assertThrows(RemoteFileException::class.java) {
            handler.delete(homeDir.absolutePath)
        }
        assertEquals("permission_denied", deleteHome.code)

        val renameSora = assertThrows(RemoteFileException::class.java) {
            handler.rename(soraDir.absolutePath, "${homeDir.absolutePath}/moved-sora")
        }
        assertEquals("permission_denied", renameSora.code)

        val container = File(scopedRoot, "to-delete").apply { mkdirs() }
        val nestedLink = File(container, "link-out").toPath()
        java.nio.file.Files.createSymbolicLink(nestedLink, outsideTargetDir.toPath())
        assertTrue(handler.delete(container.absolutePath, recursive = true, scopeRoot = scopedRoot.absolutePath).first)
        assertFalse(container.exists())
        assertTrue(outsideKeep.exists())
    }
}
