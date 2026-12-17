package io.github.trevarj.motd.data.prefs

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperDesignDocumentTest {
    private val compact =
        """{"format":"motd-wallpaper","version":1,"name":"Old","pattern":{"layout":"RINGS","seed":44,"icons":[{"assetId":"builtin:rocket","rotation":-15}]}}"""
    private val outline =
        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" stroke="black" fill="none"><circle cx="12" cy="12" r="8"/></svg>"""

    @Test fun sharingOneDesignKeepsAuthoredColorsAndOnlyItsReferencedArtwork() {
        val motif = asset(outline)
        val other = asset(outline.replace("r=\"8\"", "r=\"7\""))
        val pattern =
            WallpaperPattern(
                layout = WallpaperPatternLayout.ROTATION_ONLY,
                seed = Int.MIN_VALUE,
                size = 800,
                texture = WallpaperTexture.LINEN,
                gradient =
                    WallpaperGradient(
                        listOf(
                            WallpaperGradientStop(0, 0xff001122.toInt()),
                            WallpaperGradientStop(40, 0xff334455.toInt()),
                            WallpaperGradientStop(100, 0xffccaa88.toInt()),
                        ),
                        angle = -63,
                    ),
                adaptiveInk = true,
                icons =
                    listOf(
                        WallpaperPatternIcon("builtin:gamepad", ink = 0xffaabbcc.toInt()),
                        WallpaperPatternIcon(motif.id, scale = 10, rotation = 175, filler = true),
                    ),
            )
        val selected = SavedWallpaperDesign("00000000-0000-4000-8000-000000000001", "Sky: {\"夜\"}, [blue]", pattern)
        val separate = SavedWallpaperDesign("00000000-0000-4000-8000-000000000002", "Unrelated", WallpaperPattern(seed = 2, icons = listOf(WallpaperPatternIcon(other.id))))
        val library = WallpaperLibrary(designs = listOf(selected, separate), imports = listOf(other, motif))
        val bytes = encodeWallpaperDesign(library.wallpaperDesignDocument(selected.id))
        val text = bytes.decodeToString()
        for (privateData in listOf(selected.id, separate.id, separate.name, other.id, motif.name)) {
            assertFalse(text.contains(privateData))
        }
        val imported = decodeWallpaperDesign(bytes)
        assertEquals(selected.name, imported.name)
        assertEquals(pattern, imported.pattern)
        assertEquals(motif.id, imported.imports.single().id)
        assertEquals(outline, imported.imports.single().svg)
        assertArrayEquals(bytes, encodeWallpaperDesign(imported))
        assertThrows(IllegalArgumentException::class.java) { library.wallpaperDesignDocument("deleted") }
    }

    @Test fun compactLegacyRecipeKeepsItsAnglesAndThemeDefaults() {
        val document = decodeWallpaperDesign(compact.encodeToByteArray())
        val expected =
            WallpaperPattern(
                layout = WallpaperPatternLayout.RINGS,
                seed = 44,
                icons = listOf(WallpaperPatternIcon("builtin:rocket", rotation = -15)),
            )
        assertEquals(WallpaperDesignDocument("Old", expected), document)
        assertEquals(document, decodeWallpaperDesign(encodeWallpaperDesign(document)))
    }

    @Test fun rejectsUnknownSchemaCoercionAmbiguousKeysAndMalformedUnicode() {
        val invalid =
            listOf(
                compact.replace("motd-wallpaper", "motd-palette"),
                compact.replace("\"version\":1,", ""),
                compact.replace("\"version\":1", "\"version\":2"),
                compact.replace("\"version\":1", "\"version\":\"1\""),
                compact.replace("\"seed\":44", "\"seed\":\"44\""),
                compact.replace("\"seed\":44", "\"seed\":31,\"\\u0073eed\":44"),
                compact.replace("\"pattern\":", "\"id\":\"local\",\"pattern\":"),
                compact.replace("\"layout\":", "\"localImageName\":\"private.png\",\"layout\":"),
                compact.replace("builtin:rocket", "builtin:unknown"),
                compact.replace("builtin:rocket", "content://motifs/1"),
                compact.replace("Old", "\\ud800"),
                compact.replace("Old", " "),
                compact + compact,
                "[".repeat(16_384) + "]".repeat(16_384),
            )
        for (json in invalid) {
            assertThrows(IllegalArgumentException::class.java) { decodeWallpaperDesign(json.encodeToByteArray()) }
        }
        val malformed = compact.encodeToByteArray().apply { this[compact.indexOf("Old")] = 0xff.toByte() }
        assertThrows(IllegalArgumentException::class.java) { decodeWallpaperDesign(malformed) }
    }

    @Test fun theOnlyAllowedAttachmentsAreVerifiedOutlinesReferencedExactlyOnce() {
        val icon = asset(outline)
        val external = asset(outline.replace("<circle ", "<circle href=\"https://example.invalid/icon.svg\" "))
        val unused = asset(outline.replace("r=\"8\"", "r=\"4\""))
        val tampered = icon.copy(svg = unused.svg)

        fun entry(asset: ImportedWallpaperIcon) = """{"id":"${asset.id}","svg":${wallpaperJson.encodeToString(asset.svg)}}"""

        fun file(
            id: String,
            vararg attached: ImportedWallpaperIcon,
        ): ByteArray {
            val entries = attached.joinToString(",", transform = ::entry)
            return compact
                .replace("builtin:rocket", id)
                .replace("\"pattern\":", "\"imports\":[$entries],\"pattern\":")
                .encodeToByteArray()
        }
        val invalid =
            listOf(
                file(icon.id),
                file(icon.id, unused),
                file(icon.id, icon, unused),
                file(icon.id, icon, icon),
                file(icon.id, tampered),
                file(external.id, external),
                file("builtin:rocket", icon.copy(id = "builtin:rocket")),
            )
        for (bytes in invalid) assertThrows(IllegalArgumentException::class.java) { decodeWallpaperDesign(bytes) }
        val document = decodeWallpaperDesign(file(icon.id, icon))
        for (assets in listOf(emptyList(), listOf(icon, unused), listOf(tampered))) {
            assertThrows(IllegalArgumentException::class.java) { encodeWallpaperDesign(document.copy(imports = assets)) }
        }
    }

    @Test fun byteBudgetIncludesWhitespaceAndStopsReadingAfterOneExtraByte() {
        val accepted = compact.padEnd(MAX_WALLPAPER_DESIGN_BYTES).encodeToByteArray()
        val source =
            object : ByteArrayInputStream(accepted) {
                private var stalled = true

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int {
                    if (!stalled) return super.read(b, off, len)
                    stalled = false
                    return 0
                }
            }
        assertEquals("Old", decodeWallpaperDesign(readWallpaperDesignBytes(source)).name)
        val oversized = accepted + ByteArray(9) { ' '.code.toByte() }
        val stream = ByteArrayInputStream(oversized)
        assertThrows(IllegalArgumentException::class.java) { readWallpaperDesignBytes(stream) }
        assertEquals(8, stream.available())
        assertThrows(IllegalArgumentException::class.java) { decodeWallpaperDesign(oversized) }
    }

    private fun asset(svg: String): ImportedWallpaperIcon {
        val hash = MessageDigest.getInstance("SHA-256").digest(svg.encodeToByteArray()).toHexString()
        return ImportedWallpaperIcon("svg:$hash", "private-provider-filename", svg)
    }
}
