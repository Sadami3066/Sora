package io.github.sadami3066.sora.ui.workspaces

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.SkillRepository
import io.github.sadami3066.sora.data.WorkspaceToolPolicy
import io.github.sadami3066.sora.data.WorkspaceToolPolicyStore
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.plugin.manager.PluginManagerFacade
import io.github.sadami3066.sora.runtime.McpConfigStore
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import kotlinx.coroutines.launch

internal enum class WorkspaceCapabilityKind { Skills, Plugins, Mcp }

private data class CapabilityItem(val id: String, val label: String)

@Composable
internal fun WorkspaceCapabilitySheet(
    workspace: RuntimeWorkspace,
    kind: WorkspaceCapabilityKind,
    store: WorkspaceToolPolicyStore,
    skillRepository: SkillRepository,
    pluginManager: PluginManagerFacade,
    mcpConfigStore: McpConfigStore,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<CapabilityItem>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var policy by remember { mutableStateOf(effectivePolicy(workspace, store)) }

    fun reload() {
        scope.launch {
            loading = true
            val loaded = when (kind) {
                WorkspaceCapabilityKind.Skills -> skillRepository.list().getOrNull()
                    ?.map { CapabilityItem(it.name, it.name) }
                    .orEmpty()

                WorkspaceCapabilityKind.Plugins -> pluginManager.state.value.plugins
                    .filter { it.enabled }
                    .map { CapabilityItem(it.id, it.name) }

                WorkspaceCapabilityKind.Mcp -> runCatching { mcpConfigStore.load().servers.keys }
                    .getOrDefault(emptySet())
                    .sorted()
                    .map { CapabilityItem(it, it) }
            }
            policy = effectivePolicy(workspace, store)
            items = loaded
            selected = when (kind) {
                WorkspaceCapabilityKind.Skills -> policy.enabledSkills(loaded.mapTo(mutableSetOf()) { it.id })
                WorkspaceCapabilityKind.Plugins -> policy.enabledPlugins(loaded.mapTo(mutableSetOf()) { it.id })
                WorkspaceCapabilityKind.Mcp -> policy.enabledMcpServers(loaded.mapTo(mutableSetOf()) { it.id })
            }
            loading = false
        }
    }

    LaunchedEffect(workspace.cwd, kind) { reload() }

    fun toggle(id: String, checked: Boolean) {
        val installed = items.mapTo(mutableSetOf()) { it.id }
        val next = if (checked) selected + id else selected - id
        val selection = if (policy.allCapabilities) installed - next else next
        val updated = when (kind) {
            WorkspaceCapabilityKind.Skills -> policy.copy(skills = selection)
            WorkspaceCapabilityKind.Plugins -> policy.copy(plugins = selection)
            WorkspaceCapabilityKind.Mcp -> policy.copy(mcpServers = selection)
        }
        policy = updated
        selected = next
        scope.launch { store.update(workspace.cwd, updated) }
    }

    DdSubPageHost(
        title = stringResource(
            when (kind) {
                WorkspaceCapabilityKind.Skills -> R.string.bot_capabilities_skills
                WorkspaceCapabilityKind.Plugins -> R.string.bot_capabilities_plugins
                WorkspaceCapabilityKind.Mcp -> R.string.bot_capabilities_mcp
            },
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("bot_capability_sheet"),
        backContentDescription = stringResource(R.string.workspace_settings_back),
    ) {
        when {
            loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                DdSpinner(size = 22.dp, strokeWidth = 2.dp)
            }

            items.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                DdEmptyState(
                    text = stringResource(
                        when (kind) {
                            WorkspaceCapabilityKind.Skills -> R.string.bot_capabilities_empty_skills
                            WorkspaceCapabilityKind.Plugins -> R.string.bot_capabilities_empty_plugins
                            WorkspaceCapabilityKind.Mcp -> R.string.bot_capabilities_empty_mcp
                        },
                    ),
                    icon = when (kind) {
                        WorkspaceCapabilityKind.Skills -> DdIcons.Sparkles
                        WorkspaceCapabilityKind.Plugins -> DdIcons.Puzzle
                        WorkspaceCapabilityKind.Mcp -> DdIcons.Plug
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = DdSpacing.Xxl, end = DdSpacing.Xxl, bottom = DdSpacing.Xxl),
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    val checked = item.id in selected
                    DdListRow(
                        title = item.label,
                        onClick = { toggle(item.id, !checked) },
                        trailing = {
                            DdSwitch(
                                checked = checked,
                                onCheckedChange = { value -> toggle(item.id, value) },
                                modifier = Modifier.testTag("bot_capability_${item.id}"),
                            )
                        },
                    )
                    if (index != items.lastIndex) DdRowDivider()
                }
            }
        }
    }
}

private fun effectivePolicy(
    workspace: RuntimeWorkspace,
    store: WorkspaceToolPolicyStore,
): WorkspaceToolPolicy {
    val stored = store.policyForCwd(workspace.cwd)
    return if (workspace.isHome) stored.copy(allCapabilities = true) else stored
}
