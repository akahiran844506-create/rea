package com.rea.agent.search

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.SearchProvider
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.SecretSlot
import com.rea.agent.network.EndpointValidation
import com.rea.agent.network.UrlSecurityValidator
import com.rea.agent.security.SecretMasker
import com.rea.agent.security.SecretReadResult
import com.rea.agent.security.SecureApiKeyVault
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed interface WebSearchOutcome {
    data class Success(
        val providerLabel: String,
        val citations: List<SearchSourceCitation>,
        val promptContextBlock: String,
    ) : WebSearchOutcome

    data class Failed(
        val providerLabel: String,
        val reason: String,
    ) : WebSearchOutcome
}

interface WebSearchGateway {
    suspend fun search(
        query: String,
        preferences: AgentPreferences,
        maxResults: Int = 4,
        maxContextChars: Int = 2_400,
    ): WebSearchOutcome
}

object SearchResultFormatter {
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun stripHtmlAndDecode(raw: String): String {
        val noTags = HTML_TAG_REGEX.replace(raw, " ")
        val decoded = noTags
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        return WHITESPACE_REGEX.replace(decoded, " ").trim()
    }

    fun deduplicateHttpsCitations(
        items: List<SearchSourceCitation>,
        limit: Int,
    ): List<SearchSourceCitation> {
        val seen = linkedSetOf<String>()
        val result = mutableListOf<SearchSourceCitation>()
        for (item in items) {
            if (result.size >= limit) break
            val urlCheck = UrlSecurityValidator.validateHttpsEndpoint(item.url)
            if (urlCheck !is EndpointValidation.Valid) continue
            val normalizedUrl = urlCheck.normalizedBaseUrl
            if (seen.add(normalizedUrl)) {
                result.add(
                    item.copy(
                        title = item.title.trim().ifEmpty { normalizedUrl }.take(120),
                        url = normalizedUrl,
                        snippet = stripHtmlAndDecode(item.snippet).take(320),
                    ),
                )
            }
        }
        return result
    }

