package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Rect
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal class ComposerCaretMotion(
    private val style: ComposerCaretTrailStyle,
) {
    private var current = FloatArray(8)
    private var previous = FloatArray(8)
    private val end = FloatArray(8)
    private val alignment = FloatArray(4)
    private val mesh = FloatArray(32)
    private val colors = IntArray(16)
    private var shutterMs = 0f
    private val paint = Paint()
    private var moving = false

    fun retarget(
        from: Rect,
        target: Rect,
    ) {
        if (!moving) {
            setCorners(current, from)
            shutterMs = 0f
        }
        setCorners(end, target)
        moving = !current.contentEquals(end)
    }

    fun clear() {
        moving = false
    }

    fun draw(
        canvas: Canvas,
        ink: Int,
        elapsedMs: Float,
    ): Boolean {
        if (!moving) return false
        if (elapsedMs <= 0f) {
            paintFrame(canvas, ink)
            return true
        }
        val scratch = previous
        previous = current
        current = scratch
        val cx = (end[0] + end[2]) * 0.5f
        val cy = (end[1] + end[5]) * 0.5f
        var low = Float.POSITIVE_INFINITY
        var high = Float.NEGATIVE_INFINITY
        for (i in 0..3) {
            val k = 2 * i
            val dx = end[k] - previous[k]
            val dy = end[k + 1] - previous[k + 1]
            current[k] = dx
            current[k + 1] = dy
            val length = sqrt(dx * dx + dy * dy)
            val dot = if (length > 0f) (dx * (end[k] - cx) + dy * (end[k + 1] - cy)) / length else 0f
            alignment[i] = dot
            low = minOf(low, dot)
            high = maxOf(high, dot)
        }
        moving = false
        for (i in 0..3) {
            val direction = if (high > low) (alignment[i] - low) / (high - low) else 0f
            val remaining = 2f.pow(-10f * elapsedMs / (400f - 300f * direction))
            val k = 2 * i
            val dx = current[k] * remaining
            val dy = current[k + 1] * remaining
            current[k] = end[k] - dx
            current[k + 1] = end[k + 1] - dy
            moving = moving || abs(dx) >= 0.5f || abs(dy) >= 0.5f
        }
        if (!moving) {
            end.copyInto(current)
            return false
        }
        shutterMs = elapsedMs
        paintFrame(canvas, ink)
        return true
    }

    private fun paintFrame(
        canvas: Canvas,
        ink: Int,
    ) {
        if (style == ComposerCaretTrailStyle.CLASSIC) {
            colors.fill(ink, 0, 4)
            canvas.drawBitmapMesh(white, 1, 1, current, 0, colors, 0, paint)
        } else if (shutterMs > 0f) {
            drawBlur(canvas, ink, shutterMs)
        }
    }

    private fun drawBlur(
        canvas: Canvas,
        ink: Int,
        elapsedMs: Float,
    ) {
        var travelSquared = 0f
        for (k in 0..6 step 2) {
            val dx = previous[k] - current[k]
            val dy = previous[k + 1] - current[k + 1]
            travelSquared = maxOf(travelSquared, dx * dx + dy * dy)
        }
        if (travelSquared == 0f) return
        val travel = sqrt(travelSquared)
        val exposure = minOf(1f, 16f / maxOf(1f, elapsedMs), 13f / maxOf(1f, travel))
        val taps = (1f + travel * exposure).toInt().coerceIn(2, 8)
        for (tap in taps - 1 downTo 0) {
            val t = tap.toFloat() / (taps - 1)
            val shutter = exposure * t
            val feather = 0.6f + 0.65f * t
            val opacity = if (tap == 0) 0.73f else 0.69f * (1f - 0.78f * t) / (taps - 1)
            val tint = (ink and 0xffffff) or ((Color.alpha(ink) * opacity).roundToInt() shl 24)
            for (i in 0..3) {
                val right = i % 2 == 1
                val bottom = i >= 2
                val k = 2 * i
                val x = current[k] + (previous[k] - current[k]) * shutter
                val y = current[k + 1] + (previous[k + 1] - current[k + 1]) * shutter
                val ox = if (right) x + feather else x - feather
                val oy = if (bottom) y + feather else y - feather
                val outer = (if (bottom) 12 else 0) + (if (right) 3 else 0)
                val inwardX = if (right) -1 else 1
                val inwardY = if (bottom) -4 else 4
                setVertex(outer, ox, oy, 0)
                setVertex(outer + inwardX, ox, oy, 0)
                setVertex(outer + inwardY, ox, oy, 0)
                setVertex(outer + inwardX + inwardY, x, y, tint)
            }
            canvas.drawBitmapMesh(white, 3, 3, mesh, 0, colors, 0, paint)
        }
    }

    private fun setVertex(
        i: Int,
        x: Float,
        y: Float,
        color: Int,
    ) {
        mesh[2 * i] = x
        mesh[2 * i + 1] = y
        colors[i] = color
    }

    private fun setCorners(
        out: FloatArray,
        rect: Rect,
    ) {
        for (i in 0..3) {
            out[2 * i] = if (i % 2 == 0) rect.left else rect.right
            out[2 * i + 1] = if (i < 2) rect.top else rect.bottom
        }
    }

    private companion object {
        val white = Bitmap.createBitmap(intArrayOf(Color.WHITE), 1, 1, Bitmap.Config.ARGB_8888)
    }
}
