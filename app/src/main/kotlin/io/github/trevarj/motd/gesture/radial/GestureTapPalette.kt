package io.github.trevarj.motd.gesture.radial

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.trevarj.motd.R
import io.github.trevarj.motd.gesture.GestureAction
import io.github.trevarj.motd.gesture.vector
import io.github.trevarj.motd.ui.components.popupEffectSurface
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal const val GESTURE_PALETTE_TAG = "gesture_palette"

@Composable
internal fun GestureTapPalette(
    root: RadialEntry?,
    edge: OrbEdge,
    anchorY: Int,
    safeLeft: Int,
    safeRight: Int,
    safeTop: Int,
    safeBottom: Int,
    onExecute: (GestureAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val margin = with(density) { 12.dp.roundToPx() }
    val inset = with(density) { (RadialDimens.OrbTouchWidth + 8.dp).roundToPx() }
    val height = minOf(with(density) { 420.dp.roundToPx() }, (safeBottom - safeTop - 2 * margin).coerceAtLeast(1))
    val width = with(density) { (safeRight - safeLeft - 2 * margin).toDp() }.coerceIn(1.dp, 344.dp)
    val columns = if (density.fontScale >= 1.3f || width < 300.dp) 1 else 2
    val position =
        remember(edge, anchorY, safeLeft, safeRight, safeTop, safeBottom, inset, margin) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val free = (safeRight - safeLeft - popupContentSize.width).coerceAtLeast(0)
                    val fromEdge = minOf(inset, (free - margin).coerceAtLeast(0))
                    val x = safeLeft + if (edge == OrbEdge.LEFT) fromEdge else free - fromEdge
                    val minY = safeTop + margin
                    val maxY = (safeBottom - margin - popupContentSize.height).coerceAtLeast(minY)
                    val y = (anchorY - inset).coerceIn(minY, maxY)
                    return IntOffset(anchorBounds.left + x, anchorBounds.top + y)
                }
            }
        }
    var path by remember(root) { mutableStateOf(emptyList<RadialEntry>()) }
    val current = path.lastOrNull() ?: root
    val menuTitle = stringResource(R.string.gesture_menu_a11y_title)
    val title = current?.label?.ifBlank { menuTitle } ?: menuTitle
    val background = MaterialTheme.colorScheme.surfaceContainerLow
    val shape = MaterialTheme.shapes.large
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val alpha = remember { Animatable(0f) }
        LaunchedEffect(Unit) { alpha.animateTo(1f, MotdMotion.microFadeIn) }
        key(current?.id) {
            val initialFocus = remember { FocusRequester() }
            var focusRequested by remember { mutableStateOf(false) }
            val canGoUp = path.isNotEmpty()
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier =
                    Modifier
                        .width(width)
                        .heightIn(max = with(density) { height.toDp() })
                        .testTag(GESTURE_PALETTE_TAG)
                        .semantics { paneTitle = title }
                        .graphicsLayer { this.alpha = alpha.value }
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                        .popupEffectSurface(background, shape),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canGoUp) {
                            IconButton(
                                onClick = { path = path.dropLast(1) },
                                modifier = Modifier.focusRequester(initialFocus),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.gesture_menu_a11y_up))
                            }
                        }
                        Text(
                            title,
                            modifier = Modifier.weight(1f).padding(start = if (canGoUp) 0.dp else 12.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        IconButton(onClick = onDismiss, modifier = if (canGoUp) Modifier else Modifier.focusRequester(initialFocus)) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.gesture_menu_a11y_close))
                        }
                    }
                    LaunchedEffect(Unit) {
                        if (!focusRequested) {
                            focusRequested = true
                            initialFocus.requestFocus()
                        }
                    }
                }
                if (current == null || current.children.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(if (current == null) R.string.gesture_palette_loading else R.string.gesture_palette_empty),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(current.children, key = { it.id }) { entry ->
                        PaletteEntry(entry) {
                            if (entry.isBranch) {
                                path = path + entry
                            } else {
                                entry.action?.let(onExecute)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteEntry(
    entry: RadialEntry,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background = colors.surfaceContainerLow
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag(gestureMenuSliceTag(entry.id))
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button, enabled = entry.isBranch || entry.action != null, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(entry.icon.vector, contentDescription = null, tint = colors.readableForeground(colors.primary, background, minimumContrast = 3.0))
        Column(Modifier.weight(1f)) {
            Text(entry.label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            entry.supportingLabel?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (entry.isBranch) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}
