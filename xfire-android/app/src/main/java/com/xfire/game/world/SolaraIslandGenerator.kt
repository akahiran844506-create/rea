package com.xfire.game.world

import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class SolaraIslandWorld(
    val data: IslandWorldData,
) {
    fun terrainHeightAt(x: Float, z: Float): Float {
        val half = data.worldHalfSize
        val gx = GameMath.clamp((x + half) / data.cellSize, 0f, (data.gridResolution - 1).toFloat())
        val gz = GameMath.clamp((z + half) / data.cellSize, 0f, (data.gridResolution - 1).toFloat())
        val x0 = gx.toInt().coerceIn(0, data.gridResolution - 2)
        val z0 = gz.toInt().coerceIn(0, data.gridResolution - 2)
        val tx = gx - x0
        val tz = gz - z0

        val n = data.gridResolution
        val h00 = data.heights[z0 * n + x0]
        val h10 = data.heights[z0 * n + (x0 + 1)]
        val h01 = data.heights[(z0 + 1) * n + x0]
        val h11 = data.heights[(z0 + 1) * n + (x0 + 1)]

        val hx0 = h00 + (h10 - h00) * tx
        val hx1 = h01 + (h11 - h01) * tx
        return hx0 + (hx1 - hx0) * tz
    }

    fun surfaceHeightAt(x: Float, z: Float, currentY: Float = 999f): Float {
        var h = terrainHeightAt(x, z)
        for (deck in data.bridgeDecks) {
            if (x >= deck.minX && x <= deck.maxX && z >= deck.minZ && z <= deck.maxZ) {
                if (currentY >= deck.topY - 1.4f) {
                    h = max(h, deck.topY)
                }
            }
        }
        return h
    }

    fun terrainNormalAt(x: Float, z: Float): Vec3 {
        val eps = 1.6f
        val hL = terrainHeightAt(x - eps, z)
        val hR = terrainHeightAt(x + eps, z)
        val hD = terrainHeightAt(x, z - eps)
        val hU = terrainHeightAt(x, z + eps)
        return Vec3(hL - hR, 2f * eps, hD - hU).normalized()
    }

    fun biomeAt(x: Float, z: Float): BiomeType {
        val half = data.worldHalfSize
        val ix = ((x + half) / data.cellSize).toInt().coerceIn(0, data.gridResolution - 1)
        val iz = ((z + half) / data.cellSize).toInt().coerceIn(0, data.gridResolution - 1)
        return data.biomes[iz * data.gridResolution + ix]
    }

    fun resolveHorizontalCollision(pos: Vec3, radius: Float, feetY: Float): Vec3 {
        var rx = pos.x
        var rz = pos.z

        val maxBound = data.worldHalfSize - 12f
        rx = GameMath.clamp(rx, -maxBound, maxBound)
        rz = GameMath.clamp(rz, -maxBound, maxBound)

        for (box in data.boxes) {
            if (box.isWalkableDeck) continue
            if (feetY >= box.topY - 0.15f || feetY + 1.7f <= box.baseY) continue
            val closestX = GameMath.clamp(rx, box.minX, box.maxX)
            val closestZ = GameMath.clamp(rz, box.minZ, box.maxZ)
            val dx = rx - closestX
            val dz = rz - closestZ
            val distSq = dx * dx + dz * dz
            if (distSq < radius * radius) {
                val dist = sqrt(distSq)
                if (dist > 1e-4f) {
                    val push = radius - dist
                    rx += (dx / dist) * push
                    rz += (dz / dist) * push
                } else {
                    val pushLeft = abs(rx - box.minX)
                    val pushRight = abs(box.maxX - rx)
                    val pushTop = abs(rz - box.minZ)
                    val pushBottom = abs(box.maxZ - rz)
                    val minPush = min(min(pushLeft, pushRight), min(pushTop, pushBottom))
                    when (minPush) {
                        pushLeft -> rx = box.minX - radius
                        pushRight -> rx = box.maxX + radius
                        pushTop -> rz = box.minZ - radius
                        else -> rz = box.maxZ + radius
                    }
                }
            }
        }

        for (cyl in data.cylinders) {
            if (feetY >= cyl.baseY + cyl.height || feetY + 1.7f <= cyl.baseY) continue
            val dx = rx - cyl.x
            val dz = rz - cyl.z
            val minSep = radius + cyl.radius
            val distSq = dx * dx + dz * dz
            if (distSq < minSep * minSep) {
                val dist = sqrt(distSq).coerceAtLeast(1e-4f)
                val push = minSep - dist
                rx += (dx / dist) * push
                rz += (dz / dist) * push
            }
        }

        return Vec3(rx, pos.y, rz)
    }

    fun raycastFirstHit(origin: Vec3, dir: Vec3, maxDist: Float): Float {
        var bestT = maxDist
        val step = 1.6f
        var t = 1.0f
        while (t < maxDist) {
            val px = origin.x + dir.x * t
            val py = origin.y + dir.y * t
            val pz = origin.z + dir.z * t
            if (py <= terrainHeightAt(px, pz)) {
                bestT = t
                break
            }
            t += step
        }

        for (box in data.boxes) {
            if (box.isWalkableDeck) continue
            val hit = intersectRayBox(origin, dir, box)
            if (hit != null && hit < bestT) {
                bestT = hit
            }
        }

        for (cyl in data.cylinders) {
            val hit = intersectRayCylinder(origin, dir, cyl)
            if (hit != null && hit < bestT) {
                bestT = hit
            }
        }
        return bestT
    }

    private fun intersectRayBox(origin: Vec3, dir: Vec3, box: BoxVolume): Float? {
        var tMin = 0f
        var tMax = Float.MAX_VALUE
        val axes = arrayOf(
            Triple(origin.x, dir.x, box.minX to box.maxX),
            Triple(origin.y, dir.y, box.baseY to box.topY),
            Triple(origin.z, dir.z, box.minZ to box.maxZ),
        )
        for ((o, d, bounds) in axes) {
            if (abs(d) < 1e-5f) {
                if (o < bounds.first || o > bounds.second) return null
            } else {
                var t1 = (bounds.first - o) / d
                var t2 = (bounds.second - o) / d
                if (t1 > t2) {
                    val tmp = t1
                    t1 = t2
                    t2 = tmp
                }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return null
            }
        }
        return if (tMin >= 0f) tMin else null
    }

    private fun intersectRayCylinder(origin: Vec3, dir: Vec3, cyl: CylinderObstacle): Float? {
        val ox = origin.x - cyl.x
        val oz = origin.z - cyl.z
        val a = dir.x * dir.x + dir.z * dir.z
        if (a < 1e-6f) return null
        val b = 2f * (ox * dir.x + oz * dir.z)
        val c = ox * ox + oz * oz - cyl.radius * cyl.radius
        val disc = b * b - 4f * a * c
        if (disc < 0f) return null
        val t = (-b - sqrt(disc)) / (2f * a)
        if (t <= 0f) return null
        val hitY = origin.y + dir.y * t
        return if (hitY in cyl.baseY..(cyl.baseY + cyl.height)) t else null
    }
}

