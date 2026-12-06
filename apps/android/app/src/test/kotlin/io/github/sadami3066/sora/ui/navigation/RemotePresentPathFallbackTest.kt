package io.github.sadami3066.sora.ui.navigation

import io.github.sadami3066.sora.remote.RemoteFileResult
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemotePresentPathFallbackTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun extractsWorkspaceRelativePathsAcrossUnixAndWindowsFormats() {
        assertEquals(
            "out/chart.png",
            RemotePresentPathFallback.workspaceRelativePath("/workspace/out/chart.png", "bot-1"),
        )
        assertEquals(
            "out/chart.png",
            RemotePresentPathFallback.workspaceRelativePath("workspace/out/chart.png", "bot-1"),
        )
        assertEquals(
            "reports/final.pdf",
            RemotePresentPathFallback.workspaceRelativePath(
                "/storage/emulated/0/Sora/bots/bot-1/workspace/reports/final.pdf",
                "bot-1",
            ),
        )
        assertEquals(
            "sub/doc.txt",
            RemotePresentPathFallback.workspaceRelativePath(
                """C:\Users\dev\Sora\bots\bot-1\workspace\sub\doc.txt""",
                "bot-1",
            ),
        )
        assertNull(
            RemotePresentPathFallback.workspaceRelativePath("/tmp/unrelated/secret.txt", "bot-1"),
        )
    }

    @Test
    fun fallsBackFromDeviceFsPermissionDeniedToWorkspaceFile() = runTest {
        val cacheRoot = temp.newFolder("cache")
        val wsOutFile = File(cacheRoot, "ws-fallback.txt").apply { writeText("ok-ws") }
        var capturedRelPath: String? = null

        val result = RemotePresentPathFallback.fetchByPath(
            cleanPath = "/data/user/0/app/bots/bot-9/workspace/deliverables/report.txt",
            deviceId = "dev-a",
            botId = "bot-9",
            attachmentRoot = cacheRoot,
            supportsDeviceFs = true,
            supportsWorkspaceFiles = true,
            actionFailedMsg = "failed",
            peerUpgradeMsg = "upgrade",
            mapErrorMessage = { "mapped:$it" },
            downloadDevice = { _, _, _, _ ->
                RemoteFileResult.Error("permission_denied", "Blocked")
            },
            downloadWorkspace = { _, _, rel, _, _ ->
                capturedRelPath = rel
                RemoteFileResult.Ok(wsOutFile)
            },
            onProgress = { _, _ -> },
        )

        assertTrue(result.isSuccess)
        assertEquals("deliverables/report.txt", capturedRelPath)
        assertEquals(wsOutFile, result.getOrNull())
    }

    @Test
    fun checksBothDeviceAndWorkspaceCaches() {
        val cacheRoot = temp.newFolder("dual-cache")
        val wsCached = File(cacheRoot, "cached-ws.png").apply { writeText("png") }

        val hit = RemotePresentPathFallback.cachedFile(
            rawPath = "/home/pc/Sora/bots/bot-2/workspace/img/pic.png",
            deviceId = "dev-pc",
            botId = "bot-2",
            attachmentRoot = cacheRoot,
            supportsDeviceFs = true,
            supportsWorkspaceFiles = true,
            cachedDeviceFile = { _, _, _ -> null },
            cachedWorkspaceFile = { _, botId, rel, _ ->
                if (botId == "bot-2" && rel == "img/pic.png") wsCached else null
            },
        )

        assertEquals(wsCached, hit)
    }
}
