package com.xfire.game.settings

import com.xfire.game.performance.DeviceMemoryBudget
import com.xfire.game.performance.FpsTarget
import com.xfire.game.performance.GraphicsQualityPreset
import com.xfire.game.performance.ResolutionScaleOption

enum class WeatherCondition(val label: String) {
    CLEAR("Clear Tropics"),
    TROPICAL_RAIN("Tropical Rain"),
    COASTAL_MIST("Coastal Mist"),
}

enum class TimeOfDay(val label: String) {
    TROPICAL_NOON("Tropical Noon"),
    GOLDEN_SUNSET("Golden Sunset"),
    NIGHT_OPS("Night Ops"),
}

data class GameSettings(
    val graphicsPreset: GraphicsQualityPreset = GraphicsQualityPreset.MEDIUM,
    val fpsTarget: FpsTarget = FpsTarget.FPS_60,
    val resolutionScale: ResolutionScaleOption = ResolutionScaleOption.SCALE_80,
    val batterySaverInMenus: Boolean = true,
    val showPerformanceOverlay: Boolean = false,
    val weatherCondition: WeatherCondition = WeatherCondition.CLEAR,
    val timeOfDay: TimeOfDay = TimeOfDay.TROPICAL_NOON,
    val lookSensitivity: Float = 1.0f,
    val adsSensitivityMultiplier: Float = 0.6f,
    val invertLookY: Boolean = false,
    val autoPickupLoot: Boolean = true,
    val masterVolume: Float = 0.85f,
    val musicVolume: Float = 0.65f,
    val sfxVolume: Float = 0.90f,
    val ambienceVolume: Float = 0.55f,
    val multiplayerServerUrl: String = "",
) {
    val effectiveMenuFpsCap: Int
        get() = if (batterySaverInMenus) 30 else fpsTarget.fps

    companion object {
        fun defaultsFor(budget: DeviceMemoryBudget): GameSettings = GameSettings(
            graphicsPreset = budget.recommendedGraphics,
            fpsTarget = budget.recommendedFps,
            resolutionScale = budget.recommendedResolutionScale,
            batterySaverInMenus = true,
        )
    }
}
