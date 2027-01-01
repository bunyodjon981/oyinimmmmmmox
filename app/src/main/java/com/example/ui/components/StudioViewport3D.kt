package com.example.ui.components

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import com.example.model.Mesh3DData
import com.example.model.ReconstructionStage
import com.example.model.StudioViewMode
import com.example.ui.theme.StudioVoid
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private class IdleCloudData(count: Int) {
    val pos = FloatArray(count * 3)
    val seeds = FloatArray(count)
    val gold = BooleanArray(count)
    val size = count

    init {
        val rng = Random(1337)
        for (i in 0 until count) {
            val u = rng.nextFloat() * 2f - 1f
            val phi = rng.nextFloat() * (2f * PI.toFloat())
            val rad = 0.45f + rng.nextFloat().toDouble().pow(0.58).toFloat() * 2.1f
            val s = sqrt((1f - u * u).coerceAtLeast(0f))
            pos[i * 3] = rad * s * cos(phi)
            pos[i * 3 + 1] = 1.05f + rad * u * 0.56f
            pos[i * 3 + 2] = rad * s * sin(phi)
            seeds[i] = rng.nextFloat()
            gold[i] = rng.nextFloat() < 0.16f
        }
    }
}

private class RenderScratch {
    var projX = FloatArray(0)
    var projY = FloatArray(0)
    var viewZ = FloatArray(0)
    var vertColors = IntArray(0)
    var triOrder = ArrayList<Int>()
    var triDepth = FloatArray(0)
    var triVerts = FloatArray(0)
    var triCols = IntArray(0)
    var wirePts = FloatArray(0)

    fun ensureVertices(n: Int) {
        if (projX.size < n) {
            projX = FloatArray(n)
            projY = FloatArray(n)
            viewZ = FloatArray(n)
            vertColors = IntArray(n)
        }
    }

    fun ensureFaces(f: Int) {
        if (triDepth.size < f) {
            triDepth = FloatArray(f)
            triVerts = FloatArray(f * 6)
            triCols = IntArray(f * 3)
            triOrder = ArrayList(f)
        }
    }

    fun ensureWire(edgeCount: Int) {
        if (wirePts.size < edgeCount * 4) {
            wirePts = FloatArray(edgeCount * 4)
        }
    }
}

/**
 * 100% native Jetpack Compose hardware-accelerated 3D Studio Viewport.
 * Renders real-time point cloud convergence, glowing wireframe sweeping,
 * and smooth Gouraud-shaded 360-degree vertex-colored 3D meshes via Skia drawVertices.
 * Works identically on every Android phone and emulator with zero WebView overhead.
 */
