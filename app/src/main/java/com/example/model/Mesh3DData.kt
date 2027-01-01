package com.example.model

/**
 * Watertight 360-degree vertex-colored 3D triangle mesh + point cloud data
 * generated directly from a photo on-device.
 */
data class Mesh3DData(
    val name: String,
    val positions: FloatArray,      // 3 floats per vertex (x, y, z), Y-up, seated on Y=0
    val normals: FloatArray,        // 3 floats per vertex (nx, ny, nz)
    val colors: IntArray,           // 1 ARGB int per vertex
    val indices: IntArray,          // 3 ints per triangle
    val wireEdges: IntArray,        // 2 ints per unique wireframe segment
    val cloudTargets: FloatArray,   // 3 floats per particle
    val cloudOrigins: FloatArray,   // 3 floats per particle
    val cloudColors: IntArray,      // 1 ARGB int per particle
    val cloudSeeds: FloatArray,     // 1 float (0..1) per particle
    val minY: Float,
    val maxY: Float,
    val centerY: Float,
    val radius: Float
) {
    val vertexCount: Int get() = positions.size / 3
    val faceCount: Int get() = indices.size / 3
    val cloudCount: Int get() = cloudSeeds.size
}
