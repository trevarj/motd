package io.github.trevarj.motd.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.MentionBadgeStyle
import io.github.trevarj.motd.data.prefs.UnreadBadgeStyle
import io.github.trevarj.motd.ui.theme.LocalBadgePresentation
import io.github.trevarj.motd.ui.theme.LocalMentionBadgeColor
import io.github.trevarj.motd.ui.theme.LocalMutedUnreadBadgeColor
import io.github.trevarj.motd.ui.theme.LocalPaletteBadgeColors
import io.github.trevarj.motd.ui.theme.LocalUnreadBadgeColor
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

private fun countLabel(
    count: Int,
    lowerBound: Boolean,
): String =
    when {
        count > 99 -> "99+"
        lowerBound -> "$count+"
        else -> count.toString()
    }

@Composable
private fun unreadColorOverride(muted: Boolean): Color? =
    if (muted) {
        LocalMutedUnreadBadgeColor.current?.let(::Color) ?: LocalPaletteBadgeColors.current.mutedUnread
    } else {
        LocalUnreadBadgeColor.current?.let(::Color) ?: LocalPaletteBadgeColors.current.unread
    }

/** A dot with a known count still announces that count, including any lower bound. */
@Composable
fun UnreadBadge(
    count: Int,
    style: UnreadBadgeStyle,
    modifier: Modifier = Modifier,
    lowerBound: Boolean = false,
    muted: Boolean = false,
    backing: Color = MaterialTheme.colorScheme.surface,
) {
    if (style == UnreadBadgeStyle.OFF) return
    val scheme = MaterialTheme.colorScheme
    val custom = unreadColorOverride(muted)
    val fill = custom ?: if (muted) scheme.surfaceContainerHighest else scheme.primary
    val cd =
        pluralStringResource(
            if (lowerBound) R.plurals.badge_unread_at_least else R.plurals.badge_unread,
            count,
            count,
        )
    if (style == UnreadBadgeStyle.DOT) {
        // Unlike a count pill, a dot has no contrasting text to keep it visible on a matching fill.
        val ring =
            remember(scheme, fill, backing) {
                if (contrastRatio(fill, backing) < 3.0) {
                    scheme.readableForeground(scheme.onSurface, backing, minimumContrast = 3.0)
                } else {
                    Color.Unspecified
                }
            }
        ActivityDot(modifier, fill, cd, ring)
    } else {
        val ink = if (muted) scheme.onSurfaceVariant else scheme.onPrimary
        CountBadge(
            text = countLabel(count, lowerBound),
            background = fill,
            foreground = if (custom == null) ink else remember(scheme, ink, fill) { scheme.readableForeground(ink, fill) },
            modifier = modifier,
            contentDescription = cd,
        )
    }
}

/**
 * Count-less unread cue: the server has advertised newer activity for this chat than the device
 * holds. This recovery marker stays visible independently of the style for known counts.
 */
@Composable
fun AdvertisedActivityDot(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    ActivityDot(modifier, color, stringResource(R.string.badge_unread_pending))
}

@Composable
private fun ActivityDot(
    modifier: Modifier,
    color: Color,
    cd: String,
    ring: Color = Color.Unspecified,
) {
    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                .clearAndSetSemantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(10.dp)
                    .background(color, CircleShape)
                    .then(if (ring == Color.Unspecified) Modifier else Modifier.border(1.dp, ring, CircleShape)),
        )
    }
}

/**
 * The fetched window has not reached the reader's anchor yet. This deliberately differs from
 * [AdvertisedActivityDot]: an incomplete window may contain only presence events, so it cannot
 * claim that a chat message is waiting.
 */
@Composable
fun HistoryIncompleteBadge(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val cd = stringResource(R.string.chat_history_partial_chip)
    Icon(
        imageVector = Icons.Outlined.History,
        contentDescription = cd,
        tint = color,
        modifier =
            modifier
                .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                .padding(2.dp),
    )
}

@Composable
internal fun mentionBadgeDescription(
    count: Int,
    lowerBound: Boolean,
): String =
    pluralStringResource(
        if (lowerBound) R.plurals.badge_mention_at_least else R.plurals.badge_mention,
        count,
        count,
    )

@Composable
fun MentionBadge(
    count: Int,
    modifier: Modifier = Modifier,
    lowerBound: Boolean = false,
    style: MentionBadgeStyle = LocalBadgePresentation.current.mentions,
) {
    if (style == MentionBadgeStyle.OFF) return
    val scheme = MaterialTheme.colorScheme
    val custom = LocalMentionBadgeColor.current?.let(::Color) ?: LocalPaletteBadgeColors.current.mention
    val fill = custom ?: scheme.secondary
    CountBadge(
        text = if (style == MentionBadgeStyle.SYMBOL) "@" else "@${countLabel(count, lowerBound)}",
        background = fill,
        foreground = if (custom == null) scheme.onSecondary else remember(scheme, fill) { scheme.readableForeground(scheme.onSecondary, fill) },
        modifier = modifier,
        contentDescription = mentionBadgeDescription(count, lowerBound),
    )
}

/** Quiet metadata naming the network; shown when more than one network is present. */
@Composable
fun NetworkChip(
    name: String,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    emphasized: Boolean = false,
) {
    val container =
        when {
            !dimmed -> MaterialTheme.colorScheme.surfaceContainerHigh
            emphasized -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
    val label =
        when {
            !dimmed -> MaterialTheme.colorScheme.onSurface
            emphasized -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Box(
        modifier =
            modifier
                .widthIn(max = 92.dp)
                .background(
                    container,
                    MotdShapes.tag,
                ).padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = name,
            color = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Sender label chip for channel previews: nick-tinted rounded chip (mirrors
 * [NetworkChip] metrics), no colon so a nick mention in the text no longer reads
 * as a double `nick: nick:`. Dimmed to match the message-preview prominence:
 * the nick hue stays opaque while weight tracks the row's unread state, so
 * the label reads as part of the preview line rather than a louder element.
 */
@Composable
internal fun SenderLabel(
    sender: String,
    color: Color,
    unread: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .widthIn(max = 92.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, MotdShapes.tag)
                .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = sender,
            color = color,
            fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CountBadge(
    text: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                .background(background, CircleShape)
                .padding(horizontal = 6.dp, vertical = 1.dp)
                // Expose the real count as one CD node ("N unread"/"N mentions") for the e2e harness,
                // replacing the visually-capped inner Text ("99+", "@99+") in the a11y tree.
                .then(
                    if (contentDescription != null) {
                        Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
                    } else {
                        Modifier
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                (fadeIn(MotdMotion.microFadeIn) togetherWith fadeOut(MotdMotion.microFadeOut))
                    .using(
                        SizeTransform(
                            sizeAnimationSpec = { _, _ -> MotdMotion.contentSize },
                        ),
                    )
            },
            label = "badge_count",
        ) { currentText ->
            Text(
                text = currentText,
                color = foreground,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Preview
@Composable
private fun BadgesPreview() {
    MotdTheme {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement =
                androidx.compose.foundation.layout.Arrangement
                    .spacedBy(8.dp),
        ) {
            UnreadBadge(count = 4, style = UnreadBadgeStyle.COUNT)
            UnreadBadge(count = 128, style = UnreadBadgeStyle.DOT)
            MentionBadge(count = 1)
            MentionBadge(count = 3)
            NetworkChip(name = "Libera")
        }
    }
}
