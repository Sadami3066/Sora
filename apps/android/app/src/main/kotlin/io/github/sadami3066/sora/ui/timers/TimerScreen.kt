package io.github.sadami3066.sora.ui.timers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSearchField
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.data.relay.RelayDevice
import io.github.sadami3066.sora.data.relay.RemoteBot
import io.github.sadami3066.sora.remote.RelayFederatedTimerGateway
import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.ui.common.DelayedLoadingBlock
import io.github.sadami3066.sora.runtime.CronSummary
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerError
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.TimerTrigger
import io.github.sadami3066.sora.runtime.summarizeCron
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

internal val TIMER_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private val WEEKDAY_SET = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
private val WEEKEND_SET = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
private val NEXT_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")

@Composable
fun TimerScreen(
    service: TimerService,
    runtime: ConversationQueries,
    initialTargetBotId: String?,
    onBack: () -> Unit,
    onOpenTarget: (String) -> Unit,
    modifier: Modifier = Modifier,
    superRuntime: SuperRuntime? = null,
    federatedGateway: RelayFederatedTimerGateway? = null,
    devicesProvider: (() -> List<RelayDevice>)? = null,
    remoteBotsProvider: (() -> List<RemoteBot>)? = null,
    localDeviceNameProvider: (() -> String)? = null,
    localDeviceIdProvider: (() -> String)? = null,
) {
    val scope = rememberCoroutineScope()
    val holder = remember(service, runtime, initialTargetBotId, superRuntime, federatedGateway) {
        TimersStateHolder(
            source = TimerServiceDataSource(
                service = service,
                runtime = runtime,
                superRuntime = superRuntime,
                federatedGateway = federatedGateway,
                devicesProvider = devicesProvider,
                remoteBotsProvider = remoteBotsProvider,
                localDeviceNameProvider = localDeviceNameProvider,
                localDeviceIdProvider = localDeviceIdProvider,
            ),
            scope = scope,
            initialTargetBotId = initialTargetBotId,
        )
    }
    LaunchedEffect(holder) { holder.load() }
    val state by holder.state.collectAsStateWithLifecycle()

    TimersContent(
        state = state,
        onBack = onBack,
        onQueryChange = holder::setQuery,
        onNew = holder::openNew,
        onRetry = { scope.launch { holder.retry() } },
        onOpen = { timer -> scope.launch { holder.openExisting(timer) } },
        onToggle = { timer, enabled -> scope.launch { holder.setEnabled(timer.id, enabled) } },
        onDismissEditor = holder::dismissEditor,
        onSave = { draft -> scope.launch { holder.save(draft) } },
        onRunNow = { draft ->
            scope.launch {
                if (holder.runNow(draft) && draft.targetBotId.isNotBlank()) onOpenTarget(draft.targetBotId)
            }
        },
        onDelete = { draft ->
            val id = draft.id
            if (id != null) scope.launch { holder.remove(id) }
        },
        onOpenTarget = onOpenTarget,
        modifier = modifier,
    )
}

