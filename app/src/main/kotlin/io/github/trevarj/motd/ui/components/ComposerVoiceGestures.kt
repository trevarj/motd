package io.github.trevarj.motd.ui.components

import android.graphics.Matrix
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.rememberVoiceLevelTrace
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.bestOnColor
import io.github.trevarj.motd.ui.theme.ensureContrast
import kotlin.math.ceil
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val VoiceInputMode.opposite: VoiceInputMode
    get() = if (this == VoiceInputMode.MESSAGE) VoiceInputMode.DICTATION else VoiceInputMode.MESSAGE

internal val VoiceInputMode.description: Int
    get() = if (this == VoiceInputMode.MESSAGE) R.string.voice_record else R.string.composer_dictate

internal enum class VoiceGestureTarget { NONE, CANCEL, LOCK, SWITCH }

// Keep the accidental-touch guard even when a device configures a shorter long-press timeout.
internal fun voiceRecordHoldDelay(longPressTimeoutMillis: Long): Long = maxOf(500L, longPressTimeoutMillis)

internal val DictationRise = 94.dp
private const val CaptureArmedScale = 1.08f

/** Pixels from the real mic toward start and up. Layout and hit testing use the same path. */
internal class VoiceGestureGeometry(
    density: Density,
    val direction: LayoutDirection,
    val span: Int,
    val topSpace: Int,
    val style: ComposerStyle = ComposerStyle.COMFORTABLE,
    val editorHeight: Int? = null,
    val toolsCenter: Int? = null,
    val endGap: Int = with(density) { ComposerActionSize.roundToPx() / 2 },
    bottomGap: Int = with(density) { ComposerActionSize.roundToPx() / 2 },
) {
    private val start = if (direction == LayoutDirection.Ltr) -1 else 1
    val diameter = with(density) { ComposerActionSize.roundToPx() }
    private val radius = diameter / 2f
    val inset =
        with(density) {
            when (style) {
                ComposerStyle.COMPACT -> 24.dp
                ComposerStyle.COMFORTABLE -> 26.dp
                ComposerStyle.LARGE -> 28.dp
            }.roundToPx()
        }
    val dictating = editorHeight != null
    val extra = ((editorHeight ?: 0) - 2 * inset).coerceAtLeast(0)
    private val half = radius.roundToInt()
    private val edge = maxOf(half, inset)
    private val paintedHalf = ceil(radius * CaptureArmedScale).toInt()
    private val startLimit = (span - paintedHalf).coerceAtLeast(0)
    private val outer = (span - with(density) { 8.dp.roundToPx() } - edge).coerceIn(0, startLimit)
    private val endLimit = (endGap - paintedHalf).coerceAtLeast(0)
    private val clearance = maxOf(edge, paintedHalf)
    private val roomAbove = topSpace - clearance - extra
    private val minimumRise = diameter + if (dictating) edge - half else 0
    val inline = roomAbove < minimumRise || startLimit < diameter
    val dockDrop = if (inline) (clearance - topSpace).coerceIn(0, (bottomGap - clearance).coerceAtLeast(0)) else 0
    private val lift = if (inline) 0 else minOf(roomAbove, with(density) { DictationRise.roundToPx() })
    private val wrapEnd = inline && startLimit < 3 * diameter && endLimit >= diameter
    private val lockAcross =
        when {
            !inline -> 0
            wrapEnd -> -diameter
            else -> diameter
        }
    private val clearStart = if (lockAcross > 0) 2 * diameter else diameter
    val raisedDiscard = dictating && toolsCenter == null && !inline && outer >= 2 * diameter
    private val seatedDiscard = if (dictating && toolsCenter != null) span - toolsCenter else outer
    private val discard =
        when {
            inline -> maxOf(seatedDiscard, clearStart + diameter).coerceAtMost(startLimit)
            dictating -> seatedDiscard.coerceIn(0, startLimit)
            else -> minOf(maxOf(outer, diameter), with(density) { 160.dp.roundToPx() }, startLimit)
        }
    private val switchAcross =
        if (inline) clearStart else minOf(lift, (discard - if (raisedDiscard) diameter else inset).coerceAtLeast(diameter), startLimit)
    val reach = maxOf(outer + edge, discard + half, lockAcross + half, switchAcross + half)
    val trailing = maxOf(edge, -lockAcross + half)
    val gripY = lift + extra + edge
    val dockHeight = gripY + edge
    val liveEdgeInset = if (inline) switchAcross else 0
    val reserveLeading = dictating && !raisedDiscard && toolsCenter == null
    val reserveTrailing = if (dictating && inline) switchAcross else 0

    fun across(
        target: VoiceGestureTarget,
        progress: Float,
    ): Int =
        when (target) {
            VoiceGestureTarget.CANCEL -> if (dictating || inline) discard else discard + ((outer - discard) * (1f - progress)).roundToInt()
            VoiceGestureTarget.LOCK -> lockAcross
            VoiceGestureTarget.SWITCH -> switchAcross
            VoiceGestureTarget.NONE -> 0
        }

    fun up(
        target: VoiceGestureTarget,
        progress: Float,
    ): Int =
        if (inline || target == VoiceGestureTarget.NONE || (target == VoiceGestureTarget.CANCEL && !raisedDiscard)) {
            0
        } else {
            extra + (lift * progress).roundToInt()
        }

    fun upperVisible(progress: Float): Boolean = if (inline) progress >= 0.5f else up(VoiceGestureTarget.LOCK, progress) - extra >= minimumRise

    fun padOffset(
        target: VoiceGestureTarget,
        progress: Float = 1f,
    ): IntOffset = IntOffset(diameter - half - trailing - across(target, progress), gripY - up(target, progress) - half)

    private fun inside(
        dx: Float,
        dy: Float,
    ): Boolean = dx * dx + dy * dy <= radius * radius

    fun target(
        offset: Offset,
        canSwitch: Boolean,
        progress: Float = 1f,
    ): VoiceGestureTarget {
        val x = offset.x * start
        val y = dockDrop - offset.y

        fun hits(target: VoiceGestureTarget) = inside(x - across(target, progress), y - up(target, progress))

        val upper = upperVisible(progress)
        return when {
            (!raisedDiscard || upper) && hits(VoiceGestureTarget.CANCEL) -> VoiceGestureTarget.CANCEL
            !upper -> VoiceGestureTarget.NONE
            hits(VoiceGestureTarget.LOCK) -> VoiceGestureTarget.LOCK
            canSwitch && hits(VoiceGestureTarget.SWITCH) -> VoiceGestureTarget.SWITCH
            else -> VoiceGestureTarget.NONE
        }
    }
}

