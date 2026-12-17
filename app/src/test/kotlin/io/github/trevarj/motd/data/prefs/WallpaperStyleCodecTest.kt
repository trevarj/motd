package io.github.trevarj.motd.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WallpaperStyleCodecTest {
    private val id = "00000000-0000-4000-8000-000000000022"
    private val navy = 0xff16395b.toInt()
    private val gold = 0xffedac52.toInt()
    private val gradient = WallpaperGradient(listOf(WallpaperGradientStop(0, navy), WallpaperGradientStop(100, gold)), -180)
    private val rocket = WallpaperPatternIcon("builtin:rocket", scale = 10)
    private val comet = WallpaperPatternIcon("builtin:comet", scale = 800, ink = gold)
    private val pattern =
        WallpaperPattern(
            layout = WallpaperPatternLayout.ROTATION_ONLY,
            seed = 41,
            size = 800,
            intensity = 72,
            icons = listOf(rocket, comet),
            texture = WallpaperTexture.GRAIN,
            gradient = gradient,
            adaptiveInk = true,
        )

    private fun library(recipe: WallpaperPattern) = WallpaperLibrary(designs = listOf(SavedWallpaperDesign(id, "Orbit", recipe)))

    @Test fun classicLibraryKeepsItsByteBudgetAndAcceptsOnlyTypedDefaults() {
        val old =
            """{"version":1,"designs":[{"id":"$id","name":"Orbit","pattern":{"layout":"RINGS","seed":41,"size":100,"density":77,"rotation":0,"variation":180,"intensity":72,"background":$navy,"ink":$gold,"icons":[{"assetId":"builtin:rocket","scale":null,"rotation":null,"weight":3,"ink":null,"filler":false}],"texture":"NONE"}}],"imports":[]}"""
        val decoded = decodeWallpaperLibrary(old)
        val recipe = decoded.designs.single().pattern
        assertNull(recipe.gradient)
        assertFalse(recipe.adaptiveInk)
        assertEquals(100, recipe.strokeWeight)
        assertNull(recipe.freestyleTemplate)
        assertEquals(old, encodeWallpaperLibrary(decoded))
        val explicit = old.replace("\"seed\":41", "\"seed\":41,\"gradient\":null,\"adaptiveInk\":false,\"strokeWeight\":100,\"freestyleTemplate\":null")
        assertEquals(decoded, decodeWallpaperLibrary(explicit))
        assertThrows(WallpaperLibraryException::class.java) { decodeWallpaperLibrary(explicit.replace("\"adaptiveInk\":false", "\"adaptiveInk\":\"false\"")) }
        assertThrows(WallpaperLibraryException::class.java) { decodeWallpaperLibrary(explicit.replace("\"strokeWeight\":100", "\"strokeWeight\":\"100\"")) }
    }

    @Test fun angularGradientsAndBothScaleLimitsSurvivePhotoAndChatResolution() {
        val fourStops = gradient.copy(stops = listOf(gradient.stops.first(), WallpaperGradientStop(1, gold), WallpaperGradientStop(99, navy), gradient.stops.last()), angle = 180)
        for (recipe in listOf(pattern, pattern.copy(gradient = fourStops, size = 10))) {
            val encoded = encodeWallpaperLibrary(library(recipe))
            val decoded = decodeWallpaperLibrary(encoded)
            val ref = WallpaperPatternRef(WallpaperPatternRefKind.SAVED, id)
            val photo = WallpaperSelection(ChatWallpaperPreset.PATTERN, intensity = 19, localImageName = "private.image", patternRef = ref)
            val appearance = AppearanceConfig(wallpaper = photo, wallpaperLibrary = decoded)
            assertEquals(WallpaperRenderSpec(photo, recipe), resolveWallpaper(appearance))
            val room = resolveWallpaper(appearance, WallpaperChatChoice(WallpaperChatChoiceKind.PATTERN, ref))
            assertEquals(recipe, room.pattern)
            assertNull(room.selection.localImageName)
            assertThrows(WallpaperLibraryException::class.java) { decodeWallpaperLibrary(encoded.replace("\"position\":0", "\"position\":\"0\"")) }
        }
    }

    @Test fun authoredFreestyleAndStrokeExtremesRoundTripAsWorkshopFiles() {
        val original = checkNotNull(WallpaperStarters.find("backchannel")).pattern
        for (weight in listOf(50, 100, 160, 300)) {
            val recipe = original.copy(strokeWeight = weight)
            assertEquals(recipe, decodeWallpaperLibrary(encodeWallpaperLibrary(library(recipe))).designs.single().pattern)
            val document = WallpaperDesignDocument("Chat Doodles", recipe)
            assertEquals(document, decodeWallpaperDesign(encodeWallpaperDesign(document)))
        }
    }

    @Test fun rejectsAmbiguousStylesAndInvalidGradientOrScaleRanges() {
        fun stops(vararg positions: Int) = gradient.copy(stops = positions.map { WallpaperGradientStop(it, navy) })
        val invalid =
            listOf(
                pattern.copy(size = 9),
                pattern.copy(size = 801),
                pattern.copy(strokeWeight = 49),
                pattern.copy(strokeWeight = 301),
                pattern.copy(freestyleTemplate = WallpaperFreestyleTemplate.BACKCHANNEL_V1),
                pattern.copy(icons = listOf(rocket.copy(scale = 9))),
                pattern.copy(icons = listOf(rocket.copy(scale = 801))),
                pattern.copy(background = gold),
                pattern.copy(ink = navy),
                pattern.copy(gradient = gradient.copy(angle = -181)),
                pattern.copy(gradient = gradient.copy(angle = 181)),
                pattern.copy(gradient = stops(0)),
                pattern.copy(gradient = stops(0, 25, 50, 75, 100)),
                pattern.copy(gradient = stops(1, 100)),
                pattern.copy(gradient = stops(0, 99)),
                pattern.copy(gradient = stops(0, 50, 50, 100)),
                pattern.copy(gradient = stops(0, 51, 49, 100)),
                pattern.copy(gradient = gradient.copy(stops = listOf(WallpaperGradientStop(0, 0x7f000000), gradient.stops.last()))),
            )
        for (recipe in invalid) {
            val error = assertThrows(WallpaperLibraryException::class.java) { encodeWallpaperLibrary(library(recipe)) }
            assertEquals(WallpaperLibraryReadError.INVALID, error.error)
        }
    }
}
