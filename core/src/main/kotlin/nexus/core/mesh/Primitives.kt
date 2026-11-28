package nexus.core.mesh

import nexus.core.math.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Procedural primitive factories. Every primitive is real, editable mesh geometry. */
object Primitives {

    val ALL = listOf(
        "Cube", "UV Sphere", "Icosphere", "Cylinder", "Cone", "Torus",
        "Plane", "Circle", "Capsule", "Pyramid", "Monkey"
    )

    fun create(name: String): Mesh = when (name) {
        "Cube" -> cube(); "UV Sphere" -> uvSphere(16, 12); "Icosphere" -> icoSphere(2)
        "Cylinder" -> cylinder(1f, 2f, 24, true); "Cone" -> cone(1f, 2f, 24); "Torus" -> torus(1f, 0.35f, 24, 12)
        "Plane" -> plane(2f, 2f, 1, 1); "Circle" -> circle(1f, 24); "Capsule" -> capsule(0.5f, 2f, 16, 8)
        "Pyramid" -> pyramid(1.6f, 1.8f, 4); "Monkey" -> monkey(); else -> cube()
    }

    fun cube(size: Float = 1.6f): Mesh {
        val s = size / 2f
        val m = Mesh()
        // 6 faces x 4 verts for flat shading + 0..1 UVs per face
        val faceDefs = listOf(
            Pair(Vec3(0f, 0f, 1f), arrayOf(Vec3(-s, -s, s), Vec3(s, -s, s), Vec3(s, s, s), Vec3(-s, s, s))),
            Pair(Vec3(0f, 0f, -1f), arrayOf(Vec3(s, -s, -s), Vec3(-s, -s, -s), Vec3(-s, s, -s), Vec3(s, s, -s))),
            Pair(Vec3(1f, 0f, 0f), arrayOf(Vec3(s, -s, s), Vec3(s, -s, -s), Vec3(s, s, -s), Vec3(s, s, s))),
            Pair(Vec3(-1f, 0f, 0f), arrayOf(Vec3(-s, -s, -s), Vec3(-s, -s, s), Vec3(-s, s, s), Vec3(-s, s, -s))),
            Pair(Vec3(0f, 1f, 0f), arrayOf(Vec3(-s, s, s), Vec3(s, s, s), Vec3(s, s, -s), Vec3(-s, s, -s))),
            Pair(Vec3(0f, -1f, 0f), arrayOf(Vec3(-s, -s, -s), Vec3(s, -s, -s), Vec3(s, -s, s), Vec3(-s, -s, s)))
        )
        val uv = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        for ((_, corners) in faceDefs) {
            val base = m.vertexCount
            for (corner in corners) m.addVertex(corner)
            val u0 = m.vertexCount - 4
            val uvArr = ArrayList<Float>()
            if (m.uvs == null) m.uvs = ArrayList(List(base * 2) { 0f })
            m.uvs!!.addAll(uv.toList())
            m.addFace(listOf(u0, u0 + 1, u0 + 2, u0 + 3))
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun plane(width: Float = 2f, height: Float = 2f, segX: Int = 1, segY: Int = 1): Mesh {
        val m = Mesh()
        for (j in 0..segY) for (i in 0..segX) {
            val u = i.toFloat() / segX; val v = j.toFloat() / segY
            m.addVertex(Vec3((u - 0.5f) * width, 0f, (v - 0.5f) * height), Mesh.Vec2Like(u, v))
        }
        val row = segX + 1
        for (j in 0 until segY) for (i in 0 until segX) {
            val a = j * row + i; val b = a + 1; val c = a + row; val d = c + 1
            m.addFace(listOf(a, c, d, b))
        }
        m.computeNormals()
        return m
    }

    fun circle(radius: Float = 1f, segments: Int = 24): Mesh {
        val m = Mesh()
        m.addVertex(Vec3(0f, 0f, 0f), Mesh.Vec2Like(0.5f, 0.5f))
        for (i in 0 until segments) {
            val a = 2.0 * PI * i / segments
            m.addVertex(Vec3((radius * cos(a)).toFloat(), 0f, (radius * sin(a)).toFloat()), Mesh.Vec2Like(0.5f + 0.5f * cos(a).toFloat(), 0.5f + 0.5f * sin(a).toFloat()))
        }
        for (i in 0 until segments) {
            val a = 1 + i; val b = 1 + (i + 1) % segments
            m.addFace(listOf(0, b, a))
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun pyramid(base: Float = 1.6f, height: Float = 1.8f, sides: Int = 4): Mesh {
        val m = Mesh()
        val r = base / kotlin.math.sqrt(2.0).toFloat() / 1.1f
        for (i in 0 until sides) {
            val a = 2.0 * PI * i / sides + PI / sides
            m.addVertex(Vec3((r * cos(a)).toFloat(), 0f, (r * sin(a)).toFloat()), Mesh.Vec2Like(i.toFloat() / sides, 0f))
        }
        val apex = m.addVertex(Vec3(0f, height, 0f), Mesh.Vec2Like(0.5f, 1f))
        // base (reversed winding to face downward)
        m.addFace((0 until sides).toList())   // base faces -Y
        for (i in 0 until sides) {
            m.addFace(listOf(i, apex, (i + 1) % sides))
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun uvSphere(segments: Int = 16, rings: Int = 12, radius: Float = 1f): Mesh {
        val m = Mesh()
        m.addVertex(Vec3(0f, radius, 0f), Mesh.Vec2Like(0f, 1f)) // 0 top pole
        for (r in 1 until rings) {
            val v = r.toFloat() / rings
            val phi = PI * v
            val y = (radius * cos(phi)).toFloat()
            val rr = radius * sin(phi).toFloat()
            for (s in 0 until segments) {
                val u = s.toFloat() / segments
                val theta = 2.0 * PI * u
                m.addVertex(Vec3((rr * cos(theta)).toFloat(), y, (rr * sin(theta)).toFloat()), Mesh.Vec2Like(u, 1f - v))
            }
        }
        val bottomPole = m.addVertex(Vec3(0f, -radius, 0f), Mesh.Vec2Like(0f, 0f))

        fun ringStart(r: Int) = 1 + (r - 1) * segments
        // top fan (outward-facing winding)
        for (s in 0 until segments) {
            m.addFace(listOf(0, ringStart(1) + (s + 1) % segments, ringStart(1) + s))
        }
        // middle bands
        for (r in 1 until rings - 1) {
            val a0 = ringStart(r); val b0 = ringStart(r + 1)
            for (s in 0 until segments) {
                val s2 = (s + 1) % segments
                m.addFace(listOf(a0 + s, a0 + s2, b0 + s2, b0 + s))
            }
        }
        // bottom fan
        val last = ringStart(rings - 1)
        for (s in 0 until segments) {
            m.addFace(listOf(bottomPole, last + s, last + (s + 1) % segments))
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun icoSphere(subdivisions: Int = 2, radius: Float = 1f): Mesh {
        val t = (1.0 + kotlin.math.sqrt(5.0)) / 2.0
        val raw = listOf(
            Vec3(-1f, t.toFloat(), 0f), Vec3(1f, t.toFloat(), 0f), Vec3(-1f, -t.toFloat(), 0f), Vec3(1f, -t.toFloat(), 0f),
            Vec3(0f, -1f, t.toFloat()), Vec3(0f, 1f, t.toFloat()), Vec3(0f, -1f, -t.toFloat()), Vec3(0f, 1f, -t.toFloat()),
            Vec3(t.toFloat(), 0f, -1f), Vec3(t.toFloat(), 0f, 1f), Vec3(-t.toFloat(), 0f, -1f), Vec3(-t.toFloat(), 0f, 1f)
        ).map { it.normalized() * radius }
        var verts = ArrayList(raw)
        var faces = arrayListOf(
            arrayListOf(0, 11, 5), arrayListOf(0, 5, 1), arrayListOf(0, 1, 7), arrayListOf(0, 7, 10), arrayListOf(0, 10, 11),
            arrayListOf(1, 5, 9), arrayListOf(5, 11, 4), arrayListOf(11, 10, 2), arrayListOf(10, 7, 6), arrayListOf(7, 1, 8),
            arrayListOf(3, 9, 4), arrayListOf(3, 4, 2), arrayListOf(3, 2, 6), arrayListOf(3, 6, 8), arrayListOf(3, 8, 9),
            arrayListOf(4, 9, 5), arrayListOf(2, 4, 11), arrayListOf(6, 2, 10), arrayListOf(8, 6, 7), arrayListOf(9, 8, 1)
        )
        repeat(subdivisions.coerceIn(0, 4)) {
            val midpointCache = HashMap<Long, Int>()
            fun midpoint(a: Int, b: Int): Int {
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                return midpointCache.getOrPut(key) {
                    val mid = (verts[a] + verts[b]) * 0.5f
                    verts.add(mid.normalized() * radius)
                    verts.size - 1
                }
            }
            val newFaces = ArrayList<ArrayList<Int>>(faces.size * 4)
            for (f in faces) {
                val a = f[0]; val b = f[1]; val c = f[2]
                val ab = midpoint(a, b); val bc = midpoint(b, c); val ca = midpoint(c, a)
                newFaces.add(arrayListOf(a, ab, ca))
                newFaces.add(arrayListOf(b, bc, ab))
                newFaces.add(arrayListOf(c, ca, bc))
                newFaces.add(arrayListOf(ab, bc, ca))
            }
            faces = newFaces
        }
        val m = Mesh()
        for (v in verts) m.addVertex(v)
        for (f in faces) m.addFace(f)
        m.computeNormals()
        return m
    }

    fun cylinder(radius: Float = 1f, height: Float = 2f, segments: Int = 24, capped: Boolean = true): Mesh {
        val m = Mesh()
        val h = height / 2f
        for (i in 0 until segments) {
            val a = 2.0 * PI * i / segments
            m.addVertex(Vec3((radius * cos(a)).toFloat(), -h, (radius * sin(a)).toFloat()), Mesh.Vec2Like(i.toFloat() / segments, 0f))
        }
        for (i in 0 until segments) {
            val a = 2.0 * PI * i / segments
            m.addVertex(Vec3((radius * cos(a)).toFloat(), h, (radius * sin(a)).toFloat()), Mesh.Vec2Like(i.toFloat() / segments, 1f))
        }
        for (i in 0 until segments) {
            val s2 = (i + 1) % segments
            // top_i, top_s2, bot_s2, bot_i  (outward)
            m.addFace(listOf(segments + i, segments + s2, s2, i))
        }
        if (capped) {
            m.addFace((0 until segments).toList())                         // bottom n-gon faces -Y
            m.addFace((segments until segments * 2).reversed().toList())    // top n-gon faces +Y
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun cone(radius: Float = 1f, height: Float = 2f, segments: Int = 24): Mesh {
        val m = Mesh()
        val h = height / 2f
        for (i in 0 until segments) {
            val a = 2.0 * PI * i / segments
            m.addVertex(Vec3((radius * cos(a)).toFloat(), -h, (radius * sin(a)).toFloat()), Mesh.Vec2Like(i.toFloat() / segments, 0f))
        }
        val apex = m.addVertex(Vec3(0f, h, 0f), Mesh.Vec2Like(0.5f, 1f))
        m.addFace((0 until segments).toList())   // base faces -Y
        for (i in 0 until segments) {
            m.addFace(listOf(i, apex, (i + 1) % segments))
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun torus(majorRadius: Float = 1f, minorRadius: Float = 0.35f, majorSegments: Int = 24, minorSegments: Int = 12): Mesh {
        val m = Mesh()
        for (i in 0 until majorSegments) {
            val u = 2.0 * PI * i / majorSegments
            val cu = cos(u).toFloat(); val su = sin(u).toFloat()
            for (j in 0 until minorSegments) {
                val v = 2.0 * PI * j / minorSegments
                val cv = cos(v).toFloat(); val sv = sin(v).toFloat()
                val r = majorRadius + minorRadius * cv
                m.addVertex(Vec3(r * cu, minorRadius * sv, r * su), Mesh.Vec2Like(i.toFloat() / majorSegments, j.toFloat() / minorSegments))
            }
        }
        for (i in 0 until majorSegments) {
            val i2 = (i + 1) % majorSegments
            for (j in 0 until minorSegments) {
                val j2 = (j + 1) % minorSegments
                val a = i * minorSegments + j; val b = i2 * minorSegments + j
                val c = i2 * minorSegments + j2; val d = i * minorSegments + j2
                m.addFace(listOf(a, b, c, d))
            }
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    fun capsule(radius: Float = 0.5f, height: Float = 2f, segments: Int = 16, capRings: Int = 6): Mesh {
        val m = Mesh()
        val halfCyl = (height / 2f - radius).coerceAtLeast(0.1f)
        // top pole
        m.addVertex(Vec3(0f, halfCyl + radius, 0f))
        for (r in 1..capRings) {
            val phi = (PI / 2.0) * (1.0 - r.toFloat() / capRings) // PI/2 .. 0
            val y = halfCyl + radius * sin(phi).toFloat()
            val rr = radius * cos(phi).toFloat()
            for (s in 0 until segments) {
                val theta = 2.0 * PI * s / segments
                m.addVertex(Vec3(rr * cos(theta).toFloat(), y, rr * sin(theta).toFloat()))
            }
        }
        // middle ring (bottom of top cap == top of cylinder if halfCyl>0) handled by next loop
        for (s in 0 until segments) { // top cylinder rim ring is last cap ring; bottom rim separate
            val theta = 2.0 * PI * s / segments
            m.addVertex(Vec3(radius * cos(theta).toFloat(), -halfCyl, radius * sin(theta).toFloat()))
        }
        // bottom cap rings
        for (r in capRings - 1 downTo 0) {
            val phi = (PI / 2.0) * (1.0 - r.toFloat() / capRings)
            val y = -halfCyl - radius * sin(phi).toFloat()
            val rr = radius * cos(phi).toFloat()
            if (r == 0) {
                m.addVertex(Vec3(0f, -halfCyl - radius, 0f))
            } else {
                for (s in 0 until segments) {
                    val theta = 2.0 * PI * s / segments
                    m.addVertex(Vec3(rr * cos(theta).toFloat(), y, rr * sin(theta).toFloat()))
                }
            }
        }

        fun ringStart(r: Int) = 1 + (r - 1) * segments           // top rings r=1..capRings
        val bottomCylStart = 1 + capRings * segments
        val bottomCapStart = bottomCylStart + segments

        // top pole fan
        for (s in 0 until segments) {
            m.addFace(listOf(0, ringStart(1) + (s + 1) % segments, ringStart(1) + s))
        }
        // top cap bands + join to cylinder bottom rim
        for (r in 1 until capRings) {
            // rings r and r+1 are both cap rings when r+1 <= capRings
        }
        // connect cap rings sequentially
        for (r in 1 until capRings) {
            val a0 = ringStart(r); val b0 = ringStart(r + 1)
            for (s in 0 until segments) {
                val s2 = (s + 1) % segments
                m.addFace(listOf(a0 + s, a0 + s2, b0 + s2, b0 + s))
            }
        }
        // cylinder side: last cap ring -> bottom cylinder rim
        val a0 = ringStart(capRings)
        for (s in 0 until segments) {
            val s2 = (s + 1) % segments
            m.addFace(listOf(a0 + s, a0 + s2, bottomCylStart + s2, bottomCylStart + s))
        }
        // bottom cap bands (rings added in reverse order: first added ring is r = capRings-1 closest to cylinder)
        var ringIndex = 0
        var prevStart = bottomCylStart // treat cylinder rim as the "previous" ring for the first bottom band
        for (r in capRings - 1 downTo 1) {
            val curStart = bottomCapStart + ringIndex * segments
            for (s in 0 until segments) {
                val s2 = (s + 1) % segments
                m.addFace(listOf(prevStart + s, prevStart + s2, curStart + s2, curStart + s))
            }
            prevStart = curStart
            ringIndex++
        }
        // bottom pole fan: bottom pole is the last vertex added
        val bottomPole = m.vertexCount - 1
        for (s in 0 until segments) {
            val curStart = bottomCapStart + (capRings - 2) * segments
            m.addFace(listOf(bottomPole, curStart + s, curStart + (s + 1) % segments))
        }
        m.ensureOutward()
        m.computeNormals()
        return m
    }

    /** Stylized low-poly monkey head built from real joined primitives (cranium, muzzle, ears, brow). */
    fun monkey(): Mesh {
        val parts = mutableListOf<Mesh>()
        parts.add(sphereScaled(Vec3(1.0f, 1.05f, 0.95f), Vec3(0f, 0f, 0f), 18, 14))
        parts.add(boxAt(Vec3(0.66f, 0.46f, 0.52f), Vec3(0f, -0.28f, 0.72f)))          // muzzle
        parts.add(boxAt(Vec3(0.92f, 0.22f, 0.30f), Vec3(0f, 0.26f, 0.78f)))           // brow ridge
        parts.add(sphereScaled(Vec3(0.34f, 0.40f, 0.22f), Vec3(-0.98f, 0.32f, -0.08f), 10, 8))  // left ear
        parts.add(sphereScaled(Vec3(0.34f, 0.40f, 0.22f), Vec3(0.98f, 0.32f, -0.08f), 10, 8))   // right ear
        parts.add(sphereScaled(Vec3(0.30f, 0.26f, 0.24f), Vec3(0f, -0.16f, 1.08f), 10, 8))      // snout tip
        var acc = parts[0]
        for (i in 1 until parts.size) acc = MeshOps.join(acc, parts[i])
        acc.ensureOutward()
        acc.computeNormals()
        return acc
    }

    private fun sphereScaled(scale: Vec3, offset: Vec3, segments: Int, rings: Int): Mesh {
        val s = uvSphere(segments, rings, 1f)
        for (i in 0 until s.vertexCount) {
            var p = s.vertex(i)
            p = Vec3(p.x * scale.x + offset.x, p.y * scale.y + offset.y, p.z * scale.z + offset.z)
            s.setVertex(i, p)
        }
        s.computeNormals()
        return s
    }

    private fun boxAt(size: Vec3, offset: Vec3): Mesh {
        val s = cube(1f)
        for (i in 0 until s.vertexCount) {
            val p = s.vertex(i)
            s.setVertex(i, Vec3(p.x * size.x + offset.x, p.y * size.y + offset.y, p.z * size.z + offset.z))
        }
        s.computeNormals()
        return s
    }
}
