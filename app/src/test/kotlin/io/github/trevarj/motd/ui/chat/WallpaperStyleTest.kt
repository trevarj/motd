package io.github.trevarj.motd.ui.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.WallpaperGradient
import io.github.trevarj.motd.data.prefs.WallpaperGradientStop
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternIcon
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.WallpaperTexture
import io.github.trevarj.motd.data.prefs.colorAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import android.graphics.Color as AndroidColor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperStyleTest {
    private val black = AndroidColor.BLACK
    private val white = AndroidColor.WHITE
    private val red = AndroidColor.RED
    private val green = AndroidColor.GREEN
    private val blue = AndroidColor.BLUE
    private val scheme = darkColorScheme(background = Color.Black, onSurfaceVariant = Color.Yellow)
    private val rocket = WallpaperPatternIcon("builtin:rocket")
    private val comet = WallpaperPatternIcon("builtin:comet", ink = AndroidColor.CYAN)
    private val gradient = WallpaperGradient(listOf(WallpaperGradientStop(0, blue), WallpaperGradientStop(25, green), WallpaperGradientStop(100, red)), 0)
    private val pattern = WallpaperPattern(seed = 17, icons = listOf(rocket, comet), gradient = gradient, adaptiveInk = true)

    private fun draw(
        paint: WallpaperPaint,
        size: IntSize,
    ): Bitmap = createBitmap(size.width, size.height).also { paint.draw(Canvas(it), size.width.toFloat(), size.height.toFloat()) }

    private fun assertNear(
        expected: Int,
        actual: Int,
    ) {
        for (shift in 0..24 step 8) {
            val difference = abs(((expected ushr shift) and 255) - ((actual ushr shift) and 255))
            assertTrue("Expected ${expected.toHexString()}, was ${actual.toHexString()}", difference <= 2)
        }
    }

    @Test fun projectedGradientFollowsAuthoredStopsWithoutMovingWhenInsetsShrinkTheViewport() {
        val size = IntSize(130, 70)
        val ramp = gradient.copy(angle = 45)
        val style = resolveWallpaperStyle(pattern.copy(gradient = ramp), scheme)
        val original = draw(style.paint(size, null, null, null), size)
        val cropped = IntSize(130, 24)
        val keyboard = draw(style.paint(expandedWallpaperCoverage(size, cropped, reflowWidth = true), null, null, null), cropped)
        for (y in 0 until cropped.height step 3) {
            for (x in 0 until cropped.width step 5) assertEquals(original.getPixel(x, y), keyboard.getPixel(x, y))
        }
        assertNear(green, original.getPixel(40, 9))
        assertNear(green, original.getPixel(20, 29))
        assertNear(0xff808000.toInt(), original.getPixel(80, 44))
        val split = IntSize(50, 30)
        val resized = expandedWallpaperCoverage(size, split, reflowWidth = true)
        val pane = draw(style.paint(resized, null, null, null), split)
        assertNear(green, pane.getPixel(12, 7))
        assertNear(0xff808000.toInt(), pane.getPixel(36, 13))
        assertEquals(split, expandedWallpaperCoverage(resized, IntSize(50, 20), reflowWidth = true))
        val vertical = IntSize(12, 50)
        for (angle in listOf(-90, 90)) {
            val down = resolveWallpaperStyle(pattern.copy(gradient = gradient.copy(angle = angle)), scheme)
            val image = draw(down.paint(vertical, null, null, null), vertical)
            for (y in 0 until vertical.height) {
                val position = if (angle == 90) 2 * y + 1 else 99 - 2 * y
                assertNear(gradient.colorAt(position), image.getPixel(5, y))
            }
        }
    }

    @Test fun repeatingMasksKeepAdaptiveInkContinuousAndOverridesExactAtAllOpacities() {
        val size = IntSize(50, 4)
        val ramp = gradient.copy(stops = listOf(gradient.stops.first(), gradient.stops.last()))
        val recipe = pattern.copy(gradient = ramp)
        val style = resolveWallpaperStyle(recipe, scheme)
        val texture = Paint().apply { color = 0x20000000 }
        val mask = createBitmap(4, 4)
        val fixed = createBitmap(4, 4)
        for (y in 0..3) {
            mask.setPixel(1, y, white)
            fixed.setPixel(2, y, AndroidColor.CYAN)
        }

        fun render(intensity: Int) = draw(style.paint(size, texture, wallpaperPatternPaint(mask, 4f, intensity), wallpaperPatternPaint(fixed, 4f, intensity)), size)
        val none = render(0)
        val half = render(50)
        val full = render(100)
        for (x in 0 until size.width) {
            val base = Color(texture.color).compositeOver(Color(ramp.colorAt(2 * x + 1)))
            assertNear(base.toArgb(), none.getPixel(x, 2))
            val ink = full.getPixel(x, 2)
            when (x % 4) {
                1 -> {
                    assertNotEquals(none.getPixel(x, 2), ink)
                    if (x + 4 < size.width) {
                        val next = full.getPixel(x + 4, 2)
                        assertTrue(AndroidColor.red(next) > AndroidColor.red(ink))
                        assertTrue(AndroidColor.blue(next) < AndroidColor.blue(ink))
                    }
                }

                2 -> {
                    assertEquals(AndroidColor.CYAN, ink)
                }

                else -> {
                    assertEquals(none.getPixel(x, 2), ink)
                }
            }
            assertNear(Color(ink).copy(alpha = 0.5f).compositeOver(base).toArgb(), half.getPixel(x, 2))
        }
        val uniform = pattern.copy(gradient = null, adaptiveInk = false)
        val coverage = wallpaperPatternPaint(mask, 4f, 100)
        val theme = draw(resolveWallpaperStyle(uniform, scheme).paint(size, null, coverage, null), size)
        assertEquals(black, theme.getPixel(0, 0))
        assertEquals(AndroidColor.YELLOW, theme.getPixel(1, 0))
        val solid = uniform.copy(background = 0xff193717.toInt(), ink = AndroidColor.MAGENTA)
        val authored = draw(resolveWallpaperStyle(solid, scheme).paint(size, null, coverage, null), size)
        assertEquals(0xff193717.toInt(), authored.getPixel(0, 0))
        assertEquals(AndroidColor.MAGENTA, authored.getPixel(1, 0))
    }

    @Test fun guardCoversNarrowInteriorDipsInkCoverageTextureAndLoadedPhoto() {
        val paper = lightColorScheme(background = Color.White)

        fun needsBacking(
            recipe: WallpaperPattern,
            photoVisible: Boolean = false,
        ): Boolean {
            val selection = WallpaperSelection(ChatWallpaperPreset.PATTERN, localImageName = "private.image")
            return wallpaperNeedsReadableBacking(WallpaperRenderSpec(selection, recipe), photoVisible, paper, Color.Black)
        }
        val solid = pattern.copy(gradient = null, adaptiveInk = false, intensity = 0, background = red)
        assertFalse(needsBacking(solid))
        assertFalse(needsBacking(solid.copy(background = green)))
        val narrow = WallpaperGradient(listOf(WallpaperGradientStop(0, red), WallpaperGradientStop(37, red), WallpaperGradientStop(38, green), WallpaperGradientStop(100, green)), 0)
        val unsafe = pattern.copy(gradient = narrow, intensity = 0)
        assertTrue(needsBacking(unsafe))
        assertFalse(needsBacking(unsafe, photoVisible = true))
        assertTrue(needsBacking(solid.copy(ink = green, intensity = 100)))
        val neutral = solid.copy(background = 0xff808080.toInt())
        assertFalse(needsBacking(neutral))
        assertTrue(needsBacking(neutral.copy(texture = WallpaperTexture.GRAIN)))
        val explicit = solid.copy(background = white, ink = white, icons = listOf(rocket, comet.copy(ink = black)))
        assertFalse(needsBacking(explicit.copy(intensity = 10)))
        assertTrue(needsBacking(explicit.copy(intensity = 80)))
        val oled = pattern.copy(gradient = null, icons = listOf(rocket))
        val spec = WallpaperRenderSpec(WallpaperSelection(ChatWallpaperPreset.PATTERN), oled.copy(intensity = 100))
        assertTrue(wallpaperNeedsReadableBacking(spec, false, scheme, Color.White))
        assertFalse(wallpaperNeedsReadableBacking(spec.copy(pattern = oled.copy(intensity = 10)), false, scheme, Color.White))
    }
}
