package nexus.core.rig

import nexus.core.math.Mat4
import nexus.core.math.Vec3
import nexus.core.mesh.Mesh
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private fun eulerDegrees(deg: Vec3): Mat4 = Mat4.eulerDegrees(deg)

/** Extract Euler degrees from a rotation matrix built as Rz*Rx*Ry (matches [Mat4.eulerDegrees]). */
fun eulerFromMatrix(m: Mat4): Vec3 {
    val m00 = m[0, 0]; val m01 = m[1, 0]; val m02 = m[2, 0]
    val m10 = m[0, 1]; val m11 = m[1, 1]; val m12 = m[2, 1]
    val m20 = m[0, 2]; val m21 = m[1, 2]; val m22 = m[2, 2]
    val sinA = m21.coerceIn(-1f, 1f)
    val alpha = asin(sinA)
    return if (abs(cos(alpha)) < 1e-4f) {
        // gimbal lock: collapse Z into Y (one valid solution)
        val gamma = atan2(m10.toDouble(), m00.toDouble())
        Vec3(Math.toDegrees(alpha.toDouble()).toFloat(), 0f, Math.toDegrees(gamma).toFloat())
    } else {
        val beta = atan2(-m20.toDouble(), m22.toDouble())
        val gamma = atan2(-m01.toDouble(), m11.toDouble())
        Vec3(Math.toDegrees(alpha.toDouble()).toFloat(), Math.toDegrees(beta).toFloat(), Math.toDegrees(gamma).toFloat())
    }
}

/** Rodrigues shortest-arc rotation matrix mapping unit vector a onto unit vector b. */
fun shortestArcMatrix(aIn: Vec3, bIn: Vec3): Mat4 {
    val a = aIn.normalized(); val b = bIn.normalized()
    val v = a.cross(b)
    val c = a.dot(b).coerceIn(-1f, 1f)
    if (c > 0.99999f) return Mat4.identity()
    if (c < -0.99999f) {
        // 180 degrees: rotate around any axis perpendicular to a
        val axis = if (abs(a.x) < 0.9f) a.cross(Vec3(1f, 0f, 0f)).normalized() else a.cross(Vec3(0f, 0f, 1f)).normalized()
        val x = axis.x; val y = axis.y; val z = axis.z
        // row-major double-cover of 180-degree rotation (Rodrigues with theta = pi)
        val row = floatArrayOf(
            1f - 2f * (y * y + z * z), 2f * (x * y - z), 2f * (x * z + y),
            2f * (x * y + z), 1f - 2f * (x * x + z * z), 2f * (y * z - x),
            2f * (x * z - y), 2f * (y * z + x), 1f - 2f * (x * x + y * y)
        )
        return fromRow3x3(row, Vec3.ZERO)
    }
    // R = I + [v]x + [v]x^2 / (1 + c)
    val skew = floatArrayOf(
        0f, -v.z, v.y,
        v.z, 0f, -v.x,
        -v.y, v.x, 0f
    )
    val sk2 = mul3x3(skew, skew)
    val inv = 1f / (1f + c)
    val row = FloatArray(9)
    for (i in 0 until 9) row[i] = (if (i % 4 == 0) 1f else 0f) + skew[i] + sk2[i] * inv
    return fromRow3x3(row, Vec3.ZERO)
}

private fun mul3x3(a: FloatArray, b: FloatArray): FloatArray {
    val r = FloatArray(9)
    for (row in 0 until 3) for (col in 0 until 3) {
        var s = 0f
        for (k in 0 until 3) s += a[row * 3 + k] * b[k * 3 + col]
        r[row * 3 + col] = s
    }
    return r
}

/** 3x4 (no scale) from row-major 3x3 + translation. */
private fun fromRow3x3(u: FloatArray, translation: Vec3): Mat4 = Mat4(floatArrayOf(
    u[0], u[3], u[6], 0f,
    u[1], u[4], u[7], 0f,
    u[2], u[5], u[8], 0f,
    translation.x, translation.y, translation.z, 1f
))

private fun upper3x3(m: Mat4): FloatArray = floatArrayOf(
    m[0, 0], m[1, 0], m[2, 0],
    m[0, 1], m[1, 1], m[2, 1],
    m[0, 2], m[1, 2], m[2, 2]
)

