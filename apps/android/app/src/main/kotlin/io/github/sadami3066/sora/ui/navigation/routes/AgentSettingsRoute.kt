package io.github.sadami3066.sora.ui.navigation.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.core.AppDependencies
import io.github.sadami3066.sora.data.UiPreferences
import io.github.sadami3066.sora.ui.navigation.AppDestination
import io.github.sadami3066.sora.ui.navigation.AppNavigator
import io.github.sadami3066.sora.ui.settings.AgentSettingsScreen
import kotlinx.coroutines.launch

@Composable
internal fun AgentSettingsRoute(
    dependencies: AppDependencies,
    navigator: AppNavigator,
    configuredProviderIds: Set<String>,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val preferences by dependencies.appPreferences.preferences.collectAsStateWithLifecycle(
        initialValue = UiPreferences(),
    )
    AgentSettingsScreen(
        onOpenWebSearch = { navigator.push(AppDestination.WebSearch) },
        compactionTriggerPercent = preferences.compactionTriggerPercent,
        onCompactionTriggerPercentChange = { percent ->
            scope.launch { dependencies.appPreferences.setCompactionTriggerPercent(percent) }
        },
        onBack = onBack,
    )
}
