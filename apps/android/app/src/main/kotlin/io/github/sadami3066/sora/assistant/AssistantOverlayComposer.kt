package io.github.sadami3066.sora.assistant

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.AppLanguage
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.ui.common.ComposerVoice
import io.github.sadami3066.sora.ui.common.chat.ChatComposer
import io.github.sadami3066.sora.ui.common.chat.ChatComposerActions
import io.github.sadami3066.sora.ui.common.chat.ChatComposerState
import io.github.sadami3066.sora.ui.common.remoteChatControls

@Composable
internal fun AssistantOverlayComposer(
    state: AssistantOverlayState,
    config: AssistantOverlayConfig,
    value: String,
    onValueChange: (String) -> Unit,
    voice: ComposerVoice,
    onSubmit: (Boolean) -> Unit,
    actions: AssistantOverlayActions,
    glow: OverlayGlow,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    groupUi: OverlayGroupUiState? = null,
    topSlot: (@Composable () -> Unit)? = null,
    onCursorChange: ((Int) -> Unit)? = null,
) {
    var modelsOpen by remember(state.sessionId) { mutableStateOf(false) }
    val remoteControls = remember(state.workspaces, state.workspaceId) {
        remoteChatControls(state.workspaces, state.workspaceId)
    }
    val isGroupMode = groupUi != null
    val inputEnabled = if (isGroupMode) groupUi!!.canSend else remoteControls.inputEnabled
    val modelControlsVisible = !isGroupMode && remoteControls.modelControlsVisible
    val blockedReason = when {
        isGroupMode -> null
        inputEnabled -> null
        else -> stringResource(R.string.assistant_remote_offline)
    }
    val composerState = if (groupUi != null) {
        ChatComposerState(
            value = value,
            ready = groupUi.canSend && !groupUi.sending,
            sending = groupUi.activeReplyCount > 0,
            configured = true,
            modelLabel = "",
            modelId = "",
            models = emptyList(),
            providerId = "",
            providers = emptyList(),
            thinkingLevel = ThinkingLevel.OFF,
            thinkingLevels = emptyList(),
            quote = null,
            attachments = groupUi.pendingAttachments,
            attachmentRoot = groupUi.attachmentRoot,
            queuedInputs = emptyList(),
            importingAttachment = groupUi.importingCount > 0,
            modelsOpen = false,
            inputEnabled = groupUi.canSend,
            modelControlsVisible = false,
            manageProvidersVisible = false,
            blockedReason = blockedReason,
            placeholderOverride = if (groupUi.group.memberBotRefs.isEmpty()) {
                stringResource(R.string.group_empty_members)
            } else {
                stringResource(R.string.group_composer_placeholder)
            },
            sendWhileRunningQueueDefault = true,
            slashHighlightEnabled = false,
        )
    } else {
        ChatComposerState(
            value = value,
            ready = state.sessionId != null && state.conversation.loaded,
            sending = state.conversation.sending,
            configured = !modelControlsVisible || state.modelConfigured,
            modelLabel = state.modelLabel,
            modelId = state.modelId,
            models = state.models,
            providerId = state.providerId,
            providers = state.providers,
            thinkingLevel = state.thinkingLevel,
            thinkingLevels = state.thinkingLevels,
            quote = null,
            attachments = state.attachments,
            attachmentRoot = config.attachmentRoot,
            queuedInputs = state.conversation.queuedInputs,
            importingAttachment = state.importingAttachment,
            modelsOpen = modelsOpen,
            inputEnabled = inputEnabled,
            modelControlsVisible = modelControlsVisible,
            manageProvidersVisible = modelControlsVisible,
            blockedReason = blockedReason,
            placeholderOverride = stringResource(R.string.assistant_overlay_input_hint),
        )
    }
    val composerActions = ChatComposerActions(
        onValueChange = onValueChange,
        onSend = { onSubmit(false) },
        onSendFollowUp = { onSubmit(true) },
        onStop = {
            if (groupUi != null) groupUi.onStopGroup() else actions.onStop()
        },
        onModelChange = { modelId ->
            modelsOpen = false
            actions.onSelectModel(modelId)
        },
        onProviderChange = { providerId ->
            actions.onSelectProvider(providerId)
        },
        onThinkingLevelChange = { level ->
            modelsOpen = false
            actions.onSelectThinking(level)
        },
        onClearQuote = {},
        onPickAttachment = actions.onPickAttachment,
        onRemoveAttachment = { id ->
            if (groupUi != null) groupUi.onRemoveGroupAttachment(id) else actions.onRemoveAttachment(id)
        },
        onOpenAttachment = { ref ->
            if (groupUi != null) groupUi.onOpenGroupPendingAttachment(ref) else actions.onOpenPreview(ref)
        },
        onManageProviders = actions.onManageProviders,
        onRemoveQueued = actions.onRemoveQueued,
        onSendQueued = actions.onSendQueued,
        onModelsOpenChange = { modelsOpen = it },
        onOpenPluginPage = actions.onOpenPluginPage,
        onCursorChange = onCursorChange,
    )

    Column(
        modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(vertical = 4.dp),
    ) {
        ChatComposer(
            state = composerState,
            actions = composerActions,
            voiceLanguage = config.language,
            modifier = Modifier.fillMaxWidth(),
            topSlot = topSlot,
            externalFocusRequester = focusRequester,
            externalVoice = voice,
            outerPadding = PaddingValues(0.dp),
            cardContainer = { _, _, _, content ->
                OverlayComposerCard(
                    glow = glow,
                    modifier = Modifier.fillMaxWidth(),
                    content = content,
                )
            },
        )
    }
}
