package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import android.util.SparseArray
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import io.github.trevarj.motd.data.prefs.ImportedWallpaperIcon
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_ICONS
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_STROKE_WEIGHT
import io.github.trevarj.motd.data.prefs.WallpaperCatalog
import io.github.trevarj.motd.data.prefs.WallpaperGlyph
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternLayout
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSvg
import io.github.trevarj.motd.data.prefs.WallpaperTexture
import io.github.trevarj.motd.data.prefs.effective
import io.github.trevarj.motd.data.prefs.withStrokeWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.PriorityQueue
import java.util.Random
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.TimeSource

private const val PERIOD = WALLPAPER_TILE_PERIOD_DP
private const val MAX_EDGE_PX = 1536

// Keep both the inherited mask and the fixed colors of a full-resolution tile.
private const val MAX_BITMAP_BYTES = 2 * MAX_EDGE_PX * MAX_EDGE_PX * 4
private const val STAMP_GAP = 1.75
private const val FILLER_GAP = 1.1
private const val MAX_LEAD_RADIUS = 42.0
private const val MAX_FILLER_RADIUS = 20.0
private const val COMPACT_SCALE_LIMIT = 25
private const val STANDARD_SCALE_LIMIT = 250
private const val POSTER_SCALE_START = 400
private const val MAX_VIEWPORT_SCALE_GAIN = 1.55
private const val WRAP_SLOP = 0.001f // Allow for the float canvas transform at the seam.
private const val FILLER_GRID = 64
private const val REFINEMENT_EDGE = 128
private const val REFINEMENT_STEP = PERIOD / REFINEMENT_EDGE
private const val REFINEMENT_GAPS = 3
private const val NO_INK = REFINEMENT_EDGE * REFINEMENT_EDGE
private const val INK_THRESHOLD = 32
private const val GROWTH_EDGE = 512
private const val GROWTH_WRAP = GROWTH_EDGE - 1
private const val GROWTH_STEP = 0.5
private const val GROWTH_FINE_STEP = 0.0625
private const val TURN = 2 * PI

internal fun wallpaperPatternPeriodDp(pattern: WallpaperPattern?): Float = if (pattern?.layout == WallpaperPatternLayout.FREESTYLE) FREESTYLE_PERIOD_DP else PERIOD

/** Placement and template matching ignore all paint, including individual colors and pen weight. */
internal fun WallpaperPattern.placementGeometry(): WallpaperPattern =
    copy(
        layout = layout.effective,
        intensity = 0,
        background = null,
        gradient = null,
        ink = null,
        adaptiveInk = false,
        texture = WallpaperTexture.NONE,
        strokeWeight = 100,
        icons = if (icons.none { it.ink != null }) icons else icons.map { if (it.ink == null) it else it.copy(ink = null) },
    )

internal data class WallpaperPatternTileKey(
    val geometry: WallpaperPattern,
    val edge: Int,
    val inks: List<Int>,
    val strokeWeight: Int,
)

internal fun wallpaperPatternTileKey(
    pattern: WallpaperPattern,
    themeInk: Color,
    periodPx: Float,
): WallpaperPatternTileKey {
    val defaultInk = pattern.ink ?: themeInk.toArgb()
    return WallpaperPatternTileKey(
        pattern.placementGeometry(),
        periodPx.roundToInt().coerceIn(1, MAX_EDGE_PX),
        pattern.icons.map { it.ink ?: defaultInk },
        pattern.strokeWeight,
    )
}

internal class WallpaperTilePaint(
    val paint: Paint,
    val current: Boolean,
)

@Composable
internal fun rememberWallpaperPatternPaint(
    wallpaper: WallpaperRenderSpec,
    themeInk: Color,
    tilePeriodDp: Float,
    tileOffsetPx: Offset = Offset.Zero,
): WallpaperTilePaint? {
    val pattern = wallpaper.pattern ?: return null
    if (pattern.icons.isEmpty()) return null
    val context = LocalContext.current.applicationContext
    val periodPx = LocalDensity.current.density * tilePeriodDp
    val key = remember(pattern, themeInk, periodPx) { wallpaperPatternTileKey(pattern, themeInk, periodPx) }
    val imports = wallpaper.imports
    if (!remember(key.geometry, imports) { key.hasAllImports(imports) }) return null
    var previous by remember { mutableStateOf<Pair<WallpaperPatternTileKey, Bitmap>?>(null) }
    // A tile still held by this composition can be current even after eviction from the shared cache.
    val ready = previous?.takeIf { it.first == key }?.second ?: tiles[key]
    LaunchedEffect(key, imports) {
        // A cancelled load never changes the visible tile; a failed current load clears it.
        val bitmap = ready ?: renderWallpaperPatternTile(context, key, imports)
        ensureActive()
        previous = bitmap?.let { key to it }
    }
    val bitmap = ready ?: previous?.second ?: return null
    val shader = remember(bitmap, periodPx, tileOffsetPx) { wallpaperPatternShader(bitmap, periodPx, tileOffsetPx) }
    val current = ready != null
    return remember(shader, pattern.intensity, current) {
        WallpaperTilePaint(wallpaperPatternPaint(shader, pattern.intensity), current)
    }
}

@Composable
internal fun PreloadWallpaperPatternTile(wallpaper: WallpaperRenderSpec) {
    val pattern = wallpaper.pattern ?: return
    if (wallpaper.selection.localImageName != null || pattern.icons.isEmpty() || pattern.intensity == 0) return
    val context = LocalContext.current.applicationContext
    val periodPx = LocalDensity.current.density * wallpaperPatternPeriodDp(pattern)
    val inherited = remember(pattern, periodPx) { pattern.inheritedInkLayer()?.let { wallpaperPatternTileKey(it, Color.White, periodPx) } }
    val fixed = remember(pattern, periodPx) { pattern.fixedInkLayer()?.let { wallpaperPatternTileKey(it, Color.White, periodPx) } }
    LaunchedEffect(inherited, fixed, wallpaper.imports) {
        if (inherited != null) renderWallpaperPatternTile(context, inherited, wallpaper.imports)
        if (fixed != null) renderWallpaperPatternTile(context, fixed, wallpaper.imports)
    }
}

internal fun wallpaperPatternPaint(
    bitmap: Bitmap,
    periodPx: Float,
    intensity: Int,
    tileOffsetPx: Offset = Offset.Zero,
): Paint = wallpaperPatternPaint(wallpaperPatternShader(bitmap, periodPx, tileOffsetPx), intensity)

private fun wallpaperPatternShader(
    bitmap: Bitmap,
    periodPx: Float,
    tileOffsetPx: Offset,
): BitmapShader =
    BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
        val scale = periodPx / bitmap.width
        if (scale != 1f || tileOffsetPx != Offset.Zero) {
            val matrix = Matrix()
            matrix.setScale(scale, scale)
            matrix.postTranslate(tileOffsetPx.x, tileOffsetPx.y)
            setLocalMatrix(matrix)
        }
    }

private fun wallpaperPatternPaint(
    shader: BitmapShader,
    intensity: Int,
): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = shader
        alpha = (255 * intensity + 50) / 100
    }

private val glyphs = LruCache<String, WallpaperGlyph>(256)
private val glyphLoad = Mutex()
private val placements = LruCache<WallpaperPattern, WallpaperPlacements>(8)
private val placementLoad = Mutex()
private val tiles =
    object : LruCache<WallpaperPatternTileKey, Bitmap>(MAX_BITMAP_BYTES) {
        override fun sizeOf(
            key: WallpaperPatternTileKey,
            value: Bitmap,
        ): Int = value.allocationByteCount
    }
