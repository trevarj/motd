package io.github.trevarj.motd.data.sync

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.HistoryPruneDao
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.RoomId
import kotlinx.coroutines.delay
import java.io.File

internal class HistoryStorage(
    private val db: MotdDatabase,
) {
    private fun pragma(name: String): Long =
        db.openHelper.readableDatabase.query("PRAGMA $name").use {
            check(it.moveToFirst())
            it.getLong(0)
        }

    fun fileBytes(): Long? {
        val path = db.openHelper.readableDatabase.path ?: return null
        val database = File(path).length().takeIf { it > 0L } ?: return null
        return database + File("$path-wal").length()
    }

    suspend fun profile(): DatabaseProfile {
        val liveBytes = (pragma("page_count") - pragma("freelist_count")) * pragma("page_size")
        val dao = db.historyPruneDao()
        return DatabaseProfile(liveBytes, dao.totalRows(), dao.prunableRooms())
    }

    fun reclaimableBytes(): Long = pragma("freelist_count") * pragma("page_size")

    fun releasePages() {
        // No-op until a VACUUM has switched the file to incremental auto-vacuum.
        db.openHelper.writableDatabase
            .query("PRAGMA incremental_vacuum")
            .use { it.moveToFirst() }
    }

    suspend fun rewrite() {
        val sql = db.openHelper.writableDatabase
        checkpoint(sql)
        sql.execSQL("PRAGMA auto_vacuum = INCREMENTAL")
        sql.execSQL("VACUUM")
    }

    /**
     * In WAL mode a VACUUM writes the whole rewritten database into the WAL; the main file only
     * shrinks once a full checkpoint moves it back, and a checkpoint cannot complete while any
     * reader holds a snapshot. Room's observers re-query constantly but hold snapshots only for
     * the duration of a query, so a truncating checkpoint is retried until it finds that window.
     */
    suspend fun checkpoint(sql: SupportSQLiteDatabase = db.openHelper.writableDatabase) {
        repeat(CHECKPOINT_ATTEMPTS) { attempt ->
            val busy =
                sql.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                    check(it.moveToFirst())
                    it.getLong(0)
                }
            if (busy == 0L) return
            if (attempt < CHECKPOINT_ATTEMPTS - 1) delay(CHECKPOINT_RETRY_MS)
        }
        error("History checkpoint blocked")
    }

    suspend fun prune(
        networkId: Long?,
        channelRows: Int?,
        queryRows: Int?,
        onCommitted: (Int) -> Unit,
    ) {
        if (channelRows == null && queryRows == null) return
        val dao = db.historyPruneDao()
        for (target in dao.targets(networkId)) {
            val keep = (if (target.type == BufferType.QUERY) queryRows else channelRows) ?: continue
            pruneRoom(dao, target.roomId, keep, onCommitted)
        }
    }

    private suspend fun pruneRoom(
        dao: HistoryPruneDao,
        roomId: RoomId,
        keepRows: Int,
        onCommitted: (Int) -> Unit,
    ) {
        for (group in 0..1) {
            val presence = group == 1
            // The N-th newest serverTime is the floor for this group. Rows at the floor
            // stay even if ties or protected rows put the room above its cap.
            val floor = dao.pruneFloor(roomId, keepOffset = keepRows - 1, presence = presence) ?: continue
            // Short transactions: every row also drops its FTS entry, aliases, and observations,
            // and the live ingest writer must never wait behind a whole room's worth of that.
            while (true) {
                val chunk =
                    db.withTransaction {
                        val deleted = dao.deleteOldest(roomId, floor, presence, CHUNK_ROWS)
                        if (deleted > 0) {
                            dao.reopenHistory(roomId)
                            dao.forgetOldestCursor(roomId)
                            db
                                .messageDao()
                                .oldestBoundary(roomId)
                                ?.serverTime
                                ?.let { dao.dropGapsBelow(roomId, it) }
                        }
                        deleted
                    }
                if (chunk == 0) break
                onCommitted(chunk)
                if (chunk < CHUNK_ROWS) break
            }
        }
    }

    private companion object {
        const val CHUNK_ROWS = 500
        const val CHECKPOINT_ATTEMPTS = 100
        const val CHECKPOINT_RETRY_MS = 100L
    }
}
