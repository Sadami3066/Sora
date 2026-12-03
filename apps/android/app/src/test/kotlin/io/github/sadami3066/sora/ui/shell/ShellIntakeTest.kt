package io.github.sadami3066.sora.ui.shell

import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.ui.navigation.AppDestination
import org.junit.Assert.assertEquals
import org.junit.Test

class ShellIntakeTest {
    private fun bot(id: String) = RuntimeWorkspace(id, id, "/bots/$id")

    private fun chat(
        ready: Boolean = true,
        historyLoaded: Boolean = true,
        sending: Boolean = false,
        conversationId: String? = "bot:home",
        cwd: String = "/bots/home",
        workspaces: List<RuntimeWorkspace> = emptyList(),
        isSoraActive: Boolean = false,
        superReady: Boolean = false,
    ) = ShellIntakeChatState(
        ready = ready,
        historyLoaded = historyLoaded,
        sending = sending,
        switchingConversation = false,
        conversationId = conversationId,
        conversationCwd = cwd,
        workspaces = workspaces,
        isSoraActive = isSoraActive,
        superReady = superReady,
    )

    @Test
    fun sessionIdleWithoutRequest() {
        assertEquals(SessionIntake.Idle, resolveSessionIntake(null, chat()))
        assertEquals(SessionIntake.WaitingForReady, resolveSessionIntake("bot:b9", chat(ready = false)))
    }

    @Test
    fun superThreadOpensImmediatelyWithoutReady() {
        assertEquals(
            SessionIntake.Open(SuperRuntime.SUPER_THREAD_SESSION_ID),
            resolveSessionIntake(SuperRuntime.SUPER_THREAD_SESSION_ID, chat(ready = false)),
        )
    }

    @Test
    fun sessionOpensWhenBotListed() {
        assertEquals(
            SessionIntake.Open("bot:b9"),
            resolveSessionIntake("bot:b9", chat(workspaces = listOf(bot("b9")))),
        )
        assertEquals(
            SessionIntake.Open("b9"),
            resolveSessionIntake("b9", chat(workspaces = listOf(bot("b9")))),
        )
    }

    @Test
    fun sessionLookupFailsWhenMissing() {
        assertEquals(SessionIntake.LookupFailed("bot:b9"), resolveSessionIntake("bot:b9", chat()))
    }

    @Test
    fun shareIdleWithoutPayload() {
        assertEquals(ShareIntake.Idle, resolveShareIntake(hasPayload = false, chat = chat()))
        assertEquals(ShareIntake.WaitingForReady, resolveShareIntake(true, chat(ready = false)))
        assertEquals(
            ShareIntake.WaitingForReady,
            resolveShareIntake(true, chat(isSoraActive = true, superReady = false)),
        )
        assertEquals(
            ShareIntake.Ready,
            resolveShareIntake(true, chat(isSoraActive = true, superReady = true)),
        )
    }

    @Test
    fun shareWaitsForSessionUntilConversationAppears() {
        assertEquals(ShareIntake.WaitingForSession, resolveShareIntake(true, chat(conversationId = null)))
    }

    @Test
    fun shareWaitsWhileChatBusy() {
        assertEquals(ShareIntake.WaitingForChat, resolveShareIntake(true, chat(sending = true)))
        assertEquals(ShareIntake.WaitingForChat, resolveShareIntake(true, chat(historyLoaded = false)))
        assertEquals(ShareIntake.WaitingForChat, resolveShareIntake(true, chat(cwd = "")))
    }

    @Test
    fun shareReadyWhenChatIdleAndTimeoutIsClamped() {
        assertEquals(ShareIntake.Ready, resolveShareIntake(hasPayload = true, chat = chat()))
        assertEquals(0L, shareWaitRemainingMs(1_000L, 10_000L, 8_000L))
        assertEquals(3_000L, shareWaitRemainingMs(1_000L, 6_000L, 8_000L))
    }

    @Test
    fun deepLinkWaitsUntilReadyThenApplies() {
        assertEquals(DeepLinkIntake.Idle, resolveDeepLinkIntake(null, ready = true))
        assertEquals(DeepLinkIntake.WaitingForReady, resolveDeepLinkIntake(AppDestination.Skills, ready = false))
        assertEquals(
            DeepLinkIntake.Apply(AppDestination.PluginPage("p1", "home")),
            resolveDeepLinkIntake(AppDestination.PluginPage("p1", "home"), ready = true),
        )
    }
}
