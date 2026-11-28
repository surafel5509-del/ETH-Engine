package nexus.core.serialization

import nexus.core.anim.AnimatedProperty
import nexus.core.anim.AnimationClip
import nexus.core.anim.FCurve
import nexus.core.anim.Interpolation
import nexus.core.anim.KeyFrame
import nexus.core.camera.CameraData
import nexus.core.camera.ProjectionMode
import nexus.core.lighting.LightData
import nexus.core.lighting.LightType
import nexus.core.material.Material
import nexus.core.math.Vec3
import nexus.core.mesh.Mesh
import nexus.core.scene.Scene
import nexus.core.scene.SceneNodeType
import nexus.core.scene.SceneObject
import nexus.core.scene.Transform
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Versioned native project format: .nexus3d = ZIP container
 *   manifest.json   { format, version, generator, createdAt }
 *   scene.json      full scene: materials, objects (+embedded meshes), cameras, lights, settings
 *   clips.json      animation clips with F-curves
 *   assets/<name>   embedded textures/images referenced by materials
 */
object ProjectFormat {
    const val FORMAT = "nexus3d"
    const val VERSION = 1
    const val EXTENSION = ".nexus3d"

    data class ProjectData(val scene: Scene, val clips: List<AnimationClip>)

    // ------------------------------------------------------------------ write

    fun save(scene: Scene, clips: List<AnimationClip>, out: OutputStream, assets: Map<String, ByteArray> = emptyMap()) {
        ZipOutputStream(out.buffered()).use { zip ->
            fun entry(name: String, write: () -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                write()
                zip.closeEntry()
            }
            entry("manifest.json") {
                zip.write(JsonValue.write(JsonValue.JsonObject().apply {
                    put("format", FORMAT); put("version", VERSION); put("generator", "NEXUS 3D Studio 1.0")
                    put("createdAt", System.currentTimeMillis())
                }).toByteArray(Charsets.UTF_8))
            }
            entry("scene.json") { zip.write(JsonValue.write(sceneToJson(scene)).toByteArray(Charsets.UTF_8)) }
            entry("clips.json") { zip.write(JsonValue.write(clipsToJson(clips)).toByteArray(Charsets.UTF_8)) }
            for ((name, bytes) in assets) {
                entry("assets/$name") { zip.write(bytes) }
            }
        }
    }

    fun saveToBytes(scene: Scene, clips: List<AnimationClip>, assets: Map<String, ByteArray> = emptyMap()): ByteArray {
        val bos = ByteArrayOutputStream()
        save(scene, clips, bos, assets)
        return bos.toByteArray()
    }

    // ------------------------------------------------------------------ read

