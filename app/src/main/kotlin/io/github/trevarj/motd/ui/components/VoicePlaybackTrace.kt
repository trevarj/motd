package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.ui.theme.MotdSizes

@Composable
internal fun AudioDockScrubber(
    waveform: AudioWaveform?,
    positionMs: Long,
    durationMs: Long?,
    speed: Float,
    playing: Boolean,
    canSeek: Boolean,
    description: String,
    accent: Color,
    remaining: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    drag: MutableFloatState = remember(canSeek) { mutableFloatStateOf(Float.NaN) },
) {
    val duration = durationMs?.takeIf { it > 0L }
    val fraction = duration?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
    val renderedPosition = rememberUpdatedState(projectedPosition(fraction, duration, speed, playing))
    // A seek can immediately enter buffering and revoke canSeek. Preview locally until release.
    val track =
        remember(waveform, accent, remaining, canSeek, drag) {
            Modifier.drawWithCache {
                val center = size.height / 2f
                val peaks = waveform?.peaks.orEmpty()
                val inset = (if (peaks.isEmpty()) 6.dp else 2.dp).toPx()
                val span = (size.width - 2f * inset).coerceAtLeast(0f)

                fun cursorX(): Float {
                    val target = drag.floatValue
                    return inset + span * if (target.isNaN()) renderedPosition.value.floatValue else target
                }
                if (peaks.isEmpty()) {
                    val stroke = 4.dp.toPx()
                    val thumb = 6.dp.toPx()
                    val start = Offset(inset, center)
                    val end = Offset(inset + span, center)
                    onDrawBehind {
                        val cursor = Offset(cursorX(), center)
                        drawLine(remaining, start, end, stroke, StrokeCap.Round)
                        if (cursor.x > inset) drawLine(accent, start, cursor, stroke, StrokeCap.Round)
                        if (canSeek) drawCircle(accent, thumb, cursor)
                    }
                } else {
                    val count = (span / 4.dp.toPx()).toInt().coerceIn(2, AudioWaveform.DISPLAY_PEAKS)
                    val maximum = (peaks.maxOrNull() ?: 0).coerceAtLeast(1)
                    val bars = Path()
                    for (i in 0 until count) {
                        val start = i * peaks.size / count
                        val end = ((i + 1) * peaks.size / count).coerceAtLeast(start + 1)
                        var peak = peaks[start]
                        for (sample in start + 1 until end) peak = maxOf(peak, peaks[sample])
                        val x = inset + span * i / (count - 1)
                        val height = 1.dp.toPx() + 10.dp.toPx() * peak / maximum
                        bars.moveTo(x, center - height)
                        bars.lineTo(x, center + height)
                    }
                    val stroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    val marker = 13.dp.toPx()
                    onDrawBehind {
                        val x = cursorX()
                        drawPath(bars, remaining, style = stroke)
                        clipRect(right = x) { drawPath(bars, accent, style = stroke) }
                        if (canSeek) drawLine(accent, Offset(x, center - marker), Offset(x, center + marker), stroke.width, StrokeCap.Round)
                    }
                }
            }
        }
    Spacer(
        modifier =
            modifier
                .height(MotdSizes.touchTarget)
                .then(if (LocalLayoutDirection.current == LayoutDirection.Rtl) Modifier.graphicsLayer(scaleX = -1f) else Modifier)
                .waveformSeek(
                    fraction = fraction,
                    enabled = canSeek,
                    description = description,
                    onValueChange = { drag.floatValue = it },
                    onValueChangeFinished = {
                        val target = drag.floatValue
                        drag.floatValue = Float.NaN
                        duration?.let { onSeek((target * it).toLong()) }
                    },
                    onValueChangeCancelled = { drag.floatValue = Float.NaN },
                ).then(track),
    )
}

@Composable
private fun projectedPosition(
    fraction: Float,
    duration: Long?,
    speed: Float,
    playing: Boolean,
): FloatState {
    val displayed = remember(fraction, playing, speed, duration) { mutableFloatStateOf(fraction) }
    LaunchedEffect(displayed) {
        if (!playing || duration == null || fraction >= 1f) return@LaunchedEffect
        val motionScale = coroutineContext[MotionDurationScale]
        if (motionScale?.scaleFactor == 0f) return@LaunchedEffect
        val anchor = withFrameNanos { it }
        do {
            val elapsed = withFrameNanos { (it - anchor) / 1_000_000f }
            displayed.floatValue = (fraction + elapsed.coerceAtMost(PreviewProjectionMs) * speed / duration).coerceAtMost(1f)
            if (motionScale?.scaleFactor == 0f) {
                displayed.floatValue = fraction
                break
            }
        } while (elapsed < PreviewProjectionMs && displayed.floatValue < 1f)
    }
    return displayed
}

@Composable
internal fun VoicePlaybackTrace(
    waveform: AudioWaveform,
    positionMs: Long,
    durationMs: Long?,
    speed: Float,
    playing: Boolean,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    val duration = durationMs?.takeIf { it > 0L }
    val fraction = duration?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
    val renderedPosition = rememberUpdatedState(projectedPosition(fraction, duration, speed, playing))
    val track =
        remember(waveform, ink) {
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .background(ink.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                .drawWithCache {
                    val samples = waveform.peaks
                    val last = samples.lastIndex
                    val inset = 5.dp.toPx().coerceAtMost(size.width / 2f)
                    val span = size.width - 2f * inset
                    val center = size.height / 2f
                    val height = center - 4.dp.toPx()
                    val envelope =
                        Path().apply {
                            moveTo(inset, center)
                            if (last > 0) {
                                for (i in 0..last) lineTo(inset + span * i / last, center - height * samples[i] / 31f)
                                for (i in last downTo 0) lineTo(inset + span * i / last, center + height * samples[i] / 31f)
                            }
                            close()
                        }
                    onDrawBehind {
                        val cursor = renderedPosition.value.floatValue
                        val x = inset + span * cursor
                        val sample = cursor * last.coerceAtLeast(0)
                        val low = sample.toInt()
                        val peak =
                            if (samples.isEmpty()) {
                                0f
                            } else {
                                samples[low] + (samples[(low + 1).coerceAtMost(last)] - samples[low]) * (sample - low)
                            }
                        drawLine(ink, Offset(inset, center), Offset(inset + span, center), 1.dp.toPx(), StrokeCap.Round, alpha = 0.35f)
                        drawPath(envelope, ink, alpha = 0.32f)
                        if (cursor > 0f) clipRect(right = x) { drawPath(envelope, ink, alpha = 0.72f) }
                        val marker = (height * peak / 31f).coerceAtLeast(2.dp.toPx())
                        drawLine(ink, Offset(x, center - marker), Offset(x, center + marker), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
        }
    Spacer(modifier.then(track))
}

private const val PreviewProjectionMs = 250f
