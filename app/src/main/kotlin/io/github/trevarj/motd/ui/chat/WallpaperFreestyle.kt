package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.SparseArray
import io.github.trevarj.motd.data.prefs.WallpaperFreestyleTemplate
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Random
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val FREESTYLE_PERIOD_DP = 896f
private const val AXES = 16
private val axisX = FloatArray(AXES) { cos(PI * it / AXES).toFloat() }
private val axisY = FloatArray(AXES) { sin(PI * it / AXES).toFloat() }
private val backchannelGeometry by lazy { checkNotNull(WallpaperStarters.find("backchannel")).pattern.placementGeometry() }

internal class FreestylePattern(
    val stamps: List<FreestyleStamp>,
) : WallpaperPlacements

/** Keep just the neutral transform in the placement cache, not the native paths or the collision hulls. */
internal class FreestyleStamp(
    val icon: Int,
    val x: Float,
    val y: Float,
    val side: Float,
    val rotation: Float,
    val radius: Float,
    val anchor: Boolean,
    val centerX: Float,
    val centerY: Float,
    val scale: Float,
)

private fun penBin(side: Float): Int = (side / 3).roundToInt().coerceAtLeast(2) * 3

internal suspend fun drawFreestyle(
    canvas: Canvas,
    paint: Paint,
    key: WallpaperPatternTileKey,
    pens: WallpaperPens,
    pattern: FreestylePattern,
) {
    for (stamp in pattern.stamps) {
        coroutineContext.ensureActive()
        val ink = key.inks[stamp.icon]
        if (ink ushr 24 == 0) continue
        val pen = pens.glyph(stamp.icon, key.strokeWeight, penBin(stamp.side))
        // A wider pen can cross an extra seam. Its envelope is about the viewport center,
        // not necessarily the midpoint of the visible outline used to place the stamp.
        val radius =
            if (key.strokeWeight == 100) {
                stamp.radius
            } else {
                val offset = hypot(stamp.centerX - pen.width / 2, stamp.centerY - pen.height / 2)
                (pen.inkRadius + offset).toFloat() * stamp.scale
            }
        canvas.drawWrapped(stamp.x, stamp.y, radius + 1f, FREESTYLE_PERIOD_DP) {
            rotate(stamp.rotation)
            scale(stamp.scale, stamp.scale)
            translate(-stamp.centerX, -stamp.centerY)
            pen.draw(this, ink, paint)
        }
    }
}

private class Shape(
    val cx: Float,
    val cy: Float,
    val span: Float,
    val points: FloatArray?,
)

private class Shapes(
    private val pens: WallpaperPens,
    private val project: Boolean,
) {
    private val shapes = SparseArray<Shape>()
    private val bounds = RectF()

    @Suppress("DEPRECATION") // computeBounds(RectF, Boolean) is available at minSdk.
    fun get(
        icon: Int,
        side: Float,
    ): Shape {
        val bin = penBin(side)
        val key = (bin shl 8) or icon
        shapes[key]?.let { return it }
        val neutral = pens.glyph(icon, 100, bin)
        val glyph = if (neutral.inkRadius > 0) neutral else pens.originals[icon]
        val outline = glyph.copyCollisionOutline()
        val shape =
            if (outline != null) {
                outline.computeBounds(bounds, true)
                val span = maxOf(bounds.width(), bounds.height())
                Shape(bounds.centerX(), bounds.centerY(), span, if (project) outline.approximate(span / 1024) else null)
            } else {
                // Above the SVG path-operation budget only the conservative circle is available.
                Shape(glyph.width / 2, glyph.height / 2, (2 * glyph.inkRadius).toFloat(), null)
            }
        shapes.put(key, shape)
        return shape
    }
}

/** An authored composition is immutable, including the hand-placed details in its last few rows. */
private suspend fun backchannel(
    context: Context,
    pattern: WallpaperPattern,
    shapes: Shapes,
): FreestylePattern {
    val page =
        withContext(Dispatchers.IO) {
            context.assets
                .open("wallpaper-layouts/backchannel-v1.json")
                .bufferedReader()
                .use { JSONObject(it.readText()) }
        }
    check(page.getInt("periodDp").toFloat() == FREESTYLE_PERIOD_DP)
    val icons = pattern.icons.indices.associateBy { pattern.icons[it].assetId.removePrefix("builtin:") }
    val rows = page.getJSONArray("placed")
    val stamps = ArrayList<FreestyleStamp>(rows.length())
    for (i in 0 until rows.length()) {
        coroutineContext.ensureActive()
        val row = rows.getJSONArray(i)
        val icon = icons.getValue(row.getString(0))
        val side = row.getDouble(3).toFloat()
        val shape = shapes.get(icon, side)
        stamps +=
            FreestyleStamp(
                icon,
                row.getDouble(1).toFloat(),
                row.getDouble(2).toFloat(),
                side,
                row.getDouble(4).toFloat(),
                row.getDouble(5).toFloat(),
                !pattern.icons[icon].filler && side >= 33f,
                shape.cx,
                shape.cy,
                side / shape.span,
            )
    }
    return FreestylePattern(stamps)
}

