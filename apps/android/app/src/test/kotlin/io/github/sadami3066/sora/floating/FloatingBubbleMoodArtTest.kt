package io.github.sadami3066.sora.floating

import io.github.sadami3066.sora.R
import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingBubbleMoodArtTest {
    @Test
    fun everyMoodUsesUnifiedDefaultIcon() {
        FloatingBubbleMood.entries.forEach { mood ->
            assertEquals(R.drawable.floating_bubble_icon, mood.drawable())
        }
    }
}
