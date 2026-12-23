package io.github.trevarj.motd.ui.components

import android.graphics.Color
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ComposerCaretTrailUiTest {
    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun torpedoFollowsRealCaretMovementWithAquaWakeAndPreservesTheCursor() {
        lateinit var layout: TextLayoutResult
        lateinit var shortLayout: TextLayoutResult
        lateinit var longLayout: TextLayoutResult
        compose.setContent {
            val measurer = rememberTextMeasurer()
            val style = TextStyle(fontSize = 18.sp)
            val measured = measurer.measure("i", style = style, constraints = Constraints.fixedWidth(140))
            val short = measurer.measure("i", style = style)
            val long = measurer.measure("torpedo", style = style)
            SideEffect {
                layout = measured
                shortLayout = short
                longLayout = long
            }
        }
        val clock = BroadcastFrameClock()
        val scale =
            object : MotionDurationScale {
                override var scaleFactor = 1f
            }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock + scale)
        var timeNanos = 0L
        val trail = ComposerCaretTrail(scope) { timeNanos }

        fun advance(time: Long) {
            timeNanos = time
            clock.sendFrame(time)
        }
        val selection = TextRange(1)
        try {
            compose.runOnIdle {
                fun paint(
                    position: TextRange = selection,
                    measured: TextLayoutResult = layout,
                    scroll: Int = 0,
                ): android.graphics.Bitmap {
                    val image = ImageBitmap(140, 50)
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(140f, 50f)) {
                        with(trail) { paint(measured, position, scroll, Color.WHITE) }
                    }
                    return image.asAndroidBitmap()
                }

                val idle = paint(TextRange.Zero)
                trail.edit("stale", selection)
                advance(16_000_000L)
                assertTrue("A stale edit cannot paint against a different text measurement", idle.sameAs(paint()))
                trail.edit("i", selection)
                advance(32_000_000L)
                val burst = paint()
                assertFalse("One narrow character still produces a wake", idle.sameAs(burst))
                assertTrue(
                    "Torpedo uses its fixed aqua plume, independent of the composer palette",
                    (0 until burst.width).any { x ->
                        (0 until burst.height).any { y ->
                            val pixel = burst.getPixel(x, y)
                            Color.alpha(pixel) >= 36 &&
                                Color.red(pixel) < 128 &&
                                Color.green(pixel) > 206 &&
                                Color.blue(pixel) > 219
                        }
                    },
                )
                val cursor = layout.getCursorRect(selection.start)
                assertEquals(0, Color.alpha(burst.getPixel(cursor.left.roundToInt() + 1, cursor.center.y.roundToInt())))
                advance(140_000_000L)
                assertFalse("Particles move and fade without another edit", burst.sameAs(paint()))
                advance(440_000_000L)
                assertTrue("An expired burst leaves no paint", idle.sameAs(paint()))
                assertFalse(clock.hasAwaiters)

                trail.edit("i", selection)
                advance(450_000_000L)
                assertTrue("No movement means no artificial wake", idle.sameAs(paint()))
                trail.clear()
                paint(TextRange.Zero)
                trail.edit("i", selection)
                advance(460_000_000L)
                assertFalse(idle.sameAs(paint()))
                trail.clear()
                assertTrue("Clearing the field can cancel painted particles immediately", idle.sameAs(paint()))
                paint(TextRange.Zero)
                trail.edit("i", selection)
                advance(820_000_000L)
                assertTrue("A delayed frame cannot restart an expired wake", idle.sameAs(paint()))

                paint(TextRange(7), longLayout)
                trail.edit("i", selection)
                advance(836_000_000L)
                val deletion = paint(measured = shortLayout)
                assertTrue(
                    "A deletion paints its wake beyond the shortened editor, within the composer viewport",
                    (shortLayout.size.width + 3 until deletion.width).any { x ->
                        (0 until deletion.height).any { y -> Color.alpha(deletion.getPixel(x, y)) > 36 }
                    },
                )
                assertTrue("Scrolling without an edit drops stale geometry", idle.sameAs(paint(measured = shortLayout, scroll = 8)))
                trail.clear()
                paint(TextRange.Zero)
                scale.scaleFactor = 0f
                trail.edit("i", selection)
                advance(860_000_000L)
                assertTrue("Reduced motion suppresses even a matching edit", idle.sameAs(paint()))
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun torpedoLingersOnLongMovesAndDeliberateEditsWithoutRetimingEarlierWakes() {
        val text = "iiiiiiiiiiiiiiiiiiii"
        lateinit var layout: TextLayoutResult
        compose.setContent {
            val measured =
                rememberTextMeasurer().measure(text, style = TextStyle(fontSize = 24.sp), constraints = Constraints.fixedWidth(240))
            SideEffect { layout = measured }
        }

        compose.runOnIdle {
            fun renderSequence(
                first: Int,
                second: Int?,
                gapMs: Long,
                sampleMs: Long,
            ): android.graphics.Bitmap {
                val clock = BroadcastFrameClock()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
                var now = 0L
                val trail = ComposerCaretTrail(scope) { now }

                fun render(offset: Int): android.graphics.Bitmap {
                    val image = ImageBitmap(240, 56)
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(240f, 56f)) {
                        with(trail) { paint(layout, TextRange(offset), 0, Color.WHITE) }
                    }
                    return image.asAndroidBitmap()
                }

                fun advance(ms: Long) {
                    now = ms * 1_000_000L
                    clock.sendFrame(now)
                }

                try {
                    render(0)
                    trail.edit(text, TextRange(first))
                    advance(0)
                    render(first)
                    if (second != null) {
                        now = gapMs * 1_000_000L
                        trail.edit(text, TextRange(second))
                        advance(gapMs)
                        render(second)
                    }
                    advance(sampleMs)
                    val sampled = render(second ?: first)
                    advance(800)
                    assertFalse("Expired trails stop requesting frames", clock.hasAwaiters)
                    return sampled
                } finally {
                    scope.cancel()
                }
            }

            val blank = renderSequence(1, null, 0, 800)
            assertTrue("A quick single-character wake settles first", blank.sameAs(renderSequence(1, 2, 60, 410)))
            assertFalse("A longer move lingers at the same typing cadence", blank.sameAs(renderSequence(1, 14, 60, 410)))
            assertFalse("A deliberate edit lingers at the same travel distance", blank.sameAs(renderSequence(1, 2, 230, 580)))

            val lone = renderSequence(14, null, 0, 380)
            val followed = renderSequence(14, 15, 25, 380)
            assertFalse("The longer first wake is still visible", blank.sameAs(lone))
            assertTrue("A later, shorter wake does not dim, retime, or retire the first", lone.sameAs(followed))
        }
    }

    @Test
    fun followersResetAcrossSoftWrapsAndResumeOnTheNewLineWithOrWithoutScrolling() {
        val text = "river river"
        lateinit var layout: TextLayoutResult
        compose.setContent {
            val measurer = rememberTextMeasurer()
            val style = TextStyle(fontSize = 18.sp)
            val width = measurer.measure("river m", style = style).size.width
            val measured = measurer.measure(text, style = style, constraints = Constraints.fixedWidth(width))
            SideEffect { layout = measured }
        }

        compose.runOnIdle {
            val wrap = layout.getLineStart(1)
            val before = TextRange(wrap - 1)
            val after = TextRange(wrap)
            for (style in listOf(ComposerCaretTrailStyle.CLASSIC, ComposerCaretTrailStyle.MOTION_BLUR)) {
                for (scroll in listOf(0, layout.getLineTop(1).roundToInt())) {
                    val clock = BroadcastFrameClock()
                    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
                    var now = 0L
                    val trail = ComposerCaretTrail(scope, style) { now }

                    fun render(
                        position: TextRange,
                        offset: Int,
                    ): android.graphics.Bitmap {
                        val image = ImageBitmap(layout.size.width, layout.size.height)
                        val size = Size(image.width.toFloat(), image.height.toFloat())
                        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), size) {
                            with(trail) { paint(layout, position, offset, Color.WHITE) }
                        }
                        return image.asAndroidBitmap()
                    }

                    fun advance() {
                        now += 16_666_667L
                        clock.sendFrame(now)
                    }

                    fun move(
                        position: TextRange,
                        offset: Int,
                    ): android.graphics.Bitmap {
                        trail.edit(text, position)
                        advance()
                        return render(position, offset)
                    }

                    try {
                        val blank = render(TextRange.Zero, 0)
                        assertFalse("$style follows the first line", blank.sameAs(move(before, 0)))
                        assertTrue("$style must not sweep across the wrap", blank.sameAs(move(after, scroll)))
                        advance()
                        assertFalse("$style must stop ticking at the wrap", clock.hasAwaiters)
                        assertFalse("$style follows the new line", blank.sameAs(move(TextRange(wrap + 3), scroll)))
                        assertTrue("$style must not sweep back over the first line", blank.sameAs(move(before, 0)))
                        if (style == ComposerCaretTrailStyle.CLASSIC) {
                            val deletion = move(TextRange.Zero, 0)
                            val caret = layout.getCursorRect(0)
                            val y = caret.center.y.roundToInt()
                            val edge = caret.left.roundToInt() + 2
                            val ink = (edge until deletion.width).filter { Color.alpha(deletion.getPixel(it, y)) >= 18 }
                            assertTrue("A long deletion still has a visible pull", ink.size >= 3)
                            assertEquals("The pull starts at the native caret", edge, ink.first())
                            assertEquals("No detached second caret", ink.last() - edge + 1, ink.size)
                            val tip = (0 until deletion.height).count { Color.alpha(deletion.getPixel(ink.last(), it)) >= 18 }
                            assertTrue("The tail tapers instead of copying the caret silhouette", tip < caret.height / 2)
                        }
                    } finally {
                        scope.cancel()
                    }
                }
            }
        }
    }

    @Test
    fun savedStylesPaintDifferentAnimatedWakesWithoutCoveringTheNativeCaret() {
        val text = "typing trail"
        val draft = "saved draft"
        lateinit var layout: TextLayoutResult
        lateinit var draftLayout: TextLayoutResult
        compose.setContent {
            val measurer = rememberTextMeasurer()
            val style = TextStyle(fontSize = 24.sp)
            val bounds = Constraints.fixedWidth(240)
            val measured = measurer.measure(text, style = style, constraints = bounds)
            val saved = measurer.measure(draft, style = style, constraints = bounds)
            SideEffect {
                layout = measured
                draftLayout = saved
            }
        }

        compose.runOnIdle {
            var classic: android.graphics.Bitmap? = null
            for (name in listOf("CLASSIC", "MOTION_BLUR", "BLAZE", "LIGHTNING", "RAILGUN", "TORPEDO", "PIXIEDUST")) {
                val restored =
                    Json.decodeFromString<AppearanceConfig>(
                        """{"composerCaretTrailEnabled":true,"composerCaretTrailStyle":"$name"}""",
                    )
                val style = checkNotNull(restored.composerCaretTrailStyle.takeIf { restored.composerCaretTrailEnabled })
                assertEquals(name, style.name)
                val clock = BroadcastFrameClock()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
                var now = 0L
                val trail = ComposerCaretTrail(scope, style) { now }
                val ink = Color.rgb(193, 219, 63)
                val selection = TextRange(9)

                fun render(
                    position: TextRange,
                    measured: TextLayoutResult = layout,
                ): android.graphics.Bitmap {
                    val image = ImageBitmap(240, 56)
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(240f, 56f)) {
                        with(trail) { paint(measured, position, 0, ink) }
                    }
                    return image.asAndroidBitmap()
                }

                try {
                    val idle = render(TextRange.Zero)
                    trail.edit(text, selection)
                    now = 32_000_000L
                    clock.sendFrame(now)
                    val wake = render(selection)
                    val cursor = layout.getCursorRect(selection.start)
                    assertEquals(
                        "$style must leave the native caret clear",
                        0,
                        Color.alpha(wake.getPixel(cursor.left.roundToInt() + 1, cursor.center.y.roundToInt())),
                    )
                    assertTrue("$style should use its reference hue", wake.containsTrailColor(style))
                    assertTrue("$style must retain its paint on a same-frame redraw", wake.sameAs(render(selection)))
                    if (style == ComposerCaretTrailStyle.CLASSIC) classic = wake
                    if (style == ComposerCaretTrailStyle.MOTION_BLUR) {
                        assertFalse("The short shutter must differ from the solid follower", checkNotNull(classic).sameAs(wake))
                    }
                    now = 80_000_000L
                    clock.sendFrame(now)
                    val direct = render(selection)
                    assertFalse("$style should move or fade after one edit", wake.sameAs(direct))

                    val next = TextRange(text.length)
                    trail.edit(text, next)
                    render(next)
                    now = 96_000_000L
                    clock.sendFrame(now)
                    val fresh = render(next)
                    val newCursor = layout.getCursorRect(next.start)
                    assertTrue(
                        "$style should carry the trail to a queued caret position that drew before the ticker",
                        (cursor.right.roundToInt() + 6 until newCursor.left.roundToInt()).any { x ->
                            (0 until fresh.height).any { y -> Color.alpha(fresh.getPixel(x, y)) >= 36 }
                        },
                    )
                    now = 700_000_000L
                    clock.sendFrame(now)
                    assertTrue("$style must leave no idle glow", idle.sameAs(render(next)))
                    assertFalse("$style must stop ticking at rest", clock.hasAwaiters)

                    trail.clear()
                    render(TextRange.Zero)
                    trail.edit(text, selection)
                    repeat(10) {
                        now += 8_000_000L
                        clock.sendFrame(now)
                        render(selection)
                    }
                    assertTrue("$style must sample the same pose at 80 ms regardless of refresh rate", direct.sameAs(render(selection)))

                    now += 650_000_000L
                    clock.sendFrame(now)
                    render(TextRange.Zero)
                    trail.edit(text, selection)
                    now += 80_000_000L
                    clock.sendFrame(now)
                    val repeated = render(selection)
                    assertFalse("$style gives the same movement a slightly different wake next time", direct.sameAs(repeated))
                    assertTrue("$style varies the wake, not the repaint", repeated.sameAs(render(selection)))

                    val restoredCaret = TextRange(draft.length)
                    trail.installed(draft, restoredCaret)
                    trail.clear()
                    assertEquals("$style must recognize an installed draft", true, trail.consumeInstall(draft, restoredCaret))
                    assertTrue("$style must not carry a wake into a restored draft", idle.sameAs(render(restoredCaret, draftLayout)))
                    assertFalse("$style must cancel active playback on restore", clock.hasAwaiters)
                } finally {
                    scope.cancel()
                }
            }
        }
    }

    private fun android.graphics.Bitmap.containsTrailColor(style: ComposerCaretTrailStyle): Boolean =
        (0 until width).any { x ->
            (0 until height).any inner@{ y ->
                val pixel = getPixel(x, y)
                if (Color.alpha(pixel) < 36) return@inner false
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                when (style) {
                    ComposerCaretTrailStyle.CLASSIC, ComposerCaretTrailStyle.MOTION_BLUR -> r in 180..210 && g > 197 && b < 100
                    ComposerCaretTrailStyle.BLAZE -> r > 210 && b < 100
                    ComposerCaretTrailStyle.LIGHTNING -> b > 210 && b > r
                    ComposerCaretTrailStyle.RAILGUN -> r > 175 && g < 175 && b > 200
                    ComposerCaretTrailStyle.PIXIEDUST -> r > 220 && g > 150 && b in 150..240
                    ComposerCaretTrailStyle.TORPEDO -> r < 128 && g > 206 && b > 219
                }
            }
        }
}
