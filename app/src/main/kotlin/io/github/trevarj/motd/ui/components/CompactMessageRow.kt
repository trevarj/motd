package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability
import io.github.trevarj.motd.ui.theme.LocalCompactNickBrackets
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.LocalMessageBackgroundOpacityPercent
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.LocalNickMentionStyle
import io.github.trevarj.motd.ui.theme.LocalNicknameBackgroundsEnabled
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.LocalTimestampConfig
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.NickColorScheme
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readingInk
import kotlin.math.ceil
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** Alpha for the per-nick row background wash in COMPACT density: strong enough to band messages
 *  by speaker, faint enough to stay readable in light and dark themes. */
private const val COMPACT_ROW_TINT_ALPHA = 0.10f

/**
 * Classic single-line IRC rendering used in COMPACT density: `<nick> text` on one wrapping line,
 * nick colored via [NickColorScheme.nick], a small trailing timestamp, no
 * avatar, no bubble, minimal vertical padding, uniformly left-aligned (IRC has no own-message
 * right-alignment). NOTICE gets a subtle `-nick-` marker; ACTION is handled by the shared accent
 * row before this renderer.
 *
 * A sender run shows the nick once. Replies, media, reactions and delivery status remain visible.
 */
@Composable
internal fun CompactMessageRow(
    sender: String,
    displaySender: String,
    networkId: Long?,
    text: String,
    formattedTime: String,
    isSelf: Boolean,
    isBot: Boolean,
    kind: MessageKind,
    nickColors: NickColorScheme,
    profileNickInk: Color,
    modifier: Modifier = Modifier,
    hasMention: Boolean = false,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    dimmed: Boolean = false,
    // Group continuation flag: false = omit the sender prefix.
    showSender: Boolean = true,
    failed: Boolean = false,
    pending: Boolean = false,
    reply: ReplyPreviewState? = null,
    onReplyClick: (() -> Unit)? = null,
    mediaUrls: List<String> = emptyList(),
    albumUrls: List<String> = emptyList(),
    audioPreviewUrls: List<String> = emptyList(),
    linkPreview: LinkPreview? = null,
    linkPreviewLoading: Boolean = false,
    linkPreviewResolved: Boolean = false,
    reactions: List<ReactionChip> = emptyList(),
    // Normalized nicks known in the current buffer; @mentions of these are colored.
    knownNicks: Set<String> = emptySet(),
    identityRules: IrcIdentityRules = IrcIdentityRules(),
    onLongPress: () -> Unit = {},
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongPressLabel: String? = null,
    onReact: (String) -> Unit = {},
    onOpenReactions: (() -> Unit)? = null,
    onOpenMedia: (url: String, isVideo: Boolean) -> Unit = { _, _ -> },
    onLinkPreviewClick: () -> Unit = {},
    onSenderClick: (() -> Unit)? = null,
    onSenderLongClick: (() -> Unit)? = null,
    onMentionLongClick: ((String) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    containerModifier: Modifier = Modifier,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    onSenderPositioned: ((LayoutCoordinates, Int) -> Unit)? = null,
) {
    val actionsLabel = stringResource(R.string.chat_bubble_actions)
    val selecting = LocalMessageSelection.current != null
    val spacing = LocalSpacing.current
    val baseNameInk = nickColors.nick(sender, MaterialTheme.colorScheme.onSurfaceVariant)
    val nameColor = profileNickInk.takeOrElse { baseNameInk }
    // Self text stays on the default body color; others too (IRC is uniform). The nick carries color.
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val codeColor = readingInk(MaterialTheme.colorScheme)
    val nickFontSize = MaterialTheme.typography.bodyMedium.fontSize
    val brackets = LocalCompactNickBrackets.current
    // Per-nick row wash: a faint tint of the sender's own nick color behind the whole row so runs of
    // messages are visually trackable by speaker (stable per nick — no fragile list-wide parity).
    val rowTint =
        if (hasMention) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = MENTION_ROW_TINT_ALPHA)
        } else if (LocalNicknameBackgroundsEnabled.current) {
            baseNameInk.copy(alpha = COMPACT_ROW_TINT_ALPHA)
        } else {
            Color.Transparent
        }
    val canvas = MaterialTheme.colorScheme.background
    val normalPaintedRow = rowTint.compositeOver(canvas)
    val paintedRow = messageContainerColor(normalPaintedRow, canvas, dimmed)
    val backgroundAlpha = if (hasMention) 1f else LocalMessageBackgroundOpacityPercent.current / 100f
    val drawFill = messageBackingFill(paintedRow, backgroundAlpha)
    val contrastRow = drawFill.compositeOver(canvas)
    val linkColor = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, contrastRow)
    val bodyInk = codeColor
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val bodyColor = remember(bodyInk, contrastRow, normalPaintedRow, dimmed, adjustPaletteReadability) { messageContentColor(bodyInk, contrastRow, dimmed, normalPaintedRow, adjustPaletteReadability) }

    // The sender and body wrap as one paragraph; continuation lines omit the sender prefix.
    // Known-nick @mentions in the body are colored via the memoized resolver.
    val nickMentionStyle = LocalNickMentionStyle.current.let { if (selecting && it == NickMentionStyle.CHIP) NickMentionStyle.NONE else it }
    val mentionColor = rememberMentionColor(knownNicks, nickColors, identityRules, nickMentionStyle, onMentionClick != null)
    val revealSameColorIrcText = LocalRevealSameColorIrcText.current
    val line =
        remember(
            selecting,
            adjustPaletteReadability,
            revealSameColorIrcText,
            nickColors,
            sender,
            displaySender,
            mediaUrls,
            albumUrls,
            audioPreviewUrls,
            text,
            kind,
            isBot,
            nameColor,
            profileNickInk,
            bodyColor,
            linkColor,
            brackets,
            showSender,
            mentionColor,
            onMentionClick,
            highlightNick,
            highlightCaseMapping,
            onSenderClick,
            nickMentionStyle,
            nickColors.enabled,
            codeBackground,
            codeColor,
            nickFontSize,
            contrastRow,
            dimmed,
        ) {
            buildCompactLine(
                displaySender,
                text,
                kind,
                nameColor,
                bodyColor,
                linkColor,
                brackets,
                showSender,
                isBot,
                mentionColor,
                codeBackground,
                codeColor,
                nickFontSize = nickFontSize,
                containerColor = contrastRow,
                minimumContrast = if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST,
                normalContainerColor = normalPaintedRow,
                nickMentionStyle = nickMentionStyle,
                mentionColorsEnabled = nickColors.enabled,
                onMentionClick = onMentionClick.takeUnless { selecting },
                onSenderClick = onSenderClick.takeUnless { selecting },
                adjustPaletteReadability = adjustPaletteReadability,
                fitSenderColor = profileNickInk != Color.Unspecified || !nickColors.preservesAuthoredIdentity(sender, fallbackIsAuthored = true),
                fitMentionColor = { !nickColors.preservesAuthoredIdentity(it) },
                highlightNick = highlightNick,
                highlightCaseMapping = highlightCaseMapping,
                receiptNickColor = nickColors::mention,
                revealSameColorIrcText = revealSameColorIrcText,
            ).let { if (selecting) it else it.withoutPreviewUrls(albumUrls.ifEmpty { mediaUrls }, audioPreviewUrls) }
        }
    val captionStart =
        if (albumUrls.isNotEmpty()) {
            remember(line) { line.getStringAnnotations(FOOL_BODY_RANGE, 0, line.length).firstOrNull { it.start < it.end }?.start ?: line.length }
        } else {
            line.length
        }

    MessagePaintedContent(
        modifier =
            modifier
                .fillMaxWidth()
                .then(containerModifier)
                // Fade only the ordinary backing, never the row's text, avatars or highlights.
                .messageBacking(drawFill),
        sourceModifier =
            Modifier.messageRowClicks(
                onClick = onClick,
                onClickLabel = onClickLabel,
                onLongPress = onLongPress,
                onLongPressLabel = onLongPressLabel ?: actionsLabel,
            ),
        contentModifier = Modifier.padding(horizontal = spacing.messageOuterHPad, vertical = spacing.compactRowVPad),
        parentColor = contrastRow,
        sourceWrapper = sourceWrapper,
        trailingContent = trailingContent,
    ) {
        reply?.let {
            ReplyMiniBubble(it, nickColors, onReplyClick, contrastRow, dimmed)
        }

        Row(verticalAlignment = Alignment.Top) {
            FoolBodyText(
                text = if (captionStart == line.length) line else line.subSequence(0, captionStart),
                concealment = LocalFoolBodyConcealment.current,
                onLinkLongPress = onLongPress,
                onSenderLongClick = onSenderLongClick,
                onMentionLongClick = onMentionLongClick,
                inlineBody = true,
                style = MaterialTheme.typography.bodyLarge,
                color = bodyColor,
                modifier = Modifier.weight(1f).alignBy(FirstBaseline),
                onTextPositioned =
                    if (showSender && onSenderPositioned != null) {
                        { coordinates, layout, senderOffset ->
                            val openingLength = if (kind == MessageKind.NOTICE) 1 else brackets.opening.length
                            val lastNickCharacter =
                                (senderOffset + openingLength + botDisplayName(displaySender, isBot).length - 1)
                                    .coerceIn(0, (layout.layoutInput.text.length - 1).coerceAtLeast(0))
                            val bottom = ceil(layout.getLineBottom(layout.getLineForOffset(lastNickCharacter))).toInt()
                            onSenderPositioned(coordinates, bottom.coerceAtMost(coordinates.size.height))
                        }
                    } else {
                        null
                    },
            )
            DenseMessageMetadata(
                formattedTime = formattedTime,
                isSelf = isSelf,
                pending = pending,
                failed = failed,
                dimmed = dimmed,
                fill = contrastRow,
                normalFill = normalPaintedRow,
            )
        }

        mediaUrls.forEachIndexed { index, url ->
            key(index, url) {
                InlineMediaPreview(
                    url = url,
                    networkId = networkId,
                    onOpenMedia = onOpenMedia,
                    onLongPress = onLongPress,
                    originColor = bodyColor,
                    sourceModifier = Modifier.padding(top = 2.dp).widthIn(max = 280.dp),
                    modifier =
                        Modifier
                            .heightIn(max = 200.dp)
                            .aspectRatio(4f / 3f)
                            .clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(8.dp))),
                )
            }
        }
        if (albumUrls.isNotEmpty()) {
            PhotoAlbumPreview(albumUrls, networkId, bodyColor, onLongPress, compact = true)
            if (captionStart < line.length) {
                FoolBodyText(
                    text = line.subSequence(captionStart, line.length),
                    concealment = LocalFoolBodyConcealment.current,
                    onLinkLongPress = onLongPress,
                    onMentionLongClick = onMentionLongClick,
                    style = MaterialTheme.typography.bodyLarge,
                    color = bodyColor,
                )
            }
        }

        MessageLinkPreviewSlot(linkPreview, networkId, linkPreviewLoading, linkPreviewResolved, onLinkPreviewClick, compact = true)

        // Reactions on the next line (kept, just compact).
        ReactionRow(reactions = reactions, onReact = onReact, isSelf = isSelf, onOpenReactions = onOpenReactions)
    }
}

