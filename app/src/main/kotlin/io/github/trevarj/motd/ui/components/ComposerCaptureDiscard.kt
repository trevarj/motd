package io.github.trevarj.motd.ui.components

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.bestOnColor
import java.nio.ByteBuffer
import java.nio.ShortBuffer
import kotlin.math.ceil
import kotlin.math.sqrt

internal class DiscardShoulder(
    val hold: VoiceHold,
    val host: VoiceGestureHost,
    val canSwitch: Boolean,
    val draft: TextFieldValue,
    val pillRadius: Dp,
) {
    val reveal = hold.reveal.value
    var pill by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    val retreat = Animatable(0f)
    val fraction get() = FastOutSlowInEasing.transform((retreat.value / 0.8f).coerceAtMost(1f))
    val controlsAlpha get() = ((retreat.value - 0.6f) / 0.4f).coerceIn(0f, 1f)
    val hideControls by derivedStateOf { controlsAlpha == 0f }
    val pillAlpha get() = ((retreat.value - 0.8f) / 0.1f).coerceIn(0f, 1f)
    val shellAlpha get() = ((1f - retreat.value) / 0.1f).coerceAtMost(1f)
}

/** One draw-only pass above both the native editor and the replaceable capture dock. */
internal class CaptureMotion {
    var source: LayoutCoordinates? = null
    var snapshot: ((IntSize) -> CaptureInk?)? = null
    private var active by mutableStateOf<Release?>(null)
    val discard get() = active?.discard

    private class Release(
        val hold: VoiceHold,
        val centerInWindow: Offset,
        val color: Color,
        val discard: DiscardShoulder?,
        val ink: InkSnapshot?,
    ) {
        val width = hold.geometry.span + hold.endGap
        val mic = hold.centerInWindow(hold.geometry.direction)
        val headroom = hold.geometry.topSpace + centerInWindow.y - mic.y
    }

    fun play(
        hold: VoiceHold,
        discard: DiscardShoulder?,
        color: Color,
        density: Density,
        direction: LayoutDirection,
    ) {
        val face = (if (discard != null) hold.trash else hold.grip)?.takeIf { it.isAttached } ?: return
        val center = face.localToWindow(Offset(face.size.width / 2f, face.size.height / 2f))
        val ink = if (discard != null) sampleInk(center, density, direction) else null
        active = Release(hold, center, color, discard, ink)
    }

    private fun sampleInk(
        center: Offset,
        density: Density,
        direction: LayoutDirection,
    ): InkSnapshot? {
        val from = source?.takeIf { it.isAttached } ?: return null
        if (from.size.width == 0 || from.size.height == 0) return null
        val ink = snapshot?.invoke(from.size) ?: return null
        return ink.freeze(from.localToWindow(ink.origin) - center, density, direction)
    }

