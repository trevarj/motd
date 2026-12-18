package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.readableForeground
import kotlin.math.roundToInt
import kotlin.math.sqrt
import io.github.trevarj.motd.ui.components.EmojiText as Text

/** Test tag for a seam history can still cross: loading, idle, or a failed attempt offering retry. */
const val CHAT_GAP_DIVIDER_TAG: String = "chat_gap_divider"

/** Test tag for the permanent seam left where the server no longer holds that history. */
const val CHAT_GAP_DIVIDER_UNRECOVERABLE_TAG: String = "chat_gap_divider_unrecoverable"

/** Inner variant tag on the spinner, discoverable via the unmerged semantics tree. */
const val CHAT_GAP_DIVIDER_LOADING_TAG: String = "chat_gap_divider_loading"

/** Inner variant tag on the retry label, discoverable via the unmerged semantics tree. */
const val CHAT_GAP_DIVIDER_FAILED_TAG: String = "chat_gap_divider_failed"

/** Inner variant tag on the "tap to load" label, discoverable via the unmerged semantics tree. */
const val CHAT_GAP_DIVIDER_IDLE_TAG: String = "chat_gap_divider_idle"

/**
 * Presentation state of one history seam. The caller owns which gap this is and what is happening to
 * it; the composable only renders the state it is handed.
 */
sealed interface HistoryGapState {
    /**
     * A fetch is genuinely in flight across this seam right now — arrival via scroll-prefetch, or a
     * tap just dispatched. The spinner is earned by [io.github.trevarj.motd.ui.chat.TimelineSeamState]
     * actually naming this gap in its in-flight set, never painted merely because nothing else fired.
     */
    data object Loading : HistoryGapState

    /**
     * A recoverable seam nothing is fetching right now: the honest resting state. Offers the same
     * tap as [Failed] — "tap to load" — because nothing distinguishes "never tried" from "not trying
     * this instant" except whether an attempt already failed.
     */
    data object Idle : HistoryGapState

    /**
     * The last attempt to load across this seam did not work — a transport error, or no history
     * transport at all. Offers the same tap as [Idle], described as a retry.
     */
    data object Failed : HistoryGapState

    /** The server has expired that history. Permanent, non-interactive, never dismissible. */
    data object Unrecoverable : HistoryGapState
}

/**
 * Full-width seam marking a hole in the timeline, rendered inline above the newest row on the far
 * side of the gap (like [NewMessagesDivider] and [DaySeparator], not as its own list item).
 *
 * [HistoryGapState.Failed] and [HistoryGapState.Idle] read and behave as a button and invoke
 * [onLoad]; [HistoryGapState.Unrecoverable] is a plain statement that the messages above it are gone
 * from the server, which is what makes the user's own older stored messages visible below it.
 */
