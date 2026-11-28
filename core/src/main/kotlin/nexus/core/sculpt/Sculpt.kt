package nexus.core.sculpt

import nexus.core.math.Vec3
import nexus.core.mesh.Mesh
import kotlin.math.sqrt

/** Sculpt brush types. Every brush displaces real mesh vertices; masks are respected. */
enum class Brush { DRAW, SMOOTH, GRAB, INFLATE, FLATTEN, PINCH, CREASE, CLAY, BLOB, MASK }

data class StrokeSample(
    val center: Vec3,        // world-space brush center (on or near the surface)
    val direction: Vec3,     // stroke direction, typically the view-plane normal (unit)
    val radius: Float,
    val strength: Float,     // 0..1
    val invert: Boolean = false
)

/**
 * Applies sculpt strokes to real mesh geometry. Vertices inside the brush radius are displaced
 * by a smooth falloff; per-vertex sculpt masks scale the effect down (mask 1 => no displacement).
 */
object Sculptor {

    fun brushWeight(dist: Float, radius: Float): Float {
        if (dist >= radius) return 0f
        val t = 1f - dist / radius
        return t * t * (3f - 2f * t)   // smoothstep
    }

    /** Apply one brush stamp to [mesh]. Returns how many vertices were moved. */
    fun apply(mesh: Mesh, brush: Brush, s: StrokeSample, strokeGrabOrigin: Vec3? = null): Int {
        if (brush == Brush.MASK) return paintMask(mesh, s)
        var moved = 0
        val dir = s.direction.normalized()
        // precompute neighbour average for SMOOTH via edge adjacency
        val neighbourAvg: FloatArray? = if (brush == Brush.SMOOTH || brush == Brush.CLAY) neighbourAverages(mesh) else null
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            val d = p.distanceTo(s.center)
            if (d >= s.radius) continue
            val falloff = brushWeight(d, s.radius) * (1f - mesh.mask[i].coerceIn(0f, 1f))
            if (falloff <= 0f) continue
            val sign = if (s.invert) -1f else 1f
            val amp = s.strength * falloff * sign
            val newP: Vec3 = when (brush) {
                Brush.DRAW -> p + dir * (amp * s.radius * 0.35f)
                Brush.CLAY -> {
                    val flatten = neighbourAvg?.let { Vec3(it[i * 3], it[i * 3 + 1], it[i * 3 + 2]) } ?: p
                    val draw = p + dir * (amp * s.radius * 0.28f)
                    draw.lerp(draw + (flatten - p) * 0.15f, 0.35f)
                }
                Brush.INFLATE -> {
                    val n = normalAt(mesh, i)
                    p + n * (amp * s.radius * 0.35f)
                }
                Brush.BLOB -> {
                    val n = normalAt(mesh, i)
                    p + n * (amp * s.radius * 0.45f)
                }
                Brush.CREASE -> p - normalAt(mesh, i) * (amp * s.radius * 0.4f)
                Brush.FLATTEN -> {
                    // project onto plane through brush center with view-direction normal
                    val planeD = (p - s.center).dot(dir)
                    val proj = p - dir * planeD
                    p.lerp(proj, falloff.coerceIn(0f, 1f))
                }
                Brush.PINCH -> {
                    // pull toward the axis line through the brush center along dir
                    val axisP = s.center + dir * (p - s.center).dot(dir)
                    p.lerp(axisP, amp.coerceIn(-1f, 1f) * 0.8f)
                }
                Brush.SMOOTH -> {
                    val avg = neighbourAvg!!
                    val target = Vec3(avg[i * 3], avg[i * 3 + 1], avg[i * 3 + 2])
                    p.lerp(target, (s.strength * falloff * sign).coerceIn(0f, 1f))
                }
                Brush.GRAB -> {
                    val origin = strokeGrabOrigin ?: s.center
                    p + (s.center - origin) * falloff
                }
                Brush.MASK -> p
            }
            if (newP !== p) {
                mesh.setVertex(i, newP)
                moved++
            }
        }
        if (moved > 0) mesh.computeNormals()
        return moved
    }

    /** Paint per-vertex mask. invert=erases mask. */
    fun paintMask(mesh: Mesh, s: StrokeSample): Int {
        var n = 0
        for (i in 0 until mesh.vertexCount) {
            val d = mesh.vertex(i).distanceTo(s.center)
            if (d >= s.radius) continue
            val w = brushWeight(d, s.radius) * s.strength
            val target = if (s.invert) 0f else 1f
            mesh.mask[i] = mesh.mask[i] + (target - mesh.mask[i]) * w
            n++
        }
        return n
    }

    fun clearMask(mesh: Mesh) { for (i in mesh.mask.indices) mesh.mask[i] = 0f }

    private fun normalAt(mesh: Mesh, i: Int): Vec3 =
        if (mesh.normals.size >= (i + 1) * 3) Vec3(mesh.normals[i * 3], mesh.normals[i * 3 + 1], mesh.normals[i * 3 + 2]).normalized() else Vec3(0f, 1f, 0f)

    private fun neighbourAverages(mesh: Mesh): FloatArray {
        val n = mesh.vertexCount
        val sum = FloatArray(n * 3)
        val count = IntArray(n)
        for (f in mesh.faces) {
            for (i in f.indices) {
                val a = f[i]
                val b = f[(i + 1) % f.size]
                sum[a * 3] += mesh.positions[b * 3]; sum[a * 3 + 1] += mesh.positions[b * 3 + 1]; sum[a * 3 + 2] += mesh.positions[b * 3 + 2]
                sum[b * 3] += mesh.positions[a * 3]; sum[b * 3 + 1] += mesh.positions[a * 3 + 1]; sum[b * 3 + 2] += mesh.positions[a * 3 + 2]
                count[a]++; count[b]++
            }
        }
        val out = FloatArray(n * 3)
        for (i in 0 until n) {
            val c = count[i].coerceAtLeast(1)
            out[i * 3] = sum[i * 3] / c; out[i * 3 + 1] = sum[i * 3 + 1] / c; out[i * 3 + 2] = sum[i * 3 + 2] / c
        }
        return out
    }

    /** Snapshot of vertex positions + mask for stroke undo. */
    class Snapshot(val positions: FloatArray, val mask: FloatArray)
    fun snapshot(mesh: Mesh) = Snapshot(mesh.positionsArray(), mesh.mask.copyOf())
    fun restore(mesh: Mesh, snap: Snapshot) {
        for (i in snap.positions.indices) mesh.positions[i] = snap.positions[i]
        for (i in snap.mask.indices) mesh.mask[i] = snap.mask[i]
        mesh.computeNormals()
    }

    /** Distance from ray to mesh surface (nearest hit) for brush centering. Returns hit distance or null. */
    fun raycastDistance(origin: Vec3, dir: Vec3, mesh: Mesh): Float? {
        val r = nexus.core.math.Ray(origin, dir.normalized())
        var tris = 0
        for (f in mesh.faces) if (f.size >= 3) tris += f.size - 2
        if (tris >= nexus.core.spatial.Bvh.MIN_TRIANGLES_FOR_BVH) {
            return nexus.core.spatial.Bvh.build(mesh).intersect(r)?.t
        }
        var best: Float? = null
        for (f in mesh.faces) {
            if (f.size < 3) continue
            for (i in 1 until f.size - 1) {
                val t = nexus.core.math.rayTriangle(r, mesh.vertex(f[0]), mesh.vertex(f[i]), mesh.vertex(f[i + 1]))
                if (t != null && (best == null || t < best!!)) best = t
            }
        }
        return best
    }
}
