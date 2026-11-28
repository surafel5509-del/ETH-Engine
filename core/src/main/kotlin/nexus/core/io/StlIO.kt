package nexus.core.io

import nexus.core.mesh.Mesh
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/** STL export (binary) + binary STL re-import. STL has no polygons/UVs/normals — triangles only. */
object StlIO {

    fun writeBinary(mesh: Mesh, out: OutputStream, name: String = "mesh") {
        val tris = mesh.triangulatedIndices()
        val buffer = ByteBuffer.allocate(84 + (tris.size / 3) * 50).order(ByteOrder.LITTLE_ENDIAN)
        val header = ByteArray(80)
        val nameBytes = "NEXUS 3D Studio - $name".toByteArray(java.nio.charset.StandardCharsets.US_ASCII)
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 80))
        buffer.put(header)
        buffer.putInt(tris.size / 3)
        for (t in 0 until tris.size / 3) {
            val a = mesh.vertex(tris[t * 3]); val b = mesh.vertex(tris[t * 3 + 1]); val c = mesh.vertex(tris[t * 3 + 2])
            val n = (b - a).cross(c - a).normalized()
            buffer.putFloat(n.x); buffer.putFloat(n.y); buffer.putFloat(n.z)
            buffer.putFloat(a.x); buffer.putFloat(a.y); buffer.putFloat(a.z)
            buffer.putFloat(b.x); buffer.putFloat(b.y); buffer.putFloat(b.z)
            buffer.putFloat(c.x); buffer.putFloat(c.y); buffer.putFloat(c.z)
            buffer.putShort(0)
        }
        BufferedOutputStream(out).use { it.write(buffer.array()) }
    }

    fun readBinary(input: InputStream): Mesh {
        val bytes = input.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(80)
        val count = buffer.int
        val mesh = Mesh()
        for (t in 0 until count) {
            buffer.position(buffer.position() + 12) // normal
            val base = mesh.vertexCount
            for (v in 0 until 3) {
                mesh.addVertex(nexus.core.math.Vec3(buffer.float, buffer.float, buffer.float))
            }
            mesh.addFace(listOf(base, base + 1, base + 2))
            buffer.position(buffer.position() + 2)
        }
        mesh.computeNormals()
        return mesh
    }
}
