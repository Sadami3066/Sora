package io.github.sadami3066.sora.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.relay.RelayLiveState
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.LocalDdThemeVisualFamily
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.ui.common.BotAvatarWithDeviceBadge
import io.github.sadami3066.sora.ui.common.PiBrandMark
import io.github.sadami3066.sora.ui.common.chat.ChatScrollFollowEffect
import io.github.sadami3066.sora.ui.common.chat.ChatTurn
import io.github.sadami3066.sora.ui.common.chat.ScrollFollowPolicy
import io.github.sadami3066.sora.ui.common.chat.presentedCardLookup
import io.github.sadami3066.sora.ui.common.chat.rememberChatScrollController
import io.github.sadami3066.sora.ui.common.chat.AskQuestionCard
import io.github.sadami3066.sora.ui.common.GroupAvatar
import io.github.sadami3066.sora.ui.groups.GroupFeedMessageItem
import io.github.sadami3066.sora.ui.navigation.rememberRemotePresentContext
import kotlinx.coroutines.delay



@Composable
internal fun AssistantOverlayPanel(
    state: AssistantOverlayState,
    pendingQuestions: List<PendingQuestion>,
    config: AssistantOverlayConfig,
    actions: AssistantOverlayActions,
    onQuote: (Long, String) -> Unit,
    onOpenInApp: () -> Unit,
    onOpenWorkspaceSwitcher: () -> Unit,
    maxHeight: Dp,
    snapHeight: Boolean = false,
    modifier: Modifier = Modifier,
    activeTarget: OverlayTarget = OverlayTarget.Bot(state.workspaceId),
    groupUi: OverlayGroupUiState? = null,
    remoteServices: OverlayRemoteServices? = null,
    onQuoteGroupText: (String) -> Unit = {},
) {
    val colors = soraColors()
    val family = LocalDdThemeVisualFamily.current
    val glowPalette = remember(family, colors) { resolveOverlayGlowPalette(family, colors) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val chatDensity = remember(density, config.chatFontScale) {
        Density(density = density.density, fontScale = density.fontScale * config.chatFontScale)
    }
    val messages = state.conversation.messages
    val presentedCards = remember(messages) { presentedCardLookup(messages) }
    val retryActivity = state.conversation.activity as? RuntimeActivity.Retrying
    val retryTargetId = messages.lastOrNull { it.streaming || it.retrying }?.id
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = ((groupUi?.messages?.size ?: messages.size) - 4).coerceAtLeast(0),
    )
    val scroll = rememberChatScrollController(listState)
    val shape = RoundedCornerShape(28.dp)
    val copiedMessage = stringResource(R.string.assistant_overlay_copied)
    val workspace = state.workspaces.firstOrNull { it.id == state.workspaceId }
    val primaryTitle = when {
        groupUi != null -> groupUi.group.name
        activeTarget is OverlayTarget.Sora -> stringResource(R.string.assistant_overlay_title)
        else -> state.sessionTitle.ifBlank { workspace?.name ?: stringResource(R.string.assistant_overlay_title) }
    }
    val rawSubtitle = when {
        groupUi != null -> {
            val count = groupUi.group.memberBotRefs.size
            if (count == 1) {
                stringResource(R.string.group_member_count_one)
            } else {
                stringResource(R.string.group_member_count, count)
            }
        }
        activeTarget is OverlayTarget.Sora -> null
        else -> workspace?.remote?.deviceName?.takeIf { it.isNotBlank() }
            ?: remoteServices?.localDeviceName?.takeIf { it.isNotBlank() }
    }
    val secondarySubtitle = rawSubtitle?.takeIf { it.isNotBlank() && it != primaryTitle }
    val remoteWs = workspace?.remote
    val remotePresentContext = if (remoteServices != null && remoteWs != null) {
        rememberRemotePresentContext(
            deviceId = remoteWs.deviceId,
            deviceName = remoteWs.deviceName,
            botId = remoteWs.botId,
            attachmentRoot = config.attachmentRoot,
            isRemoteOnline = remoteWs.online,
            relayState = remoteServices.relayState,
            remoteTransport = remoteServices.remoteTransport,
            remoteArtifactClient = remoteServices.remoteArtifactClient,
            remoteFileClient = remoteServices.remoteFileClient,
        )
    } else {
        null
    }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val sessionKey: Any? = groupUi?.group?.id ?: state.sessionId
    val itemHeights = remember(sessionKey) { mutableStateMapOf<Any, Int>() }
    var lastContentHeightPx by remember(sessionKey) { mutableIntStateOf(-1) }
    val pendingItem = if (groupUi != null) {
        null
    } else {
        pendingQuestions.firstOrNull { pending ->
            messages.none { message ->
                message.steps.any { step ->
                    step is AssistantStep.Tool && step.trace.toolCallId == pending.toolCallId
                }
            }
        }
    }
    val pendingKey = pendingItem?.let { "pending-question-${it.requestId}" }
    val itemKeys: List<Any> = if (groupUi != null) {
        groupUi.messages.map { it.id }
    } else {
        messages.map { it.id as Any } + listOfNotNull(pendingKey)
    }
    val itemSpacingPx = with(density) { 18.dp.roundToPx() }
    val contentPaddingPx = with(density) { 6.dp.roundToPx() + 18.dp.roundToPx() }
    val firstUnmeasuredIndex = itemKeys.indexOfFirst { !itemHeights.containsKey(it) }
    val suffixOnlyMissing = firstUnmeasuredIndex >= 0 &&
        itemKeys.subList(firstUnmeasuredIndex, itemKeys.size).none {
            itemHeights.containsKey(it)
        }
    val measuredContentHeightPx = when {
        itemKeys.isEmpty() -> 0
        firstUnmeasuredIndex < 0 -> contentPaddingPx +
            itemKeys.sumOf { itemHeights.getValue(it) } + itemSpacingPx * (itemKeys.size - 1)
        lastContentHeightPx >= 0 && suffixOnlyMissing -> contentPaddingPx +
            itemKeys.take(firstUnmeasuredIndex).sumOf { itemHeights.getValue(it) } +
            itemSpacingPx * (itemKeys.size - 1)
        else -> -1
    }
    SideEffect {
        if (measuredContentHeightPx >= 0) lastContentHeightPx = measuredContentHeightPx
    }
    val contentHeightPx =
        if (measuredContentHeightPx >= 0) measuredContentHeightPx else lastContentHeightPx
    val headerHeight = with(density) { headerHeightPx.toDp() }
    val contentClamped = contentHeightPx < 0 ||
        headerHeight + with(density) { contentHeightPx.toDp() } + 2.dp >= maxHeight
    val targetHeight = when {
        itemKeys.isEmpty() -> headerHeight + 8.dp
        contentHeightPx < 0 -> maxHeight
        else -> (headerHeight + with(density) { contentHeightPx.toDp() } + 2.dp)
            .coerceIn(headerHeight + 8.dp, maxHeight)
    }
    val motionEnabled = LocalDdMotionEnabled.current
    val panelHeight = animateDpAsState(
        targetValue = targetHeight,
        animationSpec = if (snapHeight || !motionEnabled) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = ScrollFollowPolicy.PanelHeightSpringStiffness,
            )
        },
        label = "overlay-panel-height",
    )

    val loadedFlag = if (groupUi != null) !groupUi.loading else state.conversation.loaded
    val messageCount = groupUi?.messages?.size ?: messages.size
    var knownMessageCount by remember(sessionKey) { mutableIntStateOf(0) }
    LaunchedEffect(sessionKey, loadedFlag) {
        if (loadedFlag) {
            knownMessageCount = messageCount
            scroll.jumpToBottom(animate = false)
        }
    }
    LaunchedEffect(sessionKey, loadedFlag, messageCount) {
        if (!loadedFlag) return@LaunchedEffect
        val grew = messageCount > knownMessageCount
        if (grew && scroll.following) {
            scroll.jumpToBottom(animate = motionEnabled)
        }
        knownMessageCount = messageCount
    }
    LaunchedEffect(pendingQuestions.map { it.requestId }) {
        if (pendingQuestions.isNotEmpty() && groupUi == null) {
            delay(60)
            scroll.jumpToBottom(animate = true)
        }
    }
    LaunchedEffect(scroll, contentClamped) {
        if (!contentClamped) return@LaunchedEffect
        snapshotFlow { panelHeight.value }.collect { scroll.anchorToBottom() }
    }
    ChatScrollFollowEffect(
        controller = scroll,
        sessionKey = sessionKey?.toString(),
        sending = groupUi?.let { it.activeReplyCount > 0 } ?: state.conversation.sending,
        smooth = motionEnabled,
    )

    val copyOutput: (String) -> Unit = { text ->
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("sora-assistant", text))
        Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
    }

    Box(
        modifier
            .layout { measurable, constraints ->
                val height = panelHeight.value.roundToPx().coerceIn(0, constraints.maxHeight)
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = constraints.minWidth,
                        maxWidth = constraints.maxWidth,
                        minHeight = height,
                        maxHeight = height,
                    ),
                )
                layout(placeable.width, height) { placeable.placeRelative(0, 0) }
            }
            .shadow(
                elevation = 12.dp,
                shape = shape,
                clip = false,
                ambientColor = glowPalette.shadowAmbient,
                spotColor = glowPalette.shadowSpot,
            )
            .clip(shape)
            .background(colors.surface)
            .then(
                if (colors.paper.luminance() < 0.5f) {
                    Modifier.border(0.75.dp, Color.White.copy(alpha = 0.06f), shape)
                } else {
                    Modifier.border(0.75.dp, colors.hairline.copy(alpha = 0.45f), shape)
                },
            )
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { headerHeightPx = it.height }
                    .heightIn(min = 54.dp)
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    groupUi != null -> GroupAvatar(
                        members = groupUi.memberWorkspaces,
                        size = 30.dp,
                    )
                    activeTarget is OverlayTarget.Sora -> PiBrandMark(size = 30.dp)
                    workspace != null -> BotAvatarWithDeviceBadge(
                        workspace = workspace,
                        relayOnline = remoteServices?.relayState == RelayLiveState.Online,
                        avatarSize = 28.dp,
                        badgeRingColor = colors.surface,
                        statusRingColor = colors.surface,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = primaryTitle,
                        modifier = Modifier.testTag("assistant_overlay_panel_title"),
                        style = DdType.label.copy(fontSize = 16.sp, lineHeight = 21.sp),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!secondarySubtitle.isNullOrBlank()) {
                        Text(
                            text = secondarySubtitle,
                            style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                            color = colors.inkTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (config.switcherVisible) {
                    DdIconButton(
                        icon = DdIcons.Folder,
                        onClick = onOpenWorkspaceSwitcher,
                        contentDescription = stringResource(R.string.assistant_overlay_switch_workspace),
                        modifier = Modifier.testTag("assistant_overlay_workspace_switch"),
                        size = 36.dp,
                        iconSize = 17.dp,
                        tint = colors.inkTertiary,
                    )
                }
                DdIconButton(
                    icon = DdIcons.Expand,
                    onClick = onOpenInApp,
                    contentDescription = stringResource(R.string.assistant_overlay_fullscreen),
                    modifier = Modifier.testTag("assistant_overlay_panel_fullscreen"),
                    size = 36.dp,
                    iconSize = 17.dp,
                    tint = colors.inkTertiary,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(LocalDensity provides chatDensity) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("assistant_overlay_transcript"),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        if (groupUi != null) {
                            val groupMentionRefs = groupUi.mentionOptions.mapTo(HashSet()) { it.ref }
                            items(groupUi.messages, key = { it.id }) { msg ->
                                Box(Modifier.onSizeChanged { itemHeights[msg.id] = it.height }) {
                                    GroupFeedMessageItem(
                                        groupId = groupUi.group.id,
                                        message = msg,
                                        workspaceByRef = groupUi.workspaceByRef,
                                        streamingTextByKey = groupUi.streamingTextByKey,
                                        attachmentProgressByKey = groupUi.attachmentProgressByKey,
                                        downloadingAttachmentId = groupUi.downloadingAttachmentId,
                                        selfDeviceId = groupUi.remoteServices.selfDeviceId,
                                        localDeviceName = groupUi.remoteServices.localDeviceName,
                                        remoteDeviceNames = groupUi.remoteServices.remoteDeviceNames,
                                        relayState = groupUi.remoteServices.relayState,
                                        remoteTransport = groupUi.remoteServices.remoteTransport,
                                        remoteArtifactClient = groupUi.remoteServices.remoteArtifactClient,
                                        remoteFileClient = groupUi.remoteServices.remoteFileClient,
                                        attachmentRoot = groupUi.attachmentRoot,
                                        onOpenAttachment = groupUi.onOpenGroupAttachment,
                                        onOpenBot = { botRef ->
                                            groupUi.workspaceByRef[botRef]?.id?.let(groupUi.onOpenMemberBot)
                                        },
                                        onRetry = { botRef -> groupUi.onRetryReply(msg.id, botRef) },
                                        onStopReply = { botRef -> groupUi.onStopReply(msg.id, botRef) },
                                        onPromoteQueued = { botRef -> groupUi.onPromoteQueued(msg.id, botRef) },
                                        onCancelQueued = { botRef -> groupUi.onCancelQueued(msg.id, botRef) },
                                        onQuote = onQuoteGroupText,
                                        availableMentionRefs = groupMentionRefs,
                                        onForwardReply = groupUi.onForwardReply,
                                        onPreviewImage = { img, index ->
                                            groupUi.onPreviewGroupImage(img, index, msg.id)
                                        },
                                        onAnswerQuestion = { botRef, reqId, answers ->
                                            groupUi.onAnswerReplyQuestion(msg.id, botRef, reqId, answers)
                                        },
                                        onOpenFile = actions.onOpenFile,
                                    )
                                }
                            }
                        } else {
                            items(messages, key = { it.id }) { message ->
                                Box(Modifier.onSizeChanged { itemHeights[message.id] = it.height }) {
                                    ChatTurn(
                                        message = message,
                                        onToggleStep = { stepId -> actions.onToggleStep(message.id, stepId) },
                                        onCopyOutput = copyOutput,
                                        onQuote = onQuote,
                                        onOpenAttachment = actions.onOpenPreview,
                                        onOpenFile = actions.onOpenFile,
                                        onRetry = actions.onRetry,
                                        attachmentRoot = config.attachmentRoot,
                                        processDetail = config.processDetail,
                                        pendingQuestions = pendingQuestions,
                                        onAnswerQuestion = actions.onAnswerQuestion,
                                        onOpenPresentFile = actions.onOpenFile,
                                        onSharePresentFile = actions.onShareFile,
                                        onOpenMiniapp = actions.onOpenMiniapp,
                                        presentedCards = presentedCards,
                                        retryAttempt = if (message.id == retryTargetId) {
                                            retryActivity?.attempt
                                        } else {
                                            null
                                        },
                                        remotePresentContext = remotePresentContext,
                                    )
                                }
                            }
                            if (pendingItem != null && pendingKey != null) {
                                item(key = pendingKey) {
                                    AskQuestionCard(
                                        questions = pendingItem.questions,
                                        answers = null,
                                        submitted = false,
                                        onAnswer = { answers -> actions.onAnswerQuestion(pendingItem, answers) },
                                        modifier = Modifier.onSizeChanged {
                                            itemHeights[pendingKey] = it.height
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(16.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(colors.surface, colors.surface.copy(alpha = 0f)),
                            ),
                        ),
                )
            }
        }
    }
}
