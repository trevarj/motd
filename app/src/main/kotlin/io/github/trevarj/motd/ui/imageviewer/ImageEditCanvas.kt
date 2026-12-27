package io.github.trevarj.motd.ui.imageviewer

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toOffset
import androidx.core.graphics.withTranslation
import io.github.trevarj.motd.ui.theme.MotdMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

// One pose per viewport. Panning and refitting update primitive draw state, not
// a succession of boxed coordinates and pose objects.
private class Pose {
    var scale by mutableFloatStateOf(1f)
        private set
    private var x by mutableFloatStateOf(0f)
    private var y by mutableFloatStateOf(0f)
    val origin get() = Offset(x, y)

    fun set(
        scale: Float,
        origin: Offset,
    ) {
        this.scale = scale
        x = origin.x
        y = origin.y
    }

    fun local(p: Offset) = (p - origin) / scale

    fun screen(p: IntOffset) = p.toOffset() * scale + origin

    fun screen(rect: IntRect) = Rect(screen(rect.topLeft), screen(rect.bottomRight))
}

/** Gestures and animation only invalidate the canvas draw phase. Every gesture uses
 * the pose actually on screen, even if it interrupts an in-flight crop refit. */
internal class EditorViewport(
    private val scope: CoroutineScope,
) {
    private var frame = EditFrame(IntRect.Zero)
    private var viewport = Size.Zero
    private var fitted by mutableFloatStateOf(1f)
    private var animation: Job? = null
    private val current = Pose()
    private var pending by mutableStateOf<Mark?>(null, neverEqualPolicy())
    private var replacing = -1
    private var interrupted = false
    var drawing by mutableStateOf(false)
        private set
    private val maximum get() = maxOf(fitted * 5f, MAX_IMAGE_SCALE)
    val canZoomIn by derivedStateOf { current.scale < maximum }
    val canZoomOut by derivedStateOf { current.scale > fitted }

    fun interruptContact(): Boolean {
        if (!drawing) return false
        interrupted = true
        pending = null
        return true
    }

    private val renderer = EditRenderer()
    private val center get() = Offset(viewport.width / 2f, viewport.height / 2f)

    private fun dimensions(scale: Float) = Offset(frame.width * scale, frame.height * scale)

    fun resize(
        size: IntSize,
        image: EditFrame,
        margin: Float,
    ) {
        if (size.width <= 0 || size.height <= 0) return
        val next = Size(size.width.toFloat(), size.height.toFloat())
        // Updating the page also updates the onSizeChanged lambda. A repeat
        // measurement must not reset a grabbed pose or finish a crop early.
        if (viewport == next && frame == image) return
        interruptContact()
        viewport = next
        frame = image
        animation?.cancel()
        fitted = fitScale(margin)
        current.set(fitted, fitOrigin())
    }

    private fun fitScale(margin: Float): Float =
        minOf(
            (viewport.width - 2f * margin).coerceAtLeast(1f) / frame.width,
            (viewport.height - 2f * margin).coerceAtLeast(1f) / frame.height,
        )

    private fun fitOrigin() = center - dimensions(fitted) / 2f

    fun reframe(
        next: EditFrame,
        margin: Float,
    ) {
        if (frame == next || viewport == Size.Zero) return
        val previous = frame
        frame = next
        fitted = fitScale(margin)
        if (previous.turns != next.turns) {
            // Keep the new axes and the hit targets in lockstep.
            animation?.cancel()
            current.set(fitted, fitOrigin())
            return
        }
        // Crop and its inverse (Undo) start with all shared pixels in place,
        // including after a quarter turn or an interrupted fit.
        val a = previous.retained
        val b = next.retained
        val shift =
            when (next.turns) {
                0 -> b.topLeft - a.topLeft
                1 -> IntOffset(a.bottom - b.bottom, b.left - a.left)
                2 -> a.bottomRight - b.bottomRight
                else -> IntOffset(b.top - a.top, a.right - b.right)
            }
        current.set(current.scale, current.screen(shift))
        fit()
    }

    fun fit() = settle(fitted, fitOrigin())

    fun zoom(factor: Float) = transform(center, Offset.Zero, factor, animate = true)

    private fun settle(
        scale: Float,
        origin: Offset,
    ) {
        animation?.cancel()
        val fromScale = current.scale
        val fromOrigin = current.origin
        if ((scale == fromScale && origin == fromOrigin) || scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            current.set(scale, origin)
            return
        }
        animation =
            scope.launch {
                animate(0f, 1f, animationSpec = MotdMotion.fadeIn) { fraction, _ ->
                    if (fraction == 1f) {
                        current.set(scale, origin)
                    } else {
                        current.set(fromScale + (scale - fromScale) * fraction, lerp(fromOrigin, origin, fraction))
                    }
                }
            }
    }

    private fun transform(
        anchor: Offset,
        pan: Offset,
        factor: Float,
        animate: Boolean = false,
    ) {
        if (!animate && factor == 1f && pan == Offset.Zero) return
        // A grab can catch a crop below fit, or Undo above the normal zoom
        // ceiling. A second finger must not teleport it to the nearest limit.
        val low = if (animate) fitted else minOf(fitted, current.scale)
        val high = if (animate) maximum else maxOf(maximum, current.scale)
        val scale = (current.scale * factor).coerceIn(low, high)
        if (scale < fitted) {
            if (scale > current.scale) {
                val fraction = (scale - current.scale) / (fitted - current.scale)
                current.set(scale, lerp(current.origin, fitOrigin(), fraction))
            }
            return
        }
        val ideal = anchor + pan - current.local(anchor) * scale
        val size = dimensions(scale)

        fun bound(
            value: Float,
            edge: Float,
            view: Float,
        ) = if (edge < view) (view - edge) / 2f else value.coerceIn(view - edge, 0f)
        val origin = Offset(bound(ideal.x, size.x, viewport.width), bound(ideal.y, size.y, viewport.height))
        if (animate) settle(scale, origin) else current.set(scale, origin)
    }

    suspend fun handleTouches(
        scope: PointerInputScope,
        doc: EditDocument?,
    ) = with(scope) {
        var lastTap = 0L
        var tapAt = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            animation?.cancel()
            interrupted = false
            val pose = current
            val pan = doc == null || doc.tool == EditTool.PAN
            val drag = if (doc != null && !pan) Contact(doc, pose, down.position, 24.dp.toPx()) else null
            drawing = drag != null
            pending = drag?.ink?.ink
            var navigated = false
            var moved = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    if (interrupted || event.changes.any { it.isConsumed }) break
                    if (event.changes.size > 1) {
                        navigated = true
                        pending = null
                        val anchor = event.calculateCentroid(useCurrent = false)
                        if (anchor != Offset.Unspecified) transform(anchor, event.calculatePan(), event.calculateZoom())
                    } else {
                        val pointer = event.changes.first()
                        val p = pointer.position
                        val prior = if (moved || navigated) pointer.previousPosition else down.position
                        moved = moved || (p - down.position).getDistance() > viewConfiguration.touchSlop
                        when {
                            navigated || pan -> {
                                if (moved || navigated) transform(p, p - prior, 1f)
                                if (!navigated && !moved && !pointer.pressed) {
                                    val time = pointer.uptimeMillis
                                    if (lastTap > 0L && time - lastTap in 1L..viewConfiguration.doubleTapTimeoutMillis &&
                                        (p - tapAt).getDistance() < 40.dp.toPx()
                                    ) {
                                        if (pose.scale > fitted * 1.01f) fit() else transform(p, Offset.Zero, 2.5f, animate = true)
                                        lastTap = 0L
                                    } else {
                                        tapAt = p
                                        lastTap = time
                                    }
                                }
                            }

                            drag != null -> {
                                replacing = drag.replace
                                if (drag.ink != null) {
                                    for (sample in pointer.historical) drag.update(sample.position, false)
                                }
                                pending = drag.update(p, !pointer.pressed)
                                if (!pointer.pressed) drag.release(pending, moved)
                            }
                        }
                    }
                    event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed }) break
                }
            } finally {
                drawing = false
                pending = null
                replacing = -1
                if (moved || navigated) lastTap = 0L
            }
        }
    }

    fun draw(
        scope: DrawScope,
        image: EditorImage,
        doc: EditDocument?,
        page: EditPage,
        blurs: BlurLayers?,
    ) = with(scope) {
        val pose = current
        val mark = pending
        val crop = doc?.tool == EditTool.CROP
        drawIntoCanvas {
            it.nativeCanvas.withTranslation(pose.origin.x, pose.origin.y) {
                scale(pose.scale, pose.scale)
                renderer.preview(this, image, page, blurs, if (crop) null else mark, if (mark == null) -1 else replacing)
            }
        }
        val active = mark as? Region ?: doc?.region
        when {
            crop -> {
                guides(pose.screen(active?.bounds ?: checkNotNull(doc).crop), true)
            }

            active?.arrow == true -> {
                handle(pose.screen(active.start))
                handle(pose.screen(active.end))
            }

            active != null -> {
                guides(pose.screen(active.bounds), false)
            }
        }
    }
}

