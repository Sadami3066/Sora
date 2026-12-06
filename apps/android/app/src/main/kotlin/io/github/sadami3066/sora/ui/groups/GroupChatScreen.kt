package io.github.sadami3066.sora.ui.groups

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.AppLanguage
import io.github.sadami3066.sora.data.AttachmentKind
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.ImageNormalizer
import io.github.sadami3066.sora.data.attachmentKind
import io.github.sadami3066.sora.data.guessMime
import io.github.sadami3066.sora.data.relay.RelayLiveState
import io.github.sadami3066.sora.design.DdHairline
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdMotion
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSheet
import io.github.sadami3066.sora.design.DdSheetHeader
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.GroupCoordinator
import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteArtifactClient
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteFileResult
import io.github.sadami3066.sora.runtime.GroupAttachmentMeta
import io.github.sadami3066.sora.runtime.GroupDispatchMode
import io.github.sadami3066.sora.runtime.GroupLocalAttachment
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupReplyStatus
import io.github.sadami3066.sora.runtime.GroupRuntimeEvent
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionOption
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.ThinkingLevel
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.GroupAvatar
import io.github.sadami3066.sora.ui.common.SoraAtmosphereSurface
import io.github.sadami3066.sora.ui.common.canonicalBotRefForWorkspace
import io.github.sadami3066.sora.ui.common.chat.ActivityGifIcon
import io.github.sadami3066.sora.ui.common.chat.AskQuestionCard
import io.github.sadami3066.sora.ui.common.chat.AttachmentPreviewDialog
import io.github.sadami3066.sora.ui.common.chat.AttachmentSource
import io.github.sadami3066.sora.ui.common.chat.AttachmentSourceSheet
import io.github.sadami3066.sora.ui.common.chat.CameraCaptureSheet
import io.github.sadami3066.sora.ui.common.chat.ChatComposer
import io.github.sadami3066.sora.ui.common.chat.ChatComposerActions
import io.github.sadami3066.sora.ui.common.chat.ChatComposerState
import io.github.sadami3066.sora.ui.common.chat.ChatMarkdown
import io.github.sadami3066.sora.ui.common.chat.ChatScrollFollowEffect
import io.github.sadami3066.sora.ui.common.chat.PresentCard
import io.github.sadami3066.sora.ui.common.chat.QuotedMessage
import io.github.sadami3066.sora.ui.common.chat.copyToClipboard
import io.github.sadami3066.sora.ui.common.chat.parsePresentedItems
import io.github.sadami3066.sora.ui.common.chat.rememberAttachmentPickers
import io.github.sadami3066.sora.ui.common.chat.rememberChatScrollController
import io.github.sadami3066.sora.ui.common.chat.rememberSuperWindowInsets
import io.github.sadami3066.sora.ui.common.chat.shareResolvedAttachment
import io.github.sadami3066.sora.ui.common.chat.JumpToBottomChip
import io.github.sadami3066.sora.ui.common.chat.state.AttachmentImportFailure
import io.github.sadami3066.sora.ui.common.chat.state.AttachmentImporter
import io.github.sadami3066.sora.ui.common.chat.state.MAX_ATTACHMENTS
import io.github.sadami3066.sora.ui.formatCompactRelativeTimestamp
import io.github.sadami3066.sora.ui.navigation.rememberRemotePresentContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal data class PendingGroupShare(
    val groupId: String,
    val uris: List<Uri>,
    val text: String,
)

