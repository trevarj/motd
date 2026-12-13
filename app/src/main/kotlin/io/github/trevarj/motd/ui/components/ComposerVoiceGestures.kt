package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.chat.VoiceRecordingTrace
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.bestOnColor
import io.github.trevarj.motd.ui.theme.ensureContrast
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val VoiceInputMode.opposite: VoiceInputMode
    get() = if (this == VoiceInputMode.MESSAGE) VoiceInputMode.DICTATION else VoiceInputMode.MESSAGE

internal val VoiceInputMode.description: Int
    get() = if (this == VoiceInputMode.MESSAGE) R.string.voice_record else R.string.composer_dictate

internal enum class VoiceGestureTarget { NONE, CANCEL, LOCK, SWITCH }

private val LegacyTargetSize = 52.dp

// Keep the accidental-touch guard even when a device configures a shorter long-press timeout.
internal fun voiceRecordHoldDelay(longPressTimeoutMillis: Long): Long = maxOf(500L, longPressTimeoutMillis)

/** Pixels from the real mic toward start and up. Layout and hit testing use the same path. */
internal class VoiceGestureGeometry(
    density: Density,
    direction: LayoutDirection,
    val span: Int,
    val topSpace: Int,
    val enhanced: Boolean,
    val style: ComposerStyle = ComposerStyle.COMFORTABLE,
) {
    private val start = if (direction == LayoutDirection.Ltr) -1 else 1
    private val threshold = with(density) { 72.dp.toPx() }
    private val diameter = with(density) { (if (enhanced) ComposerActionSize else LegacyTargetSize).roundToPx() }
    private val radius = diameter / 2f
    val inset =
        with(density) {
            when {
                !enhanced -> 30.dp
                style == ComposerStyle.COMPACT -> 24.dp
                style == ComposerStyle.LARGE -> 28.dp
                else -> 26.dp
            }.roundToPx()
        }
    val reach = span - with(density) { 8.dp.roundToPx() }
    val discard =
        with(density) {
            if (enhanced) (reach - inset).coerceIn(diameter, 160.dp.roundToPx()) else 100.dp.roundToPx()
        }
    val lift =
        with(density) {
            if (enhanced) (topSpace - inset).coerceIn(56.dp.roundToPx(), 94.dp.roundToPx()) else 100.dp.roundToPx()
        }
    val diagonal = if (enhanced) minOf(lift, (discard - inset).coerceAtLeast(diameter)) else 0
    val gripY = if (enhanced) lift + inset else inset

    fun discardAt(progress: Float): Int = discard + ((reach - inset - discard) * (1f - progress)).roundToInt()

    fun liftAt(progress: Float): Int = (lift * progress).roundToInt()

    fun padOffset(
        across: Int,
        up: Int,
    ) = IntOffset((radius - inset).roundToInt() - across, gripY - up - radius.roundToInt())

    private fun inside(
        dx: Float,
        dy: Float,
    ): Boolean = dx * dx + dy * dy <= radius * radius

    fun target(
        offset: Offset,
        canSwitch: Boolean,
        progress: Float = 1f,
    ): VoiceGestureTarget {
        val across = offset.x * start
        val up = -offset.y
        if (enhanced) {
            val rise = liftAt(progress)
            return when {
                inside(across - discardAt(progress), up) -> VoiceGestureTarget.CANCEL
                rise < diameter -> VoiceGestureTarget.NONE
                inside(across, up - rise) -> VoiceGestureTarget.LOCK
                canSwitch && inside(across - diagonal, up - rise) -> VoiceGestureTarget.SWITCH
                else -> VoiceGestureTarget.NONE
            }
        }
        return when {
            up >= threshold && up >= across -> VoiceGestureTarget.LOCK
            across >= threshold -> VoiceGestureTarget.CANCEL
            else -> VoiceGestureTarget.NONE
        }
    }
}

internal class VoiceGestureHost {
    lateinit var root: LayoutCoordinates
    var button: LayoutCoordinates? = null
    var hold by mutableStateOf<VoiceHold?>(null)
}

