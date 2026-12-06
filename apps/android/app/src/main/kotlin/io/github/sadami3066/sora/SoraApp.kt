package io.github.sadami3066.sora

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.core.AppDependencies
import io.github.sadami3066.sora.data.SharePayload
import io.github.sadami3066.sora.data.UiPreferences
import io.github.sadami3066.sora.design.DdFontStyle
import io.github.sadami3066.sora.runtime.AgentRuntimeHost
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.ui.navigation.AppDestination
import io.github.sadami3066.sora.ui.shell.AppOnboardingGate
import io.github.sadami3066.sora.ui.shell.AppShell
import io.github.sadami3066.sora.ui.shell.ShellChatLifecycle
import io.github.sadami3066.sora.ui.shell.rememberShellChatViewModel
import io.github.sadami3066.sora.ui.shell.rememberShellConversationStrings

@Composable
internal fun SoraApp(
    graph: AppDependencies,
    openSessionId: String? = null,
    onOpenSessionConsumed: () -> Unit = {},
    pendingDeepDestination: AppDestination? = null,
    onDeepDestinationConsumed: () -> Unit = {},
    pendingShare: SharePayload? = null,
    onShareConsumed: () -> Unit = {},
    pendingPluginImportUri: String? = null,
    onPluginImportConsumed: () -> Unit = {},
    onActiveSessionChanged: (String?) -> Unit = {},
    onFontStyleChange: (DdFontStyle) -> Unit = {},
) {
    val chatUiStrings = rememberShellConversationStrings()
    val chatViewModel = rememberShellChatViewModel(graph, chatUiStrings)
    val state by chatViewModel.state.collectAsStateWithLifecycle()
    val authKinds by graph.credentials.authKinds.collectAsStateWithLifecycle(initialValue = emptyMap())
    val uiPreferences by graph.appPreferences.preferences.collectAsStateWithLifecycle(initialValue = UiPreferences())
    ShellChatLifecycle(chatViewModel)
    LaunchedEffect(state.conversationId, uiPreferences.isSoraActive) {
        val reported = if (uiPreferences.isSoraActive) {
            SuperRuntime.SUPER_THREAD_SESSION_ID
        } else {
            state.conversationId
        }
        onActiveSessionChanged(reported)
    }
    AppOnboardingGate(
        graph = graph,
        runtimeReady = state.ready,
        hasCredentials = authKinds.isNotEmpty(),
        hasSessions = state.messages.isNotEmpty() || state.workspaces.size > 1,
        onFontStyleChange = onFontStyleChange,
        onFinished = {
            chatViewModel.refreshWorkspaces()
            chatViewModel.selectBot(AgentRuntimeHost.HOME_ID)
        },
    ) {
        AppShell(
            graph = graph,
            chatViewModel = chatViewModel,
            state = state,
            openSessionId = openSessionId,
            onOpenSessionConsumed = onOpenSessionConsumed,
            pendingDeepDestination = pendingDeepDestination,
            onDeepDestinationConsumed = onDeepDestinationConsumed,
            pendingShare = pendingShare,
            onShareConsumed = onShareConsumed,
            pendingPluginImportUri = pendingPluginImportUri,
            onPluginImportConsumed = onPluginImportConsumed,
            onFontStyleChange = onFontStyleChange,
        )
    }
}
