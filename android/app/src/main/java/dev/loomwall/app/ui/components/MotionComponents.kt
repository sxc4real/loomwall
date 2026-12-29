package dev.loomwall.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.loomwall.app.ui.theme.LoomColors

/**
 * Tactile spring scale press feedback — subtle, crisp, physically grounded.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BouncyPressBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pressedScale: Float = 0.965f,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var visualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed) {
            // Brief grace window so normal list flings don't trigger scale layers on every card.
            delay(50L)
            visualPressed = true
        } else {
            visualPressed = false
        }
    }
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (visualPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "pressScale",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                if (scale != 1f) {
                    scaleX = scale
                    scaleY = scale
                }
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cb()
                    }
                },
            ),
        content = content,
    )
}

/**
 * Subtle artwork-driven ambient wash at the top of the screen, smoothly
 * cross-fading whenever the featured wallpaper changes.
 */
@Composable
fun AmbientBackdrop(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val p = LoomColors
    val smoothTint by animateColorAsState(
        targetValue = tint,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "ambientTint",
    )
    val alpha = if (p.isDark) 0.24f else 0.20f

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = p.bg)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(smoothTint.copy(alpha = alpha), Color.Transparent),
                center = Offset(size.width * 0.28f, size.height * 0.08f),
                radius = size.width * 1.15f,
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(smoothTint.copy(alpha = alpha * 0.55f), Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.22f),
                radius = size.width * 0.9f,
            )
        )
    }
}

/**
 * Calm AirDrop-inspired concentric pulse rings behind the QR card.
 */
@Composable
fun PairingPulseRings(
    active: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val p1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "p1",
    )
    val p2 by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "p2",
    )

    Canvas(modifier = modifier) {
        if (!active) return@Canvas
        val minR = size.minDimension * 0.30f
        val maxR = size.minDimension * 0.49f
        listOf(p1, p2 % 1f).forEach { progress ->
            val r = minR + (maxR - minR) * progress
            val a = (1f - progress) * 0.22f
            drawCircle(
                color = color.copy(alpha = a),
                radius = r,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

/**
 * Inset-grouped rounded surface container (iOS / Material You clean feel).
 */
@Composable
fun InsetGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LoomColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(p.surface),
        content = content,
    )
}
