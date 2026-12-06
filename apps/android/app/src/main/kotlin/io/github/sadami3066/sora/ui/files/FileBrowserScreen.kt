package io.github.sadami3066.sora.ui.files

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import io.github.sadami3066.sora.ui.common.DeviceFsDeviceOption
import io.github.sadami3066.sora.ui.common.DevicePathUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.FilePreviewKind
import io.github.sadami3066.sora.data.filePreviewKind
import io.github.sadami3066.sora.data.formatAttachmentSize
import io.github.sadami3066.sora.data.HostFiles
import io.github.sadami3066.sora.data.guessMime
import io.github.sadami3066.sora.data.hasSharedStorageAccess
import io.github.sadami3066.sora.data.sharedStorageDirectory
import io.github.sadami3066.sora.data.relay.DeviceFileSystemHandler
import io.github.sadami3066.sora.data.relay.DeviceFsRoot
import io.github.sadami3066.sora.design.DdChip
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSegmentedControl
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteFileResult
import io.github.sadami3066.sora.ui.common.LocalHostFiles
import java.io.File
import java.util.Locale
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FILE_BROWSER_ROW_MIN_HEIGHT_DP = 52

internal object FileBrowserPaths {
    fun childPath(current: String, name: String): String {
        val parent = normalize(current)
        val child = name.trim('/')
        return when {
            child.isEmpty() -> parent
            parent.isEmpty() -> child
            else -> "$parent/$child"
        }
    }

    fun parentPath(current: String): String = normalize(current).substringBeforeLast('/', "")

    private fun normalize(path: String): String =
        path.split('/').filter { it.isNotEmpty() }.joinToString("/")
}

private sealed interface FileBrowserListing {
    data object Loading : FileBrowserListing
    data class Ready(val entries: List<FileBrowserEntry>) : FileBrowserListing
    data object Failed : FileBrowserListing
}

private data class FileBrowserEntry(
    val name: String,
    val file: File,
    val directory: Boolean,
    val size: Long,
    val remotePath: String = "",
)

private enum class FileBrowserRoot {
    PRIVATE,
    SHARED,
    SYSTEM,
}

