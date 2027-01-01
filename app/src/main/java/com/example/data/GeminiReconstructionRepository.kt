package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.example.model.ModelPartSummary
import com.example.model.ReconstructedModel
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val TAG = "Gemini3DRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private val SYSTEM_INSTRUCTION_TEXT = """
You are a senior 3D computational artist and photogrammetry reconstruction engine.
Given a single photograph, reconstruct the primary subject as a richly detailed, accurately proportioned, color-matched 3D scene composed of geometric primitives so a real-time WebGL PBR renderer can build a complete 360-degree model and export it to .GLB/.GLTF.

CRITICAL GEOMETRY RULES:
1. Coordinate system: Right-handed Y-up. Ground plane is Y = 0. Center the main subject horizontally at X = 0, Z = 0. Total height typically 1.8 to 3.4 units; footprint width/depth typically within [-2.4, 2.4].
2. Every primitive's `position` is the CENTER of that primitive (except `dome` and `lathe` which have their base at local Y=0 if easier—actually treat ALL primitives as centered vertically around their local origin for predictability, so place base slabs carefully: a slab of height sy=0.2 resting on ground has position.y = 0.1).
3. Primitive `type` meanings:
   - "box": centered unit cube scaled by [sx, sy, sz]
   - "cylinder": centered vertical cylinder of diameter sx/sz (radius 0.5*sx, 0.5*sz) and height sy
   - "sphere": centered ellipsoid scaled by [sx, sy, sz]
   - "cone": centered vertical cone (radius 0.5*sx bottom, tip at +0.5*sy)
   - "torus": centered ring lying in XZ horizontal plane (use rotation=[90,0,0] for vertical wheel/arch!). Major diameter ~sx, tube thickness controlled by sy (0.08..0.35 of sx).
   - "dome": hemisphere centered horizontally, flat base at -0.5*sy, apex at +0.5*sy, radius 0.5*sx. Supports `ribCount` (e.g., 24 or 32 for fluted architectural domes like mosques/capitols; 0 for smooth!).
   - "lathe": revolved vertical profile from `profile` array of [radiusRatio, heightRatio] pairs (radiusRatio 0..1 scaled by 0.5*sx, heightRatio -0.5..0.5 scaled by sy). Great for vases, finials, minarets, chess pieces, columns, lamps, tires, domes with onion curve, car bodies.
   - "extrude": arched/beveled architectural or mechanical slab scaled by [sx, sy, sz], useful for arched doors, window recesses, wings, roofs, spoilers, armrests.
4. `repeat` multiplier creates crisp high-detail symmetry with minimal JSON:
   - mode="ring": duplicates the part `count` times (4..36) evenly in a circle of `radius` around world Y axis (offset from [0, position.y, 0]), auto-facing outward. AMAZING for colonnades, pillars, balusters, arches, windows, fence posts, gear teeth, spokes, petals!
   - mode="linear": duplicates `count` times (2..16) starting at `position` with step `[stepX, stepY, stepZ]`. Great for steps, stairs, ribs, balconies, windows along a wall, slats.
   - mode="mirrorX": places the part at [+x, y, z] and mirrored [-x, y, z] (wheels, headlights, mirrors, armrests, wings, ears, side walls).
   - mode="mirrorZ": places the part at [x, y, +z] and mirrored [x, y, -z] (front/back symmetry).
   - mode="none": single instance.
5. OCCLUDED BACK & SIDE RECONSTRUCTION:
   - Never leave a flat hollow back! Always reconstruct rear walls, side panels, rear wheels, back legs, symmetrical colonnades, rear windows, and roof/base caps so rotating 360° shows a solid, believable object.
   - Set `symmetrySide: true` on parts inferred for unseen sides/backs.
