package io.github.sadami3066.sora.ui.workspaces

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.ui.common.rememberHapticFeedback
import io.github.sadami3066.sora.data.AGENT_DOC_MAX_BYTES
import io.github.sadami3066.sora.data.AgentDocStore
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextArea
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import kotlinx.coroutines.launch

@Composable
fun AgentsDocSheet(
    workspace: RuntimeWorkspace,
    agentDocStore: AgentDocStore,
    onSaved: () -> Unit,
    onDismiss: () -> Unit,
) {
    AgentsDocSheet(
        cwd = workspace.cwd,
        agentDocStore = agentDocStore,
        onSaved = onSaved,
        onDismiss = onDismiss,
        noteRes = R.string.agents_doc_note,
    )
}

@Composable
fun AgentsDocSheet(
    cwd: String,
    agentDocStore: AgentDocStore,
    onSaved: () -> Unit,
    onDismiss: () -> Unit,
    @StringRes noteRes: Int = R.string.agents_doc_note,
) {
    val colors = soraColors()
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var hasDoc by remember { mutableStateOf(false) }
    var fileName by remember { mutableStateOf("") }
    var initial by remember { mutableStateOf("") }
    var draft by rememberSaveable(cwd) { mutableStateOf("") }
    var draftRestored by rememberSaveable(cwd) { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val defaultFileName = stringResource(R.string.agents_doc_default_file)

    LaunchedEffect(cwd) {
        val doc = agentDocStore.read(cwd)
        hasDoc = doc != null
        fileName = doc?.fileName ?: defaultFileName
        initial = doc?.content.orEmpty()
        if (!draftRestored) {
            draft = initial
            draftRestored = true
        }
        loading = false
    }

    val bytes = remember(draft) { draft.toByteArray(Charsets.UTF_8).size }
    val tooLarge = bytes > AGENT_DOC_MAX_BYTES
    val dirty = !loading && draft != initial

    val close: () -> Unit = {
        if (dirty) {
            confirmDiscard = true
        } else {
            onDismiss()
        }
    }

    val cancelDiscard: () -> Unit = {
        confirmDiscard = false
    }

    val save: () -> Unit = {
        if (!saving) {
            if (tooLarge) {
                errorRes = R.string.agents_doc_too_large
            } else {
                saving = true
                errorRes = null
                scope.launch {
                    val ok = agentDocStore.save(cwd, draft)
                    saving = false
                    if (ok) {
                        onSaved()
                        onDismiss()
                    } else {
                        errorRes = R.string.agents_doc_save_failed
                    }
                }
            }
        }
    }

    val delete: () -> Unit = {
        if (!saving) {
            saving = true
            errorRes = null
            scope.launch {
                val ok = agentDocStore.delete(cwd)
                saving = false
                if (ok) {
                    onSaved()
                    onDismiss()
                } else {
                    errorRes = R.string.agents_doc_save_failed
                }
            }
        }
    }

    DdSubPageHost(
        title = stringResource(R.string.agents_doc_title),
        subtitle = if (!loading) fileName else null,
        onDismiss = close,
        modifier = Modifier.testTag("agents_doc_sheet"),
        backContentDescription = stringResource(R.string.workspace_settings_back),
        bottomBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasDoc) {
                    DdTextAction(
                        text = stringResource(R.string.agents_doc_delete),
                        onClick = { confirmDelete = true },
                        color = colors.danger,
                        modifier = Modifier.testTag("agents_doc_delete"),
                    )
                }
                Spacer(Modifier.weight(1f))
                DdPrimaryButton(
                    text = stringResource(R.string.agents_doc_save),
                    onClick = save,
                    modifier = Modifier.width(148.dp).testTag("agents_doc_save"),
                    enabled = !loading && !saving && !tooLarge,
                )
            }
        },
    ) {
        if (loading) {
            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                DdSpinner(size = 22.dp, strokeWidth = 2.dp)
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
            ) {
                DdTextArea(
                    value = draft,
                    onValueChange = {
                        draft = it
                        errorRes = null
                    },
                    placeholder = stringResource(R.string.agents_doc_placeholder),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    minHeight = 140.dp,
                    maxHeight = 2000.dp,
                    testTag = "agents_doc_editor",
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(noteRes),
                        modifier = Modifier.weight(1f),
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                    )
                    Spacer(Modifier.width(DdSpacing.Sm))
                    Text(
                        text = stringResource(R.string.agents_doc_counter, draft.length),
                        style = DdType.numeric,
                        color = if (tooLarge) colors.danger else colors.inkTertiary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (tooLarge) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.agents_doc_too_large),
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
                errorRes?.let { res ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(res),
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (confirmDiscard) {
        DdDialog(
            onDismissRequest = cancelDiscard,
            modifier = Modifier.testTag("agents_doc_discard_dialog"),
            title = stringResource(R.string.agents_doc_discard_title),
            content = {
                Text(
                    text = stringResource(R.string.agents_doc_discard_message),
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.agents_doc_cancel),
                    onClick = cancelDiscard,
                    color = colors.inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.agents_doc_discard_confirm),
                    onClick = {
                        confirmDiscard = false
                        onDismiss()
                    },
                    color = colors.danger,
                    modifier = Modifier.testTag("agents_doc_discard_confirm"),
                )
            },
        )
    }

    val haptic = rememberHapticFeedback()
    if (confirmDelete) {
        DdDialog(
            onDismissRequest = { confirmDelete = false },
            modifier = Modifier.testTag("agents_doc_delete_dialog"),
            title = stringResource(R.string.agents_doc_delete_title),
            content = {
                Text(
                    text = stringResource(R.string.agents_doc_delete_message),
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.agents_doc_cancel),
                    onClick = { confirmDelete = false },
                    color = colors.inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.agents_doc_delete_confirm),
                    onClick = {
                        haptic(HapticFeedbackType.Reject)
                        confirmDelete = false
                        delete()
                    },
                    color = colors.danger,
                    modifier = Modifier.testTag("agents_doc_delete_confirm"),
                )
            },
        )
    }
}

