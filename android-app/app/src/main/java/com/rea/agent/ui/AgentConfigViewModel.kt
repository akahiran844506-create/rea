package com.rea.agent.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rea.agent.data.AgentPreferencesRepository
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SearchProvider
import com.rea.agent.model.SecretSlot
import com.rea.agent.model.StoredSecretSummary
import com.rea.agent.network.ConnectionCheckResult
import com.rea.agent.network.ConnectionVerifier
import com.rea.agent.security.SecureApiKeyVault
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.LowRamPreference
import com.rea.performance.MemoryBudget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AgentConfigUiState(
    val preferences: AgentPreferences = AgentPreferences(),
    val secretSummaries: Map<SecretSlot, StoredSecretSummary> = emptyMap(),
    val memoryBudget: MemoryBudget = DeviceMemoryProfileResolver.resolve(0L, false),
    val isCheckingConnection: Boolean = false,
    val lastConnectionResult: ConnectionCheckResult? = null,
    val statusBanner: String? = null,
) {
    val activeSecretSlot: SecretSlot
        get() = when (preferences.connectionMode) {
            ConnectionMode.BYOK -> preferences.selectedProvider.secretSlot
            ConnectionMode.PROXY -> SecretSlot.PROXY_CLIENT_TOKEN
        }

    val isReadyForChat: Boolean
        get() = when (preferences.connectionMode) {
            ConnectionMode.BYOK -> {
                val provider = preferences.selectedProvider
                val hasKey = secretSummaries[provider.secretSlot]?.let { !it.isCorrupted } == true
                val hasUrl = !provider.supportsCustomBaseUrl || preferences.customProviderBaseUrl.startsWith("https://")
                (!provider.requiresApiKeyInByok || hasKey) && hasUrl
            }
            ConnectionMode.PROXY -> preferences.proxyBaseUrl.startsWith("https://")
        }
}

class AgentConfigViewModel(
    private val preferencesRepository: AgentPreferencesRepository,
    private val keyVault: SecureApiKeyVault,
    private val connectionVerifier: ConnectionVerifier,
    private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
) : ViewModel() {

    private val isChecking = MutableStateFlow(false)
    private val connectionResult = MutableStateFlow<ConnectionCheckResult?>(null)
    private val statusBanner = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AgentConfigUiState> = combine(
        preferencesRepository.preferences,
        keyVault.summaries,
        isChecking,
        connectionResult,
        statusBanner,
    ) { prefs, secrets, checking, result, banner ->
        AgentConfigUiState(
            preferences = prefs,
            secretSummaries = secrets,
            memoryBudget = resolveMemoryBudget(prefs.lowRamPreference),
            isCheckingConnection = checking,
            lastConnectionResult = result,
            statusBanner = banner,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AgentConfigUiState(
            memoryBudget = resolveMemoryBudget(LowRamPreference.AUTO),
        ),
    )

    fun setConnectionMode(mode: ConnectionMode) {
        viewModelScope.launch {
            connectionResult.value = null
            preferencesRepository.setConnectionMode(mode)
        }
    }

    fun selectProvider(provider: AiProvider) {
        viewModelScope.launch {
            connectionResult.value = null
            preferencesRepository.setSelectedProvider(provider)
        }
    }

    fun setModelForProvider(provider: AiProvider, modelId: String) {
        viewModelScope.launch {
            connectionResult.value = null
            preferencesRepository.setModelForProvider(provider, modelId)
        }
    }

    fun setCustomProviderBaseUrl(url: String) {
        viewModelScope.launch {
            connectionResult.value = null
            preferencesRepository.setCustomProviderBaseUrl(url)
        }
    }

    fun selectProxyPlatform(platform: ProxyPlatform) {
        viewModelScope.launch {
            connectionResult.value = null
            preferencesRepository.setProxyPlatform(platform)
        }
    }

    fun setProxyBaseUrl(url: String) {
        viewModelScope.launch {
            connectionResult.value = null
            preferencesRepository.setProxyBaseUrl(url)
        }
    }

    fun selectSearchProvider(provider: SearchProvider) {
        viewModelScope.launch {
            preferencesRepository.setSearchProvider(provider)
        }
    }

    fun setCustomSearchUrl(url: String) {
        viewModelScope.launch {
            preferencesRepository.setCustomSearchUrl(url)
        }
    }

    fun setThinkingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setThinkingEnabled(enabled)
        }
    }

    fun setThinkingDepth(depth: com.rea.agent.model.ThinkingDepth) {
        viewModelScope.launch {
            preferencesRepository.setThinkingDepth(depth)
        }
    }

    fun setFallbackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFallbackEnabled(enabled)
        }
    }

    fun setWebSearchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setWebSearchEnabled(enabled)
        }
    }

    fun setToolsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setToolsEnabled(enabled)
        }
    }

    fun setVoiceAutoSpeakEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setVoiceAutoSpeakEnabled(enabled)
        }
    }

    fun setLowRamPreference(preference: LowRamPreference) {
        viewModelScope.launch {
            preferencesRepository.setLowRamPreference(preference)
        }
    }

    fun setAcknowledgedFreeTierPrivacy(accepted: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAcknowledgedFreeTierPrivacy(accepted)
        }
    }

    fun saveSecret(slot: SecretSlot, rawValue: String) {
        val cleaned = rawValue.trim()
        if (cleaned.isEmpty()) {
            statusBanner.value = "${slot.displayName} cannot be empty."
            return
        }
        viewModelScope.launch {
            runCatching {
                keyVault.saveSecret(slot, cleaned)
            }.onSuccess {
                connectionResult.value = null
                statusBanner.value = "${slot.displayName} encrypted in Android Keystore."
            }.onFailure { error ->
                statusBanner.value = "Failed to encrypt key: ${error.message ?: "Keystore error"}"
            }
        }
    }

    fun deleteSecret(slot: SecretSlot) {
        viewModelScope.launch {
            keyVault.deleteSecret(slot)
            connectionResult.value = null
            statusBanner.value = "${slot.displayName} removed from device."
        }
    }

    fun wipeAllSecrets() {
        viewModelScope.launch {
            keyVault.clearAllSecrets()
            connectionResult.value = null
            statusBanner.value = "All stored keys wiped from Keystore vault."
        }
    }

    fun testConnection() {
        if (isChecking.value) return
        viewModelScope.launch {
            isChecking.value = true
            statusBanner.value = null
            val currentPrefs = uiState.value.preferences
            connectionResult.value = connectionVerifier.verify(currentPrefs)
            isChecking.value = false
        }
    }

    fun dismissBanner() {
        statusBanner.value = null
    }

    class Factory(
        private val preferencesRepository: AgentPreferencesRepository,
        private val keyVault: SecureApiKeyVault,
        private val connectionVerifier: ConnectionVerifier,
        private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AgentConfigViewModel(
                preferencesRepository = preferencesRepository,
                keyVault = keyVault,
                connectionVerifier = connectionVerifier,
                resolveMemoryBudget = resolveMemoryBudget,
            ) as T
    }
}
