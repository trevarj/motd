package io.github.trevarj.motd

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.history.TimelineSeam
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.ui.chat.MessageList
import io.github.trevarj.motd.ui.chat.TimelineSeamState
import io.github.trevarj.motd.ui.chat.timelineAnchor
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_FAILED_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_IDLE_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_LOADING_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_TAG
import io.github.trevarj.motd.ui.components.CHAT_GAP_DIVIDER_UNRECOVERABLE_TAG
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class HistorySeamRepairUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(1f)
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = scale)

    private fun message(
        id: Long,
        sender: String,
        body: String,
    ) = MessageEntity(
        id = id,
        bufferId = 1,
        msgid = "m$id",
        serverTime = 1_779_707_520_000L + id * 60_000,
        sender = sender,
        kind = MessageKind.PRIVMSG,
        text = body,
        isSelf = false,
        dedupKey = "fixture-$id",
        timelineOrder = id,
    )

    private val older = message(1, "Ada", "Where shall we meet?")
    private val recovered = message(2, "June", "By the footbridge.")
    private val newer = message(3, "Kai", "See you there at noon.")
    private val pages = MutableStateFlow(PagingData.from(listOf(newer, older)))
    private val gap = TimelineSeam(37, TimelineAnchor(newer.serverTime, newer.id, newer.timelineOrder), recoverable = true)
    private val idle = TimelineSeamState(seams = listOf(gap), historyUnavailable = false)
    private val filling = idle.copy(filling = setOf(gap.gapId))
    private val closed = idle.copy(seams = emptyList())
    private var seams by mutableStateOf(idle)
    private val taps = mutableListOf<Long>()
    private val list = LazyListState()

    private fun mount(
        narrow: Boolean = false,
        marker: TimelineAnchor? = null,
    ) {
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, if (narrow) 2f else 1f),
                LocalLayoutDirection provides if (narrow) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                MotdTheme(dynamicColor = false, paletteMode = if (narrow) PaletteMode.LIGHT else PaletteMode.DARK) {
                    MessageList(
                        modifier = Modifier.size(if (narrow) 220.dp else 360.dp, if (narrow) 620.dp else 280.dp).background(MaterialTheme.colorScheme.surface),
                        items = pages.collectAsLazyPagingItems(context = Dispatchers.Unconfined),
                        listState = list,
                        networkId = 1,
                        bufferId = 1,
                        readMarkerTime = marker,
                        timelineSeams = seams,
                        onLoadGap = { taps += it },
                        onLongPress = {},
                        onReply = {},
                        onReact = { _, _ -> },
                        onOpenMedia = { _, _ -> },
                        onRetry = {},
                        loadPreview = { _, _ -> null },
                        richContentReady = false,
                        showImages = false,
                        showLinkPreviews = false,
                        onOpenLink = {},
                        onOpenPalette = { _, _ -> },
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun show(
        state: TimelineSeamState,
        insert: Boolean = false,
    ) {
        compose.runOnIdle {
            if (insert) pages.value = PagingData.from(listOf(newer, recovered, older))
            seams = state
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun bitmap() = compose.onNodeWithTag("chat_timeline").captureToImage().asAndroidBitmap()

    private fun painted(node: SemanticsNodeInteraction): Bitmap {
        val root = compose.onNodeWithTag("chat_timeline").fetchSemanticsNode().boundsInRoot
        val area = node.fetchSemanticsNode().boundsInRoot
        return Bitmap.createBitmap(bitmap(), (area.left - root.left).toInt(), (area.top - root.top).toInt(), area.width.toInt(), area.height.toInt())
    }

    private fun edge(): Bitmap {
        val layout = list.layoutInfo
        val row = layout.visibleItemsInfo.single { it.key == newer.id }
        val image = bitmap()
        return Bitmap.createBitmap(image, 0, layout.viewportEndOffset - row.offset - row.size, image.width, with(compose.density) { 5.dp.roundToPx() })
    }

    @Test
    fun visibleRetrySettlesOnceAtTheAnchoredRowOnlyWhenTheGapCloses() {
        mount()
        val folder = System.getenv("MOTD_SEAM_CAPTURE_DIR")?.let { File(it).apply { mkdirs() } }
        val origin = compose.mainClock.currentTime

        fun hold(
            name: String,
            duration: Long,
            interval: Long = duration,
        ) {
            if (folder == null) {
                compose.mainClock.advanceTimeBy(duration)
                return
            }
            repeat((duration / interval).toInt()) {
                val tick = (compose.mainClock.currentTime - origin).toString().padStart(5, '0')
                File(folder, "$tick-$name.png").outputStream().use { assertTrue(bitmap().compress(Bitmap.CompressFormat.PNG, 100, it)) }
                compose.mainClock.advanceTimeBy(interval)
            }
        }

        val button = compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG)
        val anchor = compose.onNodeWithTag("chat_message_m3", useUnmergedTree = true)
        val anchorBounds = anchor.fetchSemanticsNode().boundsInRoot
        val slot = button.fetchSemanticsNode().boundsInRoot
        hold("idle", 640)
        button.performClick()
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_IDLE_TAG, useUnmergedTree = true).assertIsDisplayed()
        show(filling)
        button.assertHasNoClickAction()
        assertEquals(slot, button.fetchSemanticsNode().boundsInRoot)
        hold("loading", 640, 32)
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_LOADING_TAG, useUnmergedTree = true).assertIsDisplayed()
        show(idle.copy(failed = setOf(gap.gapId)))
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_FAILED_TAG, useUnmergedTree = true).assertIsDisplayed()
        hold("failed", 640)
        button.performClick()
        assertEquals(listOf(gap.gapId, gap.gapId), taps)
        show(filling)
        hold("retry", 320, 32)

        fun leftEdge(): Bitmap {
            val image = button.captureToImage().asAndroidBitmap()
            return Bitmap.createBitmap(image, 0, 0, image.width / 6, image.height)
        }

        val held = leftEdge()
        hold("retry", 320, 32)
        assertTrue("The material cannot sweep or hint at progress during the fetch", held.sameAs(leftEdge()))
        assertEquals(slot, button.fetchSemanticsNode().boundsInRoot)
        show(closed, insert = true)
        button.assertDoesNotExist()
        hold("resolved", 32, 16)
        val sender = compose.onNodeWithText(recovered.sender, useUnmergedTree = true).assertIsDisplayed()
        val arrivingSender = painted(sender)
        hold("resolved", 32, 16)
        compose.onNodeWithText(recovered.text, useUnmergedTree = true).assertIsDisplayed()
        val pressed = edge()
        assertEquals(anchorBounds, anchor.fetchSemanticsNode().boundsInRoot)
        hold("resolved", 384, 16)
        val settled = edge()
        assertTrue("The older island must not slide across the recovered sender", arrivingSender.sameAs(painted(sender)))
        assertFalse("The visible repair should briefly press the torn edge flat", pressed.sameAs(settled))
        hold("settled", 640)
        assertTrue("The seam cannot pulse again on a stationary page", settled.sameAs(edge()))
        assertEquals(anchorBounds, anchor.fetchSemanticsNode().boundsInRoot)
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0, list.firstVisibleItemScrollOffset)
        show(idle.copy(seams = listOf(gap.copy(recoverable = false))))
        val expired = compose.onNodeWithTag(CHAT_GAP_DIVIDER_UNRECOVERABLE_TAG).assertIsDisplayed().assertHasNoClickAction()
        val firstExpiry = painted(expired)
        hold("unrecoverable", 640, 16)
        val settledExpiry = painted(expired.assertIsDisplayed())
        assertTrue("An inserted expiry notice must be unobscured from its first frame", firstExpiry.sameAs(settledExpiry))
        hold("unrecoverable", 640)
        assertTrue("The permanent label must stay still", settledExpiry.sameAs(painted(expired)))
        assertEquals(anchorBounds, anchor.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun delayedHistoryPageNeverSlidesTheRetainedSelfRowAcrossTheFirstRecoveredFrame() {
        val retained = older.copy(isSelf = true, text = "Retained note before the outage")
        val anchor = message(25, "MotionFeed", "After the outage")
        val history = (24L downTo 2L).map { message(it, "MotionFeed", "Recovered near the footbridge $it") }
        pages.value = PagingData.from(listOf(anchor, retained))
        val slot = listOf(gap.copy(position = anchor.timelineAnchor()))
        seams = idle.copy(seams = slot)
        mount(marker = history.first().timelineAnchor())
        show(filling.copy(seams = slot))
        val marker = compose.onNodeWithTag("chat_read_marker_divider", useUnmergedTree = true)
        val anchored = marker.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val self = compose.onNodeWithText(retained.text, useUnmergedTree = true)
        val before = self.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val control = compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG)
        val height =
            control
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
                .height

        show(closed)
        control.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(96)
        assertEquals(before.top + height, self.fetchSemanticsNode().boundsInRoot.top, .5f)
        compose.runOnIdle {
            pages.value = PagingData.from(listOf(anchor) + history + retained)
            Snapshot.sendApplyNotifications()
        }
        val recoveredRow = history.first()
        val deadline = compose.mainClock.currentTime + 1_000
        while (list.layoutInfo.visibleItemsInfo.none { it.key == recoveredRow.id } && compose.mainClock.currentTime < deadline) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        val firstOlderSlot = list.layoutInfo.visibleItemsInfo.single { it.index == 1 }
        assertEquals("The first older slot must receive the recovered page", recoveredRow.id, firstOlderSlot.key)
        val arriving = compose.onNodeWithText(recoveredRow.text, useUnmergedTree = true).assertIsDisplayed()
        val firstFrame = painted(arriving)
        val firstBounds = arriving.fetchSemanticsNode().boundsInRoot
        assertEquals(anchored, marker.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(640)
        assertEquals(firstBounds, arriving.fetchSemanticsNode().boundsInRoot)
        assertTrue("The retained footer must never obscure the arriving row", firstFrame.sameAs(painted(arriving)))
        assertEquals(anchored, marker.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun removalOfTheControlIsNotProofOfResolution() {
        mount()
        for (next in listOf(closed.copy(observed = false), closed.copy(failed = setOf(gap.gapId)), closed.copy(filling = setOf(gap.gapId)))) {
            show(filling)
            show(next)
            compose.mainClock.advanceTimeBy(64)
            val after = edge()
            compose.mainClock.advanceTimeBy(480)
            assertTrue("An unconfirmed seam must not show a recovery", after.sameAs(edge()))
        }
    }

    @Test
    fun gapThatMovedOffscreenMustNotRepairItsFormerRow() {
        mount()
        show(filling)
        val moved = gap.copy(position = TimelineAnchor(recovered.serverTime, recovered.id, recovered.timelineOrder))
        compose.runOnIdle {
            pages.value = PagingData.from(listOf(newer, recovered.copy(text = "A long passage\n".repeat(24)), older))
        }
        show(filling.copy(seams = listOf(moved)))
        compose.mainClock.advanceTimeBy(640)
        compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG).assertIsNotDisplayed()
        show(closed)
        compose.mainClock.advanceTimeBy(64)
        val after = edge()
        compose.mainClock.advanceTimeBy(480)
        assertTrue("A receded seam must not replay over the original anchor", after.sameAs(edge()))
    }

    @Test
    fun reducedMotionDoesNotLeaveARepairForLater() {
        mount()
        show(filling)
        compose.runOnIdle { scale.scaleFactor = 0f }
        show(closed, insert = true)
        compose.mainClock.advanceTimeBy(64)
        val still = edge()
        compose.runOnIdle { scale.scaleFactor = 1f }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(still.sameAs(edge()))
        compose.mainClock.advanceTimeBy(480)
        assertTrue(still.sameAs(edge()))
    }

    @Test
    fun narrowRtlAtDoubleFontScaleYieldsTheEdgeSpaceToTheEntireLabel() {
        mount(narrow = true)
        for ((state, tag) in listOf(idle to CHAT_GAP_DIVIDER_IDLE_TAG, idle.copy(failed = setOf(gap.gapId)) to CHAT_GAP_DIVIDER_FAILED_TAG)) {
            show(state)
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNodeWithTag(tag, useUnmergedTree = true)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
            val text = layouts.single()
            assertTrue(text.lineCount > 1)
            assertFalse(text.hasVisualOverflow)
            assertEquals(text.layoutInput.text.length, text.getLineEnd(text.lineCount - 1))
            compose.onNodeWithTag(CHAT_GAP_DIVIDER_TAG).assertHasClickAction().performClick()
        }
        assertEquals(listOf(gap.gapId, gap.gapId), taps)
    }
}
