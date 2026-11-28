package nexus.core.lighting

import nexus.core.math.Vec3

enum class LightType { DIRECTIONAL, POINT, SPOT, AMBIENT }

data class LightData(
    val type: LightType = LightType.DIRECTIONAL,
    var color: Vec3 = Vec3(1f, 1f, 1f),
    var intensity: Float = 3.0f,
    var range: Float = 20f,          // point/spot falloff distance
    var spotAngleDeg: Float = 45f,   // full cone angle
    var spotSoftness: Float = 0.2f,  // penumbra 0..1
    var castShadows: Boolean = true,
    var ambientOcclusion: Boolean = true
) {
    fun clone() = copy()

    companion object {
        fun sun() = LightData(LightType.DIRECTIONAL, Vec3(1f, 0.96f, 0.9f), 3.2f, castShadows = true)
        fun point() = LightData(LightType.POINT, Vec3(1f, 0.9f, 0.8f), 30f, range = 12f, castShadows = true)
        fun spot() = LightData(LightType.SPOT, Vec3(1f, 1f, 1f), 45f, range = 15f, spotAngleDeg = 38f, spotSoftness = 0.35f, castShadows = true)
        fun ambient() = LightData(LightType.AMBIENT, Vec3(0.65f, 0.7f, 0.8f), 0.6f, castShadows = false)
    }
}