class Bone(
    val id: String = newBoneId(),
    var name: String,
    var parentId: String?,
    var restTranslation: Vec3,       // local bind position (parent space)
    var restRotationDeg: Vec3 = Vec3.ZERO
) {
    var poseTranslation: Vec3 = restTranslation
    var poseRotationDeg: Vec3 = restRotationDeg

    fun bindLocal(): Mat4 = Mat4.translation(restTranslation) * eulerDegrees(restRotationDeg)
    fun poseLocal(): Mat4 = Mat4.translation(poseTranslation) * eulerDegrees(poseRotationDeg)

    fun clone() = Bone(id, name, parentId, restTranslation, restRotationDeg)
        .also { it.poseTranslation = poseTranslation; it.poseRotationDeg = poseRotationDeg }

    companion object {
        private var counter = 0
        fun newBoneId(): String { counter++; return "bone-" + (System.nanoTime() xor (counter.toLong() shl 21)).toString(16) }
    }
}

class Skeleton {
    val bones = mutableListOf<Bone>()

    fun childrenOf(parentId: String?) = bones.filter { it.parentId == parentId }

    private fun parentOf(bone: Bone): Bone? = bone.parentId?.let { pid -> bones.find { it.id == pid } }

    fun bindWorldMatrices(): Map<String, Mat4> {
        val cache = HashMap<String, Mat4>()
        fun compute(b: Bone): Mat4 {
            cache[b.id]?.let { return it }
            val parent = parentOf(b)
            val world = if (parent != null) compute(parent) * b.bindLocal() else b.bindLocal()
            cache[b.id] = world
            return world
        }
        bones.forEach { compute(it) }
        return cache
    }

    fun poseWorldMatrices(): Map<String, Mat4> {
        val cache = HashMap<String, Mat4>()
        fun compute(b: Bone): Mat4 {
            cache[b.id]?.let { return it }
            val parent = parentOf(b)
            val world = if (parent != null) compute(parent) * b.poseLocal() else b.poseLocal()
            cache[b.id] = world
            return world
        }
        bones.forEach { compute(it) }
        return cache
    }

    fun bonePosition(matrix: Mat4): Vec3 = Vec3(matrix[3, 0], matrix[3, 1], matrix[3, 2])

    /** Per-bone skinning matrix: poseWorld * inverseBind. */
    fun skinMatrices(): List<Mat4> {
        val bind = bindWorldMatrices()
        val pose = poseWorldMatrices()
        return bones.map { b ->
            val inv = bind.getValue(b.id).invert()
            pose.getValue(b.id) * inv
        }
    }

    fun bindPoseLength(boneIndex: Int): Float {
        val b = bones[boneIndex]
        val child = bones.firstOrNull { it.parentId == b.id } ?: return 0f
        val bind = bindWorldMatrices()
        val pb = bonePosition(bind.getValue(b.id))
        val pc = bonePosition(bind.getValue(child.id))
        return (pc - pb).length()
    }

    fun resetPose() { bones.forEach { it.poseTranslation = it.restTranslation; it.poseRotationDeg = it.restRotationDeg } }

    /** Procedural humanoid rig (15 bones) at ~1.7 m tall. */
    fun humanoidPreset(): Skeleton {
        bones.clear()
        fun bone(name: String, parent: Bone?, pos: Vec3) =
            Bone(name = name, parentId = parent?.id, restTranslation = pos).also { bones.add(it) }
        val hips = bone("Hips", null, Vec3(0f, 0.95f, 0f))
        val spine = bone("Spine", hips, Vec3(0f, 0.18f, 0f))
        val chest = bone("Chest", spine, Vec3(0f, 0.22f, 0f))
        val neck = bone("Neck", chest, Vec3(0f, 0.18f, 0f))
        bone("Head", neck, Vec3(0f, 0.17f, 0f))
        // arms
        for (side in listOf(-1f, 1f)) {
            val suffix = if (side < 0) ".L" else ".R"
            val shoulder = bone("Shoulder$suffix", chest, Vec3(side * 0.17f, 0.13f, 0f))
            val upperArm = bone("UpperArm$suffix", shoulder, Vec3(side * 0.16f, 0.02f, 0f))
            val lowerArm = bone("LowerArm$suffix", upperArm, Vec3(side * 0.28f, -0.02f, 0f))
            bone("Hand$suffix", lowerArm, Vec3(side * 0.27f, 0f, 0f))
        }
        // legs
        for (side in listOf(-1f, 1f)) {
            val suffix = if (side < 0) ".L" else ".R"
            val upperLeg = bone("UpperLeg$suffix", hips, Vec3(side * 0.11f, -0.04f, 0f))
            val lowerLeg = bone("LowerLeg$suffix", upperLeg, Vec3(side * 0.02f, -0.44f, 0.01f))
            bone("Foot$suffix", lowerLeg, Vec3(side * 0.01f, -0.44f, 0.03f))
        }
        resetPose()
        return this
    }

