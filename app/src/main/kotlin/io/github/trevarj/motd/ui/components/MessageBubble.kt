package io.github.trevarj.motd.ui.components

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieDynamicProperties
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.model.KeyPath
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.prefs.AvatarShape
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.dickord.isDickordRelayNick
import io.github.trevarj.motd.irc.format.IrcFormatState
import io.github.trevarj.motd.irc.format.parseIrcFormatting
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.profile.ProfileKey
import io.github.trevarj.motd.ui.chat.ChatLinkKind
import io.github.trevarj.motd.ui.chat.InlineTextSegment
import io.github.trevarj.motd.ui.chat.LocalWallpaperNeedsReadableBacking
import io.github.trevarj.motd.ui.chat.bodyUriUrl
import io.github.trevarj.motd.ui.chat.chatLinkKind
import io.github.trevarj.motd.ui.chat.isHttpLink
import io.github.trevarj.motd.ui.chat.parseColorHex
import io.github.trevarj.motd.ui.chat.parseInlineCode
import io.github.trevarj.motd.ui.chat.uriTokens
import io.github.trevarj.motd.ui.profile.rememberIrcProfile
import io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability
import io.github.trevarj.motd.ui.theme.LocalAvatarShape
import io.github.trevarj.motd.ui.theme.LocalChatShadowsEnabled
import io.github.trevarj.motd.ui.theme.LocalComfortableBubbleColors
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.LocalMediaCornerStyle
import io.github.trevarj.motd.ui.theme.LocalMessageBackgroundOpacityPercent
import io.github.trevarj.motd.ui.theme.LocalMotdSemanticColors
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.LocalNickMentionStyle
import io.github.trevarj.motd.ui.theme.LocalNicknameBackgroundsEnabled
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.LocalTimestampConfig
import io.github.trevarj.motd.ui.theme.LocalTwoLineMessageBorders
import io.github.trevarj.motd.ui.theme.MotdLottieMotion
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdSemanticColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.NickColorScheme
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.effectBackingAlpha
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.lottieStrokeColor
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readingInk
import io.github.trevarj.motd.ui.theme.shape
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon
import java.text.DateFormat as JavaDateFormat

/** Alpha for the per-nick row background wash in TWO_LINE density: matches the COMPACT band so runs
 *  of a nick's messages are trackable, faint enough to stay readable in light and dark themes. */
private const val TWO_LINE_ROW_TINT_ALPHA = 0.10f
private const val TWO_LINE_FILL_ALPHA = 0.90f
internal const val MENTION_ROW_TINT_ALPHA = 0.55f
private const val ACTION_ROW_TINT_ALPHA = 0.22f

/** Sustained message reading targets 7:1; ensureContrast keeps the best ink on mid-tone fills. */
internal const val MESSAGE_TEXT_CONTRAST = 7.0
internal const val DIMMED_MESSAGE_TEXT_CONTRAST = 4.5
internal const val NICK_CHIP_RANGE = "nick_chip"
internal const val NICK_CHIP_SCALE = 0.85f

/** Subdue the row's base palette; backing opacity is applied separately at the draw boundary. */
internal fun messageContainerColor(
    normal: Color,
    canvas: Color,
    dimmed: Boolean,
): Color = if (dimmed) lerp(normal.compositeOver(canvas.copy(alpha = 1f)), canvas.copy(alpha = 1f), 0.35f) else normal

@Composable
internal fun messageBackingFill(
    fill: Color,
    backgroundAlpha: Float,
): Color = fill.copy(alpha = if (LocalWallpaperNeedsReadableBacking.current) 1f else effectBackingAlpha(fill.alpha * backgroundAlpha))

internal fun messageContentColor(
    normal: Color,
    fill: Color,
    dimmed: Boolean,
    normalFill: Color = fill,
    adjustPaletteReadability: Boolean = false,
): Color =
    if (!dimmed && !adjustPaletteReadability) {
        normal
    } else {
        ensureContrast(
            if (dimmed) lerp(ensureContrast(normal, listOf(normalFill), MESSAGE_TEXT_CONTRAST), fill, 0.35f) else normal,
            listOf(fill),
            if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST,
        )
    }

@Composable
internal fun messageTimestampColor(
    ink: Color,
    fill: Color,
): Color = remember(ink, fill) { ensureContrast(lerp(ink, fill, 0.30f), listOf(fill), DIMMED_MESSAGE_TEXT_CONTRAST) }

/** Resolve the existing Two-line baseline before applying explicit user opacity. */
private fun twoLineContrastFill(fill: Color): Color {
    val translucent = fill.copy(alpha = TWO_LINE_FILL_ALPHA)
    val darkest = translucent.compositeOver(Color.Black)
    val lightest = translucent.compositeOver(Color.White)
    val darkInkContrast = contrastRatio(Color.Black, darkest)
    val lightInkContrast = contrastRatio(Color.White, lightest)
    return when {
        maxOf(darkInkContrast, lightInkContrast) < MESSAGE_TEXT_CONTRAST -> fill
        else -> translucent
    }
}

private val COMFORTABLE_BUBBLE_ELEVATION = 2.dp
private val COMFORTABLE_CONTENT_ELEVATION = 1.dp

/** All Comfortable message depth is controlled at the render boundary. */
@Composable
private fun comfortableElevation(elevation: Dp): Dp = if (LocalChatShadowsEnabled.current) elevation else 0.dp

internal fun actionAccessibilityLabel(
    sender: String,
    text: String,
): String = if (text.isBlank()) sender else "$sender $text"

internal fun bubbleMaxWidthPx(
    availableWidthPx: Int,
    maximumWidthPx: Int,
): Int =
    minOf(
        availableWidthPx.coerceAtLeast(0),
        maximumWidthPx.coerceAtLeast(0),
        (availableWidthPx.coerceAtLeast(0) * 0.82f).roundToInt(),
    )

internal data class MessageBubbleRoleColors(
    val container: Color,
    val content: Color,
    val normalContainer: Color = container,
    val normalContent: Color = content,
)

/** How far an own bubble's container is pulled off `primaryContainer` toward the primary accent. */
private const val SELF_BUBBLE_ACCENT_BLEND = 0.28f

/** Fit every message role against its final painted fill, including the outgoing accent blend. */
internal fun messageBubbleRoleColors(
    scheme: ColorScheme,
    isSelf: Boolean,
    mentionHighlighted: Boolean,
    kind: MessageKind,
    semantic: MotdSemanticColors,
    dimmed: Boolean = false,
    sentBubbleColor: Color? = null,
    receivedBubbleColor: Color? = null,
): MessageBubbleRoleColors {
    val content: Color
    val container =
        when {
            mentionHighlighted && !isSelf -> {
                // Warning is an attention cue without success's positive connotation.
                content = semantic.onWarningContainer
                semantic.warningContainer
            }

            kind == MessageKind.ACTION || kind == MessageKind.NOTICE && !isSelf -> {
                content = scheme.onTertiaryContainer
                scheme.tertiaryContainer
            }

            isSelf -> {
                content = scheme.onPrimaryContainer
                if (kind == MessageKind.PRIVMSG) {
                    sentBubbleColor ?: lerp(scheme.primaryContainer, scheme.primary, SELF_BUBBLE_ACCENT_BLEND)
                } else {
                    lerp(scheme.primaryContainer, scheme.primary, SELF_BUBBLE_ACCENT_BLEND)
                }
            }

            else -> {
                content = scheme.onSecondaryContainer
                if (kind == MessageKind.PRIVMSG) receivedBubbleColor ?: scheme.secondaryContainer else scheme.secondaryContainer
            }
        }
    val normalInk = ensureContrast(content, listOf(container), MESSAGE_TEXT_CONTRAST)
    val fill = messageContainerColor(container, scheme.background, dimmed)
    val ink = if (dimmed) ensureContrast(lerp(normalInk, fill, 0.35f), listOf(fill), DIMMED_MESSAGE_TEXT_CONTRAST) else normalInk
    return MessageBubbleRoleColors(fill, ink, container, normalInk)
}

/** Measure against the containing chat pane, not the whole device window. */
private fun Modifier.chatBubbleWidth(leadingGutter: Dp = 0.dp): Modifier =
    layout { measurable, constraints ->
        val availableWidth =
            if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                560.dp.roundToPx()
            }
        val oppositeGutter = if (leadingGutter == 0.dp) 0 else 12.dp.roundToPx()
        val maximumWidth =
            bubbleMaxWidthPx(availableWidth + leadingGutter.roundToPx(), 560.dp.roundToPx())
                .coerceAtMost(availableWidth - oppositeGutter)
                .coerceAtLeast(constraints.minWidth)
        val placeable =
            measurable.measure(
                constraints.copy(minWidth = 0, maxWidth = maximumWidth),
            )
        layout(placeable.width, placeable.height) {
            placeable.placeRelative(0, 0)
        }
    }

/** Display-only samples keep their text semantics without offering timeline actions. */
internal val LocalMessageActionsEnabled = staticCompositionLocalOf { true }

internal val LocalAudioPlayerOwnsMessageMetadata = staticCompositionLocalOf { false }

/** Present only on the arriving Two-line row; sample animation state in draw, not composition. */
internal val LocalTwoLineMentionShimmer = compositionLocalOf<(() -> Float)?> { null }

/**
 * Tap + long-press shared by every message density. A feed jump or active-reader selection ripples;
 * a row without a tap action keeps no indication.
 */
@Composable
internal fun Modifier.messageRowClicks(
    onClick: (() -> Unit)?,
    onClickLabel: String?,
    onLongPress: () -> Unit,
    onLongPressLabel: String,
): Modifier {
    if (!LocalMessageActionsEnabled.current) return this
    val concealment = LocalFoolBodyConcealment.current
    return combinedClickable(
        // Null lazily avoids an interaction object until something actually needs one.
        interactionSource = null,
        indication = if (onClick != null) LocalIndication.current else null,
        onClick = if (concealment.concealed) concealment.onReveal else onClick ?: {},
        onClickLabel = if (concealment.concealed) stringResource(R.string.chat_fool_reveal) else onClickLabel,
        onLongClick = if (concealment.concealed) concealment.onReveal else onLongPress,
        onLongClickLabel = if (concealment.concealed) stringResource(R.string.chat_fool_reveal) else onLongPressLabel,
    )
}

/** Keep nickname gestures on the name/avatar, never on the surrounding message row. */
@Composable
internal fun Modifier.nicknameClicks(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
): Modifier =
    if (!LocalMessageActionsEnabled.current || LocalMessageSelection.current != null || (onClick == null && onLongClick == null)) {
        this
    } else {
        combinedClickable(
            onClick = onClick ?: {},
            onLongClick = onLongClick,
            onLongClickLabel = if (onLongClick != null) stringResource(R.string.settings_nickname_tap_user_menu) else null,
        )
    }

/** Persistent, non-animated mention rail for Compact and Comfortable. */
private fun Modifier.mentionHighlight(accent: Color): Modifier =
    drawWithContent {
        drawContent()
        val railWidth = 3.dp.toPx()
        val inset = 2.dp.toPx()
        val railHeight = (size.height - inset * 2).coerceAtLeast(0f)
        val railX =
            if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) {
                0f
            } else {
                size.width - railWidth
            }
        drawRoundRect(
            color = accent,
            topLeft = Offset(railX, inset),
            size = Size(railWidth, railHeight),
            cornerRadius = CornerRadius(railWidth / 2f, railWidth / 2f),
        )
    }

/** Keep the existing source layout unchanged unless a separate, noninteractive inset is present. */
@Composable
internal fun MessagePaintedContent(
    modifier: Modifier,
    sourceModifier: Modifier,
    contentModifier: Modifier,
    parentColor: Color,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (trailingContent == null) {
        Column(modifier.then(sourceModifier).then(contentModifier), verticalArrangement = verticalArrangement, content = content)
    } else {
        Column(modifier.then(contentModifier)) {
            val source: @Composable () -> Unit = { Column(sourceModifier, verticalArrangement = verticalArrangement, content = content) }
            if (sourceWrapper != null) sourceWrapper(source) else source()
            trailingContent(parentColor)
        }
    }
}

/**
 * One chat bubble. Handles the four rendered kinds (PRIVMSG bubble, NOTICE labelled bubble, ACTION
 * italic no-bubble, plus reply/image/reactions decorations). System-event kinds are rendered by
 * [SystemEventPill] upstream, not here.
 *
 * Grouping: [showSender] identifies a group's first bubble. COMFORTABLE own messages put their nick
 * in the status footer; other sender headers remain nick-colored. A silent nick change (e.g. an
 * identify failure bouncing you to Guest-1234) stays visible on your own messages too. Only the
 * avatar stays other-senders-only. Own bubbles are right-aligned on the primary accent; others left
 * `surfaceContainerHigh`. Corner radii tighten on
 * the grouped inner edge.
 */
internal fun botDisplayName(
    sender: String,
    isBot: Boolean,
): String = if (isBot) "$sender 🤖" else sender

