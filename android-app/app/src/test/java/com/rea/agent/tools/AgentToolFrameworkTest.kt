package com.rea.agent.tools

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.gson.JsonParser
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.AttachmentKind
import com.rea.agent.model.ChatAttachmentRef
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.MessageRole
import com.rea.agent.model.PreparedAttachment
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.ToolRiskLevel
import com.rea.agent.network.AgentTurnContext
import com.rea.agent.network.AgentTransportResolver
import com.rea.agent.network.ChatRequestPayloadBuilder
import com.rea.agent.network.FallbackChatOrchestrator
import com.rea.agent.network.OkHttpStreamingChatClient
import com.rea.agent.network.SseDialect
import com.rea.agent.network.SseParsedFrame
import com.rea.agent.network.SseStreamParser
import com.rea.agent.network.ToolContinuationResult
import com.rea.agent.network.ToolContinuationTurn
import com.rea.agent.network.TransportResolutionResult
import com.rea.agent.search.WebSearchGateway
import com.rea.agent.search.WebSearchOutcome
import com.rea.agent.security.ApiKeyCipher
import com.rea.agent.security.EncryptedPayload
import com.rea.agent.security.SecureApiKeyVault
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.stream.data.StreamTubePreferencesStore
import com.rea.stream.data.StreamTubeRepository
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class ToolTestCipher : ApiKeyCipher {
    override fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload =
        EncryptedPayload("dGVzdGl2", plainText.toByteArray(StandardCharsets.UTF_8).toByteString().base64())

    override fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String =
        String(payload.ciphertextBase64.decodeBase64()!!.toByteArray(), StandardCharsets.UTF_8)
}

class AgentToolFrameworkTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore(name: String): DataStore<Preferences> {
        val file = tempFolder.newFile(name).also { it.delete() }
        return PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
    }

    @Test
    fun sseParserAccumulatesGeminiThoughtSignatureAndOpenAiStreamingToolCalls() {
        val geminiParser = SseStreamParser(SseDialect.GEMINI)
        val gFrame = geminiParser.parseDataPayload(
            """{"candidates":[{"content":{"parts":[{"functionCall":{"id":"g1","name":"web_search","args":{"query":"KMP 2026"}},"thoughtSignature":"sig_abc123"}]}}]}""",
        ) as SseParsedFrame.Content
        assertTrue(gFrame.hasToolCallDelta)
        val gCalls = geminiParser.drainToolCalls()
        assertEquals(1, gCalls.size)
        assertEquals("web_search", gCalls[0].name)
        assertEquals("sig_abc123", gCalls[0].thoughtSignature)

        val openAiParser = SseStreamParser(SseDialect.OPENAI_COMPATIBLE)
        openAiParser.parseDataPayload(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"search_video_catalog","arguments":"{\"que"}}]}}]}""",
        )
        openAiParser.parseDataPayload(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"ry\":\"HLS\"}"}}]},"finish_reason":"tool_calls"}]}""",
        )
        val oCalls = openAiParser.drainToolCalls()
        assertEquals(1, oCalls.size)
        assertEquals("c1", oCalls[0].id)
        assertEquals("search_video_catalog", oCalls[0].name)
        assertEquals("""{"query":"HLS"}""", oCalls[0].argumentsJson)
    }

    @Test
    fun payloadBuilderSupportsMultimodalAttachmentsToolsAndContinuationTurns() {
        val geminiTarget = (
            AgentTransportResolver.resolve(
                AgentPreferences(connectionMode = ConnectionMode.BYOK, selectedProvider = AiProvider.GEMINI),
                apiKey = "AIzaKey",
                proxyToken = null,
            ) as TransportResolutionResult.Ready
        ).target

        val imgAttachment = PreparedAttachment(
            ref = ChatAttachmentRef("a1", "photo.jpg", "image/jpeg", 512L, AttachmentKind.IMAGE, "50x50"),
            inlineBase64 = "AQI=",
        )
        val docAttachment = PreparedAttachment(
            ref = ChatAttachmentRef("a2", "notes.txt", "text/plain", 40L, AttachmentKind.TEXT_DOCUMENT, "12 chars"),
            extractedText = "Sample notes",
        )
        val history = listOf(ChatMessage("u1", MessageRole.USER, "Check these", 1L, attachments = listOf(imgAttachment.ref, docAttachment.ref)))
        val continuation = listOf(
            ToolContinuationTurn(
                assistantText = "",
                results = listOf(
                    ToolContinuationResult(
                        invocation = ToolCallInvocation("c1", "web_search", """{"query":"rea"}""", thoughtSignature = "sig999"),
                        resultJson = """{"resultCount":1}""",
                    ),
                ),
            ),
        )

        val geminiBody = ChatRequestPayloadBuilder.buildJsonBody(
            target = geminiTarget,
            messages = history,
            preferences = AgentPreferences(toolsEnabled = true),
            maxContextMessages = 10,
            turnContext = AgentTurnContext(
                attachmentsForLatestUserTurn = listOf(imgAttachment, docAttachment),
                searchContextBlock = "Live web results: [S1] REA",
                continuationRounds = continuation,
                includeTools = true,
            ),
        )
        val geminiRoot = JsonParser.parseString(geminiBody).asJsonObject
        assertTrue(geminiRoot.has("tools"))
        val contents = geminiRoot.getAsJsonArray("contents")
        assertEquals(3, contents.size())
        assertEquals("image/jpeg", contents[0].asJsonObject.getAsJsonArray("parts")[1].asJsonObject.getAsJsonObject("inlineData").get("mimeType").asString)
        assertEquals("sig999", contents[1].asJsonObject.getAsJsonArray("parts")[0].asJsonObject.get("thoughtSignature").asString)
        assertEquals("user", contents[2].asJsonObject.get("role").asString)
        assertEquals("web_search", contents[2].asJsonObject.getAsJsonArray("parts")[0].asJsonObject.getAsJsonObject("functionResponse").get("name").asString)

        val proxyTarget = (
            AgentTransportResolver.resolve(
                AgentPreferences(
                    connectionMode = ConnectionMode.PROXY,
                    selectedProvider = AiProvider.GEMINI,
                    proxyPlatform = ProxyPlatform.CLOUDFLARE_WORKER,
                    proxyBaseUrl = "https://proxy.example.workers.dev",
                ),
                apiKey = null,
                proxyToken = "tok",
            ) as TransportResolutionResult.Ready
        ).target

        val pdfAttachment = PreparedAttachment(
            ref = ChatAttachmentRef("a3", "spec.pdf", "application/pdf", 128L, AttachmentKind.PDF, "1 p"),
            inlineBase64 = "JVBERg==",
        )
        val openAiBody = ChatRequestPayloadBuilder.buildJsonBody(
            target = proxyTarget,
            messages = history,
            preferences = AgentPreferences(connectionMode = ConnectionMode.PROXY, selectedProvider = AiProvider.GEMINI, toolsEnabled = true),
            maxContextMessages = 10,
            turnContext = AgentTurnContext(
                attachmentsForLatestUserTurn = listOf(imgAttachment, pdfAttachment),
                includeTools = true,
            ),
        )
        val openAiRoot = JsonParser.parseString(openAiBody).asJsonObject
        assertTrue(openAiRoot.has("tools"))
        val userContentArr = openAiRoot.getAsJsonArray("messages")[1].asJsonObject.getAsJsonArray("content")
        assertEquals("image_url", userContentArr[1].asJsonObject.get("type").asString)
        assertEquals("file", userContentArr[2].asJsonObject.get("type").asString)
    }

    @Test
    fun turnRunnerExecutesApprovedToolsMutatesStreamTubeSafelyAndRespectsDenials() = runBlocking {
        val vault = SecureApiKeyVault(newDataStore("tools_vault.preferences_pb"), ToolTestCipher())
        vault.saveSecret(AiProvider.GEMINI.secretSlot, "AIzaToolKey")

        val streamTubeRepo = StreamTubeRepository(StreamTubePreferencesStore(newDataStore("tools_stream.preferences_pb")))
        streamTubeRepo.ensureLoaded()

        val fakeSearch = object : WebSearchGateway {
            override suspend fun search(
                query: String,
                preferences: AgentPreferences,
                maxResults: Int,
                maxContextChars: Int,
            ): WebSearchOutcome {
                val citation = SearchSourceCitation("Android Media3", "https://developer.android.com/media", "Media3 guide", "Wikipedia")
                return WebSearchOutcome.Success("Wikipedia REST", listOf(citation), "[S1] Android Media3")
            }
        }
        val executor = AgentToolExecutor(
            webSearchGateway = fakeSearch,
            streamTubeRepository = streamTubeRepo,
            resolveMemoryBudget = { pref -> DeviceMemoryProfileResolver.resolve(4_000_000_000L, false, pref) },
        )

        val roundCall = AtomicInteger(0)
        val mockHttp = OkHttpClient.Builder().addInterceptor { chain ->
            val round = roundCall.incrementAndGet()
            val bodyJson = chain.request().body.let { rb ->
                val buf = okio.Buffer()
                rb?.writeTo(buf)
                buf.readUtf8()
            }
            val sse = when (round) {
                1 -> """data: {"candidates":[{"content":{"parts":[{"functionCall":{"id":"c1","name":"web_search","args":{"query":"media3"}}},{"functionCall":{"id":"c2","name":"save_video_to_playlist","args":{"video_id":"bbb-hls","playlist_title":"Agent Picks"}}},{"functionCall":{"id":"c3","name":"toggle_channel_subscription","args":{"channel_id":"mango-vfx"}}}]}}]}""" + "\n\n"
                else -> {
                    assertTrue(bodyJson.contains("Agent Picks"))
                    assertTrue(bodyJson.contains("denied"))
                    """data: {"candidates":[{"content":{"parts":[{"text":"Saved video cleanly and respected your denial for Mango VFX [S1]."}]},"finishReason":"STOP"}]}""" + "\n\n"
                }
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(sse.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()

        val orchestrator = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(mockHttp))
        val runner = AgentTurnRunner(orchestrator, fakeSearch, executor)
        val seenApprovals = mutableListOf<String>()

        val events = runner.runTurn(
            preferences = AgentPreferences(toolsEnabled = true, webSearchEnabled = false),
            conversationHistory = listOf(ChatMessage("u1", MessageRole.USER, "Research media3 and organize playlist", 1L)),
            latestPrompt = "Research media3 and organize playlist",
            attachments = emptyList(),
            maxContextMessages = 10,
            requestApproval = { approval ->
                seenApprovals.add(approval.toolName)
                when (approval.toolName) {
                    AgentToolRegistry.TOOL_TOGGLE_SUBSCRIPTION -> {
                        assertEquals(ToolRiskLevel.LOCAL_STATE_CHANGE, approval.riskLevel)
                        false
                    }
                    else -> true
                }
            },
        ).toList()

        assertEquals(listOf("web_search", "save_video_to_playlist", "toggle_channel_subscription"), seenApprovals)
        val toolRecords = events.filterIsInstance<AgentTurnEvent.ToolRecordAdded>().map { it.record }
        assertEquals(3, toolRecords.size)
        assertTrue(toolRecords[0].approved && toolRecords[0].succeeded)
        assertTrue(toolRecords[1].approved && toolRecords[1].succeeded)
        assertFalse(toolRecords[2].approved)

        val citations = events.filterIsInstance<AgentTurnEvent.CitationsUpdated>().last().citations
        assertEquals("https://developer.android.com/media", citations.single().url)
        assertTrue(events.last() is AgentTurnEvent.Completed)

        val finalStreamState = streamTubeRepo.state.value
        val createdPlaylist = finalStreamState.playlists.firstOrNull { it.title == "Agent Picks" }
        assertTrue(createdPlaylist != null && "bbb-hls" in createdPlaylist.videoIds)
        assertFalse("mango-vfx" in finalStreamState.subscribedChannelIds)
    }

    @Test
    fun turnRunnerStopsAtMaxToolRoundsGuard() = runBlocking {
        val vault = SecureApiKeyVault(newDataStore("max_rounds_vault.preferences_pb"), ToolTestCipher())
        vault.saveSecret(AiProvider.GEMINI.secretSlot, "AIzaLoopKey")
        val streamTubeRepo = StreamTubeRepository(StreamTubePreferencesStore(newDataStore("loop_stream.preferences_pb")))
        val fakeSearch = object : WebSearchGateway {
            override suspend fun search(query: String, preferences: AgentPreferences, maxResults: Int, maxContextChars: Int) =
                WebSearchOutcome.Success("Mock", emptyList(), "")
        }
        val executor = AgentToolExecutor(fakeSearch, streamTubeRepo) { DeviceMemoryProfileResolver.resolve(4_000_000_000L, false, it) }

        val infiniteToolClient = OkHttpClient.Builder().addInterceptor { chain ->
            val sse = """data: {"candidates":[{"content":{"parts":[{"functionCall":{"id":"loop","name":"get_device_memory_profile","args":{}}}]}}]}""" + "\n\n"
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(sse.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()

        val orchestrator = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(infiniteToolClient))
        val runner = AgentTurnRunner(orchestrator, fakeSearch, executor)

        val events = runner.runTurn(
            preferences = AgentPreferences(toolsEnabled = true),
            conversationHistory = listOf(ChatMessage("u1", MessageRole.USER, "Check RAM repeatedly", 1L)),
            latestPrompt = "Check RAM repeatedly",
            attachments = emptyList(),
            maxContextMessages = 10,
            requestApproval = { true },
        ).toList()

        val failed = events.last() as AgentTurnEvent.Failed
        assertTrue(failed.userMessage.contains("maximum tool rounds"))
    }
}
