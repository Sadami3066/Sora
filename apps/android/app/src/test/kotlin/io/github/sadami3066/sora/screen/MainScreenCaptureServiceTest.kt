package io.github.sadami3066.sora.screen

import android.content.Context
import android.content.ContextWrapper
import io.github.sadami3066.sora.floating.FloatingWindowCaptureGate
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MainScreenCaptureServiceTest {
    private lateinit var cacheRoot: File
    private var nowMs = 1_760_000_000_000L

    private val dummyContext: Context by lazy {
        object : ContextWrapper(null) {
            override fun getPackageName(): String = "io.github.sadami3066.sora"
            override fun getCacheDir(): File = cacheRoot
        }
    }

    private val samplePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01)

    @Before
    fun setUp() {
        cacheRoot = Files.createTempDirectory("main-screen-capture-test").toFile()
    }

    @After
    fun tearDown() {
        cacheRoot.deleteRecursively()
    }

    @Test
    fun accessibilitySuccessHidesOverlayWritesPngAndPrunesStaleCacheFiles() = runTest {
        val gate = FloatingWindowCaptureGate(settleDelayMs = 0L)
        val stale = File(cacheRoot, "screen_old.png").apply {
            writeBytes(samplePng)
            setLastModified(nowMs - MainScreenCaptureService.CACHE_TTL_MS - 1_000L)
        }
        val fresh = File(cacheRoot, "screen_recent.png").apply {
            writeBytes(samplePng)
            setLastModified(nowMs - 10_000L)
        }
        var hiddenDuringCapture = false

        val service = MainScreenCaptureService(
            appContext = dummyContext,
            captureGate = gate,
            isAccessibilitySupportedVersion = { true },
            isAccessibilityAvailable = { true },
            accessibilityPng = {
                hiddenDuringCapture = gate.hiddenForCapture.value
                samplePng
            },
            clock = { nowMs },
            cacheRootProvider = { cacheRoot },
        )

        val result = service.captureFile()
        assertTrue(hiddenDuringCapture)
        assertFalse(gate.hiddenForCapture.value)
        assertTrue(result is ScreenCaptureFileResult.Captured)
        val written = (result as ScreenCaptureFileResult.Captured).file
        assertTrue(written.exists())
        assertTrue(written.readBytes().contentEquals(samplePng))
        assertFalse(stale.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun fallsBackToPrivilegedShellWhenAccessibilityUnavailableOrPreApi30() = runTest {
        val gate = FloatingWindowCaptureGate(settleDelayMs = 0L)

        var hiddenOnFallback = false
        val service = MainScreenCaptureService(
            appContext = dummyContext,
            captureGate = gate,
            isAccessibilitySupportedVersion = { false },
            isAccessibilityAvailable = { true },
            privilegedShellPng = {
                hiddenOnFallback = gate.hiddenForCapture.value
                samplePng
            },
            clock = { nowMs },
            cacheRootProvider = { cacheRoot },
        )

        val result = service.captureFile()
        assertTrue(hiddenOnFallback)
        assertTrue(result is ScreenCaptureFileResult.Captured)
        assertTrue((result as ScreenCaptureFileResult.Captured).file.exists())
    }

    @Test
    fun mapsPermissionRequiredSecureScreenAndRateLimitedErrorsAccurately() = runTest {
        val gate = FloatingWindowCaptureGate(settleDelayMs = 0L)

        val needPerm = MainScreenCaptureService(
            appContext = dummyContext,
            captureGate = gate,
            isAccessibilitySupportedVersion = { true },
            isAccessibilityAvailable = { false },
        )
        assertEquals(ScreenCaptureFileResult.PermissionRequired, needPerm.captureFile())

        val secure = MainScreenCaptureService(
            appContext = dummyContext,
            captureGate = gate,
            isAccessibilitySupportedVersion = { true },
            isAccessibilityAvailable = { true },
            accessibilityPng = { error("The current screen is protected and cannot be captured") },
        )
        assertEquals(ScreenCaptureFileResult.SecureScreen, secure.captureFile())

        val rateLimited = MainScreenCaptureService(
            appContext = dummyContext,
            captureGate = gate,
            isAccessibilitySupportedVersion = { true },
            isAccessibilityAvailable = { true },
            accessibilityPng = { error("Screenshots are too frequent; retry later") },
        )
        assertEquals(ScreenCaptureFileResult.RateLimited, rateLimited.captureFile())
    }
}