@Composable
fun RemoteAgentsDocSheet(
    botName: String,
    deviceName: String,
    loadContent: suspend () -> Result<String>,
    saveContent: suspend (String) -> Result<String>,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    val scope = rememberCoroutineScope()
    var loadEpoch by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var initial by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val loadFailedFallback = stringResource(R.string.agents_doc_load_failed)
    val saveFailedFallback = stringResource(R.string.agents_doc_save_failed)

    LaunchedEffect(botName, deviceName, loadEpoch) {
        loading = true
        loadError = null
        saveError = null
        loadContent().fold(
            onSuccess = { content ->
                initial = content
                draft = content
                loading = false
            },
            onFailure = { error ->
                loadError = error.message?.takeIf { it.isNotBlank() } ?: loadFailedFallback
                loading = false
            },
        )
    }

    val bytes = remember(draft) { draft.toByteArray(Charsets.UTF_8).size }
    val tooLarge = bytes > AGENT_DOC_MAX_BYTES
    val dirty = !loading && loadError == null && draft != initial

    val close: () -> Unit = {
        if (dirty) {
            confirmDiscard = true
        } else {
            onDismiss()
        }
    }

    val cancelDiscard: () -> Unit = {
        confirmDiscard = false
    }

    val save: () -> Unit = {
        if (!loading && loadError == null && !saving && !tooLarge) {
            saving = true
            saveError = null
            scope.launch {
                saveContent(draft).fold(
                    onSuccess = {
                        saving = false
                        onDismiss()
                    },
                    onFailure = { error ->
                        saving = false
                        saveError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                    },
                )
            }
        }
    }

    DdSubPageHost(
        title = stringResource(R.string.agents_doc_title),
        subtitle = "$deviceName · $botName",
        onDismiss = close,
        modifier = Modifier.testTag("remote_agents_doc_sheet"),
        backContentDescription = stringResource(R.string.workspace_settings_back),
        bottomBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                DdPrimaryButton(
                    text = stringResource(R.string.agents_doc_save),
                    onClick = save,
                    modifier = Modifier.width(148.dp).testTag("remote_agents_doc_save"),
                    enabled = !loading && loadError == null && !saving && !tooLarge,
                )
            }
        },
    ) {
        if (loading) {
            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                DdSpinner(size = 22.dp, strokeWidth = 2.dp)
            }
        } else if (loadError != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = loadError.orEmpty(),
                    style = DdType.bodySmall,
                    color = colors.danger,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                DdTextAction(
                    text = stringResource(R.string.drawer_remote_retry),
                    onClick = { loadEpoch += 1 },
                )
                Spacer(Modifier.weight(1f))
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
            ) {
                DdTextArea(
                    value = draft,
                    onValueChange = {
                        draft = it
                        saveError = null
                    },
                    placeholder = stringResource(R.string.agents_doc_placeholder),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    minHeight = 140.dp,
                    maxHeight = 2000.dp,
                    testTag = "remote_agents_doc_editor",
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.agents_doc_note),
                        modifier = Modifier.weight(1f),
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                    )
                    Spacer(Modifier.width(DdSpacing.Sm))
                    Text(
                        text = stringResource(R.string.agents_doc_counter, draft.length),
                        style = DdType.numeric,
                        color = if (tooLarge) colors.danger else colors.inkTertiary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (tooLarge) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.agents_doc_too_large),
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
                saveError?.let { msg ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = msg,
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (confirmDiscard) {
        DdDialog(
            onDismissRequest = cancelDiscard,
            modifier = Modifier.testTag("agents_doc_discard_dialog"),
            title = stringResource(R.string.agents_doc_discard_title),
            content = {
                Text(
                    text = stringResource(R.string.agents_doc_discard_message),
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.agents_doc_cancel),
                    onClick = cancelDiscard,
                    color = colors.inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.agents_doc_discard_confirm),
                    onClick = {
                        confirmDiscard = false
                        onDismiss()
                    },
                    color = colors.danger,
                    modifier = Modifier.testTag("agents_doc_discard_confirm"),
                )
            },
        )
    }
}
