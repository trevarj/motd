package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiText as Text

/**
 * One line of system-event text (a JOIN/PART/QUIT/etc. summary), already formatted by the caller.
 */
data class SystemEvent(
    val text: String,
)

/**
 * Centered pill summarizing a consecutive run of system events. A single event shows its text; a
 * run expands inline above its summary ("3 joined · 1 left"). Lines remain lazy until
 * expansion, while content refreshes keep the user's current
 * expanded/collapsed choice.
 */
@Composable
fun SystemEventPill(
    summary: String,
    lineCount: Int,
    loadLines: () -> List<String>,
    /** Changes whenever the backing collapsed chunk changes so expanded lines are refreshed. */
    contentKey: Any,
    modifier: Modifier = Modifier,
    forceCollapsible: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onLineLongPress: ((Int) -> Unit)? = null,
    lineKey: ((Int) -> Any)? = null,
    lineTrailingContent: (@Composable (index: Int, parentColor: Color) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    containerModifier: Modifier = Modifier,
    onRunningChanged: (Boolean) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    SystemEventPill(
        summary = summary,
        lineCount = lineCount,
        loadLines = loadLines,
        contentKey = contentKey,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        onRunningChanged = onRunningChanged,
        modifier = modifier,
        forceCollapsible = forceCollapsible,
        onLongPress = onLongPress,
        onLineLongPress = onLineLongPress,
        lineKey = lineKey,
        lineTrailingContent = lineTrailingContent,
        trailingContent = trailingContent,
        containerModifier = containerModifier,
    )
}

/** Controlled variant used when expansion must survive Paging row replacement. */
@Composable
internal fun SystemEventPill(
    summary: String,
    lineCount: Int,
    loadLines: () -> List<String>,
    contentKey: Any,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    forceCollapsible: Boolean = false,
    onLongPressLabel: String = stringResource(R.string.chat_message_actions),
    onLongPress: (() -> Unit)? = null,
    onLineLongPress: ((Int) -> Unit)? = null,
    lineKey: ((Int) -> Any)? = null,
    lineTrailingContent: (@Composable (index: Int, parentColor: Color) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
    containerModifier: Modifier = Modifier,
    onRunningChanged: (Boolean) -> Unit = {},
) {
    // Materializing every line of a large JOIN/PART burst while scrolling is expensive. Keep the
    // collapsed path to its bounded summary and build lines only if the user opens the pill.
    val collapsible = forceCollapsible || lineCount > 1
    val showLines = expanded && collapsible
    // A reassembled Paging chunk starts settled. Only the reveal changes height; the
    // summary stays at the bottom of its reversed-list slot throughout a reversal.
    val target = if (showLines) 1f else 0f
    val reveal =
        if (collapsible && LocalLottieMotionEnabled.current) {
            key(lineCount) {
                animateFloatAsState(target, if (showLines) MotdMotion.fadeIn else MotdMotion.microFadeOut, label = "system event lines")
            }
        } else {
            null
        }
    val moving = reveal != null && remember(reveal, target) { derivedStateOf { reveal.value != target } }.value
    if (moving) {
        // Don't spring neighboring rows toward a different placement every frame.
        DisposableEffect(onRunningChanged) {
            onRunningChanged(true)
            onDispose { onRunningChanged(false) }
        }
    }
    val colors = MaterialTheme.colorScheme
    val pillShape = RoundedCornerShape(if (showLines || moving || trailingContent != null) 14.dp else 24.dp)
    val groupWidth = if (collapsible) Modifier.width(264.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) else Modifier
    Row(
        modifier =
            modifier.fillMaxWidth().padding(
                vertical = LocalSpacing.current.systemPillVPad,
                horizontal = LocalSpacing.current.messageOuterHPad,
            ),
        horizontalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = groupWidth.clip(pillShape).background(colors.secondaryContainer).then(containerModifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Keep exactly one content tree mounted. AnimatedContent briefly layered the collapsed
            // summary over the expanding lines while LazyColumn remeasured a tall JOIN/PART run,
            // producing a full-row flash on physical devices.
            if (showLines || moving) {
                val lines = remember(contentKey) { loadLines() }
                val collapseLabel = stringResource(R.string.system_event_collapse)
                val actionsLabel = stringResource(R.string.chat_message_actions)
                val height =
                    if (moving && reveal != null) {
                        Modifier.layout { measurable, constraints ->
                            val full = measurable.measure(constraints)
                            val visible = (full.height * reveal.value).roundToInt()
                            layout(full.width, visible) { full.placeRelative(0, visible - full.height) }
                        }
                    } else {
                        Modifier
                    }
                val retiring =
                    if (showLines) {
                        Modifier
                    } else {
                        // This includes inline translation actions, not just the line's own click.
                        Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                Column(height.then(retiring), horizontalAlignment = Alignment.CenterHorizontally) {
                    lines.forEachIndexed { index, line ->
                        val id = lineKey?.invoke(index)
                        key(id ?: index) {
                            val hold = onLineLongPress?.let { callback -> { callback(index) } } ?: onLongPress
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .then(if (id != null) Modifier.testTag("chat_system_event_$id") else Modifier)
                                        .combinedClickable(
                                            enabled = showLines,
                                            role = Role.Button,
                                            onClickLabel = collapseLabel,
                                            onClick = { onExpandedChange(false) },
                                            onLongClickLabel = actionsLabel,
                                            onLongClick = hold,
                                        ).heightIn(min = 48.dp)
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSecondaryContainer,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            if (lineTrailingContent != null) {
                                Box(Modifier.padding(horizontal = 14.dp)) { lineTrailingContent(index, colors.secondaryContainer) }
                            }
                        }
                    }
                }
            } else if (!collapsible) {
                Box(
                    modifier =
                        (if (trailingContent == null) Modifier else Modifier.fillMaxWidth())
                            .systemEventHold(onLongPressLabel, onLongPress)
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSecondaryContainer,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (trailingContent != null) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) { trailingContent(colors.secondaryContainer) }
            }
            if (collapsible) {
                if (showLines || moving) {
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), thickness = Dp.Hairline, color = colors.outlineVariant)
                }
                val state = stringResource(if (showLines) R.string.system_event_expanded else R.string.system_event_collapsed)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("chat_system_summary")
                            .semantics { stateDescription = state }
                            .combinedClickable(
                                role = Role.Button,
                                onClickLabel = stringResource(if (showLines) R.string.system_event_collapse else R.string.system_event_expand),
                                onClick = { onExpandedChange(!showLines) },
                                onLongClickLabel = onLongPressLabel,
                                onLongClick = onLongPress,
                            ).heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = summary,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSecondaryContainer,
                        textAlign = TextAlign.Center,
                    )
                    Icon(
                        if (showLines && !moving) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        modifier =
                            Modifier.size(18.dp).then(
                                if (moving && reveal != null) Modifier.graphicsLayer { rotationZ = 180f * reveal.value } else Modifier,
                            ),
                        tint = colors.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun Modifier.systemEventHold(
    label: String,
    onHold: (() -> Unit)?,
): Modifier {
    if (onHold == null) return this
    val haptic = LocalHapticFeedback.current
    return semantics(mergeDescendants = true) {
        onLongClick(label) {
            onHold()
            true
        }
    }.pointerInput(onHold, haptic) {
        detectTapGestures(
            onLongPress = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onHold()
            },
        )
    }
}

@Preview
@Composable
private fun SystemEventPillSinglePreview() {
    MotdTheme {
        SystemEventPill(
            summary = "alice joined",
            lineCount = 1,
            loadLines = { listOf("alice joined") },
            contentKey = "alice",
        )
    }
}

@Preview
@Composable
private fun SystemEventPillCollapsedPreview() {
    MotdTheme {
        SystemEventPill(
            summary = "3 joined · 1 left",
            lineCount = 4,
            loadLines = { listOf("alice joined", "bob joined", "carol joined", "dave left") },
            contentKey = "preview",
        )
    }
}
