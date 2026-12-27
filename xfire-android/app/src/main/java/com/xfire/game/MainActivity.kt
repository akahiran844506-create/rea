package com.xfire.game

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xfire.game.engine.gles.SceneRenderMode
import com.xfire.game.engine.gles.XFireGLSurfaceView
import com.xfire.game.engine.gles.XFireRenderer
import com.xfire.game.ui.GameCoordinatorViewModel
import com.xfire.game.ui.GameDestination
import com.xfire.game.ui.hud.BattleRoyaleHud
import com.xfire.game.ui.screens.ArmoryScreen
import com.xfire.game.ui.screens.LoadingScreen
import com.xfire.game.ui.screens.LobbyScreen
import com.xfire.game.ui.screens.MainMenuScreen
import com.xfire.game.ui.screens.MissionsAndRewardsScreen
import com.xfire.game.ui.screens.OperativesScreen
import com.xfire.game.ui.screens.ProfileAndSettingsScreen
import com.xfire.game.ui.theme.XFireColors
import com.xfire.game.ui.theme.XFireTheme

class MainActivity : ComponentActivity() {
    private var glSurfaceViewRef: XFireGLSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
        )
        hideSystemBars()
        setContent {
            XFireTheme {
                XFireRootHost(onSurfaceCreated = { glSurfaceViewRef = it })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        glSurfaceViewRef?.onResume()
        (application as XFireApplication).audioEngine.onResume()
    }

    override fun onPause() {
        super.onPause()
        glSurfaceViewRef?.onPause()
        (application as XFireApplication).audioEngine.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
fun XFireRootHost(
    onSurfaceCreated: (XFireGLSurfaceView) -> Unit = {},
    enableGlSurface: Boolean = true,
) {
    val context = LocalContext.current
    val app = context.applicationContext as XFireApplication
    val viewModel: GameCoordinatorViewModel = viewModel(
        factory = remember(app) { GameCoordinatorViewModel.Factory(app) },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val renderer = remember(app) {
        XFireRenderer(
            world = app.islandWorld,
            performanceMonitor = app.performanceMonitor,
            onHudUpdated = { snapshot -> viewModel.onHudSnapshotFromRenderer(snapshot) },
            onAudioCues = { cues -> app.audioEngine.handleMatchCues(cues) },
            onPerfUpdated = { perf -> viewModel.onPerfSnapshotFromRenderer(perf) },
            onRendererError = { msg -> viewModel.showToast(msg) },
        )
    }

    val glView = remember(context, renderer, enableGlSurface) {
        if (enableGlSurface) {
            XFireGLSurfaceView(context, renderer).also(onSurfaceCreated)
        } else {
            null
        }
    }

    LaunchedEffect(state.settings, state.destination, state.progression) {
        renderer.updateSettings(state.settings)
        renderer.updateLobbyPreview(viewModel.currentLobbyPreviewConfig())
        val renderMode = viewModel.sceneRenderMode()
        renderer.setSceneMode(renderMode)
        if (renderMode != SceneRenderMode.MATCH) {
            renderer.attachMatchEngine(null)
        }
        val desiredScale = if (renderMode == SceneRenderMode.MATCH) {
            state.settings.resolutionScale.scale
        } else {
            app.deviceMemoryBudget.lobbyRenderScale
        }
        glView?.post { glView.applyResolutionScale(desiredScale) }
    }

    DisposableEffect(glView) {
        onDispose {
            glView?.onPause()
        }
    }

    BackHandler(enabled = state.destination != GameDestination.MAIN_MENU && state.destination != GameDestination.LOADING) {
        when (state.destination) {
            GameDestination.IN_MATCH -> viewModel.toggleMatchPause()
            GameDestination.OPERATIVES, GameDestination.ARMORY -> viewModel.navigateTo(GameDestination.LOBBY)
            else -> viewModel.navigateTo(GameDestination.MAIN_MENU)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (glView != null && state.destination != GameDestination.LOADING) {
            AndroidView(
                factory = { glView },
                modifier = Modifier.fillMaxSize(),
            )
        }

        when (state.destination) {
            GameDestination.LOADING -> LoadingScreen(
                progress = state.loadingProgress,
                statusText = state.loadingStatusText,
            )
            GameDestination.MAIN_MENU -> MainMenuScreen(
                state = state,
                onNavigate = viewModel::navigateTo,
                onQuickPlay = { viewModel.navigateTo(GameDestination.LOBBY) },
                onDismissCrashNotice = viewModel::dismissCrashNotice,
            )
            GameDestination.LOBBY -> LobbyScreen(
                state = state,
                onBack = { viewModel.navigateTo(GameDestination.MAIN_MENU) },
                onNavigate = viewModel::navigateTo,
                onSelectMode = viewModel::selectMode,
                onDeploy = {
                    val engine = viewModel.deployMatch()
                    if (engine != null) {
                        renderer.attachMatchEngine(engine)
                    }
                },
                onRotateLobbyCharacter = { dx -> renderer.queueLobbyDrag(dx) },
                onConnectMp = viewModel::connectMultiplayerServer,
                onCreateRoom = viewModel::createMultiplayerRoom,
                onJoinRoom = viewModel::joinMultiplayerRoom,
                onDisconnectMp = viewModel::disconnectMultiplayer,
            )
            GameDestination.OPERATIVES -> OperativesScreen(
                state = state,
                onBack = { viewModel.navigateTo(GameDestination.LOBBY) },
                onSelectOrUnlockOperative = viewModel::selectOrUnlockOperative,
                onSelectOrUnlockSkin = viewModel::selectOrUnlockSkin,
            )
            GameDestination.ARMORY -> ArmoryScreen(
                state = state,
                onBack = { viewModel.navigateTo(GameDestination.LOBBY) },
                onSelectPrimaryWeapon = viewModel::setPreferredWeapon,
                onSelectOrUnlockFinish = viewModel::selectOrUnlockWeaponFinish,
            )
            GameDestination.MISSIONS_REWARDS -> MissionsAndRewardsScreen(
                state = state,
                onBack = { viewModel.navigateTo(GameDestination.MAIN_MENU) },
                onClaimMission = viewModel::claimMission,
                onClaimRewardTier = viewModel::claimRewardTier,
            )
            GameDestination.PROFILE_SETTINGS -> ProfileAndSettingsScreen(
                state = state,
                onBack = { viewModel.navigateTo(GameDestination.MAIN_MENU) },
                onUpdateCallsign = viewModel::updateCallsign,
                onApplyGraphics = viewModel::applyGraphicsPreset,
                onSetFps = viewModel::setFpsTarget,
                onSetResolutionScale = viewModel::setResolutionScale,
                onSetBatterySaver = viewModel::setBatterySaver,
                onSetTelemetry = viewModel::setShowTelemetry,
                onSetWeather = viewModel::setWeather,
                onSetTimeOfDay = viewModel::setTimeOfDay,
                onSetSensitivity = viewModel::setLookSensitivity,
                onSetInvertY = viewModel::setInvertLookY,
                onSetAutoPickup = viewModel::setAutoPickup,
                onSetMasterVolume = viewModel::setMasterVolume,
                onSetMusicVolume = viewModel::setMusicVolume,
                onSetSfxVolume = viewModel::setSfxVolume,
            )
            GameDestination.IN_MATCH -> BattleRoyaleHud(
                hud = state.hudSnapshot,
                world = app.islandWorld,
                settings = state.settings,
                perfSnapshot = state.perfSnapshot,
                paused = state.matchPaused,
                rewardsSummary = state.matchRewards,
                onControlsChanged = { controls -> renderer.updateControls(controls) },
                onLookDelta = { dx, dy -> renderer.queueLookDelta(dx, dy) },
                onJump = { renderer.queueJump() },
                onReload = { renderer.queueReload() },
                onPickup = { renderer.queuePickup() },
                onSelectSlot = viewModel::selectWeaponSlot,
                onUseConsumable = viewModel::useConsumable,
                onTogglePause = viewModel::toggleMatchPause,
                onFinishTraining = viewModel::finishTrainingEarly,
                onPlayAgain = {
                    val engine = viewModel.deployMatch()
                    if (engine != null) renderer.attachMatchEngine(engine)
                },
                onExitToLobby = {
                    renderer.attachMatchEngine(null)
                    viewModel.exitMatchToLobby()
                },
                onApplyGraphics = viewModel::applyGraphicsPreset,
                onSetSensitivity = viewModel::setLookSensitivity,
            )
        }

        state.toastMessage?.let { msg ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                containerColor = XFireColors.PanelSolid,
                contentColor = XFireColors.TextPrimary,
                action = {
                    TextButton(onClick = viewModel::dismissToast) {
                        Text("OK", color = XFireColors.TacticalCyan)
                    }
                },
            ) {
                Text(msg)
            }
        }
    }
}
