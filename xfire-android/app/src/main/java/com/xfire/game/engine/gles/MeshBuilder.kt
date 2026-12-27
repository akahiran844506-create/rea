package com.xfire.game.engine.gles

import android.opengl.GLES30
import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec3
import com.xfire.game.world.BiomeType
import com.xfire.game.world.SolaraIslandWorld
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GpuMesh(
    vertices: FloatArray,
    indices: ShortArray,
    private val hasNormals: Boolean = true,
) {
    val indexCount: Int = indices.size
    val triangleCount: Int = indices.size / 3
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    private val ibo = IntArray(1)

    init {
        val vBuf: FloatBuffer = ByteBuffer
            .allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
            .apply { position(0) }

        val iBuf: ShortBuffer = ByteBuffer
            .allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .put(indices)
            .apply { position(0) }

        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glGenBuffers(1, ibo, 0)

        GLES30.glBindVertexArray(vao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

        if (hasNormals) {
            val stride = 9 * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 6 * 4)
        } else {
            val stride = 6 * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        }
        GLES30.glBindVertexArray(0)
    }

    fun draw() {
        GLES30.glBindVertexArray(vao[0])
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
    }

    fun dispose() {
        GLES30.glDeleteVertexArrays(1, vao, 0)
        GLES30.glDeleteBuffers(1, vbo, 0)
        GLES30.glDeleteBuffers(1, ibo, 0)
    }
}

data class TerrainChunkMesh(
    val mesh: GpuMesh,
    val center: Vec3,
    val radius: Float,
)

object MeshBuilder {
    fun buildUnitBox(rgbHex: Int = 0xFFFFFF): GpuMesh {
        val r = ((rgbHex shr 16) and 0xFF) / 255f
        val g = ((rgbHex shr 8) and 0xFF) / 255f
        val b = (rgbHex and 0xFF) / 255f

        val verts = floatArrayOf(
            // Front (+Z)
            -0.5f, -0.5f, 0.5f, 0f, 0f, 1f, r, g, b,
            0.5f, -0.5f, 0.5f, 0f, 0f, 1f, r, g, b,
            0.5f, 0.5f, 0.5f, 0f, 0f, 1f, r, g, b,
            -0.5f, 0.5f, 0.5f, 0f, 0f, 1f, r, g, b,
            // Back (-Z)
            0.5f, -0.5f, -0.5f, 0f, 0f, -1f, r, g, b,
            -0.5f, -0.5f, -0.5f, 0f, 0f, -1f, r, g, b,
            -0.5f, 0.5f, -0.5f, 0f, 0f, -1f, r, g, b,
            0.5f, 0.5f, -0.5f, 0f, 0f, -1f, r, g, b,
            // Top (+Y)
            -0.5f, 0.5f, 0.5f, 0f, 1f, 0f, r * 1.06f, g * 1.06f, b * 1.06f,
            0.5f, 0.5f, 0.5f, 0f, 1f, 0f, r * 1.06f, g * 1.06f, b * 1.06f,
            0.5f, 0.5f, -0.5f, 0f, 1f, 0f, r * 1.06f, g * 1.06f, b * 1.06f,
            -0.5f, 0.5f, -0.5f, 0f, 1f, 0f, r * 1.06f, g * 1.06f, b * 1.06f,
            // Bottom (-Y)
            -0.5f, -0.5f, -0.5f, 0f, -1f, 0f, r * 0.7f, g * 0.7f, b * 0.7f,
            0.5f, -0.5f, -0.5f, 0f, -1f, 0f, r * 0.7f, g * 0.7f, b * 0.7f,
            0.5f, -0.5f, 0.5f, 0f, -1f, 0f, r * 0.7f, g * 0.7f, b * 0.7f,
            -0.5f, -0.5f, 0.5f, 0f, -1f, 0f, r * 0.7f, g * 0.7f, b * 0.7f,
            // Right (+X)
            0.5f, -0.5f, 0.5f, 1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f,
            0.5f, -0.5f, -0.5f, 1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f,
            0.5f, 0.5f, -0.5f, 1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f,
            0.5f, 0.5f, 0.5f, 1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f,
            // Left (-X)
            -0.5f, -0.5f, -0.5f, -1f, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f,
            -0.5f, -0.5f, 0.5f, -1f, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f,
            -0.5f, 0.5f, 0.5f, -1f, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f,
            -0.5f, 0.5f, -0.5f, -1f, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f,
        )
        val idx = shortArrayOf(
            0, 1, 2, 0, 2, 3,
            4, 5, 6, 4, 6, 7,
            8, 9, 10, 8, 10, 11,
            12, 13, 14, 12, 14, 15,
            16, 17, 18, 16, 18, 19,
            20, 21, 22, 20, 22, 23,
        )
        return GpuMesh(verts, idx, hasNormals = true)
    }

