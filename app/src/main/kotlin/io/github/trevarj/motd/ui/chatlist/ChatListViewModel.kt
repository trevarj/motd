package io.github.trevarj.motd.ui.chatlist

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatFolderEntity
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.InvitationEventRow
import io.github.trevarj.motd.data.db.InviteState
import io.github.trevarj.motd.data.db.JoinedChannelRow
import io.github.trevarj.motd.data.db.MuteBacklogSuppression
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkIdentityDao
import io.github.trevarj.motd.data.db.NetworkIdentityEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.identityRules
import io.github.trevarj.motd.data.prefs.BouncerKindPrefs
import io.github.trevarj.motd.data.prefs.ChatListSwipeAction
import io.github.trevarj.motd.data.prefs.ChatViewPreferences
import io.github.trevarj.motd.data.prefs.FolderDisplayMode
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.GlobalFeedPrefs
import io.github.trevarj.motd.data.prefs.MentionsPlacement
import io.github.trevarj.motd.data.prefs.NoopBouncerKindPrefs
import io.github.trevarj.motd.data.prefs.OnboardingPrefs
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.repo.BufferRepository
import io.github.trevarj.motd.data.repo.ChatFolderRepository
import io.github.trevarj.motd.data.repo.ChatPageCache
import io.github.trevarj.motd.data.repo.FolderIconRef
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.data.sync.HistoryGapFiller
import io.github.trevarj.motd.data.sync.InvitePayloadV1
import io.github.trevarj.motd.dickord.DickordLabsPrefs
import io.github.trevarj.motd.dickord.isDickordPortalConversation
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.AppVisibility
import io.github.trevarj.motd.service.ChannelCloseCoordinator
import io.github.trevarj.motd.service.ChannelJoinOutcome
import io.github.trevarj.motd.service.ChannelJoinRejectionKind
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.HistoryResyncController
import io.github.trevarj.motd.service.HistoryResyncState
import io.github.trevarj.motd.service.HistorySyncStatus
import io.github.trevarj.motd.service.PresenceKey
import io.github.trevarj.motd.service.ReadMarkerSnapshotter
import io.github.trevarj.motd.service.TypingTracker
import io.github.trevarj.motd.service.canAddressSojuChannel
import io.github.trevarj.motd.service.markChatsRead
import io.github.trevarj.motd.service.sojuChannelClient
import io.github.trevarj.motd.service.unreadBufferIds
import io.github.trevarj.motd.ui.channellist.ChannelJoinFailure
import io.github.trevarj.motd.ui.channellist.exactChannelTarget
import io.github.trevarj.motd.ui.channellist.isValidChannelJoinKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharingStarted.Companion.WhileSubscribed
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

/** Per-row chat-list sync affordance; coarser than [HistorySyncStatus] so unrelated reason-string
 * churn (e.g. a retried [HistorySyncStatus.Partial] with a new reason) never invalidates a row. */
enum class ChatListSyncIndicator { NONE, QUEUED, WAITING, SYNCING, ERROR, UNAVAILABLE }

/**
 * Pure mapper from the coordinator's per-buffer status map to the chat list's coarser indicator.
 * [HistorySyncStatus.Idle] settles to [ChatListSyncIndicator.NONE] and is dropped from the result
 * map entirely, so a row with no entry never renders a badge.
 *
 * [queuedCuesVisible] is the shared sync-chrome gate (see [ChatListSyncChrome]): while it is closed
 * the optimistic states paint nothing, so a pass that resolves inside the anti-flash window never
 * churns the list. [HistorySyncStatus.Partial] is deliberately unpainted here — the in-chat stale
 * chip carries it, and a list dot that reads identical to a hard failure overstated it.
 */
internal fun chatListSyncIndicators(
    statuses: Map<Long, HistorySyncStatus>,
    queuedCuesVisible: Boolean,
): Map<Long, ChatListSyncIndicator> =
    statuses
        .mapNotNull { (bufferId, status) ->
            val indicator =
                when (status) {
                    HistorySyncStatus.Queued -> {
                        if (queuedCuesVisible) ChatListSyncIndicator.QUEUED else ChatListSyncIndicator.NONE
                    }

                    HistorySyncStatus.AwaitingConnection -> {
                        if (queuedCuesVisible) ChatListSyncIndicator.WAITING else ChatListSyncIndicator.NONE
                    }

                    HistorySyncStatus.Syncing -> {
                        ChatListSyncIndicator.SYNCING
                    }

                    is HistorySyncStatus.Failed -> {
                        ChatListSyncIndicator.ERROR
                    }

                    HistorySyncStatus.Unavailable -> {
                        ChatListSyncIndicator.UNAVAILABLE
                    }

                    is HistorySyncStatus.Partial, HistorySyncStatus.Idle -> {
                        ChatListSyncIndicator.NONE
                    }
                }
            (bufferId to indicator).takeIf { indicator != ChatListSyncIndicator.NONE }
        }.toMap()

/** Identity-bearing local nickname results; mismatched network/prefix results are never rendered. */
data class NickSuggestions(
    val networkId: Long? = null,
    val prefix: String = "",
    val candidates: List<String> = emptyList(),
)

internal class SojuChannelAction(
    val detach: Boolean,
    val submit: (onComplete: (Boolean) -> Unit) -> Unit,
)

data class NewConversationJoinState(
    val joining: Boolean = false,
    val error: ChannelJoinFailure? = null,
    val openBufferId: Long? = null,
    val revealKey: Boolean = false,
)

private data class NickSuggestionRequest(
    val networkId: Long,
    val prefix: String,
    val selfNick: String,
)

data class ChatListSource(
    val rows: List<ChatListRow>,
    val invitations: List<ChatListInvitation>,
) {
    internal val activeBadges =
        ChatBadgeTotals().also { totals ->
            for (row in rows) if (!row.archived) totals.add(row)
        }

    internal fun project(
        networkId: Long?,
        networks: List<NetworkEntity>,
        dickordEnabled: Boolean,
    ): ScopedChatRows {
        val scoped = scopeRows(rows, networkId, networks)
        val (active, archived) = partitionArchivedRows(ordinaryChatListRows(scoped, dickordEnabled))
        val invites =
            if (invitations.isEmpty()) {
                emptyList()
            } else {
                val ids = scoped.mapTo(mutableSetOf(), ChatListRow::bufferId)
                invitations.filter { it.bufferId in ids }
            }
        return ScopedChatRows(scoped, active, archived, invites)
    }
}

internal class ScopedChatRows(
    val all: List<ChatListRow>,
    val active: List<ChatListRow>,
    val archived: List<ChatListRow>,
    val invitations: List<ChatListInvitation>,
)

