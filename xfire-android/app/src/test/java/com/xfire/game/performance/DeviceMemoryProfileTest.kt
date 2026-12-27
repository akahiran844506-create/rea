package com.xfire.game.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMemoryProfileTest {
    @Test
    fun fourGbPhoneReceivesConstrainedSafePreset() {
        val ramBytes = 4_000L * 1024L * 1024L
        val budget = DeviceMemoryProfileResolver.resolve(ramBytes, isSystemLowRamDevice = false)

        assertEquals(RamTier.CONSTRAINED_4GB, budget.tier)
        assertEquals(GraphicsQualityPreset.MEDIUM, budget.recommendedGraphics)
        assertEquals(FpsTarget.FPS_45, budget.recommendedFps)
        assertEquals(ResolutionScaleOption.SCALE_80, budget.recommendedResolutionScale)
        assertEquals(96, budget.maxActiveParticles)
        assertEquals(0.75f, budget.lobbyRenderScale, 0.001f)
    }

    @Test
    fun eightGbDeviceReceivesHighPerformancePreset() {
        val ramBytes = 8L * 1024L * 1024L * 1024L
        val budget = DeviceMemoryProfileResolver.resolve(ramBytes, isSystemLowRamDevice = false)

        assertEquals(RamTier.STANDARD_6GB_PLUS, budget.tier)
        assertEquals(GraphicsQualityPreset.HIGH, budget.recommendedGraphics)
        assertEquals(FpsTarget.FPS_60, budget.recommendedFps)
        assertEquals(ResolutionScaleOption.SCALE_100, budget.recommendedResolutionScale)
        assertEquals(240, budget.maxActiveParticles)
    }

    @Test
    fun performanceMonitorAggregatesFpsAndDrawCallsAfterHalfSecond() {
        val monitor = PerformanceMonitor()
        repeat(30) {
            monitor.recordFrame(
                deltaSec = 1f / 60f,
                drawCalls = 42,
                triangles = 18_500,
                renderWidthPx = 1024,
                renderHeightPx = 576,
            )
        }
        val snap = monitor.latest
        assertTrue(snap.fps in 55f..65f)
        assertEquals(42, snap.drawCalls)
        assertEquals(18_500, snap.triangles)
        assertEquals(1024, snap.renderWidthPx)
        assertFalse(snap.lowMemoryWarning)
    }
}
