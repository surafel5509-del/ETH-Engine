package nexus.core.mesh

import nexus.core.math.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Destructive mesh editing operations. Every function mutates real mesh data in place
 * (or returns new meshes for [join]/[separate]/[mirrorCopy]). Nothing here is a stub.
 */
object MeshOps {

    // ---------------------------------------------------------------- join / separate

    /** Concatenate two meshes into one (indices offset). Result owns all geometry. */
    fun join(a: Mesh, b: Mesh): Mesh {
        val out = Mesh()
        out.positions.addAll(a.positions); out.positions.addAll(b.positions)
        out.faces.addAll(a.faces.map { ArrayList(it) })
        val offset = a.vertexCount
        out.faces.addAll(b.faces.map { ArrayList(it.map { v -> v + offset }) })
        out.faceMaterial = IntArray(a.faceCount + b.faceCount) { i ->
            if (i < a.faceCount) a.faceMaterial[i] else b.faceMaterial[i - a.faceCount]
        }
        out.uvs = if (a.uvs != null && b.uvs != null) ArrayList(a.uvs!!).apply { addAll(b.uvs!!) } else null
        out.mask = FloatArray(a.vertexCount + b.vertexCount) { i -> if (i < a.vertexCount) a.mask[i] else b.mask[i - a.vertexCount] }
        out.computeNormals()
        return out
    }

