package io.github.trevarj.motd.ui.settings

import io.github.trevarj.motd.data.prefs.WallpaperGradient
import io.github.trevarj.motd.data.prefs.WallpaperGradientStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.random.Random

class WallpaperWorkshopColorsTest {
    private val uneven =
        WallpaperGradient(
            listOf(
                WallpaperGradientStop(0, 0xff102040.toInt()),
                WallpaperGradientStop(14, 0xff224466.toInt()),
                WallpaperGradientStop(100, 0xff88aacc.toInt()),
            ),
            angle = -70,
        )

    @Test fun addingAStopSplitsTheWidestGapWithoutChangingTheRamp() {
        val result = uneven.addStop()
        assertEquals(
            uneven.copy(stops = listOf(uneven.stops[0], uneven.stops[1], WallpaperGradientStop(57, 0xff557799.toInt()), uneven.stops[2])),
            result,
        )
    }

    @Test fun reversingMirrorsPositionsAsWellAsColors() {
        val reversed = uneven.reverseStops()
        assertEquals(listOf(0, 86, 100), reversed.stops.map { it.position })
        assertEquals(uneven.stops.reversed().map { it.color }, reversed.stops.map { it.color })
        assertEquals(uneven, reversed.reverseStops())
    }

    @Test fun shufflingRepeatedColorsStillChangesTheRampButNotTheStopsOrAngle() {
        val first = uneven.stops.first()
        val repeated = uneven.copy(stops = listOf(first, uneven.stops[1], first.copy(position = 87), first.copy(position = 100)))
        val random = Random(82)
        repeat(12) {
            val result = repeated.shuffleColors(random)
            assertNotEquals(repeated, result)
            assertEquals(repeated.angle, result.angle)
            assertEquals(repeated.stops.map { it.position }, result.stops.map { it.position })
            assertEquals(repeated.stops.map { it.color }.sorted(), result.stops.map { it.color }.sorted())
        }
    }
}
