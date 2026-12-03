package io.github.sadami3066.sora.ui.timers

import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.NewTimer
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperHostMode
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.SuperTimerItem
import io.github.sadami3066.sora.runtime.SuperTimerSaveRequest
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerDeliveryException
import io.github.sadami3066.sora.runtime.TimerError
import io.github.sadami3066.sora.runtime.TimerPatch
import io.github.sadami3066.sora.runtime.TimerService
import io.github.sadami3066.sora.runtime.TimerTrigger
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class TimerTargetOption(
    val botId: String,
    val label: String,
    val isSora: Boolean = false,
)

internal data class TimersUiState(
    val loading: Boolean = true,
    val items: List<Timer> = emptyList(),
    val titles: Map<String, String?> = emptyMap(),
    val query: String = "",
    val editorOpen: Boolean = false,
    val editingId: String? = null,
    val editorDraft: TimerDraft = TimerDraft(),
    val busy: Boolean = false,
    val errorRes: Int? = null,
    val targets: List<TimerTargetOption> = emptyList(),
) {
    val filtered: List<Timer> get() = filterTimers(items, titles, query)

    val active: List<Timer>
        get() = filtered.filter { it.enabled }
            .sortedWith(compareBy({ it.nextRunAt ?: Long.MAX_VALUE }, { it.name }))

    val inactive: List<Timer>
        get() = filtered.filterNot { it.enabled }.sortedByDescending { it.updatedAt }
}

internal interface TimersDataSource {
    val timers: Flow<List<Timer>>

    suspend fun list(): List<Timer>

    suspend fun create(newTimer: NewTimer): Timer

    suspend fun update(id: String, patch: TimerPatch): Timer?

    suspend fun delete(id: String): Boolean

    suspend fun runNow(id: String): Result<Unit>

    suspend fun targetTitle(targetBotId: String): String?

    suspend fun workspaces(): List<RuntimeWorkspace>
}

internal class TimerServiceDataSource(
    private val service: TimerService,
    private val runtime: ConversationQueries,
    private val superRuntime: SuperRuntime? = null,
) : TimersDataSource {
    private val remoteSoraTimers = MutableStateFlow<List<Timer>>(emptyList())

    private fun isRemoteSuperHost(): Boolean {
        val mode = superRuntime?.hostStatus?.value?.mode ?: return false
        return mode != SuperHostMode.LOCAL_STANDALONE && mode != SuperHostMode.LOCAL_HOST
    }

    override val timers: Flow<List<Timer>> =
        combine(service.timers, remoteSoraTimers) { local, remote ->
            if (isRemoteSuperHost()) {
                remote + local.filter { it.targetBotId != SuperRuntime.SORA_TIMER_TARGET }
            } else {
                local
            }
        }

    override suspend fun list(): List<Timer> {
        val local = service.list()
        if (!isRemoteSuperHost()) return local
        val remote = superRuntime!!.listSuperTimers().map { it.toTimer() }
        remoteSoraTimers.value = remote
        return remote + local.filter { it.targetBotId != SuperRuntime.SORA_TIMER_TARGET }
    }

    override suspend fun create(newTimer: NewTimer): Timer {
        val targetBotId = newTimer.targetBotId.ifBlank { SuperRuntime.SORA_TIMER_TARGET }
        if (isRemoteSuperHost() && targetBotId == SuperRuntime.SORA_TIMER_TARGET) {
            val req = newTimer.trigger.toSaveRequest(
                name = newTimer.name,
                prompt = newTimer.prompt,
                enabled = newTimer.enabled,
                targetBotId = targetBotId,
            )
            val saved = superRuntime!!.saveSuperTimer(null, req)
                ?: throw IllegalStateException("Failed to create Sora timer")
            val timer = saved.toTimer()
            remoteSoraTimers.value = (remoteSoraTimers.value.filterNot { it.id == timer.id } + timer)
            return timer
        }
        return service.create(newTimer.copy(targetBotId = targetBotId))
    }

    override suspend fun update(id: String, patch: TimerPatch): Timer? {
        val isRemoteTimer = isRemoteSuperHost() && remoteSoraTimers.value.any { it.id == id }
        if (!isRemoteTimer) return service.update(id, patch)
        val sr = superRuntime!!
        val saved = if (patch.name == null && patch.prompt == null && patch.trigger == null && patch.enabled != null) {
            sr.toggleSuperTimer(id, patch.enabled!!)
        } else {
            val existing = remoteSoraTimers.value.firstOrNull { it.id == id }
                ?: runCatching { list().firstOrNull { it.id == id } }.getOrNull()
                ?: return null
            val mergedTrigger = patch.trigger ?: existing.trigger
            val req = mergedTrigger.toSaveRequest(
                name = patch.name ?: existing.name,
                prompt = patch.prompt ?: existing.prompt,
                enabled = patch.enabled ?: existing.enabled,
                targetBotId = patch.targetBotId ?: existing.targetBotId,
            )
            sr.saveSuperTimer(id, req)
        } ?: return null
        val timer = saved.toTimer()
        remoteSoraTimers.value = remoteSoraTimers.value.map { if (it.id == id) timer else it }
        return timer
    }

    override suspend fun delete(id: String): Boolean {
        val isRemoteTimer = isRemoteSuperHost() && remoteSoraTimers.value.any { it.id == id }
        if (!isRemoteTimer) return service.delete(id)
        val deleted = superRuntime!!.deleteSuperTimer(id)
        if (deleted) {
            remoteSoraTimers.value = remoteSoraTimers.value.filterNot { it.id == id }
        }
        return deleted
    }

    override suspend fun runNow(id: String): Result<Unit> {
        val isRemoteTimer = isRemoteSuperHost() && remoteSoraTimers.value.any { it.id == id }
        if (!isRemoteTimer) return service.runNow(id)
        return runCatching {
            val ok = superRuntime!!.runSuperTimerNow(id)
            if (!ok) throw IllegalStateException("Sora timer run failed")
        }
    }

    override suspend fun targetTitle(targetBotId: String): String? {
        if (targetBotId == SuperRuntime.SORA_TIMER_TARGET) return "Sora"
        return runtime.workspaces().firstOrNull { it.id == targetBotId && it.remote == null }?.name
    }

    override suspend fun workspaces(): List<RuntimeWorkspace> = runtime.workspaces()
}

