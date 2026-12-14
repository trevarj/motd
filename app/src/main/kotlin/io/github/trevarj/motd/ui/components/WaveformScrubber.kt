package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress

@Composable
internal fun Modifier.waveformSeek(
    fraction: Float,
    enabled: Boolean,
    description: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onValueChangeCancelled: () -> Unit,
): Modifier {
    val changeValue = rememberUpdatedState(onValueChange)
    val finishChange = rememberUpdatedState(onValueChangeFinished)
    val cancelChange = rememberUpdatedState(onValueChangeCancelled)
    return semantics {
        contentDescription = description
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        if (enabled) {
            setProgress { target ->
                changeValue.value(target.coerceIn(0f, 1f))
                finishChange.value()
                true
            }
        } else {
            disabled()
        }
    }.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val cancel = cancelChange.value
            val down = awaitFirstDown()

            fun update(x: Float) {
                changeValue.value((x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
            }
            var released = false
            try {
                update(down.position.x)
                down.consume()
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (change.isConsumed) return@awaitEachGesture
                    update(change.position.x)
                    change.consume()
                    if (!change.pressed) break
                }
                released = true
                finishChange.value()
            } finally {
                if (!released) cancel()
            }
        }
    }
}
