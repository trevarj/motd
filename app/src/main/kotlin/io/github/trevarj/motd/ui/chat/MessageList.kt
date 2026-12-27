package io.github.trevarj.motd.ui.chat

import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.os.Trace
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.ItemSnapshotList
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioCacheStatus
import io.github.trevarj.motd.audio.AudioMetadata
import io.github.trevarj.motd.audio.AudioPlaybackOrigin
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.CachedAudioMetadata
import io.github.trevarj.motd.audio.displayTextForAudioMessage
import io.github.trevarj.motd.audio.readAloudBody
import io.github.trevarj.motd.audio.toAttachment
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.db.DccDirection
import io.github.trevarj.motd.data.db.DccTransferEntity
import io.github.trevarj.motd.data.db.DccTransferProtocol
import io.github.trevarj.motd.data.db.DccTransferState
import io.github.trevarj.motd.data.db.InviteState
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.alertsAsMention
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.PaletteDocument
import io.github.trevarj.motd.data.repo.CachedLinkPreview
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.sync.COMMAND_RESPONSE_PAYLOAD_PREFIX
import io.github.trevarj.motd.data.sync.InvitePayloadV1
import io.github.trevarj.motd.data.sync.NetworkBatchPayloadV1
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.dcc.DccEndpointRisk
import io.github.trevarj.motd.dcc.dccEndpointRisk
import io.github.trevarj.motd.dcc.resolveDccAddress
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.dickord.dickordNickLabel
import io.github.trevarj.motd.dickord.isDickordRelayNick
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.components.AudioAttachmentPlayers
import io.github.trevarj.motd.ui.components.DaySeparator
import io.github.trevarj.motd.ui.components.DccDownloadMenu
import io.github.trevarj.motd.ui.components.HistoryGapDivider
import io.github.trevarj.motd.ui.components.HistoryGapState
import io.github.trevarj.motd.ui.components.LinkPreviewActions
import io.github.trevarj.motd.ui.components.LocalAudioPlayerOwnsMessageMetadata
import io.github.trevarj.motd.ui.components.LocalAutomaticRemoteMedia
import io.github.trevarj.motd.ui.components.LocalCallInvitePreview
import io.github.trevarj.motd.ui.components.LocalChatLinksEnabled
import io.github.trevarj.motd.ui.components.LocalComposerDelivery
import io.github.trevarj.motd.ui.components.LocalDayLabelFormatter
import io.github.trevarj.motd.ui.components.LocalFoolBodyConcealment
import io.github.trevarj.motd.ui.components.LocalLinkMediaConsent
import io.github.trevarj.motd.ui.components.LocalLinkPreviewActions
import io.github.trevarj.motd.ui.components.LocalLinkPreviewAwaiting
import io.github.trevarj.motd.ui.components.LocalLinkPreviewFailed
import io.github.trevarj.motd.ui.components.LocalMediaMotionReady
import io.github.trevarj.motd.ui.components.LocalTwoLineMentionShimmer
import io.github.trevarj.motd.ui.components.MessageBubble
import io.github.trevarj.motd.ui.components.MessagePaintedContent
import io.github.trevarj.motd.ui.components.NewMessagesDivider
import io.github.trevarj.motd.ui.components.ReactionChip
import io.github.trevarj.motd.ui.components.RemoteMediaConsent
import io.github.trevarj.motd.ui.components.ReplyPreviewData
import io.github.trevarj.motd.ui.components.ReplyPreviewState
import io.github.trevarj.motd.ui.components.SwipeToReplyContainer
import io.github.trevarj.motd.ui.components.SystemEventPill
import io.github.trevarj.motd.ui.components.botDisplayName
import io.github.trevarj.motd.ui.components.dayStart
import io.github.trevarj.motd.ui.components.linkifiedBody
import io.github.trevarj.motd.ui.components.rememberCallLinkOpener
import io.github.trevarj.motd.ui.components.rememberDayLabelFormatter
import io.github.trevarj.motd.ui.components.rememberMessageTimeFormatter
import io.github.trevarj.motd.ui.components.withoutPreviewUrls
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdSpacing
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.testTag as semanticsTestTag
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/**
 * Target collapsed system-event count per pill, and the modulus of the identity hash that places
 * chunk boundaries. Bounds the work one composed row does during high-velocity history traversal.
 */
internal const val MAX_COLLAPSED_SYSTEM_EVENTS = 24

/** Refresh identity for expanded line content; changes when Paging extends a tail chunk. */
internal data class SystemRunContentKey(
    val newestId: Long,
    val oldestId: Long,
    val count: Int,
    val botJoinIds: List<Long> = emptyList(),
    val locales: LocaleList? = null,
)

/** An expanded run stays expanded when synchronization reshapes its bounded Paging chunk. */
internal fun systemRunExpanded(
    runIds: Collection<Long>,
    expandedEventIds: Set<Long>,
): Boolean = runIds.any(expandedEventIds::contains)

internal fun updateExpandedSystemEvents(
    current: Set<Long>,
    runIds: Collection<Long>,
    expanded: Boolean,
): Set<Long> = if (expanded) current + runIds else current - runIds.toSet()

/** Present a newest-first storage chunk chronologically inside its pill. */
internal fun Resources.systemRunPresentationLines(run: List<MessageEntity>): List<String> = run.asReversed().map { systemEventDisplayText(it) }

internal fun Resources.systemEventDisplayText(row: MessageEntity): String =
    when {
        row.isSelf && row.kind == MessageKind.AWAY -> {
            getString(R.string.chat_system_self_away)
        }

        row.isSelf && row.kind == MessageKind.BACK -> {
            getString(R.string.chat_system_self_back)
        }

        row.kind == MessageKind.JOIN && row.isBot && row.text.startsWith(row.sender) && row.text.getOrNull(row.sender.length) == ' ' -> {
            botDisplayName(row.sender, true) + row.text.substring(row.sender.length)
        }

        else -> {
            row.text
        }
    }

/** The rendered row's blank leading gap and unclipped height, owned by its native lazy item. */
class TimelineRowContentMetrics {
    var leadingGapPx by mutableIntStateOf(0)
    var fullHeightPx by mutableIntStateOf(0)
    internal var senderRow by mutableStateOf<TimelineSenderRow?>(null)
    internal var senderBody by mutableStateOf<IntRange?>(null)
    internal var senderNick by mutableStateOf<IntRange?>(null)
    internal var senderCoordinates: LayoutCoordinates? = null

    internal fun positionSenderBody(coordinates: LayoutCoordinates) {
        senderBody = senderBounds(coordinates, coordinates.size.height, senderBody)
    }

    internal fun positionSenderNick(
        coordinates: LayoutCoordinates,
        height: Int,
    ) {
        senderNick = senderBounds(coordinates, height, senderNick)
    }

    private fun senderBounds(
        coordinates: LayoutCoordinates,
        height: Int,
        previous: IntRange?,
    ): IntRange? {
        val row = senderCoordinates?.takeIf { it.isAttached } ?: return null
        val top = row.localPositionOf(coordinates, Offset.Zero).y.roundToInt()
        val bottom = top + height
        return if (previous != null && previous.first == top && previous.last == bottom) previous else top..bottom
    }
}

/** Reuse lazy compositions only across rows with the same structural layout. */
internal enum class MessageContentType {
    SYSTEM,
    NETWORK_BATCH,
    INVITE,
    DCC_TRANSFER,
    ACTION,
    ACTION_FAILED,
    SELF,
    SELF_FAILED,
    OTHER,
    OTHER_FAILED,
}

fun isSystemKind(kind: MessageKind): Boolean =
    when (kind) {
        MessageKind.JOIN,
        MessageKind.PART,
        MessageKind.QUIT,
        MessageKind.KICK,
        MessageKind.NICK,
        MessageKind.AWAY,
        MessageKind.BACK,
        MessageKind.MODE,
        MessageKind.TOPIC,
        MessageKind.SERVER_INFO,
        MessageKind.ERROR,
        -> true

        else -> false
    }

internal fun commandResponseGroup(message: MessageEntity): String? = message.eventPayload?.takeIf { it.startsWith(COMMAND_RESPONSE_PAYLOAD_PREFIX) }

internal fun sameSystemRun(
    first: MessageEntity,
    second: MessageEntity,
): Boolean {
    val firstCommand = commandResponseGroup(first)
    val secondCommand = commandResponseGroup(second)
    val compatible =
        if (firstCommand != null || secondCommand != null) {
            firstCommand != null && firstCommand == secondCommand
        } else {
            isSystemKind(first.kind) && isSystemKind(second.kind)
        }
    // Keep the slot's date, expanded lines and separator on the same local day.
    return compatible && (first.serverTime == second.serverTime || dayStart(first.serverTime) == dayStart(second.serverTime))
}

internal fun messageContentType(
    message: MessageEntity,
    collapseSystemEvents: Boolean = true,
): MessageContentType =
    when {
        message.kind == MessageKind.INVITE -> MessageContentType.INVITE
        message.kind == MessageKind.DCC_TRANSFER -> MessageContentType.DCC_TRANSFER
        message.kind == MessageKind.NETSPLIT || message.kind == MessageKind.NETJOIN -> MessageContentType.NETWORK_BATCH
        collapseSystemEvents && isSystemKind(message.kind) -> MessageContentType.SYSTEM
        message.kind == MessageKind.ACTION && message.failed -> MessageContentType.ACTION_FAILED
        message.kind == MessageKind.ACTION -> MessageContentType.ACTION
        message.isSelf && message.failed -> MessageContentType.SELF_FAILED
        message.isSelf -> MessageContentType.SELF
        message.failed -> MessageContentType.OTHER_FAILED
        else -> MessageContentType.OTHER
    }

/** Stable per-message testTag id: server msgid when present, else the local entity id (pending). */

/** Stable UIAutomator/Compose address: server identity wins once an echo has promoted the row. */
internal fun timelineMessageTag(
    msgid: String?,
    eventId: Long,
): String = "chat_message_${msgid ?: eventId}"

private fun messageTag(msg: MessageEntity): String = timelineMessageTag(msg.msgid, msg.id)

internal fun foolCollapseTag(
    msgid: String?,
    eventId: Long,
): String = "chat_fool_collapse_${msgid ?: eventId}"

// `MessageEntity.timelineAnchor()` lives in ChatModels.kt: it had a byte-identical private copy here
// until the seam rule needed to name a row from the screen, at which point one package-level
// definition is the only thing that keeps the timeline's ordering currency singular.

/**
 * True when [current] should show its sender header: it opens a new same-sender ≤3-min group.
 * Matching accounts never hide a nick change.
 * [olderNeighbor] is the message immediately older in time (index+1 in a reversed list).
 */
fun showsSender(
    current: MessageEntity,
    olderNeighbor: MessageEntity?,
    compact: Boolean = false,
): Boolean {
    if (olderNeighbor == null) return true
    val sameActor =
        current.normalizedActor == olderNeighbor.normalizedActor &&
            (
                current.senderAccount == null ||
                    olderNeighbor.senderAccount == null ||
                    current.senderAccount == olderNeighbor.senderAccount
            )
    if (!sameActor || olderNeighbor.isSelf != current.isSelf) return true
    // An ACTION (/me) is its own utterance: it always opens a new group on either side of the
    // boundary, so a regular message following an ACTION shows its nick again instead of reading
    // as a continuation of the emote.
    if (current.kind == MessageKind.ACTION || olderNeighbor.kind == MessageKind.ACTION) return true
    if (compact && (current.kind == MessageKind.NOTICE) != (olderNeighbor.kind == MessageKind.NOTICE)) return true
    if (isSystemKind(olderNeighbor.kind) != isSystemKind(current.kind)) return true
    return current.serverTime - olderNeighbor.serverTime > GROUP_WINDOW_MS
}

private fun MessageEntity.hasJoinableTwoLineBacking(
    policy: MessageVisibilityPolicy,
    quietFeed: Boolean,
): Boolean {
    if (kind != MessageKind.PRIVMSG && kind != MessageKind.NOTICE) return false
    if (isSelf) return true
    if (quietFeed) return false
    val visibility = policy.foolPreferences(this)?.visibility
    return visibility != FoolsMode.HIDE && visibility != FoolsMode.COLLAPSE
}

private fun twoLineBackingsCanJoin(
    older: MessageEntity,
    newer: MessageEntity,
    policy: MessageVisibilityPolicy,
    quietFeed: Boolean,
): Boolean =
    !older.failed && !showsSender(newer, older) &&
        older.hasJoinableTwoLineBacking(policy, quietFeed) && newer.hasJoinableTwoLineBacking(policy, quietFeed)

private fun showsUnreadDivider(
    message: MessageEntity,
    older: MessageEntity?,
    marker: TimelineAnchor?,
): Boolean = marker != null && message.timelineAnchor() > marker && (older == null || older.timelineAnchor() <= marker)

/**
 * Vertical gap before a message row: a burst gap while a group continues, a break gap when
 * a new group opens, and zero when there is no older neighbor.
 */
fun bubbleGap(
    showSender: Boolean,
    hasOlder: Boolean,
    spacing: MotdSpacing,
): Dp {
    if (!hasOlder) return 0.dp
    return if (showSender) spacing.bubbleBreakGap else spacing.bubbleBurstGap
}

internal fun timelineDisplaySender(
    sender: String,
    channelSenderPrefixes: Map<String, Char>,
    identityRules: IrcIdentityRules,
    dickordEnabled: Boolean,
): String {
    val label = dickordNickLabel(sender, dickordEnabled)
    if (channelSenderPrefixes.isEmpty() || dickordEnabled && isDickordRelayNick(sender)) return label
    return channelSenderPrefixes[identityRules.normalize(sender)]?.let { "$it$label" } ?: label
}

@Composable
internal fun rememberTimelineImeAnimating(): State<Boolean> {
    val source = WindowInsets.imeAnimationSource
    val target = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    return remember(source, target, density) {
        derivedStateOf { source.getBottom(density) != target.getBottom(density) }
    }
}

private suspend fun State<Boolean>.awaitImeSettled() {
    if (value) snapshotFlow { value }.first { !it }
}

private suspend fun State<Boolean>.awaitReadable(visible: () -> Boolean) {
    snapshotFlow { value && visible() }.first { it }
}

private class PreviewViewport(
    private val state: LazyListState,
    private val inset: Int,
) {
    fun visible(
        id: Long,
        metrics: TimelineRowContentMetrics?,
    ): Boolean {
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.key == id } ?: return false
        val start = layout.viewportStartOffset + (layout.beforeContentPadding - inset).coerceAtLeast(0)
        val end = layout.viewportEndOffset - (layout.afterContentPadding - inset).coerceAtLeast(0)
        return start < end &&
            timelineItemIsVisible(
                item.offset,
                item.size,
                start,
                end,
                leadingGapPx = metrics?.leadingGapPx ?: 0,
                fullItemSize = metrics?.fullHeightPx ?: item.size,
            )
    }

    fun olderRows(snapshot: ItemSnapshotList<MessageEntity>): IntRange {
        if (state.isScrollInProgress && state.lastScrolledBackward) return IntRange.EMPTY
        val layout = state.layoutInfo
        val start = layout.viewportStartOffset + (layout.beforeContentPadding - inset).coerceAtLeast(0)
        val end = layout.viewportEndOffset - (layout.afterContentPadding - inset).coerceAtLeast(0)
        if (start >= end) return IntRange.EMPTY
        var oldest = -1
        var count = 0
        for (item in layout.visibleItemsInfo) {
            if (item.index >= snapshot.size || !timelineItemIsVisible(item.offset, item.size, start, end)) continue
            if (snapshot[item.index]?.id != item.key) return IntRange.EMPTY
            oldest = maxOf(oldest, item.index)
            count++
        }
        return (oldest + 1)..minOf(snapshot.lastIndex, oldest + minOf(count, 12))
    }
}

