package io.github.trevarj.motd.ui.chatlist

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Anchor
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.displayTextForAudioMessage
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.audio.parseAudioAttachments
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.prefs.BadgePresentation
import io.github.trevarj.motd.data.prefs.MentionBadgeStyle
import io.github.trevarj.motd.data.prefs.MutedUnreadBadgeStyle
import io.github.trevarj.motd.data.prefs.UnreadBadgeStyle
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.dickord.dickordChannelLabel
import io.github.trevarj.motd.dickord.dickordNickLabel
import io.github.trevarj.motd.dickord.isDickordChannel
import io.github.trevarj.motd.dickord.isDickordPortalConversation
import io.github.trevarj.motd.dickord.isDickordRelayNick
import io.github.trevarj.motd.profile.ProfileKey
import io.github.trevarj.motd.service.PresenceState
import io.github.trevarj.motd.ui.components.AdvertisedActivityDot
import io.github.trevarj.motd.ui.components.Avatar
import io.github.trevarj.motd.ui.components.HistoryIncompleteBadge
import io.github.trevarj.motd.ui.components.HistorySyncSpinner
import io.github.trevarj.motd.ui.components.MESSAGE_TEXT_CONTRAST
import io.github.trevarj.motd.ui.components.MentionBadge
import io.github.trevarj.motd.ui.components.NetworkChip
import io.github.trevarj.motd.ui.components.SenderLabel
import io.github.trevarj.motd.ui.components.TypingIndicatorRow
import io.github.trevarj.motd.ui.components.UnreadBadge
import io.github.trevarj.motd.ui.components.avatarsHidden
import io.github.trevarj.motd.ui.components.typingText
import io.github.trevarj.motd.ui.profile.ircIdentityLabels
import io.github.trevarj.motd.ui.profile.rememberIrcProfile
import io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability
import io.github.trevarj.motd.ui.theme.LocalBadgePresentation
import io.github.trevarj.motd.ui.theme.LocalChatCardCornerStyle
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readingInk
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.flow.StateFlow
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal data class ChatListBadgeState(
    val mutedActivity: Int? = null,
    val mentions: Int? = null,
    val unread: Int? = null,
    val mutedActivityIncomplete: Boolean = false,
    val mentionsIncomplete: Boolean = false,
    val unreadIncomplete: Boolean = false,
    /**
     * Discovery says this room has activity the device has not fetched yet, and no local row backs
     * a count. Shown as a dot rather than a number: a count would be invented.
     */
    val advertisedActivity: Boolean = false,
    /**
     * Fetched history stops above the read anchor. This leaves coverage unresolved without claiming
     * that the missing interval contains chat activity.
     */
    val historyIncomplete: Boolean = false,
) {
    val recoveryNeeded: Boolean get() = advertisedActivity || historyIncomplete
}

internal enum class ChatListRowVisualState { DEFAULT, UNREAD, ACTIVE, SELECTED }

internal fun chatListRowVisualState(
    selected: Boolean,
    active: Boolean,
    unread: Boolean,
): ChatListRowVisualState =
    when {
        selected -> ChatListRowVisualState.SELECTED
        active -> ChatListRowVisualState.ACTIVE
        unread -> ChatListRowVisualState.UNREAD
        else -> ChatListRowVisualState.DEFAULT
    }

internal fun chatListRowContainer(
    state: ChatListRowVisualState,
    scheme: ColorScheme,
): Color =
    when (state) {
        ChatListRowVisualState.SELECTED -> scheme.secondaryContainer

        ChatListRowVisualState.ACTIVE -> scheme.primaryContainer

        ChatListRowVisualState.UNREAD -> lerp(scheme.surface, scheme.primaryContainer, 0.20f)

        // Alpha-zero surface, not Color.Transparent: the row's colorFade interpolates color channels
        // independently of alpha, and Color.Transparent is transparent BLACK — fading a tint from it
        // dragged every unread/select transition through a semi-opaque dark blend, which flashed the
        // row dark each time a message landed. Alpha 0 still draws nothing, so resting rows render
        // exactly as before over any backing.
        ChatListRowVisualState.DEFAULT -> scheme.surface.copy(alpha = 0f)
    }

