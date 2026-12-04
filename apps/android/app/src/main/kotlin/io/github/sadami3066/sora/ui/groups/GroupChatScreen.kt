package io.github.sadami3066.sora.ui.groups

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.ImageNormalizer
import io.github.sadami3066.sora.data.guessMime
import io.github.sadami3066.sora.data.relay.RelayLiveState
import io.github.sadami3066.sora.design.DdHairline
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.GroupCoordinator
import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteArtifactClient
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupReplyStatus
import io.github.sadami3066.sora.runtime.GroupRuntimeEvent
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.github.sadami3066.sora.runtime.QuestionOption
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.runtime.UserQuestion
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.chat.AskQuestionCard
import io.github.sadami3066.sora.ui.common.chat.ChatMarkdown
import io.github.sadami3066.sora.ui.common.chat.PresentCard
import io.github.sadami3066.sora.ui.common.chat.parsePresentedItems
import io.github.sadami3066.sora.ui.navigation.rememberRemotePresentContext
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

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
    onOpenMemberBot: (workspaceId: String, groupId: String) -> Unit,
    onOpenWorkingDir: ((deviceId: String, path: String) -> Unit)? = null,
    onOpenSettings: (groupId: String) -> Unit,
    onOpenFile: (String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (group == null) {
        DdPageScaffold(
            topBar = {
                DdIconButton(
                    icon = DdIcons.ArrowLeft,
                    onClick = onBack,
                    contentDescription = stringResource(R.string.group_back),
                )
                Text(
                    text = stringResource(R.string.group_section_title),
                    style = DdType.heading,
                    color = colors.ink,
                )
            },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.group_not_found),
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                )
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
    val streamingTextByKey = remember(group.id) { mutableStateMapOf<String, String>() }

    fun streamKey(messageId: String, botRef: String): String = "$messageId|$botRef"

    LaunchedEffect(group.id, coordinator) {
        if (coordinator == null) {
            loadingInitial = false
            return@LaunchedEffect
        }
        loadingInitial = true
        runCatching { coordinator.listMessages(group.id, limit = 40) }
            .onSuccess { page ->
                messages = page.messages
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
                    val exists = messages.any { it.id == event.message.id }
                    messages = if (exists) {
                        messages.map { if (it.id == event.message.id) event.message else it }
                    } else {
                        (messages + event.message).sortedBy { it.seq }
                    }
                }

                is GroupRuntimeEvent.ReplyUpdated -> {
                    if (event.groupId != group.id) return@collect
                    if (event.reply.status.isTerminal) {
                        streamingTextByKey.remove(streamKey(event.messageId, event.reply.botRef))
                    }
                    messages = messages.map { msg ->
                        if (msg.id != event.messageId) {
                            msg
                        } else {
                            val updatedReplies = msg.replies.map { r ->
                                if (r.botRef == event.reply.botRef) event.reply else r
                            }.let { list ->
                                if (list.any { it.botRef == event.reply.botRef }) list else list + event.reply
                            }
                            msg.copy(replies = updatedReplies)
                        }
                    }
                }

                is GroupRuntimeEvent.ReplyTextDelta -> {
                    if (event.groupId != group.id || event.delta.isEmpty()) return@collect
                    val key = streamKey(event.messageId, event.botRef)
                    val base = streamingTextByKey[key]
                        ?: messages.firstOrNull { it.id == event.messageId }
                            ?.replies?.firstOrNull { it.botRef == event.botRef }
                            ?.text
                        ?: ""
                    streamingTextByKey[key] = base + event.delta
                }

                else -> Unit
            }
        }
    }

    var inputText by remember(group.id) { mutableStateOf("") }
    var pendingImages by remember(group.id) { mutableStateOf<List<GroupMessageImage>>(emptyList()) }
    var sending by remember(group.id) { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(4),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val ext = when {
                        mime.contains("png") -> "png"
                        mime.contains("webp") -> "webp"
                        else -> "jpg"
                    }
                    val tmp = File(context.cacheDir, "grp_${UUID.randomUUID()}.$ext")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { out -> input.copyTo(out) }
                        } ?: return@mapNotNull null
                        val normalized = ImageNormalizer.normalize(tmp, mime.ifBlank { guessMime(tmp.name) })
                            ?: return@mapNotNull null
                        GroupMessageImage(
                            data = normalized.data,
                            mimeType = normalized.mimeType,
                            name = tmp.name,
                        )
                    } finally {
                        tmp.delete()
                    }
                }
            }
            if (loaded.isNotEmpty()) {
                pendingImages = pendingImages + loaded
            }
        }
    }

    val mentionTrigger = remember(inputText) { detectMentionTrigger(inputText) }
    val filteredMentions = remember(mentionTrigger, mentionOptions) {
        if (mentionTrigger == null) emptyList() else filterMentionOptions(mentionOptions, mentionTrigger.query)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.group_back),
            )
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
                        text = stringResource(R.string.group_member_count, group.memberBotRefs.size),
                        style = DdType.micro,
                        color = colors.inkTertiary,
                        maxLines = 1,
                    )
                }
            }
            if (memberWorkspaces.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    memberWorkspaces.take(4).forEach { ws ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenMemberBot(ws.id, group.id) }
                                .padding(2.dp),
                        ) {
                            BotAvatar(workspace = ws, size = 24.dp)
                        }
                    }
                }
            }
            group.workingDir?.let { wd ->
                if (onOpenWorkingDir != null) {
                    DdIconButton(
                        icon = DdIcons.Folder,
                        onClick = { onOpenWorkingDir(wd.deviceId, wd.path) },
                        contentDescription = stringResource(R.string.files_title),
                    )
                }
            }
            DdIconButton(
                icon = DdIcons.Settings,
                onClick = { onOpenSettings(group.id) },
                contentDescription = stringResource(R.string.group_settings),
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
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
                                                runCatching { coord.listMessages(group.id, limit = 40, beforeSeq = cursor) }
                                                    .onSuccess { page ->
                                                        val seen = messages.mapTo(HashSet()) { it.id }
                                                        val older = page.messages.filter { it.id !in seen }
                                                        messages = older + messages
                                                        hasMore = page.hasMore
                                                        nextBefore = page.nextBefore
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
                                localDeviceName = localDeviceName,
                                relayState = relayState,
                                remoteTransport = remoteTransport,
                                remoteArtifactClient = remoteArtifactClient,
                                attachmentRoot = File(context.filesDir, "group-artifacts"),
                                onOpenBot = { botRef ->
                                    workspaceByRef[botRef]?.let { onOpenMemberBot(it.id, group.id) }
                                },
                                onRetry = { botRef ->
                                    scope.launch {
                                        coordinator?.retryReply(group.id, msg.id, botRef)
                                    }
                                },
                                onAnswerQuestion = { botRef, requestId, answers ->
                                    scope.launch {
                                        coordinator?.answerReplyQuestion(group.id, msg.id, botRef, requestId, answers)
                                    }
                                },
                                onOpenFile = onOpenFile,
                            )
                        }
                    }
                }
            }

            if (filteredMentions.isNotEmpty() && mentionTrigger != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = DdSpacing.Lg, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    filteredMentions.forEach { opt ->
                        DdPressable(
                            onClick = {
                                inputText = insertMentionToken(inputText, mentionTrigger, opt)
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

            if (pendingImages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = DdSpacing.Lg, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pendingImages.forEachIndexed { idx, img ->
                        val bmp = remember(img.data) {
                            runCatching {
                                val bytes = Base64.decode(img.data, Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                        }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                                .clickable {
                                    pendingImages = pendingImages.filterIndexed { i, _ -> i != idx }
                                },
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = img.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                }
            }

            DdHairline(color = colors.hairline.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DdSpacing.Md, vertical = DdSpacing.Sm),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DdIconButton(
                    icon = DdIcons.Image,
                    onClick = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    contentDescription = stringResource(R.string.group_attach_image),
                )
                DdTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = stringResource(R.string.group_composer_placeholder),
                    singleLine = false,
                    modifier = Modifier.weight(1f).heightIn(max = 120.dp),
                )
                val canSend = (inputText.isNotBlank() || pendingImages.isNotEmpty()) && !sending && coordinator != null
                DdIconButton(
                    icon = DdIcons.ArrowUp,
                    enabled = canSend,
                    tint = if (canSend) colors.accent else colors.inkTertiary,
                    onClick = {
                        val coord = coordinator ?: return@DdIconButton
                        val trimmed = inputText.trim()
                        if (trimmed.isEmpty() && pendingImages.isEmpty()) return@DdIconButton
                        val targets = extractMentionTargets(trimmed, mentionOptions)
                        val imgs = pendingImages
                        inputText = ""
                        pendingImages = emptyList()
                        sending = true
                        scope.launch {
                            runCatching {
                                coord.sendMessage(
                                    groupId = group.id,
                                    text = trimmed,
                                    images = imgs,
                                    targetBotRefs = targets,
                                )
                            }
                            sending = false
                        }
                    },
                    contentDescription = stringResource(R.string.group_send),
                )
            }
        }
    }
}

@Composable
private fun GroupFeedMessageItem(
    groupId: String,
    message: GroupMessage,
    workspaceByRef: Map<String, RuntimeWorkspace>,
    streamingTextByKey: Map<String, String>,
    localDeviceName: String,
    relayState: RelayLiveState,
    remoteTransport: RemoteAgentTransport,
    remoteArtifactClient: RemoteArtifactClient,
    attachmentRoot: File,
    onOpenBot: (botRef: String) -> Unit,
    onRetry: (botRef: String) -> Unit,
    onAnswerQuestion: (botRef: String, requestId: String, answers: List<QuestionAnswer>) -> Unit,
    onOpenFile: (String) -> Unit,
) {
    val colors = soraColors()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Column(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (message.isBroadcast) {
                    Text(
                        text = stringResource(R.string.group_broadcast_tag),
                        style = DdType.micro,
                        color = colors.accent,
                    )
                } else if (message.targetBotRefs.isNotEmpty()) {
                    val names = message.targetBotRefs.joinToString(" ") { ref ->
                        "@${workspaceByRef[ref]?.name ?: ref.substringAfter(':', ref)}"
                    }
                    Text(
                        text = names,
                        style = DdType.micro,
                        color = colors.accent,
                    )
                }
                if (message.images.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        message.images.forEach { img ->
                            val bmp = remember(img.data) {
                                runCatching {
                                    val bytes = Base64.decode(img.data, Base64.DEFAULT)
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                }.getOrNull()
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = img.name,
                                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop,
                                )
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
        }

        message.replies.forEach { reply ->
            GroupReplyCard(
                groupId = groupId,
                reply = reply,
                bot = workspaceByRef[reply.botRef],
                streamText = streamingTextByKey["${message.id}|${reply.botRef}"],
                localDeviceName = localDeviceName,
                relayState = relayState,
                remoteTransport = remoteTransport,
                remoteArtifactClient = remoteArtifactClient,
                attachmentRoot = attachmentRoot,
                onOpenBot = { onOpenBot(reply.botRef) },
                onRetry = { onRetry(reply.botRef) },
                onAnswerQuestion = { requestId, answers -> onAnswerQuestion(reply.botRef, requestId, answers) },
                onOpenFile = onOpenFile,
            )
        }
    }
}

@Composable
private fun GroupReplyCard(
    groupId: String,
    reply: GroupReply,
    bot: RuntimeWorkspace?,
    streamText: String?,
    localDeviceName: String,
    relayState: RelayLiveState,
    remoteTransport: RemoteAgentTransport,
    remoteArtifactClient: RemoteArtifactClient,
    attachmentRoot: File,
    onOpenBot: () -> Unit,
    onRetry: () -> Unit,
    onAnswerQuestion: (requestId: String, answers: List<QuestionAnswer>) -> Unit,
    onOpenFile: (String) -> Unit,
) {
    val colors = soraColors()
    val displayText = if (streamText != null && streamText.length > reply.text.length) {
        streamText
    } else {
        reply.text
    }
    val statusLabel = when (reply.status) {
        GroupReplyStatus.QUEUED -> stringResource(R.string.group_status_queued)
        GroupReplyStatus.RUNNING, GroupReplyStatus.PENDING -> stringResource(R.string.group_status_running)
        GroupReplyStatus.OFFLINE -> stringResource(R.string.group_status_offline)
        GroupReplyStatus.ERROR -> stringResource(R.string.group_status_error)
        GroupReplyStatus.ABORTED -> stringResource(R.string.group_status_aborted)
        GroupReplyStatus.DONE -> null
    }
    val canRetry = reply.status == GroupReplyStatus.OFFLINE || reply.status == GroupReplyStatus.ERROR
    val displayName = bot?.name ?: reply.botName
    val deviceLabel = bot?.remote?.deviceName
        ?: localDeviceName.takeIf { it.isNotBlank() && bot != null && bot.remote == null }
        ?: reply.deviceId
    val botRemote = bot?.remote
    val remoteContext = if (botRemote != null) {
        rememberRemotePresentContext(
            deviceId = botRemote.deviceId,
            deviceName = botRemote.deviceName,
            botId = botRemote.botId,
            attachmentRoot = attachmentRoot,
            isRemoteOnline = botRemote.online,
            relayState = relayState,
            remoteTransport = remoteTransport,
            remoteArtifactClient = remoteArtifactClient,
        )
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(0.5.dp, colors.hairline.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = bot != null, onClick = onOpenBot),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (bot != null) {
                    BotAvatar(workspace = bot, size = 20.dp)
                } else {
                    BotAvatar(name = displayName, avatar = reply.botAvatar, size = 20.dp)
                }
                Text(
                    text = displayName,
                    style = DdType.label.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (deviceLabel.isNotBlank()) {
                    Text(
                        text = deviceLabel,
                        style = DdType.micro,
                        color = colors.inkTertiary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (statusLabel != null) {
                Text(
                    text = statusLabel,
                    style = DdType.micro,
                    color = when (reply.status) {
                        GroupReplyStatus.ERROR -> colors.danger
                        GroupReplyStatus.RUNNING, GroupReplyStatus.PENDING -> colors.accent
                        else -> colors.inkSecondary
                    },
                )
            }
            if (canRetry) {
                DdTextAction(
                    text = stringResource(R.string.group_retry),
                    onClick = onRetry,
                )
            }
        }

        if (!reply.error.isNullOrBlank()) {
            Text(
                text = reply.error.orEmpty(),
                style = DdType.bodySmall,
                color = colors.danger,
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
