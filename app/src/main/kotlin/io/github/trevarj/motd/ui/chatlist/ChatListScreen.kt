package io.github.trevarj.motd.ui.chatlist

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Anchor
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.InviteState
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.BuiltInChatView
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import io.github.trevarj.motd.data.prefs.ChatViewActivity
import io.github.trevarj.motd.data.prefs.ChatViewOrder
import io.github.trevarj.motd.data.prefs.FolderDisplayMode
import io.github.trevarj.motd.data.prefs.MentionBadgeStyle
import io.github.trevarj.motd.data.prefs.MentionsPlacement
import io.github.trevarj.motd.data.repo.FolderIconRef
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.PresenceKey
import io.github.trevarj.motd.service.PresenceState
import io.github.trevarj.motd.ui.components.AdvertisedActivityDot
import io.github.trevarj.motd.ui.components.AudioMiniPlayer
import io.github.trevarj.motd.ui.components.AudioPlaybackViewModel
import io.github.trevarj.motd.ui.components.EmptyState
import io.github.trevarj.motd.ui.components.FolderIcon
import io.github.trevarj.motd.ui.components.HistoryIncompleteBadge
import io.github.trevarj.motd.ui.components.MentionBadge
import io.github.trevarj.motd.ui.components.MuteBacklogUndoEffect
import io.github.trevarj.motd.ui.components.SenderLabel
import io.github.trevarj.motd.ui.components.SurfaceBackdropPage
import io.github.trevarj.motd.ui.components.SurfaceBackdropSource
import io.github.trevarj.motd.ui.components.UnreadBadge
import io.github.trevarj.motd.ui.components.captureSurfaceBackdrop
import io.github.trevarj.motd.ui.components.rememberSurfaceBackdropSource
import io.github.trevarj.motd.ui.components.surfaceBackdrop
import io.github.trevarj.motd.ui.nav.ChatKeyboardNavigate
import io.github.trevarj.motd.ui.nav.ChatKeyboardShortcutsDialog
import io.github.trevarj.motd.ui.nav.ChatKeyboardShortcutsIcon
import io.github.trevarj.motd.ui.nav.chatKeyboardAction
import io.github.trevarj.motd.ui.nav.hasPhysicalKeyboard
import io.github.trevarj.motd.ui.theme.LocalBadgePresentation
import io.github.trevarj.motd.ui.theme.LocalChatCardCornerStyle
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.UiDropdownTrailingIcon
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EffectDropdownMenu as DropdownMenu
import io.github.trevarj.motd.ui.components.EffectFloatingActionButton as FloatingActionButton
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private val ViewsWindow by lazy(LazyThreadSafetyMode.NONE) {
    ImageVector
        .Builder("ViewsWindow", 24.dp, 24.dp, 24f, 24f)
        .path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(5f, 3.5f)
            horizontalLineTo(19f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, 2.5f, 2.5f)
            verticalLineTo(18f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, -2.5f, 2.5f)
            horizontalLineTo(5f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, -2.5f, -2.5f)
            verticalLineTo(6f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, 2.5f, -2.5f)
            close()
            moveTo(2.5f, 9f)
            horizontalLineTo(21.5f)
        }.build()
}