6. MATERIALS & COLORS:
   - Sample TRUE hex colors directly from the image (e.g. turquoise dome #2BB5C0, warm travertine marble #E7E1D6, walnut wood #5C3A21, polished gold #E5B94C, tinted glass #24485E, brushed steel #B8C2CC, rubber tire #1E2126).
   - Use realistic PBR values: stone/marble/plaster (roughness 0.55–0.85, metalness 0.0–0.05), painted car body (roughness 0.22–0.35, metalness 0.45–0.75), gold/chrome/steel (roughness 0.12–0.28, metalness 0.85–1.0), wood (roughness 0.6–0.8, metalness 0.0), glass/water (opacity 0.45–0.75, roughness 0.08–0.15, metalness 0.2).
7. AIM FOR RICH DETAIL: Generate 20 to 40 distinct, well-aligned parts with layered base/body/trim/accents/openings/finials. Avoid floating disconnected parts!
8. All text labels (`objectName`, `description`) should be concise and written in natural Uzbek.
""".trimIndent()

class GeminiReconstructionRepository {

    private val repeatSchema = Schema.obj(
        properties = mapOf(
            "mode" to Schema.enumeration(
                values = listOf("none", "ring", "linear", "mirrorX", "mirrorZ"),
                description = "Symmetry or repetition pattern"
            ),
            "count" to Schema.integer(description = "Instance count for ring (4..36) or linear (2..16)"),
            "radius" to Schema.double(description = "Circle radius for ring mode"),
            "stepX" to Schema.double(description = "X offset per step in linear mode"),
            "stepY" to Schema.double(description = "Y offset per step in linear mode"),
            "stepZ" to Schema.double(description = "Z offset per step in linear mode")
        ),
        optionalProperties = listOf("radius", "stepX", "stepY", "stepZ")
    )

    private val profilePointSchema = Schema.array(
        items = Schema.double(),
        description = "[radiusRatio (0.0..1.0), heightRatio (-0.5..0.5)]"
    )

    private val partSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Part name"),
            "type" to Schema.enumeration(
                values = listOf("box", "cylinder", "sphere", "cone", "torus", "dome", "lathe", "extrude"),
                description = "Geometric primitive type"
            ),
            "position" to Schema.array(items = Schema.double(), description = "[x, y, z] center"),
            "rotation" to Schema.array(items = Schema.double(), description = "[rx, ry, rz] degrees"),
            "scale" to Schema.array(items = Schema.double(), description = "[sx, sy, sz] dimensions"),
            "color" to Schema.string(description = "Hex color #RRGGBB sampled from photo"),
            "metalness" to Schema.double(description = "0.0 to 1.0"),
            "roughness" to Schema.double(description = "0.0 to 1.0"),
            "opacity" to Schema.double(description = "0.0 to 1.0"),
            "ribCount" to Schema.integer(description = "Optional radial ribs/flutes for dome/cylinder/lathe (0 for smooth)"),
            "symmetrySide" to Schema.boolean(description = "True if reconstructing occluded back/side"),
            "repeat" to repeatSchema,
            "profile" to Schema.array(items = profilePointSchema, description = "Optional lathe curve profile points")
        ),
        optionalProperties = listOf("ribCount", "repeat", "profile", "symmetrySide")
    )

    private val lightingSchema = Schema.obj(
        properties = mapOf(
            "ambientColor" to Schema.string(description = "Hex ambient light color"),
            "ambientIntensity" to Schema.double(description = "0.3 to 1.2"),
            "keyColor" to Schema.string(description = "Hex key directional light color"),
            "keyIntensity" to Schema.double(description = "0.8 to 2.2"),
            "rimColor" to Schema.string(description = "Hex rim backlight color"),
            "rimIntensity" to Schema.double(description = "0.3 to 1.5")
        )
    )

    private val sceneSchema = Schema.obj(
        properties = mapOf(
            "objectName" to Schema.string(description = "Short Uzbek name of reconstructed subject"),
            "category" to Schema.enumeration(
                values = listOf("architecture", "furniture", "vehicle", "sculpture", "electronics", "nature", "object"),
                description = "Primary object category"
            ),
            "description" to Schema.string(description = "Concise Uzbek summary of geometry and back-side symmetry reconstruction"),
            "lighting" to lightingSchema,
            "parts" to Schema.array(
                items = partSchema,
                description = "20 to 40 layered geometric primitives forming the complete 360-degree 3D model"
            )
        )
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = sceneSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = content { text(SYSTEM_INSTRUCTION_TEXT) }
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content { text(SYSTEM_INSTRUCTION_TEXT) }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if (
                "app check" in message ||
                "billing" in message ||
                "free tier is not available" in message ||
                "project-unavailable" in message ||
                NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)
            ) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun reconstructFromBitmap(
        bitmap: Bitmap,
        onStreamProgress: (Int) -> Unit
    ): ReconstructedModel {
        val scaledBitmap = scaleBitmapForVision(bitmap, maxSide = 1024)
        val promptContent = content {
            image(scaledBitmap)
            text(
                "Analyze this photograph carefully and reconstruct the complete 3D object with accurate silhouette, proportions, real sampled colors, PBR roughness/metalness, repeated architectural/structural details (using ring, linear, mirrorX/Z), and complete 360-degree symmetrical reconstruction of occluded back and side surfaces."
            )
        }

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            var lastReportedChars = 0
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    if (buffer.length - lastReportedChars >= 120) {
                        lastReportedChars = buffer.length
                        onStreamProgress(buffer.length)
                    }
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Gemini bo'sh javob qaytardi. Boshqa aniqroq rasm bilan urinib ko'ring.")
        }

        return parseAndValidateModel(rawJson)
    }

    private fun parseAndValidateModel(rawJson: String): ReconstructedModel {
        val root = JSONObject(rawJson)
        val objectName = root.optString("objectName", "3D Obyekt").ifBlank { "3D Obyekt" }
        val category = root.optString("category", "object").ifBlank { "object" }
        val description = root.optString("description", "Gemini AI orqali 360° rekonstruksiya qilindi.")
        val partsArray: JSONArray = root.optJSONArray("parts")
            ?: throw IllegalStateException("3D qismlar ro'yxati topilmadi.")

        if (partsArray.length() == 0) {
            throw IllegalStateException("Rasmdagi obyektdan 3D geometriya ajratib bo'lmadi.")
        }

        val summaries = mutableListOf<ModelPartSummary>()
        for (i in 0 until partsArray.length()) {
            val part = partsArray.getJSONObject(i)
            val repeatObj = part.optJSONObject("repeat")
            summaries.add(
                ModelPartSummary(
                    name = part.optString("name", "Qism ${i + 1}"),
                    type = part.optString("type", "box"),
                    colorHex = sanitizeHex(part.optString("color", "#B8C2CC")),
                    repeatMode = repeatObj?.optString("mode", "none") ?: "none",
                    repeatCount = (repeatObj?.optInt("count", 1) ?: 1).coerceIn(1, 36),
                    isSymmetrySide = part.optBoolean("symmetrySide", false)
                )
            )
        }

        val idPrefix = UUID.randomUUID().toString().take(8)
        return ReconstructedModel(
            modelId = "$idPrefix-${partsArray.length()}p",
            objectName = objectName,
            category = category,
            description = description,
            rawJson = root.toString(),
            parts = summaries
        )
    }

    private fun sanitizeHex(value: String): String {
        val cleaned = value.trim()
        return if (cleaned.matches(Regex("^#[0-9A-Fa-f]{6}$"))) cleaned else "#CBD5E1"
    }

    private fun scaleBitmapForVision(bitmap: Bitmap, maxSide: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val longest = maxOf(width, height)
        if (longest <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / longest.toFloat()
        val newWidth = (width * ratio).toInt().coerceAtLeast(1)
        val newHeight = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}
