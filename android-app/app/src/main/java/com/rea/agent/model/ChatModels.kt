package com.rea.agent.model

enum class MessageRole {
    USER,
    ASSISTANT,
}

enum class ThinkingStage(val label: String) {
    CONNECTING("Connecting to provider..."),
    SEARCHING("Searching live web sources..."),
    REASONING("Analyzing request..."),
    WAITING_APPROVAL("Waiting for your action approval..."),
    THINKING_TOOLS("Running approved tool..."),
    DRAFTING("Streaming response..."),
    FALLBACK("Switching to fallback provider..."),
    COMPLETED("Completed"),
    CANCELLED("Stopped"),
    FAILED("Request interrupted"),
}

enum class AttachmentKind {
    IMAGE,
    PDF,
    TEXT_DOCUMENT,
}

data class ChatAttachmentRef(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val kind: AttachmentKind,
    val previewLabel: String = "",
)

data class PreparedAttachment(
    val ref: ChatAttachmentRef,
    val inlineBase64: String? = null,
    val extractedText: String? = null,
)

data class SearchSourceCitation(
    val title: String,
    val url: String,
    val snippet: String,
    val providerName: String,
)

enum class ToolRiskLevel(val label: String) {
    READ_ONLY("Read-Only"),
    LOCAL_STATE_CHANGE("Updates App Data"),
}

data class PendingToolApproval(
    val requestId: String,
    val toolName: String,
    val humanTitle: String,
    val humanSummary: String,
    val argumentsPreview: String,
    val riskLevel: ToolRiskLevel,
)

data class ToolExecutionRecord(
    val toolName: String,
    val summary: String,
    val approved: Boolean,
    val succeeded: Boolean,
)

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
    val attachments: List<ChatAttachmentRef> = emptyList(),
    val citations: List<SearchSourceCitation> = emptyList(),
    val toolExecutions: List<ToolExecutionRecord> = emptyList(),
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
