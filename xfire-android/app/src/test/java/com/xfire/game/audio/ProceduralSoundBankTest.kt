package com.xfire.game.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProceduralSoundBankTest {
    @Test
    fun synthesizedWavsHaveValidRiffHeadersAndNonZeroWaveform() {
        val bank = listOf(
            ProceduralSoundBank.generateUiClickWav(),
            ProceduralSoundBank.generateWeaponShotWav(),
            ProceduralSoundBank.generateFootstepWav(),
            ProceduralSoundBank.generateHitmarkerWav(),
            ProceduralSoundBank.generateReloadWav(),
            ProceduralSoundBank.generatePickupWav(),
            ProceduralSoundBank.generateVictoryWav(),
            ProceduralSoundBank.generateZoneAlertWav(),
        )
        for (wav in bank) {
            assertTrue(wav.size > 44)
            assertEquals("RIFF", String(wav.copyOfRange(0, 4), Charsets.US_ASCII))
            assertEquals("WAVE", String(wav.copyOfRange(8, 12), Charsets.US_ASCII))
            assertTrue(wav.drop(44).any { it.toInt() != 0 })
        }

        val musicPcm = ProceduralSoundBank.generateLoopingTacticalMusicPcm(1.0f)
        assertEquals(ProceduralSoundBank.SAMPLE_RATE, musicPcm.size)
        assertTrue(musicPcm.any { it != 0.toShort() })

        val surfPcm = ProceduralSoundBank.generateSurfAmbiencePcm(1.0f)
        assertEquals(ProceduralSoundBank.SAMPLE_RATE, surfPcm.size)
        assertTrue(surfPcm.any { it != 0.toShort() })
    }
}