@Composable
internal fun RowScope.DenseMessageMetadata(
    formattedTime: String,
    isSelf: Boolean,
    pending: Boolean,
    failed: Boolean,
    dimmed: Boolean,
    fill: Color,
    normalFill: Color,
    inline: Boolean = true,
) {
    if (LocalAudioPlayerOwnsMessageMetadata.current) return
    val showTime = LocalTimestampConfig.current.show
    if (!isSelf && !showTime) return
    val metadataInk = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val metadataColor =
        remember(metadataInk, fill, normalFill, dimmed, failed, adjustPaletteReadability) {
            messageContentColor(metadataInk, fill, dimmed, normalFill, failed || adjustPaletteReadability)
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .then(if (inline && showTime) Modifier.alignBy(FirstBaseline) else Modifier.align(Alignment.CenterVertically))
                .padding(start = 8.dp),
    ) {
        MessageStatusIcon(isSelf = isSelf, pending = pending, failed = failed, contentColor = metadataColor)
        if (showTime) {
            Text(
                text = formattedTime,
                style = MaterialTheme.typography.labelSmall,
                color = messageTimestampColor(metadataColor, fill),
            )
        }
    }
}

/**
 * Build the single-line bracketed sender and body for COMPACT rendering. NOTICE uses `-nick-`.
 * URLs in the body are linkified and known-nick @mentions ([mentionColor]) are colored.
 * When [showSender] is false
 * the prefix is dropped so the run reads as one speaker. Pure/testable.
 */