    /**
     * Analytic two-bone IK (e.g. UpperArm -> LowerArm). Positions the mid joint; writes pose rotations
     * for both bones. [pole] is a world-space hint for the bend plane (e.g. elbow should point back/down).
     */
    fun solveTwoBoneIK(rootId: String, midId: String, endId: String, target: Vec3, pole: Vec3 = Vec3(0f, 0f, -1f)): Boolean {
        val root = bones.find { it.id == rootId } ?: return false
        val mid = bones.find { it.id == midId } ?: return false
        val end = bones.find { it.id == endId } ?: return false

        val pose = poseWorldMatrices()
        val rootPos = bonePosition(pose.getValue(root.id))

        // bone lengths from rest pose (constant)
        val bind = bindWorldMatrices()
        val l1 = (bonePosition(bind.getValue(mid.id)) - bonePosition(bind.getValue(root.id))).length()
        val l2 = (bonePosition(bind.getValue(end.id)) - bonePosition(bind.getValue(mid.id))).length()
        if (l1 < 1e-5f || l2 < 1e-5f) return false

        val toTarget = target - rootPos
        var d = toTarget.length().coerceIn(abs(l1 - l2) + 1e-4f, l1 + l2 - 1e-4f)
        val u = toTarget.normalized()
        // angle at root between u and the upper bone
        val cosA = ((l1 * l1 + d * d - l2 * l2) / (2f * l1 * d)).coerceIn(-1f, 1f)
        val alpha = kotlin.math.acos(cosA)
        // perpendicular component in the bend plane
        var perp = pole - u * pole.dot(u)
        if (perp.lengthSquared() < 1e-8f) perp = u.cross(Vec3(0f, 0f, 1f))
        perp = perp.normalized()
        val upperDir = u * cos(alpha) + perp * sin(alpha)
        val newMid = rootPos + upperDir * l1
        // aim the end bone at the (unclamped for orientation) target direction from the new mid position
        val clampTarget = rootPos + u * d
        val lowerDir = (clampTarget - newMid).normalized()

        val curMidDir = (bonePosition(pose.getValue(mid.id)) - rootPos).normalized()
        // keep the pole on the correct side: shortest arc gets joints close; full solution orients lower bone exactly
        val r1 = shortestArcMatrix(curMidDir, upperDir)
        val rootNewWorldRot = r1 * rotationOnly(pose.getValue(root.id))

        // bone local rotations: world * inverse(parent world rot)
        val rootParent = root.parentId?.let { pid -> bones.find { it.id == pid } }
        val rootParentRot = if (rootParent != null) rotationOnly(pose.getValue(rootParent.id)) else Mat4.identity()
        val rootLocalNew = rootParentRot.invert() * rootNewWorldRot
        root.poseRotationDeg = eulerFromMatrix(rootLocalNew)

        // recompute pose matrices after root change
        val pose2 = poseWorldMatrices()
        val newMidPos = bonePosition(pose2.getValue(mid.id))
        val curEndDir = (bonePosition(pose2.getValue(end.id)) - newMidPos).normalized()
        val r2 = shortestArcMatrix(curEndDir, lowerDir)
        val midNewWorldRot = r2 * rotationOnly(pose2.getValue(mid.id))
        val midParent = mid.parentId?.let { pid -> bones.find { it.id == pid } }
        val midParentNewRot = if (midParent != null) rotationOnly(pose2.getValue(midParent.id)) else Mat4.identity()
        val midLocalNew = midParentNewRot.invert() * midNewWorldRot
        mid.poseRotationDeg = eulerFromMatrix(midLocalNew)
        return true
    }

    private fun rotationOnly(m: Mat4): Mat4 = fromRow3x3(upper3x3(m), Vec3.ZERO)
}

/** Per-vertex skin binding: up to 4 bone influences per vertex. */
class SkinBinding(val vertexCount: Int) {
    val boneIndices = IntArray(vertexCount * 4) { -1 }
    val weights = FloatArray(vertexCount * 4)

    fun setInfluence(vertex: Int, slot: Int, bone: Int, weight: Float) {
        boneIndices[vertex * 4 + slot] = bone; weights[vertex * 4 + slot] = weight
    }

