package io.github.sadami3066.sora.ui.files

import io.github.sadami3066.sora.remote.RemoteFileItem
import io.github.sadami3066.sora.remote.RemoteFileResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteFileBrowserLogicTest {
    @Test
    fun sortsDirectoriesFirstThenCaseInsensitiveNames() {
        val items = listOf(
            RemoteFileItem("zeta.kt", "zeta.kt", isDirectory = false, size = 10L, modifiedAt = 1L),
            RemoteFileItem("src", "src", isDirectory = true, size = 0L, modifiedAt = 1L),
            RemoteFileItem("Alpha.txt", "Alpha.txt", isDirectory = false, size = 20L, modifiedAt = 1L),
            RemoteFileItem("App", "App", isDirectory = true, size = 0L, modifiedAt = 1L),
        )
        assertEquals(
            listOf("App", "src", "Alpha.txt", "zeta.kt"),
            RemoteFileBrowserLogic.sortEntries(items).map { it.name },
        )
    }

    @Test
    fun buildsChildParentAndBreadcrumbs() {
        assertEquals("src/ui", RemoteFileBrowserLogic.childPath("src/", "/ui/"))
        assertEquals("src", RemoteFileBrowserLogic.parentPath("src/ui/"))
        assertEquals("", RemoteFileBrowserLogic.parentPath("src"))
        assertEquals(
            listOf("src" to "src", "ui" to "src/ui", "files" to "src/ui/files"),
            RemoteFileBrowserLogic.breadcrumbs("/src/ui/files/"),
        )
    }

    @Test
    fun validatesEntryNamesAgainstEmptyAndTraversal() {
        assertEquals(RemoteFileNameValidation.EMPTY, RemoteFileBrowserLogic.validateEntryName("   "))
        assertEquals(RemoteFileNameValidation.INVALID, RemoteFileBrowserLogic.validateEntryName(".."))
        assertEquals(RemoteFileNameValidation.INVALID, RemoteFileBrowserLogic.validateEntryName("a/b"))
        assertEquals(RemoteFileNameValidation.INVALID, RemoteFileBrowserLogic.validateEntryName("a\\b"))
        assertEquals(RemoteFileNameValidation.VALID, RemoteFileBrowserLogic.validateEntryName("readme.md"))
    }

    @Test
    fun classifiesOfflineAndUpgradeErrorCodes() {
        assertTrue(RemoteFileBrowserLogic.isOfflineCode("device_offline"))
        assertTrue(RemoteFileBrowserLogic.isOfflineCode("not_connected"))
        assertFalse(RemoteFileBrowserLogic.isOfflineCode("timeout"))
        assertTrue(RemoteFileBrowserLogic.isUpgradeCode("capability_unavailable"))
        assertTrue(RemoteFileBrowserLogic.isUpgradeCode("unsupported_method"))
        assertFalse(RemoteFileBrowserLogic.isUpgradeCode("permission_denied"))
    }

    @Test
    fun localWorkspaceFileOpsListsSearchesRejectsTraversalAndMutatesSafely() {
        val root = Files.createTempDirectory("local-ws-files").toFile()
        try {
            File(root, ".git").mkdirs()
            File(root, ".git/config").writeText("secret")
            File(root, "notes.txt").writeText("hello")
            File(root, "src").mkdirs()
            File(root, "src/Main.kt").writeText("fun main() {}")

            val rootList = LocalWorkspaceFileOps.list(root, "", null) as RemoteFileResult.Ok
            assertEquals(listOf("src", "notes.txt"), rootList.value.map { it.name })

            val searchList = LocalWorkspaceFileOps.list(root, "", "main") as RemoteFileResult.Ok
            assertEquals(listOf("src/Main.kt"), searchList.value.map { it.path })

            val traversal = LocalWorkspaceFileOps.list(root, "../outside", null)
            assertTrue(traversal is RemoteFileResult.Error)

            assertTrue(LocalWorkspaceFileOps.mkdir(root, "assets") is RemoteFileResult.Ok)
            assertTrue(File(root, "assets").isDirectory)

            val uploadFirst = LocalWorkspaceFileOps.uploadFromStream(
                rootDir = root,
                targetPath = "assets/hello.txt",
                inputStream = ByteArrayInputStream("v1".toByteArray()),
                totalBytes = 2L,
                overwrite = false,
                onProgress = { _, _ -> },
            )
            assertTrue(uploadFirst is RemoteFileResult.Ok)

            val uploadConflict = LocalWorkspaceFileOps.uploadFromStream(
                rootDir = root,
                targetPath = "assets/hello.txt",
                inputStream = ByteArrayInputStream("v2".toByteArray()),
                totalBytes = 2L,
                overwrite = false,
                onProgress = { _, _ -> },
            ) as RemoteFileResult.Error
            assertEquals("already_exists", uploadConflict.code)

            val out = ByteArrayOutputStream()
            assertTrue(LocalWorkspaceFileOps.downloadToStream(root, "assets/hello.txt", out) { _, _ -> } is RemoteFileResult.Ok)
            assertEquals("v1", out.toString(Charsets.UTF_8.name()))

            assertTrue(LocalWorkspaceFileOps.rename(root, "assets/hello.txt", "assets/renamed.txt") is RemoteFileResult.Ok)
            assertTrue(File(root, "assets/renamed.txt").isFile)

            assertTrue(LocalWorkspaceFileOps.delete(root, "assets", recursive = true) is RemoteFileResult.Ok)
            assertFalse(File(root, "assets").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
