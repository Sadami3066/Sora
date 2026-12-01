package io.github.sadami3066.sora.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import io.github.sadami3066.sora.SoraApplication
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.SuperRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? SoraApplication ?: return
        val graph = app.graph
        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    ACTION_STOP_SESSION -> handleStopSession(context, graph, intent)
                    ACTION_REPLY_QUESTION -> handleReplyQuestion(context, graph, intent)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Diagnostics.log(context, "notification action failed: $action", error)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handleStopSession(
        context: Context,
        graph: io.github.sadami3066.sora.AppGraph,
        intent: Intent,
    ) {
        val sessionId = intent.getStringExtra(NotificationCenter.EXTRA_SESSION_ID)?.trim().orEmpty()
        if (sessionId.isEmpty()) return
        when {
            sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID -> graph.superRuntime.abortSuper()
            sessionId.startsWith(NotificationCenter.WORKER_TARGET_PREFIX) -> {
                val workerId = sessionId.removePrefix(NotificationCenter.WORKER_TARGET_PREFIX).trim()
                if (workerId.isNotEmpty()) {
                    graph.superRuntime.stopWorker(workerId)
                }
            }
            else -> graph.host.stop(sessionId)
        }
        graph.notificationCenter.clearSessionNotifications(sessionId)
    }

    private suspend fun handleReplyQuestion(
        context: Context,
        graph: io.github.sadami3066.sora.AppGraph,
        intent: Intent,
    ) {
        val replyText = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_REPLY_TEXT)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (replyText.isEmpty()) return
        val sessionId = intent.getStringExtra(NotificationCenter.EXTRA_SESSION_ID)?.trim().orEmpty()
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)?.trim().orEmpty()
        val questionId = intent.getStringExtra(EXTRA_QUESTION_ID)?.trim().orEmpty()
        if (sessionId.isEmpty() || requestId.isEmpty() || questionId.isEmpty()) return
        val answers = listOf(QuestionAnswer(questionId = questionId, custom = replyText))
        when {
            sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID ->
                graph.superRuntime.answerSuperQuestion(requestId, answers)
            sessionId.startsWith(NotificationCenter.WORKER_TARGET_PREFIX) -> {
                val workerId = sessionId.removePrefix(NotificationCenter.WORKER_TARGET_PREFIX).trim()
                if (workerId.isNotEmpty()) {
                    graph.superRuntime.answerWorkerQuestion(workerId, requestId, answers)
                }
            }
            else -> graph.questionCenter.answer(requestId, answers)
        }
        graph.notificationCenter.clearQuestionNotification(sessionId)
    }

    companion object {
        const val ACTION_STOP_SESSION = "io.github.sadami3066.sora.action.NOTIFICATION_STOP_SESSION"
        const val ACTION_REPLY_QUESTION = "io.github.sadami3066.sora.action.NOTIFICATION_REPLY_QUESTION"

        const val EXTRA_REQUEST_ID = "io.github.sadami3066.sora.extra.REQUEST_ID"
        const val EXTRA_QUESTION_ID = "io.github.sadami3066.sora.extra.QUESTION_ID"

        const val KEY_REPLY_TEXT = "sora_question_reply_text"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