internal class VoiceGestureHost {
    lateinit var root: LayoutCoordinates
    var button: LayoutCoordinates? = null
    var tools: LayoutCoordinates? = null
    lateinit var editor: LayoutCoordinates
    var accessoryWidth = 0
    var headerPadding: PaddingValues? = null
    lateinit var windowInsets: WindowInsets
    var micContact by mutableStateOf(false)
    var hold by mutableStateOf<VoiceHold?>(null)

    fun anchor(
        button: LayoutCoordinates,
        input: VoiceInputMode,
        density: Density,
        direction: LayoutDirection,
        style: ComposerStyle,
        reveal: Animatable<Float, AnimationVector1D>,
    ): VoiceHold {
        val local = root.localPositionOf(button, Offset(button.size.width / 2f, button.size.height / 2f))
        val center = root.localToWindow(local)
        val span = (if (direction == LayoutDirection.Ltr) local.x else root.size.width - local.x).roundToInt()
        val endGap = root.size.width - span
        val bottomGap = root.size.height - local.y.roundToInt()
        val top = headroom(center.y, headerHeight(density), windowInsets.getTop(density))
        val geometry = VoiceGestureGeometry(density, direction, span, top, style, editorHeight(input), toolsCenter(input, direction), endGap, bottomGap)
        return VoiceHold(input, center, root, endGap, bottomGap, geometry, reveal)
    }

    fun headerHeight(density: Density): Int = with(density) { headerPadding?.calculateTopPadding()?.roundToPx() ?: 0 }

    private fun headroom(
        centerY: Float,
        headerHeight: Int,
        insetTop: Int,
    ): Int {
        val rootY =
            root
                .findRootCoordinates()
                .localToWindow(Offset.Zero)
                .y
                .roundToInt()
        return centerY.roundToInt() - maxOf(insetTop, rootY + headerHeight)
    }

    private fun editorHeight(mode: VoiceInputMode): Int? = if (mode == VoiceInputMode.DICTATION) editor.size.height else null

    private fun toolsCenter(
        mode: VoiceInputMode,
        direction: LayoutDirection,
    ): Int? =
        if (mode == VoiceInputMode.DICTATION) {
            tools?.takeIf { it.isAttached }?.let {
                val x = root.localPositionOf(it, Offset(it.size.width / 2f, 0f)).x
                (if (direction == LayoutDirection.Ltr) x else root.size.width - x).roundToInt()
            }
        } else {
            null
        }

    fun update(
        hold: VoiceHold,
        density: Density,
        direction: LayoutDirection,
        style: ComposerStyle,
        headerHeight: Int = headerHeight(density),
        insetTop: Int = windowInsets.getTop(density),
    ) {
        if (!root.isAttached) return
        val g = hold.geometry
        val span = root.size.width - hold.endGap
        val top = headroom(hold.centerInWindow(direction).y, headerHeight, insetTop)
        val height = editorHeight(hold.mode)
        val tools = toolsCenter(hold.mode, direction)
        if (span != g.span || top != g.topSpace || height != g.editorHeight || tools != g.toolsCenter || style != g.style || direction != g.direction) {
            hold.geometry = VoiceGestureGeometry(density, direction, span, top, style, height, tools, hold.endGap, hold.bottomGap)
            hold.armed = VoiceGestureTarget.NONE
        }
    }
}

