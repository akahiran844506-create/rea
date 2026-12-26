package com.rea.stream.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.ExoBufferConfig
import com.rea.stream.model.VideoItem
import com.rea.stream.ui.components.ChannelAvatar
import com.rea.stream.ui.components.CompactVideoRow
import com.rea.stream.ui.player.Media3VideoPlayer
import com.rea.stream.ui.theme.StreamOutline
import com.rea.stream.ui.theme.StreamRed
import com.rea.stream.ui.theme.StreamSurface
import com.rea.stream.ui.theme.StreamSurfaceElevated
import com.rea.stream.ui.theme.StreamTextPrimary
import com.rea.stream.ui.theme.StreamTextSecondary

private val SPEED_OPTIONS = listOf(1.0f, 1.25f, 1.5f, 2.0f)

@Composable
fun WatchScreen(
    video: VideoItem,
    upNextVideos: List<VideoItem>,
    isLiked: Boolean,
    isSubscribed: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    onProgressObserved: (Float) -> Unit,
    onBack: () -> Unit,
    onSelectVideo: (VideoItem) -> Unit,
    exoBufferConfig: ExoBufferConfig = DeviceMemoryProfileResolver.resolve(0L, false).exoBufferConfig,
    modifier: Modifier = Modifier,
) {
    var playbackSpeed by remember { mutableStateOf(1.0f) }
    var descriptionExpanded by remember(video.id) { mutableStateOf(false) }

    val context = LocalContext.current
    val view = LocalView.current

    LaunchedEffect(isFullscreen) {
        val activity = context.findActivity() ?: return@LaunchedEffect
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullscreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val activity = context.findActivity() ?: return@onDispose
            val controller = WindowCompat.getInsetsController(activity.window, view)
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            },
        ) {
            Media3VideoPlayer(
                streamUrl = video.streamUrl,
                playbackSpeed = playbackSpeed,
                isFullscreen = isFullscreen,
                onToggleFullscreen = onToggleFullscreen,
                onProgressObserved = onProgressObserved,
                exoBufferConfig = exoBufferConfig,
                modifier = Modifier.fillMaxSize(),
            )
            IconButton(
                onClick = if (isFullscreen) onToggleFullscreen else onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = if (isFullscreen) "Exit full screen" else "Back to feed",
                    tint = Color.White,
                )
            }
        }

        if (!isFullscreen) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = video.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = StreamTextPrimary,
                        )
                        Text(
                            text = "${video.viewsLabel} • ${video.publishedLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StreamTextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            ChannelAvatar(
                                initials = video.channelInitials,
                                avatarUrl = video.channelAvatarUrl,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = video.channelName,
                                style = MaterialTheme.typography.titleMedium,
                                color = StreamTextPrimary,
                            )
                        }
                        Button(
                            onClick = onToggleSubscribe,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSubscribed) StreamSurfaceElevated else StreamTextPrimary,
                                contentColor = if (isSubscribed) StreamTextPrimary else Color.Black,
                            ),
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Text(if (isSubscribed) "Subscribed" else "Subscribe")
                        }
                    }
                }

                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            val totalLikes = video.likesCount + if (isLiked) 1 else 0
                            WatchActionPill(
                                icon = Icons.Rounded.ThumbUp,
                                label = if (isLiked) "$totalLikes" else "Like",
                                highlighted = isLiked,
                                onClick = onToggleLike,
                            )
                        }
                        item {
                            WatchActionPill(
                                icon = Icons.Rounded.BookmarkAdd,
                                label = "Save",
                                highlighted = false,
                                onClick = onSaveToPlaylist,
                            )
                        }
                        item {
                            WatchActionPill(
                                icon = Icons.Rounded.Speed,
                                label = "${playbackSpeed}x",
                                highlighted = playbackSpeed != 1.0f,
                                onClick = {
                                    val nextIndex =
                                        (SPEED_OPTIONS.indexOf(playbackSpeed) + 1) % SPEED_OPTIONS.size
                                    playbackSpeed = SPEED_OPTIONS[nextIndex]
                                },
                            )
                        }
                        item {
                            WatchActionPill(
                                icon = Icons.Rounded.Fullscreen,
                                label = "Full screen",
                                highlighted = false,
                                onClick = onToggleFullscreen,
                            )
                        }
                    }
                }

                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clickable { descriptionExpanded = !descriptionExpanded },
                        color = StreamSurface,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = if (descriptionExpanded) {
                                    video.description
                                } else {
                                    "${video.description.take(96)}..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = StreamTextPrimary,
                            )
                            Text(
                                text = if (descriptionExpanded) "Show less" else "More",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = StreamTextSecondary,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }

                item {
                    HorizontalDivider(
                        color = StreamOutline,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                    Text(
                        text = "Up Next",
                        style = MaterialTheme.typography.titleMedium,
                        color = StreamTextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }

                items(upNextVideos, key = { it.id }) { nextVideo ->
                    CompactVideoRow(
                        video = nextVideo,
                        onClick = { onSelectVideo(nextVideo) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (highlighted) StreamRed.copy(alpha = 0.25f) else StreamSurfaceElevated,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) StreamRed else StreamTextPrimary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = StreamTextPrimary,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
