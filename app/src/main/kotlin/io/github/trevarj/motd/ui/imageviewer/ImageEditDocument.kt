package io.github.trevarj.motd.ui.imageviewer

import android.graphics.Canvas
import android.graphics.Path
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.toOffset
import kotlin.math.roundToInt

internal enum class EditTool { PAN, CROP, COVER, DRAW, SHAPES, BLUR }

internal enum class Figure { RECTANGLE, OVAL, ARROW }

internal enum class InkColor(
    val argb: Int,
) {
    RED(0xffed3348.toInt()),
    BLUE(0xff2176ff.toInt()),
    WHITE(0xffffffff.toInt()),
    BLACK(0xff000000.toInt()),
}

internal data class Pen(
    val color: InkColor,
    val width: Int,
)

internal sealed interface Mark

/** Region coordinates are pixel boundaries in the currently visible, upright crop. */
internal data class Region(
    val tool: EditTool,
    val start: IntOffset,
    val end: IntOffset,
    val figure: Figure = Figure.RECTANGLE,
    val pen: Pen = Pen(InkColor.RED, 1),
    val strength: Int = 3,
) : Mark {
    val bounds = boxBetween(start, end)
    val arrow get() = figure == Figure.ARROW
    val valid get() = if (arrow) start != end else !bounds.isEmpty

    fun move(delta: IntOffset) = copy(start = start + delta, end = end + delta)

    fun resize(rect: IntRect) = copy(start = rect.topLeft, end = rect.bottomRight)
}

internal fun boxBetween(
    a: IntOffset,
    b: IntOffset,
) = IntRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))

/** Ink is immutable once released. Retaining source paths avoids copying thousands of
 * points on a quarter turn, crop or undo. */
internal class Ink(
    val path: Path,
    val first: Offset,
    val pen: Pen,
) : Mark {
    // The smoothed path ends at the midpoint. Paint the moving tip separately until
    // release, so even a fast swipe reaches the finger without rebuilding the path.
    var midpoint = first
    var tip = first
}

/** A bounded, streaming quadratic fit. Ignore sub-pixel jitter; decimate very long
 * strokes in place, keeping both ends, rather than silently truncating the tail. */
internal class InkBuilder(
    first: Offset,
    val pen: Pen,
    tolerance: Float,
) {
    private var points = FloatArray(128)
    private var count = 0
    private var threshold = tolerance * tolerance
    private var last = first
    val ink = Ink(Path(), first, pen)

    init {
        append(first)
    }

    fun add(
        point: Offset,
        finish: Boolean = false,
    ) {
        if (point != last && (finish || (point - last).getDistanceSquared() >= threshold)) {
            if (count == 4096) {
                count = 0
                ink.path.rewind()
                for (i in 0 until points.size step 4) append(Offset(points[i], points[i + 1]))
                threshold *= 4f
            }
            append(point)
        }
        if (finish && count > 2) {
            ink.path.lineTo(point.x, point.y)
            ink.midpoint = point
        }
        ink.tip = point
    }

    private fun append(point: Offset) {
        if (count == points.size) points = points.copyOf(count * 2)
        if (count == 0) {
            ink.path.moveTo(point.x, point.y)
        } else {
            ink.midpoint = (point + last) / 2f
            ink.path.quadTo(last.x, last.y, ink.midpoint.x, ink.midpoint.y)
        }
        points[count++] = point.x
        points[count++] = point.y
        last = point
    }
}

/** The retained rectangle is always in EXIF-normalized original coordinates. */
internal data class EditFrame(
    val retained: IntRect,
    val turns: Int = 0,
) {
    val width = if (turns % 2 == 0) retained.width else retained.height
    val height = if (turns % 2 == 0) retained.height else retained.width
    val bounds = IntRect(0, 0, width, height)

    fun toSource(point: Offset): Offset =
        when (turns) {
            0 -> point + retained.topLeft.toOffset()
            1 -> Offset(retained.left + point.y, retained.bottom - point.x)
            2 -> retained.bottomRight.toOffset() - point
            else -> Offset(retained.right - point.y, retained.top + point.x)
        }

    fun transform(canvas: Canvas) {
        when (turns) {
            1 -> canvas.translate(width.toFloat(), 0f)
            2 -> canvas.translate(width.toFloat(), height.toFloat())
            3 -> canvas.translate(0f, height.toFloat())
        }
        canvas.rotate(turns * 90f)
        canvas.translate(-retained.left.toFloat(), -retained.top.toFloat())
    }

    fun crop(local: IntRect): EditFrame {
        fun original(point: IntOffset): IntOffset {
            val p = toSource(point.toOffset())
            return IntOffset(p.x.roundToInt(), p.y.roundToInt())
        }
        return copy(retained = boxBetween(original(local.topLeft), original(local.bottomRight)))
    }
}

