package com.rea.stream

import com.rea.stream.data.SampleVideoCatalog
import com.rea.stream.model.VideoCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleVideoCatalogTest {
    @Test
    fun videosAndShortsHaveUniqueIdsAndHttpsMediaUrls() {
        val all = SampleVideoCatalog.allPlayableItems
        assertTrue(SampleVideoCatalog.videos.isNotEmpty())
        assertTrue(SampleVideoCatalog.shorts.isNotEmpty())
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(all.all { it.streamUrl.startsWith("https://") })
        assertTrue(all.all { it.thumbnailUrl.startsWith("https://") })
    }

    @Test
    fun allVideosReferenceDeclaredChannels() {
        val channelIds = SampleVideoCatalog.channels.map { it.id }.toSet()
        assertTrue(SampleVideoCatalog.allPlayableItems.all { it.channelId in channelIds })
    }

    @Test
    fun filterVideosAppliesCategoryAndSearchQuery() {
        val animationMatches = SampleVideoCatalog.filterVideos(
            source = SampleVideoCatalog.videos,
            category = VideoCategory.ANIMATION,
            query = "sintel",
        )
        assertEquals(1, animationMatches.size)
        assertEquals("sintel-trailer", animationMatches.first().id)
    }

    @Test
    fun filterVideosMatchesChannelNameCaseInsensitively() {
        val matches = SampleVideoCatalog.filterVideos(
            source = SampleVideoCatalog.videos,
            category = VideoCategory.ALL,
            query = "adaptive media",
        )
        assertEquals(1, matches.size)
        assertEquals("bipbop-hls", matches.first().id)
    }
}
