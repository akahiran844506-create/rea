package com.rea.stream

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rea.ReaApplication
import com.rea.agent.ui.AgentChatScreen
import com.rea.agent.ui.AgentChatViewModel
import com.rea.agent.ui.AgentConfigScreen
import com.rea.agent.ui.AgentConfigViewModel
import com.rea.agent.ui.GrokColors
import com.rea.agent.voice.AndroidVoiceController
import com.rea.stream.data.SampleVideoCatalog
import com.rea.stream.model.VideoCategory
import com.rea.stream.model.VideoItem
import com.rea.stream.state.StreamTubeStateReducer
import com.rea.stream.state.StreamTubeUiState
import com.rea.stream.ui.components.SaveToPlaylistSheet
import com.rea.stream.ui.screens.HomeScreen
import com.rea.stream.ui.screens.LibraryScreen
import com.rea.stream.ui.screens.ShortsScreen
import com.rea.stream.ui.screens.SubscriptionsScreen
import com.rea.stream.ui.screens.WatchScreen
import com.rea.stream.ui.theme.StreamBackground
import com.rea.stream.ui.theme.StreamOutline
import com.rea.stream.ui.theme.StreamSurface
import com.rea.stream.ui.theme.StreamTextPrimary
import com.rea.stream.ui.theme.StreamTextSecondary
import com.rea.stream.ui.theme.StreamTubeTheme
import kotlinx.coroutines.launch

private enum class AppTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home),
    SHORTS("Shorts", Icons.Rounded.Whatshot, Icons.Outlined.Whatshot),
    SUBSCRIPTIONS("Subscriptions", Icons.Rounded.Subscriptions, Icons.Outlined.Subscriptions),
    LIBRARY("Library", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    AGENT("Agent", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            StreamTubeTheme {
                StreamTubeApp()
            }
        }
    }
}

