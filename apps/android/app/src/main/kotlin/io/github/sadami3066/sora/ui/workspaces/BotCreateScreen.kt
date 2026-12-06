package io.github.sadami3066.sora.ui.workspaces

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.relay.DeviceFileSystemHandler
import io.github.sadami3066.sora.design.DdDropdown
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdMenuItem
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdSectionLabel
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdText
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.ui.common.AvatarCropDialog
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.BotAvatarPresets
import io.github.sadami3066.sora.ui.common.BotPresetAvatarGrid
import io.github.sadami3066.sora.ui.common.DeviceFolderPickerSheet
import io.github.sadami3066.sora.ui.common.squircleShape
import io.github.sadami3066.sora.ui.remoteDevicePlatformIcon

@Composable
internal fun BotCreateScreen(
    existingNames: List<String>,
    remoteTargets: List<RemoteHostTarget> = emptyList(),
    remoteBotNamesByDevice: Map<String, List<String>> = emptyMap(),
    initialTargetDeviceId: String? = null,
    selfDeviceId: String = "",
    localDeviceName: String = "",
    remoteDevices: List<RemoteDeviceSummary> = emptyList(),
    localDeviceFileSystem: DeviceFileSystemHandler? = null,
    remoteFileClient: RemoteFileClient? = null,
    remoteDeviceFsIds: Set<String> = emptySet(),
    submitting: Boolean = false,
    remoteError: String? = null,
    onConfirm: (name: String, avatar: Bitmap?, presetId: String?, intro: String?, enabledInSuper: Boolean, customCwd: String?) -> Unit,
    onConfirmRemote: (target: RemoteHostTarget, name: String, avatar: Bitmap?, presetId: String?, intro: String?, enabledInSuper: Boolean, customCwd: String?) -> Unit,
    onBack: () -> Unit,
) {
    val colors = soraColors()
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var intro by rememberSaveable { mutableStateOf("") }
    var enabledInSuper by rememberSaveable { mutableStateOf(true) }
    var selectedDeviceId by rememberSaveable(initialTargetDeviceId) {
        mutableStateOf(initialTargetDeviceId)
    }
    var customCwd by rememberSaveable { mutableStateOf<String?>(null) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf<Bitmap?>(null) }
    var selectedPresetId by rememberSaveable { mutableStateOf<String?>(null) }
    var cropSource by rememberSaveable { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) cropSource = uri.toString()
    }

    val selectedTarget = remoteTargets.firstOrNull { it.deviceId == selectedDeviceId }
    val selectedRemoteOffline = selectedDeviceId != null && selectedTarget == null
    val activeExistingNames = if (selectedDeviceId == null) {
        existingNames
    } else {
        remoteBotNamesByDevice[selectedDeviceId].orEmpty()
    }
    val nameError = workspaceNameError(name, activeExistingNames)
    val effectiveError = remoteError ?: if (selectedRemoteOffline) {
        stringResource(R.string.drawer_remote_device_offline)
    } else {
        null
    }

    val submit: () -> Unit = {
        if (!submitting) {
            submitted = true
            if (nameError == null && !selectedRemoteOffline) {
                val target = selectedTarget
                val cleanName = name.trim()
                val cleanIntro = intro.trim().takeIf { it.isNotEmpty() }
                if (target != null) {
                    onConfirmRemote(target, cleanName, avatar, selectedPresetId, cleanIntro, enabledInSuper, customCwd)
                } else {
                    onConfirm(cleanName, avatar, selectedPresetId, cleanIntro, enabledInSuper, customCwd)
                }
            }
        }
    }

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = { if (!submitting) onBack() },
                contentDescription = stringResource(R.string.drawer_back),
            )
            DdText(
                text = stringResource(R.string.bot_create),
                style = DdType.pageTitle,
                color = colors.ink,
                modifier = Modifier.weight(1f).padding(start = DdSpacing.Xs),
            )
            if (submitting) {
                Box(Modifier.padding(end = DdSpacing.Md)) {
                    DdSpinner(size = 18.dp)
                }
            }
        },
        modifier = Modifier.testTag("bot_create_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DdSpacing.ScreenHorizontal, vertical = DdSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(DdSpacing.Lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                DdSectionLabel(stringResource(R.string.workspace_name_placeholder))
                WorkspaceNameField(
                    value = name,
                    onValueChange = { name = it },
                    error = nameError,
                    submitted = submitted,
                    focusRequester = focusRequester,
                    onDone = { submit() },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                DdSectionLabel(stringResource(R.string.bot_avatar))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val previewShape = squircleShape(44.dp)
                    val image = remember(avatar) { avatar?.asImageBitmap() }
                    if (image != null) {
                        if (selectedPresetId != null) {
                            Image(
                                bitmap = image,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(previewShape)
                                    .then(
                                        if (!colors.dark) Modifier.border(0.5.dp, colors.hairline, previewShape) else Modifier,
                                    ),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(previewShape)
                                    .border(0.5.dp, colors.hairline, previewShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    bitmap = image,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp).clip(previewShape),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    } else {
                        BotAvatar(
                            name = name.trim().ifEmpty { "Bot" },
                            avatar = null,
                            size = 44.dp,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    DdTextAction(
                        text = stringResource(
                            if (avatar == null) R.string.bot_avatar_choose else R.string.bot_avatar_change,
                        ),
                        onClick = {
                            pickAvatar.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f).testTag("bot_avatar_choose"),
                    )
                    if (avatar != null) {
                        DdTextAction(
                            text = stringResource(R.string.bot_avatar_use_default),
                            onClick = {
                                selectedPresetId = null
                                avatar = null
                            },
                            modifier = Modifier.testTag("bot_avatar_use_default"),
                        )
                    }
                }
                Spacer(Modifier.height(DdSpacing.Xs))
                BotPresetAvatarGrid(
                    selectedPresetId = selectedPresetId,
                    onSelect = { presetId ->
                        selectedPresetId = presetId
                        avatar = BotAvatarPresets.loadAssetAndroidBitmap(context, presetId, colors.dark)
                    },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                DdSectionLabel(stringResource(R.string.bot_intro))
                DdTextField(
                    value = intro,
                    onValueChange = { if (it.length <= MAX_INTRO_LENGTH) intro = it },
                    placeholder = stringResource(R.string.bot_intro_placeholder),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onDone = { submit() },
                    testTag = "bot_intro_input",
                )
            }

            if (remoteTargets.isNotEmpty() || selectedRemoteOffline) {
                var deviceMenuOpen by remember { mutableStateOf(false) }
                val localDeviceLabel = stringResource(R.string.workspace_device_local)
                val selectedDeviceLabel = selectedTarget?.deviceName
                    ?: if (selectedDeviceId == null) localDeviceLabel else selectedDeviceId.orEmpty()
                val selectedDeviceIcon = if (selectedDeviceId == null) {
                    DdIcons.Mobile
                } else {
                    remoteDevicePlatformIcon(selectedTarget?.platform.orEmpty())
                }
                Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                    DdSectionLabel(stringResource(R.string.workspace_device_label))
                    DdDropdown(
                        expanded = deviceMenuOpen && !submitting,
                        onDismissRequest = { deviceMenuOpen = false },
                        anchor = {
                            DdGroupCard {
                                DdListRow(
                                    icon = selectedDeviceIcon,
                                    title = selectedDeviceLabel,
                                    enabled = !submitting,
                                    modifier = Modifier.testTag("workspace_device_dropdown"),
                                    onClick = { if (!submitting) deviceMenuOpen = !deviceMenuOpen },
                                    trailing = {
                                        DdIcon(
                                            icon = DdIcons.ChevronDown,
                                            tint = colors.inkTertiary,
                                            size = 16.dp,
                                        )
                                    },
                                )
                            }
                        },
                    ) {
                        DdMenuItem(
                            text = localDeviceLabel,
                            icon = DdIcons.Mobile,
                            selected = selectedDeviceId == null,
                            testTag = "workspace_device_local",
                            onClick = {
                                if (selectedDeviceId != null) customCwd = null
                                selectedDeviceId = null
                                deviceMenuOpen = false
                            },
                        )
                        remoteTargets.forEach { target ->
                            DdMenuItem(
                                text = target.deviceName,
                                icon = remoteDevicePlatformIcon(target.platform),
                                selected = selectedTarget?.deviceId == target.deviceId,
                                testTag = "workspace_device_${target.deviceId}",
                                onClick = {
                                    if (selectedDeviceId != target.deviceId) customCwd = null
                                    selectedDeviceId = target.deviceId
                                    deviceMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }

            val resolvedLocalId = selfDeviceId.ifBlank { "local" }
            val canPickFolder = if (selectedDeviceId == null) {
                localDeviceFileSystem != null
            } else {
                selectedDeviceId in remoteDeviceFsIds && remoteFileClient != null
            }
            val remoteNeedsUpgradeForFs = selectedDeviceId != null && selectedDeviceId !in remoteDeviceFsIds
            if (canPickFolder || remoteNeedsUpgradeForFs) {
                Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                    DdSectionLabel(stringResource(R.string.bot_cwd_label))
                    DdGroupCard {
                        if (remoteNeedsUpgradeForFs) {
                            DdListRow(
                                icon = DdIcons.Folder,
                                title = stringResource(R.string.bot_cwd_label),
                                value = stringResource(R.string.bot_cwd_remote_upgrade),
                                enabled = false,
                                onClick = null,
                            )
                        } else {
                            DdListRow(
                                icon = DdIcons.Folder,
                                title = stringResource(R.string.bot_cwd_label),
                                value = customCwd ?: stringResource(R.string.bot_cwd_default),
                                enabled = !submitting,
                                showChevron = customCwd == null,
                                onClick = { if (!submitting) showFolderPicker = true },
                                modifier = Modifier.testTag("bot_create_cwd_row"),
                                trailing = if (customCwd != null) {
                                    {
                                        DdIconButton(
                                            icon = DdIcons.Close,
                                            onClick = { if (!submitting) customCwd = null },
                                            contentDescription = stringResource(R.string.bot_cwd_reset),
                                            iconSize = 16.dp,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }

            DdGroupCard {
                DdListRow(
                    icon = DdIcons.Sparkles,
                    title = stringResource(R.string.bot_super_dispatch_enabled),
                    enabled = !submitting,
                    onClick = { enabledInSuper = !enabledInSuper },
                    modifier = Modifier.testTag("bot_create_super_enabled"),
                    trailing = {
                        DdSwitch(
                            checked = enabledInSuper,
                            onCheckedChange = { enabledInSuper = it },
                            enabled = !submitting,
                        )
                    },
                )
            }

            if (effectiveError != null) {
                Text(
                    text = effectiveError,
                    modifier = Modifier.testTag("workspace_create_remote_error"),
                    style = DdType.bodySmall,
                    color = colors.danger,
                )
            }

            DdPrimaryButton(
                text = stringResource(R.string.workspace_create_confirm),
                enabled = !submitting && !selectedRemoteOffline,
                modifier = Modifier.fillMaxWidth().testTag("workspace_name_confirm"),
                onClick = submit,
            )
            Spacer(Modifier.height(DdSpacing.Xl))
        }
    }

    cropSource?.let { raw ->
        AvatarCropDialog(
            source = Uri.parse(raw),
            onDismiss = { cropSource = null },
            onCropped = {
                selectedPresetId = null
                avatar = it
                cropSource = null
            },
        )
    }
    if (showFolderPicker) {
        val targetDeviceId = selectedDeviceId ?: selfDeviceId.ifBlank { "local" }
        DeviceFolderPickerSheet(
            title = stringResource(R.string.bot_cwd_label),
            selfDeviceId = selfDeviceId,
            localDeviceName = localDeviceName,
            remoteDevices = remoteDevices,
            localDeviceFileSystem = localDeviceFileSystem,
            remoteFileClient = remoteFileClient,
            initialDeviceId = targetDeviceId,
            initialPath = customCwd,
            allowUnset = customCwd != null,
            lockedDeviceId = targetDeviceId,
            onDismiss = { showFolderPicker = false },
            onSelect = { _, path ->
                customCwd = path
                showFolderPicker = false
            },
            onClear = {
                customCwd = null
                showFolderPicker = false
            },
        )
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}
