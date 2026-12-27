package io.github.trevarj.motd.data.sync

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.PrunableRoom
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.HistoryRetention
import io.github.trevarj.motd.data.prefs.MAX_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.MIN_CUSTOM_RETENTION_ROWS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The planner must invert itself: the cap solved for a size target projects back within that target. */
class DatabaseProfileTest {
    // 1 000 bytes per row; 200 fixed rows; one busy channel, one quiet one, one direct-message room.
    private val profile =
        DatabaseProfile(
            liveBytes = 1_000L * 10_200,
            totalRows = 10_200,
            rooms =
                listOf(
                    PrunableRoom(BufferType.CHANNEL, 8_000, 0),
                    PrunableRoom(BufferType.CHANNEL, 100, 0),
                    PrunableRoom(BufferType.QUERY, 1_900, 0),
                ),
        )

    private fun DatabaseProfile.projectedBytes(rows: Int) = estimate(HistoryPolicy(HistoryRetention.CUSTOM, rows)).projectedBytes

    @Test
    fun presetsUseTheirActualDmCapsAndSplitExcessByCategory() {
        val snapshot =
            DatabaseProfile(
                liveBytes = 60_000_000,
                totalRows = 60_000,
                rooms = listOf(PrunableRoom(BufferType.CHANNEL, 10_000, 4_000), PrunableRoom(BufferType.QUERY, 49_000, 23_000)),
            )
        val compact = snapshot.estimate(HistoryPolicy(HistoryRetention.COMPACT, 1_000))
        assertEquals(5_700L + 24_000, compact.chatAndOther)
        assertEquals(3_700L + 21_000, compact.presence)
        assertEquals(5_600_000L, compact.projectedBytes)
        val generous = snapshot.estimate(HistoryPolicy(HistoryRetention.GENEROUS, 1_000))
        assertEquals(1_000L + 6_000, generous.chatAndOther)
        assertEquals(3_000L, generous.presence)
        assertEquals(50_000_000L, generous.projectedBytes)
        assertEquals(0L, snapshot.estimate(HistoryPolicy(HistoryRetention.OFF, 50)).overLimit)
    }

    @Test
    fun customMinimumIsExplicitAndLegacyLargeDmLimitsCannotWrap() {
        assertEquals(550_000L, profile.minimumBytes)
        assertEquals(MIN_CUSTOM_RETENTION_ROWS, profile.channelRowsFor(profile.minimumBytes))
        assertNull(profile.channelRowsFor(profile.minimumBytes - 1))
        val legacy = HistoryPolicy(HistoryRetention.CUSTOM, Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE, legacy.queryRows)
        assertEquals(0L, profile.estimate(legacy).overLimit)
        val huge = DatabaseProfile(3_000_000_000L, Int.MAX_VALUE.toLong(), listOf(PrunableRoom(BufferType.CHANNEL, Int.MAX_VALUE, 0)))
        assertEquals(MAX_CUSTOM_RETENTION_ROWS, huge.channelRowsFor(Long.MAX_VALUE))
    }

    @Test
    fun projectionCapsEachRoomAndKeepsFixedRows() {
        // 200 fixed + min(8000,500) + min(100,500) + min(1900, 500*5)
        assertEquals(1_000L * (200 + 500 + 100 + 1_900), profile.projectedBytes(500))
        assertEquals(1_000L * 10_200, profile.projectedBytes(100_000))
    }

    @Test
    fun skewedPresenceCapsIndependentlyAndInvertsProjection() {
        val skewed =
            DatabaseProfile(
                liveBytes = 1_000L * 10_200,
                totalRows = 10_200,
                rooms = listOf(PrunableRoom(BufferType.CHANNEL, 10_000, 9_000)),
            )
        assertEquals(1_000L * (200 + 500 + 500), skewed.projectedBytes(500))
        val target = 1_000L * (200 + 1_000 + 1_200)
        assertEquals(1_200, skewed.channelRowsFor(target))
        assertTrue(skewed.projectedBytes(1_200) <= target)
        assertTrue(skewed.projectedBytes(1_201) > target)
        assertEquals(9_000, skewed.channelRowsFor(Long.MAX_VALUE))
    }

    @Test
    fun capForTargetIsTheLargestThatFits() {
        val target = 1_000L * 3_000
        val cap = requireNotNull(profile.channelRowsFor(target))
        assertTrue(profile.projectedBytes(cap) <= target)
        assertTrue(profile.projectedBytes(cap + 1) > target)
        assertEquals(800, cap) // 200 + 800 + 100 + 1900 = 3000
    }

    @Test
    fun noTargetCanInferACapFromAnEmptyDatabase() {
        assertEquals(8_000, profile.channelRowsFor(Long.MAX_VALUE))
        assertNull(profile.channelRowsFor(0))
        val empty = DatabaseProfile(4096, 0, emptyList())
        assertEquals(0.0, empty.bytesPerRow, 0.0)
        assertEquals(4096L, empty.projectedBytes(100))
        assertNull(empty.channelRowsFor(Long.MAX_VALUE))
    }
}
