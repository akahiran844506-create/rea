package com.rea.agent.network

import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ThinkingStage
import com.rea.agent.security.SecretMasker
import com.rea.agent.tools.ToolCallInvocation
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class StreamFailure(
    val userMessage: String,
    val httpCode: Int? = null,
    val retryAfterSeconds: Int? = null,
    val isRetryableForFallback: Boolean = false,
    val didEmitVisibleOutput: Boolean = false,
)

sealed interface StreamEvent {
    data class Started(val providerLabel: String, val modelId: String) : StreamEvent
    data class ThinkingActivity(val stage: ThinkingStage) : StreamEvent
    data class TextDelta(val chunk: String) : StreamEvent
    data class ToolCallsRequested(
        val calls: List<ToolCallInvocation>,
        val assistantText: String,
    ) : StreamEvent
    data class Completed(val providerLabel: String, val modelId: String) : StreamEvent
    data class Failed(val failure: StreamFailure) : StreamEvent
}

interface StreamingChatClient {
    fun streamCompletion(
        target: ResolvedTransportTarget,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
        turnContext: AgentTurnContext = AgentTurnContext(),
    ): Flow<StreamEvent>
}

class OkHttpStreamingChatClient(
    private val httpClient: OkHttpClient,
) : StreamingChatClient {

    override fun streamCompletion(
        target: ResolvedTransportTarget,
        messages: List<ChatMessage>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
        turnContext: AgentTurnContext,
    ): Flow<StreamEvent> = channelFlow {
        val providerLabel = when (target) {
            is ResolvedTransportTarget.DirectByok -> target.provider.displayName
            is ResolvedTransportTarget.ProxyRelay -> "${target.platform.label} (${target.providerId})"
        }
        val dialect = when (target) {
            is ResolvedTransportTarget.DirectByok ->
                if (target.provider == AiProvider.GEMINI) SseDialect.GEMINI else SseDialect.OPENAI_COMPATIBLE
            is ResolvedTransportTarget.ProxyRelay ->
                SseDialect.OPENAI_COMPATIBLE
        }

        val jsonPayload = ChatRequestPayloadBuilder.buildJsonBody(
            target = target,
            messages = messages,
            preferences = preferences,
            maxContextMessages = maxContextMessages,
            turnContext = turnContext,
        )
        val requestBuilder = Request.Builder()
            .url(target.chatEndpointUrl)
            .post(jsonPayload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")

        for ((name, value) in target.headers) {
            if (!name.equals("Accept", ignoreCase = true)) {
                requestBuilder.header(name, value)
            }
        }

        val sensitiveValues = listOfNotNull(
            target.headers["x-goog-api-key"],
            target.headers["Authorization"]?.removePrefix("Bearer ")?.trim(),
        ).filter { it.isNotBlank() }

        val call = httpClient.newCall(requestBuilder.build())
        val completedNormally = AtomicBoolean(false)
        val cancelWatcher = launch(Dispatchers.Unconfined) {
            try {
                awaitCancellation()
            } finally {
                if (!completedNormally.get()) {
                    call.cancel()
                }
            }
        }

        var emittedVisible = false
        val visibleTextBuffer = StringBuilder()
        try {
            send(StreamEvent.Started(providerLabel = providerLabel, modelId = target.modelId))
            send(
                StreamEvent.ThinkingActivity(
                    if (preferences.thinkingEnabled) ThinkingStage.REASONING else ThinkingStage.CONNECTING,
                ),
            )

            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val rawError = response.body?.string().orEmpty()
                        .replace('\n', ' ')
                        .take(220)
                    val safeError = redactAll(rawError, sensitiveValues)
                    val retryAfter = response.header("Retry-After")?.toIntOrNull()
                    val retryable = response.code == 429 || response.code == 408 || response.code >= 500
                    val friendlyMessage = when (response.code) {
                        401, 403 -> "$providerLabel rejected authentication (HTTP ${response.code}). Check your key."
                        429 -> "$providerLabel free-tier rate limit reached (HTTP 429)."
                        in 500..599 -> "$providerLabel upstream error (HTTP ${response.code})."
                        else -> "$providerLabel returned HTTP ${response.code}: ${safeError.ifBlank { response.message }}"
                    }
                    send(
                        StreamEvent.Failed(
                            StreamFailure(
                                userMessage = friendlyMessage,
                                httpCode = response.code,
                                retryAfterSeconds = retryAfter,
                                isRetryableForFallback = retryable,
                                didEmitVisibleOutput = false,
                            ),
                        ),
                    )
                    return@channelFlow
                }

                val body = response.body
                if (body == null) {
                    send(
                        StreamEvent.Failed(
                            StreamFailure(
                                userMessage = "Empty streaming response from $providerLabel.",
                                isRetryableForFallback = true,
                                didEmitVisibleOutput = false,
                            ),
                        ),
                    )
                    return@channelFlow
                }

                val source = body.source()
                val parser = SseStreamParser(dialect = dialect)
                val eventData = StringBuilder()
                var upstreamErrorEmitted = false

                suspend fun flushEventBuffer(): Boolean {
                    if (eventData.isEmpty()) return false
                    val payload = eventData.toString()
                    eventData.clear()
                    when (val frame = parser.parseDataPayload(payload)) {
                        SseParsedFrame.Done -> return true
                        SseParsedFrame.Ignore -> Unit
                        is SseParsedFrame.UpstreamError -> {
                            val safe = redactAll(frame.message, sensitiveValues)
                            val retryable = !emittedVisible &&
                                (frame.code == 429 || (frame.code != null && frame.code >= 500))
                            upstreamErrorEmitted = true
                            send(
                                StreamEvent.Failed(
                                    StreamFailure(
                                        userMessage = safe,
                                        httpCode = frame.code,
                                        isRetryableForFallback = retryable,
                                        didEmitVisibleOutput = emittedVisible,
                                    ),
                                ),
                            )
                            return true
                        }
                        is SseParsedFrame.Content -> {
                            if ((frame.thinkingActivity || frame.hasToolCallDelta) && !emittedVisible) {
                                send(
                                    StreamEvent.ThinkingActivity(
                                        if (frame.hasToolCallDelta) ThinkingStage.THINKING_TOOLS else ThinkingStage.REASONING,
                                    ),
                                )
                            }
                            if (frame.visibleText.isNotEmpty()) {
                                if (!emittedVisible) {
                                    send(StreamEvent.ThinkingActivity(ThinkingStage.DRAFTING))
                                }
                                emittedVisible = true
                                visibleTextBuffer.append(frame.visibleText)
                                send(StreamEvent.TextDelta(frame.visibleText))
                            }
                        }
                    }
                    return false
                }

                var reachedDone = false
                while (currentCoroutineContext().isActive && !reachedDone) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isEmpty()) {
                        reachedDone = flushEventBuffer()
                    } else if (line.startsWith(":")) {
                        continue
                    } else if (line.startsWith("data:")) {
                        val afterPrefix = line.substring(5)
                        val chunk = if (afterPrefix.startsWith(" ")) afterPrefix.substring(1) else afterPrefix
                        if (eventData.isNotEmpty()) {
                            eventData.append('\n')
                        }
                        eventData.append(chunk)
                    }
                }

                if (!currentCoroutineContext().isActive || call.isCanceled()) {
                    throw CancellationException("Stream cancelled")
                }

                if (!reachedDone) {
                    flushEventBuffer()
                }
                if (upstreamErrorEmitted) {
                    return@channelFlow
                }
                val tail = parser.finish()
                if (tail.visibleText.isNotEmpty()) {
                    emittedVisible = true
                    visibleTextBuffer.append(tail.visibleText)
                    send(StreamEvent.TextDelta(tail.visibleText))
                }

                val requestedTools = parser.drainToolCalls()
                if (requestedTools.isNotEmpty()) {
                    send(
                        StreamEvent.ToolCallsRequested(
                            calls = requestedTools,
                            assistantText = visibleTextBuffer.toString(),
                        ),
                    )
                } else if (!emittedVisible) {
                    send(
                        StreamEvent.Failed(
                            StreamFailure(
                                userMessage = "$providerLabel completed without returning text.",
                                isRetryableForFallback = true,
                                didEmitVisibleOutput = false,
                            ),
                        ),
                    )
                } else {
                    send(StreamEvent.Completed(providerLabel = providerLabel, modelId = target.modelId))
                }
            }
        } catch (cancel: CancellationException) {
            call.cancel()
            throw cancel
        } catch (error: IOException) {
            if (!currentCoroutineContext().isActive || call.isCanceled()) {
                throw CancellationException("Stream cancelled", error)
            }
            val safeMsg = redactAll(error.message ?: "Network connection interrupted", sensitiveValues)
            send(
                StreamEvent.Failed(
                    StreamFailure(
                        userMessage = safeMsg,
                        isRetryableForFallback = !emittedVisible,
                        didEmitVisibleOutput = emittedVisible,
                    ),
                ),
            )
        } finally {
            completedNormally.set(true)
            cancelWatcher.cancel()
        }
    }.flowOn(Dispatchers.IO)

    private fun redactAll(text: String, secrets: List<String>): String {
        var result = text
        for (secret in secrets) {
            result = SecretMasker.redactFromText(result, secret)
        }
        return result
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