internal fun voiceReveal(motionEnabled: Boolean) = Animatable(if (motionEnabled) 0f else 1f)

internal class VoiceDockPin(
    val reveal: Animatable<Float, AnimationVector1D>,
    initial: VoiceHold?,
) {
    var hold by mutableStateOf(initial)
}

internal class VoiceHold(
    val mode: VoiceInputMode,
    private val initialCenterInWindow: Offset,
    private val root: LayoutCoordinates,
    val endGap: Int,
    val bottomGap: Int,
    initial: VoiceGestureGeometry,
    val reveal: Animatable<Float, AnimationVector1D>,
) {
    var geometry by mutableStateOf(initial)
    var armed by mutableStateOf(VoiceGestureTarget.NONE)
    var pendingLockInWindow = Offset.Unspecified
    var seatingLock by mutableStateOf(false)
    var trash: LayoutCoordinates? = null
    var grip: LayoutCoordinates? = null

    fun centerInWindow(direction: LayoutDirection): Offset {
        if (!root.isAttached) return initialCenterInWindow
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
    pin: VoiceDockPin?,
    dictating: Boolean,
    enabled: Boolean,
    mode: VoiceInputMode?,
    style: ComposerStyle,
    motionEnabled: Boolean,
    canSwitch: Boolean,
    onStart: (VoiceInputMode) -> Boolean,
    onFinish: (VoiceInputMode, VoiceGestureTarget?) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val direction = LocalLayoutDirection.current
    val latestMode by rememberUpdatedState(mode)
    val latestStyle by rememberUpdatedState(style)
    val latestMotion by rememberUpdatedState(motionEnabled)
    val latestSwitch by rememberUpdatedState(canSwitch)
    val latestStart by rememberUpdatedState(onStart)
    val latestFinish by rememberUpdatedState(onFinish)
    val density = LocalDensity.current

    fun commitLock(hold: VoiceHold) {
        hold.armed = VoiceGestureTarget.NONE
        hold.seatingLock = latestMotion
        host.hold = null
        latestFinish(hold.mode, VoiceGestureTarget.LOCK)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    val current = host.hold ?: pin?.hold
    if (current != null) {
        val headerHeight = host.headerHeight(density)
        val insetTop = host.windowInsets.getTop(density)
        SideEffect { host.update(current, density, direction, style, headerHeight, insetTop) }
        LaunchedEffect(current) {
            if (current.reveal.value < 1f) {
                current.reveal.animateTo(1f, MotdMotion.microFadeIn) {
                    if (host.hold === current && current.pendingLockInWindow.isSpecified) {
                        val delta = current.pendingLockInWindow - current.centerInWindow(direction)
                        if (current.geometry.target(delta, false, value) == VoiceGestureTarget.LOCK) commitLock(current)
                    }
                }
            }
        }
    }
    val positioned =
        onPlaced { host.root = it }.onGloballyPositioned {
            if (pin != null && pin.hold == null) {
                val button = host.button?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                pin.hold = host.anchor(button, if (dictating) VoiceInputMode.DICTATION else VoiceInputMode.MESSAGE, density, direction, style, pin.reveal)
            }
            (host.hold ?: pin?.hold)?.let { host.update(it, density, direction, style) }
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
            host.micContact = true
            val origin = root.localToWindow(down.position)
            val slop = viewConfiguration.touchSlop
            val slideDistance = maxOf(slop, point.y, button.size.height / 2f)
            var slide = Offset.Unspecified
            val cancelled =
                try {
                    withTimeoutOrNull(voiceRecordHoldDelay(viewConfiguration.longPressTimeoutMillis)) {
                        while (!slide.isSpecified) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: return@withTimeoutOrNull true
                            if (change.isConsumed || change.id != down.id) return@withTimeoutOrNull true
                            change.consume()
                            if (!change.pressed) return@withTimeoutOrNull true
                            val position = root.localToWindow(change.position)
                            val travel = position - origin
                            if (travel.y < -slideDistance && point.x + travel.x in 0f..button.size.width.toFloat()) slide = position
                        }
                        false
                    }
                } finally {
                    host.micContact = false
                }
            if (cancelled == true || latestMode != input || !button.isAttached || !latestStart(input)) return@awaitEachGesture
            val hold = host.anchor(button, input, this, direction, latestStyle, voiceReveal(latestMotion))
            host.hold = hold

            fun move(
                position: Offset,
                historical: Boolean = false,
            ) {
                val progress = hold.reveal.value
                val delta = position - hold.centerInWindow(direction)
                val hit = hold.geometry.target(delta, latestSwitch, progress)
                val dragged = (position - origin).getDistanceSquared() > slop * slop
                if (hit == VoiceGestureTarget.LOCK && dragged) {
                    commitLock(hold)
                    return
                }
                if (historical) return
                if (progress < 1f) {
                    hold.pendingLockInWindow = if (dragged && hold.geometry.target(delta, false) == VoiceGestureTarget.LOCK) position else Offset.Unspecified
                }
                val armed = if (hit == VoiceGestureTarget.LOCK) VoiceGestureTarget.NONE else hit
                if (armed == hold.armed) return
                hold.armed = armed
                if (armed == VoiceGestureTarget.NONE) return
                haptics.performHapticFeedback(if (armed == VoiceGestureTarget.CANCEL) HapticFeedbackType.Reject else HapticFeedbackType.LongPress)
            }

            var result: VoiceGestureTarget? = null
            try {
                if (slide.isSpecified) move(slide) else haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (host.hold !== hold) {
                        val contact = event.changes.firstOrNull { it.id == down.id } ?: break
                        contact.consume()
                        if (!contact.pressed) break
                        continue
                    }
                    if (event.changes.size != 1) {
                        event.changes.forEach { it.consume() }
                        break
                    }
                    val change = event.changes.single()
                    if (change.id != down.id || change.isConsumed) break
                    val up = change.changedToUp()
                    change.consume()
                    if (up) {
                        val delta = root.localToWindow(change.position) - hold.centerInWindow(direction)
                        val hit = hold.geometry.target(delta, latestSwitch, hold.reveal.value)
                        result = if (hold.armed == hit) hit else VoiceGestureTarget.NONE
                        break
                    }
                    if (!change.pressed) break
                    val history = change.historical
                    for (i in history.indices) {
                        move(root.localToWindow(history[i].position), historical = true)
                        if (host.hold !== hold) break
                    }
                    if (host.hold === hold) move(root.localToWindow(change.position))
                }
            } finally {
                if (host.hold === hold) {
                    hold.armed = VoiceGestureTarget.NONE
                    host.hold = null
                    latestFinish(input, result)
                }
            }
        }
    }
}

