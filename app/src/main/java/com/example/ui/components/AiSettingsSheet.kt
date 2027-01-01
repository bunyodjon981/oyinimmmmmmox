package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AiProvider
import com.example.model.AiSettingsState
import com.example.model.KeyCheckState
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.StudioGlassBorder
import com.example.ui.theme.StudioVoid
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val StatusSuccess = Color(0xFF34D399)
private val StatusError = Color(0xFFF87171)
private val CardSurface = Color(0xFF151922)
private val SheetSurface = Color(0xFF10131A)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsSheet(
    settings: AiSettingsState,
    onSelectProvider: (AiProvider) -> Unit,
    onGroqKeyChange: (String) -> Unit,
    onGroqModelSelect: (String) -> Unit,
    onVerifyGroq: () -> Unit,
    onClearGroq: () -> Unit,
    onGeminiKeyChange: (String) -> Unit,
    onGeminiModelSelect: (String) -> Unit,
    onVerifyGemini: () -> Unit,
    onClearGemini: () -> Unit,
    onSaveAndClose: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SheetSurface,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "API Sozlamalari",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Groq (bepul), Gemini AI yoki Offline 3D rejimini tanlang",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Sozlamalarni yopish",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Faol AI dvigateli",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProviderOptionTile(
                    title = "Offline 3D",
                    subtitle = "Kalitsiz",
                    icon = Icons.Rounded.Memory,
                    accent = Color(0xFF94A3B8),
                    selected = settings.activeProvider == AiProvider.OFFLINE,
                    connected = true,
                    onClick = { onSelectProvider(AiProvider.OFFLINE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_offline_button")
                )
                ProviderOptionTile(
                    title = "Groq AI",
                    subtitle = "Bepul model",
                    icon = Icons.Rounded.Bolt,
                    accent = AccentCyan,
                    selected = settings.activeProvider == AiProvider.GROQ,
                    connected = settings.groqCheckState is KeyCheckState.Success || settings.groqApiKey.isNotBlank(),
                    onClick = { onSelectProvider(AiProvider.GROQ) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_groq_button")
                )
                ProviderOptionTile(
                    title = "Gemini AI",
                    subtitle = "Vision 3D",
                    icon = Icons.Rounded.AutoAwesome,
                    accent = AccentIndigo,
                    selected = settings.activeProvider == AiProvider.GEMINI,
                    connected = settings.geminiCheckState is KeyCheckState.Success || settings.geminiApiKey.isNotBlank(),
                    onClick = { onSelectProvider(AiProvider.GEMINI) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_gemini_button")
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Groq API Configuration Card
            ApiProviderCard(
                title = "Groq API",
                badge = "BEPUL",
                badgeColor = AccentCyan,
                subtitle = "Bepul model avtomatik aniqlanadi va Tekshirish tugmasi orqali jonli so'rov bilan sinaladi.",
                apiKey = settings.groqApiKey,
                keyHint = AiProvider.GROQ.keyHint,
                selectedModel = settings.groqModelId,
                availableModels = settings.groqAvailableModels,
                checkState = settings.groqCheckState,
                verifyTag = "verify_groq_button",
                inputTag = "groq_key_input",
                onKeyChange = onGroqKeyChange,
                onModelSelect = onGroqModelSelect,
                onVerify = onVerifyGroq,
                onClear = onClearGroq,
                onOpenConsole = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AiProvider.GROQ.consoleUrl)))
                    }
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Gemini API Configuration Card
            ApiProviderCard(
                title = "Gemini API",
                badge = "VISION AI",
                badgeColor = AccentIndigo,
                subtitle = "Google AI Studio kalitingiz bilan rasmni chuqur 3D tahlil qiladi va qismlarga ajratadi.",
                apiKey = settings.geminiApiKey,
                keyHint = AiProvider.GEMINI.keyHint,
                selectedModel = settings.geminiModelId,
                availableModels = settings.geminiAvailableModels,
                checkState = settings.geminiCheckState,
                verifyTag = "verify_gemini_button",
                inputTag = "gemini_key_input",
                onKeyChange = onGeminiKeyChange,
                onModelSelect = onGeminiModelSelect,
                onVerify = onVerifyGemini,
                onClear = onClearGemini,
                onOpenConsole = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AiProvider.GEMINI.consoleUrl)))
                    }
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Security info note
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF121821))
                    .border(1.dp, StudioGlassBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "API kalitlaringiz faqat shu qurilmada shifrlangan holda (Android Keystore) saqlanadi va ilova zaxirasiga kiritilmaydi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onSaveAndClose,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentIndigo,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_ai_settings_button")
            ) {
                Text(
                    text = "Saqlash va yopish",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
private fun ProviderOptionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    connected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) accent else StudioGlassBorder
    val bgColor = if (selected) accent.copy(alpha = 0.16f) else CardSurface
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = if (selected) 0.25f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) accent else TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (connected) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(StatusSuccess)
                        .border(1.5.dp, CardSurface, CircleShape)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) TextPrimary else TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) accent else TextSecondary.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ApiProviderCard(
    title: String,
    badge: String,
    badgeColor: Color,
    subtitle: String,
    apiKey: String,
    keyHint: String,
    selectedModel: String,
    availableModels: List<String>,
    checkState: KeyCheckState,
    verifyTag: String,
    inputTag: String,
    onKeyChange: (String) -> Unit,
    onModelSelect: (String) -> Unit,
    onVerify: () -> Unit,
    onClear: () -> Unit,
    onOpenConsole: () -> Unit
) {
    var showKey by remember { mutableStateOf(false) }
    val isChecking = checkState is KeyCheckState.Checking

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardSurface)
            .border(1.dp, StudioGlassBorder, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.18f))
                        .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeColor
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenConsole)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Kalit olish",
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor
                )
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = "$title kalit olish sahifasini ochish",
                    tint = badgeColor,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = apiKey,
            onValueChange = onKeyChange,
            singleLine = true,
            placeholder = {
                Text(
                    text = keyHint,
                    color = TextSecondary.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(18.dp)
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showKey) "Kalitni yashirish" else "Kalitni ko'rsatish",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (apiKey.isNotEmpty()) {
                        IconButton(onClick = onClear) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Kalitni o'chirish",
                                tint = StatusError.copy(alpha = 0.9f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = badgeColor,
                unfocusedBorderColor = StudioGlassBorder,
                focusedContainerColor = StudioVoid.copy(alpha = 0.6f),
                unfocusedContainerColor = StudioVoid.copy(alpha = 0.6f),
                cursorColor = badgeColor
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(inputTag)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onVerify,
                enabled = apiKey.isNotBlank() && !isChecking,
                colors = ButtonDefaults.buttonColors(
                    containerColor = badgeColor,
                    contentColor = if (badgeColor == AccentCyan) Color(0xFF04131E) else Color.White,
                    disabledContainerColor = Color(0xFF232936),
                    disabledContentColor = TextSecondary.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag(verifyTag)
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        color = if (badgeColor == AccentCyan) Color(0xFF04131E) else Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tekshirilmoqda...", style = MaterialTheme.typography.labelLarge)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tekshirish", style = MaterialTheme.typography.labelLarge)
                }
            }

            if (selectedModel.isNotBlank()) {
                Text(
                    text = selectedModel,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Verification feedback banner
        when (checkState) {
            is KeyCheckState.Success -> {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StatusSuccess.copy(alpha = 0.13f))
                        .border(1.dp, StatusSuccess.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = StatusSuccess,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp)
                    )
                    Text(
                        text = checkState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusSuccess
                    )
                }
            }

            is KeyCheckState.Error -> {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StatusError.copy(alpha = 0.13f))
                        .border(1.dp, StatusError.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp)
                    )
                    Text(
                        text = checkState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError
                    )
                }
            }

            else -> Unit
        }

        // Dynamic live models discovered after verification
        if (availableModels.size > 1) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Faol modellar:",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                availableModels.forEach { model ->
                    val isSel = model == selectedModel
                    FilterChip(
                        selected = isSel,
                        onClick = { onModelSelect(model) },
                        label = {
                            Text(
                                text = model,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = badgeColor.copy(alpha = 0.22f),
                            selectedLabelColor = TextPrimary,
                            containerColor = StudioVoid.copy(alpha = 0.65f),
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSel,
                            borderColor = StudioGlassBorder,
                            selectedBorderColor = badgeColor
                        )
                    )
                }
            }
        }
    }
}
