package com.nexora.ai

import java.util.Locale

object DemoAssistant {
    const val MAX_INPUT_CHARS = 1_000

    fun replyTo(prompt: String): String {
        val cleaned = prompt.trim().take(MAX_INPUT_CHARS)
        if (cleaned.isEmpty()) {
            return "Type a message to try the offline demo."
        }

        val normalized = cleaned.lowercase(Locale.ROOT)
        return when {
            normalized == "help" || normalized.startsWith("help ") ->
                "Demo help: ask about privacy or send any short message to see the chat flow. " +
                    "This build has no AI provider configured, so it does not generate model answers."
            "privacy" in normalized || "data" in normalized ->
                "Privacy demo: messages stay in this screen's in-memory conversation. " +
                    "They are not sent to a provider or saved as chat history."
            else ->
                "Offline demo received: “$cleaned”\n\n" +
                    "No AI provider is configured. This message was not sent to a model; " +
                    "connect a provider in a later integration to enable AI responses."
        }
    }
}
