package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun Modifier.twoStepTrack(
    second: Boolean,
    durationMillis: Int,
    active: Color,
    inactive: Color = Color.Transparent,
    gap: Dp = 4.dp,
): Modifier {
    val target = if (second) 1f else 0f
    val enabled = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    if (!enabled) return stepTrack(2, active, inactive, gap) { target }
    val position by animateFloatAsState(target, tween(durationMillis), label = "Step position")
    return stepTrack(2, active, inactive, gap) { position }
}

internal fun Modifier.stepTrack(
    steps: Int,
    active: Color,
    inactive: Color,
    gap: Dp = 4.dp,
    position: () -> Float,
): Modifier =
    drawBehind {
        val spacing = gap.roundToPx().toFloat()
        val width = (size.width - (steps - 1) * spacing) / steps
        if (width <= 0f) return@drawBehind
        val shape = Size(width, size.height)
        val radius = CornerRadius(minOf(width, size.height) / 2f)
        val stride = width + spacing
        if (inactive != Color.Transparent) {
            repeat(steps) { drawRoundRect(inactive, Offset(it * stride, 0f), shape, radius) }
        }
        val index = position().coerceIn(0f, (steps - 1).toFloat())
        val physicalIndex = if (layoutDirection == LayoutDirection.Ltr) index else steps - 1 - index
        drawRoundRect(active, Offset(physicalIndex * stride, 0f), shape, radius)
    }
