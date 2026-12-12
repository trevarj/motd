package io.github.trevarj.motd.gesture.radial

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.ui.components.effectSurface
import io.github.trevarj.motd.ui.theme.LocalSurfaceEffects
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

/** Test tag for the resting orb tab (and for its accessible button form). */
const val GESTURE_ORB_TAG = "gesture_orb"

/** The resting tab's paint. Never the pointer target: it slides while a reposition drag is in flight. */
@Composable
internal fun OrbTab(
    edge: OrbEdge,
    alpha: Float,
    pressed: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape =
        if (edge == OrbEdge.LEFT) {
            AbsoluteRoundedCornerShape(topRight = 24.dp, bottomRight = 24.dp)
        } else {
            AbsoluteRoundedCornerShape(topLeft = 24.dp, bottomLeft = 24.dp)
        }
    val effects = LocalSurfaceEffects.current
    val opacity = effects[EffectSurface.FLOATING_BUTTON].opacityPercent.coerceIn(0, 100)
    val opaque = opacity == 100 || (!effects.enabled && opacity > 0)
    Surface(
        modifier =
            modifier
                .size(RadialDimens.OrbWidth, RadialDimens.OrbHeight)
                .graphicsLayer { this.alpha = alpha }
                .then(if (opaque) Modifier else Modifier.effectSurface(EffectSurface.FLOATING_BUTTON, MaterialTheme.colorScheme.primaryContainer, shape)),
        shape = shape,
        color = if (opaque) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 1f) else androidx.compose.ui.graphics.Color.Transparent,
        tonalElevation = 3.dp,
        shadowElevation = if (opaque) 2.dp else 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(if (pressed) 18.dp else 14.dp),
            )
        }
    }
}

@Composable
internal fun GestureOrbTouchTarget(
    origin: IntOffset,
    captureKey: Any,
    accessible: Boolean,
    contentDescription: String,
    moveActions: List<CustomAccessibilityAction>,
    onClick: () -> Unit,
    onPressed: (Boolean) -> Unit,
    onHoldStart: (Offset) -> Unit,
    onHoldMove: (Offset) -> Unit,
    onHoldEnd: () -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: (Offset) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestClick by rememberUpdatedState(onClick)
    val latestPressed by rememberUpdatedState(onPressed)
    val latestHoldStart by rememberUpdatedState(onHoldStart)
    val latestHoldMove by rememberUpdatedState(onHoldMove)
    val latestHoldEnd by rememberUpdatedState(onHoldEnd)
    val latestDragMove by rememberUpdatedState(onDragMove)
    val latestDragEnd by rememberUpdatedState(onDragEnd)
    val latestCancel by rememberUpdatedState(onCancel)
    val latestCaptureKey by rememberUpdatedState(captureKey)
    val capture =
        if (accessible) {
            Modifier
        } else {
            Modifier.systemGestureExclusion().pointerInput(captureKey, origin) {
                val targetOrigin = Offset(origin.x.toFloat(), origin.y.toFloat())
                coroutineScope {
                    awaitEachGesture {
                        val down = awaitFirstDown(pass = PointerEventPass.Initial)
                        down.consume()
                        val cancel = latestCancel
                        val press = latestPressed
                        press(true)
                        var armed = false
                        var dragging = false
                        var released = false
                        var last = targetOrigin + down.position
                        val hold =
                            this@coroutineScope.launch {
                                delay(viewConfiguration.longPressTimeoutMillis)
                                if (latestCaptureKey == captureKey) {
                                    armed = true
                                    latestHoldStart(last)
                                }
                            }
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (latestCaptureKey != captureKey || change.isConsumed ||
                                    event.changes.any { it.id != down.id && it.pressed }
                                ) {
                                    break
                                }
                                change.consume()
                                val position = targetOrigin + change.position
                                if (position != last) {
                                    last = position
                                    if (armed) {
                                        latestHoldMove(last)
                                    } else if (dragging || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                        dragging = true
                                        hold.cancel()
                                        latestDragMove(last)
                                    }
                                }
                                if (!change.pressed) {
                                    released = true
                                    when {
                                        armed -> latestHoldEnd()
                                        dragging -> latestDragEnd(last)
                                        else -> latestClick()
                                    }
                                    break
                                }
                            }
                        } finally {
                            hold.cancel()
                            press(false)
                            if (!released) cancel()
                        }
                    }
                }
            }
        }
    Box(
        modifier =
            modifier
                .testTag(GESTURE_ORB_TAG)
                .size(RadialDimens.OrbTouchWidth, RadialDimens.OrbTouchHeight)
                .clickable(role = Role.Button) { latestClick() }
                .semantics {
                    this.contentDescription = contentDescription
                    customActions = moveActions
                }.then(capture),
    )
}