    fun buildPromptContext(
        query: String,
        providerLabel: String,
        citations: List<SearchSourceCitation>,
        maxChars: Int = 2_400,
    ): String {
        if (citations.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("Live web search results via ").append(providerLabel)
            .append(" for query \"").append(query.take(120)).append("\":\n")
        citations.forEachIndexed { idx, citation ->
            val entry = "[S${idx + 1}] ${citation.title} (${citation.url})\n${citation.snippet}\n\n"
            if (sb.length + entry.length <= maxChars) {
                sb.append(entry)
            }
        }
        sb.append("Cite sources inline as [S1], [S2] when using these facts, and mention uncertainty if results conflict or lack detail.")
        return sb.toString().trim().take(maxChars)
    }
}

class HttpWebSearchClient(
    private val httpClient: OkHttpClient,
    private val keyVault: SecureApiKeyVault,
) : WebSearchGateway {

    override suspend fun search(
        query: String,
        preferences: AgentPreferences,
        maxResults: Int,
        maxContextChars: Int,
    ): WebSearchOutcome {
        val cleanedQuery = query.trim()
        val provider = preferences.searchProvider
        if (cleanedQuery.isEmpty()) {
            return WebSearchOutcome.Failed(provider.displayName, "Search query cannot be empty.")
        }

        return withContext(Dispatchers.IO) {
            when (provider) {
                SearchProvider.WIKIPEDIA -> searchWikipedia(cleanedQuery, maxResults, maxContextChars)
                SearchProvider.JINA_READER -> searchJina(cleanedQuery, maxResults, maxContextChars)
                SearchProvider.TAVILY -> searchTavily(cleanedQuery, maxResults, maxContextChars)
                SearchProvider.SEARXNG -> searchSearxng(
                    cleanedQuery,
                    preferences.customSearchUrl,
                    maxResults,
                    maxContextChars,
                )
            }
        }
    }

    private fun searchWikipedia(
        query: String,
        maxResults: Int,
        maxContextChars: Int,
    ): WebSearchOutcome {
        val encoded = encodeUrlParam(query)
        val url =
            "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=${maxResults.coerceIn(1, 6)}&format=json&utf8=1"
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()

        return executeSearchRequest("Wikipedia REST", request, null) { body ->
            val root = JsonParser.parseString(body).asJsonObject
            val queryObj = root.getAsJsonObject("query")
            val searchArray = queryObj?.getAsJsonArray("search")
            val citations = mutableListOf<SearchSourceCitation>()
            if (searchArray != null) {
                for (el in searchArray) {
                    if (!el.isJsonObject) continue
                    val item = el.asJsonObject
                    val title = item.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    val snippet = item.get("snippet")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    if (title.isNotBlank()) {
                        val slug = encodeUrlSegment(title.replace(' ', '_'))
                        citations.add(
                            SearchSourceCitation(
                                title = title,
                                url = "https://en.wikipedia.org/wiki/$slug",
                                snippet = snippet,
                                providerName = "Wikipedia",
                            ),
                        )
                    }
                }
            }
            formatSuccess(query, "Wikipedia REST", citations, maxResults, maxContextChars)
        }
    }

    private fun searchJina(
        query: String,
        maxResults: Int,
        maxContextChars: Int,
    ): WebSearchOutcome {
        val targetUrlCheck = UrlSecurityValidator.validateHttpsEndpoint(query)
        val endpoint = if (targetUrlCheck is EndpointValidation.Valid) {
            "https://r.jina.ai/${targetUrlCheck.normalizedBaseUrl}"
        } else {
            "https://s.jina.ai/${encodeUrlSegment(query)}"
        }
        val request = Request.Builder()
            .url(endpoint)
            .get()
            .header("Accept", "application/json")
            .header("X-Retain-Images", "none")
            .header("User-Agent", USER_AGENT)
            .build()

        return executeSearchRequest("Jina Reader", request, null) { body ->
            val citations = mutableListOf<SearchSourceCitation>()
            val trimmed = body.trim()
            if (trimmed.startsWith("{")) {
                val root = JsonParser.parseString(trimmed).asJsonObject
                val dataEl = root.get("data")
                when {
                    dataEl != null && dataEl.isJsonArray -> {
                        for (el in dataEl.asJsonArray) {
                            if (!el.isJsonObject) continue
                            val obj = el.asJsonObject
                            val title = obj.stringOrEmpty("title")
                            val link = obj.stringOrEmpty("url")
                            val snippet = obj.stringOrEmpty("description").ifBlank { obj.stringOrEmpty("content") }
                            citations.add(SearchSourceCitation(title, link, snippet, "Jina Search"))
                        }
                    }
                    dataEl != null && dataEl.isJsonObject -> {
                        val obj = dataEl.asJsonObject
                        val title = obj.stringOrEmpty("title")
                        val link = obj.stringOrEmpty("url")
                            .ifBlank { (targetUrlCheck as? EndpointValidation.Valid)?.normalizedBaseUrl.orEmpty() }
                        val snippet = obj.stringOrEmpty("description").ifBlank { obj.stringOrEmpty("content") }
                        citations.add(SearchSourceCitation(title, link, snippet, "Jina Reader"))
                    }
                }
            } else if (targetUrlCheck is EndpointValidation.Valid && trimmed.isNotEmpty()) {
                citations.add(
                    SearchSourceCitation(
                        title = targetUrlCheck.normalizedBaseUrl.removePrefix("https://"),
                        url = targetUrlCheck.normalizedBaseUrl,
                        snippet = trimmed.take(320),
                        providerName = "Jina Reader",
                    ),
                )
            }
            formatSuccess(query, "Jina Reader", citations, maxResults, maxContextChars)
        }
    }

    private suspend fun searchTavily(
        query: String,
        maxResults: Int,
        maxContextChars: Int,
    ): WebSearchOutcome {
        val secretResult = keyVault.readSecret(SecretSlot.SEARCH_TAVILY)
        val apiKey = when (secretResult) {
            is SecretReadResult.Found -> secretResult.plainText
            SecretReadResult.Missing ->
                return WebSearchOutcome.Failed(
                    "Tavily Search",
                    "Add a free Tavily API key in Model & API Setup, or switch search to keyless Wikipedia / Jina Reader.",
                )
            is SecretReadResult.Corrupted ->
                return WebSearchOutcome.Failed(
                    "Tavily Search",
                    "Stored Tavily key could not be decrypted (${secretResult.reason}).",
                )
        }

        val payload = JsonObject().apply {
            addProperty("api_key", apiKey)
            addProperty("query", query)
            addProperty("search_depth", "basic")
            addProperty("max_results", maxResults.coerceIn(1, 5))
            addProperty("include_answer", false)
        }.toString()

        val request = Request.Builder()
            .url("https://api.tavily.com/search")
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()

        return executeSearchRequest("Tavily Search", request, apiKey) { body ->
            val root = JsonParser.parseString(body).asJsonObject
            val results = root.getAsJsonArray("results")
            val citations = mutableListOf<SearchSourceCitation>()
            if (results != null) {
                for (el in results) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    citations.add(
                        SearchSourceCitation(
                            title = obj.stringOrEmpty("title"),
                            url = obj.stringOrEmpty("url"),
                            snippet = obj.stringOrEmpty("content"),
                            providerName = "Tavily",
                        ),
                    )
                }
            }
            formatSuccess(query, "Tavily Search", citations, maxResults, maxContextChars)
        }
    }