internal fun buildCompactLine(
    sender: String,
    text: String,
    kind: MessageKind,
    nameColor: Color,
    bodyColor: Color,
    linkColor: Color,
    brackets: CompactNickBrackets = CompactNickBrackets.ANGLE,
    showSender: Boolean = true,
    isBot: Boolean = false,
    mentionColor: (String) -> Color? = { null },
    codeBackground: Color = Color.Unspecified,
    codeColor: Color = Color.Unspecified,
    nickFontSize: androidx.compose.ui.unit.TextUnit = 14.sp,
    containerColor: Color = Color.Unspecified,
    minimumContrast: Double = MESSAGE_TEXT_CONTRAST,
    normalContainerColor: Color = containerColor,
    nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    mentionColorsEnabled: Boolean = true,
    onMentionClick: ((String) -> Unit)? = null,
    onSenderClick: (() -> Unit)? = null,
    adjustPaletteReadability: Boolean = false,
    fitSenderColor: Boolean = true,
    fitMentionColor: (String) -> Boolean = { true },
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    receiptNickColor: (String) -> Color = { linkColor },
    revealSameColorIrcText: Boolean = false,
): AnnotatedString =
    buildAnnotatedString {
        val nickStyle =
            SpanStyle(
                color = if (containerColor == Color.Unspecified) nameColor else messageContentColor(nameColor, containerColor, minimumContrast == DIMMED_MESSAGE_TEXT_CONTRAST, normalContainerColor, adjustPaletteReadability = fitSenderColor),
                fontSize = nickFontSize,
                fontWeight = FontWeight.Bold,
            )
        // Continuation lines omit the sender prefix entirely.
        if (showSender) {
            val senderStart = length
            when (kind) {
                MessageKind.NOTICE -> {
                    // irssi-style notice marker: `-nick-`.
                    withStyle(nickStyle) { append("-${botDisplayName(sender, isBot)}-") }
                    append(" ")
                }

                else -> {
                    withStyle(nickStyle) { append("${brackets.opening}${botDisplayName(sender, isBot)}${brackets.closing}") }
                    if (brackets == CompactNickBrackets.NONE) {
                        withStyle(SpanStyle(color = bodyColor)) { append(": ") }
                    } else {
                        append(" ")
                    }
                }
            }
            onSenderClick?.let { callback ->
                addLink(
                    LinkAnnotation.Clickable(
                        tag = "action-sender",
                        styles = TextLinkStyles(style = SpanStyle()),
                        linkInteractionListener = { callback() },
                    ),
                    senderStart,
                    length - if (kind != MessageKind.NOTICE && brackets == CompactNickBrackets.NONE) 2 else 1,
                )
            }
        }
        pushStringAnnotation(FOOL_BODY_RANGE, "")
        appendRichText(
            text = text,
            plainStyle = SpanStyle(color = bodyColor),
            linkStyle = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
            codeStyle =
                SpanStyle(
                    color = codeColor,
                    background = codeBackground,
                    fontFamily = FontFamily.Monospace,
                    fontStyle = FontStyle.Normal,
                ),
            mentionColor = mentionColor,
            containerColor = containerColor,
            contentColor = bodyColor,
            minimumContrast = minimumContrast,
            normalContainerColor = normalContainerColor,
            nickMentionStyle = nickMentionStyle,
            mentionColorsEnabled = mentionColorsEnabled,
            onMentionClick = onMentionClick,
            adjustPaletteReadability = adjustPaletteReadability,
            fitMentionColor = fitMentionColor,
            highlightNick = highlightNick,
            highlightCaseMapping = highlightCaseMapping,
            receiptNickColor = receiptNickColor,
            revealSameColorIrcText = revealSameColorIrcText,
        )
        pop()
    }

