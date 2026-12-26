package com.rea.agent.model

enum class MessageRole {
    USER,
    ASSISTANT,
}

enum class ThinkingStage(val label: String) {
    CONNECTING("Connecting to provider..."),
    REASONING("Analyzing request..."),
    DRAFTING("Streaming response..."),
    FALLBACK("Switching to fallback provider..."),
    COMPLETED("Completed"),
    CANCELLED("Stopped"),
    FAILED("Request interrupted"),
}

data class ThinkingProgressSummary(
    val enabled: Boolean,
    val stage: ThinkingStage,
    val elapsedMs: Long = 0L,
    val notes: List<String> = emptyList(),
)

data class ChatMessage(
    val id: String,
    val role: MessageRole,
    val content: String,
    val createdAtEpochMs: Long,
    val providerId: String? = null,
    val modelId: String? = null,
    val thinkingSummary: ThinkingProgressSummary? = null,
    val wasFallbackUsed: Boolean = false,
    val errorMessage: String? = null,
    val isStreaming: Boolean = false,
)

data class ChatSessionSummary(
    val id: String,
    val title: String,
    val updatedAtEpochMs: Long,
    val messageCount: Int,
    val previewText: String,
    val lastModelId: String? = null,
)

data class ChatSession(
    val id: String,
    val title: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val messages: List<ChatMessage>,
)