/** Stateful entry: wires the ViewModel and drives navigation/empty-state. */
@Composable
internal fun ChatListScreen(
    onOpenBuffer: (Long) -> Unit = {},
    onOpenMessage: (bufferId: Long, eventId: Long, serverTime: Long) -> Unit,
    onOpenAudioOrigin: (AudioPlaybackOrigin) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenFeed: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenDickord: () -> Unit = {},
    onOpenManageFolders: (Long?) -> Unit = {},
    onOpenFolderEditor: (Long) -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    // Round 5: drawer/network-management pass-throughs.
    onOpenNetworkSettings: (Long) -> Unit = {},
    onOpenBouncerSettings: (Long) -> Unit = {},
    onOpenAddNetwork: () -> Unit = {},
    onCreateContactInvite: (Long?) -> Unit = {},
    onScanInvite: () -> Unit = {},
    onOpenChannelList: (Long) -> Unit = {},
    selectedBufferId: Long? = null,
    suppressOnboarding: Boolean = false,
    appContentVisible: Boolean = true,
    onDefaultBufferAvailable: (Long) -> Unit = {},
    viewModel: ChatListViewModel = hiltViewModel(),
    audioViewModel: AudioPlaybackViewModel = hiltViewModel(),
    newConversationSheetActive: () -> Boolean = { true },
    onOpenScheduledMessages: (() -> Unit)? = null,
    onOpenSavedMessages: (() -> Unit)? = null,
    onKeyboardNavigate: ChatKeyboardNavigate? = null,
    onKeyboardBlockedChange: (Boolean) -> Unit = {},
    availableUpdateVersion: String? = null,
    @StringRes playUpdateLabel: Int? = null,
    onOpenUpdate: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.loading) return
    val community by viewModel.community.collectAsStateWithLifecycle()
    val newConversationJoin by viewModel.newConversationJoin.collectAsStateWithLifecycle()
    val newConversationChannelRules by viewModel.newConversationChannelRules.collectAsStateWithLifecycle()
    val communityLifecycle = LocalLifecycleOwner.current
    val communityAllowed = appContentVisible && !suppressOnboarding && selectedBufferId == null && state.isNormalChatListReady
    DisposableEffect(communityLifecycle, communityAllowed) {
        fun update() = viewModel.setCommunityVisitActive(communityAllowed && communityLifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer = LifecycleEventObserver { _, _ -> update() }
        communityLifecycle.lifecycle.addObserver(observer)
        update()
        onDispose {
            communityLifecycle.lifecycle.removeObserver(observer)
            viewModel.setCommunityVisitActive(false)
        }
    }
    LaunchedEffect(community.openBufferId, communityAllowed) {
        if (communityAllowed && communityLifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            community.openBufferId?.let {
                viewModel.consumeCommunityNavigation()
                onOpenBuffer(it)
            }
        }
    }
    if (communityAllowed) {
        CommunityPicker(
            state = community,
            onChoose = viewModel::chooseCommunityNetwork,
            onSettings = {
                viewModel.cancelCommunity()
                onOpenNetworkSettings(it)
            },
            onSetup = {
                viewModel.cancelCommunity()
                onOpenAddNetwork()
            },
            onCancel = viewModel::cancelCommunity,
        )
    }
    val audioPlaybackState = audioViewModel.state.collectAsStateWithLifecycle().value
    // Collected once here, outside the ChatListState combine (see ChatListViewModel), so a
    // buffer's sync transition recomposes only its own row rather than the whole list.
    val syncIndicators by viewModel.syncIndicators.collectAsStateWithLifecycle()
    val syncChrome by viewModel.syncChrome.collectAsStateWithLifecycle()
    val titleConnecting by viewModel.titleConnecting.collectAsStateWithLifecycle()
    val recoveringActivityIds by viewModel.recoveringActivityIds.collectAsStateWithLifecycle()
    val networkActivity by viewModel.networkActivity.collectAsStateWithLifecycle()
    val hasUnseenNetworkActivity by viewModel.hasUnseenNetworkActivity.collectAsStateWithLifecycle()
    val nickSuggestions by viewModel.nickSuggestions.collectAsStateWithLifecycle()

    // Fresh installs enter onboarding once state is loaded; a durable skip keeps the empty main UI.
    LaunchedEffect(state.loading, state.networks.isEmpty(), state.onboardingComplete, suppressOnboarding) {
        if (shouldOpenOnboarding(state, suppressOnboarding)) {
            onOpenOnboarding()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    MuteBacklogUndoEffect(
        suppressions = viewModel.muteBacklogSuppressions,
        hostState = snackbarHostState,
        onUndo = viewModel::undoMuteBacklogSuppression,
    )

    ChatListContent(
        state = state,
        onUpdateChatViews = viewModel::updateChatViews,
        onDefaultBufferAvailable = onDefaultBufferAvailable,
        folderSelection = viewModel.folderSelection,
        foolsExpansion = viewModel.foolsExpansion,
        onKeyboardNavigate = onKeyboardNavigate.takeIf { appContentVisible && !(communityAllowed && community.picker) },
        onKeyboardBlockedChange = onKeyboardBlockedChange,
        communityInvitation = {
            if (communityAllowed && community.invitation) {
                CommunityInvitation(
                    onDisplayed = viewModel::communityInvitationDisplayed,
                    onJoin = viewModel::requestCommunity,
                    onDismiss = viewModel::dismissCommunityInvitation,
                )
            }
        },
        syncIndicators = syncIndicators,
        typingNicks = viewModel::typingNicks,
        presenceStates = viewModel.presenceStates,
        syncChrome = syncChrome,
        recoveringActivityIds = recoveringActivityIds,
        networkActivity = networkActivity,
        hasUnseenNetworkActivity = hasUnseenNetworkActivity,
        onNetworkActivitySeen = viewModel::markNetworkActivitySeen,
        onClearNetworkActivityHistory = viewModel::clearNetworkActivityHistory,
        onActivityAction = { issue, action -> viewModel.networkActivityAction(issue, action, onOpenBuffer, onOpenNetworkSettings) },
        onActivityNetworkAction = { id, action -> viewModel.networkActivityNetworkAction(id, action, onOpenBuffer, onOpenNetworkSettings) },
        titleConnecting = titleConnecting,
        snackbarHostState = snackbarHostState,
        audioPlaybackState = audioPlaybackState,
        onAudioToggle = audioViewModel::toggle,
        onAudioCancelLoading = audioViewModel::cancelLoading,
        onAudioRetry = audioViewModel::retry,
        onAudioDismiss = audioViewModel::dismiss,
        onAudioSeek = { position -> audioPlaybackState.activeId?.let { audioViewModel.seek(it, position) } },
        onAudioSpeed = audioViewModel::setSpeed,
        onOpenAudioOrigin = onOpenAudioOrigin,
        onOpenBuffer = onOpenBuffer,
        onOpenMessage = onOpenMessage,
        appContentVisible = appContentVisible,
        onOpenSettings = onOpenSettings,
        availableUpdateVersion = availableUpdateVersion,
        playUpdateLabel = playUpdateLabel,
        onOpenUpdate = onOpenUpdate,
        onOpenScheduledMessages = onOpenScheduledMessages,
        onOpenSavedMessages = onOpenSavedMessages,
        onOpenSearch = onOpenSearch,
        onOpenFeed = onOpenFeed,
        onOpenActivity = onOpenActivity,
        onOpenDickord = onOpenDickord,
        onOpenManageFolders = onOpenManageFolders,
        onOpenFolderEditor = onOpenFolderEditor,
        onAssignFolder = viewModel::assignFolder,
        onCreateFolderAndAssign = viewModel::createFolderAndAssign,
        onSetFolderExpanded = viewModel::setFolderExpanded,
        onSetPinned = viewModel::setPinned,
        onSetAnchored = viewModel::setAnchored,
        onReorderAnchored = viewModel::reorderAnchored,
        onSetMuted = viewModel::setMuted,
        onSetArchived = viewModel::setArchived,
        sojuChannelAction = viewModel::sojuChannelAction,
        onDeleteBuffers = viewModel::deleteBuffers,
        onAcceptInvitation = viewModel::acceptInvitation,
        onIgnoreInvitation = viewModel::ignoreInvitation,
        onJoinChannel = viewModel::joinChannel,
        newConversationJoin = newConversationJoin,
        newConversationChannelRules = newConversationChannelRules,
        onCancelNewConversationJoin = viewModel::cancelNewConversationJoin,
        onConsumeNewConversationJoin = viewModel::consumeNewConversationJoin,
        onMessageUser = { networkId, nick -> viewModel.messageUser(networkId, nick, onOpenBuffer) },
        // Round 5: drawer selection + connectivity + nav.
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
        onGoOffline = viewModel::goOffline,
        onGoOnline = viewModel::goOnline,
        onServerMessages = { networkId -> viewModel.openServerBuffer(networkId, onOpenBuffer) },
        onOpenNetworkSettings = onOpenNetworkSettings,
        onOpenBouncerSettings = onOpenBouncerSettings,
        onOpenAddNetwork = onOpenAddNetwork,
        onCreateContactInvite = onCreateContactInvite,
        onScanInvite = onScanInvite,
        onOpenChannelList = onOpenChannelList,
        onMarkAllRead = viewModel::markCurrentScopeRead,
        onMarkSelectedRead = viewModel::markSelectedRead,
        onClearActivityDots = viewModel::clearActivityDots,
        onMoveNetwork = viewModel::moveNetwork,
        onCommitNetworkOrder = viewModel::commitNetworkOrder,
        selectedBufferId = selectedBufferId,
        nickSuggestions = nickSuggestions,
        onNickSuggestionQuery = viewModel::queryNickSuggestions,
        newConversationSheetActive = newConversationSheetActive,
    )
}

internal fun defaultChatBufferId(rows: List<ChatListRow>): Long? =
    rows
        .maxWithOrNull(
            compareBy<ChatListRow> { it.lastMessageTime ?: Long.MIN_VALUE }
                .thenBy(ChatListRow::bufferId),
        )?.bufferId

private enum class ChatListTopBarMode { SELECTION, INVITATIONS, ARCHIVE, SCOPED, DEFAULT }

private fun chatListTopBarMode(
    selectionActive: Boolean,
    invitationMode: Boolean,
    archiveMode: Boolean,
    scoped: Boolean,
): ChatListTopBarMode =
    when {
        selectionActive -> ChatListTopBarMode.SELECTION
        invitationMode -> ChatListTopBarMode.INVITATIONS
        archiveMode -> ChatListTopBarMode.ARCHIVE
        scoped -> ChatListTopBarMode.SCOPED
        else -> ChatListTopBarMode.DEFAULT
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatListContent(
    state: ChatListState,
    communityInvitation: @Composable () -> Unit = {},
    syncIndicators: Map<Long, ChatListSyncIndicator> = emptyMap(),
    recoveringActivityIds: Set<Long> = emptySet(),
    syncChrome: ChatListSyncChrome = ChatListSyncChrome.Hidden,
    titleConnecting: Boolean = false,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    audioPlaybackState: AudioPlaybackState = AudioPlaybackState(),
    onAudioToggle: () -> Unit = {},
    onAudioCancelLoading: () -> Unit = {},
    onAudioRetry: () -> Unit = {},
    onAudioDismiss: () -> Unit = {},
    onAudioSeek: (Long) -> Unit = {},
    onAudioSpeed: (Float) -> Unit = {},
    onOpenAudioOrigin: (AudioPlaybackOrigin) -> Unit = {},
    onOpenBuffer: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenFeed: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenDickord: () -> Unit = {},
    onOpenManageFolders: (Long?) -> Unit = {},
    onOpenFolderEditor: (Long) -> Unit = {},
    onAssignFolder: (Collection<Long>, Long?, (Boolean) -> Unit) -> Unit = { _, _, done -> done(false) },
    onCreateFolderAndAssign: (String, FolderIconRef, Collection<Long>, (Boolean) -> Unit) -> Unit = { _, _, _, done -> done(false) },
    onSetFolderExpanded: (Long, Boolean) -> Unit = { _, _ -> },
    onSetPinned: (Collection<Long>, Boolean) -> Unit,
    onSetAnchored: (Collection<Long>, Boolean) -> Unit = { _, _ -> },
    onReorderAnchored: (List<Long>) -> Unit = {},
    onSetMuted: (Collection<Long>, Boolean) -> Unit,
    onSetArchived: (Collection<Long>, Boolean) -> Unit = { _, _ -> },
    sojuChannelAction: (ChatListRow) -> SojuChannelAction? = { null },
    onJoinChannel: (Long, String, String?) -> Unit,
    onMessageUser: (Long, String) -> Unit,
    onDeleteBuffers: (Collection<ChatListRow>) -> Unit = {},
    onAcceptInvitation: (Long) -> Unit = {},
    onIgnoreInvitation: (Long) -> Unit = {},
    // Round 5: drawer + scoping. Defaulted so previews stay terse.
    onConnect: (Long) -> Unit = {},
    onDisconnect: (Long) -> Unit = {},
    onGoOffline: () -> Unit = {},
    onGoOnline: () -> Unit = {},
    onServerMessages: (Long) -> Unit = {},
    onOpenNetworkSettings: (Long) -> Unit = {},
    onOpenBouncerSettings: (Long) -> Unit = {},
    onOpenAddNetwork: () -> Unit = {},
    onCreateContactInvite: (Long?) -> Unit = {},
    onScanInvite: () -> Unit = {},
    onOpenChannelList: (Long) -> Unit = {},
    onMarkAllRead: () -> Unit = {},
    onMarkSelectedRead: (Collection<Long>) -> Unit = {},
    onClearActivityDots: (Collection<Long>) -> Unit = {},
    // Manual drawer order (see DrawerReorder.kt); defaulted so previews and tests stay terse.
    onMoveNetwork: (Long, Int) -> Unit = { _, _ -> },
    onCommitNetworkOrder: (List<Long>) -> Unit = {},
    selectedBufferId: Long? = null,
    nickSuggestions: NickSuggestions = NickSuggestions(),
    onNickSuggestionQuery: (Long?, String) -> Unit = { _, _ -> },
    networkActivity: NetworkActivityState = NetworkActivityState(),
    hasUnseenNetworkActivity: Boolean = false,
    onNetworkActivitySeen: () -> Unit = {},
    onClearNetworkActivityHistory: () -> Unit = {},
    onActivityAction: (NetworkActivityIssue, NetworkActivityAction) -> Unit = { _, _ -> },
    onActivityNetworkAction: (Long, NetworkActivityAction) -> Unit = { _, _ -> },
    newConversationSheetActive: () -> Boolean = { true },
    newConversationJoin: NewConversationJoinState = NewConversationJoinState(),
    newConversationChannelRules: Map<Long, IrcIdentityRules> = emptyMap(),
    onCancelNewConversationJoin: () -> Unit = {},
    onConsumeNewConversationJoin: (Long) -> Boolean = { false },
    onOpenScheduledMessages: (() -> Unit)? = null,
    onOpenSavedMessages: (() -> Unit)? = null,
    folderSelection: MutableStateFlow<Long?> = remember { MutableStateFlow(null) },
    foolsExpansion: MutableStateFlow<Boolean> = remember { MutableStateFlow(false) },
    onKeyboardNavigate: ChatKeyboardNavigate? = null,
    onKeyboardBlockedChange: (Boolean) -> Unit = {},
    typingNicks: ((Long) -> StateFlow<List<String>>?)? = null,
    presenceStates: StateFlow<Map<PresenceKey, PresenceState>>? = null,
    onUpdateChatViews: UpdateViews = {},
    onDefaultBufferAvailable: ((Long) -> Unit)? = null,
    onOpenMessage: ((bufferId: Long, eventId: Long, serverTime: Long) -> Unit)? = null,
    appContentVisible: Boolean = true,
    availableUpdateVersion: String? = null,
    @StringRes playUpdateLabel: Int? = null,
    onOpenUpdate: (() -> Unit)? = null,
) {
    val chatViews = state.views
    var archiveMode by rememberSaveable { mutableStateOf(false) }
    val swipeAction = if (archiveMode) ChatListSwipeAction.ARCHIVE else state.chatListSwipeAction
    val connection = state.connection
    val observeRowTyping =
        remember(typingNicks, connection, state.showTypingIndicators) {
            if (typingNicks == null || !state.showTypingIndicators) {
                null
            } else {
                { row: ChatListRow ->
                    if ((row.type == BufferType.CHANNEL || row.type == BufferType.QUERY) && connection[row.networkId] is IrcClientState.Ready) {
                        typingNicks(row.bufferId)
                    } else {
                        null
                    }
                }
            }
        }
    var invitationMode by rememberSaveable { mutableStateOf(false) }
    var showViews by rememberSaveable { mutableStateOf(false) }
    var showSheet by rememberSaveable { mutableStateOf(false) }
    val newConversationStateHolder = rememberSaveableStateHolder()
    val newConversationDraftKey = "new_conversation"
    var showMarkAllReadDialog by remember { mutableStateOf(false) }
    var showFolderAssignment by remember { mutableStateOf(false) }
    var showActivitySheet by remember { mutableStateOf(false) }
    val activitySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val showNewNetworkActivity = hasUnseenNetworkActivity && networkActivity.unacknowledgedCount > 0
    val newNetworkActivityDescription = stringResource(R.string.network_activity_new)
    val updateReadyDescription = if (playUpdateLabel == R.string.about_update_play_ready) stringResource(R.string.about_update_play_ready) else null

    fun inspectNetworkActivity() {
        onNetworkActivitySeen()
        showActivitySheet = true
    }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val selectedNetwork = state.selectedNetworkId?.let { id -> state.drawerRows.firstOrNull { it.networkId == id } }
    val showNetworkChip = state.networks.size > 1 && (state.selectedNetworkId == null || state.drawerRows.any { it.parentId == state.selectedNetworkId })
    val selectedFolderId by folderSelection.collectAsStateWithLifecycle()
    val folderScope = remember(state, selectedFolderId) { ChatFolderScope(state, selectedFolderId) }
    val effectiveFolderId = folderScope.folderId
    LaunchedEffect(state.loading, state.folderDisplayMode, state.folders, selectedFolderId, effectiveFolderId, chatViews.atDefault) {
        if (state.loading || state.folderDisplayMode != FolderDisplayMode.TABS || selectedFolderId == effectiveFolderId) return@LaunchedEffect
        if (selectedFolderId == null && chatViews.atDefault || selectedFolderId != null && state.folders.none { it.id == selectedFolderId }) {
            folderSelection.compareAndSet(selectedFolderId, effectiveFolderId)
        }
    }
    val ordinaryList = !archiveMode && !invitationMode
    val viewActive = ordinaryList && chatViews.activeId != BuiltInChatView.ALL.id
    val rules = if (viewActive) chatViews.activeRules else BuiltInChatView.ALL.rules
    val scopedRows =
        when {
            archiveMode -> state.archivedRows
            invitationMode -> state.rows
            else -> folderScope.rows
        }
    val folders = if (state.folderDisplayMode == FolderDisplayMode.INLINE) state.folders else emptyList()
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val drawerOrder = if (rules.groupBy.byNetwork) remember(state.drawerRows) { drawerOrderIds(state.drawerRows) } else emptyList()
    val presentation =
        remember(scopedRows, folders, state.friends, state.fools, selectedBufferId, state.foolAccounts, rules, locale, chatViews.saved.botOverrides, drawerOrder) {
            presentChatFolders(
                scopedRows,
                folders,
                state.friends,
                state.fools,
                selectedBufferId,
                state.foolAccounts,
                rules,
                locale,
                chatViews.saved.botOverrides,
                drawerOrder = drawerOrder,
            )
        }
    val displayedRows = presentation.rows
    // A preview belongs to this route and scope, never to a restored task or a replacement pane.
    val previewAllowed = ordinaryList && appContentVisible && newConversationSheetActive()
    var previewId by remember(previewAllowed, chatViews.activeId, state.selectedNetworkId, effectiveFolderId, selectedBufferId) { mutableStateOf<Long?>(null) }
    val previewRoom = previewId?.takeIf { id -> previewAllowed && displayedRows.any { it.bufferId == id } }
    if (onDefaultBufferAvailable != null && selectedBufferId == null && !state.loading && ordinaryList) {
        LaunchedEffect(presentation, onDefaultBufferAvailable) {
            if (previewId != null) return@LaunchedEffect
            val candidates = if (viewActive) presentation.navigationRows(foolsExpansion.value) else state.rows
            defaultChatBufferId(candidates)?.let(onDefaultBufferAvailable)
        }
    }
    var scrollToTopSignal by rememberSaveable { mutableIntStateOf(0) }

    fun selectNetwork(id: Long?) {
        onUpdateChatViews { it.selectNetwork(id) }
    }

    var selectedIds by rememberSaveable(archiveMode, invitationMode, chatViews.activeId, state.selectedNetworkId, effectiveFolderId) { mutableStateOf(emptyList<Long>()) }
    val selectedRows = orderedSelectedRows(displayedRows, selectedIds)
    val dottedSelectedRows = selectedRows.filter { chatListBadgeState(it).recoveryNeeded && it.bufferId !in recoveringActivityIds }
    val selectionActive = selectedRows.isNotEmpty()
    val topBarMode =
        chatListTopBarMode(
            selectionActive = selectionActive,
            invitationMode = invitationMode,
            archiveMode = archiveMode,
            scoped = state.selectedNetworkId != null,
        )
    val titleSyncing = (syncChrome as? ChatListSyncChrome.Syncing)?.takeUnless { archiveMode || invitationMode }
    val titleIssueCount =
        networkActivity.active.count {
            !it.acknowledged && (!(archiveMode || invitationMode) || it.kind == NetworkActivityKind.CONNECTION)
        }
    val showTitleStatus = titleIssueCount > 0 || titleConnecting || titleSyncing != null
    val titleActivityVisibility = remember { MutableTransitionState(showTitleStatus) }
    val compactDefaultTitle = showTitleStatus || titleActivityVisibility.currentState || !titleActivityVisibility.isIdle
    val networkName = selectedNetwork?.scopeName() ?: state.selectedNetworkName
    val networkUnavailable = state.selectedNetworkId != null && networkName == null
    var confirmRemoval by remember { mutableStateOf(false) }
    var swipeRemoval by remember { mutableStateOf<ChatListRow?>(null) }
    var archiveRevealSignal by rememberSaveable(state.selectedNetworkId) { mutableIntStateOf(0) }
    var archiveSwipeUndoJob by remember { mutableStateOf<Job?>(null) }
    var showShortcuts by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    val keyboardBlocked =
        archiveMode || invitationMode || selectionActive || drawerState.currentValue != DrawerValue.Closed ||
            drawerState.targetValue != DrawerValue.Closed || showSheet || showMarkAllReadDialog || showFolderAssignment ||
            showViews || showActivitySheet || confirmRemoval || swipeRemoval != null || previewRoom != null
    val blocksDetailKeyboard = keyboardBlocked || moreOpen || showShortcuts
    DisposableEffect(blocksDetailKeyboard) {
        if (blocksDetailKeyboard) onKeyboardBlockedChange(true)
        onDispose { if (blocksDetailKeyboard) onKeyboardBlockedChange(false) }
    }
    if (showShortcuts && !keyboardBlocked && onKeyboardNavigate != null) {
        ChatKeyboardShortcutsDialog(onAction = { onKeyboardNavigate(it, false) }, onDismiss = { showShortcuts = false })
    }
    val archivedSnackbarMessage = stringResource(R.string.chatlist_archived_snackbar)
    val unarchivedSnackbarMessage = stringResource(R.string.chatlist_unarchived_snackbar)
    val undoLabel = stringResource(R.string.chatlist_archive_undo)

    fun setArchivedWithReveal(
        ids: Collection<Long>,
        archived: Boolean,
    ) {
        onSetArchived(ids, archived)
        if (!archiveMode && archived && ids.isNotEmpty()) archiveRevealSignal += 1
    }

    fun setArchivedFromSwipe(
        ids: Collection<Long>,
        archived: Boolean,
    ) {
        val exactIds = ids.toList()
        setArchivedWithReveal(exactIds, archived)
        snackbarHostState.currentSnackbarData?.dismiss()
        archiveSwipeUndoJob?.cancel()
        archiveSwipeUndoJob =
            scope.launch {
                val result =
                    snackbarHostState.showSnackbar(
                        message = if (archived) archivedSnackbarMessage else unarchivedSnackbarMessage,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Long,
                    )
                if (result == SnackbarResult.ActionPerformed) setArchivedWithReveal(exactIds, !archived)
            }
    }

    LaunchedEffect(displayedRows) {
        selectedIds = pruneSelectedIds(selectedIds, displayedRows)
        if (previewId != null && displayedRows.none { it.bufferId == previewId }) previewId = null
        if (confirmRemoval && orderedSelectedRows(displayedRows, selectedIds).isEmpty()) confirmRemoval = false
    }

    BackHandler(enabled = !showActivitySheet && !showViews && previewRoom == null && (drawerState.isOpen || selectionActive || archiveMode || invitationMode)) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            selectionActive -> selectedIds = emptyList()
            archiveMode -> archiveMode = false
            invitationMode -> invitationMode = false
        }
    }

    val pageBackdrop = rememberSurfaceBackdropSource()
    SurfaceBackdropPage(pageBackdrop) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ServerDrawerContent(
                    drawerRows = state.drawerRows,
                    selectedNetworkId = state.selectedNetworkId,
                    allMentions = state.allMentions,
                    allMentionsIncomplete = state.allMentionsIncomplete,
                    scopedUnreadCount = state.scopedUnreadCount,
                    allOffline = state.allOffline,
                    onSelectNetwork = { id ->
                        selectNetwork(id)
                        scope.launch { drawerState.close() }
                    },
                    onConnect = onConnect,
                    onDisconnect = onDisconnect,
                    onServerMessages = { id ->
                        onServerMessages(id)
                        scope.launch { drawerState.close() }
                    },
                    onOpenNetworkSettings = { id ->
                        onOpenNetworkSettings(id)
                        scope.launch { drawerState.close() }
                    },
                    onOpenBouncerSettings = { id ->
                        onOpenBouncerSettings(id)
                        scope.launch { drawerState.close() }
                    },
                    onAddNetwork = {
                        onOpenAddNetwork()
                        scope.launch { drawerState.close() }
                    },
                    onCreateContactInvite = { preferredNetworkId ->
                        onCreateContactInvite(preferredNetworkId)
                        scope.launch { drawerState.close() }
                    },
                    onScanInvite = {
                        onScanInvite()
                        scope.launch { drawerState.close() }
                    },
                    onToggleOffline = { if (state.allOffline) onGoOnline() else onGoOffline() },
                    onOpenSettings = {
                        onOpenSettings()
                        scope.launch { drawerState.close() }
                    },
                    onOpenFeed = {
                        scope.launch { drawerState.close() }
                        onOpenFeed()
                    },
                    onOpenActivity = {
                        scope.launch { drawerState.close() }
                        onOpenActivity()
                    },
                    activityEnabled = state.mentionsEnabled && state.mentionsPlacement == MentionsPlacement.DRAWER,
                    globalFeedEnabled = state.globalFeedEnabled,
                    onMarkAllRead = {
                        scope.launch { drawerState.close() }
                        showMarkAllReadDialog = true
                    },
                    onMoveNetwork = onMoveNetwork,
                    onCommitNetworkOrder = onCommitNetworkOrder,
                )
            },
        ) {
            val folderTabsVisible = ordinaryList && (chatViews.saved.pinnedIds.isNotEmpty() || folderScope.tabs.isNotEmpty() || state.dickordEnabled || folderScope.activityAsTab)
            val pinnedActivityVisible = ordinaryList && state.mentionsEnabled && state.mentionsPlacement == MentionsPlacement.CHAT_LIST
            val hasInvitationRoute = state.invitations.any(ChatListInvitation::actionable)
            val portalOnly =
                !archiveMode &&
                    state.dickordEnabled &&
                    (state.dickordUnreadSummary?.visibleCount ?: 0) > 0
            val showViewEmpty =
                ordinaryList && !state.loading && displayedRows.isEmpty() &&
                    (networkUnavailable || viewActive && (state.networks.isNotEmpty() || state.rows.isNotEmpty() || state.archivedRows.isNotEmpty()))
            val showEmptyState =
                !showViewEmpty &&
                    !invitationMode &&
                    !state.loading &&
                    !shouldRenderChatList(archiveMode, state.rows, state.archivedRows) && !hasInvitationRoute
            // The source lives exactly as long as the mounted scrolling list, including archive/no-folder modes.
            val folderBackdrop = pageBackdrop.takeUnless { showEmptyState }
            Scaffold(
                modifier =
                    Modifier.testTag("screen_chat_list").onKeyEvent { event ->
                        !keyboardBlocked && !moreOpen && !showShortcuts && onKeyboardNavigate != null &&
                            chatKeyboardAction(event)?.let { onKeyboardNavigate(it, true) } == true
                    },
                containerColor = MaterialTheme.colorScheme.surface,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    val season =
                        if (topBarMode == ChatListTopBarMode.DEFAULT && !state.loading && state.seasonalWordmarksEnabled) {
                            rememberSeasonalWordmark()
                        } else {
                            null
                        }
                    val seasonalPlayback = season?.let { rememberSeasonalWordmarkPlayback(it) }
                    // Swap all three slots immediately. Only their paint transitions, never the
                    // bar's measurements, action targets or the list's top inset.
                    val selectionReveal = if (appContentVisible && !state.loading) Modifier.revealOnChange(selectionActive) else Modifier
                    ChatListTopBar(
                        modifier = Modifier.testTag(if (selectionActive) "chatlist_selection_top_app_bar" else "chatlist_top_app_bar"),
                        backdrop = folderBackdrop,
                        snowPlayback = seasonalPlayback.takeIf { season?.kind == SeasonalWordmarkKind.CHRISTMAS },
                        title = {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = if (selectionActive) 4.dp else 8.dp)
                                    .testTag("chatlist_header")
                                    .then(selectionReveal),
                            ) {
                                Column {
                                    when (topBarMode) {
                                        ChatListTopBarMode.SELECTION -> {
                                            Spacer(Modifier.height(ChatListStatusCueSize))
                                            Text(
                                                pluralStringResource(R.plurals.chatlist_selected_count, selectedRows.size, selectedRows.size),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 22.sp),
                                                modifier = Modifier.testTag("chatlist_selection_title").revealOnChange(selectedRows.size),
                                            )
                                        }

                                        ChatListTopBarMode.INVITATIONS -> {
                                            Text(text = stringResource(R.string.chatlist_invitations), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }

                                        ChatListTopBarMode.ARCHIVE -> {
                                            Text(text = stringResource(R.string.chatlist_archived_chats), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }

                                        ChatListTopBarMode.SCOPED -> {
                                            val title = networkName ?: stringResource(R.string.chatlist_views_network_unavailable)
                                            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("chatlist_title"))
                                        }

                                        ChatListTopBarMode.DEFAULT -> {
                                            // ponytail: measure the full title even while its visible glyphs move/compact.
                                            Text(
                                                text = stringResource(R.string.app_name),
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.alpha(0f).clearAndSetSemantics {},
                                            )
                                        }
                                    }
                                    ChatListTitleActivityStatus(
                                        connecting = titleConnecting,
                                        syncing = titleSyncing,
                                        issueCount = titleIssueCount,
                                        compact = selectionActive,
                                        visibilityState = titleActivityVisibility,
                                    )
                                }
                                if (topBarMode == ChatListTopBarMode.DEFAULT) {
                                    // Keep the compact title above outgoing status until its native fade has finished.
                                    val titleModifier = Modifier.align(if (compactDefaultTitle) Alignment.TopStart else Alignment.CenterStart)
                                    if (season == null || seasonalPlayback == null) {
                                        ChatListDefaultTitle(showStatus = compactDefaultTitle, modifier = titleModifier)
                                    } else {
                                        SeasonalChatListTitle(
                                            season = season,
                                            showStatus = compactDefaultTitle,
                                            modifier = titleModifier,
                                            playback = seasonalPlayback,
                                        )
                                    }
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    when {
                                        selectionActive -> selectedIds = emptyList()
                                        invitationMode -> invitationMode = false
                                        archiveMode -> archiveMode = false
                                        else -> scope.launch { drawerState.open() }
                                    }
                                },
                                modifier = Modifier.testTag("chatlist_selection_close"),
                            ) {
                                Icon(
                                    if (selectionActive || archiveMode || invitationMode) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Menu,
                                    modifier = selectionReveal,
                                    contentDescription =
                                        stringResource(
                                            if (selectionActive) {
                                                R.string.chatlist_selection_close
                                            } else if (archiveMode || invitationMode) {
                                                R.string.action_back
                                            } else {
                                                R.string.drawer_open
                                            },
                                        ),
                                )
                            }
                        },
                        actions = {
                            key(topBarMode) {
                                Row(selectionReveal) {
                                    when (topBarMode) {
                                        ChatListTopBarMode.SELECTION -> {
                                            val pinTarget = aggregateToggleTarget(selectedRows) { it.pinned }
                                            val muteTarget = aggregateToggleTarget(selectedRows) { it.muted }
                                            var overflowOpen by remember { mutableStateOf(false) }
                                            // Only the three most-reached-for actions stay inline; pin and
                                            // archive move behind "more" so a growing action set never
                                            // starves the title (the autoSize/ellipsis fallback above is
                                            // the last resort, not the primary fix) or forces icons to
                                            // shrink/wrap on narrower phones.
                                            IconButton(
                                                onClick = {
                                                    onMarkSelectedRead(selectedRows.map(ChatListRow::bufferId))
                                                    selectedIds = emptyList()
                                                },
                                                modifier = Modifier.testTag("chatlist_selection_mark_read"),
                                            ) { Icon(Icons.Outlined.DoneAll, stringResource(R.string.chatlist_mark_read)) }
                                            IconButton(
                                                onClick = {
                                                    onSetMuted(selectedRows.map(ChatListRow::bufferId), muteTarget)
                                                    selectedIds = emptyList()
                                                },
                                                modifier = Modifier.testTag("chatlist_selection_mute"),
                                            ) { Icon(if (muteTarget) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications, stringResource(if (muteTarget) R.string.chatlist_mute else R.string.chatlist_unmute)) }
                                            IconButton(onClick = { confirmRemoval = true }, modifier = Modifier.testTag("chatlist_selection_remove")) {
                                                Icon(Icons.Outlined.Delete, stringResource(R.string.chatlist_remove))
                                            }
                                            Box {
                                                IconButton(
                                                    onClick = { overflowOpen = true },
                                                    modifier =
                                                        Modifier.testTag("chatlist_selection_more").semantics {
                                                            if (!archiveMode && showNewNetworkActivity) stateDescription = newNetworkActivityDescription
                                                        },
                                                ) {
                                                    BadgedBox(badge = {
                                                        if (!archiveMode && showNewNetworkActivity) {
                                                            Badge(
                                                                containerColor = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.testTag("chatlist_selection_network_activity_new_dot"),
                                                            )
                                                        }
                                                    }) {
                                                        Icon(Icons.Filled.MoreVert, stringResource(R.string.chatlist_more_actions))
                                                    }
                                                }
                                                DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                                                    if (!archiveMode) {
                                                        NetworkActivityMenuItem(showNewNetworkActivity) {
                                                            overflowOpen = false
                                                            inspectNetworkActivity()
                                                        }
                                                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                                    }
                                                    val preview = selectedRows.singleOrNull()
                                                    if (previewAllowed && preview != null && preview.type != BufferType.SERVER) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.chat_peek)) },
                                                            leadingIcon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                                                            modifier = Modifier.testTag("chatlist_selection_preview"),
                                                            onClick = {
                                                                overflowOpen = false
                                                                selectedIds = emptyList()
                                                                previewId = preview.bufferId
                                                            },
                                                        )
                                                    }
                                                    if (dottedSelectedRows.isNotEmpty()) {
                                                        DropdownMenuItem(
                                                            text = {
                                                                Column {
                                                                    Text(stringResource(R.string.chatlist_clear_activity_dot))
                                                                    Text(
                                                                        stringResource(R.string.chatlist_clear_activity_dot_supporting),
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    )
                                                                }
                                                            },
                                                            leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null) },
                                                            modifier = Modifier.testTag("chatlist_selection_clear_dot"),
                                                            onClick = {
                                                                onClearActivityDots(dottedSelectedRows.map(ChatListRow::bufferId))
                                                                overflowOpen = false
                                                                selectedIds = emptyList()
                                                            },
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.folders_add_to)) },
                                                        leadingIcon = { Icon(Icons.Outlined.Forum, contentDescription = null) },
                                                        modifier = Modifier.testTag("chatlist_selection_add_folder"),
                                                        onClick = {
                                                            showFolderAssignment = true
                                                            overflowOpen = false
                                                        },
                                                    )
                                                    if (ordinaryList && selectionActive && selectedRows.all { it.type == BufferType.QUERY }) {
                                                        val include = aggregateToggleTarget(selectedRows) { isBotChat(it, chatViews.saved.botOverrides) }
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(if (include) R.string.chatlist_views_bots_add else R.string.chatlist_views_bots_remove)) },
                                                            leadingIcon = { Icon(Icons.Outlined.Memory, contentDescription = null) },
                                                            modifier = Modifier.testTag("chatlist_selection_bots"),
                                                            onClick = {
                                                                val overrides = selectedRows.associate { it.bufferId to include }
                                                                onUpdateChatViews { latest -> latest.withSaved(latest.saved.copy(botOverrides = latest.saved.botOverrides + overrides)) }
                                                                selectedIds = emptyList()
                                                                overflowOpen = false
                                                            },
                                                        )
                                                    }
                                                    preview?.let(sojuChannelAction)?.let { action ->
                                                        val completed = stringResource(R.string.bouncer_command_completed)
                                                        val failed = stringResource(R.string.bouncer_command_failed)
                                                        DropdownMenuItem(
                                                            text = {
                                                                Column {
                                                                    Text(stringResource(if (action.detach) R.string.bouncer_channel_detach else R.string.bouncer_channel_attach))
                                                                    Text(
                                                                        stringResource(R.string.bouncer_channel_shared),
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    )
                                                                }
                                                            },
                                                            leadingIcon = {
                                                                Icon(if (action.detach) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = null)
                                                            },
                                                            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("chatlist_selection_soju_channel"),
                                                            onClick = {
                                                                overflowOpen = false
                                                                selectedIds = emptyList()
                                                                action.submit { success ->
                                                                    scope.launch { snackbarHostState.showSnackbar(if (success) completed else failed) }
                                                                }
                                                            },
                                                        )
                                                    }
                                                    val anchorTarget = aggregateToggleTarget(selectedRows) { it.anchorOrder != null }
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(if (anchorTarget) R.string.anchor_chat else R.string.unanchor_chat)) },
                                                        leadingIcon = { Icon(Icons.Outlined.Anchor, contentDescription = null) },
                                                        modifier = Modifier.testTag("chatlist_selection_anchor"),
                                                        onClick = {
                                                            onSetAnchored(selectedRows.map(ChatListRow::bufferId), anchorTarget)
                                                            selectedIds = emptyList()
                                                            overflowOpen = false
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(if (pinTarget) R.string.chatlist_pin else R.string.chatlist_unpin)) },
                                                        leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                                                        modifier = Modifier.testTag("chatlist_selection_pin"),
                                                        onClick = {
                                                            onSetPinned(selectedRows.map(ChatListRow::bufferId), pinTarget)
                                                            selectedIds = emptyList()
                                                            overflowOpen = false
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    if (archiveMode) R.string.chatlist_unarchive else R.string.chatlist_archive,
                                                                ),
                                                            )
                                                        },
                                                        leadingIcon = { Icon(archiveActionIcon(archiveMode), contentDescription = null) },
                                                        modifier = Modifier.testTag("chatlist_selection_archive"),
                                                        onClick = {
                                                            setArchivedWithReveal(selectedRows.map(ChatListRow::bufferId), !archiveMode)
                                                            selectedIds = emptyList()
                                                            overflowOpen = false
                                                        },
                                                    )
                                                }
                                            }
                                        }

                                        ChatListTopBarMode.DEFAULT, ChatListTopBarMode.SCOPED -> {
                                            if (!chatViews.atDefault) {
                                                val label = stringResource(R.string.chatlist_views_reset_default, chatViewDisplayName(chatViews.saved, chatViews.saved.defaultId))
                                                IconButton(
                                                    onClick = { onUpdateChatViews { it.select(it.saved.defaultId) } },
                                                    modifier = Modifier.size(48.dp).testTag("chatlist_views_reset_default").semantics { contentDescription = label },
                                                ) {
                                                    Box(Modifier.size(24.dp)) {
                                                        Icon(ViewsWindow, null)
                                                        Icon(
                                                            Icons.Filled.Close,
                                                            null,
                                                            modifier =
                                                                Modifier
                                                                    .align(Alignment.BottomEnd)
                                                                    .offset(4.dp, 4.dp)
                                                                    .size(14.dp)
                                                                    .background(MaterialTheme.colorScheme.surface, CircleShape),
                                                        )
                                                    }
                                                }
                                            }
                                            IconButton(onClick = onOpenSearch, modifier = Modifier.testTag("chatlist_search")) {
                                                Icon(
                                                    Icons.Outlined.Search,
                                                    contentDescription = stringResource(R.string.chatlist_search),
                                                )
                                            }
                                            Box {
                                                IconButton(
                                                    onClick = { moreOpen = true },
                                                    modifier =
                                                        Modifier.testTag("chatlist_more").semantics {
                                                            if (showNewNetworkActivity) {
                                                                stateDescription = newNetworkActivityDescription
                                                            } else if (updateReadyDescription != null) {
                                                                stateDescription = updateReadyDescription
                                                            }
                                                        },
                                                ) {
                                                    BadgedBox(badge = {
                                                        if (showNewNetworkActivity) {
                                                            Badge(
                                                                containerColor = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.testTag("chatlist_more_network_activity_new_dot"),
                                                            )
                                                        } else if (updateReadyDescription != null) {
                                                            Badge(
                                                                containerColor = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.testTag("chatlist_update_ready_dot"),
                                                            )
                                                        }
                                                    }) {
                                                        Icon(Icons.Filled.MoreVert, stringResource(R.string.chatlist_more_actions))
                                                    }
                                                }
                                                DropdownMenu(moreOpen, { moreOpen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("chatlist_more_menu")) {
                                                    DropdownMenuItem(
                                                        text = { Text(chatViewsMenuLabel(state), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                                        leadingIcon = { Icon(ViewsWindow, contentDescription = null) },
                                                        modifier = Modifier.testTag("chatlist_views_open"),
                                                        onClick = {
                                                            moreOpen = false
                                                            showViews = true
                                                        },
                                                    )
                                                    if (onOpenSavedMessages != null) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.saved_messages_title)) },
                                                            leadingIcon = { Icon(Icons.Outlined.StarBorder, contentDescription = null) },
                                                            modifier = Modifier.testTag("saved_messages_open"),
                                                            onClick = {
                                                                moreOpen = false
                                                                onOpenSavedMessages()
                                                            },
                                                        )
                                                    }
                                                    if (onOpenScheduledMessages != null) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.scheduled_title)) },
                                                            leadingIcon = { Icon(Icons.Outlined.DateRange, contentDescription = null) },
                                                            modifier = Modifier.testTag("scheduled_open_global"),
                                                            onClick = {
                                                                moreOpen = false
                                                                onOpenScheduledMessages()
                                                            },
                                                        )
                                                    }
                                                    if (state.globalFeedEnabled) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.chatlist_feed)) },
                                                            leadingIcon = { Icon(Icons.Outlined.DynamicFeed, contentDescription = null) },
                                                            onClick = {
                                                                moreOpen = false
                                                                onOpenFeed()
                                                            },
                                                            modifier = Modifier.testTag("chatlist_open_feed"),
                                                        )
                                                    }
                                                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp).testTag("chatlist_more_views_divider"))
                                                    NetworkActivityMenuItem(showNewNetworkActivity) {
                                                        moreOpen = false
                                                        inspectNetworkActivity()
                                                    }
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.folders_manage)) },
                                                        leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                                                        onClick = {
                                                            moreOpen = false
                                                            onOpenManageFolders(state.selectedNetworkId)
                                                        },
                                                        modifier = Modifier.testTag("chatlist_manage_folders"),
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.chatlist_settings)) },
                                                        leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                                                        onClick = {
                                                            moreOpen = false
                                                            onOpenSettings()
                                                        },
                                                        modifier = Modifier.testTag("chatlist_open_settings"),
                                                    )
                                                    if (onKeyboardNavigate != null && hasPhysicalKeyboard()) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.chat_keyboard_shortcuts)) },
                                                            leadingIcon = { ChatKeyboardShortcutsIcon() },
                                                            modifier = Modifier.testTag("chatlist_keyboard_shortcuts"),
                                                            onClick = {
                                                                moreOpen = false
                                                                showShortcuts = true
                                                            },
                                                        )
                                                    }
                                                    if ((availableUpdateVersion != null || playUpdateLabel != null) && onOpenUpdate != null) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(playUpdateLabel ?: R.string.about_update_available)) },
                                                            leadingIcon = { Icon(Icons.Outlined.ArrowUpward, contentDescription = null) },
                                                            trailingIcon =
                                                                if (availableUpdateVersion != null) {
                                                                    {
                                                                        Text(
                                                                            availableUpdateVersion,
                                                                            style = MaterialTheme.typography.bodySmall,
                                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        )
                                                                    }
                                                                } else {
                                                                    null
                                                                },
                                                            modifier = Modifier.testTag("chatlist_update_available"),
                                                            onClick = {
                                                                moreOpen = false
                                                                onOpenUpdate()
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        ChatListTopBarMode.ARCHIVE -> {}

                                        ChatListTopBarMode.INVITATIONS -> {
                                            TextButton(
                                                colors = readableTextButtonColors(),
                                                onClick = ::inspectNetworkActivity,
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("chatlist_network_activity"),
                                            ) { Text(stringResource(R.string.network_activity_title)) }
                                        }
                                    }
                                }
                            }
                        },
                    )
                },
                floatingActionButton = {
                    AnimatedVisibility(
                        visible = !selectionActive && !archiveMode && !invitationMode,
                        enter = scaleIn(initialScale = 0.85f, animationSpec = MotdMotion.softSpring) + fadeIn(MotdMotion.microFadeIn),
                        exit = scaleOut(targetScale = 0.85f, animationSpec = MotdMotion.softSpring) + fadeOut(MotdMotion.microFadeOut),
                    ) {
                        FloatingActionButton(onClick = { showSheet = true }, modifier = Modifier.testTag("chatlist_new_conversation")) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = stringResource(R.string.chatlist_new_conversation),
                            )
                        }
                    }
                },
            ) { padding ->
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                val topBarPadding = padding.calculateTopPadding()
                var stationaryHeaderHeightPx by remember { mutableIntStateOf(0) }
                var folderHeaderHeightPx by remember { mutableIntStateOf(0) }
                val stationaryHeaderHeight = with(density) { stationaryHeaderHeightPx.toDp() }
                val folderHeaderHeight = with(density) { folderHeaderHeightPx.toDp() }
                val headerOffset = topBarPadding + stationaryHeaderHeight
                val headerBottom = headerOffset + if (folderTabsVisible) folderHeaderHeight else 0.dp
                val listTopPaddingPx = with(density) { headerBottom.roundToPx() }
                Box(
                    modifier =
                        Modifier.fillMaxSize().padding(
                            start = padding.calculateStartPadding(layoutDirection),
                            end = padding.calculateEndPadding(layoutDirection),
                            bottom = padding.calculateBottomPadding(),
                        ),
                ) {
                    val viewReveal = if (ordinaryList && appContentVisible && !state.loading) Modifier.revealOnChange(chatViews.activeId) else Modifier
                    Box(modifier = Modifier.fillMaxSize().then(viewReveal)) {
                        if (showEmptyState) {
                            EmptyState(
                                icon = if (archiveMode) Icons.Outlined.Archive else Icons.Outlined.Forum,
                                title =
                                    stringResource(
                                        when {
                                            portalOnly -> R.string.dickord_portal_list_hint
                                            !archiveMode && state.networks.isEmpty() -> R.string.chatlist_no_networks_title
                                            archiveMode -> R.string.chatlist_archived_empty_title
                                            state.selectedNetworkId != null -> R.string.chatlist_scoped_empty_title
                                            else -> R.string.chatlist_empty_title
                                        },
                                    ),
                                message =
                                    when {
                                        archiveMode || portalOnly -> null
                                        state.networks.isEmpty() -> stringResource(R.string.chatlist_no_networks_message)
                                        state.selectedNetworkId != null -> stringResource(R.string.chatlist_scoped_empty_message)
                                        else -> stringResource(R.string.chatlist_empty_message)
                                    },
                                modifier = Modifier.padding(top = headerBottom),
                                actionLabel = if (!archiveMode && state.networks.isEmpty()) stringResource(R.string.drawer_add_network) else null,
                                onAction = if (!archiveMode && state.networks.isEmpty()) onOpenAddNetwork else null,
                                ghostRows = true,
                            )
                        } else {
                            ChatList(
                                presentation = presentation,
                                chatViews = chatViews,
                                drawerRows = state.drawerRows,
                                showViewEmpty = showViewEmpty,
                                networkUnavailable = networkUnavailable,
                                onChooseView = { showViews = true },
                                archivedRows = if (effectiveFolderId == null || !ordinaryList) state.archivedRows else emptyList(),
                                invitations = if (effectiveFolderId == null || !ordinaryList) state.invitations else emptyList(),
                                archiveMode = archiveMode,
                                swipeAction = swipeAction,
                                invitationMode = invitationMode,
                                archiveRevealSignal = archiveRevealSignal,
                                onOpenArchive = { archiveMode = true },
                                onOpenInvitations = { invitationMode = true },
                                onAcceptInvitation = onAcceptInvitation,
                                onIgnoreInvitation = onIgnoreInvitation,
                                queryPresenceKeys = state.queryPresenceKeys,
                                presenceStates = presenceStates,
                                observeRowTyping = observeRowTyping,
                                syncIndicators = syncIndicators,
                                recoveringActivityIds = recoveringActivityIds,
                                friends = state.friends,
                                foolsExpansion = foolsExpansion,
                                multiNetwork = showNetworkChip,
                                onOpenBuffer = onOpenBuffer,
                                onPreview = if (previewAllowed && !selectionActive) ({ id -> previewId = id }) else null,
                                onReviewSend = onOpenMessage.takeIf { rules.activity == ChatViewActivity.NEEDS_SENDING_ATTENTION },
                                onReorderAnchored = onReorderAnchored,
                                allowAnchorReorder = !rules.restrictsMembership,
                                onSwipe = { row ->
                                    val ids = listOf(row.bufferId)
                                    when (swipeAction) {
                                        ChatListSwipeAction.ARCHIVE -> setArchivedFromSwipe(ids, !archiveMode)
                                        ChatListSwipeAction.MARK_READ -> onMarkSelectedRead(ids)
                                        ChatListSwipeAction.MUTE -> onSetMuted(ids, !row.muted)
                                        ChatListSwipeAction.PIN -> onSetPinned(ids, !row.pinned)
                                        ChatListSwipeAction.DELETE -> swipeRemoval = row
                                        ChatListSwipeAction.NONE -> Unit
                                    }
                                },
                                onSetFolderExpanded = onSetFolderExpanded,
                                onOpenFolderEditor = onOpenFolderEditor,
                                activeBufferId = selectedBufferId,
                                selectedIds = selectedIds.toSet(),
                                selectionActive = selectionActive,
                                onToggleSelection = { id -> selectedIds = toggleSelectedId(selectedIds, id) },
                                onStartSelection = { id -> selectedIds = addSelectedId(selectedIds, id) },
                                onRemoveSelection = { ids -> selectedIds = selectedIds.filterNot(ids::contains) },
                                scrollToTopSignal = scrollToTopSignal,
                                topContentPaddingPx = listTopPaddingPx,
                                folderBackdrop = folderBackdrop,
                            )
                        }

                        if (folderTabsVisible) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.TopStart)
                                        .padding(top = headerOffset)
                                        .onSizeChanged { folderHeaderHeightPx = it.height }
                                        .testTag("chatlist_folder_overlay"),
                            ) {
                                FolderTabStrip(
                                    folders = folderScope.tabs,
                                    allSummary = remember(folderScope.allRows) { summarizeFolder(folderScope.allRows) },
                                    showAllTab = folderScope.showAllTab,
                                    dickordSummary = state.dickordUnreadSummary,
                                    activityEnabled = folderScope.activityAsTab,
                                    mentionsCount = state.allMentions,
                                    mentionsIncomplete = state.allMentionsIncomplete,
                                    views = chatViews,
                                    onSelectView = { id ->
                                        if (id != chatViews.activeId) onUpdateChatViews { it.choose(id) }
                                    },
                                    selectedFolderId = effectiveFolderId,
                                    onSelect = { folderId ->
                                        if (folderId != effectiveFolderId || folderId != selectedFolderId) {
                                            selectedIds = emptyList()
                                            folderSelection.value = folderId
                                            scrollToTopSignal++
                                        }
                                    },
                                    onOpenDickord = {
                                        selectedIds = emptyList()
                                        onOpenDickord()
                                    },
                                    onOpenActivity = {
                                        selectedIds = emptyList()
                                        onOpenActivity()
                                    },
                                    backdrop = folderBackdrop,
                                )
                                if (pinnedActivityVisible) ActivityPinnedRow(state.allMentions, state.allMentionsIncomplete, onOpenActivity)
                            }
                        }
                    }
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = topBarPadding)
                                .onSizeChanged { stationaryHeaderHeightPx = it.height },
                    ) {
                        // These headers remain sharp at their original coordinates; only rows scroll behind them.
                        if (!folderTabsVisible && pinnedActivityVisible) {
                            ActivityPinnedRow(state.allMentions, state.allMentionsIncomplete, onOpenActivity)
                        }
                        communityInvitation()
                    }
                    if (selectedBufferId == null) {
                        AudioMiniPlayer(
                            state = audioPlaybackState,
                            onToggle = onAudioToggle,
                            onCancelLoading = onAudioCancelLoading,
                            onRetry = onAudioRetry,
                            onDismiss = onAudioDismiss,
                            onSeek = onAudioSeek,
                            onOpenOrigin = onOpenAudioOrigin,
                            onSpeed = onAudioSpeed,
                            includeNetwork = state.networks.size > 1,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = headerBottom),
                        )
                    }
                }
            }
        }

        if (previewRoom != null) {
            ChatPeekSheet(
                bufferId = previewRoom,
                onDismiss = { previewId = null },
                onOpenBuffer = { canonicalId ->
                    if (previewId == previewRoom && newConversationSheetActive()) {
                        previewId = null
                        onOpenBuffer(canonicalId)
                    }
                },
            )
        }

        if (showViews) {
            val foolsExpanded = foolsExpansion.collectAsStateWithLifecycle().value
            ChatViewsSheet(
                list = state,
                selectedFolderId = selectedFolderId,
                folderScope = folderScope,
                previewRows = { rows, previewRules, previewLocale ->
                    presentChatFolders(
                        rows = rows,
                        folders = folders,
                        friends = state.friends,
                        fools = state.fools,
                        activeBufferId = selectedBufferId,
                        foolAccounts = state.foolAccounts,
                        rules = previewRules,
                        locale = previewLocale,
                        botOverrides = chatViews.saved.botOverrides,
                        drawerOrder = if (previewRules.groupBy.byNetwork) drawerOrderIds(state.drawerRows) else emptyList(),
                    ).navigationRows(foolsExpanded)
                },
                onSelectNetwork = { id ->
                    showViews = false
                    selectNetwork(id)
                },
                onUpdate = onUpdateChatViews,
                onDismiss = { showViews = false },
            )
        }

        if (showActivitySheet) {
            fun closeActivityThen(action: () -> Unit) {
                scope.launch {
                    activitySheetState.hide()
                    showActivitySheet = false
                    action()
                }
            }
            NetworkActivitySheet(
                activity = networkActivity,
                syncChrome = syncChrome,
                sheetState = activitySheetState,
                onDismiss = { showActivitySheet = false },
                onIssueAction = { issue, action ->
                    if (action == NetworkActivityAction.ACKNOWLEDGE) {
                        onActivityAction(issue, action)
                    } else {
                        closeActivityThen { onActivityAction(issue, action) }
                    }
                },
                onConnect = { id -> closeActivityThen { onActivityNetworkAction(id, NetworkActivityAction.CONNECT) } },
                onSettings = { id -> closeActivityThen { onActivityNetworkAction(id, NetworkActivityAction.SETTINGS) } },
                onServerMessages = { id -> closeActivityThen { onActivityNetworkAction(id, NetworkActivityAction.SERVER_MESSAGES) } },
                onClearRecent = onClearNetworkActivityHistory,
            )
        }

        if (showFolderAssignment && selectedRows.isNotEmpty()) {
            val ids = selectedRows.map(ChatListRow::bufferId)
            FolderAssignmentSheet(
                folders = state.folders,
                onAssign = { folderId, result ->
                    onAssignFolder(ids, folderId) { success ->
                        if (success) {
                            selectedIds = emptyList()
                            showFolderAssignment = false
                        }
                        result(success)
                    }
                },
                onCreate = { name, icon, result ->
                    onCreateFolderAndAssign(name, icon, ids) { success ->
                        if (success) {
                            selectedIds = emptyList()
                            showFolderAssignment = false
                        }
                        result(success)
                    }
                },
                onDismiss = { showFolderAssignment = false },
            )
        }

        if (showSheet && newConversationSheetActive()) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val sheetScope = rememberCoroutineScope()
            val sheetActive by rememberUpdatedState(newConversationSheetActive)
            val cancelJoin by rememberUpdatedState(onCancelNewConversationJoin)
            DisposableEffect(Unit) {
                // A recreated Activity still owns the same route and ViewModel.
                onDispose { if (showSheet && !sheetActive()) cancelJoin() }
            }

            fun canAct() = showSheet && newConversationSheetActive() && sheetState.targetValue != SheetValue.Hidden

            fun discardDraft() {
                newConversationStateHolder.removeState(newConversationDraftKey)
                showSheet = false
            }

            newConversationStateHolder.SaveableStateProvider(newConversationDraftKey) {
                NewConversationSheet(
                    networks = state.networks,
                    preselectedNetworkId = state.selectedNetworkId,
                    sheetState = sheetState,
                    onDismiss = {
                        if (showSheet && newConversationSheetActive()) {
                            onCancelNewConversationJoin()
                            discardDraft()
                        }
                    },
                    onJoinChannel = { networkId, channel, key ->
                        if (canAct()) onJoinChannel(networkId, channel, key)
                    },
                    onOpenJoinedChannel = { bufferId ->
                        sheetScope.launch {
                            // A JOIN may complete while the Activity is being recreated, before
                            // the restored sheet has been measured and started to open.
                            if (sheetState.targetValue == SheetValue.Hidden) {
                                snapshotFlow { sheetState.targetValue }.first { it != SheetValue.Hidden }
                            }
                            if (canAct() && onConsumeNewConversationJoin(bufferId)) {
                                discardDraft()
                                onOpenBuffer(bufferId)
                            }
                        }
                    },
                    onMessageUser = { networkId, nick ->
                        if (canAct()) {
                            discardDraft()
                            onMessageUser(networkId, nick)
                        }
                    },
                    onBrowseChannels = { networkId ->
                        if (canAct()) onOpenChannelList(networkId)
                    },
                    nickSuggestions = nickSuggestions,
                    onNickSuggestionQuery = onNickSuggestionQuery,
                    channelRules = newConversationChannelRules,
                    joinState = newConversationJoin,
                    onCancelJoin = onCancelNewConversationJoin,
                )
            }
        }

        if (showMarkAllReadDialog) {
            val networkName = state.selectedNetworkName
            AlertDialog(
                onDismissRequest = { showMarkAllReadDialog = false },
                title = {
                    Text(
                        if (networkName == null) {
                            stringResource(R.string.mark_all_read_dialog_title_all)
                        } else {
                            stringResource(R.string.mark_all_read_dialog_title_network, networkName)
                        },
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rules.restrictsMembership) {
                            Text(stringResource(R.string.chatlist_views_mark_all, chatViewDisplayName(chatViews.saved, chatViews.activeId)))
                        }
                        Text(
                            pluralStringResource(
                                R.plurals.mark_all_read_dialog_message,
                                state.scopedUnreadCount,
                                state.scopedUnreadCount,
                            ),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        colors = readableTextButtonColors(),
                        onClick = {
                            showMarkAllReadDialog = false
                            onMarkAllRead()
                        },
                        modifier = Modifier.testTag("drawer_mark_all_read_confirm"),
                    ) {
                        Text(stringResource(R.string.mark_all_read_confirm))
                    }
                },
                dismissButton = {
                    TextButton(colors = readableTextButtonColors(), onClick = { showMarkAllReadDialog = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        if (confirmRemoval && selectedRows.isNotEmpty()) {
            val onConfirmRemoval = {
                onDeleteBuffers(selectedRows)
                confirmRemoval = false
                selectedIds = emptyList()
            }
            if (selectedRows.size == 1) {
                DeleteConfirmDialog(
                    row = selectedRows.single(),
                    onConfirm = onConfirmRemoval,
                    onDismiss = { confirmRemoval = false },
                )
            } else {
                MultiDeleteConfirmDialog(selectedRows, onConfirmRemoval) { confirmRemoval = false }
            }
        }
        swipeRemoval?.let { row ->
            DeleteConfirmDialog(
                row = row,
                onConfirm = {
                    swipeRemoval?.let {
                        swipeRemoval = null
                        onDeleteBuffers(listOf(it))
                    }
                },
                onDismiss = { swipeRemoval = null },
            )
        }
    }
}

internal fun shouldOpenOnboarding(
    state: ChatListState,
    suppressed: Boolean = false,
): Boolean = !suppressed && !state.loading && state.networks.isEmpty() && !state.onboardingComplete

internal val ChatListState.isNormalChatListReady: Boolean
    get() = !loading && !shouldOpenOnboarding(this)

@Composable
private fun NetworkActivityMenuItem(
    showDot: Boolean,
    onClick: () -> Unit,
) {
    val newActivity = stringResource(R.string.network_activity_new)
    DropdownMenuItem(
        text = { Text(stringResource(R.string.network_activity_title)) },
        leadingIcon = { Icon(Icons.Outlined.Lan, contentDescription = null, modifier = Modifier.testTag("chatlist_network_activity_icon")) },
        trailingIcon =
            if (showDot) {
                { Badge(containerColor = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("chatlist_network_activity_menu_dot")) }
            } else {
                null
            },
        modifier =
            Modifier.testTag("chatlist_network_activity").semantics {
                if (showDot) stateDescription = newActivity
            },
        onClick = onClick,
    )
}

@Composable
private fun Modifier.folderCapsuleBackdrop(
    backdrop: SurfaceBackdropSource?,
    shape: Shape = MotdShapes.channelAvatar,
): Modifier {
    val effects = io.github.trevarj.motd.ui.theme.LocalSurfaceEffects.current
    val settings = effects[io.github.trevarj.motd.data.prefs.EffectSurface.CHAT_LIST]
    val tint = chatListRowContainer(ChatListRowVisualState.UNREAD, MaterialTheme.colorScheme)
    if (backdrop == null) {
        return background(
            tint.copy(
                alpha =
                    io.github.trevarj.motd.ui.theme
                        .backingAlpha(settings.opacityPercent / 100f, effects.enabled),
            ),
            shape,
        )
    }
    return surfaceBackdrop(backdrop, tint, settings.opacityPercent, settings.blurPercent, effects.enabled, shape)
}

@Composable
internal fun FolderTabStrip(
    folders: List<PresentedChatFolder>,
    allSummary: ChatFolderSummary,
    showAllTab: Boolean,
    dickordSummary: ChatFolderSummary?,
    activityEnabled: Boolean,
    mentionsCount: Int,
    mentionsIncomplete: Boolean,
    selectedFolderId: Long?,
    onSelect: (Long?) -> Unit,
    onOpenDickord: () -> Unit,
    onOpenActivity: () -> Unit,
    activitySelected: Boolean = false,
    backdrop: SurfaceBackdropSource? = null,
    views: ChatViewSession? = null,
    onSelectView: (String) -> Unit = {},
) {
    val pinned = views?.takeIf { it.saved.pinnedIds.isNotEmpty() }
    val backing = remember { FolderSelectionBacking() }
    val destination =
        backing.destination(
            when {
                activitySelected -> "activity"
                pinned != null -> "view_${pinned.activeId}"
                else -> selectedFolderId?.toString() ?: "all"
            },
        )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .folderCapsuleBackdrop(backdrop)
                .clip(MotdShapes.channelAvatar)
                .testTag("chatlist_folder_capsule"),
    ) {
        Row(
            modifier =
                with(destination) {
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup()
                        .testTag("chatlist_folder_tabs")
                        .padding(horizontal = 12.dp)
                        .paint(MaterialTheme.colorScheme.secondaryContainer)
                },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (pinned != null) {
                val pins = pinned.saved.pinnedIds
                val ids = remember(pins, pinned.activeId) { if (pinned.activeId in pins) pins else pins + pinned.activeId }
                key(pins) {
                    ids.forEach { id ->
                        key(id) {
                            FolderPillTab(destination, { onSelectView(id) }, "view_$id") {
                                FolderTabLabel(name = chatViewDisplayName(pinned.saved, id), selected = id == pinned.activeId, modifier = it)
                            }
                        }
                    }
                }
            } else if (showAllTab) {
                FolderPillTab(
                    destination = destination,
                    onClick = { onSelect(null) },
                    key = "all",
                ) {
                    FolderTabLabel(
                        name = stringResource(R.string.folders_all),
                        summary = allSummary,
                        selected = selectedFolderId == null && !activitySelected,
                        modifier = it,
                        icon = { Icon(Icons.Outlined.Forum, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    )
                }
            }
            if (activityEnabled) {
                FolderPillTab(
                    destination = destination,
                    onClick = onOpenActivity,
                    key = "activity",
                ) {
                    Row(
                        modifier =
                            it
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.activity_title), style = MaterialTheme.typography.labelLarge)
                        if (mentionsCount > 0) MentionBadge(mentionsCount, lowerBound = mentionsIncomplete)
                    }
                }
            }
            dickordSummary?.let { summary ->
                FolderPillTab(
                    destination = destination,
                    onClick = onOpenDickord,
                    key = "discord",
                ) {
                    FolderTabLabel(
                        name = stringResource(R.string.dickord_badge),
                        summary = summary,
                        selected = false,
                        modifier = it,
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_discord),
                                contentDescription = null,
                                modifier = Modifier.width(24.dp).height(18.dp),
                            )
                        },
                    )
                }
            }
            val folderTabs = if (pinned == null) folders else emptyList()
            folderTabs.forEach { folder ->
                val key = folder.folder.id.toString()
                val selected = destination.key == key
                FolderPillTab(
                    destination = destination,
                    onClick = { onSelect(folder.folder.id) },
                    key = key,
                ) {
                    FolderTabLabel(
                        name = folder.folder.displayName,
                        summary = folder.summary,
                        selected = selected,
                        modifier = it,
                        icon = {
                            FolderChoiceIcon(folder, Modifier.testTag("chatlist_folder_tab_icon_${folder.folder.id}"))
                        },
                    )
                }
            }
        }
        if (pinned != null && folders.isNotEmpty()) {
            FolderSelector(folders, allSummary, showAllTab, selectedFolderId, onSelect)
        }
    }
}

