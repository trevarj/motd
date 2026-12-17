package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.DEFAULT_WALLPAPER_STROKE_WEIGHT
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_SCALE
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_STROKE_WEIGHT
import io.github.trevarj.motd.data.prefs.MIN_WALLPAPER_STROKE_WEIGHT
import io.github.trevarj.motd.data.prefs.WALLPAPER_DESIGN_EXTENSION
import io.github.trevarj.motd.data.prefs.WallpaperDesignDocument
import io.github.trevarj.motd.data.prefs.WallpaperGradient
import io.github.trevarj.motd.data.prefs.WallpaperGradientStop
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternIcon
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import io.github.trevarj.motd.data.prefs.WallpaperTexture
import io.github.trevarj.motd.data.prefs.decodeWallpaperDesign
import io.github.trevarj.motd.data.prefs.effective
import io.github.trevarj.motd.data.prefs.encodeWallpaperDesign
import io.github.trevarj.motd.data.prefs.readWallpaperDesignBytes
import io.github.trevarj.motd.data.prefs.wallpaperJson
import io.github.trevarj.motd.ui.theme.motdThemeScheme
import io.github.trevarj.motd.ui.theme.readingInk
import io.github.trevarj.motd.ui.theme.withTrueBlackSurfaces
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.measureTime
import android.graphics.Color as AndroidColor

