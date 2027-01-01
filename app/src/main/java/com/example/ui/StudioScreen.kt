package com.example.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.model.ExportState
import com.example.model.ReconstructionStage
import com.example.model.StudioUiState
import com.example.ui.components.AiSettingsSheet
import com.example.ui.components.ErrorBanner
import com.example.ui.components.ExportBottomSheet
import com.example.ui.components.FullscreenPhotoDialog
import com.example.ui.components.MaterialToolbar
import com.example.ui.components.ModelDetailsSheet
import com.example.ui.components.ModelInfoCard
import com.example.ui.components.OriginalPhotoThumbnail
import com.example.ui.components.ReconstructionProgressOverlay
import com.example.ui.components.StudioViewport3D
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.AccentIndigo
import com.example.ui.theme.StudioGlass
import com.example.ui.theme.StudioGlassBorder
import com.example.ui.theme.StudioVoid
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun StudioScreen(
    viewModel: StudioViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val aiSettings by viewModel.aiSettings.collectAsStateWithLifecycle()
    val selectedBitmap by viewModel.selectedBitmap.collectAsStateWithLifecycle()
    val meshData by viewModel.meshData.collectAsStateWithLifecycle()
    val resetTrigger by viewModel.resetCameraTrigger.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onPhotoPicked(context, uri)
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val ready = state.exportState as? ExportState.Ready
        if (uri != null && ready != null) {
            viewModel.savePendingExportToUri(context, uri, ready.suggestedName)
        } else {
            viewModel.clearExportReady()
        }
    }

    LaunchedEffect(state.exportState) {
        when (val exp = state.exportState) {
            is ExportState.Ready -> createDocumentLauncher.launch(exp.suggestedName)
            is ExportState.Saved -> snackbarHostState.showSnackbar("3D model saqlandi: ${exp.fileName}")
            else -> Unit
        }
    }

    LaunchedEffect(state.aiStatusNote) {
        val note = state.aiStatusNote
        if (!note.isNullOrBlank()) {
            snackbarHostState.showSnackbar(note)
            viewModel.clearAiStatusNote()
        }
    }

    val openPhotoPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF202632), Color(0xFF12161E), StudioVoid),
                    radius = 1200f
                )
            )
    ) {
        // 1. Full-bleed native Jetpack Compose 3D studio viewport (zero WebView)
        StudioViewport3D(
            mesh = meshData,
            stage = state.stage,
            stageProgress = state.progress,
            viewMode = state.viewMode,
            autoRotate = state.autoRotate,
            resetTrigger = resetTrigger,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Studio Header
        StudioTopBar(
            state = state,
            onPickPhoto = openPhotoPicker,
            onOpenSettings = { viewModel.setShowSettingsSheet(true) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        )

        // 3. Left Floating Material Mode Pill Toolbar (mirrors Screenshot 2)
        MaterialToolbar(
            selectedMode = state.viewMode,
            autoRotate = state.autoRotate,
            enabled = state.model != null && !state.isGenerating,
            onSelectMode = viewModel::selectViewMode,
            onToggleAutoRotate = viewModel::toggleAutoRotate,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 76.dp)
        )

        // 4. Floating Model Info Card beside toolbar when model exists
        AnimatedVisibility(
            visible = state.model != null && state.showModelInfoCard && !state.isGenerating,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 74.dp, top = 80.dp)
        ) {
            ModelInfoCard(
                stats = state.stats,
                modifier = Modifier.clickable { viewModel.setShowModelInfoSheet(true) }
            )
        }

        // 5. Center Onboarding / Photo Staging Card when no model yet and not generating
        AnimatedVisibility(
            visible = state.model == null && !state.isGenerating && state.errorMessage == null,
            enter = fadeIn() + slideInVertically { it / 6 },
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp)
                .padding(start = 32.dp)
        ) {
            EmptyStudioPrompt(
                selectedBitmap = selectedBitmap,
                onPickPhoto = openPhotoPicker,
                onGenerate = viewModel::generate3DModel
            )
        }

        // 6. Error Banner with Retry
        AnimatedVisibility(
            visible = state.errorMessage != null,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
        ) {
            state.errorMessage?.let { msg ->
                val actionUrl = state.errorActionUrl
                ErrorBanner(
                    message = msg,
                    actionLabel = if (actionUrl != null) "Billing'ni ochish" else null,
                    onAction = actionUrl?.let { url ->
                        {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    },
                    onRetry = {
                        if (selectedBitmap != null) viewModel.generate3DModel()
                        else openPhotoPicker()
                    },
                    onDismiss = viewModel::dismissError
                )
            }
        }

        // 7. Bottom Controls Stack (respects gesture/navigation bar insets!)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Original photo preview card (bottom-right above action bar)
            if (selectedBitmap != null && (state.model != null || state.isGenerating)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    OriginalPhotoThumbnail(
                        bitmap = selectedBitmap!!,
                        onClick = { viewModel.setShowPhotoPreview(true) },
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }

            // Real-time 4-stage progress overlay (0% -> 100%)
            AnimatedVisibility(
                visible = state.isGenerating,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 }
            ) {
                ReconstructionProgressOverlay(
                    stage = state.stage,
                    progress = state.progress,
                    statusDetail = state.statusDetail,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            // Bottom floating studio action bar (shown when model ready)
            AnimatedVisibility(
                visible = state.model != null && !state.isGenerating,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut()
            ) {
                StudioActionBar(
                    onPickNewPhoto = openPhotoPicker,
                    onReplayAnimation = viewModel::replayReconstructionAnimation,
                    onResetCamera = viewModel::resetCamera,
                    onExport = { viewModel.setShowExportSheet(true) },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }

            // Bottom Info Strip (Model ID + Gold "Model Info ^" matching screenshots!)
            BottomModelStrip(
                modelId = state.model?.modelId,
                objectName = state.model?.objectName,
                hasModel = state.model != null,
                onClick = {
                    if (state.model != null) viewModel.setShowModelInfoSheet(true)
                }
            )
        }

        // Snackbar for export confirmations
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = StudioGlass,
                contentColor = TextPrimary,
                shape = RoundedCornerShape(14.dp)
            )
        }

        // Fullscreen photo preview dialog
        if (state.showPhotoPreviewDialog && selectedBitmap != null) {
            FullscreenPhotoDialog(
                bitmap = selectedBitmap!!,
                onDismiss = { viewModel.setShowPhotoPreview(false) }
            )
        }

        // Export sheet (.GLB / .GLTF)
        if (state.showExportSheet && state.model != null) {
            ExportBottomSheet(
                modelName = state.model!!.objectName,
                stats = state.stats,
                exportState = state.exportState,
                onExportFormat = viewModel::requestExport,
                onDismiss = { viewModel.setShowExportSheet(false) }
            )
        }

        // Detailed model inspector sheet
        if (state.showModelInfoSheet && state.model != null) {
            ModelDetailsSheet(
                model = state.model!!,
                stats = state.stats,
                onDismiss = { viewModel.setShowModelInfoSheet(false) }
            )
        }

        // AI API Settings sheet (Groq free model, Gemini AI, Offline 3D)
        if (state.showSettingsSheet) {
            AiSettingsSheet(
                settings = aiSettings,
                onSelectProvider = viewModel::selectAiProvider,
                onGroqKeyChange = viewModel::updateGroqKey,
                onGroqModelSelect = viewModel::selectGroqModel,
                onVerifyGroq = viewModel::verifyGroqKey,
                onClearGroq = viewModel::clearGroqKey,
                onGeminiKeyChange = viewModel::updateGeminiKey,
                onGeminiModelSelect = viewModel::selectGeminiModel,
                onVerifyGemini = viewModel::verifyGeminiKey,
                onClearGemini = viewModel::clearGeminiKey,
                onSaveAndClose = viewModel::saveAiSettingsAndClose,
                onDismiss = { viewModel.setShowSettingsSheet(false) }
            )
        }
    }
}

