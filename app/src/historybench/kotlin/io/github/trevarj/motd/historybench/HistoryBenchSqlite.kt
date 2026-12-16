package io.github.trevarj.motd.historybench

import android.os.SystemClock
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

internal fun compareHistorySqlite(
    snapshot: File,
    workDir: File,
): JSONObject {
    val engines = listOf(ProbeEngine("platform", AndroidSQLiteDriver()), ProbeEngine("bundled", BundledSQLiteDriver()))
    val reference = sampleSqlite(snapshot, workDir, engines[0], "warmup", null)
    sampleSqlite(snapshot, workDir, engines[1], "warmup", reference)
    repeat(SQLITE_ROUNDS) { round ->
        for (offset in engines.indices) {
            val engine = engines[(round + offset) % engines.size]
            val sample = sampleSqlite(snapshot, workDir, engine, (round + 1).toString(), reference)
            engine.samples += sample.timing
        }
    }
    return JSONObject()
        .put("rounds", SQLITE_ROUNDS)
        .put("snapshotBytes", snapshot.length())
        .put("rooms", reference.rooms)
        .put("recentLimit", RECENT_LIMIT)
        .put("recentQueriesPerSample", reference.rooms * READ_SWEEPS)
        .put("boundaryQueriesPerSample", reference.rooms * BOUNDARY_SWEEPS * 2)
        .put("ftsQueriesPerSample", reference.rooms * READ_SWEEPS)
        .put("ftsMatch", FIXTURE_MATCH)
        .put("messagesPerCommit", APPEND_ROWS)
        .put("proof", reference.proof.json())
        .apply { for (engine in engines) put(engine.name, engine.json()) }
}

private fun sampleSqlite(
    snapshot: File,
    workDir: File,
    engine: ProbeEngine,
    sample: String,
    reference: ProbeSample?,
): ProbeSample {
    val copy = snapshot.copyTo(File(workDir, "${engine.name}-$sample.db"))
    return engine.driver.open(copy.absolutePath).use { db ->
        db.prepare("PRAGMA journal_mode = WAL").use {
            check(it.step() && it.getText(0) == "wal") { "${engine.name} could not enable WAL" }
        }
        db.runSql("PRAGMA synchronous = NORMAL")
        db.runSql("PRAGMA foreign_keys = ON")
        db.runSql("PRAGMA wal_autocheckpoint = 1000")
        db.runSql("BEGIN IMMEDIATE")
        try {
            val journalMode = db.scalarText("PRAGMA journal_mode")
            val synchronous = db.scalarLong("PRAGMA synchronous")
            val foreignKeys = db.scalarLong("PRAGMA foreign_keys")
            val autoCheckpoint = db.scalarLong("PRAGMA wal_autocheckpoint")
            check(journalMode == "wal" && synchronous == 1L && foreignKeys == 1L && autoCheckpoint == 1000L) {
                "${engine.name} writer pragmas: journal_mode=$journalMode synchronous=$synchronous " +
                    "foreign_keys=$foreignKeys wal_autocheckpoint=$autoCheckpoint"
            }
            if (sample == "warmup") {
                engine.settings =
                    JSONObject()
                        .put("sqliteVersion", db.scalarText("SELECT sqlite_version()"))
                        .put("sqliteSourceId", db.scalarText("SELECT sqlite_source_id()"))
                        .put("compileOptions", db.compileOptions())
                        .put("journalMode", journalMode)
                        .put("synchronous", synchronous)
                        .put("foreignKeys", foreignKeys)
                        .put("walAutoCheckpointPages", autoCheckpoint)
            }
        } finally {
            db.runSql("ROLLBACK")
        }

        val rooms = db.fixtureRooms()
        val recent = RowDigest()
        val recentNanos =
            db.prepare(RECENT_SQL).use { stmt ->
                stmt.bindLong(2, RECENT_LIMIT.toLong())
                collectRooms(rooms, stmt, WARM_SWEEPS, RowDigest())
                elapsedNanos { collectRooms(rooms, stmt, READ_SWEEPS, recent) }
            }
        check(recent.rows == rooms.size * RECENT_LIMIT * READ_SWEEPS) { "Incomplete SQLite recent-page reads" }

        val boundaries = RowDigest()
        val boundaryNanos =
            db.prepare(boundarySql("DESC")).use { latest ->
                db.prepare(boundarySql("ASC")).use { oldest ->
                    collectBoundaries(rooms, latest, oldest, WARM_SWEEPS, RowDigest())
                    elapsedNanos { collectBoundaries(rooms, latest, oldest, BOUNDARY_SWEEPS, boundaries) }
                }
            }
        check(boundaries.rows == rooms.size * 2 * BOUNDARY_SWEEPS) { "Missing SQLite room boundaries" }

        val fts = RowDigest()
        val ftsNanos =
            db.prepare(FTS_SQL).use { stmt ->
                stmt.bindText(2, FIXTURE_MATCH)
                val warmFts = collectRooms(rooms, stmt, WARM_SWEEPS, RowDigest())
                if (reference == null) {
                    val expectedFts =
                        db.prepare(FIXTURE_SCAN_SQL).use {
                            collectRooms(rooms, it, WARM_SWEEPS, RowDigest()).result()
                        }
                    check(expectedFts.rows >= rooms.size * APPEND_ROWS * WARM_SWEEPS) { "Missing SQLite fixture messages" }
                    check(warmFts.result() == expectedFts) { "FTS results differ from fixture messages" }
                }
                elapsedNanos { collectRooms(rooms, stmt, READ_SWEEPS, fts) }
            }

        val append = db.appendRows(rooms.first())
        val writeNanos = db.commitHistoryPage(rooms.first(), append)
        val committed = db.verifyAppend(rooms.first(), append)
        val proof = ProbeProof(recent.result(), boundaries.result(), fts.result(), committed)
        check(reference == null || (rooms.size == reference.rooms && proof == reference.proof)) {
            "${engine.name} round $sample workload output differs from platform reference"
        }
        ProbeSample(rooms.size, proof, ProbeTiming(recentNanos, boundaryNanos, ftsNanos, writeNanos))
    }
}

