package io.github.sadami3066.sora.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdAlpha
import io.github.sadami3066.sora.design.DdHairline
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdMenu
import io.github.sadami3066.sora.design.DdMenuItem
import io.github.sadami3066.sora.design.DdMotion
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.LocalDdMotionEnabled
import io.github.sadami3066.sora.design.LocalDdThemeVisualFamily
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.BotDispatchRecord
import io.github.sadami3066.sora.runtime.BotDispatchStatus
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.AvatarBadge
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.PiBrandMark
import io.github.sadami3066.sora.ui.common.WorkspaceMenuAction
import io.github.sadami3066.sora.ui.common.WorkspaceRowMeta
import io.github.sadami3066.sora.ui.common.resolveSuperModePillStyle
import io.github.sadami3066.sora.ui.common.superModeShimmer
import io.github.sadami3066.sora.ui.common.workspaceMenuActions
import io.github.sadami3066.sora.ui.common.workspaceRowMeta

internal sealed interface DrawerEntry {
    val key: String

    data object WorkspacesHeader : DrawerEntry {
        override val key: String = "workspaces_header"
    }

    data class RemoteDeviceHeader(
        val deviceId: String,
        val deviceName: String,
        val online: Boolean,
        val expanded: Boolean,
        val canCreateBot: Boolean,
        val devicePlatform: String = "",
    ) : DrawerEntry {
        override val key: String = "remote_device_$deviceId"
    }

    data class WorkspaceEntry(val workspace: RuntimeWorkspace, val first: Boolean) : DrawerEntry {
        override val key: String = "workspace_${workspace.id}"
    }
}

internal fun buildDrawerEntries(
    workspaces: List<RuntimeWorkspace>,
    relayOnline: Boolean = true,
    collapsedOnlineRemoteDeviceIds: Set<String> = emptySet(),
    expandedOfflineRemoteDeviceIds: Set<String> = emptySet(),
    canCreateRemoteBotDeviceIds: Set<String> = emptySet(),
): List<DrawerEntry> = buildList {
    val localWorkspaces = workspaces.filter { it.remote == null }
    val remoteWorkspaces = workspaces.filter { it.remote != null }
    add(DrawerEntry.WorkspacesHeader)
    localWorkspaces.forEachIndexed { index, workspace ->
        add(DrawerEntry.WorkspaceEntry(workspace = workspace, first = index == 0))
    }
    data class RemoteGroup(
        val deviceId: String,
        val deviceName: String,
        val devicePlatform: String,
        val online: Boolean,
        val bots: List<RuntimeWorkspace>,
    )
    val remoteGroups = remoteWorkspaces
        .groupBy { it.remote!!.deviceId }
        .entries
        .map { (deviceId, bots) ->
            val name = bots.firstNotNullOfOrNull { bot ->
                bot.remote?.deviceName?.takeIf { it.isNotBlank() }
            } ?: deviceId
            val platform = bots.firstNotNullOfOrNull { bot ->
                bot.remote?.devicePlatform?.takeIf { it.isNotBlank() }
            }.orEmpty()
            val groupOnline = relayOnline && bots.any { it.remote?.online == true }
            RemoteGroup(
                deviceId = deviceId,
                deviceName = name,
                devicePlatform = platform,
                online = groupOnline,
                bots = bots,
            )
        }
        .sortedWith(
            compareByDescending<RemoteGroup> { it.online }
                .thenBy { it.deviceName.lowercase() }
                .thenBy { it.deviceId },
        )
    remoteGroups.forEach { group ->
        val expanded = if (group.online) {
            group.deviceId !in collapsedOnlineRemoteDeviceIds
        } else {
            group.deviceId in expandedOfflineRemoteDeviceIds
        }
        val canCreateBot = group.online && group.deviceId in canCreateRemoteBotDeviceIds
        add(
            DrawerEntry.RemoteDeviceHeader(
                deviceId = group.deviceId,
                deviceName = group.deviceName,
                online = group.online,
                expanded = expanded,
                canCreateBot = canCreateBot,
                devicePlatform = group.devicePlatform,
            ),
        )
        if (!expanded) return@forEach
        group.bots.forEachIndexed { index, workspace ->
            add(DrawerEntry.WorkspaceEntry(workspace = workspace, first = index == 0))
        }
    }
}

