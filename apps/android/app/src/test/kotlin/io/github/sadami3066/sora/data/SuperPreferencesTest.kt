package io.github.sadami3066.sora.data

import io.github.sadami3066.sora.runtime.SuperRuntimeSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class SuperPreferencesTest {
    @Test
    fun normalizesSuperSettingsWithinSanctionedBounds() {
        assertEquals(0, normalizeSuperStallTimeoutMinutes(0))
        assertEquals(15, normalizeSuperStallTimeoutMinutes(15))
        assertEquals(60, normalizeSuperStallTimeoutMinutes(99))

        assertEquals(0, normalizeSuperQuestionTimeoutMinutes(0))
        assertEquals(5, normalizeSuperQuestionTimeoutMinutes(5))
        assertEquals(5, normalizeSuperQuestionTimeoutMinutes(7))

        assertEquals(0L, normalizeSuperCoalesceWindowMs(0L))
        assertEquals(3_000L, normalizeSuperCoalesceWindowMs(3_000L))
        assertEquals(0L, normalizeSuperCoalesceWindowMs(42L))

        assertEquals(500, normalizeSuperReceiptMaxChars(500))
        assertEquals(3_000, normalizeSuperReceiptMaxChars(3_000))
        assertEquals(500, normalizeSuperReceiptMaxChars(123))
    }

    @Test
    fun mapsUiPreferencesToSuperRuntimeSettings() {
        val defaults = UiPreferences().toSuperRuntimeSettings()
        assertEquals(SuperRuntimeSettings(), defaults)

        val custom = UiPreferences(
            superStallTimeoutMinutes = 0,
            superQuestionTimeoutMinutes = 5,
            superCoalesceWindowMs = 3_000L,
            superReceiptMaxChars = 3_000,
        ).toSuperRuntimeSettings()

        assertEquals(0L, custom.stallTimeoutMs)
        assertEquals(5 * 60_000L, custom.questionTimeoutMs)
        assertEquals(3_000L, custom.coalesceWindowMs)
        assertEquals(3_000, custom.receiptMaxChars)
    }
}
