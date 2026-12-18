package io.github.trevarj.motd.ui.chat

import android.os.SystemClock
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.sync.SemanticIdentity
import io.github.trevarj.motd.ui.theme.LocalComfortableBubbleColors
import io.github.trevarj.motd.ui.theme.LocalSpacing
import io.github.trevarj.motd.ui.theme.ensureContrast
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ClaimWindowMs = 500L
private const val StartScale = 0.84f
private const val HandoffFrames = 12
private val TravelSpec = tween<Float>(195, easing = LinearEasing)
internal val LocalSendTravel = staticCompositionLocalOf<SendTravel?> { null }
private val LocalOverlay = staticCompositionLocalOf<State<SharedTransitionScope?>?> { null }

@Stable
internal class SendTravel {
    var fieldBounds: Rect = Rect.Zero
    internal var viewport: LayoutCoordinates? = null
    private var current: SendTravelTicket? = null
    private var fieldOverlap by mutableStateOf<State<Boolean>?>(null)

    val coversField: Boolean get() = fieldOverlap?.value == true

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
private fun Modifier.handoffLight(frame: () -> Int): Modifier {
    val atlas = ImageBitmap.imageResource(R.drawable.send_handoff)
    val tile = IntSize(atlas.width / 4, atlas.height / 3)
    val scheme = MaterialTheme.colorScheme
    val spacing = LocalSpacing.current
    val fill = if (spacing.twoLine || spacing.compact) scheme.background else LocalComfortableBubbleColors.current.sent ?: scheme.primaryContainer
    val tint = remember(scheme.primary, fill) { ColorFilter.tint(ensureContrast(scheme.primary, listOf(fill), 3.0)) }
    return drawWithContent {
        drawContent()
        val index = frame()
        if (index !in 1 until HandoffFrames - 1) return@drawWithContent
        val width = minOf((size.width * 0.72f).roundToInt(), 84.dp.roundToPx())
        val height = minOf(size.height.roundToInt(), 6.dp.roundToPx())
        scale(if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f) {
            drawImage(
                image = atlas,
                srcOffset = IntOffset(index % 4 * tile.width, index / 4 * tile.height),
                srcSize = tile,
                dstOffset = IntOffset(((size.width - width) / 2f).roundToInt(), 0),
                dstSize = IntSize(width, height),
                colorFilter = tint,
            )
        }
    }
}

@Composable
internal fun Modifier.travelModifier(
    ticket: SendTravelTicket,
    messageId: Long,
): Modifier {
    val overlay = LocalOverlay.current?.value ?: return this
    if (ticket.finished) return this
    val scope = rememberCoroutineScope()
    val durationScale = scope.coroutineContext[MotionDurationScale]
    val progress = remember(ticket, messageId) { Animatable(0f) }
    var delta by remember(ticket, messageId) { mutableStateOf(Offset.Unspecified) }
    DisposableEffect(ticket, messageId) {
        onDispose {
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
        placement.renderInSharedTransitionScopeOverlay(renderInOverlay = active).then(
            Modifier
                .graphicsLayer {
                    val fraction = if (active()) travelFraction(progress.value) else 0f
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    translationX = if (fraction == 0f) 0f else delta.x * fraction
                    translationY = if (fraction == 0f) 0f else delta.y * fraction
                    scaleX = travelScale(fraction)
                    scaleY = scaleX
                }.handoffLight { if (active()) (progress.value * HandoffFrames).toInt() else 0 },
        )
    }
}
