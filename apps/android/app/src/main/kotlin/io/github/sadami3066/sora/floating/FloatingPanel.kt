package io.github.sadami3066.sora.floating

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdHairline
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.ui.common.chat.ActivityGifIcon
import io.github.sadami3066.sora.design.SoraColors
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.PiBrandMark
import io.github.sadami3066.sora.ui.groups.GroupAvatar

@Composable
internal fun FloatingPanel(
    runs: List<FloatingRun>,
    questions: List<PendingQuestion>,
    completed: List<FloatingCompletion>,
    now: Long,
    maxHeight: Dp,
    subscribedSessionId: String?,
    workspaces: List<RuntimeWorkspace> = emptyList(),
    groups: List<ProjectGroup> = emptyList(),
    selfDeviceId: String = SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    onOpenRun: (FloatingRun) -> Unit,
    onOpenQuestion: (PendingQuestion) -> Unit,
    onOpenCompleted: (FloatingCompletion) -> Unit,
    onRemoveCompleted: (FloatingCompletion) -> Unit,
    onSubscribe: (String) -> Unit,
    onOpenApp: () -> Unit,
    onCollapse: () -> Unit,
) {
    val colors = soraColors()
    val shape = RoundedCornerShape(FloatingCardCorner)
    Column(
        Modifier
            .width(FloatingPanelWidth)
            .heightIn(max = maxHeight)
            .floatingLift(shape, colors)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, panelBorder(colors), shape)
            .testTag("floating_panel"),
    ) {
        PanelHeader(onOpenApp = onOpenApp, onCollapse = onCollapse)
        DdHairline()
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val empty = runs.isEmpty() && questions.isEmpty() && completed.isEmpty()
            if (empty) {
                DdEmptyState(
                    text = stringResource(R.string.floating_panel_empty),
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 10.dp),
                )
            }
            if (runs.isNotEmpty()) {
                SectionLabel(stringResource(R.string.floating_panel_running))
                runs.forEach { run ->
                    RunRow(
                        run = run,
                        now = now,
                        subscribed = run.sessionId == subscribedSessionId,
                        workspaces = workspaces,
                        groups = groups,
                        selfDeviceId = selfDeviceId,
                        onClick = { onOpenRun(run) },
                        onSubscribe = { onSubscribe(run.sessionId) },
                    )
                }
            }
            if (questions.isNotEmpty()) {
                SectionLabel(stringResource(R.string.floating_panel_questions))
                questions.forEach { pending ->
                    QuestionRow(
                        pending = pending,
                        workspaces = workspaces,
                        groups = groups,
                        selfDeviceId = selfDeviceId,
                        onClick = { onOpenQuestion(pending) },
                    )
                }
            }
            if (completed.isNotEmpty()) {
                SectionLabel(stringResource(R.string.floating_panel_completed))
                completed.forEach { completion ->
                    CompletedRow(
                        completion = completion,
                        workspaces = workspaces,
                        groups = groups,
                        selfDeviceId = selfDeviceId,
                        onClick = { onOpenCompleted(completion) },
                        onRemoveCompleted = { onRemoveCompleted(completion) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(onOpenApp: () -> Unit, onCollapse: () -> Unit) {
    val colors = soraColors()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.floating_panel_title),
            modifier = Modifier.weight(1f),
            style = DdType.label.copy(fontSize = 16.sp, lineHeight = 21.sp),
            color = colors.ink,
            maxLines = 1,
        )
        DdIconButton(
            icon = DdIcons.Expand,
            onClick = onOpenApp,
            contentDescription = stringResource(R.string.floating_panel_open_app),
            size = 34.dp,
            iconSize = 16.dp,
            tint = colors.inkTertiary,
        )
        DdIconButton(
            icon = DdIcons.Close,
            onClick = onCollapse,
            contentDescription = stringResource(R.string.floating_panel_close),
            size = 34.dp,
            iconSize = 16.dp,
            tint = colors.inkTertiary,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = soraColors()
    Text(
        text = text,
        modifier = Modifier.padding(start = 2.dp, top = 10.dp, bottom = 2.dp),
        style = DdType.micro,
        color = colors.inkTertiary,
        maxLines = 1,
    )
}

@Composable
private fun FloatingSessionAvatar(
    sessionId: String,
    workspaces: List<RuntimeWorkspace>,
    groups: List<ProjectGroup>,
    selfDeviceId: String,
    size: Dp = 26.dp,
    fallback: @Composable () -> Unit,
) {
    if (sessionId == SuperRuntime.SUPER_THREAD_SESSION_ID) {
        PiBrandMark(size = size)
        return
    }
    if (sessionId.startsWith("group:")) {
        val groupId = sessionId.removePrefix("group:")
        val group = groups.firstOrNull { it.id == groupId }
        val members = group?.memberBotRefs.orEmpty().mapNotNull { ref ->
            val parsed = SuperRuntime.parseCanonicalBotRef(ref)
            workspaces.firstOrNull { ws ->
                val wsDev = ws.remote?.deviceId ?: selfDeviceId
                val canonical = SuperRuntime.canonicalBotRef(wsDev, ws.id)
                canonical == ref || (parsed != null && ws.id == parsed.second && wsDev == parsed.first)
            }
        }
        GroupAvatar(members = members, size = size)
        return
    }
    val parsedRef = SuperRuntime.parseCanonicalBotRef(sessionId)
    val parsedBotId = AgentRuntime.parseBotSessionId(sessionId)
    val workspace = workspaces.firstOrNull { ws ->
        val wsDev = ws.remote?.deviceId ?: selfDeviceId
        val canonical = SuperRuntime.canonicalBotRef(wsDev, ws.id)
        canonical == sessionId ||
            (parsedRef != null && ws.id == parsedRef.second && wsDev == parsedRef.first) ||
            (parsedBotId != null && ws.remote == null && ws.id == parsedBotId) ||
            (ws.remote == null && ws.id == sessionId)
    } ?: parsedBotId?.let { id -> workspaces.firstOrNull { it.id == id } }
    if (workspace != null) {
        BotAvatar(workspace = workspace, size = size)
    } else {
        fallback()
    }
}

@Composable
private fun RunRow(
    run: FloatingRun,
    now: Long,
    subscribed: Boolean,
    workspaces: List<RuntimeWorkspace>,
    groups: List<ProjectGroup>,
    selfDeviceId: String,
    onClick: () -> Unit,
    onSubscribe: () -> Unit,
) {
    val colors = soraColors()
    PanelRow(onClick = onClick, contentDescription = run.title) {
        FloatingSessionAvatar(
            sessionId = run.sessionId,
            workspaces = workspaces,
            groups = groups,
            selfDeviceId = selfDeviceId,
        ) {
            ActivityGifIcon(size = 14.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = run.title.ifBlank { stringResource(R.string.app_name) },
                style = DdType.bodySmall,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActivityGifIcon(size = 11.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    text = activityText(run.activity) + " · " + elapsedText(run.startedAt, now),
                    style = DdType.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        SubscribeControl(subscribed = subscribed, onClick = onSubscribe)
        Spacer(Modifier.width(6.dp))
        DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 14.dp)
    }
}

@Composable
private fun SubscribeControl(
    subscribed: Boolean,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = Modifier.size(30.dp),
        shape = CircleShape,
        contentDescription = stringResource(
            if (subscribed) R.string.floating_unsubscribe else R.string.floating_subscribe,
        ),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (subscribed) colors.accent else Color.Transparent)
                .then(
                    if (subscribed) {
                        Modifier
                    } else {
                        Modifier.border(1.5.dp, colors.hairline, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (subscribed) {
                DdIcon(icon = DdIcons.Check, tint = colors.onAccent, size = 12.dp)
            }
        }
    }
}

@Composable
private fun QuestionRow(
    pending: PendingQuestion,
    workspaces: List<RuntimeWorkspace>,
    groups: List<ProjectGroup>,
    selfDeviceId: String,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    val question = pending.questions.firstOrNull() ?: return
    PanelRow(onClick = onClick, contentDescription = question.question) {
        FloatingSessionAvatar(
            sessionId = pending.sessionId,
            workspaces = workspaces,
            groups = groups,
            selfDeviceId = selfDeviceId,
        ) {
            DdIcon(icon = DdIcons.Message, tint = colors.accent, size = 16.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = question.question,
                style = DdType.bodySmall,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (pending.questions.size > 1) {
                Text(
                    text = stringResource(R.string.floating_card_more_questions, pending.questions.size),
                    style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 14.dp)
    }
}

@Composable
private fun CompletedRow(
    completion: FloatingCompletion,
    workspaces: List<RuntimeWorkspace>,
    groups: List<ProjectGroup>,
    selfDeviceId: String,
    onClick: () -> Unit,
    onRemoveCompleted: () -> Unit,
) {
    val colors = soraColors()
    val title = completion.title.ifBlank { stringResource(R.string.app_name) }
    val detail = when {
        completion.status == RunStatus.FAILED -> stringResource(
            R.string.floating_card_failed,
            completion.error.orEmpty().take(80),
        )

        completion.hasDelivery -> stringResource(R.string.floating_card_delivery) +
            " · " + completion.deliveryLabel.ifBlank { title }

        completion.text.isNotBlank() -> completion.text.trim()

        completion.status == RunStatus.STOPPED -> stringResource(R.string.floating_card_stopped)
        else -> stringResource(R.string.floating_card_done)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .testTag("floating_completed_${completion.key}"),
    ) {
        PanelRow(onClick = onClick, contentDescription = title) {
            FloatingSessionAvatar(
                sessionId = completion.sessionId,
                workspaces = workspaces,
                groups = groups,
                selfDeviceId = selfDeviceId,
            ) {
                DdIcon(
                    icon = completion.icon(),
                    tint = completion.iconTint(colors),
                    size = 16.dp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = DdType.bodySmall,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DdIcon(
                        icon = completion.icon(),
                        tint = completion.iconTint(colors),
                        size = 11.dp,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = detail,
                        style = DdType.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            if (completion.hasDelivery && completion.items.size > 1) {
                Text(
                    text = stringResource(R.string.floating_card_delivery_count, completion.items.size),
                    style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
            }
            DdIconButton(
                icon = DdIcons.Trash,
                onClick = onRemoveCompleted,
                contentDescription = stringResource(R.string.floating_panel_remove_completed),
                size = 28.dp,
                iconSize = 15.dp,
                tint = colors.inkTertiary,
            )
            DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 14.dp)
        }
    }
}

private fun FloatingCompletion.icon(): DdIcon = when {
    status == RunStatus.FAILED -> DdIcons.Close
    hasDelivery -> DdIcons.File
    status == RunStatus.STOPPED -> DdIcons.Stop
    else -> DdIcons.Check
}

private fun FloatingCompletion.iconTint(colors: SoraColors): Color = when {
    status == RunStatus.FAILED -> colors.danger
    hasDelivery -> colors.accent
    status == RunStatus.STOPPED -> colors.inkTertiary
    else -> colors.success
}

@Composable
private fun PanelRow(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    DdPressable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 46.dp),
        shape = RoundedCornerShape(12.dp),
        contentDescription = contentDescription,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
internal fun activityText(activity: RuntimeActivity?): String = when (activity) {
    null, is RuntimeActivity.Thinking -> stringResource(R.string.floating_activity_thinking)
    is RuntimeActivity.Retrying -> stringResource(R.string.floating_activity_retrying, activity.attempt)
    is RuntimeActivity.Compacting -> stringResource(R.string.floating_activity_compacting)
    is RuntimeActivity.CompactionFailed -> stringResource(R.string.floating_activity_compacting)
    is RuntimeActivity.RunningTool -> stringResource(R.string.floating_activity_tool, activity.name)
}

@Composable
private fun elapsedText(startedAt: Long, now: Long): String {
    val elapsed = floatingElapsed(now - startedAt)
    return when {
        elapsed.hours > 0 -> stringResource(
            R.string.floating_elapsed_hours,
            elapsed.hours,
            elapsed.minutes,
        )

        elapsed.minutes > 0 -> stringResource(
            R.string.floating_elapsed_minutes,
            elapsed.minutes,
            elapsed.seconds,
        )

        else -> stringResource(R.string.floating_elapsed_seconds, elapsed.seconds)
    }
}

@Composable
private fun panelBorder(colors: SoraColors) = if (colors.dark) {
    colors.ink.copy(alpha = 0.08f)
} else {
    colors.accent.copy(alpha = 0.16f)
}
