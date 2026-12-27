package com.rea.agent.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SearchProvider
import com.rea.agent.model.ThinkingDepth
import com.rea.performance.LowRamPreference
import com.rea.stream.data.SampleVideoCatalog
import com.rea.stream.data.StreamTubePreferencesStore
import com.rea.stream.state.StreamTubeStateReducer
import com.rea.stream.state.StreamTubeUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AgentPreferencesRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore(fileName: String): DataStore<Preferences> {
        val file = tempFolder.newFile(fileName)
        file.delete()
        return PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
    }

    @Test
    fun defaultsUseByokAndFreeFirstGeminiModel() = runBlocking {
        val repo = AgentPreferencesRepository(newDataStore("agent_defaults.preferences_pb"))
        val prefs = repo.preferences.first()

        assertEquals(ConnectionMode.BYOK, prefs.connectionMode)
        assertEquals(AiProvider.GEMINI, prefs.selectedProvider)
        assertEquals("gemini-3.8-flash", prefs.effectiveModelId())
        assertEquals(SearchProvider.WIKIPEDIA, prefs.searchProvider)
        assertEquals(LowRamPreference.AUTO, prefs.lowRamPreference)
        assertTrue(prefs.thinkingEnabled)
        assertEquals(ThinkingDepth.BALANCED, prefs.thinkingDepth)
        assertTrue(prefs.fallbackEnabled)
        assertTrue(prefs.toolsEnabled)
    }

    @Test
    fun updatesPersistAcrossRepositoryReinitialization() = runBlocking {
        val targetFile = tempFolder.newFile("agent_persist.preferences_pb").also { it.delete() }
        val storeOne = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { targetFile.absolutePath.toPath() },
        )
        val repoOne = AgentPreferencesRepository(storeOne)
        repoOne.setConnectionMode(ConnectionMode.PROXY)
        repoOne.setSelectedProvider(AiProvider.GROQ)
        repoOne.setModelForProvider(AiProvider.GROQ, "llama-3.1-8b-instant")
        repoOne.setProxyPlatform(ProxyPlatform.CLOUD_RUN)
        repoOne.setProxyBaseUrl("https://rea-proxy-uc.a.run.app")
        repoOne.setLowRamPreference(LowRamPreference.FORCE_LITE)
        repoOne.setAcknowledgedFreeTierPrivacy(true)
        repoOne.setThinkingDepth(ThinkingDepth.FAST)
        repoOne.setFallbackEnabled(false)
        repoOne.setToolsEnabled(false)

        val prefs = repoOne.preferences.first()
        assertEquals(ConnectionMode.PROXY, prefs.connectionMode)
        assertEquals(AiProvider.GROQ, prefs.selectedProvider)
        assertEquals("llama-3.1-8b-instant", prefs.effectiveModelId())
        assertEquals(ProxyPlatform.CLOUD_RUN, prefs.proxyPlatform)
        assertEquals("https://rea-proxy-uc.a.run.app", prefs.proxyBaseUrl)
        assertEquals(LowRamPreference.FORCE_LITE, prefs.lowRamPreference)
        assertTrue(prefs.acknowledgedFreeTierPrivacy)
        assertEquals(ThinkingDepth.FAST, prefs.thinkingDepth)
        assertFalse(prefs.fallbackEnabled)
        assertFalse(prefs.toolsEnabled)
    }

    @Test
    fun streamTubeStorePersistsPlaylistsHistoryAndFallsBackOnCorruption() = runBlocking {
        val dataStore = newDataStore("streamtube.preferences_pb")
        val streamStore = StreamTubePreferencesStore(dataStore)

        val initial = StreamTubeUiState()
        val mutated = StreamTubeStateReducer.createPlaylist(
            StreamTubeStateReducer.toggleLike(initial, "tears-dash"),
            title = "AI Study Queue",
            initialVideoId = "sintel-trailer",
        )
        streamStore.saveState(mutated)

        val reloaded = streamStore.loadState(StreamTubeUiState())
        assertTrue("tears-dash" in reloaded.likedVideoIds)
        assertTrue(reloaded.playlists.any { it.title == "AI Study Queue" })

        dataStore.edit { it[stringPreferencesKey("streamtube_snapshot_v1")] = "{not-valid-json" }
        val fallbackState = streamStore.loadState(StreamTubeUiState())
        assertEquals(SampleVideoCatalog.initialPlaylists, fallbackState.playlists)
    }
}
