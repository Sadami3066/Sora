package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.ai.RunSignal
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Human authorization hub for guarded tool executions with optional crash-safe persistence
 * for session-scoped grants and interrupted pending approvals.
 * Intentionally separated from [QuestionCenter] so tool permissions are never
 * handled through user-question cards or escalated to autonomous LLMs.
 */
class ToolApprovalCenter(
    private val directory: File? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val pendingState = MutableStateFlow<List<PendingToolApproval>>(emptyList())
    private val interruptedState = MutableStateFlow<List<PendingToolApproval>>(emptyList())
    private val waiters = mutableMapOf<String, WaiterEntry>()
    private val sessionGrants = ConcurrentHashMap<String, MutableMap<String, Long>>()
    private val stateFile: File? = directory?.let { File(it, FILE_NAME) }

    private data class WaiterEntry(
        val approval: PendingToolApproval,
        val deferred: CompletableDeferred<ToolApprovalOutcome>,
    )

    val pending: StateFlow<List<PendingToolApproval>> = pendingState.asStateFlow()
    val interrupted: StateFlow<List<PendingToolApproval>> = interruptedState.asStateFlow()

    init {
        loadFromDisk()
    }

    suspend fun requestApproval(
        sessionId: String,
        toolCallId: String,
        toolName: String,
        riskLevel: ToolRiskLevel,
        reason: ToolApprovalReason,
        command: String? = null,
        path: String? = null,
        workspaceRoot: String? = null,
        detail: String,
        signal: RunSignal? = null,
        timeoutMs: Long = DEFAULT_APPROVAL_TIMEOUT_MS,
    ): ToolApprovalOutcome {
        if (signal?.isAborted == true) {
            return ToolApprovalOutcome.Cancelled
        }
        val grantKey = grantKey(riskLevel, reason, toolName)
        if (riskLevel != ToolRiskLevel.DESTRUCTIVE && hasSessionGrant(sessionId, grantKey)) {
            return ToolApprovalOutcome.Approved
        }

        val approvalId = UUID.randomUUID().toString()
        val entry = PendingToolApproval(
            id = approvalId,
            sessionId = sessionId,
            toolCallId = toolCallId,
            toolName = toolName,
            riskLevel = riskLevel,
            reason = reason,
            command = command,
            path = path,
            workspaceRoot = workspaceRoot,
            detail = detail,
            createdAt = clock(),
        )
        val deferred = CompletableDeferred<ToolApprovalOutcome>()
        synchronized(lock) {
            waiters[approvalId] = WaiterEntry(entry, deferred)
            pendingState.value = pendingState.value + entry
            persistLocked()
        }
        val unsubscribe = signal?.onAbort { cancel(approvalId) }
        return try {
            if (signal?.isAborted == true) {
                cancel(approvalId)
            }
            val outcome = if (timeoutMs > 0L) {
                withTimeoutOrNull(timeoutMs) { deferred.await() }
            } else {
                deferred.await()
            }
            if (outcome != null) {
                outcome
            } else {
                synchronized(lock) { waiters.remove(approvalId) }
                val minutes = (timeoutMs / 60_000L).coerceAtLeast(1L)
                ToolApprovalOutcome.Denied("Approval timed out after $minutes minute(s) without confirmation.")
            }
        } finally {
            unsubscribe?.invoke()
            removePending(approvalId)
        }
    }

    fun resolve(approvalId: String, decision: ToolApprovalDecision, note: String? = null): Boolean {
        val entry = synchronized(lock) { waiters.remove(approvalId) } ?: return false
        removePending(approvalId)
        val outcome = when (decision) {
            ToolApprovalDecision.ALLOW_ONCE -> ToolApprovalOutcome.Approved
            ToolApprovalDecision.ALLOW_SESSION -> {
                if (entry.approval.riskLevel != ToolRiskLevel.DESTRUCTIVE) {
                    grantForSession(entry.approval.sessionId, entry.approval.riskLevel, entry.approval.reason, entry.approval.toolName)
                }
                ToolApprovalOutcome.Approved
            }
            ToolApprovalDecision.DENY -> ToolApprovalOutcome.Denied(note?.trim()?.takeIf { it.isNotEmpty() })
        }
        entry.deferred.complete(outcome)
        return true
    }

    /**
     * Resolves an interrupted approval card recovered from a previous process crash.
     * Records an [ToolApprovalDecision.ALLOW_SESSION] grant when selected and removes the
     * interrupted entry so the caller can immediately resume the session.
     */
    fun resolveInterrupted(approvalId: String, decision: ToolApprovalDecision): PendingToolApproval? {
        val entry = synchronized(lock) {
            val found = interruptedState.value.firstOrNull { it.id == approvalId } ?: return null
            interruptedState.value = interruptedState.value.filterNot { it.id == approvalId }
            if (decision == ToolApprovalDecision.ALLOW_SESSION && found.riskLevel != ToolRiskLevel.DESTRUCTIVE) {
                recordGrantLocked(found.sessionId, grantKey(found.riskLevel, found.reason, found.toolName))
            }
            persistLocked()
            found
        }
        return entry
    }

    fun dismissInterrupted(sessionId: String) {
        synchronized(lock) {
            if (interruptedState.value.none { it.sessionId == sessionId }) return
            interruptedState.value = interruptedState.value.filterNot { it.sessionId == sessionId }
            persistLocked()
        }
    }

    fun cancel(approvalId: String) {
        val entry = synchronized(lock) { waiters.remove(approvalId) } ?: return
        removePending(approvalId)
        entry.deferred.complete(ToolApprovalOutcome.Cancelled)
    }

    fun cancelForSession(sessionId: String) {
        val ids = synchronized(lock) {
            waiters.values.filter { it.approval.sessionId == sessionId }.map { it.approval.id }
        }
        ids.forEach(::cancel)
    }

    fun clearSessionGrants(sessionId: String) {
        synchronized(lock) {
            if (sessionGrants.remove(sessionId) != null) {
                persistLocked()
            }
        }
    }

    private fun grantForSession(
        sessionId: String,
        riskLevel: ToolRiskLevel,
        reason: ToolApprovalReason,
        toolName: String,
    ) {
        synchronized(lock) {
            recordGrantLocked(sessionId, grantKey(riskLevel, reason, toolName))
            persistLocked()
        }
    }

    private fun recordGrantLocked(sessionId: String, key: String) {
        val expiresAt = clock() + SESSION_GRANT_TTL_MS
        sessionGrants.computeIfAbsent(sessionId) { ConcurrentHashMap() }[key] = expiresAt
    }

    private fun hasSessionGrant(sessionId: String, grantKey: String): Boolean {
        val grants = sessionGrants[sessionId] ?: return false
        val expiresAt = grants[grantKey] ?: return false
        if (expiresAt < clock()) {
            grants.remove(grantKey)
            return false
        }
        return true
    }

    private fun grantKey(riskLevel: ToolRiskLevel, reason: ToolApprovalReason, toolName: String): String =
        "${riskLevel.wire}:${reason.wire}:$toolName"

    private fun removePending(approvalId: String) {
        synchronized(lock) {
            waiters.remove(approvalId)
            val next = pendingState.value.filterNot { it.id == approvalId }
            if (next.size != pendingState.value.size) {
                pendingState.value = next
                persistLocked()
            }
        }
    }

    private fun persistLocked() {
        val target = stateFile ?: return
        val now = clock()
        val root = buildJsonObject {
            put("schemaVersion", SCHEMA_VERSION)
            putJsonArray("grants") {
                sessionGrants.forEach { (sessionId, keys) ->
                    keys.forEach { (key, expiresAt) ->
                        if (expiresAt >= now) {
                            add(
                                buildJsonObject {
                                    put("sessionId", sessionId)
                                    put("key", key)
                                    put("expiresAt", expiresAt)
                                },
                            )
                        }
                    }
                }
            }
            putJsonArray("pending") {
                (pendingState.value + interruptedState.value)
                    .distinctBy { it.id }
                    .forEach { add(it.toJsonObject()) }
            }
        }
        runCatching { AtomicFileIo.writeTextAtomicallySync(target, root.toString()) }
            .onFailure { logWarn(TAG, "failed to persist tool approvals", it) }
    }

    private fun loadFromDisk() {
        val target = stateFile ?: return
        if (!target.isFile) return
        val text = runCatching { target.readText() }.getOrNull() ?: return
        if (text.isBlank()) return
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: run {
            AtomicFileIo.quarantineCorruptFile(target)
            return
        }
        val version = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull
        if (version != SCHEMA_VERSION) {
            AtomicFileIo.quarantineCorruptFile(target)
            return
        }
        val now = clock()
        (root["grants"] as? JsonArray)?.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val sessionId = (obj["sessionId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@forEach
            val key = (obj["key"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
            val expiresAt = (obj["expiresAt"] as? JsonPrimitive)?.longOrNull ?: return@forEach
            if (expiresAt >= now) {
                sessionGrants.computeIfAbsent(sessionId) { ConcurrentHashMap() }[key] = expiresAt
            }
        }
        val leftovers = (root["pending"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            runCatching { pendingApprovalFromJson(obj) }.getOrNull()
        }.orEmpty()
        if (leftovers.isNotEmpty()) {
            interruptedState.value = leftovers
        }
    }

    companion object {
        private const val TAG = "ToolApprovalCenter"
        private const val SCHEMA_VERSION = 1
        private const val FILE_NAME = "approvals.json"
        const val DEFAULT_APPROVAL_TIMEOUT_MS = 10 * 60 * 1000L
        const val SESSION_GRANT_TTL_MS = 24 * 60 * 60 * 1000L
    }
}

private fun PendingToolApproval.toJsonObject(): JsonObject = buildJsonObject {
    put("id", id)
    put("sessionId", sessionId)
    put("toolCallId", toolCallId)
    put("toolName", toolName)
    put("riskLevel", riskLevel.wire)
    put("reason", reason.wire)
    command?.let { put("command", it) }
    path?.let { put("path", it) }
    workspaceRoot?.let { put("workspaceRoot", it) }
    put("detail", detail)
    put("createdAt", createdAt)
}

private fun pendingApprovalFromJson(json: JsonObject): PendingToolApproval {
    val riskRaw = (json["riskLevel"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val reasonRaw = (json["reason"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val risk = ToolRiskLevel.entries.firstOrNull { it.wire == riskRaw || it.name == riskRaw }
        ?: ToolRiskLevel.STANDARD
    val reason = ToolApprovalReason.entries.firstOrNull { it.wire == reasonRaw || it.name == reasonRaw }
        ?: ToolApprovalReason.COMMAND_EXECUTION
    return PendingToolApproval(
        id = (json["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: error("missing id"),
        sessionId = (json["sessionId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: error("missing sessionId"),
        toolCallId = (json["toolCallId"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        toolName = (json["toolName"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: error("missing toolName"),
        riskLevel = risk,
        reason = reason,
        command = (json["command"] as? JsonPrimitive)?.contentOrNull,
        path = (json["path"] as? JsonPrimitive)?.contentOrNull,
        workspaceRoot = (json["workspaceRoot"] as? JsonPrimitive)?.contentOrNull,
        detail = (json["detail"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        createdAt = (json["createdAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
    )
}
