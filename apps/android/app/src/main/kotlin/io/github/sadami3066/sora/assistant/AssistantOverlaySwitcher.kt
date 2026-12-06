package io.github.sadami3066.sora.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdAlpha
import io.github.sadami3066.sora.design.DdHairline
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdMotion
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.LocalDdThemeVisualFamily
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.ui.common.BotAvatarWithDeviceBadge
import io.github.sadami3066.sora.ui.common.PiBrandMark
import io.github.sadami3066.sora.ui.common.workspaceRowMeta
import io.github.sadami3066.sora.ui.groups.GroupAvatar

@Composable
internal fun AssistantOverlaySwitcher(
    state: AssistantOverlayState,
    actions: AssistantOverlayActions,
    visible: Boolean,
    width: Dp,
    onClose: () -> Unit,
    switcherData: OverlaySwitcherData = OverlaySwitcherData(),
) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val density = LocalDensity.current

    LaunchedEffect(visible) {
        if (visible) actions.onRefreshLists()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardMaxHeight = minOf(396.dp, maxHeight * 0.58f)
        val statusTop = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
        val scrimColor = colors.scrim.copy(alpha = if (colors.dark) 0.24f else 0.10f)

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(if (motionEnabled) tween(DdMotion.FAST) else snap()),
            exit = fadeOut(if (motionEnabled) tween(180) else snap()),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClose,
                    ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = statusTop + 68.dp, end = 12.dp),
            enter = if (motionEnabled) {
                fadeIn(tween(DdMotion.FAST)) +
                    scaleIn(
                        initialScale = 0.96f,
                        animationSpec = tween(DdMotion.BASE, easing = DdMotion.EaseOut),
                        transformOrigin = TransformOrigin(1f, 0f),
                    ) +
                    slideInHorizontally(
                        animationSpec = tween(DdMotion.BASE, easing = DdMotion.EaseOut),
                        initialOffsetX = { it / 10 },
                    )
            } else {
                fadeIn(snap())
            },
            exit = if (motionEnabled) {
                fadeOut(tween(170)) +
                    scaleOut(
                        targetScale = 0.96f,
                        animationSpec = tween(170, easing = DdMotion.EaseOut),
                        transformOrigin = TransformOrigin(1f, 0f),
                    )
            } else {
                fadeOut(snap())
            },
        ) {
            SwitcherCard(
                state = state,
                switcherData = switcherData,
                width = width,
                maxHeight = cardMaxHeight,
                onClose = onClose,
                onSelectSora = {
                    onClose()
                    switcherData.onSelectSora()
                },
                onSelectGroup = { groupId ->
                    onClose()
                    switcherData.onSelectGroup(groupId)
                },
                onSelectBot = { botId ->
                    onClose()
                    actions.onSelectBot(botId)
                },
                onResetBot = { botId ->
                    onClose()
                    actions.onResetBot(botId)
                },
            )
        }
    }
}

@Composable
private fun SwitcherCard(
    state: AssistantOverlayState,
    switcherData: OverlaySwitcherData,
    width: Dp,
    maxHeight: Dp,
    onClose: () -> Unit,
    onSelectSora: () -> Unit,
    onSelectGroup: (String) -> Unit,
    onSelectBot: (String) -> Unit,
    onResetBot: (String) -> Unit,
) {
    val colors = soraColors()
    val family = LocalDdThemeVisualFamily.current
    val glowPalette = remember(family, colors) { resolveOverlayGlowPalette(family, colors) }
    val shape = RoundedCornerShape(22.dp)
    val isBotTarget = switcherData.activeTarget is OverlayTarget.Bot
    Column(
        modifier = Modifier
            .width(width)
            .heightIn(max = maxHeight)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                clip = false,
                ambientColor = glowPalette.shadowAmbient,
                spotColor = glowPalette.shadowSpot,
            )
            .clip(shape)
            .background(colors.raised)
            .border(1.dp, colors.hairline, shape)
            .pointerInput(Unit) { detectTapGestures { } }
            .testTag("assistant_overlay_switcher"),
    ) {
        SwitcherHeader(
            title = stringResource(R.string.workspace_section),
            onClose = onClose,
        )
        DdHairline()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SoraSwitcherRow(
                selected = switcherData.activeTarget is OverlayTarget.Sora,
                busy = switcherData.soraBusy,
                enabledTeamCount = switcherData.enabledSoraTeamCount,
                onClick = onSelectSora,
            )
            if (switcherData.groups.isNotEmpty()) {
                SwitcherSectionLabel(stringResource(R.string.group_section_title))
                val workspaceByRef = remember(state.workspaces, switcherData.selfDeviceId) {
                    state.workspaces.associateBy { ws ->
                        SuperRuntime.canonicalBotRef(ws.remote?.deviceId ?: switcherData.selfDeviceId, ws.id)
                    }
                }
                switcherData.groups.forEach { group ->
                    val members = remember(group.memberBotRefs, workspaceByRef) {
                        group.memberBotRefs.mapNotNull { workspaceByRef[it] }
                    }
                    GroupSwitcherRow(
                        group = group,
                        members = members,
                        selected = switcherData.activeTarget == OverlayTarget.Group(group.id),
                        onClick = { onSelectGroup(group.id) },
                    )
                }
            }
            if (isBotTarget && state.workspaceId.isNotBlank()) {
                ResetBotRow(onClick = { onResetBot(state.workspaceId) })
            }
            if (state.workspaces.isNotEmpty()) {
                SwitcherSectionLabel(stringResource(R.string.workspace_section))
            }
            state.workspaces.forEach { workspace ->
                WorkspaceRow(
                    workspace = workspace,
                    relayOnline = switcherData.relayOnline,
                    localDeviceName = switcherData.localDeviceName,
                    selected = isBotTarget && workspace.id == state.workspaceId,
                    onClick = { onSelectBot(workspace.id) },
                )
            }
        }
    }
}

