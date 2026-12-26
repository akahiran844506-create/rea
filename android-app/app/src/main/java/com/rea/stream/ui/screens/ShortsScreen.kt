package com.rea.stream.ui.screens

import android.view.ViewGroup
import android.widget.FrameLayout
import java.util.Locale
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.ExoBufferConfig
import com.rea.stream.model.VideoItem
import com.rea.stream.ui.components.ChannelAvatar
import com.rea.stream.ui.theme.StreamRed
import com.rea.stream.ui.theme.StreamSurfaceElevated

@Composable
fun ShortsScreen(
    shorts: List<VideoItem>,
    likedVideoIds: Set<String>,
    subscribedChannelIds: Set<String>,
    onShortActive: (VideoItem) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleSubscribe: (String) -> Unit,
    onSaveToPlaylist: (VideoItem) -> Unit,
    exoBufferConfig: ExoBufferConfig = DeviceMemoryProfileResolver.resolve(0L, false).exoBufferConfig,
    modifier: Modifier = Modifier,
) {
    if (shorts.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Text("No Shorts available", color = Color.White)
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { shorts.size })
    var isMuted by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.settledPage) {
        shorts.getOrNull(pagerState.settledPage)?.let(onShortActive)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val shortVideo = shorts[page]
            val isActive = pagerState.settledPage == page
            val isLiked = shortVideo.id in likedVideoIds
            val isSubscribed = shortVideo.channelId in subscribedChannelIds

            ShortVideoPage(
                video = shortVideo,
                isActive = isActive,
                isMuted = isMuted,
                isLiked = isLiked,
                isSubscribed = isSubscribed,
                onToggleMute = { isMuted = !isMuted },
                onToggleLike = { onToggleLike(shortVideo.id) },
                onToggleSubscribe = { onToggleSubscribe(shortVideo.channelId) },
                onSaveToPlaylist = { onSaveToPlaylist(shortVideo) },
                exoBufferConfig = exoBufferConfig,
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            color = Color.Black.copy(alpha = 0.45f),
            shape = RoundedCornerShape(20.dp),
        ) {
            Text(
                text = "Shorts",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ShortVideoPage(
    video: VideoItem,
    isActive: Boolean,
    isMuted: Boolean,
    isLiked: Boolean,
    isSubscribed: Boolean,
    onToggleMute: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    exoBufferConfig: ExoBufferConfig,
) {
    val context = LocalContext.current
    var userPaused by remember(video.id) { mutableStateOf(false) }
    var isBuffering by remember(video.id) { mutableStateOf(true) }
    var playbackError by remember(video.id) { mutableStateOf<String?>(null) }
    var retryToken by remember(video.id) { mutableStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(video.bannerStartHex),
                        Color(video.bannerEndHex),
                    ),
                ),
            ),
    ) {
        AsyncImage(
            model = video.thumbnailUrl,
            contentDescription = video.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        if (isActive) {
            val exoPlayer = remember(context, video.id, exoBufferConfig) {
                val loadControl = DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        exoBufferConfig.minBufferMs,
                        exoBufferConfig.maxBufferMs,
                        exoBufferConfig.bufferForPlaybackMs,
                        exoBufferConfig.bufferForPlaybackAfterRebufferMs,
                    )
                    .setTargetBufferBytes(exoBufferConfig.targetBufferBytes)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
                ExoPlayer.Builder(context)
                    .setLoadControl(loadControl)
                    .build()
                    .apply {
                        repeatMode = Player.REPEAT_MODE_ONE
                    }
            }

            DisposableEffect(exoPlayer) {
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        isBuffering = playbackState == Player.STATE_BUFFERING
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        isBuffering = false
                        playbackError = error.localizedMessage ?: "Stream error"
                    }
                }
                exoPlayer.addListener(listener)
                onDispose {
                    exoPlayer.removeListener(listener)
                    exoPlayer.release()
                }
            }

            LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
            }

            LaunchedEffect(video.streamUrl, retryToken) {
                playbackError = null
                isBuffering = true
                userPaused = false
                exoPlayer.setMediaItem(MediaItem.fromUri(video.streamUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }

            LaunchedEffect(userPaused) {
                exoPlayer.playWhenReady = !userPaused
            }

            LaunchedEffect(isMuted) {
                exoPlayer.volume = if (isMuted) 0f else 1f
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        player = exoPlayer
                    }
                },
                update = { playerView ->
                    if (playerView.player !== exoPlayer) {
                        playerView.player = exoPlayer
                    }
                },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { userPaused = !userPaused },
                )
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.25f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
                ),
        )

        if (isActive && isBuffering && playbackError == null) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (userPaused) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume Short",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }
        }

        val err = playbackError
        if (err != null && isActive) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Button(
                    onClick = { retryToken += 1 },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text("Retry")
                }
            }
        }

        IconButton(
            onClick = onToggleMute,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)),
        ) {
            Icon(
                imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (isMuted) "Unmute" else "Mute",
                tint = Color.White,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val displayLikes = video.likesCount + if (isLiked) 1 else 0
            ShortsRailButton(
                icon = Icons.Rounded.ThumbUp,
                label = formatCompactCount(displayLikes),
                tint = if (isLiked) StreamRed else Color.White,
                onClick = onToggleLike,
            )
            ShortsRailButton(
                icon = Icons.AutoMirrored.Rounded.Comment,
                label = formatCompactCount(video.commentsCount),
                tint = Color.White,
                onClick = {},
            )
            ShortsRailButton(
                icon = Icons.Rounded.BookmarkAdd,
                label = "Save",
                tint = Color.White,
                onClick = onSaveToPlaylist,
            )
            ShortsRailButton(
                icon = if (userPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                label = if (userPaused) "Play" else "Pause",
                tint = Color.White,
                onClick = { userPaused = !userPaused },
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.78f)
                .padding(start = 14.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelAvatar(
                    initials = video.channelInitials,
                    avatarUrl = video.channelAvatarUrl,
                    size = 34.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = video.channelName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Button(
                    onClick = onToggleSubscribe,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSubscribed) StreamSurfaceElevated else Color.White,
                        contentColor = if (isSubscribed) Color.White else Color.Black,
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = if (isSubscribed) "Subscribed" else "Subscribe",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = video.title,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ShortsRailButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
        )
    }
}

private fun formatCompactCount(count: Int): String =
    when {
        count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000f)
        count >= 1_000 -> String.format(Locale.US, "%.1fK", count / 1_000f)
        else -> count.toString()
    }
