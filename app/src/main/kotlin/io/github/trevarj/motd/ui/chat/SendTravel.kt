package io.github.trevarj.motd.ui.chat

import android.os.SystemClock
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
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
private val TravelSpec = tween<Float>(195, easing = LinearOutSlowInEasing)
internal val LocalSendTravel = staticCompositionLocalOf<SendTravel?> { null }
private val LocalOverlay = staticCompositionLocalOf<State<SharedTransitionScope?>?> { null }

@Stable
internal class SendTravel {
    private var placedField by mutableStateOf(Rect.Zero)
    var fieldBounds: Rect
        get() = placedField
        set(value) {
            if (value == placedField) return
            sourceLine?.let { line ->
                val source = checkNotNull(current).source
                val rtl = line.layoutInput.layoutDirection == LayoutDirection.Rtl
                val anchored = if (rtl) source.right == value.right else source.left == value.left
                val ink = if (rtl) line.size.width - line.getLineLeft(0) else line.getLineRight(0)
                val padding = (source.width - line.layoutInput.constraints.maxWidth).coerceAtLeast(0f)
                if (!anchored || source.top != value.top || source.bottom != value.bottom || ink + padding > value.width) {
                    sourceLine = null
                }
            }
            placedField = value
        }
    var sourceLine by mutableStateOf<TextLayoutResult?>(null)
        private set
    internal var viewport: LayoutCoordinates? = null
    var replyHeightPx by mutableIntStateOf(0)
    private var current by mutableStateOf<SendTravelTicket?>(null)

    val coversField: Boolean get() = current?.flight?.overlap?.value == true
    val releasingReply: Boolean get() = current?.let { it.replyHeightPx > 0 && !it.finished && it.fresh() } == true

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

    // The list reserves the full durable row immediately. While the real bubble is in the
    // overlay, move only the history ink by the net change from banner to row, not first down
    // with the shrinking banner and then up by a whole row. Never change scroll or read anchors.
    fun Modifier.timelineMotion(listState: LazyListState): Modifier =
        drawWithContent {
            val ticket = current
            val shift =
                if (ticket != null && ticket.replyHeightPx > 0 && !ticket.finished) {
                    val flight = ticket.flight
                    if (flight != null && flight.active()) {
                        val head = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                        if (head?.key == flight.messageId) {
                            replyHeightPx + (head.size - ticket.replyHeightPx) * flight.remaining.value
                        } else {
                            0f
                        }
                    } else if (sourceLine != null && ticket.canTravel()) {
                        (replyHeightPx - ticket.replyHeightPx).toFloat()
                    } else {
                        0f
                    }
                } else {
                    0f
                }
            if (shift == 0f) drawContent() else translate(top = shift) { this@drawWithContent.drawContent() }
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
    val replyHeightPx = owner.replyHeightPx
    var flight by mutableStateOf<Flight?>(null)

    class Flight(
        val messageId: Long,
        val remaining: State<Float>,
        val active: () -> Boolean,
        val overlap: State<Boolean>,
    )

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
    val remaining = remember(ticket, messageId) { Animatable(1f) }
    val replyFlight = ticket.replyHeightPx > 0
    var delta by remember(ticket, messageId) { mutableStateOf(Offset.Unspecified) }
    DisposableEffect(ticket, messageId) {
        onDispose {
            ticket.owner.releaseLine(ticket)
            ticket.finished = true
            ticket.flight = null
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
                            // A quote can be taller than the space below the field's center.
                            // Lift the departure just enough to keep its bottom above the IME.
                            val top = minOf(field.bottom - (ticket.source.height + height) / 2f, viewport.bottom - height)
                            val sourceY = top + height / 2f
                            val visibleBottom = minOf(viewport.bottom, field.top)
                            val visibleTop = viewport.top + ticket.readTopHostHeightPx()
                            if (row.width == 0 || row.height == 0 || base.y < visibleTop || base.y + row.height > visibleBottom ||
                                top < visibleTop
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
                                val banner = if (replyFlight) ticket.owner.replyHeightPx else 0
                                delta = Offset(left - base.x, sourceY - base.y - row.height / 2f - banner)
                                val overlap =
                                    derivedStateOf {
                                        active() && coords.isAttached &&
                                            overlapsField(
                                                ticket.owner.fieldBounds,
                                                coords.positionInWindow() + Offset(0f, if (replyFlight) ticket.owner.replyHeightPx.toFloat() else 0f),
                                                size,
                                                delta,
                                                remaining.value,
                                            )
                                    }
                                ticket.flight = SendTravelTicket.Flight(messageId, remaining.asState(), active, overlap)
                                scope.launch {
                                    try {
                                        remaining.animateTo(0f, TravelSpec)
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
                val fraction = if (active()) remaining.value else 0f
                transformOrigin = TransformOrigin(0f, 0.5f)
                translationX = if (fraction == 0f) 0f else delta.x * fraction
                translationY = if (fraction == 0f) 0f else delta.y * fraction + if (replyFlight) ticket.owner.replyHeightPx else 0
                scaleX = travelScale(fraction)
                scaleY = scaleX
            }
    }
}
