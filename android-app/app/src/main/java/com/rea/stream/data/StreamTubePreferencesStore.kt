package com.rea.stream.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.rea.stream.model.PlaylistItem
import com.rea.stream.model.WatchHistoryEntry
import com.rea.stream.state.StreamTubeUiState
import kotlinx.coroutines.flow.first

private data class PersistedStreamTubeSnapshot(
    val subscribedChannelIds: List<String> = emptyList(),
    val likedVideoIds: List<String> = emptyList(),
    val watchHistory: List<WatchHistoryEntry> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
)

class StreamTubePreferencesStore(
    private val dataStore: DataStore<Preferences>,
    private val gson: Gson = Gson(),
) {
    suspend fun loadState(fallback: StreamTubeUiState = StreamTubeUiState()): StreamTubeUiState {
        val raw = dataStore.data.first()[KEY_STREAM_SNAPSHOT] ?: return fallback
        return try {
            val snapshot = gson.fromJson(raw, PersistedStreamTubeSnapshot::class.java)
                ?: return fallback
            fallback.copy(
                subscribedChannelIds = snapshot.subscribedChannelIds.toSet(),
                likedVideoIds = snapshot.likedVideoIds.toSet(),
                watchHistory = snapshot.watchHistory,
                playlists = snapshot.playlists.ifEmpty { fallback.playlists },
            )
        } catch (_: Exception) {
            fallback
        }
    }

    suspend fun saveState(state: StreamTubeUiState) {
        val snapshot = PersistedStreamTubeSnapshot(
            subscribedChannelIds = state.subscribedChannelIds.toList(),
            likedVideoIds = state.likedVideoIds.toList(),
            watchHistory = state.watchHistory.take(MAX_PERSISTED_HISTORY),
            playlists = state.playlists,
        )
        val encoded = gson.toJson(snapshot)
        dataStore.edit { prefs ->
            prefs[KEY_STREAM_SNAPSHOT] = encoded
        }
    }

    companion object {
        private const val MAX_PERSISTED_HISTORY = 50
        private val KEY_STREAM_SNAPSHOT = stringPreferencesKey("streamtube_snapshot_v1")
    }
}
