package io.github.trevarj.motd.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.sqrt

@Composable
internal fun VoiceRecordingTrace(
    amplitudes: Flow<Int>?,
    ink: Color,
) {
    val trace = remember(amplitudes) { VoiceLevelTrace() }
    LaunchedEffect(amplitudes) {
        if (amplitudes == null) return@LaunchedEffect
        val motionScale = coroutineContext[MotionDurationScale]
        var frames: Job? = null
        amplitudes.collect { peak ->
            val animate = motionScale?.scaleFactor != 0f
            if (trace.sample(peak, System.nanoTime(), animate) && frames?.isActive != true) {
                frames =
                    launch {
                        do {
                            val moving =
                                withFrameNanos {
                                    trace.advance(System.nanoTime(), motionScale?.scaleFactor != 0f)
                                }
                        } while (moving)
                    }
            }
        }
    }
    Box(
        Modifier
            .size(width = 64.dp, height = 36.dp)
            .background(ink.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
            .drawWithCache {
                val fill = Brush.horizontalGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = 0.55f)))
                onDrawBehind { with(trace) { draw(ink, fill) } }
            },
    )
}

internal class VoiceLevelTrace {
    private val levels = FloatArray(25)
    private val times = LongArray(levels.size)
    private val outline = Path()
    private var next = 0
    private var count = 0
    private var lastCrest = Long.MIN_VALUE
    private var now = 0L
    private var tip = 0f
    private var revision by mutableIntStateOf(0)

    fun sample(
        peak: Int,
        time: Long,
        animate: Boolean,
    ): Boolean {
        val level = sqrt((peak.coerceIn(0, 32767) - NoiseFloor).coerceAtLeast(0) / (32767f - NoiseFloor))
        val tipChanged = tip != level
        tip = level
        if (!animate) {
            val hadCrest = clearHistory()
            if (tipChanged || hadCrest) revision++
            return false
        }
        times[next] = time
        levels[next] = level
        next = (next + 1) % levels.size
        count = (count + 1).coerceAtMost(levels.size)
        if (level > 0f) lastCrest = time
        return advance(time, animate, tipChanged)
    }

    fun advance(
        time: Long,
        animate: Boolean,
        tipChanged: Boolean = false,
    ): Boolean {
        if (!animate) {
            if (clearHistory()) revision++
            return false
        }
        val moving = visibleAt(time)
        if (moving || visibleAt(now) || tipChanged) revision++
        now = time
        return moving
    }

    private fun clearHistory(): Boolean {
        val hadCrest = visibleAt(now)
        count = 0
        lastCrest = Long.MIN_VALUE
        return hadCrest
    }

    private fun visibleAt(time: Long): Boolean = lastCrest != Long.MIN_VALUE && time - lastCrest < HistoryNanos

    fun DrawScope.draw(
        ink: Color,
        fill: Brush,
    ) {
        revision
        val left = 5.dp.toPx()
        val right = size.width - left
        if (right <= left) return
        val center = size.height / 2f
        val height = center - 4.dp.toPx()
        if (height <= 0f) return
        drawLine(ink, Offset(left, center), Offset(right, center), 1.dp.toPx(), StrokeCap.Round, alpha = 0.32f)
        if (visibleAt(now)) {
            val span = right - left
            outline.rewind()
            outline.moveTo(right, center - height * tip)
            for (offset in 1..count) {
                val index = (next - offset + levels.size) % levels.size
                val age = now - times[index]
                if (age >= HistoryNanos) break
                outline.lineTo(right - span * age / HistoryNanos, center - height * levels[index])
            }
            for (offset in count downTo 1) {
                val index = (next - offset + levels.size) % levels.size
                val age = now - times[index]
                if (age >= HistoryNanos) continue
                outline.lineTo(right - span * age / HistoryNanos, center + height * levels[index])
            }
            outline.lineTo(right, center + height * tip)
            outline.close()
            drawPath(outline, fill)
        }
        val marker = (height * tip).coerceAtLeast(1.dp.toPx())
        drawLine(ink, Offset(right, center - marker), Offset(right, center + marker), 2.dp.toPx(), StrokeCap.Round)
    }

    private companion object {
        const val HistoryNanos = 1_200_000_000L
        const val NoiseFloor = 128
    }
}
