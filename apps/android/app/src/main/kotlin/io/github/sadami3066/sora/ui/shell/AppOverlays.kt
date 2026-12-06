package io.github.sadami3066.sora.ui.shell

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.core.AppDependencies
import io.github.sadami3066.sora.data.AttachmentExport
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.BotAvatarStore
import io.github.sadami3066.sora.data.COMPACTION_TRIGGER_DEFAULT
import io.github.sadami3066.sora.data.exportShareIntent
import io.github.sadami3066.sora.plugin.host.services.PluginPageRequest
import io.github.sadami3066.sora.remote.RemoteAdminResult
import io.github.sadami3066.sora.runtime.JobSnapshot
import io.github.sadami3066.sora.runtime.JobStatus
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.chat.ChatViewModel
import io.github.sadami3066.sora.ui.common.chat.AttachmentSource
import io.github.sadami3066.sora.ui.common.chat.AttachmentSourceSheet
import io.github.sadami3066.sora.ui.common.chat.CameraCaptureSheet
import io.github.sadami3066.sora.ui.common.chat.ChatUiState
import io.github.sadami3066.sora.ui.common.chat.rememberAttachmentPickers
import io.github.sadami3066.sora.ui.common.shareChooser
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AppOverlaysState {
    var attachmentSheetOpen by mutableStateOf(false)
    var cameraSheetOpen by mutableStateOf(false)
    var pluginPage by mutableStateOf<PluginPageRequest?>(null)
    var previewAttachment by mutableStateOf<AttachmentRef?>(null)
    var previewRoot by mutableStateOf<File?>(null)
    var usageSheetOpen by mutableStateOf(false)
    var jobsSheetOpen by mutableStateOf(false)
    var selectedJobId by mutableStateOf<String?>(null)
    var jobOutput by mutableStateOf<String?>(null)
    var workspaceRenameId by mutableStateOf<String?>(null)
    var workspaceDeleteTarget by mutableStateOf<RuntimeWorkspace?>(null)
    var botResetTarget by mutableStateOf<RuntimeWorkspace?>(null)
    var remoteOpSubmitting by mutableStateOf(false)
    var remoteOpError by mutableStateOf<String?>(null)

    val anyModalOpen: Boolean
        get() = attachmentSheetOpen ||
            cameraSheetOpen ||
            pluginPage != null ||
            previewAttachment != null ||
            usageSheetOpen ||
            jobsSheetOpen ||
            workspaceRenameId != null ||
            workspaceDeleteTarget != null ||
            botResetTarget != null

    companion object {
        val Saver: Saver<AppOverlaysState, Any> = listSaver(
            save = {
                listOf(
                    it.attachmentSheetOpen,
                    it.cameraSheetOpen,
                    it.workspaceRenameId ?: "",
                    it.usageSheetOpen,
                )
            },
            restore = { saved ->
                AppOverlaysState().apply {
                    attachmentSheetOpen = saved[0] as Boolean
                    cameraSheetOpen = saved[1] as Boolean
                    workspaceRenameId = (saved[2] as String).ifBlank { null }
                    usageSheetOpen = saved[3] as Boolean
                }
            },
        )
    }
}

