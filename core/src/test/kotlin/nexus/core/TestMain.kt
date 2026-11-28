package nexus.core

import nexus.core.anim.AnimatedProperty
import nexus.core.anim.AnimationClip
import nexus.core.anim.AnimationPlayer
import nexus.core.anim.FCurve
import nexus.core.anim.Interpolation
import nexus.core.assets.AssetLibrary
import nexus.core.camera.CameraData
import nexus.core.math.BoundingBox
import nexus.core.camera.ProjectionMode
import nexus.core.io.GlbIO
import nexus.core.io.ObjIO
import nexus.core.io.PlyIO
import nexus.core.io.StlIO
import nexus.core.lighting.LightData
import nexus.core.lighting.LightType
import nexus.core.material.Material
import nexus.core.math.Mat4
import nexus.core.math.Ray
import nexus.core.math.Vec3
import nexus.core.mesh.Mesh
import nexus.core.mesh.MeshOps
import nexus.core.mesh.Primitives
import nexus.core.particles.ParticlePreset
import nexus.core.particles.ParticleSystem
import nexus.core.physics.CollisionShape
import nexus.core.physics.PhysicsWorld
import nexus.core.physics.RigidBody
import nexus.core.rig.Skeleton
import nexus.core.rig.SkinBinding
import nexus.core.rig.autoSkinWeights
import nexus.core.rig.eulerFromMatrix
import nexus.core.rig.paintBoneWeight
import nexus.core.rig.skinPositions
import nexus.core.sculpt.Brush
import nexus.core.sculpt.Sculptor
import nexus.core.sculpt.StrokeSample
import nexus.core.scene.Scene
import nexus.core.scene.SceneNodeType
import nexus.core.scene.SceneObject
import nexus.core.spatial.Bvh
import nexus.core.selection.Raycaster
import nexus.core.serialization.JsonValue
import nexus.core.serialization.ProjectFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.sqrt

private var passed = 0
private var failed = 0
private val failures = mutableListOf<String>()

private fun check(name: String, condition: Boolean) {
    if (condition) { passed++ } else { failed++; failures.add(name); println("  FAIL: $name") }
}

private fun <T> eq(name: String, actual: T, expected: T) = check("$name (expected=$expected actual=$actual)", actual == expected)
private fun near(name: String, actual: Float, expected: Float, eps: Float = 1e-3f) =
    check("$name (expected≈$expected actual=$actual)", abs(actual - expected) <= eps)

private fun vol(m: Mesh) = m.signedVolume()

