package io.github.sadami3066.sora.ui.superagent

import io.github.sadami3066.sora.runtime.AssistantMessage
import io.github.sadami3066.sora.runtime.AssistantRole
import io.github.sadami3066.sora.runtime.AssistantStep
import io.github.sadami3066.sora.runtime.DispatchedCardRef
import io.github.sadami3066.sora.runtime.ToolActivityStatus
import io.github.sadami3066.sora.runtime.ToolTrace
import io.github.sadami3066.sora.ui.common.chat.PresentedCardRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperChatViewModelTest {
    @Test
    fun mergePresentedCardsHandlesSoraPayloadToolTraceAndDbLookup() {
        val payloadCard = DispatchedCardRef(
            cardId = "call-payload",
            botRef = "bot:local:home",
            toolName = "weather",
            title = "Forecast",
            argsJson = """{"city":"Tokyo"}""",
            outputText = "Sunny",
            detailsJson = """{"sora.card":{"customType":"weather.card","title":"Tokyo Weather","payload":{"temp":22}}}""",
            createdAt = 100L,
        )
        val fallbackCard = DispatchedCardRef(
            cardId = "call-tool",
            botRef = "bot:local:home",
            toolName = "lookup",
            title = "Lookup Result",
            argsJson = """{"query":"flights","limit":5}""",
            outputText = "3 matches",
            detailsJson = "{}",
            createdAt = 200L,
        )
        val archivedCard = DispatchedCardRef(
            cardId = "call-archived",
            botRef = "bot:local:home",
            toolName = "search",
            title = "Archived Hit",
            argsJson = """{"q":"notes"}""",
            outputText = "Found",
            detailsJson = "{}",
            createdAt = 300L,
        )
        val cardsById = mapOf(
            payloadCard.cardId to payloadCard,
            fallbackCard.cardId to fallbackCard,
            archivedCard.cardId to archivedCard,
        )

        val presentTrace = ToolTrace(
            id = 1L,
            name = "present",
            arguments = emptyMap(),
            status = ToolActivityStatus.DONE,
            output = """{"items":[{"type":"card","id":"call-payload"},{"type":"card","id":"call-tool"},{"type":"card","id":"call-archived","title":"Archived Hit"}]}""",
            toolCallId = "present-1",
        )
        val messages = listOf(
            AssistantMessage(
                id = 10L,
                role = AssistantRole.ASSISTANT,
                text = "Done",
                steps = listOf(AssistantStep.Tool(presentTrace)),
            ),
        )

        val cards = mergePresentedCards(
            messages = messages,
            lookupById = { id -> cardsById[id] },
        )

        val payload = cards["call-payload"] as PresentedCardRef.Payload
        assertEquals("weather.card", payload.customType)
        assertEquals("Tokyo Weather", payload.title)

        val toolRef = cards["call-tool"] as PresentedCardRef.Tool
        assertEquals("lookup", toolRef.trace.name)
        assertEquals("flights", toolRef.trace.arguments["query"])
        assertEquals("5", toolRef.trace.arguments["limit"])

        val archivedRef = cards["call-archived"] as PresentedCardRef.Tool
        assertEquals("search", archivedRef.trace.name)
    }

    @Test
    fun applyExpandedStepOverridesTogglesMatchingReasoningAndToolSteps() {
        val message = AssistantMessage(
            id = 1L,
            role = AssistantRole.ASSISTANT,
            text = "Result",
            steps = listOf(
                AssistantStep.Reasoning(id = 11L, text = "Thinking", expanded = false),
                AssistantStep.Tool(
                    ToolTrace(id = 12L, name = "bot", arguments = emptyMap(), expanded = false),
                ),
                AssistantStep.Text(id = 13L, text = "Done"),
            ),
        )

        val toggled = applyExpandedStepOverrides(listOf(message), setOf(11L))
        val steps = toggled.single().steps
        assertTrue((steps[0] as AssistantStep.Reasoning).expanded)
        assertFalse((steps[1] as AssistantStep.Tool).trace.expanded)
    }
}
