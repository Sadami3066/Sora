package io.github.sadami3066.sora.assistant

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.AppLanguage
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.OverlayEntryMode
import io.github.sadami3066.sora.data.ProcessDetail
import io.github.sadami3066.sora.design.DdMotion
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.LocalDdThemeVisualFamily
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.MessageStatus
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.screen.ScreenCaptureResult
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.chat.AttachmentPreviewDialog
import io.github.sadami3066.sora.ui.common.rememberComposerVoice
import io.github.sadami3066.sora.ui.groups.detectMentionTrigger
import io.github.sadami3066.sora.ui.groups.filterMentionOptions
import io.github.sadami3066.sora.ui.groups.insertMentionToken
import io.github.sadami3066.sora.voice.SpeechError
import io.github.sadami3066.sora.voice.TextSpeaker
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.sp



private const val OVERLAY_EXIT_DURATION_MS = 175
private const val OVERLAY_PANEL_EXIT_MS = 160
private const val CAPTURE_HIDE_SETTLE_MS = 32L

internal data class AssistantOverlayConfig(
    val autoSpeak: Boolean = false,
    val entryMode: OverlayEntryMode = OverlayEntryMode.NONE,
    val entryGeneration: Int = 1,
    val processDetail: ProcessDetail = ProcessDetail.DETAILED,
    val chatFontScale: Float = 1f,
    val language: AppLanguage = AppLanguage.CHINESE,
    val attachmentRoot: File = File("/"),
    val switcherVisible: Boolean = true,
)

internal data class AssistantOverlayActions(
    val onDismiss: () -> Unit,
    val onOpenInApp: (String) -> Unit,
    val onSend: (String, Boolean) -> Boolean,
    val onStop: () -> Unit,
    val onRetry: (Long) -> Unit,
    val onToggleStep: (Long, Long) -> Unit,
    val onAnswerQuestion: (PendingQuestion, List<QuestionAnswer>) -> Unit,
    val onOpenPreview: (AttachmentRef) -> Unit,
    val onPickAttachment: () -> Unit,
    val onOpenCamera: () -> Unit,
    val onCaptureScreen: suspend () -> ScreenCaptureResult = { ScreenCaptureResult.PermissionRequired },
    val onAttachUri: (Uri) -> Unit = {},
    val onRemoveAttachment: (String) -> Unit,
    val onOpenFile: (String) -> Unit,
    val onShareFile: (String) -> Unit,
    val onOpenMiniapp: (String) -> Unit,
    val onOpenPluginPage: (String, String) -> Unit = { _, _ -> },
    val onSelectBot: (String) -> Unit,
    val onResetBot: (String) -> Unit,
    val onRefreshLists: () -> Unit,
    val onSelectProvider: (String) -> Unit,
    val onSelectModel: (String) -> Unit,
    val onSelectThinking: (ThinkingLevel) -> Unit,
    val onManageProviders: () -> Unit = {},
    val onClearQueue: () -> List<String>,
    val onRemoveQueued: (QueuedInput) -> Unit,
    val onSendQueued: (QueuedInput) -> Unit,
    val onRetryStart: () -> Unit,
    val onDismissPreview: () -> Unit,
    val onSharePreview: () -> Unit,
)