internal data class EditPage(
    val frame: EditFrame,
    val marks: List<Mark> = emptyList(),
) {
    val covers = marks.mapNotNull { mark -> (mark as? Region)?.takeIf { it.tool == EditTool.COVER } }

    fun rotated(): EditPage {
        fun turn(p: IntOffset) = IntOffset(frame.height - p.y, p.x)
        return EditPage(
            frame.copy(turns = (frame.turns + 1) % 4),
            marks.map { if (it is Region) it.copy(start = turn(it.start), end = turn(it.end)) else it },
        )
    }

    fun cropped(rect: IntRect): EditPage {
        require(!rect.isEmpty && rect.intersect(frame.bounds) == rect)
        // Never shrink a partially clipped oval to its intersection: that would uncover pixels.
        val next = frame.crop(rect)
        return EditPage(
            next,
            marks.mapNotNull {
                if (it !is Region) return@mapNotNull it
                val margin = if (it.tool == EditTool.SHAPES) it.pen.width * 4 else 0
                if (!it.bounds.inflate(margin).overlaps(rect)) return@mapNotNull null
                it.move(IntOffset.Zero - rect.topLeft)
            },
        )
    }
}

internal const val MAX_MARKS = 64
internal const val BLUR_LEVELS = 5

/** Only completed actions enter history; transient contact lives in the canvas. */
internal class EditDocument(
    initial: EditFrame,
) {
    private val original = EditPage(initial)

    private class Previous(
        val page: EditPage,
        val selection: Int,
    )

    private val history = ArrayDeque<Previous>()
    var page by mutableStateOf(original)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var tool by mutableStateOf(EditTool.PAN)
        private set
    var selected by mutableIntStateOf(-1)
        private set
    var crop by mutableStateOf(initial.bounds)
    var pen by mutableStateOf(Pen(InkColor.RED, (maxOf(initial.width, initial.height) / 150).coerceAtLeast(1)))
    var shape by mutableStateOf(Figure.RECTANGLE)
    var cover by mutableStateOf(Figure.RECTANGLE)
    var strength by mutableIntStateOf(3)
    val maxWidth = (maxOf(initial.width, initial.height) / 20).coerceIn(2, 256)
    val dirty get() = page != original
    val cropping get() = tool == EditTool.CROP && crop != page.frame.bounds
    val region get() = page.marks.getOrNull(selected) as? Region
    val full get() = page.marks.size >= MAX_MARKS
    val figure get() =
        when (tool) {
            EditTool.COVER -> cover
            EditTool.SHAPES -> shape
            else -> Figure.RECTANGLE
        }

    fun choose(next: EditTool) {
        if (tool == next) return
        tool = next
        crop = page.frame.bounds
        select(-1)
    }

    fun select(index: Int) {
        selected = index
        val item = region ?: return
        when (tool) {
            EditTool.COVER -> {
                cover = item.figure
            }

            EditTool.BLUR -> {
                strength = item.strength
            }

            EditTool.SHAPES -> {
                shape = item.figure
                pen = item.pen
            }

            else -> {
                Unit
            }
        }
    }

    fun newRegion(
        start: IntOffset,
        end: IntOffset,
    ): Region = Region(tool, start, end, figure, pen, strength)

    fun place(
        mark: Mark,
        replace: Int = -1,
    ) {
        if (mark is Region && !mark.valid) return
        if (replace < 0 && full) return
        val marks = page.marks.toMutableList()
        if (replace < 0) marks.add(mark) else marks[replace] = mark
        commit(page.copy(marks = marks))
        if (mark is Region) select(if (replace < 0) marks.lastIndex else replace)
    }

    fun addCentered() {
        val b = page.frame.bounds
        val insetX = b.width / 4
        val insetY = b.height * 2 / 5
        val area = IntRect(insetX, insetY, b.width - insetX, b.height - insetY)
        place(newRegion(area.topLeft, area.bottomRight))
    }

    fun remove() {
        if (selected < 0) return
        commit(page.copy(marks = page.marks.toMutableList().apply { removeAt(selected) }))
        select(-1)
    }

    fun applyCrop() {
        if (cropping) commit(page.cropped(crop))
        choose(EditTool.PAN)
    }

    fun rotate() {
        val old = page.frame
        val area = crop
        commit(page.rotated())
        crop = IntRect(old.height - area.bottom, area.left, old.height - area.top, area.right)
    }

    fun undo() {
        if (cropping) {
            crop = page.frame.bounds
            return
        }
        val previous = history.removeLastOrNull() ?: return
        page = previous.page
        crop = page.frame.bounds
        canUndo = history.isNotEmpty()
        val restored = page.marks.getOrNull(previous.selection) as? Region
        select(if (restored?.tool == tool) previous.selection else -1)
    }

    private fun commit(next: EditPage) {
        if (next == page) return
        if (history.size == MAX_MARKS) history.removeFirst()
        history.addLast(Previous(page, selected))
        page = next
        canUndo = true
    }
}
