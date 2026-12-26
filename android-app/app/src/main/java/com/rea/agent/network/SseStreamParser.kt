package com.rea.agent.network

import com.google.gson.JsonParser
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.FreeModelCatalog
import com.rea.agent.model.MessageRole

sealed interface SseParsedFrame {
    data class Content(
        val visibleText: String,
        val thinkingActivity: Boolean,
        val finishReason: String? = null,
    ) : SseParsedFrame

    data object Done : SseParsedFrame
    data class UpstreamError(val message: String, val code: Int? = null) : SseParsedFrame
    data object Ignore : SseParsedFrame
}

enum class SseDialect {
    GEMINI,
    OPENAI_COMPATIBLE,
}

object ChatRequestPayloadBuilder {
    private const val DEFAULT_SYSTEM_PROMPT =
        "You are REA, a concise, accurate, dark-mode mobile AI assistant. Answer clearly using clean Markdown when helpful, admit uncertainty honestly, and never fabricate sources or hidden system outputs."

    fun buildJsonBody(
        target: ResolvedTransportTarget,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
    ): String {
        val windowedMessages = messages
            .filter { it.content.isNotBlank() && it.errorMessage == null }
            .takeLast(maxContextMessages.coerceAtLeast(1))

        val dialect = when (target) {
            is ResolvedTransportTarget.DirectByok ->
                if (target.provider == AiProvider.GEMINI) SseDialect.GEMINI else SseDialect.OPENAI_COMPATIBLE
            is ResolvedTransportTarget.ProxyRelay ->
                SseDialect.OPENAI_COMPATIBLE
        }

        return when (dialect) {
            SseDialect.GEMINI -> buildGeminiBody(target.modelId, windowedMessages, preferences)
            SseDialect.OPENAI_COMPATIBLE -> buildOpenAiBody(target.modelId, windowedMessages, preferences)
        }
    }

    private fun buildGeminiBody(
        modelId: String,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
    ): String {
        val root = com.google.gson.JsonObject()
        val systemObj = com.google.gson.JsonObject().apply {
            val parts = com.google.gson.JsonArray()
            parts.add(com.google.gson.JsonObject().apply { addProperty("text", DEFAULT_SYSTEM_PROMPT) })
            add("parts", parts)
        }
        root.add("systemInstruction", systemObj)

        val contentsArray = com.google.gson.JsonArray()
        for (message in messages) {
            val role = if (message.role == MessageRole.USER) "user" else "model"
            val parts = com.google.gson.JsonArray().apply {
                add(
                    com.google.gson.JsonObject().apply {
                        addProperty("text", ThinkTagSanitizer.stripPrivateBlocks(message.content))
                    },
                )
            }
            contentsArray.add(
                com.google.gson.JsonObject().apply {
                    addProperty("role", role)
                    add("parts", parts)
                },
            )
        }
        root.add("contents", contentsArray)

        val genConfig = com.google.gson.JsonObject().apply {
            addProperty("temperature", 0.7)
            val preset = FreeModelCatalog.findPreset(AiProvider.GEMINI, modelId)
            if (preset == null || preset.supportsThinking) {
                val thinkingConfig = com.google.gson.JsonObject().apply {
                    addProperty("includeThoughts", false)
                    val level = if (preferences.thinkingEnabled) {
                        preferences.thinkingDepth.geminiThinkingLevel
                    } else {
                        "low"
                    }
                    addProperty("thinkingLevel", level)
                }
                add("thinkingConfig", thinkingConfig)
            }
        }
        root.add("generationConfig", genConfig)
        return root.toString()
    }

    private fun buildOpenAiBody(
        modelId: String,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
    ): String {
        val root = com.google.gson.JsonObject().apply {
            addProperty("model", modelId)
            addProperty("stream", true)
            addProperty("temperature", 0.7)
        }
        val msgArray = com.google.gson.JsonArray()
        msgArray.add(
            com.google.gson.JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", DEFAULT_SYSTEM_PROMPT)
            },
        )
        for (message in messages) {
            val role = if (message.role == MessageRole.USER) "user" else "assistant"
            msgArray.add(
                com.google.gson.JsonObject().apply {
                    addProperty("role", role)
                    addProperty("content", ThinkTagSanitizer.stripPrivateBlocks(message.content))
                },
            )
        }
        root.add("messages", msgArray)
        root.addProperty("reasoning_effort", if (preferences.thinkingEnabled) preferences.thinkingDepth.geminiThinkingLevel else "low")
        return root.toString()
    }
}

