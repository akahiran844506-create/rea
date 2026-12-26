package com.rea.agent.network

import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SecretSlot
import com.rea.agent.security.SecretMasker
import com.rea.agent.security.SecretReadResult
import com.rea.agent.security.SecureApiKeyVault
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface EndpointValidation {
    data class Valid(val normalizedBaseUrl: String) : EndpointValidation
    data class Invalid(val reason: String) : EndpointValidation
}

object UrlSecurityValidator {
    fun validateHttpsEndpoint(rawUrl: String): EndpointValidation {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return EndpointValidation.Invalid("Endpoint URL cannot be empty.")
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return EndpointValidation.Invalid("Invalid URL format.")
        if (!parsed.isHttps) {
            return EndpointValidation.Invalid("Only HTTPS endpoints are allowed.")
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return EndpointValidation.Invalid("Embedded URL credentials are not allowed.")
        }
        if (parsed.host.isBlank()) {
            return EndpointValidation.Invalid("URL host must not be empty.")
        }
        return EndpointValidation.Valid(trimmed)
    }
}

sealed interface ResolvedTransportTarget {
    val chatEndpointUrl: String
    val healthCheckUrl: String
    val headers: Map<String, String>
    val providerId: String
    val modelId: String

    data class DirectByok(
        val provider: AiProvider,
        override val modelId: String,
        override val chatEndpointUrl: String,
        override val healthCheckUrl: String,
        override val headers: Map<String, String>,
    ) : ResolvedTransportTarget {
        override val providerId: String = provider.id
    }

    data class ProxyRelay(
        val platform: ProxyPlatform,
        override val providerId: String,
        override val modelId: String,
        override val chatEndpointUrl: String,
        override val healthCheckUrl: String,
        override val headers: Map<String, String>,
    ) : ResolvedTransportTarget
}

sealed interface TransportResolutionResult {
    data class Ready(val target: ResolvedTransportTarget) : TransportResolutionResult
    data class Invalid(val message: String) : TransportResolutionResult
}

object AgentTransportResolver {
    fun resolve(
        preferences: AgentPreferences,
        apiKey: String?,
        proxyToken: String?,
    ): TransportResolutionResult {
        val modelId = preferences.effectiveModelId()
        return when (preferences.connectionMode) {
            ConnectionMode.BYOK -> resolveByok(preferences, modelId, apiKey)
            ConnectionMode.PROXY -> resolveProxy(preferences, modelId, proxyToken)
        }
    }

    private fun resolveByok(
        preferences: AgentPreferences,
        modelId: String,
        apiKey: String?,
    ): TransportResolutionResult {
        val provider = preferences.selectedProvider
        val rawBaseUrl = preferences.effectiveByokBaseUrl(provider)
        val urlCheck = UrlSecurityValidator.validateHttpsEndpoint(rawBaseUrl)
        if (urlCheck is EndpointValidation.Invalid) {
            return TransportResolutionResult.Invalid(urlCheck.reason)
        }
        val baseUrl = (urlCheck as EndpointValidation.Valid).normalizedBaseUrl
        val trimmedKey = apiKey?.trim().orEmpty()
        if (provider.requiresApiKeyInByok && trimmedKey.isEmpty()) {
            return TransportResolutionResult.Invalid(
                "Add your ${provider.displayName} API key first.",
            )
        }

        val headers = mutableMapOf("Accept" to "application/json")
        val chatUrl: String
        val healthUrl: String
        if (provider == AiProvider.GEMINI) {
            headers["x-goog-api-key"] = trimmedKey
            chatUrl = "$baseUrl/v1beta/models/$modelId:streamGenerateContent?alt=sse"
            healthUrl = "$baseUrl/v1beta/models?pageSize=3"
        } else {
            if (trimmedKey.isNotEmpty()) {
                headers["Authorization"] = "Bearer $trimmedKey"
            }
            if (provider == AiProvider.OPENROUTER) {
                headers["HTTP-Referer"] = "https://github.com/akahiran844506-create/rea"
                headers["X-Title"] = "REA Android Agent"
            }
            chatUrl = "$baseUrl/chat/completions"
            healthUrl = "$baseUrl/models"
        }

        return TransportResolutionResult.Ready(
            ResolvedTransportTarget.DirectByok(
                provider = provider,
                modelId = modelId,
                chatEndpointUrl = chatUrl,
                healthCheckUrl = healthUrl,
                headers = headers,
            ),
        )
    }

