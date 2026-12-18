package io.github.trevarj.motd.ui.chat

import android.os.SystemClock
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.trevarj.motd.data.sync.SemanticIdentity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ClaimWindowMs = 500L
private const val SourceLineMs = 240L
private const val StartScale = 0.84f
private val TravelSpec = tween<Float>(195, easing = LinearEasing)
internal val LocalSendTravel = staticCompositionLocalOf<SendTravel?> { null }
private val LocalOverlay = staticCompositionLocalOf<State<SharedTransitionScope?>?> { null }

@Stable
internal class SendTravel {
    var fieldBounds: Rect = Rect.Zero
        set(value) {
            if (value != field) sourceLine = null
            field = value
        }
    var sourceLine by mutableStateOf<TextLayoutResult?>(null)
        private set
    internal var viewport: LayoutCoordinates? = null
    private var current: SendTravelTicket? = null
    private var fieldOverlap by mutableStateOf<State<Boolean>?>(null)

    val coversField: Boolean get() = fieldOverlap?.value == true

    fun submitLine(
        line: TextLayoutResult,
        submit: () -> Unit,
    ) {
        val previous = current
        submit()
        val ticket = current ?: return
        if (ticket !== previous && !ticket.finished && ticket.source == fieldBounds && ticket.lineTimeLeft() > 0 &&
            line.size.width <= fieldBounds.width && line.size.height <= fieldBounds.height
        ) {
            sourceLine = line
        }
    }

    @Composable
    fun SourceLineLifetime(eligible: Boolean) {
        if (sourceLine == null) return
        val ticket = checkNotNull(current)
        if (!eligible || ticket.finished || !ticket.canTravel()) {
            SideEffect { releaseLine(ticket) }
            return
        }
        LaunchedEffect(ticket) {
            delay(ticket.lineTimeLeft())
            releaseLine(ticket)
        }
    }

    fun releaseLine(ticket: SendTravelTicket? = current) {
        if (ticket === current) sourceLine = null
    }

    internal fun trackFieldOverlap(
        ticket: SendTravelTicket,
        overlap: State<Boolean>?,
    ) {
        if (current === ticket) fieldOverlap = overlap
    }

    fun arm(
        label: String,
        readTopHostHeightPx: () -> Int,
        canTravel: () -> Boolean,
    ) {
        clear()
        current =
            SendTravelTicket(SemanticIdentity.pendingKey(label), fieldBounds, this, readTopHostHeightPx, canTravel).also {
                it.finished = fieldBounds.isEmpty || !canTravel()
            }
    }

    // Keep an expired match identifiable so the caller doesn't start its ordinary entry animation.
    fun ticketFor(dedupKey: String?): SendTravelTicket? = current?.takeIf { it.key == dedupKey }

    internal fun clear() {
        sourceLine = null
        current?.finished = true
        current = null
        fieldOverlap = null
    }
}

internal class SendTravelTicket(
    val key: String,
    val source: Rect,
    val owner: SendTravel,
    val readTopHostHeightPx: () -> Int,
    val canTravel: () -> Boolean,
) {
    private val armedAt = SystemClock.uptimeMillis()
    var claimedSize: IntSize? = null
    var finished by mutableStateOf(false)

    fun fresh() = SystemClock.uptimeMillis() - armedAt <= ClaimWindowMs

    fun lineTimeLeft() = armedAt + SourceLineMs - SystemClock.uptimeMillis()
}

@Composable
internal fun SendTravelHost(
    owner: SendTravel?,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    if (owner == null) {
        Box(modifier, content = content)
        return
    }
    DisposableEffect(owner) {
        onDispose {
            owner.viewport = null
            owner.clear()
        }
    }
    val scope = remember { mutableStateOf<SharedTransitionScope?>(null) }
    Box(modifier.onPlaced { owner.viewport = it }) {
        val overlayModifier = Modifier.matchParentSize().zIndex(1f)
        SharedTransitionScope { overlay ->
            SideEffect { scope.value = this }
            Box(overlayModifier.then(overlay))
        }
        CompositionLocalProvider(LocalSendTravel provides owner, LocalOverlay provides scope) {
            content()
        }
    }
}

private fun travelFraction(progress: Float): Float = 1f - LinearOutSlowInEasing.transform(progress)

private fun travelScale(fraction: Float): Float = 1f - (1f - StartScale) * fraction

private fun overlapsField(
    field: Rect,
    origin: Offset,
    size: IntSize,
    delta: Offset,
    fraction: Float,
): Boolean {
    val scale = travelScale(fraction)
    val left = origin.x + delta.x * fraction
    val top = origin.y + delta.y * fraction + size.height * (1f - scale) / 2f
    return left < field.right && left + size.width * scale > field.left && top < field.bottom && top + size.height * scale > field.top
}

