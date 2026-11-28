package nexus.core.math

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 3-component vector with the operations the engine needs. Immutable value type. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun times(o: Vec3) = Vec3(x * o.x, y * o.y, z * o.z)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    operator fun get(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }

    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
    fun length() = sqrt(x * x + y * y + z * z)
    fun lengthSquared() = x * x + y * y + z * z
    fun normalized(): Vec3 {
        val l = length()
        return if (l < 1e-8f) Vec3(0f, 0f, 0f) else Vec3(x / l, y / l, z / l)
    }
    fun lerp(o: Vec3, t: Float) = this + (o - this) * t
    fun distanceTo(o: Vec3) = (this - o).length()

    fun toArray() = floatArrayOf(x, y, z)

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val ONE = Vec3(1f, 1f, 1f)
        val UP = Vec3(0f, 1f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
        fun fromArray(a: FloatArray, offset: Int = 0) = Vec3(a[offset], a[offset + 1], a[offset + 2])
    }
}

fun DoubleArray.toVec3(): Vec3 { require(size >= 3); return Vec3(get(0).toFloat(), get(1).toFloat(), get(2).toFloat()) }
fun FloatArray.set(o: Vec3) { this[0] = o.x; this[1] = o.y; this[2] = o.z }
