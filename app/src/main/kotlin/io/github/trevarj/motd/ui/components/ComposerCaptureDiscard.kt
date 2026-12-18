package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** One draw-only pass above both the native editor and the replaceable capture dock. */
internal class CaptureMotion {
    var source: LayoutCoordinates? = null
    var snapshot: ((IntSize) -> CaptureInk?)? = null
    private var active by mutableStateOf<Release?>(null)

    private class Release(
        val hold: VoiceHold,
        val centerInWindow: Offset,
        val discard: Boolean,
        val color: Color,
        val dust: List<Grain>,
    ) {
        val width = hold.geometry.span + hold.endGap
    }

    fun play(
        hold: VoiceHold,
        discard: Boolean,
        color: Color,
        density: Density,
        direction: LayoutDirection,
    ) {
        val face = (if (discard) hold.trash else hold.grip)?.takeIf { it.isAttached } ?: return
        val center = face.localToWindow(Offset(face.size.width / 2f, face.size.height / 2f))
        val dust = if (discard) sampleInk(center, density, direction) else emptyList()
        active = Release(hold, center, discard, color, dust)
    }

    private fun sampleInk(
        center: Offset,
        density: Density,
        direction: LayoutDirection,
    ): List<Grain> {
        val from = source?.takeIf { it.isAttached } ?: return emptyList()
        if (from.size.width == 0 || from.size.height == 0) return emptyList()
        val ink = snapshot?.invoke(from.size) ?: return emptyList()
        return ink.grains(from.localToWindow(ink.origin) - center, density, direction)
    }

    @Composable
    fun overlay(
        host: VoiceGestureHost,
        dock: VoiceHold?,
    ): Modifier {
        val release = active ?: return Modifier
        // Finishing keeps its dock. A new capture must never inherit an old release.
        if (dock != null && dock !== release.hold) {
            SideEffect { active = null }
            return Modifier
        }
        val progress = remember(release) { Animatable(0f) }
        LaunchedEffect(release) {
            val duration = MotdMotion.StandardDurationMs + if (release.discard) MotdMotion.MicroDurationMs else 0
            progress.animateTo(1f, tween(duration, easing = LinearEasing))
            if (active === release) active = null
        }
        return Modifier
            .onSizeChanged { if (it.width != release.width && active === release) active = null }
            .drawWithContent {
                drawContent()
                if (size.width != release.width.toFloat()) return@drawWithContent
                // The shoulder can collapse between the up event and the first paint.
                val center = host.root.windowToLocal(release.centerInWindow)
                val phase = progress.value
                if (release.discard) {
                    disperse(release.dust, center, phase)
                    firework(center, release.color, phase)
                } else {
                    gravityBrake(center, release.color, phase)
                }
            }
    }
}

internal class CaptureInk(
    val size: IntSize,
    val origin: Offset,
    val paint: DrawScope.() -> Unit,
)

