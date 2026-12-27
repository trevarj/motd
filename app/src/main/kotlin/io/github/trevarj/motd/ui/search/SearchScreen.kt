package io.github.trevarj.motd.ui.search

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.data.CalendarDays
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.SearchHit
import io.github.trevarj.motd.data.repo.LocalSearchFilters
import io.github.trevarj.motd.data.repo.SearchCoverage
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.dickord.dickordChannelLabel
import io.github.trevarj.motd.dickord.dickordNickLabel
import io.github.trevarj.motd.search.SearchContentKind
import io.github.trevarj.motd.search.SearchContentMatch
import io.github.trevarj.motd.ui.ai.AiTextSheet
import io.github.trevarj.motd.ui.ai.AiTextSource
import io.github.trevarj.motd.ui.ai.AiTextViewModel
import io.github.trevarj.motd.ui.ai.source
import io.github.trevarj.motd.ui.chat.ConversationLinkThumbnail
import io.github.trevarj.motd.ui.chat.GalleryKind
import io.github.trevarj.motd.ui.chatlist.rememberRelativeChatTimeFormatter
import io.github.trevarj.motd.ui.components.Avatar
import io.github.trevarj.motd.ui.components.EmptyState
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.components.NetworkChip
import io.github.trevarj.motd.ui.settings.revealUtilityPane
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.readableFilledTextFieldColors
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.readingInk
import java.time.ZoneId
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.components.EmojiTextField as TextField
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal fun SearchUiState.serverTranslationBody(key: String): String? {
    val results = server as? ServerSearchState.Results ?: return null
    return results.hits
        .withIndex()
        .firstOrNull {
            key == "server-search:${results.generation}:${it.index}"
        }?.value
        ?.text
}

