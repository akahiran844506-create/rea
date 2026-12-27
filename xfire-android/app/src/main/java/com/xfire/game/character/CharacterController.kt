package com.xfire.game.character

import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec2
import com.xfire.game.core.Vec3
import com.xfire.game.world.SolaraIslandWorld
import kotlin.math.atan2
import kotlin.math.sqrt

data class MovementInput(
    val moveStick: Vec2 = Vec2(),
    val sprintPressed: Boolean = false,
    val jumpPressed: Boolean = false,
    val crouchToggled: Boolean = false,
    val isAiming: Boolean = false,
)

class CharacterController(
    initialPosition: Vec3,
    private val sprintBonusMultiplier: Float = 1.0f,
) {
    var position: Vec3 = initialPosition
    var velocity: Vec3 = Vec3.ZERO
    var facingYawDeg: Float = 0f
    var isGrounded: Boolean = true
    var isCrouching: Boolean = false
    var stance: LocomotionStance = LocomotionStance.IDLE
    var animPhase: Float = 0f
    var distanceSinceFootstep: Float = 0f

    fun step(
        dt: Float,
        input: MovementInput,
        cameraYawDeg: Float,
        weaponMoveMultiplier: Float,
        world: SolaraIslandWorld,
    ): Boolean {
        var footstepTriggered = false
        isCrouching = input.crouchToggled

        val stickLen = input.moveStick.length().coerceAtMost(1f)
        val camForward = GameMath.forwardHorizontal(cameraYawDeg)
        val camRight = GameMath.rightHorizontal(cameraYawDeg)

        val wishDir = if (stickLen > 0.08f) {
            (camForward * (-input.moveStick.y) + camRight * input.moveStick.x).normalized()
        } else {
            Vec3.ZERO
        }

        val inWater = world.terrainHeightAt(position.x, position.z) < -0.15f &&
            world.surfaceHeightAt(position.x, position.z, position.y) < 0.2f

        val baseSpeed = when {
            isCrouching -> 3.4f
            input.isAiming -> 4.2f
            input.sprintPressed && stickLen > 0.65f && input.moveStick.y <= 0.25f ->
                8.2f * sprintBonusMultiplier
            stickLen > 0.65f -> 6.1f * sprintBonusMultiplier
            stickLen > 0.08f -> 3.6f
            else -> 0f
        } * weaponMoveMultiplier * (if (inWater) 0.72f else 1.0f)

        val horizSpeed = baseSpeed * stickLen
        val vx = wishDir.x * horizSpeed
        val vz = wishDir.z * horizSpeed

        var vy = velocity.y
        if (input.jumpPressed && isGrounded) {
            vy = 8.9f
            isGrounded = false
            isCrouching = false
        }
        vy -= 24.0f * dt

        val candidateX = position.x + vx * dt
        val candidateZ = position.z + vz * dt
        val resolvedHoriz = world.resolveHorizontalCollision(
            pos = Vec3(candidateX, position.y, candidateZ),
            radius = 0.55f,
            feetY = position.y,
        )

        var nextY = position.y + vy * dt
        val groundY = world.surfaceHeightAt(resolvedHoriz.x, resolvedHoriz.z, position.y)
        if (nextY <= groundY) {
            nextY = groundY
            vy = 0f
            isGrounded = true
        } else {
            isGrounded = false
        }

        val movedDist = sqrt(
            (resolvedHoriz.x - position.x) * (resolvedHoriz.x - position.x) +
                (resolvedHoriz.z - position.z) * (resolvedHoriz.z - position.z),
        )
        position = Vec3(resolvedHoriz.x, nextY, resolvedHoriz.z)
        velocity = Vec3(vx, vy, vz)

        if (input.isAiming) {
            facingYawDeg = GameMath.lerpAngleDeg(facingYawDeg, cameraYawDeg, dt * 16f)
        } else if (wishDir.lengthSq() > 0.01f) {
            val moveYaw = atan2(wishDir.x, -wishDir.z) * GameMath.RAD_TO_DEG
            facingYawDeg = GameMath.lerpAngleDeg(facingYawDeg, moveYaw, dt * 12f)
        }

        stance = when {
            !isGrounded -> LocomotionStance.JUMP
            isCrouching -> LocomotionStance.CROUCH
            input.isAiming && horizSpeed < 0.4f -> LocomotionStance.AIM
            horizSpeed > 6.8f -> LocomotionStance.SPRINT
            horizSpeed > 3.9f -> LocomotionStance.RUN
            horizSpeed > 0.35f -> LocomotionStance.WALK
            else -> LocomotionStance.IDLE
        }

        animPhase += dt * (1.0f + horizSpeed * 0.16f)
        if (isGrounded && movedDist > 0.005f) {
            distanceSinceFootstep += movedDist
            val stepInterval = if (stance == LocomotionStance.SPRINT) 1.85f else 2.25f
            if (distanceSinceFootstep >= stepInterval) {
                distanceSinceFootstep = 0f
                footstepTriggered = true
            }
        }
        return footstepTriggered
    }
}