@Composable
internal fun AppOverlays(
    graph: AppDependencies,
    chatViewModel: ChatViewModel,
    state: ChatUiState,
    activeJobs: List<JobSnapshot>,
    attachmentRoot: File,
    drawer: ShellDrawerState,
    drawerActions: ShellDrawerActions,
    overlays: AppOverlaysState,
    drawerController: ShellDrawerController? = null,
    compactionTriggerPercent: Int = COMPACTION_TRIGGER_DEFAULT,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareChooserTitle = stringResource(R.string.assistant_attach_share)
    val exportDonePathFormat = stringResource(R.string.files_export_done_path)
    val remoteOfflineText = stringResource(R.string.drawer_remote_device_offline)
    val remoteUpgradeText = stringResource(R.string.drawer_remote_peer_upgrade)
    val remoteTimeoutText = stringResource(R.string.drawer_remote_timeout)
    val remoteActionFailedText = stringResource(R.string.drawer_remote_action_failed)
    fun localizeAdminError(code: String, fallback: String): String = when (code) {
        "not_connected", "disconnected", "device_offline" -> remoteOfflineText
        "capability_unavailable" -> remoteUpgradeText
        "timeout" -> remoteTimeoutText
        else -> fallback.ifBlank { remoteActionFailedText }
    }
    val attachmentPickers = rememberAttachmentPickers { uri -> chatViewModel.attach(uri) }
    val botAvatarStore = remember { BotAvatarStore(context) }
    LaunchedEffect(state.workspaces, state.ready) {
        if (!state.ready || state.workspaces.isEmpty()) return@LaunchedEffect
        val avatars = state.workspaces.mapNotNull { it.avatar }
        withContext(Dispatchers.IO) { botAvatarStore.cleanup(avatars) }
    }
    LaunchedEffect(overlays.jobsSheetOpen, overlays.selectedJobId) {
        val id = overlays.selectedJobId
        if (!overlays.jobsSheetOpen || id == null) return@LaunchedEffect
        while (true) {
            val job = graph.jobRegistry.jobs.value.firstOrNull { it.id == id } ?: break
            overlays.jobOutput = runCatching { graph.jobRegistry.read(id).output }.getOrNull()
            if (job.status != JobStatus.RUNNING) break
            delay(800)
        }
    }
    OverlayHost(
        overlays = ShellOverlayState(
            pluginPage = overlays.pluginPage,
            workspaceRename = overlays.workspaceRenameId
                ?.let { id -> state.workspaces.firstOrNull { it.id == id } }
                ?.let { target ->
                    ShellOverlay.WorkspaceRename(
                        target.id,
                        target.name,
                        state.workspaces.filterNot { it.id == target.id }.map { it.name },
                    )
                },
            workspaceDelete = overlays.workspaceDeleteTarget?.let {
                ShellOverlay.WorkspaceDelete(
                    workspaceId = it.id,
                    name = it.name,
                    isRemote = it.remote != null,
                    submitting = overlays.remoteOpSubmitting,
                    errorMessage = overlays.remoteOpError,
                )
            },
            botReset = overlays.botResetTarget?.let {
                ShellOverlay.BotReset(
                    botId = it.id,
                    botName = it.name,
                    isRemote = it.remote != null,
                    submitting = overlays.remoteOpSubmitting,
                    errorMessage = overlays.remoteOpError,
                )
            },
            attachmentPreview = overlays.previewAttachment?.let {
                ShellOverlay.AttachmentPreview(it, graph.attachmentStore.file(it, overlays.previewRoot ?: attachmentRoot))
            },
            usage = state.usage?.takeIf { overlays.usageSheetOpen }?.let { usage ->
                val activeWorkspace = state.workspaces.firstOrNull { ws -> ws.id == state.currentWorkspaceId }
                val canCompact = state.ready &&
                    state.historyLoaded &&
                    state.conversationId != null &&
                    !state.sending &&
                    !state.switchingConversation &&
                    !state.compacting &&
                    state.viewingArchive == null &&
                    state.messages.isNotEmpty() &&
                    activeWorkspace?.remote?.online != false
                ShellOverlay.Usage(
                    usage = usage,
                    canCompact = canCompact,
                    compactionTriggerPercent = compactionTriggerPercent,
                )
            },
            jobs = ShellOverlay.Jobs(activeJobs, overlays.selectedJobId, overlays.jobOutput).takeIf { overlays.jobsSheetOpen },
        ),
        overlayActions = ShellOverlayActions(
            onDismissPluginPage = { overlays.pluginPage = null },
            onConfirmWorkspaceRename = { name ->
                val id = overlays.workspaceRenameId
                overlays.workspaceRenameId = null
                id?.let { chatViewModel.renameWorkspace(it, name) }
            },
            onDismissWorkspaceRename = { overlays.workspaceRenameId = null },
            onConfirmWorkspaceDelete = {
                val target = overlays.workspaceDeleteTarget
                val remote = target?.remote
                if (target != null && remote != null) {
                    overlays.remoteOpSubmitting = true
                    overlays.remoteOpError = null
                    scope.launch {
                        when (val res = graph.remoteBotAdminClient.deleteBot(remote.deviceId, remote.botId)) {
                            is RemoteAdminResult.Ok -> {
                                runCatching {
                                    graph.groupCoordinator?.removeBotReferences("bot:${remote.deviceId}:${remote.botId}")
                                }
                                graph.relayLive.pruneRemoteBot(remote.deviceId, remote.botId)
                                overlays.remoteOpSubmitting = false
                                overlays.remoteOpError = null
                                overlays.workspaceDeleteTarget = null
                                chatViewModel.onRemoteBotDeleted(target.id)
                            }
                            is RemoteAdminResult.Error -> {
                                overlays.remoteOpSubmitting = false
                                overlays.remoteOpError = localizeAdminError(res.code, res.message)
                            }
                        }
                    }
                } else {
                    overlays.workspaceDeleteTarget = null
                    target?.let { workspace ->
                        chatViewModel.deleteWorkspace(workspace.id) {
                            val avatarPath = workspace.avatar
                            if (avatarPath != null &&
                                chatViewModel.state.value.workspaces.none { it.id != workspace.id && it.avatar == avatarPath }
                            ) {
                                scope.launch(Dispatchers.IO) { botAvatarStore.delete(avatarPath) }
                            }
                        }
                    }
                }
            },
            onDismissWorkspaceDelete = {
                overlays.workspaceDeleteTarget = null
                overlays.remoteOpSubmitting = false
                overlays.remoteOpError = null
            },
            onConfirmBotReset = {
                val target = overlays.botResetTarget
                val remote = target?.remote
                if (target != null && remote != null) {
                    overlays.remoteOpSubmitting = true
                    overlays.remoteOpError = null
                    scope.launch {
                        when (val res = graph.remoteBotAdminClient.archiveAndReset(remote.deviceId, remote.botId)) {
                            is RemoteAdminResult.Ok -> {
                                overlays.remoteOpSubmitting = false
                                overlays.remoteOpError = null
                                overlays.botResetTarget = null
                                graph.relayLive.clearRemoteBotPreview(remote.deviceId, remote.botId)
                                chatViewModel.resetRemoteBotMirror(target.id, res.value.newSessionId)
                            }
                            is RemoteAdminResult.Error -> {
                                overlays.remoteOpSubmitting = false
                                overlays.remoteOpError = localizeAdminError(res.code, res.message)
                            }
                        }
                    }
                } else {
                    overlays.botResetTarget = null
                    target?.let { workspace ->
                        chatViewModel.archiveAndResetBot(workspace.id)
                    }
                }
            },
            onDismissBotReset = {
                overlays.botResetTarget = null
                overlays.remoteOpSubmitting = false
                overlays.remoteOpError = null
            },
            onDismissAttachmentPreview = { overlays.previewAttachment = null; overlays.previewRoot = null },
            onShareAttachmentPreview = {
                scope.launch {
                    overlays.previewAttachment?.let { attachment ->
                        graph.attachmentStore.shareIntent(attachment, overlays.previewRoot ?: attachmentRoot)
                    }?.let { context.startActivity(shareChooser(context, it, shareChooserTitle)) }
                }
            },
            onExportAttachmentPreview = {
                scope.launch {
                    val attachment = overlays.previewAttachment ?: return@launch
                    when (val export = graph.attachmentStore.export(attachment, overlays.previewRoot ?: attachmentRoot)) {
                        null -> Toast.makeText(context, R.string.files_export_failed, Toast.LENGTH_SHORT).show()
                        is AttachmentExport.SharedStorage -> {
                            Toast.makeText(
                                context,
                                String.format(exportDonePathFormat, export.file.absolutePath),
                                Toast.LENGTH_LONG,
                            ).show()
                            exportShareIntent(context, export, attachment.name, attachment.mime)
                                ?.let { context.startActivity(shareChooser(context, it, shareChooserTitle)) }
                        }
                        is AttachmentExport.Download -> Toast.makeText(
                            context,
                            R.string.files_export_done,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
            onDismissUsage = { overlays.usageSheetOpen = false },
            onCompactUsage = {
                overlays.usageSheetOpen = false
                chatViewModel.compactContext()
            },
            onSelectJob = { id ->
                val same = overlays.selectedJobId == id
                overlays.selectedJobId = if (same) null else id
                overlays.jobOutput = null
                if (!same) {
                    scope.launch {
                        overlays.jobOutput = runCatching { graph.jobRegistry.read(id).output }.getOrDefault("")
                    }
                }
            },
            onCloseJobOutput = { overlays.selectedJobId = null; overlays.jobOutput = null },
            onKillJob = { id -> scope.launch { graph.jobRegistry.kill(id, null) } },
            onClearSettledJobs = { graph.jobRegistry.clearSettled(state.conversationId) },
            onDismissJobs = { overlays.jobsSheetOpen = false },
        ),
        drawer = drawer,
        drawerActions = drawerActions,
        drawerController = drawerController,
    )
    if (overlays.attachmentSheetOpen) {
        AttachmentSourceSheet(
            onDismiss = { overlays.attachmentSheetOpen = false },
            onPick = { source ->
                overlays.attachmentSheetOpen = false
                when (source) {
                    AttachmentSource.IMAGE -> attachmentPickers.pickImages()
                    AttachmentSource.FILE -> attachmentPickers.pickFiles()
                    AttachmentSource.CAMERA -> overlays.cameraSheetOpen = true
                }
            },
        )
    }
    if (overlays.cameraSheetOpen) {
        CameraCaptureSheet(
            onDismiss = { overlays.cameraSheetOpen = false },
            onCaptured = { uri ->
                overlays.cameraSheetOpen = false
                chatViewModel.attach(uri)
            },
        )
    }
}