    fun load(input: InputStream): ProjectData {
        var sceneJson: String? = null
        var clipsJson: String? = null
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when (val name = entry.name) {
                    "scene.json" -> sceneJson = zip.readBytes().toString(Charsets.UTF_8)
                    "clips.json" -> clipsJson = zip.readBytes().toString(Charsets.UTF_8)
                    "manifest.json" -> {
                        val m = JsonValue.parse(zip.readBytes().toString(Charsets.UTF_8)).asObject()
                        if (m["format"]?.asString() != FORMAT) throw IllegalArgumentException("Not a .nexus3d project")
                    }
                }
                entry = zip.nextEntry
            }
        }
        val scene = sceneJson?.let { jsonToScene(JsonValue.parse(it).asObject()) } ?: Scene()
        val clips = clipsJson?.let { jsonToClips(JsonValue.parse(it).asArray()) } ?: mutableListOf()
        return ProjectData(scene, clips)
    }

    fun loadFromBytes(bytes: ByteArray): ProjectData = load(ByteArrayInputStream(bytes))

    // ------------------------------------------------------------------ scene codec

    private fun vec(v: Vec3) = JsonValue.JsonArray(mutableListOf(JsonValue.JsonNumber(v.x.toDouble()), JsonValue.JsonNumber(v.y.toDouble()), JsonValue.JsonNumber(v.z.toDouble())))
    private fun vec3(v: JsonValue?): Vec3 {
        val a = v?.asArray()?.items ?: return Vec3.ZERO
        return Vec3(a.getOrElse(0) { JsonValue.JsonNumber(0.0) }.asFloat(), a.getOrElse(1) { JsonValue.JsonNumber(0.0) }.asFloat(), a.getOrElse(2) { JsonValue.JsonNumber(0.0) }.asFloat())
    }

    private fun meshToJson(m: Mesh): JsonValue.JsonObject = JsonValue.JsonObject().apply {
        put("positions", JsonValue.JsonArray(m.positions.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
        if (m.uvs != null) put("uvs", JsonValue.JsonArray(m.uvs!!.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
        if (m.mask.any { it != 0f }) put("mask", JsonValue.JsonArray(m.mask.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
        put("faces", JsonValue.JsonArray(m.faces.map { f -> JsonValue.JsonArray(f.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()) }.toMutableList()))
        put("faceMaterial", JsonValue.JsonArray(m.faceMaterial.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
    }

    private fun meshFromJson(o: JsonValue.JsonObject): Mesh {
        val m = Mesh()
        m.positions = ArrayList(o["positions"]?.asArray()?.items?.map { it.asFloat() } ?: emptyList())
        m.uvs = o["uvs"]?.asArray()?.items?.map { it.asFloat() }?.let { ArrayList(it) }
        val faceArr = o["faces"]?.asArray()?.items ?: emptyList()
        m.faces = ArrayList(faceArr.map { f -> ArrayList(f.asArray().items.map { it.asInt() }) })
        m.faceMaterial = (o["faceMaterial"]?.asArray()?.items?.map { it.asInt() })
            ?.let { IntArray(it.size) { i -> it[i] } } ?: IntArray(m.faces.size)
        m.mask = o["mask"]?.asArray()?.items?.map { it.asFloat() }?.toFloatArray() ?: FloatArray(m.vertexCount)
        m.computeNormals()
        return m
    }

    private fun materialToJson(mat: Material): JsonValue.JsonObject = JsonValue.JsonObject().apply {
        put("id", mat.id); put("name", mat.name)
        put("baseColor", vec(mat.baseColor))
        put("metallic", mat.metallic); put("roughness", mat.roughness); put("specular", mat.specular)
        put("emission", vec(mat.emission)); put("emissionStrength", mat.emissionStrength)
        put("alpha", mat.alpha); put("ior", mat.ior)
        put("normalMap", mat.normalMap); put("baseColorMap", mat.baseColorMap); put("metallicRoughnessMap", mat.metallicRoughnessMap)
        put("doubleSided", mat.doubleSided)
    }

    private fun materialFromJson(o: JsonValue.JsonObject) = Material(
        id = o["id"]?.asString() ?: Material.newId(),
        name = o["name"]?.asString() ?: "Material",
        baseColor = vec3(o["baseColor"]),
        metallic = o["metallic"]?.asFloat() ?: 0f,
        roughness = o["roughness"]?.asFloat() ?: 0.5f,
        specular = o["specular"]?.asFloat() ?: 0.5f,
        emission = vec3(o["emission"]),
        emissionStrength = o["emissionStrength"]?.asFloat() ?: 1f,
        alpha = o["alpha"]?.asFloat() ?: 1f,
        ior = o["ior"]?.asFloat() ?: 1.45f,
        normalMap = o["normalMap"]?.asStringOrNull(),
        baseColorMap = o["baseColorMap"]?.asStringOrNull(),
        metallicRoughnessMap = o["metallicRoughnessMap"]?.asStringOrNull(),
        doubleSided = o["doubleSided"]?.asBoolean() ?: false
    )

    private fun objectToJson(o: SceneObject): JsonValue.JsonObject = JsonValue.JsonObject().apply {
        put("id", o.id); put("name", o.name); put("type", o.type.name)
        put("visible", o.visible); put("locked", o.locked); put("parentId", o.parentId)
        put("position", vec(o.transform.position)); put("rotation", vec(o.transform.rotationDeg)); put("scale", vec(o.transform.scale))
        put("materialSlots", JsonValue.JsonArray(o.materialSlots.map { JsonValue.JsonString(it) }.toMutableList()))
        o.mesh?.let { put("mesh", meshToJson(it)) }
        o.light?.let { l ->
            put("light", JsonValue.JsonObject().apply {
                put("type", l.type.name); put("color", vec(l.color)); put("intensity", l.intensity)
                put("range", l.range); put("spotAngleDeg", l.spotAngleDeg); put("spotSoftness", l.spotSoftness)
                put("castShadows", l.castShadows); put("ambientOcclusion", l.ambientOcclusion)
            })
        }
        o.camera?.let { c ->
            put("camera", JsonValue.JsonObject().apply {
                put("projection", c.projection.name); put("focalLengthMm", c.focalLengthMm); put("orthoScale", c.orthoScale)
                put("nearClip", c.nearClip); put("farClip", c.farClip); put("depthOfField", c.depthOfField)
                put("focusDistance", c.focusDistance); put("apertureFStop", c.apertureFStop)
                put("renderWidth", c.renderWidth); put("renderHeight", c.renderHeight); put("aspectRatio", c.aspectRatio)
            })
        }
    }

    private fun objectFromJson(o: JsonValue.JsonObject): SceneObject {
        val type = runCatching { SceneNodeType.valueOf(o["type"]?.asString() ?: "MESH") }.getOrDefault(SceneNodeType.MESH)
        val obj = SceneObject(
            id = o["id"]?.asString() ?: SceneObject.newId(),
            name = o["name"]?.asString() ?: "Object",
            type = type,
            visible = o["visible"]?.asBoolean() ?: true,
            locked = o["locked"]?.asBoolean() ?: false,
            parentId = o["parentId"]?.asStringOrNull()
        )
        obj.transform = Transform(vec3(o["position"]), vec3(o["rotation"]), vec3(o["scale"]).let { if (it == Vec3.ZERO) Vec3.ONE else it })
        obj.materialSlots = o["materialSlots"]?.asArray()?.items?.map { it.asString() }?.toMutableList() ?: mutableListOf()
        o["mesh"]?.asObject()?.let { obj.mesh = meshFromJson(it) }
        o["light"]?.asObject()?.let { l ->
            obj.light = LightData(
                type = runCatching { LightType.valueOf(l["type"]?.asString() ?: "POINT") }.getOrDefault(LightType.POINT),
                color = vec3(l["color"]),
                intensity = l["intensity"]?.asFloat() ?: 3f,
                range = l["range"]?.asFloat() ?: 20f,
                spotAngleDeg = l["spotAngleDeg"]?.asFloat() ?: 45f,
                spotSoftness = l["spotSoftness"]?.asFloat() ?: 0.2f,
                castShadows = l["castShadows"]?.asBoolean() ?: true,
                ambientOcclusion = l["ambientOcclusion"]?.asBoolean() ?: true
            )
        }
        o["camera"]?.asObject()?.let { c ->
            obj.camera = CameraData(
                projection = runCatching { ProjectionMode.valueOf(c["projection"]?.asString() ?: "PERSPECTIVE") }.getOrDefault(ProjectionMode.PERSPECTIVE),
                focalLengthMm = c["focalLengthMm"]?.asFloat() ?: 50f,
                orthoScale = c["orthoScale"]?.asFloat() ?: 8f,
                nearClip = c["nearClip"]?.asFloat() ?: 0.1f,
                farClip = c["farClip"]?.asFloat() ?: 500f,
                depthOfField = c["depthOfField"]?.asBoolean() ?: false,
                focusDistance = c["focusDistance"]?.asFloat() ?: 10f,
                apertureFStop = c["apertureFStop"]?.asFloat() ?: 5.6f,
                renderWidth = c["renderWidth"]?.asInt() ?: 1920,
                renderHeight = c["renderHeight"]?.asInt() ?: 1080,
                aspectRatio = c["aspectRatio"]?.asString() ?: "16:9"
            )
        }
        return obj
    }

    fun sceneToJson(scene: Scene): JsonValue.JsonObject = JsonValue.JsonObject().apply {
        put("name", scene.name)
        put("fps", scene.fps); put("frameStart", scene.frameStart); put("frameEnd", scene.frameEnd)
        put("activeCameraId", scene.activeCameraId)
        put("materials", JsonValue.JsonArray(scene.materials.map { materialToJson(it) }.toMutableList()))
        put("objects", JsonValue.JsonArray(scene.objects.map { objectToJson(it) }.toMutableList()))
    }

    fun jsonToScene(o: JsonValue.JsonObject): Scene {
        val scene = Scene(o["name"]?.asString() ?: "Untitled")
        scene.fps = o["fps"]?.asInt() ?: 30; scene.frameStart = o["frameStart"]?.asInt() ?: 0; scene.frameEnd = o["frameEnd"]?.asInt() ?: 250
        scene.activeCameraId = o["activeCameraId"]?.asStringOrNull()
        scene.materials.addAll(o["materials"]?.asArray()?.items?.map { materialFromJson(it.asObject()) } ?: emptyList())
        scene.objects.addAll(o["objects"]?.asArray()?.items?.map { objectFromJson(it.asObject()) } ?: emptyList())
        return scene
    }

    // ------------------------------------------------------------------ clips codec

    fun clipsToJson(clips: List<AnimationClip>): JsonValue.JsonArray =
        JsonValue.JsonArray(clips.map { clip ->
            JsonValue.JsonObject().apply {
                put("name", clip.name); put("fps", clip.fps); put("frameStart", clip.frameStart); put("frameEnd", clip.frameEnd)
                put("curves", JsonValue.JsonArray(clip.curves.map { curve ->
                    JsonValue.JsonObject().apply {
                        put("path", curve.path); put("channels", curve.channels)
                        put("keys", JsonValue.JsonArray(curve.keys.map { key ->
                            JsonValue.JsonObject().apply {
                                put("frame", key.frame); put("value", JsonValue.JsonArray(key.value.map { JsonValue.JsonNumber(it) }.toMutableList()))
                                put("interpolation", key.interpolation.name)
                            }
                        }.toMutableList()))
                    }
                }.toMutableList()))
            }
        }.toMutableList())

    fun jsonToClips(arr: JsonValue.JsonArray): MutableList<AnimationClip> =
        arr.items.map { clipJson ->
            val c = clipJson.asObject()
            val clip = AnimationClip(c["name"]?.asString() ?: "Action")
            clip.fps = c["fps"]?.asInt() ?: 30; clip.frameStart = c["frameStart"]?.asInt() ?: 0; clip.frameEnd = c["frameEnd"]?.asInt() ?: 250
            for (curveJson in c["curves"]?.asArray()?.items ?: emptyList()) {
                val cj = curveJson.asObject()
                val curve = FCurve(cj["path"]?.asString() ?: "", cj["channels"]?.asInt() ?: 3)
                for (keyJson in cj["keys"]?.asArray()?.items ?: emptyList()) {
                    val kj = keyJson.asObject()
                    val values = kj["value"]?.asArray()?.items?.map { it.asDouble() }?.toDoubleArray() ?: continue
                    val interp = runCatching { Interpolation.valueOf(kj["interpolation"]?.asString() ?: "BEZIER") }.getOrDefault(Interpolation.BEZIER)
                    curve.keys.add(KeyFrame(kj["frame"]?.asDouble() ?: 0.0, values, interp))
                }
                curve.sort()
                clip.curves.add(curve)
            }
            clip
        }.toMutableList()
}
