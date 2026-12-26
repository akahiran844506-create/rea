package com.rea.agent.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rea.agent.data.AgentPreferencesRepository
import com.rea.agent.data.ChatHistoryRepository
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ChatSessionSummary
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.MessageRole
import com.rea.agent.model.SecretSlot
import com.rea.agent.model.StoredSecretSummary
import com.rea.agent.model.ThinkingDepth
import com.rea.agent.model.ThinkingProgressSummary
import com.rea.agent.model.ThinkingStage
import com.rea.agent.network.FallbackChatOrchestrator
import com.rea.agent.network.OrchestratorEvent
import com.rea.agent.security.SecureApiKeyVault
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.LowRamPreference
import com.rea.performance.MemoryBudget
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AgentChatUiState(
    val activeSessionId: String? = null,
    val activeSessionTitle: String = ChatHistoryRepository.DEFAULT_TITLE,
    val messages: List<ChatMessage> = emptyList(),
    val sessions: List<ChatSessionSummary> = emptyList(),
    val preferences: AgentPreferences = AgentPreferences(),
    val secretSummaries: Map<SecretSlot, StoredSecretSummary> = emptyMap(),
    val memoryBudget: MemoryBudget = DeviceMemoryProfileResolver.resolve(0L, false),
    val isStreaming: Boolean = false,
    val statusNotice: String? = null,
) {
    val hasConfiguredRoute: Boolean
        get() = when (preferences.connectionMode) {
            ConnectionMode.BYOK -> {
                val hasActiveKey = secretSummaries[preferences.selectedProvider.secretSlot]
                    ?.let { !it.isCorrupted } == true
                val hasAnyFallbackKey = preferences.fallbackEnabled &&
                    secretSummaries.entries.any { (slot, summary) ->
                        slot != SecretSlot.SEARCH_TAVILY &&
                            slot != SecretSlot.PROXY_CLIENT_TOKEN &&
                            !summary.isCorrupted
                    }
                val validCustom = !preferences.selectedProvider.supportsCustomBaseUrl ||
                    preferences.customProviderBaseUrl.startsWith("https://")
                (!preferences.selectedProvider.requiresApiKeyInByok || hasActiveKey || hasAnyFallbackKey) && validCustom
            }
            ConnectionMode.PROXY -> preferences.proxyBaseUrl.startsWith("https://")
        }
}

