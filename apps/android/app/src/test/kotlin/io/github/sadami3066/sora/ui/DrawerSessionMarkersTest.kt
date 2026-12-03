package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.JobSnapshot
import io.github.sadami3066.sora.runtime.JobStatus
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerTrigger
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerSessionMarkersTest {
    @Test
    fun keepsOnlyEnabledTimersWithTargetBot() {
        val timers = listOf(
            timer(id = "a", targetBotId = "b1", enabled = true),
            timer(id = "b", targetBotId = "b2", enabled = false),
            timer(id = "c", targetBotId = "", enabled = true),
            timer(id = "d", targetBotId = "sora", enabled = true),
        )

        assertEquals(setOf("b1", "sora"), botIdsWithEnabledTimers(timers))
    }

    @Test
    fun keepsOnlyRunningJobsMappedToBotIds() {
        val jobs = listOf(
            job(id = "a", sessionId = "bot:b1", status = JobStatus.RUNNING),
            job(id = "b", sessionId = "bot:b1", status = JobStatus.DONE),
            job(id = "c", sessionId = "b2", status = JobStatus.RUNNING),
            job(id = "d", sessionId = "", status = JobStatus.RUNNING),
        )

        assertEquals(setOf("b1", "b2"), botIdsWithRunningJobs(jobs))
    }

    private fun timer(id: String, targetBotId: String, enabled: Boolean): Timer = Timer(
        id = id,
        name = id,
        prompt = id,
        trigger = TimerTrigger.Daily(LocalTime.NOON),
        enabled = enabled,
        targetBotId = targetBotId,
    )

    private fun job(id: String, sessionId: String, status: JobStatus): JobSnapshot = JobSnapshot(
        id = id,
        sessionId = sessionId,
        label = id,
        command = id,
        status = status,
        startedAt = 0L,
    )
}