@Composable
fun SoraDrawer(
    workspaces: List<RuntimeWorkspace>,
    activeWorkspaceId: String,
    isSoraActive: Boolean,
    pinnedWorkspaceIds: Set<String>,
    busyBotIds: Set<String>,
    timerBotIds: Set<String>,
    jobBotIds: Set<String>,
    userName: String,
    avatar: ImageBitmap?,
    onSelectSora: () -> Unit,
    onOpenSuperTeam: () -> Unit,
    onOpenDispatchedBot: (botId: String, deviceId: String) -> Unit,
    onSelectBot: (String) -> Unit,
    onResetBot: (String) -> Unit,
    onOpenMiniapp: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenTimers: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenRelay: () -> Unit,
    onCreateWorkspace: () -> Unit,
    onCreateWorkspaceForDevice: (String) -> Unit = {},
    onToggleWorkspacePinned: (String) -> Unit,
    onWorkspaceSettings: (String) -> Unit,
    onRenameWorkspace: (String) -> Unit,
    onDeleteWorkspace: (String) -> Unit,
    onSettings: () -> Unit,
    hasUpdate: Boolean = false,
    relayOnline: Boolean = true,
    remoteBotManageWorkspaceIds: Set<String> = emptySet(),
    remoteFilesWorkspaceIds: Set<String> = emptySet(),
    remoteControlsWorkspaceIds: Set<String> = emptySet(),
    remoteCapabilitiesWorkspaceIds: Set<String> = emptySet(),
    canCreateRemoteBotDeviceIds: Set<String> = emptySet(),
    onOpenRemoteFiles: (RuntimeWorkspace) -> Unit = {},
    superBusy: Boolean = false,
    activeDispatches: List<BotDispatchRecord> = emptyList(),
    superBlueprints: List<BotBlueprint> = emptyList(),
    userSubtitle: String = "",
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val orderedWorkspaces = remember(workspaces, pinnedWorkspaceIds) {
        workspaces.filter { it.id in pinnedWorkspaceIds } + workspaces.filterNot { it.id in pinnedWorkspaceIds }
    }
    val expandedDeviceSaver = remember {
        Saver<Set<String>, ArrayList<String>>(
            save = { ArrayList(it) },
            restore = { it.toSet() },
        )
    }
    var collapsedOnlineRemoteDeviceIds by rememberSaveable(stateSaver = expandedDeviceSaver) {
        mutableStateOf(emptySet<String>())
    }
    var expandedOfflineRemoteDeviceIds by rememberSaveable(stateSaver = expandedDeviceSaver) {
        mutableStateOf(emptySet<String>())
    }
    var featuresExpanded by rememberSaveable { mutableStateOf(false) }
    val entries = remember(
        orderedWorkspaces,
        relayOnline,
        collapsedOnlineRemoteDeviceIds,
        expandedOfflineRemoteDeviceIds,
        canCreateRemoteBotDeviceIds,
    ) {
        buildDrawerEntries(
            workspaces = orderedWorkspaces,
            relayOnline = relayOnline,
            collapsedOnlineRemoteDeviceIds = collapsedOnlineRemoteDeviceIds,
            expandedOfflineRemoteDeviceIds = expandedOfflineRemoteDeviceIds,
            canCreateRemoteBotDeviceIds = canCreateRemoteBotDeviceIds,
        )
    }
    val enabledTeamCount = remember(superBlueprints) {
        superBlueprints.count { it.enabledInSuper }
    }

    Column(
        modifier
            .fillMaxHeight()
            .width(304.dp)
            .background(colors.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = DdSpacing.Xxl)
            .testTag("drawer_panel"),
    ) {
        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PiBrandMark(
                size = 30.dp,
                modifier = Modifier.testTag("drawer_brand"),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Sora",
                modifier = Modifier.weight(1f),
                style = DdType.heading,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DdIconButton(
                icon = DdIcons.Plus,
                onClick = onCreateWorkspace,
                contentDescription = stringResource(R.string.workspace_create),
                modifier = Modifier.testTag("drawer_header_create_bot"),
                size = 44.dp,
                iconSize = 19.dp,
                tint = colors.inkSecondary,
            )
        }
        Spacer(Modifier.height(14.dp))
        DrawerSoraEntryCard(
            selected = isSoraActive,
            busy = superBusy,
            activeDispatches = activeDispatches,
            enabledTeamCount = enabledTeamCount,
            onSelectSora = onSelectSora,
            onOpenSuperTeam = onOpenSuperTeam,
            onOpenDispatchedBot = onOpenDispatchedBot,
        )
        Spacer(Modifier.height(DdSpacing.Sm))
        DrawerFeaturesSection(
            expanded = featuresExpanded,
            onToggle = { featuresExpanded = !featuresExpanded },
            onOpenMiniapp = onOpenMiniapp,
            onOpenSkills = onOpenSkills,
            onOpenPlugins = onOpenPlugins,
            onOpenMemory = onOpenMemory,
            onOpenRelay = onOpenRelay,
            onOpenMcp = onOpenMcp,
            onOpenTimers = onOpenTimers,
        )
        Spacer(Modifier.height(DdSpacing.Md))
        DdHairline(color = colors.hairline.copy(alpha = DdAlpha.Hairline))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = DdSpacing.Sm, bottom = DdSpacing.Xs),
        ) {
            items(entries, key = { it.key }) { entry ->
                when (entry) {
                    DrawerEntry.WorkspacesHeader -> DrawerWorkspacesHeader(
                        onCreate = onCreateWorkspace,
                        modifier = Modifier.animateItem(),
                    )

                    is DrawerEntry.RemoteDeviceHeader -> DrawerRemoteDeviceHeaderRow(
                        entry = entry,
                        onToggle = {
                            if (entry.online) {
                                collapsedOnlineRemoteDeviceIds = if (entry.deviceId in collapsedOnlineRemoteDeviceIds) {
                                    collapsedOnlineRemoteDeviceIds - entry.deviceId
                                } else {
                                    collapsedOnlineRemoteDeviceIds + entry.deviceId
                                }
                            } else {
                                expandedOfflineRemoteDeviceIds = if (entry.deviceId in expandedOfflineRemoteDeviceIds) {
                                    expandedOfflineRemoteDeviceIds - entry.deviceId
                                } else {
                                    expandedOfflineRemoteDeviceIds + entry.deviceId
                                }
                            }
                        },
                        onCreateBot = { onCreateWorkspaceForDevice(entry.deviceId) },
                        modifier = Modifier.animateItem(),
                    )

                    is DrawerEntry.WorkspaceEntry -> DrawerWorkspaceRow(
                        workspace = entry.workspace,
                        meta = workspaceRowMeta(entry.workspace),
                        first = entry.first,
                        active = !isSoraActive && entry.workspace.id == activeWorkspaceId,
                        pinned = entry.workspace.id in pinnedWorkspaceIds,
                        busy = entry.workspace.id in busyBotIds,
                        hasTimer = entry.workspace.id in timerBotIds,
                        hasJob = entry.workspace.id in jobBotIds,
                        supportsBotManage = entry.workspace.id in remoteBotManageWorkspaceIds,
                        supportsWorkspaceFiles = entry.workspace.id in remoteFilesWorkspaceIds,
                        supportsBotControls = entry.workspace.id in remoteControlsWorkspaceIds,
                        supportsBotCapabilities = entry.workspace.id in remoteCapabilitiesWorkspaceIds,
                        modifier = Modifier.animateItem(),
                        onClick = { onSelectBot(entry.workspace.id) },
                        onTogglePinned = { onToggleWorkspacePinned(entry.workspace.id) },
                        onResetSession = { onResetBot(entry.workspace.id) },
                        onFiles = { onOpenRemoteFiles(entry.workspace) },
                        onSettings = { onWorkspaceSettings(entry.workspace.id) },
                        onRename = { onRenameWorkspace(entry.workspace.id) },
                        onDelete = { onDeleteWorkspace(entry.workspace.id) },
                    )
                }
            }
        }
        DdHairline(color = colors.hairline.copy(alpha = DdAlpha.Hairline))
        Spacer(Modifier.height(DdSpacing.Sm))
        DrawerAccountRow(
            userName = userName,
            userSubtitle = userSubtitle,
            avatar = avatar,
            hasUpdate = hasUpdate,
            onClick = onSettings,
        )
        Spacer(Modifier.height(DdSpacing.Lg))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrawerSoraEntryCard(
    selected: Boolean,
    busy: Boolean,
    activeDispatches: List<BotDispatchRecord>,
    enabledTeamCount: Int,
    onSelectSora: () -> Unit,
    onOpenSuperTeam: () -> Unit,
    onOpenDispatchedBot: (botId: String, deviceId: String) -> Unit,
) {
    val colors = soraColors()
    val family = LocalDdThemeVisualFamily.current
    val motionEnabled = LocalDdMotionEnabled.current
    val pillStyle = remember(family, colors) { resolveSuperModePillStyle(family, colors) }
    val cardShape = DdShapes.Medium
    val shimmerActive = selected || busy || activeDispatches.isNotEmpty()
    val cardModifier = if (selected) {
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = cardShape,
                ambientColor = pillStyle.glow,
                spotColor = pillStyle.glow,
                clip = false,
            )
            .clip(cardShape)
            .background(Brush.horizontalGradient(pillStyle.gradient))
            .border(0.75.dp, Color.White.copy(alpha = 0.24f), cardShape)
            .superModeShimmer(active = shimmerActive, motionEnabled = motionEnabled)
    } else {
        Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.surface)
            .border(0.75.dp, colors.surfaceRim, cardShape)
    }
    Column(modifier = cardModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("drawer_sora_entry")
                .pointerInput(Unit) { detectTapGestures(onTap = { onSelectSora() }) }
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DdIcon(
                icon = DdIcon(R.drawable.ic_orch_constellation),
                tint = if (selected) Color(0xFFFAFAFC) else colors.accent,
                size = 20.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Sora",
                    style = DdType.label.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = if (selected) Color(0xFFFAFAFC) else colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.super_chat_empty_team_summary, enabledTeamCount),
                    style = DdType.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                    color = if (selected) Color(0xFFFAFAFC).copy(alpha = 0.82f) else colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                DdSpinner(
                    color = if (selected) Color(0xFFFAFAFC) else colors.accent,
                    size = 14.dp,
                    strokeWidth = 1.6.dp,
                )
                Spacer(Modifier.width(4.dp))
            }
            DdIconButton(
                icon = DdIcons.Sparkles,
                onClick = onOpenSuperTeam,
                contentDescription = stringResource(R.string.super_drawer_team),
                modifier = Modifier.testTag("drawer_super_team"),
                size = 40.dp,
                iconSize = 16.dp,
                tint = if (selected) Color(0xFFFAFAFC) else colors.inkSecondary,
            )
        }
        if (activeDispatches.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                activeDispatches.forEach { dispatch ->
                    val statusTint = when (dispatch.status) {
                        BotDispatchStatus.WAITING_INPUT -> colors.signal
                        BotDispatchStatus.STALLED -> colors.warning
                        BotDispatchStatus.QUEUED -> colors.warning
                        BotDispatchStatus.RUNNING -> if (selected) Color(0xFFFAFAFC) else colors.accent
                    }
                    DdPressable(
                        onClick = { onOpenDispatchedBot(dispatch.botId, dispatch.deviceId) },
                        modifier = Modifier.testTag("drawer_dispatch_${dispatch.dispatchId}"),
                        shape = RoundedCornerShape(999.dp),
                        background = if (selected) {
                            Color.Black.copy(alpha = 0.18f)
                        } else {
                            colors.wash
                        },
                        contentDescription = dispatch.botName,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (dispatch.status == BotDispatchStatus.RUNNING) {
                                DdSpinner(
                                    color = statusTint,
                                    size = 10.dp,
                                    strokeWidth = 1.3.dp,
                                )
                            } else {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(statusTint),
                                )
                            }
                            Text(
                                text = dispatch.botName,
                                style = DdType.micro.copy(fontSize = 11.5.sp),
                                color = if (selected) Color(0xFFFAFAFC) else colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerWorkspacesHeader(
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.workspace_section),
            modifier = Modifier.weight(1f),
            style = DdType.chip,
            color = colors.inkTertiary,
            maxLines = 1,
        )
        DdPressable(
            onClick = onCreate,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .padding(end = DdSpacing.Xs)
                .testTag("drawer_workspace_create"),
            shape = DdShapes.Small,
            contentDescription = stringResource(R.string.drawer_workspace_create_short),
        ) {
            Text(
                text = stringResource(R.string.drawer_workspace_create_short),
                modifier = Modifier.padding(horizontal = DdSpacing.Sm, vertical = 5.dp),
                style = DdType.bodySmall.copy(fontSize = 12.sp),
                color = colors.inkTertiary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun remoteDevicePlatformIcon(platform: String): DdIcon {
    val p = platform.trim().lowercase()
    return when {
        p.contains("mac") || p.contains("darwin") || p.contains("apple") -> DdIcons.Apple
        p.contains("win") -> DdIcons.Windows
        p.contains("android") || p.contains("ios") || p.contains("phone") || p.contains("mobile") -> DdIcons.Mobile
        else -> DdIcons.Desktop
    }
}

@Composable
private fun DrawerRemoteDeviceHeaderRow(
    entry: DrawerEntry.RemoteDeviceHeader,
    onToggle: () -> Unit,
    onCreateBot: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val toggleCd = stringResource(R.string.drawer_remote_device_toggle, entry.deviceName)
    DdPressable(
        onClick = onToggle,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = DdSpacing.Sm)
            .heightIn(min = 44.dp)
            .testTag("drawer_remote_device_${entry.deviceId}"),
        shape = RoundedCornerShape(10.dp),
        contentDescription = toggleCd,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = DdSpacing.Xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DdIcon(
                icon = remoteDevicePlatformIcon(entry.devicePlatform),
                tint = if (entry.online && entry.expanded) colors.inkSecondary else colors.inkTertiary,
                size = 15.dp,
            )
            Spacer(Modifier.width(6.dp))
            if (entry.online) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.success),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = entry.deviceName,
                modifier = Modifier.weight(1f),
                style = DdType.chip,
                color = if (entry.online) colors.inkSecondary else colors.inkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!entry.online) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.drawer_remote_device_offline_badge),
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    softWrap = false,
                )
            } else if (entry.canCreateBot) {
                DdIconButton(
                    icon = DdIcons.Plus,
                    onClick = onCreateBot,
                    contentDescription = stringResource(R.string.drawer_remote_device_add_bot, entry.deviceName),
                    modifier = Modifier.testTag("drawer_remote_device_add_${entry.deviceId}"),
                    size = 44.dp,
                    iconSize = 15.dp,
                    tint = colors.inkTertiary,
                )
            }
        }
    }
}