private fun Modifier.reportSenderPosition(onPositioned: ((LayoutCoordinates, Int) -> Unit)?): Modifier = if (onPositioned == null) this else onGloballyPositioned { onPositioned(it, it.size.height) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageBubble(
    sender: String,
    text: String,
    timeMs: Long,
    isSelf: Boolean,
    kind: MessageKind,
    showSender: Boolean,
    modifier: Modifier = Modifier,
    displaySender: String = sender,
    isBot: Boolean = false,
    hasMention: Boolean = false,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    originalText: Boolean = true,
    dimmed: Boolean = false,
    networkId: Long? = null,
    senderAccount: String? = null,
    formattedTime: String? = null,
    senderIsFriend: Boolean = false,
    failed: Boolean = false,
    pending: Boolean = false,
    reply: ReplyPreviewState? = null,
    onReplyClick: (() -> Unit)? = null,
    mediaUrls: List<String> = emptyList(),
    audioPreviewUrls: List<String> = emptyList(),
    linkPreview: LinkPreview? = null,
    linkPreviewLoading: Boolean = false,
    linkPreviewResolved: Boolean = false,
    reactions: List<ReactionChip> = emptyList(),
    // Normalized nicks known in the current buffer; @mentions of these in the body are colored with
    // the nick's own color. Empty = no mention coloring.
    knownNicks: Set<String> = emptySet(),
    identityRules: IrcIdentityRules = IrcIdentityRules(),
    onLongPress: () -> Unit = {},
    // Null keeps plain taps inert; feed jumps and active-reader selections supply accessible labels.
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongPressLabel: String? = null,
    onReact: (String) -> Unit = {},
    onOpenReactions: (() -> Unit)? = null,
    onOpenMedia: (url: String, isVideo: Boolean) -> Unit = { _, _ -> },
    onLinkPreviewClick: () -> Unit = {},
    // Nickname taps and holds are independent of ordinary message actions.
    onSenderClick: (() -> Unit)? = null,
    onSenderLongClick: (() -> Unit)? = null,
    onMentionLongClick: ((String) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    // Translated rows separate the painted host from source gestures.
    containerModifier: Modifier = Modifier,
    sourceWrapper: (@Composable (content: @Composable () -> Unit) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    // Native nickname text coordinates and visible height in pixels; omitted when no nick is shown.
    onSenderPositioned: ((LayoutCoordinates, Int) -> Unit)? = null,
    joinTwoLineAbove: Boolean = !showSender,
    joinTwoLineBelow: Boolean = false,
    joinTwoLineMentionAbove: Boolean = false,
    joinTwoLineMentionBelow: Boolean = false,
    albumUrls: List<String> = emptyList(),
) {
    // Production timelines pass a string from one list-scoped formatter. The fallback keeps
    // previews/direct callers source-compatible without making every real row query system time
    // settings and construct its own formatter.
    val displayedTime = formattedTime ?: formatTime(timeMs)
    // Density tokens + nick-color scheme flow through CompositionLocals; no signature churn.
    val spacing = LocalSpacing.current
    val nickColors = LocalNickColors.current
    val profileNickInk =
        if (nickColors.enabled && (showSender || kind == MessageKind.ACTION) && networkId != null && !isDickordRelayNick(sender)) {
            val rgb = rememberIrcProfile(networkId, sender)[ProfileKey.COLOR]
            remember(nickColors, sender, rgb) {
                nickColors.profileNick(sender, rgb?.let(::parseColorHex)?.let { Color(it) } ?: Color.Unspecified)
            }
        } else {
            Color.Unspecified
        }
    // EventProcessor never marks self messages as mentions. Keep the UI defensive so a malformed
    // or legacy row cannot style an own message as an incoming highlight.
    val mentionHighlighted = hasMention && !isSelf
    val triggerNick = highlightNick.takeIf { mentionHighlighted && originalText }
    val renderedModifier =
        if (mentionHighlighted && !spacing.twoLine && (kind != MessageKind.ACTION || !spacing.compact)) {
            modifier.mentionHighlight(accent = MaterialTheme.colorScheme.primary)
        } else {
            modifier
        }

    if (kind == MessageKind.ACTION) {
        if (spacing.compact || spacing.twoLine) {
            ActionMessageRow(
                sender = sender,
                displaySender = displaySender,
                networkId = networkId,
                text = text,
                formattedTime = displayedTime,
                isSelf = isSelf,
                isBot = isBot,
                nickColors = nickColors,
                profileNickInk = profileNickInk,
                modifier = renderedModifier,
                hasMention = mentionHighlighted,
                highlightNick = triggerNick,
                highlightCaseMapping = highlightCaseMapping,
                dimmed = dimmed,
                failed = failed,
                pending = pending,
                reply = reply,
                onReplyClick = onReplyClick,
                mediaUrls = mediaUrls,
                audioPreviewUrls = audioPreviewUrls,
                linkPreview = linkPreview,
                linkPreviewLoading = linkPreviewLoading,
                linkPreviewResolved = linkPreviewResolved,
                reactions = reactions,
                knownNicks = knownNicks,
                identityRules = identityRules,
                onLongPress = onLongPress,
                onClick = onClick,
                onClickLabel = onClickLabel,
                onLongPressLabel = onLongPressLabel,
                onReact = onReact,
                onOpenReactions = onOpenReactions,
                onOpenMedia = onOpenMedia,
                onLinkPreviewClick = onLinkPreviewClick,
                onSenderClick = onSenderClick,
                onSenderLongClick = onSenderLongClick,
                onMentionLongClick = onMentionLongClick,
                onMentionClick = onMentionClick,
                containerModifier = containerModifier,
                sourceWrapper = sourceWrapper,
                trailingContent = trailingContent,
            )
        } else {
            ComfortableActionBubble(
                sender = sender,
                displaySender = displaySender,
                text = text,
                formattedTime = displayedTime,
                isSelf = isSelf,
                isBot = isBot,
                nickColors = nickColors,
                profileNickInk = profileNickInk,
                spacing = spacing,
                networkId = networkId,
                senderAccount = senderAccount,
                modifier = renderedModifier,
                showSender = showSender,
                hasMention = mentionHighlighted,
                highlightNick = triggerNick,
                highlightCaseMapping = highlightCaseMapping,
                dimmed = dimmed,
                senderIsFriend = senderIsFriend,
                failed = failed,
                pending = pending,
                reply = reply,
                onReplyClick = onReplyClick,
                mediaUrls = mediaUrls,
                audioPreviewUrls = audioPreviewUrls,
                linkPreview = linkPreview,
                linkPreviewLoading = linkPreviewLoading,
                linkPreviewResolved = linkPreviewResolved,
                reactions = reactions,
                knownNicks = knownNicks,
                identityRules = identityRules,
                onLongPress = onLongPress,
                onClick = onClick,
                onClickLabel = onClickLabel,
                onLongPressLabel = onLongPressLabel,
                onReact = onReact,
                onOpenReactions = onOpenReactions,
                onOpenMedia = onOpenMedia,
                onLinkPreviewClick = onLinkPreviewClick,
                onSenderClick = onSenderClick,
                onSenderLongClick = onSenderLongClick,
                onMentionLongClick = onMentionLongClick,
                onMentionClick = onMentionClick,
                containerModifier = containerModifier,
                sourceWrapper = sourceWrapper,
                trailingContent = trailingContent,
            )
        }
        return
    }

    val visibleAlbumUrls =
        if (albumUrls.isNotEmpty() && kind == MessageKind.PRIVMSG &&
            LocalMessageSelection.current == null && !LocalFoolBodyConcealment.current.concealed
        ) {
            albumUrls
        } else {
            emptyList()
        }

    // COMPACT density = classic single-line IRC rendering (`nick: text`). Delegate the whole row to
    // the inline renderer; bubbles/avatars/alignment are the COMFORTABLE/TWO_LINE paradigm only.
    if (spacing.compact) {
        CompactMessageRow(
            sender = sender,
            displaySender = displaySender,
            networkId = networkId,
            text = text,
            formattedTime = displayedTime,
            isSelf = isSelf,
            isBot = isBot,
            kind = kind,
            nickColors = nickColors,
            profileNickInk = profileNickInk,
            modifier = renderedModifier,
            hasMention = mentionHighlighted,
            highlightNick = triggerNick,
            highlightCaseMapping = highlightCaseMapping,
            dimmed = dimmed,
            failed = failed,
            pending = pending,
            reply = reply,
            onReplyClick = onReplyClick,
            mediaUrls = mediaUrls,
            albumUrls = visibleAlbumUrls,
            audioPreviewUrls = audioPreviewUrls,
            linkPreview = linkPreview,
            linkPreviewLoading = linkPreviewLoading,
            linkPreviewResolved = linkPreviewResolved,
            reactions = reactions,
            knownNicks = knownNicks,
            identityRules = identityRules,
            showSender = showSender,
            onLongPress = onLongPress,
            onClick = onClick,
            onClickLabel = onClickLabel,
            onLongPressLabel = onLongPressLabel,
            onReact = onReact,
            onOpenReactions = onOpenReactions,
            onOpenMedia = onOpenMedia,
            onLinkPreviewClick = onLinkPreviewClick,
            onSenderClick = onSenderClick,
            onSenderLongClick = onSenderLongClick,
            onMentionLongClick = onMentionLongClick,
            onMentionClick = onMentionClick,
            containerModifier = containerModifier,
            sourceWrapper = sourceWrapper,
            trailingContent = trailingContent,
            onSenderPositioned = onSenderPositioned,
        )
        return
    }

    // TWO_LINE retains the compact header over the body, with its own sender-turn backing.
    if (spacing.twoLine) {
        TwoLineMessageRow(
            sender = sender,
            displaySender = displaySender,
            networkId = networkId,
            senderAccount = senderAccount,
            text = text,
            formattedTime = displayedTime,
            isSelf = isSelf,
            isBot = isBot,
            kind = kind,
            nickColors = nickColors,
            profileNickInk = profileNickInk,
            spacing = spacing,
            modifier = modifier,
            hasMention = mentionHighlighted,
            highlightNick = triggerNick,
            highlightCaseMapping = highlightCaseMapping,
            dimmed = dimmed,
            senderIsFriend = senderIsFriend,
            failed = failed,
            pending = pending,
            reply = reply,
            onReplyClick = onReplyClick,
            mediaUrls = mediaUrls,
            albumUrls = visibleAlbumUrls,
            audioPreviewUrls = audioPreviewUrls,
            linkPreview = linkPreview,
            linkPreviewLoading = linkPreviewLoading,
            linkPreviewResolved = linkPreviewResolved,
            reactions = reactions,
            knownNicks = knownNicks,
            identityRules = identityRules,
            showSender = showSender,
            joinAbove = joinTwoLineAbove,
            joinBelow = joinTwoLineBelow,
            joinMentionAbove = joinTwoLineMentionAbove,
            joinMentionBelow = joinTwoLineMentionBelow,
            onLongPress = onLongPress,
            onClick = onClick,
            onClickLabel = onClickLabel,
            onLongPressLabel = onLongPressLabel,
            onReact = onReact,
            onOpenReactions = onOpenReactions,
            onOpenMedia = onOpenMedia,
            onLinkPreviewClick = onLinkPreviewClick,
            onSenderClick = onSenderClick,
            onSenderLongClick = onSenderLongClick,
            onMentionLongClick = onMentionLongClick,
            onMentionClick = onMentionClick,
            containerModifier = containerModifier,
            sourceWrapper = sourceWrapper,
            trailingContent = trailingContent,
            onSenderPositioned = onSenderPositioned,
        )
        return
    }

    val actionsLabel = stringResource(R.string.chat_bubble_actions)
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val codeColor = readingInk(MaterialTheme.colorScheme)

    val scheme = MaterialTheme.colorScheme
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val semantic = LocalMotdSemanticColors.current
    val comfortableBubbleColors = LocalComfortableBubbleColors.current
    // Keyed by color value, not scheme identity: Material3 mutates its retained ColorScheme in place.
    val bubbleRoles =
        remember(
            scheme.primaryContainer,
            scheme.primary,
            scheme.onPrimaryContainer,
            scheme.tertiaryContainer,
            scheme.onTertiaryContainer,
            scheme.secondaryContainer,
            scheme.onSecondaryContainer,
            isSelf,
            dimmed,
            scheme.background,
            mentionHighlighted,
            kind,
            semantic.warningContainer,
            semantic.onWarningContainer,
            comfortableBubbleColors,
        ) {
            messageBubbleRoleColors(
                scheme,
                isSelf,
                mentionHighlighted,
                kind,
                semantic,
                dimmed,
                comfortableBubbleColors.sent,
                comfortableBubbleColors.received,
            )
        }
    val backgroundAlpha = if (mentionHighlighted) 1f else LocalMessageBackgroundOpacityPercent.current / 100f
    val bubbleFill = messageBackingFill(bubbleRoles.container, backgroundAlpha)
    val bubbleColor = bubbleFill.compositeOver(scheme.background)
    val textColor = messageContentColor(bubbleRoles.normalContent, bubbleColor, dimmed, bubbleRoles.normalContainer, adjustPaletteReadability = true)
    val bodyInk = readingInk(scheme)
    val explicitFill =
        kind == MessageKind.PRIVMSG && !mentionHighlighted &&
            (if (isSelf) comfortableBubbleColors.sent else comfortableBubbleColors.received) != null
    val fitBodyInk = adjustPaletteReadability || explicitFill
    val bodyColor = remember(bodyInk, bubbleColor, bubbleRoles, dimmed, fitBodyInk) { messageContentColor(bodyInk, bubbleColor, dimmed, bubbleRoles.normalContainer, fitBodyInk) }
    // Tighten the inner grouped edge while retaining the shared outer silhouette.
    val groupedCorner = spacing.bubbleGroupedCorner
    val topCorner = if (showSender) spacing.bubbleCorner else groupedCorner
    val shape =
        if (isSelf) {
            RoundedCornerShape(topStart = spacing.bubbleCorner, topEnd = topCorner, bottomEnd = groupedCorner, bottomStart = spacing.bubbleCorner)
        } else {
            RoundedCornerShape(topStart = topCorner, topEnd = spacing.bubbleCorner, bottomEnd = spacing.bubbleCorner, bottomStart = groupedCorner)
        }
    val elevation = if (backgroundAlpha == 0f) 0.dp else comfortableElevation(COMFORTABLE_BUBBLE_ELEVATION)
    val surfaceModifier = Modifier.shadow(elevation, shape).clip(shape).messageBacking(bubbleFill)
    val showAvatar = !isSelf && !avatarsHidden()

    Row(
        modifier =
            renderedModifier.fillMaxWidth().padding(
                horizontal = spacing.messageOuterHPad,
                vertical = spacing.bubbleRowVPad,
            ),
        horizontalArrangement = if (isSelf) Arrangement.End else Arrangement.Start,
    ) {
        // Reserve the same leading column on the first bubble and its continuations.
        if (showAvatar) {
            if (showSender) {
                val avatarShape = LocalAvatarShape.current.let { if (it == AvatarShape.DEFAULT) CircleShape else it.shape(isChannel = false) }
                val avatarMod =
                    Modifier
                        .padding(end = 8.dp, top = 2.dp)
                        .shadow(comfortableElevation(COMFORTABLE_BUBBLE_ELEVATION), avatarShape)
                        .testTag("chat_sender_avatar")
                        .nicknameClicks(onSenderClick, onSenderLongClick)
                Avatar(
                    name = sender,
                    size = spacing.bubbleAvatar,
                    modifier = avatarMod,
                    networkId = networkId,
                    account = senderAccount,
                )
            } else {
                Box(Modifier.width(spacing.bubbleAvatarColumn))
            }
        }

        MessagePaintedContent(
            modifier =
                Modifier
                    .chatBubbleWidth(if (showAvatar) spacing.bubbleAvatarColumn else 0.dp)
                    .then(containerModifier)
                    .then(surfaceModifier),
            sourceModifier =
                Modifier.messageRowClicks(
                    onClick = onClick,
                    onClickLabel = onClickLabel,
                    onLongPress = onLongPress,
                    onLongPressLabel = onLongPressLabel ?: actionsLabel,
                ),
            contentModifier = Modifier.padding(horizontal = spacing.bubbleInnerHPad, vertical = spacing.bubbleInnerVPad),
            parentColor = bubbleColor,
            sourceWrapper = sourceWrapper,
            trailingContent = trailingContent,
        ) {
            if (showSender && !isSelf) {
                val nameInk = nickColors.nick(sender, MaterialTheme.colorScheme.onSurfaceVariant)
                val nameBackground =
                    if (senderIsFriend) {
                        MaterialTheme.colorScheme.primary
                            .copy(alpha = 0.12f)
                            .compositeOver(bubbleColor)
                    } else {
                        bubbleColor
                    }
                val normalNameBackground =
                    if (senderIsFriend) scheme.primary.copy(alpha = 0.12f).compositeOver(bubbleRoles.normalContainer) else bubbleRoles.normalContainer
                val baseNameColor =
                    remember(nameInk, nameBackground, normalNameBackground, dimmed, nickColors, sender, explicitFill) {
                        messageContentColor(nameInk, nameBackground, dimmed, normalNameBackground, explicitFill || !nickColors.preservesAuthoredIdentity(sender, fallbackIsAuthored = true))
                    }
                val nameColor =
                    remember(profileNickInk, baseNameColor, nameBackground, normalNameBackground, dimmed) {
                        if (profileNickInk == Color.Unspecified) {
                            baseNameColor
                        } else {
                            messageContentColor(profileNickInk, nameBackground, dimmed, normalNameBackground, adjustPaletteReadability = true)
                        }
                    }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.nicknameClicks(onSenderClick, onSenderLongClick),
                ) {
                    Text(
                        text = botDisplayName(displaySender, isBot),
                        color = nameColor,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        fontWeight = FontWeight.Bold,
                        // Friend tint: a subtle theme-primary rounded background behind the name,
                        // layered under the nick color.
                        modifier =
                            Modifier
                                .weight(1f, fill = false)
                                .then(if (senderIsFriend) Modifier.senderNickTint() else Modifier)
                                .reportSenderPosition(onSenderPositioned),
                    )
                    if (senderIsFriend) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = null,
                            tint = baseNameColor,
                            modifier =
                                Modifier
                                    .padding(start = 4.dp)
                                    .size(12.dp),
                        )
                    }
                }
            }
            if (kind == MessageKind.NOTICE) {
                Text(
                    text = stringResource(R.string.chat_notice_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                    fontWeight = FontWeight.Medium,
                )
            }

            reply?.let { ReplyMiniBubble(it, nickColors, onReplyClick, bubbleColor, dimmed) }
            if (visibleAlbumUrls.isNotEmpty()) {
                PhotoAlbumPreview(visibleAlbumUrls, networkId, textColor, onLongPress)
            }

            if (text.isNotBlank()) {
                val selecting = LocalMessageSelection.current != null
                // Linkify http(s) URLs so the body is tappable even when the preview fails
                // ; LinkAnnotation.Url uses the platform URI open handler. Known-nick
                // @mentions are colored with the nick's own color. Body build is memoized per
                // (text, mention inputs) so it doesn't re-run every recomposition/scroll frame.
                val linkColor =
                    if (isSelf || mentionHighlighted || kind == MessageKind.NOTICE) {
                        scheme.readableForeground(bubbleRoles.normalContent, bubbleColor)
                    } else {
                        scheme.readableForeground(scheme.primary, bubbleColor)
                    }
                val nickMentionStyle = LocalNickMentionStyle.current.let { if (selecting && it == NickMentionStyle.CHIP) NickMentionStyle.NONE else it }
                val mentionColor = rememberMentionColor(knownNicks, nickColors, identityRules, nickMentionStyle, onMentionClick != null)
                val mentionsActive = knownNicks.isNotEmpty() && (nickColors.enabled || nickMentionStyle != NickMentionStyle.NONE || onMentionClick != null)
                val revealSameColorIrcText = LocalRevealSameColorIrcText.current
                val body =
                    remember(
                        selecting,
                        adjustPaletteReadability,
                        revealSameColorIrcText,
                        explicitFill,
                        nickColors,
                        text,
                        mediaUrls,
                        visibleAlbumUrls,
                        audioPreviewUrls,
                        linkColor,
                        mentionsActive,
                        mentionColor,
                        onMentionClick,
                        triggerNick,
                        highlightCaseMapping,
                        nickMentionStyle,
                        nickColors.enabled,
                        codeBackground,
                        codeColor,
                        bubbleColor,
                        bodyColor,
                        dimmed,
                    ) {
                        linkifiedBody(
                            text,
                            linkColor,
                            mentionsActive,
                            mentionColor,
                            codeBackground,
                            codeColor,
                            bubbleColor,
                            bodyColor,
                            minimumContrast = if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST,
                            normalContainerColor = bubbleRoles.normalContainer,
                            nickMentionStyle = nickMentionStyle,
                            mentionColorsEnabled = nickColors.enabled,
                            onMentionClick = onMentionClick.takeUnless { selecting },
                            adjustPaletteReadability = adjustPaletteReadability,
                            fitMentionColor = { explicitFill || !nickColors.preservesAuthoredIdentity(it) },
                            fitLinkColor = fitBodyInk,
                            highlightNick = triggerNick,
                            highlightCaseMapping = highlightCaseMapping,
                            receiptNickColor = nickColors::mention,
                            includeNonWebLinks = true,
                            revealSameColorIrcText = revealSameColorIrcText,
                        ).let { if (selecting) it else it.withoutPreviewUrls(visibleAlbumUrls.ifEmpty { mediaUrls }, audioPreviewUrls) }
                    }
                if (body.isNotBlank()) {
                    FoolBodyText(
                        text = body,
                        concealment = LocalFoolBodyConcealment.current,
                        onLinkLongPress = onLongPress,
                        onSenderLongClick = onSenderLongClick,
                        onMentionLongClick = onMentionLongClick,
                        color = bodyColor,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            mediaUrls.forEachIndexed { index, url ->
                key(index, url) {
                    InlineMediaPreview(
                        url = url,
                        networkId = networkId,
                        onOpenMedia = onOpenMedia,
                        onLongPress = onLongPress,
                        originColor = textColor,
                        sourceModifier = Modifier.padding(vertical = 2.dp),
                        modifier =
                            Modifier
                                .heightIn(max = 280.dp)
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(12.dp))),
                    )
                }
            }

            MessageLinkPreviewSlot(linkPreview, networkId, linkPreviewLoading, linkPreviewResolved, onLinkPreviewClick)

            val showMetadata = !LocalAudioPlayerOwnsMessageMetadata.current
            if (showMetadata || (isSelf && showSender)) {
                Row(
                    modifier = Modifier.align(Alignment.End).testTag("message_metadata"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelf && showSender) {
                        val selfNameColor =
                            remember(profileNickInk, textColor, bubbleColor, bubbleRoles.normalContainer, dimmed) {
                                if (profileNickInk == Color.Unspecified) {
                                    textColor
                                } else {
                                    messageContentColor(profileNickInk, bubbleColor, dimmed, bubbleRoles.normalContainer, adjustPaletteReadability = true)
                                }
                            }
                        Text(
                            text = botDisplayName(displaySender, isBot),
                            color = selfNameColor,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .weight(1f, fill = false)
                                    .padding(end = 6.dp)
                                    .testTag("self_sender_label")
                                    .reportSenderPosition(onSenderPositioned),
                        )
                    }
                    if (showMetadata) {
                        val metadataInk = if (failed) MaterialTheme.colorScheme.error else textColor
                        val metadataColor = if (failed) messageContentColor(metadataInk, bubbleColor, dimmed, bubbleRoles.normalContainer, adjustPaletteReadability = true) else textColor
                        MessageStatusIcon(
                            isSelf = isSelf,
                            pending = pending,
                            failed = failed,
                            contentColor = metadataColor,
                        )
                        if (LocalTimestampConfig.current.show) {
                            Text(
                                text = displayedTime,
                                style = MaterialTheme.typography.labelSmall,
                                color = messageTimestampColor(metadataColor, bubbleColor),
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }
                }
            }

            ReactionRow(
                reactions = reactions,
                onReact = onReact,
                isSelf = isSelf,
                chipElevation = comfortableElevation(COMFORTABLE_CONTENT_ELEVATION),
                onOpenReactions = onOpenReactions,
            )
        }
    }
}

/**
 * COMFORTABLE ACTION renderer: a thin content-sized tinted bubble. A small inline avatar stands in
 * for the `* ` marker; the nick opens the message text itself (bold, upright) with the italic body
 * flowing after it, via [buildActionLine] without the star. Keeps the tertiary tint so emotes stay
 * visually distinct from ordinary bubbles; links/mentions/code keep working as in a normal message.
 */
@Composable
private fun ComfortableActionBubble(
    sender: String,
    displaySender: String,
    text: String,
    formattedTime: String,
    isSelf: Boolean,
    isBot: Boolean,
    nickColors: NickColorScheme,
    profileNickInk: Color,
    spacing: io.github.trevarj.motd.ui.theme.MotdSpacing,
    networkId: Long?,
    senderAccount: String?,
    modifier: Modifier = Modifier,
    showSender: Boolean = true,
    hasMention: Boolean = false,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    dimmed: Boolean = false,
    senderIsFriend: Boolean = false,
    failed: Boolean = false,
    pending: Boolean = false,
    reply: ReplyPreviewState? = null,
    onReplyClick: (() -> Unit)? = null,
    mediaUrls: List<String> = emptyList(),
    audioPreviewUrls: List<String> = emptyList(),
    linkPreview: LinkPreview? = null,
    linkPreviewLoading: Boolean = false,
    linkPreviewResolved: Boolean = false,
    reactions: List<ReactionChip> = emptyList(),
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
) {
    val actionsLabel = stringResource(R.string.chat_bubble_actions)
    val selecting = LocalMessageSelection.current != null
    val actionDescription = stringResource(R.string.chat_action_message)
    val actionLabel = if (LocalFoolBodyConcealment.current.concealed) actionAccessibilityLabel(displaySender, "") else actionAccessibilityLabel(displaySender, text)
    val scheme = MaterialTheme.colorScheme
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val semanticColors = LocalMotdSemanticColors.current
    val roles =
        remember(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.background, semanticColors.warningContainer, semanticColors.onWarningContainer, isSelf, hasMention, dimmed) {
            messageBubbleRoleColors(scheme, isSelf, hasMention, MessageKind.ACTION, semanticColors, dimmed)
        }
    val backgroundAlpha = LocalMessageBackgroundOpacityPercent.current / 100f
    val rowFill = messageBackingFill(roles.container, backgroundAlpha)
    val rowColor = rowFill.compositeOver(scheme.background)
    val bodyInk = readingInk(scheme)
    val bodyColor = remember(bodyInk, rowColor, roles, dimmed, adjustPaletteReadability) { messageContentColor(bodyInk, rowColor, dimmed, roles.normalContainer, adjustPaletteReadability) }
    val nameColor = profileNickInk.takeOrElse { nickColors.nick(sender, MaterialTheme.colorScheme.onSurface) }
    val linkColor = roles.normalContent
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val codeColor = bodyInk
    val nickMentionStyle = LocalNickMentionStyle.current.let { if (selecting && it == NickMentionStyle.CHIP) NickMentionStyle.NONE else it }
    val mentionColor = rememberMentionColor(knownNicks, nickColors, identityRules, nickMentionStyle, onMentionClick != null)
    val mentionsActive = knownNicks.isNotEmpty() && (nickColors.enabled || nickMentionStyle != NickMentionStyle.NONE || onMentionClick != null)
    val friendTint =
        if (senderIsFriend) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            Color.Unspecified
        }
    val senderLink =
        remember(onSenderClick, selecting) {
            onSenderClick?.takeUnless { selecting }?.let { callback ->
                LinkAnnotation.Clickable(
                    tag = "action-sender",
                    styles = TextLinkStyles(style = SpanStyle()),
                    linkInteractionListener = { callback() },
                )
            }
        }

    // Tighten the inner (grouped) top corner like an ordinary bubble. ACTION always opens a new
    // group (showsSender), so this is the full corner in practice, but mirror the bubble logic.
    val groupedCorner = spacing.bubbleGroupedCorner
    val topCorner = if (showSender) spacing.bubbleCorner else groupedCorner
    val shape =
        if (isSelf) {
            RoundedCornerShape(topStart = spacing.bubbleCorner, topEnd = topCorner, bottomEnd = groupedCorner, bottomStart = spacing.bubbleCorner)
        } else {
            RoundedCornerShape(topStart = topCorner, topEnd = spacing.bubbleCorner, bottomEnd = spacing.bubbleCorner, bottomStart = groupedCorner)
        }

    val hideAvatar = avatarsHidden()
    val revealSameColorIrcText = LocalRevealSameColorIrcText.current
    val actionLine =
        remember(
            selecting,
            adjustPaletteReadability,
            nickColors,
            sender,
            displaySender,
            isBot,
            text,
            mediaUrls,
            audioPreviewUrls,
            nameColor,
            profileNickInk,
            bodyColor,
            linkColor,
            friendTint,
            mentionsActive,
            mentionColor,
            onMentionClick,
            highlightNick,
            highlightCaseMapping,
            nickMentionStyle,
            nickColors.enabled,
            codeBackground,
            codeColor,
            senderLink,
            rowColor,
            dimmed,
        ) {
            buildActionLine(
                sender = botDisplayName(displaySender, isBot),
                text = text,
                nameColor = nameColor,
                bodyColor = bodyColor,
                linkColor = linkColor,
                friendTint = friendTint,
                mentionsActive = mentionsActive,
                mentionColor = mentionColor,
                codeBackground = codeBackground,
                codeColor = codeColor,
                senderLink = senderLink,
                containerColor = rowColor,
                minimumContrast = if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST,
                normalContainerColor = roles.normalContainer,
                nickMentionStyle = nickMentionStyle,
                mentionColorsEnabled = nickColors.enabled,
                onMentionClick = onMentionClick.takeUnless { selecting },
                adjustPaletteReadability = adjustPaletteReadability,
                fitSenderColor = profileNickInk != Color.Unspecified || !nickColors.preservesAuthoredIdentity(sender, fallbackIsAuthored = true),
                fitMentionColor = { !nickColors.preservesAuthoredIdentity(it) },
                highlightNick = highlightNick,
                highlightCaseMapping = highlightCaseMapping,
                receiptNickColor = nickColors::mention,
                fitLinkColor = true,
                revealSameColorIrcText = revealSameColorIrcText,
            ).let { if (selecting) it else it.withoutPreviewUrls(mediaUrls, audioPreviewUrls) }
        }

    Row(
        modifier =
            modifier.fillMaxWidth().padding(
                horizontal = spacing.messageOuterHPad,
                vertical = spacing.bubbleRowVPad,
            ),
        horizontalArrangement = if (isSelf) Arrangement.End else Arrangement.Start,
    ) {
        MessagePaintedContent(
            modifier =
                Modifier
                    .chatBubbleWidth()
                    .then(containerModifier)
                    .shadow(if (backgroundAlpha == 0f) 0.dp else comfortableElevation(COMFORTABLE_BUBBLE_ELEVATION), shape)
                    .clip(shape)
                    .messageBacking(rowFill),
            sourceModifier =
                Modifier
                    .testTag("chat_action_row")
                    .semantics {
                        contentDescription = actionLabel
                        stateDescription = actionDescription
                    }.messageRowClicks(
                        onClick = onClick,
                        onClickLabel = onClickLabel,
                        onLongPress = onLongPress,
                        onLongPressLabel = onLongPressLabel ?: actionsLabel,
                    ),
            contentModifier = Modifier.padding(horizontal = spacing.bubbleInnerHPad, vertical = spacing.bubbleInnerVPad),
            parentColor = rowColor,
            sourceWrapper = sourceWrapper,
            trailingContent = trailingContent,
        ) {
            reply?.let { ReplyMiniBubble(it, nickColors, onReplyClick, rowColor, dimmed) }

            Row(verticalAlignment = Alignment.Top) {
                if (!hideAvatar) {
                    val avatarShape = LocalAvatarShape.current.let { if (it == AvatarShape.DEFAULT) CircleShape else it.shape(isChannel = false) }
                    val avatarMod =
                        Modifier
                            .padding(end = 6.dp, top = 2.dp)
                            .size(20.dp)
                            .shadow(comfortableElevation(COMFORTABLE_CONTENT_ELEVATION), avatarShape)
                            .testTag("chat_sender_avatar")
                            .nicknameClicks(onSenderClick, onSenderLongClick)
                    Avatar(
                        name = sender,
                        size = 20.dp,
                        modifier = avatarMod,
                        networkId = networkId,
                        account = senderAccount,
                    )
                }
                ActionMarker(rowColor, rowFill.alpha < 1f)
                FoolBodyText(
                    text = actionLine,
                    concealment = LocalFoolBodyConcealment.current,
                    onLinkLongPress = onLongPress,
                    onSenderLongClick = onSenderLongClick,
                    onMentionLongClick = onMentionLongClick,
                    inlineBody = true,
                    style =
                        MaterialTheme.typography.bodyLarge.copy(
                            fontStyle = FontStyle.Italic,
                            fontSynthesis = FontSynthesis.Style,
                        ),
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .alignBy(FirstBaseline)
                            .testTag("chat_action_text"),
                )
                val showTime = LocalTimestampConfig.current.show
                if (!LocalAudioPlayerOwnsMessageMetadata.current && (isSelf || showTime)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .then(if (showTime) Modifier.alignBy(FirstBaseline) else Modifier.align(Alignment.CenterVertically))
                                .padding(start = 8.dp),
                    ) {
                        val metadataInk = if (failed) MaterialTheme.colorScheme.error else roles.normalContent
                        val metadataColor = messageContentColor(metadataInk, rowColor, dimmed, roles.normalContainer, adjustPaletteReadability = true)
                        MessageStatusIcon(
                            isSelf = isSelf,
                            pending = pending,
                            failed = failed,
                            contentColor = metadataColor,
                        )
                        if (showTime) {
                            Text(
                                text = formattedTime,
                                style = MaterialTheme.typography.labelSmall,
                                color = messageTimestampColor(metadataColor, rowColor),
                            )
                        }
                    }
                }
            }

            mediaUrls.forEachIndexed { index, url ->
                key(index, url) {
                    InlineMediaPreview(
                        url = url,
                        networkId = networkId,
                        onOpenMedia = onOpenMedia,
                        onLongPress = onLongPress,
                        originColor = roles.content,
                        sourceModifier = Modifier.padding(top = 2.dp).widthIn(max = 280.dp),
                        modifier =
                            Modifier
                                .heightIn(max = 240.dp)
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(10.dp))),
                    )
                }
            }

            MessageLinkPreviewSlot(linkPreview, networkId, linkPreviewLoading, linkPreviewResolved, onLinkPreviewClick)

            ReactionRow(
                reactions = reactions,
                onReact = onReact,
                isSelf = isSelf,
                chipElevation = comfortableElevation(COMFORTABLE_CONTENT_ELEVATION),
                onOpenReactions = onOpenReactions,
            )
        }
    }
}

