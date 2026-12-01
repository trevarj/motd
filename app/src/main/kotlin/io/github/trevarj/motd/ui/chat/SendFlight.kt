package io.github.trevarj.motd.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.util.fastFirstOrNull
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.components.MessageBubble
import io.github.trevarj.motd.ui.components.ReplyPreviewData
import io.github.trevarj.motd.ui.components.rememberMessageTimeFormatter
import kotlin.math.max
import kotlin.math.min

/*
 * The real outgoing bubble rises from the composer into its slot. Its body starts at the pinned
 * draft-text origin while its own surface and metadata grow in, then the same renderer lands.
 * Reply, compact and two-line layouts keep the ordinary bubble flight.
 */

internal data class SendFlightViewport(
    val eligible: Boolean,
    val imeBottom: Int,
    val textAtStart: Boolean = true,
)

/**
 * Where a send flight starts and where it ends, in the coordinates of the chat surface that hosts
 * the overlay.
 *
 * Both rects are reported from `onGloballyPositioned`, which runs on every layout pass. They live
 * in snapshot state that only [SendFlightOverlay] reads, so a composer growing a line or a
 * timeline settling never recomposes the timeline itself.
 */
@Stable
internal class SendFlightAnchors {
    /**
     * Every rect is reported in window coordinates, because the composer and a timeline row have
     * no common local space. [hostOrigin] is the overlay's own window position, which turns them
     * back into the offsets the ghost is placed with.
     */
    var hostOrigin by mutableStateOf(Offset.Zero)
    var composerField by mutableStateOf<Rect?>(null)
    var bottomHostTop by mutableStateOf<Float?>(null)
    private var launchHostTop: Float? = null
    private var pendingHostTop: Float? = null

    /**
     * The composer field's inner text origin (window coords): where the first glyph of the draft
     * is drawn. The morph presentation aligns its own text here on the tap frame so the typed
     * line visually never moves when the field clears.
     */
    var composerTextOrigin by mutableStateOf<Offset?>(null)

    /** The landing row, keyed by event id so a report can be traced back to the row that made it. */
    var landingRow by mutableStateOf<Pair<Long, Rect>?>(null)

    /**
     * The ghost's measured height, written from the overlay's layout pass. Sizes the runway the
     * timeline opens under the flight; 0 until the overlay has laid out (the same frame's draw
     * already sees the real value, so at worst the runway's first frame targets only the gap).
     */
    var ghostHeight by mutableStateOf(0f)
    private var landingFullHeight = 0
    private var lastShiftWasFlight = false
    var drawnShift = 0f
        private set
    var replacementShift = 0f
        private set

    fun recordDrawnShift(
        airborne: Boolean,
        shift: Float,
    ): Float {
        lastShiftWasFlight = airborne
        drawnShift = shift
        return shift
    }

    var launchField by mutableStateOf<Rect?>(null)
    var launchTextOrigin by mutableStateOf<Offset?>(null)
    private var pendingLaunchField: Rect? = null
    private var pendingLaunchTextOrigin: Offset? = null
    private var pendingViewport: SendFlightViewport? = null

    /** Stage submit geometry; a command that launches no flight must not move the active ghost. */
    fun captureLaunch(viewport: SendFlightViewport) {
        pendingViewport = viewport
        pendingLaunchField = composerField
        pendingHostTop = bottomHostTop
        pendingLaunchTextOrigin = composerTextOrigin
    }

    fun beginFlight(resetLanding: Boolean = true): SendFlightViewport? {
        // Promote only when a new flight starts; external launches use the latest geometry.
        val viewport = pendingViewport
        launchField = if (viewport != null) pendingLaunchField else composerField
        launchHostTop = if (viewport != null) pendingHostTop else bottomHostTop
        launchTextOrigin = if (viewport != null) pendingLaunchTextOrigin else composerTextOrigin
        pendingLaunchField = null
        pendingLaunchTextOrigin = null
        if (resetLanding) {
            // Releasing the old landing expands its remaining height immediately. Carry only the
            // shift not already absorbed by that expansion, including a downward correction.
            replacementShift = if (lastShiftWasFlight) drawnShift + (landingRow?.second?.height ?: 0f) - landingFullHeight else 0f
            lastShiftWasFlight = false
            landingFullHeight = 0
            landingRow = null
            ghostHeight = 0f
        }
        pendingViewport = null
        return viewport
    }

