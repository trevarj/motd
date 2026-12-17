package io.github.trevarj.motd.ui.chat

import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import android.graphics.Color as AndroidColor

internal fun WallpaperPattern.inheritedInkLayer(): WallpaperPattern? {
    if (icons.none { it.ink == null }) return null
    if (icons.none { it.ink != null }) return if (ink == null) this else copy(ink = null)
    return copy(ink = null, icons = icons.map { if (it.ink == null) it else it.copy(ink = AndroidColor.TRANSPARENT) })
}

internal fun WallpaperPattern.fixedInkLayer(): WallpaperPattern? {
    if (icons.none { it.ink != null }) return null
    return if (icons.none { it.ink == null }) this else copy(ink = AndroidColor.TRANSPARENT)
}

internal fun resolveWallpaperStyle(
    pattern: WallpaperPattern?,
    scheme: ColorScheme,
): WallpaperStyle {
    val gradient = pattern?.gradient
    val solid = pattern?.background
    val backgrounds =
        when {
            gradient != null -> {
                IntArray(gradient.stops.size) { gradient.stops[it].color }
            }

            solid != null -> {
                intArrayOf(solid)
            }

            else -> {
                val foregrounds = listOf(scheme.onBackground, scheme.onSurface, scheme.onSurfaceVariant)
                val theme = gradientColors(scheme.background, scheme.primary, scheme.secondary, scheme.tertiary, foregrounds)
                IntArray(theme.size) { theme[it].toArgb() }
            }
        }
    val inks =
        if (pattern?.adaptiveInk == true) {
            val wash = if (backgrounds.all { Color(it).luminance() < 0.05f }) Color.White.copy(alpha = 0.52f) else Color.Black.copy(alpha = 0.7f)
            IntArray(backgrounds.size) { wash.compositeOver(Color(backgrounds[it])).toArgb() }
        } else {
            intArrayOf(pattern?.ink ?: scheme.onSurfaceVariant.toArgb())
        }
    val positions = gradient?.stops?.let { stops -> FloatArray(stops.size) { stops[it].position / 100f } }
    return WallpaperStyle(backgrounds, inks, gradient?.angle, positions)
}

internal class WallpaperStyle(
    val backgrounds: IntArray,
    private val inks: IntArray,
    private val angle: Int?,
    private val positions: FloatArray?,
) {
    fun inheritedInkAt(index: Int): Int = inks[if (inks.size == 1) 0 else index]

    fun paint(
        coverage: IntSize,
        texture: Paint?,
        inherited: Paint?,
        fixed: Paint?,
    ): WallpaperPaint {
        val cx = coverage.width / 2f
        val cy = coverage.height / 2f
        val dx: Float
        val dy: Float
        if (angle == null) {
            dx = cx
            dy = cy
        } else {
            val radians = Math.toRadians(angle.toDouble())
            val x = cos(radians).toFloat()
            val y = sin(radians).toFloat()
            val extent = cx * abs(x) + cy * abs(y)
            dx = x * extent
            dy = y * extent
        }

        fun gradient(colors: IntArray) = LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, colors, positions, Shader.TileMode.CLAMP)

        val backdrop =
            Paint().apply {
                if (backgrounds.size == 1) color = backgrounds[0] else shader = gradient(backgrounds)
            }
        val tinted =
            inherited?.let { mask ->
                Paint(mask).apply {
                    if (inks.size == 1) {
                        colorFilter = PorterDuffColorFilter(inks[0], PorterDuff.Mode.SRC_IN)
                    } else {
                        shader = ComposeShader(checkNotNull(mask.shader), gradient(inks), PorterDuff.Mode.SRC_IN)
                    }
                }
            }
        return WallpaperPaint(backdrop, texture, tinted, fixed)
    }
}

internal class WallpaperPaint(
    private val backdrop: Paint,
    private val texture: Paint?,
    private val inherited: Paint?,
    private val fixed: Paint?,
) {
    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
    ) {
        canvas.drawRect(0f, 0f, width, height, backdrop)
        texture?.let { canvas.drawRect(0f, 0f, width, height, it) }
        inherited?.let { canvas.drawRect(0f, 0f, width, height, it) }
        fixed?.let { canvas.drawRect(0f, 0f, width, height, it) }
    }
}
