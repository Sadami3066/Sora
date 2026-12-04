package io.github.sadami3066.sora.ui.common.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.ProcessDetail
import io.github.sadami3066.sora.data.parseAttachmentBlock
import io.github.sadami3066.sora.design.DdAlpha
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdMotion
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.InputQueueKind
import io.github.sadami3066.sora.runtime.QueuedInput
import io.github.sadami3066.sora.runtime.TurnSource
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.MessageStatus
import io.github.sadami3066.sora.runtime.MessageSummary
import io.github.sadami3066.sora.runtime.MessageSummaryKind
import io.github.sadami3066.sora.runtime.PendingQuestion
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.TurnNotice
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.PiBrandMark
import io.github.sadami3066.sora.ui.common.chat.AttachmentCards
import io.github.sadami3066.sora.ui.common.chat.PluginCustomMessageSlot
import io.github.sadami3066.sora.ui.common.chat.AskQuestionCard
import io.github.sadami3066.sora.ui.common.chat.MiniappChatCard
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject




private val UserBubbleShape = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomEnd = 6.dp,
    bottomStart = 20.dp,
)

private data class BubbleContent(
    val quote: String?,
    val body: String,
)

private val messageTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun formatMessageTime(
    timestamp: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
    daysAgoLabel: (Int) -> String,
): String? {
    if (timestamp <= 0L) return null
    val zoned = Instant.ofEpochMilli(timestamp).atZone(zone)
    val daysAgo = ChronoUnit.DAYS.between(zoned.toLocalDate(), today)
    return if (daysAgo >= 1L) {
        daysAgoLabel(daysAgo.toInt())
    } else {
        zoned.toLocalTime().format(messageTimeFormatter)
    }
}

@Composable
private fun rememberMessageTime(timestamp: Long): String? {
    if (timestamp <= 0L) return null
    val resources = LocalContext.current.resources
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    return remember(timestamp, today, resources) {
        formatMessageTime(
            timestamp = timestamp,
            zone = zone,
            today = today,
            daysAgoLabel = { days -> resources.getString(R.string.relative_days, days) },
        )
    }
}

@Composable
internal fun ChatTurn(
    message: AssistantMessage,
    onToggleStep: (Long) -> Unit,
    onCopyOutput: (String) -> Unit,
    onQuote: (Long, String) -> Unit,
    onOpenAttachment: (AttachmentRef) -> Unit,
    onOpenFile: (String) -> Unit,
    onRetry: (Long) -> Unit,
    attachmentRoot: File,
    processDetail: ProcessDetail = ProcessDetail.DETAILED,
    pendingQuestions: List<PendingQuestion> = emptyList(),
    onAnswerQuestion: (PendingQuestion, List<QuestionAnswer>) -> Unit = { _, _ -> },
    onOpenPresentFile: (String) -> Unit = {},
    onSharePresentFile: (String) -> Unit = {},
    onOpenMiniapp: (String) -> Unit = {},
    presentedCards: Map<String, PresentedCardRef> = emptyMap(),
    retryAttempt: Int? = null,
    remotePresentContext: RemotePresentContext? = null,
    onRewind: ((Long) -> Unit)? = null,
    onFork: ((Long) -> Unit)? = null,
    onResumeInterruptedRun: (() -> Unit)? = null,
    onDismissInterruptedRun: (() -> Unit)? = null,
    assistantName: String? = null,
    assistantAvatar: String? = null,
    assistantIsHome: Boolean = false,
    assistantIsSora: Boolean = false,
) {
    val notice = message.notice
    if (notice != null) {
        NoticeRow(
            notice = notice,
            messageId = message.id,
            onResumeInterruptedRun = onResumeInterruptedRun,
            onDismissInterruptedRun = onDismissInterruptedRun,
        )
        return
    }
    val summary = message.summary
    if (summary != null) {
        MessageSummaryCard(message.id, summary)
        return
    }
    val customType = message.customType
    if (customType != null) {
        if (customType == TodoWriteCustomType) {
            val todos = remember(message.customPayload) { parseTodos(message.customPayload) }
            if (todos.isNotEmpty()) {
                InlineTodoCard(
                    todos = todos,
                    cardKey = "todo-msg-${message.id}",
                    streaming = message.streaming,
                )
            }
            return
        }
        val payload = remember(message.customPayload) {
            message.customPayload
                ?.let { raw -> runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() }
                ?: JsonObject(emptyMap())
        }
        PluginCustomMessageSlot(
            messageId = message.id.toString(),
            customType = customType,
            payload = payload,
            fallback = {
                if (message.text.isNotBlank()) {
                    Text(
                        text = message.text,
                        style = DdType.body,
                        color = soraColors().ink,
                    )
                }
            },
        )
        return
    }
    if (message.role == AssistantRole.USER) {
        UserBubble(
            message = message,
            onCopyOutput = onCopyOutput,
            onQuote = onQuote,
            onRewind = onRewind,
            onOpenAttachment = onOpenAttachment,
            attachmentRoot = attachmentRoot,
        )
    } else {
        AssistantTurn(
            message = message,
            onToggleStep = onToggleStep,
            onCopyOutput = onCopyOutput,
            onQuote = onQuote,
            onOpenFile = onOpenFile,
            onRetry = onRetry,
            attachmentRoot = attachmentRoot,
            processDetail = processDetail,
            pendingQuestions = pendingQuestions,
            onAnswerQuestion = onAnswerQuestion,
            onOpenPresentFile = onOpenPresentFile,
            onSharePresentFile = onSharePresentFile,
            onOpenMiniapp = onOpenMiniapp,
            presentedCards = presentedCards,
            retryAttempt = retryAttempt,
            remotePresentContext = remotePresentContext,
            onFork = onFork,
            assistantName = assistantName,
            assistantAvatar = assistantAvatar,
            assistantIsHome = assistantIsHome,
            assistantIsSora = assistantIsSora,
        )
    }
}

