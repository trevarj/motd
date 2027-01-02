package io.github.trevarj.motd

import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.InviteState
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.data.prefs.UiCornerStyle
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.ui.chatlist.ArchiveAccessibilityAnnouncement
import io.github.trevarj.motd.ui.chatlist.ArchiveFolderPull
import io.github.trevarj.motd.ui.chatlist.ChatListContent
import io.github.trevarj.motd.ui.chatlist.ChatListInvitation
import io.github.trevarj.motd.ui.chatlist.ChatListRowItem
import io.github.trevarj.motd.ui.chatlist.ChatListState
import io.github.trevarj.motd.ui.chatlist.SojuChannelAction
import io.github.trevarj.motd.ui.chatlist.chatListRowContainer
import io.github.trevarj.motd.ui.chatlist.chatListRowVisualState
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.TimestampConfig
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.readingInk
import io.github.trevarj.motd.ui.theme.spacingFor
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class ChatListSelectionUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private fun showAnchoredChats(
        calls: MutableList<Pair<String, List<Long>>>,
        anchorCalls: MutableList<Pair<List<Long>, Boolean>> = mutableListOf(),
        firstAnchor: () -> ChatListRow = { row() },
    ) {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state =
                        ChatListState(
                            rows =
                                listOf(
                                    row().copy(bufferId = 2, displayName = "#channel", type = BufferType.CHANNEL, anchorOrder = 1),
                                    firstAnchor().copy(anchorOrder = 0, pinned = true),
                                    row().copy(bufferId = 3, displayName = "recent"),
                                ),
                            chatListSwipeAction = ChatListSwipeAction.MARK_READ,
                            loading = false,
                        ),
                    onOpenBuffer = { calls += "open" to listOf(it) },
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { ids, _ -> calls += "pin" to ids.toList() },
                    onSetAnchored = { ids, anchored -> anchorCalls += ids.toList() to anchored },
                    onReorderAnchored = { calls += "reorder" to it },
                    onSetMuted = { _, _ -> },
                    onMarkSelectedRead = { calls += "read" to it.toList() },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }
    }

    @Test fun avatarHoldPreviewsButShortTapAndBodyHoldRetainTheirOwnActions() {
        val actions = mutableListOf<String>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListRowItem(
                    row = row(),
                    showNetworkChip = false,
                    onClick = { actions += "open" },
                    onLongClick = { actions += "select" },
                    onPreview = { actions += "preview $it" },
                )
            }
        }
        val avatar = compose.onNodeWithTag("chatlist_preview_avatar_1")
        avatar.performTouchInput { longClick() }
        avatar.performTouchInput { click() }
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(listOf("preview 1", "open", "select"), actions) }
    }

    @Test fun onlySingleSelectionOffersChatPreview() {
        showAnchoredChats(mutableListOf())
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_preview").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_selection_pin").performClick()
        compose.onNodeWithTag("chatlist_row_2").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_row_3").performClick()
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_preview").assertDoesNotExist()
    }

    @Test fun anchored_tier_accessible_move_reorders_only_visible_anchors() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        showAnchoredChats(calls)
        compose.onNodeWithTag("chatlist_anchored_header").assertIsDisplayed()
        val first = compose.onNodeWithTag("chatlist_anchored_1").getUnclippedBoundsInRoot()
        val second = compose.onNodeWithTag("chatlist_anchored_2").getUnclippedBoundsInRoot()
        assertTrue(first.top < second.top)
        val label = RuntimeEnvironment.getApplication().getString(R.string.move_anchor_down)
        val action =
            compose
                .onNodeWithTag("chatlist_anchor_handle_1")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single { it.label == label }
        compose.runOnIdle { assertTrue(action.action()) }
        compose.runOnIdle { assertEquals(listOf("reorder" to listOf(2L, 1L)), calls) }
        assertTrue(
            compose.onNodeWithTag("chatlist_anchored_2").getUnclippedBoundsInRoot().top <
                compose.onNodeWithTag("chatlist_anchored_1").getUnclippedBoundsInRoot().top,
        )
    }

    @Test fun anchor_handle_drag_commits_once_without_opening_selecting_or_swiping_chat() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        showAnchoredChats(calls)
        val rowHeight =
            compose
                .onNodeWithTag("chatlist_anchored_1")
                .fetchSemanticsNode()
                .boundsInRoot.height
        compose.onNodeWithTag("chatlist_anchor_handle_1").performTouchInput {
            swipe(center, center + Offset(0f, rowHeight * 1.4f), durationMillis = 600)
        }
        compose.runOnIdle { assertEquals(listOf("reorder" to listOf(2L, 1L)), calls) }
        compose.onNodeWithTag("chatlist_selection_top_app_bar").assertDoesNotExist()
    }

    @Test fun anchor_handle_drag_keeps_pending_order_when_chat_activity_updates() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        val firstAnchor = mutableStateOf(row())
        showAnchoredChats(calls, firstAnchor = { firstAnchor.value })
        val first = compose.onNodeWithTag("chatlist_anchored_1")
        val second = compose.onNodeWithTag("chatlist_anchored_2")
        val rowHeight = first.fetchSemanticsNode().boundsInRoot.height

        compose.onNodeWithTag("chatlist_anchor_handle_1").performTouchInput {
            down(center)
            moveBy(Offset(0f, rowHeight * 1.4f))
        }
        assertTrue(second.getUnclippedBoundsInRoot().top < first.getUnclippedBoundsInRoot().top)

        compose.runOnIdle {
            assertTrue(calls.isEmpty())
            firstAnchor.value = firstAnchor.value.copy(lastMessageText = "New activity", unreadCount = 3)
        }
        compose.onNodeWithText("New activity", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_unread_badge", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(second.getUnclippedBoundsInRoot().top < first.getUnclippedBoundsInRoot().top)

        compose.onNodeWithTag("chatlist_rows").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("reorder" to listOf(2L, 1L)), calls) }
    }

    @Test fun anchor_selection_action_adds_unanchored_chat_without_pinning_it() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        val anchorCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        showAnchoredChats(calls, anchorCalls)
        compose.onNodeWithTag("chatlist_row_3").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_anchor").performClick()
        compose.runOnIdle {
            assertEquals(listOf(listOf(3L) to true), anchorCalls)
            assertTrue(calls.isEmpty())
        }
    }

    @Test fun unanchor_selection_action_does_not_change_existing_pin() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        val anchorCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        showAnchoredChats(calls, anchorCalls)
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_anchor").performClick()
        compose.runOnIdle {
            assertEquals(listOf(listOf(1L) to false), anchorCalls)
            assertTrue(calls.isEmpty())
        }
        compose.onNodeWithTag("chatlist_row_pin", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun selected_row_exposes_selected_semantics_on_the_full_row() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListRowItem(row(), false, {}, {}, selected = true)
            }
        }

        compose
            .onNodeWithTag("chatlist_row_1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
    }

    @Test fun rtlChatListKeepsChannelPrefixInTheNamesOwnDirection() {
        val name = mutableStateOf("#libera")
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ChatListRowItem(row().copy(displayName = name.value, type = BufferType.CHANNEL), false, {}, {})
                }
            }
        }

        fun prefixAndFirstLetter(label: String): Pair<Float, Float> {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            return layout.getBoundingBox(0).center.x to layout.getBoundingBox(1).center.x
        }

        val (latinPrefix, latinLetter) = prefixAndFirstLetter("#libera")
        assertTrue(latinPrefix < latinLetter)
        compose.runOnIdle { name.value = "#العربية" }
        val (arabicPrefix, arabicLetter) = prefixAndFirstLetter("#العربية")
        assertTrue(arabicPrefix > arabicLetter)
    }

    @Test fun authored_title_ink_is_preserved_until_readability_adjustment_is_enabled() {
        val adjust = mutableStateOf(false)
        val authoredInk = Color(0xFF252525)
        val fill = Color(0xFF202020)
        compose.setContent {
            MotdTheme(dynamicColor = false, useThemeTextColors = true, adjustPaletteReadability = adjust.value) {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onBackground = authoredInk, surface = fill)) {
                    Surface(color = fill) {
                        ChatListRowItem(row().copy(displayName = "Authored title", unreadCount = 0), false, {}, {})
                    }
                }
            }
        }
        for (enabled in listOf(false, true, false)) {
            compose.runOnIdle { adjust.value = enabled }
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("Authored title", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val ink =
                layouts
                    .single()
                    .layoutInput.style.color
            assertEquals(if (enabled) ensureContrast(authoredInk, listOf(fill), MESSAGE_TEXT_CONTRAST) else authoredInk, ink)
            assertTrue(if (enabled) contrastRatio(ink, fill) >= MESSAGE_TEXT_CONTRAST else contrastRatio(ink, fill) < MESSAGE_TEXT_CONTRAST)
        }
    }

    @Test fun read_previews_are_subdued_and_readable_without_changing_title_timestamp_sender_or_unread_weight() {
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val paletteText = mutableStateOf(false)
        val state = mutableStateOf(Triple(false, false, 0))
        val muted = mutableStateOf(false)
        val voice = mutableStateOf(false)
        var fill = Color.Unspecified
        var titleInk = Color.Unspecified
        var timestampInk = Color.Unspecified
        var senderInk = Color.Unspecified
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                themePreset = preset.value,
                useThemeTextColors = paletteText.value,
                adjustPaletteReadability = true,
                timestampConfig = TimestampConfig(format = TimeFormat.CUSTOM, customPattern = "'Preview time'"),
            ) {
                val scheme = MaterialTheme.colorScheme
                val (selected, active, unread) = state.value
                fill = chatListRowContainer(chatListRowVisualState(selected, active, !muted.value && unread > 0), scheme).compositeOver(scheme.surface)
                titleInk = ensureContrast(readingInk(scheme), listOf(fill), MESSAGE_TEXT_CONTRAST)
                timestampInk = scheme.onSurfaceVariant
                senderInk = LocalNickColors.current.nick("alice", scheme.onSurfaceVariant)
                Surface(color = scheme.surface) {
                    ChatListRowItem(
                        row().copy(
                            type = BufferType.CHANNEL,
                            displayName = "#reading",
                            unreadCount = unread,
                            muted = muted.value,
                            lastMessageText = if (voice.value) "[voice 0:14 audio/ogg] https://files.example/voice.ogg" else "Reading preview",
                        ),
                        false,
                        {},
                        {},
                        isFriend = true,
                        selected = selected,
                        active = active,
                    )
                }
            }
        }

        fun layoutOf(text: String): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        val voiceLabel = RuntimeEnvironment.getApplication().getString(R.string.chatlist_voice_message) + " · 0:14"
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            for (usePalette in listOf(false, true)) {
                for ((selected, active) in listOf(false to false, false to true, true to false)) {
                    for (audio in listOf(false, true)) {
                        var readInk = Color.Unspecified
                        var readContrast = 0.0
                        var readRenderedContrast = 0.0
                        // Clear unread on the same row, then verify a muted count also stays subdued.
                        for ((step, activity) in listOf(false to 0, false to 1, false to 0, true to 1).withIndex()) {
                            val (isMuted, unread) = activity
                            compose.runOnIdle {
                                preset.value = theme
                                paletteText.value = usePalette
                                state.value = Triple(selected, active, unread)
                                muted.value = isMuted
                                voice.value = audio
                            }
                            val isUnread = !isMuted && unread > 0
                            val previewText = if (audio) voiceLabel else "Reading preview"
                            val title = layoutOf("#reading").layoutInput.style
                            val preview = layoutOf(previewText).layoutInput.style
                            val label = "$theme palette=$usePalette selected=$selected active=$active voice=$audio muted=$isMuted unread=$unread"
                            val rowPixels = compose.onNodeWithTag("chatlist_row_1").captureToImage().asAndroidBitmap()
                            val paintedFill = Color(rowPixels.getPixel(rowPixels.width / 2, rowPixels.height - 2))
                            assertEquals("$label painted row", fill.toArgb(), paintedFill.toArgb())
                            val previewContrast = contrastRatio(preview.color, fill)
                            val previewPixels = compose.onNodeWithText(previewText, useUnmergedTree = true).captureToImage().asAndroidBitmap()
                            val pixels = IntArray(previewPixels.width * previewPixels.height)
                            previewPixels.getPixels(pixels, 0, previewPixels.width, 0, 0, previewPixels.width, previewPixels.height)
                            val renderedContrast = pixels.maxOf { contrastRatio(Color(it), paintedFill) }
                            assertTrue("$label readable preview: $previewContrast", previewContrast >= 4.5)
                            // Native glyph pixels quantize the Compose colors to 8-bit channels.
                            assertEquals("$label native glyph ink", previewContrast, renderedContrast, 0.1)
                            assertEquals("$label title remains reading ink", titleInk, title.color)
                            assertEquals("$label title unread weight", if (isUnread) FontWeight.Bold else FontWeight.Medium, title.fontWeight)
                            assertEquals("$label preview unread weight", if (isUnread) FontWeight.Medium else FontWeight.Normal, preview.fontWeight)
                            assertEquals("$label timestamp", timestampInk, layoutOf("Preview time").layoutInput.style.color)
                            assertEquals("$label sender", senderInk, layoutOf("alice").layoutInput.style.color)
                            if (step == 0) {
                                readInk = preview.color
                                readContrast = previewContrast
                                readRenderedContrast = renderedContrast
                                assertTrue("$label preview is dimmer than title", previewContrast < contrastRatio(title.color, paintedFill))
                            } else if (isUnread) {
                                assertEquals("$label unread stays bright", title.color, preview.color)
                                assertTrue("$label unread contrast is stronger", previewContrast > readContrast)
                                assertTrue("$label native unread ink is stronger", renderedContrast > readRenderedContrast)
                            } else {
                                assertEquals("$label clearing unread or muting restores subdued ink", readInk, preview.color)
                                assertEquals("$label subdued native ink", readRenderedContrast, renderedContrast, 0.1)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w280dp-h600dp-260dpi", fontScale = 2f)
    fun longMetadataLeavesRoomForReadableTitleAndPreview() {
        val title = "#build-room-updates"
        val preview = "Build logs are ready for review"
        val timestamp = "Wednesday evening after the final nightly build"
        val prioritized = mutableStateOf(false)
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                timestampConfig = TimestampConfig(format = TimeFormat.CUSTOM, customPattern = "'$timestamp'"),
            ) {
                ChatListRowItem(
                    row =
                        row().copy(
                            type = BufferType.CHANNEL,
                            displayName = title,
                            networkName = "Long community network name",
                            lastMessageSender = "very-long-build-bot-nickname",
                            lastMessageText = preview,
                            pinned = prioritized.value,
                            anchorOrder = 0.takeIf { prioritized.value },
                            unreadCount = 12,
                            mentionCount = 4,
                        ),
                    showNetworkChip = true,
                    onClick = {},
                    onLongClick = {},
                )
            }
        }

        fun layoutOf(text: String): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNodeWithText(text, useUnmergedTree = true)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }

        val ordinaryTimeWidth = layoutOf(timestamp).size.width
        val ordinaryPreviewWidth = layoutOf(preview).size.width
        compose.runOnIdle { prioritized.value = true }
        val prioritizedTime = layoutOf(timestamp)
        assertEquals(ordinaryTimeWidth, prioritizedTime.size.width)
        val titleLayout = layoutOf(title)
        val previewLayout = layoutOf(preview)
        assertEquals(ordinaryPreviewWidth, previewLayout.size.width)
        assertEquals("Long names can wrap at large text sizes", 2, titleLayout.lineCount)
        assertTrue("The reader can identify the conversation (${titleLayout.size})", titleLayout.getLineEnd(1, visibleEnd = true) >= "#build".length)
        assertTrue("The reader can see the first word of the preview (${previewLayout.size})", previewLayout.getLineEnd(0, visibleEnd = true) >= "Build".length)
        assertTrue("The full custom time stays accessible but cannot crowd out the chat", prioritizedTime.isLineEllipsized(0))

        fun badgeBounds(tag: String) =
            compose
                .onNodeWithTag(tag, useUnmergedTree = true)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot

        val anchor = badgeBounds("chatlist_row_anchor")
        val pin = badgeBounds("chatlist_row_pin")
        val time = compose.onNodeWithText(timestamp, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val mentions = badgeBounds("chatlist_row_mention_badge")
        compose.onNodeWithTag("chatlist_row_unread_badge", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("Anchor $anchor and pin $pin precede time $time", anchor.center.x < pin.center.x && pin.center.x < time.center.x)
        assertTrue("Mention badge $mentions is on the line below pin $pin", pin.center.y < mentions.center.y)
    }

    @Test fun priorityMarkersMirrorInRtlAndRemainVisibleWithoutATimestamp() {
        val previewTime = mutableStateOf<Long?>(1L)
        val timestamp = "09:42"
        compose.setContent {
            MotdTheme(
                dynamicColor = false,
                timestampConfig = TimestampConfig(format = TimeFormat.CUSTOM, customPattern = "'$timestamp'"),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ChatListRowItem(
                        row = row().copy(pinned = true, anchorOrder = 0, previewTime = previewTime.value),
                        showNetworkChip = false,
                        onClick = {},
                        onLongClick = {},
                    )
                }
            }
        }

        val anchor = compose.onNodeWithTag("chatlist_row_anchor", useUnmergedTree = true)
        val pin = compose.onNodeWithTag("chatlist_row_pin", useUnmergedTree = true)
        val time = compose.onNodeWithText(timestamp, useUnmergedTree = true)
        assertTrue(time.getUnclippedBoundsInRoot().right < pin.getUnclippedBoundsInRoot().left)
        assertTrue(pin.getUnclippedBoundsInRoot().right < anchor.getUnclippedBoundsInRoot().left)

        compose.runOnIdle { previewTime.value = null }
        time.assertDoesNotExist()
        anchor.assertIsDisplayed()
        pin.assertIsDisplayed()
    }

    @Test fun typing_replaces_only_its_chat_preview_until_cleared_or_ineligible() {
        val first = row()
        val second = row().copy(bufferId = 2, displayName = "bob", lastMessageSender = "bob", lastMessageText = "see you later")
        val nicks = MutableStateFlow<List<String>>(emptyList())
        val state =
            mutableStateOf(
                ChatListState(
                    rows = listOf(first, second),
                    connection = mapOf(first.networkId to IrcClientState.Ready("me", emptySet(), emptyMap())),
                    loading = false,
                ),
            )
        val typingLabel = RuntimeEnvironment.getApplication().getString(R.string.chat_typing_one, "alice")
        val firstPreview = compose.onNodeWithText("hello", useUnmergedTree = true)
        val secondPreview = compose.onNodeWithText("see you later", useUnmergedTree = true)
        val typingText = compose.onNodeWithText(typingLabel, useUnmergedTree = true)
        val dots = compose.onNodeWithTag("chat_typing_dots", useUnmergedTree = true)

        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = state.value,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                    typingNicks = { if (it == first.bufferId) nicks else null },
                )
            }
        }

        fun assertMessagePreviews() {
            firstPreview.assertIsDisplayed()
            secondPreview.assertIsDisplayed()
            typingText.assertDoesNotExist()
            dots.assertDoesNotExist()
        }

        assertMessagePreviews()
        compose.runOnIdle { nicks.value = listOf("alice") }
        typingText.assertIsDisplayed()
        compose
            .onNode(hasTestTag("chat_typing_dots") and hasAnyAncestor(hasTestTag("chatlist_row_1")), useUnmergedTree = true)
            .assertIsDisplayed()
        firstPreview.assertDoesNotExist()
        secondPreview.assertIsDisplayed()

        compose.runOnIdle { nicks.value = emptyList() }
        assertMessagePreviews()

        compose.runOnIdle {
            state.value = state.value.copy(showTypingIndicators = false)
            nicks.value = listOf("alice")
        }
        assertMessagePreviews()

        compose.runOnIdle { state.value = state.value.copy(showTypingIndicators = true) }
        typingText.assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(connection = mapOf(first.networkId to IrcClientState.Connecting)) }
        assertMessagePreviews()
    }

    @Test fun invitation_folder_hides_after_all_are_handled_until_another_arrives() {
        val first = invitation(11, "#one")
        val second = invitation(12, "#two")
        val state =
            mutableStateOf(
                ChatListState(
                    rows = listOf(row()),
                    invitations = listOf(first, second),
                    networks = listOf(network()),
                    loading = false,
                ),
            )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = state.value,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                    onAcceptInvitation = { id ->
                        state.value =
                            state.value.copy(
                                invitations =
                                    state.value.invitations.map {
                                        if (it.messageId == id) it.copy(state = InviteState.JOINED) else it
                                    },
                            )
                    },
                    onIgnoreInvitation = { id ->
                        state.value =
                            state.value.copy(
                                invitations =
                                    state.value.invitations.map {
                                        if (it.messageId == id) it.copy(state = InviteState.DISMISSED) else it
                                    },
                            )
                    },
                )
            }
        }

        compose.onNodeWithTag("chatlist_invitations_folder").assertIsDisplayed().performClick()
        compose.onNodeWithText("Invitations").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_invitation_join_11").performClick()
        compose.onNodeWithTag("chatlist_invitation_ignore_12").performClick()

        compose
            .onNodeWithTag("chatlist_invitation_11")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Joined"))
        compose
            .onNodeWithTag("chatlist_invitation_12")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Ignored"))
        assertEquals(0, compose.onAllNodesWithTag("chatlist_invitation_join_11").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("chatlist_invitation_ignore_12").fetchSemanticsNodes().size)

        compose.onNodeWithTag("chatlist_selection_close").performClick()
        assertEquals(0, compose.onAllNodesWithTag("chatlist_invitations_folder").fetchSemanticsNodes().size)

        compose.runOnIdle {
            state.value =
                state.value.copy(
                    invitations = state.value.invitations + invitation(13, "#three"),
                )
        }
        compose.onNodeWithTag("chatlist_invitations_folder").assertIsDisplayed()
    }

    @Test fun collapsing_fools_clears_their_selection_and_contextual_actions() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row().copy(displayName = "fool")), fools = setOf("fool"), loading = false),
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithText("FOOLS (1)").performClick()
        assertEquals(1, compose.onAllNodesWithTag("chatlist_row_surface_1").fetchSemanticsNodes().size)
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        assertEquals(1, compose.onAllNodesWithTag("chatlist_selection_top_app_bar").fetchSemanticsNodes().size)

        compose.onNodeWithText("FOOLS (1)").performClick()
        assertEquals(0, compose.onAllNodesWithTag("chatlist_row_1").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("chatlist_selection_top_app_bar").fetchSemanticsNodes().size)
    }

    @Test fun archive_pull_reveals_while_held_after_early_release_and_cancel_settle_back() {
        assertTouchPullOpensArchive(changeGeometryDuringPull = false)
    }

    @Test fun archive_pull_hold_survives_layout_density_remeasurement() {
        assertTouchPullOpensArchive(changeGeometryDuringPull = true)
    }

    @Test fun archive_pull_completed_reveal_survives_native_cancel_and_queued_drag() {
        assertTouchPullOpensArchive(changeGeometryDuringPull = false, finishWithCancel = true)
    }

    private fun advanceArchivePullClock(millis: Long) {
        compose.runOnUiThread { ShadowSystemClock.advanceBy(Duration.ofMillis(millis)) }
        compose.mainClock.advanceTimeBy(millis, ignoreFrameDuration = true)
        compose.waitForIdle()
    }

    private fun assertTouchPullOpensArchive(
        changeGeometryDuringPull: Boolean,
        finishWithCancel: Boolean = false,
    ) {
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val state =
            ChatListState(
                rows = (1L..20L).map { row().copy(bufferId = it) },
                archivedRows = listOf(row().copy(bufferId = 99, displayName = "archived", archived = true)),
                loading = false,
            )
        compose.setContent {
            MotdTheme(dynamicColor = false, layoutDensity = density.value) {
                ChatListContent(
                    state = state,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        val rowBounds = compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot()
        val initialHeight = rowBounds.bottom - rowBounds.top
        compose.mainClock.autoAdvance = false

        fun assertArmed() {
            // The pull card deliberately clears its test tag from accessibility semantics.
            compose
                .onNode(
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Keep holding…"),
                    useUnmergedTree = true,
                ).assertIsDisplayed()
            compose.onNodeWithTag("chatlist_archived_folder").assertDoesNotExist()
        }

        if (!changeGeometryDuringPull && !finishWithCancel) {
            compose.onNodeWithTag("chatlist_rows").performTouchInput {
                down(center)
                moveBy(Offset(0f, initialHeight.toPx() / 4f))
                moveBy(Offset(0f, initialHeight.toPx() / 4f))
            }
            advanceArchivePullClock(32)
            assertTrue(compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot().top > rowBounds.top)
            compose.onNodeWithTag("chatlist_rows").performTouchInput { up() }
            advanceArchivePullClock(ArchiveFolderPull.HoldMillis + 200)
            compose.onNodeWithTag("chatlist_archived_folder").assertDoesNotExist()
            assertEquals(rowBounds, compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot())

            for (cancelled in listOf(false, true)) {
                compose.onNodeWithTag("chatlist_rows").performTouchInput {
                    down(center)
                    moveBy(Offset(0f, initialHeight.toPx()))
                    moveBy(Offset(0f, initialHeight.toPx()))
                }
                advanceArchivePullClock(32)
                assertArmed()
                advanceArchivePullClock(ArchiveFolderPull.HoldMillis / 2)
                assertArmed()
                compose.onNodeWithTag("chatlist_rows").performTouchInput {
                    if (cancelled) cancel() else up()
                }
                advanceArchivePullClock(ArchiveFolderPull.HoldMillis + 200)
                compose.onNodeWithTag("chatlist_archived_folder").assertDoesNotExist()
                assertEquals(rowBounds, compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot())
            }
        }

        compose.onNodeWithTag("chatlist_rows").performTouchInput {
            down(center)
            moveBy(Offset(0f, initialHeight.toPx()))
            moveBy(Offset(0f, initialHeight.toPx()))
        }
        advanceArchivePullClock(32)
        assertArmed()
        advanceArchivePullClock(ArchiveFolderPull.HoldMillis / 2)
        assertArmed()
        if (changeGeometryDuringPull) {
            compose.runOnUiThread {
                density.value = LayoutDensity.COMFORTABLE
                // A paused Compose clock does not pump global snapshot apply notifications.
                Snapshot.sendApplyNotifications()
            }
            // Compose, then measure; each frame also drains Android layout via waitForIdle.
            advanceArchivePullClock(16)
            advanceArchivePullClock(16)
            val changedBounds = compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot()
            assertTrue(changedBounds.bottom - changedBounds.top > initialHeight)
            assertArmed()
        }
        // More than 1200ms from arming, but less than a restarted hold after remeasurement.
        advanceArchivePullClock(ArchiveFolderPull.HoldMillis / 2 - 80)
        assertArmed()
        val first = compose.onNodeWithTag("chatlist_row_1")
        val held = first.getUnclippedBoundsInRoot()
        val folder = compose.onNodeWithTag("chatlist_archived_folder")
        val folders = compose.onAllNodesWithTag("chatlist_archived_folder")
        repeat(6) {
            if (folders.fetchSemanticsNodes().isEmpty()) advanceArchivePullClock(16)
        }
        val latch = folder.assertIsDisplayed().getUnclippedBoundsInRoot()
        val latchRow = first.getUnclippedBoundsInRoot()
        val icon = compose.onNodeWithTag("chatlist_archived_icon_host", useUnmergedTree = true)
        val glyph = compose.onNodeWithTag("chatlist_archived_glyph", useUnmergedTree = true)
        val iconSize = icon.getUnclippedBoundsInRoot().let { it.right - it.left }

        fun paintedDiameter(): Int {
            val card = folder.getUnclippedBoundsInRoot()
            val host = icon.getUnclippedBoundsInRoot()
            val mark = glyph.getUnclippedBoundsInRoot()
            assertEquals(iconSize, host.right - host.left)
            assertEquals(24.dp, mark.right - mark.left)
            with(compose.density) {
                assertEquals((host.top + host.bottom).roundToPx(), (mark.top + mark.bottom).roundToPx())
                assertEquals((card.top + card.bottom).roundToPx(), (host.top + host.bottom).roundToPx())
                assertEquals(4.dp.roundToPx(), (first.getUnclippedBoundsInRoot().top - card.bottom).roundToPx())
            }
            val image = folder.captureToImage().asAndroidBitmap()
            val y = image.height / 2
            val background = Color(image.getPixel(0, y)).green
            val end = with(compose.density) { (iconSize + 24.dp).roundToPx() }
            return (0 until end).count { x -> abs(Color(image.getPixel(x, y)).green - background) > .06f }
        }

        val compressed = paintedDiameter()
        assertTrue("The folder must commit before its overtravel settles", latchRow.top <= held.top && latch.top > rowBounds.top)
        with(compose.density) {
            assertEquals(4.dp.roundToPx(), (latchRow.top - latch.bottom).roundToPx())
        }
        compose.onNodeWithTag("chatlist_rows").performTouchInput {
            // Batch a final upward drag with termination: it cannot hide or scroll the completed pull.
            moveBy(Offset(0f, -initialHeight.toPx() * 2))
            if (finishWithCancel) cancel() else up()
        }
        advanceArchivePullClock(64)
        val seating = first.getUnclippedBoundsInRoot()
        advanceArchivePullClock(32)
        val crest = paintedDiameter()
        advanceArchivePullClock(204)
        val resting = paintedDiameter()
        assertTrue("The fixed archive badge must pop once: $compressed → $crest → $resting", compressed < resting && crest >= resting + 3)
        val revealed = folder.assertIsDisplayed().getUnclippedBoundsInRoot()
        val shiftedRow = first.getUnclippedBoundsInRoot()
        assertTrue("Queued motion must not snap or cancel the settle", seating.top < latchRow.top && seating.top > shiftedRow.top)
        with(compose.density) {
            assertEquals(rowBounds.top.roundToPx(), revealed.top.roundToPx())
            assertEquals(4.dp.roundToPx(), (shiftedRow.top - revealed.bottom).roundToPx())
        }
        advanceArchivePullClock(300)
        assertEquals(revealed, compose.onNodeWithTag("chatlist_archived_folder").assertIsDisplayed().getUnclippedBoundsInRoot())
        assertEquals(shiftedRow, compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot())
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("chatlist_archived_folder").performTouchInput { click() }
        compose.onNodeWithText("Archived Chats").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_99").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_1").assertDoesNotExist()
    }

    @Test fun chatCardCornerPresetsClipRowsAndRevealedArchiveAndRestoreDefault() {
        val density = mutableStateOf(LayoutDensity.COMFORTABLE)
        val corners = mutableStateOf(UiCornerStyle.DEFAULT)
        val opened = mutableListOf<Long>()
        val markedRead = mutableListOf<Long>()
        lateinit var colors: ColorScheme
        var pixelsPerDp = 1f
        compose.setContent {
            pixelsPerDp = LocalDensity.current.density
            MotdTheme(dynamicColor = false, layoutDensity = density.value, chatCardCornerStyle = corners.value) {
                colors = MaterialTheme.colorScheme
                // Keep real touch gestures, but isolate the card mask from native ripple animation.
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    ChatListContent(
                        state =
                            ChatListState(
                                rows = listOf(row()),
                                archivedRows = listOf(row().copy(bufferId = 99, displayName = "archived", archived = true)),
                                chatListSwipeAction = ChatListSwipeAction.MARK_READ,
                                loading = false,
                            ),
                        selectedBufferId = 1,
                        onOpenBuffer = { opened += it },
                        onOpenSettings = {},
                        onOpenSearch = {},
                        onSetPinned = { _, _ -> },
                        onSetMuted = { _, _ -> },
                        onMarkSelectedRead = { markedRead += it },
                        onJoinChannel = { _, _, _ -> },
                        onMessageUser = { _, _ -> },
                    )
                }
            }
        }
        val reveal =
            compose
                .onNodeWithTag("chatlist_archive_pull_target")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single { it.label == "Reveal archived chats" }
        compose.runOnIdle { assertTrue(reveal.action()) }

        for (mode in LayoutDensity.entries) {
            compose.runOnIdle {
                density.value = mode
                corners.value = UiCornerStyle.DEFAULT
            }
            val row = compose.onNodeWithTag("chatlist_row_1")
            val archive = compose.onNodeWithTag("chatlist_archived_folder").assertIsDisplayed()
            val rowBounds = row.getUnclippedBoundsInRoot()
            val archiveBounds = archive.getUnclippedBoundsInRoot()
            val viewport = compose.onNodeWithTag("chatlist_archive_pull_target").getUnclippedBoundsInRoot()
            val rowBaseline = row.captureToImage().asAndroidBitmap()
            val archiveBaseline = archive.captureToImage().asAndroidBitmap()
            assertEquals("$mode left gutter", viewport.left + 8.dp, rowBounds.left)
            assertEquals("$mode right gutter", viewport.right - 8.dp, rowBounds.right)
            assertEquals("$mode archive left gutter", rowBounds.left, archiveBounds.left)
            assertEquals("$mode archive right gutter", rowBounds.right, archiveBounds.right)
            assertEquals("$mode card gap", archiveBounds.bottom + 4.dp, rowBounds.top)
            // Compact's two text lines exceed its 40dp avatar; the archive has only one title line.
            assertEquals("$mode row height", if (mode == LayoutDensity.COMPACT) 58.dp else 68.dp, rowBounds.bottom - rowBounds.top)
            assertEquals("$mode archive height", if (mode == LayoutDensity.COMPACT) 52.dp else 68.dp, archiveBounds.bottom - archiveBounds.top)
            for (preset in UiCornerStyle.entries + UiCornerStyle.DEFAULT) {
                compose.runOnIdle { corners.value = preset }
                val label = "$mode $preset"
                val radius =
                    when (preset) {
                        UiCornerStyle.DEFAULT -> 16
                        UiCornerStyle.SQUARE -> 0
                        UiCornerStyle.SOFT -> 8
                        UiCornerStyle.ROUNDED -> 24
                    }
                val rowPixels = row.captureToImage().asAndroidBitmap()
                val archivePixels = archive.captureToImage().asAndroidBitmap()
                assertChatCardCornerPixels(rowPixels, radius * pixelsPerDp, colors.primaryContainer, colors.surface, pixelsPerDp, "$label active row")
                assertChatCardCornerPixels(
                    archivePixels,
                    radius * pixelsPerDp,
                    lerp(colors.surface, colors.primaryContainer, .20f),
                    colors.surface,
                    pixelsPerDp,
                    "$label archive",
                )
                assertEquals("$label row bounds", rowBounds, row.getUnclippedBoundsInRoot())
                assertEquals("$label archive bounds", archiveBounds, archive.getUnclippedBoundsInRoot())
                row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
                assertEquals("$label active rail", colors.primary.toArgb(), rowPixels.getPixel(1, rowPixels.height / 2))
                assertEquals("$label row fill", colors.primaryContainer.toArgb(), rowPixels.getPixel(rowPixels.width / 2, rowPixels.height - 2))
                if (preset == UiCornerStyle.DEFAULT) {
                    assertTrue("$label row restores baseline pixels", rowBaseline.sameAs(rowPixels))
                    assertTrue("$label archive restores baseline pixels", archiveBaseline.sameAs(archivePixels))
                }
                row.performTouchInput { click() }
                row.performTouchInput { longClick() }
                val selectedPixels = row.captureToImage().asAndroidBitmap()
                assertChatCardCornerPixels(selectedPixels, radius * pixelsPerDp, colors.secondaryContainer, colors.surface, pixelsPerDp, "$label selected row")
                assertEquals("$label selected rail", colors.primary.toArgb(), selectedPixels.getPixel(1, selectedPixels.height / 2))
                row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
                compose.onNodeWithTag("chatlist_selection_close").performClick()
            }
        }
        compose.runOnIdle {
            assertEquals(List(LayoutDensity.entries.size * (UiCornerStyle.entries.size + 1)) { 1L }, opened)
            corners.value = UiCornerStyle.SQUARE
        }
        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(listOf(1L), markedRead) }
        compose.onNodeWithTag("chatlist_archived_folder").performTouchInput { click() }
        compose.onNodeWithText("Archived Chats").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_99").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_1").assertDoesNotExist()
    }

    @Test fun archive_cards_match_chat_geometry_across_density_and_large_fonts() {
        val density = mutableStateOf(LayoutDensity.COMPACT)
        val fontScale = mutableStateOf(1f)
        val active = row()
        val state =
            mutableStateOf(
                ChatListState(
                    rows = listOf(active),
                    archivedRows = listOf(row().copy(bufferId = 2, archived = true)),
                    loading = false,
                ),
            )
        lateinit var colors: ColorScheme
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale.value)) {
                MotdTheme(dynamicColor = false, layoutDensity = density.value) {
                    colors = MaterialTheme.colorScheme
                    ChatListContent(
                        state = state.value,
                        onOpenBuffer = {},
                        onOpenSettings = {},
                        onOpenSearch = {},
                        onSetPinned = { _, _ -> },
                        onSetMuted = { _, _ -> },
                        onJoinChannel = { _, _, _ -> },
                        onMessageUser = { _, _ -> },
                    )
                }
            }
        }

        for (mode in listOf(LayoutDensity.COMPACT, LayoutDensity.COMFORTABLE)) {
            val spacing = spacingFor(mode)
            var restingHeight = 0.dp
            for (scale in listOf(1f, 2f)) {
                compose.runOnIdle {
                    density.value = mode
                    fontScale.value = scale
                    state.value = state.value.copy(rows = listOf(active))
                }
                val initialRow = compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot()
                val chatTitle = compose.onNodeWithText("alice", useUnmergedTree = true).getUnclippedBoundsInRoot()
                val chatLayouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText("alice", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                    it(chatLayouts)
                }
                val reveal =
                    compose
                        .onNodeWithTag("chatlist_archive_pull_target")
                        .fetchSemanticsNode()
                        .config[SemanticsActions.CustomActions]
                        .single { it.label == "Reveal archived chats" }
                compose.runOnIdle { assertTrue(reveal.action()) }

                val folder = compose.onNodeWithTag("chatlist_archived_folder").assertIsDisplayed()
                val card = folder.getUnclippedBoundsInRoot()
                val viewport = compose.onNodeWithTag("chatlist_archive_pull_target").getUnclippedBoundsInRoot()
                val shiftedRow = compose.onNodeWithTag("chatlist_row_1").getUnclippedBoundsInRoot()
                val iconHost = compose.onNodeWithTag("chatlist_archived_icon_host", true).getUnclippedBoundsInRoot()
                val glyph = compose.onNodeWithTag("chatlist_archived_glyph", true).getUnclippedBoundsInRoot()
                val titleHost = compose.onNodeWithTag("chatlist_archived_title_host", true).getUnclippedBoundsInRoot()
                val title = compose.onNodeWithText("Archived Chats (1)", useUnmergedTree = true).getUnclippedBoundsInRoot()
                assertEquals(viewport.left + 8.dp, card.left)
                assertEquals(viewport.right - 8.dp, card.right)
                assertEquals(initialRow.left, card.left)
                assertEquals(initialRow.right, card.right)
                assertEquals(initialRow.top, card.top)
                assertEquals(card.bottom + 4.dp, shiftedRow.top)
                assertEquals(card.bottom - card.top + 4.dp, shiftedRow.top - initialRow.top)
                assertEquals(card.left + 12.dp, iconHost.left)
                assertEquals(spacing.chatListAvatar, iconHost.right - iconHost.left)
                assertEquals(spacing.chatListAvatar, iconHost.bottom - iconHost.top)
                assertEquals((card.top + card.bottom) / 2, (iconHost.top + iconHost.bottom) / 2)
                assertEquals(24.dp, glyph.right - glyph.left)
                assertEquals(24.dp, glyph.bottom - glyph.top)
                assertEquals((iconHost.left + iconHost.right) / 2, (glyph.left + glyph.right) / 2)
                assertEquals((iconHost.top + iconHost.bottom) / 2, (glyph.top + glyph.bottom) / 2)
                assertEquals(iconHost.right + 12.dp, title.left)
                assertEquals(chatTitle.left, title.left)
                assertEquals(card.right - 12.dp, titleHost.right)
                assertEquals((card.top + card.bottom) / 2, (title.top + title.bottom) / 2)
                assertEquals(
                    maxOf(spacing.chatListAvatar, titleHost.bottom - titleHost.top) + spacing.chatListVPad * 2,
                    card.bottom - card.top,
                )
                assertTrue(title.top >= card.top + spacing.chatListVPad)
                assertTrue(title.bottom <= card.bottom - spacing.chatListVPad)
                val archiveLayouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText("Archived Chats (1)", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                    it(archiveLayouts)
                }
                val archiveLayout = archiveLayouts.single()
                val chatTextStyle = chatLayouts.single().layoutInput.style
                assertEquals(chatTextStyle.fontSize, archiveLayout.layoutInput.style.fontSize)
                assertEquals(chatTextStyle.lineHeight, archiveLayout.layoutInput.style.lineHeight)
                val layoutDiagnostic =
                    "$mode fontScale=$scale size=${archiveLayout.size} paragraph=${archiveLayout.multiParagraph.width}x${archiveLayout.multiParagraph.height} " +
                        "constraints=${archiveLayout.layoutInput.constraints} title=$title card=$card viewport=$viewport"
                // String-text semantics rebuild at max width; compare painted lines, not paragraph width.
                assertTrue("The archive count overflows vertically: $layoutDiagnostic", !archiveLayout.didOverflowHeight)
                assertEquals(archiveLayout.layoutInput.text.length, archiveLayout.getLineEnd(archiveLayout.lineCount - 1))
                for (line in 0 until archiveLayout.lineCount) {
                    val left = archiveLayout.getLineLeft(line)
                    val right = archiveLayout.getLineRight(line)
                    assertTrue(
                        "Archive line $line ($left..$right) clips its measured width: $layoutDiagnostic",
                        left >= 0f && right <= archiveLayout.size.width,
                    )
                    assertTrue("Archive line $line is ellipsized: $layoutDiagnostic", !archiveLayout.isLineEllipsized(line))
                }
                if (scale == 1f) {
                    restingHeight = card.bottom - card.top
                } else {
                    assertTrue("The archive extent must grow with wrapped accessible text", card.bottom - card.top > restingHeight)
                }
                val pixels = folder.captureToImage().asAndroidBitmap()
                val sampleInset = with(compose.density) { 8.dp.roundToPx() }
                assertEquals(lerp(colors.surface, colors.primaryContainer, .20f).toArgb(), pixels.getPixel(pixels.width - sampleInset, pixels.height / 2))
                assertEquals("The card keeps rounded, unpainted corners", colors.surface.toArgb(), pixels.getPixel(0, 0))

                compose.runOnIdle { state.value = state.value.copy(rows = emptyList()) }
                val onlyCard = compose.onNodeWithTag("chatlist_archived_folder").assertIsDisplayed().getUnclippedBoundsInRoot()
                assertEquals("Archive-only uses the same complete card extent and gutters", card, onlyCard)
                assertEquals(title, compose.onNodeWithText("Archived Chats (1)", useUnmergedTree = true).getUnclippedBoundsInRoot())
            }
        }
    }

    @Test fun empty_archive_uses_archive_specific_copy_without_connection_prompt() {
        val state =
            mutableStateOf(
                ChatListState(
                    archivedRows = listOf(row().copy(archived = true)),
                    networks = listOf(network()),
                    loading = false,
                ),
            )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = state.value,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithText("Archived Chats (1)").performClick()
        compose.runOnIdle { state.value = state.value.copy(archivedRows = emptyList()) }

        compose.onNodeWithText("No Archived Chats Yet").assertIsDisplayed()
        assertEquals(
            0,
            compose
                .onAllNodesWithText("Connect to a network to start chatting.")
                .fetchSemanticsNodes()
                .size,
        )
    }

    @Test fun end_to_start_swipe_archives_once_and_undo_reverses_once() {
        val archiveCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row()), loading = false),
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { ids, archived -> archiveCalls += ids.toList() to archived },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Chat archived").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(listOf(1L) to true), archiveCalls) }

        compose.onNodeWithText("Undo").performClick()

        compose.runOnIdle {
            assertEquals(listOf(listOf(1L) to true, listOf(1L) to false), archiveCalls)
        }
    }

    @Test fun configured_mark_read_swipe_invokes_only_read() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row().copy(unreadCount = 3)), chatListSwipeAction = ChatListSwipeAction.MARK_READ, loading = false),
                    onOpenBuffer = { calls += "open" to listOf(it) },
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { ids, _ -> calls += "pin" to ids.toList() },
                    onSetMuted = { ids, _ -> calls += "mute" to ids.toList() },
                    onSetArchived = { ids, _ -> calls += "archive" to ids.toList() },
                    onMarkSelectedRead = { ids -> calls += "read" to ids.toList() },
                    onDeleteBuffers = { rows -> calls += "delete" to rows.map(ChatListRow::bufferId) },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }

        compose.onNodeWithTag("chatlist_row_1").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_delete_dialog").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("read" to listOf(1L)), calls) }
    }

    @Test fun configured_delete_swipe_cancels_unchanged_then_confirms_once() {
        val calls = mutableListOf<Pair<String, List<Long>>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row()), chatListSwipeAction = ChatListSwipeAction.DELETE, loading = false),
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { ids, _ -> calls += "pin" to ids.toList() },
                    onSetMuted = { ids, _ -> calls += "mute" to ids.toList() },
                    onSetArchived = { ids, _ -> calls += "archive" to ids.toList() },
                    onMarkSelectedRead = { ids -> calls += "read" to ids.toList() },
                    onDeleteBuffers = { rows -> calls += "delete" to rows.map(ChatListRow::bufferId) },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("chatlist_delete_dialog").assertIsDisplayed()
        compose.runOnIdle { assertTrue(calls.isEmpty()) }
        compose.onNodeWithTag("chatlist_delete_cancel").performClick()
        compose.onNodeWithTag("chatlist_row_1").assertIsDisplayed()
        compose.runOnIdle { assertTrue(calls.isEmpty()) }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("chatlist_delete_dialog").assertIsDisplayed()
        compose.runOnIdle { assertTrue(calls.isEmpty()) }
        compose.onNodeWithTag("chatlist_delete_confirm").performClick()

        compose.onNodeWithTag("chatlist_delete_dialog").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("delete" to listOf(1L)), calls) }
    }

    @Test fun dismissing_swipe_undo_leaves_archive_unchanged() {
        val archiveCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        val snackbarHostState = SnackbarHostState()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row()), loading = false),
                    snackbarHostState = snackbarHostState,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { ids, archived -> archiveCalls += ids.toList() to archived },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Chat archived").assertIsDisplayed()
        compose.runOnIdle { snackbarHostState.currentSnackbarData?.dismiss() }

        compose.runOnIdle { assertEquals(listOf(listOf(1L) to true), archiveCalls) }
    }

    @Test fun archiving_query_round_trip_moves_the_same_row_once_each_way() {
        val active = row()
        val remaining = row().copy(bufferId = 2, displayName = "bob")
        val archived = active.copy(archived = true)
        val state = mutableStateOf(ChatListState(rows = listOf(active, remaining), networks = listOf(network()), loading = false))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = state.value,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { ids, archivedFlag ->
                        if (ids == listOf(active.bufferId)) {
                            state.value =
                                if (archivedFlag) {
                                    state.value.copy(rows = listOf(remaining), archivedRows = listOf(archived))
                                } else {
                                    state.value.copy(rows = listOf(active, remaining), archivedRows = emptyList())
                                }
                        }
                    },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }

        compose.onNodeWithTag("chatlist_archived_folder").assertIsDisplayed()
        compose.onNodeWithText("Archived Chats (1)").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_archived_folder").performTouchInput { click() }
        compose.onNodeWithText("Archived Chats").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_1").assertIsDisplayed()

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Archived Chats").assertIsDisplayed()
        compose.onNodeWithText("No Archived Chats Yet").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_selection_close").performClick()

        compose.onNodeWithTag("chatlist_row_1").assertIsDisplayed()
    }

    @Test fun unarchiving_query_ignores_disabled_swipe_preference_and_stays_in_archive_until_back() {
        val active = row().copy(bufferId = 2, displayName = "bob")
        val archived = row().copy(archived = true)
        val restored = archived.copy(archived = false)
        val state = mutableStateOf(ChatListState(rows = listOf(active), archivedRows = listOf(archived), networks = listOf(network()), chatListSwipeAction = ChatListSwipeAction.NONE, loading = false))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = state.value,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { ids, archivedFlag ->
                        if (ids == listOf(archived.bufferId)) {
                            state.value =
                                if (archivedFlag) {
                                    state.value.copy(rows = listOf(active), archivedRows = listOf(archived))
                                } else {
                                    state.value.copy(rows = listOf(restored, active), archivedRows = emptyList())
                                }
                        }
                    },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        val revealAction =
            compose
                .onNodeWithTag("chatlist_archive_pull_target")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single { it.label == "Reveal archived chats" }
        compose.runOnIdle { assertEquals(true, revealAction.action()) }
        compose.onNodeWithText("Archived Chats (1)").performTouchInput { click() }
        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }

        compose.onNodeWithText("Archived Chats").assertIsDisplayed()
        compose.onNodeWithText("No Archived Chats Yet").assertIsDisplayed()
        compose.onNodeWithText("Chat unarchived").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithTag("chatlist_row_1").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_selection_close").performClick()

        compose.onNodeWithTag("chatlist_row_2").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTag("chatlist_row_1").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("No Archived Chats Yet").fetchSemanticsNodes().size)
    }

    @Test fun disabled_swipe_directions_do_not_archive() {
        val archiveCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row()), loading = false),
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { ids, archived -> archiveCalls += ids.toList() to archived },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeRight() }
        compose.onNodeWithTag("drawer_open_settings").assertIsNotDisplayed()
        compose.runOnIdle { assertEquals(emptyList<Pair<List<Long>, Boolean>>(), archiveCalls) }
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_close").assertIsDisplayed()
        compose.onNodeWithTag("chatlist_row_surface_1").performTouchInput { swipeLeft() }

        compose.runOnIdle { assertEquals(emptyList<Pair<List<Long>, Boolean>>(), archiveCalls) }
        assertEquals(0, compose.onAllNodesWithText("Chat archived").fetchSemanticsNodes().size)
    }

    @Test fun soju_channel_action_is_single_selection_only_and_does_not_archive() {
        val actions = mutableListOf<Long>()
        val rows = listOf(row().copy(type = BufferType.CHANNEL, displayName = "#room"), row().copy(bufferId = 2))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = rows, loading = false),
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { _, _ -> error("Detaching is not a local archive") },
                    sojuChannelAction = { selected ->
                        SojuChannelAction(detach = true) { onComplete ->
                            actions += selected.bufferId
                            onComplete(true)
                        }
                    },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_soju_channel").performClick()
        compose.runOnIdle { assertEquals(listOf(1L), actions) }
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_row_2").performClick()
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_soju_channel").assertDoesNotExist()
        compose.onNodeWithTag("chatlist_selection_archive").assertExists()
    }

    @Test fun selection_menu_archive_does_not_offer_swipe_undo() {
        val archiveCalls = mutableListOf<Pair<List<Long>, Boolean>>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = listOf(row()), loading = false),
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onSetArchived = { ids, archived -> archiveCalls += ids.toList() to archived },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_archive").performClick()

        compose.runOnIdle { assertEquals(listOf(listOf(1L) to true), archiveCalls) }
        assertEquals(0, compose.onAllNodesWithText("Chat archived").fetchSemanticsNodes().size)
    }

    @Test fun clear_activity_dot_only_recovers_selected_dotted_rows_without_hiding_them() {
        val recoveries = mutableListOf<List<Long>>()
        val markedRead = mutableListOf<Long>()
        val recoveringIds = mutableStateOf<Set<Long>>(emptySet())
        val rows =
            listOf(
                row().copy(advertisedUnread = true),
                row().copy(bufferId = 2, unreadCountIncomplete = true),
                row().copy(bufferId = 3, muted = true, advertisedUnread = true, unreadCountIncomplete = true),
                row().copy(bufferId = 4, unreadCount = 1, advertisedUnread = true, unreadCountIncomplete = true),
                row().copy(bufferId = 5),
            )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatListContent(
                    state = ChatListState(rows = rows, loading = false),
                    recoveringActivityIds = recoveringIds.value,
                    onOpenBuffer = {},
                    onOpenSettings = {},
                    onOpenSearch = {},
                    onSetPinned = { _, _ -> },
                    onSetMuted = { _, _ -> },
                    onJoinChannel = { _, _, _ -> },
                    onMessageUser = { _, _ -> },
                    onMarkSelectedRead = { markedRead += it },
                    onClearActivityDots = {
                        recoveries += it.toList()
                        recoveringIds.value = it.toSet()
                    },
                )
            }
        }

        compose.onNodeWithTag("chatlist_row_3").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_row_4").performClick()
        compose.onNodeWithTag("chatlist_row_5").performClick()
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        assertEquals(0, compose.onAllNodesWithTag("chatlist_selection_clear_dot").fetchSemanticsNodes().size)
        compose.onNodeWithTag("chatlist_selection_pin").performClick()

        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        (2..5).forEach { compose.onNodeWithTag("chatlist_row_$it").performClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        compose.onNodeWithTag("chatlist_selection_clear_dot").assertIsDisplayed().performClick()

        compose.runOnIdle {
            assertEquals(listOf(listOf(1L, 2L)), recoveries)
            assertEquals(emptyList<Long>(), markedRead)
        }
        assertEquals(0, compose.onAllNodesWithTag("chatlist_selection_top_app_bar").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("chatlist_selection_clear_dot").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("chatlist_row_activity_recovery_spinner", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("chatlist_row_advertised_activity_dot", useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithTag("chatlist_row_1").performTouchInput { longClick() }
        compose.onNodeWithTag("chatlist_selection_more").performClick()
        assertEquals(0, compose.onAllNodesWithTag("chatlist_selection_clear_dot").fetchSemanticsNodes().size)
        compose.onNodeWithTag("chatlist_selection_pin").performClick()
        // No Room update was supplied: once recovery ends each row's original cue returns.
        compose.runOnIdle { recoveringIds.value = emptySet() }
        assertEquals(0, compose.onAllNodesWithTag("chatlist_row_activity_recovery_spinner", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithTag("chatlist_row_advertised_activity_dot", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithTag("chatlist_row_history_incomplete", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun archive_announcement_uses_a_polite_live_region() {
        val announcement = mutableStateOf<String?>(null)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ArchiveAccessibilityAnnouncement(announcement.value)
            }
        }

        compose.runOnIdle { announcement.value = "Archived chats revealed" }
        compose
            .onNodeWithTag("chatlist_archive_announcement")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertTextEquals("Archived chats revealed")

        compose.runOnIdle { announcement.value = "Archived chats hidden" }
        compose
            .onNodeWithTag("chatlist_archive_announcement")
            .assertTextEquals("Archived chats hidden")
    }

    private fun assertChatCardCornerPixels(
        image: Bitmap,
        requestedRadius: Float,
        fill: Color,
        backing: Color,
        pixelsPerDp: Float,
        label: String,
    ) {
        val radius = minOf(requestedRadius, image.width / 2f, image.height / 2f)
        val sampleSize = (10 * pixelsPerDp).roundToInt()
        val step = (2 * pixelsPerDp).roundToInt().coerceAtLeast(1)
        for (y in 0 until sampleSize step step) {
            for (x in 0 until sampleSize step step) {
                val distance = hypot((radius - x - 0.5f).coerceAtLeast(0f), (radius - y - 0.5f).coerceAtLeast(0f))
                if (radius > 0 && abs(distance - radius) < 1.5f) continue
                val expected = if (radius == 0f || distance < radius) fill.toArgb() else backing.toArgb()
                assertEquals("$label corner ($x, $y)", expected, image.getPixel(image.width - 1 - x, y))
            }
        }
    }

    private fun row() =
        ChatListRow(
            bufferId = 1,
            networkId = 1,
            networkName = "network",
            displayName = "alice",
            type = BufferType.QUERY,
            pinned = false,
            muted = false,
            lastMessageText = "hello",
            lastMessageSender = "alice",
            lastMessageTime = 1,
            unreadCount = 0,
            mentionCount = 0,
        )

    private fun invitation(
        id: Long,
        channel: String,
    ) = ChatListInvitation(
        messageId = id,
        bufferId = id + 100,
        networkId = 1,
        networkName = "network",
        inviter = "alice",
        channel = channel,
        text = "alice invited you to $channel",
        state = InviteState.PENDING,
        serverTime = id,
    )

    private fun network() =
        NetworkEntity(
            id = 1,
            name = "network",
            role = NetworkRole.DIRECT,
            host = "irc.example.test",
            port = 6697,
            nick = "me",
            username = "me",
            realname = "Me",
        )
}
