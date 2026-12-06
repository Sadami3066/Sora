package io.github.sadami3066.sora.runtime

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class TimerDeliveryException(val error: TimerError) : Exception(error.name)

class TimerService(
    private val runtime: AgentRuntime,
    private val store: TimerStore,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val intentsFile: File? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val timersState = MutableStateFlow<List<Timer>>(emptyList())
    val timers: StateFlow<List<Timer>> = timersState.asStateFlow()

    private val deliveryMutex = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val transientRetryCounts = ConcurrentHashMap<String, Int>()
    private var job: Job? = null

    @Volatile
    var externalReminderHandler: (suspend (targetBotId: String, text: String, reminder: String?) -> Boolean)? = null

    @Volatile
    var groupReminderHandler: (suspend (groupId: String, targetMemberBotRefs: List<String>, text: String, reminder: String?) -> Boolean)? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            guard("recover pending timers failed") { recoverPending() }
            guard("refresh timers failed") { refresh() }
            guard("deliver due timers failed") { deliverDue() }
            launch {
                store.changes.collect {
                    guard("refresh timers failed") { refresh() }
                    wake.trySend(Unit)
                }
            }
            launch { timerLoop() }
        }
    }

    private suspend fun guard(message: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logError(TAG, message, error)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    suspend fun list(): List<Timer> {
        val timers = readTimers()
        timersState.value = timers
        return timers
    }

    suspend fun recomputeTargets() {
        withContext(ioDispatcher) { store.recomputeTargets() }
        refresh()
    }

    suspend fun onSystemWake() {
        guard("recompute timer targets on wake failed") {
            withContext(ioDispatcher) { store.recomputeTargetsIfZoneChanged() }
        }
        guard("deliver due timers on wake failed") { deliverDue() }
        wake.trySend(Unit)
    }

    suspend fun create(newTimer: NewTimer): Timer {
        val created = withContext(ioDispatcher) { store.create(newTimer) }
        refresh()
        return created
    }

    suspend fun create(
        name: String,
        prompt: String,
        trigger: TimerTrigger,
        enabled: Boolean = true,
        targetBotId: String = SuperRuntime.SORA_TIMER_TARGET,
        targetMemberBotRefs: List<String> = emptyList(),
    ): Timer = create(
        NewTimer(
            name = name,
            prompt = prompt,
            trigger = trigger,
            enabled = enabled,
            targetBotId = targetBotId,
            targetMemberBotRefs = targetMemberBotRefs,
        ),
    )

    suspend fun update(id: String, patch: TimerPatch): Timer? {
        transientRetryCounts.remove(id)
        val updated = withContext(ioDispatcher) { store.update(id, patch) }
        refresh()
        return updated
    }

    suspend fun delete(id: String): Boolean {
        transientRetryCounts.remove(id)
        val deleted = withContext(ioDispatcher) { store.delete(id) }
        refresh()
        return deleted
    }

    suspend fun deleteByTarget(targetBotId: String): Boolean {
        val deleted = withContext(ioDispatcher) { store.deleteByTarget(targetBotId) }
        if (deleted) {
            transientRetryCounts.clear()
            refresh()
            wake.trySend(Unit)
        }
        return deleted
    }

    suspend fun disableByTarget(targetBotId: String): Boolean {
        val disabled = withContext(ioDispatcher) { store.disableByTarget(targetBotId) }
        if (disabled) {
            refresh()
            wake.trySend(Unit)
        }
        return disabled
    }

    suspend fun disableMatchingTargets(predicate: (String) -> Boolean): Boolean {
        val disabled = withContext(ioDispatcher) { store.disableByTargets(predicate) }
        if (disabled) {
            refresh()
            wake.trySend(Unit)
        }
        return disabled
    }

    suspend fun replaceByTarget(targetBotId: String, timers: List<NewTimer>) {
        withContext(ioDispatcher) {
            store.deleteByTarget(targetBotId)
            timers.forEach { item ->
                store.create(item.copy(targetBotId = targetBotId))
            }
        }
        transientRetryCounts.clear()
        refresh()
        wake.trySend(Unit)
    }

    suspend fun replaceMatchingTargets(predicate: (String) -> Boolean, timers: List<NewTimer>) {
        withContext(ioDispatcher) {
            store.replaceMatchingTargets(predicate, timers)
        }
        transientRetryCounts.clear()
        refresh()
        wake.trySend(Unit)
    }

    suspend fun pruneGroupMemberRefs(groupId: String, remainingMemberRefs: List<String>): Boolean {
        val changed = withContext(ioDispatcher) {
            store.pruneGroupMemberRefs(groupId, remainingMemberRefs)
        }
        if (changed) {
            refresh()
            wake.trySend(Unit)
        }
        return changed
    }

    suspend fun runNow(id: String): Result<Unit> = deliveryMutex.withLock {
        val timer = readTimers().firstOrNull { it.id == id }
            ?: return@withLock Result.failure(IllegalArgumentException("timer not found"))
        val intent = intentFor(timer, clock.millis(), isManualRunNow = true)
        addIntent(intent)
        val error = deliverTimers(listOf(timer))
        val now = clock.millis()
        if (error == null) {
            transientRetryCounts.remove(id)
            withContext(ioDispatcher) { store.markRunNow(id, now) }
            removeIntent(intent.dedupeKey)
            refresh()
            Result.success(Unit)
        } else {
            withContext(ioDispatcher) { store.markRunNow(id, now, error) }
            removeIntent(intent.dedupeKey)
            refresh()
            Result.failure(TimerDeliveryException(error))
        }
    }

    internal suspend fun deliverDue() = deliveryMutex.withLock {
        val now = clock.millis()
        val due = readTimers()
            .filter { it.enabled && it.nextRunAt?.let { time -> time <= now } == true }
        if (due.isNotEmpty()) {
            due.groupBy { it.targetBotId to it.targetMemberBotRefs.sorted() }.forEach { (_, group) ->
                val ordered = group.sortedWith(compareBy({ it.nextRunAt ?: 0L }, { it.createdAt }, { it.id }))
                deliverGroup(ordered, now)
            }
        }
        refresh()
    }

    internal suspend fun recoverPending() = deliveryMutex.withLock {
        val intents = loadIntents()
        withContext(ioDispatcher) { store.recomputeTargetsIfZoneChanged() }
        if (intents.isEmpty()) {
            refresh()
            return@withLock
        }
        val timers = readTimers().associateBy { it.id }
        val deliverable = mutableListOf<DeliveryIntent>()
        intents.forEach { intent ->
            if (intent.isManualRunNow) {
                removeIntent(intent.dedupeKey)
                return@forEach
            }
            val timer = timers[intent.timerId]
            val covered = timer?.lastDeliveredAt?.let { it >= intent.createdAt } == true
            if (timer == null || !timer.enabled || covered) {
                removeIntent(intent.dedupeKey)
            } else {
                deliverable += intent
            }
        }
        deliverable.groupBy {
            val t = timers[it.timerId]
            it.targetBotId to t?.targetMemberBotRefs.orEmpty().sorted()
        }.forEach { (_, group) ->
            val groupTimers = group.mapNotNull { timers[it.timerId] }
            val error = deliverTimers(groupTimers)
            val at = clock.millis()
            group.forEach { intent ->
                val timer = timers[intent.timerId]
                if (timer != null) {
                    applyDeliveryOutcome(timer, error, at)
                }
                removeIntent(intent.dedupeKey)
            }
        }
        refresh()
    }

    private suspend fun deliverGroup(group: List<Timer>, now: Long) {
        val intents = group.map { intentFor(it, now) }
        intents.forEach { addIntent(it) }
        val error = deliverTimers(group)
        val at = clock.millis()
        group.forEach { applyDeliveryOutcome(it, error, at) }
        intents.forEach { removeIntent(it.dedupeKey) }
    }

    private suspend fun applyDeliveryOutcome(timer: Timer, error: TimerError?, at: Long) {
        withContext(ioDispatcher) {
            if (error == null) {
                transientRetryCounts.remove(timer.id)
                store.markDelivered(timer.id, at)
            } else if (timer.trigger is TimerTrigger.Once && isTransientError(error)) {
                val attempt = (transientRetryCounts[timer.id] ?: 0) + 1
                if (attempt <= TRANSIENT_RETRY_DELAYS_MS.size) {
                    transientRetryCounts[timer.id] = attempt
                    store.markDeliveryDeferred(
                        timer.id,
                        error,
                        at + TRANSIENT_RETRY_DELAYS_MS[attempt - 1],
                        at,
                    )
                } else {
                    transientRetryCounts.remove(timer.id)
                    store.markDeliveryFailed(timer.id, error, at)
                }
            } else {
                transientRetryCounts.remove(timer.id)
                store.markDeliveryFailed(timer.id, error, at)
            }
        }
    }

    private fun isTransientError(error: TimerError): Boolean =
        error == TimerError.OPEN_FAILED || error == TimerError.DELIVERY_FAILED

    private fun intentFor(timer: Timer, now: Long, isManualRunNow: Boolean = false): DeliveryIntent {
        val runAt = timer.nextRunAt
        return DeliveryIntent(
            dedupeKey = "${timer.id}@${if (isManualRunNow || runAt == null) "run-now-$now" else runAt}",
            timerId = timer.id,
            targetBotId = timer.targetBotId,
            createdAt = now,
            isManualRunNow = isManualRunNow,
        )
    }

    private fun loadIntents(): List<DeliveryIntent> {
        val file = intentsFile ?: return emptyList()
        if (!file.isFile) return emptyList()
        val text = runCatching { file.readText() }.getOrNull() ?: return rebuildIntents()
        if (text.isBlank()) return emptyList()
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return rebuildIntents()
        val version = (root["schemaVersion"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val entries = root["intents"] as? JsonArray
        if (version != INTENT_SCHEMA_VERSION || entries == null) {
            return rebuildIntents()
        }
        return entries.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            runCatching { intentFromJson(item) }.getOrNull()
        }
    }

    private fun rebuildIntents(): List<DeliveryIntent> {
        persistIntents(emptyList())
        return emptyList()
    }

    private fun addIntent(intent: DeliveryIntent) {
        val current = loadIntents()
        if (current.any { it.dedupeKey == intent.dedupeKey }) return
        persistIntents(current + intent)
    }

    private fun removeIntent(dedupeKey: String) {
        val current = loadIntents()
        if (current.none { it.dedupeKey == dedupeKey }) return
        persistIntents(current.filterNot { it.dedupeKey == dedupeKey })
    }

    private fun persistIntents(intents: List<DeliveryIntent>) {
        val file = intentsFile ?: return
        val root = buildJsonObject {
            put("schemaVersion", INTENT_SCHEMA_VERSION)
            putJsonArray("intents") {
                intents.forEach { intent ->
                    add(buildJsonObject {
                        put("dedupeKey", intent.dedupeKey)
                        put("timerId", intent.timerId)
                        put("targetBotId", intent.targetBotId)
                        put("createdAt", intent.createdAt)
                        if (intent.isManualRunNow) put("isManualRunNow", true)
                    })
                }
            }
        }
        runCatching { AtomicFileIo.writeTextAtomicallySync(file, root.toString()) }
    }

    private suspend fun deliverTimers(group: List<Timer>): TimerError? {
        val anchor = group.firstOrNull() ?: return null
        val (text, reminder) = reminderText(group)
        if (anchor.targetBotId == SuperRuntime.SORA_TIMER_TARGET) {
            val handler = externalReminderHandler ?: return TimerError.OPEN_FAILED
            return try {
                if (handler(anchor.targetBotId, text, reminder)) null else TimerError.DELIVERY_FAILED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TimerError.DELIVERY_FAILED
            }
        }
        val groupId = SuperRuntime.groupIdFromTimerTarget(anchor.targetBotId)
        if (groupId != null) {
            val handler = groupReminderHandler ?: return TimerError.OPEN_FAILED
            return try {
                if (handler(groupId, anchor.targetMemberBotRefs, text, reminder)) {
                    null
                } else {
                    TimerError.SESSION_MISSING
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: NoSuchElementException) {
                TimerError.SESSION_MISSING
            } catch (_: Exception) {
                TimerError.DELIVERY_FAILED
            }
        }
        val workspaces = runCatching { runtime.workspaces() }.getOrDefault(emptyList())
        if (workspaces.isNotEmpty() && workspaces.none { it.id == anchor.targetBotId }) {
            return TimerError.SESSION_MISSING
        }
        return try {
            runtime.deliverReminderForBot(anchor.targetBotId, text, reminder)
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NoSuchElementException) {
            TimerError.SESSION_MISSING
        } catch (_: Exception) {
            TimerError.DELIVERY_FAILED
        }
    }

    private suspend fun timerLoop() {
        while (currentCoroutineContext().isActive) {
            val delivered = try {
                val now = clock.millis()
                val current = readTimers()
                val hasDue = current.any { it.enabled && it.nextRunAt?.let { time -> time <= now } == true }
                if (hasDue) {
                    deliverDue()
                    true
                } else {
                    val next = current.asSequence().filter { it.enabled }.mapNotNull { it.nextRunAt }.minOrNull()
                    val wait = next?.minus(now)?.coerceIn(1L, MAX_TIMER_WAIT_MS) ?: MAX_TIMER_WAIT_MS
                    withTimeoutOrNull(wait) { wake.receive() }
                    false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logError(TAG, "timer iteration failed", error)
                withTimeoutOrNull(MAX_TIMER_WAIT_MS) { wake.receive() }
                false
            }
            if (delivered) continue
        }
    }

    private suspend fun refresh() {
        list()
    }

    private suspend fun readTimers(): List<Timer> = withContext(ioDispatcher) {
        store.list()
    }

    private companion object {
        const val MAX_TIMER_WAIT_MS = 15 * 60 * 1000L
        const val INTENT_SCHEMA_VERSION = 3
        const val FILE_NAME = "delivery-intents.json"
        const val TAG = "TimerService"
        val TRANSIENT_RETRY_DELAYS_MS = longArrayOf(30_000L, 120_000L, 300_000L)
    }
}

private data class DeliveryIntent(
    val dedupeKey: String,
    val timerId: String,
    val targetBotId: String,
    val createdAt: Long,
    val isManualRunNow: Boolean = false,
)

private fun intentFromJson(json: JsonObject): DeliveryIntent = DeliveryIntent(
    dedupeKey = json.requiredIntentString("dedupeKey"),
    timerId = json.requiredIntentString("timerId"),
    targetBotId = json.requiredIntentString("targetBotId"),
    createdAt = json.requiredIntentLong("createdAt"),
    isManualRunNow = (json["isManualRunNow"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false,
)

private fun JsonObject.requiredIntentString(name: String): String =
    (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
        ?: throw IllegalArgumentException("missing intent field: $name")

private fun JsonObject.requiredIntentLong(name: String): Long =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        ?: throw IllegalArgumentException("invalid intent field: $name")

private fun reminderText(group: List<Timer>): Pair<String, String> {
    val first = group.first()
    if (group.size == 1) {
        val text = "[Reminder] ${first.name}\nThis is a reminder you set; it is due now.\n\n${first.prompt}"
        return text to first.name
    }
    val header = "[Reminder] ${group.size} reminders\nThis is a reminder you set; it is due now."
    val body = group.mapIndexed { index, timer ->
        "\n\n${index + 1}. ${timer.name}\n${timer.prompt}"
    }.joinToString("")
    return header + body to "${group.size} reminders"
}