private class Band(
    val count: Int,
    val minSide: Float,
    val maxSide: Float,
    val tilt: Float,
    val gap: Float,
    val separation: Float,
    val cluster: Float,
) {
    val meanSide = (minSide + maxSide) / 2
}

// Draw large subjects first. Later passes can tuck progressively finer marks into their pockets.
private val leads = Band(24, 48f, 74f, 34f, 4f, 248f, 0.07f)
private val doodles = Band(86, 33f, 49f, 43f, 3.7f, 224f, 0.35f)
private val objects = Band(189, 19f, 33f, 54f, 3.15f, 179f, 0.55f)
private val symbols = Band(235, 12f, 20f, 68f, 2.8f, 109f, 0.48f)
private val strokes = Band(228, 8f, 13f, 124f, 2.25f, 84f, 0.56f)
private val pinpoints = Band(148, 5.5f, 8.5f, 175f, 2.1f, 61f, 0.67f)

/** Each shuffled round visits every selected subject before spending its extra weight. */
private class Motifs(
    pattern: WallpaperPattern,
    val indices: List<Int>,
) {
    private val cards = IntArray(indices.sumOf { pattern.icons[it].weight })
    private var next = 0

    init {
        var extra = indices.size
        for (i in indices.indices) {
            val icon = indices[i]
            cards[i] = icon
            repeat(pattern.icons[icon].weight - 1) { cards[extra++] = icon }
        }
    }

    fun draw(random: Random): Int {
        val end = if (next < indices.size) indices.size else cards.size
        val pick = next + random.nextInt(end - next)
        val icon = cards[pick]
        cards[pick] = cards[next]
        cards[next] = icon
        if (++next == cards.size) next = 0
        return icon
    }
}

private fun delta(d: Float): Float =
    when {
        d > FREESTYLE_PERIOD_DP / 2 -> d - FREESTYLE_PERIOD_DP
        d < -FREESTYLE_PERIOD_DP / 2 -> d + FREESTYLE_PERIOD_DP
        else -> d
    }

private fun wrap(v: Float): Float =
    when {
        v >= FREESTYLE_PERIOD_DP -> v - FREESTYLE_PERIOD_DP
        v < 0 -> v + FREESTYLE_PERIOD_DP
        else -> v
    }

/** Reject close copies and test only nearby pairs against 16 projections of the rotated ink. */
private class Footprint(
    val icon: Int,
    shape: Shape,
    val scale: Float,
    rotation: Float,
    private val gap: Float,
    private val separation: Float,
) {
    var x = 0f
    var y = 0f
    val radius: Float
    private val limits: FloatArray?

    init {
        val points = shape.points
        if (points == null) {
            radius = shape.span * scale / 2
            limits = null
        } else {
            val c = cos(Math.toRadians(rotation.toDouble())).toFloat() * scale
            val s = sin(Math.toRadians(rotation.toDouble())).toFloat() * scale
            val extents = FloatArray(2 * AXES)
            var radiusSquared = 0f
            for (p in points.indices step 3) {
                val a = points[p + 1] - shape.cx
                val b = points[p + 2] - shape.cy
                val dx = c * a - s * b
                val dy = c * b + s * a
                radiusSquared = maxOf(radiusSquared, dx * dx + dy * dy)
                for (i in 0 until AXES) {
                    val d = axisX[i] * dx + axisY[i] * dy
                    extents[i] = maxOf(extents[i], d)
                    extents[i + AXES] = minOf(extents[i + AXES], d)
                }
            }
            val pad = shape.span * scale / 1024 + 0.03f // Curve approximation and float transforms.
            for (i in 0 until AXES) {
                extents[i] += pad
                extents[i + AXES] -= pad
            }
            radius = sqrt(radiusSquared) + pad
            limits = extents
        }
    }

    fun overlaps(other: Footprint): Boolean {
        val dx = delta(other.x - x)
        val dy = delta(other.y - y)
        val d2 = dx * dx + dy * dy
        if (icon == other.icon) {
            val avoid = maxOf(separation, other.separation)
            if (d2 < avoid * avoid) return true
        }
        val margin = (gap + other.gap) / 2
        val reach = radius + other.radius + margin
        if (d2 >= reach * reach) return false
        if (limits == null || other.limits == null) return true
        for (i in 0 until AXES) {
            val d = dx * axisX[i] + dy * axisY[i]
            if (d + other.limits[i + AXES] - limits[i] >= margin || limits[i + AXES] - d - other.limits[i] >= margin) return false
        }
        return true
    }
}