@Composable
private fun PreviewLookahead(
    viewport: PreviewViewport,
    snapshot: ItemSnapshotList<MessageEntity>,
    bufferId: Long?,
    networkId: Long?,
    foolPolicy: MessageVisibilityPolicy,
    ebooksQuietFeed: Boolean,
    cachedPreview: (String, Long?) -> CachedLinkPreview?,
) {
    val providers = LocalCallCardOptions.current.providerBases
    val outgoing = LocalStartupOutgoingIds.current
    val latestCache by rememberUpdatedState(cachedPreview)
    LaunchedEffect(viewport, snapshot, bufferId, networkId, providers, foolPolicy, ebooksQuietFeed, outgoing) {
        snapshotFlow { viewport.olderRows(snapshot) }.collectLatest { range ->
            if (range.isEmpty()) return@collectLatest
            val cache = latestCache
            withContext(Dispatchers.Default) {
                var links = 0
                for (index in range) {
                    ensureActive()
                    val msg = snapshot[index] ?: continue
                    if (bufferId != null && msg.bufferId != bufferId) continue
                    if (msg.kind != MessageKind.PRIVMSG && msg.kind != MessageKind.NOTICE && msg.kind != MessageKind.ACTION) continue
                    if (msg.id in outgoing || (ebooksQuietFeed && !msg.isSelf) || foolPolicy.isFool(msg) || !mayContainWebUrl(msg.text)) continue
                    val parsed = MessageUrlCache.resolve(msg.text, providers)
                    val url = parsed.urls.metadataPreviewUrl(parsed.calls) ?: continue
                    ensureActive()
                    cache(url, networkId)
                    if (++links == 3) break
                }
            }
        }
    }
}

/**
 * Reverse-layout message list. Index 0 is the newest message (bottom). For each row we peek the
 * next (older) item to compute grouping, day separators, the read-marker divider, and the history
 * seam. All four are drawn inside the row's own composition, so the item count stays exactly the
 * message count.
 */
