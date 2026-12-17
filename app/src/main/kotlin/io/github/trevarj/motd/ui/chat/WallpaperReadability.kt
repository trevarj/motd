package io.github.trevarj.motd.ui.chat

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperTexture
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.readingInk

internal val LocalWallpaperNeedsReadableBacking = staticCompositionLocalOf { false }

private const val READING_CONTRAST = 4.5

@Composable
internal fun wallpaperNeedsReadableBacking(
    wallpaper: WallpaperRenderSpec,
    photoVisible: Boolean,
): Boolean {
    val pattern = wallpaper.pattern ?: return false
    if (photoVisible) return false
    val scheme = MaterialTheme.colorScheme
    val foreground = readingInk(scheme)
    return remember(scheme, foreground, pattern.background, pattern.gradient, pattern.ink, pattern.adaptiveInk, pattern.intensity, pattern.texture, pattern.icons) {
        wallpaperNeedsReadableBacking(wallpaper, photoVisible, scheme, foreground)
    }
}

internal fun wallpaperNeedsReadableBacking(
    wallpaper: WallpaperRenderSpec,
    photoVisible: Boolean,
    scheme: ColorScheme,
    foreground: Color,
): Boolean {
    val pattern = wallpaper.pattern ?: return false
    if (photoVisible) return false
    if (pattern.background == null && pattern.gradient == null && contrastRatio(foreground, scheme.background) < READING_CONTRAST) return true
    val style = resolveWallpaperStyle(pattern, scheme)
    val colors = style.backgrounds
    val text = foreground.luminance()
    val lightSurface = Color(colors.first()).luminance() >= text
    val floor = (text + 0.05) * READING_CONTRAST - 0.05
    val ceiling = (text + 0.05) / READING_CONTRAST - 0.05
    val texture = if (lightSurface) Color.Black else Color.White
    val textureAlpha = if (pattern.texture == WallpaperTexture.NONE) 0f else WALLPAPER_TEXTURE_MAX_ALPHA / 255f
    val intensity = wallpaperInkAlpha(pattern.intensity)

    fun surface(index: Int): Color {
        val color = Color(colors[index])
        return if (textureAlpha == 0f) color else texture.copy(alpha = textureAlpha).compositeOver(color)
    }

    val inherited = pattern.icons.any { it.ink == null }
    var left = surface(0)
    for (index in 0 until colors.lastIndex.coerceAtLeast(1)) {
        val next = (index + 1).coerceAtMost(colors.lastIndex)
        val right = surface(next)

        fun unsafe(
            start: Color,
            end: Color,
        ): Boolean {
            if (lightSurface) return dipsBelow(floor, left, right, start, end)
            return start.luminance() > ceiling || end.luminance() > ceiling
        }

        fun unsafeInk(
            first: Int,
            last: Int,
        ): Boolean = unsafe(Color(first).copy(alpha = intensity).compositeOver(left), Color(last).copy(alpha = intensity).compositeOver(right))

        if (unsafe(left, right)) return true
        if (intensity > 0f) {
            if (inherited && unsafeInk(style.inheritedInkAt(index), style.inheritedInkAt(next))) return true
            for (icon in pattern.icons) {
                val ink = icon.ink ?: continue
                if (unsafeInk(ink, ink)) return true
            }
        }
        left = right
    }
    return false
}

private fun dipsBelow(
    floor: Double,
    left: Color,
    right: Color,
    inkLeft: Color,
    inkRight: Color,
    depth: Int = 0,
): Boolean {
    val darkest =
        Color(
            minOf(minOf(left.red, right.red), minOf(inkLeft.red, inkRight.red)),
            minOf(minOf(left.green, right.green), minOf(inkLeft.green, inkRight.green)),
            minOf(minOf(left.blue, right.blue), minOf(inkLeft.blue, inkRight.blue)),
        )
    if (darkest.luminance() >= floor) return false
    if (depth == 8 || left.luminance() < floor || right.luminance() < floor || inkLeft.luminance() < floor || inkRight.luminance() < floor) return true
    if ((depth % 2 == 0 && (left != right || inkLeft != inkRight)) || (left == inkLeft && right == inkRight)) {
        val middle = midpoint(left, right)
        val inkMiddle = midpoint(inkLeft, inkRight)
        return dipsBelow(floor, left, middle, inkLeft, inkMiddle, depth + 1) || dipsBelow(floor, middle, right, inkMiddle, inkRight, depth + 1)
    }
    val halfLeft = midpoint(left, inkLeft)
    val halfRight = midpoint(right, inkRight)
    return dipsBelow(floor, left, right, halfLeft, halfRight, depth + 1) || dipsBelow(floor, halfLeft, halfRight, inkLeft, inkRight, depth + 1)
}

private fun midpoint(
    a: Color,
    b: Color,
): Color = Color((a.red + b.red) / 2f, (a.green + b.green) / 2f, (a.blue + b.blue) / 2f)