internal class TimersStateHolder(
    private val source: TimersDataSource,
    private val scope: CoroutineScope,
    private val initialTargetBotId: String? = null,
) {
    private val _state = MutableStateFlow(TimersUiState())
    val state: StateFlow<TimersUiState> = _state.asStateFlow()

    private val refreshLock = Mutex()
    private var observeJob: Job? = null

    fun start() {
        if (observeJob != null) return
        observeJob = scope.launch {
            source.timers.collect { items ->
                _state.update { it.copy(items = items) }
                resolveTitles()
            }
        }
    }

    suspend fun load() {
        start()
        _state.update { it.copy(loading = true, errorRes = null) }
        try {
            val workspaces = source.workspaces()
            val localBots = workspaces.filter { it.remote == null }
            val targets = buildList {
                add(TimerTargetOption(botId = SuperRuntime.SORA_TIMER_TARGET, label = "Sora", isSora = true))
                localBots.forEach { bot ->
                    add(TimerTargetOption(botId = bot.id, label = bot.name))
                }
            }
            val items = source.list()
            val initialTitles = targets.associate { it.botId to it.label }
            _state.update {
                it.copy(
                    loading = false,
                    items = items,
                    targets = targets,
                    titles = it.titles + initialTitles,
                )
            }
            resolveTitles()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            _state.update { it.copy(loading = false, errorRes = R.string.chat_reload_failed) }
        }
    }

    suspend fun refresh() {
        if (!refreshLock.tryLock()) {
            refreshLock.withLock { }
            return
        }
        try {
            val items = source.list()
            _state.update { it.copy(items = items, errorRes = null) }
            resolveTitles()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            _state.update { it.copy(errorRes = R.string.chat_reload_failed) }
        } finally {
            refreshLock.unlock()
        }
    }

    suspend fun retry() {
        if (_state.value.loading || _state.value.items.isEmpty()) load() else refresh()
    }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun openNew() {
        val current = _state.value
        val preferred = initialTargetBotId
            ?.takeIf { id -> current.targets.any { it.botId == id } }
            ?: SuperRuntime.SORA_TIMER_TARGET
        val label = current.targets.firstOrNull { it.botId == preferred }?.label
            ?: if (preferred == SuperRuntime.SORA_TIMER_TARGET) "Sora" else ""
        _state.update {
            it.copy(
                editorOpen = true,
                editingId = null,
                errorRes = null,
                editorDraft = TimerDraft(
                    targetBotId = preferred,
                    targetLabel = label,
                ),
            )
        }
    }

    suspend fun openExisting(timer: Timer) {
        val botId = timer.targetBotId
        val knownTitle = _state.value.titles[botId]
        val title = if (botId.isNotBlank() && knownTitle == null) {
            runCatching { source.targetTitle(botId) }.getOrNull()
        } else {
            knownTitle
        }
        if (botId.isNotBlank() && knownTitle == null) {
            _state.update { it.copy(titles = it.titles + (botId to title)) }
        }
        _state.update {
            it.copy(
                editorOpen = true,
                editingId = timer.id,
                errorRes = null,
                editorDraft = TimerDraft.from(timer, title.orEmpty()),
            )
        }
    }

    fun dismissEditor() {
        _state.update { it.copy(editorOpen = false, editingId = null, errorRes = null) }
    }

    suspend fun save(draft: TimerDraft) = mutate(R.string.timer_error_save_failed) {
        val trigger = draft.toTrigger()
        if (draft.id == null) {
            source.create(
                NewTimer(
                    name = draft.name,
                    prompt = draft.prompt,
                    trigger = trigger,
                    enabled = draft.enabled,
                    targetBotId = draft.targetBotId,
                ),
            )
        } else {
            source.update(
                draft.id,
                TimerPatch(
                    name = draft.name,
                    prompt = draft.prompt,
                    trigger = trigger,
                    enabled = draft.enabled,
                    targetBotId = draft.targetBotId,
                ),
            )
        }
        _state.update { it.copy(editorOpen = false, editingId = null) }
    }

    suspend fun remove(id: String) = mutate(R.string.timer_error_delete_failed) {
        source.delete(id)
        _state.update { it.copy(editorOpen = false, editingId = null) }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        try {
            source.update(id, TimerPatch(enabled = enabled))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            _state.update { it.copy(errorRes = R.string.timer_error_save_failed) }
        }
    }

    suspend fun runNow(draft: TimerDraft): Boolean {
        val id = draft.id ?: return false
        _state.update { it.copy(busy = true, errorRes = null) }
        var succeeded = false
        try {
            val result = source.runNow(id)
            val error = result.exceptionOrNull()
            if (error == null) {
                succeeded = true
                _state.update { it.copy(editorOpen = false, editingId = null) }
            } else {
                _state.update {
                    it.copy(errorRes = deliveryErrorRes((error as? TimerDeliveryException)?.error))
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            _state.update { it.copy(errorRes = R.string.timer_error_run_failed) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
        return succeeded
    }

    private suspend fun mutate(errorRes: Int, block: suspend () -> Unit) {
        _state.update { it.copy(busy = true, errorRes = null) }
        try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            _state.update { it.copy(errorRes = errorRes) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private suspend fun resolveTitles() {
        val missing = _state.value.items.asSequence()
            .map { it.targetBotId }
            .filter { it.isNotBlank() }
            .toSet() - _state.value.titles.keys
        if (missing.isEmpty()) return
        val loaded = HashMap<String, String?>(missing.size)
        for (id in missing) loaded[id] = runCatching { source.targetTitle(id) }.getOrNull()
        _state.update { it.copy(titles = it.titles + loaded) }
    }
}

private fun SuperTimerItem.toTimer(): Timer {
    val parsedTrigger = when (triggerType.trim().lowercase()) {
        "once" -> TimerTrigger.Once(
            date = LocalDate.parse(date.orEmpty()),
            time = LocalTime.parse(time.orEmpty()),
        )
        "daily" -> TimerTrigger.Daily(time = LocalTime.parse(time.orEmpty()))
        "weekly" -> TimerTrigger.Weekly(
            days = days.mapNotNull { runCatching { DayOfWeek.of(it) }.getOrNull() }.toSet(),
            time = LocalTime.parse(time.orEmpty()),
        )
        "cron" -> TimerTrigger.Cron(cronExpression.orEmpty())
        else -> TimerTrigger.Daily(LocalTime.NOON)
    }
    return Timer(
        id = id,
        name = name,
        prompt = prompt,
        trigger = parsedTrigger,
        enabled = enabled,
        targetBotId = targetBotId,
        nextRunAt = nextRunAt,
        lastDeliveredAt = lastDeliveredAt,
        lastError = lastError?.let { raw -> runCatching { TimerError.valueOf(raw) }.getOrNull() },
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private fun TimerTrigger.toSaveRequest(
    name: String,
    prompt: String,
    enabled: Boolean,
    targetBotId: String,
): SuperTimerSaveRequest = when (this) {
    is TimerTrigger.Once -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "once",
        date = date.toString(),
        time = time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
    )
    is TimerTrigger.Daily -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "daily",
        time = time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
    )
    is TimerTrigger.Weekly -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "weekly",
        days = days.map { it.value }.sorted(),
        time = time.toString(),
        enabled = enabled,
        targetBotId = targetBotId,
    )
    is TimerTrigger.Cron -> SuperTimerSaveRequest(
        name = name,
        prompt = prompt,
        triggerType = "cron",
        cronExpression = expression,
        enabled = enabled,
        targetBotId = targetBotId,
    )
}