    /** How far the composer field has moved down in window space since the tap frame. */
    fun composerFootDrop(): Float {
        val launch = launchField ?: return 0f
        val current = composerField ?: return 0f
        return current.top - launch.top
    }

    fun timelineFootDrop(): Float = launchHostTop?.let { launch -> bottomHostTop?.minus(launch) } ?: composerFootDrop()

    fun reportLandingRow(
        eventId: Long,
        bounds: Rect,
        fullHeight: Int = bounds.height.toInt(),
    ) {
        landingFullHeight = fullHeight
        landingRow = eventId to bounds
    }

    fun local(bounds: Rect): Rect = bounds.translate(-hostOrigin.x, -hostOrigin.y)
}

/**
 * One tap's motion, shared by the bubble in flight and the gap it is flying into.
 *
 * A single progress value drives both, which is the whole point: the conversation opens up
 * underneath the arriving bubble instead of jumping open first and leaving the bubble to chase a
 * hole that is already there. Both sides read it from deferred lambdas, so the spring invalidates
 * one layer and one row's layout per frame and never recomposes the timeline.
 */
@Stable
internal class SendFlightMotion(
    val morphEnabled: Boolean = false,
) {
    /** The flight proper: the bubble's travel into its slot and the gap opening beneath it. */
    val progress = Animatable(0f)

    /**
     * The immediate pre-landing rise, started on the tap frame before the pending row exists.
     * It carries the ghost's birth over the input box -- the flight replica's materialization
     * fade ([sendFlightEntryFade]) and the hover rise both read it -- so a slow send stays
     * visibly in flight for however long persistence takes. See [sendFlightGhostTop] for how it
     * blends with [progress].
     */
    val lift = Animatable(0f)

    /** The launch-time transformation; row ownership waits for this as well as the flight. */
    val morph = Animatable(0f)

    var detached by mutableStateOf(false)
        private set

    fun detach(
        flight: OutgoingFlight,
        landing: Pair<Long, Rect>?,
        drawnShift: Float,
    ): SendFlightHandoff {
        detached = true
        return SendFlightHandoff(
            motion = this,
            landingFlight = landing?.let { flight.copy(eventIds = setOf(it.first)) } ?: flight,
            runway = drawnShift + (landing?.second?.height ?: 0f),
            minimumShift = min(0f, drawnShift),
        )
    }
}

@Stable
internal class SendFlightHandoff(
    val motion: SendFlightMotion,
    val landingFlight: OutgoingFlight,
    private val runway: Float,
    private val minimumShift: Float,
) {
    val drain = Animatable(0f)

    fun residualShift(revealedGap: Float): Float = (runway - revealedGap).coerceAtLeast(minimumShift) * (1f - drain.value)
}

/**
 * The flight replica's materialization over the composer, from the lift fraction. The overlay
 * draws above the input bar, so without this the finished bubble would pop in fully opaque on
 * the tap frame; instead it fades in across the lift's first stretch, while still over the
 * input box, and then rides up whole while persistence prepares its landing row.
 */