@Composable
fun MessageList(
    items: LazyPagingItems<MessageEntity>,
    listState: LazyListState,
    networkId: Long?,
    readMarkerTime: TimelineAnchor?,
    modifier: Modifier = Modifier,
    readMarkerLabel: String? = null,
    onLongPress: (MessageEntity) -> Unit,
    onReadMessage: ((MessageEntity) -> Unit)? = null,
    selectionMessageId: Long? = null,
    onSelectionDismiss: () -> Unit = {},
    onSelectionBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    onReply: (MessageEntity) -> Unit,
    swipeToReplyEnabled: Boolean = true,
    // React to a message; the whole entity is passed so a still-pending own row (msgid == null) is
    // queued by the VM instead of silently dropped (bug: react on a just-sent message did nothing).
    onReact: (MessageEntity, String) -> Unit,
    onOpenReactions: ((MessageEntity) -> Unit)? = null,
    onOpenMedia: (url: String, isVideo: Boolean) -> Unit,
    onRetry: (MessageEntity) -> Unit,
    bufferId: Long? = null,
    ebooksQuietFeed: Boolean = false,
    conversationName: String? = null,
    hideInlineAudioLinks: Boolean = false,
    directMessage: Boolean = false,
    collapseSystemEvents: Boolean = true,
    canRetry: (MessageEntity) -> Boolean = { true },
    loadPreview: suspend (String, Long?) -> LinkPreview?,
    richContentReady: Boolean,
    showImages: Boolean,
    showLinkPreviews: Boolean,
    onOpenLink: (String) -> Unit,
    onOpenPalette: (PaletteDocument, String) -> Unit,
    cachedPreview: (String, Long?) -> CachedLinkPreview? = { _, _ -> null },
    loadAudioMetadata: suspend (String, Long?) -> AudioMetadata? = { _, _ -> null },
    cachedAudioMetadata: (String) -> CachedAudioMetadata? = { null },
    audioPlaybackState: AudioPlaybackState = AudioPlaybackState(),
    audioWaveforms: Map<String, AudioWaveform> = emptyMap(),
    audioCacheStatuses: Map<String, AudioCacheStatus> = emptyMap(),
    onAudioToggle: (AudioPlaybackRequest) -> Unit = {},
    onAudioCacheInspect: (AudioAttachment) -> Unit = {},
    onAudioSeek: (AudioAttachment, Long) -> Unit = { _, _ -> },
    voiceTranscripts: Map<String, VoiceTranscriptState> = emptyMap(),
    voiceTranscriptionEnabled: Boolean = false,
    voiceTranscriptionReady: Boolean = false,
    onVoiceTranscribe: ((AudioPlaybackRequest, Boolean) -> Unit)? = null,
    onVoiceTranscriptionCancel: (String) -> Unit = {},
    liveEntryIds: Set<Long> = emptySet(),
    mentionShimmers: Map<Long, () -> Float> = emptyMap(),
    suppressOutgoingPlacement: Boolean = false,
    onLiveEntryConsumed: (Long) -> Unit = {},
    reactionChips: (String) -> List<ReactionChip> = { emptyList() },
    replyPreview: (ReplyTarget) -> StateFlow<ReplyPreviewState> = { MutableStateFlow(ReplyPreviewState.Unavailable) },
    onReplyPreviewClick: (ReplyTarget) -> Unit = {},
    onDelete: (MessageEntity) -> Unit = {},
    highlightMsgid: String? = null,
    dccTransfer: (MessageEntity) -> StateFlow<DccTransferEntity?> = { MutableStateFlow(null) },
    onAcceptDccTransfer: (Long, String, Boolean) -> Unit = { _, _, _ -> },
    onRejectDccTransfer: (Long) -> Unit = {},
    onRemoveDccTransfer: (Long) -> Unit = {},
    onSaveDccToDownloads: (suspend (Long) -> Unit)? = null,
    // Normalized nicks known in the current buffer (member list). Drives @mention coloring in the
    // message bodies; passed straight through to each MessageBubble.
    knownNicks: Set<String> = emptySet(),
    channelSenderPrefixes: Map<String, Char> = emptyMap(),
    // Behavioral settings threaded from viewModel.settings. Style-only
    // concerns (density, nick color) flow through CompositionLocals instead.
    friends: Set<String> = emptySet(),
    identityRules: IrcIdentityRules = IrcIdentityRules(),
    foolPolicy: MessageVisibilityPolicy = remember(networkId, identityRules) { MessageVisibilityPolicy(MessageVisibilitySpec(), identityRules, networkId) },
    historyUiState: ChatHistoryUiState = ChatHistoryUiState.Hidden,
    onHistoryRetry: () -> Unit = {},
    // Effective per-row expansion (global expand-all + per-row overrides live in the caller); toggle
    // flips a single fool row either way so expand/re-collapse is bidirectional (bug #9).
    foolExpanded: (Long) -> Boolean = { false },
    onToggleFool: (Long) -> Unit = {},
    // Nickname taps use the configured action; nickname holds open the user menu.
    onSenderClick: (String) -> Unit = {},
    onSenderLongClick: (String) -> Unit = {},
    onAcceptInvite: (Long) -> Unit = {},
    onDismissInvite: (Long) -> Unit = {},
    // Stored history gaps as rendered seams. Carried like readMarkerTime: a raw value each row kind
    // interprets against its own older neighbor, never a list item of its own (see the items block).
    timelineSeams: TimelineSeamState = TimelineSeamState(),
    onLoadGap: (Long) -> Unit = {},
    highlightEventId: Long? = null,
    // Entry's exact target owns paging demand until it is positioned.
    pagingHintsEnabled: Boolean = true,
    readerOwnsOlderPaging: Boolean = true,
    temporaryFoolVisibilityMotion: Boolean = false,
    hiddenFoolVisibility: Transition<Boolean>? = null,
    preserveOutgoingHiddenBodies: Boolean = false,
    externalTranslations: Map<Long, InlineTranslation> = emptyMap(),
    onDismissExternalTranslation: (Long) -> Unit = {},
    // Reserve the overlaid bottom host without truncating the scrollable/drawn viewport.
    bottomContentPadding: PaddingValues? = null,
    topContentPadding: Dp = 0.dp,
    rowContentMetrics: MutableMap<Long, TimelineRowContentMetrics>? = null,
    snapshot: ItemSnapshotList<MessageEntity> = items.itemSnapshotList,
    pendingPrefixSize: Int = 0,
) {
    val dickordEnabled = LocalDickordLabsEnabled.current
    val twoLine = LocalSpacing.current.twoLine
    val scrolling by remember(listState) { derivedStateOf { listState.isScrollInProgress } }
    val imeAnimating = rememberTimelineImeAnimating()
    val failedDeleteTarget = remember(bufferId) { mutableStateOf<Long?>(null) }
    // Keep the user's expanded JOIN/PART runs above the volatile Paging rows. A history sync may
    // briefly replace or rechunk those rows, but overlapping event identities remain stable.
    var expandedSystemEventIds by remember(bufferId) { mutableStateOf(emptySet<Long>()) }
    var runningRowMotions by remember(bufferId) { mutableIntStateOf(0) }
    val onRowMotionRunningChanged =
        remember(bufferId) {
            { running: Boolean -> runningRowMotions += if (running) 1 else -1 }
        }
    // Row resizes, live entries, Hidden exits and scrolling must not compete with placement springs.
    val motionIdle = !scrolling && runningRowMotions == 0 && hiddenFoolVisibility?.isRunning != true
    val animatePlacement = !suppressOutgoingPlacement && (pagingHintsEnabled || temporaryFoolVisibilityMotion) && motionIdle
    val canRepair = pagingHintsEnabled && motionIdle && timelineSeams.observed && !timelineSeams.historyUnavailable && LocalLottieMotionEnabled.current
    val seamRepair = remember(listState, bufferId) { HistorySeamRepair(listState) }
    val placementBoundary = if (animatePlacement) seamRepair.placementBoundary(timelineSeams.seams, snapshot) else null
    val finish = seamRepair.finish(timelineSeams, snapshot, canRepair)
    val inset = with(LocalDensity.current) { 8.dp.roundToPx() }
    val viewport = remember(listState, inset) { PreviewViewport(listState, inset) }
    if (showLinkPreviews && richContentReady && selectionMessageId == null) {
        PreviewLookahead(viewport, snapshot, bufferId, networkId, foolPolicy, ebooksQuietFeed, cachedPreview)
    }
    val contentReady = rememberUpdatedState(richContentReady)
    val richContentGate =
        remember(contentReady, imeAnimating, listState) {
            derivedStateOf { contentReady.value && !imeAnimating.value && !listState.isScrollInProgress }
        }
    val formatMessageTime = rememberMessageTimeFormatter()
    // A skeleton the size of the rows this conversation actually renders, so a page landing (which
    // regenerates the PagingSource and turns loaded rows back into placeholders) does not reflow
    // everything below each swap. Deferred read: only the composed skeletons see the change.
    val placeholderHeight = rememberTimelineRowHeight(listState, bufferId)
    // One presentation supplies the provider's count, keys, types and row content. Paging may
    // publish a different generation before LazyColumn finishes measuring this one.
    val placeholderKey = items.itemKey()
    // Hint only after layout: reading Paging in a lazy item subcomposition can replace the
    // presentation while Compose still measures its old keyed provider.
    LaunchedEffect(items, listState, pagingHintsEnabled, pendingPrefixSize, imeAnimating) {
        if (!pagingHintsEnabled || pendingPrefixSize != 0) return@LaunchedEffect
        snapshotFlow {
            if (imeAnimating.value) return@snapshotFlow null
            val layout = listState.layoutInfo
            val window = items.itemSnapshotList
            var olderEdge: Int? = null
            for (visible in layout.visibleItemsInfo) {
                if (
                    visible.index < window.size &&
                    visible.offset < layout.viewportEndOffset &&
                    visible.offset + visible.size > layout.viewportStartOffset &&
                    (olderEdge == null || visible.index > olderEdge)
                ) {
                    olderEdge = visible.index
                }
            }
            // A sparse run can put the visible skeleton edge farther than prefetchDistance
            // from any loaded page. Hint the nearest page boundary so Paging actually advances.
            val loadedStart = window.placeholdersBefore
            val loadedEnd = window.size - window.placeholdersAfter
            val hint =
                olderEdge?.let { index ->
                    when {
                        index >= loadedEnd && loadedEnd < window.size -> loadedEnd
                        index < loadedStart -> loadedStart - 1
                        else -> index
                    }
                }
            window to hint
        }.filterNotNull()
            .distinctUntilChanged()
            .collect { (_, index) ->
                if (index != null && index < items.itemCount) items[index]
            }
    }
    val timelineContentPadding =
        remember(bottomContentPadding, topContentPadding) {
            if (bottomContentPadding == null) {
                PaddingValues(top = 8.dp + topContentPadding, bottom = 8.dp)
            } else {
                // LazyColumn reads this getter during measure, after Scaffold measures the host.
                object : PaddingValues {
                    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 0.dp

                    override fun calculateTopPadding(): Dp = 8.dp + topContentPadding

                    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 0.dp

                    override fun calculateBottomPadding(): Dp = 8.dp + bottomContentPadding.calculateBottomPadding()
                }
            }
        }
    val timelineContent: LazyListScope.() -> Unit = {
        // The seam stays inside its newer row, so the reverse index continues to name exactly
        // one Paging slot. Paging owns the namespace for placeholders; loaded IDs stay Long keys.
        items(
            count = snapshot.size,
            key = { index -> snapshot[index]?.id ?: placeholderKey(index - pendingPrefixSize) },
            contentType = { index -> snapshot[index]?.let { messageContentType(it, collapseSystemEvents) } },
        ) { index ->
            val msg = snapshot[index]
            if (msg == null) {
                MessagePlaceholderRow(placeholderHeight)
                return@items
            }
            val animateEntry = msg.id in liveEntryIds
            if (animateEntry) {
                val latestOnConsumed by rememberUpdatedState(onLiveEntryConsumed)
                DisposableEffect(msg.id) {
                    onDispose { latestOnConsumed(msg.id) }
                }
            }
            val foolMode = foolPolicy.foolPreferences(msg)?.visibility
            val isFool = foolMode != null
            val requestedExpanded = foolExpanded(msg.id)
            val expanded =
                if (foolMode == FoolsMode.HIDE) {
                    // Keep only this native row's rendering choice until Restore removes its key.
                    var lastRevealedExpansion by remember { mutableStateOf(requestedExpanded) }
                    if (!preserveOutgoingHiddenBodies) lastRevealedExpansion = requestedExpanded
                    if (preserveOutgoingHiddenBodies) lastRevealedExpansion else requestedExpanded
                } else {
                    requestedExpanded
                }
            val canMove = animatePlacement && (placementBoundary == null || msg.timelineAnchor() >= placementBoundary)
            val placementModifier =
                Modifier
                    .animateItem(
                        fadeInSpec = MotdMotion.microFadeIn.takeIf { isFool && temporaryFoolVisibilityMotion && motionIdle },
                        // Real deletion/redaction must dispose pixels immediately, even during Show.
                        fadeOutSpec = null,
                        placementSpec = if (canMove) MotdMotion.rowPlacement else null,
                    ).then(if (finish != null && finish.first == msg.id) finish.second else Modifier)
                    .then(
                        if (msg.isSelf && msg.id in LocalStartupOutgoingIds.current) {
                            Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics {}
                        } else {
                            Modifier
                        },
                    )
            val translation = inlineTranslationFor(msg, externalTranslations)
            val translationContent: (@Composable (Color) -> Unit)? =
                translation?.let { result -> { color -> InlineMessageTranslation(result, color) { onDismissExternalTranslation(result.eventId) } } }
            val translationHostModifier = if (translation != null) Modifier.testTag("message_translation_host_${msg.id}") else Modifier
            val older = if (index + 1 < snapshot.size) snapshot[index + 1] else null
            val newer = if (index > 0) snapshot[index - 1] else null

            // The self-contained card/pill kinds below draw no dividers of their own, so they get
            // the seam through a wrapper rather than as a parameter. Skipping them would hide the
            // break whenever a gap happens to be bounded by an invite, a netsplit, or a transfer.
            if (msg.kind == MessageKind.INVITE) {
                TimelineSeamAbove(msg, older, rowSeam(msg, older, timelineSeams), onLoadGap, placementModifier) { seamModifier ->
                    LiveTimelineEntry(
                        animateEntry,
                        msg,
                        onRunningChanged = onRowMotionRunningChanged,
                        modifier = seamModifier,
                    ) { rowModifier ->
                        InvitationCard(
                            message = msg,
                            onJoin = { onAcceptInvite(msg.id) },
                            onDismiss = { onDismissInvite(msg.id) },
                            onLongPress = { onLongPress(msg) },
                            trailingContent = translationContent,
                            modifier = translationHostModifier,
                            rootModifier = rowModifier,
                        )
                    }
                }
                return@items
            }

            if (msg.kind == MessageKind.NETSPLIT || msg.kind == MessageKind.NETJOIN) {
                TimelineSeamAbove(msg, older, rowSeam(msg, older, timelineSeams), onLoadGap, placementModifier) { seamModifier ->
                    LiveTimelineEntry(
                        animateEntry,
                        msg,
                        onRunningChanged = onRowMotionRunningChanged,
                        modifier = seamModifier,
                    ) { rowModifier ->
                        NetworkBatchPill(
                            message = msg,
                            onRunningChanged = onRowMotionRunningChanged,
                            onLongPress = { onLongPress(msg) },
                            trailingContent = translationContent,
                            modifier = translationHostModifier,
                            rootModifier = rowModifier,
                        )
                    }
                }
                return@items
            }

            if (msg.kind == MessageKind.DCC_TRANSFER) {
                TimelineSeamAbove(msg, older, rowSeam(msg, older, timelineSeams), onLoadGap, placementModifier) { seamModifier ->
                    LiveTimelineEntry(
                        animateEntry,
                        msg,
                        onRunningChanged = onRowMotionRunningChanged,
                        modifier = seamModifier,
                    ) { rowModifier ->
                        val transferFlow = remember(msg.id) { dccTransfer(msg) }
                        val transfer by transferFlow.collectAsStateWithLifecycle()
                        DccTransferCard(
                            message = msg,
                            transfer = transfer,
                            onAccept = onAcceptDccTransfer,
                            onReject = onRejectDccTransfer,
                            onRemove = onRemoveDccTransfer,
                            onSaveToDownloads = onSaveDccToDownloads,
                            onLongPress = { onLongPress(msg) },
                            trailingContent = translationContent,
                            modifier = translationHostModifier,
                            rootModifier = rowModifier,
                        )
                    }
                }
                return@items
            }

            // System-event collapse: render one pill on the run's *newest* item and
            // skip the rest. In a reversed list the newest of a contiguous system run is the item
            // whose just-newer neighbor is not a system event.
            if (collapseSystemEvents && isSystemKind(msg.kind)) {
                if (!isSystemRunChunkHead(msg.id, newer?.let { sameSystemRun(msg, it) } == true)) {
                    // A measured slot must have height: zero-height runs make LazyColumn
                    // subcompose hundreds of rows in one frame while Paging replaces them.
                    Spacer(Modifier.height(1.dp))
                    return@items
                }
                LiveTimelineEntry(
                    animateEntry,
                    msg,
                    onRunningChanged = onRowMotionRunningChanged,
                    modifier = placementModifier,
                ) { rowModifier ->
                    SystemEventRun(
                        snapshot = snapshot,
                        index = index,
                        modifier = rowModifier,
                        newest = msg,
                        readMarkerTime = readMarkerTime,
                        readMarkerLabel = readMarkerLabel,
                        timelineSeams = timelineSeams,
                        onLoadGap = onLoadGap,
                        expandedEventIds = expandedSystemEventIds,
                        onRunningChanged = onRowMotionRunningChanged,
                        onLongPress = onLongPress,
                        externalTranslations = externalTranslations,
                        onDismissExternalTranslation = onDismissExternalTranslation,
                        onExpandedChange = { runIds, expanded ->
                            expandedSystemEventIds =
                                updateExpandedSystemEvents(
                                    expandedSystemEventIds,
                                    runIds,
                                    expanded,
                                )
                        },
                    )
                }
                return@items
            }

            // Deep-jump pulse: fade a highlight tint in then back out on the target row (~1.6s).
            val highlighted = messageHighlightMatches(msg, highlightMsgid, highlightEventId)
            // Deep jumps are rare. Do not install an animation state object in every ordinary row;
            // only the single target needs one while the highlight is active.
            val highlight =
                if (highlighted) {
                    val pulse = remember(msg.id, highlightMsgid, highlightEventId) { Animatable(0f) }
                    LaunchedEffect(msg.id, highlightMsgid, highlightEventId) {
                        pulse.animateTo(1f, tween(durationMillis = 800))
                        pulse.animateTo(0f, tween(durationMillis = 800))
                    }
                    val tint = MaterialTheme.colorScheme.primary
                    Modifier.drawBehind { drawRect(tint, alpha = 0.14f * pulse.value) }
                } else {
                    Modifier
                }

            val contentMetrics = if (rowContentMetrics != null) remember(msg.id) { TimelineRowContentMetrics() } else null
            if (rowContentMetrics != null && contentMetrics != null) {
                DisposableEffect(rowContentMetrics, msg.id, contentMetrics) {
                    rowContentMetrics[msg.id] = contentMetrics
                    onDispose {
                        if (rowContentMetrics[msg.id] === contentMetrics) rowContentMetrics.remove(msg.id)
                    }
                }
            }

            val joinTwoLineAbove =
                twoLine && older != null && twoLineBackingsCanJoin(older, msg, foolPolicy, ebooksQuietFeed)
            val joinTwoLineBelow =
                twoLine && newer != null && twoLineBackingsCanJoin(msg, newer, foolPolicy, ebooksQuietFeed) &&
                    !showsUnreadDivider(newer, msg, readMarkerTime) &&
                    (timelineSeams.seams.isEmpty() || rowSeam(newer, msg, timelineSeams) == null) &&
                    remember(msg.serverTime, newer.serverTime) { dayStart(msg.serverTime) == dayStart(newer.serverTime) }
            val mentionAttention = foolPolicy.mentionAttention(msg, directMessage)

            val attachedFoolCard = foolMode == FoolsMode.COLLAPSE
            val rowContent: @Composable (Modifier, Boolean) -> Unit = { rowModifier, renderExpanded ->
                // Outgoing AnimatedContent branches must not overwrite the current row's metrics.
                val activeMetrics = contentMetrics.takeIf { !isFool || renderExpanded == expanded }
                val senderMetrics = activeMetrics.takeIf { msg.kind == MessageKind.PRIVMSG || msg.kind == MessageKind.NOTICE }
                Column(
                    modifier =
                        rowModifier
                            .fillMaxWidth()
                            .then(if (attachedFoolCard) Modifier else highlight)
                            .then(if (activeMetrics != null && !attachedFoolCard) Modifier.onSizeChanged { activeMetrics.fullHeightPx = it.height } else Modifier)
                            .then(if (activeMetrics != null && !attachedFoolCard) Modifier.onGloballyPositioned { activeMetrics.senderCoordinates = it } else Modifier),
                ) {
                    if (foolMode == FoolsMode.HIDE && !renderExpanded) {
                        activeMetrics?.let { metrics ->
                            SideEffect {
                                metrics.leadingGapPx = 0
                                metrics.senderRow = null
                                metrics.senderBody = null
                            }
                        }
                        FoolTimelineRow(
                            msg = msg,
                            older = older,
                            readMarkerTime = readMarkerTime,
                            readMarkerLabel = readMarkerLabel,
                            seam = rowSeam(msg, older, timelineSeams),
                            onLoadGap = onLoadGap,
                        ) {
                            FoolPlaceholder(
                                sender = dickordNickLabel(msg.sender, dickordEnabled),
                                modifier = Modifier.testTag(messageTag(msg)),
                                onExpand = { onToggleFool(msg.id) },
                            )
                        }
                        return@Column
                    }
                    if (
                        ebooksQuietFeed &&
                        !msg.isSelf &&
                        (msg.kind == MessageKind.PRIVMSG || msg.kind == MessageKind.NOTICE)
                    ) {
                        var expanded by rememberSaveable(msg.id) { mutableStateOf(false) }
                        if (!expanded) {
                            activeMetrics?.let { metrics ->
                                SideEffect {
                                    metrics.leadingGapPx = 0
                                    metrics.senderRow = null
                                    metrics.senderBody = null
                                }
                            }
                            QuietEbooksMessageRow(
                                msg = msg,
                                older = older,
                                readMarkerTime = readMarkerTime,
                                readMarkerLabel = readMarkerLabel,
                                seam = rowSeam(msg, older, timelineSeams),
                                onLoadGap = onLoadGap,
                                attachedFoolCard = attachedFoolCard,
                                onExpand = { expanded = true },
                            )
                            return@Column
                        }
                    }
                    MessageRow(
                        msg = msg,
                        selecting = selectionMessageId == msg.id && renderExpanded == expanded,
                        linksEnabled = selectionMessageId == null,
                        onSelectionDismiss = onSelectionDismiss,
                        onSelectionBounds = onSelectionBounds,
                        networkId = networkId,
                        bufferId = bufferId,
                        conversationName = conversationName,
                        hideInlineAudioLinks = hideInlineAudioLinks,
                        directMessage = directMessage,
                        dimmed = foolMode == FoolsMode.DIMMED && !renderExpanded,
                        mentionAttention = mentionAttention,
                        mentionShimmer = if (twoLine && mentionAttention && msg.alertsAsMention) mentionShimmers[msg.id] else null,
                        fallbackSender = conversationName.takeUnless { collapseSystemEvents },
                        dickordEnabled = dickordEnabled,
                        older = older,
                        joinTwoLineAbove = joinTwoLineAbove,
                        joinTwoLineBelow = joinTwoLineBelow,
                        joinTwoLineMentionAbove = mentionAttention && joinTwoLineAbove && foolPolicy.mentionAttention(older, directMessage),
                        joinTwoLineMentionBelow = mentionAttention && joinTwoLineBelow && foolPolicy.mentionAttention(newer, directMessage),
                        formatTime = formatMessageTime,
                        readMarkerTime = readMarkerTime,
                        readMarkerLabel = readMarkerLabel,
                        seam = rowSeam(msg, older, timelineSeams),
                        onLoadGap = onLoadGap,
                        onCollapseFool = if (isFool && !attachedFoolCard) ({ onToggleFool(msg.id) }) else null,
                        attachedFoolCard = attachedFoolCard,
                        senderIsFriend = !msg.isSelf && msg.matchesConfiguredActor(friends, identityRules),
                        reactions = msg.msgid?.let(reactionChips).orEmpty(),
                        knownNicks = knownNicks,
                        channelSenderPrefixes = channelSenderPrefixes,
                        identityRules = identityRules,
                        onLongPress = onLongPress,
                        onReadMessage = onReadMessage,
                        onReply = onReply,
                        swipeToReplyEnabled = swipeToReplyEnabled,
                        onReact = onReact,
                        onOpenReactions = onOpenReactions,
                        onOpenMedia = onOpenMedia,
                        onRetry = onRetry,
                        canRetry = canRetry(msg),
                        onDelete = onDelete,
                        failedDeleteTarget = failedDeleteTarget,
                        loadPreview = loadPreview,
                        showImages = showImages,
                        showLinkPreviews = showLinkPreviews,
                        richContentGate = richContentGate,
                        viewport = viewport,
                        activeBody = (!isFool || renderExpanded == expanded) && !(foolMode == FoolsMode.HIDE && preserveOutgoingHiddenBodies),
                        imeAnimating = imeAnimating,
                        cachedPreview = cachedPreview,
                        loadAudioMetadata = loadAudioMetadata,
                        cachedAudioMetadata = cachedAudioMetadata,
                        audioPlaybackState = audioPlaybackState,
                        audioWaveforms = audioWaveforms,
                        audioCacheStatuses = audioCacheStatuses,
                        onAudioToggle = onAudioToggle,
                        onAudioCacheInspect = onAudioCacheInspect,
                        onAudioSeek = onAudioSeek,
                        voiceTranscripts = voiceTranscripts,
                        voiceTranscriptionEnabled = voiceTranscriptionEnabled,
                        voiceTranscriptionReady = voiceTranscriptionReady,
                        onVoiceTranscribe = onVoiceTranscribe,
                        onVoiceTranscriptionCancel = onVoiceTranscriptionCancel,
                        onOpenLink = onOpenLink,
                        onOpenPalette = onOpenPalette,
                        onSenderClick = onSenderClick,
                        onSenderLongClick = onSenderLongClick,
                        onMentionClick = onSenderClick.takeIf { selectionMessageId == null },
                        onMentionLongClick = onSenderLongClick.takeIf { selectionMessageId == null },
                        replyPreview = replyPreview,
                        onReplyPreviewClick = onReplyPreviewClick,
                        translation = translation,
                        animateSendRise = animateEntry && isLocalOutgoingRow(msg),
                        onDismissTranslation = onDismissExternalTranslation,
                        contentMetrics = activeMetrics,
                        senderMetrics = senderMetrics,
                    )
                }
            }
            LiveTimelineEntry(
                animateEntry,
                msg,
                onRunningChanged = onRowMotionRunningChanged,
                modifier = placementModifier,
                resizeOwnedByContent = attachedFoolCard,
                content = { rowModifier ->
                    if (attachedFoolCard) {
                        if (!expanded && contentMetrics != null) {
                            SideEffect {
                                contentMetrics.leadingGapPx = 0
                                contentMetrics.senderRow = null
                                contentMetrics.senderBody = null
                            }
                        }
                        FoolTimelineRow(
                            msg = msg,
                            modifier =
                                rowModifier
                                    .onSizeChanged { contentMetrics?.fullHeightPx = it.height }
                                    .onGloballyPositioned { contentMetrics?.senderCoordinates = it },
                            older = older,
                            readMarkerTime = readMarkerTime,
                            readMarkerLabel = readMarkerLabel,
                            seam = rowSeam(msg, older, timelineSeams),
                            onLoadGap = onLoadGap,
                        ) {
                            FoolMessageCard(
                                sender = dickordNickLabel(msg.sender, dickordEnabled),
                                expanded = expanded,
                                tag = if (expanded) foolCollapseTag(msg.msgid, msg.id) else messageTag(msg),
                                modifier = Modifier.testTag("chat_fool_content_${msg.msgid ?: msg.id}"),
                                headerModifier = highlight,
                                onResizeRunningChanged = onRowMotionRunningChanged,
                                onToggle = { onToggleFool(msg.id) },
                            ) { rowContent(Modifier, true) }
                        }
                    } else if (isFool) {
                        val foolContent: @Composable (Modifier) -> Unit = { contentModifier ->
                            if (foolMode == FoolsMode.BLUR) {
                                io.github.trevarj.motd.ui.components.FoolMessageScope(
                                    concealed = !expanded,
                                    onReveal = { onToggleFool(msg.id) },
                                    modifier = contentModifier.testTag("chat_fool_content_${msg.msgid ?: msg.id}").onSizeChanged { contentMetrics?.fullHeightPx = it.height },
                                    tag = "chat_fool_reveal_${msg.msgid ?: msg.id}",
                                ) { rowContent(Modifier, expanded) }
                            } else {
                                AnimatedContent(
                                    targetState = expanded,
                                    modifier = contentModifier.testTag("chat_fool_content_${msg.msgid ?: msg.id}"),
                                    transitionSpec = { cardPillTransform() },
                                    contentAlignment = Alignment.BottomStart,
                                    label = "fool_content",
                                ) { renderExpanded -> rowContent(Modifier, renderExpanded) }
                            }
                        }
                        if (foolMode == FoolsMode.HIDE && hiddenFoolVisibility != null) {
                            // AV removes its layout after exit; retain a bounded, noninteractive slot until SQL catches up.
                            Spacer(Modifier.height(1.dp))
                            hiddenFoolVisibility.AnimatedVisibility(
                                visible = { it },
                                modifier =
                                    rowModifier.then(
                                        if (hiddenFoolVisibility.targetState) {
                                            Modifier
                                        } else {
                                            Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                                    }
                                                }
                                            }
                                        },
                                    ),
                                enter = fadeIn(MotdMotion.microFadeIn) + expandVertically(tween(MotdMotion.MicroDurationMs), expandFrom = Alignment.Bottom),
                                exit = fadeOut(MotdMotion.microFadeOut) + shrinkVertically(tween(MotdMotion.MicroDurationMs), shrinkTowards = Alignment.Bottom),
                            ) {
                                foolContent(Modifier)
                            }
                        } else {
                            foolContent(rowModifier)
                        }
                    } else {
                        rowContent(rowModifier, false)
                    }
                },
            )
        }

        // Append spinner / end-of-history / error affordances. This item sits at the
        // top of the reversed list, i.e. visually above the oldest message where APPEND loads more.
        // The empty-state item must not become a scroll anchor for the populated footer:
        // keeping its key would move index 0 to the oldest end when the first page arrives.
        item(
            key = if (snapshot.size == 0) "empty-append-state" else "append-state",
            contentType = "loadstate",
        ) {
            // Paging 3.5.1 can lose a replacement source's boundary request during APPEND.
            // At the composed tail, re-arm that exhausted generation once both loaders are idle.
            // Our cached REFRESH does not fetch from the network; it releases the next APPEND.
            val loads = items.loadState
            LaunchedEffect(items, loads.source, loads.mediator, readerOwnsOlderPaging) {
                if (!readerOwnsOlderPaging) return@LaunchedEffect
                val current = items.loadState
                val remoteAppend = current.mediator?.append
                if (
                    current.source.refresh is LoadState.NotLoading &&
                    current.mediator?.refresh is LoadState.NotLoading &&
                    current.source.append.endOfPaginationReached &&
                    remoteAppend is LoadState.NotLoading &&
                    !remoteAppend.endOfPaginationReached
                ) {
                    items.refresh()
                }
            }
            ChatHistoryFooter(
                // Debounced here, at the one existing item: PagingSource generation churn flicks the
                // raw state within a few frames and no new list item may be added for it (the jump
                // and placeholder math both count on this itemCount).
                state = rememberFooterUiState(historyUiState),
                onRetry = {
                    onHistoryRetry()
                    items.retry()
                },
            )
        }
    }
    CompositionLocalProvider(
        LocalDayLabelFormatter provides rememberDayLabelFormatter(),
        LocalHistorySeamRepair provides seamRepair.takeIf { canRepair && timelineSeams.seams.isNotEmpty() },
        LocalMediaMotionReady provides richContentGate,
    ) {
        val sendTravel = LocalSendTravel.current
        val sendMotion = remember(sendTravel, listState) { sendTravel?.run { Modifier.timelineMotion(listState) } ?: Modifier }
        LazyColumn(
            state = listState,
            reverseLayout = true,
            // Retained rows can predate messages sent by earlier orchestrated journeys. Keep the
            // timeline addressable so the real-stack acceptance test can scroll to an imported row
            // instead of confusing an off-screen row with a missing one. Scroll-driven paging: reaching
            // the older end triggers Paging APPEND via the prefetch window, no gesture plumbing needed.
            modifier =
                modifier
                    .fillMaxSize()
                    .testTag("chat_timeline")
                    .then(sendMotion),
            contentPadding = timelineContentPadding,
            content = timelineContent,
        )
    }
}

