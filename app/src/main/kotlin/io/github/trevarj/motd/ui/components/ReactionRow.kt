package io.github.trevarj.motd.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** One aggregated reaction, including the first-seen display spelling of each reactor nick. */
data class ReactionChip(
    val emoji: String,
    val count: Int,
    val mine: Boolean,
    val reactorDisplayNames: List<String> = emptyList(),
)

private const val INLINE_REACTION_LIMIT = 3
private const val REACTION_BURST_DURATION_MS = 400

private fun reactionScale(elapsed: Float): Float = 1f + 0.18f * minOf(elapsed / 110f, (280f - elapsed) / 170f).coerceAtLeast(0f)

/**
 * Whether a chip owes a burst.
 *
 * Three gates, all required. Only an own message celebrates -- someone reacting to a stranger's
 * line in a busy channel must not fire animations down the timeline. Only a genuine increase
 * counts, so an unreact never pops. And a null [previousCount] *is* the scrollback rule that
 * `MotdLottieMotion.playOnceOnTransition` spells out for the other call sites: a chip first
 * composed at a count of 12 has not been reacted to, it has been scrolled to. Running the helper
 * here as well would be a tautology, since the target of the transition is the incoming count.
 */
internal fun reactionBurstPlays(
    isSelf: Boolean,
    previousCount: Int?,
    count: Int,
    motionEnabled: Boolean,
): Boolean = isSelf && motionEnabled && previousCount != null && previousCount < count

/**
 * Chip row under a bubble. Tapping an unowned chip adds the reaction; tapping an owned chip asks
 * the caller to remove it with `draft/unreact`.
 *
 * [isSelf] is the message's ownership, not the reaction's: it decides whether an incoming reaction
 * is worth a burst.
 * [onOpenReactions] caps inline display and opens the full list. [reactions] contains one chip per
 * emoji, in display order.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionRow(
    reactions: List<ReactionChip>,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
    isSelf: Boolean = false,
    chipElevation: Dp = 0.dp,
    onOpenReactions: (() -> Unit)? = null,
) {
    if (reactions.isEmpty()) return
    val inlineCount = if (onOpenReactions == null) reactions.size else minOf(reactions.size, INLINE_REACTION_LIMIT)
    val overflowCount = reactions.size - inlineCount
    // animateContentSize clips to its measured bounds, so keep the chip shadow inside them.
    val shadowPadding = chipElevation * 3
    FlowRow(
        // Ease chip add/remove and wrap-line growth; rows scrolled in render at final size (no
        // first-layout animation). Tight top gap so chips sit snugly under the message body.
        modifier =
            modifier
                .animateContentSize(animationSpec = MotdMotion.contentSize)
                .testTag("chat_reaction_row")
                .padding(
                    start = shadowPadding,
                    top = 2.dp + shadowPadding,
                    end = shadowPadding,
                    bottom = shadowPadding,
                ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(inlineCount) { index ->
            val chip = reactions[index]
            key(chip.emoji) {
                ReactionChipView(chip = chip, isSelf = isSelf, elevation = chipElevation, onClick = { onReact(chip.emoji) })
            }
        }
        if (overflowCount > 0 && onOpenReactions != null) {
            ReactionOverflowChip(overflowCount, chipElevation, onOpenReactions)
        }
    }
}

@Composable
private fun ReactionOverflowChip(
    count: Int,
    elevation: Dp,
    onClick: () -> Unit,
) {
    val description = pluralStringResource(R.plurals.chat_reaction_overflow_description, count, count)
    Box(
        modifier =
            Modifier
                .testTag("chat_reaction_overflow")
                .reactionChipSurface(elevation, MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(role = Role.Button, onClick = onClick)
                .clearAndSetSemantics { contentDescription = description }
                .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "+$count",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun Modifier.reactionChipSurface(
    elevation: Dp,
    background: Color,
): Modifier =
    wrapContentWidth()
        .heightIn(min = 24.dp)
        .then(if (elevation > 0.dp) Modifier.shadow(elevation, RoundedCornerShape(50)) else Modifier)
        .clip(RoundedCornerShape(50))
        .background(background)

@Composable
private fun ReactionChipView(
    chip: ReactionChip,
    isSelf: Boolean,
    elevation: Dp,
    onClick: () -> Unit,
) {
    val bg =
        if (chip.mine) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val fg =
        if (chip.mine) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    val motionEnabled = LocalLottieMotionEnabled.current
    var previousCount by remember { mutableStateOf<Int?>(null) }
    var burst by remember { mutableStateOf<Animatable<Float, AnimationVector1D>?>(null) }
    LaunchedEffect(chip.count, isSelf, motionEnabled) {
        val play = reactionBurstPlays(isSelf, previousCount, chip.count, motionEnabled)
        previousCount = chip.count
        if (play) {
            val clock = Animatable(0f)
            burst = clock
            clock.animateTo(REACTION_BURST_DURATION_MS.toFloat(), tween(REACTION_BURST_DURATION_MS, easing = LinearEasing))
        }
        burst = null
    }
    val motion = if (motionEnabled && isSelf) burst else null
    val glyph = if (motion != null) remember { mutableIntStateOf(0) } else null

    // The burst is drawn in an overlay that reports no size of its own, so the row's
    // animateContentSize never sees a change and cannot re-run on a pop.
    Box(contentAlignment = Alignment.Center) {
        androidx.compose.foundation.layout.Row(
            // Compact chip: a fixed short height keeps reactions snug under the message instead of
            // the 48dp minimumInteractiveComponentSize that ballooned the row; the tap target stays
            // usable via the chip's own horizontal/vertical padding.
            modifier =
                Modifier
                    .testTag("chat_reaction_chip_${chip.emoji}")
                    // Paint-only scale: layout keeps the settled size throughout the overshoot.
                    .graphicsLayer {
                        scaleX = reactionScale(motion?.value ?: 0f)
                        scaleY = scaleX
                    }.reactionChipSurface(elevation, bg)
                    .then(
                        if (chip.mine) {
                            Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                        } else {
                            Modifier
                        },
                    ).clickable { onClick() }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = chip.emoji,
                color = Color.Unspecified,
                style = MaterialTheme.typography.bodySmall,
                modifier = if (glyph == null) Modifier else Modifier.onSizeChanged { glyph.intValue = it.width },
            )
            AnimatedContent(
                targetState = chip.count,
                transitionSpec = {
                    fadeIn(MotdMotion.microFadeIn) togetherWith fadeOut(MotdMotion.microFadeOut)
                },
                label = "reaction_count",
            ) { count ->
                Text(
                    text = count.toString(),
                    color = fg,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (motion != null && glyph != null) {
            MotionFrame(
                R.drawable.ceramic_reaction,
                columns = 6,
                background = bg,
                accent = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .matchParentSize()
                        .wrapContentSize(Alignment.CenterStart, unbounded = true)
                        .offset { IntOffset(glyph.intValue / 2, 0) }
                        .size(28.dp),
                mirrorInRtl = true,
            ) { (motion.value * 0.06f).toInt().coerceAtMost(23) }
        }
    }
}

@Preview
@Composable
private fun ReactionRowPreview() {
    MotdTheme {
        ReactionRow(
            reactions =
                listOf(
                    ReactionChip("👍", 3, mine = true),
                    ReactionChip("❤️", 1, mine = false),
                    ReactionChip("😂", 5, mine = false),
                ),
            onReact = {},
        )
    }
}
