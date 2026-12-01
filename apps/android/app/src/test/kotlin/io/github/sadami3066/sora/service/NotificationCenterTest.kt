package io.github.sadami3066.sora.service

import io.github.sadami3066.sora.runtime.InterruptedQuestion
import io.github.sadami3066.sora.runtime.InterruptedRun
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.TurnSource
import io.github.sadami3066.sora.runtime.UserQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationCenterTest {
    @Test
    fun interruptedNotificationCountMergesQuestionsAndRuns() {
        val questions = listOf(interruptedQuestion("session-a", 3L), interruptedQuestion("session-b", 4L))
        val runs = listOf(interruptedRun("session-c", 2L))
        assertEquals(3, interruptedNotificationCount(questions, runs))
        assertEquals(2, interruptedNotificationCount(questions, emptyList()))
        assertEquals(1, interruptedNotificationCount(emptyList(), runs))
        assertEquals(0, interruptedNotificationCount(emptyList(), emptyList()))
    }

    @Test
    fun interruptedNotificationTargetsEarliestItemAcrossQuestionsAndRuns() {
        val questions = listOf(interruptedQuestion("session-b", 3L), interruptedQuestion("session-a", 5L))
        val runs = listOf(interruptedRun("session-c", 2L), interruptedRun("session-d", 4L))
        assertEquals("session-c", interruptedNotificationTarget(questions, runs))
        assertEquals("session-a", interruptedNotificationTarget(listOf(interruptedQuestion("session-a", 5L)), emptyList()))
        assertEquals("session-b", interruptedNotificationTarget(emptyList(), listOf(interruptedRun("session-b", 1L))))
        assertNull(interruptedNotificationTarget(emptyList(), emptyList()))
    }

    private fun interruptedQuestion(sessionId: String, createdAt: Long) = InterruptedQuestion(
        requestId = "req-$sessionId",
        sessionId = sessionId,
        toolCallId = "call-$sessionId",
        questions = emptyList(),
        createdAt = createdAt,
    )

    private fun interruptedRun(sessionId: String, startedAt: Long) = InterruptedRun(
        sessionId = sessionId,
        runId = "run-$sessionId",
        startedAt = startedAt,
        source = TurnSource.USER,
    )
}

class QuestionNotificationTest {
    @Test
    fun bodyUsesHeaderAndQuestion() {
        val pending = PendingQuestion(
            requestId = "req",
            sessionId = "session-a",
            toolCallId = "call",
            questions = listOf(UserQuestion(id = "q1", header = "确认", question = "要覆盖吗？")),
        )
        assertEquals("确认 · 要覆盖吗？", questionNotificationBody(pending))
    }

    @Test
    fun bodyTruncatesLongQuestions() {
        val pending = PendingQuestion(
            requestId = "req",
            sessionId = "session-a",
            toolCallId = "call",
            questions = listOf(UserQuestion(id = "q1", header = null, question = "长".repeat(300))),
        )
        val body = questionNotificationBody(pending)
        assertTrue(body.endsWith("…"))
        assertEquals(161, body.length)
    }

    @Test
    fun bodyToleratesMissingQuestions() {
        val pending = PendingQuestion("req", "session-a", "call", emptyList())
        assertEquals("", questionNotificationBody(pending))
    }

    @Test
    fun notificationIdsUseDisjointRangesForSameKey() {
        val key = "session-same-id"
        val resultId = notificationResultId(key)
        val questionId = notificationQuestionId(key)
        assertNotEquals(resultId, questionId)
        assertTrue(resultId in 0x100000..0x17FFFF)
        assertTrue(questionId in 0x200000..0x27FFFF)
    }
}