    @Composable
    fun overlay(
        host: VoiceGestureHost,
        dock: VoiceHold?,
        shoulder: DiscardShoulder?,
    ): Modifier {
        val release = active ?: return Modifier
        if (release.discard !== shoulder || (dock != null && dock !== release.hold)) {
            SideEffect { if (active === release) active = null }
            return Modifier
        }
        val shear =
            if (shoulder != null) {
                val resources = LocalResources.current
                remember(release) { InkShear(ShearField.load(resources), release.color, release.ink, release.headroom) }
            } else {
                null
            }
        val progress = remember(release) { Animatable(0f) }
        LaunchedEffect(release) {
            val duration = if (shear != null) 700 else MotdMotion.StandardDurationMs
            progress.animateTo(1f, tween(duration, easing = LinearEasing))
            shoulder?.retreat?.animateTo(1f, tween(MotdMotion.StandardDurationMs, easing = LinearEasing))
            if (active === release) active = null
        }
        return Modifier
            .onGloballyPositioned {
                if (active !== release) return@onGloballyPositioned
                val moved = shoulder != null && release.hold.centerInWindow(release.hold.geometry.direction) != release.mic
                if (it.size.width != release.width || moved) active = null
            }.drawWithContent {
                drawContent()
                if (size.width != release.width.toFloat() || !host.root.isAttached || active !== release) return@drawWithContent
                val center = host.root.windowToLocal(release.centerInWindow)
                val phase = progress.value
                if (shear != null) {
                    shear.draw(this, center, phase)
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

private class InkSnapshot(
    val image: ImageBitmap,
    val width: Float,
    val height: Float,
    val offset: Offset,
)

private fun CaptureInk.freeze(
    offset: Offset,
    density: Density,
    direction: LayoutDirection,
): InkSnapshot {
    val pitch = maxOf(1f, sqrt(size.width.toFloat() * size.height / 65536f), maxOf(size.width, size.height) / 1024f)
    val width = (size.width / pitch).toInt().coerceAtLeast(1)
    val height = (size.height / pitch).toInt().coerceAtLeast(1)
    val image = ImageBitmap(width, height)
    val rtl = direction == LayoutDirection.Rtl
    CanvasDrawScope().draw(density, direction, Canvas(image), size.toSize()) {
        val sx = width.toFloat() / size.width
        val sy = height.toFloat() / size.height
        translate(if (rtl) width.toFloat() else 0f) {
            scale(if (rtl) -sx else sx, sy, pivot = Offset.Zero, block = paint)
        }
    }
    val left = if (rtl) -offset.x - size.width else offset.x
    return InkSnapshot(image, size.width / density.density, size.height / density.density, Offset(left, offset.y) / density.density)
}

private class ShearField(
    val poses: ShortBuffer,
    val bin: Bitmap,
) {
    val columns = poses[0].toInt()
    val rows = poses[1].toInt()
    val vertices = (columns + 1) * (rows + 1)
    val frames = IntArray(poses[2].toInt())

    init {
        var index = 3
        for (frame in frames.indices) {
            frames[frame] = index
            index += 4 + 3 * vertices * poses[index + 3]
            index += 1 + 9 * poses[index]
        }
    }

    companion object {
        private var cached: ShearField? = null

        fun load(resources: Resources): ShearField =
            cached ?: resources.openRawResource(R.raw.ink_shear).use {
                val bin = ImageBitmap.imageResource(resources, R.drawable.discard_bin).asAndroidBitmap()
                ShearField(ByteBuffer.wrap(it.readBytes()).asShortBuffer(), bin).also { field -> cached = field }
            }
    }
}

private class InkShear(
    private val field: ShearField,
    color: Color,
    ink: InkSnapshot?,
    private val headroom: Float,
) {
    private val source = ink?.let { InkFragments(field, it) }
    private val tile = Rect()
    private val face = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        val contrast = bestOnColor(color).red
        val bias = contrast * 255f
        val gain = 255f / 172f
        val red = (color.red - contrast) * gain
        val green = (color.green - contrast) * gain
        val blue = (color.blue - contrast) * gain
        val matrix = floatArrayOf(red, 0f, 0f, 0f, bias, 0f, green, 0f, 0f, bias, 0f, 0f, blue, 0f, bias, 0f, 0f, 0f, 1f, 0f)
        paint.colorFilter = ColorMatrixColorFilter(matrix)
    }

    fun draw(
        scope: DrawScope,
        center: Offset,
        phase: Float,
    ) {
        val frame = (phase * field.frames.size).toInt()
        if (frame >= field.frames.size) return
        val data = field.poses
        val index = field.frames[frame]
        val alpha = data[index + 2].toInt()
        if (alpha == 0) return
        val pose = data[index].toInt()
        val edge = field.bin.width / 4
        val x = pose % 4 * edge
        val y = pose / 4 * edge
        val room = headroom / scope.density
        val fit = minOf(1f, room / 28f)
        val scale = fit * data[index + 1] / 1024f
        tile.set(x, y, x + edge, y + edge)
        face.set(-22f * scale, -30f * scale, 22f * scale, 14f * scale)
        paint.alpha = alpha
        val canvas = scope.drawContext.canvas.nativeCanvas
        canvas.save()
        canvas.clipRect(0f, center.y - headroom, scope.size.width, scope.size.height)
        canvas.translate(center.x, center.y)
        canvas.scale(if (scope.layoutDirection == LayoutDirection.Rtl) -scope.density else scope.density, scope.density)
        canvas.drawBitmap(field.bin, tile, face, paint)
        source?.draw(canvas, index + 3, room, fit)
        canvas.restore()
    }
}

private class InkFragments(
    private val field: ShearField,
    private val ink: InkSnapshot,
) {
    private val bitmap = ink.image.asAndroidBitmap()
    private val vertices = FloatArray(2 * field.vertices)
    private val colors = IntArray(field.vertices)
    private val fragments = Array(3) { Path() }
    private val pigments: IntArray
    private val coverage = BooleanArray(128 * 128)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        val pixels = IntArray(bitmap.width * bitmap.height)
        ink.image.readPixels(pixels)
        var sample = 0
        for (uv in coverage.indices) {
            val x = ((uv and 127) * 2 + 1) * bitmap.width / 256
            val y = ((uv shr 7) * 2 + 1) * bitmap.height / 256
            val pixel = pixels[y * bitmap.width + x]
            coverage[uv] = pixel ushr 24 > 32
            if (pixel ushr 24 > sample ushr 24) sample = pixel
        }
        val color = Color(sample)
        pigments = intArrayOf(sample, lerp(color, Color.White, 0.4f).toArgb(), lerp(color, Color.Black, 0.24f).toArgb())
    }

    fun draw(
        canvas: android.graphics.Canvas,
        start: Int,
        room: Float,
        scale: Float,
    ) {
        val data = field.poses
        var index = start
        if (data[index++].toInt() != 0) {
            val stepX = ink.width / field.columns
            val stepY = ink.height / field.rows
            var vertex = 0
            for (row in 0..field.rows) {
                val y = ink.offset.y + row * stepY
                val lift = minOf(1f, (room + y) / 28f) / 128f
                for (col in 0..field.columns) {
                    vertices[2 * vertex] = ink.offset.x + col * stepX + data[index++] / 128f
                    vertices[2 * vertex + 1] = y + data[index++] * lift
                    colors[vertex++] = (data[index++].toInt() shl 24) or 0xffffff
                }
            }
            paint.color = android.graphics.Color.WHITE
            canvas.drawBitmapMesh(bitmap, field.columns, field.rows, vertices, 0, colors, 0, paint)
        }
        val count = data[index++].toInt()
        if (count == 0) return
        for (path in fragments) path.rewind()
        canvas.clipOutRect(-7f * scale, -4.5f * scale, 7f * scale, 10f * scale)
        for (i in 0 until count) {
            val tag = data[index++].toInt() and 0xffff
            val uv = tag and 0x3fff
            if (!coverage[uv]) {
                index += 8
                continue
            }
            val path = fragments[tag shr 14]
            val rx = data[index++] / 32767f
            val ry = data[index++] / 32767f
            val x = (ink.offset.x + ((uv and 127) + 0.5f) * ink.width / 128f) * rx
            val base = (ink.offset.y + ((uv shr 7) + 0.5f) * ink.height / 128f) * ry
            val lift = if (ry == 0f) scale else ((room + base - 7f) / 52f).coerceIn(0f, 1f)
            val y = base + 6.6f * (lift - scale) * (1f - ry)
            val dy = lift / 128f
            path.moveTo(x + data[index++] / 128f, y + data[index++] * dy)
            path.lineTo(x + data[index++] / 128f, y + data[index++] * dy)
            path.lineTo(x + data[index++] / 128f, y + data[index++] * dy)
            path.close()
        }
        for (i in fragments.indices) {
            if (fragments[i].isEmpty) continue
            paint.color = pigments[i]
            canvas.drawPath(fragments[i], paint)
        }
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
