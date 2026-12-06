package io.github.sadami3066.sora.ui.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.relay.DeviceFileSystemHandler
import io.github.sadami3066.sora.data.relay.DeviceFsRoot
import io.github.sadami3066.sora.design.DdChip
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSheet
import io.github.sadami3066.sora.design.DdSheetHeader
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.remote.RemoteDeviceSummary
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteFileResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class DevicePathCrumb(
    val label: String,
    val path: String,
)

internal object DevicePathUtils {
    private val WINDOWS_DRIVE_RE = Regex("^[A-Za-z]:")

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (WINDOWS_DRIVE_RE.containsMatchIn(trimmed)) {
            val forward = trimmed.replace('\\', '/')
            if (forward.length == 2) return "$forward/"
            if (forward.length == 3 && forward[2] == '/') return forward
            return forward.trimEnd('/')
        }
        val collapsed = trimmed.replace(Regex("/+"), "/")
        return if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
    }

    fun join(base: String, segment: String): String {
        val cleanSeg = segment.trim().trim('/', '\\')
        val cleanBase = normalize(base)
        if (cleanBase.isEmpty()) return cleanSeg
        if (cleanSeg.isEmpty()) return cleanBase
        if (cleanBase == "/") return "/$cleanSeg"
        if (cleanBase.length == 3 && WINDOWS_DRIVE_RE.containsMatchIn(cleanBase) && cleanBase[2] == '/') {
            return "$cleanBase$cleanSeg"
        }
        return "$cleanBase/$cleanSeg"
    }

    fun parentOf(absPath: String): String? {
        val clean = normalize(absPath)
        if (clean.isEmpty() || clean == "/") return null
        if (WINDOWS_DRIVE_RE.containsMatchIn(clean)) {
            if (clean.length == 3 && clean[2] == '/') return null
            val idx = clean.lastIndexOf('/')
            if (idx <= 2) return "${clean.take(2)}/"
            return clean.take(idx)
        }
        val idx = clean.lastIndexOf('/')
        return if (idx <= 0) "/" else clean.take(idx)
    }

    fun breadcrumbs(absPath: String): List<DevicePathCrumb> {
        val clean = normalize(absPath)
        if (clean.isEmpty()) return emptyList()
        if (WINDOWS_DRIVE_RE.containsMatchIn(clean)) {
            val driveRoot = "${clean.take(2)}/"
            val rest = clean.drop(3).split('/').filter { it.isNotEmpty() }
            val out = mutableListOf(DevicePathCrumb(clean.take(2), driveRoot))
            var acc = driveRoot
            for (seg in rest) {
                acc = join(acc, seg)
                out += DevicePathCrumb(seg, acc)
            }
            return out
        }
        if (clean.startsWith("/")) {
            val rest = clean.drop(1).split('/').filter { it.isNotEmpty() }
            val out = mutableListOf(DevicePathCrumb("/", "/"))
            var acc = ""
            for (seg in rest) {
                acc = "$acc/$seg"
                out += DevicePathCrumb(seg, acc)
            }
            return out
        }
        return listOf(DevicePathCrumb(clean, clean))
    }
}

internal data class DeviceFsDeviceOption(
    val id: String,
    val label: String,
    val isLocal: Boolean,
    val platform: String = "",
)

private data class FolderPickerEntry(
    val name: String,
    val path: String,
)