@Preview
@Composable
private fun CompactMessageRowPreview() {
    // COMPACT theme so the bubble renderer routes into CompactMessageRow.
    MotdTheme(layoutDensity = io.github.trevarj.motd.data.prefs.LayoutDensity.COMPACT) {
        Column {
            MessageBubble(
                sender = "alice",
                text = "me: welcome to the channel!",
                timeMs = 0L,
                isSelf = false,
                kind = MessageKind.PRIVMSG,
                showSender = true,
                hasMention = true,
                senderIsFriend = true,
                reactions = listOf(ReactionChip("👍", 2, mine = false)),
            )
            MessageBubble(
                sender = "alice",
                text = "check https://example.com out",
                timeMs = 0L,
                isSelf = false,
                kind = MessageKind.PRIVMSG,
                showSender = false,
            )
            MessageBubble(
                sender = "bob",
                text = "waves hello",
                timeMs = 0L,
                isSelf = false,
                kind = MessageKind.ACTION,
                showSender = true,
            )
            MessageBubble(
                sender = "ChanServ",
                text = "This channel is registered.",
                timeMs = 0L,
                isSelf = false,
                kind = MessageKind.NOTICE,
                showSender = true,
            )
            MessageBubble(
                sender = "me",
                text = "my own reply, still left-aligned in IRC style",
                timeMs = 0L,
                isSelf = true,
                kind = MessageKind.PRIVMSG,
                showSender = false,
            )
        }
    }
}
