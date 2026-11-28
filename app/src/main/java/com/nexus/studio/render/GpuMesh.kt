package com.nexus.studio.render

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

/** GPU-resident mesh. Rebuilt only when `geometryVersion` changes (transforms never rebuild buffers). */
class GpuMesh {
    var vao = 0; private set
    var triEbo = 0; private set
    var wireEbo = 0; private set
    var triIndexCount = 0; private set
    var wireIndexCount = 0; private set
    var vertexCount = 0; private set
    var geometryVersion = -1; private set

    fun build(positions: FloatArray, normals: FloatArray, uvs: FloatArray?, triIndices: IntArray, wireIndices: IntArray, geometryVersion: Int) {
        delete()

        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        vao = vaoIds[0]
        GLES30.glBindVertexArray(vao)

        fun uploadFloatVbo(target: Int, data: FloatArray, attrib: Int, size: Int): Int {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            GLES30.glBindBuffer(target, ids[0])
            val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buf.put(data); buf.flip()
            GLES30.glBufferData(target, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(attrib)
            GLES30.glVertexAttribPointer(attrib, size, GLES30.GL_FLOAT, false, 0, 0)
            return ids[0]
        }

        uploadFloatVbo(GLES30.GL_ARRAY_BUFFER, positions, 0, 3)
        uploadFloatVbo(GLES30.GL_ARRAY_BUFFER, normals, 1, 3)
        if (uvs != null && uvs.size == positions.size / 3 * 2) {
            uploadFloatVbo(GLES30.GL_ARRAY_BUFFER, uvs, 2, 2)
        } else {
            val zero = FloatArray(positions.size / 3 * 2)
            uploadFloatVbo(GLES30.GL_ARRAY_BUFFER, zero, 2, 2)
        }

        fun uploadEbo(data: IntArray): Int {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[0])
            val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
            buf.put(data); buf.flip()
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            return ids[0]
        }

        triEbo = uploadEbo(triIndices)
        wireEbo = uploadEbo(wireIndices)
        triIndexCount = triIndices.size
        wireIndexCount = wireIndices.size
        vertexCount = positions.size / 3
        this.geometryVersion = geometryVersion
        GLES30.glBindVertexArray(0)
    }

    fun drawTriangles() {
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, triEbo)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, triIndexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun drawWireframe() {
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, wireEbo)
        GLES30.glDrawElements(GLES30.GL_LINES, wireIndexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun drawDepthOnly() {
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, triEbo)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, triIndexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun delete() {
        if (vao != 0) {
            val vaos = intArrayOf(vao)
            GLES30.glDeleteVertexArrays(1, vaos, 0)
            vao = 0
        }
        if (triEbo != 0) { GLES30.glDeleteBuffers(1, intArrayOf(triEbo), 0); triEbo = 0 }
        if (wireEbo != 0) { GLES30.glDeleteBuffers(1, intArrayOf(wireEbo), 0); wireEbo = 0 }
    }
}