internal class VoiceHold(
    val mode: VoiceInputMode,
    private val initialCenterInWindow: Offset,
    private val root: LayoutCoordinates,
    val endGap: Int,
    val bottomGap: Int,
    initial: VoiceGestureGeometry,
    motionEnabled: Boolean,
) {
    private val enhanced = initial.enhanced
    var geometry by mutableStateOf(initial)
    val reveal = Animatable(if (enhanced && motionEnabled) 0f else 1f)
    var armed by mutableStateOf(VoiceGestureTarget.NONE)

    fun centerInWindow(direction: LayoutDirection): Offset {
        if (!enhanced || !root.isAttached) return initialCenterInWindow
        val x = if (direction == LayoutDirection.Ltr) root.size.width - endGap else endGap
        val y = root.size.height - bottomGap
        return root.localToWindow(Offset(x.toFloat(), y.toFloat()))
    }
}

/**
 * Own the pointer above the replaceable mic, Send and listening controls. Retain the mic's
 * offsets from the bottom and trailing edges, not a stale screen position after Back or resize.
 */
@Composable
internal fun Modifier.voiceHoldGestures(
    host: VoiceGestureHost,
    enabled: Boolean,
    mode: VoiceInputMode?,
    enhanced: Boolean,
    style: ComposerStyle,
    motionEnabled: Boolean,
    canSwitch: Boolean,
    onTap: () -> Unit,
    onStart: (VoiceInputMode) -> Boolean,
    onFinish: (VoiceInputMode, VoiceGestureTarget) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val direction = LocalLayoutDirection.current
    val latestMode by rememberUpdatedState(mode)
    val latestEnhanced by rememberUpdatedState(enhanced)
    val latestStyle by rememberUpdatedState(style)
    val latestMotion by rememberUpdatedState(motionEnabled)
    val latestSwitch by rememberUpdatedState(canSwitch)
    val latestTap by rememberUpdatedState(onTap)
    val latestStart by rememberUpdatedState(onStart)
    val latestFinish by rememberUpdatedState(onFinish)
    val density = LocalDensity.current
    val placed = onPlaced { host.root = it }
    val positioned =
        placed.onGloballyPositioned {
            val hold = host.hold ?: return@onGloballyPositioned
            val g = hold.geometry
            if (!g.enhanced) return@onGloballyPositioned
            val span = host.root.size.width - hold.endGap
            val top = hold.centerInWindow(direction).y.roundToInt()
            if (span != g.span || top != g.topSpace) {
                hold.geometry = VoiceGestureGeometry(density, direction, span, top, true, g.style)
                hold.armed = VoiceGestureTarget.NONE
            }
        }
    return positioned.pointerInput(enabled, direction) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Initial)
            val input = latestMode ?: return@awaitEachGesture
            val button = host.button?.takeIf { it.isAttached } ?: return@awaitEachGesture
            val root = host.root
            val point = button.localPositionOf(root, down.position)
            if (point.x < 0 || point.x >= button.size.width || point.y < 0 || point.y >= button.size.height) return@awaitEachGesture
            down.consume()
            val origin = root.localToWindow(down.position)
            val local = root.localPositionOf(button, Offset(button.size.width / 2f, button.size.height / 2f))
            val center = root.localToWindow(local)
            val span = (if (direction == LayoutDirection.Ltr) local.x else root.size.width - local.x).roundToInt()
            val bottomGap = root.size.height - local.y.roundToInt()
            val endGap = root.size.width - span
            var tap = true
            val released =
                withTimeoutOrNull(voiceRecordHoldDelay(viewConfiguration.longPressTimeoutMillis)) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull() ?: return@withTimeoutOrNull true
                        if (change.isConsumed || change.id != down.id) return@withTimeoutOrNull true
                        if ((host.root.localToWindow(change.position) - origin).getDistance() > viewConfiguration.touchSlop) tap = false
                        if (change.changedToUp()) {
                            change.consume()
                            if (tap && latestMode == input) latestTap()
                            return@withTimeoutOrNull true
                        }
                        change.consume()
                    }
                }
            if (released != null || latestMode != input || !latestStart(input)) return@awaitEachGesture
            val geometry = VoiceGestureGeometry(this, direction, span, center.y.roundToInt(), latestEnhanced, latestStyle)
            val hold = VoiceHold(input, center, root, endGap, bottomGap, geometry, latestMotion)
            host.hold = hold
            var result = VoiceGestureTarget.CANCEL
            try {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size != 1) {
                        event.changes.forEach { it.consume() }
                        break
                    }
                    val change = event.changes.single()
                    if (change.id != down.id || change.isConsumed) break
                    val destination = root.localToWindow(change.position)
                    val delta = destination - if (geometry.enhanced) hold.centerInWindow(direction) else origin
                    val target = hold.geometry.target(delta, latestSwitch, hold.reveal.value)
                    val up = change.changedToUp()
                    change.consume()
                    if (up) {
                        // A release alone cannot arm a pad. Outside it, finish the held input normally.
                        result = if (hold.armed == target) target else VoiceGestureTarget.NONE
                        break
                    }
                    if (target == hold.armed) continue
                    hold.armed = target
                    if (target == VoiceGestureTarget.NONE) continue
                    haptics.performHapticFeedback(if (target == VoiceGestureTarget.CANCEL) HapticFeedbackType.Reject else HapticFeedbackType.LongPress)
                    if (!geometry.enhanced) {
                        result = target
                        break
                    }
                }
            } finally {
                host.hold = null
                latestFinish(input, result)
            }
        }
    }
}