internal val LocalStartupOutgoingIds = compositionLocalOf<Set<Long>> { emptySet() }

@Composable
internal fun StartupOutgoingMessages(
    rows: List<MessageEntity>,
    networkId: Long?,
    replyPreview: (ReplyTarget) -> StateFlow<ReplyPreviewState>,
    dickordEnabled: Boolean,
    onLongPress: (MessageEntity) -> Unit,
    onRetry: (MessageEntity) -> Unit,
    canRetry: (MessageEntity) -> Boolean,
    onDelete: (MessageEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formatTime = rememberMessageTimeFormatter()
    val deleteTarget = remember { mutableStateOf<Long?>(null) }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(rows, key = { it.id }) { row ->
            CompositionLocalProvider(LocalComposerDelivery provides row.composerDelivery) {
                MessageBubble(
                    sender = row.sender,
                    text = row.ircFormattedText ?: row.text,
                    timeMs = row.serverTime,
                    formattedTime = formatTime(row.serverTime),
                    isSelf = true,
                    kind = row.kind,
                    showSender = false,
                    networkId = networkId,
                    failed = row.failed,
                    pending = row.pendingLabel != null,
                    reply = displayedReplyPreview(row.replyTarget(), replyPreview, dickordEnabled),
                    onLongPress = { onLongPress(row) },
                    modifier = Modifier.testTag(timelineMessageTag(row.msgid, row.id)),
                )
            }
            if (row.failed) {
                RetryRow(
                    failed = true,
                    messageId = row.id,
                    uncertain = row.composerDelivery == ComposerDelivery.UNCERTAIN,
                    deleteTarget = deleteTarget,
                    onRetry = { onRetry(row) }.takeIf { canRetry(row) },
                    onDelete = { onDelete(row) },
                )
            }
        }
    }
}

@Composable
private fun DccTransferCard(
    message: MessageEntity,
    transfer: DccTransferEntity?,
    onAccept: (Long, String, Boolean) -> Unit,
    onReject: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onSaveToDownloads: (suspend (Long) -> Unit)?,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    rootModifier: Modifier = Modifier,
    trailingContent: (@Composable (Color) -> Unit)? = null,
) {
    // Latch the outgoing entity: by the time the card collapses into the compact pill the entity
    // is already gone, and the exiting frames must keep rendering the last real content.
    var lastTransfer by remember { mutableStateOf(transfer) }
    if (transfer != null) lastTransfer = transfer
    AnimatedContent(
        modifier = rootModifier,
        targetState = transfer != null,
        transitionSpec = { cardPillTransform() },
        label = "dcc_render",
    ) { hasTransfer ->
        val entity = lastTransfer
        if (!hasTransfer || entity == null) {
            SystemEventPill(
                summary = message.text,
                lineCount = 1,
                loadLines = { listOf(message.text) },
                contentKey = message.id,
                modifier = Modifier.testTag("chat_dcc_transfer_compact_${message.id}"),
                onLongPress = onLongPress,
                trailingContent = trailingContent.takeIf { transfer == null },
                containerModifier = modifier,
            )
        } else {
            // An exiting card keeps composing through the card->pill collapse; its actions must
            // not fire against the already-retired transfer.
            val current = transfer != null
            ActiveDccTransferCard(
                entity,
                onAccept = { id, name, resume -> if (current) onAccept(id, name, resume) },
                onReject = { id -> if (current) onReject(id) },
                onRemove = { id -> if (current) onRemove(id) },
                onSaveToDownloads = onSaveToDownloads.takeIf { current },
                onLongPress = onLongPress,
                trailingContent = trailingContent.takeIf { current },
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun ActiveDccTransferCard(
    transfer: DccTransferEntity,
    onAccept: (Long, String, Boolean) -> Unit,
    onReject: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onSaveToDownloads: (suspend (Long) -> Unit)? = null,
    onReceiveResultsPrivately: ((DccTransferEntity, Boolean) -> Unit)? = null,
    onViewResults: ((DccTransferEntity) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
) {
    val privateRisk =
        remember(transfer.address, transfer.addressKind) {
            runCatching { dccEndpointRisk(resolveDccAddress(transfer.address, transfer.addressKind)) }
                .getOrDefault(DccEndpointRisk.UNSPECIFIED)
                .takeIf { it != DccEndpointRisk.PUBLIC }
        }
    val progress =
        transfer.sizeBytes?.takeIf { it > 0 }?.let { size ->
            (transfer.bytesTransferred.toFloat() / size.toFloat()).coerceIn(0f, 1f)
        }
    val protocol =
        stringResource(
            when (transfer.protocol) {
                DccTransferProtocol.SEND -> R.string.chat_dcc_plain_send
                DccTransferProtocol.SSEND -> R.string.chat_dcc_secure_send
            },
        )
    val status = dccStatusText(transfer)
    val sourceModifier =
        Modifier.testTag("chat_dcc_transfer_${transfer.id}").then(
            onLongPress?.let {
                Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = it,
                    onLongClickLabel = stringResource(R.string.chat_message_actions),
                )
            } ?: Modifier,
        )
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .then(modifier)
                .then(if (trailingContent == null) sourceModifier else Modifier),
    ) {
        MessagePaintedContent(
            modifier = Modifier,
            sourceModifier = if (trailingContent != null) sourceModifier else Modifier,
            contentModifier = Modifier.padding(16.dp),
            parentColor = MaterialTheme.colorScheme.surfaceContainerLow,
            trailingContent = trailingContent,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(if (transfer.direction == DccDirection.INCOMING) R.string.chat_dcc_incoming_file else R.string.chat_dcc_outgoing_file),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                DccDownloadMenu(transfer, onSaveToDownloads)
            }
            Text(transfer.displayFilename, style = MaterialTheme.typography.titleMedium)
            Text(
                text =
                    listOfNotNull(
                        transfer.sizeBytes?.let { formatDccBytes(it) },
                        protocol,
                        status,
                    ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            dccEndpointRiskLabel(privateRisk)?.let { risk ->
                Text(
                    text = stringResource(R.string.chat_dcc_endpoint_warning, risk),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            progress?.let {
                LinearProgressIndicator(
                    progress = { it },
                    modifier = Modifier.fillMaxWidth().testTag("chat_dcc_progress_${transfer.id}"),
                )
                Text(
                    text = stringResource(R.string.chat_dcc_progress, formatDccBytes(transfer.bytesTransferred), formatDccBytes(transfer.sizeBytes)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DccTransferActions(transfer, privateRisk, onAccept, onReject, onRemove, onReceiveResultsPrivately)
            if (onViewResults != null && transfer.direction == DccDirection.INCOMING &&
                transfer.state == DccTransferState.COMPLETED && transfer.destinationUri != null &&
                transfer.displayFilename.endsWith(".zip", ignoreCase = true)
            ) {
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = { onViewResults(transfer) },
                    modifier = Modifier.testTag("chat_ebooks_view_results_${transfer.id}"),
                ) { Text(stringResource(R.string.chat_ebooks_view_results)) }
            }
        }
    }
}

@Composable
private fun DccTransferActions(
    transfer: DccTransferEntity,
    privateRisk: DccEndpointRisk?,
    onAccept: (Long, String, Boolean) -> Unit,
    onReject: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onReceiveResultsPrivately: ((DccTransferEntity, Boolean) -> Unit)?,
) {
    val incoming = transfer.direction == DccDirection.INCOMING
    val canAccept =
        incoming && transfer.state in
            setOf(
                DccTransferState.OFFERED,
                DccTransferState.PARTIAL,
                DccTransferState.FAILED,
            )
    val privateResults = onReceiveResultsPrivately != null && transfer.displayFilename.endsWith(".zip", ignoreCase = true)
    val terminal =
        transfer.state in
            setOf(
                DccTransferState.COMPLETED,
                DccTransferState.REJECTED,
                DccTransferState.EXPIRED,
                DccTransferState.FAILED,
                DccTransferState.REMOVED,
            )
    if (!canAccept && !terminal) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canAccept) {
                if (!privateResults) {
                    Button(
                        onClick = { onAccept(transfer.id, transfer.displayFilename, privateRisk != null) },
                        modifier = Modifier.testTag("chat_dcc_accept_${transfer.id}"),
                    ) {
                        Text(stringResource(if (privateRisk == null) R.string.action_save else R.string.chat_dcc_allow_save))
                    }
                }
                OutlinedButton(
                    onClick = { onReject(transfer.id) },
                    modifier = Modifier.testTag("chat_dcc_reject_${transfer.id}"),
                ) {
                    Text(stringResource(R.string.chat_dcc_reject))
                }
            }
            if (terminal) {
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = { onRemove(transfer.id) },
                    modifier = Modifier.testTag("chat_dcc_remove_${transfer.id}"),
                ) {
                    Text(stringResource(R.string.dcc_remove_record))
                }
            }
        }
        if (canAccept && privateResults) {
            OutlinedButton(
                onClick = { onReceiveResultsPrivately(transfer, privateRisk != null) },
                modifier = Modifier.testTag("chat_ebooks_receive_results_${transfer.id}"),
            ) {
                Text(stringResource(if (privateRisk == null) R.string.chat_ebooks_receive_privately else R.string.chat_ebooks_allow_receive_privately))
            }
        }
    }
}

@Composable
private fun dccEndpointRiskLabel(risk: DccEndpointRisk?): String? =
    when (risk) {
        null, DccEndpointRisk.PUBLIC -> null
        DccEndpointRisk.PRIVATE -> stringResource(R.string.chat_dcc_endpoint_private)
        DccEndpointRisk.LOOPBACK -> stringResource(R.string.chat_dcc_endpoint_loopback)
        DccEndpointRisk.LINK_LOCAL -> stringResource(R.string.chat_dcc_endpoint_link_local)
        DccEndpointRisk.MULTICAST -> stringResource(R.string.chat_dcc_endpoint_multicast)
        DccEndpointRisk.UNSPECIFIED -> stringResource(R.string.chat_dcc_endpoint_unspecified)
    }

@Composable
private fun dccStatusText(transfer: DccTransferEntity): String =
    when (transfer.state) {
        DccTransferState.OFFERED -> stringResource(R.string.chat_dcc_waiting)
        DccTransferState.ACCEPTING -> stringResource(R.string.chat_dcc_starting)
        DccTransferState.ACTIVE -> stringResource(R.string.dcc_state_active)
        DccTransferState.PARTIAL -> stringResource(R.string.chat_dcc_partial)
        DccTransferState.COMPLETED -> stringResource(R.string.chat_dcc_complete)
        DccTransferState.FAILED -> transfer.error?.let { stringResource(R.string.chat_dcc_failed_detail, it) } ?: stringResource(R.string.dcc_state_failed)
        DccTransferState.REJECTED -> stringResource(R.string.dcc_state_rejected)
        DccTransferState.EXPIRED -> stringResource(R.string.dcc_state_expired)
        DccTransferState.REMOVED -> stringResource(R.string.dcc_state_removed)
    }

@Composable
private fun formatDccBytes(bytes: Long): String =
    if (bytes >= (1L shl 30)) {
        stringResource(R.string.chat_size_gibibytes, bytes / (1L shl 30).toDouble())
    } else {
        formatBytes(bytes)
    }

/**
 * Draws the seam belonging to one row's slot, or nothing at all.
 *
 * [seam] is resolved by [rowSeam] at each call site against the SAME older neighbor that site uses
 * for its read-marker divider, so the seam and the read marker can never disagree about where the
 * slot is.
 */
@Composable
private fun TimelineSeamDivider(
    row: MessageEntity,
    older: MessageEntity?,
    seam: RowSeam?,
    onLoadGap: (Long) -> Unit,
) {
    if (seam == null) return
    val repair = if (seam.state == HistoryGapState.Loading) LocalHistorySeamRepair.current else null
    val loading =
        if (repair != null && older != null) {
            remember(repair, seam.gapId, row, older) {
                LoadingSeam(seam.gapId, row.timelineAnchor(), older.timelineAnchor())
            }
        } else {
            null
        }
    HistoryGapDivider(
        state = seam.state,
        onLoad = { onLoadGap(seam.gapId) },
        modifier =
            if (repair != null && loading != null) {
                Modifier.onGloballyPositioned { repair.placed(loading, it.size.height) }
            } else {
                Modifier
            },
        onEdgeWidth = if (loading == null) null else { width -> loading.edgeWidth = width },
    )
}

/**
 * Seam wrapper for the row kinds that render a self-contained card or pill and draw no dividers of
 * their own (INVITE, NETSPLIT/NETJOIN, DCC_TRANSFER).
 *
 * Keep the content subtree stable when sync adds or removes a seam, preserving row-local state.
 */
@Composable
private fun TimelineSeamAbove(
    row: MessageEntity,
    older: MessageEntity?,
    seam: RowSeam?,
    onLoadGap: (Long) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        TimelineSeamDivider(row, older, seam, onLoadGap)
        content(Modifier)
    }
}

/**
 * A quiet skeleton, sized like the rows around it.
 *
 * Nonzero height stops a placeholder-only page from measuring as zero rows; a height that tracks the
 * conversation's real rows ([rememberTimelineRowHeight]) stops each skeleton -> real swap from
 * reflowing the list below it. [height] is a lambda so the estimate is read inside this composable:
 * a new estimate then invalidates the composed skeletons rather than the whole timeline.
 */
@Composable
internal fun MessagePlaceholderRow(height: () -> Dp = { DEFAULT_TIMELINE_ROW_HEIGHT }) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height())
                .clearAndSetSemantics {},
        contentAlignment = Alignment.CenterStart,
    ) {
        Spacer(
            Modifier
                .padding(horizontal = LocalSpacing.current.messageOuterHPad)
                .fillMaxWidth(0.38f)
                .height(10.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    RoundedCornerShape(5.dp),
                ),
        )
    }
}