@Composable
internal fun DeviceFolderPickerSheet(
    title: String,
    selfDeviceId: String,
    localDeviceName: String,
    remoteDevices: List<RemoteDeviceSummary>,
    localDeviceFileSystem: DeviceFileSystemHandler?,
    remoteFileClient: RemoteFileClient?,
    initialDeviceId: String?,
    initialPath: String?,
    allowUnset: Boolean,
    lockedDeviceId: String? = null,
    onDismiss: () -> Unit,
    onSelect: (deviceId: String, path: String) -> Unit,
    onClear: () -> Unit = {},
) {
    val colors = soraColors()
    val scope = rememberCoroutineScope()
    val localLabel = localDeviceName.ifBlank { stringResource(R.string.files_device_local) }
    val resolvedLocalId = selfDeviceId.ifBlank { "local" }
    val lockedTarget = lockedDeviceId?.trim()?.takeIf { it.isNotEmpty() }

    val deviceOptions = remember(resolvedLocalId, localLabel, remoteDevices, localDeviceFileSystem, lockedTarget) {
        buildList {
            if (localDeviceFileSystem != null && (lockedTarget == null || lockedTarget == resolvedLocalId || lockedTarget == "local")) {
                add(
                    DeviceFsDeviceOption(
                        id = resolvedLocalId,
                        label = localLabel,
                        isLocal = true,
                        platform = "android",
                    ),
                )
            }
            for (d in remoteDevices) {
                if (d.deviceId == resolvedLocalId) continue
                if (lockedTarget != null && d.deviceId != lockedTarget) continue
                if (!d.online || RemoteFileClient.CAP_DEVICE_FS !in d.capabilities) continue
                add(
                    DeviceFsDeviceOption(
                        id = d.deviceId,
                        label = d.name.ifBlank { d.deviceId },
                        isLocal = false,
                        platform = d.platform,
                    ),
                )
            }
        }
    }

    var selectedDeviceId by remember(lockedTarget, deviceOptions) {
        val preferred = lockedTarget ?: initialDeviceId?.trim().orEmpty()
        val match = deviceOptions.firstOrNull { it.id == preferred } ?: deviceOptions.firstOrNull()
        mutableStateOf(match?.id ?: resolvedLocalId)
    }
    val activeDevice = deviceOptions.firstOrNull { it.id == selectedDeviceId }

    var roots by remember { mutableStateOf<List<DeviceFsRoot>>(emptyList()) }
    var currentPath by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf<List<FolderPickerEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolderOpen by remember { mutableStateOf(false) }
    var newFolderDraft by remember { mutableStateOf("") }
    var creatingFolder by remember { mutableStateOf(false) }

    suspend fun loadDirForDevice(device: DeviceFsDeviceOption?, targetPath: String): Boolean {
        if (device == null || targetPath.isBlank()) return false
        loading = true
        error = null
        var ok = false
        if (device.isLocal) {
            val fs = localDeviceFileSystem ?: run {
                loading = false
                return false
            }
            val res = withContext(Dispatchers.IO) { runCatching { fs.list(targetPath) } }
            res.onSuccess { (resolvedPath, items) ->
                ok = true
                currentPath = DevicePathUtils.normalize(resolvedPath.ifBlank { targetPath })
                folders = items
                    .filter { it.type == "directory" }
                    .map {
                        val next = DevicePathUtils.normalize(
                            it.path.takeIf { p -> p.startsWith("/") || p.contains(":/") || p.contains(":\\") }
                                ?: DevicePathUtils.join(currentPath, it.name),
                        )
                        FolderPickerEntry(name = it.name, path = next)
                    }
            }.onFailure { err ->
                error = err.message ?: err.toString()
            }
        } else {
            val client = remoteFileClient ?: run {
                loading = false
                return false
            }
            when (val res = client.listDevice(device.id, targetPath)) {
                is RemoteFileResult.Ok -> {
                    ok = true
                    val base = DevicePathUtils.normalize(res.value.path.ifBlank { targetPath })
                    currentPath = base
                    folders = res.value.entries
                        .filter { it.isDirectory }
                        .map {
                            val next = DevicePathUtils.normalize(
                                it.path.takeIf { p -> p.startsWith("/") || p.contains(":/") || p.contains(":\\") }
                                    ?: DevicePathUtils.join(base, it.name),
                            )
                            FolderPickerEntry(name = it.name, path = next)
                        }
                }
                is RemoteFileResult.Error -> error = res.message
            }
        }
        loading = false
        return ok
    }

    LaunchedEffect(selectedDeviceId) {
        val device = deviceOptions.firstOrNull { it.id == selectedDeviceId } ?: return@LaunchedEffect
        roots = emptyList()
        currentPath = ""
        folders = emptyList()
        loading = true
        error = null
        val loadedRoots: List<DeviceFsRoot> = if (device.isLocal) {
            withContext(Dispatchers.IO) {
                runCatching { localDeviceFileSystem?.roots().orEmpty() }.getOrDefault(emptyList())
            }
        } else {
            when (val res = remoteFileClient?.deviceRoots(device.id)) {
                is RemoteFileResult.Ok -> res.value.map {
                    DeviceFsRoot(id = it.id, label = it.label, path = it.path, kind = it.kind)
                }
                is RemoteFileResult.Error -> {
                    error = res.message
                    emptyList()
                }
                null -> emptyList()
            }
        }
        roots = loadedRoots
        val sameInitialDevice = initialDeviceId?.trim() == device.id ||
            (device.isLocal && initialDeviceId.isNullOrBlank())
        val preferred = if (sameInitialDevice) DevicePathUtils.normalize(initialPath?.trim().orEmpty()) else ""
        val firstRootPath = DevicePathUtils.normalize(loadedRoots.firstOrNull()?.path.orEmpty())
        val startPath = preferred.ifEmpty { firstRootPath }
        if (startPath.isNotEmpty()) {
            val loaded = loadDirForDevice(device, startPath)
            if (!loaded && preferred.isNotEmpty() && firstRootPath.isNotEmpty() && preferred != firstRootPath) {
                loadDirForDevice(device, firstRootPath)
            }
        } else {
            currentPath = ""
            folders = emptyList()
            loading = false
        }
    }

    val crumbs = remember(currentPath) { DevicePathUtils.breadcrumbs(currentPath) }
    val parentPath = remember(currentPath) { DevicePathUtils.parentOf(currentPath) }

    DdSheet(onDismiss = onDismiss) {
        DdSheetHeader(title = title, onClose = onDismiss)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = DdSpacing.Lg)
                .padding(bottom = DdSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(DdSpacing.Sm),
        ) {
            if (lockedTarget == null && deviceOptions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    deviceOptions.forEach { dev ->
                        DdChip(
                            text = dev.label,
                            selected = dev.id == selectedDeviceId,
                            icon = deviceChipIcon(dev.platform, dev.isLocal),
                            onClick = { selectedDeviceId = dev.id },
                        )
                    }
                }
            }

            if (roots.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    roots.forEach { root ->
                        val active = DevicePathUtils.normalize(root.path) == currentPath
                        DdChip(
                            text = root.label,
                            selected = active,
                            onClick = {
                                scope.launch { loadDirForDevice(activeDevice, root.path) }
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DdIconButton(
                    icon = DdIcons.ArrowUp,
                    enabled = parentPath != null && !loading,
                    onClick = {
                        val up = parentPath ?: return@DdIconButton
                        scope.launch { loadDirForDevice(activeDevice, up) }
                    },
                    contentDescription = stringResource(R.string.files_up),
                    iconSize = 18.dp,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    crumbs.forEachIndexed { idx, crumb ->
                        if (idx > 0) {
                            DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 12.dp)
                        }
                        val isLast = idx == crumbs.lastIndex
                        DdPressable(
                            onClick = { scope.launch { loadDirForDevice(activeDevice, crumb.path) } },
                            shape = RoundedCornerShape(6.dp),
                            contentDescription = crumb.label,
                        ) {
                            Text(
                                text = crumb.label,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                style = DdType.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isLast) colors.ink else colors.inkSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                DdIconButton(
                    icon = DdIcons.Plus,
                    enabled = currentPath.isNotBlank() && !loading,
                    onClick = {
                        newFolderDraft = ""
                        newFolderOpen = true
                    },
                    contentDescription = stringResource(R.string.files_new_folder),
                    iconSize = 18.dp,
                )
            }

            DdGroupCard(modifier = Modifier.fillMaxWidth().height(240.dp)) {
                when {
                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        DdSpinner(size = 20.dp)
                    }

                    folders.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.files_empty_folders),
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                        )
                    }

                    else -> LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        itemsIndexed(folders, key = { _, item -> item.path }) { idx, item ->
                            if (idx > 0) DdRowDivider()
                            DdPressable(
                                onClick = { scope.launch { loadDirForDevice(activeDevice, item.path) } },
                                shape = RectangleShape,
                                contentDescription = item.name,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = DdSpacing.RowHorizontal, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    DdIcon(icon = DdIcons.Folder, tint = colors.accent, size = 18.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = item.name,
                                        modifier = Modifier.weight(1f),
                                        style = DdType.bodySmall,
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    DdIcon(icon = DdIcons.ChevronRight, tint = colors.inkTertiary, size = 14.dp)
                                }
                            }
                        }
                    }
                }
            }

            if (!error.isNullOrBlank()) {
                Text(
                    text = error.orEmpty(),
                    style = DdType.bodySmall,
                    color = colors.danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DdSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (allowUnset) {
                    DdTextAction(
                        text = stringResource(R.string.files_default_folder),
                        color = colors.inkSecondary,
                        onClick = {
                            onClear()
                            onDismiss()
                        },
                    )
                }
                Spacer(Modifier.weight(1f))
                DdPrimaryButton(
                    text = stringResource(R.string.files_choose_current_folder),
                    enabled = currentPath.isNotBlank() && !loading && activeDevice != null && error == null,
                    onClick = {
                        val dev = activeDevice ?: return@DdPrimaryButton
                        onSelect(dev.id, currentPath)
                        onDismiss()
                    },
                )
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
                        val dev = activeDevice ?: return@DdTextAction
                        val target = DevicePathUtils.join(currentPath, cleanName)
                        creatingFolder = true
                        scope.launch {
                            val ok = if (dev.isLocal) {
                                withContext(Dispatchers.IO) {
                                    runCatching { localDeviceFileSystem?.mkdir(target) }.isSuccess
                                }
                            } else {
                                remoteFileClient?.mkdirDevice(dev.id, target) is RemoteFileResult.Ok
                            }
                            creatingFolder = false
                            if (ok) {
                                newFolderOpen = false
                                loadDirForDevice(dev, target)
                            }
                        }
                    },
                )
            },
        )
    }
}

private fun deviceChipIcon(platform: String, isLocal: Boolean) = when {
    isLocal -> DdIcons.Mobile
    platform.contains("mac", ignoreCase = true) || platform.contains("darwin", ignoreCase = true) -> DdIcons.Apple
    platform.contains("win", ignoreCase = true) -> DdIcons.Windows
    platform.contains("android", ignoreCase = true) || platform.contains("ios", ignoreCase = true) -> DdIcons.Mobile
    else -> DdIcons.Desktop
}