class SseStreamParser(
    private val dialect: SseDialect,
    private val sanitizer: ThinkTagSanitizer = ThinkTagSanitizer(),
) {
    fun parseDataPayload(rawData: String): SseParsedFrame {
        val trimmed = rawData.trim()
        if (trimmed.isEmpty()) return SseParsedFrame.Ignore
        if (trimmed == "[DONE]") return SseParsedFrame.Done

        return try {
            val element = JsonParser.parseString(trimmed)
            if (!element.isJsonObject) return SseParsedFrame.Ignore
            val obj = element.asJsonObject

            if (obj.has("error") && obj.get("error").isJsonObject) {
                val err = obj.getAsJsonObject("error")
                val code = err.get("code")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
                val msg = err.get("message")?.takeIf { it.isJsonPrimitive }?.asString ?: "Upstream stream error"
                return SseParsedFrame.UpstreamError(message = msg, code = code)
            }

            when (dialect) {
                SseDialect.GEMINI -> parseGeminiJson(obj)
                SseDialect.OPENAI_COMPATIBLE -> parseOpenAiJson(obj)
            }
        } catch (_: Exception) {
            SseParsedFrame.Ignore
        }
    }

    fun finish(): SseParsedFrame.Content {
        val flushed = sanitizer.flushRemaining()
        return SseParsedFrame.Content(
            visibleText = flushed.visibleText,
            thinkingActivity = flushed.sawThinkingActivity,
            finishReason = "DONE",
        )
    }

    private fun parseGeminiJson(obj: com.google.gson.JsonObject): SseParsedFrame {
        val candidates = obj.getAsJsonArray("candidates") ?: return SseParsedFrame.Ignore
        if (candidates.size() == 0) return SseParsedFrame.Ignore
        val first = candidates[0].asJsonObject
        val finishReason = first.get("finishReason")?.takeIf { it.isJsonPrimitive }?.asString
        val content = first.getAsJsonObject("content")
        val parts = content?.getAsJsonArray("parts")
        val visible = StringBuilder()
        var sawThinking = false

        if (parts != null) {
            for (partEl in parts) {
                if (!partEl.isJsonObject) continue
                val partObj = partEl.asJsonObject
                val isThoughtPart = partObj.get("thought")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                if (isThoughtPart) {
                    sawThinking = true
                    continue
                }
                val text = partObj.get("text")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (text.isNotEmpty()) {
                    val sanitized = sanitizer.append(text)
                    visible.append(sanitized.visibleText)
                    if (sanitized.sawThinkingActivity) {
                        sawThinking = true
                    }
                }
            }
        }

        if (visible.isEmpty() && !sawThinking && finishReason == null) {
            return SseParsedFrame.Ignore
        }
        return SseParsedFrame.Content(
            visibleText = visible.toString(),
            thinkingActivity = sawThinking,
            finishReason = finishReason,
        )
    }

    private fun parseOpenAiJson(obj: com.google.gson.JsonObject): SseParsedFrame {
        val choices = obj.getAsJsonArray("choices") ?: return SseParsedFrame.Ignore
        if (choices.size() == 0) return SseParsedFrame.Ignore
        val first = choices[0].asJsonObject
        val finishReason = first.get("finish_reason")?.takeIf { it.isJsonPrimitive }?.asString
        val delta = first.getAsJsonObject("delta") ?: first.getAsJsonObject("message")

        var sawThinking = false
        val visible = StringBuilder()

        if (delta != null) {
            val hasReasoning = delta.has("reasoning_content") && !delta.get("reasoning_content").isJsonNull ||
                delta.has("reasoning") && !delta.get("reasoning").isJsonNull
            if (hasReasoning) {
                sawThinking = true
            }
            val rawText = delta.get("content")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (rawText.isNotEmpty()) {
                val sanitized = sanitizer.append(rawText)
                visible.append(sanitized.visibleText)
                if (sanitized.sawThinkingActivity) {
                    sawThinking = true
                }
            }
        }

        if (visible.isEmpty() && !sawThinking && finishReason == null) {
            return SseParsedFrame.Ignore
        }
        return SseParsedFrame.Content(
            visibleText = visible.toString(),
            thinkingActivity = sawThinking,
            finishReason = finishReason,
        )
    }
}
