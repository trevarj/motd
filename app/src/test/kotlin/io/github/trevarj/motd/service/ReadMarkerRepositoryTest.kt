package io.github.trevarj.motd.service

import androidx.room.withTransaction
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.buffer
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.db.message
import io.github.trevarj.motd.data.db.network
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReadMarkerRepositoryTest {
    private lateinit var db: MotdDatabase
    private lateinit var repository: ReadMarkerRepository
    private var networkId = 0L

    @Before
    fun setUp() =
        runTest {
            db = inMemoryDb(directCommit = true)
            repository = ReadMarkerRepository(db)
            networkId = db.networkDao().insert(network())
        }

    @After
    fun tearDown() = db.close()

    @Test
    fun `bulk boundary is newest incoming chat and ignores unsafe newer rows`() =
        runTest {
            val channel = db.bufferDao().insert(buffer(networkId, "#motd"))
            val server = db.bufferDao().insert(buffer(networkId, "*", BufferType.SERVER))
            db.messageDao().insertAll(
                listOf(
                    message(channel, "incoming", serverTime = 100, dedupKey = "incoming"),
                    message(
                        channel,
                        "pending self",
                        serverTime = 500,
                        dedupKey = "pending",
                        isSelf = true,
                        pendingLabel = "label",
                    ),
                    message(
                        channel,
                        "joined",
                        serverTime = 600,
                        dedupKey = "join",
                        kind = MessageKind.JOIN,
                    ),
                    message(server, "server", serverTime = 700, dedupKey = "server"),
                ),
            )

            assertEquals(
                listOf(BufferReadMarker(channel, "#motd", 100, 1L)),
                repository.latestIncoming(listOf(channel, server)),
            )
        }

    @Test
    fun `stored snapshot includes unset markers but excludes server buffers`() =
        runTest {
            val channel = db.bufferDao().insert(buffer(networkId, "#motd", readMarkerTime = 123))
            val query = db.bufferDao().insert(buffer(networkId, "alice", BufferType.QUERY))
            db.bufferDao().insert(buffer(networkId, "*", BufferType.SERVER, readMarkerTime = 999))

            assertEquals(
                listOf(
                    BufferReadMarker(channel, "#motd", 123),
                    BufferReadMarker(query, "alice", null),
                ),
                repository.storedForNetwork(networkId),
            )
        }

    @Test
    fun `reconnect candidate comes from local anchor and never lowers known remote marker`() =
        runTest {
            val room = db.bufferDao().insert(buffer(networkId, "#motd"))
            val ids =
                db.messageDao().insertAll(
                    listOf(
                        message(room, "first", serverTime = 100, dedupKey = "first"),
                        message(room, "second", serverTime = 200, dedupKey = "second"),
                    ),
                )
            db.bufferDao().advanceLocalReadAnchor(room, 100, ids.first())
            db.bufferDao().advanceReadMarker(room, 150)

            assertEquals(
                listOf(BufferReadMarker(room, "#motd", 150, ids.first())),
                repository.storedForNetwork(networkId),
            )
        }

    @Test
    fun `future pending anchor resolves wire marker to newest authoritative chat`() =
        runTest {
            val room = db.bufferDao().insert(buffer(networkId, "#motd"))
            val authoritativeId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(room, "safe", serverTime = 100, dedupKey = "safe")),
                    ).single()
            val pendingId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            message(
                                room,
                                "future",
                                serverTime = 10_000,
                                dedupKey = "future",
                                isSelf = true,
                                pendingLabel = "attempt",
                            ).copy(serverTimeAuthoritative = false),
                        ),
                    ).single()

            val boundary = db.messageDao().authoritativeChatAtOrBefore(room, 10_000, pendingId)

            assertEquals(authoritativeId, boundary?.eventId)
            assertEquals(100L, boundary?.timestamp)
        }

    @Test
    fun `settlement waits for both durable fields to advance independently for each room`() =
        runTest {
            val dao = db.bufferDao()
            val one = dao.insert(buffer(networkId, "#one"))
            val two = dao.insert(buffer(networkId, "#two"))
            val settlement = async { repository.awaitReadMarkerFloors(mutableMapOf(one to 100L, two to 200L)) { true } }
            runCurrent()

            dao.advanceReadMarker(one, 110)
            dao.advanceLocalReadAnchor(two, 200, 0)
            runCurrent()
            assertFalse(settlement.isCompleted)

            dao.advanceLocalReadAnchor(one, 100, 0)
            dao.advanceReadMarker(two, 199)
            runCurrent()
            assertFalse(settlement.isCompleted)

            dao.advanceReadMarker(two, 200)
            settlement.await()
        }

    @Test
    fun `a redirected request follows its canonical marker and anchor during settlement`() =
        runTest {
            val dao = db.bufferDao()
            val requested = buffer(networkId, "former", BufferType.QUERY)
            val former = dao.insert(requested)
            val winner = dao.insert(buffer(networkId, "current", BufferType.QUERY, readMarkerTime = 99))
            val settlement = async { repository.awaitReadMarkerFloors(mutableMapOf(former to 100L)) { true } }
            runCurrent()

            dao.update(requested.copy(id = former, redirectToRoomId = winner))
            dao.advanceReadMarker(winner, 100)
            runCurrent()
            assertFalse(settlement.isCompleted)

            dao.advanceLocalReadAnchor(winner, 101, 0)
            settlement.await()
        }

    @Test
    fun `settlement beyond SQLite bind limits still waits for the last room`() =
        runTest {
            val dao = db.bufferDao()
            val floors = mutableMapOf<Long, Long>()
            db.withTransaction {
                repeat(1_000) {
                    val id = dao.insert(buffer(networkId, "#room$it", readMarkerTime = 100))
                    floors[id] = 100L
                }
            }
            val last = dao.insert(buffer(networkId, "#last", readMarkerTime = 100))
            floors[last] = 101L
            val settlement = async { repository.awaitReadMarkerFloors(floors) { true } }
            runCurrent()
            assertFalse(settlement.isCompleted)

            dao.advanceReadMarker(last, 101)
            dao.advanceLocalReadAnchor(last, 101, 0)
            settlement.await()
        }
}
