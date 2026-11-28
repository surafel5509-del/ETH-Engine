package com.nexus.studio.gl

import nexus.core.math.BoundingBox
import nexus.core.math.Mat4

/** View-frustum plane extraction from the combined view-projection matrix (Gribb-Hartmann). Column-major safe. */
class Frustum(viewProjection: Mat4) {
    private val planes = Array(6) { FloatArray(4) }

    init {
        val m = viewProjection.elements
        fun row(r: Int) = floatArrayOf(m[r], m[4 + r], m[8 + r], m[12 + r])
        fun col(c: Int) = floatArrayOf(m[c * 4], m[c * 4 + 1], m[c * 4 + 2], m[c * 4 + 3])
        val r0 = row(0); val r1 = row(1); val r2 = row(2); val r3 = row(3)
        // planes as (a,b,c,d) with n·p + d >= 0 inside
        planes[0] = floatArrayOf(r3[0] + r0[0], r3[1] + r0[1], r3[2] + r0[2], r3[3] + r0[3])  // left
        planes[1] = floatArrayOf(r3[0] - r0[0], r3[1] - r0[1], r3[2] - r0[2], r3[3] - r0[3])  // right
        planes[2] = floatArrayOf(r3[0] + r1[0], r3[1] + r1[1], r3[2] + r1[2], r3[3] + r1[3])  // bottom
        planes[3] = floatArrayOf(r3[0] - r1[0], r3[1] - r1[1], r3[2] - r1[2], r3[3] - r1[3])  // top
        planes[4] = floatArrayOf(r3[0] + r2[0], r3[1] + r2[1], r3[2] + r2[2], r3[3] + r2[3])  // near
        planes[5] = floatArrayOf(r3[0] - r2[0], r3[1] - r2[1], r3[2] - r2[2], r3[3] - r2[3])  // far
        for (p in planes) {
            val len = Math.sqrt((p[0] * p[0] + p[1] * p[1] + p[2] * p[2]).toDouble()).toFloat().coerceAtLeast(1e-8f)
            p[0] /= len; p[1] /= len; p[2] /= len; p[3] /= len
        }
    }

    /** True if the box is at least partially inside the frustum (positive-vertex test). */
    fun intersects(box: BoundingBox): Boolean {
        for (p in planes) {
            val px = if (p[0] >= 0f) box.max.x else box.min.x
            val py = if (p[1] >= 0f) box.max.y else box.min.y
            val pz = if (p[2] >= 0f) box.max.z else box.min.z
            if (p[0] * px + p[1] * py + p[2] * pz + p[3] < 0f) return false
        }
        return true
    }
}
