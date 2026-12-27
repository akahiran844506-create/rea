package com.xfire.game.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.xfire.game.core.GameMath
import com.xfire.game.performance.DeviceMemoryBudget
import com.xfire.game.performance.FpsTarget
import com.xfire.game.performance.GraphicsQualityPreset
import com.xfire.game.performance.ResolutionScaleOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GameSettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val deviceBudget: DeviceMemoryBudget,
) {
    val settings: Flow<GameSettings> = dataStore.data.map { prefs ->
        val defaults = GameSettings.defaultsFor(deviceBudget)
        val graphics = GraphicsQualityPreset.fromName(prefs[KEY_GRAPHICS_PRESET])
            ?: defaults.graphicsPreset
        val fps = FpsTarget.entries.firstOrNull { it.name == prefs[KEY_FPS_TARGET] }
            ?: defaults.fpsTarget
        val resScale = ResolutionScaleOption.entries.firstOrNull { it.name == prefs[KEY_RES_SCALE] }
            ?: defaults.resolutionScale
        val weather = WeatherCondition.entries.firstOrNull { it.name == prefs[KEY_WEATHER] }
            ?: defaults.weatherCondition
        val tod = TimeOfDay.entries.firstOrNull { it.name == prefs[KEY_TIME_OF_DAY] }
            ?: defaults.timeOfDay

        GameSettings(
            graphicsPreset = graphics,
            fpsTarget = fps,
            resolutionScale = resScale,
            batterySaverInMenus = prefs[KEY_BATTERY_SAVER] ?: defaults.batterySaverInMenus,
            showPerformanceOverlay = prefs[KEY_PERF_OVERLAY] ?: defaults.showPerformanceOverlay,
            weatherCondition = weather,
            timeOfDay = tod,
            lookSensitivity = GameMath.clamp(prefs[KEY_SENSITIVITY] ?: defaults.lookSensitivity, 0.3f, 2.5f),
            adsSensitivityMultiplier = GameMath.clamp(prefs[KEY_ADS_SENSITIVITY] ?: defaults.adsSensitivityMultiplier, 0.25f, 1.5f),
            invertLookY = prefs[KEY_INVERT_Y] ?: defaults.invertLookY,
            autoPickupLoot = prefs[KEY_AUTO_PICKUP] ?: defaults.autoPickupLoot,
            masterVolume = GameMath.clamp(prefs[KEY_VOL_MASTER] ?: defaults.masterVolume, 0f, 1f),
            musicVolume = GameMath.clamp(prefs[KEY_VOL_MUSIC] ?: defaults.musicVolume, 0f, 1f),
            sfxVolume = GameMath.clamp(prefs[KEY_VOL_SFX] ?: defaults.sfxVolume, 0f, 1f),
            ambienceVolume = GameMath.clamp(prefs[KEY_VOL_AMBIENCE] ?: defaults.ambienceVolume, 0f, 1f),
            multiplayerServerUrl = prefs[KEY_MP_SERVER_URL] ?: "",
        )
    }

    suspend fun applyGraphicsPreset(preset: GraphicsQualityPreset) {
        val matchedScale = ResolutionScaleOption.entries.minByOrNull {
            kotlin.math.abs(it.scale - preset.defaultResolutionScale)
        } ?: ResolutionScaleOption.SCALE_80
        val targetFps = if (preset == GraphicsQualityPreset.LOW) FpsTarget.FPS_45 else FpsTarget.FPS_60
        dataStore.edit { prefs ->
            prefs[KEY_GRAPHICS_PRESET] = preset.name
            prefs[KEY_RES_SCALE] = matchedScale.name
            prefs[KEY_FPS_TARGET] = targetFps.name
        }
    }

    suspend fun setFpsTarget(target: FpsTarget) {
        dataStore.edit { it[KEY_FPS_TARGET] = target.name }
    }

    suspend fun setResolutionScale(option: ResolutionScaleOption) {
        dataStore.edit { it[KEY_RES_SCALE] = option.name }
    }

    suspend fun setBatterySaverInMenus(enabled: Boolean) {
        dataStore.edit { it[KEY_BATTERY_SAVER] = enabled }
    }

    suspend fun setShowPerformanceOverlay(enabled: Boolean) {
        dataStore.edit { it[KEY_PERF_OVERLAY] = enabled }
    }

    suspend fun setWeatherCondition(weather: WeatherCondition) {
        dataStore.edit { it[KEY_WEATHER] = weather.name }
    }

    suspend fun setTimeOfDay(timeOfDay: TimeOfDay) {
        dataStore.edit { it[KEY_TIME_OF_DAY] = timeOfDay.name }
    }

    suspend fun setLookSensitivity(value: Float) {
        dataStore.edit { it[KEY_SENSITIVITY] = GameMath.clamp(value, 0.3f, 2.5f) }
    }

    suspend fun setInvertLookY(enabled: Boolean) {
        dataStore.edit { it[KEY_INVERT_Y] = enabled }
    }

    suspend fun setAutoPickupLoot(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_PICKUP] = enabled }
    }

    suspend fun setMasterVolume(value: Float) {
        dataStore.edit { it[KEY_VOL_MASTER] = GameMath.clamp(value, 0f, 1f) }
    }

    suspend fun setMusicVolume(value: Float) {
        dataStore.edit { it[KEY_VOL_MUSIC] = GameMath.clamp(value, 0f, 1f) }
    }

    suspend fun setSfxVolume(value: Float) {
        dataStore.edit { it[KEY_VOL_SFX] = GameMath.clamp(value, 0f, 1f) }
    }

    suspend fun setAmbienceVolume(value: Float) {
        dataStore.edit { it[KEY_VOL_AMBIENCE] = GameMath.clamp(value, 0f, 1f) }
    }

    suspend fun setMultiplayerServerUrl(url: String) {
        dataStore.edit { it[KEY_MP_SERVER_URL] = url.trim() }
    }

    suspend fun resetToRecommended() {
        dataStore.edit { it.clear() }
    }

    companion object {
        private val KEY_GRAPHICS_PRESET = stringPreferencesKey("graphics_preset")
        private val KEY_FPS_TARGET = stringPreferencesKey("fps_target")
        private val KEY_RES_SCALE = stringPreferencesKey("res_scale")
        private val KEY_BATTERY_SAVER = booleanPreferencesKey("battery_saver_menus")
        private val KEY_PERF_OVERLAY = booleanPreferencesKey("show_perf_overlay")
        private val KEY_WEATHER = stringPreferencesKey("weather_condition")
        private val KEY_TIME_OF_DAY = stringPreferencesKey("time_of_day")
        private val KEY_SENSITIVITY = floatPreferencesKey("look_sensitivity")
        private val KEY_ADS_SENSITIVITY = floatPreferencesKey("ads_sensitivity")
        private val KEY_INVERT_Y = booleanPreferencesKey("invert_look_y")
        private val KEY_AUTO_PICKUP = booleanPreferencesKey("auto_pickup_loot")
        private val KEY_VOL_MASTER = floatPreferencesKey("vol_master")
        private val KEY_VOL_MUSIC = floatPreferencesKey("vol_music")
        private val KEY_VOL_SFX = floatPreferencesKey("vol_sfx")
        private val KEY_VOL_AMBIENCE = floatPreferencesKey("vol_ambience")
        private val KEY_MP_SERVER_URL = stringPreferencesKey("mp_server_url")
    }
}
