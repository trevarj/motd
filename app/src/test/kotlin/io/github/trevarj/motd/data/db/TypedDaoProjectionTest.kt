package io.github.trevarj.motd.data.db

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TypedDaoProjectionTest {
    private lateinit var db: MotdDatabase
    private var networkId = 0L

    @Before
    fun setUp() =
        runTest {
            db = inMemoryDb()
            networkId = db.networkDao().insert(network())
        }

    @After
    fun tearDown() = db.close()

    @Test
    fun privateNoticeRoutingReadsAndUpdatesOnlyTheSelectedNetworkFlags() =
        runTest {
            val dao = db.networkDao()
            val otherId = dao.insert(network("other"))
            val original = requireNotNull(dao.byId(networkId))
            assertNull(dao.routePrivateNoticesToServer(-1))
            assertEquals(false, dao.routePrivateNoticesToServer(networkId))
            dao.updateNetworkFlags(networkId, autoRegainPreferredNick = true, routePrivateNoticesToServer = true)
            assertEquals(true, dao.routePrivateNoticesToServer(networkId))
            assertEquals(false, dao.routePrivateNoticesToServer(otherId))
            dao.updateNetworkFlags(networkId, autoRegainPreferredNick = null, routePrivateNoticesToServer = false)
            assertEquals(original.copy(autoRegainPreferredNick = true), dao.byId(networkId))
        }

    @Test
    fun `history and target projections preserve fixed-query semantics`() =
        runTest {
            val channel = db.bufferDao().insert(buffer(networkId, "#motd"))
            val server = db.bufferDao().insert(buffer(networkId, "*", BufferType.SERVER))
            db.messageDao().insertAll(
                listOf(
                    message(channel, "first", serverTime = 10, dedupKey = "first", msgid = "m1"),
                    message(channel, "joined", serverTime = 20, dedupKey = "join", kind = MessageKind.JOIN),
                ),
            )

            assertEquals(MessageBoundaryRow(null, 20), db.messageDao().latestBoundary(channel))
            assertEquals(MessageBoundaryRow("m1", 10), db.messageDao().oldestBoundary(channel))
            assertEquals(2, db.messageDao().countForBuffer(channel))
            assertTrue(db.messageDao().hasStoredChat(channel))
            assertFalse(db.messageDao().hasStoredChat(server))
            assertEquals(channel, db.bufferDao().idForTarget(networkId, "#motd"))
            assertEquals(listOf(BufferTargetRow(channel, "#motd")), db.bufferDao().openTargets(networkId))
        }

    /**
     * soju answers CHATHISTORY for its console, so the resync pass has to see it. Every other SERVER
     * row — and that nick off a bouncer root — stays out.
     */
    @Test
    fun `open targets carry the bouncer console only on a bouncer root`() =
        runTest {
            val plainNetwork = db.networkDao().insert(network("plain"))
            val root = db.networkDao().byId(networkId)!!
            db.networkDao().update(root.copy(role = NetworkRole.BOUNCER_ROOT))
            val console =
                db.bufferDao().insert(
                    buffer(networkId, "bouncerserv", BufferType.SERVER).copy(displayName = "BouncerServ"),
                )
            db.bufferDao().insert(buffer(networkId, "*", BufferType.SERVER))
            val strayConsole =
                db.bufferDao().insert(buffer(plainNetwork, "bouncerserv", BufferType.SERVER))

            assertEquals(
                listOf(BufferTargetRow(console, "BouncerServ")),
                db.bufferDao().openTargets(networkId),
            )
            assertTrue(db.bufferDao().openTargets(plainNetwork).none { it.id == strayConsole })
        }

    @Test
    fun `history boundaries exclude local clock values but retain exact msgids`() =
        runTest {
            val channel = db.bufferDao().insert(buffer(networkId, "#motd"))
            db.messageDao().insertAll(
                listOf(
                    message(channel, "authoritative", serverTime = 100, dedupKey = "server")
                        .copy(serverTimeAuthoritative = true),
                    message(channel, "local only", serverTime = 200, dedupKey = "local")
                        .copy(serverTimeAuthoritative = false),
                ),
            )

            assertEquals(MessageBoundaryRow(null, 100), db.messageDao().latestBoundary(channel))

            db.messageDao().insertAll(
                listOf(
                    message(
                        channel,
                        "exact local clock",
                        serverTime = 300,
                        dedupKey = "exact",
                        msgid = "OpaqueCase",
                    ).copy(serverTimeAuthoritative = false),
                ),
            )

            assertEquals(MessageBoundaryRow("OpaqueCase", null), db.messageDao().latestBoundary(channel))
        }

    @Test
    fun `network history cursor ignores quarantined values and marks new writes trusted`() =
        runTest {
            db.openHelper.writableDatabase.execSQL(
                """INSERT INTO network_history_cursors(networkId, lastSuccessfulSync, serverDerived)
               VALUES (?, ?, 0)""",
                arrayOf<Any>(networkId, 100L),
            )

            assertNull(db.historyCursorDao().networkLastSuccessfulSync(networkId))

            db.historyCursorDao().setNetworkLastSuccessfulSync(networkId, 200L)
            assertEquals(200L, db.historyCursorDao().networkLastSuccessfulSync(networkId))
            db.openHelper.writableDatabase
                .query(
                    "SELECT serverDerived FROM network_history_cursors WHERE networkId = $networkId",
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(1, cursor.getInt(0))
                }
        }

    @Test
    fun `bouncer transcript projection retains newest hundred in display order input`() =
        runTest {
            val transcript = db.bufferDao().insert(buffer(networkId, "BouncerServ", BufferType.SERVER))
            val olderIds =
                db.messageDao().insertAll(
                    (1..100).map { message(transcript, "old $it", serverTime = 1, dedupKey = "old-$it") },
                )
            val (history, command, reply) =
                db.messageDao().insertAll(
                    listOf(
                        message(transcript, "backfill", sender = "me", serverTime = 20, dedupKey = "history", isSelf = true),
                        message(transcript, "help", sender = "me", serverTime = 10, dedupKey = "command", isSelf = true),
                        message(transcript, "commands", sender = "BouncerServ", serverTime = 10, dedupKey = "reply"),
                    ),
                )

            suspend fun observe(
                id: Long,
                origin: ObservationOrigin,
            ) {
                db.canonicalTimelineDao().insertObservation(
                    EventObservationEntity(
                        networkId = networkId,
                        timelineEventId = id,
                        origin = origin,
                        connectionGeneration = null,
                        receiveOrder = id,
                        batchId = null,
                        timeProvenance = TimeProvenance.SERVER_TAG,
                        semanticFingerprint = byteArrayOf(),
                        batchExactOrdinal = null,
                        observedAt = 30,
                    ),
                )
            }
            observe(history, ObservationOrigin.HISTORY)
            observe(command, ObservationOrigin.LOCAL_SEND)
            observe(reply, ObservationOrigin.LIVE)
            observe(reply, ObservationOrigin.HISTORY)

            val rows = db.messageDao().observeBouncerTranscript(networkId).first()
            assertEquals(
                listOf(
                    BouncerTranscriptRow(id = history, sender = "me", text = "backfill", serverTime = 20, isSelf = true, live = false),
                    BouncerTranscriptRow(id = reply, sender = "BouncerServ", text = "commands", serverTime = 10, isSelf = false, live = true),
                    BouncerTranscriptRow(id = command, sender = "me", text = "help", serverTime = 10, isSelf = true, live = true),
                ),
                rows.take(3),
            )
            assertEquals(olderIds.asReversed().take(97), rows.drop(3).map { it.id })
            assertFalse(rows.last().live)
        }
}
