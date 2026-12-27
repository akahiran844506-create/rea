package com.rea.agent.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SearchProvider
import com.rea.agent.model.ThinkingDepth
import com.rea.performance.LowRamPreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import okio.Path.Companion.toPath

object AgentDataStoreFactory {
    fun createPreferencesStore(
        context: Context,
        fileName: String,
    ): DataStore<Preferences> {
        val targetFile = context.filesDir.resolve("datastore/$fileName")
        targetFile.parentFile?.mkdirs()
        return PreferenceDataStoreFactory.createWithPath(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { targetFile.absolutePath.toPath() },
        )
    }
}

class AgentPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<AgentPreferences> = dataStore.data.map { prefs ->
        val mode = ConnectionMode.entries.firstOrNull {
            it.name == prefs[KEY_CONNECTION_MODE]
        } ?: ConnectionMode.BYOK
        val selectedProvider = AiProvider.fromId(prefs[KEY_SELECTED_PROVIDER])
        val modelMap = buildMap {
            for (provider in AiProvider.entries) {
                val storedModel = prefs[modelKeyFor(provider)]?.trim()
                if (!storedModel.isNullOrEmpty()) {
                    put(provider, storedModel)
                }
            }
        }
        val proxyPlatform = ProxyPlatform.entries.firstOrNull {
            it.name == prefs[KEY_PROXY_PLATFORM]
        } ?: ProxyPlatform.CLOUDFLARE_WORKER
        val searchProvider = SearchProvider.fromId(prefs[KEY_SEARCH_PROVIDER])
        val lowRamPref = LowRamPreference.entries.firstOrNull {
            it.name == prefs[KEY_LOW_RAM_PREFERENCE]
        } ?: LowRamPreference.AUTO

        AgentPreferences(
            connectionMode = mode,
            selectedProvider = selectedProvider,
            selectedModels = modelMap,
            customProviderBaseUrl = prefs[KEY_CUSTOM_PROVIDER_BASE_URL].orEmpty(),
            proxyPlatform = proxyPlatform,
            proxyBaseUrl = prefs[KEY_PROXY_BASE_URL].orEmpty(),
            searchProvider = searchProvider,
            customSearchUrl = prefs[KEY_CUSTOM_SEARCH_URL].orEmpty(),
            thinkingEnabled = prefs[KEY_THINKING_ENABLED] ?: true,
            thinkingDepth = ThinkingDepth.fromName(prefs[KEY_THINKING_DEPTH]),
            fallbackEnabled = prefs[KEY_FALLBACK_ENABLED] ?: true,
            webSearchEnabled = prefs[KEY_WEB_SEARCH_ENABLED] ?: false,
            toolsEnabled = prefs[KEY_TOOLS_ENABLED] ?: true,
            voiceAutoSpeakEnabled = prefs[KEY_VOICE_AUTO_SPEAK_ENABLED] ?: false,
            lowRamPreference = lowRamPref,
            acknowledgedFreeTierPrivacy = prefs[KEY_FREE_TIER_PRIVACY_ACK] ?: false,
        )
    }

    suspend fun setConnectionMode(mode: ConnectionMode) {
        dataStore.edit { it[KEY_CONNECTION_MODE] = mode.name }
    }

    suspend fun setSelectedProvider(provider: AiProvider) {
        dataStore.edit { it[KEY_SELECTED_PROVIDER] = provider.id }
    }

    suspend fun setModelForProvider(provider: AiProvider, modelId: String) {
        val cleaned = modelId.trim()
        dataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(modelKeyFor(provider))
            } else {
                prefs[modelKeyFor(provider)] = cleaned
            }
        }
    }

    suspend fun setCustomProviderBaseUrl(url: String) {
        dataStore.edit { it[KEY_CUSTOM_PROVIDER_BASE_URL] = url.trim() }
    }

    suspend fun setProxyPlatform(platform: ProxyPlatform) {
        dataStore.edit { it[KEY_PROXY_PLATFORM] = platform.name }
    }

    suspend fun setProxyBaseUrl(url: String) {
        dataStore.edit { it[KEY_PROXY_BASE_URL] = url.trim() }
    }

    suspend fun setSearchProvider(provider: SearchProvider) {
        dataStore.edit { it[KEY_SEARCH_PROVIDER] = provider.id }
    }

    suspend fun setCustomSearchUrl(url: String) {
        dataStore.edit { it[KEY_CUSTOM_SEARCH_URL] = url.trim() }
    }

    suspend fun setThinkingEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_THINKING_ENABLED] = enabled }
    }

    suspend fun setThinkingDepth(depth: ThinkingDepth) {
        dataStore.edit { it[KEY_THINKING_DEPTH] = depth.name }
    }

    suspend fun setFallbackEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_FALLBACK_ENABLED] = enabled }
    }

    suspend fun setWebSearchEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_WEB_SEARCH_ENABLED] = enabled }
    }

    suspend fun setToolsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_TOOLS_ENABLED] = enabled }
    }

    suspend fun setVoiceAutoSpeakEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_VOICE_AUTO_SPEAK_ENABLED] = enabled }
    }

    suspend fun setLowRamPreference(preference: LowRamPreference) {
        dataStore.edit { it[KEY_LOW_RAM_PREFERENCE] = preference.name }
    }

    suspend fun setAcknowledgedFreeTierPrivacy(accepted: Boolean) {
        dataStore.edit { it[KEY_FREE_TIER_PRIVACY_ACK] = accepted }
    }

    suspend fun resetDefaults() {
        dataStore.edit { it.clear() }
    }

    private fun modelKeyFor(provider: AiProvider) = stringPreferencesKey("model_${provider.id}")

    companion object {
        private val KEY_CONNECTION_MODE = stringPreferencesKey("connection_mode")
        private val KEY_SELECTED_PROVIDER = stringPreferencesKey("selected_provider")
        private val KEY_CUSTOM_PROVIDER_BASE_URL = stringPreferencesKey("custom_provider_base_url")
        private val KEY_PROXY_PLATFORM = stringPreferencesKey("proxy_platform")
        private val KEY_PROXY_BASE_URL = stringPreferencesKey("proxy_base_url")
        private val KEY_SEARCH_PROVIDER = stringPreferencesKey("search_provider")
        private val KEY_CUSTOM_SEARCH_URL = stringPreferencesKey("custom_search_url")
        private val KEY_THINKING_ENABLED = booleanPreferencesKey("thinking_enabled")
        private val KEY_THINKING_DEPTH = stringPreferencesKey("thinking_depth")
        private val KEY_FALLBACK_ENABLED = booleanPreferencesKey("fallback_enabled")
        private val KEY_WEB_SEARCH_ENABLED = booleanPreferencesKey("web_search_enabled")
        private val KEY_TOOLS_ENABLED = booleanPreferencesKey("tools_enabled")
        private val KEY_VOICE_AUTO_SPEAK_ENABLED = booleanPreferencesKey("voice_auto_speak_enabled")
        private val KEY_LOW_RAM_PREFERENCE = stringPreferencesKey("low_ram_preference")
        private val KEY_FREE_TIER_PRIVACY_ACK = booleanPreferencesKey("free_tier_privacy_ack")
    }
}
