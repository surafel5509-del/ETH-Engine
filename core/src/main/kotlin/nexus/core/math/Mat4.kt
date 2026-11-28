package nexus.core.math

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Column-major 4x4 matrix (matches OpenGL ES memory layout).
 * elements[col * 4 + row].
 */
class Mat4(val elements: FloatArray = FloatArray(16) { if (it % 5 == 0) 1f else 0f }) {

    constructor(copyOf: Mat4) : this(copyOf.elements.copyOf())

    operator fun get(c: Int, r: Int) = elements[c * 4 + r]
    operator fun set(c: Int, r: Int, v: Float) { elements[c * 4 + r] = v }

    operator fun times(o: Mat4): Mat4 {
        val r = FloatArray(16)
        for (c in 0 until 4) for (row in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += this[k, row] * o[c, k]
            r[c * 4 + row] = s
        }
        return Mat4(r)
    }

    fun transformPoint(v: Vec3): Vec3 {
        val x = v.x; val y = v.y; val z = v.z
        val rx = elements[0] * x + elements[4] * y + elements[8] * z + elements[12]
        val ry = elements[1] * x + elements[5] * y + elements[9] * z + elements[13]
        val rz = elements[2] * x + elements[6] * y + elements[10] * z + elements[14]
        val rw = elements[3] * x + elements[7] * y + elements[11] * z + elements[15]
        return if (kotlin.math.abs(rw) > 1e-8f) Vec3(rx / rw, ry / rw, rz / rw) else Vec3(rx, ry, rz)
    }

    fun transformDirection(v: Vec3): Vec3 {
        val x = v.x; val y = v.y; val z = v.z
        return Vec3(
            elements[0] * x + elements[4] * y + elements[8] * z,
            elements[1] * x + elements[5] * y + elements[9] * z,
            elements[2] * x + elements[6] * y + elements[10] * z
        )
    }

    fun transpose(): Mat4 {
        val r = FloatArray(16)
        for (c in 0 until 4) for (row in 0 until 4) r[c * 4 + row] = elements[row * 4 + c]
        return Mat4(r)
    }

    fun determinant(): Float {
        val m = elements
        val a00 = m[0]; val a01 = m[4]; val a02 = m[8];  val a03 = m[12]
        val a10 = m[1]; val a11 = m[5]; val a12 = m[9];  val a13 = m[13]
        val a20 = m[2]; val a21 = m[6]; val a22 = m[10]; val a23 = m[14]
        val a30 = m[3]; val a31 = m[7]; val a32 = m[11]; val a33 = m[15]
        val b00 = a00 * a11 - a01 * a10
        val b01 = a00 * a12 - a02 * a10
        val b02 = a00 * a13 - a03 * a10
        val b03 = a01 * a12 - a02 * a11
        val b04 = a01 * a13 - a03 * a11
        val b05 = a02 * a13 - a03 * a12
        val b06 = a20 * a31 - a21 * a30
        val b07 = a20 * a32 - a22 * a30
        val b08 = a20 * a33 - a23 * a30
        val b09 = a21 * a32 - a22 * a31
        val b10 = a21 * a33 - a23 * a31
        val b11 = a22 * a33 - a23 * a32
        return b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06
    }

    fun invert(): Mat4 {
        val m = elements
        val a00 = m[0]; val a01 = m[4]; val a02 = m[8];  val a03 = m[12]
        val a10 = m[1]; val a11 = m[5]; val a12 = m[9];  val a13 = m[13]
        val a20 = m[2]; val a21 = m[6]; val a22 = m[10]; val a23 = m[14]
        val a30 = m[3]; val a31 = m[7]; val a32 = m[11]; val a33 = m[15]

        val b00 = a00 * a11 - a01 * a10
        val b01 = a00 * a12 - a02 * a10
        val b02 = a00 * a13 - a03 * a10
        val b03 = a01 * a12 - a02 * a11
        val b04 = a01 * a13 - a03 * a11
        val b05 = a02 * a13 - a03 * a12
        val b06 = a20 * a31 - a21 * a30
        val b07 = a20 * a32 - a22 * a30
        val b08 = a20 * a33 - a23 * a30
        val b09 = a21 * a32 - a22 * a31
        val b10 = a21 * a33 - a23 * a31
        val b11 = a22 * a33 - a23 * a32

        val det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06
        if (kotlin.math.abs(det) < 1e-12f) return Mat4(FloatArray(16) { if (it % 5 == 0) 1f else 0f })
        val invDet = 1f / det

        val r = FloatArray(16)
        r[0] = (a11 * b11 - a12 * b10 + a13 * b09) * invDet
        r[1] = (a12 * b08 - a10 * b11 - a13 * b07) * invDet
        r[2] = (a10 * b10 - a11 * b08 + a13 * b06) * invDet
        r[3] = (a11 * b07 - a10 * b09 - a12 * b06) * invDet
        r[4] = (a02 * b10 - a01 * b11 - a03 * b09) * invDet
        r[5] = (a00 * b11 - a02 * b08 + a03 * b07) * invDet
        r[6] = (a01 * b08 - a00 * b10 - a03 * b06) * invDet
        r[7] = (a00 * b09 - a01 * b07 + a02 * b06) * invDet
        r[8] = (a31 * b05 - a32 * b04 + a33 * b03) * invDet
        r[9] = (a32 * b02 - a30 * b05 - a33 * b01) * invDet
        r[10] = (a30 * b04 - a31 * b02 + a33 * b00) * invDet
        r[11] = (a31 * b01 - a30 * b03 - a32 * b00) * invDet
        r[12] = (a22 * b04 - a21 * b05 - a23 * b03) * invDet
        r[13] = (a20 * b05 - a22 * b02 + a23 * b01) * invDet
        r[14] = (a21 * b02 - a20 * b04 - a23 * b00) * invDet
        r[15] = (a20 * b03 - a21 * b01 + a22 * b00) * invDet
        return Mat4(r)
    }