private const val PHONE_DENSITY = 2
private const val PHONE_WIDTH_DP = 390
private const val PHONE_HEIGHT_DP = 844

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperWorkshopProofTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val light = motdThemeScheme(dark = false)
    private val dark = motdThemeScheme(dark = true)
    private val themes = mapOf("light" to light, "dark" to dark, "amoled" to dark.withTrueBlackSurfaces())

    /** Invoked by tools/wallpapers/proof-workshop.sh; routine test runs must not write previews. */
    @Test fun renderProofs() {
        val selection = System.getenv("MOTD_WORKSHOP_PROOF_SOURCES")
        assumeTrue("Select recipes with proof-workshop.sh", !selection.isNullOrBlank())
        val root = File(checkNotNull(System.getenv("MOTD_WORKSHOP_PROOF_DIR")))
        val recipes =
            when (selection) {
                "--all" -> {
                    WallpaperStarters.entries.map { recipe(it.id) }
                }

                "--stroke-study" -> {
                    val (id, document) = recipe(WallpaperStarters.factoryRef.id)
                    listOf(MIN_WALLPAPER_STROKE_WEIGHT, DEFAULT_WALLPAPER_STROKE_WEIGHT, MAX_WALLPAPER_STROKE_WEIGHT).map { weight ->
                        "$id-$weight" to document.copy(name = "${document.name} ($weight%)", pattern = document.pattern.copy(strokeWeight = weight))
                    }
                }

                else -> {
                    checkNotNull(selection).lines().map(::recipe)
                }
            }
        val ids = HashSet<String>()
        val gallery = StringBuilder()
        val phone = createBitmap(PHONE_WIDTH_DP * PHONE_DENSITY, PHONE_HEIGHT_DP * PHONE_DENSITY)
        val proofs =
            try {
                runBlocking {
                    recipes.map { (id, document) ->
                        require(ids.add(id)) { "Duplicate output name: $id" }
                        val directory = root.resolve(id)
                        val design = encodeWallpaperDesign(document)
                        check(directory.isDirectory || directory.mkdirs())
                        directory.resolve("$id$WALLPAPER_DESIGN_EXTENSION").writeBytes(design)
                        val edge = wallpaperPatternPeriodDp(document.pattern).toInt() * 3
                        val repeat = createBitmap(edge, edge)
                        try {
                            render(document, directory, phone, repeat, gallery)
                        } finally {
                            repeat.recycle()
                        }
                    }
                }
            } finally {
                phone.recycle()
            }
        val manifest =
            buildJsonObject {
                put("renderer", "Android Canvas / native Robolectric / MOTD fallback palettes")
                put("phoneWidthDp", PHONE_WIDTH_DP)
                put("phoneHeightDp", PHONE_HEIGHT_DP)
                put("phoneDensity", PHONE_DENSITY)
                put("timing", "Sequential offscreen draws, excluding PNG encoding. Only the first design starts with cold renderer caches. Layout includes refinement and growth.")
                put("proofs", JsonArray(proofs))
            }
        root.resolve("manifest.json").writeText(Json { prettyPrint = true }.encodeToString(manifest))
        root.resolve("index.html").writeText(galleryPage(gallery))
    }

    private fun recipe(source: String): Pair<String, WallpaperDesignDocument> {
        val file = File(source)
        if (file.isAbsolute) {
            val document = decodeWallpaperDesign(file.inputStream().use(::readWallpaperDesignBytes))
            val id =
                file.name
                    .removeSuffix(WALLPAPER_DESIGN_EXTENSION)
                    .replace(Regex("[^\\p{L}\\p{N}-]+"), "-")
                    .take(64)
            require(id.isNotEmpty()) { "Design files need a name before the extension" }
            return id to document
        }
        val starter = requireNotNull(WallpaperStarters.find(source)) { "Unknown starter: $source. Choose ${WallpaperStarters.entries.joinToString { it.id }}" }
        return starter.id to WallpaperDesignDocument(context.getString(starter.label), starter.pattern)
    }

    private suspend fun render(
        document: WallpaperDesignDocument,
        directory: File,
        phone: Bitmap,
        repeat: Bitmap,
        gallery: StringBuilder,
    ): JsonObject {
        val pattern = document.pattern
        val spec = WallpaperRenderSpec(WallpaperSelection(ChatWallpaperPreset.PATTERN), pattern, document.imports)
        val period = wallpaperPatternPeriodDp(pattern)
        val first = measuredDraw(document, phone)
        phone.save(directory.resolve("phone-light.png"))
        val intensity = if (pattern.intensity == 100) 99 else pattern.intensity + 1
        val size = if (pattern.size == MAX_WALLPAPER_SCALE) pattern.size - 1 else pattern.size + 1
        val intensityEdit = measuredDraw(document.copy(pattern = pattern.copy(intensity = intensity)), phone)
        val sizeEdit = measuredDraw(document.copy(pattern = pattern.copy(size = size)), phone)
        for ((theme, scheme) in themes) {
            if (theme != "light") {
                draw(document, phone, scheme, PHONE_DENSITY)
                phone.save(directory.resolve("phone-$theme.png"))
            }
            if (theme == "amoled") continue
            draw(document, repeat, scheme, 1)
            repeat.save(directory.resolve("repeat-$theme.png"))
            draw(document, repeat, scheme, 1, Offset(period / 2, period / 2))
            repeat.save(directory.resolve("offset-$theme.png"))
        }

        val key = maskKey(pattern)
        val mask = requireNotNull(renderWallpaperPatternTile(context, key, document.imports))
        mask.save(directory.resolve("mask.png"))
        val pixels = mask.pixels()
        val originDifferences = checkRepeat(mask, pixels, repeat, 0)
        val offsetDifferences = checkRepeat(mask, pixels, repeat, key.edge / 2)
        val counts = wallpaperPackingReport(context, key, document.imports)
        val total = counts.sumOf { it.anchors + it.medium + it.fillers }
        val coverage = pixels.sumOf { it ushr 24 } / (255.0 * pixels.size)
        val timings = listOf(first, intensityEdit, sizeEdit).joinToString(" / ") { it.elapsed.toString(DurationUnit.MILLISECONDS, 2) }
        gallery.append(galleryEntry(directory.name, document, total, coverage, timings))
        return buildJsonObject {
            put("id", directory.name)
            put("name", document.name)
            put("design", "${directory.name}/${directory.name}$WALLPAPER_DESIGN_EXTENSION")
            put("pattern", wallpaperJson.encodeToJsonElement(pattern))
            put("periodDp", period)
            put("repeatEdgePx", repeat.width)
            put("offsetXPx", period / 2)
            put("offsetYPx", period / 2)
            putJsonObject("needsOpaqueMessageBacking") {
                for ((name, scheme) in themes) put(name, wallpaperNeedsReadableBacking(spec, false, scheme, readingInk(scheme, useThemeTextColors = false)))
            }
            putJsonObject("packingPerPeriod") {
                put("total", total)
                put("anchors", counts.sumOf { it.anchors })
                put("medium", counts.sumOf { it.medium })
                put("fillers", counts.sumOf { it.fillers })
                putJsonArray("motifs") {
                    counts.forEachIndexed { index, count ->
                        val icon = pattern.icons[index]
                        add(
                            buildJsonObject {
                                put("assetId", icon.assetId)
                                put("role", if (icon.filler) "filler" else "lead")
                                put("anchors", count.anchors)
                                put("medium", count.medium)
                                put("fillers", count.fillers)
                                put("minRadiusDp", count.minRadius)
                                put("maxRadiusDp", count.maxRadius)
                            },
                        )
                    }
                }
            }
            putJsonObject("fullStrengthMask") {
                put("edgePx", key.edge)
                put("alphaCoverage", coverage)
                put("samplesPerComparison", repeat.width * repeat.height)
                put("repeatAlphaDifferences", originDifferences)
                put("offsetAlphaDifferences", offsetDifferences)
            }
            putJsonObject("profile") {
                put("firstDraw", first.details)
                put("intensityEditTo", intensity)
                put("intensityEdit", intensityEdit.details)
                put("sizeEditTo", size)
                put("sizeEdit", sizeEdit.details)
            }
        }
    }

    private class DrawProfile(
        val elapsed: Duration,
        val details: JsonObject,
    )

    private suspend fun measuredDraw(
        document: WallpaperDesignDocument,
        phone: Bitmap,
    ): DrawProfile {
        val stats = WallpaperRenderStats()
        val evictions = stats.cacheEvictions
        val elapsed = measureTime { draw(document, phone, light, PHONE_DENSITY, stats = stats) }
        val details =
            buildJsonObject {
                put("matchingDrawNanos", elapsed.inWholeNanoseconds)
                put("tileHits", stats.tileHits)
                put("layoutHits", stats.layoutHits)
                put("cancellations", stats.cancellations)
                put("cacheBytes", stats.cacheBytes)
                put("cacheEvictions", stats.cacheEvictions - evictions)
                put("lockNanos", stats.lockNanos)
                put("layoutNanos", stats.layoutNanos)
                put("refinementNanos", stats.refinementNanos)
                put("growthNanos", stats.growthNanos)
                put("rasterNanos", stats.rasterNanos)
            }
        return DrawProfile(elapsed, details)
    }

    private suspend fun draw(
        document: WallpaperDesignDocument,
        target: Bitmap,
        scheme: ColorScheme,
        density: Int,
        offset: Offset = Offset.Zero,
        stats: WallpaperRenderStats? = null,
    ) {
        val pattern = document.pattern
        val coverage = IntSize(target.width, target.height)
        val period = wallpaperPatternPeriodDp(pattern) * density

        suspend fun ink(layer: WallpaperPattern?): Paint? {
            if (layer == null) return null
            val key = wallpaperPatternTileKey(layer, Color.White, period)
            val tile = requireNotNull(renderWallpaperPatternTile(context, key, document.imports, stats))
            return wallpaperPatternPaint(tile, period, pattern.intensity, offset)
        }

        val texture = loadWallpaperTexture(context, pattern.texture)
        check(texture != null || pattern.texture == WallpaperTexture.NONE)
        val paper = texture?.let { wallpaperPatternPaint(it, WALLPAPER_TEXTURE_PERIOD_DP * density, 100) }
        val style = resolveWallpaperStyle(pattern, scheme)
        val paint = style.paint(coverage, paper, ink(pattern.inheritedInkLayer()), ink(pattern.fixedInkLayer()))
        paint.draw(Canvas(target), coverage.width.toFloat(), coverage.height.toFloat())
    }

    private fun maskKey(pattern: WallpaperPattern): WallpaperPatternTileKey {
        val key = wallpaperPatternTileKey(pattern, Color.White, wallpaperPatternPeriodDp(pattern))
        return key.copy(inks = List(pattern.icons.size) { AndroidColor.WHITE })
    }

    private fun checkRepeat(
        mask: Bitmap,
        pixels: IntArray,
        target: Bitmap,
        shift: Int,
    ): Int {
        val offset = Offset(shift.toFloat(), shift.toFloat())
        target.eraseColor(AndroidColor.TRANSPARENT)
        Canvas(target).drawRect(0f, 0f, target.width.toFloat(), target.height.toFloat(), wallpaperPatternPaint(mask, mask.width.toFloat(), 100, offset))
        val edge = mask.width
        val row = IntArray(target.width)
        var differences = 0
        for (y in 0 until target.height) {
            target.getPixels(row, 0, row.size, 0, y, row.size, 1)
            val start = (y + edge - shift) % edge * edge
            for (x in row.indices) {
                val expected = pixels[start + (x + edge - shift) % edge]
                if (expected ushr 24 != row[x] ushr 24) differences++
            }
        }
        assertEquals("Wrong repeated alpha at ($shift, $shift)", 0, differences)
        return differences
    }

    @Test fun offsetMovesBothPigmentsButNotTheTexturedGradient() =
        runBlocking {
            val pattern =
                WallpaperPattern(
                    seed = 41,
                    intensity = 100,
                    density = 0,
                    texture = WallpaperTexture.LINEN,
                    gradient = WallpaperGradient(stops = listOf(WallpaperGradientStop(0, AndroidColor.WHITE), WallpaperGradientStop(100, AndroidColor.CYAN)), angle = 72),
                    adaptiveInk = true,
                    icons = listOf(WallpaperPatternIcon("builtin:cassette"), WallpaperPatternIcon("builtin:gamepad", ink = AndroidColor.MAGENTA)),
                )
            val document = WallpaperDesignDocument("Mixed", pattern)
            val mask = requireNotNull(renderWallpaperPatternTile(context, maskKey(pattern), emptyList()))
            val alpha = mask.pixels()
            val edge = mask.width
            val target = createBitmap(edge, edge)
            draw(document.copy(pattern = pattern.copy(intensity = 0)), target, light, 1)
            val backdrop = target.pixels()
            // Deliberately not a multiple of the texture period or a symmetric half-turn.
            draw(document, target, light, 1, Offset(73f, 25f))
            val shifted = target.pixels()
            target.recycle()
            var fixed = 0
            var adaptive = 0
            var outsideMask = 0
            for (i in shifted.indices) {
                val x = (i % edge + edge - 73) % edge
                val y = (i / edge + edge - 25) % edge
                when (alpha[y * edge + x] ushr 24) {
                    0 -> {
                        if (backdrop[i] != shifted[i]) outsideMask++
                    }

                    255 -> {
                        if (shifted[i] == AndroidColor.MAGENTA) fixed++
                        if (shifted[i] != AndroidColor.MAGENTA && shifted[i] != backdrop[i]) adaptive++
                    }
                }
            }
            assertEquals("Offset moved the backdrop or left stray pigment", 0, outsideMask)
            assertTrue("Offset lost explicit pigment", fixed > 100)
            assertTrue("Offset lost adaptive pigment", adaptive > 100)
        }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun Bitmap.save(file: File) {
        file.outputStream().use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}