    private fun searchSearxng(
        query: String,
        customUrl: String,
        maxResults: Int,
        maxContextChars: Int,
    ): WebSearchOutcome {
        val urlCheck = UrlSecurityValidator.validateHttpsEndpoint(customUrl)
        if (urlCheck is EndpointValidation.Invalid) {
            return WebSearchOutcome.Failed("SearXNG", "Invalid SearXNG HTTPS URL: ${urlCheck.reason}")
        }
        val baseUrl = (urlCheck as EndpointValidation.Valid).normalizedBaseUrl
        val url = "$baseUrl/search?q=${encodeUrlParam(query)}&format=json"
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()

        return executeSearchRequest("SearXNG", request, null) { body ->
            val root = JsonParser.parseString(body).asJsonObject
            val results = root.getAsJsonArray("results")
            val citations = mutableListOf<SearchSourceCitation>()
            if (results != null) {
                for (el in results) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    citations.add(
                        SearchSourceCitation(
                            title = obj.stringOrEmpty("title"),
                            url = obj.stringOrEmpty("url"),
                            snippet = obj.stringOrEmpty("content").ifBlank { obj.stringOrEmpty("snippet") },
                            providerName = "SearXNG",
                        ),
                    )
                }
            }
            formatSuccess(query, "SearXNG", citations, maxResults, maxContextChars)
        }
    }

    private fun formatSuccess(
        query: String,
        providerLabel: String,
        rawCitations: List<SearchSourceCitation>,
        maxResults: Int,
        maxContextChars: Int,
    ): WebSearchOutcome {
        val cleaned = SearchResultFormatter.deduplicateHttpsCitations(rawCitations, maxResults)
        return WebSearchOutcome.Success(
            providerLabel = providerLabel,
            citations = cleaned,
            promptContextBlock = SearchResultFormatter.buildPromptContext(
                query = query,
                providerLabel = providerLabel,
                citations = cleaned,
                maxChars = maxContextChars,
            ),
        )
    }

    private inline fun executeSearchRequest(
        providerLabel: String,
        request: Request,
        secretToRedact: String?,
        parseBody: (String) -> WebSearchOutcome,
    ): WebSearchOutcome {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val safeSnippet = SecretMasker.redactFromText(rawBody.take(180), secretToRedact)
                    return WebSearchOutcome.Failed(
                        providerLabel,
                        when (response.code) {
                            401, 403 -> "$providerLabel authentication failed (HTTP ${response.code})."
                            429 -> "$providerLabel rate limit reached (HTTP 429)."
                            else -> "$providerLabel returned HTTP ${response.code}: ${safeSnippet.ifBlank { response.message }}"
                        },
                    )
                }
                if (rawBody.isBlank()) {
                    return WebSearchOutcome.Failed(providerLabel, "$providerLabel returned an empty response.")
                }
                parseBody(rawBody)
            }
        } catch (error: IOException) {
            val safe = SecretMasker.redactFromText(error.message ?: "Network error", secretToRedact)
            WebSearchOutcome.Failed(providerLabel, safe)
        } catch (error: Exception) {
            val safe = SecretMasker.redactFromText(error.message ?: "Search parsing error", secretToRedact)
            WebSearchOutcome.Failed(providerLabel, safe)
        }
    }

    private fun JsonObject.stringOrEmpty(field: String): String =
        get(field)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun encodeUrlParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun encodeUrlSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val USER_AGENT = "REA-Android-Agent/1.0 (+https://github.com/akahiran844506-create/rea)"
    }
}