@Composable
internal fun Modifier.discardSource(
    motion: CaptureMotion?,
    snapshot: (IntSize) -> CaptureInk?,
): Modifier {
    if (motion == null) return this
    val current by rememberUpdatedState(snapshot)
    DisposableEffect(motion) {
        motion.snapshot = { current(it) }
        onDispose {
            motion.source = null
            motion.snapshot = null
        }
    }
    return onPlaced { motion.source = it }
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

private class Grain(
    val origin: Offset,
    val color: Color,
    val radius: Float,
    val delay: Float,
    val kick: Offset,
    val drift: Offset,
)

private const val MaxSamples = 2048

private fun CaptureInk.grains(
    offset: Offset,
    density: Density,
    direction: LayoutDirection,
): List<Grain> {
    // Rasterize directly at grain resolution, keeping the original layout and clipping.
    // Even a scrolled, multiline preview needs only one small readback on release.
    val dp = density.density
    val pitch = maxOf(dp, sqrt(size.width.toFloat() * size.height / MaxSamples))
    val columns = (size.width / pitch).toInt().coerceIn(1, MaxSamples)
    val rows = (size.height / pitch).toInt().coerceIn(1, MaxSamples)
    val dx = size.width.toFloat() / columns
    val dy = size.height.toFloat() / rows
    val image = ImageBitmap(columns, rows)
    CanvasDrawScope().draw(density, direction, Canvas(image), size.toSize()) {
        scale(1f / dx, 1f / dy, pivot = Offset.Zero, block = paint)
    }
    val pixels = IntArray(columns * rows)
    image.readPixels(pixels)
    val grains = ArrayList<Grain>()
    val random = Random(columns * 31 + rows)
    val sign = if (direction == LayoutDirection.Ltr) 1f else -1f
    val diameter = minOf(dx, dy, 2f * dp)
    for (i in pixels.indices) {
        val pixel = pixels[i]
        if (pixel ushr 24 == 0) continue
        val x = (i % columns + 0.5f) * dx
        val y = (i / columns + 0.5f) * dy
        val across = if (sign > 0) x / size.width else 1f - x / size.width
        // A ragged front travels away from Trash. Neighbours ride the same eddy
        // after their separate initial impulses have run out.
        val eddy = sin((x + y * 0.6f) / (11f * dp))
        val lift = 20f + 5f * eddy + 12f * random.nextFloat()
        grains.add(
            Grain(
                origin = offset + Offset(x, y),
                color = Color(pixel),
                radius = diameter * (0.54f + 0.18f * random.nextFloat()),
                delay = 0.30f * across + 0.055f * random.nextFloat(),
                kick = Offset(18f * random.nextFloat() - 9f, 9f * random.nextFloat() - 4.5f) * dp,
                drift = Offset(sign * (7f + 6f * eddy), -lift) * dp,
            ),
        )
    }
    return grains
}

private fun DrawScope.disperse(
    grains: List<Grain>,
    center: Offset,
    phase: Float,
) {
    for (i in grains.indices) {
        val grain = grains[i]
        val t = ((phase - grain.delay) / (1f - grain.delay)).coerceAtLeast(0f)
        val impulse = t * (2f - t)
        val position = center + grain.origin + grain.kick * impulse + grain.drift * t
        val fade = t * t * (3f - 2f * t)
        drawCircle(grain.color, grain.radius * (1f - 0.65f * fade), position, alpha = 1f - fade)
    }
}

private class Spark(
    val origin: Offset,
    val travel: Offset,
    val width: Float,
    val lifetime: Float,
)

private val sparks by lazy(LazyThreadSafetyMode.NONE) {
    val random = Random(31)
    val count = 28
    Array(count) { i ->
        val angle = (i + random.nextFloat()) * (2 * PI / count)
        val ray = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        val origin = ray * (13f + random.nextFloat() * 4f)
        // Let the plume rise above the dock, but stay out of the restored editor.
        val end = Offset(ray.x * 22.5f, ray.y * (29f + 17f * random.nextFloat()))
        Spark(origin, end - origin, 1.1f + 1.7f * random.nextFloat(), 0.68f + 0.32f * random.nextFloat())
    }
}

private fun DrawScope.trail(
    color: Color,
    head: Offset,
    tail: Offset,
    width: Float,
    alpha: Float,
) {
    drawLine(color, head, tail, width * 0.58f, StrokeCap.Round, alpha = alpha * 0.48f)
    drawLine(color, head, head + (tail - head) * 0.4f, width, StrokeCap.Round, alpha = alpha)
}

private fun DrawScope.firework(
    center: Offset,
    color: Color,
    phase: Float,
) {
    for (spark in sparks) {
        val t = phase / spark.lifetime
        if (t >= 1f) continue
        val remaining = 1f - t
        val flight = 1f - remaining * remaining * remaining
        val rise = t * (13f - 10f * t)
        val tail = center + (spark.origin + spark.travel * flight - Offset(0f, rise)) * density
        val head = tail + spark.travel * (0.22f * remaining * remaining * density)
        trail(color, head, tail, spark.width * density * (1f - t * 0.6f), 0.9f * (1f - t * t))
    }
}

private fun DrawScope.gravityBrake(
    center: Offset,
    color: Color,
    phase: Float,
) {
    // Four small streams curve into the corners of the stop face. Their tails
    // shorten as they brake, leaving the actual progress or review unobstructed.
    val orbit = (1f - phase / 0.78f).coerceAtLeast(0f)
    val light = minOf(1f, 0.4f + phase * 2.4f, orbit * 3f)
    val settle = minOf((phase - 0.48f) / 0.2f, (1f - phase) / 0.32f)
    for (i in 0..3) {
        val normal = Offset(if (i < 2) 1f else -1f, if (i % 2 == 0) 1f else -1f)
        val corner = center + normal * (13.5f * density)
        if (orbit > 0f) {
            val tangent = Offset(-normal.y, normal.x)
            for (lane in -1..1) {
                val lead = lane == 0
                val reach = normal * (if (lead) 10f else 8f)
                val bend = 6f * lane + 4f * orbit
                val head = corner + (reach + tangent * bend) * (orbit * density)
                val tail = head + (reach + tangent * (bend + 4f * orbit)) * (0.35f * orbit * density)
                val width = if (lead) 2.2f else 1.35f
                trail(color, head, tail, width * density, if (lead) light else light * 0.64f)
            }
        }
        if (settle <= 0f) continue
        val arm = normal * (4.5f * density)
        drawLine(color, corner, corner - Offset(arm.x, 0f), 1.6.dp.toPx(), StrokeCap.Round, alpha = settle)
        drawLine(color, corner, corner - Offset(0f, arm.y), 1.6.dp.toPx(), StrokeCap.Round, alpha = settle)
    }
}