@Composable
internal fun TimersContent(
    state: TimersUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onNew: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (Timer) -> Unit,
    onToggle: (Timer, Boolean) -> Unit,
    onDismissEditor: () -> Unit,
    onSave: (TimerDraft) -> Unit,
    onRunNow: (TimerDraft) -> Unit,
    onDelete: (TimerDraft) -> Unit,
    onOpenTarget: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    DdPageScaffold(
        topBar = {
            DdIconButton(DdIcons.ArrowLeft, onBack, stringResource(R.string.timers_back), tint = colors.ink, iconSize = 21.dp)
            Spacer(Modifier.width(DdSpacing.Xs))
            Text(stringResource(R.string.timers_title), Modifier.weight(1f), style = DdType.heading, color = colors.ink)
            DdIconButton(
                DdIcons.Plus, { onNew() }, stringResource(R.string.timers_new),
                Modifier.testTag("timers_new"), tint = colors.ink, iconSize = 21.dp,
            )
        },
        modifier = modifier.testTag("timers_screen"),
    ) {
        DdSearchField(
            query = state.query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.timers_search_placeholder),
            modifier = Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Xxl, vertical = DdSpacing.Sm),
            clearContentDescription = stringResource(R.string.search_clear),
            fieldTestTag = "timers_search_field",
            clearTestTag = "timers_search_clear",
        )
        state.errorRes?.let { message ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Xxl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(message),
                    Modifier.weight(1f),
                    style = DdType.bodySmall,
                    color = colors.danger,
                )
                Spacer(Modifier.width(DdSpacing.Sm))
                DdTextAction(stringResource(R.string.assistant_retry), onRetry, enabled = !state.busy)
            }
        }
        when {
            state.loading && state.items.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth()) {
                DelayedLoadingBlock(loading = true)
            }

            state.items.isEmpty() -> if (state.errorRes == null) {
                EmptyTimers(Modifier.weight(1f), onNew)
            } else {
                Spacer(Modifier.weight(1f))
            }

            state.filtered.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                DdEmptyState(
                    text = stringResource(R.string.search_no_match),
                    icon = DdIcons.Search,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = DdSpacing.Xxl),
            ) {
                if (state.active.isNotEmpty()) {
                    item(key = "timers_active_label") {
                        TimerGroupLabel(stringResource(R.string.timers_group_active))
                    }
                    itemsIndexed(state.active, key = { _, timer -> timer.id }) { index, timer ->
                        Column(Modifier.animateItem()) {
                            TimerRowItem(timer, state.titles, state.deviceNames, onOpen, onToggle)
                            if (index != state.active.lastIndex) DdRowDivider()
                        }
                    }
                }
                if (state.inactive.isNotEmpty()) {
                    item(key = "timers_inactive_spacer") { Spacer(Modifier.height(DdSpacing.Lg)) }
                    item(key = "timers_inactive_label") {
                        TimerGroupLabel(stringResource(R.string.timers_group_inactive))
                    }
                    itemsIndexed(state.inactive, key = { _, timer -> timer.id }) { index, timer ->
                        Column(Modifier.animateItem()) {
                            TimerRowItem(timer, state.titles, state.deviceNames, onOpen, onToggle)
                            if (index != state.inactive.lastIndex) DdRowDivider()
                        }
                    }
                }
                item(key = "timers_bottom_spacer") { Spacer(Modifier.height(DdSpacing.Huge)) }
            }
        }
    }

    if (state.editorOpen) {
        TimerEditor(
            initialDraft = state.editorDraft,
            isEditing = state.editingId != null,
            externalError = state.errorRes?.let { stringResource(it) },
            saving = state.busy,
            targets = state.targets,
            onDismiss = onDismissEditor,
            onSave = onSave,
            onRunNow = onRunNow,
            onDelete = onDelete,
            onOpenTarget = onOpenTarget,
        )
    }
}

@Composable
private fun TimerGroupLabel(label: String) {
    Text(
        label,
        Modifier.padding(top = DdSpacing.Xxl, bottom = DdSpacing.Xs),
        style = DdType.micro,
        color = soraColors().inkTertiary,
    )
}

@Composable
private fun TimerRowItem(
    timer: Timer,
    titles: Map<String, String?>,
    deviceNames: Map<String, String>,
    onOpen: (Timer) -> Unit,
    onToggle: (Timer, Boolean) -> Unit,
) {
    val targetName = when {
        timer.targetBotId.isBlank() -> null
        timer.targetBotId == SuperRuntime.SORA_TIMER_TARGET -> "Sora"
        titles.containsKey(timer.targetBotId) -> titles[timer.targetBotId] ?: stringResource(R.string.timers_conversation_deleted)
        else -> null
    }
    val devName = deviceNames[timer.id]?.takeIf { it.isNotBlank() }
    val targetText = if (targetName != null && devName != null) "$targetName · $devName" else targetName
    TimerRow(timer, targetText, { onOpen(timer) }, { onToggle(timer, it) })
}

@Composable
private fun TimerRow(timer: Timer, conversationText: String?, onOpen: () -> Unit, onToggle: (Boolean) -> Unit) {
    val colors = soraColors()
    val next = nextDeliveryLabel(timer.nextRunAt)
    val rule = ruleLabel(timer.trigger)
    val subtitle = if (conversationText == null) {
        stringResource(R.string.timers_subtitle, next, rule)
    } else {
        stringResource(R.string.timers_row_subtitle, next, rule, conversationText)
    }
    DdPressable(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().testTag("timer_row_${timer.id}"),
        shape = DdShapes.Medium,
        contentDescription = timer.name,
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Column(Modifier.alpha(if (timer.enabled) 1f else 0.55f)) {
                    Text(timer.name, style = DdType.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(DdSpacing.Xxs))
                    Text(subtitle, style = DdType.bodySmall, color = colors.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (timer.lastError != null) {
                    Spacer(Modifier.height(DdSpacing.Xxs))
                    Text(
                        text = stringResource(deliveryErrorRes(timer.lastError)),
                        style = DdType.bodySmall,
                        color = colors.danger,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("timer_error_${timer.id}"),
                    )
                }
            }
            Spacer(Modifier.width(DdSpacing.Md))
            DdSwitch(timer.enabled, onToggle, Modifier.testTag("timer_switch_${timer.id}"))
        }
    }
}