    private fun resolveProxy(
        preferences: AgentPreferences,
        modelId: String,
        proxyToken: String?,
    ): TransportResolutionResult {
        val urlCheck = UrlSecurityValidator.validateHttpsEndpoint(preferences.proxyBaseUrl)
        if (urlCheck is EndpointValidation.Invalid) {
            return TransportResolutionResult.Invalid(urlCheck.reason)
        }
        val baseUrl = (urlCheck as EndpointValidation.Valid).normalizedBaseUrl
        val headers = mutableMapOf(
            "Accept" to "application/json",
            "X-REA-Provider" to preferences.selectedProvider.id,
            "X-REA-Model" to modelId,
            "X-REA-Proxy-Platform" to preferences.proxyPlatform.name,
        )
        val token = proxyToken?.trim().orEmpty()
        if (token.isNotEmpty()) {
            headers["Authorization"] = "Bearer $token"
        }
        return TransportResolutionResult.Ready(
            ResolvedTransportTarget.ProxyRelay(
                platform = preferences.proxyPlatform,
                providerId = preferences.selectedProvider.id,
                modelId = modelId,
                chatEndpointUrl = "$baseUrl/v1/chat",
                healthCheckUrl = "$baseUrl/health",
                headers = headers,
            ),
        )
    }
}

sealed interface ConnectionCheckResult {
    data class Success(
        val latencyMs: Long,
        val endpointLabel: String,
        val detail: String,
    ) : ConnectionCheckResult

    data class InvalidConfiguration(val message: String) : ConnectionCheckResult
    data class Unauthorized(val httpCode: Int, val detail: String) : ConnectionCheckResult
    data class RateLimited(val retryAfterSeconds: Int?, val detail: String) : ConnectionCheckResult
    data class HttpFailure(val httpCode: Int, val detail: String) : ConnectionCheckResult
    data class NetworkFailure(val detail: String) : ConnectionCheckResult
}

class ConnectionVerifier(
    private val httpClient: OkHttpClient,
    private val keyVault: SecureApiKeyVault,
) {
    suspend fun verify(preferences: AgentPreferences): ConnectionCheckResult {
        val slotToRead = when (preferences.connectionMode) {
            ConnectionMode.BYOK -> preferences.selectedProvider.secretSlot
            ConnectionMode.PROXY -> SecretSlot.PROXY_CLIENT_TOKEN
        }
        var secretValue: String? = null
        when (val readResult = keyVault.readSecret(slotToRead)) {
            is SecretReadResult.Found -> secretValue = readResult.plainText
            SecretReadResult.Missing -> Unit
            is SecretReadResult.Corrupted -> {
                return ConnectionCheckResult.InvalidConfiguration(
                    "Stored ${slotToRead.displayName} could not be decrypted (${readResult.reason}). Please re-save it.",
                )
            }
        }

        val apiKey = if (preferences.connectionMode == ConnectionMode.BYOK) secretValue else null
        val proxyToken = if (preferences.connectionMode == ConnectionMode.PROXY) secretValue else null
        val resolution = AgentTransportResolver.resolve(
            preferences = preferences,
            apiKey = apiKey,
            proxyToken = proxyToken,
        )
        if (resolution is TransportResolutionResult.Invalid) {
            return ConnectionCheckResult.InvalidConfiguration(resolution.message)
        }
        val target = (resolution as TransportResolutionResult.Ready).target
        val requestBuilder = Request.Builder().url(target.healthCheckUrl).get()
        for ((name, value) in target.headers) {
            requestBuilder.addHeader(name, value)
        }

        val endpointLabel = when (target) {
            is ResolvedTransportTarget.DirectByok ->
                "${target.provider.displayName} (${target.modelId})"
            is ResolvedTransportTarget.ProxyRelay ->
                "${target.platform.label} (${target.modelId})"
        }

        return withContext(Dispatchers.IO) {
            val startedNs = System.nanoTime()
            try {
                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
                    val retryAfter = response.header("Retry-After")?.toIntOrNull()
                    val bodySnippet = response.body?.string().orEmpty()
                        .replace('\n', ' ')
                        .take(180)
                        .let { SecretMasker.redactFromText(it, secretValue) }

                    when {
                        response.isSuccessful -> ConnectionCheckResult.Success(
                            latencyMs = elapsedMs,
                            endpointLabel = endpointLabel,
                            detail = "Verified HTTP ${response.code} in ${elapsedMs}ms",
                        )
                        response.code == 401 || response.code == 403 -> ConnectionCheckResult.Unauthorized(
                            httpCode = response.code,
                            detail = bodySnippet.ifBlank { "Authentication rejected (HTTP ${response.code})" },
                        )
                        response.code == 429 -> ConnectionCheckResult.RateLimited(
                            retryAfterSeconds = retryAfter,
                            detail = bodySnippet.ifBlank { "Free tier rate limit reached (HTTP 429)" },
                        )
                        else -> ConnectionCheckResult.HttpFailure(
                            httpCode = response.code,
                            detail = bodySnippet.ifBlank { "HTTP ${response.code}" },
                        )
                    }
                }
            } catch (error: IOException) {
                val safeMessage = SecretMasker.redactFromText(
                    error.message ?: "Network error",
                    secretValue,
                )
                ConnectionCheckResult.NetworkFailure(safeMessage)
            }
        }
    }
}
