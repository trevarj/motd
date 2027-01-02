package io.github.trevarj.motd.ui.chat

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.isValidAiText
import io.github.trevarj.motd.attachment.MetadataNotSupportedException
import io.github.trevarj.motd.attachment.UploadRecord
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioMetadata
import io.github.trevarj.motd.audio.AudioMetadataRepository
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.CachedAudioMetadata
import io.github.trevarj.motd.audio.ReadAloudController
import io.github.trevarj.motd.audio.ReadAloudSelection
import io.github.trevarj.motd.avatar.AvatarController
import io.github.trevarj.motd.avatar.ConversationAvatarOutcome
import io.github.trevarj.motd.avatar.NoopAvatarController
import io.github.trevarj.motd.bouncer.isBouncerConsole
import io.github.trevarj.motd.call.CALL_LINK_PREFIX
import io.github.trevarj.motd.call.CallPrefs
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.call.recognizeCallLink
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.db.ComposerDraftEntity
import io.github.trevarj.motd.data.db.DccDirection
import io.github.trevarj.motd.data.db.DccTransferDao
import io.github.trevarj.motd.data.db.DccTransferEntity
import io.github.trevarj.motd.data.db.DccTransferState
import io.github.trevarj.motd.data.db.JoinedChannelRow
import io.github.trevarj.motd.data.db.MemberEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkIdentityDao
import io.github.trevarj.motd.data.db.NetworkIdentityEntity
import io.github.trevarj.motd.data.db.RetainedGalleryRow
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.UserDao
import io.github.trevarj.motd.data.db.identityRules
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.data.prefs.AccountReminderStore
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import io.github.trevarj.motd.data.prefs.ContentPreviewPrefs
import io.github.trevarj.motd.data.prefs.EbooksLabsPrefs
import io.github.trevarj.motd.data.prefs.FoolAccountStore
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.NoopAccountReminderStore
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.ReplyConfig
import io.github.trevarj.motd.data.prefs.ReplyPrefs
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.repo.BufferRepository
import io.github.trevarj.motd.data.repo.ChatPageCache
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewRepository
import io.github.trevarj.motd.data.repo.MessageRepository
import io.github.trevarj.motd.data.repo.NetworkIgnoreRepository
import io.github.trevarj.motd.data.repo.ViewportRefreshAnchor
import io.github.trevarj.motd.data.repo.entryAnchorPagingKey
import io.github.trevarj.motd.data.sync.HistoryGapFiller
import io.github.trevarj.motd.data.sync.HistoryPageLoader
import io.github.trevarj.motd.data.sync.LiveMentionArrivals
import io.github.trevarj.motd.data.sync.NoopHistoryGapFiller
import io.github.trevarj.motd.data.sync.historySource
import io.github.trevarj.motd.data.visibility.CONVERSATION_KINDS
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilityReader
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.dcc.DccSendUnavailableException
import io.github.trevarj.motd.dcc.DccTransferController
import io.github.trevarj.motd.dcc.PreparedDccSend
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.di.IoDispatcher
import io.github.trevarj.motd.diagnostics.AutoFollowTrace
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.irc.client.HistoryAvailability
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.canSendReactionTags
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.service.ChannelWatchDuration
import io.github.trevarj.motd.service.ChatReceiveSoundPresentation
import io.github.trevarj.motd.service.ComposerSubmission
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.ForegroundBufferTracker
import io.github.trevarj.motd.service.HistoryResyncController
import io.github.trevarj.motd.service.HistorySyncStatus
import io.github.trevarj.motd.service.ImmediateWireAcceptance
import io.github.trevarj.motd.service.NotificationMode
import io.github.trevarj.motd.service.NotificationSettings
import io.github.trevarj.motd.service.RosterLoadState
import io.github.trevarj.motd.service.SendAcceptance
import io.github.trevarj.motd.service.SendRejectionReason
import io.github.trevarj.motd.service.SingleLineDestination
import io.github.trevarj.motd.service.TypingTracker
import io.github.trevarj.motd.service.serviceMenu
import io.github.trevarj.motd.service.sojuChannelClient
import io.github.trevarj.motd.ui.ai.AiComposerDraftSnapshot
import io.github.trevarj.motd.ui.components.ChannelNotificationPresentation
import io.github.trevarj.motd.ui.components.ReactionChip
import io.github.trevarj.motd.ui.components.ReplyPreviewData
import io.github.trevarj.motd.ui.components.ReplyPreviewState
import io.github.trevarj.motd.ui.components.deriveChannelNotificationPresentation
import io.github.trevarj.motd.ui.components.insertAtCursor
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.share.AssignedAttachment
import io.github.trevarj.motd.ui.share.PendingShareStore
import io.github.trevarj.motd.ui.share.filterShareTargets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedQueue
import javax.inject.Inject

internal data class CallInviteResult(
    val accepted: Int = 0,
    val failed: List<String> = emptyList(),
    val tooLong: Boolean = false,
    val uncertain: Boolean = false,
    val wireFailures: List<String> = emptyList(),
)

private val callNoteControls = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+")

internal fun callInviteText(
    url: String,
    note: String,
): String {
    val cleanNote = note.replace(callNoteControls, " ").trim()
    return if (cleanNote.isEmpty()) "$CALL_LINK_PREFIX$url" else "$CALL_LINK_PREFIX$url $cleanNote"
}

/** CTCP wraps its request text in this delimiter inside an ordinary PRIVMSG. */
private const val CTCP_DELIMITER = "\u0001"

private const val MAX_REPLY_PREVIEW_CACHE = 128
private const val MAX_REACTION_WINDOW_MSGIDS = 500
private const val CONVERSATION_LINK_PAGE_SIZE = 64
private const val MAX_JUMP_RETURNS = 8

/** Reading geometry is relative to the measured event, never its transient Paging rank. */
internal data class ChatReturnAnchor(
    val roomId: Long,
    val eventId: Long,
    val offset: Int,
)

/**
 * Single UI state for the chat screen. `pagingFlow` is the cached message stream;
 * `replyTo`/`typingNicks`/`connState`/`composerNick` drive the composer + header. `members` feeds autocomplete.
 */
data class ChatState(
    val buffer: BufferEntity? = null,
    val memberCount: Int? = null,
    val typingNicks: List<String> = emptyList(),
    val replyTo: MessageEntity? = null,
    val replySenderNotInChannel: Boolean = false,
    // Null means the buffer/connection snapshot has not loaded yet. Do not use Disconnected as a
    // loading sentinel: it briefly paints a false status while entering an already-connected chat.
    val connState: IrcClientState? = null,
    val conversationLayout: ConversationLayoutState = ConversationLayoutState(),
    val conversationPresence: ConversationPresenceState = ConversationPresenceState(),
    val conversationHistorySync: ConversationHistorySyncState = ConversationHistorySyncState(),
    // True for a CHANNEL buffer we are no longer a member of (server-confirmed or reflected self-PART).
    // Drives the "You're not in #channel — Rejoin" banner and disables the composer.
    val parted: Boolean = false,
    val composerNick: String? = null,
    val sojuChannelCommands: Boolean = false,
)

data class ComposerDraftState(
    val text: String = "",
    val hydrated: Boolean = false,
    val revision: Long = 0,
    val replyTo: MessageEntity? = null,
    val submittingReply: Boolean = false,
    val submittingMessage: Boolean = false,
    val errorRes: Int? = null,
)

internal data class ComposerUploadCompletion(
    val roomId: Long,
    val id: Long,
    val imageReceipt: Pair<String, Long>?,
)

internal class ComposerUploadAttempt(
    val id: Long,
    val complete: (UploadRecord, TextFieldValue?) -> TextFieldValue?,
)

private data class DraftSnapshot(
    val roomId: Long,
    val text: String,
    val replyToEventId: Long?,
    val revision: Long,
)

/** One user-visible draft revision may produce at most one outbound submission. */
private data class DraftSubmissionKey(
    val roomId: Long,
    val revision: Long,
)

// Only prose goes to the model. Re-parse the assembled draft before Apply: a result
// that changes the command, the target, or the literal-slash escape is preview-only.
internal fun aiProsePrefix(plain: String): String? {
    when (val command = parseCommand(plain)) {
        is ChatCommand.Message -> {
            val trimmed = plain.trimStart()
            if (!trimmed.startsWith('/')) return ""
            if (trimmed.startsWith("//")) {
                if (command.text.startsWith("/me ") || trimmed.drop(2).isBlank()) return null
                return plain.take(plain.length - trimmed.length + 2)
            }
        }

        is ChatCommand.Msg -> {
            if (command.nick.isAdminTarget() || command.text.startsWith("/me ")) return null
        }

        is ChatCommand.Notice -> {
            if (command.target.isAdminTarget()) return null
        }

        else -> {
            return null
        }
    }
    val start = messageFormattingRange(plain)?.first ?: return null
    return plain.take(start).takeIf { it.isNotBlank() }
}

private fun String.isAdminTarget(): Boolean = startsWith('*') || contains(',') || substringBefore('@').endsWith("Serv", ignoreCase = true)

private fun BufferEntity.isProseRoom(): Boolean = type == BufferType.CHANNEL || (type == BufferType.QUERY && !ircTarget.isAdminTarget())

private sealed interface DraftCommand {
    data class Persist(
        val snapshot: DraftSnapshot,
        val write: ComposerDraftStore.DraftWrite,
    ) : DraftCommand

    data class Restore(
        val session: Long,
        val roomId: Long,
        val read: ComposerDraftStore.DraftRead,
    ) : DraftCommand

    data class AppendSharedLinks(
        val roomId: Long,
        val urls: List<String>,
        val asAlbum: Boolean,
        val result: CompletableDeferred<Boolean>,
        val write: ComposerDraftStore.DraftWrite,
    ) : DraftCommand

    data class PrepareSubmission(
        val snapshot: DraftSnapshot,
        val result: CompletableDeferred<ComposerDraftEntity?>,
        val write: ComposerDraftStore.DraftWrite,
        val editorSend: Boolean,
    ) : DraftCommand

    data class ClearSubmission(
        val persisted: ComposerDraftEntity,
        val result: CompletableDeferred<Unit>,
    ) : DraftCommand
}

private data class PreparedDraftSubmission(
    val snapshot: DraftSnapshot,
    val persisted: ComposerDraftEntity,
)

/**
 * Why a submission did or did not reserve the rendered draft.
 *
 * A bare null used to cover both refusals, which made a genuinely lost send indistinguishable from
 * the deliberate duplicate-tap guard: the message never went out, the composer never cleared, and
 * nothing was reported. [Duplicate] stays silent because the first tap is already on its way;
 * [Stale] is a real loss and must put the text back and say so.
 */
private sealed interface DraftSubmissionOutcome {
    data class Prepared(
        val submission: PreparedDraftSubmission,
    ) : DraftSubmissionOutcome

    data object Duplicate : DraftSubmissionOutcome

    data object Stale : DraftSubmissionOutcome

    data object PersistenceFailed : DraftSubmissionOutcome
}

internal fun MessageEntity.toReplyPreviewData(): ReplyPreviewData = ReplyPreviewData(sender, text, ircFormattedText)

/** Immediately removes already-tracked peer activity when the privacy preference changes. */
internal fun visibleTypingNicks(
    nicks: List<String>,
    showTypingIndicators: Boolean,
): List<String> = if (showTypingIndicators) nicks else emptyList()

internal fun visibleTypingNicks(
    typing: Flow<List<String>>,
    settings: Flow<Settings>,
): Flow<List<String>> =
    typing.combine(settings.map { it.showTypingIndicators }) { nicks, show ->
        visibleTypingNicks(nicks, show)
    }

/**
 * Wire text for resending a failed row. An ACTION is stored with its `/me ` prefix stripped, so
 * re-prefix it; the manager rewrites `/me ` back into a CTCP ACTION. Non-ACTION kinds resend
 * verbatim.
 */
fun resendText(
    kind: io.github.trevarj.motd.data.db.MessageKind,
    text: String,
): String = if (kind == io.github.trevarj.motd.data.db.MessageKind.ACTION) "/me $text" else text

