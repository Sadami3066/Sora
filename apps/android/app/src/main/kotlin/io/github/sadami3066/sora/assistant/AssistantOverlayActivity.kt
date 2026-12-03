package io.github.sadami3066.sora.assistant

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.SoraApplication
import io.github.sadami3066.sora.MainActivity
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.conversation.ConversationState
import io.github.sadami3066.sora.core.AssistantEntry
import io.github.sadami3066.sora.service.Diagnostics
import io.github.sadami3066.sora.core.resolveAttachmentRoot
import io.github.sadami3066.sora.data.LanguagePreferences
import io.github.sadami3066.sora.data.OverlayEntryMode
import io.github.sadami3066.sora.data.UiPreferences
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.screen.ScreenCaptureResult
import io.github.sadami3066.sora.service.AgentService
import io.github.sadami3066.sora.theme.HostTheme
import io.github.sadami3066.sora.service.AppVisibility
import io.github.sadami3066.sora.service.NotificationCenter
import io.github.sadami3066.sora.ui.common.chat.AttachmentSource
import io.github.sadami3066.sora.ui.common.chat.AttachmentSourceSheet
import io.github.sadami3066.sora.ui.common.chat.CameraCaptureSheet
import io.github.sadami3066.sora.ui.common.chat.rememberAttachmentPickers
import io.github.sadami3066.sora.ui.common.shareChooser
import io.github.sadami3066.sora.ui.common.ProvideHostFiles
import io.github.sadami3066.sora.ui.common.chat.ProvidePluginManager
import io.github.sadami3066.sora.ui.navigation.AppDestination
import io.github.sadami3066.sora.ui.shell.rememberShellConversationStrings
import io.github.sadami3066.sora.ui.superagent.SuperChatViewModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch



