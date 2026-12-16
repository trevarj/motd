package io.github.trevarj.motd.historybench

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.trevarj.motd.MotdApplication
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentSource
import io.github.trevarj.motd.attachment.AttachmentUploadContext
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.attachment.SOJU_FILEHOST_TOKEN
import io.github.trevarj.motd.attachment.UploadProgress
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.RoomAliasEntity
import io.github.trevarj.motd.data.db.RoomAliasNamespace
import io.github.trevarj.motd.data.db.RoomEntity
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.service.ConnectionLifecycleActor
import io.github.trevarj.motd.service.ConnectionRegistry
import io.github.trevarj.motd.service.ManagedConnection
import io.github.trevarj.motd.service.WakeCause
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

internal object NetworkBench {
    suspend fun registry(): JSONObject =
        JSONObject().apply {
            for (size in listOf(1, 8)) put(size.toString(), registryRounds(size))
        }

    private suspend fun registryRounds(size: Int): JSONArray {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = ConnectionRegistry(scope, { _, _ -> BenchActor() }, { false })
        try {
            val rows = List(size) { fixtureNetwork(it + 1L) }
            registry.beginStart()
            registry.reconcile(rows.map { it to it.name }, rows.map { it.id }.toSet(), emptySet())
            val actors =
                registry.snapshot.value.actors.entries
                    .toList()
            val result = JSONArray()
            repeat(5) { round ->
                var checksum = 0L
                val sample =
                    measure {
                        repeat(REGISTRY_CALLBACKS) { ordinal ->
                            val actor = actors[ordinal % size]
                            check(registry.runIfCurrent(actor.key, actor.value.generation) { checksum += ordinal })
                        }
                    }
                check(checksum == REGISTRY_CALLBACKS.toLong() * (REGISTRY_CALLBACKS - 1) / 2)
                if (round > 0) result.put(sample.put("callbacks", REGISTRY_CALLBACKS).put("checksum", checksum))
            }
            return result
        } finally {
            scope.cancel()
        }
    }

    suspend fun mirror(
        app: MotdApplication,
        seams: HistoryBenchEntryPoint,
    ): JSONObject {
        val db = app.database
        val dao = db.networkDao()
        val root = dao.insert(fixtureNetwork(0, NetworkRole.BOUNCER_ROOT))
        val sql = db.openHelper.writableDatabase
        val result = JSONObject()
        try {
            sql.execSQL("CREATE TABLE bench_network_updates (count INTEGER NOT NULL)")
            sql.execSQL("INSERT INTO bench_network_updates VALUES (0)")
            sql.execSQL(
                """CREATE TRIGGER bench_network_update AFTER UPDATE ON networks WHEN OLD.parentId = $root
                    BEGIN UPDATE bench_network_updates SET count = count + 1; END""",
            )
            for (size in listOf(8, 128)) {
                val rows = List(size) { (it + 1).toString() }
                for (id in rows) {
                    dao.insert(fixtureNetwork(0, NetworkRole.BOUNCER_CHILD).copy(parentId = root, bouncerNetId = id, bouncerNetworkName = "wire-$id"))
                }
                val status = rows.map { IrcEvent.BouncerNetworkState(it, mapOf("state" to "connected")) }
                val unchanged = rows.map { IrcEvent.BouncerNetworkState(it, mapOf("name" to "wire-$it", "host" to FIXTURE_HOST, "port" to "6697")) }
                val sink = seams.events()
                val rounds = JSONArray()
                repeat(5) { round ->
                    sql.execSQL("UPDATE bench_network_updates SET count = 0")
                    val processing =
                        measure {
                            repeat(512 / size) {
                                for (i in rows.indices) {
                                    sink.process(root, status[i])
                                    sink.process(root, unchanged[i])
                                }
                            }
                        }
                    val updates =
                        db.query(SimpleSQLiteQuery("SELECT count FROM bench_network_updates")).use {
                            check(it.moveToFirst())
                            it.getInt(0)
                        }
                    check(dao.childrenOf(root).mapNotNull { it.bouncerNetworkName }.toSet() == rows.map { "wire-$it" }.toSet())
                    if (round > 0) rounds.put(processing.put("notifications", 1024).put("sqlUpdates", updates))
                }
                val target = rows.last()
                sink.process(root, IrcEvent.BouncerNetworkState(target, mapOf("name" to "renamed-$target")))
                check(dao.childrenOf(root).single { it.bouncerNetId == target }.bouncerNetworkName == "renamed-$target")
                result.put(size.toString(), rounds)
                sql.execSQL("DELETE FROM networks WHERE parentId = ?", arrayOf(root))
            }
            return result
        } finally {
            sql.execSQL("DROP TRIGGER IF EXISTS bench_network_update")
            sql.execSQL("DROP TABLE IF EXISTS bench_network_updates")
            dao.deleteLocalTree(root)
        }
    }