    fun normalize(vertex: Int) {
        var sum = 0f
        for (s in 0 until 4) sum += weights[vertex * 4 + s]
        if (sum > 1e-8f) for (s in 0 until 4) weights[vertex * 4 + s] /= sum
    }
}

/** Linear-blend skinning: writes skinned positions into [out] (same layout as mesh.positions). */
fun skinPositions(skeleton: Skeleton, binding: SkinBinding, mesh: Mesh, out: FloatArray) {
    val skin = skeleton.skinMatrices()
    for (v in 0 until mesh.vertexCount) {
        var x = 0f; var y = 0f; var z = 0f
        for (s in 0 until 4) {
            val bi = binding.boneIndices[v * 4 + s]
            val w = binding.weights[v * 4 + s]
            if (bi < 0 || w == 0f) continue
            val m = skin[bi]
            val px = mesh.positions[v * 3]; val py = mesh.positions[v * 3 + 1]; val pz = mesh.positions[v * 3 + 2]
            x += (m[0, 0] * px + m[1, 0] * py + m[2, 0] * pz + m[3, 0]) * w
            y += (m[0, 1] * px + m[1, 1] * py + m[2, 1] * pz + m[3, 1]) * w
            z += (m[0, 2] * px + m[1, 2] * py + m[2, 2] * pz + m[3, 2]) * w
        }
        out[v * 3] = x; out[v * 3 + 1] = y; out[v * 3 + 2] = z
    }
}

/** Paint one bone's weight over vertices in radius, with smooth falloff. Normalises all touched vertices. */
fun paintBoneWeight(skeleton: Skeleton, binding: SkinBinding, mesh: Mesh, boneName: String, center: Vec3, radius: Float, amount: Float) {
    val boneIndex = skeleton.bones.indexOfFirst { it.name == boneName }
    if (boneIndex < 0) return
    for (v in 0 until mesh.vertexCount) {
        val d = mesh.vertex(v).distanceTo(center)
        if (d >= radius) continue
        val falloff = 1f - d / radius
        val delta = amount * falloff * falloff * (3f - 2f * falloff)
        // find existing slot or a free slot / the weakest slot
        var slot = -1
        var weakest = 0
        for (s in 0 until 4) {
            if (binding.boneIndices[v * 4 + s] == boneIndex) { slot = s; break }
            if (binding.weights[v * 4 + s] < binding.weights[v * 4 + weakest]) weakest = s
        }
        if (slot < 0) { slot = weakest; binding.boneIndices[v * 4 + slot] = boneIndex; binding.weights[v * 4 + slot] = 0f }
        binding.weights[v * 4 + slot] = (binding.weights[v * 4 + slot] + delta).coerceIn(0f, 1f)
        binding.normalize(v)
    }
}

/** Distance-based automatic skin weights: each vertex weighted to nearest bone segments (top-4, normalised). */
fun autoSkinWeights(skeleton: Skeleton, mesh: Mesh): SkinBinding {
    val binding = SkinBinding(mesh.vertexCount)
    val bind = skeleton.bindWorldMatrices()
    // bone segments in bind pose
    data class Segment(val index: Int, val a: Vec3, val b: Vec3)
    val segments = mutableListOf<Segment>()
    skeleton.bones.forEachIndexed { i, bone ->
        val child = skeleton.bones.firstOrNull { it.parentId == bone.id }
        val a = skeleton.bonePosition(bind.getValue(bone.id))
        val b = child?.let { skeleton.bonePosition(bind.getValue(it.id)) } ?: (a + Vec3(0f, 0.01f, 0f))
        segments.add(Segment(i, a, b))
    }
    fun distToSegment(p: Vec3, a: Vec3, b: Vec3): Float {
        val ab = b - a
        val t = if (ab.lengthSquared() < 1e-10f) 0f else ((p - a).dot(ab) / ab.lengthSquared()).coerceIn(0f, 1f)
        return (p - (a + ab * t)).length()
    }
    for (v in 0 until mesh.vertexCount) {
        val p = mesh.vertex(v)
        val distances = segments.map { distToSegment(p, it.a, it.b) to it.index }
        val nearest = distances.sortedBy { it.first }.take(4)
        // inverse-square falloff for smooth transitions
        var total = 0f
        val ws = nearest.map { (d, idx) -> val w = 1f / ((d * d) + 1e-4f); total += w; w to idx }
        ws.forEachIndexed { s, (w, idx) ->
            binding.boneIndices[v * 4 + s] = idx
            binding.weights[v * 4 + s] = w / total
        }
    }
    return binding
}
