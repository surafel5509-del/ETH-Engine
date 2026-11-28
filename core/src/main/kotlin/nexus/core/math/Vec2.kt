package nexus.core.math

/** 2D vector for UV coordinates. */
data class Vec2(val u: Float, val v: Float) {
    operator fun plus(o: Vec2) = Vec2(u + o.u, v + o.v)
    operator fun times(s: Float) = Vec2(u * s, v * s)
    operator fun minus(o: Vec2) = Vec2(u - o.u, v - o.v)
    fun toArray() = floatArrayOf(u, v)
}