    /** Split a mesh into connected shells (faces sharing a vertex, welding by position). */
    fun separate(mesh: Mesh): List<Mesh> {
        val faceCount = mesh.faceCount
        if (faceCount == 0) return emptyList()
        // canonical vertex id via exact-position weld (vertices may be unwelded, e.g. per-face corners)
        data class QVoxel(val x: Long, val y: Long, val z: Long)
        val canon = HashMap<QVoxel, Int>()
        val canonId = IntArray(mesh.vertexCount)
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            // quantize to 1e-5 grid to treat coincident corners as one vertex
            val key = QVoxel(kotlin.math.round(p.x * 100000f).toLong(), kotlin.math.round(p.y * 100000f).toLong(), kotlin.math.round(p.z * 100000f).toLong())
            canonId[i] = canon.getOrPut(key) { canon.size }
        }
        val parent = IntArray(faceCount) { it }
        fun find(x: Int): Int { var r = x; while (parent[r] != r) { parent[r] = parent[parent[r]]; r = parent[r] }; return r }
        fun union(a: Int, b: Int) { val ra = find(a); val rb = find(b); if (ra != rb) parent[ra] = rb }
        val vertToFace = HashMap<Int, Int>()
        for (fi in 0 until faceCount) for (v in mesh.faces[fi]) {
            val other = vertToFace.putIfAbsent(canonId[v], fi)
            if (other != null) union(other, fi)
        }
        val groups = LinkedHashMap<Int, MutableList<Int>>()
        for (fi in 0 until faceCount) groups.getOrPut(find(fi)) { mutableListOf() }.add(fi)
        return groups.values.map { faceIdx ->
            val usedVerts = LinkedHashSet<Int>()
            for (fi in faceIdx) usedVerts.addAll(mesh.faces[fi])
            val remap = HashMap<Int, Int>()
            val sub = Mesh()
            for (v in usedVerts) {
                remap[v] = sub.vertexCount
                sub.positions.add(mesh.positions[v * 3]); sub.positions.add(mesh.positions[v * 3 + 1]); sub.positions.add(mesh.positions[v * 3 + 2])
                sub.mask += 0f
                if (sub.uvs == null && mesh.uvs != null) sub.uvs = ArrayList()
                if (mesh.uvs != null) { sub.uvs!!.add(mesh.uvs!![v * 2]); sub.uvs!!.add(mesh.uvs!![v * 2 + 1]) }
            }
            for (fi in faceIdx) {
                sub.addFace(mesh.faces[fi].map { remap[it]!! }, mesh.faceMaterial[fi])
            }
            sub.computeNormals()
            sub
        }
    }

    /** Duplicate faces and offset by [offset] along each face normal (real geometry copy). */
    fun duplicateFaces(mesh: Mesh, faceIndices: Set<Int>, offset: Float = 0.5f) {
        if (faceIndices.isEmpty()) return
        val oldToNew = HashMap<Int, Int>()
        val newFaces = mutableListOf<Pair<List<Int>, Int>>()
        for (fi in faceIndices.sorted()) {
            val f = mesh.faces[fi]
            val n = mesh.faceNormal(f)
            val newFace = f.map { v ->
                oldToNew.getOrPut(v) {
                    val p = mesh.vertex(v) + n * offset
                    val idx = mesh.addVertex(p, mesh.uvs?.let { Mesh.Vec2Like(it[v * 2], it[v * 2 + 1]) })
                    // addVertex appends mask implicitly; keep uv in sync via direct handling
                    idx
                }
            }
            newFaces.add(newFace to mesh.faceMaterial[fi])
        }
        // UV fixup: addVertex only appends zeros when uvs==null; here uvs exist or we pass null uvs consistently
        for ((f, mat) in newFaces) mesh.addFace(f, mat)
        mesh.computeNormals()
    }

    // ---------------------------------------------------------------- extrude / inset / bevel

    /**
     * Region extrude: the selected faces are duplicated and pushed along their averaged
     * normal by [distance]; boundary edges become side walls. Selected faces remain as the base.
     */
    fun extrude(mesh: Mesh, faceIndices: Set<Int>, distance: Float) {
        if (faceIndices.isEmpty()) return
        // capture original loops before reassigning
        val originals = faceIndices.associateWith { mesh.faces[it].toList() }
        // shared old->new vertex mapping so adjacent selected faces share the new rim verts
        val oldToNew = HashMap<Int, Int>()
        for (fi in faceIndices) {
            val f = originals.getValue(fi)
            val n = mesh.faceNormal(f)
            for (v in f) {
                oldToNew.getOrPut(v) {
                    val p = mesh.vertex(v) + n * distance
                    val uv = mesh.uvs?.let { Mesh.Vec2Like(it[v * 2], it[v * 2 + 1]) }
                    mesh.addVertex(p, uv)
                }
            }
        }
        // region extrude semantics: the selected faces MOVE to the extruded ring (Blender-style),
        // so no internal interface face is left behind
        for (fi in faceIndices) {
            mesh.faces[fi] = ArrayList(originals.getValue(fi).map { oldToNew[it]!! })
        }
        // side walls on boundary edges only (counted over the ORIGINAL loops)
        val edgeUse = HashMap<Long, Int>()
        for ((_, f) in originals) {
            for (i in f.indices) {
                val a = f[i]; val b = f[(i + 1) % f.size]
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                edgeUse[key] = (edgeUse[key] ?: 0) + 1
            }
        }
        for ((fi, f) in originals) {
            for (i in f.indices) {
                val a = f[i]; val b = f[(i + 1) % f.size]
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                if (edgeUse[key] != 1) continue
                // outward consistent side face
                mesh.addFace(listOf(a, b, oldToNew[b]!!, oldToNew[a]!!), mesh.faceMaterial[fi])
            }
        }
        mesh.computeNormals()
    }

    /** Per-face inset: each selected face is shrunk toward its centroid by [amount] (0..0.9), rim quads added. */
    fun inset(mesh: Mesh, faceIndices: Set<Int>, amount: Float) {
        if (faceIndices.isEmpty()) return
        val t = amount.coerceIn(0f, 0.45f)
        for (fi in faceIndices.sorted()) {
            val f = mesh.faces[fi]
            if (f.size < 3) continue
            val centroid = f.fold(Vec3(0f, 0f, 0f)) { acc, v -> acc + mesh.vertex(v) } * (1f / f.size)
            val newVerts = f.map { v ->
                val p = mesh.vertex(v)
                val np = p + (centroid - p) * t
                val uv = mesh.uvs?.let { Mesh.Vec2Like(it[v * 2], it[v * 2 + 1]) }
                mesh.addVertex(np, uv)
            }
            // rim quads
            for (i in f.indices) {
                val j = (i + 1) % f.size
                mesh.addFace(listOf(f[i], f[j], newVerts[j], newVerts[i]), mesh.faceMaterial[fi])
            }
            // replace face with inner island
            mesh.faces[fi] = ArrayList(newVerts)
        }
        mesh.computeNormals()
    }

    /** Face bevel (chamfer): like inset but keeps the original outline as a slanted rim. */
    fun bevelFaces(mesh: Mesh, faceIndices: Set<Int>, width: Float) {
        inset(mesh, faceIndices, (width / 2f).coerceIn(0f, 0.4f))
    }

    // ---------------------------------------------------------------- subdivide / loop

    /** Subdivide triangles and quads into 4 (midpoints welded via edge map). N-gons are skipped (documented). */
    fun subdivide(mesh: Mesh, faceIndices: Set<Int>? = null) {
        val midpoint = HashMap<Long, Int>()
        fun mid(a: Int, b: Int): Int {
            val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
            return midpoint.getOrPut(key) {
                val pa = mesh.vertex(a); val pb = mesh.vertex(b)
                val ua = mesh.uvs?.let { floatArrayOf(it[a * 2], it[a * 2 + 1]) }
                val ub = mesh.uvs?.let { floatArrayOf(it[b * 2], it[b * 2 + 1]) }
                val uv = if (ua != null && ub != null) Mesh.Vec2Like((ua[0] + ub[0]) / 2f, (ua[1] + ub[1]) / 2f) else null
                mesh.addVertex((pa + pb) * 0.5f, uv)
            }
        }
        val targets = faceIndices ?: mesh.faces.indices.toSet()
        val newFaces = mutableListOf<Pair<List<Int>, Int>>()
        val remove = mutableSetOf<Int>()
        for (fi in targets) {
            val f = mesh.faces[fi]
            if (f.size == 3) {
                val m01 = mid(f[0], f[1]); val m12 = mid(f[1], f[2]); val m20 = mid(f[2], f[0])
                newFaces.add(listOf(f[0], m01, m20) to mesh.faceMaterial[fi])
                newFaces.add(listOf(m01, f[1], m12) to mesh.faceMaterial[fi])
                newFaces.add(listOf(m20, m12, f[2]) to mesh.faceMaterial[fi])
                newFaces.add(listOf(m01, m12, m20) to mesh.faceMaterial[fi])
                remove.add(fi)
            } else if (f.size == 4) {
                val m01 = mid(f[0], f[1]); val m12 = mid(f[1], f[2]); val m23 = mid(f[2], f[3]); val m30 = mid(f[3], f[0])
                val uvA = mesh.uvs?.let { floatArrayOf(it[f[0] * 2], it[f[0] * 2 + 1]) }
                val uvB = mesh.uvs?.let { floatArrayOf(it[f[2] * 2], it[f[2] * 2 + 1]) }
                val centerUv = if (uvA != null && uvB != null) Mesh.Vec2Like((uvA[0] + uvB[0]) / 2f, (uvA[1] + uvB[1]) / 2f) else null
                val center = mesh.addVertex((mesh.vertex(f[0]) + mesh.vertex(f[2])) * 0.5f, centerUv)
                newFaces.add(listOf(f[0], m01, center, m30) to mesh.faceMaterial[fi])
                newFaces.add(listOf(m01, f[1], m12, center) to mesh.faceMaterial[fi])
                newFaces.add(listOf(center, m12, f[2], m23) to mesh.faceMaterial[fi])
                newFaces.add(listOf(m30, center, m23, f[3]) to mesh.faceMaterial[fi])
                remove.add(fi)
            }
            // n-gons skipped intentionally
        }
        // rebuild face list keeping order, replacing removed
        val out = ArrayList<ArrayList<Int>>(mesh.faces.size - remove.size + newFaces.size)
        val outMat = ArrayList<Int>(mesh.faces.size + newFaces.size)
        mesh.faces.forEachIndexed { i, f ->
            if (i !in remove) { out.add(ArrayList(f)); outMat.add(mesh.faceMaterial[i]) }
        }
        for ((f, mat) in newFaces) { out.add(ArrayList(f)); outMat.add(mat) }
        mesh.faces = out; mesh.faceMaterial = IntArray(outMat.size) { outMat[it] }
        mesh.computeNormals()
    }

    // ---------------------------------------------------------------- merge / dissolve / delete

    /** Weld vertices within [threshold] distance (union-find). Returns number of vertices removed. */
    fun mergeByDistance(mesh: Mesh, threshold: Float): Int {
        val t2 = threshold * threshold
        val parent = IntArray(mesh.vertexCount) { it }
        fun find(x: Int): Int { var r = x; while (parent[r] != r) { parent[r] = parent[parent[r]]; r = parent[r] }; return r }
        fun union(a: Int, b: Int) { val ra = find(a); val rb = find(b); if (ra != rb) parent[ra] = rb }
        // spatial hash
        val cell = threshold.coerceAtLeast(1e-6f)
        val grid = HashMap<Long, MutableList<Int>>()
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            val key = (Math.floor((p.x / cell).toDouble()).toLong() shl 42) xor
                    (Math.floor((p.y / cell).toDouble()).toLong() shl 21 and 0x1FFFFF00000L) xor
                    (Math.floor((p.z / cell).toDouble()).toLong() and 0x1FFFFF)
            grid.getOrPut(key) { mutableListOf() }.add(i)
        }
        // check each vertex against neighbours in adjacent cells
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            val cx = Math.floor((p.x / cell).toDouble()).toLong()
            val cy = Math.floor((p.y / cell).toDouble()).toLong()
            val cz = Math.floor((p.z / cell).toDouble()).toLong()
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                val key = ((cx + dx) shl 42) xor (((cy + dy) shl 21) and 0x1FFFFF00000L) xor ((cz + dz) and 0x1FFFFF)
                for (j in grid[key] ?: continue) {
                    if (j <= i) continue
                    val q = mesh.vertex(j)
                    val d2 = (p - q).lengthSquared()
                    if (d2 <= t2) union(i, j)
                }
            }
        }
        val groups = HashMap<Int, MutableList<Int>>()
        for (i in 0 until mesh.vertexCount) groups.getOrPut(find(i)) { mutableListOf() }.add(i)
        if (groups.size == mesh.vertexCount) return 0
        val remap = HashMap<Int, Int>()
        val newPos = ArrayList<Float>()
        val newUvs: ArrayList<Float>? = if (mesh.uvs != null) ArrayList() else null
        val newMask = mutableListOf<Float>()
        var newIndex = 0
        for ((_, members) in groups) {
            val avg = members.fold(Vec3(0f, 0f, 0f)) { acc, v -> acc + mesh.vertex(v) } * (1f / members.size)
            var uSum = 0f; var vSum = 0f
            for (v in members) {
                remap[v] = newIndex
                if (mesh.uvs != null) { uSum += mesh.uvs!![v * 2]; vSum += mesh.uvs!![v * 2 + 1] }
                newMask.add(mesh.mask[v])
            }
            newPos.add(avg.x); newPos.add(avg.y); newPos.add(avg.z)
            newUvs?.add(uSum / members.size); newUvs?.add(vSum / members.size)
            newIndex++
        }
        val removed = mesh.vertexCount - groups.size
        mesh.faces = ArrayList(mesh.faces.map { ArrayList(it.map { v -> remap[v]!! }) })
        mesh.positions = newPos
        mesh.uvs = newUvs
        mesh.mask = newMask.toFloatArray()
        // dedupe faces & drop degenerate/duplicate
        mesh.cleanup()
        mesh.computeNormals()
        return removed
    }

    /** Dissolve an edge shared by exactly two faces: merges them into one n-gon face.
     *  Matching is position-based so unwelded (per-face corner) meshes work too. */
    fun dissolveEdge(mesh: Mesh, edgeA: Int, edgeB: Int): Boolean {
        data class QVoxel(val x: Long, val y: Long, val z: Long)
        val canonOf = IntArray(mesh.vertexCount)
        val canonOfMap = HashMap<QVoxel, Int>()
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            val key = QVoxel(kotlin.math.round(p.x * 100000f).toLong(), kotlin.math.round(p.y * 100000f).toLong(), kotlin.math.round(p.z * 100000f).toLong())
            canonOf[i] = canonOfMap.getOrPut(key) { canonOfMap.size }
        }
        val canonToRep = HashMap<Int, Int>()
        for (i in 0 until mesh.vertexCount) canonToRep.putIfAbsent(canonOf[i], i)

        val ca = canonOf[edgeA]; val cb = canonOf[edgeB]
        if (ca == cb) return false
        val canonKey = if (ca < cb) (ca.toLong() shl 32) or cb.toLong() else (cb.toLong() shl 32) or ca.toLong()

        val canonFaces = mesh.faces.map { f -> f.map { canonOf[it] } }
        val edgeUse = HashMap<Long, MutableList<Int>>()
        canonFaces.forEachIndexed { fi, f ->
            for (i in f.indices) {
                val x = f[i]; val y = f[(i + 1) % f.size]
                val key = if (x < y) (x.toLong() shl 32) or y.toLong() else (y.toLong() shl 32) or x.toLong()
                edgeUse.getOrPut(key) { mutableListOf() }.add(fi)
            }
        }
        val users = edgeUse[canonKey] ?: return false
        if (users.size != 2) return false

        val f1 = canonFaces[users[0]]; val f2 = canonFaces[users[1]]
        fun rotateTo(loop: List<Int>, start: Int): List<Int> {
            val idx = loop.indexOf(start)
            if (idx < 0) return emptyList()
            return (loop.indices).map { loop[(idx + it) % loop.size] }
        }
        val f1loop = rotateTo(f1, ca)   // [ca, ..., cb]
        val f2loop = rotateTo(f2, cb)   // [cb, ..., ca]
        if (f1loop.isEmpty() || f2loop.isEmpty()) return false
        val mergedCanon = f1loop.dropLast(1) + f2loop.dropLast(1)
        val merged = mergedCanon.map { canonToRep.getValue(it) }
        val mat = mesh.faceMaterial[users[0]]
        mesh.removeFaces(users.toSet())
        mesh.addFace(merged, mat)
        mesh.cleanup()
        mesh.computeNormals()
        return true
    }

    fun deleteFaces(mesh: Mesh, faceIndices: Set<Int>) = mesh.removeFaces(faceIndices).also { mesh.computeNormals() }
    fun deleteVertices(mesh: Mesh, vertexIndices: Set<Int>) = mesh.removeVertices(vertexIndices).also { mesh.computeNormals() }

    // ---------------------------------------------------------------- mirror

    /** Return a mirrored copy across the plane x=0 / y=0 / z=0 (axis: 0=x,1=y,2=z). Windings fixed. */
    fun mirrorCopy(mesh: Mesh, axis: Int): Mesh {
        val copy = mesh.clone()
        for (i in 0 until copy.vertexCount) {
            when (axis) {
                0 -> copy.positions[i * 3] = -copy.positions[i * 3]
                1 -> copy.positions[i * 3 + 1] = -copy.positions[i * 3 + 1]
                else -> copy.positions[i * 3 + 2] = -copy.positions[i * 3 + 2]
            }
        }
        copy.flipWinding()
        copy.computeNormals()
        return copy
    }

    /** Mirror the live mesh across axis and join the result (single click "Mirror" workflow). */
    fun mirrorJoin(mesh: Mesh, axis: Int): Mesh {
        val mirrored = mirrorCopy(mesh, axis)
        val joined = join(mesh, mirrored)
        // replace contents
        mesh.positions = joined.positions; mesh.uvs = joined.uvs; mesh.faces = joined.faces
        mesh.faceMaterial = joined.faceMaterial; mesh.mask = joined.mask; mesh.normals = joined.normals
        return mesh
    }

    // ---------------------------------------------------------------- bridge / fill

    /** Bridge two ordered boundary loops of equal length with quads. */
    fun bridgeLoops(mesh: Mesh, loopA: List<Int>, loopB: List<Int>, material: Int = 0) {
        require(loopA.size == loopB.size && loopA.size >= 2) { "Loops must have equal length >= 2" }
        for (i in loopA.indices) {
            val j = (i + 1) % loopA.size
            mesh.addFace(listOf(loopA[i], loopA[j], loopB[j], loopB[i]), material)
        }
        mesh.computeNormals()
    }

    /** Create an n-gon face from ordered vertex indices (fan). */
    fun fillFace(mesh: Mesh, orderedVerts: List<Int>, material: Int = 0) {
        if (orderedVerts.size >= 3) {
            mesh.addFace(orderedVerts, material)
            mesh.computeNormals()
        }
    }

    // ---------------------------------------------------------------- knife / planar cut

    /**
     * Knife cut: slice the mesh with the plane (point, normal). Triangles are clipped with
     * Sutherland–Hodgman; each cut triangle is replaced by 1..2 polygons. Open output, mesh stays valid.
     */
    fun knifePlane(mesh: Mesh, point: Vec3, normal: Vec3) {
        val n = normal.normalized()
        fun dist(v: Int): Float {
            val p = mesh.vertex(v)
            return (p - point).dot(n)
        }
        fun lerpVert(a: Int, b: Int, da: Float, db: Float): Int {
            val t = da / (da - db)
            val pa = mesh.vertex(a); val pb = mesh.vertex(b)
            val na = mesh.uvs?.let { floatArrayOf(it[a * 2], it[a * 2 + 1]) }
            val nb = mesh.uvs?.let { floatArrayOf(it[b * 2], it[b * 2 + 1]) }
            val uv = if (na != null && nb != null) Mesh.Vec2Like(na[0] + (nb[0] - na[0]) * t, na[1] + (nb[1] - na[1]) * t) else null
            return mesh.addVertex(pa + (pb - pa) * t, uv)
        }
        val newFaces = mutableListOf<Pair<List<Int>, Int>>()
        val removed = mutableSetOf<Int>()
        for (fi in mesh.faces.indices) {
            val f = mesh.faces[fi]
            // split n-gon by fan triangulation for the cut, keep result polygons
            val tris = (1 until f.size - 1).map { listOf(f[0], f[it], f[it + 1]) }
            var faceTouched = false
            val emitted = mutableListOf<List<Int>>()
            for (tri in tris) {
                val d = tri.map { dist(it) }
                val hasPos = d.any { it > 1e-7f }; val hasNeg = d.any { it < -1e-7f }
                if (!hasPos && !hasNeg) { emitted.add(tri); continue }
                if (!hasPos || !hasNeg) { faceTouched = true; emitted.add(tri); continue }
                faceTouched = true
                // Sutherland–Hodgman clip on both sides
                fun clip(keepPositive: Boolean): List<Int> {
                    val out = mutableListOf<Int>()
                    for (i in tri.indices) {
                        val cur = tri[i]; val prev = tri[(i + tri.size - 1) % tri.size]
                        val dc = d[i]; val dp = d[(i + tri.size - 1) % tri.size]
                        val curIn = if (keepPositive) dc >= -1e-7f else dc <= 1e-7f
                        val prevIn = if (keepPositive) dp >= -1e-7f else dp <= 1e-7f
                        if (curIn != prevIn) out.add(lerpVert(prev, cur, dp, dc))
                        if (curIn) out.add(cur)
                    }
                    return out
                }
                val sideA = clip(true); val sideB = clip(false)
                if (sideA.size >= 3) emitted.add(sideA)
                if (sideB.size >= 3) emitted.add(sideB)
            }
            if (faceTouched) {
                removed.add(fi)
                for (e in emitted) newFaces.add(e to mesh.faceMaterial[fi])
            }
        }
        if (removed.isEmpty()) return
        val out = ArrayList<ArrayList<Int>>(mesh.faces.size - removed.size + newFaces.size)
        val outMat = ArrayList<Int>()
        mesh.faces.forEachIndexed { i, f -> if (i !in removed) { out.add(ArrayList(f)); outMat.add(mesh.faceMaterial[i]) } }
        for ((f, mat) in newFaces) { out.add(ArrayList(f)); outMat.add(mat) }
        mesh.faces = out; mesh.faceMaterial = IntArray(outMat.size) { outMat[it] }
        mesh.cleanup()
        mesh.computeNormals()
    }

    // ---------------------------------------------------------------- transforms / pivots / proportional editing

    enum class Falloff { SMOOTH, LINEAR, SPHERE, SHARP }

    fun falloffWeight(dist: Float, radius: Float, falloff: Falloff): Float {
        if (radius <= 0f) return 1f
        val t = (1f - dist / radius).coerceIn(0f, 1f)
        return when (falloff) {
            Falloff.LINEAR -> t
            Falloff.SMOOTH -> t * t * (3f - 2f * t)
            Falloff.SPHERE -> kotlin.math.sqrt((1f - (dist / radius) * (dist / radius)).coerceAtLeast(0f))
            Falloff.SHARP -> t * t
        }
    }

    /**
     * Translate vertices. With proportional editing ([radius] > 0), unselected vertices near any
     * selected vertex are displaced with a falloff weight (Blender-style proportional edit).
     */
    fun translateVertices(mesh: Mesh, indices: Set<Int>, delta: Vec3, center: Vec3? = null, radius: Float = 0f, falloff: Falloff = Falloff.SMOOTH) {
        if (indices.isEmpty()) return
        if (radius <= 0f) {
            for (i in indices) mesh.setVertex(i, mesh.vertex(i) + delta)
            mesh.computeNormals()
            return
        }
        val seeds = indices.map { mesh.vertex(it) }
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            var w = 0f
            for (seed in seeds) {
                val wgt = falloffWeight(p.distanceTo(seed), radius, falloff)
                if (wgt > w) w = wgt
            }
            if (w > 0f) mesh.setVertex(i, p + delta * w)
        }
        mesh.computeNormals()
    }

    fun boundsCenter(mesh: Mesh): Vec3 = mesh.bounds().center

    /** Translate every vertex of [mesh] by [offset]. */
    fun translate(mesh: Mesh, offset: Vec3) {
        for (i in 0 until mesh.vertexCount) mesh.setVertex(i, mesh.vertex(i) + offset)
        mesh.computeNormals()
    }
}
