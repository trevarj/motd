package io.github.trevarj.motd.historybench

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import androidx.paging.PagingSource
import androidx.sqlite.db.SimpleSQLiteQuery
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.trevarj.motd.MotdApplication
import io.github.trevarj.motd.attachment.AttachmentUploader
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.prefs.CertTrustStore
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.repo.MESSAGE_PAGING_CONFIG
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.data.visibility.messagePagingQuery
import io.github.trevarj.motd.diagnostics.FileDiagnosticLogger
import io.github.trevarj.motd.irc.client.HistoryAvailability
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.IrcEventSink
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

@EntryPoint
@InstallIn(SingletonComponent::class)
interface HistoryBenchEntryPoint {
    fun networks(): NetworkRepository

    fun trust(): CertTrustStore

    fun settings(): SettingsRepository

    fun connections(): ConnectionManager

    fun fileDiagnostics(): FileDiagnosticLogger

    fun events(): IrcEventSink

    fun uploader(): AttachmentUploader
}

/** Only in the disposable historybench APK. Instantiation on a normal launch has no side effects. */
class HistoryBenchProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle {
        enforceShell()
        require(arg == null)
        val app = requireNotNull(context).applicationContext as MotdApplication
        val seams = EntryPointAccessors.fromApplication(app, HistoryBenchEntryPoint::class.java)
        val args = requireNotNull(extras)
        val result =
            runBlocking {
                when (method) {
                    "setup" -> setup(seams, args)
                    "anchors" -> anchors(app, seams, args)
                    "measure" -> measure(app, seams, args)
                    "sqlite" -> sqlite(app, args)
                    "network-registry" -> NetworkBench.registry()
                    "network-mirror" -> NetworkBench.mirror(app, seams)
                    "network-uploads" -> JSONObject().put("samples", NetworkBench.uploads(seams, fixtureChild(args), args.getInt("port")))
                    "network-marker-seed" -> NetworkBench.markerSeed(app, fixtureChild(args), args.getInt("count"))
                    "network-marker-proof" -> NetworkBench.markerProof(app, fixtureChild(args), args.getInt("count"))
                    "network-live-proof" -> liveProof(app, args)
                    else -> error("Unknown history benchmark operation")
                }
            }
        return Bundle().apply { putString("proof", result.toString()) }
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        enforceShell()
        require(uri.path == "/diagnostics" && mode == "r")
        val app = requireNotNull(context).applicationContext as MotdApplication
        val log = ByteArrayOutputStream()
        runBlocking { withTimeout(10_000) { app.diagnosticLogger.exportTo(log) } }
        return openPipeHelper(uri, "text/plain", null, log.toString(Charsets.UTF_8.name())) { fd, _, _, _, text ->
            ParcelFileDescriptor.AutoCloseOutputStream(fd).bufferedWriter().use { out ->
                requireNotNull(text)
                    .lineSequence()
                    .filter { line ->
                        " component=history " in line || " component=diagnostics " in line ||
                            " component=connections event=state_changed " in line ||
                            " component=app event=process_started " in line
                    }.forEach { out.appendLine(it) }
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = throw UnsupportedOperationException()

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = throw UnsupportedOperationException()

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException()

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException()

    private fun enforceShell() {
        // Manifest DUMP is defense in depth; ContentProvider.call does not enforce read/write permissions.
        check(Binder.getCallingUid() == SHELL_UID) { "Only adb shell may use the history benchmark" }
    }

    private suspend fun setup(
        seams: HistoryBenchEntryPoint,
        args: Bundle,
    ): JSONObject {
        val port = args.getInt("port").also { require(it in 1024..65535) }
        val pin = requireNotNull(args.getString("pin")).also { require(it.matches(Regex("[0-9a-f]{64}"))) }
        val diagnostics = args.getString("diagnostics", "full")
        require(diagnostics == "full" || diagnostics == "landmarks") { "Unknown history benchmark diagnostics mode" }
        requireBalanced(args)
        check(
            seams
                .networks()
                .observeNetworks()
                .first()
                .isEmpty(),
        ) { "History benchmark needs fresh application data" }
        seams.settings().setHistorySyncMode(HistorySyncMode.BALANCED)
        seams.trust().pin("127.0.0.1", port, pin)
        val root =
            NetworkEntity(
                name = "History benchmark Soju",
                role = NetworkRole.BOUNCER_ROOT,
                host = "127.0.0.1",
                port = port,
                nick = "historybench",
                username = "historybench",
                realname = "History benchmark",
                saslMechanism = "PLAIN",
                saslUser = "historybench",
                saslPassword = "historybench-local",
            )
        val rootId = seams.networks().addNetwork(root)
        val childId = seams.networks().addNetwork(root.copy(name = "history", role = NetworkRole.BOUNCER_CHILD, parentId = rootId, bouncerNetId = "history"))
        seams.fileDiagnostics().enableHistoryBenchmarkDiagnostics(diagnostics == "landmarks")
        return JSONObject().put("child", childId).put("diagnosticsMode", diagnostics)
    }

    private suspend fun anchors(
        app: MotdApplication,
        seams: HistoryBenchEntryPoint,
        args: Bundle,
    ): JSONObject {
        val child = fixtureChild(args)
        val channels = fixtureChannels(args)
        val rooms =
            withTimeout(45_000) {
                while (true) {
                    val found = exactSnapshot(app, child)
                    if (found.size == channels &&
                        found.all {
                            it.joined && it.rows.size == 1 && it.rows.single().ordinal == 0 &&
                                it.newest == it.rows.single().time && it.watermark != null && it.gaps.isEmpty()
                        }
                    ) {
                        return@withTimeout found
                    }
                    delay(POLL_MS)
                }
                error("unreachable")
            }
        for (room in rooms) {
            val row = room.rows.single()
            seams.connections().markRead(room.id, TimelineAnchor(row.time, row.id, row.order))
        }
        return withTimeout(15_000) {
            while (true) {
                val found = exactSnapshot(app, child)
                if (found.size == channels &&
                    found.all {
                        val anchor = it.rows.single()
                        // The wire echo advances a time-only marker through all events at that instant.
                        (it.readEvent == anchor.id || it.readEvent == Long.MAX_VALUE) &&
                            it.readTime == anchor.time && it.remoteRead == anchor.time
                    }
                ) {
                    return@withTimeout JSONObject().put("rooms", JSONArray(found.map(RoomProof::json)))
                }
                delay(POLL_MS)
            }
            error("unreachable")
        }
    }

    private suspend fun measure(
        app: MotdApplication,
        seams: HistoryBenchEntryPoint,
        args: Bundle,
    ): JSONObject {
        val child = fixtureChild(args)
        val channels = fixtureChannels(args)
        val expectedBurst = if (channels == 12) 40 else 120
        val burst = args.getInt("burst").also { require(it == expectedBurst) }
        requireBalanced(args)
        val expected = minOf(burst, 50) + 1
        check(Process.myPid() == args.getInt("pid")) { "Normal launcher process exited before proof" }
        val diagnostics = seams.fileDiagnostics()
        check(diagnostics.enabled.value) { "History benchmark diagnostics are disabled after cold launch" }
        val diagnosticsMode = if (diagnostics.historyBenchmarkLandmarks) "landmarks" else "full"
        check(
            seams
                .settings()
                .settings
                .first()
                .historySyncMode == HistorySyncMode.BALANCED,
        )
        val samples = JSONArray()
        val capability = JSONObject()
        var previous: List<Progress>? = null
        var previousFrom: Long? = null
        var maxSampleGap = 0L
        val last =
            withTimeoutOrNull(50_000) {
                while (true) {
                    val start = SystemClock.elapsedRealtime()
                    if (capability.length() == 0) {
                        val available = seams.connections().historyAvailabilityFor(child)
                        if (available is HistoryAvailability.Ready) {
                            capability
                                .put("observedMs", SystemClock.elapsedRealtime())
                                .put("limit", available.pageLimit)
                                .put("labels", available.supportsConcurrentRequests)
                                .put("references", JSONArray(available.referenceTypes.map { it.name }.sorted()))
                        }
                    }
                    val progress = progress(app, child, burst)
                    val end = SystemClock.elapsedRealtime()
                    val prior = previousFrom
                    if (prior != null) maxSampleGap = maxOf(maxSampleGap, end - prior)
                    if (progress != previous) {
                        samples.put(
                            JSONObject()
                                .put("fromMs", start)
                                .put("toMs", end)
                                .put("priorFromMs", prior ?: JSONObject.NULL)
                                .put("rooms", JSONArray(progress.map(Progress::json))),
                        )
                        previous = progress
                    }
                    previousFrom = start
                    if (progress.size == channels && progress.all { it.newest && it.rows >= expected }) {
                        return@withTimeoutOrNull end
                    }
                    delay(POLL_MS)
                }
                error("unreachable")
            }
        // A separate exact, committed SQLite read proves the counts above were the right rows.
        val rooms = exactSnapshot(app, child)
        val elapsed = SystemClock.elapsedRealtime()
        val utc = System.currentTimeMillis()
        return JSONObject()
            .put("processStartMs", Process.getStartElapsedRealtime())
            .put("diagnosticsMode", diagnosticsMode)
            .put("capability", capability)
            .put("samples", samples)
            .put("lastObservedMs", last ?: JSONObject.NULL)
            .put("maxSampleGapMs", maxSampleGap)
            .put("proofMs", elapsed)
            .put("clockElapsedMs", elapsed)
            .put("clockUtcMs", utc)
            .put("rooms", JSONArray(rooms.map(RoomProof::json)))
    }

    private suspend fun sqlite(
        app: MotdApplication,
        args: Bundle,
    ): JSONObject {
        requireBalanced(args)
        check(Process.myPid() == args.getInt("pid")) { "Startup process exited before the SQLite comparison" }
        val channels = fixtureChannels(args)
        val burst = args.getInt("burst").also { require(it == if (channels == 12) 40 else 120) }
        val rooms = exactSnapshot(app, fixtureChild(args))
        check(rooms.size == channels && rooms.all { it.rows.size == minOf(burst, 50) + 1 }) {
            "The SQLite comparison requires a complete history fixture"
        }

        val dao = app.database.messageDao()
        val refresh =
            PagingSource.LoadParams.Refresh<Int>(
                key = null,
                loadSize = MESSAGE_PAGING_CONFIG.initialLoadSize,
                placeholdersEnabled = MESSAGE_PAGING_CONFIG.enablePlaceholders,
            )
        val pagingSamples = JSONArray()
        for (room in rooms) {
            val source = dao.pagingSource(messagePagingQuery(room.id, MessageVisibilitySpec()))
            try {
                val start = SystemClock.elapsedRealtimeNanos()
                val result = source.load(refresh)
                val elapsed = SystemClock.elapsedRealtimeNanos() - start
                val page =
                    when (result) {
                        is PagingSource.LoadResult.Page -> result
                        is PagingSource.LoadResult.Error -> throw result.throwable
                        is PagingSource.LoadResult.Invalid -> error("Room ${room.channel} invalidated its measured refresh")
                    }
                val loadedIds = page.data.mapTo(mutableSetOf()) { it.id }
                check(room.rows.all { it.id in loadedIds }) { "Paging did not load the verified fixture rows for room ${room.channel}" }
                pagingSamples.put(elapsed / 1_000)
            } finally {
                source.invalidate()
            }
        }

        val workDir = Files.createTempDirectory(app.cacheDir.toPath(), "sqlite-compare-").toFile()
        return try {
            val snapshot = File(workDir, "history.sqlite")
            app.database.openHelper.writableDatabase
                .execSQL("VACUUM INTO ?", arrayOf(snapshot.absolutePath))
            compareHistorySqlite(snapshot, workDir)
                .put("pagingRefreshSamplesUs", pagingSamples)
                .put("pagingInitialLoadSize", refresh.loadSize)
        } finally {
            check(workDir.deleteRecursively()) { "Could not remove the SQLite fixture copies" }
        }
    }

    private data class Progress(
        val channel: Int,
        val rows: Int,
        val newest: Boolean,
    ) {
        fun json() = JSONArray().put(channel).put(rows).put(newest)
    }

    private data class Row(
        val ordinal: Int,
        val id: Long,
        val time: Long,
        val order: Long,
        val history: Boolean,
        val live: Boolean,
    ) {
        fun json() =
            JSONArray()
                .put(ordinal)
                .put(id)
                .put(time)
                .put(order)
                .put(history)
                .put(live)
    }

    private data class RoomProof(
        val channel: Int,
        val id: Long,
        val joined: Boolean,
        val readEvent: Long?,
        val readTime: Long?,
        val remoteRead: Long?,
        val newest: Long?,
        val oldest: Long?,
        val watermark: Long?,
        val gaps: String,
        val rows: MutableList<Row> = mutableListOf(),
    ) {
        fun json() =
            JSONObject()
                .put("channel", channel)
                .put("id", id)
                .put("joined", joined)
                .put("readEvent", readEvent ?: JSONObject.NULL)
                .put("readTime", readTime ?: JSONObject.NULL)
                .put("remoteRead", remoteRead ?: JSONObject.NULL)
                .put("newest", newest ?: JSONObject.NULL)
                .put("oldest", oldest ?: JSONObject.NULL)
                .put("watermark", watermark ?: JSONObject.NULL)
                .put("gaps", gaps)
                .put("rows", JSONArray(rows.map(Row::json)))
    }

    private fun progress(
        app: MotdApplication,
        child: Long,
        burst: Int,
    ): List<Progress> =
        buildList {
            app.database.query(SimpleSQLiteQuery(PROGRESS_SQL, arrayOf<Any>(burst.toString().padStart(4, '0'), child))).use { cursor ->
                while (cursor.moveToNext()) add(Progress(cursor.getString(0).channel(), cursor.getInt(1), cursor.getInt(2) != 0))
            }
        }

    private fun exactSnapshot(
        app: MotdApplication,
        child: Long,
    ): List<RoomProof> {
        val rooms = linkedMapOf<Int, RoomProof>()
        app.database.query(SimpleSQLiteQuery(EXACT_SQL, arrayOf(child))).use { c ->
            while (c.moveToNext()) {
                val number = c.getString(0).channel()
                val room =
                    rooms.getOrPut(number) {
                        RoomProof(
                            number,
                            c.getLong(1),
                            c.getInt(2) != 0,
                            c.longOrNull(3),
                            c.longOrNull(4),
                            c.longOrNull(5),
                            c.longOrNull(6),
                            c.longOrNull(7),
                            c.longOrNull(8),
                            c.getString(9),
                        )
                    }
                check(room.id == c.getLong(1)) { "Duplicate fixture room" }
                if (c.isNull(10)) continue
                val token = ROW_TOKEN.find(c.getString(14))
                val ordinal =
                    token
                        ?.takeIf { it.groupValues[1].toInt() == number }
                        ?.groupValues
                        ?.get(2)
                        ?.toInt() ?: -1
                val incoming = c.getString(15) == "historyfeed" && c.getInt(16) == 0 && c.getString(17) == "PRIVMSG" && c.getInt(18) != 0
                room.rows += Row(if (incoming) ordinal else -1, c.getLong(10), c.getLong(11), c.getLong(12), c.getInt(13) != 0, c.getInt(19) != 0)
            }
        }
        return rooms.values.toList()
    }

    private suspend fun liveProof(
        app: MotdApplication,
        args: Bundle,
    ): JSONObject {
        val ordinal = args.getInt("ordinal").also { require(it in 121..9999) }
        val channel = args.getInt("channel").also { require(it in 1..fixtureChannels(args)) }
        val child = fixtureChild(args)
        return withTimeout(15_000) {
            var row: Row?
            do {
                row = exactSnapshot(app, child).single { it.channel == channel }.rows.singleOrNull { it.ordinal == ordinal }
                if (row == null) delay(POLL_MS)
            } while (row == null)
            JSONObject().put("row", row.json()).put("pid", Process.myPid())
        }
    }

    private fun fixtureChild(args: Bundle) = args.getInt("child").toLong().also { require(it > 0) }

    private fun fixtureChannels(args: Bundle) = args.getInt("channels").also { require(it == 12 || it == 14) }

    private fun requireBalanced(args: Bundle) {
        require(args.getString("mode", "balanced") == "balanced") { "History benchmark requires Balanced sync" }
    }

    private fun Cursor.longOrNull(column: Int) = if (isNull(column)) null else getLong(column)

    private fun String.channel() = removePrefix("#history-").toInt()

    private companion object {
        const val SHELL_UID = 2000
        const val POLL_MS = 100L
        val ROW_TOKEN = Regex("^\\[motd-history c(\\d{2}) m(\\d{4})] ")

        // The last ordinal is part of the same committed snapshot as the cursor. The exact
        // verifier then checks every row; fast progress samples need not materialize bodies.
        const val PROGRESS_SQL = """
            SELECT b.name, COUNT(m.id), COALESCE(MAX(m.serverTime = c.newestServerTime AND substr(m.text, 20, 4) = ?), 0)
            FROM buffers b LEFT JOIN history_cursors c ON c.roomId = b.id
            LEFT JOIN messages m ON m.bufferId = b.id AND m.text GLOB '[[]motd-history *'
            WHERE b.networkId = ? AND b.type = 'CHANNEL' AND b.name GLOB '#history-[0-9][0-9]'
                AND b.redirectToRoomId IS NULL
            GROUP BY b.id ORDER BY b.name
        """
        const val EXACT_SQL = """
            SELECT b.name, b.id, b.joined, b.localReadAnchorEventId, b.localReadAnchorTime, b.readMarkerTime,
                c.newestServerTime, c.oldestServerTime, n.lastSuccessfulSync,
                COALESCE((SELECT group_concat(g.olderServerTime || ':' || g.newerServerTime || ':' || g.recoverable)
                    FROM history_gaps g WHERE g.roomId = b.id), ''),
                m.id, m.serverTime, m.timelineOrder,
                EXISTS (SELECT 1 FROM event_observations o WHERE o.timelineEventId = m.id AND o.origin = 'HISTORY'),
                m.text, m.sender, m.isSelf, m.kind, m.serverTimeAuthoritative,
                EXISTS (SELECT 1 FROM event_observations o WHERE o.timelineEventId = m.id AND o.origin = 'LIVE')
            FROM buffers b LEFT JOIN history_cursors c ON c.roomId = b.id
            LEFT JOIN network_history_cursors n ON n.networkId = b.networkId AND n.serverDerived = 1
            LEFT JOIN messages m ON m.bufferId = b.id AND (m.sender = 'historyfeed' AND m.kind = 'PRIVMSG'
                                                          OR m.text GLOB '[[]motd-history *')
            WHERE b.networkId = ? AND b.type = 'CHANNEL' AND b.name GLOB '#history-[0-9][0-9]'
                AND b.redirectToRoomId IS NULL
            ORDER BY b.name, m.serverTime, m.timelineOrder, m.id
        """
    }
}