    fun buildCylinder(segments: Int = 10, rgbHex: Int = 0xFFFFFF): GpuMesh {
        val r = ((rgbHex shr 16) and 0xFF) / 255f
        val g = ((rgbHex shr 8) and 0xFF) / 255f
        val b = (rgbHex and 0xFF) / 255f

        val verts = ArrayList<Float>((segments * 2 + 2) * 9)
        val idx = ArrayList<Short>(segments * 12)

        for (i in 0..segments) {
            val angle = (i.toFloat() / segments) * (2f * PI.toFloat())
            val nx = cos(angle)
            val nz = sin(angle)
            val x = nx * 0.5f
            val z = nz * 0.5f
            // Bottom ring
            verts.addAll(listOf(x, 0f, z, nx, 0f, nz, r * 0.85f, g * 0.85f, b * 0.85f))
            // Top ring
            verts.addAll(listOf(x, 1f, z, nx, 0f, nz, r, g, b))
        }
        for (i in 0 until segments) {
            val b0 = (i * 2).toShort()
            val t0 = (i * 2 + 1).toShort()
            val b1 = ((i + 1) * 2).toShort()
            val t1 = ((i + 1) * 2 + 1).toShort()
            idx.add(b0); idx.add(b1); idx.add(t1)
            idx.add(b0); idx.add(t1); idx.add(t0)
        }
        val topCenterIdx = ((segments + 1) * 2).toShort()
        verts.addAll(listOf(0f, 1f, 0f, 0f, 1f, 0f, r * 1.05f, g * 1.05f, b * 1.05f))
        for (i in 0 until segments) {
            val t0 = (i * 2 + 1).toShort()
            val t1 = ((i + 1) * 2 + 1).toShort()
            idx.add(topCenterIdx); idx.add(t1); idx.add(t0)
        }
        return GpuMesh(verts.toFloatArray(), idx.toShortArray(), hasNormals = true)
    }