private val rasterSlots = Semaphore(2)
private val rasterRequests = HashMap<WallpaperPatternTileKey, RasterRequest>()

private class RasterRequest {
    val mutex = Mutex()
    var callers = 0
}

/** Imports accepted by the SVG intake are content-addressed; bundled IDs are immutable within this APK. */
internal suspend fun loadWallpaperGlyph(
    context: Context,
    assetId: String,
    imported: ImportedWallpaperIcon?,
): WallpaperGlyph {
    if (assetId.startsWith("svg:")) require(imported?.id == assetId) { "Missing wallpaper icon $assetId" }
    return glyphs[assetId] ?: withContext(Dispatchers.IO) {
        glyphLoad.withLock {
            glyphs[assetId]?.let { return@withLock it }
            ensureActive()
            val glyph =
                if (imported != null && imported.id == assetId) {
                    WallpaperSvg.validate(imported)
                } else {
                    val entry = requireNotNull(WallpaperCatalog.entry(context, assetId)) { "Unknown wallpaper icon $assetId" }
                    WallpaperSvg.decode(context.assets.open(entry.svgPath).use { it.readBytes() })
                }
            glyphs.put(assetId, glyph)
            glyph
        }
    }
}

private fun WallpaperPatternTileKey.hasAllImports(imports: List<ImportedWallpaperIcon>): Boolean = geometry.icons.all { icon -> !icon.assetId.startsWith("svg:") || imports.any { it.id == icon.assetId } }

/** Opt-in proof counters for sequential renders. The two cache gauges are process-wide. */
internal class WallpaperRenderStats {
    var tileHits = 0
    var layoutHits = 0
    var cancellations = 0
    var lockNanos = 0L
    var layoutNanos = 0L
    var refinementNanos = 0L
    var growthNanos = 0L
    var rasterNanos = 0L
    val cacheBytes get() = tiles.size()
    val cacheEvictions get() = tiles.evictionCount()
}

private inline fun <T> WallpaperRenderStats?.timed(
    record: WallpaperRenderStats.(Long) -> Unit,
    block: () -> T,
): T {
    if (this == null) return block()
    val start = TimeSource.Monotonic.markNow()
    try {
        return block()
    } finally {
        record(start.elapsedNow().inWholeNanoseconds)
    }
}

private inline fun <T> renderOrNull(block: () -> T): T? =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

internal suspend fun renderWallpaperPatternTile(
    context: Context,
    key: WallpaperPatternTileKey,
    imports: List<ImportedWallpaperIcon>,
    stats: WallpaperRenderStats? = null,
): Bitmap? {
    if (key.geometry.icons.isEmpty() || !key.hasAllImports(imports)) return null
    tiles[key]?.let {
        if (stats != null) stats.tileHits++
        return it
    }
    val request = synchronized(rasterRequests) { rasterRequests.getOrPut(key, ::RasterRequest).also { it.callers++ } }
    val queued = stats?.let { TimeSource.Monotonic.markNow() }
    return try {
        request.mutex.withLock {
            tiles[key]?.let {
                if (stats != null) {
                    stats.tileHits++
                    stats.lockNanos += checkNotNull(queued).elapsedNow().inWholeNanoseconds
                }
                return@withLock it
            }
            rasterSlots.withPermit {
                if (stats != null) stats.lockNanos += checkNotNull(queued).elapsedNow().inWholeNanoseconds
                withContext(Dispatchers.Default) {
                    renderOrNull {
                        val bitmap = createBitmap(key.edge, key.edge)
                        var complete = false
                        try {
                            drawWallpaperPatternPeriod(context, key, imports, Canvas(bitmap), key.edge.toFloat(), stats)
                            ensureActive()
                            tiles.put(key, bitmap)
                            complete = true
                            bitmap
                        } finally {
                            if (!complete) bitmap.recycle()
                        }
                    }
                }
            }
        }
    } catch (cancelled: CancellationException) {
        if (stats != null) stats.cancellations++
        throw cancelled
    } finally {
        synchronized(rasterRequests) {
            if (--request.callers == 0) rasterRequests.remove(key)
        }
    }
}

internal sealed interface WallpaperPlacements

private class PackedPattern(
    val stamps: List<Stamp>,
    val anchors: Int,
) : WallpaperPlacements

/** Only the original vectors survive a render. Share a pen between packing and drawing, never between weights. */
internal class WallpaperPens(
    val originals: Array<WallpaperGlyph>,
) {
    private var variants: SparseArray<WallpaperGlyph>? = null

    fun glyph(
        icon: Int,
        weight: Int,
        binDp: Int? = null,
    ): WallpaperGlyph {
        val source = originals[icon]
        if (weight == 100 && binDp == null) return source
        val pens = variants ?: SparseArray<WallpaperGlyph>().also { variants = it }
        val key = ((binDp ?: 0) * (MAX_WALLPAPER_STROKE_WEIGHT + 1) + weight) * MAX_WALLPAPER_ICONS + icon
        return pens[key] ?: source.withStrokeWeight(weight, binDp).also { pens.put(key, it) }
    }
}

private suspend fun loadVectors(
    context: Context,
    geometry: WallpaperPattern,
    imports: List<ImportedWallpaperIcon>,
): Array<WallpaperGlyph> =
    Array(geometry.icons.size) { index ->
        val assetId = geometry.icons[index].assetId
        loadWallpaperGlyph(context, assetId, imports.firstOrNull { it.id == assetId })
    }

private suspend fun pack(
    context: Context,
    geometry: WallpaperPattern,
    pens: WallpaperPens,
    stats: WallpaperRenderStats?,
): WallpaperPlacements {
    placements[geometry]?.let {
        if (stats != null) stats.layoutHits++
        return it
    }
    val queued = stats?.let { TimeSource.Monotonic.markNow() }
    return placementLoad.withLock {
        if (stats != null) stats.lockNanos += checkNotNull(queued).elapsedNow().inWholeNanoseconds
        placements[geometry]?.let {
            if (stats != null) stats.layoutHits++
            return@withLock it
        }
        val packed =
            stats.timed({ layoutNanos += it }) {
                if (geometry.layout == WallpaperPatternLayout.FREESTYLE) {
                    freestyleLayout(context, geometry, pens)
                } else {
                    layout(geometry, pens.originals, stats)
                }
            }
        placements.put(geometry, packed)
        packed
    }
}

internal class WallpaperIconPacking {
    var anchors = 0
    var medium = 0
    var fillers = 0
    var minRadius = 0.0
    var maxRadius = 0.0
}

/** One entry per recipe icon, counting real placements, not translated seam images or paint layers. */
internal suspend fun wallpaperPackingReport(
    context: Context,
    key: WallpaperPatternTileKey,
    imports: List<ImportedWallpaperIcon>,
): List<WallpaperIconPacking> {
    val geometry = key.geometry
    if (geometry.icons.isEmpty() || !key.hasAllImports(imports)) return emptyList()
    return withContext(Dispatchers.Default) {
        val packed =
            placements[geometry] ?: renderOrNull {
                pack(context, geometry, WallpaperPens(loadVectors(context, geometry, imports)), null)
            } ?: return@withContext emptyList()
        val counts = List(geometry.icons.size) { WallpaperIconPacking() }

        fun record(
            icon: Int,
            radius: Double,
            anchor: Boolean,
        ) {
            val count = counts[icon]
            count.minRadius = if (count.maxRadius == 0.0) radius else min(count.minRadius, radius)
            count.maxRadius = maxOf(count.maxRadius, radius)
            when {
                anchor -> count.anchors++
                geometry.icons[icon].filler -> count.fillers++
                else -> count.medium++
            }
        }

        when (packed) {
            is FreestylePattern -> {
                for (stamp in packed.stamps) record(stamp.icon, stamp.radius.toDouble(), stamp.anchor)
            }

            is PackedPattern -> {
                for (i in packed.stamps.indices) {
                    val orbit = packed.stamps[i].orbit
                    record(orbit.icon, orbit.radius, i < packed.anchors)
                }
            }
        }
        counts
    }
}

