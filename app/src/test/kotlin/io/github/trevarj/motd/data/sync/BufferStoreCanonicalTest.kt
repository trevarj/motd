package io.github.trevarj.motd.data.sync

import androidx.paging.LoadType
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.room.withTransaction
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.HistoryCursorEntity
import io.github.trevarj.motd.data.db.HistoryGapEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ObservationOrigin
import io.github.trevarj.motd.data.db.ReactionEntity
import io.github.trevarj.motd.data.db.TimeProvenance
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.repo.ChatHistoryMediatorFactory
import io.github.trevarj.motd.data.repo.MessageRepositoryImpl
import io.github.trevarj.motd.data.saved.SavedMessageSource
import io.github.trevarj.motd.data.saved.SavedMessagesRepository
import io.github.trevarj.motd.di.AppClock
import io.github.trevarj.motd.service.NotificationRoomMergeListener
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(androidx.paging.ExperimentalPagingApi::class)
class BufferStoreCanonicalTest {
    private lateinit var db: MotdDatabase
    private lateinit var store: BufferStore
    private var networkId = 0L

    @Before
    fun setUp() =
        runTest {
            db = inMemoryDb()
            store = BufferStore(db)
            networkId =
                db.networkDao().insert(
                    NetworkEntity(
                        name = "network",
                        role = NetworkRole.DIRECT,
                        host = "irc.example",
                        port = 6697,
                        nick = "me",
                        username = "me",
                        realname = "Me",
                    ),
                )
        }

    @After
    fun tearDown() = db.close()

    @Test
    fun `room merges retain the earliest anchor and clear redirect placement`() =
        runTest {
            val winner = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            db.bufferDao().setAnchored(loser.id, true)
            db.bufferDao().setAnchored(winner.id, true)
            db.bufferDao().setPinned(winner.id, true)
            val merged = store.mergeRooms(winner.id, loser.id)
            assertEquals(0, merged.anchorOrder)
            assertTrue(merged.pinned)
            assertEquals(listOf(winner.id), db.bufferDao().anchoredRooms().map { it.id })
            assertEquals(null, db.bufferDao().rawById(loser.id)!!.anchorOrder)
            db.bufferDao().setAnchored(loser.id, false)
            assertEquals(null, db.bufferDao().rawById(winner.id)!!.anchorOrder)
            val third = store.getOrCreate(networkId, "carol", "Carol", BufferType.QUERY)
            db.bufferDao().setAnchored(third.id, true)
            assertEquals(0, store.mergeRooms(winner.id, third.id).anchorOrder)
        }

    @Test
    fun `room merges preserve the later notification mute without muting unread state`() =
        runTest {
            val winner = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            db.bufferDao().extendNotificationMute(winner.id, 100)
            db.bufferDao().extendNotificationMute(loser.id, 200)
            val merged = store.mergeRooms(winner.id, loser.id)
            assertEquals(200L, merged.notificationMuteUntil)
            assertFalse(merged.muted)
            assertEquals(null, merged.localUnreadFloorTime)
            assertEquals(merged.notificationMuteUntil, db.bufferDao().observeById(loser.id)?.notificationMuteUntil)
        }

    @Test
    fun `room merge retains the canonical winners archive choice`() =
        runTest {
            val winner = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            db.bufferDao().setArchived(winner.id, false)
            db.bufferDao().setArchived(loser.id, true)

            val merged = store.mergeRooms(winner.id, loser.id)

            assertFalse(merged.archived)
            assertFalse(db.bufferDao().observeById(winner.id)!!.archived)
        }

    @Test
    fun differentAccountsReusingNickRemainSeparate() =
        runTest {
            val provisional = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val first = store.bindQueryIdentity(provisional.id, networkId, "alice", "Alice", "acct-a")
            val second = store.bindQueryIdentity(first.id, networkId, "alice", "Alice", "acct-b")

            assertNotEquals(first.id, second.id)
            assertEquals("Alice", first.displayName)
            assertEquals("Alice", second.displayName)

            val firstAgain = store.bindQueryIdentity(first.id, networkId, "alice", "Alicia", "acct-a")
            val secondAgain = store.bindQueryIdentity(first.id, networkId, "alice", "Alice2", "acct-b")
            assertEquals(first.id, firstAgain.id)
            assertEquals(second.id, secondAgain.id)
            assertEquals("Alicia", firstAgain.displayName)
            assertEquals("Alice2", secondAgain.displayName)
        }

    @Test
    fun accountlessPmUsesLatestVerifiedNick_withoutMergingReusedAccounts() =
        runTest {
            val provisional = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val accountA =
                store.bindQueryIdentity(
                    provisional.id,
                    networkId,
                    "alice",
                    "Alice A",
                    "acct-a",
                )
            val accountB =
                store.bindQueryIdentity(
                    accountA.id,
                    networkId,
                    "alice",
                    "Alice B",
                    "acct-b",
                )

            assertNotEquals(accountA.id, accountB.id)
            assertEquals(accountB.id, store.resolveQueryRoom(networkId, "alice", null)?.id)
            assertEquals(accountA.id, store.resolveQueryRoom(networkId, "alice", "acct-a")?.id)

            store.bindQueryIdentity(accountB.id, networkId, "alice", "Alice A2", "acct-a")
            assertEquals(accountA.id, store.resolveQueryRoom(networkId, "alice", null)?.id)
            assertEquals("Alice A2", db.bufferDao().observeById(accountA.id)?.displayName)
        }

    @Test
    fun nickChangeDoesNotMergeRoomsWithDifferentVerifiedAccounts() =
        runTest {
            val old = store.getOrCreate(networkId, "oldnick", "OldNick", BufferType.QUERY)
            val accountA =
                store.bindQueryIdentity(
                    old.id,
                    networkId,
                    "oldnick",
                    "OldNick",
                    "acct-a",
                )
            val next = store.getOrCreate(networkId, "newnick", "NewNick", BufferType.QUERY)
            val accountB =
                store.bindQueryIdentity(
                    next.id,
                    networkId,
                    "newnick",
                    "NewNick",
                    "acct-b",
                )

            val changed =
                checkNotNull(
                    store.bindNickChange(networkId, "oldnick", "newnick", "NewNick"),
                )

            assertEquals(accountA.id, changed.id)
            assertNotEquals(accountA.id, accountB.id)
            assertEquals(accountA.id, store.resolveQueryRoom(networkId, "newnick", "acct-a")?.id)
            assertEquals(accountB.id, store.resolveQueryRoom(networkId, "newnick", "acct-b")?.id)
            assertEquals(
                2,
                db
                    .bufferDao()
                    .observeChatList()
                    .first()
                    .size,
            )
        }

