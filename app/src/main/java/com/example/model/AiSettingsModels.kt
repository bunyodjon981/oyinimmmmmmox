package com.example.model

enum class AiProvider(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val keyHint: String,
    val consoleUrl: String
) {
    OFFLINE(
        id = "offline",
        displayName = "Offline 3D",
        shortBadge = "OFFLINE 3D • BEPUL",
        keyHint = "",
        consoleUrl = ""
    ),
    GROQ(
        id = "groq",
        displayName = "Groq AI",
        shortBadge = "GROQ AI • BEPUL",
        keyHint = "gsk_...",
        consoleUrl = "https://console.groq.com/keys"
    ),
    GEMINI(
        id = "gemini",
        displayName = "Gemini AI",
        shortBadge = "GEMINI AI",
        keyHint = "AIza...",
        consoleUrl = "https://aistudio.google.com/apikey"
    );

    companion object {
        fun fromId(id: String?): AiProvider =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OFFLINE
    }
}

sealed interface KeyCheckState {
    data object Idle : KeyCheckState
    data object Checking : KeyCheckState
    data class Success(
        val modelId: String,
        val supportsVision: Boolean,
        val message: String,
        val latencyMs: Long
    ) : KeyCheckState
    data class Error(val message: String) : KeyCheckState
}

data class AiSettingsState(
    val activeProvider: AiProvider = AiProvider.OFFLINE,
    val groqApiKey: String = "",
    val groqModelId: String = "",
    val groqAvailableModels: List<String> = emptyList(),
    val groqCheckState: KeyCheckState = KeyCheckState.Idle,
    val geminiApiKey: String = "",
    val geminiModelId: String = "",
    val geminiAvailableModels: List<String> = emptyList(),
    val geminiCheckState: KeyCheckState = KeyCheckState.Idle
) {
    val activeModelLabel: String
        get() = when (activeProvider) {
            AiProvider.OFFLINE -> "Offline CV Engine"
            AiProvider.GROQ -> groqModelId.ifBlank { "Auto (bepul)" }
            AiProvider.GEMINI -> geminiModelId.ifBlank { "Auto (Flash)" }
        }

    val hasActiveKey: Boolean
        get() = when (activeProvider) {
            AiProvider.OFFLINE -> true
            AiProvider.GROQ -> groqApiKey.isNotBlank()
            AiProvider.GEMINI -> geminiApiKey.isNotBlank()
        }
}

data class AiAnalysisHints(
    val provider: AiProvider,
    val modelId: String,
    val objectName: String,
    val category: String,
    val description: String,
    val depthStrength: Float = 1.0f,
    val backSymmetry: Boolean = true,
    val parts: List<ModelPartSummary> = emptyList()
)
