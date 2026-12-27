package com.xfire.game.world

import com.xfire.game.core.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SolaraIslandGeneratorTest {
    @Test
    fun islandGeneratesAllPoisBridgesBuildingsAndTrainingTargets() {
        val world = SolaraIslandGenerator.generate()
        assertEquals(6, world.data.pois.size)
        assertEquals(2, world.data.bridgeDecks.count { it.id.startsWith("bridge_") })
        assertTrue(world.data.boxes.size >= 14)
        assertTrue(world.data.cylinders.size >= 40)
        assertTrue(world.data.lootSpawnPoints.size >= 12)
        assertEquals(5, world.data.trainingTargets.size)
    }

    @Test
    fun walkableBridgeDeckRaisesSurfaceAboveRiverChannel() {
        val world = SolaraIslandGenerator.generate()
        val southBridge = world.data.bridgeDecks.first { it.id == "bridge_south_deck" }
        val underRiver = world.terrainHeightAt(southBridge.centerX, southBridge.centerZ)
        val onBridge = world.surfaceHeightAt(southBridge.centerX, southBridge.centerZ, southBridge.topY)

        assertTrue("Expected sunken river below sea level, was $underRiver", underRiver < 0f)
        assertEquals(southBridge.topY, onBridge, 0.01f)
    }

    @Test
    fun horizontalCollisionPushesPlayerOutOfBuildings() {
        val world = SolaraIslandGenerator.generate()
        val hut = world.data.boxes.first { it.id == "village_hut_0" }
        val inside = Vec3(hut.centerX, hut.baseY + 0.4f, hut.centerZ)
        val resolved = world.resolveHorizontalCollision(inside, radius = 0.55f, feetY = hut.baseY + 0.4f)

        val stillInsideX = resolved.x > hut.minX && resolved.x < hut.maxX
        val stillInsideZ = resolved.z > hut.minZ && resolved.z < hut.maxZ
        assertTrue(!(stillInsideX && stillInsideZ))
    }

    @Test
    fun raycastDetectsSolidBuildingOcclusion() {
        val world = SolaraIslandGenerator.generate()
        val hangar = world.data.boxes.first { it.id == "depot_hangar_a" }
        val origin = Vec3(hangar.centerX, hangar.baseY + 2f, hangar.maxZ + 12f)
        val hitDist = world.raycastFirstHit(origin, Vec3(0f, 0f, -1f), 50f)
        assertTrue("Expected raycast hit near 12m, got $hitDist", hitDist in 11f..13f)
    }
}