@Composable
private fun ActionMessageRow(
    sender: String,
    displaySender: String,
    networkId: Long?,
    text: String,
    formattedTime: String,
    isSelf: Boolean,
    isBot: Boolean,
    nickColors: NickColorScheme,
    profileNickInk: Color,
    modifier: Modifier = Modifier,
    hasMention: Boolean = false,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    dimmed: Boolean = false,
    failed: Boolean = false,
    pending: Boolean = false,
    reply: ReplyPreviewState? = null,
    onReplyClick: (() -> Unit)? = null,
    mediaUrls: List<String> = emptyList(),
    audioPreviewUrls: List<String> = emptyList(),
    linkPreview: LinkPreview? = null,
    linkPreviewLoading: Boolean = false,
    linkPreviewResolved: Boolean = false,
    reactions: List<ReactionChip> = emptyList(),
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
) {
    val actionsLabel = stringResource(R.string.chat_bubble_actions)
    val selecting = LocalMessageSelection.current != null
    val actionDescription = stringResource(R.string.chat_action_message)
    val actionLabel = if (LocalFoolBodyConcealment.current.concealed) actionAccessibilityLabel(displaySender, "") else actionAccessibilityLabel(displaySender, text)
    val spacing = LocalSpacing.current
    val showWarningFill = hasMention && !spacing.twoLine
    val scheme = MaterialTheme.colorScheme
    val rowColor =
        if (showWarningFill) {
            LocalMotdSemanticColors.current.warningContainer.copy(alpha = MENTION_ROW_TINT_ALPHA)
        } else {
            scheme.tertiaryContainer.copy(alpha = ACTION_ROW_TINT_ALPHA)
        }
    val normalPaintedRow = rowColor.compositeOver(scheme.background)
    val paintedRow = messageContainerColor(normalPaintedRow, scheme.background, dimmed)
    val baselineFill = if (spacing.twoLine && !dimmed) twoLineContrastFill(paintedRow) else paintedRow
    val backgroundAlpha = LocalMessageBackgroundOpacityPercent.current / 100f
    val drawFill = messageBackingFill(baselineFill, backgroundAlpha)
    val contrastRow = drawFill.compositeOver(scheme.background)
    val bodyInk = readingInk(scheme)
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val bodyColor = remember(bodyInk, contrastRow, normalPaintedRow, dimmed, adjustPaletteReadability) { messageContentColor(bodyInk, contrastRow, dimmed, normalPaintedRow, adjustPaletteReadability) }
    val nameColor = profileNickInk.takeOrElse { nickColors.nick(sender, scheme.onSurface) }
    val linkColor = scheme.readableForeground(scheme.primary, contrastRow)
    val codeBackground = scheme.surfaceVariant
    val codeColor = bodyInk
    val nickMentionStyle = LocalNickMentionStyle.current.let { if (selecting && it == NickMentionStyle.CHIP) NickMentionStyle.NONE else it }
    val mentionColor = rememberMentionColor(knownNicks, nickColors, identityRules, nickMentionStyle, onMentionClick != null)
    val mentionsActive = knownNicks.isNotEmpty() && (nickColors.enabled || nickMentionStyle != NickMentionStyle.NONE || onMentionClick != null)
    val revealSameColorIrcText = LocalRevealSameColorIrcText.current
    val senderLink =
        remember(onSenderClick, selecting) {
            onSenderClick?.takeUnless { selecting }?.let { callback ->
                LinkAnnotation.Clickable(
                    tag = "action-sender",
                    styles = TextLinkStyles(style = SpanStyle()),
                    linkInteractionListener = { callback() },
                )
            }
        }
    val actionLine =
        remember(
            selecting,
            adjustPaletteReadability,
            revealSameColorIrcText,
            nickColors,
            sender,
            displaySender,
            isBot,
            text,
            mediaUrls,
            audioPreviewUrls,
            nameColor,
            profileNickInk,
            bodyColor,
            linkColor,
            mentionsActive,
            mentionColor,
            onMentionClick,
            highlightNick,
            highlightCaseMapping,
            nickMentionStyle,
            nickColors.enabled,
            codeBackground,
            codeColor,
            senderLink,
            contrastRow,
            dimmed,
        ) {
            buildActionLine(
                sender = botDisplayName(displaySender, isBot),
                text = text,
                nameColor = nameColor,
                bodyColor = bodyColor,
                linkColor = linkColor,
                mentionsActive = mentionsActive,
                mentionColor = mentionColor,
                codeBackground = codeBackground,
                codeColor = codeColor,
                senderLink = senderLink,
                containerColor = contrastRow,
                minimumContrast = if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST,
                normalContainerColor = normalPaintedRow,
                nickMentionStyle = nickMentionStyle,
                mentionColorsEnabled = nickColors.enabled,
                onMentionClick = onMentionClick.takeUnless { selecting },
                adjustPaletteReadability = adjustPaletteReadability,
                fitSenderColor = profileNickInk != Color.Unspecified || !nickColors.preservesAuthoredIdentity(sender, fallbackIsAuthored = true),
                fitMentionColor = { !nickColors.preservesAuthoredIdentity(it) },
                highlightNick = highlightNick,
                highlightCaseMapping = highlightCaseMapping,
                receiptNickColor = nickColors::mention,
                revealSameColorIrcText = revealSameColorIrcText,
            ).let { if (selecting) it else it.withoutPreviewUrls(mediaUrls, audioPreviewUrls) }
        }
    val backingInset = if (spacing.twoLine) TwoLineBackingInset else 0.dp
    val backingShape = if (spacing.twoLine) TwoLineSingleBacking else RectangleShape
    val actionVPad = spacing.actionVPad + if (spacing.twoLine) TwoLineCapVPad else 0.dp

    // The caller's modifier carries the stable per-message semantics. Keep the ACTION-specific
    // identity on a nested layout node so its test tag does not compete with that message tag.
    Box(modifier = modifier.fillMaxWidth()) {
        MessagePaintedContent(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(containerModifier)
                    .messageBacking(drawFill, shape = backingShape, horizontalInset = backingInset)
                    .then(
                        when {
                            spacing.twoLine -> {
                                Modifier
                                    .twoLineMentionTreatment(backingShape, hasMention, contrastRow, bodyColor, dimmed, drawFill.alpha < 1f)
                                    .twoLineMessageBorder(backingShape)
                            }

                            hasMention -> {
                                Modifier.compactActionMentionRail(scheme.primary)
                            }

                            else -> {
                                Modifier
                            }
                        },
                    ),
            sourceModifier =
                Modifier
                    .testTag("chat_action_row")
                    .semantics {
                        contentDescription = actionLabel
                        stateDescription = actionDescription
                    }.messageRowClicks(
                        onClick = onClick,
                        onClickLabel = onClickLabel,
                        onLongPress = onLongPress,
                        onLongPressLabel = onLongPressLabel ?: actionsLabel,
                    ),
            contentModifier = Modifier.padding(horizontal = spacing.messageOuterHPad, vertical = actionVPad),
            parentColor = contrastRow,
            sourceWrapper = sourceWrapper,
            trailingContent = trailingContent,
        ) {
            reply?.let {
                ReplyMiniBubble(it, nickColors, onReplyClick, contrastRow, dimmed)
            }

            Row(verticalAlignment = Alignment.Top) {
                ActionMarker(contrastRow, drawFill.alpha < 1f)
                FoolBodyText(
                    text = actionLine,
                    concealment = LocalFoolBodyConcealment.current,
                    onLinkLongPress = onLongPress,
                    onSenderLongClick = onSenderLongClick,
                    onMentionLongClick = onMentionLongClick,
                    inlineBody = true,
                    style =
                        MaterialTheme.typography.bodyLarge.copy(
                            fontStyle = FontStyle.Italic,
                            fontSynthesis = FontSynthesis.Style,
                        ),
                    modifier =
                        Modifier
                            .weight(1f)
                            .alignBy(FirstBaseline)
                            .testTag("chat_action_text"),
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
                                .heightIn(max = 240.dp)
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(10.dp))),
                    )
                }
            }

            MessageLinkPreviewSlot(linkPreview, networkId, linkPreviewLoading, linkPreviewResolved, onLinkPreviewClick, compact = spacing.compact)

            ReactionRow(reactions = reactions, onReact = onReact, isSelf = isSelf, onOpenReactions = onOpenReactions)
        }
    }
}