fun main() {
    println("NEXUS 3D Studio — core engine verification suite\n=================================================")

    // ---------------------------------------------------------------- math
    run {
        val r = Mat4.rotationY((Math.PI / 2.0).toFloat())
        val v = r.transformDirection(Vec3(0f, 0f, 1f))
        near("rotationY(90°) maps +Z to +X", v.x, 1f, 1e-4f); near("rotationY(90°) y", v.y, 0f, 1e-4f); near("rotationY(90°) z", v.z, 0f, 1e-4f)

        val look = Mat4.lookAt(Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UP)
        val origin = look.transformPoint(Vec3.ZERO)
        near("lookAt origin z", origin.z, -5f, 1e-4f); near("lookAt origin x", origin.x, 0f, 1e-4f)

        val model = Mat4.model(Vec3(1f, 2f, 3f), Vec3(10f, 20f, 30f), Vec3(2f, 2f, 2f))
        val p = Vec3(0.25f, -0.5f, 0.75f)
        val roundTrip = model.invert().transformPoint(model.transformPoint(p))
        check("model*inverse roundtrip", (roundTrip - p).length() < 1e-3f)

        val maxIdentity = model * model.invert()
        var diagOk = true
        for (i in 0 until 4) for (j in 0 until 4) {
            val want = if (i == j) 1f else 0f
            if (abs(maxIdentity[i, j] - want) > 1e-3f) diagOk = false
        }
        check("model*inverse = identity", diagOk)
    }

    // ---------------------------------------------------------------- primitives
    run {
        val cube = Primitives.cube(1.6f)
        eq("cube verts", cube.vertexCount, 24); eq("cube faces", cube.faceCount, 6)
        near("cube volume", vol(cube), 1.6f * 1.6f * 1.6f, 1e-3f)
        near("cube bounds max", cube.bounds().max.x, 0.8f, 1e-5f)

        eq("icosphere(0) verts", Primitives.icoSphere(0).vertexCount, 12)
        eq("icosphere(0) faces", Primitives.icoSphere(0).faceCount, 20)
        eq("icosphere(1) verts", Primitives.icoSphere(1).vertexCount, 42)
        eq("icosphere(2) verts", Primitives.icoSphere(2).vertexCount, 162)
        eq("icosphere(3) verts", Primitives.icoSphere(3).vertexCount, 642)

        val plane = Primitives.plane(2f, 2f, 2, 2)
        eq("plane 2x2 verts", plane.vertexCount, 9); eq("plane 2x2 faces", plane.faceCount, 4)

        for (name in Primitives.ALL) {
            val m = Primitives.create(name)
            check("primitive $name has geometry", m.vertexCount >= 3 && m.faceCount >= 1)
            check("primitive $name outward winding", vol(m) >= -1e-3f)
            var degenerate = false
            for (f in m.faces) {
                if (f.size < 3) { degenerate = true; break }
                val seen = HashSet<Int>()
                for (v in f) if (v < 0 || v >= m.vertexCount || !seen.add(v)) { degenerate = true }
                if (degenerate) break
            }
            check("primitive $name valid faces", !degenerate)
        }
        val monkey = Primitives.monkey()
        check("monkey has decent density", monkey.vertexCount > 100 && monkey.faceCount > 60)
    }

    // ---------------------------------------------------------------- mesh ops
    run {
        // extrude
        val cube = Primitives.cube(1f)
        val topFaces = cube.faces.indices.filter { cube.faceNormal(cube.faces[it]).y > 0.9f }.toSet()
        eq("cube has 1 top face", topFaces.size, 1)
        val v0 = cube.vertexCount
        MeshOps.extrude(cube, topFaces, 1f)
        eq("extrude adds rim verts", cube.vertexCount, v0 + 4)
        near("extrude volume", vol(cube), 1f + 1f, 1e-2f)

        // inset
        val cube2 = Primitives.cube(1f)
        val faces2 = setOf(0)
        MeshOps.inset(cube2, faces2, 0.25f)
        check("inset creates rim quads", cube2.faceCount == 6 + 4)

        // subdivide
        val cube3 = Primitives.cube(1.4f)
        val before = vol(cube3)
        MeshOps.subdivide(cube3)
        eq("subdivide cube face count", cube3.faceCount, 24)
        check("subdivide all quads", cube3.faces.all { it.size == 4 })
        near("subdivide preserves volume", vol(cube3), before, 1e-2f)

        // merge by distance: welded cube corners => 8 unique positions, volume preserved
        val cube4 = Primitives.cube(1.2f)
        val removed = MeshOps.mergeByDistance(cube4, 1e-3f)
        eq("merge cube welded to 8 verts", cube4.vertexCount, 8)
        near("merge preserves volume", vol(cube4), 1.2f * 1.2f * 1.2f, 1e-2f)
        check("merge removed duplicates", removed == 16)

        // dissolve edge
        val cube5 = Primitives.cube(1f)
        val edge = cube5.uniqueEdges().first()
        val dissolved = MeshOps.dissolveEdge(cube5, edge.first, edge.second)
        check("dissolve edge works", dissolved && cube5.faceCount == 5)

        // join / separate
        val cubeA = Primitives.cube()
        val cubeB = Primitives.cube()
        MeshOps.translate(cubeB, Vec3(5f, 0f, 0f))
        val joined = MeshOps.join(cubeA, cubeB)
        eq("join vertex count", joined.vertexCount, 48)
        val shells = MeshOps.separate(joined)
        eq("separate finds 2 shells", shells.size, 2)

        // mirror
        val half = Primitives.cube(1f)
        val mirrored = MeshOps.mirrorCopy(half, 0)
        near("mirror keeps volume magnitude", abs(vol(mirrored)), 1f, 1e-3f)
        near("mirror flips x bounds", mirrored.bounds().min.x, -0.5f, 1e-5f)

        // knife plane keeps volume
        val cube6 = Primitives.cube(1.5f)
        val before6 = vol(cube6)
        MeshOps.knifePlane(cube6, Vec3.ZERO, Vec3(0f, 1f, 0f))
        near("knife preserves volume", vol(cube6), before6, 2e-2f)

        // bridge loops (top ring vs bottom ring of a cube reordered)
        val cube7 = Primitives.cube(1f)
        val top = cube7.faces.indexOfFirst { cube7.faceNormal(it).y > 0.9f }
        val bottom = cube7.faces.indexOfFirst { cube7.faceNormal(it).y < -0.9f }
        val topVerts = cube7.faces[top].toList(); val bottomVerts = cube7.faces[bottom].toList()
        // build open tube illusion: remove top & bottom faces, bridge
        cube7.removeFaces(setOf(top, bottom))
        val sidesBefore = cube7.faceCount
        MeshOps.bridgeLoops(cube7, topVerts, bottomVerts)
        eq("bridge adds quad faces", cube7.faceCount, sidesBefore + 4)

        // proportional translate
        val sphere = Primitives.uvSphere(12, 8, 1f)
        val ysBefore = sphere.positions.indices.step(3).map { sphere.positions[it + 1] }
        MeshOps.translateVertices(sphere, setOf(0), Vec3(0f, 0.5f, 0f), radius = 3f)
        val moved = sphere.positions.indices.step(3).count { i -> abs(sphere.positions[i + 1] - ysBefore[i / 3]) > 1e-6f }
        check("proportional editing moves neighbours", moved > 5)

        // duplicate faces
        val cube8 = Primitives.cube(1f)
        val fc = cube8.faceCount
        MeshOps.duplicateFaces(cube8, setOf(0), 0.5f)
        eq("duplicate adds a face", cube8.faceCount, fc + 1)
    }

    // ---------------------------------------------------------------- sculpt
    run {
        val sphere = Primitives.uvSphere(16, 12, 1f)
        val outward = sphere.vertex(0).normalized()
        val before = sphere.positionsArray().copyOf()
        Sculptor.apply(sphere, Brush.DRAW, StrokeSample(Vec3(0f, 1f, 0f), Vec3(0f, 1f, 0f), radius = 0.8f, strength = 0.8f))
        var topMoved = false
        for (i in 0 until sphere.vertexCount) {
            if (sphere.vertex(i).y > before[i * 3 + 1] + 1e-4f) { topMoved = true; break }
        }
        check("draw brush displaces surface", topMoved)

        // masked vertices do not move
        val sphere2 = Primitives.uvSphere(12, 8, 1f)
        sphere2.mask.fill(1f)
        val before2 = sphere2.positionsArray().copyOf()
        Sculptor.apply(sphere2, Brush.INFLATE, StrokeSample(Vec3.ZERO, Vec3(0f, 1f, 0f), radius = 2f, strength = 1f))
        check("masked verts are immovable", sphere2.positionsArray().contentEquals(before2))

        // smooth relax spike
        val sphere3 = Primitives.uvSphere(12, 8, 1f)
        val centerIdx = (0 until sphere3.vertexCount).maxByOrNull { i -> sphere3.vertex(i).y }!!
        sphere3.setVertex(centerIdx, Vec3(0f, 2.2f, 0f))
        Sculptor.apply(sphere3, Brush.SMOOTH, StrokeSample(Vec3(0f, 2.2f, 0f), Vec3(0f, 1f, 0f), radius = 1.5f, strength = 1f))
        check("smooth relaxes spike", sphere3.vertex(centerIdx).y < 2.2f)

        // snapshot/restore
        val sphere4 = Primitives.uvSphere(10, 6, 1f)
        val snap = Sculptor.snapshot(sphere4)
        Sculptor.apply(sphere4, Brush.INFLATE, StrokeSample(Vec3.ZERO, Vec3(0f, 1f, 0f), radius = 3f, strength = 1f))
        Sculptor.restore(sphere4, snap)
        check("stroke undo restores positions", sphere4.positionsArray().contentEquals(snap.positions))
    }

    // ---------------------------------------------------------------- animation
    run {
        val curve = FCurve("test.location", 3)
        curve.addKey(0.0, doubleArrayOf(0.0, 0.0, 0.0), Interpolation.LINEAR)
        curve.addKey(10.0, doubleArrayOf(10.0, 0.0, 0.0), Interpolation.LINEAR)
        val mid = curve.evaluate(5.0)
        near("linear midpoint", mid[0].toFloat(), 5f, 1e-5f)

        val const = FCurve("c.location", 3)
        const.addKey(0.0, doubleArrayOf(1.0, 2.0, 3.0), Interpolation.CONSTANT)
        const.addKey(10.0, doubleArrayOf(9.0, 9.0, 9.0), Interpolation.CONSTANT)
        eq("constant holds first key", const.evaluate(9.99)[0], 1.0)
        eq("constant past last key", const.evaluate(11.0)[0], 9.0)

        val bez = FCurve("b.location", 3)
        bez.addKey(0.0, doubleArrayOf(0.0, 0.0, 0.0), Interpolation.BEZIER)
        bez.addKey(10.0, doubleArrayOf(10.0, 0.0, 0.0), Interpolation.BEZIER)
        bez.addKey(20.0, doubleArrayOf(20.0, 0.0, 0.0), Interpolation.BEZIER)
        val bzMid = bez.evaluate(5.0)[0]
        near("bezier midpoint exact", bzMid.toFloat(), 5f, 1e-4f)
        near("bezier at key", bez.evaluate(10.0)[0].toFloat(), 10f, 1e-4f)

        // scene keyframing roundtrip
        val scene = Scene("anim-test")
        val cube = Engine.addPrimitive(scene, "Cube")
        val clip = AnimationClip("TestClip")
        AnimationPlayer.keyframe(scene, clip, cube.id, 0.0, listOf(AnimatedProperty.LOCATION))
        cube.transform.position = Vec3(4f, 2f, 0f)
        AnimationPlayer.keyframe(scene, clip, cube.id, 30.0, listOf(AnimatedProperty.LOCATION))
        AnimationPlayer.apply(scene, clip, 15.0)
        check("keyframe interpolation moves object", abs(cube.transform.position.x - 2f) < 0.01f)

        // visibility keys
        AnimationPlayer.keyframe(scene, clip, cube.id, 0.0, listOf(AnimatedProperty.VISIBILITY))
        cube.visible = false
        AnimationPlayer.keyframe(scene, clip, cube.id, 10.0, listOf(AnimatedProperty.VISIBILITY))
        cube.visible = true
        AnimationPlayer.apply(scene, clip, 5.0)
        eq("visibility key applied", cube.visible, true)
    }

    // ---------------------------------------------------------------- rig
    run {
        val skel = Skeleton().humanoidPreset()
        eq("humanoid bone count", skel.bones.size, 19)

        // identity pose: skinned == bind positions
        val mesh = Primitives.uvSphere(12, 8, 0.5f).also {
            // center the mesh at hips height
            for (i in 0 until it.vertexCount) {
                val p = it.vertex(i)
                it.setVertex(i, Vec3(p.x, p.y + 1.1f, p.z))
            }
        }
        val binding = autoSkinWeights(skel, mesh)
        val out = FloatArray(mesh.positions.size)
        skinPositions(skel, binding, mesh, out)
        var maxDev = 0f
        for (i in out.indices) maxDev = maxOf(maxDev, abs(out[i] - mesh.positions[i]))
        check("identity pose skinning ~no deviation", maxDev < 1e-4f)

        // paint a full-weight vertex to LowerArm.L and rotate the arm; vertex must move
        val v = (0 until mesh.vertexCount).maxByOrNull { i -> abs(mesh.vertex(i).x - (-0.5f)) }!!
        val b = skel.bones.indexOfFirst { it.name == "LowerArm.L" }
        for (s in 0 until 4) { binding.boneIndices[v * 4 + s] = -1; binding.weights[v * 4 + s] = 0f }
        binding.boneIndices[v * 4] = b; binding.weights[v * 4] = 1f
        val before = mesh.vertex(v)
        skel.bones.first { it.name == "UpperArm.L" }.poseRotationDeg = Vec3(0f, 0f, 45f)
        skinPositions(skel, binding, mesh, out)
        val after = Vec3(out[v * 3], out[v * 3 + 1], out[v * 3 + 2])
        check("bone rotation moves skinned vertex", (after - before).length() > 0.01f)

        // weight painting normalises
        val skel2 = Skeleton().humanoidPreset()
        val binding2 = SkinBinding(mesh.vertexCount)
        paintBoneWeight(skel2, binding2, mesh, "Spine", Vec3(0f, 1.1f, 0f), 2f, 0.9f)
        var weightSumOk = true
        for (i in 0 until mesh.vertexCount) {
            var sum = 0f
            for (s in 0 until 4) sum += binding2.weights[i * 4 + s]
            if (abs(sum - 1f) > 1e-3f && sum > 0f) weightSumOk = false
        }
        check("painted weights normalized", weightSumOk)

        // two-bone IK: reach hand toward a target in front of the chest
        val skel3 = Skeleton().humanoidPreset()
        val pose0 = skel3.poseWorldMatrices()
        fun handPos() = skel3.bonePosition(skel3.poseWorldMatrices().getValue(skel3.bones.first { it.name == "Hand.L" }.id))
        val target = Vec3(-0.5f, 1.42f, -0.18f)
        val ok = skel3.solveTwoBoneIK(
            skel3.bones.first { it.name == "UpperArm.L" }.id,
            skel3.bones.first { it.name == "LowerArm.L" }.id,
            skel3.bones.first { it.name == "Hand.L" }.id,
            target, Vec3(0f, 0f, -1f)
        )
        check("IK solves", ok)
        val hand = handPos()
        check("hand reaches target", hand.distanceTo(target) < 0.05f)

        // euler roundtrip
        val e = Vec3(25f, -40f, 65f)
        val m = Mat4.eulerDegrees(e)
        val back = eulerFromMatrix(m)
        val m2 = Mat4.eulerDegrees(back)
        check("euler roundtrip matrix equal", m2.transformDirection(Vec3(0.3f, 0.8f, 0.5f)).distanceTo(m.transformDirection(Vec3(0.3f, 0.8f, 0.5f))) < 1e-3f)
    }

    // ---------------------------------------------------------------- physics
    run {
        val world = PhysicsWorld(Vec3(0f, -9.81f, 0f))
        world.groundY = 0f
        val ball = RigidBody(CollisionShape.SPHERE, Vec3(0f, 5f, 0f), Vec3.ZERO, mass = 1f, restitution = 0.5f, radius = 0.5f)
        world.bodies.add(ball)
        var bounced = false
        for (step in 0 until 600) {
            world.step(1f / 60f)
            if (ball.position.y < -1e-4f) check("ball never below ground", false)
            if (bounced.not() && ball.velocity.y > 0.5f) bounced = true
        }
        check("ball bounces off ground", bounced)
        check("ball settles under restitution", ball.velocity.lengthSquared() < 4f)

        // sphere-sphere impulse separates them
        val world2 = PhysicsWorld(Vec3.ZERO)
        world2.groundY = -100f
        val a = RigidBody(CollisionShape.SPHERE, Vec3(-1f, 0f, 0f), Vec3(2f, 0f, 0f), mass = 1f, restitution = 1f, radius = 0.5f)
        val b2 = RigidBody(CollisionShape.SPHERE, Vec3(1f, 0f, 0f), Vec3(-2f, 0f, 0f), mass = 1f, restitution = 1f, radius = 0.5f)
        world2.bodies.add(a); world2.bodies.add(b2)
        repeat(120) { world2.step(1f / 60f) }
        check("spheres bounced apart", a.velocity.x < 0f && b2.velocity.x > 0f)
    }

    // ---------------------------------------------------------------- particles
    run {
        val rain = ParticleSystem.preset(ParticlePreset.RAIN)
        for (i in 0 until 120) rain.update(1f / 60f, Vec3.ZERO)
        check("rain spawned particles", rain.count > 10)
        check("rain respects max", rain.count <= rain.maxParticles)
        var falling = true
        for (i in 0 until rain.count) if (rain.velocities[i * 3 + 1] > 1f) falling = false
        check("rain falls downward", falling)

        val a = ParticleSystem.preset(ParticlePreset.FIRE)
        val b = ParticleSystem.preset(ParticlePreset.FIRE)
        repeat(60) { a.update(1f / 60f, Vec3.ZERO); b.update(1f / 60f, Vec3.ZERO) }
        var deterministic = a.count == b.count
        for (i in 0 until a.count * 3) if (a.positions[i] != b.positions[i]) deterministic = false
        check("particle sim deterministic", deterministic)
    }

    // ---------------------------------------------------------------- selection
    run {
        val scene = Scene("pick")
        val cube = Engine.addPrimitive(scene, "Cube")
        cube.transform.position = Vec3.ZERO
        val hit = Raycaster.pick(scene, Ray(Vec3(0f, 5f, 0f), Vec3(0f, -1f, 0f)))
        check("raycast hits cube", hit != null)
        near("hit distance from y=5 to top of 0.8 half-extent cube", hit!!.distance, 4.2f, 0.05f)
        val miss = Raycaster.pick(scene, Ray(Vec3(50f, 5f, 50f), Vec3(1f, 0f, 0f)))
        check("raycast misses into empty space", miss == null)
    }

    // ---------------------------------------------------------------- materials
    run {
        check("material presets seeded", Material.PRESETS.size >= 10)
        check("transparent material detected", Material(alpha = 0.5f).isTransparent())
        val m = Material(name = "Test")
        val clone = m.clone()
        check("material clone new id", clone.id != m.id && clone.name == m.name)
    }

    // ---------------------------------------------------------------- JSON + project format
    run {
        val json = JsonValue.parse("""{"a": [1, 2.5, true, null, "x"], "b": {"c": "hi"}}""").asObject()
        eq("json array size", json["a"]!!.asArray().items.size, 5)
        eq("json nested string", json["b"]!!.asObject()["c"]!!.asString(), "hi")

        val scene = Engine.newScene("roundtrip")
        val cube = Engine.addPrimitive(scene, "Cube")
        cube.name = "HeroCube"
        cube.transform.position = Vec3(1f, 2f, 3f)
        cube.transform.rotationDeg = Vec3(15f, 45f, 0f)
        val clip = AnimationClip("Main")
        AnimationPlayer.keyframe(scene, clip, cube.id, 0.0, listOf(AnimatedProperty.LOCATION, AnimatedProperty.ROTATION))
        cube.transform.position = Vec3(5f, 0f, -2f)
        AnimationPlayer.keyframe(scene, clip, cube.id, 60.0, listOf(AnimatedProperty.LOCATION))

        val bytes = ProjectFormat.saveToBytes(scene, listOf(clip), mapOf("tex0.png" to byteArrayOf(1, 2, 3, 4)))
        val loaded = ProjectFormat.loadFromBytes(bytes)
        eq("loaded object count", loaded.scene.objects.size, scene.objects.size)
        val loadedCube = loaded.scene.objects.first { it.name == "HeroCube" }
        near("loaded position x", loadedCube.transform.position.x, 5f, 1e-4f)
        near("loaded rotation y", loadedCube.transform.rotationDeg.y, 45f, 1e-4f)
        check("loaded mesh intact", loadedCube.mesh != null && loadedCube.mesh!!.vertexCount == 24 && loadedCube.mesh!!.faceCount == 6)
        eq("loaded clip count", loaded.clips.size, 1)
        eq("loaded clip keys", loaded.clips[0].curves.first { it.path.endsWith(".location") }.keys.size, 2)
        check("loaded materials preserved", loaded.scene.materials.isNotEmpty())
        check("camera + light defaults preserved",
            loaded.scene.objects.any { it.type == SceneNodeType.CAMERA } &&
            loaded.scene.objects.any { it.type == SceneNodeType.LIGHT })
    }

    // ---------------------------------------------------------------- IO formats
    run {
        // OBJ roundtrip
        val cube = Primitives.cube(2f)
        val objText = ObjIO.writeToString(cube, "block")
        check("obj has header", objText.contains("o block"))
        val objLoaded = ObjIO.read(ByteArrayInputStream(objText.toByteArray()))
        eq("obj roundtrip faces", objLoaded.faceCount, 6)
        near("obj roundtrip volume", abs(vol(objLoaded)), 8f, 1e-2f)

        // STL binary roundtrip
        val stlOut = ByteArrayOutputStream()
        StlIO.writeBinary(cube, stlOut)
        val stlBytes = stlOut.toByteArray()
        check("stl size = 84 + tris*50", stlBytes.size == 84 + 12 * 50)
        val stlLoaded = StlIO.readBinary(ByteArrayInputStream(stlBytes))
        near("stl roundtrip volume", abs(vol(stlLoaded)), 8f, 1e-2f)

        // PLY ascii roundtrip
        val plyOut = ByteArrayOutputStream()
        PlyIO.writeAscii(cube, plyOut)
        val plyLoaded = PlyIO.readAscii(ByteArrayInputStream(plyOut.toByteArray()))
        eq("ply roundtrip faces", plyLoaded.faceCount, 12)

        // GLB export structure
        val glbOut = ByteArrayOutputStream()
        GlbIO.write(listOf(cube to 0), listOf(Material(name = "Red", baseColor = Vec3(1f, 0f, 0f), metallic = 0.25f)), glbOut)
        val glb = glbOut.toByteArray()
        val magic = ((glb[0].toInt() and 0xFF)) or ((glb[1].toInt() and 0xFF) shl 8) or ((glb[2].toInt() and 0xFF) shl 16) or ((glb[3].toInt() and 0xFF) shl 24)
        eq("glb magic", magic.toLong() and 0xFFFFFFFFL, 0x46546C67L)
        eq("glb declared length", ((glb[8].toInt() and 0xFF) or ((glb[9].toInt() and 0xFF) shl 8) or ((glb[10].toInt() and 0xFF) shl 16) or ((glb[11].toInt() and 0xFF) shl 24)).toLong() and 0xFFFFFFFFL, glb.size.toLong())
        val jsonLen = (glb[12].toInt() and 0xFF) or ((glb[13].toInt() and 0xFF) shl 8) or ((glb[14].toInt() and 0xFF) shl 16) or ((glb[15].toInt() and 0xFF) shl 24)
        val json = String(glb, 20, jsonLen)
        check("glb json has asset", json.contains("\"version\": \"2.0\"") || json.contains("\"version\":\"2.0\""))
        check("glb json has material", json.contains("Red"))
    }

    // ---------------------------------------------------------------- camera + lights
    run {
        val cam = CameraData(focalLengthMm = 50f)
        near("50mm vertical fov", cam.fovDeg, 26.99f, 0.1f)
        val persp = cam.projectionMatrix(16f / 9f)
        check("persp projection invertible-ish", abs(persp.determinant()) > 1e-6f)
        val ortho = CameraData(projection = ProjectionMode.ORTHOGRAPHIC).projectionMatrix(1f)
        check("ortho determinantal", ortho.transformDirection(Vec3(1f, 0f, 0f)).length() > 0f)

        val sun = LightData.sun()
        eq("sun type", sun.type, LightType.DIRECTIONAL)
        check("sun casts shadows", sun.castShadows)
    }

    // ---------------------------------------------------------------- BVH spatial index
    run {
        // empty mesh: queries are safe no-ops
        val empty = Bvh.build(Mesh())
        check("bvh empty intersect is null", empty.intersect(Ray(Vec3(0f, 0f, -5f), Vec3.FORWARD)) == null)
        check("bvh empty box query empty", empty.queryFaces(BoundingBox(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f))).isEmpty())

        // deterministic single triangle: hit + miss
        val single = Mesh()
        val a = single.addVertex(Vec3(-1f, 0f, 0f)); single.addVertex(Vec3(1f, 0f, 0f)); single.addVertex(Vec3(0f, 1f, 0f))
        single.addFace(listOf(a, a + 1, a + 2))
        val bvhSingle = Bvh.build(single, leafSize = 1)
        val hit = bvhSingle.intersect(Ray(Vec3(0f, 0.25f, -2f), Vec3(0f, 0f, 1f)))
        check("bvh single triangle hit", hit != null && kotlin.math.abs(hit!!.t - 2f) < 1e-4f && hit.faceIndex == 0)
        check("bvh single triangle miss", bvhSingle.intersect(Ray(Vec3(0f, 0.25f, -2f), Vec3(0f, 0f, -1f))) == null)

        // large mesh: BVH results must match brute force on every ray
        val big = Primitives.create("Torus")
        big.computeNormals()
        val bvh = Bvh.build(big)
        val triCountBig = big.faces.sumOf { maxOf(0, it.size - 2) }
        check("bvh torus has many triangles", triCountBig > 256)
        check("bvh triangle count matches fan triangulation", bvh.triangleCount == triCountBig)

        fun bruteForceNearest(mesh: Mesh, ray: Ray): Float? {
            var bestT: Float? = null
            for (f in mesh.faces) {
                for (i in 1 until f.size - 1) {
                    val t = nexus.core.math.rayTriangle(ray, mesh.vertex(f[0]), mesh.vertex(f[i]), mesh.vertex(f[i + 1]))
                    if (t != null && (bestT == null || t < bestT!!)) bestT = t
                }
            }
            return bestT
        }

        val origins = listOf(
            Vec3(0f, 0f, -6f), Vec3(3f, 2f, -4f), Vec3(-3.5f, 1f, 2f),
            Vec3(0f, 6f, 0f), Vec3(6f, -1f, 3f), Vec3(1.5f, -4f, -2f)
        )
        val dirs = listOf(Vec3(0f, 0f, 1f), Vec3(0.3f, 0.1f, 1f).normalized(), Vec3(-0.5f, 0.2f, 1f).normalized(),
            Vec3(0f, -1f, 0f), Vec3(-0.7f, 0f, -0.7f).normalized())
        var raysChecked = 0
        var mismatches = 0
        for (o in origins) for (d in dirs) {
            val ray = Ray(o, d)
            val expected = bruteForceNearest(big, ray)
            val actual = bvh.intersect(ray)?.t
            raysChecked++
            if ((expected == null) != (actual == null)) { mismatches++; continue }
            if (expected != null && actual != null && kotlin.math.abs(expected - actual) > 1e-3f) mismatches++
        }
        check("bvh matches brute force on $raysChecked rays", mismatches == 0)

        // box query: result set must equal exactly the brute-force predicate
        val box = BoundingBox(Vec3(-0.8f, -0.8f, -0.8f), Vec3(0.8f, 0.8f, 0.8f))
        val expectedFaces = HashSet<Int>()
        for (fi in big.faces.indices) {
            val f = big.faces[fi]
            if (f.size < 3) continue
            val v0 = big.vertex(f[0])
            var overlaps = false
            for (i in 1 until f.size - 1) {
                val v1 = big.vertex(f[i]); val v2 = big.vertex(f[i + 1])
                val mn = Vec3(minOf(v0.x, v1.x, v2.x), minOf(v0.y, v1.y, v2.y), minOf(v0.z, v1.z, v2.z))
                val mx = Vec3(maxOf(v0.x, v1.x, v2.x), maxOf(v0.y, v1.y, v2.y), maxOf(v0.z, v1.z, v2.z))
                if (mn.x <= box.max.x && mx.x >= box.min.x && mn.y <= box.max.y && mx.y >= box.min.y && mn.z <= box.max.z && mx.z >= box.min.z) overlaps = true
            }
            if (overlaps) expectedFaces.add(fi)
        }
        val actualFaces = bvh.queryFaces(box).toSet()
        check("bvh box query finds overlapping faces", actualFaces == expectedFaces)
        check("bvh box query non-empty on torus core", expectedFaces.isNotEmpty())

        // sphere query: same equivalence in spherical form
        val center = Vec3(1.2f, 0.4f, -0.6f); val radius = 0.9f
        val r2 = radius * radius
        val expectedSphere = HashSet<Int>()
        for (fi in big.faces.indices) {
            val f = big.faces[fi]
            if (f.size < 3) continue
            val v0 = big.vertex(f[0])
            var overlaps = false
            for (i in 1 until f.size - 1) {
                val v1 = big.vertex(f[i]); val v2 = big.vertex(f[i + 1])
                val mn = Vec3(minOf(v0.x, v1.x, v2.x), minOf(v0.y, v1.y, v2.y), minOf(v0.z, v1.z, v2.z))
                val mx = Vec3(maxOf(v0.x, v1.x, v2.x), maxOf(v0.y, v1.y, v2.y), maxOf(v0.z, v1.z, v2.z))
                fun axis(c: Float, lo: Float, hi: Float): Float { val d = if (c < lo) lo - c else if (c > hi) c - hi else 0f; return d * d }
                val d2 = axis(center.x, mn.x, mx.x) + axis(center.y, mn.y, mx.y) + axis(center.z, mn.z, mx.z)
                if (d2 <= r2) overlaps = true
            }
            if (overlaps) expectedSphere.add(fi)
        }
        check("bvh sphere query matches brute force", bvh.queryFaces(center, radius).toSet() == expectedSphere)

        // Raycaster integration: scene pick returns the torus object
        val scene = Scene("bvh-test")
        val rockScene = SceneObject(name = "Torus", type = SceneNodeType.MESH, mesh = big)
        scene.addObject(rockScene)
        val pickResult = Raycaster.pick(scene, Ray(Vec3(0f, 0f, -6f), Vec3(0f, 0f, 1f)))
        check("raycaster picks torus via bvh path", pickResult != null && pickResult.objectId == rockScene.id)
        val all = Raycaster.pickAll(scene, Ray(Vec3(0f, 0f, -6f), Vec3(0f, 0f, 1f)))
        check("raycaster pickAll finds torus", all.isNotEmpty())

        // worldMatrix idIndex path agrees with default path
        val parent = SceneObject(name = "Parent", type = SceneNodeType.EMPTY)
        parent.transform.position = Vec3(2f, 0f, 0f)
        val child = SceneObject(name = "Child", type = SceneNodeType.EMPTY, parentId = parent.id)
        child.transform.position = Vec3(0f, 3f, 0f)
        scene.addObject(parent); scene.addObject(child)
        val indexed = scene.worldMatrix(child, HashMap(), mapOf(parent.id to parent, child.id to child))
        val direct = scene.worldMatrix(child)
        check("worldMatrix idIndex matches default", (indexed.transformPoint(Vec3.ZERO) - direct.transformPoint(Vec3.ZERO)).length() < 1e-4f)
    }

    // ---------------------------------------------------------------- assets
    run {
        check("asset library non-empty", AssetLibrary.ALL.isNotEmpty())
        val rock = AssetLibrary.byId("nat_rock")!!.factory()
        check("rock asset builds geometry", rock.vertexCount > 10)
        val chair = AssetLibrary.byId("furn_chair")!!.factory()
        check("chair asset builds geometry", chair.vertexCount > 30)
    }

    println("\n=================================================")
    println("PASSED: $passed   FAILED: $failed")
    if (failures.isNotEmpty()) {
        println("Failures:")
        failures.forEach { println(" - $it") }
        kotlin.system.exitProcess(1)
    }
    println("ALL CORE ENGINE TESTS PASSED")
}
