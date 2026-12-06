package io.github.sadami3066.sora.runtime

import io.github.sadami3066.sora.sdk.coding.session.AgentSession
import io.github.sadami3066.sora.sdk.coding.tools.CodingTool
import okio.Path

data class AppToolContext(
    val questionCenter: QuestionCenter,
    val pluginTools: (SessionBinding) -> List<CodingTool> = { emptyList() },
    val pluginDeferredTools: (SessionBinding) -> List<DeferredTool> = { emptyList() },
    val extraToolFactories: List<(Path, SessionBinding) -> List<CodingTool>> = emptyList(),
    val jobRegistryProvider: () -> JobRegistry? = { null },
    val goalServiceProvider: () -> GoalService? = { null },
    val isBaseToolEnabled: (SessionBinding, String) -> Boolean = { _, _ -> true },
    val supportsPlugins: Boolean = true,
)

fun appTools(
    cwd: Path,
    context: AppToolContext,
    binding: SessionBinding,
    session: () -> AgentSession? = { null },
    includeDeferredTools: Boolean = true,
): List<CodingTool> = buildList {
    add(askUserQuestionTool(context.questionCenter, binding))
    addAll(context.pluginTools(binding))
    if (includeDeferredTools) {
        addAll(deferredTools(context, binding, session, pluginsEnabled = context.supportsPlugins))
    }
    context.extraToolFactories.forEach { factory -> addAll(factory(cwd, binding)) }
}