    @Test
    fun knownAccountMergesExistingAccountlessNickRoom() =
        runTest {
            val alice = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val accountRoom =
                store.bindQueryIdentity(
                    alice.id,
                    networkId,
                    "alice",
                    "Alice",
                    "acct-a",
                )
            val provisionalBob = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            db.messageDao().insertAll(
                listOf(
                    MessageEntity(
                        bufferId = provisionalBob.id,
                        serverTime = 1_000,
                        sender = "bob",
                        kind = MessageKind.PRIVMSG,
                        text = "before account evidence",
                        dedupKey = "bob-before-account",
                    ),
                ),
            )

            val bound =
                store.bindQueryIdentity(
                    provisionalBob.id,
                    networkId,
                    "bob",
                    "Bob",
                    "acct-a",
                )

            assertEquals(accountRoom.id, bound.id)
            assertEquals(accountRoom.id, db.bufferDao().observeById(provisionalBob.id)?.id)
            assertEquals(1, db.messageDao().countForBuffer(accountRoom.id))
            assertEquals(
                1,
                db
                    .bufferDao()
                    .observeChatList()
                    .first()
                    .size,
            )
        }

    @Test
    fun channelPromotionClearsDismissedQueryState() =
        runTest {
            val query = store.getOrCreate(networkId, "#room", "#room", BufferType.QUERY)
            db.messageDao().insertAll(
                listOf(
                    MessageEntity(
                        bufferId = query.id,
                        msgid = "query-history",
                        serverTime = 100,
                        sender = "peer",
                        kind = MessageKind.PRIVMSG,
                        text = "old query",
                        dedupKey = "query-history",
                    ),
                ),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(0, query.id, "old", 10, "query-history", 100),
            )
            db.bufferDao().deleteBuffer(query.id)

            val channel = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)