internal data class AssistantOverlayPreview(
    val attachment: AttachmentRef,
    val file: File,
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AssistantOverlayScreen(
    state: AssistantOverlayState,
    pendingQuestions: List<PendingQuestion>,
    preview: AssistantOverlayPreview?,
    draftStore: OverlayDraftStore,
    config: AssistantOverlayConfig,
    actions: AssistantOverlayActions,
    switcherData: OverlaySwitcherData = OverlaySwitcherData(),
    groupUi: OverlayGroupUiState? = null,
    remoteServices: OverlayRemoteServices? = null,
    groupError: String? = null,
) {
    val colors = soraColors()
    val family = LocalDdThemeVisualFamily.current
    val motionEnabled = LocalDdMotionEnabled.current
    val glowPalette = remember(family, colors) { resolveOverlayGlowPalette(family, colors) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val speaker = remember(context) { TextSpeaker(context) }
    val inputFocus = remember { FocusRequester() }
    var input by remember { mutableStateOf(draftStore.read()) }
    var cursorPos by remember(state.sessionId, groupUi?.group?.id) { mutableIntStateOf(0) }
    var wasSending by remember { mutableStateOf(state.conversation.sending) }
    var entered by remember { mutableStateOf(false) }
    var laidOut by remember { mutableStateOf(false) }
    var slideStarted by remember { mutableStateOf(false) }
    var panelStaggerReady by remember { mutableStateOf(false) }
    var panelSlideDone by remember { mutableStateOf(false) }
    var panelMounted by remember { mutableStateOf(false) }
    var panelLaidOut by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    var composerHeightPx by remember { mutableIntStateOf(0) }
    var switcherOpen by remember { mutableStateOf(false) }
    var voiceSendRequested by remember { mutableStateOf(false) }
    var focusRequest by remember { mutableStateOf(0) }
    var handledEntryGeneration by rememberSaveable { mutableIntStateOf(0) }
    var captureInProgress by remember(config.entryGeneration, config.entryMode) {
        mutableStateOf(
            config.entryMode == OverlayEntryMode.SCREEN_CONTEXT &&
                handledEntryGeneration < config.entryGeneration,
        )
    }
    var captureError by remember { mutableStateOf<ScreenCaptureResult?>(null) }
    var retryCaptureToken by remember { mutableIntStateOf(0) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val messages = state.conversation.messages
    val glowSignal = remember(state, pendingQuestions) { overlayRunSignal(state, pendingQuestions) }
    val glow = rememberOverlayGlow(glowSignal, entryPlayed = false, entryStart = entered)

    val voice = rememberComposerVoice(
        language = config.language,
        onCommit = { text ->
            input = if (input.isBlank()) text else input.trimEnd() + " " + text
            draftStore.save(input)
        },
        onSendRequested = { voiceSendRequested = true },
    )

    fun dismiss() {
        if (dismissing) return
        speaker.stop()
        keyboard?.hide()
        focusManager.clearFocus()
        if (!motionEnabled) {
            dismissing = true
            actions.onDismiss()
        } else {
            dismissing = true
        }
    }

    LaunchedEffect(dismissing, motionEnabled) {
        if (!dismissing || !motionEnabled) return@LaunchedEffect
        delay(OVERLAY_EXIT_DURATION_MS.toLong())
        actions.onDismiss()
    }

    fun submit(raw: String, followUp: Boolean) {
        val text = raw.trim()
        val hasGroupAtt = groupUi?.pendingAttachments?.isNotEmpty() == true
        if (text.isEmpty() && state.attachments.isEmpty() && !hasGroupAtt) return
        speaker.stop()
        voice.clearFailure()
        keyboard?.hide()
        focusManager.clearFocus()
        if (actions.onSend(text, followUp)) {
            input = ""
            cursorPos = 0
            draftStore.clear()
        }
    }

    LaunchedEffect(voiceSendRequested) {
        if (!voiceSendRequested) return@LaunchedEffect
        voiceSendRequested = false
        submit(input, followUp = false)
    }

    DisposableEffect(speaker) {
        onDispose {
            speaker.stop()
            speaker.release()
        }
    }

    LaunchedEffect(state.conversation.sending) {
        if (state.conversation.sending) {
            wasSending = true
            return@LaunchedEffect
        }
        if (!wasSending) return@LaunchedEffect
        wasSending = false
        if (!config.autoSpeak) return@LaunchedEffect
        val answer = messages.lastOrNull()
            ?.takeIf { it.role == AssistantRole.ASSISTANT && it.status == MessageStatus.DONE }
            ?.let(::answerText)
        if (!answer.isNullOrBlank()) speaker.speak(answer, config.language)
    }

    val quote: (Long, String) -> Unit = { _, text ->
        val quoted = text.trim().lineSequence().joinToString("\n") { line -> "> $line" }
        input = if (input.isBlank()) "$quoted\n\n" else "$quoted\n\n$input"
        draftStore.save(input)
        focusRequest++
    }

    LaunchedEffect(focusRequest) {
        if (focusRequest == 0) return@LaunchedEffect
        inputFocus.requestFocus()
        keyboard?.show()
    }

    val openPermissionSettings: () -> Unit = {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ),
        )
    }

    val openAccessibilitySettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    LaunchedEffect(state.attachments.isNotEmpty()) {
        if (state.attachments.isNotEmpty()) {
            captureError = null
        }
    }

    BackHandler {
        if (switcherOpen) switcherOpen = false else dismiss()
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onSizeChanged { if (it.width > 0 && it.height > 0) laidOut = true }
            .testTag("assistant_overlay"),
    ) {
        val imeBottomPx = with(density) { WindowInsets.ime.getBottom(density) }
        val navigationBottomPx = with(density) { WindowInsets.navigationBars.getBottom(density) }
        val statusTopPx = with(density) { WindowInsets.statusBars.getTop(density) }
        var stableNavigationBottomPx by remember { mutableIntStateOf(navigationBottomPx) }
        SideEffect {
            if (windowFocused) {
                stableNavigationBottomPx = navigationBottomPx
            }
        }
        val extraImeTargetPx =
            (maxOf(imeBottomPx, stableNavigationBottomPx) - stableNavigationBottomPx).toFloat()
        val panelTopPx = statusTopPx.toFloat() + with(density) { 8.dp.toPx() }
        val composerBottomPaddingPx =
            stableNavigationBottomPx + with(density) { 8.dp.toPx() }
        val composerTopPx = with(density) { maxHeight.toPx() } -
            composerBottomPaddingPx - composerHeightPx - extraImeTargetPx
        val panelMaxHeight = with(density) {
            (composerTopPx - panelTopPx - 24.dp.toPx()).toDp()
        }.coerceIn(120.dp, (maxHeight * 0.76f).coerceAtLeast(120.dp))
        val panelTarget = groupUi != null || (state.sessionId != null && state.conversation.loaded)
        LaunchedEffect(panelTarget) {
            if (panelTarget) {
                panelMounted = true
                return@LaunchedEffect
            }
            panelLaidOut = false
        }

        val revealed = laidOut && !captureInProgress
        LaunchedEffect(revealed) {
            if (!revealed) {
                entered = false
                slideStarted = false
                return@LaunchedEffect
            }
            entered = true
        }
        LaunchedEffect(entered, panelTarget, panelLaidOut) {
            if (slideStarted || !entered) return@LaunchedEffect
            if (groupUi == null && state.sessionId == null && state.error == null) return@LaunchedEffect
            if (panelTarget && !panelLaidOut) return@LaunchedEffect
            slideStarted = true
        }
        LaunchedEffect(entered) {
            if (!entered) return@LaunchedEffect
            delay(420)
            if (!slideStarted) slideStarted = true
        }
        LaunchedEffect(slideStarted, motionEnabled) {
            if (!slideStarted) {
                panelStaggerReady = false
                return@LaunchedEffect
            }
            if (motionEnabled) delay(DdMotion.STAGGER.toLong())
            panelStaggerReady = true
        }
        val scrimProgress by animateFloatAsState(
            targetValue = if (entered && !dismissing) 1f else 0f,
            animationSpec = when {
                !motionEnabled -> snap()
                dismissing -> tween(OVERLAY_EXIT_DURATION_MS, easing = DdMotion.EaseOut)
                else -> tween(DdMotion.FAST, easing = DdMotion.EaseOut)
            },
            label = "overlay-scrim",
        )
        val composerProgress by animateFloatAsState(
            targetValue = if (slideStarted && !dismissing) 1f else 0f,
            animationSpec = when {
                !motionEnabled -> snap()
                dismissing -> tween(OVERLAY_EXIT_DURATION_MS, easing = DdMotion.EaseOut)
                else -> spring(dampingRatio = 0.88f, stiffness = 460f)
            },
            label = "overlay-composer",
        )
        LaunchedEffect(laidOut, config.entryGeneration, config.entryMode) {
            if (!laidOut || handledEntryGeneration >= config.entryGeneration) return@LaunchedEffect
            if (config.entryMode == OverlayEntryMode.SCREEN_CONTEXT) {
                val wasAlreadyEntered = entered
                captureError = null
                captureInProgress = true
                if (wasAlreadyEntered) {
                    delay(CAPTURE_HIDE_SETTLE_MS)
                }
                val result = actions.onCaptureScreen()
                handledEntryGeneration = config.entryGeneration
                captureInProgress = false
                when (result) {
                    is ScreenCaptureResult.Captured -> actions.onAttachUri(result.uri)
                    else -> captureError = result
                }
            } else {
                handledEntryGeneration = config.entryGeneration
                captureInProgress = false
                when (config.entryMode) {
                    OverlayEntryMode.VOICE -> voice.start()
                    OverlayEntryMode.CAMERA -> actions.onOpenCamera()
                    OverlayEntryMode.NONE -> Unit
                    OverlayEntryMode.SCREEN_CONTEXT -> Unit
                }
            }
        }
        LaunchedEffect(retryCaptureToken) {
            if (retryCaptureToken == 0) return@LaunchedEffect
            captureError = null
            captureInProgress = true
            delay(CAPTURE_HIDE_SETTLE_MS)
            val result = actions.onCaptureScreen()
            captureInProgress = false
            when (result) {
                is ScreenCaptureResult.Captured -> actions.onAttachUri(result.uri)
                else -> captureError = result
            }
        }
        val panelProgress by animateFloatAsState(
            targetValue = if (panelStaggerReady && panelMounted && !dismissing) 1f else 0f,
            animationSpec = when {
                !motionEnabled -> snap()
                dismissing -> tween(OVERLAY_PANEL_EXIT_MS, easing = DdMotion.EaseOut)
                else -> spring(dampingRatio = 0.88f, stiffness = 440f)
            },
            label = "overlay-panel",
        )
        LaunchedEffect(panelStaggerReady) {
            if (!panelStaggerReady) {
                panelSlideDone = false
                return@LaunchedEffect
            }
            snapshotFlow { panelProgress }.first { it >= 0.99f }
            panelSlideDone = true
        }
        LaunchedEffect(panelTarget) {
            if (panelTarget) return@LaunchedEffect
            snapshotFlow { panelProgress }.first { it <= 0.01f }
            panelMounted = false
            panelLaidOut = false
        }

        val scrimMaxAlpha = if (colors.dark) 0.36f else 0.20f
        val composerEnterOffsetPx = with(density) { (if (dismissing) 20.dp else 28.dp).toPx() }
        val panelEnterOffsetPx = with(density) { (if (dismissing) 14.dp else 20.dp).toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .background(glowPalette.scrimTint.copy(alpha = scrimMaxAlpha * scrimProgress))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = ::dismiss,
                ),
        )
        if (entered) {
            OverlayScreenGlow(
                glow = glow,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimProgress },
            )
        }
        if (panelMounted) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        val p = panelProgress.coerceIn(0f, 1f)
                        alpha = p
                        val s = 0.97f + 0.03f * p
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        translationY = -(1f - p) * panelEnterOffsetPx
                    }
                    .padding(
                        top = with(density) { statusTopPx.toDp() } + 8.dp,
                        start = 12.dp,
                        end = 12.dp,
                    ),
            ) {
                AssistantOverlayPanel(
                    state = state,
                    pendingQuestions = pendingQuestions,
                    config = config,
                    actions = actions,
                    onQuote = quote,
                    onOpenInApp = {
                        val targetId = groupUi?.let { "group:${it.group.id}" } ?: state.sessionId
                        targetId?.let(actions.onOpenInApp)
                    },
                    onOpenWorkspaceSwitcher = {
                        switcherOpen = true
                    },
                    maxHeight = panelMaxHeight,
                    snapHeight = !panelSlideDone,
                    modifier = Modifier.fillMaxWidth().onSizeChanged { panelLaidOut = true },
                    activeTarget = switcherData.activeTarget,
                    groupUi = groupUi,
                    remoteServices = remoteServices,
                    onQuoteGroupText = { text ->
                        val quoted = text.trim().lineSequence().joinToString("\n") { line -> "> $line" }
                        input = if (input.isBlank()) "$quoted\n\n" else "$quoted\n\n$input"
                        cursorPos = input.length
                        draftStore.save(input)
                        focusRequest++
                    },
                )
            }
        }
        val entryPending = handledEntryGeneration < config.entryGeneration &&
            config.entryMode != OverlayEntryMode.NONE
        if (entered && !entryPending) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        val p = composerProgress.coerceIn(0f, 1f)
                        alpha = p
                        val s = 0.96f + 0.04f * p
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        translationY = (1f - p) * composerEnterOffsetPx - extraImeTargetPx
                    }
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = with(density) { (stableNavigationBottomPx + 8.dp.toPx()).toDp() })
                    .onSizeChanged { composerHeightPx = it.height },
            ) {
                voice.failure?.let { failure ->
                    OverlayVoiceFailure(
                        failure = failure,
                        showSettings = failure == SpeechError.INSUFFICIENT_PERMISSIONS,
                        onRetry = voice.start,
                        onOpenSettings = openPermissionSettings,
                    )
                }
                captureError?.let { error ->
                    OverlayCaptureError(
                        error = error,
                        onRetry = { retryCaptureToken += 1 },
                        onOpenSettings = openAccessibilitySettings,
                    )
                }
                state.error?.let { error ->
                    OverlaySendError(error = error, onRetry = actions.onRetryStart)
                }
                if (!groupError.isNullOrBlank()) {
                    Text(
                        text = groupError,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = DdType.bodySmall,
                        color = colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val mentionTrigger = remember(input, cursorPos, groupUi?.mentionOptions) {
                    val opts = groupUi?.mentionOptions.orEmpty()
                    if (opts.isEmpty()) null else detectMentionTrigger(input, cursorPos, opts)
                }
                val filteredMentions = remember(mentionTrigger, groupUi?.mentionOptions) {
                    val opts = groupUi?.mentionOptions.orEmpty()
                    if (mentionTrigger == null) emptyList() else filterMentionOptions(opts, mentionTrigger.query)
                }
                val mentionTopSlot: (@Composable () -> Unit)? = if (
                    groupUi != null && filteredMentions.isNotEmpty() && mentionTrigger != null
                ) {
                    {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            filteredMentions.forEach { opt ->
                                DdPressable(
                                    onClick = {
                                        val next = insertMentionToken(input, mentionTrigger, opt)
                                        input = next
                                        cursorPos = (mentionTrigger.startIndex + 1 + opt.insertName.length + 1)
                                            .coerceAtMost(next.length)
                                        draftStore.save(next)
                                    },
                                    shape = DdShapes.Small,
                                    background = colors.surface,
                                    modifier = Modifier.border(0.5.dp, colors.hairline, DdShapes.Small),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        BotAvatar(workspace = opt.workspace, size = 18.dp)
                                        Text(
                                            text = opt.label,
                                            style = DdType.bodySmall.copy(fontSize = 12.5.sp),
                                            color = colors.ink,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    null
                }
                AssistantOverlayComposer(
                    state = state,
                    config = config,
                    value = input,
                    onValueChange = { next ->
                        input = next
                        draftStore.save(next)
                        voice.clearFailure()
                    },
                    voice = voice,
                    onSubmit = { followUp -> submit(input, followUp) },
                    actions = actions,
                    glow = glow,
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = inputFocus,
                    groupUi = groupUi,
                    topSlot = mentionTopSlot,
                    onCursorChange = { cursorPos = it },
                )
            }
        }
        AssistantOverlaySwitcher(
            state = state,
            actions = actions,
            visible = switcherOpen && config.switcherVisible,
            width = minOf(272.dp, maxWidth * 0.76f),
            onClose = { switcherOpen = false },
            switcherData = switcherData,
        )
        if (preview != null) {
            AttachmentPreviewDialog(
                attachment = preview.attachment,
                file = preview.file,
                onDismiss = actions.onDismissPreview,
                onShare = actions.onSharePreview,
            )
        }
    }
}

@Composable
private fun OverlayVoiceFailure(
    failure: SpeechError,
    showSettings: Boolean,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = soraColors()
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .shadow(10.dp, shape, clip = false, ambientColor = colors.ink, spotColor = colors.ink)
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.96f))
            .border(1.dp, colors.hairline.copy(alpha = 0.7f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = voiceErrorMessage(failure),
            modifier = Modifier.testTag("assistant_overlay_voice_error"),
            style = DdType.bodySmall,
            color = colors.danger,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        RowActions(
            retryText = stringResource(R.string.assistant_overlay_retry),
            onRetry = onRetry,
            showSettings = showSettings,
            onOpenSettings = onOpenSettings,
        )
    }
}

@Composable
private fun OverlaySendError(
    error: AssistantOverlayError,
    onRetry: () -> Unit,
) {
    val colors = soraColors()
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .shadow(10.dp, shape, clip = false, ambientColor = colors.ink, spotColor = colors.ink)
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.96f))
            .border(1.dp, colors.hairline.copy(alpha = 0.7f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = stringResource(
                when (error) {
                    AssistantOverlayError.StartFailed -> R.string.assistant_overlay_error_start
                    AssistantOverlayError.SendFailed -> R.string.assistant_overlay_error_send
                    AssistantOverlayError.SwitchFailed -> R.string.assistant_overlay_error_switch
                    AssistantOverlayError.AttachmentFailed -> R.string.chat_error_attachment_failed
                    AssistantOverlayError.AttachmentLimit -> R.string.chat_error_max_attachments
                    AssistantOverlayError.AttachmentTooLarge -> R.string.chat_error_attachment_too_large
                },
            ),
            modifier = Modifier.testTag("assistant_overlay_error"),
            style = DdType.bodySmall,
            color = colors.danger,
        )
        if (error == AssistantOverlayError.SendFailed || error == AssistantOverlayError.StartFailed) {
            RowActions(
                retryText = stringResource(R.string.assistant_overlay_retry),
                onRetry = onRetry,
                showSettings = false,
                onOpenSettings = {},
            )
        }
    }
}

