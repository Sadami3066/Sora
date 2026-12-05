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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import io.github.sadami3066.sora.design.DdSheet
import io.github.sadami3066.sora.design.DdSheetHeader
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
import io.github.sadami3066.sora.ui.common.chat.ActivityGifIcon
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
    onOpenDrawer: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (group == null) {
        DdPageScaffold(
            topBar = {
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
    var actionError by remember(group.id) { mutableStateOf<String?>(null) }
    val streamingTextByKey = remember(group.id) { mutableStateMapOf<String, String>() }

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
                                val updatedReplies = msg.replies.map { r ->
                                    if (r.botRef == event.reply.botRef) event.reply else r
                                }.let { list ->
                                    if (list.any { it.botRef == event.reply.botRef }) list else list + event.reply
                                }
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
                    if (!event.runId.isNullOrBlank() && !existingReply?.runId.isNullOrBlank() && existingReply?.runId != event.runId) {
                        return@collect
                    }
                    val key = streamKey(event.messageId, event.botRef, existingReply?.attempt ?: 1)
                    val base = streamingTextByKey[key] ?: existingReply?.text.orEmpty()
                    streamingTextByKey[key] = base + event.delta
                }

                else -> Unit
            }
        }
    }

    var inputText by remember(group.id) { mutableStateOf("") }
    var pendingImages by remember(group.id) { mutableStateOf<List<GroupMessageImage>>(emptyList()) }
    var sending by remember(group.id) { mutableStateOf(false) }
    var membersSheetOpen by remember(group.id) { mutableStateOf(false) }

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
                pendingImages = (pendingImages + loaded).take(4)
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
                val stacked = memberWorkspaces.take(3)
                val clusterWidth = (24 + (stacked.size - 1) * 16).dp
                DdPressable(
                    onClick = { membersSheetOpen = true },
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
                                                        messages = mergeGroupMessages(messages, page.messages)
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
                                        actionError = null
                                        runCatching {
                                            coordinator?.retryReply(group.id, msg.id, botRef)
                                        }.onFailure { err ->
                                            actionError = err.message ?: "Retry failed"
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
                val canSend = (inputText.isNotBlank() || pendingImages.isNotEmpty()) &&
                    !sending &&
                    coordinator != null &&
                    group.memberBotRefs.isNotEmpty()
                DdIconButton(
                    icon = DdIcons.ArrowUp,
                    enabled = canSend,
                    tint = if (canSend) colors.accent else colors.inkTertiary,
                    onClick = {
                        val coord = coordinator ?: return@DdIconButton
                        val trimmed = inputText.trim()
                        if ((trimmed.isEmpty() && pendingImages.isEmpty()) || group.memberBotRefs.isEmpty()) return@DdIconButton
                        val targets = extractMentionTargets(trimmed, mentionOptions)
                        val imgs = pendingImages
                        actionError = null
                        sending = true
                        scope.launch {
                            runCatching {
                                coord.sendMessage(
                                    groupId = group.id,
                                    text = trimmed,
                                    images = imgs,
                                    targetBotRefs = targets,
                                )
                            }.onSuccess {
                                inputText = ""
                                pendingImages = emptyList()
                            }.onFailure { err ->
                                actionError = err.message ?: "Send failed"
                            }
                            sending = false
                        }
                    },
                    contentDescription = stringResource(R.string.group_send),
                )
            }
        }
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
                        val devLabel = remote?.deviceName?.takeIf { it.isNotBlank() }
                            ?: remote?.deviceId
                            ?: localDeviceName.ifBlank { stringResource(R.string.workspace_device_local) }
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
                                    Text(
                                        text = devLabel,
                                        style = DdType.micro,
                                        color = colors.inkTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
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
            val userBubbleShape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomEnd = 4.dp,
                bottomStart = 18.dp,
            )
            Column(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(userBubbleShape)
                    .background(colors.userBubble)
                    .border(0.75.dp, colors.userBubbleBorder, userBubbleShape)
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (message.isBroadcast) {
                    Text(
                        text = stringResource(R.string.group_broadcast_tag),
                        style = DdType.micro,
                        color = colors.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                } else if (message.targetBotRefs.isNotEmpty()) {
                    val names = message.targetBotRefs.joinToString(" ") { ref ->
                        "@${workspaceByRef[ref]?.name ?: ref.substringAfter(':', ref)}"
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
                streamText = streamingTextByKey["${message.id}|${reply.botRef}|a${reply.attempt}"],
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
    val deviceLabel = bot?.remote?.deviceName
        ?: localDeviceName.takeIf { it.isNotBlank() && bot != null && bot.remote == null }
        ?: ""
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
                BotAvatar(name = displayName, avatar = reply.botAvatar, size = 32.dp)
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
                if (canRetry) {
                    DdTextAction(
                        text = stringResource(R.string.group_retry),
                        onClick = onRetry,
                    )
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
                }
            }
        }
    }
}

private fun mergeGroupMessages(
    existing: List<GroupMessage>,
    incoming: List<GroupMessage>,
): List<GroupMessage> {
    if (incoming.isEmpty()) return existing
    val byId = LinkedHashMap<String, GroupMessage>(existing.size + incoming.size)
    existing.forEach { byId[it.id] = it }
    for (inc in incoming) {
        val prev = byId[inc.id]
        if (prev == null) {
            byId[inc.id] = inc
        } else {
            val byRef = LinkedHashMap<String, GroupReply>(prev.replies.size + inc.replies.size)
            prev.replies.forEach { byRef[it.botRef] = it }
            for (r in inc.replies) {
                val cur = byRef[r.botRef]
                if (cur == null || !shouldKeepCurrentGroupReply(cur, r)) {
                    byRef[r.botRef] = r
                }
            }
            byId[inc.id] = inc.copy(
                seq = if (inc.seq > 0L) inc.seq else prev.seq,
                replies = byRef.values.toList(),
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