private data class ProbeRoom(
    val id: Long,
    val networkId: Long,
)

private fun SQLiteConnection.fixtureRooms(): List<ProbeRoom> =
    prepare(
        """
        SELECT id, networkId FROM buffers
        WHERE type = 'CHANNEL' AND name GLOB '#history-[0-9][0-9]' AND redirectToRoomId IS NULL
        ORDER BY name, id
        """.trimIndent(),
    ).use { stmt ->
        buildList {
            while (stmt.step()) add(ProbeRoom(stmt.getLong(0), stmt.getLong(1)))
            check(size == 12 || size == 14) { "Unexpected number of SQLite fixture rooms: $size" }
        }
    }

private fun collectRooms(
    rooms: List<ProbeRoom>,
    stmt: SQLiteStatement,
    sweeps: Int,
    digest: RowDigest,
): RowDigest {
    repeat(sweeps) {
        for (room in rooms) {
            stmt.bindLong(1, room.id)
            digest.collect(stmt)
        }
    }
    return digest
}

private fun collectBoundaries(
    rooms: List<ProbeRoom>,
    latest: SQLiteStatement,
    oldest: SQLiteStatement,
    sweeps: Int,
    digest: RowDigest,
) {
    repeat(sweeps) {
        for (room in rooms) {
            latest.bindLong(1, room.id)
            digest.collect(latest, withBody = false)
            oldest.bindLong(1, room.id)
            digest.collect(oldest, withBody = false)
        }
    }
}

private data class AppendRow(
    val id: Long,
    val time: Long,
    val receiveOrder: Long,
    val msgid: String,
    val alias: ByteArray,
    val body: String,
    val fingerprint: ByteArray,
)

