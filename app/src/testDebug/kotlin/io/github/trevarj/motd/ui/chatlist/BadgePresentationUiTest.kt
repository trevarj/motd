package io.github.trevarj.motd.ui.chatlist

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.prefs.BadgePresentation
import io.github.trevarj.motd.data.prefs.MentionBadgeStyle
import io.github.trevarj.motd.data.prefs.MutedUnreadBadgeStyle
import io.github.trevarj.motd.data.prefs.UnreadBadgeStyle
import io.github.trevarj.motd.ui.theme.LocalBadgePresentation
import io.github.trevarj.motd.ui.theme.LocalUnreadBadgeColor
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class BadgePresentationUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private val channel =
        ChatListRow(
            bufferId = 1,
            networkId = 1,
            networkName = "Example",
            displayName = "#garden",
            type = BufferType.CHANNEL,
            pinned = false,
            muted = false,
            lastMessageText = "Hello",
            lastMessageSender = "Sam",
            lastMessageTime = null,
            unreadCount = 104,
            mentionCount = 2,
            unreadCountIncomplete = true,
            mentionCountIncomplete = true,
        )

    private fun within(
        parent: String,
        matcher: SemanticsMatcher,
    ) = compose.onNode(hasAnyAncestor(hasTestTag(parent)) and matcher, useUnmergedTree = true)

    @Test
    fun dotsAndSymbolsKeepLowerBoundsAndOffDoesNotMaskRecoveryOrMutedMentions() {
        val style = mutableStateOf(BadgePresentation.Current)
        val dm = channel.copy(bufferId = 2, displayName = "Sam", type = BufferType.QUERY, unreadCount = 4, unreadCountIncomplete = false)
        val rows =
            listOf(
                channel,
                dm,
                dm.copy(bufferId = 3, muted = true),
                channel.copy(bufferId = 4, unreadCount = 0, mentionCount = 0, advertisedUnread = true),
                channel.copy(bufferId = 5, unreadCount = 0, mentionCount = 0),
            )
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalBadgePresentation provides style.value) {
                    Column {
                        rows.forEach { ChatListRowItem(it, false, {}, {}) }
                    }
                }
            }
        }
        val resources = RuntimeEnvironment.getApplication().resources
        val unread = hasContentDescription(resources.getQuantityString(R.plurals.badge_unread_at_least, 104, 104))
        val mentions = hasContentDescription(resources.getQuantityString(R.plurals.badge_mention_at_least, 2, 2))
        within("chatlist_row_2", hasText("4")).assertIsDisplayed()
        within("chatlist_row_2", hasText("@2+")).assertIsDisplayed()
        compose.runOnIdle { style.value = BadgePresentation.MentionsAndDms.copy(mentions = MentionBadgeStyle.SYMBOL) }
        within("chatlist_row_1", unread).assertIsDisplayed()
        within("chatlist_row_1", hasText("99+")).assertDoesNotExist()
        within("chatlist_row_1", hasText("@")).assertIsDisplayed()
        within("chatlist_row_1", mentions).assertIsDisplayed()
        within("chatlist_row_3", hasText("4")).assertIsDisplayed()
        compose.runOnIdle { style.value = style.value.copy(mutedUnread = MutedUnreadBadgeStyle.OFF, channelUnread = UnreadBadgeStyle.OFF) }
        within("chatlist_row_3", hasTestTag("chatlist_row_muted_activity_badge")).assertDoesNotExist()
        within("chatlist_row_3", mentions).assertIsDisplayed()
        within("chatlist_row_1", unread).assertDoesNotExist()
        within("chatlist_row_1", hasContentDescription(resources.getString(R.string.chat_history_partial_chip))).assertDoesNotExist()
        within("chatlist_row_4", hasContentDescription(resources.getString(R.string.badge_unread_pending))).assertIsDisplayed()
        within("chatlist_row_5", hasContentDescription(resources.getString(R.string.chat_history_partial_chip))).assertIsDisplayed()
    }

    @Test
    fun matchingPersonalDotHasAContrastingEdgeButDoesNotRecolorRecovery() {
        val scheme = lightColorScheme(surface = Color.White, secondaryContainer = Color.Black, onSurface = Color.Black, primary = Color.Green)
        val pending = channel.copy(bufferId = 2, unreadCount = 0, mentionCount = 0, advertisedUnread = true)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                MaterialTheme(colorScheme = scheme) {
                    CompositionLocalProvider(
                        LocalBadgePresentation provides BadgePresentation.Minimal,
                        LocalUnreadBadgeColor provides Color.Black.toArgb(),
                    ) {
                        Column {
                            ChatListRowItem(channel.copy(mentionCount = 0), false, {}, {}, selected = true)
                            ChatListRowItem(pending, false, {}, {})
                        }
                    }
                }
            }
        }
        val dot = within("chatlist_row_1", hasTestTag("chatlist_row_unread_badge")).captureToImage().toPixelMap()
        assertEquals(Color.Black, dot[dot.width / 2, dot.height / 2])
        assertTrue((0 until dot.width).any { contrastRatio(dot[it, dot.height / 2], Color.Black) >= 3.0 })
        val recovery = within("chatlist_row_2", hasTestTag("chatlist_row_advertised_activity_dot")).captureToImage().toPixelMap()
        assertEquals(scheme.primary, recovery[recovery.width / 2, recovery.height / 2])
    }

    @Test
    fun folderFallsBackToItsOwnUnreadStyleOnlyWhenMentionsAreHidden() {
        val style = mutableStateOf(BadgePresentation.Current.copy(channelUnread = UnreadBadgeStyle.OFF))
        val summary = summarizeFolder(listOf(channel))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalBadgePresentation provides style.value) {
                    FolderTabStrip(
                        folders = emptyList(),
                        allSummary = summary,
                        showAllTab = true,
                        dickordSummary = null,
                        activityEnabled = false,
                        mentionsCount = 0,
                        mentionsIncomplete = false,
                        selectedFolderId = null,
                        onSelect = {},
                        onOpenDickord = {},
                        onOpenActivity = {},
                    )
                }
            }
        }
        val resources = RuntimeEnvironment.getApplication().resources
        val unread = hasContentDescription(resources.getQuantityString(R.plurals.badge_unread_at_least, 104, 104))
        val tab = "chatlist_folder_tab_all"
        within(tab, hasText("@2+")).assertIsDisplayed()
        within(tab, unread).assertDoesNotExist()
        compose.runOnIdle { style.value = style.value.copy(mentions = MentionBadgeStyle.OFF) }
        within(tab, hasText("99+")).assertIsDisplayed()
        compose.runOnIdle { style.value = style.value.copy(navigationUnread = UnreadBadgeStyle.DOT) }
        within(tab, hasText("99+")).assertDoesNotExist()
        within(tab, unread).assertIsDisplayed()
        compose.runOnIdle { style.value = style.value.copy(navigationUnread = UnreadBadgeStyle.OFF) }
        within(tab, unread).assertDoesNotExist()
        within(tab, hasContentDescription(resources.getString(R.string.chat_history_partial_chip))).assertDoesNotExist()
        compose.runOnIdle { style.value = style.value.copy(mentions = MentionBadgeStyle.SYMBOL) }
        within(tab, hasText("@")).assertIsDisplayed()
    }
}
