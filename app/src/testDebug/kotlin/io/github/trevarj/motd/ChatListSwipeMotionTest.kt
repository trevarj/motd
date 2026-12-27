package io.github.trevarj.motd

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import io.github.trevarj.motd.ui.chatlist.SelectableChatListRow
import io.github.trevarj.motd.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class ChatListSwipeMotionTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor = 1f
        }

    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule(scale)

    private val armedFill = Color(0xFF80B8F0)
    private var slop = 0f
    private var rtl = false
    private var commits = 0

    @Test
    fun exposedInkTracksTheFingerBeforeArmingAndRetracesOnRetreat() {
        showRow()
        drag(18, start = true)
        val early = exposed()
        val earlyInk = inkBounds(early)
        drag(58)
        val middle = exposed()
        val middleInk = inkBounds(middle)
        assertTrue("The glyph leaves the edge as the opening grows", middleInk.first > earlyInk.first)
        assertTrue("Fill intensifies before arming", Color(middle.getPixel(0, 0)).red < Color(early.getPixel(0, 0)).red)
        assertTrue(Color(middle.getPixel(0, 0)).red > armedFill.red)
        drag(18)
        assertTrue("Retracing the same distance restores the same ink and fill", early.sameAs(exposed()))
        swipe().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(320)
        assertEquals(0, distance())
        assertEquals(0, commits)
    }

    @Test
    fun regrabbingAShortReleasePreservesTheVisibleRevealAndStopsTheOldSettle() {
        showRow()
        drag(80, start = true)
        swipe().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(48)
        val returning = distance()
        assertTrue(returning in 1..79)
        drag(10, start = true)
        assertEquals(returning + 10, distance())
        val held = exposed()
        inkBounds(held)
        compose.mainClock.advanceTimeBy(320)
        assertTrue(held.sameAs(exposed()))
        swipe().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(320)
        assertEquals(0, distance())
        assertEquals(0, commits)
    }

    @Test
    fun narrowRtlRowAccentsOnlyTheFirstCrossingAndReversesAtDisarm() {
        showRow(narrowRtl = true)
        drag(48, start = true)
        val before = exposed()
        inkBounds(before)
        drag(68)
        compose.mainClock.advanceTimeBy(32)
        val accent = exposed()
        assertEquals(armedFill.toArgb(), accent.getPixel(0, 0))
        compose.mainClock.advanceTimeBy(160)
        val armed = exposed()
        val ink = inkBounds(armed)
        assertTrue(ink.first > 0 && ink.last < armed.width - 1)
        assertFalse("Arming gives the glyph one brief accent", accent.sameAs(armed))
        drag(48)
        assertTrue(before.sameAs(exposed()))
        drag(68)
        compose.mainClock.advanceTimeBy(32)
        assertTrue("Rearming the same drag must not replay the accent", armed.sameAs(exposed()))
        swipe().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(320)
        assertEquals(1, commits)
        assertEquals(0, distance())
    }

    @Test
    fun positiveAnimatorScaleStretchesTheSettleButNotTheDrag() {
        scale.scaleFactor = 2f
        showRow()
        drag(100, start = true)
        assertEquals(100, distance())
        swipe().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(320)
        assertEquals(0, commits)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(1, commits)
        assertEquals(0, distance())
    }

    @Test
    fun zeroScaleKeepsTheStaticActionAndCommitsWithoutASettle() {
        scale.scaleFactor = 0f
        showRow()
        drag(40, start = true)
        val early = exposed()
        inkBounds(early)
        drag(72)
        assertEquals(72, distance())
        assertTrue(early.sameAs(exposed(early.width)))
        drag(100)
        val armed = exposed()
        assertEquals(armedFill.toArgb(), armed.getPixel(0, 0))
        compose.mainClock.advanceTimeBy(32)
        assertTrue(armed.sameAs(exposed()))
        swipe().performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0, distance())
        assertEquals(1, commits)
    }

    private fun showRow(narrowRtl: Boolean = false) {
        rtl = narrowRtl
        val row = ChatListRow(1, 1, "network", "alice", BufferType.QUERY, false, false, "hello", "alice", null, 0, 0)
        compose.setContent {
            slop = LocalViewConfiguration.current.touchSlop
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaterialTheme(colorScheme = lightColorScheme(surface = Color.White, secondaryContainer = armedFill, onSecondaryContainer = Color.Black)) {
                    Box(Modifier.width(if (rtl) 160.dp else 288.dp)) {
                        SelectableChatListRow(
                            row = row,
                            presence = null,
                            isFriend = false,
                            multiNetwork = false,
                            onOpenBuffer = {},
                            archiveMode = false,
                            swipeAction = ChatListSwipeAction.MARK_READ,
                            selected = false,
                            active = false,
                            selectionActive = false,
                            onToggleSelection = {},
                            onStartSelection = {},
                            onSwipe = { commits++ },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun swipe() = compose.onNodeWithTag("chatlist_swipe_1")

    private fun drag(
        distance: Int,
        start: Boolean = false,
    ) {
        swipe().performTouchInput {
            val origin = Offset(width * if (rtl) .1f else .9f, center.y)
            if (start) down(origin)
            moveTo(origin + Offset((slop + distance) * if (rtl) 1f else -1f, 0f), delayMillis = 1L)
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun distance(): Int {
        val surface = compose.onNodeWithTag("chatlist_row_surface_1").getUnclippedBoundsInRoot()
        return abs((surface.left - swipe().getUnclippedBoundsInRoot().left).value).roundToInt()
    }

    private fun exposed(width: Int = distance()): Bitmap {
        val image = swipe().captureToImage().asAndroidBitmap()
        return Bitmap.createBitmap(image, if (rtl) 0 else image.width - width, 0, width, image.height)
    }

    private fun inkBounds(image: Bitmap): IntRange {
        val background = Color(image.getPixel(0, 0))
        var first = image.width
        var last = -1
        for (inset in 0 until image.width) {
            val x = if (rtl) inset else image.width - 1 - inset
            if ((0 until image.height).any { y -> contrastRatio(Color(image.getPixel(x, y)), background) >= 3.0 }) {
                first = minOf(first, inset)
                last = inset
            }
        }
        assertTrue("Expected readable action ink in the exposed ${image.width}px", first < last)
        return first..last
    }
}
