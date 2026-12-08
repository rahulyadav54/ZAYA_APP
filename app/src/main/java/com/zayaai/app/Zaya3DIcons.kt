package com.zayaai.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zayaai.app.ui.theme.*

/**
 * Centralized 3D Glossy Glassmorphic Icon Renderer for AI ZAYA.
 * Uses consistent top-left studio lighting, soft drop shadow, volumetric gradient tile,
 * frosted inner highlight, and dimensional iconography with zero purple/blue/cyan.
 */
@Composable
fun Zaya3DIcon(
    icon: ImageVector,
    contentDescription: String,
    gradientColors: List<Color>,
    size: Dp = 50.dp,
    iconSize: Dp = 25.dp,
    accentSparkleColor: Color = SoftGold
) {
    val safeColors = if (gradientColors.size >= 2) gradientColors else listOf(BurntOrange, DeepTerracotta)

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        // Back 3D extruded depth plate (tilted softly underneath for dimensional depth)
        Box(
            modifier = Modifier
                .size(size - 4.dp)
                .offset(x = 2.dp, y = 3.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            safeColors.last().copy(alpha = 0.45f),
                            ChampagneGold.copy(alpha = 0.35f)
                        )
                    )
                )
        )

        // Primary volumetric glossy 3D tile
        Box(
            modifier = Modifier
                .size(size - 2.dp)
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(15.dp),
                    ambientColor = safeColors.first().copy(alpha = 0.35f),
                    spotColor = safeColors.last().copy(alpha = 0.45f)
                )
                .clip(RoundedCornerShape(15.dp))
                .background(
                    Brush.linearGradient(
                        colors = safeColors,
                        start = Offset(0f, 0f),
                        end = Offset(140f, 140f)
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.72f),
                            ChampagneGold.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.18f)
                        )
                    ),
                    shape = RoundedCornerShape(15.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            // Glossy top-left glass specular sheen + soft lower rim glow
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.38f),
                            Color.White.copy(alpha = 0.04f),
                            Color.Transparent
                        )
                    ),
                    topLeft = Offset(size.toPx() * 0.06f, size.toPx() * 0.05f),
                    size = Size(this.size.width * 0.88f, this.size.height * 0.48f),
                    cornerRadius = CornerRadius(24f, 24f)
                )
                drawCircle(
                    color = accentSparkleColor.copy(alpha = 0.42f),
                    radius = this.size.minDimension * 0.09f,
                    center = Offset(this.size.width * 0.80f, this.size.height * 0.22f)
                )
            }

            // Soft shadow under foreground glyph for 3D embossed feel
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.Black.copy(alpha = 0.18f),
                modifier = Modifier
                    .size(iconSize)
                    .offset(x = 1.dp, y = 1.5.dp)
            )
            // Crisp white 3D foreground glyph
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Reusable Luxury Glassmorphic Card container following AI ZAYA tokens.
 */
@Composable
fun ZayaGlassCard(
    modifier: Modifier = Modifier,
    isDark: Boolean = LocalIsDarkTheme.current,
    cornerRadius: Dp = 20.dp,
    borderColor: Color? = null,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = if (isDark) DarkSurface else WhiteSurface.copy(alpha = 0.96f),
        border = BorderStroke(
            width = 1.dp,
            color = borderColor ?: if (isDark) DarkBorder else WarmBorder
        ),
        shadowElevation = if (isDark) 0.dp else 4.dp
    ) {
        content()
    }
}

/**
 * Champagne Gold Pro Badge ("👑 Pro" when subscribed, or Free prompt meter/Upgrade pill).
 */
@Composable
fun ChampagneProBadge(
    modifier: Modifier = Modifier,
    isPro: Boolean = false,
    remainingFreePrompts: Int = 2,
    onClick: (() -> Unit)? = null
) {
    val label = if (isPro) "👑 Pro" else if (remainingFreePrompts > 0) "✨ $remainingFreePrompts Free" else "Upgrade"
    Surface(
        modifier = modifier.then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
        ),
        shape = RoundedCornerShape(50.dp),
        color = if (isPro) WarmIvory else Color.White,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                if (isPro) listOf(ChampagneGold, SoftGold, ChampagneGold)
                else listOf(BurntOrange, WarmCoral, ChampagneGold)
            )
        ),
        shadowElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.horizontalGradient(
                        if (isPro) listOf(SoftGold.copy(alpha = 0.55f), ChampagneGold.copy(alpha = 0.35f))
                        else listOf(WarmIvory, SoftGold.copy(alpha = 0.25f))
                    )
                )
                .padding(horizontal = 9.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Text(
                text = label,
                color = if (isPro) DeepTerracotta else BurntOrange,
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
            )
        }
    }
}
