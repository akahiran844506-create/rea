package com.xfire.game.simulation

import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SafeZonePhase(
    val phaseNumber: Int,
    val targetRadius: Float,
    val holdDurationSec: Float,
    val shrinkDurationSec: Float,
    val damagePerSec: Float,
)

data class SafeZoneSnapshot(
    val phaseNumber: Int,
    val currentCenter: Vec3,
    val currentRadius: Float,
    val nextCenter: Vec3,
    val nextRadius: Float,
    val isShrinking: Boolean,
    val secondsRemaining: Float,
    val damagePerSec: Float,
)

class SafeZoneController(
    private val seed: Int = 42,
) {
    private val phases = listOf(
        SafeZonePhase(1, 130f, holdDurationSec = 18f, shrinkDurationSec = 22f, damagePerSec = 4f),
        SafeZonePhase(2, 82f, holdDurationSec = 16f, shrinkDurationSec = 20f, damagePerSec = 8f),
        SafeZonePhase(3, 44f, holdDurationSec = 14f, shrinkDurationSec = 18f, damagePerSec = 13f),
        SafeZonePhase(4, 16f, holdDurationSec = 12f, shrinkDurationSec = 16f, damagePerSec = 20f),
    )

    private var phaseIndex = 0
    private var isShrinking = false
    private var timerSec = phases[0].holdDurationSec

    private var startCenter = Vec3(0f, 0f, 0f)
    private var startRadius = 185f
    var currentCenter = Vec3(0f, 0f, 0f)
        private set
    var currentRadius = 185f
        private set

    var nextCenter = computeTargetCenter(Vec3.ZERO, 185f, phases[0].targetRadius, seed)
        private set
    var nextRadius = phases[0].targetRadius
        private set

    fun tick(dt: Float) {
        if (phaseIndex >= phases.size) return
        val phase = phases[phaseIndex]
        timerSec -= dt
        if (!isShrinking) {
            if (timerSec <= 0f) {
                isShrinking = true
                timerSec = phase.shrinkDurationSec
                startCenter = currentCenter
                startRadius = currentRadius
            }
        } else {
            val progress = 1f - GameMath.clamp(timerSec / phase.shrinkDurationSec, 0f, 1f)
            currentCenter = GameMath.lerpVec3(startCenter, nextCenter, progress)
            currentRadius = GameMath.lerp(startRadius, nextRadius, progress)
            if (timerSec <= 0f) {
                currentCenter = nextCenter
                currentRadius = nextRadius
                isShrinking = false
                phaseIndex++
                if (phaseIndex < phases.size) {
                    val nextPhase = phases[phaseIndex]
                    timerSec = nextPhase.holdDurationSec
                    nextRadius = nextPhase.targetRadius
                    nextCenter = computeTargetCenter(
                        currentCenter,
                        currentRadius,
                        nextRadius,
                        seed + phaseIndex * 17,
                    )
                } else {
                    timerSec = 0f
                }
            }
        }
    }

    fun isInsideSafeZone(pos: Vec3): Boolean {
        val dx = pos.x - currentCenter.x
        val dz = pos.z - currentCenter.z
        return sqrt(dx * dx + dz * dz) <= currentRadius
    }

    fun currentDamagePerSec(): Float {
        val idx = phaseIndex.coerceAtMost(phases.lastIndex)
        return phases[idx].damagePerSec
    }

    fun snapshot(): SafeZoneSnapshot = SafeZoneSnapshot(
        phaseNumber = (phaseIndex + 1).coerceAtMost(phases.size),
        currentCenter = currentCenter,
        currentRadius = currentRadius,
        nextCenter = nextCenter,
        nextRadius = nextRadius,
        isShrinking = isShrinking,
        secondsRemaining = timerSec.coerceAtLeast(0f),
        damagePerSec = currentDamagePerSec(),
    )

    private fun computeTargetCenter(
        prevCenter: Vec3,
        prevRadius: Float,
        targetRadius: Float,
        variant: Int,
    ): Vec3 {
        val maxShift = (prevRadius - targetRadius).coerceAtLeast(0f) * 0.45f
        val angle = (variant * 1.618f) % (2f * Math.PI.toFloat())
        val cx = GameMath.clamp(prevCenter.x + cos(angle) * maxShift, -75f, 75f)
        val cz = GameMath.clamp(prevCenter.z + sin(angle) * maxShift, -75f, 75f)
        return Vec3(cx, 0f, cz)
    }
}
