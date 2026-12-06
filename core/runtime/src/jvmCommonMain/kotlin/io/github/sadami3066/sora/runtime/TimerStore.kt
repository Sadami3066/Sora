package io.github.sadami3066.sora.runtime

import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

data class NewTimer(
    val name: String,
    val prompt: String,
    val trigger: TimerTrigger,
    val enabled: Boolean = true,
    val targetBotId: String = SuperRuntime.SORA_TIMER_TARGET,
    val targetMemberBotRefs: List<String> = emptyList(),
    val idOverride: String? = null,
    val zoneId: String? = null,
    val lastDeliveredAt: Long? = null,
    val createdAt: Long? = null,
)

data class TimerPatch(
    val name: String? = null,
    val prompt: String? = null,
    val trigger: TimerTrigger? = null,
    val enabled: Boolean? = null,
    val targetBotId: String? = null,
    val targetMemberBotRefs: List<String>? = null,
)

private fun normalizeTimerMemberRefs(targetBotId: String, refs: List<String>): List<String> =
    if (!SuperRuntime.isGroupTimerTarget(targetBotId)) {
        emptyList()
    } else {
        refs.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

class TimerStore(
    private val directory: File,
    internal val clock: Clock = Clock.systemDefaultZone(),
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    @Volatile
    private var writesBlocked = false

    private val mutex = Mutex()
    private val file = File(directory, FILE_NAME)
    private val changesFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val changes: SharedFlow<Unit> = changesFlow.asSharedFlow()

    @Volatile
    private var cachedSignature: TimerCacheKey? = null
    private var cachedTimers: List<Timer> = emptyList()
    private var cachedZoneId: String? = null

    internal val loadCount = AtomicInteger()

    suspend fun list(): List<Timer> = mutex.withLock { load() }

    suspend fun create(newTimer: NewTimer): Timer = mutex.withLock {
        val current = load()
        val now = clock.millis()
        val nowZonedTime = nowZoned()
        newTimer.trigger.validationError(nowZonedTime)?.let { error ->
            if (newTimer.enabled || newTimer.trigger !is TimerTrigger.Once) {
                throw IllegalArgumentException(error)
            }
        }
        val cleanTarget = newTimer.targetBotId.trim().ifEmpty { SuperRuntime.SORA_TIMER_TARGET }
        val cleanMembers = normalizeTimerMemberRefs(cleanTarget, newTimer.targetMemberBotRefs)
        val nextRunAt = if (newTimer.enabled) computeNextRunAt(newTimer.trigger) else null
        val created = Timer(
            id = UUID.randomUUID().toString(),
            name = newTimer.name,
            prompt = newTimer.prompt,
            trigger = newTimer.trigger,
            enabled = newTimer.enabled,
            targetBotId = cleanTarget,
            targetMemberBotRefs = cleanMembers,
            nextRunAt = nextRunAt,
            createdAt = now,
            updatedAt = now,
        )
        persist(current + created)
        created
    }

    suspend fun update(id: String, patch: TimerPatch): Timer? = mutex.withLock {
        val current = load()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@withLock null
        val existing = current[index]
        val triggerChanged = patch.trigger != null
        val enabledChanged = patch.enabled != null
        val nextTarget = patch.targetBotId?.trim()?.ifEmpty { null }
        val effectiveTarget = nextTarget ?: existing.targetBotId
        val nextMembers = if (!SuperRuntime.isGroupTimerTarget(effectiveTarget)) {
            emptyList()
        } else {
            patch.targetMemberBotRefs?.let { normalizeTimerMemberRefs(effectiveTarget, it) }
                ?: existing.targetMemberBotRefs
        }
        val targetChanged = nextTarget != null && nextTarget != existing.targetBotId
        val membersChanged = nextMembers != existing.targetMemberBotRefs
        val bindingChanged = targetChanged || membersChanged
        val trigger = patch.trigger ?: existing.trigger
        val enabled = patch.enabled ?: existing.enabled
        val recompute = triggerChanged || enabledChanged || targetChanged
        val nextRunAt = if (recompute) {
            if (enabled) computeNextRunAt(trigger) else null
        } else {
            existing.nextRunAt
        }
        if (recompute) {
            trigger.validationError(nowZoned())?.let { error ->
                if (enabled || trigger !is TimerTrigger.Once) {
                    throw IllegalArgumentException(error)
                }
            }
        }
        val updated = existing.copy(
            name = patch.name ?: existing.name,
            prompt = patch.prompt ?: existing.prompt,
            trigger = trigger,
            enabled = enabled,
            targetBotId = effectiveTarget,
            targetMemberBotRefs = nextMembers,
            nextRunAt = nextRunAt,
            lastError = if (patch.enabled == true || bindingChanged) null else existing.lastError,
            updatedAt = clock.millis(),
        )
        persist(current.toMutableList().also { it[index] = updated })
        updated
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        val current = load()
        val remaining = current.filterNot { it.id == id }
        if (remaining.size == current.size) return@withLock false
        persist(remaining)
        true
    }

    suspend fun markDelivered(id: String, at: Long): Timer? = mutex.withLock {
        val current = load()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@withLock null
        val existing = current[index]
        val once = existing.trigger is TimerTrigger.Once
        val updated = existing.copy(
            enabled = if (once) false else existing.enabled,
            nextRunAt = if (once) null else nextRunAtAfter(existing.trigger, at),
            lastDeliveredAt = at,
            lastError = null,
            updatedAt = at,
        )
        persist(current.toMutableList().also { it[index] = updated })
        updated
    }

    suspend fun markDeliveryDeferred(
        id: String,
        error: TimerError,
        retryAt: Long,
        at: Long,
    ): Timer? = mutex.withLock {
        val current = load()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@withLock null
        val existing = current[index]
        val updated = existing.copy(
            enabled = true,
            nextRunAt = retryAt,
            lastError = error,
            updatedAt = at,
        )
        persist(current.toMutableList().also { it[index] = updated })
        updated
    }

    suspend fun markDeliveryFailed(id: String, error: TimerError, at: Long): Timer? = mutex.withLock {
        val current = load()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@withLock null
        val existing = current[index]
        val once = existing.trigger is TimerTrigger.Once
        val updated = existing.copy(
            enabled = if (once) false else existing.enabled,
            nextRunAt = if (once) null else nextRunAtAfter(existing.trigger, at),
            lastError = error,
            updatedAt = at,
        )
        persist(current.toMutableList().also { it[index] = updated })
        updated
    }

    suspend fun markRunNow(id: String, at: Long, error: TimerError? = null): Timer? = mutex.withLock {
        val current = load()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return@withLock null
        val existing = current[index]
        val updated = existing.copy(
            lastDeliveredAt = if (error == null) at else existing.lastDeliveredAt,
            lastError = error,
            updatedAt = at,
        )
        persist(current.toMutableList().also { it[index] = updated })
        updated
    }

    suspend fun deleteByTarget(targetBotId: String): Boolean = mutex.withLock {
        val current = load()
        val remaining = current.filterNot { it.targetBotId == targetBotId }
        if (remaining.size == current.size) return@withLock false
        persist(remaining)
        true
    }

    suspend fun disableByTarget(targetBotId: String): Boolean =
        disableByTargets { it == targetBotId }

    suspend fun disableByTargets(predicate: (String) -> Boolean): Boolean = mutex.withLock {
        val current = load()
        val now = clock.millis()
        val updated = current.map { timer ->
            if (predicate(timer.targetBotId) && timer.enabled) {
                timer.copy(enabled = false, nextRunAt = null, updatedAt = now)
            } else {
                timer
            }
        }
        if (updated == current) return@withLock false
        persist(updated)
        true
    }

    suspend fun deleteByTargets(predicate: (String) -> Boolean): Boolean = mutex.withLock {
        val current = load()
        val remaining = current.filterNot { predicate(it.targetBotId) }
        if (remaining.size == current.size) return@withLock false
        persist(remaining)
        true
    }

    suspend fun replaceMatchingTargets(predicate: (String) -> Boolean, replacements: List<NewTimer>) = mutex.withLock {
        val current = load()
        val preserved = current.filterNot { predicate(it.targetBotId) }
        val now = clock.millis()
        val currentZone = zoneProvider()
        val nowZonedTime = nowZoned()
        val nextList = ArrayList<Timer>(preserved.size + replacements.size)
        nextList += preserved
        for (item in replacements) {
            if (!predicate(item.targetBotId)) continue
            val cleanTarget = item.targetBotId.trim().ifEmpty { SuperRuntime.SORA_TIMER_TARGET }
            val cleanMembers = normalizeTimerMemberRefs(cleanTarget, item.targetMemberBotRefs)
            val validationErr = item.trigger.validationError(nowZonedTime)
            val effectiveEnabled = if (validationErr != null) {
                false
            } else {
                item.enabled
            }
            val effectiveZone = item.zoneId?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                ?: currentZone
            val nextRunAt = if (effectiveEnabled) {
                item.trigger.nextRun(ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), effectiveZone))
                    ?.toInstant()?.toEpochMilli()
            } else {
                null
            }
            nextList += Timer(
                id = item.idOverride?.trim()?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString(),
                name = item.name,
                prompt = item.prompt,
                trigger = item.trigger,
                enabled = effectiveEnabled,
                targetBotId = cleanTarget,
                targetMemberBotRefs = cleanMembers,
                nextRunAt = nextRunAt,
                lastDeliveredAt = item.lastDeliveredAt,
                createdAt = item.createdAt?.takeIf { it > 0L } ?: now,
                updatedAt = now,
            )
        }
        persist(nextList)
    }

    suspend fun pruneGroupMemberRefs(groupId: String, remainingMemberRefs: List<String>): Boolean = mutex.withLock {
        val target = SuperRuntime.groupTimerTarget(groupId)
        val allowed = remainingMemberRefs.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val current = load()
        val now = clock.millis()
        var changed = false
        val next = current.map { timer ->
            if (timer.targetBotId == target && timer.targetMemberBotRefs.isNotEmpty()) {
                val filtered = timer.targetMemberBotRefs.filter { it in allowed }
                if (filtered != timer.targetMemberBotRefs) {
                    changed = true
                    val stillEnabled = timer.enabled && filtered.isNotEmpty()
                    timer.copy(
                        targetMemberBotRefs = filtered,
                        enabled = stillEnabled,
                        nextRunAt = if (stillEnabled) timer.nextRunAt else null,
                        updatedAt = now,
                    )
                } else {
                    timer
                }
            } else {
                timer
            }
        }
        if (!changed) return@withLock false
        persist(next)
        true
    }

    suspend fun recomputeTargetsIfZoneChanged(): Boolean = mutex.withLock {
        val current = load()
        val currentZone = zoneProvider()
        val storedZone = cachedZoneId ?: return@withLock false
        if (storedZone == currentZone.id) return@withLock false
        val updated = recomputeList(current, clock.millis(), currentZone)
        persist(updated)
        true
    }

    suspend fun recomputeTargets(): Unit = mutex.withLock {
        val current = load()
        val updated = recomputeList(current, clock.millis(), zoneProvider())
        if (updated != current) persist(updated)
    }

    private fun recomputeList(current: List<Timer>, nowMillis: Long, zone: ZoneId): List<Timer> {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        return current.map { timer ->
            if (!timer.enabled) {
                if (timer.nextRunAt == null) timer else timer.copy(nextRunAt = null, updatedAt = nowMillis)
            } else {
                val next = timer.trigger.nextRun(now)?.toInstant()?.toEpochMilli()
                val missedOnce = next == null && timer.trigger is TimerTrigger.Once
                if (missedOnce) {
                    if (timer.lastDeliveredAt != null) {
                        timer
                    } else {
                        val original = onceTriggerAt(timer.trigger, zone)
                        if (timer.nextRunAt == original) {
                            timer
                        } else {
                            timer.copy(nextRunAt = original, updatedAt = nowMillis)
                        }
                    }
                } else if (next == timer.nextRunAt) {
                    timer
                } else {
                    timer.copy(nextRunAt = next, updatedAt = nowMillis)
                }
            }
        }
    }

    private fun nowZoned(): ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clock.millis()), zoneProvider())

    private fun onceTriggerAt(trigger: TimerTrigger.Once, zone: ZoneId): Long =
        ZonedDateTime.of(trigger.date, trigger.time, zone).toInstant().toEpochMilli()

    private fun computeNextRunAt(trigger: TimerTrigger, now: ZonedDateTime = nowZoned()): Long? =
        trigger.nextRun(now)?.toInstant()?.toEpochMilli()

    private fun nextRunAtAfter(trigger: TimerTrigger, at: Long): Long? =
        trigger.nextRun(ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), zoneProvider()))
            ?.toInstant()
            ?.toEpochMilli()

    private fun load(): List<Timer> {
        loadCount.incrementAndGet()
        val signature = currentSignature()
        if (!signature.exists) {
            cachedSignature = signature
            cachedTimers = emptyList()
            cachedZoneId = null
            return emptyList()
        }
        if (cachedSignature == signature) {
            return cachedTimers
        }
        val text: String = runCatching { file.readText() }.getOrElse { error ->
            return discardCorrupt("failed to read timer data", error)
        }
        if (text.isBlank()) {
            cachedSignature = signature
            cachedTimers = emptyList()
            cachedZoneId = null
            return emptyList()
        }
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return discardCorrupt("timer data is not a valid JSON object")
        val version = (root["schemaVersion"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            ?: return discardCorrupt("timer data is missing schemaVersion")
        if (version != SCHEMA_VERSION) {
            return discardCorrupt("unsupported schemaVersion: $version")
        }
        val storedZoneId = (root[ZONE_ID_KEY] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val entries = root[ENTRIES_KEY] as? JsonArray
            ?: return discardCorrupt("timer data is missing $ENTRIES_KEY")
        val timers = mutableListOf<Timer>()
        var corruptEntries = 0
        entries.forEach { element ->
            runCatching {
                timerFromJsonObject(
                    element as? JsonObject ?: throw CorruptTimerDataException("timer entry is not an object"),
                )
            }.onSuccess { timers += it }.onFailure { corruptEntries += 1 }
        }
        if (corruptEntries > 0) {
            logWarn(TAG, "$corruptEntries corrupt timer entries skipped")
            if (backup(CORRUPT_BACKUP_FILE_NAME)) runCatching { persist(timers) } else blockWrites()
        } else {
            cachedSignature = signature
            cachedTimers = timers.toList()
            cachedZoneId = storedZoneId
        }
        return timers
    }

    private fun currentSignature(): TimerCacheKey =
        if (!file.exists()) {
            TimerCacheKey(exists = false, lastModified = 0L, length = 0L)
        } else {
            TimerCacheKey(exists = true, lastModified = file.lastModified(), length = file.length())
        }

    private data class TimerCacheKey(
        val exists: Boolean,
        val lastModified: Long,
        val length: Long,
    )

    private fun discardCorrupt(message: String, error: Throwable? = null): List<Timer> {
        logWarn(TAG, message, error)
        if (backup(CORRUPT_BACKUP_FILE_NAME)) {
            runCatching { persist(emptyList()) }.onFailure { blockWrites() }
        } else {
            blockWrites()
        }
        return emptyList()
    }

    private fun blockWrites() {
        writesBlocked = true
        logError(TAG, "failed to back up timer data; writes are suspended to keep the original file")
    }

    private fun backup(name: String): Boolean {
        val current = runCatching { file.readBytes() }.getOrNull() ?: return false
        val base = File(directory, name)
        if (base.isFile && runCatching { base.readBytes().contentEquals(current) }.getOrDefault(false)) {
            return true
        }
        val target = if (!base.exists()) base else uniqueBackup(base)
        val temp = File(directory, "${target.name}.tmp")
        val copied = runCatching {
            temp.writeBytes(current)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = false)
                temp.delete()
            }
        }.isSuccess
        if (copied) return true
        runCatching { temp.delete() }
        return runCatching { file.renameTo(target) }.getOrDefault(false)
    }

    private fun uniqueBackup(base: File): File {
        var index = 1
        while (true) {
            val candidate = File(base.parentFile, "${base.name}-$index")
            if (!candidate.exists()) return candidate
            index += 1
        }
    }

    private fun persist(timers: List<Timer>) {
        if (writesBlocked) {
            throw IllegalStateException("failed to back up timer data; writes are suspended")
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("cannot create timer directory: ${directory.absolutePath}")
        }
        val zoneId = zoneProvider().id
        val root = buildJsonObject {
            put("schemaVersion", SCHEMA_VERSION)
            put(ZONE_ID_KEY, zoneId)
            putJsonArray("timers") { timers.forEach { add(it.toJsonObject()) } }
        }
        AtomicFileIo.writeTextAtomicallySync(file, root.toString())
        cachedTimers = timers.toList()
        cachedZoneId = zoneId
        cachedSignature = currentSignature()
        changesFlow.tryEmit(Unit)
    }

    companion object {
        const val SCHEMA_VERSION = 4
        private const val ENTRIES_KEY = "timers"
        private const val ZONE_ID_KEY = "zoneId"
        private const val CORRUPT_BACKUP_FILE_NAME = "timers.json.corrupt"
        private const val FILE_NAME = "timers.json"
        private const val DIRECTORY_NAME = "timers"
        private const val TAG = "TimerStore"

        fun prepareDataDirectory(baseDirectory: File): File = File(baseDirectory, DIRECTORY_NAME)
    }
}
