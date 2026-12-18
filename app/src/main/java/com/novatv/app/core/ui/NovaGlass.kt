package com.novatv.app.core.ui

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import coil.compose.AsyncImage
import com.novatv.app.core.theme.NovaColors

/**
 * Shared brand accent gradient used sparingly for thin progress indicators,
 * subtle active markers, and signature NOVA details.
 */
fun novaBrandAccentBrush(): Brush = Brush.horizontalGradient(
    colors = listOf(
        NovaColors.SignatureRose,
        NovaColors.SignatureMagenta,
        NovaColors.SignatureViolet
    )
)

/**
 * Diagonal translucent glass sheen giving surfaces subtle optical depth
 * without expensive per-card RenderEffect blurs on scrolling TV lists.
 */
fun novaGlassSheenBrush(
    topAlpha: Float = 0.11f,
    bottomAlpha: Float = 0.03f
): Brush = Brush.linearGradient(
    colors = listOf(
        Color.White.copy(alpha = topAlpha),
        Color.White.copy(alpha = 0.02f),
        NovaColors.SignatureViolet.copy(alpha = bottomAlpha)
    ),
    start = Offset(0f, 0f),
    end = Offset(900f, 900f)
)

/**
 * Fine edge-light border brush mimicking light catching frosted glass edges.
 */
fun novaGlassBorderBrush(focused: Boolean = false): Brush = if (focused) {
    Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.85f),
            NovaColors.VioletSoft.copy(alpha = 0.72f),
            NovaColors.SignatureRose.copy(alpha = 0.45f)
        )
    )
} else {
    Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.22f),
            Color.White.copy(alpha = 0.08f),
            NovaColors.SignatureViolet.copy(alpha = 0.12f)
        )
    )
}

/**
 * Full-bleed atmospheric backdrop for TV screens.
 * Uses Android 12+ RenderEffect blur ONLY on the single background artwork layer
 * (never on individual scrolling cards) to preserve 60fps Android TV scrolling.
 */
@Composable
fun NovaAmbientBackdrop(
    imageUrl: String?,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 28.dp,
    reducedMotion: Boolean = false,
    imageAlpha: Float = 0.42f
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NovaColors.Obsidian)
    ) {
        // Deep midnight indigo atmospheric base glow (very subtle, never neon)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            NovaColors.SignatureViolet.copy(alpha = 0.12f),
                            NovaColors.IndigoBase.copy(alpha = 0.55f),
                            NovaColors.Obsidian
                        ),
                        center = Offset(1150f, 120f),
                        radius = 1200f
                    )
                )
        )

        Crossfade(
            targetState = imageUrl,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else 550),
            label = "ambientBackdropCrossfade"
        ) { url ->
            if (!url.isNullOrBlank()) {
                val blurMod = if (!reducedMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRadius > 0.dp) {
                    Modifier.blur(blurRadius)
                } else {
                    Modifier
                }
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = imageAlpha,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurMod)
                )
            }
        }

        // Layered cinematic dark vignette for rock-solid text legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            NovaColors.Obsidian.copy(alpha = 0.48f),
                            NovaColors.MidnightCanvas.copy(alpha = 0.72f),
                            NovaColors.Obsidian.copy(alpha = 0.96f)
                        )
                    )
                )
        )
    }
}

/**
 * Non-interactive frosted glass container with delicate specular edge and subtle depth.
 */
@Composable
fun NovaGlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    containerColor: Color = NovaColors.GlassSurface,
    borderWidth: Dp = 1.dp,
    elevation: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.65f),
                spotColor = NovaColors.SignatureViolet.copy(alpha = 0.16f)
            )
            .clip(shape)
            .background(containerColor)
            .background(novaGlassSheenBrush())
            .border(
                width = borderWidth,
                brush = novaGlassBorderBrush(focused = false),
                shape = shape
            ),
        content = content
    )
}

/**
 * Interactive frosted glass TV surface with refined D-pad focus response.
 */
@Composable
fun NovaGlassCardSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    focusedScale: Float = 1.02f,
    containerColor: Color = NovaColors.GlassSurface,
    focusedContainerColor: Color = NovaColors.GlassFocused,
    content: @Composable BoxScope.() -> Unit
) {
    val restingContainer = if (selected) {
        NovaColors.PurpleDeep.copy(alpha = 0.52f)
    } else {
        containerColor
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = restingContainer,
            focusedContainerColor = focusedContainerColor,
            pressedContainerColor = NovaColors.IndigoBase.copy(alpha = 0.90f)
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    width = 1.dp,
                    brush = if (selected) {
                        Brush.linearGradient(
                            listOf(
                                NovaColors.VioletSoft.copy(alpha = 0.55f),
                                NovaColors.SignatureRose.copy(alpha = 0.30f)
                            )
                        )
                    } else {
                        novaGlassBorderBrush(focused = false)
                    }
                ),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(1.5.dp, novaGlassBorderBrush(focused = true)),
                shape = shape
            )
        )
    ) {
        Box(
            modifier = Modifier
                .background(novaGlassSheenBrush(topAlpha = if (selected) 0.14f else 0.09f))
        ) {
            content()
        }
    }
}

/**
 * Translucent glass modal card wrapper used by overlays and dialogs.
 */
@Composable
fun NovaGlassModalContainer(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    content: @Composable () -> Unit
) {
    Surface(
        shape = shape,
        colors = SurfaceDefaults.colors(containerColor = NovaColors.GlassModal),
        border = Border(
            border = BorderStroke(1.dp, novaGlassBorderBrush(focused = false)),
            shape = shape
        ),
        modifier = modifier.shadow(
            elevation = 24.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.8f),
            spotColor = NovaColors.SignatureViolet.copy(alpha = 0.22f)
        ),
        content = content
    )
}
