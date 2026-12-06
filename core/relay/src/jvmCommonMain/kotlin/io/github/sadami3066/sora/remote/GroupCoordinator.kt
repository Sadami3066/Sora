package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.GroupPromptRemoteResult
import io.github.sadami3066.sora.data.relay.GroupRelayGateway
import io.github.sadami3066.sora.data.relay.GroupRelayPushEvent
import io.github.sadami3066.sora.data.relay.RelayException
import io.github.sadami3066.sora.data.relay.RelayFrames
import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import io.github.sadami3066.sora.data.relay.RouteImagePart
import io.github.sadami3066.sora.data.relay.computeFileSha256
import io.github.sadami3066.sora.data.relay.isInsideOrEqualCanonicalDir
import io.github.sadami3066.sora.data.relay.resolveCanonicalWithAncestor
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.BotDispatchStarted
import io.github.sadami3066.sora.runtime.BotDispatchTurnResult
import io.github.sadami3066.sora.runtime.CAPABILITIES_NOTICE_CUSTOM_TYPE
import io.github.sadami3066.sora.runtime.GroupAttachmentMeta
import io.github.sadami3066.sora.runtime.GroupDispatchMode
import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupLifecycleEventKind
import io.github.sadami3066.sora.runtime.GroupLifecycleNotice
import io.github.sadami3066.sora.runtime.GroupLocalAttachment
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupOutboxOp
import io.github.sadami3066.sora.runtime.GroupOutboxOpKind
import io.github.sadami3066.sora.runtime.GroupOutboxStore
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupReplyQuestion
import io.github.sadami3066.sora.runtime.GroupReplyStatus
import io.github.sadami3066.sora.runtime.GroupRuntimeEvent
import io.github.sadami3066.sora.runtime.GroupStore
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.GROUP_LIFECYCLE_NOTICE_CUSTOM_TYPE
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.TurnSource
import io.github.sadami3066.sora.runtime.toGroupReplyQuestion
import io.github.sadami3066.sora.sdk.coding.tools.CodingTool
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class GroupBotTarget(
    val botRef: String,
    val botId: String,
    val botName: String,
    val botAvatar: String? = null,
    val deviceId: String,
    val deviceName: String = "",
    val isLocal: Boolean,
    val isHome: Boolean = false,
    val online: Boolean = true,
    val cwd: String = "",
)

/**
 * Coordinates cross-device project Groups: membership & settings sync, non-blocking fan-out,
 * @mention targeting, explicit dispatchId/runId correlation, owner-side monotonic Relay sync,
 * durable offline outbox replay, and Group prompt context.
 */