@Composable
fun FileBrowserScreen(
    initialPath: String,
    privateRoot: File,
    onOpenFile: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialDeviceId: String? = null,
    selfDeviceId: String = "",
    localDeviceName: String = "",
    remoteDevices: List<RemoteDeviceSummary> = emptyList(),
    localDeviceFileSystem: DeviceFileSystemHandler? = null,
    remoteFileClient: RemoteFileClient? = null,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hostFiles = LocalHostFiles.current
    val resolvedLocalId = selfDeviceId.ifBlank { "local" }
    val localDeviceLabel = localDeviceName.ifBlank { stringResource(R.string.files_device_local) }
    val deviceOptions = remember(resolvedLocalId, localDeviceLabel, remoteDevices) {
        buildList {
            add(DeviceFsDeviceOption(id = resolvedLocalId, label = localDeviceLabel, isLocal = true, platform = "android"))
            for (d in remoteDevices) {
                if (d.deviceId == resolvedLocalId) continue
                if (!d.online || RemoteFileClient.CAP_DEVICE_FS !in d.capabilities) continue
                add(DeviceFsDeviceOption(id = d.deviceId, label = d.name.ifBlank { d.deviceId }, isLocal = false, platform = d.platform))
            }
        }
    }
    var selectedDeviceId by rememberSaveable(initialDeviceId) {
        val preferred = initialDeviceId?.trim().orEmpty()
        mutableStateOf(
            if (preferred.isNotEmpty() && preferred != resolvedLocalId && preferred != "local") preferred else resolvedLocalId,
        )
    }
    val activeDevice = deviceOptions.firstOrNull { it.id == selectedDeviceId }
        ?: DeviceFsDeviceOption(id = selectedDeviceId, label = selectedDeviceId, isLocal = selectedDeviceId == resolvedLocalId)
    val isRemoteDevice = !activeDevice.isLocal && remoteFileClient != null

    val sharedRoot = remember { sharedStorageDirectory() }
    val systemRoot = remember { File(File.separator) }
    var localRoots by remember { mutableStateOf<List<DeviceFsRoot>>(emptyList()) }
    LaunchedEffect(localDeviceFileSystem) {
        if (localDeviceFileSystem != null) {
            localRoots = withContext(Dispatchers.IO) {
                runCatching { localDeviceFileSystem.roots() }.getOrDefault(emptyList())
            }
        }
    }
    var selectedLocalRootPath by rememberSaveable(initialPath, initialDeviceId) {
        val clean = DevicePathUtils.normalize(initialPath)
        val initialBase = when {
            initialDeviceId != null -> privateRoot.absolutePath
            clean == systemRoot.absolutePath -> systemRoot.absolutePath
            clean == sharedRoot.absolutePath || clean.startsWith(sharedRoot.absolutePath + File.separator) -> sharedRoot.absolutePath
            clean.startsWith(privateRoot.absolutePath + File.separator) || clean == privateRoot.absolutePath -> privateRoot.absolutePath
            clean.isNotEmpty() -> clean
            else -> privateRoot.absolutePath
        }
        mutableStateOf(initialBase)
    }
    val initialRoot = remember(initialPath, privateRoot, sharedRoot) {
        when {
            initialPath == systemRoot.absolutePath -> FileBrowserRoot.SYSTEM
            initialPath == sharedRoot.absolutePath ||
                initialPath.startsWith(sharedRoot.absolutePath + File.separator) -> FileBrowserRoot.SHARED
            else -> FileBrowserRoot.PRIVATE
        }
    }
    val initialRelative = remember(initialPath, initialRoot, privateRoot, sharedRoot) {
        val base = when (initialRoot) {
            FileBrowserRoot.PRIVATE -> privateRoot
            FileBrowserRoot.SHARED -> sharedRoot
            FileBrowserRoot.SYSTEM -> systemRoot
        }
        initialPath
            .takeIf { it.startsWith(base.absolutePath + File.separator) }
            ?.removePrefix(base.absolutePath + File.separator)
            .orEmpty()
    }
    var browsingRootName by rememberSaveable { mutableStateOf(initialRoot.name) }
    val browsingRoot = remember(browsingRootName) { FileBrowserRoot.valueOf(browsingRootName) }
    var pendingShared by remember { mutableStateOf(false) }
    var sharedStorageAccess by remember { mutableStateOf(hasSharedStorageAccess(context)) }
    val accessHint = stringResource(R.string.settings_linux_shared_storage_grant)
    val permissionHint = stringResource(R.string.settings_linux_shared_storage_permission)
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        sharedStorageAccess = granted || hasSharedStorageAccess(context)
        if (granted) {
            pendingShared = false
            browsingRootName = FileBrowserRoot.SHARED.name
            selectedLocalRootPath = sharedRoot.absolutePath
        } else {
            Toast.makeText(context, permissionHint, Toast.LENGTH_SHORT).show()
        }
    }
    LifecycleResumeEffect(Unit) {
        sharedStorageAccess = hasSharedStorageAccess(context)
        if (pendingShared && sharedStorageAccess) {
            pendingShared = false
            browsingRootName = FileBrowserRoot.SHARED.name
            selectedLocalRootPath = sharedRoot.absolutePath
        }
        onPauseOrDispose {}
    }
    val activeRoot = remember(localRoots, selectedLocalRootPath, browsingRoot, privateRoot, sharedRoot, systemRoot) {
        if (localRoots.isNotEmpty()) {
            File(selectedLocalRootPath.ifBlank { privateRoot.absolutePath })
        } else {
            when (browsingRoot) {
                FileBrowserRoot.PRIVATE -> privateRoot
                FileBrowserRoot.SHARED -> sharedRoot
                FileBrowserRoot.SYSTEM -> systemRoot
            }
        }
    }
    val initialRootKey = remember(initialRoot) { initialRoot.name }
    var relativePath by rememberSaveable(browsingRootName, selectedLocalRootPath) {
        mutableStateOf(
            if (localRoots.isNotEmpty()) {
                val base = DevicePathUtils.normalize(selectedLocalRootPath)
                val initNorm = DevicePathUtils.normalize(initialPath)
                if (initialDeviceId == null && initNorm.startsWith("$base/")) initNorm.removePrefix("$base/") else ""
            } else if (browsingRootName == initialRootKey) {
                initialRelative
            } else {
                ""
            },
        )
    }
    val directory = remember(activeRoot, relativePath) {
        if (relativePath.isEmpty()) activeRoot else File(activeRoot, relativePath)
    }

    // Remote device browsing state
    var remoteRoots by remember(selectedDeviceId) { mutableStateOf<List<DeviceFsRoot>>(emptyList()) }
    var remoteCurrentPath by rememberSaveable(selectedDeviceId) {
        val start = if (!activeDevice.isLocal && selectedDeviceId == initialDeviceId && initialPath.isNotBlank()) {
            DevicePathUtils.normalize(initialPath)
        } else {
            ""
        }
        mutableStateOf(start)
    }
    var newFolderOpen by remember { mutableStateOf(false) }
    var newFolderDraft by remember { mutableStateOf("") }
    var creatingFolder by remember { mutableStateOf(false) }
    var downloadingFile by remember { mutableStateOf(false) }
    val opFailedText = stringResource(R.string.files_remote_op_failed)
    val tooLargeText = stringResource(R.string.files_remote_too_large)

    var reloadEpoch by remember { mutableStateOf(0) }
    var listing by remember(directory, hostFiles, reloadEpoch, selectedDeviceId, remoteCurrentPath) {
        mutableStateOf<FileBrowserListing>(FileBrowserListing.Loading)
    }
    LaunchedEffect(selectedDeviceId, isRemoteDevice) {
        if (!isRemoteDevice || remoteFileClient == null) return@LaunchedEffect
        when (val res = remoteFileClient.deviceRoots(selectedDeviceId)) {
            is RemoteFileResult.Ok -> {
                remoteRoots = res.value.map { DeviceFsRoot(it.id, it.label, it.path, it.kind) }
                if (remoteCurrentPath.isBlank()) {
                    remoteCurrentPath = res.value.firstOrNull()?.path.orEmpty()
                }
            }
            is RemoteFileResult.Error -> {
                remoteRoots = emptyList()
                listing = FileBrowserListing.Failed
            }
        }
    }
    LaunchedEffect(directory, hostFiles, reloadEpoch, isRemoteDevice, selectedDeviceId, remoteCurrentPath) {
        if (isRemoteDevice && remoteFileClient != null) {
            if (remoteCurrentPath.isBlank()) return@LaunchedEffect
            listing = FileBrowserListing.Loading
            listing = when (val res = remoteFileClient.listDevice(selectedDeviceId, remoteCurrentPath)) {
                is RemoteFileResult.Ok -> {
                    val entries = res.value.entries
                        .filter { !it.name.startsWith(".") }
                        .map {
                            val abs = DevicePathUtils.normalize(
                                it.path.takeIf { p -> p.startsWith("/") || p.contains(":/") || p.contains(":\\") }
                                    ?: DevicePathUtils.join(remoteCurrentPath, it.name),
                            )
                            FileBrowserEntry(
                                name = it.name,
                                file = File(abs),
                                directory = it.isDirectory,
                                size = it.size,
                                remotePath = abs,
                            )
                        }
                    FileBrowserListing.Ready(entries)
                }
                is RemoteFileResult.Error -> FileBrowserListing.Failed
            }
        } else {
            listing = withContext(Dispatchers.IO) { readFileBrowserDirectory(directory, hostFiles) }
        }
    }
    val remoteParent = remember(remoteCurrentPath) { DevicePathUtils.parentOf(remoteCurrentPath) }
    val canGoUp = if (isRemoteDevice) remoteParent != null else relativePath.isNotEmpty()
    val goUp: () -> Unit = {
        if (isRemoteDevice) {
            val targetParent = remoteParent
            if (targetParent != null) {
                remoteCurrentPath = targetParent
            }
        } else {
            relativePath = FileBrowserPaths.parentPath(relativePath)
        }
    }
    val selectLocalRoot: (String, String) -> Unit = { id, path ->
        if (id == "shared" && !sharedStorageAccess) {
            pendingShared = true
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    "package:${context.packageName}".toUri(),
                )
                if (runCatching { context.startActivity(intent) }.isFailure) {
                    Toast.makeText(context, accessHint, Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            selectedLocalRootPath = path
            browsingRootName = when (id) {
                "shared" -> FileBrowserRoot.SHARED.name
                "root" -> FileBrowserRoot.SYSTEM.name
                else -> FileBrowserRoot.PRIVATE.name
            }
            relativePath = ""
        }
    }
    val selectRoot: (FileBrowserRoot) -> Unit = { target ->
        val path = when (target) {
            FileBrowserRoot.PRIVATE -> privateRoot.absolutePath
            FileBrowserRoot.SHARED -> sharedRoot.absolutePath
            FileBrowserRoot.SYSTEM -> systemRoot.absolutePath
        }
        val id = when (target) {
            FileBrowserRoot.PRIVATE -> "private"
            FileBrowserRoot.SHARED -> "shared"
            FileBrowserRoot.SYSTEM -> "root"
        }
        selectLocalRoot(id, path)
    }
    val resources = LocalResources.current
    val rootLabel = remember(localRoots, selectedLocalRootPath, browsingRoot, resources) {
        localRoots.firstOrNull { DevicePathUtils.normalize(it.path) == DevicePathUtils.normalize(selectedLocalRootPath) }?.label
            ?: when (browsingRoot) {
                FileBrowserRoot.SHARED -> resources.getString(R.string.files_root_shared)
                FileBrowserRoot.SYSTEM -> resources.getString(R.string.files_root_system)
                FileBrowserRoot.PRIVATE -> resources.getString(R.string.files_root_private)
            }
    }

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.files_back),
                tint = colors.ink,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            Text(
                text = if (isRemoteDevice) "${activeDevice.label} · ${stringResource(R.string.files_title)}" else stringResource(R.string.files_title),
                modifier = Modifier.weight(1f),
                style = DdType.heading,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DdIconButton(
                icon = DdIcons.Plus,
                enabled = !downloadingFile && (!isRemoteDevice || remoteCurrentPath.isNotBlank()),
                onClick = {
                    newFolderDraft = ""
                    newFolderOpen = true
                },
                contentDescription = stringResource(R.string.files_new_folder),
                tint = colors.ink,
                iconSize = 20.dp,
            )
        },
        modifier = modifier,
    ) {
        BackHandler(enabled = canGoUp, onBack = goUp)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = DdSpacing.Xxl),
        ) {
            if (deviceOptions.size > 1 || initialDeviceId != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = DdSpacing.Xs),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    deviceOptions.forEach { dev ->
                        DdChip(
                            text = dev.label,
                            selected = dev.id == selectedDeviceId,
                            onClick = {
                                selectedDeviceId = dev.id
                            },
                        )
                    }
                }
            }
            if (isRemoteDevice) {
                if (remoteRoots.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = DdSpacing.Xs),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        remoteRoots.forEach { root ->
                            DdChip(
                                text = root.label,
                                selected = DevicePathUtils.normalize(root.path) == DevicePathUtils.normalize(remoteCurrentPath),
                                onClick = { remoteCurrentPath = DevicePathUtils.normalize(root.path) },
                            )
                        }
                    }
                }
            } else if (localRoots.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = DdSpacing.Xs),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    localRoots.forEach { root ->
                        DdChip(
                            text = root.label,
                            selected = DevicePathUtils.normalize(root.path) == DevicePathUtils.normalize(selectedLocalRootPath),
                            onClick = { selectLocalRoot(root.id, root.path) },
                        )
                    }
                }
            } else {
                DdSegmentedControl(
                    options = listOf(
                        FileBrowserRoot.PRIVATE,
                        FileBrowserRoot.SHARED,
                        FileBrowserRoot.SYSTEM,
                    ),
                    selected = browsingRoot,
                    onSelect = selectRoot,
                    modifier = Modifier.fillMaxWidth().padding(top = DdSpacing.Xs),
                ) { root ->
                    when (root) {
                        FileBrowserRoot.PRIVATE -> stringResource(R.string.files_root_private)
                        FileBrowserRoot.SHARED -> stringResource(R.string.files_root_shared)
                        FileBrowserRoot.SYSTEM -> stringResource(R.string.files_root_system)
                    }
                }
            }
            Spacer(Modifier.height(DdSpacing.Sm))
            if (isRemoteDevice) {
                RemoteDevicePathRow(
                    currentPath = remoteCurrentPath,
                    canGoUp = canGoUp,
                    onUp = goUp,
                    onNavigate = { remoteCurrentPath = it },
                )
            } else {
                PathRow(
                    rootLabel = rootLabel,
                    relativePath = relativePath,
                    canGoUp = canGoUp,
                    onUp = goUp,
                    onNavigate = { relativePath = it },
                )
            }
            Spacer(Modifier.height(DdSpacing.Xs))
            DdRowDivider()
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(top = DdSpacing.Xs, bottom = DdSpacing.Xxl),
            ) {
                when (val current = listing) {
                    FileBrowserListing.Loading -> item(key = "loading") { BrowserLoading() }

                    FileBrowserListing.Failed -> item(key = "failed") {
                        BrowserMessage(
                            icon = DdIcons.Folder,
                            text = stringResource(R.string.files_unreadable),
                            action = {
                                DdTextAction(
                                    text = stringResource(R.string.files_retry),
                                    onClick = { reloadEpoch += 1 },
                                    color = colors.accent,
                                    modifier = Modifier.testTag("files_retry"),
                                )
                            },
                        )
                    }

                    is FileBrowserListing.Ready -> {
                        if (current.entries.isEmpty()) {
                            item(key = "empty") {
                                BrowserMessage(
                                    icon = DdIcons.Folder,
                                    text = stringResource(R.string.files_empty),
                                )
                            }
                        } else {
                            itemsIndexed(current.entries, key = { _, e -> e.remotePath.ifEmpty { e.file.absolutePath } }) { index, entry ->
                                Column {
                                    if (index > 0) DdRowDivider()
                                    FileRow(
                                        entry = entry,
                                        onClick = {
                                            if (entry.directory) {
                                                if (isRemoteDevice) {
                                                    remoteCurrentPath = entry.remotePath
                                                } else {
                                                    relativePath = FileBrowserPaths.childPath(relativePath, entry.name)
                                                }
                                            } else if (isRemoteDevice && remoteFileClient != null) {
                                                if (entry.size > RemoteFileClient.MAX_TRANSFER_BYTES) {
                                                    Toast.makeText(context, tooLargeText, Toast.LENGTH_SHORT).show()
                                                } else if (!downloadingFile) {
                                                    downloadingFile = true
                                                    scope.launch {
                                                        val cacheDir = File(context.cacheDir, "remote-files-cache/$selectedDeviceId")
                                                        val res = remoteFileClient.downloadDeviceToCacheFile(
                                                            deviceId = selectedDeviceId,
                                                            remotePath = entry.remotePath,
                                                            cacheDir = cacheDir,
                                                        )
                                                        downloadingFile = false
                                                        when (res) {
                                                            is RemoteFileResult.Ok -> onOpenFile(res.value.absolutePath)
                                                            is RemoteFileResult.Error -> {
                                                                Toast.makeText(context, opFailedText, Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    }
                                                }
                                            } else {
                                                onOpenFile(entry.file.absolutePath)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (newFolderOpen) {
        DdDialog(
            onDismissRequest = { if (!creatingFolder) newFolderOpen = false },
            title = stringResource(R.string.files_new_folder),
            content = {
                DdTextField(
                    value = newFolderDraft,
                    onValueChange = { newFolderDraft = it },
                    placeholder = stringResource(R.string.files_new_folder_placeholder),
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.files_cancel),
                    color = colors.inkSecondary,
                    enabled = !creatingFolder,
                    onClick = { newFolderOpen = false },
                )
                DdTextAction(
                    text = stringResource(R.string.files_new_folder_create),
                    color = colors.accent,
                    enabled = newFolderDraft.trim().isNotEmpty() && !creatingFolder,
                    onClick = {
                        val cleanName = newFolderDraft.trim()
                        creatingFolder = true
                        scope.launch {
                            val ok = if (isRemoteDevice && remoteFileClient != null) {
                                val target = DevicePathUtils.join(remoteCurrentPath, cleanName)
                                remoteFileClient.mkdirDevice(selectedDeviceId, target) is RemoteFileResult.Ok
                            } else {
                                withContext(Dispatchers.IO) {
                                    hostFiles.mkdir(File(directory, cleanName))
                                }
                            }
                            creatingFolder = false
                            if (ok) {
                                newFolderOpen = false
                                reloadEpoch += 1
                            } else {
                                Toast.makeText(context, opFailedText, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun RemoteDevicePathRow(
    currentPath: String,
    canGoUp: Boolean,
    onUp: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val colors = soraColors()
    val crumbs = remember(currentPath) { DevicePathUtils.breadcrumbs(currentPath) }
    val breadcrumbScroll = rememberScrollState()
    LaunchedEffect(currentPath) {
        breadcrumbScroll.animateScrollTo(breadcrumbScroll.maxValue)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canGoUp) {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onUp,
                contentDescription = stringResource(R.string.files_up),
                size = 44.dp,
                iconSize = 18.dp,
                tint = colors.inkSecondary,
            )
        } else {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                DdIcon(icon = DdIcons.Folder, tint = colors.inkTertiary, size = 16.dp)
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(breadcrumbScroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            crumbs.forEachIndexed { idx, crumb ->
                if (idx > 0) {
                    Text(
                        text = "/",
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
                val isLast = idx == crumbs.lastIndex
                BreadcrumbSegment(
                    label = crumb.label,
                    active = isLast,
                    enabled = !isLast,
                    onClick = { onNavigate(crumb.path) },
                )
            }
        }
    }
}

@Composable
private fun PathRow(
    rootLabel: String,
    relativePath: String,
    canGoUp: Boolean,
    onUp: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val colors = soraColors()
    val segments = remember(relativePath) {
        relativePath.split('/').filter { it.isNotEmpty() }
    }
    val breadcrumbScroll = rememberScrollState()
    LaunchedEffect(relativePath) {
        breadcrumbScroll.animateScrollTo(breadcrumbScroll.maxValue)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canGoUp) {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onUp,
                contentDescription = stringResource(R.string.files_up),
                modifier = Modifier.testTag("files_up"),
                size = 44.dp,
                iconSize = 18.dp,
                tint = colors.inkSecondary,
            )
        } else {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                DdIcon(
                    icon = DdIcons.Folder,
                    tint = colors.inkTertiary,
                    size = 16.dp,
                )
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(breadcrumbScroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BreadcrumbSegment(
                label = rootLabel,
                active = segments.isEmpty(),
                enabled = segments.isNotEmpty(),
                onClick = { onNavigate("") },
            )
            segments.forEachIndexed { index, segment ->
                Text(
                    text = "/",
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
                val targetPath = segments.take(index + 1).joinToString("/")
                val isLast = index == segments.lastIndex
                BreadcrumbSegment(
                    label = segment,
                    active = isLast,
                    enabled = !isLast,
                    onClick = { onNavigate(targetPath) },
                )
            }
        }
    }
}

@Composable
private fun BreadcrumbSegment(
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(8.dp),
        enabled = enabled,
        contentDescription = label,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            style = DdType.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = if (active) colors.ink else colors.inkSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun FileRow(entry: FileBrowserEntry, onClick: () -> Unit) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("file_row_${entry.name}"),
        shape = RectangleShape,
        contentDescription = entry.name,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = FILE_BROWSER_ROW_MIN_HEIGHT_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DdIcon(
                icon = if (entry.directory) DdIcons.Folder else fileEntryIcon(entry.name),
                tint = if (entry.directory) colors.inkSecondary else colors.inkTertiary,
                size = 16.dp,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = entry.name,
                modifier = Modifier.weight(1f),
                style = DdType.bodySmall,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.directory) {
                Spacer(Modifier.width(DdSpacing.Sm))
                DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 14.dp)
            } else {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = formatAttachmentSize(entry.size),
                    style = DdType.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = colors.inkTertiary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private fun fileEntryIcon(name: String): DdIcon = when (filePreviewKind(name, guessMime(name))) {
    FilePreviewKind.IMAGE -> DdIcons.Image
    FilePreviewKind.VIDEO -> DdIcons.Play
    FilePreviewKind.HTML -> DdIcons.Globe
    FilePreviewKind.CODE -> DdIcons.Terminal
    FilePreviewKind.MARKDOWN, FilePreviewKind.UNSUPPORTED -> DdIcons.File
}

@Composable
private fun BrowserLoading() {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        DdSpinner(size = 18.dp)
    }
}

@Composable
private fun BrowserMessage(
    icon: DdIcon,
    text: String,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = soraColors()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DdIcon(icon = icon, tint = colors.inkTertiary, size = 22.dp)
        Spacer(Modifier.height(DdSpacing.Md))
        Text(
            text = text,
            style = DdType.bodySmall,
            color = colors.inkSecondary,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(DdSpacing.Sm))
            action()
        }
    }
}

private fun readFileBrowserDirectory(directory: File, hostFiles: HostFiles): FileBrowserListing {
    val children = hostFiles.list(directory) ?: return FileBrowserListing.Failed
    val visible = children.filter { !it.name.startsWith(".") }
    val directories = visible
        .filter { hostFiles.isDirectory(it) }
        .sortedBy { it.name.lowercase(Locale.US) }
        .map { FileBrowserEntry(it.name, it, directory = true, size = 0L) }
    val files = visible
        .filter { hostFiles.isFile(it) }
        .sortedBy { it.name.lowercase(Locale.US) }
        .map { FileBrowserEntry(it.name, it, directory = false, size = hostFiles.length(it)) }
    return FileBrowserListing.Ready(directories + files)
}