    suspend fun markerSeed(
        app: MotdApplication,
        child: Long,
        count: Int,
    ): JSONObject {
        require(count in 0..244)
        val db = app.database
        db.withTransaction {
            repeat(count) { ordinal ->
                val nick = "benchmarker$ordinal"
                val room =
                    db.bufferDao().insert(
                        RoomEntity(
                            networkId = child,
                            name = nick,
                            displayName = nick,
                            type = BufferType.QUERY,
                            archived = true,
                            readMarkerTime = MARKER_TIME.takeIf { ordinal % 2 == 0 },
                        ),
                    )
                db.roomAliasDao().insertIgnore(
                    RoomAliasEntity(networkId = child, namespace = RoomAliasNamespace.PROVISIONAL_NICK, value = nick, roomId = room),
                )
            }
        }
        return JSONObject().put("targets", count).put("setFloor", MARKER_TIME)
    }

    suspend fun markerProof(
        app: MotdApplication,
        child: Long,
        count: Int,
    ): JSONObject {
        require(count in 0..244)
        var settled = 0
        withTimeout(10_000) {
            do {
                settled =
                    app.database
                        .query(
                            SimpleSQLiteQuery(
                                """SELECT COUNT(*) FROM buffers WHERE networkId = ? AND type = 'QUERY' AND name GLOB 'benchmarker[0-9]*'
                                    AND (
                                        (CAST(substr(name, 12) AS INTEGER) % 2 = 0 AND readMarkerTime = ? AND localReadAnchorTime = ?)
                                        OR (CAST(substr(name, 12) AS INTEGER) % 2 != 0 AND readMarkerTime IS NULL AND localReadAnchorTime IS NULL)
                                    )""",
                                arrayOf(child, MARKER_TIME, MARKER_TIME),
                            ),
                        ).use {
                            check(it.moveToFirst())
                            it.getInt(0)
                        }
                if (settled != count) delay(100)
            } while (settled != count)
        }
        return JSONObject().put("settled", settled).put("elapsedMs", SystemClock.elapsedRealtime())
    }

    suspend fun uploads(
        seams: HistoryBenchEntryPoint,
        child: Long,
        port: Int,
    ): JSONArray {
        require(port in 1024..65535)
        val endpoint = "https://$FIXTURE_HOST:$port/uploads"
        val advertised =
            withTimeout(15_000) {
                val states =
                    seams
                        .connections()
                        .connectionStates
                        .first {
                            (it[child] as? IrcClientState.Ready)?.isupport?.get(SOJU_FILEHOST_TOKEN)?.trimEnd('/') == endpoint
                        }
                (states.getValue(child) as IrcClientState.Ready).isupport.getValue(SOJU_FILEHOST_TOKEN)
            }
        val source = AttachmentSource.Text("motd upload\n".repeat(341) + "test", "network-bench.txt")
        val config = PasteBackendConfig(backend = AttachmentBackend.SOJU_FILEHOST)
        val context = AttachmentUploadContext(networkId = child, expectedSojuFileHostUrl = advertised)
        val results = JSONArray()
        repeat(6) { round ->
            var url = ""
            val elapsed =
                measure {
                    val receipt =
                        seams
                            .uploader()
                            .upload(source, config, context)
                            .filterIsInstance<UploadProgress.Complete>()
                            .single()
                            .record
                    check(receipt.sizeBytes == source.text.length.toLong())
                    url = receipt.url
                }
            check(url.startsWith("$endpoint/"))
            results.put(elapsed.put("url", url).put("warmup", round == 0))
        }
        return results
    }

    private suspend inline fun measure(block: () -> Unit): JSONObject {
        val allocatedBefore = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
        val cpuBefore = Process.getElapsedCpuTime()
        val before = SystemClock.elapsedRealtimeNanos()
        block()
        val elapsed = SystemClock.elapsedRealtimeNanos() - before
        val cpu = Process.getElapsedCpuTime() - cpuBefore
        val allocatedAfter = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
        return JSONObject()
            .put("elapsedNs", elapsed)
            .put("processCpuMs", cpu)
            .put("allocatedBytes", if (allocatedBefore != null && allocatedAfter != null) allocatedAfter - allocatedBefore else JSONObject.NULL)
    }

    private fun fixtureNetwork(
        id: Long,
        role: NetworkRole = NetworkRole.DIRECT,
    ) = NetworkEntity(
        id = id,
        name = "bench-$id",
        role = role,
        host = FIXTURE_HOST,
        port = 6697,
        nick = "bench",
        username = "bench",
        realname = "Network benchmark",
        autoConnect = false,
        hiddenLocally = role == NetworkRole.BOUNCER_CHILD,
    )

    private class BenchActor : ConnectionLifecycleActor {
        override val connection: ManagedConnection? = null
        override var isAlive = false
            private set

        override fun start() {
            isAlive = true
        }

        override fun stop() {
            isAlive = false
        }

        override suspend fun stopAndJoin() = stop()

        override fun onNetworkAvailable(cause: WakeCause) = Unit

        override fun onNetworkLost() = Unit
    }

    private const val REGISTRY_CALLBACKS = 8192
    private const val MARKER_TIME = 1_767_225_600_000L
    private const val FIXTURE_HOST = "127.0.0.1"
}
