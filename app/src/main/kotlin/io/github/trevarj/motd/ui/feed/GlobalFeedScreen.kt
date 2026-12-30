package io.github.trevarj.motd.ui.feed

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.SentimentSatisfiedAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.ActivityReaction
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.SearchHit
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.visibility.ActivityFilter
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.dickord.dickordChannelLabel
import io.github.trevarj.motd.dickord.dickordNickLabel
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.ai.AiTextSheet
import io.github.trevarj.motd.ui.ai.AiTextViewModel
import io.github.trevarj.motd.ui.chat.FoolPlaceholder
import io.github.trevarj.motd.ui.chat.messageContentType
import io.github.trevarj.motd.ui.chat.showsSender
import io.github.trevarj.motd.ui.components.EffectDropdownMenu
import io.github.trevarj.motd.ui.components.EmptyState
import io.github.trevarj.motd.ui.components.LocalSurfaceBackdrop
import io.github.trevarj.motd.ui.components.MessageBubble
import io.github.trevarj.motd.ui.components.PressIconButton
import io.github.trevarj.motd.ui.components.SurfaceBackdropPage
import io.github.trevarj.motd.ui.components.captureSurfaceBackdrop
import io.github.trevarj.motd.ui.components.conversationTag
import io.github.trevarj.motd.ui.components.rememberMessageTimeFormatter
import io.github.trevarj.motd.ui.components.rememberSurfaceBackdropSource
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import io.github.trevarj.motd.ui.components.EffectFloatingActionButton as FloatingActionButton
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private const val ACTIVITY_NAVIGATION_FAB_HOLD_MS = 450
private const val ACTIVITY_NAVIGATION_FAB_SETTLE_MS = 160