object SolaraIslandGenerator {
    private const val WORLD_HALF = 220f
    private const val GRID_RES = 89

    fun generate(): SolaraIslandWorld {
        val cellSize = (WORLD_HALF * 2f) / (GRID_RES - 1)
        val heights = FloatArray(GRID_RES * GRID_RES)
        val biomes = Array(GRID_RES * GRID_RES) { BiomeType.JUNGLE }

        val pois = listOf(
            PointOfInterest("poi_coral", "Coral Bay", "Coastal Beach & Training Pier", Vec3(-88f, 3.2f, 82f), 46f, 0xFF38BDF8),
            PointOfInterest("poi_village", "Tideside Village", "Stilt Huts & Market Square", Vec3(74f, 4.4f, 64f), 44f, 0xFFFBBF24),
            PointOfInterest("poi_depot", "Helios Depot", "Industrial Containers & Hangars", Vec3(82f, 6.2f, -66f), 48f, 0xFFFF5A1F),
            PointOfInterest("poi_crest", "Volcanic Crest", "Highland Ridge & Radar Bunker", Vec3(-12f, 17.8f, -112f), 46f, 0xFFA855F7),
            PointOfInterest("poi_canopy", "Verdant Canopy", "Dense Jungle Clearing", Vec3(-84f, 6.8f, -44f), 44f, 0xFF22C55E),
            PointOfInterest("poi_bridges", "Twin Bridges", "Sunken River Crossings", Vec3(0f, 3.8f, 0f), 32f, 0xFF00E5FF),
        )

        for (iz in 0 until GRID_RES) {
            val z = -WORLD_HALF + iz * cellSize
            for (ix in 0 until GRID_RES) {
                val x = -WORLD_HALF + ix * cellSize
                val (h, biome) = evaluateTerrain(x, z)
                heights[iz * GRID_RES + ix] = h
                biomes[iz * GRID_RES + ix] = biome
            }
        }

        val tempWorld = SolaraIslandWorld(
            IslandWorldData(
                worldHalfSize = WORLD_HALF,
                gridResolution = GRID_RES,
                cellSize = cellSize,
                heights = heights,
                biomes = biomes,
                pois = pois,
                boxes = emptyList(),
                bridgeDecks = emptyList(),
                cylinders = emptyList(),
                lootSpawnPoints = emptyList(),
                botSpawnPoints = emptyList(),
                playerDefaultSpawn = Vec3.ZERO,
                trainingPlayerSpawn = Vec3.ZERO,
                trainingTargets = emptyList(),
                lobbyStageCenter = Vec3.ZERO,
            ),
        )

        val boxes = mutableListOf<BoxVolume>()
        val bridgeDecks = mutableListOf<BoxVolume>()
        val cylinders = mutableListOf<CylinderObstacle>()
        val lootPoints = mutableListOf<Vec3>()

        fun addBox(
            id: String,
            cx: Float,
            cz: Float,
            sx: Float,
            sy: Float,
            sz: Float,
            colorRgb: Int,
            accentRgb: Int,
            isWalkable: Boolean = false,
            yOverride: Float? = null,
        ) {
            val baseY = yOverride ?: tempWorld.terrainHeightAt(cx, cz)
            val box = BoxVolume(
                id = id,
                minX = cx - sx * 0.5f,
                maxX = cx + sx * 0.5f,
                minZ = cz - sz * 0.5f,
                maxZ = cz + sz * 0.5f,
                baseY = baseY - 0.3f,
                topY = baseY + sy,
                colorRgb = colorRgb,
                accentRgb = accentRgb,
                isWalkableDeck = isWalkable,
                isRoofedBuilding = sy >= 3.2f && !isWalkable,
            )
            boxes += box
            if (isWalkable) bridgeDecks += box
        }

        // Twin Walkable Bridges spanning the Sunken River
        val southBridgeZ = 44f
        val southRiverX = riverCenterX(southBridgeZ)
        addBox("bridge_south_deck", southRiverX, southBridgeZ, 30f, 1.3f, 7.2f, 0x8C5E3C, 0xC49A6C, isWalkable = true, yOverride = 2.6f)
        addBox("bridge_south_rail_n", southRiverX, southBridgeZ - 3.3f, 30f, 1.0f, 0.5f, 0x57412D, 0xF59E0B, yOverride = 3.9f)
        addBox("bridge_south_rail_s", southRiverX, southBridgeZ + 3.3f, 30f, 1.0f, 0.5f, 0x57412D, 0xF59E0B, yOverride = 3.9f)

        val northBridgeZ = -58f
        val northRiverX = riverCenterX(northBridgeZ)
        addBox("bridge_north_deck", northRiverX, northBridgeZ, 30f, 1.3f, 7.2f, 0x64748B, 0x38BDF8, isWalkable = true, yOverride = 3.2f)
        addBox("bridge_north_rail_n", northRiverX, northBridgeZ - 3.3f, 30f, 1.0f, 0.5f, 0x334155, 0x00E5FF, yOverride = 4.5f)
        addBox("bridge_north_rail_s", northRiverX, northBridgeZ + 3.3f, 30f, 1.0f, 0.5f, 0x334155, 0x00E5FF, yOverride = 4.5f)

        // Tideside Village Structures
        val villageCoords = listOf(
            Triple(60f, 54f, 8.5f to 7.0f),
            Triple(82f, 52f, 7.5f to 8.5f),
            Triple(68f, 76f, 9.0f to 6.8f),
            Triple(88f, 74f, 6.8f to 6.8f),
            Triple(52f, 68f, 5.2f to 4.5f),
        )
        villageCoords.forEachIndexed { idx, (vx, vz, dims) ->
            addBox("village_hut_$idx", vx, vz, dims.first, 4.2f, dims.second, 0xB8926A, 0xD97706)
            lootPoints += Vec3(vx + dims.first * 0.5f + 2.2f, tempWorld.terrainHeightAt(vx + dims.first * 0.5f + 2.2f, vz), vz)
        }

        // Helios Depot Industrial Containers, Hangars & Watchtowers
        addBox("depot_hangar_a", 74f, -72f, 14f, 6.5f, 10f, 0x475569, 0xFF5A1F)
        addBox("depot_hangar_b", 96f, -54f, 12f, 5.8f, 9.5f, 0x334155, 0xFBBF24)
        addBox("depot_container_1", 62f, -52f, 6.5f, 3.0f, 2.8f, 0xB91C1C, 0xFCA5A5)
        addBox("depot_container_2", 70f, -48f, 6.5f, 3.0f, 2.8f, 0x0369A1, 0x7DD3FC)
        addBox("depot_container_3", 82f, -86f, 6.5f, 3.0f, 2.8f, 0x0F766E, 0x5EEAD4)
        addBox("depot_watchtower", 58f, -82f, 4.5f, 8.2f, 4.5f, 0x1E293B, 0x00E5FF)
        cylinders += CylinderObstacle("depot_silo_1", 98f, tempWorld.terrainHeightAt(98f, -78f), -78f, 3.1f, 7.2f, 0x64748B, 0xF97316)
        cylinders += CylinderObstacle("depot_silo_2", 106f, tempWorld.terrainHeightAt(106f, -76f), -76f, 2.8f, 6.4f, 0x64748B, 0x38BDF8)
        lootPoints += listOf(
            Vec3(66f, tempWorld.terrainHeightAt(66f, -60f), -60f),
            Vec3(84f, tempWorld.terrainHeightAt(84f, -66f), -66f),
            Vec3(90f, tempWorld.terrainHeightAt(90f, -46f), -46f),
            Vec3(60f, tempWorld.terrainHeightAt(60f, -74f), -74f),
        )

        // Volcanic Crest Bunker & Outpost
        addBox("crest_bunker", -12f, -112f, 10f, 4.5f, 8f, 0x3F3F46, 0xA855F7)
        addBox("crest_wall_w", -24f, -104f, 4.5f, 2.2f, 2.0f, 0x52525B, 0xF59E0B)
        addBox("crest_wall_e", 4f, -106f, 4.5f, 2.2f, 2.0f, 0x52525B, 0xF59E0B)
        lootPoints += listOf(
            Vec3(-12f, tempWorld.terrainHeightAt(-12f, -102f), -102f),
            Vec3(-20f, tempWorld.terrainHeightAt(-20f, -112f), -112f),
        )

        // Coral Bay Firing Range & Coastal Cover (Training + Match)
        addBox("coral_range_deck", -88f, 82f, 26f, 0.5f, 18f, 0x475569, 0x00E5FF, isWalkable = true, yOverride = 2.9f)
        addBox("coral_barricade_1", -94f, 76f, 3.6f, 1.35f, 0.9f, 0x1E293B, 0xFF5A1F, yOverride = 3.4f)
        addBox("coral_barricade_2", -82f, 76f, 3.6f, 1.35f, 0.9f, 0x1E293B, 0x00E5FF, yOverride = 3.4f)
        addBox("coral_supply_hut", -108f, 84f, 6.2f, 3.6f, 5.4f, 0x854D0E, 0xFACC15)
        lootPoints += listOf(
            Vec3(-96f, tempWorld.terrainHeightAt(-96f, 84f), 84f),
            Vec3(-78f, tempWorld.terrainHeightAt(-78f, 86f), 86f),
            Vec3(-102f, tempWorld.terrainHeightAt(-102f, 74f), 74f),
        )

        // Verdant Canopy & Roadside Tactical Cover
        addBox("canopy_cabin", -82f, -44f, 7.2f, 4.0f, 6.4f, 0x6B4423, 0x22C55E)
        addBox("mid_checkpoint", -26f, 14f, 5.0f, 2.8f, 4.5f, 0x475569, 0xFF5A1F)
        lootPoints += listOf(
            Vec3(-74f, tempWorld.terrainHeightAt(-74f, -44f), -44f),
            Vec3(-88f, tempWorld.terrainHeightAt(-88f, -34f), -34f),
            Vec3(-22f, tempWorld.terrainHeightAt(-22f, 18f), 18f),
            Vec3(18f, tempWorld.terrainHeightAt(18f, -20f), -20f),
            Vec3(southRiverX, 3.9f, southBridgeZ),
            Vec3(northRiverX, 4.5f, northBridgeZ),
            Vec3(26f, tempWorld.terrainHeightAt(26f, 44f), 44f),
            Vec3(-48f, tempWorld.terrainHeightAt(-48f, 46f), 46f),
        )

        // Procedural Tropical Palms, Forest Trees & Boulders (deterministic seed math)
        for (i in 0 until 86) {
            val angle = i * 2.39996f
            val dist = 24f + ((i * 37) % 135).toFloat()
            val px = cos(angle) * dist
            val pz = sin(angle) * dist
            val h = tempWorld.terrainHeightAt(px, pz)
            val b = tempWorld.biomeAt(px, pz)
            if (h < 1.2f || b == BiomeType.RIVER || b == BiomeType.ROAD) continue
            val nearBox = boxes.any {
                px >= it.minX - 4f && px <= it.maxX + 4f && pz >= it.minZ - 4f && pz <= it.maxZ + 4f
            }
            if (nearBox) continue

            if (i % 4 == 0 || b == BiomeType.MOUNTAIN) {
                val r = 1.3f + (i % 3) * 0.45f
                cylinders += CylinderObstacle(
                    id = "rock_$i",
                    x = px,
                    baseY = h - 0.3f,
                    z = pz,
                    radius = r,
                    height = r * 1.4f,
                    trunkColorRgb = 0x6B7280,
                    canopyColorRgb = 0x4B5563,
                    isRock = true,
                )
            } else {
                val treeH = if (b == BiomeType.BEACH) 7.5f else 6.5f + (i % 4)
                cylinders += CylinderObstacle(
                    id = "tree_$i",
                    x = px,
                    baseY = h - 0.2f,
                    z = pz,
                    radius = 0.65f,
                    height = treeH,
                    trunkColorRgb = if (b == BiomeType.BEACH) 0x8D6E63 else 0x5D4037,
                    canopyColorRgb = if (b == BiomeType.BEACH) 0x4CAF50 else 0x1E7F43,
                    isPalmTree = true,
                )
            }
        }

        val botSpawns = listOf(
            Vec3(68f, tempWorld.terrainHeightAt(68f, 64f), 64f),
            Vec3(86f, tempWorld.terrainHeightAt(86f, 44f), 44f),
            Vec3(72f, tempWorld.terrainHeightAt(72f, -58f), -58f),
            Vec3(94f, tempWorld.terrainHeightAt(94f, -72f), -72f),
            Vec3(34f, tempWorld.terrainHeightAt(34f, -92f), -92f),
            Vec3(-16f, tempWorld.terrainHeightAt(-16f, -96f), -96f),
            Vec3(-58f, tempWorld.terrainHeightAt(-58f, -76f), -76f),
            Vec3(-84f, tempWorld.terrainHeightAt(-84f, -32f), -32f),
            Vec3(-62f, tempWorld.terrainHeightAt(-62f, 22f), 22f),
            Vec3(-32f, tempWorld.terrainHeightAt(-32f, 52f), 52f),
            Vec3(26f, tempWorld.terrainHeightAt(26f, 58f), 58f),
            Vec3(46f, tempWorld.terrainHeightAt(46f, -12f), -12f),
            Vec3(-38f, tempWorld.terrainHeightAt(-38f, -16f), -16f),
            Vec3(18f, tempWorld.terrainHeightAt(18f, -44f), -44f),
            Vec3(52f, tempWorld.terrainHeightAt(52f, 88f), 88f),
        )

        val trainingPlayerSpawn = Vec3(-88f, 3.45f, 88f)
        val trainingTargets = listOf(
            TrainingTargetSpec("tgt_close_l", Vec3(-95f, 3.45f, 68f), 0f, 0f, 90f, false, "20m"),
            TrainingTargetSpec("tgt_close_r", Vec3(-81f, 3.45f, 68f), 0f, 0f, 90f, false, "20m"),
            TrainingTargetSpec("tgt_mid_move", Vec3(-88f, tempWorld.terrainHeightAt(-88f, 48f), 48f), 8.5f, 1.4f, 120f, true, "40m"),
            TrainingTargetSpec("tgt_far_move", Vec3(-88f, tempWorld.terrainHeightAt(-88f, 28f), 28f), 11f, 1.8f, 150f, true, "60m"),
            TrainingTargetSpec("tgt_sniper", Vec3(-74f, tempWorld.terrainHeightAt(-74f, 14f), 14f), 5f, 0.9f, 140f, true, "75m"),
        )

        val defaultSpawn = Vec3(-92f, tempWorld.surfaceHeightAt(-92f, 80f, 5f), 80f)
        val lobbyStage = Vec3(-88f, 3.45f, 82f)

        return SolaraIslandWorld(
            IslandWorldData(
                worldHalfSize = WORLD_HALF,
                gridResolution = GRID_RES,
                cellSize = cellSize,
                heights = heights,
                biomes = biomes,
                pois = pois,
                boxes = boxes,
                bridgeDecks = bridgeDecks,
                cylinders = cylinders,
                lootSpawnPoints = lootPoints,
                botSpawnPoints = botSpawns,
                playerDefaultSpawn = defaultSpawn,
                trainingPlayerSpawn = trainingPlayerSpawn,
                trainingTargets = trainingTargets,
                lobbyStageCenter = lobbyStage,
            ),
        )
    }

