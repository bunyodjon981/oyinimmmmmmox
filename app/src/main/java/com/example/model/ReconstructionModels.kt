package com.example.model

enum class StudioViewMode(val id: String, val label: String) {
    SOLID("solid", "Solid PBR"),
    METALLIC("metallic", "Metallic"),
    NORMAL("normal", "Normal"),
    WIREFRAME("wireframe", "Wireframe"),
    CLAY("clay", "Clay"),
    POINT_CLOUD("points", "Point Cloud"),
    WARM_MATCAP("matcap", "Warm Studio")
}

enum class ReconstructionStage(val stepIndex: Int, val title: String, val subtitle: String) {
    IDLE(0, "Tayyor", "3D rekonstruksiya uchun rasm yuklang"),
    ANALYZING(
        1,
        "Rasm tahlil qilinmoqda",
        "Siluet, chuqurlik va ranglar ajratilmoqda..."
    ),
    POINT_CLOUD(
        2,
        "3D Nuqtalar buluti",
        "Nuqtalar bilan obyektning 3D shakli qurilmoqda..."
    ),
    WIREFRAME(
        3,
        "Karkas va 360° hajm",
        "Wireframe to'r va orqa tomon yopilmoqda..."
    ),
    TEXTURING(
        4,
        "Rang va PBR tekstura",
        "Rasmdagi haqiqiy ranglar va soyalar berilmoqda..."
    ),
    COMPLETE(5, "Tayyor", "360° interaktiv 3D model qurildi")
}

enum class ExportFormat(val extension: String, val mimeType: String, val displayName: String) {
    GLB("glb", "model/gltf-binary", "Binary .GLB"),
    GLTF("gltf", "model/gltf+json", "JSON .GLTF")
}

data class ModelStats(
    val faces: Int = 0,
    val vertices: Int = 0,
    val partCount: Int = 0,
    val meshCount: Int = 0,
    val topology: String = "Triangle"
)

data class ModelPartSummary(
    val name: String,
    val type: String,
    val colorHex: String,
    val repeatMode: String,
    val repeatCount: Int,
    val isSymmetrySide: Boolean
)

data class ReconstructedModel(
    val modelId: String,
    val objectName: String,
    val category: String,
    val description: String,
    val rawJson: String,
    val parts: List<ModelPartSummary>
)

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val format: ExportFormat) : ExportState
    data class Ready(val format: ExportFormat, val suggestedName: String) : ExportState
    data class Saved(val format: ExportFormat, val fileName: String) : ExportState
    data class Error(val message: String) : ExportState
}

data class StudioUiState(
    val hasSelectedPhoto: Boolean = false,
    val isGenerating: Boolean = false,
    val stage: ReconstructionStage = ReconstructionStage.IDLE,
    val progress: Float = 0f,
    val statusDetail: String = "",
    val viewMode: StudioViewMode = StudioViewMode.SOLID,
    val autoRotate: Boolean = true,
    val model: ReconstructedModel? = null,
    val stats: ModelStats = ModelStats(),
    val showModelInfoCard: Boolean = true,
    val showModelInfoSheet: Boolean = false,
    val showPhotoPreviewDialog: Boolean = false,
    val showExportSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val activeProvider: AiProvider = AiProvider.OFFLINE,
    val activeModelBadge: String = "OFFLINE 3D • BEPUL",
    val aiStatusNote: String? = null,
    val errorMessage: String? = null,
    val errorActionUrl: String? = null,
    val exportState: ExportState = ExportState.Idle,
    val viewerReady: Boolean = false
)
