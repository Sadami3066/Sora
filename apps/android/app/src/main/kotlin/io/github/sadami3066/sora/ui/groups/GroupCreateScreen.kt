package io.github.sadami3066.sora.ui.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdMenu
import io.github.sadami3066.sora.design.DdMenuItem
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSectionLabel
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdTextArea
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.GroupCoordinator
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.BotAvatar
import kotlinx.coroutines.launch

internal data class GroupDeviceOption(
    val deviceId: String,
    val label: String,
)

@Composable
internal fun GroupBotRow(
    name: String,
    subtitle: String?,
    workspace: RuntimeWorkspace?,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = soraColors()
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = DdSpacing.RowHorizontal, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (workspace != null) {
                BotAvatar(workspace = workspace, size = 28.dp)
            } else {
                BotAvatar(name = name, avatar = null, size = 28.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    text = name,
                    style = DdType.body,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(DdSpacing.Md))
                trailing()
            }
        }
    }
    if (onClick != null) {
        DdPressable(
            onClick = onClick,
            shape = RectangleShape,
            contentDescription = name,
        ) {
            content()
        }
    } else {
        content()
    }
}

@Composable
internal fun GroupCreateScreen(
    coordinator: GroupCoordinator?,
    workspaces: List<RuntimeWorkspace>,
    groups: List<ProjectGroup>,
    selfDeviceId: String,
    localDeviceName: String,
    remoteDevices: List<RemoteDeviceSummary>,
    onCreated: (groupId: String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = soraColors()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var brief by rememberSaveable { mutableStateOf("") }
    var wdDeviceId by rememberSaveable { mutableStateOf("") }
    var wdPath by rememberSaveable { mutableStateOf("") }
    var selectedRefs by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var deviceMenuOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val groupedRefs = remember(groups) {
        groups.flatMapTo(mutableSetOf()) { it.memberBotRefs }
    }
    val eligibleBots = remember(workspaces, groupedRefs, selfDeviceId) {
        workspaces.filter { ws ->
            !ws.isHome && canonicalBotRefForWorkspace(ws, selfDeviceId) !in groupedRefs
        }
    }
    val deviceOptions = remember(selfDeviceId, localDeviceName, remoteDevices) {
        buildList {
            if (selfDeviceId.isNotBlank()) {
                add(GroupDeviceOption(selfDeviceId, localDeviceName.ifBlank { selfDeviceId }))
            }
            for (d in remoteDevices) {
                if (none { it.deviceId == d.deviceId }) {
                    add(GroupDeviceOption(d.deviceId, d.name.ifBlank { d.deviceId }))
                }
            }
        }
    }

    val nameRequiredText = stringResource(R.string.group_name_required)
    val noneDirLabel = stringResource(R.string.group_working_dir_none)
    val selectedDeviceLabel = deviceOptions.firstOrNull { it.deviceId == wdDeviceId }?.label ?: noneDirLabel

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.group_back),
            )
            Text(
                text = stringResource(R.string.group_create),
                style = DdType.heading,
                color = colors.ink,
                modifier = Modifier.weight(1f).padding(start = DdSpacing.Xs),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
                onValueChange = { name = it },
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

            DdSectionLabel(stringResource(R.string.group_working_dir))
            DdGroupCard {
                Box {
                    DdListRow(
                        title = selectedDeviceLabel,
                        icon = DdIcons.Folder,
                        showChevron = true,
                        onClick = { deviceMenuOpen = true },
                    )
                    DdMenu(
                        expanded = deviceMenuOpen,
                        onDismissRequest = { deviceMenuOpen = false },
                        menuWidth = 240.dp,
                    ) {
                        DdMenuItem(
                            text = noneDirLabel,
                            onClick = {
                                wdDeviceId = ""
                                deviceMenuOpen = false
                            },
                        )
                        deviceOptions.forEach { option ->
                            DdMenuItem(
                                text = option.label,
                                onClick = {
                                    wdDeviceId = option.deviceId
                                    deviceMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }
            if (wdDeviceId.isNotBlank()) {
                DdTextField(
                    value = wdPath,
                    onValueChange = { wdPath = it },
                    placeholder = stringResource(R.string.group_working_dir_path_placeholder),
                )
            }

            DdSectionLabel(stringResource(R.string.group_members))
            if (eligibleBots.isEmpty()) {
                Text(
                    text = stringResource(R.string.group_no_eligible_bots),
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                )
            } else {
                DdGroupCard {
                    eligibleBots.forEachIndexed { idx, bot ->
                        if (idx > 0) DdRowDivider()
                        val ref = canonicalBotRefForWorkspace(bot, selfDeviceId)
                        val checked = ref in selectedRefs
                        val devName = bot.remote?.deviceName ?: localDeviceName.ifBlank { selfDeviceId }
                        GroupBotRow(
                            name = bot.name,
                            subtitle = devName,
                            workspace = bot,
                            onClick = {
                                selectedRefs = if (checked) selectedRefs - ref else selectedRefs + ref
                            },
                            trailing = {
                                if (checked) {
                                    DdIcon(icon = DdIcons.Check, tint = colors.accent, size = 18.dp)
                                }
                            },
                        )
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

            Spacer(Modifier.height(DdSpacing.Xs))
            DdPrimaryButton(
                text = stringResource(R.string.group_create),
                enabled = !busy && coordinator != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isEmpty()) {
                        error = nameRequiredText
                        return@DdPrimaryButton
                    }
                    val targetCoordinator = coordinator ?: return@DdPrimaryButton
                    busy = true
                    error = null
                    scope.launch {
                        runCatching {
                            val dir = if (wdDeviceId.isNotBlank() && wdPath.trim().isNotEmpty()) {
                                GroupWorkingDir(deviceId = wdDeviceId, path = wdPath.trim())
                            } else {
                                null
                            }
                            targetCoordinator.createGroup(
                                name = cleanName,
                                projectBrief = brief.trim(),
                                workingDir = dir,
                                memberBotRefs = selectedRefs,
                            )
                        }.onSuccess { created ->
                            busy = false
                            onCreated(created.id)
                        }.onFailure { err ->
                            busy = false
                            error = err.message ?: err.toString()
                        }
                    }
                },
            )
            Spacer(Modifier.height(DdSpacing.Lg))
        }
    }
}
