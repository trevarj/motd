package io.github.trevarj.motd.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.prefs.BubbleCornerStyle
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.MessageSpacing

/**
 * Density-scaled spacing tokens provided through [LocalSpacing]. Components read
 * `LocalSpacing.current` inside the composable, so density needs no signature changes anywhere.
 * COMFORTABLE is the baseline expressive layout; the other modes preserve their distinct render
 * paradigms while sharing the same shape and touch-target system.
 *
 * The density setting selects the *render style*, not the font size: COMPACT renders each message as
 * a classic single-line IRC row (`nick: text`), COMFORTABLE renders Telegram-style bubbles, and
 * TWO_LINE renders a compact two-line row (avatar+nick+time header over the body). Message body text
 * size is constant across all modes (always `bodyLarge`); only spacing/paddings and the render
 * paradigm change. [compact] routes [io.github.trevarj.motd.ui.components.MessageBubble] into the
 * inline IRC row; [twoLine] routes it into the two-line row; otherwise the bubble renders.
 * [compactRowVPad] is the inline row's vertical padding.
 */
@Immutable
data class MotdSpacing(
    val compact: Boolean, // true -> classic single-line IRC row; false -> chat bubbles / two-line
    val twoLine: Boolean, // true -> compact two-line row (avatar+nick+time header over the body)
    val messageOuterHPad: Dp, // canonical horizontal gutter around chat message rows
    val compactRowVPad: Dp, // COMPACT inline row vertical padding (tight IRC rows)
    val bubbleRowVPad: Dp, // MessageBubble outer Row vertical padding
    val bubbleInnerVPad: Dp, // bubble Column inner vertical padding
    val bubbleInnerHPad: Dp, // bubble Column inner horizontal padding
    val bubbleBurstGap: Dp, // gap before a row continuing a same-sender group
    val bubbleBreakGap: Dp, // gap before a row opening a new group
    val bubbleCorner: Dp, // base bubble corner radius
    val bubbleGroupedCorner: Dp, // tightened inner corner for a grouped (non-showSender) bubble edge
    val bubbleAvatar: Dp, // in-bubble sender avatar size
    val bubbleAvatarColumn: Dp, // reserved avatar column width (= bubbleAvatar + 8.dp)
    val actionVPad: Dp, // ACTION line vertical padding
    val systemPillVPad: Dp, // SystemEventPill row vertical padding
    val chatListVPad: Dp, // ChatListRowItem vertical padding
    val chatListAvatar: Dp, // chat-list avatar size
    val memberAvatar: Dp, // channel-info member-row avatar size
)

/**
 * Inter-message vertical-spacing multiplier (plan stage 4). Applied only to genuine inter-message
 * gaps/paddings ([MotdSpacing.bubbleBurstGap], [MotdSpacing.bubbleBreakGap],
 * [MotdSpacing.bubbleRowVPad], [MotdSpacing.compactRowVPad], [MotdSpacing.actionVPad],
 * [MotdSpacing.systemPillVPad]) — never inner-bubble padding or horizontal tokens.
 */
private fun MessageSpacing.multiplier(): Float =
    when (this) {
        MessageSpacing.COMPACT -> 0.5f
        MessageSpacing.DEFAULT -> 1f
        MessageSpacing.RELAXED -> 1.75f
    }

/**
 * (bubbleCorner, bubbleGroupedCorner) for the COMFORTABLE bubble renderer, which is the only mode
 * [BubbleCornerStyle] affects; COMPACT/TWO_LINE keep their own corner regardless of this setting.
 */
private fun BubbleCornerStyle.comfortableCorners(): Pair<Dp, Dp> =
    when (this) {
        BubbleCornerStyle.ROUNDED -> 20.dp to 6.dp
        BubbleCornerStyle.SUBTLE -> 12.dp to 4.dp
        BubbleCornerStyle.SQUARE -> 2.dp to 2.dp
    }

/** Pure token mapping; unit-tested. */
fun spacingFor(
    density: LayoutDensity,
    messageSpacing: MessageSpacing = MessageSpacing.DEFAULT,
    cornerStyle: BubbleCornerStyle = BubbleCornerStyle.ROUNDED,
): MotdSpacing {
    val scale = messageSpacing.multiplier()
    return when (density) {
        LayoutDensity.COMPACT -> {
            MotdSpacing(
                compact = true,
                twoLine = false,
                messageOuterHPad = 12.dp,
                compactRowVPad = 1.dp * scale,
                bubbleRowVPad = 0.dp * scale,
                bubbleInnerVPad = 4.dp,
                bubbleInnerHPad = 8.dp,
                bubbleBurstGap = 0.dp,
                bubbleBreakGap = 2.dp * scale,
                bubbleCorner = 12.dp,
                bubbleGroupedCorner = 6.dp,
                bubbleAvatar = 26.dp,
                bubbleAvatarColumn = 34.dp,
                actionVPad = 2.dp * scale,
                systemPillVPad = 2.dp * scale,
                chatListVPad = 6.dp,
                chatListAvatar = 40.dp,
                memberAvatar = 32.dp,
            )
        }

        LayoutDensity.COMFORTABLE -> {
            val (corner, groupedCorner) = cornerStyle.comfortableCorners()
            MotdSpacing(
                compact = false,
                twoLine = false,
                messageOuterHPad = 12.dp,
                compactRowVPad = 1.dp * scale,
                bubbleRowVPad = 1.dp * scale,
                bubbleInnerVPad = 6.dp,
                bubbleInnerHPad = 10.dp,
                bubbleBurstGap = 2.dp * scale,
                bubbleBreakGap = 8.dp * scale,
                bubbleCorner = corner,
                bubbleGroupedCorner = groupedCorner,
                bubbleAvatar = 32.dp,
                bubbleAvatarColumn = 40.dp,
                actionVPad = 3.dp * scale,
                systemPillVPad = 4.dp * scale,
                chatListVPad = 10.dp,
                chatListAvatar = 48.dp,
                memberAvatar = 36.dp,
            )
        }

        // TWO_LINE = a compact two-line row: small avatar + nick + time header over the body. Not a
        // bubble and not the single-line IRC row; [twoLine] routes MessageBubble to that renderer.
        LayoutDensity.TWO_LINE -> {
            MotdSpacing(
                compact = false,
                twoLine = true,
                messageOuterHPad = 12.dp,
                compactRowVPad = 2.dp * scale,
                // Tight outer padding for the two-line row; the inner header/body spacing lives in the renderer.
                bubbleRowVPad = 2.dp * scale,
                bubbleInnerVPad = 4.dp,
                bubbleInnerHPad = 12.dp,
                bubbleBurstGap = 0.dp,
                bubbleBreakGap = 4.dp * scale,
                bubbleCorner = 20.dp,
                bubbleGroupedCorner = 6.dp,
                // Small header avatar (line 1) — smaller than the bubble avatar to keep the row compact.
                bubbleAvatar = 20.dp,
                bubbleAvatarColumn = 28.dp,
                actionVPad = 3.dp * scale,
                systemPillVPad = 4.dp * scale,
                chatListVPad = 10.dp,
                chatListAvatar = 48.dp,
                memberAvatar = 36.dp,
            )
        }
    }
}

/** COMFORTABLE default so previews and un-provided contexts render as today. */
val LocalSpacing: ProvidableCompositionLocal<MotdSpacing> =
    staticCompositionLocalOf { spacingFor(LayoutDensity.COMFORTABLE) }
