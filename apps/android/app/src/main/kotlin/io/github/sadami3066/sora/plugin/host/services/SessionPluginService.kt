package io.github.sadami3066.sora.plugin.host.services

import io.github.sadami3066.sora.plugin.api.MessageRole
import io.github.sadami3066.sora.plugin.api.PluginMessage
import io.github.sadami3066.sora.plugin.api.SessionInfo
import io.github.sadami3066.sora.plugin.api.SessionService
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.Maintenance
import io.github.sadami3066.sora.runtime.SessionCommands
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

internal class SessionPluginService(
    private val runtime: ConversationQueries,
    private val commands: SessionCommands?,
    private val activeSessionId: StateFlow<String?>,
    private val maintenance: Maintenance? = null,
) : SessionService {
    override val active: SessionInfo?
        get() = activeSessionId.value?.let { id ->
            SessionInfo(id = id, busy = id in runtime.busySessionIds.value)
        }

    override fun observe(): Flow<SessionInfo?> =
        combine(activeSessionId, runtime.busySessionIds) { id, busy ->
            id?.let { current ->
                SessionInfo(
                    id = current,
                    title = resolveTitle(current),
                    busy = current in busy,
                )
            }
        }.distinctUntilChanged()

    override suspend fun list(): List<SessionInfo> {
        val busy = runtime.busySessionIds.value
        return runtime.workspaces().map { bot ->
            val sid = runtime.botSessionId(bot.id) ?: AgentRuntime.botSessionId(bot.id)
            SessionInfo(
                id = sid,
                title = bot.name,
                cwd = bot.cwd,
                busy = sid in busy,
            )
        }
    }

    override suspend fun prompt(text: String, sessionId: String?): Boolean {
        val target = sessionId ?: activeSessionId.value ?: return false
        val sender = commands ?: return false
        return runCatching { sender.send(target, text) }.isSuccess
    }

    override suspend fun history(sessionId: String, limit: Int): List<PluginMessage> = runCatching {
        runtime.history(sessionId).takeLast(limit).map { message ->
            PluginMessage(
                id = message.id.toString(),
                role = if (message.role == io.github.sadami3066.sora.runtime.AssistantRole.USER) {
                    MessageRole.USER
                } else {
                    MessageRole.ASSISTANT
                },
                text = message.text,
                timestampMs = message.startedAt,
            )
        }
    }.getOrDefault(emptyList())

    override suspend fun stop(sessionId: String): Boolean = commands?.let { sender ->
        runCatching { sender.stop(sessionId) }.isSuccess
    } ?: false

    override suspend fun create(title: String?): SessionInfo? {
        val sender = commands ?: return null
        val workspaces = runCatching { runtime.workspaces() }.getOrDefault(emptyList())
        val bot = workspaces.firstOrNull { it.isHome } ?: workspaces.firstOrNull() ?: return null
        val opened = runCatching { sender.openBotSession(bot.id) }.getOrNull() ?: return null
        return SessionInfo(
            id = opened.sessionId,
            title = bot.name,
            cwd = opened.cwd,
            busy = opened.sessionId in runtime.busySessionIds.value,
        )
    }

    override suspend fun rename(sessionId: String, title: String): Boolean = false

    override suspend fun delete(sessionId: String): Boolean = false

    override suspend fun open(sessionId: String): Boolean {
        val sender = commands ?: return false
        val botId = runtime.botIdForSession(sessionId)
            ?: AgentRuntime.parseBotSessionId(sessionId)
            ?: sessionId
        val exists = runCatching { runtime.workspaces().any { it.id == botId } }.getOrDefault(false)
        if (!exists) return false
        return runCatching { sender.openBotSession(botId) }.isSuccess
    }

    override suspend fun archive(sessionId: String, archived: Boolean): Boolean {
        if (!archived) return false
        val sender = commands ?: return false
        val botId = runtime.botIdForSession(sessionId)
            ?: AgentRuntime.parseBotSessionId(sessionId)
            ?: return false
        return runCatching { sender.archiveAndResetBot(botId) }.isSuccess
    }

    private suspend fun resolveTitle(sessionId: String): String? {
        val botId = runtime.botIdForSession(sessionId) ?: AgentRuntime.parseBotSessionId(sessionId) ?: return null
        return runCatching { runtime.workspaces().firstOrNull { it.id == botId }?.name }.getOrNull()
    }
}
