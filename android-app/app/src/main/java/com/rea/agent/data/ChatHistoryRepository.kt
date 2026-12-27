package com.rea.agent.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.ChatSession
import com.rea.agent.model.ChatSessionSummary
import com.rea.agent.model.MessageRole
import com.rea.agent.network.ThinkTagSanitizer
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private data class PersistedChatHistoryEnvelope(
    val sessions: List<ChatSession> = emptyList(),
)

class ChatHistoryRepository(
    private val dataStore: DataStore<Preferences>,
    private val gson: Gson = Gson(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    val sessions: Flow<List<ChatSessionSummary>> = dataStore.data.map { prefs ->
        decodeEnvelope(prefs[KEY_HISTORY_JSON])
            .sessions
            .sortedByDescending { it.updatedAtEpochMs }
            .map { session ->
                val lastVisible = session.messages.lastOrNull { it.content.isNotBlank() }
                val lastAssistantModel = session.messages.lastOrNull {
                    it.role == MessageRole.ASSISTANT && !it.modelId.isNullOrBlank()
                }?.modelId
                ChatSessionSummary(
                    id = session.id,
                    title = session.title,
                    updatedAtEpochMs = session.updatedAtEpochMs,
                    messageCount = session.messages.size,
                    previewText = lastVisible?.content
                        ?.replace('\n', ' ')
                        ?.trim()
                        ?.take(80)
                        ?: "Empty conversation",
                    lastModelId = lastAssistantModel,
                )
            }
    }

    suspend fun createSession(title: String = DEFAULT_TITLE): ChatSession {
        val now = clockMs()
        val created = ChatSession(
            id = idGenerator(),
            title = title.ifBlank { DEFAULT_TITLE },
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            messages = emptyList(),
        )
        updateSessions { list ->
            (listOf(created) + list).take(MAX_PERSISTED_SESSIONS)
        }
        return created
    }

    suspend fun loadSession(sessionId: String): ChatSession? {
        val raw = dataStore.data.first()[KEY_HISTORY_JSON]
        return decodeEnvelope(raw).sessions.firstOrNull { it.id == sessionId }
    }

    suspend fun saveMessages(
        sessionId: String,
        messages: List<ChatMessage>,
        titleOverride: String? = null,
    ): ChatSession {
        val sanitizedMessages = messages
            .takeLast(MAX_MESSAGES_PER_SESSION)
            .map { msg ->
                msg.copy(
                    content = ThinkTagSanitizer.stripPrivateBlocks(msg.content),
                    isStreaming = false,
                )
            }
        val now = clockMs()
        var saved: ChatSession? = null
        updateSessions { existing ->
            val current = existing.firstOrNull { it.id == sessionId }
            val resolvedTitle = when {
                !titleOverride.isNullOrBlank() -> titleOverride.trim()
                current != null && current.title != DEFAULT_TITLE -> current.title
                else -> deriveTitle(sanitizedMessages)
            }
            val updated = ChatSession(
                id = sessionId,
                title = resolvedTitle,
                createdAtEpochMs = current?.createdAtEpochMs ?: now,
                updatedAtEpochMs = now,
                messages = sanitizedMessages,
            )
            saved = updated
            (listOf(updated) + existing.filterNot { it.id == sessionId })
                .sortedByDescending { it.updatedAtEpochMs }
                .take(MAX_PERSISTED_SESSIONS)
        }
        return saved ?: ChatSession(sessionId, DEFAULT_TITLE, now, now, sanitizedMessages)
    }

    suspend fun renameSession(sessionId: String, newTitle: String) {
        val cleaned = newTitle.trim().take(48)
        if (cleaned.isEmpty()) return
        updateSessions { existing ->
            existing.map { session ->
                if (session.id == sessionId) session.copy(title = cleaned) else session
            }
        }
    }

    suspend fun deleteSession(sessionId: String) {
        updateSessions { existing -> existing.filterNot { it.id == sessionId } }
    }

    suspend fun clearAll() {
        dataStore.edit { it.remove(KEY_HISTORY_JSON) }
    }

    private suspend fun updateSessions(transform: (List<ChatSession>) -> List<ChatSession>) {
        dataStore.edit { prefs ->
            val current = decodeEnvelope(prefs[KEY_HISTORY_JSON]).sessions
            val next = transform(current)
            prefs[KEY_HISTORY_JSON] = gson.toJson(PersistedChatHistoryEnvelope(next))
        }
    }

    private fun decodeEnvelope(raw: String?): PersistedChatHistoryEnvelope {
        if (raw.isNullOrBlank()) return PersistedChatHistoryEnvelope()
        return try {
            val parsed = gson.fromJson(raw, PersistedChatHistoryEnvelope::class.java)
                ?: return PersistedChatHistoryEnvelope()
            PersistedChatHistoryEnvelope(
                sessions = parsed.sessions.map { session ->
                    session.copy(
                        messages = session.messages.map { normalizeMessage(it) },
                    )
                },
            )
        } catch (_: Exception) {
            PersistedChatHistoryEnvelope()
        }
    }

    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun normalizeMessage(msg: ChatMessage): ChatMessage {
        val attachments = msg.attachments ?: emptyList()
        val citations = msg.citations ?: emptyList()
        val toolExecutions = msg.toolExecutions ?: emptyList()
        val summary = msg.thinkingSummary?.let { s ->
            s.copy(notes = s.notes ?: emptyList())
        }
        return msg.copy(
            content = msg.content ?: "",
            attachments = attachments,
            citations = citations,
            toolExecutions = toolExecutions,
            thinkingSummary = summary,
        )
    }

    private fun deriveTitle(messages: List<ChatMessage>): String {
        val firstPrompt = messages.firstOrNull { it.role == MessageRole.USER }?.content
            ?.replace('\n', ' ')
            ?.trim()
            .orEmpty()
        if (firstPrompt.isEmpty()) return DEFAULT_TITLE
        return if (firstPrompt.length <= 42) firstPrompt else "${firstPrompt.take(39).trimEnd()}..."
    }

    companion object {
        const val DEFAULT_TITLE = "New chat"
        const val MAX_PERSISTED_SESSIONS = 30
        const val MAX_MESSAGES_PER_SESSION = 60
        private val KEY_HISTORY_JSON = stringPreferencesKey("chat_history_v1")
    }
}
