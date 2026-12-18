package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.formatAudioDuration
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.rememberVoiceLevelTrace
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.bestOnColor
import io.github.trevarj.motd.ui.theme.ensureContrast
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

/** Pixels from the real mic toward start and up. Layout and hit testing use the same path. */
internal class VoiceGestureGeometry(
    density: Density,
    direction: LayoutDirection,
    val span: Int,
    val topSpace: Int,
    val style: ComposerStyle = ComposerStyle.COMFORTABLE,
    val editorHeight: Int = 0,
    val toolsCenter: Int? = null,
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
    val reach = span - with(density) { 8.dp.roundToPx() }
    val dictating = editorHeight > 0
    val raisedDiscard = dictating && toolsCenter == null
    val extra = (editorHeight - 2 * inset).coerceAtLeast(0)
    private val discard =
        if (dictating) {
            if (toolsCenter != null) span - toolsCenter else reach - inset
        } else {
            with(density) { (reach - inset).coerceIn(diameter, 160.dp.roundToPx()) }
        }
    private val lift =
        with(density) {
            if (dictating) DictationRise.roundToPx() else (topSpace - inset).coerceIn(56.dp.roundToPx(), 94.dp.roundToPx())
        }
    val diagonal = minOf(lift, (discard - if (raisedDiscard) diameter else inset).coerceAtLeast(diameter))
    val switchFits = !raisedDiscard || discard >= 2 * diameter
    val gripY = lift + extra + inset

    fun discardAt(progress: Float): Int = if (dictating) discard else discard + ((reach - inset - discard) * (1f - progress)).roundToInt()

    fun liftAt(progress: Float): Int = extra + (lift * progress).roundToInt()

    fun upperVisible(progress: Float): Boolean = liftAt(progress) - extra >= diameter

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
        val rise = liftAt(progress)
        return when {
            !raisedDiscard && inside(across - discardAt(progress), up) -> VoiceGestureTarget.CANCEL
            !upperVisible(progress) -> VoiceGestureTarget.NONE
            raisedDiscard && inside(across - discard, up - rise) -> VoiceGestureTarget.CANCEL
            inside(across, up - rise) -> VoiceGestureTarget.LOCK
            canSwitch && switchFits && inside(across - diagonal, up - rise) -> VoiceGestureTarget.SWITCH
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
    var micContact by mutableStateOf(false)
    var hold by mutableStateOf<VoiceHold?>(null)

    fun anchor(
        button: LayoutCoordinates,
        input: VoiceInputMode,
        density: Density,
        direction: LayoutDirection,
        style: ComposerStyle,
        motionEnabled: Boolean,
    ): VoiceHold {
        val local = root.localPositionOf(button, Offset(button.size.width / 2f, button.size.height / 2f))
        val center = root.localToWindow(local)
        val span = (if (direction == LayoutDirection.Ltr) local.x else root.size.width - local.x).roundToInt()
        val isDictation = input == VoiceInputMode.DICTATION
        val toolsCenter =
            if (isDictation) {
                tools?.takeIf { it.isAttached }?.let {
                    val x = root.localPositionOf(it, Offset(it.size.width / 2f, 0f)).x
                    (if (direction == LayoutDirection.Ltr) x else root.size.width - x).roundToInt()
                }
            } else {
                null
            }
        val geometry = VoiceGestureGeometry(density, direction, span, center.y.roundToInt(), style, if (isDictation) editor.size.height else 0, toolsCenter)
        return VoiceHold(input, center, root, root.size.width - span, root.size.height - local.y.roundToInt(), geometry, motionEnabled)
    }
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
    var geometry by mutableStateOf(initial)
    val reveal = Animatable(if (motionEnabled) 0f else 1f)
    var armed by mutableStateOf(VoiceGestureTarget.NONE)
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
    pin: MutableState<VoiceHold?>?,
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
    val placed = onPlaced { host.root = it }
    val positioned =
        placed.onGloballyPositioned {
            if (pin != null && pin.value == null) {
                val button = host.button?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                pin.value = host.anchor(button, if (dictating) VoiceInputMode.DICTATION else VoiceInputMode.MESSAGE, density, direction, style, motionEnabled)
            }
            val hold = host.hold ?: pin?.value ?: return@onGloballyPositioned
            val g = hold.geometry
            val span = host.root.size.width - hold.endGap
            val top = hold.centerInWindow(direction).y.roundToInt()
            val editorHeight = if (g.dictating) host.editor.size.height else 0
            if (span != g.span || top != g.topSpace || g.editorHeight != editorHeight) {
                hold.geometry = VoiceGestureGeometry(density, direction, span, top, g.style, editorHeight, g.toolsCenter)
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
            host.micContact = true
            val endedBeforeHold =
                try {
                    withTimeoutOrNull<Unit>(voiceRecordHoldDelay(viewConfiguration.longPressTimeoutMillis)) {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: return@withTimeoutOrNull
                            if (change.isConsumed || change.id != down.id) return@withTimeoutOrNull
                            val up = change.changedToUp()
                            change.consume()
                            if (up) return@withTimeoutOrNull
                        }
                    }
                } finally {
                    host.micContact = false
                }
            if (endedBeforeHold != null || latestMode != input || !button.isAttached || !latestStart(input)) return@awaitEachGesture
            val hold = host.anchor(button, input, this, direction, latestStyle, latestMotion)
            host.hold = hold
            // Only a validated up is a release. Cancellation still cleans up the recorder,
            // but must not look like the user deliberately dropped it on Trash.
            var result: VoiceGestureTarget? = null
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
                    if (host.hold !== hold) {
                        change.consume()
                        break
                    }
                    val delta = root.localToWindow(change.position) - hold.centerInWindow(direction)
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
                }
            } finally {
                if (host.hold === hold) {
                    hold.seatingLock = result == VoiceGestureTarget.LOCK && latestMotion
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
        val dock = measurable.measure(Constraints.fixed(g.reach + g.inset, g.gripY + g.inset))
        val gripX = if (layoutDirection == LayoutDirection.Ltr) g.reach else g.inset
        layout(constraints.maxWidth, constraints.maxHeight) {
            coordinates?.windowToLocal(hold.centerInWindow(layoutDirection))?.let { center ->
                dock.place(center.x.roundToInt() - gripX, center.y.roundToInt() - g.gripY)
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
    surface: Color,
    ink: Color,
    cursor: Color,
    motionEnabled: Boolean,
) {
    val g = hold.geometry
    val colors = MaterialTheme.colorScheme
    val accent = remember(colors, surface) { ensureContrast(colors.primary, listOf(surface)) }
    val error = remember(colors, surface) { ensureContrast(colors.error, listOf(surface)) }
    Box(Modifier.matchParentSize().positionDock(hold).then(if (g.dictating) Modifier.testTag("chat_composer_pill") else Modifier)) {
        RaisedShoulder(hold, canSwitch, surface, accent, error, ink, recording != null, held)
        if (g.dictating && dictation?.finishing != true) {
            val radius = with(LocalDensity.current) { g.inset.toDp() }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(with(LocalDensity.current) { (2 * g.inset + g.extra).toDp() })
                    .clip(RoundedCornerShape(radius)),
            ) {
                DictationRim(radius, cursor, surface, motionEnabled)
            }
        }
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
    val handsFree = !held && (mode == VoiceInputMode.DICTATION || recording?.locked == true)
    val locked = handsFree && !finishing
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
        if (onSwitch != null) {
            stringResource(if (locked && !g.dictating) R.string.voice_recording_discard_and_dictate else mode.opposite.description)
        } else {
            null
        }
    val accent = remember(colors, surface) { ensureContrast(colors.primary, listOf(surface)) }
    val error = remember(colors, surface) { ensureContrast(colors.error, listOf(surface)) }
    val stopPresses = if (locked) remember { MutableInteractionSource() } else null
    LaunchedEffect(hold) {
        if (hold.reveal.value < 1f) hold.reveal.animateTo(1f, MotdMotion.microFadeIn)
    }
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
                            VoiceGestureTarget.LOCK -> lock
                            VoiceGestureTarget.SWITCH -> other ?: status
                            VoiceGestureTarget.NONE -> status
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
                .offset {
                    val progress = hold.reveal.value
                    g.padOffset(g.discardAt(progress), if (g.raisedDiscard) g.liftAt(progress) else 0)
                }.onPlaced { hold.trash = it }
                .testTag("composer_voice_discard"),
            motionEnabled = motionEnabled,
            onClick = if (handsFree) onCancel else null,
        ) { tint, _ ->
            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(ComposerGlyphSize), tint = tint)
        }
        if (!finishing) {
            VoiceTarget(
                hold,
                VoiceGestureTarget.LOCK,
                lock,
                if (locked || hold.armed == VoiceGestureTarget.LOCK) error else ink,
                Modifier.offset { g.padOffset(0, g.liftAt(hold.reveal.value)) }.testTag("composer_voice_lock"),
                locked = locked,
                motionEnabled = motionEnabled,
            ) { tint, _ ->
                VoiceLock(hold, locked, motionEnabled, surface, tint)
            }
        }
        if (other != null) {
            VoiceTarget(
                hold,
                VoiceGestureTarget.SWITCH,
                other,
                accent,
                Modifier.offset { g.padOffset(g.diagonal, g.liftAt(hold.reveal.value)) }.testTag("composer_voice_switch"),
                motionEnabled = motionEnabled,
                onClick = if (locked) onSwitch else null,
            ) { tint, fill ->
                ComposerMicGlyph(mode.opposite, null, tint, badgeBackground = fill.compositeOver(surface))
            }
        }
        Box(
            Modifier
                .offset { g.padOffset(0, 0) }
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
    val gap = geometry.discardAt(1f)
    val inset = geometry.inset
    val width = (gap - 2 * inset).coerceAtLeast(0)
    val elapsed = remember(recording.elapsedMs) { formatAudioDuration(recording.elapsedMs).padStart(5, '0') }
    BasicText(
        text = elapsed,
        modifier =
            Modifier
                .layout { measurable, constraints ->
                    val text = measurable.measure(Constraints(maxWidth = width, maxHeight = 20.dp.roundToPx()))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        text.placeRelative(constraints.maxWidth - inset - (gap + text.width) / 2, geometry.gripY - 10.dp.roundToPx() - text.height / 2)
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
                    edge.placeRelative(constraints.maxWidth - gap, constraints.maxHeight - edge.height)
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
                        armed -> 1.08f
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
    val armedLock = armed && target == VoiceGestureTarget.LOCK
    val presses = if (onClick != null) remember { MutableInteractionSource() } else null
    val fill =
        when {
            locked || armedLock -> ink.copy(alpha = 0.13f)
            armed -> ink
            target == VoiceGestureTarget.LOCK -> ink.copy(alpha = 0.095f)
            else -> ink.copy(alpha = 0.13f)
        }
    Box(
        modifier
            .size(ComposerActionSize)
            .semantics {
                contentDescription = description
                selected = armed || locked
            }.voiceAction(onClick, presses)
            .captureFeedback(motionEnabled, presses, hold, armed)
            .then(if (locked) Modifier.consumeCaptureTouches() else Modifier)
            .then(
                if (armedLock) {
                    Modifier.drawBehind { drawCircle(ink, 21.dp.toPx(), style = Stroke(1.3.dp.toPx())) }
                } else {
                    Modifier
                },
            ).composerActionFace(g.style, fill)
            .then(if (presses != null) Modifier.circularActionIndication(presses, ink) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        content(if (armed && !armedLock) bestOnColor(ink) else ink, fill)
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
    surface: Color,
    accent: Color,
    error: Color,
    ink: Color,
    recording: Boolean,
    held: Boolean,
) {
    val g = hold.geometry
    Spacer(
        Modifier.matchParentSize().drawWithCache {
            val x = g.reach.toFloat()
            val y = g.gripY.toFloat()
            val r = g.inset.toFloat()
            val baseline = y - r - g.extra
            val bottom = y + r
            val outline = Stroke(if (recording) 1.5.dp.toPx() else 1.dp.toPx())
            val border = if (recording) error.copy(alpha = 0.60f) else ink.copy(alpha = 0.19f)
            val path = Path()
            val grip = Offset(x, y - g.extra)
            val diagonal = if (canSwitch) g.diagonal.toFloat() else 0f
            val endTravel = (hold.endGap - 8.dp.toPx() - r).coerceAtLeast(0f)
            val gap = 34.dp.toPx()
            val dotRadius = 1.4.dp.toPx()
            val dotSpacing = 8.dp.toPx()
            onDrawBehind {
                scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
                    val progress = hold.reveal.value
                    val rise = (g.liftAt(progress) - g.extra).toFloat()
                    val left = if (g.dictating) 0f else x - g.discardAt(progress) - r
                    val top = baseline - rise
                    val right = x + r + endTravel * (1f - progress)
                    val shoulder = x - diagonal - r
                    val start = if (g.raisedDiscard || shoulder - left < r) left else shoulder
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
                    path.lineTo(right, y)
                    path.arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
                    path.close()
                    drawPath(path, surface)
                    drawPath(path, border, style = outline)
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
                    lane(VoiceGestureTarget.LOCK, Offset(0f, -rise), rise, ink)
                    if (canSwitch && rise >= g.diameter) {
                        val vector = Offset(-diagonal, -rise)
                        lane(VoiceGestureTarget.SWITCH, vector, vector.getDistance(), accent)
                    }
                }
            }
        },
    )
}
