package com.xfire.game.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.xfire.game.XFireApplication
import com.xfire.game.auth.PlayerAccountProfile
import com.xfire.game.core.CrashReportSummary
import com.xfire.game.core.GameResult
import com.xfire.game.engine.gles.LobbyPreviewConfig
import com.xfire.game.engine.gles.SceneRenderMode
import com.xfire.game.inventory.ConsumableKind
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.inventory.WeaponSlotKind
import com.xfire.game.network.ConnectionStatus
import com.xfire.game.network.RoomStateSnapshot
import com.xfire.game.performance.DeviceMemoryBudget
import com.xfire.game.performance.FpsTarget
import com.xfire.game.performance.GraphicsQualityPreset
import com.xfire.game.performance.PerformanceSnapshot
import com.xfire.game.performance.ResolutionScaleOption
import com.xfire.game.progression.MatchOutcomeSummary
import com.xfire.game.progression.PlayerProgressionState
import com.xfire.game.progression.ProgressionCatalog
import com.xfire.game.settings.GameSettings
import com.xfire.game.settings.TimeOfDay
import com.xfire.game.settings.WeatherCondition
import com.xfire.game.simulation.GameMode
import com.xfire.game.simulation.MatchEngine
import com.xfire.game.simulation.MatchHudSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class GameDestination {
    LOADING,
    MAIN_MENU,
    LOBBY,
    OPERATIVES,
    ARMORY,
    MISSIONS_REWARDS,
    PROFILE_SETTINGS,
    IN_MATCH,
}

data class MatchRewardsSummary(
    val outcome: MatchOutcomeSummary,
    val earnedXp: Int,
    val earnedCredits: Int,
)

data class AppCoordinatorUiState(
    val destination: GameDestination = GameDestination.LOADING,
    val loadingProgress: Float = 0f,
    val loadingStatusText: String = "Initializing Solara Archipelago...",
    val pendingCrashRecovery: CrashReportSummary? = null,
    val selectedMode: GameMode = GameMode.OFFLINE_PRACTICE,
    val settings: GameSettings = GameSettings(),
    val memoryBudget: DeviceMemoryBudget? = null,
    val profile: PlayerAccountProfile = PlayerAccountProfile(),
    val progression: PlayerProgressionState = PlayerProgressionState(),
    val perfSnapshot: PerformanceSnapshot = PerformanceSnapshot(),
    val hudSnapshot: MatchHudSnapshot = MatchHudSnapshot(),
    val matchPaused: Boolean = false,
    val matchRewards: MatchRewardsSummary? = null,
    val mpStatus: ConnectionStatus = ConnectionStatus.OFFLINE_LOCAL,
    val mpRoom: RoomStateSnapshot = RoomStateSnapshot(),
    val mpError: String? = null,
    val toastMessage: String? = null,
)

