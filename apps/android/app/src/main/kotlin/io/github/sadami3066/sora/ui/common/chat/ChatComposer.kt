package io.github.sadami3066.sora.ui.common.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.AppLanguage
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdMotion
import io.github.sadami3066.sora.design.DdNoticeBar
import io.github.sadami3066.sora.design.DdNoticeTone
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.ModelOption
import io.github.sadami3066.sora.runtime.ProviderSummary
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.ui.common.ComposerVoice
import io.github.sadami3066.sora.ui.common.VoiceRecordingBar
import io.github.sadami3066.sora.ui.common.VoiceTranscriptPreview
import io.github.sadami3066.sora.ui.common.rememberComposerVoice
import io.github.sadami3066.sora.ui.common.voiceFailureText
import io.github.sadami3066.sora.ui.navigation.PluginComposerActionRow
import java.io.File



private enum class ComposerSurface { Collapsed, Expanded, Recording }

data class ChatComposerState(
    val value: String,
    val ready: Boolean,
    val sending: Boolean,
    val configured: Boolean,
    val modelLabel: String,
    val modelId: String,
    val models: List<ModelOption>,
    val providerId: String,
    val providers: List<ProviderSummary>,
    val thinkingLevel: ThinkingLevel,
    val thinkingLevels: List<ThinkingLevel>,
    val quote: QuotedMessage?,
    val attachments: List<AttachmentRef>,
    val attachmentRoot: File,
    val queuedInputs: List<QueuedInput>,
    val importingAttachment: Boolean,
    val modelsOpen: Boolean,
    val inputEnabled: Boolean = true,
    val modelControlsVisible: Boolean = true,
    val manageProvidersVisible: Boolean = true,
    val modelsLoading: Boolean = false,
    val blockedReason: String? = null,
    val placeholderOverride: String? = null,
    val sendWhileRunningQueueDefault: Boolean = false,
    val slashHighlightEnabled: Boolean = true,
)

data class ChatComposerActions(
    val onValueChange: (String) -> Unit,
    val onSend: () -> Unit,
    val onStop: () -> Unit,
    val onModelChange: (String) -> Unit,
    val onProviderChange: (String) -> Unit,
    val onThinkingLevelChange: (ThinkingLevel) -> Unit,
    val onClearQuote: () -> Unit,
    val onPickAttachment: () -> Unit,
    val onRemoveAttachment: (String) -> Unit,
    val onOpenAttachment: (AttachmentRef) -> Unit,
    val onManageProviders: () -> Unit,
    val onRemoveQueued: (QueuedInput) -> Unit,
    val onSendQueued: (QueuedInput) -> Unit,
    val onModelsOpenChange: (Boolean) -> Unit,
    val onOpenPluginPage: (String, String) -> Unit,
    val onSendFollowUp: (() -> Unit)? = null,
    val onCursorChange: ((Int) -> Unit)? = null,
)