private fun Modifier.positionDock(hold: VoiceHold): Modifier =
    layout { measurable, constraints ->
        val g = hold.geometry
        val dock = measurable.measure(Constraints.fixed(g.reach + g.trailing, g.dockHeight))
        val gripX = if (layoutDirection == LayoutDirection.Ltr) g.reach else g.trailing
        layout(constraints.maxWidth, constraints.maxHeight) {
            coordinates?.windowToLocal(hold.centerInWindow(layoutDirection))?.let { center ->
                dock.place(center.x.roundToInt() - gripX, center.y.roundToInt() - g.gripY + g.dockDrop)
            }
        }
    }

@Composable
internal fun BoxScope.VoiceShoulder(
    hold: VoiceHold,
    recording: VoiceRecordingUi?,
    dictation: ComposerDictationActions?,
    held: Boolean,
    canSwitch: Boolean,
    surface: ComposerSurface,
    cursor: Color,
    motionEnabled: Boolean,
    discard: DiscardShoulder?,
) {
    val g = hold.geometry
    val colors = MaterialTheme.colorScheme
    val accent = remember(colors, surface.background) { ensureContrast(colors.primary, listOf(surface.background)) }
    val error = remember(colors, surface.background) { ensureContrast(colors.error, listOf(surface.background)) }
    val rim =
        when {
            discard != null -> null
            g.dictating -> cursor.takeIf { dictation?.listening == true && !dictation.finishing && !dictation.releasingForVoice }
            recording != null -> error
            else -> null
        }
    val phase =
        if (rim != null && motionEnabled) {
            rememberInfiniteTransition(label = "capture_rim").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(durationMillis = 2_560, easing = LinearEasing)),
                label = "capture_rim_phase",
            )
        } else {
            null
        }
    Box(Modifier.matchParentSize().positionDock(hold).then(if (g.dictating && discard == null) Modifier.testTag("chat_composer_pill") else Modifier)) {
        RaisedShoulder(
            hold,
            canSwitch,
            surface,
            accent,
            error,
            recording != null || discard?.hold?.mode == VoiceInputMode.MESSAGE,
            held,
            discard,
            rim,
            phase,
        )
    }
}

