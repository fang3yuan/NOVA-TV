package com.novatv.app.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.Text
import com.novatv.app.R
import com.novatv.app.core.theme.NovaColors

/**
 * Signature monoline NOVA TV emblem and wordmark with pink-to-violet gradient.
 */
@Composable
fun NovaBrandMark(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (compact) {
        Canvas(modifier = modifier.size(34.dp)) {
            val w = size.width
            val h = size.height
            val gradient = Brush.horizontalGradient(
                colors = listOf(
                    NovaColors.SignaturePink,
                    NovaColors.SignatureRose,
                    NovaColors.SignatureViolet
                )
            )
            val nPath = Path().apply {
                moveTo(w * 0.22f, h * 0.72f)
                lineTo(w * 0.27f, h * 0.24f)
                lineTo(w * 0.72f, h * 0.72f)
                lineTo(w * 0.78f, h * 0.24f)
            }
            val flourishPath = Path().apply {
                moveTo(w * 0.56f, h * 0.82f)
                quadraticTo(w * 0.74f, h * 0.90f, w * 0.86f, h * 0.74f)
            }
            drawPath(
                path = nPath,
                brush = gradient,
                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = flourishPath,
                brush = gradient,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.nova_logo),
                contentDescription = "NOVA TV",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(34.dp)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(NovaColors.GlassSurfaceSubtle)
                    .border(
                        width = 1.dp,
                        brush = novaGlassBorderBrush(focused = false),
                        shape = RoundedCornerShape(7.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "TV",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaColors.VioletTint
                )
            }
        }
    }
}

/**
 * Refined high-contrast primary TV action button.
 * Uses clean Apple-inspired luminous focus states instead of loud neon glows.
 */
@Composable
fun NovaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val shape = RoundedCornerShape(14.dp)
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = ButtonDefaults.shape(shape = shape),
        scale = ButtonDefaults.scale(focusedScale = 1.03f),
        colors = ButtonDefaults.colors(
            containerColor = NovaColors.PurplePrimary.copy(alpha = 0.88f),
            contentColor = NovaColors.TextPrimary,
            focusedContainerColor = NovaColors.TextPrimary,
            focusedContentColor = NovaColors.Obsidian,
            pressedContainerColor = NovaColors.PurpleDeep,
            pressedContentColor = NovaColors.TextPrimary
        ),
        border = ButtonDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(1.5.dp, Color.White),
                shape = shape
            )
        )
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(9.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/**
 * Frosted translucent glass secondary TV button with delicate specular edge highlight.
 */
@Composable
fun NovaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val shape = RoundedCornerShape(14.dp)
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = OutlinedButtonDefaults.shape(shape = shape),
        scale = OutlinedButtonDefaults.scale(focusedScale = 1.03f),
        colors = OutlinedButtonDefaults.colors(
            containerColor = NovaColors.GlassSurface,
            contentColor = NovaColors.TextPrimary,
            focusedContainerColor = NovaColors.GlassFocused,
            focusedContentColor = NovaColors.TextPrimary,
            pressedContainerColor = NovaColors.IndigoBase.copy(alpha = 0.92f),
            pressedContentColor = NovaColors.VioletTint
        ),
        border = OutlinedButtonDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, novaGlassBorderBrush(focused = false)),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(1.5.dp, novaGlassBorderBrush(focused = true)),
                shape = shape
            )
        )
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(9.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/**
 * Whisper-quiet frosted glass status tag for technical metadata & connection indicators.
 */
@Composable
fun NovaAccentTag(
    label: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (highlighted) {
            NovaColors.PurpleDeep.copy(alpha = 0.56f)
        } else {
            NovaColors.GlassSurfaceSubtle
        },
        animationSpec = tween(durationMillis = 200),
        label = "tagContainerColor"
    )
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(
                width = 1.dp,
                brush = if (highlighted) {
                    Brush.linearGradient(
                        listOf(
                            NovaColors.VioletSoft.copy(alpha = 0.45f),
                            NovaColors.SignatureRose.copy(alpha = 0.28f)
                        )
                    )
                } else {
                    novaGlassBorderBrush(focused = false)
                },
                shape = shape
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (highlighted) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(NovaColors.SignatureRose)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) NovaColors.TextPrimary else NovaColors.VioletTint
        )
    }
}