/**
 * Recreate the repository Paging generation when a behavioral filter changes. Transforming the
 * same PagingData from `combine` would emit its single-collector pageEventFlow a second time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun repositoryMessagePages(
    source: (MessageVisibilitySpec) -> Flow<PagingData<MessageEntity>>,
    specs: Flow<MessageVisibilitySpec>,
): Flow<ChatPagingGeneration> =
    specs.transformLatest { spec ->
        coroutineScope {
            // The child scope retires cached page events with their spec, not at ViewModel death.
            emit(ChatPagingGeneration(spec, source(spec).cachedIn(this)))
            awaitCancellation()
        }
    }

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
class ChatViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        private val messageRepository: MessageRepository,
        private val bufferRepository: BufferRepository,
        private val networkDao: NetworkDao,
        private val networkIdentityDao: NetworkIdentityDao,
        private val dccTransferDao: DccTransferDao,
        private val dccTransferController: DccTransferController,
        private val connectionManager: ConnectionManager,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val typingTracker: TypingTracker,
        private val foregroundBufferTracker: ForegroundBufferTracker,
        private val linkPreviewRepository: LinkPreviewRepository,
        private val audioMetadataRepository: AudioMetadataRepository,
        private val audioPlaybackController: AudioPlaybackController,
        private val draftStore: ComposerDraftStore,
        private val pendingShareStore: PendingShareStore,
        // Gesture-orb hand-off; the plain default keeps hand-built call sites free of another store.
        private val attachmentRequestStore: AttachmentRequestStore = AttachmentRequestStore(),
        private val scrollPositionStore: ChatScrollPositionStore,
        // The single wire-fetch primitive; the jump AROUND prefetch admits on its per-network wire gate.
        private val historyPageLoader: HistoryPageLoader,
        private val settingsRepository: SettingsRepository,
        foolAccountStore: FoolAccountStore,
        private val replyPrefs: ReplyPrefs,
        private val ebooksLabsPrefs: EbooksLabsPrefs,
        private val visibilityReader: MessageVisibilityReader,
        private val historyResyncCoordinator: HistoryResyncController,
        private val userDao: UserDao,
        private val networkIgnoreRepository: NetworkIgnoreRepository,
        // Narrow seam over HistoryGapFillCoordinator; the Noop default keeps hand-built call sites
        // (tests) free of a live history transport.
        private val gapFiller: HistoryGapFiller = NoopHistoryGapFiller,
        private val avatarController: AvatarController = NoopAvatarController,
        private val accountReminderStore: AccountReminderStore = NoopAccountReminderStore,
        // The app's own decision journal, handed to the screen so the timeline's Paging generations can
        // be journalled alongside the history-fetch decisions that cause them. Public because the
        // consumer is the composable, not this class; Noop default for hand-built call sites, as
        // gapFiller above.
        val diagnostics: DiagnosticLogger = DiagnosticLogger.Noop,
        private val notificationSettings: NotificationSettings = NotificationSettings.Noop,
        private val clock: AppClock = AppClock(System::currentTimeMillis),
        contentPreviewPrefs: ContentPreviewPrefs,
        private val readAloudController: ReadAloudController,
        internal val receiveSoundPresentation: ChatReceiveSoundPresentation = ChatReceiveSoundPresentation(),
        internal val liveMentionArrivals: LiveMentionArrivals = LiveMentionArrivals(),
        private val callPrefs: CallPrefs,
    ) : ViewModel() {
        internal val shownMentionShimmers = mutableSetOf<Long>()

        val contentPreviews: StateFlow<ContentPreviewConfig> =
            contentPreviewPrefs.config
                // Start closed until DataStore emits, so a persisted opt-out cannot race initial composition.
                .stateIn(
                    viewModelScope,
                    SharingStarted.Eagerly,
                    ContentPreviewConfig(showImages = false, showLinkPreviews = false),
                )

        val readAloudState = readAloudController.state
        val readAloudConfig = readAloudController.config
        val readAloudVoices = readAloudController.voices

        fun toggleReadAloud() {
            val id = operationalBufferId.value
            readAloudController.setEnabled(id, !(readAloudState.value.enabled && readAloudState.value.roomId == id))
        }

        fun readAloudPrevious() = readAloudController.previous()

        fun readAloudPauseResume() = readAloudController.togglePaused()

        fun readAloudSkip() = readAloudController.skip()

        fun readAloudLatest() = readAloudController.latest()

        fun readAloudMessage(message: MessageEntity) {
            if (message.bufferId == operationalBufferId.value) readAloudController.readMessage(message)
        }

        fun stopReadAloud() = readAloudController.stop()

        fun openReadAloudOptions() = readAloudController.openVoiceOptions()

        fun saveReadAloudOptions(config: ReadAloudSelection) = readAloudController.saveVoiceOptions(config)

        fun previewReadAloud(config: ReadAloudSelection) = readAloudController.preview(operationalBufferId.value, config)

        val replyConfig: StateFlow<ReplyConfig> =
            replyPrefs.config
                .stateIn(viewModelScope, SharingStarted.Eagerly, ReplyConfig())
        private val route: ChatRoute = savedStateHandle.toRoute<ChatRoute>()
        val bufferId: Long = route.bufferId

        fun setChannelNotificationMode(mode: NotificationMode?) = updateChannelNotifications { notificationSettings.setChannel(it, mode) }

        fun startWatch(duration: ChannelWatchDuration) = updateChannelNotifications { notificationSettings.startWatch(it, duration.millis) }

        fun stopWatch() = updateChannelNotifications(notificationSettings::stopWatch)

        private fun updateChannelNotifications(action: suspend (Long) -> Boolean) =
            viewModelScope.launch {
                val written =
                    try {
                        action(operationalBufferId.value)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.NotificationSettingsWriteFailed)
            }

        /** This screen was opened by a deep link/notification tap rather than by a plain room open. */
        private val routeHasDeepJump: Boolean =
            route.jumpToTime > 0 || route.jumpToEventId != null || route.jumpToMsgid != null

        // Behavioral filter (JPQ visibility + fools HIDE). Distinct so unrelated settings edits don't
        // re-emit the paging stream. ChatState is untouched — the screen collects
        // [settings] separately (mirrors R1 keeping the 5-ary combine stable).
        private val _hiddenFoolsRevealed = MutableStateFlow(false)
        val hiddenFoolsRevealed: StateFlow<Boolean> = _hiddenFoolsRevealed.asStateFlow()

        // Unlike exact-jump Hidden admission, Show fools expands every fool for this visit.
        private val _expandAllFools = MutableStateFlow(false)
        val expandAllFools: StateFlow<Boolean> = _expandAllFools.asStateFlow()

        // Entry indices and live pages must agree about every room-specific event filter.
        private fun Settings.chatVisibility(room: BufferEntity?): MessageVisibilitySpec =
            MessageVisibilitySpec.from(
                this,
                room?.presenceModeOverride,
                room?.presenceCustomKindsOverride,
                room?.showModeChangesOverride,
            )

        private val pagingSpecs =
            combine(
                settingsRepository.settings,
                _hiddenFoolsRevealed,
                bufferRepository.observeBuffer(bufferId).distinctUntilChanged { previous, next ->
                    previous?.id == next?.id &&
                        previous?.presenceModeOverride == next?.presenceModeOverride &&
                        previous?.presenceCustomKindsOverride == next?.presenceCustomKindsOverride &&
                        previous?.showModeChangesOverride == next?.showModeChangesOverride
                },
            ) { settings, revealHiddenFools, room ->
                val spec = settings.chatVisibility(room)
                (room?.id ?: bufferId) to if (revealHiddenFools) spec.copy(revealHiddenFools = true) else spec
            }.distinctUntilChanged()
        private val filterSpecs = pagingSpecs.map { it.second }.distinctUntilChanged()
        private val filterSpec =
            filterSpecs
                .stateIn(viewModelScope, SharingStarted.Eagerly, MessageVisibilitySpec())

        // Published by [runHistoryGapFills]. Both start conservative — no transport, nothing failed —
        // so a seam composed before the rule has evaluated anything offers its retry rather than a
        // spinner that would never resolve.
        private val historyUnavailable = MutableStateFlow(true)
        private val failedGapIds = MutableStateFlow<Set<Long>>(emptySet())

        /**
         * The room's history seams, joined with what each one is doing: the gaps a load is running for,
         * whether there is any transport to load with, and the gaps whose last attempt failed.
         *
         * A seam's position comes from the gap itself, so this list does not depend on where the
         * viewport is. Which seams land in a rendered slot is decided per row by [rowSeam] against the
         * neighbors Paging actually materialized.
         *
         * It DOES depend on the behavioral filter, and on the same [filterSpecs] the Pager is keyed
         * from: a position is only comparable against rows the same spec admits, so changing the filter
         * re-resolves the seams exactly as it re-creates the paging generation.
         */
        val timelineSeams: StateFlow<TimelineSeamState> =
            combine(
                filterSpecs.flatMapLatest { messageRepository.observeTimelineSeams(bufferId, it) },
                gapFiller.fillsInFlight,
                historyUnavailable,
                failedGapIds,
            ) { seams, filling, unavailable, failed ->
                TimelineSeamState(seams, filling, unavailable, failed)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineSeamState(observed = false))

        /** The viewport's demand for history, reported by the timeline. See [setSeamPrefetch]. */
        private val seamPrefetch = MutableStateFlow(SeamPrefetch())

        private var nextGapTapToken = 0L
        private val gapTapRequest = MutableStateFlow<GapTapRequest?>(null)

        /**
         * What the viewport says about history, debounced by the caller: the seams within loading reach
         * of its older edge, and where the reader is.
         *
         * This is the rule's only demand signal, so an empty set is a statement too (nothing is within
         * reach) and must be reported. Both halves matter: the set says WHICH seams may load,
         * [viewportAnchor] — the identity of the NEWEST row on screen — says whether the reader has
         * moved since the last load, which is what stops a stationary viewport fetching twice.
         * [olderEdgeIndex] is carried for the journal only; see [SeamPrefetch] for why comparing an
         * index there was the runaway.
         */
        fun setSeamPrefetch(
            viewportAnchor: TimelineAnchor?,
            olderEdgeIndex: Int,
            gapIds: Set<Long>,
        ) {
            val next = SeamPrefetch(viewportAnchor, gapIds, olderEdgeIndex)
            if (seamPrefetch.value != next) seamPrefetch.value = next
        }

        /**
         * Tap on a failed seam's divider: the retry, and the only tap the timeline still has.
         *
         * Routed through the same request stream and the same [SeamLoadingRule] as a scroll-driven
         * load, deliberately. Calling the coordinator directly from here would put a second fetch in
         * flight beside the timeline's own, which is the contention the mediator's boundary floor and the
         * loader's flight key exist to keep off the wire.
         */
        fun fillGap(gapId: Long) {
            gapTapRequest.value = GapTapRequest(gapId, ++nextGapTapToken)
        }

        /**
         * Run the timeline's history rule: scrolling toward a seam loads across it, exactly as scrolling
         * to the end of the list appends.
         *
         * ONE sequential collector owns every load this screen starts, and that is load-bearing rather
         * than tidy. `combine` runs its transform and this collector in the same coroutine, so
         * [SeamLoadingRule.next] cannot decide a new load while another is suspended here: each
         * request is settled before the next is offered, no two seams are ever loading at once, and the
         * retry tap cannot race the scroll-driven path into the coordinator's single flight.
         *
         * Started here rather than in [init] because it needs [timelineSeams] and [entryState], and
         * collecting the seam flow is also what keeps the seam observer alive.
         */
        private fun runHistoryGapFills() =
            viewModelScope.launch {
                val rule = SeamLoadingRule()
                val gate =
                    combine(
                        visibleSession,
                        historyAvailability,
                        connState,
                        entryState.combine(entryPreparationReady) { entry, ready -> ready && entry !is EntryPositionState.Pending },
                        conversationHistorySync,
                    ) { session, availability, connection, entry, historySync ->
                        SeamLoadingGate(
                            onScreen = session != null,
                            historyReady = availability is HistoryAvailability.Ready,
                            entrySettled = entry,
                            automaticAllowed = historySync.effective != HistorySyncMode.LAZY,
                            // NOT `!historyReady`: a fresh connection spends a moment negotiating, and painting
                            // "couldn't load" across every seam for that moment is an error the reader never had.
                            historyUnreachable = historyUnreachable(availability, connection),
                        )
                    }.distinctUntilChanged().onEach { historyUnavailable.value = it.historyUnreachable }
                combine(
                    operationalBufferId,
                    gate,
                    timelineSeams,
                    seamPrefetch,
                    gapTapRequest,
                ) { roomId, currentGate, seams, prefetch, tap ->
                    val decision = rule.next(roomId, currentGate, seams.seams, prefetch, tap)
                    // One line per DECISION, not per frame: the combine's inputs are all distinct-until-
                    // changed, so this is a handful of records per room open. It is the only place the gate's
                    // four inputs, the seam list and the viewport's demand are all in scope at once, which
                    // is what makes "demand never reported", "gate never armed" and "rule refused" separable
                    // in a journal instead of producing the identical silence.
                    journalSeamDecision(roomId, currentGate, seams, prefetch, tap, decision)
                    (decision as? SeamDecision.Start)?.request
                }.filterNotNull().collect { request ->
                    // Publish before as well as after: a retry tap clears its gap's failure, and the divider
                    // must show the load it started rather than the error it is already retrying.
                    failedGapIds.value = rule.failedGapIds
                    val progress = gapFiller.fillGap(request.roomId, request.gapId, automatic = !request.fromTap)
                    rule.settle(request, progress)
                    failedGapIds.value = rule.failedGapIds
                    // Pairs with the coordinator's own gap_fill_started/gap_fill_ended: those say what the
                    // fetch did, this says what the timeline's rule made of it, so a fill that ran and
                    // achieved nothing is distinguishable from one that was never asked for.
                    diagnostics.record("chat_history", "seam_fill_settled") {
                        mapOf(
                            "room_id" to request.roomId,
                            "gap_id" to request.gapId,
                            "from_tap" to request.fromTap,
                            "progress" to progress.name,
                            "failed_count" to rule.failedGapIds.size,
                        )
                    }
                }
            }

        /**
         * Journal one [SeamDecision] with every input that could have produced it.
         *
         * Fields are ids, counts, booleans and the decision's own fixed classification string — nothing
         * user-derived, per [DiagnosticLogger]'s contract. `decision` rather than `reason` deliberately:
         * the journal redacts any field literally named `reason`.
         */
        private fun journalSeamDecision(
            roomId: Long,
            gate: SeamLoadingGate,
            seams: TimelineSeamState,
            prefetch: SeamPrefetch,
            tap: GapTapRequest?,
            decision: SeamDecision,
        ) = diagnostics.record("chat_history", "seam_rule_evaluated") {
            mapOf(
                "room_id" to roomId,
                "decision" to decision.journalName,
                "automatic_allowed" to gate.automaticAllowed,
                "gap_id" to (decision as? SeamDecision.Start)?.request?.gapId,
                "on_screen" to gate.onScreen,
                "history_ready" to gate.historyReady,
                "entry_settled" to gate.entrySettled,
                "history_unreachable" to gate.historyUnreachable,
                "seam_count" to seams.seams.size,
                "recoverable_count" to seams.seams.count { it.recoverable },
                "demand_count" to prefetch.gapIds.size,
                // The rule compares `viewport_event_id`, never the index: the older edge is evidence
                // that a re-measure is not a scroll, and the two must stay separable in the journal.
                "older_edge_index" to prefetch.olderEdgeIndex,
                "viewport_event_id" to prefetch.viewportAnchor?.eventId,
                "failed_count" to seams.failed.size,
                "has_tap" to (tap != null),
            )
        }

        private val viewportRefreshAnchor = MutableStateFlow<ViewportRefreshAnchor?>(null)

        fun reportViewportRefreshAnchor(anchor: ViewportRefreshAnchor?) {
            viewportRefreshAnchor.value = anchor
        }

        /** Every visibility change cancels the old generation and creates a positionally exact Pager. */
        val messageGeneration: StateFlow<ChatPagingGeneration?> =
            repositoryMessagePages(
                source = { spec ->
                    flow {
                        viewportRefreshAnchor.value = null
                        // Resolve the entry key before creating this spec's one unbounded Pager.
                        emitAll(messageRepository.messages(bufferId, spec, entryPagingKey(spec), viewportRefreshAnchor))
                    }
                },
                specs = filterSpecs,
            ).stateIn(viewModelScope, SharingStarted.Eagerly, null)

        /** A visit leases data; the root UI host, not this flow, owns its native presentation. */
        internal fun retainedMessageGenerations(cache: ChatPageCache): Flow<ChatPagingGeneration> =
            flow {
                var continueLocalRefresh = false
                var previousLease: ChatPageCache.Lease? = null
                try {
                    emitAll(
                        pagingSpecs.transformLatest { (roomId, spec) ->
                            var staleAnchors = false
                            while (true) {
                                coroutineScope {
                                    val intent = _entryPositionIntent.value
                                    val resumingVisit = _entryState.value is EntryPositionState.Settled || _entryFallbackLatched.value
                                    val restoreVisitTarget = resumingVisit && !retainedLinkOwnsPosition
                                    val ownViewport = if (resumingVisit) storedVisitViewport() else scrollPositionStore.get(roomId)
                                    val handoff =
                                        previousLease?.takeIf {
                                            resumingVisit && _initialTarget.value == null && activeJumpRequest == null &&
                                                spec.revealHiddenFools == _expandAllFools.value &&
                                                it.entry.handoffPending &&
                                                it.entry.key.spec
                                                    .samePolicyExceptHiddenReveal(spec)
                                        }
                                    if (handoff == null) {
                                        previousLease?.release()
                                        previousLease = null
                                    }
                                    if (resumingVisit) _initialTarget.value = null
                                    val retained = if (routeHasDeepJump || handoff != null) null else cache.acquireRetained(bufferId, spec)
                                    val entry =
                                        retained ?: run {
                                            entryAnchorsLock.withLock {
                                                if (staleAnchors || resolvedEntryAnchors?.second?.room?.id != roomId) resolvedEntryAnchors = null
                                            }
                                            val target =
                                                when {
                                                    restoreVisitTarget -> restoredVisitPosition(spec)
                                                    resumingVisit -> null
                                                    routeHasDeepJump -> null
                                                    else -> entryAnchors(spec).target
                                                }
                                            val key = if (resumingVisit) target?.index?.let(::entryAnchorPagingKey) else entryPagingKey(spec)
                                            val currentTarget = target.takeIf { intent == _entryPositionIntent.value && !retainedLinkOwnsPosition }
                                            if (currentTarget != null) {
                                                viewportRefreshAnchor.value =
                                                    currentTarget.expectedEventId?.let(ViewportRefreshAnchor::Parked)
                                                        ?: ViewportRefreshAnchor.Newest.takeIf { currentTarget.index == 0 }
                                            }
                                            cache
                                                .acquire(
                                                    bufferId,
                                                    spec,
                                                    key,
                                                    currentTarget?.index ?: 0,
                                                    currentTarget?.expectedEventId,
                                                    viewportRefreshAnchor.value,
                                                    allowRetention = !routeHasDeepJump,
                                                    continueLocalRefresh = continueLocalRefresh,
                                                    continuePresentationFrom = handoff,
                                                ).also { acquired ->
                                                    if (restoreVisitTarget && intent == _entryPositionIntent.value &&
                                                        (
                                                            !acquired.continuesPresentation ||
                                                                (ownViewport != null && target?.fromSavedPosition == true && target.expectedEventId != ownViewport.rowId)
                                                        )
                                                    ) {
                                                        _initialTarget.value = target
                                                    }
                                                }
                                        }
                                    previousLease = entry
                                    if (retained != null) viewportRefreshAnchor.value = retained.entry.viewport.value
                                    val viewportJob = launch { viewportRefreshAnchor.collect(entry::updateViewport) }
                                    val targetJob =
                                        launch {
                                            initialTarget.filterNotNull().collect { target ->
                                                if (retainedLinkOwnsPosition || _initialTarget.value != target) return@collect
                                                val anchor =
                                                    target.expectedEventId?.let(ViewportRefreshAnchor::Parked)
                                                        ?: ViewportRefreshAnchor.Newest.takeIf { target.index == 0 }
                                                entry.prepareTarget(target.index, target.expectedEventId, entryAnchorPagingKey(target.index), anchor)
                                                viewportRefreshAnchor.value = anchor
                                            }
                                        }
                                    val metadataJob =
                                        if (retained != null) {
                                            launch { entryPreparationReady.collect(entry::allowRemoteLoads) }
                                        } else {
                                            null
                                        }
                                    val restoreJob =
                                        if (retained != null && restoreVisitTarget) {
                                            launch {
                                                val target = restoredVisitPosition(spec)
                                                if (intent == _entryPositionIntent.value) _initialTarget.value = target
                                            }
                                        } else {
                                            null
                                        }
                                    try {
                                        // This emission deliberately precedes the fresh target/unread wait.
                                        emit(
                                            ChatPagingGeneration(
                                                spec,
                                                entry.pages,
                                                lease = entry,
                                                fallback =
                                                    if (entry.retained && !routeHasDeepJump) {
                                                        RetainedEntryFallback(intent, ownViewport, useSharedViewport = !resumingVisit)
                                                    } else {
                                                        null
                                                    },
                                            ),
                                        )
                                        entry.awaitRetirement()
                                    } finally {
                                        continueLocalRefresh = entry.canContinueLocalRefresh
                                        restoreJob?.cancel()
                                        metadataJob?.cancel()
                                        targetJob.cancel()
                                        viewportJob.cancel()
                                        val temporaryToggle =
                                            _entryState.value is EntryPositionState.Settled && _initialTarget.value == null &&
                                                activeJumpRequest == null &&
                                                _hiddenFoolsRevealed.value == _expandAllFools.value &&
                                                _hiddenFoolsRevealed.value != spec.revealHiddenFools
                                        if (temporaryToggle) entry.preparePresentationHandoff() else entry.release()
                                    }
                                }
                                staleAnchors = true
                            }
                        },
                    )
                } finally {
                    previousLease?.release()
                }
            }

        /**
         * Pager initial key for the one-shot normal entry, taken from the SAME at-rest resolution the
         * entry decision publishes ([entryAnchors]). Null unless a pending entry sits beyond the
         * selected visibility's newest load, so first-open backfill and mentions stay newest-first.
         * A deep jump is excluded outright: its destination is the jump target, not the entry anchor, and
         * it reaches that row by requesting the placeholder inside this SAME generation rather than by
         * rebuilding the Pager around it.
         *
         * BOTH entry anchors are considered, and the key names the one [preferredEntryTarget] will
         * actually land on — resolved through [preferredEntryIndex], the same rule, on the same inputs
         * — because a saved viewport parked beyond the selected newest load needs the same initial
         * materialization as a deep unread anchor, rather than scrolling to an unloaded placeholder.
         *
         * The entry pipeline still positions precisely; state that converges after this snapshot at
         * worst yields an unkeyed-style placeholder scroll, never a wrong position.
         */
        private suspend fun entryPagingKey(spec: MessageVisibilitySpec): Int? {
            if (routeHasDeepJump) return null
            if (_entryState.value !is EntryPositionState.Pending) return null
            return try {
                val anchors = entryAnchors(spec)
                // ponytail: pin the already-selected row until the first viewport can report its own anchor.
                viewportRefreshAnchor.value = anchors.target.expectedEventId?.let(ViewportRefreshAnchor::Parked)
                anchors.pagingKey
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                // The key is an optimization; the timeline must present regardless.
                null
            }
        }

        /**
         * Everything the one-shot normal entry decides, resolved from at-rest state alone.
         *
         * [hasDurableContent] is what separates "enter now" from "there is genuinely nothing to show":
         * a stored read/mute anchor, a saved viewport, or a single retained row is already enough to
         * place a viewport without asking the network for anything.
         */
        private data class EntryAnchors(
            val room: BufferEntity?,
            val readMarker: TimelineAnchor?,
            val firstUnread: TimelineAnchor?,
            val target: ChatPositionTarget,
            val pagingKey: Int?,
            val hasDurableContent: Boolean,
        )

        private val entryAnchorsLock = Mutex()
        private var resolvedEntryAnchors: Pair<MessageVisibilitySpec, EntryAnchors>? = null

        /**
         * The single at-rest entry resolution, computed on first demand and then shared.
         *
         * The Pager key and the entry decision used to run these 6-8 indexed queries independently, and
         * agreed only because both applied the same rule to the same inputs. Resolving once makes that
         * identity structural and halves what an open costs.
         *
         * Cached against its spec rather than outright: a behavioral filter change rebuilds the Pager
         * around a different set of rows, and an index counted under the previous spec would name a
         * different row in it.
         */
        private suspend fun entryAnchors(spec: MessageVisibilitySpec): EntryAnchors {
            AutoFollowTrace.record("entry_anchors_wait_start", bufferId) {
                "presence=${spec.presenceMode} revealHidden=${spec.revealHiddenFools}"
            }
            return entryAnchorsLock.withLock {
                val cached = resolvedEntryAnchors?.takeIf { it.first == spec }?.second
                AutoFollowTrace.record("entry_anchors_wait_end", bufferId) { "cached=${cached != null}" }
                cached ?: resolveEntryAnchors(spec, discardUnresolvedSaved = false)
                    .also { resolvedEntryAnchors = spec to it }
            }
        }

        /**
         * Resolve the entry anchors against the store exactly as it stands.
         *
         * A normal open chooses between two anchors — the oldest unread row and the viewport this room
         * was last left at — with the bare read marker as the fallback for a room that offers neither.
         * A deep link owns its own target and never reaches here.
         *
         * Leaving at the live bottom retires the second anchor rather than the first: it is a statement
         * about where the reader stopped, and nothing about what arrived afterwards. So a park decides
         * only the caught-up case, and the unread divider keeps entry whenever this visit has one.
         *
         * The read marker used to divert entry on its own, which made the saved viewport unreachable:
         * every room anyone has opened HAS a read anchor, so the restore branch ran only for rooms that
         * had never been read. That is the "leaving and re-entering does not restore my position"
         * defect; [preferredEntryTarget] states the rule that replaces it, and the furthest-displayed
         * watermark is the input that keeps that rule from resetting a reader who is working FORWARD
         * through an unread backlog they have not yet finished.
         *
         * All three indices are comparable because they are the same count: `countNewerThan` and
         * `countTimelineNewer` are both `countTimelineNewerQuery` over this room and spec — pinned by
         * MessageRepositoryPagingTest so neither can grow a predicate the other lacks.
         *
         * [discardUnresolvedSaved] forgets a saved viewport whose anchor no longer resolves, which is
         * right once history has caught up (the row is gone and nothing will bring it back) and wrong
         * for the immediate entry, which can run before catch-up has finished writing: there, "cannot
         * resolve" usually means "not stored yet".
         */
        private suspend fun resolveEntryAnchors(
            spec: MessageVisibilitySpec,
            discardUnresolvedSaved: Boolean,
        ): EntryAnchors =
            withContext(Dispatchers.IO) {
                // Keep this sequential fresh-read chain off Main between Room suspensions.
                // The caller still owns entry cache, snapshot and target publication.
                AutoFollowTrace.record("entry_anchors_resolve_start", bufferId) {
                    "presence=${spec.presenceMode} revealHidden=${spec.revealHiddenFools} discardUnresolvedSaved=$discardUnresolvedSaved"
                }
                val room = bufferRepository.buffer(bufferId)
                // Do not wait for Main's operationalBufferId collector to publish this same room.
                val roomId = room?.id ?: bufferId
                val marker = room?.let { visibilityReader.effectiveLocalReadAnchor(it) }
                // The timeline is unbounded, so this resolves against every retained row. That is the same
                // answer a bounded call would give: a window bound could only ever hide rows the client
                // already holds, and a gap's far side is by definition rows it does not.
                //
                // A never-read room has no marker to resolve from, but the chat-list cue still counts every
                // visible row it holds as unread (its SQL COALESCEs the missing anchor to time zero), so the
                // badge promises a divider. Resolving from an epoch anchor keeps that promise: first open of
                // a room someone else has already written to lands at the divider instead of silently
                // parking at the bottom the cue said had N new messages above it. SERVER buffers are outside
                // that promise — the chat list never shows them — so their first open keeps the bottom.
                val epochAnchor =
                    TimelineAnchor(0, 0, Long.MIN_VALUE)
                        .takeIf { room?.type != BufferType.SERVER }
                val firstUnread =
                    (marker ?: epochAnchor)?.let {
                        visibilityReader.firstVisibleUnreadAnchor(bufferId, it, spec)
                    }
                // A park cleared the saved viewport, so a follower has exactly one possible anchor: the
                // unread divider, which they land on when unread arrived while they were away.
                val parked = parkedAtBottom(roomId)
                val saved = if (parked) null else restoredScrollPosition(roomId, spec, discardUnresolvedSaved)
                val furthestDisplayedIndex =
                    if (saved != null && firstUnread != null) furthestDisplayedEntryIndex(roomId, spec) else null
                val unreadTarget =
                    firstUnread?.let {
                        readMarkerEntryTarget(it, spec, requireExactIdentity = true)
                    }
                val target =
                    if (parked) {
                        // A reader who left at the live bottom was following the conversation, so they return to
                        // it — but only when there is nothing unread to return to instead. Messages that arrived
                        // while they were away are exactly what the divider exists to announce, and entering at
                        // the newest row buries it somewhere above the viewport, where finding out what was
                        // missed means scrolling BACKWARDS past the very messages the divider was drawn for.
                        //
                        // Only the unread anchor may divert a follower, never the bare read marker: every room
                        // anyone has read HAS a marker, so consulting it here would park them behind a divider
                        // on a room that has nothing new at all.
                        unreadTarget ?: ChatPositionTarget(index = 0)
                    } else {
                        preferredEntryTarget(saved, unreadTarget, furthestDisplayedIndex)
                            ?: marker?.let { readMarkerEntryTarget(it, spec, requireExactIdentity = false) }
                            ?: ChatPositionTarget(index = 0)
                    }
                EntryAnchors(
                    room = room,
                    readMarker = marker,
                    firstUnread = firstUnread,
                    target = target,
                    // The key must name the anchor entry LANDS on, which is why it runs the same rule over
                    // the same indices rather than picking the deeper of the two.
                    pagingKey =
                        preferredEntryIndex(
                            savedIndex = saved?.index,
                            firstUnreadIndex = unreadTarget?.index,
                            furthestDisplayedIndex = furthestDisplayedIndex,
                        )?.let { entryAnchorPagingKey(it) },
                    // Ordered cheapest-first: the extra row lookup only runs for a room with no stored
                    // anchor and no saved viewport at all.
                    hasDurableContent =
                        marker != null ||
                            saved != null ||
                            visibilityReader.latestRawAnchor(bufferId) != null,
                ).also {
                    AutoFollowTrace.record("entry_anchors_resolve_end", bufferId) {
                        "canonical=${room?.id} index=${it.target.index} key=${it.pagingKey} " +
                            "unread=${it.firstUnread != null} durable=${it.hasDurableContent}"
                    }
                }
            }

        /**
         * True when the reader left this room at the live bottom, using the same room-with-buffer
         * fallback keying as the rest of the viewport memory.
         */
        private fun parkedAtBottom(roomId: Long): Boolean =
            scrollPositionStore.isParkedAtBottom(roomId) ||
                (bufferId != roomId && scrollPositionStore.isParkedAtBottom(bufferId))

        /**
         * Timeline index of the deepest row this process has displayed in the room, or null if none.
         *
         * Counted with the same `countTimelineNewerQuery` the two entry anchors use, so all three live
         * in one coordinate system. The identity-resolving overload is deliberate: a coalesced
         * watermark row follows its winner rather than counting against a retired event id.
         */
        private suspend fun furthestDisplayedEntryIndex(
            roomId: Long,
            spec: MessageVisibilitySpec,
        ): Int? {
            val seen =
                scrollPositionStore.furthestDisplayed(roomId)
                    ?: bufferId.takeIf { it != roomId }?.let(scrollPositionStore::furthestDisplayed)
                    ?: return null
            return visibilityReader.countTimelineNewer(bufferId, seen.serverTime, seen.eventId, spec)
        }

        /** Newest stored wire row, including ignored tails; effective bottom may acknowledge it. */
        val rawNewestAnchor: StateFlow<TimelineAnchor?> =
            visibilityReader
                .observeLatestRawAnchor(bufferId)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        /** Full settings for the timeline (friends/fools/foolsMode/nick styling); collected in the screen. */
        val settings: StateFlow<Settings> =
            settingsRepository.settings
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

        fun setExpandAllFools(expanded: Boolean) {
            _expandAllFools.value = expanded
            _hiddenFoolsRevealed.value = expanded
        }

        private val uiEventQueue = ChatUiEventQueue()
        val uiEvents: StateFlow<List<QueuedChatUiEvent>> = uiEventQueue.pending

        fun acknowledgeUiEvent(id: Long) = uiEventQueue.acknowledge(id)

        private val replySenderNotInChannel = MutableStateFlow(false)
        private val replyPreviewCache =
            object : LinkedHashMap<ReplyTarget, StateFlow<ReplyPreviewState>>() {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ReplyTarget, StateFlow<ReplyPreviewState>>): Boolean = size > MAX_REPLY_PREVIEW_CACHE
            }
        private val draftStateLock = Any()
        private val foregroundOwner = Any()
        private val undeliveredDraftCommands = ConcurrentLinkedQueue<DraftCommand>()
        private val draftCommands = Channel<DraftCommand>(Channel.UNLIMITED) { undeliveredDraftCommands.add(it) }
        private var draftRestoreSession: Long? = null
        private var latestQueuedDraftRevision = 0L
        private val draftHydrated = CompletableDeferred<Unit>()
        private val _composerDraft = MutableStateFlow(ComposerDraftState())
        val composerDraft: StateFlow<ComposerDraftState> = _composerDraft.asStateFlow()
        private val _composerUpload = MutableStateFlow<ComposerUploadCompletion?>(null)
        internal val composerUpload: StateFlow<ComposerUploadCompletion?> = _composerUpload.asStateFlow()
        private var nextComposerUploadId = 0L
        private var currentDraftText = ""
        private var currentReplyTo: MessageEntity? = null
        private var currentReplyToEventId: Long? = null
        private var nextDraftRevision = 0L
        private var draftTextEdited = false
        private var draftReplyEdited = false
        private var nextAiRequestId = 0L
        private var activeAiDraft: AiComposerDraftSnapshot? = null
        private val _undoableAiDraft = MutableStateFlow<AiComposerDraftSnapshot?>(null)
        internal val undoableAiDraft = _undoableAiDraft.asStateFlow()
        private var draftWriter: Job? = null

        // A duplicate click can arrive before the UI has observed the accepted draft clear. Keep the
        // reservation with the draft state so every entry point gets the same exactly-once behavior.
        private val inFlightDraftSubmissions = mutableMapOf<DraftSubmissionKey, ComposerDraftStore.DraftWrite>()
        private val _members = MutableStateFlow<List<MemberEntity>>(emptyList())
        private val _memberNicks = MutableStateFlow<List<String>>(emptyList())
        val memberNicks: StateFlow<List<String>> = _memberNicks.asStateFlow()
        private val _memberCount = MutableStateFlow<Int?>(null)
        private var membersJob: Job? = null

        private val buffer: StateFlow<BufferEntity?> =
            bufferRepository
                .observeBuffer(bufferId)
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

        internal val services =
            buffer
                .flatMapLatest { room ->
                    if (room == null) flowOf(null) else connectionManager.serviceMenu(room, networkDao)
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

        val joinedChannels: StateFlow<List<JoinedChannelRow>> =
            buffer
                .flatMapLatest { room ->
                    room?.let { bufferRepository.observeJoinedChannels(it.networkId) } ?: flowOf(emptyList())
                }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        /** The database remains authoritative: a completed write is reflected only after Room emits. */
        val conversationLayout: StateFlow<ConversationLayoutState> =
            combine(
                buffer,
                settingsRepository.settings,
            ) { room, settings ->
                ConversationLayoutState(
                    global = settings.layoutDensity,
                    override = room?.layoutDensityOverride,
                    bufferDefault = LayoutDensity.TWO_LINE.takeIf { room?.type == BufferType.SERVER },
                    compactNickBracketsOverride = room?.compactNickBracketsOverride,
                    messageBackgroundOpacityOverride = room?.messageBackgroundOpacityOverride,
                    messageBackgroundBlurOverride = room?.messageBackgroundBlurOverride,
                    twoLineMessageBordersOverride = room?.twoLineMessageBordersOverride,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationLayoutState())

        /** Presence-event presentation for this conversation; null override inherits the global mode. */
        val conversationPresence: StateFlow<ConversationPresenceState> =
            combine(
                buffer,
                settingsRepository.settings,
            ) { room, settings ->
                ConversationPresenceState(
                    global = settings.presenceMode,
                    override = room?.presenceModeOverride,
                    globalCustomKinds = settings.customPresenceKinds,
                    overrideCustomKinds = room?.presenceCustomKindsOverride,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationPresenceState())

        val conversationHistorySync: StateFlow<ConversationHistorySyncState> =
            combine(
                buffer,
                settingsRepository.settings,
            ) { room, settings ->
                ConversationHistorySyncState(
                    global = settings.historySyncMode,
                    override = room?.historySyncModeOverride,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationHistorySyncState())

        private val _unpagedSends = MutableStateFlow<List<MessageEntity>>(emptyList())
        internal val unpagedSends = _unpagedSends.asStateFlow()

        internal fun retirePagedSends(rows: List<MessageEntity>) {
            _unpagedSends.update { pending -> pending.filterNot { send -> rows.any { it.id == send.id } } }
        }

        internal fun observeOutgoing(row: MessageEntity): Flow<MessageEntity?> = messageRepository.observeReplyTarget(row.bufferId, row.id, null)

        /** Paging may still be veiled during sync. Keep only the temporary handoff rows live. */
        private fun trackUnpagedSend(row: MessageEntity) {
            viewModelScope.launch {
                combine(
                    _unpagedSends.map { rows -> rows.any { it.id == row.id } }.distinctUntilChanged(),
                    observeOutgoing(row),
                ) { present, current -> current.takeIf { present } }
                    .first { current ->
                        if (current == null) {
                            _unpagedSends.update { rows -> rows.filterNot { it.id == row.id } }
                            true
                        } else {
                            _unpagedSends.update { rows -> rows.map { if (it.id == row.id) current else it } }
                            current.pendingLabel == null
                        }
                    }
            }
        }

        private suspend fun refreshUnpagedSends(eventIds: List<Long>) {
            val pending = _unpagedSends.value
            if (pending.isEmpty()) return
            val updated =
                eventIds.mapNotNull { id ->
                    if (pending.none { it.id == id }) return@mapNotNull null
                    messageRepository.byId(id)
                }
            if (updated.isNotEmpty()) {
                _unpagedSends.update { rows -> rows.map { row -> updated.firstOrNull { it.id == row.id } ?: row } }
            }
        }

        private val _externalTranslations = MutableStateFlow<Map<Long, InlineTranslation>>(emptyMap())
        val externalTranslations: StateFlow<Map<Long, InlineTranslation>> = _externalTranslations.asStateFlow()
        private val _externalTranslationInFlight = MutableStateFlow(false)
        val externalTranslationInFlight: StateFlow<Boolean> = _externalTranslationInFlight.asStateFlow()
        private var externalTranslationSession = 0L
        private var nextExternalTranslationRequest = 0L

        /** A null request retains only IDs while a departed visit's native Activity is outstanding. */
        private class ExternalTranslationOwner(
            val requestId: Long,
            val sessionId: Long,
            var request: ExternalTranslationRequest?,
        )

        private class ExternalTranslationObservation(
            val requestId: Long,
            val job: Job,
        )

        private var externalTranslationOwner: ExternalTranslationOwner? = null
        private var externalTranslationValidation: Job? = null
        private val externalTranslationObservers = mutableMapOf<Long, ExternalTranslationObservation>()

        /** The route id may be a durable redirect; all live screen behavior uses the winner id. */
        private val operationalBufferId: StateFlow<Long> =
            buffer
                .map { it?.id ?: bufferId }
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.Eagerly, bufferId)

        internal val callInvitesEnabled = callPrefs.enabled

        internal val callProviderBases: StateFlow<Map<CallProvider, String>?> =
            callPrefs.providerBases.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        internal val callNetworkName =
            buffer
                .map { it?.networkId }
                .distinctUntilChanged()
                .flatMapLatest { id -> id?.let { networkDao.observeById(it).map { network -> network?.name } } ?: flowOf(null) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        internal suspend fun sendCallInvite(
            url: String,
            note: String,
            nicks: List<String>,
        ): CallInviteResult {
            if (!callPrefs.enabled.first()) return CallInviteResult(failed = nicks)
            val link =
                recognizeCallLink(url.trim(), callProviderBases.value.orEmpty(), explicit = true)
                    ?: return CallInviteResult(failed = nicks)
            val room = buffer.value ?: return CallInviteResult(failed = nicks)
            val ready = connectionManager.connectionStates.value[room.networkId] as? IrcClientState.Ready
            if (ready == null || room.id != operationalBufferId.value ||
                (room.type != BufferType.CHANNEL && room.type != BufferType.QUERY) ||
                (room.type == BufferType.CHANNEL && (!room.joined || room.pendingCloseAt != null))
            ) {
                return CallInviteResult(failed = nicks)
            }
            val text = callInviteText(link.url, note)
            val rules = identityRules.value
            val ownNick = rules.normalize(ready.nick)
            val recipients: List<String?> = nicks.distinctBy(rules::normalize).ifEmpty { listOf(null) }
            return withContext(ioDispatcher) {
                val failed = mutableListOf<String>()
                val accepted = mutableListOf<Pair<String, Deferred<ImmediateWireAcceptance>>>()
                var uncertain = false
                var tooLong = false
                for (nick in recipients) {
                    if (operationalBufferId.value != room.id) {
                        if (nick != null) failed += nick
                        continue
                    }
                    if (nick != null && (
                            nick.isEmpty() || rules.isChannel(nick) || rules.normalize(nick) == ownNick ||
                                nick.any { !it.isLetterOrDigit() && it !in "-[]\\`_^{|}" }
                        )
                    ) {
                        failed += nick
                        continue
                    }
                    try {
                        val destination = if (nick == null) room.id else connectionManager.ensureQueryBuffer(room.networkId, nick)
                        if (operationalBufferId.value != room.id) {
                            if (nick != null) failed += nick
                            continue
                        }
                        val target =
                            if (nick == null) SingleLineDestination(room.type, room.ircTarget) else SingleLineDestination(BufferType.QUERY, nick)
                        when (val result = connectionManager.sendMessage(destination, text, singleLineDestination = target)) {
                            is SendAcceptance.Accepted -> {
                                accepted += (nick ?: room.displayName) to result.wireOutcome
                            }

                            is SendAcceptance.Rejected -> {
                                if (nick != null) failed += nick
                                tooLong = tooLong || result.reason == SendRejectionReason.INVALID_CONTENT
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        uncertain = true
                    }
                }
                CallInviteResult(
                    accepted.size,
                    failed,
                    tooLong,
                    uncertain,
                    accepted.mapNotNull { (target, outcome) ->
                        target.takeIf { outcome.await() != ImmediateWireAcceptance.ACCEPTED }
                    },
                )
            }
        }

        private val _forwardState = MutableStateFlow<MessageForwardState?>(null)
        internal val forwardState: StateFlow<MessageForwardState?> = _forwardState.asStateFlow()
        internal val forwardTargets: StateFlow<List<ChatListRow>> =
            forwardState
                .map { it != null }
                .distinctUntilChanged()
                .flatMapLatest { open ->
                    if (!open) {
                        flowOf(emptyList())
                    } else {
                        combine(
                            bufferRepository.observeChatList(),
                            connectionManager.connectionStates,
                            operationalBufferId,
                        ) { rows, connections, sourceRoomId ->
                            filterShareTargets(rows, "").filter { row ->
                                row.bufferId != sourceRoomId &&
                                    (row.type == BufferType.CHANNEL || row.type == BufferType.QUERY) &&
                                    connections[row.networkId] is IrcClientState.Ready
                            }
                        }
                    }
                }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        internal fun openForward(message: MessageEntity) {
            if (_forwardState.value != null) return
            if (canForwardMessage(message, buffer.value?.type)) {
                _forwardState.compareAndSet(null, MessageForwardState(source = message))
            }
        }

        private fun editableForwardState(): MessageForwardState? =
            _forwardState.value?.takeUnless {
                it.sending ||
                    it.error == MessageForwardError.SOURCE_UNAVAILABLE || it.error == MessageForwardError.SEND_FAILED
            }

        internal fun selectForwardDestination(row: ChatListRow) {
            val current = editableForwardState() ?: return
            _forwardState.compareAndSet(current, current.copy(destination = row, error = null))
        }

        internal fun changeForwardDestination() {
            val current = editableForwardState() ?: return
            _forwardState.compareAndSet(current, current.copy(destination = null, error = null))
        }

        internal fun setForwardIncludeSender(include: Boolean) {
            val current = editableForwardState() ?: return
            if (current.includeSender == include) return
            _forwardState.compareAndSet(current, current.copy(includeSender = include))
        }

        internal fun dismissForward() {
            val current = _forwardState.value ?: return
            if (!current.sending) _forwardState.compareAndSet(current, null)
        }

        /** Completion belongs to this exact admitted preview, never to a later reopened request. */
        private fun finishForward(
            request: MessageForwardState,
            result: MessageForwardState?,
        ) {
            if (_forwardState.value === request) _forwardState.compareAndSet(request, result)
        }

        internal fun confirmForward() {
            val preview = editableForwardState() ?: return
            val destination = preview.destination ?: return
            val request = preview.copy(sending = true, error = null)
            if (!_forwardState.compareAndSet(preview, request)) return
            val text = forwardMessageText(request.source, request.includeSender)
            viewModelScope.launch {
                try {
                    val source = messageRepository.byId(request.source.id)
                    val sourceRoomId = source?.let { messageRepository.canonicalRoomId(it.bufferId) }
                    val previewRoomId = messageRepository.canonicalRoomId(request.source.bufferId)
                    val currentRoomId = bufferRepository.canonicalBufferId(operationalBufferId.value)
                    val sourceRoom = sourceRoomId?.let { bufferRepository.observeBuffer(it).first() }
                    if (source == null || sourceRoomId != previewRoomId || sourceRoomId != currentRoomId ||
                        !canForwardMessage(source, sourceRoom?.type) ||
                        source.kind != request.source.kind || source.sender != request.source.sender ||
                        source.text != request.source.text
                    ) {
                        finishForward(request, request.copy(sending = false, error = MessageForwardError.SOURCE_UNAVAILABLE))
                        return@launch
                    }

                    val destinationId = bufferRepository.canonicalBufferId(destination.bufferId)
                    val room = destinationId?.let { bufferRepository.observeBuffer(it).first() }
                    val row =
                        filterShareTargets(bufferRepository.observeChatList().first(), "")
                            .firstOrNull { it.bufferId == destinationId }
                    if (destinationId == null || destinationId != destination.bufferId || room == null || row == null ||
                        room.id != destinationId || room.networkId != destination.networkId ||
                        room.type != destination.type || room.displayName != destination.displayName ||
                        row.networkId != destination.networkId || row.type != destination.type ||
                        row.displayName != destination.displayName || row.networkName != destination.networkName
                    ) {
                        finishForward(
                            request,
                            request.copy(destination = null, sending = false, error = MessageForwardError.TARGET_UNAVAILABLE),
                        )
                        return@launch
                    }
                    if ((room.type != BufferType.CHANNEL && room.type != BufferType.QUERY) ||
                        room.archived || room.dismissed || room.redirectToRoomId != null ||
                        room.pendingCloseAt != null || room.id == sourceRoomId ||
                        (room.type == BufferType.CHANNEL && !room.joined)
                    ) {
                        finishForward(request, request.copy(sending = false, error = MessageForwardError.TARGET_UNAVAILABLE))
                        return@launch
                    }
                    // Target reads can suspend while the screen's operational room changes.
                    if (bufferRepository.canonicalBufferId(operationalBufferId.value) != sourceRoomId) {
                        finishForward(request, request.copy(sending = false, error = MessageForwardError.SOURCE_UNAVAILABLE))
                        return@launch
                    }
                    if (_forwardState.value !== request) return@launch
                    if (connectionManager.connectionStates.value[room.networkId] !is IrcClientState.Ready) {
                        finishForward(request, request.copy(sending = false, error = MessageForwardError.TARGET_UNAVAILABLE))
                        return@launch
                    }
                    when (
                        val acceptance =
                            connectionManager.sendMessage(
                                destinationId,
                                text,
                                replyToEventId = null,
                                channelContext = null,
                            )
                    ) {
                        is SendAcceptance.Rejected -> {
                            finishForward(
                                request,
                                request.copy(
                                    sending = false,
                                    error =
                                        if (acceptance.reason == SendRejectionReason.NOT_IN_CHANNEL) {
                                            MessageForwardError.TARGET_UNAVAILABLE
                                        } else {
                                            MessageForwardError.SEND_REJECTED
                                        },
                                ),
                            )
                        }

                        is SendAcceptance.Accepted -> {
                            finishForward(request, null)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A send may already have persisted rows: this request must never resend.
                    finishForward(request, request.copy(sending = false, error = MessageForwardError.SEND_FAILED))
                }
            }
        }

        init {
            viewModelScope.launch {
                operationalBufferId.drop(1).collect {
                    invalidateAiDraftTransform()
                    clearExternalTranslationSessionNow()
                    viewportRefreshAnchor.value = null
                }
            }
        }

        suspend fun beginExternalTranslation(message: MessageEntity): ExternalTranslationRequest? =
            withContext(Dispatchers.Main.immediate) {
                val session = externalTranslationSession
                if (externalTranslationOwner != null) return@withContext null
                val source = messageRepository.byId(message.id) ?: return@withContext null
                val plainText = externalTranslationText(source) ?: return@withContext null
                if (session != externalTranslationSession || externalTranslationOwner != null ||
                    source.bufferId != operationalBufferId.value || source.text != message.text
                ) {
                    return@withContext null
                }
                ExternalTranslationRequest(
                    requestId = ++nextExternalTranslationRequest,
                    sessionId = session,
                    roomId = source.bufferId,
                    eventId = source.id,
                    originalText = source.text,
                    plainText = plainText,
                ).also { request ->
                    externalTranslationOwner = ExternalTranslationOwner(request.requestId, session, request)
                    _externalTranslationInFlight.value = true
                }
            }

        fun completeExternalTranslation(text: String?) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                val owner = externalTranslationOwner ?: return@launch
                // Activity results are consumed once; duplicates cannot release a validation's gate.
                if (externalTranslationValidation != null) return@launch
                val request = owner.request
                owner.request = null
                if (request == null || text == null || text.isBlank() || !text.isValidAiText(65_536)) {
                    releaseExternalTranslation(owner.requestId)
                    return@launch
                }
                val validation =
                    viewModelScope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) validation@{
                        try {
                            val source = messageRepository.byId(request.eventId) ?: return@validation
                            if (request.sessionId != externalTranslationSession ||
                                externalTranslationOwner?.requestId != request.requestId ||
                                source.bufferId != request.roomId || source.bufferId != operationalBufferId.value ||
                                source.text != request.originalText || externalTranslationText(source) == null
                            ) {
                                return@validation
                            }
                            val translation = InlineTranslation(source.bufferId, source.id, request.originalText, text)
                            externalTranslationObservers.remove(source.id)?.job?.cancel()
                            _externalTranslations.value = _externalTranslations.value + (source.id to translation)
                            observeExternalTranslation(source, translation, request.sessionId, request.requestId)
                        } finally {
                            releaseExternalTranslation(request.requestId)
                        }
                    }
                externalTranslationValidation = validation
                validation.start()
            }
        }

        fun abortExternalTranslationLaunch() {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                val owner = externalTranslationOwner ?: return@launch
                externalTranslationValidation?.cancel()
                releaseExternalTranslation(owner.requestId)
            }
        }

        fun dismissExternalTranslation(eventId: Long) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                externalTranslationObservers.remove(eventId)?.job?.cancel()
                _externalTranslations.value = _externalTranslations.value - eventId
            }
        }

        fun clearExternalTranslationSession() {
            viewModelScope.launch(Dispatchers.Main.immediate) { clearExternalTranslationSessionNow() }
        }

        private fun clearExternalTranslationSessionNow() {
            ++externalTranslationSession
            _externalTranslations.value = emptyMap()
            externalTranslationObservers.values.forEach { it.job.cancel() }
            externalTranslationObservers.clear()
            val owner = externalTranslationOwner
            if (externalTranslationValidation != null) {
                externalTranslationValidation?.cancel()
                owner?.let { releaseExternalTranslation(it.requestId) }
            } else {
                // Keep a native-return barrier, but never retain the departed source text.
                owner?.request = null
            }
        }

        private fun releaseExternalTranslation(requestId: Long) {
            if (externalTranslationOwner?.requestId != requestId) return
            externalTranslationOwner = null
            externalTranslationValidation = null
            _externalTranslationInFlight.value = false
        }

        private fun observeExternalTranslation(
            source: MessageEntity,
            translation: InlineTranslation,
            sessionId: Long,
            requestId: Long,
        ) {
            var eventId = source.id
            var currentTranslation = translation
            lateinit var observer: Job
            observer =
                viewModelScope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
                    messageRepository.observeReplyTarget(source.bufferId, source.id, source.msgid).collect { current ->
                        val ownership = externalTranslationObservers[eventId] ?: return@collect
                        if (sessionId != externalTranslationSession || ownership.job !== observer) return@collect
                        if (current == null || current.bufferId != translation.roomId ||
                            current.text != translation.originalText || current.kind == MessageKind.REDACTED
                        ) {
                            externalTranslationObservers.remove(eventId)
                            _externalTranslations.value = _externalTranslations.value - eventId
                            observer.cancel()
                        } else if (current.id != eventId) {
                            externalTranslationObservers.remove(eventId)
                            _externalTranslations.value = _externalTranslations.value - eventId
                            val canonicalOwner = externalTranslationObservers[current.id]
                            if (canonicalOwner != null && canonicalOwner.requestId > ownership.requestId) {
                                observer.cancel()
                            } else {
                                canonicalOwner?.job?.cancel()
                                eventId = current.id
                                currentTranslation = currentTranslation.copy(eventId = eventId)
                                externalTranslationObservers[eventId] = ownership
                                _externalTranslations.value = _externalTranslations.value + (eventId to currentTranslation)
                            }
                        }
                    }
                }
            externalTranslationObservers[eventId] = ExternalTranslationObservation(requestId, observer)
            observer.start()
        }

        val channelNotifications: StateFlow<ChannelNotificationPresentation> =
            combine(buffer, notificationSettings.state) { room, settings -> room to settings }
                .flatMapLatest { (room, settings) ->
                    if (room?.type != BufferType.CHANNEL) {
                        flowOf(ChannelNotificationPresentation(loading = room == null))
                    } else {
                        flow {
                            while (true) {
                                val presentation =
                                    deriveChannelNotificationPresentation(
                                        settingsState = settings,
                                        networkId = room.networkId,
                                        bufferId = room.id,
                                        muted = room.muted,
                                        nowMillis = clock.nowMillis(),
                                    )
                                emit(presentation)
                                if (presentation.minutesLeft == null) break
                                delay(30_000L)
                            }
                        }
                    }
                }.distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChannelNotificationPresentation())

        private val connState: StateFlow<IrcClientState?> =
            buffer
                .combine(connectionManager.connectionActivity) { buffer, activity ->
                    buffer?.let { activity.states[it.networkId] ?: IrcClientState.Disconnected }
                }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        private val persistedIdentity =
            buffer
                .flatMapLatest { current ->
                    current?.let { room ->
                        networkIdentityDao.observe(room.networkId)
                    } ?: flowOf(null)
                }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        private val composerNetwork =
            buffer
                .map { it?.networkId }
                .distinctUntilChanged()
                .flatMapLatest { networkId ->
                    networkId?.let(networkDao::observeById) ?: flowOf(null)
                }

        /**
         * Live ISUPPORT wins while connected; persisted rules keep offline rendering deterministic and
         * fill keys the server has not advertised yet, matching what EventProcessor stores. Explicit
         * removals restore defaults instead. The screen and paging entry must use the same rules.
         */
        private fun timelineIdentityRules(
            connection: IrcClientState?,
            persisted: NetworkIdentityEntity?,
        ): IrcIdentityRules =
            if (connection is IrcClientState.Ready) {
                IrcIdentityRules.from(
                    connection.isupport["CASEMAPPING"]
                        ?: persisted?.caseMapping.takeUnless { "CASEMAPPING" in connection.removedIsupport },
                    connection.isupport["CHANTYPES"]
                        ?: persisted?.chanTypes.takeUnless { "CHANTYPES" in connection.removedIsupport },
                )
            } else {
                persisted?.identityRules ?: IrcIdentityRules()
            }

        val identityRules: StateFlow<IrcIdentityRules> =
            combine(
                buffer,
                connState,
                persistedIdentity,
            ) { current, connection, persisted ->
                timelineIdentityRules(connection.takeIf { current != null }, persisted)
            }.distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), IrcIdentityRules())

        private val _conversationLinks = MutableStateFlow<ConversationLinksState?>(null)
        val conversationLinks: StateFlow<ConversationLinksState?> = _conversationLinks.asStateFlow()
        private var conversationLinksJob: Job? = null
        private var conversationLinkDemand: Channel<Unit>? = null
        private var conversationLinkRoomId: Long? = null

        private fun BufferEntity.conversationLinkRoom(): Long? {
            if (type != BufferType.CHANNEL && type != BufferType.QUERY) return null
            return id.takeIf { pendingCloseAt == null && redirectToRoomId == null }
        }

        private data class ConversationLinkContext(
            val roomId: Long?,
            val networkId: Long?,
            val spec: MessageVisibilitySpec,
            val rules: IrcIdentityRules,
        )

        private fun conversationLinkContext(): Flow<ConversationLinkContext> =
            buffer
                .map { room -> room?.conversationLinkRoom()?.let { it to room.networkId } }
                .distinctUntilChanged()
                .flatMapLatest { room ->
                    val persisted = room?.second?.let(networkIdentityDao::observe) ?: flowOf(null)
                    combine(pagingSpecs, persisted, connectionManager.connectionActivity) { (pagingRoom, spec), identity, activity ->
                        ConversationLinkContext(
                            room?.first?.takeIf { it == pagingRoom },
                            room?.second,
                            spec,
                            timelineIdentityRules(room?.second?.let(activity.states::get), identity),
                        )
                    }
                }.distinctUntilChanged()

        fun openConversationLinks() {
            if (_conversationLinks.value != null) return
            val roomId = buffer.value?.conversationLinkRoom() ?: return
            val demand = Channel<Unit>(Channel.CONFLATED)
            conversationLinkDemand = demand
            conversationLinkRoomId = roomId
            _conversationLinks.value = ConversationLinksState(loading = true)
            conversationLinksJob =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    var renderedContext: ConversationLinkContext? = null
                    var before: TimelineAnchor? = null
                    var retainedRows = emptyList<RetainedGalleryRow>()
                    var retryOlder = false
                    combine(
                        conversationLinkContext(),
                        visibilityReader.observeRetainedConversationLinkChanges(),
                    ) { current, _ -> current }.collectLatest { next ->
                        if (next.roomId != roomId) {
                            closeConversationLinks()
                            return@collectLatest
                        }
                        demand.receiveAsFlow().map { false }.onStart { emit(true) }.collect page@{ refresh ->
                            val current = _conversationLinks.value ?: return@page
                            if (!refresh && !current.hasMore && !current.failed) return@page
                            val loadOlder = !refresh && (!current.failed || retryOlder)
                            retryOlder = loadOlder
                            if (!refresh) _conversationLinks.value = current.copy(loading = true, failed = false)
                            try {
                                val cursor = before
                                // Refresh to the last demanded anchor, not a count from the live head:
                                // newer rows must not push previously loaded links out of the window.
                                val through = cursor?.takeUnless { loadOlder }
                                val batch =
                                    if (through != null) {
                                        visibilityReader.retainedConversationLinkWindow(roomId, through)
                                    } else {
                                        visibilityReader.retainedConversationLinkRows(roomId, cursor, CONVERSATION_LINK_PAGE_SIZE + 1)
                                    }
                                val rows =
                                    if (through != null || batch.size <= CONVERSATION_LINK_PAGE_SIZE) {
                                        batch
                                    } else {
                                        batch.subList(0, CONVERSATION_LINK_PAGE_SIZE)
                                    }
                                val candidates = if (through != null) rows else rows.filter { it.displayFilename != null || ':' in it.message.conversationLinkBody() }
                                val hasMore =
                                    if (through != null) {
                                        visibilityReader.retainedConversationLinkRows(roomId, through, limit = 1).isNotEmpty()
                                    } else {
                                        batch.size > rows.size
                                    }
                                val occurrences =
                                    if (!loadOlder && renderedContext == next && candidates == retainedRows) {
                                        current.occurrences
                                    } else {
                                        val links = conversationLinkOccurrences(roomId, next, candidates)
                                        when {
                                            !loadOlder -> links
                                            links.isEmpty() -> current.occurrences
                                            else -> current.occurrences + links
                                        }
                                    }
                                if (through == null) {
                                    rows.lastOrNull()?.message?.let { before = TimelineAnchor(it.serverTime, it.id, it.timelineOrder) }
                                }
                                renderedContext = next
                                if (!loadOlder) {
                                    retainedRows = candidates
                                } else if (candidates.isNotEmpty()) {
                                    retainedRows += candidates
                                }
                                _conversationLinks.value = ConversationLinksState(occurrences, hasMore = hasMore)
                            } catch (cancelled: CancellationException) {
                                if (loadOlder) demand.trySend(Unit)
                                throw cancelled
                            } catch (_: Exception) {
                                if (!loadOlder) renderedContext = null
                                _conversationLinks.value = if (loadOlder) current.copy(loading = false, failed = true) else ConversationLinksState(failed = true)
                            }
                        }
                    }
                }
            conversationLinksJob?.start()
        }

        private suspend fun conversationLinkOccurrences(
            roomId: Long,
            context: ConversationLinkContext,
            rows: List<RetainedGalleryRow>,
        ): List<ConversationLinkOccurrence> =
            withContext(Dispatchers.Default) {
                val policy = MessageVisibilityPolicy(context.spec, context.rules, context.networkId)
                buildList {
                    for ((row, filename) in rows) {
                        ensureActive()
                        if (row.bufferId != roomId || !policy.allowsConversationLink(row)) continue
                        if (filename != null) {
                            add(ConversationLinkOccurrence(row.id, 0, null, row.sender, row.serverTime, GalleryKind.FILES, filename))
                            continue
                        }
                        val body = row.conversationLinkBody()
                        val voices = if (body.contains("[voice", ignoreCase = true)) messageUrls(body).audio.filter { it.voice } else emptyList()
                        conversationBodyLinks(body).forEachIndexed { urlIndex, url ->
                            val preview = if (url.isHttpLink()) cachedLinkPreview(url, context.networkId)?.preview else null
                            val kind = galleryKind(url, voices.any { it.url == url }, preview)
                            add(ConversationLinkOccurrence(row.id, urlIndex, url, row.sender, row.serverTime, kind))
                        }
                    }
                }
            }

        fun loadOlderConversationLinks() {
            val current = _conversationLinks.value ?: return
            if (!current.loading && (current.hasMore || current.failed)) conversationLinkDemand?.trySend(Unit)
        }

        fun closeConversationLinks() {
            conversationLinksJob?.cancel()
            conversationLinksJob = null
            conversationLinkDemand?.close()
            conversationLinkDemand = null
            conversationLinkRoomId = null
            _conversationLinks.value = null
        }

        val ebooksHelperRoomId: StateFlow<Long?> =
            combine(buffer, identityRules, ebooksLabsPrefs.enabled) { room, rules, enabled ->
                room?.takeIf {
                    enabled && it.type == BufferType.CHANNEL &&
                        rules.normalize(it.displayName) == rules.normalize("#ebooks")
                }
            }.distinctUntilChanged()
                .flatMapLatest { room ->
                    room?.let { eligibleRoom ->
                        networkDao.observeById(eligibleRoom.networkId).map { network ->
                            eligibleRoom.id.takeIf {
                                network != null && network.id == eligibleRoom.networkId &&
                                    network.host.equals("irc.irchighway.net", ignoreCase = true)
                            }
                        }
                    } ?: flowOf(null)
                }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        /** Network-wide offers are intentionally not matched to channel searches or their senders. */
        val ebooksDccOffers: StateFlow<List<DccTransferEntity>> =
            combine(buffer, ebooksHelperRoomId) { room, eligibleId ->
                room?.takeIf { eligibleId != null && it.id == eligibleId }
            }.flatMapLatest { room ->
                if (room == null) {
                    flowOf(emptyList())
                } else {
                    dccTransferDao.observeForNetwork(room.networkId).map { transfers ->
                        transfers.filter {
                            it.networkId == room.networkId && it.direction == DccDirection.INCOMING &&
                                it.state != DccTransferState.REMOVED
                        }
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        /**
         * Normalized nicks whose @mentions are colored inside message bodies.
         *
         * Deliberately independent of [ensureMembersObserved] and of [RosterLoadState]: mention coloring
         * must land on the same frame as the message text, so it reads the locally cached roster eagerly
         * and never waits for an authoritative NAMES/WHOX round trip. A stale cached nick colors
         * correctly; the autocomplete/moderation roster keeps its authoritative gating below. The
         * nick-only projection plus the Default-dispatched normalize keep the eager read cheap on busy
         * channels.
         */
        val knownNicks: StateFlow<Set<String>> =
            bufferRepository
                .observeMemberNicks(bufferId)
                .distinctUntilChanged()
                .combine(identityRules) { nicks, rules -> nicks.mapTo(mutableSetOf(), rules::normalize) }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

        val channelSenderPrefixes: StateFlow<Map<String, Char>> =
            combine(buffer, settingsRepository.settings, connState) { room, preferences, connection ->
                room?.id?.takeIf { room.type == BufferType.CHANNEL && room.joined && preferences.showChannelPrefixes && connection is IrcClientState.Ready }
            }.distinctUntilChanged()
                .flatMapLatest { roomId ->
                    if (roomId == null) {
                        flowOf(emptyMap())
                    } else {
                        flow {
                            emit(emptyMap())
                            coroutineScope {
                                launch {
                                    connectionManager.rosterStates
                                        .map { it[roomId] }
                                        .distinctUntilChanged()
                                        .collect { rosterState ->
                                            if (rosterState == null || rosterState == RosterLoadState.NOT_LOADED) {
                                                launch { connectionManager.requestMembers(roomId) }
                                            }
                                        }
                                }
                                emitAll(
                                    combine(
                                        bufferRepository.observeMembers(bufferId),
                                        connectionManager.rosterStates,
                                        connState,
                                        identityRules,
                                    ) { members, rosters, connection, rules ->
                                        if (rosters[roomId] != RosterLoadState.LOADED || connection !is IrcClientState.Ready) {
                                            emptyMap()
                                        } else {
                                            val support =
                                                io.github.trevarj.motd.irc.proto
                                                    .Isupport()
                                            connection.isupport["PREFIX"]?.let { support.update(listOf("PREFIX=$it")) }
                                            val order =
                                                io.github.trevarj.motd.ui.channelinfo
                                                    .prefixOrderFrom(support.prefixModes)
                                            buildMap {
                                                for (member in members) {
                                                    order.firstOrNull { it in member.prefixes }?.let { put(rules.normalize(member.nick), it) }
                                                }
                                            }
                                        }
                                    }.flowOn(Dispatchers.Default),
                                )
                            }
                        }
                    }
                }.distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), emptyMap())

        val historyAvailability: StateFlow<HistoryAvailability> =
            combine(buffer, connState) { current, connection ->
                when {
                    current == null -> HistoryAvailability.Unsupported

                    // The bouncer console is a real CHATHISTORY target; every other SERVER room is not.
                    current.type == BufferType.SERVER && !current.isBouncerConsole -> HistoryAvailability.Unsupported

                    connection !is IrcClientState.Ready -> HistoryAvailability.NegotiatingOrOffline

                    // Through the service seam rather than reaching into the live client: the UI has no
                    // business reading a protocol object's CAP/ISUPPORT state, and the accessor is what
                    // lets a test model a negotiated history wire without standing up a transport.
                    else -> connectionManager.historyAvailabilityFor(current.networkId)
                }
            }.distinctUntilChanged().stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                HistoryAvailability.NegotiatingOrOffline,
            )

        private data class OwnIdentityLookup(
            val networkId: Long,
            val nick: String,
            val normalizedNick: String,
        )

        private data class OwnIdentity(
            val nick: String?,
            val account: String?,
        )

        private val ownIdentity =
            combine(
                buffer,
                connState,
                identityRules,
                persistedIdentity,
            ) { current, connection, rules, persisted ->
                val nick = (connection as? IrcClientState.Ready)?.nick ?: persisted?.selfNick
                if (current == null || nick == null) {
                    null
                } else {
                    OwnIdentityLookup(
                        current.networkId,
                        nick,
                        rules.normalize(nick),
                    )
                }
            }.distinctUntilChanged().flatMapLatest { lookup ->
                lookup?.let {
                    userDao
                        .observeByNick(it.networkId, it.normalizedNick)
                        .map { user -> OwnIdentity(it.nick, user?.account) }
                } ?: flowOf(OwnIdentity(null, null))
            }

        private var nextVisibleSession = 0L
        private val visibleSession = MutableStateFlow<Long?>(null)
        private val initialDraftVersion: Long

        init {
            val initialDraftRead = draftStore.captureRead(foregroundOwner)
            initialDraftVersion = initialDraftRead.version
            // Dispatch rather than re-enter trySend before the candidate revision is published.
            draftWriter =
                viewModelScope.launch(Dispatchers.Main, start = CoroutineStart.ATOMIC) {
                    try {
                        runDraftWriter(initialDraftRead)
                    } finally {
                        synchronized(draftStateLock) {
                            invalidateAiDraftLocked()
                            draftCommands.close()
                        }
                        withContext(NonCancellable) {
                            while (true) {
                                val command = undeliveredDraftCommands.poll() ?: draftCommands.tryReceive().getOrNull() ?: break
                                when (command) {
                                    is DraftCommand.Persist -> {
                                        persistQueuedDraft(command)
                                    }

                                    is DraftCommand.ClearSubmission -> {
                                        clearPersistedSubmission(command)
                                    }

                                    is DraftCommand.AppendSharedLinks -> {
                                        draftStore.finishWrite(command.write)
                                        command.result.complete(false)
                                    }

                                    is DraftCommand.PrepareSubmission -> {
                                        draftStore.finishWrite(command.write)
                                        command.result.complete(null)
                                    }

                                    is DraftCommand.Restore -> {
                                        Unit
                                    }
                                }
                            }
                        }
                    }
                }
            viewModelScope.launch {
                combine(buffer, visibleSession) { currentBuffer, session -> currentBuffer?.id to session }
                    .distinctUntilChanged()
                    .collect { (roomId, session) ->
                        if (session != null && session == visibleSession.value && roomId != null &&
                            foregroundBufferTracker.isOwner(foregroundOwner)
                        ) {
                            foregroundBufferTracker.set(foregroundOwner, roomId)
                        }
                    }
            }
        }

        val historySyncStatus: StateFlow<HistorySyncStatus> =
            operationalBufferId
                .flatMapLatest(historyResyncCoordinator::syncStatus)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistorySyncStatus.Idle)

        /**
         * Manual retry behind the failed-sync pill. It reuses the ordinary reconciliation entry point so
         * a tap racing the reconnect pass collapses onto that flight instead of opening a second one;
         * HistoryPageLoader still serializes the wire request and EventProcessor still writes Room.
         * Without a buffer or a live client there is nothing to reconcile, so the tap is a no-op.
         */
        fun retryHistorySync() =
            viewModelScope.launch {
                val currentBuffer = buffer.value ?: return@launch
                val client = connectionManager.clientFor(currentBuffer.networkId) ?: return@launch
                historyResyncCoordinator.reconcileBuffer(
                    buffer = currentBuffer,
                    client = client,
                    statusOwnerId = currentBuffer.id,
                    isCurrent = { connectionManager.clientFor(currentBuffer.networkId) === client },
                )
            }

        /** Dismisses the settled "history may be incomplete" chip and its chat-list badge. */
        fun dismissHistorySyncStatus() {
            val bufferId = buffer.value?.id ?: return
            historyResyncCoordinator.dismissSyncStatus(bufferId)
        }

        private val typingNicks =
            operationalBufferId
                .flatMapLatest(typingTracker::typingNicks)
                .let { typing -> visibleTypingNicks(typing, settingsRepository.settings) }

        internal val presenceStates = connectionManager.presenceStates

        val state: StateFlow<ChatState> =
            combine(
                buffer,
                _memberCount,
                typingNicks,
                composerDraft.map { it.replyTo }.distinctUntilChanged().combine(replySenderNotInChannel) { reply, absent -> reply to absent },
                connState,
            ) { buffer, memberCount, typing, replyAndWarning, conn ->
                val (reply, absent) = replyAndWarning
                ChatState(
                    buffer = buffer,
                    memberCount = memberCount,
                    typingNicks = typing,
                    replyTo = reply,
                    replySenderNotInChannel = absent,
                    connState = conn,
                    parted = buffer?.type == BufferType.CHANNEL && !buffer.joined && buffer.pendingCloseAt == null,
                )
            }.let { assembled ->
                combine(assembled, persistedIdentity, composerNetwork, connectionManager.connectionActivity) { current, persisted, network, activity ->
                    val networkId = current.buffer?.networkId
                    current.copy(
                        sojuChannelCommands =
                            current.buffer?.type == BufferType.CHANNEL && network?.id == networkId &&
                                connectionManager.sojuChannelClient(network) != null,
                        composerNick =
                            if (networkId == null) {
                                null
                            } else {
                                // The separately collected connState can still belong to the previous buffer.
                                (activity.states[networkId] as? IrcClientState.Ready)?.nick?.takeIf { it.isNotBlank() }
                                    ?: persisted?.takeIf { it.networkId == networkId }?.selfNick?.takeIf { it.isNotBlank() }
                                    ?: network?.takeIf { it.id == networkId }?.nick?.takeIf { it.isNotBlank() }
                            },
                    )
                }
            }.combine(conversationLayout) { current, layout ->
                current.copy(conversationLayout = layout)
            }.combine(conversationPresence) { current, presence ->
                current.copy(conversationPresence = presence)
            }.combine(conversationHistorySync) { current, historySync ->
                current.copy(conversationHistorySync = historySync)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatState())

        internal val presentationState: StateFlow<ChatState> =
            state
                .withoutReadAnchorRetimes()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), ChatState())

        val accountSetupReminder: StateFlow<Boolean> =
            combine(state, accountReminderStore.accountReminders) { chat, ids ->
                chat.buffer?.networkId in ids
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

        fun dismissAccountSetupReminder() {
            state.value.buffer?.networkId?.let { networkId ->
                viewModelScope.launch { accountReminderStore.setAccountReminder(networkId, false) }
            }
        }

        /** Persist to the canonical id captured at the time of selection; Room then drives the UI. */
        fun setConversationLayoutOverride(override: LayoutDensity?) =
            viewModelScope.launch {
                val requestedId = operationalBufferId.value
                val written =
                    try {
                        bufferRepository.setLayoutDensityOverride(requestedId, override)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.ConversationLayoutWriteFailed)
            }

        fun setCompactNickBracketsOverride(brackets: CompactNickBrackets?) =
            viewModelScope.launch {
                val requestedId = operationalBufferId.value
                val written =
                    try {
                        bufferRepository.setCompactNickBracketsOverride(requestedId, brackets)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.ConversationLayoutWriteFailed)
            }

        /** Opacity and density are independent; only accepted Room emissions update the sheet. */
        fun setConversationMessageBackgroundOpacityOverride(percent: Int?) =
            viewModelScope.launch {
                val requestedId = operationalBufferId.value
                val written =
                    try {
                        bufferRepository.setMessageBackgroundOpacityOverride(requestedId, percent)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.ConversationLayoutWriteFailed)
            }

        /** Tint, blur and density are independent; only accepted Room emissions update the sheet. */
        fun setConversationMessageBackgroundBlurOverride(intensity: Int?): Job {
            val requestedId = operationalBufferId.value
            return viewModelScope.launch {
                val written =
                    try {
                        bufferRepository.setMessageBackgroundBlurOverride(requestedId, intensity)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.ConversationLayoutWriteFailed)
            }
        }

        fun setTwoLineMessageBordersOverride(enabled: Boolean?): Job {
            val requestedId = operationalBufferId.value
            return viewModelScope.launch {
                val written =
                    try {
                        bufferRepository.setTwoLineMessageBordersOverride(requestedId, enabled)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.ConversationLayoutWriteFailed)
            }
        }

        /** Persist to the canonical id captured at the time of selection; Room then drives the UI. */
        fun setPresenceModeOverride(override: PresenceMode?) =
            viewModelScope.launch {
                val requestedId = operationalBufferId.value
                val written =
                    try {
                        bufferRepository.setPresenceFilterOverride(
                            requestedId,
                            override,
                            conversationPresence.value.globalCustomKinds,
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.PresenceModeWriteFailed)
            }

        fun togglePresenceCustomKind(kind: io.github.trevarj.motd.data.db.MessageKind) =
            viewModelScope.launch {
                val written =
                    try {
                        bufferRepository.togglePresenceCustomKind(operationalBufferId.value, kind, conversationPresence.value.globalCustomKinds)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.PresenceModeWriteFailed)
            }

        fun setShowModeChangesOverride(show: Boolean?): Job {
            val requestedId = operationalBufferId.value
            return viewModelScope.launch {
                val written =
                    try {
                        bufferRepository.setShowModeChangesOverride(requestedId, show)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.ModeChangesWriteFailed)
            }
        }

        fun setHistorySyncModeOverride(override: HistorySyncMode?) =
            viewModelScope.launch {
                val requestedId = operationalBufferId.value
                val written =
                    try {
                        bufferRepository.setHistorySyncModeOverride(requestedId, override)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                if (!written) uiEventQueue.enqueue(ChatUiEvent.HistorySyncModeWriteFailed)
            }

        /**
         * Member rosters can be large on public IRC channels. Do not collect the full rows as part of
         * the first chat-state emission. The screen requests them only when autocomplete or nick
         * moderation needs the roster, so opening a busy channel never rebuilds every visible message
         * merely to show a member count. Mention coloring does not come through here: it reads the
         * nick-only [knownNicks] projection so it never waits on this explicit request.
         */
        fun ensureMembersObserved() {
            if (membersJob == null) {
                membersJob =
                    viewModelScope.launch {
                        combine(
                            bufferRepository.observeMembers(bufferId).distinctUntilChanged(),
                            connectionManager.rosterStates,
                            operationalBufferId,
                        ) { members, rosterStates, roomId -> members to rosterStates[roomId] }
                            .distinctUntilChanged()
                            .collect { (members, rosterState) ->
                                val authoritative = rosterState == RosterLoadState.LOADED
                                val nicks =
                                    withContext(Dispatchers.Default) {
                                        if (authoritative) members.map { it.nick } else emptyList()
                                    }
                                _members.value = if (authoritative) members else emptyList()
                                _memberNicks.value = nicks
                                _memberCount.value = members.size.takeIf { authoritative }
                            }
                    }
            }
            viewModelScope.launch { connectionManager.requestMembers(operationalBufferId.value) }
        }

        // --- reactions aggregation ---

        /** Msgids from the bounded loaded Paging window, supplied by the screen on page changes. */
        private val visibleMsgids = MutableStateFlow<List<String>>(emptyList())

        fun setVisibleMsgids(ids: List<String>) {
            if (visibleMsgids.value != ids) visibleMsgids.value = ids
        }

        /**
         * Reaction chips keyed by msgid, aggregated in the VM so the value survives across message
         * arrivals (no blank frame from an emptyList re-seed) and picks up echo-confirm msgid swaps as
         * reactions arrive. The bounded loaded-window msgid list stays below SQLite's bind-variable
         * limit and avoids aggregating historical reaction rows when a populated chat opens.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        val reactionChips: StateFlow<Map<String, List<ReactionChip>>> =
            combine(
                visibleMsgids
                    .map { it.take(MAX_REACTION_WINDOW_MSGIDS) }
                    .distinctUntilChanged()
                    .flatMapLatest { ids ->
                        if (ids.isEmpty()) flowOf(emptyList()) else messageRepository.reactions(bufferId, ids)
                    },
                ownIdentity,
                identityRules,
            ) { visibleReactions, identity, rules ->
                aggregateReactions(visibleReactions, identity.nick, identity.account, rules)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

        private val dccTransferCache =
            object : LinkedHashMap<Long, StateFlow<DccTransferEntity?>>() {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, StateFlow<DccTransferEntity?>>): Boolean = size > MAX_REPLY_PREVIEW_CACHE
            }

        fun replyPreview(target: ReplyTarget): StateFlow<ReplyPreviewState> =
            synchronized(replyPreviewCache) {
                replyPreviewCache.getOrPut(target) {
                    createReplyPreviewFlow(target, ReplyPreviewState.Loading)
                }
            }

        fun dccTransfer(message: MessageEntity): StateFlow<DccTransferEntity?> =
            synchronized(dccTransferCache) {
                dccTransferCache.getOrPut(message.id) {
                    dccTransferDao
                        .observeByTimelineEventId(message.id)
                        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
                }
            }

        fun acceptDccTransfer(
            transferId: Long,
            destination: Uri,
            allowPrivateEndpoint: Boolean,
        ) {
            viewModelScope.launch {
                dccTransferController.acceptIncoming(transferId, destination, allowPrivateEndpoint)
            }
        }

        fun rejectDccTransfer(transferId: Long) {
            viewModelScope.launch { dccTransferController.reject(transferId) }
        }

        fun removeDccTransfer(transferId: Long) {
            viewModelScope.launch { dccTransferController.removeRecord(transferId) }
        }

        suspend fun saveDccToDownloads(transferId: Long) {
            dccTransferController.saveToDownloads(transferId)
        }

        private data class DccSendTarget(
            val bufferId: Long,
            val networkId: Long,
            val normalizedPeer: String,
            val peerNick: String,
        )

        private fun BufferEntity.dccSendTarget(): DccSendTarget? =
            if (type == BufferType.QUERY && !dismissed && pendingCloseAt == null && redirectToRoomId == null) {
                DccSendTarget(id, networkId, name, displayName)
            } else {
                null
            }

        private class DccSendAttempt(
            val target: DccSendTarget,
            val source: Uri,
        )

        internal class DccSendFailure(
            val canSendOriginal: Boolean,
            val message: String? = null,
        )

        private var dccSendAttempt: DccSendAttempt? = null
        private var dccPrepareJob: Job? = null
        private val _dccSendFailure = MutableStateFlow<DccSendFailure?>(null)
        internal val dccSendFailure: StateFlow<DccSendFailure?> = _dccSendFailure.asStateFlow()
        private val _dccSendReview = MutableStateFlow<PreparedDccSend?>(null)
        internal val dccSendReview: StateFlow<PreparedDccSend?> = _dccSendReview.asStateFlow()
        private val _preparingDccSend = MutableStateFlow(false)
        internal val preparingDccSend: StateFlow<Boolean> = _preparingDccSend.asStateFlow()

        init {
            viewModelScope.launch {
                buffer.map { it?.dccSendTarget() }.distinctUntilChanged().collect { target ->
                    if (dccSendAttempt?.target != target) clearDccSendAttempt()
                }
            }
        }

        internal fun clearDccSendAttempt() {
            dccSendAttempt = null
            dccPrepareJob?.cancel()
            dccPrepareJob = null
            _preparingDccSend.value = false
            _dccSendFailure.value = null
            _dccSendReview.getAndUpdate { null }?.close()
        }

        private fun isCurrent(attempt: DccSendAttempt): Boolean = dccSendAttempt === attempt && buffer.value?.dccSendTarget() == attempt.target

        internal fun sendDccFile(source: Uri) {
            clearDccSendAttempt()
            val target = buffer.value?.dccSendTarget() ?: return
            val attempt = DccSendAttempt(target, source)
            dccSendAttempt = attempt
            prepareDccSend(attempt, allowOriginalMetadata = false)
        }

        internal fun dismissDccSendFailure(failure: DccSendFailure) {
            if (_dccSendFailure.value === failure) clearDccSendAttempt()
        }

        internal fun sendDccOriginal(failure: DccSendFailure) {
            val attempt = dccSendAttempt ?: return
            if (!failure.canSendOriginal || !isCurrent(attempt)) return
            if (!_dccSendFailure.compareAndSet(failure, null)) return
            prepareDccSend(attempt, allowOriginalMetadata = true)
        }

        internal fun dismissDccSendReview(review: PreparedDccSend) {
            if (_dccSendReview.value === review) clearDccSendAttempt()
        }

        internal fun confirmDccSend(review: PreparedDccSend) {
            val attempt = dccSendAttempt ?: return
            if (_dccSendReview.value !== review) return
            if (!isCurrent(attempt)) {
                clearDccSendAttempt()
                return
            }
            _dccSendReview.value = null
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coroutineContext.ensureActive()
                    dccTransferController.sendPrepared(review)
                    if (isCurrent(attempt)) clearDccSendAttempt()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (isCurrent(attempt)) {
                        _dccSendFailure.value = DccSendFailure(false, (failure as? DccSendUnavailableException)?.message)
                    }
                } finally {
                    review.close()
                }
            }
        }

        private fun prepareDccSend(
            attempt: DccSendAttempt,
            allowOriginalMetadata: Boolean,
        ) {
            _preparingDccSend.value = true
            dccPrepareJob =
                viewModelScope.launch {
                    try {
                        val target = attempt.target
                        val prepared = dccTransferController.prepareSend(target.bufferId, attempt.source, allowOriginalMetadata)
                        if (!isActive || !isCurrent(attempt)) {
                            prepared.close()
                            return@launch
                        }
                        if (prepared.bufferId != target.bufferId ||
                            prepared.networkId != target.networkId ||
                            prepared.normalizedPeer != target.normalizedPeer ||
                            prepared.peerNick != target.peerNick
                        ) {
                            prepared.close()
                            throw DccSendUnavailableException("The recipient or network changed. Choose the file again.")
                        }
                        _dccSendReview.value = prepared
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        if (isActive && isCurrent(attempt)) {
                            _dccSendFailure.value =
                                DccSendFailure(
                                    !allowOriginalMetadata && failure is MetadataNotSupportedException,
                                    (failure as? DccSendUnavailableException)?.message,
                                )
                        }
                    } finally {
                        if (isCurrent(attempt)) _preparingDccSend.value = false
                    }
                }
        }

        private fun primeReplyPreview(parent: MessageEntity) {
            if (parent.bufferId != operationalBufferId.value) return
            val target = ReplyTarget(msgid = parent.msgid, eventId = parent.id)
            val preview = parent.toReplyPreviewData()
            synchronized(replyPreviewCache) {
                if (replyPreviewCache[target]?.value != preview) {
                    replyPreviewCache[target] = createReplyPreviewFlow(target, preview)
                }
            }
        }

        private fun createReplyPreviewFlow(
            target: ReplyTarget,
            initialValue: ReplyPreviewState,
        ): StateFlow<ReplyPreviewState> =
            messageRepository
                .observeReplyTarget(bufferId, target.eventId, target.msgid)
                .map { it?.toReplyPreviewData() ?: ReplyPreviewState.Unavailable }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialValue)

        // --- read marker snapshot ---

        // Frozen on buffer entry so the "New messages" divider keeps a stable boundary instead of
        // flashing/vanishing as markRead advances the live marker. Used ONLY for the divider now.
        //
        // The freeze is per VISIT, and until it was persisted only a live ViewModel carried it: rotation
        // kept the divider but a process death dropped it, and the init freeze below then re-derived it
        // from a read anchor that had already advanced past everything the user had not read on entry.
        // SavedStateHandle belongs to this destination's NavBackStackEntry — the same handle that
        // already carries the entry-position latches — so persisting here gives the boundary exactly the
        // visit's lifetime: it survives process death, and popping the destination discards it so a
        // deliberate re-entry recomputes.
        private val unreadEntrySnapshotRestored =
            savedStateHandle.get<Boolean>(UNREAD_SNAPSHOT_COMPUTED_KEY) == true
        private val _unreadEntrySnapshot =
            MutableStateFlow(
                restoredUnreadEntrySnapshot(
                    computed = unreadEntrySnapshotRestored,
                    markerServerTime = savedStateHandle.get<Long>(UNREAD_SNAPSHOT_TIME_KEY) ?: 0L,
                    markerEventId = savedStateHandle.get<Long>(UNREAD_SNAPSHOT_EVENT_KEY) ?: 0L,
                    markerTimelineOrder = savedStateHandle.get<Long>(UNREAD_SNAPSHOT_ORDER_KEY) ?: 0L,
                    loadedCount = savedStateHandle.get<Int>(UNREAD_SNAPSHOT_COUNT_KEY) ?: 0,
                    lowerBound = savedStateHandle.get<Boolean>(UNREAD_SNAPSHOT_LOWER_BOUND_KEY) == true,
                ),
            )
        val unreadEntrySnapshot: StateFlow<UnreadEntrySnapshot?> = _unreadEntrySnapshot.asStateFlow()

        private var entryReadBoundary: Pair<Long, TimelineAnchor>? = null

        internal fun preparedReadMarker(roomId: Long): TimelineAnchor? = entryReadBoundary?.takeIf { it.first == roomId }?.second

        /**
         * Write the frozen boundary through to SavedState, absence included: the computed flag is what
         * stops a later process from re-freezing this visit against advanced durable state.
         */
        private fun persistUnreadEntrySnapshot(snapshot: UnreadEntrySnapshot?) {
            savedStateHandle[UNREAD_SNAPSHOT_COMPUTED_KEY] = true
            savedStateHandle[UNREAD_SNAPSHOT_TIME_KEY] = snapshot?.marker?.serverTime ?: 0L
            savedStateHandle[UNREAD_SNAPSHOT_EVENT_KEY] = snapshot?.marker?.eventId ?: 0L
            savedStateHandle[UNREAD_SNAPSHOT_ORDER_KEY] = snapshot?.marker?.timelineOrder ?: 0L
            savedStateHandle[UNREAD_SNAPSHOT_COUNT_KEY] = snapshot?.loadedCount ?: 0
            savedStateHandle[UNREAD_SNAPSHOT_LOWER_BOUND_KEY] = snapshot?.lowerBound == true
        }

        // Live read marker for the scroll-to-bottom FAB badge: unlike the frozen snapshot, this tracks
        // the buffer's real read marker, so once markRead advances it (at bottom) the badge count drops
        // to 0 and stays 0 when scrolling back up — instead of counting already-read messages until
        // re-entry (bug: badge doesn't clear until leaving the chat).
        val localReadAnchor: StateFlow<TimelineAnchor?> =
            buffer
                .map { room -> room?.let { visibilityReader.effectiveLocalReadAnchor(it) } }
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        suspend fun countUnreadBelowViewport(
            firstVisibleIndex: Int,
            marker: TimelineAnchor,
        ): Int =
            visibilityReader.countVisibleUnreadInTimelinePrefix(
                bufferId = bufferId,
                beforeIndex = firstVisibleIndex,
                after = marker,
                maxCount = 100,
                spec = filterSpec.value,
            )

        /** Exact nearest unread mention below the viewport, as a global timeline index. */
        suspend fun nearestUnreadMentionBelow(
            firstVisibleIndex: Int,
            marker: TimelineAnchor,
        ): ChatPositionTarget? {
            val target =
                visibilityReader.nearestUnreadMentionBelow(
                    bufferId = bufferId,
                    beforeIndex = firstVisibleIndex,
                    after = marker,
                    spec = filterSpec.value,
                ) ?: return null
            return ChatPositionTarget(
                index =
                    messageRepository.countNewerThan(
                        bufferId,
                        target.serverTime,
                        target.id,
                        filterSpec.value,
                    ),
                expectedEventId = target.id,
                expectedMsgid = target.msgid,
                serverTime = target.serverTime,
            )
        }

        // --- lifecycle: foreground tracker + mark-read ---

        fun onResume() {
            synchronized(draftStateLock) {
                if (visibleSession.value != null) return
                val roomId = buffer.value?.id ?: operationalBufferId.value
                AutoFollowTrace.record("chat_resume", roomId)
                val session = ++nextVisibleSession
                val read = draftStore.captureRead(foregroundOwner)
                val restore = session != 1L || read.version != initialDraftVersion
                if (restore) {
                    draftRestoreSession = session
                    _composerDraft.value = _composerDraft.value.copy(hydrated = false)
                }
                foregroundBufferTracker.set(foregroundOwner, roomId)
                visibleSession.value = session
                if (!restore) return
                draftCommands.trySend(DraftCommand.Restore(session, roomId, read))
            }
        }

        fun onPause() {
            if (foregroundBufferTracker.isOwner(foregroundOwner)) readAloudController.stop()
            AutoFollowTrace.record("chat_pause", operationalBufferId.value)
            releaseForeground()
            closeConversationLinks()
            activeJumpRequest?.takeIf { it.retained != null }?.let(::clearRetainedJump)
            // Leaving the chat acknowledges a settled history error: the user has had the in-chat
            // detail (stale chip / retry pill) on screen, so the chat-list badge must not keep
            // nagging. Transient Queued/Syncing states are left untouched.
            val bufferId = operationalBufferId.value
            val status = historyResyncCoordinator.syncStatuses.value[bufferId]
            if (status is HistorySyncStatus.Partial || status is HistorySyncStatus.Failed) {
                historyResyncCoordinator.dismissSyncStatus(bufferId)
            }
        }

        private fun releaseForeground() {
            synchronized(draftStateLock) {
                visibleSession.value = null
                foregroundBufferTracker.set(foregroundOwner, null)
            }
        }

        /**
         * Mark read up to [anchor] while this chat destination is resumed. Navigation can retain or
         * precompose the screen while another portrait destination is visible, so viewport callbacks
         * outside the visible session must not advance local or remote read state.
         */
        fun markRead(anchor: TimelineAnchor) {
            if (!hasForeground() || anchor.serverTime <= 0 || anchor.eventId <= 0) return
            val roomId = operationalBufferId.value
            AutoFollowTrace.record("markread_request", roomId) {
                "marker=${anchor.serverTime}:${anchor.eventId}"
            }
            // The reader has seen these rows: leaving the chat must not cancel the write while it waits
            // for the database writer, which a history sync can hold for seconds.
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                withContext(NonCancellable) { connectionManager.markReadFromViewport(roomId, anchor) }
            }
        }

        fun acceptInvite(messageId: Long) =
            viewModelScope.launch {
                connectionManager.acceptInvite(messageId)
            }

        fun dismissInvite(messageId: Long) =
            viewModelScope.launch {
                connectionManager.dismissInvite(messageId)
            }

        // --- composer actions ---

        fun setReply(
            message: MessageEntity?,
            checkRoster: Boolean = true,
        ) {
            synchronized(draftStateLock) {
                if (!canEditDraftLocked()) return
                draftReplyEdited = true
                currentReplyTo = message
                currentReplyToEventId = message?.id
                replySenderNotInChannel.value = false
                queueDraftPersistLocked(advanceDraftRevisionLocked())
            }
            if (!checkRoster) return

            val sender = message?.sender?.takeIf { it.isNotBlank() && !message.isSelf } ?: return
            val room = buffer.value ?: return
            val roomId = operationalBufferId.value
            if (
                room.type != BufferType.CHANNEL ||
                !replyConfig.value.visibleChannelPrefix ||
                connectionManager.rosterStates.value[roomId] != RosterLoadState.LOADED
            ) {
                return
            }
            viewModelScope.launch {
                val memberNicks = bufferRepository.observeMemberNicks(roomId).first()
                val rules = identityRules.value
                val normalizedSender = rules.normalize(sender)
                if (memberNicks.any { rules.normalize(it) == normalizedSender }) return@launch
                if (
                    composerDraft.value.replyTo?.id != message.id ||
                    operationalBufferId.value != roomId ||
                    buffer.value?.type != BufferType.CHANNEL ||
                    !replyConfig.value.visibleChannelPrefix ||
                    connectionManager.rosterStates.value[roomId] != RosterLoadState.LOADED
                ) {
                    return@launch
                }
                replySenderNotInChannel.value = true
            }
        }

        fun sendTyping(active: Boolean) =
            viewModelScope.launch {
                connectionManager.sendTyping(operationalBufferId.value, if (active) "active" else "done")
            }

        /**
         * React to [message] with [emoji]. A confirmed message sends immediately. An own message still
         * pending its echo has `msgid == null`, so the tap MUST NOT be silently dropped (bug: reacting to
         * a just-sent message "sometimes did nothing"): defer the send until the row's msgid lands, then
         * fire the TAGMSG. The optimistic own-reaction chip is upserted inside sendReact, so it appears
         * instantly and reconciles with the server echo without duplicating. On queue timeout (echo never
         * arrived) surface a snackbar rather than failing silently.
         */
        fun react(
            message: MessageEntity,
            emoji: String,
        ) = viewModelScope.launch {
            val ready = connState.value as? IrcClientState.Ready
            val removing =
                message.msgid?.let { msgid ->
                    reactionChips.value[msgid]?.firstOrNull { it.emoji == emoji }?.mine
                } == true
            if (ready == null || !canSendReactionTags(ready.caps, ready.isupport, removing)) {
                uiEventQueue.enqueue(ChatUiEvent.ReactionBlocked)
                return@launch
            }
            val msgid = message.msgid ?: resolveReactionMsgid(message.id)
            if (msgid == null) {
                uiEventQueue.enqueue(ChatUiEvent.ReactionTargetUnavailable)
                return@launch
            }
            try {
                connectionManager.sendReact(operationalBufferId.value, msgid, emoji)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                uiEventQueue.enqueue(ChatUiEvent.ReactionSendFailed)
            }
        }

        fun redact(message: MessageEntity) =
            viewModelScope.launch {
                val msgid = message.msgid ?: return@launch
                if (!connectionManager.redactMessage(operationalBufferId.value, msgid)) {
                    uiEventQueue.enqueue(ChatUiEvent.RedactionSendFailed)
                }
            }

        /**
         * A bouncer without labeled-response can echo our send before its durable msgid is available.
         * The normal chat-open reconciliation may already own the network-wide history gate for target
         * discovery or gap repair. Use the coordinator's urgent newest-page path so msgid recovery only
         * waits for the client's current wire request, not the whole network pass. The Room observer
         * runs concurrently so either a socket echo or that history page resolves the reaction.
         */
        private suspend fun resolveReactionMsgid(messageId: Long): String? =
            coroutineScope {
                val reconciliation =
                    launch {
                        val currentBuffer = buffer.value
                        val client = currentBuffer?.let { connectionManager.clientFor(it.networkId) }
                        if (currentBuffer != null && client != null) {
                            historyResyncCoordinator.reconcilePendingMessage(
                                buffer = currentBuffer,
                                client = client,
                                isCurrent = {
                                    connectionManager.clientFor(currentBuffer.networkId) === client
                                },
                            )
                        }
                    }
                try {
                    messageRepository.awaitMsgid(messageId, REACT_QUEUE_TIMEOUT_MS)
                } finally {
                    reconciliation.cancelAndJoin()
                }
            }

        /** Retry mutates the same durable row; no replacement deletion is involved. */
        fun retry(message: MessageEntity) =
            viewModelScope.launch {
                val result = connectionManager.retryMessage(message.id)
                if (result is SendAcceptance.Accepted) {
                    refreshUnpagedSends(result.eventIds)
                    result.wireOutcome.await()
                    refreshUnpagedSends(result.eventIds)
                } else if (result is SendAcceptance.Rejected) {
                    if (result.reason == SendRejectionReason.POSTING_TERMS_REQUIRED) return@launch
                    val event =
                        if (result.reason == SendRejectionReason.NOT_IN_CHANNEL) {
                            ChatUiEvent.NotInChannel
                        } else {
                            ChatUiEvent.SendRejected
                        }
                    uiEventQueue.enqueue(event)
                }
            }

        internal fun withdrawQueued(
            row: MessageEntity,
            edit: Boolean,
        ) = viewModelScope.launch {
            val draft = composerDraft.value
            if (row.bufferId != operationalBufferId.value || row.composerDelivery != ComposerDelivery.QUEUED) return@launch
            val occupied =
                edit &&
                    synchronized(draftStateLock) {
                        !canEditDraftLocked() || !draft.hydrated || currentDraftText.isNotEmpty() ||
                            currentReplyToEventId != null || inFlightDraftSubmissions.isNotEmpty()
                    }
            if (occupied) {
                _composerDraft.update { it.copy(errorRes = R.string.chat_preserve_draft) }
                return@launch
            }
            val write = if (edit) draftStore.beginWrite(row.bufferId, foregroundOwner) else null
            try {
                val restored =
                    if (edit) {
                        val payload = row.ircFormattedText ?: row.text
                        val text =
                            row.composerOriginal ?: when {
                                row.kind == MessageKind.ACTION -> resendText(row.kind, payload)
                                payload.startsWith('/') -> "/$payload"
                                else -> payload
                            }
                        ComposerDraftEntity(row.bufferId, text, row.replyToEventId, clock.nowMillis())
                    } else {
                        null
                    }
                val reply = draftReply(restored)
                if (edit && composerDraft.value.revision != draft.revision) {
                    _composerDraft.update { it.copy(errorRes = R.string.chat_preserve_draft) }
                    return@launch
                }
                val removed =
                    try {
                        connectionManager.cancelQueuedMessage(row, restored)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _composerDraft.update { it.copy(errorRes = R.string.chat_withdraw_failed) }
                        return@launch
                    }
                if (!removed) {
                    _composerDraft.update { it.copy(errorRes = R.string.chat_withdraw_failed) }
                    return@launch
                }
                _unpagedSends.update { rows -> rows.filterNot { it.id == row.id } }
                if (restored != null) {
                    synchronized(draftStateLock) {
                        if (_composerDraft.value.revision == draft.revision && operationalBufferId.value == restored.roomId) {
                            currentDraftText = restored.text
                            currentReplyToEventId = restored.replyToEventId
                            currentReplyTo = reply
                            advanceDraftRevisionLocked()
                        }
                    }
                }
            } finally {
                if (write != null) draftStore.finishWrite(write)
            }
        }

        /** Delete a failed local row without resending. */
        fun deleteFailed(message: MessageEntity) =
            viewModelScope.launch {
                messageRepository.deleteMessage(message.id)
                _unpagedSends.update { rows -> rows.filterNot { it.id == message.id } }
            }

        /** Re-join the current channel after a self-PART (local or reflected from a bouncer). */
        fun rejoinChannel() =
            viewModelScope.launch {
                val currentBuffer = buffer.value ?: return@launch
                if (currentBuffer.type != BufferType.CHANNEL) return@launch
                connectionManager.joinChannel(currentBuffer.networkId, currentBuffer.ircTarget)
            }

        suspend fun linkPreview(
            url: String,
            networkId: Long?,
        ): LinkPreview? = if (contentPreviews.value.showLinkPreviews) linkPreviewRepository.preview(url, networkId) else null

        fun cachedLinkPreview(
            url: String,
            networkId: Long?,
        ) = if (contentPreviews.value.showLinkPreviews) linkPreviewRepository.cachedPreview(url, networkId) else null

        suspend fun audioMetadata(
            url: String,
            networkId: Long?,
        ): AudioMetadata? = if (contentPreviews.value.showLinkPreviews) audioMetadataRepository.metadata(url, networkId) else null

        fun cachedAudioMetadata(url: String): CachedAudioMetadata? = if (contentPreviews.value.showLinkPreviews) audioMetadataRepository.cached(url) else null

        val audioPlaybackState = audioPlaybackController.state
        val audioWaveforms = audioPlaybackController.waveforms
        val audioCacheStatuses = audioPlaybackController.cacheStatuses

        fun toggleAudio(request: AudioPlaybackRequest) = audioPlaybackController.toggle(request)

        fun inspectAudioCache(attachment: AudioAttachment) = audioPlaybackController.inspectCache(attachment)

        fun seekAudio(
            attachment: AudioAttachment,
            positionMs: Long,
        ) = audioPlaybackController.seekTo(attachment.playbackId, positionMs)

        fun setAudioSpeed(
            attachment: AudioAttachment,
            speed: Float,
        ) = audioPlaybackController.setSpeed(attachment.playbackId, speed)

        fun toggleActiveAudio() = audioPlaybackController.toggleActive()

        fun cancelAudioLoading() = audioPlaybackController.cancelLoading()

        fun retryActiveAudio() = audioPlaybackController.retryActive()

        fun dismissActiveAudio() =
            audioPlaybackController.state.value.activeId
                ?.let(audioPlaybackController::dismiss)

        /** Ask for consent before the editor clears a draft or moves the timeline. */
        internal fun canSubmitText(raw: String): Boolean {
            if (connectionManager.canPostUserContent(prompt = false)) return true
            val room = state.value.buffer
            val rawServer = room?.type == BufferType.SERVER && !room.isBouncerConsole
            if (!rawServer) {
                when (parseCommand(raw, identityRules.value)) {
                    is ChatCommand.Query, is ChatCommand.Whois, ChatCommand.ChannelList, ChatCommand.None -> return true
                    else -> Unit
                }
            }
            return connectionManager.canPostUserContent()
        }

        /**
         * Parse [raw] and execute the resulting [ChatCommand]. `onOpenBuffer` navigates for /join,
         * /msg, and /query; `onOpenChannelList` navigates for /list. Clears the reply and stops typing
         * on a normal send.
         *
         * A SERVER buffer is a raw-send surface: every submission is sent as a raw IRC
         * line to the network (one leading `/` stripped) — [parseCommand] is bypassed, and a PRIVMSG to
         * `"*"` is never sent.
         */
        fun submit(
            raw: String,
            onOpenBuffer: (Long) -> Unit,
            onOpenChannelList: (Long) -> Unit = {},
            followNewest: Boolean = true,
            singleRowLabel: String? = null,
        ) = viewModelScope.launch {
            if (!canSubmitText(raw)) {
                republishDraft()
                return@launch
            }
            val current = state.value.buffer
            val networkId = current?.networkId
            // The bouncer console is a PRIVMSG surface, not a raw-line one: search can open it, and a
            // raw send would put `sasl set-password <secret>` on the wire and store it unredacted.
            if (current?.type == BufferType.SERVER && !current.isBouncerConsole) {
                submitRawLine(networkId, raw)
                return@launch
            }
            val commandIdentityRules =
                timelineIdentityRules(
                    networkId?.let { connectionManager.connectionStates.value[it] },
                    persistedIdentity.value?.takeIf { it.networkId == networkId },
                )
            when (val cmd = parseCommand(raw, commandIdentityRules)) {
                is ChatCommand.None -> {}

                is ChatCommand.Message -> {
                    // A live-end send takes over pending entry placement and its catch-up correction;
                    // a send from history leaves both alone.
                    if (followNewest) jumpToNewest()
                    val roomId = operationalBufferId.value
                    val albumDestination =
                        current
                            ?.takeIf { (it.type == BufferType.CHANNEL || it.type == BufferType.QUERY) && outgoingPhotoAlbumUrls(cmd.text).isNotEmpty() }
                            ?.let { SingleLineDestination(it.type, it.ircTarget) }
                    val composerRoom =
                        current?.takeIf {
                            it.isProseRoom() && albumDestination == null &&
                                _composerUpload.value
                                    ?.imageReceipt
                                    ?.first
                                    ?.let(raw::containsDraftUploadUrl) != true
                        }
                    val submission = reserveDraftForSend(raw, submitsReply = true, editorSend = composerRoom != null) ?: return@launch
                    try {
                        val result =
                            withContext(ioDispatcher) {
                                val acceptance =
                                    connectionManager.sendMessage(
                                        roomId,
                                        cmd.text,
                                        submission.snapshot.replyToEventId,
                                        singleRowLabel = singleRowLabel,
                                        singleLineDestination = albumDestination,
                                        // The parent may have acquired a msgid, merged or been redacted
                                        // since selection. Use the exact snapshot the send will reference.
                                        composer =
                                            composerRoom?.let {
                                                ComposerSubmission(it, submission.persisted, if (submission.snapshot.replyToEventId != null) ::primeReplyPreview else null)
                                            },
                                    )
                                if (acceptance is SendAcceptance.Accepted) {
                                    val handoff = followNewest && roomId == operationalBufferId.value && acceptance.committedRows.isNotEmpty()
                                    if (handoff) {
                                        _unpagedSends.update { it + acceptance.committedRows }
                                        if (composerRoom != null) acceptance.committedRows.forEach(::trackUnpagedSend)
                                    }
                                    AutoFollowTrace.record("composer_locally_accepted", roomId) {
                                        "row=${acceptance.eventIds.firstOrNull()} count=${acceptance.eventIds.size} " +
                                            "handoff=$handoff delivery=${acceptance.committedRows.firstOrNull()?.composerDelivery}"
                                    }
                                    // Composer admission consumed the exact persisted version in the
                                    // insert transaction. Never issue another delete against a retyped draft.
                                    if (acceptance.committedRows.firstOrNull()?.composerDelivery == ComposerDelivery.QUEUED) {
                                        synchronized(draftStateLock) { consumeDraftSubmissionLocked(submission) }
                                    } else {
                                        clearDraftSubmission(submission)
                                    }
                                }
                                acceptance
                            }
                        if (result is SendAcceptance.Accepted) {
                            if (composerRoom == null && followNewest && result.committedRows.isNotEmpty()) {
                                launch {
                                    if (result.wireOutcome.await() != ImmediateWireAcceptance.ACCEPTED) {
                                        refreshUnpagedSends(result.eventIds)
                                    }
                                }
                            }
                            viewModelScope.launch { connectionManager.sendTyping(roomId, "done") }
                        } else if (result is SendAcceptance.Rejected) {
                            if (result.reason == SendRejectionReason.POSTING_TERMS_REQUIRED) {
                                republishDraft()
                                return@launch
                            }
                            if (composerRoom != null && result.reason != SendRejectionReason.NOT_IN_CHANNEL) {
                                republishDraft(R.string.chat_send_rejected)
                                return@launch
                            }
                            val event =
                                if (albumDestination != null && result.reason == SendRejectionReason.INVALID_CONTENT) {
                                    synchronized(draftStateLock) {
                                        val unchanged = _composerDraft.value.revision == submission.snapshot.revision
                                        val published = if (canEditDraftLocked()) advanceDraftRevisionLocked() else null
                                        ChatUiEvent.PhotoAlbumRejected(roomId, published?.revision?.takeIf { unchanged })
                                    }
                                } else {
                                    republishDraft()
                                    if (result.reason == SendRejectionReason.NOT_IN_CHANNEL) ChatUiEvent.NotInChannel else ChatUiEvent.SendRejected
                                }
                            uiEventQueue.enqueue(event)
                        }
                    } finally {
                        releaseDraftSubmission(submission.snapshot)
                    }
                }

                is ChatCommand.Join -> {
                    networkId?.let { nid ->
                        sendCommand(nid, IrcMessage(command = "JOIN", params = listOfNotNull(cmd.channels, cmd.keys)))
                        val rules = identityRules.value
                        val target = rules.normalize(cmd.channels.substringBefore(','))
                        withTimeoutOrNull(30_000L) {
                            bufferRepository
                                .observeChatList()
                                .mapNotNull { rows ->
                                    rows
                                        .firstOrNull {
                                            it.networkId == nid &&
                                                it.type == BufferType.CHANNEL &&
                                                rules.normalize(it.displayName) == target
                                        }?.bufferId
                                }.first()
                        }?.let(onOpenBuffer)
                    }
                }

                is ChatCommand.Part -> {
                    val channel = current?.takeIf { it.type == BufferType.CHANNEL } ?: return@launch
                    sendCommand(
                        channel.networkId,
                        IrcMessage(command = "PART", params = listOfNotNull(cmd.channels ?: channel.ircTarget, cmd.reason)),
                    )
                }

                is ChatCommand.SojuChannel -> {
                    if (current?.type != BufferType.CHANNEL || !state.value.sojuChannelCommands) {
                        uiEventQueue.enqueue(ChatUiEvent.InvalidCommand)
                        return@launch
                    }
                    val completed = connectionManager.setSojuChannelDetached(current.id, cmd.channel, cmd.detached)
                    uiEventQueue.enqueue(ChatUiEvent.SojuChannelResult(completed))
                }

                is ChatCommand.Hop -> {
                    networkId?.let { nid ->
                        val channel =
                            state.value.buffer
                                ?.takeIf { it.type == BufferType.CHANNEL }
                                ?.ircTarget
                                ?: return@let
                        sendCommand(nid, IrcMessage(command = "PART", params = listOfNotNull(channel, cmd.reason)))
                        sendCommand(nid, IrcMessage(command = "JOIN", params = listOf(channel)))
                    }
                }

                is ChatCommand.Msg -> {
                    networkId?.let { nid ->
                        val target = connectionManager.ensureQueryBuffer(nid, cmd.nick)
                        val submission = reserveDraftForSend(raw) ?: return@let
                        try {
                            when (connectionManager.sendMessage(target, cmd.text)) {
                                is SendAcceptance.Accepted -> {
                                    clearDraftSubmission(submission)
                                    onOpenBuffer(target)
                                }

                                is SendAcceptance.Rejected -> {
                                    republishDraft()
                                    uiEventQueue.enqueue(ChatUiEvent.SendRejected)
                                }
                            }
                        } finally {
                            releaseDraftSubmission(submission.snapshot)
                        }
                    }
                }

                is ChatCommand.Query -> {
                    networkId?.let { nid ->
                        onOpenBuffer(connectionManager.ensureQueryBuffer(nid, cmd.nick))
                    }
                }

                is ChatCommand.Nick -> {
                    networkId?.let { nid ->
                        sendCommand(nid, IrcMessage(command = "NICK", params = listOf(cmd.nick)))
                    }
                }

                is ChatCommand.Topic -> {
                    networkId?.let { nid ->
                        val channel = state.value.buffer?.ircTarget ?: return@launch
                        sendCommand(nid, IrcMessage(command = "TOPIC", params = listOf(channel, cmd.topic)))
                    }
                }

                is ChatCommand.Away -> {
                    networkId?.let { nid ->
                        sendCommand(nid, IrcMessage(command = "AWAY", params = listOfNotNull(cmd.message)))
                    }
                }

                is ChatCommand.Notice -> {
                    networkId?.let { nid ->
                        sendCommand(
                            nid,
                            IrcMessage(command = "NOTICE", params = listOf(cmd.target, cmd.text)),
                            channelContext =
                                state.value.buffer
                                    ?.takeIf { it.type == BufferType.CHANNEL }
                                    ?.ircTarget,
                        )
                    }
                }

                is ChatCommand.SetName -> {
                    networkId?.let { nid ->
                        sendCommand(nid, IrcMessage(command = "SETNAME", params = listOf(cmd.realname)))
                    }
                }

                // An omitted target addresses the conversation itself, so `/mode +m` works in a channel
                // and `/mode` alone queries the modes already set.
                is ChatCommand.Mode -> {
                    networkId?.let { nid ->
                        val target = cmd.target ?: state.value.buffer?.ircTarget ?: return@let
                        // MODE's flags and their arguments are separate parameters. Passing them as one
                        // string would serialize to a single trailing param (`MODE #c :+o alice`), which a
                        // server reads as one nonsensical mode token.
                        val modeParams =
                            cmd.modes
                                ?.split(' ')
                                ?.filter { it.isNotEmpty() }
                                .orEmpty()
                        sendCommand(nid, IrcMessage(command = "MODE", params = listOf(target) + modeParams))
                    }
                }

                is ChatCommand.Invite -> {
                    networkId?.let { nid ->
                        val channel =
                            cmd.channel
                                ?: state.value.buffer
                                    ?.takeIf { it.type == BufferType.CHANNEL }
                                    ?.ircTarget
                                ?: return@let
                        sendCommand(nid, IrcMessage(command = "INVITE", params = listOf(cmd.nick, channel)))
                    }
                }

                is ChatCommand.Knock -> {
                    networkId?.let { nid ->
                        sendCommand(
                            nid,
                            IrcMessage(command = "KNOCK", params = listOfNotNull(cmd.channel, cmd.reason)),
                        )
                    }
                }

                // A CTCP request is a PRIVMSG whose text is wrapped in the 0x01 delimiter; any
                // reply arrives as a NOTICE and lands in that nick's query buffer.
                is ChatCommand.Ctcp -> {
                    networkId?.let { nid ->
                        sendCommand(
                            nid,
                            IrcMessage(
                                command = "PRIVMSG",
                                params = listOf(cmd.nick, "$CTCP_DELIMITER${cmd.request}$CTCP_DELIMITER"),
                            ),
                        )
                    }
                }

                is ChatCommand.Motd -> {
                    networkId?.let { nid ->
                        sendCommand(nid, IrcMessage(command = "MOTD", params = listOfNotNull(cmd.server)))
                    }
                }

                is ChatCommand.Whois -> {
                    openNickSheet(cmd.nick)
                }

                is ChatCommand.ChannelList -> {
                    networkId?.let(onOpenChannelList)
                }

                // Moderation guarded to CHANNEL buffers; a no-op elsewhere.
                is ChatCommand.Kick -> {
                    if (state.value.buffer?.type == BufferType.CHANNEL) {
                        networkId?.let { nid ->
                            val channel = state.value.buffer?.ircTarget ?: return@let
                            sendCommand(
                                nid,
                                IrcMessage(command = "KICK", params = listOfNotNull(channel, cmd.nick, cmd.reason)),
                            )
                        }
                    }
                }

                is ChatCommand.Ban -> {
                    if (state.value.buffer?.type == BufferType.CHANNEL) {
                        networkId?.let { nid ->
                            val channel = state.value.buffer?.ircTarget ?: return@let
                            sendCommand(
                                nid,
                                IrcMessage(
                                    command = "MODE",
                                    params =
                                        listOf(
                                            channel,
                                            "+b",
                                            io.github.trevarj.motd.ui.channelinfo
                                                .banMask(cmd.nick),
                                        ),
                                ),
                            )
                        }
                    }
                }

                is ChatCommand.ChannelOperator -> {
                    val channel = current?.takeIf { it.type == BufferType.CHANNEL } ?: return@launch
                    val ready = connectionManager.connectionStates.value[channel.networkId] as? IrcClientState.Ready ?: return@launch
                    val nick = cmd.nick ?: ready.nick
                    val rules = identityRules.value
                    val message =
                        if (cmd.grant && rules.normalize(nick) == rules.normalize(ready.nick)) {
                            IrcMessage(command = "PRIVMSG", params = listOf("ChanServ", "OP ${channel.ircTarget}"))
                        } else {
                            IrcMessage(command = "MODE", params = listOf(channel.ircTarget, if (cmd.grant) "+o" else "-o", nick))
                        }
                    sendCommand(channel.networkId, message)
                }

                is ChatCommand.RawLine -> {
                    networkId?.let { nid -> sendCommand(nid, IrcMessage.parse(cmd.line)) }
                }
            }
        }

        /** Raw-send for the SERVER buffer: strip one leading `/`, parse, send. Parse failure snackbars. */
        private suspend fun submitRawLine(
            networkId: Long?,
            raw: String,
        ) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return
            val nid = networkId ?: return
            val line = if (trimmed.startsWith("/")) trimmed.substring(1) else trimmed
            val msg = runCatching { IrcMessage.parse(line) }.getOrNull()
            if (msg == null || msg.command.isBlank()) {
                uiEventQueue.enqueue(ChatUiEvent.InvalidCommand)
                return
            }
            val submission = reserveDraftForSend(raw) ?: return
            try {
                if (sendCommand(nid, msg)) {
                    clearDraftSubmission(submission)
                }
            } finally {
                releaseDraftSubmission(submission.snapshot)
            }
        }

        private suspend fun sendCommand(
            networkId: Long,
            message: IrcMessage,
            channelContext: String? = null,
        ): Boolean {
            val sent = connectionManager.sendCommand(networkId, operationalBufferId.value, message, channelContext)
            if (!sent) uiEventQueue.enqueue(ChatUiEvent.SendDropped)
            return sent
        }

        // --- nick sheet + whois ---

        private val nickSheets =
            NickSheetController(viewModelScope, connectionManager, networkIdentityDao, networkDao, networkIgnoreRepository, settingsRepository, foolAccountStore) {
                buffer.value
            }
        val nickSheet: StateFlow<NickSheetState?> = nickSheets.state
        private var nickDetailsJob: Job? = null

        /**
         * Open the nick sheet for [nick]. WHOX populates cached identity while WHOIS supplies richer
         * request-scoped details. Both labeled and serialized unlabeled WHOIS stay sheet-only.
         */
        fun openNickSheet(
            nick: String,
            loadIrcDetails: Boolean = true,
        ) {
            nickDetailsJob?.cancel()
            nickDetailsJob = null
            val sheet = nickSheets.open(nick, loadIrcDetails = loadIrcDetails)
            if (!loadIrcDetails) return
            // Moderation visibility depends on our prefixes in the channel roster. Load it on this
            // explicit interaction, not on every channel entry.
            ensureMembersObserved()
            val networkId = sheet.networkId ?: return
            val client = sheet.client
            val normalizedNick = identityRules.value.normalize(nick)
            nickDetailsJob =
                viewModelScope.launch {
                    userDao.observeByNick(networkId, normalizedNick).collect { cached ->
                        sheet.update { it.copy(cached = cached) }
                    }
                }
            if (client == null) return
            if (client.isupport["WHOX"] != null) {
                // WhoxRow events still flow through EventProcessor while the correlated request waits,
                // so UserEntity and this sheet's userDao collector converge through the normal path.
                viewModelScope.launch { runCatching { client.whox(nick) } }
            }
        }

        internal suspend fun privateNoteTarget(nick: String): NickNoteTarget? = nickSheets.privateNoteTarget(nick)

        internal fun moderationAccount(nick: String): String? = nickSheets.moderationAccount(nick)

        fun dismissNickSheet() {
            nickDetailsJob?.cancel()
            nickDetailsJob = null
            nickSheets.dismiss()
        }

        private val _avatarEvents = MutableSharedFlow<ConversationAvatarOutcome>(extraBufferCapacity = 1)
        val avatarEvents: SharedFlow<ConversationAvatarOutcome> = _avatarEvents.asSharedFlow()

        fun importAvatar(uri: android.net.Uri) = avatarAction { avatarController.importConversationAvatar(it, uri) }

        fun setAvatarUrl(url: String) = avatarAction { avatarController.setConversationAvatar(it, url) }

        fun resetAvatar() = avatarAction(avatarController::resetConversationAvatar)

        private fun avatarAction(action: suspend (Long) -> ConversationAvatarOutcome) =
            viewModelScope.launch {
                _avatarEvents.emit(action(operationalBufferId.value))
            }

        // --- moderation executors, CHANNEL buffers only ---

        /** MODE <channel> +o/-o/+v/-v <nick>. */
        fun setMemberMode(
            nick: String,
            mode: Char,
            grant: Boolean,
        ) = viewModelScope.launch {
            val nid = state.value.buffer?.networkId ?: return@launch
            val channel = state.value.buffer?.ircTarget ?: return@launch
            val flag = (if (grant) "+" else "-") + mode
            connectionManager.clientFor(nid)?.send(IrcMessage(command = "MODE", params = listOf(channel, flag, nick)))
        }

        /** KICK <channel> <nick> [:reason]. */
        fun kick(
            nick: String,
            reason: String?,
        ) = viewModelScope.launch {
            val nid = state.value.buffer?.networkId ?: return@launch
            val channel = state.value.buffer?.ircTarget ?: return@launch
            val params = if (reason.isNullOrBlank()) listOf(channel, nick) else listOf(channel, nick, reason)
            connectionManager.clientFor(nid)?.send(IrcMessage(command = "KICK", params = params))
        }

        /** MODE <channel> +b <banMask(nick)>. */
        fun ban(nick: String) =
            viewModelScope.launch {
                val nid = state.value.buffer?.networkId ?: return@launch
                val channel = state.value.buffer?.ircTarget ?: return@launch
                connectionManager
                    .clientFor(nid)
                    ?.send(
                        IrcMessage(
                            command = "MODE",
                            params =
                                listOf(
                                    channel,
                                    "+b",
                                    io.github.trevarj.motd.ui.channelinfo
                                        .banMask(nick),
                                ),
                        ),
                    )
            }

        /** Ban an explicit [mask] built by the nick sheet's picker, optionally kicking [nick] too. */
        fun banWithMask(
            nick: String?,
            mask: String,
            alsoKick: Boolean,
        ) = viewModelScope.launch {
            val nid = state.value.buffer?.networkId ?: return@launch
            val channel = state.value.buffer?.ircTarget ?: return@launch
            val trimmed = mask.trim().takeIf(String::isNotBlank) ?: return@launch
            val client = connectionManager.clientFor(nid) ?: return@launch
            client.send(IrcMessage(command = "MODE", params = listOf(channel, "+b", trimmed)))
            if (alsoKick && !nick.isNullOrBlank()) {
                client.send(IrcMessage(command = "KICK", params = listOf(channel, nick)))
            }
        }

        /** Toggle [nick]'s friend/fool membership (reuses SettingsRepository semantics). */
        fun toggleFriend(nick: String) =
            viewModelScope.launch {
                val settings = settingsRepository.settings.firstOrNull() ?: return@launch
                val rules = identityRules.value
                val exists =
                    settings.friends.any {
                        rules.normalize(it.trim()) == rules.normalize(nick.trim())
                    }
                settingsRepository.setFriend(nick, !exists, rules)
            }

        fun toggleFool(expected: NickFoolState) = nickSheets.toggleFool(expected)

        fun editFool(expected: NickFoolState) = nickSheets.editFool(expected)

        fun updateFoolPreferences(
            target: NickFoolTarget,
            transform: (FoolPreferences) -> FoolPreferences,
        ) = nickSheets.updateFoolPreferences(target, transform)

        fun setNickIgnored(expected: NickIgnoreState) = nickSheets.setIgnored(expected)

        fun openNickIgnoreRules(
            expected: NickIgnoreState,
            onOpen: (Long) -> Unit,
        ) {
            val networkId = nickSheets.networkFor(expected) ?: return
            dismissNickSheet()
            onOpen(networkId)
        }

        fun inviteToChannel(
            channel: JoinedChannelRow,
            nick: String,
            onResult: (Boolean) -> Unit = {},
        ) = viewModelScope.launch {
            val accepted =
                try {
                    connectionManager.inviteToChannel(channel.bufferId, nick)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            uiEventQueue.enqueue(
                if (accepted) {
                    ChatUiEvent.InviteRequestSent(nick.trim(), channel.displayName)
                } else {
                    ChatUiEvent.InviteSendFailed
                },
            )
            onResult(accepted)
        }

        /**
         * True when the viewer holds op in the current CHANNEL buffer (drives moderation visibility,
         * Confirmed #7). Own prefixes come from the members list; prefix order from ISUPPORT.
         */
        fun canModerate(): Boolean {
            val buffer = state.value.buffer ?: return false
            if (buffer.type != BufferType.CHANNEL) return false
            val myNick = (connState.value as? IrcClientState.Ready)?.nick ?: return false
            val normalize = nickNormalizer()
            val me = _members.value.firstOrNull { normalize(it.nick) == normalize(myNick) } ?: return false
            val order =
                buffer.networkId
                    .let { connectionManager.clientFor(it) }
                    ?.let {
                        io.github.trevarj.motd.ui.channelinfo
                            .prefixOrderFrom(it.isupport.prefixModes)
                    }
                    ?: io.github.trevarj.motd.ui.channelinfo.DEFAULT_PREFIX_ORDER
            return io.github.trevarj.motd.ui.channelinfo
                .canModerate(me.prefixes, order)
        }

        // --- composer prefill (mention → draft) ---

        /** Consume queued insertion gestures before entering the composer; null when none. */
        fun consumePrefill(): List<ComposerPrefill>? = draftStore.consume(operationalBufferId.value)

        /**
         * Prefills queued for this conversation *while it is already open*.
         *
         * [consumePrefill] above covers the queue-then-navigate case, which is every prefill that comes
         * with a screen entry. The gesture orb can also aim one at the chat under it, and navigating
         * there is `launchSingleTop`: no entry effect re-runs, so nothing would ever drain the queue.
         * Cold on purpose — the text stays queued until a screen is actually collecting and can apply it.
         */
        val composerPrefills: Flow<List<ComposerPrefill>> =
            draftStore.prefillPushes
                .onSubscription { emit(operationalBufferId.value) }
                .filter { it == operationalBufferId.value }
                .mapNotNull { draftStore.consume(it) }

        /** Consume the share assigned to this conversation without changing its single or batch form. */
        fun consumeSharedAttachment(): AssignedAttachment? = pendingShareStore.consumeAttachment(operationalBufferId.value)

        /** Consume-once attachment-sheet request queued for this conversation before it was entered. */
        fun consumeAttachmentRequest(): Boolean = attachmentRequestStore.consume(operationalBufferId.value)

        /** Attachment-sheet requests aimed at this conversation while it is already open. */
        val attachmentSheetRequests: Flow<Unit> =
            attachmentRequestStore.requests
                .filter { it == operationalBufferId.value && attachmentRequestStore.consume(it) }
                .map { }

        internal suspend fun appendSharedLinks(
            roomId: Long,
            urls: List<String>,
            asAlbum: Boolean = false,
        ): Boolean {
            if (urls.isEmpty()) return true
            val result = CompletableDeferred<Boolean>()
            val queued =
                synchronized(draftStateLock) {
                    if (!canAppendSharedLinksLocked(roomId)) return@synchronized false
                    val write = draftStore.beginWrite(roomId, foregroundOwner)
                    val sent = draftCommands.trySend(DraftCommand.AppendSharedLinks(roomId, urls, asAlbum, result, write)).isSuccess
                    if (!sent) draftStore.finishWrite(write)
                    sent
                }
            return queued && result.await()
        }

        private fun canAppendSharedLinksLocked(roomId: Long): Boolean =
            canEditDraftLocked() && _composerDraft.value.hydrated && draftWriter?.isActive == true &&
                isDraftRoom(roomId)

        private fun isDraftRoom(roomId: Long): Boolean = roomId == operationalBufferId.value && roomId == buffer.value?.id

        private suspend fun persistSharedLinks(command: DraftCommand.AppendSharedLinks): Boolean {
            var draftChanged = false
            while (true) {
                val snapshot =
                    synchronized(draftStateLock) {
                        if (!isDraftRoom(command.roomId)) return false
                        DraftSnapshot(command.roomId, currentDraftText, currentReplyToEventId, _composerDraft.value.revision)
                    }
                val persisted =
                    try {
                        if (draftChanged) {
                            val text = appendSharedDraftLinks(snapshot.text, command.urls, command.asAlbum) ?: return false
                            draftStore.saveDraft(snapshot.roomId, text, snapshot.replyToEventId)
                        } else {
                            draftStore.appendSharedLinks(snapshot.roomId, command.urls, command.asAlbum)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                if (persisted == null) return false
                val reply =
                    if (persisted.replyToEventId == snapshot.replyToEventId) {
                        synchronized(draftStateLock) { currentReplyTo }
                    } else {
                        persisted.replyToEventId?.let { id -> runCatching { messageRepository.byId(id) }.getOrNull() }
                    }
                synchronized(draftStateLock) {
                    if (_composerDraft.value.revision == snapshot.revision) {
                        currentDraftText = persisted.text
                        currentReplyToEventId = persisted.replyToEventId
                        currentReplyTo = reply
                        draftTextEdited = true
                        advanceDraftRevisionLocked()
                        return true
                    }
                }
                draftChanged = true
            }
        }

        internal fun separatePhotoAlbum(event: ChatUiEvent.PhotoAlbumRejected) {
            synchronized(draftStateLock) {
                if (!canAppendSharedLinksLocked(event.roomId) || _composerDraft.value.revision != event.draftRevision) return
                val replacement = separatePhotoAlbumDraft(currentDraftText) ?: return
                saveDraft(replacement)
            }
        }

        internal fun beginComposerUpload(
            roomId: Long,
            replacedDraft: String?,
        ): ComposerUploadAttempt {
            val id = synchronized(draftStateLock) { ++nextComposerUploadId }
            return ComposerUploadAttempt(id) { record, editor ->
                synchronized(draftStateLock) {
                    val previous = _composerUpload.value
                    if (!canEditDraftLocked() || !isDraftRoom(roomId) ||
                        (previous != null && id <= previous.id)
                    ) {
                        return@synchronized null
                    }
                    val updated =
                        when {
                            replacedDraft != null && replacedDraft == currentDraftText -> {
                                TextFieldValue(record.url, TextRange(record.url.length))
                            }

                            replacedDraft == null && editor != null && editor.text == currentDraftText -> {
                                insertAtCursor(editor, record.url)
                            }

                            else -> {
                                // Use the durable text when the original editor is gone or out of date.
                                appendPrefill(TextFieldValue(currentDraftText), record.url)
                            }
                        }
                    val imageReceipt =
                        if (record.mimeType?.startsWith("image/", ignoreCase = true) == true) {
                            record.url to record.uploadedAt
                        } else {
                            previous?.takeIf { it.roomId == roomId }?.imageReceipt
                        }
                    draftTextEdited = true
                    currentDraftText = updated.text
                    _composerUpload.value = ComposerUploadCompletion(roomId, id, imageReceipt)
                    queueDraftPersistLocked(advanceDraftRevisionLocked())
                    updated
                }
            }
        }

        fun beginAiDraftTransform(): AiComposerDraftSnapshot? =
            synchronized(draftStateLock) {
                val room = buffer.value ?: return@synchronized null
                if (!canChangeAiDraftLocked(room.id)) return@synchronized null
                val plain = plainIrcText(currentDraftText)
                if (plain.isBlank()) return@synchronized null
                invalidateAiDraftLocked()
                AiComposerDraftSnapshot(
                    ++nextAiRequestId,
                    room.id,
                    _composerDraft.value.revision,
                    currentDraftText,
                    currentReplyToEventId,
                    prosePrefix = if (room.isProseRoom()) aiProsePrefix(plain) else null,
                ).also { activeAiDraft = it }
            }

        fun invalidateAiDraftTransform() {
            synchronized(draftStateLock) { invalidateAiDraftLocked() }
        }

        private fun invalidateAiDraftLocked() {
            activeAiDraft = null
            _undoableAiDraft.value = null
        }

        private fun canChangeAiDraftLocked(roomId: Long): Boolean =
            isDraftRoom(roomId) && canEditDraftLocked() && _composerDraft.value.hydrated &&
                inFlightDraftSubmissions.isEmpty() && draftWriter?.isActive == true

        private fun replaceAiDraftLocked(text: String): Boolean {
            val candidate = DraftSnapshot(operationalBufferId.value, text, currentReplyToEventId, nextDraftRevision + 1)
            if (!queueDraftPersistLocked(candidate)) return false
            currentDraftText = text
            draftTextEdited = true
            advanceDraftRevisionLocked()
            return true
        }

        fun applyAiDraftTransform(
            snapshot: AiComposerDraftSnapshot,
            replacement: String,
        ): Boolean {
            if (!snapshot.canApply(replacement)) return false
            return synchronized(draftStateLock) {
                if (activeAiDraft != snapshot || !canChangeAiDraftLocked(snapshot.roomId) || buffer.value?.isProseRoom() != true ||
                    _composerDraft.value.revision != snapshot.revision || currentDraftText != snapshot.text ||
                    currentReplyToEventId != snapshot.replyToEventId
                ) {
                    return@synchronized false
                }
                if (!replaceAiDraftLocked(replacement)) return@synchronized false
                _undoableAiDraft.value = snapshot
                true
            }
        }

        internal fun finishAiDraftUndo(
            snapshot: AiComposerDraftSnapshot,
            undo: Boolean,
        ): Boolean =
            synchronized(draftStateLock) {
                if (_undoableAiDraft.value != snapshot) return@synchronized false
                _undoableAiDraft.value = null
                !undo ||
                    (
                        canChangeAiDraftLocked(snapshot.roomId) && buffer.value?.isProseRoom() == true &&
                            _composerDraft.value.revision == snapshot.revision + 1 && currentReplyToEventId == snapshot.replyToEventId &&
                            replaceAiDraftLocked(snapshot.text)
                    )
            }

        internal fun captureScheduledDraft(text: String): ScheduledDraftCapture =
            synchronized(draftStateLock) {
                val room = state.value.buffer
                when {
                    currentReplyToEventId != null -> {
                        ScheduledDraftCapture.Refused(R.string.scheduled_reply_unsupported)
                    }

                    room == null || room.id != operationalBufferId.value || !room.canScheduleMessage() -> {
                        ScheduledDraftCapture.Refused(R.string.scheduled_chat_unavailable)
                    }

                    !canEditDraftLocked() || !_composerDraft.value.hydrated || currentDraftText != text -> {
                        ScheduledDraftCapture.Refused(R.string.scheduled_draft_changed)
                    }

                    isPhotoAlbumDraft(text) -> {
                        ScheduledDraftCapture.Refused(R.string.scheduled_photo_album_unsupported)
                    }

                    else -> {
                        ScheduledDraftCapture.Captured(ScheduledDraft(room, text, _composerDraft.value.revision))
                    }
                }
            }

        internal suspend fun scheduleDraft(
            capture: ScheduledDraft,
            enqueue: suspend (ComposerDraftEntity) -> Int?,
        ): Int? {
            val submission =
                when (val prepared = prepareDraftSubmission(capture.text, capture)) {
                    is DraftSubmissionOutcome.Prepared -> prepared.submission
                    DraftSubmissionOutcome.PersistenceFailed -> return R.string.scheduled_save_failed
                    else -> return R.string.scheduled_draft_changed
                }
            try {
                return withContext(NonCancellable) {
                    val error = enqueue(submission.persisted)
                    if (error == null) synchronized(draftStateLock) { consumeDraftSubmissionLocked(submission) }
                    error
                }
            } finally {
                releaseDraftSubmission(submission.snapshot)
            }
        }

        override fun onCleared() {
            releaseForeground()
            clearDccSendAttempt()
            invalidateAiDraftTransform()
        }

        internal fun stageDirectShareForSend(
            roomId: Long,
            text: String,
        ): Boolean =
            synchronized(draftStateLock) {
                if (!canAppendSharedLinksLocked(roomId) || currentDraftText.isNotEmpty() ||
                    currentReplyToEventId != null || inFlightDraftSubmissions.isNotEmpty()
                ) {
                    return@synchronized false
                }
                saveDraft(text)
                true
            }

        internal fun saveQuote(
            roomId: Long,
            previous: String,
            quoted: String,
        ): Boolean =
            synchronized(draftStateLock) {
                if (!canAppendSharedLinksLocked(roomId) || currentDraftText != previous ||
                    _composerDraft.value.submittingMessage || _composerDraft.value.submittingReply
                ) {
                    return@synchronized false
                }
                saveDraft(quoted)
                true
            }

        fun saveDraft(text: String) {
            synchronized(draftStateLock) {
                if (!canEditDraftLocked()) return
                draftTextEdited = true
                currentDraftText = text
                if (_composerDraft.value.submittingReply) {
                    currentReplyTo = null
                    currentReplyToEventId = null
                    replySenderNotInChannel.value = false
                }
                queueDraftPersistLocked(advanceDraftRevisionLocked())
            }
        }

        private fun hasForeground(): Boolean = visibleSession.value != null && foregroundBufferTracker.isOwner(foregroundOwner)

        private fun canEditDraftLocked(): Boolean = draftRestoreSession == null && (nextVisibleSession == 0L || hasForeground())

        private fun queueDraftPersistLocked(snapshot: DraftSnapshot): Boolean {
            val write = draftStore.beginWrite(snapshot.roomId, foregroundOwner)
            if (draftCommands.trySend(DraftCommand.Persist(snapshot, write)).isFailure) {
                draftStore.finishWrite(write)
                return false
            }
            latestQueuedDraftRevision = snapshot.revision
            return true
        }

        private suspend fun persistDraft(snapshot: DraftSnapshot): ComposerDraftEntity? = runCatching { draftStore.saveDraft(snapshot.roomId, snapshot.text, snapshot.replyToEventId) }.getOrNull()

        private suspend fun persistQueuedDraft(command: DraftCommand.Persist): ComposerDraftEntity? {
            try {
                val snapshot = command.snapshot
                val current =
                    synchronized(draftStateLock) {
                        snapshot.revision == latestQueuedDraftRevision &&
                            snapshot.text == currentDraftText && snapshot.replyToEventId == currentReplyToEventId
                    }
                return if (current) persistDraft(snapshot) else null
            } finally {
                draftStore.finishWrite(command.write)
            }
        }

        private suspend fun draftReply(draft: ComposerDraftEntity?): MessageEntity? = draft?.replyToEventId?.let { runCatching { messageRepository.byId(it) }.getOrNull() }

        private suspend fun restoreDraft(
            command: DraftCommand.Restore,
            lastSaved: Pair<Long, ComposerDraftEntity>?,
        ): Pair<Long, ComposerDraftEntity>? {
            if (visibleSession.value != command.session || !hasForeground()) return lastSaved
            val before = _composerDraft.value.revision
            val loaded = runCatching { draftStore.loadDraft(command.roomId, command.read) }.getOrNull()
            val reply = draftReply(loaded)
            currentCoroutineContext().ensureActive()
            return synchronized(draftStateLock) {
                if (visibleSession.value != command.session || !hasForeground()) return@synchronized lastSaved
                draftRestoreSession = null
                val unchanged = _composerDraft.value.revision == before
                val text = loaded?.text.orEmpty()
                val replyId = reply?.id ?: loaded?.replyToEventId
                if (unchanged && (currentDraftText != text || currentReplyToEventId != replyId || currentReplyTo != reply)) {
                    if (currentReplyToEventId != replyId) replySenderNotInChannel.value = false
                    currentDraftText = text
                    currentReplyToEventId = replyId
                    currentReplyTo = reply
                    advanceDraftRevisionLocked(hydrated = true)
                } else {
                    _composerDraft.value = _composerDraft.value.copy(hydrated = true)
                }
                if (unchanged) loaded?.let { _composerDraft.value.revision to it } else lastSaved
            }
        }

        private suspend fun runDraftWriter(initialDraftRead: ComposerDraftStore.DraftRead) {
            var lastSaved =
                withContext(NonCancellable) {
                    val loaded = runCatching { draftStore.loadDraft(operationalBufferId.value, initialDraftRead) }.getOrNull()
                    val loadedReply = draftReply(loaded)
                    val (initial, wasEdited) =
                        synchronized(draftStateLock) {
                            val wasEdited = draftTextEdited || draftReplyEdited
                            if (!draftTextEdited) currentDraftText = loaded?.text.orEmpty()
                            if (!draftReplyEdited) {
                                currentReplyToEventId = loadedReply?.id ?: loaded?.replyToEventId
                                currentReplyTo = loadedReply
                            }
                            val initial = advanceDraftRevisionLocked(hydrated = draftRestoreSession == null)
                            latestQueuedDraftRevision = initial.revision
                            initial to wasEdited
                        }
                    (if (wasEdited) persistDraft(initial) else loaded)?.let { initial.revision to it }
                }
            draftHydrated.complete(Unit)

            for (command in draftCommands) {
                when (command) {
                    is DraftCommand.Persist -> {
                        withContext(NonCancellable) {
                            val persisted = persistQueuedDraft(command)
                            if (persisted != null) lastSaved = command.snapshot.revision to persisted
                        }
                    }

                    is DraftCommand.Restore -> {
                        lastSaved = restoreDraft(command, lastSaved)
                    }

                    is DraftCommand.AppendSharedLinks -> {
                        withContext(NonCancellable) {
                            try {
                                command.result.complete(persistSharedLinks(command))
                            } finally {
                                draftStore.finishWrite(command.write)
                            }
                        }
                    }

                    is DraftCommand.PrepareSubmission -> {
                        try {
                            val unchanged =
                                synchronized(draftStateLock) {
                                    // The writer is FIFO. Persist the reserved revision before the
                                    // next edit, even if typing outran this command on Main.
                                    command.editorSend || _composerDraft.value.revision == command.snapshot.revision
                                }
                            val persisted =
                                if (unchanged) {
                                    val saved = lastSaved?.takeIf { it.first == command.snapshot.revision }?.second
                                    if (saved == null) {
                                        persistDraft(command.snapshot)?.also { lastSaved = command.snapshot.revision to it }
                                    } else {
                                        runCatching { saved.takeIf { draftStore.stillOwnsDraft(command.snapshot.roomId, it) } }.getOrNull()
                                    }
                                } else {
                                    null
                                }
                            command.result.complete(persisted)
                        } finally {
                            draftStore.finishWrite(command.write)
                        }
                    }

                    is DraftCommand.ClearSubmission -> {
                        withContext(NonCancellable) { clearPersistedSubmission(command) }
                    }
                }
            }
        }

        private suspend fun clearPersistedSubmission(command: DraftCommand.ClearSubmission) {
            runCatching { draftStore.clearIfUnchanged(command.persisted) }
            command.result.complete(Unit)
        }

        private fun advanceDraftRevisionLocked(hydrated: Boolean = _composerDraft.value.hydrated): DraftSnapshot {
            invalidateAiDraftLocked()
            val revision = ++nextDraftRevision
            _composerUpload.value?.let { completion ->
                val url = completion.imageReceipt?.first
                if (url != null && (completion.roomId != operationalBufferId.value || !currentDraftText.containsDraftUploadUrl(url))) {
                    _composerUpload.value = completion.copy(imageReceipt = null)
                }
            }
            val parent = currentReplyTo
            if (parent != null && parent !== _composerDraft.value.replyTo) primeReplyPreview(parent)
            _composerDraft.value = ComposerDraftState(currentDraftText, hydrated, revision, currentReplyTo)
            return DraftSnapshot(
                roomId = operationalBufferId.value,
                text = currentDraftText,
                replyToEventId = currentReplyToEventId,
                revision = revision,
            )
        }

        /**
         * Reserve the currently rendered draft before any persistence or wire work begins.
         *
         * The composer owns edits through [saveDraft]. Treating a stale callback's [raw] text as a
         * new edit used to recreate a draft just after an accepted send, which turned one rapid UI
         * activation into multiple real IRC messages.
         */
        private suspend fun prepareDraftSubmission(
            raw: String,
            scheduled: ScheduledDraft? = null,
            submitsReply: Boolean = false,
            editorSend: Boolean = false,
        ): DraftSubmissionOutcome {
            draftHydrated.await()
            val result = CompletableDeferred<ComposerDraftEntity?>()
            var duplicate = false
            val snapshot =
                synchronized(draftStateLock) {
                    if (!canEditDraftLocked() || currentDraftText != raw) return@synchronized null
                    if (scheduled != null &&
                        (
                            scheduled.room.id != operationalBufferId.value || scheduled.revision != _composerDraft.value.revision ||
                                currentReplyToEventId != null
                        )
                    ) {
                        return@synchronized null
                    }
                    val candidate =
                        DraftSnapshot(
                            roomId = operationalBufferId.value,
                            text = currentDraftText,
                            replyToEventId = currentReplyToEventId,
                            revision = _composerDraft.value.revision,
                        )
                    val key = DraftSubmissionKey(candidate.roomId, candidate.revision)
                    if (key in inFlightDraftSubmissions) {
                        duplicate = true
                        return@synchronized null
                    }
                    val write = draftStore.beginWrite(candidate.roomId, foregroundOwner)
                    val preparation = draftStore.beginWrite(candidate.roomId, foregroundOwner)
                    invalidateAiDraftLocked()
                    if (draftCommands.trySend(DraftCommand.PrepareSubmission(candidate, result, preparation, editorSend)).isFailure) {
                        draftStore.finishWrite(preparation)
                        draftStore.finishWrite(write)
                        return@synchronized null
                    }
                    inFlightDraftSubmissions[key] = write
                    if (submitsReply) {
                        _composerDraft.value =
                            _composerDraft.value.copy(
                                submittingReply = candidate.replyToEventId != null,
                                submittingMessage = true,
                                errorRes = null,
                            )
                    }
                    candidate
                } ?: return if (duplicate) DraftSubmissionOutcome.Duplicate else DraftSubmissionOutcome.Stale
            return try {
                val persisted = result.await()
                if (persisted == null) {
                    releaseDraftSubmission(snapshot)
                    DraftSubmissionOutcome.PersistenceFailed
                } else {
                    DraftSubmissionOutcome.Prepared(PreparedDraftSubmission(snapshot, persisted))
                }
            } catch (cancelled: CancellationException) {
                releaseDraftSubmission(snapshot)
                throw cancelled
            }
        }

        /**
         * Reserve the rendered draft for a send, or report the refusal. Returns null when the caller
         * must abandon the submission, having already restored the composer and told the reader why.
         *
         * The composer empties on the tap frame rather than waiting for the durable clear, so a
         * refusal that leaves the text only in this ViewModel would look like the message vanished.
         */
        private suspend fun reserveDraftForSend(
            raw: String,
            submitsReply: Boolean = false,
            editorSend: Boolean = false,
        ): PreparedDraftSubmission? =
            when (val outcome = prepareDraftSubmission(raw, submitsReply = submitsReply, editorSend = editorSend)) {
                is DraftSubmissionOutcome.Prepared -> {
                    outcome.submission
                }

                // The first tap owns this revision and is already on the wire; restoring the text here
                // would undo the clear that send is about to earn.
                DraftSubmissionOutcome.Duplicate -> {
                    null
                }

                DraftSubmissionOutcome.Stale -> {
                    republishDraft()
                    uiEventQueue.enqueue(ChatUiEvent.SendDropped)
                    null
                }

                DraftSubmissionOutcome.PersistenceFailed -> {
                    republishDraft(if (editorSend) R.string.chat_send_rejected else null)
                    if (!editorSend) uiEventQueue.enqueue(ChatUiEvent.SendRejected)
                    null
                }
            }

        /**
         * Re-publish the retained draft under a fresh revision so the composer restores text it
         * optimistically cleared. The value is unchanged; only the revision the screen keys on moves.
         */
        private fun republishDraft(errorRes: Int? = null) {
            synchronized(draftStateLock) {
                if (!canEditDraftLocked()) return
                advanceDraftRevisionLocked()
                if (errorRes != null) _composerDraft.value = _composerDraft.value.copy(errorRes = errorRes)
            }
        }

        private fun releaseDraftSubmission(snapshot: DraftSnapshot) {
            synchronized(draftStateLock) {
                inFlightDraftSubmissions.remove(DraftSubmissionKey(snapshot.roomId, snapshot.revision))?.let(draftStore::finishWrite)
                val draft = _composerDraft.value
                if (draft.submittingMessage && draft.revision == snapshot.revision) {
                    _composerDraft.value = draft.copy(submittingMessage = false, submittingReply = false)
                }
            }
        }

        private suspend fun clearDraftSubmission(submission: PreparedDraftSubmission) {
            val result = CompletableDeferred<Unit>()
            val command = DraftCommand.ClearSubmission(submission.persisted, result)
            val queued =
                synchronized(draftStateLock) {
                    consumeDraftSubmissionLocked(submission)
                    draftCommands.trySend(command).isSuccess
                }
            withContext(NonCancellable) {
                if (queued) {
                    // A suspended writer can be canceled after channel handoff but before processing the clear.
                    select<Unit> {
                        result.onAwait { }
                        checkNotNull(draftWriter).onJoin { if (!result.isCompleted) clearPersistedSubmission(command) }
                    }
                } else {
                    clearPersistedSubmission(command)
                }
            }
            currentCoroutineContext().ensureActive()
        }

        private fun consumeDraftSubmissionLocked(submission: PreparedDraftSubmission) {
            if (_composerDraft.value.revision == submission.snapshot.revision) {
                currentDraftText = ""
                currentReplyToEventId = null
                currentReplyTo = null
                replySenderNotInChannel.value = false
                advanceDraftRevisionLocked()
            }
        }

        // --- search deep-jump ---

        private val jumpMsgid: String? = route.jumpToMsgid
        private val jumpTime: Long = route.jumpToTime
        private val jumpEventId: Long? = route.jumpToEventId

        private data class RetainedJump(
            val roomId: Long,
            val occurrence: ConversationLinkOccurrence? = null,
            val day: LongRange? = null,
            val returning: ChatReturnAnchor? = null,
        ) {
            var eventId: Long? = occurrence?.eventId ?: returning?.eventId
        }

        private class JumpRequest(
            val token: Long,
            val msgid: String?,
            val time: Long,
            val eventId: Long?,
            val settlesEntryPosition: Boolean,
            val retained: RetainedJump? = null,
            var origin: ChatReturnAnchor? = null,
        ) {
            var reresolveUsed: Boolean = false
        }

        private val returns = ArrayDeque<ChatReturnAnchor>()
        private val returnHead = MutableStateFlow<ChatReturnAnchor?>(null)

        private fun popReturn() {
            returns.removeLast()
            returnHead.value = returns.lastOrNull()
        }

        // Observe only the exposed crumb while the chat is visible. The event-only query follows
        // canonical coalescence but never falls back to another line at the same timestamp.
        internal val returnAnchor: Flow<ChatReturnAnchor?> =
            returnHead
                .flatMapLatest { anchor ->
                    if (anchor == null) return@flatMapLatest flowOf(null)
                    combine(
                        conversationLinkContext(),
                        messageRepository.observeReplyTarget(anchor.roomId, anchor.eventId, null).distinctUntilChanged(),
                    ) { context, row ->
                        if (returnHead.value != anchor) return@combine null
                        if (context.roomId != anchor.roomId) {
                            returns.clear()
                            returnHead.value = null
                            return@combine null
                        }
                        if (row == null || row.bufferId != anchor.roomId || row.kind == MessageKind.REDACTED ||
                            !MessageVisibilityPolicy(context.spec, context.rules, context.networkId).anchor(row)
                        ) {
                            popReturn()
                            return@combine null
                        }
                        if (row.id != anchor.eventId) {
                            val canonical = anchor.copy(eventId = row.id)
                            returns[returns.lastIndex] = canonical
                            returnHead.value = canonical
                            return@combine canonical
                        }
                        anchor
                    }
                }.distinctUntilChanged()

        internal fun returnToPosition(anchor: ChatReturnAnchor) {
            if (activeJumpRequest != null || returnHead.value != anchor || buffer.value?.conversationLinkRoom() != anchor.roomId) return
            popReturn()
            startRetainedJump(RetainedJump(anchor.roomId, returning = anchor))
        }

        internal fun attachSearchOrigin(origin: ChatReturnAnchor) {
            val request = activeJumpRequest ?: return
            if (request.settlesEntryPosition && jumpEventId != null && request.eventId == jumpEventId && origin.roomId == bufferId) {
                request.origin = origin
            }
        }

        private var nextJumpToken = 0L

        @Volatile
        private var activeJumpRequest: JumpRequest? =
            if (
                jumpTime > 0 || jumpEventId != null || jumpMsgid != null
            ) {
                JumpRequest(++nextJumpToken, jumpMsgid, jumpTime, jumpEventId, settlesEntryPosition = true)
            } else {
                null
            }
        private var jumpResolveJob: Job? = null

        val hasPendingJump: Boolean
            get() = activeJumpRequest != null

        private val retainedLinkOwnsPosition: Boolean
            get() = activeJumpRequest?.retained != null

        private suspend fun jumpPosition(
            targetBufferId: Long,
            serverTime: Long,
            id: Long,
        ): ChatPositionTarget {
            var spec = filterSpecs.first()
            val row = if (id != Long.MAX_VALUE) messageRepository.byId(id) else null
            if (row != null && !spec.revealHiddenFools && spec.hasFools) {
                val networkId = bufferRepository.observeBuffer(row.bufferId).first()?.networkId
                val rules =
                    networkId?.let {
                        val live =
                            if (connectionManager.connectionActivity.value.states[it] is IrcClientState.Ready) {
                                connectionManager.clientFor(it)?.isupport?.identityRules
                            } else {
                                null
                            }
                        live ?: networkIdentityDao.byNetwork(it)?.identityRules
                    } ?: IrcIdentityRules()
                if (MessageVisibilityPolicy(spec, rules, networkId).foolPreferences(row)?.visibility == FoolsMode.HIDE) {
                    _hiddenFoolsRevealed.value = true
                    spec = filterSpecs.first { it.revealHiddenFools }
                }
            }
            return ChatPositionTarget(
                index = messageRepository.countNewerThan(targetBufferId, serverTime, id, spec),
                requiredVisibilitySpec = spec,
            )
        }

        /**
         * CHATHISTORY AROUND fetch used by [ChatJumpResolver] when a msgid target is not yet local.
         *
         * Routed through [HistoryPageLoader] like every other history request: it shares the per-network
         * wire gate (so a jump cannot race a catch-up page into the same timeline), coalesces with a
         * concurrent jump to the same message, applies the msgid→timestamp fallback, and persists
         * through the sole IRC→Room writer. A failure of any kind is reported to the resolver as "not
         * fetched" so the jump resolves NotFound instead of stalling the entry gate.
         */
        private val resolver =
            ChatJumpResolver(
                messages = messageRepository,
                fetchAround = fetch@{ name, msgid, timeMs, limit ->
                    val buffer = state.value.buffer ?: bufferRepository.observeBuffer(bufferId).firstOrNull() ?: return@fetch false
                    val networkId = buffer.networkId
                    val client = connectionManager.clientFor(networkId) ?: return@fetch false
                    try {
                        historyPageLoader.loadAround(
                            networkId = networkId,
                            roomId = buffer.id,
                            target = name,
                            msgid = msgid,
                            timeMs = timeMs,
                            limit = limit,
                            source = client.historySource(),
                        ) is HistoryPageLoader.PageResult.Loaded
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                },
                countNewer = ::jumpPosition,
            )

        private val _jumpTarget = MutableStateFlow<ChatPositionTarget?>(null)

        /** Identity-bearing target; the screen acknowledges it only after placeholder validation. */
        val jumpTarget: StateFlow<ChatPositionTarget?> = _jumpTarget.asStateFlow()

        // Normal channel entry is also a one-shot position operation. Unlike a search deep-link it
        // has no highlight, but it must settle before read state can advance.
        private val _initialTarget = MutableStateFlow<ChatPositionTarget?>(null)
        val initialTarget: StateFlow<ChatPositionTarget?> = _initialTarget.asStateFlow()

        // While the post-catch-up correction may still move a settled bottom entry that froze no
        // divider, viewport mark-read must wait: settled-at-bottom acknowledgement would consume the
        // arriving backlog before the correction re-resolves it, leaving the correction nothing unread
        // to reveal AND erasing the divider for the next visit. Bounded: the repair's catch-up wait is
        // capped at ENTRY_HISTORY_READY_TIMEOUT_MS, and a republished correction releases the hold as
        // soon as the screen consumes its target (placed, given up, or overridden by the reader).
        private val _viewportReadHold = MutableStateFlow(false)

        /** True while [armPostCatchUpEntryRepair] may still move a settled bottom entry. */
        val viewportReadHold: StateFlow<Boolean> = _viewportReadHold.asStateFlow()

        // One-shot entry positioning as a single sealed state. Pending gates read-state advancement;
        // Settled releases it; Unresolved keeps the gate (messageUnavailable => explicit jump failure).
        // Restored bit-identically from the same three SavedState keys the latches used (settled wins).
        private val _entryState =
            MutableStateFlow(
                restoredEntryPositionState(
                    settled = savedStateHandle.get<Boolean>(ENTRY_POSITION_SETTLED_KEY) == true,
                    unresolved = savedStateHandle.get<Boolean>(ENTRY_POSITION_UNRESOLVED_KEY) == true,
                    messageUnavailable = savedStateHandle.get<Boolean>(ENTRY_MESSAGE_UNAVAILABLE_KEY) == true,
                ),
            )

        /** One-shot entry/deep-link positioning state; read gating derives from it. */
        val entryState: StateFlow<EntryPositionState> = _entryState.asStateFlow()
        private val _entryPreparationReady = MutableStateFlow(false)
        val entryPreparationReady: StateFlow<Boolean> = _entryPreparationReady.asStateFlow()
        private val _entryPositionIntent = MutableStateFlow(0L)
        val entryPositionIntent: StateFlow<Long> = _entryPositionIntent.asStateFlow()
        private val _entryFallbackLatched = MutableStateFlow(savedStateHandle.get<Boolean>(ENTRY_FALLBACK_KEY) == true)
        val entryFallbackLatched: StateFlow<Boolean> = _entryFallbackLatched.asStateFlow()

        fun canAdoptRetainedFallback(intent: Long): Boolean = !routeHasDeepJump && activeJumpRequest == null && _entryPositionIntent.value == intent

        /** A freshly certified, measured position wins over this visit's late automatic target. */
        fun adoptRetainedFallback(
            position: ChatScrollPosition,
            intent: Long,
        ): Boolean {
            if (!canAdoptRetainedFallback(intent)) return false
            _entryPositionIntent.update { it + 1 }
            _entryFallbackLatched.value = true
            savedStateHandle[ENTRY_FALLBACK_KEY] = true
            timelineInteracted = true
            _initialTarget.value = null
            saveScrollPosition(position)
            viewportRefreshAnchor.value = ViewportRefreshAnchor.Parked(position.rowId)
            if (_entryPreparationReady.value) transitionEntry(EntryPositionState.Settled)
            return true
        }

        // Started here, not in the first init block: viewModelScope dispatches on Main.immediate, so the
        // collector runs eagerly and would read `entryState` before this line initialized it.
        init {
            runHistoryGapFills()
        }

        // Re-resolve is allowed exactly once per normal-entry target; explicit jump requests carry
        // their own guard so a superseded request cannot spend the newer request's retry.
        private var initialReresolveUsed = false

        // Set the moment the reader takes the viewport over: a drag or fling on the timeline, the newest
        // FAB, a send, or an explicit jump. [armPostCatchUpEntryRepair] is its only reader — a position
        // the reader is driving themselves is no longer entry's to correct.
        @Volatile
        private var timelineInteracted = _entryFallbackLatched.value

        /** The timeline reported a user-driven scroll (as opposed to a programmatic one). */
        fun onTimelineInteraction() {
            timelineInteracted = true
            _entryPositionIntent.update { it + 1 }
        }

        init {
            val hasDeepJump = routeHasDeepJump
            // `jump_consumed` only prevents duplicate work after a completed jump. If Android kills
            // the process while the first resolve/scroll is in flight, the restored handle has it set
            // but neither terminal entry-position state; re-publish the target/failure for the new UI.
            if (needsDeepJumpResolution(
                    hasDeepJump = hasDeepJump,
                    jumpConsumed = savedStateHandle.get<Boolean>(JUMP_CONSUMED_KEY) == true,
                    entryState = _entryState.value,
                )
            ) {
                savedStateHandle[JUMP_CONSUMED_KEY] = true
                resolveJump()
            }
            // Normal entry, on the first buffer emission: freeze the visit's divider boundary
            // ([freezeUnreadEntrySnapshot]) and publish the one-shot entry target, both
            // from ONE at-rest resolution shared with the Pager key.
            AutoFollowTrace.record("entry_init_launch", bufferId)
            viewModelScope.launch {
                AutoFollowTrace.record("entry_init_start", bufferId)
                val initialIntent = _entryPositionIntent.value
                // A restored visit already positioned itself in a previous process; only a fresh one may
                // still be corrected below.
                val freshVisit = _entryState.value is EntryPositionState.Pending
                val initialEntryBuffer = bufferRepository.buffer(bufferId)
                val entrySpec = settingsRepository.settings.first().chatVisibility(initialEntryBuffer)
                AutoFollowTrace.record("entry_init_inputs", bufferId) {
                    "canonical=${initialEntryBuffer?.id} presence=${entrySpec.presenceMode} " +
                        "deepJump=$hasDeepJump fresh=$freshVisit"
                }
                // The room this open may position in: a deep link owns its own destination, and a SERVER
                // buffer has no read-marker entry to resolve.
                val entryRoom =
                    initialEntryBuffer
                        ?.takeIf { !hasDeepJump && it.type != BufferType.SERVER }
                // Whether the network was still catching up AT ENTRY. Entry itself never waits on that
                // (see below), but a room entered mid-catch-up is owed exactly one correction once the
                // catch-up lands and the anchors it resolves may have moved older.
                val catchUpPending =
                    entryRoom != null &&
                        !entryHistoryReady(
                            connectionManager.connectionActivity.value,
                            entryRoom.networkId,
                        )
                // The SAME at-rest resolution the Pager key was built from, so entry lands on the row the
                // generation is already keyed at. Entry does NOT wait for history catch-up to publish it:
                // `historyCatchUpPending` is held across catch-up's whole retry loop (exponential backoff
                // up to 30s per attempt), and while entry stayed pending the screen kept its entire follow
                // machinery disarmed — no auto-follow at the live bottom, no newest FAB, no read-marker
                // advancement — captured live as a 42-second dead window on a room whose divider was
                // sitting in the store the whole time.
                var anchors = entryAnchors(entrySpec)
                val enteredFromAtRest = anchors.hasDurableContent
                if (entryRoom != null && !enteredFromAtRest) {
                    // The one case that still waits: no stored anchor, no saved viewport, not one
                    // retained row, so there is genuinely nothing to position in and the reader is
                    // looking at the empty-timeline spinner either way. Bounded for the same reason as
                    // before — a struggling catch-up must not own the screen for its whole retry loop —
                    // and the fallback is the already-shipped offline entry behavior, not a new mode.
                    withTimeoutOrNull(ENTRY_HISTORY_READY_TIMEOUT_MS) {
                        connectionManager.connectionActivity.first { activity ->
                            entryHistoryReady(activity, entryRoom.networkId)
                        }
                    }
                    anchors = resolveEntryAnchors(entrySpec, discardUnresolvedSaved = true)
                }
                val readRoom = anchors.room
                val readMarker = anchors.readMarker
                entryReadBoundary = if (readRoom != null && readMarker != null) readRoom.id to readMarker else null
                freezeUnreadEntrySnapshot(readUnreadEntrySnapshot(anchors, entrySpec))
                if (!hasDeepJump && !_entryFallbackLatched.value && !retainedLinkOwnsPosition &&
                    initialIntent == _entryPositionIntent.value && _entryState.value !is EntryPositionState.Settled
                ) {
                    _initialTarget.value = anchors.target
                } else if (_entryFallbackLatched.value) {
                    transitionEntry(EntryPositionState.Settled)
                }
                // The wait path already resolved against caught-up data (or against an expired bound),
                // so only an at-rest entry can still be owed a correction.
                if (entryRoom != null && freshVisit && catchUpPending && enteredFromAtRest) {
                    armPostCatchUpEntryRepair(entryRoom.networkId, entrySpec, anchors)
                }
                _entryPreparationReady.value = true
                AutoFollowTrace.record("entry_init_end", bufferId) {
                    "canonical=${anchors.room?.id} index=${anchors.target.index} key=${anchors.pagingKey} atRest=$enteredFromAtRest"
                }
            }
            viewModelScope.launch {
                visibilityReader.observeEventRedirects().collect {
                    restoreRedirectedViewport(filterSpec.value)
                }
            }
        }

        /**
         * Read the visit's "New messages" divider boundary from [anchors] without publishing it.
         *
         * The boundary is anchored to the first message from SOMEONE ELSE past the marker (minus 1, so
         * the existing `> marker` divider/badge comparisons land on that message): your own sent messages
         * must never trip the divider or the scroll-down badge, since you have read what you just sent.
         * Null (no real marker, or nothing unread from others) hides both.
         *
         * It uses the SAME `firstUnread` the entry target was resolved from, so the divider and the row
         * entry lands on name one row by construction.
         * Counts use that same entry spec and canonical room, without awaiting the whole chat list.
         *
         * Frozen once per VISIT. A restored snapshot already IS this visit's boundary; re-deriving it
         * would place the divider at what is unread NOW rather than on entry, which is exactly what
         * freezing exists to prevent. [armPostCatchUpEntryRepair] is the single exception and it is not
         * a re-derivation of a settled boundary: it refines a boundary this same visit froze from
         * not-yet-caught-up data, only while the reader has not touched the viewport, and at most once.
         */
        private suspend fun readUnreadEntrySnapshot(
            anchors: EntryAnchors,
            spec: MessageVisibilitySpec,
        ): UnreadEntrySnapshot? {
            if (unreadEntrySnapshotRestored) return _unreadEntrySnapshot.value
            val frozen =
                anchors.firstUnread?.let { first ->
                    val unreadRow =
                        anchors.room?.let { room ->
                            AutoFollowTrace.record("entry_unread_metadata_start", bufferId) { "canonical=${room.id}" }
                            withContext(Dispatchers.IO) { visibilityReader.chatListRow(room.id, spec) }.also {
                                AutoFollowTrace.record("entry_unread_metadata_end", bufferId) {
                                    "canonical=${room.id} unreadCount=${it?.unreadCount} incomplete=${it?.unreadCountIncomplete}"
                                }
                            }
                        }
                    UnreadEntrySnapshot(
                        marker = TimelineAnchor(first.serverTime, first.eventId - 1L, first.timelineOrder),
                        loadedCount = (unreadRow?.unreadCount ?: 1).coerceAtLeast(1),
                        // Gap-derived only. The window-bounds disjunct that used to sit here is now always
                        // false (Recent no longer passes a lower boundary), and it was always the weaker of
                        // the two: `unreadCountIncomplete` is computed in SQL from the room's stored gaps
                        // against its read marker, so it states "some unread history is missing" directly
                        // instead of inferring it from a clamp.
                        lowerBound = unreadRow?.unreadCountIncomplete == true,
                    )
                }
            return frozen
        }

        private fun freezeUnreadEntrySnapshot(snapshot: UnreadEntrySnapshot?) {
            if (unreadEntrySnapshotRestored) return
            _unreadEntrySnapshot.value = snapshot
            persistUnreadEntrySnapshot(snapshot)
        }

        /**
         * The one bounded correction owed to a room that was entered while its network was still
         * catching up.
         *
         * Entry is published from at-rest data immediately, which is right — the anchors that decide it
         * are durable columns on the buffer, and a room with content can always be placed. What catch-up
         * can still change is which row those anchors name, and how deep it sits, so the correction
         * re-resolves once when catch-up clears (or when its own bound expires, in which case the
         * at-rest entry stands) and republishes only if the anchor actually moved. `jumpThreshold` in
         * the paging config turns a far correction into a Pager jump rather than a scroll through
         * history.
         *
         * It corrects a placement in progress or a bottom entry that produced no outcome, never an
         * outcome the reader has seen:
         *
         *  * Entry may still be [EntryPositionState.Pending] — the screen has not finished placing the
         *    at-rest target — or it settled a [nullDividerBottomEntry]: the live bottom with the divider
         *    frozen as ABSENT, which settles in milliseconds and shows nothing a correction could yank.
         *    A placed divider, by contrast, is an outcome the reader has already seen: moving it then is
         *    the yank the frozen boundary exists to prevent, and it would also let arriving history (a
         *    gap fill across the catch-up seam, say) redraw a divider that is by contract frozen for the
         *    visit — so the settled path additionally requires the frozen snapshot to be null and this
         *    visit's boundary to be its own (not restored from a previous process).
         *  * The reader must not have touched the viewport: a drag, fling, send, FAB or explicit jump
         *    retires the correction, after which read-marker correctness converges through ordinary
         *    marker advancement instead.
         *
         * While a null-divider bottom entry is correctable, viewport mark-read is held ([viewportReadHold]):
         * that entry settles at the effective bottom, and acknowledging the backlog as it arrives would
         * both strip the correction of anything unread to land on and advance the marker over rows the
         * reader never saw. The hold is bounded — the catch-up wait expires with the same
         * [ENTRY_HISTORY_READY_TIMEOUT_MS] bound that retires the correction, and a republished target
         * releases it the moment the screen consumes it.
         */
        private fun armPostCatchUpEntryRepair(
            networkId: Long,
            spec: MessageVisibilitySpec,
            entered: EntryAnchors,
        ) = viewModelScope.launch {
            if (!entryCorrectable(entered)) return@launch
            val holdsViewportRead = nullDividerBottomEntry(entered.firstUnread, entered.target)
            if (holdsViewportRead) _viewportReadHold.value = true
            try {
                withTimeoutOrNull(ENTRY_HISTORY_READY_TIMEOUT_MS) {
                    connectionManager.connectionActivity.first { entryHistoryReady(it, networkId) }
                } ?: return@launch
                if (!entryCorrectable(entered)) return@launch
                val repaired = resolveEntryAnchors(spec, discardUnresolvedSaved = true)
                if (!entryAnchorMoved(entered.target, repaired.target)) return@launch
                // A settled bottom entry is owed only the divider it could not resolve at rest: catch-up
                // that landed nothing unread (self echoes, presence, read history) must not move an
                // outcome already on screen just because the marker's depth changed.
                if (_entryState.value !is EntryPositionState.Pending && repaired.firstUnread == null) {
                    return@launch
                }
                // Re-checked after the queries: the screen may have placed the entered target, or the
                // reader taken the viewport over, while they ran.
                if (!entryCorrectable(entered)) return@launch
                val correctionIntent = _entryPositionIntent.value
                val mayCorrectSettled =
                    !unreadEntrySnapshotRestored && _unreadEntrySnapshot.value == null &&
                        nullDividerBottomEntry(entered.firstUnread, entered.target)
                val frozen = readUnreadEntrySnapshot(repaired, spec)
                // Acquiring metadata must not change eligibility itself or overwrite a divider that
                // the screen settled during the IO suspension. Publish both outcomes only afterward.
                if (correctionIntent != _entryPositionIntent.value || _entryFallbackLatched.value || timelineInteracted ||
                    (_entryState.value !is EntryPositionState.Pending && !mayCorrectSettled)
                ) {
                    return@launch
                }
                freezeUnreadEntrySnapshot(frozen)
                // The screen may already have settled the entered position, so force a distinct emission —
                // as [restoreRedirectedViewport] does — and give the correction its own one-shot index
                // repair budget.
                initialReresolveUsed = false
                _initialTarget.value = null
                _initialTarget.value = repaired.target
                // Releasing on publish would let a still-bottom viewport acknowledge the backlog in the
                // frames before the corrected position lands; wait for placement or an explicit override.
                if (holdsViewportRead) _initialTarget.first { it == null }
            } finally {
                if (holdsViewportRead) _viewportReadHold.value = false
            }
        }

        /** The entry placement is still in flight and still ours; see [armPostCatchUpEntryRepair]. */
        private fun entryCorrectable(entered: EntryAnchors): Boolean =
            !timelineInteracted && (
                _entryState.value is EntryPositionState.Pending ||
                    (
                        !unreadEntrySnapshotRestored &&
                            _unreadEntrySnapshot.value == null &&
                            nullDividerBottomEntry(entered.firstUnread, entered.target)
                    )
            )

        /**
         * Position the viewport on the oldest unread message (the first unseen row) so it tops the
         * window and the remaining unread continues below it. Falls back to the read marker itself when
         * every unread row is filtered out (fools/self), so entry still sits at last-read.
         */
        private suspend fun readMarkerEntryTarget(
            anchor: TimelineAnchor,
            spec: MessageVisibilitySpec,
            requireExactIdentity: Boolean,
        ): ChatPositionTarget {
            val index = messageRepository.countNewerThan(bufferId, anchor.serverTime, anchor.eventId, spec)
            // A deep anchor (past the default newest load) is materialized by the Pager's initialKey:
            // the messages flow resolves the same anchor via entryPagingKey BEFORE the first
            // generation, so this target only needs the index. See entryPagingKey.
            // forceScrollOnEntry: retained list state sits at the newest row on entry, so the gate must
            // still scroll to the (typically non-zero) anchor index instead of treating it as a no-op.
            // placeAtTop: ChatScreen realizes the top placement (off-screen load + measured snap) so the
            // first unread tops the viewport rather than sitting at the bottom edge under read history.
            val row = if (requireExactIdentity) messageRepository.byId(anchor.eventId) else null
            return ChatPositionTarget(
                index = index,
                expectedEventId = row?.id,
                expectedMsgid = row?.msgid,
                serverTime = anchor.serverTime,
                forceScrollOnEntry = true,
                placeAtTop = true,
            )
        }

        /**
         * The viewport this room was last left at, re-resolved against the live timeline.
         *
         * [discardUnresolved] forgets a saved position whose anchor no longer resolves, which is right
         * for the one-shot entry decision (the row is gone and nothing will bring it back) and wrong for
         * the Pager key, which is computed before catch-up has finished writing: there, "cannot resolve"
         * usually means "not stored yet".
         */
        private suspend fun restoredScrollPosition(
            roomId: Long,
            spec: MessageVisibilitySpec,
            discardUnresolved: Boolean = true,
        ): ChatPositionTarget? {
            val saved =
                scrollPositionStore.get(roomId)
                    ?: bufferId.takeIf { it != roomId }?.let(scrollPositionStore::get)
                    ?: return null
            val target = resolveScrollPosition(saved, spec)
            if (target == null && discardUnresolved) scrollPositionStore.remove(roomId)
            return target
        }

        private suspend fun resolveScrollPosition(
            saved: ChatScrollPosition,
            spec: MessageVisibilitySpec,
        ): ChatPositionTarget? {
            val anchor =
                visibilityReader.resolveSavedAnchor(
                    bufferId = bufferId,
                    msgid = saved.msgid,
                    serverTime = saved.serverTime,
                    id = saved.rowId,
                    spec = spec,
                ) ?: return null
            val index =
                visibilityReader.countTimelineNewer(
                    bufferId,
                    TimelineAnchor(anchor.serverTime, anchor.id, anchor.timelineOrder),
                    spec,
                )
            val canonicalSavedId = visibilityReader.resolveCanonicalEventId(saved.rowId)
            return ChatPositionTarget(
                index = index,
                offset = saved.offset.takeIf { anchor.id == canonicalSavedId } ?: 0,
                expectedEventId = anchor.id,
                expectedMsgid = anchor.msgid,
                serverTime = anchor.serverTime,
                fromSavedPosition = true,
            )
        }

        /** A covered back-stack visit restores its own anchor, not a newer visit's room-wide park. */
        private suspend fun restoredVisitPosition(spec: MessageVisibilitySpec): ChatPositionTarget {
            val kind = savedStateHandle.get<String>(VISIT_VIEWPORT_KIND_KEY)
            if (kind == "bottom") return ChatPositionTarget(index = 0)
            val saved = storedVisitViewport()
            return withContext(Dispatchers.IO) {
                saved?.let { resolveScrollPosition(it, spec) }
                    ?: resolveEntryAnchors(spec, discardUnresolvedSaved = false).target
            }
        }

        private fun storedVisitViewport(): ChatScrollPosition? =
            savedStateHandle
                .get<Long>(VISIT_VIEWPORT_ROW_KEY)
                ?.takeIf {
                    savedStateHandle.get<String>(VISIT_VIEWPORT_KIND_KEY) != null
                }?.let {
                    ChatScrollPosition(
                        index = savedStateHandle.get<Int>(VISIT_VIEWPORT_INDEX_KEY) ?: 0,
                        offset = savedStateHandle.get<Int>(VISIT_VIEWPORT_OFFSET_KEY) ?: 0,
                        msgid = savedStateHandle[VISIT_VIEWPORT_MSGID_KEY],
                        serverTime = savedStateHandle.get<Long>(VISIT_VIEWPORT_TIME_KEY) ?: 0L,
                        rowId = it,
                    )
                }

        /** Re-anchor an already-open viewport when coalescence replaces and retimestamps its row. */
        private suspend fun restoreRedirectedViewport(spec: MessageVisibilitySpec) {
            if (retainedLinkOwnsPosition) return
            if (_entryState.value !is EntryPositionState.Settled && !_entryFallbackLatched.value) return
            val session = visibleSession.value
            val intent = _entryPositionIntent.value
            if (savedStateHandle.get<String>(VISIT_VIEWPORT_KIND_KEY) == "bottom") return
            val roomId = operationalBufferId.value
            val ownViewport = storedVisitViewport()
            val saved =
                ownViewport ?: scrollPositionStore.get(roomId)
                    ?: bufferId.takeIf { it != roomId }?.let(scrollPositionStore::get)
                    ?: return
            val canonicalSavedId = visibilityReader.resolveCanonicalEventId(saved.rowId)
            if (canonicalSavedId == saved.rowId) return
            val anchor =
                visibilityReader.resolveSavedAnchor(
                    bufferId = bufferId,
                    msgid = saved.msgid,
                    serverTime = saved.serverTime,
                    id = saved.rowId,
                    spec = spec,
                ) ?: return
            if (anchor.id != canonicalSavedId) return
            val index =
                visibilityReader.countTimelineNewer(
                    bufferId,
                    TimelineAnchor(anchor.serverTime, anchor.id, anchor.timelineOrder),
                    spec,
                )
            if (intent != _entryPositionIntent.value || (ownViewport != null && storedVisitViewport() != ownViewport)) return
            val shared = scrollPositionStore.get(roomId) ?: bufferId.takeIf { it != roomId }?.let(scrollPositionStore::get)
            val currentVisit = session != null && visibleSession.value == session && operationalBufferId.value == roomId
            if (ownViewport == null && (!currentVisit || shared != saved)) return
            val redirected = saved.copy(index = index, msgid = anchor.msgid, serverTime = anchor.serverTime, rowId = anchor.id)
            rememberVisitViewport(redirected)
            if (currentVisit && shared == saved) scrollPositionStore.put(roomId, redirected)
            initialReresolveUsed = false
            _initialTarget.value =
                ChatPositionTarget(
                    index = index,
                    offset = saved.offset,
                    expectedEventId = anchor.id,
                    expectedMsgid = anchor.msgid,
                    serverTime = anchor.serverTime,
                    fromSavedPosition = true,
                )
        }

        private fun resolveJump() {
            val request = activeJumpRequest ?: return
            jumpResolveJob?.cancel()
            // The buffer name (chathistory target) may not be in `state` yet on first composition;
            // read it directly from the repo so the AROUND fallback has a target.
            jumpResolveJob =
                viewModelScope.launch {
                    val name = bufferRepository.observeBuffer(bufferId).firstOrNull()?.ircTarget
                    publishResolve(name, request)
                }
        }

        private suspend fun publishResolve(
            name: String?,
            request: JumpRequest,
        ) {
            if (activeJumpRequest?.token != request.token) return
            request.retained?.let {
                publishRetainedJump(request, it)
                return
            }
            when (
                val r =
                    resolver.resolve(
                        bufferId,
                        request.msgid,
                        request.time,
                        name,
                        eventId = request.eventId,
                    )
            ) {
                is ChatJumpResolver.Result.Resolved -> {
                    if (activeJumpRequest?.token != request.token) return
                    // A deep jump is a GLOBAL index into the one unbounded timeline. The resolver
                    // already counted it that way, so nothing is recomputed here: the Pager generation
                    // the screen is holding is the generation that owns this index, and the screen
                    // reaches the row by requesting the placeholder at it. Rebuilding a narrow window
                    // around the target is what used to make its index 0 something other than the room's
                    // newest row, which is precisely what the viewport mark-read gate must never see.
                    val target = r.target
                    // Force a distinct emission so the screen's LaunchedEffect(jumpTarget) always
                    // re-runs, even when the re-resolved index equals the previous one.
                    _jumpTarget.value = null
                    _jumpTarget.value = target.copy(requestToken = request.token)
                }

                ChatJumpResolver.Result.NotFound -> {
                    if (activeJumpRequest?.token != request.token) return
                    _jumpTarget.value = null
                    failActiveJump(request)
                }
            }
        }

        /** Commit an origin only after the current request actually landed on an exact target. */
        internal fun onJumpHandled(
            token: Long,
            landed: ChatReturnAnchor? = null,
        ) {
            val request = activeJumpRequest?.takeIf { it.token == token } ?: return
            val origin = request.origin
            val target = _jumpTarget.value
            if (origin != null && origin != landed && origin.roomId == buffer.value?.conversationLinkRoom() &&
                target?.expectedEventId != null && (origin.eventId != target.expectedEventId || origin.offset != target.offset) &&
                returns.lastOrNull() != origin
            ) {
                if (returns.size == MAX_JUMP_RETURNS) returns.removeFirst()
                returns.addLast(origin)
                returnHead.value = origin
            }
            val settlesEntryPosition = request.settlesEntryPosition
            jumpResolveJob?.cancel()
            jumpResolveJob = null
            activeJumpRequest = null
            _jumpTarget.value = null
            if (settlesEntryPosition) transitionEntry(EntryPositionState.Settled)
        }

        /** The screen completed its one-shot normal-entry positioning. */
        fun onInitialPositionHandled() {
            if (retainedLinkOwnsPosition) return
            _initialTarget.value = null
            transitionEntry(EntryPositionState.Settled)
        }

        /**
         * The newest FAB is an explicit request to go to the live bottom right now.
         *
         * The scroll itself belongs to the screen; what this does is abandon every one-shot positioning
         * operation that would otherwise fight it — an unresolved deep jump, a pending entry target —
         * and settle entry so read state is no longer gated on a position the user just overrode.
         */
        fun jumpToNewest() {
            onTimelineInteraction()
            returns.clear()
            returnHead.value = null
            jumpResolveJob?.cancel()
            jumpResolveJob = null
            activeJumpRequest = null
            _jumpTarget.value = null
            _initialTarget.value = null
            transitionEntry(EntryPositionState.Settled)
        }

        /** Re-resolve an exact mention against the live timeline before scrolling to it. */
        fun focusRecentMention(target: ChatPositionTarget) {
            timelineInteracted = true
            _entryPositionIntent.update { it + 1 }
            jumpResolveJob?.cancel()
            _jumpTarget.value = null
            activeJumpRequest = null
            val eventId = target.expectedEventId ?: return
            val request =
                JumpRequest(
                    token = ++nextJumpToken,
                    msgid = target.expectedMsgid,
                    time = target.serverTime,
                    eventId = eventId,
                    settlesEntryPosition = false,
                )
            activeJumpRequest = request
            jumpResolveJob =
                viewModelScope.launch {
                    val row = messageRepository.byId(eventId) ?: return@launch failActiveJump(request)
                    val position = jumpPosition(bufferId, row.serverTime, row.id)
                    if (activeJumpRequest?.token != request.token) return@launch
                    _jumpTarget.value =
                        target.copy(
                            index = position.index,
                            requiredVisibilitySpec = position.requiredVisibilitySpec,
                            expectedEventId = row.id,
                            expectedMsgid = row.msgid,
                            serverTime = row.serverTime,
                            requestToken = request.token,
                        )
                }
        }

        private fun rememberVisitViewport(position: ChatScrollPosition) {
            savedStateHandle[VISIT_VIEWPORT_KIND_KEY] = "saved"
            savedStateHandle[VISIT_VIEWPORT_INDEX_KEY] = position.index
            savedStateHandle[VISIT_VIEWPORT_OFFSET_KEY] = position.offset
            savedStateHandle[VISIT_VIEWPORT_MSGID_KEY] = position.msgid
            savedStateHandle[VISIT_VIEWPORT_TIME_KEY] = position.serverTime
            savedStateHandle[VISIT_VIEWPORT_ROW_KEY] = position.rowId
        }

        fun saveScrollPosition(position: ChatScrollPosition) {
            rememberVisitViewport(position)
            scrollPositionStore.put(operationalBufferId.value, position)
        }

        /**
         * Called only from a provable bottom, so it states where entry should land rather than merely
         * forgetting where it was. See [ChatScrollPositionStore.markParkedAtBottom].
         */
        fun clearScrollPosition(position: ChatScrollPosition? = null) {
            if (position != null) rememberVisitViewport(position)
            savedStateHandle[VISIT_VIEWPORT_KIND_KEY] = "bottom"
            scrollPositionStore.markParkedAtBottom(operationalBufferId.value)
        }

        /**
         * The save-time snapshot was indeterminate (e.g. Paging swapped in an empty QUERY snapshot
         * during navigation, or no anchorable row was in reach): drop the saved viewport without
         * asserting a bottom park. See [ScrollPositionOutcome.Forget].
         */
        fun forgetScrollPosition() {
            savedStateHandle.remove<String>(VISIT_VIEWPORT_KIND_KEY)
            scrollPositionStore.remove(operationalBufferId.value)
        }

        /**
         * The timeline put this row on screen. Local-only: it decides where a REOPEN lands and nothing
         * else. It is not read state, is never persisted, and never leaves the device — see
         * [ChatScrollPositionStore]. The outbound `MARKREAD` path is [markRead] alone, and it is
         * driven by [shouldMarkReadFromViewport] at the effective bottom, which this cannot reach.
         */
        fun recordFurthestDisplayed(anchor: TimelineAnchor) {
            scrollPositionStore.recordFurthestDisplayed(operationalBufferId.value, anchor)
        }

        /** A target could not be loaded safely; retain the read gate rather than marking it read. */
        fun onInitialPositionUnresolved() {
            if (retainedLinkOwnsPosition) return
            _initialTarget.value = null
            transitionEntry(EntryPositionState.Unresolved(messageUnavailable = false))
        }

        fun onJumpUnresolved(token: Long) {
            val request = activeJumpRequest?.takeIf { it.token == token } ?: return
            _jumpTarget.value = null
            failActiveJump(request)
        }

        /**
         * Resolve and reveal a locally available replied-to message. Reply previews are only clickable
         * after their target has resolved from Room, so this normally remains a local index lookup; the
         * shared jump pipeline still supplies bounded paging, index-shift recovery, and highlighting.
         */
        internal fun jumpToRepliedMessage(
            target: ReplyTarget,
            origin: ChatReturnAnchor? = null,
        ) {
            timelineInteracted = true
            _entryPositionIntent.update { it + 1 }
            val settlesEntryPosition = _entryState.value is EntryPositionState.Pending
            val request =
                JumpRequest(
                    token = ++nextJumpToken,
                    msgid = target.msgid,
                    time = 0,
                    eventId = target.eventId,
                    settlesEntryPosition = settlesEntryPosition,
                    origin = origin,
                )
            jumpResolveJob?.cancel()
            if (settlesEntryPosition) _initialTarget.value = null
            activeJumpRequest = request
            _jumpTarget.value = null
            jumpResolveJob =
                viewModelScope.launch {
                    publishResolve(state.value.buffer?.ircTarget, request)
                }
        }

        internal fun jumpToConversationLink(
            occurrence: ConversationLinkOccurrence,
            origin: ChatReturnAnchor? = null,
        ) {
            val roomId = conversationLinkRoomId ?: return
            val selected = _conversationLinks.value?.occurrences?.contains(occurrence) == true
            closeConversationLinks()
            if (!selected) {
                uiEventQueue.enqueue(ChatUiEvent.ConversationLinkUnavailable)
                return
            }
            startRetainedJump(RetainedJump(roomId, occurrence), origin)
        }

        internal fun jumpToDate(
            date: java.time.LocalDate,
            origin: ChatReturnAnchor? = null,
        ) {
            val roomId = buffer.value?.conversationLinkRoom() ?: return
            val zone = java.time.ZoneId.systemDefault()
            val day =
                io.github.trevarj.motd.data
                    .CalendarDays(date, date)
            val start = checkNotNull(day.startInclusive(zone))
            val end = checkNotNull(day.endExclusive(zone))
            startRetainedJump(RetainedJump(roomId, day = start until end), origin)
        }

        private fun startRetainedJump(
            link: RetainedJump,
            origin: ChatReturnAnchor? = null,
        ) {
            onTimelineInteraction()
            val request =
                JumpRequest(
                    token = ++nextJumpToken,
                    msgid = null,
                    time = 0,
                    eventId = link.eventId,
                    settlesEntryPosition = _entryState.value is EntryPositionState.Pending,
                    retained = link,
                    origin = origin,
                )
            jumpResolveJob?.cancel()
            activeJumpRequest = request
            // Clearing the published target cancels the screen's placement; the intent bump above
            // also invalidates automatic work still resolving. Failure can resolve a fresh target.
            _initialTarget.value = null
            _viewportReadHold.value = false
            _jumpTarget.value = null
            jumpResolveJob =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    publishRetainedJump(request, link)
                }
            jumpResolveJob?.start()
        }

        private suspend fun publishRetainedJump(
            request: JumpRequest,
            link: RetainedJump,
        ) {
            val eventId =
                link.eventId ?: run {
                    val context = conversationLinkContext().first()
                    val day = checkNotNull(link.day)
                    val first =
                        try {
                            if (context.roomId == link.roomId) visibilityReader.firstRetainedConversationOnDay(link.roomId, day.first, day.last + 1, context.spec, context.rules) else null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failActiveJump(request)
                            return
                        }
                    if (activeJumpRequest?.token != request.token) return
                    if (first == null) {
                        clearRetainedJump(request)
                        uiEventQueue.enqueue(ChatUiEvent.NoRetainedMessagesOnDate)
                        return
                    }
                    first.id.also { link.eventId = it }
                }
            combine(
                conversationLinkContext(),
                // A null msgid makes this an event-only Room observation, including for local echoes.
                messageRepository
                    .observeReplyTarget(link.roomId, eventId, msgid = null)
                    .catch { emit(null) }
                    .distinctUntilChanged(),
                if (link.occurrence?.displayFilename != null) dccTransferDao.observeDisplayFilename(eventId).distinctUntilChanged() else flowOf(null),
            ) { context, row, name -> context to row.takeIf { name == link.occurrence?.displayFilename } }
                .onEach {
                    if (activeJumpRequest?.token == request.token) _jumpTarget.value = null
                }.collectLatest { (context, row) ->
                    val target =
                        try {
                            retainedPosition(link, context, row)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    if (activeJumpRequest?.token != request.token) return@collectLatest
                    if (target == null) {
                        failActiveJump(request)
                    } else {
                        _jumpTarget.value = target.copy(requestToken = request.token)
                    }
                }
        }

        private suspend fun retainedPosition(
            link: RetainedJump,
            context: ConversationLinkContext,
            row: MessageEntity?,
        ): ChatPositionTarget? {
            if (context.roomId != link.roomId || row == null || row.bufferId != link.roomId) return null
            val returning = link.returning
            if (row.id != link.eventId && (returning == null || visibilityReader.resolveCanonicalEventId(returning.eventId) != row.id)) return null
            if (returning != null) {
                if (row.kind == MessageKind.REDACTED || !MessageVisibilityPolicy(context.spec, context.rules, context.networkId).anchor(row)) return null
                if (bufferRepository.buffer(bufferId)?.conversationLinkRoom() != link.roomId) return null
                return ChatPositionTarget(
                    index = visibilityReader.countTimelineNewer(link.roomId, TimelineAnchor(row.serverTime, row.id, row.timelineOrder), context.spec),
                    offset = returning.offset,
                    expectedEventId = row.id,
                    serverTime = row.serverTime,
                    fromSavedPosition = true,
                    requiredVisibilitySpec = context.spec,
                    retainedLinkRoomId = link.roomId,
                    retainedSourceKind = row.kind,
                )
            }
            val body = row.conversationLinkBody()
            val matches =
                withContext(Dispatchers.Default) {
                    MessageVisibilityPolicy(context.spec, context.rules, context.networkId).allowsConversationLink(row) &&
                        when {
                            link.day != null -> row.kind in CONVERSATION_KINDS && row.serverTime in link.day
                            link.occurrence?.displayFilename != null -> row.kind == MessageKind.DCC_TRANSFER
                            link.occurrence?.url != null -> row.kind in CONVERSATION_KINDS && conversationBodyLinks(body).getOrNull(link.occurrence.urlIndex) == link.occurrence.url
                            else -> false
                        }
                }
            if (!matches || bufferRepository.buffer(bufferId)?.conversationLinkRoom() != link.roomId) return null
            return ChatPositionTarget(
                index = visibilityReader.countTimelineNewer(link.roomId, TimelineAnchor(row.serverTime, row.id, row.timelineOrder), context.spec),
                expectedEventId = row.id,
                serverTime = row.serverTime,
                highlightEventId = row.id,
                requiredVisibilitySpec = context.spec,
                retainedLinkRoomId = link.roomId,
                retainedLinkBody = body,
                retainedSourceKind = row.kind,
            )
        }

        internal fun retryReplyJump(
            target: ReplyTarget,
            origin: ChatReturnAnchor? = null,
        ) {
            jumpToRepliedMessage(target, origin)
        }

        private fun failActiveJump(request: JumpRequest) {
            if (activeJumpRequest?.token != request.token) return
            if (request.retained != null) {
                clearRetainedJump(request)
                if (request.retained.returning == null) uiEventQueue.enqueue(ChatUiEvent.ConversationLinkUnavailable)
                return
            }
            jumpResolveJob = null
            activeJumpRequest = null
            // Entry may have settled while this jump resolved; the settled gate must not downgrade,
            // but the user's explicit tap still deserves the transient not-found feedback.
            val reportedDurably =
                request.settlesEntryPosition &&
                    transitionEntry(EntryPositionState.Unresolved(messageUnavailable = true))
            if (!reportedDurably && (request.msgid != null || request.eventId != null)) {
                uiEventQueue.enqueue(
                    ChatUiEvent.ReplyJumpUnavailable(ReplyTarget(msgid = request.msgid, eventId = request.eventId)),
                )
            }
        }

        private fun clearRetainedJump(request: JumpRequest) {
            val intent = _entryPositionIntent.value
            jumpResolveJob?.cancel()
            jumpResolveJob = null
            activeJumpRequest = null
            _jumpTarget.value = null

            fun needsEntryTarget(): Boolean =
                request.settlesEntryPosition && _entryState.value is EntryPositionState.Pending &&
                    _initialTarget.value == null && !_entryFallbackLatched.value && canAdoptRetainedFallback(intent)

            if (!needsEntryTarget()) return
            // The tap invalidated in-flight entry positioning, but not preparation of the unread snapshot.
            viewModelScope.launch {
                entryPreparationReady.first { it }
                if (!needsEntryTarget()) return@launch
                val spec = filterSpecs.first()
                val target = resolveEntryAnchors(spec, discardUnresolvedSaved = false).target
                if (needsEntryTarget()) {
                    initialReresolveUsed = false
                    _initialTarget.value = target.copy(requiredVisibilitySpec = spec)
                }
            }
        }

        /**
         * Advance the one-shot entry state, never downgrading a [EntryPositionState.Settled] latch.
         * Each accepted transition writes through to the same three SavedState keys the old latches
         * used (settled / unresolved / message-unavailable), incrementally and never clearing a flag,
         * so process-death restoration stays bit-identical.
         *
         * @return whether the transition was accepted (false only when the settled latch rejects it).
         */
        private fun transitionEntry(next: EntryPositionState): Boolean {
            val current = _entryState.value
            if (current is EntryPositionState.Settled) return false
            // Merge unresolved reasons: a later ordinary failure must not clear a durable
            // message-unavailable report, keeping live state consistent with the persisted key.
            val merged =
                if (
                    current is EntryPositionState.Unresolved && next is EntryPositionState.Unresolved
                ) {
                    EntryPositionState.Unresolved(current.messageUnavailable || next.messageUnavailable)
                } else {
                    next
                }
            val (settled, unresolved, messageUnavailable) = entryPositionSavedFlags(merged)
            if (settled) savedStateHandle[ENTRY_POSITION_SETTLED_KEY] = true
            if (unresolved) savedStateHandle[ENTRY_POSITION_UNRESOLVED_KEY] = true
            if (messageUnavailable) savedStateHandle[ENTRY_MESSAGE_UNAVAILABLE_KEY] = true
            _entryState.value = merged
            // Entry state is a gate input for history loading (SeamLoadingGate.entrySettled), and until
            // now the journal could only see the SCREEN's separate `initialPositionSettled` flag, and
            // only when a Paging generation happened to be presented. A run where entry never left
            // Pending was therefore indistinguishable from one where it settled and the rule refused.
            // The screen's own entry tracing goes to AutoFollowTrace, which is logcat-only and cannot be
            // uploaded, so this is the cheap substitute rather than a duplicate.
            if (merged != current) {
                diagnostics.record("chat_timeline", "entry_state_changed") {
                    mapOf(
                        // The buffer's own id when the redirect has resolved, the ROUTE id until then.
                        // Read straight off the two things that are always available rather than through
                        // `operationalBufferId`, so this record cannot depend on the initialization
                        // order of a later-declared StateFlow: the transition this line exists to
                        // journal (Pending -> Settled) is the one worth least without a room to pin it
                        // to, and a field the journal had to drop would be exactly that loss.
                        "room_id" to (buffer.value?.id ?: bufferId),
                        "from" to current.journalName,
                        "to" to merged.journalName,
                    )
                }
            }
            return true
        }

        /**
         * Re-resolve the same target once when a live message shifted indices mid-jump. The single-shot
         * guard means the screen can always call [onJumpHandled] after it; a repeat request just clears
         * the target so the not-loaded path takes over.
         */
        fun reresolveJumpOnce(token: Long) {
            val request = activeJumpRequest?.takeIf { it.token == token } ?: return
            if (request.reresolveUsed) {
                _jumpTarget.value = null
                failActiveJump(request)
                return
            }
            request.reresolveUsed = true
            jumpResolveJob?.cancel()
            if (request.retained != null) _jumpTarget.value = null
            jumpResolveJob =
                viewModelScope.launch {
                    publishResolve(state.value.buffer?.ircTarget, request)
                }
        }

        /** Repair normal entry against current visibility without opting into explicit-jump reveal. */
        fun reresolveInitialOnce(target: ChatPositionTarget) =
            viewModelScope.launch {
                fun canRepair(): Boolean =
                    !retainedLinkOwnsPosition &&
                        (_initialTarget.value != null || (!_entryFallbackLatched.value && _entryState.value !is EntryPositionState.Settled))

                if (!canRepair()) return@launch
                val intent = _entryPositionIntent.value
                if (initialReresolveUsed) {
                    onInitialPositionUnresolved()
                    return@launch
                }
                initialReresolveUsed = true
                val spec = filterSpecs.first()
                val repaired =
                    if (_entryFallbackLatched.value) restoredVisitPosition(spec) else resolveEntryAnchors(spec, discardUnresolvedSaved = false).target
                if (intent != _entryPositionIntent.value || !canRepair()) return@launch
                _initialTarget.value = null
                _initialTarget.value =
                    repaired.copy(
                        offset =
                            target.offset.takeIf {
                                repaired.expectedEventId != null && repaired.expectedEventId == target.expectedEventId &&
                                    repaired.fromSavedPosition == target.fromSavedPosition
                            } ?: repaired.offset,
                        requiredVisibilitySpec = spec,
                    )
            }

        /**
         * Isupport-normalized nick folding for autocomplete; lowercase fallback when no live client.
         */
        fun nickNormalizer(): (String) -> String {
            val rules = identityRules.value
            return rules::normalize
        }

        private companion object {
            // Survives config changes so a jump resolves exactly once per navigation.
            const val JUMP_CONSUMED_KEY = "jump_consumed"
            const val ENTRY_POSITION_SETTLED_KEY = "entry_position_settled"
            const val ENTRY_POSITION_UNRESOLVED_KEY = "entry_position_unresolved"
            const val ENTRY_MESSAGE_UNAVAILABLE_KEY = "entry_message_unavailable"
            const val ENTRY_FALLBACK_KEY = "entry_retained_fallback"
            const val VISIT_VIEWPORT_KIND_KEY = "chat_visit_viewport_kind"
            const val VISIT_VIEWPORT_INDEX_KEY = "chat_visit_viewport_index"
            const val VISIT_VIEWPORT_OFFSET_KEY = "chat_visit_viewport_offset"
            const val VISIT_VIEWPORT_MSGID_KEY = "chat_visit_viewport_msgid"
            const val VISIT_VIEWPORT_TIME_KEY = "chat_visit_viewport_time"
            const val VISIT_VIEWPORT_ROW_KEY = "chat_visit_viewport_row"

            // The divider boundary frozen on entry, flattened into Bundle-safe primitives. New keys
            // only: no existing SavedState or preference projection changes shape.
            const val UNREAD_SNAPSHOT_COMPUTED_KEY = "unread_entry_snapshot_computed"
            const val UNREAD_SNAPSHOT_TIME_KEY = "unread_entry_snapshot_time"
            const val UNREAD_SNAPSHOT_EVENT_KEY = "unread_entry_snapshot_event"
            const val UNREAD_SNAPSHOT_ORDER_KEY = "unread_entry_snapshot_order"
            const val UNREAD_SNAPSHOT_COUNT_KEY = "unread_entry_snapshot_count"
            const val UNREAD_SNAPSHOT_LOWER_BOUND_KEY = "unread_entry_snapshot_lower_bound"

            // Max wait for a pending own message's msgid to land before a queued reaction gives up.
            // Urgent history recovery may wait behind one unlabeled 30s wire request before its own
            // bounded newest-page request. The observer still completes immediately on a fast echo.
            const val REACT_QUEUE_TIMEOUT_MS = 72_000L
        }
    }

/** One-shot entry/deep-link positioning outcome; the single source of read-gate advancement. */
sealed interface EntryPositionState {
    /** Positioning has not resolved yet; read state stays gated. */
    data object Pending : EntryPositionState

    /** A resolved position has settled; read state may advance. Never downgrades once reached. */
    data object Settled : EntryPositionState

    /**
     * Positioning failed durably; the read gate is retained until the user navigates away.
     * [messageUnavailable] distinguishes an explicit message-jump failure (surfaces a snackbar)
     * from ordinary entry that simply could not be placed.
     */
    data class Unresolved(
        val messageUnavailable: Boolean,
    ) : EntryPositionState
}

/**
 * Fixed classification string for the journal. `message_unavailable` is folded into the name rather
 * than carried as a second field so one record fully describes the transition.
 */
internal val EntryPositionState.journalName: String
    get() =
        when (this) {
            EntryPositionState.Pending -> {
                "pending"
            }

            EntryPositionState.Settled -> {
                "settled"
            }

            is EntryPositionState.Unresolved -> {
                if (messageUnavailable) "unresolved_message_unavailable" else "unresolved"
            }
        }

/** Map the three restored SavedState booleans back into the sealed entry state (settled wins). */
internal fun restoredEntryPositionState(
    settled: Boolean,
    unresolved: Boolean,
    messageUnavailable: Boolean,
): EntryPositionState =
    when {
        settled -> EntryPositionState.Settled
        unresolved -> EntryPositionState.Unresolved(messageUnavailable)
        else -> EntryPositionState.Pending
    }

/**
 * The `(settled, unresolved, messageUnavailable)` SavedState flags a transition to [state] sets
 * true. Writes are incremental (a `false` here never clears an already-persisted flag), matching
 * the old per-latch write-through exactly.
 */
internal fun entryPositionSavedFlags(state: EntryPositionState): Triple<Boolean, Boolean, Boolean> =
    when (state) {
        EntryPositionState.Pending -> Triple(false, false, false)
        EntryPositionState.Settled -> Triple(true, false, false)
        is EntryPositionState.Unresolved -> Triple(false, true, state.messageUnavailable)
    }

/** Whether a deep link still needs its target/failure published after SavedState restoration. */
internal fun needsDeepJumpResolution(
    hasDeepJump: Boolean,
    jumpConsumed: Boolean,
    entryState: EntryPositionState,
): Boolean = hasDeepJump && (!jumpConsumed || entryState is EntryPositionState.Pending)

/**
 * Upper bound on the two remaining waits for [entryHistoryReady]: the empty-room entry that has
 * nothing to position in, and the single post-catch-up correction armed for a room entered while its
 * network was still catching up. Long enough for a healthy catch-up (typically one CHATHISTORY pass,
 * low seconds) and a first 2s-backoff retry; short enough that a struggling catch-up cannot keep the
 * screen's follow/FAB/read machinery disarmed for its whole retry loop. Expiry is not a failure: the
 * at-rest entry stands, which is the already-shipped offline entry behavior rather than a new mode.
 */
internal const val ENTRY_HISTORY_READY_TIMEOUT_MS = 8_000L

internal fun entryHistoryReady(
    activity: io.github.trevarj.motd.service.ConnectionActivitySnapshot,
    networkId: Long,
): Boolean =
    when (activity.states[networkId]) {
        is IrcClientState.Ready -> networkId !in activity.historyCatchUpPending

        IrcClientState.Connecting,
        IrcClientState.Registering,
        -> false

        IrcClientState.Disconnected,
        null,
        -> activity.initializationComplete && activity.progressing[networkId] != true

        is IrcClientState.Failed -> activity.progressing[networkId] != true
    }
