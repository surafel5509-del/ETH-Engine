package nexus.core.mesh

import nexus.core.math.BoundingBox
import nexus.core.math.Vec3

/**
 * Polygon mesh with n-gon support — vertices are shared, faces reference vertex indices.
 * This is real, editable geometry: all modeling operations modify these arrays in place.
 *
 * Layout:
 *  - positions: flat xyz per vertex (growable)
 *  - uvs:       flat uv per vertex, or null when unused
 *  - normals:   derived via [computeNormals]
 *  - faces:     list of polygons, each a list of vertex indices (winding = CCW)
 *  - faceMaterial: material slot index per face (parallel to [faces])
 *  - mask:      per-vertex sculpt mask 0..1 (1 = fully masked), parallel to vertices
 */
class Mesh(
    positions: List<Float> = emptyList(),
    faces: List<List<Int>> = emptyList(),
    uvs: List<Float>? = null
) {
    var positions = ArrayList(positions)
    var uvs = uvs?.let { ArrayList(it) }
    var faces = ArrayList(faces.map { ArrayList(it) })
    var faceMaterial = IntArray(faces.size) { 0 }
    var normals = FloatArray(0)
    var mask = FloatArray(vertexCount) { 0f }

    val vertexCount: Int get() = positions.size / 3
    val faceCount: Int get() = faces.size

    fun vertex(i: Int) = Vec3(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
    fun setVertex(i: Int, v: Vec3) {
        positions[i * 3] = v.x; positions[i * 3 + 1] = v.y; positions[i * 3 + 2] = v.z
    }

    fun addVertex(v: Vec3, uv: Vec2Like? = null): Int {
        positions.add(v.x); positions.add(v.y); positions.add(v.z)
        mask += 0f
        if (uv != null) {
            if (uvs == null) uvs = ArrayList(List((vertexCount - 1) * 2) { 0f })
            uvs!!.add(uv.u); uvs!!.add(uv.v)
        } else if (uvs != null) {
            uvs!!.add(0f); uvs!!.add(0f)
        }
        return vertexCount - 1
    }

    data class Vec2Like(val u: Float, val v: Float)

    fun addFace(verts: List<Int>, material: Int = 0): Int {
        faces.add(ArrayList(verts))
        faceMaterial = faceMaterial.copyOf(faces.size).also { it[faces.size - 1] = material }
        return faces.size - 1
    }

    fun removeFaces(indices: Collection<Int>) {
        val drop = indices.toHashSet()
        val newFaces = ArrayList<ArrayList<Int>>(faces.size - drop.size)
        val newMat = ArrayList<Int>(faces.size - drop.size)
        faces.forEachIndexed { i, f ->
            if (i !in drop) { newFaces.add(f); newMat.add(faceMaterial[i]) }
        }
        faces = newFaces
        faceMaterial = IntArray(newMat.size) { newMat[it] }
    }

    /** Deletes vertices and every face referencing them. Optional reindex. */
    fun removeVertices(indices: Collection<Int>) {
        val drop = indices.toHashSet()
        if (drop.isEmpty()) return
        val remap = HashMap<Int, Int>(vertexCount - drop.size)
        var ni = 0
        for (i in 0 until vertexCount) if (i !in drop) remap[i] = ni++ else Unit
        val newPos = ArrayList<Float>((vertexCount - drop.size) * 3)
        for (i in 0 until vertexCount) if (i !in drop) {
            newPos.add(positions[i * 3]); newPos.add(positions[i * 3 + 1]); newPos.add(positions[i * 3 + 2])
        }
        val newUvs: ArrayList<Float>? = uvs?.let { src ->
            val out = ArrayList<Float>((vertexCount - drop.size) * 2)
            for (i in 0 until vertexCount) if (i !in drop) { out.add(src[i * 2]); out.add(src[i * 2 + 1]) }
            out
        }
        val newMask = FloatArray(vertexCount - drop.size)
        var mi = 0
        for (i in 0 until vertexCount) if (i !in drop) newMask[mi++] = mask[i]
        val newFaces = ArrayList<ArrayList<Int>>()
        val newMat = ArrayList<Int>()
        faces.forEachIndexed { i, f ->
            val nf = f.filter { it !in drop }.map { remap[it]!! }
            if (nf.size >= 3) { newFaces.add(ArrayList(nf)); newMat.add(faceMaterial[i]) }
        }
        positions = newPos; uvs = newUvs; mask = newMask
        faces = newFaces; faceMaterial = IntArray(newMat.size) { newMat[it] }
        normals = FloatArray(0)
    }

    /** Removes faces with degenerate content and vertices unused by any face. */
    fun cleanup() {
        val keep = ArrayList<Int>()
        val keepMat = ArrayList<Int>()
        faces.forEachIndexed { i, f ->
            val seen = HashSet<Int>()
            val cleaned = ArrayList<Int>(f.size)
            for (v in f) if (seen.add(v)) cleaned.add(v)
            if (cleaned.size >= 3) { keep.add(i); keepMat.add(faceMaterial[i]); faces[i] = cleaned }
        }
        if (keep.size != faces.size) {
            faces = ArrayList(keep.map { faces[it] })
            faceMaterial = IntArray(keepMat.size) { keepMat[it] }
        }
        val used = BooleanArray(vertexCount)
        faces.forEach { f -> f.forEach { used[it] = true } }
        if (!used.all { it }) {
            val drop = mutableListOf<Int>()
            for (i in used.indices) if (!used[i]) drop.add(i)
            // Remove in one pass: rebuild directly to keep O(n)
            val remap = HashMap<Int, Int>(vertexCount - drop.size)
            var ni = 0
            for (i in 0 until vertexCount) if (used[i]) remap[i] = ni++
            val newPos = ArrayList<Float>((ni) * 3)
            val newMask = FloatArray(ni)
            val newUvs: ArrayList<Float>? = uvs?.let { ArrayList(ni * 2) }
            var j = 0
            for (i in 0 until vertexCount) if (used[i]) {
                newPos.add(positions[i * 3]); newPos.add(positions[i * 3 + 1]); newPos.add(positions[i * 3 + 2])
                newMask[j] = mask[i]
                if (uvs != null) { newUvs!!.add(uvs!![i * 2]); newUvs!!.add(uvs!![i * 2 + 1]) }
                j++
            }
            faces.forEachIndexed { idx, f -> faces[idx] = ArrayList(f.map { remap[it]!! }) }
            positions = newPos; mask = newMask; uvs = newUvs
        }
        normals = FloatArray(0)
    }

    /** Divergence-theorem signed volume over fan-triangulated faces. Positive => CCW-outward winding. */
    fun signedVolume(): Float {
        var v6 = 0.0
        for (f in faces) {
            if (f.size < 3) continue
            val a = vertex(f[0])
            for (i in 1 until f.size - 1) {
                val b = vertex(f[i]); val c = vertex(f[i + 1])
                v6 += a.x * (b.y * c.z - b.z * c.y) + a.y * (b.z * c.x - b.x * c.z) + a.z * (b.x * c.y - b.y * c.x)
            }
        }
        return (v6 / 6.0).toFloat()
    }

    /** Reverse all face windings (negates normals). */
    fun flipWinding() {
        faces.forEach { it.reverse() }
        normals = FloatArray(0)
    }

    /** Flip windings in place if the mesh is closed but wound inward. No-op for open meshes (volume near 0). */
    fun ensureOutward() {
        val sv = signedVolume()
        if (sv < -1e-4f) flipWinding()
    }

    /** Flattened triangle indices for rasterisation (fan triangulation). */
    fun triangulatedIndices(): IntArray {
        var n = 0
        for (f in faces) n += (f.size - 2) * 3
        val out = IntArray(n)
        var o = 0
        for (f in faces) {
            for (i in 1 until f.size - 1) {
                out[o++] = f[0]; out[o++] = f[i]; out[o++] = f[i + 1]
            }
        }
        return out
    }

    /** Edge -> list of face indices. Boundary edges have exactly one face. */
    fun edgeFaceMap(): Map<Long, MutableList<Int>> {
        val map = HashMap<Long, MutableList<Int>>()
        faces.forEachIndexed { fi, f ->
            for (i in f.indices) {
                val a = f[i]; val b = f[(i + 1) % f.size]
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                map.getOrPut(key) { mutableListOf() }.add(fi)
            }
        }
        return map
    }

    fun uniqueEdges(): List<Pair<Int, Int>> = edgeFaceMap().keys.map { Pair((it shr 32).toInt(), it.toInt()) }

    fun computeNormals() {
        val acc = FloatArray(vertexCount * 3)
        for (f in faces) {
            if (f.size < 3) continue
            val a = vertex(f[0]); val b = vertex(f[1]); val c = vertex(f[2])
            // Newell's method for robust n-gon normals
            var nx = 0f; var ny = 0f; var nz = 0f
            for (i in f.indices) {
                val p = vertex(f[i]); val q = vertex(f[(i + 1) % f.size])
                nx += (p.y - q.y) * (p.z + q.z)
                ny += (p.z - q.z) * (p.x + q.x)
                nz += (p.x - q.x) * (p.y + q.y)
            }
            for (v in f) {
                acc[v * 3] += nx; acc[v * 3 + 1] += ny; acc[v * 3 + 2] += nz
            }
        }
        normals = FloatArray(vertexCount * 3)
        for (i in 0 until vertexCount) {
            val l = kotlin.math.sqrt(acc[i * 3] * acc[i * 3] + acc[i * 3 + 1] * acc[i * 3 + 1] + acc[i * 3 + 2] * acc[i * 3 + 2])
            if (l > 1e-10f) {
                normals[i * 3] = acc[i * 3] / l; normals[i * 3 + 1] = acc[i * 3 + 1] / l; normals[i * 3 + 2] = acc[i * 3 + 2] / l
            } else {
                normals[i * 3 + 1] = 1f
            }
        }
    }

    fun faceNormal(f: List<Int>): Vec3 {
        var nx = 0f; var ny = 0f; var nz = 0f
        for (i in f.indices) {
            val p = vertex(f[i]); val q = vertex(f[(i + 1) % f.size])
            nx += (p.y - q.y) * (p.z + q.z)
            ny += (p.z - q.z) * (p.x + q.x)
            nz += (p.x - q.x) * (p.y + q.y)
        }
        return Vec3(nx, ny, nz).normalized()
    }

    fun bounds(): BoundingBox {
        if (vertexCount == 0) return BoundingBox.empty()
        var mn = Vec3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        var mx = Vec3(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (i in 0 until vertexCount) {
            val p = vertex(i)
            mn = Vec3(minOf(mn.x, p.x), minOf(mn.y, p.y), minOf(mn.z, p.z))
            mx = Vec3(maxOf(mx.x, p.x), maxOf(mx.y, p.y), maxOf(mx.z, p.z))
        }
        return BoundingBox(mn, mx)
    }

    fun clone(): Mesh {
        val m = Mesh()
        m.positions = ArrayList(positions)
        m.uvs = uvs?.let { ArrayList(it) }
        m.faces = ArrayList(faces.map { ArrayList(it) })
        m.faceMaterial = faceMaterial.copyOf()
        m.normals = normals.copyOf()
        m.mask = mask.copyOf()
        return m
    }

    fun positionsArray(): FloatArray = positions.toFloatArray()
    fun uvsArray(): FloatArray? = uvs?.toFloatArray()
}
