package com.xfire.game.world

import com.xfire.game.core.Vec3

enum class BiomeType(val label: String) {
    OCEAN("Tropical Sea"),
    BEACH("Coral Beach"),
    JUNGLE("Verdant Canopy"),
    RIVER("Sunken River"),
    MOUNTAIN("Volcanic Crest"),
    VILLAGE("Tideside Village"),
    INDUSTRIAL("Helios Depot"),
    ROAD("Island Road"),
}

data class PointOfInterest(
    val id: String,
    val name: String,
    val subtitle: String,
    val center: Vec3,
    val radius: Float,
    val accentColorHex: Long,
)

data class BoxVolume(
    val id: String,
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val baseY: Float,
    val topY: Float,
    val colorRgb: Int,
    val accentRgb: Int,
    val isWalkableDeck: Boolean = false,
    val isRoofedBuilding: Boolean = false,
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val sizeX: Float get() = maxX - minX
    val sizeY: Float get() = topY - baseY
    val sizeZ: Float get() = maxZ - minZ
}

data class CylinderObstacle(
    val id: String,
    val x: Float,
    val baseY: Float,
    val z: Float,
    val radius: Float,
    val height: Float,
    val trunkColorRgb: Int,
    val canopyColorRgb: Int,
    val isPalmTree: Boolean = false,
    val isRock: Boolean = false,
)

data class TrainingTargetSpec(
    val id: String,
    val basePosition: Vec3,
    val patrolAmplitudeX: Float,
    val patrolSpeed: Float,
    val maxHp: Float,
    val armored: Boolean,
    val distanceLabel: String,
)

data class IslandWorldData(
    val worldHalfSize: Float,
    val gridResolution: Int,
    val cellSize: Float,
    val heights: FloatArray,
    val biomes: Array<BiomeType>,
    val pois: List<PointOfInterest>,
    val boxes: List<BoxVolume>,
    val bridgeDecks: List<BoxVolume>,
    val cylinders: List<CylinderObstacle>,
    val lootSpawnPoints: List<Vec3>,
    val botSpawnPoints: List<Vec3>,
    val playerDefaultSpawn: Vec3,
    val trainingPlayerSpawn: Vec3,
    val trainingTargets: List<TrainingTargetSpec>,
    val lobbyStageCenter: Vec3,
)
