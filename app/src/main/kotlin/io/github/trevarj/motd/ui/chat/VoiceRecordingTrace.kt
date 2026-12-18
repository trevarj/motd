package io.github.trevarj.motd.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.ui.components.VoiceFlight
import io.github.trevarj.motd.ui.components.VoiceTraceSheen
import io.github.trevarj.motd.ui.components.rememberVoiceFlight
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.sqrt

@Composable
internal fun rememberVoiceLevelTrace(amplitudes: Flow<Int>): VoiceLevelTrace {
    val opening = rememberVoiceFlight(400, amplitudes)
    val trace = remember(amplitudes) { VoiceLevelTrace(opening) }
    LaunchedEffect(amplitudes) {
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
    return trace
}

internal class VoiceLevelTrace(
    private val opening: VoiceFlight? = null,
) {
    private var sheen: VoiceTraceSheen? = null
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

    fun DrawScope.draw(ink: Color) {
        revision
        val bottom = size.height
        val width = size.width
        drawLine(ink, Offset(0f, bottom), Offset(width, bottom), 1.5.dp.toPx())
        if (!visibleAt(now)) {
            if (count == 0 && tip > 0f) drawRect(ink, Offset(0f, bottom * (1f - tip)), Size(width, bottom * tip))
            return
        }
        val step = width / levels.size
        outline.rewind()
        outline.moveTo(width, bottom)
        var x = width
        for (offset in 1..count) {
            val index = (next - offset + levels.size) % levels.size
            val age = now - times[index]
            if (age >= HistoryNanos) break
            x = (width - step) * (1f - age.toFloat() / HistoryNanos)
            outline.lineTo(x, bottom * (1f - levels[index]))
        }
        outline.lineTo((x - step).coerceAtLeast(0f), bottom)
        outline.close()
        scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
            drawPath(outline, ink)
            if (opening != null && opening.focus > 0f) {
                val light = sheen ?: VoiceTraceSheen(opening, Color.White).also { sheen = it }
                with(light) { draw(outline) }
            }
        }
    }

    private companion object {
        const val HistoryNanos = 1_200_000_000L
        const val NoiseFloor = 128
    }
}
