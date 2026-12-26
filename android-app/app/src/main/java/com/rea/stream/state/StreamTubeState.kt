package com.rea.stream.state

import com.rea.stream.data.SampleVideoCatalog
import com.rea.stream.model.ChannelItem
import com.rea.stream.model.PlaylistItem
import com.rea.stream.model.VideoItem
import com.rea.stream.model.WatchHistoryEntry

data class StreamTubeUiState(
    val videos: List<VideoItem> = SampleVideoCatalog.videos,
    val shorts: List<VideoItem> = SampleVideoCatalog.shorts,
    val channels: List<ChannelItem> = SampleVideoCatalog.channels,
    val subscribedChannelIds: Set<String> = SampleVideoCatalog.defaultSubscribedChannelIds,
    val likedVideoIds: Set<String> = setOf("bbb-hls"),
    val watchHistory: List<WatchHistoryEntry> = SampleVideoCatalog.initialWatchHistory,
    val playlists: List<PlaylistItem> = SampleVideoCatalog.initialPlaylists,
) {
    private val allVideosById: Map<String, VideoItem> =
        (videos + shorts).associateBy { it.id }

    fun findVideoById(videoId: String): VideoItem? = allVideosById[videoId]

    fun subscribedChannels(): List<ChannelItem> =
        channels.filter { it.id in subscribedChannelIds }

    fun subscriptionFeedVideos(selectedChannelId: String?): List<VideoItem> {
        val allowed = if (selectedChannelId == null) {
            subscribedChannelIds
        } else {
            setOf(selectedChannelId).intersect(subscribedChannelIds)
        }
        return videos.filter { it.channelId in allowed }
    }

    fun historyVideos(): List<Pair<VideoItem, WatchHistoryEntry>> =
        watchHistory.mapNotNull { entry ->
            allVideosById[entry.videoId]?.let { video -> video to entry }
        }

    fun playlistVideos(playlist: PlaylistItem): List<VideoItem> =
        playlist.videoIds.mapNotNull { allVideosById[it] }

    fun likedVideos(): List<VideoItem> =
        likedVideoIds.mapNotNull { allVideosById[it] }
}

object StreamTubeStateReducer {
    fun recordWatch(
        state: StreamTubeUiState,
        videoId: String,
        progressFraction: Float = 0.15f,
    ): StreamTubeUiState {
        if (state.findVideoById(videoId) == null) return state
        val clamped = progressFraction.coerceIn(0.05f, 1.0f)
        val updatedEntry = WatchHistoryEntry(
            videoId = videoId,
            watchedAtLabel = "Just now",
            progressFraction = clamped,
        )
        val remaining = state.watchHistory.filterNot { it.videoId == videoId }
        return state.copy(watchHistory = listOf(updatedEntry) + remaining)
    }

    fun clearHistory(state: StreamTubeUiState): StreamTubeUiState =
        state.copy(watchHistory = emptyList())

    fun toggleSubscription(
        state: StreamTubeUiState,
        channelId: String,
    ): StreamTubeUiState {
        val next = if (channelId in state.subscribedChannelIds) {
            state.subscribedChannelIds - channelId
        } else {
            state.subscribedChannelIds + channelId
        }
        return state.copy(subscribedChannelIds = next)
    }

    fun toggleLike(
        state: StreamTubeUiState,
        videoId: String,
    ): StreamTubeUiState {
        val next = if (videoId in state.likedVideoIds) {
            state.likedVideoIds - videoId
        } else {
            state.likedVideoIds + videoId
        }
        return state.copy(likedVideoIds = next)
    }

    fun toggleVideoInPlaylist(
        state: StreamTubeUiState,
        playlistId: String,
        videoId: String,
    ): StreamTubeUiState {
        if (state.findVideoById(videoId) == null) return state
        val updatedPlaylists = state.playlists.map { playlist ->
            if (playlist.id != playlistId) {
                playlist
            } else {
                val updatedIds = if (videoId in playlist.videoIds) {
                    playlist.videoIds - videoId
                } else {
                    listOf(videoId) + playlist.videoIds
                }
                playlist.copy(videoIds = updatedIds)
            }
        }
        return state.copy(playlists = updatedPlaylists)
    }

    fun createPlaylist(
        state: StreamTubeUiState,
        title: String,
        initialVideoId: String? = null,
    ): StreamTubeUiState {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return state
        val slug = cleanTitle.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val uniqueId = "pl-${slug.ifEmpty { "custom" }}-${state.playlists.size + 1}"
        val initialIds = if (initialVideoId != null && state.findVideoById(initialVideoId) != null) {
            listOf(initialVideoId)
        } else {
            emptyList()
        }
        val newPlaylist = PlaylistItem(
            id = uniqueId,
            title = cleanTitle,
            description = "Custom saved playlist",
            videoIds = initialIds,
            isSystemDefault = false,
        )
        return state.copy(playlists = state.playlists + newPlaylist)
    }
}
