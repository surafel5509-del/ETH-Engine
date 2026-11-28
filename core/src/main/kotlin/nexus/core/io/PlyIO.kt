package nexus.core.io

import nexus.core.mesh.Mesh
import java.io.BufferedReader
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintWriter

/** PLY (ASCII) export. Import supports the ASCII layout this writer produces plus standard triangle PLYs. */
object PlyIO {

    fun writeAscii(mesh: Mesh, out: OutputStream) {
        val tris = mesh.triangulatedIndices()
        val writer = PrintWriter(out.bufferedWriter(Charsets.UTF_8))
        writer.println("ply")
        writer.println("format ascii 1.0")
        writer.println("comment Exported by NEXUS 3D Studio")
        writer.println("element vertex ${mesh.vertexCount}")
        writer.println("property float x"); writer.println("property float y"); writer.println("property float z")
        writer.println("property float nx"); writer.println("property float ny"); writer.println("property float nz")
        writer.println("element face ${tris.size / 3}")
        writer.println("property list uchar int vertex_indices")
        writer.println("end_header")
        for (i in 0 until mesh.vertexCount) {
            writer.println("%.6f %.6f %.6f %.6f %.6f %.6f".format(
                mesh.positions[i * 3], mesh.positions[i * 3 + 1], mesh.positions[i * 3 + 2],
                if (mesh.normals.size > i * 3 + 2) mesh.normals[i * 3] else 0f,
                if (mesh.normals.size > i * 3 + 2) mesh.normals[i * 3 + 1] else 1f,
                if (mesh.normals.size > i * 3 + 2) mesh.normals[i * 3 + 2] else 0f
            ))
        }
        for (t in 0 until tris.size / 3) {
            writer.println("3 ${tris[t * 3]} ${tris[t * 3 + 1]} ${tris[t * 3 + 2]}")
        }
        writer.flush()
    }

    fun readAscii(input: InputStream): Mesh {
        BufferedReader(input.bufferedReader(Charsets.UTF_8)).use { reader ->
            var line = reader.readLine()
            require(line?.trim() == "ply") { "Not a PLY file" }
            var vertexCount = 0; var faceCount = 0
            while (true) {
                line = reader.readLine() ?: break
                val t = line.trim()
                if (t == "end_header") break
                if (t.startsWith("element vertex")) vertexCount = t.split(Regex("\\s+")).last().toInt()
                if (t.startsWith("element face")) faceCount = t.split(Regex("\\s+")).last().toInt()
            }
            val mesh = Mesh()
            repeat(vertexCount) {
                val p = reader.readLine().trim().split(Regex("\\s+"))
                mesh.addVertex(nexus.core.math.Vec3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat()))
            }
            repeat(faceCount) {
                val p = reader.readLine().trim().split(Regex("\\s+")).map { it.toInt() }
                val n = p[0]
                mesh.addFace(p.subList(1, 1 + n))
            }
            mesh.computeNormals()
            return mesh
        }
    }
}
