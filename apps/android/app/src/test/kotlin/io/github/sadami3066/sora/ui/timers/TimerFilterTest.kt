package io.github.sadami3066.sora.ui.timers

import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerTrigger
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class TimerFilterTest {
    private fun timer(id: String, name: String, prompt: String, targetBotId: String = "home") = Timer(
        id = id,
        name = name,
        prompt = prompt,
        trigger = TimerTrigger.Daily(LocalTime.of(9, 0)),
        targetBotId = targetBotId,
    )

    private val timers = listOf(
        timer("morning", "Morning brief", "Summarize today's news", "bot-a"),
        timer("clear", "Clear inbox", "Triage unread mail", "sora"),
    )

    @Test
    fun filtersByNamePromptAndTargetTitle() {
        assertEquals(listOf("morning"), filterTimers(timers, emptyMap(), "brief").map { it.id })
        assertEquals(listOf("clear"), filterTimers(timers, emptyMap(), "triage").map { it.id })
        assertEquals(
            listOf("morning"),
            filterTimers(timers, mapOf("bot-a" to "Weekly planning"), "planning").map { it.id },
        )
        assertEquals(timers, filterTimers(timers, emptyMap(), ""))
        assertEquals(emptyList<Timer>(), filterTimers(timers, emptyMap(), "missing"))
    }
}
