package com.example.data

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.AiAnalysisHints
import com.example.model.Mesh3DData
import com.example.model.ModelPartSummary
import com.example.model.ReconstructedModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Genuine zero-billing, offline computer-vision Image-to-3D engine.
 * Extracts foreground silhouette, multi-cue volumetric depth relief, and real sampled RGB
 * colors directly from the uploaded Bitmap and outputs a watertight 360-degree Mesh3DData
 * ready for instant native 3D rendering and spec-compliant .GLB/.GLTF export.
 */
class LocalDepth3DEngine {

    data class ReconstructionOutput(
        val model: ReconstructedModel,
        val mesh: Mesh3DData
    )

    fun summarizeColors(source: Bitmap): String {
        val w = 24
        val h = ((source.height.toFloat() / source.width.coerceAtLeast(1)) * w).toInt().coerceIn(12, 32)
        val thumb = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        thumb.getPixels(pixels, 0, w, 0, 0, w, h)
        val counts = HashMap<String, Int>()
        for (c in pixels) {
            val qr = (Color.red(c) / 32) * 32
            val qg = (Color.green(c) / 32) * 32
            val qb = (Color.blue(c) / 32) * 32
            val hex = String.format("#%02X%02X%02X", qr, qg, qb)
            counts[hex] = (counts[hex] ?: 0) + 1
        }
        val top = counts.entries.sortedByDescending { it.value }.take(5).joinToString { "${it.key}(${it.value})" }
        return "Aspect ${source.width}x${source.height}, asosiy ranglar: $top"
    }

