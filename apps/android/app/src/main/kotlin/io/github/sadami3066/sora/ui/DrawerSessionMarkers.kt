package io.github.sadami3066.sora.ui

import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.JobSnapshot
import io.github.sadami3066.sora.runtime.JobStatus
import io.github.sadami3066.sora.runtime.Timer

internal fun botIdsWithEnabledTimers(timers: List<Timer>): Set<String> =
    timers.asSequence()
        .filter { it.enabled && it.targetBotId.isNotBlank() }
        .map { it.targetBotId }
        .toSet()

internal fun botIdsWithRunningJobs(jobs: List<JobSnapshot>): Set<String> =
    jobs.asSequence()
        .filter { it.status == JobStatus.RUNNING && it.sessionId.isNotBlank() }
        .mapNotNull { job -> AgentRuntime.parseBotSessionId(job.sessionId) ?: job.sessionId }
        .toSet()