class AgentChatViewModel(
    private val preferencesRepository: AgentPreferencesRepository,
    private val keyVault: SecureApiKeyVault,
    private val historyRepository: ChatHistoryRepository,
    private val orchestrator: FallbackChatOrchestrator,
    private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val activeSessionId = MutableStateFlow<String?>(null)
    private val activeSessionTitle = MutableStateFlow(ChatHistoryRepository.DEFAULT_TITLE)
    private val messagesFlow = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val isStreamingFlow = MutableStateFlow(false)
    private val statusNoticeFlow = MutableStateFlow<String?>(null)

    private var streamingJob: Job? = null

    private val sessionStateFlow = combine(
        activeSessionId,
        activeSessionTitle,
        messagesFlow,
        isStreamingFlow,
        statusNoticeFlow,
    ) { sessionId, title, msgs, streaming, notice ->
        SessionUiSlice(sessionId, title, msgs, streaming, notice)
    }

    val uiState: StateFlow<AgentChatUiState> = combine(
        sessionStateFlow,
        historyRepository.sessions,
        preferencesRepository.preferences,
        keyVault.summaries,
    ) { slice, sessions, prefs, secrets ->
        AgentChatUiState(
            activeSessionId = slice.sessionId,
            activeSessionTitle = slice.title,
            messages = slice.messages,
            sessions = sessions,
            preferences = prefs,
            secretSummaries = secrets,
            memoryBudget = resolveMemoryBudget(prefs.lowRamPreference),
            isStreaming = slice.streaming,
            statusNotice = slice.notice,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AgentChatUiState(
            memoryBudget = resolveMemoryBudget(LowRamPreference.AUTO),
        ),
    )

    init {
        viewModelScope.launch {
            val latest = historyRepository.sessions.first().firstOrNull()
            if (latest != null && activeSessionId.value == null && messagesFlow.value.isEmpty()) {
                val loaded = historyRepository.loadSession(latest.id)
                if (loaded != null) {
                    activeSessionId.value = loaded.id
                    activeSessionTitle.value = loaded.title
                    messagesFlow.value = loaded.messages
                }
            }
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || isStreamingFlow.value) return

        viewModelScope.launch {
            val currentPrefs = uiState.value.preferences
            val currentBudget = uiState.value.memoryBudget
            val sessionId = activeSessionId.value ?: historyRepository.createSession().id.also {
                activeSessionId.value = it
            }

            val userMsg = ChatMessage(
                id = idGenerator(),
                role = MessageRole.USER,
                content = prompt,
                createdAtEpochMs = clockMs(),
            )
            val updatedBeforeAssistant = messagesFlow.value + userMsg
            messagesFlow.value = updatedBeforeAssistant
            val persisted = historyRepository.saveMessages(sessionId, updatedBeforeAssistant)
            activeSessionTitle.value = persisted.title

            launchAssistantTurn(
                sessionId = sessionId,
                conversationHistory = updatedBeforeAssistant,
                preferences = currentPrefs,
                maxContextMessages = currentBudget.maxChatContextMessages,
            )
        }
    }

    fun retryLastTurn() {
        if (isStreamingFlow.value) return
        val current = messagesFlow.value
        val lastUserIndex = current.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIndex < 0) return

        viewModelScope.launch {
            val sessionId = activeSessionId.value ?: return@launch
            val trimmed = current.subList(0, lastUserIndex + 1).toList()
            messagesFlow.value = trimmed
            historyRepository.saveMessages(sessionId, trimmed)
            launchAssistantTurn(
                sessionId = sessionId,
                conversationHistory = trimmed,
                preferences = uiState.value.preferences,
                maxContextMessages = uiState.value.memoryBudget.maxChatContextMessages,
            )
        }
    }

    fun stopGeneration() {
        streamingJob?.cancel()
    }

    fun startNewChat() {
        streamingJob?.cancel()
        viewModelScope.launch {
            val created = historyRepository.createSession()
            activeSessionId.value = created.id
            activeSessionTitle.value = created.title
            messagesFlow.value = emptyList()
            statusNoticeFlow.value = null
        }
    }

    fun selectSession(sessionId: String) {
        if (sessionId == activeSessionId.value) return
        streamingJob?.cancel()
        viewModelScope.launch {
            val loaded = historyRepository.loadSession(sessionId) ?: return@launch
            activeSessionId.value = loaded.id
            activeSessionTitle.value = loaded.title
            messagesFlow.value = loaded.messages
            statusNoticeFlow.value = null
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            historyRepository.renameSession(sessionId, newTitle)
            if (activeSessionId.value == sessionId) {
                activeSessionTitle.value = newTitle.trim().ifEmpty { activeSessionTitle.value }
            }
        }
    }

    fun deleteSession(sessionId: String) {
        val deletingActive = activeSessionId.value == sessionId
        if (deletingActive) {
            streamingJob?.cancel()
        }
        viewModelScope.launch {
            historyRepository.deleteSession(sessionId)
            if (deletingActive) {
                val next = historyRepository.sessions.first().firstOrNull()
                if (next != null) {
                    val loaded = historyRepository.loadSession(next.id)
                    activeSessionId.value = loaded?.id
                    activeSessionTitle.value = loaded?.title ?: ChatHistoryRepository.DEFAULT_TITLE
                    messagesFlow.value = loaded?.messages.orEmpty()
                } else {
                    activeSessionId.value = null
                    activeSessionTitle.value = ChatHistoryRepository.DEFAULT_TITLE
                    messagesFlow.value = emptyList()
                }
            }
        }
    }

    fun clearAllHistory() {
        streamingJob?.cancel()
        viewModelScope.launch {
            historyRepository.clearAll()
            activeSessionId.value = null
            activeSessionTitle.value = ChatHistoryRepository.DEFAULT_TITLE
            messagesFlow.value = emptyList()
            statusNoticeFlow.value = "Chat history cleared."
        }
    }

    fun toggleThinkingEnabled() {
        viewModelScope.launch {
            preferencesRepository.setThinkingEnabled(!uiState.value.preferences.thinkingEnabled)
        }
    }

    fun cycleThinkingDepth() {
        viewModelScope.launch {
            val current = uiState.value.preferences
            val next = if (current.thinkingDepth == ThinkingDepth.FAST) {
                ThinkingDepth.BALANCED
            } else {
                ThinkingDepth.FAST
            }
            preferencesRepository.setThinkingDepth(next)
        }
    }

    fun toggleFallbackEnabled() {
        viewModelScope.launch {
            preferencesRepository.setFallbackEnabled(!uiState.value.preferences.fallbackEnabled)
        }
    }

    fun dismissNotice() {
        statusNoticeFlow.value = null
    }

    private fun launchAssistantTurn(
        sessionId: String,
        conversationHistory: List<ChatMessage>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
    ) {
        streamingJob?.cancel()
        val assistantId = idGenerator()
        val startedMs = clockMs()
        val buffer = StringBuilder()
        val progressNotes = mutableListOf<String>()
        var currentStage = ThinkingStage.CONNECTING
        var currentProviderId: String? = preferences.selectedProvider.id
        var currentModelId: String? = preferences.effectiveModelId()
        var usedFallback = false
        var finishedNormally = false
        var lastEmitMs = 0L

        val showThinking = preferences.thinkingEnabled
        val initialMessage = ChatMessage(
            id = assistantId,
            role = MessageRole.ASSISTANT,
            content = "",
            createdAtEpochMs = startedMs,
            providerId = currentProviderId,
            modelId = currentModelId,
            thinkingSummary = ThinkingProgressSummary(
                enabled = showThinking,
                stage = ThinkingStage.CONNECTING,
                elapsedMs = 0L,
                notes = emptyList(),
            ),
            isStreaming = true,
        )
        messagesFlow.value = conversationHistory + initialMessage
        isStreamingFlow.value = true
        statusNoticeFlow.value = null

        fun buildSummary(stage: ThinkingStage): ThinkingProgressSummary? {
            if (!showThinking && !usedFallback && stage == ThinkingStage.COMPLETED) {
                return null
            }
            if (!showThinking && !usedFallback && stage != ThinkingStage.CANCELLED && stage != ThinkingStage.FAILED) {
                return ThinkingProgressSummary(
                    enabled = false,
                    stage = stage,
                    elapsedMs = (clockMs() - startedMs).coerceAtLeast(0L),
                    notes = progressNotes.toList(),
                )
            }
            return ThinkingProgressSummary(
                enabled = showThinking || usedFallback,
                stage = stage,
                elapsedMs = (clockMs() - startedMs).coerceAtLeast(0L),
                notes = progressNotes.toList(),
            )
        }

        fun updateStreamingMessage(errorText: String? = null, stillStreaming: Boolean = true) {
            val updated = ChatMessage(
                id = assistantId,
                role = MessageRole.ASSISTANT,
                content = buffer.toString(),
                createdAtEpochMs = startedMs,
                providerId = currentProviderId,
                modelId = currentModelId,
                thinkingSummary = buildSummary(currentStage),
                wasFallbackUsed = usedFallback,
                errorMessage = errorText,
                isStreaming = stillStreaming,
            )
            messagesFlow.value = conversationHistory + updated
        }

        streamingJob = viewModelScope.launch {
            try {
                orchestrator.streamWithFallback(
                    preferences = preferences,
                    messages = conversationHistory,
                    maxContextMessages = maxContextMessages,
                ).collect { event ->
                    when (event) {
                        is OrchestratorEvent.AttemptStarted -> {
                            currentProviderId = event.providerId
                            currentModelId = event.modelId
                            val note = if (event.isFallback) {
                                "Fallback active: ${event.providerLabel}"
                            } else {
                                "Connected to ${event.providerLabel}"
                            }
                            if (note !in progressNotes) progressNotes.add(note)
                            if (showThinking && progressNotes.none { it.startsWith("Thinking mode:") }) {
                                progressNotes.add("Thinking mode: ${preferences.thinkingDepth.label}")
                            }
                            updateStreamingMessage()
                        }
                        is OrchestratorEvent.ThinkingActivity -> {
                            currentStage = event.stage
                            val stageNote = event.stage.label
                            if (event.stage == ThinkingStage.REASONING && showThinking && stageNote !in progressNotes) {
                                progressNotes.add(stageNote)
                            }
                            updateStreamingMessage()
                        }
                        is OrchestratorEvent.SwitchedFallback -> {
                            usedFallback = true
                            currentStage = ThinkingStage.FALLBACK
                            progressNotes.add("Switched from ${event.fromLabel} (${event.reason.take(80)})")
                            updateStreamingMessage()
                        }
                        is OrchestratorEvent.TextDelta -> {
                            buffer.append(event.chunk)
                            val now = clockMs()
                            if (now - lastEmitMs >= STREAM_UI_THROTTLE_MS || buffer.length <= 24) {
                                lastEmitMs = now
                                currentStage = ThinkingStage.DRAFTING
                                updateStreamingMessage()
                            }
                        }
                        is OrchestratorEvent.Completed -> {
                            finishedNormally = true
                            currentProviderId = event.providerId
                            currentModelId = event.modelId
                            usedFallback = event.usedFallback
                            currentStage = ThinkingStage.COMPLETED
                            val elapsed = (clockMs() - startedMs).coerceAtLeast(1L)
                            progressNotes.add("Delivered via ${event.providerLabel} in ${formatElapsed(elapsed)}")
                            updateStreamingMessage(errorText = null, stillStreaming = false)
                            val saved = historyRepository.saveMessages(sessionId, messagesFlow.value)
                            activeSessionTitle.value = saved.title
                        }
                        is OrchestratorEvent.Failed -> {
                            finishedNormally = true
                            currentStage = ThinkingStage.FAILED
                            progressNotes.add(event.userMessage)
                            updateStreamingMessage(errorText = event.userMessage, stillStreaming = false)
                            historyRepository.saveMessages(sessionId, messagesFlow.value)
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                withContext(NonCancellable) {
                    if (!finishedNormally) {
                        currentStage = ThinkingStage.CANCELLED
                        progressNotes.add("Stopped by user")
                        updateStreamingMessage(errorText = null, stillStreaming = false)
                        historyRepository.saveMessages(sessionId, messagesFlow.value)
                    }
                }
                throw cancel
            } finally {
                isStreamingFlow.value = false
            }
        }
    }

    private fun formatElapsed(ms: Long): String =
        if (ms < 1_000L) "${ms}ms" else String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)

    private data class SessionUiSlice(
        val sessionId: String?,
        val title: String,
        val messages: List<ChatMessage>,
        val streaming: Boolean,
        val notice: String?,
    )

    companion object {
        private const val STREAM_UI_THROTTLE_MS = 45L
    }

    class Factory(
        private val preferencesRepository: AgentPreferencesRepository,
        private val keyVault: SecureApiKeyVault,
        private val historyRepository: ChatHistoryRepository,
        private val orchestrator: FallbackChatOrchestrator,
        private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AgentChatViewModel(
                preferencesRepository = preferencesRepository,
                keyVault = keyVault,
                historyRepository = historyRepository,
                orchestrator = orchestrator,
                resolveMemoryBudget = resolveMemoryBudget,
            ) as T
    }
}
