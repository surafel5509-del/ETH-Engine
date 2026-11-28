package nexus.core.camera

import nexus.core.math.Mat4
import nexus.core.math.Vec3

enum class ProjectionMode { PERSPECTIVE, ORTHOGRAPHIC }

/** Camera parameters. Focal length and FOV stay in sync (35 mm full-frame model, sensor 36x24mm). */
data class CameraData(
    var projection: ProjectionMode = ProjectionMode.PERSPECTIVE,
    var focalLengthMm: Float = 50f,
    var orthoScale: Float = 8f,
    var nearClip: Float = 0.1f,
    var farClip: Float = 500f,
    var depthOfField: Boolean = false,
    var focusDistance: Float = 10f,
    var apertureFStop: Float = 5.6f,
    var renderWidth: Int = 1920,
    var renderHeight: Int = 1080,
    var aspectRatio: String = "16:9"
) {
    val fovDeg: Float get() = (2.0 * Math.toDegrees(Math.atan(12.0 / focalLengthMm))).toFloat()

    fun clone() = copy()

    fun viewMatrix(eye: Vec3, target: Vec3, up: Vec3 = Vec3.UP): Mat4 = Mat4.lookAt(eye, target, up)

    fun projectionMatrix(aspect: Float): Mat4 = when (projection) {
        ProjectionMode.PERSPECTIVE -> Mat4.perspective(fovDeg, aspect, nearClip, farClip)
        ProjectionMode.ORTHOGRAPHIC -> Mat4.orthographic(orthoScale * aspect, orthoScale, nearClip, farClip)
    }

    companion object {
        /** Aspect presets offered by the render dialog. */
        val ASPECTS = listOf("16:9", "4:3", "1:1", "3:2", "21:9", "9:16", "Custom")

        fun aspectToFloat(a: String, custom: Float = 16f / 9f): Float = when (a) {
            "16:9" -> 16f / 9f; "4:3" -> 4f / 3f; "1:1" -> 1f; "3:2" -> 3f / 2f; "21:9" -> 21f / 9f; "9:16" -> 9f / 16f; else -> custom
        }
    }
}
