package io.github.trevarj.motd.ui.components

import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.irc.format.IrcEditorDocument
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.bestOnColor
import io.github.trevarj.motd.ui.theme.ensureContrast

internal class DictationGlint(
    val range: TextRange,
    val style: SpanStyle,
) {
    fun laidOut(layout: TextLayoutResult) {
        val brush = style.brush as? WordGlintBrush ?: return
        if (range.end > layout.layoutInput.text.length) return
        brush.rtl = layout.getBidiRunDirection(range.start) == ResolvedTextDirection.Rtl
        // A wrapped phrase spans the field. For a single line, travel just the width of the words.
        brush.bounds =
            if (layout.getLineForOffset(range.start) == layout.getLineForOffset(range.end - 1)) {
                layout.getPathForRange(range.start, range.end).getBounds()
            } else {
                null
            }
    }
}

@Composable
internal fun rememberDictationGlint(
    partial: String,
    previewEnd: Int,
    document: IrcEditorDocument,
    ircFormattingEnabled: Boolean,
    background: Color,
    accent: Color,
    motionEnabled: Boolean,
): DictationGlint? {
    // Key the pass to the hypothesis, not a layout, a committed-prefix revision, or the rim clock.
    val sweep = if (motionEnabled) rememberVoiceFlight(MotdMotion.StandardDurationMs * 3, partial) else null
    // The projected caret is before the optional right separator and untouched suffix.
    val start = previewEnd - partial.length
    if (!document.text.regionMatches(start, partial, 0, partial.length)) return null
    val formatting = if (ircFormattingEnabled) document.states[start] else null
    val revealSameColorIrcText = LocalRevealSameColorIrcText.current
    val radius = with(LocalDensity.current) { 38.dp.toPx() }
    return remember(start, partial, formatting, background, accent, sweep, radius, revealSameColorIrcText) {
        val irc = formatting?.toSpanStyle(revealSameColorIrcText = revealSameColorIrcText)
        if (!revealSameColorIrcText && irc?.hasMatchingIrcColors() == true) return@remember null
        val fill = irc?.background?.takeUnless { it == Color.Unspecified } ?: background
        val ink = dictationInk(accent, fill)
        val peak = bestOnColor(fill)
        val style =
            if (sweep == null || ink == peak) {
                val underline = TextDecoration.Underline
                SpanStyle(color = ink, textDecoration = irc?.textDecoration?.plus(underline) ?: underline)
            } else {
                SpanStyle(brush = WordGlintBrush(ink, peak, radius, sweep))
            }
        DictationGlint(TextRange(start, previewEnd), style)
    }
}

// Only the shader observes the frame value; the preview paragraph isn't remeasured.
private class WordGlintBrush(
    ink: Color,
    peak: Color,
    private val radius: Float,
    private val flight: VoiceFlight,
) : ShaderBrush() {
    var bounds by mutableStateOf<Rect?>(null)
    var rtl by mutableStateOf(false)
    private val colors = intArrayOf(ink.toArgb(), peak.toArgb(), ink.toArgb())

    override fun createShader(size: Size): Shader {
        val left = bounds?.left ?: 0f
        val right = bounds?.right ?: size.width
        val progress = if (rtl) 1f - flight.travel else flight.travel
        val x = left - radius + progress * (right - left + 2f * radius)
        return LinearGradient(x - radius, 0f, x + radius, 0f, colors, null, Shader.TileMode.CLAMP)
    }
}

private fun dictationInk(
    accent: Color,
    fill: Color,
): Color = ensureContrast(lerp(accent, fill, 0.24f), listOf(fill))

@Composable
internal fun rememberListeningGlint(
    range: TextRange,
    accent: Color,
    background: Color,
    motionEnabled: Boolean,
): DictationGlint {
    val position = if (motionEnabled) rememberVoiceFlight(MotdMotion.StandardDurationMs * 4) else null
    val radius = with(LocalDensity.current) { 24.dp.toPx() }
    return remember(range, accent, background, radius, position) {
        val ink = dictationInk(accent, background)
        val style =
            if (position == null) {
                SpanStyle(color = ink)
            } else {
                SpanStyle(brush = WordGlintBrush(ink, bestOnColor(background), radius, position))
            }
        DictationGlint(range, style)
    }
}