/**
 * The advertised cue only ever stands IN for a count, never beside one: once a real unread count
 * exists the dot would be redundant noise, and by then the fetched rows have usually caught the
 * room up anyway. A fetched interval that remains incomplete gets its own history cue instead of
 * impersonating unread activity. A muted row keeps its subdued treatment and shows neither cue.
 */
internal fun chatListBadgeState(row: ChatListRow): ChatListBadgeState =
    ChatListBadgeState(
        mutedActivity = row.unreadCount.takeIf { row.muted && it > 0 },
        mentions = row.eligibleMentionCount.takeIf { it > 0 },
        unread = row.unreadCount.takeIf { !row.muted && it > 0 },
        mutedActivityIncomplete = row.muted && row.unreadCountIncomplete,
        mentionsIncomplete = row.eligibleMentionIncomplete,
        unreadIncomplete = !row.muted && row.unreadCountIncomplete,
        advertisedActivity = !row.muted && row.advertisedUnread && row.unreadCount == 0,
        historyIncomplete = !row.muted && row.unreadCountIncomplete && row.unreadCount == 0 && !row.advertisedUnread,
    )

internal sealed interface ChatListMessagePreview {
    data class Text(
        val value: String,
    ) : ChatListMessagePreview

    data class Voice(
        val durationMs: Long?,
    ) : ChatListMessagePreview
}

internal fun chatListMessagePreview(text: String?): ChatListMessagePreview {
    val value = text.orEmpty()
    val attachments = parseAudioAttachments(value)
    val voice =
        attachments.singleOrNull()?.takeIf { attachment ->
            attachment.voice && displayTextForAudioMessage(value, attachments).isBlank()
        }
    return voice?.let { ChatListMessagePreview.Voice(it.durationMs) }
        ?: ChatListMessagePreview.Text(value)
}

internal fun chatListPreviewSender(
    type: BufferType,
    messageText: String?,
    sender: String?,
): String? =
    sender?.takeIf {
        // System events use an empty sender, which must not leave an empty label chip.
        type == BufferType.CHANNEL && messageText != null && it.isNotBlank()
    }

private val ChatCardMetadataWidth = Modifier.chatCardWidthShare(4)
private val ChatCardBadgeWidth = Modifier.chatCardWidthShare(3)
private val ChatCardPrioritySize = 14.dp
private val ChatCardPriorityGap = 4.dp
private val ChatCardTimestampWidths = List(3) { count -> Modifier.chatCardWidthShare(4, priorityCount = count) }

