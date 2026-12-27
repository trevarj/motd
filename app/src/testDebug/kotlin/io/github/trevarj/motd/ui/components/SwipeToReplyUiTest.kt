package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SwipeToReplyUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule(effectContext = scale)

    @Test
    fun regrabAddsOnlyOverSlopToTheMovingRowAndOwnsTheRestOfTheDrag() {
        var replies = 0
        var taps = 0
        val pulses = mutableListOf<HapticFeedbackType>()
        val haptics =
            object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                    pulses += hapticFeedbackType
                }
            }
        var slop = 0f
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                val configuration = LocalViewConfiguration.current
                SideEffect { slop = configuration.touchSlop }
                CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                    Box(Modifier.size(300.dp, 64.dp).testTag("swipe_host")) {
                        SwipeToReplyContainer(onReply = { replies++ }) { modifier ->
                            Box(modifier.fillMaxSize().testTag("reply_row").combinedClickable(onClick = { taps++ }))
                        }
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val host = compose.onNodeWithTag("swipe_host")
        val row = compose.onNodeWithTag("reply_row")
        val origin = row.getUnclippedBoundsInRoot().left

        fun travel() = (row.getUnclippedBoundsInRoot().left - origin).value

        host.performTouchInput {
            down(center)
            moveBy(Offset(slop + 72.dp.toPx(), 0f))
            advanceEventTime(90)
            up()
        }
        compose.mainClock.advanceTimeBy(80)
        val settling = travel()
        assertTrue("The short first swipe is on its way back", settling in 14f..44f)
        host.performTouchInput {
            down(center)
            moveBy(Offset(slop + 8.dp.toPx(), 0f), delayMillis = 1)
        }
        compose.mainClock.advanceTimeByFrame()
        val caught = travel()
        assertEquals("Slop is not applied to the inherited distance", settling + 8f * SWIPE_REPLY_RESISTANCE, caught, 3f)
        compose.mainClock.advanceTimeBy(400)
        assertEquals("The old spring cannot move the newly held row", caught, travel(), 0f)
        host.performTouchInput {
            moveBy(Offset(84.dp.toPx(), 0f))
            moveBy(Offset(-80.dp.toPx(), 0f))
            moveBy(Offset(80.dp.toPx(), 0f))
        }
        compose.runOnIdle {
            assertEquals(listOf(HapticFeedbackType.LongPress), pulses)
            assertEquals(0, replies)
        }
        host.performTouchInput { up() }
        compose.runOnIdle { assertEquals("Reply is dispatched on release, before settling", 1, replies) }
        host.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(800)
        assertEquals(0f, travel(), 0f)
        compose.runOnIdle {
            assertEquals("Only the tap during return reaches the child", 1, taps)
            assertEquals(1, replies)
        }
    }

    @Test
    fun disablingRestartingAndRemovingTheRowRetireTheGestureWithoutReply() {
        var enabled by mutableStateOf(true)
        var mounted by mutableStateOf(true)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var replies = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.size(300.dp, 64.dp).testTag("swipe_host")) {
                        if (mounted) {
                            SwipeToReplyContainer(onReply = { replies++ }, enabled = enabled) { modifier ->
                                Box(modifier.fillMaxSize().testTag("reply_row"))
                            }
                        }
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val host = compose.onNodeWithTag("swipe_host")
        val row = compose.onNodeWithTag("reply_row")
        val indicator = compose.onNodeWithTag("swipe_reply_indicator", useUnmergedTree = true)
        val parked = row.getUnclippedBoundsInRoot()

        fun update(change: () -> Unit) {
            compose.runOnIdle {
                change()
                Snapshot.sendApplyNotifications()
            }
        }

        fun drag() {
            host.performTouchInput {
                down(center)
                moveBy(Offset(120.dp.toPx() * if (direction == LayoutDirection.Ltr) 1f else -1f, 0f))
            }
            compose.mainClock.advanceTimeByFrame()
            assertTrue(row.getUnclippedBoundsInRoot() != parked)
        }

        fun parkedWithoutReply() {
            compose.mainClock.advanceTimeBy(48)
            assertEquals(parked, row.getUnclippedBoundsInRoot())
            indicator.assertDoesNotExist()
            compose.runOnIdle { assertEquals(0, replies) }
        }

        drag()
        update { enabled = false }
        parkedWithoutReply()
        host.performTouchInput { up() }
        update { enabled = true }
        compose.mainClock.advanceTimeByFrame()
        drag()
        update { direction = LayoutDirection.Rtl }
        parkedWithoutReply()
        host.performTouchInput { up() }
        drag()
        host.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(64)
        assertTrue("Cancellation returns without committing", row.getUnclippedBoundsInRoot() != parked)
        update { enabled = false }
        parkedWithoutReply()
        update { enabled = true }
        compose.mainClock.advanceTimeByFrame()
        drag()
        update { mounted = false }
        compose.mainClock.advanceTimeByFrame()
        row.assertDoesNotExist()
        host.performTouchInput { up() }
        update { mounted = true }
        parkedWithoutReply()
    }

    @Test
    fun zeroScaleStillTracksContactAndCommitsWithoutASettle() {
        scale.scaleFactor = 0f
        var replies = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.size(300.dp, 64.dp).testTag("swipe_host")) {
                    SwipeToReplyContainer(onReply = { replies++ }) { modifier ->
                        Box(modifier.fillMaxSize().testTag("reply_row"))
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val host = compose.onNodeWithTag("swipe_host")
        val row = compose.onNodeWithTag("reply_row")
        val parked = row.getUnclippedBoundsInRoot()
        host.performTouchInput {
            down(center)
            moveBy(Offset(120.dp.toPx(), 0f))
        }
        compose.mainClock.advanceTimeByFrame()
        assertTrue(row.getUnclippedBoundsInRoot().left > parked.left)
        compose.runOnIdle { assertEquals(0, replies) }
        host.performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(parked, row.getUnclippedBoundsInRoot())
        compose.runOnIdle { assertEquals(1, replies) }
    }

    @Test
    fun disablingSwipeStopsGestureButKeepsOtherReplyActions() {
        val enabled = mutableStateOf(true)
        var replies = 0
        var longPresses = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                SwipeToReplyContainer(onReply = { replies++ }, enabled = enabled.value) { modifier ->
                    Box(
                        modifier =
                            modifier
                                .size(width = 300.dp, height = 64.dp)
                                .testTag("reply_row")
                                .combinedClickable(onClick = {}, onLongClick = { longPresses++ }),
                    )
                }
            }
        }

        fun swipeRow() {
            val start = with(compose.density) { Offset(75.dp.toPx(), 32.dp.toPx()) }
            val end = with(compose.density) { Offset(270.dp.toPx(), 32.dp.toPx()) }
            compose.onNodeWithTag("reply_row").performTouchInput {
                swipe(start = start, end = end, durationMillis = 300)
            }
        }

        swipeRow()
        compose.runOnIdle { assertEquals(1, replies) }
        compose.runOnIdle { enabled.value = false }
        swipeRow()
        compose.runOnIdle { assertEquals(1, replies) }
        compose.onNodeWithTag("reply_row").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(1, longPresses) }
        val accessibleReply =
            compose
                .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions), useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single { it.label == "Reply" }
        compose.runOnIdle { assertTrue(accessibleReply.action()) }
        compose.runOnIdle { assertEquals(2, replies) }
    }

    @Test
    fun rtlSwipeMovesRowLeftRevealsIndicatorOnRightAndRepliesOnRelease() {
        var replies = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(Modifier.size(width = 280.dp, height = 64.dp).testTag("swipe_host")) {
                        SwipeToReplyContainer(onReply = { replies++ }) { modifier ->
                            Box(modifier.fillMaxSize().testTag("reply_row"))
                        }
                    }
                }
            }
        }
        val host = compose.onNodeWithTag("swipe_host")
        val row = compose.onNodeWithTag("reply_row")
        val indicator = compose.onNodeWithTag("swipe_reply_indicator", useUnmergedTree = true)
        val restingBounds = row.getUnclippedBoundsInRoot()
        indicator.assertDoesNotExist()

        host.performTouchInput {
            down(center)
            moveTo(center - Offset(120.dp.toPx(), 0f))
        }

        val draggedBounds = row.getUnclippedBoundsInRoot()
        val indicatorBounds = indicator.getUnclippedBoundsInRoot()
        val indicatorCenter = (indicatorBounds.left + indicatorBounds.right) / 2f
        assertTrue(draggedBounds.left < restingBounds.left)
        assertTrue(indicatorCenter > draggedBounds.right && indicatorCenter < restingBounds.right)
        val glyph = indicator.fetchSemanticsNode()
        assertEquals("The armed RTL cue reaches full scale", glyph.size.width.toFloat(), glyph.boundsInRoot.width, 1f)
        compose.runOnIdle { assertEquals(0, replies) }

        host.performTouchInput { up() }

        compose.runOnIdle { assertEquals(1, replies) }
        assertEquals(restingBounds, row.getUnclippedBoundsInRoot())
        indicator.assertDoesNotExist()
    }
}