private fun galleryEntry(
    id: String,
    document: WallpaperDesignDocument,
    total: Int,
    coverage: Double,
    timings: String,
): String {
    val name = TextUtils.htmlEncode(document.name)
    val pattern = document.pattern
    val layout =
        pattern.layout.effective.name
            .lowercase()
            .replace('_', ' ')
            .replaceFirstChar(Char::uppercaseChar)
    val percent = String.format(Locale.ROOT, "%.1f", coverage * 100)
    return """
        <article>
          <h2>$name</h2>
          <p>$layout · ${pattern.size}% size · ${pattern.density}% density · ${pattern.intensity}% intensity · ${pattern.strokeWeight}% line thickness · <a href="$id/$id$WALLPAPER_DESIGN_EXTENSION" download>Get design</a></p>
          <p>$total placements per ${wallpaperPatternPeriodDp(pattern).toInt()} dp repeat · $percent% full-strength ink coverage</p>
          <div class="pair">
            <a href="$id/phone-light.png">Light<img src="$id/phone-light.png" alt="$name in Light"></a>
            <a href="$id/phone-dark.png">Dark<img src="$id/phone-dark.png" alt="$name in Dark"></a>
          </div>
          <p><a href="$id/phone-amoled.png">AMOLED</a> · <a href="$id/repeat-light.png">Light repeat</a> · <a href="$id/repeat-dark.png">Dark repeat</a> · <a href="$id/offset-light.png">Light joins</a> · <a href="$id/offset-dark.png">Dark joins</a> · <a href="$id/mask.png">Mask</a></p>
          <small>Offscreen draw (first / intensity edit / size edit): $timings</small>
        </article>
        """.trimIndent()
}

