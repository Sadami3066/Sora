package io.github.sadami3066.sora.ui.navigation.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.core.AppDependencies
import io.github.sadami3066.sora.data.appHomeDirectory
import io.github.sadami3066.sora.ui.files.FileBrowserScreen
import io.github.sadami3066.sora.ui.files.RemoteFileBrowserScreen
import io.github.sadami3066.sora.ui.navigation.AppDestination

@Composable
internal fun FilesRoute(
    rootPath: String,
    initialDeviceId: String? = null,
    dependencies: AppDependencies? = null,
    selfDeviceId: String = "",
    localDeviceName: String = "",
    onOpenFile: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val privateRoot = remember(context) { appHomeDirectory(context) }
    val remoteDevicesState = dependencies?.remoteTransport?.devices?.collectAsStateWithLifecycle()
    FileBrowserScreen(
        initialPath = rootPath,
        privateRoot = privateRoot,
        initialDeviceId = initialDeviceId,
        selfDeviceId = selfDeviceId,
        localDeviceName = localDeviceName,
        remoteDevices = remoteDevicesState?.value.orEmpty(),
        localDeviceFileSystem = dependencies?.localDeviceFileSystem,
        remoteFileClient = dependencies?.remoteFileClient,
        onOpenFile = onOpenFile,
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
