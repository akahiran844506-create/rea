package com.rea.agent.network

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.MessageRole
import com.rea.agent.security.ApiKeyCipher
import com.rea.agent.security.EncryptedPayload
import com.rea.agent.security.SecureApiKeyVault
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class Phase2TestCipher : ApiKeyCipher {
    override fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload {
        val encoded = plainText.toByteArray(StandardCharsets.UTF_8).toByteString().base64()
        return EncryptedPayload(ivBase64 = "dGVzdGl2", ciphertextBase64 = encoded)
    }

    override fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String =
        String(payload.ciphertextBase64.decodeBase64()!!.toByteArray(), StandardCharsets.UTF_8)
}

class StreamingAndFallbackTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newVault(name: String): SecureApiKeyVault {
        val file = tempFolder.newFile(name).also { it.delete() }
        val store: DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
        return SecureApiKeyVault(store, Phase2TestCipher())
    }

    private fun geminiTarget(apiKey: String = "AIzaSecret123"): ResolvedTransportTarget =
        (
            AgentTransportResolver.resolve(
                AgentPreferences(connectionMode = ConnectionMode.BYOK, selectedProvider = AiProvider.GEMINI),
                apiKey = apiKey,
                proxyToken = null,
            ) as TransportResolutionResult.Ready
        ).target

    private fun sampleUserHistory(): List<ChatMessage> = listOf(
        ChatMessage(
            id = "u1",
            role = MessageRole.USER,
            content = "Summarize Phase 2 architecture.",
            createdAtEpochMs = 100L,
        ),
    )

    @Test
    fun okHttpClientStreamsGeminiSseAndStripsThoughtParts() = runBlocking {
        val ssePayload = buildString {
            append(": keepalive\n\n")
            append("""data: {"candidates":[{"content":{"parts":[{"thought":true,"text":"hidden reasoning"}]}}]}""")
            append("\n\n")
            append("""data: {"candidates":[{"content":{"parts":[{"text":"Hello "}]}}]}""")
            append("\n\n")
            append("""data: {"candidates":[{"content":{"parts":[{"text":"world!"}]},"finishReason":"STOP"}]}""")
            append("\n\n")
        }

        val httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(ssePayload.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()

        val client = OkHttpStreamingChatClient(httpClient)
        val events = client.streamCompletion(
            target = geminiTarget(),
            messages = sampleUserHistory(),
            preferences = AgentPreferences(),
            maxContextMessages = 10,
        ).toList()

        val combinedText = events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.chunk }
        assertEquals("Hello world!", combinedText)
        assertFalse(combinedText.contains("hidden reasoning"))
        assertTrue(events.first() is StreamEvent.Started)
        assertTrue(events.last() is StreamEvent.Completed)
    }

    @Test
    fun okHttpClientStopsAfterUpstreamErrorWithoutDuplicateCompletion() = runBlocking {
        val secret = "AIzaSecretUpstream99"
        val ssePayload = buildString {
            append("""data: {"candidates":[{"content":{"parts":[{"text":"Part1 "}]}}]}""")
            append("\n\n")
            append("""data: {"error":{"code":500,"message":"Error near $secret"}}""")
            append("\n\n")
        }

        val httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(ssePayload.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()

        val events = OkHttpStreamingChatClient(httpClient).streamCompletion(
            target = geminiTarget(secret),
            messages = sampleUserHistory(),
            preferences = AgentPreferences(),
            maxContextMessages = 10,
        ).toList()

        val failures = events.filterIsInstance<StreamEvent.Failed>()
        val completions = events.filterIsInstance<StreamEvent.Completed>()
        assertEquals(1, failures.size)
        assertEquals(0, completions.size)
        assertTrue(failures.single().failure.didEmitVisibleOutput)
        assertFalse(failures.single().failure.isRetryableForFallback)
        assertFalse(failures.single().failure.userMessage.contains(secret))
        assertTrue(failures.single().failure.userMessage.contains("[REDACTED]"))
    }

    @Test
    fun okHttpClientRedactsSecretsAndClassifiesHttpStatusCodes() = runBlocking {
        val secret = "AIzaSuperSecretKey777"

        val client400 = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(400)
                .message("Bad Request")
                .body("""{"error":"Bad key $secret"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val events400 = OkHttpStreamingChatClient(client400).streamCompletion(
            target = geminiTarget(secret),
            messages = sampleUserHistory(),
            preferences = AgentPreferences(),
            maxContextMessages = 10,
        ).toList()
        val fail400 = (events400.last() as StreamEvent.Failed).failure
        assertFalse(fail400.isRetryableForFallback)
        assertFalse(fail400.userMessage.contains(secret))
        assertTrue(fail400.userMessage.contains("[REDACTED]"))

        val client429 = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .header("Retry-After", "12")
                .message("Too Many Requests")
                .body("rate limit".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val events429 = OkHttpStreamingChatClient(client429).streamCompletion(
            target = geminiTarget(secret),
            messages = sampleUserHistory(),
            preferences = AgentPreferences(),
            maxContextMessages = 10,
        ).toList()
        val fail429 = (events429.last() as StreamEvent.Failed).failure
        assertTrue(fail429.isRetryableForFallback)
        assertEquals(429, fail429.httpCode)
        assertEquals(12, fail429.retryAfterSeconds)
    }

    @Test
    fun cancellingStreamImmediatelyCancelsOkHttpCall() = runBlocking {
        val firstChunkDelivered = CountDownLatch(1)
        val capturedCall = AtomicReference<Call?>(null)
        val cancellationThrown = AtomicBoolean(false)

        val httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val call = chain.call()
            capturedCall.set(call)
            val body = object : ResponseBody() {
                override fun contentType() = "text/event-stream".toMediaType()
                override fun contentLength() = -1L
                override fun source(): BufferedSource {
                    val customSource = object : Source {
                        private var sentFirstChunk = false

                        override fun read(sink: Buffer, byteCount: Long): Long {
                            if (!sentFirstChunk) {
                                sentFirstChunk = true
                                sink.writeUtf8("""data: {"candidates":[{"content":{"parts":[{"text":"First "}]}}]}""" + "\n\n")
                                return sink.size
                            }
                            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                            while (System.nanoTime() < deadline) {
                                if (call.isCanceled()) {
                                    throw IOException("Canceled")
                                }
                                Thread.sleep(10)
                            }
                            return -1L
                        }

                        override fun timeout(): Timeout = Timeout.NONE
                        override fun close() = Unit
                    }
                    return customSource.buffer()
                }
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body)
                .build()
        }.build()

        val client = OkHttpStreamingChatClient(httpClient)
        val job = launch(Dispatchers.Default) {
            try {
                client.streamCompletion(
                    target = geminiTarget(),
                    messages = sampleUserHistory(),
                    preferences = AgentPreferences(),
                    maxContextMessages = 10,
                ).collect { event ->
                    if (event is StreamEvent.TextDelta) {
                        firstChunkDelivered.countDown()
                    }
                }
            } catch (_: CancellationException) {
                cancellationThrown.set(true)
            }
        }

        assertTrue(firstChunkDelivered.await(3, TimeUnit.SECONDS))
        job.cancel()
        job.join()

        assertTrue(capturedCall.get()?.isCanceled() == true)
        assertTrue(cancellationThrown.get())
    }

    @Test
    fun fallbackSwitchesToSecondKeyedProviderOn429() = runBlocking {
        val vault = newVault("fallback_429.preferences_pb")
        vault.saveSecret(AiProvider.GEMINI.secretSlot, "AIzaPrimaryKey")
        vault.saveSecret(AiProvider.GROQ.secretSlot, "gsk_BackupKey")

        val requestedUrls = mutableListOf<String>()
        val httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            requestedUrls.add(url)
            if (url.contains("generativelanguage.googleapis.com")) {
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .body("""{"error":"quota exceeded"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            } else {
                val sse = """data: {"choices":[{"delta":{"content":"Groq backup answer"}}]}""" + "\n\ndata: [DONE]\n\n"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(sse.toResponseBody("text/event-stream".toMediaType()))
                    .build()
            }
        }.build()

        val orchestrator = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(httpClient))
        val events = orchestrator.streamWithFallback(
            preferences = AgentPreferences(selectedProvider = AiProvider.GEMINI, fallbackEnabled = true),
            messages = sampleUserHistory(),
            maxContextMessages = 10,
        ).toList()

        assertEquals(2, requestedUrls.size)
        assertTrue(events.any { it is OrchestratorEvent.SwitchedFallback })
        val text = events.filterIsInstance<OrchestratorEvent.TextDelta>().joinToString("") { it.chunk }
        assertEquals("Groq backup answer", text)
        val completed = events.filterIsInstance<OrchestratorEvent.Completed>().single()
        assertEquals(AiProvider.GROQ.id, completed.providerId)
        assertTrue(completed.usedFallback)
    }

    @Test
    fun fallbackDoesNotSwitchAfterVisibleOutputOrOnAuthErrorOrWhenDisabled() = runBlocking {
        val vault = newVault("fallback_guards.preferences_pb")
        vault.saveSecret(AiProvider.GEMINI.secretSlot, "AIzaPrimaryKey")
        vault.saveSecret(AiProvider.GROQ.secretSlot, "gsk_BackupKey")

        val requestedAfterPartial = mutableListOf<String>()
        val partialFailClient = OkHttpClient.Builder().addInterceptor { chain ->
            requestedAfterPartial.add(chain.request().url.toString())
            val failingSource = object : Source {
                private var step = 0
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (step == 0) {
                        step++
                        sink.writeUtf8("""data: {"candidates":[{"content":{"parts":[{"text":"Partial output "}]}}]}""" + "\n\n")
                        return sink.size
                    }
                    throw IOException("socket reset")
                }

                override fun timeout(): Timeout = Timeout.NONE
                override fun close() = Unit
            }
            val body = object : ResponseBody() {
                override fun contentType() = "text/event-stream".toMediaType()
                override fun contentLength() = -1L
                override fun source() = failingSource.buffer()
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body)
                .build()
        }.build()

        val orchestratorPartial = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(partialFailClient))
        val partialEvents = orchestratorPartial.streamWithFallback(
            preferences = AgentPreferences(selectedProvider = AiProvider.GEMINI, fallbackEnabled = true),
            messages = sampleUserHistory(),
            maxContextMessages = 10,
        ).toList()

        assertEquals(1, requestedAfterPartial.size)
        assertFalse(partialEvents.any { it is OrchestratorEvent.SwitchedFallback })
        val partialFail = partialEvents.filterIsInstance<OrchestratorEvent.Failed>().single()
        assertTrue(partialFail.didEmitVisibleOutput)

        val authHits = mutableListOf<String>()
        val authFailClient = OkHttpClient.Builder().addInterceptor { chain ->
            authHits.add(chain.request().url.toString())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .body("unauthorized".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val orchestratorAuth = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(authFailClient))
        val authEvents = orchestratorAuth.streamWithFallback(
            preferences = AgentPreferences(selectedProvider = AiProvider.GEMINI, fallbackEnabled = true),
            messages = sampleUserHistory(),
            maxContextMessages = 10,
        ).toList()

        assertEquals(1, authHits.size)
        assertFalse(authEvents.any { it is OrchestratorEvent.SwitchedFallback })
        assertTrue(authEvents.last() is OrchestratorEvent.Failed)

        val disabledHits = mutableListOf<String>()
        val disabledClient = OkHttpClient.Builder().addInterceptor { chain ->
            disabledHits.add(chain.request().url.toString())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .body("quota".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val orchestratorDisabled = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(disabledClient))
        val disabledEvents = orchestratorDisabled.streamWithFallback(
            preferences = AgentPreferences(selectedProvider = AiProvider.GEMINI, fallbackEnabled = false),
            messages = sampleUserHistory(),
            maxContextMessages = 10,
        ).toList()

        assertEquals(1, disabledHits.size)
        assertTrue(disabledEvents.last() is OrchestratorEvent.Failed)

        val cancelReady = CountDownLatch(1)
        val capturedOrchestratorCall = AtomicReference<Call?>(null)
        val cancelStream = OkHttpClient.Builder().addInterceptor { chain ->
            val call = chain.call()
            capturedOrchestratorCall.set(call)
            val waitingSource = object : Source {
                private var sent = false
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (!sent) {
                        sent = true
                        sink.writeUtf8("""data: {"candidates":[{"content":{"parts":[{"text":"Wait"}]}}]}""" + "\n\n")
                        return sink.size
                    }
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                    while (System.nanoTime() < deadline) {
                        if (call.isCanceled()) {
                            throw IOException("Canceled")
                        }
                        Thread.sleep(10)
                    }
                    return -1L
                }

                override fun timeout(): Timeout = Timeout.NONE
                override fun close() = Unit
            }
            val body = object : ResponseBody() {
                override fun contentType() = "text/event-stream".toMediaType()
                override fun contentLength() = -1L
                override fun source() = waitingSource.buffer()
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body)
                .build()
        }.build()

        val cancelableOrchestrator = FallbackChatOrchestrator(vault, OkHttpStreamingChatClient(cancelStream))
        val switchedAfterCancel = AtomicBoolean(false)
        val cancelCaught = AtomicBoolean(false)
        val cancelJob = launch(Dispatchers.Default) {
            try {
                cancelableOrchestrator.streamWithFallback(
                    preferences = AgentPreferences(selectedProvider = AiProvider.GEMINI, fallbackEnabled = true),
                    messages = sampleUserHistory(),
                    maxContextMessages = 10,
                ).collect { ev ->
                    when (ev) {
                        is OrchestratorEvent.TextDelta -> cancelReady.countDown()
                        is OrchestratorEvent.SwitchedFallback -> switchedAfterCancel.set(true)
                        else -> Unit
                    }
                }
            } catch (_: CancellationException) {
                cancelCaught.set(true)
            }
        }
        assertTrue(cancelReady.await(3, TimeUnit.SECONDS))
        cancelJob.cancel()
        cancelJob.join()
        assertTrue(cancelCaught.get())
        assertTrue(capturedOrchestratorCall.get()?.isCanceled() == true)
        assertFalse(switchedAfterCancel.get())
    }
}
