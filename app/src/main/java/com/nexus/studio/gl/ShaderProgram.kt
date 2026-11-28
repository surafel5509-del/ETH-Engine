package com.nexus.studio.gl

import android.opengl.GLES30
import android.util.Log

/** Thin OpenGL ES 3.0 shader program wrapper with full error reporting. */
class ShaderProgram(vertexSource: String, fragmentSource: String) {
    val program: Int = GLES30.glCreateProgram()

    init {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] == GLES30.GL_TRUE) {
            "Shader link failed: ${GLES30.glGetProgramInfoLog(program)}"
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES30.GL_TRUE) {
            "Shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}\n--- source ---\n$source"
        }
        return shader
    }

    fun use() = GLES30.glUseProgram(program)
    fun attrib(name: String) = GLES30.glGetAttribLocation(program, name)
    fun uniform(name: String) = GLES30.glGetUniformLocation(program, name)

    fun setMat4(name: String, value: FloatArray) = GLES30.glUniformMatrix4fv(uniform(name), 1, false, value, 0)
    fun setVec2(name: String, x: Float, y: Float) = GLES30.glUniform2f(uniform(name), x, y)
    fun setVec3(name: String, x: Float, y: Float, z: Float) = GLES30.glUniform3f(uniform(name), x, y, z)
    fun setVec4(name: String, x: Float, y: Float, z: Float, w: Float) = GLES30.glUniform4f(uniform(name), x, y, z, w)
    fun setFloat(name: String, v: Float) = GLES30.glUniform1f(uniform(name), v)
    fun setInt(name: String, v: Int) = GLES30.glUniform1i(uniform(name), v)
    fun setBool(name: String, v: Boolean) = GLES30.glUniform1i(uniform(name), if (v) 1 else 0)

    fun delete() = GLES30.glDeleteProgram(program)
}