/** Italic rich-text body shared by every ACTION renderer; links/mentions/code keep working. */
internal fun buildActionBody(
    text: String,
    bodyColor: Color,
    linkColor: Color,
    mentionsActive: Boolean = true,
    mentionColor: (String) -> Color? = { null },
    codeBackground: Color = Color.Unspecified,
    codeColor: Color = Color.Unspecified,
    containerColor: Color = Color.Unspecified,
    minimumContrast: Double = MESSAGE_TEXT_CONTRAST,
    normalContainerColor: Color = containerColor,
    nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    mentionColorsEnabled: Boolean = true,
    onMentionClick: ((String) -> Unit)? = null,
    adjustPaletteReadability: Boolean = false,
    fitMentionColor: (String) -> Boolean = { true },
    fitLinkColor: Boolean = adjustPaletteReadability,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    receiptNickColor: (String) -> Color = { linkColor },
    revealSameColorIrcText: Boolean = false,
): AnnotatedString =
    buildAnnotatedString {
        // fontSynthesis is explicit because some OEM system fonts (e.g. Nothing OS) ship no italic
        // face; with the default null synthesis, FontStyle.Italic is honored by layout but the glyphs
        // render upright. FontSynthesis.Style forces an oblique slant on the plain and link runs so the
        // emote reads as italic regardless of the resolved typeface. Code stays upright by design.
        appendRichText(
            text = text,
            plainStyle =
                SpanStyle(
                    color = bodyColor,
                    fontStyle = FontStyle.Italic,
                    fontSynthesis = FontSynthesis.Style,
                ),
            linkStyle =
                SpanStyle(
                    color = linkColor,
                    fontStyle = FontStyle.Italic,
                    fontSynthesis = FontSynthesis.Style,
                    textDecoration = TextDecoration.Underline,
                ),
            codeStyle =
                SpanStyle(
                    color = codeColor,
                    background = codeBackground,
                    fontFamily = FontFamily.Monospace,
                    fontStyle = FontStyle.Normal,
                ),
            mentionColor = if (mentionsActive || onMentionClick != null) mentionColor else ({ null }),
            containerColor = containerColor,
            contentColor = bodyColor,
            minimumContrast = minimumContrast,
            normalContainerColor = normalContainerColor,
            nickMentionStyle = nickMentionStyle,
            mentionColorsEnabled = mentionColorsEnabled,
            onMentionClick = onMentionClick,
            adjustPaletteReadability = adjustPaletteReadability,
            fitMentionColor = fitMentionColor,
            fitLinkColor = fitLinkColor,
            highlightNick = highlightNick,
            highlightCaseMapping = highlightCaseMapping,
            receiptNickColor = receiptNickColor,
            revealSameColorIrcText = revealSameColorIrcText,
        )
    }

@Composable
private fun RowScope.ActionMarker(
    fill: Color,
    wallpaperVisible: Boolean,
) {
    val accent = MaterialTheme.colorScheme.tertiary
    val ink = remember(accent, fill) { ensureContrast(accent, listOf(fill), 3.0) }
    Box(
        Modifier
            .alignBy { it.measuredHeight * 6 / 7 }
            .padding(end = 4.dp)
            .size(14.dp)
            .testTag("chat_action_marker")
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * (4f / 9f)
                val control = radius / 4f
                val star =
                    Path().apply {
                        moveTo(center.x, center.y - radius)
                        quadraticTo(center.x + control, center.y - control, center.x + radius, center.y)
                        quadraticTo(center.x + control, center.y + control, center.x, center.y + radius)
                        quadraticTo(center.x - control, center.y + control, center.x - radius, center.y)
                        quadraticTo(center.x - control, center.y - control, center.x, center.y - radius)
                        close()
                    }
                val keyline = if (wallpaperVisible) Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round) else null
                onDrawBehind {
                    if (keyline != null) drawPath(star, fill, style = keyline)
                    drawPath(star, ink)
                }
            },
    )
}