class GameCoordinatorViewModel(
    private val app: XFireApplication,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AppCoordinatorUiState(memoryBudget = app.deviceMemoryBudget),
    )
    val uiState: StateFlow<AppCoordinatorUiState> = _uiState.asStateFlow()

    var activeMatchEngine: MatchEngine? = null
        private set

    private var recordedOutcomeForCurrentMatch = false

    init {
        app.audioEngine.initializeAsync()
        bootSequence()
        observeRepositories()
    }

    private fun bootSequence() {
        viewModelScope.launch {
            val crash = app.crashRecoveryManager.consumePendingCrashReport()
            if (crash != null) {
                app.settingsRepository.applyGraphicsPreset(GraphicsQualityPreset.LOW)
            }
            _uiState.value = _uiState.value.copy(
                loadingProgress = 0.25f,
                loadingStatusText = "Verifying encrypted operative save vault...",
                pendingCrashRecovery = crash,
            )
            app.accountManager.loadOrInitialize()
            app.progressionRepository.load()
            delay(180)
            _uiState.value = _uiState.value.copy(
                loadingProgress = 0.65f,
                loadingStatusText = "Generating Solara Archipelago terrain & 3D rigs...",
            )
            app.islandWorld
            delay(200)
            _uiState.value = _uiState.value.copy(
                loadingProgress = 1.0f,
                loadingStatusText = "Ready for deployment",
            )
            delay(160)
            app.activeSceneLabel = GameDestination.MAIN_MENU.name
            _uiState.value = _uiState.value.copy(destination = GameDestination.MAIN_MENU)
        }
    }

    private fun observeRepositories() {
        viewModelScope.launch {
            combine(
                app.settingsRepository.settings,
                app.accountManager.profile,
                app.progressionRepository.state,
                app.multiplayerTransport.status,
                app.multiplayerTransport.roomState,
            ) { settings, profile, progression, mpStatus, mpRoom ->
                Quintuple(settings, profile, progression, mpStatus, mpRoom)
            }.collect { (settings, profile, progression, mpStatus, mpRoom) ->
                app.audioEngine.updateSettings(settings)
                _uiState.value = _uiState.value.copy(
                    settings = settings,
                    profile = profile,
                    progression = progression,
                    mpStatus = mpStatus,
                    mpRoom = mpRoom,
                )
            }
        }
        viewModelScope.launch {
            app.multiplayerTransport.lastError.collect { err ->
                _uiState.value = _uiState.value.copy(mpError = err)
            }
        }
    }

    fun currentLobbyPreviewConfig(): LobbyPreviewConfig {
        val prog = _uiState.value.progression
        return LobbyPreviewConfig(
            operative = ProgressionCatalog.operativeById(prog.selectedOperativeId),
            skin = ProgressionCatalog.skinById(prog.selectedSkinId),
            weaponFinish = ProgressionCatalog.weaponFinishById(prog.selectedWeaponFinishId),
            primaryWeapon = WeaponCatalog.byId(prog.preferredPrimaryWeaponId),
        )
    }

    fun sceneRenderMode(): SceneRenderMode = when (_uiState.value.destination) {
        GameDestination.LOBBY, GameDestination.OPERATIVES, GameDestination.ARMORY -> SceneRenderMode.LOBBY
        GameDestination.IN_MATCH -> SceneRenderMode.MATCH
        else -> SceneRenderMode.MENU_BACKGROUND
    }

    fun navigateTo(destination: GameDestination) {
        app.audioEngine.playUiClick()
        app.activeSceneLabel = destination.name
        _uiState.value = _uiState.value.copy(destination = destination, matchPaused = false)
    }

    fun selectMode(mode: GameMode) {
        app.audioEngine.playUiClick()
        _uiState.value = _uiState.value.copy(selectedMode = mode)
    }

    fun deployMatch(): MatchEngine? {
        app.audioEngine.playUiClick()
        val state = _uiState.value
        val mode = state.selectedMode
        if (mode == GameMode.MULTIPLAYER && state.mpStatus != ConnectionStatus.CONNECTED) {
            showToast("Connect to a live wss:// server in Multiplayer Relay or pick Offline Practice / Team 4v4.")
            return null
        }

        val prog = state.progression
        val engine = MatchEngine(
            mode = mode,
            world = app.islandWorld,
            playerCallsign = state.profile.callsign,
            playerOperative = ProgressionCatalog.operativeById(prog.selectedOperativeId),
            playerSkin = ProgressionCatalog.skinById(prog.selectedSkinId),
            playerWeaponFinish = ProgressionCatalog.weaponFinishById(prog.selectedWeaponFinishId),
            preferredPrimaryWeaponId = prog.preferredPrimaryWeaponId,
            autoPickupEnabled = state.settings.autoPickupLoot,
            seed = (System.currentTimeMillis() and 0x7FFF).toInt(),
        )
        activeMatchEngine = engine
        recordedOutcomeForCurrentMatch = false
        app.activeSceneLabel = "IN_MATCH_${mode.id}"
        _uiState.value = state.copy(
            destination = GameDestination.IN_MATCH,
            matchPaused = false,
            matchRewards = null,
            hudSnapshot = engine.hudSnapshot(false),
        )
        return engine
    }

    fun onHudSnapshotFromRenderer(snapshot: MatchHudSnapshot) {
        _uiState.value = _uiState.value.copy(hudSnapshot = snapshot)
        val outcome = snapshot.outcome
        if (outcome != null && !recordedOutcomeForCurrentMatch) {
            recordedOutcomeForCurrentMatch = true
            viewModelScope.launch {
                val (xp, credits) = app.progressionRepository.recordMatchOutcome(outcome)
                _uiState.value = _uiState.value.copy(
                    matchRewards = MatchRewardsSummary(outcome, xp, credits),
                )
            }
        }
    }

    fun onPerfSnapshotFromRenderer(perf: PerformanceSnapshot) {
        _uiState.value = _uiState.value.copy(perfSnapshot = perf)
    }

    fun toggleMatchPause() {
        app.audioEngine.playUiClick()
        _uiState.value = _uiState.value.copy(matchPaused = !_uiState.value.matchPaused)
    }

    fun finishTrainingEarly() {
        val engine = activeMatchEngine ?: return
        engine.finishTrainingSession()
        onHudSnapshotFromRenderer(engine.hudSnapshot(false))
    }

    fun exitMatchToLobby() {
        app.audioEngine.playUiClick()
        activeMatchEngine = null
        recordedOutcomeForCurrentMatch = false
        app.activeSceneLabel = GameDestination.LOBBY.name
        _uiState.value = _uiState.value.copy(
            destination = GameDestination.LOBBY,
            matchPaused = false,
            matchRewards = null,
        )
    }

    fun selectWeaponSlot(slot: WeaponSlotKind) {
        activeMatchEngine?.selectWeaponSlot(slot)
    }

    fun useConsumable(kind: ConsumableKind) {
        activeMatchEngine?.startHeal(kind)
    }

    fun selectOrUnlockOperative(id: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            val ok = app.progressionRepository.unlockOperative(id)
            if (!ok) showToast("Not enough X-Credits to unlock operative.")
        }
    }

    fun selectOrUnlockSkin(id: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            val ok = app.progressionRepository.selectOrUnlockSkin(id)
            if (!ok) showToast("Earn more X-Credits in matches or missions to unlock skin.")
        }
    }

    fun selectOrUnlockWeaponFinish(id: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            val ok = app.progressionRepository.selectOrUnlockWeaponFinish(id)
            if (!ok) showToast("Earn more X-Credits to unlock this weapon finish.")
        }
    }

    fun setPreferredWeapon(weaponId: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            app.progressionRepository.setPreferredPrimaryWeapon(weaponId)
        }
    }

    fun claimMission(missionId: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            if (app.progressionRepository.claimMission(missionId)) {
                showToast("Mission reward claimed!")
            }
        }
    }

    fun claimRewardTier(level: Int) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            if (app.progressionRepository.claimRewardTier(level)) {
                showToast("Supply Pass tier $level claimed!")
            }
        }
    }

    fun updateCallsign(raw: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            when (val res = app.accountManager.updateCallsign(raw)) {
                is GameResult.Ok -> showToast("Callsign saved: ${res.value.callsign}")
                is GameResult.Err -> showToast(res.error.message)
            }
        }
    }

    fun applyGraphicsPreset(preset: GraphicsQualityPreset) {
        app.audioEngine.playUiClick()
        viewModelScope.launch { app.settingsRepository.applyGraphicsPreset(preset) }
    }

    fun setFpsTarget(target: FpsTarget) {
        app.audioEngine.playUiClick()
        viewModelScope.launch { app.settingsRepository.setFpsTarget(target) }
    }

    fun setResolutionScale(scale: ResolutionScaleOption) {
        app.audioEngine.playUiClick()
        viewModelScope.launch { app.settingsRepository.setResolutionScale(scale) }
    }

    fun setBatterySaver(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setBatterySaverInMenus(enabled) }
    }

    fun setShowTelemetry(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setShowPerformanceOverlay(enabled) }
    }

    fun setWeather(weather: WeatherCondition) {
        app.audioEngine.playUiClick()
        viewModelScope.launch { app.settingsRepository.setWeatherCondition(weather) }
    }

    fun setTimeOfDay(tod: TimeOfDay) {
        app.audioEngine.playUiClick()
        viewModelScope.launch { app.settingsRepository.setTimeOfDay(tod) }
    }

    fun setLookSensitivity(value: Float) {
        viewModelScope.launch { app.settingsRepository.setLookSensitivity(value) }
    }

    fun setInvertLookY(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setInvertLookY(enabled) }
    }

    fun setAutoPickup(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setAutoPickupLoot(enabled) }
    }

    fun setMasterVolume(v: Float) {
        viewModelScope.launch { app.settingsRepository.setMasterVolume(v) }
    }

    fun setMusicVolume(v: Float) {
        viewModelScope.launch { app.settingsRepository.setMusicVolume(v) }
    }

    fun setSfxVolume(v: Float) {
        viewModelScope.launch { app.settingsRepository.setSfxVolume(v) }
    }

    fun setAmbienceVolume(v: Float) {
        viewModelScope.launch { app.settingsRepository.setAmbienceVolume(v) }
    }

    fun connectMultiplayerServer(url: String) {
        app.audioEngine.playUiClick()
        viewModelScope.launch {
            app.settingsRepository.setMultiplayerServerUrl(url)
            val token = app.accountManager.readOptionalSessionToken()
            val prof = _uiState.value.profile
            val res = app.multiplayerTransport.connect(url, prof.operativeId, prof.callsign, token)
            if (res is GameResult.Err) {
                showToast(res.error.message)
            }
        }
    }

    fun createMultiplayerRoom() {
        val prof = _uiState.value.profile
        val res = app.multiplayerTransport.createRoom(prof.operativeId, prof.callsign)
        if (res is GameResult.Err) showToast(res.error.message)
    }

    fun joinMultiplayerRoom(code: String) {
        val prof = _uiState.value.profile
        val res = app.multiplayerTransport.joinRoom(code, prof.operativeId, prof.callsign)
        if (res is GameResult.Err) showToast(res.error.message)
    }

    fun disconnectMultiplayer() {
        app.multiplayerTransport.disconnect()
    }

    fun dismissCrashNotice() {
        _uiState.value = _uiState.value.copy(pendingCrashRecovery = null)
    }

    fun dismissToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    fun showToast(msg: String) {
        _uiState.value = _uiState.value.copy(toastMessage = msg)
    }

    private data class Quintuple<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    class Factory(private val app: XFireApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            GameCoordinatorViewModel(app) as T
    }
}
