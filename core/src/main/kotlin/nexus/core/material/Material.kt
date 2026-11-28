package nexus.core.material

import nexus.core.math.Vec3

/** Surface material. All properties serialise to the .nexus3d format; textures are file references. */
data class Material(
    val id: String = newId(),
    var name: String = "Material",
    var baseColor: Vec3 = Vec3(0.8f, 0.8f, 0.8f),
    var metallic: Float = 0f,
    var roughness: Float = 0.5f,
    var specular: Float = 0.5f,
    var emission: Vec3 = Vec3.ZERO,
    var emissionStrength: Float = 1f,
    var alpha: Float = 1f,
    var ior: Float = 1.45f,
    var normalMap: String? = null,
    var baseColorMap: String? = null,
    var metallicRoughnessMap: String? = null,
    var doubleSided: Boolean = false
) {
    fun clone(newId: Boolean = true) = copy(id = if (newId) newId() else id)

    fun isTransparent() = alpha < 0.999f

    /** Scalar summary used by the renderer to pick a fallback path. */
    fun complexityHint(): Int {
        var c = 0
        if (baseColorMap != null) c = c or 1
        if (normalMap != null) c = c or 2
        if (emission.length() > 0f) c = c or 4
        if (metallic > 0f) c = c or 8
        return c
    }

    companion object {
        private var counter = 0
        fun newId(): String {
            counter++
            return "mat-" + (System.nanoTime() xor (counter.toLong() shl 20)).toString(16)
        }

        fun defaultPlastic() = Material(name = "Plastic", baseColor = Vec3(0.75f, 0.75f, 0.78f), roughness = 0.45f, metallic = 0f)

        val PRESETS: List<Material> = listOf(
            Material(name = "Brushed Metal", baseColor = Vec3(0.72f, 0.73f, 0.75f), metallic = 1f, roughness = 0.35f, specular = 0.9f),
            Material(name = "Gold", baseColor = Vec3(1.0f, 0.78f, 0.34f), metallic = 1f, roughness = 0.18f, specular = 1f),
            Material(name = "Chrome", baseColor = Vec3(0.98f, 0.98f, 1.0f), metallic = 1f, roughness = 0.08f, specular = 1f),
            Material(name = "Copper", baseColor = Vec3(0.95f, 0.63f, 0.54f), metallic = 1f, roughness = 0.3f),
            Material(name = "Rubber", baseColor = Vec3(0.08f, 0.08f, 0.09f), metallic = 0f, roughness = 0.9f, specular = 0.1f),
            Material(name = "Glass", baseColor = Vec3(0.95f, 0.98f, 1.0f), metallic = 0f, roughness = 0.05f, specular = 1f, alpha = 0.25f),
            Material(name = "Matte White", baseColor = Vec3(0.94f, 0.94f, 0.94f), roughness = 0.85f),
            Material(name = "Emissive Lamp", baseColor = Vec3(1f, 0.9f, 0.7f), emission = Vec3(1f, 0.82f, 0.5f), emissionStrength = 3.0f, roughness = 0.6f),
            Material(name = "Neon Cyan", baseColor = Vec3(0.1f, 0.9f, 1f), emission = Vec3(0f, 0.9f, 1f), emissionStrength = 4.0f, roughness = 0.4f),
            Material(name = "Skin", baseColor = Vec3(0.88f, 0.68f, 0.55f), roughness = 0.6f, specular = 0.35f),
            Material(name = "Leaf Green", baseColor = Vec3(0.18f, 0.55f, 0.22f), roughness = 0.75f),
            Material(name = "Brick Red", baseColor = Vec3(0.65f, 0.24f, 0.21f), roughness = 0.9f),
            Material(name = "Water", baseColor = Vec3(0.15f, 0.45f, 0.75f), roughness = 0.12f, alpha = 0.75f, specular = 0.9f)
        )
    }
}