/** Read-only merged stream of conversation lines from every channel and DM, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalFeedScreen(
    onBack: () -> Unit = {},
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit = { _, _, _ -> },
    viewModel: GlobalFeedViewModel = hiltViewModel(),
    aiTextViewModel: AiTextViewModel = hiltViewModel(),
    onOpenAiSetup: () -> Unit = {},
) {
    val rows = viewModel.items.collectAsLazyPagingItems()
    val showNetwork by viewModel.showNetwork.collectAsStateWithLifecycle()
    val aiState by aiTextViewModel.state.collectAsStateWithLifecycle()
    val aiLabs by aiTextViewModel.labsState.collectAsStateWithLifecycle()
    val translation by aiTextViewModel.translationState.collectAsStateWithLifecycle()
    val translationAvailable by aiTextViewModel.translationAvailable.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, aiTextViewModel) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) aiTextViewModel.close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            aiTextViewModel.close()
        }
    }
    AiTextSheet(
        aiState,
        aiLabs.readTranslationTarget,
        aiTextViewModel::generate,
        aiTextViewModel::changeAction,
        aiTextViewModel::close,
        onOpenAiSetup,
        translationAvailable = translationAvailable,
        translationSettings = translation,
    )
    val pageBackdrop = rememberSurfaceBackdropSource()
    SurfaceBackdropPage(pageBackdrop) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            topBar = {
                TopAppBar(
                    colors =
                        androidx.compose.material3.TopAppBarDefaults
                            .topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    },
                    title = { Text(stringResource(R.string.feed_title)) },
                )
            },
        ) { padding ->
            GlobalFeedContent(
                rows = rows,
                showNetwork = showNetwork,
                onOpenMessage = onOpenMessage,
                onTranslateMessage =
                    if (translationAvailable) {
                        { message -> aiTextViewModel.openStoredMessage(message.bufferId, message.id) }
                    } else {
                        null
                    },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

/** Read-only stream of mentions, keyword highlights, and reactions, with exact-message jumps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    onBack: () -> Unit = {},
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit = { _, _, _ -> },
    viewModel: ActivityViewModel = hiltViewModel(),
    aiTextViewModel: AiTextViewModel = hiltViewModel(),
    onOpenAiSetup: () -> Unit = {},
) {
    val page = viewModel.page.collectAsStateWithLifecycle().value ?: return
    val showNetwork by viewModel.showNetwork.collectAsStateWithLifecycle()
    val visibilitySpec by viewModel.visibilitySpec.collectAsStateWithLifecycle()
    val aiState by aiTextViewModel.state.collectAsStateWithLifecycle()
    val aiLabs by aiTextViewModel.labsState.collectAsStateWithLifecycle()
    val translation by aiTextViewModel.translationState.collectAsStateWithLifecycle()
    val translationAvailable by aiTextViewModel.translationAvailable.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, aiTextViewModel) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) aiTextViewModel.close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            aiTextViewModel.close()
        }
    }
    AiTextSheet(
        aiState,
        aiLabs.readTranslationTarget,
        aiTextViewModel::generate,
        aiTextViewModel::changeAction,
        aiTextViewModel::close,
        onOpenAiSetup,
        translationAvailable = translationAvailable,
        translationSettings = translation,
    )
    ActivityFeed(
        page = page,
        onFilterSelected = viewModel::selectFilter,
        onHideBotSendersChanged = { viewModel.setHideBotSenders(page.key.filter, it) },
        showNetwork = showNetwork,
        visibilitySpec = visibilitySpec,
        onBack = onBack,
        onOpenMessage = onOpenMessage,
        onTranslateMessage =
            if (translationAvailable) {
                { message -> aiTextViewModel.openStoredMessage(message.bufferId, message.id) }
            } else {
                null
            },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityFeed(
    page: ActivityPage,
    onFilterSelected: (ActivityFilter) -> Unit,
    onHideBotSendersChanged: (Boolean) -> Unit,
    showNetwork: Boolean,
    visibilitySpec: MessageVisibilitySpec,
    onBack: () -> Unit,
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit,
    onTranslateMessage: ((MessageEntity) -> Unit)? = null,
) {
    val rows = page.items.collectAsLazyPagingItems()
    val (filter, hideBotSenders) = page.key
    val listState = key(page.key) { rememberLazyListState() }
    val scope = key(page.key) { rememberCoroutineScope() }
    val landing = remember(rows, listState, visibilitySpec) { ActivityArrowLanding(listState, rows, scope) }
    ReportActivityViewportAtNewest(
        listState = listState,
        onAtNewestChanged = page.reportViewportAtNewest,
    )
    val pageBackdrop = rememberSurfaceBackdropSource()
    SurfaceBackdropPage(pageBackdrop) {
        Scaffold(
            modifier = with(landing) { Modifier.interactions() },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            topBar = {
                TopAppBar(
                    colors =
                        androidx.compose.material3.TopAppBarDefaults
                            .topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    navigationIcon = {
                        IconButton(onClick = {
                            landing.dismiss()
                            onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    title = { Text(stringResource(R.string.activity_title)) },
                    actions = {
                        ActivityFilterMenu(filter, hideBotSenders, onHideBotSendersChanged)
                    },
                )
            },
            floatingActionButton = {
                ActivityNavigationFab(
                    listState = listState,
                    itemCount = rows.itemCount,
                    landing = landing,
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                ActivityFilterChips(filter) {
                    landing.dismiss()
                    onFilterSelected(it)
                }
                GlobalFeedContent(
                    rows = rows,
                    showNetwork = showNetwork,
                    onOpenMessage = onOpenMessage,
                    onInteraction = landing::dismiss,
                    modifier = with(landing) { Modifier.tick() },
                    activityFilter = filter,
                    onShowBots = if (hideBotSenders) ({ onHideBotSendersChanged(false) }) else null,
                    visibilitySpec = visibilitySpec,
                    listState = listState,
                    onTranslateMessage = onTranslateMessage,
                )
            }
        }
    }
}

private val ActivityFilter.label: Int
    get() =
        when (this) {
            ActivityFilter.ALL -> R.string.activity_filter_all
            ActivityFilter.MENTIONS -> R.string.activity_filter_mentions
            ActivityFilter.KEYWORDS -> R.string.activity_filter_keywords
            ActivityFilter.REACTIONS -> R.string.activity_filter_reactions
        }

@Composable
private fun ActivityFilterMenu(
    filter: ActivityFilter,
    hideBots: Boolean,
    onHideBotsChanged: (Boolean) -> Unit,
) {
    var expanded by remember(filter) { mutableStateOf(false) }
    val hiddenDescription = stringResource(R.string.activity_bots_hidden)
    Box {
        PressIconButton(
            onClick = { expanded = true },
            modifier =
                Modifier.testTag("activity_filter_menu").semantics {
                    selected = hideBots
                    if (hideBots) stateDescription = hiddenDescription
                },
        ) { face ->
            BadgedBox(badge = { if (hideBots) Badge(containerColor = MaterialTheme.colorScheme.primary) }) {
                Icon(Icons.Outlined.Tune, stringResource(R.string.search_filter), modifier = face)
            }
        }
        EffectDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 192.dp, max = 320.dp).semantics { testTagsAsResourceId = true },
        ) {
            Text(
                stringResource(R.string.activity_filter_scope, stringResource(filter.label)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("activity_hide_bot_senders")
                        .toggleable(hideBots, role = Role.Checkbox) {
                            expanded = false
                            onHideBotsChanged(it)
                        }.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = hideBots, onCheckedChange = null)
                Text(stringResource(R.string.activity_hide_bot_senders), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun ActivityFilterChips(
    filter: ActivityFilter,
    onFilterSelected: (ActivityFilter) -> Unit,
) {
    var requested by remember { mutableStateOf<ActivityFilter?>(null) }
    val selectedChip = remember { BringIntoViewRequester() }
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val check = remember(filter) { Animatable(if (filter == requested && scale?.scaleFactor != 0f) 0f else 1f) }
    LaunchedEffect(filter) {
        requested = null
        selectedChip.bringIntoView()
        if (check.value < 1f) check.animateTo(1f, MotdMotion.microFadeIn)
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ActivityFilter.entries.forEach { option ->
            val selected = filter == option
            val icon =
                when {
                    selected -> Icons.Filled.Check
                    option == ActivityFilter.REACTIONS -> Icons.Outlined.SentimentSatisfiedAlt
                    else -> null
                }
            FilterChip(
                selected = selected,
                onClick = {
                    if (!selected) requested = option
                    onFilterSelected(option)
                },
                label = { Text(stringResource(option.label)) },
                leadingIcon =
                    if (icon == null) {
                        null
                    } else {
                        {
                            Icon(
                                icon,
                                contentDescription = null,
                                modifier =
                                    Modifier.size(FilterChipDefaults.IconSize).graphicsLayer {
                                        val remaining = if (selected && scale?.scaleFactor != 0f) 1f - check.value else 0f
                                        rotationZ = -24f * remaining
                                        scaleX = 1f - 0.25f * remaining
                                        scaleY = scaleX
                                    },
                            )
                        }
                    },
                modifier =
                    Modifier
                        .testTag("activity_filter_${option.name.lowercase()}")
                        .then(if (selected) Modifier.bringIntoViewRequester(selectedChip) else Modifier),
            )
        }
    }
}

/**
 * A refresh can temporarily clear a LazyColumn's layout. Ignore that empty layout so the last
 * real viewport remains authoritative until Paging presents rows again.
 */
