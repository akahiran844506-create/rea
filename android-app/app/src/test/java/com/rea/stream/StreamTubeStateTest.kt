package com.rea.stream

import com.rea.stream.state.StreamTubeStateReducer
import com.rea.stream.state.StreamTubeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamTubeStateTest {
    @Test
    fun recordWatchMovesWatchedVideoToTopWithoutDuplicates() {
        val initial = StreamTubeUiState()
        val updated = StreamTubeStateReducer.recordWatch(initial, "tears-dash", progressFraction = 0.42f)

        assertEquals("tears-dash", updated.watchHistory.first().videoId)
        assertEquals(0.42f, updated.watchHistory.first().progressFraction, 0.001f)
        assertEquals(1, updated.watchHistory.count { it.videoId == "tears-dash" })
    }

    @Test
    fun clearHistoryEmptiesWatchHistory() {
        val updated = StreamTubeStateReducer.clearHistory(StreamTubeUiState())
        assertTrue(updated.watchHistory.isEmpty())
    }

    @Test
    fun toggleSubscriptionUpdatesSubscribedChannelsAndFeed() {
        val initial = StreamTubeUiState()
        val withNature = StreamTubeStateReducer.toggleSubscription(initial, "nature-reels")
        assertTrue("nature-reels" in withNature.subscribedChannelIds)
        assertTrue(withNature.subscriptionFeedVideos("nature-reels").isNotEmpty())

        val removed = StreamTubeStateReducer.toggleSubscription(withNature, "nature-reels")
        assertFalse("nature-reels" in removed.subscribedChannelIds)
        assertTrue(removed.subscriptionFeedVideos("nature-reels").isEmpty())
    }

    @Test
    fun toggleLikeAndPlaylistOperationsUpdateState() {
        val initial = StreamTubeUiState()
        val liked = StreamTubeStateReducer.toggleLike(initial, "sintel-trailer")
        assertTrue("sintel-trailer" in liked.likedVideoIds)

        val unliked = StreamTubeStateReducer.toggleLike(liked, "sintel-trailer")
        assertFalse("sintel-trailer" in unliked.likedVideoIds)

        val addedToWatchLater = StreamTubeStateReducer.toggleVideoInPlaylist(
            unliked,
            playlistId = "watch-later",
            videoId = "sintel-trailer",
        )
        val watchLater = addedToWatchLater.playlists.first { it.id == "watch-later" }
        assertTrue("sintel-trailer" in watchLater.videoIds)

        val withNewPlaylist = StreamTubeStateReducer.createPlaylist(
            addedToWatchLater,
            title = "Weekend Queue",
            initialVideoId = "bbb-hls",
        )
        val created = withNewPlaylist.playlists.last()
        assertEquals("Weekend Queue", created.title)
        assertEquals(listOf("bbb-hls"), created.videoIds)
    }
}