internal fun buildActionLine(
    sender: String,
    text: String,
    nameColor: Color,
    bodyColor: Color,
    linkColor: Color,
    friendTint: Color = Color.Unspecified,
    mentionsActive: Boolean = true,
    mentionColor: (String) -> Color? = { null },
    codeBackground: Color = Color.Unspecified,
    codeColor: Color = Color.Unspecified,
    senderLink: LinkAnnotation? = null,
    containerColor: Color = Color.Unspecified,
    minimumContrast: Double = MESSAGE_TEXT_CONTRAST,
    normalContainerColor: Color = containerColor,
    nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    mentionColorsEnabled: Boolean = true,
    onMentionClick: ((String) -> Unit)? = null,
    adjustPaletteReadability: Boolean = false,
    fitSenderColor: Boolean = true,
    fitMentionColor: (String) -> Boolean = { true },
    fitLinkColor: Boolean = adjustPaletteReadability,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    receiptNickColor: (String) -> Color = { linkColor },
    revealSameColorIrcText: Boolean = false,
): AnnotatedString =
    buildAnnotatedString {
        val nameBackground =
            if (friendTint == Color.Unspecified || containerColor == Color.Unspecified) containerColor else friendTint.compositeOver(containerColor)
        val normalNameBackground =
            if (friendTint == Color.Unspecified || normalContainerColor == Color.Unspecified) normalContainerColor else friendTint.compositeOver(normalContainerColor)
        val senderStyle =
            SpanStyle(
                color = if (nameBackground == Color.Unspecified) nameColor else messageContentColor(nameColor, nameBackground, minimumContrast == DIMMED_MESSAGE_TEXT_CONTRAST, normalNameBackground, adjustPaletteReadability = fitSenderColor),
                fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Normal,
                background = friendTint,
            )
        if (senderLink != null) {
            withLink(senderLink) { withStyle(senderStyle) { append(sender) } }
        } else {
            withStyle(senderStyle) { append(sender) }
        }
        append(" ")
        pushStringAnnotation(FOOL_BODY_RANGE, "")
        append(
            buildActionBody(
                text = text,
                bodyColor = bodyColor,
                linkColor = linkColor,
                mentionsActive = mentionsActive,
                mentionColor = mentionColor,
                codeBackground = codeBackground,
                codeColor = codeColor,
                containerColor = containerColor,
                minimumContrast = minimumContrast,
                normalContainerColor = normalContainerColor,
                nickMentionStyle = nickMentionStyle,
                mentionColorsEnabled = mentionColorsEnabled,
                onMentionClick = onMentionClick,
                adjustPaletteReadability = adjustPaletteReadability,
                fitMentionColor = fitMentionColor,
                fitLinkColor = fitLinkColor,
                highlightNick = highlightNick,
                highlightCaseMapping = highlightCaseMapping,
                receiptNickColor = receiptNickColor,
                revealSameColorIrcText = revealSameColorIrcText,
            ),
        )
        pop()
    }

