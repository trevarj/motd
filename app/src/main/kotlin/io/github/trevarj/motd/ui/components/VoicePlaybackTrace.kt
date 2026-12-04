package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.ui.theme.MotdSizes

@Composable
internal fun VoiceReviewWaveform(
    waveform: AudioWaveform,
    positionMs: Long,
    durationMs: Long,
    speed: Float,
    playing: Boolean,
    canSeek: Boolean,
    ink: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val duration = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    Box(
        modifier =
            modifier
                .height(MotdSizes.touchTarget)
                .waveformSeek(
                    fraction = fraction,
                    enabled = canSeek,
                    description = stringResource(R.string.voice_review_position),
                    onValueChange = { onSeek((it * duration).toLong()) },
                    onValueChangeFinished = {},
                ),
        contentAlignment = Alignment.Center,
    ) {
        VoicePlaybackTrace(waveform, positionMs, duration, speed, playing, ink)
    }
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
    val displayed = remember(fraction, playing, speed, duration) { mutableFloatStateOf(fraction) }
    val renderedPosition = rememberUpdatedState(displayed)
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