@Composable
private fun MessageSummaryCard(messageId: Long, summary: MessageSummary) {
    val colors = soraColors()
    var expanded by remember(messageId) { mutableStateOf(false) }
    val title = when (summary.kind) {
        MessageSummaryKind.COMPACTION -> stringResource(R.string.assistant_summary_compacted)
        MessageSummaryKind.BRANCH -> stringResource(R.string.assistant_summary_branch)
    }
    val tokensBefore = summary.tokensBefore
    val tokensAfter = summary.tokensAfter
    val tokens = if (summary.kind == MessageSummaryKind.COMPACTION && tokensBefore != null) {
        if (tokensAfter != null) {
            stringResource(
                R.string.assistant_summary_tokens,
                formatTokenCount(tokensBefore),
                formatTokenCount(tokensAfter),
            )
        } else {
            stringResource(R.string.assistant_summary_tokens_before, formatTokenCount(tokensBefore))
        }
    } else {
        null
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DdShapes.Medium)
                .background(colors.wash)
                .clickable { expanded = !expanded }
                .padding(start = DdSpacing.Md, end = 10.dp, top = 9.dp, bottom = 9.dp)
                .testTag("assistant_summary"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DdIcon(
                icon = when (summary.kind) {
                    MessageSummaryKind.COMPACTION -> DdIcons.Refresh
                    MessageSummaryKind.BRANCH -> DdIcons.GitFork
                },
                tint = colors.inkTertiary,
                size = 13.dp,
            )
            Spacer(Modifier.width(DdSpacing.Sm))
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (tokens != null) {
                Spacer(Modifier.width(DdSpacing.Sm))
                Text(
                    text = tokens,
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(DdSpacing.Xs))
            DdIcon(
                icon = DdIcons.ChevronRight,
                modifier = Modifier.rotate(if (expanded) 90f else 0f),
                tint = colors.inkTertiary,
                size = 14.dp,
            )
        }
        if (summary.text.isNotBlank()) {
            Text(
                text = summary.text.trim(),
                modifier = Modifier.padding(start = DdSpacing.Md, end = DdSpacing.Md, top = 6.dp),
                style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 19.sp),
                color = colors.inkTertiary,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NoticeRow(
    notice: TurnNotice,
    messageId: Long,
    onResumeInterruptedRun: (() -> Unit)? = null,
    onDismissInterruptedRun: (() -> Unit)? = null,
) {
    when (notice) {
        is TurnNotice.GoalRound -> GoalRoundNotice(notice)

        is TurnNotice.CapabilitiesChanged -> CapabilitiesNotice(
            messageId = messageId,
            toolsAdded = notice.delta.toolsAdded,
            toolsRemoved = notice.delta.toolsRemoved,
            skillsAdded = notice.delta.skillsAdded,
            skillsRemoved = notice.delta.skillsRemoved,
        )

        is TurnNotice.JobFinished -> JobFinishedNotice(notice)

        is TurnNotice.Compacted -> NoticeText(
            stringResource(
                R.string.chat_notice_compacted,
                formatTokenCount(notice.tokensBefore),
                notice.tokensAfter?.let(::formatTokenCount) ?: "?",
            ),
        )

        is TurnNotice.GoalFinished -> NoticeText(
            stringResource(
                if (notice.completed) R.string.chat_notice_goal_completed else R.string.chat_notice_goal_blocked,
            ),
        )

        is TurnNotice.InterruptedQuestions -> NoticeText(
            stringResource(R.string.chat_notice_interrupted_questions, notice.count),
        )

        is TurnNotice.InterruptedRun -> if (onResumeInterruptedRun != null || onDismissInterruptedRun != null) {
            InterruptedRunCard(
                messageId = messageId,
                onResume = onResumeInterruptedRun,
                onDismiss = onDismissInterruptedRun,
            )
        } else {
            NoticeText(stringResource(R.string.chat_notice_interrupted_run, notice.count))
        }
    }
}

@Composable
private fun InterruptedRunCard(
    messageId: Long,
    onResume: (() -> Unit)?,
    onDismiss: (() -> Unit)?,
) {
    val colors = soraColors()
    var busy by remember(messageId) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DdShapes.Row)
            .background(colors.surface)
            .border(0.5.dp, colors.hairline, DdShapes.Row)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("chat_interrupted_run_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DdSpacing.Sm),
        ) {
            DdIcon(
                icon = DdIcons.Info,
                tint = colors.warning,
                size = 15.dp,
            )
            Text(
                text = stringResource(R.string.chat_interrupted_card_title),
                style = DdType.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = colors.ink,
            )
        }
        Text(
            text = stringResource(R.string.chat_interrupted_card_desc),
            style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 19.sp),
            color = colors.inkSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDismiss != null) {
                DdTextAction(
                    text = stringResource(R.string.chat_interrupted_card_dismiss),
                    onClick = {
                        if (!busy) onDismiss()
                    },
                    enabled = !busy,
                    color = colors.inkSecondary,
                )
            }
            if (onResume != null) {
                if (onDismiss != null) Spacer(Modifier.width(DdSpacing.Sm))
                if (busy) {
                    Row(
                        modifier = Modifier.heightIn(min = 44.dp).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DdSpinner(size = 14.dp, strokeWidth = 1.8.dp, color = colors.accent)
                        Text(
                            text = stringResource(R.string.chat_interrupted_card_resuming),
                            style = DdType.bodySmall,
                            color = colors.accent,
                        )
                    }
                } else {
                    DdTextAction(
                        text = stringResource(R.string.chat_interrupted_card_resume),
                        onClick = {
                            busy = true
                            onResume()
                        },
                        color = colors.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeText(text: String) {
    val colors = soraColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = DdSpacing.Xs),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.inkTertiary,
        )
    }
}

@Composable
private fun JobFinishedNotice(notice: TurnNotice.JobFinished) {
    val colors = soraColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = DdSpacing.Xxs),
        horizontalArrangement = Arrangement.End,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .clip(DdShapes.Row)
                .background(colors.wash)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DdIcon(
                icon = DdIcons.Terminal,
                tint = if (notice.failed) colors.danger else colors.inkTertiary,
                size = 13.dp,
            )
            Spacer(Modifier.width(DdSpacing.Sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (notice.failed) R.string.chat_job_card_failed else R.string.chat_job_card_done,
                    ),
                    style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = colors.ink,
                )
                if (notice.label.isNotBlank()) {
                    Text(
                        text = notice.label,
                        style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                        color = colors.inkTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalRoundNotice(notice: TurnNotice.GoalRound) {
    val colors = soraColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        DdIcon(icon = DdIcons.Target, tint = colors.accent, size = 14.dp)
        Spacer(Modifier.width(DdSpacing.Sm))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (notice.maxRounds > 0) {
                    stringResource(R.string.chat_notice_goal_round, notice.round, notice.maxRounds)
                } else {
                    stringResource(R.string.chat_notice_goal_round_unbounded, notice.round)
                },
                style = DdType.micro,
                color = colors.inkTertiary,
            )
            if (notice.objective.isNotBlank()) {
                Spacer(Modifier.height(DdSpacing.Xxs))
                Text(
                    text = notice.objective,
                    style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun UserBubble(
    message: AssistantMessage,
    onCopyOutput: (String) -> Unit,
    onQuote: (Long, String) -> Unit,
    onRewind: ((Long) -> Unit)?,
    onOpenAttachment: (AttachmentRef) -> Unit,
    attachmentRoot: File,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val parsed = remember(message.text) { parseAttachmentBlock(message.text) }
    val invocation = remember(parsed.text) { parseSkillInvocation(parsed.text) }
    val displayText = remember(parsed.text) { stripSkillInvocation(parsed.text) }
    val content = remember(displayText) { splitQuoted(displayText) }
    val body = content.body.ifBlank { invocation?.let { "/skill:${it.name}" }.orEmpty() }
    val structured = remember(body) { parseStructuredUserContent(body) }
    val visibleBody = if (structured.blocks.isNotEmpty()) structured.plainText else body
    val reminderStyle = message.reminder != null || message.injectedSource == TurnSource.REMINDER
    val isStandardUserTurn = !reminderStyle && message.injectedSource != TurnSource.PLUGIN
    val time = rememberMessageTime(message.startedAt)
    var copied by remember(message.id, body) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.7f),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (message.injectedSource == TurnSource.PLUGIN) {
                Text(
                    text = stringResource(R.string.assistant_plugin_message),
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.inkTertiary,
                )
            }
            val reminder = message.reminder
            if (reminder != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
                ) {
                    DdIcon(icon = DdIcons.Clock, tint = colors.inkTertiary, size = 12.dp)
                    Text(
                        text = stringResource(R.string.assistant_reminder_label, reminder),
                        style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.inkTertiary,
                    )
                }
            }
            if (parsed.attachments.isNotEmpty()) {
                AttachmentCards(attachments = parsed.attachments, root = attachmentRoot, onOpen = onOpenAttachment)
            }
            if (structured.blocks.isNotEmpty()) {
                structured.blocks.forEach { block ->
                    StructuredUserBlockCard(block)
                }
            }
            if (content.quote != null || visibleBody.isNotEmpty()) {
                SelectableMessageText(
                    messageId = message.id,
                    onQuote = { text -> onQuote(message.id, text) },
                    onSpeak = { text -> ReadAloud.speak(context.applicationContext, text) },
                ) {
                    Column(
                        Modifier
                            .then(
                                if (reminderStyle) {
                                    Modifier
                                        .clip(DdShapes.Row)
                                        .background(colors.raised)
                                        .border(
                                            width = 1.dp,
                                            color = colors.hairline.copy(alpha = DdAlpha.Hairline),
                                            shape = DdShapes.Row,
                                        )
                                } else {
                                    Modifier
                                        .clip(UserBubbleShape)
                                        .background(colors.userBubble)
                                        .border(
                                            width = 0.75.dp,
                                            color = colors.userBubbleBorder,
                                            shape = UserBubbleShape,
                                        )
                                },
                            )
                            .padding(horizontal = 15.dp, vertical = 11.dp),
                    ) {
                        if (content.quote != null) {
                            QuoteContext(content.quote)
                            if (visibleBody.isNotEmpty()) Spacer(Modifier.height(6.dp))
                        }
                        if (visibleBody.isNotEmpty()) {
                            Text(
                                text = visibleBody,
                                style = DdType.body,
                                color = if (reminderStyle) colors.ink else colors.onUserBubble,
                            )
                        }
                    }
                }
            }
            val showActions = isStandardUserTurn && (body.isNotEmpty() || onRewind != null)
            if (showActions || time != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (time != null) {
                        Text(
                            text = time,
                            style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                            color = colors.inkTertiary,
                        )
                        if (showActions) Spacer(Modifier.width(DdSpacing.Xxs))
                    }
                    if (isStandardUserTurn && body.isNotEmpty()) {
                        DdIconButton(
                            icon = if (copied) DdIcons.Check else DdIcons.Copy,
                            onClick = {
                                copied = true
                                onCopyOutput(visibleBody.ifBlank { body })
                            },
                            contentDescription = stringResource(R.string.chat_message_copy),
                            size = 44.dp,
                            iconSize = 15.dp,
                            tint = if (copied) colors.accent else colors.inkTertiary,
                        )
                    }
                    if (isStandardUserTurn && onRewind != null) {
                        DdIconButton(
                            icon = DdIcons.Rewind,
                            onClick = { onRewind(message.id) },
                            contentDescription = stringResource(R.string.chat_message_rewind),
                            size = 44.dp,
                            iconSize = 15.dp,
                            tint = colors.inkTertiary,
                            modifier = Modifier.testTag("chat_rewind_${message.id}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun QueuedUserBubble(
    input: QueuedInput,
    onRemove: (QueuedInput) -> Unit,
    onPromote: (QueuedInput) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val parsed = remember(input.text) { parseAttachmentBlock(input.text) }
    val content = remember(parsed.text) { splitQuoted(parsed.text) }
    val body = content.body.trim().ifEmpty { input.text.trim() }
    val isFollowUp = input.kind == InputQueueKind.FOLLOW_UP
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_queued_bubble"),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.7f),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Column(
                Modifier
                    .graphicsLayer { alpha = 0.88f }
                    .clip(UserBubbleShape)
                    .background(colors.userBubble)
                    .border(
                        width = 0.75.dp,
                        color = colors.userBubbleBorder,
                        shape = UserBubbleShape,
                    )
                    .padding(horizontal = 15.dp, vertical = 11.dp),
            ) {
                if (content.quote != null) {
                    QuoteContext(content.quote)
                    if (body.isNotEmpty()) Spacer(Modifier.height(6.dp))
                }
                if (body.isNotEmpty()) {
                    Text(
                        text = body,
                        style = DdType.body,
                        color = colors.onUserBubble,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(
                        if (isFollowUp) {
                            R.string.assistant_ux_queue_follow_up_hint
                        } else {
                            R.string.assistant_ux_queue_steer_hint
                        },
                    ),
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = colors.inkTertiary,
                )
                if (isFollowUp) {
                    Spacer(Modifier.width(DdSpacing.Xs))
                    DdTextAction(
                        text = stringResource(R.string.assistant_ux_queue_send),
                        onClick = { onPromote(input) },
                        color = colors.accent,
                        modifier = Modifier.testTag("chat_queued_promote"),
                    )
                }
                Spacer(Modifier.width(DdSpacing.Xxs))
                DdTextAction(
                    text = stringResource(R.string.assistant_ux_queue_remove),
                    onClick = { onRemove(input) },
                    color = colors.inkSecondary,
                    modifier = Modifier.testTag("chat_queued_remove"),
                )
            }
        }
    }
}

@Composable
private fun StructuredUserBlockCard(block: StructuredUserBlock) {
    val colors = soraColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DdShapes.Medium)
            .background(colors.wash)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (block) {
            is StructuredUserBlock.BrowserComments -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
                ) {
                    DdIcon(icon = DdIcons.Globe, tint = colors.inkTertiary, size = 13.dp)
                    Text(
                        text = stringResource(R.string.chat_structured_browser_comments, block.items.size),
                        style = DdType.bodySmall.copy(fontSize = 11.5.sp),
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (block.pageTitle.isNotBlank()) {
                    Text(
                        text = block.pageTitle,
                        style = DdType.label,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                block.items.take(3).forEach { item ->
                    if (item.comment.isNotBlank()) {
                        Text(
                            text = "· ${item.comment}",
                            style = DdType.bodySmall,
                            color = colors.inkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            is StructuredUserBlock.GoalRound -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
                ) {
                    DdIcon(icon = DdIcons.Target, tint = colors.inkTertiary, size = 13.dp)
                    val roundText = when {
                        block.round != null && block.maxRounds != null && block.maxRounds > 0 ->
                            stringResource(R.string.chat_notice_goal_round, block.round, block.maxRounds)
                        block.round != null ->
                            stringResource(R.string.chat_notice_goal_round_unbounded, block.round)
                        else -> stringResource(R.string.chat_structured_goal_round)
                    }
                    Text(
                        text = roundText,
                        style = DdType.bodySmall.copy(fontSize = 11.5.sp),
                        color = colors.inkTertiary,
                    )
                }
                if (block.objective.isNotBlank()) {
                    Text(
                        text = block.objective,
                        style = DdType.bodySmall,
                        color = colors.ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            is StructuredUserBlock.Reminder -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
                ) {
                    DdIcon(icon = DdIcons.Clock, tint = colors.inkTertiary, size = 13.dp)
                    Text(
                        text = block.title ?: stringResource(R.string.chat_structured_reminder),
                        style = DdType.bodySmall.copy(fontSize = 11.5.sp),
                        color = colors.inkTertiary,
                    )
                }
                Text(
                    text = block.body,
                    style = DdType.bodySmall,
                    color = colors.ink,
                )
            }
            is StructuredUserBlock.JobWakeup -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
                ) {
                    DdIcon(icon = DdIcons.Terminal, tint = colors.inkTertiary, size = 13.dp)
                    Text(
                        text = stringResource(R.string.chat_structured_job),
                        style = DdType.bodySmall.copy(fontSize = 11.5.sp),
                        color = colors.inkTertiary,
                    )
                }
                if (block.label.isNotBlank()) {
                    Text(
                        text = block.label,
                        style = DdType.bodySmall,
                        color = colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuoteContext(text: String) {
    val colors = soraColors()
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(1.dp))
                .background(colors.inkTertiary.copy(alpha = DdAlpha.Hairline)),
        )
        Text(
            text = text,
            modifier = Modifier.padding(start = 10.dp),
            style = DdType.bodySmall,
            color = colors.inkTertiary,
        )
    }
}

@Composable
private fun AssistantTurn(
    message: AssistantMessage,
    onToggleStep: (Long) -> Unit,
    onCopyOutput: (String) -> Unit,
    onQuote: (Long, String) -> Unit,
    onOpenFile: (String) -> Unit,
    onRetry: (Long) -> Unit,
    attachmentRoot: File,
    processDetail: ProcessDetail,
    pendingQuestions: List<PendingQuestion>,
    onAnswerQuestion: (PendingQuestion, List<QuestionAnswer>) -> Unit,
    onOpenPresentFile: (String) -> Unit,
    onSharePresentFile: (String) -> Unit,
    onOpenMiniapp: (String) -> Unit,
    presentedCards: Map<String, PresentedCardRef>,
    retryAttempt: Int?,
    remotePresentContext: RemotePresentContext?,
    onFork: ((Long) -> Unit)? = null,
    assistantName: String? = null,
    assistantAvatar: String? = null,
    assistantIsHome: Boolean = false,
    assistantIsSora: Boolean = false,
) {
    val colors = soraColors()
    val startedStreaming = remember(message.id) { message.streaming }
    val blocks = remember(message.steps, message.streaming, pendingQuestions) {
        turnBlocks(message, pendingQuestions)
    }
    val answer = remember(message.text, blocks) { answerText(message, blocks) }
    val lastBlockKey = blocks.lastOrNull()?.key
    val activityCount = blocks.count { it is TurnBlock.Activity }
    val lastBlockIsActivity = blocks.lastOrNull() is TurnBlock.Activity
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DdSpacing.Sm),
    ) {
        if (!assistantName.isNullOrBlank()) {
            Row(
                modifier = Modifier.padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (assistantIsSora) {
                    PiBrandMark(size = 20.dp)
                } else {
                    BotAvatar(
                        name = assistantName,
                        avatar = assistantAvatar,
                        isHome = assistantIsHome,
                        size = 20.dp,
                    )
                }
                Text(
                    text = assistantName,
                    style = DdType.label.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (blocks.isEmpty()) {
            if (answer.isNotEmpty()) {
                AnswerText(message = message, text = answer, onQuote = onQuote, onOpenFile = onOpenFile)
            }
        } else {
            blocks.forEach { block ->
                key(block.key) {
                    when (block) {
                        is TurnBlock.Activity -> ActivitySection(
                            steps = block.steps,
                            message = message,
                            isTrailingBlock = block.key == lastBlockKey,
                            showTotalDuration = activityCount == 1,
                            processDetail = processDetail,
                            onToggleStep = onToggleStep,
                            onCopyOutput = onCopyOutput,
                            onFileClick = onOpenFile,
                        )

                        is TurnBlock.Text -> AnswerText(
                            message = message,
                            text = block.step.text.trim(),
                            onQuote = onQuote,
                            onOpenFile = onOpenFile,
                        )

                        is TurnBlock.Card -> ContentEntrance(block.key, animate = message.streaming) {
                            AnswerCardBlock(
                                message = message,
                                source = block.source,
                                attachmentRoot = attachmentRoot,
                                onOpenPresentFile = onOpenPresentFile,
                                onSharePresentFile = onSharePresentFile,
                                onOpenMiniapp = onOpenMiniapp,
                                resolvePresentedCard = { id -> presentedCards[id] },
                                remotePresentContext = remotePresentContext,
                            )
                        }

                        is TurnBlock.LiveQuestion -> ContentEntrance(block.key, animate = message.streaming) {
                            AskQuestionCard(
                                questions = block.question.questions,
                                answers = null,
                                submitted = false,
                                onAnswer = { answers -> onAnswerQuestion(block.question, answers) },
                            )
                        }

                        is TurnBlock.TodoCard -> InlineTodoCard(
                            todos = block.todos,
                            cardKey = block.key,
                            streaming = message.streaming,
                        )
                    }
                }
            }
        }
        if (!message.streaming && answer.isNotEmpty()) {
            ContentEntrance(key = "footer-${message.id}", animate = startedStreaming) {
                MessageFooter(
                    message = message,
                    answer = answer,
                    onCopyOutput = onCopyOutput,
                    onQuote = { onQuote(message.id, answer) },
                    onFork = if (onFork != null && message.status != MessageStatus.FAILED) {
                        { onFork(message.id) }
                    } else {
                        null
                    },
                )
            }
        }
        when (message.status) {
            MessageStatus.STOPPED -> if (!lastBlockIsActivity) {
                StatusMark(
                    text = stringResource(R.string.assistant_stopped),
                    color = colors.inkTertiary,
                )
            }

            MessageStatus.FAILED -> FailedMark(
                message = message,
                retryAttempt = retryAttempt,
                onRetry = { onRetry(message.id) },
            )

            else -> Unit
        }
    }
}

@Composable
private fun ContentEntrance(
    key: Any,
    animate: Boolean,
    content: @Composable () -> Unit,
) {
    val motionEnabled = LocalDdMotionEnabled.current
    val shouldFade = remember(key) { animate && motionEnabled }
    val alpha = remember(key) { Animatable(if (shouldFade) 0f else 1f) }
    LaunchedEffect(key, shouldFade) {
        if (shouldFade && alpha.value < 1f) {
            alpha.animateTo(1f, tween(DdMotion.BASE, easing = DdMotion.EaseOut))
        } else if (!shouldFade && alpha.value != 1f) {
            alpha.snapTo(1f)
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha.value },
    ) {
        content()
    }
}

@Composable
private fun AnswerText(
    message: AssistantMessage,
    text: String,
    onQuote: (Long, String) -> Unit,
    onOpenFile: (String) -> Unit,
) {
    val context = LocalContext.current
    SelectableMessageText(
        messageId = message.id,
        onQuote = { quoted -> onQuote(message.id, quoted) },
        onSpeak = { spoken -> ReadAloud.speak(context.applicationContext, spoken) },
    ) {
        ChatMarkdown(text, onFileClick = onOpenFile, live = message.streaming)
    }
}

@Composable
private fun AnswerCardBlock(
    message: AssistantMessage,
    source: AnswerCardSource,
    attachmentRoot: File,
    onOpenPresentFile: (String) -> Unit,
    onSharePresentFile: (String) -> Unit,
    onOpenMiniapp: (String) -> Unit,
    resolvePresentedCard: (String) -> PresentedCardRef?,
    remotePresentContext: RemotePresentContext?,
) {
    when (source) {
        is AnswerCardSource.Custom -> CustomCardBlock(messageId = message.id, step = source.step)
        is AnswerCardSource.Host -> when (val card = source.card) {
            is HostAnswerCard.Present -> PresentCard(
                items = card.items,
                attachmentRoot = attachmentRoot,
                onOpenFile = onOpenPresentFile,
                onShareFile = onSharePresentFile,
                onOpenMiniapp = onOpenMiniapp,
                resolveCard = resolvePresentedCard,
                remoteContext = remotePresentContext,
            )

            is HostAnswerCard.Miniapp -> MiniappChatCard(app = card.app, onOpen = onOpenMiniapp)

            is HostAnswerCard.AnsweredQuestion -> AnsweredAskCard(
                record = card.record,
                toolCallId = card.toolCallId,
            )
        }
    }
}

@Composable
private fun CustomCardBlock(messageId: Long, step: AssistantStep.CustomCard) {
    val payload = remember(step.payload) {
        step.payload
            .takeIf { it.isNotBlank() }
            ?.let { raw -> runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() }
            ?: JsonObject(emptyMap())
    }
    PluginCustomMessageSlot(
        messageId = "$messageId:${step.id}",
        customType = step.customType,
        payload = payload,
        fallback = {
            if (step.text.isNotBlank()) {
                Text(
                    text = step.text,
                    style = DdType.body,
                    color = soraColors().ink,
                )
            }
        },
    )
}

@Composable
private fun MessageFooter(
    message: AssistantMessage,
    answer: String,
    onCopyOutput: (String) -> Unit,
    onQuote: () -> Unit,
    onFork: (() -> Unit)? = null,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val time = rememberMessageTime(message.startedAt)
    var copied by remember(message.id, answer) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DdIconButton(
            icon = if (copied) DdIcons.Check else DdIcons.Copy,
            onClick = {
                copied = true
                onCopyOutput(answer)
            },
            contentDescription = stringResource(R.string.chat_message_copy),
            size = 44.dp,
            iconSize = 15.dp,
            tint = if (copied) colors.accent else colors.inkTertiary,
        )
        DdIconButton(
            icon = DdIcons.Quote,
            onClick = onQuote,
            contentDescription = stringResource(R.string.assistant_quote),
            size = 44.dp,
            iconSize = 15.dp,
            tint = colors.inkTertiary,
        )
        DdIconButton(
            icon = DdIcons.Share,
            onClick = { sharePlainText(context, answer) },
            contentDescription = stringResource(R.string.chat_message_share),
            size = 44.dp,
            iconSize = 15.dp,
            tint = colors.inkTertiary,
        )
        if (onFork != null) {
            DdIconButton(
                icon = DdIcons.GitFork,
                onClick = onFork,
                contentDescription = stringResource(R.string.chat_message_fork),
                size = 44.dp,
                iconSize = 15.dp,
                tint = colors.inkTertiary,
                modifier = Modifier.testTag("chat_fork_${message.id}"),
            )
        }
        if (time != null) {
            Spacer(Modifier.width(DdSpacing.Xs))
            Text(
                text = time,
                style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = colors.inkTertiary,
            )
        }
    }
}

@Composable
private fun FailedMark(
    message: AssistantMessage,
    retryAttempt: Int?,
    onRetry: () -> Unit,
) {
    val colors = soraColors()
    val rawDetails = rawErrorDetails(message.rawError)
    var detailsExpanded by rememberSaveable(message.id, message.rawError) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = DdSpacing.Sm)) {
        if (message.retrying) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DdSpinner(
                    modifier = Modifier.testTag("assistant_retrying_spinner"),
                    color = colors.accent,
                    size = 16.dp,
                    strokeWidth = 1.8.dp,
                )
                if (retryAttempt != null) {
                    Spacer(Modifier.width(DdSpacing.Sm))
                    Text(
                        text = stringResource(R.string.chat_status_retrying_format, retryAttempt),
                        style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.inkSecondary,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DdShapes.Medium)
                    .background(colors.danger.copy(alpha = if (colors.dark) 0.12f else 0.06f))
                    .padding(horizontal = DdSpacing.Md, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DdIcon(icon = DdIcons.Info, tint = colors.danger, size = 15.dp)
                    Spacer(Modifier.width(DdSpacing.Sm))
                    Text(
                        text = message.error ?: stringResource(R.string.assistant_failed),
                        modifier = Modifier.weight(1f),
                        style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.inkSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(DdSpacing.Xxs))
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Md),
                ) {
                    DdTextAction(
                        text = stringResource(R.string.assistant_retry),
                        onClick = onRetry,
                        color = colors.accent,
                        modifier = Modifier.testTag("assistant_error_retry"),
                    )
                    if (rawDetails != null) {
                        DdTextAction(
                            text = stringResource(
                                if (detailsExpanded) {
                                    R.string.assistant_error_details_hide
                                } else {
                                    R.string.assistant_error_details_show
                                },
                            ),
                            onClick = { detailsExpanded = !detailsExpanded },
                            color = colors.inkTertiary,
                            modifier = Modifier.testTag("assistant_error_details_toggle"),
                        )
                    }
                }
                if (rawDetails != null && detailsExpanded) {
                    Text(
                        text = rawDetails,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(DdShapes.Small)
                            .background(colors.codeBackground)
                            .padding(horizontal = 10.dp, vertical = DdSpacing.Sm)
                            .testTag("assistant_error_details"),
                        style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 17.sp),
                        color = colors.inkSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusMark(text: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(top = DdSpacing.Sm)) {
        Text(
            text = text,
            style = DdType.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = color,
        )
    }
}

private fun splitQuoted(text: String): BubbleContent {
    val lines = text.split('\n')
    val quoted = mutableListOf<String>()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        when {
            line == ">" -> quoted += ""
            line.startsWith("> ") -> quoted += line.substring(2)
            else -> break
        }
        index++
    }
    if (quoted.isEmpty()) return BubbleContent(null, text)
    if (index >= lines.size || lines[index].isNotBlank()) return BubbleContent(null, text)
    val quote = quoted.joinToString("\n").trim()
    if (quote.isEmpty()) return BubbleContent(null, text)
    return BubbleContent(quote, lines.drop(index + 1).joinToString("\n").trimStart('\n'))
}
