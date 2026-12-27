package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.chat.LocalSendTravel
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.readableForeground
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal const val SWIPE_REPLY_RESISTANCE = 0.65f
internal const val SWIPE_REPLY_THRESHOLD_DP = 56f
internal const val SWIPE_REPLY_MAX_OFFSET_DP = 80f

/** Pure geometry used by the pointer handler and focused gesture tests. */
internal fun swipeReplyVisualOffset(
    rawDeltaPx: Float,
    direction: Float,
    maxOffsetPx: Float,
): Float =
    (rawDeltaPx * direction)
        .coerceAtLeast(0f)
        .times(SWIPE_REPLY_RESISTANCE)
        .coerceAtMost(maxOffsetPx)

internal fun swipeReplyArmed(
    visualOffsetPx: Float,
    thresholdPx: Float,
): Boolean = visualOffsetPx >= thresholdPx

internal fun shouldCommitSwipeReply(
    completed: Boolean,
    visualOffsetPx: Float,
    thresholdPx: Float,
): Boolean = completed && swipeReplyArmed(visualOffsetPx, thresholdPx)

internal fun shouldHapticSwipeReply(
    alreadySent: Boolean,
    visualOffsetPx: Float,
    thresholdPx: Float,
): Boolean = !alreadySent && swipeReplyArmed(visualOffsetPx, thresholdPx)

internal fun isReplySystemEdge(
    downX: Float,
    widthPx: Float,
    layoutDirection: LayoutDirection,
    leftInsetPx: Float,
    rightInsetPx: Float,
): Boolean =
    when (layoutDirection) {
        LayoutDirection.Ltr -> downX < leftInsetPx
        LayoutDirection.Rtl -> downX > widthPx - rightInsetPx
    }

private class ReplyDrag {
    var offsetPx by mutableFloatStateOf(0f)
    var indicatorPx by mutableFloatStateOf(0f)
}

/**
 * Shared row wrapper for a Telegram-style reply drag. It observes without consuming until a
 * reply-direction horizontal drag wins touch slop, so vertical LazyColumn scrolling, links,
 * selection, and long-press remain owned by their existing handlers.
 */
@Composable
internal fun SwipeToReplyContainer(
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable (Modifier) -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val currentOnReply by rememberUpdatedState(onReply)
    val sendTravel = LocalSendTravel.current
    var activeDrag by remember { mutableStateOf<ReplyDrag?>(null) }
    val sourceCoordinates = remember { Ref<LayoutCoordinates>() }
    val view = LocalView.current
    val thresholdPx = with(density) { SWIPE_REPLY_THRESHOLD_DP.dp.toPx() }
    val maxOffsetPx = with(density) { SWIPE_REPLY_MAX_OFFSET_DP.dp.toPx() }
    val systemGestures = WindowInsets.systemGestures
    val leftGestureInset = systemGestures.getLeft(density, layoutDirection).toFloat()
    val rightGestureInset = systemGestures.getRight(density, layoutDirection).toFloat()
    val replyLabel = stringResource(R.string.chat_action_reply)

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 24.dp)
                .onGloballyPositioned { sourceCoordinates.value = it }
                .pointerInput(
                    enabled,
                    sendTravel,
                    layoutDirection,
                    leftGestureInset,
                    rightGestureInset,
                    thresholdPx,
                    maxOffsetPx,
                ) {
                    if (!enabled) return@pointerInput
                    coroutineScope {
                        val animationScope = this
                        var snapBackJob: Job? = null
                        try {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val coordinates = sourceCoordinates.value ?: return@awaitEachGesture
                                if (!coordinates.isAttached) return@awaitEachGesture
                                // Insets describe physical window edges, not an embedded bubble's edges.
                                val windowDownX = coordinates.localToWindow(down.position).x
                                if (isReplySystemEdge(
                                        windowDownX,
                                        view.rootView.width.toFloat(),
                                        layoutDirection,
                                        leftGestureInset,
                                        rightGestureInset,
                                    )
                                ) {
                                    return@awaitEachGesture
                                }

                                var firstDelta = 0f
                                val drag =
                                    awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                        if (overSlop * direction > 0f) {
                                            change.consume()
                                            firstDelta = overSlop
                                        }
                                    } ?: return@awaitEachGesture
                                snapBackJob?.cancel()
                                val motion = activeDrag ?: ReplyDrag().also { activeDrag = it }
                                val velocity = VelocityTracker()
                                velocity.addPosition(down.uptimeMillis, Offset(motion.offsetPx, 0f))
                                var rawDelta = motion.offsetPx * direction / SWIPE_REPLY_RESISTANCE
                                var hapticSent = false

                                fun move(
                                    delta: Float,
                                    time: Long,
                                ) {
                                    rawDelta += delta
                                    val visual = swipeReplyVisualOffset(rawDelta, direction, maxOffsetPx)
                                    motion.indicatorPx = minOf(visual, motion.indicatorPx + abs(visual - motion.offsetPx))
                                    motion.offsetPx = visual
                                    velocity.addPosition(time, Offset(visual, 0f))
                                    if (shouldHapticSwipeReply(hapticSent, visual, thresholdPx)) {
                                        hapticSent = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }

                                move(firstDelta, drag.uptimeMillis)
                                val completed =
                                    horizontalDrag(drag.id) { change ->
                                        move(change.positionChange().x, change.uptimeMillis)
                                        change.consume()
                                    }
                                val released = motion.offsetPx
                                val commit = shouldCommitSwipeReply(completed, released, thresholdPx)
                                val enteringStrip = sendTravel?.takeIf { commit && it.replyHeightPx == 0 }
                                if (commit) currentOnReply()
                                if (released == 0f || animationScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
                                    activeDrag = null
                                    return@awaitEachGesture
                                }
                                velocity.addPosition(currentEvent.changes.first().uptimeMillis, Offset(released, 0f))
                                val rate = 1_000f / MotdMotion.MicroDurationMs
                                val speed = velocity.calculateVelocity().x.coerceIn(-released * rate, (maxOffsetPx - released) * rate)
                                snapBackJob =
                                    animationScope.launch {
                                        animate(released, 0f, initialVelocity = speed, animationSpec = MotdMotion.softSpring) { value, _ ->
                                            motion.offsetPx = value
                                            val remaining = thresholdPx - (enteringStrip?.replyHeightPx ?: 0)
                                            motion.indicatorPx = minOf(motion.indicatorPx, value, remaining.coerceAtLeast(0f))
                                        }
                                        activeDrag = null
                                    }
                            }
                        } finally {
                            snapBackJob?.cancel()
                            activeDrag = null
                        }
                    }
                },
    ) {
        activeDrag?.let { motion ->
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Reply,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary, minimumContrast = 3.0),
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(horizontal = 16.dp)
                        .graphicsLayer {
                            val progress = (motion.indicatorPx / thresholdPx).coerceIn(0f, 1f)
                            alpha = progress
                            scaleX = 0.75f + 0.25f * progress
                            scaleY = 0.75f + 0.25f * progress
                        }.testTag("swipe_reply_indicator"),
            )
        }
        content(
            Modifier
                .offset { IntOffset(activeDrag?.offsetPx?.roundToInt() ?: 0, 0) }
                .then(modifier)
                .semantics {
                    customActions =
                        listOf(
                            CustomAccessibilityAction(replyLabel) {
                                currentOnReply()
                                true
                            },
                        )
                },
        )
    }
}