@Composable
internal fun ReportActivityViewportAtNewest(
    listState: LazyListState,
    onAtNewestChanged: (Boolean) -> Unit,
) {
    val latestCallback by rememberUpdatedState(onAtNewestChanged)
    androidx.compose.runtime.LaunchedEffect(listState) {
        snapshotFlow {
            if (listState.layoutInfo.totalItemsCount == 0) {
                null
            } else {
                !listState.canScrollBackward
            }
        }.filterNotNull()
            .distinctUntilChanged()
            .collect(latestCallback)
    }
}

@Composable
internal fun GlobalFeedContent(
    rows: LazyPagingItems<SearchHit>,
    showNetwork: Boolean,
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit,
    modifier: Modifier = Modifier,
    activityFilter: ActivityFilter? = null,
    onShowBots: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    onTranslateMessage: ((MessageEntity) -> Unit)? = null,
    visibilitySpec: MessageVisibilitySpec = MessageVisibilitySpec(),
    onInteraction: (() -> Unit)? = null,
) {
    val refresh = rows.loadState.refresh
    when {
        // Error state only when nothing is on screen; loaded lines survive a failed refresh.
        refresh is LoadState.Error && rows.itemCount == 0 -> {
            EmptyState(
                icon = Icons.Outlined.CloudOff,
                title = stringResource(if (activityFilter == null) R.string.feed_error_title else R.string.activity_error_title),
                message = stringResource(R.string.feed_error_message),
                modifier = modifier,
                actionLabel = stringResource(R.string.feed_retry),
                onAction = rows::retry,
            )
        }

        // NotLoading, so the empty state never flashes over an arriving first page.
        rows.itemCount == 0 && refresh is LoadState.NotLoading -> {
            val title =
                when {
                    onShowBots != null -> R.string.activity_filtered_empty
                    activityFilter == null -> R.string.feed_empty_title
                    activityFilter == ActivityFilter.ALL -> R.string.activity_empty
                    activityFilter == ActivityFilter.MENTIONS -> R.string.activity_mentions_empty
                    activityFilter == ActivityFilter.KEYWORDS -> R.string.activity_keywords_empty
                    else -> R.string.activity_reactions_empty
                }
            val message =
                when {
                    onShowBots != null -> R.string.activity_bots_hidden
                    activityFilter == null -> R.string.feed_empty_message
                    activityFilter == ActivityFilter.ALL -> R.string.activity_all_empty_message
                    activityFilter == ActivityFilter.REACTIONS -> R.string.activity_reactions_empty_message
                    else -> R.string.activity_empty_message
                }
            EmptyState(
                icon =
                    when (activityFilter) {
                        null -> Icons.Outlined.DynamicFeed
                        ActivityFilter.REACTIONS -> Icons.Outlined.SentimentSatisfiedAlt
                        else -> Icons.Outlined.Bolt
                    },
                title = stringResource(title),
                message = stringResource(message),
                modifier = modifier,
                actionLabel = if (onShowBots != null) stringResource(R.string.activity_show_bots) else null,
                onAction = onShowBots,
                ghostRows = true,
            )
        }

        else -> {
            GlobalFeedList(
                rows = rows,
                showNetwork = showNetwork,
                onOpenMessage = onOpenMessage,
                modifier = modifier,
                activity = activityFilter != null,
                listState = listState,
                onTranslateMessage = onTranslateMessage,
                visibilitySpec = visibilitySpec,
                onInteraction = onInteraction,
            )
        }
    }
}

