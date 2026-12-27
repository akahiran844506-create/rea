package com.rea.agent.network

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.AttachmentKind
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.FreeModelCatalog
import com.rea.agent.model.MessageRole
import com.rea.agent.model.PreparedAttachment
import com.rea.agent.tools.AgentToolRegistry
import com.rea.agent.tools.ToolCallInvocation

data class ToolContinuationResult(
    val invocation: ToolCallInvocation,
    val resultJson: String,
)

data class ToolContinuationTurn(
    val assistantText: String,
    val results: List<ToolContinuationResult>,
)

data class AgentTurnContext(
    val attachmentsForLatestUserTurn: List<PreparedAttachment> = emptyList(),
    val searchContextBlock: String? = null,
    val continuationRounds: List<ToolContinuationTurn> = emptyList(),
    val includeTools: Boolean = false,
)

sealed interface SseParsedFrame {
    data class Content(
        val visibleText: String,
        val thinkingActivity: Boolean,
        val finishReason: String? = null,
        val hasToolCallDelta: Boolean = false,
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
        "You are REA, a concise, accurate, dark-mode mobile AI assistant. Answer clearly using clean Markdown when helpful, cite provided web sources as [S1], [S2], ask/use tools only when needed, admit uncertainty honestly, and never fabricate sources or hidden system outputs."

    fun buildJsonBody(
        target: ResolvedTransportTarget,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
    ): String = buildJsonBody(
        target = target,
        messages = messages,
        preferences = preferences,
        maxContextMessages = maxContextMessages,
        turnContext = AgentTurnContext(),
    )

    fun buildJsonBody(
        target: ResolvedTransportTarget,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
        turnContext: AgentTurnContext,
    ): String {
        val windowedMessages = messages
            .filter {
                (it.content.isNotBlank() || it.attachments.isNotEmpty()) && it.errorMessage == null
            }
            .takeLast(maxContextMessages.coerceAtLeast(1))

        val dialect = when (target) {
            is ResolvedTransportTarget.DirectByok ->
                if (target.provider == AiProvider.GEMINI) SseDialect.GEMINI else SseDialect.OPENAI_COMPATIBLE
            is ResolvedTransportTarget.ProxyRelay ->
                SseDialect.OPENAI_COMPATIBLE
        }

        return when (dialect) {
            SseDialect.GEMINI -> buildGeminiBody(target.modelId, windowedMessages, preferences, turnContext)
            SseDialect.OPENAI_COMPATIBLE -> buildOpenAiBody(target, windowedMessages, preferences, turnContext)
        }
    }

    private fun buildGeminiBody(
        modelId: String,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        turnContext: AgentTurnContext,
    ): String {
        val root = JsonObject()
        val systemText = buildSystemPrompt(turnContext.searchContextBlock)
        val systemObj = JsonObject().apply {
            val parts = JsonArray()
            parts.add(JsonObject().apply { addProperty("text", systemText) })
            add("parts", parts)
        }
        root.add("systemInstruction", systemObj)

        val lastUserIdx = messages.indexOfLast { it.role == MessageRole.USER }
        val contentsArray = JsonArray()
        messages.forEachIndexed { index, message ->
            val role = if (message.role == MessageRole.USER) "user" else "model"
            val parts = JsonArray()
            val cleanedText = ThinkTagSanitizer.stripPrivateBlocks(message.content)
            if (cleanedText.isNotBlank()) {
                parts.add(JsonObject().apply { addProperty("text", cleanedText) })
            }
            if (index == lastUserIdx && turnContext.attachmentsForLatestUserTurn.isNotEmpty()) {
                for (att in turnContext.attachmentsForLatestUserTurn) {
                    when (att.ref.kind) {
                        AttachmentKind.IMAGE, AttachmentKind.PDF -> {
                            val b64 = att.inlineBase64
                            if (!b64.isNullOrBlank()) {
                                parts.add(
                                    JsonObject().apply {
                                        add(
                                            "inlineData",
                                            JsonObject().apply {
                                                addProperty("mimeType", att.ref.mimeType)
                                                addProperty("data", b64)
                                            },
                                        )
                                    },
                                )
                            } else {
                                parts.add(
                                    JsonObject().apply {
                                        addProperty(
                                            "text",
                                            "[Attachment ${att.ref.displayName} (${att.ref.mimeType})]",
                                        )
                                    },
                                )
                            }
                        }
                        AttachmentKind.TEXT_DOCUMENT -> {
                            val docText = att.extractedText.orEmpty()
                            parts.add(
                                JsonObject().apply {
                                    addProperty(
                                        "text",
                                        "[Attached document: ${att.ref.displayName} (${att.ref.mimeType})]\n$docText",
                                    )
                                },
                            )
                        }
                    }
                }
            } else if (message.attachments.isNotEmpty() && cleanedText.isBlank()) {
                val summary = message.attachments.joinToString(", ") { it.displayName }
                parts.add(JsonObject().apply { addProperty("text", "[Attached: $summary]") })
            }

            if (parts.size() > 0) {
                contentsArray.add(
                    JsonObject().apply {
                        addProperty("role", role)
                        add("parts", parts)
                    },
                )
            }
        }

        for (round in turnContext.continuationRounds) {
            val modelParts = JsonArray()
            if (round.assistantText.isNotBlank()) {
                modelParts.add(JsonObject().apply { addProperty("text", round.assistantText) })
            }
            for (callResult in round.results) {
                val fnObj = JsonObject().apply {
                    addProperty("name", callResult.invocation.name)
                    if (callResult.invocation.id.isNotBlank()) {
                        addProperty("id", callResult.invocation.id)
                    }
                    add("args", parseJsonObjectOrEmpty(callResult.invocation.argumentsJson))
                }
                val partObj = JsonObject().apply {
                    add("functionCall", fnObj)
                    if (!callResult.invocation.thoughtSignature.isNullOrBlank()) {
                        addProperty("thoughtSignature", callResult.invocation.thoughtSignature)
                    }
                }
                modelParts.add(partObj)
            }
            contentsArray.add(
                JsonObject().apply {
                    addProperty("role", "model")
                    add("parts", modelParts)
                },
            )

            val responseParts = JsonArray()
            for (callResult in round.results) {
                val fnResponseObj = JsonObject().apply {
                    addProperty("name", callResult.invocation.name)
                    if (callResult.invocation.id.isNotBlank()) {
                        addProperty("id", callResult.invocation.id)
                    }
                    add("response", parseJsonObjectOrWrap(callResult.resultJson))
                }
                responseParts.add(JsonObject().apply { add("functionResponse", fnResponseObj) })
            }
            contentsArray.add(
                JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", responseParts)
                },
            )
        }

        root.add("contents", contentsArray)

        val preset = FreeModelCatalog.findPreset(AiProvider.GEMINI, modelId)
        val allowTools = turnContext.includeTools &&
            preferences.toolsEnabled &&
            (preset?.supportsTools ?: true)
        if (allowTools) {
            root.add("tools", AgentToolRegistry.buildGeminiToolsArray())
        }

        val genConfig = JsonObject().apply {
            addProperty("temperature", 0.7)
            if (preset == null || preset.supportsThinking) {
                val thinkingConfig = JsonObject().apply {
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
        target: ResolvedTransportTarget,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        turnContext: AgentTurnContext,
    ): String {
        val provider = when (target) {
            is ResolvedTransportTarget.DirectByok -> target.provider
            is ResolvedTransportTarget.ProxyRelay -> AiProvider.fromId(target.providerId)
        }
        val preset = FreeModelCatalog.findPreset(provider, target.modelId)
        val isProxyToGemini = target is ResolvedTransportTarget.ProxyRelay && target.providerId == AiProvider.GEMINI.id
        val supportsVision = isProxyToGemini || (preset?.supportsVision ?: true)
        val supportsTools = isProxyToGemini || (preset?.supportsTools ?: true)

        val root = JsonObject().apply {
            addProperty("model", target.modelId)
            addProperty("stream", true)
            addProperty("temperature", 0.7)
        }

        val msgArray = JsonArray()
        msgArray.add(
            JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", buildSystemPrompt(turnContext.searchContextBlock))
            },
        )

        val lastUserIdx = messages.indexOfLast { it.role == MessageRole.USER }
        messages.forEachIndexed { index, message ->
            val role = if (message.role == MessageRole.USER) "user" else "assistant"
            val cleanedText = ThinkTagSanitizer.stripPrivateBlocks(message.content)
            val turnAttachments = if (index == lastUserIdx) turnContext.attachmentsForLatestUserTurn else emptyList()

            if (turnAttachments.isEmpty()) {
                val contentText = if (cleanedText.isNotBlank()) {
                    cleanedText
                } else {
                    val names = message.attachments.joinToString(", ") { it.displayName }
                    "[Attached: $names]"
                }
                msgArray.add(
                    JsonObject().apply {
                        addProperty("role", role)
                        addProperty("content", contentText)
                    },
                )
            } else {
                val textBuilder = StringBuilder(cleanedText)
                val mediaParts = JsonArray()
                for (att in turnAttachments) {
                    when (att.ref.kind) {
                        AttachmentKind.TEXT_DOCUMENT -> {
                            if (textBuilder.isNotEmpty()) textBuilder.append("\n\n")
                            textBuilder.append("[Attached document: ${att.ref.displayName} (${att.ref.mimeType})]\n")
                            textBuilder.append(att.extractedText.orEmpty())
                        }
                        AttachmentKind.IMAGE -> {
                            val b64 = att.inlineBase64
                            if (supportsVision && !b64.isNullOrBlank()) {
                                mediaParts.add(
                                    JsonObject().apply {
                                        addProperty("type", "image_url")
                                        add(
                                            "image_url",
                                            JsonObject().apply {
                                                addProperty("url", "data:${att.ref.mimeType};base64,$b64")
                                            },
                                        )
                                    },
                                )
                            } else {
                                if (textBuilder.isNotEmpty()) textBuilder.append("\n\n")
                                textBuilder.append("[Image attached: ${att.ref.displayName}; current model (${target.modelId}) is text-only]")
                            }
                        }
                        AttachmentKind.PDF -> {
                            val b64 = att.inlineBase64
                            if (isProxyToGemini && !b64.isNullOrBlank()) {
                                mediaParts.add(
                                    JsonObject().apply {
                                        addProperty("type", "file")
                                        add(
                                            "file",
                                            JsonObject().apply {
                                                addProperty("filename", att.ref.displayName)
                                                addProperty("file_data", "data:application/pdf;base64,$b64")
                                            },
                                        )
                                    },
                                )
                            } else {
                                if (textBuilder.isNotEmpty()) textBuilder.append("\n\n")
                                textBuilder.append("[PDF attached: ${att.ref.displayName} (${att.ref.previewLabel}); switch to a Gemini model for native PDF analysis]")
                            }
                        }
                    }
                }

                if (mediaParts.size() == 0) {
                    msgArray.add(
                        JsonObject().apply {
                            addProperty("role", role)
                            addProperty("content", textBuilder.toString())
                        },
                    )
                } else {
                    val contentArr = JsonArray()
                    if (textBuilder.isNotEmpty()) {
                        contentArr.add(
                            JsonObject().apply {
                                addProperty("type", "text")
                                addProperty("text", textBuilder.toString())
                            },
                        )
                    }
                    for (part in mediaParts) {
                        contentArr.add(part)
                    }
                    msgArray.add(
                        JsonObject().apply {
                            addProperty("role", role)
                            add("content", contentArr)
                        },
                    )
                }
            }
        }

        for (round in turnContext.continuationRounds) {
            val toolCallsArr = JsonArray()
            for (callResult in round.results) {
                toolCallsArr.add(
                    JsonObject().apply {
                        addProperty("id", callResult.invocation.id)
                        addProperty("type", "function")
                        add(
                            "function",
                            JsonObject().apply {
                                addProperty("name", callResult.invocation.name)
                                addProperty("arguments", callResult.invocation.argumentsJson)
                            },
                        )
                    },
                )
            }
            msgArray.add(
                JsonObject().apply {
                    addProperty("role", "assistant")
                    if (round.assistantText.isNotBlank()) {
                        addProperty("content", round.assistantText)
                    } else {
                        add("content", com.google.gson.JsonNull.INSTANCE)
                    }
                    add("tool_calls", toolCallsArr)
                },
            )
            for (callResult in round.results) {
                msgArray.add(
                    JsonObject().apply {
                        addProperty("role", "tool")
                        addProperty("tool_call_id", callResult.invocation.id)
                        addProperty("name", callResult.invocation.name)
                        addProperty("content", callResult.resultJson)
                    },
                )
            }
        }

        root.add("messages", msgArray)
        root.addProperty(
            "reasoning_effort",
            if (preferences.thinkingEnabled) preferences.thinkingDepth.geminiThinkingLevel else "low",
        )
        if (turnContext.includeTools && preferences.toolsEnabled && supportsTools) {
            root.add("tools", AgentToolRegistry.buildOpenAiToolsArray())
        }
        return root.toString()
    }

    private fun buildSystemPrompt(searchContextBlock: String?): String =
        if (searchContextBlock.isNullOrBlank()) {
            DEFAULT_SYSTEM_PROMPT
        } else {
            "$DEFAULT_SYSTEM_PROMPT\n\n$searchContextBlock"
        }

    private fun parseJsonObjectOrEmpty(rawJson: String): JsonObject =
        try {
            val el = JsonParser.parseString(rawJson.ifBlank { "{}" })
            if (el.isJsonObject) el.asJsonObject else JsonObject()
        } catch (_: Exception) {
            JsonObject()
        }

    private fun parseJsonObjectOrWrap(rawJson: String): JsonObject =
        try {
            val el = JsonParser.parseString(rawJson)
            if (el.isJsonObject) {
                el.asJsonObject
            } else {
                JsonObject().apply { add("result", el) }
            }
        } catch (_: Exception) {
            JsonObject().apply { addProperty("result", rawJson) }
        }
}

class SseStreamParser(
    private val dialect: SseDialect,
    private val sanitizer: ThinkTagSanitizer = ThinkTagSanitizer(),
) {
    private val openAiToolBuffers = linkedMapOf<Int, MutableOpenAiToolBuffer>()
    private val geminiToolCalls = mutableListOf<ToolCallInvocation>()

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

    fun drainToolCalls(): List<ToolCallInvocation> {
        if (geminiToolCalls.isNotEmpty()) {
            val out = geminiToolCalls.toList()
            geminiToolCalls.clear()
            return out
        }
        if (openAiToolBuffers.isEmpty()) return emptyList()
        val out = openAiToolBuffers.entries
            .sortedBy { it.key }
            .mapNotNull { (idx, buf) ->
                val name = buf.name.trim()
                if (name.isEmpty()) {
                    null
                } else {
                    ToolCallInvocation(
                        id = buf.id.ifBlank { "call_$idx" },
                        name = name,
                        argumentsJson = buf.arguments.toString().ifBlank { "{}" },
                    )
                }
            }
        openAiToolBuffers.clear()
        return out
    }

    private fun parseGeminiJson(obj: JsonObject): SseParsedFrame {
        val candidates = obj.getAsJsonArray("candidates") ?: return SseParsedFrame.Ignore
        if (candidates.size() == 0) return SseParsedFrame.Ignore
        val first = candidates[0].asJsonObject
        val finishReason = first.get("finishReason")?.takeIf { it.isJsonPrimitive }?.asString
        val content = first.getAsJsonObject("content")
        val parts = content?.getAsJsonArray("parts")
        val visible = StringBuilder()
        var sawThinking = false
        var sawToolCall = false

        if (parts != null) {
            for (partEl in parts) {
                if (!partEl.isJsonObject) continue
                val partObj = partEl.asJsonObject
                val isThoughtPart = partObj.get("thought")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                if (isThoughtPart) {
                    sawThinking = true
                    continue
                }
                if (partObj.has("functionCall") && partObj.get("functionCall").isJsonObject) {
                    val fnObj = partObj.getAsJsonObject("functionCall")
                    val fnName = fnObj.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    if (fnName.isNotBlank()) {
                        val fnId = fnObj.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                            ?: "gemini_call_${geminiToolCalls.size}"
                        val argsJson = fnObj.get("args")?.toString() ?: "{}"
                        val sig = partObj.get("thoughtSignature")?.takeIf { it.isJsonPrimitive }?.asString
                        geminiToolCalls.add(
                            ToolCallInvocation(
                                id = fnId,
                                name = fnName,
                                argumentsJson = argsJson,
                                thoughtSignature = sig,
                            ),
                        )
                        sawToolCall = true
                    }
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

        if (visible.isEmpty() && !sawThinking && !sawToolCall && finishReason == null) {
            return SseParsedFrame.Ignore
        }
        return SseParsedFrame.Content(
            visibleText = visible.toString(),
            thinkingActivity = sawThinking,
            finishReason = finishReason,
            hasToolCallDelta = sawToolCall,
        )
    }

    private fun parseOpenAiJson(obj: JsonObject): SseParsedFrame {
        val choices = obj.getAsJsonArray("choices") ?: return SseParsedFrame.Ignore
        if (choices.size() == 0) return SseParsedFrame.Ignore
        val first = choices[0].asJsonObject
        val finishReason = first.get("finish_reason")?.takeIf { it.isJsonPrimitive }?.asString
        val delta = first.getAsJsonObject("delta") ?: first.getAsJsonObject("message")

        var sawThinking = false
        var sawToolCall = false
        val visible = StringBuilder()

        if (delta != null) {
            val hasReasoning = delta.has("reasoning_content") && !delta.get("reasoning_content").isJsonNull ||
                delta.has("reasoning") && !delta.get("reasoning").isJsonNull
            if (hasReasoning) {
                sawThinking = true
            }
            val toolCallsArr = delta.getAsJsonArray("tool_calls")
            if (toolCallsArr != null) {
                for (tcEl in toolCallsArr) {
                    if (!tcEl.isJsonObject) continue
                    val tcObj = tcEl.asJsonObject
                    val index = tcObj.get("index")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0
                    val buf = openAiToolBuffers.getOrPut(index) { MutableOpenAiToolBuffer() }
                    val tcId = tcObj.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                    if (!tcId.isNullOrBlank()) buf.id = tcId
                    val fnObj = tcObj.getAsJsonObject("function")
                    if (fnObj != null) {
                        val fnName = fnObj.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                        if (!fnName.isNullOrBlank()) buf.name += fnName
                        val argsChunk = fnObj.get("arguments")?.takeIf { it.isJsonPrimitive }?.asString
                        if (argsChunk != null) buf.arguments.append(argsChunk)
                    }
                    sawToolCall = true
                }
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

        if (visible.isEmpty() && !sawThinking && !sawToolCall && finishReason == null) {
            return SseParsedFrame.Ignore
        }
        return SseParsedFrame.Content(
            visibleText = visible.toString(),
            thinkingActivity = sawThinking,
            finishReason = finishReason,
            hasToolCallDelta = sawToolCall,
        )
    }

    private data class MutableOpenAiToolBuffer(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
    )
}
