package io.github.trevarj.motd.ui.search

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import io.github.trevarj.motd.ui.chat.ChatReturnAnchor
import io.github.trevarj.motd.ui.nav.ChatRoute
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal sealed interface SearchHitKey {
    val listKey: Any

    data class Local(
        val eventId: Long,
    ) : SearchHitKey {
        override val listKey get() = eventId
    }

    data class Server(
        val generation: Long,
        val index: Int,
    ) : SearchHitKey {
        override val listKey = "server-search:$generation:$index"
    }
}

internal class SearchBookmark(
    val key: SearchHitKey,
    private val page: SearchUiState,
) {
    fun matches(state: SearchUiState): Boolean =
        page.rawQuery == state.rawQuery && page.scope == state.scope && page.dates == state.dates &&
            page.contentKind == state.contentKind && page.visibility == state.visibility &&
            when (key) {
                is SearchHitKey.Local -> page.groups == state.groups
                is SearchHitKey.Server -> (state.server as? ServerSearchState.Results)?.generation == key.generation
            }
}

// The search destination and each opened hit have separate visit owners. Transfer only
// event geometry, not a room-wide scroll park, and only to a local hit in the originating room.
private const val SEARCH_ORIGIN = "chat_search_origin"

internal var NavBackStackEntry.searchOrigin: ChatReturnAnchor?
    get() = savedStateHandle.get<LongArray>(SEARCH_ORIGIN)?.let { ChatReturnAnchor(it[0], it[1], it[2].toInt()) }
    set(value) {
        if (value == null) {
            savedStateHandle.remove<LongArray>(SEARCH_ORIGIN)
        } else {
            savedStateHandle[SEARCH_ORIGIN] = longArrayOf(value.roomId, value.eventId, value.offset.toLong())
        }
    }

internal fun NavController.openLocalSearchHit(
    source: NavBackStackEntry,
    route: ChatRoute,
) {
    if (currentBackStackEntry !== source) return
    val origin = source.searchOrigin?.takeIf { route.jumpToEventId != null && route.bufferId == it.roomId }
    navigate(route)
    if (origin != null) currentBackStackEntry?.searchOrigin = origin
}

internal val LocalSearchBookmarks = staticCompositionLocalOf<SearchBookmarks?> { null }

internal class SearchBookmarks {
    var opening: SearchBookmark? = null
    var returned by mutableStateOf<SearchBookmark?>(null)
        private set

    fun dismiss() {
        returned = null
        opening = null
    }

    fun openChat(
        nav: NavController,
        origin: NavBackStackEntry,
        route: ChatRoute,
        state: StateFlow<SearchUiState>,
    ) {
        val hit = opening
        dismiss()
        if (nav.currentBackStackEntry !== origin || hit?.matches(state.value) == false) return
        nav.openLocalSearchHit(origin, route)
        if (hit == null) return
        val chat = nav.currentBackStackEntry ?: return
        origin.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val (next, page) =
                combine(nav.currentBackStackEntryFlow, state) { destination, results -> destination to results }
                    .first { (destination, results) -> destination !== chat || !hit.matches(results) }
            if (next === origin && hit.matches(page) && hit.matches(state.value)) returned = hit
        }
    }
}

@Composable
internal fun SearchScreen(
    nav: NavController,
    entry: NavBackStackEntry,
    bufferId: Long?,
    onOpenAiSetup: () -> Unit,
) {
    val model: SearchViewModel = hiltViewModel(entry)
    CompositionLocalProvider(LocalSearchBookmarks provides model.bookmarks) {
        SearchScreen(
            viewModel = model,
            bufferId = bufferId,
            onBack = { nav.popBackStack() },
            onOpenAiSetup = onOpenAiSetup,
            onOpenHit = { buffer, msgid, time, event -> model.bookmarks.openChat(nav, entry, ChatRoute(buffer, msgid, time, event), model.state) },
        )
    }
}

internal fun Modifier.dismissSearchBookmark(bookmarks: SearchBookmarks?): Modifier =
    if (bookmarks == null) {
        this
    } else {
        onPreviewKeyEvent {
            bookmarks.dismiss()
            false
        }.pointerInput(bookmarks) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                bookmarks.dismiss()
            }
        }
    }

@Composable
internal fun SearchHitList(
    bookmark: SearchBookmark?,
    content: LazyListScope.(SearchHitKey?) -> Unit,
) {
    val list = rememberLazyListState()
    val bookmarks = LocalSearchBookmarks.current
    var visible by remember(bookmark) { mutableStateOf(false) }
    LaunchedEffect(bookmark, list) {
        if (bookmark == null) return@LaunchedEffect
        var initialPosition: Pair<Int, Int>? = null
        snapshotFlow {
            val info = list.layoutInfo
            if (info.totalItemsCount == 0) return@snapshotFlow null
            val items = info.visibleItemsInfo
            val top = items.firstOrNull { (it.key as? String)?.startsWith("h-") == true && it.offset <= info.viewportStartOffset }
            val start = top?.let { it.offset + it.size } ?: info.viewportStartOffset
            if (!list.isScrollInProgress && items.any { it.key == bookmark.key.listKey && it.offset + it.size > start && it.offset < info.viewportEndOffset }) {
                list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
            } else {
                -1 to 0
            }
        }.collect { position ->
            if (position != null) {
                if (initialPosition == null) initialPosition = position
                visible = position.first >= 0 && position == initialPosition
                if (!visible && bookmarks?.returned === bookmark) bookmarks?.dismiss()
            }
        }
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("search_results")) { content(if (visible) bookmark?.key else null) }
}

@Composable
internal fun SearchBookmarkRow(
    marked: Boolean,
    content: @Composable () -> Unit,
) {
    Box {
        content()
        if (marked) {
            val animate = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
            val travel = remember { Animatable(if (animate) 3f else 0f) }
            LaunchedEffect(travel) { if (animate) travel.animateTo(0f, tween(120)) }
            val color = MaterialTheme.colorScheme.primary
            Spacer(
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset { IntOffset(travel.value.dp.roundToPx(), 0) }
                    .size(12.dp)
                    .testTag("search_return_bookmark")
                    .drawWithCache {
                        val notch =
                            Path().apply {
                                moveTo(size.width * 0.25f, 0f)
                                lineTo(size.width * 0.75f, 0f)
                                lineTo(size.width * 0.75f, size.height)
                                lineTo(size.width * 0.5f, size.height * 0.75f)
                                lineTo(size.width * 0.25f, size.height)
                                close()
                            }
                        onDrawBehind { drawPath(notch, color) }
                    },
            )
        }
    }
}
