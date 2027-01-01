package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Grid4x4
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.StudioViewMode
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.StudioGlass
import com.example.ui.theme.StudioGlassBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun MaterialToolbar(
    selectedMode: StudioViewMode,
    autoRotate: Boolean,
    enabled: Boolean,
    onSelectMode: (StudioViewMode) -> Unit,
    onToggleAutoRotate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(StudioGlass)
            .border(1.dp, StudioGlassBorder, RoundedCornerShape(28.dp))
            .padding(vertical = 6.dp, horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        StudioViewMode.entries.forEach { mode ->
            val isSelected = selectedMode == mode && enabled
            val ringBg by animateColorAsState(
                targetValue = if (isSelected) Color(0x33FFFFFF) else Color.Transparent,
                animationSpec = tween(180),
                label = "tool_ring"
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ringBg)
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) AccentCyan.copy(alpha = 0.7f) else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable(
                        enabled = enabled,
                        role = Role.RadioButton,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = true, radius = 24.dp),
                        onClick = { onSelectMode(mode) }
                    )
                    .semantics { contentDescription = mode.label }
                    .testTag("mode_${mode.id}"),
                contentAlignment = Alignment.Center
            ) {
                ShaderSwatchIcon(
                    mode = mode,
                    enabled = enabled,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))
        HorizontalDivider(
            modifier = Modifier.width(24.dp),
            thickness = 1.dp,
            color = StudioGlassBorder
        )
        Spacer(modifier = Modifier.height(2.dp))

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (autoRotate && enabled) AccentCyan.copy(alpha = 0.18f) else Color.Transparent)
                .border(
                    width = if (autoRotate && enabled) 1.dp else 0.dp,
                    color = if (autoRotate && enabled) AccentCyan.copy(alpha = 0.65f) else Color.Transparent,
                    shape = CircleShape
                )
                .clickable(
                    enabled = enabled,
                    role = Role.Switch,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, radius = 24.dp),
                    onClick = onToggleAutoRotate
                )
                .semantics { contentDescription = "Avtomatik aylanish" }
                .testTag("toggle_auto_rotate"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (autoRotate) Icons.Rounded.AutoMode else Icons.Rounded.PauseCircleOutline,
                contentDescription = null,
                tint = when {
                    !enabled -> Color(0xFF475569)
                    autoRotate -> AccentCyan
                    else -> TextSecondary
                },
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
private fun ShaderSwatchIcon(
    mode: StudioViewMode,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val alpha = if (enabled) 1f else 0.30f
    when (mode) {
        StudioViewMode.WIREFRAME -> {
            Icon(
                imageVector = Icons.Rounded.Grid4x4,
                contentDescription = null,
                tint = (if (enabled) TextPrimary else Color(0xFF475569)).copy(alpha = alpha),
                modifier = modifier.size(20.dp)
            )
        }
        StudioViewMode.POINT_CLOUD -> {
            Icon(
                imageVector = Icons.Rounded.Grain,
                contentDescription = null,
                tint = (if (enabled) AccentCyan else Color(0xFF475569)).copy(alpha = alpha),
                modifier = modifier.size(21.dp)
            )
        }
        else -> {
            Canvas(modifier = modifier) {
                val r = size.minDimension / 2f
                val highlight = Offset(size.width * 0.36f, size.height * 0.32f)
                val colors = when (mode) {
                    StudioViewMode.SOLID -> listOf(
                        Color(0xFFFFFFFF).copy(alpha = alpha),
                        Color(0xFFCBD5E1).copy(alpha = alpha),
                        Color(0xFF475569).copy(alpha = alpha)
                    )
                    StudioViewMode.METALLIC -> listOf(
                        Color(0xFFF8FAFC).copy(alpha = alpha),
                        Color(0xFF64748B).copy(alpha = alpha),
                        Color(0xFF0F172A).copy(alpha = alpha)
                    )
                    StudioViewMode.NORMAL -> listOf(
                        Color(0xFF67E8F9).copy(alpha = alpha),
                        Color(0xFF818CF8).copy(alpha = alpha),
                        Color(0xFFEC4899).copy(alpha = alpha)
                    )
                    StudioViewMode.CLAY -> listOf(
                        Color(0xFFD6D3D1).copy(alpha = alpha),
                        Color(0xFF78716C).copy(alpha = alpha),
                        Color(0xFF292524).copy(alpha = alpha)
                    )
                    StudioViewMode.WARM_MATCAP -> listOf(
                        Color(0xFFFDE68A).copy(alpha = alpha),
                        AccentGold.copy(alpha = alpha),
                        Color(0xFF92400E).copy(alpha = alpha)
                    )
                    else -> listOf(AccentCyan.copy(alpha = alpha), Color(0xFF1E293B).copy(alpha = alpha))
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = colors,
                        center = highlight,
                        radius = r * 1.45f
                    ),
                    radius = r * 0.88f
                )
            }
        }
    }
}