@Composable
internal fun VoiceHoldSurface(
    hold: VoiceHold,
    recording: VoiceRecordingUi?,
    dictation: ComposerDictationActions?,
    held: Boolean,
    motionEnabled: Boolean,
    surface: Color,
    ink: Color,
    motion: CaptureMotion?,
    onCancel: () -> Unit,
    onStop: () -> Unit,
    onSwitch: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val mode = hold.mode
    val finishing = dictation?.finishing == true
    val releasing = dictation?.releasingForVoice == true
    val handsFree = !held && (mode == VoiceInputMode.DICTATION || recording?.locked == true)
    val locked = handsFree && !finishing
    val closedLock = locked || releasing
    val status =
        stringResource(
            when {
                finishing -> R.string.composer_dictation_finishing
                mode == VoiceInputMode.DICTATION -> R.string.composer_dictation_listening
                locked -> R.string.voice_recording_locked_status
                else -> R.string.voice_recording
            },
        )
    val cancel = stringResource(if (mode == VoiceInputMode.MESSAGE) R.string.voice_recording_cancel else R.string.composer_dictation_cancel)
    val lock = stringResource(if (locked) R.string.voice_recording_locked else R.string.voice_recording_lock)
    val g = hold.geometry
    val grip = if (handsFree) stringResource(if (g.dictating) R.string.composer_dictation_stop else R.string.voice_recording_review) else status
    val other =
        if (onSwitch != null || releasing) {
            stringResource(if (locked && !g.dictating) R.string.voice_recording_discard_and_dictate else mode.opposite.description)
        } else {
            null
        }
    val accent = remember(colors, surface) { ensureContrast(colors.primary, listOf(surface)) }
    val error = remember(colors, surface) { ensureContrast(colors.error, listOf(surface)) }
    val stopPresses = if (locked) remember { MutableInteractionSource() } else null
    Box(
        modifier =
            modifier
                .positionDock(hold)
                .testTag(
                    when {
                        !handsFree -> "composer_voice_hold"
                        g.dictating -> "composer_dictation_panel"
                        else -> "voice_recording_panel"
                    },
                ).semantics {
                    contentDescription =
                        when (hold.armed) {
                            VoiceGestureTarget.CANCEL -> cancel
                            VoiceGestureTarget.SWITCH -> other ?: status
                            else -> status
                        }
                    liveRegion = LiveRegionMode.Polite
                },
        contentAlignment = Alignment.TopEnd,
    ) {
        if (recording != null) VoiceLiveEdge(recording, g, ink, error, motion)
        VoiceTarget(
            hold,
            VoiceGestureTarget.CANCEL,
            cancel,
            error,
            Modifier
                .offset { g.padOffset(VoiceGestureTarget.CANCEL, hold.reveal.value) }
                .onPlaced { hold.trash = it }
                .testTag("composer_voice_discard"),
            motionEnabled = motionEnabled,
            onClick = if (handsFree) onCancel else null,
        ) { tint, _ ->
            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(ComposerGlyphSize), tint = tint)
        }
        if (!finishing || releasing) {
            VoiceTarget(
                hold,
                VoiceGestureTarget.LOCK,
                lock,
                if (closedLock) error else ink,
                Modifier.offset { g.padOffset(VoiceGestureTarget.LOCK, hold.reveal.value) }.testTag("composer_voice_lock"),
                locked = closedLock,
                inactive = releasing,
                motionEnabled = motionEnabled,
            ) { tint, _ ->
                VoiceLock(hold, closedLock, motionEnabled, surface, tint)
            }
        }
        if (other != null) {
            VoiceTarget(
                hold,
                VoiceGestureTarget.SWITCH,
                other,
                accent,
                Modifier.offset { g.padOffset(VoiceGestureTarget.SWITCH, hold.reveal.value) }.testTag("composer_voice_switch"),
                inactive = releasing,
                motionEnabled = motionEnabled,
                onClick = if (locked) onSwitch else null,
            ) { tint, fill ->
                ComposerMicGlyph(mode.opposite, null, tint, badgeBackground = fill.compositeOver(surface))
            }
        }
        Box(
            Modifier
                .offset { g.padOffset(VoiceGestureTarget.NONE) }
                .size(ComposerActionSize)
                .onPlaced { hold.grip = it }
                .testTag(
                    when {
                        !handsFree -> "composer_voice_grip"
                        g.dictating -> "composer_dictation_stop"
                        else -> "voice_stop_locked"
                    },
                ).semantics {
                    if (finishing) {
                        disabled()
                        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                    } else {
                        contentDescription = grip
                    }
                }.voiceAction(if (locked) onStop else null, stopPresses)
                .captureFeedback(motionEnabled, stopPresses)
                .composerActionFace(
                    g.style,
                    when {
                        finishing -> accent.copy(alpha = 0.12f)
                        handsFree -> colors.error
                        else -> colors.primary
                    },
                ).then(if (stopPresses != null) Modifier.circularActionIndication(stopPresses, colors.onError) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (motionEnabled && !finishing && (recording != null || dictation?.listening == true)) {
                VoiceCaptureSignal(mode, if (handsFree) colors.onError else colors.onPrimary)
            }
            if (finishing) {
                val ring = Modifier.size(20.dp).clearAndSetSemantics {}
                if (motionEnabled) {
                    CircularProgressIndicator(modifier = ring, color = accent, strokeWidth = 2.dp)
                } else {
                    CircularProgressIndicator(progress = { 0.75f }, modifier = ring, color = accent, strokeWidth = 2.dp)
                }
            } else if (handsFree) {
                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(ComposerGlyphSize), tint = colors.onError)
            } else if (mode == VoiceInputMode.DICTATION || other != null) {
                ComposerMicGlyph(mode, null, colors.onPrimary, badgeBackground = colors.primary)
            } else {
                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(ComposerGlyphSize), tint = colors.onPrimary)
            }
        }
    }
}