private fun SQLiteConnection.appendRows(room: ProbeRoom): List<AppendRow> {
    val lastId = scalarLong("SELECT seq FROM sqlite_sequence WHERE name = 'messages'")
    val lastTime =
        prepare("SELECT MAX(serverTime) FROM messages WHERE bufferId = ?").use {
            it.bindLong(1, room.id)
            check(it.step() && !it.isNull(0))
            it.getLong(0)
        }
    val lastOrder =
        prepare("SELECT MAX(receiveOrder) FROM event_observations WHERE networkId = ?").use {
            it.bindLong(1, room.networkId)
            check(it.step() && !it.isNull(0))
            it.getLong(0)
        }
    val sha256 = MessageDigest.getInstance("SHA-256")
    return prepare(
        """
        SELECT text FROM messages
        WHERE bufferId = ? AND sender = 'historyfeed' AND text GLOB '[[]motd-history *'
        ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT $APPEND_ROWS
        """.trimIndent(),
    ).use { stmt ->
        stmt.bindLong(1, room.id)
        List(APPEND_ROWS) { index ->
            check(stmt.step()) { "Not enough fixture bodies for the SQLite write workload" }
            val id = lastId + index + 1
            val msgid = "$APPEND_TOKEN-$id"
            val alias = msgid.toByteArray(Charsets.UTF_8)
            val body = "${stmt.getText(0)} $APPEND_TOKEN"
            AppendRow(
                id,
                lastTime + (index + 1) * 1000L,
                lastOrder + index + 1,
                msgid,
                alias,
                body,
                sha256.digest(alias),
            )
        }
    }
}

private fun SQLiteConnection.commitHistoryPage(
    room: ProbeRoom,
    append: List<AppendRow>,
): Long =
    prepare("BEGIN IMMEDIATE").use { begin ->
        prepare("COMMIT").use { commit ->
            prepare(INSERT_MESSAGE_SQL).use { message ->
                prepare(INSERT_ALIAS_SQL).use { alias ->
                    prepare(INSERT_OBSERVATION_SQL).use { observation ->
                        prepare(ADVANCE_CURSOR_SQL).use { cursor ->
                            message.bindLong(2, room.id)
                            alias.bindLong(1, room.networkId)
                            observation.bindLong(1, room.networkId)
                            val last = append.last()
                            cursor.bindText(1, last.msgid)
                            cursor.bindLong(2, last.time)
                            cursor.bindLong(3, room.id)
                            try {
                                elapsedNanos {
                                    begin.step()
                                    for (index in append.indices) {
                                        val row = append[index]
                                        message.bindLong(1, row.id)
                                        message.bindText(3, row.msgid)
                                        message.bindLong(4, row.time)
                                        message.bindText(5, row.body)
                                        message.executeAndReset()
                                        alias.bindBlob(2, row.alias)
                                        alias.bindLong(3, row.id)
                                        alias.executeAndReset()
                                        observation.bindLong(2, row.id)
                                        observation.bindLong(3, row.receiveOrder)
                                        observation.bindBlob(4, row.fingerprint)
                                        observation.bindLong(5, index.toLong())
                                        observation.bindLong(6, row.time)
                                        observation.executeAndReset()
                                    }
                                    cursor.step()
                                    commit.step()
                                }
                            } finally {
                                if (inTransaction()) runSql("ROLLBACK")
                            }
                        }
                    }
                }
            }
        }
    }

private fun SQLiteConnection.verifyAppend(
    room: ProbeRoom,
    append: List<AppendRow>,
): QueryProof {
    check(!inTransaction()) { "SQLite write workload did not commit" }
    val expected = RowDigest()
    for (row in append) expected.add(row.id, row.time, row.id, row.msgid, "historyfeed", row.body)
    val actual =
        prepare(VERIFY_APPEND_SQL).use {
            it.bindLong(1, room.id)
            it.bindText(2, APPEND_TOKEN)
            RowDigest().apply { collect(it) }.result()
        }
    check(actual == expected.result()) { "Committed SQLite messages, FTS, aliases or observations differ from appended rows" }
    prepare("SELECT newestMsgid, newestServerTime FROM history_cursors WHERE roomId = ?").use {
        it.bindLong(1, room.id)
        val last = append.last()
        check(it.step() && it.getText(0) == last.msgid && it.getLong(1) == last.time) { "SQLite room cursor did not advance" }
    }
    return actual
}

private inline fun elapsedNanos(block: () -> Unit): Long {
    val start = SystemClock.elapsedRealtimeNanos()
    block()
    return SystemClock.elapsedRealtimeNanos() - start
}