/** Stateful entry: wires the ViewModel, applies the nav buffer scope, drives navigation. */
@Composable
fun SearchScreen(
    bufferId: Long? = null,
    onBack: () -> Unit = {},
    // Legacy plain-open (bufferId only). Kept until R3 rewires NavGraph to onOpenHit; onOpenHit
    // defaults to delegating here so the current NavGraph call site stays source-compatible.
    onOpenBuffer: (Long) -> Unit = {},
    // Deep-jump carries canonical local identity so msgidless repeated events remain exact. A
    // server hit has no local row at all, so eventId is nullable and null for those.
    onOpenHit: (bufferId: Long, msgid: String?, serverTime: Long, eventId: Long?) -> Unit =
        { b, _, _, _ -> onOpenBuffer(b) },
    viewModel: SearchViewModel = hiltViewModel(),
    aiTextViewModel: AiTextViewModel = hiltViewModel(),
    onOpenAiSetup: () -> Unit = {},
) {
    LaunchedEffect(bufferId) { viewModel.init(bufferId) }
    val context = LocalContext.current
    LifecycleResumeEffect(context, viewModel) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) = viewModel.onTimeZoneChanged(ZoneId.systemDefault())
            }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        viewModel.onTimeZoneChanged(ZoneId.systemDefault())
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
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
    LaunchedEffect(state.rawQuery, state.scope, state.server, state.groups, aiState.source()) {
        val stored = aiState.source() as? AiTextSource.StoredMessage
        if (stored != null && state.groups.none { group -> group.hits.any { it.message.id == stored.eventId } }) {
            aiTextViewModel.close()
            return@LaunchedEffect
        }
        val selected = aiState.source() as? AiTextSource.TransientMessage ?: return@LaunchedEffect
        aiTextViewModel.updateTransientMessage(selected.key, state.serverTranslationBody(selected.key))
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

    SearchContent(
        state = state,
        onQueryChange = {
            aiTextViewModel.close()
            viewModel.onQueryChange(it)
        },
        onScopeChange = {
            aiTextViewModel.close()
            viewModel.onScopeChange(it)
        },
        onFiltersChange = { query, dates, kind ->
            aiTextViewModel.close()
            viewModel.onFiltersChange(query, dates, kind)
        },
        showImages = state.contentKind == SearchContentKind.IMAGES && viewModel.showImages.collectAsStateWithLifecycle(initialValue = false).value,
        onServerSearchSubmit = {
            aiTextViewModel.close()
            viewModel.onServerSearchSubmit()
        },
        onBack = onBack,
        onOpenHit = { hit ->
            onOpenHit(
                hit.message.bufferId,
                hit.message.msgid,
                hit.message.serverTime,
                hit.message.id,
            )
        },
        onOpenServerHit = { hit -> onOpenHit(hit.bufferId, hit.msgid, hit.serverTime, null) },
        // A name match carries no message target — same "open the buffer, no jump" shape as a
        // server hit missing both a time and an id would need, just without that ever happening.
        onOpenBufferMatch = { bufferId -> onOpenHit(bufferId, null, 0L, null) },
        onBufferMatchesExpandedChange = viewModel::setBufferMatchesExpanded,
        onTranslateLocalHit =
            if (translationAvailable) {
                { hit -> aiTextViewModel.openStoredMessage(hit.message.bufferId, hit.message.id) }
            } else {
                null
            },
        onTranslateServerHit =
            if (translationAvailable) {
                { hit, generation, index ->
                    aiTextViewModel.openTransientMessage(
                        AiTextSource.TransientMessage("server-search:$generation:$index", hit.text, hit.bufferId, hit.msgid),
                    )
                }
            } else {
                null
            },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchContent(
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onScopeChange: (SearchScope) -> Unit,
    onBack: () -> Unit,
    onOpenHit: (SearchHit) -> Unit,
    onServerSearchSubmit: () -> Unit = {},
    onOpenServerHit: (ServerHitUi) -> Unit = {},
    onOpenBufferMatch: (Long) -> Unit = {},
    onTranslateLocalHit: ((SearchHit) -> Unit)? = null,
    onTranslateServerHit: ((ServerHitUi, Long, Int) -> Unit)? = null,
    onBufferMatchesExpandedChange: (Boolean) -> Unit = {},
    onFiltersChange: (String, CalendarDays, SearchContentKind?) -> Unit = { _, _, _ -> },
    showImages: Boolean = false,
) {
    val bookmarks = LocalSearchBookmarks.current
    DisposableEffect(bookmarks) { onDispose { bookmarks?.dismiss() } }
    val focusRequester = remember { FocusRequester() }
    var requestedInitialFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!requestedInitialFocus) {
            focusRequester.requestFocus()
            requestedInitialFocus = true
        }
    }

    // Visible query lives in local IME state so the cursor/selection is preserved and keystrokes
    // aren't dropped waiting on the async DB round-trip. Seeded once from the incoming state (e.g. a
    // pre-scoped query); the ViewModel remains the source of RESULTS only, not the field's value.
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.rawQuery))
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val setMatchesExpanded by rememberUpdatedState(onBufferMatchesExpandedChange)
    var matchesSheetOpen by remember(state.rawQuery, state.scope) { mutableStateOf(false) }
    var filterHelpOpen by rememberSaveable { mutableStateOf(false) }
    var requestedScope by remember(state.hasBufferScope, state.serverSearchAvailable) { mutableStateOf<SearchScope?>(null) }

    fun closeMatchesSheet() {
        if (!matchesSheetOpen) return
        matchesSheetOpen = false
        setMatchesExpanded(false)
    }

    fun changeScope(scope: SearchScope) {
        requestedScope = scope
        if (scope != state.scope) closeMatchesSheet()
        bookmarks?.dismiss()
        onScopeChange(scope)
    }

    fun applyFilters(
        query: String,
        dates: CalendarDays,
        kind: SearchContentKind?,
    ) {
        bookmarks?.dismiss()
        closeMatchesSheet()
        keyboard?.hide()
        if (query != text.text) text = TextFieldValue(query, selection = TextRange(query.length))
        onFiltersChange(query, dates, kind)
    }

    // The ViewModel publishes a new key immediately, but Compose may render this local edit one
    // frame before the collected state advances. Never let that frame show old rows or highlights.
    val parsed = remember(text.text) { parseSearchQuery(text.text) }
    val serverLocalFallback = state.scope == SearchScope.SERVER && parsed.requiresLocalSearch
    val showsServer = state.scope == SearchScope.SERVER && !serverLocalFallback
    val visibleState =
        if (text.text == state.rawQuery && (requestedScope == null || requestedScope == state.scope)) {
            state
        } else {
            state.copy(
                rawQuery = text.text,
                bufferMatches = emptyList(),
                bufferMatchesExpanded = false,
                groups = emptyList(),
                truncated = false,
                content = emptyMap(),
                searching = !parsed.isEmpty || state.contentKind != null || !state.dates.isEmpty,
                server = ServerSearchState.Idle,
            )
        }
    val pane = searchPane(visibleState, showsServer)
    // A cached result can replace another without a searching frame. Reveal the new
    // kind in place, never key the list on the results themselves or retain old hits.
    val resultKind = visibleState.contentKind?.takeIf { pane == SearchPane.RESULTS }
    val paneModifier = Modifier.fillMaxSize().revealUtilityPane(state.scope.ordinal, requestedScope?.ordinal, resultKind ?: pane)
    SideEffect { if (requestedScope == state.scope) requestedScope = null }

    Scaffold(
        modifier = Modifier.dismissSearchBookmark(bookmarks),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        topBar = {
            TopAppBar(
                colors =
                    androidx.compose.material3.TopAppBarDefaults
                        .topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.onboarding_back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            bookmarks?.dismiss()
                            keyboard?.hide()
                            filterHelpOpen = true
                        },
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.search_filter_help))
                    }
                },
                title = {
                    val fieldFill = MaterialTheme.colorScheme.surfaceContainerHigh
                    TextField(
                        value = text,
                        onValueChange = { value ->
                            if (text.text != value.text) {
                                bookmarks?.dismiss()
                                closeMatchesSheet()
                                onQueryChange(value.text)
                            }
                            text = value
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("search_field"),
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        trailingIcon = {
                            // The slot stays mounted so the clear affordance fades with the
                            // house micro tempo instead of popping in on the first keystroke.
                            AnimatedVisibility(
                                visible = text.text.isNotEmpty(),
                                enter = fadeIn(MotdMotion.microFadeIn),
                                exit = fadeOut(MotdMotion.microFadeOut),
                            ) {
                                IconButton(
                                    onClick = {
                                        bookmarks?.dismiss()
                                        closeMatchesSheet()
                                        text = clearedSearchText()
                                        onQueryChange("")
                                    },
                                    modifier = Modifier.testTag("search_clear"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Clear,
                                        contentDescription = stringResource(R.string.search_clear),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions =
                            KeyboardActions(
                                onSearch = {
                                    bookmarks?.dismiss()
                                    if (showsServer) onServerSearchSubmit()
                                },
                            ),
                        colors =
                            readableFilledTextFieldColors(
                                colors =
                                    TextFieldDefaults.colors(
                                        focusedContainerColor = fieldFill,
                                        unfocusedContainerColor = fieldFill,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                    ),
                            ),
                    )
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SearchFilterRail(
                state = visibleState,
                parsed = parsed,
                onScopeChange = ::changeScope,
                onOpen = {
                    bookmarks?.dismiss()
                    closeMatchesSheet()
                },
                onApply = ::applyFilters,
            )
            if (showsServer) {
                TextButton(
                    onClick = {
                        bookmarks?.dismiss()
                        onServerSearchSubmit()
                    },
                    enabled = !state.dates.reversed && (!parsed.isEmpty || !state.dates.isEmpty),
                    colors = readableTextButtonColors(),
                    modifier = Modifier.align(Alignment.End).padding(horizontal = 16.dp).testTag("search_server_submit"),
                ) { Text(stringResource(R.string.search_run_server)) }
            }
            val returned = bookmarks?.returned
            val bookmark = returned?.takeIf { it.matches(visibleState) }
            LaunchedEffect(returned, bookmark) { if (returned != null && bookmark == null) bookmarks?.dismiss() }
            if (state.dates.reversed) {
                Text(stringResource(R.string.search_reversed_dates), modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
                return@Column
            }
            val notice = if (serverLocalFallback) R.string.search_filters_local else coverageNotice(visibleState)
            if (notice != null) {
                Text(
                    text = stringResource(notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("search_coverage_notice"),
                )
            }

            Box(paneModifier) {
                when (pane) {
                    SearchPane.SERVER -> {
                        if (showsServer) {
                            ServerSearchSection(
                                server = visibleState.server,
                                visibility = visibleState.visibility,
                                query = parsed.text,
                                onRetry = onServerSearchSubmit,
                                bookmark = bookmark,
                                onOpenHit = { hit, generation, index ->
                                    bookmarks?.opening = SearchBookmark(SearchHitKey.Server(generation, index), visibleState)
                                    onOpenServerHit(hit)
                                },
                                onTranslateHit = onTranslateServerHit,
                            )
                        }
                    }

                    SearchPane.PROMPT -> {
                        EmptyState(
                            icon = Icons.Outlined.SearchOff,
                            title = stringResource(R.string.search_prompt_title),
                            message = stringResource(R.string.search_prompt_message),
                        )
                    }

                    SearchPane.SEARCHING -> {
                        LinearProgressIndicator(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("search_loading"),
                        )
                    }

                    SearchPane.NO_RESULTS -> {
                        EmptyState(
                            icon = Icons.Outlined.SearchOff,
                            title = stringResource(R.string.search_empty_title),
                            message = stringResource(emptyMessage(visibleState)),
                            actionLabel = if (visibleState.contentKind != null) stringResource(R.string.search_filter_clear) else null,
                            onAction = { applyFilters(parsed.withQualifiers(text.text, LocalSearchFilters()), CalendarDays(), null) },
                            ghostRows = true,
                        )
                    }

                    SearchPane.RESULTS -> {
                        SearchResults(
                            bufferMatches = visibleState.bufferMatches,
                            visibility = visibleState.visibility,
                            groups = visibleState.groups,
                            contentKind = visibleState.contentKind,
                            content = visibleState.content,
                            showImages = showImages,
                            query = parsed.text,
                            truncated = visibleState.truncated,
                            bookmark = bookmark,
                            onOpenHit = { hit ->
                                bookmarks?.opening = SearchBookmark(SearchHitKey.Local(hit.message.id), visibleState)
                                onOpenHit(hit)
                            },
                            onOpenBufferMatch = {
                                bookmarks?.dismiss()
                                onOpenBufferMatch(it)
                            },
                            onShowAllBufferMatches =
                                if (visibleState.scope == SearchScope.ALL && visibleState.bufferMatches.size > BUFFER_MATCH_LIMIT) {
                                    {
                                        if (!matchesSheetOpen && text.text == state.rawQuery) {
                                            bookmarks?.dismiss()
                                            keyboard?.hide()
                                            matchesSheetOpen = true
                                            setMatchesExpanded(true)
                                        }
                                    }
                                } else {
                                    null
                                },
                            onTranslateHit = onTranslateLocalHit,
                        )
                    }
                }
            }
        }
    }

    if (filterHelpOpen) {
        AlertDialog(
            onDismissRequest = { filterHelpOpen = false },
            title = { Text(stringResource(R.string.search_filter_help)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).testTag("search_filter_help_body"),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.search_filter_help_examples))
                    Text(stringResource(R.string.search_filter_help_usage))
                }
            },
            confirmButton = {
                TextButton(onClick = { filterHelpOpen = false }, colors = readableTextButtonColors()) {
                    Text(stringResource(R.string.action_ok))
                }
            },
        )
    }

    if (matchesSheetOpen && text.text == state.rawQuery && state.scope == SearchScope.ALL) {
        // Also release the full projection if this visit disappears externally (e.g. rotation).
        DisposableEffect(Unit) {
            onDispose { if (matchesSheetOpen) setMatchesExpanded(false) }
        }
        BufferMatchesSheet(
            matches = state.bufferMatches,
            expanded = state.bufferMatchesExpanded,
            onDismiss = { closeMatchesSheet() },
            onOpen = { bufferId ->
                closeMatchesSheet()
                onOpenBufferMatch(bufferId)
            },
        )
    }
}

/** Clear the visible IME value, including any selection or active composition. */
internal fun clearedSearchText(): TextFieldValue = TextFieldValue("")

/** The results pane's identity; each value keeps exactly one branch (and its tags) mounted. */
private enum class SearchPane {
    SERVER,
    PROMPT,
    SEARCHING,
    NO_RESULTS,
    RESULTS,
}

private fun searchPane(
    state: SearchUiState,
    showsServer: Boolean,
): SearchPane =
    when {
        showsServer -> SearchPane.SERVER
        state.rawQuery.isBlank() && state.dates.isEmpty && state.contentKind == null -> SearchPane.PROMPT
        state.searching -> SearchPane.SEARCHING
        state.groups.isEmpty() && state.bufferMatches.isEmpty() -> SearchPane.NO_RESULTS
        else -> SearchPane.RESULTS
    }

/**
 * The standing disclosure about what was searched, or null when the scope needs no caveat.
 *
 * The all-buffers scope always spans a device-only corpus. A buffer scope only stays quiet when
 * coverage is positively known complete; unknown coverage is disclosed like partial coverage so a
 * not-yet-loaded state never reads as a completeness promise.
 */
@StringRes
private fun coverageNotice(state: SearchUiState): Int? =
    when {
        // The server scope searches a different corpus and states its own caveat with its results.
        state.scope == SearchScope.SERVER -> null

        state.scope == SearchScope.ALL -> R.string.search_coverage_all

        state.coverage is SearchCoverage.BufferComplete -> null

        else -> R.string.search_coverage_partial
    }

/** Empty-result copy that names the corpus that was actually searched. */
@StringRes
private fun emptyMessage(state: SearchUiState): Int =
    when {
        state.scope == SearchScope.ALL -> R.string.search_empty_message_all
        state.coverage is SearchCoverage.BufferComplete -> R.string.search_empty_message_buffer_complete
        else -> R.string.search_empty_message_buffer_partial
    }

@Composable
private fun SearchResults(
    bufferMatches: List<ChatListRow>,
    visibility: io.github.trevarj.motd.data.visibility.MessageVisibilitySpec,
    groups: List<SearchGroup>,
    contentKind: SearchContentKind?,
    content: Map<Long, SearchContentMatch>,
    showImages: Boolean,
    query: String,
    truncated: Boolean,
    bookmark: SearchBookmark?,
    onOpenHit: (SearchHit) -> Unit,
    onOpenBufferMatch: (Long) -> Unit = {},
    onShowAllBufferMatches: (() -> Unit)? = null,
    onTranslateHit: ((SearchHit) -> Unit)? = null,
) {
    val dickordEnabled = LocalDickordLabsEnabled.current
    val formatTimestamp = rememberRelativeChatTimeFormatter()
    val automaticMedia = contentKind == null && LocalAutomaticRemoteMedia.current
    SearchHitList(bookmark) { marked ->
        if (bufferMatches.isNotEmpty()) {
            item(key = "buffer_matches_header") {
                FlowRow(
                    modifier =
                        Modifier.fillMaxWidth().padding(
                            start = 16.dp,
                            end = 8.dp,
                            top = if (onShowAllBufferMatches == null) 16.dp else 4.dp,
                            bottom = 4.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.search_section_buffers),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary),
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (onShowAllBufferMatches != null) {
                        TextButton(
                            colors = readableTextButtonColors(),
                            onClick = onShowAllBufferMatches,
                            modifier = Modifier.testTag("search_buffer_matches_see_all"),
                        ) {
                            Text(stringResource(R.string.search_buffer_matches_see_all))
                        }
                    }
                }
            }
            item(key = "buffer_matches_row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().testTag("search_buffer_matches"),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    items(count = minOf(bufferMatches.size, BUFFER_MATCH_LIMIT), key = { bufferMatches[it].bufferId }) { index ->
                        val row = bufferMatches[index]
                        BufferMatchChip(row = row, onClick = { onOpenBufferMatch(row.bufferId) })
                    }
                }
            }
        }
        groups.forEach { group ->
            stickyHeader(key = "h-${group.bufferId}") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                ) {
                    CompositionLocalProvider(LocalAutomaticRemoteMedia provides automaticMedia) {
                        Avatar(
                            name = group.bufferDisplayName,
                            isChannel = group.bufferType == BufferType.CHANNEL,
                            networkId = group.networkId,
                            conversationModel = group.avatarOverrideModel,
                            size = 20.dp,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = dickordChannelLabel(group.bufferDisplayName, dickordEnabled),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceContainerLow),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    NetworkChip(name = group.networkName, dimmed = true)
                }
            }
            items(group.hits, key = { it.message.id }) { hit ->
                SearchBookmarkRow(marked is SearchHitKey.Local && marked.eventId == hit.message.id) {
                    if (contentKind != null) {
                        ContentSearchRow(
                            hit = hit,
                            kind = contentKind,
                            match = content.getValue(hit.message.id),
                            showImages = showImages,
                            query = query,
                            formatTimestamp = formatTimestamp,
                            onClick = { onOpenHit(hit) },
                        )
                        return@SearchBookmarkRow
                    }
                    SearchHitRow(
                        hit = hit,
                        blurred =
                            remember(hit, visibility) {
                                io.github.trevarj.motd.data.visibility
                                    .MessageVisibilityPolicy(
                                        visibility,
                                        io.github.trevarj.motd.irc.proto.IrcIdentityRules
                                            .from(hit.caseMapping, hit.chanTypes),
                                        hit.networkId,
                                    ).foolPreferences(hit.message)
                                    ?.visibility == io.github.trevarj.motd.data.prefs.FoolsMode.BLUR
                            },
                        query = query,
                        formatTimestamp = formatTimestamp,
                        onClick = { onOpenHit(hit) },
                        onLongPress = onTranslateHit?.let { { it(hit) } },
                    )
                }
            }
        }
        if (truncated) {
            item(key = "truncated_footer") {
                Text(
                    text = stringResource(R.string.search_truncated),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .padding(16.dp)
                            .testTag("search_truncated_footer"),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BufferMatchesSheet(
    matches: List<ChatListRow>,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpen: (Long) -> Unit,
) {
    val dickordEnabled = LocalDickordLabsEnabled.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("search_buffer_matches_sheet"),
    ) {
        SheetSystemBars()
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.search_buffer_matches_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("search_buffer_matches_close")) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_dismiss))
                }
            }
            when {
                !expanded || matches.isEmpty() -> {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (expanded) {
                            Text(stringResource(R.string.search_buffer_matches_empty))
                        } else {
                            CircularProgressIndicator(Modifier.testTag("search_buffer_matches_loading"))
                        }
                    }
                }

                else -> {
                    LazyColumn(Modifier.fillMaxSize().testTag("search_buffer_matches_list")) {
                        items(matches, key = { it.bufferId }) { row ->
                            ListItem(
                                headlineContent = { Text(dickordChannelLabel(row.displayName, dickordEnabled)) },
                                supportingContent = { Text(row.networkName) },
                                leadingContent = {
                                    Avatar(
                                        name = row.displayName,
                                        isChannel = row.type == BufferType.CHANNEL,
                                        networkId = row.networkId,
                                        conversationModel = row.avatarOverrideModel,
                                        size = 40.dp,
                                    )
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier =
                                    Modifier
                                        .clickable { onOpen(row.bufferId) }
                                        .testTag("search_buffer_match_sheet_row_${row.bufferId}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One name match in the "smart" row: avatar plus a two-line label (room name, then network). */
@Composable
private fun BufferMatchChip(
    row: ChatListRow,
    onClick: () -> Unit,
) {
    val dickordEnabled = LocalDickordLabsEnabled.current
    Column(
        modifier =
            Modifier
                .width(72.dp)
                .clickable(onClick = onClick)
                .testTag("search_buffer_match_${row.bufferId}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(
            name = row.displayName,
            isChannel = row.type == BufferType.CHANNEL,
            networkId = row.networkId,
            conversationModel = row.avatarOverrideModel,
            size = 48.dp,
        )
        Text(
            text = dickordChannelLabel(row.displayName, dickordEnabled),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        NetworkChip(
            name = row.networkName,
            dimmed = true,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ContentSearchRow(
    hit: SearchHit,
    kind: SearchContentKind,
    match: SearchContentMatch,
    showImages: Boolean,
    query: String,
    formatTimestamp: (Long) -> String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val row = hit.message
    val title =
        if (kind == SearchContentKind.VOICE) {
            val label = stringResource(R.string.chatlist_voice_message)
            match.durationMs?.let { "$label · ${formatAudioDuration(it)}" } ?: label
        } else {
            match.title ?: stringResource(kind.label)
        }
    val highlight = LocalMotdSemanticColors.current.warningContainer
    val ink = scheme.readableForeground(readingInk(scheme), scheme.surfaceContainerLow)
    val highlightedInk = scheme.readableForeground(ink, highlight.compositeOver(scheme.surfaceContainerLow))
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(MotdShapes.card)
                .background(scheme.surfaceContainerLow)
                .testTag("search_result_${row.msgid ?: row.id}")
                .clickable(onClick = onClick, onClickLabel = stringResource(R.string.chat_links_jump))
                .heightIn(min = 84.dp)
                .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (kind == SearchContentKind.IMAGES) {
            ConversationLinkThumbnail(match.imageUrl.takeIf { showImages }, hit.networkId, GalleryKind.MEDIA)
        } else {
            Box(
                Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(kind.icon, stringResource(kind.label), tint = scheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = dickordNickLabel(row.sender, LocalDickordLabsEnabled.current),
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalNickColors.current.nick(row.sender, scheme.onSurfaceVariant),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatTimestamp(row.serverTime),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 112.dp),
                )
            }
            Text(
                text = highlightSnippet(title, query, highlight, highlightedInk),
                style = MaterialTheme.typography.titleMedium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            match.caption?.let {
                Text(
                    text = highlightSnippet(it, query, highlight, highlightedInk),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SearchHitRow(
    hit: SearchHit,
    blurred: Boolean,
    query: String,
    formatTimestamp: (Long) -> String,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) = SearchRow(
    blurred = blurred,
    sender = hit.message.sender,
    text = hit.message.text,
    serverTime = hit.message.serverTime,
    query = query,
    formatTimestamp = formatTimestamp,
    // Per-hit handle (sender+text can repeat); msgid when present, else the local row id.
    tag = "search_result_${hit.message.msgid ?: hit.message.id}",
    networkId = hit.networkId,
    onClick = onClick,
    onLongPress = onLongPress,
)

@Composable
private fun ServerHitRow(
    hit: ServerHitUi,
    blurred: Boolean,
    query: String,
    formatTimestamp: (Long) -> String,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) = SearchRow(
    blurred = blurred,
    sender = hit.sender,
    text = hit.text,
    serverTime = hit.serverTime,
    query = query,
    formatTimestamp = formatTimestamp,
    tag = "search_result_${hit.msgid ?: hit.serverTime}",
    networkId = null,
    onClick = onClick,
    onLongPress = onLongPress,
)

/** Shared visual row for a local or a server hit. */
@Composable
private fun SearchRow(
    blurred: Boolean,
    sender: String,
    text: String,
    serverTime: Long,
    query: String,
    formatTimestamp: (Long) -> String,
    tag: String,
    networkId: Long?,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    val displaySender = dickordNickLabel(sender, LocalDickordLabsEnabled.current)
    val scheme = MaterialTheme.colorScheme
    val rowFill = scheme.surfaceContainerLow.compositeOver(scheme.background)
    val readingSeed = readingInk(scheme)
    val readingInk =
        if (io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability.current) {
            ensureContrast(readingSeed, listOf(rowFill), MESSAGE_TEXT_CONTRAST)
        } else {
            readingSeed
        }
    val highlightColor = LocalMotdSemanticColors.current.warningContainer
    val highlightInk =
        if (io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability.current) {
            ensureContrast(readingSeed, listOf(highlightColor.compositeOver(rowFill)), MESSAGE_TEXT_CONTRAST)
        } else {
            scheme.readableForeground(readingSeed, highlightColor.compositeOver(rowFill))
        }
    val revealed = remember(tag, blurred) { androidx.compose.runtime.mutableStateOf(false) }
    val concealed = blurred && !revealed.value
    val bookmarks = LocalSearchBookmarks.current
    val reveal = {
        bookmarks?.dismiss()
        revealed.value = true
    }
    io.github.trevarj.motd.ui.components.FoolMessageScope(
        concealed = concealed,
        onReveal = reveal,
        tag = "${tag}_reveal",
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(MotdShapes.card)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .testTag(tag)
                    .combinedClickable(
                        onClick = if (concealed) reveal else onClick,
                        onLongClick =
                            if (concealed) {
                                reveal
                            } else {
                                onLongPress?.let { action ->
                                    {
                                        bookmarks?.dismiss()
                                        action()
                                    }
                                }
                            },
                        onLongClickLabel = stringResource(if (concealed) R.string.chat_fool_reveal else R.string.ai_text_translate_message),
                    ).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Avatar(
                name = sender,
                networkId = networkId,
                // Matched to labelMedium's line height so the avatar reads as part of the nick line,
                // not as its own bigger element.
                size = 16.dp,
                modifier = Modifier.align(Alignment.Top).clickable(onClick = onClick),
            )
            Column(modifier = Modifier.weight(1f)) {
                val nickColors = LocalNickColors.current
                Text(
                    text = displaySender,
                    style = MaterialTheme.typography.labelMedium,
                    color = nickColors.nick(sender, MaterialTheme.colorScheme.onSurfaceVariant),
                    modifier = Modifier.clickable(onClick = onClick),
                )
                io.github.trevarj.motd.ui.components.FoolBodyText(
                    text = highlightSnippet(text, query, highlightColor, highlightInk),
                    concealment = io.github.trevarj.motd.ui.components.LocalFoolBodyConcealment.current,
                    style = MaterialTheme.typography.bodyMedium,
                    color = readingInk,
                    maxLines = 3,
                )
            }
            // A server hit without a time tag carries 0; render nothing rather than the epoch.
            if (serverTime > 0) {
                Text(
                    text = formatTimestamp(serverTime),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Top).clickable(onClick = onClick),
                )
            }
        }
    }
}

/** Server-scope content: prompt, progress, failure with retry, or the transient hit list. */
@Composable
private fun ServerSearchSection(
    server: ServerSearchState,
    visibility: io.github.trevarj.motd.data.visibility.MessageVisibilitySpec,
    query: String,
    onRetry: () -> Unit,
    bookmark: SearchBookmark?,
    onOpenHit: (ServerHitUi, Long, Int) -> Unit,
    onTranslateHit: ((ServerHitUi, Long, Int) -> Unit)? = null,
) {
    when (server) {
        ServerSearchState.Idle -> {
            EmptyState(
                icon = Icons.Outlined.SearchOff,
                title = stringResource(R.string.search_server_prompt_title),
                message = stringResource(R.string.search_server_prompt_message),
            )
        }

        ServerSearchState.Searching -> {
            LinearProgressIndicator(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("search_loading"),
            )
        }

        is ServerSearchState.Failed -> {
            Column(modifier = Modifier.fillMaxWidth()) {
                EmptyState(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.search_server_error_title),
                    message =
                        stringResource(
                            when (server.error) {
                                ServerSearchError.REJECTED -> R.string.search_server_error_rejected
                                ServerSearchError.UNAVAILABLE -> R.string.search_server_error_unavailable
                            },
                        ),
                )
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = onRetry,
                    modifier =
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .testTag("search_server_retry"),
                ) {
                    Text(stringResource(R.string.search_server_retry))
                }
            }
        }

        is ServerSearchState.Results -> {
            if (server.hits.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.search_server_empty_title),
                    message = stringResource(R.string.search_server_empty_message),
                    ghostRows = true,
                )
            } else {
                val formatTimestamp = rememberRelativeChatTimeFormatter()
                Text(
                    text = stringResource(R.string.search_server_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("search_coverage_notice"),
                )
                SearchHitList(bookmark) { marked ->
                    itemsIndexed(
                        server.hits,
                        // Msgid-less hits share a timestamp only by accident; the index keeps keys unique.
                        key = { index, _ -> "server-search:${server.generation}:$index" },
                    ) { index, hit ->
                        SearchBookmarkRow(marked is SearchHitKey.Server && marked.generation == server.generation && marked.index == index) {
                            ServerHitRow(
                                hit = hit,
                                blurred =
                                    remember(hit, visibility, server.networkId) {
                                        !hit.isSelf && io.github.trevarj.motd.data.visibility
                                            .MessageVisibilityPolicy(visibility, hit.identityRules, server.networkId)
                                            .foolPreferences(hit.senderAccount, hit.normalizedActor)
                                            ?.visibility == io.github.trevarj.motd.data.prefs.FoolsMode.BLUR
                                    },
                                query = query,
                                formatTimestamp = formatTimestamp,
                                onClick = { onOpenHit(hit, server.generation, index) },
                                onLongPress = onTranslateHit?.let { { it(hit, server.generation, index) } },
                            )
                        }
                    }
                    if (server.truncated) {
                        item(key = "truncated_footer") {
                            Text(
                                text = stringResource(R.string.search_server_truncated),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier =
                                    Modifier
                                        .padding(16.dp)
                                        .testTag("search_truncated_footer"),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Bold and highlight every case-insensitive occurrence of [query]'s terms in [text]. */
private fun highlightSnippet(
    text: String,
    query: String,
    highlightColor: Color,
    highlightInk: Color,
): AnnotatedString {
    val terms = query.split(Regex("\\s+")).map { it.trim() }.filter { it.length >= 2 }
    if (terms.isEmpty()) return AnnotatedString(text)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        val lower = text.lowercase()
        for (term in terms) {
            val t = term.lowercase()
            var idx = lower.indexOf(t)
            while (idx >= 0) {
                addStyle(
                    SpanStyle(color = highlightInk, fontWeight = FontWeight.Bold, background = highlightColor),
                    idx,
                    idx + term.length,
                )
                idx = lower.indexOf(t, idx + term.length)
            }
        }
    }
}

@Preview
@Composable
private fun SearchContentPreview() {
    MotdTheme {
        SearchContent(
            state =
                SearchUiState(
                    rawQuery = "coroutine",
                    hasBufferScope = true,
                    scope = SearchScope.ALL,
                    groups =
                        listOf(
                            SearchGroup(
                                bufferId = 1,
                                bufferDisplayName = "#kotlin",
                                networkName = "Libera",
                                bufferType = BufferType.CHANNEL,
                                networkId = 1,
                                avatarOverrideModel = null,
                                hits =
                                    listOf(
                                        SearchHit(
                                            message =
                                                MessageEntity(
                                                    id = 1,
                                                    bufferId = 1,
                                                    serverTime = System.currentTimeMillis() - 60_000,
                                                    sender = "alice",
                                                    kind = MessageKind.PRIVMSG,
                                                    text = "the new coroutine builder is great",
                                                    dedupKey = "a",
                                                ),
                                            bufferDisplayName = "#kotlin",
                                            networkName = "Libera",
                                            bufferType = BufferType.CHANNEL,
                                            networkId = 1,
                                        ),
                                    ),
                            ),
                        ),
                ),
            onQueryChange = {},
            onScopeChange = {},
            onBack = {},
            onOpenHit = {},
        )
    }
}

@Preview
@Composable
private fun SearchEmptyPreview() {
    MotdTheme {
        SearchContent(
            state = SearchUiState(rawQuery = "", hasBufferScope = false),
            onQueryChange = {},
            onScopeChange = {},
            onBack = {},
            onOpenHit = {},
        )
    }
}
