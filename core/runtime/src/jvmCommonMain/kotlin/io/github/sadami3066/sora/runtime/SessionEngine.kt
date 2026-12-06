package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.mcp.config.McpServerConfig

interface SessionEngine {
    suspend fun create(file: String?, config: ModelConfig): SessionHandle
    suspend fun loadMcpServers(): Map<String, McpServerConfig>
}

data class HomeWorkspaceProfile(
    val name: String = AgentRuntimeHost.HOME_NAME,
    val avatar: String? = null,
    val intro: String? = null,
    val enabledInSuper: Boolean = true,
    val customCwd: String? = null,
)

interface WorkspaceDirectory {
    suspend fun read(): List<RuntimeWorkspace>
    suspend fun add(workspace: RuntimeWorkspace)
    suspend fun remove(id: String)
    suspend fun readHomeDefaultModel(): ModelConfig? = null
    suspend fun updateHomeDefaultModel(model: ModelConfig?) = Unit
    suspend fun readHomeProfile(): HomeWorkspaceProfile = HomeWorkspaceProfile()
    suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) = Unit
    suspend fun isMemoryExcluded(sessionId: String): Boolean = false
    suspend fun setMemoryExcluded(sessionId: String, excluded: Boolean) = Unit
}
