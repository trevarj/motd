package io.github.trevarj.motd.ui.components

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
    private val bounds = RectF()
    private var target = Rect.Zero
    private var origin = Offset.Zero
    private var birth = 0L
    private var moving = false

    override fun emit(
        previous: Rect,
        target: Rect,
        distance: Float,
        em: Float,
        born: Long,
        span: Float,
    ) {
        origin = if (moving) head(position(born, span)) else previous.center
        this.target = target
        birth = born
        moving = true
    }

    override fun clear() {
        moving = false
    }

    private fun position(
        now: Long,
        span: Float,
    ): Float = ((now - birth) / span).coerceIn(0f, 1f) * lastSample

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
        span: Float,
        ink: Int,
    ) {
        val position = position(now, span)
        val alpha = (Color.alpha(ink) * sample(position, 2)).roundToInt()
        if (alpha == 0) return
        val head = head(position)
        val stretch = sample(position, 1)
        val delta = target.center - origin
        val em = target.height
        paint.color = ink
        paint.alpha = alpha
        if (shutter == null) {
            val half = (target.width + minOf(abs(delta.x) * 0.58f, em * 0.34f) * stretch) / 2f
            val h = em * (0.5f - 0.046f * stretch)
            val radius = target.width / 6f
            canvas.drawRoundRect(head.x - half, head.y - h, head.x + half, head.y + h, radius, radius, paint)
        } else {
            val length = target.width + minOf(abs(delta.x), em * 1.25f) * stretch
            val half = (em + minOf(abs(delta.y), em * 0.5f) * stretch) / 2f
            val right = target.width * 0.5f
            bounds.set(right - length, -half, right, half)
            canvas.withSave {
                translate(head.x, head.y)
                if (delta.x < 0f) scale(-1f, 1f)
                drawBitmap(shutter, null, bounds, paint)
            }
        }
    }
}
