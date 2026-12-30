package io.github.trevarj.motd.dickord

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.BadgePresentation
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.ui.components.LocalRemoteAvatars
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.components.RemoteAvatarState
import io.github.trevarj.motd.ui.nav.target
import io.github.trevarj.motd.ui.theme.LocalBadgePresentation
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.ensureContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class DickordPortalUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bridgedDmKeepsItsNumberAndMentionDespiteChannelStorage() {
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalBadgePresentation provides BadgePresentation.MentionsAndDms) {
                    DickordPortalContent(state = portalState().copy(selectedGroupKey = DICKORD_PORTAL_DMS_KEY))
                }
            }
        }
        val dm = hasAnyAncestor(hasTestTag("dickord_conversation_21"))
        compose.onNode(dm and hasText("2"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(dm and hasText("@1"), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun offlineNoticeUsesUprightSemanticWarningOnTheTrueBlackUtilityCanvas() {
        var warningFill = Color.Unspecified
        var warningInk = Color.Unspecified
        compose.setContent {
            MotdTheme(dynamicColor = false, themePreset = ColorThemePreset.ONE_DARK, useThemeTextColors = true, trueBlack = true) {
                warningFill = io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors.current.warningContainer
                warningInk = io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors.current.onWarningContainer
                DickordPortalContent(state = portalState().copy(offline = true))
            }
        }
        val notice = compose.onNodeWithTag("dickord_portal_offline").assertIsDisplayed()
        val pixels = notice.captureToImage().toPixelMap()
        assertEquals(warningFill, pixels[1, pixels.height / 2])
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.dickord_portal_offline)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val style = layouts.single().layoutInput.style
        assertEquals(warningInk, style.color)
        assertTrue(
            io.github.trevarj.motd.ui.theme
                .contrastRatio(style.color, warningFill) >= 4.49,
        )
        assertEquals(androidx.compose.ui.text.font.FontStyle.Normal, style.fontStyle ?: androidx.compose.ui.text.font.FontStyle.Normal)
    }

    @Test
    fun authoredConversationInkIsPreservedUntilReadabilityAdjustmentIsEnabled() {
        val adjust = mutableStateOf(false)
        val authoredInk = Color(0xFF252525)
        val fill = Color(0xFF202020)
        val conversation = channel(11, 7, "Bridge A", "general", "101")
        val group = serverGroup(7, "Bridge A", "100", "Example Server", listOf(conversation))
        compose.setContent {
            MotdTheme(dynamicColor = false, useThemeTextColors = true, adjustPaletteReadability = adjust.value) {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onBackground = authoredInk, surfaceContainerLowest = fill)) {
                    DickordPortalContent(
                        state = DickordPortalState(loading = false, enabled = true, groups = listOf(group), selectedGroupKey = group.key),
                    )
                }
            }
        }
        for (enabled in listOf(false, true, false)) {
            compose.runOnIdle { adjust.value = enabled }
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("general", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val ink =
                layouts
                    .single()
                    .layoutInput.style.color
            assertEquals(if (enabled) ensureContrast(authoredInk, listOf(fill), MESSAGE_TEXT_CONTRAST) else authoredInk, ink)
            assertTrue(if (enabled) contrastRatio(ink, fill) >= MESSAGE_TEXT_CONTRAST else contrastRatio(ink, fill) < MESSAGE_TEXT_CONTRAST)
        }
    }

    @Test
    fun guildAndPendingTitlesUseNeutralInkOnSelectedFillWithoutChangingIconsOrBadges() {
        val preset = mutableStateOf(ColorThemePreset.AYU_LIGHT)
        val pending = mutableStateOf(false)
        val selected = mutableStateOf(false)
        val rowState = mutableStateOf(false to 2)
        var fill = Color.Unspecified
        var selectedInk = Color.Unspecified
        var iconInk = Color.Unspecified
        var badgeInk = Color.Unspecified
        var mentionInk = Color.Unspecified
        compose.setContent {
            MotdTheme(dynamicColor = false, themePreset = preset.value, adjustPaletteReadability = true) {
                val scheme = MaterialTheme.colorScheme
                val (muted, unread) = rowState.value
                fill = (if (selected.value) scheme.secondaryContainer else Color.Transparent).compositeOver(scheme.surfaceContainerLowest)
                selectedInk = scheme.onSecondaryContainer
                iconInk =
                    if (selected.value) {
                        scheme.onSecondaryContainer
                    } else if (muted) {
                        scheme.onSurfaceVariant
                    } else {
                        scheme.primary
                    }
                badgeInk = if (muted) scheme.onSurfaceVariant else scheme.onPrimary
                mentionInk = scheme.onSecondary
                val conversation =
                    channel(11, 7, "Bridge A", "general", "101", muted = muted)
                        .let { it.copy(row = it.row.copy(unreadCount = unread)) }
                val group =
                    if (pending.value) {
                        pendingGroup(conversation.row)
                    } else {
                        serverGroup(7, "Bridge A", "100", "Example Server", listOf(conversation))
                    }
                DickordPortalContent(
                    state = DickordPortalState(loading = false, enabled = true, groups = listOf(group), selectedGroupKey = group.key),
                    selectedBufferId = if (selected.value) 11 else null,
                )
            }
        }
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val rowMatcher = hasAnyAncestor(hasTestTag("dickord_conversation_11"))

        fun assertBadgeInk(
            label: String,
            description: String,
            ink: Color,
        ) {
            compose.onNode(rowMatcher and hasContentDescription(description), useUnmergedTree = true).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            // The unmerged tree retains CountBadge's text beneath its replacement a11y label.
            compose
                .onNode(
                    rowMatcher and hasAnyAncestor(hasContentDescription(description)) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                    useUnmergedTree = true,
                ).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(
                label,
                ink,
                layouts
                    .single()
                    .layoutInput.style.color,
            )
        }
        for (theme in listOf(ColorThemePreset.AYU_LIGHT, ColorThemePreset.AYU_DARK)) {
            val seed = if (theme == ColorThemePreset.AYU_LIGHT) Color(0xFF171717) else Color(0xFFF5F5F5)
            for (pendingTitle in listOf(false, true)) {
                for (isSelected in listOf(false, true)) {
                    for (flags in listOf(false to 0, false to 2, true to 2)) {
                        compose.runOnIdle {
                            preset.value = theme
                            pending.value = pendingTitle
                            selected.value = isSelected
                            rowState.value = flags
                        }
                        val label = "$theme pending=$pendingTitle selected=$isSelected $flags"
                        val title = compose.onNodeWithText(if (pendingTitle) "Conversation 11" else "general", useUnmergedTree = true)
                        val layouts = mutableListOf<TextLayoutResult>()
                        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                        val style = layouts.single().layoutInput.style
                        assertEquals("$label title ink", if (isSelected) selectedInk else ensureContrast(seed, listOf(fill), MESSAGE_TEXT_CONTRAST), style.color)
                        assertEquals("$label unread weight", if (!flags.first && flags.second > 0) FontWeight.Bold else FontWeight.Medium, style.fontWeight)
                        val rowNode = compose.onNodeWithTag("dickord_conversation_11")
                        val rowBounds = rowNode.fetchSemanticsNode().boundsInRoot
                        val titleBounds = title.fetchSemanticsNode().boundsInRoot
                        val pixels = rowNode.captureToImage().toPixelMap()
                        assertEquals("$label painted row fill", fill, pixels[(titleBounds.left - rowBounds.left + 2).toInt(), (titleBounds.top - rowBounds.top - 2).toInt()])
                        val iconRight = titleBounds.left - rowBounds.left - with(compose.density) { 10.dp.toPx() }
                        val iconLeft = iconRight - with(compose.density) { 20.dp.toPx() }
                        assertTrue(
                            "$label forum icon retains semantic ink",
                            (iconLeft.toInt() until iconRight.toInt()).any { x ->
                                (0 until pixels.height).any { y -> pixels[x, y] == iconInk }
                            },
                        )
                        if (flags.second > 0) {
                            assertBadgeInk("$label activity/unread badge ink", resources.getQuantityString(R.plurals.badge_unread, 2, 2), badgeInk)
                        }
                        assertBadgeInk("$label mention badge ink", resources.getQuantityString(R.plurals.badge_mention, 1, 1), mentionInk)
                    }
                }
            }
        }
    }

    @Test
    fun serverAndDmNavigationShowsExactLabelsAndReturnsRawBufferIds() {
        val opened = mutableListOf<Long>()
        val state = render(portalState(), onOpenConversation = opened::add)

        compose.onNodeWithTag("screen_dickord_portal").assertIsDisplayed()
        compose.onNodeWithTag("dickord_server_rail").assertWidthIsEqualTo(72.dp)
        compose.onNodeWithTag("dickord_group_dms").assertIsSelected()
        compose.onNodeWithTag("dickord_server_7_100").performClick().assertIsSelected()
        compose.onNodeWithText("general").assertIsDisplayed()
        compose.onNodeWithText("release.notes_20").assertIsDisplayed()
        compose.onNodeWithText("#discord.example.general_encoded").assertDoesNotExist()
        compose.onNodeWithTag("dickord_conversation_11").performClick()

        compose.onNodeWithTag("dickord_group_dms").performClick().assertIsSelected()
        compose.onNodeWithText("Alice Smith").assertIsDisplayed()
        compose.onNodeWithText("#discord.dm.alice-smith_encoded").assertDoesNotExist()
        compose.onNodeWithText("AS", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("dickord_conversation_21").performClick()

        compose.runOnIdle {
            assertEquals(listOf(11L, 21L), opened)
            assertEquals(DICKORD_PORTAL_DMS_KEY, state.value.selectedGroupKey)
        }
    }

    @Test
    fun keyboardWalksOnlyTheSelectedPortalGroupAndIgnoresArchive() {
        val initial = portalState()
        var state by mutableStateOf(initial.copy(selectedGroupKey = initial.groups[1].key))
        val opened = mutableListOf<Long>()
        var calls = 0
        lateinit var inputMode: InputModeManager
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                inputMode = LocalInputModeManager.current
                DickordPortalContent(
                    state = state,
                    onKeyboardNavigate = { action, hardware ->
                        assertTrue(hardware)
                        calls++
                        action.target(state, opened.lastOrNull())?.let(opened::add) == true
                    },
                )
            }
        }
        val focused = compose.onNodeWithTag("dickord_portal_refresh")
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        focused.performSemanticsAction(SemanticsActions.RequestFocus) { it() }

        fun next() =
            focused.performKeyInput {
                keyDown(Key.CtrlLeft)
                keyDown(Key.F8)
                keyUp(Key.F8)
                keyUp(Key.CtrlLeft)
            }
        next()
        next()
        next()
        compose.runOnIdle {
            assertEquals(listOf(11L, 12L, 11L), opened)
            state = state.copy(showArchived = true)
        }
        next()
        compose.runOnIdle { assertEquals(3, calls) }
    }

    @Test
    fun serverUnreadCountsAggregateUnmutedChannelsAndClearWhenRead() {
        val initial = portalState()
        val server = initial.groups.first { it.guildId == "100" }
        val muted =
            channel(13, 7, "Bridge A", "muted", "103", muted = true)
                .let { it.copy(row = it.row.copy(unreadCountIncomplete = true, mentionCountIncomplete = true, advertisedUnread = true)) }
        val state =
            render(
                initial.copy(
                    groups = initial.groups.map { if (it == server) it.copy(conversations = it.conversations + muted) else it },
                ),
            )
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val serverMatcher = hasAnyAncestor(hasTestTag("dickord_server_7_100"))
        compose
            .onNode(serverMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_mention_at_least, 3, 3)), useUnmergedTree = true)
            .assertIsDisplayed()
        compose
            .onNode(serverMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread, 4, 4)), useUnmergedTree = true)
            .assertIsDisplayed()
        compose
            .onNode(
                hasAnyAncestor(hasTestTag("dickord_server_8_200")) and
                    hasContentDescription(resources.getQuantityString(R.plurals.badge_unread, 2, 2)),
                useUnmergedTree = true,
            ).assertIsDisplayed()

        compose.runOnIdle {
            state.value =
                state.value.copy(
                    groups =
                        state.value.groups.map { group ->
                            if (group.key != server.key) {
                                group
                            } else {
                                group.copy(
                                    conversations =
                                        group.conversations.mapIndexed { index, conversation ->
                                            conversation.copy(
                                                row = conversation.row.copy(unreadCount = if (index == 0) 2 else 0, unreadCountIncomplete = index == 0),
                                            )
                                        },
                                )
                            }
                        },
                )
        }
        compose
            .onNode(serverMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread_at_least, 2, 2)), useUnmergedTree = true)
            .assertIsDisplayed()
        compose.runOnIdle {
            state.value =
                state.value.copy(
                    groups =
                        state.value.groups.map { group ->
                            group.copy(conversations = group.conversations.map { it.copy(row = it.row.copy(unreadCount = 0, unreadCountIncomplete = true)) })
                        },
                )
        }
        val incompleteMatcher = serverMatcher and hasContentDescription(resources.getString(R.string.chat_history_partial_chip))
        val pendingMatcher = serverMatcher and hasContentDescription(resources.getString(R.string.badge_unread_pending))
        compose.onNode(incompleteMatcher, useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            state.value =
                state.value.copy(
                    groups =
                        state.value.groups.map { group ->
                            group.copy(
                                conversations = group.conversations.map { it.copy(row = it.row.copy(unreadCountIncomplete = false, advertisedUnread = true)) },
                            )
                        },
                )
        }
        compose.onNode(pendingMatcher, useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            state.value =
                state.value.copy(
                    groups =
                        state.value.groups.map { group ->
                            group.copy(
                                conversations =
                                    group.conversations.map {
                                        if (it.row.muted) it else it.copy(row = it.row.copy(unreadCount = 0, unreadCountIncomplete = false, advertisedUnread = false))
                                    },
                            )
                        },
                )
        }
        compose.onNode(serverMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread_at_least, 2, 2)), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(serverMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread, 0, 0)), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(incompleteMatcher, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(pendingMatcher, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun dmUnreadCountsAggregateUnmutedConversationsAndClearWhenRead() {
        val initial = portalState()
        val alice = dm(21, 7, "Bridge A", "Alice Smith", "301")
        val bob = dm(22, 8, "Bridge B", "Bob", "302")
        val muted =
            dm(23, 7, "Bridge A", "Muted", "303")
                .let { it.copy(row = it.row.copy(muted = true, unreadCountIncomplete = true, advertisedUnread = true)) }
        val state =
            render(
                initial.copy(
                    groups = initial.groups.map { if (it.key == DICKORD_PORTAL_DMS_KEY) dmsGroup(alice, bob, muted) else it },
                ),
            )

        fun updateDms(vararg conversations: DickordPortalConversation) {
            compose.runOnIdle {
                state.value =
                    state.value.copy(
                        groups = state.value.groups.map { if (it.key == DICKORD_PORTAL_DMS_KEY) dmsGroup(*conversations, muted) else it },
                    )
            }
        }
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val dmMatcher = hasAnyAncestor(hasTestTag("dickord_group_dms"))
        compose
            .onNode(dmMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_mention, 3, 3)), useUnmergedTree = true)
            .assertIsDisplayed()
        val countMatcher = dmMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread, 4, 4))
        val lowerBoundMatcher = dmMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread_at_least, 4, 4))
        val incompleteMatcher = dmMatcher and hasContentDescription(resources.getString(R.string.chat_history_partial_chip))
        val pendingMatcher = dmMatcher and hasContentDescription(resources.getString(R.string.badge_unread_pending))
        compose.onNode(countMatcher, useUnmergedTree = true).assertIsDisplayed()

        updateDms(alice, bob.copy(row = bob.row.copy(unreadCountIncomplete = true)))
        compose.onNode(lowerBoundMatcher, useUnmergedTree = true).assertIsDisplayed()

        val readAlice = alice.copy(row = alice.row.copy(unreadCount = 0))
        val readBob = bob.copy(row = bob.row.copy(unreadCount = 0))
        updateDms(readAlice, readBob.copy(row = readBob.row.copy(unreadCountIncomplete = true)))
        compose.onNode(incompleteMatcher, useUnmergedTree = true).assertIsDisplayed()

        updateDms(readAlice, readBob.copy(row = readBob.row.copy(advertisedUnread = true)))
        compose.onNode(pendingMatcher, useUnmergedTree = true).assertIsDisplayed()

        updateDms(readAlice, readBob)
        compose.onNode(countMatcher, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(lowerBoundMatcher, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(incompleteMatcher, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(pendingMatcher, useUnmergedTree = true).assertDoesNotExist()
        compose
            .onNode(dmMatcher and hasContentDescription(resources.getQuantityString(R.plurals.badge_unread_at_least, 2, 2)), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun portalChromeSpansBothPanesAndKeepsActionsInsideSafeBounds() {
        var safeTop = 0.dp
        var safeBottom = 0.dp
        compose.setContent {
            val density = LocalDensity.current
            val safeDrawing = WindowInsets.safeDrawing
            safeTop = with(density) { safeDrawing.getTop(this).toDp() }
            safeBottom = with(density) { safeDrawing.getBottom(this).toDp() }
            MotdTheme(dynamicColor = false) {
                DickordPortalContent(state = portalState())
            }
        }

        val screen = compose.onNodeWithTag("screen_dickord_portal").getUnclippedBoundsInRoot()
        val topBar = compose.onNodeWithTag("dickord_portal_top_app_bar").getUnclippedBoundsInRoot()
        val exit = compose.onNodeWithTag("dickord_portal_exit").getUnclippedBoundsInRoot()
        val refresh = compose.onNodeWithTag("dickord_portal_refresh").getUnclippedBoundsInRoot()
        val more = compose.onNodeWithTag("dickord_portal_more").getUnclippedBoundsInRoot()
        val rail = compose.onNodeWithTag("dickord_server_rail").getUnclippedBoundsInRoot()
        val channels = compose.onNodeWithTag("dickord_channels").getUnclippedBoundsInRoot()

        assertEquals(screen.left, topBar.left)
        assertEquals(screen.right, topBar.right)
        assertTrue(exit.top >= screen.top + safeTop)
        assertTrue(exit.bottom <= topBar.bottom)
        assertTrue(refresh.top >= screen.top + safeTop && refresh.bottom <= topBar.bottom)
        assertTrue(more.top >= screen.top + safeTop && more.bottom <= topBar.bottom)
        assertTrue(rail.top >= topBar.bottom)
        assertTrue(channels.top >= topBar.bottom)
        assertTrue(rail.bottom <= screen.bottom - safeBottom)
        assertTrue(channels.bottom <= screen.bottom - safeBottom)
        compose.onAllNodesWithTag("dickord_portal_exit").assertCountEquals(1)
        compose.onAllNodesWithText("DMs").assertCountEquals(1)
    }

    @Test
    fun railControlsStayUsableWithNoAvatarsAndDisambiguateDuplicateServers() {
        val groups =
            listOf(
                dmsGroup(),
                serverGroup(networkId = 7, networkName = "Bridge A", guildId = "100", name = "Example Server", rows = listOf(channel(11, 7, "Bridge A", "general", "101"))),
                serverGroup(networkId = 8, networkName = "Bridge B", guildId = "200", name = "Example Server", rows = listOf(channel(31, 8, "Bridge B", "ops", "201"))),
            )
        val state =
            render(
                DickordPortalState(loading = false, enabled = true, groups = groups, offline = false),
                avatarStyle = AvatarStyle.NONE,
                remoteAvatars = RemoteAvatarState(enabled = true),
            )

        compose.onNodeWithTag("dickord_portal_exit").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("dickord_group_dms").assertHeightIsAtLeast(48.dp)
        compose
            .onNodeWithTag("dickord_server_7_100")
            .assertHeightIsAtLeast(48.dp)
            .assert(hasContentDescription("Example Server — Bridge A"))
            .performClick()
            .assertIsSelected()
        compose
            .onNodeWithTag("dickord_server_8_200")
            .assert(hasContentDescription("Example Server — Bridge B"))
            .performClick()
            .assertIsSelected()
        compose.onAllNodesWithText("E", useUnmergedTree = true).assertCountEquals(2)
        compose.runOnIdle { assertEquals("guild:8:200", state.value.selectedGroupKey) }
    }

    @Test
    fun pendingAndCachedOfflineStatesStayReachable() {
        val opened = mutableListOf<Long>()
        var refreshes = 0
        val pending = pendingGroup(row(91, 9, "Bridge C", "#discord.pending.encoded"))
        val state =
            render(
                DickordPortalState(
                    loading = false,
                    enabled = true,
                    groups = listOf(dmsGroup(), pending),
                    selectedGroupKey = DICKORD_PORTAL_PENDING_KEY,
                    offline = true,
                ),
                onOpenConversation = opened::add,
                onRefresh = { refreshes++ },
            )

        compose.onNodeWithTag("dickord_group_pending").assertIsSelected()
        compose.onNodeWithText("Waiting for bridge details").assertIsDisplayed()
        compose.onNodeWithText("Conversation 91").assertIsDisplayed()
        compose.onNodeWithTag("dickord_conversation_91").performClick()
        compose.onNodeWithText("Refresh bridge details").performClick()
        compose.onNodeWithText("Bridge offline — showing saved chats").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(91L), opened)
            assertEquals(1, refreshes)
        }

        compose.runOnUiThread {
            state.value =
                DickordPortalState(
                    loading = false,
                    enabled = true,
                    groups = listOf(dmsGroup()),
                    offline = false,
                )
        }
        compose.onNodeWithText("No bridged conversations").assertIsDisplayed()

        compose.runOnUiThread {
            state.value = portalState().copy(selectedGroupKey = DICKORD_PORTAL_DMS_KEY)
        }
        compose.onNodeWithText("No bridged DMs").assertDoesNotExist()
        compose.runOnUiThread {
            val serversOnly = portalState().groups.filterNot { it.key == DICKORD_PORTAL_DMS_KEY }
            state.value = portalState().copy(groups = listOf(dmsGroup()) + serversOnly, selectedGroupKey = DICKORD_PORTAL_DMS_KEY)
        }
        compose.onNodeWithText("No bridged DMs").assertIsDisplayed()

        compose.runOnUiThread {
            state.value =
                DickordPortalState(
                    loading = false,
                    enabled = true,
                    groups = listOf(dmsGroup()),
                    showArchived = true,
                    offline = false,
                )
        }
        compose.onNodeWithText("No Archived Chats Yet").assertIsDisplayed()
    }

    @Test
    fun headerAndConversationMenusForwardExactTargets() {
        val calls = mutableListOf<String>()
        var state by mutableStateOf(
            DickordPortalState(
                loading = false,
                enabled = true,
                groups =
                    listOf(
                        dmsGroup(),
                        serverGroup(
                            networkId = 7,
                            networkName = "Bridge A",
                            guildId = "100",
                            name = "Example Server",
                            rows = listOf(channel(11, 7, "Bridge A", "general", "101", pinned = true, muted = true, archived = true)),
                        ),
                    ),
                selectedGroupKey = "guild:7:100",
                showArchived = true,
                offline = false,
            ),
        )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                DickordPortalContent(
                    state = state,
                    onSelectGroup = { state = state.copy(selectedGroupKey = it) },
                    onShowArchived = { calls += "showArchived:$it" },
                    onRefresh = { calls += "refresh" },
                    onMarkAllRead = { calls += "read-all" },
                    onMarkRead = { calls += "read:$it" },
                    onSetMuted = { id, value -> calls += "mute:$id:$value" },
                    onSetPinned = { id, value -> calls += "pin:$id:$value" },
                    onSetArchived = { id, value -> calls += "archive:$id:$value" },
                    onConversationInfo = { calls += "info:$it" },
                    onDeleteConversation = { calls += "delete:${it.bufferId}:${it.displayName}" },
                )
            }
        }

        compose.onNodeWithTag("dickord_portal_refresh").performClick()
        compose.onNodeWithTag("dickord_portal_more").performClick()
        compose.onNodeWithTag("dickord_portal_mark_all_read").performClick()
        compose.onNodeWithTag("dickord_portal_more").performClick()
        compose.onNodeWithTag("dickord_portal_archive").performClick()
        invokeMenu("dickord_menu_mark_read")
        invokeMenu("dickord_menu_mute")
        invokeMenu("dickord_menu_pin")
        invokeMenu("dickord_menu_archive")
        invokeMenu("dickord_menu_info")
        invokeMenu("dickord_menu_delete")
        compose.onNodeWithTag("chatlist_delete_cancel").performClick()
        invokeMenu("dickord_menu_delete")
        compose.onNodeWithTag("chatlist_delete_confirm").performClick()
        compose.onNodeWithTag("chatlist_delete_dialog").assertDoesNotExist()

        compose.runOnIdle {
            assertEquals(
                listOf(
                    "refresh",
                    "read-all",
                    "showArchived:false",
                    "read:11",
                    "mute:11:false",
                    "pin:11:false",
                    "archive:11:false",
                    "info:11",
                    "delete:11:#discord.example.general_encoded",
                ),
                calls,
            )
        }
    }

    @Test
    fun deleteUsesSharedConfirmationAndExactRawRowsForGuildDmAndArchivedPendingOffline() {
        val deleted = mutableListOf<ChatListRow>()
        val initial = portalState()
        val pending = row(91, 9, "Bridge C", "#discord.pending.encoded", archived = true)
        val state =
            render(
                initial.copy(groups = initial.groups + pendingGroup(pending)),
                onDeleteConversation = deleted::add,
            )
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val targets =
            listOf(
                Triple("guild:7:100", 11L, "general"),
                Triple(DICKORD_PORTAL_DMS_KEY, 21L, "Alice Smith"),
                Triple(DICKORD_PORTAL_PENDING_KEY, 91L, "Conversation 91"),
            )
        targets.forEachIndexed { index, (groupKey, bufferId, title) ->
            val rawRow =
                state.value.groups
                    .flatMap { it.conversations }
                    .single { it.row.bufferId == bufferId }
                    .row
            compose.runOnIdle {
                state.value =
                    state.value.copy(
                        selectedGroupKey = groupKey,
                        showArchived = rawRow.archived,
                        offline = index > 0,
                    )
            }

            fun requestDelete() {
                compose.onNodeWithTag("dickord_conversation_$bufferId").performTouchInput { longClick() }
                compose.onNodeWithTag("dickord_menu_delete").performClick()
            }
            requestDelete()
            compose.onNodeWithTag("chatlist_delete_dialog").assertIsDisplayed()
            compose.onNodeWithText(resources.getString(R.string.chatlist_delete_confirm_channel, title)).assertIsDisplayed()
            compose.onNodeWithText(rawRow.displayName, substring = true).assertDoesNotExist()
            compose.runOnIdle { assertEquals(index, deleted.size) }
            compose.onNodeWithTag("chatlist_delete_cancel").performClick()
            compose.onNodeWithTag("chatlist_delete_dialog").assertDoesNotExist()
            compose.runOnIdle { assertEquals(index, deleted.size) }

            requestDelete()
            compose.onNodeWithTag("chatlist_delete_confirm").performClick()
            compose.onNodeWithTag("chatlist_delete_dialog").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(index + 1, deleted.size)
                assertSame(rawRow, deleted.last())
                assertEquals(BufferType.CHANNEL, deleted.last().type)
            }
        }
    }

    private fun invokeMenu(actionTag: String) {
        compose.onNodeWithTag("dickord_conversation_11").performTouchInput { longClick() }
        compose.onNodeWithTag(actionTag).performClick()
    }

    private fun render(
        initial: DickordPortalState,
        avatarStyle: AvatarStyle = AvatarStyle.INITIALS,
        remoteAvatars: RemoteAvatarState = RemoteAvatarState(),
        onOpenConversation: (Long) -> Unit = {},
        onRefresh: () -> Unit = {},
        onDeleteConversation: (ChatListRow) -> Unit = {},
    ): MutableState<DickordPortalState> {
        val state = mutableStateOf(initial)
        compose.setContent {
            CompositionLocalProvider(LocalRemoteAvatars provides remoteAvatars) {
                MotdTheme(dynamicColor = false, avatarStyle = avatarStyle) {
                    DickordPortalContent(
                        state = state.value,
                        onSelectGroup = { state.value = state.value.copy(selectedGroupKey = it) },
                        onOpenConversation = onOpenConversation,
                        onRefresh = onRefresh,
                        onDeleteConversation = onDeleteConversation,
                    )
                }
            }
        }
        return state
    }

    private fun portalState(): DickordPortalState =
        DickordPortalState(
            loading = false,
            enabled = true,
            groups =
                listOf(
                    dmsGroup(dm(21, 7, "Bridge A", "Alice Smith", "301")),
                    serverGroup(
                        networkId = 7,
                        networkName = "Bridge A",
                        guildId = "100",
                        name = "Example Server",
                        rows =
                            listOf(
                                channel(11, 7, "Bridge A", "general", "101"),
                                channel(12, 7, "Bridge A", "release.notes_20", "102"),
                            ),
                    ),
                    serverGroup(networkId = 8, networkName = "Bridge B", guildId = "200", name = "Second Server", rows = listOf(channel(31, 8, "Bridge B", "ops", "201"))),
                ),
            offline = false,
        )

    private fun dmsGroup(vararg conversations: DickordPortalConversation) =
        DickordPortalGroup(
            key = DICKORD_PORTAL_DMS_KEY,
            networkId = null,
            guildId = null,
            displayName = null,
            iconUrl = null,
            conversations = conversations.toList(),
        )

    private fun pendingGroup(vararg rows: ChatListRow) =
        DickordPortalGroup(
            key = DICKORD_PORTAL_PENDING_KEY,
            networkId = null,
            guildId = null,
            displayName = null,
            iconUrl = null,
            conversations = rows.map { DickordPortalConversation(it, null) },
        )

    private fun serverGroup(
        networkId: Long,
        networkName: String,
        guildId: String,
        name: String,
        rows: List<DickordPortalConversation>,
    ) = DickordPortalGroup(
        key = "guild:$networkId:$guildId",
        networkId = networkId,
        guildId = guildId,
        displayName = name,
        iconUrl = "https://cdn.example.test/$guildId.png",
        conversations = rows.map { it.copy(row = it.row.copy(networkName = networkName)) },
    )

    private fun channel(
        id: Long,
        networkId: Long,
        networkName: String,
        name: String,
        channelId: String,
        pinned: Boolean = false,
        muted: Boolean = false,
        archived: Boolean = false,
    ) = DickordPortalConversation(
        row =
            row(
                id = id,
                networkId = networkId,
                networkName = networkName,
                rawName = "#discord.example.${name.replace('.', '_')}_encoded",
                pinned = pinned,
                muted = muted,
                archived = archived,
            ),
        descriptor =
            DickordChannelDescriptor(
                v = 1,
                guildId = "100",
                guildName = "Example Server",
                channelId = channelId,
                channelType = 0,
                parentId = null,
                channelName = name,
                guildIconUrl = null,
            ),
    )

    private fun dm(
        id: Long,
        networkId: Long,
        networkName: String,
        name: String,
        channelId: String,
    ) = DickordPortalConversation(
        row = row(id, networkId, networkName, "#discord.dm.alice-smith_encoded", lastMessageSender = "Alice/discord"),
        descriptor =
            DickordChannelDescriptor(
                v = 1,
                guildId = null,
                guildName = null,
                channelId = channelId,
                channelType = 1,
                parentId = null,
                channelName = name,
                guildIconUrl = null,
                channelIconUrl = "https://cdn.discordapp.com/avatars/301/avatar.png",
            ),
    )

    private fun row(
        id: Long,
        networkId: Long,
        networkName: String,
        rawName: String,
        pinned: Boolean = false,
        muted: Boolean = false,
        archived: Boolean = false,
        lastMessageSender: String? = null,
    ) = ChatListRow(
        bufferId = id,
        networkId = networkId,
        networkName = networkName,
        displayName = rawName,
        type = BufferType.CHANNEL,
        pinned = pinned,
        muted = muted,
        lastMessageText = "Latest bridged message",
        lastMessageSender = lastMessageSender,
        lastMessageTime = 1_700_000_000_000,
        unreadCount = 2,
        mentionCount = 1,
        archived = archived,
    )
}
