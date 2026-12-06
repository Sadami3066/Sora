package io.github.sadami3066.sora.runtime

internal class WorkspaceStoreDirectory(
    private val store: WorkspaceStore,
) : WorkspaceDirectory {
    override suspend fun read(): List<RuntimeWorkspace> = store.read()

    override suspend fun add(workspace: RuntimeWorkspace) = store.add(workspace)

    override suspend fun remove(id: String) = store.remove(id)

    override suspend fun readHomeDefaultModel(): ModelConfig? = store.readHomeDefaultModel()

    override suspend fun updateHomeDefaultModel(model: ModelConfig?) = store.updateHomeDefaultModel(model)

    override suspend fun readHomeProfile(): HomeWorkspaceProfile = store.readHomeProfile()

    override suspend fun updateHomeProfile(profile: HomeWorkspaceProfile) = store.updateHomeProfile(profile)

    override suspend fun isMemoryExcluded(sessionId: String): Boolean = store.isMemoryExcluded(sessionId)

    override suspend fun setMemoryExcluded(sessionId: String, excluded: Boolean) =
        store.setMemoryExcluded(sessionId, excluded)
}