@Composable
private fun StreamTubeApp() {
    val application = LocalContext.current.applicationContext as ReaApplication
    val coroutineScope = rememberCoroutineScope()
    val agentConfigViewModel: AgentConfigViewModel = viewModel(
        factory = remember(application) {
            AgentConfigViewModel.Factory(
                preferencesRepository = application.agentPreferencesRepository,
                keyVault = application.apiKeyVault,
                connectionVerifier = application.connectionVerifier,
                resolveMemoryBudget = application::currentMemoryBudget,
            )
        },
    )
    val agentChatViewModel: AgentChatViewModel = viewModel(
        factory = remember(application) {
            AgentChatViewModel.Factory(
                preferencesRepository = application.agentPreferencesRepository,
                keyVault = application.apiKeyVault,
                historyRepository = application.chatHistoryRepository,
                turnRunner = application.agentTurnRunner,
                voiceEngine = AndroidVoiceController(application),
                resolveMemoryBudget = application::currentMemoryBudget,
            )
        },
    )
    val agentUiState by agentConfigViewModel.uiState.collectAsStateWithLifecycle()
    val exoBufferConfig = agentUiState.memoryBudget.exoBufferConfig
    val appState by application.streamTubeRepository.state.collectAsStateWithLifecycle()

    var activeTabName by rememberSaveable { mutableStateOf(AppTab.HOME.name) }
    var showAgentSettings by rememberSaveable { mutableStateOf(false) }
    var selectedVideoId by rememberSaveable { mutableStateOf<String?>(null) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var selectedCategoryName by rememberSaveable { mutableStateOf(VideoCategory.ALL.name) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedSubChannelId by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistTargetVideoId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(application) {
        application.streamTubeRepository.ensureLoaded()
    }

    val mutateStreamState: ((StreamTubeUiState) -> StreamTubeUiState) -> Unit = { transform ->
        coroutineScope.launch {
            application.streamTubeRepository.update(transform)
        }
    }

    val activeTab = AppTab.entries.firstOrNull { it.name == activeTabName } ?: AppTab.HOME
    val selectedCategory = VideoCategory.valueOf(selectedCategoryName)
    val activeVideo = selectedVideoId?.let { appState.findVideoById(it) }

    val openVideo: (VideoItem) -> Unit = { video ->
        mutateStreamState { StreamTubeStateReducer.recordWatch(it, video.id, progressFraction = 0.1f) }
        selectedVideoId = video.id
        isFullscreen = false
    }

    BackHandler(enabled = activeVideo != null) {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            selectedVideoId = null
        }
    }

    BackHandler(enabled = activeVideo == null && activeTab == AppTab.AGENT && showAgentSettings) {
        showAgentSettings = false
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = if (activeTab == AppTab.AGENT && activeVideo == null) {
            GrokColors.Background
        } else {
            StreamBackground
        },
        bottomBar = {
            if (activeVideo == null) {
                Column {
                    HorizontalDivider(
                        color = if (activeTab == AppTab.AGENT) GrokColors.Border else StreamOutline,
                    )
                    NavigationBar(
                        containerColor = if (activeTab == AppTab.AGENT) {
                            GrokColors.Surface
                        } else {
                            StreamSurface
                        },
                    ) {
                        AppTab.entries.forEach { tab ->
                            val isSelected = activeTab == tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { activeTabName = tab.name },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = StreamTextPrimary,
                                    selectedTextColor = StreamTextPrimary,
                                    unselectedIconColor = StreamTextSecondary,
                                    unselectedTextColor = StreamTextSecondary,
                                    indicatorColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        if (activeVideo != null) {
            val upNext = appState.videos.filter { it.id != activeVideo.id }
            WatchScreen(
                video = activeVideo,
                upNextVideos = upNext,
                isLiked = activeVideo.id in appState.likedVideoIds,
                isSubscribed = activeVideo.channelId in appState.subscribedChannelIds,
                isFullscreen = isFullscreen,
                onToggleFullscreen = { isFullscreen = !isFullscreen },
                onToggleLike = {
                    mutateStreamState { StreamTubeStateReducer.toggleLike(it, activeVideo.id) }
                },
                onToggleSubscribe = {
                    mutateStreamState { StreamTubeStateReducer.toggleSubscription(it, activeVideo.channelId) }
                },
                onSaveToPlaylist = { playlistTargetVideoId = activeVideo.id },
                onProgressObserved = { fraction ->
                    mutateStreamState { StreamTubeStateReducer.recordWatch(it, activeVideo.id, fraction) }
                },
                onBack = {
                    isFullscreen = false
                    selectedVideoId = null
                },
                onSelectVideo = openVideo,
                exoBufferConfig = exoBufferConfig,
                modifier = if (isFullscreen) Modifier.fillMaxSize() else Modifier.padding(innerPadding),
            )
        } else {
            when (activeTab) {
                AppTab.HOME -> {
                    val filtered = SampleVideoCatalog.filterVideos(
                        source = appState.videos,
                        category = selectedCategory,
                        query = searchQuery,
                    )
                    HomeScreen(
                        videos = filtered,
                        selectedCategory = selectedCategory,
                        searchQuery = searchQuery,
                        onCategorySelected = { selectedCategoryName = it.name },
                        onSearchQueryChanged = { searchQuery = it },
                        onVideoSelected = openVideo,
                        onSaveToPlaylist = { playlistTargetVideoId = it.id },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                AppTab.SHORTS -> {
                    ShortsScreen(
                        shorts = appState.shorts,
                        likedVideoIds = appState.likedVideoIds,
                        subscribedChannelIds = appState.subscribedChannelIds,
                        onShortActive = { shortVideo ->
                            mutateStreamState {
                                StreamTubeStateReducer.recordWatch(
                                    it,
                                    shortVideo.id,
                                    progressFraction = 0.5f,
                                )
                            }
                        },
                        onToggleLike = { id ->
                            mutateStreamState { StreamTubeStateReducer.toggleLike(it, id) }
                        },
                        onToggleSubscribe = { channelId ->
                            mutateStreamState { StreamTubeStateReducer.toggleSubscription(it, channelId) }
                        },
                        onSaveToPlaylist = { playlistTargetVideoId = it.id },
                        exoBufferConfig = exoBufferConfig,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                AppTab.SUBSCRIPTIONS -> {
                    val subscribed = appState.subscribedChannels()
                    val effectiveChannelId = selectedSubChannelId?.takeIf { id ->
                        subscribed.any { it.id == id }
                    }
                    SubscriptionsScreen(
                        allChannels = appState.channels,
                        subscribedChannels = subscribed,
                        subscribedChannelIds = appState.subscribedChannelIds,
                        selectedChannelId = effectiveChannelId,
                        feedVideos = appState.subscriptionFeedVideos(effectiveChannelId),
                        onSelectChannelFilter = { selectedSubChannelId = it },
                        onToggleSubscription = { channelId ->
                            mutateStreamState { StreamTubeStateReducer.toggleSubscription(it, channelId) }
                        },
                        onVideoSelected = openVideo,
                        onSaveToPlaylist = { playlistTargetVideoId = it.id },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                AppTab.LIBRARY -> {
                    LibraryScreen(
                        historyItems = appState.historyVideos(),
                        likedVideos = appState.likedVideos(),
                        playlists = appState.playlists,
                        resolvePlaylistVideos = { playlist -> appState.playlistVideos(playlist) },
                        onVideoSelected = openVideo,
                        onClearHistory = {
                            mutateStreamState { StreamTubeStateReducer.clearHistory(it) }
                        },
                        onCreatePlaylist = { title ->
                            mutateStreamState { StreamTubeStateReducer.createPlaylist(it, title) }
                        },
                        onRemoveFromPlaylist = { playlistId, videoId ->
                            mutateStreamState {
                                StreamTubeStateReducer.toggleVideoInPlaylist(
                                    it,
                                    playlistId,
                                    videoId,
                                )
                            }
                        },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                AppTab.AGENT -> {
                    if (showAgentSettings) {
                        AgentConfigScreen(
                            viewModel = agentConfigViewModel,
                            onNavigateBack = { showAgentSettings = false },
                            modifier = Modifier.padding(innerPadding),
                        )
                    } else {
                        AgentChatScreen(
                            viewModel = agentChatViewModel,
                            onOpenSettings = { showAgentSettings = true },
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                }
            }
        }
    }

    val targetVideo = playlistTargetVideoId?.let { appState.findVideoById(it) }
    if (targetVideo != null) {
        SaveToPlaylistSheet(
            video = targetVideo,
            playlists = appState.playlists,
            onTogglePlaylist = { playlistId ->
                mutateStreamState {
                    StreamTubeStateReducer.toggleVideoInPlaylist(
                        it,
                        playlistId,
                        targetVideo.id,
                    )
                }
            },
            onCreatePlaylist = { title ->
                mutateStreamState {
                    StreamTubeStateReducer.createPlaylist(
                        it,
                        title,
                        initialVideoId = targetVideo.id,
                    )
                }
            },
            onDismiss = { playlistTargetVideoId = null },
        )
    }
}
