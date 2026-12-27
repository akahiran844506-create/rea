package com.rea.stream.data

import com.rea.stream.state.StreamTubeUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class StreamTubeRepository(
    private val store: StreamTubePreferencesStore,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(StreamTubeUiState())
    val state: StateFlow<StreamTubeUiState> = _state.asStateFlow()
    private var loaded = false

    suspend fun ensureLoaded(): StreamTubeUiState =
        mutex.withLock {
            if (!loaded) {
                _state.value = store.loadState(_state.value)
                loaded = true
            }
            _state.value
        }

    suspend fun update(transform: (StreamTubeUiState) -> StreamTubeUiState): StreamTubeUiState =
        mutex.withLock {
            if (!loaded) {
                _state.value = store.loadState(_state.value)
                loaded = true
            }
            val next = transform(_state.value)
            _state.value = next
            store.saveState(next)
            next
        }
}
