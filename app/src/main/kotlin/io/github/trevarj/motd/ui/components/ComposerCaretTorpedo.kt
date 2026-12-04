package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.withMatrix
import kotlin.math.roundToInt

// Port of BlastIRC's input_caret_trail::torpedo. Coordinates here are burst-local pixels.
internal class ComposerCaretTorpedo {
    private val jitter = FloatArray(BurstCount * SparkCount * 3)
    private var counter = 0
    private val matrix = Matrix()
    private val transform = FloatArray(9).apply { this[8] = 1f }
    private val vertices = FloatArray(18)
    private val colors = IntArray(9)
    private val rect = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun emit(slot: Int) {
        val burstSeed = ++counter * 0x9e3779b9.toInt()
        var j = slot * SparkCount * 3
        for (i in 0 until SparkCount) {
            val seed = burstSeed + 5 * i
            jitter[j++] = (i + noise(seed)) / SparkCount
            jitter[j++] = noise(seed + 1) - 0.5f
            jitter[j++] = 0.6f + noise(seed + 2)
        }
    }

    fun draw(
        canvas: Canvas,
        slot: Int,
        anchor: Offset,
        direction: Offset,
        distance: Float,
        em: Float,
        age: Float,
    ) {
        transform[0] = direction.x
        transform[1] = -direction.y
        transform[2] = anchor.x
        transform[3] = direction.y
        transform[4] = direction.x
        transform[5] = anchor.y
        matrix.setValues(transform)
        canvas.withMatrix(matrix) {
            val fade = (1f - age) * (1f - age)
            // Columns run +rim, center, -rim so Skia's mesh diagonals match the upstream triangles.
            setRow(0, -em * age * 0.6f, 1f)
            setRow(6, -(distance * 0.18f + em * age * 0.98f), em * (0.24f + age * 0.24f))
            setRow(12, -(distance + em * (0.2f + age * 1.65f)), 0f)
            colors[1] = Color.argb(fade * 0.85f, 0.69f, 1f, 0.93f)
            colors[4] = Color.argb(fade * 0.64f, 0.24f, 0.86f, 1f)
            paint.alpha = 255
            drawBitmapMesh(white, 2, 2, vertices, 0, colors, 0, paint)

            val lateral = 0.53f + age * 0.48f
            val drift = em * age
            var j = slot * SparkCount * 3
            repeat(SparkCount) {
                val t = jitter[j++]
                val taper = 1f - t
                val y = jitter[j++] * em * taper * lateral
                val x = -(distance * t + drift * jitter[j++])
                val r = maxOf(1f, em * (0.058f + 0.052f * taper))
                val rx = r * (1.45f + taper + age)
                val ry = r * 0.7f
                rect.set(x - rx, y - ry, x + rx, y + ry)
                paint.alpha = (255f * fade * taper).roundToInt()
                drawBitmap(spark, null, rect, paint)
            }
        }
    }

    private fun setRow(
        i: Int,
        x: Float,
        rim: Float,
    ) {
        vertices[i] = x
        vertices[i + 1] = rim
        vertices[i + 2] = x
        vertices[i + 4] = x
        vertices[i + 5] = -rim
    }

    companion object {
        const val BurstCount = 4
        private const val SparkCount = 20
        private const val TextureSize = 128
        private val white = Bitmap.createBitmap(intArrayOf(Color.WHITE), 1, 1, Bitmap.Config.ARGB_8888)
        private val spark =
            Bitmap.createBitmap(
                IntArray(TextureSize * TextureSize) { i ->
                    val u = (i % TextureSize + 0.5f) * (2f / TextureSize) - 1f
                    val v = (i / TextureSize + 0.5f) * (2f / TextureSize) - 1f
                    val s = (u * u + v * v).coerceAtMost(1f)
                    Color.argb(1f - s * s * (3f - 2f * s), 0.42f, 0.97f, 0.93f)
                },
                TextureSize,
                TextureSize,
                Bitmap.Config.ARGB_8888,
            )

        private fun noise(seed: Int): Float {
            var n = (seed xor (seed ushr 16)) * 0x7feb352d
            n = (n xor (n ushr 15)) * 0x846ca68b.toInt()
            return ((n xor (n ushr 16)) ushr 8) * (1f / 16777216f)
        }
    }
}