@Composable
private fun VoiceLiveEdge(
    recording: VoiceRecordingUi,
    geometry: VoiceGestureGeometry,
    ink: Color,
    error: Color,
    motion: CaptureMotion?,
) {
    val discard = geometry.across(VoiceGestureTarget.CANCEL, 1f)
    val inner = geometry.liveEdgeInset
    val inset = geometry.inset
    val gap = discard - inner
    val width = gap - 2 * inset
    if (width <= 0) return
    val elapsed = remember(recording.elapsedMs) { formatAudioDuration(recording.elapsedMs).padStart(5, '0') }
    BasicText(
        text = elapsed,
        modifier =
            Modifier
                .layout { measurable, constraints ->
                    val text = measurable.measure(Constraints(maxWidth = width, maxHeight = 20.dp.roundToPx()))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        text.placeRelative(constraints.maxWidth - geometry.trailing - inner - (gap + text.width) / 2, geometry.gripY - 10.dp.roundToPx() - text.height / 2)
                    }
                }.testTag("composer_voice_elapsed"),
        style =
            MaterialTheme.typography.titleMedium.copy(
                color = ink,
                fontFeatureSettings = "tnum",
                textDirection = TextDirection.Ltr,
                lineHeight = TextUnit.Unspecified,
            ),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 16.sp),
    )
    val trace = rememberVoiceLevelTrace(recording.amplitudes)
    val paint: DrawScope.() -> Unit = remember(trace, error) { { with(trace) { draw(error) } } }
    Spacer(
        Modifier
            .layout { measurable, constraints ->
                val edge = measurable.measure(Constraints.fixed(width, 14.dp.roundToPx()))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    edge.placeRelative(constraints.maxWidth - geometry.trailing - discard + inset, constraints.maxHeight - edge.height)
                }
            }.testTag("composer_voice_edge")
            .discardSource(motion) { CaptureInk(it, Offset.Zero, paint) }
            .drawBehind(paint),
    )
}

internal fun Modifier.consumeCaptureTouches(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent().changes.forEach { it.consume() }
        }
    }

private fun Modifier.voiceAction(
    onClick: (() -> Unit)?,
    presses: MutableInteractionSource?,
): Modifier = if (onClick == null) this else clickable(presses, indication = null, role = Role.Button, onClick = onClick)

@Composable
private fun Modifier.captureFeedback(
    motionEnabled: Boolean,
    presses: MutableInteractionSource?,
    hold: VoiceHold? = null,
    armed: Boolean = false,
): Modifier {
    if (hold == null && (presses == null || !motionEnabled)) return this
    val scale =
        if (motionEnabled) {
            val pressed = presses?.collectIsPressedAsState()?.value == true
            animateFloatAsState(
                targetValue =
                    when {
                        pressed -> 0.88f
                        armed -> CaptureArmedScale
                        else -> 1f
                    },
                animationSpec = MotdMotion.microFadeIn,
                label = "capture_press",
            )
        } else {
            null
        }
    return graphicsLayer {
        alpha = hold?.reveal?.value ?: 1f
        scaleX = scale?.value ?: 1f
        scaleY = scaleX
    }
}

@Composable
private fun VoiceTarget(
    hold: VoiceHold,
    target: VoiceGestureTarget,
    description: String,
    ink: Color,
    modifier: Modifier,
    locked: Boolean = false,
    inactive: Boolean = false,
    motionEnabled: Boolean,
    onClick: (() -> Unit)? = null,
    content: @Composable (Color, Color) -> Unit,
) {
    val g = hold.geometry
    if (target != VoiceGestureTarget.CANCEL || g.raisedDiscard) {
        // An upper pad is neither visible nor tappable while travelling through the editor.
        val visible by remember(hold, g) { derivedStateOf { g.upperVisible(hold.reveal.value) } }
        if (!visible) return
    }
    val armed = hold.armed == target
    val presses = if (onClick != null) remember { MutableInteractionSource() } else null
    val fill =
        when {
            locked -> ink.copy(alpha = 0.13f)
            armed -> ink
            target == VoiceGestureTarget.LOCK -> ink.copy(alpha = 0.095f)
            else -> ink.copy(alpha = 0.13f)
        }
    Box(
        modifier
            .size(ComposerActionSize)
            .semantics {
                if (inactive) {
                    disabled()
                } else {
                    contentDescription = description
                    selected = armed || locked
                }
            }.voiceAction(onClick, presses)
            .captureFeedback(motionEnabled, presses, hold, armed)
            .then(if (locked || inactive) Modifier.consumeCaptureTouches() else Modifier)
            .composerActionFace(g.style, fill)
            .then(if (presses != null) Modifier.circularActionIndication(presses, ink) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (armed) bestOnColor(ink) else ink
        content(if (inactive) tint.copy(alpha = 0.54f) else tint, fill)
    }
}

@Composable
private fun VoiceLock(
    hold: VoiceHold,
    locked: Boolean,
    motionEnabled: Boolean,
    surface: Color,
    tint: Color,
) {
    val glyph = Modifier.size(ComposerGlyphSize)
    if (!motionEnabled && hold.seatingLock) SideEffect { hold.seatingLock = false }
    if (!locked || !motionEnabled || !hold.seatingLock) {
        Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, contentDescription = null, modifier = glyph, tint = tint)
        return
    }
    val frame = remember(hold) { Animatable(0f) }
    LaunchedEffect(hold) {
        try {
            frame.animateTo(12.6f, tween(MotdMotion.StandardDurationMs, easing = LinearEasing))
        } finally {
            hold.seatingLock = false
        }
    }
    val mix = remember(frame) { derivedStateOf { ((frame.value - 10f) / 2.6f).coerceIn(0f, 1f) } }
    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = glyph.graphicsLayer { alpha = mix.value }, tint = tint)
    MotionFrame(
        R.drawable.positive_lock,
        columns = 4,
        background = surface,
        accent = tint,
        modifier = Modifier.size(32.dp).graphicsLayer { alpha = 1f - mix.value },
    ) { frame.value.toInt() }
}