@Composable
internal fun ChatComposer(
    state: ChatComposerState,
    actions: ChatComposerActions,
    voiceLanguage: AppLanguage = AppLanguage.SYSTEM,
    modifier: Modifier = Modifier,
    topSlot: (@Composable () -> Unit)? = null,
    externalFocusRequester: FocusRequester? = null,
    externalVoice: ComposerVoice? = null,
    outerPadding: PaddingValues = PaddingValues(horizontal = DdSpacing.Md, vertical = DdSpacing.Xs),
    cardContainer: (@Composable (RoundedCornerShape, Boolean, Boolean, @Composable ColumnScope.() -> Unit) -> Unit)? = null,
) {
    val colors = soraColors()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = externalFocusRequester ?: remember { FocusRequester() }
    val value = state.value
    val label = state.modelLabel.ifBlank {
        if (state.modelsLoading) {
            stringResource(R.string.assistant_loading)
        } else {
            stringResource(R.string.assistant_model_unconfigured)
        }
    }
    val placeholder = when {
        !state.configured -> stringResource(R.string.assistant_configure_input)
        !state.placeholderOverride.isNullOrBlank() -> state.placeholderOverride
        else -> stringResource(R.string.assistant_hint)
    }
    val canSend = state.inputEnabled && state.ready && state.configured &&
        (value.isNotBlank() || state.attachments.isNotEmpty()) && !state.importingAttachment
    val stops = state.sending && !canSend
    val sendDescription = when {
        stops -> stringResource(R.string.assistant_stop)
        state.sending && state.sendWhileRunningQueueDefault -> stringResource(R.string.assistant_send_queue)
        state.sending -> stringResource(R.string.assistant_send_steer)
        else -> stringResource(R.string.assistant_send)
    }
    var focused by remember { mutableStateOf(false) }
    var pendingExpand by remember { mutableStateOf(false) }
    var committedVoice by remember { mutableStateOf("") }

    val internalVoice = rememberComposerVoice(
        language = voiceLanguage,
        onCommit = { text ->
            val next = if (value.isBlank()) text else value.trimEnd() + " " + text
            committedVoice = next
            actions.onValueChange(next)
        },
        onSendRequested = {
            val next = committedVoice.ifBlank { value }
            if (next.isNotBlank()) {
                actions.onValueChange(next)
                actions.onSend()
            }
        },
    )
    val voice = externalVoice ?: internalVoice
    val recording = voice.listening || voice.stopping
    val expanded = pendingExpand ||
        focused ||
        value.isNotBlank() ||
        state.quote != null ||
        state.attachments.isNotEmpty() ||
        state.importingAttachment ||
        state.sending ||
        voice.failure != null
    val surface = when {
        recording -> ComposerSurface.Recording
        expanded -> ComposerSurface.Expanded
        else -> ComposerSurface.Collapsed
    }
    val startVoice: () -> Unit = {
        committedVoice = ""
        voice.start()
    }
    val onInputFocusChanged: (Boolean) -> Unit = { isFocused ->
        focused = isFocused
        if (isFocused) pendingExpand = false
    }

    LaunchedEffect(state.quote) {
        if (state.quote != null) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }

    LaunchedEffect(pendingExpand) {
        if (!pendingExpand) return@LaunchedEffect
        focusRequester.requestFocus()
        keyboard?.show()
        if (focused) pendingExpand = false
    }

    LaunchedEffect(recording) {
        if (recording) {
            focused = false
            keyboard?.hide()
        }
    }

    val motionEnabled = LocalDdMotionEnabled.current
    val collapsedInset =
        ComposerMetrics.CollapsedHorizontalPadding - ComposerMetrics.ExpandedHorizontalPadding
    val horizontalInset by animateDpAsState(
        targetValue = if (surface == ComposerSurface.Collapsed) collapsedInset else 0.dp,
        animationSpec = if (motionEnabled) tween(durationMillis = DdMotion.BASE, easing = DdMotion.EaseOut) else snap(),
        label = "composer-inset",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (surface == ComposerSurface.Collapsed) {
            ComposerMetrics.CollapsedShapeRadius
        } else {
            ComposerMetrics.ShapeRadius
        },
        animationSpec = if (motionEnabled) tween(durationMillis = DdMotion.BASE, easing = DdMotion.EaseOut) else snap(),
        label = "composer-corner",
    )
    val shape = RoundedCornerShape(cornerRadius)

    Column(modifier.fillMaxWidth().padding(outerPadding)) {
        val blockedReason = state.blockedReason
        if (blockedReason != null) {
            DdNoticeBar(
                text = blockedReason,
                modifier = Modifier.fillMaxWidth().padding(bottom = DdSpacing.Xs),
                tone = DdNoticeTone.WARNING,
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 780.dp)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalInset),
            ) {
                topSlot?.invoke()
                VoiceTranscriptPreview(
                    buffer = voice.buffer,
                    partial = voice.partial,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                AnimatedContent(
                    targetState = surface,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = {
                        val fadeInSpec = if (motionEnabled) {
                            tween<Float>(durationMillis = DdMotion.FAST, easing = DdMotion.EaseOut)
                        } else {
                            snap()
                        }
                        val fadeOutSpec = if (motionEnabled) {
                            tween<Float>(durationMillis = 110, easing = DdMotion.EaseOut)
                        } else {
                            snap()
                        }
                        (fadeIn(fadeInSpec) togetherWith fadeOut(fadeOutSpec))
                            .using(
                                SizeTransform(
                                    clip = false,
                                    sizeAnimationSpec = { _, _ ->
                                        if (motionEnabled) {
                                            tween(durationMillis = 180, easing = DdMotion.EaseOut)
                                        } else {
                                            snap()
                                        }
                                    },
                                ),
                            )
                    },
                    label = "composer-surface",
                ) { current ->
                when (current) {
                    ComposerSurface.Recording -> VoiceRecordingBar(
                        volume = voice.volume,
                        stopping = voice.stopping,
                        canSend = voice.buffer.isNotBlank() || value.isNotBlank() || state.attachments.isNotEmpty(),
                        onCancel = voice.cancel,
                        onStop = voice.stop,
                        onSend = voice.send,
                    )

                    ComposerSurface.Expanded -> if (cardContainer != null) {
                        cardContainer(shape, focused, state.sending) {
                            ChatComposerExpandedContent(
                                state = state,
                                actions = actions,
                                voice = voice,
                                label = label,
                                placeholder = placeholder,
                                canSend = canSend,
                                stops = stops,
                                sendDescription = sendDescription,
                                focusRequester = focusRequester,
                                onStartVoice = startVoice,
                                onInputFocusChanged = onInputFocusChanged,
                            )
                        }
                    } else {
                        ComposerCard(
                            shape = shape,
                            focused = focused,
                            sending = state.sending,
                        ) {
                            ChatComposerExpandedContent(
                                state = state,
                                actions = actions,
                                voice = voice,
                                label = label,
                                placeholder = placeholder,
                                canSend = canSend,
                                stops = stops,
                                sendDescription = sendDescription,
                                focusRequester = focusRequester,
                                onStartVoice = startVoice,
                                onInputFocusChanged = onInputFocusChanged,
                            )
                        }
                    }

                    ComposerSurface.Collapsed -> if (cardContainer != null) {
                        cardContainer(shape, false, state.sending) {
                            ChatComposerCollapsedContent(
                                placeholder = placeholder,
                                canSend = canSend,
                                inputEnabled = state.inputEnabled,
                                sendDescription = sendDescription,
                                onExpand = {
                                    if (state.configured || state.providers.isNotEmpty()) {
                                        pendingExpand = true
                                    } else {
                                        actions.onManageProviders()
                                    }
                                },
                                onPickAttachment = actions.onPickAttachment,
                                onStartVoice = startVoice,
                                onSend = actions.onSend,
                            )
                        }
                    } else {
                        ComposerCard(shape, sending = state.sending) {
                            ChatComposerCollapsedContent(
                                placeholder = placeholder,
                                canSend = canSend,
                                inputEnabled = state.inputEnabled,
                                sendDescription = sendDescription,
                                onExpand = {
                                    if (state.configured || state.providers.isNotEmpty()) {
                                        pendingExpand = true
                                    } else {
                                        actions.onManageProviders()
                                    }
                                },
                                onPickAttachment = actions.onPickAttachment,
                                onStartVoice = startVoice,
                                onSend = actions.onSend,
                            )
                        }
                    }
                }
                }
            }
        }
        if (state.providers.isEmpty() && state.modelControlsVisible && state.manageProvidersVisible) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxWidth()
                        .padding(top = DdSpacing.Sm, start = 6.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.assistant_configure_hint),
                        modifier = Modifier.weight(1f),
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                    )
                    Spacer(Modifier.width(DdSpacing.Sm))
                    DdTextAction(
                        text = stringResource(R.string.assistant_open_settings),
                        onClick = actions.onManageProviders,
                    )
                }
            }
        }
    }

    if (state.modelsOpen && state.modelControlsVisible) {
        ModelPickerSheet(
            providerId = state.providerId,
            modelId = state.modelId,
            configured = state.configured,
            providers = state.providers,
            models = state.models,
            thinkingLevel = state.thinkingLevel,
            thinkingLevels = state.thinkingLevels,
            onDismiss = { actions.onModelsOpenChange(false) },
            onProviderChange = actions.onProviderChange,
            onModelChange = actions.onModelChange,
            onThinkingLevelChange = actions.onThinkingLevelChange,
            onManageProviders = actions.onManageProviders,
            manageProvidersVisible = state.manageProvidersVisible,
            loading = state.modelsLoading,
        )
    }
}