/** Capture the original bounds and grab offset once. A handle never jumps to the
 * finger, even when grabbed in the outer part of its 48 dp target. */
private class Contact(
    val doc: EditDocument,
    val pose: Pose,
    val down: Offset,
    val radius: Float,
) {
    private val frame = doc.page.frame
    private val point = pose.local(down)
    private val inside = point.x in 0f..frame.width.toFloat() && point.y in 0f..frame.height.toFloat()
    private val cropping = doc.tool == EditTool.CROP
    private val current = if (cropping) doc.newRegion(doc.crop.topLeft, doc.crop.bottomRight) else doc.region
    private val edge = current?.let { hit(it) }
    val replace =
        when {
            cropping -> -1
            edge != null -> doc.selected
            else -> doc.page.marks.indexOfLast { it is Region && it.tool == doc.tool && pose.screen(it.bounds).inflate(5f).contains(down) }
        }
    private val item = if (edge != null) current else doc.page.marks.getOrNull(replace) as? Region
    val ink =
        if (doc.tool == EditTool.DRAW && inside && !doc.full) {
            InkBuilder(frame.toSource(point), doc.pen, 1f / pose.scale)
        } else {
            null
        }

    private fun hit(item: Region): IntOffset? {
        if (item.arrow) {
            val start = (pose.screen(item.start) - down).getDistance()
            val end = (pose.screen(item.end) - down).getDistance()
            if (minOf(start, end) <= radius) return IntOffset(if (start < end) -1 else 1, 0)
        }
        val r = pose.screen(item.bounds)
        if (!r.inflate(radius).contains(down)) return null
        if (item.arrow) return if (r.inflate(radius / 2f).contains(down)) IntOffset.Zero else null

        fun side(
            p: Float,
            a: Float,
            b: Float,
        ): Int {
            val first = abs(p - a)
            val last = abs(p - b)
            // Preserve a central grab region even for a thin strip of text.
            if (minOf(first, last) > radius || minOf(first, last) > (b - a) * 0.3f && p in a..b) return 0
            return if (first < last) -1 else 1
        }
        val sides = IntOffset(side(down.x, r.left, r.right), side(down.y, r.top, r.bottom))
        if (sides == IntOffset.Zero && (!r.contains(down) || (cropping && doc.crop == frame.bounds))) return null
        return sides
    }

    fun update(
        position: Offset,
        finish: Boolean,
    ): Mark? {
        val local = pose.local(position)
        val end = Offset(local.x.coerceIn(0f, frame.width.toFloat()), local.y.coerceIn(0f, frame.height.toFloat()))
        if (ink != null) {
            ink.add(frame.toSource(end), finish)
            return ink.ink
        }
        if (doc.tool == EditTool.DRAW) return null
        val target = item
        if (target == null) {
            if (!inside || (doc.full && !cropping)) return null
            return if (doc.figure == Figure.ARROW) {
                doc.newRegion(point.round(), end.round())
            } else {
                doc.newRegion(
                    IntOffset(floor(minOf(point.x, end.x)).toInt(), floor(minOf(point.y, end.y)).toInt()),
                    IntOffset(ceil(maxOf(point.x, end.x)).toInt(), ceil(maxOf(point.y, end.y)).toInt()),
                )
            }
        }
        val delta = (local - point).round()
        val b = target.bounds
        if (edge == null || edge == IntOffset.Zero) {
            fun shift(
                value: Int,
                first: Int,
                last: Int,
                size: Int,
            ) = value.coerceIn(minOf(0, -first), maxOf(0, size - last))
            return target.move(IntOffset(shift(delta.x, b.left, b.right, frame.width), shift(delta.y, b.top, b.bottom, frame.height)))
        }
        if (target.arrow) {
            fun move(p: IntOffset) = IntOffset((p.x + delta.x).coerceIn(0, frame.width), (p.y + delta.y).coerceIn(0, frame.height))
            return if (edge.x < 0) target.copy(start = move(target.start)) else target.copy(end = move(target.end))
        }
        return target.resize(
            IntRect(
                if (edge.x < 0) (b.left + delta.x).coerceIn(minOf(0, b.left), b.right - 1) else b.left,
                if (edge.y < 0) (b.top + delta.y).coerceIn(minOf(0, b.top), b.bottom - 1) else b.top,
                if (edge.x > 0) (b.right + delta.x).coerceIn(b.left + 1, maxOf(frame.width, b.right)) else b.right,
                if (edge.y > 0) (b.bottom + delta.y).coerceIn(b.top + 1, maxOf(frame.height, b.bottom)) else b.bottom,
            ),
        )
    }

    fun release(
        mark: Mark?,
        moved: Boolean,
    ) {
        when {
            mark is Ink -> doc.place(mark)
            !moved -> if (!cropping) doc.select(replace)
            mark is Region && mark.valid && cropping -> doc.crop = mark.bounds
            mark is Region && mark.valid -> doc.place(mark, replace)
        }
    }
}

