package io.github.trevarj.motd

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.ReactionEntity
import io.github.trevarj.motd.data.db.buffer
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.db.network
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.settingsDataStore
import io.github.trevarj.motd.data.repo.ChatHistoryMediatorFactory
import io.github.trevarj.motd.data.repo.MessageRepository
import io.github.trevarj.motd.data.repo.MessageRepositoryImpl
import io.github.trevarj.motd.data.repo.ViewportRefreshAnchor
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilityReader
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.data.visibility.messagePagingQuery
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.chat.CHAT_ENTRY_VEIL_TAG
import io.github.trevarj.motd.ui.chat.ChatContent
import io.github.trevarj.motd.ui.chat.ChatPositionTarget
import io.github.trevarj.motd.ui.chat.ChatState
import io.github.trevarj.motd.ui.chat.ChatViewModel
import io.github.trevarj.motd.ui.chat.ChatViewModelTest
import io.github.trevarj.motd.ui.chat.ConversationLayoutState
import io.github.trevarj.motd.ui.chat.ConversationPresenceState
import io.github.trevarj.motd.ui.chat.EntryPositionState
import io.github.trevarj.motd.ui.chat.FoolCollapseChip
import io.github.trevarj.motd.ui.chat.FoolMessageCard
import io.github.trevarj.motd.ui.chat.descendantViews
import io.github.trevarj.motd.ui.components.FoolVisibilityExample
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class FoolCollapseUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(sdk = [26], qualifiers = "en-w411dp-h891dp")
    fun comfortableSelectionUsesCompletePlainBodyAndWholeCopyStaysRaw() = assertSelectionBodyAndWholeCopy(LayoutDensity.COMFORTABLE)

    @Test
    @Config(sdk = [26], qualifiers = "en-w411dp-h891dp")
    fun compactSelectionUsesCompletePlainBodyAndWholeCopyStaysRaw() = assertSelectionBodyAndWholeCopy(LayoutDensity.COMPACT)

    @Test
    @Config(sdk = [26], qualifiers = "en-w411dp-h891dp")
    fun twoLineSelectionUsesCompletePlainBodyAndWholeCopyStaysRaw() = assertSelectionBodyAndWholeCopy(LayoutDensity.TWO_LINE)

    private fun holdMessageBubble(nick: String) {
        val tag = "chat_message_fool-$nick"
        compose.onNodeWithTag("chat_timeline", useUnmergedTree = true).performScrollToNode(hasTestTag(tag))
        val row = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
        val messageActionsLabel = ApplicationProvider.getApplicationContext<Context>().getString(R.string.chat_bubble_actions)
        val sourceSurface =
            SemanticsMatcher("message long-press surface") {
                it.config.contains(SemanticsActions.OnLongClick) &&
                    it.config[SemanticsActions.OnLongClick].label == messageActionsLabel
            }
        val bubble =
            compose.onNode(hasAnyAncestor(hasTestTag(tag)) and sourceSurface, useUnmergedTree = true).assertIsDisplayed()
        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val bubbleBounds = bubble.fetchSemanticsNode().boundsInRoot
        row.performTouchInput {
            longClick(Offset(bubbleBounds.center.x, bubbleBounds.bottom - 1f) - rowBounds.topLeft)
        }
    }

    private val nativeHandles =
        SemanticsMatcher("native selection handle") { node ->
            node.config.any { it.key.name == "SelectionHandleInfo" }
        }

    private fun nativeCopyView(): View? =
        Shadow
            .extract<ShadowWindowManagerImpl>(
                ApplicationProvider.getApplicationContext<Context>().getSystemService(Context.WINDOW_SERVICE),
            ).views
            .asSequence()
            .flatMap { it.descendantViews() }
            .filterIsInstance<TextView>()
            .firstOrNull { it.isShown && it.text.toString().equals("Copy", ignoreCase = true) }

    private fun copyNativeSelection(expected: String) {
        var copy: View? = null
        compose.waitUntil(5_000) {
            compose.runOnIdle {
                copy = nativeCopyView()
                copy != null
            }
        }
        compose.runOnIdle {
            val action = generateSequence(checkNotNull(copy)) { it.parent as? View }.first { it.isClickable }
            assertTrue(action.performClick())
            val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
            assertEquals(
                expected,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
        }
        assertNativeSelectionRemoved()
    }

    private fun assertNativeSelectionRemoved() {
        compose.onNodeWithTag("message_selection").assertDoesNotExist()
        compose.onNodeWithTag("message_selection_text").assertDoesNotExist()
        assertTrue(compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        compose.runOnIdle { assertNull(nativeCopyView()) }
    }

    private fun grantDynamicReceiverPermission() {
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application).grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    private fun assertSelectionBodyAndWholeCopy(layout: LayoutDensity) {
        val raw = "\u0002Alpha\u0002 @middle\nhttps://example.org/path?q=full#fragment"
        val plain = "Alpha @middle\nhttps://example.org/path?q=full#fragment"
        val fixture = FoolTimelineFixture(layout = layout, aText = raw, nickMentionStyle = NickMentionStyle.CHIP, knownNicks = setOf("middle"))
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        var touchSlop = 0f

        fun holdSourceBubble() {
            val rowTag = "chat_message_fool-a"
            compose.onNodeWithTag("chat_timeline", useUnmergedTree = true).performScrollToNode(hasTestTag(rowTag))
            val text =
                compose
                    .onNode(
                        hasText("Alpha", substring = true) and hasAnyAncestor(hasTestTag(rowTag)),
                        useUnmergedTree = true,
                    ).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layoutResult = layouts.single()
            assertTrue("Normal CHIP display reserves native inline cells", layoutResult.placeholderRects.any { it != null })
            val ordinaryBodyOffset =
                layoutResult.layoutInput.text.text
                    .indexOf("Alpha") + 2
            text.performTouchInput { longClick(layoutResult.getBoundingBox(ordinaryBodyOffset).center) }
        }
        try {
            grantDynamicReceiverPermission()
            compose.setContent {
                val configuration = LocalViewConfiguration.current
                SideEffect { touchSlop = configuration.touchSlop }
                fixture.Content()
            }
            holdSourceBubble()
            compose.onNodeWithTag("message_action_select_text").performScrollTo().performClick()
            compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
            compose
                .onNode(
                    hasTestTag("message_selection") and hasAnyAncestor(hasTestTag("chat_timeline")),
                    useUnmergedTree = true,
                ).assertIsDisplayed()
            val selected = compose.onNodeWithTag("message_selection_text", useUnmergedTree = true).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            selected.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val textLayout = layouts.single()
            val text = textLayout.layoutInput.text.text
            assertTrue("The original body must expose the complete plain text and preview URL", text.endsWith(plain))
            assertEquals(2, compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().size)

            val chipStart = text.indexOf("@middle")
            assertTrue(
                "Selection uses plain native nick text, not chip annotations",
                textLayout.layoutInput.text
                    .getStringAnnotations("nick_chip", 0, text.length)
                    .isEmpty(),
            )
            assertTrue("Selection has no inline placeholders", textLayout.placeholderRects.isEmpty())
            assertTrue(chipStart >= 0)
            val proofs = File("build/reports/nick-mention-selection").apply { mkdirs() }
            File(proofs, "$layout-complete.png").outputStream().use {
                assertTrue(
                    compose
                        .onRoot()
                        .captureToImage()
                        .asAndroidBitmap()
                        .compress(Bitmap.CompressFormat.PNG, 100, it),
                )
            }
            val middleStart = text.indexOf("middle") + 1
            val middleEnd = middleStart + "idd".length
            val endHandle = compose.onAllNodes(nativeHandles, useUnmergedTree = true)[1]
            val endDelta =
                textLayout.getBoundingBox(middleEnd - 1).bottomRight -
                    textLayout.getBoundingBox(text.lastIndex).bottomRight
            val nickEndDelta =
                textLayout.getBoundingBox(text.indexOf("middle") + "middle".lastIndex).bottomRight -
                    textLayout.getBoundingBox(text.lastIndex).bottomRight
            endHandle.performTouchInput {
                down(center)
                // Native handle dragging consumes touch slop before reporting movement.
                moveTo(center + Offset(touchSlop + 1f, 0f))
                moveTo(center + nickEndDelta + Offset(touchSlop, 0f), delayMillis = 500)
                moveTo(center + endDelta + Offset(touchSlop, 0f), delayMillis = 100)
                up()
            }
            val startHandle = compose.onAllNodes(nativeHandles, useUnmergedTree = true)[0]
            val bodyStart = text.length - plain.length
            val startDelta =
                textLayout.getBoundingBox(middleStart).bottomLeft -
                    textLayout.getBoundingBox(bodyStart).bottomLeft
            startHandle.performTouchInput {
                down(center)
                moveTo(center + Offset(touchSlop + 1f, 0f))
                moveTo(center + startDelta + Offset(touchSlop, 0f), delayMillis = 500)
                up()
            }
            File(proofs, "$layout-partial-idd.png").outputStream().use {
                assertTrue(
                    compose
                        .onRoot()
                        .captureToImage()
                        .asAndroidBitmap()
                        .compress(Bitmap.CompressFormat.PNG, 100, it),
                )
            }
            copyNativeSelection("idd")
            holdSourceBubble()
            compose.onNodeWithTag("message_action_select_text").performScrollTo().performClick()
            assertEquals(2, compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().size)
            copyNativeSelection(plain)
            holdSourceBubble()
            compose.onNodeWithTag("message_selection").assertDoesNotExist()
            compose.onNodeWithTag("message_action_copy").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(
                    raw,
                    clipboard.primaryClip
                        ?.getItemAt(0)
                        ?.text
                        ?.toString(),
                )
            }
        } finally {
            fixture.close()
        }
    }

    @Test
    fun formattingOnlyBodyHasNoSelectionAction() {
        val fixture = FoolTimelineFixture(aText = "\u0002 \u000f")
        try {
            compose.setContent { fixture.Content() }
            holdMessageBubble("a")
            compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
            compose.onNodeWithTag("message_action_select_text").assertDoesNotExist()
            compose.onNodeWithTag("message_action_copy").assertIsDisplayed()
        } finally {
            fixture.close()
        }
    }

    @Test
    @Config(sdk = [26])
    fun liveConcealmentRemovesSelectedBodyAndNativeHandlesWithoutReopening() {
        val fixture = FoolTimelineFixture()
        try {
            grantDynamicReceiverPermission()
            compose.setContent { fixture.Content() }
            holdMessageBubble("a")
            compose.onNodeWithTag("message_action_select_text").performClick()
            compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
            compose.onNodeWithTag("message_selection_text").assertTextEquals("A body")
            assertEquals(2, compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().size)
            runBlocking { fixture.repo.setFoolPreferences("a", FoolPreferences(FoolsMode.COLLAPSE)) }
            compose.waitForIdle()
            assertNativeSelectionRemoved()
            compose.onNodeWithText("A body", useUnmergedTree = true).assertDoesNotExist()
            runBlocking { fixture.repo.setFoolPreferences("a", FoolPreferences(FoolsMode.DIMMED)) }
            compose.waitForIdle()
            assertNativeSelectionRemoved()
            holdMessageBubble("a")
            compose.onNodeWithTag("message_action_select_text").assertIsDisplayed()
        } finally {
            fixture.close()
        }
    }

    @Test
    @Config(sdk = [26], qualifiers = "en-w411dp-h891dp")
    fun hiddenRevealRevocationRemovesSelectionEvenWhileExpanded() {
        val fixture = FoolTimelineFixture()
        try {
            grantDynamicReceiverPermission()
            compose.setContent { fixture.Content() }
            toggleAll()
            holdMessageBubble("c")
            compose.onNodeWithTag("message_action_select_text").performScrollTo().performClick()
            compose.onNodeWithTag("message_selection_text").assertTextEquals("C body")
            assertEquals(2, compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().size)
            compose.runOnIdle { fixture.revealed.value = false }
            assertNativeSelectionRemoved()
            compose.onNodeWithTag("message_action_select_text").assertDoesNotExist()
            compose.onNodeWithText("C body", useUnmergedTree = true).assertDoesNotExist()
        } finally {
            fixture.close()
        }
    }

    @Test
    @Config(sdk = [26], qualifiers = "en-w411dp-h891dp")
    fun globalRestoreRemovesSelectionFromExpandedCollapsedFool() {
        val fixture = FoolTimelineFixture()
        try {
            grantDynamicReceiverPermission()
            compose.setContent { fixture.Content() }
            toggleAll()
            holdMessageBubble("b")
            compose.onNodeWithTag("message_action_select_text").performClick()
            compose.onNodeWithTag("message_selection_text").assertTextEquals("B body")
            assertEquals(2, compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().size)
            compose.runOnIdle { fixture.expandAllFools.value = false }
            assertNativeSelectionRemoved()
            compose.onNodeWithTag("message_action_select_text").assertDoesNotExist()
            compose.onNodeWithText("B body", useUnmergedTree = true).assertDoesNotExist()
        } finally {
            fixture.close()
        }
    }

    @Test
    fun blurRevealAndRestoreAreStableIdLocalAndImmediate() {
        val fixture = FoolTimelineFixture(defaultMode = FoolsMode.BLUR)
        try {
            compose.setContent { fixture.Content() }
            compose.onNodeWithTag("chat_fool_reveal_fool-a", useUnmergedTree = true).assertIsDisplayed().performClick()
            compose.onNodeWithText("A body").assertIsDisplayed()
            compose.onNodeWithText("B body").assertDoesNotExist()
            val revealedPixels = compose.onRoot().captureToImage()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithTag("chat_fool_collapse_fool-a").performClick()
            // Deliver the click's snapshot invalidation before committing the first UI frame.
            compose.runOnIdle { Snapshot.sendApplyNotifications() }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("A body").assertDoesNotExist()
            // The Compose clock does not drive Android's native draw pass. Observe that first
            // concealed frame without advancing an animation before checking the new cover's bounds.
            compose.waitForIdle()
            val concealedPixels = compose.onRoot().captureToImage()
            assertFalse(
                "Restore must repaint the revealed body immediately",
                revealedPixels.asAndroidBitmap().sameAs(concealedPixels.asAndroidBitmap()),
            )
            compose.onNodeWithTag("chat_fool_reveal_fool-a", useUnmergedTree = true).assertIsDisplayed()
            compose.mainClock.autoAdvance = true
            toggleAll()
            compose.onNodeWithText("A body").assertIsDisplayed()
            toggleAll()
            compose.onNodeWithTag("chat_fool_reveal_fool-a", useUnmergedTree = true).assertIsDisplayed()
            fixture.assertUnchanged()
        } finally {
            compose.mainClock.autoAdvance = true
            fixture.close()
        }
    }

    @Test fun collapse_affordance_fills_its_timeline_width_and_remains_tappable() {
        var collapsed = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.width(240.dp).testTag("timeline_width")) {
                    FoolCollapseChip("fool", "chat_fool_collapse_msgid-1") { collapsed = true }
                }
            }
        }
        compose.onNodeWithTag("chat_fool_collapse_msgid-1").assertWidthIsEqualTo(240.dp).performTouchInput {
            click(Offset(with(compose.density) { 240.dp.toPx() - 2f }, with(compose.density) { 12.dp.toPx() }))
        }
        assertTrue(collapsed)
    }

    @Test
    fun settingsExampleKeepsExpansionLocalAndShowsAllThreeVisibilityOutcomes() {
        val mode = mutableStateOf(FoolsMode.DIMMED)
        compose.setContent { MotdTheme(dynamicColor = false) { FoolVisibilityExample(mode.value) } }
        compose.onNodeWithText("See you in the channel!", substring = true).assertExists()
        compose.runOnIdle { mode.value = FoolsMode.COLLAPSE }
        compose.onNodeWithText("See you in the channel!", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("fool_example_placeholder").performClick()
        compose.onNodeWithText("See you in the channel!", substring = true).assertExists()
        compose.onNodeWithTag("fool_example_collapse_again").performClick()
        compose.onNodeWithTag("fool_example_placeholder").assertExists()
        compose.runOnIdle { mode.value = FoolsMode.HIDE }
        compose.onNodeWithTag("fool_example_placeholder").assertDoesNotExist()
        compose.onNodeWithText("See you in the channel!", substring = true).assertDoesNotExist()
        compose.onNodeWithText("The example row is hidden;", substring = true).assertExists()
    }

    @Test
    fun longFoolSenderDoesNotChangeHeaderHeightOnReveal() {
        val expanded = mutableStateOf(false)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                Box(Modifier.width(160.dp)) {
                    FoolMessageCard("very-long-irc-nickname-".repeat(3), expanded.value, "fool_header", { expanded.value = !expanded.value }) {
                        Text("Revealed message")
                    }
                }
            }
        }
        val header = compose.onNodeWithTag("fool_header").assertHeightIsEqualTo(40.dp).assertTouchHeightIsEqualTo(48.dp)
        header.performTouchInput { click(Offset(center.x, -2.dp.toPx())) }
        compose.onNodeWithText("Revealed message", useUnmergedTree = true).assertIsDisplayed()
        header.assertHeightIsEqualTo(40.dp).assertTouchHeightIsEqualTo(48.dp)
    }

    @Test
    fun collapsedFoolContentHasIntermediateHeightInBothDirections() {
        val fixture = FoolTimelineFixture()
        try {
            compose.setContent { fixture.Content() }
            compose.mainClock.autoAdvance = false
            val host = compose.onNodeWithTag("chat_fool_content_fool-b", useUnmergedTree = true)
            val messageTag = "chat_message_fool-b"
            val collapseTag = "chat_fool_collapse_fool-b"
            val closedHeader = compose.onNodeWithTag(messageTag, useUnmergedTree = true)
            val openHeader = compose.onNodeWithTag(collapseTag, useUnmergedTree = true)
            val bodyText = compose.onNodeWithText("B body", useUnmergedTree = true)
            val collapsedBounds = host.fetchSemanticsNode().boundsInRoot
            val collapsed = collapsedBounds.height
            val initialHeader = closedHeader.assertIsDisplayed().assertHeightIsEqualTo(40.dp).fetchSemanticsNode()
            val headerWidth = initialHeader.boundsInRoot.width
            assertEquals(collapsedBounds.width, headerWidth, 1f)
            bodyText.assertDoesNotExist()
            closedHeader.performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(64)
            compose.waitForIdle()
            val opening = host.fetchSemanticsNode().boundsInRoot.height
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            val expandedBounds = host.fetchSemanticsNode().boundsInRoot
            val expanded = expandedBounds.height
            assertTrue("expanded content must be taller than its placeholder", expanded > collapsed + 4f)
            assertTrue("Show must have a real intermediate height", opening > collapsed + 1f && opening < expanded - 1f)
            val expandedHeader = openHeader.assertIsDisplayed().assertHeightIsEqualTo(40.dp).fetchSemanticsNode()
            assertEquals(initialHeader.id, expandedHeader.id)
            assertEquals(headerWidth, expandedHeader.boundsInRoot.width, 1f)
            assertEquals(expandedBounds.width, expandedHeader.boundsInRoot.width, 1f)
            val body =
                compose
                    .onNode(hasTestTag(messageTag) and !hasAnyAncestor(hasTestTag(collapseTag)), useUnmergedTree = true)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
            assertTrue("The message body must sit below the header", expandedHeader.boundsInRoot.bottom <= body.boundsInRoot.top)
            bodyText.assertIsDisplayed()
            openHeader.performClick()
            compose.runOnIdle { Snapshot.sendApplyNotifications() }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            bodyText.assertDoesNotExist()
            compose.mainClock.advanceTimeBy(64)
            compose.waitForIdle()
            val closing = host.fetchSemanticsNode().boundsInRoot.height
            assertTrue("Restore must have a real intermediate height", closing > collapsed + 1f && closing < expanded - 1f)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            assertEquals(collapsed, host.fetchSemanticsNode().boundsInRoot.height, 1f)
            val restoredHeader = closedHeader.assertIsDisplayed().assertHeightIsEqualTo(40.dp).fetchSemanticsNode()
            assertEquals(initialHeader.id, restoredHeader.id)
            assertEquals(headerWidth, restoredHeader.boundsInRoot.width, 1f)
            bodyText.assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
            fixture.close()
        }
    }

    @Test fun mixed_timeline_normal_restore_show_all_and_exact_collapsed_exception_are_session_local() {
        val fixture = FoolTimelineFixture()
        try {
            compose.setContent { fixture.Content() }
            compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertDoesNotExist()
            compose.onNodeWithText("A body").assertIsDisplayed()
            compose.onNodeWithText("B body").assertDoesNotExist()
            compose.onNodeWithTag("chat_message_fool-c", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("a · Show normally").performClick()
            compose.onNodeWithText("a · Restore fool visibility").assertIsDisplayed().performClick()
            compose.onNodeWithText("a · Show normally").assertIsDisplayed()
            compose.onNodeWithTag("chat_message_fool-b", useUnmergedTree = true).performClick()
            compose.onNodeWithText("B body").assertIsDisplayed()
            compose.onNodeWithTag("chat_fool_collapse_fool-b").performClick()
            compose.onNodeWithText("B body").assertDoesNotExist()

            toggleAll()
            listOf("A body", "B body", "C body", "D body").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
            compose.onNodeWithTag("chat_fool_collapse_fool-b").performClick()
            compose.onNodeWithText("B body").assertDoesNotExist()
            compose.onNodeWithTag("chat_fool_collapse_fool-a").performClick()
            compose.onNodeWithText("a · Show normally").assertIsDisplayed()
            compose.onNodeWithText("A body").assertIsDisplayed()
            compose.onNodeWithText("C body").assertIsDisplayed()
            assertMutedAttention("a")
            assertMutedAttention("c")

            compose.runOnIdle { fixture.jumpTo("b") }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                fixture.settledJumps == 1
            }
            compose.onNodeWithText("B body").assertIsDisplayed()
            assertEquals(0, fixture.reresolves)
            toggleAll()
            compose.onNodeWithText("A body").assertIsDisplayed()
            compose.onNodeWithText("a · Show normally").assertIsDisplayed()
            compose.onNodeWithText("B body").assertDoesNotExist()
            compose.onNodeWithTag("chat_message_fool-c", useUnmergedTree = true).assertDoesNotExist()
            toggleAll()
            listOf("A body", "B body", "C body", "D body").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
            fixture.assertUnchanged()
        } finally {
            fixture.close()
        }
    }

    @Test
    fun show_fools_restores_mixed_defaults_after_content_remount() {
        val fixture = FoolTimelineFixture()
        try {
            compose.setContent { fixture.Content() }
            repeat(2) {
                compose.onNodeWithText("A body").assertIsDisplayed()
                compose.onNodeWithText("a · Show normally").assertIsDisplayed()
                compose.onNodeWithText("B body").assertDoesNotExist()
                compose.onNodeWithTag("chat_message_fool-b", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithTag("chat_message_fool-c", useUnmergedTree = true).assertDoesNotExist()
                toggleAll()
                listOf("A body", "B body", "C body", "D body").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
                compose.runOnIdle { fixture.contentAvailable.value = false }
                compose.onNodeWithTag("chat_overflow").assertDoesNotExist()
                compose.runOnIdle { fixture.contentAvailable.value = true }
                compose.onNodeWithTag("chat_overflow").assertIsDisplayed()
                toggleAll()
                compose.onNodeWithText("A body").assertIsDisplayed()
                compose.onNodeWithText("a · Show normally").assertIsDisplayed()
                compose.onNodeWithText("B body").assertDoesNotExist()
                compose.onNodeWithTag("chat_message_fool-b", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithTag("chat_message_fool-c", useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithTag("chat_message_fool-d", useUnmergedTree = true).assertDoesNotExist()
                fixture.assertUnchanged()
            }
        } finally {
            fixture.close()
        }
    }

    @Test fun hidden_absent_from_paging_waits_for_matching_generation_and_expands_only_exact_target() {
        val fixture = FoolTimelineFixture()
        try {
            compose.setContent { fixture.Content() }
            compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertDoesNotExist()
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                fixture.items?.itemCount == 2
            }
            compose.onNodeWithTag("chat_message_fool-c", useUnmergedTree = true).assertDoesNotExist()
            compose.runOnIdle {
                fixture.holdRevealPresentation.value = true
                fixture.jumpTo("c")
            }
            compose.waitForIdle()
            assertEquals(0, fixture.settledJumps)
            assertEquals(0, fixture.reresolves)
            assertEquals(2, fixture.items?.itemCount)
            compose.onNodeWithText("C body").assertDoesNotExist()
            compose.runOnIdle { fixture.holdRevealPresentation.value = false }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                fixture.settledJumps == 1 && fixture.items?.itemCount == 4
            }
            compose.onNodeWithText("C body").assertIsDisplayed()
            compose.onNodeWithText("D body").assertDoesNotExist()
            compose.onNodeWithTag("chat_message_fool-d", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("B body").assertDoesNotExist()
            assertMutedAttention("c")
            assertEquals(0, fixture.reresolves)
            fixture.assertUnchanged()
        } finally {
            fixture.close()
        }
    }

    @OptIn(androidx.paging.ExperimentalPagingApi::class)
    @Test
    fun pending_normal_entry_restarts_on_visibility_generation_while_first_load_is_held() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DataStoreSettingsRepository(context)
        val db = inMemoryDb(directCommit = true)
        val room =
            runBlocking {
                context.settingsDataStore.edit { it.clear() }
                repo.setFool("bot", true)
                repo.setFoolPreferences("bot", FoolPreferences(FoolsMode.HIDE))
                val networkId = db.networkDao().insert(network())
                val room = buffer(networkId, "#pending-entry").copy(joined = true)
                room.copy(id = db.bufferDao().insert(room))
            }
        val rows =
            listOf("alice", "bot").mapIndexed { index, nick ->
                MessageEntity(
                    id = index + 1L,
                    bufferId = room.id,
                    msgid = "pending-entry-$nick",
                    serverTime = (index + 1L) * 1_000,
                    timelineOrder = index + 1L,
                    sender = nick,
                    normalizedActor = nick,
                    kind = MessageKind.PRIVMSG,
                    text = "Pending entry $nick",
                    dedupKey = "pending-entry-$nick",
                )
            }
        runBlocking { db.messageDao().insertAll(rows) }
        val initialSettings = runBlocking { repo.settings.first() }
        val firstLoadStarted = CompletableDeferred<Unit>()
        val firstLoadRelease = CompletableDeferred<Unit>()
        val firstLoadRetired = CompletableDeferred<Unit>()
        val stored =
            MessageRepositoryImpl(
                db.bufferDao(),
                db.networkIdentityDao(),
                db,
                db.reactionDao(),
                ChatHistoryMediatorFactory { _, _, _ -> error("test controls paging loads") },
                db.historyGapDao(),
            )
        val messages =
            object : MessageRepository by stored {
                override fun messages(
                    bufferId: Long,
                    visibility: MessageVisibilitySpec,
                    initialKey: Int?,
                    viewport: StateFlow<ViewportRefreshAnchor?>,
                ): Flow<PagingData<MessageEntity>> =
                    Pager(PagingConfig(pageSize = 20, initialLoadSize = 20, enablePlaceholders = true), initialKey = initialKey) {
                        val source = db.messageDao().pagingSource(messagePagingQuery(bufferId, visibility))
                        object : PagingSource<Int, MessageEntity>() {
                            override fun getRefreshKey(state: PagingState<Int, MessageEntity>): Int? = source.getRefreshKey(state)

                            override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MessageEntity> {
                                if (!visibility.revealHiddenFools && params is LoadParams.Refresh) {
                                    firstLoadStarted.complete(Unit)
                                    try {
                                        firstLoadRelease.await()
                                    } finally {
                                        firstLoadRetired.complete(Unit)
                                    }
                                }
                                return source.load(params)
                            }
                        }
                    }.flow
            }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val store = ViewModelStore()
        lateinit var vm: ChatViewModel
        var items: LazyPagingItems<MessageEntity>? = null
        var settled = 0
        var unresolved = 0
        var repaired = 0
        compose.runOnIdle {
            vm = ChatViewModelTest.externalTranslationFixture(db, room, scope, settings = repo, messages = messages)
            store.put("pending-entry", vm)
        }
        try {
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                vm.messageGeneration.value != null
            }
            compose.setContent {
                val generation by vm.messageGeneration.collectAsState()
                val collected =
                    key(generation) {
                        checkNotNull(generation).pages.collectAsLazyPagingItems(Dispatchers.Main.immediate)
                    }
                val settings by vm.settings.collectAsState(initialSettings)
                val state by vm.state.collectAsState()
                val initialTarget by vm.initialTarget.collectAsState()
                val entryState by vm.entryState.collectAsState()
                val revealed by vm.hiddenFoolsRevealed.collectAsState()
                val expandAllFools by vm.expandAllFools.collectAsState()
                SideEffect { items = collected }
                MotdTheme(dynamicColor = false) {
                    ChatContent(
                        onOpenPalette = { _, _ -> },
                        state = state,
                        items = collected,
                        composerEnabled = false,
                        onBack = {},
                        onOpenChannelInfo = {},
                        onOpenSearch = {},
                        onOpenMedia = { _, _ -> },
                        nickNormalizer = { it.lowercase() },
                        onSubmit = { _, _ -> },
                        onTyping = {},
                        onSetReply = {},
                        onReact = { _, _ -> },
                        onRetry = {},
                        loadPreview = { _, _ -> null },
                        showImages = false,
                        showLinkPreviews = false,
                        fools = settings.fools,
                        foolsMode = settings.foolsMode,
                        foolPreferences = settings.foolPreferences,
                        hiddenFoolsRevealed = revealed,
                        presentedVisibilitySpec = generation?.spec,
                        expandAllFools = expandAllFools,
                        onExpandAllFoolsChange = vm::setExpandAllFools,
                        viewportReadEnabled = false,
                        initialTarget = initialTarget,
                        entryState = entryState,
                        onInitialPositionHandled = {
                            settled++
                            vm.onInitialPositionHandled()
                        },
                        onInitialPositionUnresolved = {
                            unresolved++
                            vm.onInitialPositionUnresolved()
                        },
                        onReresolveInitial = { repaired++ },
                    )
                }
            }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                firstLoadStarted.isCompleted && vm.initialTarget.value != null
            }
            val pendingTarget = checkNotNull(vm.initialTarget.value)
            assertNull(pendingTarget.requiredVisibilitySpec)
            assertEquals(rows.first().id, pendingTarget.expectedEventId)
            assertEquals(0, pendingTarget.index)
            assertEquals(EntryPositionState.Pending, vm.entryState.value)
            val retiredItems = items
            toggleAll()
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                settled == 1 && items !== retiredItems && items?.itemCount == 2
            }
            assertTrue(firstLoadRetired.isCompleted)
            assertFalse(firstLoadRelease.isCompleted)
            assertEquals(0, unresolved)
            assertEquals(0, repaired)
            assertNull(vm.initialTarget.value)
            assertEquals(EntryPositionState.Settled, vm.entryState.value)
            assertEquals(rows.first().id, items?.peek(1)?.id)
            compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertDoesNotExist()
            compose.onNodeWithText("Pending entry alice").assertIsDisplayed()
            compose.onNodeWithText("Pending entry bot").assertIsDisplayed()
            assertEquals(initialSettings, runBlocking { repo.settings.first() })
        } finally {
            compose.runOnIdle {
                store.clear()
                scope.cancel()
            }
            compose.waitForIdle()
            db.close()
        }
    }

    @OptIn(androidx.paging.ExperimentalPagingApi::class)
    @Test
    fun settled_reaction_window_follows_revealed_paging_generation_and_viewport() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DataStoreSettingsRepository(context)
        val db = inMemoryDb(directCommit = true)
        val room =
            runBlocking {
                context.settingsDataStore.edit { it.clear() }
                repo.setFool("bot", true)
                repo.setFoolPreferences("bot", FoolPreferences(FoolsMode.HIDE))
                val networkId = db.networkDao().insert(network())
                val room = buffer(networkId, "#reactions").copy(joined = true)
                room.copy(id = db.bufferDao().insert(room))
            }
        val rows =
            (1L..60L).map { id ->
                val nick = if (id == 1L) "bot" else "alice"
                MessageEntity(
                    id = id,
                    bufferId = room.id,
                    msgid = "reaction-$id",
                    serverTime = id * 1_000,
                    timelineOrder = id,
                    sender = nick,
                    normalizedActor = nick,
                    kind = MessageKind.PRIVMSG,
                    text = "Reaction body $id\nSecond line",
                    dedupKey = "reaction-$id",
                )
            }
        runBlocking {
            db.messageDao().insertAll(rows)
            db.reactionDao().upsert(
                ReactionEntity(
                    bufferId = room.id,
                    targetMsgid = "reaction-1",
                    actorKey = "nick:alice",
                    sender = "alice",
                    emoji = "\u2B50",
                    serverTime = 61_000,
                    targetEventId = 1,
                ),
            )
        }
        val initialSettings = runBlocking { repo.settings.first() }
        val stored =
            MessageRepositoryImpl(
                db.bufferDao(),
                db.networkIdentityDao(),
                db,
                db.reactionDao(),
                ChatHistoryMediatorFactory { _, _, _ -> error("local paging only") },
                db.historyGapDao(),
            )
        val messages =
            object : MessageRepository by stored {
                override fun messages(
                    bufferId: Long,
                    visibility: MessageVisibilitySpec,
                    initialKey: Int?,
                    viewport: StateFlow<ViewportRefreshAnchor?>,
                ): Flow<PagingData<MessageEntity>> =
                    Pager(PagingConfig(pageSize = 80, initialLoadSize = 80, enablePlaceholders = true)) {
                        db.messageDao().pagingSource(messagePagingQuery(bufferId, visibility))
                    }.flow
            }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val store = ViewModelStore()
        lateinit var vm: ChatViewModel
        var items: LazyPagingItems<MessageEntity>? = null
        var visibleMsgids = emptyList<String>()
        compose.runOnIdle {
            vm =
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    room,
                    scope,
                    savedStateHandle = SavedStateHandle(mapOf("bufferId" to room.id, "entry_position_settled" to true)),
                    settings = repo,
                    messages = messages,
                )
            store.put("reaction-generation", vm)
        }
        try {
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                vm.messageGeneration.value != null
            }
            compose.setContent {
                val generation by vm.messageGeneration.collectAsState()
                val collected = key(generation) { checkNotNull(generation).pages.collectAsLazyPagingItems(Dispatchers.Main.immediate) }
                val settings by vm.settings.collectAsState(initialSettings)
                val state by vm.state.collectAsState()
                val revealed by vm.hiddenFoolsRevealed.collectAsState()
                val expandAllFools by vm.expandAllFools.collectAsState()
                val entryState by vm.entryState.collectAsState()
                val chips by vm.reactionChips.collectAsState()
                SideEffect { items = collected }
                MotdTheme(dynamicColor = false) {
                    ChatContent(
                        onOpenPalette = { _, _ -> },
                        state = state,
                        items = collected,
                        composerEnabled = false,
                        onBack = {},
                        onOpenChannelInfo = {},
                        onOpenSearch = {},
                        onOpenMedia = { _, _ -> },
                        nickNormalizer = { it.lowercase() },
                        onSubmit = { _, _ -> },
                        onTyping = {},
                        onSetReply = {},
                        onReact = { _, _ -> },
                        onRetry = {},
                        loadPreview = { _, _ -> null },
                        showImages = false,
                        showLinkPreviews = false,
                        fools = settings.fools,
                        foolsMode = settings.foolsMode,
                        foolPreferences = settings.foolPreferences,
                        hiddenFoolsRevealed = revealed,
                        presentedVisibilitySpec = generation?.spec,
                        expandAllFools = expandAllFools,
                        onExpandAllFoolsChange = vm::setExpandAllFools,
                        viewportReadEnabled = false,
                        entryState = entryState,
                        reactionChips = { chips[it].orEmpty() },
                        onVisibleMsgidsChanged = {
                            visibleMsgids = it
                            vm.setVisibleMsgids(it)
                        },
                    )
                }
            }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                items?.itemCount == 59 && visibleMsgids.isNotEmpty()
            }
            compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertDoesNotExist()
            compose.onNodeWithTag("chat_message_reaction-1", useUnmergedTree = true).assertDoesNotExist()
            assertFalse("reaction-1" in visibleMsgids)
            toggleAll()
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                items?.itemCount == 60
            }
            compose.onNodeWithTag("chat_timeline").performScrollToIndex(59)
            val bar = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val more =
                compose
                    .onNodeWithTag("chat_overflow")
                    .assertIsDisplayed()
                    .assertTouchHeightIsEqualTo(48.dp)
                    .assertTouchWidthIsEqualTo(48.dp)
                    .getUnclippedBoundsInRoot()
            assertTrue(
                "The fool menu must stay in the header while reading revealed history",
                more.left >= bar.left && more.top >= bar.top && more.right <= bar.right && more.bottom <= bar.bottom,
            )
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                "reaction-1" in visibleMsgids && vm.reactionChips.value["reaction-1"]
                    ?.singleOrNull()
                    ?.count == 1
            }
            compose.onNodeWithText("Reaction body 1\nSecond line", useUnmergedTree = true).assertIsDisplayed()
            compose
                .onNode(hasText("\u2B50") and hasAnyAncestor(hasTestTag("chat_message_reaction-1")), useUnmergedTree = true)
                .assertIsDisplayed()
            compose.onNodeWithTag("chat_timeline").performScrollToIndex(0)
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                "reaction-1" !in visibleMsgids && "reaction-1" !in vm.reactionChips.value
            }
            compose.onNodeWithTag("chat_message_reaction-1", useUnmergedTree = true).assertDoesNotExist()
            assertEquals(initialSettings, runBlocking { repo.settings.first() })
        } finally {
            compose.runOnIdle {
                store.clear()
                scope.cancel()
            }
            compose.waitForIdle()
            db.close()
        }
    }

    private fun toggleAll() {
        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_toggle_fools_visibility").performScrollTo().performClick()
    }

    private fun assertMutedAttention(nick: String) {
        val semantics = compose.onNodeWithTag("chat_message_fool-$nick", useUnmergedTree = true).fetchSemanticsNode().config
        assertNull(semantics.getOrNull(SemanticsProperties.StateDescription))
    }
}

