package com.example.data

import android.graphics.Bitmap
import android.util.Base64
import com.example.model.AiAnalysisHints
import com.example.model.AiProvider
import com.example.model.ModelPartSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Direct HTTPS client for user-configured Groq API (free-tier models) and Gemini REST API.
 * - Uses strict HTTPS endpoints only.
 * - Passes API keys strictly via HTTP headers (Authorization Bearer / x-goog-api-key), never in URLs.
 * - Never logs API keys or raw sensitive response headers.
 * - Dynamically queries live available models on verification so free-tier models never go stale.
 */
class AiProviderClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    data class VerificationResult(
        val success: Boolean,
        val selectedModel: String = "",
        val availableModels: List<String> = emptyList(),
        val supportsVision: Boolean = false,
        val latencyMs: Long = 0L,
        val message: String = ""
    )

    suspend fun verifyGroqKey(apiKey: String, preferredModel: String = ""): VerificationResult =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return@withContext VerificationResult(
                    success = false,
                    message = "Avval Groq API kalitini kiriting (gsk_...)."
                )
            }

            val startNs = System.nanoTime()
            try {
                // Step 1: Fetch live active models available to this user's Groq key
                val modelsReq = Request.Builder()
                    .url(GROQ_MODELS_URL)
                    .get()
                    .header("Authorization", "Bearer $cleanKey")
                    .header("Accept", "application/json")
                    .build()

                val allModels = mutableListOf<String>()
                client.newCall(modelsReq).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext VerificationResult(
                            success = false,
                            message = parseProviderError("Groq", resp.code, bodyStr)
                        )
                    }
                    val data = JSONObject(bodyStr).optJSONArray("data") ?: JSONArray()
                    for (i in 0 until data.length()) {
                        val id = data.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank() && isChatCapableGroqModel(id)) {
                            allModels.add(id)
                        }
                    }
                }

                if (allModels.isEmpty()) {
                    return@withContext VerificationResult(
                        success = false,
                        message = "Groq hisobingizda faol matn/vision model topilmadi."
                    )
                }

                val sorted = allModels.sortedWith(
                    compareByDescending<String> { isLikelyVisionGroqModel(it) }
                        .thenByDescending { groqPreferenceScore(it) }
                        .thenBy { it }
                )

                val chosenModel = preferredModel
                    .takeIf { it.isNotBlank() && sorted.contains(it) }
                    ?: sorted.first()

                // Step 2: Send a real tiny completion request to confirm the free model responds
                val payload = JSONObject()
                    .put("model", chosenModel)
                    .put("max_tokens", 12)
                    .put("temperature", 0.0)
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", "Reply with only: OK")
                        )
                    )

                val pingReq = Request.Builder()
                    .url(GROQ_CHAT_URL)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .header("Authorization", "Bearer $cleanKey")
                    .header("Content-Type", "application/json")
                    .build()

                client.newCall(pingReq).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (!resp.isSuccessful) {
                        return@withContext VerificationResult(
                            success = false,
                            availableModels = sorted.take(12),
                            message = parseProviderError("Groq", resp.code, bodyStr)
                        )
                    }
                    val vision = isLikelyVisionGroqModel(chosenModel)
                    val capability = if (vision) "Rasm + Matn (Vision)" else "Matn (Tezkor)"
                    VerificationResult(
                        success = true,
                        selectedModel = chosenModel,
                        availableModels = sorted.take(12),
                        supportsVision = vision,
                        latencyMs = latencyMs,
                        message = "Groq API ulandi! Model: $chosenModel ($capability) • ${latencyMs}ms"
                    )
                }
            } catch (e: Exception) {
                VerificationResult(
                    success = false,
                    message = friendlyNetworkError(e)
                )
            }
        }

    suspend fun verifyGeminiKey(apiKey: String, preferredModel: String = ""): VerificationResult =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return@withContext VerificationResult(
                    success = false,
                    message = "Avval Gemini API kalitini kiriting (AIza...)."
                )
            }

            val startNs = System.nanoTime()
            try {
                // Step 1: List live Gemini models supporting generateContent (key sent in header only)
                val modelsReq = Request.Builder()
                    .url(GEMINI_MODELS_URL)
                    .get()
                    .header("x-goog-api-key", cleanKey)
                    .header("Accept", "application/json")
                    .build()

                val allModels = mutableListOf<String>()
                client.newCall(modelsReq).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext VerificationResult(
                            success = false,
                            message = parseProviderError("Gemini", resp.code, bodyStr)
                        )
                    }
                    val arr = JSONObject(bodyStr).optJSONArray("models") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val rawName = obj.optString("name").removePrefix("models/")
                        val methods = obj.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                        var supportsGen = false
                        for (m in 0 until methods.length()) {
                            if (methods.optString(m) == "generateContent") {
                                supportsGen = true
                                break
                            }
                        }
                        if (supportsGen && isUsefulGeminiModel(rawName)) {
                            allModels.add(rawName)
                        }
                    }
                }

                if (allModels.isEmpty()) {
                    return@withContext VerificationResult(
                        success = false,
                        message = "Gemini hisobingizda faol model topilmadi."
                    )
                }

                val sorted = allModels.sortedWith(
                    compareByDescending<String> { geminiPreferenceScore(it) }
                        .thenBy { it }
                )

                val chosenModel = preferredModel
                    .takeIf { it.isNotBlank() && sorted.contains(it) }
                    ?: sorted.first()

                // Step 2: Tiny real generateContent check
                val payload = JSONObject().put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Reply with only: OK"))
                        )
                    )
                ).put(
                    "generationConfig",
                    JSONObject().put("maxOutputTokens", 12).put("temperature", 0.0)
                )

                val pingReq = Request.Builder()
                    .url("$GEMINI_BASE_URL/$chosenModel:generateContent")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .header("x-goog-api-key", cleanKey)
                    .header("Content-Type", "application/json")
                    .build()

                client.newCall(pingReq).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (!resp.isSuccessful) {
                        return@withContext VerificationResult(
                            success = false,
                            availableModels = sorted.take(12),
                            message = parseProviderError("Gemini", resp.code, bodyStr)
                        )
                    }
                    VerificationResult(
                        success = true,
                        selectedModel = chosenModel,
                        availableModels = sorted.take(12),
                        supportsVision = true,
                        latencyMs = latencyMs,
                        message = "Gemini API ulandi! Model: $chosenModel (Vision + 3D AI) • ${latencyMs}ms"
                    )
                }
            } catch (e: Exception) {
                VerificationResult(
                    success = false,
                    message = friendlyNetworkError(e)
                )
            }
        }

    suspend fun analyzePhotoWithGroq(
        apiKey: String,
        modelId: String,
        bitmap: Bitmap,
        colorSummary: String
    ): Result<AiAnalysisHints> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotEmpty()) { "Groq API kaliti bo'sh" }
            val activeModel = modelId.ifBlank { DEFAULT_GROQ_FALLBACK_MODEL }
            val visionCapable = isLikelyVisionGroqModel(activeModel)

            val prompt = buildAnalysisPrompt(colorSummary, hasImage = visionCapable)
            val contentValue: Any = if (visionCapable) {
                val base64Jpeg = encodeBitmapJpegBase64(bitmap, maxDim = 512, quality = 78)
                JSONArray()
                    .put(JSONObject().put("type", "text").put("text", prompt))
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject().put("url", "data:image/jpeg;base64,$base64Jpeg")
                            )
                    )
            } else {
                prompt
            }

            val payload = JSONObject()
                .put("model", activeModel)
                .put("temperature", 0.25)
                .put("max_tokens", 700)
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", contentValue)
                    )
                )

            val req = Request.Builder()
                .url(GROQ_CHAT_URL)
                .post(payload.toString().toRequestBody(jsonMedia))
                .header("Authorization", "Bearer $cleanKey")
                .header("Content-Type", "application/json")
                .build()

            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException(parseProviderError("Groq", resp.code, bodyStr))
                }
                val text = JSONObject(bodyStr)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                parseAnalysisHints(text, AiProvider.GROQ, activeModel)
            }
        }
    }

    suspend fun analyzePhotoWithGemini(
        apiKey: String,
        modelId: String,
        bitmap: Bitmap,
        colorSummary: String
    ): Result<AiAnalysisHints> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotEmpty()) { "Gemini API kaliti bo'sh" }
            val activeModel = modelId.ifBlank { DEFAULT_GEMINI_FALLBACK_MODEL }
            val base64Jpeg = encodeBitmapJpegBase64(bitmap, maxDim = 640, quality = 80)
            val prompt = buildAnalysisPrompt(colorSummary, hasImage = true)

            val parts = JSONArray()
                .put(JSONObject().put("text", prompt))
                .put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", base64Jpeg)
                    )
                )

            val payload = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.25)
                        .put("maxOutputTokens", 750)
                        .put("responseMimeType", "application/json")
                )

            val req = Request.Builder()
                .url("$GEMINI_BASE_URL/$activeModel:generateContent")
                .post(payload.toString().toRequestBody(jsonMedia))
                .header("x-goog-api-key", cleanKey)
                .header("Content-Type", "application/json")
                .build()

            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException(parseProviderError("Gemini", resp.code, bodyStr))
                }
                val text = JSONObject(bodyStr)
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    .orEmpty()
                parseAnalysisHints(text, AiProvider.GEMINI, activeModel)
            }
        }
    }

    private fun buildAnalysisPrompt(colorSummary: String, hasImage: Boolean): String {
        val intro = if (hasImage) {
            "Rasmdagi asosiy obyektni chuqur tahlil qilib, 3D rekonstruksiya uchun faqat quyidagi JSON qaytaring."
        } else {
            "Quyidagi rasm piksel/rang xulosasi asosida 3D rekonstruksiya uchun faqat JSON qaytaring: $colorSummary"
        }
        return """
            $intro
            Hech qanday qo'shimcha matn yoki markdown ishlatmang, faqat toza JSON:
            {
              "objectName": "Obyekt nomi o'zbek tilida (2-4 so'z)",
              "category": "Arxitektura | Mebel | Texnika | Transport | Haykal | Obyekt",
              "description": "Qisqa 3D tuzilish tavsifi o'zbek tilida (1 gap)",
              "depthStrength": 1.0,
              "backSymmetry": true,
              "parts": [
                {"name": "Qism nomi", "type": "box|cylinder|sphere|dome|cone", "colorHex": "#RRGGBB", "isSymmetrySide": false}
              ]
            }
            depthStrength 0.7 dan 1.45 gacha bo'lsin. parts ro'yxatida 3 dan 6 tagacha asosiy qism bo'lsin.
        """.trimIndent()
    }

    private fun parseAnalysisHints(rawText: String, provider: AiProvider, modelId: String): AiAnalysisHints {
        val cleaned = extractJsonObject(rawText)
        val obj = JSONObject(cleaned)

        val objectName = obj.optString("objectName").trim().ifBlank { "3D Obyekt" }.take(48)
        val category = obj.optString("category").trim().ifBlank { "Obyekt" }.take(24)
        val description = obj.optString("description").trim()
            .ifBlank { "${provider.displayName} yordamida tahlil qilingan 360° 3D model." }
            .take(180)
        val depthStrength = obj.optDouble("depthStrength", 1.0).toFloat()
            .let { if (it.isFinite()) it.coerceIn(0.68f, 1.48f) else 1.0f }
        val backSymmetry = obj.optBoolean("backSymmetry", true)

        val partsArr = obj.optJSONArray("parts") ?: JSONArray()
        val parts = mutableListOf<ModelPartSummary>()
        for (i in 0 until partsArr.length().coerceAtMost(8)) {
            val p = partsArr.optJSONObject(i) ?: continue
            val name = p.optString("name").trim().ifBlank { "Qism ${i + 1}" }.take(32)
            val type = p.optString("type").trim().ifBlank { "box" }.take(16)
            val hex = sanitizeHexColor(p.optString("colorHex"))
            val sym = p.optBoolean("isSymmetrySide", false)
            parts.add(
                ModelPartSummary(
                    name = name,
                    type = type,
                    colorHex = hex,
                    repeatMode = if (sym) "mirror" else "single",
                    repeatCount = if (sym) 2 else 1,
                    isSymmetrySide = sym
                )
            )
        }

        return AiAnalysisHints(
            provider = provider,
            modelId = modelId,
            objectName = objectName,
            category = category,
            description = description,
            depthStrength = depthStrength,
            backSymmetry = backSymmetry,
            parts = parts
        )
    }

    private fun extractJsonObject(raw: String): String {
        val stripped = raw
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return stripped.substring(start, end + 1)
        }
        return stripped
    }

    private fun sanitizeHexColor(raw: String): String {
        val trimmed = raw.trim()
        return if (Regex("^#[0-9A-Fa-f]{6}$").matches(trimmed)) trimmed.uppercase() else "#38BDF8"
    }

    private fun encodeBitmapJpegBase64(bitmap: Bitmap, maxDim: Int, quality: Int): String {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val scale = maxDim.toFloat() / max(w, h).toFloat()
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (w * scale).toInt().coerceAtLeast(1),
                (h * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun isChatCapableGroqModel(id: String): Boolean {
        val lower = id.lowercase()
        val excluded = listOf("whisper", "tts", "guard", "embed", "rerank", "audio", "safeguard", "orpheus", "playai")
        return excluded.none { lower.contains(it) }
    }

    fun isLikelyVisionGroqModel(id: String): Boolean {
        val lower = id.lowercase()
        return lower.contains("vision") ||
            lower.contains("vl") ||
            lower.contains("scout") ||
            lower.contains("maverick") ||
            lower.contains("qwen3.8") ||
            lower.contains("qwen2.5-vl") ||
            lower.contains("pixtral")
    }

    private fun groqPreferenceScore(id: String): Int {
        val lower = id.lowercase()
        return when {
            lower.contains("qwen3.8") -> 100
            lower.contains("llama-4-scout") -> 95
            lower.contains("llama-4-maverick") -> 92
            lower.contains("vision") -> 90
            lower.contains("gpt-oss-120b") -> 84
            lower.contains("gpt-oss-20b") -> 80
            lower.contains("llama-3.3-70b") -> 78
            lower.contains("llama-3.1-8b") -> 70
            lower.contains("qwen") -> 68
            else -> 40
        }
    }

    private fun isUsefulGeminiModel(id: String): Boolean {
        val lower = id.lowercase()
        if (!lower.startsWith("gemini")) return false
        val excluded = listOf("embedding", "aqa", "imagen", "veo", "tts", "audio", "robotics", "thinking-exp")
        return excluded.none { lower.contains(it) }
    }

    private fun geminiPreferenceScore(id: String): Int {
        val lower = id.lowercase()
        return when {
            lower.contains("flash-lite") -> 76
            lower.contains("3.8-flash") -> 100
            lower.contains("3.5-flash") -> 97
            lower.contains("3-flash") -> 95
            lower.contains("2.5-flash") -> 90
            lower.contains("2.0-flash") -> 85
            lower.contains("flash") -> 82
            lower.contains("pro") -> 65
            else -> 40
        }
    }

    private fun parseProviderError(provider: String, code: Int, body: String): String {
        val serverMsg = try {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            errObj?.optString("message").orEmpty().ifBlank { root.optString("message") }
        } catch (_: Exception) {
            ""
        }.take(160)

        return when (code) {
            400 -> if (serverMsg.contains("API key", ignoreCase = true)) {
                "$provider API kaliti noto'g'ri formatda. Kalitni qayta tekshiring."
            } else {
                "$provider so'rov xatosi (400): ${serverMsg.ifBlank { "Parametrlar noto'g'ri" }}"
            }
            401 -> "$provider API kaliti noto'g'ri yoki muddati tugagan (401)."
            403 -> if (serverMsg.contains("billing", ignoreCase = true) || serverMsg.contains("free tier", ignoreCase = true)) {
                "$provider: ushbu kalitda bepul tarif mavjud emas. Billing yoqing yoki bepul Groq kalitidan foydalaning."
            } else {
                "$provider ruxsat bermadi (403): ${serverMsg.ifBlank { "Kalit ruxsatlarini tekshiring" }}"
            }
            404 -> "$provider modeli topilmadi (404). Qayta Tekshirish tugmasini bosing."
            429 -> "$provider bepul limit vaqtincha tugadi (429). Biroz kutib qayta urinib ko'ring."
            else -> "$provider xatosi ($code): ${serverMsg.ifBlank { "Server javob bermadi" }}"
        }
    }

    private fun friendlyNetworkError(e: Exception): String {
        val msg = e.localizedMessage.orEmpty()
        return when {
            msg.contains("Unable to resolve", ignoreCase = true) ||
                msg.contains("Failed to connect", ignoreCase = true) ||
                msg.contains("timeout", ignoreCase = true) ->
                "Internet aloqasini tekshiring va qayta urinib ko'ring."
            else -> "Tarmoq xatosi: ${msg.ifBlank { "ulanib bo'lmadi" }}"
        }
    }

    companion object {
        private const val GROQ_MODELS_URL = "https://api.groq.com/openai/v1/models"
        private const val GROQ_CHAT_URL = "https://api.groq.com/openai/v1/chat/completions"
        private const val GEMINI_MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val DEFAULT_GROQ_FALLBACK_MODEL = "openai/gpt-oss-20b"
        private const val DEFAULT_GEMINI_FALLBACK_MODEL = "gemini-2.5-flash"
    }
}
