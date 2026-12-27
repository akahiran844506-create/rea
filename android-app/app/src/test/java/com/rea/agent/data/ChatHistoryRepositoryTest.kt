package com.rea.agent.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.MessageRole
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatHistoryRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore(fileName: String): DataStore<Preferences> {
        val file = tempFolder.newFile(fileName).also { it.delete() }
        return PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
    }

    @Test
    fun createSaveRenameDeleteAndSanitizeSessionFlow() = runBlocking {
        val clock = AtomicLong(1000L)
        val seq = AtomicInteger(0)
        val repo = ChatHistoryRepository(
            dataStore = newDataStore("chat_crud.preferences_pb"),
            clockMs = { clock.incrementAndGet() },
            idGenerator = { "session-${seq.incrementAndGet()}" },
        )

        val created = repo.createSession()
        assertEquals("session-1", created.id)
        assertEquals(ChatHistoryRepository.DEFAULT_TITLE, created.title)

        val saved = repo.saveMessages(
            sessionId = created.id,
            messages = listOf(
                ChatMessage("m1", MessageRole.USER, "Explain Media3 ExoPlayer caching cleanly", 10L),
                ChatMessage(
                    id = "m2",
                    role = MessageRole.ASSISTANT,
                    content = "<think>hidden analysis</think>Use CacheDataSource with SimpleCache.",
                    createdAtEpochMs = 20L,
                    providerId = "gemini",
                    modelId = "gemini-3.8-flash",
                    isStreaming = true,
                ),
            ),
        )

        assertEquals("Explain Media3 ExoPlayer caching cleanly", saved.title)
        assertEquals(
            "Use CacheDataSource with SimpleCache.",
            saved.messages[1].content,
        )
        assertFalse(saved.messages[1].isStreaming)

        val summariesAfterSave = repo.sessions.first()
        assertEquals(1, summariesAfterSave.size)
        assertEquals("gemini-3.8-flash", summariesAfterSave[0].lastModelId)

        repo.renameSession(created.id, "  Media3 Caching Guide  ")
        val loadedRenamed = repo.loadSession(created.id)!!
        assertEquals("Media3 Caching Guide", loadedRenamed.title)

        repo.deleteSession(created.id)
        assertNull(repo.loadSession(created.id))
        assertTrue(repo.sessions.first().isEmpty())

        repo.createSession("Second")
        repo.clearAll()
        assertTrue(repo.sessions.first().isEmpty())
    }

    @Test
    fun enforcesFourGbRamSessionAndMessageBoundsAndRecoversFromCorruption() = runBlocking {
        val dataStore = newDataStore("chat_bounds.preferences_pb")
        val clock = AtomicLong(10L)
        val seq = AtomicInteger(0)
        val repo = ChatHistoryRepository(
            dataStore = dataStore,
            clockMs = { clock.incrementAndGet() },
            idGenerator = { "s-${seq.incrementAndGet()}" },
        )

        val totalCreated = ChatHistoryRepository.MAX_PERSISTED_SESSIONS + 5
        for (i in 1..totalCreated) {
            val session = repo.createSession("Chat $i")
            val lotsOfMessages = (1..(ChatHistoryRepository.MAX_MESSAGES_PER_SESSION + 12)).map { idx ->
                ChatMessage("msg-$idx", MessageRole.USER, "Line $idx", idx.toLong())
            }
            if (i == totalCreated) {
                repo.saveMessages(session.id, lotsOfMessages)
            }
        }

        val summaries = repo.sessions.first()
        assertEquals(ChatHistoryRepository.MAX_PERSISTED_SESSIONS, summaries.size)
        val latest = repo.loadSession("s-$totalCreated")!!
        assertEquals(ChatHistoryRepository.MAX_MESSAGES_PER_SESSION, latest.messages.size)
        assertEquals("Line 13", latest.messages.first().content)

        dataStore.edit { it[stringPreferencesKey("chat_history_v1")] = "{corrupted_json" }
        assertTrue(repo.sessions.first().isEmpty())

        val legacyJson = """
            {"sessions":[{"id":"legacy-1","title":"Old Phase 2","createdAtEpochMs":1,"updatedAtEpochMs":2,"messages":[{"id":"m1","role":"ASSISTANT","content":"Legacy reply","createdAtEpochMs":2}]}]}
        """.trimIndent()
        dataStore.edit { it[stringPreferencesKey("chat_history_v1")] = legacyJson }
        val loadedLegacy = repo.loadSession("legacy-1")!!
        assertTrue(loadedLegacy.messages[0].attachments.isEmpty())
        assertTrue(loadedLegacy.messages[0].citations.isEmpty())
        assertTrue(loadedLegacy.messages[0].toolExecutions.isEmpty())
    }
}
