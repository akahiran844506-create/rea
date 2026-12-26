package com.rea.agent.network

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SecretSlot
import com.rea.agent.security.ApiKeyCipher
import com.rea.agent.security.EncryptedPayload
import com.rea.agent.security.SecureApiKeyVault
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class IdentityTestCipher : ApiKeyCipher {
    override fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload {
        val encoded = plainText.toByteArray(StandardCharsets.UTF_8).toByteString().base64()
        return EncryptedPayload(ivBase64 = "dGVzdGl2", ciphertextBase64 = encoded)
    }

    override fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String =
        String(payload.ciphertextBase64.decodeBase64()!!.toByteArray(), StandardCharsets.UTF_8)
}

class BackendTransportTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newVault(): SecureApiKeyVault {
        val file = tempFolder.newFile("transport_vault.preferences_pb").also { it.delete() }
        val store: DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
        return SecureApiKeyVault(store, IdentityTestCipher())
    }

    @Test
    fun validatorRejectsCleartextHttpAndEmbeddedCredentials() {
        assertTrue(UrlSecurityValidator.validateHttpsEndpoint("http://worker.example.com") is EndpointValidation.Invalid)
        assertTrue(UrlSecurityValidator.validateHttpsEndpoint("https://user:pass@example.com") is EndpointValidation.Invalid)
        assertTrue(UrlSecurityValidator.validateHttpsEndpoint("") is EndpointValidation.Invalid)

        val valid = UrlSecurityValidator.validateHttpsEndpoint("https://rea.example.workers.dev/")
        assertEquals(EndpointValidation.Valid("https://rea.example.workers.dev"), valid)
    }

    @Test
    fun geminiByokUsesHeaderAuthInsteadOfQueryKey() {
        val resolution = AgentTransportResolver.resolve(
            preferences = AgentPreferences(
                connectionMode = ConnectionMode.BYOK,
                selectedProvider = AiProvider.GEMINI,
            ),
            apiKey = "AIzaTest1234",
            proxyToken = null,
        )
        assertTrue(resolution is TransportResolutionResult.Ready)
        val target = (resolution as TransportResolutionResult.Ready).target
        assertFalse(target.chatEndpointUrl.contains("AIzaTest1234"))
        assertEquals("AIzaTest1234", target.headers["x-goog-api-key"])
        assertTrue(target.chatEndpointUrl.contains("gemini-3.8-flash:streamGenerateContent"))
    }

    @Test
    fun proxyModeRoutesToWorkerWithoutSendingUpstreamLlmKey() {
        val resolution = AgentTransportResolver.resolve(
            preferences = AgentPreferences(
                connectionMode = ConnectionMode.PROXY,
                selectedProvider = AiProvider.GROQ,
                proxyPlatform = ProxyPlatform.CLOUDFLARE_WORKER,
                proxyBaseUrl = "https://rea-proxy.demo.workers.dev/",
            ),
            apiKey = "gsk_should_never_be_forwarded",
            proxyToken = "client-token-xyz",
        )
        val target = (resolution as TransportResolutionResult.Ready).target
        assertEquals("https://rea-proxy.demo.workers.dev/v1/chat", target.chatEndpointUrl)
        assertEquals("https://rea-proxy.demo.workers.dev/health", target.healthCheckUrl)
        assertEquals("Bearer client-token-xyz", target.headers["Authorization"])
        assertEquals("groq", target.headers["X-REA-Provider"])
        assertFalse(target.headers.values.any { it.contains("gsk_should_never_be_forwarded") })
    }

    @Test
    fun connectionVerifierReportsMissingKeyWithoutNetworkCall() = runBlocking {
        var called = false
        val client = OkHttpClient.Builder().addInterceptor {
            called = true
            error("Should not hit network")
        }.build()
        val verifier = ConnectionVerifier(client, newVault())
        val result = verifier.verify(AgentPreferences())

        assertFalse(called)
        assertTrue(result is ConnectionCheckResult.InvalidConfiguration)
    }

    @Test
    fun connectionVerifierHandlesSuccessRateLimitAndSecretRedaction() = runBlocking {
        val vault = newVault()
        val secret = "gsk_secret_never_leak_999"
        vault.saveSecret(SecretSlot.LLM_GROQ, secret)
        val prefs = AgentPreferences(selectedProvider = AiProvider.GROQ)

        val okClient = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"data":[]}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val okResult = ConnectionVerifier(okClient, vault).verify(prefs)
        assertTrue(okResult is ConnectionCheckResult.Success)

        val rateLimitedClient = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .header("Retry-After", "30")
                .message("Too Many Requests")
                .body("""{"error":"rate limit for $secret"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val rateResult = ConnectionVerifier(rateLimitedClient, vault).verify(prefs)
        assertTrue(rateResult is ConnectionCheckResult.RateLimited)
        val limited = rateResult as ConnectionCheckResult.RateLimited
        assertEquals(30, limited.retryAfterSeconds)
        assertFalse(limited.detail.contains(secret))

        val errorClient = OkHttpClient.Builder().addInterceptor {
            throw IOException("Failed connecting with $secret")
        }.build()
        val errResult = ConnectionVerifier(errorClient, vault).verify(prefs) as ConnectionCheckResult.NetworkFailure
        assertFalse(errResult.detail.contains(secret))
        assertTrue(errResult.detail.contains("[REDACTED]"))
    }
}
