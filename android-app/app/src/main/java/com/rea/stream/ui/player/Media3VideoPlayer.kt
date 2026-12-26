package com.rea.stream.ui.player

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.ExoBufferConfig
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun Media3VideoPlayer(
    streamUrl: String,
    playbackSpeed: Float,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onProgressObserved: (Float) -> Unit = {},
    exoBufferConfig: ExoBufferConfig = DeviceMemoryProfileResolver.resolve(0L, false).exoBufferConfig,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var isBuffering by remember { mutableStateOf(true) }
    var playbackError by remember(streamUrl) { mutableStateOf<String?>(null) }
    var retryToken by remember { mutableStateOf(0) }
    val latestOnToggleFullscreen by rememberUpdatedState(onToggleFullscreen)
    val latestOnProgress by rememberUpdatedState(onProgressObserved)

    val exoPlayer = remember(context, exoBufferConfig) {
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
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playbackError = error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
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

    LaunchedEffect(streamUrl, retryToken) {
        playbackError = null
        isBuffering = true
        exoPlayer.setMediaItem(MediaItem.fromUri(streamUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    LaunchedEffect(exoPlayer, streamUrl) {
        while (true) {
            delay(2_000L)
            val duration = exoPlayer.duration
            if (duration > 0L) {
                val fraction = (exoPlayer.currentPosition.toFloat() / duration.toFloat()).coerceIn(0.05f, 1f)
                latestOnProgress(fraction)
            }
        }
    }

    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    useController = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setFullscreenButtonClickListener {
                        latestOnToggleFullscreen()
                    }
                    setFullscreenButtonState(isFullscreen)
                    player = exoPlayer
                }
            },
            update = { playerView ->
                if (playerView.player !== exoPlayer) {
                    playerView.player = exoPlayer
                }
                playerView.setFullscreenButtonState(isFullscreen)
            },
        )

        IconButton(
            onClick = onToggleFullscreen,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
        ) {
            Icon(
                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = if (isFullscreen) "Exit full screen" else "Enter full screen",
                tint = Color.White,
            )
        }

        if (isBuffering && playbackError == null) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }

        val errorText = playbackError
        if (errorText != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
                Button(
                    onClick = { retryToken += 1 },
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Text("Retry stream")
                }
            }
        }
    }
}