@Composable
internal fun Modifier.travelModifier(
    ticket: SendTravelTicket,
    messageId: Long,
): Modifier {
    if (ticket.finished) return this
    val overlay = LocalOverlay.current?.value
    if (overlay == null) {
        SideEffect { ticket.owner.releaseLine(ticket) }
        return this
    }
    val scope = rememberCoroutineScope()
    val durationScale = scope.coroutineContext[MotionDurationScale]
    val progress = remember(ticket, messageId) { Animatable(0f) }
    var delta by remember(ticket, messageId) { mutableStateOf(Offset.Unspecified) }
    DisposableEffect(ticket, messageId) {
        onDispose {
            ticket.owner.releaseLine(ticket)
            ticket.finished = true
            ticket.owner.trackFieldOverlap(ticket, null)
        }
    }

    // Both the overlay and layer must drop the transform if interaction takes over. Latch it
    // without publishing snapshot state from a layer callback; the running tween cleans up.
    val active =
        remember(ticket, messageId) {
            var lost = false
            {
                if (!lost && !ticket.finished && delta != Offset.Unspecified) {
                    lost = !ticket.canTravel() || durationScale?.scaleFactor == 0f
                    !lost
                } else {
                    false
                }
            }
        }
    return with(overlay) {
        val placement =
            this@travelModifier.layout { measurable, constraints ->
                val row = measurable.measure(constraints)
                layout(row.width, row.height) {
                    val size = IntSize(row.width, row.height)
                    if (!isLookingAhead && !ticket.finished && ticket.claimedSize == null) {
                        ticket.owner.releaseLine(ticket)
                        ticket.claimedSize = size
                        val coords = coordinates
                        val viewport =
                            ticket.owner.viewport
                                ?.takeIf { it.isAttached }
                                ?.boundsInWindow()
                        if (coords == null || viewport == null || !ticket.fresh() || !ticket.canTravel() || durationScale?.scaleFactor == 0f) {
                            ticket.finished = true
                        } else {
                            val base = coords.positionInWindow()
                            val height = row.height * StartScale
                            // The IME can move before the durable row arrives. Keep the submitted
                            // field's height even if clearing a multiline draft shrank the editor.
                            val field = ticket.owner.fieldBounds
                            val sourceY = field.bottom - ticket.source.height / 2f
                            val top = sourceY - height / 2f
                            val visibleBottom = minOf(viewport.bottom, field.top)
                            val visibleTop = viewport.top + ticket.readTopHostHeightPx()
                            if (row.width == 0 || row.height == 0 || base.y < visibleTop || base.y + row.height > visibleBottom ||
                                top < visibleTop || top + height > viewport.bottom
                            ) {
                                ticket.finished = true
                            } else {
                                val width = row.width * StartScale
                                val inset = minOf(12.dp.toPx(), ticket.source.width / 2f)
                                val start =
                                    if (layoutDirection == LayoutDirection.Ltr) ticket.source.left + inset else ticket.source.right - inset - width
                                val minLeft = maxOf(viewport.left, minOf(ticket.source.left, base.x))
                                val maxRight = minOf(viewport.right, maxOf(ticket.source.right, base.x + row.width))
                                val left = start.coerceIn(minLeft, maxOf(minLeft, maxRight - width))
                                delta = Offset(left - base.x, sourceY - base.y - row.height / 2f)
                                ticket.owner.trackFieldOverlap(
                                    ticket,
                                    derivedStateOf {
                                        active() && coords.isAttached &&
                                            overlapsField(ticket.owner.fieldBounds, coords.positionInWindow(), size, delta, travelFraction(progress.value))
                                    },
                                )
                                scope.launch {
                                    try {
                                        progress.animateTo(1f, TravelSpec)
                                    } finally {
                                        ticket.finished = true
                                    }
                                }
                            }
                        }
                    } else if (!isLookingAhead && !ticket.finished && ticket.claimedSize != size) {
                        ticket.finished = true
                    }
                    row.place(0, 0)
                }
            }
        placement
            .renderInSharedTransitionScopeOverlay(renderInOverlay = active)
            .graphicsLayer {
                val fraction = if (active()) travelFraction(progress.value) else 0f
                transformOrigin = TransformOrigin(0f, 0.5f)
                translationX = if (fraction == 0f) 0f else delta.x * fraction
                translationY = if (fraction == 0f) 0f else delta.y * fraction
                scaleX = travelScale(fraction)
                scaleY = scaleX
            }
    }
}
