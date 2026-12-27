package io.github.trevarj.motd.data.sync

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.PrunableRoom
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.MAX_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.MIN_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.QUERY_RETENTION_MULTIPLIER

data class RetentionEstimate(
    val chatAndOther: Long,
    val presence: Long,
    val projectedBytes: Long,
) {
    val overLimit: Long get() = chatAndOther + presence
}

/**
 * [liveBytes] excludes free pages; [bytesPerRow] includes every index, the FTS table, and the
 * per-event satellite rows in proportion. Rows outside [rooms] (server buffers, dismissed rooms,
 * networks without server history) are never pruned and count as fixed cost.
 */
data class DatabaseProfile(
    val liveBytes: Long,
    val totalRows: Long,
    val rooms: List<PrunableRoom>,
) {
    val bytesPerRow: Double get() = if (totalRows == 0L) 0.0 else liveBytes.toDouble() / totalRows

    private val largestCategory = rooms.maxOfOrNull { maxOf(it.rowCount - it.presenceRowCount, it.presenceRowCount) } ?: 0
    val canPlanSize: Boolean get() = largestCategory > 0

    fun estimate(policy: HistoryPolicy): RetentionEstimate =
        overLimits(policy.channelRows ?: Int.MAX_VALUE, policy.queryRows ?: Int.MAX_VALUE) { chat, presence ->
            RetentionEstimate(chat, presence, sizeAfter(chat + presence))
        }

    private inline fun <T> overLimits(
        channelRows: Int,
        queryRows: Int,
        result: (Long, Long) -> T,
    ): T {
        var chat = 0L
        var presence = 0L
        for (room in rooms) {
            val cap = if (room.type == BufferType.QUERY) queryRows else channelRows
            chat += (room.rowCount - room.presenceRowCount - cap).coerceAtLeast(0)
            presence += (room.presenceRowCount - cap).coerceAtLeast(0)
        }
        return result(chat, presence)
    }

    private fun sizeAfter(removed: Long): Long = if (removed == 0L) liveBytes else ((totalRows - removed).coerceAtLeast(0L) * bytesPerRow).toLong()

    private fun projectedBytes(channelRows: Int): Long = overLimits(channelRows, channelRows * QUERY_RETENTION_MULTIPLIER) { chat, presence -> sizeAfter(chat + presence) }

    val minimumBytes: Long get() = projectedBytes(MIN_CUSTOM_RETENTION_ROWS)

    /** Largest meaningful custom cap within [targetBytes], or null when no valid cap fits. */
    fun channelRowsFor(targetBytes: Long): Int? {
        if (!canPlanSize || minimumBytes > targetBytes) return null
        var low = MIN_CUSTOM_RETENTION_ROWS
        var high = largestCategory.coerceIn(low, MAX_CUSTOM_RETENTION_ROWS)
        if (projectedBytes(high) <= targetBytes) return high
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (projectedBytes(mid) <= targetBytes) low = mid else high = mid - 1
        }
        return low
    }
}
