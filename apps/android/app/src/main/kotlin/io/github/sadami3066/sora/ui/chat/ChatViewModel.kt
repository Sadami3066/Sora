package io.github.sadami3066.sora.ui.chat

import android.content.ComponentCallbacks2
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.sadami3066.sora.conversation.ConversationState
import io.github.sadami3066.sora.conversation.ConversationStore
import io.github.sadami3066.sora.conversation.ConversationStrings
import io.github.sadami3066.sora.data.AttachmentImport
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.ImageNormalizer
import io.github.sadami3066.sora.data.NormalizedImage
import io.github.sadami3066.sora.data.SendWhileRunning
import io.github.sadami3066.sora.data.parseAttachmentBlock
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.ArchivedSessionSummary
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.CompactionOutcome
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.MessageStatus
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.ModelSettings
import io.github.sadami3066.sora.runtime.ProviderDirectory
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SessionModelSnapshot
import io.github.sadami3066.sora.runtime.SessionUsage
import io.github.sadami3066.sora.runtime.SkillExpander
import io.github.sadami3066.sora.runtime.SkillSummary
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.TurnNotice
import io.github.sadami3066.sora.ui.chat.state.AutoRetryController
import io.github.sadami3066.sora.ui.chat.state.ModelController
import io.github.sadami3066.sora.ui.chat.state.SessionOpener
import io.github.sadami3066.sora.ui.chat.state.WorkspaceController
import io.github.sadami3066.sora.ui.chat.state.chatError
import io.github.sadami3066.sora.ui.common.chat.ChatUiState
import io.github.sadami3066.sora.ui.common.chat.ParsedCommand
import io.github.sadami3066.sora.ui.common.chat.ScrollAnchor
import io.github.sadami3066.sora.ui.common.chat.SkillMentions
import io.github.sadami3066.sora.ui.common.chat.extractSkillMentions
import io.github.sadami3066.sora.ui.common.chat.parseChatCommand
import io.github.sadami3066.sora.ui.common.chat.state.SessionDraftStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatViewModel(
    private val runtime: AgentRuntime,
    private val store: ConversationStore,
    private val providers: ProviderDirectory,
    private val modelConfigStore: ModelSettings,
    private val attachmentStore: AttachmentStore,
    private val prepareRuntime: suspend () -> Unit,
    private val autoRetry: Flow<Boolean> = flowOf(false),
    @Volatile private var uiStrings: ConversationStrings = ConversationStrings.fallback(),
    private val skillExpander: SkillExpander? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val dismissInterruptedQuestions: suspend (String) -> Unit = {},
    private val dismissInterruptedRun: suspend (String) -> Unit = {},
    private val resumeInterruptedRun: suspend (String) -> Boolean = { false },
    private val draftsDir: File? = null,
    private val normalizeImage: suspend (File, String) -> NormalizedImage? = { file, mime ->
        ImageNormalizer.normalize(file, mime)
    },
    private val onLocalModelPersisted: ((workspaceId: String, sessionId: String, model: SessionModelSnapshot) -> Unit)? = null,
    private val syncRemoteBotHistory: suspend (RuntimeWorkspace) -> Boolean = { false },
) : ViewModel() {
    private val mutableState = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = mutableState.asStateFlow()
    private val mutableAvailableSkills = MutableStateFlow<List<SkillSummary>>(emptyList())
    val availableSkills: StateFlow<List<SkillSummary>> = mutableAvailableSkills.asStateFlow()

    private val sessionDrafts = SessionDraftStore(
        viewModelScope,
        ioDispatcher,
        attachmentStore,
        normalizeImage,
        state = { mutableState.value },
        strings = { uiStrings },
        updateState = { transform -> mutableState.update(transform) },
        storageDir = draftsDir,
    )
    private val retryController: AutoRetryController = AutoRetryController(
        scope = viewModelScope,
        store = store,
        isActive = { sessionId -> mutableState.value.conversationId == sessionId },
        runtime = runtime,
        enabledFlow = autoRetry,
        canRetry = { message -> uiStrings.canAutoRetry(uiStrings.runErrorKind(message)) },
        awaitSession = { sessionId -> sessionOpener.awaitOpening(sessionId) },
        onBegin = ::retryStarted,
        onActiveError = ::applyRunError,
        onFailure = { sessionId, message -> finishRunError(sessionId, message) },
    )
    private val modelController: ModelController = ModelController(
        runtime = runtime,
        queries = runtime,
        providers = providers,
        settings = modelConfigStore,
        ioDispatcher = ioDispatcher,
        scope = viewModelScope,
        state = { mutableState.value },
        update = { transform -> mutableState.update(transform) },
        onModelChanged = { sessionId, model ->
            store.updateIfPresent(sessionId) { state -> state.copy(sessionModel = model) }
        },
        userFacingError = { message -> chatError(uiStrings, message) },
        switchModelFailedText = { uiStrings.switchModelFailed },
        switchThinkingFailedText = { uiStrings.switchThinkingFailed },
        onModelPersisted = { sessionId, model ->
            val current = mutableState.value
            val workspace = current.workspaces.firstOrNull { it.id == current.currentWorkspaceId }
            if (workspace != null && workspace.remote == null) {
                onLocalModelPersisted?.invoke(workspace.id, sessionId, model)
            }
        },
    )
    private val sessionOpener: SessionOpener = SessionOpener(
        runtime = runtime,
        ioDispatcher = ioDispatcher,
        scope = viewModelScope,
        state = { mutableState.value },
        update = { transform -> mutableState.update(transform) },
        store = store,
        draftFor = { sessionId -> sessionDrafts.restore(sessionId) },
        moveDraft = { from, to -> sessionDrafts.reopen(from, to) },
        applySessionModel = modelController::applySessionModel,
        refreshWorkspaces = ::refreshWorkspacesInternal,
        syncRemoteBotHistory = syncRemoteBotHistory,
        userFacingError = { message -> chatError(uiStrings, message) },
        openFailedText = { uiStrings.openConversationFailed },
        startupFailedText = { uiStrings.runtimeStartFailed },
        reloadBusyText = { uiStrings.reloadBusy },
        sessionNotReadyText = { uiStrings.sessionNotReady },
        reloadFailedText = { uiStrings.reloadFailed },
        preferredSessionId = sessionDrafts::persistedActiveSessionId,
        onSessionActivated = sessionDrafts::rememberActiveSession,
    )
    private val workspaceController: WorkspaceController = WorkspaceController(
        runtime = runtime,
        queries = runtime,
        ioDispatcher = ioDispatcher,
        scope = viewModelScope,
        state = { mutableState.value },
        update = { transform -> mutableState.update(transform) },
        selectWorkspace = sessionOpener::selectWorkspace,
        refreshWorkspaces = ::refreshWorkspacesInternal,
        userFacingError = { message -> chatError(uiStrings, message) },
        createWorkspaceFailedText = { uiStrings.createWorkspaceFailed },
    )
    private var observationJob: Job? = null
    private var observedSessionId: String? = null
    private var expanding = false
    private val busyPinned = mutableSetOf<String>()
    private val resumingInterruptedSessions = mutableSetOf<String>()
    private var historyMutationInFlight = false

    init {
        store.setRetryGate(retryController::isRetrying)
        store.onEvict = sessionDrafts::forget
        viewModelScope.launch {
            mutableState.map { it.conversationId }.distinctUntilChanged().collect(::observeConversation)
        }
        viewModelScope.launch {
            runtime.busySessionIds.collect { ids ->
                (ids - busyPinned).forEach(store::pin)
                busyPinned.clear()
                busyPinned += ids
                mutableState.update { it.copy(busySessionIds = ids) }
            }
        }
        viewModelScope.launch {
            store.droppedInputs.collect { dropped ->
                if (dropped.sessionId == mutableState.value.conversationId) {
                    mutableState.update { state ->
                        state.copy(input = sessionDrafts.mergeDroppedInput(state.input, dropped.texts))
                    }
                }
            }
        }
        viewModelScope.launch {
            store.sessionChanges.collect { refreshWorkspacesInternal() }
        }
        viewModelScope.launch {
            store.events.collect { scoped ->
                val reset = scoped.event as? RuntimeEvent.BotSessionReset ?: return@collect
                if (reset.botId == mutableState.value.currentWorkspaceId) {
                    sessionDrafts.clearDraft(reset.newSessionId)
                    val bot = mutableState.value.workspaces.firstOrNull { it.id == reset.botId }
                    if (bot != null) {
                        sessionOpener.openBot(bot, reset.newSessionId)
                    } else {
                        refreshWorkspacesInternal()
                    }
                }
            }
        }
        viewModelScope.launch {
            store.runFailures.collect { failure ->
                if (failure.sessionId == mutableState.value.conversationId) {
                    val failed = mutableState.value.messages.none { message -> message.status == MessageStatus.FAILED }
                    if (failed) mutableState.update { it.copy(error = uiStrings.runError(failure.message)) }
                }
            }
        }
        viewModelScope.launch {
            store.failures.collect { failure ->
                if (failure.sessionId == mutableState.value.conversationId) {
                    mutableState.update {
                        it.copy(error = chatError(uiStrings, failure.message.ifBlank { uiStrings.requestFailed }))
                    }
                }
            }
        }
        viewModelScope.launch {
            store.lifecycle.collect { scoped ->
                val event = scoped.event
                if (event is RuntimeEvent.ActivityChanged && retryController.onActivityChanged(event.runId)) return@collect
                retryController.onRetryEvent(scoped.sessionId, event)
            }
        }
        launchRuntimeInit()
    }

    private fun launchRuntimeInit() {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    prepareRuntime()
                    runtime.ensureStarted()
                }
                val config = modelConfigStore.read()
                if (mutableState.value.providerId.isBlank()) modelController.applyConfig(config)
                sessionOpener.restoreInitialSession()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        ready = true,
                        conversation = it.conversation.copy(loaded = true),
                        error = chatError(uiStrings, error.message ?: uiStrings.runtimeStartFailed),
                    )
                }
            }
        }
    }

    fun updateUiStrings(strings: ConversationStrings) {
        val languageChanged = uiStrings.newChatTitle != strings.newChatTitle ||
            uiStrings.thinking != strings.thinking
        uiStrings = strings
        store.updateStrings(strings)
        if (languageChanged) {
            viewModelScope.launch { refreshWorkspacesInternal() }
        }
    }

    fun requestSessionsRefresh() {
        viewModelScope.launch { refreshWorkspacesInternal() }
    }

    fun refreshModelCatalog() = modelController.refreshModels()

    fun refreshWorkspaces() {
        viewModelScope.launch { refreshWorkspacesInternal() }
    }

    fun onInputChange(value: String) = sessionDrafts.updateInput(value)

    fun refreshAvailableSkills() {
        val cwd = mutableState.value.conversationCwd
        if (cwd.isBlank()) {
            mutableAvailableSkills.value = emptyList()
            return
        }
        viewModelScope.launch {
            val skills = withContext(ioDispatcher) {
                runCatching { skillExpander?.list(cwd) }.getOrNull()
            }.orEmpty()
            if (mutableState.value.conversationCwd == cwd) mutableAvailableSkills.value = skills
        }
    }

    fun quote(messageId: Long, text: String) = sessionDrafts.setQuote(messageId, text)

    fun clearQuote() = sessionDrafts.clearQuote()

    fun attach(uri: Uri) = sessionDrafts.attach(uri)

    internal fun launchAttachmentImport(
        sessionId: String,
        root: File,
        load: suspend () -> AttachmentImport,
    ) = sessionDrafts.importAttachment(sessionId, root, load)

    fun removeAttachment(id: String) = sessionDrafts.removeAttachment(id)

    fun send(sendWhileRunning: SendWhileRunning = SendWhileRunning.STEER) {
        val current = mutableState.value
        if (expanding || current.viewingArchive != null) return
        if (!current.ready || !current.historyLoaded) {
            mutableState.update { it.copy(error = uiStrings.restoringSession) }
            return
        }
        if (current.conversationId == null) {
            mutableState.update { it.copy(error = uiStrings.sessionNotReady) }
            return
        }
        if (current.switchingConversation || current.importingAttachment) return
        val text = current.input.trim()
        if (text.isEmpty() && current.attachments.isEmpty()) return
        if (current.sending) {
            if (text.startsWith("/")) {
                mutableState.update { it.copy(error = uiStrings.stopBeforeCommand) }
            } else if (sendWhileRunning == SendWhileRunning.QUEUE) {
                submitQueued(InputQueueKind.FOLLOW_UP)
            } else {
                steerNow()
            }
            return
        }
        val isRemoteWorkspace = current.workspaces.firstOrNull { it.id == current.currentWorkspaceId }?.remote != null
        if (!isRemoteWorkspace) {
            when (val parsed = parseChatCommand(text)) {
                is ParsedCommand.Skill -> {
                    expandAndSend(parsed.name, parsed.args)
                    return
                }

                else -> Unit
            }
            val mentions = extractSkillMentions(text)
            if (mentions != null) {
                expandInlineAndSend(mentions)
                return
            }
        }
        startTurn(
            prompt = sessionDrafts.buildPrompt(current.quote, current.attachments, text),
            imageRefs = sessionDrafts.imageRefs(current.attachments),
        )
    }

    fun steerNow() {
        submitQueued(InputQueueKind.STEER)
    }

    fun followUpNow() {
        submitQueued(InputQueueKind.FOLLOW_UP)
    }

    fun removeQueuedInput(input: QueuedInput) {
        val sessionId = mutableState.value.conversationId ?: return
        val removed = runCatching { store.removeQueuedInput(sessionId, input.kind, input.text) }.getOrDefault(false)
        if (!removed) return
        mutableState.update { state ->
            state.copy(input = sessionDrafts.mergeDroppedInput(state.input, listOf(input.text)))
        }
    }

    fun sendQueuedNow(input: QueuedInput) {
        val current = mutableState.value
        val sessionId = current.conversationId ?: return
        if (!runCatching { store.removeQueuedInput(sessionId, input.kind, input.text) }.getOrDefault(false)) return
        store.steer(sessionId, input.text)
    }

    fun clearQueuedInputs() {
        val sessionId = mutableState.value.conversationId ?: return
        val dropped = runCatching { store.clearQueuedInputs(sessionId) }.getOrDefault(emptyList())
        mutableState.update { state ->
            state.copy(input = sessionDrafts.mergeDroppedInput(state.input, dropped))
        }
    }

    private fun submitQueued(kind: InputQueueKind) {
        val current = mutableState.value
        if (current.viewingArchive != null) return
        if (!current.ready || !current.historyLoaded) {
            mutableState.update { it.copy(error = uiStrings.restoringSession) }
            return
        }
        val sessionId = current.conversationId ?: return
        if (current.switchingConversation || current.importingAttachment) return
        if (!current.sending) {
            send()
            return
        }
        val text = current.input.trim()
        if (text.isEmpty() && current.attachments.isEmpty()) return
        if (text.startsWith("/")) {
            mutableState.update { it.copy(error = uiStrings.stopBeforeCommand) }
            return
        }
        val root = sessionDrafts.attachmentRoot(current)
        val imageRefs = sessionDrafts.imageRefs(current.attachments)
        if (imageRefs.isNotEmpty() && root == null) {
            mutableState.update { it.copy(error = uiStrings.preparingSession) }
            return
        }
        val draftInput = current.input
        val draftQuote = current.quote
        val draftAttachments = current.attachments
        val prompt = sessionDrafts.buildPrompt(draftQuote, draftAttachments, text)
        mutableState.update {
            it.copy(input = "", quote = null, attachments = emptyList(), error = null)
        }
        sessionDrafts.clearDraft(sessionId)
        viewModelScope.launch {
            try {
                val images = sessionDrafts.normalizeImages(sessionId, imageRefs, root)
                sessionOpener.awaitOpening(sessionId)
                store.submitQueuedAwait(
                    sessionId = sessionId,
                    prompt = prompt,
                    images = images,
                    followUp = kind == InputQueueKind.FOLLOW_UP,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { state ->
                    if (state.conversationId != sessionId) {
                        state
                    } else {
                        state.copy(
                            input = if (state.input.isBlank()) draftInput else state.input,
                            quote = state.quote ?: draftQuote,
                            attachments = if (state.attachments.isEmpty()) draftAttachments else state.attachments,
                            error = chatError(uiStrings, error.message ?: uiStrings.requestFailed),
                        )
                    }
                }
            }
        }
    }

    fun retry(messageId: Long) {
        retryController.manualRetry(mutableState.value, messageId)
    }

    fun clearError() {
        mutableState.update { it.copy(error = null) }
    }

    fun retryCurrentSession() {
        val current = mutableState.value
        mutableState.update { it.copy(error = null) }
        val sessionId = current.conversationId
        if (!current.ready || sessionId == null) {
            launchRuntimeInit()
        } else {
            sessionOpener.openBotBySessionId(sessionId)
        }
    }

    private fun retryStarted(sessionId: String) {
        if (mutableState.value.conversationId != sessionId) return
        mutableState.update { it.copy(error = null) }
    }

    private fun applyRunError(sessionId: String, reduced: ConversationState, error: String?) {
        if (mutableState.value.conversationId != sessionId) return
        mutableState.update { it.copy(conversation = reduced, error = error ?: it.error) }
    }

    fun dismissInterruptedCurrentSession() {
        val sessionId = mutableState.value.conversationId ?: return
        dismissInterruptedNotice(sessionId)
    }

    fun resumeInterruptedCurrentSession() {
        val current = mutableState.value
        val sessionId = current.conversationId ?: return
        if (current.sending || current.switchingConversation || sessionId in resumingInterruptedSessions) return
        resumingInterruptedSessions += sessionId
        store.updateIfPresent(sessionId) { state ->
            state.copy(messages = state.messages.filterNot { message -> message.notice.isInterruptedNotice() })
        }
        mutableState.update { it.copy(error = null) }
        viewModelScope.launch {
            try {
                ignoreFailure { dismissInterruptedQuestions(sessionId) }
                val started = withContext(ioDispatcher) { resumeInterruptedRun(sessionId) }
                if (!started) {
                    ignoreFailure { dismissInterruptedRun(sessionId) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (mutableState.value.conversationId == sessionId) {
                    mutableState.update {
                        it.copy(error = chatError(uiStrings, error.message ?: uiStrings.requestFailed))
                    }
                }
            } finally {
                resumingInterruptedSessions -= sessionId
            }
        }
    }

    private fun dismissInterruptedNotice(sessionId: String) {
        store.updateIfPresent(sessionId) { state ->
            state.copy(messages = state.messages.filterNot { message -> message.notice.isInterruptedNotice() })
        }
        viewModelScope.launch {
            ignoreFailure { dismissInterruptedQuestions(sessionId) }
            ignoreFailure { dismissInterruptedRun(sessionId) }
        }
    }

    private suspend fun ignoreFailure(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Unit
        }
    }

    private fun startTurn(
        prompt: String,
        imageRefs: List<AttachmentRef> = emptyList(),
    ) {
        val current = mutableState.value
        val sessionId = current.conversationId ?: return
        val root = sessionDrafts.attachmentRoot(current)
        if (imageRefs.isNotEmpty() && root == null) {
            mutableState.update { it.copy(error = uiStrings.preparingSession) }
            return
        }
        retryController.clear(sessionId)
        dismissInterruptedNotice(sessionId)
        val botName = current.workspaces.firstOrNull { it.id == current.currentWorkspaceId }?.name
            ?: current.conversationTitle.takeIf { it.isNotBlank() }
        val sent = store.send(
            sessionId = sessionId,
            prompt = prompt,
            title = botName,
            prepareImages = { sessionDrafts.normalizeImages(sessionId, imageRefs, root) },
        )
        if (!sent) return
        mutableState.update {
            it.copy(
                conversation = store.peek(sessionId) ?: it.conversation,
                input = "",
                quote = null,
                attachments = emptyList(),
                error = null,
            )
        }
        sessionDrafts.clearDraft(sessionId)
    }

    private fun expandAndSend(name: String, args: String) {
        val current = mutableState.value
        val sessionId = current.conversationId ?: return
        expanding = true
        mutableState.update { it.copy(conversation = it.conversation.copy(sending = true), error = null) }
        viewModelScope.launch {
            try {
                val expansion = withContext(ioDispatcher) {
                    skillExpander?.expand(current.conversationCwd, name, args)
                }
                if (mutableState.value.conversationId != sessionId) return@launch
                if (expansion == null) {
                    mutableState.update {
                        it.copy(conversation = it.conversation.copy(sending = false), error = uiStrings.skillMissing(name))
                    }
                    return@launch
                }
                startTurn(
                    prompt = sessionDrafts.buildPrompt(current.quote, current.attachments, expansion.prompt),
                    imageRefs = sessionDrafts.imageRefs(current.attachments),
                )
            } finally {
                expanding = false
            }
        }
    }

    private fun expandInlineAndSend(mentions: SkillMentions) {
        val current = mutableState.value
        val sessionId = current.conversationId ?: return
        expanding = true
        mutableState.update { it.copy(conversation = it.conversation.copy(sending = true), error = null) }
        viewModelScope.launch {
            try {
                val expansions = withContext(ioDispatcher) {
                    mentions.names.map { name -> skillExpander?.expand(current.conversationCwd, name, "") }
                }
                if (mutableState.value.conversationId != sessionId) return@launch
                val missing = mentions.names.getOrNull(expansions.indexOfFirst { it == null })
                if (missing != null) {
                    mutableState.update {
                        it.copy(conversation = it.conversation.copy(sending = false), error = uiStrings.skillMissing(missing))
                    }
                    return@launch
                }
                val prompt = buildString {
                    expansions.forEachIndexed { index, expansion ->
                        if (index > 0) append("\n\n")
                        append(expansion?.prompt.orEmpty())
                    }
                    val body = mentions.text.trim()
                    if (body.isNotEmpty()) {
                        if (isNotEmpty()) append("\n\n")
                        append(body)
                    }
                }
                startTurn(
                    prompt = sessionDrafts.buildPrompt(current.quote, current.attachments, prompt),
                    imageRefs = sessionDrafts.imageRefs(current.attachments),
                )
            } finally {
                expanding = false
            }
        }
    }

    fun stop() {
        val sessionId = mutableState.value.conversationId ?: return
        retryController.clear(sessionId)
        val dropped = store.stop(sessionId)
        mutableState.update { state ->
            state.copy(input = sessionDrafts.mergeDroppedInput(state.input, dropped))
        }
    }

    fun onAppForeground() {
        store.onAppForeground()
    }

    fun updateScrollAnchor(sessionId: String, index: Int, offset: Int, atBottom: Boolean = false) =
        sessionDrafts.updateAnchor(sessionId, index, offset, atBottom)

    fun scrollAnchorFor(sessionId: String): ScrollAnchor? = sessionDrafts.anchor(sessionId)

    fun onTrimMemory(level: Int) {
        if (level != ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            level != ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            return
        }
        val keep = setOfNotNull(mutableState.value.conversationId) + mutableState.value.busySessionIds
        store.evictUnpinned(keep)
        sessionDrafts.retainOnly(keep)
    }

    suspend fun reloadSession(): Result<Unit> = sessionOpener.reloadSession()

    fun rewindToUserMessage(messageId: Long, onResult: ((Boolean) -> Unit)? = null) {
        if (historyMutationInFlight) {
            onResult?.invoke(false)
            return
        }
        val current = mutableState.value
        val sessionId = current.conversationId ?: run {
            onResult?.invoke(false)
            return
        }
        val workspace = current.workspaces.firstOrNull { it.id == current.currentWorkspaceId }
        if (workspace?.remote != null || current.sending || current.reloading || current.switchingConversation || current.viewingArchive != null) {
            onResult?.invoke(false)
            return
        }
        val userMessages = current.messages.filter {
            it.role == AssistantRole.USER && it.notice == null && it.summary == null && it.customType == null
        }
        val targetUserTurnIndex = userMessages.indexOfFirst { it.id == messageId }
        if (targetUserTurnIndex < 0) {
            onResult?.invoke(false)
            return
        }
        val restoredText = extractEditablePrompt(userMessages[targetUserTurnIndex].text)
        historyMutationInFlight = true
        viewModelScope.launch {
            val outcome = try {
                runCatching {
                    withContext(ioDispatcher) {
                        runtime.rewindBotSession(current.currentWorkspaceId, targetUserTurnIndex)
                    }
                    val resolved = store.reopen(sessionId, workspace?.name)
                    if (mutableState.value.conversationId == sessionId) {
                        mutableState.update {
                            it.copy(
                                conversation = resolved,
                                input = restoredText,
                                quote = null,
                                attachments = emptyList(),
                                error = null,
                            )
                        }
                        modelController.applySessionModel(resolved.sessionModel)
                    }
                    refreshWorkspacesInternal()
                    true
                }.getOrDefault(false)
            } finally {
                historyMutationInFlight = false
            }
            onResult?.invoke(outcome)
        }
    }

    private fun extractEditablePrompt(rawText: String): String {
        val withoutAttachments = parseAttachmentBlock(rawText).text.trim()
        if (!withoutAttachments.startsWith("> ")) return withoutAttachments
        val splitAt = withoutAttachments.indexOf("\n\n")
        return if (splitAt >= 0) withoutAttachments.substring(splitAt + 2).trim() else withoutAttachments
    }

    fun openConversationById(id: String) {
        rememberDraft()
        sessionOpener.openBotBySessionId(id)
    }

    fun selectWorkspace(workspaceId: String, initialInput: String = "") {
        rememberDraft()
        sessionOpener.selectWorkspace(workspaceId, initialInput)
    }

    fun selectBot(botId: String, initialInput: String = "") = selectWorkspace(botId, initialInput)

    fun archiveAndResetBot(
        botId: String = mutableState.value.currentWorkspaceId,
        onReset: () -> Unit = {},
    ) {
        val current = mutableState.value
        if (current.currentWorkspaceId == botId && current.sending) return
        mutableState.value.conversationId?.let { sessionDrafts.clearDraft(it) }
        sessionOpener.resetBot(botId, onReset)
    }

    fun resetRemoteBotMirror(
        botId: String,
        newPeerSessionId: String? = null,
        onReset: () -> Unit = {},
    ) {
        mutableState.value.conversationId?.let { sessionDrafts.clearDraft(it) }
        sessionOpener.resetBot(botId) {
            val sid = mutableState.value.conversationId
            val cleanPeer = newPeerSessionId?.trim()?.takeIf { it.isNotEmpty() }
            if (sid != null && cleanPeer != null) {
                io.github.sadami3066.sora.remote.RemoteSessionRegistry.bindPeerSession(sid, cleanPeer)
            }
            onReset()
        }
    }

    fun rewindRemoteToUserMessage(
        messageId: Long,
        remoteRewind: suspend (Int) -> Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (historyMutationInFlight) {
            onResult?.invoke(false)
            return
        }
        val current = mutableState.value
        val sessionId = current.conversationId ?: run {
            onResult?.invoke(false)
            return
        }
        val workspace = current.workspaces.firstOrNull { it.id == current.currentWorkspaceId }
        if (workspace?.remote == null || current.sending || current.reloading || current.switchingConversation || current.viewingArchive != null) {
            onResult?.invoke(false)
            return
        }
        val userMessages = current.messages.filter {
            it.role == AssistantRole.USER && it.notice == null && it.summary == null && it.customType == null
        }
        val targetUserTurnIndex = userMessages.indexOfFirst { it.id == messageId }
        if (targetUserTurnIndex < 0) {
            onResult?.invoke(false)
            return
        }
        val restoredText = extractEditablePrompt(userMessages[targetUserTurnIndex].text)
        historyMutationInFlight = true
        viewModelScope.launch {
            val outcome = try {
                val ok = withContext(ioDispatcher) { runCatching { remoteRewind(targetUserTurnIndex) }.getOrDefault(false) }
                if (!ok) {
                    false
                } else {
                    withContext(ioDispatcher) { syncRemoteBotHistory(workspace) }
                    val reopened = withContext(ioDispatcher) {
                        runCatching { runtime.openBotSession(workspace.id) }.getOrNull()
                    }
                    val targetSid = reopened?.sessionId ?: sessionId
                    val resolved = store.reopen(targetSid, workspace.name)
                    if (mutableState.value.currentWorkspaceId == workspace.id) {
                        mutableState.update {
                            it.copy(
                                conversation = resolved,
                                conversationId = targetSid,
                                input = restoredText,
                                quote = null,
                                attachments = emptyList(),
                                error = null,
                            )
                        }
                        modelController.applySessionModel(resolved.sessionModel)
                    }
                    refreshWorkspacesInternal()
                    true
                }
            } finally {
                historyMutationInFlight = false
            }
            onResult?.invoke(outcome)
        }
    }

    fun refreshArchivedSessions(botId: String = mutableState.value.currentWorkspaceId) {
        viewModelScope.launch {
            val archives = withContext(ioDispatcher) {
                runCatching { runtime.archivedBotSessions(botId) }.getOrDefault(emptyList())
            }
            if (mutableState.value.currentWorkspaceId == botId) {
                mutableState.update { it.copy(archivedBotSessions = archives) }
            }
        }
    }

    fun openArchive(archive: ArchivedSessionSummary) {
        viewModelScope.launch {
            val bot = mutableState.value.workspaces.firstOrNull { it.id == archive.botId }
            if (bot != null && mutableState.value.currentWorkspaceId != bot.id) {
                sessionOpener.switchToBot(bot)
            }
            val history = withContext(ioDispatcher) {
                runCatching { runtime.readArchivedHistory(archive.botId, archive.archiveId) }.getOrDefault(emptyList())
            }
            mutableState.update {
                it.copy(
                    viewingArchive = archive,
                    viewingArchiveMessages = history,
                    error = null,
                )
            }
        }
    }

    fun openArchiveMessages(
        botId: String,
        archive: ArchivedSessionSummary,
        messages: List<AssistantMessage>,
    ) {
        viewModelScope.launch {
            val bot = mutableState.value.workspaces.firstOrNull { it.id == botId }
            if (bot != null && mutableState.value.currentWorkspaceId != bot.id) {
                sessionOpener.switchToBot(bot)
            }
            mutableState.update {
                it.copy(
                    viewingArchive = archive,
                    viewingArchiveMessages = messages,
                    error = null,
                )
            }
        }
    }

    fun closeArchive() {
        mutableState.update {
            it.copy(
                viewingArchive = null,
                viewingArchiveMessages = emptyList(),
            )
        }
    }

    fun createWorkspace(
        name: String,
        avatar: String? = null,
        intro: String? = null,
        enabledInSuper: Boolean = true,
        customCwd: String? = null,
        onCreated: () -> Unit = {},
    ) = workspaceController.create(name, avatar, intro, enabledInSuper, customCwd, onCreated)

    fun renameWorkspace(workspaceId: String, name: String) = workspaceController.rename(workspaceId, name)

    fun updateWorkspaceProfile(workspaceId: String, avatar: String?, intro: String?) =
        workspaceController.updateProfile(workspaceId, avatar, intro)

    fun updateWorkspaceDefaultModel(workspaceId: String, model: ModelConfig?) =
        workspaceController.updateDefaultModel(workspaceId, model)

    fun updateWorkspaceSuperEnabled(workspaceId: String, enabled: Boolean) =
        workspaceController.updateSuperEnabled(workspaceId, enabled)

    fun updateWorkspaceCustomCwd(workspaceId: String, customCwd: String?) =
        workspaceController.updateCustomCwd(workspaceId, customCwd)

    fun deleteWorkspace(workspaceId: String, onDeleted: () -> Unit = {}) =
        workspaceController.delete(workspaceId, onDeleted)

    fun setModel(modelId: String) = modelController.setModel(modelId)

    fun setProvider(providerId: String) = modelController.setProvider(providerId)

    fun setThinkingLevel(level: ThinkingLevel) = modelController.setThinkingLevel(level)

    fun updateSessionUsage(sessionId: String, usage: SessionUsage?) {
        store.updateIfPresent(sessionId) { state -> state.copy(usage = usage) }
    }

    fun adoptConfiguredModel(config: ModelConfig) = modelController.adoptConfiguredModel(config)

    fun compactContext() {
        val current = mutableState.value
        if (!current.ready || !current.historyLoaded || current.viewingArchive != null) return
        val sessionId = current.conversationId ?: return
        if (current.sending || current.switchingConversation || current.compacting) return
        mutableState.update { it.copy(compacting = true, error = null) }
        viewModelScope.launch {
            val outcome = try {
                runtime.compact(sessionId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CompactionOutcome.Failed(error.message)
            }
            mutableState.update { it.copy(compacting = false) }
            when (outcome) {
                is CompactionOutcome.Done -> {
                    try {
                        val botName = mutableState.value.workspaces
                            .firstOrNull { it.id == mutableState.value.currentWorkspaceId }
                            ?.name
                        store.reopen(sessionId, botName ?: store.peek(sessionId)?.title)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (mutableState.value.conversationId == sessionId) {
                            mutableState.update { it.copy(error = chatError(uiStrings, error.message ?: uiStrings.compactionFailed)) }
                        }
                    }
                }

                CompactionOutcome.Empty -> showCommandError(uiStrings.nothingToCompact, sessionId)
                CompactionOutcome.Busy -> showCommandError(uiStrings.compactionBusy, sessionId)
                CompactionOutcome.Unavailable -> showCommandError(uiStrings.compactionUnavailable, sessionId)
                is CompactionOutcome.Failed -> showCommandError(uiStrings.runError(outcome.message), sessionId)
            }
        }
    }

    fun showCommandError(message: String) {
        mutableState.update { it.copy(error = message) }
    }

    private fun showCommandError(message: String, sessionId: String) {
        if (mutableState.value.conversationId == sessionId) {
            mutableState.update { it.copy(error = message) }
        }
    }

    fun toggleStep(messageId: Long, stepId: Long) {
        val sessionId = mutableState.value.conversationId ?: return
        store.toggleStep(sessionId, messageId, stepId)
    }

    fun reloadBotSessionIfActive(botId: String) {
        viewModelScope.launch {
            val current = mutableState.value
            if (current.currentWorkspaceId != botId || current.sending || current.switchingConversation) return@launch
            val sessionId = current.conversationId ?: return@launch
            val bot = current.workspaces.firstOrNull { it.id == botId }
            if (bot?.remote != null) {
                withContext(ioDispatcher) { syncRemoteBotHistory(bot) }
            }
            val opened = withContext(ioDispatcher) {
                runCatching { runtime.openBotSession(botId) }.getOrNull()
            }
            val targetSid = opened?.sessionId ?: sessionId
            val resolved = runCatching {
                store.reopen(targetSid, bot?.name)
            }.getOrNull() ?: return@launch
            val archives = withContext(ioDispatcher) {
                runCatching { runtime.archivedBotSessions(botId) }.getOrDefault(emptyList())
            }
            if (mutableState.value.currentWorkspaceId == botId) {
                mutableState.update {
                    it.copy(
                        conversation = resolved,
                        conversationId = targetSid,
                        archivedBotSessions = archives,
                        error = null,
                    )
                }
                modelController.applySessionModel(resolved.sessionModel)
            }
            refreshWorkspacesInternal()
        }
    }

    fun onRemoteBotDeleted(workspaceId: String) {
        viewModelScope.launch {
            if (mutableState.value.currentWorkspaceId == workspaceId) {
                val workspaces = withContext(ioDispatcher) { runtime.workspaces() }
                val fallback = workspaces.firstOrNull { it.isHome && it.id != workspaceId }
                    ?: workspaces.firstOrNull { it.id != workspaceId }
                if (fallback != null) {
                    sessionOpener.selectWorkspace(fallback.id)
                }
            }
            refreshWorkspacesInternal()
        }
    }

    override fun onCleared() {
        rememberDraft()
        sessionDrafts.flushNow()
        observationJob?.cancel()
        observedSessionId?.takeIf { it !in busyPinned }?.let(store::unpin)
        observedSessionId = null
        super.onCleared()
    }

    private fun observeConversation(sessionId: String?) {
        if (sessionId == observedSessionId) return
        val previous = observedSessionId
        observedSessionId = sessionId
        observationJob?.cancel()
        observationJob = null
        if (sessionId == null) {
            previous?.takeIf { it !in busyPinned }?.let(store::unpin)
            mutableState.update { state ->
                if (state.switchingConversation) state else state.copy(conversation = ConversationState())
            }
            return
        }
        store.pin(sessionId)
        previous?.takeIf { it != sessionId && it !in busyPinned }?.let(store::unpin)
        observationJob = viewModelScope.launch {
            store.observe(sessionId).collect { conversation ->
                mutableState.update { state ->
                    if (state.conversationId != sessionId) {
                        state
                    } else {
                        state.copy(
                            conversation = conversation,
                            switchingConversation = if (conversation.loaded) false else state.switchingConversation,
                            importingAttachment = if (conversation.loaded) false else state.importingAttachment,
                        )
                    }
                }
            }
        }
    }

    private fun rememberDraft() {
        val current = mutableState.value
        val sessionId = current.conversationId ?: return
        sessionDrafts.remember(sessionId, current)
    }

    private fun TurnNotice?.isInterruptedNotice(): Boolean =
        this is TurnNotice.InterruptedQuestions || this is TurnNotice.InterruptedRun

    private fun finishRunError(sessionId: String, message: String?) {
        retryController.finishRunError(sessionId, message, uiStrings)
    }

    private suspend fun refreshWorkspacesInternal() {
        val workspaces = withContext(ioDispatcher) { runtime.workspaces() }
        val activeBotId = mutableState.value.currentWorkspaceId
        val archives = if (workspaces.any { it.id == activeBotId }) {
            withContext(ioDispatcher) {
                runCatching { runtime.archivedBotSessions(activeBotId) }.getOrDefault(emptyList())
            }
        } else {
            emptyList()
        }
        val activeBot = workspaces.firstOrNull { it.id == activeBotId }
        mutableState.update { state ->
            val updatedTitle = activeBot?.name?.takeIf { it.isNotBlank() } ?: state.conversation.title
            val updatedConversation = if (state.conversation.title != updatedTitle) {
                state.conversation.copy(title = updatedTitle)
            } else {
                state.conversation
            }
            state.copy(
                workspaces = workspaces,
                archivedBotSessions = archives,
                conversation = updatedConversation,
            )
        }
        if (activeBot == null && activeBotId.startsWith("remote:")) {
            val fallback = workspaces.firstOrNull { it.isHome } ?: workspaces.firstOrNull()
            if (fallback != null && fallback.id != activeBotId) {
                sessionOpener.selectWorkspace(fallback.id)
            }
        }
    }

    private fun applySessionModel(model: SessionModelSnapshot?) = modelController.applySessionModel(model)
}