@Composable
private fun DrawerWorkspaceRow(
    workspace: RuntimeWorkspace,
    meta: WorkspaceRowMeta,
    first: Boolean,
    active: Boolean,
    pinned: Boolean,
    busy: Boolean,
    hasTimer: Boolean,
    hasJob: Boolean,
    supportsBotManage: Boolean,
    supportsWorkspaceFiles: Boolean,
    supportsBotControls: Boolean,
    supportsBotCapabilities: Boolean,
    onClick: () -> Unit,
    onTogglePinned: () -> Unit,
    onResetSession: () -> Unit,
    onFiles: () -> Unit,
    onSettings: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val wash by animateFloatAsState(
        targetValue = if (pressed) 0.05f else 0f,
        animationSpec = if (pressed || !motionEnabled) snap() else tween(DdMotion.PRESS_OUT, easing = DdMotion.EaseOut),
        label = "workspace-row-wash",
    )
    var menuOpen by remember { mutableStateOf(false) }
    val menuActions = workspaceMenuActions(
        workspace = workspace,
        supportsBotManage = supportsBotManage,
        supportsWorkspaceFiles = supportsWorkspaceFiles,
        supportsBotControls = supportsBotControls,
        supportsBotCapabilities = supportsBotCapabilities,
    )
    val timerMark = stringResource(R.string.drawer_session_has_timer)
    val jobMark = stringResource(R.string.drawer_session_has_job)
    Box(modifier.fillMaxWidth().padding(top = if (first) DdSpacing.None else 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) colors.wash else colors.ink.copy(alpha = wash))
                .then(
                    if (meta.selectable) {
                        Modifier.pointerInput(workspace.id) {
                            detectTapGestures(
                                onPress = { offset ->
                                    val press = PressInteraction.Press(offset)
                                    interaction.emit(press)
                                    if (tryAwaitRelease()) {
                                        interaction.emit(PressInteraction.Release(press))
                                    } else {
                                        interaction.emit(PressInteraction.Cancel(press))
                                    }
                                },
                                onTap = { onClick() },
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer { alpha = if (meta.offline) DdAlpha.Disabled else 1f }
                .testTag("workspace_${workspace.id}")
                .padding(start = 10.dp, end = DdSpacing.None),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotAvatar(workspace = workspace, size = 30.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = workspace.name,
                    style = DdType.label.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = when {
                        meta.offline -> colors.inkTertiary
                        active -> colors.accent
                        else -> colors.ink
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sourceDevice = meta.sourceDevice
                if (sourceDevice != null) {
                    Text(
                        text = if (meta.offline) {
                            stringResource(R.string.workspace_remote_offline_annotation, sourceDevice)
                        } else {
                            sourceDevice
                        },
                        style = DdType.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hasTimer || hasJob || busy || pinned) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    if (hasTimer) {
                        DdIcon(
                            icon = DdIcons.Clock,
                            tint = colors.inkTertiary,
                            size = 12.dp,
                            contentDescription = timerMark,
                            modifier = Modifier.testTag("bot_timer_${workspace.id}"),
                        )
                    }
                    if (hasJob) {
                        DdIcon(
                            icon = DdIcons.Terminal,
                            tint = colors.inkTertiary,
                            size = 12.dp,
                            contentDescription = jobMark,
                            modifier = Modifier.testTag("bot_job_${workspace.id}"),
                        )
                    }
                    if (busy) {
                        DdSpinner(
                            modifier = Modifier.testTag("bot_busy_${workspace.id}"),
                            color = colors.accent,
                            size = 12.dp,
                            strokeWidth = 1.5.dp,
                        )
                    } else if (pinned) {
                        DdIcon(
                            icon = DdIcons.Pin,
                            tint = colors.inkTertiary,
                            size = 12.dp,
                        )
                    }
                }
            }
            DdIconButton(
                icon = DdIcons.More,
                onClick = { menuOpen = true },
                contentDescription = stringResource(R.string.drawer_workspace_more),
                modifier = Modifier.testTag("workspace_more_${workspace.id}"),
                size = 44.dp,
                iconSize = 18.dp,
                tint = colors.inkTertiary,
            )
        }
        DdMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            offset = DpOffset(x = 52.dp, y = DdSpacing.None),
            menuWidth = 196.dp,
        ) {
            menuActions.forEach { action ->
                when (action) {
                    WorkspaceMenuAction.RESET_SESSION -> DdMenuItem(
                        text = stringResource(R.string.super_chat_menu_archive),
                        icon = DdIcons.Archive,
                        testTag = "workspace_menu_reset_${workspace.id}",
                        onClick = {
                            menuOpen = false
                            onResetSession()
                        },
                    )

                    WorkspaceMenuAction.FILES -> DdMenuItem(
                        text = stringResource(R.string.drawer_workspace_files),
                        icon = DdIcons.Folder,
                        testTag = "workspace_menu_files_${workspace.id}",
                        onClick = {
                            menuOpen = false
                            onFiles()
                        },
                    )

                    WorkspaceMenuAction.RENAME -> DdMenuItem(
                        text = stringResource(R.string.drawer_action_rename),
                        icon = DdIcons.Compose,
                        testTag = "workspace_menu_rename_${workspace.id}",
                        onClick = {
                            menuOpen = false
                            onRename()
                        },
                    )

                    WorkspaceMenuAction.PIN -> DdMenuItem(
                        text = stringResource(if (pinned) R.string.drawer_action_unpin else R.string.drawer_action_pin),
                        icon = DdIcons.Pin,
                        testTag = "workspace_menu_pin_${workspace.id}",
                        onClick = {
                            menuOpen = false
                            onTogglePinned()
                        },
                    )

                    WorkspaceMenuAction.SETTINGS -> DdMenuItem(
                        text = stringResource(R.string.drawer_workspace_settings),
                        icon = DdIcons.Settings,
                        testTag = "workspace_menu_settings_${workspace.id}",
                        onClick = {
                            menuOpen = false
                            onSettings()
                        },
                    )

                    WorkspaceMenuAction.DELETE -> DdMenuItem(
                        text = stringResource(R.string.drawer_action_delete),
                        icon = DdIcons.Trash,
                        destructive = true,
                        testTag = "workspace_menu_delete_${workspace.id}",
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerFeaturesSection(
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenMiniapp: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenRelay: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenTimers: () -> Unit,
) {
    val colors = soraColors()
    val motionEnabled = LocalDdMotionEnabled.current
    val featuresLabel = stringResource(R.string.drawer_nav_features)
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = if (motionEnabled) tween(180) else snap(),
        label = "drawer_features_chevron",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        DdPressable(
            onClick = onToggle,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .border(0.5.dp, colors.surfaceRim, DdShapes.Medium)
                .testTag("drawer_features_toggle"),
            shape = DdShapes.Medium,
            background = colors.surface,
            contentDescription = featuresLabel,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DdIcon(
                    icon = DdIcons.Apps,
                    tint = colors.inkSecondary,
                    size = 17.dp,
                )
                Text(
                    text = featuresLabel,
                    modifier = Modifier.weight(1f),
                    style = DdType.label.copy(fontSize = 14.sp, lineHeight = 18.sp),
                    color = colors.ink,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                DdIcon(
                    icon = DdIcons.ChevronDown,
                    tint = colors.inkTertiary,
                    size = 15.dp,
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        if (motionEnabled) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(200)) + fadeIn(animationSpec = tween(180)),
                exit = shrinkVertically(animationSpec = tween(180)) + fadeOut(animationSpec = tween(140)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(6.dp))
                    DrawerShortcutsGrid(
                        onOpenMiniapp = onOpenMiniapp,
                        onOpenSkills = onOpenSkills,
                        onOpenPlugins = onOpenPlugins,
                        onOpenMemory = onOpenMemory,
                        onOpenRelay = onOpenRelay,
                        onOpenMcp = onOpenMcp,
                        onOpenTimers = onOpenTimers,
                    )
                }
            }
        } else if (expanded) {
            Spacer(Modifier.height(6.dp))
            DrawerShortcutsGrid(
                onOpenMiniapp = onOpenMiniapp,
                onOpenSkills = onOpenSkills,
                onOpenPlugins = onOpenPlugins,
                onOpenMemory = onOpenMemory,
                onOpenRelay = onOpenRelay,
                onOpenMcp = onOpenMcp,
                onOpenTimers = onOpenTimers,
            )
        }
    }
}

@Composable
private fun DrawerShortcutsGrid(
    onOpenMiniapp: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenRelay: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenTimers: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DrawerShortcutTile(
                icon = DdIcons.Apps,
                label = stringResource(R.string.drawer_nav_miniapp),
                onClick = onOpenMiniapp,
                testTag = "drawer_miniapp",
                modifier = Modifier.weight(1f),
            )
            DrawerShortcutTile(
                icon = DdIcons.Book,
                label = stringResource(R.string.drawer_nav_skills),
                onClick = onOpenSkills,
                testTag = "drawer_skills",
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DrawerShortcutTile(
                icon = DdIcons.Puzzle,
                label = stringResource(R.string.drawer_nav_plugins),
                onClick = onOpenPlugins,
                testTag = "drawer_plugins",
                modifier = Modifier.weight(1f),
            )
            DrawerShortcutTile(
                icon = DdIcons.Brain,
                label = stringResource(R.string.drawer_nav_memory),
                onClick = onOpenMemory,
                testTag = "drawer_memory",
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DrawerShortcutTile(
                icon = DdIcons.Phone,
                label = stringResource(R.string.drawer_nav_relay),
                onClick = onOpenRelay,
                testTag = "drawer_relay",
                modifier = Modifier.weight(1f),
            )
            DrawerShortcutTile(
                icon = DdIcons.Plug,
                label = stringResource(R.string.drawer_nav_mcp),
                onClick = onOpenMcp,
                testTag = "drawer_mcp",
                modifier = Modifier.weight(1f),
            )
        }
        DrawerShortcutTile(
            icon = DdIcons.Clock,
            label = stringResource(R.string.drawer_nav_timer),
            onClick = onOpenTimers,
            testTag = "drawer_timer",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DrawerShortcutTile(
    icon: DdIcon,
    label: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 44.dp)
            .border(0.5.dp, colors.surfaceRim, DdShapes.Medium)
            .testTag(testTag),
        shape = DdShapes.Medium,
        background = colors.surface,
        contentDescription = label,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DdIcon(
                icon = icon,
                tint = colors.inkSecondary,
                size = 17.dp,
            )
            Text(
                text = label,
                style = DdType.label.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                color = colors.ink,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DrawerAccountRow(
    userName: String,
    userSubtitle: String,
    avatar: ImageBitmap?,
    hasUpdate: Boolean,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    val subtitle = userSubtitle.ifBlank { stringResource(R.string.drawer_account_hint) }
    DdPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("drawer_account"),
        shape = DdShapes.Segmented,
        contentDescription = userName,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarBadge(avatar = avatar, name = userName, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = userName,
                    style = DdType.label,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = DdType.micro.copy(letterSpacing = 0.2.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(DdSpacing.Sm))
            Box(Modifier.size(18.dp)) {
                DdIcon(
                    icon = DdIcons.Settings,
                    tint = colors.inkTertiary,
                    size = 16.dp,
                    modifier = Modifier.align(Alignment.Center).testTag("drawer_account_settings"),
                )
                if (hasUpdate) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(6.dp)
                            .background(colors.signal, CircleShape),
                    )
                }
            }
        }
    }
}
