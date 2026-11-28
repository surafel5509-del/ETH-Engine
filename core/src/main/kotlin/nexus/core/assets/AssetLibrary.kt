package nexus.core.assets

import nexus.core.math.Vec3
import nexus.core.mesh.Mesh
import nexus.core.mesh.MeshOps
import nexus.core.mesh.Primitives
import java.util.Random

/**
 * Built-in offline asset library. Every asset is generated procedurally at first use from the bundled
 * engine primitives — nothing is downloaded, no network is required, total APK size stays small.
 * Ids are stable so projects can reference them.
 */
object AssetLibrary {

    enum class Category { PRIMITIVE, FURNITURE, NATURE, VEHICLE, BUILDING, PROP, LIGHTING, MATERIAL, ANIMATION }

    data class AssetDef(val id: String, val name: String, val category: Category, val factory: () -> Mesh)

    private fun transformed(mesh: Mesh, scale: Vec3 = Vec3.ONE, offset: Vec3 = Vec3.ZERO, rotateYDeg: Float = 0f): Mesh {
        val rot = nexus.core.math.Mat4.rotationY(Math.toRadians(rotateYDeg.toDouble()).toFloat())
        for (i in 0 until mesh.vertexCount) {
            var p = mesh.vertex(i)
            p = Vec3(p.x * scale.x, p.y * scale.y, p.z * scale.z)
            p = rot.transformDirection(p)
            p = p + offset
            mesh.setVertex(i, p)
        }
        mesh.computeNormals()
        return mesh
    }

