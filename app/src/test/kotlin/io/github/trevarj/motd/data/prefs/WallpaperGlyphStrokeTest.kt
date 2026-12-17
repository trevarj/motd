package io.github.trevarj.motd.data.prefs

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperGlyphStrokeTest {
    @Test fun changingWeightExpandsLocalStrokesBeforeTransformsAndClipping() {
        val original = motif(5.0, 2.5)
        val before = render(original)
        for ((percent, widthPx) in listOf(50 to 30, 100 to 60, 160 to 96, 300 to 180)) {
            val glyph = original.withStrokeWeight(percent)
            val bitmap = assertMatches(motif(percent / 20.0, percent / 40.0), glyph)
            val center = PAD + 24 * SCALE
            val row = PAD + 32 * SCALE
            val ink = Color.alpha(bitmap.getPixel(center, row))
            assertTrue(ink in 127..128)
            assertEquals("Group opacity applies once at the crossing", ink, Color.alpha(bitmap.getPixel(center, PAD + 18 * SCALE)))
            assertEquals(widthPx, (0 until bitmap.width).count { Color.alpha(bitmap.getPixel(it, row)) > ink / 2 })
            assertEquals(ink, Color.alpha(bitmap.getPixel(center, PAD)))
            assertEquals(0, Color.alpha(bitmap.getPixel(center, PAD - 1)))
            assertEquals(0, Color.alpha(bitmap.getPixel(center, bitmap.height - PAD)))
        }
        assertTrue("The cached source remains untouched", before.sameAs(render(original)))
    }

    @Test fun freestyleMatchesBackchannelNibRoundingBeforeApplyingWeight() {
        val source = motif(3.3, 4.35)
        // At 54dp the approved pen gives 1.281 and 1.688 source units on this
        // 48-unit viewBox. Both use the same factor, then round to eighths.
        assertMatches(motif(0.625, 0.875), source.withStrokeWeight(50, 54))
        assertMatches(motif(1.25, 1.75), source.withStrokeWeight(100, 54))
        assertMatches(motif(2.0, 2.8), source.withStrokeWeight(160, 54))
        assertMatches(motif(3.75, 5.25), source.withStrokeWeight(300, 54))
        // Small motifs keep the original widths, even when they are not eighths.
        assertMatches(source, source.withStrokeWeight(100, 6))
    }

    @Test fun freestyleDoesNotRoundImportedUnitViewBoxStrokesToNothing() {
        val glyph =
            WallpaperGlyph.parse(
                """<svg viewBox="0 0 1 1" stroke="black" stroke-width="0.1"><line x1=".2" y1=".5" x2=".8" y2=".5"/></svg>""",
            )
        val bitmap = createBitmap(500, 500)
        val canvas = Canvas(bitmap).apply { scale(500f, 500f) }
        glyph.withStrokeWeight(100, 60).draw(canvas, Color.BLACK, Paint())
        assertEquals(Color.BLACK, bitmap.getPixel(250, 250))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(250, 262))
    }

    private fun motif(
        width: Double,
        detail: Double,
    ): WallpaperGlyph =
        WallpaperGlyph.parse(
            """
            <svg viewBox="2 3 48 36" fill="none" stroke="black" stroke-width="$width" stroke-linecap="round">
              <g opacity=".5" transform="translate(26 21)">
                <g transform="rotate(90)">
                  <path d="M-26 0H26" transform="scale(1 1.5)"/>
                  <path d="M0 -15V15" stroke-linecap="square"/>
                </g>
                <path stroke-width="$detail" stroke-linejoin="bevel" d="M-19 -8h3 M-11 -7l4 -6l4 6 M8 -8l3 -5l5 4"/>
              </g>
            </svg>
            """.trimIndent(),
        )

    private fun assertMatches(
        expected: WallpaperGlyph,
        actual: WallpaperGlyph,
    ): Bitmap {
        val bitmap = render(actual)
        assertTrue("Raster differs from the directly authored widths", render(expected).sameAs(bitmap))
        assertEquals(expected.inkRadius, actual.inkRadius, 0.0)
        assertArrayEquals(
            checkNotNull(expected.copyCollisionOutline()).approximate(0.015f),
            checkNotNull(actual.copyCollisionOutline()).approximate(0.015f),
            0f,
        )
        return bitmap
    }

    private fun render(glyph: WallpaperGlyph): Bitmap {
        val bitmap = createBitmap(48 * SCALE + 2 * PAD, 36 * SCALE + 2 * PAD)
        val canvas = Canvas(bitmap)
        canvas.translate(PAD.toFloat(), PAD.toFloat())
        canvas.scale(SCALE.toFloat(), SCALE.toFloat())
        glyph.draw(canvas, Color.BLACK, Paint())
        return bitmap
    }

    private companion object {
        const val SCALE = 8
        const val PAD = 16
    }
}