private fun SQLiteStatement.executeAndReset() {
    step()
    reset()
}

private fun SQLiteConnection.runSql(sql: String) {
    prepare(sql).use { it.step() }
}

private fun SQLiteConnection.scalarLong(sql: String): Long =
    prepare(sql).use {
        check(it.step()) { "No result for $sql" }
        it.getLong(0)
    }

private fun SQLiteConnection.scalarText(sql: String): String =
    prepare(sql).use {
        check(it.step()) { "No result for $sql" }
        it.getText(0)
    }

private fun SQLiteConnection.compileOptions(): JSONArray =
    prepare("PRAGMA compile_options").use { stmt ->
        val options = sortedSetOf<String>()
        while (stmt.step()) {
            val option = stmt.getText(0)
            if (SELECTED_COMPILE_OPTIONS.any { option.startsWith(it) }) options.add(option)
        }
        JSONArray(options)
    }

private class RowDigest {
    var rows = 0
        private set
    private var checksum = 1L

    fun collect(
        stmt: SQLiteStatement,
        withBody: Boolean = true,
    ) {
        while (stmt.step()) {
            add(
                stmt.getLong(0),
                if (stmt.isNull(1)) Long.MIN_VALUE else stmt.getLong(1),
                stmt.getLong(2),
                if (stmt.isNull(3)) null else stmt.getText(3),
                if (withBody) stmt.getText(4) else null,
                if (withBody) stmt.getText(5) else null,
            )
        }
        stmt.reset()
    }

    fun add(
        id: Long,
        time: Long,
        order: Long,
        msgid: String?,
        sender: String?,
        text: String?,
    ) {
        rows++
        checksum = checksum * 31 + id
        checksum = checksum * 31 + time
        checksum = checksum * 31 + order
        checksum = checksum * 31 + (msgid?.hashCode() ?: -1)
        checksum = checksum * 31 + (sender?.hashCode() ?: -1)
        checksum = checksum * 31 + (text?.hashCode() ?: -1)
    }

    fun result() = QueryProof(rows, checksum)
}

private data class QueryProof(
    val rows: Int,
    val checksum: Long,
) {
    fun json() = JSONObject().put("rows", rows).put("checksum", checksum.toULong().toString(16))
}

private data class ProbeProof(
    val recent: QueryProof,
    val boundaries: QueryProof,
    val fts: QueryProof,
    val committedAppend: QueryProof,
) {
    fun json() =
        JSONObject()
            .put("recent", recent.json())
            .put("boundaries", boundaries.json())
            .put("fts", fts.json())
            .put("committedAppend", committedAppend.json())
}

private data class ProbeTiming(
    val recent: Long,
    val boundaries: Long,
    val fts: Long,
    val commit: Long,
)

private data class ProbeSample(
    val rooms: Int,
    val proof: ProbeProof,
    val timing: ProbeTiming,
)

private class ProbeEngine(
    val name: String,
    val driver: SQLiteDriver,
) {
    lateinit var settings: JSONObject
    val samples = ArrayList<ProbeTiming>(SQLITE_ROUNDS)

    fun json() =
        settings
            .put("recent", summarySeconds(ProbeTiming::recent))
            .put("boundaries", summarySeconds(ProbeTiming::boundaries))
            .put("fts", summarySeconds(ProbeTiming::fts))
            .put("commitHistoryPage", summarySeconds(ProbeTiming::commit))

    private fun summarySeconds(nanos: (ProbeTiming) -> Long): JSONObject {
        val seconds = samples.map { nanos(it) / 1e9 }
        val sorted = seconds.sorted()
        return JSONObject()
            .put("medianSeconds", sorted[sorted.size / 2])
            .put("minSeconds", sorted.first())
            .put("maxSeconds", sorted.last())
            .put("samplesSeconds", JSONArray(seconds))
    }
}

private const val SQLITE_ROUNDS = 9
private const val WARM_SWEEPS = 3
private const val READ_SWEEPS = 12
private const val BOUNDARY_SWEEPS = 24
private const val RECENT_LIMIT = 32
private const val APPEND_ROWS = 32
private const val FIXTURE_MATCH = "motd*"
private const val APPEND_TOKEN = "historybenchappend"

