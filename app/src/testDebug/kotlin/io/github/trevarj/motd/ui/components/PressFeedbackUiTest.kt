package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.revealOnChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PressFeedbackUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = scale)

    private val target get() = compose.onNodeWithTag("target")

    private fun mount(content: @Composable () -> Unit) {
        compose.setContent {
            MotdTheme(dynamicColor = false, syncSystemBars = false) {
                Box(Modifier.background(Color.Black)) { content() }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun inkWidth(): Int {
        val image = target.captureToImage().toPixelMap()
        return (0 until image.width).count { x ->
            val color = image[x, image.height / 2]
            color.red - color.green > 0.5f
        }
    }

    @Test
    fun changingContentRevealsOnlyTheNewPaneWithoutMovingItOrFadingWhenMotionIsOff() {
        var pane by mutableStateOf("original" to Color.Red)
        mount {
            Box(
                Modifier
                    .testTag("target")
                    .size(48.dp)
                    .revealOnChange(pane.first)
                    .background(pane.second),
            ) {
                Box(Modifier.size(24.dp).testTag(pane.first))
            }
        }

        fun pixel(): Color {
            val pixels = target.captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }

        fun replace(
            tag: String,
            color: Color,
            animatorScale: Float = 1f,
        ) {
            compose.runOnUiThread {
                scale.scaleFactor = animatorScale
                pane = tag to color
                Snapshot.sendApplyNotifications()
            }
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
        }

        val bounds = target.fetchSemanticsNode().boundsInRoot
        assertTrue(pixel().red > 0.95f)
        replace("next", Color.Green)
        compose.onNodeWithTag("original").assertDoesNotExist()
        assertTrue(pixel().green in 0.2f..0.95f)
        assertEquals(bounds, target.fetchSemanticsNode().boundsInRoot)

        replace("latest", Color.Blue)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag("next").assertDoesNotExist()
        assertTrue(pixel().blue > 0.95f)
        assertEquals(bounds, target.fetchSemanticsNode().boundsInRoot)

        replace("no-motion", Color.Green, animatorScale = 0f)
        assertTrue(pixel().green > 0.95f)
        assertEquals(bounds, target.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun sameFrameTapCommitsOnceBeforeTheFaceCompressesAndReturnsInsideFixedBounds() {
        var taps = 0
        mount {
            Box(
                Modifier
                    .testTag("target")
                    .size(48.dp)
                    .pressClickable { taps++ }
                    .background(Color.Red),
            )
        }
        val resting = inkWidth()
        val bounds = target.fetchSemanticsNode().boundsInRoot
        target.performTouchInput {
            down(center)
            up()
        }
        compose.runOnIdle { assertEquals(1, taps) }
        compose.mainClock.advanceTimeBy(80)
        assertTrue(inkWidth() < resting)
        assertEquals(bounds, target.fetchSemanticsNode().boundsInRoot)
        target.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp)
        compose.mainClock.advanceTimeBy(480)
        assertEquals(resting, inkWidth())

        target.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(160)
        assertTrue(inkWidth() < resting)
        target.performTouchInput {
            moveTo(center * 4f)
            up()
        }
        compose.mainClock.advanceTimeBy(480)
        assertEquals(resting, inkWidth())
        compose.runOnIdle { assertEquals(1, taps) }
    }

    @Test
    fun cancelDoesNotInventATapAndRepressTakesOverTheVisibleRelease() {
        val source = MutableInteractionSource()
        mount {
            Box(
                Modifier
                    .testTag("target")
                    .size(96.dp)
                    .pressFeedback(source, enabled = true)
                    .background(Color.Red),
            )
        }

        fun emit(vararg interactions: PressInteraction) {
            compose.runOnIdle { interactions.forEach { source.tryEmit(it) } }
        }

        val resting = inkWidth()
        val cancelled = PressInteraction.Press(Offset.Zero)
        emit(cancelled, PressInteraction.Cancel(cancelled))
        compose.mainClock.advanceTimeBy(80)
        assertEquals(resting, inkWidth())

        val first = PressInteraction.Press(Offset.Zero)
        val second = PressInteraction.Press(Offset.Zero)
        emit(first, second)
        compose.mainClock.advanceTimeBy(192)
        val held = inkWidth()
        assertTrue(held < resting)
        emit(PressInteraction.Release(first))
        compose.mainClock.advanceTimeBy(128)
        assertEquals(held, inkWidth())
        emit(PressInteraction.Cancel(second))
        compose.mainClock.advanceTimeBy(112)
        assertTrue(inkWidth() in (held + 1) until resting)

        val next = PressInteraction.Press(Offset.Zero)
        emit(next)
        compose.mainClock.advanceTimeByFrame()
        assertTrue(inkWidth() in (held + 1) until resting)
        compose.mainClock.advanceTimeBy(192)
        assertEquals(held, inkWidth())
        emit(PressInteraction.Release(next))
        compose.mainClock.advanceTimeBy(480)
        assertEquals(resting, inkWidth())
    }

    @Test
    fun toolbarPressureFollowsAnimatorScaleAndDisablingMidPressCancelsTheAction() {
        var enabled by mutableStateOf(true)
        var taps = 0
        mount {
            PressIconButton(onClick = { taps++ }, modifier = Modifier.testTag("target"), enabled = enabled) { face ->
                Box(face.size(32.dp).background(Color.Red))
            }
        }
        val resting = inkWidth()
        compose.runOnIdle { scale.scaleFactor = 4f }
        target.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(64)
        val slowed = inkWidth()
        target.performTouchInput { cancel() }
        compose.runOnIdle { scale.scaleFactor = 1f }
        compose.mainClock.advanceTimeBy(480)
        target.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(inkWidth() < slowed)
        compose.runOnIdle { enabled = false }
        compose.mainClock.advanceTimeByFrame()
        target.assertIsNotEnabled().performTouchInput { up() }
        assertEquals(resting, inkWidth())
        compose.runOnIdle {
            assertEquals(0, taps)
            scale.scaleFactor = 0f
            enabled = true
        }
        compose.mainClock.advanceTimeByFrame()
        target.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(160)
        assertEquals(resting, inkWidth())
        target.performTouchInput { up() }
        compose.runOnIdle { assertEquals(1, taps) }
    }
}
