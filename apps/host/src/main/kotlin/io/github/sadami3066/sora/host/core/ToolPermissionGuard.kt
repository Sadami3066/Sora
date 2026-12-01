package io.github.sadami3066.sora.host.core

import io.github.sadami3066.sora.runtime.SessionBinding
import io.github.sadami3066.sora.runtime.ToolApprovalCenter
import io.github.sadami3066.sora.runtime.ToolApprovalOutcome
import io.github.sadami3066.sora.runtime.ToolApprovalReason
import io.github.sadami3066.sora.runtime.ToolRiskLevel
import io.github.sadami3066.sora.sdk.ai.RunSignal
import io.github.sadami3066.sora.sdk.coding.tools.CodingTool
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class PermissionMode(val wire: String) {
    READ_ONLY("read_only"),
    ASK_COMMANDS("ask_commands"),
    WORKSPACE_AUTO("workspace_auto"),
    FULL_AUTO("full_auto"),
    ;

    companion object {
        fun parseWireOrNull(raw: String?): PermissionMode? {
            val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.wire.equals(clean, ignoreCase = true) }
        }

        fun fromWire(raw: String?): PermissionMode = parseWireOrNull(raw) ?: WORKSPACE_AUTO
    }
}

sealed interface ToolApprovalPolicy {
    data class Interactive(
        val modeProvider: () -> PermissionMode,
        val toolApprovalCenter: ToolApprovalCenter,
        val canPromptInteractively: (String) -> Boolean = { true },
    ) : ToolApprovalPolicy

    data object Autonomous : ToolApprovalPolicy
}

/**
 * Unified 4-tier tool permission enforcement across all local sessions & workers:
 * - `read_only`: denies mutating file tools and shell/job execution tools.
 * - `ask_commands`: allows in-workspace edits, prompts via ToolApprovalCenter before shell/job/outside-workspace writes.
 * - `workspace_auto`: auto-runs in-workspace edits and normal commands; prompts for destructive commands or outside-workspace writes.
 * - `full_auto`: executes without interactive prompts.
 */
object ToolPermissionGuard {
    private val FILE_MUTATION_TOOLS = setOf("write", "edit")
    private val SHELL_TOOLS = setOf("bash", "job")
    private val READ_ONLY_MUTATING_TOOLS = setOf("timer", "goal", "memory_dispatch", "browser", "tool_execute")
    private val READ_ONLY_BROWSER_ACTIONS = setOf(
        "read", "snapshot", "screenshot", "list_tabs", "tabs", "get_text", "content", "state", "info", "status",
    )
    private val GUARDED_TOOLS = FILE_MUTATION_TOOLS + SHELL_TOOLS + READ_ONLY_MUTATING_TOOLS

    private val DESTRUCTIVE_PATTERNS = listOf(
        Regex("""(?:^|[\s;|&(])(?:/(?:usr/)?bin/)?rm\s+-[a-zA-Z]*[rf][a-zA-Z]*\s+(/|~|\${'$'}HOME|\.\.)"""),
        Regex("""(?:^|[\s;|&(])(?:/(?:usr/)?bin/)?rm\s+(?:-[a-zA-Z]*r[a-zA-Z]*f|-[a-zA-Z]*f[a-zA-Z]*r|-r\s+-f|-f\s+-r|--recursive\s+--force|--force\s+--recursive)\b"""),
        Regex("""\bsudo\b"""),
        Regex("""\bgit\s+push\s+.*(--force(?:-with-lease)?|-f)\b"""),
        Regex("""\bgit\s+reset\s+--hard\b"""),
        Regex("""\bgit\s+clean\s+-[a-zA-Z]*f"""),
        Regex("""\b(mkfs|fdisk|parted|shutdown|reboot|poweroff|halt)\b"""),
        Regex("""\bdd\s+if="""),
        Regex("""\bchmod\s+-R\s+777\b"""),
        Regex("""\b(curl|wget)\b[^|]*\|\s*(sh|bash|zsh)\b"""),
    )

