package io.github.trevarj.motd.ui.components

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
    val sweep =
        if (motionEnabled) {
            val progress = remember(partial) { Animatable(0f) }
            LaunchedEffect(progress) { progress.animateTo(1f, tween(MotdMotion.StandardDurationMs * 3, easing = LinearEasing)) }
            progress
        } else {
            null
        }
    // The projected caret is before the optional right separator and untouched suffix.
    val start = previewEnd - partial.length
    if (!document.text.regionMatches(start, partial, 0, partial.length)) return null
    val formatting = if (ircFormattingEnabled) document.states[start] else null
    val radius = with(LocalDensity.current) { 38.dp.toPx() }
    return remember(start, partial, formatting, background, accent, sweep, radius) {
        val irc = formatting?.toSpanStyle()
        val fill = irc?.background?.takeUnless { it == Color.Unspecified } ?: background
        val ink = dictationInk(accent, fill)
        val peak = bestOnColor(fill)
        val style =
            if (sweep == null || ink == peak) {
                val underline = TextDecoration.Underline
                SpanStyle(color = ink, textDecoration = irc?.textDecoration?.plus(underline) ?: underline)
            } else {
                SpanStyle(brush = WordGlintBrush(ink, peak, radius) { sweep.value })
            }
        DictationGlint(TextRange(start, previewEnd), style)
    }
}

// Only the shader observes the frame value; the preview paragraph isn't remeasured.
private class WordGlintBrush(
    ink: Color,
    peak: Color,
    private val radius: Float,
    private val progress: () -> Float,
) : ShaderBrush() {
    var bounds by mutableStateOf<Rect?>(null)
    private val colors = intArrayOf(ink.toArgb(), peak.toArgb(), ink.toArgb())

    override fun createShader(size: Size): Shader {
        val left = bounds?.left ?: 0f
        val right = bounds?.right ?: size.width
        val x = left - radius + progress() * (right - left + 2f * radius)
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
    val position =
        if (motionEnabled) {
            rememberInfiniteTransition(label = "dictation_listening").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        keyframes {
                            durationMillis = MotdMotion.StandardDurationMs * 9
                            1f at MotdMotion.StandardDurationMs * 7
                        },
                    ),
                label = "listening_light",
            )
        } else {
            null
        }
    val radius = with(LocalDensity.current) { 24.dp.toPx() }
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(range, accent, background, radius, rightToLeft, position) {
        val ink = dictationInk(accent, background)
        val style =
            if (position == null) {
                SpanStyle(color = ink)
            } else {
                SpanStyle(
                    brush =
                        WordGlintBrush(ink, bestOnColor(background), radius) {
                            if (rightToLeft) 1f - position.value else position.value
                        },
                )
            }
        DictationGlint(range, style)
    }
}

/** Inside the existing clipped pill surface, behind both the native editor and the actions. */
@Composable
internal fun DictationRim(
    radius: Dp,
    accent: Color,
    background: Color,
    motionEnabled: Boolean,
) {
    val position =
        if (motionEnabled) {
            rememberInfiniteTransition(label = "dictation_rim").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(MotdMotion.StandardDurationMs * 16, easing = LinearEasing)),
                label = "dictation_light",
            )
        } else {
            null
        }
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawWithCache {
                val inset = 1.5.dp.toPx().coerceAtMost(size.minDimension / 2f)
                val origin = Offset(inset, inset)
                val rimSize = Size(size.width - 2f * inset, size.height - 2f * inset)
                val curve = (radius.toPx().coerceAtMost(size.minDimension / 2f) - inset).coerceAtLeast(0f)
                val corner = CornerRadius(curve)
                val outline = accent.copy(alpha = if (position == null) 0.65f else 0.42f)
                val hairline = Stroke(1.25.dp.toPx())
                if (position == null || rimSize.minDimension <= 0f) {
                    onDrawBehind {
                        drawRoundRect(outline, origin, rimSize, corner, style = hairline)
                    }
                } else {
                    val path =
                        Path().apply {
                            val direction = if (layoutDirection == LayoutDirection.Ltr) Path.Direction.CW else Path.Direction.CCW
                            addRoundRect(inset, inset, size.width - inset, size.height - inset, curve, curve, direction)
                        }
                    val perimeter = PathMeasure(path, true)
                    val length = perimeter.length
                    val point = FloatArray(2)
                    val tangent = FloatArray(2)
                    val crest = lerp(accent, bestOnColor(background), 0.78f)
                    val gradient =
                        RadialGradient(
                            0f,
                            0f,
                            1f,
                            intArrayOf(crest.toArgb(), accent.toArgb(), accent.copy(alpha = 0f).toArgb()),
                            floatArrayOf(0f, 0.35f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    val matrix = Matrix()
                    val edge = ShaderBrush(gradient)
                    val reach = minOf(rimSize.width * 0.26f, 78.dp.toPx())
                    val depth = 14.dp.toPx()
                    val glow = Stroke(5.dp.toPx())
                    val glint = Stroke(2.5.dp.toPx())
                    onDrawBehind {
                        drawRoundRect(outline, origin, rimSize, corner, style = hairline)
                        if (perimeter.getPosTan(length * position.value, point, tangent)) {
                            matrix.setSinCos(tangent[1], tangent[0])
                            matrix.preScale(reach, depth)
                            matrix.postTranslate(point[0], point[1])
                            gradient.setLocalMatrix(matrix)
                            drawRoundRect(edge, origin, rimSize, corner, alpha = 0.44f, style = glow)
                            drawRoundRect(edge, origin, rimSize, corner, style = glint)
                        }
                    }
                }
            },
    )
}
