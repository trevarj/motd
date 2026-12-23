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
    private val poses = Array(MaxWakes) { Matrix() }
    private val bounds = Array(MaxWakes) { RectF() }
    private val births = LongArray(MaxWakes)
    private val spans = LongArray(MaxWakes)
    private val peaks = FloatArray(MaxWakes)
    private val transform = FloatArray(9).apply { this[8] = 1f }
    private var forward = Offset.Zero
    private var count = 0
    private var next = 0
    override var endsAt = 0L
        private set

    override fun emit(
        previous: Rect,
        target: Rect,
        distance: Float,
        em: Float,
        born: Long,
        span: Long,
        variation: Float,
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
        val length = (distance + 0.62f * em).coerceIn(1.05f * em, 2.72f * em) * (1f + 0.08f * variation)
        val halfHeight = (0.75f - 0.075f * variation) * em
        bounds[next].set(-length, -halfHeight, 0f, halfHeight)
        births[next] = born
        spans[next] = span
        peaks[next] = 204f + 14f * variation
        next = (next + 1) % MaxWakes
        count = minOf(count + 1, MaxWakes)
        endsAt = born + span
        for (slot in 0 until count) endsAt = maxOf(endsAt, births[slot] + spans[slot])
    }

    override fun clear() {
        count = 0
        next = 0
        forward = Offset.Zero
    }

    override fun draw(
        canvas: Canvas,
        now: Long,
        ink: Int,
    ) {
        for (order in count - 1 downTo 0) {
            val slot = (next + MaxWakes - order - 1) % MaxWakes
            val age = ((now - births[slot]) / spans[slot].toFloat()).coerceAtLeast(0f)
            if (age >= 1f) continue
            val remaining = 1f - age
            val alpha = (peaks[slot] * remaining * remaining * (1f + 2f * age)).roundToInt()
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
        const val MaxWakes = 4
    }
}