private fun Modifier.chatCardWidthShare(
    divisor: Int,
    priorityCount: Int = 0,
): Modifier =
    layout { measurable, constraints ->
        val metadataConstraints =
            if (constraints.hasBoundedWidth) {
                val priorityWidth = if (priorityCount == 0) 0 else priorityCount * (ChatCardPrioritySize.roundToPx() + ChatCardPriorityGap.roundToPx())
                val maxWidth = constraints.maxWidth / divisor + priorityWidth
                constraints.copy(maxWidth = maxWidth.coerceIn(constraints.minWidth, constraints.maxWidth))
            } else {
                constraints
            }
        val placeable = measurable.measure(metadataConstraints)
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

/**
 * One chat-list row: avatar, display name, supporting network/last-message line, relative time, and
 * unread/mention badges. Muted rows use subdued semantic colors with a bell-off glyph.
 * Anchor and pin markers sit before the time, independently of unread and mention badges.
 *
 * Friend rows keep a trailing [Icons.Filled.Star] and nick-colored titles.
 */
@Composable
fun ChatListRowItem(
    row: ChatListRow,
    showNetworkChip: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFriend: Boolean = false,
    presence: PresenceState? = null,
    selected: Boolean = false,
    active: Boolean = false,
    syncIndicator: ChatListSyncIndicator = ChatListSyncIndicator.NONE,
    activityRecoveryInProgress: Boolean = false,
    displayTitle: String? = null,
    showDickordBadge: Boolean = true,
    avatarName: String = row.displayName,
    avatarIsChannel: Boolean = row.type == BufferType.CHANNEL,
    avatarModel: String? = row.avatarOverrideModel,
    interactionsEnabled: Boolean = true,
    showIrcProfile: Boolean = false,
    typingNicks: StateFlow<List<String>>? = null,
    onPreview: ((Long) -> Unit)? = null,
    showComposerSignals: Boolean = false,
    showSendStatus: Boolean = false,
    directMessageBadges: Boolean = row.type == BufferType.QUERY,
    badgeBacking: Color = MaterialTheme.colorScheme.surface,
) {
    // Resolved per-nick color (also used to tint the friend star), matching sender coloring.
    val nickColor = LocalNickColors.current.nick(row.displayName, MaterialTheme.colorScheme.onSurfaceVariant)
    val spacing = LocalSpacing.current
    val dickordEnabled = LocalDickordLabsEnabled.current
    val activeDickordChannel = dickordEnabled && isDickordChannel(row.displayName)
    val profileNetwork =
        row.networkId.takeIf {
            showIrcProfile && displayTitle == null &&
                when (row.type) {
                    BufferType.CHANNEL -> !isDickordChannel(row.displayName)
                    BufferType.QUERY -> !isDickordRelayNick(row.displayName)
                    else -> false
                }
        }
    val displayName = rememberIrcProfile(profileNetwork, row.displayName)[ProfileKey.DISPLAY_NAME]
    val profileLabels = displayName?.let { ircIdentityLabels(row.displayName, it) }
    val queryPresence = presence.takeIf { row.type == BufferType.QUERY }
    val isUnread = !row.muted && row.unreadCount > 0
    val visualState = chatListRowVisualState(selected, active, isUnread)
    // Ease select/deselect, unread clearing, and the active highlight moving between rows. Rows
    // are keyed by bufferId, so recycling can never cross-fade one buffer's tint into another's.
    val rowContainer by animateColorAsState(
        targetValue = chatListRowContainer(visualState, MaterialTheme.colorScheme),
        animationSpec = MotdMotion.colorFade,
        label = "chatlist_row_container",
    )
    val paintedRow = rowContainer.compositeOver(MaterialTheme.colorScheme.surface)
    val readingInk = readingInk(MaterialTheme.colorScheme)
    val adjustReadability = LocalAdjustPaletteReadability.current || visualState != ChatListRowVisualState.DEFAULT
    val readingColor =
        remember(readingInk, paintedRow, adjustReadability) {
            if (adjustReadability) ensureContrast(readingInk, listOf(paintedRow), MESSAGE_TEXT_CONTRAST) else readingInk
        }
    // Read previews stay subdued without sacrificing readable contrast on the painted row.
    val previewColor =
        remember(isUnread, readingColor, paintedRow) {
            if (isUnread) readingColor else ensureContrast(readingColor.copy(alpha = 0.65f).compositeOver(paintedRow), listOf(paintedRow))
        }
    val activeIndicator = MaterialTheme.colorScheme.primary
    val hideAvatar = avatarsHidden()
    val presenceDescription =
        queryPresence?.let {
            stringResource(
                when (it) {
                    PresenceState.ONLINE -> R.string.presence_online
                    PresenceState.OFFLINE -> R.string.presence_offline
                    PresenceState.UNKNOWN -> R.string.presence_unknown
                },
            )
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(LocalChatCardCornerStyle.current.cornerRadius(16.dp)))
                .background(rowContainer)
                .drawBehind {
                    if (active) {
                        val width = 3.dp.toPx()
                        val height = size.height * 0.58f
                        drawRoundRect(
                            color = activeIndicator,
                            topLeft = Offset(if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width, (size.height - height) / 2f),
                            size = Size(width, height),
                            cornerRadius = CornerRadius(width / 2f),
                        )
                    }
                }
                // Per-buffer handle so the harness selects a specific row (display names collide).
                .testTag("chatlist_row_${row.bufferId}")
                .semantics { this.selected = selected || active }
                .then(if (interactionsEnabled) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier)
                .defaultMinSize(minHeight = 48.dp)
                .then(
                    if (presenceDescription != null) {
                        Modifier.semantics { stateDescription = presenceDescription }
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 12.dp, vertical = spacing.chatListVPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!hideAvatar) {
            PresenceAvatar(
                name = avatarName,
                isChannel = avatarIsChannel,
                networkId = row.networkId,
                conversationModel = avatarModel,
                channelTarget = row.displayName,
                presence = queryPresence,
                size = spacing.chatListAvatar,
                modifier =
                    if (interactionsEnabled && onPreview != null && row.type != BufferType.SERVER) {
                        Modifier
                            .testTag("chatlist_preview_avatar_${row.bufferId}")
                            .semantics { contentDescription = row.displayName }
                            .combinedClickable(
                                onClick = onClick,
                                onClickLabel = stringResource(R.string.gesture_action_open_chat),
                                onLongClick = { onPreview(row.bufferId) },
                                onLongClickLabel = stringResource(R.string.chat_peek),
                            )
                    } else {
                        Modifier
                    },
            )
            Spacer(Modifier.width(12.dp))
        }
        val previewTime = row.previewTime
        val priorityCount = (if (row.anchorOrder != null) 1 else 0) + (if (row.pinned) 1 else 0)
        Column(modifier = Modifier.weight(1f)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val alignTime = if (previewTime != null) Modifier.alignByBaseline() else Modifier
                Row(modifier = Modifier.weight(1f).then(alignTime), verticalAlignment = Alignment.CenterVertically) {
                    if (hideAvatar && queryPresence != null) {
                        PresenceBadge(
                            visual = presenceBadgeVisual(queryPresence),
                            tag = "chatlist_presence_${queryPresence.name.lowercase()}",
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                    val typography = MaterialTheme.typography.titleMedium
                    val titleStyle = remember(typography) { typography.copy(textDirection = TextDirection.Content) }
                    Text(
                        text = displayTitle ?: profileLabels?.first ?: dickordChannelLabel(row.displayName, dickordEnabled),
                        style = titleStyle,
                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Medium,
                        color = readingColor,
                        maxLines = if (with(LocalDensity.current) { titleStyle.fontSize.toDp() >= 24.dp }) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isFriend) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            modifier = Modifier.padding(start = 4.dp).size(14.dp),
                            tint = if (row.muted) MaterialTheme.colorScheme.onSurfaceVariant else nickColor,
                        )
                    }
                    if (row.muted) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsOff,
                            contentDescription = null,
                            modifier = Modifier.padding(start = 4.dp).size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (showDickordBadge && activeDickordChannel) {
                        Spacer(Modifier.width(6.dp))
                        NetworkChip(
                            name = stringResource(R.string.dickord_badge),
                            dimmed = true,
                            modifier = ChatCardMetadataWidth,
                        )
                    }
                    if (showNetworkChip) {
                        Spacer(Modifier.width(6.dp))
                        NetworkChip(
                            name = row.networkName,
                            dimmed = true,
                            modifier = ChatCardMetadataWidth,
                        )
                    }
                    if (syncIndicator != ChatListSyncIndicator.NONE) {
                        Spacer(Modifier.width(6.dp))
                        SyncStatusBadgeContent(syncIndicator)
                    }
                }
                if (previewTime != null || priorityCount > 0) {
                    Row(
                        modifier = if (previewTime != null) ChatCardTimestampWidths[priorityCount].then(alignTime) else Modifier,
                        horizontalArrangement = Arrangement.spacedBy(ChatCardPriorityGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (row.anchorOrder != null) {
                            Icon(
                                imageVector = Icons.Outlined.Anchor,
                                contentDescription = stringResource(R.string.anchored_chats),
                                modifier = Modifier.testTag("chatlist_row_anchor").size(ChatCardPrioritySize),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (row.pinned) {
                            Icon(
                                imageVector = Icons.Outlined.PushPin,
                                contentDescription = stringResource(R.string.chatlist_pinned),
                                modifier = Modifier.testTag("chatlist_row_pin").size(ChatCardPrioritySize),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (previewTime != null) {
                            val formatTimestamp = LocalChatListTimeFormatter.current ?: rememberRelativeChatTimeFormatter()
                            val labelStyle = MaterialTheme.typography.labelSmall
                            Text(
                                text = formatTimestamp(previewTime),
                                style = remember(labelStyle) { labelStyle.copy(fontFeatureSettings = "tnum") },
                                fontWeight = FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            profileLabels?.second?.let { secondary ->
                val typography = MaterialTheme.typography.bodySmall
                Text(
                    text = secondary,
                    style = remember(typography) { typography.copy(textDirection = TextDirection.Content) },
                    color = previewColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.size(2.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (showComposerSignals) {
                        ComposerSignals(row, paintedRow, showSendStatus)
                    }
                    val nicks = typingNicks?.collectAsStateWithLifecycle()?.value.orEmpty()
                    if (nicks.isNotEmpty()) {
                        val portal = dickordEnabled && isDickordPortalConversation(row.type, row.displayName)
                        TypingIndicatorRow(
                            summary = typingText(LocalContext.current, if (portal) nicks.map { dickordNickLabel(it, true) } else nicks),
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            style = MaterialTheme.typography.bodyMedium,
                            color = previewColor,
                        )
                    } else {
                        // Keep the sender separate from nick mentions inside the message body.
                        val lastMessage = row.lastMessageText
                        val preview = chatListMessagePreview(lastMessage)
                        val sender = chatListPreviewSender(row.type, lastMessage, row.lastMessageSender)
                        if (sender != null) {
                            SenderLabel(
                                sender = dickordNickLabel(sender, dickordEnabled),
                                color =
                                    LocalNickColors.current.nick(
                                        sender,
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                unread = isUnread,
                                modifier = ChatCardMetadataWidth,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        if (preview is ChatListMessagePreview.Voice) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(18.dp)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint =
                                        MaterialTheme.colorScheme.readableForeground(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.primary
                                                .copy(alpha = 0.14f)
                                                .compositeOver(paintedRow),
                                            minimumContrast = 3.0,
                                        ),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text =
                                when (preview) {
                                    is ChatListMessagePreview.Text -> {
                                        androidx.compose.ui.text
                                            .AnnotatedString(preview.value)
                                    }

                                    is ChatListMessagePreview.Voice -> {
                                        androidx.compose.ui.text.AnnotatedString(
                                            preview.durationMs?.let {
                                                stringResource(R.string.chatlist_voice_message_with_duration, formatAudioDuration(it))
                                            } ?: stringResource(R.string.chatlist_voice_message),
                                        )
                                    }
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isUnread) FontWeight.Medium else FontWeight.Normal,
                            color = previewColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                ChatListRowBadges(
                    badges = chatListBadgeState(row),
                    directMessage = directMessageBadges,
                    modifier = ChatCardBadgeWidth,
                    backing = if (rowContainer.alpha == 0f) badgeBacking else paintedRow,
                    activityRecoveryInProgress = activityRecoveryInProgress,
                )
            }
        }
    }
}

internal fun BadgePresentation.chatUnreadStyle(
    directMessage: Boolean,
    muted: Boolean,
): UnreadBadgeStyle {
    val ordinary = if (directMessage) dmUnread else channelUnread
    if (!muted) return ordinary
    return when (mutedUnread) {
        MutedUnreadBadgeStyle.FOLLOW_CHAT_TYPE -> ordinary
        MutedUnreadBadgeStyle.COUNT -> UnreadBadgeStyle.COUNT
        MutedUnreadBadgeStyle.DOT -> UnreadBadgeStyle.DOT
        MutedUnreadBadgeStyle.OFF -> UnreadBadgeStyle.OFF
    }
}

@Composable
internal fun ChatListRowBadges(
    badges: ChatListBadgeState,
    directMessage: Boolean,
    modifier: Modifier = Modifier,
    backing: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    activityRecoveryInProgress: Boolean = false,
) {
    val presentation = LocalBadgePresentation.current
    val style = presentation.chatUnreadStyle(directMessage, muted = badges.mutedActivity != null)
    val showUnread = style != UnreadBadgeStyle.OFF && (badges.mutedActivity != null || badges.unread != null)
    val showMention = presentation.mentions != MentionBadgeStyle.OFF && badges.mentions != null
    if (!showUnread && !showMention && (!badges.recoveryNeeded || activityRecoveryInProgress)) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        badges.mutedActivity?.let { count ->
            UnreadBadge(
                count = count,
                style = style,
                muted = true,
                backing = backing,
                lowerBound = badges.mutedActivityIncomplete,
                modifier = Modifier.testTag("chatlist_row_muted_activity_badge"),
            )
        }
        badges.mentions?.let { count ->
            MentionBadge(
                count = count,
                lowerBound = badges.mentionsIncomplete,
                modifier = Modifier.testTag("chatlist_row_mention_badge"),
            )
        }
        badges.unread?.let { count ->
            UnreadBadge(
                count = count,
                style = style,
                lowerBound = badges.unreadIncomplete,
                backing = backing,
                modifier = Modifier.testTag("chatlist_row_unread_badge"),
            )
        }
        if (badges.advertisedActivity && !activityRecoveryInProgress) {
            AdvertisedActivityDot(modifier = Modifier.testTag("chatlist_row_advertised_activity_dot"))
        }
        if (badges.historyIncomplete && !activityRecoveryInProgress) {
            HistoryIncompleteBadge(modifier = Modifier.testTag("chatlist_row_history_incomplete"))
        }
    }
}

/** Presence only; never replace the preview with a local draft or an old outgoing payload. */
@Composable
private fun ComposerSignals(
    row: ChatListRow,
    paintedRow: Color,
    showSendStatus: Boolean,
) {
    val send = row.pendingSend
    val queued = send?.delivery == ComposerDelivery.QUEUED
    val uncertain = send?.delivery == ComposerDelivery.UNCERTAIN
    val labelId =
        when {
            send == null -> null
            queued -> R.string.chatlist_send_queued
            uncertain -> R.string.chat_delivery_uncertain
            else -> R.string.chat_not_sent
        }
    // Observe only the displayed cues, including the absent state. Attaching a marked
    // row, editing an existing draft or replacing the preview isn't a transition.
    val draftReveal = Modifier.revealOnChange(row.hasDraft)
    val sendReveal = Modifier.revealOnChange(labelId)
    if (!row.hasDraft && labelId == null) return
    val colors = MaterialTheme.colorScheme
    if (row.hasDraft) {
        Icon(
            Icons.Outlined.Edit,
            contentDescription = stringResource(R.string.gesture_draft_label),
            tint = colors.readableForeground(colors.primary, paintedRow),
            modifier = draftReveal.testTag("chatlist_row_draft").size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
    }
    val label = stringResource(labelId ?: return)
    val tint = colors.readableForeground(if (queued) colors.onSurfaceVariant else colors.error, paintedRow)
    val modifier = sendReveal.testTag("chatlist_row_send_status")
    if (showSendStatus) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            modifier = modifier.chatCardWidthShare(2),
        )
    } else {
        Icon(
            when {
                queued -> Icons.Outlined.History
                uncertain -> Icons.Outlined.Warning
                else -> Icons.Outlined.Block
            },
            contentDescription = label,
            tint = tint,
            modifier = modifier.size(16.dp),
        )
    }
    Spacer(Modifier.width(5.dp))
}

internal enum class PresenceBadgeVisual { FILLED, HOLLOW, UNKNOWN }

internal fun presenceBadgeVisual(presence: PresenceState): PresenceBadgeVisual =
    when (presence) {
        PresenceState.ONLINE -> PresenceBadgeVisual.FILLED
        PresenceState.OFFLINE -> PresenceBadgeVisual.HOLLOW
        PresenceState.UNKNOWN -> PresenceBadgeVisual.UNKNOWN
    }

/**
 * Avatar with the query presence dot overlaid on its corner. With avatars hidden the box collapses
 * and the dot is re-anchored inline by the caller, since presence is row state that must survive
 * losing its anchor.
 */
@Composable
private fun PresenceAvatar(
    name: String,
    isChannel: Boolean,
    networkId: Long,
    conversationModel: String?,
    channelTarget: String,
    presence: PresenceState?,
    size: Dp,
    modifier: Modifier,
) {
    Box(modifier = modifier.size(size)) {
        Avatar(
            name = name,
            isChannel = isChannel,
            networkId = networkId,
            conversationModel = conversationModel,
            channelTarget = channelTarget,
            size = size,
            modifier = Modifier.align(Alignment.Center),
        )
        presence?.let { state ->
            PresenceBadge(
                visual = presenceBadgeVisual(state),
                tag = "chatlist_presence_${state.name.lowercase()}",
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/**
 * History-sync cues rendered inline after the network chip. No live region:
 * rows churn constantly during a resync pass, and announcing every transition would spam TalkBack.
 */
@Composable
private fun SyncStatusBadgeContent(indicator: ChatListSyncIndicator) {
    when (indicator) {
        ChatListSyncIndicator.SYNCING -> {
            HistorySyncSpinner(
                contentDescription = stringResource(R.string.chatlist_sync_syncing),
                modifier = Modifier.testTag("chatlist_row_sync_syncing"),
            )
        }

        ChatListSyncIndicator.QUEUED -> {
            val description = stringResource(R.string.chatlist_sync_queued)
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .testTag("chatlist_row_sync_queued")
                        .semantics { contentDescription = description }
                        .border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
            )
        }

        ChatListSyncIndicator.WAITING -> {
            // The same ring as QUEUED, dimmer: nothing is moving yet, and it must not read as an
            // error just because the app opened offline.
            val description = stringResource(R.string.chatlist_sync_waiting)
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .testTag("chatlist_row_sync_waiting")
                        .semantics { contentDescription = description }
                        .border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f), CircleShape),
            )
        }

        ChatListSyncIndicator.ERROR -> {
            val description = stringResource(R.string.chatlist_sync_error)
            Box(
                modifier =
                    Modifier
                        .size(8.dp)
                        .testTag("chatlist_row_sync_error")
                        .semantics { contentDescription = description }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
            )
        }

        ChatListSyncIndicator.UNAVAILABLE -> {
            // Terminal but not a failure: the server simply refuses history for this target.
            val description = stringResource(R.string.chatlist_sync_unavailable)
            Icon(
                imageVector = Icons.Outlined.Block,
                contentDescription = description,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier =
                    Modifier
                        .size(10.dp)
                        .testTag("chatlist_row_sync_unavailable"),
            )
        }

        ChatListSyncIndicator.NONE -> {}
    }
}

@Composable
private fun PresenceBadge(
    visual: PresenceBadgeVisual,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val online = LocalMotdSemanticColors.current.success
    Box(
        modifier =
            modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(scheme.background)
                .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        when (visual) {
            PresenceBadgeVisual.FILLED -> {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(online)
                        .clearAndSetSemantics {},
                )
            }

            PresenceBadgeVisual.HOLLOW -> {
                Box(
                    Modifier
                        .size(10.dp)
                        .border(2.dp, scheme.onSurfaceVariant, CircleShape)
                        .clearAndSetSemantics {},
                )
            }

            PresenceBadgeVisual.UNKNOWN -> {
                Box(
                    modifier =
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHighest)
                            .clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "?",
                        color = scheme.onSurfaceVariant,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 8.sp,
                    )
                }
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun ChatListPresencePreview() {
    MotdTheme {
        Column {
            ChatListRowItem(
                row =
                    ChatListRow(
                        bufferId = 1,
                        networkId = 1,
                        networkName = "Libera",
                        displayName = "alice",
                        type = BufferType.QUERY,
                        pinned = true,
                        muted = false,
                        lastMessageText = "I am around",
                        lastMessageSender = "alice",
                        lastMessageTime = System.currentTimeMillis() - 120_000,
                        unreadCount = 12,
                        mentionCount = 2,
                    ),
                showNetworkChip = true,
                onClick = {},
                onLongClick = {},
                isFriend = true,
                presence = PresenceState.ONLINE,
            )
            ChatListRowItem(
                row =
                    ChatListRow(
                        bufferId = 2,
                        networkId = 1,
                        networkName = "Libera",
                        displayName = "bob",
                        type = BufferType.QUERY,
                        pinned = false,
                        muted = false,
                        lastMessageText = "see you later",
                        lastMessageSender = "bob",
                        lastMessageTime = System.currentTimeMillis() - 3_600_000 * 26,
                        unreadCount = 0,
                        mentionCount = 0,
                    ),
                showNetworkChip = false,
                onClick = {},
                onLongClick = {},
                presence = PresenceState.OFFLINE,
            )
            ChatListRowItem(
                row =
                    ChatListRow(
                        bufferId = 3,
                        networkId = 1,
                        networkName = "Libera",
                        displayName = "carol",
                        type = BufferType.QUERY,
                        pinned = false,
                        muted = true,
                        lastMessageText = "reconnecting",
                        lastMessageSender = "carol",
                        lastMessageTime = System.currentTimeMillis() - 60_000,
                        unreadCount = 7,
                        mentionCount = 1,
                    ),
                showNetworkChip = true,
                onClick = {},
                onLongClick = {},
                presence = PresenceState.UNKNOWN,
            )
            ChatListRowItem(
                row =
                    ChatListRow(
                        bufferId = 4,
                        networkId = 1,
                        networkName = "Libera",
                        displayName = "#motd",
                        type = BufferType.CHANNEL,
                        pinned = false,
                        muted = false,
                        lastMessageText = "alice: welcome @bob",
                        lastMessageSender = "alice",
                        lastMessageTime = System.currentTimeMillis() - 30_000,
                        unreadCount = 3,
                        mentionCount = 1,
                    ),
                showNetworkChip = true,
                onClick = {},
                onLongClick = {},
            )
        }
    }
}
