package io.github.trevarj.motd.data.prefs

import androidx.room.withTransaction
import io.github.trevarj.motd.data.db.MotdDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-network watermark for a completed reconnect CHATHISTORY pass. The implementation persists
 * it beside the canonical room cursors so a v10 reset cannot inherit stale DataStore timestamps.
 */
interface HistorySyncPrefs {
    suspend fun lastSuccessfulSync(networkId: Long): Long?

    /** A retired connection can never replace a checkpoint its successor wrote. */
    suspend fun compareAndSetLastSuccessfulSync(
        networkId: Long,
        expected: Long?,
        timestamp: Long?,
    ): Boolean
}

object NoopHistorySyncPrefs : HistorySyncPrefs {
    override suspend fun lastSuccessfulSync(networkId: Long): Long? = null

    override suspend fun compareAndSetLastSuccessfulSync(
        networkId: Long,
        expected: Long?,
        timestamp: Long?,
    ): Boolean = true
}

@Singleton
class HistorySyncPrefsImpl
    @Inject
    constructor(
        private val db: MotdDatabase,
    ) : HistorySyncPrefs {
        private val cursors = db.historyCursorDao()

        override suspend fun lastSuccessfulSync(networkId: Long): Long? = cursors.networkLastSuccessfulSync(networkId)

        override suspend fun compareAndSetLastSuccessfulSync(
            networkId: Long,
            expected: Long?,
            timestamp: Long?,
        ): Boolean =
            db.withTransaction {
                if (cursors.networkLastSuccessfulSync(networkId) != expected) return@withTransaction false
                if (timestamp == null) {
                    cursors.clearNetwork(networkId)
                } else {
                    cursors.setNetworkLastSuccessfulSync(networkId, timestamp)
                }
                true
            }
    }
