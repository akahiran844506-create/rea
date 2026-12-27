package com.xfire.game.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import com.xfire.game.settings.GameSettings
import com.xfire.game.simulation.MatchAudioCue
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class XFireAudioEngine(
    private val context: Context,
) {
    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val loadedIds = ConcurrentHashMap<String, Int>()
    private var musicTrack: AudioTrack? = null
    private var ambienceTrack: AudioTrack? = null
    private var currentSettings = GameSettings()
    private var initialized = false
    private var paused = false

    fun initializeAsync() {
        if (initialized) return
        initialized = true
        Thread({
            try {
                val cacheDir = File(context.cacheDir, "xfire_audio").apply { mkdirs() }
                loadWav(cacheDir, "ui_click", ProceduralSoundBank.generateUiClickWav())
                loadWav(cacheDir, "shot", ProceduralSoundBank.generateWeaponShotWav())
                loadWav(cacheDir, "footstep", ProceduralSoundBank.generateFootstepWav())
                loadWav(cacheDir, "hit", ProceduralSoundBank.generateHitmarkerWav())
                loadWav(cacheDir, "reload", ProceduralSoundBank.generateReloadWav())
                loadWav(cacheDir, "pickup", ProceduralSoundBank.generatePickupWav())
                loadWav(cacheDir, "victory", ProceduralSoundBank.generateVictoryWav())
                loadWav(cacheDir, "zone", ProceduralSoundBank.generateZoneAlertWav())

                musicTrack = createStaticLoopTrack(ProceduralSoundBank.generateLoopingTacticalMusicPcm())
                ambienceTrack = createStaticLoopTrack(ProceduralSoundBank.generateSurfAmbiencePcm())
                applyVolumes()
                if (!paused) {
                    musicTrack?.play()
                    ambienceTrack?.play()
                }
            } catch (_: Throwable) {
            }
        }, "xfire-audio-init").start()
    }

    fun updateSettings(settings: GameSettings) {
        currentSettings = settings
        applyVolumes()
    }

    fun playUiClick() = playSfx("ui_click", 0.6f)

    fun handleMatchCues(cues: List<MatchAudioCue>) {
        for (cue in cues) {
            when (cue) {
                MatchAudioCue.FOOTSTEP -> playSfx("footstep", 0.48f)
                MatchAudioCue.JUMP -> playSfx("footstep", 0.65f)
                MatchAudioCue.WEAPON_SHOT -> playSfx("shot", 0.85f)
                MatchAudioCue.MELEE_SWING -> playSfx("footstep", 0.72f)
                MatchAudioCue.RELOAD -> playSfx("reload", 0.75f)
                MatchAudioCue.HITMARKER -> playSfx("hit", 0.80f)
                MatchAudioCue.ELIMINATION -> playSfx("victory", 0.65f)
                MatchAudioCue.PICKUP, MatchAudioCue.HEAL_COMPLETE -> playSfx("pickup", 0.75f)
                MatchAudioCue.ZONE_WARNING -> playSfx("zone", 0.72f)
                MatchAudioCue.VICTORY -> playSfx("victory", 0.95f)
                MatchAudioCue.DEFEAT -> playSfx("zone", 0.85f)
            }
        }
    }

    fun onPause() {
        paused = true
        runCatching { musicTrack?.pause() }
        runCatching { ambienceTrack?.pause() }
        runCatching { soundPool.autoPause() }
    }

    fun onResume() {
        paused = false
        runCatching { soundPool.autoResume() }
        applyVolumes()
        runCatching { musicTrack?.play() }
        runCatching { ambienceTrack?.play() }
    }

    fun release() {
        runCatching { musicTrack?.release() }
        runCatching { ambienceTrack?.release() }
        runCatching { soundPool.release() }
    }

    private fun playSfx(key: String, gain: Float) {
        val id = loadedIds[key] ?: return
        val vol = (currentSettings.masterVolume * currentSettings.sfxVolume * gain).coerceIn(0f, 1f)
        if (vol <= 0.01f) return
        soundPool.play(id, vol, vol, 1, 0, 1.0f)
    }

    private fun loadWav(dir: File, key: String, bytes: ByteArray) {
        val file = File(dir, "$key.wav")
        file.writeBytes(bytes)
        val soundId = soundPool.load(file.absolutePath, 1)
        loadedIds[key] = soundId
    }

    private fun createStaticLoopTrack(pcm: ShortArray): AudioTrack? {
        val byteSize = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ProceduralSoundBank.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(byteSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setLoopPoints(0, pcm.size, -1)
        return track
    }

    private fun applyVolumes() {
        val mVol = (currentSettings.masterVolume * currentSettings.musicVolume * 0.45f).coerceIn(0f, 1f)
        val aVol = (currentSettings.masterVolume * currentSettings.ambienceVolume * 0.40f).coerceIn(0f, 1f)
        runCatching { musicTrack?.setVolume(mVol) }
        runCatching { ambienceTrack?.setVolume(aVol) }
    }
}
