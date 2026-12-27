package com.xfire.game.character

import com.xfire.game.core.Vec2
import com.xfire.game.world.SolaraIslandGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterAndCameraTest {
    @Test
    fun characterRunsJumpsCrouchesAndTriggersFootsteps() {
        val world = SolaraIslandGenerator.generate()
        val controller = CharacterController(world.data.trainingPlayerSpawn, sprintBonusMultiplier = 1.08f)
        val startPos = controller.position

        var footsteps = 0
        repeat(45) {
            if (controller.step(0.016f, MovementInput(moveStick = Vec2(0f, -1f), sprintPressed = true), 0f, 1.0f, world)) {
                footsteps++
            }
        }
        assertTrue(controller.position.z < startPos.z - 3f)
        assertEquals(LocomotionStance.SPRINT, controller.stance)
        assertTrue(footsteps >= 1)

        controller.step(0.016f, MovementInput(jumpPressed = true), 0f, 1.0f, world)
        assertEquals(LocomotionStance.JUMP, controller.stance)
        assertTrue(controller.velocity.y > 4f)

        repeat(60) {
            controller.step(0.016f, MovementInput(crouchToggled = true), 0f, 1.0f, world)
        }
        assertTrue(controller.isGrounded)
        assertEquals(LocomotionStance.CROUCH, controller.stance)
    }

    @Test
    fun cameraControllerAppliesLookAdsZoomAndGroundClamping() {
        val world = SolaraIslandGenerator.generate()
        val cam = CameraController()
        val initialYaw = cam.yawDeg
        cam.applyLookDelta(100f, 40f, sensitivity = 1.0f, invertY = false, isAds = false)
        assertTrue(cam.yawDeg != initialYaw)

        cam.applyRecoil(2.5f)
        repeat(20) {
            cam.computeGameplayCamera(0.03f, world.data.trainingPlayerSpawn, false, true, 36f, world)
        }
        val adsPose = cam.computeGameplayCamera(0.03f, world.data.trainingPlayerSpawn, false, true, 36f, world)
        assertTrue(adsPose.fovDeg < 45f)
        assertTrue(adsPose.eye.y >= world.terrainHeightAt(adsPose.eye.x, adsPose.eye.z))
    }
}