@Composable
fun StudioViewport3D(
    mesh: Mesh3DData?,
    stage: ReconstructionStage,
    stageProgress: Float,
    viewMode: StudioViewMode,
    autoRotate: Boolean,
    resetTrigger: Int,
    modifier: Modifier = Modifier
) {
    var yaw by remember { mutableFloatStateOf(0.42f) }
    var pitch by remember { mutableFloatStateOf(0.22f) }
    var distance by remember { mutableFloatStateOf(5.2f) }
    var isDragging by remember { mutableFloatStateOf(0f) }
    var animTime by remember { mutableLongStateOf(0L) }

    val currentAutoRotate by rememberUpdatedState(autoRotate)
    val currentStage by rememberUpdatedState(stage)
    val currentMesh by rememberUpdatedState(mesh)

    val idleCloud = remember { IdleCloudData(1800) }
    val scratch = remember { RenderScratch() }
    val meshPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
        }
    }
    val wirePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 1.6f
            style = Paint.Style.STROKE
        }
    }
    val ptPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    val floorPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.3f
        }
    }

    LaunchedEffect(resetTrigger, mesh) {
        if (mesh != null) {
            yaw = 0.36f
            pitch = 0.16f
            distance = (mesh.radius * 2.45f).coerceIn(3.8f, 7.6f)
        } else {
            yaw = 0.42f
            pitch = 0.22f
            distance = 5.2f
        }
    }

    // Smooth 60 FPS studio clock
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var lastFrame = start
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastFrame = now
                animTime = now - start
                if (currentAutoRotate && isDragging <= 0f) {
                    val spin = if (currentStage == ReconstructionStage.ANALYZING || currentStage == ReconstructionStage.POINT_CLOUD) 0.58f else 0.34f
                    yaw += spin * dt
                }
            }
        }
    }

    val tSec = animTime / 1_000_000_000f

    Canvas(
        modifier = modifier
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF232A36), Color(0xFF141820), StudioVoid),
                    radius = 1200f
                )
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        val m = currentMesh
                        yaw = 0.36f
                        pitch = 0.16f
                        distance = if (m != null) (m.radius * 2.45f).coerceIn(3.8f, 7.6f) else 5.2f
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    isDragging = 1f
                    yaw -= pan.x * 0.009f
                    pitch = (pitch + pan.y * 0.007f).coerceIn(-0.65f, 1.25f)
                    if (zoom != 1f) {
                        distance = (distance / zoom).coerceIn(2.0f, 10.5f)
                    }
                    isDragging = 0f
                }
            }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val cx = w * 0.5f
        val cy = h * 0.50f
        val focal = min(w, h) * 1.18f

        val targetY = mesh?.centerY ?: 1.0f
        val cosY = cos(yaw); val sinY = sin(yaw)
        val cosP = cos(pitch); val sinP = sin(pitch)

        fun projectPoint(px: Float, py: Float, pz: Float, out: FloatArray): Boolean {
            val dy = py - targetY
            val rx = px * cosY - pz * sinY
            val rz0 = px * sinY + pz * cosY
            val ry = dy * cosP - rz0 * sinP
            val rz = dy * sinP + rz0 * cosP + distance
            if (rz <= 0.18f) return false
            val inv = focal / rz
            out[0] = cx + rx * inv
            out[1] = cy - ry * inv
            out[2] = rz
            return true
        }

        val tmp = FloatArray(3)
        drawIntoCanvas { composeCanvas ->
            val nc: AndroidCanvas = composeCanvas.nativeCanvas

            // 1. Studio Floor Perspective Grid & Contact Shadow Disc
            if (stage != ReconstructionStage.IDLE) {
                val floorAlpha = if (stage == ReconstructionStage.ANALYZING) 48 else 92
                floorPaint.color = AndroidColor.argb(floorAlpha, 56, 189, 248)
                val gridExtent = 3
                for (i in -gridExtent..gridExtent) {
                    val f = i * 0.85f
                    if (projectPoint(f, 0f, -2.55f, tmp)) {
                        val x1 = tmp[0]; val y1 = tmp[1]
                        if (projectPoint(f, 0f, 2.55f, tmp)) {
                            nc.drawLine(x1, y1, tmp[0], tmp[1], floorPaint)
                        }
                    }
                    if (projectPoint(-2.55f, 0f, f, tmp)) {
                        val x1 = tmp[0]; val y1 = tmp[1]
                        if (projectPoint(2.55f, 0f, f, tmp)) {
                            nc.drawLine(x1, y1, tmp[0], tmp[1], floorPaint)
                        }
                    }
                }
                // Soft contact shadow circle beneath object
                if (projectPoint(0f, 0.01f, 0f, tmp)) {
                    val sr = (1.6f * focal / tmp[2]).coerceIn(30f, w * 0.48f)
                    ptPaint.color = AndroidColor.argb(95, 5, 7, 11)
                    nc.drawOval(tmp[0] - sr, tmp[1] - sr * 0.28f, tmp[0] + sr, tmp[1] + sr * 0.28f, ptPaint)
                }
            }

            // 2. IDLE / ANALYZING ambient swirling nebula (matches reference screenshot 1)
            if (mesh == null || stage == ReconstructionStage.IDLE || stage == ReconstructionStage.ANALYZING) {
                val speed = if (stage == ReconstructionStage.ANALYZING) 1.3f else 0.42f
                val alphaBase = if (stage == ReconstructionStage.ANALYZING) 225 else 155
                for (i in 0 until idleCloud.size) {
                    val o = i * 3
                    val s = idleCloud.seeds[i]
                    val swirl = tSec * speed * (0.4f + s * 0.5f)
                    val cs = cos(swirl); val sn = sin(swirl)
                    val ox = idleCloud.pos[o]; val oz = idleCloud.pos[o + 2]
                    val px = ox * cs - oz * sn
                    val pz = ox * sn + oz * cs
                    val py = idleCloud.pos[o + 1] + sin(tSec * 1.4f + s * 22f) * 0.07f
                    if (projectPoint(px, py, pz, tmp)) {
                        val sparkle = 0.65f + 0.35f * sin(tSec * 3.1f + s * 40f)
                        val a = (alphaBase * sparkle * (4.8f / tmp[2]).coerceIn(0.35f, 1.0f)).toInt().coerceIn(0, 255)
                        val rSize = ((2.6f + s * 2.2f) * (4.4f / tmp[2])).coerceIn(1.1f, 4.4f)
                        ptPaint.color = if (idleCloud.gold[i]) {
                            AndroidColor.argb(a, 245, 197, 66)
                        } else {
                            AndroidColor.argb(a, 200, 228, 252)
                        }
                        nc.drawCircle(tmp[0], tmp[1], rSize, ptPaint)
                    }
                }
                return@drawIntoCanvas
            }

            // 3. REAL 3D MESH STAGE RENDERING
            val effectiveStage = if (stage == ReconstructionStage.COMPLETE && viewMode == StudioViewMode.POINT_CLOUD) {
                ReconstructionStage.POINT_CLOUD
            } else {
                stage
            }

            // Normalize per-stage progress (0..1)
            val pcMorph = when (stage) {
                ReconstructionStage.POINT_CLOUD -> ((stageProgress - 0.30f) / 0.26f).coerceIn(0f, 1f)
                else -> 1f
            }
            val wireSweep = when (stage) {
                ReconstructionStage.WIREFRAME -> ((stageProgress - 0.58f) / 0.24f).coerceIn(0f, 1f)
                ReconstructionStage.TEXTURING -> 1f
                else -> 1f
            }
            val colorSweep = when (stage) {
                ReconstructionStage.TEXTURING -> ((stageProgress - 0.82f) / 0.18f).coerceIn(0f, 1f)
                else -> 1f
            }

            // Render Point Cloud (converging points during POINT_CLOUD, overlay during WIREFRAME, or user Point Cloud mode)
            if (effectiveStage == ReconstructionStage.POINT_CLOUD || stage == ReconstructionStage.WIREFRAME) {
                val isFinalCloud = stage == ReconstructionStage.COMPLETE && viewMode == StudioViewMode.POINT_CLOUD
                val alphaFactor = if (stage == ReconstructionStage.WIREFRAME) (1f - wireSweep * 0.55f) else 1f
                for (i in 0 until mesh.cloudCount) {
                    val o = i * 3
                    val s = mesh.cloudSeeds[i]
                    val localM = if (isFinalCloud) 1f else ((pcMorph * 1.38f) - s * 0.38f).coerceIn(0f, 1f)
                    val ease = 1f - (1f - localM) * (1f - localM) * (1f - localM)

                    val ox = mesh.cloudOrigins[o]; val oy = mesh.cloudOrigins[o + 1]; val oz = mesh.cloudOrigins[o + 2]
                    val tx = mesh.cloudTargets[o]; val ty = mesh.cloudTargets[o + 1]; val tz = mesh.cloudTargets[o + 2]

                    val swirlA = tSec * (0.4f + s * 0.35f) * (1f - ease)
                    val cs = cos(swirlA); val sn = sin(swirlA)
                    val sx = ox * cs - oz * sn
                    val sz = ox * sn + oz * cs
                    val sy = oy + sin(tSec * 1.8f + s * 28f) * 0.08f * (1f - ease)

                    val px = sx + (tx - sx) * ease
                    val py = sy + (ty - sy) * ease
                    val pz = sz + (tz - sz) * ease

                    if (projectPoint(px, py, pz, tmp)) {
                        val mc = mesh.cloudColors[i]
                        val colorMix = if (isFinalCloud) 1f else (0.18f + ease * 0.72f)
                        val r = (224 + (AndroidColor.red(mc) - 224) * colorMix).toInt().coerceIn(0, 255)
                        val g = (238 + (AndroidColor.green(mc) - 238) * colorMix).toInt().coerceIn(0, 255)
                        val b = (252 + (AndroidColor.blue(mc) - 252) * colorMix).toInt().coerceIn(0, 255)
                        val a = (238f * alphaFactor * (4.6f / tmp[2]).coerceIn(0.45f, 1.0f)).toInt().coerceIn(0, 255)
                        val ptR = ((2.1f + s * 1.5f) * (4.2f / tmp[2])).coerceIn(1.2f, 3.8f)
                        ptPaint.color = AndroidColor.argb(a, r, g, b)
                        nc.drawCircle(tmp[0], tmp[1], ptR, ptPaint)
                    }
                }
            }

            // Solid / Shaded 3D Mesh Rendering (during WIREFRAME backing, TEXTURING paint sweep, and COMPLETE!)
            val drawMeshFaces = stage == ReconstructionStage.WIREFRAME ||
                stage == ReconstructionStage.TEXTURING ||
                (stage == ReconstructionStage.COMPLETE && viewMode != StudioViewMode.POINT_CLOUD)

            if (drawMeshFaces) {
                val vc = mesh.vertexCount
                val fc = mesh.faceCount
                scratch.ensureVertices(vc)
                scratch.ensureFaces(fc)

                // Key, fill, and rim lighting in world space
                val lkx = 0.48f; val lky = 0.72f; val lkz = 0.50f
                val lfx = -0.68f; val lfy = 0.25f; val lfz = -0.45f

                // Transform camera vector for specular / Fresnel rim
                val camX = -sinY * cosP * distance
                val camY = targetY + sinP * distance
                val camZ = cosY * cosP * distance

                val sweepWorldY = when (stage) {
                    ReconstructionStage.WIREFRAME -> mesh.minY + (mesh.maxY - mesh.minY + 0.12f) * wireSweep
                    ReconstructionStage.TEXTURING -> mesh.minY + (mesh.maxY - mesh.minY + 0.12f) * colorSweep
                    else -> Float.POSITIVE_INFINITY
                }

                for (v in 0 until vc) {
                    val o = v * 3
                    val px = mesh.positions[o]
                    val py = mesh.positions[o + 1]
                    val pz = mesh.positions[o + 2]

                    val dy = py - targetY
                    val rx = px * cosY - pz * sinY
                    val rz0 = px * sinY + pz * cosY
                    val ry = dy * cosP - rz0 * sinP
                    val rz = (dy * sinP + rz0 * cosP + distance).coerceAtLeast(0.2f)
                    val inv = focal / rz
                    scratch.projX[v] = cx + rx * inv
                    scratch.projY[v] = cy - ry * inv
                    scratch.viewZ[v] = rz

                    // World-space normal lighting
                    val nx = mesh.normals[o]; val ny = mesh.normals[o + 1]; val nz = mesh.normals[o + 2]
                    val ndlK = max(0f, nx * lkx + ny * lky + nz * lkz)
                    val ndlF = max(0f, nx * lfx + ny * lfy + nz * lfz)
                    val hemi = ny * 0.5f + 0.5f

                    var vx = camX - px; var vy = camY - py; var vz = camZ - pz
                    val vLen = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1e-4f)
                    vx /= vLen; vy /= vLen; vz /= vLen

                    // Halfway vector for Blinn-Phong specular
                    var hx = lkx + vx; var hy = lky + vy; var hz = lkz + vz
                    val hLen = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-4f)
                    hx /= hLen; hy /= hLen; hz /= hLen
                    val ndh = max(0f, nx * hx + ny * hy + nz * hz)
                    val ndv = max(0f, abs(nx * vx + ny * vy + nz * vz))
                    val rim = (1f - ndv).pow(2.4f)

                    val rawC = mesh.colors[v]
                    val rr = AndroidColor.red(rawC) / 255f
                    val gg = AndroidColor.green(rawC) / 255f
                    val bb = AndroidColor.blue(rawC) / 255f

                    val outColor = when {
                        stage == ReconstructionStage.WIREFRAME ||
                            (stage == ReconstructionStage.COMPLETE && viewMode == StudioViewMode.WIREFRAME) ->
                            AndroidColor.argb(175, 16, 26, 40)

                        stage == ReconstructionStage.TEXTURING && py > sweepWorldY -> {
                            // Unpainted clay waiting for the color laser sweep
                            val shade = (0.34f + ndlK * 0.56f + ndlF * 0.16f + rim * 0.18f).coerceIn(0f, 1.1f)
                            AndroidColor.rgb(
                                (192f * shade).toInt().coerceIn(0, 255),
                                (198f * shade).toInt().coerceIn(0, 255),
                                (208f * shade).toInt().coerceIn(0, 255)
                            )
                        }

                        viewMode == StudioViewMode.NORMAL && stage == ReconstructionStage.COMPLETE ->
                            AndroidColor.rgb(
                                ((nx * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255),
                                ((ny * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255),
                                ((nz * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255)
                            )

                        viewMode == StudioViewMode.METALLIC && stage == ReconstructionStage.COMPLETE -> {
                            val spec = ndh.pow(24f) * 0.85f
                            val env = 0.22f + hemi * 0.52f + ndlK * 0.35f + spec + rim * 0.32f
                            AndroidColor.rgb(
                                ((0.72f + rr * 0.28f) * env * 255f).toInt().coerceIn(0, 255),
                                ((0.78f + gg * 0.22f) * env * 255f).toInt().coerceIn(0, 255),
                                ((0.86f + bb * 0.14f) * env * 255f).toInt().coerceIn(0, 255)
                            )
                        }

                        viewMode == StudioViewMode.CLAY && stage == ReconstructionStage.COMPLETE -> {
                            val shade = (0.30f + ndlK * 0.58f + ndlF * 0.20f + hemi * 0.12f).coerceIn(0f, 1.05f)
                            AndroidColor.rgb(
                                (206f * shade).toInt().coerceIn(0, 255),
                                (202f * shade).toInt().coerceIn(0, 255),
                                (196f * shade).toInt().coerceIn(0, 255)
                            )
                        }

                        viewMode == StudioViewMode.WARM_MATCAP && stage == ReconstructionStage.COMPLETE -> {
                            val spec = ndh.pow(18f) * 0.65f
                            val lum = 0.26f + ndlK * 0.58f + hemi * 0.20f + spec + rim * 0.30f
                            AndroidColor.rgb(
                                ((0.96f * lum + rr * 0.18f) * 255f).toInt().coerceIn(0, 255),
                                ((0.72f * lum + gg * 0.14f) * 255f).toInt().coerceIn(0, 255),
                                ((0.30f * lum + bb * 0.10f) * 255f).toInt().coerceIn(0, 255)
                            )
                        }

                        else -> {
                            // Rich Solid PBR Photo Color Shading
                            val spec = ndh.pow(16f) * 0.26f
                            val light = 0.42f + ndlK * 0.58f + ndlF * 0.22f + hemi * 0.14f
                            val outR = rr * light + spec + rim * 0.08f
                            val outG = gg * light + spec + rim * 0.19f
                            val outB = bb * light + spec + rim * 0.26f
                            AndroidColor.rgb(
                                (outR * 255f).toInt().coerceIn(0, 255),
                                (outG * 255f).toInt().coerceIn(0, 255),
                                (outB * 255f).toInt().coerceIn(0, 255)
                            )
                        }
                    }
                    scratch.vertColors[v] = outColor
                }

                // Collect visible triangles and sort back-to-front (painter's depth sort)
                val order = scratch.triOrder
                order.clear()
                for (f in 0 until fc) {
                    val i0 = mesh.indices[f * 3]
                    val i1 = mesh.indices[f * 3 + 1]
                    val i2 = mesh.indices[f * 3 + 2]
                    if (stage == ReconstructionStage.WIREFRAME) {
                        val avgY = (mesh.positions[i0 * 3 + 1] + mesh.positions[i1 * 3 + 1] + mesh.positions[i2 * 3 + 1]) / 3f
                        if (avgY > sweepWorldY) continue
                    }
                    scratch.triDepth[f] = (scratch.viewZ[i0] + scratch.viewZ[i1] + scratch.viewZ[i2])
                    order.add(f)
                }
                order.sortByDescending { scratch.triDepth[it] }

                val visCount = order.size
                if (visCount > 0) {
                    val verts = scratch.triVerts
                    val cols = scratch.triCols
                    for (k in 0 until visCount) {
                        val f = order[k]
                        val i0 = mesh.indices[f * 3]
                        val i1 = mesh.indices[f * 3 + 1]
                        val i2 = mesh.indices[f * 3 + 2]
                        val vo = k * 6
                        verts[vo] = scratch.projX[i0]; verts[vo + 1] = scratch.projY[i0]
                        verts[vo + 2] = scratch.projX[i1]; verts[vo + 3] = scratch.projY[i1]
                        verts[vo + 4] = scratch.projX[i2]; verts[vo + 5] = scratch.projY[i2]
                        val co = k * 3
                        cols[co] = scratch.vertColors[i0]
                        cols[co + 1] = scratch.vertColors[i1]
                        cols[co + 2] = scratch.vertColors[i2]
                    }
                    // ONE ultra-fast Skia draw call with smooth Gouraud per-vertex interpolation!
                    nc.drawVertices(
                        AndroidCanvas.VertexMode.TRIANGLES,
                        visCount * 6,
                        verts,
                        0,
                        null,
                        0,
                        cols,
                        0,
                        null,
                        0,
                        0,
                        meshPaint
                    )
                }

                // Glowing cyan wireframe overlay (WIREFRAME stage, TEXTURING edge fade, or Wireframe mode)
                val showWire = stage == ReconstructionStage.WIREFRAME ||
                    stage == ReconstructionStage.TEXTURING ||
                    (stage == ReconstructionStage.COMPLETE && viewMode == StudioViewMode.WIREFRAME)
                if (showWire) {
                    val edgeCount = mesh.wireEdges.size / 2
                    scratch.ensureWire(edgeCount)
                    val wireAlpha = when (stage) {
                        ReconstructionStage.WIREFRAME -> 195
                        ReconstructionStage.TEXTURING -> ((1f - colorSweep) * 145f).toInt().coerceIn(0, 145)
                        else -> 175
                    }
                    wirePaint.color = AndroidColor.argb(wireAlpha, 56, 189, 248)
                    val pts = scratch.wirePts
                    var outIdx = 0
                    val maxEdgeY = if (stage == ReconstructionStage.WIREFRAME) sweepWorldY + 0.08f else Float.POSITIVE_INFINITY
                    for (e in 0 until edgeCount) {
                        val a = mesh.wireEdges[e * 2]
                        val b = mesh.wireEdges[e * 2 + 1]
                        if (stage == ReconstructionStage.WIREFRAME) {
                            if (mesh.positions[a * 3 + 1] > maxEdgeY && mesh.positions[b * 3 + 1] > maxEdgeY) continue
                        }
                        pts[outIdx++] = scratch.projX[a]
                        pts[outIdx++] = scratch.projY[a]
                        pts[outIdx++] = scratch.projX[b]
                        pts[outIdx++] = scratch.projY[b]
                    }
                    if (outIdx > 0) {
                        nc.drawLines(pts, 0, outIdx, wirePaint)
                    }
                }
            }
        }
    }
}
