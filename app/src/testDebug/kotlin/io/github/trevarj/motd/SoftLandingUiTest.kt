package io.github.trevarj.motd

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.ui.chat.LocalSoftLanding
import io.github.trevarj.motd.ui.chat.SoftLandingVisit
import io.github.trevarj.motd.ui.chat.observeSoftLandingInput
import io.github.trevarj.motd.ui.chat.softLandingForTimeline
import io.github.trevarj.motd.ui.chat.softLandingPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SoftLandingUiTest {
    @get:Rule
    val compose =
        createComposeRule(
            effectContext =
                object : MotionDurationScale {
                    override val scaleFactor = 1f
                },
        )

    @Test
    fun unreadPayloadPaintDoesNotMoveDividerAndTouchFinishesWithoutReplay() {
        val visit = SoftLandingVisit(restored = false)
        var visible by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val landing = softLandingForTimeline(visit, timelineVisible = visible, pastEntry = visible, blocked = false)
            CompositionLocalProvider(LocalSoftLanding provides landing) {
                Column(
                    Modifier
                        .width(80.dp)
                        .background(Color.White)
                        .testTag("timeline")
                        .observeSoftLandingInput(visit),
                ) {
                    Box(Modifier.fillMaxWidth().height(40.dp).background(Color.Green))
                    for (id in 1L..6L) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .softLandingPayload(id)
                                .background(Color.Blue),
                        )
                    }
                }
            }
        }
        val timeline = compose.onNodeWithTag("timeline")

        fun shades(): List<Color> {
            val pixels = timeline.captureToImage().toPixelMap()
            return (0..6).map { pixels[pixels.width / 2, (2 * it + 1) * pixels.height / 14] }
        }

        val settled = shades()
        compose.runOnIdle {
            visit.freeze(listOf(1, 2, 3, 4, 5), compact = false)
            visible = true
        }
        val batch = compose.runOnIdle { checkNotNull(visit.batch) }

        fun progress(id: Long) = checkNotNull(batch.progressFor(id)).floatValue

        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            progress(2) > 0f
        }
        val arriving = shades()
        assertEquals(settled.first(), arriving.first())
        assertEquals(settled.last(), arriving.last())
        compose.runOnIdle {
            assertTrue("Earlier unread payloads land before later ones", progress(1) > progress(2))
            assertEquals("Stagger is capped at the fourth row", progress(4), progress(5), 0f)
        }

        timeline.performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(1f, progress(5), 0f) }
        assertEquals(settled, shades())
        compose.runOnIdle { visible = false }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { visible = true }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(settled, shades())
    }
}