@Composable
fun HistoryGapDivider(
    state: HistoryGapState,
    onLoad: () -> Unit,
    modifier: Modifier = Modifier,
    onEdgeWidth: ((Int) -> Unit)? = null,
) {
    val interactive = state != HistoryGapState.Unrecoverable
    val label =
        stringResource(
            when (state) {
                HistoryGapState.Failed -> R.string.chat_history_gap_failed
                HistoryGapState.Loading -> R.string.chat_history_gap_loading
                HistoryGapState.Idle -> R.string.chat_history_gap_load
                HistoryGapState.Unrecoverable -> R.string.chat_history_gap_unavailable
            },
        )
    val retryAction = stringResource(R.string.chat_history_gap_retry_action)
    val loadAction = stringResource(R.string.chat_history_gap_load_action)

    // The tag identifies the variant, so it is applied after the caller's modifier: E2E must be able
    // to tell a seam history can still cross from an expired one no matter who composes it.
    val tag = if (interactive) CHAT_GAP_DIVIDER_TAG else CHAT_GAP_DIVIDER_UNRECOVERABLE_TAG
    val sizing = if (interactive) Modifier.heightIn(min = 48.dp) else Modifier
    val interaction =
        when (state) {
            // The only two controls the timeline offers: a retry after something broke, or a plain tap
            // to start loading a seam nothing is currently fetching.
            HistoryGapState.Failed -> {
                Modifier
                    .semantics {
                        role = Role.Button
                        contentDescription = label
                    }.clickable(onClickLabel = retryAction, onClick = onLoad)
            }

            HistoryGapState.Idle -> {
                Modifier
                    .semantics {
                        role = Role.Button
                        contentDescription = label
                    }.clickable(onClickLabel = loadAction, onClick = onLoad)
            }

            // Merged into a single non-clickable node. Announcing a Button here would advertise an
            // action that does not exist: history is already loading, and a tap could only duplicate it.
            HistoryGapState.Loading,
            HistoryGapState.Unrecoverable,
            -> {
                Modifier.semantics(mergeDescendants = true) { contentDescription = label }
            }
        }
    // Inner variant tag, distinct from the shared root tag above: it names WHICH tappable/spinning
    // shape composed, discoverable only via the unmerged semantics tree since the root tag already
    // merges these nodes for accessibility.
    val innerTag =
        when (state) {
            HistoryGapState.Failed -> CHAT_GAP_DIVIDER_FAILED_TAG
            HistoryGapState.Idle -> CHAT_GAP_DIVIDER_IDLE_TAG
            HistoryGapState.Loading, HistoryGapState.Unrecoverable -> null
        }

    val material = if (state == HistoryGapState.Idle || state == HistoryGapState.Loading) historySeamMaterial() else null
    val colors = MaterialTheme.colorScheme
    val paper = colors.surface
    val ink = remember(colors) { colors.readableForeground(colors.onSurfaceVariant, paper) }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(tag)
                .then(sizing)
                .then(interaction)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryEdge(Modifier.weight(1f), material, start = true, onEdgeWidth = onEdgeWidth)
        Row(
            modifier =
                Modifier.drawBehind {
                    val bleed = 3.dp.toPx()
                    drawRoundRect(
                        color = paper,
                        topLeft = Offset(0f, -bleed),
                        size = Size(size.width, size.height + 2f * bleed),
                        cornerRadius = CornerRadius(10.dp.toPx()),
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state == HistoryGapState.Loading) {
                CircularProgressIndicator(
                    modifier =
                        Modifier
                            .padding(start = 12.dp)
                            .size(12.dp)
                            .testTag(CHAT_GAP_DIVIDER_LOADING_TAG),
                    strokeWidth = 1.5.dp,
                    color = ink,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = ink,
                modifier =
                    Modifier
                        .padding(horizontal = 8.dp)
                        .then(if (innerTag != null) Modifier.testTag(innerTag) else Modifier),
            )
        }
        HistoryEdge(Modifier.weight(1f), material, start = false)
    }
}

@Composable
private fun HistoryEdge(
    modifier: Modifier,
    material: SeamMaterial?,
    start: Boolean,
    onEdgeWidth: ((Int) -> Unit)? = null,
) {
    val paper = MaterialTheme.colorScheme.surface
    val rail =
        modifier.drawBehind {
            drawLine(paper, Offset(0f, center.y), Offset(size.width, center.y), strokeWidth = 2.dp.toPx())
        }
    if (material == null) {
        HorizontalDivider(
            modifier = rail.clearAndSetSemantics {},
            thickness = Dp.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        return
    }
    Spacer(
        rail
            .height(8.dp)
            .then(if (onEdgeWidth == null) Modifier else Modifier.onSizeChanged { onEdgeWidth(it.width) })
            .drawBehind {
                val mirror = start == (layoutDirection == LayoutDirection.Rtl)
                material.draw(this, size.width.roundToInt(), size.height.roundToInt(), mirror)
            },
    )
}

@Composable
internal fun Modifier.historySeamFinish(
    edgeWidth: Int,
    elapsed: () -> Float,
): Modifier {
    val material = historySeamMaterial()
    return drawBehind {
        val inset = 16.dp.roundToPx()
        val width = minOf(edgeWidth, size.width.toInt() / 2 - inset)
        val height = minOf(5.dp.roundToPx(), size.height.toInt())
        val t = elapsed()
        val pose = (t * 5.5f).toInt().coerceAtMost(4)
        val opacity = 1f - t * sqrt(t)
        material.draw(this, width, height, false, inset, pose, opacity)
        material.draw(this, width, height, true, inset, pose, opacity)
    }
}

@Composable
private fun historySeamMaterial(): SeamMaterial {
    val image = ImageBitmap.imageResource(R.drawable.history_seam)
    val colors = MaterialTheme.colorScheme
    val tint = lerp(colors.onSurfaceVariant, colors.primary, 0.65f)
    return remember(image, tint) { SeamMaterial(image, ColorFilter.tint(tint)) }
}

private class SeamMaterial(
    private val image: ImageBitmap,
    private val tint: ColorFilter,
) {
    fun draw(
        scope: DrawScope,
        width: Int,
        height: Int,
        mirror: Boolean,
        inset: Int = 0,
        pose: Int = 0,
        opacity: Float = 1f,
    ) = with(scope) {
        if (width <= 0 || height <= 0) return@with
        val tileHeight = image.height / 5
        val sample = (image.width * (width / 52.dp.toPx()).coerceAtMost(1f)).roundToInt()
        scale(if (mirror) -1f else 1f, 1f) {
            drawImage(
                image = image,
                srcOffset = IntOffset(image.width - sample, tileHeight * pose),
                srcSize = IntSize(sample, tileHeight),
                dstOffset = IntOffset(inset, 0),
                dstSize = IntSize(width, height),
                alpha = opacity * 0.84f,
                colorFilter = tint,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun HistoryGapDividerFailedPreview() {
    MotdTheme {
        HistoryGapDivider(state = HistoryGapState.Failed, onLoad = {})
    }
}

@PreviewLightDark
@Composable
private fun HistoryGapDividerLoadingPreview() {
    MotdTheme {
        HistoryGapDivider(state = HistoryGapState.Loading, onLoad = {})
    }
}

@PreviewLightDark
@Composable
private fun HistoryGapDividerIdlePreview() {
    MotdTheme {
        HistoryGapDivider(state = HistoryGapState.Idle, onLoad = {})
    }
}

@PreviewLightDark
@Composable
private fun HistoryGapDividerUnrecoverablePreview() {
    MotdTheme {
        HistoryGapDivider(state = HistoryGapState.Unrecoverable, onLoad = {})
    }
}
