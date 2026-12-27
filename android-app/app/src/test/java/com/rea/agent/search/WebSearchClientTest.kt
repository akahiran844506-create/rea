package com.rea.agent.search

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.SearchProvider
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.SecretSlot
import com.rea.agent.security.ApiKeyCipher
import com.rea.agent.security.EncryptedPayload
import com.rea.agent.security.SecureApiKeyVault
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

private class SearchTestCipher : ApiKeyCipher {
    override fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload =
        EncryptedPayload("dGVzdGl2", plainText.toByteArray(StandardCharsets.UTF_8).toByteString().base64())

    override fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String =
        String(payload.ciphertextBase64.decodeBase64()!!.toByteArray(), StandardCharsets.UTF_8)
}

class WebSearchClientTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newVault(): SecureApiKeyVault {
        val file = tempFolder.newFile("search_vault.preferences_pb").also { it.delete() }
        val store: DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
        return SecureApiKeyVault(store, SearchTestCipher())
    }

    @Test
    fun wikipediaSearchParsesSnippetsDeduplicatesAndFormatsPromptContext() = runBlocking {
        val vault = newVault()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertTrue(chain.request().url.toString().contains("en.wikipedia.org/w/api.php"))
            assertTrue(chain.request().header("User-Agent").orEmpty().contains("REA-Android-Agent"))
            val json = """
                {
                  "query": {
                    "search": [
                      {"title": "HTTP Live Streaming", "snippet": "<span class=\"searchmatch\">HLS</span> &amp; adaptive bitrate streaming"},
                      {"title": "HTTP Live Streaming", "snippet": "Duplicate title should collapse"},
                      {"title": "MPEG-DASH", "snippet": "Dynamic &quot;Adaptive&quot; Streaming over HTTP"}
                    ]
                  }
                }
            """.trimIndent()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(json.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val outcome = HttpWebSearchClient(client, vault).search(
            query = "HLS streaming",
            preferences = AgentPreferences(searchProvider = SearchProvider.WIKIPEDIA),
            maxResults = 4,
            maxContextChars = 500,
        ) as WebSearchOutcome.Success

        assertEquals(2, outcome.citations.size)
        assertEquals("https://en.wikipedia.org/wiki/HTTP_Live_Streaming", outcome.citations[0].url)
        assertEquals("HLS & adaptive bitrate streaming", outcome.citations[0].snippet)
        assertFalse(outcome.citations[0].snippet.contains("<span"))
        assertTrue(outcome.promptContextBlock.contains("[S1] HTTP Live Streaming"))
        assertTrue(outcome.promptContextBlock.contains("[S2] MPEG-DASH"))
        assertTrue(outcome.promptContextBlock.length <= 500)
    }

    @Test
    fun jinaReaderSupportsBothUrlAndSearchQueries() = runBlocking {
        val vault = newVault()
        val requestedUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            requestedUrls.add(url)
            val body = if (url.startsWith("https://r.jina.ai/")) {
                """{"data":{"title":"Kotlin Coroutines","url":"https://kotlinlang.org/docs/coroutines","content":"Structured concurrency guide"}}"""
            } else {
                """{"data":[{"title":"Groq Free Tier","url":"https://groq.com/pricing","description":"Rate limits"},{"title":"Bad HTTP","url":"http://insecure.example.com","description":"Drop"}]}"""
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val gateway = HttpWebSearchClient(client, vault)
        val urlOutcome = gateway.search(
            query = "https://kotlinlang.org/docs/coroutines",
            preferences = AgentPreferences(searchProvider = SearchProvider.JINA_READER),
        ) as WebSearchOutcome.Success
        assertTrue(requestedUrls[0].startsWith("https://r.jina.ai/https://kotlinlang.org"))
        assertEquals(1, urlOutcome.citations.size)

        val queryOutcome = gateway.search(
            query = "groq free tier",
            preferences = AgentPreferences(searchProvider = SearchProvider.JINA_READER),
        ) as WebSearchOutcome.Success
        assertTrue(requestedUrls[1].startsWith("https://s.jina.ai/"))
        assertEquals(1, queryOutcome.citations.size)
        assertEquals("https://groq.com/pricing", queryOutcome.citations[0].url)
    }

    @Test
    fun tavilyRedactsApiKeyAndSearxngRejectsCleartextHttp() = runBlocking {
        val vault = newVault()
        val gatewayMissing = HttpWebSearchClient(OkHttpClient(), vault)
        val missingRes = gatewayMissing.search(
            query = "android memory",
            preferences = AgentPreferences(searchProvider = SearchProvider.TAVILY),
        )
        assertTrue(missingRes is WebSearchOutcome.Failed)

        val secret = "tvly-secret-never-leak-555"
        vault.saveSecret(SecretSlot.SEARCH_TAVILY, secret)
        val failingTavilyClient = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(400)
                .message("Bad Request")
                .body("Bad token $secret".toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()
        val errRes = HttpWebSearchClient(failingTavilyClient, vault).search(
            query = "android memory",
            preferences = AgentPreferences(searchProvider = SearchProvider.TAVILY),
        ) as WebSearchOutcome.Failed
        assertFalse(errRes.reason.contains(secret))
        assertTrue(errRes.reason.contains("[REDACTED]"))

        val searxBad = gatewayMissing.search(
            query = "test",
            preferences = AgentPreferences(
                searchProvider = SearchProvider.SEARXNG,
                customSearchUrl = "http://my-searx.local",
            ),
        )
        assertTrue(searxBad is WebSearchOutcome.Failed)
    }

    @Test
    fun formatterDeduplicatesNonHttpsAndCapsAtLimit() {
        val cleaned = SearchResultFormatter.deduplicateHttpsCitations(
            items = listOf(
                SearchSourceCitation("A", "http://bad.example.com", "drop", "x"),
                SearchSourceCitation("B", "https://example.com/1/", "keep 1", "x"),
                SearchSourceCitation("B dup", "https://example.com/1", "dup", "x"),
                SearchSourceCitation("C", "https://example.com/2", "keep 2", "x"),
                SearchSourceCitation("D", "https://example.com/3", "drop by limit", "x"),
            ),
            limit = 2,
        )
        assertEquals(2, cleaned.size)
        assertEquals("https://example.com/1", cleaned[0].url)
        assertEquals("https://example.com/2", cleaned[1].url)
    }
}
