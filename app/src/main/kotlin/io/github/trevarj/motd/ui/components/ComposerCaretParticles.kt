package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class ComposerCaretParticles(
    private val style: ComposerCaretTrailStyle,
) {
    private val samplesPerBurst =
        when (style) {
            ComposerCaretTrailStyle.BLAZE -> 30
            ComposerCaretTrailStyle.LIGHTNING -> 6 * 37 + 9
            ComposerCaretTrailStyle.RAILGUN -> 1
            ComposerCaretTrailStyle.PIXIEDUST -> 23 * 8
            else -> error("Not a particle style: $style")
        }
    private val samples = FloatArray(ComposerCaretTorpedo.BurstCount * samplesPerBurst)
    private var counter = 0
    private val vertices = FloatArray(12)
    private val colors = IntArray(6)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private var head = Offset.Zero
    private var forward = Offset.Zero
    private var side = Offset.Zero
    private var travel = 0f

    fun emit(slot: Int) {
        val seed = ++counter * 0x9e3779b9.toInt()
        var j = slot * samplesPerBurst
        when (style) {
            ComposerCaretTrailStyle.BLAZE -> {
                repeat(10) { i ->
                    val s = seed + 7 * i
                    samples[j++] = noise(s)
                    samples[j++] = noise(s + 1) - 0.5f
                    samples[j++] = 0.25f + noise(s + 2)
                }
            }

            ComposerCaretTrailStyle.LIGHTNING -> {
                for (epoch in 0..6) {
                    val offset = 37 * epoch
                    val lastJag = if (epoch == 6) 8 else 12
                    for (i in 1..lastJag) samples[j + offset + i] = noise(seed + offset + i)
                    if (epoch < 6) {
                        for (i in 1..8) samples[j + offset + i + 19] = noise(seed + offset + i + 19)
                    }
                }
            }

            ComposerCaretTrailStyle.RAILGUN -> {
                samples[j] = noise(seed)
            }

            ComposerCaretTrailStyle.PIXIEDUST -> {
                repeat(23) { i ->
                    val s = seed + 11 * i
                    samples[j++] = (i + noise(s)) / 23f
                    samples[j++] = 0.47f + 0.53f * noise(s + 1)
                    samples[j++] = noise(s + 2) - 0.5f
                    samples[j++] = noise(s + 3) - 0.24f
                    samples[j++] = 23f + noise(s + 4) * 21f
                    samples[j++] = 6.28f * noise(s + 5)
                    samples[j++] = 0.047f + noise(s + 6) * 0.10f
                    samples[j++] = noise(s + 7)
                }
            }

            else -> {
                error("Not a particle style: $style")
            }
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
        if (age >= 1f) return
        head = anchor
        forward = direction
        side = Offset(-direction.y, direction.x)
        travel = distance
        val j = slot * samplesPerBurst
        when (style) {
            ComposerCaretTrailStyle.BLAZE -> canvas.blaze(j, em, age)
            ComposerCaretTrailStyle.LIGHTNING -> canvas.lightning(j, em, age)
            ComposerCaretTrailStyle.RAILGUN -> canvas.railgun(j, em, age)
            ComposerCaretTrailStyle.PIXIEDUST -> canvas.pixiedust(j, em, age)
            else -> error("Not a particle style: $style")
        }
    }

    private fun at(
        t: Float,
        lateral: Float,
        drift: Float = 0f,
    ): Offset = head - forward * (travel * t + drift) + side * lateral

    private fun Canvas.blaze(
        start: Int,
        em: Float,
        age: Float,
    ) {
        val fade = (1f - age) * (1f - age)
        val phase = 6f * samples[start] - 7f * age
        var previous = head
        var oldRim = Offset.Zero
        var oldHeat = 0
        var oldCore = 0
        for (i in 0..9) {
            val t = i / 9f
            val curl = sin(11f * t + phase)
            val p = at(t, em * 0.19f * curl * t, em * age * 0.31f) - Offset(0f, em * (0.20f + age * 0.72f) * t)
            val rim = side * (em * (0.20f + curl * 0.075f) * sin(PI.toFloat() * t) + 1f)
            val green = 0.55f - 0.42f * t
            val alpha = fade * (1f - t) * 0.84f
            val heat = Color.argb(alpha, 1f, green, 0.025f)
            val core = Color.argb(alpha, 1f, green + (0.96f - green) * 0.62f, 0.025f + (0.35f - 0.025f) * 0.62f)
            if (i > 0) {
                ribbon(previous, p, oldRim, rim, oldHeat, heat)
                ribbon(previous, p, oldRim * 0.45f, rim * 0.45f, oldCore, core)
            }
            previous = p
            oldRim = rim
            oldHeat = heat
            oldCore = core
        }
        var j = start
        repeat(10) {
            val t = samples[j++]
            val p = at(t, em * samples[j++] * (0.35f + age), em * age * 0.7f) - Offset(0f, em * (0.08f + age) * samples[j++])
            val r = maxOf(0.8f, em * 0.085f * (1f - 0.5f * t))
            dot(p, r, r * (1.3f + age), Color.argb(fade, 1f, 0.52f + 0.38f * t, 0.07f))
        }
    }

    private fun Canvas.lightning(
        start: Int,
        em: Float,
        age: Float,
    ) {
        val steps = (travel / (0.34f * em)).toInt().coerceIn(4, 13)
        val j = start + (age * 6f).toInt() * 37
        val flash = (1f - age) * (0.72f + 0.28f * samples[j + 1])
        val core = maxOf(0.85f, 0.061f * em)
        var previous = head
        var priorWidth = 1f
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            val jag = if (i == steps) 0f else (if (i % 2 == 1) -1f else 1f) * (0.25f + samples[j + i])
            val p = at(t, jag * em * 0.18f)
            val width = 1f - 0.77f * t
            arc(previous, p, side, priorWidth, width, core, flash)
            if (i == steps / 3 || i == 2 * steps / 3) {
                val reach = (if (i == steps / 3) em else -em) * (0.32f + 0.22f * samples[j + i + 19])
                val elbow = p + side * (reach * 0.56f) - forward * (em * 0.20f)
                val tip = p + side * reach - forward * (em * (0.38f + 0.32f * samples[j + i + 37]))
                val fork = tip - p
                val normal = Offset(-fork.y, fork.x) / fork.getDistance()
                arc(p, elbow, normal, width * 0.74f, width * 0.53f, core, flash)
                arc(elbow, tip, normal, width * 0.53f, 0f, core, flash)
            }
            previous = p
            priorWidth = width
        }
    }

    private fun Canvas.arc(
        a: Offset,
        b: Offset,
        normal: Offset,
        wa: Float,
        wb: Float,
        core: Float,
        flash: Float,
    ) {
        val ra = normal * (wa * core)
        val rb = normal * (wb * core)
        ribbon(
            a,
            b,
            ra * 3.4f,
            rb * 3.4f,
            Color.argb(wa * flash * 0.74f, 0.14f, 0.52f, 1f),
            Color.argb(wb * flash * 0.74f, 0.14f, 0.52f, 1f),
        )
        ribbon(a, b, ra, rb, Color.argb(wa * flash, 0.83f, 0.96f, 1f), Color.argb(wb * flash, 0.83f, 0.96f, 1f))
    }

    private fun Canvas.railgun(
        start: Int,
        em: Float,
        age: Float,
    ) {
        val tau = 2f * PI.toFloat()
        val turns = (travel / (2.3f * em)).coerceIn(0.85f, 3f)
        val count = (travel / (0.19f * em)).toInt().coerceIn(9, 25)
        val phase = tau * (samples[start] + age * 0.9f)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1)
            val angle = phase + tau * turns * t
            val spread = sin(angle) * em * (0.14f + 0.30f * t) * (1f + 0.42f * age)
            val depthOffset = 0.5f * cos(angle)
            val drift = em * (0.16f + age * 0.87f) * t
            for (strand in 0..1) {
                val sign = if (strand == 0) -1f else 1f
                val depth = 0.5f + sign * depthOffset
                val p = at(t, sign * spread, drift)
                val r = maxOf(1f, em * (0.074f + (0.16f - 0.074f) * depth)) * (1f - age * 0.36f)
                val alpha = (1f - age) * (0.32f + 0.56f * depth) * (1f - 0.44f * t)
                val dye = if (strand == 0) Color.argb(alpha, 0.90f, 0.48f, 1f) else Color.argb(alpha, 0.51f, 0.90f, 1f)
                dot(p, r, r, dye)
            }
        }
    }

    private fun Canvas.pixiedust(
        start: Int,
        em: Float,
        age: Float,
    ) {
        for (i in 0 until 23) {
            val j = start + i * 8
            val life = samples[j + 1]
            if (age >= life) continue
            val p = at(samples[j], samples[j + 2] * em * (0.65f + age * 1.06f), samples[j + 3] * em * (0.30f + age * 0.78f)) - Offset(0f, em * age * 0.32f)
            val twinkle = 0.5f + 0.5f * sin(age * samples[j + 4] + samples[j + 5])
            val alpha = (1f - age / life) * (0.25f + 0.75f * twinkle * twinkle)
            val r = maxOf(0.85f, em * samples[j + 6])
            val mix = samples[j + 7]
            dot(p, r, r, Color.argb(alpha, 1f, 0.64f + 0.34f * mix, 0.92f - 0.24f * mix))
            if (i % 4 == 0 && twinkle > 0.58f) {
                val arm = r * (1.5f + twinkle)
                val white = Color.argb(alpha * 0.65f, 1f, 0.98f, 0.87f)
                dot(p, arm, 1f, white)
                dot(p, 1f, arm, white)
            }
        }
    }

    private fun Canvas.ribbon(
        a: Offset,
        b: Offset,
        ra: Offset,
        rb: Offset,
        ca: Int,
        cb: Int,
    ) {
        row(0, a, ra)
        row(6, b, rb)
        colors[1] = ca
        colors[4] = cb
        paint.color = Color.WHITE
        drawBitmapMesh(whitePixel, 2, 1, vertices, 0, colors, 0, paint)
    }

    private fun row(
        i: Int,
        p: Offset,
        rim: Offset,
    ) {
        vertices[i] = p.x + rim.x
        vertices[i + 1] = p.y + rim.y
        vertices[i + 2] = p.x
        vertices[i + 3] = p.y
        vertices[i + 4] = p.x - rim.x
        vertices[i + 5] = p.y - rim.y
    }

    private fun Canvas.dot(
        p: Offset,
        rx: Float,
        ry: Float,
        dye: Int,
    ) {
        rect.set(p.x - rx, p.y - ry, p.x + rx, p.y + ry)
        paint.color = dye
        drawBitmap(sparkMask, null, rect, paint)
    }

    private companion object {
        const val TextureSize = 128
        val whitePixel = Bitmap.createBitmap(intArrayOf(Color.WHITE), 1, 1, Bitmap.Config.ARGB_8888)
        val sparkMask =
            Bitmap
                .createBitmap(
                    IntArray(TextureSize * TextureSize) { i ->
                        val u = (i % TextureSize + 0.5f) * (2f / TextureSize) - 1f
                        val v = (i / TextureSize + 0.5f) * (2f / TextureSize) - 1f
                        val s = (u * u + v * v).coerceAtMost(1f)
                        Color.argb(1f - s * s * (3f - 2f * s), 1f, 1f, 1f)
                    },
                    TextureSize,
                    TextureSize,
                    Bitmap.Config.ARGB_8888,
                ).extractAlpha()

        fun noise(seed: Int): Float {
            var n = (seed xor (seed ushr 16)) * 0x7feb352d
            n = (n xor (n ushr 15)) * 0x846ca68b.toInt()
            return ((n xor (n ushr 16)) ushr 8) * (1f / 16777216f)
        }
    }
}
