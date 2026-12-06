package io.github.sadami3066.sora.ui.chat.testing

import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.OpenedSession
import kotlinx.coroutines.CompletableDeferred

class DelayedOpenRuntime(private val delegate: FakeAgentRuntime) : AgentRuntime by delegate {
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun openBotSession(botId: String): OpenedSession {
        val pending = gate
        if (pending != null) pending.await()
        return delegate.openBotSession(botId)
    }
}