@Composable
internal fun VoiceHoldSurface(
    hold: VoiceHold,
    canSwitch: Boolean,
    amplitudes: Flow<Int>?,
    surface: Color,
    surfaceInk: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val mode = hold.mode
    val status = stringResource(if (mode == VoiceInputMode.MESSAGE) R.string.voice_recording else R.string.composer_dictation_listening)
    val cancel = stringResource(if (mode == VoiceInputMode.MESSAGE) R.string.voice_recording_cancel else R.string.composer_dictation_cancel)
    val lock = stringResource(R.string.voice_recording_lock)
    val g = hold.geometry
    val other = if (g.enhanced && canSwitch) stringResource(mode.opposite.description) else null
    val background = if (g.enhanced) surface else colors.surfaceContainerHigh
    val accent = remember(colors, background) { ensureContrast(colors.primary, listOf(background)) }
    val error = remember(colors, background) { ensureContrast(colors.error, listOf(background)) }
    val ink = if (g.enhanced) surfaceInk else remember(colors) { ensureContrast(colors.onSurface, listOf(background)) }
    LaunchedEffect(hold) {
        if (hold.reveal.value < 1f) hold.reveal.animateTo(1f, MotdMotion.microFadeIn)
    }
    Box(
        modifier =
            modifier
                .layout { measurable, constraints ->
                    val dock = measurable.measure(Constraints.fixed(g.reach + g.inset, g.gripY + g.inset))
                    val gripX = if (layoutDirection == LayoutDirection.Ltr) g.reach else g.inset
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        coordinates?.windowToLocal(hold.centerInWindow(layoutDirection))?.let { center ->
                            dock.place(center.x.roundToInt() - gripX, center.y.roundToInt() - g.gripY)
                        }
                    }
                }.testTag("composer_voice_hold")
                .semantics {
                    contentDescription =
                        when (hold.armed) {
                            VoiceGestureTarget.CANCEL -> cancel
                            VoiceGestureTarget.LOCK -> lock
                            VoiceGestureTarget.SWITCH -> other ?: status
                            VoiceGestureTarget.NONE -> status
                        }
                    liveRegion = LiveRegionMode.Polite
                },
        contentAlignment = Alignment.TopEnd,
    ) {
        if (g.enhanced) {
            RaisedShoulder(hold, other != null, background, accent, error, ink)
        } else {
            LegacyVoiceRail(amplitudes)
        }
        VoiceTarget(
            hold,
            VoiceGestureTarget.CANCEL,
            cancel,
            error,
            Modifier.offset { g.padOffset(if (g.enhanced) g.discardAt(hold.reveal.value) else g.discard, 0) }.testTag("composer_voice_discard"),
        ) { tint, _ ->
            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(ComposerGlyphSize), tint = tint)
        }
        VoiceTarget(
            hold,
            VoiceGestureTarget.LOCK,
            lock,
            ink,
            Modifier.offset { g.padOffset(0, g.liftAt(hold.reveal.value)) }.testTag("composer_voice_lock"),
        ) { tint, _ ->
            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(ComposerGlyphSize), tint = tint)
        }
        if (other != null) {
            VoiceTarget(
                hold,
                VoiceGestureTarget.SWITCH,
                other,
                accent,
                Modifier.offset { g.padOffset(g.diagonal, g.liftAt(hold.reveal.value)) }.testTag("composer_voice_switch"),
            ) { tint, fill ->
                ComposerMicGlyph(mode.opposite, null, tint, badgeBackground = fill.compositeOver(background))
            }
        }
        Box(
            Modifier
                .align(if (g.enhanced) Alignment.TopEnd else Alignment.BottomEnd)
                .then(if (g.enhanced) Modifier.offset { g.padOffset(0, 0) } else Modifier)
                .size(if (g.enhanced) ComposerActionSize else 60.dp)
                .testTag("composer_voice_grip")
                .semantics { contentDescription = status }
                .then(
                    if (g.enhanced) {
                        Modifier.composerActionFace(g.style, colors.primary)
                    } else {
                        Modifier
                            .border(1.dp, accent.copy(alpha = 0.38f), CircleShape)
                            .padding(4.dp)
                            .background(accent.copy(alpha = 0.12f), CircleShape)
                            .border(2.dp, accent, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (g.enhanced) {
                ComposerMicGlyph(mode, null, colors.onPrimary, badgeBackground = colors.primary)
            } else {
                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(28.dp), tint = accent)
            }
        }
    }
}

