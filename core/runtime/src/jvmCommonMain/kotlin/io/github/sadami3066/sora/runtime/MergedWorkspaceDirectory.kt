package io.github.sadami3066.sora.runtime

internal class MergedWorkspaceDirectory(
    private val local: WorkspaceDirectory,
    private val remote: suspend () -> List<RuntimeWorkspace>,
) : WorkspaceDirectory {
    override suspend fun read(): List<RuntimeWorkspace> = local.read() + remote()

    override suspend fun add(workspace: RuntimeWorkspace) {
        if (workspace.remote == null) local.add(workspace)
    }

    override suspend fun remove(id: String) {
        local.remove(id)
    }

    override suspend fun readHomeDefaultModel(): ModelConfig? = local.readHomeDefaultModel()

    override suspend fun updateHomeDefaultModel(model: ModelConfig?) = local.updateHomeDefaultModel(model)

    override suspend fun readHomeProfile(): HomeWorkspaceProfile = local.readHomeProfile()

    override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) = local.updateHomeProfile(profile)

    override suspend fun isMemoryExcluded(sessionId: String): Boolean = local.isMemoryExcluded(sessionId)

    override suspend fun setMemoryExcluded(sessionId: String, excluded: Boolean) =
        local.setMemoryExcluded(sessionId, excluded)
}