class GroupCoordinator(
    private val scope: CoroutineScope,
    private val groupStore: GroupStore,
    private val runtimeHost: AgentRuntime,
    private val questionCenter: QuestionCenter,
    private val botsProvider: () -> List<GroupBotTarget>,
    private val selfDeviceIdProvider: () -> String,
    private val selfDeviceNameProvider: () -> String = { "" },
    private val relayGateway: GroupRelayGateway? = null,
    private val remoteTransport: RemoteAgentTransport? = null,
    private val remoteFileClient: RemoteFileClient? = null,
    private val deviceNameProvider: (String) -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val outboxStore: GroupOutboxStore = GroupOutboxStore(groupStore.storageDir, clock),
    private val stagingCacheDir: File = File(groupStore.storageDir, "_transfer_cache"),
    private val registerPresentedArtifact: ((botId: String, path: String, mime: String?, name: String?, cwd: String?) -> Pair<String, Long>?)? = null,
    private val onDeleteGroupTimers: (suspend (groupId: String) -> Unit)? = null,
    private val onPruneGroupTimerMembers: (suspend (groupId: String, remainingMemberRefs: List<String>) -> Unit)? = null,
) {
    private val groupsState = MutableStateFlow<List<ProjectGroup>>(emptyList())
    val groups: StateFlow<List<ProjectGroup>> = groupsState.asStateFlow()

    private val eventsFlow = MutableSharedFlow<GroupRuntimeEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<GroupRuntimeEvent> = eventsFlow.asSharedFlow()

    private val trackerMutex = Mutex()
    private val groupSnapshotMutex = Mutex()
    private val retryReplyMutex = Mutex()
    private val replySyncLock = Any()
    private val pendingByDispatchId = HashMap<String, TrackedGroupTurn>()
    private val activeByRunId = HashMap<String, TrackedGroupTurn>()
    private val outboxFlushMutex = Mutex()

    private val dirtySyncReplies = ConcurrentHashMap<String, GroupReply>()
    private val activeSyncJobs = ConcurrentHashMap<String, Job>()
    private val trailingDeltaSyncJobs = ConcurrentHashMap<String, Job>()
    private val lastRelaySyncAt = ConcurrentHashMap<String, Long>()
    private val lastLocalDeltaPersistAt = ConcurrentHashMap<String, Long>()
    private val deviceStagingRootCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var outboxRetryJob: Job? = null

    private val cardJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    init {
        scope.launch {
            groupsState.value = runCatching { groupStore.listGroups() }.getOrDefault(emptyList())
        }
        observeRelayPushEvents()
        observeDispatchStarted()
        observeRuntimeEvents()
        observeDispatchResults()
        observeQuestions()
    }

    suspend fun reconcileStaleRepliesOnStartup() {
        val selfDeviceId = selfDeviceIdProvider().trim()
        if (selfDeviceId.isEmpty()) return
        val aborted = runCatching {
            groupStore.markStaleLocalRepliesAborted(
                selfDeviceId = selfDeviceId,
                now = clock(),
                reason = "Interrupted by restart",
            )
        }.getOrDefault(emptyList())
        for (reply in aborted) {
            emitControl(GroupRuntimeEvent.ReplyUpdated(reply.groupId, reply.messageId, reply))
            enqueueRelayReplySync(reply)
        }
    }

    private fun observeRelayPushEvents() {
        val gateway = relayGateway ?: return
        scope.launch {
            gateway.relayGroupPushEvents.collect { push ->
                when (push) {
                    is GroupRelayPushEvent.RelayOnline -> scope.launch { onRelayOnline(push.groups) }
                    is GroupRelayPushEvent.GroupsSynced -> {
                        val pendingStructural = pendingStructuralGroupIds()
                        applyExternalGroupsSnapshot(push.groups, preservePendingGroupIds = pendingStructural)
                    }
                    is GroupRelayPushEvent.MessageChanged -> {
                        val stored = groupStore.appendOrMergeMessage(push.message)
                        emitPreviewIfChanged(stored.groupId)
                        emitControl(GroupRuntimeEvent.MessageAdded(stored.groupId, stored))
                    }
                    is GroupRelayPushEvent.ReplyChanged -> {
                        val stored = groupStore.upsertReply(push.reply) ?: return@collect
                        if (stored.text.isNotBlank()) emitPreviewIfChanged(stored.groupId)
                        emitControl(GroupRuntimeEvent.ReplyUpdated(stored.groupId, stored.messageId, stored))
                    }
                }
            }
        }
    }

    private fun observeDispatchStarted() {
        scope.launch {
            runtimeHost.dispatchStarted.collect { started ->
                if (started.source != TurnSource.GROUP) return@collect
                promotePendingDispatch(started.dispatchId, started.runId, started.sessionId)
            }
        }
    }

    private fun observeRuntimeEvents() {
        scope.launch {
            runtimeHost.events.collect { sessionEvent ->
                when (val event = sessionEvent.event) {
                    is RuntimeEvent.TurnInjected -> {
                        val dispatchId = event.dispatchId
                        if (event.source == TurnSource.GROUP && !dispatchId.isNullOrBlank()) {
                            promotePendingDispatch(dispatchId, event.runId, sessionEvent.sessionId)
                        }
                    }
                    is RuntimeEvent.RunStarted -> handleRunStarted(event.runId)
                    is RuntimeEvent.ActivityChanged -> handleActivityChanged(event.runId, event.activity)
                    is RuntimeEvent.ToolStarted -> handleToolStarted(event.runId, event.name)
                    is RuntimeEvent.TextDelta -> handleTextDelta(event.runId, event.text)
                    is RuntimeEvent.ToolFinished -> handleToolFinished(event.runId, event)
                    is RuntimeEvent.PluginCustomMessage -> handleCustomMessage(event.runId, event)
                    is RuntimeEvent.RunFinished -> handleRunFinished(event.runId, event)
                    is RuntimeEvent.RunFailed -> handleRunFailed(event.runId, event)
                    is RuntimeEvent.ReasoningDelta,
                    is RuntimeEvent.ToolCallStarted,
                    -> Unit // Thinking & raw tool args are hidden in Group timeline
                    else -> Unit
                }
            }
        }
    }

    private fun observeDispatchResults() {
        scope.launch {
            runtimeHost.dispatchResults.collect { result ->
                if (result.source != TurnSource.GROUP) return@collect
                handleDispatchTurnResult(result)
            }
        }
    }

    private fun observeQuestions() {
        scope.launch {
            questionCenter.pending.collect { pendingList ->
                val bySession = pendingList.groupBy { it.sessionId }
                val updates = mutableListOf<GroupReply>()
                trackerMutex.withLock {
                    for (active in activeByRunId.values) {
                        val match = bySession[active.sessionId]?.lastOrNull()
                        val nextQuestion: GroupReplyQuestion? = match?.toGroupReplyQuestion()
                        if (active.pendingQuestion != nextQuestion) {
                            active.pendingQuestion = nextQuestion
                            updates += active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
                        }
                    }
                }
                for (reply in updates) {
                    persistAndEmitReply(reply, syncRelayImmediate = true)
                }
            }
        }
    }

    suspend fun listGroups(): List<ProjectGroup> {
        val current = groupStore.listGroups()
        groupsState.value = current
        return current
    }

    suspend fun getGroup(groupId: String): ProjectGroup? = groupStore.getGroup(groupId)

    suspend fun deliverScheduledReminder(
        groupId: String,
        targetMemberBotRefs: List<String>,
        text: String,
    ): Boolean {
        val group = groupStore.getGroup(groupId) ?: return false
        if (group.memberBotRefs.isEmpty()) return false
        val canonicalMembers = group.memberBotRefs.map(::canonicalizeRef).toSet()
        val effectiveTargets = if (targetMemberBotRefs.isEmpty()) {
            emptyList()
        } else {
            val filtered = targetMemberBotRefs
                .map(::canonicalizeRef)
                .distinct()
                .filter { it in canonicalMembers }
            if (filtered.isEmpty()) return false
            filtered
        }
        sendMessage(
            groupId = group.id,
            text = text,
            targetBotRefs = effectiveTargets,
            mode = GroupDispatchMode.QUEUE,
        )
        return true
    }

    suspend fun hasBotParticipated(groupId: String, botRef: String): Boolean =
        groupStore.hasBotReply(groupId, canonicalizeRef(botRef)) || groupStore.hasBotReply(groupId, botRef)

    suspend fun onRelayOnline(remoteSnapshot: List<ProjectGroup>? = null): List<ProjectGroup> {
        val gateway = relayGateway ?: return listGroups()
        if (!gateway.isRelayGroupsOnline()) return listGroups()
        val flushResult = flushOutbox()
        val fetched = if (flushResult.flushedAny || remoteSnapshot == null) {
            gateway.fetchGroupsRemote() ?: remoteSnapshot
        } else {
            remoteSnapshot
        }
        if (fetched != null) {
            val preserve = if (flushResult.clean) emptySet() else pendingStructuralGroupIds()
            applyExternalGroupsSnapshot(fetched, preservePendingGroupIds = preserve)
            return groupsState.value
        }
        return listGroups()
    }

    suspend fun syncGroupsFromRelay(): List<ProjectGroup> = onRelayOnline(null)

    suspend fun onRelaySignedOut() {
        outboxRetryJob?.cancel()
        outboxRetryJob = null
        synchronized(replySyncLock) {
            dirtySyncReplies.clear()
            activeSyncJobs.values.forEach { it.cancel() }
            activeSyncJobs.clear()
        }
        trailingDeltaSyncJobs.values.forEach { it.cancel() }
        trailingDeltaSyncJobs.clear()
        deviceStagingRootCache.clear()

        val (pendingToCancel, activeBotsToStop) = trackerMutex.withLock {
            val pending = pendingByDispatchId.values.map { it.botId to it.dispatchId }
            val activeBots = activeByRunId.values.map { it.botId }.distinct()
            pendingByDispatchId.clear()
            activeByRunId.clear()
            pending to activeBots
        }
        for ((botId, dispatchId) in pendingToCancel) {
            runCatching { runtimeHost.cancelQueuedDispatch(botId, dispatchId) }
        }
        for (botId in activeBotsToStop) {
            runCatching { runtimeHost.stopBot(botId, cancelQueuedDispatches = false) }
        }

        val prevGroups = groupSnapshotMutex.withLock {
            val prev = groupStore.listGroups()
            outboxStore.clearAll()
            groupStore.clearAll()
            groupsState.value = emptyList()
            emitControl(GroupRuntimeEvent.GroupsChanged(emptyList()))
            reconfigureAffectedLocalBots(prev, emptyList())
            prev
        }
        if (prevGroups.isNotEmpty()) {
            // Best-effort local cleanup only; Relay timers remain server/account-scoped.
        }
    }

    suspend fun onDeviceRemoved(deviceId: String) {
        val cleanId = deviceId.trim()
        if (cleanId.isEmpty() || cleanId == selfDeviceIdProvider()) return
        deviceStagingRootCache.remove(cleanId)
        synchronized(replySyncLock) {
            val prefix = "bot:$cleanId:"
            dirtySyncReplies.entries.removeIf { (_, r) -> r.deviceId == cleanId || r.botRef.startsWith(prefix) }
        }
        val (prevGroups, nextGroups, offlineReplies, shrunkGroups) = groupSnapshotMutex.withLock {
            val updatedReplies = runCatching { groupStore.markDeviceRepliesOffline(cleanId, clock()) }.getOrDefault(emptyList())
            val prev = groupStore.listGroups()
            val next = groupStore.stripRemovedDeviceFromGroups(cleanId, clock())
            groupsState.value = next
            val shrunk = next.filter { gNext ->
                val gPrev = prev.firstOrNull { it.id == gNext.id }
                gPrev != null && gNext.memberBotRefs.size < gPrev.memberBotRefs.size
            }
            if (next != prev) {
                emitControl(GroupRuntimeEvent.GroupsChanged(next))
                val prevNorm = prev.map(::normalizeGroupForDiff)
                val nextNorm = next.map(::normalizeGroupForDiff)
                emitLifecycleNoticesForDiff(prevNorm, nextNorm)
                reconfigureAffectedLocalBots(prev, next)
            }
            OnDeviceRemovedResult(prev, next, updatedReplies, shrunk)
        }
        for (reply in offlineReplies) {
            emitControl(GroupRuntimeEvent.ReplyUpdated(reply.groupId, reply.messageId, reply))
        }
        for (g in shrunkGroups) {
            onPruneGroupTimerMembers?.invoke(g.id, g.memberBotRefs)
        }
    }

    suspend fun createGroup(
        name: String,
        projectBrief: String = "",
        workingDir: GroupWorkingDir? = null,
        memberBotRefs: List<String> = emptyList(),
        id: String? = null,
        enabledInSuper: Boolean = true,
    ): ProjectGroup {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Group name is required" }
        val normalizedRefs = canonicalizeAndValidateMembers(
            candidateRefs = memberBotRefs,
            targetGroupId = null,
        )
        val groupId = id?.trim()?.takeIf { it.isNotEmpty() }
            ?: "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.createGroupRemote(
                id = groupId,
                name = cleanName,
                projectBrief = projectBrief,
                workingDir = workingDir,
                memberBotRefs = normalizedRefs,
                enabledInSuper = enabledInSuper,
            ) ?: error("Failed to create group on relay")
            val nextList = res.groups ?: (groupStore.listGroups().filterNot { it.id == res.group.id } + res.group)
            applyExternalGroupsSnapshot(nextList, preservePendingGroupIds = pendingStructuralGroupIds())
            return res.group
        }
        val prevGroups = groupStore.listGroups()
        val local = groupStore.createGroup(
            id = groupId,
            name = cleanName,
            projectBrief = projectBrief,
            workingDir = workingDir,
            memberBotRefs = normalizedRefs,
            enabledInSuper = enabledInSuper,
        )
        if (gateway != null) {
            outboxStore.enqueue(
                GroupOutboxOp(
                    kind = GroupOutboxOpKind.CREATE_GROUP,
                    groupId = local.id,
                    name = local.name,
                    projectBrief = local.projectBrief,
                    workingDir = local.workingDir,
                    memberBotRefs = local.memberBotRefs,
                    enabledInSuper = local.enabledInSuper,
                    createdAt = clock(),
                ),
            )
        }
        applyLocalGroupsMutation(prevGroups)
        return local
    }

    suspend fun updateGroup(
        groupId: String,
        name: String? = null,
        projectBrief: String? = null,
        workingDir: GroupWorkingDir? = null,
        clearWorkingDir: Boolean = false,
        enabledInSuper: Boolean? = null,
    ): ProjectGroup {
        val prevGroups = groupStore.listGroups()
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.updateGroupRemote(
                groupId = groupId,
                name = name,
                projectBrief = projectBrief,
                workingDir = workingDir,
                clearWorkingDir = clearWorkingDir,
                enabledInSuper = enabledInSuper,
            ) ?: error("Failed to update group on relay")
            val nextList = res.groups ?: (prevGroups.map { if (it.id == res.group.id) res.group else it })
            applyExternalGroupsSnapshot(nextList, preservePendingGroupIds = pendingStructuralGroupIds())
            return res.group
        }
        val updated = groupStore.updateGroup(
            id = groupId,
            name = name,
            projectBrief = projectBrief,
            workingDir = workingDir,
            clearWorkingDir = clearWorkingDir,
            enabledInSuper = enabledInSuper,
        )
        if (gateway != null) {
            outboxStore.enqueue(
                GroupOutboxOp(
                    kind = GroupOutboxOpKind.UPDATE_GROUP,
                    groupId = groupId,
                    name = name,
                    projectBrief = projectBrief,
                    workingDir = workingDir,
                    clearWorkingDir = clearWorkingDir,
                    enabledInSuper = enabledInSuper,
                    createdAt = clock(),
                ),
            )
        }
        applyLocalGroupsMutation(prevGroups)
        return updated
    }

    suspend fun deleteGroup(groupId: String) {
        val prevGroups = groupStore.listGroups()
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val remaining = gateway.deleteGroupRemote(groupId)
                ?: error("Failed to disband group on relay")
            cancelGroupTrackedTurns(groupId, targetBotRef = null)
            outboxStore.removeAllForGroup(groupId)
            applyExternalGroupsSnapshot(remaining, preservePendingGroupIds = pendingStructuralGroupIds())
            onDeleteGroupTimers?.invoke(groupId)
        } else {
            cancelGroupTrackedTurns(groupId, targetBotRef = null)
            outboxStore.removeAllForGroup(groupId)
            val removed = groupStore.deleteGroup(groupId)
            if (gateway != null) {
                outboxStore.enqueue(
                    GroupOutboxOp(
                        kind = GroupOutboxOpKind.DELETE_GROUP,
                        groupId = groupId,
                        createdAt = clock(),
                    ),
                )
            }
            onDeleteGroupTimers?.invoke(groupId)
            if (removed) {
                applyLocalGroupsMutation(prevGroups)
            }
        }
    }

    suspend fun inviteMembers(groupId: String, botRefs: List<String>): ProjectGroup {
        val normalizedRefs = canonicalizeAndValidateMembers(
            candidateRefs = botRefs,
            targetGroupId = groupId,
        )
        require(normalizedRefs.isNotEmpty()) { "At least one member is required" }
        val prevGroups = groupStore.listGroups()
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.inviteGroupMembersRemote(groupId, normalizedRefs)
                ?: error("Failed to invite group members on relay")
            val nextList = res.groups ?: prevGroups.map { if (it.id == res.group.id) res.group else it }
            applyExternalGroupsSnapshot(nextList, preservePendingGroupIds = pendingStructuralGroupIds())
            return res.group
        }
        val updated = groupStore.inviteMembers(groupId, normalizedRefs)
        if (gateway != null) {
            outboxStore.enqueue(
                GroupOutboxOp(
                    kind = GroupOutboxOpKind.INVITE_MEMBERS,
                    groupId = groupId,
                    memberBotRefs = normalizedRefs,
                    createdAt = clock(),
                ),
            )
        }
        applyLocalGroupsMutation(prevGroups)
        return updated
    }

    suspend fun kickMember(groupId: String, botRef: String): ProjectGroup {
        val canonical = canonicalizeRef(botRef)
        val prevGroups = groupStore.listGroups()
        cancelGroupTrackedTurns(groupId, targetBotRef = canonical)
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.kickGroupMemberRemote(groupId, canonical)
                ?: error("Failed to remove member on relay")
            val nextList = res.groups ?: prevGroups.map { if (it.id == res.group.id) res.group else it }
            applyExternalGroupsSnapshot(nextList, preservePendingGroupIds = pendingStructuralGroupIds())
            return res.group
        }
        val updated = groupStore.kickMember(groupId, canonical)
        if (gateway != null) {
            outboxStore.enqueue(
                GroupOutboxOp(
                    kind = GroupOutboxOpKind.KICK_MEMBER,
                    groupId = groupId,
                    targetBotRef = canonical,
                    createdAt = clock(),
                ),
            )
        }
        applyLocalGroupsMutation(prevGroups)
        return updated
    }

    suspend fun removeBotReferences(botRef: String) {
        val canonical = canonicalizeRef(botRef)
        val prevGroups = groupStore.listGroups()
        val matchingGroups = prevGroups.filter { canonical in it.memberBotRefs }
        if (matchingGroups.isEmpty()) return
        for (group in matchingGroups) {
            cancelGroupTrackedTurns(group.id, targetBotRef = canonical)
        }
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            for (group in matchingGroups) {
                runCatching { gateway.kickGroupMemberRemote(group.id, canonical) }
            }
            onRelayOnline(null)
        } else {
            groupStore.removeBotFromAllGroups(canonical)
            if (gateway != null) {
                for (group in matchingGroups) {
                    outboxStore.enqueue(
                        GroupOutboxOp(
                            kind = GroupOutboxOpKind.KICK_MEMBER,
                            groupId = group.id,
                            targetBotRef = canonical,
                            createdAt = clock(),
                        ),
                    )
                }
            }
            applyLocalGroupsMutation(prevGroups)
        }
    }

    suspend fun listMessages(groupId: String, limit: Int = 40, beforeSeq: Long? = null): GroupFeedPage {
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val remotePage = runCatching {
                gateway.listGroupMessagesRemote(groupId, limit = limit, beforeSeq = beforeSeq)
            }.getOrNull()
            if (remotePage != null) {
                val mergedRemote = groupStore.mergeRemoteMessages(groupId, remotePage.messages)
                val mergedMessages = if (beforeSeq == null) {
                    val localPage = groupStore.listMessages(
                        groupId = groupId,
                        limit = maxOf(limit, mergedRemote.size),
                        beforeSeq = null,
                    )
                    val remoteIds = mergedRemote.mapTo(HashSet()) { it.id }
                    val pendingMessageIds = outboxStore.list()
                        .filter { it.kind == GroupOutboxOpKind.CREATE_MESSAGE && it.groupId == groupId }
                        .mapNotNullTo(HashSet()) { it.messageId }
                    val localUnsent = localPage.messages.filter {
                        it.id !in remoteIds && (it.seq == 0L || it.id in pendingMessageIds)
                    }
                    mergedRemote + localUnsent
                } else {
                    mergedRemote
                }
                return GroupFeedPage(
                    messages = mergedMessages,
                    hasMore = remotePage.hasMore,
                    nextBefore = remotePage.nextBefore,
                )
            }
        }
        return groupStore.listMessages(groupId, limit = limit, beforeSeq = beforeSeq)
    }

    suspend fun sendMessage(
        groupId: String,
        text: String,
        images: List<GroupMessageImage> = emptyList(),
        targetBotRefs: List<String> = emptyList(),
        mode: GroupDispatchMode = GroupDispatchMode.QUEUE,
        attachments: List<GroupLocalAttachment> = emptyList(),
    ): GroupMessage {
        val group = groupStore.getGroup(groupId)
            ?: throw NoSuchElementException("Group not found: $groupId")
        val trimmedText = text.trim()
        require(trimmedText.isNotEmpty() || images.isNotEmpty() || attachments.isNotEmpty()) {
            "Message text, images, or attachments is required"
        }
        require(group.memberBotRefs.isNotEmpty()) { "Group has no members" }

        val canonicalRequested = targetBotRefs.map(::canonicalizeRef).distinct()
        val memberSet = group.memberBotRefs.toSet()
        val invalidTargets = canonicalRequested.filter { it !in memberSet }
        require(invalidTargets.isEmpty()) { "Unknown group target(s): ${invalidTargets.joinToString()}" }

        val isBroadcast = canonicalRequested.isEmpty()
        val effectiveTargetRefs = if (isBroadcast) group.memberBotRefs else canonicalRequested
        val knownBots = botsProvider().associateBy { canonicalizeRef(it.botRef) }
        val now = clock()
        val messageId = "gmsg_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val gateway = relayGateway
        val relayOnline = gateway != null && gateway.isRelayGroupsOnline()
        val selfDevId = selfDeviceIdProvider()

        val attachmentMetas = attachments.map { att ->
            GroupAttachmentMeta(
                id = att.id,
                name = att.name,
                mimeType = att.mimeType,
                size = att.size,
                sha256 = att.sha256,
                sourceDeviceId = selfDevId,
                sourcePath = att.localPath,
                kind = att.kind,
                stagedDevices = mapOf(selfDevId to att.localPath),
            )
        }
        val localFilesByAttId = attachments.associate { it.id to File(it.localPath) }

        val initialReplies = effectiveTargetRefs.map { ref ->
            val target = knownBots[ref]
            val parsed = SuperRuntime.parseAnyBotRef(ref, selfDevId)
            val deviceId = target?.deviceId ?: parsed?.first.orEmpty()
            val botName = target?.botName ?: parsed?.second ?: ref
            val isLocalTarget = target?.isLocal == true || deviceId == selfDevId
            val canReachNow = target != null && target.online && (isLocalTarget || relayOnline)
            val status = if (canReachNow) GroupReplyStatus.PENDING else GroupReplyStatus.OFFLINE
            GroupReply(
                messageId = messageId,
                groupId = groupId,
                botRef = ref,
                botName = botName,
                botAvatar = sanitizeReplyAvatar(target?.botAvatar),
                deviceId = deviceId,
                status = status,
                updatedAt = now,
                attempt = 1,
                revision = 0L,
                stage = if (status == GroupReplyStatus.PENDING) "contacting" else null,
            )
        }

        val draft = GroupMessage(
            id = messageId,
            groupId = groupId,
            seq = 0L,
            senderDeviceId = selfDevId,
            text = trimmedText,
            images = images,
            attachments = attachmentMetas,
            targetBotRefs = effectiveTargetRefs,
            isBroadcast = isBroadcast,
            createdAt = now,
            replies = initialReplies,
        )

        var storedOnRelay = false
        val hasBinaryMedia = images.isNotEmpty() || attachmentMetas.isNotEmpty()
        val persisted = if (relayOnline) {
            val remoteMsg = try {
                gateway.createGroupMessageRemote(groupId, draft)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                if (!isPermanentOutboxError(err) && !hasBinaryMedia) {
                    null
                } else {
                    throw IllegalStateException(err.message ?: "Failed to send message via relay", err)
                }
            }
            if (remoteMsg != null) {
                storedOnRelay = true
                groupStore.appendOrMergeMessage(remoteMsg)
            } else {
                // Only reached for transient non-4xx error while relayOnline flipped or timed out
                if (hasBinaryMedia) {
                    throw IllegalStateException("Failed to deliver message to relay")
                }
                val localStored = groupStore.appendOrMergeMessage(draft, assignLocalSeq = false)
                outboxStore.enqueue(
                    GroupOutboxOp(
                        kind = GroupOutboxOpKind.CREATE_MESSAGE,
                        groupId = groupId,
                        messageId = localStored.id,
                        messageJson = GroupStore.encodeMessage(localStored).toString(),
                        createdAt = now,
                    ),
                )
                localStored
            }
        } else {
            val localStored = groupStore.appendOrMergeMessage(draft, assignLocalSeq = gateway == null)
            if (gateway != null) {
                outboxStore.enqueue(
                    GroupOutboxOp(
                        kind = GroupOutboxOpKind.CREATE_MESSAGE,
                        groupId = groupId,
                        messageId = localStored.id,
                        messageJson = GroupStore.encodeMessage(localStored).toString(),
                        createdAt = now,
                    ),
                )
            }
            localStored
        }

        emitPreviewIfChanged(groupId)
        emitControl(GroupRuntimeEvent.MessageAdded(groupId, persisted))

        val localDispatchList = mutableListOf<Pair<GroupReply, GroupBotTarget>>()
        val remoteByDevice = LinkedHashMap<String, MutableList<Pair<GroupReply, GroupBotTarget>>>()

        for (reply in persisted.replies) {
            if (reply.status == GroupReplyStatus.OFFLINE) continue
            val target = knownBots[reply.botRef] ?: continue
            val isLocalTarget = target.isLocal || target.deviceId == selfDevId
            if (!isLocalTarget && !storedOnRelay) {
                // Never dispatch remote bot when Relay didn't record the parent message
                val failed = reply.copy(
                    status = GroupReplyStatus.OFFLINE,
                    stage = null,
                    revision = reply.revision + 1L,
                    updatedAt = clock(),
                )
                persistAndEmitReply(failed, syncRelayImmediate = false)
                continue
            }
            if (isLocalTarget) {
                localDispatchList += reply to target
            } else {
                remoteByDevice.getOrPut(target.deviceId) { mutableListOf() }.add(reply to target)
            }
        }

        val localPromptText = formatPromptWithAttachments(
            baseText = persisted.text,
            resolvedAttachments = persisted.attachments.map { it to it.sourcePath },
            missingAttachments = emptyList(),
        )
        for ((reply, target) in localDispatchList) {
            scope.launch {
                dispatchLocalTarget(
                    message = persisted,
                    reply = reply,
                    target = target,
                    mode = mode,
                    promptTextOverride = localPromptText,
                )
            }
        }

        for ((targetDeviceId, targetsOnDevice) in remoteByDevice) {
            scope.launch {
                val stagedText = if (persisted.attachments.isNotEmpty()) {
                    val (resolved, missing) = stageAttachmentsForDevice(
                        groupId = groupId,
                        messageId = persisted.id,
                        attachments = persisted.attachments,
                        targetDeviceId = targetDeviceId,
                        localSourceOverrides = localFilesByAttId,
                    )
                    formatPromptWithAttachments(persisted.text, resolved, missing)
                } else {
                    persisted.text
                }
                for ((reply, target) in targetsOnDevice) {
                    launch {
                        dispatchRemoteTarget(
                            group = group,
                            message = persisted,
                            reply = reply,
                            target = target,
                            mode = mode,
                            promptTextOverride = stagedText,
                        )
                    }
                }
            }
        }
        return persisted
    }

    suspend fun retryReply(groupId: String, messageId: String, botRef: String): GroupReply {
        val canonicalRef = canonicalizeRef(botRef)
        val (group, msg, target, isLocalTarget, stored) = retryReplyMutex.withLock {
            val g = groupStore.getGroup(groupId)
                ?: throw NoSuchElementException("Group not found: $groupId")
            val m = groupStore.getMessage(groupId, messageId)
                ?: throw NoSuchElementException("Group message not found: $messageId")
            val existing = m.replies.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
                ?: throw NoSuchElementException("Reply slot not found for $canonicalRef")
            require(existing.status.isTerminal) { "Reply is already active (${existing.status.wireValue()})" }

            val tgt = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
            val nextAttempt = existing.attempt + 1
            val local = tgt != null && (tgt.isLocal || tgt.deviceId == selfDeviceIdProvider())
            val canReachRemote = tgt != null && tgt.online && (local || relayGateway == null || relayGateway.isRelayGroupsOnline())

            if (tgt == null || !tgt.online || !canReachRemote) {
                val offline = existing.copy(
                    status = GroupReplyStatus.OFFLINE,
                    error = null,
                    stage = null,
                    attempt = nextAttempt,
                    revision = 1L,
                    updatedAt = maxOf(clock(), existing.updatedAt + 1L),
                )
                val persisted = persistAndEmitReply(offline, syncRelayImmediate = true) ?: offline
                return persisted
            }

            val reset = existing.copy(
                botName = tgt.botName,
                botAvatar = sanitizeReplyAvatar(tgt.botAvatar) ?: existing.botAvatar,
                deviceId = tgt.deviceId,
                status = GroupReplyStatus.PENDING,
                text = "",
                cards = emptyList(),
                pendingQuestion = null,
                error = null,
                runId = null,
                attempt = nextAttempt,
                revision = 1L,
                stage = "contacting",
                updatedAt = maxOf(clock(), existing.updatedAt + 1L),
            )
            val persisted = persistAndEmitReply(reset, syncRelayImmediate = true) ?: reset
            if (persisted.attempt != nextAttempt || persisted.status != GroupReplyStatus.PENDING || persisted.revision != 1L) {
                return persisted
            }
            RetryDispatchSetup(g, m, tgt, local, persisted)
        }
        scope.launch {
            val promptText = if (msg.attachments.isNotEmpty()) {
                val (resolved, missing) = stageAttachmentsForDevice(
                    groupId = groupId,
                    messageId = msg.id,
                    attachments = msg.attachments,
                    targetDeviceId = if (isLocalTarget) selfDeviceIdProvider() else target.deviceId,
                )
                formatPromptWithAttachments(msg.text, resolved, missing)
            } else {
                msg.text
            }
            dispatchToTarget(
                group = group,
                message = msg,
                reply = stored,
                target = target,
                promptTextOverride = promptText,
            )
        }
        return stored
    }

    suspend fun answerReplyQuestion(
        groupId: String,
        messageId: String,
        botRef: String,
        requestId: String,
        answers: List<QuestionAnswer>,
    ) {
        val canonicalRef = canonicalizeRef(botRef)
        val target = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
            ?: throw NoSuchElementException("Target bot is not available: $canonicalRef")
        if (target.isLocal || target.deviceId == selfDeviceIdProvider()) {
            questionCenter.answer(requestId, answers)
            return
        }
        val transport = remoteTransport ?: error("Remote transport is unavailable")
        val params = buildJsonObject {
            put("botId", target.botId)
            put("approvalId", requestId)
            put("answers", RelayFrames.questionAnswersArray(answers))
        }
        when (val outcome = transport.callWithOutcome(target.deviceId, "bot.approval", params)) {
            is RemoteCallOutcome.Ok -> Unit
            is RemoteCallOutcome.Failed -> throw IllegalStateException(outcome.error.message)
        }
    }

    suspend fun cancelReplyQuestion(
        groupId: String,
        messageId: String,
        botRef: String,
        requestId: String,
    ) {
        val canonicalRef = canonicalizeRef(botRef)
        val target = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val isLocalTarget = target?.isLocal == true || target?.deviceId == selfDeviceIdProvider()
        if (target != null && isLocalTarget) {
            questionCenter.cancel(requestId)
            return
        }
        val transport = remoteTransport
        if (target == null || !target.online || transport == null) {
            forceAbortReplyOffline(groupId, messageId, canonicalRef, reason = "Host offline")
            return
        }
        val params = buildJsonObject {
            put("botId", target.botId)
            put("approvalId", requestId)
            put("dismissed", true)
        }
        when (val outcome = transport.callWithOutcome(target.deviceId, "bot.approval", params)) {
            is RemoteCallOutcome.Ok -> Unit
            is RemoteCallOutcome.Failed -> {
                if (outcome.error.code in OFFLINE_ERROR_CODES) {
                    forceAbortReplyOffline(groupId, messageId, canonicalRef, reason = "Host offline")
                } else {
                    throw IllegalStateException(outcome.error.message)
                }
            }
        }
    }

    suspend fun stopGroup(
        groupId: String,
        botRef: String? = null,
        messageId: String? = null,
        cancelQueued: Boolean = false,
    ) {
        val group = groupStore.getGroup(groupId)
            ?: throw NoSuchElementException("Group not found: $groupId")
        val selfDevId = selfDeviceIdProvider()
        val knownByRef = botsProvider().associateBy { canonicalizeRef(it.botRef) }
        val canonicalTarget = botRef?.trim()?.takeIf { it.isNotEmpty() }?.let(::canonicalizeRef)
        if (canonicalTarget != null) {
            val target = knownByRef[canonicalTarget]
            val parsed = SuperRuntime.parseAnyBotRef(canonicalTarget, selfDevId)
            val deviceId = target?.deviceId ?: parsed?.first.orEmpty()
            val targetBotId = target?.botId ?: parsed?.second ?: canonicalTarget
            val isLocalTarget = target?.isLocal == true || deviceId == selfDevId
            if (isLocalTarget) {
                handleIncomingRemoteGroupStop(
                    groupId = group.id,
                    botId = targetBotId,
                    messageId = messageId,
                    cancelQueued = cancelQueued,
                )
                return
            }
            val transport = remoteTransport
            if (transport == null || target?.online == false) {
                forceAbortGroupRepliesOffline(group.id, targetBotRef = canonicalTarget, deviceId = null, messageId = messageId, includeQueued = cancelQueued)
                return
            }
            val params = buildJsonObject {
                put("groupId", group.id)
                put("botId", targetBotId)
                messageId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("messageId", it) }
                put("cancelQueued", cancelQueued)
            }
            when (val outcome = transport.callWithOutcome(deviceId, "group.stop", params)) {
                is RemoteCallOutcome.Ok -> Unit
                is RemoteCallOutcome.Failed -> {
                    if (outcome.error.code in OFFLINE_ERROR_CODES) {
                        forceAbortGroupRepliesOffline(group.id, targetBotRef = canonicalTarget, deviceId = null, messageId = messageId, includeQueued = cancelQueued)
                    } else {
                        throw IllegalStateException(outcome.error.message)
                    }
                }
            }
            return
        }

        handleIncomingRemoteGroupStop(
            groupId = group.id,
            botId = null,
            messageId = messageId,
            cancelQueued = cancelQueued,
        )

        val feedMessages = groupStore.listMessages(group.id, limit = 100).messages
            .let { list -> if (messageId != null) list.filter { it.id == messageId } else list }
        val remoteDevicesToStop = linkedSetOf<String>()
        for (msg in feedMessages) {
            for (r in msg.replies) {
                if (!r.status.isTerminal && r.deviceId.isNotBlank() && r.deviceId != selfDevId) {
                    remoteDevicesToStop += r.deviceId
                }
            }
        }
        if (remoteDevicesToStop.isEmpty()) {
            for (ref in group.memberBotRefs) {
                val dev = knownByRef[ref]?.deviceId ?: SuperRuntime.parseAnyBotRef(ref, selfDevId)?.first.orEmpty()
                if (dev.isNotBlank() && dev != selfDevId) remoteDevicesToStop += dev
            }
        }
        val transport = remoteTransport
        if (transport == null) {
            for (deviceId in remoteDevicesToStop) {
                forceAbortGroupRepliesOffline(group.id, targetBotRef = null, deviceId = deviceId, messageId = messageId, includeQueued = cancelQueued)
            }
            return
        }
        var firstError: String? = null
        for (deviceId in remoteDevicesToStop) {
            val params = buildJsonObject {
                put("groupId", group.id)
                messageId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("messageId", it) }
                put("cancelQueued", cancelQueued)
            }
            when (val outcome = transport.callWithOutcome(deviceId, "group.stop", params)) {
                is RemoteCallOutcome.Ok -> Unit
                is RemoteCallOutcome.Failed -> {
                    if (outcome.error.code in OFFLINE_ERROR_CODES) {
                        forceAbortGroupRepliesOffline(group.id, targetBotRef = null, deviceId = deviceId, messageId = messageId, includeQueued = cancelQueued)
                    } else if (firstError == null) {
                        firstError = outcome.error.message
                    }
                }
            }
        }
        if (firstError != null && remoteDevicesToStop.size == 1) {
            throw IllegalStateException(firstError)
        }
    }

    suspend fun cancelQueuedReply(groupId: String, messageId: String, botRef: String): GroupReply {
        val canonicalRef = canonicalizeRef(botRef)
        groupStore.getGroup(groupId) ?: throw NoSuchElementException("Group not found: $groupId")
        val msg = groupStore.getMessage(groupId, messageId)
            ?: throw NoSuchElementException("Group message not found: $messageId")
        val existing = msg.replies.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
            ?: throw NoSuchElementException("Reply slot not found for $canonicalRef")
        require(existing.status == GroupReplyStatus.QUEUED || existing.status == GroupReplyStatus.PENDING) {
            "Reply is not queued (${existing.status.wireValue()})"
        }
        val selfDevId = selfDeviceIdProvider()
        val target = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val parsed = SuperRuntime.parseAnyBotRef(canonicalRef, selfDevId)
        val deviceId = target?.deviceId ?: existing.deviceId.ifBlank { parsed?.first.orEmpty() }
        val botId = target?.botId ?: parsed?.second ?: canonicalRef
        val isLocalTarget = target?.isLocal == true || deviceId == selfDevId
        if (isLocalTarget) {
            handleIncomingRemoteGroupQueueCancel(groupId, messageId, botId, existing.attempt)
            return groupStore.getMessage(groupId, messageId)
                ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
                ?: existing.copy(status = GroupReplyStatus.ABORTED, stage = null)
        }
        val transport = remoteTransport
        if (transport == null || target?.online == false) {
            val aborted = existing.copy(
                status = GroupReplyStatus.ABORTED,
                stage = null,
                pendingQuestion = null,
                error = null,
                revision = maxOf(1L, existing.revision + 1L),
                updatedAt = maxOf(clock(), existing.updatedAt + 1L),
            )
            return persistAndEmitReply(aborted, syncRelayImmediate = true) ?: aborted
        }
        val params = buildJsonObject {
            put("groupId", groupId)
            put("groupMessageId", messageId)
            put("botId", botId)
            put("attempt", existing.attempt)
        }
        when (val outcome = transport.callWithOutcome(deviceId, "group.queue.cancel", params)) {
            is RemoteCallOutcome.Ok -> {
                val aborted = existing.copy(
                    status = GroupReplyStatus.ABORTED,
                    stage = null,
                    error = null,
                    revision = maxOf(1L, existing.revision + 1L),
                    updatedAt = maxOf(clock(), existing.updatedAt + 1L),
                )
                return persistAndEmitReply(aborted, syncRelayImmediate = false) ?: aborted
            }
            is RemoteCallOutcome.Failed -> {
                if (outcome.error.code in OFFLINE_ERROR_CODES) {
                    val aborted = existing.copy(
                        status = GroupReplyStatus.ABORTED,
                        stage = null,
                        pendingQuestion = null,
                        error = null,
                        revision = maxOf(1L, existing.revision + 1L),
                        updatedAt = maxOf(clock(), existing.updatedAt + 1L),
                    )
                    return persistAndEmitReply(aborted, syncRelayImmediate = true) ?: aborted
                }
                throw IllegalStateException(outcome.error.message)
            }
        }
    }

    suspend fun promoteQueuedReply(groupId: String, messageId: String, botRef: String): GroupReply {
        val canonicalRef = canonicalizeRef(botRef)
        groupStore.getGroup(groupId) ?: throw NoSuchElementException("Group not found: $groupId")
        val msg = groupStore.getMessage(groupId, messageId)
            ?: throw NoSuchElementException("Group message not found: $messageId")
        val existing = msg.replies.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
            ?: throw NoSuchElementException("Reply slot not found for $canonicalRef")
        require(existing.status == GroupReplyStatus.QUEUED || existing.status == GroupReplyStatus.PENDING) {
            "Reply is not queued (${existing.status.wireValue()})"
        }
        val selfDevId = selfDeviceIdProvider()
        val target = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val parsed = SuperRuntime.parseAnyBotRef(canonicalRef, selfDevId)
        val deviceId = target?.deviceId ?: existing.deviceId.ifBlank { parsed?.first.orEmpty() }
        val botId = target?.botId ?: parsed?.second ?: canonicalRef
        val isLocalTarget = target?.isLocal == true || deviceId == selfDevId
        if (isLocalTarget) {
            handleIncomingRemoteGroupQueuePromote(groupId, messageId, botId, existing.attempt)
            return groupStore.getMessage(groupId, messageId)
                ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
                ?: existing
        }
        val transport = remoteTransport ?: error("Remote transport is unavailable")
        val params = buildJsonObject {
            put("groupId", groupId)
            put("groupMessageId", messageId)
            put("botId", botId)
            put("attempt", existing.attempt)
        }
        when (val outcome = transport.callWithOutcome(deviceId, "group.queue.promote", params)) {
            is RemoteCallOutcome.Ok -> {
                return groupStore.getMessage(groupId, messageId)
                    ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
                    ?: existing
            }
            is RemoteCallOutcome.Failed -> throw IllegalStateException(outcome.error.message)
        }
    }

    suspend fun handleIncomingRemoteGroupStop(
        groupId: String,
        botId: String?,
        messageId: String?,
        cancelQueued: Boolean,
    ) {
        val activeBotsToStop = linkedSetOf<String>()
        val pendingToCancel = mutableListOf<Pair<String, String>>()
        val pendingMeta = mutableListOf<GroupReply>()
        trackerMutex.withLock {
            for (slot in activeByRunId.values) {
                if (
                    slot.groupId == groupId &&
                    (botId == null || slot.botId == botId) &&
                    (messageId == null || slot.messageId == messageId)
                ) {
                    activeBotsToStop += slot.botId
                }
            }
            if (cancelQueued) {
                val it = pendingByDispatchId.entries.iterator()
                while (it.hasNext()) {
                    val slot = it.next().value
                    if (
                        slot.groupId == groupId &&
                        (botId == null || slot.botId == botId) &&
                        (messageId == null || slot.messageId == messageId)
                    ) {
                        pendingToCancel += slot.botId to slot.dispatchId
                        slot.stage = null
                        pendingMeta += slot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.ABORTED)
                        it.remove()
                    }
                }
            }
        }
        for (targetBotId in activeBotsToStop) {
            runCatching { runtimeHost.stopBot(targetBotId, cancelQueuedDispatches = false) }
        }
        for ((targetBotId, dispatchId) in pendingToCancel) {
            runCatching { runtimeHost.cancelQueuedDispatch(targetBotId, dispatchId) }
        }
        for (reply in pendingMeta) {
            persistAndEmitReply(reply, syncRelayImmediate = true)
        }
        val selfDevId = selfDeviceIdProvider()
        val localMessages = groupStore.listMessages(groupId, limit = 100).messages
            .let { list -> if (messageId != null) list.filter { it.id == messageId } else list }
        val localTargetRef = botId?.let { SuperRuntime.canonicalBotRef(selfDevId, it) }
        for (msg in localMessages) {
            for (reply in msg.replies) {
                val matchesBot = localTargetRef == null || canonicalizeRef(reply.botRef) == localTargetRef
                if (!matchesBot || reply.deviceId != selfDevId || reply.status.isTerminal) continue
                val shouldAbortStored = when (reply.status) {
                    GroupReplyStatus.RUNNING -> true
                    GroupReplyStatus.PENDING, GroupReplyStatus.QUEUED -> cancelQueued
                    else -> false
                }
                if (shouldAbortStored) {
                    val replyBotId = SuperRuntime.parseAnyBotRef(reply.botRef, selfDevId)?.second
                    if (replyBotId != null && replyBotId !in activeBotsToStop) {
                        val dispatchId = dispatchIdFor(groupId, msg.id, reply.botRef, reply.attempt)
                        if (reply.status == GroupReplyStatus.QUEUED) {
                            runCatching { runtimeHost.cancelQueuedDispatch(replyBotId, dispatchId) }
                        } else if (reply.status == GroupReplyStatus.RUNNING) {
                            runCatching { runtimeHost.stopBot(replyBotId, cancelQueuedDispatches = false) }
                        }
                    }
                    val aborted = reply.copy(
                        status = GroupReplyStatus.ABORTED,
                        stage = null,
                        error = null,
                        revision = maxOf(1L, reply.revision + 1L),
                        updatedAt = maxOf(clock(), reply.updatedAt + 1L),
                    )
                    persistAndEmitReply(aborted, syncRelayImmediate = true)
                }
            }
        }
    }

    suspend fun handleIncomingRemoteGroupQueueCancel(
        groupId: String,
        groupMessageId: String,
        botId: String,
        attempt: Int,
    ): Boolean {
        val selfDevId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDevId, botId)
        val storedReply = groupStore.getMessage(groupId, groupMessageId)
            ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val cleanAttempt = attempt.coerceAtLeast(storedReply?.attempt ?: 1)
        val dispatchId = dispatchIdFor(groupId, groupMessageId, canonicalRef, cleanAttempt)
        val removedSlot = trackerMutex.withLock {
            pendingByDispatchId.remove(dispatchId)
        }
        val cancelledRuntime = runtimeHost.cancelQueuedDispatch(botId, dispatchId)
        val aborted = when {
            removedSlot != null -> {
                removedSlot.stage = null
                removedSlot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.ABORTED)
            }
            storedReply != null && !storedReply.status.isTerminal && storedReply.attempt == cleanAttempt -> {
                storedReply.copy(
                    status = GroupReplyStatus.ABORTED,
                    stage = null,
                    error = null,
                    revision = maxOf(1L, storedReply.revision + 1L),
                    updatedAt = maxOf(clock(), storedReply.updatedAt + 1L),
                )
            }
            else -> null
        }
        if (aborted != null) {
            persistAndEmitReply(aborted, syncRelayImmediate = true)
        }
        return removedSlot != null || cancelledRuntime || aborted != null
    }

    suspend fun handleIncomingRemoteGroupQueuePromote(
        groupId: String,
        groupMessageId: String,
        botId: String,
        attempt: Int,
    ): Boolean {
        val selfDevId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDevId, botId)
        val storedReply = groupStore.getMessage(groupId, groupMessageId)
            ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val cleanAttempt = attempt.coerceAtLeast(storedReply?.attempt ?: 1)
        val dispatchId = dispatchIdFor(groupId, groupMessageId, canonicalRef, cleanAttempt)
        return runtimeHost.promoteQueuedDispatch(botId, dispatchId)
    }

    /**
     * Handles an incoming `group.prompt` RPC from a remote device on this owner device.
     * Routes directly into `RuntimeRuns.dispatchToBot(..., source = TurnSource.GROUP)` for
     * isolated queued execution without touching single-chat streaming feeds.
     */
    suspend fun handleIncomingRemoteGroupTurn(
        botId: String,
        groupId: String,
        groupMessageId: String,
        text: String,
        images: List<ImagePart>,
        attempt: Int = 1,
        mode: GroupDispatchMode = GroupDispatchMode.QUEUE,
    ): GroupPromptRemoteResult {
        val selfDevId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDevId, botId)
        val bot = botsProvider().firstOrNull { it.botId == botId && it.isLocal }
        val existingReply = runCatching { groupStore.getMessage(groupId, groupMessageId) }.getOrNull()
            ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val cleanAttempt = attempt.coerceAtLeast(existingReply?.attempt ?: 1)
        val dispatchId = dispatchIdFor(groupId, groupMessageId, canonicalRef, cleanAttempt)
        val botName = bot?.botName ?: existingReply?.botName ?: botId
        val slot = TrackedGroupTurn(
            dispatchId = dispatchId,
            groupId = groupId,
            messageId = groupMessageId,
            botRef = canonicalRef,
            botId = botId,
            botName = botName,
            botAvatar = sanitizeReplyAvatar(bot?.botAvatar) ?: existingReply?.botAvatar,
            deviceId = selfDevId,
            sessionId = runtimeHost.botSessionId(botId) ?: AgentRuntime.botSessionId(botId),
            attempt = cleanAttempt,
            revision = if (existingReply?.attempt == cleanAttempt) maxOf(1L, existingReply.revision) else 1L,
        )
        trackerMutex.withLock {
            pendingByDispatchId[dispatchId] = slot
        }
        return try {
            val accepted = runtimeHost.dispatchToBot(
                botId = botId,
                dispatchId = dispatchId,
                text = text,
                images = images,
                source = TurnSource.GROUP,
                frontOfQueue = mode == GroupDispatchMode.STEER,
            )
            val acceptedRunId = accepted.runId
            val snapshot: GroupReply? = trackerMutex.withLock {
                slot.sessionId = accepted.sessionId
                if (!accepted.queued && acceptedRunId != null) {
                    bindRunIdLocked(slot, acceptedRunId)
                    slot.stage = "thinking"
                    slot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
                } else if (slot.runId == null && slot.status == null) {
                    slot.stage = "queued"
                    slot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.QUEUED)
                } else {
                    null
                }
            }
            if (snapshot != null) {
                persistAndEmitReply(snapshot, syncRelayImmediate = true)
            }
            GroupPromptRemoteResult(
                sessionId = accepted.sessionId,
                queued = accepted.queued,
                runId = accepted.runId,
            )
        } catch (cancelled: CancellationException) {
            trackerMutex.withLock { pendingByDispatchId.remove(dispatchId) }
            throw cancelled
        } catch (error: Exception) {
            val failed = trackerMutex.withLock {
                pendingByDispatchId.remove(dispatchId)
                slot.stage = null
                slot.nextSnapshot(
                    clock(),
                    statusOverride = GroupReplyStatus.ERROR,
                    errorOverride = error.message ?: "Local dispatch failed",
                )
            }
            persistAndEmitReply(failed, syncRelayImmediate = true)
            throw error
        }
    }

    /**
     * Compatibility bridge for legacy callers; delegates queued dispatch into [handleIncomingRemoteGroupTurn]
     * only when `dispatchId` tracking is not already active.
     */
    suspend fun onGroupTurnDispatched(
        sessionId: String,
        botId: String,
        groupId: String,
        groupMessageId: String,
        queued: Boolean,
    ) {
        val selfDevId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDevId, botId)
        val existingReply = runCatching { groupStore.getMessage(groupId, groupMessageId) }.getOrNull()
            ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val attempt = existingReply?.attempt ?: 1
        val dispatchId = dispatchIdFor(groupId, groupMessageId, canonicalRef, attempt)
        val alreadyTracked = trackerMutex.withLock {
            pendingByDispatchId.containsKey(dispatchId) || activeByRunId.values.any { it.dispatchId == dispatchId }
        }
        if (alreadyTracked) return
        val bot = botsProvider().firstOrNull { it.botId == botId && it.isLocal }
        val slot = TrackedGroupTurn(
            dispatchId = dispatchId,
            groupId = groupId,
            messageId = groupMessageId,
            botRef = canonicalRef,
            botId = botId,
            botName = bot?.botName ?: existingReply?.botName ?: botId,
            botAvatar = sanitizeReplyAvatar(bot?.botAvatar) ?: existingReply?.botAvatar,
            deviceId = selfDevId,
            sessionId = sessionId,
            attempt = attempt,
            revision = maxOf(1L, existingReply?.revision ?: 0L),
            stage = if (queued) "queued" else "thinking",
        )
        trackerMutex.withLock {
            pendingByDispatchId[dispatchId] = slot
        }
        val updated = slot.nextSnapshot(
            now = clock(),
            statusOverride = if (queued) GroupReplyStatus.QUEUED else GroupReplyStatus.RUNNING,
        )
        persistAndEmitReply(updated, syncRelayImmediate = true)
    }

    suspend fun resolveWorkingDirForLocalBot(botId: String, defaultCwd: String): String {
        val selfDeviceId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDeviceId, botId)
        val localFallbackRef = SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, botId)
        val group = groupStore.listGroups().firstOrNull {
            canonicalRef in it.memberBotRefs || localFallbackRef in it.memberBotRefs
        } ?: return defaultCwd
        val workingDir = group.workingDir ?: return defaultCwd
        if (workingDir.deviceId != selfDeviceId && workingDir.deviceId != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) return defaultCwd
        val path = workingDir.path.trim()
        return path.ifEmpty { defaultCwd }
    }

    suspend fun resolveWorkingDirForGroup(groupId: String): String? {
        val group = groupStore.getGroup(groupId) ?: return null
        val workingDir = group.workingDir ?: return null
        val selfDeviceId = selfDeviceIdProvider()
        if (workingDir.deviceId != selfDeviceId && workingDir.deviceId != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) return null
        return workingDir.path.trim().takeIf { it.isNotEmpty() }
    }

    fun buildGroupToolsForLocalBot(botId: String, localCwd: String): List<CodingTool> {
        val fileClient = remoteFileClient ?: return emptyList()
        val selfDeviceId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDeviceId, botId)
        val localFallbackRef = SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, botId)
        val allGroups = groupsState.value
        val group = allGroups.firstOrNull {
            canonicalRef in it.memberBotRefs || localFallbackRef in it.memberBotRefs
        } ?: return emptyList()
        val workingDir = group.workingDir ?: return emptyList()
        if (workingDir.deviceId == selfDeviceId ||
            workingDir.deviceId == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID ||
            workingDir.path.isBlank()
        ) return emptyList()
        val allBots = botsProvider()
        val deviceBots = allBots.filter { it.deviceId == workingDir.deviceId }
        val deviceKnownOnline = if (deviceBots.isNotEmpty()) {
            deviceBots.any { it.online }
        } else {
            !deviceNameProvider(workingDir.deviceId).isNullOrBlank()
        }
        if (!deviceKnownOnline) return emptyList()
        val hostName = resolveDeviceDisplayName(workingDir.deviceId, allBots)
        return GroupWorkingDirTools.build(
            remoteFileClient = fileClient,
            targetDeviceId = workingDir.deviceId,
            targetDeviceName = hostName,
            remoteRootPath = workingDir.path,
            localCwd = localCwd,
        )
    }

    private fun resolveDeviceDisplayName(deviceId: String, bots: List<GroupBotTarget>): String {
        if (deviceId == selfDeviceIdProvider()) {
            return selfDeviceNameProvider().trim().ifEmpty { "this device" }
        }
        return deviceNameProvider(deviceId)?.trim()?.takeIf { it.isNotEmpty() }
            ?: bots.firstOrNull { it.deviceId == deviceId && it.deviceName.isNotBlank() }?.deviceName?.trim()
            ?: "remote device"
    }

    suspend fun buildGroupPromptSections(botId: String, sandboxDir: String): Map<String, String> {
        val selfDeviceId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDeviceId, botId)
        val localFallbackRef = SuperRuntime.canonicalBotRef(SuperRuntime.DEFAULT_LOCAL_DEVICE_ID, botId)
        val group = groupStore.listGroups().firstOrNull {
            canonicalRef in it.memberBotRefs || localFallbackRef in it.memberBotRefs
        } ?: return emptyMap()
        val effectiveCwd = resolveWorkingDirForLocalBot(botId, sandboxDir)
        val allBots = botsProvider()
        val botsByRef = allBots.associateBy { b ->
            val dev = if (b.isLocal) selfDeviceId else b.deviceId
            SuperRuntime.canonicalBotRef(dev, b.botId)
        }
        val selfBot = botsByRef[canonicalRef] ?: allBots.firstOrNull { it.botId == botId && it.isLocal }
        val selfBotName = selfBot?.botName?.takeIf { it.isNotBlank() } ?: botId
        val memberLabels = group.memberBotRefs.map { ref ->
            val member = botsByRef[ref]
            val baseName = member?.botName?.takeIf { it.isNotBlank() } ?: ref.substringAfterLast(':', ref)
            val dev = member?.deviceName?.takeIf { it.isNotBlank() }
            val labeled = if (dev != null) "$baseName ($dev)" else baseName
            if (ref == canonicalRef || ref == localFallbackRef) "$labeled (you)" else labeled
        }

        val sections = LinkedHashMap<String, String>()
        val contextLines = buildList {
            add("<group_context>")
            add("You belong to project group \"${group.name}\" (id: ${group.id}).")
            add(
                "Your name in this group is \"$selfBotName\" (botId: $botId, canonical ref: $canonicalRef). " +
                    "Recognize yourself by this name when addressed as @$selfBotName or replying in this group.",
            )
            if (memberLabels.isNotEmpty()) {
                add("Group members: ${memberLabels.joinToString(", ")}.")
            }
            val workingDir = group.workingDir
            if (workingDir != null) {
                if (workingDir.deviceId == selfDeviceId || workingDir.deviceId == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) {
                    add("Shared group working directory on this device: ${workingDir.path}")
                } else {
                    val hostName = resolveDeviceDisplayName(workingDir.deviceId, allBots)
                    add(
                        "Group working directory is hosted on device \"$hostName\" (${workingDir.path}). " +
                            "Your session runs in your local workspace: $effectiveCwd",
                    )
                    if (remoteFileClient != null) {
                        add(
                            "Cross-device group directory tools (operating on \"$hostName\" via Relay): " +
                                "group_dir_list, group_dir_search, group_dir_read, group_dir_pull, group_dir_push. " +
                                "All paths are relative to ${workingDir.path}. When modifying an existing remote file, " +
                                "first read/pull it to obtain its sha256 and pass baseSha256 to group_dir_push (or pass createOnly=true for new files). " +
                                "If group_dir_push reports a CONFLICT, inspect the latest remote file with group_dir_read or group_dir_pull before pushing again.",
                        )
                    }
                }
            }
            if (group.projectBrief.isNotBlank()) {
                add("Project brief:")
                add(group.projectBrief.trim())
            }
            add("Message source convention: turns prefixed with \"[Group Message]\" come from the shared group thread; direct user messages without that prefix come from your 1-on-1 chat.")
            add("You operate independently inside the group without direct access to other group members' private threads.")
            add("</group_context>")
        }
        sections["group_context"] = contextLines.joinToString("\n")

        val effectiveCanonical = runCatching { File(effectiveCwd).canonicalPath }.getOrDefault(effectiveCwd)
        val sandboxCanonical = runCatching { File(sandboxDir).canonicalPath }.getOrDefault(sandboxDir)
        if (effectiveCanonical != sandboxCanonical) {
            val personaFile = File(sandboxDir, "AGENTS.md")
            val personaContent = runCatching {
                if (personaFile.isFile) {
                    personaFile.readText(Charsets.UTF_8).trim().take(MAX_BOT_PERSONA_CHARS)
                } else {
                    ""
                }
            }.getOrDefault("")
            if (personaContent.isNotEmpty()) {
                sections["bot_persona"] = "<bot_persona>\n$personaContent\n</bot_persona>"
            }
        }
        return sections
    }

    private suspend fun dispatchToTarget(
        group: ProjectGroup,
        message: GroupMessage,
        reply: GroupReply,
        target: GroupBotTarget,
        mode: GroupDispatchMode = GroupDispatchMode.QUEUE,
        promptTextOverride: String = message.text,
    ) {
        if (target.isLocal || target.deviceId == selfDeviceIdProvider()) {
            dispatchLocalTarget(message, reply, target, mode, promptTextOverride)
        } else {
            dispatchRemoteTarget(group, message, reply, target, mode, promptTextOverride)
        }
    }

    private suspend fun dispatchLocalTarget(
        message: GroupMessage,
        reply: GroupReply,
        target: GroupBotTarget,
        mode: GroupDispatchMode = GroupDispatchMode.QUEUE,
        promptTextOverride: String = message.text,
    ) {
        val dispatchId = dispatchIdFor(message.groupId, message.id, reply.botRef, reply.attempt)
        val slot = TrackedGroupTurn(
            dispatchId = dispatchId,
            groupId = message.groupId,
            messageId = message.id,
            botRef = reply.botRef,
            botId = target.botId,
            botName = target.botName,
            botAvatar = sanitizeReplyAvatar(target.botAvatar) ?: reply.botAvatar,
            deviceId = target.deviceId,
            sessionId = runtimeHost.botSessionId(target.botId) ?: AgentRuntime.botSessionId(target.botId),
            attempt = reply.attempt,
            revision = maxOf(1L, reply.revision),
        )
        trackerMutex.withLock {
            pendingByDispatchId[dispatchId] = slot
        }
        try {
            val imageParts = message.images.map { ImagePart(data = it.data, mimeType = it.mimeType) }
            val accepted = runtimeHost.dispatchToBot(
                botId = target.botId,
                dispatchId = dispatchId,
                text = promptTextOverride,
                images = imageParts,
                source = TurnSource.GROUP,
                frontOfQueue = mode == GroupDispatchMode.STEER,
            )
            val acceptedRunId = accepted.runId
            val snapshot: GroupReply? = trackerMutex.withLock {
                slot.sessionId = accepted.sessionId
                if (!accepted.queued && acceptedRunId != null) {
                    bindRunIdLocked(slot, acceptedRunId)
                    slot.stage = "thinking"
                    slot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
                } else if (slot.runId == null && slot.status == null) {
                    slot.stage = "queued"
                    slot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.QUEUED)
                } else {
                    null
                }
            }
            if (snapshot != null) {
                persistAndEmitReply(snapshot, syncRelayImmediate = true)
            }
        } catch (cancelled: CancellationException) {
            trackerMutex.withLock { pendingByDispatchId.remove(dispatchId) }
            throw cancelled
        } catch (error: Exception) {
            val failed = trackerMutex.withLock {
                pendingByDispatchId.remove(dispatchId)
                slot.runId?.let { activeByRunId.remove(it) }
                slot.stage = null
                slot.nextSnapshot(
                    clock(),
                    statusOverride = GroupReplyStatus.ERROR,
                    errorOverride = error.message ?: "Local dispatch failed",
                )
            }
            persistAndEmitReply(failed, syncRelayImmediate = true)
        }
    }

    private suspend fun dispatchRemoteTarget(
        group: ProjectGroup,
        message: GroupMessage,
        reply: GroupReply,
        target: GroupBotTarget,
        mode: GroupDispatchMode = GroupDispatchMode.QUEUE,
        promptTextOverride: String = message.text,
    ) {
        val transport = remoteTransport
        if (transport == null) {
            val offline = reply.copy(
                status = GroupReplyStatus.OFFLINE,
                stage = null,
                revision = reply.revision + 1L,
                updatedAt = clock(),
            )
            persistAndEmitReply(offline, syncRelayImmediate = true)
            return
        }
        val params = buildJsonObject {
            put("botId", target.botId)
            put("text", promptTextOverride)
            put("groupId", group.id)
            put("groupMessageId", message.id)
            put("attempt", reply.attempt)
            put("mode", mode.wireValue())
            if (message.images.isNotEmpty()) {
                put(
                    "images",
                    RelayFrames.imagesArray(message.images.map { RouteImagePart(it.data, it.mimeType) }),
                )
            }
        }
        when (val outcome = transport.callWithOutcome(target.deviceId, "group.prompt", params)) {
            is RemoteCallOutcome.Ok -> {
                val sid = outcome.result?.get("sessionId")?.jsonPrimitive?.contentOrNull
                val queued = outcome.result?.get("queued")?.jsonPrimitive?.booleanOrNull == true
                val remoteRunId = outcome.result?.get("runId")?.jsonPrimitive?.contentOrNull
                val nextStatus = if (queued) GroupReplyStatus.QUEUED else GroupReplyStatus.RUNNING
                val nextStage = if (queued) "queued" else "thinking"
                // Never overwrite owner's newer revision/terminal update with sender wall clock.
                val currentStored = runCatching { groupStore.getMessage(group.id, message.id) }.getOrNull()
                    ?.replies?.firstOrNull { it.botRef == reply.botRef }
                val shouldAdvance = currentStored == null || (
                    currentStored.attempt == reply.attempt &&
                        !currentStored.status.isTerminal &&
                        currentStored.revision == 0L &&
                        currentStored.status == GroupReplyStatus.PENDING
                    )
                if (shouldAdvance) {
                    val running = reply.copy(
                        sessionId = sid ?: reply.sessionId,
                        runId = remoteRunId ?: reply.runId,
                        status = nextStatus,
                        stage = nextStage,
                        revision = 1L,
                        updatedAt = maxOf(clock(), currentStored?.updatedAt ?: reply.updatedAt),
                    )
                    persistAndEmitReply(running, syncRelayImmediate = false)
                }
            }
            is RemoteCallOutcome.Failed -> {
                val isOfflineCode = outcome.error.code in OFFLINE_ERROR_CODES
                val failed = reply.copy(
                    status = if (isOfflineCode) GroupReplyStatus.OFFLINE else GroupReplyStatus.ERROR,
                    error = if (isOfflineCode) null else outcome.error.message,
                    stage = null,
                    revision = reply.revision + 1L,
                    updatedAt = clock(),
                )
                persistAndEmitReply(failed, syncRelayImmediate = true)
            }
        }
    }

    private suspend fun promotePendingDispatch(dispatchId: String, runId: String, sessionId: String) {
        if (runId.isBlank()) return
        val promoted: GroupReply? = trackerMutex.withLock {
            val slot = pendingByDispatchId.remove(dispatchId)
                ?: activeByRunId.values.firstOrNull { it.dispatchId == dispatchId }
                ?: return@withLock null
            slot.sessionId = sessionId
            val alreadyBound = slot.runId == runId && slot.status == GroupReplyStatus.RUNNING
            bindRunIdLocked(slot, runId)
            if (alreadyBound) return@withLock null
            slot.stage = slot.stage?.takeIf { it != "queued" && it != "contacting" } ?: "thinking"
            slot.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (promoted != null) {
            persistAndEmitReply(promoted, syncRelayImmediate = true)
        }
    }

    private fun bindRunIdLocked(slot: TrackedGroupTurn, runId: String) {
        slot.runId = runId
        activeByRunId[runId] = slot
    }

    private suspend fun handleRunStarted(runId: String) {
        if (runId.isBlank()) return
        val snapshot: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock null
            if (active.status == GroupReplyStatus.RUNNING && active.stage == "thinking") return@withLock null
            active.stage = active.stage ?: "thinking"
            active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            persistAndEmitReply(snapshot, syncRelayImmediate = true)
        }
    }

    private suspend fun handleActivityChanged(runId: String, activity: RuntimeActivity?) {
        val nextStage = when (activity) {
            RuntimeActivity.Thinking -> "thinking"
            is RuntimeActivity.RunningTool -> coarseStageForTool(activity.name)
            else -> null
        } ?: return
        updateStageOnly(runId, nextStage)
    }

    private suspend fun handleToolStarted(runId: String, toolName: String) {
        val nextStage = coarseStageForTool(toolName)
        var snapshot: GroupReply? = null
        trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock
            if (active.text.isNotEmpty()) active.sawToolSinceLastText = true
            if (active.stage != nextStage) {
                active.stage = nextStage
                snapshot = active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
            }
        }
        if (snapshot != null) {
            emitControl(GroupRuntimeEvent.ReplyUpdated(snapshot!!.groupId, snapshot!!.messageId, snapshot!!))
            persistDeltaThrottled(snapshot!!, writeLocalStore = false)
        }
    }

    private suspend fun updateStageOnly(runId: String, nextStage: String) {
        val snapshot: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock null
            if (active.stage == nextStage) return@withLock null
            active.stage = nextStage
            active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            emitControl(GroupRuntimeEvent.ReplyUpdated(snapshot.groupId, snapshot.messageId, snapshot))
            persistDeltaThrottled(snapshot, writeLocalStore = false)
        }
    }

    private suspend fun handleTextDelta(runId: String, delta: String) {
        if (delta.isEmpty()) return
        var separator = ""
        val snapshot: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock null
            if (active.sawToolSinceLastText && active.text.isNotEmpty()) {
                val trailing = active.text.takeLast(2)
                separator = when {
                    trailing.endsWith("\n\n") -> ""
                    trailing.endsWith("\n") -> "\n"
                    else -> "\n\n"
                }
                active.text.append(separator)
                active.sawToolSinceLastText = false
            }
            active.text.append(delta)
            active.stage = "responding"
            active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            eventsFlow.tryEmit(
                GroupRuntimeEvent.ReplyTextDelta(
                    groupId = snapshot.groupId,
                    messageId = snapshot.messageId,
                    botRef = snapshot.botRef,
                    delta = separator + delta,
                    runId = runId,
                ),
            )
            persistDeltaThrottled(snapshot, writeLocalStore = true)
        }
    }

    private suspend fun handleToolFinished(runId: String, event: RuntimeEvent.ToolFinished) {
        val activeBotId: String? = trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock null
            if (active.text.isNotEmpty()) active.sawToolSinceLastText = true
            active.botId
        }
        if (event.isError || event.name != "present" || event.result.isBlank() || activeBotId == null) return
        val rawRoot = runCatching { cardJson.parseToJsonElement(event.result) as? JsonObject }.getOrNull() ?: return
        val rawItems = rawRoot["items"] as? JsonArray ?: return
        if (rawItems.isEmpty()) return
        val enrichedRoot = enrichPresentedCardRoot(activeBotId, rawRoot)
        val cardObj = buildJsonObject {
            put("customType", "sora.present")
            put("payload", enrichedRoot)
        }
        val snapshot: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock null
            if (cardObj !in active.cards) {
                active.cards += cardObj
            }
            active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            persistAndEmitReply(snapshot, syncRelayImmediate = true)
        }
    }

    private suspend fun enrichPresentedCardRoot(botId: String, rootObj: JsonObject): JsonObject {
        val registrar = registerPresentedArtifact ?: return rootObj
        val items = rootObj["items"] as? JsonArray ?: return rootObj
        val selfDeviceId = selfDeviceIdProvider()
        val botDefaultCwd = botsProvider().firstOrNull {
            it.botId == botId && (it.deviceId == selfDeviceId || it.deviceId == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID)
        }?.cwd.orEmpty()
        val effectiveCwd = resolveWorkingDirForLocalBot(botId, botDefaultCwd).takeIf { it.isNotBlank() }
        var changed = false
        val enrichedItems = buildJsonArray {
            for (element in items) {
                val obj = element as? JsonObject
                if (obj == null) {
                    add(element)
                    continue
                }
                val rawType = (obj["type"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()
                val rawPath = (obj["path"] as? JsonPrimitive)?.contentOrNull?.trim()
                val existingId = (obj["artifactId"] as? JsonPrimitive)?.contentOrNull?.trim()
                if (rawType !in PRESENT_ARTIFACT_TYPES || rawPath.isNullOrEmpty() || !existingId.isNullOrEmpty()) {
                    add(obj)
                    continue
                }
                val mime = (obj["mime"] as? JsonPrimitive)?.contentOrNull
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
                val reg = registrar(botId, rawPath, mime, name, effectiveCwd)
                if (reg == null) {
                    add(obj)
                    continue
                }
                changed = true
                add(
                    buildJsonObject {
                        for ((k, v) in obj) put(k, v)
                        put("artifactId", reg.first)
                        put("artifactSize", reg.second)
                    },
                )
            }
        }
        if (!changed) return rootObj
        return buildJsonObject {
            for ((k, v) in rootObj) {
                if (k == "items") put("items", enrichedItems) else put(k, v)
            }
        }
    }

    private suspend fun handleCustomMessage(runId: String, event: RuntimeEvent.PluginCustomMessage) {
        if (!event.display) return
        if (event.customType == CAPABILITIES_NOTICE_CUSTOM_TYPE ||
            event.customType == TODO_WRITE_CUSTOM_TYPE ||
            event.customType == GROUP_LIFECYCLE_NOTICE_CUSTOM_TYPE
        ) return
        val parsedPayload = runCatching {
            val trimmed = event.payload.trim()
            if (trimmed.isEmpty()) JsonNull else cardJson.parseToJsonElement(trimmed)
        }.getOrElse { JsonPrimitive(event.payload) }

        val cardObj = buildJsonObject {
            put("customType", event.customType)
            put("payload", parsedPayload)
            if (event.text.isNotBlank()) put("text", event.text)
        }
        val snapshot: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId[runId] ?: return@withLock null
            if (cardObj !in active.cards) {
                active.cards += cardObj
            }
            active.nextSnapshot(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            persistAndEmitReply(snapshot, syncRelayImmediate = true)
        }
    }

    private suspend fun handleRunFinished(runId: String, event: RuntimeEvent.RunFinished) {
        val terminal: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId.remove(runId) ?: return@withLock null
            pendingByDispatchId.remove(active.dispatchId)
            val finalStatus = when (event.status) {
                RunStatus.DONE -> GroupReplyStatus.DONE
                RunStatus.STOPPED -> GroupReplyStatus.ABORTED
                RunStatus.FAILED -> GroupReplyStatus.ERROR
            }
            // Keep accumulated multi-step assistant text across tool calls; fall back to event.text only when blank.
            val accumulated = active.text.toString()
            if (accumulated.isBlank() && event.text.isNotBlank()) {
                active.text.append(event.text)
            }
            active.pendingQuestion = null
            active.stage = null
            active.nextSnapshot(clock(), statusOverride = finalStatus)
        }
        if (terminal != null) {
            cancelTrailingDeltaSync(terminal)
            persistAndEmitReply(terminal, syncRelayImmediate = true)
        }
    }

    private suspend fun handleRunFailed(runId: String, event: RuntimeEvent.RunFailed) {
        val terminal: GroupReply? = trackerMutex.withLock {
            val active = activeByRunId.remove(runId) ?: return@withLock null
            pendingByDispatchId.remove(active.dispatchId)
            active.pendingQuestion = null
            active.stage = null
            active.nextSnapshot(
                now = clock(),
                statusOverride = GroupReplyStatus.ERROR,
                errorOverride = event.message,
            )
        }
        if (terminal != null) {
            cancelTrailingDeltaSync(terminal)
            persistAndEmitReply(terminal, syncRelayImmediate = true)
        }
    }

    private suspend fun handleDispatchTurnResult(result: BotDispatchTurnResult) {
        val terminal: GroupReply? = trackerMutex.withLock {
            val slot = pendingByDispatchId.remove(result.dispatchId)
                ?: result.runId.takeIf { it.isNotEmpty() }?.let { activeByRunId.remove(it) }
                ?: return@withLock null
            slot.runId?.let { activeByRunId.remove(it) }
            val finalStatus = when (result.status) {
                RunStatus.DONE -> GroupReplyStatus.DONE
                RunStatus.STOPPED -> GroupReplyStatus.ABORTED
                RunStatus.FAILED -> GroupReplyStatus.ERROR
            }
            if (slot.text.isEmpty() && result.summaryText.isNotBlank()) {
                slot.text.append(result.summaryText)
            }
            slot.pendingQuestion = null
            slot.stage = null
            slot.nextSnapshot(
                now = maxOf(clock(), result.finishedAt),
                statusOverride = finalStatus,
                errorOverride = result.errorMessage,
            )
        }
        if (terminal != null) {
            cancelTrailingDeltaSync(terminal)
            persistAndEmitReply(terminal, syncRelayImmediate = true)
        }
    }

    private suspend fun persistDeltaThrottled(reply: GroupReply, writeLocalStore: Boolean) {
        val key = replyKey(reply)
        val now = clock()
        if (writeLocalStore) {
            val lastLocal = lastLocalDeltaPersistAt[key] ?: 0L
            if (now - lastLocal >= LOCAL_DELTA_PERSIST_MS) {
                lastLocalDeltaPersistAt[key] = now
                val stored = groupStore.upsertReply(reply)
                if (stored != null) {
                    emitControl(GroupRuntimeEvent.ReplyUpdated(stored.groupId, stored.messageId, stored))
                }
            }
        }
        val gateway = relayGateway ?: return
        val lastRemote = lastRelaySyncAt[key] ?: 0L
        if (now - lastRemote >= RELAY_DELTA_SYNC_MS) {
            lastRelaySyncAt[key] = now
            enqueueRelayReplySync(reply)
        } else if (trailingDeltaSyncJobs[key]?.isActive != true) {
            val remainingMs = (RELAY_DELTA_SYNC_MS - (now - lastRemote)).coerceAtLeast(50L)
            trailingDeltaSyncJobs[key] = scope.launch {
                delay(remainingMs)
                val latestFromTracker = trackerMutex.withLock {
                    activeByRunId.values.firstOrNull {
                        it.groupId == reply.groupId && it.messageId == reply.messageId && it.botRef == reply.botRef
                    }?.let { active ->
                        GroupReply(
                            messageId = active.messageId,
                            groupId = active.groupId,
                            botRef = active.botRef,
                            botName = active.botName,
                            botAvatar = active.botAvatar,
                            deviceId = active.deviceId,
                            sessionId = active.sessionId,
                            runId = active.runId,
                            status = active.status ?: GroupReplyStatus.RUNNING,
                            text = active.text.toString(),
                            cards = active.cards.toList(),
                            pendingQuestion = active.pendingQuestion,
                            error = null,
                            updatedAt = clock(),
                            attempt = active.attempt,
                            revision = active.revision,
                            stage = active.stage,
                        )
                    }
                }
                val latestStored = runCatching { groupStore.getMessage(reply.groupId, reply.messageId) }.getOrNull()
                    ?.replies?.firstOrNull { it.botRef == reply.botRef }
                val candidate = latestFromTracker ?: latestStored ?: reply
                if (!candidate.status.isTerminal) {
                    lastRelaySyncAt[key] = clock()
                    enqueueRelayReplySync(candidate)
                }
            }
        }
    }

    private suspend fun persistAndEmitReply(
        reply: GroupReply,
        syncRelayImmediate: Boolean,
    ): GroupReply? {
        val stored = groupStore.upsertReply(reply)
        val effective = stored ?: reply
        if (stored != null && stored.text.isNotBlank()) {
            emitPreviewIfChanged(stored.groupId)
        }
        emitControl(GroupRuntimeEvent.ReplyUpdated(effective.groupId, effective.messageId, effective))
        if (syncRelayImmediate) {
            lastRelaySyncAt[replyKey(effective)] = clock()
            enqueueRelayReplySync(effective)
        }
        return stored
    }

    private suspend fun emitPreviewIfChanged(groupId: String) {
        val prev = groupsState.value.firstOrNull { it.id == groupId }
        val freshList = groupStore.listGroups()
        val fresh = freshList.firstOrNull { it.id == groupId }
        groupsState.value = freshList
        if (
            fresh != null &&
            (fresh.lastMessagePreview != prev?.lastMessagePreview || fresh.lastMessageAt != prev?.lastMessageAt)
        ) {
            emitControl(
                GroupRuntimeEvent.GroupPreviewUpdated(
                    groupId = groupId,
                    lastMessagePreview = fresh.lastMessagePreview,
                    lastMessageAt = fresh.lastMessageAt,
                ),
            )
        }
    }

    private suspend fun emitControl(event: GroupRuntimeEvent) {
        if (!eventsFlow.tryEmit(event)) {
            eventsFlow.emit(event)
        }
    }

    private fun cancelTrailingDeltaSync(reply: GroupReply) {
        trailingDeltaSyncJobs.remove(replyKey(reply))?.cancel()
    }

    private fun enqueueRelayReplySync(reply: GroupReply) {
        val gateway = relayGateway ?: return
        val key = replyKey(reply)
        synchronized(replySyncLock) {
            val current = dirtySyncReplies[key]
            if (current != null && !GroupStore.shouldPreferIncomingReply(current, reply)) {
                return
            }
            dirtySyncReplies[key] = reply
            val existing = activeSyncJobs[key]
            if (existing != null && existing.isActive) return
            activeSyncJobs[key] = scope.launch {
                while (true) {
                    val next = synchronized(replySyncLock) { dirtySyncReplies.remove(key) } ?: break
                    if (!gateway.isRelayGroupsOnline()) {
                        outboxStore.coalesceReply(next)
                    } else {
                        val outcome = runCatching { gateway.upsertGroupReplyRemote(next) }
                        outcome.onSuccess { synced ->
                            if (synced != null) {
                                groupStore.upsertReply(synced)
                            }
                        }.onFailure { err ->
                            if (!isPermanentOutboxError(err)) {
                                outboxStore.coalesceReply(next)
                                scheduleOutboxRetry()
                            }
                        }
                    }
                }
                synchronized(replySyncLock) {
                    if (!dirtySyncReplies.containsKey(key)) {
                        activeSyncJobs.remove(key)
                    } else {
                        // A newer update arrived between loop exit and job removal; ensure it gets flushed.
                        val pending = dirtySyncReplies.remove(key)
                        activeSyncJobs.remove(key)
                        if (pending != null) enqueueRelayReplySync(pending)
                    }
                }
            }
        }
    }

    private fun scheduleOutboxRetry() {
        val existing = outboxRetryJob
        if (existing != null && existing.isActive) return
        outboxRetryJob = scope.launch {
            var delayMs = 2_000L
            repeat(MAX_OUTBOX_RETRY_ATTEMPTS) {
                delay(delayMs)
                val gateway = relayGateway ?: return@launch
                if (!gateway.isRelayGroupsOnline()) return@launch
                val pending = outboxStore.list()
                if (pending.isEmpty()) return@launch
                if (flushOutbox().clean) return@launch
                delayMs = (delayMs * 2L).coerceAtMost(MAX_OUTBOX_RETRY_DELAY_MS)
            }
        }
    }

    private data class OutboxFlushResult(
        val clean: Boolean,
        val flushedAny: Boolean,
    )

    private suspend fun flushOutbox(): OutboxFlushResult = outboxFlushMutex.withLock {
        val gateway = relayGateway ?: return@withLock OutboxFlushResult(clean = true, flushedAny = false)
        if (!gateway.isRelayGroupsOnline()) return@withLock OutboxFlushResult(clean = false, flushedAny = false)
        var flushedAny = false
        while (true) {
            val ops = outboxStore.list()
            if (ops.isEmpty()) return@withLock OutboxFlushResult(clean = true, flushedAny = flushedAny)
            val op = ops.first()
            val result = runCatching { executeOutboxOp(gateway, op) }
            if (result.isSuccess) {
                flushedAny = true
                outboxStore.remove(op.clientOpId)
                continue
            }
            val err = result.exceptionOrNull()!!
            if (err is CancellationException) throw err
            if (isPermanentOutboxError(err)) {
                // Drop permanent client rejections (400/404/409/413/422) so they don't wedge the queue
                outboxStore.remove(op.clientOpId)
                continue
            }
            outboxStore.incrementRetry(op.clientOpId)
            return@withLock OutboxFlushResult(clean = false, flushedAny = flushedAny)
        }
        OutboxFlushResult(clean = true, flushedAny = flushedAny)
    }

    private suspend fun executeOutboxOp(gateway: GroupRelayGateway, op: GroupOutboxOp) {
        when (op.kind) {
            GroupOutboxOpKind.CREATE_GROUP -> {
                val localGroup = groupStore.getGroup(op.groupId)
                val name = localGroup?.name ?: op.name ?: return
                val brief = localGroup?.projectBrief ?: op.projectBrief.orEmpty()
                val wd = localGroup?.workingDir ?: op.workingDir
                val members = localGroup?.memberBotRefs ?: op.memberBotRefs
                val enabled = localGroup?.enabledInSuper ?: op.enabledInSuper ?: true
                gateway.createGroupRemote(
                    id = op.groupId,
                    name = name,
                    projectBrief = brief,
                    workingDir = wd,
                    memberBotRefs = members,
                    enabledInSuper = enabled,
                ) ?: throw IllegalStateException("Relay rejected group create")
            }
            GroupOutboxOpKind.UPDATE_GROUP -> {
                gateway.updateGroupRemote(
                    groupId = op.groupId,
                    name = op.name,
                    projectBrief = op.projectBrief,
                    workingDir = op.workingDir,
                    clearWorkingDir = op.clearWorkingDir,
                    enabledInSuper = op.enabledInSuper,
                ) ?: throw IllegalStateException("Relay rejected group update")
            }
            GroupOutboxOpKind.DELETE_GROUP -> {
                gateway.deleteGroupRemote(op.groupId) ?: throw IllegalStateException("Relay rejected group delete")
            }
            GroupOutboxOpKind.INVITE_MEMBERS -> {
                gateway.inviteGroupMembersRemote(op.groupId, op.memberBotRefs)
                    ?: throw IllegalStateException("Relay rejected invite")
            }
            GroupOutboxOpKind.KICK_MEMBER -> {
                val target = op.targetBotRef ?: return
                gateway.kickGroupMemberRemote(op.groupId, target)
                    ?: throw IllegalStateException("Relay rejected kick")
            }
            GroupOutboxOpKind.CREATE_MESSAGE -> {
                val msg = outboxStore.decodeMessage(op) ?: return
                val localLatest = groupStore.getMessage(op.groupId, msg.id) ?: msg
                val remoteMsg = gateway.createGroupMessageRemote(op.groupId, localLatest)
                    ?: throw IllegalStateException("Relay rejected message create")
                val stored = groupStore.appendOrMergeMessage(remoteMsg)
                emitControl(GroupRuntimeEvent.MessageAdded(stored.groupId, stored))
            }
            GroupOutboxOpKind.UPSERT_REPLY -> {
                val opReply = outboxStore.decodeReply(op) ?: return
                val storedReply = groupStore.getMessage(op.groupId, opReply.messageId)
                    ?.replies?.firstOrNull { it.botRef == opReply.botRef }
                val latest = if (storedReply != null && (
                        storedReply.attempt > opReply.attempt ||
                            (storedReply.attempt == opReply.attempt && storedReply.revision > opReply.revision)
                        )
                ) {
                    storedReply
                } else {
                    opReply
                }
                val synced = gateway.upsertGroupReplyRemote(latest)
                    ?: throw IllegalStateException("Relay rejected reply upsert")
                groupStore.upsertReply(synced)
                emitControl(GroupRuntimeEvent.ReplyUpdated(synced.groupId, synced.messageId, synced))
            }
        }
    }

    private suspend fun pendingStructuralGroupIds(): Set<String> {
        val ops = outboxStore.list()
        val ids = HashSet<String>()
        for (op in ops) {
            if (
                op.kind == GroupOutboxOpKind.CREATE_GROUP ||
                op.kind == GroupOutboxOpKind.UPDATE_GROUP ||
                op.kind == GroupOutboxOpKind.DELETE_GROUP ||
                op.kind == GroupOutboxOpKind.INVITE_MEMBERS ||
                op.kind == GroupOutboxOpKind.KICK_MEMBER
            ) {
                ids += op.groupId
            }
        }
        return ids
    }

    private suspend fun applyExternalGroupsSnapshot(
        nextGroups: List<ProjectGroup>,
        preservePendingGroupIds: Set<String> = emptySet(),
    ) {
        val (shrunkGroups, disappearedIds) = groupSnapshotMutex.withLock {
            val prevGroups = groupStore.listGroups()
            val finalGroups = if (preservePendingGroupIds.isEmpty()) {
                nextGroups
            } else {
                val prevById = prevGroups.associateBy { it.id }
                val deletedIds = outboxStore.list()
                    .filter { it.kind == GroupOutboxOpKind.DELETE_GROUP }
                    .mapTo(HashSet()) { it.groupId }
                val merged = nextGroups
                    .filterNot { it.id in deletedIds }
                    .map { remote ->
                        if (remote.id in preservePendingGroupIds) prevById[remote.id] ?: remote else remote
                    }
                    .toMutableList()
                val mergedIds = merged.mapTo(HashSet()) { it.id }
                for (pendingId in preservePendingGroupIds) {
                    if (pendingId !in deletedIds && pendingId !in mergedIds) {
                        prevById[pendingId]?.let { merged += it }
                    }
                }
                merged
            }
            groupStore.replaceGroups(finalGroups)
            groupsState.value = finalGroups
            emitControl(GroupRuntimeEvent.GroupsChanged(finalGroups))
            val prevNorm = prevGroups.map(::normalizeGroupForDiff)
            val nextNorm = finalGroups.map(::normalizeGroupForDiff)
            emitLifecycleNoticesForDiff(prevNorm, nextNorm)
            reconfigureAffectedLocalBots(prevGroups, finalGroups)
            val prevById = prevNorm.associateBy { it.id }
            val nextIds = nextNorm.mapTo(HashSet()) { it.id }
            val shrunk = nextNorm.filter { gNext ->
                val gPrev = prevById[gNext.id] ?: return@filter false
                gPrev.memberBotRefs.any { it !in gNext.memberBotRefs }
            }
            val gone = prevNorm.filter { it.id !in nextIds }.map { it.id }
            shrunk to gone
        }
        for (g in shrunkGroups) {
            onPruneGroupTimerMembers?.invoke(g.id, g.memberBotRefs)
        }
        for (removedId in disappearedIds) {
            onDeleteGroupTimers?.invoke(removedId)
        }
    }

    private suspend fun applyLocalGroupsMutation(prevGroups: List<ProjectGroup>) {
        val shrunkGroups = groupSnapshotMutex.withLock {
            val nextGroups = groupStore.listGroups()
            groupsState.value = nextGroups
            emitControl(GroupRuntimeEvent.GroupsChanged(nextGroups))
            val prevNorm = prevGroups.map(::normalizeGroupForDiff)
            val nextNorm = nextGroups.map(::normalizeGroupForDiff)
            emitLifecycleNoticesForDiff(prevNorm, nextNorm)
            reconfigureAffectedLocalBots(prevGroups, nextGroups)
            val prevById = prevNorm.associateBy { it.id }
            nextNorm.filter { gNext ->
                val gPrev = prevById[gNext.id] ?: return@filter false
                gPrev.memberBotRefs.any { it !in gNext.memberBotRefs }
            }
        }
        for (g in shrunkGroups) {
            onPruneGroupTimerMembers?.invoke(g.id, g.memberBotRefs)
        }
    }

    private fun normalizeGroupForDiff(group: ProjectGroup): ProjectGroup =
        group.copy(memberBotRefs = group.memberBotRefs.map(::canonicalizeRef).distinct())

    private suspend fun emitLifecycleNoticesForDiff(
        prevGroups: List<ProjectGroup>,
        nextGroups: List<ProjectGroup>,
    ) {
        val selfDeviceId = selfDeviceIdProvider()
        val now = clock()
        val botsByRef = botsProvider().associateBy { canonicalizeRef(it.botRef) }
        fun displayMember(ref: String): String {
            val canonical = canonicalizeRef(ref)
            return botsByRef[canonical]?.botName?.takeIf { it.isNotBlank() }
                ?: canonical.substringAfterLast(':', canonical)
        }
        fun localBotId(ref: String): String? {
            val parsed = SuperRuntime.parseAnyBotRef(ref, selfDeviceId) ?: return null
            return if (parsed.first == selfDeviceId || parsed.first == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) {
                parsed.second
            } else {
                null
            }
        }
        val prevById = prevGroups.associateBy { it.id }
        val nextById = nextGroups.associateBy { it.id }

        for (gNext in nextGroups) {
            val gPrev = prevById[gNext.id]
            val prevMembers = gPrev?.memberBotRefs.orEmpty()
            val nextMembers = gNext.memberBotRefs
            val added = nextMembers.filterNot { it in prevMembers }
            val removed = prevMembers.filterNot { it in nextMembers }
            val settingsChanges = if (gPrev != null) {
                buildList {
                    if (gPrev.name != gNext.name) add("name changed to \"${gNext.name}\"")
                    if (gPrev.projectBrief != gNext.projectBrief) {
                        add(
                            if (gNext.projectBrief.isBlank()) "project brief cleared"
                            else "project brief updated: ${gNext.projectBrief.trim().take(120)}",
                        )
                    }
                    if (gPrev.workingDir != gNext.workingDir) {
                        val wd = gNext.workingDir
                        add(
                            if (wd == null) "working directory reset to default"
                            else "working directory changed to ${wd.path} (${resolveDeviceDisplayName(wd.deviceId, botsProvider())})",
                        )
                    }
                }
            } else {
                emptyList()
            }

            for (ref in nextMembers) {
                val botId = localBotId(ref) ?: continue
                if (gPrev == null || ref in added) {
                    val wdInfo = gNext.workingDir?.let { "; workingDir=${it.path}" }.orEmpty()
                    val briefInfo = gNext.projectBrief.takeIf { it.isNotBlank() }?.let { "; brief=${it.trim().take(120)}" }.orEmpty()
                    val others = nextMembers.filterNot { it == ref }.joinToString(", ", transform = ::displayMember)
                    val membersInfo = if (others.isNotEmpty()) "; members=$others" else ""
                    groupStore.enqueueLifecycleNotice(
                        botId,
                        GroupLifecycleNotice(
                            kind = GroupLifecycleEventKind.JOINED,
                            groupId = gNext.id,
                            groupName = gNext.name,
                            summary = "Joined group \"${gNext.name}\"$wdInfo$briefInfo$membersInfo.",
                            timestamp = now,
                        ),
                    )
                } else {
                    val otherAdded = added.filterNot { it == ref }
                    if (otherAdded.isNotEmpty()) {
                        groupStore.enqueueLifecycleNotice(
                            botId,
                            GroupLifecycleNotice(
                                kind = GroupLifecycleEventKind.MEMBER_JOINED,
                                groupId = gNext.id,
                                groupName = gNext.name,
                                summary = "Added member(s): ${otherAdded.joinToString(", ", transform = ::displayMember)}.",
                                timestamp = now,
                            ),
                        )
                    }
                    val otherRemoved = removed.filterNot { it == ref }
                    if (otherRemoved.isNotEmpty()) {
                        groupStore.enqueueLifecycleNotice(
                            botId,
                            GroupLifecycleNotice(
                                kind = GroupLifecycleEventKind.MEMBER_REMOVED,
                                groupId = gNext.id,
                                groupName = gNext.name,
                                summary = "Removed member(s): ${otherRemoved.joinToString(", ", transform = ::displayMember)}.",
                                timestamp = now,
                            ),
                        )
                    }
                    if (settingsChanges.isNotEmpty()) {
                        groupStore.enqueueLifecycleNotice(
                            botId,
                            GroupLifecycleNotice(
                                kind = GroupLifecycleEventKind.SETTINGS_UPDATED,
                                groupId = gNext.id,
                                groupName = gNext.name,
                                summary = settingsChanges.joinToString("; ") + ".",
                                timestamp = now,
                            ),
                        )
                    }
                }
            }
        }

        for (gPrev in prevGroups) {
            val gNext = nextById[gPrev.id]
            val removedRefs = if (gNext == null) {
                gPrev.memberBotRefs
            } else {
                gPrev.memberBotRefs.filterNot { it in gNext.memberBotRefs }
            }
            for (ref in removedRefs) {
                val botId = localBotId(ref) ?: continue
                val isDisband = gNext == null
                groupStore.enqueueLifecycleNotice(
                    botId,
                    GroupLifecycleNotice(
                        kind = if (isDisband) GroupLifecycleEventKind.GROUP_DISBANDED else GroupLifecycleEventKind.REMOVED_FROM_GROUP,
                        groupId = gPrev.id,
                        groupName = gPrev.name,
                        summary = if (isDisband) {
                            "Group \"${gPrev.name}\" was disbanded; your working directory and tools reverted to your standalone workspace."
                        } else {
                            "You were removed from group \"${gPrev.name}\"; your working directory and tools reverted to your standalone workspace."
                        },
                        timestamp = now,
                    ),
                )
            }
        }
    }

    private suspend fun cancelGroupTrackedTurns(groupId: String, targetBotRef: String?) {
        val (toCancel, activeBotIdsToStop) = trackerMutex.withLock {
            val cancelled = mutableListOf<Pair<String, String>>()
            val pendingIt = pendingByDispatchId.entries.iterator()
            while (pendingIt.hasNext()) {
                val entry = pendingIt.next()
                val slot = entry.value
                if (slot.groupId == groupId && (targetBotRef == null || slot.botRef == targetBotRef)) {
                    cancelled += slot.botId to slot.dispatchId
                    pendingIt.remove()
                }
            }
            val activeIds = mutableSetOf<String>()
            val activeIt = activeByRunId.entries.iterator()
            while (activeIt.hasNext()) {
                val entry = activeIt.next()
                val slot = entry.value
                if (slot.groupId == groupId && (targetBotRef == null || slot.botRef == targetBotRef)) {
                    activeIds += slot.botId
                    activeIt.remove()
                }
            }
            cancelled to activeIds.toList()
        }
        for ((botId, dispatchId) in toCancel) {
            runCatching { runtimeHost.cancelQueuedDispatch(botId, dispatchId) }
        }
        for (botId in activeBotIdsToStop) {
            runCatching { runtimeHost.stopBot(botId, cancelQueuedDispatches = false) }
        }
    }

    private suspend fun reconfigureAffectedLocalBots(
        prevGroups: List<ProjectGroup>,
        nextGroups: List<ProjectGroup>,
    ) {
        val selfDeviceId = selfDeviceIdProvider()
        val prevByRef = mapGroupByLocalBotRef(prevGroups, selfDeviceId)
        val nextByRef = mapGroupByLocalBotRef(nextGroups, selfDeviceId)
        val affectedRefs = (prevByRef.keys + nextByRef.keys).distinct().filter { ref ->
            prevByRef[ref]?.signature() != nextByRef[ref]?.signature()
        }
        for (ref in affectedRefs) {
            val botId = SuperRuntime.parseAnyBotRef(ref, selfDeviceId)?.second ?: continue
            if (runtimeHost.botSessionId(botId) != null) {
                runCatching { runtimeHost.reconfigureBotSession(botId, forceReattach = true) }
            }
        }
    }

    private fun mapGroupByLocalBotRef(groups: List<ProjectGroup>, selfDeviceId: String): Map<String, ProjectGroup> {
        val out = HashMap<String, ProjectGroup>()
        for (group in groups) {
            for (ref in group.memberBotRefs) {
                val parsed = SuperRuntime.parseAnyBotRef(ref, selfDeviceId) ?: continue
                if (parsed.first == selfDeviceId || parsed.first == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) {
                    out[SuperRuntime.canonicalBotRef(selfDeviceId, parsed.second)] = group
                }
            }
        }
        return out
    }

    private fun ProjectGroup.signature(): String =
        "$id|$name|$projectBrief|$enabledInSuper|${workingDir?.deviceId.orEmpty()}:${workingDir?.path.orEmpty()}|${memberBotRefs.sorted().joinToString(",")}"

    private suspend fun canonicalizeAndValidateMembers(
        candidateRefs: List<String>,
        targetGroupId: String?,
    ): List<String> {
        val normalized = candidateRefs.map(::canonicalizeRef).filter { it.isNotEmpty() }.distinct()
        if (normalized.isEmpty()) return emptyList()
        val botsByRef = botsProvider().associateBy { canonicalizeRef(it.botRef) }
        val currentGroups = groupStore.listGroups()
        for (ref in normalized) {
            val parsed = SuperRuntime.parseAnyBotRef(ref, selfDeviceIdProvider())
            if (parsed?.second == "home" || botsByRef[ref]?.isHome == true) {
                throw IllegalArgumentException("Home bot cannot join a group: $ref")
            }
            val occupied = currentGroups.firstOrNull { grp -> grp.id != targetGroupId && ref in grp.memberBotRefs }
            if (occupied != null) {
                throw IllegalStateException("Bot $ref already belongs to group ${occupied.name}")
            }
        }
        return normalized
    }

    private suspend fun stageAttachmentsForDevice(
        groupId: String,
        messageId: String,
        attachments: List<GroupAttachmentMeta>,
        targetDeviceId: String,
        localSourceOverrides: Map<String, File> = emptyMap(),
    ): Pair<List<Pair<GroupAttachmentMeta, String>>, List<Pair<GroupAttachmentMeta, String>>> {
        val selfDevId = selfDeviceIdProvider()
        val resolved = mutableListOf<Pair<GroupAttachmentMeta, String>>()
        val missing = mutableListOf<Pair<GroupAttachmentMeta, String>>()
        for (att in attachments) {
            val already = att.stagedDevices[targetDeviceId]
            if (!already.isNullOrBlank()) {
                resolved += att to already
                continue
            }
            if (targetDeviceId == selfDevId) {
                val localFile = resolveLocalSourceFileForAttachment(groupId, att, localSourceOverrides[att.id])
                if (localFile != null && localFile.isFile) {
                    val path = localFile.absolutePath
                    groupStore.updateMessageAttachmentStagedPath(groupId, messageId, att.id, targetDeviceId, path)
                    emitControl(
                        GroupRuntimeEvent.AttachmentTransferProgress(
                            groupId = groupId,
                            messageId = messageId,
                            attachmentId = att.id,
                            targetDeviceId = targetDeviceId,
                            transferred = att.size,
                            total = att.size,
                            status = "done",
                        ),
                    )
                    resolved += att to path
                } else {
                    val err = "source file unavailable"
                    emitControl(
                        GroupRuntimeEvent.AttachmentTransferProgress(
                            groupId = groupId,
                            messageId = messageId,
                            attachmentId = att.id,
                            targetDeviceId = targetDeviceId,
                            transferred = 0L,
                            total = att.size,
                            status = "error",
                            error = err,
                        ),
                    )
                    missing += att to err
                }
                continue
            }
            val fileClient = remoteFileClient
            if (fileClient == null) {
                missing += att to "remote file client unavailable"
                continue
            }
            val sourceFile = resolveLocalSourceFileForAttachment(groupId, att, localSourceOverrides[att.id])
            if (sourceFile == null || !sourceFile.isFile) {
                val err = "source file unavailable"
                emitControl(
                    GroupRuntimeEvent.AttachmentTransferProgress(
                        groupId = groupId,
                        messageId = messageId,
                        attachmentId = att.id,
                        targetDeviceId = targetDeviceId,
                        transferred = 0L,
                        total = att.size,
                        status = "error",
                        error = err,
                    ),
                )
                missing += att to err
                continue
            }
            val stagingRoot = resolveDeviceStagingRoot(fileClient, targetDeviceId)
            if (stagingRoot == null) {
                val err = "device storage root unavailable"
                emitControl(
                    GroupRuntimeEvent.AttachmentTransferProgress(
                        groupId = groupId,
                        messageId = messageId,
                        attachmentId = att.id,
                        targetDeviceId = targetDeviceId,
                        transferred = 0L,
                        total = att.size,
                        status = "error",
                        error = err,
                    ),
                )
                missing += att to err
                continue
            }
            val safeGroupId = sanitizeAttachmentSegment(groupId, fallback = "group")
            val safeAttId = sanitizeAttachmentSegment(att.id, fallback = "att")
            val safeName = sanitizeGroupAttachmentFileName(att.name)
            val remotePath = "${stagingRoot.trimEnd('/')}/$safeGroupId/${safeAttId}_$safeName"
            val totalBytes = sourceFile.length().coerceAtLeast(att.size)
            emitControl(
                GroupRuntimeEvent.AttachmentTransferProgress(
                    groupId = groupId,
                    messageId = messageId,
                    attachmentId = att.id,
                    targetDeviceId = targetDeviceId,
                    transferred = 0L,
                    total = totalBytes,
                    status = "staging",
                ),
            )
            var lastProgressEmitAt = 0L
            val uploadRes = try {
                sourceFile.inputStream().buffered().use { stream ->
                    fileClient.uploadDeviceFromStream(
                        deviceId = targetDeviceId,
                        remotePath = remotePath,
                        inputStream = stream,
                        totalBytes = totalBytes,
                        overwrite = true,
                    ) { progress ->
                        val nowMs = clock()
                        if (nowMs - lastProgressEmitAt >= ATTACHMENT_PROGRESS_INTERVAL_MS ||
                            progress.transferred >= totalBytes
                        ) {
                            lastProgressEmitAt = nowMs
                            eventsFlow.tryEmit(
                                GroupRuntimeEvent.AttachmentTransferProgress(
                                    groupId = groupId,
                                    messageId = messageId,
                                    attachmentId = att.id,
                                    targetDeviceId = targetDeviceId,
                                    transferred = progress.transferred,
                                    total = totalBytes,
                                    status = "staging",
                                ),
                            )
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                RemoteFileResult.Error("internal", err.message ?: "upload failed")
            }
            when (uploadRes) {
                is RemoteFileResult.Ok -> {
                    groupStore.updateMessageAttachmentStagedPath(
                        groupId = groupId,
                        messageId = messageId,
                        attachmentId = att.id,
                        deviceId = targetDeviceId,
                        remotePath = remotePath,
                    )
                    emitControl(
                        GroupRuntimeEvent.AttachmentTransferProgress(
                            groupId = groupId,
                            messageId = messageId,
                            attachmentId = att.id,
                            targetDeviceId = targetDeviceId,
                            transferred = totalBytes,
                            total = totalBytes,
                            status = "done",
                        ),
                    )
                    resolved += att to remotePath
                }
                is RemoteFileResult.Error -> {
                    emitControl(
                        GroupRuntimeEvent.AttachmentTransferProgress(
                            groupId = groupId,
                            messageId = messageId,
                            attachmentId = att.id,
                            targetDeviceId = targetDeviceId,
                            transferred = 0L,
                            total = totalBytes,
                            status = "error",
                            error = uploadRes.message,
                        ),
                    )
                    missing += att to uploadRes.message
                }
            }
        }
        return resolved to missing
    }

    private suspend fun resolveDeviceStagingRoot(
        fileClient: RemoteFileClient,
        deviceId: String,
    ): String? {
        deviceStagingRootCache[deviceId]?.let { return it }
        val res = fileClient.deviceRoots(deviceId)
        val roots = (res as? RemoteFileResult.Ok)?.value.orEmpty()
        if (roots.isEmpty()) return null
        val soraRoot = roots.firstOrNull {
            it.label.equals("Sora", ignoreCase = true) ||
                it.label.equals("Sora Files", ignoreCase = true) ||
                it.path.trimEnd('/').endsWith("/.sora")
        }
        val base = if (soraRoot != null) {
            soraRoot.path.trimEnd('/')
        } else {
            "${roots.first().path.trimEnd('/')}/.sora"
        }
        val resolved = "$base/group-attachments"
        deviceStagingRootCache[deviceId] = resolved
        return resolved
    }

    private suspend fun resolveLocalSourceFileForAttachment(
        groupId: String,
        att: GroupAttachmentMeta,
        overrideFile: File?,
    ): File? {
        if (overrideFile != null && overrideFile.isFile) return overrideFile
        val selfDevId = selfDeviceIdProvider()
        if (att.sourcePath.isNotBlank() && att.sourceDeviceId == selfDevId) {
            val candidate = File(att.sourcePath)
            if (candidate.isFile) return candidate
        }
        att.stagedDevices[selfDevId]?.let { staged ->
            val candidate = File(staged)
            if (candidate.isFile) return candidate
        }
        val safeGroupId = sanitizeAttachmentSegment(groupId, fallback = "group")
        val safeAttId = sanitizeAttachmentSegment(att.id, fallback = "att")
        val safeName = sanitizeGroupAttachmentFileName(att.name)
        val cacheRootCanon = resolveCanonicalWithAncestor(stagingCacheDir) ?: return null
        val cacheDir = File(File(cacheRootCanon, safeGroupId), safeAttId)
        val cacheDirCanon = resolveCanonicalWithAncestor(cacheDir) ?: return null
        if (!isInsideOrEqualCanonicalDir(cacheRootCanon, cacheDirCanon)) return null
        val expectedSha = att.sha256.trim().lowercase().takeIf { it.isNotEmpty() }
        val cachedDirect = File(cacheDirCanon, "${safeAttId}_$safeName")
        if (cachedDirect.isFile) {
            if (expectedSha == null || runCatching { computeFileSha256(cachedDirect) }.getOrNull() == expectedSha) {
                return cachedDirect
            }
            runCatching { cachedDirect.delete() }
        }
        val fileClient = remoteFileClient ?: return null
        val candidates = buildList {
            if (att.sourceDeviceId.isNotBlank() && att.sourcePath.isNotBlank()) {
                add(att.sourceDeviceId to att.sourcePath)
            }
            for ((devId, remotePath) in att.stagedDevices) {
                if (devId != selfDevId && remotePath.isNotBlank()) {
                    add(devId to remotePath)
                }
            }
        }
        for ((devId, remotePath) in candidates) {
            val preCached = fileClient.cachedDeviceFile(devId, remotePath, cacheDirCanon)
            if (preCached != null && preCached.isFile) {
                if (expectedSha == null || runCatching { computeFileSha256(preCached) }.getOrNull() == expectedSha) {
                    return preCached
                }
                runCatching { preCached.delete() }
            }
            val dl = fileClient.downloadDeviceToCacheFile(devId, remotePath, cacheDirCanon)
            if (dl is RemoteFileResult.Ok && dl.value.isFile) {
                if (expectedSha == null || runCatching { computeFileSha256(dl.value) }.getOrNull() == expectedSha) {
                    return dl.value
                }
                runCatching { dl.value.delete() }
            }
        }
        return null
    }

    private fun sanitizeAttachmentSegment(raw: String, fallback: String): String {
        val clean = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
        return if (clean.isEmpty() || clean == "." || clean == "..") fallback else clean.take(96)
    }

    private fun formatPromptWithAttachments(
        baseText: String,
        resolvedAttachments: List<Pair<GroupAttachmentMeta, String>>,
        missingAttachments: List<Pair<GroupAttachmentMeta, String>>,
    ): String {
        if (resolvedAttachments.isEmpty() && missingAttachments.isEmpty()) return baseText
        return buildString {
            if (baseText.isNotBlank()) {
                append(baseText)
                append("\n\n")
            }
            append("<attachments>\n")
            for ((att, path) in resolvedAttachments) {
                append("- ${att.name} (${att.mimeType}, ${att.size} bytes, sha256=${att.sha256.take(12)}): $path\n")
            }
            for ((att, err) in missingAttachments) {
                append("- ${att.name} (staging unavailable: $err)\n")
            }
            append("</attachments>")
        }
    }

    private fun sanitizeGroupAttachmentFileName(raw: String): String {
        val base = raw.trim().substringAfterLast('/').substringAfterLast('\\')
            .replace("\u0000", "")
            .replace("..", "_")
            .filter { it >= ' ' && it != ':' && it != '*' && it != '?' && it != '"' && it != '<' && it != '>' && it != '|' }
            .trim()
        return base.take(160).ifEmpty { "attachment.bin" }
    }

    private suspend fun forceAbortReplyOffline(
        groupId: String,
        messageId: String,
        botRef: String,
        reason: String,
    ) {
        val canonicalRef = canonicalizeRef(botRef)
        val existing = groupStore.getMessage(groupId, messageId)
            ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef } ?: return
        if (existing.status.isTerminal && existing.pendingQuestion == null) return
        val nextStatus = if (existing.status.isTerminal) existing.status else GroupReplyStatus.ABORTED
        val aborted = existing.copy(
            status = nextStatus,
            stage = null,
            pendingQuestion = null,
            error = existing.error?.takeIf { it.isNotBlank() } ?: reason,
            revision = maxOf(1L, existing.revision + 1L),
            updatedAt = maxOf(clock(), existing.updatedAt + 1L),
        )
        persistAndEmitReply(aborted, syncRelayImmediate = true)
    }

    private suspend fun forceAbortGroupRepliesOffline(
        groupId: String,
        targetBotRef: String?,
        deviceId: String?,
        messageId: String?,
        includeQueued: Boolean,
    ) {
        val canonicalTarget = targetBotRef?.let(::canonicalizeRef)
        val feedMessages = groupStore.listMessages(groupId, limit = 100).messages
            .let { list -> if (messageId != null) list.filter { it.id == messageId } else list }
        val now = clock()
        for (msg in feedMessages) {
            for (r in msg.replies) {
                if (r.status.isTerminal) continue
                if (!includeQueued && r.status == GroupReplyStatus.QUEUED) continue
                val matchesTarget = canonicalTarget != null && canonicalizeRef(r.botRef) == canonicalTarget
                val matchesDevice = deviceId != null && (r.deviceId == deviceId || r.botRef.startsWith("bot:$deviceId:"))
                if (!matchesTarget && !matchesDevice) continue
                val aborted = r.copy(
                    status = GroupReplyStatus.ABORTED,
                    stage = null,
                    pendingQuestion = null,
                    error = "Host offline",
                    revision = maxOf(1L, r.revision + 1L),
                    updatedAt = maxOf(now, r.updatedAt + 1L),
                )
                persistAndEmitReply(aborted, syncRelayImmediate = true)
            }
        }
    }

    private data class RetryDispatchSetup(
        val group: ProjectGroup,
        val message: GroupMessage,
        val target: GroupBotTarget,
        val isLocalTarget: Boolean,
        val stored: GroupReply,
    )

    private data class OnDeviceRemovedResult(
        val prevGroups: List<ProjectGroup>,
        val nextGroups: List<ProjectGroup>,
        val offlineReplies: List<GroupReply>,
        val shrunkGroups: List<ProjectGroup>,
    )

    private fun canonicalizeRef(ref: String): String =
        SuperRuntime.toCanonicalBotRef(ref, selfDeviceIdProvider())

    private fun replyKey(reply: GroupReply): String =
        "${reply.groupId}:${reply.messageId}:${reply.botRef}"

    private fun dispatchIdFor(groupId: String, messageId: String, botRef: String, attempt: Int): String =
        "grp:$groupId:$messageId:$botRef:a$attempt"

    private fun sanitizeReplyAvatar(raw: String?): String? {
        val clean = raw?.trim() ?: return null
        if (clean.isEmpty() || clean.length > 512 || clean.startsWith("data:")) return null
        return clean
    }

    private fun isPermanentOutboxError(error: Throwable): Boolean {
        val relayErr = error as? RelayException ?: return false
        val code = relayErr.httpStatus ?: return false
        return code in 400..499 && code != 401 && code != 403 && code != 408 && code != 429
    }

    private fun coarseStageForTool(toolName: String): String {
        val lower = toolName.trim().lowercase()
        return when {
            lower.contains("read") || lower.contains("list") || lower.contains("glob") ||
                lower.contains("grep") || lower.contains("stat") || lower.contains("inspect") ||
                lower == "find" || lower == "ls" -> "reading"
            lower.contains("edit") || lower.contains("write") || lower.contains("patch") ||
                lower.contains("mkdir") || lower.contains("rename") || lower.contains("delete") -> "editing"
            lower.contains("search") || lower.contains("web") || lower.contains("fetch") ||
                lower.contains("browser") -> "searching"
            else -> "running"
        }
    }

    private class TrackedGroupTurn(
        val dispatchId: String,
        val groupId: String,
        val messageId: String,
        val botRef: String,
        val botId: String,
        val botName: String,
        val botAvatar: String?,
        val deviceId: String,
        var sessionId: String,
        val attempt: Int,
        var runId: String? = null,
        var revision: Long = 1L,
        var status: GroupReplyStatus? = null,
        var stage: String? = null,
        val text: StringBuilder = StringBuilder(),
        var sawToolSinceLastText: Boolean = false,
        val cards: MutableList<JsonElement> = mutableListOf(),
        var pendingQuestion: GroupReplyQuestion? = null,
    ) {
        fun nextSnapshot(
            now: Long,
            statusOverride: GroupReplyStatus,
            errorOverride: String? = null,
        ): GroupReply {
            status = statusOverride
            revision += 1L
            return GroupReply(
                messageId = messageId,
                groupId = groupId,
                botRef = botRef,
                botName = botName,
                botAvatar = botAvatar,
                deviceId = deviceId,
                sessionId = sessionId,
                runId = runId,
                status = statusOverride,
                text = text.toString(),
                cards = cards.toList(),
                pendingQuestion = pendingQuestion,
                error = errorOverride,
                updatedAt = now,
                attempt = attempt,
                revision = revision,
                stage = stage,
            )
        }
    }

    companion object {
        private const val MAX_BOT_PERSONA_CHARS = 16_384
        private const val LOCAL_DELTA_PERSIST_MS = 200L
        private const val RELAY_DELTA_SYNC_MS = 500L
        private const val ATTACHMENT_PROGRESS_INTERVAL_MS = 150L
        private const val MAX_OUTBOX_RETRY_ATTEMPTS = 12
        private const val MAX_OUTBOX_RETRY_DELAY_MS = 300_000L
        private const val TODO_WRITE_CUSTOM_TYPE = "todo_write"
        private val PRESENT_ARTIFACT_TYPES = setOf("file", "image", "video", "html")
        private val OFFLINE_ERROR_CODES = setOf("device_offline", "offline", "not_connected", "unreachable", "timeout")
    }
}