@Composable
private fun EmptyTimers(modifier: Modifier = Modifier, onNew: () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        DdEmptyState(
            text = stringResource(R.string.timers_empty_title),
            icon = DdIcons.Clock,
            modifier = Modifier.fillMaxWidth(),
            action = {
                DdTextAction(
                    text = stringResource(R.string.timers_new),
                    onClick = onNew,
                    modifier = Modifier.testTag("timers_empty_new"),
                )
            },
        )
    }
}

@Composable
private fun ruleLabel(trigger: TimerTrigger): String = when (trigger) {
    is TimerTrigger.Once -> stringResource(R.string.timers_frequency_once)
    is TimerTrigger.Daily -> stringResource(R.string.timers_frequency_daily)
    is TimerTrigger.Weekly -> stringResource(
        when {
            trigger.days == WEEKDAY_SET -> R.string.timers_frequency_weekdays
            trigger.days == WEEKEND_SET -> R.string.timers_frequency_weekends
            else -> R.string.timers_frequency_weekly
        },
    )

    is TimerTrigger.Cron -> cronSummaryLabel(trigger.expression) ?: trigger.expression
}

@Composable
internal fun cronSummaryLabel(expression: String): String? {
    val locale = LocalConfiguration.current.locales[0]
    val separator = stringResource(R.string.timers_cron_weekday_separator)
    return when (val summary = summarizeCron(expression)) {
        null -> null
        CronSummary.EveryMinute -> stringResource(R.string.timers_cron_every_minute)
        is CronSummary.EveryMinutes -> stringResource(R.string.timers_cron_every_minutes, summary.every)
        is CronSummary.EveryHours -> if (summary.every == 1) {
            if (summary.minute == 0) {
                stringResource(R.string.timers_cron_hourly)
            } else {
                stringResource(R.string.timers_cron_hourly_at, summary.minute)
            }
        } else {
            stringResource(R.string.timers_cron_every_hours, summary.every, summary.minute)
        }

        is CronSummary.Daily -> stringResource(R.string.timers_cron_daily, summary.time.format(TIMER_TIME_FORMAT))
        is CronSummary.Weekly -> stringResource(
            R.string.timers_cron_weekly,
            weekdayLabel(summary.days, locale, separator),
            summary.time.format(TIMER_TIME_FORMAT),
        )

        is CronSummary.Monthly -> stringResource(
            R.string.timers_cron_monthly,
            summary.day,
            summary.time.format(TIMER_TIME_FORMAT),
        )

        is CronSummary.Yearly -> stringResource(
            R.string.timers_cron_yearly,
            summary.month,
            summary.day,
            summary.time.format(TIMER_TIME_FORMAT),
        )

        is CronSummary.Custom -> summary.expression
    }
}

private fun weekdayLabel(days: Set<DayOfWeek>, locale: Locale, separator: String): String =
    DayOfWeek.entries
        .filter { it in days }
        .joinToString(separator) { it.getDisplayName(TextStyle.SHORT, locale) }

@Composable
private fun nextDeliveryLabel(timestamp: Long?): String {
    if (timestamp == null) return stringResource(R.string.timers_never)
    val next = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val day = when (next.toLocalDate()) {
        today -> stringResource(R.string.timers_today)
        today.plusDays(1) -> stringResource(R.string.timers_tomorrow)
        else -> next.format(NEXT_DATE_FORMAT)
    }
    return stringResource(R.string.timers_day_time, day, next.format(TIMER_TIME_FORMAT))
}

internal fun deliveryErrorRes(error: TimerError?): Int = when (error) {
    TimerError.SESSION_MISSING -> R.string.timer_error_session_missing
    TimerError.OPEN_FAILED -> R.string.timer_error_open_failed
    TimerError.DELIVERY_FAILED -> R.string.timer_error_delivery_failed
    null -> R.string.timer_error_run_failed
}

internal fun draftErrorRes(error: DraftError): Int = when (error) {
    DraftError.EMPTY_NAME -> R.string.timer_error_empty_name
    DraftError.EMPTY_PROMPT -> R.string.timer_error_empty_prompt
    DraftError.PAST_TIME -> R.string.timer_error_past_time
    DraftError.INVALID_CRON -> R.string.timer_error_invalid_cron
    DraftError.NO_TARGET -> R.string.timer_error_no_conversation
}

internal fun filterTimers(
    timers: List<Timer>,
    titles: Map<String, String?>,
    query: String,
): List<Timer> {
    val normalized = query.trim()
    if (normalized.isEmpty()) return timers
    return timers.filter { timer ->
        timer.name.contains(normalized, ignoreCase = true) ||
            timer.prompt.contains(normalized, ignoreCase = true) ||
            titles[timer.targetBotId]?.contains(normalized, ignoreCase = true) == true
    }
}
