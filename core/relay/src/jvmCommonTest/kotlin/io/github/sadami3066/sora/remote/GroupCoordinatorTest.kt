package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.GroupRelayGateway
import io.github.sadami3066.sora.data.relay.GroupRelayPushEvent
import io.github.sadami3066.sora.data.relay.RelayException
import io.github.sadami3066.sora.data.relay.RelayFailure
import io.github.sadami3066.sora.data.relay.RelayGroupMutationResult
import io.github.sadami3066.sora.data.relay.RemoteCallError
import io.github.sadami3066.sora.runtime.BotDispatchStarted
import io.github.sadami3066.sora.runtime.CAPABILITIES_NOTICE_CUSTOM_TYPE
import io.github.sadami3066.sora.runtime.GroupDispatchMode
import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupLocalAttachment
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupReplyStatus
import io.github.sadami3066.sora.runtime.GroupRuntimeEvent
import io.github.sadami3066.sora.runtime.GroupStore
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionCenter
import io.github.sadami3066.sora.runtime.QuestionOption
import io.github.sadami3066.sora.runtime.QuestionOutcome
import io.github.sadami3066.sora.runtime.RunStatus
import io.github.sadami3066.sora.runtime.RuntimeActivity
import io.github.sadami3066.sora.runtime.RuntimeEvent
import io.github.sadami3066.sora.runtime.TurnSource
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GroupCoordinatorTest {

    @Test
    fun broadcastAndTargetedMentionDispatchOnlyToIntendedMembers() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "Backend",
                memberBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")

            val broadcast = fixture.coordinator.sendMessage(group.id, "Status check")
            settle()

            assertTrue(broadcast.isBroadcast)
            assertEquals(listOf("bot:pc:api", "bot:phone:qa"), broadcast.targetBotRefs)
            assertEquals(listOf("Status check"), fixture.runtime.dispatched.map { it.third })
            assertEquals(1, fixture.transport.calls.count { it.to == "phone" && it.method == "group.prompt" })
            val remoteCall = fixture.transport.calls.last { it.method == "group.prompt" }
            assertEquals("qa", remoteCall.params["botId"]?.jsonPrimitive?.content)
            assertEquals(group.id, remoteCall.params["groupId"]?.jsonPrimitive?.content)
            assertEquals(broadcast.id, remoteCall.params["groupMessageId"]?.jsonPrimitive?.content)

            val targeted = fixture.coordinator.sendMessage(
                groupId = group.id,
                text = "@QA please verify",
                targetBotRefs = listOf("bot:phone:qa"),
            )
            settle()

            assertFalse(targeted.isBroadcast)
            assertEquals(listOf("bot:phone:qa"), targeted.targetBotRefs)
            assertEquals(listOf("Status check"), fixture.runtime.dispatched.map { it.third })
            assertEquals(2, fixture.transport.calls.count { it.to == "phone" && it.method == "group.prompt" })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun busySessionUsesDispatchQueueAndSeparatesMultiStepTextWithoutLeakingPrivateTurn() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "Core",
                memberBotRefs = listOf("bot:pc:api"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")
            fixture.runtime.setBusy(setOf("sess-api"))
            fixture.runtime.dispatchQueuedResponse = true

            val msg = fixture.coordinator.sendMessage(group.id, "Implement endpoint")
            runCurrent()

            val (_, dispatchId, dispatchedText) = fixture.runtime.dispatched.single()
            assertEquals("Implement endpoint", dispatchedText)
            val queuedSlot = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertEquals(GroupReplyStatus.QUEUED, queuedSlot.status)

            // Private in-flight run emits thinking, tool execution, text, and finishes — NONE must leak into Group reply.
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ReasoningDelta("priv-run", "secret thinking"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ToolCallStarted("sess-api", "c1", "bash", 1L))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.TextDelta("priv-run", "private 1-on-1 response"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished("priv-run", "private 1-on-1 response", RunStatus.DONE, 2L))
            runCurrent()

            val afterPrivate = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertEquals(GroupReplyStatus.QUEUED, afterPrivate.status)
            assertEquals("", afterPrivate.text)

            // Now queued Group dispatch starts and executes multi-step tools + text.
            fixture.runtime.emitDispatchStarted(
                BotDispatchStarted(dispatchId, "api", "sess-api", "grp-run", TurnSource.GROUP),
            )
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunStarted("grp-run", 3L, "Implement endpoint"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ReasoningDelta("grp-run", "hidden reasoning"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.TextDelta("grp-run", "Checking code"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ToolStarted("grp-run", "tc1", "edit", emptyMap(), 4L))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ActivityChanged("grp-run", RuntimeActivity.Thinking))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.TextDelta("grp-run", "Endpoint ready"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished("grp-run", "Endpoint ready", RunStatus.DONE, 5L))
            settle()

            val doneReply = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertEquals(GroupReplyStatus.DONE, doneReply.status)
            // Accumulated multi-step text preserved with separator instead of truncating "Checking code"
            assertEquals("Checking code\n\nEndpoint ready", doneReply.text)
            assertEquals(msg.id, doneReply.messageId)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun offlineMemberGetsOfflineSlotAndSingleBotRetrySucceedsWhenBackOnline() = runTest {
        val fixture = Fixture(this)
        fixture.phoneOnline = false
        try {
            val group = fixture.coordinator.createGroup(
                name = "CrossDevice",
                memberBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")

            val msg = fixture.coordinator.sendMessage(group.id, "Check health")
            settle()

            val qaSlot = fixture.coordinator.listMessages(group.id).messages.single()
                .replies.first { it.botRef == "bot:phone:qa" }
            assertEquals(GroupReplyStatus.OFFLINE, qaSlot.status)
            assertEquals(0, fixture.transport.calls.count { it.to == "phone" })
            assertEquals(1, fixture.runtime.dispatched.size)

            fixture.phoneOnline = true
            val retried = fixture.coordinator.retryReply(group.id, msg.id, "bot:phone:qa")
            settle()

            assertEquals(GroupReplyStatus.PENDING, retried.status)
            assertEquals(2, retried.attempt)
            assertEquals(1, fixture.transport.calls.count { it.to == "phone" && it.method == "group.prompt" })
            // Retrying QA did NOT re-run local API bot
            assertEquals(1, fixture.runtime.dispatched.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun presentToolDeliverablesAreCapturedWhileTodoWriteAndCapabilitiesAreFiltered() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "Design",
                memberBotRefs = listOf("bot:pc:api"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")

            val msg = fixture.coordinator.sendMessage(group.id, "Generate report")
            runCurrent()
            val dispatchId = fixture.runtime.dispatched.single().second
            val runId = "run-$dispatchId"
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunStarted(runId, 10L))
            // Capabilities notice and todo_write must BOTH be ignored in Group timeline
            fixture.runtime.emitFor(
                "sess-api",
                RuntimeEvent.PluginCustomMessage(runId, CAPABILITIES_NOTICE_CUSTOM_TYPE, "{}", "caps", true),
            )
            fixture.runtime.emitFor(
                "sess-api",
                RuntimeEvent.PluginCustomMessage(runId, "todo_write", """{"todos":[{"id":"1"}]}""", "todo", true),
            )
            // Real ToolFinished(name = "present") deliverable must be captured
            fixture.runtime.emitFor(
                "sess-api",
                RuntimeEvent.ToolFinished(
                    runId = runId,
                    callId = "call-present-1",
                    name = "present",
                    result = """{"items":[{"type":"file","path":"report.md","name":"report.md"}]}""",
                    isError = false,
                    durationMs = 5L,
                ),
            )
            runCurrent()

            val questionDeferred = async {
                fixture.questionCenter.ask(
                    sessionId = "sess-api",
                    toolCallId = "tool-q1",
                    questions = listOf(
                        UserQuestion(
                            id = "q1",
                            header = "Deploy",
                            question = "Proceed to staging?",
                            options = listOf(QuestionOption("Yes"), QuestionOption("No")),
                        ),
                    ),
                )
            }
            runCurrent()

            val midReply = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertEquals(1, midReply.cards.size)
            assertEquals("sora.present", midReply.cards.single().jsonObject["customType"]?.jsonPrimitive?.content)
            assertNotNull(midReply.pendingQuestion)
            assertEquals("Proceed to staging?", midReply.pendingQuestion?.questions?.single()?.question)

            fixture.coordinator.answerReplyQuestion(
                groupId = group.id,
                messageId = msg.id,
                botRef = "bot:pc:api",
                requestId = midReply.pendingQuestion!!.requestId,
                answers = listOf(QuestionAnswer("q1", listOf("Yes"))),
            )
            val outcome = questionDeferred.await()
            assertTrue(outcome is QuestionOutcome.Answered)
            runCurrent()

            val clearedReply = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertNull(clearedReply.pendingQuestion)

            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished(runId, "Done", RunStatus.DONE, 20L))
            settle()
            val finalReply = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertEquals(GroupReplyStatus.DONE, finalReply.status)
            assertEquals(1, finalReply.cards.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun ownerDevicePersistsRemoteTriggeredTurnDirectlyToRelay() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "RemoteOwned",
                memberBotRefs = listOf("bot:pc:api"),
            )
            val msg = GroupMessage(
                id = "gmsg_remote_1",
                groupId = group.id,
                seq = 1L,
                senderDeviceId = "phone",
                text = "Run tests from phone",
                targetBotRefs = listOf("bot:pc:api"),
                isBroadcast = false,
                createdAt = 100L,
                replies = listOf(
                    GroupReply(
                        messageId = "gmsg_remote_1",
                        groupId = group.id,
                        botRef = "bot:pc:api",
                        botName = "API",
                        deviceId = "pc",
                        status = GroupReplyStatus.PENDING,
                        updatedAt = 100L,
                    ),
                ),
            )
            fixture.relay.seedMessage(msg)
            fixture.groupStore.appendOrMergeMessage(msg)

            val remoteAccepted = fixture.coordinator.handleIncomingRemoteGroupTurn(
                botId = "api",
                groupId = group.id,
                groupMessageId = msg.id,
                text = "Run tests from phone",
                images = emptyList(),
                attempt = 1,
            )
            runCurrent()
            val runId = remoteAccepted.runId!!

            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunStarted(runId, 110L))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.TextDelta(runId, "All 42 passed"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished(runId, "All 42 passed", RunStatus.DONE, 120L))
            settle()

            val relayReply = fixture.relay.upsertedReplies.lastOrNull { it.messageId == msg.id }
            assertNotNull(relayReply)
            assertEquals(GroupReplyStatus.DONE, relayReply?.status)
            assertEquals("All 42 passed", relayReply?.text)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun startupReconcilesStaleRepliesOfflineOutboxFlushesBeforeMergeAndSplitsPreviewEvents() = runTest {
        val fixture = Fixture(this)
        try {
            // Seed a stale running reply left behind before restart
            val seededGroup = fixture.groupStore.createGroup(
                id = "grp_restart",
                name = "RestartGroup",
                memberBotRefs = listOf("bot:pc:api"),
            )
            fixture.relay.seedGroup(seededGroup)
            val staleMsg = GroupMessage(
                id = "gmsg_stale",
                groupId = seededGroup.id,
                seq = 1L,
                senderDeviceId = "pc",
                text = "Before crash",
                targetBotRefs = listOf("bot:pc:api"),
                isBroadcast = false,
                createdAt = 500L,
                replies = listOf(
                    GroupReply(
                        messageId = "gmsg_stale",
                        groupId = seededGroup.id,
                        botRef = "bot:pc:api",
                        botName = "API",
                        deviceId = "pc",
                        status = GroupReplyStatus.RUNNING,
                        revision = 2L,
                        updatedAt = 510L,
                    ),
                ),
            )
            fixture.groupStore.appendOrMergeMessage(staleMsg)
            fixture.relay.seedMessage(staleMsg)

            fixture.coordinator.reconcileStaleRepliesOnStartup()
            settle()

            val aborted = fixture.coordinator.listMessages(seededGroup.id).messages.single().replies.single()
            assertEquals(GroupReplyStatus.ABORTED, aborted.status)
            assertTrue(aborted.revision >= 3L)

            // Test offline structural mutation + offline message survive reconnect via Outbox
            fixture.relay.online = false
            val offlineGroup = fixture.coordinator.createGroup(
                id = "grp_offline",
                name = "OfflineCreated",
                memberBotRefs = emptyList(),
            )
            fixture.coordinator.inviteMembers(offlineGroup.id, listOf("bot:pc:build"))
            val offlineMsg = fixture.coordinator.sendMessage(offlineGroup.id, "Offline queued")
            assertEquals(0L, offlineMsg.seq)
            assertTrue(fixture.relay.groupsSnapshot().none { it.id == offlineGroup.id })

            // Come back online via stale RelayOnline snapshot (missing offlineGroup):
            // outbox flushes first and coordinator fetches fresh post-flush groups.
            val fetchesBefore = fixture.relay.fetchGroupsCount
            fixture.relay.online = true
            fixture.relay.push(GroupRelayPushEvent.RelayOnline(listOf(seededGroup)))
            settle()

            assertTrue(fixture.relay.fetchGroupsCount > fetchesBefore)
            val groupsAfterReconnect = fixture.coordinator.listGroups()
            assertTrue(groupsAfterReconnect.any { it.id == offlineGroup.id && "bot:pc:build" in it.memberBotRefs })
            val flushedMessages = fixture.coordinator.listMessages(offlineGroup.id).messages
            assertTrue(flushedMessages.any { it.id == offlineMsg.id && it.seq > 0L })

            // Preview updates must emit GroupPreviewUpdated, NOT GroupsChanged
            val emittedEvents = mutableListOf<GroupRuntimeEvent>()
            val collector = backgroundScope.launch {
                fixture.coordinator.events.collect { emittedEvents += it }
            }
            runCurrent()
            fixture.coordinator.sendMessage(offlineGroup.id, "Preview check")
            settle()
            assertTrue(emittedEvents.any { it is GroupRuntimeEvent.GroupPreviewUpdated && it.groupId == offlineGroup.id })
            assertTrue(emittedEvents.none { it is GroupRuntimeEvent.GroupsChanged })
            collector.cancel()

            // Online POST /messages 4xx failure must abort BEFORE dispatching remote bots
            fixture.relay.failNextCreateMessage = RelayException(RelayFailure.BadResponse, "payload_too_large", httpStatus = 413)
            val remoteGroup = fixture.coordinator.createGroup(
                id = "grp_remote_fail",
                name = "FailGuard",
                memberBotRefs = listOf("bot:phone:qa"),
            )
            val callsBefore = fixture.transport.calls.size
            val err = runCatching {
                fixture.coordinator.sendMessage(remoteGroup.id, "Should abort before remote dispatch")
            }.exceptionOrNull()
            assertNotNull(err)
            assertEquals(callsBefore, fixture.transport.calls.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun buildGroupPromptSectionsIncludesProjectBriefAndBotPersonaWhenCwdDiffers() = runTest {
        val fixture = Fixture(this)
        val projectDir = Files.createTempDirectory("grp-proj").toFile()
        val sandboxDir = Files.createTempDirectory("bot-sandbox").toFile()
        try {
            File(sandboxDir, "AGENTS.md").writeText("You are an obsessive Kotlin reviewer.")
            val group = fixture.coordinator.createGroup(
                name = "SoraRefactor",
                projectBrief = "Keep core modules modular.",
                workingDir = GroupWorkingDir("pc", projectDir.absolutePath),
                memberBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
            )

            assertEquals(
                projectDir.absolutePath,
                fixture.coordinator.resolveWorkingDirForLocalBot("api", sandboxDir.absolutePath),
            )
            assertEquals(
                projectDir.absolutePath,
                fixture.coordinator.resolveWorkingDirForGroup(group.id),
            )

            val sections = fixture.coordinator.buildGroupPromptSections("api", sandboxDir.absolutePath)
            assertTrue(sections.containsKey("group_context"))
            val groupContext = sections.getValue("group_context")
            assertTrue(groupContext.contains("\"API\""))
            assertTrue(groupContext.contains("@API"))
            assertTrue(groupContext.contains("API (PC) (you)"))
            assertTrue(groupContext.contains("QA (Phone)"))
            assertTrue(groupContext.contains("Keep core modules modular."))
            assertTrue(groupContext.contains(projectDir.absolutePath))
            assertEquals("<bot_persona>\nYou are an obsessive Kotlin reviewer.\n</bot_persona>", sections["bot_persona"])
        } finally {
            fixture.close()
            projectDir.deleteRecursively()
            sandboxDir.deleteRecursively()
        }
    }

    @Test
    fun membershipRejectsHomeAndOccupiedBotsAndDisbandPreservesBots() = runTest {
        val fixture = Fixture(this)
        try {
            val homeError = runCatching {
                fixture.coordinator.createGroup(name = "Invalid", memberBotRefs = listOf("bot:pc:home"))
            }.exceptionOrNull()
            assertTrue(homeError is IllegalArgumentException)

            val g1 = fixture.coordinator.createGroup(name = "Alpha", memberBotRefs = listOf("bot:pc:api"))
            val g2 = fixture.coordinator.createGroup(name = "Beta", memberBotRefs = emptyList())

            val conflict = runCatching {
                fixture.coordinator.inviteMembers(g2.id, listOf("bot:pc:api"))
            }.exceptionOrNull()
            assertTrue(conflict is IllegalStateException)

            fixture.runtime.registerBotSession("api", "sess-api")
            fixture.coordinator.deleteGroup(g1.id)
            settle()

            assertTrue(fixture.coordinator.listGroups().none { it.id == g1.id })
            // Disbanding must not close or delete Bot sessions
            assertEquals("sess-api", fixture.runtime.botSessionId("api"))

            val invited = fixture.coordinator.inviteMembers(g2.id, listOf("bot:pc:api"))
            assertEquals(listOf("bot:pc:api"), invited.memberBotRefs)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun stopGroupCancelAndPromoteQueuedRepliesAndSteerModeWorkAcrossLocalAndRemote() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "CtrlGroup",
                memberBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
            )
            // Make local API and remote QA busy and queue a message
            fixture.runtime.dispatchQueuedResponse = true
            fixture.transport.result = { call ->
                if (call.method == "group.prompt") {
                    buildJsonObject {
                        put("sessionId", "peer-session")
                        put("queued", true)
                    }
                } else {
                    buildJsonObject {}
                }
            }
            val msgQueued = fixture.coordinator.sendMessage(
                groupId = group.id,
                text = "Queued task",
                targetBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
                mode = GroupDispatchMode.QUEUE,
            )
            settle()

            assertTrue(fixture.runtime.dispatchedModes.contains(false))
            assertEquals("group.prompt", fixture.transport.calls.last().method)
            assertEquals("queue", fixture.transport.calls.last().params["mode"]?.jsonPrimitive?.content)

            // Promote queued local & remote replies
            val promotedLocal = fixture.coordinator.promoteQueuedReply(group.id, msgQueued.id, "bot:pc:api")
            assertEquals("bot:pc:api", promotedLocal.botRef)
            assertTrue(fixture.runtime.promotedDispatches.any { it.first == "api" })

            fixture.coordinator.promoteQueuedReply(group.id, msgQueued.id, "bot:phone:qa")
            assertEquals("group.queue.promote", fixture.transport.calls.last().method)

            // Cancel queued local & remote replies -> transitions to ABORTED and supports retry
            val cancelledLocal = fixture.coordinator.cancelQueuedReply(group.id, msgQueued.id, "bot:pc:api")
            assertEquals(GroupReplyStatus.ABORTED, cancelledLocal.status)
            assertTrue(fixture.runtime.cancelledDispatches.any { it.first == "api" })

            val cancelledRemote = fixture.coordinator.cancelQueuedReply(group.id, msgQueued.id, "bot:phone:qa")
            assertEquals(GroupReplyStatus.ABORTED, cancelledRemote.status)
            assertEquals("group.queue.cancel", fixture.transport.calls.last().method)

            // Send with STEER mode -> sets frontOfQueue = true locally and mode = "steer" remotely
            val msgSteer = fixture.coordinator.sendMessage(
                groupId = group.id,
                text = "Steer now",
                targetBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
                mode = GroupDispatchMode.STEER,
            )
            settle()
            assertTrue(fixture.runtime.dispatchedModes.last())
            assertEquals("steer", fixture.transport.calls.last().params["mode"]?.jsonPrimitive?.content)

            // Stop single remote bot & whole group
            fixture.coordinator.stopGroup(group.id, botRef = "bot:phone:qa", messageId = msgSteer.id, cancelQueued = false)
            assertEquals("group.stop", fixture.transport.calls.last().method)
            assertEquals("qa", fixture.transport.calls.last().params["botId"]?.jsonPrimitive?.content)

            fixture.coordinator.stopGroup(group.id, cancelQueued = true)
            assertEquals("group.stop", fixture.transport.calls.last().method)
            val afterStop = fixture.coordinator.listMessages(group.id).messages.last()
            assertEquals(GroupReplyStatus.ABORTED, afterStop.replies.first { it.botRef == "bot:pc:api" }.status)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun attachmentsStageOncePerRemoteDeviceAndEmitProgress() = runTest {
        val fixture = Fixture(this)
        try {
            val payload = "group cross-device spec v1".toByteArray()
            val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
            val localFile = File(fixture.rootDir, "spec.md").apply { writeBytes(payload) }

            fixture.transport.result = { call ->
                when (call.method) {
                    "fs.roots" -> buildJsonObject {
                        put(
                            "roots",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("id", "sora")
                                        put("label", "Sora")
                                        put("path", "/home/alice/.sora")
                                        put("kind", "sora")
                                    },
                                )
                            },
                        )
                    }
                    "fs.write_chunk" -> buildJsonObject {
                        put("transferId", call.params.getValue("transferId").jsonPrimitive.content)
                        put("written", payload.size.toLong())
                        put("eof", true)
                        put("sha256", sha)
                        put("modifiedAt", 42L)
                    }
                    "group.prompt" -> buildJsonObject {
                        put("sessionId", "remote-sess-${call.params["botId"]?.jsonPrimitive?.content}")
                    }
                    else -> buildJsonObject {}
                }
            }

            val events = mutableListOf<GroupRuntimeEvent.AttachmentTransferProgress>()
            val collectJob = backgroundScope.launch {
                fixture.coordinator.events.collect { evt ->
                    if (evt is GroupRuntimeEvent.AttachmentTransferProgress) {
                        events += evt
                    }
                }
            }
            runCurrent()

            val group = fixture.coordinator.createGroup(
                name = "StagingGroup",
                memberBotRefs = listOf(
                    "bot:pc:api",
                    "bot:${FakeRemoteTransport.DEVICE_ID}:alpha",
                    "bot:${FakeRemoteTransport.DEVICE_ID}:beta",
                ),
            )
            fixture.runtime.registerBotSession("api", "sess-api")

            val sent = fixture.coordinator.sendMessage(
                groupId = group.id,
                text = "",
                attachments = listOf(
                    GroupLocalAttachment(
                        id = "gatt_stage_1",
                        name = "spec.md",
                        mimeType = "text/markdown",
                        size = payload.size.toLong(),
                        sha256 = sha,
                        localPath = localFile.absolutePath,
                    ),
                ),
            )
            settle()
            collectJob.cancel()

            // Two bots share DEVICE_ID -> uploaded ONCE to DEVICE_ID!
            val writeCalls = fixture.transport.calls.filter {
                it.to == FakeRemoteTransport.DEVICE_ID && it.method == "fs.write_chunk"
            }
            assertEquals(1, writeCalls.size)
            val expectedRemotePath = "/home/alice/.sora/group-attachments/${group.id}/gatt_stage_1_spec.md"
            assertEquals(expectedRemotePath, writeCalls.single().params["path"]?.jsonPrimitive?.content)

            // Local bot received local path, both remote bots received staged remote path.
            assertEquals(1, fixture.runtime.dispatched.size)
            assertTrue(fixture.runtime.dispatched.single().third.contains(localFile.absolutePath))

            val promptCalls = fixture.transport.calls.filter { it.method == "group.prompt" }
            assertEquals(2, promptCalls.size)
            for (pc in promptCalls) {
                val promptText = pc.params["text"]?.jsonPrimitive?.content.orEmpty()
                assertTrue(promptText.contains("<attachments>"))
                assertTrue(promptText.contains(expectedRemotePath))
            }

            // Attachment stagedDevices map updated cleanly
            val persistedAtt = fixture.coordinator.listMessages(group.id).messages.single { it.id == sent.id }.attachments.single()
            assertEquals(expectedRemotePath, persistedAtt.stagedDevices[FakeRemoteTransport.DEVICE_ID])
            assertTrue(events.any { it.status == "staging" && it.attachmentId == "gatt_stage_1" })
            assertTrue(events.any { it.status == "done" && it.attachmentId == "gatt_stage_1" && it.transferred == payload.size.toLong() })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun repliesMaintainTargetBotRefsOrderWhenUpdatesArriveOutOfOrder() = runTest {
        val fixture = Fixture(this)
        try {
            // Order places Build before API (reverse alphabetical order)
            val group = fixture.coordinator.createGroup(
                name = "OrderedGroup",
                memberBotRefs = listOf("bot:pc:build", "bot:pc:api"),
            )
            fixture.runtime.registerBotSession("build", "sess-build")
            fixture.runtime.registerBotSession("api", "sess-api")

            val sent = fixture.coordinator.sendMessage(group.id, "Check order")
            settle()
            assertEquals(listOf("bot:pc:build", "bot:pc:api"), sent.replies.map { it.botRef })

            // Simulate API completing first -> order must remain [build, api]
            val apiDispatch = fixture.runtime.dispatched.first { it.first == "api" }.second
            fixture.runtime.emitDispatchStarted(
                BotDispatchStarted(apiDispatch, "api", "sess-api", "run-api", TurnSource.GROUP),
            )
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished("run-api", "API done", RunStatus.DONE, 10L))
            settle()

            val afterApi = fixture.coordinator.listMessages(group.id).messages.single()
            assertEquals(listOf("bot:pc:build", "bot:pc:api"), afterApi.replies.map { it.botRef })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun presentToolFinishRegistersPresentedArtifactAndEnrichesCard() = runTest {
        val registeredCalls = mutableListOf<List<String?>>()
        val fixture = Fixture(
            this,
            registerPresentedArtifact = { botId, path, mime, name, cwd ->
                registeredCalls += listOf(botId, path, mime, name, cwd)
                "art-123" to 4096L
            },
        )
        try {
            val wdDir = File(fixture.rootDir, "shared-wd").apply { mkdirs() }
            val group = fixture.coordinator.createGroup(
                name = "Media",
                workingDir = GroupWorkingDir(deviceId = "pc", path = wdDir.absolutePath),
                memberBotRefs = listOf("bot:pc:api"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")
            fixture.coordinator.sendMessage(group.id, "Show photo")
            settle()

            val runId = "run-" + fixture.runtime.dispatched.single().second
            val presentResult = """{"items":[{"type":"image","path":"photo.png","name":"photo.png","mime":"image/png"}]}"""
            fixture.runtime.emitFor(
                "sess-api",
                RuntimeEvent.ToolFinished(
                    runId = runId,
                    callId = "tc-1",
                    name = "present",
                    result = presentResult,
                    isError = false,
                    durationMs = 5L,
                ),
            )
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished(runId, "Here it is", RunStatus.DONE, 20L))
            settle()

            assertEquals(1, registeredCalls.size)
            assertEquals(listOf("api", "photo.png", "image/png", "photo.png", wdDir.absolutePath), registeredCalls.single())
            val reply = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            val itemObj = reply.cards.single().jsonObject["payload"]!!.jsonObject["items"]!!.let {
                it as kotlinx.serialization.json.JsonArray
            }.single().jsonObject
            assertEquals("art-123", itemObj["artifactId"]?.jsonPrimitive?.content)
            assertEquals("4096", itemObj["artifactSize"]?.jsonPrimitive?.content)
            assertTrue(fixture.coordinator.hasBotParticipated(group.id, "bot:pc:api"))
        } finally {
            fixture.close()
        }
    }

    @Test
    fun lifecycleNoticesAreQueuedDrainedAndKickDisbandStopAndReconfigure() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "AlphaTeam",
                projectBrief = "Build app",
                memberBotRefs = listOf("bot:pc:api"),
            )
            settle()

            val joinNotices = fixture.groupStore.drainLifecycleNotices("api")
            assertEquals(1, joinNotices.size)
            assertEquals(io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.JOINED, joinNotices.single().kind)
            assertTrue(fixture.groupStore.drainLifecycleNotices("api").isEmpty())

            fixture.coordinator.inviteMembers(group.id, listOf("bot:pc:build"))
            settle()
            val apiMemberJoined = fixture.groupStore.drainLifecycleNotices("api")
            assertEquals(
                io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.MEMBER_JOINED,
                apiMemberJoined.single().kind,
            )
            val buildJoined = fixture.groupStore.drainLifecycleNotices("build")
            assertEquals(
                io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.JOINED,
                buildJoined.single().kind,
            )

            fixture.coordinator.updateGroup(group.id, name = "AlphaRenamed", projectBrief = "Updated brief")
            settle()
            val settingsNotice = fixture.groupStore.drainLifecycleNotices("api").single()
            assertEquals(io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.SETTINGS_UPDATED, settingsNotice.kind)
            assertTrue(settingsNotice.summary.contains("AlphaRenamed"))

            val sections = fixture.coordinator.buildGroupPromptSections("api", "/bots/api")
            val ctx = sections["group_context"].orEmpty()
            assertTrue(ctx.startsWith("<group_context>"))
            assertTrue(ctx.endsWith("</group_context>"))
            assertTrue(ctx.contains("[Group Message]"))

            fixture.runtime.registerBotSession("build", "sess-build")
            fixture.coordinator.sendMessage(group.id, "@Build run task", targetBotRefs = listOf("bot:pc:build"))
            settle()

            fixture.runtime.reconfiguredBots.clear()
            fixture.runtime.stoppedBots.clear()
            fixture.coordinator.kickMember(group.id, "bot:pc:build")
            settle()
            assertTrue(fixture.runtime.stoppedBots.any { it.first == "build" && !it.second })
            assertTrue(fixture.runtime.reconfiguredBots.contains("build" to true))
            val kickNotices = fixture.groupStore.drainLifecycleNotices("build")
            assertEquals(
                listOf(
                    io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.SETTINGS_UPDATED,
                    io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.REMOVED_FROM_GROUP,
                ),
                kickNotices.map { it.kind },
            )
            val apiOtherRemoved = fixture.groupStore.drainLifecycleNotices("api")
            assertEquals(
                io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.MEMBER_REMOVED,
                apiOtherRemoved.single().kind,
            )

            fixture.runtime.registerBotSession("api", "sess-api")
            fixture.coordinator.sendMessage(group.id, "Active before disband")
            settle()
            fixture.runtime.reconfiguredBots.clear()
            fixture.runtime.stoppedBots.clear()

            fixture.coordinator.deleteGroup(group.id)
            settle()
            assertTrue(fixture.runtime.stoppedBots.any { it.first == "api" && !it.second })
            assertTrue(fixture.runtime.reconfiguredBots.contains("api" to true))
            val disbandNotice = fixture.groupStore.drainLifecycleNotices("api").single()
            assertEquals(
                io.github.sadami3066.sora.runtime.GroupLifecycleEventKind.GROUP_DISBANDED,
                disbandNotice.kind,
            )
        } finally {
            fixture.close()
        }
    }

    @Test
    fun onDeviceRemovedStripsRemoteMembersAndClearsSignOutAndBlocksCrossDeviceLocalPaths() = runTest {
        val fixture = Fixture(this)
        try {
            val secretFile = File(fixture.rootDir, "local-secret.txt").apply { writeText("secret-on-pc") }
            val created = fixture.coordinator.createGroup(
                name = "Mesh",
                memberBotRefs = listOf("bot:pc:api", "bot:phone:qa"),
                workingDir = GroupWorkingDir(deviceId = "phone", path = "/phone/mesh"),
            )
            settle()

            val msgWithRemoteAtt = io.github.sadami3066.sora.runtime.GroupMessage(
                id = "msg-att-1",
                groupId = created.id,
                seq = 99L,
                senderDeviceId = "phone",
                text = "look at file",
                attachments = listOf(
                    io.github.sadami3066.sora.runtime.GroupAttachmentMeta(
                        id = "att-1",
                        name = "local-secret.txt",
                        mimeType = "text/plain",
                        size = secretFile.length(),
                        sha256 = "0".repeat(64),
                        sourceDeviceId = "phone",
                        sourcePath = secretFile.absolutePath,
                    ),
                ),
                replies = listOf(
                    io.github.sadami3066.sora.runtime.GroupReply(
                        groupId = created.id,
                        messageId = "msg-att-1",
                        botRef = "bot:pc:api",
                        botName = "API",
                        deviceId = "pc",
                        status = io.github.sadami3066.sora.runtime.GroupReplyStatus.ERROR,
                        updatedAt = fixture.now,
                    ),
                ),
                createdAt = fixture.now,
            )
            fixture.relay.seedMessage(msgWithRemoteAtt)
            fixture.relay.push(GroupRelayPushEvent.MessageChanged(created.id, msgWithRemoteAtt))
            settle()
            fixture.runtime.registerBotSession("api", "sess-api")
            fixture.coordinator.retryReply(created.id, "msg-att-1", "bot:pc:api")
            settle()
            val storedAtt = fixture.groupStore.findAttachment(created.id, "att-1")
            // Must never stage local secretFile directly when sourceDeviceId ("phone") != self ("pc")
            assertNull(storedAtt?.stagedDevices?.get("pc"))

            fixture.coordinator.onDeviceRemoved("phone")
            settle()
            val afterRemove = fixture.groupStore.listGroups().single { it.id == created.id }
            assertEquals(listOf("bot:pc:api"), afterRemove.memberBotRefs)
            assertNull(afterRemove.workingDir)

            fixture.coordinator.onRelaySignedOut()
            settle()
            assertTrue(fixture.groupStore.listGroups().isEmpty())
        } finally {
            fixture.close()
        }
    }

    private fun TestScope.settle() {
        repeat(32) {
            runCurrent()
        }
    }

    private class Fixture(
        testScope: TestScope,
        registerPresentedArtifact: ((botId: String, path: String, mime: String?, name: String?, cwd: String?) -> Pair<String, Long>?)? = null,
    ) {
        val rootDir: File = Files.createTempDirectory("group-coord-test").toFile()
        var now: Long = 1_000L
        var phoneOnline: Boolean = true
        val groupStore = GroupStore(rootDir, clock = { now })
        val runtime = FakeAgentRuntime(rootDir)
        val questionCenter = QuestionCenter(persistScope = testScope.backgroundScope)
        val transport = FakeRemoteTransport(online = true)
        val relay = FakeGroupRelayGateway()

        val coordinator = GroupCoordinator(
            scope = testScope.backgroundScope,
            groupStore = groupStore,
            runtimeHost = runtime,
            questionCenter = questionCenter,
            botsProvider = {
                listOf(
                    GroupBotTarget(
                        botRef = "bot:pc:home",
                        botId = "home",
                        botName = "Sora",
                        deviceId = "pc",
                        deviceName = "PC",
                        isLocal = true,
                        isHome = true,
                        online = true,
                        cwd = "/bots/home",
                    ),
                    GroupBotTarget(
                        botRef = "bot:pc:api",
                        botId = "api",
                        botName = "API",
                        deviceId = "pc",
                        deviceName = "PC",
                        isLocal = true,
                        isHome = false,
                        online = true,
                        cwd = "/bots/api",
                    ),
                    GroupBotTarget(
                        botRef = "bot:pc:build",
                        botId = "build",
                        botName = "Build",
                        deviceId = "pc",
                        deviceName = "PC",
                        isLocal = true,
                        isHome = false,
                        online = true,
                        cwd = "/bots/build",
                    ),
                    GroupBotTarget(
                        botRef = "bot:phone:qa",
                        botId = "qa",
                        botName = "QA",
                        deviceId = "phone",
                        deviceName = "Phone",
                        isLocal = false,
                        isHome = false,
                        online = phoneOnline,
                        cwd = "/phone/qa",
                    ),
                    GroupBotTarget(
                        botRef = "bot:${FakeRemoteTransport.DEVICE_ID}:alpha",
                        botId = "alpha",
                        botName = "Alpha",
                        deviceId = FakeRemoteTransport.DEVICE_ID,
                        deviceName = "Workstation",
                        isLocal = false,
                        isHome = false,
                        online = true,
                        cwd = "/work/alpha",
                    ),
                    GroupBotTarget(
                        botRef = "bot:${FakeRemoteTransport.DEVICE_ID}:beta",
                        botId = "beta",
                        botName = "Beta",
                        deviceId = FakeRemoteTransport.DEVICE_ID,
                        deviceName = "Workstation",
                        isLocal = false,
                        isHome = false,
                        online = true,
                        cwd = "/work/beta",
                    ),
                )
            },
            selfDeviceIdProvider = { "pc" },
            selfDeviceNameProvider = { "PC" },
            relayGateway = relay,
            remoteTransport = transport,
            remoteFileClient = RemoteFileClient(
                transport = transport,
                ioDispatcher = StandardTestDispatcher(testScope.testScheduler),
            ),
            clock = { now++ },
            registerPresentedArtifact = registerPresentedArtifact,
        )

        fun close() {
            rootDir.deleteRecursively()
        }
    }

    private class FakeGroupRelayGateway : GroupRelayGateway {
        private val groups = mutableListOf<ProjectGroup>()
        private val messages = mutableMapOf<String, MutableList<GroupMessage>>()
        private val groupsFlow = MutableStateFlow<List<ProjectGroup>>(emptyList())
        private val pushFlow = MutableSharedFlow<GroupRelayPushEvent>(extraBufferCapacity = 32)
        val upsertedReplies = mutableListOf<GroupReply>()
        var fetchGroupsCount: Int = 0
        var online: Boolean = true
        var failNextCreateMessage: Exception? = null
        private var seq = 1L

        override val relayGroups: StateFlow<List<ProjectGroup>> = groupsFlow.asStateFlow()
        override val relayGroupPushEvents: SharedFlow<GroupRelayPushEvent> = pushFlow.asSharedFlow()

        override fun isRelayGroupsOnline(): Boolean = online

        fun groupsSnapshot(): List<ProjectGroup> = groups.toList()

        fun seedGroup(group: ProjectGroup) {
            groups.removeAll { it.id == group.id }
            groups += group
            groupsFlow.value = groups.toList()
        }

        fun push(event: GroupRelayPushEvent) {
            pushFlow.tryEmit(event)
        }

        fun seedMessage(msg: GroupMessage) {
            messages.getOrPut(msg.groupId) { mutableListOf() }.add(msg)
        }

        override suspend fun fetchGroupsRemote(): List<ProjectGroup> {
            fetchGroupsCount += 1
            return groups.toList()
        }

        override suspend fun createGroupRemote(
            id: String?,
            name: String,
            projectBrief: String,
            workingDir: GroupWorkingDir?,
            memberBotRefs: List<String>,
            enabledInSuper: Boolean,
        ): RelayGroupMutationResult {
            val created = ProjectGroup(
                id = id ?: "grp-${groups.size + 1}",
                name = name,
                projectBrief = projectBrief,
                workingDir = workingDir,
                memberBotRefs = memberBotRefs,
                enabledInSuper = enabledInSuper,
                version = 1L,
                createdAt = 1L,
                updatedAt = 1L,
            )
            groups += created
            groupsFlow.value = groups.toList()
            return RelayGroupMutationResult(created, groups.toList())
        }

        override suspend fun updateGroupRemote(
            groupId: String,
            name: String?,
            projectBrief: String?,
            workingDir: GroupWorkingDir?,
            clearWorkingDir: Boolean,
            enabledInSuper: Boolean?,
        ): RelayGroupMutationResult? {
            val idx = groups.indexOfFirst { it.id == groupId }.takeIf { it >= 0 } ?: return null
            val cur = groups[idx]
            val updated = cur.copy(
                name = name ?: cur.name,
                projectBrief = projectBrief ?: cur.projectBrief,
                workingDir = if (clearWorkingDir) null else (workingDir ?: cur.workingDir),
                enabledInSuper = enabledInSuper ?: cur.enabledInSuper,
                version = cur.version + 1L,
            )
            groups[idx] = updated
            groupsFlow.value = groups.toList()
            return RelayGroupMutationResult(updated, groups.toList())
        }

        override suspend fun deleteGroupRemote(groupId: String): List<ProjectGroup> {
            groups.removeAll { it.id == groupId }
            groupsFlow.value = groups.toList()
            return groups.toList()
        }

        override suspend fun inviteGroupMembersRemote(groupId: String, botRefs: List<String>): RelayGroupMutationResult? {
            val idx = groups.indexOfFirst { it.id == groupId }.takeIf { it >= 0 } ?: return null
            val cur = groups[idx]
            val updated = cur.copy(memberBotRefs = (cur.memberBotRefs + botRefs).distinct(), version = cur.version + 1L)
            groups[idx] = updated
            groupsFlow.value = groups.toList()
            return RelayGroupMutationResult(updated, groups.toList())
        }

        override suspend fun kickGroupMemberRemote(groupId: String, botRef: String): RelayGroupMutationResult? {
            val idx = groups.indexOfFirst { it.id == groupId }.takeIf { it >= 0 } ?: return null
            val cur = groups[idx]
            val updated = cur.copy(memberBotRefs = cur.memberBotRefs.filterNot { it == botRef }, version = cur.version + 1L)
            groups[idx] = updated
            groupsFlow.value = groups.toList()
            return RelayGroupMutationResult(updated, groups.toList())
        }

        override suspend fun listGroupMessagesRemote(groupId: String, limit: Int, beforeSeq: Long?): GroupFeedPage {
            val list = messages[groupId].orEmpty()
            return GroupFeedPage(messages = list.takeLast(limit), hasMore = false, nextBefore = null)
        }

        override suspend fun createGroupMessageRemote(groupId: String, message: GroupMessage): GroupMessage {
            failNextCreateMessage?.let { err ->
                failNextCreateMessage = null
                throw err
            }
            val stored = message.copy(seq = seq++)
            messages.getOrPut(groupId) { mutableListOf() }.add(stored)
            return stored
        }

        override suspend fun upsertGroupReplyRemote(reply: GroupReply): GroupReply {
            upsertedReplies += reply
            val list = messages.getOrPut(reply.groupId) { mutableListOf() }
            val mIdx = list.indexOfFirst { it.id == reply.messageId }
            if (mIdx >= 0) {
                val msg = list[mIdx]
                val nextReplies = msg.replies.filterNot { it.botRef == reply.botRef } + reply
                list[mIdx] = msg.copy(replies = nextReplies)
            }
            return reply
        }
    }
}