class AssistantOverlayActivity : ComponentActivity() {
    private val graph by lazy { (application as SoraApplication).graph }
    private val draftStore by lazy {
        OverlayDraftStore(PreferencesOverlayDraftPersistence(this))
    }
    private var controller: AssistantOverlayController? = null
    private var requestedSessionId by mutableStateOf<String?>(null)
    private var entryGeneration by mutableIntStateOf(1)
    private var skipEntryBehavior by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LanguagePreferences.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disableWindowTransitions()
        enableEdgeToEdge()
        AgentService.start(this)
        val initialIntentSessionId = intent.requestedSessionId()
        requestedSessionId = savedInstanceState?.getString(STATE_SESSION_ID)
            ?: initialIntentSessionId
        skipEntryBehavior = savedInstanceState == null && initialIntentSessionId != null
        requestedSessionId?.let { graph.activeSessionId.value = it }
        val language = LanguagePreferences(this).read()
        setContent {
            val chatUiStrings = rememberShellConversationStrings()
            val scope = rememberCoroutineScope()
            val uiPreferences by graph.appPreferences.preferences.collectAsStateWithLifecycle(
                initialValue = null,
            )
            val autoSpeak by graph.voicePreferences.autoSpeak.collectAsStateWithLifecycle(
                initialValue = false,
            )
            val overlayEntryMode by graph.overlayEntryPreferences.mode.collectAsStateWithLifecycle(
                initialValue = null,
            )
            val prefs = uiPreferences
            val isSuperOverlay = requestedSessionId == SuperRuntime.SUPER_THREAD_SESSION_ID ||
                (requestedSessionId == null && prefs?.isSoraActive == true)
            val controller = remember {
                AssistantOverlayController(
                    runtime = graph.host,
                    store = graph.conversationStore,
                    activeSessionId = { graph.activeSessionId.value },
                    homeWorkspaceId = AgentRuntimeHost.HOME_ID,
                    scope = graph.appScope,
                    providers = graph.providerCatalog,
                    attachmentStore = graph.attachmentStore,
                    homeDir = graph.homeDir,
                    configuredProviders = { graph.configuredProviderIds() },
                    defaultModel = { graph.modelConfigStore.read() },
                    onSessionSelected = { sessionId -> graph.activeSessionId.value = sessionId },
                    initialSessionId = { requestedSessionId },
                )
            }
            this.controller = controller
            LaunchedEffect(controller, prefs != null, isSuperOverlay) {
                if (prefs == null) return@LaunchedEffect
                try {
                    graph.processRuntime.start()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Diagnostics.log(this@AssistantOverlayActivity, "overlay: process start failed", error)
                }
                if (!isSuperOverlay) {
                    controller.start()
                }
            }
            val superDir = remember { File(graph.agentDir, "super") }
            val superRouterWorkspace = remember(superDir) { File(superDir, "router/workspace") }
            val superChatViewModel = remember(superDir, superRouterWorkspace, scope) {
                SuperChatViewModel(
                    superRuntime = graph.superRuntime,
                    providers = graph.providerCatalog,
                    configuredProviderIds = graph::configuredProviderIds,
                    attachmentStore = graph.attachmentStore,
                    superDir = superDir,
                    routerWorkspaceDir = superRouterWorkspace,
                    scope = scope,
                    strings = chatUiStrings,
                )
            }
            LaunchedEffect(chatUiStrings) {
                superChatViewModel.updateStrings(chatUiStrings)
            }
            LaunchedEffect(prefs != null, isSuperOverlay) {
                if (prefs != null && isSuperOverlay) {
                    try {
                        graph.superRuntime.ensureStarted()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Diagnostics.log(this@AssistantOverlayActivity, "overlay: super start failed", error)
                    }
                }
            }
            val normalState by controller.state.collectAsStateWithLifecycle()
            val superUiState by superChatViewModel.state.collectAsStateWithLifecycle()
            val superTitle = NotificationCenter.SUPER_DISPLAY_TITLE
            val state = remember(isSuperOverlay, normalState, superUiState, superTitle, superRouterWorkspace) {
                if (!isSuperOverlay) {
                    normalState
                } else {
                    val thread = superUiState.thread
                    val toolName = thread.activeToolText?.takeIf { it.isNotBlank() }
                    val activity = when {
                        !thread.busy -> null
                        toolName != null -> RuntimeActivity.RunningTool(toolName)
                        else -> RuntimeActivity.Thinking
                    }
                    val ws = RuntimeWorkspace(
                        id = SuperRuntime.SUPER_THREAD_SESSION_ID,
                        name = superTitle,
                        cwd = superRouterWorkspace.absolutePath,
                    )
                    val targetSessionId = SuperRuntime.SUPER_THREAD_SESSION_ID
                    val overlayError = when {
                        !thread.ready && thread.error != null -> AssistantOverlayError.StartFailed
                        superUiState.draft.localError == chatUiStrings.maxAttachments ->
                            AssistantOverlayError.AttachmentLimit
                        superUiState.draft.localError == chatUiStrings.attachmentTooLarge ->
                            AssistantOverlayError.AttachmentTooLarge
                        superUiState.draft.localError == chatUiStrings.attachmentFailed ->
                            AssistantOverlayError.AttachmentFailed
                        superUiState.error != null -> AssistantOverlayError.SendFailed
                        else -> null
                    }
                    val superProviders = superChatViewModel.configuredProviders()
                    val threadConfigured = thread.providerId.isNotBlank() &&
                        superProviders.any { it.id == thread.providerId }
                    AssistantOverlayState(
                        conversation = ConversationState(
                            messages = superUiState.messages,
                            loaded = thread.ready,
                            sending = thread.busy,
                            activity = activity,
                        ),
                        sessionId = targetSessionId,
                        sessionTitle = superTitle,
                        conversationCwd = superRouterWorkspace.absolutePath,
                        workspaceId = SuperRuntime.SUPER_THREAD_SESSION_ID,
                        workspaces = listOf(ws),
                        providers = superProviders,
                        modelConfigured = threadConfigured,
                        providerId = if (threadConfigured) thread.providerId else "",
                        modelId = if (threadConfigured) thread.modelId else "",
                        modelLabel = if (threadConfigured) thread.modelLabel else "",
                        models = if (threadConfigured) superUiState.models else emptyList(),
                        thinkingLevel = if (threadConfigured) thread.thinkingLevel else io.github.sadami3066.sora.runtime.ThinkingLevel.OFF,
                        thinkingLevels = if (threadConfigured) superUiState.thinkingLevels else listOf(io.github.sadami3066.sora.runtime.ThinkingLevel.OFF),
                        attachments = superUiState.draft.attachments,
                        importingAttachment = superUiState.draft.importingAttachment,
                        error = overlayError,
                    )
                }
            }
            val pendingQuestions by graph.questionCenter.pending.collectAsStateWithLifecycle()
            val pendingBotQuestions by graph.superRuntime.pendingBotQuestions.collectAsStateWithLifecycle()
            val sessionQuestions = remember(isSuperOverlay, pendingQuestions, pendingBotQuestions, state.sessionId, superUiState) {
                if (!isSuperOverlay) {
                    pendingQuestions.filter { it.sessionId == state.sessionId }
                } else {
                    val superQ = superUiState.thread.pendingQuestion?.copy(
                        sessionId = SuperRuntime.SUPER_THREAD_SESSION_ID,
                    )
                    listOfNotNull(superQ) + pendingBotQuestions
                }
            }
            val context = LocalContext.current
            val missingFileMessage = stringResource(R.string.assistant_attach_missing)
            val shareFailedMessage = stringResource(R.string.present_share_failed)
            val shareTitle = stringResource(R.string.assistant_attach_share)
            var preview by remember { mutableStateOf<AssistantOverlayPreview?>(null) }
            var attachSheetOpen by remember { mutableStateOf(false) }
            var cameraSheetOpen by remember { mutableStateOf(false) }
            val attachmentPickers = rememberAttachmentPickers { uri ->
                if (isSuperOverlay) superChatViewModel.attach(uri) else controller.attach(uri)
            }
            val attachmentRoot = remember(isSuperOverlay, state.conversationCwd, superRouterWorkspace) {
                if (isSuperOverlay) {
                    superRouterWorkspace
                } else {
                    resolveAttachmentRoot(state.conversationCwd, graph.homeDir)
                }
            }

            val openFile: (String) -> Unit = { raw ->
                scope.launch {
                    if (isSuperOverlay) {
                        val resolved = superChatViewModel.resolveFile(raw)
                        if (resolved == null) {
                            Toast.makeText(context, missingFileMessage, Toast.LENGTH_SHORT).show()
                        } else {
                            preview = AssistantOverlayPreview(
                                attachment = resolved.first,
                                file = resolved.second,
                            )
                        }
                    } else {
                        val resolved = graph.attachmentStore.resolve(raw, attachmentRoot)
                        if (resolved == null) {
                            Toast.makeText(context, missingFileMessage, Toast.LENGTH_SHORT).show()
                        } else {
                            preview = AssistantOverlayPreview(
                                attachment = resolved,
                                file = graph.attachmentStore.file(resolved, attachmentRoot),
                            )
                        }
                    }
                }
            }
            val shareFile: (String) -> Unit = { raw ->
                scope.launch {
                    if (isSuperOverlay) {
                        val resolved = superChatViewModel.resolveFile(raw)
                        if (resolved == null) {
                            Toast.makeText(context, missingFileMessage, Toast.LENGTH_SHORT).show()
                        } else {
                            val intent = graph.attachmentStore.shareIntent(resolved.first, resolved.second.parentFile ?: attachmentRoot)
                            if (intent != null) {
                                context.startActivity(shareChooser(context, intent, shareTitle))
                            } else {
                                Toast.makeText(context, shareFailedMessage, Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        val resolved = graph.attachmentStore.resolve(raw, attachmentRoot)
                        if (resolved == null) {
                            Toast.makeText(context, missingFileMessage, Toast.LENGTH_SHORT).show()
                        } else {
                            val intent = graph.attachmentStore.shareIntent(resolved, attachmentRoot)
                            if (intent != null) {
                                context.startActivity(shareChooser(context, intent, shareTitle))
                            } else {
                                Toast.makeText(context, shareFailedMessage, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            HostTheme(controller = graph.themeController) {
                val resolvedEntryMode = overlayEntryMode
                if (prefs != null && resolvedEntryMode != null) {
                    ProvidePluginManager(graph.pluginManager) {
                        ProvideHostFiles(graph.hostFiles) {
                    AssistantOverlayScreen(
                        state = state,
                        pendingQuestions = sessionQuestions,
                        preview = preview,
                        draftStore = draftStore,
                        config = AssistantOverlayConfig(
                            autoSpeak = autoSpeak,
                            entryMode = if (skipEntryBehavior) OverlayEntryMode.NONE else resolvedEntryMode,
                            entryGeneration = entryGeneration,
                            processDetail = prefs.processDetail,
                            chatFontScale = prefs.chatFontScale,
                            language = language,
                            attachmentRoot = attachmentRoot,
                            switcherVisible = !isSuperOverlay,
                        ),
                    actions = AssistantOverlayActions(
                        onDismiss = { finish() },
                        onOpenInApp = ::openInApp,
                        onSend = { text, followUp ->
                            if (isSuperOverlay) {
                                superChatViewModel.sendDirect(text)
                            } else {
                                controller.send(text, followUp)
                            }
                        },
                        onStop = {
                            if (isSuperOverlay) superChatViewModel.stop() else controller.stop()
                        },
                        onRetry = { msgId ->
                            if (isSuperOverlay) superChatViewModel.retryMessage(msgId) else controller.retry(msgId)
                        },
                        onToggleStep = { msgId, stepId ->
                            if (isSuperOverlay) superChatViewModel.toggleStep(stepId) else controller.toggleStep(msgId, stepId)
                        },
                        onAnswerQuestion = { pending, answers ->
                            when {
                                pending.sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID -> {
                                    superChatViewModel.answerSuperQuestion(pending.requestId, answers)
                                }

                                pendingQuestions.any { it.requestId == pending.requestId } -> {
                                    graph.questionCenter.answer(pending.requestId, answers)
                                }

                                else -> {
                                    val dispatch = graph.superRuntime.activeDispatches.value.firstOrNull {
                                        it.pendingQuestion?.requestId == pending.requestId ||
                                            it.botRef == pending.sessionId ||
                                            AgentRuntime.botSessionId(it.botId) == pending.sessionId
                                    }
                                    if (dispatch != null) {
                                        scope.launch {
                                            runCatching {
                                                graph.superRuntime.answerBotQuestion(dispatch.botRef, pending.requestId, answers)
                                            }
                                        }
                                    } else {
                                        graph.questionCenter.answer(pending.requestId, answers)
                                    }
                                }
                            }
                        },
                        onOpenPreview = { attachment ->
                            preview = AssistantOverlayPreview(
                                attachment = attachment,
                                file = graph.attachmentStore.file(attachment, attachmentRoot),
                            )
                        },
                        onPickAttachment = { attachSheetOpen = true },
                        onOpenCamera = { cameraSheetOpen = true },
                        onCaptureScreen = { graph.mainScreenCaptureService.capture() },
                        onAttachUri = { uri ->
                            if (isSuperOverlay) superChatViewModel.attach(uri) else controller.attach(uri)
                        },
                        onRemoveAttachment = { id ->
                            if (isSuperOverlay) superChatViewModel.removeAttachment(id) else controller.removeAttachment(id)
                        },
                        onOpenFile = openFile,
                        onShareFile = shareFile,
                        onOpenMiniapp = { state.sessionId?.let(::openInApp) },
                        onSelectBot = controller::selectBot,
                        onResetBot = controller::resetBot,
                        onRefreshLists = controller::refreshLists,
                        onSelectProvider = { providerId ->
                            if (isSuperOverlay) superChatViewModel.setProvider(providerId) else controller.selectProvider(providerId)
                        },
                        onSelectModel = { modelId ->
                            if (isSuperOverlay) superChatViewModel.setModel(modelId) else controller.selectModel(modelId)
                        },
                        onSelectThinking = { level ->
                            if (isSuperOverlay) superChatViewModel.setThinkingLevel(level) else controller.selectThinking(level)
                        },
                        onManageProviders = ::openProvidersSettings,
                        onClearQueue = controller::clearQueue,
                        onRemoveQueued = controller::removeQueued,
                        onSendQueued = controller::sendQueued,
                        onRetryStart = {
                            if (isSuperOverlay) superChatViewModel.retryLastError() else controller.start()
                        },
                        onDismissPreview = { preview = null },
                        onSharePreview = {
                            scope.launch {
                                preview?.let { current ->
                                    val intent = graph.attachmentStore.shareIntent(current.attachment, current.file.parentFile ?: attachmentRoot)
                                    if (intent != null) {
                                        context.startActivity(shareChooser(context, intent, shareTitle))
                                    } else {
                                        Toast.makeText(context, shareFailedMessage, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        },
                    ),
                )
                if (attachSheetOpen) {
                    AttachmentSourceSheet(
                        onDismiss = { attachSheetOpen = false },
                        onPick = { source ->
                            attachSheetOpen = false
                            when (source) {
                                AttachmentSource.IMAGE -> attachmentPickers.pickImages()
                                AttachmentSource.FILE -> attachmentPickers.pickFiles()
                                AttachmentSource.CAMERA -> cameraSheetOpen = true
                            }
                        },
                    )
                }
                if (cameraSheetOpen) {
                    CameraCaptureSheet(
                        onDismiss = { cameraSheetOpen = false },
                        onCaptured = { uri ->
                            cameraSheetOpen = false
                            if (isSuperOverlay) superChatViewModel.attach(uri) else controller.attach(uri)
                        },
                    )
                }
                }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val sessionId = intent.requestedSessionId()
        skipEntryBehavior = sessionId != null
        entryGeneration += 1
        requestedSessionId = sessionId
        if (sessionId == null) return
        graph.activeSessionId.value = sessionId
        val isSuperTarget = sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID
        if (!isSuperTarget) {
            controller?.openSession(sessionId)
        }
    }

    override fun onStart() {
        super.onStart()
        AppVisibility.activityStarted()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val superSession = requestedSessionId?.takeIf {
            it == SuperRuntime.SUPER_THREAD_SESSION_ID
        }
        val toSave = superSession ?: controller?.state?.value?.sessionId
        toSave?.let { outState.putString(STATE_SESSION_ID, it) }
    }

    override fun onStop() {
        AppVisibility.activityStopped()
        super.onStop()
    }

    override fun onDestroy() {
        controller?.reset()
        controller = null
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun disableWindowTransitions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun openInApp(sessionId: String?) {
        val target = sessionId ?: return
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(NotificationCenter.EXTRA_SESSION_ID, target),
        )
        finish()
    }

    private fun openProvidersSettings() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_ROUTE, AppDestination.Providers.routeKey),
        )
        finish()
    }

    private companion object {
        const val STATE_SESSION_ID = "io.github.sadami3066.sora.extra.STATE_SESSION_ID"
    }
}

private fun Intent.requestedSessionId(): String? =
    getStringExtra(AssistantEntry.EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() }
