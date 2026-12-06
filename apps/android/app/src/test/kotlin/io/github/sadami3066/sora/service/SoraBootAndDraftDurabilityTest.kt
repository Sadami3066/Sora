package io.github.sadami3066.sora.service

import io.github.sadami3066.sora.conversation.ConversationStrings
import io.github.sadami3066.sora.data.AttachmentImport
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.runtime.Timer
import io.github.sadami3066.sora.runtime.TimerTrigger
import io.github.sadami3066.sora.ui.common.chat.ChatUiState
import io.github.sadami3066.sora.ui.common.chat.QuotedMessage
import io.github.sadami3066.sora.ui.common.chat.state.SessionDraftStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SoraBootAndDraftDurabilityTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("sora-android-durability").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun bootEligibilityStartsOnlyWhenBackgroundWorkExists() {
        assertFalse(
            SoraBootReceiver.shouldStartOnBoot(
                hasEnabledTimers = false,
                hasActiveGoals = false,
                hasPairedRelay = false,
            ),
        )
        assertTrue(SoraBootReceiver.shouldStartOnBoot(true, false, false))
        assertTrue(SoraBootReceiver.shouldStartOnBoot(false, true, false))
        assertTrue(SoraBootReceiver.shouldStartOnBoot(false, false, true))
    }

    @Test
    fun bootReceiverParsesActiveGoalsFromStateFile() {
        val file = File(tempDir, "goals.json")
        assertFalse(SoraBootReceiver.hasActiveGoalsInFile(file))

        file.writeText("""{"schemaVersion":1,"entries":[{"sessionId":"s1","armed":false,"phase":"PAUSED"}]}""")
        assertFalse(SoraBootReceiver.hasActiveGoalsInFile(file))

        file.writeText("""{"schemaVersion":1,"entries":[{"sessionId":"s1","armed":true,"phase":"ACTIVE"}]}""")
        assertTrue(SoraBootReceiver.hasActiveGoalsInFile(file))
    }

    @Test
    fun timerAlarmSchedulerPicksEarliestEnabledAndClampsOverdue() {
        val now = 100_000L
        val disabled = sampleTimer("t1", enabled = false, nextRunAt = 50_000L)
        val later = sampleTimer("t2", enabled = true, nextRunAt = 200_000L)
        val sooner = sampleTimer("t3", enabled = true, nextRunAt = 120_000L)
        val overdue = sampleTimer("t4", enabled = true, nextRunAt = 80_000L)

        assertNull(TimerAlarmScheduler.nextTriggerAtMs(listOf(disabled), nowMs = now))
        assertEquals(120_000L, TimerAlarmScheduler.nextTriggerAtMs(listOf(disabled, later, sooner), nowMs = now))
        assertEquals(101_000L, TimerAlarmScheduler.nextTriggerAtMs(listOf(later, overdue), nowMs = now))
    }

    @Test
    fun sessionDraftStorePersistsAcrossSimulatedProcessDeath() {
        val dispatcher = StandardTestDispatcher()
        var uiState = ChatUiState(conversationId = "session-a", conversationCwd = tempDir.absolutePath)
        val first = SessionDraftStore(
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
            attachmentStore = NoopAttachmentStore,
            normalizeImage = { _, _ -> null },
            state = { uiState },
            strings = { ConversationStrings.fallback() },
            updateState = { transform -> uiState = transform(uiState) },
            storageDir = tempDir,
        )
        first.rememberActiveSession("session-a")
        first.updateInput("unsent message before process kill")
        first.setQuote(42L, "quoted context")
        first.flushNow()

        // Recreate store on cold start (Process Death)
        var restoredState = ChatUiState()
        val cold = SessionDraftStore(
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
            attachmentStore = NoopAttachmentStore,
            normalizeImage = { _, _ -> null },
            state = { restoredState },
            strings = { ConversationStrings.fallback() },
            updateState = { transform -> restoredState = transform(restoredState) },
            storageDir = tempDir,
        )
        assertEquals("session-a", cold.persistedActiveSessionId())
        val restored = cold.restore("session-a")
        assertEquals("unsent message before process kill", restored?.input)
        assertEquals(QuotedMessage(42L, "quoted context"), restored?.quote)

        cold.clearDraft("session-a")
        cold.flushNow()

        val afterClear = SessionDraftStore(
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
            attachmentStore = NoopAttachmentStore,
            normalizeImage = { _, _ -> null },
            state = { restoredState },
            strings = { ConversationStrings.fallback() },
            updateState = { transform -> restoredState = transform(restoredState) },
            storageDir = tempDir,
        )
        assertNull(afterClear.restore("session-a"))
    }

    private fun sampleTimer(id: String, enabled: Boolean, nextRunAt: Long?): Timer = Timer(
        id = id,
        name = id,
        prompt = "ping",
        trigger = TimerTrigger.Cron("0 * * * *"),
        enabled = enabled,
        targetBotId = "home",
        nextRunAt = nextRunAt,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    private object NoopAttachmentStore : AttachmentStore {
        override suspend fun import(uri: android.net.Uri, root: File): AttachmentImport = AttachmentImport.Failed
        override fun file(ref: AttachmentRef, root: File): File = File(root, ref.path)
        override suspend fun materialize(ref: AttachmentRef, root: File): File? = file(ref, root)
        override suspend fun delete(ref: AttachmentRef, root: File): Boolean = false
        override suspend fun shareIntent(ref: AttachmentRef, root: File): android.content.Intent? = null
        override suspend fun resolve(raw: String, root: File): AttachmentRef? = null
        override fun available(): Boolean = false
    }
}
