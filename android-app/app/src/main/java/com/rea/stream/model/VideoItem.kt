package com.rea.stream.model

enum class VideoCategory(val label: String) {
    ALL("All"),
    STREAMS("HLS & DASH"),
    ANIMATION("Animation"),
    TECH("Tech"),
    NATURE("Nature"),
}

data class ChannelItem(
    val id: String,
    val name: String,
    val handle: String,
    val initials: String,
    val avatarUrl: String,
    val subscribersLabel: String,
    val bannerColorHex: Long,
    val isVerified: Boolean = true,
    val hasNewUploads: Boolean = false,
)

data class VideoItem(
    val id: String,
    val title: String,
    val channelId: String,
    val channelName: String,
    val channelInitials: String,
    val channelAvatarUrl: String,
    val thumbnailUrl: String,
    val viewsLabel: String,
    val publishedLabel: String,
    val durationLabel: String,
    val description: String,
    val streamUrl: String,
    val category: VideoCategory,
    val bannerStartHex: Long,
    val bannerEndHex: Long,
    val streamBadge: String? = null,
    val isShort: Boolean = false,
    val likesCount: Int = 1200,
    val commentsCount: Int = 48,
)

data class WatchHistoryEntry(
    val videoId: String,
    val watchedAtLabel: String,
    val progressFraction: Float,
)

data class PlaylistItem(
    val id: String,
    val title: String,
    val description: String,
    val videoIds: List<String>,
    val isSystemDefault: Boolean = false,
)
