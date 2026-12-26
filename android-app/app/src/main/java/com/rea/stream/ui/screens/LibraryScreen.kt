package com.rea.stream.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rea.stream.model.PlaylistItem
import com.rea.stream.model.VideoItem
import com.rea.stream.model.WatchHistoryEntry
import com.rea.stream.ui.components.CompactVideoRow
import com.rea.stream.ui.components.VideoThumbnail
import com.rea.stream.ui.theme.StreamOutline
import com.rea.stream.ui.theme.StreamRed
import com.rea.stream.ui.theme.StreamSurface
import com.rea.stream.ui.theme.StreamSurfaceElevated
import com.rea.stream.ui.theme.StreamTextPrimary
import com.rea.stream.ui.theme.StreamTextSecondary

@Composable
fun LibraryScreen(
    historyItems: List<Pair<VideoItem, WatchHistoryEntry>>,
    likedVideos: List<VideoItem>,
    playlists: List<PlaylistItem>,
    resolvePlaylistVideos: (PlaylistItem) -> List<VideoItem>,
    onVideoSelected: (VideoItem) -> Unit,
    onClearHistory: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: (playlistId: String, videoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var openPlaylistId by remember { mutableStateOf<String?>(null) }
    var openLikedVideos by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistTitle by remember { mutableStateOf("") }

    val activePlaylist = openPlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }

    BackHandler(enabled = activePlaylist != null || openLikedVideos) {
        openPlaylistId = null
        openLikedVideos = false
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = StreamSurface,
            titleContentColor = StreamTextPrimary,
            textContentColor = StreamTextPrimary,
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistTitle,
                    onValueChange = { newPlaylistTitle = it },
                    placeholder = { Text("Enter playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newPlaylistTitle.isNotBlank()) {
                            onCreatePlaylist(newPlaylistTitle)
                            newPlaylistTitle = ""
                            showCreateDialog = false
                        }
                    },
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (openLikedVideos) {
        PlaylistDetailView(
            title = "Liked Videos",
            description = "Videos and Shorts you liked",
            videos = likedVideos,
            onBack = { openLikedVideos = false },
            onSelectVideo = onVideoSelected,
            onRemoveVideo = null,
            modifier = modifier,
        )
        return
    }

    if (activePlaylist != null) {
        PlaylistDetailView(
            title = activePlaylist.title,
            description = activePlaylist.description,
            videos = resolvePlaylistVideos(activePlaylist),
            onBack = { openPlaylistId = null },
            onSelectVideo = onVideoSelected,
            onRemoveVideo = { videoId -> onRemoveFromPlaylist(activePlaylist.id, videoId) },
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Text(
                text = "Library",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = StreamTextPrimary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = StreamTextPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "History",
                        style = MaterialTheme.typography.titleMedium,
                        color = StreamTextPrimary,
                    )
                }
                if (historyItems.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Text("Clear")
                    }
                }
            }
        }

        item {
            if (historyItems.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    color = StreamSurface,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = "No watch history yet. Play a video from Home or Shorts to track your progress.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StreamTextSecondary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(historyItems, key = { it.first.id }) { (video, entry) ->
                        HistoryCard(
                            video = video,
                            entry = entry,
                            onClick = { onVideoSelected(video) },
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(
                color = StreamOutline,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = null,
                        tint = StreamTextPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Playlists",
                        style = MaterialTheme.typography.titleMedium,
                        color = StreamTextPrimary,
                    )
                }
                TextButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        item {
            PlaylistRow(
                title = "Liked Videos",
                subtitle = "${likedVideos.size} videos",
                coverVideo = likedVideos.firstOrNull(),
                fallbackIcon = Icons.Rounded.ThumbUp,
                onClick = { openLikedVideos = true },
            )
        }

        items(playlists, key = { it.id }) { playlist ->
            val playlistVideos = resolvePlaylistVideos(playlist)
            PlaylistRow(
                title = playlist.title,
                subtitle = "${playlistVideos.size} videos • ${playlist.description}",
                coverVideo = playlistVideos.firstOrNull(),
                fallbackIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                onClick = { openPlaylistId = playlist.id },
            )
        }
    }
}

@Composable
private fun HistoryCard(
    video: VideoItem,
    entry: WatchHistoryEntry,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(172.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp)),
        ) {
            VideoThumbnail(
                video = video,
                showPlayIcon = false,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.25f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(entry.progressFraction.coerceIn(0.05f, 1f))
                        .fillMaxHeight()
                        .background(StreamRed),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = video.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = StreamTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${video.channelName} • ${entry.watchedAtLabel}",
            style = MaterialTheme.typography.labelMedium,
            color = StreamTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistRow(
    title: String,
    subtitle: String,
    coverVideo: VideoItem?,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(116.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(StreamSurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (coverVideo != null) {
                VideoThumbnail(
                    video = coverVideo,
                    showPlayIcon = false,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = StreamTextSecondary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = StreamTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = StreamTextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun PlaylistDetailView(
    title: String,
    description: String,
    videos: List<VideoItem>,
    onBack: () -> Unit,
    onSelectVideo: (VideoItem) -> Unit,
    onRemoveVideo: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Library",
                    tint = StreamTextPrimary,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = StreamTextPrimary,
                )
                Text(
                    text = "${videos.size} videos • $description",
                    style = MaterialTheme.typography.labelMedium,
                    color = StreamTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        HorizontalDivider(color = StreamOutline)

        if (videos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No videos in this playlist yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StreamTextSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(videos, key = { it.id }) { video ->
                    CompactVideoRow(
                        video = video,
                        onClick = { onSelectVideo(video) },
                        trailingAction = if (onRemoveVideo != null) {
                            {
                                IconButton(onClick = { onRemoveVideo(video.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove from playlist",
                                        tint = StreamTextSecondary,
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}
