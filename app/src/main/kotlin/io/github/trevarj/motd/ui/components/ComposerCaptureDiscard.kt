package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random

internal class CaptureDiscard {
    var field: LayoutCoordinates? = null
    var source: LayoutCoordinates? = null
    var snapshot: ((IntSize) -> CaptureInk?)? = null
    var burst by mutableStateOf<Burst?>(null)

    class Burst(
        val windowOrigin: Offset,
        val ink: ImageBitmap,
    )

    fun scatter(
        density: Density,
        direction: LayoutDirection,
    ) {
        val from = source?.takeIf { it.isAttached } ?: return
        if (from.size.width == 0 || from.size.height == 0) return
        val ink = snapshot?.invoke(from.size) ?: return
        val image = ImageBitmap(ink.size.width, ink.size.height)
        CanvasDrawScope().draw(density, direction, Canvas(image), ink.size.toSize(), block = ink.paint)
        burst = Burst(from.localToWindow(ink.origin), image)
    }
}

internal class CaptureInk(
    val size: IntSize,
    val origin: Offset,
    val paint: DrawScope.() -> Unit,
)

@Composable
internal fun Modifier.discardSource(
    discard: CaptureDiscard?,
    snapshot: (IntSize) -> CaptureInk?,
): Modifier {
    if (discard == null) return this
    val current by rememberUpdatedState(snapshot)
    DisposableEffect(discard) {
        discard.snapshot = { current(it) }
        onDispose {
            discard.source = null
            discard.snapshot = null
        }
    }
    return onPlaced { discard.source = it }
}

internal fun spokenInk(
    layout: TextLayoutResult,
    draft: String,
    selection: TextRange,
    caret: Int,
    scroll: Int,
    viewport: IntSize,
): CaptureInk? {
    val words = layout.layoutInput.text.text
    val suffix = draft.length - selection.max
    val start = selection.min
    val gap = words.length - caret - suffix
    if (start >= caret || gap !in 0..1 || !words.regionMatches(0, draft, 0, start) || !words.regionMatches(caret + gap, draft, selection.max, suffix)) return null
    val first = maxOf(start, layout.getLineStart(layout.getLineForVerticalPosition(scroll.toFloat())))
    val end = minOf(caret, layout.getLineEnd(layout.getLineForVerticalPosition((scroll + viewport.height).toFloat())))
    if (first >= end) return null
    val path = layout.getPathForRange(first, end)
    val bounds = path.getBounds()
    val left = maxOf(0, bounds.left.toInt())
    val top = maxOf(scroll, bounds.top.toInt())
    val right = minOf(viewport.width, ceil(bounds.right).toInt())
    val bottom = minOf(scroll + viewport.height, ceil(bounds.bottom).toInt())
    if (right <= left || bottom <= top) return null
    return CaptureInk(IntSize(right - left, bottom - top), Offset(left.toFloat(), (top - scroll).toFloat())) {
        translate(-left.toFloat(), -top.toFloat()) {
            clipPath(path) { drawText(layout) }
        }
    }
}

private class Fragment(
    val offset: IntOffset,
    val size: IntSize,
    val travel: Offset,
    val delay: Float,
)

@Composable
internal fun BoxScope.DiscardMotion(
    discard: CaptureDiscard,
    frozen: Boolean,
) {
    val burst = discard.burst ?: return
    val progress = remember(burst) { Animatable(0f) }
    LaunchedEffect(burst) {
        progress.animateTo(1f, tween(MotdMotion.StandardDurationMs + MotdMotion.MicroDurationMs, easing = LinearEasing))
        discard.burst = null
    }
    if (frozen) return
    Spacer(
        Modifier.matchParentSize().clipToBounds().drawWithCache {
            val image = burst.ink
            val step = maxOf(4.dp.roundToPx(), (image.width + 47) / 48, (image.height + 15) / 16)
            val columns = (image.width + step - 1) / step
            val rows = (image.height + step - 1) / step
            val random = Random(image.width xor image.height)
            val fragments =
                Array(columns * rows) { index ->
                    val left = index % columns * step
                    val top = index / columns * step
                    Fragment(
                        IntOffset(left, top),
                        IntSize(minOf(step, image.width - left), minOf(step, image.height - top)),
                        Offset((2 * random.nextFloat() - 1) * 9.dp.toPx(), -9.dp.toPx() - random.nextFloat() * 19.dp.toPx()),
                        random.nextFloat() * 0.26f,
                    )
                }
            onDrawBehind {
                val field = discard.field?.takeIf { it.isAttached } ?: return@onDrawBehind
                val origin = field.windowToLocal(burst.windowOrigin)
                val phase = progress.value
                for (part in fragments) {
                    val t = ((phase - part.delay) / (1f - part.delay)).coerceAtLeast(0f)
                    val shrink = 1f - t * t
                    val width = (part.size.width * shrink).roundToInt()
                    val height = (part.size.height * shrink).roundToInt()
                    if (width == 0 || height == 0) continue
                    drawImage(
                        image,
                        srcOffset = part.offset,
                        srcSize = part.size,
                        dstOffset = IntOffset((origin.x + part.offset.x + part.travel.x * t).roundToInt(), (origin.y + part.offset.y + part.travel.y * t).roundToInt()),
                        dstSize = IntSize(width, height),
                        alpha = 1f - t,
                        filterQuality = FilterQuality.None,
                    )
                }
            }
        },
    )
}