    /** Translation * Ry * Rx * Rz * Scale (applies scale first to the vector). */
    companion object {
        fun identity() = Mat4()

        fun translation(t: Vec3) = Mat4(floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            t.x, t.y, t.z, 1f
        ))

        fun scale(s: Vec3) = Mat4(floatArrayOf(
            s.x, 0f, 0f, 0f,
            0f, s.y, 0f, 0f,
            0f, 0f, s.z, 0f,
            0f, 0f, 0f, 1f
        ))

        fun rotationX(rad: Float): Mat4 {
            val c = cos(rad); val s = sin(rad)
            // column-major: col0=(1,0,0,0) col1=(0,c,s,0) col2=(0,-s,c,0) col3=(0,0,0,1)
            return Mat4(floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, c, s, 0f,
                0f, -s, c, 0f,
                0f, 0f, 0f, 1f
            ))
        }

        fun rotationY(rad: Float): Mat4 {
            val c = cos(rad); val s = sin(rad)
            return Mat4(floatArrayOf(
                c, 0f, -s, 0f,
                0f, 1f, 0f, 0f,
                s, 0f, c, 0f,
                0f, 0f, 0f, 1f
            ))
        }

        fun rotationZ(rad: Float): Mat4 {
            val c = cos(rad); val s = sin(rad)
            return Mat4(floatArrayOf(
                c, s, 0f, 0f,
                -s, c, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            ))
        }

        /** Euler rotation (degrees), applied as Rz * Rx * Ry? Order: Ry then Rx then Rz (intrinsic ZYX) — keep consistent: model = T * Rz(z) * Rx(x) * Ry(y) * S */
        fun eulerDegrees(deg: Vec3): Mat4 {
            val x = Math.toRadians(deg.x.toDouble()).toFloat()
            val y = Math.toRadians(deg.y.toDouble()).toFloat()
            val z = Math.toRadians(deg.z.toDouble()).toFloat()
            return rotationZ(z) * rotationX(x) * rotationY(y)
        }

        fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): Mat4 {
            val f = 1f / tan(Math.toRadians(fovYDeg.toDouble()).toFloat() / 2f)
            return Mat4(floatArrayOf(
                f / aspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, (far + near) / (near - far), -1f,
                0f, 0f, (2f * far * near) / (near - far), 0f
            ))
        }

        fun orthographic(width: Float, height: Float, near: Float, far: Float): Mat4 {
            val hw = width / 2f; val hh = height / 2f
            return Mat4(floatArrayOf(
                1f / hw, 0f, 0f, 0f,
                0f, 1f / hh, 0f, 0f,
                0f, 0f, 2f / (near - far), 0f,
                0f, 0f, (far + near) / (far - near), 1f
            ))
        }

        fun lookAt(eye: Vec3, target: Vec3, up: Vec3): Mat4 {
            val f = (target - eye).normalized()
            var s = f.cross(up)
            if (s.lengthSquared() < 1e-12f) s = Vec3(1f, 0f, 0f)
            s = s.normalized()
            val u = s.cross(f)
            return Mat4(floatArrayOf(
                s.x, u.x, -f.x, 0f,
                s.y, u.y, -f.y, 0f,
                s.z, u.z, -f.z, 0f,
                -s.dot(eye), -u.dot(eye), f.dot(eye), 1f
            ))
        }

        /** Full model matrix from TRS components (Euler degrees). */
        fun model(position: Vec3, rotationDeg: Vec3, scale: Vec3): Mat4 =
            translation(position) * eulerDegrees(rotationDeg) * scale(scale)
    }
}
