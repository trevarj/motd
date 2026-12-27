package io.github.trevarj.motd.ui.imageviewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.unit.IntRect
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Keep one decoder allocation. EXIF, including the two reflected quarter turns, is
 * applied exactly once, without an intermediate rotated bitmap or resampling. */
internal class EditorImage(
    val bitmap: Bitmap,
    orientation: Int = 1,
) {
    private val w = bitmap.width
    private val h = bitmap.height
    val frame = EditFrame(if (orientation in 5..8) IntRect(0, 0, h, w) else IntRect(0, 0, w, h))
    private val matrix =
        Matrix().apply {
            val x = w.toFloat()
            val y = h.toFloat()
            when (orientation) {
                2 -> setValues(floatArrayOf(-1f, 0f, x, 0f, 1f, 0f, 0f, 0f, 1f))
                3 -> setValues(floatArrayOf(-1f, 0f, x, 0f, -1f, y, 0f, 0f, 1f))
                4 -> setValues(floatArrayOf(1f, 0f, 0f, 0f, -1f, y, 0f, 0f, 1f))
                5 -> setValues(floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
                6 -> setValues(floatArrayOf(0f, -1f, y, 1f, 0f, 0f, 0f, 0f, 1f))
                7 -> setValues(floatArrayOf(0f, -1f, y, -1f, 0f, x, 0f, 0f, 1f))
                8 -> setValues(floatArrayOf(0f, 1f, 0f, -1f, 0f, x, 0f, 0f, 1f))
            }
        }

    fun draw(
        canvas: Canvas,
        frame: EditFrame,
        paint: Paint,
    ) {
        val checkpoint = canvas.save()
        frame.transform(canvas)
        canvas.drawBitmap(bitmap, matrix, paint)
        canvas.restoreToCount(checkpoint)
    }
}

/** A blur can only be reused while *all* source pixels it was allowed to sample are
 * unchanged. Shapes and ink are deliberately not part of this key. */
internal data class BlurInput(
    val frame: EditFrame,
    val covers: List<Region>,
)

internal class BlurLayers(
    val input: BlurInput,
    val images: Map<Int, Bitmap>,
    // Only the reduced, already covered raster. Changing strength never needs a
    // fresh full-resolution allocation or another pass over the camera image.
    val seed: IntArray? = null,
)

internal fun EditPage.blurLevels(extra: Int? = null): Set<Int> =
    buildSet {
        if (extra != null) add(extra)
        marks.forEach { if (it is Region && it.tool == EditTool.BLUR) add(it.strength) }
    }

/** All effects derive from the same clipped, already hard-covered opaque layer. A
 * bounded low-pass pyramid keeps even full-camera-size drags independent of area. */
internal suspend fun prepareBlurs(
    source: EditorImage,
    input: BlurInput,
    levels: Set<Int>,
    cached: BlurLayers?,
): BlurLayers {
    val ready = cached?.takeIf { it.input == input }
    if (ready != null && ready.images.keys.containsAll(levels)) return ready
    val frame = input.frame
    val scale = minOf(1f, 768f / maxOf(frame.width, frame.height))
    val width = (frame.width * scale).roundToInt().coerceAtLeast(1)
    val height = (frame.height * scale).roundToInt().coerceAtLeast(1)
    val seed =
        ready?.seed ?: run {
            currentCoroutineContext().ensureActive()
            val base = EditRenderer().base(source, input)
            try {
                currentCoroutineContext().ensureActive()
                val scaled = Bitmap.createScaledBitmap(base, width, height, true)
                try {
                    IntArray(width * height).also { scaled.getPixels(it, 0, width, 0, 0, width, height) }
                } finally {
                    if (scaled !== base) scaled.recycle()
                }
            } finally {
                base.recycle()
            }
        }
    val layers = ready?.images?.toMutableMap() ?: mutableMapOf()
    val scratch = IntArray(seed.size)
    val pixels = IntArray(seed.size)
    for (level in levels) {
        if (level in layers) continue
        val radius = (maxOf(width, height) * (level * level + 2) / 900f).roundToInt().coerceAtLeast(level)
        blurPass(seed, scratch, width, height, radius)
        blurPass(scratch, pixels, height, width, radius)
        blurPass(pixels, scratch, width, height, radius)
        blurPass(scratch, pixels, height, width, radius)
        layers[level] = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
    return BlurLayers(input, layers, seed)
}

/** Sliding window, transposed on write. Near a crop edge normalize by the number
 * of retained samples, never by padding with pixels from the discarded image. */
private suspend fun blurPass(
    input: IntArray,
    output: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val context = currentCoroutineContext()
    for (y in 0 until height) {
        if (y % 16 == 0) context.ensureActive()
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        val offset = y * width
        for (x in -radius until width) {
            if (x + radius < width) {
                val added = input[offset + x + radius]
                r += (added ushr 16) and 255
                g += (added ushr 8) and 255
                b += added and 255
                count++
            }
            if (x < 0) continue
            if (x > radius) {
                val removed = input[offset + x - radius - 1]
                r -= (removed ushr 16) and 255
                g -= (removed ushr 8) and 255
                b -= removed and 255
                count--
            }
            output[x * height + y] = Color.rgb((r + count / 2) / count, (g + count / 2) / count, (b + count / 2) / count)
        }
    }
}

/** One instance per canvas/worker. The preview and PNG use the very same paths,
 * hard edges, colors and clip. Selection chrome is never part of this renderer. */
internal class EditRenderer {
    private val photo = Paint(Paint.FILTER_BITMAP_FLAG)
    private val mask =
        Paint().apply {
            color = Color.BLACK
            isAntiAlias = false
        }
    private val pen =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val destination = RectF()

    fun base(
        source: EditorImage,
        input: BlurInput,
    ): Bitmap {
        val frame = input.frame
        val bitmap = createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888, hasAlpha = false)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        source.draw(canvas, frame, photo)
        input.covers.forEach { cover(canvas, it) }
        return bitmap
    }

    fun flatten(
        source: EditorImage,
        page: EditPage,
        blurs: BlurLayers?,
    ): Bitmap {
        val input = BlurInput(page.frame, page.covers)
        val levels = page.blurLevels()
        check(levels.isEmpty() || (blurs != null && blurs.input == input && blurs.images.keys.containsAll(levels)))
        val bitmap = base(source, input)
        composite(Canvas(bitmap), page, blurs, null, -1)
        return bitmap
    }

    fun preview(
        canvas: Canvas,
        source: EditorImage,
        page: EditPage,
        blurs: BlurLayers?,
        pending: Mark?,
        replacing: Int,
    ) {
        val checkpoint = canvas.save()
        canvas.clipRect(0, 0, page.frame.width, page.frame.height)
        canvas.drawColor(Color.WHITE)
        source.draw(canvas, page.frame, photo)
        // A tentative cover may hide information that is still present in the
        // previous blur seed. Don't paint that seed around the moving boundary.
        val changedMask = pending is Region && pending.tool == EditTool.COVER && pending != page.marks.getOrNull(replacing)
        composite(canvas, page, if (changedMask) null else blurs, pending, replacing)
        canvas.restoreToCount(checkpoint)
    }

    private fun composite(
        canvas: Canvas,
        page: EditPage,
        blurs: BlurLayers?,
        pending: Mark?,
        replacing: Int,
    ) {
        destination.set(0f, 0f, page.frame.width.toFloat(), page.frame.height.toFloat())
        for (index in 0..page.marks.size) {
            val mark = markAt(page, index, pending, replacing)
            if (mark !is Region || mark.tool != EditTool.BLUR) continue
            val layer = blurs?.images?.get(mark.strength)
            val b = mark.bounds
            val checkpoint = canvas.save()
            canvas.clipRect(b.left, b.top, b.right, b.bottom)
            // While rebuilding the preview after a source mask changes, do not flash
            // unblurred pixels or reuse a layer sampled before that mask existed.
            if (layer != null) canvas.drawBitmap(layer, null, destination, photo) else canvas.drawColor(Color.DKGRAY)
            canvas.restoreToCount(checkpoint)
        }
        for (index in 0..page.marks.size) {
            when (val mark = markAt(page, index, pending, replacing)) {
                is Ink -> {
                    val checkpoint = canvas.save()
                    page.frame.transform(canvas)
                    stroke(mark.pen) {
                        if (mark.path.isEmpty) canvas.drawPoint(mark.first.x, mark.first.y, pen) else canvas.drawPath(mark.path, pen)
                        if (mark.midpoint != mark.tip) canvas.drawLine(mark.midpoint.x, mark.midpoint.y, mark.tip.x, mark.tip.y, pen)
                    }
                    canvas.restoreToCount(checkpoint)
                }

                is Region -> {
                    if (mark.tool == EditTool.SHAPES) stroke(mark.pen) { drawShape(canvas, mark, pen) }
                }

                null -> {
                    Unit
                }
            }
        }
        for (index in 0..page.marks.size) {
            val mark = markAt(page, index, pending, replacing)
            if (mark is Region && mark.tool == EditTool.COVER) cover(canvas, mark)
        }
    }

    private fun markAt(
        page: EditPage,
        index: Int,
        pending: Mark?,
        replacing: Int,
    ): Mark? = if (index == replacing || (index == page.marks.size && replacing < 0)) pending else page.marks.getOrNull(index)

    private fun cover(
        canvas: Canvas,
        area: Region,
    ) {
        require(!area.arrow)
        drawShape(canvas, area, mask)
    }

    private inline fun stroke(
        style: Pen,
        draw: () -> Unit,
    ) {
        // A contrasting hairline remains distinguishable on both paper and dark screenshots.
        pen.color = if (style.color == InkColor.BLACK || style.color == InkColor.BLUE) Color.WHITE else Color.BLACK
        pen.strokeWidth = style.width + maxOf(1f, style.width * 0.3f)
        draw()
        pen.color = style.color.argb
        pen.strokeWidth = style.width.toFloat()
        draw()
    }

    private fun drawShape(
        canvas: Canvas,
        area: Region,
        paint: Paint,
    ) {
        val b = area.bounds
        when (area.figure) {
            Figure.RECTANGLE -> {
                canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), paint)
            }

            Figure.OVAL -> {
                canvas.drawOval(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), paint)
            }

            Figure.ARROW -> {
                val x = area.end.x.toFloat()
                val y = area.end.y.toFloat()
                val dx = x - area.start.x
                val dy = y - area.start.y
                val length = hypot(dx, dy)
                if (length == 0f) return
                val tip = minOf(length * 0.42f, area.pen.width * 4f) / length
                val tx = x - dx * tip
                val ty = y - dy * tip
                canvas.drawLine(area.start.x.toFloat(), area.start.y.toFloat(), x, y, paint)
                canvas.drawLine(tx - dy * tip * 0.6f, ty + dx * tip * 0.6f, x, y, paint)
                canvas.drawLine(tx + dy * tip * 0.6f, ty - dx * tip * 0.6f, x, y, paint)
            }
        }
    }
}
