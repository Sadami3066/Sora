package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.GroupRelayGateway
import io.github.sadami3066.sora.data.relay.GroupRelayPushEvent
import io.github.sadami3066.sora.data.relay.RelayGroupMutationResult
import io.github.sadami3066.sora.data.relay.RemoteCallError
import io.github.sadami3066.sora.runtime.CAPABILITIES_NOTICE_CUSTOM_TYPE
import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupReplyStatus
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
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.ui.chat.testing.FakeAgentRuntime
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
            assertEquals(listOf("Status check"), fixture.runtime.sent)
            assertEquals(1, fixture.transport.calls.count { it.to == "phone" && it.method == "bot.prompt" })
            val remoteCall = fixture.transport.calls.last { it.method == "bot.prompt" }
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
            assertEquals(listOf("Status check"), fixture.runtime.sent)
            assertEquals(2, fixture.transport.calls.count { it.to == "phone" && it.method == "bot.prompt" })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun busySessionUsesFollowUpWithoutLeakingPriorPrivateTurn() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "Core",
                memberBotRefs = listOf("bot:pc:api"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")
            fixture.runtime.setBusy(setOf("sess-api"))

            val msg = fixture.coordinator.sendMessage(group.id, "Implement endpoint")
            runCurrent()

            assertEquals(listOf("Implement endpoint"), fixture.runtime.followUps)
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

            // Now queued Group turn starts and completes.
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunStarted("grp-run", 3L, "Implement endpoint"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ReasoningDelta("grp-run", "hidden reasoning"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ToolStarted("grp-run", "tc1", "edit", emptyMap(), 4L))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.ActivityChanged("grp-run", RuntimeActivity.Thinking))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.TextDelta("grp-run", "Endpoint ready"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished("grp-run", "Endpoint ready", RunStatus.DONE, 5L))
            settle()

            val doneReply = fixture.coordinator.listMessages(group.id).messages.single().replies.single()
            assertEquals(GroupReplyStatus.DONE, doneReply.status)
            assertEquals("Endpoint ready", doneReply.text)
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
            assertEquals(1, fixture.runtime.sent.size)

            fixture.phoneOnline = true
            val retried = fixture.coordinator.retryReply(group.id, msg.id, "bot:phone:qa")
            settle()

            assertEquals(GroupReplyStatus.PENDING, retried.status)
            assertEquals(1, fixture.transport.calls.count { it.to == "phone" && it.method == "bot.prompt" })
            // Retrying QA did NOT re-run local API bot
            assertEquals(1, fixture.runtime.sent.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun deliverableCardsAndPendingQuestionsAreForwardedAndAnswerable() = runTest {
        val fixture = Fixture(this)
        try {
            val group = fixture.coordinator.createGroup(
                name = "Design",
                memberBotRefs = listOf("bot:pc:api"),
            )
            fixture.runtime.registerBotSession("api", "sess-api")

            val msg = fixture.coordinator.sendMessage(group.id, "Generate report")
            runCurrent()
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunStarted("run-card", 10L))
            // Capabilities notice must be ignored in Group timeline
            fixture.runtime.emitFor(
                "sess-api",
                RuntimeEvent.PluginCustomMessage("run-card", CAPABILITIES_NOTICE_CUSTOM_TYPE, "{}", "caps", true),
            )
            // Deliverable present card must be captured
            fixture.runtime.emitFor(
                "sess-api",
                RuntimeEvent.PluginCustomMessage(
                    runId = "run-card",
                    customType = "sora.present",
                    payload = """{"cardId":"card-1","type":"summary","title":"Build Report","data":{"ok":true}}""",
                    text = "Build Report",
                    display = true,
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

            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished("run-card", "Done", RunStatus.DONE, 20L))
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
                id = "gmsg-remote-1",
                groupId = group.id,
                seq = 1L,
                senderDeviceId = "phone",
                text = "Run tests from phone",
                targetBotRefs = listOf("bot:pc:api"),
                isBroadcast = false,
                createdAt = 100L,
                replies = listOf(
                    GroupReply(
                        messageId = "gmsg-remote-1",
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

            fixture.coordinator.onGroupTurnDispatched(
                sessionId = "sess-api",
                botId = "api",
                groupId = group.id,
                groupMessageId = msg.id,
                queued = false,
            )
            runCurrent()

            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunStarted("run-owner", 110L))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.TextDelta("run-owner", "All 42 passed"))
            fixture.runtime.emitFor("sess-api", RuntimeEvent.RunFinished("run-owner", "All 42 passed", RunStatus.DONE, 120L))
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
            assertEquals("You are an obsessive Kotlin reviewer.", sections["bot_persona"])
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

    private fun TestScope.settle() {
        repeat(32) {
            runCurrent()
        }
    }

    private class Fixture(testScope: TestScope) {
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
                )
            },
            selfDeviceIdProvider = { "pc" },
            selfDeviceNameProvider = { "PC" },
            relayGateway = relay,
            remoteTransport = transport,
            clock = { now++ },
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
        private var seq = 1L

        override val relayGroups: StateFlow<List<ProjectGroup>> = groupsFlow.asStateFlow()
        override val relayGroupPushEvents: SharedFlow<GroupRelayPushEvent> = pushFlow.asSharedFlow()

        override fun isRelayGroupsOnline(): Boolean = true

        fun seedMessage(msg: GroupMessage) {
            messages.getOrPut(msg.groupId) { mutableListOf() }.add(msg)
        }

        override suspend fun fetchGroupsRemote(): List<ProjectGroup> = groups.toList()

        override suspend fun createGroupRemote(
            id: String?,
            name: String,
            projectBrief: String,
            workingDir: GroupWorkingDir?,
            memberBotRefs: List<String>,
        ): RelayGroupMutationResult {
            val created = ProjectGroup(
                id = id ?: "grp-${groups.size + 1}",
                name = name,
                projectBrief = projectBrief,
                workingDir = workingDir,
                memberBotRefs = memberBotRefs,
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
        ): RelayGroupMutationResult? {
            val idx = groups.indexOfFirst { it.id == groupId }.takeIf { it >= 0 } ?: return null
            val cur = groups[idx]
            val updated = cur.copy(
                name = name ?: cur.name,
                projectBrief = projectBrief ?: cur.projectBrief,
                workingDir = if (clearWorkingDir) null else (workingDir ?: cur.workingDir),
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
