package io.github.sadami3066.sora.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.relay.RelayLiveState
import io.github.sadami3066.sora.data.relay.RemoteCallCodes
import io.github.sadami3066.sora.remote.RemoteAgentTransport
import io.github.sadami3066.sora.remote.RemoteArtifactClient
import io.github.sadami3066.sora.remote.RemoteArtifactResult
import io.github.sadami3066.sora.remote.RemoteFileClient
import io.github.sadami3066.sora.remote.RemoteFileResult
import io.github.sadami3066.sora.ui.common.chat.RemotePresentContext
import java.io.File

@Composable
internal fun rememberRemotePresentContext(
    deviceId: String?,
    deviceName: String,
    botId: String?,
    attachmentRoot: File,
    isRemoteOnline: Boolean,
    relayState: RelayLiveState,
    remoteTransport: RemoteAgentTransport,
    remoteArtifactClient: RemoteArtifactClient,
    remoteFileClient: RemoteFileClient? = null,
): RemotePresentContext? {
    val peerUpgradeMsg = stringResource(R.string.drawer_remote_peer_upgrade)
    val actionFailedMsg = stringResource(R.string.drawer_remote_action_failed)
    val offlineMsg = stringResource(R.string.drawer_remote_device_offline)
    val timeoutMsg = stringResource(R.string.drawer_remote_timeout)
    return remember(
        deviceId,
        deviceName,
        botId,
        attachmentRoot,
        isRemoteOnline,
        relayState,
        remoteFileClient,
        peerUpgradeMsg,
        actionFailedMsg,
        offlineMsg,
        timeoutMsg,
    ) {
        if (deviceId.isNullOrBlank() || botId.isNullOrBlank()) {
            null
        } else {
            val online = relayState == RelayLiveState.Online && isRemoteOnline
            val supportsArtifacts = online &&
                remoteTransport.supportsPeerCapability(
                    deviceId,
                    RemoteArtifactClient.CAP_PRESENT_ARTIFACTS,
                )
            val supportsDeviceFs = online &&
                remoteFileClient != null &&
                remoteTransport.supportsPeerCapability(deviceId, RemoteFileClient.CAP_DEVICE_FS)
            val supportsWorkspaceFiles = online &&
                remoteFileClient != null &&
                remoteTransport.supportsPeerCapability(deviceId, RemoteFileClient.CAP_WORKSPACE_FILES)

            fun mapErrorMessage(code: String): String = when (code) {
                RemoteCallCodes.NOT_CONNECTED,
                RemoteCallCodes.DISCONNECTED,
                "device_offline",
                -> offlineMsg
                "capability_unavailable" -> peerUpgradeMsg
                RemoteCallCodes.TIMEOUT -> timeoutMsg
                else -> actionFailedMsg
            }

            object : RemotePresentContext {
                override val deviceName: String = deviceName
                override val supportsArtifacts: Boolean = supportsArtifacts
                override val supportsPathFallback: Boolean = supportsDeviceFs || supportsWorkspaceFiles

                override fun cachedFile(artifactId: String, name: String, size: Long?): File? =
                    remoteArtifactClient.cachedFile(attachmentRoot, artifactId, name, size)

                override fun cachedFileByPath(path: String, name: String): File? {
                    val fileClient = remoteFileClient ?: return null
                    return RemotePresentPathFallback.cachedFile(
                        rawPath = path,
                        deviceId = deviceId,
                        botId = botId,
                        attachmentRoot = attachmentRoot,
                        supportsDeviceFs = supportsDeviceFs,
                        supportsWorkspaceFiles = supportsWorkspaceFiles,
                        cachedDeviceFile = fileClient::cachedDeviceFile,
                        cachedWorkspaceFile = fileClient::cachedWorkspaceFile,
                    )
                }

                override suspend fun fetch(
                    artifactId: String,
                    name: String,
                    size: Long?,
                    onProgress: (Long, Long) -> Unit,
                ): Result<File> = when (
                    val res = remoteArtifactClient.fetch(
                        deviceId = deviceId,
                        botId = botId,
                        workspaceRoot = attachmentRoot,
                        artifactId = artifactId,
                        name = name,
                        expectedSize = size,
                        onProgress = onProgress,
                    )
                ) {
                    is RemoteArtifactResult.Ok -> Result.success(res.file)
                    RemoteArtifactResult.PeerUpgradeRequired ->
                        Result.failure(IllegalStateException(peerUpgradeMsg))
                    is RemoteArtifactResult.Error ->
                        Result.failure(IllegalStateException(mapErrorMessage(res.code)))
                }

                override suspend fun fetchByPath(
                    path: String,
                    name: String,
                    onProgress: (Long, Long) -> Unit,
                ): Result<File> {
                    val fileClient = remoteFileClient
                        ?: return Result.failure(IllegalStateException(actionFailedMsg))
                    return RemotePresentPathFallback.fetchByPath(
                        cleanPath = path,
                        deviceId = deviceId,
                        botId = botId,
                        attachmentRoot = attachmentRoot,
                        supportsDeviceFs = supportsDeviceFs,
                        supportsWorkspaceFiles = supportsWorkspaceFiles,
                        actionFailedMsg = actionFailedMsg,
                        peerUpgradeMsg = peerUpgradeMsg,
                        mapErrorMessage = ::mapErrorMessage,
                        downloadDevice = { dev, remotePath, root, cb ->
                            fileClient.downloadDeviceToCacheFile(dev, remotePath, root) { p ->
                                cb(p.transferred, p.total)
                            }
                        },
                        downloadWorkspace = { dev, bId, relPath, root, cb ->
                            fileClient.downloadToCacheFile(dev, bId, relPath, root) { p ->
                                cb(p.transferred, p.total)
                            }
                        },
                        onProgress = onProgress,
                    )
                }
            }
        }
    }
}
