package io.github.trevarj.motd.ui.search

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.SearchHit
import io.github.trevarj.motd.irc.ext.SearchResultKind
import io.github.trevarj.motd.ui.chat.ChatReturnAnchor
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class SearchReturnBookmarkUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule
    val compose =
        createComposeRule(
            effectContext =
                object : MotionDurationScale {
                    override val scaleFactor = 0f
                },
        )

    private val page = MutableStateFlow(SearchUiState())
    private lateinit var nav: NavHostController
    private val notch get() = compose.onNodeWithTag("search_return_bookmark", useUnmergedTree = true)

    private fun search(state: SearchUiState) {
        page.value = state
        val bookmarks = SearchBookmarks()
        compose.setContent {
            MotdTheme {
                CompositionLocalProvider(LocalSearchBookmarks provides bookmarks, LocalLayoutDirection provides LayoutDirection.Rtl) {
                    nav = rememberNavController()
                    NavHost(nav, startDestination = "results") {
                        composable("results") { entry ->
                            val results by page.collectAsState()
                            SearchContent(
                                state = results,
                                onQueryChange = { error("Unexpected query edit: $it") },
                                onScopeChange = {},
                                onBack = {},
                                onOpenHit = { hit ->
                                    val message = hit.message
                                    bookmarks.openChat(nav, entry, ChatRoute(message.bufferId, message.msgid, message.serverTime, message.id), page)
                                },
                                onOpenServerHit = { bookmarks.openChat(nav, entry, ChatRoute(it.bufferId, it.msgid, it.serverTime), page) },
                            )
                        }
                        composable<ChatRoute> { entry -> Text("chat:${entry.toRoute<ChatRoute>().jumpToEventId}") }
                    }
                }
            }
        }
        notch.assertDoesNotExist()
    }

    @Test
    fun onlyLocalHitsInTheLaunchingRoomInheritReadingGeometry() {
        search(SearchUiState())
        val source = compose.runOnIdle { checkNotNull(nav.currentBackStackEntry) }
        val anchor = ChatReturnAnchor(roomId = 1, eventId = 77, offset = 19)
        compose.runOnIdle {
            source.searchOrigin = anchor
            nav.openLocalSearchHit(source, ChatRoute(1, jumpToEventId = 9))
            assertEquals(anchor, nav.currentBackStackEntry?.searchOrigin)
            nav.openLocalSearchHit(source, ChatRoute(2, jumpToEventId = 5))
            assertEquals(9L, nav.currentBackStackEntry?.toRoute<ChatRoute>()?.jumpToEventId)
            nav.popBackStack()
        }
        compose.runOnIdle {
            nav.openLocalSearchHit(source, ChatRoute(2, jumpToEventId = 5))
            assertNull(nav.currentBackStackEntry?.searchOrigin)
            nav.popBackStack()
        }
        compose.runOnIdle {
            nav.openLocalSearchHit(source, ChatRoute(1, jumpToMsgid = "server-hit"))
            assertNull(nav.currentBackStackEntry?.searchOrigin)
        }
    }

    @Test
    @Config(sdk = [34])
    fun backMarksOnlyTheOpenedLocalEventWithoutMovingItAndScrollingCancelsIt() {
        val hits =
            (1L..40L).map { id ->
                SearchHit(
                    message = MessageEntity(id = id, bufferId = 1, serverTime = 1000, sender = "alice", kind = MessageKind.PRIVMSG, text = "repeat", dedupKey = "row$id"),
                    bufferDisplayName = "#room",
                    networkName = "network",
                    bufferType = BufferType.CHANNEL,
                    networkId = 1,
                )
            }
        val group = SearchGroup(1, "#room", "network", BufferType.CHANNEL, 1, null, hits)
        search(SearchUiState(rawQuery = "repeat", groups = listOf(group)))
        val field = compose.onNodeWithTag("search_field")
        field.assertIsFocused()
        val row = compose.onNodeWithTag("search_result_2")
        val before = row.fetchSemanticsNode().boundsInRoot
        row.performClick()
        compose.onNodeWithText("chat:2").assertIsDisplayed()
        compose.runOnIdle {
            val rebuilt = group.copy(hits = hits.map { it.copy() })
            page.value = page.value.copy(groups = listOf(rebuilt), serverSearchAvailable = true)
        }
        compose.runOnIdle { nav.popBackStack() }
        field.assertIsNotFocused()
        field.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(2, 2, false)) }
        val mark = notch.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(before, row.fetchSemanticsNode().boundsInRoot)
        assertTrue(mark.center.y in before.top..before.bottom && mark.center.x < before.left)
        val list = compose.onNodeWithTag("search_results")
        list.performScrollToIndex(30)
        list.performScrollToIndex(0)
        notch.assertDoesNotExist()
        row.performClick()
        compose.onNodeWithText("chat:2").assertIsDisplayed()
        compose.runOnIdle {
            val incoming = hits.last().let { it.copy(message = it.message.copy(id = 41, dedupKey = "row41")) }
            page.value = page.value.copy(groups = listOf(group.copy(hits = hits + incoming)))
        }
        compose.runOnIdle { nav.popBackStack() }
        row.assertIsDisplayed()
        notch.assertDoesNotExist()
        compose.runOnIdle { nav.navigate(ChatRoute(1, jumpToEventId = 2)) }
        compose.onNodeWithText("chat:2").assertIsDisplayed()
        compose.runOnIdle { nav.popBackStack() }
        row.assertIsDisplayed()
        notch.assertDoesNotExist()
    }

    @Test
    fun serverReturnUsesGenerationAndIndexNotTheRepeatedTimestamp() {
        val hit = ServerHitUi(1, "alice", "repeat", SearchResultKind.PRIVMSG, 1234, null)
        val results = ServerSearchState.Results(listOf(hit, hit), false, 1, networkId = 1)
        search(SearchUiState(rawQuery = "repeat", scope = SearchScope.SERVER, server = results))

        fun awaitResumed(matches: (NavBackStackEntry) -> Boolean) {
            compose.waitUntil {
                compose.runOnUiThread {
                    nav.currentBackStackEntry?.let { matches(it) && it.lifecycle.currentState == Lifecycle.State.RESUMED } == true
                }
            }
        }

        val origin = compose.runOnIdle { nav.currentBackStackEntry!! }
        val second = compose.onAllNodesWithTag("search_result_1234")[1]
        second.performClick()
        awaitResumed { it.destination.hasRoute<ChatRoute>() }
        compose.onNodeWithText("chat:null").assertIsDisplayed()
        compose.runOnIdle { nav.popBackStack() }
        awaitResumed { it === origin }
        val mark = notch.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row = second.fetchSemanticsNode().boundsInRoot
        assertTrue(mark.center.y in row.top..row.bottom)
        second.performTouchInput { down(center) }
        notch.assertDoesNotExist()
        second.performTouchInput { up() }
        awaitResumed { it.destination.hasRoute<ChatRoute>() }
        compose.onNodeWithText("chat:null").assertIsDisplayed()
        compose.runOnIdle { page.value = page.value.copy(server = results.copy(generation = 2)) }
        compose.runOnIdle { nav.popBackStack() }
        awaitResumed { it === origin }
        second.assertIsDisplayed()
        notch.assertDoesNotExist()
        compose.runOnIdle { page.value = page.value.copy(server = results) }
        notch.assertDoesNotExist()
    }
}