private fun Modifier.compactActionMentionRail(accent: Color): Modifier =
    drawWithContent {
        drawContent()
        val railWidth = 3.dp.toPx().coerceAtMost(size.width)
        val insetY = 2.dp.toPx()
        val railX = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - railWidth
        drawRoundRect(
            color = accent,
            topLeft = Offset(railX, insetY),
            size = Size(railWidth, (size.height - insetY * 2).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(railWidth / 2f, railWidth / 2f),
        )
    }

private val TwoLineSingleBacking = RoundedCornerShape(12.dp)
private val TwoLineStartBacking = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
private val TwoLineEndBacking = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
private val TwoLineBackingInset = 4.dp
private val TwoLineCapVPad = 4.dp

@Composable
private fun Modifier.twoLineMessageBorder(
    shape: Shape,
    joinAbove: Boolean = false,
    joinBelow: Boolean = false,
): Modifier {
    if (!LocalTwoLineMessageBorders.current) return this
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    return drawWithCache {
        val inset = TwoLineBackingInset.toPx().coerceAtMost(size.width / 2f)
        val extent = Size(size.width - 2 * inset, size.height)
        val width = 1.dp.toPx()
        val top = if (joinAbove) 0f else width
        val bottom = if (joinBelow) 0f else width
        val outline = shape.createOutline(extent, layoutDirection, this)
        val border =
            Path().apply {
                if (extent.width <= 2 * width || extent.height <= top + bottom) {
                    addOutline(outline)
                } else if (outline is Outline.Rectangle) {
                    val right = extent.width - width
                    val lower = extent.height - bottom
                    if (top > 0f) addRect(Rect(0f, 0f, extent.width, top))
                    if (bottom > 0f) addRect(Rect(0f, lower, extent.width, extent.height))
                    addRect(Rect(0f, top, width, lower))
                    addRect(Rect(right, top, extent.width, lower))
                } else {
                    fillType = PathFillType.EvenOdd
                    addOutline(outline)
                    val inner = Rect(width, top, extent.width - width, extent.height - bottom)
                    if (outline is Outline.Rounded) {
                        val corners = outline.roundRect

                        fun CornerRadius.inset(vertical: Float) = CornerRadius((x - width).coerceAtLeast(0f), (y - vertical).coerceAtLeast(0f))
                        addRoundRect(
                            RoundRect(
                                inner.left,
                                inner.top,
                                inner.right,
                                inner.bottom,
                                corners.topLeftCornerRadius.inset(top),
                                corners.topRightCornerRadius.inset(top),
                                corners.bottomRightCornerRadius.inset(bottom),
                                corners.bottomLeftCornerRadius.inset(bottom),
                            ),
                        )
                    } else {
                        addRect(inner)
                    }
                }
            }
        onDrawWithContent {
            drawContent()
            translate(inset, 0f) { drawPath(border, color) }
        }
    }
}

@Composable
private fun Modifier.twoLineMentionTreatment(
    shape: Shape,
    hasMention: Boolean,
    contrastFill: Color,
    bodyInk: Color,
    dimmed: Boolean,
    wallpaperVisible: Boolean,
    joinAbove: Boolean = false,
    joinBelow: Boolean = false,
): Modifier {
    if (!hasMention) return this
    val primary = MaterialTheme.colorScheme.primary
    val railColor = remember(primary, contrastFill) { ensureContrast(primary, listOf(contrastFill), 3.0) }
    // Keep an inner keyline when wallpaper can match the primary rail.
    val edgeColor =
        if (wallpaperVisible) {
            remember(contrastFill, railColor) { ensureContrast(contrastFill, listOf(railColor), 3.0) }
        } else {
            Color.Unspecified
        }
    val progress = LocalTwoLineMentionShimmer.current
    val sweepColor =
        if (progress == null) {
            Color.Unspecified
        } else {
            remember(railColor, contrastFill, bodyInk, dimmed) {
                val minimum = minOf(contrastRatio(bodyInk, contrastFill), if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST)
                val tint = railColor.copy(alpha = 0.12f)
                // Fit the peak over the effective backing, not the uncomposited row tint.
                if (contrastRatio(bodyInk, tint.compositeOver(contrastFill)) >= minimum) {
                    tint
                } else {
                    (if (bodyInk.luminance() > contrastFill.luminance()) Color.Black else Color.White).copy(alpha = tint.alpha)
                }
            }
        }
    return drawWithCache {
        val inset = TwoLineBackingInset.toPx().coerceAtMost(size.width / 2f)
        val extent = Size(size.width - 2 * inset, size.height)
        val outline = if (shape == RectangleShape) null else shape.createOutline(extent, layoutDirection, this)
        val mask = if (progress != null && outline != null) Path().apply { addOutline(outline) } else null
        val rtl = layoutDirection == LayoutDirection.Rtl
        val corners = (outline as? Outline.Rounded)?.roundRect
        val top = (if (rtl) corners?.topRightCornerRadius else corners?.topLeftCornerRadius) ?: CornerRadius.Zero
        val bottom = (if (rtl) corners?.bottomRightCornerRadius else corners?.bottomLeftCornerRadius) ?: CornerRadius.Zero
        val radiusScale =
            minOf(
                1f,
                extent.width / maxOf(1f, 2f * maxOf(top.x, bottom.x)),
                extent.height / maxOf(1f, top.y + bottom.y),
            )
        val seamGap = 2.dp.toPx()
        val topInset =
            when {
                joinAbove -> 0f
                top.y > 0f -> top.y * radiusScale
                else -> seamGap
            }
        val bottomInset =
            when {
                joinBelow -> 0f
                bottom.y > 0f -> bottom.y * radiusScale
                else -> seamGap
            }
        val railWidth = 3.dp.toPx().coerceAtMost(extent.width / 2f)
        val railHeight = extent.height - topInset - bottomInset
        val railX = if (rtl) size.width - inset - railWidth else inset
        val railTopLeft = Offset(railX, topInset)
        val railSize = Size(railWidth, railHeight)
        val capRadius = CornerRadius(minOf(railWidth, railHeight.coerceAtLeast(0f)) / 2f)
        val rail =
            if (capRadius.x > 0f && (!joinAbove || !joinBelow)) {
                val start = if (joinAbove) CornerRadius.Zero else capRadius
                val end = if (joinBelow) CornerRadius.Zero else capRadius
                Path().apply {
                    addRoundRect(RoundRect(railX, topInset, railX + railWidth, topInset + railHeight, start, start, end, end))
                }
            } else {
                null
            }
        val railBrush =
            if (wallpaperVisible && railWidth > 0f) {
                val edgeWidth = minOf(1.dp.toPx(), railWidth / 3f)
                val split = if (rtl) edgeWidth / railWidth else 1f - edgeWidth / railWidth
                val left = if (rtl) edgeColor else railColor
                val right = if (rtl) railColor else edgeColor
                Brush.horizontalGradient(0f to left, split to left, split to right, 1f to right, startX = railX, endX = railX + railWidth)
            } else {
                SolidColor(railColor)
            }

        val bandWidth = if (progress != null) extent.width * 0.60f else 0f
        val band =
            if (bandWidth > 0f) {
                val edge = sweepColor.copy(alpha = 0f)
                val shoulder = sweepColor.copy(alpha = sweepColor.alpha * 0.45f)
                Brush.horizontalGradient(0f to edge, 0.25f to shoulder, 0.5f to sweepColor, 0.75f to shoulder, 1f to edge, endX = bandWidth)
            } else {
                null
            }
        onDrawWithContent {
            if (band != null) {
                val fraction = progress?.invoke() ?: 0f
                if (fraction > 0f && fraction < 1f) {
                    val position = if (rtl) 1f - fraction else fraction
                    val x = (extent.width + bandWidth) * position - bandWidth
                    withTransform({
                        translate(inset, 0f)
                        if (mask == null) clipRect(0f, 0f, extent.width, extent.height) else clipPath(mask)
                        translate(x, 0f)
                    }) {
                        drawRect(band, size = Size(bandWidth, extent.height))
                    }
                }
            }
            drawContent()
            if (railWidth > 0f && railHeight > 0f) {
                if (rail == null) {
                    drawRect(railBrush, topLeft = railTopLeft, size = railSize)
                } else {
                    drawPath(rail, railBrush)
                }
            }
        }
    }
}

/**
 * TWO_LINE density renderer: a compact two-line message row.
 *  - Line 1: a small avatar, the plain bold nick-colored name (friend star preserved), the own-message
 *    sent check ([MessageStatusIcon], own messages only), and the timestamp.
 *  - Line 2: the message body (linkified), plus the reply preview, inline image, link preview, and
 *    the now-compact reactions.
 *
 * NOTICE gets its label. ACTION uses its own inline renderer before this function.
 * Both directions stay start-aligned with the same sender-turn backing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TwoLineMessageRow(
    sender: String,
    displaySender: String,
    networkId: Long?,
    senderAccount: String?,
    text: String,
    formattedTime: String,
    isSelf: Boolean,
    isBot: Boolean,
    kind: MessageKind,
    nickColors: NickColorScheme,
    profileNickInk: Color,
    spacing: io.github.trevarj.motd.ui.theme.MotdSpacing,
    showSender: Boolean,
    joinAbove: Boolean,
    joinBelow: Boolean,
    joinMentionAbove: Boolean,
    joinMentionBelow: Boolean,
    modifier: Modifier = Modifier,
    hasMention: Boolean = false,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    dimmed: Boolean = false,
    senderIsFriend: Boolean = false,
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
    val hideAvatar = avatarsHidden()
    val nameInk = nickColors.nick(sender, MaterialTheme.colorScheme.onSurfaceVariant)
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val codeColor = readingInk(MaterialTheme.colorScheme)
    // Per-nick row wash (same treatment as COMPACT): a faint tint of the sender's own nick color
    // behind the whole row so runs of a nick's messages are trackable by speaker.
    val tintNickname = LocalNicknameBackgroundsEnabled.current
    val rowTint =
        if (tintNickname) {
            nameInk.copy(alpha = TWO_LINE_ROW_TINT_ALPHA)
        } else {
            Color.Transparent
        }
    val canvas = MaterialTheme.colorScheme.background
    val normalPaintedRow = rowTint.compositeOver(canvas)
    val paintedRow = messageContainerColor(normalPaintedRow, canvas, dimmed)
    val baselineFill = if (tintNickname && !dimmed) twoLineContrastFill(paintedRow) else paintedRow
    val backgroundAlpha = LocalMessageBackgroundOpacityPercent.current / 100f
    val drawFill = messageBackingFill(baselineFill, backgroundAlpha)
    val contrastRow = drawFill.compositeOver(canvas)
    val bodyInk = codeColor
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val bodyColor = remember(bodyInk, contrastRow, normalPaintedRow, dimmed, adjustPaletteReadability) { messageContentColor(bodyInk, contrastRow, dimmed, normalPaintedRow, adjustPaletteReadability) }
    val baseNameColor = remember(nameInk, contrastRow, normalPaintedRow, dimmed, nickColors, sender) { messageContentColor(nameInk, contrastRow, dimmed, normalPaintedRow, !nickColors.preservesAuthoredIdentity(sender, fallbackIsAuthored = true)) }
    val nameColor =
        remember(profileNickInk, baseNameColor, contrastRow, normalPaintedRow, dimmed) {
            if (profileNickInk == Color.Unspecified) {
                baseNameColor
            } else {
                messageContentColor(profileNickInk, contrastRow, dimmed, normalPaintedRow, adjustPaletteReadability = true)
            }
        }
    val shape =
        when {
            joinAbove && joinBelow -> RectangleShape
            joinAbove -> TwoLineEndBacking
            joinBelow -> TwoLineStartBacking
            else -> TwoLineSingleBacking
        }

    MessagePaintedContent(
        modifier =
            modifier
                .fillMaxWidth()
                .then(containerModifier)
                .messageBacking(drawFill, shape = shape, horizontalInset = TwoLineBackingInset)
                .twoLineMentionTreatment(
                    shape,
                    hasMention,
                    contrastRow,
                    bodyColor,
                    dimmed,
                    wallpaperVisible = drawFill.alpha < 1f,
                    joinAbove = joinAbove && joinMentionAbove,
                    joinBelow = joinBelow && joinMentionBelow,
                ).twoLineMessageBorder(shape, joinAbove, joinBelow),
        sourceModifier =
            Modifier.messageRowClicks(
                onClick = onClick,
                onClickLabel = onClickLabel,
                onLongPress = onLongPress,
                onLongPressLabel = onLongPressLabel ?: actionsLabel,
            ),
        contentModifier =
            Modifier.padding(
                start = spacing.messageOuterHPad,
                top = spacing.bubbleRowVPad + if (joinAbove) 0.dp else TwoLineCapVPad,
                end = spacing.messageOuterHPad,
                bottom = spacing.bubbleRowVPad + if (joinBelow) 0.dp else TwoLineCapVPad,
            ),
        parentColor = contrastRow,
        sourceWrapper = sourceWrapper,
        trailingContent =
            trailingContent?.let { trailing ->
                { color ->
                    Column(Modifier.padding(start = twoLineBodyIndent(spacing, hideAvatar))) {
                        trailing(color)
                    }
                }
            },
    ) {
        // Line 1 (header): avatar + nick + (own) sent check + timestamp — only on a group's first
        // message. Continuations (showSender == false) omit the header and indent the body under it.
        if (showSender) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!hideAvatar) {
                    // Center the small avatar against the header line rather than top-pinning it.
                    val avatarMod =
                        Modifier
                            .padding(end = 6.dp)
                            .align(Alignment.CenterVertically)
                            .nicknameClicks(onSenderClick, onSenderLongClick)
                    Avatar(
                        name = sender,
                        size = spacing.bubbleAvatar,
                        modifier = avatarMod,
                        networkId = networkId,
                        account = senderAccount,
                    )
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = botDisplayName(displaySender, isBot),
                        color = nameColor,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .weight(1f, fill = false)
                                .nicknameClicks(onSenderClick, onSenderLongClick)
                                .reportSenderPosition(onSenderPositioned),
                    )
                    if (senderIsFriend) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = null,
                            tint = baseNameColor,
                            modifier = Modifier.padding(start = 4.dp).size(12.dp).testTag("chat_sender_friend_star"),
                        )
                    }
                }
                DenseMessageMetadata(
                    formattedTime = formattedTime,
                    isSelf = isSelf,
                    pending = pending,
                    failed = failed,
                    dimmed = dimmed,
                    fill = contrastRow,
                    normalFill = normalPaintedRow,
                    inline = false,
                )
            }
        }

        // Line 2 always starts under the nick text column. The previous first-row special case
        // started at the row edge while continuations reserved the avatar, producing a visible
        // zig-zag and misaligning rich children within the same sender group.
        val bodyIndent = twoLineBodyIndent(spacing, hideAvatar)
        Column(
            modifier =
                Modifier
                    .padding(
                        start = bodyIndent,
                        top = if (showSender) 2.dp else 0.dp,
                    ).testTag("message_two_line_body"),
        ) {
            reply?.let {
                ReplyMiniBubble(it, nickColors, onReplyClick, contrastRow, dimmed)
            }

            if (kind == MessageKind.NOTICE) {
                Text(
                    text = stringResource(R.string.chat_notice_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = bodyColor,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (albumUrls.isNotEmpty()) {
                PhotoAlbumPreview(albumUrls, networkId, bodyColor, onLongPress)
            }

            if (text.isNotBlank()) {
                val selecting = LocalMessageSelection.current != null
                val linkColor = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, contrastRow)
                val nickMentionStyle = LocalNickMentionStyle.current.let { if (selecting && it == NickMentionStyle.CHIP) NickMentionStyle.NONE else it }
                val mentionColor = rememberMentionColor(knownNicks, nickColors, identityRules, nickMentionStyle, onMentionClick != null)
                val mentionsActive = knownNicks.isNotEmpty() && (nickColors.enabled || nickMentionStyle != NickMentionStyle.NONE || onMentionClick != null)
                // Memoized body build (linkify + mention coloring) so it doesn't re-run per frame.
                val revealSameColorIrcText = LocalRevealSameColorIrcText.current
                val richBody =
                    remember(
                        selecting,
                        adjustPaletteReadability,
                        revealSameColorIrcText,
                        nickColors,
                        text,
                        mediaUrls,
                        albumUrls,
                        audioPreviewUrls,
                        linkColor,
                        mentionsActive,
                        mentionColor,
                        onMentionClick,
                        highlightNick,
                        highlightCaseMapping,
                        nickMentionStyle,
                        nickColors.enabled,
                        codeBackground,
                        codeColor,
                        contrastRow,
                        bodyColor,
                        dimmed,
                    ) {
                        linkifiedBody(
                            text,
                            linkColor,
                            mentionsActive,
                            mentionColor,
                            codeBackground,
                            codeColor,
                            contrastRow,
                            bodyColor,
                            minimumContrast = if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST,
                            normalContainerColor = normalPaintedRow,
                            nickMentionStyle = nickMentionStyle,
                            mentionColorsEnabled = nickColors.enabled,
                            onMentionClick = onMentionClick.takeUnless { selecting },
                            adjustPaletteReadability = adjustPaletteReadability,
                            fitMentionColor = { !nickColors.preservesAuthoredIdentity(it) },
                            highlightNick = highlightNick,
                            highlightCaseMapping = highlightCaseMapping,
                            receiptNickColor = nickColors::mention,
                            includeNonWebLinks = true,
                            revealSameColorIrcText = revealSameColorIrcText,
                        ).let { if (selecting) it else it.withoutPreviewUrls(albumUrls.ifEmpty { mediaUrls }, audioPreviewUrls) }
                    }
                if (richBody.isNotBlank()) {
                    FoolBodyText(
                        text = richBody,
                        concealment = LocalFoolBodyConcealment.current,
                        onLinkLongPress = onLongPress,
                        onSenderLongClick = onSenderLongClick,
                        onMentionLongClick = onMentionLongClick,
                        color = bodyColor,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            mediaUrls.forEachIndexed { index, url ->
                key(index, url) {
                    InlineMediaPreview(
                        url = url,
                        networkId = networkId,
                        onOpenMedia = onOpenMedia,
                        onLongPress = onLongPress,
                        originColor = bodyColor,
                        sourceModifier = Modifier.padding(vertical = 2.dp).widthIn(max = 280.dp),
                        modifier =
                            Modifier
                                .heightIn(max = 240.dp)
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(LocalMediaCornerStyle.current.cornerRadius(10.dp))),
                    )
                }
            }

            MessageLinkPreviewSlot(linkPreview, networkId, linkPreviewLoading, linkPreviewResolved, onLinkPreviewClick)

            ReactionRow(reactions = reactions, onReact = onReact, isSelf = isSelf, onOpenReactions = onOpenReactions)
        }
    }
}

/**
 * Horizontal start shared by first and grouped TWO_LINE bodies: avatar width plus header gap. With
 * avatars hidden there is nothing to clear, so the body aligns flush with the header nick.
 */
internal fun twoLineBodyIndent(
    spacing: io.github.trevarj.motd.ui.theme.MotdSpacing,
    avatarsHidden: Boolean = false,
) = if (avatarsHidden) 0.dp else spacing.bubbleAvatar + 6.dp

/**
 * Delivery status of an own message, in priority order. IRC has no per-recipient read receipt
 * (`draft/read-marker` is a personal, self-only marker), so [SENT] — the bouncer echoed it back —
 * is as far as the ladder goes: there is no "read by them" state to render.
 */
internal enum class MsgStatus { NONE, PENDING, FAILED, SENT }

internal val LocalComposerDelivery = compositionLocalOf<ComposerDelivery?> { null }

/**
 * Pure status decision shared by every render site. Incoming messages ([isSelf] false) are always
 * [NONE]; they're never pending/failed and must not show a check.
 */
internal fun messageStatus(
    isSelf: Boolean,
    pending: Boolean,
    failed: Boolean,
): MsgStatus =
    when {
        !isSelf -> MsgStatus.NONE
        failed -> MsgStatus.FAILED
        pending -> MsgStatus.PENDING
        isSelf -> MsgStatus.SENT
        else -> MsgStatus.NONE
    }

/**
 * The two one-shot morphs the status glyph can owe, one grammar with two endings: the pending clock
 * rotates out and either the delivery check or the failure cross rotates in.
 *
 * Two sibling assets rather than one multi-beat asset. Their frame ranges are identical (0..23,
 * clock at frame 0, settled glyph at the last), so the call site needs no clip spec, no per-beat
 * parked frame and no beat-dependent progress arithmetic -- only which raw resource and which
 * second keypath to recolor. The delivery asset and its pinned frame range are untouched.
 */
internal enum class StatusMorph(
    val rawRes: Int,
    val glyphLayer: String,
) {
    DELIVERED(R.raw.status_delivered, "check"),
    FAILED(R.raw.status_failed, "cross"),
}

/**
 * Which morph, if any, a status change owes.
 *
 * Both endings go through [MotdLottieMotion.playOnceOnTransition], so a row first observed already
 * sent or already failed -- scrollback -- plays nothing and renders its settled vector instead.
 * A retry that lands as sent still earns the delivery morph: it left [MsgStatus.SENT] and returned.
 */
internal fun statusMorph(
    previous: MsgStatus?,
    current: MsgStatus,
): StatusMorph? =
    when {
        MotdLottieMotion.playOnceOnTransition(previous, current, MsgStatus.SENT) -> StatusMorph.DELIVERED
        MotdLottieMotion.playOnceOnTransition(previous, current, MsgStatus.FAILED) -> StatusMorph.FAILED
        else -> null
    }

/**
 * Renders the single leading status glyph (clock / cross / sent-check) for the timestamp row.
 *
 * A row that actually transitions morphs in place through one Lottie node; everything else -- fresh
 * and scrollback rows, animations-off, a failure retried back to pending -- keeps the static vector
 * glyphs and swaps them through [AnimatedContent], exactly as before Lottie existed. The morph is
 * itself the transition, so it deliberately renders outside that [AnimatedContent] rather than
 * being cross-faded away halfway through.
 */
@Composable
internal fun MessageStatusIcon(
    isSelf: Boolean,
    pending: Boolean,
    failed: Boolean,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val status = messageStatus(isSelf, pending, failed)
    if (status == MsgStatus.NONE) return

    val motionEnabled = LocalLottieMotionEnabled.current
    // Hoisted above the AnimatedContent below: the pending clock and the failure cross live on
    // opposite sides of that swap, and per-branch state would forget the transition between them.
    val latch = remember { StatusMorphLatch() }
    // Decided during composition, not in an effect. An effect resolves one frame late, and that
    // frame is enough for AnimatedContent to start cross-fading toward the static failure glyph
    // before the morph tears it back out. Plain fields, not snapshot state: this is derived from
    // `status`, which already invalidates this scope, so observing it would only add a pass.
    val morph = latch.advance(status, motionEnabled)
    if (status == MsgStatus.FAILED && LocalComposerDelivery.current == ComposerDelivery.UNCERTAIN) {
        Icon(
            Icons.Outlined.Info,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.padding(end = 4.dp).size(12.dp),
        )
        return
    }
    if (morph != null) {
        // A fresh animatable per beat. Without the key, a direct failed-to-sent step (a late echo
        // arriving after a reconnect, with no pending in between) would reuse the finished
        // animatable, whose progress is already 1, and the cross would snap to a check.
        key(morph) { StatusMorphIcon(morph, contentColor) }
        return
    }

    AnimatedContent(
        targetState = status == MsgStatus.FAILED,
        transitionSpec = {
            (fadeIn(MotdMotion.microFadeIn) + scaleIn(initialScale = 0.85f, animationSpec = MotdMotion.softSpring))
                .togetherWith(
                    fadeOut(MotdMotion.microFadeOut) +
                        scaleOut(targetScale = 0.95f, animationSpec = MotdMotion.softSpring),
                )
        },
        label = "message_status",
    ) { showFailure ->
        // Mounting Lottie for these would flash a differently proportioned mark for a frame on
        // every row scrolled in, and would keep a LottieDrawable alive per row. Only the row that
        // actually morphs pays for one.
        when {
            showFailure -> FailedIcon(contentColor)
            status == MsgStatus.SENT -> SentIcon(contentColor)
            else -> PendingIcon(contentColor)
        }
    }
}

/**
 * Per-row memory of the last status rendered, and the beat that status change earned.
 *
 * Once chosen, a beat is latched until the status moves again, so the morph stays mounted on its
 * settled last frame instead of being swapped for a static glyph the instant it finishes.
 */
private class StatusMorphLatch {
    private var previous: MsgStatus? = null
    private var morph: StatusMorph? = null

    fun advance(
        status: MsgStatus,
        motionEnabled: Boolean,
    ): StatusMorph? {
        if (previous != status) {
            morph = if (motionEnabled) statusMorph(previous, status) else null
            previous = status
        }
        return morph
    }
}

/**
 * One clock-out/glyph-in morph. Frame 0 of either asset is the pending clock and its last frame is
 * the settled glyph, so the whole composition is the beat and it plays exactly once.
 */
@Composable
private fun StatusMorphIcon(
    morph: StatusMorph,
    contentColor: Color,
) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(morph.rawRes))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        isPlaying = true,
        iterations = 1,
        restartOnPlay = false,
    )
    // The clock reads as metadata, so it keeps the timestamp row's own ink rather than the theme
    // accent: an own bubble is already primaryContainer and an accent check would sit on top of it.
    // The cross earns the same error tint the static [FailedIcon] carries.
    val clockColor = contentColor.toArgb()
    val glyphColor =
        when (morph) {
            StatusMorph.DELIVERED -> contentColor
            StatusMorph.FAILED -> contentColor
        }.toArgb()
    val dynamicProperties =
        remember(morph, clockColor, glyphColor) {
            // Built directly rather than through rememberLottieDynamicProperty: that helper keys on the
            // vararg keypath array's identity, so every recomposition would rebuild the properties and
            // force a keypath re-resolution plus an extra draw pass.
            LottieDynamicProperties(
                listOf(
                    lottieStrokeColor(clockColor, KeyPath("clock", "**")),
                    lottieStrokeColor(glyphColor, KeyPath(morph.glyphLayer, "**")),
                ),
            )
        }
    val description =
        stringResource(
            when (morph) {
                StatusMorph.DELIVERED -> R.string.chat_sent
                StatusMorph.FAILED -> R.string.chat_failed
            },
        )
    LottieAnimation(
        composition = composition,
        // No parked pre-transition frame is needed: the beat is chosen during the same composition
        // that first renders the new status, and `key(morph)` above hands it a fresh animatable, so
        // frame 0 is always the pending clock.
        progress = { progress },
        dynamicProperties = dynamicProperties,
        modifier =
            Modifier
                .padding(end = 4.dp)
                .size(12.dp)
                .semantics { contentDescription = description },
    )
}

/** Small check glyph shown next to the timestamp once the bouncer has echoed an own message back. */
@Composable
internal fun SentIcon(contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(
        Icons.Filled.Done,
        contentDescription = stringResource(R.string.chat_sent),
        tint = contentColor,
        modifier =
            Modifier
                .padding(end = 4.dp)
                .heightIn(max = 12.dp)
                .width(12.dp),
    )
}

/** Small spinner shown next to the timestamp while a message is still sending. */
@Composable
internal fun PendingIcon(contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val description = stringResource(R.string.chat_sending)
    CircularProgressIndicator(
        color = contentColor,
        strokeWidth = 1.5.dp,
        modifier =
            Modifier
                .padding(end = 4.dp)
                .size(12.dp)
                .semantics { contentDescription = description },
    )
}

/**
 * Small error glyph shown next to the timestamp of a failed message.
 *
 * A cross, in the same 12dp slot as the clock and the check, because that is where
 * [StatusMorph.FAILED] settles: a row that morphed clock-to-cross and is then scrolled back to must
 * show the mark it morphed into, not a differently shaped badge in a wider slot.
 */
@Composable
internal fun FailedIcon(contentColor: Color = MaterialTheme.colorScheme.error) {
    Icon(
        Icons.Filled.Close,
        contentDescription = stringResource(R.string.chat_failed),
        tint = contentColor,
        modifier =
            Modifier
                .padding(end = 4.dp)
                .heightIn(max = 12.dp)
                .width(12.dp),
    )
}

