package io.github.sadami3066.sora.ui.chat.state

import io.github.sadami3066.sora.runtime.ConversationQueries
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.WorkspaceAdmin
import io.github.sadami3066.sora.ui.common.chat.ChatUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class WorkspaceController(
    private val runtime: WorkspaceAdmin,
    private val queries: ConversationQueries,
    private val ioDispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val state: () -> ChatUiState,
    private val update: ((ChatUiState) -> ChatUiState) -> Unit,
    private val selectWorkspace: (String) -> Unit,
    private val refreshWorkspaces: suspend () -> Unit,
    private val userFacingError: (String) -> String,
    private val createWorkspaceFailedText: () -> String,
) {
    fun create(
        name: String,
        avatar: String? = null,
        intro: String? = null,
        enabledInSuper: Boolean = true,
        customCwd: String? = null,
        onCreated: () -> Unit = {},
    ) {
        scope.launch {
            try {
                val workspace = withContext(ioDispatcher) {
                    runtime.createWorkspaceWithCustomCwd(name, avatar, intro, customCwd).also { created ->
                        if (!enabledInSuper) {
                            runtime.updateWorkspaceSuperEnabled(created.id, false)
                        }
                    }
                }
                val workspaces = withContext(ioDispatcher) { queries.workspaces() }
                update { it.copy(workspaces = workspaces) }
                selectWorkspace(workspace.id)
                onCreated()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    fun updateProfile(workspaceId: String, avatar: String?, intro: String?) {
        scope.launch {
            try {
                withContext(ioDispatcher) { runtime.updateWorkspaceProfile(workspaceId, avatar, intro) }
                refreshWorkspaces()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    fun updateDefaultModel(workspaceId: String, model: ModelConfig?) {
        scope.launch {
            try {
                withContext(ioDispatcher) { runtime.updateWorkspaceDefaultModel(workspaceId, model) }
                refreshWorkspaces()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    fun updateSuperEnabled(workspaceId: String, enabled: Boolean) {
        scope.launch {
            try {
                withContext(ioDispatcher) { runtime.updateWorkspaceSuperEnabled(workspaceId, enabled) }
                refreshWorkspaces()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    fun updateCustomCwd(workspaceId: String, customCwd: String?) {
        scope.launch {
            try {
                withContext(ioDispatcher) { runtime.updateWorkspaceCustomCwd(workspaceId, customCwd) }
                refreshWorkspaces()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    fun rename(workspaceId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            try {
                withContext(ioDispatcher) { runtime.renameWorkspace(workspaceId, trimmed) }
                refreshWorkspaces()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    fun delete(workspaceId: String, onDeleted: () -> Unit = {}) {
        if (workspaceId == HOME_ID) return
        scope.launch {
            try {
                withContext(ioDispatcher) { runtime.deleteWorkspace(workspaceId) }
                onDeleted()
                if (state().currentWorkspaceId == workspaceId) {
                    val workspaces = withContext(ioDispatcher) { queries.workspaces() }
                    val home = workspaces.firstOrNull { it.isHome } ?: workspaces.firstOrNull()
                    if (home != null) selectWorkspace(home.id) else refreshWorkspaces()
                } else {
                    refreshWorkspaces()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update { it.copy(error = userFacingError(error.message ?: createWorkspaceFailedText())) }
            }
        }
    }

    companion object {
        const val HOME_ID = "home"
    }
}
