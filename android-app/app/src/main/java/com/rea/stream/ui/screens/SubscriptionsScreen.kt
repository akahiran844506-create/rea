package com.rea.stream.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import com.rea.stream.model.ChannelItem
import com.rea.stream.model.VideoItem
import com.rea.stream.ui.components.ChannelAvatar
import com.rea.stream.ui.components.VideoCard
import com.rea.stream.ui.theme.StreamOutline
import com.rea.stream.ui.theme.StreamSurface
import com.rea.stream.ui.theme.StreamSurfaceElevated
import com.rea.stream.ui.theme.StreamTextPrimary
import com.rea.stream.ui.theme.StreamTextSecondary

@Composable
fun SubscriptionsScreen(
    allChannels: List<ChannelItem>,
    subscribedChannels: List<ChannelItem>,
    subscribedChannelIds: Set<String>,
    selectedChannelId: String?,
    feedVideos: List<VideoItem>,
    onSelectChannelFilter: (String?) -> Unit,
    onToggleSubscription: (String) -> Unit,
    onVideoSelected: (VideoItem) -> Unit,
    onSaveToPlaylist: (VideoItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var manageMode by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Subscriptions",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = StreamTextPrimary,
            )
            TextButton(onClick = { manageMode = !manageMode }) {
                Text(if (manageMode) "Done" else "All channels")
            }
        }

        if (manageMode) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(allChannels, key = { it.id }) { channel ->
                    val subscribed = channel.id in subscribedChannelIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelAvatar(
                            initials = channel.initials,
                            avatarUrl = channel.avatarUrl,
                            size = 44.dp,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channel.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = StreamTextPrimary,
                            )
                            Text(
                                text = "${channel.handle} • ${channel.subscribersLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = StreamTextSecondary,
                            )
                        }
                        Button(
                            onClick = { onToggleSubscription(channel.id) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (subscribed) StreamSurfaceElevated else StreamTextPrimary,
                                contentColor = if (subscribed) StreamTextPrimary else Color.Black,
                            ),
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Text(if (subscribed) "Subscribed" else "Subscribe")
                        }
                    }
                }
            }
            return
        }

        if (subscribedChannels.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                item {
                    val allSelected = selectedChannelId == null
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(56.dp)
                            .clickable { onSelectChannelFilter(null) },
                    ) {
                        Surface(
                            modifier = Modifier.size(52.dp),
                            shape = CircleShape,
                            color = if (allSelected) StreamTextPrimary else StreamSurfaceElevated,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "All",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (allSelected) Color.Black else StreamTextPrimary,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "All",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (allSelected) StreamTextPrimary else StreamTextSecondary,
                            maxLines = 1,
                        )
                    }
                }

                items(subscribedChannels, key = { it.id }) { channel ->
                    val selected = channel.id == selectedChannelId
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(64.dp)
                            .clickable {
                                onSelectChannelFilter(if (selected) null else channel.id)
                            },
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            ChannelAvatar(
                                initials = channel.initials,
                                avatarUrl = channel.avatarUrl,
                                size = 52.dp,
                                modifier = if (selected) {
                                    Modifier.border(2.dp, StreamTextPrimary, CircleShape)
                                } else {
                                    Modifier
                                },
                            )
                            if (channel.hasNewUploads) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF3EA6FF))
                                        .border(2.dp, StreamSurface, CircleShape),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) StreamTextPrimary else StreamTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(color = StreamOutline)
        }

        if (feedVideos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (subscribedChannels.isEmpty()) "No subscriptions yet" else "No uploads for this channel",
                        style = MaterialTheme.typography.titleMedium,
                        color = StreamTextPrimary,
                    )
                    Text(
                        text = "Tap All channels to subscribe to featured creators.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StreamTextSecondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Button(
                        onClick = { manageMode = true },
                        modifier = Modifier.padding(top = 14.dp),
                    ) {
                        Text("Browse channels")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            ) {
                items(feedVideos, key = { it.id }) { video ->
                    VideoCard(
                        video = video,
                        onClick = { onVideoSelected(video) },
                        onMoreClick = { onSaveToPlaylist(video) },
                    )
                }
            }
        }
    }
}