private fun DrawScope.handle(center: Offset) {
    drawCircle(Color.Black, 6.dp.toPx(), center)
    drawCircle(Color.White, 4.dp.toPx(), center)
}

private fun DrawScope.guides(
    rect: Rect,
    crop: Boolean,
) {
    if (crop) {
        val shade = Color.Black.copy(alpha = 0.55f)
        drawRect(shade, size = Size(size.width, rect.top.coerceAtLeast(0f)))
        drawRect(shade, Offset(0f, rect.bottom), Size(size.width, (size.height - rect.bottom).coerceAtLeast(0f)))
        drawRect(shade, Offset(0f, rect.top), Size(rect.left.coerceAtLeast(0f), rect.height))
        drawRect(shade, rect.topRight, Size((size.width - rect.right).coerceAtLeast(0f), rect.height))
        for (i in 1..2) {
            val x = rect.left + rect.width * i / 3
            val y = rect.top + rect.height * i / 3
            drawLine(Color.White.copy(alpha = 0.75f), Offset(x, rect.top), Offset(x, rect.bottom), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.75f), Offset(rect.left, y), Offset(rect.right, y), 1.dp.toPx())
        }
    }
    drawRect(Color.Black, rect.topLeft, rect.size, style = Stroke(3.dp.toPx()))
    drawRect(Color.White, rect.topLeft, rect.size, style = Stroke(1.dp.toPx()))

    fun corner(
        point: Offset,
        dx: Float,
        dy: Float,
    ) {
        if (!crop) {
            handle(point)
            return
        }
        val w = minOf(20.dp.toPx(), rect.width / 3f) * dx
        val h = minOf(20.dp.toPx(), rect.height / 3f) * dy
        drawLine(Color.White, point, point + Offset(w, 0f), 4.dp.toPx())
        drawLine(Color.White, point, point + Offset(0f, h), 4.dp.toPx())
    }
    corner(rect.topLeft, 1f, 1f)
    corner(rect.topRight, -1f, 1f)
    corner(rect.bottomLeft, 1f, -1f)
    corner(rect.bottomRight, -1f, -1f)
}

@Composable
internal fun ImageEditCanvas(
    image: EditorImage,
    viewport: EditorViewport,
    document: EditDocument?,
    blurs: BlurLayers?,
    description: String,
    modifier: Modifier,
) {
    val page = document?.page ?: remember(image) { EditPage(image.frame) }
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.toPx() }
    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged { viewport.resize(it, page.frame, margin) }
            .pointerInput(viewport, document?.tool, page) { viewport.handleTouches(this, document) }
            .semantics { contentDescription = description }
            .testTag(if (document == null) "image_edit_result" else "image_edit_canvas"),
    ) {
        viewport.draw(this, image, document, page, blurs)
    }
}
