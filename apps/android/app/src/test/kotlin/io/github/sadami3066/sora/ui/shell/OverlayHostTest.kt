package io.github.sadami3066.sora.ui.shell

import io.github.sadami3066.sora.data.AttachmentKind
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.runtime.JobSnapshot
import io.github.sadami3066.sora.runtime.JobStatus
import io.github.sadami3066.sora.runtime.SessionUsage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayHostTest {
    private val workspaceRename = ShellOverlay.WorkspaceRename("w1", "home", listOf("home"))
    private val workspaceDelete = ShellOverlay.WorkspaceDelete("w1", "home")
    private val botReset = ShellOverlay.BotReset("w1", "home")
    private val attachment = ShellOverlay.AttachmentPreview(
        AttachmentRef("a1", "a.png", "image/png", 1L, "a.png", AttachmentKind.IMAGE), File("a.png"),
    )
    private val usage = ShellOverlay.Usage(SessionUsage(1L, 2L, 3L, 4L, 5L, 6L, 0.0))
    private val jobs = ShellOverlay.Jobs(
        listOf(JobSnapshot("j1", "s1", "label", "cmd", JobStatus.RUNNING, 0L)), "j1", "out",
    )
    private val all = ShellOverlayState(
        workspaceRename = workspaceRename,
        workspaceDelete = workspaceDelete,
        botReset = botReset,
        attachmentPreview = attachment,
        usage = usage,
        jobs = jobs,
    )

    @Test
    fun emptyStateResolvesNoOverlay() {
        assertTrue(resolveOverlays(ShellOverlayState()).isEmpty())
        assertNull(resolveOverlay(ShellOverlayState()))
    }

    @Test
    fun allOverlaysResolveInCompositionOrder() {
        val expected = listOf(
            workspaceRename, workspaceDelete, botReset,
            attachment, usage, jobs,
        )
        assertEquals(expected, resolveOverlays(all))
    }

    @Test
    fun topmostOverlayIsLastResolved() {
        assertEquals(jobs, resolveOverlay(all))
        assertEquals(usage, resolveOverlay(all.copy(jobs = null)))
    }

    @Test
    fun singleOverlayResolvesAlone() {
        val onlyUsage = ShellOverlayState(usage = usage)
        assertEquals(listOf(usage), resolveOverlays(onlyUsage))
        assertEquals(usage, resolveOverlay(onlyUsage))
    }

    @Test
    fun lowerPriorityOverlaysStayRenderedUnderTopmost() {
        val state = ShellOverlayState(
            botReset = botReset,
            usage = usage,
        )
        assertEquals(
            listOf(botReset, usage),
            resolveOverlays(state),
        )
        assertEquals(usage, resolveOverlay(state))
    }
}
