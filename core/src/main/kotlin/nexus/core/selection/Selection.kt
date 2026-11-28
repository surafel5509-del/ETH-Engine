package nexus.core.selection

import nexus.core.math.BoundingBox
import nexus.core.math.Mat4
import nexus.core.math.Ray
import nexus.core.math.Vec3
import nexus.core.math.rayAABB
import nexus.core.math.rayTriangle
import nexus.core.scene.Scene
import nexus.core.scene.SceneNodeType
import nexus.core.scene.SceneObject
import nexus.core.spatial.Bvh

data class PickResult(val objectId: String, val distance: Float, val faceIndex: Int)

/** Ray-based object picking used by the viewport (tap to select, long-press for context menu). */
object Raycaster {

    fun pick(scene: Scene, ray: Ray, selectionOnlyVisible: Boolean = true): PickResult? {
        var best: PickResult? = null
        val byId = HashMap<String, SceneObject>(scene.objects.size * 2)
        for (o in scene.objects) byId[o.id] = o
        val dirN = ray.direction.normalized()
        for (obj in scene.objects) {
            if (selectionOnlyVisible && !obj.visible) continue
            if (obj.type != SceneNodeType.MESH) continue
            val mesh = obj.mesh ?: continue
            val world = scene.worldMatrix(obj, HashMap(), byId)
            // broad phase: AABB in world space
            if (!broadPhase(mesh, world, ray)) continue
            val inv = world.invert()
            val localRay = Ray(inv.transformPoint(ray.origin), inv.transformDirection(ray.direction).normalized())
            val localHit = nearestLocalHit(mesh, localRay)
            if (localHit != null) {
                val worldHit = world.transformPoint(localRay.pointAt(localHit.t))
                val worldDist = (worldHit - ray.origin).dot(dirN)
                if (best == null || worldDist < best!!.distance) {
                    best = PickResult(obj.id, worldDist, localHit.faceIndex)
                }
            }
        }
        return best
    }

    fun pickAll(scene: Scene, ray: Ray): List<PickResult> {
        val results = mutableListOf<PickResult>()
        val byId = HashMap<String, SceneObject>(scene.objects.size * 2)
        for (o in scene.objects) byId[o.id] = o
        val dirN = ray.direction.normalized()
        for (obj in scene.objects) {
            if (!obj.visible || obj.type != SceneNodeType.MESH) continue
            val mesh = obj.mesh ?: continue
            val world = scene.worldMatrix(obj, HashMap(), byId)
            if (!broadPhase(mesh, world, ray)) continue
            val inv = world.invert()
            val localRay = Ray(inv.transformPoint(ray.origin), inv.transformDirection(ray.direction).normalized())
            val localHit = nearestLocalHit(mesh, localRay)
            if (localHit != null) {
                val worldHit = world.transformPoint(localRay.pointAt(localHit.t))
                val worldDist = (worldHit - ray.origin).dot(dirN)
                results.add(PickResult(obj.id, worldDist, localHit.faceIndex))
            }
        }
        return results.sortedBy { it.distance }
    }

    /** Narrow-phase nearest hit: BVH for large meshes, direct face scan otherwise. */
    private fun nearestLocalHit(mesh: nexus.core.mesh.Mesh, localRay: Ray): nexus.core.spatial.BvhHit? {
        var tris = 0
        for (f in mesh.faces) if (f.size >= 3) tris += f.size - 2
        if (tris >= Bvh.MIN_TRIANGLES_FOR_BVH) return Bvh.build(mesh).intersect(localRay)
        var bestT = Float.POSITIVE_INFINITY
        var bestFace = -1
        for (fi in mesh.faces.indices) {
            val f = mesh.faces[fi]
            for (i in 1 until f.size - 1) {
                val t = rayTriangle(localRay, mesh.vertex(f[0]), mesh.vertex(f[i]), mesh.vertex(f[i + 1]))
                if (t != null && t < bestT) { bestT = t; bestFace = fi }
            }
        }
        return if (bestFace >= 0) nexus.core.spatial.BvhHit(bestT, -1, bestFace) else null
    }

    private fun broadPhase(mesh: nexus.core.mesh.Mesh, world: Mat4, ray: Ray): Boolean {
        val local = mesh.bounds()
        if (local.isEmpty()) return false
        // transform 8 corners to world AABB
        val corners = mutableListOf<Vec3>()
        for (x in 0..1) for (y in 0..1) for (z in 0..1) {
            corners.add(world.transformPoint(Vec3(if (x == 0) local.min.x else local.max.x, if (y == 0) local.min.y else local.max.y, if (z == 0) local.min.z else local.max.z)))
        }
        val wb = BoundingBox.ofPoints(corners)
        return rayAABB(ray, wb) != null
    }
}
