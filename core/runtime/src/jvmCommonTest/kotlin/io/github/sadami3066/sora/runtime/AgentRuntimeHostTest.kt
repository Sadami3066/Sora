package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.agent.AgentEvent
import io.github.sadami3066.sora.sdk.agent.AgentToolResult
import io.github.sadami3066.sora.sdk.agent.asAgentMessage
import io.github.sadami3066.sora.sdk.ai.AssistantMessage
import io.github.sadami3066.sora.sdk.ai.Model
import io.github.sadami3066.sora.sdk.ai.Provider
import io.github.sadami3066.sora.sdk.ai.StopReason
import io.github.sadami3066.sora.sdk.ai.TextDeltaEvent
import io.github.sadami3066.sora.sdk.ai.Usage
import io.github.sadami3066.sora.sdk.ai.auth.AuthOverrides
import io.github.sadami3066.sora.sdk.ai.auth.AuthResolver
import io.github.sadami3066.sora.sdk.ai.auth.ResolvedAuth
import io.github.sadami3066.sora.sdk.coding.session.QueueBehavior
import io.github.sadami3066.sora.sdk.coding.session.SessionEvent
import io.github.sadami3066.sora.runtime.testing.FakeSessionEngine
import io.github.sadami3066.sora.runtime.testing.FakeSessionHandle
import io.github.sadami3066.sora.runtime.testing.fakeModel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AgentRuntimeHostTest {
    @Test
    fun sendReattachesSessionAfterHandleIsReleased() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val opened = fixture.openHome(persisted = true)
            fixture.host.send(opened.sessionId, "first")
            assertEquals(1, fixture.engine.createCount)
            assertEquals(listOf("first"), fixture.engine.handles[0].prompts.map { it.text })

            fixture.host.closeSession(opened.sessionId)
            assertEquals(1, fixture.engine.handles[0].closed.size)

            fixture.host.send(opened.sessionId, "second")
            assertEquals(2, fixture.engine.createCount)
            assertEquals(opened.sessionId, fixture.engine.handles[1].sessionId)
            assertEquals(listOf("second"), fixture.engine.handles[1].prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun concurrentOpensCreateSingleSession() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            fixture.persistBotFile(AgentRuntimeHost.HOME_ID)
            val opened = withContext(Dispatchers.Default) {
                (1..8).map {
                    async { fixture.host.openBotSession(AgentRuntimeHost.HOME_ID) }
                }.awaitAll()
            }
            assertEquals(1, fixture.engine.createCount)
            assertEquals(1, opened.map { it.sessionId }.distinct().size)
            assertEquals(0, fixture.engine.handles[0].closed.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun deliverReminderInjectsWhenBusyAndStartsTurnWhenIdle() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val (opened, handle) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            handle.busy = true
            fixture.host.deliverReminder(opened.sessionId, "busy reminder", "r-busy")
            assertEquals(listOf("busy reminder"), handle.prompts.map { it.text })
            assertEquals(QueueBehavior.FollowUp, handle.prompts.single().behavior)

            handle.busy = false
            fixture.host.deliverReminder(opened.sessionId, "idle reminder", "r-idle")
            settle()
            assertEquals(listOf("busy reminder", "idle reminder"), handle.prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun deliverPluginTurnStartsIdleTurnAndQueuesWhenBusy() = runTest {
        val fixture = Fixture(backgroundScope)
        val received = mutableListOf<RuntimeEvent>()
        val subscription = backgroundScope.launch {
            fixture.host.events.collect { received += it.event }
        }
        try {
            runCurrent()
            val (opened, handle) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            val started = fixture.host.deliverPluginTurn(opened.sessionId, "plugin hello")
            assertTrue(started is PluginTurnResult.Started)
            settle()
            assertEquals(listOf("plugin hello"), handle.prompts.map { it.text })
            val injected = received.filterIsInstance<RuntimeEvent.TurnInjected>().single()
            assertEquals(TurnSource.PLUGIN, injected.source)
            assertEquals("plugin hello", injected.text)

            received.clear()
            handle.busy = true
            val steered = fixture.host.deliverPluginTurn(opened.sessionId, "steer me")
            assertTrue(steered is PluginTurnResult.Queued)
            assertEquals(QueueBehavior.Steer, handle.prompts.last().behavior)
            val followUp = fixture.host.deliverPluginTurn(opened.sessionId, "after this", followUp = true)
            assertTrue(followUp is PluginTurnResult.Queued)
            assertEquals(QueueBehavior.FollowUp, handle.prompts.last().behavior)
            settle()
            assertEquals(
                listOf("steer me", "after this"),
                received.filterIsInstance<RuntimeEvent.TurnInjected>().map { it.text },
            )
            assertTrue(received.filterIsInstance<RuntimeEvent.TurnInjected>().all { it.source == TurnSource.PLUGIN })
        } finally {
            subscription.cancel()
            fixture.close()
        }
    }

    @Test
    fun stopInvalidatesPendingGoalContinuation() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val ws2 = fixture.host.createWorkspace("Bot Two")
            val s1 = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true).first.sessionId
            val s2 = fixture.openBot(ws2.id, persisted = true).first.sessionId
            fixture.goalDriver.rounds(s1) += goalRound()
            fixture.goalDriver.rounds(s2) += goalRound()

            fixture.host.send(s1, "stop me")
            fixture.host.send(s2, "run goal")
            assertEquals(2, fixture.goalDriver.nextRoundCalls)

            fixture.host.stop(s1)
            advanceTimeBy(1_000)
            runCurrent()

            assertEquals(listOf("stop me"), fixture.engine.handles[0].prompts.map { it.text })
            assertEquals(listOf("run goal", "committed"), fixture.engine.handles[1].prompts.map { it.text })
            assertEquals(1, fixture.goalDriver.commits)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun runStartedPrecedesDeltasAndStructureSurvivesFlood() = runTest {
        val fixture = Fixture(backgroundScope)
        val gate = CompletableDeferred<Unit>()
        val received = mutableListOf<RuntimeEvent>()
        val subscription = backgroundScope.launch {
            fixture.host.events.collect { scoped ->
                if (!gate.isCompleted) gate.await()
                received += scoped.event
            }
        }
        try {
            runCurrent()
            fixture.engine.onCreated = { handle ->
                handle.onPrompt = {
                    handle.emit(textDelta("a"))
                    handle.emit(textDelta("b"))
                    repeat(600) { index -> handle.emit(textDelta("token $index")) }
                }
            }
            val opened = fixture.openHome(persisted = true)
            backgroundScope.launch { fixture.host.send(opened.sessionId, "stream") }
            settle()
            gate.complete(Unit)
            settle()

            val startedIndex = received.indexOfFirst { it is RuntimeEvent.RunStarted }
            val finishedIndex = received.indexOfFirst { it is RuntimeEvent.RunFinished }
            val firstDeltaIndex = received.indexOfFirst { it is RuntimeEvent.TextDelta }
            val lastDeltaIndex = received.indexOfLast { it is RuntimeEvent.TextDelta }
            val terminals = received.filterIsInstance<RuntimeEvent.RunFinished>()
            assertTrue(startedIndex >= 0)
            assertTrue(firstDeltaIndex > startedIndex)
            assertTrue(finishedIndex > startedIndex)
            assertTrue(lastDeltaIndex < finishedIndex)
            assertEquals(1, terminals.size)
            assertEquals(RunStatus.DONE, terminals.single().status)
        } finally {
            subscription.cancel()
            fixture.close()
        }
    }

    @Test
    fun runStartedCarriesPromptOnlyForUserTurns() = runTest {
        val fixture = Fixture(backgroundScope)
        val received = mutableListOf<SessionRuntimeEvent>()
        val subscription = backgroundScope.launch {
            fixture.host.events.collect { received += it }
        }
        try {
            runCurrent()
            val opened = fixture.openHome(persisted = true)
            fixture.host.send(opened.sessionId, "hello from user")
            settle()
            val userStarted = received.map { it.event }.filterIsInstance<RuntimeEvent.RunStarted>().single()
            assertEquals("hello from user", userStarted.prompt)

            received.clear()
            fixture.host.deliverReminder(opened.sessionId, "reminder body", null)
            settle()
            val reminderStarted = received.map { it.event }.filterIsInstance<RuntimeEvent.RunStarted>().single()
            assertEquals("", reminderStarted.prompt)
        } finally {
            subscription.cancel()
            fixture.close()
        }
    }

    @Test
    fun reconfigureDefersRebuildUntilTurnEnds() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val (opened, handle) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            handle.suspendPrompt = true
            backgroundScope.launch { fixture.host.send(opened.sessionId, "turn") }
            settle()
            assertEquals(1, fixture.engine.createCount)
            assertEquals(1, handle.prompts.size)

            fixture.host.reconfigure()
            assertEquals(1, fixture.engine.createCount)

            handle.promptGate.complete(Unit)
            settle()

            assertEquals(2, fixture.engine.createCount)
            assertEquals(1, handle.closed.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun reconfigureKeepsUnpersistedSessionAttached() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val opened = fixture.host.openBotSession(AgentRuntimeHost.HOME_ID)
            assertEquals(1, fixture.engine.createCount)

            fixture.host.reconfigure()

            assertEquals(1, fixture.engine.createCount)
            fixture.host.send(opened.sessionId, "first")
            assertEquals(listOf("first"), fixture.engine.handles[0].prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun draftSessionSurvivesIdleSweep() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val draft = fixture.host.openBotSession(AgentRuntimeHost.HOME_ID)
            val draftHandle = fixture.engine.handles.last()
            val ws2 = fixture.host.createWorkspace("Bot Two")
            fixture.openBot(ws2.id, persisted = true)
            val created = fixture.engine.createCount

            fixture.now = HandleBudget.IDLE_TTL_MS + 1
            advanceTimeBy(HandleBudget.SWEEP_INTERVAL_MS + 1)
            runCurrent()

            assertTrue(draftHandle.closed.isEmpty())
            assertEquals(created, fixture.engine.createCount)
            fixture.host.send(draft.sessionId, "first")
            assertEquals(listOf("first"), draftHandle.prompts.map { it.text })
            assertEquals(created, fixture.engine.createCount)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun reloadReconnectsPersistedSessionAfterIdleSweep() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val (opened, original) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            val ws2 = fixture.host.createWorkspace("Bot Two")
            fixture.openBot(ws2.id, persisted = false)

            fixture.now = HandleBudget.IDLE_TTL_MS + 1
            advanceTimeBy(HandleBudget.SWEEP_INTERVAL_MS + 1)
            runCurrent()
            assertEquals(1, original.closed.size)
            assertEquals(AgentRuntimeHost.HOME_ID, fixture.host.botIdForSession(opened.sessionId))

            val reopened = fixture.host.reloadSession(opened.sessionId)

            assertEquals(opened.sessionId, reopened)
            assertEquals(3, fixture.engine.createCount)
            assertTrue(fixture.engine.handles.last().closed.isEmpty())
            fixture.host.send(opened.sessionId, "after reload")
            assertEquals(listOf("after reload"), fixture.engine.handles.last().prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun reloadKeepsUnpersistedSessionResident() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val opened = fixture.host.openBotSession(AgentRuntimeHost.HOME_ID)
            val handle = fixture.engine.handles.last()

            val reopened = fixture.host.reloadSession(opened.sessionId)

            assertEquals(opened.sessionId, reopened)
            assertEquals(1, fixture.engine.createCount)
            assertTrue(handle.closed.isEmpty())
            fixture.host.send(opened.sessionId, "hello")
            assertEquals(listOf("hello"), handle.prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun sendWaitsForInFlightReconfigure() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val opened = fixture.openHome(persisted = true)
            val createGate = CompletableDeferred<Unit>()
            val createEntered = CompletableDeferred<Unit>()
            var creates = 0
            fixture.engine.onCreating = {
                creates += 1
                if (creates == 1) {
                    createEntered.complete(Unit)
                    createGate.await()
                }
            }
            val reconfigure = backgroundScope.launch { fixture.host.reconfigure() }
            createEntered.await()

            var sent = false
            val sender = backgroundScope.launch {
                fixture.host.send(opened.sessionId, "during reconfigure")
                sent = true
            }
            settle()
            assertFalse(sent)

            createGate.complete(Unit)
            settle()
            reconfigure.join()
            sender.join()

            assertTrue(sent)
            assertEquals(2, fixture.engine.createCount)
            assertEquals(listOf("during reconfigure"), fixture.engine.handles.last().prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun reloadWaitsForInFlightIdleCloseThenReconnects() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val (opened, original) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            val ws2 = fixture.host.createWorkspace("Bot Two")
            fixture.openBot(ws2.id, persisted = false)

            val closeGate = CompletableDeferred<Unit>()
            original.closeGate = closeGate
            fixture.now = HandleBudget.IDLE_TTL_MS + 1
            advanceTimeBy(HandleBudget.SWEEP_INTERVAL_MS + 1)
            runCurrent()
            assertTrue(original.closed.isEmpty())

            var reloaded: String? = null
            val reload = backgroundScope.launch { reloaded = fixture.host.reloadSession(opened.sessionId) }
            settle()
            assertNull(reloaded)

            closeGate.complete(Unit)
            settle()
            reload.join()

            assertEquals(opened.sessionId, reloaded)
            assertEquals(3, fixture.engine.createCount)
            fixture.host.send(opened.sessionId, "after close")
            assertEquals(listOf("after close"), fixture.engine.handles.last().prompts.map { it.text })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun sendOnUnknownSessionFailsAsTerminal() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val failure = runCatching { fixture.host.send("missing-session", "hello") }.exceptionOrNull()
            assertEquals("Agent session is not ready", failure?.message)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun syncCustomProvidersReachesActiveBotSessions() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val ws2 = fixture.host.createWorkspace("Coder")
            fixture.host.openBotSession(AgentRuntimeHost.HOME_ID)
            val draft = fixture.engine.handles.last()
            val persisted = fixture.openBot(ws2.id, persisted = true).second
            val provider = Provider(
                id = "custom-test",
                name = "Custom",
                baseUrl = "https://example.com/v1",
                apiProviders = emptyMap(),
                models = emptyList(),
                auth = object : AuthResolver {
                    override suspend fun resolve(overrides: AuthOverrides?): ResolvedAuth = ResolvedAuth(apiKey = "", source = "test")
                },
            )

            fixture.host.syncCustomProviders(listOf(provider))

            assertEquals(listOf("custom-test"), draft.registeredProviders.map { it.id })
            assertEquals(listOf("custom-test"), persisted.registeredProviders.map { it.id })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun toolFinishedCarriesResultDetails() = runTest {
        val fixture = Fixture(backgroundScope)
        val received = mutableListOf<SessionRuntimeEvent>()
        val subscription = backgroundScope.launch {
            fixture.host.events.collect { received += it }
        }
        try {
            runCurrent()
            val (opened, handle) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            handle.suspendPrompt = true
            backgroundScope.launch { fixture.host.send(opened.sessionId, "go") }
            settle()
            received.clear()

            val details = buildJsonObject { put("draftId", "draft-1") }
            handle.emit(toolStart("mail_draft"))
            handle.emit(
                SessionEvent.AgentEventReceived(
                    AgentEvent.ToolExecutionEnd(
                        "call-mail_draft",
                        "mail_draft",
                        AgentToolResult(details = details),
                        false,
                    ),
                ),
            )
            settle()

            val finished = received.map { it.event }.filterIsInstance<RuntimeEvent.ToolFinished>().single()
            assertEquals(details, finished.details)
        } finally {
            subscription.cancel()
            fixture.close()
        }
    }

    @Test
    fun activityFollowsRetryLifecycleAndResetsOnRecovery() = runTest {
        val fixture = Fixture(backgroundScope)
        val received = mutableListOf<SessionRuntimeEvent>()
        val subscription = backgroundScope.launch {
            fixture.host.events.collect { received += it }
        }
        try {
            runCurrent()
            val (opened, handle) = fixture.openBot(AgentRuntimeHost.HOME_ID, persisted = true)
            handle.suspendPrompt = true
            backgroundScope.launch { fixture.host.send(opened.sessionId, "retry me") }
            settle()
            assertEquals(1, handle.prompts.size)

            received.clear()
            handle.emit(SessionEvent.RetryScheduled(1, 100, "network"))
            settle()
            assertEquals(listOf<RuntimeActivity?>(RuntimeActivity.Retrying(1)), activityChanges(received))

            handle.emit(messageStart())
            settle()
            assertEquals(RuntimeActivity.Thinking, activityChanges(received).last())

            handle.emit(textDelta("a"))
            handle.emit(textDelta("b"))
            settle()
            assertEquals(1, activityChanges(received).count { it == RuntimeActivity.Thinking })

            handle.emit(SessionEvent.RetryScheduled(2, 100, "network"))
            handle.emit(SessionEvent.RetrySucceeded(2))
            settle()
            assertEquals(RuntimeActivity.Thinking, activityChanges(received).last())

            handle.emit(toolStart("bash"))
            settle()
            assertEquals(RuntimeActivity.RunningTool("bash"), activityChanges(received).last())

            handle.emit(toolEnd("bash"))
            settle()
            assertEquals(RuntimeActivity.Thinking, activityChanges(received).last())

            handle.promptGate.complete(Unit)
            settle()

            assertEquals(
                listOf<RuntimeActivity?>(
                    RuntimeActivity.Retrying(1),
                    RuntimeActivity.Thinking,
                    RuntimeActivity.Retrying(2),
                    RuntimeActivity.Thinking,
                    RuntimeActivity.RunningTool("bash"),
                    RuntimeActivity.Thinking,
                    null,
                ),
                activityChanges(received),
            )
        } finally {
            subscription.cancel()
            fixture.close()
        }
    }

    @Test
    fun openBotSessionInheritsBotDefaultModelAndFallsBackToGlobal() = runTest {
        val fixture = Fixture(backgroundScope)
        try {
            val global = ModelConfig("deepseek", "deepseek-chat", ThinkingLevel.OFF)
            fixture.settings.save(global)
            val bot = fixture.host.createWorkspace("Coder")
            val botDefault = ModelConfig("openai", "gpt-5", ThinkingLevel.HIGH)
            fixture.host.updateWorkspaceDefaultModel(bot.id, botDefault)

            val first = fixture.host.openBotSession(bot.id)
            assertEquals(botDefault, fixture.engine.configs.last())

            fixture.host.closeSession(first.sessionId)
            fixture.host.updateWorkspaceDefaultModel(bot.id, null)
            fixture.host.openBotSession(bot.id)
            assertEquals(global, fixture.engine.configs.last())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun reconfigureUpdatesUnpersistedDraftHandleModelWhenFirstProviderConfigured() = runTest {
        var configured = emptySet<String>()
        val catalog = object : ProviderDirectory {
            override val summaries = listOf(
                ProviderSummary("deepseek", "DeepSeek", 1, null, false, false),
                ProviderSummary("openai", "OpenAI", 1, null, false, true),
            )
            override fun summary(providerId: String) = summaries.firstOrNull { it.id == providerId }
            override fun models(providerId: String) = when (providerId) {
                "deepseek" -> listOf(ModelOption("deepseek", "deepseek-chat", "DeepSeek Chat", listOf(ThinkingLevel.OFF)))
                "openai" -> listOf(ModelOption("openai", "gpt-5", "GPT-5", listOf(ThinkingLevel.OFF, ThinkingLevel.LOW)))
                else -> emptyList()
            }
            override fun resolveConfig(config: ModelConfig) = config
            override fun sdkModel(providerId: String, modelId: String): Model =
                fakeModel.copy(id = modelId, name = modelId, provider = providerId)
            override fun modelReference(providerId: String, modelId: String) = "$providerId/$modelId"
        }
        val fixture = Fixture(
            scope = backgroundScope,
            providers = catalog,
            configuredProviderIds = { configured },
        )
        try {
            fixture.settings.save(ModelConfig("deepseek", "deepseek-chat", ThinkingLevel.OFF))
            val opened = fixture.host.openBotSession(AgentRuntimeHost.HOME_ID)
            val draftHandle = fixture.engine.handles.single()
            draftHandle.model = fakeModel.copy(id = "deepseek-chat", name = "DeepSeek Chat", provider = "deepseek")
            assertEquals(1, fixture.engine.createCount)

            configured = setOf("openai")
            fixture.settings.save(ModelConfig("openai", "gpt-5", ThinkingLevel.OFF))
            fixture.host.reconfigure()

            assertEquals(1, fixture.engine.createCount)
            assertTrue(draftHandle.closed.isEmpty())
            val snap = fixture.host.sessionModel(opened.sessionId)
            assertEquals("openai", snap?.providerId)
            assertEquals("gpt-5", snap?.modelId)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun openBotSessionAndReconfigureRebindCwdWhenResolveWorkingDirChanges() = runTest {
        val projectDir = Files.createTempDirectory("group-project").toFile()
        var groupProjectPath: String? = null
        val fixture = Fixture(
            scope = backgroundScope,
            resolveWorkingDir = { ws ->
                if (ws.id == "coder" && groupProjectPath != null) groupProjectPath!! else ws.cwd
            },
        )
        try {
            val botSandbox = File(fixture.botsDir, "coder/workspace").apply { mkdirs() }
            fixture.workspaces.add(
                RuntimeWorkspace(
                    id = "coder",
                    name = "Coder",
                    cwd = botSandbox.absolutePath,
                ),
            )
            // Initial draft opens in sandbox cwd
            val initial = fixture.host.openBotSession("coder")
            assertEquals(botSandbox.absolutePath, initial.cwd)
            assertEquals(1, fixture.engine.createCount)

            // Joining a group with workingDir rebinds even draft session to projectDir
            groupProjectPath = projectDir.absolutePath
            val afterJoin = fixture.host.openBotSession("coder")
            assertEquals(projectDir.absolutePath, afterJoin.cwd)
            assertEquals(2, fixture.engine.createCount)
            assertEquals(initial.sessionId, afterJoin.sessionId)

            // No-op reconfigure keeps same session handle when cwd hasn't changed
            fixture.host.reconfigureBotSession("coder")
            assertEquals(2, fixture.engine.createCount)

            // Leaving/disbanding group rebinds back to sandbox cwd
            groupProjectPath = null
            fixture.host.reconfigureBotSession("coder")
            val afterLeave = fixture.host.openBotSession("coder")
            assertEquals(botSandbox.absolutePath, afterLeave.cwd)
            assertEquals(3, fixture.engine.createCount)
        } finally {
            fixture.close()
            projectDir.deleteRecursively()
        }
    }

    private fun activityChanges(events: List<SessionRuntimeEvent>): List<RuntimeActivity?> =
        events.map { it.event }.filterIsInstance<RuntimeEvent.ActivityChanged>().map { it.activity }

    private fun messageStart(): SessionEvent = SessionEvent.AgentEventReceived(
        AgentEvent.MessageStart(assistantMessage.asAgentMessage()),
    )

    private fun toolStart(name: String): SessionEvent = SessionEvent.AgentEventReceived(
        AgentEvent.ToolExecutionStart("call-$name", name, JsonObject(emptyMap())),
    )

    private fun toolEnd(name: String): SessionEvent = SessionEvent.AgentEventReceived(
        AgentEvent.ToolExecutionEnd("call-$name", name, AgentToolResult(), false),
    )

    private fun kotlinx.coroutines.test.TestScope.settle() {
        repeat(32) {
            runCurrent()
        }
    }

    private fun goalRound(): GoalRound = GoalRound(
        round = 1,
        maxRounds = 0,
        prompt = "goal round",
        goalId = "goal-1",
        revision = 1,
    )

    private fun textDelta(text: String): SessionEvent = SessionEvent.AgentEventReceived(
        AgentEvent.MessageUpdate(
            message = assistantMessage.asAgentMessage(),
            assistantMessageEvent = TextDeltaEvent(
                contentIndex = 0,
                delta = text,
                partial = assistantMessage,
            ),
        ),
    )

    private class Fixture(
        scope: CoroutineScope,
        val providers: ProviderDirectory = FakeProviderDirectory(),
        configuredProviderIds: (() -> Set<String>)? = null,
        resolveWorkingDir: suspend (RuntimeWorkspace) -> String = { it.cwd },
    ) {
        var now: Long = 0L

        val homeDir: File = Files.createTempDirectory("host-home").toFile()
        val botsDir: File = Files.createTempDirectory("host-bots").toFile()
        val engine = FakeSessionEngine()
        val settings = FakeModelSettings()
        val workspaces = FakeWorkspaceDirectory()
        val goalDriver = FakeGoalDriver()

        val host = AgentRuntimeHost(
            homeDir = homeDir,
            botsDir = botsDir,
            engineFactory = { _, _ -> engine },
            modelSettings = settings,
            workspaces = workspaces,
            providers = providers,
            backgroundScope = scope,
            goalDriver = goalDriver,
            sessionCleaner = null,
            sessionArchived = null,
            keepHandleAlive = { false },
            clock = { now },
            configuredProviderIds = configuredProviderIds,
            resolveWorkingDir = resolveWorkingDir,
        )

        fun persistBotFile(botId: String): File =
            host.botSessionFile(botId).apply {
                parentFile?.mkdirs()
                writeText("{}\n")
            }

        suspend fun openHome(persisted: Boolean = false): OpenedSession {
            if (persisted) persistBotFile(AgentRuntimeHost.HOME_ID)
            return host.openBotSession(AgentRuntimeHost.HOME_ID)
        }

        suspend fun openBot(botId: String, persisted: Boolean = false): Pair<OpenedSession, FakeSessionHandle> {
            if (persisted) persistBotFile(botId)
            val opened = host.openBotSession(botId)
            return opened to engine.handles.last()
        }

        fun close() {
            homeDir.deleteRecursively()
            botsDir.deleteRecursively()
        }
    }

    private class FakeModelSettings : ModelSettings {
        private val state = MutableStateFlow(ModelConfig())
        override val config: Flow<ModelConfig> = state
        override suspend fun read(): ModelConfig = state.value
        override suspend fun save(config: ModelConfig) {
            state.value = config
        }
    }

    private class FakeWorkspaceDirectory : WorkspaceDirectory {
        private val entries = mutableListOf<RuntimeWorkspace>()
        private var homeDefaultModel: ModelConfig? = null
        private var homeProfile = HomeWorkspaceProfile()

        override suspend fun read(): List<RuntimeWorkspace> = entries.toList()

        override suspend fun add(workspace: RuntimeWorkspace) {
            entries.removeAll { it.id == workspace.id }
            entries += workspace
        }

        override suspend fun remove(id: String) {
            entries.removeAll { it.id == id }
        }

        override suspend fun readHomeDefaultModel(): ModelConfig? = homeDefaultModel

        override suspend fun updateHomeDefaultModel(model: ModelConfig?) {
            homeDefaultModel = model
        }

        override suspend fun readHomeProfile(): HomeWorkspaceProfile = homeProfile

        override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) {
            homeProfile = profile
        }
    }

    private class FakeProviderDirectory : ProviderDirectory {
        override val summaries: List<ProviderSummary> = emptyList()
        override fun summary(providerId: String): ProviderSummary? = null
        override fun models(providerId: String): List<ModelOption> = emptyList()
        override fun resolveConfig(config: ModelConfig): ModelConfig = config
        override fun sdkModel(providerId: String, modelId: String): Model? = null
        override fun modelReference(providerId: String, modelId: String): String = "$providerId/$modelId"
    }

    private class FakeGoalDriver : GoalDriver {
        private val roundsBySession = mutableMapOf<String, ArrayDeque<GoalRound>>()
        var nextRoundCalls = 0
        var commits = 0
        fun rounds(sessionId: String): ArrayDeque<GoalRound> = roundsBySession.getOrPut(sessionId) { ArrayDeque() }
        override suspend fun noteTurn(sessionId: String, source: TurnSource) = Unit
        override suspend fun nextRound(sessionId: String, source: TurnSource, succeeded: Boolean): GoalRound? {
            nextRoundCalls += 1
            return roundsBySession[sessionId]?.removeFirstOrNull()
        }
        override suspend fun commitRound(sessionId: String, goalId: String, revision: Long): GoalRound? {
            commits += 1
            return GoalRound(round = 2, maxRounds = 0, prompt = "committed", goalId = goalId)
        }
        override suspend fun pauseOnStop(sessionId: String) = Unit
        override suspend fun clearSession(sessionId: String) = Unit
    }

    private companion object {
        val assistantMessage: AssistantMessage = AssistantMessage(
            content = mutableListOf(),
            api = "fake",
            provider = "fake",
            model = "fake",
            usage = Usage.empty(),
            stopReason = StopReason.Stop,
            timestamp = 0L,
        )
    }
}
