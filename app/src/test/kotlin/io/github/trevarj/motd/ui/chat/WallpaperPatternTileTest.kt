package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.ImportedWallpaperIcon
import io.github.trevarj.motd.data.prefs.WallpaperCatalog
import io.github.trevarj.motd.data.prefs.WallpaperGradient
import io.github.trevarj.motd.data.prefs.WallpaperGradientStop
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternIcon
import io.github.trevarj.motd.data.prefs.WallpaperPatternLayout
import io.github.trevarj.motd.data.prefs.WallpaperPatternRef
import io.github.trevarj.motd.data.prefs.WallpaperPatternRefKind
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import io.github.trevarj.motd.data.prefs.WallpaperTexture
import io.github.trevarj.motd.data.prefs.resolveWallpaper
import io.github.trevarj.motd.ui.theme.motdThemeScheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperPatternTileTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dark = Color(0xFF132735)
    private val magenta = 0xFFC02372.toInt()
    private val green = 0xFF15C389.toInt()
    private val imports =
        listOf(
            outline("M12 11V13 M2 5H8V17H21 M17 3l5 3-5 4"),
            outline("M11 12H13 M4 3V9L19 19 M3 19H10 M19 4L22 8"),
        )
    private val fixture =
        WallpaperRenderSpec(
            WallpaperSelection(ChatWallpaperPreset.PATTERN),
            WallpaperPattern(
                seed = 0x4D4F5444,
                size = 150,
                density = 100,
                rotation = 25,
                variation = 47,
                background = dark.toArgb(),
                ink = magenta,
                icons = listOf(WallpaperPatternIcon(imports[0].id, 150, 15, 2), WallpaperPatternIcon(imports[1].id, 150, -35, 5, green)),
            ),
            imports,
        )

    @Test fun allLayoutsRepeatAcrossEdgesAndCorners() =
        runBlocking {
            val pattern = requireNotNull(fixture.pattern)
            val (lead, filler) = pattern.icons
            val twoRoles = pattern.copy(icons = listOf(lead, filler.copy(filler = true)))
            // Exact-pixel and fractional-pixel periods, both at fractional display densities.
            for (layout in WallpaperPatternLayout.entries) {
                for (density in listOf(1.125f, 1.341f)) {
                    val recipe = twoRoles.copy(layout = layout)
                    val period = 128f * density
                    val key = wallpaperPatternTileKey(recipe, Color.White, period)
                    val tile = requireNotNull(renderWallpaperPatternTile(context, key, fixture.imports))
                    val side = ceil(period * 3).toInt()
                    val tiled = blank(side, side, dark.toArgb())
                    val direct = blank(side, side, dark.toArgb())
                    val dx = 11f
                    val dy = 23f
                    val actualCanvas = Canvas(tiled)
                    actualCanvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), wallpaperPatternPaint(tile, period, 100, Offset(-dx, -dy)))
                    // Rasterize the vectors directly on the tile's pixel grid, then filter the
                    // whole periodic quilt once. Re-rasterizing vector edges at fractional device
                    // coordinates is not equivalent to filtering an already antialiased texture.
                    val quilt = blank(key.edge * 5, key.edge * 5)
                    val quiltCanvas = Canvas(quilt)
                    for (j in 0..4) {
                        for (i in 0..4) {
                            val saved = quiltCanvas.save()
                            quiltCanvas.translate((i * key.edge).toFloat(), (j * key.edge).toFloat())
                            drawWallpaperPatternPeriod(context, key, fixture.imports, quiltCanvas, key.edge.toFloat())
                            quiltCanvas.restoreToCount(saved)
                        }
                    }
                    // Leave a whole guard period before the origin so no sample sees the quilt's outer edge.
                    val bounds = RectF(-period - dx, -period - dy, 4 * period - dx, 4 * period - dy)
                    Canvas(direct).drawBitmap(quilt, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
                    quilt.recycle()
                    val actual = tiled.pixels()
                    val expected = direct.pixels()
                    assertTrue("$layout/$density lost ink", actual.count { it != dark.toArgb() } > actual.size / 100)
                    val error = meanRgbDelta(actual, expected)
                    assertTrue("$layout/$density repeat error $error", error < 0.35)
                    val outliers = actual.indices.count { rgbDelta(actual[it], expected[it]) > 12 }
                    assertTrue("$layout/$density repeated $outliers pixels incorrectly", outliers < actual.size / 1000)
                    tiled.recycle()
                    direct.recycle()
                }
            }

            // Scattered's interleaved grid includes (0,0) and both edges; staggered rows include the x seam.
            val seamPeriod = 576f
            for (layout in listOf(WallpaperPatternLayout.SCATTERED, WallpaperPatternLayout.DIAGONAL)) {
                val tile = requireNotNull(renderWallpaperPatternTile(context, wallpaperPatternTileKey(pattern.copy(layout = layout), Color.White, seamPeriod), imports))
                val seam = seamPeriod.toInt()
                val repeated = blank(2 * seam, 2 * seam)
                Canvas(repeated).drawRect(0f, 0f, 2 * seamPeriod, 2 * seamPeriod, wallpaperPatternPaint(tile, seamPeriod, 100))

                fun hasInk(
                    x: Int,
                    y: Int,
                ) = AndroidColor.alpha(repeated.getPixel(x, y)) > 0
                assertTrue("$layout missed the vertical joint", (4 until seam - 4).any { y -> hasInk(seam - 1, y) && hasInk(seam, y) })
                if (layout == WallpaperPatternLayout.SCATTERED) {
                    assertTrue("Scattered missed the horizontal joint", (4 until seam - 4).any { x -> hasInk(x, seam - 1) && hasInk(x, seam) })
                    for (y in seam - 1..seam) for (x in seam - 1..seam) assertTrue("Missing corner ink at $x,$y", hasInk(x, y))
                }
                repeated.recycle()
            }

            val period = 512f
            val key = wallpaperPatternTileKey(twoRoles.copy(layout = WallpaperPatternLayout.KALEIDOSCOPE), Color.White, period)
            val symmetricalTile = requireNotNull(renderWallpaperPatternTile(context, key, imports))
            val image = blank(key.edge, key.edge, dark.toArgb())
            Canvas(image).drawRect(0f, 0f, period, period, wallpaperPatternPaint(symmetricalTile, period, 100))
            val pixels = image.pixels()
            val n = key.edge
            var offAxisMatches = 0
            var reflectionError = 0L
            for (y in 0 until n / 2) {
                for (x in y + 5 until n / 2 - 5) {
                    val original = pixels[y * n + x]
                    val reflectedX = pixels[y * n + n - 1 - x]
                    val reflectedY = pixels[(n - 1 - y) * n + x]
                    val reflectedDiagonal = pixels[x * n + y]
                    val delta = rgbDelta(original, reflectedX) + rgbDelta(original, reflectedY) + rgbDelta(original, reflectedDiagonal)
                    reflectionError += delta
                    if ((original == magenta || original == green) && delta <= 6) offAxisMatches++
                }
            }
            assertTrue("Asymmetric glyphs did not mirror at off-axis points", offAxisMatches > 200)
            assertTrue("Kaleidoscope reflection error $reflectionError", reflectionError < n * n)
            image.recycle()

            val originalKey = wallpaperPatternTileKey(pattern, Color.Black, period)
            val original = requireNotNull(renderWallpaperPatternTile(context, originalKey, imports))
            for (changed in listOf(pattern.copy(seed = pattern.seed + 1), pattern.copy(layout = WallpaperPatternLayout.ROWS), pattern.copy(rotation = 55))) {
                val diff = requireNotNull(renderWallpaperPatternTile(context, wallpaperPatternTileKey(changed, Color.Black, period), imports))
                assertFalse("Geometry changes must affect pixels", original.sameAs(diff))
            }
        }

    @Test fun rotationOnlyTurnsAsymmetricLeadsAndFillersWithoutReflections() =
        runBlocking {
            val lead = WallpaperPatternIcon(imports[0].id, rotation = 13, ink = magenta)
            val filler = WallpaperPatternIcon(imports[1].id, rotation = -21, ink = green, filler = true)
            val pattern = WallpaperPattern(layout = WallpaperPatternLayout.ROTATION_ONLY, seed = 73, density = 100, icons = listOf(lead, filler))
            val tile = renderFixture(pattern)
            val pixels = tile.pixels()
            val n = tile.width
            val counts = wallpaperPackingReport(context, wallpaperPatternTileKey(pattern, Color.White, n.toFloat()), imports)
            for (placed in listOf(counts[0].anchors, counts[0].medium, counts[1].fillers)) {
                assertTrue("Expected complete four-member orbits: $placed", placed > 0 && placed % 4 == 0)
            }

            // Compare each pigment separately so a correct lead cannot hide broken filler orbits.
            for (leadInk in listOf(true, false)) {
                fun ink(pixel: Int) = if ((AndroidColor.red(pixel) > AndroidColor.green(pixel)) == leadInk) AndroidColor.alpha(pixel) else 0

                var total = 0L
                var turned = 0L
                var reflected = 0L
                for (y in 0 until n) {
                    for (x in 0 until n) {
                        val original = ink(pixels[y * n + x])
                        total += original
                        turned += abs(original - ink(pixels[x * n + n - 1 - y]))
                        reflected += abs(original - ink(pixels[y * n + n - 1 - x]))
                    }
                }
                assertTrue("Quarter-turn mismatch: $turned of $total", turned < total / 12)
                assertTrue("Rotation Only mirrored asymmetric artwork: $reflected of $total", reflected > total / 2)
            }
        }

    @Test fun rotatedGlyphsKeepTheirHandedness() =
        runBlocking {
            // Unequal arms distinguish a rotated L from a reflected one in all four orientations.
            val elbow = outline("M3 12V20H21")
            val icon = WallpaperPatternIcon(elbow.id, scale = 32, rotation = 0)
            val pattern = WallpaperPattern(layout = WallpaperPatternLayout.ROTATION_ONLY, seed = 59, density = 0, icons = listOf(icon))
            val key = wallpaperPatternTileKey(pattern, Color.White, 512f)
            val pixels = requireNotNull(renderWallpaperPatternTile(context, key, listOf(elbow))).pixels()
            val n = key.edge
            val directions = intArrayOf(1, -n, -1, n)

            fun ink(i: Int) = AndroidColor.alpha(pixels[i]) > 127

            // The long arm reaches 14px; only the short arm reaches 6px at a right angle.
            for (d in directions.indices) {
                val along = directions[d] * 14
                val across = directions[(d + 1) % 4] * 6
                var correct = 0
                var mirrored = 0
                for (y in 14 until n - 14) {
                    for (x in 14 until n - 14) {
                        val i = y * n + x
                        if (!ink(i) || !ink(i + along)) continue
                        if (ink(i + across)) correct++
                        if (ink(i - across)) mirrored++
                    }
                }
                assertTrue("Missing turn $d of the upright glyph", correct > 0)
                assertEquals("Backwards elbow at turn $d", 0, mirrored)
            }
        }

    @Test fun extremeScalesPackWithoutOverpaintingAtFractionalHighDensity() =
        runBlocking {
            val icons = listOf(WallpaperPatternIcon(imports[0].id), WallpaperPatternIcon(imports[1].id, filler = true))
            val ink = Color(0x80FFFFFF)
            for (layout in listOf(WallpaperPatternLayout.ROTATION_ONLY, WallpaperPatternLayout.FREESTYLE)) {
                val recipe = WallpaperPattern(layout = layout, seed = 73, density = 100, icons = icons)
                val period = wallpaperPatternPeriodDp(recipe) * 3.141f
                val regular = wallpaperPackingReport(context, wallpaperPatternTileKey(recipe.copy(size = 25), ink, period), imports)
                for (scale in listOf(10, 800)) {
                    val key = wallpaperPatternTileKey(recipe.copy(size = scale), ink, period)
                    val tile = requireNotNull(renderWallpaperPatternTile(context, key, imports))
                    val counts = wallpaperPackingReport(context, key, imports)
                    assertTrue("$layout $scale% lost visible artwork", tile.pixels().maxOf(AndroidColor::alpha) in 1..128)
                    assertTrue("$layout $scale% left no room for accents", counts[1].fillers > 0)
                    if (scale == 10) {
                        assertTrue("A micro pattern should close gaps between leads", counts[0].anchors > regular[0].anchors)
                        assertTrue("Closer spacing must not defeat the small scale", counts[0].maxRadius < regular[0].maxRadius)
                    } else {
                        assertTrue("Dense accents must leave room for large silhouettes", counts[0].maxRadius > 3 * regular[0].maxRadius)
                    }
                }
            }
        }

    @Test fun backchannelKeepsItsHandPlacedDetailsAndFourWayJoinWhenRepainted() =
        runBlocking {
            val original = checkNotNull(WallpaperStarters.find("backchannel")).pattern
            val period = wallpaperPatternPeriodDp(original)
            assertEquals(896f, period, 0f)
            assertEquals(512f, wallpaperPatternPeriodDp(WallpaperStarters.classic.pattern), 0f)
            val colored =
                original.copy(
                    intensity = 65,
                    texture = WallpaperTexture.GRAIN,
                    background = dark.toArgb(),
                    icons =
                        original.icons.map {
                            when (it.assetId) {
                                "builtin:graffiti-daisy" -> it.copy(ink = AndroidColor.RED)
                                "builtin:home-key" -> it.copy(ink = AndroidColor.GREEN)
                                "builtin:gamepad" -> it.copy(ink = AndroidColor.BLUE)
                                else -> it
                            }
                        },
                )
            val neutral = wallpaperPatternTileKey(colored, Color.White, period)
            val heavy = wallpaperPatternTileKey(colored.copy(strokeWeight = 300), Color.White, period)
            assertEquals(wallpaperPatternTileKey(original, Color.White, period).geometry, heavy.geometry)
            val counts = wallpaperPackingReport(context, heavy, emptyList())
            assertEquals(917, counts.sumOf { it.anchors + it.medium + it.fillers })
            assertTrue(counts.all { it.anchors + it.medium + it.fillers > 0 })

            fun Bitmap.hasColor(
                color: Int,
                x: Int,
                y: Int,
            ): Boolean {
                for (row in maxOf(0, y - 17)..minOf(height - 1, y + 17)) {
                    for (col in maxOf(0, x - 17)..minOf(width - 1, x + 17)) {
                        val pixel = getPixel(col, row)
                        if (AndroidColor.alpha(pixel) > 32 && (pixel or AndroidColor.BLACK) == color) return true
                    }
                }
                return false
            }

            val normal = checkNotNull(renderWallpaperPatternTile(context, neutral, emptyList()))
            val thicker = checkNotNull(renderWallpaperPatternTile(context, heavy, emptyList()))
            for (tile in listOf(normal, thicker)) {
                assertTrue("Missing key beneath the logo", tile.hasColor(AndroidColor.GREEN, 239, 282))
                assertTrue("Missing gamepad beside the skull", tile.hasColor(AndroidColor.BLUE, 360, 400))
                for (x in listOf(0, tile.width)) {
                    for (y in listOf(0, tile.height)) {
                        assertTrue("Missing part of the daisy at $x,$y", tile.hasColor(AndroidColor.RED, x, y))
                    }
                }
            }
            assertTrue(thicker.pixels().sumOf(AndroidColor::alpha) > normal.pixels().sumOf(AndroidColor::alpha))
            val gamepad = colored.icons.indexOfFirst { it.assetId == "builtin:gamepad" }
            val changed = colored.copy(icons = colored.icons.mapIndexed { i, icon -> if (i == gamepad) icon.copy(scale = 10) else icon })
            val edited = wallpaperPackingReport(context, wallpaperPatternTileKey(changed, Color.White, period), emptyList())
            assertTrue("A fixed 10% gamepad must replace the authored copies", edited[gamepad].maxRadius in 0.1..8.0)
        }

    @Test fun freestyleScattersBothRolesAndHonorsFixedSizeAndRotation() =
        runBlocking {
            val vectors = Array(imports.size) { loadWallpaperGlyph(context, imports[it].id, imports[it]) }
            val lead = WallpaperPatternIcon(imports[0].id)
            val filler = WallpaperPatternIcon(imports[1].id, rotation = -18, scale = 90, filler = true)
            val recipe = WallpaperPattern(layout = WallpaperPatternLayout.FREESTYLE, seed = 73, density = 100, rotation = 7, variation = 80, icons = listOf(lead, filler))

            suspend fun scatter(pattern: WallpaperPattern) = freestyleLayout(context, pattern.placementGeometry(), WallpaperPens(vectors)).stamps

            val dense = scatter(recipe)
            val sparse = scatter(recipe.copy(density = 0))
            assertTrue("Zero density should remove accents, not the subjects", sparse.isNotEmpty() && sparse.all { it.icon == 0 })
            assertTrue("Auto needs both large subjects and smaller echoes", sparse.maxOf { it.side } > 2 * sparse.minOf { it.side })
            assertTrue(sparse.any { it.rotation < 7f } && sparse.any { it.rotation > 7f })
            assertTrue(
                sparse.indices.all { i ->
                    val a = sparse[i]
                    val b = dense[i]
                    a.x == b.x && a.y == b.y && a.side == b.side && a.rotation == b.rotation
                },
            )
            assertTrue("Auto must respect zero variation", scatter(recipe.copy(variation = 0)).all { it.rotation == if (it.icon == 0) 7f else -11f })
            val accents = dense.filter { it.icon == 1 }
            assertTrue(accents.isNotEmpty() && accents.all { it.rotation == -11f && it.side == accents.first().side })
            val rerolled = scatter(recipe.copy(seed = -73))
            assertTrue(rerolled.first().x != dense.first().x && rerolled.first().y != dense.first().y)

            // This mix has one subject per role. Even a repeat across a seam must not crowd its neighbor.
            val period = wallpaperPatternPeriodDp(recipe)
            for (i in dense.indices) {
                val a = dense[i]
                for (j in 0 until i) {
                    val b = dense[j]
                    if (a.icon != b.icon) continue
                    val dx = abs(a.x - b.x).let { minOf(it, period - it) }
                    val dy = abs(a.y - b.y).let { minOf(it, period - it) }
                    val side = maxOf(a.side, b.side)
                    assertTrue("Close repeat across a joint or inside the tile", dx * dx + dy * dy >= side * side)
                }
            }
        }

    @Test fun strokeWeightChangesLegacyInkWithoutRepackingOrRescalingTheGlyph() =
        runBlocking {
            val line = outline("M3 12H21")
            val recipe =
                WallpaperPattern(
                    layout = WallpaperPatternLayout.ROWS,
                    seed = 117,
                    variation = 0,
                    density = 0,
                    icons = listOf(WallpaperPatternIcon(line.id, scale = 100)),
                )
            val stats = WallpaperRenderStats()

            suspend fun paint(weight: Int): IntArray {
                val key = wallpaperPatternTileKey(recipe.copy(strokeWeight = weight), Color.White, 512f)
                val tile = blank(key.edge, key.edge)
                drawWallpaperPatternPeriod(context, key, listOf(line), Canvas(tile), key.edge.toFloat(), stats)
                return tile.pixels().also { tile.recycle() }
            }

            val thin = paint(50)
            val normal = paint(100)
            val thick = paint(300)
            assertTrue("Stroke edits must reuse the placement", stats.layoutHits >= 2)
            assertTrue(thin.sumOf(AndroidColor::alpha) < normal.sumOf(AndroidColor::alpha))
            assertTrue(normal.sumOf(AndroidColor::alpha) < thick.sumOf(AndroidColor::alpha))

            // A thicker rounded cap extends beyond the original endpoints. Normalizing the
            // variant's radius instead would shrink the entire drawing back to its old width.
            fun width(pixels: IntArray): Int = (0 until 70).count { AndroidColor.alpha(pixels[36 * 512 + it]) > 127 }

            assertTrue(width(thin) < width(normal) && width(normal) < width(thick))
        }

    @Test fun densityAddsFillersWithoutMovingOrShrinkingLeads() =
        runBlocking {
            val lead = WallpaperPatternIcon(imports[0].id, scale = 175, rotation = 0, ink = magenta)
            val filler = WallpaperPatternIcon(imports[1].id, ink = green, filler = true)
            val recipe = WallpaperPattern(seed = 73, density = 0, icons = listOf(lead, filler))

            fun Int.isLeadInk() = AndroidColor.alpha(this) != 0 && AndroidColor.red(this) > AndroidColor.green(this)

            val sparse = renderFixture(recipe).pixels()
            val medium = renderFixture(recipe.copy(density = 50)).pixels()
            val dense = renderFixture(recipe.copy(density = 100)).pixels()
            val leadPixels = sparse.count { it.isLeadInk() }
            assertTrue("Lead motifs must be visible", leadPixels > 1000)
            val changedLeadPixels = sparse.indices.count { (sparse[it].isLeadInk() || dense[it].isLeadInk()) && sparse[it] != dense[it] }
            assertEquals("Filler may not cover or resize lead artwork", 0, changedLeadPixels)
            assertTrue("Minimum density must leave all filler ink out", sparse.none { AndroidColor.green(it) > AndroidColor.red(it) })
            val mediumFillerInk = medium.count { AndroidColor.green(it) > AndroidColor.red(it) }
            assertTrue("Medium density must add visible filler ink", mediumFillerInk > 500)
            assertTrue("Maximum density must close more gaps", dense.count { AndroidColor.green(it) > AndroidColor.red(it) } > mediumFillerInk)
            val changedLeadPixelsAtMedium = sparse.indices.count { (sparse[it].isLeadInk() || medium[it].isLeadInk()) && sparse[it] != medium[it] }
            assertEquals("Refinement must also preserve lead artwork at medium density", 0, changedLeadPixelsAtMedium)
            val fillersOnly = renderFixture(recipe.copy(icons = listOf(filler))).pixels()
            assertTrue("A mix of fillers alone still draws at minimum density", fillersOnly.any { it != 0 })

            val automaticLead = recipe.copy(icons = listOf(lead.copy(scale = null), filler))
            val automaticSparse = renderFixture(automaticLead).pixels()
            val automaticDense = renderFixture(automaticLead.copy(density = 100)).pixels()
            assertTrue("Larger gaps should fit medium copies of Auto leads", automaticDense.count { it.isLeadInk() } > automaticSparse.count { it.isLeadInk() })
            assertTrue("Gap filling must preserve the original Auto leads", automaticSparse.indices.all { automaticSparse[it] == 0 || automaticSparse[it] == automaticDense[it] })

            suspend fun counts(density: Int) = wallpaperPackingReport(context, wallpaperPatternTileKey(automaticLead.copy(density = density), Color.White, 512f), imports)

            val sparseCounts = counts(0)
            val denseCounts = counts(100)
            // Scattered has an anchor on the four-way join: its four rendered pieces count once.
            assertEquals(12 * 12, sparseCounts[0].anchors)
            assertEquals(sparseCounts[0].anchors, denseCounts[0].anchors)
            assertEquals(0, sparseCounts[0].medium)
            assertTrue(denseCounts[0].medium > 0)
            assertEquals(0, denseCounts[0].fillers)
            assertTrue(denseCounts[1].fillers > 0)
            assertEquals(0, denseCounts[1].anchors + denseCounts[1].medium)
        }

    @Test fun automaticFillersUseOpenSpaceWithoutOverpainting() =
        runBlocking {
            val filler = WallpaperPatternIcon(imports[1].id, filler = true)
            // Same seed, 72 filler stamps and 512dp tile. Alpha mass measures actual
            // vector coverage, not the area of the disks used for collision checks.
            val recipe = WallpaperPattern(seed = 73, density = 0, icons = listOf(filler))
            val auto = renderFixture(recipe).pixels().sumOf(AndroidColor::alpha)
            val fixed = renderFixture(recipe.copy(icons = listOf(filler.copy(scale = 100)))).pixels().sumOf(AndroidColor::alpha)
            assertTrue("Auto underfilled open gaps: $auto vs $fixed", auto > fixed * 1.85)

            // Each imported motif is a single drawPath. Two half-opacity stamps
            // on the same sample exceed alpha 128, even if they're the same icon.
            val mixed = listOf(WallpaperPatternIcon(imports[0].id), filler)
            for (layout in WallpaperPatternLayout.entries.filterNot { it == WallpaperPatternLayout.RINGS }) {
                val dense = recipe.copy(layout = layout, size = 175, density = 100, icons = mixed)
                for (edge in listOf(wallpaperPatternPeriodDp(dense), 1536f)) {
                    val key = wallpaperPatternTileKey(dense, Color(0x80FFFFFF), edge)
                    val tile = requireNotNull(renderWallpaperPatternTile(context, key, imports))
                    assertEquals("Overlapping stamps or wrapped copies in $layout at $edge px", 128, tile.pixels().maxOf(AndroidColor::alpha))
                }
            }
        }

    @Test fun refinementFillsTheVisibleGapInDeepSpaceAtMediumDensity() =
        runBlocking {
            val recipe = checkNotNull(WallpaperStarters.find("deep-space")).pattern.copy(density = 50)
            val key = wallpaperPatternTileKey(recipe, Color.White, 512f)
            val tile = requireNotNull(renderWallpaperPatternTile(context, key, emptyList()))
            val pixels = tile.pixels()
            val nearestInk =
                pixels.indices.minOf { i ->
                    val dx = i % tile.width - 305
                    val dy = i / tile.width - 181
                    if (AndroidColor.alpha(pixels[i]) > 31) dx * dx + dy * dy else Int.MAX_VALUE
                }
            assertTrue("The original open gap was left unfilled: squared distance $nearestInk", nearestInk <= 17 * 17)
        }

    @Test fun largerScaleAddsVisibleInkAndExplicitAnglesIgnoreRandomRotation() =
        runBlocking {
            val icon = WallpaperPatternIcon(imports[0].id, scale = 25, rotation = 0)
            val recipe = WallpaperPattern(layout = WallpaperPatternLayout.ROWS, seed = 42, density = 0, variation = 0, icons = listOf(icon))

            val small = renderFixture(recipe)
            val largeIcon = icon.copy(scale = 250)
            val large = recipe.copy(icons = listOf(largeIcon))
            val upright = renderFixture(large)
            val smallInk = small.pixels().sumOf(AndroidColor::alpha)
            val largeInk = upright.pixels().sumOf(AndroidColor::alpha)
            assertTrue("At maximum scale, ink coverage $largeInk should exceed four times $smallInk", largeInk > 4 * smallInk)
            val fullVariation = large.copy(variation = 180)
            assertTrue("A fixed zero angle must stay upright even at full variation", upright.sameAs(renderFixture(fullVariation)))
            val auto = fullVariation.copy(icons = listOf(largeIcon.copy(rotation = null)))
            assertFalse("Automatic rotation must vary the asymmetric glyph", upright.sameAs(renderFixture(auto)))
        }

    @Test fun scaleExtremesChangeTheLengthOfIndividualStrokes() =
        runBlocking {
            val stroke = outline("M3 12H21")
            val icon = WallpaperPatternIcon(stroke.id, rotation = 0)
            val recipe = WallpaperPattern(layout = WallpaperPatternLayout.ROWS, seed = 42, density = 0, variation = 0, icons = listOf(icon))

            suspend fun longestStroke(pattern: WallpaperPattern): Int {
                val key = wallpaperPatternTileKey(pattern, Color.White, 512f)
                val bitmap = requireNotNull(renderWallpaperPatternTile(context, key, listOf(stroke)))
                val pixels = bitmap.pixels()
                var longest = 0
                for (y in 0 until bitmap.height) {
                    var run = 0
                    for (x in 0 until bitmap.width) {
                        run = if (AndroidColor.alpha(pixels[y * bitmap.width + x]) > 127) run + 1 else 0
                        longest = maxOf(longest, run)
                    }
                }
                return longest
            }

            for (filler in listOf(false, true)) {
                val fixed = icon.copy(filler = filler)

                suspend fun atScale(scale: Int) = longestStroke(recipe.copy(icons = listOf(fixed.copy(scale = scale))))

                val tiny = atScale(10)
                assertTrue("10% fixed scale must remain visible and smaller than 25% (filler=$filler)", tiny > 0 && tiny < atScale(25))
                val previous = atScale(250)
                val larger = atScale(400)
                assertTrue("400% fixed scale must make larger motifs (filler=$filler): $previous → $larger", larger > previous * 1.15)
                assertTrue("800% fixed scale must exceed 400% (filler=$filler)", atScale(800) > larger * 1.15)
            }
            val tiny = longestStroke(recipe.copy(size = 10))
            assertTrue("10% overall scale must remain visible and smaller than 25%", tiny > 0 && tiny < longestStroke(recipe.copy(size = 25)))
            val previous = longestStroke(recipe.copy(size = 250))
            val larger = longestStroke(recipe.copy(size = 400))
            assertTrue("400% overall scale must make larger motifs: $previous → $larger", larger > previous * 1.15)
            assertTrue("800% overall scale must exceed 400%", longestStroke(recipe.copy(size = 800)) > larger * 1.15)
        }

    @Test fun paintUsesExactFixedColorsAndDoesNotBakeIntensityOrBackground() =
        runBlocking {
            val recipe = requireNotNull(fixture.pattern).copy(layout = WallpaperPatternLayout.ROWS, density = 0, rotation = 0, variation = 0)
            val period = 512f
            val key = wallpaperPatternTileKey(recipe, Color.White, period)
            val textured = recipe.copy(intensity = 73, background = AndroidColor.WHITE, texture = WallpaperTexture.SPECKS)
            assertEquals(key, wallpaperPatternTileKey(textured, Color.Black, period))
            val gradient = WallpaperGradient(stops = listOf(WallpaperGradientStop(0, magenta), WallpaperGradientStop(100, green)), angle = -35)
            val blended = recipe.copy(background = null, gradient = gradient, ink = null, adaptiveInk = true)
            assertEquals(key.geometry, wallpaperPatternTileKey(blended, Color.White, period).geometry)
            val recolored = wallpaperPatternTileKey(recipe.copy(icons = recipe.icons.map { it.copy(ink = AndroidColor.RED) }), Color.Black, period)
            assertEquals(key.geometry, recolored.geometry)
            assertFalse(key == recolored)
            assertEquals(1536, wallpaperPatternTileKey(recipe, Color.Black, 1587.3f).edge)
            assertNull(renderWallpaperPatternTile(context, key, emptyList()))
            val tile = requireNotNull(renderWallpaperPatternTile(context, key, imports))
            val full = tile.pixels()
            val base = requireNotNull(recipe.background)
            val image = blank(key.edge, key.edge, base)
            val paint = wallpaperPatternPaint(tile, period, 73)
            Canvas(image).drawRect(0f, 0f, period, period, paint)
            assertEquals(186, paint.alpha)
            for (ink in listOf(magenta, green, AndroidColor.TRANSPARENT)) {
                val point = full.indexOf(ink)
                assertTrue("Missing exact ink $ink", point >= 0)
                val expected = if (ink == AndroidColor.TRANSPARENT) base else blend(ink, base, paint.alpha)
                assertTrue("Fixed background/pigment or uniform intensity changed", rgbDelta(expected, image.getPixel(point % key.edge, point / key.edge)) <= 3)
            }
            image.recycle()
        }

    @Test fun bundledTexturesRepeatAndStayWithinTheContrastBudget() =
        runBlocking {
            assertNull(loadWallpaperTexture(context, WallpaperTexture.NONE))
            val period = 128
            val proof = blank(2 * period, 2 * period)
            val canvas = Canvas(proof)
            for (texture in WallpaperTexture.entries) {
                if (texture == WallpaperTexture.NONE) continue
                val bitmap = requireNotNull(loadWallpaperTexture(context, texture))
                val alpha = bitmap.pixels().maxOf(AndroidColor::alpha)
                assertTrue("$texture exceeds the contrast budget or has no ink: $alpha", alpha in 1..WALLPAPER_TEXTURE_MAX_ALPHA)
                val paint = wallpaperPatternPaint(bitmap, period.toFloat(), 100)
                for (base in listOf(AndroidColor.WHITE, AndroidColor.BLACK)) {
                    proof.eraseColor(base)
                    val saved = canvas.save()
                    canvas.translate(-5f, -31f)
                    canvas.drawRect(0f, 0f, 2f * period + 5f, 2f * period + 31f, paint)
                    canvas.restoreToCount(saved)
                    val pixels = proof.pixels()
                    assertTrue("$texture isn't visible over $base", pixels.count { it != base } > pixels.size / 200)
                    for (y in 0 until period) {
                        for (x in 0 until period) {
                            val a = y * proof.width + x
                            assertEquals(pixels[a], pixels[a + period])
                            assertEquals(pixels[a], pixels[a + period * proof.width])
                            assertEquals(pixels[a], pixels[a + period * proof.width + period])
                        }
                    }
                }
            }
            proof.recycle()
        }

    @Test fun allCatalogMotifsAndStarterProofsRender() =
        runBlocking {
            val iconBitmap = blank(96, 96)
            val iconCanvas = Canvas(iconBitmap)
            val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (entry in WallpaperCatalog.entries(context)) {
                iconBitmap.eraseColor(AndroidColor.TRANSPARENT)
                val glyph = loadWallpaperGlyph(context, entry.id, null)
                val saved = iconCanvas.save()
                val scale = 84f / maxOf(glyph.width, glyph.height)
                iconCanvas.translate((96f - glyph.width * scale) / 2, (96f - glyph.height * scale) / 2)
                iconCanvas.scale(scale, scale)
                glyph.draw(iconCanvas, AndroidColor.WHITE, glyphPaint)
                iconCanvas.restoreToCount(saved)
                assertTrue("${entry.id} did not draw ink", iconBitmap.pixels().any { AndroidColor.alpha(it) > 0 })
            }
            iconBitmap.recycle()

            for (darkTheme in listOf(false, true)) {
                val scheme = motdThemeScheme(darkTheme)
                for (starter in WallpaperStarters.entries) {
                    val ref = WallpaperPatternRef(WallpaperPatternRefKind.STARTER, starter.id)
                    val spec = resolveWallpaper(AppearanceConfig(wallpaper = WallpaperSelection(ChatWallpaperPreset.PATTERN, patternRef = ref)))
                    assertEquals(starter.pattern, spec.pattern)
                    val key = wallpaperPatternTileKey(starter.pattern, scheme.onSurfaceVariant, wallpaperPatternPeriodDp(starter.pattern))
                    val bitmap = requireNotNull(renderWallpaperPatternTile(context, key, spec.imports))
                    val pixels = bitmap.pixels()
                    val covered = pixels.count { AndroidColor.alpha(it) > 31 }
                    assertTrue("${starter.id} lacked visible strokes", covered > pixels.size / 150)
                    if (starter.id == "motd") {
                        val inkCoverage = pixels.sumOf { AndroidColor.alpha(it).toLong() } / (255.0 * pixels.size)
                        assertTrue("MOTD Classic must use at least 20.5% ink: $inkCoverage", inkCoverage >= 0.205)
                    }
                    assertTrue("${starter.id} covered the entire backdrop", pixels.count { it == AndroidColor.TRANSPARENT } > pixels.size / 2)
                }
            }
        }

    private suspend fun renderFixture(pattern: WallpaperPattern): Bitmap {
        val key = wallpaperPatternTileKey(pattern, Color.White, 512f)
        return requireNotNull(renderWallpaperPatternTile(context, key, imports))
    }

    private fun blank(
        width: Int,
        height: Int,
        argb: Int = AndroidColor.TRANSPARENT,
    ): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { if (argb != AndroidColor.TRANSPARENT) eraseColor(argb) }

    private fun Bitmap.pixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun rgbDelta(
        first: Int,
        second: Int,
    ): Int =
        abs(AndroidColor.red(first) - AndroidColor.red(second)) +
            abs(AndroidColor.green(first) - AndroidColor.green(second)) +
            abs(AndroidColor.blue(first) - AndroidColor.blue(second))

    private fun meanRgbDelta(
        first: IntArray,
        second: IntArray,
    ): Double {
        var sum = 0L
        for (i in first.indices) sum += rgbDelta(first[i], second[i])
        return sum / (first.size * 3.0)
    }

    private fun blend(
        ink: Int,
        base: Int,
        alpha: Int,
    ): Int {
        fun component(
            source: Int,
            destination: Int,
        ) = (destination + (source - destination) * alpha / 255f).roundToInt()
        return AndroidColor.rgb(
            component(AndroidColor.red(ink), AndroidColor.red(base)),
            component(AndroidColor.green(ink), AndroidColor.green(base)),
            component(AndroidColor.blue(ink), AndroidColor.blue(base)),
        )
    }

    private fun outline(path: String): ImportedWallpaperIcon {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="black" stroke-width="4" stroke-linecap="round"><path d="$path"/></svg>"""
        val digest = MessageDigest.getInstance("SHA-256").digest(svg.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        return ImportedWallpaperIcon("svg:$digest", "Asymmetric outline", svg)
    }
}
