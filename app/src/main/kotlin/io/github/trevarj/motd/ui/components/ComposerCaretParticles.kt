package io.github.trevarj.motd.ui.components

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.core.graphics.withMatrix
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import kotlin.math.roundToInt

internal class ComposerCaretParticles(
    style: ComposerCaretTrailStyle,
) : ComposerCaretEffect {
    private val atlas = style.caretBitmap()
    private val width = atlas.width / 2
    private val height = width * 3 / 4
    override val frameCount = atlas.height / height * 2
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = android.graphics.Rect()
    private val poses = Array(Opacity.size) { Matrix() }
    private val bounds = Array(Opacity.size) { RectF() }
    private val births = LongArray(Opacity.size)
    private val transform = FloatArray(9).apply { this[8] = 1f }
    private var forward = Offset.Zero
    private var count = 0
    private var next = 0

    override fun emit(
        previous: Rect,
        target: Rect,
        distance: Float,
        em: Float,
        born: Long,
        span: Float,
    ) {
        val head = target.center
        val axis = (head - previous.center) / distance
        if (axis.x * forward.x + axis.y * forward.y < 0f) clear()
        forward = axis
        val upright = if (axis.x < 0f) -1f else 1f
        transform[0] = axis.x
        transform[1] = -axis.y * upright
        transform[2] = head.x
        transform[3] = axis.y
        transform[4] = axis.x * upright
        transform[5] = head.y
        poses[next].setValues(transform)
        val length = (distance + 0.62f * em).coerceIn(1.05f * em, 2.95f * em)
        bounds[next].set(-length, -0.75f * em, 0f, 0.75f * em)
        births[next] = born
        next = (next + 1) % births.size
        count = minOf(count + 1, births.size)
    }

    override fun clear() {
        count = 0
        forward = Offset.Zero
    }

    override fun draw(
        canvas: Canvas,
        now: Long,
        span: Float,
        ink: Int,
    ) {
        for (order in count - 1 downTo 0) {
            val slot = (next + births.size - order - 1) % births.size
            val age = (now - births[slot]) / span
            if (age >= 1f) continue
            val alpha = (Opacity[order] * (1f - age) * (1f - 0.3f * age)).roundToInt()
            if (alpha == 0) continue
            val frame = (age * frameCount).toInt().coerceAtMost(frameCount - 1)
            val left = frame % 2 * width
            val top = frame / 2 * height
            source.set(left, top, left + width, top + height)
            paint.alpha = alpha
            canvas.withMatrix(poses[slot]) { drawBitmap(atlas, source, bounds[slot], paint) }
        }
    }

    private companion object {
        val Opacity =
            FloatArray(4).apply {
                this[0] = 255f * 0.9f
                for (i in 1 until size) this[i] = this[i - 1] * 0.68f
            }
    }
}
