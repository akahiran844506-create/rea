package com.rea.agent.model

import com.rea.performance.LowRamPreference

enum class ConnectionMode(
    val label: String,
    val subtitle: String,
) {
    BYOK(
        label = "Direct BYOK",
        subtitle = "Default free-first mode. Your API keys stay encrypted in Android Keystore.",
    ),
    PROXY(
        label = "Proxy Backend",
        subtitle = "Phase 5 ready. Route requests over HTTPS via Cloudflare Workers or Cloud Run.",
    ),
}

enum class ProxyPlatform(
    val label: String,
    val exampleUrl: String,
    val freeTierSummary: String,
) {
    CLOUDFLARE_WORKER(
        label = "Cloudflare Worker",
        exampleUrl = "https://rea-agent-proxy.your-subdomain.workers.dev",
        freeTierSummary = "100,000 requests/day free tier with SSE streaming",
    ),
    CLOUD_RUN(
        label = "Google Cloud Run",
        exampleUrl = "https://rea-agent-proxy-uc.a.run.app",
        freeTierSummary = "2M invocations/month always-free tier",
    ),
    CUSTOM(
        label = "Custom HTTPS",
        exampleUrl = "https://api.yourdomain.example",
        freeTierSummary = "Self-hosted TLS gateway",
    ),
}

enum class SecretSlot(
    val storageKey: String,
    val displayName: String,
) {
    LLM_GEMINI("gemini_api_key", "Google AI Studio Key"),
    LLM_GROQ("groq_api_key", "Groq Cloud Key"),
    LLM_OPENROUTER("openrouter_api_key", "OpenRouter Key"),
    LLM_CUSTOM("custom_llm_api_key", "Custom OpenAI Key"),
    SEARCH_TAVILY("tavily_api_key", "Tavily Search Key"),
    PROXY_CLIENT_TOKEN("proxy_client_token", "Proxy Client Token"),
}