private class Scatter(
    private val pattern: WallpaperPattern,
    private val shapes: Shapes,
) {
    private val random = Random(pattern.seed.toLong())
    private val placed = ArrayList<Footprint>()
    private val stamps = ArrayList<FreestyleStamp>()
    private val gain = FloatArray(pattern.icons.size) { (pattern.size * (pattern.icons[it].scale ?: 100) / 10000f).pow(0.65f) }

    suspend fun compose(): FreestylePattern {
        val main = Motifs(pattern, pattern.icons.indices.filterNot { pattern.icons[it].filler })
        val accents = Motifs(pattern, pattern.icons.indices.filter { pattern.icons[it].filler })
        val density = pattern.density / 100f
        if (main.indices.isNotEmpty()) {
            val amount = if (accents.indices.isEmpty()) 0.35f + 0.65f * density else 1f
            scatter(leads, main, amount)
            scatter(doodles, main, amount)
            scatter(objects, main, amount)
            if (accents.indices.isEmpty()) scatter(symbols, main, amount)
        }
        if (accents.indices.isNotEmpty()) {
            val amount = if (main.indices.isEmpty()) 0.25f + 0.75f * density else density
            if (main.indices.isEmpty()) scatter(objects, accents, amount)
            scatter(symbols, accents, amount)
            scatter(strokes, accents, amount)
            scatter(pinpoints, accents, amount)
        }
        return FreestylePattern(stamps)
    }

    private fun size(
        index: Int,
        autoSide: Float,
    ): Float {
        val icon = pattern.icons[index]
        val base =
            when {
                icon.scale == null -> autoSide
                icon.filler -> 16f
                else -> 42f
            }
        val side = gain[index] * base
        // Combined overall and fixed scales can reach 6400%. Taper towards 290dp so even
        // two diagonal silhouettes plus their gap fit the nearest-image test on the torus.
        val extra = side - 180f
        return if (extra <= 0f) side else 180f + extra / (1 + extra / 110f)
    }

    private fun between(
        low: Float,
        high: Float,
    ): Float = low + random.nextFloat() * (high - low)

    private suspend fun scatter(
        band: Band,
        pool: Motifs,
        amount: Float,
    ) {
        if (amount == 0f) return
        // Budget by expected occupied area. Micro prints gain more marks, never more than
        // twice the original pass count. Fixed sizes remain constant across every pass.
        var cost = 0f
        var weight = 0
        for (icon in pool.indices) {
            val ratio = size(icon, band.meanSide) / band.meanSide
            val copies = pattern.icons[icon].weight
            cost += copies * if (ratio < 1f) 1f / (2f - ratio) else ratio * ratio
            weight += copies
        }
        val count = (band.count * amount * weight / cost).roundToInt().coerceAtLeast(1)
        repeat(count) {
            coroutineContext.ensureActive()
            val index = pool.draw(random)
            val icon = pattern.icons[index]
            val side = size(index, between(band.minSide, band.maxSide))
            val shape = shapes.get(index, side)
            val angle = icon.rotation?.toFloat() ?: (between(-band.tilt, band.tilt) * pattern.variation / 180)
            val rotation = pattern.rotation + angle
            val gap = maxOf(1.75f, band.gap * between(0.78f, 1.38f) * sqrt(gain[index]))
            // A one-subject print cannot maintain the separation possible in a large collection.
            val separation = minOf(band.separation * gain[index], side * 1.3f * sqrt(pool.indices.size.toFloat()), FREESTYLE_PERIOD_DP * 0.45f)
            val mark = Footprint(index, shape, side / shape.span, rotation, gap, separation)
            if (place(mark, band.cluster)) {
                val anchor = !icon.filler && (band === leads || band === doodles || icon.scale != null)
                stamps += FreestyleStamp(index, mark.x, mark.y, side, rotation, mark.radius, anchor, shape.cx, shape.cy, mark.scale)
                placed += mark
            }
        }
    }

    private fun place(
        mark: Footprint,
        cluster: Float,
    ): Boolean {
        // Mix independent throws with local searches along a neighbor's outline. Give up on
        // crowded pockets rather than shrinking a fixed motif or moving an earlier subject.
        repeat(48) {
            if (placed.isNotEmpty() && random.nextFloat() < cluster) {
                val neighbor = placed[random.nextInt(placed.size)]
                val angle = random.nextDouble() * 2 * PI
                val distance = (neighbor.radius + mark.radius) * between(0.77f, 1.17f) + between(2f, 8f)
                mark.x = wrap(neighbor.x + distance * cos(angle).toFloat())
                mark.y = wrap(neighbor.y + distance * sin(angle).toFloat())
            } else {
                mark.x = random.nextFloat() * FREESTYLE_PERIOD_DP
                mark.y = random.nextFloat() * FREESTYLE_PERIOD_DP
            }
            var clear = true
            for (i in placed.indices) {
                if (mark.overlaps(placed[i])) {
                    clear = false
                    break
                }
            }
            if (clear) return true
        }
        return false
    }
}

internal suspend fun freestyleLayout(
    context: Context,
    geometry: WallpaperPattern,
    pens: WallpaperPens,
): FreestylePattern =
    if (geometry.freestyleTemplate == WallpaperFreestyleTemplate.BACKCHANNEL_V1 && geometry == backchannelGeometry) {
        backchannel(context, geometry, Shapes(pens, project = false))
    } else {
        Scatter(geometry, Shapes(pens, project = true)).compose()
    }