private val SELECTED_COMPILE_OPTIONS =
    listOf(
        "ENABLE_FTS",
        "ENABLE_STAT",
        "ENABLE_DBSTAT",
        "THREADSAFE",
        "DEFAULT_CACHE_SIZE",
        "DEFAULT_SYNCHRONOUS",
        "DEFAULT_WAL_",
        "MAX_VARIABLE_NUMBER",
        "OMIT_COMPILEOPTION_DIAGS",
    )

private const val PROJECTION = "m.id, m.serverTime, m.timelineOrder, m.msgid, m.sender, m.text"
private const val RECENT_ORDER = "m.serverTime DESC, m.timelineOrder DESC, m.id DESC"
private const val RECENT_SQL = """
    SELECT $PROJECTION FROM messages m WHERE m.bufferId = ?1 ORDER BY $RECENT_ORDER LIMIT ?2
"""
private const val FTS_SQL = """
    SELECT $PROJECTION FROM messages m JOIN messages_fts f ON m.id = f.rowid
    WHERE m.bufferId = ?1 AND m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION') AND f.messages_fts MATCH ?2
    ORDER BY $RECENT_ORDER LIMIT 200
"""
private const val FIXTURE_SCAN_SQL = """
    SELECT $PROJECTION FROM messages m
    WHERE m.bufferId = ?1 AND m.sender = 'historyfeed' AND m.kind = 'PRIVMSG' AND m.text GLOB '[[]motd-history *'
    ORDER BY $RECENT_ORDER LIMIT 200
"""

private fun boundarySql(direction: String) =
    """
    SELECT id, CASE WHEN serverTimeAuthoritative = 1 THEN serverTime END, timelineOrder, msgid
    FROM messages WHERE bufferId = ? AND (msgid IS NOT NULL OR serverTimeAuthoritative = 1)
    ORDER BY serverTime $direction, timelineOrder $direction, id $direction LIMIT 1
    """.trimIndent()

private const val INSERT_MESSAGE_SQL = """
    INSERT INTO messages (
        id, bufferId, msgid, serverTime, sender, normalizedActor, kind, text, ircFormattedText,
        isSelf, hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder, timelineOrderConfirmed,
        timeProvenance, notificationEligibilityResolved, notificationHandled, notificationClaimed, soundHandled
    ) VALUES (?1, ?2, ?3, ?4, 'historyfeed', 'historyfeed', 'PRIVMSG', ?5, ?5,
        0, 0, 0, ?3, 1, ?1, 1, 'SERVER_TAG', 1, 1, 0, 1)
"""
private const val INSERT_ALIAS_SQL = """
    INSERT INTO event_aliases (networkId, namespace, value, timelineEventId) VALUES (?, 'MSGID', ?, ?)
"""
private const val INSERT_OBSERVATION_SQL = """
    INSERT INTO event_observations (networkId, timelineEventId, origin, receiveOrder, batchId,
        timeProvenance, semanticFingerprint, batchExactOrdinal, observedAt)
    VALUES (?, ?, 'HISTORY', ?, '$APPEND_TOKEN', 'SERVER_TAG', ?, ?, ?)
"""
private const val ADVANCE_CURSOR_SQL = """
    UPDATE history_cursors SET newestMsgid = ?, newestServerTime = ? WHERE roomId = ?
"""
private const val VERIFY_APPEND_SQL = """
    SELECT $PROJECTION FROM messages m JOIN messages_fts f ON f.rowid = m.id
    JOIN buffers b ON b.id = m.bufferId
    JOIN event_aliases a ON a.timelineEventId = m.id AND a.networkId = b.networkId
        AND a.namespace = 'MSGID' AND a.value = CAST(m.msgid AS BLOB)
    JOIN event_observations o ON o.timelineEventId = m.id AND o.networkId = b.networkId
        AND o.origin = 'HISTORY' AND o.batchId = '$APPEND_TOKEN'
    WHERE m.bufferId = ?1 AND f.messages_fts MATCH ?2
    ORDER BY m.id
"""
