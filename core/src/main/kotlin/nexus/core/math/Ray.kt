package nexus.core.math

import kotlin.math.abs
import kotlin.math.sqrt

/** Ray for picking and view-plane math. */
data class Ray(val origin: Vec3, val direction: Vec3) {
    fun pointAt(t: Float) = origin + direction * t
}

/** Axis-aligned bounding box. */
data class BoundingBox(val min: Vec3, val max: Vec3) {
    val center: Vec3 get() = (min + max) * 0.5f
    val extents: Vec3 get() = (max - min) * 0.5f

    fun isEmpty() = min.x > max.x

    operator fun plus(other: BoundingBox): BoundingBox =
        if (isEmpty()) other else if (other.isEmpty()) this else BoundingBox(
            Vec3(minOf(min.x, other.min.x), minOf(min.y, other.min.y), minOf(min.z, other.min.z)),
            Vec3(maxOf(max.x, other.max.x), maxOf(max.y, other.max.y), maxOf(max.z, other.max.z))
        )

    fun contains(p: Vec3) =
        p.x >= min.x && p.x <= max.x && p.y >= min.y && p.y <= max.y && p.z >= min.z && p.z <= max.z

    companion object {
        fun empty() = BoundingBox(Vec3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                                   Vec3(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY))
        fun ofPoints(pts: List<Vec3>): BoundingBox {
            var bb = empty()
            for (p in pts) bb = bb + BoundingBox(p, p)
            return bb
        }
    }
}

/** Möller–Trumbore ray/triangle intersection. Returns t along the ray or null. */
fun rayTriangle(ray: Ray, v0: Vec3, v1: Vec3, v2: Vec3): Float? {
    val eps = 1e-8f
    val e1 = v1 - v0
    val e2 = v2 - v0
    val p = ray.direction.cross(e2)
    val det = e1.dot(p)
    if (abs(det) < eps) return null
    val invDet = 1f / det
    val tVec = ray.origin - v0
    val u = tVec.dot(p) * invDet
    if (u < -1e-6f || u > 1f + 1e-6f) return null
    val q = tVec.cross(e1)
    val v = ray.direction.dot(q) * invDet
    if (v < -1e-6f || u + v > 1f + 1e-6f) return null
    val t = e2.dot(q) * invDet
    return if (t > 1e-6f) t else null
}

/** Slab-method ray/AABB intersection. Returns entry t or null. */
fun rayAABB(ray: Ray, box: BoundingBox): Float? {
    var tmin = Float.NEGATIVE_INFINITY
    var tmax = Float.POSITIVE_INFINITY
    val dirs = arrayOf(ray.direction.x, ray.direction.y, ray.direction.z)
    val mins = arrayOf(box.min.x, box.min.y, box.min.z)
    val maxs = arrayOf(box.max.x, box.max.y, box.max.z)
    val origs = arrayOf(ray.origin.x, ray.origin.y, ray.origin.z)
    for (i in 0 until 3) {
        val d = dirs[i]
        if (abs(d) < 1e-8f) {
            if (origs[i] < mins[i] || origs[i] > maxs[i]) return null
        } else {
            var t1 = (mins[i] - origs[i]) / d
            var t2 = (maxs[i] - origs[i]) / d
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tmin = maxOf(tmin, t1)
            tmax = minOf(tmax, t2)
            if (tmin > tmax) return null
        }
    }
    return if (tmax >= 0f) maxOf(tmin, 0f) else null
}

/** Shortest distance between ray and infinite axis line (for gizmo picking). */
fun rayToAxis(ray: Ray, axisPoint: Vec3, axisDir: Vec3): Pair<Float, Float>? {
    val w0 = ray.origin - axisPoint
    val a = ray.direction.dot(ray.direction)
    val b = ray.direction.dot(axisDir)
    val c = axisDir.dot(axisDir)
    val d = ray.direction.dot(w0)
    val e = axisDir.dot(w0)
    val denom = a * c - b * b
    if (abs(denom) < 1e-10f) return null
    val sc = (b * e - c * d) / denom   // ray parameter
    val tc = (a * e - b * d) / denom   // axis parameter
    return Pair(sc, tc)
}
