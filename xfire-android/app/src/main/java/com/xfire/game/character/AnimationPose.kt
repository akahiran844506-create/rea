package com.xfire.game.character

import com.xfire.game.core.GameMath
import kotlin.math.cos
import kotlin.math.sin

enum class LocomotionStance {
    IDLE,
    WALK,
    RUN,
    SPRINT,
    JUMP,
    CROUCH,
    AIM,
    KNOCKED,
}

data class CharacterAnimationPose(
    val stance: LocomotionStance = LocomotionStance.IDLE,
    val crouchDrop: Float = 0f,
    val torsoLeanDeg: Float = 0f,
    val leftLegPitchDeg: Float = 0f,
    val rightLegPitchDeg: Float = 0f,
    val leftArmPitchDeg: Float = -10f,
    val rightArmPitchDeg: Float = -24f,
    val weaponRecoilPitchDeg: Float = 0f,
    val bobOffsetY: Float = 0f,
)

object ProceduralAnimator {
    fun evaluate(
        stance: LocomotionStance,
        animPhase: Float,
        recoilTimer: Float,
        isAiming: Boolean,
    ): CharacterAnimationPose {
        val recoilDeg = (recoilTimer * 45f).coerceIn(0f, 18f)
        return when (stance) {
            LocomotionStance.KNOCKED -> CharacterAnimationPose(
                stance = stance,
                crouchDrop = 0.72f,
                torsoLeanDeg = 68f,
                leftLegPitchDeg = 20f,
                rightLegPitchDeg = -15f,
                leftArmPitchDeg = 40f,
                rightArmPitchDeg = 35f,
            )
            LocomotionStance.JUMP -> CharacterAnimationPose(
                stance = stance,
                crouchDrop = 0.05f,
                torsoLeanDeg = 8f,
                leftLegPitchDeg = 26f,
                rightLegPitchDeg = -22f,
                leftArmPitchDeg = -28f,
                rightArmPitchDeg = -55f - recoilDeg,
                weaponRecoilPitchDeg = recoilDeg,
            )
            LocomotionStance.CROUCH -> {
                val stride = sin(animPhase * 6.5f) * 18f
                CharacterAnimationPose(
                    stance = stance,
                    crouchDrop = 0.44f,
                    torsoLeanDeg = 18f,
                    leftLegPitchDeg = stride,
                    rightLegPitchDeg = -stride,
                    leftArmPitchDeg = -48f,
                    rightArmPitchDeg = -72f - recoilDeg,
                    weaponRecoilPitchDeg = recoilDeg,
                    bobOffsetY = absBob(animPhase * 6.5f, 0.025f),
                )
            }
            LocomotionStance.SPRINT -> {
                val swing = sin(animPhase * 11.5f)
                CharacterAnimationPose(
                    stance = stance,
                    torsoLeanDeg = 16f,
                    leftLegPitchDeg = swing * 44f,
                    rightLegPitchDeg = -swing * 44f,
                    leftArmPitchDeg = -swing * 36f - 18f,
                    rightArmPitchDeg = if (isAiming) -82f - recoilDeg else swing * 24f - 52f - recoilDeg,
                    weaponRecoilPitchDeg = recoilDeg,
                    bobOffsetY = absBob(animPhase * 11.5f, 0.06f),
                )
            }
            LocomotionStance.RUN, LocomotionStance.WALK -> {
                val speed = if (stance == LocomotionStance.RUN) 9.0f else 6.0f
                val amp = if (stance == LocomotionStance.RUN) 32f else 20f
                val swing = sin(animPhase * speed)
                CharacterAnimationPose(
                    stance = stance,
                    torsoLeanDeg = if (stance == LocomotionStance.RUN) 9f else 4f,
                    leftLegPitchDeg = swing * amp,
                    rightLegPitchDeg = -swing * amp,
                    leftArmPitchDeg = -45f - swing * 12f,
                    rightArmPitchDeg = -78f - recoilDeg,
                    weaponRecoilPitchDeg = recoilDeg,
                    bobOffsetY = absBob(animPhase * speed, 0.04f),
                )
            }
            LocomotionStance.AIM -> CharacterAnimationPose(
                stance = stance,
                torsoLeanDeg = 5f,
                leftArmPitchDeg = -64f,
                rightArmPitchDeg = -88f - recoilDeg,
                weaponRecoilPitchDeg = recoilDeg,
                bobOffsetY = sin(animPhase * 2.2f) * 0.012f,
            )
            LocomotionStance.IDLE -> {
                val breathe = sin(animPhase * 2.1f)
                val shift = cos(animPhase * 0.9f) * 2.5f
                CharacterAnimationPose(
                    stance = stance,
                    torsoLeanDeg = shift * 0.4f,
                    leftLegPitchDeg = -3f,
                    rightLegPitchDeg = 3f,
                    leftArmPitchDeg = -18f + breathe * 2.5f,
                    rightArmPitchDeg = if (isAiming) -84f - recoilDeg else -54f + breathe * 2.0f - recoilDeg,
                    weaponRecoilPitchDeg = recoilDeg,
                    bobOffsetY = GameMath.clamp(breathe * 0.015f, -0.02f, 0.02f),
                )
            }
        }
    }

    private fun absBob(phase: Float, amp: Float): Float =
        kotlin.math.abs(sin(phase)) * amp
}
