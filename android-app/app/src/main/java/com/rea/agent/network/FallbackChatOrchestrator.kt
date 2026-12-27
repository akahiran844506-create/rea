package com.rea.agent.network

import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.SecretSlot
import com.rea.agent.model.ThinkingStage
import com.rea.agent.security.SecretReadResult
import com.rea.agent.security.SecureApiKeyVault
import com.rea.agent.tools.ToolCallInvocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface OrchestratorEvent {
    data class AttemptStarted(
        val providerId: String,
        val providerLabel: String,
        val modelId: String,
        val isFallback: Boolean,
    ) : OrchestratorEvent

    data class ThinkingActivity(val stage: ThinkingStage) : OrchestratorEvent

    data class SwitchedFallback(
        val fromLabel: String,
        val toLabel: String,
        val reason: String,
    ) : OrchestratorEvent

    data class TextDelta(val chunk: String) : OrchestratorEvent

    data class ToolCallsRequested(
        val providerId: String,
        val providerLabel: String,
        val modelId: String,
        val usedFallback: Boolean,
        val calls: List<ToolCallInvocation>,
        val assistantText: String,
    ) : OrchestratorEvent

    data class Completed(
        val providerId: String,
        val providerLabel: String,
        val modelId: String,
        val usedFallback: Boolean,
    ) : OrchestratorEvent

    data class Failed(
        val userMessage: String,
        val retryAfterSeconds: Int? = null,
        val didEmitVisibleOutput: Boolean = false,
    ) : OrchestratorEvent
}

class FallbackChatOrchestrator(
    private val keyVault: SecureApiKeyVault,
    private val streamingClient: StreamingChatClient,
) {
    fun streamWithFallback(
        preferences: AgentPreferences,
        messages: List<ChatMessage>,
        maxContextMessages: Int,
        turnContext: AgentTurnContext = AgentTurnContext(),
    ): Flow<OrchestratorEvent> = flow {
        val candidates = resolveCandidateTargets(preferences)
        if (candidates.isEmpty()) {
            val message = when (preferences.connectionMode) {
                ConnectionMode.BYOK ->
                    "No valid provider credentials found. Add a free API key in Model & API Setup."
                ConnectionMode.PROXY ->
                    "Proxy mode requires a valid HTTPS proxy endpoint in Model & API Setup."
            }
            emit(OrchestratorEvent.Failed(userMessage = message))
            return@flow
        }

        var lastFailure: StreamFailure? = null
        var previousLabel: String? = null

        for ((index, target) in candidates.withIndex()) {
            val isFallback = index > 0
            val targetLabel = labelFor(target)
            if (isFallback && previousLabel != null && lastFailure != null) {
                emit(
                    OrchestratorEvent.SwitchedFallback(
                        fromLabel = previousLabel,
                        toLabel = targetLabel,
                        reason = lastFailure.userMessage,
                    ),
                )
            }
            emit(
                OrchestratorEvent.AttemptStarted(
                    providerId = target.providerId,
                    providerLabel = targetLabel,
                    modelId = target.modelId,
                    isFallback = isFallback,
                ),
            )

            var attemptFailed: StreamFailure? = null
            var attemptSucceeded = false

            try {
                streamingClient.streamCompletion(
                    target = target,
                    messages = messages,
                    preferences = preferences,
                    maxContextMessages = maxContextMessages,
                    turnContext = turnContext,
                ).collect { event ->
                    when (event) {
                        is StreamEvent.Started -> Unit
                        is StreamEvent.ThinkingActivity ->
                            emit(OrchestratorEvent.ThinkingActivity(event.stage))
                        is StreamEvent.TextDelta ->
                            emit(OrchestratorEvent.TextDelta(event.chunk))
                        is StreamEvent.ToolCallsRequested -> {
                            attemptSucceeded = true
                            emit(
                                OrchestratorEvent.ToolCallsRequested(
                                    providerId = target.providerId,
                                    providerLabel = targetLabel,
                                    modelId = target.modelId,
                                    usedFallback = isFallback,
                                    calls = event.calls,
                                    assistantText = event.assistantText,
                                ),
                            )
                        }
                        is StreamEvent.Completed -> {
                            attemptSucceeded = true
                            emit(
                                OrchestratorEvent.Completed(
                                    providerId = target.providerId,
                                    providerLabel = event.providerLabel,
                                    modelId = event.modelId,
                                    usedFallback = isFallback,
                                ),
                            )
                        }
                        is StreamEvent.Failed -> {
                            attemptFailed = event.failure
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            }

            if (attemptSucceeded) {
                return@flow
            }

            val failure = attemptFailed ?: StreamFailure(
                userMessage = "$targetLabel ended unexpectedly.",
                isRetryableForFallback = true,
            )
            lastFailure = failure
            previousLabel = targetLabel

            val hasMoreCandidates = index < candidates.lastIndex
            if (!failure.isRetryableForFallback || failure.didEmitVisibleOutput || !hasMoreCandidates) {
                emit(
                    OrchestratorEvent.Failed(
                        userMessage = failure.userMessage,
                        retryAfterSeconds = failure.retryAfterSeconds,
                        didEmitVisibleOutput = failure.didEmitVisibleOutput,
                    ),
                )
                return@flow
            }
            emit(OrchestratorEvent.ThinkingActivity(ThinkingStage.FALLBACK))
        }
    }

    suspend fun resolveCandidateTargets(preferences: AgentPreferences): List<ResolvedTransportTarget> {
        if (preferences.connectionMode == ConnectionMode.PROXY) {
            val token = when (val res = keyVault.readSecret(SecretSlot.PROXY_CLIENT_TOKEN)) {
                is SecretReadResult.Found -> res.plainText
                else -> null
            }
            return when (val resolved = AgentTransportResolver.resolve(preferences, null, token)) {
                is TransportResolutionResult.Ready -> listOf(resolved.target)
                is TransportResolutionResult.Invalid -> emptyList()
            }
        }

        val orderedProviders = if (preferences.fallbackEnabled) {
            listOf(preferences.selectedProvider) + AiProvider.entries.filter { it != preferences.selectedProvider }
        } else {
            listOf(preferences.selectedProvider)
        }

        val targets = mutableListOf<ResolvedTransportTarget>()
        for (provider in orderedProviders) {
            val secret = when (val res = keyVault.readSecret(provider.secretSlot)) {
                is SecretReadResult.Found -> res.plainText
                else -> null
            }
            val candidatePrefs = preferences.copy(selectedProvider = provider)
            val resolved = AgentTransportResolver.resolve(
                preferences = candidatePrefs,
                apiKey = secret,
                proxyToken = null,
            )
            if (resolved is TransportResolutionResult.Ready) {
                targets.add(resolved.target)
            }
        }
        return targets
    }

    private fun labelFor(target: ResolvedTransportTarget): String =
        when (target) {
            is ResolvedTransportTarget.DirectByok -> "${target.provider.displayName} (${target.modelId})"
            is ResolvedTransportTarget.ProxyRelay -> "${target.platform.label} (${target.modelId})"
        }
}
