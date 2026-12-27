package io.github.trevarj.motd.ui.chatlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.ChatPeekRow
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h891dp")
class ChatPeekSheetUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose = createComposeRule()

    private val first = ChatPeekRow(7, "#seven", "Libera", true, "alice", MessageKind.PRIVMSG, 1_000, "https://example.test/clip.mp3")
    private val empty = ChatPeekRow(42, "#empty", "Elsewhere", false, null, null, null, null)

    @Test
    fun switchingDropsThePreviousExcerptAndOnlyExplicitOpenNavigatesToTheCanonicalRoom() {
        var requested by mutableStateOf<Long?>(7)
        val firstRows = MutableStateFlow(listOf(first))
        val nextRows = MutableSharedFlow<List<ChatPeekRow>>(replay = 1)
        val opened = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                requested?.let { id ->
                    ChatPeekSheet(
                        bufferId = id,
                        preview = if (id == 7L) firstRows else nextRows,
                        onDismiss = { requested = null },
                        onOpenBuffer = {
                            opened += it
                            requested = null
                        },
                    )
                }
            }
        }
        compose.onNodeWithText("#seven").assertIsDisplayed()
        compose.onNodeWithText("History may be incomplete").assertIsDisplayed()
        compose.onNodeWithText(checkNotNull(first.text), useUnmergedTree = true).assertIsDisplayed().assertHasNoClickAction()
        compose.runOnIdle { requested = 8 }
        compose.onNodeWithText("#seven").assertDoesNotExist()
        compose.onNodeWithText(checkNotNull(first.text), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("chat_peek_open").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(0, firstRows.subscriptionCount.value)
            nextRows.tryEmit(listOf(empty))
        }
        compose.onNodeWithText("#empty").assertIsDisplayed()
        compose.onNodeWithText("Elsewhere").assertIsDisplayed()
        compose.onNodeWithText("No recent messages on this device").assertIsDisplayed()
        compose.onNodeWithText("History may be incomplete").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Long>(), opened) }
        compose.onNodeWithText("Open chat").assertHasClickAction().performClick()
        compose.onNodeWithTag("chat_peek_sheet").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(42L), opened)
            assertEquals(0, nextRows.subscriptionCount.value)
        }
    }

    @Test
    fun replacingThePreviewDuringOpenCancelsNavigationAndDropsTheOldRoom() {
        var requested by mutableStateOf(7L)
        val firstRows = MutableStateFlow(listOf(first))
        val nextRows = MutableStateFlow(listOf(empty))
        val opened = mutableListOf<Long>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                ChatPeekSheet(requested, if (requested == 7L) firstRows else nextRows, {}, { opened += it })
            }
        }
        compose.onNodeWithText("#seven").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("chat_peek_open").performClick()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("chat_peek_open").assertIsNotEnabled()
        compose.onNodeWithTag("chat_peek_dismiss").assertIsNotEnabled()
        compose.runOnIdle { requested = 8L }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText(checkNotNull(first.text), useUnmergedTree = true).assertDoesNotExist()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("#empty").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, firstRows.subscriptionCount.value)
            assertEquals(emptyList<Long>(), opened)
        }
    }

    @Test
    fun dialogBackDismissAndRoomRemovalAllReleaseThePreviewWithoutOpening() {
        var showing by mutableStateOf(true)
        val rows = MutableStateFlow(listOf(first))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                if (showing) ChatPeekSheet(7, rows, { showing = false }, { error("Unexpected navigation") })
            }
        }
        compose.onNodeWithText("#seven").assertIsDisplayed()
        compose.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        compose.onNodeWithTag("chat_peek_sheet").assertDoesNotExist()
        compose.runOnIdle { showing = true }
        compose.onNodeWithText("Dismiss").assertHasClickAction().performClick()
        compose.onNodeWithTag("chat_peek_sheet").assertDoesNotExist()
        compose.runOnIdle { showing = true }
        compose.onNodeWithText("#seven").assertIsDisplayed()
        compose.runOnIdle { rows.value = emptyList() }
        compose.onNodeWithTag("chat_peek_sheet").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(false, showing)
            assertEquals(0, rows.subscriptionCount.value)
        }
    }
}