@Composable
private fun LiveTimelineEntry(
    animateEntry: Boolean,
    message: MessageEntity,
    onRunningChanged: (Boolean) -> Unit,
    modifier: Modifier,
    resizeOwnedByContent: Boolean = false,
    content: @Composable (Modifier) -> Unit,
) {
    if (!animateEntry) {
        content(modifier)
        return
    }
    // A second bottom-aligned resize would clip the attached header as its body grows.
    val animateSize = !resizeOwnedByContent && remember(message.text) { mayContainWebUrl(message.text) }
    val outgoing = isLocalOutgoingRow(message)
    if (outgoing && !animateSize) {
        content(modifier)
        return
    }
    LiveMessageEntry(message.id, animateSize, revealEntry = !outgoing, onRunningChanged, modifier) { content(Modifier) }
}

/** Keeps the incoming reveal and any later preview resize inside the durable row. */
@Composable
private fun LiveMessageEntry(
    messageId: Long,
    animateSize: Boolean,
    revealEntry: Boolean,
    onRunningChanged: (Boolean) -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val motion = if (revealEntry) Modifier.incomingMessageReveal(messageId, onRunningChanged) else Modifier
    val sizeMotion = if (animateSize) Modifier.animateTimelineContentSize(Alignment.BottomStart, onRunningChanged) else Modifier
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clipToBounds()
                .then(motion)
                .then(sizeMotion),
    ) {
        content()
    }
}

@Composable
private fun Modifier.animateTimelineContentSize(
    alignment: Alignment,
    onRunningChanged: (Boolean) -> Unit,
): Modifier {
    val sizeMotion =
        remember(alignment, onRunningChanged) {
            object {
                var lastHeight: Int? = null
                var running = false

                fun stop() {
                    if (!running) return
                    running = false
                    onRunningChanged(false)
                }

                val modifier =
                    Modifier
                        .animateContentSize(MotdMotion.contentSize, alignment = alignment, finishedListener = { _, _ -> stop() })
                        .onSizeChanged {
                            val previous = lastHeight
                            lastHeight = it.height
                            if (previous != null && it.height != previous && !running) {
                                running = true
                                onRunningChanged(true)
                            }
                        }
            }
        }
    DisposableEffect(sizeMotion) { onDispose(sizeMotion::stop) }
    return then(sizeMotion.modifier)
}

@Composable
private fun Modifier.incomingMessageReveal(
    messageId: Long,
    onRunningChanged: (Boolean) -> Unit,
): Modifier {
    val reveal = remember(messageId) { Animatable(0f) }
    var complete by remember(messageId) { mutableStateOf(false) }
    LaunchedEffect(messageId, onRunningChanged) {
        onRunningChanged(true)
        try {
            reveal.animateTo(1f, MotdMotion.fadeIn)
            complete = true
        } finally {
            onRunningChanged(false)
        }
    }
    if (complete) return this
    return this
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val height = (placeable.height * reveal.value).toInt().coerceIn(0, placeable.height)
            layout(placeable.width, height) { placeable.placeRelative(0, height - placeable.height) }
        }.graphicsLayer { alpha = reveal.value }
}

