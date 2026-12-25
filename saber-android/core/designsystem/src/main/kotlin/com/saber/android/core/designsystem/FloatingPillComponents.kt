package com.saber.android.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Translucent floating pill/capsule surface modeled after Notewise's floating toolbar chrome.
 * Floats cleanly above the canvas with hairline specular border and dual-depth shadow.
 */
@Composable
fun FloatingPillSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    elevation: Dp = 8.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val ext = SaberThemeExtras.colors
    Surface(
        modifier = modifier.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.14f),
            spotColor = Color.Black.copy(alpha = 0.18f),
        ),
        shape = shape,
        color = ext.pillBackground,
        border = BorderStroke(0.75.dp, ext.pillBorder),
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

/**
 * Zero-reflow spring-animated popover container anchored over the canvas.
 */
@Composable
fun AnchoredPopoverContainer(
    visible: Boolean,
    modifier: Modifier = Modifier,
    transformOrigin: TransformOrigin = TransformOrigin(0.5f, 0f),
    content: @Composable BoxScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(SaberMotion.quickSnapSpring()) + scaleIn(
            initialScale = 0.92f,
            transformOrigin = transformOrigin,
            animationSpec = SaberMotion.standardSpring(),
        ),
        exit = fadeOut(SaberMotion.quickSnapSpring()) + scaleOut(
            targetScale = 0.94f,
            transformOrigin = transformOrigin,
            animationSpec = SaberMotion.quickSnapSpring(),
        ),
    ) {
        FloatingPillSurface(
            shape = RoundedCornerShape(SaberRadius.Lg),
            elevation = 14.dp,
            contentPadding = PaddingValues(14.dp),
            content = content,
        )
    }
}

/**
 * Tactile spring-scaled icon button used across floating toolbars and capsules.
 */
@Composable
fun PillIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = SaberMotion.standardSpring(),
        label = "pillBtnScale",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> Color.Transparent
        },
        animationSpec = SaberMotion.quickSnapSpring(),
        label = "pillBtnBg",
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f)
            tint != null -> tint
            selected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = SaberMotion.quickSnapSpring(),
        label = "pillBtnFg",
    )

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fgColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * One-tap color swatch dot for Quick Control Pill & Popovers.
 */
@Composable
fun ColorSwatchDot(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 24.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.86f
            selected -> 1.12f
            else -> 1f
        },
        animationSpec = SaberMotion.bouncySpring(),
        label = "swatchScale",
    )
    val ringColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = modifier
            .size(diameter + 6.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = ringColor,
                shape = CircleShape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(diameter)
                .clip(CircleShape)
                .background(color),
        )
    }
}
