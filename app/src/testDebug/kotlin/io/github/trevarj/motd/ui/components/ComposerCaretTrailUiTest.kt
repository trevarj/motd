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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
        var timeNanos = 1L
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
                        with(trail) { paint(measured, position, scroll) }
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
                advance(350_000_000L)
                assertTrue("An expired burst leaves no paint", idle.sameAs(paint()))
                assertFalse(clock.hasAwaiters)

                trail.edit("i", selection)
                advance(360_000_000L)
                assertTrue("No movement means no artificial wake", idle.sameAs(paint()))
                trail.clear()
                paint(TextRange.Zero)
                trail.edit("i", selection)
                advance(370_000_000L)
                assertFalse(idle.sameAs(paint()))
                trail.clear()
                assertTrue("Clearing the field can cancel painted particles immediately", idle.sameAs(paint()))
                paint(TextRange.Zero)
                trail.edit("i", selection)
                advance(730_000_000L)
                assertTrue("A delayed frame cannot restart an expired wake", idle.sameAs(paint()))

                paint(TextRange(7), longLayout)
                trail.edit("i", selection)
                advance(746_000_000L)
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
                advance(770_000_000L)
                assertTrue("Reduced motion suppresses even a matching edit", idle.sameAs(paint()))
            }
        } finally {
            scope.cancel()
        }
    }
}