    private fun riverCenterX(z: Float): Float = sin(z * 0.025f) * 14f - 4f

    private fun evaluateTerrain(x: Float, z: Float): Pair<Float, BiomeType> {
        val radialDist = sqrt((x * x) / (155f * 155f) + (z * z) / (150f * 150f))
        val coastlineNoise = 0.08f * sin(x * 0.045f) * cos(z * 0.042f) + 0.04f * cos((x + z) * 0.03f)
        val islandFactor = GameMath.clamp(1.12f - (radialDist + coastlineNoise), 0f, 1f)

        if (islandFactor <= 0.08f) {
            return -2.2f to BiomeType.OCEAN
        }

        var h = 2.6f * GameMath.smoothstep(0.08f, 0.34f, islandFactor) +
            3.2f * islandFactor +
            1.35f * sin(x * 0.034f) * cos(z * 0.031f) +
            0.55f * sin(x * 0.09f + z * 0.07f)

        // Volcanic Crest mountain massif in North
        val mDx = (x + 12f) / 48f
        val mDz = (z + 112f) / 38f
        val mountainDistSq = mDx * mDx + mDz * mDz
        if (mountainDistSq < 1.35f) {
            val peak = 15.5f * GameMath.smoothstep(1.35f, 0.0f, mountainDistSq)
            h += peak
        }

        // Flatten playable zones smoothly
        val coralDist = sqrt((x + 88f) * (x + 88f) + (z - 76f) * (z - 76f))
        if (coralDist < 36f) {
            val blend = GameMath.smoothstep(36f, 16f, coralDist)
            h = GameMath.lerp(h, 2.9f, blend)
        }

        val depotDist = sqrt((x - 80f) * (x - 80f) + (z + 66f) * (z + 66f))
        if (depotDist < 36f) {
            val blend = GameMath.smoothstep(36f, 16f, depotDist)
            h = GameMath.lerp(h, 5.2f, blend)
        }

        val villageDist = sqrt((x - 74f) * (x - 74f) + (z - 64f) * (z - 64f))
        if (villageDist < 34f) {
            val blend = GameMath.smoothstep(34f, 15f, villageDist)
            h = GameMath.lerp(h, 3.8f, blend)
        }

        // Sunken River channel
        val rx = riverCenterX(z)
        val riverDist = abs(x - rx)
        val riverWidth = 9.5f + 2.0f * sin(z * 0.05f)
        if (riverDist < riverWidth && abs(z) < 135f) {
            val carve = GameMath.smoothstep(riverWidth, 2.5f, riverDist)
            h = GameMath.lerp(h, -1.6f, carve)
            if (carve > 0.45f) {
                return h to BiomeType.RIVER
            }
        }

        // Island Road ring
        val roadDistSouth = abs(z - 44f)
        val roadDistNorth = abs(z + 58f)
        val isRoad = ((roadDistSouth < 3.6f && x in -86f..80f) ||
            (roadDistNorth < 3.6f && x in -82f..86f) ||
            (abs(x - 76f) < 3.4f && z in -58f..62f) ||
            (abs(x + 84f) < 3.4f && z in -58f..74f)) && h > 1.4f
        if (isRoad) {
            return h to BiomeType.ROAD
        }

        val biome = when {
            h < 1.9f -> BiomeType.BEACH
            mountainDistSq < 0.78f && h > 9.0f -> BiomeType.MOUNTAIN
            depotDist < 32f -> BiomeType.INDUSTRIAL
            villageDist < 30f -> BiomeType.VILLAGE
            else -> BiomeType.JUNGLE
        }
        return h to biome
    }
}