@Composable
private fun ComposerCard(
    shape: RoundedCornerShape,
    focused: Boolean = false,
    sending: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val elevation by animateDpAsState(
        targetValue = if (focused) 15.dp else 10.dp,
        animationSpec = if (motionEnabled) tween(durationMillis = DdMotion.BASE, easing = DdMotion.EaseOut) else snap(),
        label = "composer-elevation",
    )
    val spotAlpha by animateFloatAsState(
        targetValue = if (focused) 0.34f else 0.24f,
        animationSpec = if (motionEnabled) tween(durationMillis = DdMotion.BASE, easing = DdMotion.EaseOut) else snap(),
        label = "composer-spot",
    )
    val pulseAlphaState: State<Float> = if (sending && motionEnabled) {
        val pulse = rememberInfiniteTransition(label = "composer-running-pulse")
        pulse.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.62f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = DdMotion.EaseInOut),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "composer-running-alpha",
        )
    } else {
        remember { mutableFloatStateOf(0.45f) }
    }
    val borderColor by animateColorAsState(
        targetValue = if (focused) colors.inkTertiary.copy(alpha = 0.45f) else colors.hairline,
        animationSpec = if (motionEnabled) tween(durationMillis = DdMotion.BASE, easing = DdMotion.EaseOut) else snap(),
        label = "composer-border",
    )
    val signalColor = colors.signal
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = elevation,
                shape = shape,
                clip = false,
                ambientColor = colors.composerShadow,
                spotColor = colors.composerShadow.copy(alpha = spotAlpha),
            )
            .clip(shape)
            .background(colors.composer)
            .border(1.dp, borderColor, shape)
            .drawWithContent {
                drawContent()
                if (sending) {
                    val strokePx = 1.dp.toPx()
                    val half = strokePx / 2f
                    val radiusPx = shape.topStart.toPx(size, this)
                    drawRoundRect(
                        color = signalColor.copy(alpha = pulseAlphaState.value),
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx),
                    )
                }
            },
        content = content,
    )
}

