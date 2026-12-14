package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val ComposerActionSize = 48.dp
internal val ComposerGlyphSize = 24.dp

internal fun Modifier.composerActionFace(
    style: ComposerStyle,
    fill: Color,
): Modifier = padding(if (style == ComposerStyle.LARGE) 0.dp else 2.dp).background(fill, CircleShape)

/** Only the mic changes with the icon set. The same small mode mark follows it onto the shoulder. */
@Composable
internal fun ComposerMicGlyph(
    mode: VoiceInputMode,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    badgeBackground: Color = MaterialTheme.colorScheme.surface,
) {
    val ink = remember(tint, badgeBackground) { ensureContrast(tint, listOf(badgeBackground)) }
    Box(modifier.size(36.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Mic, contentDescription, Modifier.fillMaxSize(2f / 3f), tint)
        Canvas(Modifier.matchParentSize()) {
            val unit = size.minDimension / 52f
            val end = if (layoutDirection == LayoutDirection.Ltr) unit else -unit
            val badge = center + Offset(17 * end, 16 * unit)
            drawCircle(badgeBackground, 10 * unit, badge)
            drawCircle(ink, 10 * unit, badge, style = Stroke(unit))
            val weight = 1.4f * unit
            if (mode == VoiceInputMode.MESSAGE) {
                for (i in -2..2) {
                    val half = (4f - 1.5f * kotlin.math.abs(i)) * unit
                    val x = badge.x + 3 * i * unit
                    drawLine(ink, Offset(x, badge.y - half), Offset(x, badge.y + half), weight, StrokeCap.Round)
                }
            } else {
                for (i in -1..1) {
                    val start = badge + Offset(-5 * end, 4 * i * unit)
                    drawLine(ink, start, start + Offset((if (i == 1) 7 else 10) * end, 0f), weight, StrokeCap.Round)
                }
            }
        }
    }
}
