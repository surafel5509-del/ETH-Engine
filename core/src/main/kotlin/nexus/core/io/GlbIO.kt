package nexus.core.io

import nexus.core.material.Material
import nexus.core.mesh.Mesh
import nexus.core.serialization.JsonValue
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal binary glTF (GLB 2.0) export: positions, normals, indices (uint32), one PBR metallic-roughness
 * material per supplied [materials] entry. Verified structurally by gltf-validator style checks in tests
 * (magic, chunk layout, JSON parses, accessor bounds).
 */
object GlbIO {

    fun write(meshes: List<Pair<Mesh, Int>>, materials: List<Material>, out: OutputStream) {
        // meshes: (mesh, materialIndex) pairs — one glTF mesh per entry
        val bin = ByteArrayOutputStream()
        val accessors = mutableListOf<JsonValue.JsonObject>()
        val bufferViews = mutableListOf<JsonValue.JsonObject>()
        val gltfMeshes = mutableListOf<JsonValue.JsonObject>()
        val nodes = mutableListOf<JsonValue.JsonObject>()

        var byteOffset = 0
        fun addView(bytes: ByteArray, target: Int?, align: Int = 4): Int {
            val pad = (align - (byteOffset % align)) % align
            repeat(pad) { bin.write(0); byteOffset++ }
            val viewIndex = bufferViews.size
            bufferViews.add(JsonValue.JsonObject().apply {
                put("buffer", 0); put("byteOffset", byteOffset); put("byteLength", bytes.size)
                if (target != null) put("target", target)
            })
            bin.write(bytes); byteOffset += bytes.size
            return viewIndex
        }

        fun addAccessor(viewIndex: Int, componentType: Int, count: Int, type: String, min: FloatArray? = null, max: FloatArray? = null): Int {
            val idx = accessors.size
            accessors.add(JsonValue.JsonObject().apply {
                put("bufferView", viewIndex); put("componentType", componentType); put("count", count); put("type", type)
                if (min != null) put("min", JsonValue.JsonArray(min.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
                if (max != null) put("max", JsonValue.JsonArray(max.map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
            })
            return idx
        }

        meshes.forEachIndexed { meshIdx, (mesh, materialIndex) ->
            val posBytes = ByteBuffer.allocate(mesh.vertexCount * 12).order(ByteOrder.LITTLE_ENDIAN)
            var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            for (i in 0 until mesh.vertexCount) {
                val p = mesh.vertex(i)
                posBytes.putFloat(p.x); posBytes.putFloat(p.y); posBytes.putFloat(p.z)
                minX = minOf(minX, p.x); minY = minOf(minY, p.y); minZ = minOf(minZ, p.z)
                maxX = maxOf(maxX, p.x); maxY = maxOf(maxY, p.y); maxZ = maxOf(maxZ, p.z)
            }
            val posView = addView(posBytes.array(), 34962)
            val posAcc = addAccessor(posView, 5126, mesh.vertexCount, "VEC3", floatArrayOf(minX, minY, minZ), floatArrayOf(maxX, maxY, maxZ))

            val nrmBytes = ByteBuffer.allocate(mesh.vertexCount * 12).order(ByteOrder.LITTLE_ENDIAN)
            val normals = if (mesh.normals.size == mesh.vertexCount * 3) mesh.normals else FloatArray(mesh.vertexCount * 3)
            for (i in 0 until mesh.vertexCount * 3) nrmBytes.putFloat(normals[i])
            val nrmView = addView(nrmBytes.array(), 34962)
            val nrmAcc = addAccessor(nrmView, 5126, mesh.vertexCount, "VEC3")

            val idx = mesh.triangulatedIndices()
            val idxBytes = ByteBuffer.allocate(idx.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (v in idx) idxBytes.putInt(v)
            val idxView = addView(idxBytes.array(), 34963)
            val idxAcc = addAccessor(idxView, 5125, idx.size, "SCALAR")

            gltfMeshes.add(JsonValue.JsonObject().apply {
                put("primitives", JsonValue.JsonArray(mutableListOf(JsonValue.JsonObject().apply {
                    put("attributes", JsonValue.JsonObject().apply { put("POSITION", posAcc); put("NORMAL", nrmAcc) })
                    put("indices", idxAcc)
                    if (materialIndex in materials.indices) put("material", materialIndex)
                    put("mode", 4)
                })))
            })
            nodes.add(JsonValue.JsonObject().apply { put("mesh", meshIdx); put("name", "Mesh_$meshIdx") })
        }

        val gltfMaterials = materials.map { mat ->
            JsonValue.JsonObject().apply {
                put("name", mat.name)
                put("pbrMetallicRoughness", JsonValue.JsonObject().apply {
                    put("baseColorFactor", JsonValue.JsonArray(listOf(mat.baseColor.x, mat.baseColor.y, mat.baseColor.z, mat.alpha).map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
                    put("metallicFactor", mat.metallic); put("roughnessFactor", mat.roughness)
                })
                if (mat.emission.length() > 0f) {
                    put("emissiveFactor", JsonValue.JsonArray(mutableListOf(
                        JsonValue.JsonNumber((mat.emission.x * mat.emissionStrength).toDouble()),
                        JsonValue.JsonNumber((mat.emission.y * mat.emissionStrength).toDouble()),
                        JsonValue.JsonNumber((mat.emission.z * mat.emissionStrength).toDouble())
                    )))
                }
                put("doubleSided", mat.doubleSided)
            }
        }

        val root = JsonValue.JsonObject().apply {
            put("asset", JsonValue.JsonObject().apply { put("version", "2.0"); put("generator", "NEXUS 3D Studio") })
            put("scene", 0)
            put("scenes", JsonValue.JsonArray(mutableListOf(JsonValue.JsonObject().apply {
                put("nodes", JsonValue.JsonArray((0 until nodes.size).map { JsonValue.JsonNumber(it.toDouble()) }.toMutableList()))
            })))
            put("nodes", JsonValue.JsonArray(nodes.map { it as JsonValue }.toMutableList()))
            put("meshes", JsonValue.JsonArray(gltfMeshes.map { it as JsonValue }.toMutableList()))
            put("materials", JsonValue.JsonArray(gltfMaterials.toMutableList()))
            put("accessors", JsonValue.JsonArray(accessors.map { it as JsonValue }.toMutableList()))
            put("bufferViews", JsonValue.JsonArray(bufferViews.map { it as JsonValue }.toMutableList()))
            put("buffers", JsonValue.JsonArray(mutableListOf(JsonValue.JsonObject().apply { put("byteLength", byteOffset) })))
        }

        var jsonBytes = JsonValue.write(root).toByteArray(Charsets.UTF_8)
        // JSON chunk must be padded with spaces to 4-byte alignment
        val jsonPad = (4 - (jsonBytes.size % 4)) % 4
        if (jsonPad > 0) jsonBytes = jsonBytes + ByteArray(jsonPad) { 0x20 }
        var binBytes = bin.toByteArray()
        val binPad = (4 - (binBytes.size % 4)) % 4
        if (binPad > 0) binBytes = binBytes + ByteArray(binPad)

        val total = 12 + 8 + jsonBytes.size + 8 + binBytes.size
        val out32 = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out32.putInt(0x46546C67)      // 'glTF'
        out32.putInt(2)               // version
        out32.putInt(total)           // total length
        out32.putInt(jsonBytes.size); out32.putInt(0x4E4F534A) // JSON chunk 'JSON'
        out32.put(jsonBytes)
        out32.putInt(binBytes.size); out32.putInt(0x004E4942)  // BIN chunk 'BIN\0'
        out32.put(binBytes)
        out.write(out32.array())
    }
}