@Composable
private fun ChatComposerCollapsedContent(
    placeholder: String,
    canSend: Boolean,
    inputEnabled: Boolean,
    sendDescription: String,
    onExpand: () -> Unit,
    onPickAttachment: () -> Unit,
    onStartVoice: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = soraColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(ComposerMetrics.CollapsedHeight)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onExpand,
            )
            .padding(start = DdSpacing.Sm, end = DdSpacing.Sm)
            .testTag("assistant_collapsed"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (inputEnabled) {
            DdIconButton(
                icon = DdIcons.Plus,
                onClick = onPickAttachment,
                contentDescription = stringResource(R.string.assistant_attach_add),
                modifier = Modifier.testTag("assistant_attach"),
                size = 44.dp,
                iconSize = 18.dp,
                tint = colors.inkTertiary,
            )
        }
        Text(
            text = placeholder,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = DdSpacing.Sm)
                .testTag("assistant_collapsed_hint"),
            style = DdType.body,
            color = colors.inkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (inputEnabled) {
            ComposerMicButton(onClick = onStartVoice)
            Spacer(Modifier.width(6.dp))
        }
        ComposerSendButton(
            canSend = canSend,
            contentDescription = sendDescription,
            onClick = onSend,
        )
    }
}

@Composable
private fun ChatComposerExpandedContent(
    state: ChatComposerState,
    actions: ChatComposerActions,
    voice: ComposerVoice,
    label: String,
    placeholder: String,
    canSend: Boolean,
    stops: Boolean,
    sendDescription: String,
    focusRequester: FocusRequester,
    onStartVoice: () -> Unit,
    onInputFocusChanged: (Boolean) -> Unit,
) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val quote = state.quote
    var lastQuote by remember { mutableStateOf<QuotedMessage?>(null) }

    LaunchedEffect(quote) {
        if (quote != null) lastQuote = quote
    }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = DdSpacing.Lg, end = DdSpacing.Lg, top = DdSpacing.Md, bottom = DdSpacing.Xxs),
    ) {
        Column {
            if (state.importingAttachment) {
                Text(
                    text = stringResource(R.string.assistant_importing_image),
                    modifier = Modifier.padding(bottom = DdSpacing.Sm).testTag("assistant_importing"),
                    style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.inkTertiary,
                )
            }
            AnimatedVisibility(
                visible = quote != null,
                enter = if (motionEnabled) {
                    fadeIn(tween(DdMotion.FAST)) +
                        expandVertically(
                            animationSpec = tween(DdMotion.BASE, easing = DdMotion.EaseOut),
                            expandFrom = Alignment.Top,
                        )
                } else {
                    fadeIn(snap())
                },
                exit = if (motionEnabled) {
                    fadeOut(tween(DdMotion.FAST)) +
                        shrinkVertically(
                            animationSpec = tween(DdMotion.BASE, easing = DdMotion.EaseOut),
                            shrinkTowards = Alignment.Top,
                        )
                } else {
                    fadeOut(snap())
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = DdSpacing.Md)
                        .testTag("assistant_quote_preview"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.weight(1f).height(IntrinsicSize.Min)) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(1.dp))
                                .background(colors.hairline),
                        )
                        Text(
                            text = (quote ?: lastQuote)?.text.orEmpty(),
                            modifier = Modifier.padding(start = 10.dp),
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DdIconButton(
                        icon = DdIcons.Close,
                        onClick = actions.onClearQuote,
                        contentDescription = stringResource(R.string.assistant_quote_remove),
                        modifier = Modifier.testTag("assistant_quote_clear"),
                        size = 44.dp,
                        iconSize = 14.dp,
                        tint = colors.inkTertiary,
                    )
                }
            }
            if (state.attachments.isNotEmpty()) {
                AttachmentChips(
                    attachments = state.attachments,
                    root = state.attachmentRoot,
                    onRemove = actions.onRemoveAttachment,
                    onOpen = actions.onOpenAttachment,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            ChatInputField(
                value = state.value,
                onValueChange = { next ->
                    voice.clearFailure()
                    actions.onValueChange(next)
                },
                placeholder = placeholder,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onInputFocusChanged(it.isFocused) },
                enabled = state.configured && state.inputEnabled,
                maxLines = 8,
                visualTransformation = if (state.slashHighlightEnabled) SlashCommandColor(colors.accent) else VisualTransformation.None,
                onCursorChange = actions.onCursorChange,
                focusRequester = focusRequester,
                testTag = "assistant_input",
            )
            val failure = voice.failure
            AnimatedVisibility(
                visible = failure != null,
                enter = if (motionEnabled) {
                    fadeIn(tween(DdMotion.FAST)) +
                        expandVertically(
                            animationSpec = tween(DdMotion.BASE, easing = DdMotion.EaseOut),
                            expandFrom = Alignment.Top,
                        )
                } else {
                    fadeIn(snap())
                },
                exit = if (motionEnabled) {
                    fadeOut(tween(DdMotion.FAST)) +
                        shrinkVertically(
                            animationSpec = tween(DdMotion.BASE, easing = DdMotion.EaseOut),
                            shrinkTowards = Alignment.Top,
                        )
                } else {
                    fadeOut(snap())
                },
            ) {
                if (failure != null) {
                    Text(
                        text = voiceFailureText(failure),
                        modifier = Modifier
                            .padding(top = DdSpacing.Xxs, bottom = DdSpacing.Xxs)
                            .testTag("assistant_voice_status"),
                        style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.danger,
                    )
                }
            }
        }
    }
    PluginComposerActionRow(
        onOpenPluginPage = actions.onOpenPluginPage,
        modifier = Modifier.padding(start = DdSpacing.Sm, end = DdSpacing.Sm, bottom = DdSpacing.Xxs),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = DdSpacing.Sm, end = DdSpacing.Sm, bottom = DdSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.inputEnabled) {
            DdIconButton(
                icon = DdIcons.Plus,
                onClick = actions.onPickAttachment,
                contentDescription = stringResource(R.string.assistant_attach_add),
                modifier = Modifier.testTag("assistant_attach"),
                size = 44.dp,
                iconSize = 18.dp,
                tint = colors.inkTertiary,
            )
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (state.modelControlsVisible) {
                val thinkingBadge = if (
                    state.thinkingLevel != ThinkingLevel.OFF &&
                    state.thinkingLevels.any { it != ThinkingLevel.OFF }
                ) {
                    thinkingLabel(state.thinkingLevel)
                } else {
                    null
                }
                ComposerChip(
                    text = label,
                    onClick = {
                        if (state.configured || state.providers.isNotEmpty()) {
                            actions.onModelsOpenChange(true)
                        } else {
                            actions.onManageProviders()
                        }
                    },
                    contentDescription = stringResource(R.string.assistant_model_chip, label),
                    testTag = "assistant_model",
                    maxWidth = 172.dp,
                    thinking = thinkingBadge,
                )
            }
        }
        if (state.sending && canSend && actions.onSendFollowUp != null) {
            val secondaryLabel = if (state.sendWhileRunningQueueDefault) {
                stringResource(R.string.assistant_send_steer)
            } else {
                stringResource(R.string.assistant_send_queue)
            }
            DdPressable(
                onClick = actions.onSendFollowUp,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("assistant_send_queue"),
                shape = DdShapes.Small,
                contentDescription = secondaryLabel,
            ) {
                Text(
                    text = secondaryLabel,
                    modifier = Modifier.padding(horizontal = DdSpacing.Sm),
                    style = DdType.chip,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.width(4.dp))
        } else if (state.inputEnabled) {
            ComposerMicButton(onClick = onStartVoice)
            Spacer(Modifier.width(6.dp))
        } else {
            Spacer(Modifier.width(6.dp))
        }
        ComposerSendButton(
            canSend = canSend,
            contentDescription = sendDescription,
            onClick = actions.onSend,
            stops = stops,
            onStop = actions.onStop,
        )
    }
}

