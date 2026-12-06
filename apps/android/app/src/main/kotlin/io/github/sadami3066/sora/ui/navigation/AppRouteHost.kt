package io.github.sadami3066.sora.ui.navigation

import androidx.compose.ui.graphics.ImageBitmap
import io.github.sadami3066.sora.conversation.ConversationStrings
import io.github.sadami3066.sora.core.AppDependencies
import io.github.sadami3066.sora.data.AppLanguage
import io.github.sadami3066.sora.data.COMPACTION_TRIGGER_DEFAULT
import io.github.sadami3066.sora.data.ProcessDetail
import io.github.sadami3066.sora.design.DdFontStyle
import io.github.sadami3066.sora.runtime.ModelConfig
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.chat.ChatViewModel
import kotlinx.coroutines.CoroutineScope

internal data class ChatRouteData(
    val conversationId: String?,
    val currentWorkspaceId: String,
    val workspaces: List<RuntimeWorkspace>,
)

internal data class ShellRouteUi(
    val themeLabel: String,
    val fontStyle: DdFontStyle,
    val onFontStyleChange: (DdFontStyle) -> Unit,
    val nickname: String,
    val avatar: ImageBitmap?,
    val providerName: String?,
    val modelLabel: String?,
    val modelConfig: ModelConfig,
    val configuredProviderIds: Set<String>,
    val processDetail: ProcessDetail = ProcessDetail.COMPACT,
    val chatFontScale: Float = 1f,
    val voiceLanguage: AppLanguage = AppLanguage.SYSTEM,
    val isSoraActive: Boolean = false,
    val compactionTriggerPercent: Int = COMPACTION_TRIGGER_DEFAULT,
    val conversationStrings: ConversationStrings = ConversationStrings.fallback(),
)

internal class AppRouteHost(
    val navigator: AppNavigator,
    val dependencies: AppDependencies,
    val scope: CoroutineScope,
    val chatViewModel: ChatViewModel,
    val chat: ChatRouteData,
    val ui: ShellRouteUi,
    val onOpenChat: () -> Unit,
    val onSelectSora: () -> Unit,
    val onSelectBot: (String) -> Unit,
    val onOpenMiniappCreate: () -> Unit,
    val onOpenFile: (String) -> Unit,
    val onOpenAssistantSettings: () -> Unit,
    val pluginImportUri: String? = null,
    val onPluginImportHandled: () -> Unit = {},
    val onSelectGroup: (String) -> Unit = {},
    val onOpenBotFromGroup: (botId: String, groupId: String) -> Unit = { botId, _ -> onSelectBot(botId) },
    val selfDeviceId: String = io.github.sadami3066.sora.runtime.SuperRuntime.DEFAULT_LOCAL_DEVICE_ID,
    val localDeviceName: String = "",
) {
    fun back() {
        navigator.pop()
    }
}