@Composable
private fun VoiceTarget(
    hold: VoiceHold,
    target: VoiceGestureTarget,
    description: String,
    ink: Color,
    modifier: Modifier,
    content: @Composable (Color, Color) -> Unit,
) {
    val g = hold.geometry
    val armed = hold.armed == target
    val colors = MaterialTheme.colorScheme
    val fill = if (armed) ink else ink.copy(alpha = if (target == VoiceGestureTarget.LOCK) 0.095f else 0.13f)
    val style =
        if (g.enhanced) {
            Modifier
                .graphicsLayer {
                    val progress = hold.reveal.value
                    alpha = if (target == VoiceGestureTarget.CANCEL || g.liftAt(progress) >= ComposerActionSize.roundToPx()) progress else 0f
                }.composerActionFace(g.style, fill)
        } else {
            Modifier
                .shadow(4.dp, CircleShape)
                .background(ink.copy(alpha = 0.09f).compositeOver(colors.surface), CircleShape)
                .border(1.dp, ink.copy(alpha = 0.52f), CircleShape)
        }
    Box(
        modifier
            .size(if (g.enhanced) ComposerActionSize else LegacyTargetSize)
            .semantics {
                contentDescription = description
                selected = armed
            }.then(style),
        contentAlignment = Alignment.Center,
    ) {
        content(if (armed && g.enhanced) bestOnColor(ink) else ink, fill)
    }
}