@Composable
private fun ComposerMicButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = modifier.size(ComposerMetrics.ActionButtonSize).testTag("assistant_voice"),
        contentDescription = stringResource(R.string.voice_open),
    ) {
        DdIcon(
            icon = DdIcons.Mic,
            tint = colors.inkSecondary,
            size = ComposerMetrics.ActionIconSize,
        )
    }
}

@Composable
private fun StopSquare(
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = soraColors().danger,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(3.dp))
            .background(color),
    )
}

@Composable
private fun ComposerSendButton(
    canSend: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stops: Boolean = false,
    onStop: () -> Unit = {},
) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val enabled = canSend || stops
    DdPressable(
        onClick = { if (stops) onStop() else onClick() },
        interactionSource = remember { MutableInteractionSource() },
        modifier = modifier.size(ComposerMetrics.ActionButtonSize).testTag("assistant_send"),
        shape = CircleShape,
        background = when {
            stops -> colors.accent
            canSend -> colors.accent
            else -> colors.wash
        },
        enabled = enabled,
        hapticFeedbackType = HapticFeedbackType.Confirm,
        contentDescription = contentDescription,
    ) {
        AnimatedContent(
            targetState = stops,
            transitionSpec = {
                if (motionEnabled) {
                    fadeIn(tween(DdMotion.FAST)) togetherWith fadeOut(tween(DdMotion.FAST))
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
            },
            label = "composer-primary-icon",
        ) { stopping ->
            if (stopping) {
                StopSquare(size = 12.dp, color = colors.onAccent)
            } else {
                DdIcon(
                    icon = DdIcons.ArrowUp,
                    tint = if (canSend) colors.onAccent else colors.inkTertiary,
                    size = ComposerMetrics.ActionIconSize,
                )
            }
        }
    }
}

