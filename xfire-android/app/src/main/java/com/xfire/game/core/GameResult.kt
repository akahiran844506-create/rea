package com.xfire.game.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface GameError {
    val code: String
    val message: String
    val recoverable: Boolean

    data class Validation(
        override val message: String,
        override val code: String = "VALIDATION_ERROR",
    ) : GameError {
        override val recoverable: Boolean = true
    }

    data class Storage(
        override val message: String,
        override val code: String = "STORAGE_ERROR",
    ) : GameError {
        override val recoverable: Boolean = true
    }

    data class Security(
        override val message: String,
        override val code: String = "SECURITY_ERROR",
    ) : GameError {
        override val recoverable: Boolean = false
    }

    data class Network(
        override val message: String,
        override val code: String = "NETWORK_ERROR",
        val statusCode: Int? = null,
    ) : GameError {
        override val recoverable: Boolean = true
    }

    data class Renderer(
        override val message: String,
        override val code: String = "RENDERER_ERROR",
    ) : GameError {
        override val recoverable: Boolean = true
    }
}

sealed interface GameResult<out T> {
    data class Ok<T>(val value: T) : GameResult<T>
    data class Err(val error: GameError) : GameResult<Nothing>

    fun <R> map(transform: (T) -> R): GameResult<R> = when (this) {
        is Ok -> Ok(transform(value))
        is Err -> this
    }

    fun getOrNull(): T? = (this as? Ok)?.value
}

data class Vec2(val x: Float = 0f, val y: Float = 0f) {
    fun length(): Float = sqrt(x * x + y * y)
    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2): Vec2 = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float): Vec2 = Vec2(x * scalar, y * scalar)
}

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else ZERO
    }

    fun horizontalDistanceTo(other: Vec3): Float {
        val dx = x - other.x
        val dz = z - other.z
        return sqrt(dx * dx + dz * dz)
    }

    fun distanceTo(other: Vec3): Float {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )

    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Float): Vec3 = Vec3(x * scalar, y * scalar, z * scalar)

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
    }
}

object GameMath {
    const val DEG_TO_RAD = (PI / 180.0).toFloat()
    const val RAD_TO_DEG = (180.0 / PI).toFloat()

    fun clamp(value: Float, minVal: Float, maxVal: Float): Float =
        if (value < minVal) minVal else if (value > maxVal) maxVal else value

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * clamp(t, 0f, 1f)

    fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 {
        val ct = clamp(t, 0f, 1f)
        return Vec3(
            a.x + (b.x - a.x) * ct,
            a.y + (b.y - a.y) * ct,
            a.z + (b.z - a.z) * ct,
        )
    }

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp((x - edge0) / (edge1 - edge0), 0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun wrapAngleDeg(angle: Float): Float {
        var wrapped = angle % 360f
        if (wrapped > 180f) wrapped -= 360f
        if (wrapped < -180f) wrapped += 360f
        return wrapped
    }

    fun lerpAngleDeg(current: Float, target: Float, t: Float): Float {
        val delta = wrapAngleDeg(target - current)
        return wrapAngleDeg(current + delta * clamp(t, 0f, 1f))
    }

    fun forwardFromYawPitch(yawDeg: Float, pitchDeg: Float): Vec3 {
        val yawRad = yawDeg * DEG_TO_RAD
        val pitchRad = pitchDeg * DEG_TO_RAD
        val cosPitch = cos(pitchRad)
        return Vec3(
            x = sin(yawRad) * cosPitch,
            y = sin(pitchRad),
            z = -cos(yawRad) * cosPitch,
        ).normalized()
    }

    fun forwardHorizontal(yawDeg: Float): Vec3 {
        val yawRad = yawDeg * DEG_TO_RAD
        return Vec3(sin(yawRad), 0f, -cos(yawRad)).normalized()
    }

    fun rightHorizontal(yawDeg: Float): Vec3 {
        val yawRad = yawDeg * DEG_TO_RAD
        return Vec3(cos(yawRad), 0f, sin(yawRad)).normalized()
    }
}