/** The leading round cap travels with trash. Only the trailing shoulder rises above the row. */
@Composable
private fun BoxScope.RaisedShoulder(
    hold: VoiceHold,
    canSwitch: Boolean,
    surface: Color,
    accent: Color,
    error: Color,
    ink: Color,
) {
    val g = hold.geometry
    Spacer(
        Modifier.matchParentSize().drawWithCache {
            val x = g.reach.toFloat()
            val y = g.gripY.toFloat()
            val r = g.inset.toFloat()
            val baseline = y - r
            val bottom = y + r
            val outline = Stroke(1.dp.toPx())
            val path = Path()
            val grip = Offset(x, y)
            val actionSize = ComposerActionSize.toPx()
            val diagonal = if (canSwitch) g.diagonal.toFloat() else 0f
            val shoulder = x - diagonal - r
            val endTravel = (hold.endGap - 8.dp.toPx() - r).coerceAtLeast(0f)
            val gap = 34.dp.toPx()
            val dotRadius = 1.4.dp.toPx()
            val dotSpacing = 8.dp.toPx()
            onDrawBehind {
                scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
                    val progress = hold.reveal.value
                    val distance = g.discardAt(progress).toFloat()
                    val rise = g.liftAt(progress).toFloat()
                    val left = x - distance - r
                    val top = baseline - rise
                    val right = x + r + endTravel * (1f - progress)
                    val join = minOf(r, rise / 2, (shoulder - left - r).coerceAtLeast(0f))
                    val corner = minOf(r, rise - join)
                    path.reset()
                    path.moveTo(left + r, bottom)
                    path.arcTo(Rect(left, baseline, left + 2 * r, bottom), 90f, 180f, false)
                    path.lineTo(shoulder - join, baseline)
                    path.quadraticTo(shoulder, baseline, shoulder, baseline - join)
                    path.lineTo(shoulder, top + corner)
                    path.quadraticTo(shoulder, top, shoulder + corner, top)
                    path.lineTo(right - r, top)
                    path.arcTo(Rect(right - 2 * r, top, right, top + 2 * r), -90f, 90f, false)
                    path.lineTo(right, y)
                    path.arcTo(Rect(right - 2 * r, baseline, right, bottom), 0f, 90f, false)
                    path.close()
                    drawPath(path, surface)
                    drawPath(path, ink.copy(alpha = 0.19f), style = outline)
                    val armed = hold.armed
                    val muted = ink.copy(alpha = (if (armed == VoiceGestureTarget.NONE) 0.34f else 0.14f) * progress)

                    fun DrawScope.lane(
                        target: VoiceGestureTarget,
                        vector: Offset,
                        length: Float,
                        color: Color,
                    ) {
                        val span = length - 2 * gap
                        if (span < 0f) return
                        val steps = (span / dotSpacing).toInt()
                        val stride = vector * (dotSpacing / length)
                        var dot = grip + (vector - stride * steps.toFloat()) / 2f
                        val tint = if (armed == target) color.copy(alpha = progress) else muted
                        for (i in 0..steps) {
                            drawCircle(tint, dotRadius, dot)
                            dot += stride
                        }
                    }
                    lane(VoiceGestureTarget.CANCEL, Offset(-distance, 0f), distance, error)
                    lane(VoiceGestureTarget.LOCK, Offset(0f, -rise), rise, ink)
                    if (canSwitch && rise >= actionSize) {
                        val vector = Offset(-diagonal, -rise)
                        lane(VoiceGestureTarget.SWITCH, vector, vector.getDistance(), accent)
                    }
                }
            }
        },
    )
}

@Composable
private fun BoxScope.LegacyVoiceRail(amplitudes: Flow<Int>?) {
    val colors = MaterialTheme.colorScheme
    Spacer(
        Modifier
            .matchParentSize()
            .shadow(3.dp, CircleShape, clip = false)
            .background(colors.surfaceContainerHigh, CircleShape)
            .border(1.dp, colors.outlineVariant, CircleShape),
    )
    Row(
        Modifier.align(Alignment.CenterStart).padding(start = 16.dp, end = 164.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(9.dp).background(colors.error, CircleShape))
        Spacer(Modifier.width(10.dp))
        VoiceRecordingTrace(amplitudes, colors.primary)
    }
    Canvas(Modifier.matchParentSize()) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val x = if (rtl) 30.dp.toPx() else size.width - 30.dp.toPx()
        val step = if (rtl) 1.dp.toPx() else -1.dp.toPx()
        for (i in 0..1) {
            val tip = Offset(x + step * (48 + i * 10), center.y)
            val tail = Offset(-4 * step, 4.dp.toPx())
            drawLine(colors.onSurfaceVariant, tip, tip + tail, 2.dp.toPx(), StrokeCap.Round)
            drawLine(colors.onSurfaceVariant, tip, tip + tail.copy(y = -tail.y), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}