@Composable
internal fun QueuedInputBuffer(
    queuedInputs: List<QueuedInput>,
    onRemove: (QueuedInput) -> Unit,
    onSend: (QueuedInput) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        queuedInputs.forEach { input ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("assistant_queue_item")
                    .clip(DdShapes.Medium)
                    .background(colors.wash)
                    .padding(start = 10.dp, end = DdSpacing.Xs, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = input.text.trim(),
                    modifier = Modifier.weight(1f).padding(end = DdSpacing.Xs),
                    style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                DdIconButton(
                    icon = DdIcons.Close,
                    onClick = { onRemove(input) },
                    contentDescription = stringResource(R.string.assistant_ux_queue_remove),
                    modifier = Modifier.testTag("assistant_queue_remove"),
                    size = 44.dp,
                    iconSize = 14.dp,
                    tint = colors.inkTertiary,
                )
                DdIconButton(
                    icon = DdIcons.ArrowUp,
                    onClick = { onSend(input) },
                    contentDescription = stringResource(R.string.assistant_ux_queue_send),
                    modifier = Modifier.testTag("assistant_queue_send"),
                    size = 44.dp,
                    iconSize = 14.dp,
                    tint = colors.accent,
                )
            }
        }
    }
}

@Composable
internal fun ComposerChip(
    text: String,
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    maxWidth: Dp,
    thinking: String? = null,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp).testTag(testTag),
        shape = DdShapes.Small,
        contentDescription = contentDescription,
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = DdSpacing.Sm)
                .widthIn(max = maxWidth),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = text,
                modifier = Modifier.weight(1f, fill = false),
                style = DdType.chip,
                color = colors.inkSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (!thinking.isNullOrBlank()) {
                Text(
                    text = "· $thinking",
                    style = DdType.chip,
                    color = colors.accent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            DdIcon(icon = DdIcons.ChevronDown, tint = colors.inkTertiary, size = 12.dp)
        }
    }
}

@Composable
internal fun thinkingLabel(level: ThinkingLevel): String = stringResource(
    when (level) {
        ThinkingLevel.OFF -> R.string.assistant_thinking_off
        ThinkingLevel.LOW -> R.string.assistant_thinking_low
        ThinkingLevel.MEDIUM -> R.string.assistant_thinking_medium
        ThinkingLevel.HIGH -> R.string.assistant_thinking_high
        ThinkingLevel.XHIGH -> R.string.assistant_thinking_xhigh
        ThinkingLevel.MAX -> R.string.assistant_thinking_max
    },
)

private class SlashCommandColor(private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val match = SLASH_COMMAND.find(text.text) ?: return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(color = color), match.range.first, match.range.last + 1)
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    private companion object {
        val SLASH_COMMAND = Regex("^/[A-Za-z0-9:_-]+")
    }
}