/** Remove rendered linked occurrences in one pass; code, formatting and the stored message stay intact. */
internal fun AnnotatedString.withoutPreviewUrls(
    mediaUrls: List<String>,
    audioUrls: List<String> = emptyList(),
): AnnotatedString {
    if (mediaUrls.isEmpty() && audioUrls.isEmpty()) return this
    val counts = mutableMapOf<String, Int>()
    for (url in mediaUrls) {
        val count = counts[url]
        if (count != null) {
            counts[url] = count + 1
        } else if (mediaOriginLabel(url) != null) {
            counts[url] = 1
        }
    }
    var builder: AnnotatedString.Builder? = null
    var cursor = 0
    for (link in getLinkAnnotations(0, length)) {
        val url = (link.item as? LinkAnnotation.Url)?.url ?: continue
        val audio = url in audioUrls
        if (!audio) {
            val count = counts[url] ?: continue
            if (count == 0) continue
            counts[url] = count - 1
        }
        val wrapped =
            audio && link.start > 0 && link.end < length &&
                this[link.start - 1] == '<' && this[link.end] == '>'
        val start = if (wrapped) link.start - 1 else link.start
        val output = builder ?: AnnotatedString.Builder().also { builder = it }
        output.append(subSequence(cursor, start))
        cursor = if (wrapped) link.end + 1 else link.end
        if (start > 0 && this[start - 1] == ' ') {
            while (cursor < length && this[cursor] == ' ') cursor++
        }
    }
    val output = builder ?: return this
    output.append(subSequence(cursor, length))
    val remaining = output.toAnnotatedString()
    val first = remaining.indexOfFirst { !it.isWhitespace() }
    if (first < 0) return AnnotatedString("")
    return remaining.subSequence(first, remaining.indexOfLast { !it.isWhitespace() } + 1)
}

/**
 * Build an [AnnotatedString] with links and colored mentions. URI tokens are scanned before mentions;
 * only the runs between tokens get mention coloring via [appendMentionColored].
 * [mentionColor] returns the nick's color for a
 * known token (matched with the active IRC identity rules) or null for a plain word; when null
 * for everything (no known nicks) the body is a single unstyled run.
 */
internal fun linkifiedBody(
    text: String,
    linkColor: Color,
    mentionsActive: Boolean = true,
    mentionColor: (String) -> Color? = { null },
    codeBackground: Color = Color.Unspecified,
    codeColor: Color = Color.Unspecified,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    minimumContrast: Double = MESSAGE_TEXT_CONTRAST,
    normalContainerColor: Color = containerColor,
    nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    mentionColorsEnabled: Boolean = true,
    onMentionClick: ((String) -> Unit)? = null,
    adjustPaletteReadability: Boolean = false,
    fitMentionColor: (String) -> Boolean = { true },
    fitLinkColor: Boolean = adjustPaletteReadability,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    receiptNickColor: (String) -> Color = { linkColor },
    includeNonWebLinks: Boolean = false,
    revealSameColorIrcText: Boolean = false,
): AnnotatedString {
    // Most chat rows are plain text. Avoid the URL regex, nick token walk, and builder allocation
    // when neither link annotations, mention styling, nor mIRC formatting can affect the result.
    if (highlightNick == null && !mentionsActive && onMentionClick == null && ':' !in text && '`' !in text &&
        text.none { it.code in 0x01..0x1F }
    ) {
        return AnnotatedString(text)
    }
    return buildAnnotatedString {
        appendRichText(
            text = text,
            plainStyle = SpanStyle(),
            linkStyle = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
            codeStyle =
                SpanStyle(
                    color = codeColor,
                    background = codeBackground,
                    fontFamily = FontFamily.Monospace,
                    fontStyle = FontStyle.Normal,
                ),
            mentionColor = if (mentionsActive || onMentionClick != null) mentionColor else ({ null }),
            containerColor = containerColor,
            contentColor = contentColor,
            minimumContrast = minimumContrast,
            normalContainerColor = normalContainerColor,
            nickMentionStyle = nickMentionStyle,
            mentionColorsEnabled = mentionColorsEnabled,
            onMentionClick = onMentionClick,
            adjustPaletteReadability = adjustPaletteReadability,
            fitMentionColor = fitMentionColor,
            fitLinkColor = fitLinkColor,
            highlightNick = highlightNick,
            highlightCaseMapping = highlightCaseMapping,
            receiptNickColor = receiptNickColor,
            includeNonWebLinks = includeNonWebLinks,
            revealSameColorIrcText = revealSameColorIrcText,
        )
    }
}

/**
 * mIRC formatting codes are resolved first since they can wrap around code spans/URLs/mentions;
 * code segmentation then precedes URL and mention annotation so code contents stay inert.
 */
internal fun AnnotatedString.Builder.appendRichText(
    text: String,
    plainStyle: SpanStyle,
    linkStyle: SpanStyle,
    codeStyle: SpanStyle,
    mentionColor: (String) -> Color? = { null },
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    minimumContrast: Double = MESSAGE_TEXT_CONTRAST,
    normalContainerColor: Color = containerColor,
    nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
    mentionColorsEnabled: Boolean = true,
    onMentionClick: ((String) -> Unit)? = null,
    adjustPaletteReadability: Boolean = false,
    fitMentionColor: (String) -> Boolean = { true },
    fitLinkColor: Boolean = adjustPaletteReadability,
    highlightNick: String? = null,
    highlightCaseMapping: String? = null,
    receiptNickColor: (String) -> Color = { linkStyle.color },
    includeNonWebLinks: Boolean = true,
    revealSameColorIrcText: Boolean = false,
) {
    val formatted = parseIrcFormatting(text)
    val segments = parseInlineCode(formatted.visibleText)
    val renderedOffsets = inlineCodeRenderedOffsets(formatted.visibleText, segments)
    val bodyStart = length
    val receiptRules =
        if (highlightNick != null && (mentionColorsEnabled || nickMentionStyle != NickMentionStyle.NONE || onMentionClick != null)) {
            highlightCaseMapping?.let { IrcIdentityRules(caseMapping = IrcCaseMapping.from(it)) }
        } else {
            null
        }
    val receiptColor: (String) -> Color = { token ->
        if (mentionColorsEnabled || nickMentionStyle == NickMentionStyle.CHIP) receiptNickColor(token) else Color.Unspecified
    }

    fun readingStyle(
        style: SpanStyle,
        backing: Color = containerColor,
        normalBacking: Color = normalContainerColor,
        fit: Boolean = true,
    ): SpanStyle {
        if (containerColor == Color.Unspecified || style.color == Color.Unspecified) return style
        if (!fit && minimumContrast != DIMMED_MESSAGE_TEXT_CONTRAST) return style
        val background = if (style.background == Color.Unspecified) backing else style.background.compositeOver(backing)
        val normalBackground = if (style.background == Color.Unspecified) normalBacking else style.background.compositeOver(normalBacking)
        val ink =
            if (style.color == contentColor) {
                ensureContrast(style.color, listOf(background), minimumContrast)
            } else {
                messageContentColor(style.color, background, minimumContrast == DIMMED_MESSAGE_TEXT_CONTRAST, normalBackground, adjustPaletteReadability = true)
            }
        return style.copy(color = ink)
    }

    fun ircReadingStyle(
        state: IrcFormatState,
        backing: Color = containerColor,
        normalBacking: Color = normalContainerColor,
        ink: Color = contentColor,
    ): SpanStyle {
        val style = state.toSpanStyle(normalBacking, ink, MESSAGE_TEXT_CONTRAST, revealSameColorIrcText)
        // Do not reapply surface contrast to an explicitly concealed IRC span.
        return if (!revealSameColorIrcText && style.hasMatchingIrcColors()) style else readingStyle(style, backing, normalBacking)
    }

    val readingPlain = readingStyle(plainStyle, fit = adjustPaletteReadability)
    val readingLink = readingStyle(linkStyle, fit = fitLinkColor)
    val readingCode = readingStyle(codeStyle, fit = adjustPaletteReadability)
    val mentionStyle: (String, Color) -> SpanStyle = { token, nickColor ->
        if (nickMentionStyle == NickMentionStyle.CHIP) {
            SpanStyle(
                background = nickColor,
                fontSize = NICK_CHIP_SCALE.em,
                color = ensureContrast(if (contentColor == Color.Unspecified) Color.Black else contentColor, listOf(nickColor), minimumContrast),
            )
        } else {
            SpanStyle(
                color =
                    if (!mentionColorsEnabled) {
                        Color.Unspecified
                    } else if (containerColor == Color.Unspecified) {
                        nickColor
                    } else {
                        messageContentColor(nickColor, containerColor, minimumContrast == DIMMED_MESSAGE_TEXT_CONTRAST, normalContainerColor, adjustPaletteReadability = fitMentionColor(token))
                    },
                fontWeight = if (nickMentionStyle == NickMentionStyle.BOLD) FontWeight.Bold else null,
            )
        }
    }
    for (segment in segments) {
        when (segment) {
            is InlineTextSegment.Code -> {
                withStyle(readingCode) { append(segment.text) }
            }

            is InlineTextSegment.Plain -> {
                appendPlainLinksAndMentions(
                    segment.text,
                    readingPlain,
                    readingLink,
                    mentionColor,
                    mentionStyle,
                    onMentionClick,
                    if (receiptRules != null && highlightNick != null) receiptRules.mentionRanges(segment.text, highlightNick) else emptyList(),
                    receiptColor,
                    includeNonWebLinks,
                )
            }
        }
    }
    // Only color-bearing IRC runs need the overlay boundaries: a single IRC run may cross a
    // mention, link, or code span, whose foreground/background differs from its neighbors.
    val overlays =
        if ((containerColor != Color.Unspecified || nickMentionStyle == NickMentionStyle.CHIP) &&
            formatted.runs.any { it.state.foreground != null || it.state.background != null }
        ) {
            val body = toAnnotatedString()
            body.spanStyles +
                body.getStringAnnotations(NICK_CHIP_RANGE, bodyStart, length).map {
                    AnnotatedString.Range(SpanStyle(background = Color(it.item.toULong())), it.start, it.end)
                }
        } else {
            emptyList()
        }
    formatted.runs.forEach { run ->
        val start = bodyStart + renderedOffsets[run.start]
        val end = bodyStart + renderedOffsets[run.end]
        if (start >= end || run.state.isDefault) return@forEach
        if (overlays.isEmpty() || run.state.foreground == null && run.state.background == null) {
            addStyle(ircReadingStyle(run.state), start, end)
        } else {
            val boundaries = mutableSetOf(start, end)
            overlays.forEach { overlay ->
                if (overlay.start < end && overlay.end > start) {
                    boundaries.add(overlay.start.coerceAtLeast(start))
                    boundaries.add(overlay.end.coerceAtMost(end))
                }
            }
            val sorted = boundaries.sorted()
            for (index in 0 until sorted.lastIndex) {
                val from = sorted[index]
                val to = sorted[index + 1]
                var ink = contentColor
                var background = containerColor
                var normalBackground = normalContainerColor
                overlays.forEach { overlay ->
                    if (overlay.start <= from && overlay.end >= to) {
                        if (overlay.item.color != Color.Unspecified) ink = overlay.item.color
                        if (overlay.item.background != Color.Unspecified) {
                            background = if (containerColor == Color.Unspecified) overlay.item.background else overlay.item.background.compositeOver(containerColor)
                            normalBackground = if (normalContainerColor == Color.Unspecified) overlay.item.background else overlay.item.background.compositeOver(normalContainerColor)
                        }
                    }
                }
                addStyle(ircReadingStyle(run.state, background, normalBackground, ink), from, to)
            }
        }
    }
}

