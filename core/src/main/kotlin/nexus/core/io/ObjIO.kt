package nexus.core.io

import nexus.core.mesh.Mesh
import java.io.BufferedReader
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintWriter

/** Wavefront OBJ reader/writer (v, vn, vt, f with polygon support, groups as separate objects not split). */
object ObjIO {

    fun write(mesh: Mesh, out: OutputStream, name: String = "mesh") {
        val writer = PrintWriter(out.bufferedWriter(Charsets.UTF_8))
        writer.println("# Exported by NEXUS 3D Studio")
        writer.println("o $name")
        for (i in 0 until mesh.vertexCount) {
            writer.println("v %.6f %.6f %.6f".format(mesh.positions[i * 3], mesh.positions[i * 3 + 1], mesh.positions[i * 3 + 2]))
        }
        mesh.uvs?.let { uvs ->
            for (i in 0 until mesh.vertexCount) {
                writer.println("vt %.6f %.6f".format(uvs[i * 2], uvs[i * 2 + 1]))
            }
        }
        if (mesh.normals.size == mesh.vertexCount * 3) {
            for (i in 0 until mesh.vertexCount) {
                writer.println("vn %.6f %.6f %.6f".format(mesh.normals[i * 3], mesh.normals[i * 3 + 1], mesh.normals[i * 3 + 2]))
            }
        }
        val hasUv = mesh.uvs != null
        for (f in mesh.faces) {
            writer.print("f")
            for (v in f) {
                val vi = v + 1
                when {
                    hasUv -> writer.print(" $vi/$vi/$vi")
                    else -> writer.print(" $vi//$vi")
                }
            }
            writer.println()
        }
        writer.flush()
    }

    fun writeToString(mesh: Mesh, name: String = "mesh"): String {
        val bos = java.io.ByteArrayOutputStream()
        write(mesh, bos, name)
        return bos.toString(Charsets.UTF_8)
    }

    /** Parse OBJ text into a mesh. Handles v/vt/vn/f (polygons). Ignores materials/groups with a warning count. */
    fun read(input: InputStream): Mesh {
        val positions = mutableListOf<Float>()
        val uvs = mutableListOf<Float>()
        val normals = mutableListOf<Float>()
        data class FaceCorner(val v: Int, val vt: Int, val vn: Int)
        val faces = mutableListOf<List<FaceCorner>>()
        BufferedReader(input.bufferedReader(Charsets.UTF_8)).use { reader ->
            for (raw in reader.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split(Regex("\\s+"))
                when (parts[0]) {
                    "v" -> { positions.add(parts[1].toFloat()); positions.add(parts[2].toFloat()); positions.add(parts[3].toFloat()) }
                    "vt" -> { uvs.add(parts[1].toFloat()); uvs.add(parts.getOrElse(2) { "0" }.toFloat()) }
                    "vn" -> { normals.add(parts[1].toFloat()); normals.add(parts[2].toFloat()); normals.add(parts[3].toFloat()) }
                    "f" -> {
                        val corners = parts.drop(1).map { token ->
                            val comps = token.split("/")
                            val vi = comps[0].toInt().let { if (it < 0) positions.size / 3 + it else it - 1 }
                            val vti = comps.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 0) uvs.size / 2 + it else it - 1 } ?: -1
                            val vni = comps.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 0) normals.size / 3 + it else it - 1 } ?: -1
                            FaceCorner(vi, vti, vni)
                        }
                        faces.add(corners)
                    }
                }
            }
        }
        // build mesh with fan triangulation avoided: keep polygons; remap corner indices to unique mesh verts
        val mesh = Mesh()
        if (uvs.isNotEmpty() && faces.any { c -> c.any { it.vt >= 0 } }) {
            // emit one mesh vert per corner so vt indices stay consistent
            val map = HashMap<Long, Int>()
            fun cornerKey(v: Int, vt: Int, vn: Int): Long =
                ((v.toLong() and 0xFFFFFF) shl 40) or ((maxOf(vt, 0).toLong() and 0xFFFFFF) shl 20) or (maxOf(vn, 0).toLong() and 0xFFFFF)
            for (f in faces) {
                val idxs = f.map { c ->
                    val key = cornerKey(c.v, c.vt, c.vn)
                    map.getOrPut(key) {
                        mesh.addVertex(
                            nexus.core.math.Vec3(positions[c.v * 3], positions[c.v * 3 + 1], positions[c.v * 3 + 2]),
                            if (c.vt >= 0 && c.vt * 2 + 1 < uvs.size) Mesh.Vec2Like(uvs[c.vt * 2], uvs[c.vt * 2 + 1]) else Mesh.Vec2Like(0f, 0f)
                        )
                    }
                }
                if (idxs.size >= 3) mesh.addFace(idxs)
            }
        } else {
            mesh.positions.addAll(positions)
            for (f in faces) {
                val idxs = f.map { it.v }
                if (idxs.size >= 3) mesh.addFace(idxs)
            }
        }
        mesh.computeNormals()
        return mesh
    }
}