@Composable
private fun OverlayCaptureError(
    error: ScreenCaptureResult,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = soraColors()
    val shape = RoundedCornerShape(18.dp)
    val message = stringResource(
        when (error) {
            ScreenCaptureResult.PermissionRequired -> R.string.assistant_overlay_error_capture_permission
            ScreenCaptureResult.SecureScreen -> R.string.assistant_overlay_error_capture_secure
            ScreenCaptureResult.RateLimited -> R.string.assistant_overlay_error_capture_rate_limited
            else -> R.string.assistant_overlay_error_capture_failed
        },
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .shadow(10.dp, shape, clip = false, ambientColor = colors.ink, spotColor = colors.ink)
            .clip(shape)
            .background(colors.surface.copy(alpha = 0.96f))
            .border(1.dp, colors.hairline.copy(alpha = 0.7f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = message,
            modifier = Modifier.testTag("assistant_overlay_capture_error"),
            style = DdType.bodySmall,
            color = colors.danger,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        RowActions(
            retryText = stringResource(R.string.assistant_overlay_retry),
            onRetry = onRetry,
            showSettings = error == ScreenCaptureResult.PermissionRequired,
            onOpenSettings = onOpenSettings,
        )
    }
}

@Composable
private fun RowActions(
    retryText: String,
    onRetry: () -> Unit,
    showSettings: Boolean,
    onOpenSettings: () -> Unit,
) {
    androidx.compose.foundation.layout.Row {
        DdTextAction(
            text = retryText,
            onClick = onRetry,
            modifier = Modifier.testTag("assistant_overlay_retry"),
        )
        if (showSettings) {
            Spacer(Modifier.width(2.dp))
            DdTextAction(
                text = stringResource(R.string.assistant_overlay_open_settings),
                onClick = onOpenSettings,
                modifier = Modifier.testTag("assistant_overlay_open_settings"),
            )
        }
    }
}

private fun answerText(message: io.github.sadami3066.sora.runtime.AssistantMessage): String =
    message.steps
        .filterIsInstance<io.github.sadami3066.sora.runtime.AssistantStep.Text>()
        .map { it.text.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n")
        .ifBlank { message.text.trim() }

@Composable
private fun voiceErrorMessage(error: SpeechError): String = when (error) {
    SpeechError.INSUFFICIENT_PERMISSIONS -> stringResource(R.string.assistant_overlay_error_mic)
    SpeechError.UNAVAILABLE,
    SpeechError.CANNOT_CHECK_SUPPORT,
    SpeechError.CANNOT_LISTEN_TO_DOWNLOAD,
    -> stringResource(R.string.assistant_overlay_voice_unavailable)

    SpeechError.NO_MATCH -> stringResource(R.string.voice_error_no_match)
    SpeechError.SPEECH_TIMEOUT -> stringResource(R.string.voice_error_timeout)
    SpeechError.NETWORK, SpeechError.NETWORK_TIMEOUT -> stringResource(R.string.voice_error_network)
    SpeechError.RECOGNIZER_BUSY -> stringResource(R.string.voice_error_busy)
    SpeechError.LANGUAGE_NOT_SUPPORTED,
    SpeechError.LANGUAGE_UNAVAILABLE,
    -> stringResource(R.string.voice_error_language)

    else -> stringResource(R.string.voice_error_generic)
}