            assertEquals(query.id, channel.id)
            assertEquals(BufferType.CHANNEL, channel.type)
            assertFalse(channel.dismissed)
            assertEquals(null, channel.historyDiscardedThroughMsgid)
            assertEquals(null, channel.historyDiscardedThroughTime)
            assertEquals(null, db.historyCursorDao().byRoom(channel.id))
            assertTrue(db.historyGapDao().forRoom(channel.id).isEmpty())
            assertFalse(db.bufferDao().isDiscardedMessageId(channel.id, "query-history"))
            assertTrue(
                db
                    .bufferDao()
                    .observeChatList()
                    .first()
                    .any { it.bufferId == channel.id },
            )
        }

    @Test
    fun visibleQueryPromotionPreservesReadAndHistoryState() =
        runTest {
            val query = store.getOrCreate(networkId, "#visible", "#visible", BufferType.QUERY)
            db.bufferDao().update(
                query.copy(
                    readMarkerTime = 100,
                    localReadAnchorTime = 101,
                    localUnreadFloorTime = 99,
                    oldestFetchedTime = 50,
                    historyComplete = true,
                ),
            )
            val cursor =
                HistoryCursorEntity(
                    roomId = query.id,
                    newestMsgid = "newest",
                    newestServerTime = 100,
                    oldestMsgid = "oldest",
                    oldestServerTime = 50,
                    historyComplete = true,
                )
            db.historyCursorDao().upsert(cursor)

            val channel = store.getOrCreate(networkId, "#visible", "#visible", BufferType.CHANNEL)

            assertEquals(100L, channel.readMarkerTime)
            assertEquals(101L, channel.localReadAnchorTime)
            assertEquals(99L, channel.localUnreadFloorTime)
            assertEquals(50L, channel.oldestFetchedTime)
            assertTrue(channel.historyComplete)
            assertEquals(cursor, db.historyCursorDao().byRoom(channel.id))
        }

    @Test
    fun historyDiscoveryOnlyDismissesNewQueries() =
        runTest {
            val visible = store.getOrCreate(networkId, "visible", "Visible", BufferType.QUERY)

            val existing =
                store.getOrCreate(
                    networkId,
                    "visible",
                    "Visible",
                    BufferType.QUERY,
                    initiallyDismissed = true,
                )
            val discovered =
                store.getOrCreate(
                    networkId,
                    "discovered",
                    "Discovered",
                    BufferType.QUERY,
                    initiallyDismissed = true,
                )

            assertEquals(visible.id, existing.id)
            assertFalse(existing.dismissed)
            assertTrue(discovered.dismissed)
        }

    @Test
    fun visibleRoomDoesNotInheritDismissedShellReadFloorOnMerge() =
        runTest {
            val shell = store.getOrCreate(networkId, "oldnick", "OldNick", BufferType.QUERY)
            db.messageDao().insertAll(
                listOf(
                    MessageEntity(
                        bufferId = shell.id,
                        msgid = "old",
                        serverTime = 100,
                        sender = "oldnick",
                        kind = MessageKind.PRIVMSG,
                        text = "old",
                        dedupKey = "old",
                    ),
                ),
            )
            db.bufferDao().update(shell.copy(localUnreadFloorTime = 10_000))
            db.bufferDao().deleteBuffer(shell.id)
            val visible = store.getOrCreate(networkId, "newnick", "NewNick", BufferType.QUERY)

            val merged = store.mergeRooms(shell.id, visible.id)

            assertFalse(merged.dismissed)
            assertEquals(null, merged.localReadAnchorTime)
            assertEquals(null, merged.localUnreadFloorTime)
            assertEquals(100L, merged.historyDiscardedThroughTime)
        }

    @Test
    fun roomMergeRekeysExactFingerprintAliasesForMovedEvents() =
        runTest {
            val winner = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            val timeline = CanonicalTimelineStore(db)
            val original =
                MessageEntity(
                    bufferId = loser.id,
                    serverTime = 4_000,
                    sender = "bob",
                    normalizedActor = "bob",
                    kind = MessageKind.PRIVMSG,
                    text = "authoritative without msgid",
                    dedupKey = "diagnostic-only",
                )
            val first =
                timeline.ingest(
                    TimelineObservation(
                        networkId,
                        original,
                        ObservationOrigin.HISTORY,
                        1,
                        batchId = "history-a",
                        timeProvenance = TimeProvenance.SERVER_TAG,
                    ),
                )

            store.mergeRooms(winner.id, loser.id)
            val replay =
                timeline.ingest(
                    TimelineObservation(
                        networkId,
                        original.copy(bufferId = winner.id),
                        ObservationOrigin.HISTORY,
                        1,
                        batchId = "history-b",
                        timeProvenance = TimeProvenance.SERVER_TAG,
                    ),
                )

            assertEquals(first.event.id, replay.event.id)
            assertEquals(1, db.messageDao().countForBuffer(winner.id))
        }

    @Test
    fun roomMergeKeepsUsingCanonicalIdAfterFirstAliasCollisionCoalescesMovedEvent() =
        runTest {
            val winner = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            val timeline = CanonicalTimelineStore(db)

            fun observation(
                roomId: Long,
                msgid: String?,
            ) = TimelineObservation(
                networkId = networkId,
                event =
                    MessageEntity(
                        bufferId = roomId,
                        msgid = msgid,
                        serverTime = 4_500,
                        sender = "same",
                        normalizedActor = "same",
                        kind = MessageKind.PRIVMSG,
                        text = "same authoritative event",
                        isSelf = true,
                        dedupKey = "diagnostic-only",
                    ),
                origin = ObservationOrigin.HISTORY,
                connectionGeneration = 1,
                batchId = "overlap",
                timeProvenance = TimeProvenance.SERVER_TAG,
            )
            val winnerEvent = timeline.ingest(observation(winner.id, msgid = null)).event
            val loserEvent = timeline.ingest(observation(loser.id, msgid = "source-msgid")).event
            db.reactionDao().upsert(
                ReactionEntity(
                    bufferId = loser.id,
                    targetMsgid = "source-msgid",
                    actorKey = "nick:peer",
                    sender = "Peer",
                    emoji = "+1",
                    serverTime = 5_000,
                    targetEventId = loserEvent.id,
                    activityAt = 5_000,
                    activitySender = "Peer",
                ),
            )
            val before = db.reactionDao().forRoom(loser.id).single()
            db.bufferDao().update(
                winner.copy(
                    localReadAnchorTime = winnerEvent.serverTime,
                    localReadAnchorEventId = winnerEvent.id,
                ),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(
                    roomId = loser.id,
                    olderMsgid = "old",
                    olderServerTime = 100,
                    newerMsgid = "source-msgid",
                    newerServerTime = loserEvent.serverTime,
                    newerEventId = loserEvent.id,
                    newerTimelineOrder = loserEvent.timelineOrder,
                ),
            )

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(1, db.messageDao().countForBuffer(merged.id))
            assertEquals("source-msgid", db.messageDao().byMsgid(merged.id, "source-msgid")?.msgid)
            val after = db.reactionDao().forRoom(merged.id).single()
            assertEquals(before.id, after.id)
            assertEquals(winnerEvent.id, after.targetEventId)
            assertEquals(before.activityAt, after.activityAt)
            val gap = db.historyGapDao().forRoom(merged.id).single()
            assertEquals(winnerEvent.id, gap.newerEventId)
            assertEquals(winnerEvent.timelineOrder, gap.newerTimelineOrder)
            val row =
                db
                    .bufferDao()
                    .observeChatList()
                    .first()
                    .single { it.bufferId == merged.id }
            assertFalse(row.unreadCountIncomplete)
            assertFalse(row.mentionCountIncomplete)
        }

    @Test
    fun orphanAccountPromotionRequiresTheSameWireAddition() =
        runTest {
            val nickRoom = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val accountRoom = store.getOrCreate(networkId, "reuse", "Reuse", BufferType.QUERY)
            val targetRoom = store.getOrCreate(networkId, "#actual", "#actual", BufferType.CHANNEL)
            val reactions = db.reactionDao()
            val first =
                ReactionEntity(
                    bufferId = nickRoom.id,
                    targetMsgid = "late",
                    actorKey = "nick:peer",
                    sender = "Peer",
                    emoji = "same",
                    serverTime = 2_000,
                    activityAt = 2_000,
                    activitySender = "Peer",
                    activityEventMsgid = "same-wire-id",
                )
            reactions.upsert(first)
            val firstId = reactions.forRoom(nickRoom.id).single().id
            val promoted = first.copy(bufferId = accountRoom.id, actorKey = "account:peer")
            reactions.upsert(promoted)
            reactions.upsert(first.copy(emoji = "different", activityEventMsgid = "id-one"))
            reactions.upsert(promoted.copy(emoji = "different", activityEventMsgid = "id-two"))

            val timeline = CanonicalTimelineStore(db)
            val ingestion =
                timeline.ingest(
                    TimelineObservation(
                        networkId = networkId,
                        event =
                            MessageEntity(
                                bufferId = targetRoom.id,
                                msgid = "late",
                                serverTime = 1_000,
                                sender = "me",
                                kind = MessageKind.PRIVMSG,
                                text = "parent",
                                isSelf = true,
                                dedupKey = "late",
                            ),
                        origin = ObservationOrigin.LIVE,
                        connectionGeneration = 1,
                        batchId = null,
                        timeProvenance = TimeProvenance.SERVER_TAG,
                    ),
                )

            val rows = reactions.forRoom(targetRoom.id)
            val reconciled = rows.single { it.emoji == "same" }
            assertEquals(firstId, reconciled.id)
            assertEquals("account:peer", reconciled.actorKey)
            assertEquals(setOf(ingestion.event.id), rows.map { it.targetEventId }.toSet())
            assertEquals(setOf("nick:peer", "account:peer"), rows.filter { it.emoji == "different" }.map { it.actorKey }.toSet())
            assertTrue(reactions.forRoom(nickRoom.id).isEmpty())
            assertTrue(reactions.forRoom(accountRoom.id).isEmpty())
        }

    @Test
    fun roomMergeKeepsActiveReactionIdsAndDedupesActorEmojiCollisions() =
        runTest {
            val winner = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            val parentId =
                db.canonicalTimelineDao().insertEvent(
                    MessageEntity(
                        bufferId = loser.id,
                        msgid = "parent",
                        serverTime = 50,
                        sender = "me",
                        kind = MessageKind.PRIVMSG,
                        text = "my message",
                        isSelf = true,
                        dedupKey = "parent",
                    ),
                )
            db.reactionDao().upsert(
                ReactionEntity(
                    bufferId = winner.id,
                    targetMsgid = "parent",
                    actorKey = "account:shared",
                    sender = "Winner spelling",
                    emoji = "same",
                    serverTime = 100,
                ),
            )
            db.reactionDao().upsert(
                ReactionEntity(
                    bufferId = loser.id,
                    targetMsgid = "parent",
                    actorKey = "account:shared",
                    sender = "Loser duplicate",
                    emoji = "same",
                    serverTime = 200,
                    targetEventId = parentId,
                    activityAt = 200,
                    activitySender = "Loser duplicate",
                    activityAccount = "shared",
                ),
            )
            db.reactionDao().upsert(
                ReactionEntity(
                    bufferId = loser.id,
                    targetMsgid = "parent",
                    actorKey = "nick:loser-only",
                    sender = "Loser only",
                    emoji = "unique",
                    serverTime = 300,
                    targetEventId = parentId,
                    activityAt = 300,
                    activitySender = "Loser only",
                ),
            )

            val originalIds = db.reactionDao().forRoom(loser.id).associate { it.emoji to it.id }
            val merged = store.mergeRooms(winner.id, loser.id)
            val rows = db.reactionDao().observeForBuffer(merged.id).first()

            assertEquals(2, rows.size)
            assertEquals("Winner spelling", rows.single { it.emoji == "same" }.sender)
            assertEquals("Loser only", rows.single { it.emoji == "unique" }.sender)
            assertEquals(originalIds, rows.associate { it.emoji to it.id })
            assertEquals(setOf(parentId), rows.map { it.targetEventId }.toSet())
            assertEquals(setOf(200L, 300L), rows.map { it.activityAt }.toSet())
            assertEquals("Loser duplicate", rows.single { it.emoji == "same" }.activitySender)
            assertEquals("shared", rows.single { it.emoji == "same" }.activityAccount)
            assertEquals(merged.id, db.messageDao().byId(parentId)?.bufferId)
            assertTrue(
                db
                    .reactionDao()
                    .observeForBuffer(loser.id)
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun nestedRoomMergeRetirementRunsOnlyAfterOuterCommit() =
        runTest {
            val retirements = mutableListOf<Pair<Long, Long>>()
            val settingsMerges = mutableListOf<Pair<Long, Long>>()
            val redactions = mutableListOf<Pair<Long, Long>>()
            val notifyingStore =
                BufferStore(
                    db,
                    object : MessageNotifier {
                        override suspend fun onIncoming(
                            networkId: Long,
                            bufferId: Long,
                            type: BufferType,
                            hasMention: Boolean,
                            message: io.github.trevarj.motd.irc.event.IrcEvent.ChatMessage,
                        ) = Unit

                        override suspend fun onMessageRedacted(
                            bufferId: Long,
                            messageId: Long,
                        ) {
                            assertFalse(db.inTransaction())
                            assertEquals(MessageKind.REDACTED, db.messageDao().byId(messageId)?.kind)
                            redactions += bufferId to messageId
                        }

                        override suspend fun onRoomsMerged(
                            winnerId: Long,
                            loserId: Long,
                        ) {
                            retirements += winnerId to loserId
                        }
                    },
                    notificationRoomMergeListener =
                        object : NotificationRoomMergeListener {
                            override suspend fun onRoomsMerged(
                                winnerId: Long,
                                loserId: Long,
                            ) {
                                assertFalse(db.inTransaction())
                                assertEquals(winnerId, db.bufferDao().canonicalId(loserId))
                                assertTrue(
                                    db.appStateDao().keysLike("$ROOM_MERGE_PRESENTATION_PREFIX%").isNotEmpty(),
                                )
                                settingsMerges += winnerId to loserId
                            }
                        },
                )
            val winner = notifyingStore.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val loser = notifyingStore.getOrCreate(networkId, "bob", "Bob", BufferType.QUERY)
            val winnerMessage =
                MessageEntity(
                    bufferId = winner.id,
                    msgid = "exact-msgid",
                    serverTime = 1_000,
                    sender = "alice",
                    kind = MessageKind.PRIVMSG,
                    text = "secret",
                    ircFormattedText = "\u0002secret",
                    dedupKey = "exact-msgid",
                )
            val (winningEvent, losingEvent) =
                db.messageDao().insertAll(listOf(winnerMessage, winnerMessage.copy(bufferId = loser.id)))
            val saved = SavedMessagesRepository(db, AppClock { 123L })
            saved.setSaved(winningEvent, true)
            db.savedMessagesDao().rememberRedaction(networkId, loser.id, null, losingEvent, "exact-msgid")
            assertEquals(1, db.historyPruneDao().deleteOldest(loser.id, 1_001L, presence = false, chunk = 1))

            val failed =
                runCatching {
                    db.withTransaction {
                        notifyingStore.mergeRooms(winner.id, loser.id)
                        error("abort outer transaction")
                    }
                }

            assertTrue(failed.isFailure)
            assertTrue(retirements.isEmpty())
            assertTrue(settingsMerges.isEmpty())
            assertTrue(redactions.isEmpty())
            assertEquals("secret", db.messageDao().byId(winningEvent)?.text)
            assertEquals(loser.id, db.bufferDao().observeById(loser.id)?.id)
            assertTrue(
                db.appStateDao().keysLike("$ROOM_MERGE_PRESENTATION_PREFIX%").isEmpty(),
            )

            db.withTransaction { notifyingStore.mergeRooms(winner.id, loser.id) }
            assertTrue(retirements.isEmpty())
            assertTrue(settingsMerges.isEmpty())
            assertTrue(redactions.isEmpty())
            val tombstone = checkNotNull(db.messageDao().byId(winningEvent))
            assertEquals(MessageKind.REDACTED, tombstone.kind)
            assertEquals("Message deleted", tombstone.text)
            assertEquals(null, tombstone.ircFormattedText)
            val redactedSnapshot = saved.observe().first().single()
            assertEquals(null, redactedSnapshot.text)
            notifyingStore.drainCommittedRoomMerges()
            notifyingStore.drainCommittedMergeRedactions { _, _ -> false }
            assertTrue(redactions.isEmpty())
            notifyingStore.drainCommittedMergeRedactions()
            assertEquals(listOf(winner.id to loser.id), retirements)
            assertEquals(listOf(winner.id to loser.id), settingsMerges)
            assertEquals(listOf(winner.id to winningEvent), redactions)
            notifyingStore.drainCommittedRoomMerges()
            notifyingStore.drainCommittedMergeRedactions()
            assertEquals(listOf(winner.id to loser.id), settingsMerges)
            assertEquals(listOf(winner.id to winningEvent), redactions)
        }

    @Test
    fun renameMergeAppliesRetiredChannelMarkerToExistingMessage() =
        runTest {
            val winner = store.getOrCreate(networkId, "#new", "#new", BufferType.CHANNEL)
            val retired = store.getOrCreate(networkId, "#old", "#old", BufferType.CHANNEL)
            val message =
                MessageEntity(
                    bufferId = winner.id,
                    msgid = "exact-msgid",
                    serverTime = 1_000,
                    sender = "alice",
                    kind = MessageKind.PRIVMSG,
                    text = "secret",
                    dedupKey = "exact-msgid",
                )
            val (originalId, eventId) = db.messageDao().insertAll(listOf(message.copy(bufferId = retired.id), message))
            db.savedMessagesDao().rememberRedaction(networkId, retired.id, "#old", originalId, "exact-msgid")
            db.bufferDao().deleteBuffer(retired.id)
            store.getOrCreate(networkId, "#old", "#old", BufferType.CHANNEL)

            store.renameChannel(networkId, "#old", "#new", "#new")

            assertEquals(MessageKind.REDACTED, db.messageDao().byId(eventId)?.kind)
            assertEquals("Message deleted", db.messageDao().byId(eventId)?.text)
        }

    @Test
    fun uncertainRoomsDoNotMerge_butNickEvidenceMergesOldestAndLeavesRedirect() =
        runTest {
            val old = store.getOrCreate(networkId, "oldnick", "OldNick", BufferType.QUERY)
            val next = store.getOrCreate(networkId, "newnick", "NewNick", BufferType.QUERY)
            db.bufferDao().update(
                old.copy(
                    pinned = true,
                    historyComplete = true,
                    readMarkerTime = 10,
                    localReadAnchorTime = 100,
                    localReadAnchorEventId = 5,
                ),
            )
            db.bufferDao().update(
                next.copy(
                    muted = true,
                    historyComplete = false,
                    readMarkerTime = 20,
                    localReadAnchorTime = 100,
                    localReadAnchorEventId = 6,
                ),
            )
            db.composerDraftDao().upsert(
                io.github.trevarj.motd.data.db
                    .ComposerDraftEntity(old.id, "older", 40, 1_000),
            )
            db.composerDraftDao().upsert(
                io.github.trevarj.motd.data.db
                    .ComposerDraftEntity(next.id, "newer", 41, 2_000),
            )
            db.historyCursorDao().upsert(
                HistoryCursorEntity(
                    roomId = old.id,
                    newestMsgid = "old-newest",
                    newestServerTime = 200,
                    oldestMsgid = "old-oldest",
                    oldestServerTime = 100,
                    historyComplete = true,
                ),
            )
            db.historyCursorDao().upsert(
                HistoryCursorEntity(
                    roomId = next.id,
                    newestMsgid = "next-newest",
                    newestServerTime = 500,
                    oldestMsgid = "next-oldest",
                    oldestServerTime = 300,
                    historyComplete = false,
                ),
            )

            assertNotEquals(old.id, next.id)
            val merged =
                checkNotNull(
                    store.bindNickChange(networkId, "oldnick", "newnick", "NewNick"),
                )

            assertEquals(minOf(old.id, next.id), merged.id)
            assertEquals("NewNick", merged.displayName)
            assertTrue(merged.pinned)
            assertTrue(merged.muted)
            assertEquals(20L, merged.readMarkerTime)
            assertEquals(100L, merged.localReadAnchorTime)
            assertEquals(5L, merged.localReadAnchorEventId)
            assertEquals("newer", db.composerDraftDao().byRoom(merged.id)?.text)
            assertEquals(41L, db.composerDraftDao().byRoom(merged.id)?.replyToEventId)
            assertFalse(merged.historyComplete)
            assertEquals(merged.id, db.bufferDao().observeById(next.id)?.id)
            assertEquals(
                listOf(merged.id),
                db
                    .bufferDao()
                    .observeChatList()
                    .first()
                    .map { it.bufferId },
            )
            val cursor = db.historyCursorDao().byRoom(merged.id)
            assertEquals("next-newest", cursor?.newestMsgid)
            assertEquals(500L, cursor?.newestServerTime)
            assertEquals("old-oldest", cursor?.oldestMsgid)
            assertEquals(100L, cursor?.oldestServerTime)
            assertFalse(cursor?.historyComplete ?: true)
            assertEquals(null, db.historyCursorDao().byRoom(if (merged.id == old.id) next.id else old.id))
        }

    @Test
    fun losingRoomIdResolvesForMessageRepositoryAndHistoryMediator() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            val eventId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            MessageEntity(
                                bufferId = loser.id,
                                msgid = "redirected-message",
                                serverTime = 1_000,
                                sender = "new",
                                kind = MessageKind.PRIVMSG,
                                text = "still visible",
                                dedupKey = "redirected-message",
                            ),
                        ),
                    ).single()
            val saved = SavedMessagesRepository(db, AppClock { 123L })
            saved.setSaved(eventId, true)
            val snapshot = saved.observe().first().single()
            val merged = store.mergeRooms(winner.id, loser.id)
            assertEquals(SavedMessageSource(merged.id, eventId, "redirected-message", 1_000L), saved.resolveSource(snapshot.id))
            saved.remove(snapshot.id)
            assertFalse(saved.observeSaved(eventId).first())
            var mediatorRoomId: Long? = null
            val repository =
                MessageRepositoryImpl(
                    db.bufferDao(),
                    db.networkIdentityDao(),
                    db,
                    db.reactionDao(),
                    ChatHistoryMediatorFactory { roomId, _, _ ->
                        mediatorRoomId = roomId
                        object : RemoteMediator<Int, MessageEntity>() {
                            override suspend fun load(
                                loadType: LoadType,
                                state: PagingState<Int, MessageEntity>,
                            ) = MediatorResult.Success(endOfPaginationReached = true)
                        }
                    },
                    db.historyGapDao(),
                )

            assertEquals(eventId, repository.byMsgid(loser.id, "redirected-message")?.id)
            // Scroll-driven paging attaches the mediator unconditionally, so the first collection must
            // build it with the canonical winner id (the redirect target), not the losing room id.
            repository
                .messages(
                    loser.id,
                    io.github.trevarj.motd.data.visibility
                        .MessageVisibilitySpec(),
                ).first()
            assertEquals(merged.id, mediatorRoomId)
        }

    @Test
    fun `room merge transfers and coalesces durable history gaps`() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            db.historyGapDao().insert(
                HistoryGapEntity(0, winner.id, "m100", 100, "m500", 500),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(0, loser.id, "m400", 400, "m900", 900),
            )

            val merged = store.mergeRooms(winner.id, loser.id)

            val gap = db.historyGapDao().forRoom(merged.id).single()
            assertEquals("m100", gap.olderMsgid)
            assertEquals(100L, gap.olderServerTime)
            assertEquals("m900", gap.newerMsgid)
            assertEquals(900L, gap.newerServerTime)
            assertTrue(db.historyGapDao().forRoom(loser.id).isEmpty())
        }

    @Test
    fun `room merge preserves opaque same timestamp gaps independently`() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            db.historyGapDao().insert(
                HistoryGapEntity(0, winner.id, "a", 100, "b", 100),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(0, loser.id, "c", 100, "d", 100),
            )

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(
                setOf("a" to "b", "c" to "d"),
                db
                    .historyGapDao()
                    .forRoom(merged.id)
                    .map { it.olderMsgid to it.newerMsgid }
                    .toSet(),
            )
        }

    @Test
    fun `room merge preserves distinct opaque older boundaries at the same timestamp`() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            db.historyGapDao().insert(
                HistoryGapEntity(0, winner.id, "a", 100, "b", 500),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(0, loser.id, "c", 100, "d", 900),
            )

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(
                setOf("a" to "b", "c" to "d"),
                db
                    .historyGapDao()
                    .forRoom(merged.id)
                    .map { it.olderMsgid to it.newerMsgid }
                    .toSet(),
            )
        }

    @Test
    fun `room merge preserves overlapping gaps with distinct equal-time newer boundaries`() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            db.historyGapDao().insert(
                HistoryGapEntity(0, winner.id, "a", 100, "b", 500),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(0, loser.id, "c", 400, "d", 500),
            )

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(
                setOf("a" to "b", "c" to "d"),
                db
                    .historyGapDao()
                    .forRoom(merged.id)
                    .map { it.olderMsgid to it.newerMsgid }
                    .toSet(),
            )
        }

    @Test
    fun `room merge preserves recoverable and exhausted overlapping gaps independently`() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            db.historyGapDao().insert(
                HistoryGapEntity(0, winner.id, "m100", 100, "m500", 500, recoverable = false),
            )
            db.historyGapDao().insert(
                HistoryGapEntity(0, loser.id, "m400", 400, "m900", 900, recoverable = true),
            )

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(
                setOf((100L to 500L) to false, (400L to 900L) to true),
                db
                    .historyGapDao()
                    .forRoom(merged.id)
                    .map { (it.olderServerTime to it.newerServerTime) to it.recoverable }
                    .toSet(),
            )
        }

    @Test
    fun `room merge splits an exhausted gap around history supplied by the other room`() =
        runTest {
            val winner = store.getOrCreate(networkId, "old", "Old", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "new", "New", BufferType.QUERY)
            val olderId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            MessageEntity(
                                bufferId = winner.id,
                                msgid = "older",
                                serverTime = 100,
                                sender = "alice",
                                kind = MessageKind.PRIVMSG,
                                text = "older",
                                dedupKey = "older",
                            ),
                        ),
                    ).single()
            val newerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(
                            MessageEntity(
                                bufferId = winner.id,
                                msgid = "newer",
                                serverTime = 900,
                                sender = "alice",
                                kind = MessageKind.PRIVMSG,
                                text = "newer",
                                dedupKey = "newer",
                            ),
                        ),
                    ).single()
            val islandIds =
                db.messageDao().insertAll(
                    listOf(
                        MessageEntity(
                            bufferId = loser.id,
                            msgid = "island-1",
                            serverTime = 400,
                            sender = "bob",
                            kind = MessageKind.PRIVMSG,
                            text = "visible island 1",
                            dedupKey = "island-1",
                        ),
                        MessageEntity(
                            bufferId = loser.id,
                            msgid = "island-2",
                            serverTime = 500,
                            sender = "bob",
                            kind = MessageKind.PRIVMSG,
                            text = "visible island 2",
                            dedupKey = "island-2",
                        ),
                    ),
                )
            db.historyGapDao().insert(
                HistoryGapEntity(
                    roomId = winner.id,
                    olderMsgid = "older",
                    olderServerTime = 100,
                    newerMsgid = "newer",
                    newerServerTime = 900,
                    recoverable = false,
                    olderEventId = olderId,
                    olderTimelineOrder = olderId,
                    newerEventId = newerId,
                    newerTimelineOrder = newerId,
                ),
            )

            val merged = store.mergeRooms(winner.id, loser.id)
            val gaps = db.historyGapDao().forRoom(merged.id)

            assertEquals(2, gaps.size)
            assertEquals(
                setOf("older" to "island-1", "island-2" to "newer"),
                gaps.map { it.olderMsgid to it.newerMsgid }.toSet(),
            )
            islandIds.forEach { islandId ->
                assertEquals(merged.id, db.messageDao().byCanonicalId(islandId)?.bufferId)
            }
            assertTrue(gaps.none { it.olderServerTime < 400 && it.newerServerTime > 500 })
            assertTrue(gaps.none { it.olderMsgid == "island-1" && it.newerMsgid == "island-2" })
        }

    @Test
    fun mergeTransfersAvatarOnlyWhenCanonicalWinnerHasNone() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            db.bufferDao().setAvatarOverride(loser.id, "https://example.com/loser.png")

            val transferred = store.mergeRooms(winner.id, loser.id)
            assertEquals("https://example.com/loser.png", transferred.avatarOverrideModel)

            val third = store.getOrCreate(networkId, "third", "Third", BufferType.QUERY)
            db.bufferDao().setAvatarOverride(third.id, "https://example.com/third.png")
            val conflicted = store.mergeRooms(transferred.id, third.id)
            assertEquals("https://example.com/loser.png", conflicted.avatarOverrideModel)
        }

    @Test
    fun avatarWriteThroughRedirectAndDismissedQueryRetention() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            store.mergeRooms(winner.id, loser.id)

            assertEquals(1, db.bufferDao().setAvatarOverride(loser.id, "file:///owned/avatar.image"))
            assertEquals("file:///owned/avatar.image", db.bufferDao().rawById(winner.id)?.avatarOverrideModel)
            assertEquals(null, db.bufferDao().rawById(loser.id)?.avatarOverrideModel)

            db.bufferDao().deleteBuffer(winner.id)
            assertTrue(db.bufferDao().rawById(winner.id)!!.dismissed)
            assertEquals("file:///owned/avatar.image", db.bufferDao().rawById(winner.id)?.avatarOverrideModel)
        }

    @Test
    fun serverRoomsRejectAvatarOverridesAndDeletedChannelsDropTheirReference() =
        runTest {
            val server = store.getOrCreate(networkId, "server", "server", BufferType.SERVER)
            assertEquals(0, db.bufferDao().setAvatarOverride(server.id, "https://example.com/no.png"))

            val channel = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)
            db.bufferDao().setAvatarOverride(channel.id, "file:///owned/channel.image")
            db.bufferDao().deleteBuffer(channel.id)
            assertEquals(null, db.bufferDao().rawById(channel.id))
        }

    @Test
    fun mergeTransfersLoserLayoutOverrideOnlyWhenWinnerInherits() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            db.bufferDao().update(loser.copy(layoutDensityOverride = LayoutDensity.COMPACT))

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(LayoutDensity.COMPACT, merged.layoutDensityOverride)
            assertEquals(LayoutDensity.COMPACT, db.bufferDao().observeById(winner.id)?.layoutDensityOverride)
        }

    @Test
    fun mergeRetainsCanonicalWinnersConflictingLayoutOverride() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            db.bufferDao().update(winner.copy(layoutDensityOverride = LayoutDensity.TWO_LINE))
            db.bufferDao().update(loser.copy(layoutDensityOverride = LayoutDensity.COMPACT))

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(LayoutDensity.TWO_LINE, merged.layoutDensityOverride)
        }

    @Test
    fun layoutOverrideWriteThroughRedirectUpdatesOnlyCanonicalRoom() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            store.mergeRooms(winner.id, loser.id)

            assertEquals(1, db.bufferDao().setLayoutDensityOverride(loser.id, LayoutDensity.COMPACT))
            assertEquals(LayoutDensity.COMPACT, db.bufferDao().rawById(winner.id)?.layoutDensityOverride)
            assertEquals(null, db.bufferDao().rawById(loser.id)?.layoutDensityOverride)
            assertEquals(1, db.bufferDao().setLayoutDensityOverride(winner.id, null))
            assertEquals(null, db.bufferDao().rawById(winner.id)?.layoutDensityOverride)
        }

    @Test
    fun layoutOverridesAreIsolatedAcrossBufferKindsAndCanBeReset() =
        runTest {
            val channel = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)
            val query = store.getOrCreate(networkId, "alice", "Alice", BufferType.QUERY)
            val server = store.getOrCreate(networkId, "server", "server", BufferType.SERVER)

            assertEquals(1, db.bufferDao().setLayoutDensityOverride(channel.id, LayoutDensity.COMPACT))
            assertEquals(1, db.bufferDao().setLayoutDensityOverride(query.id, LayoutDensity.TWO_LINE))

            assertEquals(LayoutDensity.COMPACT, db.bufferDao().rawById(channel.id)?.layoutDensityOverride)
            assertEquals(LayoutDensity.TWO_LINE, db.bufferDao().rawById(query.id)?.layoutDensityOverride)
            assertEquals(null, db.bufferDao().rawById(server.id)?.layoutDensityOverride)

            assertEquals(1, db.bufferDao().setLayoutDensityOverride(server.id, LayoutDensity.COMFORTABLE))
            assertEquals(LayoutDensity.COMFORTABLE, db.bufferDao().rawById(server.id)?.layoutDensityOverride)

            assertEquals(1, db.bufferDao().setLayoutDensityOverride(channel.id, null))
            assertEquals(null, db.bufferDao().rawById(channel.id)?.layoutDensityOverride)
            assertEquals(LayoutDensity.TWO_LINE, db.bufferDao().rawById(query.id)?.layoutDensityOverride)
            assertEquals(1, db.bufferDao().setLayoutDensityOverride(server.id, null))
            assertEquals(null, db.bufferDao().rawById(server.id)?.layoutDensityOverride)
        }

    @Test
    fun deletedChannelDoesNotGiveItsLayoutOverrideToARecreatedChannel() =
        runTest {
            val original = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)
            db.bufferDao().setLayoutDensityOverride(original.id, LayoutDensity.COMPACT)

            db.bufferDao().deleteBuffer(original.id)
            val recreated = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)

            assertEquals(null, recreated.layoutDensityOverride)
        }

    @Test
    fun opacityMergePreservesExplicitZeroAndTransfersOnlyIntoInheritance() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            db.bufferDao().setMessageBackgroundOpacityOverride(winner.id, 0)
            db.bufferDao().setMessageBackgroundOpacityOverride(loser.id, 37)
            assertEquals(0, store.mergeRooms(winner.id, loser.id).messageBackgroundOpacityOverride)
            val inherited = store.getOrCreate(networkId, "third", "Third", BufferType.QUERY)
            val configured = store.getOrCreate(networkId, "fourth", "Fourth", BufferType.QUERY)
            db.bufferDao().setMessageBackgroundOpacityOverride(configured.id, 37)
            assertEquals(37, store.mergeRooms(inherited.id, configured.id).messageBackgroundOpacityOverride)
        }

    @Test
    fun opacityWritesFollowRedirectsRemainIsolatedAndClearIndependently() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            val channel = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)
            store.mergeRooms(winner.id, loser.id)
            db.bufferDao().setLayoutDensityOverride(winner.id, LayoutDensity.COMPACT)
            assertEquals(1, db.bufferDao().setMessageBackgroundOpacityOverride(loser.id, 37))
            assertEquals(37, db.bufferDao().rawById(winner.id)?.messageBackgroundOpacityOverride)
            assertEquals(null, db.bufferDao().rawById(loser.id)?.messageBackgroundOpacityOverride)
            assertEquals(null, db.bufferDao().rawById(channel.id)?.messageBackgroundOpacityOverride)
            db.bufferDao().setLayoutDensityOverride(winner.id, null)
            assertEquals(37, db.bufferDao().rawById(winner.id)?.messageBackgroundOpacityOverride)
            db.bufferDao().setLayoutDensityOverride(winner.id, LayoutDensity.COMPACT)
            assertEquals(1, db.bufferDao().setMessageBackgroundOpacityOverride(loser.id, null))
            assertEquals(null, db.bufferDao().rawById(winner.id)?.messageBackgroundOpacityOverride)
            assertEquals(LayoutDensity.COMPACT, db.bufferDao().rawById(winner.id)?.layoutDensityOverride)
            db.bufferDao().setMessageBackgroundOpacityOverride(channel.id, 0)
            db.bufferDao().deleteBuffer(channel.id)
            assertEquals(null, store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL).messageBackgroundOpacityOverride)
            assertEquals(0, db.bufferDao().setMessageBackgroundOpacityOverride(-1, 37))
        }

    @Test
    fun blurMergePreservesZeroAndCanonicalWritesResetOnlyBlur() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            val unrelated = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)
            db.bufferDao().setMessageBackgroundBlurOverride(winner.id, 0)
            db.bufferDao().setMessageBackgroundBlurOverride(loser.id, 63)
            db.bufferDao().setMessageBackgroundOpacityOverride(winner.id, 37)
            db.bufferDao().setLayoutDensityOverride(winner.id, LayoutDensity.COMPACT)
            assertEquals(0, store.mergeRooms(winner.id, loser.id).messageBackgroundBlurOverride)
            assertEquals(1, db.bufferDao().setMessageBackgroundBlurOverride(loser.id, 41))
            assertEquals(41, db.bufferDao().rawById(winner.id)?.messageBackgroundBlurOverride)
            assertEquals(63, db.bufferDao().rawById(loser.id)?.messageBackgroundBlurOverride)
            assertEquals(null, db.bufferDao().rawById(unrelated.id)?.messageBackgroundBlurOverride)
            assertEquals(1, db.bufferDao().setMessageBackgroundBlurOverride(loser.id, null))
            val reset = requireNotNull(db.bufferDao().rawById(winner.id))
            assertEquals(null, reset.messageBackgroundBlurOverride)
            assertEquals(37, reset.messageBackgroundOpacityOverride)
            assertEquals(LayoutDensity.COMPACT, reset.layoutDensityOverride)
            val inherited = store.getOrCreate(networkId, "third", "Third", BufferType.QUERY)
            val configured = store.getOrCreate(networkId, "fourth", "Fourth", BufferType.QUERY)
            db.bufferDao().setMessageBackgroundBlurOverride(configured.id, 41)
            assertEquals(41, store.mergeRooms(inherited.id, configured.id).messageBackgroundBlurOverride)
            val inheritedOff = store.getOrCreate(networkId, "fifth", "Fifth", BufferType.QUERY)
            val explicitOff = store.getOrCreate(networkId, "sixth", "Sixth", BufferType.QUERY)
            db.bufferDao().setMessageBackgroundBlurOverride(explicitOff.id, 0)
            assertEquals(0, store.mergeRooms(inheritedOff.id, explicitOff.id).messageBackgroundBlurOverride)
            db.bufferDao().setMessageBackgroundBlurOverride(unrelated.id, 0)
            db.bufferDao().deleteBuffer(unrelated.id)
            assertEquals(null, store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL).messageBackgroundBlurOverride)
            assertEquals(0, db.bufferDao().setMessageBackgroundBlurOverride(-1, 63))
        }

    @Test
    fun twoLineBorderMergePreservesExplicitOffAndRedirectWritesReachOnlyTheWinner() =
        runTest {
            val dao = db.bufferDao()
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            dao.setTwoLineMessageBordersOverride(winner.id, false)
            dao.setTwoLineMessageBordersOverride(loser.id, true)
            assertEquals(false, store.mergeRooms(winner.id, loser.id).twoLineMessageBordersOverride)
            assertEquals(false, dao.observeById(loser.id)?.twoLineMessageBordersOverride)

            assertEquals(1, dao.setTwoLineMessageBordersOverride(loser.id, null))
            assertEquals(null, requireNotNull(dao.rawById(winner.id)).twoLineMessageBordersOverride)
            assertEquals(true, dao.rawById(loser.id)?.twoLineMessageBordersOverride)

            val explicitOff = store.getOrCreate(networkId, "explicit", "Explicit", BufferType.QUERY)
            dao.setTwoLineMessageBordersOverride(explicitOff.id, false)
            assertEquals(false, store.mergeRooms(winner.id, explicitOff.id).twoLineMessageBordersOverride)
        }

    @Test
    fun bracketMergePreservesWinnerChoiceAndFallsBackToLoserOnlyForInheritance() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            db.bufferDao().setCompactNickBracketsOverride(winner.id, CompactNickBrackets.NONE)
            db.bufferDao().setCompactNickBracketsOverride(loser.id, CompactNickBrackets.ROUND)

            val merged = store.mergeRooms(winner.id, loser.id)

            assertEquals(CompactNickBrackets.NONE, merged.compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.NONE, db.bufferDao().rawById(winner.id)?.compactNickBracketsOverride)
            val inherited = store.getOrCreate(networkId, "third", "Third", BufferType.QUERY)
            val configured = store.getOrCreate(networkId, "fourth", "Fourth", BufferType.QUERY)
            db.bufferDao().setCompactNickBracketsOverride(configured.id, CompactNickBrackets.SQUARE)
            assertEquals(CompactNickBrackets.SQUARE, store.mergeRooms(inherited.id, configured.id).compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.SQUARE, db.bufferDao().rawById(inherited.id)?.compactNickBracketsOverride)
        }

    @Test
    fun bracketWritesFollowStaleAliasesRemainIsolatedAndResetOnlyBrackets() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            val channel = store.getOrCreate(networkId, "#room", "#room", BufferType.CHANNEL)
            val server = store.getOrCreate(networkId, "*", "Server", BufferType.SERVER)
            db.bufferDao().setCompactNickBracketsOverride(loser.id, CompactNickBrackets.ROUND)
            db.bufferDao().setCompactNickBracketsOverride(channel.id, CompactNickBrackets.ANGLE)
            db.bufferDao().setCompactNickBracketsOverride(server.id, CompactNickBrackets.ROUND)
            db.bufferDao().setLayoutDensityOverride(winner.id, LayoutDensity.COMPACT)
            db.bufferDao().setMessageBackgroundOpacityOverride(winner.id, 37)
            db.bufferDao().setMessageBackgroundBlurOverride(winner.id, 63)
            store.mergeRooms(winner.id, loser.id)

            assertEquals(1, db.bufferDao().setCompactNickBracketsOverride(loser.id, CompactNickBrackets.NONE))
            assertEquals(CompactNickBrackets.NONE, db.bufferDao().rawById(winner.id)?.compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.ROUND, db.bufferDao().rawById(loser.id)?.compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.ANGLE, db.bufferDao().rawById(channel.id)?.compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.ROUND, db.bufferDao().rawById(server.id)?.compactNickBracketsOverride)
            assertEquals(1, db.bufferDao().setCompactNickBracketsOverride(loser.id, null))
            val reset = requireNotNull(db.bufferDao().rawById(winner.id))
            assertEquals(null, reset.compactNickBracketsOverride)
            assertEquals(LayoutDensity.COMPACT, reset.layoutDensityOverride)
            assertEquals(37, reset.messageBackgroundOpacityOverride)
            assertEquals(63, reset.messageBackgroundBlurOverride)
            assertEquals(CompactNickBrackets.ROUND, db.bufferDao().rawById(loser.id)?.compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.ANGLE, db.bufferDao().rawById(channel.id)?.compactNickBracketsOverride)
            assertEquals(CompactNickBrackets.ROUND, db.bufferDao().rawById(server.id)?.compactNickBracketsOverride)
            assertEquals(0, db.bufferDao().setCompactNickBracketsOverride(-1, CompactNickBrackets.SQUARE))
        }

    @Test
    fun dismissingCanonicalQueryPreservesRedirectsAndNickIdentity() =
        runTest {
            val old = store.getOrCreate(networkId, "oldnick", "OldNick", BufferType.QUERY)
            val next = store.getOrCreate(networkId, "newnick", "NewNick", BufferType.QUERY)
            db.bufferDao().setLayoutDensityOverride(old.id, LayoutDensity.COMPACT)
            val merged =
                checkNotNull(
                    store.bindNickChange(networkId, "oldnick", "newnick", "NewNick"),
                )
            val losingId = if (merged.id == old.id) next.id else old.id

            db.bufferDao().deleteBuffer(merged.id)

            assertEquals(merged.id, db.bufferDao().canonicalId(losingId))
            assertTrue(db.bufferDao().rawById(merged.id)!!.dismissed)
            val resolved = store.getOrCreate(networkId, "newnick", "NewNick", BufferType.QUERY)
            assertEquals(merged.id, resolved.id)
            assertEquals(LayoutDensity.COMPACT, resolved.layoutDensityOverride)
        }

    @Test
    fun historySyncMergeKeepsExplicitBalancedAndTransfersOnlyIntoInheritance() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            db.bufferDao().update(winner.copy(historySyncModeOverride = HistorySyncMode.BALANCED))
            db.bufferDao().update(loser.copy(historySyncModeOverride = HistorySyncMode.AGGRESSIVE))

            val explicitWinner = store.mergeRooms(winner.id, loser.id)
            assertEquals(HistorySyncMode.BALANCED, explicitWinner.historySyncModeOverride)

            val inheriting = store.getOrCreate(networkId, "third", "Third", BufferType.QUERY)
            val configured = store.getOrCreate(networkId, "fourth", "Fourth", BufferType.QUERY)
            db.bufferDao().update(configured.copy(historySyncModeOverride = HistorySyncMode.LAZY))
            assertEquals(HistorySyncMode.LAZY, store.mergeRooms(inheriting.id, configured.id).historySyncModeOverride)
        }

    @Test
    fun historySyncOverrideWritesThroughRedirectAndRejectsServerRooms() =
        runTest {
            val winner = store.getOrCreate(networkId, "older", "Older", BufferType.QUERY)
            val loser = store.getOrCreate(networkId, "newer", "Newer", BufferType.QUERY)
            store.mergeRooms(winner.id, loser.id)

            assertEquals(1, db.bufferDao().setHistorySyncModeOverride(loser.id, HistorySyncMode.AGGRESSIVE))
            assertEquals(HistorySyncMode.AGGRESSIVE, db.bufferDao().rawById(winner.id)?.historySyncModeOverride)
            assertEquals(null, db.bufferDao().rawById(loser.id)?.historySyncModeOverride)
            assertEquals(1, db.bufferDao().setHistorySyncModeOverride(loser.id, null))
            assertEquals(null, db.bufferDao().rawById(winner.id)?.historySyncModeOverride)

            val server = store.getOrCreate(networkId, "server", "server", BufferType.SERVER)
            assertEquals(0, db.bufferDao().setHistorySyncModeOverride(server.id, HistorySyncMode.LAZY))
            assertEquals(null, db.bufferDao().rawById(server.id)?.historySyncModeOverride)
        }
}
