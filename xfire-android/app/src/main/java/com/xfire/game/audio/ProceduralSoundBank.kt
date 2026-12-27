package com.xfire.game.audio

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

object ProceduralSoundBank {
    const val SAMPLE_RATE = 22050

    fun generateUiClickWav(): ByteArray = buildWav(durationSec = 0.055f) { t ->
        val env = exp(-t * 65f)
        val tone = sin(2.0 * PI * 980.0 * t).toFloat() * 0.5f +
            sin(2.0 * PI * 1420.0 * t).toFloat() * 0.35f
        tone * env * 0.45f
    }

    fun generateWeaponShotWav(): ByteArray {
        val rng = Random(7)
        return buildWav(durationSec = 0.16f) { t ->
            val punch = sin(2.0 * PI * (190.0 - t * 680.0).coerceAtLeast(55.0) * t).toFloat() * exp(-t * 28f)
            val snap = (rng.nextFloat() * 2f - 1f) * exp(-t * 34f)
            (punch * 0.65f + snap * 0.55f).coerceIn(-0.95f, 0.95f)
        }
    }

    fun generateFootstepWav(): ByteArray {
        val rng = Random(13)
        return buildWav(durationSec = 0.09f) { t ->
            val thud = sin(2.0 * PI * 110.0 * t).toFloat() * exp(-t * 40f)
            val grit = (rng.nextFloat() * 2f - 1f) * exp(-t * 45f) * 0.35f
            (thud * 0.45f + grit) * 0.6f
        }
    }

    fun generateHitmarkerWav(): ByteArray = buildWav(durationSec = 0.07f) { t ->
        val env = exp(-t * 50f)
        (sin(2.0 * PI * 1650.0 * t).toFloat() + sin(2.0 * PI * 2200.0 * t).toFloat() * 0.4f) * env * 0.4f
    }

    fun generateReloadWav(): ByteArray = buildWav(durationSec = 0.22f) { t ->
        val click1 = if (t < 0.06f) sin(2.0 * PI * 520.0 * t).toFloat() * exp(-t * 55f) else 0f
        val click2 = if (t > 0.11f) sin(2.0 * PI * 760.0 * (t - 0.11f)).toFloat() * exp(-(t - 0.11f) * 55f) else 0f
        (click1 + click2) * 0.5f
    }

    fun generatePickupWav(): ByteArray = buildWav(durationSec = 0.14f) { t ->
        val freq = if (t < 0.07f) 660.0 else 880.0
        sin(2.0 * PI * freq * t).toFloat() * exp(-t * 22f) * 0.45f
    }

    fun generateVictoryWav(): ByteArray = buildWav(durationSec = 0.55f) { t ->
        val freq = when {
            t < 0.14f -> 523.25
            t < 0.28f -> 659.25
            else -> 783.99
        }
        sin(2.0 * PI * freq * t).toFloat() * exp(-t * 4.5f) * 0.5f
    }

    fun generateZoneAlertWav(): ByteArray = buildWav(durationSec = 0.28f) { t ->
        val mod = 0.5f + 0.5f * sin(2.0 * PI * 10.0 * t).toFloat()
        sin(2.0 * PI * 420.0 * t).toFloat() * mod * exp(-t * 6f) * 0.45f
    }

    fun generateLoopingTacticalMusicPcm(durationSec: Float = 4.0f): ShortArray {
        val sampleCount = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(sampleCount)
        val notes = doubleArrayOf(110.0, 110.0, 130.81, 146.83, 110.0, 164.81, 146.83, 130.81)
        val stepDur = durationSec / notes.size
        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val noteIdx = ((t / stepDur).toInt()).coerceIn(0, notes.lastIndex)
            val localT = t - noteIdx * stepDur
            val bassEnv = exp(-localT * 4.5f)
            val bass = sin(2.0 * PI * notes[noteIdx] * t).toFloat() * bassEnv * 0.24f
            val pad = sin(2.0 * PI * (notes[noteIdx] * 2.0) * t).toFloat() * 0.08f
            val sample = ((bass + pad).coerceIn(-0.9f, 0.9f) * Short.MAX_VALUE).toInt()
            out[i] = sample.toShort()
        }
        return out
    }

    fun generateSurfAmbiencePcm(durationSec: Float = 3.0f): ShortArray {
        val sampleCount = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(sampleCount)
        val rng = Random(99)
        var filtered = 0f
        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val swell = 0.45f + 0.55f * (0.5f + 0.5f * sin(2.0 * PI * (t / durationSec)).toFloat())
            val white = rng.nextFloat() * 2f - 1f
            filtered = filtered * 0.92f + white * 0.08f
            val sample = ((filtered * swell * 0.35f).coerceIn(-0.9f, 0.9f) * Short.MAX_VALUE).toInt()
            out[i] = sample.toShort()
        }
        return out
    }

    private fun buildWav(durationSec: Float, sampleAt: (Float) -> Float): ByteArray {
        val numSamples = (SAMPLE_RATE * durationSec).toInt().coerceAtLeast(1)
        val pcmBytes = numSamples * 2
        val out = ByteArrayOutputStream(44 + pcmBytes)
        fun writeLeInt(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeLeShort(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeLeInt(36 + pcmBytes)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeLeInt(16)
        writeLeShort(1)
        writeLeShort(1)
        writeLeInt(SAMPLE_RATE)
        writeLeInt(SAMPLE_RATE * 2)
        writeLeShort(2)
        writeLeShort(16)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeLeInt(pcmBytes)
        for (i in 0 until numSamples) {
            val t = i.toFloat() / SAMPLE_RATE
            val s = (sampleAt(t).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
            writeLeShort(s)
        }
        return out.toByteArray()
    }
}