/** Voice pulls the leading cap in with Trash; dictation keeps the entire editor under the shoulder. */
@Composable
private fun BoxScope.RaisedShoulder(
    hold: VoiceHold,
    canSwitch: Boolean,
    surface: ComposerSurface,
    accent: Color,
    error: Color,
    recording: Boolean,
    held: Boolean,
    discard: DiscardShoulder?,
    rim: Color?,
    phase: State<Float>?,
) {
    val g = hold.geometry
    val ink = surface.ink
    val endTravel = with(LocalDensity.current) { (hold.endGap - 8.dp.toPx() - g.inset).coerceAtLeast(0f) }
    val contour = remember(g, canSwitch, endTravel) { ShoulderContour(g, canSwitch, endTravel) }
    val dock =
        if (discard == null) {
            Modifier
        } else {
            Modifier.onGloballyPositioned {
                discard.pill = it.localBoundingBoxOf(discard.host.editor, clipBounds = false)
            }
        }
    val shoulderClip =
        Modifier.drawWithCache {
            val rtl = layoutDirection == LayoutDirection.Rtl
            val pill = discard?.pill ?: Rect.Zero
            val target = if (rtl && discard != null) Rect(size.width - pill.right, pill.top, size.width - pill.left, pill.bottom) else pill
            val radius = minOf(discard?.pillRadius?.toPx() ?: g.inset.toFloat(), pill.height / 2f, pill.width / 2f)
            val outline = Stroke(if (recording) 1.5.dp.toPx() else 1.dp.toPx())
            val border =
                when {
                    recording -> error.copy(alpha = 0.60f)
                    rim != null -> rim.copy(alpha = 0.42f)
                    else -> ink.copy(alpha = 0.19f)
                }
            val grip = Offset(g.reach.toFloat(), (g.gripY - if (g.inline) 0 else g.extra).toFloat())
            val gap = 34.dp.toPx()
            val dotRadius = 1.4.dp.toPx()
            val dotSpacing = 8.dp.toPx()
            onDrawWithContent {
                scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f) {
                    val progress = discard?.reveal ?: hold.reveal.value
                    val t = discard?.fraction ?: 0f
                    contour.update(progress, t, target, radius)
                    val path = contour.path
                    if (surface.fill.alpha > 0f && (t < 1f || surface.fill.alpha == 1f)) {
                        clipPath(path) {
                            if (rtl) {
                                scale(scaleX = -1f, scaleY = 1f) { this@onDrawWithContent.drawContent() }
                            } else {
                                this@onDrawWithContent.drawContent()
                            }
                        }
                    }
                    if (rim != null || (surface.fill.alpha > 0f && t < 1f)) {
                        drawPath(path, border, alpha = 1f - t, style = outline)
                    }
                    if (!held) return@scale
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
                    val lock = Offset(-g.across(VoiceGestureTarget.LOCK, progress).toFloat(), -contour.rise)
                    lane(VoiceGestureTarget.LOCK, lock, lock.getDistance(), ink)
                    if (canSwitch && g.upperVisible(progress)) {
                        val vector = Offset(-contour.diagonal, -contour.rise)
                        lane(VoiceGestureTarget.SWITCH, vector, vector.getDistance(), accent)
                    }
                }
            }
        }
    Spacer(
        Modifier
            .matchParentSize()
            .then(dock)
            .then(shoulderClip)
            .layout { measurable, constraints ->
                val pill = discard?.pill ?: Rect.Zero
                val overhang = (hold.endGap - 8.dp.roundToPx() - g.trailing).coerceAtLeast(0)
                val left = minOf(pill.left.roundToInt(), if (layoutDirection == LayoutDirection.Rtl) -overhang else 0)
                val top = minOf(pill.top.roundToInt(), 0)
                val right = maxOf(pill.right.roundToInt(), constraints.maxWidth + if (layoutDirection == LayoutDirection.Ltr) overhang else 0)
                val bottom = maxOf(pill.bottom.roundToInt(), constraints.maxHeight)
                val backing = measurable.measure(Constraints.fixed(right - left, bottom - top))
                layout(constraints.maxWidth, constraints.maxHeight) { backing.place(left, top) }
            }.then(
                if (discard != null && surface.fill.alpha == 1f) Modifier.graphicsLayer { alpha = discard.shellAlpha } else Modifier,
            ).effectSurface(EffectSurface.INPUT_BAR, surface.tint),
    )
    if (phase != null && rim != null) {
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer()
                .drawWithCache {
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val reach = minOf(size.width * 0.26f, 64.dp.toPx())
                    val depth = 22.dp.toPx()
                    val perimeter = PathMeasure()
                    var measured = -1
                    var length = 0f
                    val point = FloatArray(2)
                    val tangent = FloatArray(2)
                    val crest = lerp(rim, bestOnColor(surface.background), if (recording) 0.42f else 0.72f)
                    val gradient =
                        RadialGradient(
                            0f,
                            0f,
                            1f,
                            intArrayOf(crest.toArgb(), rim.toArgb(), rim.copy(alpha = 0f).toArgb()),
                            floatArrayOf(0f, 0.28f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    val matrix = Matrix()
                    val brush = ShaderBrush(gradient)
                    val glow = Stroke(3.5.dp.toPx())
                    val glint = Stroke(1.5.dp.toPx())
                    onDrawBehind {
                        contour.update(hold.reveal.value)
                        if (measured != contour.revision) {
                            perimeter.setPath(contour.path.asAndroidPath(), true)
                            length = perimeter.length
                            measured = contour.revision
                        }
                        if (reach > 0f && perimeter.getPosTan(length * phase.value, point, tangent)) {
                            matrix.setSinCos(tangent[1], tangent[0])
                            matrix.preScale(reach, depth)
                            matrix.postTranslate(point[0], point[1])
                            gradient.setLocalMatrix(matrix)
                            scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f) {
                                drawPath(contour.path, brush, alpha = 0.28f, style = glow)
                                drawPath(contour.path, brush, alpha = 0.92f, style = glint)
                            }
                        }
                    }
                },
        )
    }
}

