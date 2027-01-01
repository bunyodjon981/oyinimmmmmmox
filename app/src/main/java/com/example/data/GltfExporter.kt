package com.example.data

import android.graphics.Color
import android.util.Base64
import com.example.model.Mesh3DData
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin spec-compliant glTF 2.0 exporter supporting both binary .GLB
 * and embedded JSON .GLTF with POSITION, NORMAL, COLOR_0 vertex colors, and INDICES.
 * Compatible with Blender, Unity, Roblox Studio, Three.js, and standard 3D viewers.
 */
object GltfExporter {

    fun exportGlb(mesh: Mesh3DData): ByteArray {
        val (gltfJson, bin) = buildPayload(mesh, embedBase64 = false)
        val jsonBytes = gltfJson.toByteArray(StandardCharsets.UTF_8)
        val jsonPad = pad4(jsonBytes.size)
        val binPad = pad4(bin.size)

        val jsonChunkLen = jsonBytes.size + jsonPad
        val binChunkLen = bin.size + binPad
        val totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen

        val out = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        // glTF header
        out.putInt(0x46546C67) // 'glTF'
        out.putInt(2)          // version 2
        out.putInt(totalLen)

        // JSON chunk
        out.putInt(jsonChunkLen)
        out.putInt(0x4E4F534A) // 'JSON'
        out.put(jsonBytes)
        repeat(jsonPad) { out.put(0x20.toByte()) } // space padding

        // BIN chunk
        out.putInt(binChunkLen)
        out.putInt(0x004E4942) // 'BIN\0'
        out.put(bin)
        repeat(binPad) { out.put(0x00.toByte()) }

        return out.array()
    }

    fun exportGltf(mesh: Mesh3DData): ByteArray {
        val (gltfJson, _) = buildPayload(mesh, embedBase64 = true)
        return gltfJson.toByteArray(StandardCharsets.UTF_8)
    }

    private fun buildPayload(mesh: Mesh3DData, embedBase64: Boolean): Pair<String, ByteArray> {
        val vertCount = mesh.vertexCount
        val idxCount = mesh.indices.size

        val posBytes = vertCount * 3 * 4
        val normBytes = vertCount * 3 * 4
        val colBytes = vertCount * 3 * 4
        val idxBytes = idxCount * 4
        val totalBin = posBytes + normBytes + colBytes + idxBytes

        val binBuf = ByteBuffer.allocate(totalBin).order(ByteOrder.LITTLE_ENDIAN)

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        val posOffset = 0
        for (i in 0 until vertCount) {
            val x = mesh.positions[i * 3]
            val y = mesh.positions[i * 3 + 1]
            val z = mesh.positions[i * 3 + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            binBuf.putFloat(x)
            binBuf.putFloat(y)
            binBuf.putFloat(z)
        }

        val normOffset = binBuf.position()
        for (i in 0 until vertCount * 3) {
            binBuf.putFloat(mesh.normals[i])
        }

        val colOffset = binBuf.position()
        for (i in 0 until vertCount) {
            val c = mesh.colors[i]
            // Convert sRGB bytes to linear float RGB per glTF 2.0 COLOR_0 spec
            binBuf.putFloat(srgbToLinear(Color.red(c) / 255f))
            binBuf.putFloat(srgbToLinear(Color.green(c) / 255f))
            binBuf.putFloat(srgbToLinear(Color.blue(c) / 255f))
        }

        val idxOffset = binBuf.position()
        for (i in 0 until idxCount) {
            binBuf.putInt(mesh.indices[i])
        }

        val binBytes = binBuf.array()
        val bufferObj = JSONObject().put("byteLength", binBytes.size)
        if (embedBase64) {
            val b64 = Base64.encodeToString(binBytes, Base64.NO_WRAP)
            bufferObj.put("uri", "data:application/octet-stream;base64,$b64")
        }

        val safeName = mesh.name.ifBlank { "MeshForgeModel" }
        val json = JSONObject().apply {
            put("asset", JSONObject().apply {
                put("version", "2.0")
                put("generator", "MeshForge 3D Studio")
            })
            put("scene", 0)
            put("scenes", JSONArray().put(JSONObject().apply {
                put("name", safeName)
                put("nodes", JSONArray().put(0))
            }))
            put("nodes", JSONArray().put(JSONObject().apply {
                put("name", safeName)
                put("mesh", 0)
            }))
            put("materials", JSONArray().put(JSONObject().apply {
                put("name", "${safeName}_Mat")
                put("doubleSided", true)
                put("pbrMetallicRoughness", JSONObject().apply {
                    put("baseColorFactor", JSONArray(listOf(1.0, 1.0, 1.0, 1.0)))
                    put("metallicFactor", 0.08)
                    put("roughnessFactor", 0.58)
                })
            }))
            put("meshes", JSONArray().put(JSONObject().apply {
                put("name", safeName)
                put("primitives", JSONArray().put(JSONObject().apply {
                    put("attributes", JSONObject().apply {
                        put("POSITION", 0)
                        put("NORMAL", 1)
                        put("COLOR_0", 2)
                    })
                    put("indices", 3)
                    put("material", 0)
                    put("mode", 4) // TRIANGLES
                }))
            }))
            put("accessors", JSONArray().apply {
                put(JSONObject().apply {
                    put("bufferView", 0)
                    put("componentType", 5126) // FLOAT
                    put("count", vertCount)
                    put("type", "VEC3")
                    put("min", JSONArray(listOf(minX.toDouble(), minY.toDouble(), minZ.toDouble())))
                    put("max", JSONArray(listOf(maxX.toDouble(), maxY.toDouble(), maxZ.toDouble())))
                })
                put(JSONObject().apply {
                    put("bufferView", 1)
                    put("componentType", 5126)
                    put("count", vertCount)
                    put("type", "VEC3")
                })
                put(JSONObject().apply {
                    put("bufferView", 2)
                    put("componentType", 5126)
                    put("count", vertCount)
                    put("type", "VEC3")
                })
                put(JSONObject().apply {
                    put("bufferView", 3)
                    put("componentType", 5125) // UNSIGNED_INT
                    put("count", idxCount)
                    put("type", "SCALAR")
                })
            })
            put("bufferViews", JSONArray().apply {
                put(JSONObject().put("buffer", 0).put("byteOffset", posOffset).put("byteLength", posBytes).put("target", 34962))
                put(JSONObject().put("buffer", 0).put("byteOffset", normOffset).put("byteLength", normBytes).put("target", 34962))
                put(JSONObject().put("buffer", 0).put("byteOffset", colOffset).put("byteLength", colBytes).put("target", 34962))
                put(JSONObject().put("buffer", 0).put("byteOffset", idxOffset).put("byteLength", idxBytes).put("target", 34963))
            })
            put("buffers", JSONArray().put(bufferObj))
        }

        val outStr = if (embedBase64) json.toString(2) else json.toString()
        return outStr to binBytes
    }

    private fun pad4(size: Int): Int = (4 - (size % 4)) % 4

    private fun srgbToLinear(c: Float): Float {
        return if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055) / 1.055), 2.4).toFloat()
    }
}
