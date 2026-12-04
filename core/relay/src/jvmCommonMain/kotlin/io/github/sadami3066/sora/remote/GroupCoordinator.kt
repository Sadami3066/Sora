package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.GroupRelayGateway
import io.github.sadami3066.sora.data.relay.GroupRelayPushEvent
import io.github.sadami3066.sora.data.relay.RelayFrames
import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import io.github.sadami3066.sora.data.relay.RouteImagePart
import io.github.sadami3066.sora.runtime.AgentRuntime
import io.github.sadami3066.sora.runtime.CAPABILITIES_NOTICE_CUSTOM_TYPE
import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupReplyQuestion
import io.github.sadami3066.sora.runtime.GroupReplyStatus
import io.github.sadami3066.sora.runtime.GroupRuntimeEvent
import io.github.sadami3066.sora.runtime.GroupStore
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ImagePart
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.toGroupReplyQuestion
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
 * @mention targeting, FIFO busy-session correlation, owner-side Relay persistence, and Group prompt context.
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
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val groupsState = MutableStateFlow<List<ProjectGroup>>(emptyList())
    val groups: StateFlow<List<ProjectGroup>> = groupsState.asStateFlow()

    private val eventsFlow = MutableSharedFlow<GroupRuntimeEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<GroupRuntimeEvent> = eventsFlow.asSharedFlow()

    private val trackerMutex = Mutex()
    private val sessionTrackers = HashMap<String, SessionGroupTracker>()

    private val dirtySyncReplies = ConcurrentHashMap<String, GroupReply>()
    private val activeSyncJobs = ConcurrentHashMap<String, Job>()
    private val trailingDeltaSyncJobs = ConcurrentHashMap<String, Job>()
    private val lastRelaySyncAt = ConcurrentHashMap<String, Long>()
    private val lastLocalDeltaPersistAt = ConcurrentHashMap<String, Long>()

    private val cardJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    init {
        scope.launch {
            groupsState.value = runCatching { groupStore.listGroups() }.getOrDefault(emptyList())
        }
        observeRelayPushEvents()
        observeRuntimeEvents()
        observeQuestions()
    }

    private fun observeRelayPushEvents() {
        val gateway = relayGateway ?: return
        scope.launch {
            gateway.relayGroupPushEvents.collect { push ->
                when (push) {
                    is GroupRelayPushEvent.GroupsSynced -> applyExternalGroupsSnapshot(push.groups)
                    is GroupRelayPushEvent.MessageChanged -> {
                        val stored = groupStore.appendOrMergeMessage(push.message)
                        emitGroupsSnapshotOnly()
                        eventsFlow.tryEmit(GroupRuntimeEvent.MessageAdded(stored.groupId, stored))
                    }
                    is GroupRelayPushEvent.ReplyChanged -> {
                        val stored = groupStore.upsertReply(push.reply) ?: return@collect
                        if (stored.text.isNotBlank()) emitGroupsSnapshotOnly()
                        eventsFlow.tryEmit(GroupRuntimeEvent.ReplyUpdated(stored.groupId, stored.messageId, stored))
                    }
                }
            }
        }
    }

    private fun observeRuntimeEvents() {
        scope.launch {
            runtimeHost.events.collect { sessionEvent ->
                val sessionId = sessionEvent.sessionId
                when (val event = sessionEvent.event) {
                    is RuntimeEvent.RunStarted -> handleRunStarted(sessionId, event.runId)
                    is RuntimeEvent.TextDelta -> handleTextDelta(sessionId, event.runId, event.text)
                    is RuntimeEvent.PluginCustomMessage -> handleCustomMessage(sessionId, event)
                    is RuntimeEvent.RunFinished -> handleRunFinished(sessionId, event)
                    is RuntimeEvent.RunFailed -> handleRunFailed(sessionId, event)
                    is RuntimeEvent.ReasoningDelta,
                    is RuntimeEvent.ToolStarted,
                    is RuntimeEvent.ToolCallStarted,
                    is RuntimeEvent.ToolFinished,
                    is RuntimeEvent.ActivityChanged,
                    -> Unit // Intentionally hidden in minimalist Group timeline
                    else -> Unit
                }
            }
        }
    }

    private fun observeQuestions() {
        scope.launch {
            questionCenter.pending.collect { pendingList ->
                val bySession = pendingList.groupBy { it.sessionId }
                val updates = mutableListOf<GroupReply>()
                trackerMutex.withLock {
                    for ((sessionId, tracker) in sessionTrackers) {
                        val active = tracker.active ?: continue
                        val match = bySession[sessionId]?.lastOrNull()
                        val nextQuestion: GroupReplyQuestion? = match?.toGroupReplyQuestion()
                        if (active.pendingQuestion != nextQuestion) {
                            active.pendingQuestion = nextQuestion
                            updates += active.toGroupReply(clock(), statusOverride = GroupReplyStatus.RUNNING)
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

    suspend fun syncGroupsFromRelay(): List<ProjectGroup> {
        val gateway = relayGateway ?: return listGroups()
        val fetched = gateway.fetchGroupsRemote() ?: return listGroups()
        applyExternalGroupsSnapshot(fetched)
        return fetched
    }

    suspend fun createGroup(
        name: String,
        projectBrief: String = "",
        workingDir: GroupWorkingDir? = null,
        memberBotRefs: List<String> = emptyList(),
        id: String? = null,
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
        val created = if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.createGroupRemote(
                id = groupId,
                name = cleanName,
                projectBrief = projectBrief,
                workingDir = workingDir,
                memberBotRefs = normalizedRefs,
            ) ?: error("Failed to create group on relay")
            val nextList = res.groups ?: (groupStore.listGroups().filterNot { it.id == res.group.id } + res.group)
            applyExternalGroupsSnapshot(nextList)
            res.group
        } else {
            val prevGroups = groupStore.listGroups()
            val local = groupStore.createGroup(
                id = groupId,
                name = cleanName,
                projectBrief = projectBrief,
                workingDir = workingDir,
                memberBotRefs = normalizedRefs,
            )
            applyLocalGroupsMutation(prevGroups)
            local
        }
        return created
    }

    suspend fun updateGroup(
        groupId: String,
        name: String? = null,
        projectBrief: String? = null,
        workingDir: GroupWorkingDir? = null,
        clearWorkingDir: Boolean = false,
    ): ProjectGroup {
        val prevGroups = groupStore.listGroups()
        val gateway = relayGateway
        return if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.updateGroupRemote(
                groupId = groupId,
                name = name,
                projectBrief = projectBrief,
                workingDir = workingDir,
                clearWorkingDir = clearWorkingDir,
            ) ?: error("Failed to update group on relay")
            val nextList = res.groups ?: (prevGroups.map { if (it.id == res.group.id) res.group else it })
            applyExternalGroupsSnapshot(nextList)
            res.group
        } else {
            val updated = groupStore.updateGroup(
                id = groupId,
                name = name,
                projectBrief = projectBrief,
                workingDir = workingDir,
                clearWorkingDir = clearWorkingDir,
            )
            applyLocalGroupsMutation(prevGroups)
            updated
        }
    }

    suspend fun deleteGroup(groupId: String) {
        val prevGroups = groupStore.listGroups()
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            val remaining = gateway.deleteGroupRemote(groupId)
                ?: error("Failed to disband group on relay")
            applyExternalGroupsSnapshot(remaining)
        } else {
            val removed = groupStore.deleteGroup(groupId)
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
        return if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.inviteGroupMembersRemote(groupId, normalizedRefs)
                ?: error("Failed to invite group members on relay")
            val nextList = res.groups ?: prevGroups.map { if (it.id == res.group.id) res.group else it }
            applyExternalGroupsSnapshot(nextList)
            res.group
        } else {
            val updated = groupStore.inviteMembers(groupId, normalizedRefs)
            applyLocalGroupsMutation(prevGroups)
            updated
        }
    }

    suspend fun kickMember(groupId: String, botRef: String): ProjectGroup {
        val canonical = canonicalizeRef(botRef)
        val prevGroups = groupStore.listGroups()
        val gateway = relayGateway
        return if (gateway != null && gateway.isRelayGroupsOnline()) {
            val res = gateway.kickGroupMemberRemote(groupId, canonical)
                ?: error("Failed to remove member on relay")
            val nextList = res.groups ?: prevGroups.map { if (it.id == res.group.id) res.group else it }
            applyExternalGroupsSnapshot(nextList)
            res.group
        } else {
            val updated = groupStore.kickMember(groupId, canonical)
            applyLocalGroupsMutation(prevGroups)
            updated
        }
    }

    suspend fun removeBotReferences(botRef: String) {
        val canonical = canonicalizeRef(botRef)
        val prevGroups = groupStore.listGroups()
        val matchingGroups = prevGroups.filter { canonical in it.memberBotRefs }
        if (matchingGroups.isEmpty()) return
        val gateway = relayGateway
        if (gateway != null && gateway.isRelayGroupsOnline()) {
            for (group in matchingGroups) {
                runCatching { gateway.kickGroupMemberRemote(group.id, canonical) }
            }
            syncGroupsFromRelay()
        } else {
            groupStore.removeBotFromAllGroups(canonical)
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
                groupStore.mergeRemoteMessages(groupId, remotePage.messages)
            }
        }
        return groupStore.listMessages(groupId, limit = limit, beforeSeq = beforeSeq)
    }

    suspend fun sendMessage(
        groupId: String,
        text: String,
        images: List<GroupMessageImage> = emptyList(),
        targetBotRefs: List<String> = emptyList(),
    ): GroupMessage {
        val group = groupStore.getGroup(groupId)
            ?: throw NoSuchElementException("Group not found: $groupId")
        val trimmedText = text.trim()
        require(trimmedText.isNotEmpty() || images.isNotEmpty()) { "Message text or images is required" }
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

        val initialReplies = effectiveTargetRefs.map { ref ->
            val target = knownBots[ref]
            val parsed = SuperRuntime.parseAnyBotRef(ref, selfDeviceIdProvider())
            val deviceId = target?.deviceId ?: parsed?.first.orEmpty()
            val botName = target?.botName ?: parsed?.second ?: ref
            val status = if (target != null && target.online) GroupReplyStatus.PENDING else GroupReplyStatus.OFFLINE
            GroupReply(
                messageId = messageId,
                groupId = groupId,
                botRef = ref,
                botName = botName,
                botAvatar = target?.botAvatar,
                deviceId = deviceId,
                status = status,
                updatedAt = now,
            )
        }

        val draft = GroupMessage(
            id = messageId,
            groupId = groupId,
            seq = 0L,
            senderDeviceId = selfDeviceIdProvider(),
            text = trimmedText,
            images = images,
            targetBotRefs = effectiveTargetRefs,
            isBroadcast = isBroadcast,
            createdAt = now,
            replies = initialReplies,
        )

        val gateway = relayGateway
        val persisted = if (gateway != null && gateway.isRelayGroupsOnline()) {
            val remoteMsg = gateway.createGroupMessageRemote(groupId, draft)
            groupStore.appendOrMergeMessage(remoteMsg ?: draft)
        } else {
            groupStore.appendOrMergeMessage(draft)
        }
        emitGroupsSnapshotOnly()
        eventsFlow.tryEmit(GroupRuntimeEvent.MessageAdded(groupId, persisted))

        for (reply in persisted.replies) {
            if (reply.status == GroupReplyStatus.OFFLINE) continue
            val target = knownBots[reply.botRef] ?: continue
            scope.launch {
                dispatchToTarget(
                    group = group,
                    message = persisted,
                    reply = reply,
                    target = target,
                )
            }
        }
        return persisted
    }

    suspend fun retryReply(groupId: String, messageId: String, botRef: String): GroupReply {
        val canonicalRef = canonicalizeRef(botRef)
        val group = groupStore.getGroup(groupId)
            ?: throw NoSuchElementException("Group not found: $groupId")
        val msg = groupStore.getMessage(groupId, messageId)
            ?: throw NoSuchElementException("Group message not found: $messageId")
        val existing = msg.replies.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
            ?: throw NoSuchElementException("Reply slot not found for $canonicalRef")

        val target = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        if (target == null || !target.online) {
            val offline = existing.copy(
                status = GroupReplyStatus.OFFLINE,
                error = null,
                updatedAt = clock(),
            )
            return persistAndEmitReply(offline, syncRelayImmediate = true) ?: offline
        }

        val reset = existing.copy(
            botName = target.botName,
            botAvatar = target.botAvatar ?: existing.botAvatar,
            deviceId = target.deviceId,
            status = GroupReplyStatus.PENDING,
            text = "",
            cards = emptyList(),
            pendingQuestion = null,
            error = null,
            runId = null,
            updatedAt = clock(),
        )
        val stored = persistAndEmitReply(reset, syncRelayImmediate = true) ?: reset
        scope.launch {
            dispatchToTarget(
                group = group,
                message = msg,
                reply = stored,
                target = target,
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
        if (target == null || target.isLocal || target.deviceId == selfDeviceIdProvider()) {
            questionCenter.answer(requestId, answers)
            return
        }
        val transport = remoteTransport ?: return
        val params = buildJsonObject {
            put("botId", target.botId)
            put("approvalId", requestId)
            put("answers", RelayFrames.questionAnswersArray(answers))
        }
        transport.callWithOutcome(target.deviceId, "bot.approval", params)
    }

    suspend fun cancelReplyQuestion(
        groupId: String,
        messageId: String,
        botRef: String,
        requestId: String,
    ) {
        val canonicalRef = canonicalizeRef(botRef)
        val target = botsProvider().firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        if (target == null || target.isLocal || target.deviceId == selfDeviceIdProvider()) {
            questionCenter.cancel(requestId)
            return
        }
        val transport = remoteTransport ?: return
        val params = buildJsonObject {
            put("botId", target.botId)
            put("approvalId", requestId)
            put("dismissed", true)
        }
        transport.callWithOutcome(target.deviceId, "bot.approval", params)
    }

    /**
     * Registers a local Bot turn triggered by a remote device (via Relay `bot.prompt` / `bot.follow_up`)
     * so this owner device streams updates, cards, questions, and final reply directly to Relay.
     */
    suspend fun onGroupTurnDispatched(
        sessionId: String,
        botId: String,
        groupId: String,
        groupMessageId: String,
        queued: Boolean,
    ) {
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDeviceIdProvider(), botId)
        val bot = botsProvider().firstOrNull { it.botId == botId && it.isLocal }
        val existingReply = runCatching { groupStore.getMessage(groupId, groupMessageId) }.getOrNull()
            ?.replies?.firstOrNull { canonicalizeRef(it.botRef) == canonicalRef }
        val slot = TrackedGroupTurn(
            groupId = groupId,
            messageId = groupMessageId,
            botRef = canonicalRef,
            botName = bot?.botName ?: existingReply?.botName ?: botId,
            botAvatar = bot?.botAvatar ?: existingReply?.botAvatar,
            deviceId = selfDeviceIdProvider(),
            sessionId = sessionId,
        )
        registerTurnSlot(sessionId = sessionId, slot = slot, expectedQueued = queued)
        val updated = slot.toGroupReply(
            now = clock(),
            statusOverride = if (queued) GroupReplyStatus.QUEUED else GroupReplyStatus.RUNNING,
        )
        persistAndEmitReply(updated, syncRelayImmediate = true)
    }

    suspend fun resolveWorkingDirForLocalBot(botId: String, defaultCwd: String): String {
        val selfDeviceId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDeviceId, botId)
        val group = groupStore.listGroups().firstOrNull { canonicalRef in it.memberBotRefs }
            ?: return defaultCwd
        val workingDir = group.workingDir ?: return defaultCwd
        if (workingDir.deviceId != selfDeviceId) return defaultCwd
        val path = workingDir.path.trim()
        return path.ifEmpty { defaultCwd }
    }

    suspend fun resolveWorkingDirForGroup(groupId: String): String? {
        val group = groupStore.getGroup(groupId) ?: return null
        val workingDir = group.workingDir ?: return null
        if (workingDir.deviceId != selfDeviceIdProvider()) return null
        return workingDir.path.trim().takeIf { it.isNotEmpty() }
    }

    suspend fun buildGroupPromptSections(botId: String, sandboxDir: String): Map<String, String> {
        val selfDeviceId = selfDeviceIdProvider()
        val canonicalRef = SuperRuntime.canonicalBotRef(selfDeviceId, botId)
        val group = groupStore.listGroups().firstOrNull { canonicalRef in it.memberBotRefs }
            ?: return emptyMap()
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
            if (ref == canonicalRef) "$labeled (you)" else labeled
        }

        val sections = LinkedHashMap<String, String>()
        val contextLines = buildList {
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
                if (workingDir.deviceId == selfDeviceId) {
                    add("Shared group working directory on this device: ${workingDir.path}")
                } else {
                    add(
                        "Group working directory is hosted on device ${workingDir.deviceId} (${workingDir.path}). " +
                            "Your session runs in your local workspace: $effectiveCwd",
                    )
                }
            }
            if (group.projectBrief.isNotBlank()) {
                add("Project brief:")
                add(group.projectBrief.trim())
            }
            add("You operate independently inside the group without direct access to other group members' private threads.")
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
                sections["bot_persona"] = personaContent
            }
        }
        return sections
    }

    private suspend fun dispatchToTarget(
        group: ProjectGroup,
        message: GroupMessage,
        reply: GroupReply,
        target: GroupBotTarget,
    ) {
        if (target.isLocal || target.deviceId == selfDeviceIdProvider()) {
            dispatchLocalTarget(message, reply, target)
        } else {
            dispatchRemoteTarget(group, message, reply, target)
        }
    }

    private suspend fun dispatchLocalTarget(
        message: GroupMessage,
        reply: GroupReply,
        target: GroupBotTarget,
    ) {
        try {
            val opened = runtimeHost.openBotSession(target.botId)
            val sessionId = opened.sessionId
            val busy = sessionId in runtimeHost.busySessionIds.value
            val slot = TrackedGroupTurn(
                groupId = message.groupId,
                messageId = message.id,
                botRef = reply.botRef,
                botName = target.botName,
                botAvatar = target.botAvatar ?: reply.botAvatar,
                deviceId = target.deviceId,
                sessionId = sessionId,
            )
            registerTurnSlot(sessionId = sessionId, slot = slot, expectedQueued = busy)
            persistAndEmitReply(
                slot.toGroupReply(
                    now = clock(),
                    statusOverride = if (busy) GroupReplyStatus.QUEUED else GroupReplyStatus.RUNNING,
                ),
                syncRelayImmediate = true,
            )
            val imageParts = message.images.map { ImagePart(data = it.data, mimeType = it.mimeType) }
            if (busy) {
                runtimeHost.followUp(sessionId, message.text, imageParts)
            } else {
                runtimeHost.send(sessionId, message.text, imageParts)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            clearPendingSlot(message.id, reply.botRef)
            val failed = reply.copy(
                status = GroupReplyStatus.ERROR,
                error = error.message ?: "Local dispatch failed",
                pendingQuestion = null,
                updatedAt = clock(),
            )
            persistAndEmitReply(failed, syncRelayImmediate = true)
        }
    }

    private suspend fun dispatchRemoteTarget(
        group: ProjectGroup,
        message: GroupMessage,
        reply: GroupReply,
        target: GroupBotTarget,
    ) {
        val transport = remoteTransport
        if (transport == null) {
            val offline = reply.copy(status = GroupReplyStatus.OFFLINE, updatedAt = clock())
            persistAndEmitReply(offline, syncRelayImmediate = true)
            return
        }
        val params = buildJsonObject {
            put("botId", target.botId)
            put("text", message.text)
            put("groupId", group.id)
            put("groupMessageId", message.id)
            if (message.images.isNotEmpty()) {
                put(
                    "images",
                    RelayFrames.imagesArray(message.images.map { RouteImagePart(it.data, it.mimeType) }),
                )
            }
        }
        when (val outcome = transport.callWithOutcome(target.deviceId, "bot.prompt", params)) {
            is RemoteCallOutcome.Ok -> {
                val sid = outcome.result?.get("sessionId")?.jsonPrimitive?.contentOrNull
                val queued = outcome.result?.get("queued")?.jsonPrimitive?.booleanOrNull == true
                val nextStatus = if (queued) GroupReplyStatus.QUEUED else GroupReplyStatus.RUNNING
                // Only advance if owner hasn't already pushed terminal/streaming state newer than our dispatch.
                val currentStored = runCatching { groupStore.getMessage(group.id, message.id) }.getOrNull()
                    ?.replies?.firstOrNull { it.botRef == reply.botRef }
                if (currentStored == null || (!currentStored.status.isTerminal && currentStored.status == GroupReplyStatus.PENDING)) {
                    val running = reply.copy(
                        sessionId = sid ?: reply.sessionId,
                        status = nextStatus,
                        updatedAt = clock(),
                    )
                    persistAndEmitReply(running, syncRelayImmediate = false)
                }
            }
            is RemoteCallOutcome.Failed -> {
                val isOfflineCode = outcome.error.code in OFFLINE_ERROR_CODES
                val failed = reply.copy(
                    status = if (isOfflineCode) GroupReplyStatus.OFFLINE else GroupReplyStatus.ERROR,
                    error = if (isOfflineCode) null else outcome.error.message,
                    updatedAt = clock(),
                )
                persistAndEmitReply(failed, syncRelayImmediate = true)
            }
        }
    }

    private suspend fun registerTurnSlot(
        sessionId: String,
        slot: TrackedGroupTurn,
        expectedQueued: Boolean,
    ) {
        trackerMutex.withLock {
            val tracker = sessionTrackers.getOrPut(sessionId) { SessionGroupTracker() }
            if (!expectedQueued && tracker.active == null && !tracker.externalActiveRun && tracker.queued.isEmpty()) {
                tracker.active = slot
            } else {
                if (expectedQueued && tracker.active == null) {
                    tracker.externalActiveRun = true
                }
                // Deduplicate same message/bot re-registration if triggered twice
                val alreadyActive = tracker.active?.let { it.messageId == slot.messageId && it.botRef == slot.botRef } == true
                val alreadyQueued = tracker.queued.any { it.messageId == slot.messageId && it.botRef == slot.botRef }
                if (!alreadyActive && !alreadyQueued) {
                    tracker.queued.addLast(slot)
                }
            }
        }
    }

    private suspend fun clearPendingSlot(messageId: String, botRef: String) {
        trackerMutex.withLock {
            for (tracker in sessionTrackers.values) {
                val active = tracker.active
                if (active != null && active.messageId == messageId && active.botRef == botRef) {
                    tracker.active = null
                }
                tracker.queued.removeAll { it.messageId == messageId && it.botRef == botRef }
            }
        }
    }

    private suspend fun handleRunStarted(sessionId: String, runId: String) {
        val promoted: GroupReply? = trackerMutex.withLock {
            val tracker = sessionTrackers[sessionId] ?: return@withLock null
            val active = tracker.active
            if (active != null) {
                if (active.runId == null) {
                    active.runId = runId
                    return@withLock active.toGroupReply(clock(), statusOverride = GroupReplyStatus.RUNNING)
                }
                return@withLock null
            }
            if (!tracker.externalActiveRun && tracker.queued.isNotEmpty()) {
                val next = tracker.queued.removeFirst()
                next.runId = runId
                tracker.active = next
                return@withLock next.toGroupReply(clock(), statusOverride = GroupReplyStatus.RUNNING)
            }
            tracker.externalActiveRun = true
            null
        }
        if (promoted != null) {
            persistAndEmitReply(promoted, syncRelayImmediate = true)
        }
    }

    private suspend fun handleTextDelta(sessionId: String, runId: String, delta: String) {
        if (delta.isEmpty()) return
        val snapshot: GroupReply? = trackerMutex.withLock {
            val active = sessionTrackers[sessionId]?.active ?: return@withLock null
            if (active.runId != null && active.runId != runId) return@withLock null
            if (active.runId == null) active.runId = runId
            active.text.append(delta)
            active.toGroupReply(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            eventsFlow.tryEmit(
                GroupRuntimeEvent.ReplyTextDelta(
                    groupId = snapshot.groupId,
                    messageId = snapshot.messageId,
                    botRef = snapshot.botRef,
                    delta = delta,
                ),
            )
            persistDeltaThrottled(snapshot)
        }
    }

    private suspend fun handleCustomMessage(sessionId: String, event: RuntimeEvent.PluginCustomMessage) {
        if (!event.display || event.customType == CAPABILITIES_NOTICE_CUSTOM_TYPE) return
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
            val active = sessionTrackers[sessionId]?.active ?: return@withLock null
            if (active.runId != null && event.runId.isNotEmpty() && active.runId != event.runId) {
                return@withLock null
            }
            if (cardObj !in active.cards) {
                active.cards += cardObj
            }
            active.toGroupReply(clock(), statusOverride = GroupReplyStatus.RUNNING)
        }
        if (snapshot != null) {
            persistAndEmitReply(snapshot, syncRelayImmediate = true)
        }
    }

    private suspend fun handleRunFinished(sessionId: String, event: RuntimeEvent.RunFinished) {
        val terminal: GroupReply? = trackerMutex.withLock {
            val tracker = sessionTrackers[sessionId] ?: return@withLock null
            val active = tracker.active
            if (active == null) {
                tracker.externalActiveRun = false
                if (tracker.queued.isEmpty()) sessionTrackers.remove(sessionId)
                return@withLock null
            }
            if (active.runId != null && event.runId.isNotEmpty() && active.runId != event.runId) {
                return@withLock null
            }
            val finalStatus = when (event.status) {
                RunStatus.DONE -> GroupReplyStatus.DONE
                RunStatus.STOPPED -> GroupReplyStatus.ABORTED
                RunStatus.FAILED -> GroupReplyStatus.ERROR
            }
            val finalText = event.text.ifBlank { active.text.toString() }
            active.text.setLength(0)
            active.text.append(finalText)
            active.pendingQuestion = null
            val reply = active.toGroupReply(clock(), statusOverride = finalStatus)
            tracker.active = null
            if (tracker.queued.isEmpty() && !tracker.externalActiveRun) {
                sessionTrackers.remove(sessionId)
            }
            reply
        }
        if (terminal != null) {
            cancelTrailingDeltaSync(terminal)
            persistAndEmitReply(terminal, syncRelayImmediate = true)
        }
    }

    private suspend fun handleRunFailed(sessionId: String, event: RuntimeEvent.RunFailed) {
        val terminal: GroupReply? = trackerMutex.withLock {
            val tracker = sessionTrackers[sessionId] ?: return@withLock null
            val active = tracker.active
            if (active == null) {
                tracker.externalActiveRun = false
                if (tracker.queued.isEmpty()) sessionTrackers.remove(sessionId)
                return@withLock null
            }
            if (active.runId != null && event.runId.isNotEmpty() && active.runId != event.runId) {
                return@withLock null
            }
            active.pendingQuestion = null
            val reply = active.toGroupReply(
                now = clock(),
                statusOverride = GroupReplyStatus.ERROR,
                errorOverride = event.message,
            )
            tracker.active = null
            if (tracker.queued.isEmpty() && !tracker.externalActiveRun) {
                sessionTrackers.remove(sessionId)
            }
            reply
        }
        if (terminal != null) {
            cancelTrailingDeltaSync(terminal)
            persistAndEmitReply(terminal, syncRelayImmediate = true)
        }
    }

    private suspend fun persistDeltaThrottled(reply: GroupReply) {
        val key = replyKey(reply)
        val now = clock()
        val lastLocal = lastLocalDeltaPersistAt[key] ?: 0L
        if (now - lastLocal >= LOCAL_DELTA_PERSIST_MS) {
            lastLocalDeltaPersistAt[key] = now
            val stored = groupStore.upsertReply(reply)
            if (stored != null) {
                eventsFlow.tryEmit(GroupRuntimeEvent.ReplyUpdated(stored.groupId, stored.messageId, stored))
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
                val latestMsg = runCatching { groupStore.getMessage(reply.groupId, reply.messageId) }.getOrNull()
                val latestReply = latestMsg?.replies?.firstOrNull { it.botRef == reply.botRef } ?: reply
                if (!latestReply.status.isTerminal && gateway.isRelayGroupsOnline()) {
                    lastRelaySyncAt[key] = clock()
                    enqueueRelayReplySync(latestReply)
                }
            }
        }
    }

    private suspend fun persistAndEmitReply(
        reply: GroupReply,
        syncRelayImmediate: Boolean,
    ): GroupReply? {
        val stored = groupStore.upsertReply(reply)
        if (stored != null) {
            if (stored.text.isNotBlank()) emitGroupsSnapshotOnly()
            eventsFlow.tryEmit(GroupRuntimeEvent.ReplyUpdated(stored.groupId, stored.messageId, stored))
            if (syncRelayImmediate) {
                lastRelaySyncAt[replyKey(stored)] = clock()
                enqueueRelayReplySync(stored)
            }
        }
        return stored
    }

    private suspend fun emitGroupsSnapshotOnly() {
        val next = groupStore.listGroups()
        if (next != groupsState.value) {
            groupsState.value = next
            eventsFlow.tryEmit(GroupRuntimeEvent.GroupsChanged(next))
        }
    }

    private fun cancelTrailingDeltaSync(reply: GroupReply) {
        trailingDeltaSyncJobs.remove(replyKey(reply))?.cancel()
    }

    private fun enqueueRelayReplySync(reply: GroupReply) {
        val gateway = relayGateway ?: return
        val key = replyKey(reply)
        dirtySyncReplies[key] = reply
        val existing = activeSyncJobs[key]
        if (existing != null && existing.isActive) return
        activeSyncJobs[key] = scope.launch {
            while (true) {
                val next = dirtySyncReplies.remove(key) ?: break
                if (gateway.isRelayGroupsOnline()) {
                    runCatching { gateway.upsertGroupReplyRemote(next) }
                }
                if (!dirtySyncReplies.containsKey(key)) break
            }
            activeSyncJobs.remove(key)
        }
    }

    private suspend fun applyExternalGroupsSnapshot(nextGroups: List<ProjectGroup>) {
        val prevGroups = groupStore.listGroups()
        groupStore.replaceGroups(nextGroups)
        groupsState.value = nextGroups
        eventsFlow.tryEmit(GroupRuntimeEvent.GroupsChanged(nextGroups))
        reconfigureAffectedLocalBots(prevGroups, nextGroups)
    }

    private suspend fun applyLocalGroupsMutation(prevGroups: List<ProjectGroup>) {
        val nextGroups = groupStore.listGroups()
        groupsState.value = nextGroups
        eventsFlow.tryEmit(GroupRuntimeEvent.GroupsChanged(nextGroups))
        reconfigureAffectedLocalBots(prevGroups, nextGroups)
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
                runCatching { runtimeHost.reconfigureBotSession(botId) }
            }
        }
    }

    private fun mapGroupByLocalBotRef(groups: List<ProjectGroup>, selfDeviceId: String): Map<String, ProjectGroup> {
        val out = HashMap<String, ProjectGroup>()
        for (group in groups) {
            for (ref in group.memberBotRefs) {
                val parsed = SuperRuntime.parseAnyBotRef(ref, selfDeviceId) ?: continue
                if (parsed.first == selfDeviceId) {
                    out[SuperRuntime.canonicalBotRef(selfDeviceId, parsed.second)] = group
                }
            }
        }
        return out
    }

    private fun ProjectGroup.signature(): String =
        "$id|$name|$projectBrief|${workingDir?.deviceId.orEmpty()}:${workingDir?.path.orEmpty()}"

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

    private fun canonicalizeRef(ref: String): String =
        SuperRuntime.toCanonicalBotRef(ref, selfDeviceIdProvider())

    private fun replyKey(reply: GroupReply): String =
        "${reply.groupId}:${reply.messageId}:${reply.botRef}"

    private class TrackedGroupTurn(
        val groupId: String,
        val messageId: String,
        val botRef: String,
        val botName: String,
        val botAvatar: String?,
        val deviceId: String,
        val sessionId: String,
        var runId: String? = null,
        val text: StringBuilder = StringBuilder(),
        val cards: MutableList<JsonElement> = mutableListOf(),
        var pendingQuestion: GroupReplyQuestion? = null,
    ) {
        fun toGroupReply(
            now: Long,
            statusOverride: GroupReplyStatus,
            errorOverride: String? = null,
        ): GroupReply = GroupReply(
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
        )
    }

    private class SessionGroupTracker {
        var active: TrackedGroupTurn? = null
        val queued: ArrayDeque<TrackedGroupTurn> = ArrayDeque()
        var externalActiveRun: Boolean = false
    }

    companion object {
        private const val MAX_BOT_PERSONA_CHARS = 16_384
        private const val LOCAL_DELTA_PERSIST_MS = 200L
        private const val RELAY_DELTA_SYNC_MS = 500L
        private val OFFLINE_ERROR_CODES = setOf("device_offline", "offline", "not_connected", "unreachable", "timeout")
    }
}
