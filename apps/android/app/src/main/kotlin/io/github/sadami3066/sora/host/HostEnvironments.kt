package io.github.sadami3066.sora.host

import io.github.sadami3066.sora.runtime.host.HostAccess
import io.github.sadami3066.sora.runtime.host.HostAccessUnavailableException
import io.github.sadami3066.sora.runtime.host.HostCapabilities
import io.github.sadami3066.sora.runtime.host.HostEnvironment
import io.github.sadami3066.sora.runtime.host.StreamingShellExecutor
import io.github.sadami3066.sora.sdk.coding.tools.ShellExecutor
import okio.FileSystem

enum class RootBashReadiness {
    PREPARING,
    READY,
    FAILED,
}

private fun localPromptLines(bashReady: Boolean) = listOf(
    "Platform: Android phone (local mode).",
    "Shell: Alpine Linux via proot (${if (bashReady) "ready" else "not installed yet"}).",
    "File tools (read, write, edit, ls, grep, find) run on the Android host filesystem; bash runs inside Alpine proot. Workspace and shared storage match; /etc, /root, /usr and /tmp differ between them.",
)

private fun adbPromptLines(bashReady: Boolean) = listOf(
    "Platform: Android phone (ADB mode).",
    "Shell: Alpine Linux via proot (${if (bashReady) "ready" else "not installed yet"}).",
    "File tools (read, write, edit, ls, grep, find) run on the Android host filesystem; bash runs inside Alpine proot. Workspace and shared storage match; /etc, /root, /usr and /tmp differ between them.",
    "Android system commands run through system_shell (adb shell).",
)

private val rootPromptLines = listOf(
    "Platform: Android phone (root mode).",
    "Env: Alpine Linux chroot as real root (uid 0), Android filesystems at native paths.",
    "- /data (rw): Android /data. Other apps' private data: /data/data/<package>.",
    "- /system /vendor /product /system_ext /odm (ro): Android system files.",
    "- /sdcard = /storage/emulated/0 (rw), same data as /data/media/0.",
    "- /proc /sys /dev: host.",
    "Android system commands run through system_shell (root shell).",
    "/data/user/0/<package> and /data/data/<package> refer to the same app data; bash may show either form.",
    "File tools (read, write, edit, ls, grep, find) use the Android host filesystem; bash runs inside the Alpine chroot. Workspace, /data and /storage paths are shared; /etc, /root and /usr differ between them.",
)

class LocalHostEnvironment(
    private val prootBash: (String) -> ShellExecutor,
    sharedStorageEnabled: () -> Boolean,
    private val prootBashStreaming: (String) -> StreamingShellExecutor? = { null },
    private val bashAvailable: () -> Boolean = { false },
) : HostEnvironment {
    private val sharedStorage = sharedStorageEnabled

    override val access = HostAccess.LOCAL
    override val capabilities: HostCapabilities
        get() = HostCapabilities(bashAvailable = bashAvailable())
    override val sharedStorageEnabled: Boolean get() = sharedStorage()
    override val files: FileSystem = FileSystem.SYSTEM
    override val system: ShellExecutor? = null
    override val promptLines: List<String> get() = localPromptLines(bashAvailable())

    override fun bash(cwd: String): ShellExecutor = prootBash(cwd)
    override fun bashStreaming(cwd: String): StreamingShellExecutor? = prootBashStreaming(cwd)
}

class AdbHostEnvironment(
    private val prootBash: (String) -> ShellExecutor,
    sharedStorageEnabled: () -> Boolean,
    private val adbShell: ShellExecutor,
    private val prootBashStreaming: (String) -> StreamingShellExecutor? = { null },
    private val bashAvailable: () -> Boolean = { false },
) : HostEnvironment {
    private val sharedStorage = sharedStorageEnabled

    override val access = HostAccess.ADB
    override val capabilities: HostCapabilities
        get() = HostCapabilities(hasSystemShell = true, bashAvailable = bashAvailable(), hasScreenControl = true)
    override val sharedStorageEnabled: Boolean get() = sharedStorage()
    override val files: FileSystem = FileSystem.SYSTEM
    override val system: ShellExecutor = adbShell
    override val promptLines: List<String> get() = adbPromptLines(bashAvailable())

    override fun bash(cwd: String): ShellExecutor = prootBash(cwd)
    override fun bashStreaming(cwd: String): StreamingShellExecutor? = prootBashStreaming(cwd)
}

class RootHostEnvironment(
    private val chrootBash: (String) -> ShellExecutor,
    private val rootFiles: FileSystem,
    private val rootShell: ShellExecutor,
    sharedStorageEnabled: () -> Boolean,
    private val readiness: () -> RootBashReadiness,
    private val chrootStreaming: (String) -> StreamingShellExecutor? = { null },
) : HostEnvironment {
    private val sharedStorage = sharedStorageEnabled

    override val access = HostAccess.ROOT
    override val capabilities: HostCapabilities
        get() {
            val ready = readiness() == RootBashReadiness.READY
            return HostCapabilities(
                isRoot = true,
                hasSystemShell = true,
                canReadSystemData = true,
                bashAvailable = ready,
                hasScreenControl = true,
                rootLinuxReady = ready,
            )
        }
    override val sharedStorageEnabled: Boolean get() = sharedStorage()
    override val promptLines = rootPromptLines

    override fun bash(cwd: String): ShellExecutor {
        requireReady()
        return chrootBash(cwd)
    }

    override fun bashStreaming(cwd: String): StreamingShellExecutor? {
        requireReady()
        return chrootStreaming(cwd)
    }

    override val files: FileSystem
        get() {
            requireReady()
            return rootFiles
        }

    override val system: ShellExecutor
        get() {
            requireReady()
            return rootShell
        }

    private fun requireReady() {
        when (readiness()) {
            RootBashReadiness.READY -> Unit
            RootBashReadiness.PREPARING -> throw HostAccessUnavailableException("Root Linux is being prepared")
            RootBashReadiness.FAILED -> throw HostAccessUnavailableException("Root Linux preparation failed")
        }
    }
}