/** Draw one period, including translated copies on touched edges (and both translations at a corner). */
internal suspend fun drawWallpaperPatternPeriod(
    context: Context,
    key: WallpaperPatternTileKey,
    imports: List<ImportedWallpaperIcon>,
    canvas: Canvas,
    periodPx: Float,
    stats: WallpaperRenderStats? = null,
) {
    val pens = WallpaperPens(loadVectors(context, key.geometry, imports))
    val packed = pack(context, key.geometry, pens, stats)
    val period = wallpaperPatternPeriodDp(key.geometry)
    stats.timed({ rasterNanos += it }) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val save = canvas.save()
        try {
            canvas.scale(periodPx / period, periodPx / period)
            canvas.clipRect(0f, 0f, period, period)
            when (packed) {
                is FreestylePattern -> {
                    drawFreestyle(canvas, paint, key, pens, packed)
                }

                is PackedPattern -> {
                    for (index in packed.stamps.indices) {
                        if (index % 16 == 0) coroutineContext.ensureActive()
                        val stamp = packed.stamps[index]
                        val icon = stamp.orbit.icon
                        val ink = key.inks[icon]
                        if (ink ushr 24 != 0) {
                            drawWrappedStamp(canvas, pens.originals[icon], ink, paint, stamp, pen = pens.glyph(icon, key.strokeWeight))
                        }
                    }
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }
}

internal inline fun Canvas.drawWrapped(
    x: Float,
    y: Float,
    radius: Float,
    period: Float,
    draw: Canvas.() -> Unit,
) {
    // An off-center import can have a conservative pen envelope spanning both edges.
    val left = if (x + radius > period) -1 else 0
    val right = if (x < radius) 1 else 0
    val top = if (y + radius > period) -1 else 0
    val bottom = if (y < radius) 1 else 0
    for (row in top..bottom) {
        for (column in left..right) withTranslation(x + column * period, y + row * period, draw)
    }
}

private fun drawWrappedStamp(
    canvas: Canvas,
    glyph: WallpaperGlyph,
    ink: Int,
    paint: Paint,
    stamp: Stamp,
    inkRadius: Double = stamp.orbit.radius,
    pen: WallpaperGlyph = glyph,
) {
    val scale = (inkRadius / glyph.inkRadius).toFloat()
    val radius = if (pen === glyph) inkRadius else scale * pen.inkRadius
    canvas.drawWrapped(stamp.x, stamp.y, radius.toFloat() + WRAP_SLOP, PERIOD) {
        rotate(stamp.rotation)
        scale(scale, if (stamp.mirror) -scale else scale)
        translate(-glyph.width / 2f, -glyph.height / 2f)
        pen.draw(this, ink, paint)
    }
}

private class Orbit(
    val icon: Int,
    val angle: Float,
    val intendedRadius: Double,
    var radius: Double = intendedRadius,
)

private class Stamp(
    val x: Float,
    val y: Float,
    val rotation: Float,
    val mirror: Boolean,
    val orbit: Orbit,
)

private class FillerCandidate(
    val x: Float,
    val y: Float,
    val icon: Int,
    val rotation: Float,
    val intendedRadius: Double,
    val minimumRadius: Double,
    val tie: Long,
    var clearance: Double,
    var checkedStamps: Int,
)

private class WeightedIcons(
    pattern: WallpaperPattern,
    indices: List<Int>,
) {
    private val iconIndices = indices.toIntArray()
    private val cumulative = IntArray(indices.size)

    init {
        var total = 0
        for (i in iconIndices.indices) {
            total += pattern.icons[iconIndices[i]].weight
            cumulative[i] = total
        }
    }

    fun choose(random: Random): Int {
        val draw = random.nextInt(cumulative.last())
        for (i in cumulative.indices) if (draw < cumulative[i]) return iconIndices[i]
        error("Wallpaper weight total changed")
    }
}

private fun toroidalDistanceSquared(
    x: Float,
    y: Float,
    otherX: Float,
    otherY: Float,
): Double {
    val dx = abs(x - otherX).toDouble()
    val dy = abs(y - otherY).toDouble()
    val wrappedX = min(dx, PERIOD - dx)
    val wrappedY = min(dy, PERIOD - dy)
    return wrappedX * wrappedX + wrappedY * wrappedY
}

private fun toroidalDistanceSquared(
    x: Float,
    y: Float,
    other: Stamp,
): Double = toroidalDistanceSquared(x, y, other.x, other.y)

private fun wrapped(value: Double): Float {
    val coordinate = value.toFloat()
    return when {
        coordinate < 0f -> (PERIOD + coordinate).let { if (it == PERIOD) 0f else it }
        coordinate >= PERIOD -> coordinate - PERIOD
        else -> coordinate
    }
}

private enum class Symmetry(
    val copies: Int,
) {
    NONE(1),
    ROTATIONS(4),
    MIRRORED(8),
    ;

    val center = if (copies == 1) 0.0 else PERIOD / 2.0

    /** Coordinates are offsets from [center], including the representative of each orbit. */
    fun place(
        x: Double,
        y: Double,
        orbit: Orbit,
        stamps: MutableList<Stamp>,
    ) {
        if (this == NONE) {
            stamps += Stamp(wrapped(x), wrapped(y), orbit.angle, false, orbit)
            return
        }
        for (pass in 0 until copies / 4) {
            val mirror = pass != 0
            val rotation = if (mirror) -orbit.angle else orbit.angle
            var dx = x
            var dy = if (mirror) -y else y
            for (quarter in 0..3) {
                stamps += Stamp(wrapped(center + dx), wrapped(center + dy), rotation + 90f * quarter, mirror, orbit)
                val nextX = -dy
                dy = dx
                dx = nextX
            }
        }
    }

    fun selfClearance(
        x: Float,
        y: Float,
    ): Double {
        val distance =
            when (this) {
                NONE -> {
                    return PERIOD.toDouble()
                }

                ROTATIONS -> {
                    // The two quarter turns are equidistant. The half turn can be
                    // closer on the torus, notably at the middle of a seam.
                    val quarter = toroidalDistanceSquared(x, y, PERIOD - y, x)
                    val half = toroidalDistanceSquared(x, y, PERIOD - x, PERIOD - y)
                    sqrt(min(quarter, half))
                }

                // Closest D4 copy across a horizontal, diagonal, or periodic edge of the wedge.
                MIRRORED -> {
                    minOf(2 * (y - center), PERIOD - 2 * (x - center), sqrt(2.0) * (x - y))
                }
            }
        return (distance - FILLER_GAP) / 2
    }
}

private class InkScore(
    val largest: Int,
    val atLargest: Int,
    val coverage: Int,
) {
    fun improves(other: InkScore): Boolean =
        when {
            largest != other.largest -> largest < other.largest
            atLargest != other.atLargest -> atLargest < other.atLargest
            else -> coverage > other.coverage
        }
}

private class RefinementInk {
    val bitmap = createBitmap(REFINEMENT_EDGE, REFINEMENT_EDGE)
    val distances = IntArray(REFINEMENT_EDGE * REFINEMENT_EDGE)
    private val pixels = IntArray(distances.size)
    private val sites = IntArray(3 * REFINEMENT_EDGE)
    private val costs = IntArray(sites.size)
    private val starts = IntArray(sites.size)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val canvas =
        Canvas(bitmap).apply {
            scale(REFINEMENT_EDGE / PERIOD, REFINEMENT_EDGE / PERIOD)
        }

    suspend fun measure(
        stamps: List<Stamp>,
        glyphs: Array<WallpaperGlyph>,
    ): InkScore {
        bitmap.eraseColor(0)
        for (i in stamps.indices) {
            if (i % 16 == 0) coroutineContext.ensureActive()
            val stamp = stamps[i]
            drawWrappedStamp(canvas, glyphs[stamp.orbit.icon], android.graphics.Color.WHITE, paint, stamp)
        }
        val edge = REFINEMENT_EDGE
        bitmap.getPixels(pixels, 0, edge, 0, 0, edge, edge)
        var coverage = 0
        var hasInk = false
        // Horizontal squared distances: scan both ways, seeded by the wrapped ink at each end.
        for (row in distances.indices step edge) {
            var first = -1
            var last = -1
            for (x in 0 until edge) {
                val alpha = pixels[row + x] ushr 24
                coverage += alpha
                if (alpha < INK_THRESHOLD) continue
                if (first == -1) first = x
                last = x
            }
            if (first == -1) {
                distances.fill(NO_INK, row, row + edge)
                continue
            }
            hasInk = true
            var site = last - edge
            for (x in 0 until edge) {
                if (pixels[row + x] ushr 24 >= INK_THRESHOLD) site = x
                distances[row + x] = x - site
            }
            site = first + edge
            for (x in edge - 1 downTo 0) {
                if (distances[row + x] == 0) site = x
                val dx = min(distances[row + x], site - x)
                distances[row + x] = dx * dx
            }
        }
        if (!hasInk) return InkScore(NO_INK, distances.size, coverage)

        var largest = 0
        var atLargest = 0
        for (x in 0 until edge) {
            if (x % 16 == 0) coroutineContext.ensureActive()
            // Each row's horizontal cost is the bottom of a parabola. Keep only
            // those that win somewhere, including rows in the two wrapped copies.
            var size = 0
            for (y in -edge until 2 * edge) {
                val cost = distances[(y and (edge - 1)) * edge + x]
                if (cost == NO_INK) continue
                var start = Int.MIN_VALUE
                while (size > 0) {
                    val previous = sites[size - 1]
                    val numerator = cost + y * y - costs[size - 1] - previous * previous
                    start = Math.floorDiv(numerator, 2 * (y - previous)) + 1
                    if (start > starts[size - 1]) break
                    size--
                }
                sites[size] = y
                costs[size] = cost
                starts[size] = if (size == 0) Int.MIN_VALUE else start
                size++
            }
            var best = 0
            for (y in 0 until edge) {
                while (best + 1 < size && starts[best + 1] <= y) best++
                val dy = y - sites[best]
                val distance = dy * dy + costs[best]
                distances[y * edge + x] = distance
                if (distance > largest) {
                    largest = distance
                    atLargest = 1
                } else if (distance == largest) {
                    atLargest++
                }
            }
        }
        return InkScore(largest, atLargest, coverage)
    }
}

private class FillerMove(
    val donor: Int,
    val x: Float,
    val y: Float,
    val radius: Double,
    val rank: Double,
)

private suspend fun refineFillers(
    stamps: MutableList<Stamp>,
    firstFiller: Int,
    symmetry: Symmetry,
    glyphs: Array<WallpaperGlyph>,
    maxFillerRadius: Double,
) {
    if (firstFiller == stamps.size) return
    val stampsPerOrbit = symmetry.copies
    val center = symmetry.center
    val edge = REFINEMENT_EDGE
    val step = REFINEMENT_STEP
    val ink = RefinementInk()
    val donorCost = DoubleArray((stamps.size - firstFiller) / stampsPerOrbit)
    val gapCenters = IntArray(REFINEMENT_GAPS)
    val offsets = intArrayOf(0, -1, 1, -2, 2, -4, 4)
    val originals = arrayOfNulls<Stamp>(stampsPerOrbit)
    val copies = ArrayList<Stamp>(stampsPerOrbit)

    fun sample(
        x: Int,
        y: Int,
    ): Int = ink.distances[(y and (edge - 1)) * edge + (x and (edge - 1))]

    suspend fun tryMove(
        move: FillerMove,
        baseline: InkScore,
    ): InkScore? {
        val orbit = stamps[move.donor].orbit
        val oldRadius = orbit.radius
        copies.clear()
        symmetry.place(move.x - center, move.y - center, orbit, copies)
        var fit = move.radius
        // The representative is sufficient for ranking moves; check every
        // rendered copy before accepting to account for float coordinates at seams.
        for (i in copies.indices) {
            val copy = copies[i]
            for (j in 0 until i) {
                val limit = 2 * fit + FILLER_GAP
                val d2 = toroidalDistanceSquared(copy.x, copy.y, copies[j])
                if (d2 < limit * limit) {
                    fit = (sqrt(d2) - FILLER_GAP) / 2
                    if (fit < oldRadius) return null
                }
            }
            for (other in stamps) {
                if (other.orbit === orbit) continue
                val occupied = other.orbit.radius + FILLER_GAP
                val limit = fit + occupied
                val d2 = toroidalDistanceSquared(copy.x, copy.y, other)
                if (d2 < limit * limit) {
                    fit = sqrt(d2) - occupied
                    if (fit < oldRadius) return null
                }
            }
        }
        for (i in copies.indices) {
            originals[i] = stamps[move.donor + i]
            stamps[move.donor + i] = copies[i]
        }
        orbit.radius = fit
        var accepted = false
        try {
            val result = ink.measure(stamps, glyphs)
            accepted = result.improves(baseline)
            return if (accepted) result else null
        } finally {
            if (!accepted) {
                orbit.radius = oldRadius
                for (i in originals.indices) stamps[move.donor + i] = checkNotNull(originals[i])
            }
        }
    }

    try {
        var baseline = ink.measure(stamps, glyphs)
        if (baseline.largest == NO_INK) return
        // ponytail: scout a few pixels around the worst ink holes, then re-raster
        // at most two promising moves per round rather than optimizing continuously.
        repeat(2) {
            var smallest = Double.POSITIVE_INFINITY
            for (i in firstFiller until stamps.size step stampsPerOrbit) {
                val donor = stamps[i]
                val x = (donor.x / step).toInt()
                val y = (donor.y / step).toInt()
                val radius = donor.orbit.radius
                smallest = min(smallest, radius)
                val reach = (radius / step).toInt() + 2
                val nearby = minOf(sample(x - reach, y), sample(x + reach, y), sample(x, y - reach), sample(x, y + reach))
                donorCost[(i - firstFiller) / stampsPerOrbit] = 0.55 * radius + 0.25 * step * sqrt(nearby.toDouble())
            }
            val moves = ArrayList<FillerMove>(REFINEMENT_GAPS + 1)
            for (slot in gapCenters.indices) {
                coroutineContext.ensureActive()
                var target = -1
                var severity = baseline.largest * 2 / 3
                for (i in ink.distances.indices) {
                    val distance = ink.distances[i]
                    if (distance <= severity) continue
                    var px = i % edge
                    var py = i / edge
                    if (symmetry == Symmetry.ROTATIONS) {
                        // Fold a whole quadrant by turning, never reflecting, its pixel centers.
                        while (px < edge / 2 || py < edge / 2) {
                            val nextX = edge - 1 - py
                            py = px
                            px = nextX
                        }
                    } else if (symmetry == Symmetry.MIRRORED) {
                        px = maxOf(px, edge - 1 - px)
                        py = maxOf(py, edge - 1 - py)
                        if (px < py) {
                            val swap = px
                            px = py
                            py = swap
                        }
                    }
                    var separate = true
                    for (j in 0 until slot) {
                        val dx = abs(px - gapCenters[j] % edge)
                        val dy = abs(py - gapCenters[j] / edge)
                        val wrapX = min(dx, edge - dx)
                        val wrapY = min(dy, edge - dy)
                        if (wrapX * wrapX + wrapY * wrapY < 64) {
                            separate = false
                            break
                        }
                    }
                    if (separate) {
                        target = py * edge + px
                        severity = distance
                    }
                }
                if (target == -1) break
                gapCenters[slot] = target
                val depth = 2 * step * sqrt(severity.toDouble())
                var best: FillerMove? = null
                var alternate: FillerMove? = null
                for (dy in offsets) {
                    position@ for (dx in offsets) {
                        val px = (target % edge + dx) and (edge - 1)
                        val py = (target / edge + dy) and (edge - 1)
                        if (symmetry != Symmetry.NONE && (py < edge / 2 || px < edge / 2)) continue
                        if (symmetry == Symmetry.MIRRORED && px <= py) continue
                        val x = (px + 0.5f) * step
                        val y = (py + 0.5f) * step
                        val offset = step * sqrt((dx * dx + dy * dy).toDouble())
                        val minimum = maxOf(smallest, offset - step)
                        var free = min(maxFillerRadius, symmetry.selfClearance(x, y))
                        var next = free
                        if (next < minimum) continue
                        var blocker: Orbit? = null
                        for (other in stamps) {
                            val occupied = other.orbit.radius + FILLER_GAP
                            val sameBlocker = other.orbit === blocker
                            val limit = (if (sameBlocker) free else next) + occupied
                            if (limit <= 0) continue
                            val d2 = toroidalDistanceSquared(x, y, other)
                            if (d2 >= limit * limit) continue
                            val room = sqrt(d2) - occupied
                            if (room < free) {
                                if (!sameBlocker) {
                                    next = free
                                    blocker = other.orbit
                                }
                                free = room
                            } else if (!sameBlocker) {
                                next = room
                            }
                            if (next < minimum) continue@position
                        }
                        for (i in firstFiller until stamps.size step stampsPerOrbit) {
                            val donor = stamps[i].orbit
                            val fit = min(donor.intendedRadius, if (donor === blocker) next else free)
                            if (fit < donor.radius || fit + step < offset) continue
                            val cost = donorCost[(i - firstFiller) / stampsPerOrbit]
                            val rank = depth + fit - offset + 0.5 * (fit - donor.radius) - cost
                            if (best == null || rank > best.rank) {
                                if (best != null && best.donor != i) alternate = best
                                best = FillerMove(i, x, y, fit, rank)
                            } else if (slot == 0 && i != best.donor && (alternate == null || rank > alternate.rank)) {
                                alternate = FillerMove(i, x, y, fit, rank)
                            }
                        }
                    }
                }
                if (best != null) moves += best
                if (slot == 0 && alternate != null) moves += alternate
            }
            var improvement: InkScore? = null
            for (attempt in 0 until 2) {
                val move = moves.maxByOrNull { it.rank } ?: break
                moves.remove(move)
                improvement = tryMove(move, baseline)
                if (improvement != null) break
            }
            baseline = improvement ?: return
        }
    } finally {
        ink.bitmap.recycle()
    }
}

private class GrowthInk(
    val pixels: IntArray,
    var size: Int = 0,
    var alpha: Int = 0,
) {
    fun compactCopy(): GrowthInk = GrowthInk(pixels.copyOf(size), size, alpha)
}

private class GrowthMask(
    private val bitmap: Bitmap,
    maxSpan: Int,
) {
    private val pixels = IntArray(maxSpan * maxSpan)
    private val clear = IntArray(pixels.size)
    private val halo = IntArray(GROWTH_EDGE * GROWTH_EDGE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val canvas =
        Canvas(bitmap).apply {
            scale(GROWTH_EDGE / PERIOD, GROWTH_EDGE / PERIOD)
        }

    fun raster(
        stamp: Stamp,
        glyph: WallpaperGlyph,
        radius: Double,
        result: GrowthInk,
    ) {
        // Include AA and float transform slop in the rectangles we read and clear.
        val scale = GROWTH_EDGE / PERIOD
        val pad = radius * scale + 2.0
        val left = floor(stamp.x * scale - pad).toInt()
        val right = ceil(stamp.x * scale + pad).toInt()
        val top = floor(stamp.y * scale - pad).toInt()
        val bottom = ceil(stamp.y * scale + pad).toInt()
        var size = 0
        var alpha = 0
        drawWrappedStamp(canvas, glyph, android.graphics.Color.WHITE, paint, stamp, radius)
        for (dy in -GROWTH_EDGE..GROWTH_EDGE step GROWTH_EDGE) {
            val y = maxOf(0, top + dy)
            val h = minOf(GROWTH_EDGE, bottom + dy) - y
            if (h <= 0) continue
            for (dx in -GROWTH_EDGE..GROWTH_EDGE step GROWTH_EDGE) {
                val x = maxOf(0, left + dx)
                val w = minOf(GROWTH_EDGE, right + dx) - x
                if (w <= 0) continue
                bitmap.getPixels(pixels, 0, w, x, y, w, h)
                bitmap.setPixels(clear, 0, w, x, y, w, h)
                var src = 0
                for (row in y until y + h) {
                    val base = row * GROWTH_EDGE + x
                    for (col in 0 until w) {
                        val a = pixels[src++] ushr 24
                        if (a == 0) continue
                        result.pixels[size++] = base + col
                        alpha += a
                    }
                }
            }
        }
        result.size = size
        result.alpha = alpha
    }

    fun isClear(ink: GrowthInk): Boolean {
        for (i in 0 until ink.size) {
            if (halo[ink.pixels[i]] != 0) return false
        }
        return true
    }

    fun mark(
        ink: GrowthInk,
        delta: Int,
    ) {
        for (i in 0 until ink.size) {
            val pixel = ink.pixels[i]
            val x = pixel and GROWTH_WRAP
            val y = pixel / GROWTH_EDGE
            val left = (x - 1) and GROWTH_WRAP
            val right = (x + 1) and GROWTH_WRAP
            for (dy in -1..1) {
                val row = ((y + dy) and GROWTH_WRAP) * GROWTH_EDGE
                halo[row + left] += delta
                halo[row + x] += delta
                halo[row + right] += delta
            }
        }
    }
}

private class PlacedOutline {
    val path = Path()
    val bounds = RectF()
}

private class GrowthCollision(
    private val stamps: List<Stamp>,
    private val glyphs: Array<WallpaperGlyph>,
    private val outlines: Map<WallpaperGlyph, Path?>,
) {
    private val installed = arrayOfNulls<PlacedOutline>(stamps.size)
    private val candidate = PlacedOutline()
    private val neighborImage = PlacedOutline()
    private val intersection = Path()
    private val matrix = Matrix()

    @Suppress("DEPRECATION") // computeBounds(RectF, Boolean) is available at minSdk.
    private fun place(
        result: PlacedOutline,
        outline: Path,
        stamp: Stamp,
        glyph: WallpaperGlyph,
        radius: Double,
        dx: Float,
        dy: Float,
    ) {
        val scale = (radius / glyph.inkRadius).toFloat()
        // Match drawWrappedStamp's Canvas transform, including the center of a wrapped image.
        matrix.setTranslate(stamp.x + dx, stamp.y + dy)
        matrix.preRotate(stamp.rotation)
        matrix.preScale(scale, if (stamp.mirror) -scale else scale)
        matrix.preTranslate(-glyph.width / 2f, -glyph.height / 2f)
        outline.transform(matrix, result.path)
        result.path.computeBounds(result.bounds, true)
    }

    private fun imageOffset(distance: Float): Float =
        when {
            distance > PERIOD / 2 -> -PERIOD
            distance < -PERIOD / 2 -> PERIOD
            else -> 0f
        }

    fun isClear(
        index: Int,
        first: Int,
        end: Int,
        radius: Double,
    ): Boolean {
        val stamp = stamps[index]
        val glyph = glyphs[stamp.orbit.icon]
        var placed = false
        // ponytail: scan the small stamp list only after raster fit; most pairs need no path.
        for (i in stamps.indices) {
            if (i >= index && i < end) continue // Check each pair of trial members just once.
            val other = stamps[i]
            val sameOrbit = i >= first && i < end
            val otherRadius = if (sameOrbit) radius else other.orbit.radius
            val distanceX = other.x - stamp.x
            val distanceY = other.y - stamp.y
            val dx = imageOffset(distanceX)
            val dy = imageOffset(distanceY)
            val x = distanceX.toDouble() + dx
            val y = distanceY.toDouble() + dy
            val reach = radius + otherRadius + 2 * WRAP_SLOP
            if (x * x + y * y >= reach * reach) continue

            // A missing outline can only pass when the conservative circles are clear.
            if (!placed) {
                val outline = outlines[glyph] ?: return false
                place(candidate, outline, stamp, glyph, radius, 0f, 0f)
                placed = true
            }
            val otherGlyph = glyphs[other.orbit.icon]
            val otherOutline = outlines[otherGlyph] ?: return false
            val neighbor =
                if (sameOrbit || dx != 0f || dy != 0f) {
                    neighborImage.also { place(it, otherOutline, other, otherGlyph, otherRadius, dx, dy) }
                } else {
                    installed[i] ?: PlacedOutline().also {
                        place(it, otherOutline, other, otherGlyph, otherRadius, 0f, 0f)
                        installed[i] = it
                    }
                }
            if (!RectF.intersects(candidate.bounds, neighbor.bounds)) continue
            if (!intersection.op(candidate.path, neighbor.path, Path.Op.INTERSECT) || !intersection.isEmpty) return false
        }
        return true
    }

    fun invalidate(
        first: Int,
        end: Int,
    ) {
        installed.fill(null, first, end)
    }
}

private suspend fun growFillers(
    pattern: WallpaperPattern,
    stamps: List<Stamp>,
    firstFiller: Int,
    stampsPerOrbit: Int,
    glyphs: Array<WallpaperGlyph>,
    autoRadiusLimit: Double,
) {
    fun cap(orbit: Orbit): Double {
        val icon = pattern.icons[orbit.icon]
        return if (icon.filler && icon.scale == null) minOf(autoRadiusLimit, orbit.intendedRadius * 1.25) else orbit.intendedRadius
    }

    if ((firstFiller until stamps.size step stampsPerOrbit).none { cap(stamps[it].orbit) > stamps[it].orbit.radius }) return
    val context = coroutineContext
    val outlines = HashMap<WallpaperGlyph, Path?>()
    for (stamp in stamps) {
        val glyph = glyphs[stamp.orbit.icon]
        if (glyph in outlines) continue
        context.ensureActive()
        outlines[glyph] = glyph.copyCollisionOutline()
    }
    val collision = GrowthCollision(stamps, glyphs, outlines)
    val maxRadius = stamps.maxOf { maxOf(it.orbit.radius, cap(it.orbit)) }
    val span = ceil(2 * maxRadius * (GROWTH_EDGE / PERIOD)).toInt() + 6
    val bitmap = createBitmap(GROWTH_EDGE, GROWTH_EDGE)
    try {
        val mask = GrowthMask(bitmap, span)
        var trial = Array(stampsPerOrbit) { GrowthInk(IntArray(span * span)) }
        var winner = Array(stampsPerOrbit) { GrowthInk(IntArray(span * span)) }
        val installed = arrayOfNulls<GrowthInk>(stamps.size)

        fun tryOrbit(
            first: Int,
            end: Int,
            radius: Double,
            oldAlpha: Int,
        ): Boolean {
            var staged = 0
            var alpha = 0
            try {
                for (i in first until end) {
                    context.ensureActive()
                    val stamp = stamps[i]
                    val ink = trial[i - first]
                    mask.raster(stamp, glyphs[stamp.orbit.icon], radius, ink)
                    if (!mask.isClear(ink)) return false
                    // Stage all but the last member so later copies see their halo.
                    if (i < end - 1) {
                        mask.mark(ink, 1)
                        staged++
                    }
                    alpha += ink.alpha
                }
                if (alpha <= oldAlpha) return false
                for (i in first until end) {
                    context.ensureActive()
                    if (!collision.isClear(i, first, end, radius)) return false
                }
            } finally {
                for (i in 0 until staged) mask.mark(trial[i], -1)
            }
            val previous = winner
            winner = trial
            trial = previous
            return true
        }

        for (i in stamps.indices) {
            if (i % 16 == 0) context.ensureActive()
            val stamp = stamps[i]
            val ink = trial[0]
            mask.raster(stamp, glyphs[stamp.orbit.icon], stamp.orbit.radius, ink)
            mask.mark(ink, 1)
            if (i >= firstFiller && cap(stamp.orbit) > stamp.orbit.radius) installed[i] = ink.compactCopy()
        }
        for (first in firstFiller until stamps.size step stampsPerOrbit) {
            context.ensureActive()
            val orbit = stamps[first].orbit
            val start = orbit.radius
            val cap = cap(orbit)
            if (cap <= start) continue
            val end = first + stampsPerOrbit
            var oldAlpha = 0
            for (i in first until end) {
                val ink = checkNotNull(installed[i])
                mask.mark(ink, -1)
                oldAlpha += ink.alpha
            }
            try {
                // ponytail: scan down by 1/2 px, then try 1/16 px samples in
                // the top successful bracket. Raster fit is not monotonic.
                var radius = cap
                var accepted = false
                while (radius > start) {
                    if (tryOrbit(first, end, radius, oldAlpha)) {
                        accepted = true
                        break
                    }
                    radius -= GROWTH_STEP
                }
                if (radius < cap) {
                    val lower = maxOf(start, radius)
                    var fine = radius + GROWTH_STEP - GROWTH_FINE_STEP
                    while (fine > lower) {
                        if (tryOrbit(first, end, fine, oldAlpha)) {
                            accepted = true
                            radius = fine
                            break
                        }
                        fine -= GROWTH_FINE_STEP
                    }
                }
                if (accepted) {
                    orbit.radius = radius
                    collision.invalidate(first, end)
                }
            } finally {
                for (i in first until end) {
                    val ink = if (orbit.radius > start) winner[i - first] else checkNotNull(installed[i])
                    mask.mark(ink, 1)
                    installed[i] = null
                }
            }
        }
    } finally {
        bitmap.recycle()
    }
}

private fun oversizeFactor(percent: Int): Double = if (percent <= STANDARD_SCALE_LIMIT) 1.0 else (percent.toDouble() / STANDARD_SCALE_LIMIT).pow(0.65)

private suspend fun layout(
    pattern: WallpaperPattern,
    glyphs: Array<WallpaperGlyph>,
    stats: WallpaperRenderStats?,
): PackedPattern {
    val random = Random(pattern.seed.toLong())
    val leadIndices = pattern.icons.indices.filterNot { pattern.icons[it].filler }
    val fillerIndices = pattern.icons.indices.filter { pattern.icons[it].filler }
    val fillers = if (fillerIndices.isEmpty()) null else WeightedIcons(pattern, fillerIndices)
    val leads = if (leadIndices.isEmpty()) null else WeightedIcons(pattern, leadIndices)
    val mode = pattern.layout.effective
    val symmetry =
        when (mode) {
            WallpaperPatternLayout.KALEIDOSCOPE -> Symmetry.MIRRORED
            WallpaperPatternLayout.ROTATION_ONLY -> Symmetry.ROTATIONS
            else -> Symmetry.NONE
        }
    val stampsPerOrbit = symmetry.copies
    val center = symmetry.center
    val pairedRows = mode == WallpaperPatternLayout.DIAGONAL || symmetry != Symmetry.NONE

    fun rows(count: Int) = if (pairedRows && count % 2 != 0) count + 1 else count

    val baseRows = if (fillers == null) 7 + (8 * pattern.density / 100.0).roundToInt() else 12
    val spacingIcons = leadIndices.ifEmpty { fillerIndices }
    val spacingScale = maxOf(pattern.size, spacingIcons.minOfOrNull { pattern.icons[it].scale ?: 100 } ?: 100)
    // Beyond the original range open the grid linearly, so the largest silhouettes
    // can span a quarter of the repeat instead of being clipped by neighboring leads.
    val spacing = oversizeFactor(min(spacingScale, POSTER_SCALE_START)) * maxOf(1.0, spacingScale.toDouble() / POSTER_SCALE_START)
    val nominalRows = rows((baseRows / spacing).roundToInt().coerceAtLeast(4))
    val nominalCell = PERIOD.toDouble() / nominalRows
    // Add up to 50% more rows for a micro print without shrinking motifs a second time.
    // Either slider can drive it; a compensating large motif or a legacy combination cannot.
    val largestScale = spacingIcons.maxOf { pattern.icons[it].scale ?: 100 }
    val compactScale = maxOf(min(pattern.size, largestScale).toDouble(), pattern.size * largestScale / 100.0)
    val extra = (COMPACT_SCALE_LIMIT - compactScale).coerceAtLeast(0.0) / 30.0
    val n = rows((nominalRows * (1.0 + extra)).roundToInt())
    val c = PERIOD.toDouble() / n
    val minimumFillers = if (leads == null) n * n / 2 else 0
    // Density stops the same greedy sequence earlier; it must not change any inputs to it.
    val fillerCount = minimumFillers + ((3 * n * n - minimumFillers) * pattern.density + 50) / 100
    val fillerTarget = if (fillers == null) 0 else (fillerCount + stampsPerOrbit - 1) / stampsPerOrbit
    val leadCount =
        when {
            leads == null -> 0
            symmetry == Symmetry.MIRRORED -> n * (n + 2)
            else -> n * n
        }
    val stamps = ArrayList<Stamp>(leadCount + fillerTarget * stampsPerOrbit)
    val sizes = DoubleArray(pattern.icons.size) { (pattern.size * (pattern.icons[it].scale ?: 100) / 10000.0).pow(0.65) }
    val radiusLimits = DoubleArray(pattern.icons.size) { oversizeFactor(maxOf(pattern.size, pattern.icons[it].scale ?: 100)) }
    // A nominal radius used to fit half the viewport diagonal, transparent margins included.
    // Fit the visible envelope now, but tiny centered artwork may grow by at most 1.55× at the same nominal size.
    val inkFractions =
        DoubleArray(glyphs.size) { index ->
            val glyph = glyphs[index]
            val viewportRadius = hypot(glyph.width.toDouble(), glyph.height.toDouble()) / 2.0
            min(1.0, MAX_VIEWPORT_SCALE_GAIN * glyph.inkRadius / viewportRadius)
        }

    fun angle(
        source: Random,
        icon: Int,
        baseAngle: Double,
    ): Float {
        val variation = ((2 * pattern.variation + 1) * source.nextDouble()).toInt() - pattern.variation
        return (pattern.rotation + (pattern.icons[icon].rotation?.toDouble() ?: (baseAngle + variation))).toFloat()
    }

    fun waveAngle(phase: Double): Double = atan(0.26 * TURN / n * cos(phase)) * 180 / PI

    fun lead(
        pool: WeightedIcons,
        x: Double,
        y: Double,
        baseAngle: Double,
    ) {
        val icon = pool.choose(random)
        val rotation = angle(random, icon, baseAngle)
        val sample = random.nextDouble()
        val radiusFactor = if (pattern.icons[icon].scale == null) 0.23 + 0.48 * sample else 0.43
        val radius = min(MAX_LEAD_RADIUS * radiusLimits[icon], nominalCell * radiusFactor * sizes[icon]) * inkFractions[icon]
        symmetry.place(x, y, Orbit(icon, rotation, radius), stamps)
    }

    if (leads != null && symmetry == Symmetry.ROTATIONS) {
        // One independent motif per cell of a full quadrant. Stagger its center
        // slightly so that turns interlock instead of forming a reflected grid.
        for (i in 0 until n / 2) {
            for (j in 0 until n / 2) {
                val x = (i + 0.32 + 0.36 * random.nextDouble()) * c
                val y = (j + 0.32 + 0.36 * random.nextDouble()) * c
                lead(leads, x, y, 0.0)
            }
        }
    } else if (leads != null && symmetry == Symmetry.MIRRORED) {
        for (i in 0 until n / 2) {
            for (j in 0..i) lead(leads, (i + 0.68) * c, (j + 0.32) * c, 0.0)
        }
    } else if (leads != null) {
        var phaseX = 0.0
        var phaseY = 0.0
        for (j in 0 until n) {
            for (i in 0 until n) {
                var x = c * (i + 0.5)
                var y = c * (j + 0.5)
                var baseAngle = 0.0
                when (mode) {
                    WallpaperPatternLayout.DIAGONAL -> {
                        x += c * (j % 2) / 2
                        baseAngle = 15.0
                    }

                    WallpaperPatternLayout.WAVES -> {
                        val phase = TURN * i / n
                        y += 0.26 * c * sin(phase)
                        baseAngle = waveAngle(phase)
                    }

                    WallpaperPatternLayout.SCATTERED -> {
                        x += c * 0.38 * (2 * random.nextDouble() - 1)
                        y += c * 0.38 * (2 * random.nextDouble() - 1)
                        if (i == 0 && j == 0) {
                            phaseX = x
                            phaseY = y
                        }
                        x -= phaseX
                        y -= phaseY
                    }

                    else -> {
                    }
                }
                lead(leads, x, y, baseAngle)
            }
        }
    }

    // At most 624 leads (24 rows, mirrored); visit each pair once rather than indexing the torus.
    for (i in stamps.indices) {
        if (i % 16 == 0) coroutineContext.ensureActive()
        val a = stamps[i]
        for (j in 0 until i) {
            val b = stamps[j]
            val distanceSquared = toroidalDistanceSquared(a.x, a.y, b)
            val desired = a.orbit.intendedRadius + b.orbit.intendedRadius
            val fullClearance = desired + STAMP_GAP
            if (distanceSquared < fullClearance * fullClearance) {
                val ratio = ((sqrt(distanceSquared) - STAMP_GAP) / desired).coerceAtLeast(0.0)
                a.orbit.radius = min(a.orbit.radius, a.orbit.intendedRadius * ratio)
                b.orbit.radius = min(b.orbit.radius, b.orbit.intendedRadius * ratio)
            }
        }
    }

    // A neighbour may itself have shrunk against a third lead. Reclaim that slack
    // without moving anchors or exceeding the requested size. Orbit copies grow together.
    for (first in stamps.indices step stampsPerOrbit) {
        val orbit = stamps[first].orbit
        if (orbit.radius >= orbit.intendedRadius) continue
        coroutineContext.ensureActive()
        var fit = orbit.intendedRadius
        val a = stamps[first]
        for (j in stamps.indices) {
            if (j == first) continue
            val b = stamps[j]
            val sameOrbit = b.orbit === orbit
            val occupied = if (sameOrbit) fit else b.orbit.radius
            val limit = fit + occupied + STAMP_GAP
            val d2 = toroidalDistanceSquared(a.x, a.y, b)
            if (d2 < limit * limit) {
                val free = sqrt(d2) - STAMP_GAP
                fit = if (sameOrbit) free / 2 else free - occupied
                if (fit <= orbit.radius) break
            }
        }
        orbit.radius = fit.coerceAtLeast(orbit.radius)
    }

    if (fillers == null || fillerTarget == 0) return PackedPattern(stamps, stamps.size)
    val firstFiller = stamps.size
    val fillerRandom = Random(pattern.seed.toLong() xor 0x46494C4CL)
    val automaticLeads = leadIndices.filter { pattern.icons[it].scale == null }
    val mediumPool = if (automaticLeads.isEmpty()) null else WeightedIcons(pattern, automaticLeads)
    val mediumRandom = mediumPool?.let { Random(pattern.seed.toLong() xor 0x4D49444CL) }
    val mediumRadius = 0.23 * nominalCell * (pattern.size / 100.0).pow(0.65)
    val mediumLimit = 2 * n * n / (3 * stampsPerOrbit)
    val gridSide = if (symmetry == Symmetry.NONE) FILLER_GRID else FILLER_GRID / 2
    val step = PERIOD.toDouble() / FILLER_GRID
    val queue =
        PriorityQueue<FillerCandidate> { left, right ->
            val byClearance = right.clearance.compareTo(left.clearance)
            if (byClearance == 0) left.tie.compareTo(right.tie) else byClearance
        }

    fun clearance(
        x: Float,
        y: Float,
        upperBound: Double,
        minimum: Double,
        from: Int,
    ): Double {
        var radius = upperBound
        for (i in from until stamps.size) {
            val other = stamps[i]
            val distanceSquared = toroidalDistanceSquared(x, y, other)
            val occupied = other.orbit.radius + FILLER_GAP
            val fullClearance = radius + occupied
            if (distanceSquared < fullClearance * fullClearance) {
                radius = sqrt(distanceSquared) - occupied
                if (radius < minimum) break
            }
        }
        return radius
    }

    fun fillerAngle(x: Double): Double =
        when (mode) {
            WallpaperPatternLayout.DIAGONAL -> 15.0
            WallpaperPatternLayout.WAVES -> waveAngle(TURN * (x / c - 0.5) / n)
            else -> 0.0
        }

    var index = 0
    for (i in 0 until gridSide) {
        coroutineContext.ensureActive()
        for (j in 0 until (if (symmetry == Symmetry.MIRRORED) i + 1 else gridSide)) {
            var x = step * (i + 0.1 + 0.8 * fillerRandom.nextDouble())
            var y = step * (j + 0.1 + 0.8 * fillerRandom.nextDouble())
            if (symmetry == Symmetry.MIRRORED && y > x) {
                val swap = x
                x = y
                y = swap
            }
            val cx = wrapped(center + x)
            val cy = wrapped(center + y)
            val icon = fillers.choose(fillerRandom)
            val rotation = angle(fillerRandom, icon, fillerAngle(x))
            val automatic = pattern.icons[icon].scale == null
            val sample = fillerRandom.nextDouble()
            val unit = nominalCell * sizes[icon]
            // Auto picks a size from the space actually available: don't spend a
            // large hole on a tiny random accent. Retain some variety in open space.
            val factor = if (automatic) 0.26 + 0.07 * sample else 0.20
            val intended = min(MAX_FILLER_RADIUS * radiusLimits[icon], unit * factor) * inkFractions[icon]
            val minimum = min(6.0, if (automatic) unit * 0.10 * inkFractions[icon] * 0.67 else intended * 0.67)
            val tie = (fillerRandom.nextInt().toLong() shl 32) + index++
            val self = symmetry.selfClearance(cx, cy)
            if (self < minimum) continue
            val radius = clearance(cx, cy, self, minimum, 0)
            if (radius >= minimum) queue.add(FillerCandidate(cx, cy, icon, rotation, intended, minimum, tie, radius, stamps.size))
        }
    }

    var added = 0
    var mediumAdded = 0
    var attempts = 0
    while (added < fillerTarget) {
        if (attempts++ % 16 == 0) coroutineContext.ensureActive()
        val candidate = queue.poll() ?: break
        val radius = clearance(candidate.x, candidate.y, candidate.clearance, candidate.minimumRadius, candidate.checkedStamps)
        if (radius < candidate.minimumRadius) continue
        if (radius < candidate.clearance) {
            candidate.clearance = radius
            candidate.checkedStamps = stamps.size
            queue.add(candidate)
            continue
        }
        val orbit =
            if (mediumPool != null && mediumRandom != null && mediumAdded < mediumLimit && radius >= mediumRadius * 0.8) {
                val icon = mediumPool.choose(mediumRandom)
                val rotation = angle(mediumRandom, icon, fillerAngle(candidate.x.toDouble()))
                // Keep every pair's reach below half a period for the nearest-image path test.
                val intended = min(PERIOD / 5.0, mediumRadius * (1 + 0.75 * mediumRandom.nextDouble()) * inkFractions[icon])
                mediumAdded++
                Orbit(icon, rotation, intended, min(intended, radius))
            } else {
                val intended = candidate.intendedRadius
                Orbit(candidate.icon, candidate.rotation, intended, min(intended, radius))
            }
        var x = candidate.x
        var y = candidate.y
        // One bounded sub-cell search only for an accepted, undersized stamp.
        // Earlier stamps stay fixed during packing; the jittered grid need not hit the exact gap center.
        if (orbit.radius < orbit.intendedRadius) {
            for (direction in 0..3) {
                val offset = if (direction % 2 == 0) step / 3 else -step / 3
                val cx = wrapped(candidate.x + if (direction < 2) offset else 0.0)
                val cy = wrapped(candidate.y + if (direction >= 2) offset else 0.0)
                val upper = min(orbit.intendedRadius, symmetry.selfClearance(cx, cy))
                if (upper <= orbit.radius) continue
                val fit = clearance(cx, cy, upper, orbit.radius, 0)
                if (fit > orbit.radius) {
                    x = cx
                    y = cy
                    orbit.radius = fit
                    if (fit == orbit.intendedRadius) break
                }
            }
        }
        symmetry.place(x - center, y - center, orbit, stamps)
        added++
    }
    val maxFillerRadius = MAX_FILLER_RADIUS * fillerIndices.maxOf { radiusLimits[it] }
    stats.timed({ refinementNanos += it }) {
        refineFillers(stamps, firstFiller, symmetry, glyphs, maxFillerRadius)
    }
    stats.timed({ growthNanos += it }) {
        growFillers(pattern, stamps, firstFiller, stampsPerOrbit, glyphs, MAX_FILLER_RADIUS * oversizeFactor(pattern.size))
    }
    return PackedPattern(stamps, firstFiller)
}
