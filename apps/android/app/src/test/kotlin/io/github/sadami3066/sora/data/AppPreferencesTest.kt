package io.github.sadami3066.sora.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPreferencesTest {
    @Test
    fun normalizeClampsToRange() {
        assertEquals(CHAT_FONT_SCALE_MIN, normalizeChatFontScale(0.5f))
        assertEquals(CHAT_FONT_SCALE_MAX, normalizeChatFontScale(2f))
        assertEquals(CHAT_FONT_SCALE_MIN, normalizeChatFontScale(-1f))
    }

    @Test
    fun normalizeRoundsToFivePercentSteps() {
        assertEquals(0.85f, normalizeChatFontScale(0.873f))
        assertEquals(0.90f, normalizeChatFontScale(0.888f))
        assertEquals(1.00f, normalizeChatFontScale(1.02f))
        assertEquals(1.40f, normalizeChatFontScale(1.44f))
        assertEquals(0.95f, normalizeChatFontScale(0.974f))
    }

    @Test
    fun normalizeFallsBackForNonFiniteValues() {
        assertEquals(CHAT_FONT_SCALE_DEFAULT, normalizeChatFontScale(Float.NaN))
        assertEquals(CHAT_FONT_SCALE_DEFAULT, normalizeChatFontScale(Float.POSITIVE_INFINITY))
        assertEquals(CHAT_FONT_SCALE_DEFAULT, normalizeChatFontScale(Float.NEGATIVE_INFINITY))
    }

    @Test
    fun normalizeKeepsValidValues() {
        assertEquals(1f, normalizeChatFontScale(1f))
        assertEquals(CHAT_FONT_SCALE_MIN, normalizeChatFontScale(CHAT_FONT_SCALE_MIN))
        assertEquals(CHAT_FONT_SCALE_MAX, normalizeChatFontScale(CHAT_FONT_SCALE_MAX))
    }

    @Test
    fun normalizeCompactionTriggerPercentClampsAndSnapsToFivePercentSteps() {
        assertEquals(75, COMPACTION_TRIGGER_DEFAULT)
        assertEquals(50, normalizeCompactionTriggerPercent(20))
        assertEquals(95, normalizeCompactionTriggerPercent(98))
        assertEquals(75, normalizeCompactionTriggerPercent(75))
        assertEquals(75, normalizeCompactionTriggerPercent(73))
        assertEquals(80, normalizeCompactionTriggerPercent(78))
    }

    @Test
    fun activeChatTargetDefaultsToHomeAndRecognizesSoraAndGroup() {
        assertEquals(DEFAULT_CHAT_TARGET, UiPreferences().activeChatTarget)
        assertFalse(UiPreferences().isSoraActive)
        assertEquals(null, UiPreferences().activeGroupId)
        assertTrue(UiPreferences(activeChatTarget = SORA_CHAT_TARGET).isSoraActive)
        assertEquals(
            "grp-1",
            UiPreferences(activeChatTarget = groupChatTarget("grp-1")).activeGroupId,
        )
    }
}
