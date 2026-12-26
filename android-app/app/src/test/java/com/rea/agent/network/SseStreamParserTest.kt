package com.rea.agent.network

import com.google.gson.JsonParser
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.MessageRole
import com.rea.agent.model.ThinkingDepth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SseStreamParserTest {

    @Test
    fun thinkTagSanitizerStripsSplitTagsAndPreservesComparisons() {
        val sanitizer = ThinkTagSanitizer()
        val chunks = listOf(
            "Intro <th",
            "ink>private step 1\nstep 2</t",
            "hink>Answer: 2 < 5 and x < think.",
        )

        val visible = StringBuilder()
        var sawThinking = false
        for (chunk in chunks) {
            val delta = sanitizer.append(chunk)
            visible.append(delta.visibleText)
            if (delta.sawThinkingActivity) {
                sawThinking = true
            }
        }
        val flushed = sanitizer.flushRemaining()
        visible.append(flushed.visibleText)

        assertTrue(sawThinking)
        assertEquals("Intro Answer: 2 < 5 and x < think.", visible.toString())
        assertFalse(visible.toString().contains("private step"))
    }

    @Test
    fun thinkTagSanitizerDiscardsUnclosedThinkingBlockOnFlush() {
        val sanitizer = ThinkTagSanitizer()
        val first = sanitizer.append("Visible.<think>secret unfinished chain")
        val tail = sanitizer.flushRemaining()

        assertEquals("Visible.", first.visibleText)
        assertEquals("", tail.visibleText)
        assertTrue(first.sawThinkingActivity)
        assertTrue(tail.sawThinkingActivity)
    }

    @Test
    fun geminiParserDropsThoughtPartsAndForwardsVisibleText() {
        val parser = SseStreamParser(SseDialect.GEMINI)

        val thoughtFrame = parser.parseDataPayload(
            """{"candidates":[{"content":{"parts":[{"thought":true,"text":"hidden plan"}]}}]}""",
        ) as SseParsedFrame.Content
        assertEquals("", thoughtFrame.visibleText)
        assertTrue(thoughtFrame.thinkingActivity)

        val textFrame = parser.parseDataPayload(
            """{"candidates":[{"content":{"parts":[{"thought":true,"text":"secret"},{"text":"Hello Gemini"}]},"finishReason":"STOP"}]}""",
        ) as SseParsedFrame.Content
        assertEquals("Hello Gemini", textFrame.visibleText)
        assertTrue(textFrame.thinkingActivity)
        assertEquals("STOP", textFrame.finishReason)
    }

    @Test
    fun openAiParserDropsReasoningFieldsStripsThinkTagsAndRecognizesDoneAndErrors() {
        val parser = SseStreamParser(SseDialect.OPENAI_COMPATIBLE)

        val reasoningFrame = parser.parseDataPayload(
            """{"choices":[{"delta":{"reasoning_content":"hidden trace"}}]}""",
        ) as SseParsedFrame.Content
        assertEquals("", reasoningFrame.visibleText)
        assertTrue(reasoningFrame.thinkingActivity)

        val mixedFrame = parser.parseDataPayload(
            """{"choices":[{"delta":{"reasoning":"internal","content":"<think>nope</think>Final output"}}]}""",
        ) as SseParsedFrame.Content
        assertEquals("Final output", mixedFrame.visibleText)
        assertTrue(mixedFrame.thinkingActivity)

        val errFrame = parser.parseDataPayload(
            """{"error":{"code":429,"message":"Rate limit reached"}}""",
        ) as SseParsedFrame.UpstreamError
        assertEquals(429, errFrame.code)
        assertEquals("Rate limit reached", errFrame.message)

        assertEquals(SseParsedFrame.Done, parser.parseDataPayload("[DONE]"))
    }

    @Test
    fun payloadBuilderSetsIncludeThoughtsFalseAndTrimsContextWindow() {
        val geminiTarget = (
            AgentTransportResolver.resolve(
                AgentPreferences(connectionMode = ConnectionMode.BYOK, selectedProvider = AiProvider.GEMINI),
                apiKey = "AIzaTestKey",
                proxyToken = null,
            ) as TransportResolutionResult.Ready
        ).target

        val history = listOf(
            ChatMessage("1", MessageRole.USER, "Msg 1 <think>old secret</think>", 1L),
            ChatMessage("2", MessageRole.ASSISTANT, "Msg 2", 2L),
            ChatMessage("3", MessageRole.USER, "Msg 3", 3L),
            ChatMessage("4", MessageRole.ASSISTANT, "Failed", 4L, errorMessage = "network error"),
            ChatMessage("5", MessageRole.USER, "Msg 5", 5L),
        )

        val geminiBody = ChatRequestPayloadBuilder.buildJsonBody(
            target = geminiTarget,
            messages = history,
            preferences = AgentPreferences(
                thinkingEnabled = true,
                thinkingDepth = ThinkingDepth.FAST,
            ),
            maxContextMessages = 2,
        )
        val geminiRoot = JsonParser.parseString(geminiBody).asJsonObject
        val thinkingConfig = geminiRoot.getAsJsonObject("generationConfig").getAsJsonObject("thinkingConfig")
        assertFalse(thinkingConfig.get("includeThoughts").asBoolean)
        assertEquals("low", thinkingConfig.get("thinkingLevel").asString)

        val geminiContents = geminiRoot.getAsJsonArray("contents")
        assertEquals(2, geminiContents.size())
        assertEquals("Msg 3", geminiContents[0].asJsonObject.getAsJsonArray("parts")[0].asJsonObject.get("text").asString)
        assertEquals("Msg 5", geminiContents[1].asJsonObject.getAsJsonArray("parts")[0].asJsonObject.get("text").asString)

        val openAiTarget = (
            AgentTransportResolver.resolve(
                AgentPreferences(connectionMode = ConnectionMode.BYOK, selectedProvider = AiProvider.GROQ),
                apiKey = "gsk_test",
                proxyToken = null,
            ) as TransportResolutionResult.Ready
        ).target

        val openAiBody = ChatRequestPayloadBuilder.buildJsonBody(
            target = openAiTarget,
            messages = history,
            preferences = AgentPreferences(
                selectedProvider = AiProvider.GROQ,
                thinkingEnabled = true,
                thinkingDepth = ThinkingDepth.BALANCED,
            ),
            maxContextMessages = 10,
        )
        val openAiRoot = JsonParser.parseString(openAiBody).asJsonObject
        assertTrue(openAiRoot.get("stream").asBoolean)
        assertEquals("medium", openAiRoot.get("reasoning_effort").asString)
        val openAiMessages = openAiRoot.getAsJsonArray("messages")
        assertEquals(5, openAiMessages.size())
        assertEquals("Msg 1 ", openAiMessages[1].asJsonObject.get("content").asString)
    }
}
