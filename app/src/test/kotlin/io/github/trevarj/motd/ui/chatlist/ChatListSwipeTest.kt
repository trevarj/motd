package io.github.trevarj.motd.ui.chatlist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class ChatListSwipeTest {
    @get:Rule val composeRule = createComposeRule()

    private var actions = 0
    private var opened = 0
    private var touchSlop = 0f
    private val haptics = mutableListOf<HapticFeedbackType>()
    private val recordingHaptics =
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                haptics.add(hapticFeedbackType)
            }
        }

    @Test
    fun `fast short flick returns toward origin without traveling offscreen`() {
        showRow()
        val origin = surfaceBounds()
        composeRule.mainClock.autoAdvance = false
        swipe().performTouchInput {
            down(Offset(width * 0.95f, center.y))
            moveTo(Offset(width * 0.7f, center.y), delayMillis = 16L)
        }
        composeRule.mainClock.advanceTimeByFrame()
        val released = surfaceBounds()
        assertTrue(released.left < origin.left)
        assertTrue(released.right > origin.left)
        swipe().performTouchInput { up() }

        var previousLeft = released.left.value
        repeat(24) {
            composeRule.mainClock.advanceTimeByFrame()
            val bounds = surfaceBounds()
            assertTrue("The row must return, not first fling away: $bounds", bounds.left.value >= previousLeft - 0.5f)
            assertTrue("The foreground must remain onscreen: $bounds", bounds.right > origin.left)
            assertEquals((origin.right - origin.left).value, (bounds.right - bounds.left).value, 0.5f)
            assertEquals(0, actions)
            previousLeft = bounds.left.value
        }
        assertTrue(previousLeft > released.left.value)
        finishSettling()
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
        assertEquals(0, actions)
    }

    @Test
    fun `96dp caps the wide row threshold and committed mark read settles home`() {
        showRow()
        assertMarkReadThreshold(96.dp)
    }

    @Test
    fun `narrow row arms at forty percent of its width`() {
        showRow(rowWidth = 160.dp)
        assertMarkReadThreshold(64.dp)
    }

    private fun assertMarkReadThreshold(threshold: Dp) {
        val origin = surfaceBounds()
        composeRule.mainClock.autoAdvance = false
        // Leave 4dp on each side so event-coordinate rounding can't decide the result.
        dragTo(threshold - 4.dp)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(surfaceBounds().left < origin.left)
        assertThresholdHaptics(0)
        swipe().performTouchInput { up() }
        finishSettling()
        assertEquals(0, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)

        dragTo(threshold + 4.dp)
        composeRule.mainClock.advanceTimeByFrame()
        val released = surfaceBounds()
        assertThresholdHaptics(1)
        swipe().performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(64L)
        val settling = surfaceBounds()
        assertTrue("Mark read must settle home, not outward: $settling", settling.left > released.left)
        assertTrue("Mark read must animate, not snap home: $settling", settling.left < origin.left)
        assertEquals(0, actions)
        finishSettling()
        assertEquals(1, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
        assertThresholdHaptics(1)
    }

    @Test
    fun `tap during committed settle cannot open the chat`() {
        showRow()
        composeRule.mainClock.autoAdvance = false
        dragTo(100.dp)
        swipe().performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(64L)
        swipe().performTouchInput {
            down(center)
            up()
        }
        finishSettling()
        assertEquals(0, opened)
        assertEquals(1, actions)

        swipe().performTouchInput {
            down(center)
            up()
        }
        composeRule.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun `full archive drag settles left then resets before the row can be swiped again`() {
        showRow(swipeAction = ChatListSwipeAction.ARCHIVE)
        val origin = surfaceBounds()
        composeRule.mainClock.autoAdvance = false
        dragTo(220.dp)
        composeRule.mainClock.advanceTimeByFrame()
        val released = surfaceBounds()
        swipe().performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(64L)
        assertTrue(surfaceBounds().left < released.left)
        assertEquals(0, actions)
        finishSettling()
        assertEquals(1, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)

        dragTo(220.dp)
        swipe().performTouchInput { up() }
        finishSettling()
        assertEquals(2, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
    }

    @Test
    fun `retreat disarms but jitter and rearming do not repeat the threshold tick`() {
        showRow()
        val origin = surfaceBounds()
        composeRule.mainClock.autoAdvance = false
        dragTo(100.dp)
        assertThresholdHaptics(1)
        swipe().performTouchInput {
            moveToDistance(80.dp) // Past the disarm point.
            moveToDistance(91.dp) // Inside the hysteresis band, not enough to rearm.
            up()
        }
        finishSettling()
        assertEquals(0, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
        assertThresholdHaptics(1)

        dragTo(100.dp)
        swipe().performTouchInput {
            moveToDistance(80.dp)
            moveToDistance(100.dp) // Rearm after disarming.
            moveToDistance(91.dp)
            moveToDistance(99.dp)
            moveToDistance(91.dp) // Stay armed through jitter below 96dp.
        }
        assertThresholdHaptics(2)
        swipe().performTouchInput { up() }
        finishSettling()
        assertEquals(1, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
        assertThresholdHaptics(2)
    }

    @Test
    fun `cancel after crossing threshold returns without acting`() {
        showRow()
        val origin = surfaceBounds()
        composeRule.mainClock.autoAdvance = false
        dragTo(100.dp)
        assertThresholdHaptics(1)
        swipe().performTouchInput { cancel() }
        finishSettling()
        assertEquals(0, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
    }

    @Test
    fun `RTL accepts rightward drag and ignores leftward drag`() {
        showRow(direction = LayoutDirection.Rtl)
        val origin = surfaceBounds()
        composeRule.mainClock.autoAdvance = false

        dragTo(100.dp)
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
        swipe().performTouchInput { up() }
        finishSettling()
        assertEquals(0, actions)
        assertThresholdHaptics(0)

        dragTo(100.dp, towardRight = true)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(surfaceBounds().left > origin.left)
        assertThresholdHaptics(1)
        swipe().performTouchInput { up() }
        finishSettling()
        assertEquals(1, actions)
        assertEquals(origin.left.value, surfaceBounds().left.value, 0.5f)
    }

    private fun swipe() = composeRule.onNodeWithTag("chatlist_swipe_1")

    private fun surfaceBounds() = composeRule.onNodeWithTag("chatlist_row_surface_1").getUnclippedBoundsInRoot()

    private fun finishSettling() {
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
    }

    private fun dragTo(
        distance: Dp,
        towardRight: Boolean = false,
    ) {
        swipe().performTouchInput {
            down(Offset(startX(towardRight), center.y))
            moveToDistance(distance, towardRight)
        }
    }

    private fun TouchInjectionScope.startX(towardRight: Boolean) = width * if (towardRight) 0.1f else 0.9f

    private fun TouchInjectionScope.moveToDistance(
        distance: Dp,
        towardRight: Boolean = false,
    ) {
        // The native recognizer starts displacement after horizontal touch slop.
        val travel = touchSlop + distance.toPx()
        val x = startX(towardRight) + if (towardRight) travel else -travel
        moveTo(Offset(x, center.y))
    }

    private fun assertThresholdHaptics(count: Int) {
        composeRule.runOnIdle {
            assertEquals(List(count) { HapticFeedbackType.GestureThresholdActivate }, haptics)
        }
    }

    private fun showRow(
        rowWidth: Dp = 288.dp,
        swipeAction: ChatListSwipeAction = ChatListSwipeAction.MARK_READ,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        val row =
            ChatListRow(
                bufferId = 1,
                networkId = 1,
                networkName = "network",
                displayName = "chat",
                type = BufferType.QUERY,
                pinned = false,
                muted = false,
                lastMessageText = null,
                lastMessageSender = null,
                lastMessageTime = null,
                unreadCount = 0,
                mentionCount = 0,
            )
        composeRule.setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalHapticFeedback provides recordingHaptics,
            ) {
                MaterialTheme {
                    Box(Modifier.width(rowWidth)) {
                        SelectableChatListRow(
                            row = row,
                            presence = null,
                            isFriend = false,
                            multiNetwork = false,
                            onOpenBuffer = { opened++ },
                            archiveMode = false,
                            swipeAction = swipeAction,
                            selected = false,
                            active = false,
                            selectionActive = false,
                            onToggleSelection = {},
                            onStartSelection = {},
                            onSwipe = { actions++ },
                        )
                    }
                }
            }
        }
    }
}