@Composable
internal fun GroupChatScreen(
    group: ProjectGroup?,
    coordinator: GroupCoordinator?,
    workspaces: List<RuntimeWorkspace>,
    selfDeviceId: String,
    localDeviceName: String,
    relayState: RelayLiveState,
    remoteTransport: RemoteAgentTransport,
    remoteArtifactClient: RemoteArtifactClient,
    attachmentStore: AttachmentStore,
    remoteFileClient: RemoteFileClient? = null,
    remoteDevices: List<RemoteDeviceSummary> = emptyList(),
    voiceLanguage: AppLanguage = AppLanguage.SYSTEM,
    pendingShare: PendingGroupShare? = null,
    onPendingShareConsumed: () -> Unit = {},
    onOpenMemberBot: (workspaceId: String, groupId: String) -> Unit,
    onOpenWorkingDir: ((deviceId: String, path: String) -> Unit)? = null,
    onOpenSettings: (groupId: String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val motionEnabled = LocalDdMotionEnabled.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val windowInsets = rememberSuperWindowInsets()
    val imeInsets = WindowInsets.ime

    if (group == null) {
        SoraAtmosphereSurface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(windowInsets.bottomInset),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = with(density) { windowInsets.statusTopPx.toDp() })
                        .height(64.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onOpenDrawer != null) {
                        DdIconButton(
                            icon = DdIcons.Menu,
                            onClick = onOpenDrawer,
                            contentDescription = stringResource(R.string.assistant_menu),
                            modifier = Modifier.testTag("group_menu"),
                            tint = colors.inkSecondary,
                        )
                    } else {
                        DdIconButton(
                            icon = DdIcons.ArrowLeft,
                            onClick = { onBack?.invoke() },
                            contentDescription = stringResource(R.string.group_back),
                        )
                    }
                    Text(
                        text = stringResource(R.string.group_section_title),
                        style = DdType.heading,
                        color = colors.ink,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.group_not_found),
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                    )
                }
            }
        }
        return
    }

    val workspaceByRef = remember(workspaces, selfDeviceId) {
        workspaces.associateBy { canonicalBotRefForWorkspace(it, selfDeviceId) }
    }
    val memberWorkspaces = remember(group.memberBotRefs, workspaceByRef) {
        group.memberBotRefs.mapNotNull { workspaceByRef[it] }
    }
    val mentionOptions = remember(memberWorkspaces, selfDeviceId, localDeviceName) {
        buildGroupMentionOptions(memberWorkspaces, selfDeviceId, localDeviceName)
    }

    var messages by remember(group.id) { mutableStateOf<List<GroupMessage>>(emptyList()) }
    var hasMore by remember(group.id) { mutableStateOf(false) }
    var nextBefore by remember(group.id) { mutableStateOf<Long?>(null) }
    var loadingInitial by remember(group.id) { mutableStateOf(true) }
    var loadingEarlier by remember(group.id) { mutableStateOf(false) }
    var actionError by remember(group.id) { mutableStateOf<String?>(null) }
    val streamingTextByKey = remember(group.id) { mutableStateMapOf<String, String>() }
    val attachmentProgressByKey = remember(group.id) {
        mutableStateMapOf<String, GroupRuntimeEvent.AttachmentTransferProgress>()
    }
    var downloadingAttachmentId by remember(group.id) { mutableStateOf<String?>(null) }

    fun streamKey(messageId: String, botRef: String, attempt: Int = 1): String =
        "$messageId|$botRef|a$attempt"

    LaunchedEffect(group.id, coordinator) {
        if (coordinator == null) {
            loadingInitial = false
            return@LaunchedEffect
        }
        loadingInitial = true
        runCatching { coordinator.listMessages(group.id, limit = 40) }
            .onSuccess { page ->
                messages = mergeGroupMessages(messages, page.messages)
                hasMore = page.hasMore
                nextBefore = page.nextBefore
            }
        loadingInitial = false
    }

    LaunchedEffect(group.id, coordinator) {
        if (coordinator == null) return@LaunchedEffect
        coordinator.events.collect { event ->
            when (event) {
                is GroupRuntimeEvent.MessageAdded -> {
                    if (event.groupId != group.id) return@collect
                    messages = mergeGroupMessages(messages, listOf(event.message))
                }

                is GroupRuntimeEvent.ReplyUpdated -> {
                    if (event.groupId != group.id) return@collect
                    var accepted = true
                    messages = messages.map { msg ->
                        if (msg.id != event.messageId) {
                            msg
                        } else {
                            val prevReply = msg.replies.firstOrNull { it.botRef == event.reply.botRef }
                            if (prevReply != null && shouldKeepCurrentGroupReply(prevReply, event.reply)) {
                                accepted = false
                                msg
                            } else {
                                val updatedReplies = orderGroupReplies(
                                    msg.replies.map { r ->
                                        if (r.botRef == event.reply.botRef) event.reply else r
                                    }.let { list ->
                                        if (list.any { it.botRef == event.reply.botRef }) list else list + event.reply
                                    },
                                    msg.targetBotRefs,
                                )
                                msg.copy(replies = updatedReplies)
                            }
                        }
                    }
                    if (accepted) {
                        val key = streamKey(event.messageId, event.reply.botRef, event.reply.attempt)
                        if (event.reply.attempt > 1) {
                            streamingTextByKey.keys
                                .filter { it.startsWith("${event.messageId}|${event.reply.botRef}|") && it != key }
                                .toList()
                                .forEach { streamingTextByKey.remove(it) }
                        }
                        if (event.reply.status.isTerminal || event.reply.text.length >= (streamingTextByKey[key]?.length ?: 0)) {
                            streamingTextByKey.remove(key)
                        }
                    }
                }

                is GroupRuntimeEvent.ReplyTextDelta -> {
                    if (event.groupId != group.id || event.delta.isEmpty()) return@collect
                    val existingReply = messages.firstOrNull { it.id == event.messageId }
                        ?.replies?.firstOrNull { it.botRef == event.botRef }
                    if (existingReply != null && existingReply.status.isTerminal) return@collect
                    if (!event.runId.isNullOrBlank() && !existingReply?.runId.isNullOrBlank() && existingReply.runId != event.runId) {
                        return@collect
                    }
                    val key = streamKey(event.messageId, event.botRef, existingReply?.attempt ?: 1)
                    val base = streamingTextByKey[key] ?: existingReply?.text.orEmpty()
                    streamingTextByKey[key] = base + event.delta
                }

                is GroupRuntimeEvent.AttachmentTransferProgress -> {
                    if (event.groupId != group.id) return@collect
                    attachmentProgressByKey["${event.messageId}:${event.attachmentId}:${event.targetDeviceId}"] = event
                }

                else -> Unit
            }
        }
    }

    var inputText by remember(group.id) { mutableStateOf("") }
    var cursorPos by remember(group.id) { mutableIntStateOf(0) }
    var pendingAttachments by remember(group.id) { mutableStateOf<List<AttachmentRef>>(emptyList()) }
    var importingCount by remember(group.id) { mutableIntStateOf(0) }
    var quotedMessage by remember(group.id) { mutableStateOf<QuotedMessage?>(null) }
    var attachmentSheetOpen by remember(group.id) { mutableStateOf(false) }
    var cameraSheetOpen by remember(group.id) { mutableStateOf(false) }
    var previewAttachment by remember(group.id) { mutableStateOf<Pair<AttachmentRef, File>?>(null) }
    var queueTrayOpen by remember(group.id) { mutableStateOf(false) }
    var sending by remember(group.id) { mutableStateOf(false) }
    var membersSheetOpen by remember(group.id) { mutableStateOf(false) }
    var forwardTarget by remember(group.id) { mutableStateOf<Pair<GroupReply, String>?>(null) }
    var overlayHeightPx by remember(group.id) { mutableIntStateOf(0) }
    var initialScrolled by remember(group.id) { mutableStateOf(false) }

    val remoteDeviceNames = remember(remoteDevices) {
        remoteDevices.associate { it.deviceId to it.name }
    }
    val groupAttachmentRoot = remember(context, group.id) {
        File(context.filesDir, "group-artifacts/${group.id}").apply { mkdirs() }
    }
    val maxAttachmentsMsg = stringResource(R.string.chat_error_max_attachments)
    val tooLargeMsg = stringResource(R.string.chat_error_attachment_too_large)
    val insufficientSpaceMsg = stringResource(R.string.chat_error_insufficient_space)
    val unsupportedImageMsg = stringResource(R.string.chat_error_unsupported_image)
    val attachFailedMsg = stringResource(R.string.chat_error_attachment_failed)
    val shareChooserTitle = stringResource(R.string.assistant_attach_share)
    val shareFailedMessage = stringResource(R.string.present_share_failed)
    val exportDone = stringResource(R.string.files_export_done)
    val exportDonePathFormat = stringResource(R.string.files_export_done_path)

    val currentGroupId by rememberUpdatedState(group.id)
    val currentAttachmentCount by rememberUpdatedState(pendingAttachments.size)
    val importer = remember(attachmentStore, scope) {
        AttachmentImporter(attachmentStore, scope, Dispatchers.IO)
    }

    fun attachUri(uri: Uri) {
        if (pendingAttachments.size >= MAX_ATTACHMENTS) {
            actionError = maxAttachmentsMsg
            return
        }
        val targetGroupId = group.id
        importer.import(
            sessionId = targetGroupId,
            root = groupAttachmentRoot,
            currentSession = { currentGroupId },
            attachmentCount = { currentAttachmentCount },
            load = { attachmentStore.import(uri, groupAttachmentRoot) },
            onStart = { importingCount += 1 },
            onImported = { ref ->
                pendingAttachments = pendingAttachments + ref
                actionError = null
            },
            onFailure = { failure ->
                actionError = when (failure) {
                    AttachmentImportFailure.LIMIT -> maxAttachmentsMsg
                    AttachmentImportFailure.TOO_LARGE -> tooLargeMsg
                    AttachmentImportFailure.INSUFFICIENT_SPACE -> insufficientSpaceMsg
                    AttachmentImportFailure.UNSUPPORTED_IMAGE -> unsupportedImageMsg
                    AttachmentImportFailure.FAILED -> attachFailedMsg
                }
            },
            onFinished = {
                importingCount = (importingCount - 1).coerceAtLeast(0)
            },
        )
    }

    val attachmentPickers = rememberAttachmentPickers { uri -> attachUri(uri) }

    LaunchedEffect(pendingShare, group.id) {
        val share = pendingShare ?: return@LaunchedEffect
        if (share.groupId != group.id) return@LaunchedEffect
        share.uris.forEach { uri -> attachUri(uri) }
        if (share.text.isNotBlank()) {
            inputText = if (inputText.isBlank()) share.text else "${inputText.trimEnd()}\n${share.text}"
            cursorPos = inputText.length
        }
        onPendingShareConsumed()
    }

    val (activeReplyCount, queuedItems) = remember(messages) {
        var active = 0
        val queued = mutableListOf<Pair<GroupMessage, GroupReply>>()
        for (msg in messages) {
            for (r in msg.replies) {
                if (r.status == GroupReplyStatus.PENDING ||
                    r.status == GroupReplyStatus.QUEUED ||
                    r.status == GroupReplyStatus.RUNNING
                ) {
                    active += 1
                }
                if (r.status == GroupReplyStatus.QUEUED) {
                    queued += msg to r
                }
            }
        }
        active to queued.toList()
    }

    val mentionTrigger = remember(inputText, cursorPos, mentionOptions) {
        detectMentionTrigger(inputText, cursorPos, mentionOptions)
    }
    val filteredMentions = remember(mentionTrigger, mentionOptions) {
        if (mentionTrigger == null) emptyList() else filterMentionOptions(mentionOptions, mentionTrigger.query)
    }
    val parsedTargetRefs = remember(inputText, mentionOptions) {
        extractMentionTargets(inputText, mentionOptions)
    }
    val mentionOptionByRef = remember(mentionOptions) { mentionOptions.associateBy { it.ref } }

    val listState = rememberLazyListState()
    val controller = rememberChatScrollController(listState)
    ChatScrollFollowEffect(
        controller = controller,
        sessionKey = group.id,
        sending = activeReplyCount > 0,
        smooth = motionEnabled,
    )
    LaunchedEffect(controller, imeInsets) {
        snapshotFlow { imeInsets.getBottom(density) to overlayHeightPx }.collect {
            controller.anchorToBottom()
        }
    }
    LaunchedEffect(group.id, loadingInitial, messages.size) {
        if (!loadingInitial && messages.isNotEmpty() && !initialScrolled) {
            initialScrolled = true
            controller.jumpToBottom(animate = false)
        }
    }

    fun submitGroupMessage(mode: GroupDispatchMode) {
        val coord = coordinator ?: return
        val trimmed = inputText.trim()
        if ((trimmed.isEmpty() && pendingAttachments.isEmpty()) || group.memberBotRefs.isEmpty()) return
        val snapshotAttachments = pendingAttachments
        val quotePrefix = quotedMessage?.text?.takeIf { it.isNotBlank() }
            ?.let { "> ${it.replace("\n", "\n> ")}\n\n" }
            .orEmpty()
        val targets = extractMentionTargets(trimmed, mentionOptions)
        actionError = null
        sending = true
        scope.launch {
            runCatching {
                val (imgs, localAttachments, errMessage) = withContext(Dispatchers.IO) {
                    val images = mutableListOf<GroupMessageImage>()
                    val stagedAtts = mutableListOf<GroupLocalAttachment>()
                    var errorText: String? = null
                    val stagedDir = File(groupAttachmentRoot, "staged").apply { mkdirs() }
                    for (ref in snapshotAttachments) {
                        val file = attachmentStore.file(ref, groupAttachmentRoot)
                        if (ref.kind == AttachmentKind.IMAGE) {
                            val normalized = ImageNormalizer.normalize(file, ref.mime.ifBlank { guessMime(file.name) })
                            if (normalized == null) {
                                errorText = resources.getString(R.string.group_unsupported_attachment, ref.name)
                                break
                            }
                            images += GroupMessageImage(
                                data = normalized.data,
                                mimeType = normalized.mimeType,
                                name = ref.name,
                            )
                        } else if (file.isFile) {
                            val sizeBytes = file.length()
                            if (sizeBytes > RemoteFileClient.MAX_TRANSFER_BYTES) {
                                errorText = resources.getString(R.string.group_attachment_too_large, ref.name)
                                break
                            }
                            val attId = "gatt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                            val safeName = ref.name.substringAfterLast('/').substringAfterLast('\\')
                                .replace("..", "_")
                                .ifBlank { "attachment.bin" }
                            val durableFile = File(stagedDir, "${attId}_$safeName")
                            file.inputStream().use { input ->
                                durableFile.outputStream().use { output -> input.copyTo(output) }
                            }
                            val shaHex = groupFileSha256(durableFile)
                            val mime = ref.mime.ifBlank { guessMime(safeName) }
                            stagedAtts += GroupLocalAttachment(
                                id = attId,
                                name = safeName,
                                mimeType = mime,
                                size = sizeBytes,
                                sha256 = shaHex,
                                localPath = durableFile.canonicalPath,
                                kind = if (ref.kind == AttachmentKind.TEXT) "text" else "file",
                            )
                        } else {
                            errorText = resources.getString(R.string.group_unsupported_attachment, ref.name)
                            break
                        }
                    }
                    Triple(images.take(6), stagedAtts.toList(), errorText)
                }
                if (errMessage != null) {
                    error(errMessage)
                }
                val combinedBody = (quotePrefix + trimmed).trim()
                require(combinedBody.isNotEmpty() || imgs.isNotEmpty() || localAttachments.isNotEmpty())
                coord.sendMessage(
                    groupId = group.id,
                    text = combinedBody,
                    images = imgs,
                    targetBotRefs = targets,
                    mode = mode,
                    attachments = localAttachments,
                )
            }.onSuccess {
                inputText = ""
                cursorPos = 0
                pendingAttachments = emptyList()
                quotedMessage = null
                keyboard?.hide()
                focusManager.clearFocus()
                controller.jumpToBottom(animate = motionEnabled)
            }.onFailure { err ->
                actionError = err.message ?: "Send failed"
            }
            sending = false
        }
    }

    SoraAtmosphereSurface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(windowInsets.bottomInset),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = with(density) { windowInsets.statusTopPx.toDp() })
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onOpenDrawer != null) {
                    DdIconButton(
                        icon = DdIcons.Menu,
                        onClick = {
                            keyboard?.hide()
                            onOpenDrawer()
                        },
                        contentDescription = stringResource(R.string.assistant_menu),
                        modifier = Modifier.testTag("group_menu"),
                        tint = colors.inkSecondary,
                    )
                } else {
                    DdIconButton(
                        icon = DdIcons.ArrowLeft,
                        onClick = {
                            keyboard?.hide()
                            onBack?.invoke()
                        },
                        contentDescription = stringResource(R.string.group_back),
                    )
                }
                Row(
                    modifier = Modifier.weight(1f).padding(start = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GroupAvatar(members = memberWorkspaces, size = 30.dp)
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            text = group.name,
                            style = DdType.label.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (group.memberBotRefs.size == 1) {
                                stringResource(R.string.group_member_count_one)
                            } else {
                                stringResource(R.string.group_member_count, group.memberBotRefs.size)
                            },
                            style = DdType.micro,
                            color = colors.inkTertiary,
                            maxLines = 1,
                        )
                    }
                }
                if (memberWorkspaces.isNotEmpty()) {
                    val stacked = memberWorkspaces.take(3)
                    val clusterWidth = (24 + (stacked.size - 1) * 16).dp
                    DdPressable(
                        onClick = {
                            keyboard?.hide()
                            membersSheetOpen = true
                        },
                        shape = CircleShape,
                        contentDescription = stringResource(R.string.group_members),
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(clusterWidth)
                                .height(26.dp)
                                .padding(vertical = 1.dp),
                        ) {
                            stacked.forEachIndexed { index, ws ->
                                Box(
                                    modifier = Modifier
                                        .offset(x = (index * 16).dp)
                                        .zIndex((stacked.size - index).toFloat())
                                        .size(24.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.5.dp, colors.paper, RoundedCornerShape(8.dp)),
                                ) {
                                    BotAvatar(workspace = ws, size = 24.dp)
                                }
                            }
                        }
                    }
                }
                group.workingDir?.let { wd ->
                    if (onOpenWorkingDir != null) {
                        DdIconButton(
                            icon = DdIcons.Folder,
                            onClick = {
                                keyboard?.hide()
                                onOpenWorkingDir(wd.deviceId, wd.path)
                            },
                            contentDescription = stringResource(R.string.files_title),
                        )
                    }
                }
                DdIconButton(
                    icon = DdIcons.Settings,
                    onClick = {
                        keyboard?.hide()
                        onOpenSettings(group.id)
                    },
                    contentDescription = stringResource(R.string.group_settings),
                )
            }
            group.workingDir?.let { wd ->
                val isDirect = wd.deviceId == selfDeviceId || wd.deviceId == "local" || wd.deviceId == SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
                val hostLabel = if (isDirect) {
                    localDeviceName.takeIf {
                        it.isNotBlank() && it != "local" && it != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
                    }.orEmpty()
                } else {
                    remoteDeviceNames[wd.deviceId]?.takeIf {
                        it.isNotBlank() && it != wd.deviceId
                    }.orEmpty()
                }
                val remoteOnline = isDirect || (relayState == RelayLiveState.Online && remoteDevices.any { it.deviceId == wd.deviceId && it.online })
                val shortDir = wd.path.trimEnd('/').substringAfterLast('/').ifEmpty { wd.path }
                val stripText = if (hostLabel.isNotBlank()) "$hostLabel · $shortDir" else shortDir
                val linkLabel = when {
                    isDirect -> stringResource(R.string.group_link_direct)
                    remoteOnline -> stringResource(R.string.group_link_relay)
                    else -> stringResource(R.string.group_link_offline)
                }
                val dotColor = if (isDirect || remoteOnline) colors.accent else colors.inkTertiary
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            keyboard?.hide()
                            val opener = onOpenWorkingDir
                            if (opener != null) {
                                opener(wd.deviceId, wd.path)
                            } else {
                                onOpenSettings(group.id)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DdIcon(
                        icon = DdIcons.Folder,
                        size = 13.dp,
                        tint = colors.inkTertiary,
                    )
                    Text(
                        text = stripText,
                        style = DdType.micro.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = linkLabel,
                        style = DdType.micro,
                        color = colors.inkTertiary,
                        maxLines = 1,
                    )
                }
            }
            DdHairline(color = colors.hairline.copy(alpha = 0.5f))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (loadingInitial) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        DdSpinner(color = colors.accent, size = 24.dp)
                    }
                } else if (messages.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(horizontal = DdSpacing.Xxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (group.memberBotRefs.isEmpty()) {
                                stringResource(R.string.group_empty_members)
                            } else {
                                stringResource(R.string.group_empty_messages)
                            },
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = DdSpacing.Lg, vertical = DdSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (hasMore && nextBefore != null) {
                            item(key = "load-earlier") {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    DdTextAction(
                                        text = stringResource(R.string.group_load_earlier),
                                        enabled = !loadingEarlier,
                                        onClick = {
                                            val coord = coordinator ?: return@DdTextAction
                                            val cursor = nextBefore ?: return@DdTextAction
                                            loadingEarlier = true
                                            scope.launch {
                                                val prevCount = messages.size
                                                val prevIndex = listState.firstVisibleItemIndex
                                                val prevOffset = listState.firstVisibleItemScrollOffset
                                                runCatching { coord.listMessages(group.id, limit = 40, beforeSeq = cursor) }
                                                    .onSuccess { page ->
                                                        messages = mergeGroupMessages(messages, page.messages)
                                                        hasMore = page.hasMore
                                                        nextBefore = page.nextBefore
                                                        val added = messages.size - prevCount
                                                        if (added > 0) {
                                                            listState.scrollToItem((prevIndex + added).coerceAtLeast(0), prevOffset)
                                                        }
                                                    }
                                                loadingEarlier = false
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        items(messages, key = { it.id }) { msg ->
                            GroupFeedMessageItem(
                                groupId = group.id,
                                message = msg,
                                workspaceByRef = workspaceByRef,
                                streamingTextByKey = streamingTextByKey,
                                attachmentProgressByKey = attachmentProgressByKey,
                                downloadingAttachmentId = downloadingAttachmentId,
                                selfDeviceId = selfDeviceId,
                                localDeviceName = localDeviceName,
                                remoteDeviceNames = remoteDeviceNames,
                                relayState = relayState,
                                remoteTransport = remoteTransport,
                                remoteArtifactClient = remoteArtifactClient,
                                remoteFileClient = remoteFileClient,
                                attachmentRoot = groupAttachmentRoot,
                                onOpenAttachment = { att ->
                                    if (downloadingAttachmentId == att.id) return@GroupFeedMessageItem
                                    scope.launch {
                                        actionError = null
                                        downloadingAttachmentId = att.id
                                        runCatching {
                                            resolveGroupAttachmentForPreview(
                                                att = att,
                                                groupAttachmentRoot = groupAttachmentRoot,
                                                selfDeviceId = selfDeviceId,
                                                remoteFileClient = remoteFileClient,
                                            )
                                        }.onSuccess { resolved ->
                                            previewAttachment = resolved
                                        }.onFailure { err ->
                                            actionError = err.message ?: resources.getString(R.string.group_attachment_failed)
                                        }
                                        downloadingAttachmentId = null
                                    }
                                },
                                onOpenBot = { botRef ->
                                    workspaceByRef[botRef]?.let { onOpenMemberBot(it.id, group.id) }
                                },
                                onRetry = { botRef ->
                                    scope.launch {
                                        actionError = null
                                        runCatching {
                                            coordinator?.retryReply(group.id, msg.id, botRef)
                                        }.onFailure { err ->
                                            actionError = err.message ?: "Retry failed"
                                        }
                                    }
                                },
                                onStopReply = { botRef ->
                                    scope.launch {
                                        actionError = null
                                        runCatching {
                                            coordinator?.stopGroup(
                                                groupId = group.id,
                                                botRef = botRef,
                                                messageId = msg.id,
                                                cancelQueued = false,
                                            )
                                        }.onFailure { err ->
                                            actionError = err.message ?: "Stop failed"
                                        }
                                    }
                                },
                                onPromoteQueued = { botRef ->
                                    scope.launch {
                                        actionError = null
                                        runCatching {
                                            coordinator?.promoteQueuedReply(group.id, msg.id, botRef)
                                        }.onFailure { err ->
                                            actionError = err.message ?: "Promote failed"
                                        }
                                    }
                                },
                                onCancelQueued = { botRef ->
                                    scope.launch {
                                        actionError = null
                                        runCatching {
                                            coordinator?.cancelQueuedReply(group.id, msg.id, botRef)
                                        }.onFailure { err ->
                                            actionError = err.message ?: "Cancel failed"
                                        }
                                    }
                                },
                                onQuote = { snippet ->
                                    quotedMessage = QuotedMessage(msg.id.hashCode().toLong(), snippet)
                                },
                                availableMentionRefs = mentionOptionByRef.keys,
                                onForwardReply = { sourceReply, forwardedText ->
                                    keyboard?.hide()
                                    forwardTarget = sourceReply to forwardedText
                                },
                                onPreviewImage = { img, index ->
                                    scope.launch {
                                        runCatching {
                                            val (ref, file) = withContext(Dispatchers.IO) {
                                                val bytes = Base64.decode(img.data, Base64.DEFAULT)
                                                val ext = when {
                                                    img.mimeType.contains("png", ignoreCase = true) -> "png"
                                                    img.mimeType.contains("webp", ignoreCase = true) -> "webp"
                                                    img.mimeType.contains("gif", ignoreCase = true) -> "gif"
                                                    else -> "jpg"
                                                }
                                                val previewDir = File(groupAttachmentRoot, "preview").apply { mkdirs() }
                                                val safeName = img.name?.takeIf { it.isNotBlank() } ?: "image_${index + 1}.$ext"
                                                val fileName = "img_${msg.id}_${index}.$ext"
                                                val outFile = File(previewDir, fileName)
                                                if (!outFile.exists() || outFile.length() != bytes.size.toLong()) {
                                                    outFile.writeBytes(bytes)
                                                }
                                                AttachmentRef(
                                                    id = "img_${msg.id}_$index",
                                                    name = safeName,
                                                    mime = img.mimeType,
                                                    size = bytes.size.toLong(),
                                                    path = "preview/$fileName",
                                                    kind = AttachmentKind.IMAGE,
                                                ) to outFile
                                            }
                                            previewAttachment = ref to file
                                        }.onFailure { err ->
                                            actionError = err.message ?: resources.getString(R.string.group_attachment_failed)
                                        }
                                    }
                                },
                                onAnswerQuestion = { botRef, requestId, answers ->
                                    scope.launch {
                                        actionError = null
                                        runCatching {
                                            coordinator?.answerReplyQuestion(group.id, msg.id, botRef, requestId, answers)
                                        }.onFailure { err ->
                                            actionError = err.message ?: "Answer failed"
                                        }
                                    }
                                },
                                onOpenFile = onOpenFile,
                            )
                        }
                    }
                }

                val jumpSpec = if (motionEnabled) tween<Float>(DdMotion.FAST, easing = DdMotion.EaseOut) else snap()
                androidx.compose.animation.AnimatedVisibility(
                    visible = controller.showJumpToBottom,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = DdSpacing.Xs),
                    enter = fadeIn(jumpSpec) + scaleIn(
                        initialScale = if (motionEnabled) 0.92f else 1f,
                        animationSpec = jumpSpec,
                    ),
                    exit = fadeOut(jumpSpec) + scaleOut(
                        targetScale = if (motionEnabled) 0.92f else 1f,
                        animationSpec = jumpSpec,
                    ),
                ) {
                    JumpToBottomChip(
                        onClick = { scope.launch { controller.jumpToBottom(animate = motionEnabled) } },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.paper)
                    .onSizeChanged { overlayHeightPx = it.height },
            ) {
                if (!actionError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DdSpacing.Lg, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = actionError.orEmpty(),
                            style = DdType.bodySmall,
                            color = colors.danger,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        DdIconButton(
                            icon = DdIcons.Close,
                            onClick = { actionError = null },
                            contentDescription = stringResource(R.string.group_cancel),
                            size = 28.dp,
                            iconSize = 16.dp,
                        )
                    }
                }

                ChatComposer(
                    state = ChatComposerState(
                        value = inputText,
                        ready = coordinator != null && group.memberBotRefs.isNotEmpty() && !sending,
                        sending = activeReplyCount > 0,
                        configured = true,
                        modelLabel = "",
                        modelId = "",
                        models = emptyList(),
                        providerId = "",
                        providers = emptyList(),
                        thinkingLevel = ThinkingLevel.OFF,
                        thinkingLevels = emptyList(),
                        quote = quotedMessage,
                        attachments = pendingAttachments,
                        attachmentRoot = groupAttachmentRoot,
                        queuedInputs = emptyList(),
                        importingAttachment = importingCount > 0,
                        modelsOpen = false,
                        inputEnabled = coordinator != null && group.memberBotRefs.isNotEmpty(),
                        modelControlsVisible = false,
                        manageProvidersVisible = false,
                        placeholderOverride = if (group.memberBotRefs.isEmpty()) {
                            stringResource(R.string.group_empty_members)
                        } else {
                            stringResource(R.string.group_composer_placeholder)
                        },
                        sendWhileRunningQueueDefault = true,
                        slashHighlightEnabled = false,
                    ),
                    actions = ChatComposerActions(
                        onValueChange = { inputText = it },
                        onSend = { submitGroupMessage(GroupDispatchMode.QUEUE) },
                        onSendFollowUp = { submitGroupMessage(GroupDispatchMode.STEER) },
                        onStop = {
                            scope.launch {
                                actionError = null
                                runCatching { coordinator?.stopGroup(group.id, cancelQueued = false) }
                                    .onFailure { err -> actionError = err.message ?: "Stop failed" }
                            }
                        },
                        onModelChange = {},
                        onProviderChange = {},
                        onThinkingLevelChange = {},
                        onClearQuote = { quotedMessage = null },
                        onPickAttachment = { attachmentSheetOpen = true },
                        onRemoveAttachment = { id ->
                            val removed = pendingAttachments.firstOrNull { it.id == id }
                            pendingAttachments = pendingAttachments.filterNot { it.id == id }
                            if (removed != null) {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { attachmentStore.delete(removed, groupAttachmentRoot) }
                                }
                            }
                        },
                        onOpenAttachment = { ref ->
                            previewAttachment = ref to attachmentStore.file(ref, groupAttachmentRoot)
                        },
                        onManageProviders = {},
                        onRemoveQueued = {},
                        onSendQueued = {},
                        onModelsOpenChange = {},
                        onOpenPluginPage = { _, _ -> },
                        onCursorChange = { cursorPos = it },
                    ),
                    voiceLanguage = voiceLanguage,
                    topSlot = {
                        if (filteredMentions.isNotEmpty() && mentionTrigger != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                filteredMentions.forEach { opt ->
                                    DdPressable(
                                        onClick = {
                                            val next = insertMentionToken(inputText, mentionTrigger, opt)
                                            inputText = next
                                            cursorPos = (mentionTrigger.startIndex + 1 + opt.insertName.length + 1)
                                                .coerceAtMost(next.length)
                                        },
                                        shape = DdShapes.Small,
                                        background = colors.surface,
                                        modifier = Modifier.border(0.5.dp, colors.hairline, DdShapes.Small),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            BotAvatar(workspace = opt.workspace, size = 18.dp)
                                            Text(
                                                text = opt.label,
                                                style = DdType.bodySmall.copy(fontSize = 12.5.sp),
                                                color = colors.ink,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (queuedItems.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.wash)
                                    .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { queueTrayOpen = !queueTrayOpen },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.group_queue_tray_title, queuedItems.size),
                                        style = DdType.micro.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkSecondary,
                                    )
                                    DdIcon(
                                        icon = if (queueTrayOpen) DdIcons.ChevronDown else DdIcons.ChevronRight,
                                        tint = colors.inkTertiary,
                                        size = 14.dp,
                                    )
                                }
                                if (queueTrayOpen) {
                                    queuedItems.forEach { (qMsg, qReply) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(colors.surface)
                                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "@${qReply.botName}",
                                                style = DdType.micro.copy(fontWeight = FontWeight.Medium),
                                                color = colors.accent,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = qMsg.text.ifBlank {
                                                    if (qMsg.images.isNotEmpty()) {
                                                        stringResource(R.string.group_image_placeholder)
                                                    } else {
                                                        stringResource(R.string.group_file_placeholder)
                                                    }
                                                },
                                                style = DdType.micro,
                                                color = colors.inkSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            DdTextAction(
                                                text = stringResource(R.string.group_queue_promote),
                                                color = colors.accent,
                                                onClick = {
                                                    scope.launch {
                                                        actionError = null
                                                        runCatching {
                                                            coordinator?.promoteQueuedReply(group.id, qMsg.id, qReply.botRef)
                                                        }.onFailure { err ->
                                                            actionError = err.message ?: "Promote failed"
                                                        }
                                                    }
                                                },
                                            )
                                            DdTextAction(
                                                text = stringResource(R.string.group_queue_edit_back),
                                                color = colors.inkSecondary,
                                                onClick = {
                                                    scope.launch {
                                                        actionError = null
                                                        runCatching {
                                                            coordinator?.cancelQueuedReply(group.id, qMsg.id, qReply.botRef)
                                                        }.onSuccess {
                                                            if (qMsg.text.isNotBlank()) {
                                                                inputText = qMsg.text
                                                                cursorPos = qMsg.text.length
                                                            }
                                                        }.onFailure { err ->
                                                            actionError = err.message ?: "Edit failed"
                                                        }
                                                    }
                                                },
                                            )
                                            DdTextAction(
                                                text = stringResource(R.string.group_queue_cancel),
                                                color = colors.inkTertiary,
                                                onClick = {
                                                    scope.launch {
                                                        actionError = null
                                                        runCatching {
                                                            coordinator?.cancelQueuedReply(group.id, qMsg.id, qReply.botRef)
                                                        }.onFailure { err ->
                                                            actionError = err.message ?: "Cancel failed"
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (group.memberBotRefs.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (parsedTargetRefs.isEmpty()) {
                                    Text(
                                        text = if (group.memberBotRefs.size == 1) {
                                            stringResource(R.string.group_target_all_one)
                                        } else {
                                            stringResource(R.string.group_target_all, group.memberBotRefs.size)
                                        },
                                        style = DdType.micro,
                                        color = colors.inkTertiary,
                                        maxLines = 1,
                                    )
                                } else {
                                    parsedTargetRefs.forEach { ref ->
                                        val opt = mentionOptionByRef[ref]
                                        val handle = opt?.insertName ?: ref.substringAfterLast(':', ref)
                                        Row(
                                            modifier = Modifier.clickable {
                                                val next = inputText
                                                    .replace(Regex("@${Regex.escape(handle)}\\s*", RegexOption.IGNORE_CASE), "")
                                                    .trimStart()
                                                inputText = next
                                                cursorPos = next.length
                                            },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = "@$handle ×",
                                                style = DdType.micro.copy(fontWeight = FontWeight.Medium),
                                                color = colors.accent,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }

    if (attachmentSheetOpen) {
        AttachmentSourceSheet(
            onDismiss = { attachmentSheetOpen = false },
            onPick = { source ->
                attachmentSheetOpen = false
                when (source) {
                    AttachmentSource.IMAGE -> attachmentPickers.pickImages()
                    AttachmentSource.FILE -> attachmentPickers.pickFiles()
                    AttachmentSource.CAMERA -> cameraSheetOpen = true
                }
            },
        )
    }

    if (cameraSheetOpen) {
        CameraCaptureSheet(
            onDismiss = { cameraSheetOpen = false },
            onCaptured = { uri ->
                cameraSheetOpen = false
                attachUri(uri)
            },
        )
    }

    previewAttachment?.let { (ref, file) ->
        AttachmentPreviewDialog(
            attachment = ref,
            file = file,
            onDismiss = { previewAttachment = null },
            onShare = {
                scope.launch {
                    runCatching {
                        shareResolvedAttachment(
                            context = context,
                            attachmentStore = attachmentStore,
                            ref = ref,
                            root = groupAttachmentRoot,
                            shareTitle = shareChooserTitle,
                            shareFailedMessage = shareFailedMessage,
                            exportDone = exportDone,
                            exportDonePathFormat = exportDonePathFormat,
                        )
                    }.onFailure {
                        Toast.makeText(context, shareFailedMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (membersSheetOpen) {
        DdSheet(onDismiss = { membersSheetOpen = false }) {
            DdSheetHeader(
                title = stringResource(R.string.group_members),
                onClose = { membersSheetOpen = false },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (memberWorkspaces.isEmpty()) {
                    Text(
                        text = stringResource(R.string.group_empty_members),
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                        modifier = Modifier.padding(horizontal = DdSpacing.Sm, vertical = DdSpacing.Md),
                    )
                } else {
                    memberWorkspaces.forEach { ws ->
                        val remote = ws.remote
                        val online = remote == null || (relayState == RelayLiveState.Online && remote.online)
                        val devLabel = resolveGroupDeviceLabel(
                            bot = ws,
                            fallbackDeviceId = remote?.deviceId ?: selfDeviceId,
                            localDeviceName = localDeviceName,
                            remoteDeviceNames = remoteDeviceNames,
                        )
                        DdPressable(
                            onClick = {
                                membersSheetOpen = false
                                onOpenMemberBot(ws.id, group.id)
                            },
                            shape = DdShapes.Medium,
                            background = colors.wash.copy(alpha = 0.65f),
                            contentDescription = ws.name,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BotAvatar(workspace = ws, size = 34.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = ws.name,
                                        style = DdType.label.copy(fontWeight = FontWeight.Medium),
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (devLabel.isNotBlank()) {
                                        Text(
                                            text = devLabel,
                                            style = DdType.micro,
                                            color = colors.inkTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (online) Color(0xFF22C55E) else Color(0xFFEF4444)),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(DdSpacing.Lg))
            }
        }
    }

    forwardTarget?.let { (sourceReply, forwardedText) ->
        val otherMembers = remember(mentionOptions, sourceReply.botRef) {
            mentionOptions.filter { it.ref != sourceReply.botRef }
        }
        val sourceBotName = workspaceByRef[sourceReply.botRef]?.name ?: sourceReply.botName
        val applyForward: (List<GroupMentionOption>) -> Unit = { targets ->
            val prefix = resources.getString(R.string.group_forward_prefix, sourceBotName)
            val snippet = forwardedText.trim().take(600)
            quotedMessage = QuotedMessage(
                sourceReply.messageId.hashCode().toLong(),
                "[$prefix]\n$snippet",
            )
            val handles = targets.joinToString(" ") { "@${it.insertName}" }
            inputText = if (handles.isNotBlank()) "$handles " else ""
            cursorPos = inputText.length
            forwardTarget = null
        }
        DdSheet(onDismiss = { forwardTarget = null }) {
            DdSheetHeader(
                title = stringResource(R.string.group_forward_to),
                onClose = { forwardTarget = null },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (otherMembers.size >= 2) {
                    DdPressable(
                        onClick = { applyForward(otherMembers) },
                        shape = DdShapes.Medium,
                        background = colors.accentSoft,
                        contentDescription = stringResource(R.string.group_forward_all_others),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DdIcon(
                                icon = DdIcons.Share,
                                tint = colors.accent,
                                size = 18.dp,
                            )
                            Text(
                                text = stringResource(R.string.group_forward_all_others),
                                style = DdType.label.copy(fontWeight = FontWeight.Medium),
                                color = colors.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                otherMembers.forEach { opt ->
                    val ws = opt.workspace
                    val devLabel = resolveGroupDeviceLabel(
                        bot = ws,
                        fallbackDeviceId = ws.remote?.deviceId ?: selfDeviceId,
                        localDeviceName = localDeviceName,
                        remoteDeviceNames = remoteDeviceNames,
                    )
                    DdPressable(
                        onClick = { applyForward(listOf(opt)) },
                        shape = DdShapes.Medium,
                        background = colors.wash.copy(alpha = 0.65f),
                        contentDescription = opt.label,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BotAvatar(workspace = ws, size = 34.dp)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = ws.name,
                                    style = DdType.label.copy(fontWeight = FontWeight.Medium),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (devLabel.isNotBlank()) {
                                    Text(
                                        text = devLabel,
                                        style = DdType.micro,
                                        color = colors.inkTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(DdSpacing.Lg))
        }
    }
}

@Composable
internal fun GroupFeedMessageItem(
    groupId: String,
    message: GroupMessage,
    workspaceByRef: Map<String, RuntimeWorkspace>,
    streamingTextByKey: Map<String, String>,
    attachmentProgressByKey: Map<String, GroupRuntimeEvent.AttachmentTransferProgress>,
    downloadingAttachmentId: String?,
    selfDeviceId: String,
    localDeviceName: String,
    remoteDeviceNames: Map<String, String>,
    relayState: RelayLiveState,
    remoteTransport: RemoteAgentTransport,
    remoteArtifactClient: RemoteArtifactClient,
    remoteFileClient: RemoteFileClient?,
    attachmentRoot: File,
    onOpenAttachment: (GroupAttachmentMeta) -> Unit,
    onOpenBot: (botRef: String) -> Unit,
    onRetry: (botRef: String) -> Unit,
    onStopReply: (botRef: String) -> Unit,
    onPromoteQueued: (botRef: String) -> Unit,
    onCancelQueued: (botRef: String) -> Unit,
    onQuote: (String) -> Unit,
    availableMentionRefs: Set<String>,
    onForwardReply: (GroupReply, String) -> Unit,
    onPreviewImage: (GroupMessageImage, Int) -> Unit,
    onAnswerQuestion: (botRef: String, requestId: String, answers: List<QuestionAnswer>) -> Unit,
    onOpenFile: (String) -> Unit,
) {
    val colors = soraColors()
    val yesterdayLabel = stringResource(R.string.relative_yesterday)
    val userTimeText = remember(message.createdAt, yesterdayLabel) {
        formatCompactRelativeTimestamp(message.createdAt, yesterdayLabel)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            val userBubbleShape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomEnd = 4.dp,
                bottomStart = 18.dp,
            )
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 310.dp)
                        .clip(userBubbleShape)
                        .background(colors.userBubble)
                        .border(0.75.dp, colors.userBubbleBorder, userBubbleShape)
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!message.isBroadcast && message.targetBotRefs.isNotEmpty()) {
                        val names = message.targetBotRefs.joinToString(" ") { ref ->
                            "@${workspaceByRef[ref]?.name ?: ref.substringAfterLast(':', ref)}"
                        }
                        Text(
                            text = names,
                            style = DdType.micro,
                            color = colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.accentSoft)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (message.images.isNotEmpty()) {
                        val imagePreviewDesc = stringResource(R.string.group_image_preview)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            message.images.forEachIndexed { index, img ->
                                val bmp by produceState<ImageBitmap?>(initialValue = null, img.data) {
                                    value = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val bytes = Base64.decode(img.data, Base64.DEFAULT)
                                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                        }.getOrNull()
                                    }
                                }
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp!!,
                                        contentDescription = img.name ?: imagePreviewDesc,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onPreviewImage(img, index) },
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }
                        }
                    }
                if (message.attachments.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        message.attachments.forEach { att ->
                            val progressPrefix = "${message.id}:${att.id}:"
                            val entries = attachmentProgressByKey.entries
                                .filter { it.key.startsWith(progressPrefix) }
                                .map { it.value }
                            val staging = entries.firstOrNull { it.status == "staging" }
                            val failed = entries.firstOrNull { it.status == "error" }
                            val fraction = if (staging != null && staging.total > 0L) {
                                (staging.transferred.toFloat() / staging.total.toFloat()).coerceIn(0.08f, 1f)
                            } else {
                                0f
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(colors.surface.copy(alpha = 0.8f))
                                    .border(0.5.dp, colors.hairline, RoundedCornerShape(9.dp))
                                    .clickable { onOpenAttachment(att) }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    DdIcon(
                                        icon = DdIcons.File,
                                        size = 14.dp,
                                        tint = colors.inkSecondary,
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = att.name,
                                            style = DdType.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = colors.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = formatGroupBytes(att.size),
                                            style = DdType.micro,
                                            color = colors.inkTertiary,
                                            maxLines = 1,
                                        )
                                    }
                                    if (downloadingAttachmentId == att.id) {
                                        DdSpinner(size = 13.dp, color = colors.accent)
                                    } else {
                                        DdIcon(
                                            icon = DdIcons.Download,
                                            size = 14.dp,
                                            tint = colors.inkTertiary,
                                        )
                                    }
                                }
                                if (staging != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(2.dp)
                                            .clip(CircleShape)
                                            .background(colors.hairline),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(fraction)
                                                .height(2.dp)
                                                .background(colors.accent),
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.group_attachment_staging),
                                        style = DdType.micro,
                                        color = colors.inkTertiary,
                                    )
                                }
                                if (failed != null) {
                                    Text(
                                        text = stringResource(R.string.group_attachment_failed),
                                        style = DdType.micro,
                                        color = Color(0xFFDC2626),
                                    )
                                }
                            }
                        }
                    }
                }
                    if (message.text.isNotBlank()) {
                        Text(
                            text = message.text,
                            style = DdType.body,
                            color = colors.ink,
                        )
                    }
                }
                if (userTimeText != null) {
                    Text(
                        text = userTimeText,
                        style = DdType.micro.copy(fontSize = 11.sp),
                        color = colors.inkTertiary,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                }
            }
        }

        message.replies.forEach { reply ->
            GroupReplyCard(
                groupId = groupId,
                reply = reply,
                bot = workspaceByRef[reply.botRef],
                streamText = streamingTextByKey["${message.id}|${reply.botRef}|a${reply.attempt}"],
                selfDeviceId = selfDeviceId,
                localDeviceName = localDeviceName,
                remoteDeviceNames = remoteDeviceNames,
                relayState = relayState,
                remoteTransport = remoteTransport,
                remoteArtifactClient = remoteArtifactClient,
                remoteFileClient = remoteFileClient,
                attachmentRoot = attachmentRoot,
                canForward = availableMentionRefs.any { it != reply.botRef },
                onOpenBot = { onOpenBot(reply.botRef) },
                onRetry = { onRetry(reply.botRef) },
                onStopReply = { onStopReply(reply.botRef) },
                onPromoteQueued = { onPromoteQueued(reply.botRef) },
                onCancelQueued = { onCancelQueued(reply.botRef) },
                onQuote = onQuote,
                onForward = { forwardedText -> onForwardReply(reply, forwardedText) },
                onAnswerQuestion = { requestId, answers -> onAnswerQuestion(reply.botRef, requestId, answers) },
                onOpenFile = onOpenFile,
            )
        }
    }
}

private fun resolveGroupDeviceLabel(
    bot: RuntimeWorkspace?,
    fallbackDeviceId: String,
    localDeviceName: String,
    remoteDeviceNames: Map<String, String>,
): String {
    val remote = bot?.remote
    val devId = remote?.deviceId ?: fallbackDeviceId
    val remoteName = remote?.deviceName?.trim().orEmpty().ifEmpty { remoteDeviceNames[devId]?.trim().orEmpty() }
    if (remoteName.isNotEmpty() &&
        remoteName != "local" &&
        remoteName != devId &&
        remoteName != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID
    ) {
        return remoteName
    }
    if (remote == null && bot != null) {
        val localClean = localDeviceName.trim()
        if (localClean.isNotEmpty() && localClean != "local" && localClean != SuperRuntime.DEFAULT_LOCAL_DEVICE_ID) {
            return localClean
        }
    }
    return ""
}

@Composable
private fun GroupReplyCard(
    groupId: String,
    reply: GroupReply,
    bot: RuntimeWorkspace?,
    streamText: String?,
    selfDeviceId: String,
    localDeviceName: String,
    remoteDeviceNames: Map<String, String>,
    relayState: RelayLiveState,
    remoteTransport: RemoteAgentTransport,
    remoteArtifactClient: RemoteArtifactClient,
    remoteFileClient: RemoteFileClient?,
    attachmentRoot: File,
    canForward: Boolean,
    onOpenBot: () -> Unit,
    onRetry: () -> Unit,
    onStopReply: () -> Unit,
    onPromoteQueued: () -> Unit,
    onCancelQueued: () -> Unit,
    onQuote: (String) -> Unit,
    onForward: (String) -> Unit,
    onAnswerQuestion: (requestId: String, answers: List<QuestionAnswer>) -> Unit,
    onOpenFile: (String) -> Unit,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val yesterdayLabel = stringResource(R.string.relative_yesterday)
    val replyTimeText = remember(reply.updatedAt, yesterdayLabel) {
        formatCompactRelativeTimestamp(reply.updatedAt, yesterdayLabel)
    }
    val displayText = if (streamText != null && streamText.length > reply.text.length) {
        streamText
    } else {
        reply.text
    }
    var copied by remember(reply.messageId, reply.botRef, displayText) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }
    val localizedError = if (reply.error == "Interrupted by restart") {
        stringResource(R.string.group_aborted_on_restart)
    } else {
        reply.error
    }
    val hasBubbleContent = !localizedError.isNullOrBlank() ||
        displayText.isNotBlank() ||
        reply.cards.isNotEmpty() ||
        reply.pendingQuestion != null
    val isWaitingInProgress = reply.status == GroupReplyStatus.PENDING ||
        reply.status == GroupReplyStatus.QUEUED ||
        reply.status == GroupReplyStatus.RUNNING
    val stageLabel = when (reply.stage) {
        "contacting" -> stringResource(R.string.group_stage_contacting)
        "queued" -> stringResource(R.string.group_stage_queued)
        "thinking" -> stringResource(R.string.group_stage_thinking)
        "reading" -> stringResource(R.string.group_stage_reading)
        "editing" -> stringResource(R.string.group_stage_editing)
        "running" -> stringResource(R.string.group_stage_running)
        "searching" -> stringResource(R.string.group_stage_searching)
        "responding" -> stringResource(R.string.group_stage_responding)
        else -> when (reply.status) {
            GroupReplyStatus.QUEUED -> stringResource(R.string.group_stage_queued)
            GroupReplyStatus.PENDING -> stringResource(R.string.group_stage_contacting)
            else -> stringResource(R.string.group_stage_thinking)
        }
    }
    val statusLabel = when (reply.status) {
        GroupReplyStatus.QUEUED -> if (hasBubbleContent) stringResource(R.string.group_status_queued) else null
        GroupReplyStatus.RUNNING, GroupReplyStatus.PENDING ->
            if (hasBubbleContent) stringResource(R.string.group_status_running) else null
        GroupReplyStatus.OFFLINE -> stringResource(R.string.group_status_offline)
        GroupReplyStatus.ERROR -> stringResource(R.string.group_status_error)
        GroupReplyStatus.ABORTED -> stringResource(R.string.group_status_aborted)
        GroupReplyStatus.DONE -> null
    }
    val canRetry = reply.status == GroupReplyStatus.OFFLINE ||
        reply.status == GroupReplyStatus.ERROR ||
        reply.status == GroupReplyStatus.ABORTED
    val displayName = bot?.name ?: reply.botName
    val deviceLabel = resolveGroupDeviceLabel(
        bot = bot,
        fallbackDeviceId = reply.deviceId.ifBlank { selfDeviceId },
        localDeviceName = localDeviceName,
        remoteDeviceNames = remoteDeviceNames,
    )
    val botRemote = bot?.remote
    val effectiveRemoteDeviceId = botRemote?.deviceId
        ?: reply.deviceId.takeIf { it.isNotBlank() && it != selfDeviceId && it != "local" }
    val effectiveRemoteBotId = botRemote?.botId
        ?: reply.botRef.substringAfterLast(':', "").takeIf { it.isNotBlank() }
    val remoteContext = if (effectiveRemoteDeviceId != null && effectiveRemoteBotId != null) {
        rememberRemotePresentContext(
            deviceId = effectiveRemoteDeviceId,
            deviceName = botRemote?.deviceName ?: remoteDeviceNames[effectiveRemoteDeviceId] ?: effectiveRemoteDeviceId,
            botId = effectiveRemoteBotId,
            attachmentRoot = attachmentRoot,
            isRemoteOnline = botRemote?.online ?: true,
            relayState = relayState,
            remoteTransport = remoteTransport,
            remoteArtifactClient = remoteArtifactClient,
            remoteFileClient = remoteFileClient,
        )
    } else {
        null
    }

    val replyBubbleShape = RoundedCornerShape(
        topStart = 4.dp,
        topEnd = 18.dp,
        bottomEnd = 18.dp,
        bottomStart = 18.dp,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(11.dp))
                .clickable(enabled = bot != null, onClick = onOpenBot),
        ) {
            if (bot != null) {
                BotAvatar(workspace = bot, size = 32.dp)
            } else {
                BotAvatar(
                    name = displayName,
                    avatar = reply.botAvatar,
                    size = 32.dp,
                    isHome = SuperRuntime.parseCanonicalBotRef(reply.botRef)?.second == "home",
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = bot != null, onClick = onOpenBot),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = displayName,
                        style = DdType.label.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (deviceLabel.isNotBlank()) {
                        Text(
                            text = "· $deviceLabel",
                            style = DdType.micro.copy(fontSize = 11.5.sp),
                            color = colors.inkTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (statusLabel != null) {
                    Text(
                        text = statusLabel,
                        style = DdType.micro.copy(fontSize = 11.5.sp),
                        color = when (reply.status) {
                            GroupReplyStatus.ERROR -> colors.danger
                            GroupReplyStatus.RUNNING, GroupReplyStatus.PENDING -> colors.accent
                            else -> colors.inkTertiary
                        },
                    )
                }
                if (replyTimeText != null) {
                    Text(
                        text = replyTimeText,
                        style = DdType.micro.copy(fontSize = 11.sp),
                        color = colors.inkTertiary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (canRetry) {
                    DdTextAction(
                        text = stringResource(R.string.group_retry),
                        onClick = onRetry,
                    )
                }
                if (hasBubbleContent && reply.status == GroupReplyStatus.RUNNING) {
                    DdPressable(
                        onClick = onStopReply,
                        shape = RoundedCornerShape(5.dp),
                        contentDescription = stringResource(R.string.group_stop_one),
                        modifier = Modifier.size(22.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(colors.inkTertiary),
                        )
                    }
                }
                if (displayText.isNotBlank()) {
                    DdIconButton(
                        icon = if (copied) DdIcons.Check else DdIcons.Copy,
                        onClick = {
                            if (copyToClipboard(context, displayText.trim())) {
                                copied = true
                            }
                        },
                        contentDescription = stringResource(R.string.chat_message_copy),
                        size = 24.dp,
                        iconSize = 13.dp,
                        tint = if (copied) colors.accent else colors.inkTertiary,
                    )
                    DdIconButton(
                        icon = DdIcons.Quote,
                        onClick = { onQuote(displayText.take(400)) },
                        contentDescription = stringResource(R.string.group_quote),
                        size = 24.dp,
                        iconSize = 13.dp,
                        tint = colors.inkTertiary,
                    )
                    if (canForward) {
                        DdIconButton(
                            icon = DdIcons.Share,
                            onClick = { onForward(displayText) },
                            contentDescription = stringResource(R.string.group_forward),
                            size = 24.dp,
                            iconSize = 13.dp,
                            tint = colors.inkTertiary,
                        )
                    }
                }
            }

            if (hasBubbleContent) {
                Column(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .widthIn(max = 310.dp)
                        .clip(replyBubbleShape)
                        .background(colors.surface)
                        .border(0.5.dp, colors.hairline.copy(alpha = 0.6f), replyBubbleShape)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!localizedError.isNullOrBlank()) {
                        Text(
                            text = localizedError.orEmpty(),
                            style = DdType.bodySmall,
                            color = if (reply.status == GroupReplyStatus.ABORTED) colors.inkTertiary else colors.danger,
                        )
                    }

                    if (displayText.isNotBlank()) {
                        ChatMarkdown(
                            text = displayText,
                            live = reply.status == GroupReplyStatus.RUNNING,
                            onFileClick = onOpenFile,
                        )
                    }

                    reply.cards.forEach { element ->
                        GroupDeliverableCard(
                            element = element,
                            attachmentRoot = bot?.cwd?.takeIf { it.isNotBlank() }?.let(::File) ?: attachmentRoot,
                            remoteContext = remoteContext,
                            onOpenFile = onOpenFile,
                        )
                    }

                    reply.pendingQuestion?.let { pq ->
                        AskQuestionCard(
                            questions = pq.questions.map { q ->
                                UserQuestion(
                                    id = q.id,
                                    header = q.header,
                                    question = q.question,
                                    options = q.options.map { o -> QuestionOption(o.label, o.description) },
                                    multiSelect = q.multiSelect,
                                )
                            },
                            answers = null,
                            submitted = false,
                            onAnswer = { answers -> onAnswerQuestion(pq.requestId, answers) },
                        )
                    }
                }
            } else if (isWaitingInProgress) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (reply.status == GroupReplyStatus.RUNNING) {
                        ActivityGifIcon(size = 15.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (reply.status == GroupReplyStatus.PENDING) colors.accent else colors.inkTertiary,
                                ),
                        )
                    }
                    Text(
                        text = stageLabel,
                        style = DdType.bodySmall,
                        color = colors.inkSecondary,
                    )
                    if (reply.status == GroupReplyStatus.RUNNING) {
                        DdPressable(
                            onClick = onStopReply,
                            shape = RoundedCornerShape(5.dp),
                            contentDescription = stringResource(R.string.group_stop_one),
                            modifier = Modifier.size(22.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(colors.inkTertiary),
                            )
                        }
                    } else if (reply.status == GroupReplyStatus.QUEUED) {
                        DdTextAction(
                            text = stringResource(R.string.group_queue_promote),
                            color = colors.accent,
                            onClick = onPromoteQueued,
                        )
                        DdTextAction(
                            text = stringResource(R.string.group_queue_cancel),
                            color = colors.inkTertiary,
                            onClick = onCancelQueued,
                        )
                    }
                }
            }
        }
    }
}

private fun orderGroupReplies(
    replies: List<GroupReply>,
    targetBotRefs: List<String>,
): List<GroupReply> {
    if (replies.size <= 1) return replies
    val indexByRef = HashMap<String, Int>(targetBotRefs.size)
    targetBotRefs.forEachIndexed { idx, ref -> indexByRef.putIfAbsent(ref, idx) }
    return replies.sortedWith(
        compareBy<GroupReply>(
            { indexByRef[it.botRef] ?: Int.MAX_VALUE },
            { it.botRef },
        ),
    )
}

internal fun mergeGroupMessages(
    existing: List<GroupMessage>,
    incoming: List<GroupMessage>,
): List<GroupMessage> {
    if (incoming.isEmpty()) return existing
    val byId = LinkedHashMap<String, GroupMessage>(existing.size + incoming.size)
    existing.forEach { byId[it.id] = it }
    for (inc in incoming) {
        val prev = byId[inc.id]
        if (prev == null) {
            byId[inc.id] = inc.copy(replies = orderGroupReplies(inc.replies, inc.targetBotRefs))
        } else {
            val byRef = LinkedHashMap<String, GroupReply>(prev.replies.size + inc.replies.size)
            prev.replies.forEach { byRef[it.botRef] = it }
            for (r in inc.replies) {
                val cur = byRef[r.botRef]
                if (cur == null || !shouldKeepCurrentGroupReply(cur, r)) {
                    byRef[r.botRef] = r
                }
            }
            val prevAttsById = prev.attachments.associateBy { it.id }
            val mergedAtts = if (inc.attachments.isNotEmpty()) {
                inc.attachments.map { incAtt ->
                    val prevAtt = prevAttsById[incAtt.id]
                    if (prevAtt == null) incAtt else incAtt.copy(stagedDevices = prevAtt.stagedDevices + incAtt.stagedDevices)
                }
            } else {
                prev.attachments
            }
            byId[inc.id] = inc.copy(
                seq = if (inc.seq > 0L) inc.seq else prev.seq,
                attachments = mergedAtts,
                replies = orderGroupReplies(byRef.values.toList(), inc.targetBotRefs),
            )
        }
    }
    return byId.values.sortedWith(
        compareBy<GroupMessage>({ if (it.seq > 0L) 0 else 1 }, { it.seq }, { it.createdAt }, { it.id }),
    )
}

private fun shouldKeepCurrentGroupReply(cur: GroupReply, incoming: GroupReply): Boolean {
    if (incoming.attempt < cur.attempt) return true
    if (incoming.attempt > cur.attempt) return false
    if (cur.status.isTerminal && !incoming.status.isTerminal) return true
    if (incoming.revision > 0L && cur.revision > 0L) {
        if (incoming.revision != cur.revision) return incoming.revision < cur.revision
        if (cur.status.isTerminal && incoming.status.isTerminal) {
            return cur.text.length > incoming.text.length && incoming.updatedAt <= cur.updatedAt
        }
        return cur.updatedAt > incoming.updatedAt
    }
    if (incoming.revision == 0L && cur.revision > 0L && !incoming.status.isTerminal) return true
    if (cur.status.isTerminal && incoming.status.isTerminal && cur.updatedAt >= incoming.updatedAt) {
        return cur.updatedAt > incoming.updatedAt || cur.text.length > incoming.text.length
    }
    return cur.updatedAt > incoming.updatedAt && !(incoming.status.isTerminal && !cur.status.isTerminal)
}

@Composable
private fun GroupDeliverableCard(
    element: JsonElement,
    attachmentRoot: File,
    remoteContext: io.github.sadami3066.sora.ui.common.chat.RemotePresentContext?,
    onOpenFile: (String) -> Unit,
) {
    val obj = element as? JsonObject
    val payloadObj = obj?.get("payload") as? JsonObject ?: obj
    val presented = remember(payloadObj) {
        payloadObj?.toString()?.let(::parsePresentedItems)
    }
    if (!presented.isNullOrEmpty()) {
        PresentCard(
            items = presented,
            attachmentRoot = attachmentRoot,
            onOpenFile = onOpenFile,
            onShareFile = onOpenFile,
            onOpenMiniapp = {},
            remoteContext = remoteContext,
        )
        return
    }
    val colors = soraColors()
    val title = (payloadObj?.get("title") as? JsonPrimitive)?.contentOrNull
        ?: (obj?.get("text") as? JsonPrimitive)?.contentOrNull
        ?: payloadObj?.toString()
        ?: element.toString()
    if (title.isNotBlank()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.raised)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = title,
                style = DdType.bodySmall,
                color = colors.inkSecondary,
            )
        }
    }
}

internal fun groupFileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun formatGroupBytes(bytes: Long): String {
    if (bytes < 1024L) return "${bytes.coerceAtLeast(0L)} B"
    if (bytes < 1024L * 1024L) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

internal suspend fun resolveGroupAttachmentForPreview(
    att: GroupAttachmentMeta,
    groupAttachmentRoot: File,
    selfDeviceId: String,
    remoteFileClient: RemoteFileClient?,
): Pair<AttachmentRef, File> = withContext(Dispatchers.IO) {
    val safeName = att.name.substringAfterLast('/').substringAfterLast('\\')
        .replace("..", "_")
        .ifBlank { "attachment.bin" }
    val previewRel = "preview/${att.id}_$safeName"
    val previewTarget = File(groupAttachmentRoot, previewRel).apply { parentFile?.mkdirs() }

    if (!previewTarget.isFile || previewTarget.length() <= 0L) {
        val existingLocal = buildList {
            if (att.sourcePath.isNotBlank() && (att.sourceDeviceId == selfDeviceId || File(att.sourcePath).isFile)) {
                add(File(att.sourcePath))
            }
            att.stagedDevices[selfDeviceId]?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        }.firstOrNull { it.isFile && it.canRead() }

        if (existingLocal != null) {
            existingLocal.inputStream().buffered().use { input ->
                previewTarget.outputStream().buffered().use { output -> input.copyTo(output) }
            }
        } else {
            val fileClient = remoteFileClient
                ?: throw IllegalStateException("Remote file client is unavailable")
            val cacheDir = File(groupAttachmentRoot, "cache/${att.id}").apply { mkdirs() }
            val sources = buildList {
                if (att.sourceDeviceId.isNotBlank() && att.sourcePath.isNotBlank()) {
                    add(att.sourceDeviceId to att.sourcePath)
                }
                for ((devId, path) in att.stagedDevices) {
                    if (devId != selfDeviceId && path.isNotBlank()) {
                        add(devId to path)
                    }
                }
            }
            var pulled: File? = null
            var lastErr: String? = null
            for ((devId, remotePath) in sources) {
                when (val res = fileClient.downloadDeviceToCacheFile(devId, remotePath, cacheDir)) {
                    is RemoteFileResult.Ok -> {
                        pulled = res.value
                        break
                    }
                    is RemoteFileResult.Error -> lastErr = res.message
                }
            }
            val src = pulled ?: throw IllegalStateException(lastErr ?: "Attachment file unavailable")
            src.inputStream().buffered().use { input ->
                previewTarget.outputStream().buffered().use { output -> input.copyTo(output) }
            }
        }
    }
    val ref = AttachmentRef(
        id = att.id,
        name = safeName,
        mime = att.mimeType,
        size = previewTarget.length(),
        path = previewRel,
        kind = attachmentKind(att.mimeType, safeName),
    )
    ref to previewTarget
}