enum class AiProvider(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val keySignupUrl: String,
    val secretSlot: SecretSlot,
    val freeTierSummary: String,
    val privacyNotice: String,
    val requiresApiKeyInByok: Boolean,
    val supportsCustomBaseUrl: Boolean,
    val defaultModelId: String,
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        keySignupUrl = "https://aistudio.google.com/apikey",
        secretSlot = SecretSlot.LLM_GEMINI,
        freeTierSummary = "Free tier (~5-15 RPM), 1M context, native text/image/PDF/audio & tools",
        privacyNotice = "Google AI Studio Free Tier prompts may be used by Google to improve products.",
        requiresApiKeyInByok = true,
        supportsCustomBaseUrl = false,
        defaultModelId = "gemini-3.8-flash",
    ),
    GROQ(
        id = "groq",
        displayName = "Groq Cloud",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        keySignupUrl = "https://console.groq.com/keys",
        secretSlot = SecretSlot.LLM_GROQ,
        freeTierSummary = "Free tier: 10 RPM / 100 RPD per org, ultra-fast inference & Whisper",
        privacyNotice = "Free tier requests are subject to Groq retention and Acceptable Use policies.",
        requiresApiKeyInByok = true,
        supportsCustomBaseUrl = false,
        defaultModelId = "llama-3.3-70b-versatile",
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter (:free)",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        keySignupUrl = "https://openrouter.ai/keys",
        secretSlot = SecretSlot.LLM_OPENROUTER,
        freeTierSummary = "Free :free models: 20 RPM / 50 RPD (1,000 RPD if account bought \$10 credits)",
        privacyNotice = "Upstream free model hosts may log prompts; check provider routing settings.",
        requiresApiKeyInByok = true,
        supportsCustomBaseUrl = false,
        defaultModelId = "openrouter/free",
    ),
    OPENAI_COMPATIBLE(
        id = "custom",
        displayName = "Custom OpenAI API",
        defaultBaseUrl = "",
        keySignupUrl = "",
        secretSlot = SecretSlot.LLM_CUSTOM,
        freeTierSummary = "Bring any HTTPS OpenAI-compatible gateway or free developer endpoint",
        privacyNotice = "Privacy depends on your configured HTTPS endpoint.",
        requiresApiKeyInByok = false,
        supportsCustomBaseUrl = true,
        defaultModelId = "llama-3.3-70b",
    );

    companion object {
        fun fromId(id: String?): AiProvider =
            entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

enum class SearchProvider(
    val id: String,
    val displayName: String,
    val freeTierSummary: String,
    val requiresKey: Boolean,
    val requiresCustomUrl: Boolean,
) {
    WIKIPEDIA(
        id = "wikipedia",
        displayName = "Wikipedia REST",
        freeTierSummary = "Keyless & free unlimited factual lookup",
        requiresKey = false,
        requiresCustomUrl = false,
    ),
    JINA_READER(
        id = "jina_reader",
        displayName = "Jina Reader",
        freeTierSummary = "Keyless 20 RPM URL-to-Markdown extractor",
        requiresKey = false,
        requiresCustomUrl = false,
    ),
    TAVILY(
        id = "tavily",
        displayName = "Tavily Search",
        freeTierSummary = "1,000 free API credits/month, no credit card",
        requiresKey = true,
        requiresCustomUrl = false,
    ),
    SEARXNG(
        id = "searxng",
        displayName = "Self-Hosted SearXNG",
        freeTierSummary = "Private metasearch via your HTTPS instance",
        requiresKey = false,
        requiresCustomUrl = true,
    );

    companion object {
        fun fromId(id: String?): SearchProvider =
            entries.firstOrNull { it.id == id } ?: WIKIPEDIA
    }
}

data class ModelPreset(
    val id: String,
    val displayName: String,
    val provider: AiProvider,
    val contextLabel: String,
    val supportsVision: Boolean,
    val supportsTools: Boolean,
    val supportsThinking: Boolean,
    val badge: String,
)

object FreeModelCatalog {
    val presets: List<ModelPreset> = listOf(
        ModelPreset(
            id = "gemini-3.8-flash",
            displayName = "Gemini 3.8 Flash",
            provider = AiProvider.GEMINI,
            contextLabel = "1M ctx",
            supportsVision = true,
            supportsTools = true,
            supportsThinking = true,
            badge = "Recommended Free",
        ),
        ModelPreset(
            id = "gemini-4-hydrogen",
            displayName = "Gemini 4 Hydrogen",
            provider = AiProvider.GEMINI,
            contextLabel = "1M ctx",
            supportsVision = true,
            supportsTools = true,
            supportsThinking = true,
            badge = "Latest Reasoning",
        ),
        ModelPreset(
            id = "gemini-3.5-flash-lite",
            displayName = "Gemini 3.5 Flash-Lite",
            provider = AiProvider.GEMINI,
            contextLabel = "1M ctx",
            supportsVision = true,
            supportsTools = true,
            supportsThinking = true,
            badge = "Fastest Lite",
        ),
        ModelPreset(
            id = "llama-3.3-70b-versatile",
            displayName = "Llama 3.3 70B Versatile",
            provider = AiProvider.GROQ,
            contextLabel = "128k ctx",
            supportsVision = false,
            supportsTools = true,
            supportsThinking = false,
            badge = "Fast Free",
        ),
        ModelPreset(
            id = "meta-llama/llama-4-scout-17b-16e-instruct",
            displayName = "Llama 4 Scout 17B",
            provider = AiProvider.GROQ,
            contextLabel = "128k ctx",
            supportsVision = true,
            supportsTools = true,
            supportsThinking = false,
            badge = "Vision Free",
        ),
        ModelPreset(
            id = "llama-3.1-8b-instant",
            displayName = "Llama 3.1 8B Instant",
            provider = AiProvider.GROQ,
            contextLabel = "128k ctx",
            supportsVision = false,
            supportsTools = true,
            supportsThinking = false,
            badge = "Low Latency",
        ),
        ModelPreset(
            id = "openrouter/free",
            displayName = "OpenRouter Free Auto-Router",
            provider = AiProvider.OPENROUTER,
            contextLabel = "up to 200k",
            supportsVision = true,
            supportsTools = true,
            supportsThinking = false,
            badge = "Zero-Cost Router",
        ),
        ModelPreset(
            id = "meta-llama/llama-3.3-70b-instruct:free",
            displayName = "Llama 3.3 70B (:free)",
            provider = AiProvider.OPENROUTER,
            contextLabel = "128k ctx",
            supportsVision = false,
            supportsTools = true,
            supportsThinking = false,
            badge = "Free Tier",
        ),
        ModelPreset(
            id = "google/gemma-3-27b-it:free",
            displayName = "Gemma 3 27B IT (:free)",
            provider = AiProvider.OPENROUTER,
            contextLabel = "96k ctx",
            supportsVision = true,
            supportsTools = false,
            supportsThinking = false,
            badge = "Open Multimodal",
        ),
    )

    fun presetsFor(provider: AiProvider): List<ModelPreset> =
        presets.filter { it.provider == provider }

    fun findPreset(provider: AiProvider, modelId: String): ModelPreset? =
        presets.firstOrNull { it.provider == provider && it.id == modelId }
}

enum class ThinkingDepth(
    val label: String,
    val geminiThinkingLevel: String,
) {
    FAST("Fast", "low"),
    BALANCED("Balanced", "medium");

    companion object {
        fun fromName(value: String?): ThinkingDepth =
            entries.firstOrNull { it.name == value } ?: BALANCED
    }
}

data class StoredSecretSummary(
    val slot: SecretSlot,
    val maskedHint: String,
    val updatedAtEpochMs: Long,
    val isCorrupted: Boolean = false,
)

data class AgentPreferences(
    val connectionMode: ConnectionMode = ConnectionMode.BYOK,
    val selectedProvider: AiProvider = AiProvider.GEMINI,
    val selectedModels: Map<AiProvider, String> = emptyMap(),
    val customProviderBaseUrl: String = "",
    val proxyPlatform: ProxyPlatform = ProxyPlatform.CLOUDFLARE_WORKER,
    val proxyBaseUrl: String = "",
    val searchProvider: SearchProvider = SearchProvider.WIKIPEDIA,
    val customSearchUrl: String = "",
    val thinkingEnabled: Boolean = true,
    val thinkingDepth: ThinkingDepth = ThinkingDepth.BALANCED,
    val fallbackEnabled: Boolean = true,
    val webSearchEnabled: Boolean = false,
    val toolsEnabled: Boolean = true,
    val voiceAutoSpeakEnabled: Boolean = false,
    val lowRamPreference: LowRamPreference = LowRamPreference.AUTO,
    val acknowledgedFreeTierPrivacy: Boolean = false,
) {
    fun effectiveModelId(provider: AiProvider = selectedProvider): String =
        selectedModels[provider]?.trim()?.ifEmpty { null } ?: provider.defaultModelId

    fun effectiveByokBaseUrl(provider: AiProvider = selectedProvider): String =
        if (provider.supportsCustomBaseUrl) {
            customProviderBaseUrl.trim().trimEnd('/')
        } else {
            provider.defaultBaseUrl.trimEnd('/')
        }
}