@Composable
private fun GlobalFeedList(
    rows: LazyPagingItems<SearchHit>,
    showNetwork: Boolean,
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit,
    modifier: Modifier = Modifier,
    activity: Boolean,
    listState: LazyListState,
    onTranslateMessage: ((MessageEntity) -> Unit)? = null,
    visibilitySpec: MessageVisibilitySpec = MessageVisibilitySpec(),
    onInteraction: (() -> Unit)?,
) {
    // One list-scoped formatter: MessageBubble's per-row fallback ignores the app's timestamp
    // preference.
    val formatTime = rememberMessageTimeFormatter()
    if (activity) {
        // Re-pin before measurement can retain the displaced key, but never disturb a parked viewport.
        val topKey =
            rows.itemSnapshotList.items
                .firstOrNull()
                ?.feedItemKey
        val previousTop = remember(listState) { ActivityTopItemTracker(topKey) }
        if (topKey != previousTop.key) {
            val repin =
                Snapshot.withoutReadObservation {
                    topKey != null && previousTop.key != null && !listState.canScrollBackward && !listState.isScrollInProgress
                }
            previousTop.key = topKey
            if (repin) listState.requestScrollToItem(0)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().then(LocalSurfaceBackdrop.current?.let { Modifier.captureSurfaceBackdrop(it) } ?: Modifier).testTag(if (activity) "activity_list" else "feed_list"),
    ) {
        items(
            count = rows.itemCount,
            key = rows.itemKey { it.feedItemKey },
            contentType =
                rows.itemContentType {
                    if (it.activityReaction != null) "activity_reaction" else messageContentType(it.message, collapseSystemEvents = false)
                },
        ) { index ->
            rows[index]?.let { row ->
                GlobalFeedLineRow(
                    row = row,
                    // Newest first, so the row above is newer. peek, not get: get would report a
                    // second viewport hint.
                    newer = if (!activity && index > 0) rows.peek(index - 1) else null,
                    showNetwork = showNetwork,
                    formatTime = formatTime,
                    onOpenMessage = onOpenMessage,
                    activity = activity,
                    onTranslateMessage = onTranslateMessage,
                    visibilitySpec = visibilitySpec,
                    onInteraction = onInteraction,
                )
            }
        }
    }
}

private class ActivityTopItemTracker(
    var key: Any?,
)

// Message keys are Longs; reaction keys are namespaced strings, both saveable by Compose.
internal val SearchHit.feedItemKey: Any
    get() = activityReaction?.let { "reaction:${it.id}" } ?: message.id

/** Adjacent-activity navigation. Holding Up returns to the newest event. */
@Composable
private fun ActivityNavigationFab(
    listState: LazyListState,
    itemCount: Int,
    landing: ActivityArrowLanding,
) {
    val canScrollUp by remember(listState) { derivedStateOf { listState.canScrollBackward } }
    val canScrollDown by remember(listState) { derivedStateOf { listState.canScrollForward } }
    if (itemCount == 0 || (!canScrollUp && !canScrollDown)) return

    Column(
        modifier = Modifier.testTag("activity_navigation_fab"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (canScrollUp) {
            ActivityNavigationFabButton(
                icon = {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.mentions_scroll_up),
                    )
                },
                onClick = { landing.step(-1) },
                onLongClick = landing::newest,
                modifier = Modifier.testTag("activity_navigation_up"),
            )
        }
        if (canScrollDown) {
            FloatingActionButton(
                onClick = { landing.step(1) },
                modifier = Modifier.testTag("activity_navigation_down"),
            ) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.mentions_scroll_down))
            }
        }
    }
}