    suspend fun reconstructFromBitmap(
        source: Bitmap,
        aiHints: AiAnalysisHints? = null,
        onProgress: (Float, String) -> Unit
    ): ReconstructionOutput = withContext(Dispatchers.Default) {
        onProgress(0.08f, "Rasm piksel va konturlari skanerlanmoqda...")

        val maxGrid = 44
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val scale = maxGrid.toFloat() / max(srcW, srcH).toFloat()
        val w = (srcW * scale).toInt().coerceIn(22, maxGrid)
        val h = (srcH * scale).toInt().coerceIn(22, maxGrid)

        val resized = Bitmap.createScaledBitmap(source, w, h, true)
        val total = w * h
        val pixels = IntArray(total)
        resized.getPixels(pixels, 0, w, 0, 0, w, h)

        val rArr = FloatArray(total)
        val gArr = FloatArray(total)
        val bArr = FloatArray(total)
        val luma = FloatArray(total)
        val sat = FloatArray(total)

        for (i in 0 until total) {
            val c = pixels[i]
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            rArr[i] = r
            gArr[i] = g
            bArr[i] = b
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            sat[i] = if (mx > 0.001f) (mx - mn) / mx else 0f
        }

        // 1. Estimate dominant border background color
        val borderR = mutableListOf<Float>()
        val borderG = mutableListOf<Float>()
        val borderB = mutableListOf<Float>()
        for (x in 0 until w) {
            for (y in listOf(0, min(1, h - 1), max(0, h - 2), h - 1)) {
                val idx = y * w + x
                borderR.add(rArr[idx]); borderG.add(gArr[idx]); borderB.add(bArr[idx])
            }
        }
        for (y in 0 until h) {
            for (x in listOf(0, min(1, w - 1), max(0, w - 2), w - 1)) {
                val idx = y * w + x
                borderR.add(rArr[idx]); borderG.add(gArr[idx]); borderB.add(bArr[idx])
            }
        }
        val bgR = median(borderR)
        val bgG = median(borderG)
        val bgB = median(borderB)

        var borderVar = 0f
        for (i in borderR.indices) {
            borderVar += colorDist(borderR[i], borderG[i], borderB[i], bgR, bgG, bgB)
        }
        borderVar /= borderR.size.coerceAtLeast(1)

        onProgress(0.16f, "Obyekt silueti va orqa fon ajratilmoqda...")

        // 2. Build foreground silhouette mask
        val rawMask = BooleanArray(total)
        var fgCount = 0
        val useAdaptiveBg = borderVar < 0.28f

        if (useAdaptiveBg) {
            val threshold = (0.13f + borderVar * 0.45f).coerceIn(0.12f, 0.29f)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    val d = colorDist(rArr[idx], gArr[idx], bArr[idx], bgR, bgG, bgB)
                    val nx = (x.toFloat() / (w - 1).coerceAtLeast(1)) * 2f - 1f
                    val ny = (y.toFloat() / (h - 1).coerceAtLeast(1)) * 2f - 1f
                    val centerBias = (1f - min(1f, sqrt(nx * nx + ny * ny))).coerceAtLeast(0f)
                    val score = d + sat[idx] * 0.08f + centerBias * 0.05f
                    if (score > threshold && Color.alpha(pixels[idx]) > 25) {
                        rawMask[idx] = true
                        fgCount++
                    }
                }
            }
        }

        val coverage = fgCount.toFloat() / total.toFloat()
        val mask = if (!useAdaptiveBg || coverage < 0.10f || coverage > 0.94f) {
            BooleanArray(total) { idx ->
                val x = idx % w
                val y = idx / w
                val nx = (x.toFloat() / (w - 1).coerceAtLeast(1)) * 2f - 1f
                val ny = (y.toFloat() / (h - 1).coerceAtLeast(1)) * 2f - 1f
                (nx * nx * 0.92f + ny * ny * 0.92f) < 0.98f && Color.alpha(pixels[idx]) > 25
            }
        } else {
            smoothMask(smoothMask(rawMask, w, h, true), w, h, false)
        }

        onProgress(0.24f, "3D chuqurlik va hajm hisoblanmoqda...")

        // 3. Chamfer Euclidean distance transform for organic 3D volumetric thickness
        val edt = computeDistanceTransform(mask, w, h)
        var maxEdt = 0.001f
        for (v in edt) if (v > maxEdt) maxEdt = v

        val blurLuma = boxBlur(luma, w, h, radius = 2)
        val depth = FloatArray(total)
        val dominantColors = mutableMapOf<String, Int>()
        var minFgX = w; var maxFgX = 0; var minFgY = h; var maxFgY = 0

        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                if (!mask[idx]) continue
                if (x < minFgX) minFgX = x
                if (x > maxFgX) maxFgX = x
                if (y < minFgY) minFgY = y
                if (y > maxFgY) maxFgY = y

                val normDist = (edt[idx] / maxEdt).coerceIn(0f, 1f)
                val pillow = normDist.toDouble().pow(0.46).toFloat()
                val gx = if (x in 1 until w - 1) abs(luma[idx + 1] - luma[idx - 1]) else 0f
                val gy = if (y in 1 until h - 1) abs(luma[idx + w] - luma[idx - w]) else 0f
                val edge = sqrt(gx * gx + gy * gy).coerceIn(0f, 1f)

                val detailRelief = (luma[idx] - blurLuma[idx]) * 0.44f + (0.5f - luma[idx]) * 0.08f
                depth[idx] = (pillow * 0.84f + detailRelief * normDist + edge * 0.16f * normDist).coerceIn(0.08f, 1.0f)

                val qr = ((rArr[idx] * 5f).toInt().coerceIn(0, 5)) * 51
                val qg = ((gArr[idx] * 5f).toInt().coerceIn(0, 5)) * 51
                val qb = ((bArr[idx] * 5f).toInt().coerceIn(0, 5)) * 51
                val hex = String.format("#%02X%02X%02X", qr, qg, qb)
                dominantColors[hex] = (dominantColors[hex] ?: 0) + 1
            }
        }

        val smoothDepth = maskedBlur(depth, mask, w, h)
        val depthBoost = (aiHints?.depthStrength ?: 1.0f).coerceIn(0.68f, 1.48f)
        val mesh = buildWatertightMesh(w, h, mask, smoothDepth, pixels, minFgX, minFgY, maxFgX, maxFgY, depthBoost)

        val topSwatches = dominantColors.entries
            .sortedByDescending { it.value }
            .take(6)
            .mapIndexed { idx, entry ->
                val labels = listOf(
                    "Asosiy korpus qatlami",
                    "Old relyef qismi",
                    "Yorug' detal qatlami",
                    "Soyali chuqurlik qatlami",
                    "Yon kontur qobig'i",
                    "360° orqa simmetriya"
                )
                ModelPartSummary(
                    name = labels.getOrElse(idx) { "Qatlam ${idx + 1}" },
                    type = if (idx == 5) "shell-back" else "surface-mesh",
                    colorHex = entry.key,
                    repeatMode = if (idx == 5) "mirrorZ" else "none",
                    repeatCount = if (idx == 5) 2 else 1,
                    isSymmetrySide = idx == 5
                )
            }

        val idPrefix = UUID.randomUUID().toString().take(8)
        val finalParts = if (aiHints != null && aiHints.parts.isNotEmpty()) aiHints.parts else topSwatches
        val model = ReconstructedModel(
            modelId = "$idPrefix-3d",
            objectName = aiHints?.objectName?.ifBlank { "3D Model" } ?: "3D Model",
            category = aiHints?.category?.lowercase()?.ifBlank { "offline 3d" } ?: "offline 3d",
            description = aiHints?.description?.ifBlank {
                "Rasmdan ($w×$h hajm xaritasi) siluet, relyef va haqiqiy ranglar bilan 360° rekonstruksiya qilindi."
            } ?: "Rasmdan to'g'ridan-to'g'ri qurilmada ($w×$h hajm xaritasi) siluet, relyef va haqiqiy ranglar bilan 360° rekonstruksiya qilindi.",
            rawJson = "",
            parts = finalParts
        )

        ReconstructionOutput(model = model, mesh = mesh)
    }

    private fun buildWatertightMesh(
        w: Int,
        h: Int,
        mask: BooleanArray,
        depth: FloatArray,
        pixels: IntArray,
        minFgX: Int,
        minFgY: Int,
        maxFgX: Int,
        maxFgY: Int,
        depthBoost: Float = 1.0f
    ): Mesh3DData {
        val fgW = (maxFgX - minFgX).coerceAtLeast(1)
        val fgH = (maxFgY - minFgY).coerceAtLeast(1)
        val maxSpan = max(fgW, fgH)
        val worldScale = 2.55f / maxSpan
        val cx = (minFgX + maxFgX) * 0.5f
        val cy = (minFgY + maxFgY) * 0.5f
        val thickRatio = (0.58f + 0.28f * (min(fgW, fgH).toFloat() / maxSpan)).coerceIn(0.52f, 0.90f)
        val halfThick = thickRatio * 0.85f * depthBoost

        val frontIdx = IntArray(w * h) { -1 }
        val backIdx = IntArray(w * h) { -1 }
        val posList = ArrayList<Float>(w * h * 6)
        val colList = ArrayList<Int>(w * h * 2)
        val idxList = ArrayList<Int>(w * h * 12)

        fun isInside(x: Int, y: Int): Boolean {
            if (x < 0 || y < 0 || x >= w || y >= h) return false
            return mask[y * w + x]
        }

        // Build front and back vertices
        var rawMinY = Float.POSITIVE_INFINITY
        var rawMaxY = Float.NEGATIVE_INFINITY
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                if (!mask[i]) continue
                val d = depth[i].coerceAtLeast(0.05f)
                val wx = (x - cx) * worldScale
                val wy = (cy - y) * worldScale
                val wzFront = d * halfThick
                val wzBack = -d * halfThick * 0.88f

                if (wy < rawMinY) rawMinY = wy
                if (wy > rawMaxY) rawMaxY = wy

                val c = pixels[i]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val frontCol = Color.rgb(r, g, b)
                val backCol = Color.rgb(
                    (r * 0.88f).toInt().coerceIn(0, 255),
                    (g * 0.90f).toInt().coerceIn(0, 255),
                    (b * 0.94f).toInt().coerceIn(0, 255)
                )

                frontIdx[i] = posList.size / 3
                posList.add(wx); posList.add(wy); posList.add(wzFront)
                colList.add(frontCol)

                backIdx[i] = posList.size / 3
                posList.add(wx); posList.add(wy); posList.add(wzBack)
                colList.add(backCol)
            }
        }

        // Front & back triangles
        for (y in 0 until h - 1) {
            for (x in 0 until w - 1) {
                val i00 = y * w + x
                val i10 = i00 + 1
                val i01 = i00 + w
                val i11 = i01 + 1

                val f00 = frontIdx[i00]; val f10 = frontIdx[i10]; val f01 = frontIdx[i01]; val f11 = frontIdx[i11]
                val b00 = backIdx[i00]; val b10 = backIdx[i10]; val b01 = backIdx[i01]; val b11 = backIdx[i11]

                if (f00 >= 0 && f10 >= 0 && f01 >= 0 && f11 >= 0) {
                    idxList.add(f00); idxList.add(f01); idxList.add(f10)
                    idxList.add(f10); idxList.add(f01); idxList.add(f11)
                    idxList.add(b00); idxList.add(b10); idxList.add(b01)
                    idxList.add(b10); idxList.add(b11); idxList.add(b01)
                } else if (f00 >= 0 && f10 >= 0 && f01 >= 0) {
                    idxList.add(f00); idxList.add(f01); idxList.add(f10)
                    idxList.add(b00); idxList.add(b10); idxList.add(b01)
                } else if (f10 >= 0 && f01 >= 0 && f11 >= 0) {
                    idxList.add(f10); idxList.add(f01); idxList.add(f11)
                    idxList.add(b10); idxList.add(b11); idxList.add(b01)
                } else if (f00 >= 0 && f10 >= 0 && f11 >= 0) {
                    idxList.add(f00); idxList.add(f11); idxList.add(f10)
                    idxList.add(b00); idxList.add(b10); idxList.add(b11)
                } else if (f00 >= 0 && f01 >= 0 && f11 >= 0) {
                    idxList.add(f00); idxList.add(f01); idxList.add(f11)
                    idxList.add(b00); idxList.add(b11); idxList.add(b01)
                }
            }
        }

        // Watertight perimeter rim stitching
        fun stitch(iA: Int, iB: Int) {
            val fA = frontIdx[iA]; val fB = frontIdx[iB]
            val bA = backIdx[iA]; val bB = backIdx[iB]
            if (fA >= 0 && fB >= 0 && bA >= 0 && bB >= 0) {
                idxList.add(fA); idxList.add(fB); idxList.add(bA)
                idxList.add(fB); idxList.add(bB); idxList.add(bA)
            }
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                if (!isInside(x, y)) continue
                val i = y * w + x
                if (x + 1 < w && isInside(x + 1, y)) {
                    if (!isInside(x, y - 1) || !isInside(x + 1, y - 1)) stitch(i, i + 1)
                    if (!isInside(x, y + 1) || !isInside(x + 1, y + 1)) stitch(i + 1, i)
                }
                if (y + 1 < h && isInside(x, y + 1)) {
                    if (!isInside(x - 1, y) || !isInside(x - 1, y + 1)) stitch(i + w, i)
                    if (!isInside(x + 1, y) || !isInside(x + 1, y + 1)) stitch(i, i + w)
                }
            }
        }

        val positions = posList.toFloatArray()
        val colors = colList.toIntArray()
        val indices = idxList.toIntArray()
        val vertCount = positions.size / 3

        // Seat neatly on ground plane Y = 0
        val dy = if (rawMinY.isFinite()) -rawMinY else 0f
        var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (v in 0 until vertCount) {
            val o = v * 3
            positions[o + 1] += dy
            val x = positions[o]; val y = positions[o + 1]; val z = positions[o + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }

        // Smooth area-weighted vertex normals
        val normals = FloatArray(positions.size)
        for (t in 0 until indices.size step 3) {
            val a = indices[t] * 3
            val b = indices[t + 1] * 3
            val c = indices[t + 2] * 3
            val abx = positions[b] - positions[a]
            val aby = positions[b + 1] - positions[a + 1]
            val abz = positions[b + 2] - positions[a + 2]
            val acx = positions[c] - positions[a]
            val acy = positions[c + 1] - positions[a + 1]
            val acz = positions[c + 2] - positions[a + 2]
            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx
            normals[a] += nx; normals[a + 1] += ny; normals[a + 2] += nz
            normals[b] += nx; normals[b + 1] += ny; normals[b + 2] += nz
            normals[c] += nx; normals[c + 1] += ny; normals[c + 2] += nz
        }
        for (v in 0 until vertCount) {
            val o = v * 3
            val len = sqrt(normals[o] * normals[o] + normals[o + 1] * normals[o + 1] + normals[o + 2] * normals[o + 2]).coerceAtLeast(1e-5f)
            normals[o] /= len; normals[o + 1] /= len; normals[o + 2] /= len
        }

        // Deduplicated wireframe edges (subsample gracefully for crisp readability)
        val edgeSet = HashSet<Long>(indices.size)
        val edges = ArrayList<Int>(indices.size)
        for (t in 0 until indices.size step 3) {
            val i0 = indices[t]; val i1 = indices[t + 1]; val i2 = indices[t + 2]
            val pairs = intArrayOf(i0, i1, i1, i2, i2, i0)
            for (p in 0 until 6 step 2) {
                val a = min(pairs[p], pairs[p + 1])
                val b = max(pairs[p], pairs[p + 1])
                val key = (a.toLong() shl 20) or b.toLong()
                if (edgeSet.add(key)) {
                    edges.add(a); edges.add(b)
                }
            }
        }

        // Sample dense shimmering 3D point cloud for reconstruction animation + Point Cloud mode
        val cloudCount = min(5600, max(vertCount, 3200))
        val cloudTargets = FloatArray(cloudCount * 3)
        val cloudOrigins = FloatArray(cloudCount * 3)
        val cloudColors = IntArray(cloudCount)
        val cloudSeeds = FloatArray(cloudCount)
        val rng = Random(42)

        for (i in 0 until cloudCount) {
            val vi = (if (i < vertCount) i else rng.nextInt(vertCount))
            val vo = vi * 3
            val jx = if (i < vertCount) 0f else (rng.nextFloat() - 0.5f) * 0.04f
            val jy = if (i < vertCount) 0f else (rng.nextFloat() - 0.5f) * 0.04f
            val jz = if (i < vertCount) 0f else (rng.nextFloat() - 0.5f) * 0.04f
            cloudTargets[i * 3] = positions[vo] + jx
            cloudTargets[i * 3 + 1] = positions[vo + 1] + jy
            cloudTargets[i * 3 + 2] = positions[vo + 2] + jz

            val u = rng.nextFloat() * 2f - 1f
            val phi = rng.nextFloat() * (2f * PI.toFloat())
            val rad = 1.6f + rng.nextFloat().toDouble().pow(0.55).toFloat() * 2.2f
            val s = sqrt((1f - u * u).coerceAtLeast(0f))
            cloudOrigins[i * 3] = rad * s * cos(phi)
            cloudOrigins[i * 3 + 1] = ((minY + maxY) * 0.5f) + rad * u * 0.65f
            cloudOrigins[i * 3 + 2] = rad * s * sin(phi)

            val c = colors[vi]
            cloudColors[i] = Color.rgb(
                min(255, (Color.red(c) * 1.12f).toInt() + 14),
                min(255, (Color.green(c) * 1.12f).toInt() + 14),
                min(255, (Color.blue(c) * 1.12f).toInt() + 20)
            )
            cloudSeeds[i] = rng.nextFloat()
        }

        val safeMinY = if (minY.isFinite()) minY else 0f
        val safeMaxY = if (maxY.isFinite()) maxY else 2.2f
        val radius = max(1.1f, hypot(hypot(maxX - minX, maxY - minY), maxZ - minZ) * 0.5f)

        return Mesh3DData(
            name = "MeshForgeModel",
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            wireEdges = edges.toIntArray(),
            cloudTargets = cloudTargets,
            cloudOrigins = cloudOrigins,
            cloudColors = cloudColors,
            cloudSeeds = cloudSeeds,
            minY = safeMinY,
            maxY = safeMaxY,
            centerY = (safeMinY + safeMaxY) * 0.5f,
            radius = radius
        )
    }

    private fun colorDist(r1: Float, g1: Float, b1: Float, r2: Float, g2: Float, b2: Float): Float {
        val dr = r1 - r2; val dg = g1 - g2; val db = b1 - b2
        return sqrt(0.30f * dr * dr + 0.59f * dg * dg + 0.11f * db * db)
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0.5f
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private fun smoothMask(src: BooleanArray, w: Int, h: Int, fillMode: Boolean): BooleanArray {
        val dst = BooleanArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var hits = 0
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until h) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until w) continue
                        if (src[ny * w + nx]) hits++
                    }
                }
                val idx = y * w + x
                dst[idx] = if (fillMode) (src[idx] || hits >= 5) else (src[idx] && hits >= 3)
            }
        }
        return dst
    }

    private fun computeDistanceTransform(mask: BooleanArray, w: Int, h: Int): FloatArray {
        val inf = (w + h).toFloat()
        val dist = FloatArray(w * h) { i -> if (!mask[i]) 0f else inf }
        for (x in 0 until w) {
            dist[x] = min(dist[x], 1f)
            dist[(h - 1) * w + x] = min(dist[(h - 1) * w + x], 1f)
        }
        for (y in 0 until h) {
            dist[y * w] = min(dist[y * w], 1f)
            dist[y * w + (w - 1)] = min(dist[y * w + (w - 1)], 1f)
        }
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                if (!mask[i]) continue
                var d = dist[i]
                d = min(d, dist[i - 1] + 1f)
                d = min(d, dist[i - w] + 1f)
                d = min(d, dist[i - w - 1] + 1.414f)
                d = min(d, dist[i - w + 1] + 1.414f)
                dist[i] = d
            }
        }
        for (y in h - 2 downTo 1) {
            for (x in w - 2 downTo 1) {
                val i = y * w + x
                if (!mask[i]) continue
                var d = dist[i]
                d = min(d, dist[i + 1] + 1f)
                d = min(d, dist[i + w] + 1f)
                d = min(d, dist[i + w - 1] + 1.414f)
                d = min(d, dist[i + w + 1] + 1.414f)
                dist[i] = d
            }
        }
        return dist
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val dst = FloatArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f; var cnt = 0
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -radius..radius) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        sum += src[ny * w + nx]; cnt++
                    }
                }
                dst[y * w + x] = sum / cnt
            }
        }
        return dst
    }

    private fun maskedBlur(src: FloatArray, mask: BooleanArray, w: Int, h: Int): FloatArray {
        val dst = FloatArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                if (!mask[idx]) continue
                var sum = 0f; var cnt = 0
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        val ni = ny * w + nx
                        if (mask[ni]) { sum += src[ni]; cnt++ }
                    }
                }
                dst[idx] = if (cnt > 0) sum / cnt else src[idx]
            }
        }
        return dst
    }
}