@Composable
private fun FolderChoiceIcon(
    folder: PresentedChatFolder?,
    modifier: Modifier = Modifier,
) {
    if (folder == null) {
        Icon(Icons.Outlined.FolderOpen, null, modifier.size(20.dp))
    } else {
        FolderIcon(
            FolderIconRef(folder.folder.iconKind, folder.folder.iconKey),
            contentDescription = null,
            tint = LocalContentColor.current,
            modifier = modifier.size(20.dp),
        )
    }
}

@Composable
private fun FolderSelector(
    folders: List<PresentedChatFolder>,
    allSummary: ChatFolderSummary,
    showAll: Boolean,
    selectedFolderId: Long?,
    onSelect: (Long?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = folders.firstOrNull { it.folder.id == selectedFolderId }
    val all = stringResource(R.string.folders_all)
    val name = current?.folder?.displayName ?: all
    val label = stringResource(R.string.folders_selector, name)
    Box {
        Row(
            modifier =
                Modifier
                    .width(144.dp)
                    .heightIn(min = 48.dp)
                    .testTag("chatlist_folder_selector")
                    .semantics { contentDescription = label }
                    .clip(MotdShapes.channelAvatar)
                    .clickable(role = Role.Button) { open = true }
                    .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FolderChoiceIcon(current)
            Text(
                name,
                modifier = Modifier.weight(1f).revealOnChange(selectedFolderId),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FolderActivityBadge(current?.summary ?: allSummary, backing = chatListRowContainer(ChatListRowVisualState.UNREAD, MaterialTheme.colorScheme))
            UiDropdownTrailingIcon(open, Modifier.size(20.dp))
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }.selectableGroup()) {
            @Composable
            fun Choice(folder: PresentedChatFolder?) {
                val id = folder?.folder?.id
                val chosen = id == selectedFolderId
                DropdownMenuItem(
                    text = { Text(folder?.folder?.displayName ?: all, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { FolderChoiceIcon(folder) },
                    trailingIcon = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FolderActivityBadge(folder?.summary ?: allSummary, backing = MaterialTheme.colorScheme.surfaceContainerLow)
                            if (chosen) Icon(Icons.Filled.Check, null, Modifier.size(20.dp))
                        }
                    },
                    onClick = {
                        open = false
                        if (!chosen) onSelect(id)
                    },
                    modifier =
                        Modifier.testTag("chatlist_folder_choice_${id ?: "all"}").semantics {
                            role = Role.RadioButton
                            selected = chosen
                        },
                )
            }
            if (showAll) Choice(null)
            folders.forEach { Choice(it) }
        }
    }
}

@Composable
internal fun ActivityPinnedRow(
    count: Int,
    incomplete: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("chatlist_pinned_activity"),
        shape = MotdShapes.channelAvatar,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(stringResource(R.string.activity_title), modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (count > 0) MentionBadge(count, lowerBound = incomplete)
        }
    }
}