private class ShoulderContour(
    private val g: VoiceGestureGeometry,
    canSwitch: Boolean,
    private val endTravel: Float,
) {
    val path = Path()
    val diagonal = if (canSwitch) g.across(VoiceGestureTarget.SWITCH, 1f).toFloat() else 0f
    var revision = 0
        private set
    var rise = 0f
        private set
    private var lastProgress = Float.NaN
    private var lastFraction = Float.NaN
    private var lastPill = Rect.Zero
    private var lastRadius = 0f

    fun update(
        progress: Float,
        t: Float = 0f,
        pill: Rect = Rect.Zero,
        radius: Float = 0f,
    ) {
        if (progress == lastProgress && t == lastFraction && pill == lastPill && radius == lastRadius) return
        lastProgress = progress
        lastFraction = t
        lastPill = pill
        lastRadius = radius
        revision++

        val x = g.reach.toFloat()
        val y = g.gripY.toFloat()
        val inset = g.inset.toFloat()
        val r = lerp(inset, radius, t)
        val baseline = lerp(y - inset - g.extra, pill.top, t)
        val bottom = lerp(y + inset, pill.bottom, t)
        rise = if (g.inline) 0f else (g.up(VoiceGestureTarget.LOCK, progress) - g.extra) * (1f - t)
        val cap = if (g.dictating) 0f else x - g.across(VoiceGestureTarget.CANCEL, progress) - inset
        val left = lerp(cap, pill.left, t)
        val top = baseline - rise
        val endLock = -g.across(VoiceGestureTarget.LOCK, progress).coerceAtMost(0)
        val right = lerp(x + maxOf(inset, endLock + g.diameter / 2f) + endTravel * (1f - progress), pill.right, t)
        val shoulder = x - diagonal - inset
        val start =
            if (g.inline || g.raisedDiscard || shoulder - cap < inset) {
                left
            } else {
                lerp(shoulder, (pill.right - radius).coerceAtMost(shoulder).coerceAtLeast(pill.left + radius), t)
            }
        val join = minOf(r, rise / 2, (start - left - r).coerceAtLeast(0f))
        val corner = minOf(r, rise - join)
        path.reset()
        path.moveTo(left + r, bottom)
        path.arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
        if (start == left) {
            path.arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
        } else {
            path.arcTo(Rect(left, baseline, left + 2 * r, baseline + 2 * r), 180f, 90f, false)
            path.lineTo(start - join, baseline)
            path.quadraticTo(start, baseline, start, baseline - join)
            path.lineTo(start, top + corner)
            path.quadraticTo(start, top, start + corner, top)
        }
        path.lineTo(right - r, top)
        path.arcTo(Rect(right - 2 * r, top, right, top + 2 * r), -90f, 90f, false)
        path.lineTo(right, bottom - r)
        path.arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
        path.close()
    }
}
