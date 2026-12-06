package io.github.sadami3066.sora.runtime.testing

import io.github.sadami3066.sora.sdk.mcp.config.McpServerConfig
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.SessionEngine
import io.github.sadami3066.sora.runtime.SessionHandle

class FakeSessionEngine(
    private val idPrefix: String = "session",
) : SessionEngine {
    val created = mutableListOf<FakeSessionHandle>()
    val configs = mutableListOf<ModelConfig>()
    val idsByFile = mutableMapOf<String, String>()
    var onCreated: (FakeSessionHandle) -> Unit = {}
    var onCreating: (suspend (String?) -> Unit)? = null
    var mcpServers: Map<String, McpServerConfig> = emptyMap()
    private var counter = 0
    val createCount: Int get() = created.size
    val handles: List<FakeSessionHandle> get() = created

    override suspend fun create(file: String?, config: ModelConfig): SessionHandle {
        onCreating?.invoke(file)
        val sessionId = file?.let { path -> idsByFile.getOrPut(path) { idPrefix + "-" + (++counter) } }
            ?: (idPrefix + "-" + (++counter))
        configs += config
        val handle = FakeSessionHandle(sessionId = sessionId, sessionFile = file)
        created += handle
        onCreated(handle)
        return handle
    }

    override suspend fun loadMcpServers(): Map<String, McpServerConfig> = mcpServers
}