@Composable
private fun StudioTopBar(
    state: StudioUiState,
    onPickPhoto: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(StudioGlass)
                .border(1.dp, StudioGlassBorder, RoundedCornerShape(24.dp))
                .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(StudioVoid)
                    .border(1.dp, AccentCyan.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(18.dp)) {
                    val w = size.width
                    val h = size.height
                    drawArc(
                        color = AccentCyan,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(w * 0.14f, h * 0.18f),
                        size = Size(w * 0.72f, h * 0.68f)
                    )
                    drawLine(
                        color = AccentGold,
                        start = Offset(w * 0.5f, h * 0.04f),
                        end = Offset(w * 0.5f, h * 0.22f),
                        strokeWidth = 2f
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.7f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(w * 0.28f, h * 0.18f),
                        size = Size(w * 0.44f, h * 0.68f),
                        style = Stroke(width = 1.4f)
                    )
                    drawLine(
                        color = AccentCyan,
                        start = Offset(w * 0.08f, h * 0.56f),
                        end = Offset(w * 0.92f, h * 0.56f),
                        strokeWidth = 1.6f
                    )
                    drawCircle(color = AccentGold, radius = 1.6f, center = Offset(w * 0.18f, h * 0.78f))
                    drawCircle(color = AccentGold, radius = 1.6f, center = Offset(w * 0.5f, h * 0.86f))
                    drawCircle(color = AccentGold, radius = 1.6f, center = Offset(w * 0.82f, h * 0.78f))
                }
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = state.activeModelBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(StudioGlass)
                .border(1.dp, StudioGlassBorder, RoundedCornerShape(24.dp))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("top_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "API sozlamalari",
                    tint = TextPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
            IconButton(
                onClick = onPickPhoto,
                modifier = Modifier.testTag("top_pick_photo_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = stringResource(R.string.cd_new_photo),
                    tint = TextPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyStudioPrompt(
    selectedBitmap: Bitmap?,
    onPickPhoto: () -> Unit,
    onGenerate: () -> Unit
) {
    Column(
        modifier = Modifier
            .widthIn(max = 320.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(StudioGlass)
            .border(1.dp, StudioGlassBorder, RoundedCornerShape(28.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (selectedBitmap != null) {
            val img = remember(selectedBitmap) { selectedBitmap.asImageBitmap() }
            Image(
                bitmap = img,
                contentDescription = stringResource(R.string.original_photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, AccentCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onGenerate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentIndigo,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("generate_3d_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.generate_3d), style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Boshqa rasm tanlash",
                style = MaterialTheme.typography.bodyMedium,
                color = AccentCyan,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onPickPhoto)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("change_photo_link")
            )
        } else {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(AccentCyan.copy(alpha = 0.25f), AccentIndigo.copy(alpha = 0.25f)))
                    )
                    .border(1.dp, AccentCyan.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ViewInAr,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Rasmni 3D modelga aylantiring",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Istalgan rasmni yuklang — ilova billingsiz va internetsiz birinchi 3D nuqtalar bulutini, keyin karkas va haqiqiy rangli 360° modelni quradi.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onPickPhoto,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentCyan,
                    contentColor = Color(0xFF04131E)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("pick_photo_button")
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.pick_photo), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun StudioActionBar(
    onPickNewPhoto: () -> Unit,
    onReplayAnimation: () -> Unit,
    onResetCamera: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(StudioGlass)
            .border(1.dp, StudioGlassBorder, RoundedCornerShape(28.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0x1AFFFFFF))
                .clickable(onClick = onPickNewPhoto)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("action_new_photo"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AddPhotoAlternate,
                contentDescription = null,
                tint = AccentCyan,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.change_photo),
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onReplayAnimation,
                modifier = Modifier.testTag("action_replay_animation")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_replay_animation),
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(
                onClick = onResetCamera,
                modifier = Modifier.testTag("action_reset_camera")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = stringResource(R.string.cd_reset_view),
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Button(
            onClick = onExport,
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentIndigo,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .height(44.dp)
                .testTag("open_export_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.export_model),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun BottomModelStrip(
    modelId: String?,
    objectName: String?,
    hasModel: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xE60E1117))
            .border(width = 1.dp, color = Color(0x14FFFFFF))
            .clickable(enabled = hasModel, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("model_info_strip"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (hasModel) "${modelId.orEmpty()} • ${objectName.orEmpty()}" else "Image-to-3D • Offline & Bepul PBR Engine",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.model_info),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (hasModel) AccentGold else TextSecondary
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = if (hasModel) AccentGold else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
