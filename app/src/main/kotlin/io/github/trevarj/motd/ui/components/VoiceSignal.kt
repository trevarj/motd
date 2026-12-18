package io.github.trevarj.motd.ui.components

import android.content.res.Resources
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlin.math.roundToInt

private object VoicePlates {
    private var sheet: ImageBitmap? = null
    private var curve: ByteArray? = null

    fun sheet(resources: Resources): ImageBitmap = sheet ?: ImageBitmap.imageResource(resources, R.drawable.voice_signal).also { sheet = it }

    fun curve(resources: Resources): ByteArray = curve ?: resources.openRawResource(R.raw.voice_flight).use { it.readBytes() }.also { curve = it }
}

internal class VoiceFlight(
    private val samples: ByteArray,
) {
    val clock = Animatable(0f)
    val travel get() = read(0)
    val focus get() = read(1)
    val lift get() = read(2)

    private fun read(channel: Int): Float {
        val last = samples.size / 3 - 1
        val frame = clock.value * last
        val low = frame.toInt().coerceAtMost(last - 1)
        val index = low * 3 + channel
        val a = samples[index].toInt()
        val b = samples[index + 3].toInt()
        val fraction = frame - low
        if (channel == 2) return (a + fraction * (b - a)) / 127f
        return ((a and 255) + fraction * ((b and 255) - (a and 255))) / 255f
    }
}

@Composable
internal fun rememberVoiceFlight(
    durationMillis: Int,
    trigger: Any = Unit,
    delayMillis: Int = 0,
): VoiceFlight {
    val resources = LocalResources.current
    val flight = remember(trigger) { VoiceFlight(VoicePlates.curve(resources)) }
    LaunchedEffect(flight) { flight.clock.animateTo(1f, tween(durationMillis, delayMillis, LinearEasing)) }
    return flight
}

internal class VoiceTraceSheen(
    private val flight: VoiceFlight,
    ink: Color,
) {
    private val clear = ink.copy(alpha = 0f).toArgb()
    private val light = LinearGradient(-1f, 0f, 1f, 0f, intArrayOf(clear, ink.toArgb(), clear), null, Shader.TileMode.CLAMP)
    private val brush = ShaderBrush(light)
    private val matrix = Matrix()

    fun DrawScope.draw(
        samples: Path,
        stroke: Stroke? = null,
    ) {
        val focus = flight.focus
        if (focus <= 0f) return
        val reach = if (stroke == null) 0.26f else 1f
        matrix.setScale(minOf(size.width * 0.18f, 34.dp.toPx()), 1f)
        matrix.postTranslate(size.width * (1f - reach * flight.travel), 0f)
        light.setLocalMatrix(matrix)
        scale(1f, if (stroke == null) 1f else 1f + 0.09f * flight.lift) {
            drawPath(samples, brush, alpha = 0.78f * focus, style = stroke ?: Fill)
        }
    }
}

internal class VoiceSignal(
    private val sheet: ImageBitmap,
    ink: Color,
) {
    private val filter = ColorFilter.tint(ink, BlendMode.Modulate)
    private val side = sheet.width / 5

    fun DrawScope.paint(
        phase: Float,
        at: Offset = center,
        width: Float = 40.dp.toPx(),
        height: Float = width,
        alpha: Float = 0.8f,
    ) {
        if (phase <= 0f || phase >= 1f) return
        val frame = (phase * 19).roundToInt()
        drawImage(
            sheet,
            srcOffset = IntOffset(frame % 5 * side, frame / 5 * side),
            srcSize = IntSize(side, side),
            dstOffset = IntOffset((at.x - width / 2f).roundToInt(), (at.y - height / 2f).roundToInt()),
            dstSize = IntSize(width.roundToInt(), height.roundToInt()),
            colorFilter = filter,
            alpha = alpha,
        )
    }
}

@Composable
internal fun rememberVoiceSignal(ink: Color): VoiceSignal {
    val resources = LocalResources.current
    return remember(ink) { VoiceSignal(VoicePlates.sheet(resources), ink) }
}

@Composable
internal fun BoxScope.VoiceCaptureSignal(
    mode: VoiceInputMode,
    ink: Color,
) {
    val signal = rememberVoiceSignal(ink)
    val phase = remember(mode) { Animatable(0f) }
    LaunchedEffect(phase) { phase.animateTo(1f, tween(333, easing = LinearEasing)) }
    Spacer(Modifier.matchParentSize().drawBehind { with(signal) { paint(phase.value) } })
}

internal enum class VoiceUploadCue { PENDING, ACCEPTED, FAILED }

@Composable
internal fun Modifier.voiceUploadSignal(
    cue: VoiceUploadCue?,
    ink: Color,
): Modifier {
    if (cue == null || rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return this
    val signal = rememberVoiceSignal(ink)
    val flight = rememberVoiceFlight(if (cue == VoiceUploadCue.ACCEPTED) MotdMotion.StandardDurationMs else 333, cue)
    return drawWithContent {
        val phase = flight.clock.value
        val offset =
            when (cue) {
                VoiceUploadCue.PENDING -> -3.dp.toPx() * flight.lift
                VoiceUploadCue.ACCEPTED -> -9.dp.toPx() * flight.travel
                VoiceUploadCue.FAILED -> 3.dp.toPx() * flight.lift
            }
        translate(top = offset) {
            with(signal) { paint(if (cue == VoiceUploadCue.FAILED) 1f - phase else phase, width = 28.dp.toPx()) }
            this@drawWithContent.drawContent()
        }
    }
}
