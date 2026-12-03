package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.runtime.superagent.BotDispatchTracker
import kotlinx.coroutines.test.StandardTestDispatcher
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DurabilityControlPlaneTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("sora-durability-test").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun atomicFileIoWritesCleanlyAndQuarantinesCorruptFiles() {
        val target = File(root, "nested/state.json")
        AtomicFileIo.writeTextAtomicallySync(target, """{"v":1}""")
        assertEquals("""{"v":1}""", target.readText(Charsets.UTF_8))

        AtomicFileIo.writeTextAtomicallySync(target, """{"v":2}""")
        assertEquals("""{"v":2}""", target.readText(Charsets.UTF_8))
        val leftoverTmps = target.parentFile.listFiles()?.filter { it.name.contains(".tmp-") }.orEmpty()
        assertTrue(leftoverTmps.isEmpty())

        val quarantined = AtomicFileIo.quarantineCorruptFile(target)
        assertNotNull(quarantined)
        assertFalse(target.exists())
        assertTrue(quarantined!!.isFile)
        assertEquals("""{"v":2}""", quarantined.readText(Charsets.UTF_8))
    }

    @Test
    fun goalServicePersistsArmedGoalsAcrossRestart() = runTest {
        val stateDir = File(root, "goals")
        val first = GoalService(directory = stateDir)
        val created = first.create("s-1", "Ship durability", maxRounds = 5)
        assertNotNull(created)
        assertEquals(listOf("s-1"), first.armedActiveSessionIds())

        val paused = first.create("s-2", "Paused task", maxRounds = 3)
        assertNotNull(paused)
        first.pause("s-2")

        val restarted = GoalService(directory = stateDir)
        assertEquals(GoalPhase.ACTIVE, restarted.goals.value["s-1"]?.goal?.phase)
        assertEquals(GoalPhase.PAUSED, restarted.goals.value["s-2"]?.goal?.phase)
        assertEquals(listOf("s-1"), restarted.armedActiveSessionIds())
    }

    @Test
    fun pendingInputsStoreSurvivesRestartAndConsumesOnce() {
        val dir = File(root, "pending")
        val first = PendingInputsStore(dir)
        first.save("s-1", PendingInputs.Snapshot(steering = listOf("stop and check"), followUp = listOf("then test")))

        val reloaded = PendingInputsStore(dir)
        val snap = reloaded.get("s-1")
        assertNotNull(snap)
        assertEquals(listOf("stop and check"), snap!!.steering)
        assertEquals(listOf("then test"), snap.followUp)

        val consumed = reloaded.consume("s-1")
        assertEquals(snap, consumed)
        assertNull(reloaded.get("s-1"))

        val third = PendingInputsStore(dir)
        assertNull(third.get("s-1"))
    }

    @Test
    fun jobRegistryPersistsRunningJobsAcrossRestart() = runTest {
        val dir = File(root, "jobs")
        val neverExits = CompletableDeferred<Int>()
        val runner = BackgroundCommandRunner { _, _ -> neverExits.await() }
        val first = JobRegistry(
            scope = backgroundScope,
            runner = runner,
            notifier = { _, _, _ -> },
            directory = dir,
        )
        val started = first.start("s-1", "long-build", "make all")
        assertNotNull(started.id)
        runCurrent()
        assertEquals(JobStatus.RUNNING, first.jobs.value.single().status)

        val restarted = JobRegistry(
            scope = backgroundScope,
            runner = runner,
            notifier = { _, _, _ -> },
            directory = dir,
        )
        val recoveredJob = restarted.jobs.value.single()
        assertEquals(started.id, recoveredJob.id)
        assertEquals(JobStatus.INTERRUPTED, recoveredJob.status)
        neverExits.complete(0)
    }

    @Test
    fun runLedgerPersistsProgressMetadataIntoInterruptedRun() = runTest {
        val dir = File(root, "runs")
        val first = RunLedger(dir)
        first.begin(
            sessionId = "s-1",
            runId = "run-1",
            startedAt = 1_000L,
            source = TurnSource.USER,
            promptPreview = "fix flaky test",
        )
        first.updateProgress(runId = "run-1", lastPhase = "tool", lastToolName = "bash")

        val restarted = RunLedger(dir)
        restarted.loadLeftovers()
        val interrupted = restarted.interruptedRuns.value.single()
        assertEquals("run-1", interrupted.runId)
        assertEquals("s-1", interrupted.sessionId)
        assertEquals("fix flaky test", interrupted.promptPreview)
        assertEquals("tool", interrupted.lastPhase)
        assertEquals("bash", interrupted.lastToolName)
    }

    @Test
    fun botDispatchTrackerPersistsDispatchesWhitelistAndSettingsAcrossRestart() = runTest {
        val superDir = File(root, "super")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tracker = BotDispatchTracker(superDir, ioDispatcher = dispatcher)
        tracker.ensure()

        val queued = BotDispatchRecord(
            dispatchId = "disp-q",
            botRef = SuperRuntime.HOME_BOT_REF,
            botId = "home",
            botName = "Sora",
            status = BotDispatchStatus.QUEUED,
            promptPreview = "Run full test suite",
            startedAt = 100L,
            updatedAt = 100L,
            lastProgressAt = 100L,
        )
        val waiting = BotDispatchRecord(
            dispatchId = "disp-w",
            botRef = "bot:local:coder",
            botId = "coder",
            botName = "Coder",
            status = BotDispatchStatus.WAITING_INPUT,
            promptPreview = "Deploy build",
            pendingQuestion = PendingQuestion(
                requestId = "q-1",
                sessionId = "bot:coder",
                toolCallId = "tc-1",
                questions = listOf(UserQuestion(id = "u1", header = "Confirm", question = "Proceed?")),
            ),
            startedAt = 200L,
            updatedAt = 200L,
            lastProgressAt = 200L,
        )

        tracker.upsertDispatch(queued)
        tracker.upsertDispatch(waiting)
        tracker.setBotEnabled("bot:local:coder", false, "local")
        tracker.updateSettings(SuperRuntimeSettings(stallTimeoutMs = 15 * 60_000L, receiptMaxChars = 2_000))

        val reopened = BotDispatchTracker(superDir, ioDispatcher = dispatcher)
        reopened.ensure()
        assertEquals(2, reopened.activeDispatches.value.size)
        assertEquals(BotDispatchStatus.QUEUED, reopened.activeDispatchById("disp-q")?.status)
        assertEquals("q-1", reopened.activeDispatchById("disp-w")?.pendingQuestion?.requestId)
        assertFalse(reopened.isBotEnabled("bot:local:coder", "local"))
        assertTrue(reopened.isBotEnabled(SuperRuntime.HOME_BOT_REF, "local"))
        assertEquals(15 * 60_000L, reopened.readSettings().stallTimeoutMs)
        assertEquals(2_000, reopened.readSettings().receiptMaxChars)
    }
}
