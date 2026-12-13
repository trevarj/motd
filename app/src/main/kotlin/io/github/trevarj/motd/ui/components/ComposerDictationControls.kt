package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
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
        Icon(Icons.Filled.Mic, contentDescription, Modifier.size(ComposerGlyphSize), tint)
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

@Composable
internal fun ComposerDictationStatus(
    finishing: Boolean,
    color: Color,
    light: Brush?,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onSwitchToVoice: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val label = stringResource(if (finishing) R.string.composer_dictation_finishing else R.string.composer_dictation_listening)
        val ink =
            remember(label, light) {
                buildAnnotatedString {
                    append(label)
                    if (light != null) addStyle(SpanStyle(brush = light), 0, label.length)
                }
            }
        EmojiBasicText(
            text = ink,
            modifier =
                Modifier
                    .weight(1f)
                    .wrapContentWidth(Alignment.Start)
                    .testTag("composer_dictation_status")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelLarge.copy(color = color),
        )
        if (onSwitchToVoice != null) {
            IconButton(
                onClick = onSwitchToVoice,
                modifier = Modifier.size(48.dp).testTag("composer_dictation_switch_voice"),
            ) {
                ComposerMicGlyph(VoiceInputMode.MESSAGE, contentDescription = stringResource(R.string.voice_record), tint = color)
            }
        }
        IconButton(
            onClick = onStop,
            enabled = !finishing,
            modifier = Modifier.size(48.dp).testTag("composer_dictation_stop"),
        ) {
            Icon(
                Icons.Filled.Stop,
                contentDescription = stringResource(R.string.composer_dictation_stop),
                tint = if (finishing) color.copy(alpha = 0.38f) else color,
            )
        }
        IconButton(onClick = onCancel, modifier = Modifier.size(48.dp).testTag("composer_dictation_cancel")) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.composer_dictation_cancel), tint = color)
        }
    }
}