internal fun sendFlightEntryFade(liftFraction: Float): Float {
    val t = (liftFraction / 0.35f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * How far up the timeline slides while a flight is airborne: the runway.
 *
 * The runway is what makes full-height in-flight feedback safe. The landing row -- and with it
 * the gap the flight aims for -- can only exist once persistence completes, so on the tap frame
 * there is nowhere vacated for the bubble to rise into. Sliding the whole list up by the
 * predicted landing-row height ([runwayHeight] = measured ghost height + predicted group gap),
 * on the same spring as the lift, opens that space in lockstep with the rising bubble.
 *
 * Once the row lands its gap starts absorbing the runway: the reveal grows inside the list
 * while the shift shrinks by the same amount, so the neighbour's edge moves continuously and
 * ownership of the vacated space transfers to the ordinary gap mechanism without a seam. A
 * mispredicted runway height self-corrects here too -- both terms are animated, so the error
 * drains through the springs instead of jumping.
 *
 * [footDrop] is the bottom host's window-space movement since the tap frame
 * ([SendFlightAnchors.timelineFootDrop]), including the reply bar, typing indicator and IME.
 * It is absorbed into the shift immediately so the neighbour stays clear of the launch; the
 * spring carries the remaining (runway - drop) travel and the reveal drains the shift.
 *
 * The lift fraction is capped at 1 so the flight spring's deliberate bounce stays on the
 * bubble; an underdamped shift would nod the entire conversation.
 */
internal fun sendFlightListShift(
    runwayHeight: Float,
    liftFraction: Float,
    revealedGap: Float,
    footDrop: Float = 0f,
): Float = max(0f, footDrop + (runwayHeight - footDrop) * min(liftFraction, 1f) - revealedGap)

/**
 * The ghost's absolute top for one frame.
 *
 * Until the landing row reports, the lift moves the ghost by its height less [footDrop].
 * A drop larger than the ghost moves the hover down toward its lower slot instead of pinning
 * it at launch. The runway ([sendFlightListShift]) opens beneath that motion on the same spring.
 *
 * The flight aims at the row's resting foot: [landingBottom] rides the runway, so [listShift]
 * is added back. The hover converges to this real target with the flight, allowing a landing
 * below launch even when it differs from the predicted hover. [landingTop] bounds the final
 * position so neither lift nor flight overshoot can enter the neighbour's occupied space.
 */
internal fun sendFlightGhostTop(
    startTop: Float,
    ghostHeight: Float,
    listShift: Float,
    landingTop: Float?,
    landingBottom: Float?,
    flightFraction: Float,
    liftFraction: Float,
    footDrop: Float = 0f,
): Float {
    val hoverTop = startTop - (ghostHeight - footDrop) * liftFraction
    val restingFoot = landingBottom?.plus(listShift) ?: return hoverTop
    val targetTop = restingFoot - ghostHeight
    val flightTop = startTop + (targetTop - startTop) * flightFraction
    val landingHover = hoverTop + (targetTop - hoverTop) * flightFraction.coerceIn(0f, 1f)
    val ghostTop = min(landingHover, flightTop)
    return landingTop?.let { max(ghostTop, it) } ?: ghostTop
}

internal fun sendFlightViewportTop(
    startTop: Float,
    ghostHeight: Float,
    viewportHeight: Int,
    bottomPadding: Int,
    liftFraction: Float,
    landingOffset: Int = 0,
): Float = startTop + (viewportHeight - bottomPadding - landingOffset - ghostHeight - startTop) * liftFraction.coerceIn(0f, 1f)

/**
 * The bubble that rises from the composer into the timeline after a send.
 *
 * The ghost does not imitate the row it becomes -- it *is* that row, rendered by the same
 * [MessageBubble] the timeline uses. That renderer dispatches on layout density, resolves the
 * grouped-corner silhouette from [showSender], and builds the same linkified body, quoted reply,
 * and status/time line, so the replica cannot drift from its landing row by construction. A
 * hand-copied bubble had already drifted on three of those axes.
 *
 * The body is drawn once, unscaled, inside the real bubble throughout the morph. Only the surface
 * grows; translating the whole bubble from its measured body origin avoids a second layout or
 * crossfade of text. At completion its pixels match the ordinary row.
 *
 * The ghost is invisible to the semantics tree ([clearAndSetSemantics], which clears the whole
 * subtree including the bubble's own click semantics). Its text duplicates a real row's, and a
 * second match would make every `onNodeWithText` assertion in chat ambiguous.
 */

@Composable
internal fun BoxScope.SendFlightOverlay(
    flight: OutgoingFlight?,
    pending: Boolean,
    failed: Boolean,
    anchors: SendFlightAnchors,
    motion: SendFlightMotion,
    listShift: () -> Float,
    twoLineListState: LazyListState? = null,
    selfNick: String,
    showSender: Boolean,
    networkId: Long?,
    knownNicks: Set<String>,
    identityRules: IrcIdentityRules,
    displaySender: String = selfNick,
    senderAccount: String? = null,
    rowTime: Long? = null,
    replySender: String? = flight?.replySender,
) {
    // Read nothing while idle: an overlay that sampled the anchors unconditionally would recompose
    // on every composer layout pass for the whole life of the screen.
    if (flight == null) return
    val field = anchors.launchField ?: anchors.composerField ?: return
    val start = remember(flight.token) { field }
    // Predict the timestamp only until the canonical row is available.
    val formatTime = rememberMessageTimeFormatter()
    val timeMs = rowTime ?: flight.launchedAtMs
    val time = remember(timeMs, formatTime) { formatTime(timeMs) }
    val morph = motion.morphEnabled
    val morphProgress = remember(motion) { { motion.morph.value } }
    var textDelta by remember(flight.token) { mutableStateOf<Offset?>(null) }

    Box(
        modifier =
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                // Layout-phase write: sizes the runway the timeline opens under this flight.
                .onSizeChanged { anchors.ghostHeight = it.height.toFloat() }
                .graphicsLayer {
                    val startTop = start.top - anchors.hostOrigin.y
                    val lift = motion.lift.value
                    val viewport = twoLineListState?.layoutInfo
                    translationY =
                        if (viewport != null && viewport.viewportSize.height > 0) {
                            val landingId = anchors.landingRow?.first
                            val offset = landingId?.let { id -> viewport.visibleItemsInfo.fastFirstOrNull { it.key == id }?.offset } ?: 0
                            sendFlightViewportTop(startTop, size.height, viewport.viewportSize.height, viewport.beforeContentPadding, lift, offset)
                        } else {
                            val landing = anchors.landingRow?.second?.let(anchors::local)
                            sendFlightGhostTop(
                                startTop = startTop,
                                ghostHeight = size.height,
                                listShift = listShift(),
                                landingTop = landing?.top,
                                landingBottom = landing?.bottom,
                                flightFraction = motion.progress.value,
                                liftFraction = lift,
                                footDrop = anchors.composerFootDrop(),
                            )
                        }
                }.clearAndSetSemantics {},
    ) {
        MessageBubble(
            sender = selfNick,
            displaySender = displaySender,
            senderAccount = senderAccount,
            text = flight.text,
            timeMs = timeMs,
            isSelf = true,
            kind = MessageKind.PRIVMSG,
            showSender = showSender,
            networkId = networkId,
            formattedTime = time,
            pending = pending,
            failed = failed,
            reply =
                flight.replyText?.let {
                    ReplyPreviewData(replySender.orEmpty(), it, flight.replyIrcFormattedText)
                },
            knownNicks = knownNicks,
            identityRules = identityRules,
            modifier = if (morph) Modifier else Modifier.graphicsLayer { alpha = sendFlightEntryFade(motion.lift.value) },
            sendMorphProgress = if (morph) morphProgress else null,
            bubbleModifier =
                if (morph) {
                    Modifier.graphicsLayer {
                        val delta = textDelta
                        if (delta != null) {
                            val remaining = 1f - motion.morph.value.coerceIn(0f, 1f)
                            translationX = delta.x * remaining
                            translationY = delta.y * remaining
                        }
                    }
                } else {
                    Modifier
                },
            bodyModifier =
                if (morph) {
                    Modifier.onGloballyPositioned {
                        if (textDelta == null) {
                            anchors.launchTextOrigin?.let { origin ->
                                textDelta = origin - it.positionInWindow()
                            }
                        }
                    }
                } else {
                    Modifier
                },
        )
    }
}
