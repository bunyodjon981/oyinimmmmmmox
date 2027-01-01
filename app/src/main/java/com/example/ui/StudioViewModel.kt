package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiProviderClient
import com.example.data.GltfExporter
import com.example.data.LocalDepth3DEngine
import com.example.data.SecureApiKeyStore
import com.example.model.AiAnalysisHints
import com.example.model.AiProvider
import com.example.model.AiSettingsState
import com.example.model.ExportFormat
import com.example.model.ExportState
import com.example.model.KeyCheckState
import com.example.model.Mesh3DData
import com.example.model.ModelStats
import com.example.model.ReconstructionStage
import com.example.model.StudioUiState
import com.example.model.StudioViewMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "StudioViewModel"

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val localEngine = LocalDepth3DEngine()
    private val keyStore = SecureApiKeyStore(application)
    private val aiClient = AiProviderClient()

    private val initialProvider = keyStore.loadActiveProvider()
    private val initialGroqKey = keyStore.loadGroqKey()
    private val initialGroqModel = keyStore.loadGroqModel()
    private val initialGeminiKey = keyStore.loadGeminiKey()
    private val initialGeminiModel = keyStore.loadGeminiModel()

    private val _aiSettings = MutableStateFlow(
        AiSettingsState(
            activeProvider = initialProvider,
            groqApiKey = initialGroqKey,
            groqModelId = initialGroqModel,
            geminiApiKey = initialGeminiKey,
            geminiModelId = initialGeminiModel
        )
    )
    val aiSettings: StateFlow<AiSettingsState> = _aiSettings.asStateFlow()

    private val _uiState = MutableStateFlow(
        StudioUiState(
            viewerReady = true,
            activeProvider = initialProvider,
            activeModelBadge = formatProviderBadge(initialProvider, initialGroqModel, initialGeminiModel)
        )
    )
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val _selectedBitmap = MutableStateFlow<Bitmap?>(null)
    val selectedBitmap: StateFlow<Bitmap?> = _selectedBitmap.asStateFlow()

    private val _meshData = MutableStateFlow<Mesh3DData?>(null)
    val meshData: StateFlow<Mesh3DData?> = _meshData.asStateFlow()

    private val _resetCameraTrigger = MutableStateFlow(0)
    val resetCameraTrigger: StateFlow<Int> = _resetCameraTrigger.asStateFlow()

    private val _pendingSaveBytes = MutableStateFlow<Pair<ExportFormat, ByteArray>?>(null)
    private var activeJob: Job? = null
    private var animJob: Job? = null
    private var groqCheckJob: Job? = null
    private var geminiCheckJob: Job? = null

    fun setShowSettingsSheet(show: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = show) }
    }

    fun selectAiProvider(provider: AiProvider) {
        _aiSettings.update { it.copy(activeProvider = provider) }
        keyStore.saveProvider(provider)
        syncProviderBadge()
    }

    fun updateGroqKey(newKey: String) {
        _aiSettings.update {
            it.copy(
                groqApiKey = newKey,
                groqCheckState = KeyCheckState.Idle
            )
        }
    }

    fun selectGroqModel(modelId: String) {
        _aiSettings.update { it.copy(groqModelId = modelId) }
        keyStore.saveGroq(_aiSettings.value.groqApiKey, modelId)
        syncProviderBadge()
    }

    fun clearGroqKey() {
        groqCheckJob?.cancel()
        keyStore.clearGroqKey()
        _aiSettings.update { curr ->
            val fallbackProvider = if (curr.activeProvider == AiProvider.GROQ) AiProvider.OFFLINE else curr.activeProvider
            if (fallbackProvider != curr.activeProvider) keyStore.saveProvider(fallbackProvider)
            curr.copy(
                activeProvider = fallbackProvider,
                groqApiKey = "",
                groqModelId = "",
                groqAvailableModels = emptyList(),
                groqCheckState = KeyCheckState.Idle
            )
        }
        syncProviderBadge()
    }

    fun verifyGroqKey() {
        val current = _aiSettings.value
        val key = current.groqApiKey.trim()
        if (key.isEmpty()) {
            _aiSettings.update {
                it.copy(groqCheckState = KeyCheckState.Error("Avval Groq API kalitini kiriting (gsk_...)."))
            }
            return
        }

        groqCheckJob?.cancel()
        groqCheckJob = viewModelScope.launch {
            _aiSettings.update { it.copy(groqCheckState = KeyCheckState.Checking) }
            val result = aiClient.verifyGroqKey(key, current.groqModelId)
            if (result.success) {
                keyStore.saveGroq(key, result.selectedModel)
                keyStore.saveProvider(AiProvider.GROQ)
                _aiSettings.update {
                    it.copy(
                        activeProvider = AiProvider.GROQ,
                        groqApiKey = key,
                        groqModelId = result.selectedModel,
                        groqAvailableModels = result.availableModels,
                        groqCheckState = KeyCheckState.Success(
                            modelId = result.selectedModel,
                            supportsVision = result.supportsVision,
                            message = result.message,
                            latencyMs = result.latencyMs
                        )
                    )
                }
                syncProviderBadge()
            } else {
                _aiSettings.update {
                    it.copy(
                        groqAvailableModels = if (result.availableModels.isNotEmpty()) result.availableModels else it.groqAvailableModels,
                        groqCheckState = KeyCheckState.Error(result.message)
                    )
                }
            }
        }
    }

    fun updateGeminiKey(newKey: String) {
        _aiSettings.update {
            it.copy(
                geminiApiKey = newKey,
                geminiCheckState = KeyCheckState.Idle
            )
        }
    }

    fun selectGeminiModel(modelId: String) {
        _aiSettings.update { it.copy(geminiModelId = modelId) }
        keyStore.saveGemini(_aiSettings.value.geminiApiKey, modelId)
        syncProviderBadge()
    }

    fun clearGeminiKey() {
        geminiCheckJob?.cancel()
        keyStore.clearGeminiKey()
        _aiSettings.update { curr ->
            val fallbackProvider = if (curr.activeProvider == AiProvider.GEMINI) AiProvider.OFFLINE else curr.activeProvider
            if (fallbackProvider != curr.activeProvider) keyStore.saveProvider(fallbackProvider)
            curr.copy(
                activeProvider = fallbackProvider,
                geminiApiKey = "",
                geminiModelId = "",
                geminiAvailableModels = emptyList(),
                geminiCheckState = KeyCheckState.Idle
            )
        }
        syncProviderBadge()
    }

    fun verifyGeminiKey() {
        val current = _aiSettings.value
        val key = current.geminiApiKey.trim()
        if (key.isEmpty()) {
            _aiSettings.update {
                it.copy(geminiCheckState = KeyCheckState.Error("Avval Gemini API kalitini kiriting (AIza...)."))
            }
            return
        }

        geminiCheckJob?.cancel()
        geminiCheckJob = viewModelScope.launch {
            _aiSettings.update { it.copy(geminiCheckState = KeyCheckState.Checking) }
            val result = aiClient.verifyGeminiKey(key, current.geminiModelId)
            if (result.success) {
                keyStore.saveGemini(key, result.selectedModel)
                keyStore.saveProvider(AiProvider.GEMINI)
                _aiSettings.update {
                    it.copy(
                        activeProvider = AiProvider.GEMINI,
                        geminiApiKey = key,
                        geminiModelId = result.selectedModel,
                        geminiAvailableModels = result.availableModels,
                        geminiCheckState = KeyCheckState.Success(
                            modelId = result.selectedModel,
                            supportsVision = true,
                            message = result.message,
                            latencyMs = result.latencyMs
                        )
                    )
                }
                syncProviderBadge()
            } else {
                _aiSettings.update {
                    it.copy(
                        geminiAvailableModels = if (result.availableModels.isNotEmpty()) result.availableModels else it.geminiAvailableModels,
                        geminiCheckState = KeyCheckState.Error(result.message)
                    )
                }
            }
        }
    }

    fun saveAiSettingsAndClose() {
        val s = _aiSettings.value
        keyStore.saveSettings(
            activeProvider = s.activeProvider,
            groqKey = s.groqApiKey,
            groqModel = s.groqModelId,
            geminiKey = s.geminiApiKey,
            geminiModel = s.geminiModelId
        )
        syncProviderBadge()
        _uiState.update { it.copy(showSettingsSheet = false) }
    }

    fun clearAiStatusNote() {
        _uiState.update { it.copy(aiStatusNote = null) }
    }

    private fun syncProviderBadge() {
        val s = _aiSettings.value
        _uiState.update {
            it.copy(
                activeProvider = s.activeProvider,
                activeModelBadge = formatProviderBadge(s.activeProvider, s.groqModelId, s.geminiModelId)
            )
        }
    }

    private fun formatProviderBadge(provider: AiProvider, groqModel: String, geminiModel: String): String {
        return when (provider) {
            AiProvider.OFFLINE -> "OFFLINE 3D • BEPUL"
            AiProvider.GROQ -> if (groqModel.isNotBlank()) "GROQ • ${groqModel.substringAfterLast('/')}" else "GROQ AI • BEPUL"
            AiProvider.GEMINI -> if (geminiModel.isNotBlank()) "GEMINI • $geminiModel" else "GEMINI AI"
        }
    }

    fun onPhotoPicked(context: Context, uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                decodeBitmapSafe(context, uri)
            }
            if (bitmap == null) {
                _uiState.update {
                    it.copy(errorMessage = "Rasmni o'qishda xatolik yuz berdi. Boshqa rasm tanlab ko'ring.")
                }
                return@launch
            }
            _selectedBitmap.value = bitmap
            _uiState.update {
                it.copy(
                    hasSelectedPhoto = true,
                    errorMessage = null,
                    errorActionUrl = null,
                    exportState = ExportState.Idle
                )
            }
        }
    }

    fun generate3DModel() {
        val bitmap = _selectedBitmap.value ?: run {
            _uiState.update { it.copy(errorMessage = "Avval rasm yuklang.") }
            return
        }

        activeJob?.cancel()
        animJob?.cancel()

        activeJob = viewModelScope.launch {
            val settings = _aiSettings.value
            val useAi = settings.activeProvider != AiProvider.OFFLINE && settings.hasActiveKey

            _uiState.update {
                it.copy(
                    isGenerating = true,
                    stage = ReconstructionStage.ANALYZING,
                    progress = 0.06f,
                    statusDetail = when {
                        useAi && settings.activeProvider == AiProvider.GROQ ->
                            "Groq AI (${settings.activeModelLabel}) bilan obyekt tahlil qilinmoqda..."
                        useAi && settings.activeProvider == AiProvider.GEMINI ->
                            "Gemini AI (${settings.activeModelLabel}) bilan obyekt tahlil qilinmoqda..."
                        else -> "Rasm silueti va chuqurlik xaritasi tahlil qilinmoqda..."
                    },
                    errorMessage = null,
                    errorActionUrl = null,
                    aiStatusNote = null,
                    exportState = ExportState.Idle,
                    showExportSheet = false,
                    showModelInfoSheet = false
                )
            }

            try {
                var aiHints: AiAnalysisHints? = null
                var statusNote: String? = null

                if (useAi) {
                    val colorSummary = withContext(Dispatchers.Default) {
                        localEngine.summarizeColors(bitmap)
                    }
                    _uiState.update { curr ->
                        curr.copy(progress = 0.12f)
                    }

                    val aiResult = when (settings.activeProvider) {
                        AiProvider.GROQ -> aiClient.analyzePhotoWithGroq(
                            apiKey = settings.groqApiKey,
                            modelId = settings.groqModelId,
                            bitmap = bitmap,
                            colorSummary = colorSummary
                        )
                        AiProvider.GEMINI -> aiClient.analyzePhotoWithGemini(
                            apiKey = settings.geminiApiKey,
                            modelId = settings.geminiModelId,
                            bitmap = bitmap,
                            colorSummary = colorSummary
                        )
                        AiProvider.OFFLINE -> null
                    }

                    aiResult?.onSuccess { hints ->
                        aiHints = hints
                        statusNote = "${hints.provider.displayName}: ${hints.objectName}"
                        _uiState.update { curr ->
                            curr.copy(
                                progress = 0.20f,
                                statusDetail = "${hints.objectName} aniqlandi — 3D hajm qurilmoqda..."
                            )
                        }
                    }?.onFailure { err ->
                        Log.w(TAG, "AI semantic analysis unavailable, using offline CV engine", err)
                        statusNote = "${settings.activeProvider.displayName} javob bermadi — Offline 3D ishlatildi"
                    }
                }

                val output = localEngine.reconstructFromBitmap(bitmap, aiHints = aiHints) { prog, msg ->
                    _uiState.update { curr ->
                        if (curr.stage == ReconstructionStage.ANALYZING) {
                            val mapped = if (useAi) 0.18f + prog * 0.10f else prog
                            curr.copy(progress = mapped.coerceIn(0.05f, 0.28f), statusDetail = msg)
                        } else curr
                    }
                }
                delay(280L)

                _meshData.value = output.mesh
                _uiState.update {
                    it.copy(
                        model = output.model,
                        stats = ModelStats(
                            faces = output.mesh.faceCount,
                            vertices = output.mesh.vertexCount,
                            partCount = output.model.parts.size,
                            meshCount = 1,
                            topology = "Triangle"
                        ),
                        stage = ReconstructionStage.POINT_CLOUD,
                        progress = 0.30f,
                        statusDetail = "Minglab 3D nuqtalar bilan joylari qurilmoqda...",
                        aiStatusNote = statusNote
                    )
                }

                playReconstructionSequence()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "3D reconstruction failed", e)
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        stage = ReconstructionStage.IDLE,
                        progress = 0f,
                        errorMessage = e.localizedMessage
                            ?.takeIf { msg -> msg.isNotBlank() }
                            ?: "3D model yaratishda kutilmagan xatolik yuz berdi. Qayta urinib ko'ring."
                    )
                }
            }
        }
    }

    fun replayReconstructionAnimation() {
        val model = _uiState.value.model ?: return
        if (_meshData.value == null || _uiState.value.isGenerating) return
        animJob?.cancel()
        animJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    stage = ReconstructionStage.POINT_CLOUD,
                    progress = 0.30f,
                    statusDetail = "${model.objectName} — nuqta buluti qayta qurilmoqda..."
                )
            }
            playReconstructionSequence()
        }
    }

    private suspend fun playReconstructionSequence() {
        animateProgress(0.30f, 0.58f, 2200L)
        _uiState.update {
            it.copy(
                stage = ReconstructionStage.WIREFRAME,
                statusDetail = "3D karkas (wireframe) va orqa simmetriya yopilmoqda..."
            )
        }
        animateProgress(0.58f, 0.82f, 1850L)

        _uiState.update {
            it.copy(
                stage = ReconstructionStage.TEXTURING,
                statusDetail = "Rasmdagi haqiqiy ranglar va PBR soyalar berilmoqda..."
            )
        }
        animateProgress(0.82f, 1.0f, 1750L)

        _uiState.update {
            it.copy(
                isGenerating = false,
                stage = ReconstructionStage.COMPLETE,
                progress = 1f,
                statusDetail = "Tayyor"
            )
        }
    }

    private suspend fun animateProgress(from: Float, to: Float, durationMs: Long) {
        val steps = 36
        val stepDelay = (durationMs / steps).coerceAtLeast(16L)
        for (i in 1..steps) {
            val fraction = i.toFloat() / steps
            _uiState.update { it.copy(progress = from + (to - from) * fraction) }
            delay(stepDelay)
        }
    }

    fun selectViewMode(mode: StudioViewMode) {
        _uiState.update { it.copy(viewMode = mode) }
    }

    fun toggleAutoRotate() {
        _uiState.update { it.copy(autoRotate = !it.autoRotate) }
    }

    fun resetCamera() {
        _resetCameraTrigger.update { it + 1 }
    }

    fun toggleModelInfoCard() {
        _uiState.update { it.copy(showModelInfoCard = !it.showModelInfoCard) }
    }

    fun setShowModelInfoSheet(show: Boolean) {
        _uiState.update { it.copy(showModelInfoSheet = show) }
    }

    fun setShowPhotoPreview(show: Boolean) {
        _uiState.update { it.copy(showPhotoPreviewDialog = show) }
    }

    fun setShowExportSheet(show: Boolean) {
        _uiState.update {
            it.copy(
                showExportSheet = show,
                exportState = if (!show) ExportState.Idle else it.exportState
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null, errorActionUrl = null) }
    }

    fun requestExport(format: ExportFormat) {
        val mesh = _meshData.value ?: return
        val model = _uiState.value.model ?: return
        _uiState.update { it.copy(exportState = ExportState.Exporting(format)) }

        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    when (format) {
                        ExportFormat.GLB -> GltfExporter.exportGlb(mesh)
                        ExportFormat.GLTF -> GltfExporter.exportGltf(mesh)
                    }
                }
                val slug = model.objectName
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "_")
                    .trim('_')
                    .ifBlank { "meshforge_model" }
                val fileName = "${slug}_${model.modelId.take(6)}.${format.extension}"
                _pendingSaveBytes.value = format to bytes
                _uiState.update {
                    it.copy(exportState = ExportState.Ready(format, fileName))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Error(
                            "Eksport faylini tayyorlashda xatolik: ${e.localizedMessage.orEmpty()}"
                        )
                    )
                }
            }
        }
    }

    fun savePendingExportToUri(context: Context, uri: Uri, displayName: String) {
        val pending = _pendingSaveBytes.value ?: return
        val (format, bytes) = pending
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(bytes)
                        stream.flush()
                    } ?: throw IllegalStateException("Faylga yozish oqimini ochib bo'lmadi.")
                }
                _pendingSaveBytes.value = null
                _uiState.update {
                    it.copy(exportState = ExportState.Saved(format, displayName))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed saving exported 3D model", e)
                _uiState.update {
                    it.copy(exportState = ExportState.Error("Saqlashda xatolik: ${e.localizedMessage.orEmpty()}"))
                }
            }
        }
    }

    fun clearExportReady() {
        _pendingSaveBytes.value = null
        if (_uiState.value.exportState is ExportState.Ready) {
            _uiState.update { it.copy(exportState = ExportState.Idle) }
        }
    }

    fun resetStudio() {
        activeJob?.cancel()
        animJob?.cancel()
        _selectedBitmap.value = null
        _meshData.value = null
        _pendingSaveBytes.value = null
        val s = _aiSettings.value
        _uiState.update {
            StudioUiState(
                viewerReady = true,
                activeProvider = s.activeProvider,
                activeModelBadge = formatProviderBadge(s.activeProvider, s.groqModelId, s.geminiModelId)
            )
        }
    }

    private fun decodeBitmapSafe(context: Context, uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val maxDim = maxOf(info.size.width, info.size.height)
                    if (maxDim > 1600) {
                        val scale = 1600f / maxDim
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed decoding picked photo", e)
            null
        }
    }
}
