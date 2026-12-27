package io.github.trevarj.motd.data.visibility

import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.EventRedirectEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkIdentityEntity
import io.github.trevarj.motd.data.db.buffer
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.db.message
import io.github.trevarj.motd.data.db.network
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.PresenceMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatPeekReaderTest {
    private lateinit var db: MotdDatabase
    private lateinit var reader: ChatPeekReader
    private var networkId = 0L
    private var roomId = 0L

    @Before
    fun setUp() =
        runTest {
            db = inMemoryDb(directCommit = true)
            reader = ChatPeekReader(db)
            networkId = db.networkDao().insert(network("Libera"))
            roomId = db.bufferDao().insert(buffer(networkId, "#room", readMarkerTime = 10).copy(archived = true))
        }

    @After
    fun tearDown() = db.close()

    @Test
    fun redirectedRoomUsesItsOwnVisibilityBeforeTakingTheNewestSixAndDoesNotAdvanceReadState() =
        runTest {
            val alias = db.bufferDao().insert(buffer(networkId, "#old").copy(redirectToRoomId = roomId))
            val otherNetwork = db.networkDao().insert(network("Elsewhere"))
            val otherRoom = db.bufferDao().insert(buffer(otherNetwork, "#room"))
            db.networkIdentityDao().upsert(NetworkIdentityEntity(networkId, caseMapping = "ascii"))
            val ids =
                db.messageDao().insertAll(
                    listOf(
                        message(roomId, "older", "bob", 20, "older"),
                        message(roomId, "second", "bob", 30, "second").copy(timelineOrder = 9),
                        message(roomId, "first", "bob", 30, "first").copy(timelineOrder = 8),
                        message(roomId, "third", "foo{", 40, "third", MessageKind.ACTION),
                        message(roomId, "fourth", "carol", 50, "fourth", MessageKind.NOTICE).copy(senderAccount = "other"),
                        message(roomId, "self", "foo[", 60, "self", isSelf = true),
                        message(roomId, "latest", "dave", 70, "latest", hasMention = true),
                        message(roomId, "coalesced", "dave", 80, "coalesced"),
                        message(roomId, "hidden nick", "foo[", 90, "hidden"),
                        message(roomId, "covered account", "renamed", 100, "covered").copy(senderAccount = "ignored"),
                        message(roomId, "presence", "dave", 110, "presence", MessageKind.JOIN),
                        message(roomId, "removed", "dave", 120, "removed", MessageKind.REDACTED),
                        message(alias, "stale", "bob", 130, "stale"),
                        message(otherRoom, "wrong network", "bob", 140, "other"),
                    ),
                )
            db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(ids[7], ids[6]))
            val spec =
                MessageVisibilitySpec(
                    presenceMode = PresenceMode.ALL,
                    showRedactedMessages = true,
                    fools = setOf("Foo["),
                    foolsMode = FoolsMode.HIDE,
                    revealHiddenFools = true,
                    foolAccounts =
                        mapOf(
                            networkId to mapOf("ignored" to FoolPreferences(FoolsMode.COLLAPSE)),
                            otherNetwork to mapOf("other" to FoolPreferences(FoolsMode.HIDE)),
                        ),
                )
            val before = db.bufferDao().rawById(roomId)
            val rows = reader.observe(alias, spec).first()
            assertEquals(listOf("first", "second", "third", "fourth", "self", "latest"), rows.map { it.text })
            assertTrue(rows.all { it.roomId == roomId && it.displayName == "#room" && it.networkName == "Libera" })
            assertEquals(before, db.bufferDao().rawById(roomId))
        }

    @Test
    fun emptyAndCompletelyFilteredRoomsKeepTheirHeaderButUnavailableRoomsDoNot() =
        runTest {
            val spec = MessageVisibilitySpec(fools = setOf("alice"))
            val empty = reader.observe(roomId, spec).first().single()
            assertEquals("#room", empty.displayName)
            assertEquals("Libera", empty.networkName)
            assertNull(empty.text)
            db.messageDao().insertAll(listOf(message(roomId, "not for preview", "alice", 100, "excluded")))
            assertEquals(empty, reader.observe(roomId, spec).first().single())
            for (room in listOf(
                buffer(networkId, "server", BufferType.SERVER),
                buffer(networkId, "bob", BufferType.QUERY).copy(dismissed = true),
                buffer(networkId, "#leaving").copy(pendingCloseAt = 3),
            )) {
                val id = db.bufferDao().insert(room)
                assertTrue(reader.observe(id, spec).first().isEmpty())
            }
            db.networkDao().update(checkNotNull(db.networkDao().byId(networkId)).copy(hiddenLocally = true))
            assertTrue(reader.observe(roomId, spec).first().isEmpty())
        }

    @Test
    fun largePasteIsBoundedAsPlainUnicodeAndLocalCoverageIsDisclosed() =
        runTest {
            val dm = db.bufferDao().insert(buffer(networkId, "alice", BufferType.QUERY).copy(advertisedLatestTime = 50_000))
            val plain = "a".repeat(318) + "\uD801\uDC37" + "b".repeat(32_768)
            db.messageDao().insertAll(listOf(message(dm, plain, "alice", 1_000, "paste").copy(ircFormattedText = "not the plain text")))
            val row = reader.observe(dm, MessageVisibilitySpec()).first().single()
            assertEquals("a".repeat(318) + "\uD801\uDC37…", row.text)
            assertTrue(row.historyPartial)
        }

    @Test
    fun presenceFloodDoesNotResurfaceAnAncientConversationAsRecent() =
        runTest {
            db.messageDao().insertAll(
                listOf(message(roomId, "old", "alice", 1, "old")) +
                    List(120) { message(roomId, "join", "nick$it", 100L + it, "join-$it", MessageKind.JOIN) },
            )
            assertNull(
                reader
                    .observe(roomId, MessageVisibilitySpec())
                    .first()
                    .single()
                    .text,
            )
        }
}
