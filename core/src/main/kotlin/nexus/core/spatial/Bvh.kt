package nexus.core.spatial

import nexus.core.math.BoundingBox
import nexus.core.math.Ray
import nexus.core.math.Vec3
import nexus.core.math.rayTriangle
import nexus.core.mesh.Mesh

/** Result of a BVH ray query. [triangleIndex] is the fan-triangle ordinal within the mesh at build time. */
data class BvhHit(val t: Float, val triangleIndex: Int, val faceIndex: Int)

/**
 * Snapshot bounding-volume hierarchy over fan-triangulated mesh triangles.
 *
 * Built once from a [Mesh]; queries are O(log n) expected. The BVH is a **snapshot** — it does not
 * observe later mesh edits. Callers that mutate the mesh (sculpt strokes) must rebuild or use the
 * linear-scan fallbacks in the engine.
 *
 * Construction: fan-triangulate → reorder triangle indices depth-first by longest-axis median of
 * centroids → compact → build flat node arrays. Deterministic for identical input.
 *
 * Usage:
 *   val bvh = Bvh.build(mesh)
 *   val hit = bvh.intersect(ray)           // nearest triangle hit or null
 *   val faces = bvh.queryFaces(box)        // distinct face indices whose triangles overlap [box]
 */
class Bvh private constructor(
    private val triCount: Int,
    // per-triangle vertex coordinates, in compacted (traversal) order
    private val ax: FloatArray, private val ay: FloatArray, private val az: FloatArray,
    private val bx: FloatArray, private val by: FloatArray, private val bz: FloatArray,
    private val cx: FloatArray, private val cy: FloatArray, private val cz: FloatArray,
    private val triFace: IntArray,
    // flat node arrays
    private val nodeMin: FloatArray,  // stride 3
    private val nodeMax: FloatArray,  // stride 3
    private val nodeLeft: IntArray,   // -1 for leaves, else left child index
    private val nodeRight: IntArray,  // internal only: right child index
    private val nodeStart: IntArray,  // leaf: first triangle index in compacted order
    private val nodeCount: IntArray,  // leaf: triangle count; internal: 0
    val nodeCountTotal: Int
) {

    val triangleCount: Int get() = triCount

    /** Root bounds (whole mesh bounds at build time). Empty box for an empty mesh. */
    fun bounds(): BoundingBox =
        if (nodeCountTotal == 0) BoundingBox.empty()
        else BoundingBox(
            Vec3(nodeMin[0], nodeMin[1], nodeMin[2]),
            Vec3(nodeMax[0], nodeMax[1], nodeMax[2])
        )

    private fun isLeaf(node: Int) = nodeLeft[node] < 0

    // ------------------------------------------------------------ ray query

    /** Nearest triangle intersection along [ray], or null. Runs in the triangle's local space. */
    fun intersect(ray: Ray): BvhHit? {
        if (triCount == 0) return null
        var bestT = Float.POSITIVE_INFINITY
        var bestTri = -1
        var stack = IntArray(64)
        var sp = 0
        stack[sp++] = 0
        val ox = ray.origin.x; val oy = ray.origin.y; val oz = ray.origin.z
        val dx = ray.direction.x; val dy = ray.direction.y; val dz = ray.direction.z
        val invDx = if (kotlin.math.abs(dx) > 1e-12f) 1f / dx else Float.POSITIVE_INFINITY
        val invDy = if (kotlin.math.abs(dy) > 1e-12f) 1f / dy else Float.POSITIVE_INFINITY
        val invDz = if (kotlin.math.abs(dz) > 1e-12f) 1f / dz else Float.POSITIVE_INFINITY
        while (sp > 0) {
            val ni = stack[--sp]
            if (!nodeSlabHit(ni, ox, oy, oz, invDx, invDy, invDz, bestT)) continue
            if (isLeaf(ni)) {
                val s = nodeStart[ni]; val e = s + nodeCount[ni]
                for (t in s until e) {
                    val tt = rayTriangle(
                        ray,
                        Vec3(ax[t], ay[t], az[t]),
                        Vec3(bx[t], by[t], bz[t]),
                        Vec3(cx[t], cy[t], cz[t])
                    )
                    if (tt != null && tt < bestT) { bestT = tt; bestTri = t }
                }
            } else {
                if (sp + 2 > stack.size) stack = stack.copyOf(stack.size * 2)
                stack[sp++] = nodeLeft[ni]
                stack[sp++] = nodeRight[ni]
            }
        }
        return if (bestTri >= 0) BvhHit(bestT, bestTri, triFace[bestTri]) else null
    }

    private fun nodeSlabHit(
        ni: Int, ox: Float, oy: Float, oz: Float,
        invDx: Float, invDy: Float, invDz: Float, tMax: Float
    ): Boolean {
        val n3 = ni * 3
        var t0 = 0f
        var t1 = tMax
        // x
        run {
            val tA = (nodeMin[n3] - ox) * invDx; val tB = (nodeMax[n3] - ox) * invDx
            if (tA > tB) {
                if (tB > t0) t0 = tB
                if (tA < t1) t1 = tA
            } else {
                if (tA > t0) t0 = tA
                if (tB < t1) t1 = tB
            }
            if (t0 > t1) return false
        }
        // y
        run {
            val tA = (nodeMin[n3 + 1] - oy) * invDy; val tB = (nodeMax[n3 + 1] - oy) * invDy
            if (tA > tB) {
                if (tB > t0) t0 = tB
                if (tA < t1) t1 = tA
            } else {
                if (tA > t0) t0 = tA
                if (tB < t1) t1 = tB
            }
            if (t0 > t1) return false
        }
        // z
        run {
            val tA = (nodeMin[n3 + 2] - oz) * invDz; val tB = (nodeMax[n3 + 2] - oz) * invDz
            if (tA > tB) {
                if (tB > t0) t0 = tB
                if (tA < t1) t1 = tA
            } else {
                if (tA > t0) t0 = tA
                if (tB < t1) t1 = tB
            }
            if (t0 > t1) return false
        }
        return true
    }

    // -------------------------------------------------------- region queries

    /** Distinct face indices whose triangles' AABBs overlap [box]. */
    fun queryFaces(box: BoundingBox): IntArray {
        if (triCount == 0) return IntArray(0)
        val hits = HashSet<Int>()
        var stack = IntArray(64)
        var sp = 0
        stack[sp++] = 0
        while (sp > 0) {
            val ni = stack[--sp]
            if (!nodeAabbOverlapsBox(ni, box)) continue
            if (isLeaf(ni)) {
                val s = nodeStart[ni]; val e = s + nodeCount[ni]
                for (t in s until e) if (triAabbOverlapsBox(t, box)) hits.add(triFace[t])
            } else {
                if (sp + 2 > stack.size) stack = stack.copyOf(stack.size * 2)
                stack[sp++] = nodeLeft[ni]; stack[sp++] = nodeRight[ni]
            }
        }
        return hits.toIntArray()
    }

    /** Distinct face indices whose triangles' AABBs come within [radius] of [center]. */
    fun queryFaces(center: Vec3, radius: Float): IntArray {
        if (triCount == 0 || radius <= 0f) return IntArray(0)
        val r2 = radius * radius
        val hits = HashSet<Int>()
        var stack = IntArray(64)
        var sp = 0
        stack[sp++] = 0
        while (sp > 0) {
            val ni = stack[--sp]
            if (!nodeAabbOverlapsSphere(ni, center, r2)) continue
            if (isLeaf(ni)) {
                val s = nodeStart[ni]; val e = s + nodeCount[ni]
                for (t in s until e) if (triAabbOverlapsSphere(t, center, r2)) hits.add(triFace[t])
            } else {
                if (sp + 2 > stack.size) stack = stack.copyOf(stack.size * 2)
                stack[sp++] = nodeLeft[ni]; stack[sp++] = nodeRight[ni]
            }
        }
        return hits.toIntArray()
    }

    private fun nodeAabbOverlapsBox(ni: Int, box: BoundingBox): Boolean {
        val n3 = ni * 3
        return nodeMin[n3] <= box.max.x && nodeMax[n3] >= box.min.x &&
               nodeMin[n3 + 1] <= box.max.y && nodeMax[n3 + 1] >= box.min.y &&
               nodeMin[n3 + 2] <= box.max.z && nodeMax[n3 + 2] >= box.min.z
    }

    private fun nodeAabbOverlapsSphere(ni: Int, c: Vec3, r2: Float): Boolean {
        val n3 = ni * 3
        val dx = clampDistSq(c.x, nodeMin[n3], nodeMax[n3])
        val dy = clampDistSq(c.y, nodeMin[n3 + 1], nodeMax[n3 + 1])
        val dz = clampDistSq(c.z, nodeMin[n3 + 2], nodeMax[n3 + 2])
        return dx + dy + dz <= r2
    }

    private fun triAabbOverlapsBox(t: Int, box: BoundingBox): Boolean {
        val tMinX = minOf(ax[t], bx[t], cx[t]); val tMaxX = maxOf(ax[t], bx[t], cx[t])
        val tMinY = minOf(ay[t], by[t], cy[t]); val tMaxY = maxOf(ay[t], by[t], cy[t])
        val tMinZ = minOf(az[t], bz[t], cz[t]); val tMaxZ = maxOf(az[t], bz[t], cz[t])
        return tMinX <= box.max.x && tMaxX >= box.min.x &&
               tMinY <= box.max.y && tMaxY >= box.min.y &&
               tMinZ <= box.max.z && tMaxZ >= box.min.z
    }

    private fun triAabbOverlapsSphere(t: Int, c: Vec3, r2: Float): Boolean {
        val dx = clampDistSq(c.x, minOf(ax[t], bx[t], cx[t]), maxOf(ax[t], bx[t], cx[t]))
        val dy = clampDistSq(c.y, minOf(ay[t], by[t], cy[t]), maxOf(ay[t], by[t], cy[t]))
        val dz = clampDistSq(c.z, minOf(az[t], bz[t], cz[t]), maxOf(az[t], bz[t], cz[t]))
        return dx + dy + dz <= r2
    }

    private fun clampDistSq(c: Float, lo: Float, hi: Float): Float {
        val d = if (c < lo) lo - c else if (c > hi) c - hi else 0f
        return d * d
    }

    companion object {
        /** Above this many triangles the pick/sculpt hot paths build a BVH instead of scanning. */
        const val MIN_TRIANGLES_FOR_BVH = 2048
        const val DEFAULT_LEAF_TRIANGLES = 8

        fun build(mesh: Mesh, leafSize: Int = DEFAULT_LEAF_TRIANGLES): Bvh {
            require(leafSize >= 1) { "leafSize must be >= 1" }

            // ---- pass 1: count triangles
            var n = 0
            for (f in mesh.faces) if (f.size >= 3) n += f.size - 2
            if (n == 0) {
                return Bvh(0,
                    FloatArray(0), FloatArray(0), FloatArray(0),
                    FloatArray(0), FloatArray(0), FloatArray(0),
                    FloatArray(0), FloatArray(0), FloatArray(0),
                    IntArray(0),
                    FloatArray(0), FloatArray(0), IntArray(0), IntArray(0), IntArray(0), IntArray(0),
                    0)
            }

            // ---- pass 2: fan-triangulate into SoA arrays (unsorted)
            val ax = FloatArray(n); val ay = FloatArray(n); val az = FloatArray(n)
            val bx = FloatArray(n); val by = FloatArray(n); val bz = FloatArray(n)
            val cx = FloatArray(n); val cy = FloatArray(n); val cz = FloatArray(n)
            val face = IntArray(n)
            val cen = FloatArray(n * 3)   // centroids
            var t = 0
            for (fi in mesh.faces.indices) {
                val f = mesh.faces[fi]
                if (f.size < 3) continue
                val v0 = mesh.vertex(f[0])
                for (i in 1 until f.size - 1) {
                    val v1 = mesh.vertex(f[i]); val v2 = mesh.vertex(f[i + 1])
                    ax[t] = v0.x; ay[t] = v0.y; az[t] = v0.z
                    bx[t] = v1.x; by[t] = v1.y; bz[t] = v1.z
                    cx[t] = v2.x; cy[t] = v2.y; cz[t] = v2.z
                    face[t] = fi
                    val i3 = t * 3
                    cen[i3] = (v0.x + v1.x + v2.x) * 0.33333334f
                    cen[i3 + 1] = (v0.y + v1.y + v2.y) * 0.33333334f
                    cen[i3 + 2] = (v0.z + v1.z + v2.z) * 0.33333334f
                    t++
                }
            }

            // ---- pass 3: reorder index array by depth-first longest-axis median of centroids
            val order = Array(n) { it }
            reorder(order, 0, n, cen, leafSize)

            // ---- pass 4: compact triangle records into traversal order
            val cAx = FloatArray(n); val cAy = FloatArray(n); val cAz = FloatArray(n)
            val cBx = FloatArray(n); val cBy = FloatArray(n); val cBz = FloatArray(n)
            val cCx = FloatArray(n); val cCy = FloatArray(n); val cCz = FloatArray(n)
            val cFace = IntArray(n)
            for (newIdx in 0 until n) {
                val o = order[newIdx]
                cAx[newIdx] = ax[o]; cAy[newIdx] = ay[o]; cAz[newIdx] = az[o]
                cBx[newIdx] = bx[o]; cBy[newIdx] = by[o]; cBz[newIdx] = bz[o]
                cCx[newIdx] = cx[o]; cCy[newIdx] = cy[o]; cCz[newIdx] = cz[o]
                cFace[newIdx] = face[o]
            }

            // ---- pass 5: build flat node arrays over the compacted ranges
            val cap = 2 * n + 8
            val nodeMin = FloatArray(cap * 3)
            val nodeMax = FloatArray(cap * 3)
            val nodeLeft = IntArray(cap)
            val nodeRight = IntArray(cap)
            val nodeStart = IntArray(cap)
            val nodeCountArr = IntArray(cap)
            var nodeTotal = 0

            fun boundsOf(lo: Int, hi: Int): FloatArray {
                var x0 = Float.POSITIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY; var z0 = Float.POSITIVE_INFINITY
                var x1 = Float.NEGATIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY; var z1 = Float.NEGATIVE_INFINITY
                for (i in lo until hi) {
                    val x = minOf(cAx[i], cBx[i], cCx[i]); val X = maxOf(cAx[i], cBx[i], cCx[i])
                    val y = minOf(cAy[i], cBy[i], cCy[i]); val Y = maxOf(cAy[i], cBy[i], cCy[i])
                    val z = minOf(cAz[i], cBz[i], cCz[i]); val Z = maxOf(cAz[i], cBz[i], cCz[i])
                    if (x < x0) x0 = x; if (y < y0) y0 = y; if (z < z0) z0 = z
                    if (X > x1) x1 = X; if (Y > y1) y1 = Y; if (Z > z1) z1 = Z
                }
                return floatArrayOf(x0, y0, z0, x1, y1, z1)
            }

            fun buildNode(lo: Int, hi: Int): Int {
                val idx = nodeTotal++
                val b = boundsOf(lo, hi)
                nodeMin[idx * 3] = b[0]; nodeMin[idx * 3 + 1] = b[1]; nodeMin[idx * 3 + 2] = b[2]
                nodeMax[idx * 3] = b[3]; nodeMax[idx * 3 + 1] = b[4]; nodeMax[idx * 3 + 2] = b[5]
                if (hi - lo <= leafSize) {
                    nodeLeft[idx] = -1; nodeRight[idx] = 0; nodeStart[idx] = lo; nodeCountArr[idx] = hi - lo
                    return idx
                }
                // Compacted arrays keep this node's subrange contiguous and axis-sorted
                // (phase 3 reorders depth-first), so a plain median split is balanced.
                val mid = (lo + hi) ushr 1
                nodeLeft[idx] = buildNode(lo, mid)
                nodeRight[idx] = buildNode(mid, hi)
                nodeStart[idx] = 0; nodeCountArr[idx] = 0
                return idx
            }
            buildNode(0, n)

            return Bvh(n,
                cAx, cAy, cAz, cBx, cBy, cBz, cCx, cCy, cCz,
                cFace,
                nodeMin.copyOf(nodeTotal * 3), nodeMax.copyOf(nodeTotal * 3),
                nodeLeft.copyOf(nodeTotal), nodeRight.copyOf(nodeTotal),
                nodeStart.copyOf(nodeTotal), nodeCountArr.copyOf(nodeTotal),
                nodeTotal)
        }

        /**
         * Depth-first longest-axis median reordering of [order] over [lo, hi).
         * After this, every recursive subrange is contiguous and sorted on its split axis,
         * which lets [build] compact once and split at the plain median afterwards.
         */
        private fun reorder(order: Array<Int>, lo: Int, hi: Int, centroids: FloatArray, leafSize: Int) {
            if (hi - lo <= leafSize) return
            var x0 = Float.POSITIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY; var z0 = Float.POSITIVE_INFINITY
            var x1 = Float.NEGATIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY; var z1 = Float.NEGATIVE_INFINITY
            for (t in lo until hi) {
                val i3 = order[t] * 3
                val x = centroids[i3]; val y = centroids[i3 + 1]; val z = centroids[i3 + 2]
                if (x < x0) x0 = x; if (y < y0) y0 = y; if (z < z0) z0 = z
                if (x > x1) x1 = x; if (y > y1) y1 = y; if (z > z1) z1 = z
            }
            val ex = x1 - x0; val ey = y1 - y0; val ez = z1 - z0
            val axis = if (ex >= ey && ex >= ez) 0 else if (ey >= ez) 1 else 2
            java.util.Arrays.sort(order, lo, hi, Comparator<Int> { i, k -> centroids[i * 3 + axis].compareTo(centroids[k * 3 + axis]) })
            val mid = (lo + hi) ushr 1
            reorder(order, lo, mid, centroids, leafSize)
            reorder(order, mid, hi, centroids, leafSize)
        }
    }
}