/** Real Room paging and persisted preferences; also used by the temporary rendered smoke. */
internal class FoolTimelineFixture(
    defaultMode: FoolsMode = FoolsMode.DIMMED,
    private val layout: LayoutDensity = LayoutDensity.COMFORTABLE,
    private val aText: String = "A body",
    private val nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    private val knownNicks: Set<String> = emptySet(),
) {
    val repo = DataStoreSettingsRepository(ApplicationProvider.getApplicationContext<Context>())
    private val db = inMemoryDb(directCommit = true)
    private val room =
        runBlocking {
            ApplicationProvider.getApplicationContext<Context>().settingsDataStore.edit { it.clear() }
            val networkId = db.networkDao().insert(network())
            val room = buffer(networkId, "#fools").copy(joined = true)
            room.copy(id = db.bufferDao().insert(room))
        }
    private val rows =
        listOf("a", "b", "c", "d").mapIndexed { index, nick ->
            MessageEntity(
                id = 4L - index,
                bufferId = room.id,
                msgid = "fool-$nick",
                serverTime = 1_700_000_000_000L + (4 - index) * 1_000,
                timelineOrder = 4L - index,
                sender = nick,
                normalizedActor = nick,
                kind = MessageKind.PRIVMSG,
                text = if (nick == "a") aText else "${nick.uppercase()} body",
                hasMention = true,
                dedupKey = "fool-$nick",
            )
        }
    val initialSettings: Settings =
        runBlocking {
            repo.setFoolsMode(defaultMode)
            repo.setPresenceMode(PresenceMode.ALL)
            for (nick in listOf("a", "b", "c", "d")) repo.setFool(nick, true)
            repo.setFoolPreferences("b", FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true))
            repo.setFoolPreferences("c", FoolPreferences(FoolsMode.HIDE, notifyMentions = true))
            repo.setFoolPreferences("d", FoolPreferences(FoolsMode.HIDE))
            db.messageDao().insertAll(rows)
            repo.settings.first()
        }
    val revealed = mutableStateOf(false)
    val expandAllFools = mutableStateOf(false)
    val holdRevealPresentation = mutableStateOf(false)
    val contentAvailable = mutableStateOf(true)
    private val target = mutableStateOf<ChatPositionTarget?>(null)
    var items: LazyPagingItems<MessageEntity>? = null
    var settledJumps = 0
    var reresolves = 0
    private var jumpToken = 0L

    fun jumpTo(nick: String) {
        val row = rows.single { it.sender == nick }
        var spec = MessageVisibilitySpec.from(runBlocking { repo.settings.first() }).copy(revealHiddenFools = revealed.value)
        if (MessageVisibilityPolicy(spec).foolPreferences(row)?.visibility == FoolsMode.HIDE) {
            revealed.value = true
            spec = spec.copy(revealHiddenFools = true)
        }
        val index = runBlocking { MessageVisibilityReader(db).countTimelineNewer(room.id, row.serverTime, row.id, spec) }
        target.value = ChatPositionTarget(index, expectedEventId = row.id, expectedMsgid = row.msgid, highlightEventId = row.id, requestToken = ++jumpToken, requiredVisibilitySpec = spec)
    }

    @Composable
    fun Content() {
        val settings by repo.settings.collectAsState(initialSettings)
        val desired = MessageVisibilitySpec.from(settings).copy(revealHiddenFools = revealed.value)
        val presented = if (holdRevealPresentation.value && revealed.value) desired.copy(revealHiddenFools = false) else desired
        val pages =
            remember(presented) {
                Pager(PagingConfig(pageSize = 20, initialLoadSize = 20, enablePlaceholders = true)) {
                    db.messageDao().pagingSource(messagePagingQuery(room.id, presented))
                }.flow
            }
        val collected = key(presented) { pages.collectAsLazyPagingItems(Dispatchers.Main.immediate) }
        SideEffect { items = collected }
        // Mirrors ChatScreen's missing-presenter early return without disposing the visit owner.
        if (!contentAvailable.value) return
        MotdTheme(dynamicColor = false, nickMentionStyle = nickMentionStyle) {
            ChatContent(
                onOpenPalette = { _, _ -> },
                state = ChatState(buffer = room, connState = IrcClientState.Ready("me", emptySet(), emptyMap()), conversationPresence = ConversationPresenceState(global = PresenceMode.ALL)),
                items = collected,
                composerEnabled = false,
                onBack = {},
                onOpenChannelInfo = {},
                onOpenSearch = {},
                onOpenMedia = { _, _ -> },
                nickNormalizer = { it.lowercase() },
                onSubmit = { _, _ -> },
                onTyping = {},
                onSetReply = {},
                onReact = { _, _ -> },
                onRetry = {},
                loadPreview = { _, _ -> null },
                showImages = false,
                showLinkPreviews = false,
                knownNicks = knownNicks,
                fools = settings.fools,
                foolsMode = settings.foolsMode,
                foolPreferences = settings.foolPreferences,
                hiddenFoolsRevealed = revealed.value,
                presentedVisibilitySpec = presented,
                conversationLayout = ConversationLayoutState(global = layout),
                expandAllFools = expandAllFools.value,
                onExpandAllFoolsChange = {
                    expandAllFools.value = it
                    revealed.value = it
                },
                viewportReadEnabled = false,
                entryState = EntryPositionState.Settled,
                jumpTarget = target.value,
                onJumpHandled = {
                    settledJumps++
                    target.value = null
                },
                onReresolveJump = { reresolves++ },
            )
        }
    }

    fun assertUnchanged() = assertEquals(initialSettings, runBlocking { repo.settings.first() })

    fun close() {
        db.close()
    }
}