private fun galleryPage(cards: StringBuilder) =
    """
    <!doctype html>
    <html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Wallpaper Workshop · MOTD</title>
    <style>
      body { margin: 2rem auto; padding: 0 1rem; max-width: 90rem; color: #223631; background: #edf2ef; font: 1rem/1.5 system-ui,sans-serif }
      h1,h2,p { margin: 0 0 .6rem } h1,h2 { line-height: 1.2; letter-spacing: -.025em }
      main { display: grid; grid-template-columns: repeat(auto-fit,minmax(min(100%,33rem),1fr)); gap: 1.5rem; margin-top: 2rem }
      article { background: white; border-radius: 1rem; padding: 1.25rem } a { color: #006955; font-weight: 600 }
      .pair { display: grid; grid-template-columns: repeat(2,1fr); gap: .75rem; margin: 1rem 0 }
      img { display: block; width: 100%; margin-top: .5rem; border-radius: .6rem }
    </style>
    <h1>MOTD / Wallpaper Workshop</h1>
    <p>Native Android renders · $PHONE_WIDTH_DP × $PHONE_HEIGHT_DP dp · Tap a crop for full resolution · <a href="manifest.json">Recipes and measurements</a></p>
    <p>Custom backgrounds and inks can look identical in both themes. Join proofs shift only the motifs.</p>
    <p>Timings are host Canvas draws, not UI or device latency. Only the first design starts with cold caches.</p>
    <main>$cards</main></html>
    """.trimIndent()
