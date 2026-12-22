package io.github.trevarj.motd.ui.chat

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

private const val LANDING_DURATION_MS = 190
private const val LANDING_STAGGER_MS = 12
private const val LANDING_MAX_RANK = 3
private const val LANDING_INITIAL_ALPHA = 0.12f
private val LandingEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

internal val LocalSoftLanding = compositionLocalOf<SoftLandingBatch?> { null }

private val SoftLandingVisitSaver = Saver<SoftLandingVisit, Boolean>(save = { true }, restore = { SoftLandingVisit(restored = it) })

@Composable
internal fun rememberSoftLandingVisit(presentationVisit: Any?): SoftLandingVisit =
    rememberSaveable(
        presentationVisit,
        saver = SoftLandingVisitSaver,
    ) {
        SoftLandingVisit(restored = false)
    }

internal class SoftLandingVisit(
    restored: Boolean,
) {
    var observing by mutableStateOf(!restored)
        private set
    var batch by mutableStateOf<SoftLandingBatch?>(null)
        private set
    val awaiting get() = observing && batch == null

    fun freeze(
        idsInViewportOrder: List<Long>,
        compact: Boolean,
    ) {
        if (!awaiting) return
        if (idsInViewportOrder.isEmpty()) {
            finish()
        } else {
            batch = SoftLandingBatch(idsInViewportOrder, compact)
        }
    }

    fun finish() {
        if (!observing) return
        batch?.snapToEnd()
        batch = null
        observing = false
    }
}

internal class SoftLandingBatch(
    idsInViewportOrder: List<Long>,
    compact: Boolean,
) {
    val rise = if (compact) 1.dp else 3.dp
    private val lanes = Array(minOf(idsInViewportOrder.size, LANDING_MAX_RANK + 1)) { mutableFloatStateOf(0f) }
    private val byId =
        HashMap<Long, FloatState>(idsInViewportOrder.size).apply {
            idsInViewportOrder.forEachIndexed { index, id -> put(id, lanes[index.coerceAtMost(LANDING_MAX_RANK)]) }
        }
    private var stopped = false

    fun progressFor(id: Long): FloatState? = byId[id]

    fun snapToEnd() {
        stopped = true
        for (lane in lanes) lane.floatValue = 1f
    }

    suspend fun play() {
        if (stopped) return
        val duration = LANDING_DURATION_MS + lanes.lastIndex * LANDING_STAGGER_MS
        animate(0f, duration.toFloat(), animationSpec = tween(durationMillis = duration, easing = LinearEasing)) { elapsed, _ ->
            if (!stopped) {
                for (rank in lanes.indices) {
                    val fraction = ((elapsed - rank * LANDING_STAGGER_MS) / LANDING_DURATION_MS).coerceIn(0f, 1f)
                    lanes[rank].floatValue = LandingEasing.transform(fraction)
                }
            }
        }
    }
}

@Composable
internal fun softLandingForTimeline(
    visit: SoftLandingVisit,
    timelineVisible: Boolean,
    pastEntry: Boolean,
    blocked: Boolean,
): SoftLandingBatch? {
    if (!visit.observing) return null
    val batch = visit.batch
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    if (blocked || motion?.scaleFactor == 0f || (pastEntry && batch == null)) {
        SideEffect { visit.finish() }
        return null
    }
    if (timelineVisible && batch != null) {
        LaunchedEffect(visit, batch) {
            try {
                batch.play()
            } finally {
                visit.finish()
            }
        }
    }
    return batch
}

internal fun Modifier.observeSoftLandingInput(visit: SoftLandingVisit): Modifier =
    if (!visit.observing) {
        this
    } else {
        pointerInput(visit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) {
                        visit.finish()
                        break
                    }
                }
            }
        }
    }

@Composable
internal fun Modifier.softLandingPayload(messageId: Long): Modifier {
    val batch = LocalSoftLanding.current ?: return this
    val progress = batch.progressFor(messageId) ?: return this
    return drawWithContent {
        translate(top = batch.rise.toPx() * (1f - progress.floatValue)) {
            this@drawWithContent.drawContent()
        }
    }.graphicsLayer {
        alpha = LANDING_INITIAL_ALPHA + (1f - LANDING_INITIAL_ALPHA) * progress.floatValue
    }
}
