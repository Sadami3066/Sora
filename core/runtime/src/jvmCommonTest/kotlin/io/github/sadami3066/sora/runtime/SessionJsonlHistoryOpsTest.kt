package io.github.sadami3066.sora.runtime

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionJsonlHistoryOpsTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("session-jsonl-ops").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun sampleLines(sessionId: String = "orig-1"): List<String> = listOf(
        """{"type":"session","version":3,"id":"$sessionId","timestamp":"2026-01-01T00:00:00Z","cwd":"/tmp/ws"}""",
        """{"type":"message","message":{"role":"user","content":"first question"}}""",
        """{"type":"message","message":{"role":"assistant","content":"first answer"}}""",
        """{"type":"message","message":{"role":"user","content":"second question"}}""",
        """{"type":"message","message":{"role":"assistant","content":"second answer"}}""",
    )

    @Test
    fun hasUserTurnChecksBounds() {
        val file = File(tempDir, "s1.jsonl").apply {
            writeText(sampleLines().joinToString("\n") + "\n")
        }
        assertTrue(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, 0))
        assertTrue(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, 1))
        assertFalse(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, 2))
        assertFalse(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, -1))
    }

    @Test
    fun truncateBeforeSecondUserTurnKeepsFirstRoundAndCreatesBackup() {
        val file = File(tempDir, "s2.jsonl").apply {
            writeText(sampleLines().joinToString("\n") + "\n")
        }
        assertTrue(SessionJsonlHistoryOps.truncateBeforeUserTurn(file, 1))
        val remaining = file.readLines().filter { it.isNotBlank() }
        assertEquals(3, remaining.size)
        assertTrue(remaining[1].contains("first question"))
        assertTrue(remaining[2].contains("first answer"))
        val bak = File(tempDir, "s2.jsonl.pre-rewind.bak")
        assertTrue(bak.isFile)
        assertEquals(5, bak.readLines().filter { it.isNotBlank() }.size)
    }

    @Test
    fun truncateBeforeFirstUserTurnKeepsSessionHeader() {
        val file = File(tempDir, "s3.jsonl").apply {
            writeText(sampleLines().joinToString("\n") + "\n")
        }
        assertTrue(SessionJsonlHistoryOps.truncateBeforeUserTurn(file, 0))
        val remaining = file.readLines().filter { it.isNotBlank() }
        assertEquals(1, remaining.size)
        assertTrue(remaining.single().contains("\"type\":\"session\""))
    }

    @Test
    fun truncateRejectsOutOfBoundsTurn() {
        val file = File(tempDir, "s4.jsonl").apply {
            writeText(sampleLines().joinToString("\n") + "\n")
        }
        assertFalse(SessionJsonlHistoryOps.truncateBeforeUserTurn(file, 5))
        assertEquals(5, file.readLines().filter { it.isNotBlank() }.size)
    }

    @Test
    fun summarizeArchiveFileCountsMessagesAndStripsFromSoraPrefix() {
        val file = File(tempDir, "archive-1.jsonl").apply {
            writeText(
                listOf(
                    """{"type":"session","version":3,"id":"s-arch","timestamp":"2026-01-01T00:00:00Z","cwd":"/tmp/ws"}""",
                    """{"type":"message","id":"u-bot-upd","message":{"role":"user","content":"  [Bot update] done"}}""",
                    """{"type":"message","id":"u-0","message":{"role":"user","content":"[From Sora]\nDeploy service"}}""",
                    """{"type":"message","id":"a-0","message":{"role":"assistant","content":"Deployed."}}""",
                ).joinToString("\n") + "\n",
            )
        }
        val digest = SessionJsonlHistoryOps.summarizeArchiveFile(file)
        assertEquals(2, digest.messageCount)
        assertEquals("Deploy service", digest.preview)
    }

    @Test
    fun skipsBotUpdatesOmittedEntriesAndEmptyTextWhileCountingImageOnlyUsers() {
        val lines = listOf(
            """{"type":"session","version":3,"id":"s-align","timestamp":"2026-01-01T00:00:00Z","cwd":"/tmp/ws"}""",
            """{"type":"message","id":"u-omitted","message":{"role":"user","content":"deleted prompt"}}""",
            """{"type":"message","id":"u-0","message":{"role":"user","content":[{"type":"image","data":"YWJj","mimeType":"image/png"}]}}""",
            """{"type":"message","id":"a-0","message":{"role":"assistant","content":"saw image"}}""",
            """{"type":"message","id":"u-bot","message":{"role":"user","content":"  [Bot update] done"}}""",
            """{"type":"message","id":"u-empty","message":{"role":"user","content":"   "}}""",
            """{"type":"message","id":"u-1","message":{"role":"user","content":"real second prompt"}}""",
            """{"type":"context_edit","id":"ce-1","targetId":"u-omitted","replacement":null}""",
        )
        val file = File(tempDir, "align.jsonl").apply {
            writeText(lines.joinToString("\n") + "\n")
        }
        assertTrue(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, 0))
        assertTrue(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, 1))
        assertFalse(SessionJsonlHistoryOps.hasUserTurnAtIndex(file, 2))

        assertTrue(SessionJsonlHistoryOps.truncateBeforeUserTurn(file, 1))
        val remaining = file.readLines().filter { it.isNotBlank() }
        assertTrue(remaining.any { it.contains("u-0") })
        assertTrue(remaining.any { it.contains("a-0") })
        assertFalse(remaining.any { it.contains("real second prompt") })
    }

    @Test
    fun readLastMessagePreviewReadsTailInO1AndSkipsInternalEntries() {
        val emptyFile = File(tempDir, "empty.jsonl").apply { writeText("") }
        assertEquals(null, SessionJsonlHistoryOps.readLastMessagePreview(emptyFile))
        assertEquals(null, SessionJsonlHistoryOps.readLastMessagePreview(File(tempDir, "missing.jsonl")))

        val longFiller = "x".repeat(400)
        val bigFile = File(tempDir, "large.jsonl").apply {
            bufferedWriter().use { w ->
                w.write("""{"type":"session","version":3,"id":"s-big","timestamp":"2026-01-01T00:00:00Z","cwd":"/tmp/ws"}""")
                w.newLine()
                repeat(120) { i ->
                    w.write("""{"type":"message","id":"m-$i","timestamp":"2026-01-01T00:00:01Z","message":{"role":"user","content":"old $i $longFiller"}}""")
                    w.newLine()
                }
                w.write("""{"type":"message","id":"u-last","timestamp":"2026-01-02T01:02:03Z","message":{"role":"user","content":"[From Sora]\nLatest   ${"very-long-word-".repeat(12)}"}}""")
                w.newLine()
                w.write("""{"type":"message","id":"a-think","timestamp":"2026-01-02T01:02:04Z","message":{"role":"assistant","content":[{"type":"thinking","thinking":"internal thought"}]}}""")
                w.newLine()
                w.write("""{"type":"message","id":"u-upd","timestamp":"2026-01-02T01:02:05Z","message":{"role":"user","content":"[Bot update] ok"}}""")
                w.newLine()
            }
        }
        val preview = SessionJsonlHistoryOps.readLastMessagePreview(bigFile)!!
        assertTrue(preview.text.startsWith("Latest "))
        assertTrue(preview.text.endsWith("…"))
        assertTrue(preview.text.length <= SessionJsonlHistoryOps.MAX_PREVIEW_CHARS)
        assertTrue(preview.timestamp > 0L)
    }

    @Test
    fun stripsGroupDispatchPrefixWithOrWithoutGroupName() {
        assertEquals("Build app", SessionJsonlHistoryOps.stripDispatchPrefix("[Group Message]\nBuild app"))
        assertEquals("Build app", SessionJsonlHistoryOps.stripDispatchPrefix("[Group Message] (Core)\nBuild app"))
        assertEquals("Direct hello", SessionJsonlHistoryOps.stripDispatchPrefix("Direct hello"))
    }
}
