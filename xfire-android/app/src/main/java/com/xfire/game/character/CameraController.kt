package com.xfire.game.character

import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec3
import com.xfire.game.world.SolaraIslandWorld

data class CameraPose(
    val eye: Vec3,
    val lookTarget: Vec3,
    val fovDeg: Float,
)

class CameraController {
    var yawDeg: Float = 0f
    var pitchDeg: Float = 14f
    var currentFovDeg: Float = 64f
    private var shakeIntensity: Float = 0f
    private var lobbyOrbitYawDeg: Float = 24f

    fun applyLookDelta(deltaX: Float, deltaY: Float, sensitivity: Float, invertY: Boolean, isAds: Boolean) {
        val effSens = sensitivity * (if (isAds) 0.55f else 1.0f) * 0.24f
        yawDeg = GameMath.wrapAngleDeg(yawDeg + deltaX * effSens)
        val ySign = if (invertY) -1f else 1f
        pitchDeg = GameMath.clamp(pitchDeg + deltaY * effSens * ySign, -48f, 58f)
    }

    fun applyRecoil(kickPitchDeg: Float) {
        pitchDeg = GameMath.clamp(pitchDeg - kickPitchDeg * 0.65f, -48f, 58f)
        shakeIntensity = (shakeIntensity + kickPitchDeg * 0.04f).coerceAtMost(0.28f)
    }

    fun rotateLobby(deltaX: Float) {
        lobbyOrbitYawDeg = GameMath.wrapAngleDeg(lobbyOrbitYawDeg + deltaX * 0.42f)
    }

    fun lobbyYaw(): Float = lobbyOrbitYawDeg

    fun computeGameplayCamera(
        dt: Float,
        playerPos: Vec3,
        isCrouching: Boolean,
        isAiming: Boolean,
        adsFovDeg: Float,
        world: SolaraIslandWorld,
    ): CameraPose {
        val targetFov = if (isAiming) adsFovDeg else 64f
        currentFovDeg = GameMath.lerp(currentFovDeg, targetFov, GameMath.clamp(dt * 14f, 0f, 1f))
        shakeIntensity = (shakeIntensity - dt * 1.1f).coerceAtLeast(0f)

        val eyeHeight = if (isCrouching) 1.28f else 1.66f
        val shoulderRight = GameMath.rightHorizontal(yawDeg) * (if (isAiming) 0.62f else 0.78f)
        val pivot = Vec3(playerPos.x, playerPos.y + eyeHeight, playerPos.z) + shoulderRight

        val forward = GameMath.forwardFromYawPitch(yawDeg, -pitchDeg)
        val desiredDistance = if (isAiming) 2.25f else 4.35f

        val rayDir = (forward * -1f).normalized()
        val clearDist = world.raycastFirstHit(pivot, rayDir, desiredDistance)
        val actualDist = (clearDist - 0.35f).coerceIn(0.85f, desiredDistance)

        val shakeOffset = if (shakeIntensity > 0.005f) {
            Vec3(
                kotlin.math.sin(playerPos.x * 19f + dt * 400f) * shakeIntensity * 0.35f,
                kotlin.math.cos(playerPos.z * 23f + dt * 350f) * shakeIntensity * 0.35f,
                0f,
            )
        } else {
            Vec3.ZERO
        }

        var eye = pivot + rayDir * actualDist + shakeOffset
        val terrainFloor = world.terrainHeightAt(eye.x, eye.z) + 0.55f
        if (eye.y < terrainFloor) {
            eye = Vec3(eye.x, terrainFloor, eye.z)
        }

        val lookTarget = pivot + forward * 30f
        return CameraPose(eye = eye, lookTarget = lookTarget, fovDeg = currentFovDeg)
    }

    fun computeLobbyCamera(stagePos: Vec3): CameraPose {
        val pivot = Vec3(stagePos.x, stagePos.y + 1.18f, stagePos.z)
        val forward = GameMath.forwardFromYawPitch(lobbyOrbitYawDeg, -10f)
        val eye = pivot - forward * 3.85f + Vec3(0f, 0.25f, 0f)
        return CameraPose(
            eye = eye,
            lookTarget = Vec3(stagePos.x - 0.35f, stagePos.y + 1.08f, stagePos.z),
            fovDeg = 50f,
        )
    }
}
