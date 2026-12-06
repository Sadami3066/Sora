package io.github.sadami3066.sora.ui.workspaces

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.WorkspaceToolPolicy
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSectionLabel
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.RemoteBotCapabilitiesSnapshot
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteSyncEvent
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.AvatarCropDialog
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import io.github.sadami3066.sora.ui.common.BotAvatar
import io.github.sadami3066.sora.ui.common.BotAvatarPresets
import io.github.sadami3066.sora.ui.common.encodeAvatarBitmapDataUrl
import io.github.sadami3066.sora.ui.common.DeviceFolderPickerSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RemoteBotSettingsScreen(
    workspace: RuntimeWorkspace,
    existingNamesOnDevice: List<String>,
    supportsBotManage: Boolean,
    supportsBotCapabilities: Boolean,
    supportsBotControls: Boolean,
    isAndroidPeer: Boolean,
    syncEvents: SharedFlow<RemoteSyncEvent>,
    onUpdateRemoteBot: suspend (
        name: String?,
        intro: String?,
        clearIntro: Boolean,
        avatarDataUrl: String?,
        clearAvatar: Boolean,
    ) -> Result<Unit>,
    loadCapabilities: suspend () -> Result<RemoteBotCapabilitiesSnapshot>,
    saveCapabilities: suspend (WorkspaceToolPolicy) -> Result<RemoteBotCapabilitiesSnapshot>,
    loadInstructions: suspend () -> Result<String>,
    saveInstructions: suspend (String) -> Result<String>,
    onUpdateSuperEnabled: (suspend (Boolean) -> Result<Unit>)? = null,
    selfDeviceId: String = "",
    localDeviceName: String = "",
    remoteDevices: List<RemoteDeviceSummary> = emptyList(),
    remoteFileClient: RemoteFileClient? = null,
    supportsDeviceFs: Boolean = false,
    onUpdateRemoteCustomCwd: (suspend (cwd: String?) -> Result<Unit>)? = null,
    onOpenArchives: (() -> Unit)? = null,
    onArchiveAndReset: (suspend () -> Result<Unit>)? = null,
    onDeleteBot: (suspend () -> Result<Unit>)? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val remote = workspace.remote ?: return
    val colors = soraColors()
    val context = LocalContext.current
    val darkTheme = colors.dark
    val scope = rememberCoroutineScope()

    var loadEpoch by remember(workspace.id) { mutableIntStateOf(0) }
    var capLoading by remember(workspace.id) { mutableStateOf(supportsBotCapabilities) }
    var capSnapshot by remember(workspace.id) { mutableStateOf<RemoteBotCapabilitiesSnapshot?>(null) }
    var capLoadError by remember(workspace.id) { mutableStateOf<String?>(null) }
    var capSaving by remember(workspace.id) { mutableStateOf(false) }
    var capSaveError by remember(workspace.id) { mutableStateOf<String?>(null) }

    var agentsDocSet by remember(workspace.id) { mutableStateOf<Boolean?>(null) }
    var agentsDocLoadFailed by remember(workspace.id) { mutableStateOf(false) }

    var profileSaving by remember(workspace.id) { mutableStateOf(false) }
    var profileError by remember(workspace.id) { mutableStateOf<String?>(null) }
    var superEnabledState by remember(workspace.id, workspace.enabledInSuper) {
        mutableStateOf(workspace.enabledInSuper)
    }
    var customCwdState by remember(workspace.id, workspace.customCwd) {
        mutableStateOf(workspace.customCwd?.takeIf { it.isNotBlank() })
    }
    var showFolderPicker by rememberSaveable(workspace.id) { mutableStateOf(false) }
    var actionSubmitting by remember(workspace.id) { mutableStateOf(false) }
    var actionError by remember(workspace.id) { mutableStateOf<String?>(null) }

    var showAvatarSheet by rememberSaveable(workspace.id) { mutableStateOf(false) }
    var cropSource by rememberSaveable(workspace.id) { mutableStateOf<String?>(null) }
    var nameDraft by rememberSaveable(workspace.id) { mutableStateOf(workspace.name) }
    var introDraft by rememberSaveable(workspace.id) { mutableStateOf(workspace.intro.orEmpty()) }
    var lastSavedName by remember(workspace.id) { mutableStateOf(workspace.name.trim()) }
    var lastSavedIntro by remember(workspace.id) { mutableStateOf(workspace.intro.orEmpty().trim()) }
    var savedHint by remember(workspace.id) { mutableStateOf(false) }
    val nameErrorRes = workspaceNameError(nameDraft, existingNamesOnDevice, preset = workspace.name.trim())
    var showAgentsDoc by rememberSaveable(workspace.id) { mutableStateOf(false) }
    var showBaseToolsSheet by rememberSaveable(workspace.id) { mutableStateOf(false) }
    var showArchiveResetDialog by rememberSaveable(workspace.id) { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable(workspace.id) { mutableStateOf(false) }
    var capabilityKind by rememberSaveable(workspace.id) { mutableStateOf<WorkspaceCapabilityKind?>(null) }

    val loadFailedFallback = stringResource(R.string.remote_capabilities_load_failed)
    val saveFailedFallback = stringResource(R.string.remote_capabilities_save_failed)

    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) cropSource = uri.toString()
    }

    LaunchedEffect(remote.deviceId, remote.botId, supportsBotCapabilities, loadEpoch) {
        if (!supportsBotCapabilities) {
            capLoading = false
            return@LaunchedEffect
        }
        if (capSnapshot == null) capLoading = true
        capLoadError = null
        loadCapabilities().fold(
            onSuccess = { loaded ->
                capSnapshot = loaded
                capLoading = false
            },
            onFailure = { error ->
                capLoadError = error.message?.takeIf { it.isNotBlank() } ?: loadFailedFallback
                capLoading = false
            },
        )
    }

    LaunchedEffect(remote.deviceId, remote.botId, supportsBotControls, loadEpoch) {
        if (!supportsBotControls) return@LaunchedEffect
        agentsDocLoadFailed = false
        loadInstructions().fold(
            onSuccess = { content ->
                agentsDocSet = content.isNotBlank()
                agentsDocLoadFailed = false
            },
            onFailure = {
                agentsDocLoadFailed = true
            },
        )
    }

    LaunchedEffect(syncEvents, remote.deviceId, remote.botId) {
        syncEvents.collect { event ->
            if (event.kind == "capabilities_changed" &&
                event.deviceId == remote.deviceId &&
                event.botId == remote.botId &&
                !capSaving
            ) {
                loadEpoch += 1
            }
        }
    }

    fun applyPolicyUpdate(next: WorkspaceToolPolicy) {
        if (capSaving) return
        val previous = capSnapshot ?: return
        capSaving = true
        capSaveError = null
        capSnapshot = previous.copy(policy = next)
        scope.launch {
            saveCapabilities(next).fold(
                onSuccess = { updated ->
                    capSnapshot = updated
                    capSaving = false
                },
                onFailure = { error ->
                    capSnapshot = previous
                    capSaving = false
                    capSaveError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                },
            )
        }
    }

    fun submitCustomCwdUpdate(nextCwd: String?) {
        val handler = onUpdateRemoteCustomCwd ?: return
        if (profileSaving) return
        val previous = customCwdState
        val normalized = nextCwd?.trim()?.takeIf { it.isNotEmpty() }
        if (normalized == previous) return
        customCwdState = normalized
        profileSaving = true
        profileError = null
        scope.launch {
            handler(normalized).fold(
                onSuccess = {
                    profileSaving = false
                },
                onFailure = { error ->
                    customCwdState = previous
                    profileSaving = false
                    profileError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                },
            )
        }
    }

    fun submitProfileUpdate(
        name: String? = null,
        intro: String? = null,
        clearIntro: Boolean = false,
        avatarDataUrl: String? = null,
        clearAvatar: Boolean = false,
    ) {
        if (profileSaving) return
        profileSaving = true
        profileError = null
        scope.launch {
            onUpdateRemoteBot(name, intro, clearIntro, avatarDataUrl, clearAvatar).fold(
                onSuccess = {
                    profileSaving = false
                    if (name != null) lastSavedName = name
                    if (clearIntro) lastSavedIntro = "" else if (intro != null) lastSavedIntro = intro
                    savedHint = true
                },
                onFailure = { error ->
                    profileSaving = false
                    profileError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                },
            )
        }
    }

    LaunchedEffect(supportsBotManage, nameDraft, introDraft, workspace.id) {
        if (!supportsBotManage) return@LaunchedEffect
        val cleanName = nameDraft.trim()
        val cleanIntro = introDraft.trim()
        val nextName = cleanName.takeIf { nameErrorRes == null && it != lastSavedName }
        val clearIntro = cleanIntro.isEmpty() && lastSavedIntro.isNotEmpty()
        val nextIntro = cleanIntro.takeIf { it.isNotEmpty() && it != lastSavedIntro }
        if (nextName == null && nextIntro == null && !clearIntro) return@LaunchedEffect
        delay(450)
        if (!profileSaving) {
            submitProfileUpdate(name = nextName, intro = nextIntro, clearIntro = clearIntro)
        }
    }

    val flushAndBack: () -> Unit = {
        if (supportsBotManage) {
            val cleanName = nameDraft.trim()
            val cleanIntro = introDraft.trim()
            val nextName = cleanName.takeIf { nameErrorRes == null && it != lastSavedName }
            val clearIntro = cleanIntro.isEmpty() && lastSavedIntro.isNotEmpty()
            val nextIntro = cleanIntro.takeIf { it.isNotEmpty() && it != lastSavedIntro }
            if (nextName != null || nextIntro != null || clearIntro) {
                scope.launch(NonCancellable) {
                    onUpdateRemoteBot(nextName, nextIntro, clearIntro, null, false)
                }
            }
        }
        onBack()
    }

    BackHandler(onBack = flushAndBack)

    DdPageScaffold(
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                DdIconButton(
                    icon = DdIcons.ArrowLeft,
                    onClick = flushAndBack,
                    contentDescription = stringResource(R.string.workspace_settings_back),
                    tint = colors.ink,
                    iconSize = 21.dp,
                )
                if (profileSaving || capSaving) {
                    Box(Modifier.padding(end = 16.dp)) {
                        DdSpinner(size = 16.dp, strokeWidth = 1.6.dp)
                    }
                } else if (savedHint) {
                    Text(
                        text = stringResource(R.string.settings_autosave_saved),
                        style = DdType.micro,
                        color = colors.inkTertiary,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            }
        },
        modifier = modifier.testTag("remote_workspace_settings"),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            DdSectionLabel(stringResource(R.string.workspace_settings_label))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BotAvatar(workspace = workspace, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = workspace.name,
                        style = DdType.pageTitle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val intro = workspace.intro?.trim().orEmpty()
                    val subtitle = when {
                        intro.isNotEmpty() -> "${remote.deviceName} · $intro"
                        remote.botId == "home" -> "${remote.deviceName} · ${stringResource(R.string.bot_default_badge)}"
                        else -> remote.deviceName
                    }
                    Text(
                        text = subtitle,
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (supportsBotManage) {
                Spacer(Modifier.height(20.dp))
                DdSectionLabel(stringResource(R.string.bot_identity))
                Spacer(Modifier.height(8.dp))
                DdGroupCard {
                    DdListRow(
                        icon = DdIcons.Image,
                        title = stringResource(R.string.bot_avatar),
                        value = workspace.avatar
                            ?.takeIf { it.isNotBlank() }
                            ?.let { stringResource(R.string.bot_avatar_change) },
                        enabled = !profileSaving,
                        onClick = { showAvatarSheet = true },
                        showChevron = true,
                        modifier = Modifier.testTag("remote_bot_settings_avatar"),
                    )
                    if (onUpdateRemoteCustomCwd != null) {
                        DdRowDivider(leadingInset = 50.dp)
                        if (supportsDeviceFs && remoteFileClient != null) {
                            val boundCwd = customCwdState
                            DdListRow(
                                icon = DdIcons.Folder,
                                title = stringResource(R.string.bot_cwd_label),
                                value = boundCwd ?: stringResource(R.string.bot_cwd_default),
                                enabled = !profileSaving,
                                onClick = { showFolderPicker = true },
                                showChevron = boundCwd == null,
                                modifier = Modifier.testTag("remote_bot_settings_cwd"),
                                trailing = if (boundCwd != null) {
                                    {
                                        DdIconButton(
                                            icon = DdIcons.Close,
                                            onClick = { submitCustomCwdUpdate(null) },
                                            contentDescription = stringResource(R.string.bot_cwd_reset),
                                            enabled = !profileSaving,
                                            iconSize = 16.dp,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        } else {
                            DdListRow(
                                icon = DdIcons.Folder,
                                title = stringResource(R.string.bot_cwd_label),
                                value = customCwdState ?: stringResource(R.string.bot_cwd_remote_upgrade),
                                enabled = false,
                                onClick = null,
                                modifier = Modifier.testTag("remote_bot_settings_cwd"),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                    DdSectionLabel(stringResource(R.string.workspace_name_placeholder))
                    DdTextField(
                        value = nameDraft,
                        onValueChange = { if (it.length <= MAX_WORKSPACE_NAME_LENGTH) nameDraft = it },
                        placeholder = stringResource(R.string.workspace_name_placeholder),
                        testTag = "remote_bot_settings_name",
                    )
                    if (nameErrorRes != null) {
                        Text(
                            text = stringResource(nameErrorRes),
                            style = DdType.bodySmall,
                            color = colors.danger,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(DdSpacing.Xs)) {
                    DdSectionLabel(stringResource(R.string.bot_intro))
                    DdTextField(
                        value = introDraft,
                        onValueChange = { if (it.length <= MAX_INTRO_LENGTH) introDraft = it },
                        placeholder = stringResource(R.string.bot_intro_placeholder),
                        testTag = "remote_bot_settings_intro",
                    )
                }
                if (profileError != null) {
                    Text(
                        text = profileError.orEmpty(),
                        style = DdType.bodySmall,
                        color = colors.danger,
                        modifier = Modifier
                            .padding(start = 4.dp, top = 8.dp)
                            .testTag("remote_bot_profile_error"),
                    )
                }
            }

            if (supportsBotCapabilities) {
                val active = capSnapshot
                Spacer(Modifier.height(20.dp))
                DdSectionLabel(stringResource(R.string.bot_capabilities))
                Spacer(Modifier.height(8.dp))
                if (capLoadError != null && active == null) {
                    DdGroupCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = capLoadError.orEmpty(),
                                style = DdType.bodySmall,
                                color = colors.danger,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(12.dp))
                            DdTextAction(
                                text = stringResource(R.string.drawer_remote_retry),
                                onClick = { loadEpoch += 1 },
                            )
                        }
                    }
                } else {
                    val loaded = active != null && !capLoading
                    val skillCount = active?.let { snap ->
                        snap.policy.enabledSkills(snap.skills.toSet()).size
                    }
                    val pluginCount = active?.let { snap ->
                        snap.policy.enabledPlugins(snap.plugins.mapTo(LinkedHashSet()) { it.id }).size
                    }
                    val mcpCount = active?.let { snap ->
                        snap.policy.enabledMcpServers(snap.mcpServers.toSet()).size
                    }
                    val showPluginsRow = isAndroidPeer || (active?.plugins?.isNotEmpty() == true)

                    DdGroupCard {
                        DdListRow(
                            icon = DdIcons.Sparkles,
                            title = stringResource(R.string.bot_capabilities_skills),
                            value = remoteCapabilityValue(skillCount, loaded),
                            enabled = active != null,
                            onClick = { capabilityKind = WorkspaceCapabilityKind.Skills },
                            showChevron = true,
                            modifier = Modifier.testTag("remote_bot_capabilities_skills"),
                        )
                        if (showPluginsRow) {
                            DdRowDivider(leadingInset = 50.dp)
                            DdListRow(
                                icon = DdIcons.Puzzle,
                                title = stringResource(R.string.bot_capabilities_plugins),
                                value = remoteCapabilityValue(pluginCount, loaded),
                                enabled = active != null,
                                onClick = { capabilityKind = WorkspaceCapabilityKind.Plugins },
                                showChevron = true,
                                modifier = Modifier.testTag("remote_bot_capabilities_plugins"),
                            )
                        }
                        DdRowDivider(leadingInset = 50.dp)
                        DdListRow(
                            icon = DdIcons.Plug,
                            title = stringResource(R.string.bot_capabilities_mcp),
                            value = remoteCapabilityValue(mcpCount, loaded),
                            enabled = active != null,
                            onClick = { capabilityKind = WorkspaceCapabilityKind.Mcp },
                            showChevron = true,
                            modifier = Modifier.testTag("remote_bot_capabilities_mcp"),
                        )
                    }

                    if (active != null && (active.availableBaseTools.isNotEmpty() || active.browserToolsSupported || active.screenToolsSupported || active.miniappToolsSupported)) {
                        val policy = active.policy
                        Spacer(Modifier.height(20.dp))
                        DdSectionLabel(stringResource(R.string.bot_tools))
                        Spacer(Modifier.height(8.dp))
                        DdGroupCard {
                            var renderedTools = 0
                            if (active.availableBaseTools.isNotEmpty()) {
                                DdListRow(
                                    icon = DdIcons.ChatPreferences,
                                    title = stringResource(R.string.bot_tools_base),
                                    value = baseToolsSummaryValue(active.availableBaseTools, policy.disabledBaseTools, loaded = true),
                                    enabled = !capSaving,
                                    onClick = { showBaseToolsSheet = true },
                                    showChevron = true,
                                    modifier = Modifier.testTag("remote_bot_tools_base"),
                                )
                                renderedTools += 1
                            }
                            if (active.browserToolsSupported) {
                                if (renderedTools > 0) DdRowDivider(leadingInset = 50.dp)
                                val browserChecked = policy.effectiveBrowserTools(defaultEnabled = true)
                                DdListRow(
                                    icon = DdIcons.Globe,
                                    title = stringResource(R.string.bot_tools_browser),
                                    enabled = !capSaving,
                                    onClick = { applyPolicyUpdate(policy.copy(browserTools = !browserChecked)) },
                                    modifier = Modifier.testTag("remote_bot_tools_browser"),
                                    trailing = {
                                        DdSwitch(
                                            checked = browserChecked,
                                            enabled = !capSaving,
                                            onCheckedChange = { checked ->
                                                applyPolicyUpdate(policy.copy(browserTools = checked))
                                            },
                                        )
                                    },
                                )
                                if (browserChecked && !active.browserToolsReady) {
                                    Text(
                                        text = stringResource(R.string.bot_tools_browser_not_ready),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        style = DdType.bodySmall,
                                        color = colors.inkTertiary,
                                    )
                                }
                                renderedTools += 1
                            }
                            if (active.screenToolsSupported) {
                                if (renderedTools > 0) DdRowDivider(leadingInset = 50.dp)
                                DdListRow(
                                    icon = DdIcons.Desktop,
                                    title = stringResource(R.string.bot_tools_screen),
                                    enabled = !capSaving,
                                    onClick = { applyPolicyUpdate(policy.copy(screenTools = !policy.screenTools)) },
                                    modifier = Modifier.testTag("remote_bot_tools_screen"),
                                    trailing = {
                                        DdSwitch(
                                            checked = policy.screenTools,
                                            enabled = !capSaving,
                                            onCheckedChange = { checked ->
                                                applyPolicyUpdate(policy.copy(screenTools = checked))
                                            },
                                        )
                                    },
                                )
                                if (policy.screenTools && !active.screenToolsReady) {
                                    Text(
                                        text = stringResource(R.string.bot_tools_screen_permission),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        style = DdType.bodySmall,
                                        color = colors.danger,
                                    )
                                }
                                renderedTools += 1
                            }
                            if (active.miniappToolsSupported) {
                                if (renderedTools > 0) DdRowDivider(leadingInset = 50.dp)
                                DdListRow(
                                    icon = DdIcons.Apps,
                                    title = stringResource(R.string.bot_tools_miniapp),
                                    enabled = !capSaving,
                                    onClick = { applyPolicyUpdate(policy.copy(miniappTools = !policy.miniappTools)) },
                                    modifier = Modifier.testTag("remote_bot_tools_miniapp"),
                                    trailing = {
                                        DdSwitch(
                                            checked = policy.miniappTools,
                                            enabled = !capSaving,
                                            onCheckedChange = { checked ->
                                                applyPolicyUpdate(policy.copy(miniappTools = checked))
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }

                    if (capSaveError != null) {
                        Text(
                            text = capSaveError.orEmpty(),
                            style = DdType.bodySmall,
                            color = colors.danger,
                            modifier = Modifier
                                .padding(start = 4.dp, top = 8.dp)
                                .testTag("remote_capabilities_save_error"),
                        )
                    }

                    if (active != null) {
                        Spacer(Modifier.height(20.dp))
                        BotMemoryPolicySection(
                            policy = active.policy,
                            isHome = active.isHome,
                            enabled = !capSaving,
                            useCardContainer = true,
                            tagPrefix = "remote_bot_memory",
                            onSelectScope = { scopeVal -> applyPolicyUpdate(active.policy.copy(memoryScope = scopeVal)) },
                            onToggleDispatch = { checked -> applyPolicyUpdate(active.policy.copy(memoryDispatch = checked)) },
                        )
                    }
                }
            }

            if (supportsBotControls) {
                Spacer(Modifier.height(20.dp))
                DdGroupCard {
                    DdListRow(
                        icon = DdIcons.File,
                        title = stringResource(R.string.bot_instructions),
                        value = when (val set = agentsDocSet) {
                            null -> if (agentsDocLoadFailed) {
                                stringResource(R.string.workspace_settings_load_failed)
                            } else {
                                stringResource(R.string.workspace_settings_loading)
                            }
                            true -> stringResource(R.string.workspace_settings_agents_set)
                            else -> stringResource(R.string.workspace_settings_agents_unset)
                        },
                        onClick = {
                            if (agentsDocSet == null && agentsDocLoadFailed) {
                                loadEpoch += 1
                            } else {
                                showAgentsDoc = true
                            }
                        },
                        showChevron = true,
                        modifier = Modifier.testTag("remote_bot_settings_agents"),
                    )
                }
            }
            if (supportsBotManage && onUpdateSuperEnabled != null) {
                Spacer(Modifier.height(20.dp))
                DdSectionLabel(stringResource(R.string.super_team_title))
                Spacer(Modifier.height(8.dp))
                DdGroupCard {
                    DdListRow(
                        icon = DdIcons.Sparkles,
                        title = stringResource(R.string.bot_super_dispatch_enabled),
                        enabled = !profileSaving,
                        onClick = {
                            val next = !superEnabledState
                            superEnabledState = next
                            scope.launch {
                                onUpdateSuperEnabled(next).onFailure { error ->
                                    superEnabledState = !next
                                    profileError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                                }
                            }
                        },
                        modifier = Modifier.testTag("remote_bot_settings_super_enabled"),
                        trailing = {
                            DdSwitch(
                                checked = superEnabledState,
                                enabled = !profileSaving,
                                onCheckedChange = { next ->
                                    val prev = superEnabledState
                                    superEnabledState = next
                                    scope.launch {
                                        onUpdateSuperEnabled(next).onFailure { error ->
                                            superEnabledState = prev
                                            profileError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                                        }
                                    }
                                },
                            )
                        },
                    )
                }
            }
            if (onOpenArchives != null || (supportsBotManage && onArchiveAndReset != null)) {
                Spacer(Modifier.height(20.dp))
                DdSectionLabel(stringResource(R.string.drawer_archived_title))
                Spacer(Modifier.height(8.dp))
                DdGroupCard {
                    var renderedRows = 0
                    if (onOpenArchives != null) {
                        DdListRow(
                            icon = DdIcons.Archive,
                            title = stringResource(R.string.bot_archives_view),
                            onClick = onOpenArchives,
                            showChevron = true,
                            modifier = Modifier.testTag("remote_bot_settings_archives"),
                        )
                        renderedRows += 1
                    }
                    if (supportsBotManage && onArchiveAndReset != null) {
                        if (renderedRows > 0) DdRowDivider(leadingInset = 50.dp)
                        DdListRow(
                            icon = DdIcons.Refresh,
                            title = stringResource(R.string.super_chat_menu_archive),
                            onClick = {
                                actionError = null
                                showArchiveResetDialog = true
                            },
                            modifier = Modifier.testTag("remote_bot_settings_archive_reset"),
                        )
                    }
                }
            }
            if (supportsBotManage && remote.botId != "home" && onDeleteBot != null) {
                Spacer(Modifier.height(20.dp))
                DdGroupCard {
                    DdListRow(
                        icon = DdIcons.Trash,
                        title = stringResource(R.string.workspace_delete_title),
                        onClick = {
                            actionError = null
                            showDeleteDialog = true
                        },
                        modifier = Modifier.testTag("remote_bot_settings_delete"),
                    )
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (showAgentsDoc) {
        RemoteAgentsDocSheet(
            botName = remote.botName,
            deviceName = remote.deviceName,
            loadContent = loadInstructions,
            saveContent = { content ->
                saveInstructions(content).onSuccess { saved ->
                    agentsDocSet = saved.isNotBlank()
                }
            },
            onDismiss = { showAgentsDoc = false },
        )
    }

    val activeSnapshot = capSnapshot
    capabilityKind?.let { kind ->
        if (activeSnapshot != null) {
            RemoteCapabilityToggleSheet(
                kind = kind,
                snapshot = activeSnapshot,
                saving = capSaving,
                saveError = capSaveError,
                onApplyPolicy = ::applyPolicyUpdate,
                onDismiss = { capabilityKind = null },
            )
        }
    }

    if (showBaseToolsSheet && activeSnapshot != null && activeSnapshot.availableBaseTools.isNotEmpty()) {
        BaseToolsSheet(
            availableTools = activeSnapshot.availableBaseTools,
            disabledBaseTools = activeSnapshot.policy.disabledBaseTools,
            saving = capSaving,
            onChangeDisabled = { next ->
                applyPolicyUpdate(activeSnapshot.policy.copy(disabledBaseTools = next))
            },
            onDismiss = { showBaseToolsSheet = false },
        )
    }

    cropSource?.let { raw ->
        AvatarCropDialog(
            source = Uri.parse(raw),
            onDismiss = { cropSource = null },
            onCropped = { bitmap ->
                cropSource = null
                scope.launch {
                    val dataUrl = withContext(Dispatchers.IO) { encodeAvatarBitmapDataUrl(bitmap) }
                    if (dataUrl != null) {
                        submitProfileUpdate(avatarDataUrl = dataUrl)
                    } else {
                        profileError = saveFailedFallback
                    }
                }
            },
        )
    }

    if (showAvatarSheet) {
        val currentPreset = BotAvatarPresets.detectPresetId(workspace.avatar)
            ?: if (workspace.avatar.isNullOrBlank()) BotAvatarPresets.defaultPresetId(workspace.name, remote.botId == "home") else null
        BotAvatarSheet(
            hasCustomAvatar = !workspace.avatar.isNullOrBlank(),
            currentPresetId = currentPreset,
            onSelectPreset = { presetId ->
                showAvatarSheet = false
                scope.launch {
                    val dataUrl = withContext(Dispatchers.IO) {
                        BotAvatarPresets.loadAssetDataUrl(context, presetId, darkTheme)
                    }
                    if (dataUrl != null) {
                        submitProfileUpdate(avatarDataUrl = dataUrl)
                    } else {
                        profileError = saveFailedFallback
                    }
                }
            },
            onChooseImage = {
                showAvatarSheet = false
                pickAvatar.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onUseDefault = {
                showAvatarSheet = false
                submitProfileUpdate(clearAvatar = true)
            },
            onDismiss = { showAvatarSheet = false },
        )
    }

    if (showFolderPicker && onUpdateRemoteCustomCwd != null && remoteFileClient != null) {
        DeviceFolderPickerSheet(
            title = stringResource(R.string.bot_cwd_label),
            selfDeviceId = selfDeviceId,
            localDeviceName = localDeviceName,
            remoteDevices = remoteDevices,
            localDeviceFileSystem = null,
            remoteFileClient = remoteFileClient,
            initialDeviceId = remote.deviceId,
            initialPath = customCwdState,
            allowUnset = customCwdState != null,
            lockedDeviceId = remote.deviceId,
            onDismiss = { showFolderPicker = false },
            onSelect = { _, path ->
                showFolderPicker = false
                submitCustomCwdUpdate(path)
            },
            onClear = {
                showFolderPicker = false
                submitCustomCwdUpdate(null)
            },
        )
    }

    if (showArchiveResetDialog && onArchiveAndReset != null) {
        ArchiveAndResetBotDialog(
            botName = workspace.name,
            submitting = actionSubmitting,
            errorMessage = actionError,
            onConfirm = {
                if (actionSubmitting) return@ArchiveAndResetBotDialog
                actionSubmitting = true
                actionError = null
                scope.launch {
                    onArchiveAndReset().fold(
                        onSuccess = {
                            actionSubmitting = false
                            showArchiveResetDialog = false
                        },
                        onFailure = { error ->
                            actionSubmitting = false
                            actionError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                        },
                    )
                }
            },
            onDismiss = { if (!actionSubmitting) showArchiveResetDialog = false },
        )
    }

    if (showDeleteDialog && onDeleteBot != null) {
        DeleteWorkspaceDialog(
            name = workspace.name,
            isRemote = true,
            submitting = actionSubmitting,
            errorMessage = actionError,
            onConfirm = {
                if (actionSubmitting) return@DeleteWorkspaceDialog
                actionSubmitting = true
                actionError = null
                scope.launch {
                    onDeleteBot().fold(
                        onSuccess = {
                            actionSubmitting = false
                            showDeleteDialog = false
                            onBack()
                        },
                        onFailure = { error ->
                            actionSubmitting = false
                            actionError = error.message?.takeIf { it.isNotBlank() } ?: saveFailedFallback
                        },
                    )
                }
            },
            onDismiss = { if (!actionSubmitting) showDeleteDialog = false },
        )
    }
}

@Composable
private fun RemoteCapabilityToggleSheet(
    kind: WorkspaceCapabilityKind,
    snapshot: RemoteBotCapabilitiesSnapshot,
    saving: Boolean,
    saveError: String?,
    onApplyPolicy: (WorkspaceToolPolicy) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    val policy = snapshot.policy
    val items: List<Pair<String, String>> = when (kind) {
        WorkspaceCapabilityKind.Skills -> snapshot.skills.map { it to it }
        WorkspaceCapabilityKind.Plugins -> snapshot.plugins.map { it.id to it.name }
        WorkspaceCapabilityKind.Mcp -> snapshot.mcpServers.map { it to it }
    }
    val installedIds = items.mapTo(LinkedHashSet()) { it.first }
    val enabledIds = when (kind) {
        WorkspaceCapabilityKind.Skills -> policy.enabledSkills(installedIds)
        WorkspaceCapabilityKind.Plugins -> policy.enabledPlugins(installedIds)
        WorkspaceCapabilityKind.Mcp -> policy.enabledMcpServers(installedIds)
    }

    fun toggle(id: String) {
        val nextEnabled = if (id in enabledIds) enabledIds - id else enabledIds + id
        val storedSelection = if (policy.allCapabilities) installedIds - nextEnabled else nextEnabled
        val updated = when (kind) {
            WorkspaceCapabilityKind.Skills -> policy.copy(skills = storedSelection)
            WorkspaceCapabilityKind.Plugins -> policy.copy(plugins = storedSelection)
            WorkspaceCapabilityKind.Mcp -> policy.copy(mcpServers = storedSelection)
        }
        onApplyPolicy(updated)
    }

    DdSubPageHost(
        title = stringResource(
            when (kind) {
                WorkspaceCapabilityKind.Skills -> R.string.bot_capabilities_skills
                WorkspaceCapabilityKind.Plugins -> R.string.bot_capabilities_plugins
                WorkspaceCapabilityKind.Mcp -> R.string.bot_capabilities_mcp
            },
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("remote_bot_capability_sheet"),
        backContentDescription = stringResource(R.string.workspace_settings_back),
    ) {
        if (saveError != null) {
            Text(
                text = saveError,
                style = DdType.bodySmall,
                color = colors.danger,
                modifier = Modifier.padding(horizontal = DdSpacing.Xxl, vertical = DdSpacing.Sm),
            )
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                DdEmptyState(
                    text = stringResource(
                        when (kind) {
                            WorkspaceCapabilityKind.Skills -> R.string.bot_capabilities_empty_skills
                            WorkspaceCapabilityKind.Plugins -> R.string.bot_capabilities_empty_plugins
                            WorkspaceCapabilityKind.Mcp -> R.string.bot_capabilities_empty_mcp
                        },
                    ),
                    icon = when (kind) {
                        WorkspaceCapabilityKind.Skills -> DdIcons.Sparkles
                        WorkspaceCapabilityKind.Plugins -> DdIcons.Puzzle
                        WorkspaceCapabilityKind.Mcp -> DdIcons.Plug
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = DdSpacing.Xxl, end = DdSpacing.Xxl, bottom = DdSpacing.Xxl),
            ) {
                itemsIndexed(items, key = { _, item -> item.first }) { index, (id, label) ->
                    val checked = id in enabledIds
                    DdListRow(
                        title = label,
                        enabled = !saving,
                        onClick = { toggle(id) },
                        trailing = {
                            DdSwitch(
                                checked = checked,
                                enabled = !saving,
                                onCheckedChange = { toggle(id) },
                                modifier = Modifier.testTag("remote_bot_capability_$id"),
                            )
                        },
                    )
                    if (index < items.lastIndex) DdRowDivider()
                }
            }
        }
    }
}

@Composable
private fun remoteCapabilityValue(count: Int?, loaded: Boolean): String {
    if (!loaded || count == null) return stringResource(R.string.workspace_settings_loading)
    return if (count == 0) {
        stringResource(R.string.bot_capabilities_none)
    } else {
        stringResource(R.string.bot_capabilities_count, count)
    }
}
