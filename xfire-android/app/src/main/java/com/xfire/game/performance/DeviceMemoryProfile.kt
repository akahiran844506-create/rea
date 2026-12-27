package com.xfire.game.performance

import android.app.ActivityManager
import android.content.Context
import java.util.concurrent.atomic.AtomicReference

enum class GraphicsQualityPreset(
    val label: String,
    val description: String,
    val shadowMapSize: Int,
    val drawDistanceMeters: Float,
    val particleMultiplier: Float,
    val terrainStepSkip: Int,
    val defaultResolutionScale: Float,
    val waterReflectionsEnabled: Boolean,
    val dynamicWeatherParticles: Boolean,
) {
    LOW(
        label = "Low",
        description = "4GB RAM safe mode, 65% scale, shadows off, maximum stability",
        shadowMapSize = 0,
        drawDistanceMeters = 105f,
        particleMultiplier = 0.35f,
        terrainStepSkip = 2,
        defaultResolutionScale = 0.65f,
        waterReflectionsEnabled = false,
        dynamicWeatherParticles = false,
    ),
    MEDIUM(
        label = "Medium",
        description = "Balanced 60fps mobile preset with 512px shadows and 80% scale",
        shadowMapSize = 512,
        drawDistanceMeters = 145f,
        particleMultiplier = 0.65f,
        terrainStepSkip = 1,
        defaultResolutionScale = 0.80f,
        waterReflectionsEnabled = true,
        dynamicWeatherParticles = true,
    ),
    HIGH(
        label = "High",
        description = "Native 100% resolution with 1024px PCF shadows and full foliage",
        shadowMapSize = 1024,
        drawDistanceMeters = 195f,
        particleMultiplier = 1.0f,
        terrainStepSkip = 1,
        defaultResolutionScale = 1.00f,
        waterReflectionsEnabled = true,
        dynamicWeatherParticles = true,
    ),
    ULTRA(
        label = "Ultra",
        description = "6GB+ flagship profile with 1536px shadows and dense VFX",
        shadowMapSize = 1536,
        drawDistanceMeters = 240f,
        particleMultiplier = 1.35f,
        terrainStepSkip = 1,
        defaultResolutionScale = 1.15f,
        waterReflectionsEnabled = true,
        dynamicWeatherParticles = true,
    );

    companion object {
        fun fromName(raw: String?): GraphicsQualityPreset? =
            entries.firstOrNull { it.name == raw }
    }
}

enum class FpsTarget(val fps: Int, val label: String) {
    FPS_30(30, "30 FPS (Battery)"),
    FPS_45(45, "45 FPS (Balanced)"),
    FPS_60(60, "60 FPS (Smooth)"),
}

enum class ResolutionScaleOption(val scale: Float, val label: String) {
    SCALE_65(0.65f, "65% (4GB Safe)"),
    SCALE_80(0.80f, "80% (Balanced)"),
    SCALE_100(1.00f, "100% (Native)"),
    SCALE_115(1.15f, "115% (Crisp)"),
}

enum class RamTier(val label: String) {
    CONSTRAINED_4GB("4GB / Low-RAM Profile"),
    STANDARD_6GB_PLUS("6GB+ Performance Profile"),
}

data class DeviceMemoryBudget(
    val tier: RamTier,
    val totalRamMb: Long,
    val isSystemLowRamDevice: Boolean,
    val recommendedGraphics: GraphicsQualityPreset,
    val recommendedFps: FpsTarget,
    val recommendedResolutionScale: ResolutionScaleOption,
    val maxActiveParticles: Int,
    val maxAiBotsInPractice: Int,
    val lobbyRenderScale: Float,
)

object DeviceMemoryProfileResolver {
    const val FOUR_GB_THRESHOLD_BYTES: Long = 4_831_838_208L

    fun resolve(
        totalRamBytes: Long,
        isSystemLowRamDevice: Boolean,
    ): DeviceMemoryBudget {
        val constrained = isSystemLowRamDevice || totalRamBytes <= FOUR_GB_THRESHOLD_BYTES
        val totalRamMb = if (totalRamBytes > 0L) totalRamBytes / (1024L * 1024L) else 0L
        return if (constrained) {
            DeviceMemoryBudget(
                tier = RamTier.CONSTRAINED_4GB,
                totalRamMb = totalRamMb,
                isSystemLowRamDevice = isSystemLowRamDevice,
                recommendedGraphics = GraphicsQualityPreset.MEDIUM,
                recommendedFps = FpsTarget.FPS_45,
                recommendedResolutionScale = ResolutionScaleOption.SCALE_80,
                maxActiveParticles = 96,
                maxAiBotsInPractice = 15,
                lobbyRenderScale = 0.75f,
            )
        } else {
            DeviceMemoryBudget(
                tier = RamTier.STANDARD_6GB_PLUS,
                totalRamMb = totalRamMb,
                isSystemLowRamDevice = isSystemLowRamDevice,
                recommendedGraphics = GraphicsQualityPreset.HIGH,
                recommendedFps = FpsTarget.FPS_60,
                recommendedResolutionScale = ResolutionScaleOption.SCALE_100,
                maxActiveParticles = 240,
                maxAiBotsInPractice = 15,
                lobbyRenderScale = 1.0f,
            )
        }
    }

    fun inspectDevice(context: Context): DeviceMemoryBudget {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memoryInfo)
        return resolve(
            totalRamBytes = memoryInfo.totalMem,
            isSystemLowRamDevice = manager?.isLowRamDevice == true,
        )
    }
}

data class PerformanceSnapshot(
    val fps: Float = 60f,
    val frameTimeMs: Float = 16.6f,
    val usedHeapMb: Int = 0,
    val maxHeapMb: Int = 0,
    val drawCalls: Int = 0,
    val triangles: Int = 0,
    val renderWidthPx: Int = 0,
    val renderHeightPx: Int = 0,
    val lowMemoryWarning: Boolean = false,
)

class PerformanceMonitor {
    private val latestRef = AtomicReference(PerformanceSnapshot())
    private var accumulatedTimeSec = 0f
    private var accumulatedFrames = 0

    val latest: PerformanceSnapshot
        get() = latestRef.get()

    fun recordFrame(
        deltaSec: Float,
        drawCalls: Int,
        triangles: Int,
        renderWidthPx: Int,
        renderHeightPx: Int,
    ) {
        accumulatedTimeSec += deltaSec.coerceIn(0.001f, 0.5f)
        accumulatedFrames += 1
        if (accumulatedTimeSec >= 0.5f) {
            val fps = accumulatedFrames / accumulatedTimeSec
            val frameMs = (accumulatedTimeSec / accumulatedFrames) * 1000f
            val runtime = Runtime.getRuntime()
            val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).toInt()
            val maxMb = (runtime.maxMemory() / (1024L * 1024L)).toInt()
            val memoryRatio = if (maxMb > 0) usedMb.toFloat() / maxMb.toFloat() else 0f
            latestRef.set(
                PerformanceSnapshot(
                    fps = fps,
                    frameTimeMs = frameMs,
                    usedHeapMb = usedMb,
                    maxHeapMb = maxMb,
                    drawCalls = drawCalls,
                    triangles = triangles,
                    renderWidthPx = renderWidthPx,
                    renderHeightPx = renderHeightPx,
                    lowMemoryWarning = memoryRatio > 0.85f,
                ),
            )
            accumulatedTimeSec = 0f
            accumulatedFrames = 0
        }
    }
}
