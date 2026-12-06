package io.github.sadami3066.sora.screen

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import io.github.sadami3066.sora.floating.FloatingWindowCaptureGate
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface ScreenCaptureResult {
    data class Captured(val uri: Uri) : ScreenCaptureResult
    data object PermissionRequired : ScreenCaptureResult
    data object SecureScreen : ScreenCaptureResult
    data object RateLimited : ScreenCaptureResult
    data class Failed(val detail: String? = null) : ScreenCaptureResult
}

internal sealed interface ScreenCaptureFileResult {
    data class Captured(val file: File) : ScreenCaptureFileResult
    data object PermissionRequired : ScreenCaptureFileResult
    data object SecureScreen : ScreenCaptureFileResult
    data object RateLimited : ScreenCaptureFileResult
    data class Failed(val detail: String? = null) : ScreenCaptureFileResult
}

/**
 * Captures display 0 cleanly for overlay screen-context entry:
 * uses Android 11+ Accessibility takeScreenshot when connected, falls back to privileged shell
 * screencap when available, hides Sora floating windows across the capture, and prunes old cache files.
 */
class MainScreenCaptureService(
    private val appContext: Context,
    private val captureGate: FloatingWindowCaptureGate,
    private val mainShell: MainScreenShell? = null,
    private val guiActions: GuiActions = GuiAccessibilityActions(),
    private val isAccessibilitySupportedVersion: () -> Boolean = { Build.VERSION.SDK_INT >= Build.VERSION_CODES.R },
    private val isAccessibilityAvailable: () -> Boolean = { guiActions.connected },
    private val accessibilityPng: suspend () -> ByteArray = { guiActions.screenshotMain().png },
    private val privilegedShellPng: (suspend () -> ByteArray?)? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cacheRootProvider: () -> File = { File(appContext.cacheDir, CACHE_SUBDIR) },
    private val uriForFile: (File) -> Uri = { file ->
        FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", file)
    },
) {
    private val seq = AtomicLong(0L)

    suspend fun capture(): ScreenCaptureResult = when (val result = captureFile()) {
        is ScreenCaptureFileResult.Captured -> runCatching {
            ScreenCaptureResult.Captured(uriForFile(result.file))
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            ScreenCaptureResult.Failed(error.message)
        }
        ScreenCaptureFileResult.PermissionRequired -> ScreenCaptureResult.PermissionRequired
        ScreenCaptureFileResult.SecureScreen -> ScreenCaptureResult.SecureScreen
        ScreenCaptureFileResult.RateLimited -> ScreenCaptureResult.RateLimited
        is ScreenCaptureFileResult.Failed -> ScreenCaptureResult.Failed(result.detail)
    }

    internal suspend fun captureFile(): ScreenCaptureFileResult {
        var lastNonPermissionError: ScreenCaptureFileResult? = null
        if (isAccessibilitySupportedVersion() && isAccessibilityAvailable()) {
            val primaryAttempt = try {
                val png = captureGate.withHiddenOverlay { accessibilityPng() }
                Result.success(png)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            val png = primaryAttempt.getOrNull()
            if (png != null && isValidPng(png)) {
                return runCatching {
                    ScreenCaptureFileResult.Captured(persistAndPrune(png))
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    ScreenCaptureFileResult.Failed(error.message)
                }
            }
            val err = primaryAttempt.exceptionOrNull()
            if (err != null && err !is GuiUnavailableException) {
                val classified = classifyMainCaptureError(err)
                if (classified == ScreenCaptureFileResult.SecureScreen ||
                    classified == ScreenCaptureFileResult.RateLimited
                ) {
                    return classified
                }
                lastNonPermissionError = classified
            }
        }

        val shellRunner = privilegedShellPng ?: mainShell?.takeIf { it.available }?.let { shell ->
            suspend {
                val encoded = shell.execute("screencap -p 2>/dev/null | base64", SHELL_TIMEOUT_MS)
                val trimmed = encoded.trim()
                if (trimmed.isEmpty()) null else Base64.getMimeDecoder().decode(trimmed)
            }
        }

        if (shellRunner != null) {
            return try {
                val png = captureGate.withHiddenOverlay { shellRunner() }
                if (png != null && isValidPng(png)) {
                    ScreenCaptureFileResult.Captured(persistAndPrune(png))
                } else {
                    lastNonPermissionError ?: ScreenCaptureFileResult.Failed("Empty screenshot output")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val classified = classifyMainCaptureError(error)
                if (classified == ScreenCaptureFileResult.PermissionRequired) {
                    lastNonPermissionError ?: ScreenCaptureFileResult.Failed(error.message)
                } else {
                    classified
                }
            }
        }

        return lastNonPermissionError ?: ScreenCaptureFileResult.PermissionRequired
    }

    private suspend fun persistAndPrune(png: ByteArray): File = withContext(ioDispatcher) {
        val dir = cacheRootProvider()
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val now = clock()
        pruneStaleScreenshots(dir, now)
        val outFile = File(dir, "screen_${now}_${seq.incrementAndGet()}.png")
        outFile.writeBytes(png)
        outFile
    }

    companion object {
        const val CACHE_SUBDIR = "screen_context"
        const val CACHE_TTL_MS = 60 * 60 * 1000L
        private const val SHELL_TIMEOUT_MS = 10_000L

        internal fun pruneStaleScreenshots(dir: File, nowMs: Long, ttlMs: Long = CACHE_TTL_MS) {
            val cutoff = nowMs - ttlMs
            dir.listFiles()?.forEach { child ->
                if (child.isFile && child.lastModified() < cutoff) {
                    child.delete()
                }
            }
        }

        internal fun isValidPng(bytes: ByteArray): Boolean =
            bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()

        internal fun classifyMainCaptureError(error: Throwable): ScreenCaptureFileResult {
            if (error is GuiUnavailableException) return ScreenCaptureFileResult.PermissionRequired
            val msg = error.message.orEmpty()
            return when {
                msg.contains("protected", ignoreCase = true) ||
                    msg.contains("Unlock the screen", ignoreCase = true) ||
                    msg.contains("SECURE_WINDOW", ignoreCase = true) -> ScreenCaptureFileResult.SecureScreen
                msg.contains("too frequent", ignoreCase = true) ||
                    msg.contains("INTERVAL_TIME_SHORT", ignoreCase = true) -> ScreenCaptureFileResult.RateLimited
                else -> ScreenCaptureFileResult.Failed(msg.ifBlank { null })
            }
        }
    }
}
