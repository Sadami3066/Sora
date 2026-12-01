package io.github.sadami3066.sora.floating

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingWindowCaptureGateTest {
    @Test
    fun withHiddenOverlayHidesAcrossBlockAndRestoresOnException() = runTest {
        val gate = FloatingWindowCaptureGate(settleDelayMs = 0L)
        assertFalse(gate.hiddenForCapture.value)

        val value = gate.withHiddenOverlay {
            assertTrue(gate.hiddenForCapture.value)
            "ok"
        }
        assertEquals("ok", value)
        assertFalse(gate.hiddenForCapture.value)

        runCatching {
            gate.withHiddenOverlay {
                assertTrue(gate.hiddenForCapture.value)
                error("boom")
            }
        }
        assertFalse(gate.hiddenForCapture.value)
    }

    @Test
    fun nestedAndOverlappingCapturesKeepOverlayHiddenUntilLastFinishes() = runTest {
        val gate = FloatingWindowCaptureGate(settleDelayMs = 0L)
        val first = async {
            gate.withHiddenOverlay {
                assertTrue(gate.hiddenForCapture.value)
                delay(50)
                1
            }
        }
        val second = launch {
            delay(10)
            gate.withHiddenOverlay {
                assertTrue(gate.hiddenForCapture.value)
                delay(80)
            }
        }
        assertEquals(1, first.await())
        assertTrue(gate.hiddenForCapture.value)
        second.join()
        assertFalse(gate.hiddenForCapture.value)
    }
}