    fun buildConeCanopy(segments: Int = 8, rgbHex: Int = 0xFFFFFF): GpuMesh {
        val r = ((rgbHex shr 16) and 0xFF) / 255f
        val g = ((rgbHex shr 8) and 0xFF) / 255f
        val b = (rgbHex and 0xFF) / 255f

        val verts = ArrayList<Float>()
        val idx = ArrayList<Short>()
        verts.addAll(listOf(0f, 1f, 0f, 0f, 1f, 0f, r * 1.08f, g * 1.08f, b * 1.08f))
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments) * (2f * PI.toFloat())
            val nx = cos(angle)
            val nz = sin(angle)
            verts.addAll(listOf(nx * 0.5f, 0f, nz * 0.5f, nx * 0.7f, 0.7f, nz * 0.7f, r * 0.85f, g * 0.85f, b * 0.85f))
        }
        for (i in 1..segments) {
            idx.add(0)
            idx.add((i + 1).toShort())
            idx.add(i.toShort())
        }
        return GpuMesh(verts.toFloatArray(), idx.toShortArray(), hasNormals = true)
    }

    fun buildTerrainChunks(world: SolaraIslandWorld, chunksPerAxis: Int = 4): List<TerrainChunkMesh> {
        val n = world.data.gridResolution
        val cellsPerChunk = (n - 1) / chunksPerAxis
        val half = world.data.worldHalfSize
        val cell = world.data.cellSize
        val result = mutableListOf<TerrainChunkMesh>()

        for (cz in 0 until chunksPerAxis) {
            for (cx in 0 until chunksPerAxis) {
                val startX = cx * cellsPerChunk
                val endX = if (cx == chunksPerAxis - 1) n - 1 else (cx + 1) * cellsPerChunk
                val startZ = cz * cellsPerChunk
                val endZ = if (cz == chunksPerAxis - 1) n - 1 else (cz + 1) * cellsPerChunk

                val spanX = endX - startX + 1
                val spanZ = endZ - startZ + 1
                val verts = FloatArray(spanX * spanZ * 9)
                var vPtr = 0

                var sumX = 0f
                var sumY = 0f
                var sumZ = 0f
                var minX = Float.MAX_VALUE
                var maxX = -Float.MAX_VALUE
                var minZ = Float.MAX_VALUE
                var maxZ = -Float.MAX_VALUE

                for (iz in startZ..endZ) {
                    val wz = -half + iz * cell
                    for (ix in startX..endX) {
                        val wx = -half + ix * cell
                        val wy = world.data.heights[iz * n + ix]
                        val normal = world.terrainNormalAt(wx, wz)
                        val biome = world.data.biomes[iz * n + ix]
                        val (cr, cg, cb) = biomeColor(biome, wy, normal.y)

                        verts[vPtr++] = wx
                        verts[vPtr++] = wy
                        verts[vPtr++] = wz
                        verts[vPtr++] = normal.x
                        verts[vPtr++] = normal.y
                        verts[vPtr++] = normal.z
                        verts[vPtr++] = cr
                        verts[vPtr++] = cg
                        verts[vPtr++] = cb

                        sumX += wx
                        sumY += wy
                        sumZ += wz
                        if (wx < minX) minX = wx
                        if (wx > maxX) maxX = wx
                        if (wz < minZ) minZ = wz
                        if (wz > maxZ) maxZ = wz
                    }
                }

                val quadCount = (spanX - 1) * (spanZ - 1)
                val idx = ShortArray(quadCount * 6)
                var iPtr = 0
                for (rz in 0 until (spanZ - 1)) {
                    for (rx in 0 until (spanX - 1)) {
                        val i00 = (rz * spanX + rx).toShort()
                        val i10 = (rz * spanX + rx + 1).toShort()
                        val i01 = ((rz + 1) * spanX + rx).toShort()
                        val i11 = ((rz + 1) * spanX + rx + 1).toShort()
                        idx[iPtr++] = i00
                        idx[iPtr++] = i01
                        idx[iPtr++] = i10
                        idx[iPtr++] = i10
                        idx[iPtr++] = i01
                        idx[iPtr++] = i11
                    }
                }

                val count = (spanX * spanZ).toFloat()
                val center = Vec3(sumX / count, sumY / count, sumZ / count)
                val dx = (maxX - minX) * 0.5f
                val dz = (maxZ - minZ) * 0.5f
                val radius = sqrt(dx * dx + dz * dz + 400f)
                result += TerrainChunkMesh(GpuMesh(verts, idx, hasNormals = true), center, radius)
            }
        }
        return result
    }

    fun buildWaterPlane(halfSpan: Float = 380f, divisions: Int = 32): GpuMesh {
        val verts = FloatArray((divisions + 1) * (divisions + 1) * 6)
        var ptr = 0
        val step = (halfSpan * 2f) / divisions
        for (iz in 0..divisions) {
            val z = -halfSpan + iz * step
            for (ix in 0..divisions) {
                val x = -halfSpan + ix * step
                verts[ptr++] = x
                verts[ptr++] = 0.0f
                verts[ptr++] = z
                verts[ptr++] = 0f
                verts[ptr++] = 0.45f
                verts[ptr++] = 0.72f
            }
        }
        val idx = ShortArray(divisions * divisions * 6)
        var iPtr = 0
        val stride = divisions + 1
        for (rz in 0 until divisions) {
            for (rx in 0 until divisions) {
                val i00 = (rz * stride + rx).toShort()
                val i10 = (rz * stride + rx + 1).toShort()
                val i01 = ((rz + 1) * stride + rx).toShort()
                val i11 = ((rz + 1) * stride + rx + 1).toShort()
                idx[iPtr++] = i00
                idx[iPtr++] = i01
                idx[iPtr++] = i10
                idx[iPtr++] = i10
                idx[iPtr++] = i01
                idx[iPtr++] = i11
            }
        }
        return GpuMesh(verts, idx, hasNormals = false)
    }

    fun buildOpenCylinderWall(segments: Int = 48): GpuMesh {
        val verts = FloatArray((segments + 1) * 2 * 6)
        var ptr = 0
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments) * (2f * PI.toFloat())
            val x = cos(angle)
            val z = sin(angle)
            verts[ptr++] = x; verts[ptr++] = -4f; verts[ptr++] = z
            verts[ptr++] = 1f; verts[ptr++] = 1f; verts[ptr++] = 1f
            verts[ptr++] = x; verts[ptr++] = 42f; verts[ptr++] = z
            verts[ptr++] = 1f; verts[ptr++] = 1f; verts[ptr++] = 1f
        }
        val idx = ShortArray(segments * 6)
        var iPtr = 0
        for (i in 0 until segments) {
            val b0 = (i * 2).toShort()
            val t0 = (i * 2 + 1).toShort()
            val b1 = ((i + 1) * 2).toShort()
            val t1 = ((i + 1) * 2 + 1).toShort()
            idx[iPtr++] = b0; idx[iPtr++] = t0; idx[iPtr++] = b1
            idx[iPtr++] = b1; idx[iPtr++] = t0; idx[iPtr++] = t1
        }
        return GpuMesh(verts, idx, hasNormals = false)
    }

    fun buildSkyDome(radius: Float = 520f): GpuMesh {
        val rings = 8
        val slices = 18
        val verts = ArrayList<Float>()
        val idx = ArrayList<Short>()
        for (r in 0..rings) {
            val phi = (r.toFloat() / rings) * (PI.toFloat() * 0.56f) - 0.08f
            val y = sin(phi) * radius
            val ringR = cos(phi) * radius
            val t = GameMath.clamp((phi + 0.08f) / 1.45f, 0f, 1f)
            val cr = GameMath.lerp(0.65f, 0.14f, t)
            val cg = GameMath.lerp(0.84f, 0.42f, t)
            val cb = GameMath.lerp(0.95f, 0.85f, t)
            for (s in 0..slices) {
                val theta = (s.toFloat() / slices) * (2f * PI.toFloat())
                verts.addAll(listOf(cos(theta) * ringR, y, sin(theta) * ringR, cr, cg, cb))
            }
        }
        val stride = slices + 1
        for (r in 0 until rings) {
            for (s in 0 until slices) {
                val a = (r * stride + s).toShort()
                val b = (r * stride + s + 1).toShort()
                val c = ((r + 1) * stride + s).toShort()
                val d = ((r + 1) * stride + s + 1).toShort()
                idx.add(a); idx.add(b); idx.add(c)
                idx.add(b); idx.add(d); idx.add(c)
            }
        }
        return GpuMesh(verts.toFloatArray(), idx.toShortArray(), hasNormals = false)
    }

    private fun biomeColor(biome: BiomeType, height: Float, normalY: Float): Triple<Float, Float, Float> {
        val steep = 1f - GameMath.clamp(normalY, 0.35f, 1f)
        return when (biome) {
            BiomeType.OCEAN -> Triple(0.10f, 0.28f, 0.36f)
            BiomeType.RIVER -> Triple(0.24f, 0.26f, 0.21f)
            BiomeType.BEACH -> Triple(0.85f, 0.77f, 0.56f)
            BiomeType.ROAD -> Triple(0.24f, 0.25f, 0.28f)
            BiomeType.VILLAGE -> Triple(0.56f, 0.48f, 0.34f)
            BiomeType.INDUSTRIAL -> Triple(0.38f, 0.41f, 0.44f)
            BiomeType.MOUNTAIN -> {
                val rockMix = GameMath.clamp(steep * 1.8f + (height - 8f) * 0.05f, 0f, 1f)
                Triple(
                    GameMath.lerp(0.25f, 0.42f, rockMix),
                    GameMath.lerp(0.45f, 0.40f, rockMix),
                    GameMath.lerp(0.22f, 0.38f, rockMix),
                )
            }
            BiomeType.JUNGLE -> {
                if (steep > 0.28f) {
                    Triple(0.38f, 0.35f, 0.29f)
                } else {
                    Triple(0.18f, 0.48f, 0.22f)
                }
            }
        }
    }
}