@Composable
private fun FolderPillTab(
    destination: FolderSelectionBacking.Destination,
    onClick: () -> Unit,
    key: String,
    content: @Composable (Modifier) -> Unit,
) {
    val selected = destination.key == key
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    LaunchedEffect(selected) {
        if (selected) bringIntoViewRequester.bringIntoView()
    }
    Box(
        modifier =
            Modifier
                .bringIntoViewRequester(bringIntoViewRequester)
                .clip(MotdShapes.channelAvatar)
                .selectable(selected = selected, role = Role.Tab) {
                    destination.request(key)
                    onClick()
                }.heightIn(min = 48.dp)
                .testTag("chatlist_folder_tab_$key"),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content(Modifier.testTag("chatlist_folder_tab_pill_$key").then(if (selected) destination.anchor else Modifier))
        }
    }
}

@Composable
private fun FolderTabLabel(
    name: String,
    selected: Boolean,
    modifier: Modifier,
    summary: ChatFolderSummary? = null,
    icon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier =
            modifier
                .widthIn(min = 48.dp)
                .heightIn(min = 40.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.invoke()
        Text(
            text = name,
            modifier = Modifier.widthIn(max = 144.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (summary != null) {
            FolderActivityBadge(
                summary,
                selected = selected,
                backing = if (selected) MaterialTheme.colorScheme.secondaryContainer else chatListRowContainer(ChatListRowVisualState.UNREAD, MaterialTheme.colorScheme),
            )
        }
    }
}

@Composable
private fun FolderActivityBadge(
    summary: ChatFolderSummary,
    selected: Boolean = false,
    backing: Color = MaterialTheme.colorScheme.surface,
) {
    val presentation = LocalBadgePresentation.current
    when {
        summary.mentionCount > 0 && presentation.mentions != MentionBadgeStyle.OFF -> MentionBadge(count = summary.mentionCount, lowerBound = summary.mentionIncomplete)
        summary.unreadCount > 0 -> UnreadBadge(count = summary.unreadCount, style = presentation.navigationUnread, lowerBound = summary.unreadIncomplete, backing = backing)
        summary.advertisedActivity -> AdvertisedActivityDot(color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary)
        summary.historyIncomplete -> HistoryIncompleteBadge(color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Signals that move the chat list between "reorders are watched" and "reorders are replayed". */
internal enum class ChatListPlacementSignal {
    /** The pane's own destination reached RESUMED: on screen, on top, and being drawn. */
    PaneResumed,

    /** The pane left RESUMED: navigated away from, backgrounded, or covered mid-transition. */
    PaneHidden,

    /** A frame was rendered while resumed, so whatever data was pending has already landed. */
    FrameRendered,
}

/**
 * Whether a chat-list row that changes position should spring there or simply appear there.
 *
 * Composition outlives visibility: the pane stays composed across Home/recents and across the
 * navigation transition that covers it, and `collectAsStateWithLifecycle` parks collection while
 * it is away. Every reorder accumulated in that window therefore arrives as a single catch-up
 * snapshot the moment collection restarts. Animating that snapshot replays minutes of unseen
 * activity as one shuffle, which is the stale reorder this gate exists to suppress.
 */
internal data class ChatListPlacementGate(
    val visible: Boolean = false,
    val rendered: Boolean = false,
) {
    /** Only a resumed pane that has already drawn its catch-up snapshot may animate placement. */
    val animatesPlacement: Boolean get() = visible && rendered
}

internal fun reduceChatListPlacement(
    gate: ChatListPlacementGate,
    signal: ChatListPlacementSignal,
): ChatListPlacementGate =
    when (signal) {
        // Re-entering visibility always re-arms from scratch, so the catch-up snapshot snaps again.
        ChatListPlacementSignal.PaneResumed -> {
            if (gate.visible) gate else ChatListPlacementGate(visible = true, rendered = false)
        }

        ChatListPlacementSignal.PaneHidden -> {
            ChatListPlacementGate(visible = false, rendered = false)
        }

        // Frames rendered while hidden prove nothing about what the user saw.
        ChatListPlacementSignal.FrameRendered -> {
            if (gate.visible) gate.copy(rendered = true) else gate
        }
    }

/**
 * Chat-list rows fade for inserts/removals and spring to their new position when activity
 * re-sorts them under a watching user. Keys are stable buffer ids, so a row springs even when the
 * move crosses a pinned/friends/recent/fools boundary. Reorders the user could not have seen are
 * applied without placement animation; see [ChatListPlacementGate].
 */
internal object ChatListItemMotion {
    val fadeInSpec: FiniteAnimationSpec<Float> = MotdMotion.microFadeIn
    val fadeOutSpec: FiniteAnimationSpec<Float> = MotdMotion.microFadeOut

    /** The spec every row-level `animateItem` reads; null means "move without animating". */
    fun placementSpec(gate: ChatListPlacementGate): FiniteAnimationSpec<IntOffset>? = if (gate.animatesPlacement) MotdMotion.rowPlacement else null

    /**
     * Tracks the pane's own destination lifecycle rather than treating "still composed" as
     * visible, mirroring the chat screen's foreground gate. Arming is deferred by two frame
     * boundaries: the first carries the restarted flow's catch-up snapshot through layout
     * unanimated, the second leaves a frame of slack for a snapshot that lands a beat later.
     * Without a frame clock (pane composed but never drawn) the gate simply stays closed, which
     * is the safe direction.
     */
    @Composable
    fun rememberPlacementSpec(): FiniteAnimationSpec<IntOffset>? {
        val lifecycleOwner = LocalLifecycleOwner.current
        var gate by remember(lifecycleOwner) { mutableStateOf(ChatListPlacementGate()) }
        DisposableEffect(lifecycleOwner) {
            val observer =
                LifecycleEventObserver { _, event ->
                    val signal =
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> ChatListPlacementSignal.PaneResumed

                            Lifecycle.Event.ON_PAUSE,
                            Lifecycle.Event.ON_STOP,
                            Lifecycle.Event.ON_DESTROY,
                            -> ChatListPlacementSignal.PaneHidden

                            else -> null
                        }
                    if (signal != null) gate = reduceChatListPlacement(gate, signal)
                }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        LaunchedEffect(gate.visible) {
            if (!gate.visible) return@LaunchedEffect
            withFrameNanos { }
            withFrameNanos { }
            gate = reduceChatListPlacement(gate, ChatListPlacementSignal.FrameRendered)
        }
        return placementSpec(gate)
    }
}

@Composable
private fun queryPresence(
    states: State<Map<PresenceKey, PresenceState>>?,
    key: PresenceKey?,
): PresenceState? = if (states == null || key == null) null else remember(states, key) { derivedStateOf { states.value[key] } }.value

@Composable
private fun ChatList(
    presentation: FolderChatListPresentation,
    chatViews: ChatViewSession,
    drawerRows: List<DrawerRow>,
    showViewEmpty: Boolean,
    networkUnavailable: Boolean,
    onChooseView: () -> Unit,
    archivedRows: List<ChatListRow>,
    invitations: List<ChatListInvitation>,
    archiveMode: Boolean,
    swipeAction: ChatListSwipeAction,
    invitationMode: Boolean,
    archiveRevealSignal: Int,
    onOpenArchive: () -> Unit,
    onOpenInvitations: () -> Unit,
    onAcceptInvitation: (Long) -> Unit,
    onIgnoreInvitation: (Long) -> Unit,
    queryPresenceKeys: Map<Long, PresenceKey>,
    presenceStates: StateFlow<Map<PresenceKey, PresenceState>>?,
    observeRowTyping: ((ChatListRow) -> StateFlow<List<String>>?)?,
    syncIndicators: Map<Long, ChatListSyncIndicator>,
    recoveringActivityIds: Set<Long>,
    friends: Set<String>,
    multiNetwork: Boolean,
    onOpenBuffer: (Long) -> Unit,
    onPreview: ((Long) -> Unit)?,
    onReviewSend: ((Long, Long, Long) -> Unit)?,
    onSwipe: (ChatListRow) -> Unit,
    onReorderAnchored: (List<Long>) -> Unit,
    allowAnchorReorder: Boolean,
    onSetFolderExpanded: (Long, Boolean) -> Unit,
    onOpenFolderEditor: (Long) -> Unit,
    activeBufferId: Long?,
    selectedIds: Set<Long>,
    selectionActive: Boolean,
    onToggleSelection: (Long) -> Unit,
    onStartSelection: (Long) -> Unit,
    onRemoveSelection: (Collection<Long>) -> Unit,
    scrollToTopSignal: Int,
    topContentPaddingPx: Int,
    folderBackdrop: SurfaceBackdropSource?,
    foolsExpansion: MutableStateFlow<Boolean>,
) {
    val presence = if (queryPresenceKeys.isEmpty()) null else presenceStates?.collectAsStateWithLifecycle()
    val authoritativeAnchorIds = remember(presentation.anchored) { presentation.anchored.map(ChatListRow::bufferId) }
    // Discard pending moves when the visible anchor order changes, not when a row's content changes.
    var anchoredIds by remember(authoritativeAnchorIds, allowAnchorReorder) { mutableStateOf(authoritativeAnchorIds) }
    val anchoredRows =
        remember(presentation.anchored, anchoredIds) {
            if (anchoredIds == authoritativeAnchorIds) {
                presentation.anchored
            } else {
                val rowsById = presentation.anchored.associateBy(ChatListRow::bufferId)
                anchoredIds.map(rowsById::getValue)
            }
        }
    val sections =
        remember(presentation.remaining, anchoredRows) {
            if (anchoredRows.isEmpty()) presentation.remaining else presentation.remaining.copy(anchored = anchoredRows)
        }

    fun moveAnchor(
        id: Long,
        delta: Int,
    ) {
        anchoredIds = moveAnchoredChat(anchoredIds, id, delta)
    }

    val foolsExpanded by foolsExpansion.collectAsStateWithLifecycle()
    val listState = key(chatViews.activeId, chatViews.networkId) { rememberLazyListState() }
    var handledScrollToTopSignal by rememberSaveable { mutableIntStateOf(scrollToTopSignal) }
    LaunchedEffect(scrollToTopSignal) {
        if (handledScrollToTopSignal != scrollToTopSignal) {
            listState.scrollToItem(0)
            handledScrollToTopSignal = scrollToTopSignal
        }
    }
    // Resolved once so every row in every section shares one placement decision per frame.
    val placementSpec = ChatListItemMotion.rememberPlacementSpec()
    val scope = rememberCoroutineScope()
    val actionableInvitationCount = invitations.count(ChatListInvitation::actionable)
    // LazyColumn re-anchors to the first visible item's key when the dataset changes, so a row
    // promoted to the top would land above a viewport resting at the true top and stay hidden
    // until the user scrolls up to find it. Re-pin index 0 in the same remeasure that presents
    // the new order: the promoted row surfaces in place and the rows it displaced spring down
    // via their placement animation. Scroll state is peeked without observation because this is
    // a same-frame decision, not a recomposition dependency.
    val topItemKey =
        chatListTopItemKey(
            invitationMode,
            invitations,
            actionableInvitationCount,
            sections,
            presentation.folders,
            presentation.pinned,
            presentation.anchored,
            showViewEmpty,
        )
    val topItemTracker = remember { ChatListTopItemTracker(topItemKey) }
    if (topItemTracker.key != topItemKey) {
        val repin =
            Snapshot.withoutReadObservation {
                shouldRepinChatListTop(
                    previousTopKey = topItemTracker.key,
                    topKey = topItemKey,
                    canScrollBackward = listState.canScrollBackward,
                    scrollInProgress = listState.isScrollInProgress,
                )
            }
        topItemTracker.key = topItemKey
        if (repin) listState.requestScrollToItem(0)
    }
    val hasActiveRows = presentation.rows.isNotEmpty() || actionableInvitationCount > 0
    val hasArchivedRows = archivedRows.isNotEmpty()
    var archiveFolderHeightPx by remember { mutableIntStateOf(0) }
    // Input can arrive after measurement but before the next recomposition.
    val archiveFolderGeometry by remember { derivedStateOf { ArchiveFolderPullGeometry(archiveFolderHeightPx.toFloat()) } }
    val archiveFolderPullEligible = !archiveMode && !invitationMode && hasActiveRows && hasArchivedRows
    val archivedOnly = !archiveMode && !invitationMode && !hasActiveRows && hasArchivedRows
    var archivePullState by remember { mutableStateOf(ArchiveFolderPullState()) }
    var archivePendingRelease by remember { mutableStateOf<ArchiveFolderPullEvent.Release?>(null) }
    var archiveDisplayExposurePx by remember { mutableFloatStateOf(0f) }
    val archivePullVisible by remember { derivedStateOf { archiveDisplayExposurePx > 0f } }
    var archiveSettleJob by remember { mutableStateOf<Job?>(null) }
    var archiveHoldJob by remember { mutableStateOf<Job?>(null) }
    var archiveLanding by remember { mutableStateOf<MutableFloatState?>(null) }
    var archiveAnnouncement by remember { mutableStateOf<String?>(null) }
    var handledArchiveRevealSignal by remember { mutableIntStateOf(archiveRevealSignal) }
    val view = LocalView.current
    val archivedRevealedAnnouncement = stringResource(R.string.chatlist_archived_revealed_announcement)
    val archivedHiddenAnnouncement = stringResource(R.string.chatlist_archived_hidden_announcement)

    fun settleArchivePull(targetPx: Float) {
        if (archiveSettleJob != null) return
        val initial = archiveDisplayExposurePx
        if (!archiveFolderGeometry.isValid || targetPx == initial || scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            archiveDisplayExposurePx = targetPx
            return
        }
        val remaining = abs(targetPx - initial) / archiveFolderGeometry.rowPx
        archiveSettleJob =
            scope.launch {
                animate(
                    initialValue = initial,
                    targetValue = targetPx,
                    animationSpec = MotdMotion.archiveSettleSpec(remaining),
                ) { value, _ ->
                    archiveDisplayExposurePx = value
                }
                archiveDisplayExposurePx = targetPx
                archiveSettleJob = null
            }
    }

    fun cancelArchiveSettle() {
        archiveSettleJob?.cancel()
        archiveSettleJob = null
    }

    fun dispatchArchiveEvent(event: ArchiveFolderPullEvent): ArchiveFolderPullResult {
        val previousHoldStart = archivePullState.holdStartedAtMs
        val previousGestureId = archivePullState.gestureId
        val result = reduceArchiveFolderPull(archivePullState, event, archiveFolderGeometry)
        if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED && result.state.phase != ArchiveFolderPullPhase.REVEALED) {
            archiveLanding = null
        }
        archivePullState = result.state
        val holdStart = result.state.holdStartedAtMs
        if (result.state.phase != ArchiveFolderPullPhase.ARMED || !result.state.gestureActive ||
            holdStart != previousHoldStart || result.state.gestureId != previousGestureId
        ) {
            archiveHoldJob?.cancel()
            archiveHoldJob = null
            if (holdStart != null && result.state.gestureActive && archivePendingRelease == null) {
                val gestureId = result.state.gestureId
                archiveHoldJob =
                    scope.launch {
                        delay((ArchiveFolderPull.HoldMillis - (SystemClock.uptimeMillis() - holdStart)).coerceAtLeast(0L))
                        // Read live state and measured geometry, not the frame that armed the pull.
                        if (archivePendingRelease == null && archivePullState.gestureActive &&
                            archivePullState.gestureId == gestureId && archivePullState.holdStartedAtMs == holdStart
                        ) {
                            archiveHoldJob = null
                            val revealed = dispatchArchiveEvent(ArchiveFolderPullEvent.Tick(SystemClock.uptimeMillis(), gestureId))
                            if (revealed.state.phase == ArchiveFolderPullPhase.REVEALED) settleArchivePull(revealed.state.exposurePx)
                        }
                    }
            }
        }
        result.effects.forEach { effect ->
            when (effect) {
                ArchiveFolderPullEffect.HapticThresholdActivated -> {
                    view.performThresholdHaptic()
                }

                ArchiveFolderPullEffect.HapticRevealActivated -> {
                    ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.CONFIRM)
                    if (scope.coroutineContext[MotionDurationScale]?.scaleFactor != 0f) {
                        archiveLanding = mutableFloatStateOf(ArchiveLandingStart)
                    }
                }

                ArchiveFolderPullEffect.AnnounceShown -> {
                    archiveAnnouncement = archivedRevealedAnnouncement
                }

                ArchiveFolderPullEffect.AnnounceHidden -> {
                    archiveAnnouncement = archivedHiddenAnnouncement
                }
            }
        }
        return result
    }

    fun revealArchivedFolder() {
        cancelArchiveSettle()
        archiveDisplayExposurePx = dispatchArchiveEvent(ArchiveFolderPullEvent.RevealAccessibilityAction).state.exposurePx
    }

    fun applyArchiveFolderPull(
        deltaY: Float,
        atTop: Boolean,
    ): Float {
        cancelArchiveSettle()
        val result =
            dispatchArchiveEvent(
                ArchiveFolderPullEvent.DragDelta(deltaY, SystemClock.uptimeMillis(), ArchiveFolderPullSource.USER_INPUT, atTop),
            )
        archiveDisplayExposurePx = result.state.exposurePx
        return result.consumedY
    }

    archiveLanding?.let { landing ->
        LaunchedEffect(landing) {
            animate(ArchiveLandingStart, 0f, animationSpec = ArchiveLandingSpec) { value, _ -> landing.floatValue = value }
            archiveLanding = null
        }
    }

    LaunchedEffect(archiveFolderPullEligible) {
        if (!archiveFolderPullEligible) {
            archivePendingRelease = null
            cancelArchiveSettle()
            archiveDisplayExposurePx = 0f
            dispatchArchiveEvent(ArchiveFolderPullEvent.Reset)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            archiveHoldJob?.cancel()
            archiveSettleJob?.cancel()
        }
    }

    LaunchedEffect(archiveRevealSignal, archiveFolderPullEligible, archivedOnly, archiveFolderGeometry) {
        if (archiveRevealSignal == handledArchiveRevealSignal || archiveMode || !archiveFolderGeometry.isValid) return@LaunchedEffect
        if (archivedOnly) {
            handledArchiveRevealSignal = archiveRevealSignal
            return@LaunchedEffect
        }
        if (!archiveFolderPullEligible) return@LaunchedEffect
        revealArchivedFolder()
        handledArchiveRevealSignal = archiveRevealSignal
    }

    val currentDispatchArchiveEvent by rememberUpdatedState(::dispatchArchiveEvent)
    val currentApplyArchiveFolderPull by rememberUpdatedState(::applyArchiveFolderPull)
    val currentSettleArchivePull by rememberUpdatedState(::settleArchivePull)
    val currentArchiveFolderPullEligible by rememberUpdatedState(archiveFolderPullEligible)
    val archiveFolderPullConnection =
        remember(listState) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || !currentArchiveFolderPullEligible) return Offset.Zero
                    // The completed pull owns its queued deltas until the next pointer-down.
                    if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED && !archivePullState.gestureStartedRevealed) {
                        return Offset(0f, available.y)
                    }
                    if (archiveSettleJob != null) return Offset.Zero
                    if (available.y < 0f && archivePullState.phase == ArchiveFolderPullPhase.REVEALED) {
                        val result =
                            scrollRevealedArchiveFolder(
                                archiveDisplayExposurePx,
                                available.y,
                                archiveFolderGeometry,
                            )
                        archiveDisplayExposurePx = result.exposurePx
                        if (result.hidden) currentDispatchArchiveEvent(ArchiveFolderPullEvent.RevealedRowHidden)
                        return Offset(0f, result.consumedY)
                    }
                    return if (available.y < 0f && archivePullState.gestureActive && archiveDisplayExposurePx > 0f) {
                        Offset(0f, currentApplyArchiveFolderPull(available.y, true))
                    } else {
                        Offset.Zero
                    }
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || !currentArchiveFolderPullEligible) return Offset.Zero
                    if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED && !archivePullState.gestureStartedRevealed) {
                        return Offset(0f, available.y)
                    }
                    if (archiveSettleJob != null) return Offset.Zero
                    if (available.y > 0f && !listState.canScrollBackward &&
                        archivePullState.phase == ArchiveFolderPullPhase.REVEALED
                    ) {
                        val result =
                            scrollRevealedArchiveFolder(
                                archiveDisplayExposurePx,
                                available.y,
                                archiveFolderGeometry,
                            )
                        archiveDisplayExposurePx = result.exposurePx
                        return Offset(0f, result.consumedY)
                    }
                    return if (available.y > 0f && !listState.canScrollBackward && archivePullState.gestureActive) {
                        Offset(0f, currentApplyArchiveFolderPull(available.y, true))
                    } else {
                        Offset.Zero
                    }
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    // LazyColumn drains its queued user deltas before this callback, including
                    // the final move batched with pointer-up. A cancel never queues a release.
                    val release = archivePendingRelease
                    if (currentArchiveFolderPullEligible && release != null) {
                        archivePendingRelease = null
                        val result = currentDispatchArchiveEvent(release)
                        currentSettleArchivePull(archiveFolderPullSettleTarget(result.state, archiveFolderGeometry))
                    }
                    return if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED && !archivePullState.gestureStartedRevealed) available else Velocity.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity = Velocity.Zero
            }
        }
    val revealArchiveActionLabel = stringResource(R.string.chatlist_archived_reveal_action)

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .nestedScroll(archiveFolderPullConnection)
                .pointerInput(archiveFolderPullEligible) {
                    if (!archiveFolderPullEligible) return@pointerInput
                    try {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            // A fresh gesture may tap or scroll a completed folder; the reveal gesture may not.
                            archivePendingRelease = null
                            if (archiveSettleJob != null) {
                                cancelArchiveSettle()
                                if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED) archiveDisplayExposurePx = archiveFolderGeometry.rowPx
                            }
                            currentDispatchArchiveEvent(ArchiveFolderPullEvent.StartGesture(SystemClock.uptimeMillis()))
                            if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED) return@awaitEachGesture
                            // Measurement and armed feedback must not restart this release observer.
                            // Child drag consumption is scrolling, not cancellation; never consume here.
                            var scrollDragObserved = false
                            var pointerEvent = awaitPointerEvent(PointerEventPass.Final)
                            while (pointerEvent.changes.any { it.pressed }) {
                                if (
                                    pointerEvent.changes.any {
                                        it.isConsumed && abs(it.position.y - it.previousPosition.y) > abs(it.position.x - it.previousPosition.x)
                                    }
                                ) {
                                    scrollDragObserved = true
                                }
                                pointerEvent = awaitPointerEvent(PointerEventPass.Final)
                            }
                            // Stop holding at the real UP/CANCEL, before queued list deltas drain.
                            archiveHoldJob?.cancel()
                            archiveHoldJob = null
                            // Compose synthesizes a Release without a native event for ACTION_CANCEL.
                            // Native UP and CANCEL finish the gesture without activating an unfinished hold.
                            // Consumption identifies a queued list drag, not cancellation.
                            val event =
                                if (pointerEvent.motionEvent?.actionMasked == MotionEvent.ACTION_UP) {
                                    ArchiveFolderPullEvent.Release(SystemClock.uptimeMillis())
                                } else {
                                    ArchiveFolderPullEvent.Cancel
                                }
                            if (event is ArchiveFolderPullEvent.Release && scrollDragObserved) {
                                archivePendingRelease = event
                            } else {
                                archivePendingRelease = null
                                val result = currentDispatchArchiveEvent(event)
                                currentSettleArchivePull(archiveFolderPullSettleTarget(result.state, archiveFolderGeometry))
                            }
                        }
                    } finally {
                        archiveHoldJob?.cancel()
                        archiveHoldJob = null
                        archivePendingRelease = null
                        if (archivePullState.gestureActive) {
                            val result = currentDispatchArchiveEvent(ArchiveFolderPullEvent.Cancel)
                            archiveDisplayExposurePx = result.state.exposurePx
                        }
                    }
                }.semantics {
                    if (archiveFolderPullEligible && archivePullState.phase != ArchiveFolderPullPhase.REVEALED) {
                        customActions =
                            listOf(
                                CustomAccessibilityAction(revealArchiveActionLabel) {
                                    revealArchivedFolder()
                                    true
                                },
                            )
                    }
                }.testTag("chatlist_archive_pull_target"),
    ) {
        ArchiveAccessibilityAnnouncement(archiveAnnouncement)

        Box(
            modifier = Modifier.fillMaxSize().then(folderBackdrop?.let { Modifier.captureSurfaceBackdrop(it).background(MaterialTheme.colorScheme.surface) } ?: Modifier),
        ) {
            val listContent: LazyListScope.() -> Unit = {
                if (invitationMode) {
                    if (invitations.isEmpty()) {
                        item(key = "invitations-empty") {
                            EmptyState(
                                icon = Icons.Outlined.Mail,
                                title = stringResource(R.string.chatlist_invitations_empty),
                                message = null,
                            )
                        }
                    } else {
                        items(invitations, key = { "invitation-${it.messageId}" }) { invitation ->
                            InvitationListItem(
                                invitation = invitation,
                                onJoin = { onAcceptInvitation(invitation.messageId) },
                                onIgnore = { onIgnoreInvitation(invitation.messageId) },
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            )
                        }
                    }
                } else {
                    if (anchoredRows.isNotEmpty()) {
                        item(key = "anchored-header") {
                            Box(Modifier.testTag("chatlist_anchored_header")) {
                                SectionHeader(stringResource(R.string.anchored_chats))
                            }
                        }
                        items(anchoredRows, key = { it.bufferId }) { row ->
                            AnchoredChatRow(
                                bufferId = row.bufferId,
                                canMoveUp = anchoredRows.first().bufferId != row.bufferId,
                                canMoveDown = anchoredRows.last().bufferId != row.bufferId,
                                enabled = allowAnchorReorder && !selectionActive,
                                onMove = { delta -> moveAnchor(row.bufferId, delta) },
                                onCommit = { if (allowAnchorReorder) onReorderAnchored(anchoredIds) },
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            ) {
                                SelectableChatListRow(
                                    row = row,
                                    presence = queryPresence(presence, queryPresenceKeys[row.bufferId]),
                                    isFriend = isFriendQuery(row, friends),
                                    multiNetwork = multiNetwork,
                                    onOpenBuffer = onOpenBuffer,
                                    archiveMode = archiveMode,
                                    swipeAction = swipeAction,
                                    selected = row.bufferId in selectedIds,
                                    active = row.bufferId == activeBufferId,
                                    selectionActive = selectionActive,
                                    onToggleSelection = onToggleSelection,
                                    onStartSelection = onStartSelection,
                                    onSwipe = { onSwipe(row) },
                                    syncIndicator = syncIndicators[row.bufferId] ?: ChatListSyncIndicator.NONE,
                                    activityRecoveryInProgress = row.bufferId in recoveringActivityIds,
                                    observeTyping = observeRowTyping,
                                    onPreview = onPreview,
                                    onReviewSend = onReviewSend,
                                )
                            }
                        }
                    }
                    if (actionableInvitationCount > 0) {
                        item(key = "invitations-folder") {
                            // Box wrapper (as for fools rows below) so the header items animate with
                            // their neighbor rows without threading a Modifier into each composable.
                            Box(
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            ) {
                                InvitationsFolder(
                                    count = invitations.size,
                                    actionableCount = actionableInvitationCount,
                                    onOpen = onOpenInvitations,
                                )
                            }
                        }
                    }
                    items(presentation.pinned, key = { it.bufferId }) { row ->
                        SelectableChatListRow(
                            row,
                            queryPresence(presence, queryPresenceKeys[row.bufferId]),
                            isFriend = isFriendQuery(row, friends),
                            multiNetwork,
                            onOpenBuffer,
                            archiveMode,
                            swipeAction = swipeAction,
                            selected = row.bufferId in selectedIds,
                            active = row.bufferId == activeBufferId,
                            selectionActive = selectionActive,
                            onToggleSelection = onToggleSelection,
                            onStartSelection = onStartSelection,
                            onSwipe = { onSwipe(row) },
                            syncIndicator = syncIndicators[row.bufferId] ?: ChatListSyncIndicator.NONE,
                            activityRecoveryInProgress = row.bufferId in recoveringActivityIds,
                            observeTyping = observeRowTyping,
                            onPreview = onPreview,
                            onReviewSend = onReviewSend,
                            modifier =
                                Modifier.animateItem(
                                    fadeInSpec = ChatListItemMotion.fadeInSpec,
                                    fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                    placementSpec = placementSpec,
                                ),
                        )
                    }
                    presentation.folders.forEach { folder ->
                        item(key = "folder-${folder.folder.id}") {
                            ChatFolderHeader(
                                folder = folder,
                                onToggle = {
                                    if (folder.expanded) onRemoveSelection(folder.children.map(ChatListRow::bufferId))
                                    onSetFolderExpanded(folder.folder.id, !folder.folder.expanded)
                                },
                                onEdit = { onOpenFolderEditor(folder.folder.id) },
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            )
                        }
                        if (folder.expanded) {
                            items(folder.children, key = { it.bufferId }) { row ->
                                SelectableChatListRow(
                                    row,
                                    queryPresence(presence, queryPresenceKeys[row.bufferId]),
                                    isFriend = isFriendQuery(row, friends),
                                    multiNetwork,
                                    onOpenBuffer,
                                    archiveMode,
                                    swipeAction = swipeAction,
                                    selected = row.bufferId in selectedIds,
                                    active = row.bufferId == activeBufferId,
                                    selectionActive = selectionActive,
                                    onToggleSelection = onToggleSelection,
                                    onStartSelection = onStartSelection,
                                    onSwipe = { onSwipe(row) },
                                    syncIndicator = syncIndicators[row.bufferId] ?: ChatListSyncIndicator.NONE,
                                    activityRecoveryInProgress = row.bufferId in recoveringActivityIds,
                                    observeTyping = observeRowTyping,
                                    onPreview = onPreview,
                                    onReviewSend = onReviewSend,
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = ChatListItemMotion.fadeInSpec,
                                            fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                            placementSpec = placementSpec,
                                        ),
                                )
                            }
                        }
                    }
                    if (sections.friends.isNotEmpty()) {
                        item(key = "friends-header") {
                            Box(
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            ) {
                                SectionHeader(stringResource(R.string.chatlist_friends))
                            }
                        }
                        items(sections.friends, key = { it.bufferId }) { row ->
                            SelectableChatListRow(
                                row,
                                queryPresence(presence, queryPresenceKeys[row.bufferId]),
                                isFriend = true,
                                multiNetwork,
                                onOpenBuffer,
                                archiveMode,
                                swipeAction = swipeAction,
                                selected = row.bufferId in selectedIds,
                                active = row.bufferId == activeBufferId,
                                selectionActive = selectionActive,
                                onToggleSelection = onToggleSelection,
                                onStartSelection = onStartSelection,
                                onSwipe = { onSwipe(row) },
                                syncIndicator = syncIndicators[row.bufferId] ?: ChatListSyncIndicator.NONE,
                                activityRecoveryInProgress = row.bufferId in recoveringActivityIds,
                                observeTyping = observeRowTyping,
                                onPreview = onPreview,
                                onReviewSend = onReviewSend,
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            )
                        }
                    }
                    sections.forEachRegularGroup { group, rows ->
                        if (group != null || sections.showRecentHeader) {
                            item(key = group?.key ?: "recent-header") {
                                Box(
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = ChatListItemMotion.fadeInSpec,
                                            fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                            placementSpec = placementSpec,
                                        ),
                                ) {
                                    if (group != null) {
                                        SectionHeader(group.label(drawerRows))
                                    } else {
                                        SectionHeader(stringResource(if (archiveMode || chatViews.activeRules.order == ChatViewOrder.RECENT) R.string.chatlist_recent else R.string.chatlist_views_chats))
                                    }
                                }
                            }
                        }
                        items(rows, key = { it.bufferId }) { row ->
                            SelectableChatListRow(
                                row,
                                queryPresence(presence, queryPresenceKeys[row.bufferId]),
                                isFriend = false,
                                multiNetwork && group?.networkId == null,
                                onOpenBuffer,
                                archiveMode,
                                swipeAction = swipeAction,
                                selected = row.bufferId in selectedIds,
                                active = row.bufferId == activeBufferId,
                                selectionActive = selectionActive,
                                onToggleSelection = onToggleSelection,
                                onStartSelection = onStartSelection,
                                onSwipe = { onSwipe(row) },
                                syncIndicator = syncIndicators[row.bufferId] ?: ChatListSyncIndicator.NONE,
                                activityRecoveryInProgress = row.bufferId in recoveringActivityIds,
                                observeTyping = observeRowTyping,
                                onPreview = onPreview,
                                onReviewSend = onReviewSend,
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            )
                        }
                    }
                    if (showViewEmpty) {
                        item(key = "view-empty") {
                            val attention = chatViews.activeId == BuiltInChatView.NEEDS_ATTENTION.id
                            val unread = chatViews.activeId == BuiltInChatView.UNREAD.id
                            val bots = chatViews.activeId == BuiltInChatView.BOTS.id
                            val hint =
                                when {
                                    networkUnavailable -> R.string.chatlist_views_empty_hint
                                    unread -> null
                                    attention -> R.string.chatlist_views_empty_attention
                                    bots -> R.string.chatlist_views_bots_hint
                                    else -> R.string.chatlist_views_empty_hint
                                }
                            EmptyState(
                                icon = if (bots) Icons.Outlined.Memory else Icons.Outlined.Tune,
                                title =
                                    stringResource(
                                        when {
                                            networkUnavailable -> R.string.chatlist_views_network_unavailable
                                            unread || attention -> R.string.chatlist_views_caught_up
                                            else -> R.string.chatlist_views_empty
                                        },
                                    ),
                                message = hint?.let { stringResource(it) },
                                modifier = Modifier.fillParentMaxHeight().testTag("chatlist_view_empty"),
                                actionLabel = stringResource(R.string.chatlist_views_choose),
                                onAction = onChooseView,
                            )
                        }
                    }
                    if (sections.fools.isNotEmpty()) {
                        item(key = "fools-header") {
                            Box(
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = ChatListItemMotion.fadeInSpec,
                                        fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                        placementSpec = placementSpec,
                                    ),
                            ) {
                                FoolsSectionHeader(
                                    count = sections.fools.size,
                                    expanded = foolsExpanded,
                                    onToggle = {
                                        if (foolsExpanded) onRemoveSelection(sections.fools.map(ChatListRow::bufferId))
                                        foolsExpansion.value = !foolsExpanded
                                    },
                                )
                            }
                        }
                        if (foolsExpanded) {
                            items(sections.fools, key = { it.bufferId }) { row ->
                                Box(
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = ChatListItemMotion.fadeInSpec,
                                                fadeOutSpec = ChatListItemMotion.fadeOutSpec,
                                                placementSpec = placementSpec,
                                            ),
                                ) {
                                    SelectableChatListRow(
                                        row = row,
                                        presence = queryPresence(presence, queryPresenceKeys[row.bufferId]),
                                        isFriend = false,
                                        multiNetwork = multiNetwork,
                                        onOpenBuffer = onOpenBuffer,
                                        archiveMode = archiveMode,
                                        swipeAction = swipeAction,
                                        selected = row.bufferId in selectedIds,
                                        active = row.bufferId == activeBufferId,
                                        selectionActive = selectionActive,
                                        onToggleSelection = onToggleSelection,
                                        onStartSelection = onStartSelection,
                                        onSwipe = { onSwipe(row) },
                                        syncIndicator = syncIndicators[row.bufferId] ?: ChatListSyncIndicator.NONE,
                                        activityRecoveryInProgress = row.bufferId in recoveringActivityIds,
                                        observeTyping = observeRowTyping,
                                        onPreview = onPreview,
                                        onReviewSend = onReviewSend,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            CompositionLocalProvider(LocalChatListTimeFormatter provides rememberRelativeChatTimeFormatter()) {
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag("chatlist_rows")
                            .graphicsLayer {
                                translationY =
                                    when {
                                        archivedOnly -> archiveFolderGeometry.rowPx
                                        archiveFolderPullEligible -> archiveDisplayExposurePx
                                        else -> 0f
                                    }
                            },
                    contentPadding = PaddingValues(top = with(LocalDensity.current) { topContentPaddingPx.toDp() }, bottom = 88.dp),
                    content = listContent,
                )
            }
        }

        if (archivedOnly || archiveFolderPullEligible) {
            ArchiveFolderCard(
                phase = if (archivedOnly) ArchiveFolderPullPhase.REVEALED else archivePullState.phase,
                exposurePx = { archiveDisplayExposurePx },
                geometry = archiveFolderGeometry,
                shelfEnabled = archiveFolderPullEligible,
                landing = if (archivedOnly) null else archiveLanding,
                count = archivedRows.size,
                onOpenArchive = onOpenArchive,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            val previousHeight = archiveFolderHeightPx
                            archiveFolderHeightPx = size.height
                            if (previousHeight > 0 && previousHeight != size.height) {
                                val scale = size.height.toFloat() / previousHeight
                                archivePullState = archivePullState.copy(exposurePx = archivePullState.exposurePx * scale)
                                archiveDisplayExposurePx *= scale
                                if (archiveSettleJob != null) {
                                    cancelArchiveSettle()
                                    archiveDisplayExposurePx =
                                        if (archivePullState.phase == ArchiveFolderPullPhase.REVEALED) size.height.toFloat() else 0f
                                }
                            }
                        }.graphicsLayer {
                            translationY =
                                topContentPaddingPx +
                                if (archivedOnly) 0f else archiveDisplayExposurePx - archiveFolderGeometry.rowPx
                        }.then(
                            if (!archivedOnly && !archivePullVisible) {
                                Modifier.clearAndSetSemantics { }
                            } else {
                                Modifier
                            },
                        ),
            )
        }

        if (!selectionActive && !invitationMode) {
            ViewportScrollToTopFab(
                listState = listState,
                sections = sections,
                pinned = presentation.pinned,
                folders = presentation.folders,
                showInvitationsFolder = actionableInvitationCount > 0,
                foolsExpanded = foolsExpanded,
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 88.dp),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ChatFolderHeader(
    folder: PresentedChatFolder,
    onToggle: () -> Unit,
    onEdit: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val expandLabel = stringResource(if (folder.expanded) R.string.folders_collapse else R.string.folders_expand)
    val editLabel = stringResource(R.string.folders_edit)
    val tint = remember(folder.folder.displayName) { Color.hsv((folderColorSeed(folder.folder.displayName).toUInt() % 360u).toFloat(), .55f, .72f) }
    var requested by remember(folder.folder.id) { mutableStateOf<Boolean?>(null) }
    val turn = remember(folder.expanded) { requested == folder.expanded }
    LaunchedEffect(folder.expanded) { requested = null }
    val toggle = {
        requested = !folder.expanded
        onToggle()
    }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(onClick = toggle, onLongClick = onEdit)
                .semantics {
                    stateDescription = expandLabel
                    customActions =
                        listOf(
                            CustomAccessibilityAction(expandLabel) {
                                toggle()
                                true
                            },
                        ) +
                        listOfNotNull(
                            onEdit?.let { edit ->
                                CustomAccessibilityAction(editLabel) {
                                    edit()
                                    true
                                }
                            },
                        )
                }.testTag("chatlist_folder_${folder.folder.id}")
                .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderIcon(
            FolderIconRef(folder.folder.iconKind, folder.folder.iconKey),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = tint,
        )
        Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Row {
                Text(folder.folder.displayName, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(folder.summary.visibleCount.toString(), style = MaterialTheme.typography.labelMedium)
            }
            if (!folder.expanded) {
                val emphasized = folder.summary.unreadCount > 0 || folder.summary.mentionCount > 0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    folder.summary.previewSender?.let { sender ->
                        SenderLabel(
                            sender = sender,
                            color = LocalNickColors.current.nick(sender, MaterialTheme.colorScheme.onSurfaceVariant),
                            unread = emphasized,
                            modifier = Modifier.testTag("chatlist_folder_preview_sender"),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        folder.summary.previewText.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    folder.summary.previewTime?.let {
                        val formatTimestamp = LocalChatListTimeFormatter.current ?: rememberRelativeChatTimeFormatter()
                        Text(formatTimestamp(it), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (!folder.expanded) {
            FolderActivityBadge(folder.summary)
        }
        val targetAngle = if (folder.expanded) 180f else 0f
        val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
        val angle by animateFloatAsState(targetAngle, if (turn) MotdMotion.microFadeIn else snap(), label = "folder disclosure")
        Icon(
            Icons.Filled.ExpandMore,
            contentDescription = null,
            modifier = Modifier.graphicsLayer { rotationZ = if (turn && scale?.scaleFactor != 0f) angle else targetAngle },
        )
    }
}

@Composable
private fun InvitationsFolder(
    count: Int,
    actionableCount: Int,
    onOpen: () -> Unit,
) {
    val detail =
        pluralStringResource(
            R.plurals.chatlist_invitations_pending_count,
            actionableCount,
            actionableCount,
        )
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .testTag("chatlist_invitations_folder")
                .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Mail, contentDescription = null, tint = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, minimumContrast = 3.0))
        Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
            Text(
                text = pluralStringResource(R.plurals.chatlist_invitations_count, count, count),
                fontWeight = FontWeight.Medium,
            )
            Text(text = detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InvitationListItem(
    invitation: ChatListInvitation,
    onJoin: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolved = !invitation.actionable
    val status =
        when (invitation.state) {
            InviteState.JOINING -> stringResource(R.string.chatlist_invitation_joining)
            InviteState.JOINED -> stringResource(R.string.chatlist_invitation_joined)
            InviteState.DISMISSED -> stringResource(R.string.chatlist_invitation_ignored)
            InviteState.FAILED -> stringResource(R.string.chatlist_invitation_failed)
            else -> stringResource(R.string.chatlist_invitation_pending)
        }
    Card(
        colors =
            androidx.compose.material3.CardDefaults
                .cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .alpha(if (resolved) 0.56f else 1f)
                .semantics { stateDescription = status }
                .testTag("chatlist_invitation_${invitation.messageId}"),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.chatlist_invitation_title, invitation.channel),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceContainerLow),
            )
            Text(
                text = stringResource(R.string.chatlist_invitation_from, invitation.inviter, invitation.networkName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (invitation.state == InviteState.FAILED) {
                Text(
                    text = stringResource(R.string.chatlist_invitation_failed_hint),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (invitation.actionable) {
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onJoin,
                        enabled = invitation.state != InviteState.JOINING,
                        modifier = Modifier.testTag("chatlist_invitation_join_${invitation.messageId}"),
                    ) {
                        Text(if (invitation.state == InviteState.JOINING) status else stringResource(R.string.chatlist_invitation_join))
                    }
                    OutlinedButton(
                        onClick = onIgnore,
                        modifier = Modifier.testTag("chatlist_invitation_ignore_${invitation.messageId}"),
                    ) {
                        Text(stringResource(R.string.chatlist_invitation_ignore))
                    }
                }
            } else {
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

private const val ArchiveLandingStart = -.6f
private val ArchiveLandingSpec =
    keyframes<Float> {
        durationMillis = 250
        val ease = Easing { t -> t * t * (3f - 2f * t) }
        ArchiveLandingStart at 0 using ease
        1f at 83 using ease
        -.18f at 183 using ease
    }

@Composable
private fun ArchiveFolderCard(
    count: Int,
    phase: ArchiveFolderPullPhase,
    exposurePx: () -> Float,
    geometry: ArchiveFolderPullGeometry,
    shelfEnabled: Boolean,
    landing: FloatState?,
    onOpenArchive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalSpacing.current
    val armed = phase == ArchiveFolderPullPhase.ARMED
    val committed = phase == ArchiveFolderPullPhase.REVEALED
    val activeProgress by animateFloatAsState(
        targetValue = if (armed) 1f else 0f,
        animationSpec = tween(durationMillis = 230, easing = FastOutLinearInEasing),
        label = "archive pull color",
    )
    val pullBackground = chatListRowContainer(ChatListRowVisualState.UNREAD, MaterialTheme.colorScheme)
    val backgroundColor = lerp(pullBackground, MaterialTheme.colorScheme.secondaryContainer, activeProgress)
    val contentColor = lerp(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.onSecondaryContainer, activeProgress)
    val hint = stringResource(R.string.chatlist_archived_pull_hint)
    val armedPrompt = stringResource(R.string.chatlist_archived_pull_armed)
    Row(
        modifier =
            modifier
                .graphicsLayer {
                    alpha = if (armed || committed) 1f else archiveFolderPullHintAlpha(exposurePx(), geometry)
                }.fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(LocalChatCardCornerStyle.current.cornerRadius(16.dp)))
                .background(backgroundColor)
                .then(if (shelfEnabled) Modifier.archiveShelf(geometry, exposurePx, landing) else Modifier)
                .then(
                    if (committed) {
                        Modifier.clickable(onClick = onOpenArchive).testTag("chatlist_archived_folder")
                    } else {
                        Modifier
                            .clearAndSetSemantics { stateDescription = if (phase == ArchiveFolderPullPhase.ARMED) armedPrompt else hint }
                            .testTag("chatlist_archived_pull_${phase.name.lowercase()}")
                    },
                ).defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 12.dp, vertical = spacing.chatListVPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(spacing.chatListAvatar)
                    .drawWithContent {
                        val pop = landing?.floatValue ?: 0f
                        drawCircle(
                            color = contentColor.copy(alpha = .14f + .1f * pop.coerceAtLeast(0f)),
                            radius = size.minDimension * (.5f + .07f * pop),
                        )
                        if (pop == 0f) {
                            drawContent()
                        } else {
                            scale(1f + .3f * pop) { this@drawWithContent.drawContent() }
                        }
                    }.testTag("chatlist_archived_icon_host"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (committed) Icons.Outlined.Archive else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = contentColor,
                modifier =
                    Modifier
                        .size(if (committed) 24.dp else 18.dp)
                        .graphicsLayer { rotationZ = if (committed) 0f else 180f * activeProgress }
                        .testTag("chatlist_archived_glyph"),
            )
        }
        Spacer(Modifier.width(12.dp))
        // Measure all labels together so pulling, holding and archive-only never change extent.
        Box(
            modifier = Modifier.weight(1f).testTag("chatlist_archived_title_host"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = stringResource(R.string.chatlist_archived_chats_count, count),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                modifier =
                    Modifier
                        .graphicsLayer { alpha = if (committed) 1f else 0f }
                        .then(if (committed) Modifier else Modifier.clearAndSetSemantics { }),
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                modifier =
                    Modifier
                        .clearAndSetSemantics { }
                        .graphicsLayer {
                            alpha = if (committed || activeProgress >= .5f) 0f else 1f - activeProgress
                            translationY = if (committed) 0f else -8.dp.toPx() * activeProgress
                            scaleX = if (committed) 1f else 1f - .1f * activeProgress
                            scaleY = scaleX
                        },
            )
            Text(
                text = armedPrompt,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                modifier =
                    Modifier
                        .clearAndSetSemantics { }
                        .graphicsLayer {
                            alpha = if (committed || activeProgress < .5f) 0f else activeProgress
                            translationY = if (committed) 0f else 8.dp.toPx() * (1f - activeProgress)
                            scaleX = if (committed) 1f else .9f + .1f * activeProgress
                            scaleY = scaleX
                        },
            )
        }
    }
}

@Composable
private fun Modifier.archiveShelf(
    geometry: ArchiveFolderPullGeometry,
    exposurePx: () -> Float,
    landing: FloatState?,
): Modifier {
    if (!geometry.isValid || rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return this
    val mask = ImageBitmap.imageResource(R.drawable.archive_shelf)
    val colors = MaterialTheme.colorScheme
    val glaze = remember(colors.primary) { ColorFilter.tint(lerp(colors.primary, Color.White, .5f), BlendMode.Modulate) }
    val opacity = if (colors.surface.luminance() < .4f) .34f else .16f
    return drawBehind {
        val exposure = exposurePx()
        val visible = exposure - (geometry.rowPx - size.height) / 2f
        if (visible <= 0f) return@drawBehind
        val fraction = (exposure / geometry.rowPx).coerceAtMost(1f)
        val depth = minOf(visible, 6.dp.toPx() * fraction)
        val rtl = layoutDirection == LayoutDirection.Rtl
        withTransform({
            translate(if (rtl) size.width else 0f, size.height - depth)
            scale((if (rtl) -size.width else size.width) / mask.width, depth / mask.height, Offset.Zero)
        }) {
            val focus = (landing?.floatValue ?: 0f).coerceAtLeast(0f)
            drawImage(mask, alpha = opacity * fraction * (1f + focus), colorFilter = glaze)
        }
    }
}

/** Use the compat threshold effect while honoring the user's touch-feedback preference. */
private fun View.performThresholdHaptic() {
    ViewCompat.performHapticFeedback(
        this,
        HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE,
    )
}

/** A stable semantic host lets accessibility services announce reducer-driven state changes. */
@Composable
internal fun ArchiveAccessibilityAnnouncement(message: String?) {
    if (message == null) return
    Text(
        text = message,
        color = Color.Transparent,
        modifier =
            Modifier
                .size(1.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag("chatlist_archive_announcement"),
    )
}

@Composable
private fun ViewportScrollToTopFab(
    listState: androidx.compose.foundation.lazy.LazyListState,
    sections: ChatListSections,
    pinned: List<ChatListRow>,
    folders: List<PresentedChatFolder>,
    showInvitationsFolder: Boolean,
    foolsExpanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canScrollToTop by remember(listState) {
        derivedStateOf { listState.canScrollBackward }
    }
    val firstVisibleItemIndex by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex }
    }
    val unreadAbove =
        remember(sections, foolsExpanded, firstVisibleItemIndex, pinned, folders, showInvitationsFolder) {
            unreadActivityBeforeDisplayIndex(sections, foolsExpanded, firstVisibleItemIndex, pinned, folders, showInvitationsFolder)
        }
    // The exit fade must not render the zero that triggered it; hold the last positive count for
    // the badge's outgoing frames, like the other latched exits in this file.
    var lastPositiveUnreadAbove by remember { mutableIntStateOf(0) }
    if (unreadAbove > 0) lastPositiveUnreadAbove = unreadAbove
    val description =
        if (unreadAbove > 0) {
            pluralStringResource(
                R.plurals.chatlist_scroll_to_top_with_unread,
                unreadAbove,
                unreadAbove,
            )
        } else {
            stringResource(R.string.chatlist_scroll_to_top)
        }

    AnimatedVisibility(
        visible = canScrollToTop,
        enter = fadeIn(MotdMotion.microFadeIn) + scaleIn(MotdMotion.microFadeIn, initialScale = 0.96f),
        exit = fadeOut(MotdMotion.microFadeOut) + scaleOut(MotdMotion.microFadeOut, targetScale = 0.96f),
        modifier = modifier,
    ) {
        BadgedBox(
            badge = {
                // Count is read inside the badge content so a tick updates the text in place;
                // only crossing zero runs the visibility transition.
                AnimatedVisibility(
                    visible = unreadAbove > 0,
                    enter = fadeIn(MotdMotion.microFadeIn) + scaleIn(MotdMotion.microFadeIn, initialScale = 0.96f),
                    exit = fadeOut(MotdMotion.microFadeOut) + scaleOut(MotdMotion.microFadeOut, targetScale = 0.96f),
                ) {
                    Badge {
                        Text(if (lastPositiveUnreadAbove > 99) "99+" else lastPositiveUnreadAbove.toString())
                    }
                }
            },
        ) {
            FloatingActionButton(
                onClick = onClick,
                modifier = Modifier.testTag("chatlist_scroll_to_top"),
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowUp,
                    contentDescription = description,
                )
            }
        }
    }
}

@Composable
private fun FoolsSectionHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .clickable(onClick = onToggle)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.chatlist_fools, count).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        // One glyph rotated in place (as the archive pull overlay rotates its chevron), so the
        // expand/collapse toggle turns instead of swapping icons.
        val rotation by animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = MotdMotion.softSpring,
            label = "fools_chevron",
        )
        Icon(
            imageVector = Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surface, minimumContrast = 3.0),
            modifier = Modifier.graphicsLayer { rotationZ = rotation },
        )
    }
}

private class ChatListSwipeReveal(
    private val durationScale: MotionDurationScale?,
) {
    var distancePx by mutableFloatStateOf(0f)
    var thresholdPx by mutableFloatStateOf(0f)
    var armed by mutableStateOf(false)
    var accent by mutableFloatStateOf(0f)

    val motionEnabled get() = durationScale?.scaleFactor != 0f
    val progress get() = if (distancePx > 0f) (distancePx / thresholdPx).coerceAtMost(1f) else 0f
}

@Composable
internal fun SelectableChatListRow(
    row: ChatListRow,
    presence: io.github.trevarj.motd.service.PresenceState?,
    isFriend: Boolean,
    multiNetwork: Boolean,
    onOpenBuffer: (Long) -> Unit,
    archiveMode: Boolean,
    swipeAction: ChatListSwipeAction,
    selected: Boolean,
    active: Boolean,
    selectionActive: Boolean,
    onToggleSelection: (Long) -> Unit,
    onStartSelection: (Long) -> Unit,
    onSwipe: () -> Unit,
    modifier: Modifier = Modifier,
    syncIndicator: ChatListSyncIndicator = ChatListSyncIndicator.NONE,
    activityRecoveryInProgress: Boolean = false,
    observeTyping: ((ChatListRow) -> StateFlow<List<String>>?)? = null,
    onPreview: ((Long) -> Unit)? = null,
    onReviewSend: ((Long, Long, Long) -> Unit)? = null,
) {
    val typingNicks = remember(observeTyping, row.bufferId, row.networkId, row.type) { observeTyping?.invoke(row) }
    val currentSwipe by rememberUpdatedState(onSwipe)
    val swipeEnabled = !selectionActive && swipeAction != ChatListSwipeAction.NONE
    val layoutDirection = LocalLayoutDirection.current
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val reveal = remember(row.bufferId, archiveMode, swipeAction, swipeEnabled, layoutDirection) { ChatListSwipeReveal(durationScale) }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(row.bufferId, archiveMode, swipeAction, swipeEnabled, layoutDirection) {
                    if (!swipeEnabled) return@pointerInput
                    coroutineScope {
                        val animationScope = this
                        val motionContext = durationScale ?: EmptyCoroutineContext
                        var settleJob: Job? = null
                        var accentJob: Job? = null
                        var committing = false

                        fun stopAccent() {
                            accentJob?.cancel()
                            accentJob = null
                            reveal.accent = 0f
                        }

                        try {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                if (committing) {
                                    currentEvent.changes.forEach { it.consume() }
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        event.changes.forEach { it.consume() }
                                    } while (event.changes.any { it.pressed })
                                    return@awaitEachGesture
                                }
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                                if (size.width == 0) return@awaitEachGesture
                                val width = size.width.toFloat()
                                val direction = if (layoutDirection == LayoutDirection.Ltr) -1f else 1f
                                val threshold = minOf(width * 0.4f, 96.dp.toPx())
                                val disarmThreshold = threshold - minOf(threshold * 0.15f, 12.dp.toPx())
                                var hapticSent = false
                                val drag =
                                    awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                        // Keep the enclosing drawer from taking a horizontal drag on a card.
                                        change.consume()
                                        settleJob?.cancel()
                                        reveal.thresholdPx = threshold
                                        reveal.distancePx = (reveal.distancePx + overSlop * direction).coerceIn(0f, width)
                                    } ?: return@awaitEachGesture

                                fun updateArmed() {
                                    val wasArmed = reveal.armed
                                    reveal.armed = reveal.distancePx >= (if (wasArmed) disarmThreshold else threshold)
                                    if (wasArmed && !reveal.armed) stopAccent()
                                    if (reveal.armed && !hapticSent) {
                                        hapticSent = true
                                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                        if (reveal.motionEnabled) {
                                            accentJob =
                                                animationScope.launch(motionContext) {
                                                    animate(0f, 1f, animationSpec = MotdMotion.microFadeIn) { t, _ ->
                                                        reveal.accent = 4f * t * (1f - t)
                                                    }
                                                }
                                        }
                                    }
                                }

                                updateArmed()
                                val completed =
                                    horizontalDrag(drag.id) { change ->
                                        reveal.distancePx = (reveal.distancePx + change.positionChange().x * direction).coerceIn(0f, width)
                                        change.consume()
                                        updateArmed()
                                    }
                                committing = completed && reveal.armed
                                reveal.armed = committing
                                if (!committing) stopAccent()
                                val releasedDistance = reveal.distancePx
                                val targetDistance = if (committing && swipeAction == ChatListSwipeAction.ARCHIVE) width else 0f
                                settleJob =
                                    animationScope.launch(motionContext) {
                                        if (releasedDistance != targetDistance && reveal.motionEnabled) {
                                            animate(
                                                releasedDistance,
                                                targetDistance,
                                                animationSpec = MotdMotion.archiveSettleSpec(abs(targetDistance - releasedDistance) / width),
                                            ) { value, _ -> reveal.distancePx = value }
                                        }
                                        stopAccent()
                                        reveal.distancePx = 0f
                                        reveal.armed = false
                                        if (committing) currentSwipe()
                                        committing = false
                                    }
                            }
                        } finally {
                            stopAccent()
                            reveal.distancePx = 0f
                            reveal.armed = false
                        }
                    }
                }.testTag("chatlist_swipe_${row.bufferId}"),
    ) {
        Box(Modifier.matchParentSize()) {
            ChatListSwipeBackground(row, swipeAction, archiveMode, reveal)
        }
        // Keep the normal foreground opaque so the action affordance appears only during drag.
        Box(
            modifier =
                Modifier
                    .offset { IntOffset(-reveal.distancePx.roundToInt(), 0) }
                    .background(MaterialTheme.colorScheme.surface)
                    .testTag("chatlist_row_surface_${row.bufferId}"),
        ) {
            ChatListRowItem(
                row = row,
                showNetworkChip = multiNetwork,
                onClick = {
                    val send = row.pendingSend
                    when {
                        selectionActive -> onToggleSelection(row.bufferId)
                        onReviewSend != null && send?.needsAttention == true -> onReviewSend(row.bufferId, send.eventId, send.serverTime)
                        else -> onOpenBuffer(row.bufferId)
                    }
                },
                onLongClick = { onStartSelection(row.bufferId) },
                onPreview = onPreview,
                showComposerSignals = true,
                showSendStatus = onReviewSend != null,
                isFriend = isFriend,
                presence = presence,
                selected = selected,
                active = active,
                syncIndicator = syncIndicator,
                activityRecoveryInProgress = activityRecoveryInProgress,
                showIrcProfile = true,
                typingNicks = typingNicks,
            )
        }
    }
}

