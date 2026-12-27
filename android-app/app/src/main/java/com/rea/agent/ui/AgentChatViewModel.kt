package com.rea.agent.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rea.agent.attachments.AndroidAttachmentProcessor
import com.rea.agent.attachments.AttachmentBudget
import com.rea.agent.attachments.AttachmentProcessResult
import com.rea.agent.data.AgentPreferencesRepository
import com.rea.agent.data.ChatHistoryRepository
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ChatSessionSummary
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.MessageRole
import com.rea.agent.model.PendingToolApproval
import com.rea.agent.model.PreparedAttachment
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.SecretSlot
import com.rea.agent.model.StoredSecretSummary
import com.rea.agent.model.ThinkingDepth
import com.rea.agent.model.ThinkingProgressSummary
import com.rea.agent.model.ThinkingStage
import com.rea.agent.model.ToolExecutionRecord
import com.rea.agent.security.SecureApiKeyVault
import com.rea.agent.tools.AgentTurnEvent
import com.rea.agent.tools.AgentTurnRunner
import com.rea.agent.voice.SpeechTranscriptMerger
import com.rea.agent.voice.VoiceEngine
import com.rea.agent.voice.VoiceListenState
import com.rea.agent.voice.VoiceSpeakState
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.LowRamPreference
import com.rea.performance.MemoryBudget
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val pendingAttachments: List<PreparedAttachment> = emptyList(),
    val pendingToolApproval: PendingToolApproval? = null,
    val voiceListenState: VoiceListenState = VoiceListenState.Idle,
    val voiceSpeakState: VoiceSpeakState = VoiceSpeakState.Idle,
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
    private val turnRunner: AgentTurnRunner,
    private val voiceEngine: VoiceEngine,
    private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val activeSessionId = MutableStateFlow<String?>(null)
    private val activeSessionTitle = MutableStateFlow(ChatHistoryRepository.DEFAULT_TITLE)
    private val messagesFlow = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val isStreamingFlow = MutableStateFlow(false)
    private val statusNoticeFlow = MutableStateFlow<String?>(null)
    private val pendingAttachmentsFlow = MutableStateFlow<List<PreparedAttachment>>(emptyList())
    private val pendingToolApprovalFlow = MutableStateFlow<PendingToolApproval?>(null)

    private val _composerDraft = MutableStateFlow("")
    val composerDraft: StateFlow<String> = _composerDraft.asStateFlow()

    private var streamingJob: Job? = null
    private var approvalDeferred: CompletableDeferred<Boolean>? = null
    private var lastTurnAttachments: List<PreparedAttachment> = emptyList()

    private val sessionStateFlow = combine(
        activeSessionId,
        activeSessionTitle,
        messagesFlow,
        isStreamingFlow,
        statusNoticeFlow,
    ) { sessionId, title, msgs, streaming, notice ->
        SessionUiSlice(sessionId, title, msgs, streaming, notice)
    }

    private val configStateFlow = combine(
        preferencesRepository.preferences,
        keyVault.summaries,
    ) { prefs, secrets ->
        prefs to secrets
    }

    private val voiceAndToolsFlow = combine(
        pendingAttachmentsFlow,
        pendingToolApprovalFlow,
        voiceEngine.listenState,
        voiceEngine.speakState,
    ) { attachments, approval, listen, speak ->
        VoiceAndToolsSlice(attachments, approval, listen, speak)
    }

    val uiState: StateFlow<AgentChatUiState> = combine(
        sessionStateFlow,
        historyRepository.sessions,
        configStateFlow,
        voiceAndToolsFlow,
    ) { slice, sessions, configPair, extras ->
        val (prefs, secrets) = configPair
        AgentChatUiState(
            activeSessionId = slice.sessionId,
            activeSessionTitle = slice.title,
            messages = slice.messages,
            sessions = sessions,
            preferences = prefs,
            secretSummaries = secrets,
            memoryBudget = resolveMemoryBudget(prefs.lowRamPreference),
            pendingAttachments = extras.attachments,
            pendingToolApproval = extras.approval,
            voiceListenState = extras.listenState,
            voiceSpeakState = extras.speakState,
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

    fun updateDraft(value: String) {
        _composerDraft.value = value
    }

    fun sendMessage(rawPrompt: String = _composerDraft.value) {
        val attachmentsToSend = pendingAttachmentsFlow.value
        val prompt = rawPrompt.trim()
        if ((prompt.isEmpty() && attachmentsToSend.isEmpty()) || isStreamingFlow.value) return

        val effectivePrompt = prompt.ifEmpty {
            "Analyze the attached ${attachmentsToSend.joinToString(", ") { it.ref.displayName }}."
        }
        _composerDraft.value = ""
        pendingAttachmentsFlow.value = emptyList()
        lastTurnAttachments = attachmentsToSend
        voiceEngine.stopSpeaking()

        viewModelScope.launch {
            val currentPrefs = uiState.value.preferences
            val currentBudget = uiState.value.memoryBudget
            val sessionId = activeSessionId.value ?: historyRepository.createSession().id.also {
                activeSessionId.value = it
            }

            val userMsg = ChatMessage(
                id = idGenerator(),
                role = MessageRole.USER,
                content = effectivePrompt,
                createdAtEpochMs = clockMs(),
                attachments = attachmentsToSend.map { it.ref },
            )
            val updatedBeforeAssistant = messagesFlow.value + userMsg
            messagesFlow.value = updatedBeforeAssistant
            val persisted = historyRepository.saveMessages(sessionId, updatedBeforeAssistant)
            activeSessionTitle.value = persisted.title

            launchAssistantTurn(
                sessionId = sessionId,
                conversationHistory = updatedBeforeAssistant,
                latestPrompt = effectivePrompt,
                attachments = attachmentsToSend,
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

        voiceEngine.stopSpeaking()
        viewModelScope.launch {
            val sessionId = activeSessionId.value ?: return@launch
            val trimmed = current.subList(0, lastUserIndex + 1).toList()
            val lastUser = trimmed.last()
            val reusableAttachments = if (lastUser.attachments.isNotEmpty() &&
                lastTurnAttachments.map { it.ref.id } == lastUser.attachments.map { it.id }
            ) {
                lastTurnAttachments
            } else {
                emptyList()
            }
            messagesFlow.value = trimmed
            historyRepository.saveMessages(sessionId, trimmed)
            launchAssistantTurn(
                sessionId = sessionId,
                conversationHistory = trimmed,
                latestPrompt = lastUser.content,
                attachments = reusableAttachments,
                preferences = uiState.value.preferences,
                maxContextMessages = uiState.value.memoryBudget.maxChatContextMessages,
            )
        }
    }

    fun stopGeneration() {
        resolvePendingApproval(false)
        streamingJob?.cancel()
    }

    fun approvePendingTool() {
        resolvePendingApproval(true)
    }

    fun denyPendingTool() {
        resolvePendingApproval(false)
    }

    fun attachUri(context: Context, uri: Uri) {
        val current = pendingAttachmentsFlow.value
        val budget = uiState.value.memoryBudget
        val attBudget = AttachmentBudget.fromMemoryBudget(budget)
        if (current.size >= attBudget.maxAttachmentsPerMessage) {
            statusNoticeFlow.value = "Limit of ${attBudget.maxAttachmentsPerMessage} attachment(s) per message for device RAM tier."
            return
        }
        viewModelScope.launch {
            when (val res = AndroidAttachmentProcessor.processUri(context, uri, budget, idGenerator)) {
                is AttachmentProcessResult.Ready -> {
                    pendingAttachmentsFlow.value = pendingAttachmentsFlow.value + res.attachment
                    statusNoticeFlow.value = null
                }
                is AttachmentProcessResult.Error -> {
                    statusNoticeFlow.value = res.message
                }
            }
        }
    }

    fun removePendingAttachment(attachmentId: String) {
        pendingAttachmentsFlow.value = pendingAttachmentsFlow.value.filterNot { it.ref.id == attachmentId }
    }

    fun isInlineSpeechAvailable(): Boolean = voiceEngine.isInlineRecognitionAvailable()

    fun createVoiceRecognizerIntent(): Intent = voiceEngine.createRecognizerIntent()

    fun startVoiceListening() {
        voiceEngine.startListening { finalText ->
            onVoiceTranscript(finalText)
        }
    }

    fun stopVoiceListening() {
        voiceEngine.stopListening()
    }

    fun clearVoiceError() {
        voiceEngine.clearListenError()
    }

    fun onVoiceTranscript(transcript: String) {
        _composerDraft.value = SpeechTranscriptMerger.mergeTranscript(_composerDraft.value, transcript)
    }

    fun toggleMessageSpeak(message: ChatMessage) {
        if (message.content.isBlank()) return
        val currentSpeak = uiState.value.voiceSpeakState
        if (currentSpeak is VoiceSpeakState.Speaking && currentSpeak.messageId == message.id) {
            voiceEngine.stopSpeaking()
        } else {
            voiceEngine.speak(message.id, message.content)
        }
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
    }

    fun startNewChat() {
        resolvePendingApproval(false)
        streamingJob?.cancel()
        voiceEngine.stopSpeaking()
        pendingAttachmentsFlow.value = emptyList()
        lastTurnAttachments = emptyList()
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
        resolvePendingApproval(false)
        streamingJob?.cancel()
        voiceEngine.stopSpeaking()
        pendingAttachmentsFlow.value = emptyList()
        lastTurnAttachments = emptyList()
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
            resolvePendingApproval(false)
            streamingJob?.cancel()
            voiceEngine.stopSpeaking()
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
        resolvePendingApproval(false)
        streamingJob?.cancel()
        voiceEngine.stopSpeaking()
        pendingAttachmentsFlow.value = emptyList()
        lastTurnAttachments = emptyList()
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

    fun toggleWebSearchEnabled() {
        viewModelScope.launch {
            preferencesRepository.setWebSearchEnabled(!uiState.value.preferences.webSearchEnabled)
        }
    }

    fun toggleToolsEnabled() {
        viewModelScope.launch {
            preferencesRepository.setToolsEnabled(!uiState.value.preferences.toolsEnabled)
        }
    }

    fun toggleVoiceAutoSpeak() {
        viewModelScope.launch {
            val next = !uiState.value.preferences.voiceAutoSpeakEnabled
            preferencesRepository.setVoiceAutoSpeakEnabled(next)
            if (!next) {
                voiceEngine.stopSpeaking()
            }
        }
    }

    fun dismissNotice() {
        statusNoticeFlow.value = null
    }

    private fun resolvePendingApproval(approved: Boolean) {
        pendingToolApprovalFlow.value = null
        approvalDeferred?.complete(approved)
        approvalDeferred = null
    }

    private fun launchAssistantTurn(
        sessionId: String,
        conversationHistory: List<ChatMessage>,
        latestPrompt: String,
        attachments: List<PreparedAttachment>,
        preferences: AgentPreferences,
        maxContextMessages: Int,
    ) {
        resolvePendingApproval(false)
        streamingJob?.cancel()

        val assistantId = idGenerator()
        val startedMs = clockMs()
        val buffer = StringBuilder()
        val progressNotes = mutableListOf<String>()
        val citations = mutableListOf<SearchSourceCitation>()
        val toolRecords = mutableListOf<ToolExecutionRecord>()
        var currentStage = if (preferences.webSearchEnabled) ThinkingStage.SEARCHING else ThinkingStage.CONNECTING
        var currentProviderId: String? = preferences.selectedProvider.id
        var currentModelId: String? = preferences.effectiveModelId()
        var usedFallback = false
        var finishedNormally = false
        var lastEmitMs = 0L
        var hadToolRound = false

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
                stage = currentStage,
                elapsedMs = 0L,
                notes = emptyList(),
            ),
            isStreaming = true,
        )
        messagesFlow.value = conversationHistory + initialMessage
        isStreamingFlow.value = true
        statusNoticeFlow.value = null

        fun buildSummary(stage: ThinkingStage): ThinkingProgressSummary? {
            if (!showThinking && !usedFallback && citations.isEmpty() && toolRecords.isEmpty() && stage == ThinkingStage.COMPLETED) {
                return null
            }
            return ThinkingProgressSummary(
                enabled = showThinking || usedFallback || citations.isNotEmpty() || toolRecords.isNotEmpty(),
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
                citations = citations.toList(),
                toolExecutions = toolRecords.toList(),
            )
            messagesFlow.value = conversationHistory + updated
        }

        streamingJob = viewModelScope.launch {
            try {
                turnRunner.runTurn(
                    preferences = preferences,
                    conversationHistory = conversationHistory,
                    latestPrompt = latestPrompt,
                    attachments = attachments,
                    maxContextMessages = maxContextMessages,
                    requestApproval = { spec ->
                        val deferred = CompletableDeferred<Boolean>()
                        approvalDeferred?.complete(false)
                        approvalDeferred = deferred
                        pendingToolApprovalFlow.value = spec
                        try {
                            deferred.await()
                        } finally {
                            pendingToolApprovalFlow.value = null
                            if (approvalDeferred === deferred) {
                                approvalDeferred = null
                            }
                        }
                    },
                ).collect { event ->
                    when (event) {
                        is AgentTurnEvent.ProviderSelected -> {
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
                        is AgentTurnEvent.StageChanged -> {
                            currentStage = event.stage
                            val note = event.note ?: event.stage.label
                            if ((showThinking || event.note != null) && note !in progressNotes) {
                                progressNotes.add(note)
                            }
                            updateStreamingMessage()
                        }
                        is AgentTurnEvent.SwitchedFallback -> {
                            usedFallback = true
                            currentStage = ThinkingStage.FALLBACK
                            progressNotes.add("Switched from ${event.fromLabel} (${event.reason.take(80)})")
                            updateStreamingMessage()
                        }
                        is AgentTurnEvent.CitationsUpdated -> {
                            citations.clear()
                            citations.addAll(event.citations)
                            updateStreamingMessage()
                        }
                        is AgentTurnEvent.ToolRecordAdded -> {
                            hadToolRound = true
                            toolRecords.add(event.record)
                            updateStreamingMessage()
                        }
                        is AgentTurnEvent.TextDelta -> {
                            if (hadToolRound && buffer.isNotEmpty() && !buffer.endsWith("\n")) {
                                buffer.append("\n\n")
                                hadToolRound = false
                            } else if (hadToolRound) {
                                hadToolRound = false
                            }
                            buffer.append(event.chunk)
                            val now = clockMs()
                            if (now - lastEmitMs >= STREAM_UI_THROTTLE_MS || buffer.length <= 24) {
                                lastEmitMs = now
                                currentStage = ThinkingStage.DRAFTING
                                updateStreamingMessage()
                            }
                        }
                        is AgentTurnEvent.Completed -> {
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
                            val latestPrefs = uiState.value.preferences
                            if (latestPrefs.voiceAutoSpeakEnabled && buffer.isNotEmpty()) {
                                voiceEngine.speak(assistantId, buffer.toString())
                            }
                        }
                        is AgentTurnEvent.Failed -> {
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
                    resolvePendingApproval(false)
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

    override fun onCleared() {
        resolvePendingApproval(false)
        voiceEngine.release()
        super.onCleared()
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

    private data class VoiceAndToolsSlice(
        val attachments: List<PreparedAttachment>,
        val approval: PendingToolApproval?,
        val listenState: VoiceListenState,
        val speakState: VoiceSpeakState,
    )

    companion object {
        private const val STREAM_UI_THROTTLE_MS = 45L
    }

    class Factory(
        private val preferencesRepository: AgentPreferencesRepository,
        private val keyVault: SecureApiKeyVault,
        private val historyRepository: ChatHistoryRepository,
        private val turnRunner: AgentTurnRunner,
        private val voiceEngine: VoiceEngine,
        private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AgentChatViewModel(
                preferencesRepository = preferencesRepository,
                keyVault = keyVault,
                historyRepository = historyRepository,
                turnRunner = turnRunner,
                voiceEngine = voiceEngine,
                resolveMemoryBudget = resolveMemoryBudget,
            ) as T
    }
}