@Composable
private fun SwitcherSectionLabel(title: String) {
    val colors = soraColors()
    Text(
        text = title,
        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 2.dp),
        style = DdType.micro,
        color = colors.inkTertiary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SoraSwitcherRow(
    selected: Boolean,
    busy: Boolean,
    enabledTeamCount: Int,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("assistant_overlay_switcher_sora"),
        shape = RoundedCornerShape(14.dp),
        background = if (selected) colors.wash else Color.Transparent,
        contentDescription = stringResource(R.string.assistant_overlay_title),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PiBrandMark(size = 28.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.assistant_overlay_title),
                    style = DdType.label.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.super_chat_empty_team_summary, enabledTeamCount),
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                DdSpinner(size = 14.dp, color = colors.accent, strokeWidth = 1.6.dp)
                Spacer(Modifier.width(6.dp))
            }
            if (selected) {
                DdIcon(icon = DdIcons.Check, tint = colors.inkSecondary, size = 15.dp)
            }
        }
    }
}

@Composable
private fun GroupSwitcherRow(
    group: ProjectGroup,
    members: List<RuntimeWorkspace>,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    val memberCount = group.memberBotRefs.size
    val subtitle = if (memberCount == 1) {
        stringResource(R.string.group_member_count_one)
    } else {
        stringResource(R.string.group_member_count, memberCount)
    }
    DdPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("assistant_overlay_switcher_group_${group.id}"),
        shape = RoundedCornerShape(14.dp),
        background = if (selected) colors.wash else Color.Transparent,
        contentDescription = group.name,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupAvatar(members = members, size = 28.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = DdType.label.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                DdIcon(icon = DdIcons.Check, tint = colors.inkSecondary, size = 15.dp)
            }
        }
    }
}

@Composable
private fun SwitcherHeader(
    title: String,
    onClose: () -> Unit,
) {
    val colors = soraColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = DdType.label.copy(fontSize = 14.sp, lineHeight = 18.sp),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        DdPressable(
            onClick = onClose,
            modifier = Modifier.size(32.dp).testTag("assistant_overlay_switcher_close"),
            shape = CircleShape,
            contentDescription = stringResource(R.string.assistant_close),
        ) {
            DdIcon(icon = DdIcons.Close, tint = colors.inkSecondary, size = 15.dp)
        }
    }
}

@Composable
private fun WorkspaceRow(
    workspace: RuntimeWorkspace,
    relayOnline: Boolean,
    localDeviceName: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    val meta = workspaceRowMeta(workspace)
    val deviceLabel = meta.sourceDevice?.takeIf { it.isNotBlank() }
        ?: localDeviceName.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.files_device_local)
    DdPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("assistant_overlay_switcher_workspace_${workspace.id}"),
        shape = RoundedCornerShape(14.dp),
        background = if (selected) colors.wash else Color.Transparent,
        enabled = meta.selectable,
        contentDescription = workspace.name,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = if (meta.offline) DdAlpha.Disabled else 1f }
                .padding(start = 8.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotAvatarWithDeviceBadge(
                workspace = workspace,
                relayOnline = relayOnline,
                avatarSize = 28.dp,
                badgeRingColor = colors.raised,
                statusRingColor = colors.surface,
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = workspace.name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = DdType.label.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                        color = if (meta.offline) colors.inkTertiary else colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (deviceLabel.isNotBlank()) {
                        Text(
                            text = deviceLabel,
                            modifier = Modifier.widthIn(max = 76.dp),
                            style = DdType.micro.copy(fontSize = 10.5.sp, lineHeight = 13.sp),
                            color = colors.inkTertiary.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                    }
                }
                if (meta.offline && meta.sourceDevice != null) {
                    Text(
                        text = stringResource(R.string.workspace_remote_offline_annotation, meta.sourceDevice),
                        style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                DdIcon(icon = DdIcons.Check, tint = colors.inkSecondary, size = 15.dp)
            }
        }
    }
}

@Composable
private fun ResetBotRow(onClick: () -> Unit) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .testTag("assistant_overlay_switcher_new_session"),
        shape = RoundedCornerShape(14.dp),
        contentDescription = stringResource(R.string.drawer_workspace_new_session),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DdIcon(icon = DdIcons.Compose, tint = colors.inkSecondary, size = 15.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.drawer_workspace_new_session),
                style = DdType.label.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
