package io.github.sadami3066.sora.runtime

enum class ToolRiskLevel(val wire: String) {
    STANDARD("standard"),
    OUTSIDE_WORKSPACE("outside_workspace"),
    DESTRUCTIVE("destructive"),
}

enum class ToolApprovalReason(val wire: String) {
    COMMAND_EXECUTION("command_execution"),
    OUTSIDE_WORKSPACE_WRITE("outside_workspace_write"),
    DESTRUCTIVE_COMMAND("destructive_command"),
}

enum class ToolApprovalDecision(val wire: String) {
    ALLOW_ONCE("allow_once"),
    ALLOW_SESSION("allow_session"),
    DENY("deny"),
    ;

    companion object {
        fun parseWireOrNull(raw: String?): ToolApprovalDecision? {
            val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.wire.equals(clean, ignoreCase = true) }
        }
    }
}

data class PendingToolApproval(
    val id: String,
    val sessionId: String,
    val toolCallId: String,
    val toolName: String,
    val riskLevel: ToolRiskLevel,
    val reason: ToolApprovalReason,
    val command: String? = null,
    val path: String? = null,
    val workspaceRoot: String? = null,
    val detail: String,
    val createdAt: Long,
)

sealed interface ToolApprovalOutcome {
    data object Approved : ToolApprovalOutcome
    data class Denied(val reason: String? = null) : ToolApprovalOutcome
    data object Cancelled : ToolApprovalOutcome
}
