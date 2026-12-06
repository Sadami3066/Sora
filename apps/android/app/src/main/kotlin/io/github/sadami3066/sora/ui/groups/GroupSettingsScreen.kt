package io.github.sadami3066.sora.ui.groups

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.relay.DeviceFileSystemHandler
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSectionLabel
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextArea
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.GroupCoordinator
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.files.DeviceFolderPickerSheet
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun GroupSettingsScreen(
    group: ProjectGroup?,
    coordinator: GroupCoordinator?,
    workspaces: List<RuntimeWorkspace>,
    groups: List<ProjectGroup>,
    selfDeviceId: String,
    localDeviceName: String,
    remoteDevices: List<RemoteDeviceSummary>,
    localDeviceFileSystem: DeviceFileSystemHandler? = null,
    remoteFileClient: RemoteFileClient? = null,
    onDisbanded: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = soraColors()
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
                    text = stringResource(R.string.group_settings),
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

    var name by rememberSaveable(group.id) { mutableStateOf(group.name) }
    var brief by rememberSaveable(group.id) { mutableStateOf(group.projectBrief) }
    var wdDeviceId by rememberSaveable(group.id) { mutableStateOf(group.workingDir?.deviceId.orEmpty()) }
    var wdPath by rememberSaveable(group.id) { mutableStateOf(group.workingDir?.path.orEmpty()) }
    var enabledInSuper by remember(group.id) { mutableStateOf(group.enabledInSuper) }
    var lastSavedName by remember(group.id) { mutableStateOf(group.name.trim()) }
    var lastSavedBrief by remember(group.id) { mutableStateOf(group.projectBrief.trim()) }
    var savedHint by remember(group.id) { mutableStateOf(false) }

    LaunchedEffect(group.workingDir?.deviceId, group.workingDir?.path) {
        wdDeviceId = group.workingDir?.deviceId.orEmpty()
        wdPath = group.workingDir?.path.orEmpty()
    }
    LaunchedEffect(group.enabledInSuper) {
        enabledInSuper = group.enabledInSuper
    }

    var folderPickerOpen by remember { mutableStateOf(false) }
    var confirmDisband by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun persistMeta(cleanName: String, cleanBrief: String) {
        val targetCoordinator = coordinator ?: return
        busy = true
        error = null
        runCatching {
            targetCoordinator.updateGroup(
                groupId = group.id,
                name = cleanName,
                projectBrief = cleanBrief,
            )
        }.onSuccess {
            lastSavedName = cleanName
            lastSavedBrief = cleanBrief
            savedHint = true
        }.onFailure { err ->
            error = err.message ?: err.toString()
        }
        busy = false
    }

    fun persistWorkingDir(nextDeviceId: String, nextPath: String) {
        val targetCoordinator = coordinator ?: return
        val prevDev = wdDeviceId
        val prevPath = wdPath
        wdDeviceId = nextDeviceId
        wdPath = nextPath
        busy = true
        error = null
        scope.launch {
            runCatching {
                val clearWorkingDir = nextDeviceId.isBlank() || nextPath.trim().isEmpty()
                val dir = if (clearWorkingDir) null else GroupWorkingDir(nextDeviceId, nextPath.trim())
                targetCoordinator.updateGroup(
                    groupId = group.id,
                    workingDir = dir,
                    clearWorkingDir = clearWorkingDir,
                )
            }.onSuccess {
                savedHint = true
            }.onFailure { err ->
                wdDeviceId = prevDev
                wdPath = prevPath
                error = err.message ?: err.toString()
            }
            busy = false
        }
    }

    LaunchedEffect(name, brief, group.id) {
        val cleanName = name.trim()
        val cleanBrief = brief.trim()
        if (cleanName.isEmpty()) return@LaunchedEffect
        if (cleanName == lastSavedName && cleanBrief == lastSavedBrief) return@LaunchedEffect
        delay(450)
        persistMeta(cleanName, cleanBrief)
    }

    val flushAndBack: () -> Unit = {
        val cleanName = name.trim()
        val cleanBrief = brief.trim()
        if (coordinator != null && cleanName.isNotEmpty() && (cleanName != lastSavedName || cleanBrief != lastSavedBrief)) {
            scope.launch(NonCancellable) {
                runCatching {
                    coordinator.updateGroup(
                        groupId = group.id,
                        name = cleanName,
                        projectBrief = cleanBrief,
                    )
                }
            }
        }
        onBack()
    }

    BackHandler(onBack = flushAndBack)

    val workspaceByRef = remember(workspaces, selfDeviceId) {
        workspaces.associateBy { canonicalBotRefForWorkspace(it, selfDeviceId) }
    }
    val groupedRefs = remember(groups) {
        groups.flatMapTo(mutableSetOf()) { it.memberBotRefs }
    }
    val inviteCandidates = remember(workspaces, groupedRefs, group.memberBotRefs, selfDeviceId) {
        workspaces.filter { ws ->
            val ref = canonicalBotRefForWorkspace(ws, selfDeviceId)
            !ws.isHome && ws.remote?.botId != "home" && ws.id != "home" &&
                ref !in groupedRefs && ref !in group.memberBotRefs
        }
    }
    val localLabel = localDeviceName.ifBlank { stringResource(R.string.files_device_local) }
    val selectedDeviceLabel = remember(wdDeviceId, selfDeviceId, localLabel, remoteDevices) {
        when {
            wdDeviceId.isBlank() -> ""
            wdDeviceId == selfDeviceId || wdDeviceId == "local" -> localLabel
            else -> remoteDevices.firstOrNull { it.deviceId == wdDeviceId }?.name?.ifBlank { wdDeviceId } ?: wdDeviceId
        }
    }

    val nameRequiredText = stringResource(R.string.group_name_required)

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = flushAndBack,
                contentDescription = stringResource(R.string.group_back),
            )
            Text(
                text = stringResource(R.string.group_settings),
                style = DdType.heading,
                color = colors.ink,
                modifier = Modifier.weight(1f).padding(start = DdSpacing.Xs),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (busy) {
                DdSpinner(size = 15.dp, strokeWidth = 1.6.dp)
                Spacer(Modifier.width(DdSpacing.Md))
            } else if (savedHint) {
                Text(
                    text = stringResource(R.string.settings_autosave_saved),
                    style = DdType.micro,
                    color = colors.inkTertiary,
                    modifier = Modifier.padding(end = DdSpacing.Md),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DdSpacing.Xxl, vertical = DdSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(DdSpacing.Md),
        ) {
            DdSectionLabel(stringResource(R.string.group_name))
            DdTextField(
                value = name,
                onValueChange = {
                    name = it
                    error = if (it.trim().isEmpty()) nameRequiredText else null
                },
                placeholder = stringResource(R.string.group_name_placeholder),
            )

            DdSectionLabel(stringResource(R.string.group_brief))
            DdTextArea(
                value = brief,
                onValueChange = { brief = it },
                placeholder = stringResource(R.string.group_brief_placeholder),
                minHeight = 96.dp,
                maxHeight = 180.dp,
            )

            DdGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = DdSpacing.RowHorizontal, vertical = DdSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Md),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(DdSpacing.Xxs),
                    ) {
                        Text(
                            text = stringResource(R.string.group_allow_in_super),
                            style = DdType.body,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.group_allow_in_super_desc),
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                        )
                    }
                    DdSwitch(
                        checked = enabledInSuper,
                        onCheckedChange = { next ->
                            val targetCoordinator = coordinator ?: return@DdSwitch
                            val prev = enabledInSuper
                            enabledInSuper = next
                            error = null
                            scope.launch {
                                runCatching {
                                    targetCoordinator.updateGroup(
                                        groupId = group.id,
                                        enabledInSuper = next,
                                    )
                                }.onSuccess {
                                    savedHint = true
                                }.onFailure { err ->
                                    enabledInSuper = prev
                                    error = err.message ?: err.toString()
                                }
                            }
                        },
                        enabled = coordinator != null,
                        stateDescription = stringResource(R.string.group_allow_in_super),
                    )
                }
            }

            DdSectionLabel(stringResource(R.string.group_working_dir))
            DdGroupCard {
                DdPressable(
                    onClick = { folderPickerOpen = true },
                    shape = RectangleShape,
                    contentDescription = stringResource(R.string.files_switch_folder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .padding(horizontal = DdSpacing.RowHorizontal, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DdIcon(
                            icon = DdIcons.Folder,
                            tint = if (wdPath.isNotBlank()) colors.accent else colors.inkSecondary,
                            size = 20.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        if (wdDeviceId.isNotBlank() && wdPath.isNotBlank()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedDeviceLabel,
                                    style = DdType.micro,
                                    color = colors.inkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = wdPath,
                                    style = DdType.bodySmall,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            DdIconButton(
                                icon = DdIcons.Close,
                                onClick = { persistWorkingDir("", "") },
                                contentDescription = stringResource(R.string.files_clear_folder),
                                iconSize = 16.dp,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.group_working_dir_none),
                                modifier = Modifier.weight(1f),
                                style = DdType.body,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 16.dp)
                        }
                    }
                }
            }

            if (!error.isNullOrBlank()) {
                Text(
                    text = error.orEmpty(),
                    style = DdType.bodySmall,
                    color = colors.danger,
                )
            }

            DdSectionLabel(stringResource(R.string.group_members))
            if (group.memberBotRefs.isEmpty()) {
                Text(
                    text = stringResource(R.string.group_empty_members),
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                )
            } else {
                DdGroupCard {
                    group.memberBotRefs.forEachIndexed { idx, ref ->
                        if (idx > 0) DdRowDivider()
                        val bot = workspaceByRef[ref]
                        val fallbackName = ref.substringAfter(':', ref)
                        val devLabel = bot?.remote?.deviceName ?: localDeviceName.ifBlank { selfDeviceId }
                        GroupBotRow(
                            name = bot?.name ?: fallbackName,
                            subtitle = devLabel,
                            workspace = bot,
                            trailing = {
                                DdTextAction(
                                    text = stringResource(R.string.group_kick),
                                    color = colors.danger,
                                    enabled = !busy && coordinator != null,
                                    onClick = {
                                        val targetCoordinator = coordinator ?: return@DdTextAction
                                        scope.launch {
                                            runCatching { targetCoordinator.kickMember(group.id, ref) }
                                                .onFailure { err -> error = err.message ?: err.toString() }
                                        }
                                    },
                                )
                            },
                        )
                    }
                }
            }

            if (inviteCandidates.isNotEmpty()) {
                DdSectionLabel(stringResource(R.string.group_invite))
                DdGroupCard {
                    inviteCandidates.forEachIndexed { idx, bot ->
                        if (idx > 0) DdRowDivider()
                        val ref = canonicalBotRefForWorkspace(bot, selfDeviceId)
                        val devLabel = bot.remote?.deviceName ?: localDeviceName.ifBlank { selfDeviceId }
                        GroupBotRow(
                            name = bot.name,
                            subtitle = devLabel,
                            workspace = bot,
                            trailing = {
                                DdIcon(icon = DdIcons.Plus, tint = colors.accent, size = 18.dp)
                            },
                            onClick = {
                                val targetCoordinator = coordinator ?: return@GroupBotRow
                                scope.launch {
                                    runCatching { targetCoordinator.inviteMembers(group.id, listOf(ref)) }
                                        .onFailure { err -> error = err.message ?: err.toString() }
                                }
                            },
                        )
                    }
                }
            }

            DdGroupCard {
                val disbandLabel = stringResource(R.string.group_disband)
                DdPressable(
                    onClick = { confirmDisband = true },
                    shape = RectangleShape,
                    contentDescription = disbandLabel,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .padding(horizontal = DdSpacing.RowHorizontal, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DdIcon(icon = DdIcons.Trash, tint = colors.danger, size = 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = disbandLabel,
                            style = DdType.body,
                            color = colors.danger,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(DdSpacing.Lg))
        }
    }

    if (folderPickerOpen) {
        DeviceFolderPickerSheet(
            title = stringResource(R.string.files_choose_folder_title),
            selfDeviceId = selfDeviceId,
            localDeviceName = localDeviceName,
            remoteDevices = remoteDevices,
            localDeviceFileSystem = localDeviceFileSystem,
            remoteFileClient = remoteFileClient,
            initialDeviceId = wdDeviceId.ifBlank { null },
            initialPath = wdPath.ifBlank { null },
            allowUnset = true,
            onDismiss = { folderPickerOpen = false },
            onSelect = { devId, path ->
                folderPickerOpen = false
                persistWorkingDir(devId, path)
            },
            onClear = {
                folderPickerOpen = false
                persistWorkingDir("", "")
            },
        )
    }

    if (confirmDisband) {
        DdDialog(
            onDismissRequest = { confirmDisband = false },
            title = stringResource(R.string.group_disband),
            content = {
                Text(
                    text = stringResource(R.string.group_disband_confirm, group.name),
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.group_cancel),
                    color = colors.inkSecondary,
                    onClick = { confirmDisband = false },
                )
                DdTextAction(
                    text = stringResource(R.string.group_disband),
                    color = colors.danger,
                    onClick = {
                        val targetCoordinator = coordinator ?: return@DdTextAction
                        confirmDisband = false
                        busy = true
                        scope.launch {
                            runCatching { targetCoordinator.deleteGroup(group.id) }
                                .onSuccess {
                                    busy = false
                                    onDisbanded()
                                }
                                .onFailure { err ->
                                    busy = false
                                    error = err.message ?: err.toString()
                                }
                        }
                    },
                )
            },
        )
    }
}