/** Single UI state for the chat list screen. */
data class ChatListState(
    val rows: List<ChatListRow> = emptyList(),
    /** Scoped archived rows; all global badges and drawer rollups deliberately exclude these. */
    val archivedRows: List<ChatListRow> = emptyList(),
    val invitations: List<ChatListInvitation> = emptyList(),
    val folders: List<ChatFolderEntity> = emptyList(),
    val folderDisplayMode: FolderDisplayMode = FolderDisplayMode.INLINE,
    val showFolderChatsInAll: Boolean = true,
    val seasonalWordmarksEnabled: Boolean = true,
    val chatListSwipeAction: ChatListSwipeAction = ChatListSwipeAction.ARCHIVE,
    val connection: Map<Long, IrcClientState> = emptyMap(),
    val queryPresenceKeys: Map<Long, PresenceKey> = emptyMap(),
    val networks: List<NetworkEntity> = emptyList(),
    val loading: Boolean = true,
    val onboardingComplete: Boolean = false,
    val friends: Set<String> = emptySet(),
    val fools: Set<String> = emptySet(),
    val foolAccounts: Map<Long, Map<String, FoolPreferences>> = emptyMap(),
    val views: ChatViewSession = ChatViewSession(),
    val source: ChatListSource = ChatListSource(rows, invitations),
    val drawerRows: List<DrawerRow> = emptyList(),
    /** Global Feed lab flag; off hides both entry points into the feed. */
    val globalFeedEnabled: Boolean = false,
    val mentionsEnabled: Boolean = true,
    val mentionsPlacement: MentionsPlacement = MentionsPlacement.DRAWER,
    /** Lab-gated portal navigation state emitted atomically with the ordinary row partition. */
    val dickordEnabled: Boolean = false,
    val dickordUnreadSummary: ChatFolderSummary? = null,
    val showTypingIndicators: Boolean = true,
) {
    val allMentions: Int get() = source.activeBadges.mentions
    val allMentionsIncomplete: Boolean get() = source.activeBadges.mentionsIncomplete

    /** Effective unread count for the current drawer scope; muted activity stays row-local. */
    val scopedUnreadCount: Int
        get() = rows.filterNot { it.type == BufferType.SERVER || it.muted }.sumOf { it.unreadCount }

    val selectedNetworkId: Long? get() = views.networkId

    val selectedNetworkName: String?
        get() = selectedNetworkId?.let { id -> networks.firstOrNull { it.id == id }?.name }

    /** Every network is absent from the map or Disconnected -> the "Go online" affordance shows. */
    val allOffline: Boolean
        get() = networks.all { connection[it.id].let { s -> s == null || s is IrcClientState.Disconnected } }
}