    fun isDestructiveCommand(command: String): Boolean {
        val norm = command.trim()
        if (norm.isEmpty()) return false
        return DESTRUCTIVE_PATTERNS.any { it.containsMatchIn(norm) }
    }

    fun isOutsideWorkspace(workspaceRoot: File, targetPath: String?): Boolean {
        val clean = targetPath?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val rootReal = runCatching { workspaceRoot.toPath().toRealPath() }.getOrNull() ?: return true
        val candidate = File(clean)
        val raw = if (candidate.isAbsolute) candidate.toPath().normalize() else rootReal.resolve(clean).normalize()
        // Walk up using NOFOLLOW_LINKS so broken/dangling symlinks are never silently skipped.
        var ancestor: Path? = raw
        val trailing = mutableListOf<Path>()
        while (ancestor != null && !Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
            ancestor.fileName?.let { trailing.add(0, it) }
            ancestor = ancestor.parent
        }
        val existing = ancestor ?: return true
        if (Files.isSymbolicLink(existing)) {
            // If symlink is broken or points outside rootReal, treat as outside!
            val linkTargetReal = runCatching { existing.toRealPath() }.getOrNull() ?: return true
            if (!linkTargetReal.startsWith(rootReal)) return true
        }
        val resolvedReal = runCatching {
            var base = existing.toRealPath()
            for (seg in trailing) base = base.resolve(seg)
            base.normalize()
        }.getOrNull() ?: return true
        return !resolvedReal.startsWith(rootReal)
    }

    fun createInterceptor(
        policy: ToolApprovalPolicy,
        workspaceRoot: File,
    ): ((CodingTool, SessionBinding) -> CodingTool)? = when (policy) {
        is ToolApprovalPolicy.Interactive -> { tool, binding ->
            wrapTool(
                tool = tool,
                binding = binding,
                workspaceRoot = workspaceRoot,
                modeProvider = policy.modeProvider,
                toolApprovalCenter = policy.toolApprovalCenter,
                canPromptInteractively = policy.canPromptInteractively,
            )
        }
        ToolApprovalPolicy.Autonomous -> null
    }

    fun wrapTool(
        tool: CodingTool,
        binding: SessionBinding,
        workspaceRoot: File,
        modeProvider: () -> PermissionMode,
        toolApprovalCenter: ToolApprovalCenter,
        canPromptInteractively: (String) -> Boolean = { true },
    ): CodingTool {
        val isMcpTool = tool.name.startsWith("mcp__")
        if (tool.name !in GUARDED_TOOLS && !isMcpTool) return tool
        val original = tool
        return CodingTool(
            name = original.name,
            description = original.description,
            parameters = original.parameters,
            label = original.label,
            promptSnippet = original.promptSnippet,
            promptGuidelines = original.promptGuidelines,
            prepareArguments = original.prepareArguments,
            execute = { callId, args, signal, update ->
                val sessionId = binding.current()?.sessionId.orEmpty()
                val effectiveMode = modeProvider()
                val denial = checkAndApprove(
                    toolName = original.name,
                    args = args,
                    mode = effectiveMode,
                    workspaceRoot = workspaceRoot,
                    sessionId = sessionId,
                    callId = callId,
                    signal = signal,
                    toolApprovalCenter = toolApprovalCenter,
                    canPromptInteractively = canPromptInteractively,
                )
                if (denial != null) {
                    throw IllegalStateException(denial)
                }
                original.execute(callId, args, signal, update)
            },
        )
    }

