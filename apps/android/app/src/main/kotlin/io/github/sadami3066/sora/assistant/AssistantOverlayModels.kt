package io.github.sadami3066.sora.assistant

import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.relay.RelayLiveState
import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteArtifactClient
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.runtime.GroupAttachmentMeta
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupRuntimeEvent
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.groups.GroupMentionOption
import java.io.File

internal sealed interface OverlayTarget {
    data object Sora : OverlayTarget
    data class Bot(val botId: String) : OverlayTarget
    data class Group(val groupId: String) : OverlayTarget
}

internal data class OverlayRemoteServices(
    val relayState: RelayLiveState,
    val remoteTransport: RemoteAgentTransport,
    val remoteArtifactClient: RemoteArtifactClient,
    val remoteFileClient: RemoteFileClient,
    val selfDeviceId: String,
    val localDeviceName: String,
    val remoteDeviceNames: Map<String, String> = emptyMap(),
)

internal data class OverlaySwitcherData(
    val activeTarget: OverlayTarget = OverlayTarget.Bot(""),
    val soraBusy: Boolean = false,
    val enabledSoraTeamCount: Int = 0,
    val groups: List<ProjectGroup> = emptyList(),
    val relayOnline: Boolean = false,
    val localDeviceName: String = "",
    val selfDeviceId: String = "local",
    val onSelectSora: () -> Unit = {},
    val onSelectGroup: (String) -> Unit = {},
)

internal data class OverlayGroupUiState(
    val group: ProjectGroup,
    val messages: List<GroupMessage>,
    val loading: Boolean,
    val streamingTextByKey: Map<String, String>,
    val attachmentProgressByKey: Map<String, GroupRuntimeEvent.AttachmentTransferProgress>,
    val downloadingAttachmentId: String?,
    val workspaceByRef: Map<String, RuntimeWorkspace>,
    val memberWorkspaces: List<RuntimeWorkspace>,
    val mentionOptions: List<GroupMentionOption>,
    val remoteServices: OverlayRemoteServices,
    val attachmentRoot: File,
    val pendingAttachments: List<AttachmentRef>,
    val importingCount: Int,
    val sending: Boolean,
    val activeReplyCount: Int,
    val canSend: Boolean,
    val onOpenGroupAttachment: (GroupAttachmentMeta) -> Unit,
    val onPreviewGroupImage: (GroupMessageImage, Int, String) -> Unit,
    val onRetryReply: (messageId: String, botRef: String) -> Unit,
    val onStopReply: (messageId: String, botRef: String) -> Unit,
    val onPromoteQueued: (messageId: String, botRef: String) -> Unit,
    val onCancelQueued: (messageId: String, botRef: String) -> Unit,
    val onAnswerReplyQuestion: (messageId: String, botRef: String, requestId: String, answers: List<QuestionAnswer>) -> Unit,
    val onOpenMemberBot: (botId: String) -> Unit,
    val onForwardReply: (GroupReply, String) -> Unit = { _, _ -> },
    val onRemoveGroupAttachment: (String) -> Unit,
    val onOpenGroupPendingAttachment: (AttachmentRef) -> Unit,
    val onStopGroup: () -> Unit,
)