@Composable
private fun ActivityNavigationFabButton(
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLongClick by rememberUpdatedState(onLongClick)
    val jumpToTopLabel = stringResource(R.string.activity_jump_to_top)
    val holdProgress = remember { Animatable(0f) }
    val ringColor = MaterialTheme.colorScheme.onPrimaryContainer

    fun settle() {
        scope.launch {
            holdProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = ACTIVITY_NAVIGATION_FAB_SETTLE_MS, easing = FastOutSlowInEasing),
            )
        }
    }

    FloatingActionButton(
        onClick = latestOnClick,
        modifier =
            modifier
                .semantics {
                    onLongClick(label = jumpToTopLabel) {
                        latestOnLongClick()
                        true
                    }
                }.pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val holdJob =
                            scope.launch {
                                holdProgress.snapTo(0f)
                                holdProgress.animateTo(
                                    1f,
                                    tween(durationMillis = ACTIVITY_NAVIGATION_FAB_HOLD_MS, easing = LinearEasing),
                                )
                            }
                        val releaseResult =
                            withTimeoutOrNull(ACTIVITY_NAVIGATION_FAB_HOLD_MS.toLong()) {
                                Result.success(waitForUpOrCancellation(PointerEventPass.Initial))
                            }
                        holdJob.cancel()
                        when {
                            releaseResult == null -> {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                settle()
                                latestOnLongClick()
                                waitForUpOrCancellation(PointerEventPass.Initial)?.consume()
                            }

                            releaseResult.getOrNull() != null -> {
                                releaseResult.getOrNull()?.consume()
                                settle()
                                latestOnClick()
                            }

                            else -> {
                                settle()
                            }
                        }
                    }
                }.drawWithContent {
                    drawContent()
                    val progress = holdProgress.value
                    if (progress > 0f) {
                        val stroke = 3.dp.toPx()
                        val inset = stroke / 2 + 2.dp.toPx()
                        val diameter = minOf(size.width, size.height) - inset * 2
                        if (diameter > 0f) {
                            drawArc(
                                color = ringColor.copy(alpha = 0.22f * (progress * 4f).coerceAtMost(1f)),
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                                size = Size(diameter, diameter),
                                style =
                                    androidx.compose.ui.graphics.drawscope
                                        .Stroke(width = stroke),
                            )
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = 360f * progress,
                                useCenter = false,
                                topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f),
                                size = Size(diameter, diameter),
                                style =
                                    androidx.compose.ui.graphics.drawscope
                                        .Stroke(width = stroke),
                            )
                        }
                    }
                },
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        icon()
    }
}