    val ALL: List<AssetDef> = listOf(
        AssetDef("prim_cube", "Cube", Category.PRIMITIVE) { Primitives.cube() },
        AssetDef("prim_uvsphere", "UV Sphere", Category.PRIMITIVE) { Primitives.uvSphere() },
        AssetDef("prim_icosphere", "Icosphere", Category.PRIMITIVE) { Primitives.icoSphere(2) },
        AssetDef("prim_cylinder", "Cylinder", Category.PRIMITIVE) { Primitives.cylinder() },
        AssetDef("prim_cone", "Cone", Category.PRIMITIVE) { Primitives.cone() },
        AssetDef("prim_torus", "Torus", Category.PRIMITIVE) { Primitives.torus() },
        AssetDef("prim_plane", "Plane", Category.PRIMITIVE) { Primitives.plane(4f, 4f, 4, 4) },
        AssetDef("prim_capsule", "Capsule", Category.PRIMITIVE) { Primitives.capsule() },
        AssetDef("prim_monkey", "Monkey Head", Category.PRIMITIVE) { Primitives.monkey() },

        AssetDef("furn_chair", "Chair", Category.FURNITURE) {
            var chair = transformed(Primitives.cube(1f), Vec3(0.45f, 0.06f, 0.45f), Vec3(0f, 0.45f, 0f))           // seat
            val back = transformed(Primitives.cube(1f), Vec3(0.45f, 0.5f, 0.06f), Vec3(0f, 0.72f, -0.19f))        // backrest
            chair = MeshOps.join(chair, back)
            for ((dx, dz) in listOf(-0.18f to -0.18f, 0.18f to -0.18f, -0.18f to 0.18f, 0.18f to 0.18f)) {
                chair = MeshOps.join(chair, transformed(Primitives.cylinder(0.03f, 0.45f, 8), Vec3.ONE, Vec3(dx, 0.225f, dz)))
            }
            chair
        },
        AssetDef("furn_table", "Table", Category.FURNITURE) {
            var table = transformed(Primitives.cube(1f), Vec3(1.1f, 0.07f, 0.7f), Vec3(0f, 0.74f, 0f))             // top
            for ((dx, dz) in listOf(-0.48f to -0.28f, 0.48f to -0.28f, -0.48f to 0.28f, 0.48f to 0.28f)) {
                table = MeshOps.join(table, transformed(Primitives.cylinder(0.05f, 0.72f, 8), Vec3.ONE, Vec3(dx, 0.36f, dz)))
            }
            table
        },
        AssetDef("furn_shelf", "Shelf", Category.FURNITURE) {
            var shelf = transformed(Primitives.cube(1f), Vec3(0.8f, 1.6f, 0.3f), Vec3(0f, 0.8f, 0f))
            shelf
        },

        AssetDef("nat_tree_pine", "Pine Tree", Category.NATURE) {
            var tree = transformed(Primitives.cylinder(0.18f, 1.2f, 8), Vec3.ONE, Vec3(0f, 0.6f, 0f))
            tree = MeshOps.join(tree, transformed(Primitives.cone(1.1f, 1.6f, 10), Vec3.ONE, Vec3(0f, 1.8f, 0f)))
            tree = MeshOps.join(tree, transformed(Primitives.cone(0.8f, 1.3f, 10), Vec3.ONE, Vec3(0f, 2.6f, 0f)))
            tree
        },
        AssetDef("nat_tree_oak", "Oak Tree", Category.NATURE) {
            var tree = transformed(Primitives.cylinder(0.22f, 1.6f, 8), Vec3.ONE, Vec3(0f, 0.8f, 0f))
            tree = MeshOps.join(tree, transformed(Primitives.icoSphere(1, 1.15f), Vec3(1f, 0.9f, 1f), Vec3(0f, 2.2f, 0f)))
            tree
        },
        AssetDef("nat_rock", "Rock", Category.NATURE) {
            val rock = Primitives.icoSphere(1, 0.7f)
            val rnd = Random(1234)
            for (i in 0 until rock.vertexCount) {
                val p = rock.vertex(i)
                val n = p.normalized()
                val bump = 1f + (rnd.nextFloat() - 0.5f) * 0.35f
                rock.setVertex(i, Vec3(p.x * bump, p.y * bump * 0.75f, p.z * bump))
            }
            rock.computeNormals()
            rock
        },
        AssetDef("nat_bush", "Bush", Category.NATURE) {
            transformed(Primitives.icoSphere(1, 0.55f), Vec3(1.2f, 0.8f, 1.2f), Vec3(0f, 0.4f, 0f))
        },

        AssetDef("veh_wheel", "Car Wheel", Category.VEHICLE) {
            var wheel = transformed(Primitives.cylinder(0.34f, 0.22f, 16), Vec3.ONE, Vec3(0f, 0f, 0f))
            wheel = MeshOps.join(wheel, transformed(Primitives.cylinder(0.12f, 0.24f, 12), Vec3.ONE, Vec3(0f, 0f, 0f)))
            // rotate cylinder axis to be horizontal
            val rot = nexus.core.math.Mat4.rotationX((Math.PI / 2.0).toFloat())
            for (i in 0 until wheel.vertexCount) {
                val p = wheel.vertex(i)
                wheel.setVertex(i, rot.transformDirection(p))
            }
            wheel.computeNormals()
            wheel
        },

        AssetDef("bld_house", "House", Category.BUILDING) {
            var house = transformed(Primitives.cube(1f), Vec3(1.3f, 1.1f, 1.3f), Vec3(0f, 0.55f, 0f))
            house = MeshOps.join(house, transformed(Primitives.cone(1.35f, 0.85f, 4), Vec3(1.05f, 1f, 1.05f), Vec3(0f, 1.5f, 0f), 45f))
            house
        },

        AssetDef("prop_barrel", "Barrel", Category.PROP) {
            transformed(Primitives.cylinder(0.32f, 0.9f, 14), Vec3(1f, 1f, 1f), Vec3(0f, 0.45f, 0f))
        },
        AssetDef("prop_crate", "Crate", Category.PROP) {
            transformed(Primitives.cube(0.7f), Vec3.ONE, Vec3(0f, 0.35f, 0f))
        },
        AssetDef("prop_lamp_post", "Lamp Post", Category.PROP) {
            var post = transformed(Primitives.cylinder(0.06f, 2.6f, 8), Vec3.ONE, Vec3(0f, 1.3f, 0f))
            post = MeshOps.join(post, transformed(Primitives.cube(1f), Vec3(0.3f, 0.18f, 0.3f), Vec3(0f, 2.65f, 0f)))
            post
        },
        AssetDef("prop_weapon_sword", "Sword", Category.PROP) {
            var sword = transformed(Primitives.cube(1f), Vec3(0.09f, 1.1f, 0.02f), Vec3(0f, 0.95f, 0f))
            sword = MeshOps.join(sword, transformed(Primitives.cylinder(0.03f, 0.32f, 8), Vec3.ONE, Vec3(0f, 0.16f, 0f)))
            sword = MeshOps.join(sword, transformed(Primitives.cube(1f), Vec3(0.26f, 0.06f, 0.06f), Vec3(0f, 0.36f, 0f)))
            sword
        }
    )

    fun byId(id: String): AssetDef? = ALL.find { it.id == id }
    fun byCategory(category: Category): List<AssetDef> = ALL.filter { it.category == category }
}
