package io.github.sadami3066.sora.ui.chat.state

import io.github.sadami3066.sora.conversation.ConversationStrings

internal fun chatError(strings: ConversationStrings, message: String): String = when {
    message.contains("API key", ignoreCase = true) || message.contains("401") -> strings.invalidApiKey
    message.contains("429") -> strings.rateLimited
    message.contains("timed out", ignoreCase = true) -> strings.timeout
    message.contains("Network", ignoreCase = true) -> strings.networkError
    message.contains("tool input", ignoreCase = true) || message.contains("invalid JSON", ignoreCase = true) ->
        strings.invalidToolArgs

    message.contains("500") || message.contains("503") -> strings.serviceUnavailable
    else -> message
}
