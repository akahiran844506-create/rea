package com.rea.performance

import android.app.ActivityManager
import android.content.Context

enum class LowRamPreference(val label: String) {
    AUTO("Auto (Detect 4GB)"),
    FORCE_LITE("Force 4GB Safe Mode"),
    STANDARD("Standard Buffers"),
}

enum class RamTier(val label: String) {
    CONSTRAINED_4GB("4GB / Low-RAM Guard"),
    STANDARD("6GB+ Standard"),
}

data class ExoBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
)

data class MemoryBudget(
    val tier: RamTier,
    val totalRamMb: Long,
    val isSystemLowRamDevice: Boolean,
    val coilMemoryCachePercent: Double,
    val coilDiskCacheBytes: Long,
    val preferRgb565: Boolean,
    val exoBufferConfig: ExoBufferConfig,
    val maxChatContextMessages: Int,
    val maxAttachmentImageEdgePx: Int,
)

object DeviceMemoryProfileResolver {
    const val FOUR_GB_THRESHOLD_BYTES: Long = 4_831_838_208L

    fun resolve(
        totalRamBytes: Long,
        isSystemLowRamDevice: Boolean,
        override: LowRamPreference = LowRamPreference.AUTO,
    ): MemoryBudget {
        val constrained = when (override) {
            LowRamPreference.FORCE_LITE -> true
            LowRamPreference.STANDARD -> false
            LowRamPreference.AUTO ->
                isSystemLowRamDevice || totalRamBytes <= FOUR_GB_THRESHOLD_BYTES
        }
        val totalRamMb = if (totalRamBytes > 0L) {
            totalRamBytes / (1024L * 1024L)
        } else {
            0L
        }
        return if (constrained) {
            MemoryBudget(
                tier = RamTier.CONSTRAINED_4GB,
                totalRamMb = totalRamMb,
                isSystemLowRamDevice = isSystemLowRamDevice,
                coilMemoryCachePercent = 0.12,
                coilDiskCacheBytes = 24L * 1024L * 1024L,
                preferRgb565 = true,
                exoBufferConfig = ExoBufferConfig(
                    minBufferMs = 8_000,
                    maxBufferMs = 18_000,
                    bufferForPlaybackMs = 1_500,
                    bufferForPlaybackAfterRebufferMs = 3_000,
                    targetBufferBytes = 8 * 1024 * 1024,
                ),
                maxChatContextMessages = 16,
                maxAttachmentImageEdgePx = 896,
            )
        } else {
            MemoryBudget(
                tier = RamTier.STANDARD,
                totalRamMb = totalRamMb,
                isSystemLowRamDevice = isSystemLowRamDevice,
                coilMemoryCachePercent = 0.20,
                coilDiskCacheBytes = 48L * 1024L * 1024L,
                preferRgb565 = false,
                exoBufferConfig = ExoBufferConfig(
                    minBufferMs = 12_000,
                    maxBufferMs = 30_000,
                    bufferForPlaybackMs = 2_000,
                    bufferForPlaybackAfterRebufferMs = 4_000,
                    targetBufferBytes = 16 * 1024 * 1024,
                ),
                maxChatContextMessages = 32,
                maxAttachmentImageEdgePx = 1280,
            )
        }
    }

    fun inspectDevice(
        context: Context,
        override: LowRamPreference = LowRamPreference.AUTO,
    ): MemoryBudget {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memoryInfo)
        return resolve(
            totalRamBytes = memoryInfo.totalMem,
            isSystemLowRamDevice = manager?.isLowRamDevice == true,
            override = override,
        )
    }
}
