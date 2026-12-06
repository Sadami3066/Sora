package io.github.sadami3066.sora.ui.chat.state

import io.github.sadami3066.sora.conversation.ConversationState
import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.ui.common.chat.ChatUiState
import io.github.sadami3066.sora.ui.common.chat.state.SessionDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class SessionOpener(
    private val runtime: AgentRuntime,
    private val ioDispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val state: () -> ChatUiState,
    private val update: ((ChatUiState) -> ChatUiState) -> Unit,
    private val store: ConversationStore,
    private val draftFor: (String) -> SessionDraft?,
    private val moveDraft: (String, String) -> Unit,
    private val applySessionModel: (SessionModelSnapshot?) -> Unit,
    private val refreshWorkspaces: suspend () -> Unit,
    private val syncRemoteBotHistory: suspend (RuntimeWorkspace) -> Boolean = { false },
    private val userFacingError: (String) -> String,
    private val openFailedText: () -> String,
    private val startupFailedText: () -> String,
    private val reloadBusyText: () -> String,
    private val sessionNotReadyText: () -> String,
    private val reloadFailedText: () -> String,
    private val preferredSessionId: () -> String? = { null },
    private val onSessionActivated: (String) -> Unit = {},
) {
    private val jobs = mutableMapOf<String, Job>()
    private val openMutex = Mutex()
    private var latestEpoch = 0

    fun isOpening(sessionId: String): Boolean = jobs[sessionId]?.isActive == true

    suspend fun awaitOpening(sessionId: String) {
        jobs[sessionId]?.join()
    }

    fun selectWorkspace(workspaceId: String, initialInput: String = "") {
        val known = state().workspaces.firstOrNull { it.id == workspaceId }
        if (known != null) {
            switchToBot(known, initialInput)
            return
        }
        scope.launch {
            val workspace = withContext(ioDispatcher) {
                runtime.workspaces().firstOrNull { it.id == workspaceId }
            } ?: return@launch
            switchToBot(workspace, initialInput)
        }
    }

    fun openBotBySessionId(sessionId: String) {
        val botId = runtime.botIdForSession(sessionId)
            ?: AgentRuntime.parseBotSessionId(sessionId)
            ?: return
        selectWorkspace(botId)
    }

    fun switchToBot(workspace: RuntimeWorkspace, initialInput: String = "") {
        val sessionId = runtime.botSessionId(workspace.id) ?: AgentRuntime.botSessionId(workspace.id)
        val current = state()
        if (
            current.conversationId == sessionId &&
            current.currentWorkspaceId == workspace.id &&
            current.historyLoaded &&
            current.viewingArchive == null &&
            initialInput.isEmpty()
        ) {
            return
        }
        latestEpoch += 1
        val cached = store.peek(sessionId)
        val draft = draftFor(sessionId)
        val title = workspace.name
        onSessionActivated(sessionId)
        update {
            it.copy(
                conversation = cached?.copy(
                    title = title,
                    queuedInputs = emptyList(),
                ) ?: ConversationState(title = title),
                conversationId = sessionId,
                conversationCwd = workspace.cwd,
                currentWorkspaceId = workspace.id,
                archivedBotSessions = if (it.currentWorkspaceId == workspace.id) it.archivedBotSessions else emptyList(),
                viewingArchive = null,
                viewingArchiveMessages = emptyList(),
                compacting = false,
                switchingConversation = cached?.loaded != true,
                input = initialInput.ifEmpty { draft?.input.orEmpty() },
                quote = if (initialInput.isEmpty()) draft?.quote else null,
                attachments = if (initialInput.isEmpty()) draft?.attachments.orEmpty() else emptyList(),
                error = null,
                importingAttachment = false,
            )
        }
        applySessionModel(cached?.sessionModel)
        openBot(workspace, sessionId)
    }

    fun openBot(workspace: RuntimeWorkspace, sessionId: String) {
        jobs.remove(sessionId)?.cancel()
        val epoch = latestEpoch
        val job = scope.launch {
            try {
                openMutex.withLock { loadAndApply(workspace, sessionId, epoch) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (state().conversationId == sessionId) {
                    update {
                        it.copy(switchingConversation = false, error = userFacingError(error.message ?: openFailedText()))
                    }
                }
            } finally {
                jobs.remove(sessionId)
            }
        }
        jobs[sessionId] = job
    }

    suspend fun awaitOpen(sessionId: String) {
        jobs[sessionId]?.join()
    }

    private suspend fun loadAndApply(workspace: RuntimeWorkspace, sessionId: String, epoch: Int) {
        if (workspace.remote != null) {
            withContext(ioDispatcher) { syncRemoteBotHistory(workspace) }
        }
        val opened = withContext(ioDispatcher) { runtime.openBotSession(workspace.id) }
        if (epoch != latestEpoch) return
        val resolved = store.open(opened.sessionId, workspace.name)
        val archives = withContext(ioDispatcher) {
            runCatching { runtime.archivedBotSessions(workspace.id) }.getOrDefault(emptyList())
        }
        if (epoch != latestEpoch) return
        if (state().currentWorkspaceId == workspace.id) {
            update {
                it.copy(
                    conversation = resolved,
                    conversationId = opened.sessionId,
                    conversationCwd = opened.cwd,
                    archivedBotSessions = archives,
                    switchingConversation = false,
                    importingAttachment = false,
                )
            }
            applySessionModel(resolved.sessionModel)
        }
        refreshWorkspaces()
    }

    fun resetBot(botId: String, onReset: () -> Unit = {}) {
        scope.launch {
            try {
                val isRemote = state().workspaces.firstOrNull { it.id == botId }?.remote != null
                val opened = withContext(ioDispatcher) {
                    if (isRemote) runtime.resetRemoteMirror(botId) else runtime.archiveAndResetBot(botId)
                }
                val botName = state().workspaces.firstOrNull { it.id == botId }?.name
                val resolved = store.reopen(opened.sessionId, botName)
                val archives = withContext(ioDispatcher) {
                    runCatching { runtime.archivedBotSessions(botId) }.getOrDefault(emptyList())
                }
                if (state().currentWorkspaceId == botId) {
                    onSessionActivated(opened.sessionId)
                    update {
                        it.copy(
                            conversation = resolved,
                            conversationId = opened.sessionId,
                            conversationCwd = opened.cwd,
                            archivedBotSessions = archives,
                            viewingArchive = null,
                            viewingArchiveMessages = emptyList(),
                            input = "",
                            quote = null,
                            attachments = emptyList(),
                            error = null,
                        )
                    }
                    applySessionModel(resolved.sessionModel)
                }
                refreshWorkspaces()
                onReset()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: openFailedText())) }
            }
        }
    }

    suspend fun restoreInitialSession() {
        val workspaces: List<RuntimeWorkspace> = withContext(ioDispatcher) { runtime.workspaces() }
        val home = workspaces.firstOrNull { it.isHome } ?: workspaces.firstOrNull()
        if (home == null) {
            update { it.copy(ready = true, conversation = it.conversation.copy(loaded = true), error = startupFailedText()) }
            return
        }
        val preferredBotId = preferredSessionId()?.let { id ->
            runtime.botIdForSession(id) ?: AgentRuntime.parseBotSessionId(id)
        }
        val target = preferredBotId?.let { botId -> workspaces.firstOrNull { it.id == botId } } ?: home
        update {
            it.copy(
                ready = true,
                workspaces = workspaces,
                currentWorkspaceId = target.id,
                conversationCwd = target.cwd,
            )
        }
        switchToBot(target)
    }

    suspend fun reloadSession(): Result<Unit> {
        val current = state()
        if (current.sending) return Result.failure(IllegalStateException(reloadBusyText()))
        val sessionId = current.conversationId ?: return Result.failure(IllegalStateException(sessionNotReadyText()))
        update { it.copy(reloading = true) }
        return try {
            val bot = current.workspaces.firstOrNull { it.id == current.currentWorkspaceId }
            if (bot?.remote != null) {
                withContext(ioDispatcher) { syncRemoteBotHistory(bot) }
            }
            val reopenedId = withContext(ioDispatcher) { runtime.reloadSession(sessionId) }
            if (reopenedId != sessionId) {
                moveDraft(sessionId, reopenedId)
                store.move(sessionId, reopenedId)
                val resolved = store.peek(reopenedId)
                update {
                    it.copy(
                        conversation = resolved ?: it.conversation,
                        conversationId = reopenedId,
                        error = null,
                        reloading = false,
                    )
                }
                applySessionModel(resolved?.sessionModel)
            } else {
                val resolved = store.reopen(sessionId, bot?.name)
                update {
                    it.copy(
                        conversation = resolved,
                        error = null,
                        reloading = false,
                    )
                }
                applySessionModel(resolved.sessionModel)
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            update { it.copy(reloading = false) }
            throw cancelled
        } catch (error: Exception) {
            update { it.copy(reloading = false) }
            Result.failure(IllegalStateException(reloadFailedText(), error))
        }
    }
}
