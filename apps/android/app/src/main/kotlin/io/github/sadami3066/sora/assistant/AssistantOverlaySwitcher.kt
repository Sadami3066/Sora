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
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.LocalDdThemeVisualFamily
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.workspaceRowMeta

@Composable
internal fun AssistantOverlaySwitcher(
    state: AssistantOverlayState,
    actions: AssistantOverlayActions,
    visible: Boolean,
    width: Dp,
    onClose: () -> Unit,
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
                width = width,
                maxHeight = cardMaxHeight,
                onClose = onClose,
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
    width: Dp,
    maxHeight: Dp,
    onClose: () -> Unit,
    onSelectBot: (String) -> Unit,
    onResetBot: (String) -> Unit,
) {
    val colors = soraColors()
    val family = LocalDdThemeVisualFamily.current
    val glowPalette = remember(family, colors) { resolveOverlayGlowPalette(family, colors) }
    val shape = RoundedCornerShape(22.dp)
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
            if (state.workspaceId.isNotBlank()) {
                ResetBotRow(onClick = { onResetBot(state.workspaceId) })
            }
            state.workspaces.forEach { workspace ->
                WorkspaceRow(
                    workspace = workspace,
                    selected = workspace.id == state.workspaceId,
                    onClick = { onSelectBot(workspace.id) },
                )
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
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    val meta = workspaceRowMeta(workspace)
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
            BotAvatar(
                workspace = workspace,
                size = 28.dp,
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = workspace.name,
                    style = DdType.label.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                    color = if (meta.offline) colors.inkTertiary else colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sourceDevice = meta.sourceDevice
                if (sourceDevice != null) {
                    Text(
                        text = if (meta.offline) {
                            stringResource(R.string.workspace_remote_offline_annotation, sourceDevice)
                        } else {
                            sourceDevice
                        },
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