const val CHAT_LIST_TITLE_ACTIVITY_TAG = "chatlist_title_activity"
const val CHAT_LIST_TITLE_PROGRESS_TAG = "chatlist_title_progress"
const val CHAT_LIST_TITLE_STATUS_TEXT_TAG = "chatlist_title_status_text"
const val CHAT_LIST_TITLE_ATTENTION_TAG = "chatlist_title_attention"

private val ChatListStatusCueSize = 12.dp

@Composable
internal fun ChatListDefaultTitle(
    showStatus: Boolean,
    modifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    maskedLetter: Int? = null,
) {
    val wordmark = stringResource(R.string.app_name)
    val title =
        remember(wordmark, maskedLetter) {
            buildAnnotatedString {
                append(wordmark)
                if (maskedLetter != null) addStyle(SpanStyle(color = Color.Transparent), maskedLetter, maskedLetter + 1)
            }
        }
    Text(
        text = title,
        style = if (showStatus) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.testTag("chatlist_title"),
        onTextLayout = onTextLayout ?: {},
    )
}

/** A permanently measured subtitle keeps title/action/list geometry independent of activity. */
@Composable
internal fun ChatListTitleActivityStatus(
    connecting: Boolean,
    syncing: ChatListSyncChrome.Syncing?,
    issueCount: Int = 0,
    compact: Boolean = false,
    visibilityState: MutableTransitionState<Boolean> = remember { MutableTransitionState(false) },
) {
    val hasIssues = issueCount > 0
    val knownSync = syncing?.takeIf { it.total > 0 }
    val attention = hasIssues && knownSync == null
    val issueLabel = pluralStringResource(R.plurals.network_activity_issue_count, issueCount, issueCount)
    val issueHeadline = stringResource(R.string.network_activity_issues)
    val connectingLabel = stringResource(R.string.network_activity_connecting)
    val syncingLabel = stringResource(R.string.network_activity_syncing)
    val label =
        when {
            knownSync != null -> syncingLabel
            hasIssues -> issueHeadline
            connecting -> connectingLabel
            syncing != null -> syncingLabel
            else -> null
        }
    val progress = knownSync?.let { (it.done.toFloat() / it.total).coerceIn(0f, 1f) }
    // Use integer counts, not the rounded ring fraction: near-complete work must not say 100%.
    val percentage = knownSync?.let { (it.done.toLong().coerceIn(0L, it.total.toLong()) * 100L / it.total).toInt() }
    val text =
        when {
            percentage != null -> stringResource(R.string.chatlist_sync_progress, percentage)
            hasIssues -> issueLabel
            else -> label
        }
    val warningOnly = hasIssues && !connecting && syncing == null
    var lastText by remember { mutableStateOf("") }
    var lastProgress by remember { mutableStateOf<Float?>(null) }
    var lastWarningOnly by remember { mutableStateOf(false) }
    var lastAttention by remember { mutableStateOf(false) }
    SideEffect {
        if (text != null) {
            lastText = text
            lastProgress = progress
            lastWarningOnly = warningOnly
            lastAttention = attention
        }
    }
    val displayedText = text ?: lastText
    val displayedProgress = if (label != null) progress else lastProgress
    val displayedWarningOnly = if (label != null) warningOnly else lastWarningOnly
    val displayedAttention = if (label != null) attention else lastAttention
    val textStyle = MaterialTheme.typography.bodySmall
    val cueTopInset = if (compact) 0.dp else maxOf(0.dp, (with(LocalDensity.current) { textStyle.lineHeight.toDp() } - ChatListStatusCueSize) / 2f)
    val placeholderModifier = Modifier.alpha(0f).clearAndSetSemantics {}
    Box(Modifier.fillMaxWidth()) {
        // ponytail: native maximum-headline measurement, not activity, owns subtitle height.
        Spacer(Modifier.size(ChatListStatusCueSize).clearAndSetSemantics {})
        if (!compact) {
            Box(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                // Wrapping is intentional at accessible font scales; never cap/shrink the font/count.
                // Reserve the native count envelope, not the currently displayed digit count.
                Text(pluralStringResource(R.plurals.network_activity_issue_count, 1, 1), style = textStyle, modifier = placeholderModifier)
                Text(pluralStringResource(R.plurals.network_activity_issue_count, Int.MAX_VALUE, Int.MAX_VALUE), style = textStyle, modifier = placeholderModifier)
                Text(connectingLabel, style = textStyle, modifier = placeholderModifier)
                Text(stringResource(R.string.chatlist_sync_progress, 100), style = textStyle, modifier = placeholderModifier)
            }
        }
        // Only this stable sibling announces the headline; percentage/range/count changes aren't live.
        Box(
            Modifier
                .matchParentSize()
                .testTag(CHAT_LIST_TITLE_ACTIVITY_TAG)
                .clearAndSetSemantics {
                    if (label != null) {
                        contentDescription = label
                        liveRegion = LiveRegionMode.Polite
                    }
                },
        )
        visibilityState.targetState = label != null
        AnimatedVisibility(
            visibleState = visibilityState,
            modifier = Modifier.matchParentSize(),
            enter = fadeIn(MotdMotion.microFadeIn),
            exit = fadeOut(MotdMotion.microFadeOut),
        ) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) {
                // Keep the cue beside the first text line, even when the reserved subtitle wraps.
                val cueModifier = Modifier.padding(top = cueTopInset).size(ChatListStatusCueSize)
                val cueColor = if (displayedAttention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, minimumContrast = 3.0)
                if (displayedWarningOnly) {
                    Icon(
                        Icons.Outlined.Warning,
                        contentDescription = if (label != null) issueLabel else null,
                        tint = cueColor,
                        modifier = cueModifier.testTag(CHAT_LIST_TITLE_ATTENTION_TAG).then(if (label == null) Modifier.clearAndSetSemantics {} else Modifier),
                    )
                } else {
                    val ringModifier =
                        cueModifier
                            .testTag(CHAT_LIST_TITLE_PROGRESS_TAG)
                            .then(if (attention) Modifier.semantics { contentDescription = issueLabel } else Modifier)
                            .then(if (label == null) Modifier.clearAndSetSemantics {} else Modifier)
                    if (displayedProgress == null) {
                        CircularProgressIndicator(color = cueColor, strokeWidth = 2.dp, modifier = ringModifier)
                    } else {
                        CircularProgressIndicator(progress = { displayedProgress }, color = cueColor, strokeWidth = 2.dp, modifier = ringModifier)
                    }
                }
                if (!compact) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = displayedText,
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier.weight(1f).fillMaxHeight().testTag(CHAT_LIST_TITLE_STATUS_TEXT_TAG).then(
                                // The stable headline/counted cue/native range speak this without duplicate text.
                                if (label == null) Modifier.clearAndSetSemantics {} else Modifier.semantics { hideFromAccessibility() },
                            ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatListTopBar(
    modifier: Modifier = Modifier,
    backdrop: SurfaceBackdropSource?,
    snowPlayback: SeasonalWordmarkPlayback?,
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val colors =
        TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        )
    val density = LocalDensity.current
    val backing = modifier.folderCapsuleBackdrop(backdrop, RectangleShape)
    val decorated =
        if (snowPlayback != null) {
            backing.seasonalToolbarSnow(snowPlayback, TopAppBarDefaults.windowInsets.getTop(density).toFloat())
        } else {
            backing
        }
    TopAppBar(
        modifier = decorated,
        title = title,
        navigationIcon = navigationIcon,
        actions = actions,
        colors = colors,
    )
}

@Composable
internal fun ChatListSwipeBackground(
    row: ChatListRow,
    action: ChatListSwipeAction,
    archiveMode: Boolean,
) = ChatListSwipeBackground(row, action, archiveMode, reveal = null)

@Composable
private fun ChatListSwipeBackground(
    row: ChatListRow,
    action: ChatListSwipeAction,
    archiveMode: Boolean,
    reveal: ChatListSwipeReveal?,
) {
    if (action == ChatListSwipeAction.NONE) return
    val icon =
        when (action) {
            ChatListSwipeAction.ARCHIVE -> archiveActionIcon(archiveMode)
            ChatListSwipeAction.MARK_READ -> Icons.Outlined.DoneAll
            ChatListSwipeAction.MUTE -> if (row.muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff
            ChatListSwipeAction.PIN -> if (row.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin
            ChatListSwipeAction.DELETE -> Icons.Outlined.Delete
            ChatListSwipeAction.NONE -> return
        }
    val label =
        stringResource(
            when (action) {
                ChatListSwipeAction.ARCHIVE -> if (archiveMode) R.string.chatlist_unarchive else R.string.chatlist_archive
                ChatListSwipeAction.MARK_READ -> R.string.chatlist_mark_read
                ChatListSwipeAction.MUTE -> if (row.muted) R.string.chatlist_unmute else R.string.chatlist_mute
                ChatListSwipeAction.PIN -> if (row.pinned) R.string.chatlist_unpin else R.string.chatlist_pin
                ChatListSwipeAction.DELETE -> chatRemovalCopy(row.type).actionLabel
                ChatListSwipeAction.NONE -> return
            },
        )
    val destructive = action == ChatListSwipeAction.DELETE
    val colors = MaterialTheme.colorScheme
    val fill = (if (destructive) colors.errorContainer else colors.secondaryContainer).compositeOver(colors.surface)
    val restingFill = lerp(colors.surface, fill, 0.45f)
    val foreground = if (destructive) colors.onErrorContainer else colors.onSecondaryContainer
    val iconTint = remember(foreground, restingFill, fill) { ensureContrast(foreground.copy(alpha = 1f), listOf(restingFill, fill), minimum = 3.0) }
    val restingAlpha =
        remember(iconTint, restingFill, fill) {
            val subdued = iconTint.copy(alpha = .8f)
            if (contrastRatio(subdued.compositeOver(restingFill), restingFill) >= 3.0 && contrastRatio(subdued.compositeOver(fill), fill) >= 3.0) .8f else 1f
        }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (reveal != null && reveal.distancePx <= 0f) return@drawWithContent
                    val background =
                        when {
                            reveal == null || reveal.armed -> fill
                            !reveal.motionEnabled -> restingFill
                            else -> lerp(restingFill, fill, .75f * reveal.progress)
                        }
                    drawRect(background)
                    drawContent()
                }.testTag("chatlist_swipe_action_${row.bufferId}"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconTint,
            modifier =
                Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        val moving = reveal?.takeIf { it.motionEnabled }
                        val progress = moving?.progress ?: 1f
                        val inset =
                            when {
                                reveal == null -> 36.dp.toPx()
                                moving == null -> minOf(16.dp.toPx(), reveal.thresholdPx * .5f)
                                else -> minOf(36.dp.toPx(), reveal.thresholdPx * .5f) * progress * (2f - progress)
                            }
                        val shift = inset - size.width * .5f
                        translationX = if (rtl) shift else -shift
                        val scale = .8f + progress * (.2f + .1f * (moving?.accent ?: 0f))
                        scaleX = scale
                        scaleY = scale
                        alpha = restingAlpha + (1f - restingAlpha) * progress
                    },
        )
    }
}

/** Keep every archive affordance's glyph aligned with the action it will perform. */
internal fun archiveActionIcon(archiveMode: Boolean): ImageVector = if (archiveMode) Icons.Outlined.Unarchive else Icons.Outlined.Archive

/** Destructive-delete confirmation; channel copy mentions the implicit part/leave. */
@Composable
internal fun DeleteConfirmDialog(
    row: ChatListRow,
    displayName: String = row.displayName,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val copy = chatRemovalCopy(row.type)
    val message =
        if (copy.messageFormatsDisplayName) {
            stringResource(copy.message, displayName)
        } else {
            stringResource(copy.message)
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("chatlist_delete_dialog"),
        title = { Text(stringResource(copy.confirmTitle)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onConfirm, modifier = Modifier.testTag("chatlist_delete_confirm")) {
                Text(
                    stringResource(copy.confirmAction),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onDismiss, modifier = Modifier.testTag("chatlist_delete_cancel")) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** Type totals retain the compatibility SERVER branch even though ordinary list queries hide it. */
internal data class ChatRemovalCounts(
    val channels: Int,
    val queries: Int,
    val servers: Int,
)

internal fun removalCounts(rows: Collection<ChatListRow>): ChatRemovalCounts =
    ChatRemovalCounts(
        channels = rows.count { it.type == BufferType.CHANNEL },
        queries = rows.count { it.type == BufferType.QUERY },
        servers = rows.count { it.type == BufferType.SERVER },
    )

@Composable
private fun MultiDeleteConfirmDialog(
    rows: List<ChatListRow>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val counts = removalCounts(rows)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.chatlist_remove_confirm_title, rows.size, rows.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (counts.channels > 0) Text(pluralStringResource(R.plurals.chatlist_remove_channels, counts.channels, counts.channels))
                if (counts.queries > 0) Text(pluralStringResource(R.plurals.chatlist_remove_queries, counts.queries, counts.queries))
                if (counts.servers > 0) Text(pluralStringResource(R.plurals.chatlist_remove_servers, counts.servers, counts.servers))
            }
        },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = onConfirm) { Text(stringResource(R.string.chatlist_remove), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(colors = readableTextButtonColors(), onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

internal fun pruneSelectedIds(
    selectedIds: Collection<Long>,
    visibleRows: Collection<ChatListRow>,
): List<Long> {
    val visible = visibleRows.map(ChatListRow::bufferId).toSet()
    return selectedIds.distinct().filter(visible::contains)
}

internal fun orderedSelectedRows(
    rows: List<ChatListRow>,
    selectedIds: Collection<Long>,
): List<ChatListRow> {
    val selected = selectedIds.toSet()
    return rows.filter { it.bufferId in selected }
}

internal fun toggleSelectedId(
    selectedIds: Collection<Long>,
    id: Long,
): List<Long> = if (id in selectedIds) selectedIds.filterNot { it == id } else addSelectedId(selectedIds, id)

internal fun addSelectedId(
    selectedIds: Collection<Long>,
    id: Long,
): List<Long> = (selectedIds + id).distinct()

internal fun aggregateToggleTarget(
    rows: Collection<ChatListRow>,
    value: (ChatListRow) -> Boolean,
): Boolean = rows.isNotEmpty() && !rows.all(value)

internal data class ChatRemovalCopy(
    @get:StringRes val actionLabel: Int,
    @get:StringRes val confirmTitle: Int,
    @get:StringRes val message: Int,
    @get:StringRes val confirmAction: Int,
    val messageFormatsDisplayName: Boolean,
)

internal fun chatRemovalCopy(type: BufferType): ChatRemovalCopy =
    when (type) {
        BufferType.QUERY -> {
            ChatRemovalCopy(
                actionLabel = R.string.chatlist_forget,
                confirmTitle = R.string.chatlist_forget_confirm_title,
                message = R.string.chatlist_forget_confirm_message,
                confirmAction = R.string.chatlist_forget_action,
                messageFormatsDisplayName = false,
            )
        }

        BufferType.CHANNEL -> {
            ChatRemovalCopy(
                actionLabel = R.string.chatlist_delete,
                confirmTitle = R.string.chatlist_delete_confirm_title,
                message = R.string.chatlist_delete_confirm_channel,
                confirmAction = R.string.action_delete,
                messageFormatsDisplayName = true,
            )
        }

        BufferType.SERVER -> {
            ChatRemovalCopy(
                actionLabel = R.string.chatlist_delete,
                confirmTitle = R.string.chatlist_delete_confirm_title,
                message = R.string.chatlist_delete_confirm_message,
                confirmAction = R.string.action_delete,
                messageFormatsDisplayName = true,
            )
        }
    }

@Composable
private fun RegularChatGroup.label(drawerRows: List<DrawerRow>): String {
    val typeLabel =
        when (type) {
            BufferType.QUERY -> stringResource(R.string.dickord_dms)
            BufferType.CHANNEL -> stringResource(R.string.dickord_portal_channels)
            BufferType.SERVER -> stringResource(R.string.drawer_server_messages)
            null -> null
        }
    if (networkId == null) return checkNotNull(typeLabel)
    val network = drawerRows.firstOrNull { it.networkId == networkId }?.scopeName() ?: rows.first().networkName
    return if (typeLabel == null) network else stringResource(R.string.chatlist_views_scope_pair, network, typeLabel)
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surface),
        fontWeight = FontWeight.SemiBold,
        // Same container as the row wrappers so the list reads as one continuous surface.
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .semantics { heading() }
                .padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Preview
@Composable
private fun ChatListContentPreview() {
    MotdTheme {
        ChatListContent(
            state =
                ChatListState(
                    rows =
                        listOf(
                            ChatListRow(
                                bufferId = 1,
                                networkId = 1,
                                networkName = "Libera",
                                displayName = "#kotlin",
                                type = BufferType.CHANNEL,
                                pinned = true,
                                muted = false,
                                lastMessageText = "check out the new coroutines API",
                                lastMessageSender = "alice",
                                lastMessageTime = System.currentTimeMillis() - 60_000,
                                unreadCount = 5,
                                mentionCount = 1,
                            ),
                            ChatListRow(
                                bufferId = 2,
                                networkId = 1,
                                networkName = "Libera",
                                displayName = "#libera",
                                type = BufferType.CHANNEL,
                                pinned = false,
                                muted = true,
                                lastMessageText = "welcome!",
                                lastMessageSender = "bob",
                                lastMessageTime = System.currentTimeMillis() - 3_600_000,
                                unreadCount = 0,
                                mentionCount = 0,
                            ),
                            ChatListRow(
                                bufferId = 3,
                                networkId = 1,
                                networkName = "Libera",
                                displayName = "carol",
                                type = BufferType.QUERY,
                                pinned = false,
                                muted = false,
                                lastMessageText = "ping me when you're around",
                                lastMessageSender = "carol",
                                lastMessageTime = System.currentTimeMillis() - 86_400_000,
                                unreadCount = 2,
                                mentionCount = 0,
                            ),
                        ),
                    connection = mapOf(1L to IrcClientState.Connecting),
                    networks =
                        listOf(
                            NetworkEntity(
                                id = 1,
                                name = "Libera",
                                role = NetworkRole.DIRECT,
                                host = "irc.libera.chat",
                                port = 6697,
                                nick = "me",
                                username = "me",
                                realname = "Me",
                            ),
                        ),
                    loading = false,
                ),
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

@Preview
@Composable
private fun ChatListEmptyPreview() {
    MotdTheme {
        ChatListContent(
            state =
                ChatListState(
                    rows = emptyList(),
                    networks =
                        listOf(
                            NetworkEntity(
                                id = 1,
                                name = "Libera",
                                role = NetworkRole.DIRECT,
                                host = "irc.libera.chat",
                                port = 6697,
                                nick = "me",
                                username = "me",
                                realname = "Me",
                            ),
                        ),
                    loading = false,
                ),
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
