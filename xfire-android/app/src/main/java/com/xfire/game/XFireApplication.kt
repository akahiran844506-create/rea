package com.xfire.game

import android.app.Application
import com.google.gson.Gson
import com.xfire.game.audio.XFireAudioEngine
import com.xfire.game.auth.PlayerAccountManager
import com.xfire.game.core.CrashRecoveryManager
import com.xfire.game.network.WebSocketMultiplayerTransport
import com.xfire.game.performance.DeviceMemoryBudget
import com.xfire.game.performance.DeviceMemoryProfileResolver
import com.xfire.game.performance.PerformanceMonitor
import com.xfire.game.progression.ProgressionRepository
import com.xfire.game.security.AndroidKeystoreSaveCipher
import com.xfire.game.security.EncryptedSaveVault
import com.xfire.game.security.XFireDataStoreFactory
import com.xfire.game.settings.GameSettingsRepository
import com.xfire.game.world.SolaraIslandGenerator
import com.xfire.game.world.SolaraIslandWorld
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

class XFireApplication : Application() {
    val gson: Gson by lazy { Gson() }

    val deviceMemoryBudget: DeviceMemoryBudget by lazy {
        DeviceMemoryProfileResolver.inspectDevice(this)
    }

    val crashRecoveryManager: CrashRecoveryManager by lazy {
        CrashRecoveryManager.forContext(this)
    }

    val performanceMonitor: PerformanceMonitor by lazy { PerformanceMonitor() }

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    val encryptedSaveVault: EncryptedSaveVault by lazy {
        EncryptedSaveVault(
            dataStore = XFireDataStoreFactory.createStore(this, "xfire_vault.preferences_pb"),
            cipher = AndroidKeystoreSaveCipher(),
        )
    }

    val settingsRepository: GameSettingsRepository by lazy {
        GameSettingsRepository(
            dataStore = XFireDataStoreFactory.createStore(this, "xfire_settings.preferences_pb"),
            deviceBudget = deviceMemoryBudget,
        )
    }

    val accountManager: PlayerAccountManager by lazy {
        PlayerAccountManager(vault = encryptedSaveVault, gson = gson)
    }

    val progressionRepository: ProgressionRepository by lazy {
        ProgressionRepository(vault = encryptedSaveVault, gson = gson)
    }

    val multiplayerTransport: WebSocketMultiplayerTransport by lazy {
        WebSocketMultiplayerTransport(okHttpClient = sharedHttpClient, gson = gson)
    }

    val islandWorld: SolaraIslandWorld by lazy {
        SolaraIslandGenerator.generate()
    }

    val audioEngine: XFireAudioEngine by lazy {
        XFireAudioEngine(this)
    }

    @Volatile
    var activeSceneLabel: String = "BOOT"

    override fun onCreate() {
        super.onCreate()
        crashRecoveryManager.installUncaughtHandler { activeSceneLabel }
    }
}
