package com.rea.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMemoryProfileTest {
    @Test
    fun fourGbPhoneResolvesToConstrainedTierWithTightBuffers() {
        val fourGbMinusKernel = 3_800L * 1024L * 1024L
        val budget = DeviceMemoryProfileResolver.resolve(
            totalRamBytes = fourGbMinusKernel,
            isSystemLowRamDevice = false,
            override = LowRamPreference.AUTO,
        )

        assertEquals(RamTier.CONSTRAINED_4GB, budget.tier)
        assertTrue(budget.preferRgb565)
        assertEquals(0.12, budget.coilMemoryCachePercent, 0.0001)
        assertEquals(8 * 1024 * 1024, budget.exoBufferConfig.targetBufferBytes)
        assertEquals(18_000, budget.exoBufferConfig.maxBufferMs)
        assertEquals(16, budget.maxChatContextMessages)
        assertEquals(896, budget.maxAttachmentImageEdgePx)
    }

    @Test
    fun eightGbDeviceResolvesToStandardTierWhenAuto() {
        val eightGb = 8L * 1024L * 1024L * 1024L
        val budget = DeviceMemoryProfileResolver.resolve(
            totalRamBytes = eightGb,
            isSystemLowRamDevice = false,
            override = LowRamPreference.AUTO,
        )

        assertEquals(RamTier.STANDARD, budget.tier)
        assertFalse(budget.preferRgb565)
        assertEquals(0.20, budget.coilMemoryCachePercent, 0.0001)
        assertEquals(16 * 1024 * 1024, budget.exoBufferConfig.targetBufferBytes)
        assertEquals(32, budget.maxChatContextMessages)
    }

    @Test
    fun manualOverridesTakePrecedenceOverHardwareDetection() {
        val eightGb = 8L * 1024L * 1024L * 1024L
        val forcedLite = DeviceMemoryProfileResolver.resolve(
            totalRamBytes = eightGb,
            isSystemLowRamDevice = false,
            override = LowRamPreference.FORCE_LITE,
        )
        assertEquals(RamTier.CONSTRAINED_4GB, forcedLite.tier)

        val forcedStandard = DeviceMemoryProfileResolver.resolve(
            totalRamBytes = 3_500L * 1024L * 1024L,
            isSystemLowRamDevice = true,
            override = LowRamPreference.STANDARD,
        )
        assertEquals(RamTier.STANDARD, forcedStandard.tier)
    }

    @Test
    fun unknownTotalRamDefaultsSafelyToConstrainedTier() {
        val budget = DeviceMemoryProfileResolver.resolve(
            totalRamBytes = 0L,
            isSystemLowRamDevice = false,
        )

        assertEquals(RamTier.CONSTRAINED_4GB, budget.tier)
        assertTrue(budget.preferRgb565)
    }
}
