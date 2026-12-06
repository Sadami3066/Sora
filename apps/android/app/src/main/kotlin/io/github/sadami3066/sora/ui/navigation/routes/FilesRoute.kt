package io.github.sadami3066.sora.ui.navigation.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.core.AppDependencies
import io.github.sadami3066.sora.ui.files.RemoteFileBrowserScreen
import io.github.sadami3066.sora.ui.files.WorkspaceFileBrowserScreen
import io.github.sadami3066.sora.ui.files.WorkspaceFileSource
import io.github.sadami3066.sora.ui.navigation.AppDestination
import java.io.File

@Composable
internal fun FilesRoute(
    rootPath: String,
    title: String? = null,
    localDeviceName: String = "",
    onBack: () -> Unit,
) {
    val rootDir = remember(rootPath) { File(rootPath) }
    val resolvedTitle = title?.trim()?.takeIf { it.isNotEmpty() }
        ?: rootDir.name.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.files_remote_title)
    val resolvedDevice = localDeviceName.trim().takeIf { it.isNotEmpty() }
        ?: LocalContext.current.getString(R.string.files_device_local)
    WorkspaceFileBrowserScreen(
        source = WorkspaceFileSource.Local(
            rootDir = rootDir,
            title = resolvedTitle,
            deviceName = resolvedDevice,
        ),
        onBack = onBack,
    )
}

@Composable
internal fun RemoteFilesRoute(
    destination: AppDestination.RemoteFiles,
    dependencies: AppDependencies,
    onBack: () -> Unit,
) {
    RemoteFileBrowserScreen(
        deviceId = destination.deviceId,
        deviceName = destination.deviceName,
        botId = destination.botId,
        botName = destination.botName,
        remoteFileClient = dependencies.remoteFileClient,
        transport = dependencies.remoteTransport,
        onBack = onBack,
    )
}
