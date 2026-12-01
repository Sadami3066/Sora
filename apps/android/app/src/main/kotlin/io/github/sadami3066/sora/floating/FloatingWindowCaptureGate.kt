package io.github.sadami3066.sora.floating

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates temporary hiding of app-owned floating windows during main-screen capture so
 * overlay bubbles or cards never obscure the screenshot.
 */
class FloatingWindowCaptureGate(
    private val settleDelayMs: Long = DEFAULT_SETTLE_DELAY_MS,
) {
    private val lock = Any()
    private var activeCaptures = 0
    private val mutableHidden = MutableStateFlow(false)
    val hiddenForCapture: StateFlow<Boolean> = mutableHidden.asStateFlow()

    suspend fun <T> withHiddenOverlay(block: suspend () -> T): T {
        val transitionedToHidden = synchronized(lock) {
            val wasHidden = activeCaptures > 0
            activeCaptures += 1
            if (!wasHidden) {
                mutableHidden.value = true
            }
            !wasHidden
        }
        try {
            if (transitionedToHidden && settleDelayMs > 0L) {
                delay(settleDelayMs)
            }
            return block()
        } finally {
            synchronized(lock) {
                activeCaptures = (activeCaptures - 1).coerceAtLeast(0)
                if (activeCaptures == 0) {
                    mutableHidden.value = false
                }
            }
        }
    }

    companion object {
        const val DEFAULT_SETTLE_DELAY_MS = 32L
    }
}
