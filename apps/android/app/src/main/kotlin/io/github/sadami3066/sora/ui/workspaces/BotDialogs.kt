package io.github.sadami3066.sora.ui.workspaces

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.ui.common.BotPresetAvatarGrid
import io.github.sadami3066.sora.ui.common.rememberHapticFeedback

internal const val MAX_WORKSPACE_NAME_LENGTH = 40
internal const val MAX_INTRO_LENGTH = 200

data class RemoteHostTarget(
    val deviceId: String,
    val deviceName: String,
    val platform: String = "",
)

@Composable
fun BotIntroDialog(
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    var intro by rememberSaveable(initial) { mutableStateOf(initial) }
    DdDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("bot_intro_dialog"),
        title = stringResource(R.string.bot_intro),
        content = {
            Column {
                DdTextField(
                    value = intro,
                    onValueChange = { value -> if (value.length <= MAX_INTRO_LENGTH) intro = value },
                    placeholder = stringResource(R.string.bot_intro_placeholder),
                    testTag = "bot_intro_dialog_input",
                )
            }
        },
        actions = {
            DdTextAction(
                text = stringResource(R.string.drawer_cancel),
                onClick = onDismiss,
                color = colors.inkSecondary,
            )
            DdTextAction(
                text = stringResource(R.string.workspace_name_confirm),
                onClick = { onConfirm(intro.trim()) },
                modifier = Modifier.testTag("bot_intro_confirm"),
            )
        },
    )
}

@Composable
fun BotAvatarSheet(
    hasCustomAvatar: Boolean,
    currentPresetId: String? = null,
    onSelectPreset: ((String) -> Unit)? = null,
    onChooseImage: () -> Unit,
    onUseDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    DdDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("bot_avatar_sheet"),
        title = stringResource(R.string.bot_avatar),
        content = {
            Column {
                if (onSelectPreset != null) {
                    BotPresetAvatarGrid(
                        selectedPresetId = currentPresetId,
                        onSelect = { presetId ->
                            onDismiss()
                            onSelectPreset(presetId)
                        },
                    )
                    Spacer(Modifier.height(14.dp))
                }
                DdListRow(
                    title = stringResource(R.string.bot_avatar_choose),
                    modifier = Modifier.testTag("bot_avatar_sheet_choose"),
                    onClick = {
                        onDismiss()
                        onChooseImage()
                    },
                    showChevron = true,
                )
                if (hasCustomAvatar) {
                    DdRowDivider()
                    DdListRow(
                        title = stringResource(R.string.bot_avatar_use_default),
                        modifier = Modifier.testTag("bot_avatar_sheet_default"),
                        onClick = {
                            onDismiss()
                            onUseDefault()
                        },
                        showChevron = true,
                    )
                }
            }
        },
        actions = {
            DdTextAction(
                text = stringResource(R.string.drawer_cancel),
                onClick = onDismiss,
                color = colors.inkSecondary,
            )
        },
    )
}

@Composable
fun WorkspaceNameDialog(
    initial: String,
    existingNames: List<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    var name by rememberSaveable(initial) { mutableStateOf(initial) }
    var submitted by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val error = workspaceNameError(name, existingNames, preset = initial.trim())
    val submit: () -> Unit = {
        submitted = true
        if (error == null) onConfirm(name.trim())
    }
    DdDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("workspace_name_dialog"),
        title = stringResource(R.string.workspace_rename_title),
        content = {
            WorkspaceNameField(
                value = name,
                onValueChange = { name = it },
                error = error,
                submitted = submitted,
                focusRequester = focusRequester,
                onDone = { submit() },
            )
        },
        actions = {
            DdTextAction(
                text = stringResource(R.string.drawer_cancel),
                onClick = onDismiss,
                color = colors.inkSecondary,
            )
            DdTextAction(
                text = stringResource(R.string.workspace_name_confirm),
                onClick = { submit() },
                modifier = Modifier.testTag("workspace_name_confirm"),
            )
        },
    )
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}

@Composable
internal fun WorkspaceNameField(
    value: String,
    onValueChange: (String) -> Unit,
    error: Int?,
    submitted: Boolean,
    focusRequester: FocusRequester,
    onDone: () -> Unit,
) {
    val colors = soraColors()
    Column {
        DdTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = stringResource(R.string.workspace_name_placeholder),
            focusRequester = focusRequester,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onDone = onDone,
            testTag = "workspace_name_input",
        )
        if (submitted && error != null) {
            Text(
                text = stringResource(error),
                modifier = Modifier
                    .padding(start = 2.dp, top = 10.dp)
                    .testTag("workspace_name_error"),
                style = DdType.bodySmall,
                color = colors.danger,
            )
        }
    }
}

internal fun workspaceNameError(name: String, existingNames: List<String>, preset: String? = null): Int? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> R.string.workspace_name_error_empty
        trimmed.length > MAX_WORKSPACE_NAME_LENGTH -> R.string.workspace_name_error_too_long
        existingNames.any { existing ->
            existing.equals(trimmed, ignoreCase = true) &&
                (preset == null || !existing.equals(preset, ignoreCase = true))
        } -> R.string.workspace_name_error_duplicate

        else -> null
    }
}

@Composable
fun DeleteWorkspaceDialog(
    name: String,
    isRemote: Boolean = false,
    submitting: Boolean = false,
    errorMessage: String? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    val haptic = rememberHapticFeedback()
    DdDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        modifier = Modifier.testTag("workspace_delete_dialog"),
        title = stringResource(R.string.workspace_delete_title),
        content = {
            Column {
                Text(
                    text = if (isRemote) {
                        stringResource(R.string.workspace_delete_remote_message, name)
                    } else {
                        stringResource(R.string.workspace_delete_message_empty, name)
                    },
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .testTag("workspace_delete_error"),
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
            }
        },
        actions = {
            DdTextAction(
                text = stringResource(R.string.drawer_cancel),
                onClick = onDismiss,
                enabled = !submitting,
                color = colors.inkSecondary,
            )
            if (submitting) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    DdSpinner(size = 16.dp)
                }
            } else {
                DdTextAction(
                    text = stringResource(R.string.workspace_delete_confirm),
                    onClick = {
                        haptic(HapticFeedbackType.Reject)
                        onConfirm()
                    },
                    modifier = Modifier.testTag("workspace_delete_confirm"),
                    color = colors.danger,
                )
            }
        },
    )
}

@Composable
fun ArchiveAndResetBotDialog(
    botName: String,
    submitting: Boolean = false,
    errorMessage: String? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    DdDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        modifier = Modifier.testTag("bot_archive_reset_dialog"),
        title = stringResource(R.string.super_chat_archive_title),
        content = {
            Column {
                Text(
                    text = stringResource(R.string.super_chat_archive_body),
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        modifier = Modifier.padding(top = 10.dp),
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
            }
        },
        actions = {
            DdTextAction(
                text = stringResource(R.string.drawer_cancel),
                onClick = onDismiss,
                enabled = !submitting,
                color = colors.inkSecondary,
            )
            if (submitting) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    DdSpinner(size = 16.dp)
                }
            } else {
                DdTextAction(
                    text = stringResource(R.string.super_chat_archive_confirm),
                    onClick = onConfirm,
                    modifier = Modifier.testTag("bot_archive_reset_confirm"),
                )
            }
        },
    )
}