    private suspend fun checkAndApprove(
        toolName: String,
        args: JsonObject,
        mode: PermissionMode,
        workspaceRoot: File,
        sessionId: String,
        callId: String,
        signal: RunSignal?,
        toolApprovalCenter: ToolApprovalCenter,
        canPromptInteractively: (String) -> Boolean,
    ): String? {
        val action = (args["action"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.US).orEmpty()
        // For the unified `job` tool, read-only queries AND cancelling an existing job (`kill`) are always permitted;
        // `bash(run_in_background=true)` is handled via `bash` permission checks.
        val isJobTool = toolName == "job"
        if (isJobTool && action in setOf("list", "status", "output", "read", "kill")) return null

        // For non-shell / non-file tools that we only guard in READ_ONLY mode:
        val isMcpTool = toolName.startsWith("mcp__")
        val isReadOnlyOnlyGuard = toolName in READ_ONLY_MUTATING_TOOLS || isMcpTool
        if (isReadOnlyOnlyGuard) {
            if (mode != PermissionMode.READ_ONLY) return null
            val allowedInReadOnly = when (toolName) {
                "timer" -> action in setOf("list", "get")
                "goal" -> action == "get"
                "browser" -> action in READ_ONLY_BROWSER_ACTIONS
                else -> false
            }
            if (allowedInReadOnly) return null
            return "Current permission mode is Read-Only; '$toolName' is not permitted. Switch permission mode first."
        }

        if (mode == PermissionMode.FULL_AUTO) return null
        if (mode == PermissionMode.READ_ONLY) {
            return "Current permission mode is Read-Only; '$toolName' is not permitted. Switch permission mode or approve the plan first."
        }

        val isJobExec = isJobTool && action != "kill"
        val isShellExec = toolName == "bash" || isJobExec
        val command = (args["command"] as? JsonPrimitive)?.contentOrNull?.trim()
        val path = (args["path"] as? JsonPrimitive)?.contentOrNull?.trim()
        val outsideWs = toolName in FILE_MUTATION_TOOLS && isOutsideWorkspace(workspaceRoot, path)
        val destructive = isShellExec && !command.isNullOrEmpty() && isDestructiveCommand(command)

        val needsPrompt = when (mode) {
            PermissionMode.ASK_COMMANDS -> isShellExec || outsideWs
            PermissionMode.WORKSPACE_AUTO -> destructive || outsideWs
            PermissionMode.READ_ONLY, PermissionMode.FULL_AUTO -> false
        }
        if (!needsPrompt) return null
        if (sessionId.isBlank()) {
            return "Approval required for '$toolName' but no active session is bound."
        }
        if (!canPromptInteractively(sessionId)) {
            return "Action '$toolName' requires interactive approval on the host computer, which currently has no active UI connected. Open Sora on the host or adjust this assistant's permission mode."
        }

        val detail = when {
            !command.isNullOrEmpty() -> command.take(500)
            !path.isNullOrEmpty() -> path.take(500)
            else -> toolName
        }
        val riskLevel = when {
            destructive -> ToolRiskLevel.DESTRUCTIVE
            outsideWs -> ToolRiskLevel.OUTSIDE_WORKSPACE
            else -> ToolRiskLevel.STANDARD
        }
        val reason = when {
            destructive -> ToolApprovalReason.DESTRUCTIVE_COMMAND
            outsideWs -> ToolApprovalReason.OUTSIDE_WORKSPACE_WRITE
            else -> ToolApprovalReason.COMMAND_EXECUTION
        }
        val outcome = toolApprovalCenter.requestApproval(
            sessionId = sessionId,
            toolCallId = callId,
            toolName = toolName,
            riskLevel = riskLevel,
            reason = reason,
            command = command?.take(500),
            path = path?.take(500),
            workspaceRoot = workspaceRoot.absolutePath,
            detail = detail,
            signal = signal,
        )
        return when (outcome) {
            ToolApprovalOutcome.Approved -> null
            is ToolApprovalOutcome.Denied ->
                outcome.reason?.let { "User denied permission for '$toolName': $it" }
                    ?: "User denied permission for '$toolName'."
            ToolApprovalOutcome.Cancelled -> "Permission request was cancelled."
        }
    }
}