private fun inlineCodeRenderedOffsets(
    source: String,
    segments: List<InlineTextSegment>,
): IntArray {
    val offsets = IntArray(source.length + 1)
    var sourceOffset = 0
    var renderedOffset = 0
    segments.forEach { segment ->
        val segmentStart = source.indexOf(segment.text, sourceOffset).coerceAtLeast(sourceOffset)
        while (sourceOffset < segmentStart) offsets[++sourceOffset] = renderedOffset
        segment.text.indices.forEach {
            sourceOffset++
            renderedOffset++
            offsets[sourceOffset] = renderedOffset
        }
    }
    while (sourceOffset < source.length) offsets[++sourceOffset] = renderedOffset
    return offsets
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendPlainLinksAndMentions(
    text: String,
    plainStyle: SpanStyle,
    linkStyle: SpanStyle,
    mentionColor: (String) -> androidx.compose.ui.graphics.Color?,
    mentionStyle: (String, Color) -> SpanStyle,
    onMentionClick: ((String) -> Unit)?,
    receiptRanges: List<IntRange>,
    receiptColor: (String) -> Color,
    includeNonWebLinks: Boolean,
) {
    fun appendPlain(
        start: Int,
        end: Int,
    ) {
        withStyle(plainStyle) {
            appendMentionRuns(text, start, end, mentionColor, mentionStyle, onMentionClick, receiptRanges, receiptColor)
        }
    }
    var cursor = 0
    for (match in uriTokens(text)) {
        val start = match.range.first
        val url = bodyUriUrl(text, match)
        appendPlain(cursor, start)
        when (if (includeNonWebLinks) chatLinkKind(url) else ChatLinkKind.WEB.takeIf { url.isHttpLink() }) {
            ChatLinkKind.WEB -> {
                withLink(LinkAnnotation.Url(url)) { withStyle(linkStyle) { append(url) } }
            }

            ChatLinkKind.EXTERNAL, ChatLinkKind.IRC -> {
                val from = length
                withStyle(linkStyle) { append(url) }
                addStringAnnotation(NON_WEB_LINK_RANGE, url, from, length)
            }

            null -> {
                withStyle(plainStyle) { append(url) }
            }
        }
        cursor = start + url.length
    }
    if (cursor == 0 || cursor < text.length) {
        appendPlain(cursor, text.length)
    }
}

/**
 * A stable `nick -> Color?` resolver for @mention coloring: returns the nick's own color when
 * [knownNicks] (normalized) contains the token, else null. Memoized on ([knownNicks], [nickColors])
 * so the same lambda instance is reused across recompositions, keeping the body [remember] cache
 * warm during scroll. Returns a null-op resolver when there are no known nicks.
 */
@Composable
internal fun rememberMentionColor(
    knownNicks: Set<String>,
    nickColors: NickColorScheme,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
    nickMentionStyle: NickMentionStyle = NickMentionStyle.NONE,
    interactive: Boolean = false,
): (String) -> androidx.compose.ui.graphics.Color? =
    remember(knownNicks, nickColors, identityRules, nickMentionStyle, interactive) {
        if (knownNicks.isEmpty() || !interactive && !nickColors.enabled && nickMentionStyle == NickMentionStyle.NONE) {
            { null }
        } else {
            { token ->
                if (matchesKnownMention(token, knownNicks, identityRules)) {
                    if (nickColors.enabled || nickMentionStyle == NickMentionStyle.CHIP) nickColors.mention(token) else Color.Unspecified
                } else {
                    null
                }
            }
        }
    }

internal fun matchesKnownMention(
    token: String,
    knownNicks: Set<String>,
    identityRules: IrcIdentityRules,
): Boolean = identityRules.normalize(token) in knownNicks

// Chars that can be part of an IRC nick token. Mentions are matched on runs of these, so trailing
// punctuation (`:`, `,`, `!`) and a leading `@` fall outside the token and don't break the match.
private fun isNickChar(c: Char): Boolean =
    c.isLetterOrDigit() || c == '_' || c == '-' || c == '[' || c == ']' ||
        c == '{' || c == '}' || c == '\\' || c == '|' || c == '^' || c == '`'

/**
 * Append [text] to the builder, coloring any word-boundary token that resolves to a known-nick
 * color via [mentionColor] (bare `nick`, `nick:`/`nick,` prefix forms, and `@nick`). A leading `@`
 * is consumed as part of the token so `@bob` highlights `bob`. Non-nick runs are appended verbatim.
 * Pure over the builder; no Android runtime needed.
 */
internal fun androidx.compose.ui.text.AnnotatedString.Builder.appendMentionColored(
    text: String,
    mentionColor: (String) -> androidx.compose.ui.graphics.Color?,
    mentionStyle: (Color) -> SpanStyle = { SpanStyle(color = it) },
    onMentionClick: ((String) -> Unit)? = null,
    mentionTokenStyle: ((String, Color) -> SpanStyle)? = null,
) {
    appendMentionRuns(text, 0, text.length, mentionColor, mentionTokenStyle ?: { _, color -> mentionStyle(color) }, onMentionClick)
}

private fun AnnotatedString.Builder.appendMentionRuns(
    text: String,
    from: Int,
    to: Int,
    mentionColor: (String) -> Color?,
    mentionStyle: (String, Color) -> SpanStyle,
    onMentionClick: ((String) -> Unit)?,
    receiptRanges: List<IntRange> = emptyList(),
    receiptColor: ((String) -> Color)? = null,
) {
    fun appendMention(
        start: Int,
        end: Int,
        nick: String,
        color: Color,
    ) {
        val mentionStart = length
        val style = mentionStyle(nick, color)
        val textStyle = if (style.background == Color.Unspecified) style else style.copy(background = Color.Unspecified)
        withStyle(textStyle) { append(text, start, end) }
        if (style.background != Color.Unspecified) {
            addStringAnnotation(NICK_CHIP_RANGE, style.background.value.toString(), mentionStart, length)
        }
        if (onMentionClick != null) {
            addLink(
                LinkAnnotation.Clickable(
                    tag = "mention:$nick",
                    styles = TextLinkStyles(style = SpanStyle()),
                    linkInteractionListener = { onMentionClick(nick) },
                ),
                mentionStart,
                length,
            )
        }
    }

    var i = from
    var receiptIndex = if (from == 0 || receiptRanges.isEmpty()) 0 else receiptRanges.binarySearchBy(from) { it.first }.let { if (it >= 0) it else -it - 1 }
    while (i < to) {
        while (receiptRanges.getOrNull(receiptIndex)?.first?.let { it < i } == true) receiptIndex++
        val receipt = receiptRanges.getOrNull(receiptIndex)?.takeIf { it.last < to }
        val receiptStart = receipt?.let { if (it.first > i && text[it.first - 1] == '@') it.first - 1 else it.first } ?: to
        if (receipt != null && i == receiptStart) {
            val end = receipt.last + 1
            val nick = text.substring(receipt.first, end)
            val color = mentionColor(nick) ?: receiptColor?.invoke(nick)
            if (color == null) append(text, i, end) else appendMention(i, end, nick, color)
            i = end
            continue
        }
        val start = i
        val atMention = text[i] == '@' && i + 1 < receiptStart && isNickChar(text[i + 1])
        if (isNickChar(text[i]) || atMention) {
            if (atMention) i++
            val nickStart = i
            while (i < receiptStart && isNickChar(text[i])) i++
            val splitStart = !atMention && start > from && isNickChar(text[start - 1])
            val splitEnd = i == receiptStart && i < to && isNickChar(text[i])
            if (!splitStart && !splitEnd) {
                val nick = text.substring(nickStart, i)
                val color = mentionColor(nick)
                if (color != null) {
                    appendMention(start, i, nick, color)
                    continue
                }
            }
        } else {
            while (i < receiptStart && !isNickChar(text[i]) && text[i] != '@') i++
            if (i == start) i++
        }
        append(text, start, i)
    }
}

/**
 * Subtle highlight behind the sender name: a low-alpha
 * theme-primary rounded pill layered under the nick color. Distinct enough to spot, quiet enough
 * not to fight the nick color or the bubble background.
 */
@Composable
internal fun Modifier.senderNickTint(): Modifier =
    this
        .clip(RoundedCornerShape(4.dp))
        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
        .padding(horizontal = 4.dp, vertical = 1.dp)

sealed interface ReplyPreviewState {
    data object Loading : ReplyPreviewState

    data object Unavailable : ReplyPreviewState
}

/** Resolved reply target for the quoted mini-bubble. */
data class ReplyPreviewData(
    val sender: String,
    val text: String,
    val ircFormattedText: String? = null,
) : ReplyPreviewState

@Composable
internal fun ReplyMiniBubble(
    reply: ReplyPreviewState,
    nickColors: NickColorScheme,
    onClick: (() -> Unit)? = null,
    parentColor: Color = MaterialTheme.colorScheme.background,
    dimmed: Boolean = false,
) {
    val openLabel = stringResource(R.string.chat_reply_open)
    val previewColor =
        messageContainerColor(
            MaterialTheme.colorScheme.primaryContainer,
            parentColor,
            dimmed,
        )
    val bodyInk = readingInk(MaterialTheme.colorScheme)
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val bodyColor = remember(bodyInk, previewColor, dimmed, adjustPaletteReadability) { messageContentColor(bodyInk, previewColor, dimmed, adjustPaletteReadability = adjustPaletteReadability) }
    val sender = if (reply is ReplyPreviewData) reply.sender else stringResource(R.string.chat_action_reply)
    val nameInk = nickColors.nick(sender, MaterialTheme.colorScheme.onPrimaryContainer)
    val accent = remember(nameInk, previewColor, dimmed, nickColors, sender) { messageContentColor(nameInk, previewColor, dimmed, adjustPaletteReadability = !nickColors.preservesAuthoredIdentity(sender)) }
    val previewText =
        when (reply) {
            ReplyPreviewState.Loading -> {
                null
            }

            ReplyPreviewState.Unavailable -> {
                AnnotatedString(stringResource(R.string.chat_reply_target_unavailable))
            }

            is ReplyPreviewData -> {
                val formattedText = reply.ircFormattedText ?: reply.text
                val revealSameColorIrcText = LocalRevealSameColorIrcText.current
                remember(formattedText, previewColor, bodyColor, dimmed, revealSameColorIrcText) {
                    mircFormattedText(formattedText, previewColor, bodyColor, if (dimmed) DIMMED_MESSAGE_TEXT_CONTRAST else MESSAGE_TEXT_CONTRAST, revealSameColorIrcText)
                }
            }
        }
    Row(
        modifier =
            Modifier
                .testTag("chat_reply_preview")
                .animateContentSize(
                    animationSpec = MotdMotion.contentSize,
                    alignment = Alignment.TopStart,
                ).padding(vertical = 2.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(previewColor)
                .drawWithContent {
                    val railWidth = 3.dp.toPx()
                    val railX = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) 0f else size.width - railWidth
                    drawRect(accent, topLeft = Offset(railX, 0f), size = Size(railWidth, size.height))
                    drawContent()
                }.let { modifier ->
                    when {
                        reply == ReplyPreviewState.Loading -> modifier.progressSemantics()
                        reply is ReplyPreviewData && onClick != null -> modifier.clickable(onClickLabel = openLabel, onClick = onClick)
                        else -> modifier
                    }
                }.padding(start = 3.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(
                text = sender,
                color = accent,
                style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Content),
                fontWeight = FontWeight.SemiBold,
            )
            if (previewText == null) {
                Text(
                    text = "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier =
                        Modifier.width(144.dp).drawBehind {
                            val radius = size.height / 4
                            drawRoundRect(
                                color = bodyColor.copy(alpha = 0.18f),
                                topLeft = Offset(0f, radius),
                                size = Size(size.width, 2 * radius),
                                cornerRadius = CornerRadius(radius),
                            )
                        },
                )
            } else {
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                    color = bodyColor,
                    maxLines = 2,
                )
            }
        }
    }
}

/**
 * Format [ms] as a short clock time honoring the device 12/24-hour preference. The
 * [JavaDateFormat] is hoisted per Compose context via [LocalContext] and rebuilt only when the
 * device setting/locale changes, avoiding a per-row/per-recomposition allocation.
 */
@Composable
internal fun formatTime(ms: Long): String = rememberMessageTimeFormatter()(ms)

/**
 * One formatter per message-list composition. Android's 12/24-hour lookup can cross framework
 * settings, and DateFormat is stateful; sharing it on the UI thread avoids repeating both costs for
 * every row first composed in a fling.
 */
@Composable
internal fun rememberMessageTimeFormatter(): (Long) -> String {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val timestampConfig = LocalTimestampConfig.current
    val timeFormat = timestampConfig.format
    val customPattern = timestampConfig.customPattern
    val is24 = remember(context, locale) { DateFormat.is24HourFormat(context) }
    val formatter =
        remember(is24, locale, timeFormat, customPattern) {
            when (timeFormat) {
                // getTimeFormat honors the 12/24h system setting; not thread-safe but only used on the
                // UI thread.
                TimeFormat.AUTO -> {
                    DateFormat.getTimeFormat(context)
                        ?: JavaDateFormat.getTimeInstance(JavaDateFormat.SHORT)
                }

                TimeFormat.H24 -> {
                    java.text.SimpleDateFormat("HH:mm", locale)
                }

                TimeFormat.H12 -> {
                    java.text.SimpleDateFormat(
                        DateFormat.getBestDateTimePattern(locale, "hm"),
                        locale,
                    )
                }

                // A malformed user-typed pattern falls back to AUTO rather than crashing the row.
                TimeFormat.CUSTOM -> {
                    runCatching { java.text.SimpleDateFormat(customPattern, locale) }
                        .getOrElse { DateFormat.getTimeFormat(context) ?: JavaDateFormat.getTimeInstance(JavaDateFormat.SHORT) }
                }
            }
        }
    return remember(formatter) {
        { ms: Long -> formatter.format(java.util.Date(ms)) }
    }
}

/**
 * Resolves the user's [TimeFormat] preference to a concrete 12h/24h boolean, given the device's
 * own 12h/24h setting for the AUTO case. Pure and Context-free so it's directly unit-testable.
 */
internal fun resolveIs24Hour(
    format: TimeFormat,
    deviceIs24: Boolean,
): Boolean =
    when (format) {
        TimeFormat.AUTO -> deviceIs24

        TimeFormat.H12 -> false

        TimeFormat.H24 -> true

        // CUSTOM's pattern decides its own hour cycle; this hint isn't consulted for it.
        TimeFormat.CUSTOM -> deviceIs24
    }

@Preview
@Composable
private fun MessageBubbleOthersPreview() {
    MotdTheme {
        Column {
            MessageBubble(
                sender = "alice",
                text = "me: welcome to the channel!",
                timeMs = System.currentTimeMillis(),
                isSelf = false,
                kind = MessageKind.PRIVMSG,
                showSender = true,
                hasMention = true,
                reactions = listOf(ReactionChip("👍", 2, mine = false)),
            )
            MessageBubble(
                sender = "alice",
                text = "grouped follow-up",
                timeMs = System.currentTimeMillis(),
                isSelf = false,
                kind = MessageKind.PRIVMSG,
                showSender = false,
            )
        }
    }
}

@Preview
@Composable
private fun MessageBubbleSelfPreview() {
    MotdTheme {
        MessageBubble(
            sender = "me",
            text = "sending a reply",
            timeMs = System.currentTimeMillis(),
            isSelf = true,
            kind = MessageKind.PRIVMSG,
            showSender = false,
            reply = ReplyPreviewData("alice", "welcome to the channel!"),
        )
    }
}

@PreviewLightDark
@Composable
private fun MessageBubbleActionComfortablePreview() {
    MotdTheme(layoutDensity = io.github.trevarj.motd.data.prefs.LayoutDensity.COMFORTABLE) {
        MessageBubble(
            sender = "bob",
            text = "waves to @alice across the room",
            timeMs = System.currentTimeMillis(),
            isSelf = false,
            kind = MessageKind.ACTION,
            showSender = true,
            knownNicks = setOf("alice"),
            reactions = listOf(ReactionChip("👋", 2, mine = false)),
        )
    }
}

@PreviewLightDark
@Composable
private fun MessageBubbleActionCompactPreview() {
    MotdTheme(layoutDensity = io.github.trevarj.motd.data.prefs.LayoutDensity.COMPACT) {
        MessageBubble(
            sender = "bob",
            text = "waves hello",
            timeMs = System.currentTimeMillis(),
            isSelf = false,
            kind = MessageKind.ACTION,
            showSender = true,
        )
    }
}

@PreviewLightDark
@Composable
private fun MessageBubbleActionTwoLinePreview() {
    MotdTheme(layoutDensity = io.github.trevarj.motd.data.prefs.LayoutDensity.TWO_LINE) {
        MessageBubble(
            sender = "bob",
            text = "waves hello",
            timeMs = System.currentTimeMillis(),
            isSelf = false,
            kind = MessageKind.ACTION,
            showSender = true,
        )
    }
}

@Preview
@Composable
private fun MessageBubbleFailedPreview() {
    MotdTheme {
        MessageBubble(
            sender = "me",
            text = "this one failed",
            timeMs = System.currentTimeMillis(),
            isSelf = true,
            kind = MessageKind.PRIVMSG,
            showSender = false,
            failed = true,
        )
    }
}

@Preview
@Composable
private fun MessageBubbleTwoLinePreview() {
    // TWO_LINE theme so MessageBubble routes into TwoLineMessageRow.
    MotdTheme(layoutDensity = io.github.trevarj.motd.data.prefs.LayoutDensity.TWO_LINE) {
        Box(Modifier.width(280.dp)) {
            Column {
                MessageBubble(
                    sender = "alice",
                    text = "A narrow first message that wraps onto multiple lines without leaving the nick column.",
                    timeMs = 0L,
                    isSelf = false,
                    kind = MessageKind.PRIVMSG,
                    showSender = true,
                    joinTwoLineBelow = true,
                    hasMention = true,
                    reply = ReplyPreviewData("bob", "Earlier message"),
                    mediaUrls = listOf("https://example.com/image.png"),
                    linkPreview =
                        LinkPreview(
                            url = "https://example.com",
                            title = "Example preview",
                            description = "Card alignment",
                            imageUrl = null,
                            siteName = "Example",
                        ),
                    reactions = listOf(ReactionChip("👍", 2, mine = false)),
                )
                MessageBubble(
                    sender = "alice",
                    text = "Grouped continuation uses the exact same body column.",
                    timeMs = 0L,
                    isSelf = false,
                    kind = MessageKind.PRIVMSG,
                    showSender = false,
                )
            }
        }
    }
}

@Preview
@Composable
private fun MessageBubbleNoticePreview() {
    MotdTheme {
        MessageBubble(
            sender = "ChanServ",
            text = "This channel is registered.",
            timeMs = System.currentTimeMillis(),
            isSelf = false,
            kind = MessageKind.NOTICE,
            showSender = true,
        )
    }
}