@Composable
private fun Modifier.outgoingMessageRise(messageId: Long): Modifier {
    if (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return this
    val rise = remember(messageId) { Animatable(1f) }
    var complete by remember(messageId) { mutableStateOf(false) }
    LaunchedEffect(messageId) {
        rise.animateTo(0f, MotdMotion.microFadeOut)
        complete = true
    }
    if (complete) return this
    return graphicsLayer { translationY = 8.dp.toPx() * rise.value }
}

private fun mayContainWebUrl(text: String): Boolean = text.contains("http://", ignoreCase = true) || text.contains("https://", ignoreCase = true)

@Composable
private fun NetworkBatchPill(
    message: MessageEntity,
    onRunningChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    rootModifier: Modifier = Modifier,
) {
    val payload = remember(message.eventPayload) { NetworkBatchPayloadV1.decode(message.eventPayload) }
    if (payload == null) {
        SystemEventPill(
            summary = message.text,
            lineCount = 1,
            loadLines = { listOf(message.text) },
            contentKey = message.id,
            modifier = rootModifier.testTag("chat_network_batch_${message.id}"),
            onLongPress = onLongPress,
            trailingContent = trailingContent,
            containerModifier = modifier,
        )
        return
    }
    val count = payload.nicks.size
    val summary =
        pluralStringResource(
            if (message.kind == MessageKind.NETSPLIT) R.plurals.chat_netsplit_summary else R.plurals.chat_netjoin_summary,
            count,
            count,
            payload.serverA,
            payload.serverB,
        )
    SystemEventPill(
        summary = summary,
        lineCount = count,
        loadLines = { payload.nicks },
        contentKey = message.id,
        onRunningChanged = onRunningChanged,
        forceCollapsible = count == 1,
        modifier = rootModifier.testTag("chat_network_batch_${message.kind.name.lowercase()}_${message.id}"),
        onLongPress = onLongPress,
        trailingContent = trailingContent,
        containerModifier = modifier,
    )
}

/**
 * Card <-> pill swap for the self-contained timeline rows: micro crossfade with the eased height
 * collapse. Single-shot and state-driven, so it stays within the no-decorative-timeline rule.
 */
private fun AnimatedContentTransitionScope<*>.cardPillTransform(): ContentTransform =
    (fadeIn(MotdMotion.microFadeIn) togetherWith fadeOut(MotdMotion.microFadeOut))
        .using(SizeTransform(clip = true, sizeAnimationSpec = { _, _ -> MotdMotion.contentSize }))

/**
 * Value form of [InvitationCard]'s render fork. Each variant carries the text it renders so the
 * exiting frame keeps its old content while the replacement fades in.
 */
private sealed interface InviteRender {
    data class Pill(
        val summary: String,
        val testTag: String,
    ) : InviteRender

    data class ActiveCard(
        val channel: String,
        val state: InviteState,
    ) : InviteRender
}

@Composable
private fun InvitationCard(
    message: MessageEntity,
    onJoin: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    rootModifier: Modifier = Modifier,
) {
    val payload = remember(message.eventPayload) { InvitePayloadV1.decode(message.eventPayload) }
    val state = message.inviteState
    val render =
        when {
            payload == null || state == null || state == InviteState.HISTORICAL -> {
                InviteRender.Pill(
                    summary = message.text,
                    testTag = "chat_invite_compact_${message.id}",
                )
            }

            state == InviteState.JOINED || state == InviteState.DISMISSED -> {
                InviteRender.Pill(
                    summary =
                        stringResource(
                            if (state == InviteState.JOINED) R.string.chat_invite_joined else R.string.chat_invite_dismissed,
                            payload.channel,
                        ),
                    testTag = "chat_invite_resolved_${message.id}",
                )
            }

            else -> {
                InviteRender.ActiveCard(channel = payload.channel, state = state)
            }
        }
    AnimatedContent(
        modifier = rootModifier,
        targetState = render,
        transitionSpec = { cardPillTransform() },
        // Pill-to-pill changes (resolved -> historical) swap in place; only the card <-> pill
        // height collapse animates.
        contentKey = { it is InviteRender.ActiveCard },
        label = "invite_render",
    ) { target ->
        when (target) {
            is InviteRender.Pill -> {
                SystemEventPill(
                    summary = target.summary,
                    lineCount = 1,
                    loadLines = { listOf(message.text) },
                    contentKey = message.id,
                    modifier = Modifier.testTag(target.testTag),
                    onLongPress = onLongPress,
                    trailingContent = trailingContent.takeIf { target == render },
                    containerModifier = modifier,
                )
            }

            is InviteRender.ActiveCard -> {
                val sourceModifier =
                    Modifier.testTag("chat_invite_card_${message.id}").then(
                        onLongPress?.let {
                            Modifier.combinedClickable(
                                onClick = {},
                                onLongClick = it,
                                onLongClickLabel = stringResource(R.string.chat_message_actions),
                            )
                        } ?: Modifier,
                    )
                val currentTrailing = trailingContent.takeIf { target == render }
                Card(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .then(modifier)
                            .then(if (currentTrailing == null) sourceModifier else Modifier),
                ) {
                    MessagePaintedContent(
                        modifier = Modifier,
                        sourceModifier = if (currentTrailing != null) sourceModifier else Modifier,
                        contentModifier = Modifier.padding(16.dp),
                        parentColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        trailingContent = currentTrailing,
                    ) {
                        Text(stringResource(R.string.chatlist_invitation_title, target.channel), style = MaterialTheme.typography.titleMedium)
                        Text(message.text, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                        if (target.state == InviteState.FAILED) {
                            Text(stringResource(R.string.chat_invite_retry), color = MaterialTheme.colorScheme.error)
                        }
                        // An exiting card keeps composing through the card->pill collapse; its
                        // buttons must not fire against the already-resolved invite.
                        val current = target == render
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onJoin,
                                enabled = current && target.state != InviteState.JOINING,
                                modifier = Modifier.testTag("chat_invite_join_${message.id}"),
                            ) {
                                Text(stringResource(if (target.state == InviteState.JOINING) R.string.chatlist_invitation_joining else R.string.chatlist_invitation_join))
                            }
                            OutlinedButton(
                                onClick = onDismiss,
                                enabled = current,
                                modifier = Modifier.testTag("chat_invite_dismiss_${message.id}"),
                            ) {
                                Text(stringResource(R.string.action_dismiss))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Render one bounded chunk of a collapsed system-event run. Very long bursts are split into
 * adjacent pills, so scrolling never scans or allocates the entire run. Lines remain lazy until
 * expansion. Chunks never cross local midnight. Read-marker/day separators are computed against the
 * oldest item of the chunk and its older neighbor, matching the reversed-list rules for bubbles.
 */
@Composable
private fun SystemEventRun(
    snapshot: ItemSnapshotList<MessageEntity>,
    index: Int,
    newest: MessageEntity,
    modifier: Modifier = Modifier,
    readMarkerTime: TimelineAnchor?,
    readMarkerLabel: String?,
    timelineSeams: TimelineSeamState,
    onLoadGap: (Long) -> Unit,
    expandedEventIds: Set<Long>,
    onExpandedChange: (Collection<Long>, Boolean) -> Unit,
    onRunningChanged: (Boolean) -> Unit,
    onLongPress: ((MessageEntity) -> Unit)?,
    externalTranslations: Map<Long, InlineTranslation> = emptyMap(),
    onDismissExternalTranslation: (Long) -> Unit = {},
) {
    // Gather exactly one chunk: newest first (index), then older neighbors while still system events
    // and not themselves a boundary — a boundary row heads the next chunk, so stopping there is what
    // guarantees every event is rendered by one and only one head. Chunk length is geometric with
    // mean MAX_COLLAPSED_SYSTEM_EVENTS, and the walk terminates at the loaded window edge regardless.
    val run = ArrayList<MessageEntity>()
    run.add(newest)
    var i = index + 1
    while (i < snapshot.size) {
        val m = snapshot[i] ?: break
        if (!sameSystemRun(newest, m) || isSystemRunChunkBoundary(m.id)) break
        run.add(m)
        i++
    }
    val oldest = run.last()
    val runIds = run.map { it.id }
    val olderThanRun = if (index + run.size < snapshot.size) snapshot[index + run.size] else null

    val commandResponse = commandResponseGroup(newest) != null
    val expanded = systemRunExpanded(runIds, expandedEventIds)
    val resources = LocalResources.current
    val summary =
        if (commandResponse) {
            resources.summarizeCommandResponse(run)
        } else if (run.size == 1) {
            resources.systemEventDisplayText(newest)
        } else {
            resources.summarizeSystemRun(run)
        }

    // Divider before the run when the run's newest crosses the marker and its older neighbor doesn't.
    val showNewDivider =
        readMarkerTime != null &&
            newest.timelineAnchor() > readMarkerTime &&
            (olderThanRun == null || olderThanRun.timelineAnchor() <= readMarkerTime)
    val showDay =
        remember(oldest.serverTime, olderThanRun?.serverTime) {
            olderThanRun == null || dayStart(oldest.serverTime) != dayStart(olderThanRun.serverTime)
        }
    // The whole run occupies one slot, so its seam is bracketed by the run's newest row and the row
    // just older than the ENTIRE run — the same pair the read-marker divider above is derived from.
    // Anything else would let a seam falling inside the run disappear with the collapsed rows.
    val seam = rowSeam(newest, olderThanRun, timelineSeams)

    // Column so the pill and any dividers stack vertically. A bare item slot stacks siblings on top
    // of each other (its MeasurePolicy behaves like a Box), which would overlap the divider text.
    Column(modifier = modifier.fillMaxWidth()) {
        TimelineSeamDivider(newest, olderThanRun, seam, onLoadGap)
        if (showDay) DaySeparator(timeMs = oldest.serverTime)
        if (showNewDivider) {
            NewMessagesDivider(
                label = readMarkerLabel ?: stringResource(R.string.chat_new_messages),
                modifier = Modifier.testTag("chat_read_marker_divider"),
            )
        }
        SystemEventPill(
            summary = summary,
            lineCount = run.size,
            loadLines = { resources.systemRunPresentationLines(run) },
            contentKey =
                SystemRunContentKey(
                    newest.id,
                    oldest.id,
                    run.size,
                    if (expanded) run.mapNotNull { if (it.kind == MessageKind.JOIN && it.isBot) it.id else null } else emptyList(),
                    locales = resources.configuration.locales,
                ),
            expanded = expanded,
            onExpandedChange = { expanded -> onExpandedChange(runIds, expanded) },
            onRunningChanged = onRunningChanged,
            forceCollapsible = commandResponse,
            modifier = Modifier.testTag("chat_system_pill"),
            onLongPressLabel = stringResource(if (run.size == 1) R.string.chat_message_actions else R.string.system_event_expand),
            onLongPress =
                onLongPress?.takeIf { run.size == 1 || !expanded }?.let { callback ->
                    { if (run.size == 1) callback(newest) else onExpandedChange(runIds, true) }
                },
            onLineLongPress =
                onLongPress?.let { callback ->
                    { index -> callback(run[run.lastIndex - index]) }
                },
            lineKey = { index -> run[run.lastIndex - index].id },
            lineTrailingContent =
                if (externalTranslations.isEmpty() || run.none { inlineTranslationFor(it, externalTranslations) != null }) {
                    null
                } else {
                    { index, color ->
                        val source = run[run.lastIndex - index]
                        inlineTranslationFor(source, externalTranslations)?.let {
                            InlineMessageTranslation(it, color) { onDismissExternalTranslation(it.eventId) }
                        }
                    }
                },
            trailingContent =
                if (run.size == 1 && !commandResponse) {
                    inlineTranslationFor(newest, externalTranslations)?.let { result ->
                        { color -> InlineMessageTranslation(result, color) { onDismissExternalTranslation(result.eventId) } }
                    }
                } else {
                    null
                },
            containerModifier =
                if (externalTranslations.isEmpty()) Modifier else Modifier.testTag("message_translation_host_${newest.id}"),
        )
    }
}

/**
 * SplitMix64 finalizer. Ids are a monotonic autoincrement shared by every room, so a buffer's rows
 * can land on an arithmetic progression; avalanching first keeps boundary placement independent of
 * that periodicity, and keeps it deterministic for tests.
 */
private fun mixEventIdentity(id: Long): Long {
    var z = id + -0x61c8864680b583ebL
    z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
    z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
    return z xor (z ushr 31)
}

/**
 * Chunk boundaries are a property of the row itself, never of where Paging happens to present it.
 * Absolute-index boundaries (`index % 24 == 0`) re-sliced every long presence run each time a newer
 * row landed: a catch-up burst shifts every index, so already-rendered pills changed membership,
 * summary, and content key on every invalidation — the "show all" redraw flicker.
 */
internal fun isSystemRunChunkBoundary(id: Long): Boolean = (mixEventIdentity(id) ushr 1) % MAX_COLLAPSED_SYSTEM_EVENTS == 0L

/**
 * A run begins at its newest row and at each identity boundary inside it. Still O(1) per suppressed
 * row: no neighbor walk while flinging, and each event belongs to exactly one head.
 */
internal fun isSystemRunChunkHead(
    id: Long,
    newerIsSystem: Boolean,
): Boolean = !newerIsSystem || isSystemRunChunkBoundary(id)

private fun Resources.summarizeCommandResponse(run: List<MessageEntity>): String {
    val replies = run.count { it.kind != MessageKind.ERROR }
    val errors = run.size - replies
    val counts =
        listOfNotNull(
            replies.takeIf { it > 0 }?.let { getQuantityString(R.plurals.chat_system_run_replies, it, it) },
            errors.takeIf { it > 0 }?.let { getQuantityString(R.plurals.chat_system_run_errors, it, it) },
        ).joinToString(" · ")
    return getString(R.string.chat_system_run_sender, run.first().sender, counts)
}

/**
 * Summarize a run of system events by kind: JOIN → "joined", PART/QUIT → "left", others by kind
 * name. Produces "3 joined · 1 left" style text. Counts are grouped preserving first appearance.
 */
internal fun Resources.summarizeSystemRun(run: List<MessageEntity>): String {
    val counts = LinkedHashMap<Int, Int>()
    for (m in run) {
        val label =
            when (m.kind) {
                MessageKind.JOIN -> R.plurals.chat_system_run_joined
                MessageKind.PART, MessageKind.QUIT -> R.plurals.chat_system_run_left
                MessageKind.KICK -> R.plurals.chat_system_run_kicked
                MessageKind.NICK -> R.plurals.chat_system_run_renamed
                MessageKind.AWAY -> R.plurals.chat_system_run_away
                MessageKind.BACK -> R.plurals.chat_system_run_back
                MessageKind.MODE -> R.plurals.chat_system_run_mode
                MessageKind.TOPIC -> R.plurals.chat_system_run_topic
                else -> R.plurals.chat_system_run_events
            }
        counts[label] = (counts[label] ?: 0) + 1
    }
    return counts.entries.joinToString(" · ") { (label, n) -> getQuantityString(label, n, n) }
}

/** Completion-tracked link-preview state; transient failures remain explicitly retryable. */
private sealed interface PreviewState {
    data object Awaiting : PreviewState

    data object Loading : PreviewState

    data object Failed : PreviewState

    data class Done(
        val preview: LinkPreview?,
    ) : PreviewState
}

@Composable
private fun MessageEntity.replyTarget(): ReplyTarget? =
    remember(replyToEventId, replyToMsgid) {
        if (replyToEventId == null && replyToMsgid == null) null else ReplyTarget(msgid = replyToMsgid, eventId = replyToEventId)
    }

// Observe only composed rows, never scan the loaded Paging window. A replacement target or
// owner must start from its own current value, not the last value held by a reused row.
@Composable
private fun displayedReplyPreview(
    target: ReplyTarget?,
    replyPreview: (ReplyTarget) -> StateFlow<ReplyPreviewState>,
    dickordEnabled: Boolean,
): ReplyPreviewState? {
    if (target == null) return null
    val flow = remember(target, replyPreview) { replyPreview(target) }
    val resolved = key(flow) { flow.collectAsStateWithLifecycle().value }
    if (resolved !is ReplyPreviewData) return resolved
    val sender = dickordNickLabel(resolved.sender, dickordEnabled)
    return if (sender == resolved.sender) resolved else resolved.copy(sender = sender)
}

@Composable
private fun MessageRow(
    msg: MessageEntity,
    selecting: Boolean,
    linksEnabled: Boolean,
    onSelectionDismiss: () -> Unit,
    onSelectionBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    networkId: Long?,
    bufferId: Long?,
    conversationName: String?,
    hideInlineAudioLinks: Boolean,
    directMessage: Boolean,
    dimmed: Boolean,
    mentionAttention: Boolean,
    mentionShimmer: (() -> Float)?,
    fallbackSender: String?,
    dickordEnabled: Boolean,
    older: MessageEntity?,
    joinTwoLineAbove: Boolean,
    joinTwoLineBelow: Boolean,
    joinTwoLineMentionAbove: Boolean,
    joinTwoLineMentionBelow: Boolean,
    formatTime: (Long) -> String,
    readMarkerTime: TimelineAnchor?,
    readMarkerLabel: String?,
    seam: RowSeam?,
    onLoadGap: (Long) -> Unit,
    senderIsFriend: Boolean,
    reactions: List<ReactionChip>,
    knownNicks: Set<String>,
    channelSenderPrefixes: Map<String, Char>,
    identityRules: IrcIdentityRules,
    onLongPress: (MessageEntity) -> Unit,
    onReadMessage: ((MessageEntity) -> Unit)?,
    onReply: (MessageEntity) -> Unit,
    swipeToReplyEnabled: Boolean,
    onReact: (MessageEntity, String) -> Unit,
    onOpenReactions: ((MessageEntity) -> Unit)?,
    onOpenMedia: (url: String, isVideo: Boolean) -> Unit,
    onRetry: (MessageEntity) -> Unit,
    canRetry: Boolean,
    onDelete: (MessageEntity) -> Unit,
    failedDeleteTarget: MutableState<Long?>,
    loadPreview: suspend (String, Long?) -> LinkPreview?,
    showImages: Boolean,
    showLinkPreviews: Boolean,
    richContentGate: State<Boolean>,
    viewport: PreviewViewport,
    activeBody: Boolean,
    imeAnimating: State<Boolean>,
    cachedPreview: (String, Long?) -> CachedLinkPreview?,
    loadAudioMetadata: suspend (String, Long?) -> AudioMetadata?,
    cachedAudioMetadata: (String) -> CachedAudioMetadata?,
    audioPlaybackState: AudioPlaybackState,
    audioWaveforms: Map<String, AudioWaveform>,
    audioCacheStatuses: Map<String, AudioCacheStatus>,
    onAudioToggle: (AudioPlaybackRequest) -> Unit,
    onAudioCacheInspect: (AudioAttachment) -> Unit,
    onAudioSeek: (AudioAttachment, Long) -> Unit,
    voiceTranscripts: Map<String, VoiceTranscriptState>,
    voiceTranscriptionEnabled: Boolean,
    voiceTranscriptionReady: Boolean,
    onVoiceTranscribe: ((AudioPlaybackRequest, Boolean) -> Unit)?,
    onVoiceTranscriptionCancel: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onOpenPalette: (PaletteDocument, String) -> Unit,
    onSenderClick: (String) -> Unit,
    onSenderLongClick: (String) -> Unit,
    onMentionClick: ((String) -> Unit)?,
    onMentionLongClick: ((String) -> Unit)?,
    replyPreview: (ReplyTarget) -> StateFlow<ReplyPreviewState>,
    onReplyPreviewClick: (ReplyTarget) -> Unit,
    onCollapseFool: (() -> Unit)? = null,
    attachedFoolCard: Boolean = false,
    translation: InlineTranslation? = null,
    onDismissTranslation: (Long) -> Unit = {},
    animateSendRise: Boolean = false,
    contentMetrics: TimelineRowContentMetrics? = null,
    senderMetrics: TimelineRowContentMetrics? = null,
) {
    // The lazy list reverses item order, not a row's children. Render the divider before the first
    // unread bubble so the boundary is visually above that message.
    //
    // A null [older] means two different things in this function, and both are correct. The unread
    // and day rules below treat it as a REAL EDGE and draw: each is derived from this row's own
    // anchor, so an unloaded neighbor cannot change the answer — at worst the divider is redrawn
    // identically once the neighbor materializes. The seam ([rowSeam] → `seamAbove`) treats it as
    // UNKNOWN and abstains: a seam's slot is defined by the pair, so with no lower end the placement
    // is genuinely undecidable and a guess would visibly jump when the placeholder loads. Do not
    // unify them.
    val showNewDivider = showsUnreadDivider(msg, older, readMarkerTime)

    // Day separator when this message starts a new day relative to the older neighbor.
    val showDay =
        remember(msg.serverTime, older?.serverTime) {
            older == null || dayStart(msg.serverTime) != dayStart(older.serverTime)
        }

    val hasDivider = seam != null || showDay || showNewDivider
    val spacing = LocalSpacing.current
    val showSender = hasDivider || showsSender(msg, older, spacing.compact)
    val rawSender = msg.sender.ifBlank { fallbackSender.orEmpty() }
    val displaySender = timelineDisplaySender(rawSender, channelSenderPrefixes, identityRules, dickordEnabled)
    val gap = if (hasDivider || attachedFoolCard) 0.dp else bubbleGap(showSender, older != null, spacing)
    contentMetrics?.let { metrics ->
        val leadingGapPx = with(LocalDensity.current) { gap.roundToPx() }
        SideEffect { metrics.leadingGapPx = leadingGapPx }
    }

    if (!attachedFoolCard) {
        TimelineSeamDivider(msg, older, seam, onLoadGap)
        if (showDay) DaySeparator(timeMs = msg.serverTime)
        if (showNewDivider) {
            NewMessagesDivider(
                label = readMarkerLabel ?: stringResource(R.string.chat_new_messages),
                modifier = Modifier.testTag("chat_read_marker_divider"),
            )
        }
    }

    val replyTarget = msg.replyTarget()
    val reply = displayedReplyPreview(replyTarget, replyPreview, dickordEnabled)

    val callOptions = LocalCallCardOptions.current
    val parsed =
        remember(msg.text, callOptions.providerBases) {
            if (mayContainWebUrl(msg.text) || msg.text.contains("mumble://", ignoreCase = true)) {
                MessageUrlCache.resolve(msg.text, callOptions.providerBases)
            } else {
                null
            }
        }
    val callLinks = parsed?.calls.orEmpty()
    val visibleUrls = parsed?.urls?.gated(showImages, showLinkPreviews)
    val albumUrls = if (msg.kind == MessageKind.PRIVMSG) visibleUrls?.albumUrls.orEmpty() else emptyList()
    val mediaUrls = if (albumUrls.isEmpty()) visibleUrls?.mediaUrls.orEmpty() else emptyList()
    val linkUrl = visibleUrls?.metadataPreviewUrl(callLinks)
    val bodyConcealment = LocalFoolBodyConcealment.current
    val callPreview = visibleUrls?.callPreview(callLinks, callOptions.enabled && !bodyConcealment.concealed)
    val openCall = if (callPreview != null) rememberCallLinkOpener(onOpenLink) else null
    val immediateAudio = visibleUrls?.audio.orEmpty()
    val automaticRemoteMedia = LocalAutomaticRemoteMedia.current
    val canRequest = activeBody && linksEnabled && !selecting && !bodyConcealment.concealed && msg.id !in LocalStartupOutgoingIds.current
    val visible = { viewport.visible(msg.id, contentMetrics) }
    val inlineAutomatic =
        if (automaticRemoteMedia && (albumUrls.isNotEmpty() || mediaUrls.isNotEmpty())) {
            var admitted by remember(msg.id, msg.text, networkId, canRequest) { mutableStateOf(false) }
            if (canRequest) {
                LaunchedEffect(msg.id, msg.text, networkId, richContentGate) {
                    richContentGate.awaitReadable(visible)
                    admitted = true
                }
            }
            admitted
        } else {
            automaticRemoteMedia
        }
    var grantedLink by rememberSaveable(msg.id, networkId, linkUrl) { mutableStateOf<String?>(null) }
    val grantKey = remember(networkId, linkUrl) { linkUrl?.let { "$networkId:$it" } }
    val manualLinkMediaConsent = grantKey != null && grantedLink == grantKey
    val linkMediaAllowed = canRequest && (automaticRemoteMedia || manualLinkMediaConsent)
    val linkMediaConsent =
        remember(msg.id, grantKey, manualLinkMediaConsent) {
            RemoteMediaConsent(manualLinkMediaConsent) { grantedLink = grantKey }
        }
    val headCandidates = if (showLinkPreviews) parsed?.headCandidates.orEmpty() else emptyList()
    var headAudio by remember(msg.id, headCandidates, networkId) {
        mutableStateOf(headCandidates.mapNotNull { cachedAudioMetadata(it)?.metadata?.toAttachment() })
    }
    val latestCachedAudioMetadata by rememberUpdatedState(cachedAudioMetadata)
    val latestLoadAudioMetadata by rememberUpdatedState(loadAudioMetadata)
    LaunchedEffect(msg.id, headCandidates, networkId, linkMediaAllowed, automaticRemoteMedia, linkUrl, richContentGate) {
        if (headCandidates.isEmpty() || !linkMediaAllowed) return@LaunchedEffect
        val resolved =
            headCandidates
                .take(8)
                .mapNotNull { url ->
                    val cached = latestCachedAudioMetadata(url)
                    if (cached != null) {
                        cached.metadata
                    } else if (!automaticRemoteMedia && url != linkUrl) {
                        null
                    } else {
                        richContentGate.awaitReadable(visible)
                        try {
                            latestLoadAudioMetadata(url, networkId)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }
                }.map { it.toAttachment() }
        imeAnimating.awaitImeSettled()
        headAudio = resolved
    }
    val audioAttachments =
        remember(immediateAudio, headAudio) {
            (immediateAudio + headAudio).distinctBy { it.url }
        }
    val audioPreviewUrls =
        remember(immediateAudio, headAudio, hideInlineAudioLinks) {
            if (hideInlineAudioLinks) immediateAudio.map { it.displayUrl } + headAudio.map { it.displayUrl } else emptyList()
        }
    val messageText =
        remember(msg.text, audioAttachments) {
            displayTextForAudioMessage(msg.text, audioAttachments)
        }
    val renderedMessageText =
        if (selecting) {
            msg.ircFormattedText ?: msg.text
        } else if (callPreview?.replacesBody(msg.text) == true) {
            ""
        } else if (messageText == msg.text) {
            msg.ircFormattedText ?: messageText
        } else {
            messageText
        }
    val audioBodyBlank =
        remember(renderedMessageText, audioPreviewUrls) {
            if (audioPreviewUrls.isEmpty() || renderedMessageText.isBlank()) {
                renderedMessageText.isBlank()
            } else {
                linkifiedBody(renderedMessageText, Color.Unspecified, mentionsActive = false)
                    .withoutPreviewUrls(emptyList(), audioPreviewUrls)
                    .isBlank()
            }
        }
    val needsNoticePrefix = spacing.compact && showSender && (msg.kind == MessageKind.NOTICE || older?.kind == MessageKind.NOTICE)
    val standaloneAudio = !selecting && audioAttachments.isNotEmpty() && audioBodyBlank && reply == null && !needsNoticePrefix

    // A cached completion is rendered synchronously even while scrolling. A cache miss waits for
    // idle, then joins the repository's process-owned single-flight fetch. Null is a definitive
    // negative result, while transient failures render an explicit tap-to-retry state.
    // Keyed on networkId like the audio HEAD effect: the network identity selects the proxy route,
    // and a fetch made before it is known fails closed without poisoning a later retry.
    var previewState by remember(msg.id, linkUrl, networkId) {
        val cached = linkUrl?.let { cachedPreview(it, networkId) }
        mutableStateOf<PreviewState>(cached?.let { PreviewState.Done(it.preview) } ?: PreviewState.Awaiting)
    }
    var previewRetryToken by remember(msg.id, linkUrl, networkId) { mutableIntStateOf(0) }
    val latestCachedPreview by rememberUpdatedState(cachedPreview)
    LaunchedEffect(msg.id, linkUrl, networkId, linkMediaAllowed, previewRetryToken, richContentGate) {
        val url = linkUrl ?: return@LaunchedEffect
        if (previewState !is PreviewState.Awaiting || !linkMediaAllowed) return@LaunchedEffect
        latestCachedPreview(url, networkId)?.let {
            previewState = PreviewState.Done(it.preview)
            return@LaunchedEffect
        }
        richContentGate.awaitReadable(visible)
        if (previewState !is PreviewState.Awaiting) return@LaunchedEffect
        latestCachedPreview(url, networkId)?.let {
            previewState = PreviewState.Done(it.preview)
            return@LaunchedEffect
        }
        previewState = PreviewState.Loading
        try {
            val result =
                try {
                    PreviewState.Done(loadPreview(url, networkId))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    PreviewState.Failed
                }
            if (imeAnimating.value) {
                previewState = PreviewState.Awaiting
                imeAnimating.awaitImeSettled()
            }
            previewState = result
        } finally {
            if (previewState == PreviewState.Loading) previewState = PreviewState.Awaiting
        }
    }
    val preview = (previewState as? PreviewState.Done)?.preview?.withImageGate(showImages)
    val previewLoading = linkUrl != null && previewState is PreviewState.Loading
    val previewAwaiting = linkUrl != null && previewState is PreviewState.Awaiting
    val previewFailed = linkUrl != null && previewState is PreviewState.Failed
    val previewResolved = linkUrl != null && (previewState is PreviewState.Done || previewFailed)
    val formattedTime = remember(msg.serverTime, formatTime) { formatTime(msg.serverTime) }
    val openReactions = if (reactions.isNotEmpty()) onOpenReactions?.let { open -> { open(msg) } } else null
    // Ordinary rows stay on the hot scrolling path without even resolving the accessibility
    // string; mention state is immutable for a stored row and only the sparse highlighted rows
    // need it.
    val mentionDescription =
        if (mentionAttention) {
            stringResource(R.string.chat_message_mentions_you)
        } else {
            null
        }
    val readMessage =
        if (onReadMessage != null &&
            remember(msg.kind, msg.text) {
                (msg.kind == MessageKind.PRIVMSG || msg.kind == MessageKind.NOTICE || msg.kind == MessageKind.ACTION) &&
                    readAloudBody(msg.text).isNotBlank()
            }
        ) {
            onReadMessage
        } else {
            null
        }
    val onReadClick = readMessage?.let { read -> { read(msg) } }

    if (gap > 0.dp) Spacer(Modifier.height(gap))

    onCollapseFool?.let {
        FoolCollapseChip(
            sender = displaySender,
            tag = foolCollapseTag(msg.msgid, msg.id),
            onCollapse = it,
            showNormally = dimmed || io.github.trevarj.motd.ui.components.LocalFoolBodyConcealment.current.concealed,
        )
    }

    // Keep the stable ID/Reply semantics on original content, never on the painted translation host.
    val sourceModifier =
        Modifier.semantics {
            semanticsTestTag = messageTag(msg)
            mentionDescription?.let { stateDescription = it }
        }
    val sourceSwipeEnabled = swipeToReplyEnabled && !bodyConcealment.concealed && !selecting
    val measureBody = contentMetrics.takeUnless { bodyConcealment.concealed }
    if (measureBody == null && contentMetrics != null) {
        SideEffect { contentMetrics.senderBody = null }
    }
    val measureSender = senderMetrics.takeIf { rawSender.isNotBlank() && !bodyConcealment.concealed }
    if (senderMetrics != null) {
        val senderRow =
            if (measureSender == null) {
                null
            } else {
                TimelineSenderRow(
                    TimelineSender(rawSender, botDisplayName(displaySender, msg.isBot), msg.normalizedActor, msg.senderAccount, msg.isSelf),
                    opensGroup = showSender,
                    hasNick = showSender && !standaloneAudio,
                    hasLeadingDecoration = hasDivider || onCollapseFool != null || attachedFoolCard,
                )
            }
        SideEffect { senderMetrics.senderRow = senderRow }
    }
    val measureNick = remember(measureSender) { measureSender?.let { it::positionSenderNick } }
    val translatedSourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)? =
        if (translation != null) {
            { content ->
                SwipeToReplyContainer(modifier = sourceModifier, onReply = { onReply(msg) }, enabled = sourceSwipeEnabled) { rowModifier ->
                    Column(rowModifier) { content() }
                }
            }
        } else {
            null
        }
    val translationContent: (@Composable (Color) -> Unit)? =
        translation?.let { result -> { color -> InlineMessageTranslation(result, color) { onDismissTranslation(result.eventId) } } }
    val translationHostModifier = if (translation != null) Modifier.testTag("message_translation_host_${msg.id}") else Modifier
    val admittedTravel =
        if (animateSendRise) {
            val owner = LocalSendTravel.current
            remember(msg.id, owner) { if (standaloneAudio) null else owner?.ticketFor(msg.dedupKey) }
        } else {
            null
        }
    // A legacy replan keeps the row ID but replaces the payload. Drop its transform without replaying entry.
    val travelModifier =
        admittedTravel?.takeIf { !standaloneAudio && it.key == msg.dedupKey }?.let { Modifier.travelModifier(it, msg.id) } ?: Modifier
    val sendRise = if (animateSendRise && admittedTravel == null) Modifier.outgoingMessageRise(msg.id) else Modifier
    val pendingDraw =
        if (BuildConfig.BUILD_TYPE == "benchmark" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && msg.pendingLabel != null) {
            remember(msg.id) {
                var recorded = false
                Modifier.drawWithContent {
                    if (!recorded && Trace.isEnabled()) {
                        recorded = true
                        Trace.beginSection("motd pending bubble draw")
                        try {
                            drawContent()
                        } finally {
                            Trace.endSection()
                        }
                    } else {
                        drawContent()
                    }
                }
            }
        } else {
            Modifier
        }
    val audioOrigin =
        if (audioAttachments.isNotEmpty() && bufferId != null && networkId != null && conversationName != null) {
            AudioPlaybackOrigin(
                bufferId = bufferId,
                networkId = networkId,
                conversation = conversationName,
                sender = dickordNickLabel(msg.sender, dickordEnabled),
                isSelf = msg.isSelf,
                directMessage = directMessage,
                eventId = msg.id,
                msgid = msg.msgid,
                serverTime = msg.serverTime,
            )
        } else {
            null
        }
    val inlineAudioTranscriptionEnabled = !selecting && linksEnabled && !bodyConcealment.concealed
    val landing =
        if (msg.isSelf || msg.failed || msg.pendingLabel != null || bodyConcealment.concealed) {
            Modifier
        } else {
            Modifier.softLandingPayload(msg.id)
        }
    val source: @Composable (Modifier) -> Unit = { rowModifier ->
        Column(
            modifier =
                rowModifier
                    .fillMaxWidth()
                    .then(
                        if (measureBody != null) Modifier.onGloballyPositioned { measureBody.positionSenderBody(it) } else Modifier,
                    ).then(sendRise)
                    .then(landing),
        ) {
            val messageBubble: @Composable () -> Unit = {
                CompositionLocalProvider(
                    LocalCallInvitePreview provides callPreview,
                    LocalComposerDelivery provides msg.composerDelivery,
                    LocalChatLinksEnabled provides linksEnabled,
                    LocalAutomaticRemoteMedia provides inlineAutomatic,
                    LocalLinkMediaConsent provides linkMediaConsent,
                    LocalLinkPreviewActions provides linkUrl?.let { LinkPreviewActions(it, onReadClick, visible, richContentGate, linkMediaAllowed, canRequest) },
                    LocalLinkPreviewAwaiting provides previewAwaiting,
                    LocalLinkPreviewFailed provides previewFailed,
                    LocalAudioPlayerOwnsMessageMetadata provides audioAttachments.isNotEmpty(),
                    LocalTwoLineMentionShimmer provides mentionShimmer,
                    io.github.trevarj.motd.ui.components.LocalMessageSelection provides onSelectionDismiss.takeIf { selecting },
                    io.github.trevarj.motd.ui.components.LocalMessageActionsEnabled provides !selecting,
                    io.github.trevarj.motd.ui.components.LocalMessageSelectionBounds provides onSelectionBounds,
                ) {
                    MessageBubble(
                        // Per-message handle for long-press/react/reply/deep-jump. Prefer the stable
                        // server msgid; pending rows fall back to the local id for E2E selection.
                        modifier = Modifier,
                        sender = rawSender,
                        displaySender = displaySender,
                        networkId = networkId,
                        senderAccount = msg.senderAccount,
                        text = renderedMessageText,
                        timeMs = msg.serverTime,
                        formattedTime = formattedTime,
                        isSelf = msg.isSelf,
                        isBot = msg.isBot,
                        kind = msg.kind,
                        showSender = showSender,
                        joinTwoLineAbove = joinTwoLineAbove && !hasDivider,
                        joinTwoLineBelow = joinTwoLineBelow && audioAttachments.isEmpty(),
                        joinTwoLineMentionAbove = joinTwoLineMentionAbove,
                        joinTwoLineMentionBelow = joinTwoLineMentionBelow,
                        onSenderPositioned = measureNick,
                        hasMention = mentionAttention,
                        highlightNick = msg.highlightNick,
                        highlightCaseMapping = msg.highlightCaseMapping,
                        originalText = selecting || messageText == msg.text,
                        dimmed = dimmed,
                        senderIsFriend = senderIsFriend,
                        failed = msg.failed,
                        // Subtle "sending…" state before the 30s failure flip.
                        pending = msg.pendingLabel != null,
                        reply = reply,
                        onReplyClick =
                            if (reply is ReplyPreviewData && replyTarget != null) {
                                { onReplyPreviewClick(replyTarget) }
                            } else {
                                null
                            },
                        mediaUrls = mediaUrls,
                        albumUrls = albumUrls,
                        audioPreviewUrls = audioPreviewUrls,
                        linkPreview = preview,
                        linkPreviewLoading = previewLoading,
                        linkPreviewResolved = previewResolved || previewAwaiting,
                        reactions = reactions,
                        knownNicks = knownNicks,
                        identityRules = identityRules,
                        onLongPress = { onLongPress(msg) },
                        onClick = onReadClick,
                        onClickLabel = if (readMessage != null) stringResource(R.string.read_aloud_message) else null,
                        // Pass the entity, not just msgid: the VM handles pending reactions uniformly.
                        onReact = { emoji -> onReact(msg, emoji) },
                        onOpenReactions = openReactions,
                        onOpenMedia = onOpenMedia,
                        onLinkPreviewClick = openPreview@{
                            if (openCall != null && callPreview != null) {
                                openCall(callPreview.url)
                                return@openPreview
                            }
                            when (previewState) {
                                PreviewState.Awaiting -> {
                                    linkMediaConsent.grant()
                                }

                                PreviewState.Failed -> {
                                    if (!automaticRemoteMedia) linkMediaConsent.grant()
                                    previewState = PreviewState.Awaiting
                                    previewRetryToken++
                                }

                                else -> {
                                    if (preview?.palette != null) {
                                        if (!selecting) linkUrl?.let { onOpenPalette(preview.palette, it) }
                                    } else if (preview?.isDirectVideo == true) {
                                        linkUrl?.let { onOpenMedia(it, true) }
                                    } else if (preview?.imageUrl == preview?.url && preview?.description?.startsWith("image/", ignoreCase = true) == true) {
                                        onOpenMedia(preview.url, false)
                                    } else {
                                        linkUrl?.let(onOpenLink)
                                    }
                                }
                            }
                        },
                        // Self names stay inert; nickname holds do not replace message actions.
                        onSenderClick = if (msg.isSelf) null else ({ onSenderClick(msg.sender) }),
                        onSenderLongClick = if (msg.isSelf) null else ({ onSenderLongClick(msg.sender) }),
                        onMentionClick = onMentionClick,
                        onMentionLongClick = onMentionLongClick,
                        sourceWrapper = translatedSourceWrapper,
                        trailingContent = translationContent.takeUnless { standaloneAudio },
                        containerModifier = pendingDraw.then(if (standaloneAudio) Modifier else travelModifier.then(translationHostModifier)),
                    )
                }
            }
            if (headCandidates.isNotEmpty()) {
                // An extensionless URL may resolve into standalone audio after HEAD
                // metadata arrives. Shrink the provisional bubble while the player grows.
                AnimatedVisibility(
                    visible = !standaloneAudio,
                    enter =
                        expandVertically(
                            animationSpec = MotdMotion.contentSize,
                            expandFrom = Alignment.Bottom,
                        ) + fadeIn(MotdMotion.microFadeIn),
                    exit =
                        shrinkVertically(
                            animationSpec = MotdMotion.contentSize,
                            shrinkTowards = Alignment.Bottom,
                        ) + fadeOut(MotdMotion.microFadeOut),
                ) {
                    messageBubble()
                }
            } else if (!standaloneAudio) {
                messageBubble()
            }
            AudioAttachmentPlayers(
                attachments = audioAttachments,
                playbackState = audioPlaybackState,
                derivedWaveforms = audioWaveforms,
                cacheStatuses = audioCacheStatuses,
                networkId = networkId,
                isSelf = msg.isSelf,
                dimmed = dimmed,
                formattedTime = formattedTime,
                pending = msg.pendingLabel != null,
                failed = msg.failed,
                origin = audioOrigin,
                transcripts = voiceTranscripts,
                transcriptionEnabled = voiceTranscriptionEnabled,
                transcriptionReady = voiceTranscriptionReady,
                inlineTranscriptionEnabled = inlineAudioTranscriptionEnabled,
                onTranscribe = onVoiceTranscribe,
                onCancelTranscription = onVoiceTranscriptionCancel,
                onToggle = { attachment, routeNetworkId ->
                    onAudioToggle(AudioPlaybackRequest(attachment, routeNetworkId, audioOrigin))
                },
                onInspectCache = onAudioCacheInspect,
                onSeek = onAudioSeek,
                onMessageActions = { onLongPress(msg) },
                onClick = if (standaloneAudio) readMessage?.let { read -> { read(msg) } } else null,
                onClickLabel = if (standaloneAudio && readMessage != null) stringResource(R.string.read_aloud_message) else null,
                reactions = if (standaloneAudio) reactions else emptyList(),
                onReact = { emoji -> onReact(msg, emoji) },
                onOpenReactions = openReactions,
                trailingContent = translationContent.takeIf { standaloneAudio },
                sourceWrapper =
                    if (translation != null) {
                        { index, content ->
                            if (standaloneAudio && index == 0) {
                                translatedSourceWrapper?.invoke(content)
                            } else {
                                SwipeToReplyContainer(onReply = { onReply(msg) }, enabled = sourceSwipeEnabled) { audioModifier ->
                                    Column(audioModifier) { content() }
                                }
                            }
                        }
                    } else {
                        null
                    },
            )
        }
    }
    if (translation == null) {
        SwipeToReplyContainer(modifier = sourceModifier, onReply = { onReply(msg) }, enabled = sourceSwipeEnabled, content = source)
    } else {
        source(Modifier)
    }
    // The outer gate keeps the Transition holder off ordinary rows: only pending or failed rows
    // compose the AnimatedVisibility, and pending stays in the gate so the pending -> failed flip
    // (and a retry back to pending) animates instead of remounting. A historical failed row first
    // composes with visible = true and renders statically.
    if (msg.failed || msg.pendingLabel != null) {
        AnimatedVisibility(
            visible = msg.failed,
            enter =
                expandVertically(animationSpec = MotdMotion.contentSize) +
                    fadeIn(MotdMotion.microFadeIn),
            exit =
                shrinkVertically(animationSpec = MotdMotion.contentSize) +
                    fadeOut(MotdMotion.microFadeOut),
        ) {
            RetryRow(
                failed = msg.failed,
                messageId = msg.id,
                uncertain = msg.composerDelivery == ComposerDelivery.UNCERTAIN,
                deleteTarget = failedDeleteTarget,
                onRetry = if (canRetry) ({ onRetry(msg) }) else null,
                onDelete = { onDelete(msg) },
            )
        }
    }
}

private val quietEbooksWhitespace = Regex("\\s+")

private fun Resources.quietEbooksPreview(text: String): String {
    val line = text.replace(quietEbooksWhitespace, " ").trim()
    val search = listOf("@Search ", "@Searchook ").firstOrNull { line.startsWith(it, ignoreCase = true) }
    if (search != null) return getString(R.string.chat_ebooks_quiet_search, line.drop(search.length).trim())
    if (line.startsWith("File request:", ignoreCase = true)) return getString(R.string.chat_ebooks_quiet_request, line.substringAfter(':').trim())
    if (line.startsWith("!") && " | " in line) return getString(R.string.chat_ebooks_quiet_request, line.substringAfter(" | ").trim())
    return line
}

/** Keep the Paging slot, dividers and stable message identity while deferring the full bubble. */
@Composable
private fun QuietEbooksMessageRow(
    msg: MessageEntity,
    older: MessageEntity?,
    readMarkerTime: TimelineAnchor?,
    readMarkerLabel: String?,
    seam: RowSeam?,
    onLoadGap: (Long) -> Unit,
    attachedFoolCard: Boolean,
    onExpand: () -> Unit,
) {
    if (!attachedFoolCard) {
        TimelineSeamDivider(msg, older, seam, onLoadGap)
        if (older == null || dayStart(msg.serverTime) != dayStart(older.serverTime)) {
            DaySeparator(timeMs = msg.serverTime)
        }
        if (showsUnreadDivider(msg, older, readMarkerTime)) {
            NewMessagesDivider(
                label = readMarkerLabel ?: stringResource(R.string.chat_new_messages),
                modifier = Modifier.testTag("chat_read_marker_divider"),
            )
        }
    }
    val resources = LocalResources.current
    val preview = remember(msg.text, resources.configuration.locales) { resources.quietEbooksPreview(msg.text) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(messageTag(msg))
                .combinedClickable(onClick = onExpand, onLongClick = onExpand)
                .heightIn(min = 32.dp)
                .padding(horizontal = LocalSpacing.current.messageOuterHPad, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.chat_ebooks_quiet_sender, msg.sender, preview),
            modifier = Modifier.testTag("chat_ebooks_quiet_${msg.id}"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FoolTimelineRow(
    msg: MessageEntity,
    modifier: Modifier = Modifier,
    older: MessageEntity?,
    readMarkerTime: TimelineAnchor?,
    readMarkerLabel: String?,
    seam: RowSeam?,
    onLoadGap: (Long) -> Unit,
    content: @Composable () -> Unit,
) {
    // Same divided convention as MessageRow: a null [older] is a real edge for the unread and day
    // rules (both derived from this row alone) and an unknown one for the seam (defined by the pair).
    val showNewDivider =
        readMarkerTime != null &&
            msg.timelineAnchor() > readMarkerTime &&
            (older == null || older.timelineAnchor() <= readMarkerTime)
    val showDay =
        remember(msg.serverTime, older?.serverTime) {
            older == null || dayStart(msg.serverTime) != dayStart(older.serverTime)
        }

    // Column so the placeholder row and any dividers stack vertically rather than overlapping (a bare
    // item slot stacks its children like a Box).
    Column(modifier = modifier.fillMaxWidth()) {
        TimelineSeamDivider(msg, older, seam, onLoadGap)
        if (showDay) DaySeparator(timeMs = msg.serverTime)
        if (showNewDivider) {
            NewMessagesDivider(
                label = readMarkerLabel ?: stringResource(R.string.chat_new_messages),
                modifier = Modifier.testTag("chat_read_marker_divider"),
            )
        }
        content()
    }
}

/** Body-free affordance shared with the Mentions feed's exact-message route. */
@Composable
internal fun FoolPlaceholder(
    sender: String,
    modifier: Modifier = Modifier,
    onExpand: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            modifier
                .padding(horizontal = LocalSpacing.current.messageOuterHPad)
                .heightIn(min = 48.dp)
                .combinedClickable(role = Role.Button, onClick = onExpand, onLongClick = onExpand),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier =
                Modifier
                    .heightIn(min = 28.dp)
                    .background(colors.surfaceContainerLow, shape)
                    .border(1.dp, colors.outlineVariant, shape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.VisibilityOff,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.chat_fool_hidden, sender),
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface,
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private val FoolCardShape = RoundedCornerShape(8.dp)

@Composable
internal fun FoolMessageCard(
    sender: String,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    onResizeRunningChanged: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(4.dp)
            .then(modifier)
            .clip(FoolCardShape)
            .border(1.dp, colors.outlineVariant, FoolCardShape),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .testTag(tag)
                    .combinedClickable(role = Role.Button, onClick = onToggle, onLongClick = onToggle.takeUnless { expanded })
                    .background(colors.surfaceContainerHigh)
                    .then(headerModifier)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.VisibilityOff,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(if (expanded) R.string.chat_fool_collapse else R.string.chat_fool_hidden, sender),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurface,
            )
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
        val sizeMotion =
            if (onResizeRunningChanged == null) {
                Modifier.animateContentSize(MotdMotion.contentSize, alignment = Alignment.TopStart)
            } else {
                Modifier.animateTimelineContentSize(Alignment.TopStart, onResizeRunningChanged)
            }
        Column(Modifier.fillMaxWidth().then(sizeMotion)) {
            if (expanded) {
                HorizontalDivider(color = colors.outlineVariant)
                content()
            }
        }
    }
}

/**
 * Tap-to-re-collapse chip drawn above an expanded fool's bubble. Owns a separate
 * tap target so the bubble's long-press and link taps stay intact.
 */
@Composable
internal fun FoolCollapseChip(
    sender: String,
    tag: String,
    modifier: Modifier = Modifier,
    showNormally: Boolean = false,
    onCollapse: () -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(tag)
                .clickable { onCollapse() }
                .alpha(0.7f)
                .padding(horizontal = LocalSpacing.current.messageOuterHPad, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.VisibilityOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = stringResource(if (showNormally) R.string.chat_fool_show_normally else R.string.chat_fool_collapse, sender),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

const val CHAT_HISTORY_RETRY_TAG = "chat_history_retry"
const val CHAT_HISTORY_LOADING_TAG = "chat_history_loading"
const val CHAT_HISTORY_LOAD_OLDER_TAG = "chat_history_load_older"
const val CHAT_HISTORY_MORE_TAG = "chat_history_more"

/** Height of the shimmer footer (12dp padding + 20dp indicator + 12dp padding). */
private val HistoryFooterHeight = 44.dp

/**
 * Debounces the raw append footer state so a PagingSource generation swap cannot flick the footer.
 *
 * Driven off the frame clock rather than a wall clock, which keeps [FooterStatePresenter] pure and
 * lets instrumentation step the windows with `mainClock`. Frames are pulled only while a decision is
 * still pending; once the presenter agrees with the raw state the effect stops.
 */
@Composable
fun rememberFooterUiState(raw: ChatHistoryUiState): ChatHistoryUiState {
    val presenter = remember { FooterStatePresenter() }
    // The presenter starts from Hidden, so an initial Loading must not paint a spinner for the one
    // frame before the effect first resolves it.
    var resolved by remember { mutableStateOf(if (raw == ChatHistoryUiState.Loading) ChatHistoryUiState.Hidden else raw) }
    LaunchedEffect(raw) {
        while (true) {
            val settled = presenter.resolve(raw, withFrameMillis { it })
            resolved = settled
            if (settled == raw) break
        }
    }
    return resolved
}

/**
 * Older-end paging footer. Scroll-driven APPEND drives history automatically, so the footer only
 * renders the shimmer for a page actually in flight, a static "more exists" line for an armed
 * ladder, a retry affordance for recoverable errors, or a terminal status line. Only persisted
 * protocol completion may render the beginning-of-history claim.
 */
@Composable
fun ChatHistoryFooter(
    state: ChatHistoryUiState,
    onRetry: () -> Unit,
) {
    when (state) {
        ChatHistoryUiState.Hidden -> {}

        ChatHistoryUiState.Loading -> {
            androidx.compose.foundation.layout.Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = HistoryFooterHeight)
                        .padding(vertical = 12.dp)
                        .testTag(CHAT_HISTORY_LOADING_TAG),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
        }

        // Armed, not fetching: a slim static line, sized exactly like the shimmer box so swapping
        // between the two never reflows the rows above it.
        ChatHistoryUiState.Armed -> {
            HistoryStatusText(
                R.string.chat_history_footer_more,
                modifier = Modifier.heightIn(min = HistoryFooterHeight).testTag(CHAT_HISTORY_MORE_TAG),
            )
        }

        ChatHistoryUiState.Retry -> {
            HistoryRetryFooter(
                text = stringResource(R.string.chat_history_error),
                onRetry = onRetry,
            )
        }

        // Sits directly above the oldest message in the reversed list, where the reader who wants
        // more history is already looking, and re-arms the same APPEND the ladder stopped on.
        ChatHistoryUiState.LoadOlder -> {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = 48.dp).testTag(CHAT_HISTORY_LOAD_OLDER_TAG),
                ) {
                    Text(stringResource(R.string.chat_history_load_older))
                }
            }
        }

        is ChatHistoryUiState.Unavailable -> {
            HistoryStatusText(
                if (state.offline) {
                    R.string.chat_history_footer_offline
                } else {
                    R.string.chat_history_footer_negotiating
                },
            )
        }

        ChatHistoryUiState.Unsupported -> {
            HistoryStatusText(R.string.chat_history_footer_unsupported)
        }

        ChatHistoryUiState.ConfirmedStart -> {
            HistoryStatusText(R.string.chat_history_start)
        }
    }
}

@Composable
private fun HistoryStatusText(
    textRes: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryRetryFooter(
    text: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(
            colors = readableTextButtonColors(),
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp).testTag(CHAT_HISTORY_RETRY_TAG),
        ) {
            Text(stringResource(R.string.chat_retry))
        }
    }
}

@Composable
private fun RetryRow(
    failed: Boolean,
    messageId: Long,
    uncertain: Boolean,
    deleteTarget: MutableState<Long?>,
    onRetry: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val background = scheme.surfaceContainer
    if (failed && deleteTarget.value == messageId) {
        val title = stringResource(R.string.chat_delete_failed_title)
        val dismiss = { if (deleteTarget.value == messageId) deleteTarget.value = null }
        BackHandler(onBack = dismiss)
        DisposableEffect(deleteTarget, messageId) {
            onDispose(dismiss)
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LocalSpacing.current.messageOuterHPad)
                    .wrapContentWidth(Alignment.End)
                    .widthIn(max = 320.dp)
                    .background(background, MaterialTheme.shapes.large)
                    .semantics {
                        paneTitle = title
                        testTagsAsResourceId = true
                    }.padding(start = 12.dp, top = 12.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
            )
            Text(
                stringResource(R.string.chat_delete_failed_body),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = dismiss,
                    colors = readableTextButtonColors(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("chat_failed_delete_cancel"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                TextButton(
                    onClick = {
                        if (deleteTarget.value == messageId) {
                            dismiss()
                            onDelete()
                        }
                    },
                    colors = readableTextButtonColors(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("chat_failed_delete_confirm"),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            }
        }
        return
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = LocalSpacing.current.messageOuterHPad)
                .wrapContentWidth(Alignment.End)
                .background(background, CircleShape)
                .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(if (uncertain) R.string.chat_delivery_uncertain else R.string.chat_not_sent),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.readableForeground(scheme.error, background),
        )
        Spacer(Modifier.size(4.dp))
        if (onRetry != null) {
            IconButton(
                onClick = onRetry,
                enabled = failed,
                modifier = Modifier.size(48.dp).testTag("chat_failed_retry"),
                colors = IconButtonDefaults.iconButtonColors(contentColor = scheme.readableForeground(scheme.primary, background)),
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.chat_retry),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        IconButton(
            onClick = { deleteTarget.value = messageId },
            enabled = failed,
            modifier = Modifier.size(48.dp).testTag("chat_failed_delete"),
            colors = IconButtonDefaults.iconButtonColors(contentColor = scheme.readableForeground(scheme.onSurfaceVariant, background)),
        ) {
            Icon(
                Icons.Filled.DeleteOutline,
                contentDescription = stringResource(R.string.chat_delete_failed),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