@Composable
private fun GlobalFeedLineRow(
    row: SearchHit,
    newer: SearchHit?,
    showNetwork: Boolean,
    formatTime: (Long) -> String,
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit,
    activity: Boolean,
    onTranslateMessage: ((MessageEntity) -> Unit)? = null,
    visibilitySpec: MessageVisibilitySpec,
    onInteraction: (() -> Unit)?,
) {
    val message = row.message
    val open = {
        onInteraction?.invoke()
        onOpenMessage(message.bufferId, message.id, message.serverTime)
    }
    // Rows arrive from many networks: each carries its own advertised casemap/chantypes, so mention
    // detection is decided per row rather than from one screen-wide default.
    val identityRules =
        remember(row.caseMapping, row.chanTypes) {
            IrcIdentityRules.from(row.caseMapping, row.chanTypes)
        }
    val policy = remember(visibilitySpec, identityRules, row.networkId) { MessageVisibilityPolicy(visibilitySpec, identityRules, row.networkId) }
    val reaction = row.activityReaction
    if (reaction != null) {
        val foolMode = policy.foolPreferences(reaction.account, identityRules.normalize(reaction.sender))?.visibility
        if (foolMode != FoolsMode.HIDE) {
            ActivityReactionRow(row, reaction, showNetwork, formatTime, foolMode, onInteraction, open)
        }
        return
    }
    val foolMode = if (activity) policy.foolPreferences(message)?.visibility else null
    if (foolMode != null && !policy.mentionAttention(message, row.bufferType == BufferType.QUERY)) return
    val dickordEnabled = LocalDickordLabsEnabled.current
    val displaySender = dickordNickLabel(message.sender, dickordEnabled)
    val newerMessage = newer?.message
    // Activity skips intervening chat lines, so each row needs its own conversation label.
    val sameBuffer = !activity && newerMessage?.bufferId == message.bufferId
    // Headers are drawn above the bubble, so both are decided against the newer row above.
    // showsSender takes the older of the pair — true means this row opens the group.
    val showSender = newerMessage == null || !sameBuffer || showsSender(newerMessage, message, LocalSpacing.current.compact)
    Column(modifier = Modifier.fillMaxWidth().testTag("${if (activity) "activity" else "feed"}_row_${message.id}")) {
        if (!sameBuffer) {
            Text(
                text =
                    conversationTag(
                        dickordChannelLabel(row.bufferDisplayName, dickordEnabled),
                        row.networkName,
                        showNetwork,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
        }
        if (foolMode == FoolsMode.COLLAPSE) {
            FoolPlaceholder(sender = displaySender, onExpand = open)
            return@Column
        }
        val revealed = remember(message.id, foolMode) { androidx.compose.runtime.mutableStateOf(false) }
        io.github.trevarj.motd.ui.components.FoolMessageScope(
            concealed = foolMode == FoolsMode.BLUR && !revealed.value,
            onReveal = {
                onInteraction?.invoke()
                revealed.value = true
            },
            tag = "activity_fool_reveal_${message.id}",
        ) {
            MessageBubble(
                sender = message.sender,
                displaySender = displaySender,
                senderAccount = message.senderAccount,
                // Same rule as MessageList: the stored IRC-formatted body wins when there is one.
                text = message.ircFormattedText ?: message.text,
                timeMs = message.serverTime,
                isSelf = message.isSelf,
                kind = message.kind,
                showSender = showSender,
                isBot = message.isBot,
                hasMention = message.hasMention,
                highlightNick = message.highlightNick,
                highlightCaseMapping = message.highlightCaseMapping,
                dimmed = foolMode == FoolsMode.DIMMED,
                // The contentType pool already splits SELF_FAILED out; the row must render it too.
                failed = message.failed,
                pending = message.pendingLabel != null,
                networkId = row.networkId,
                identityRules = identityRules,
                formattedTime = remember(message.serverTime, formatTime) { formatTime(message.serverTime) },
                onClick = open,
                onClickLabel = stringResource(if (activity) R.string.activity_open_message else R.string.feed_open_message),
                onLongPress = {
                    onInteraction?.invoke()
                    onTranslateMessage?.invoke(message)
                },
                onLongPressLabel = onTranslateMessage?.let { stringResource(R.string.ai_text_translate_message) },
            )
        }
    }
}

@Composable
private fun ActivityReactionRow(
    row: SearchHit,
    reaction: ActivityReaction,
    showNetwork: Boolean,
    formatTime: (Long) -> String,
    foolMode: FoolsMode?,
    onInteraction: (() -> Unit)?,
    onOpenMessage: () -> Unit,
) {
    val dickordEnabled = LocalDickordLabsEnabled.current
    val sender = dickordNickLabel(reaction.sender, dickordEnabled)
    val conversation = conversationTag(dickordChannelLabel(row.bufferDisplayName, dickordEnabled), row.networkName, showNetwork)
    val time = remember(reaction.at, formatTime) { formatTime(reaction.at) }
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val revealed = if (foolMode == FoolsMode.BLUR) remember(reaction.id) { mutableStateOf(false) } else null
    val concealed = revealed?.value == false
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("activity_reaction_${reaction.id}")
                .clickable(
                    onClickLabel =
                        stringResource(if (concealed) R.string.activity_reaction_reveal else R.string.activity_open_reacted_message),
                    role = Role.Button,
                    onClick = {
                        if (revealed != null && !revealed.value) {
                            onInteraction?.invoke()
                            revealed.value = true
                        } else {
                            onOpenMessage()
                        }
                    },
                ).alpha(if (foolMode == FoolsMode.DIMMED) 0.7f else 1f)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = conversation,
            style = typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = time,
            style = typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text =
                when {
                    foolMode == FoolsMode.COLLAPSE -> stringResource(R.string.chat_fool_hidden, sender)
                    concealed -> stringResource(R.string.activity_reaction_concealed_summary, sender)
                    else -> stringResource(R.string.activity_reaction_summary, sender, reaction.emoji)
                },
            style = typography.labelMedium,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (foolMode != FoolsMode.COLLAPSE) {
            val preview =
                if (concealed) {
                    stringResource(R.string.activity_reaction_preview_hidden)
                } else {
                    val body = row.message.ircFormattedText ?: row.message.text
                    remember(body) { plainIrcText(body) }
                }
            Text(
                text = preview,
                style = typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