data class ChatListInvitation(
    val messageId: Long,
    val bufferId: Long,
    val networkId: Long,
    val networkName: String,
    val inviter: String,
    val channel: String,
    val text: String,
    val state: InviteState,
    val serverTime: Long,
) {
    val actionable: Boolean
        get() = state == InviteState.PENDING || state == InviteState.JOINING || state == InviteState.FAILED
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatListViewModel
    @Inject
    constructor(
        private val bufferRepository: BufferRepository,
        private val chatFolders: ChatFolderRepository? = null,
        private val networkRepository: NetworkRepository,
        private val connectionManager: ConnectionManager,
        private val historyResync: HistoryResyncController,
        private val gapFiller: HistoryGapFiller,
        private val channelCloseCoordinator: ChannelCloseCoordinator,
        private val readMarkerRepository: ReadMarkerSnapshotter,
        private val settingsRepository: SettingsRepository,
        private val onboardingPrefs: OnboardingPrefs,
        globalFeedPrefs: GlobalFeedPrefs,
        dickordLabsPrefs: DickordLabsPrefs,
        savedStateHandle: SavedStateHandle,
        private val appVisibility: AppVisibility,
        bouncerKindPrefs: BouncerKindPrefs = NoopBouncerKindPrefs,
        val chatPageCache: ChatPageCache? = null,
        @ApplicationContext private val context: Context,
        networkIdentityDao: NetworkIdentityDao? = null,
        private val typingTracker: TypingTracker? = null,
        chatViewPreferences: ChatViewPreferences = ChatViewPreferences(context),
    ) : ViewModel() {
        init {
            // The coordinator is process-scoped and observes persisted pending closes, so creating a
            // fresh ViewModel after process/configuration recreation re-drives any unfinished leaves.
            channelCloseCoordinator.start()
            chatPageCache?.start(viewModelScope, appVisibility, settingsRepository.settings)
        }

        internal fun typingNicks(bufferId: Long): StateFlow<List<String>>? = typingTracker?.typingNicks(bufferId)

        private val _newConversationJoin = MutableStateFlow(NewConversationJoinState())
        val newConversationJoin: StateFlow<NewConversationJoinState> = _newConversationJoin.asStateFlow()
        private var newConversationJoinAttempt: NewConversationJoinAttempt? = null

        private val persistedJoinIdentities =
            (networkIdentityDao?.observeAll() ?: flowOf(emptyList()))
                .map { identities -> identities.associateBy { it.networkId } }
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

        val newConversationChannelRules: StateFlow<Map<Long, IrcIdentityRules>> =
            combine(networkRepository.observeNetworks(), connectionManager.connectionStates, persistedJoinIdentities) { networks, connections, identities ->
                if (identities == null) return@combine emptyMap()
                buildMap {
                    for (network in networks) {
                        if (network.role == NetworkRole.BOUNCER_ROOT) continue
                        val state = connectionManager.clientFor(network.id)?.state?.value ?: connections[network.id]
                        put(network.id, (state as? IrcClientState.Ready).joinIdentityRules(identities[network.id]))
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

        private val _community = MutableStateFlow(CommunityState())
        val community: StateFlow<CommunityState> = _community.asStateFlow()
        private var communityActive = false
        private var communityHandled: Boolean? = null
        private var communityEligible = false
        private var communityShown = false
        private var communityVisitConsumed = false
        private var communityRequested = false
        private var communityWork: Job? = null

        init {
            viewModelScope.launch {
                combine(
                    networkRepository.observeNetworks(),
                    connectionManager.connectionStates,
                    bufferRepository.observeNotificationChannels(),
                    onboardingPrefs.communityInvitationHandled,
                    onboardingPrefs.completed,
                ) { networks, connections, channels, handled, completed ->
                    val routes =
                        networks
                            .filter { network ->
                                val advertised = (connections[network.id] as? IrcClientState.Ready)?.isupport?.get("NETWORK")
                                network.role != NetworkRole.BOUNCER_ROOT &&
                                    (advertised.isNullOrBlank() || advertised.equals("Libera.Chat", true))
                            }.map {
                                CommunityRoute(
                                    it,
                                    isCommunityNetwork(it, connections[it.id]),
                                    connections[it.id] is IrcClientState.Ready,
                                    channels.firstOrNull { channel -> channel.networkId == it.id && channel.joined && channel.displayName.equals("#motd", true) }?.bufferId,
                                )
                            }
                    val member =
                        channels.any { channel ->
                            channel.joined && channel.displayName.equals("#motd", true) &&
                                networks.any { it.id == channel.networkId && it.role != NetworkRole.BOUNCER_ROOT }
                        }
                    Triple(routes, member, handled to (completed || networks.isNotEmpty()))
                }.collect { (routes, member, prefs) ->
                    communityHandled = prefs.first
                    communityEligible = prefs.second && !prefs.first && !member
                    if (member) {
                        communityShown = false
                        communityVisitConsumed = true
                        if (!prefs.first) onboardingPrefs.markCommunityInvitationHandled()
                    }
                    _community.value =
                        _community.value.copy(
                            routes = routes,
                            invitation = communityActive && !communityVisitConsumed && (communityShown || communityEligible),
                        )
                    if (communityActive && communityRequested) {
                        communityRequested = false
                        startCommunity()
                    }
                }
            }
        }

        fun setCommunityVisitActive(active: Boolean) {
            if (communityActive == active) return
            communityActive = active
            if (!active) {
                if (communityShown) communityVisitConsumed = true
                communityShown = false
                cancelCommunity()
                _community.value = _community.value.copy(invitation = false)
            } else {
                _community.value = _community.value.copy(invitation = !communityVisitConsumed && communityEligible)
                if (communityRequested && communityHandled != null) {
                    communityRequested = false
                    startCommunity()
                }
            }
        }

        fun communityInvitationDisplayed() {
            if (!communityActive || !_community.value.invitation || communityShown) return
            communityShown = true
            viewModelScope.launch { onboardingPrefs.markCommunityInvitationHandled() }
        }

        fun dismissCommunityInvitation() {
            communityVisitConsumed = true
            communityShown = false
            _community.value = _community.value.copy(invitation = false)
            viewModelScope.launch { onboardingPrefs.markCommunityInvitationHandled() }
        }

        fun requestCommunity() {
            dismissCommunityInvitation()
            if (communityActive && communityHandled != null) startCommunity() else communityRequested = true
        }

        private fun startCommunity() {
            val routes = _community.value.routes
            val unique = routes.singleOrNull()?.takeIf { it.identified && (it.ready || it.joinedBufferId != null) }
            if (unique != null) {
                chooseCommunityNetwork(unique.network.id)
            } else {
                _community.value = _community.value.copy(picker = true, error = null, rejectionReason = null)
            }
        }

        fun cancelCommunity() {
            communityWork?.cancel()
            communityWork = null
            communityRequested = false
            _community.value = _community.value.copy(picker = false, joining = false, error = null, rejectionReason = null, openBufferId = null)
        }

        fun consumeCommunityNavigation() {
            _community.value = _community.value.copy(openBufferId = null)
        }

        fun chooseCommunityNetwork(networkId: Long) {
            if (!communityActive || _community.value.joining) return
            if (_community.value.routes.none { it.network.id == networkId }) return
            communityWork?.cancel()
            _community.value = _community.value.copy(picker = true, joining = true, error = null, rejectionReason = null)
            communityWork =
                viewModelScope.launch {
                    try {
                        val normalize =
                            connectionManager.clientFor(networkId)?.isupport?.let { it::normalize }
                                ?: { name: String -> name.lowercase() }
                        val existing = bufferRepository.joinedBufferId(networkId, normalize("#motd"))
                        if (existing == null && connectionManager.connectionStates.value[networkId] !is IrcClientState.Ready) {
                            _community.value = _community.value.copy(error = CommunityError.CONNECTION, joining = false)
                            return@launch
                        }
                        val result =
                            existing ?: coroutineScope {
                                val rejected =
                                    async(start = CoroutineStart.UNDISPATCHED) {
                                        connectionManager.channelJoinOutcomes
                                            .filter {
                                                it is ChannelJoinOutcome.Rejected && it.networkId == networkId && normalize(it.channel) == normalize("#motd")
                                            }.first() as ChannelJoinOutcome.Rejected
                                    }
                                val joined =
                                    async(start = CoroutineStart.UNDISPATCHED) {
                                        bufferRepository.observeJoinedChannelNames(networkId).first { names -> names.any { normalize(it) == normalize("#motd") } }
                                        bufferRepository.joinedBufferId(networkId, normalize("#motd"))
                                    }
                                val disconnected =
                                    async(start = CoroutineStart.UNDISPATCHED) {
                                        connectionManager.connectionStates.first { it[networkId] !is IrcClientState.Ready }
                                    }
                                try {
                                    if (!connectionManager.joinChannel(networkId, "#motd", null)) {
                                        _community.value = _community.value.copy(error = CommunityError.CONNECTION)
                                        null
                                    } else {
                                        withTimeoutOrNull(20_000) {
                                            select<Long?> {
                                                rejected.onAwait {
                                                    _community.value = _community.value.copy(error = CommunityError.REJECTED, rejectionReason = it.reason)
                                                    null
                                                }
                                                joined.onAwait { it }
                                                disconnected.onAwait {
                                                    _community.value = _community.value.copy(error = CommunityError.CONNECTION)
                                                    null
                                                }
                                            }
                                        }.also {
                                            if (it == null && _community.value.error == null) _community.value = _community.value.copy(error = CommunityError.TIMEOUT)
                                        }
                                    }
                                } finally {
                                    rejected.cancel()
                                    joined.cancel()
                                    disconnected.cancel()
                                }
                            }
                        if (communityActive && result != null) {
                            _community.value = _community.value.copy(picker = false, openBufferId = result)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _community.value = _community.value.copy(error = CommunityError.FAILED)
                    } finally {
                        if (communityWork == coroutineContext[Job]) _community.value = _community.value.copy(joining = false)
                    }
                }
        }

        // One-shot: unmuting marked a muted backlog read, so the screen can report it and offer an undo.
        private val _muteBacklogSuppressions = MutableSharedFlow<List<MuteBacklogSuppression>>(extraBufferCapacity = 1)
        val muteBacklogSuppressions: SharedFlow<List<MuteBacklogSuppression>> = _muteBacklogSuppressions.asSharedFlow()

        private val activityRecovery = ChatListActivityRecovery(bufferRepository)
        val recoveringActivityIds: StateFlow<Set<Long>> = activityRecovery.activeIds

        private val networkActivityLedger = NetworkActivityLedger()
        private val _networkActivity = MutableStateFlow(NetworkActivityState())
        val networkActivity: StateFlow<NetworkActivityState> = _networkActivity.asStateFlow()
        private val seenNetworkActivitySequence = MutableStateFlow(0L)
        val hasUnseenNetworkActivity: StateFlow<Boolean> =
            combine(networkActivity, seenNetworkActivitySequence) { activity, seen ->
                activity.unacknowledgedCount > 0 && activity.latestAttentionSequence > seen
            }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

        fun markNetworkActivitySeen() {
            seenNetworkActivitySequence.value = networkActivityLedger.latestAttentionSequence
        }

        fun clearNetworkActivityHistory() {
            _networkActivity.value = networkActivityLedger.clearRecent()
        }

        private val activityBuffers =
            combine(historyResync.syncStatuses, networkActivity) { statuses, activity ->
                (statuses.keys + activity.active.mapNotNull(NetworkActivityIssue::bufferId) + activity.recent.mapNotNull(NetworkActivityIssue::bufferId)).sorted()
            }.distinctUntilChanged().flatMapLatest { ids ->
                if (ids.isEmpty()) {
                    flowOf(emptyMap<Long, BufferEntity?>())
                } else {
                    combine(ids.map { id -> bufferRepository.observeBuffer(id).map { id to it } }) { entries -> entries.toMap() }
                }
            }

        // Aggregate activity, debounced so a fast pass never flashes. Engine-owned counts; the
        // driver's clock is elapsed real time, which keeps the windows honest across Doze.
        val syncChrome: StateFlow<ChatListSyncChrome> =
            combine(
                historyResync.passProgress,
                historyResync.syncStatuses,
                ::syncChromeSnapshot,
            ).distinctUntilChanged()
                .presentSyncChrome(SystemClock::elapsedRealtime)
                .stateIn(viewModelScope, SharingStarted.Eagerly, ChatListSyncChrome.Hidden)

        // Deliberately kept out of the [state] combine: the enum map already defeats a retried
        // Failed's reason-string churn, but folding it into ChatListState would still recompose every
        // row on any one buffer's sync transition instead of just its own row. The existing
        // aggregate presenter also gates queued rings without changing per-row waiting cues.
        val syncIndicators: StateFlow<Map<Long, ChatListSyncIndicator>> =
            combine(
                historyResync.syncStatuses,
                syncChrome.map { it != ChatListSyncChrome.Hidden }.distinctUntilChanged(),
                networkActivity,
            ) { statuses, visible, activity ->
                val acknowledgedBuffers = activity.active.mapNotNullTo(mutableSetOf()) { if (it.acknowledged) it.bufferId else null }
                chatListSyncIndicators(statuses, visible).filterNot { (id, indicator) -> id in acknowledgedBuffers && indicator == ChatListSyncIndicator.ERROR }
            }.distinctUntilChanged()
                .stateIn(viewModelScope, WhileSubscribed(5_000), emptyMap())

        init {
            // ponytail: snapshots capture observed failures, not an exhaustive protocol log.
            // Eager ownership continues while a phone chat has disposed the list's collectors.
            viewModelScope.launch {
                combine(
                    networkRepository.observeNetworks(),
                    connectionManager.connectionStates,
                    historyResync.syncStatuses,
                    activityBuffers,
                    connectionManager.certPrompts,
                ) { networks, connections, statuses, buffers, prompts ->
                    networkActivityLedger.observe(networks, connections, statuses, buffers, prompts.mapTo(mutableSetOf()) { it.networkId }, System.currentTimeMillis())
                }.collect { _networkActivity.value = it }
            }
        }

        internal val folderSelection = savedStateHandle.getMutableStateFlow<Long?>(KEY_SELECTED_FOLDER, null)
        internal val foolsExpansion = MutableStateFlow(false)

        private val views = ChatViewSessions(savedStateHandle, chatViewPreferences)
        internal val chatViewLocale: Locale get() = context.resources.configuration.locales[0] ?: Locale.ROOT

        internal fun updateChatViews(transform: (ChatViewSession) -> ChatViewSession) {
            viewModelScope.launch { views.update(transform) }
        }

        private val nickSuggestionRequest = MutableStateFlow<NickSuggestionRequest?>(null)
        val nickSuggestions: StateFlow<NickSuggestions> =
            nickSuggestionRequest
                .flatMapLatest { request ->
                    if (request == null) {
                        flowOf(NickSuggestions())
                    } else {
                        bufferRepository
                            .observeNickSuggestions(request.networkId, request.prefix, request.selfNick)
                            .map { candidates -> NickSuggestions(request.networkId, request.prefix, candidates) }
                    }
                }.stateIn(viewModelScope, WhileSubscribed(5_000), NickSuggestions())

        // Manual drawer order the user is arranging or that Room has not published back yet. Null means
        // "stored order is authoritative"; see [pendingNetworkOrder] and [commitNetworkOrder].
        private val pendingOrder = MutableStateFlow<List<Long>?>(null)
        private val viewsAndOrder = views.state.combine(pendingOrder, ::Pair)
        private val archiveOverrides = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
        private val chatListRows =
            bufferRepository
                .observeChatList()
                .onEach { rows ->
                    val settledIds = settledArchiveOverrideIds(rows, archiveOverrides.value)
                    if (settledIds.isNotEmpty()) archiveOverrides.value = archiveOverrides.value - settledIds
                }.combine(archiveOverrides, ::applyArchiveOverrides)
        private val chatListData =
            combine(chatListRows, bufferRepository.observeInvitations(), chatFolders?.observeFolders() ?: kotlinx.coroutines.flow.flowOf(emptyList())) { rows, invitations, folders ->
                ChatListSource(rows, invitations.mapNotNull(::toChatListInvitation)) to folders
            }
        private val settingsAndLabs =
            combine(
                settingsRepository.settings,
                onboardingPrefs.completed,
                globalFeedPrefs.enabled,
                dickordLabsPrefs.enabled,
            ) { settings, onboardingComplete, globalFeedEnabled, dickordEnabled ->
                Triple(settings, onboardingComplete, globalFeedEnabled) to dickordEnabled
            }

        internal val presenceStates = connectionManager.presenceStates

        val state: StateFlow<ChatListState> =
            combine(
                chatListData,
                networkRepository.observeNetworks().combine(bouncerKindPrefs.zncNetworkIds, ::Pair),
                connectionManager.connectionStates,
                settingsAndLabs,
                viewsAndOrder,
            ) { listData, networksAndZncIds, connection, settingsAndLabs, viewsAndOrder ->
                val (networks, zncNetworkIds) = networksAndZncIds
                val (source, folders) = listData
                val rows = source.rows
                val (settingsAndOnboarding, dickordEnabled) = settingsAndLabs
                val (settings, onboardingComplete, globalFeedEnabled) = settingsAndOnboarding
                val (session, pending) = viewsAndOrder

                val storedDrawerRows = buildDrawerRows(networks, rows, connection, zncNetworkIds)
                // The stored rows already display the pending arrangement: drop the overlay so stored
                // state is authoritative again. The settled check tolerates rows that differ from what
                // the write predicted (a network deleted or added in between) — the overlay must always
                // clear eventually, or the drawer is pinned to a stale order forever. compareAndSet,
                // because a further move may have landed while this emission was built.
                if (pending != null && drawerOrderSettled(storedDrawerRows, pending)) {
                    pendingOrder.compareAndSet(pending, null)
                }

                val scoped = source.project(session.networkId, networks, dickordEnabled)
                ChatListState(
                    rows = scoped.active,
                    archivedRows = scoped.archived,
                    invitations = scoped.invitations,
                    folders = folders,
                    folderDisplayMode = settings.folderDisplayMode,
                    showFolderChatsInAll = settings.showFolderChatsInAll,
                    seasonalWordmarksEnabled = settings.seasonalWordmarksEnabled,
                    chatListSwipeAction = settings.chatListSwipeAction,
                    connection = connection,
                    queryPresenceKeys =
                        scoped.all
                            .asSequence()
                            .filter { it.type == BufferType.QUERY }
                            .mapNotNull { row ->
                                val normalize =
                                    connectionManager.clientFor(row.networkId)?.isupport?.let { it::normalize }
                                        ?: return@mapNotNull null
                                row.bufferId to PresenceKey(row.networkId, normalize(row.displayName))
                            }.toMap(),
                    networks = networks,
                    loading = false,
                    onboardingComplete = onboardingComplete,
                    friends = settings.friends,
                    fools = settings.fools,
                    foolAccounts = settings.foolAccounts,
                    views = session,
                    source = source,
                    drawerRows = applyDrawerOrder(storedDrawerRows, pending),
                    globalFeedEnabled = globalFeedEnabled,
                    mentionsEnabled = settings.mentionsEnabled,
                    mentionsPlacement = settings.mentionsPlacement,
                    showTypingIndicators = settings.showTypingIndicators,
                    dickordEnabled = dickordEnabled,
                    dickordUnreadSummary =
                        if (dickordEnabled) {
                            summarizeFolder(
                                rows.filter { row ->
                                    !row.archived && isDickordPortalConversation(row.type, row.displayName)
                                },
                            )
                        } else {
                            null
                        },
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = ChatListState(),
            )

        val titleConnecting: StateFlow<Boolean> =
            state
                .filterNot { it.loading }
                .map { titleConnectingSnapshot(it.connection, scopeNetworkIds(it.selectedNetworkId, it.networks)) }
                .distinctUntilChanged()
                .presentTitleConnecting(SystemClock::elapsedRealtime)
                .stateIn(viewModelScope, WhileSubscribed(5_000), false)

        /**
         * Hold [state] hot for as long as the app is on screen, not merely while this pane is composed.
         *
         * Navigation composes one destination on a phone, so opening a chat DISPOSES the chat list and
         * drops its only subscriber; five seconds later the whole combine is torn down. The StateFlow
         * keeps serving the last snapshot it produced, which is the one from before the reader cleared
         * the room — so returning composes the pane against stale data, paints the chat bold with its
         * old unread count, and only swaps to the truth once a cold restart (a DataStore read plus the
         * chat-list SQL and the networks query) delivers a fresh emission. That swap is the flash, and
         * the wait for it is the delay before the chat reads as read.
         *
         * Holding it here is bounded on both sides: this ViewModel dies with the chat list's own
         * back-stack entry, so nothing is kept warm once the user leaves that section of the app, and
         * [AppVisibility] stops the queries whenever the app itself leaves the screen — which is the
         * only case the subscription-scoped teardown was protecting.
         *
         * Declared after [state] on purpose: initializers run in declaration order, and an earlier one
         * would capture a null.
         */
        init {
            viewModelScope.launch {
                appVisibility.onScreen.collectLatest { onScreen -> if (onScreen) state.collect {} }
            }
        }

        fun assignFolder(
            bufferIds: Collection<Long>,
            folderId: Long?,
            onResult: (Boolean) -> Unit = {},
        ) {
            viewModelScope.launch {
                runCatching { chatFolders?.assign(bufferIds, folderId) ?: error("Folder storage unavailable.") }
                    .onSuccess { onResult(true) }
                    .onFailure { onResult(false) }
            }
        }

        fun createFolderAndAssign(
            name: String,
            icon: FolderIconRef,
            bufferIds: Collection<Long>,
            onResult: (Boolean) -> Unit = {},
        ) {
            viewModelScope.launch {
                runCatching { chatFolders?.createAndAssign(name, icon, bufferIds) ?: error("Folder storage unavailable.") }
                    .onSuccess { onResult(true) }
                    .onFailure { onResult(false) }
            }
        }

        fun setFolderExpanded(
            folderId: Long,
            expanded: Boolean,
        ) = viewModelScope.launch { chatFolders?.setExpanded(folderId, expanded) }

        fun setPinned(
            bufferId: Long,
            pinned: Boolean,
        ) = setPinned(listOf(bufferId), pinned)

        fun setPinned(
            bufferIds: Collection<Long>,
            pinned: Boolean,
        ) {
            val ids = bufferIds.toList().distinct()
            if (ids.isEmpty()) return
            viewModelScope.launch { ids.forEach { bufferRepository.setPinned(it, pinned) } }
        }

        fun setAnchored(
            bufferIds: Collection<Long>,
            anchored: Boolean,
        ) {
            val ids = bufferIds.distinct()
            viewModelScope.launch { ids.forEach { bufferRepository.setAnchored(it, anchored) } }
        }

        fun reorderAnchored(orderedIds: List<Long>) {
            viewModelScope.launch { bufferRepository.reorderAnchored(orderedIds) }
        }

        fun setMuted(
            bufferId: Long,
            muted: Boolean,
        ) = setMuted(listOf(bufferId), muted)

        fun setMuted(
            bufferIds: Collection<Long>,
            muted: Boolean,
        ) {
            val ids = bufferIds.toList().distinct()
            if (ids.isEmpty()) return
            viewModelScope.launch {
                val suppressed = ids.mapNotNull { bufferRepository.setMuted(it, muted) }
                if (suppressed.isNotEmpty()) _muteBacklogSuppressions.emit(suppressed)
            }
        }

        /** Put back the mute backlog floors an unmute advanced past (snackbar undo). */
        fun undoMuteBacklogSuppression(suppressions: List<MuteBacklogSuppression>) =
            viewModelScope.launch {
                suppressions.forEach { bufferRepository.restoreMuteBacklog(it) }
            }

        fun setArchived(
            bufferId: Long,
            archived: Boolean,
        ) = setArchived(listOf(bufferId), archived)

        fun setArchived(
            bufferIds: Collection<Long>,
            archived: Boolean,
        ) {
            val ids = bufferIds.toList().distinct()
            if (ids.isEmpty()) return
            archiveOverrides.value = archiveOverrides.value + ids.associateWith { archived }
            viewModelScope.launch {
                runCatching {
                    ids.forEach { bufferRepository.setArchived(it, archived) }
                }.onFailure {
                    archiveOverrides.value = archiveOverrides.value - ids.toSet()
                }
            }
        }

        internal fun sojuChannelAction(row: ChatListRow): SojuChannelAction? {
            if (row.type != BufferType.CHANNEL) return null
            val network = state.value.networks.firstOrNull { it.id == row.networkId }
            val client = connectionManager.sojuChannelClient(network) ?: return null
            if (!client.canAddressSojuChannel(row.displayName)) return null
            // Choose the useful action for this live membership, not a claim about why a JOIN is missing.
            val rules = client.isupport.identityRules
            val target = rules.normalize(row.displayName)
            val joined = client.joinedChannels.value.any { rules.normalize(it) == target }
            return SojuChannelAction(detach = joined) { onComplete ->
                viewModelScope.launch {
                    val completed =
                        connectionManager.clientFor(row.networkId) === client &&
                            connectionManager.setSojuChannelDetached(row.bufferId, channel = null, detached = joined)
                    onComplete(completed)
                }
            }
        }

        fun joinChannel(
            networkId: Long,
            channel: String,
            key: String?,
        ) {
            cancelNewConversationJoin()
            val client = connectionManager.clientFor(networkId)
            val ready = client?.state?.value as? IrcClientState.Ready
            val identities = persistedJoinIdentities.value
            if (client == null || ready == null || identities == null) {
                _newConversationJoin.value = newConversationJoinFailure(R.string.chatlist_join_connection_lost)
                return
            }
            val target = exactChannelTarget(channel, ready.joinIdentityRules(identities[networkId]))
            if (target == null) {
                _newConversationJoin.value = newConversationJoinFailure(R.string.chatlist_join_invalid_channel)
                return
            }
            if (key != null && !isValidChannelJoinKey(target, key)) {
                _newConversationJoin.value = newConversationJoinFailure(R.string.channel_list_join_invalid_key, revealKey = true)
                return
            }
            val attempt = NewConversationJoinAttempt(networkId, client, target)
            val work = viewModelScope.launch(start = CoroutineStart.LAZY) { awaitNewConversationJoin(attempt, key) }
            newConversationJoinAttempt = attempt
            attempt.work = work
            _newConversationJoin.value = NewConversationJoinState(joining = true)
            work.start()
        }

        fun cancelNewConversationJoin() {
            val attempt = newConversationJoinAttempt
            newConversationJoinAttempt = null
            attempt?.work?.cancel()
            _newConversationJoin.value = NewConversationJoinState()
        }

        fun consumeNewConversationJoin(bufferId: Long): Boolean {
            if (_newConversationJoin.value.openBufferId != bufferId) return false
            val canOpen = newConversationJoinAttempt?.joinedBufferId() == bufferId
            cancelNewConversationJoin()
            if (!canOpen) _newConversationJoin.value = newConversationJoinFailure(R.string.chatlist_join_connection_lost)
            return canOpen
        }

        private suspend fun awaitNewConversationJoin(
            attempt: NewConversationJoinAttempt,
            key: String?,
        ) {
            val connectionLost = newConversationJoinFailure(R.string.chatlist_join_connection_lost)
            try {
                coroutineScope {
                    val rows =
                        launch(start = CoroutineStart.UNDISPATCHED) {
                            bufferRepository.observeJoinedChannels(attempt.networkId).collect { attempt.rows.value = it }
                        }
                    val membership =
                        combine(
                            attempt.rows,
                            attempt.client.joinedChannels,
                            attempt.client.state,
                            connectionManager.connectionStates,
                            persistedJoinIdentities,
                        ) { _, _, _, _, _ ->
                            attempt.refreshJoinedBufferId()
                        }
                    try {
                        val result =
                            withTimeoutOrNull(NEW_CONVERSATION_JOIN_TIMEOUT_MS) {
                                sendAndAwaitNewConversationJoin(attempt, key, membership, connectionLost)
                            } ?: newConversationJoinFailure(R.string.channel_list_join_timeout, revealKey = key != null)
                        if (newConversationJoinAttempt !== attempt) return@coroutineScope
                        val bufferId = result.openBufferId
                        if (!attempt.isCurrentReadyClient() || (bufferId != null && attempt.joinedBufferId() != bufferId)) {
                            _newConversationJoin.value = connectionLost
                        } else {
                            _newConversationJoin.value = result
                            if (bufferId != null) {
                                membership.first { it != bufferId }
                                if (newConversationJoinAttempt === attempt) _newConversationJoin.value = connectionLost
                            }
                        }
                    } finally {
                        rows.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (newConversationJoinAttempt === attempt) {
                    _newConversationJoin.value = newConversationJoinFailure(R.string.channel_list_join_not_sent, revealKey = key != null)
                }
            } finally {
                if (newConversationJoinAttempt === attempt) newConversationJoinAttempt = null
            }
        }

        private suspend fun sendAndAwaitNewConversationJoin(
            attempt: NewConversationJoinAttempt,
            key: String?,
            membership: Flow<Long?>,
            connectionLost: NewConversationJoinState,
        ): NewConversationJoinState =
            coroutineScope {
                if (!attempt.isCurrentReadyClient()) return@coroutineScope connectionLost
                val needsJoin = !attempt.hasMembership()
                val requestId = if (needsJoin) "motd-join-${UUID.randomUUID()}" else null
                val disconnected =
                    async {
                        combine(attempt.client.state, connectionManager.connectionStates) { _, _ -> attempt.isCurrentReadyClient() }.first { !it }
                    }
                // Subscribe before sending: an immediate 475 can arrive before the write returns.
                val rejected =
                    if (requestId != null) {
                        async(start = CoroutineStart.UNDISPATCHED) {
                            connectionManager.channelJoinOutcomes.filterIsInstance<ChannelJoinOutcome.Rejected>().first {
                                it.requestId == requestId && it.networkId == attempt.networkId &&
                                    attempt.isCurrentReadyClient() && attempt.matches(it.channel)
                            }
                        }
                    } else {
                        null
                    }
                val joined =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            if (!attempt.isCurrentReadyClient()) {
                                connectionLost
                            } else if (requestId != null &&
                                !connectionManager.joinChannelForRejection(attempt.networkId, attempt.client, attempt.channel, key, requestId)
                            ) {
                                newConversationJoinFailure(R.string.channel_list_join_not_sent, revealKey = key != null)
                            } else {
                                NewConversationJoinState(openBufferId = membership.filterNotNull().first())
                            }
                        } finally {
                            if (requestId != null) attempt.client.releaseJoinRejection(attempt.channel, requestId)
                        }
                    }
                try {
                    select {
                        disconnected.onAwait { connectionLost }
                        rejected?.onAwait {
                            if (it.kind == ChannelJoinRejectionKind.BAD_KEY) {
                                newConversationJoinFailure(R.string.channel_list_join_bad_key, needsKey = true)
                            } else {
                                newConversationJoinFailure(R.string.channel_list_join_rejected)
                            }
                        }
                        joined.onAwait { it }
                    }
                } finally {
                    disconnected.cancel()
                    rejected?.cancel()
                    joined.cancel()
                }
            }

        private fun newConversationJoinFailure(
            @StringRes message: Int,
            needsKey: Boolean = false,
            revealKey: Boolean = false,
        ): NewConversationJoinState = NewConversationJoinState(error = ChannelJoinFailure(context.getString(message), needsKey), revealKey = revealKey)

        private inner class NewConversationJoinAttempt(
            val networkId: Long,
            val client: IrcClient,
            val channel: String,
        ) {
            val rows = MutableStateFlow(emptyList<JoinedChannelRow>())
            var work: Job? = null
            private var confirmedKey: String? = null
            private var confirmedRoomId: Long? = null

            fun isCurrentReadyClient(): Boolean = connectionManager.clientFor(networkId) === client && client.state.value is IrcClientState.Ready

            fun matches(other: String): Boolean {
                val ready = client.state.value as? IrcClientState.Ready ?: return false
                val persisted = persistedJoinIdentities.value?.get(networkId)
                val mapping = ready.joinMembershipMapping(persisted, ready.joinIdentityRules(persisted))
                return mapping.normalize(other) == mapping.normalize(channel)
            }

            fun hasMembership(): Boolean = membershipKey() != null

            private fun membershipKey(room: JoinedChannelRow? = null): String? {
                if (connectionManager.clientFor(networkId) !== client) return null
                val ready = client.state.value as? IrcClientState.Ready ?: return null
                val persisted = persistedJoinIdentities.value?.get(networkId)
                val rules = ready.joinIdentityRules(persisted)
                if (!rules.isChannel(channel)) return null
                val mapping = ready.joinMembershipMapping(persisted, rules)
                val target = mapping.normalize(channel)
                if (room != null && (room.networkId != networkId || mapping.normalize(room.displayName) != target)) return null
                if (client.joinedChannels.value.none { mapping.normalize(it) == target }) return null
                return rules.normalize(channel)
            }

            suspend fun refreshJoinedBufferId(): Long? {
                val key = membershipKey()
                // Use Room's stored key, not a re-folded display name that can match an older room.
                confirmedRoomId = if (key != null && rows.value.isNotEmpty()) bufferRepository.joinedBufferId(networkId, key) else null
                confirmedKey = key
                return joinedBufferId()
            }

            fun joinedBufferId(): Long? {
                val room = rows.value.firstOrNull { it.bufferId == confirmedRoomId } ?: return null
                val key = membershipKey(room) ?: return null
                return room.bufferId.takeIf { key == confirmedKey }
            }
        }

        private fun IrcClientState.Ready?.joinIdentityRules(persisted: NetworkIdentityEntity?): IrcIdentityRules =
            if (this == null) {
                persisted?.identityRules ?: IrcIdentityRules()
            } else {
                IrcIdentityRules.from(
                    isupport["CASEMAPPING"] ?: persisted?.caseMapping.takeUnless { "CASEMAPPING" in removedIsupport },
                    isupport["CHANTYPES"] ?: persisted?.chanTypes.takeUnless { "CHANTYPES" in removedIsupport },
                )
            }

        private fun IrcClientState.Ready.joinMembershipMapping(
            persisted: NetworkIdentityEntity?,
            rules: IrcIdentityRules,
        ): IrcCaseMapping =
            // Until the casemap is known, use the default storage key but don't infer punctuation aliases.
            if (isupport["CASEMAPPING"] == null && "CASEMAPPING" !in removedIsupport && persisted?.caseMapping == null) {
                IrcCaseMapping.Ascii
            } else {
                rules.caseMapping
            }

        fun acceptInvitation(messageId: Long) =
            viewModelScope.launch {
                connectionManager.acceptInvite(messageId)
            }

        fun ignoreInvitation(messageId: Long) =
            viewModelScope.launch {
                connectionManager.dismissInvite(messageId)
            }

        /**
         * Delete a chat/buffer from the list. QUERY/SERVER rows are local-only and are removed at once.
         * CHANNEL rows are marked pending immediately (which hides them from every normal projection);
         * the process-scoped coordinator performs the server close and removes history only after it
         * succeeds. Scope selection keys off networkId, never a bufferId, so no scope reset is needed.
         */
        fun deleteBuffer(row: ChatListRow) = deleteBuffers(listOf(row))

        fun deleteBuffers(rows: Collection<ChatListRow>) {
            val targets = rows.toList().distinctBy(ChatListRow::bufferId)
            if (targets.isEmpty()) return
            viewModelScope.launch {
                targets.forEach { row ->
                    if (row.type == BufferType.CHANNEL) {
                        channelCloseCoordinator.requestClose(row.bufferId)
                    } else {
                        bufferRepository.deleteBuffer(row.bufferId)
                    }
                }
            }
        }

        /** Find-or-create a query buffer, then hand the id to [onOpen] for navigation. */
        fun messageUser(
            networkId: Long,
            nick: String,
            onOpen: (Long) -> Unit,
        ) = viewModelScope.launch {
            val bufferId = connectionManager.ensureQueryBuffer(networkId, nick)
            onOpen(bufferId)
        }

        /** Starts or clears the bounded local nickname query used only while the message tab is active. */
        fun queryNickSuggestions(
            networkId: Long?,
            prefix: String,
        ) {
            val trimmed = prefix.trim()
            val network = networkId?.let { id -> state.value.networks.firstOrNull { it.id == id } }
            nickSuggestionRequest.value =
                if (network == null || trimmed.isEmpty()) {
                    null
                } else {
                    NickSuggestionRequest(
                        network.id,
                        trimmed,
                        (connectionManager.connectionStates.value[network.id] as? IrcClientState.Ready)?.nick ?: network.nick,
                    )
                }
        }

        // -- Manual drawer order (see DrawerReorder.kt for the pure move rules) --
        //
        // Persistence timing: a completed intent is written once, immediately. The move actions are one
        // intent each, so they persist as they happen. A drag lives entirely in the composable while the
        // finger is down and arrives here once, as the finished arrangement, on any termination (drop,
        // cancel, drawer dismissed mid-drag) — a write per crossed row would persist arrangements the
        // user was only passing through. So the only order that can be lost is one whose gesture never
        // finished.

        /** Move a drawer entry one position within its sibling list and persist immediately. */
        fun moveNetwork(
            networkId: Long,
            delta: Int,
        ) {
            val moved = movedRows(networkId, delta) ?: return
            persistNetworkOrder(drawerOrderIds(moved))
        }

        /**
         * Persist the arrangement a finished drag is showing. [orderIds] is layered onto the live rows
         * before writing, so a network that appeared mid-drag keeps its place and a deleted id drops
         * out. An arrangement the drawer already shows writes nothing — a drag that only wobbled in
         * place, or returned everything to where it started, is not an intent to reorder.
         */
        fun commitNetworkOrder(orderIds: List<Long>) {
            val current = applyDrawerOrder(state.value.drawerRows, pendingOrder.value)
            val order = drawerOrderIds(applyDrawerOrder(current, orderIds))
            if (order == drawerOrderIds(current)) return
            persistNetworkOrder(order)
        }

        /** Rows after moving [networkId] by [delta], or null when the move is not possible. */
        private fun movedRows(
            networkId: Long,
            delta: Int,
        ): List<DrawerRow>? {
            // Layer the pending order over the published state: consecutive drag steps must not race a
            // recomposition, and a step computed from a stale arrangement would move the wrong row.
            val rows = applyDrawerOrder(state.value.drawerRows, pendingOrder.value)
            if (!canMoveDrawerRow(rows, networkId, delta)) return null
            return moveDrawerRow(rows, networkId, delta)
        }

        private fun persistNetworkOrder(order: List<Long>) {
            // Keep showing the new arrangement until Room publishes it, so the drawer never flickers
            // back through the old order between the write and its invalidation.
            pendingOrder.value = order
            viewModelScope.launch {
                runCatching { networkRepository.reorderNetworks(order) }
                    // A failed write will never be published back; drop the overlay rather than pin
                    // the drawer to an arrangement the database never accepted (archiveOverrides idiom).
                    .onFailure { pendingOrder.compareAndSet(order, null) }
            }
        }

        fun connect(networkId: Long) = viewModelScope.launch { connectionManager.connect(networkId) }

        fun disconnect(networkId: Long) =
            viewModelScope.launch {
                _networkActivity.value = networkActivityLedger.stop(networkId)
                connectionManager.disconnect(networkId)
            }

        /** Global go-offline: disconnect every network (in-memory intent, resets on restart). */
        fun goOffline() =
            viewModelScope.launch {
                state.value.networks.forEach {
                    _networkActivity.value = networkActivityLedger.stop(it.id)
                    connectionManager.disconnect(it.id)
                }
            }

        /** Global go-online: connect everything (explicit "connect all", may include autoConnect=false). */
        fun goOnline() =
            viewModelScope.launch {
                state.value.networks.forEach { connectionManager.connect(it.id) }
            }

        /** Find-or-create the SERVER buffer for [networkId], then navigate to it. */
        fun openServerBuffer(
            networkId: Long,
            onOpen: (Long) -> Unit,
        ) = viewModelScope.launch {
            onOpen(connectionManager.ensureServerBuffer(networkId))
        }

        /** Inspector actions carry the observed episode/revision so stale sheets cannot act anew. */
        fun networkActivityAction(
            issue: NetworkActivityIssue,
            action: NetworkActivityAction,
            onOpenBuffer: (Long) -> Unit,
            onOpenSettings: (Long) -> Unit,
        ) = viewModelScope.launch {
            val navigation = action == NetworkActivityAction.SETTINGS || action == NetworkActivityAction.SERVER_MESSAGES || action == NetworkActivityAction.OPEN_CHAT
            val current = networkActivityLedger.current(issue, includeRecent = navigation) ?: return@launch
            if (networkRepository.networkById(current.networkId) == null) return@launch
            if (networkActivityLedger.current(issue, includeRecent = navigation) == null) return@launch
            if (current.disposition == null && action != NetworkActivityAction.ACKNOWLEDGE) {
                val reported = networkActivity.value.networks.firstOrNull { it.id == current.networkId } ?: return@launch
                if (current.bufferId == null) {
                    if (reported.connection != connectionManager.connectionStates.value[current.networkId]) return@launch
                } else if (reported.history.firstOrNull { it.bufferId == current.bufferId }?.status != historyResync.syncStatuses.value[current.bufferId]) {
                    return@launch
                }
            }
            when (action) {
                NetworkActivityAction.ACKNOWLEDGE -> {
                    // Acknowledgement is local presentation, including retry/unknown states.
                    _networkActivity.value = networkActivityLedger.acknowledge(issue)
                }

                NetworkActivityAction.CONNECT -> {
                    if (current.bufferId != null) return@launch
                    val live = connectionManager.connectionStates.value[current.networkId]
                    if (live is IrcClientState.Ready || live == IrcClientState.Connecting || live == IrcClientState.Registering) return@launch
                    if (connectionManager.certPrompts.value.none { it.networkId == current.networkId }) connectionManager.connect(current.networkId)
                }

                NetworkActivityAction.SETTINGS -> {
                    onOpenSettings(current.networkId)
                }

                NetworkActivityAction.SERVER_MESSAGES -> {
                    val id = connectionManager.ensureServerBuffer(current.networkId)
                    if (networkRepository.networkById(current.networkId) != null && networkActivityLedger.current(issue, includeRecent = true) != null) onOpenBuffer(id)
                }

                NetworkActivityAction.OPEN_CHAT, NetworkActivityAction.RETRY_HISTORY -> {
                    val bufferId = current.bufferId ?: return@launch
                    val id = bufferRepository.canonicalBufferId(bufferId) ?: return@launch
                    val room = bufferRepository.observeBuffer(id).first()?.takeUnless { it.dismissed || it.pendingCloseAt != null } ?: return@launch
                    if (room.networkId != current.networkId) return@launch
                    if (networkActivityLedger.current(issue, includeRecent = navigation) == null) return@launch
                    if (action == NetworkActivityAction.OPEN_CHAT) {
                        onOpenBuffer(id)
                    } else {
                        val status = historyResync.syncStatuses.value[bufferId]
                        val exactCause =
                            when (status) {
                                is HistorySyncStatus.Failed -> current.kind == NetworkActivityKind.HISTORY_FAILED && current.reason == status.reason
                                is HistorySyncStatus.Partial -> current.kind == NetworkActivityKind.HISTORY_PARTIAL && current.reason == status.reason
                                else -> false
                            }
                        if (!exactCause) return@launch
                        val client = connectionManager.clientFor(current.networkId) ?: return@launch
                        if (connectionManager.connectionStates.value[current.networkId] !is IrcClientState.Ready) return@launch
                        // The coordinator owns settlement. A return value alone cannot prove the
                        // published status's generation survived dismissal or a superseding pass.
                        historyResync.reconcileBuffer(room, client, statusOwnerId = bufferId, isCurrent = { connectionManager.clientFor(current.networkId) === client })
                    }
                }
            }
        }

        fun networkActivityNetworkAction(
            networkId: Long,
            action: NetworkActivityAction,
            onOpenBuffer: (Long) -> Unit,
            onOpenSettings: (Long) -> Unit,
        ) = viewModelScope.launch {
            if (networkRepository.networkById(networkId) == null) return@launch
            when (action) {
                NetworkActivityAction.CONNECT -> {
                    val live = connectionManager.connectionStates.value[networkId]
                    if (live is IrcClientState.Ready || live == IrcClientState.Connecting || live == IrcClientState.Registering) return@launch
                    if (connectionManager.certPrompts.value.none { it.networkId == networkId }) connectionManager.connect(networkId)
                }

                NetworkActivityAction.SETTINGS -> {
                    onOpenSettings(networkId)
                }

                NetworkActivityAction.SERVER_MESSAGES -> {
                    onOpenBuffer(connectionManager.ensureServerBuffer(networkId))
                }

                else -> {
                    return@launch
                }
            }
        }

        /** Mark every currently unread chat in the current drawer scope through one Room snapshot. */
        fun markCurrentScopeRead() {
            val bufferIds = unreadBufferIds(state.value.rows)
            if (bufferIds.isEmpty()) return
            viewModelScope.launch { markChatsRead(bufferIds, readMarkerRepository, connectionManager) }
        }

        /** Mark every active Discord portal conversation read across bridge networks. */
        fun markDickordRead() {
            viewModelScope.launch {
                val bufferIds = dickordUnreadBufferIds(bufferRepository.observeChatList().first())
                if (bufferIds.isNotEmpty()) markChatsRead(bufferIds, readMarkerRepository, connectionManager)
            }
        }

        /**
         * Mark an explicit selection read, muted rows included: mark-all deliberately skips muted
         * chats, but a user hand-selecting one is opting it in on purpose.
         */
        fun markSelectedRead(bufferIds: Collection<Long>) {
            val ids = bufferIds.toList().distinct()
            if (ids.isEmpty()) return
            viewModelScope.launch { markChatsRead(ids, readMarkerRepository, connectionManager) }
        }

        /** Load missing history; Room alone decides when its activity cue is no longer owed. */
        fun clearActivityDots(bufferIds: Collection<Long>) {
            activityRecovery.launch(viewModelScope, bufferIds) { ids ->
                recoverChatListActivity(ids, bufferRepository, connectionManager, historyResync, gapFiller)
            }
        }

        private companion object {
            const val KEY_SELECTED_FOLDER = "selected_folder"
            const val NEW_CONVERSATION_JOIN_TIMEOUT_MS = 20_000L
        }
    }

/** Main-thread batch ownership keeps recovery chrome attached to canonical rooms through merges. */
internal class ChatListActivityRecovery(
    private val buffers: BufferRepository,
) {
    private val _activeIds = MutableStateFlow<Set<Long>>(emptySet())
    val activeIds: StateFlow<Set<Long>> = _activeIds.asStateFlow()

    // Requested ids identify a batch for its lifetime; its value follows their current room ids.
    private val batches = mutableMapOf<Set<Long>, Set<Long>>()

    fun launch(
        scope: CoroutineScope,
        bufferIds: Collection<Long>,
        work: suspend (Set<Long>) -> Unit,
    ): Job? {
        val ids = bufferIds.filterTo(mutableSetOf()) { id -> id !in _activeIds.value && batches.keys.none { id in it } }
        if (ids.isEmpty()) return null
        batches[ids] = ids
        publish()
        return scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coroutineScope {
                    val observation =
                        launch {
                            combine(ids.map(buffers::observeBuffer)) { rooms ->
                                rooms.mapNotNull { it?.id }.toSet()
                            }.collect { canonicalIds ->
                                batches[ids] = canonicalIds
                                publish()
                            }
                        }
                    try {
                        work(ids)
                    } finally {
                        observation.cancel()
                    }
                }
            } finally {
                batches.remove(ids)
                publish()
            }
        }
    }

    private fun publish() {
        _activeIds.value = buildSet { batches.values.forEach { addAll(it) } }
    }
}

/** Exact-buffer newest reconciliation must finish on the same client before interior recovery. */
internal suspend fun recoverChatListActivity(
    bufferIds: Collection<Long>,
    buffers: BufferRepository,
    connections: ConnectionManager,
    resync: HistoryResyncController,
    gaps: HistoryGapFiller,
) {
    val rooms =
        bufferIds
            .mapNotNull { buffers.canonicalBufferId(it) }
            .distinct()
            .mapNotNull { buffers.observeBuffer(it).first() }
            .filter { it.type != BufferType.SERVER && it.redirectToRoomId == null && it.pendingCloseAt == null && !it.dismissed }
            .distinctBy(BufferEntity::id)
    for ((networkId, selected) in rooms.groupBy(BufferEntity::networkId)) {
        val client = connections.clientFor(networkId) ?: continue
        val isCurrent = { connections.clientFor(networkId) === client }
        for (room in selected) {
            if (!isCurrent()) break
            try {
                val newest = resync.reconcileBuffer(room, client, preserveUnread = true, isCurrent = isCurrent)
                if (!isCurrent()) break
                val canDrain =
                    newest is HistoryResyncState.Updated ||
                        newest == HistoryResyncState.UpToDate ||
                        (newest is HistoryResyncState.Incomplete && newest.inserted > 0)
                if (canDrain) {
                    // Reconcile owns its sync status; a wrapping manualPass would falsely settle it.
                    gaps.drainGaps(room.id, client, isCurrent)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed room keeps its cue and must not prevent recovery of the other selections.
            }
        }
    }
}

internal fun toChatListInvitation(event: InvitationEventRow): ChatListInvitation? {
    val payload = InvitePayloadV1.decode(event.eventPayload) ?: return null
    return ChatListInvitation(
        messageId = event.messageId,
        bufferId = event.bufferId,
        networkId = event.networkId,
        networkName = event.networkName,
        inviter = payload.inviter,
        channel = payload.channel,
        text = event.text,
        state = event.inviteState,
        serverTime = event.serverTime,
    )
}

/** Pending archive writes should move rows immediately, then disappear once Room agrees. */
internal fun applyArchiveOverrides(
    rows: List<ChatListRow>,
    overrides: Map<Long, Boolean>,
): List<ChatListRow> {
    if (overrides.isEmpty()) return rows
    return rows.map { row ->
        val archived = overrides[row.bufferId] ?: return@map row
        if (row.archived == archived) row else row.copy(archived = archived)
    }
}

/** Override entries are only optimistic; matched Room emissions become authoritative again. */
internal fun settledArchiveOverrideIds(
    rows: List<ChatListRow>,
    overrides: Map<Long, Boolean>,
): Set<Long> {
    if (overrides.isEmpty()) return emptySet()
    val byId = rows.associateBy(ChatListRow::bufferId)
    return overrides.filter { (id, archived) -> byId[id]?.archived == archived }.keys
}

internal fun dickordUnreadBufferIds(rows: List<ChatListRow>): List<Long> =
    unreadBufferIds(
        rows.filter { row ->
            !row.archived && isDickordPortalConversation(row.type, row.displayName)
        },
    )

/** Portal-owned rows leave only the ordinary projection; disabling the Lab is an identity no-op. */
internal fun ordinaryChatListRows(
    rows: List<ChatListRow>,
    dickordEnabled: Boolean,
): List<ChatListRow> =
    if (dickordEnabled) {
        rows.filterNot { row -> isDickordPortalConversation(row.type, row.displayName) }
    } else {
        rows
    }
