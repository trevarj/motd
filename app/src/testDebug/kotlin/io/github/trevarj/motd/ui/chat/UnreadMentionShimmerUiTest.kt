package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.prefs.KeywordMatch
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.repo.SUPPRESS_UNREAD
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.flowOf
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class UnreadMentionShimmerUiTest {
    private val motionScale =
        object : MotionDurationScale {
            override val scaleFactor = 1f
        }

    @get:Rule(order = 0)
    val dispatcher = UiDispatcherResetRule()

    @get:Rule(order = 1)
    val compose = createComposeRule(effectContext = motionScale)

    @Test
    fun unreadMentionsShimmerOnFirstViewOnlyIncludingWhenTheViewportMarksRead() {
        val room = BufferEntity(id = 1, networkId = 1, name = "#room", displayName = "#room", type = BufferType.CHANNEL, joined = true)
        val readIndex = 29
        val unreadIndex = 28
        val suppressedIndex = 27
        val silentIndex = 26
        val initialIndex = 54
        val historyIndex = 24
        val history =
            List(90) { index ->
                val timeIndex = if (index == unreadIndex) readIndex else index
                MessageEntity(
                    id = index + 1L,
                    bufferId = room.id,
                    serverTime = (90 - timeIndex) * 1_000L,
                    sender = "sender$index",
                    kind = MessageKind.PRIVMSG,
                    text = "History message $index",
                    dedupKey = "mention-history-$index",
                    timelineOrder = 90L - index,
                    hasMention = index in silentIndex..readIndex || index == 0,
                    directMention = index in suppressedIndex..readIndex || index == 0,
                    keywordMatch = KeywordMatch.SILENT.takeIf { index == silentIndex },
                    suppressedSignals = SUPPRESS_UNREAD.takeIf { index == suppressedIndex },
                )
            }

        fun anchor(index: Int) = history[index].let { TimelineAnchor(it.serverTime, it.id, it.timelineOrder) }

        val read = anchor(readIndex)
        val newest = anchor(0)
        val entry = UnreadEntrySnapshot(marker = anchor(silentIndex), loadedCount = silentIndex, lowerBound = true)
        var readMarker by mutableStateOf(read)
        var readMarkerResolved by mutableStateOf(true)
        var viewportReady by mutableStateOf(false)
        val pages = flowOf(PagingData.from(history))
        val timeline = LazyListState()

        compose.setContent {
            val items = pages.collectAsLazyPagingItems()
            val presentation = remember(items) { ChatPresentation(items, timeline, mutableFloatStateOf(1f)) }
            MotdTheme(layoutDensity = LayoutDensity.TWO_LINE, dynamicColor = false, syncSystemBars = false) {
                Box(Modifier.fillMaxSize()) {
                    ChatContent(
                        state =
                            ChatState(
                                buffer = room.copy(localReadAnchorTime = readMarker.serverTime, localReadAnchorEventId = readMarker.eventId),
                                connState = IrcClientState.Ready("me", emptySet(), emptyMap()),
                            ),
                        items = items,
                        presentation = presentation,
                        composerEnabled = true,
                        onBack = {},
                        onOpenChannelInfo = {},
                        onOpenSearch = {},
                        onOpenMedia = { _, _ -> },
                        onOpenPalette = { _, _ -> },
                        nickNormalizer = { it.lowercase() },
                        onSubmit = { _, _ -> },
                        onTyping = {},
                        onSetReply = {},
                        onReact = { _, _ -> },
                        onRetry = {},
                        loadPreview = { _, _ -> null },
                        conversationLayout = ConversationLayoutState(global = LayoutDensity.TWO_LINE),
                        entryPreparationReady = viewportReady,
                        viewportReadEnabled = viewportReady,
                        entryState = EntryPositionState.Settled,
                        unreadEntrySnapshot = entry,
                        readMarkerLive = readMarker.takeIf { readMarkerResolved },
                        preparedReadMarker = { read },
                        rawNewestAnchor = newest,
                        onMarkRead = { readMarker = maxOf(readMarker, it) },
                        collapseTitleBar = false,
                        showImages = false,
                        showLinkPreviews = false,
                    )
                }
            }
        }

        fun row(index: Int) = compose.onNodeWithTag(timelineMessageTag(null, history[index].id), useUnmergedTree = true)

        fun pixels(index: Int) = row(index).captureToImage().asAndroidBitmap()

        fun scrollTo(index: Int) {
            compose.runOnIdle { timeline.requestScrollToItem(index) }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }

        compose.waitUntil(5_000) { timeline.layoutInfo.totalItemsCount >= history.size }
        scrollTo(initialIndex)
        compose.runOnIdle { viewportReady = true }

        row(initialIndex + 2).assertIsDisplayed()
        row(unreadIndex).assertIsNotDisplayed()
        row(0).assertIsNotDisplayed()
        compose.mainClock.autoAdvance = false
        scrollTo(historyIndex)
        val staticRows = listOf(readIndex, suppressedIndex, silentIndex).associateWith { pixels(it) }
        val firstView =
            List(8) {
                compose.mainClock.advanceTimeBy(64)
                staticRows.forEach { (index, resting) ->
                    assertTrue("Row $index must not shimmer", resting.sameAs(pixels(index)))
                }
                pixels(unreadIndex)
            }
        compose.mainClock.advanceTimeBy(512)
        val resting = pixels(unreadIndex)
        assertTrue("The first view of the unread mention must shimmer", firstView.any { !resting.sameAs(it) })
        assertEquals("History browsing must not advance the read marker", read, compose.runOnIdle { readMarker })

        scrollTo(initialIndex)
        row(unreadIndex).assertIsNotDisplayed()
        scrollTo(historyIndex)
        repeat(8) {
            compose.mainClock.advanceTimeBy(64)
            assertTrue("Revisiting the still-unread mention must not replay it", resting.sameAs(pixels(unreadIndex)))
        }

        compose.runOnIdle { readMarkerResolved = false }
        compose.mainClock.advanceTimeByFrame()
        scrollTo(0)
        val newestWhileRead =
            List(8) {
                compose.mainClock.advanceTimeBy(64)
                if (compose.runOnIdle { readMarker == newest }) pixels(0) else null
            }.filterNotNull()
        assertEquals("The visible newest row must advance the read marker", newest, compose.runOnIdle { readMarker })
        compose.mainClock.advanceTimeBy(512)
        val newestResting = pixels(0)
        assertTrue("Acknowledging the newest row must not erase its first-view shimmer", newestWhileRead.any { !newestResting.sameAs(it) })
    }
}
