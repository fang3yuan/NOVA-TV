package com.novatv.app.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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
import androidx.tv.material3.Surface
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
                modifier = Modifier.height(36.dp)
            )
            Text(
                text = "TV",
                style = MaterialTheme.typography.titleMedium,
                color = NovaColors.VioletTint
            )
        }
    }
}

@Composable
fun NovaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = ButtonDefaults.shape(shape = RoundedCornerShape(12.dp)),
        scale = ButtonDefaults.scale(focusedScale = 1.04f),
        colors = ButtonDefaults.colors(
            containerColor = NovaColors.PurplePrimary,
            contentColor = NovaColors.TextPrimary,
            focusedContainerColor = NovaColors.VioletSoft,
            focusedContentColor = NovaColors.Obsidian,
            pressedContainerColor = NovaColors.PurpleDeep,
            pressedContentColor = NovaColors.TextPrimary
        ),
        border = ButtonDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, NovaColors.TextPrimary),
                shape = RoundedCornerShape(12.dp)
            )
        )
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
fun NovaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = OutlinedButtonDefaults.shape(shape = RoundedCornerShape(12.dp)),
        scale = OutlinedButtonDefaults.scale(focusedScale = 1.04f),
        colors = OutlinedButtonDefaults.colors(
            containerColor = NovaColors.IndigoElevated,
            contentColor = NovaColors.TextPrimary,
            focusedContainerColor = NovaColors.IndigoSurface,
            focusedContentColor = NovaColors.TextPrimary,
            pressedContainerColor = NovaColors.IndigoBase,
            pressedContentColor = NovaColors.VioletTint
        ),
        border = OutlinedButtonDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(12.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NovaColors.FocusBorder),
                shape = RoundedCornerShape(12.dp)
            )
        )
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/**
 * Reusable TV status chip for clean unboxed/subtle architectural labels.
 */
@Composable
fun NovaAccentTag(
    label: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (highlighted) NovaColors.PurpleDeep else NovaColors.IndigoElevated,
        animationSpec = tween(durationMillis = 180),
        label = "tagContainerColor"
    )
    Surface(
        shape = RoundedCornerShape(8.dp),
        colors = androidx.tv.material3.SurfaceDefaults.colors(
            containerColor = containerColor
        ),
        border = Border(
            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
            shape = RoundedCornerShape(8.dp)
        ),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = NovaColors.VioletTint,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
