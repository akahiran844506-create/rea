package com.nexora.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class DemoAssistantTest {
    @Test
    fun helpExplainsAvailableDemoActionsAndLimits() {
        val response = DemoAssistant.replyTo("  HELP  ")

        assertTrue(response.contains("ask about privacy"))
        assertTrue(response.contains("no AI provider configured"))
        assertTrue(response.contains("does not generate model answers"))
    }

    @Test
    fun privacyResponseMatchesTheInMemoryOnlyBehavior() {
        val response = DemoAssistant.replyTo("What happens to my data?")

        assertTrue(response.contains("in-memory conversation"))
        assertTrue(response.contains("not sent to a provider"))
        assertTrue(response.contains("not saved as chat history"))
    }

    @Test
    fun generalPromptIsExplicitlyNotSentToAnAiModel() {
        val response = DemoAssistant.replyTo("Summarize this paragraph")

        assertTrue(response.contains("Offline demo received"))
        assertTrue(response.contains("Summarize this paragraph"))
        assertTrue(response.contains("was not sent to a model"))
    }

    @Test
    fun blankAndOversizedPromptsAreHandledAtTheDemoBoundary() {
        assertTrue(DemoAssistant.replyTo("  ").contains("Type a message"))

        val oversized = "x".repeat(DemoAssistant.MAX_INPUT_CHARS + 1)
        val response = DemoAssistant.replyTo(oversized)
        assertTrue(response.contains("x".repeat(DemoAssistant.MAX_INPUT_CHARS)))
        assertTrue(!response.contains("x".repeat(DemoAssistant.MAX_INPUT_CHARS + 1)))
    }
}
