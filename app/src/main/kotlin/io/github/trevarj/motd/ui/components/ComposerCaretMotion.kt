package io.github.trevarj.motd.ui.components

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.core.graphics.withSave
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import kotlin.math.abs
import kotlin.math.roundToInt

internal class ComposerCaretMotion(
    style: ComposerCaretTrailStyle,
) : ComposerCaretEffect {
    private val curve = style.caretAsset("bin").use { it.readBytes() }
    private val lastSample = curve.size / 3 - 1
    override val frameCount = lastSample / 4
    private val shutter = if (style == ComposerCaretTrailStyle.MOTION_BLUR) style.caretBitmap().extractAlpha() else null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val taper = if (shutter == null) Path() else null
    private val bounds = if (shutter != null) RectF() else null
    private var target = Rect.Zero
    private var origin = Offset.Zero
    private var birth = 0L
    private var duration = 1L
    private var accent = 0f
    private var moving = false
    override val endsAt: Long
        get() = birth + duration

    override fun emit(
        previous: Rect,
        target: Rect,
        distance: Float,
        em: Float,
        born: Long,
        span: Long,
        variation: Float,
    ) {
        origin = if (moving) head(position(born)) else previous.center
        this.target = target
        birth = born
        duration = span
        accent = variation
        moving = true
    }

    override fun clear() {
        moving = false
    }

    private fun position(now: Long): Float = ((now - birth) / duration.toFloat()).coerceIn(0f, 1f) * lastSample

    private fun sample(
        position: Float,
        channel: Int,
    ): Float {
        val index = position.toInt().coerceAtMost(lastSample - 1)
        val start = index * 3 + channel
        val a = curve[start].toInt() and 255
        val b = curve[start + 3].toInt() and 255
        return (a + (b - a) * (position - index)) / 255f
    }

    private fun head(position: Float) = origin + (target.center - origin) * sample(position, 0)

    override fun draw(
        canvas: Canvas,
        now: Long,
        ink: Int,
    ) {
        val position = position(now)
        val alpha = (Color.alpha(ink) * sample(position, 2) * (1f + 0.1f * accent)).roundToInt()
        if (alpha == 0) return
        val stretch = sample(position, 1) * (1f + 0.1f * accent)
        val delta = target.center - origin
        val em = target.height
        paint.color = ink
        paint.alpha = alpha
        if (shutter == null) {
            val path = checkNotNull(taper)
            val root = if (delta.x < 0f) target.right else target.left
            val y = target.center.y
            val reach = -delta.x.coerceIn(-0.82f * em, 0.82f * em) * (1f - sample(position, 0) + 0.32f * stretch)
            val height = em * (0.28f + 0.12f * stretch - 0.018f * accent)
            val tip = minOf(abs(reach) * 0.35f, em * 0.09f)
            path.rewind()
            path.moveTo(root, y - height)
            path.quadTo(root + reach * 0.25f, y - tip, root + reach * 0.85f, y - tip)
            path.quadTo(root + reach * 1.15f, y, root + reach * 0.85f, y + tip)
            path.quadTo(root + reach * 0.25f, y + tip, root, y + height)
            path.close()
            canvas.drawPath(path, paint)
        } else {
            val rect = checkNotNull(bounds)
            val head = head(position)
            val length = target.width + minOf(abs(delta.x), em * 1.25f) * stretch
            val half = (em + minOf(abs(delta.y), em * 0.5f) * stretch) / 2f
            val right = target.width * 0.5f
            rect.set(right - length, -half, right, half)
            canvas.withSave {
                translate(head.x, head.y)
                if (delta.x < 0f) scale(-1f, 1f)
                drawBitmap(shutter, null, rect, paint)
            }
        }
    }
}
