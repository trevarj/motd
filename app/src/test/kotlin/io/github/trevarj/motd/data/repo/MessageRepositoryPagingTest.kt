package io.github.trevarj.motd.data.repo

import android.content.Context
import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.db.EventRedirectEntity
import io.github.trevarj.motd.data.db.HistoryGapEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.buffer
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.db.message
import io.github.trevarj.motd.data.db.network
import io.github.trevarj.motd.data.history.seamAbove
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.SMART_PRESENCE_WINDOW_MS
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilityReader
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.data.visibility.MessageVisibilitySql
import io.github.trevarj.motd.data.visibility.messagePagingQuery
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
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
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
class MessageRepositoryPagingTest {
    private lateinit var db: MotdDatabase
    private lateinit var reader: MessageVisibilityReader
    private var bufferId = 0L

    @Before
    fun setUp() =
        runTest {
            db = inMemoryDb(directCommit = true)
            reader = MessageVisibilityReader(db)
            val networkId = db.networkDao().insert(network())
            bufferId = db.bufferDao().insert(buffer(networkId, "#paging"))
        }

    @After
    fun tearDown() = db.close()

    @OptIn(ExperimentalPagingApi::class)
    private fun repository() =
        MessageRepositoryImpl(
            db.bufferDao(),
            db.networkIdentityDao(),
            db,
            db.reactionDao(),
            ChatHistoryMediatorFactory { _, _, _ -> error("paging is driven by the source directly here") },
            db.historyGapDao(),
        )

    @Test
    fun mixedFoolSqlMatchesKotlinForEveryPredicateCasemapAndCollisionOrderPastBindLimit() =
        runTest {
            for (mapping in listOf(IrcCaseMapping.Rfc1459, IrcCaseMapping.Rfc1459Strict, IrcCaseMapping.Ascii)) {
                val rules = IrcIdentityRules(mapping)
                val networkId = db.networkDao().insert(network(mapping.rawName))
                val room = db.bufferDao().insert(buffer(networkId, "#mixed"))
                val quoted = "quoted-' OR 1=1 -- λ"
                val rows =
                    listOf(
                        message(room, "a", "a", 100, "a", hasMention = true),
                        message(room, "b", "b", 200, "b", hasMention = true),
                        message(room, "c", "c", 300, "c", hasMention = true),
                        message(room, "collision", "actor", 400, "collision", hasMention = true).copy(senderAccount = "account"),
                        message(room, "scoped collision", "actor", 410, "scoped collision", hasMention = true).copy(senderAccount = "Scoped"),
                        message(room, "scoped only", "renamed", 420, "scoped only", hasMention = true).copy(senderAccount = "Scoped"),
                        message(room, "equivalent", "nick[", 500, "equivalent", hasMention = true),
                        message(room, "tilde", "nick^", 600, "tilde", hasMention = true),
                        message(room, "quoted", quoted, 700, "quoted", hasMention = true),
                        message(room, "self", "c", 800, "self", isSelf = true, hasMention = true),
                        message(room, "system", "c", 900, "system", kind = MessageKind.TOPIC, hasMention = true),
                        message(room, "ordinary", "person", 1_000, "ordinary", hasMention = true),
                        message(room, "offer", "c", 1_100, "offer", kind = MessageKind.DCC_TRANSFER).copy(eventPayload = "offer"),
                    ).map { it.copy(normalizedActor = rules.normalize(it.sender)) }
                db.messageDao().insertAll(rows)
                val configured =
                    buildList {
                        repeat(1_501) { add("filler-$it") }
                        addAll(listOf("a", "b", "c", "actor", "account", "nick[", "nick{", "nick~", quoted))
                    }
                val preferences =
                    mapOf(
                        "b" to FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true),
                        "c" to FoolPreferences(FoolsMode.HIDE, notifyMentions = true, notifyDirectMessages = true),
                        "actor" to FoolPreferences(FoolsMode.DIMMED, notifyMentions = true, notifyDirectMessages = true),
                        "account" to FoolPreferences(FoolsMode.HIDE),
                        "nick[" to FoolPreferences(FoolsMode.DIMMED, notifyMentions = true, notifyDirectMessages = true),
                        "nick{" to FoolPreferences(FoolsMode.COLLAPSE),
                        "nick~" to FoolPreferences(FoolsMode.HIDE),
                        quoted to FoolPreferences(FoolsMode.HIDE, notifyMentions = true),
                    )
                for (reverse in listOf(false, true)) {
                    for (reveal in listOf(false, true)) {
                        val spec =
                            MessageVisibilitySpec(
                                fools = (if (reverse) configured.reversed() else configured).toSet(),
                                foolPreferences = preferences,
                                revealHiddenFools = reveal,
                                foolAccounts = mapOf(networkId to mapOf("Scoped" to FoolPreferences(FoolsMode.COLLAPSE, notifyDirectMessages = true))),
                            )
                        val policy = MessageVisibilityPolicy(spec, rules, networkId)
                        val sql = MessageVisibilitySql(spec, rules)

                        suspend fun assertParity(
                            predicate: String,
                            keep: (MessageEntity) -> Boolean,
                        ) {
                            val actual =
                                db.messageDao().rawMessages(
                                    androidx.sqlite.db.SimpleSQLiteQuery(
                                        "SELECT m.* FROM messages m WHERE m.bufferId = ? AND $predicate ORDER BY m.serverTime",
                                        arrayOf(room),
                                    ),
                                )
                            assertEquals("$mapping/$reverse/$reveal: $predicate", rows.filter(keep).map { it.text }, actual.map { it.text })
                        }
                        assertParity(sql.timeline(), policy::timeline)
                        assertParity(sql.visibleUnread(), policy::visibleUnread)
                        assertParity(sql.anchor(), policy::anchor)
                        assertParity(sql.preview(), policy::preview)
                        for (direct in listOf(false, true)) {
                            assertParity(sql.mentionAttention(if (direct) "'QUERY'" else "'CHANNEL'")) { policy.mentionAttention(it, direct) }
                        }
                        assertEquals(FoolPreferences(FoolsMode.HIDE), policy.foolPreferences("account", "actor"))
                        val expected = rows.filter(policy::timeline).map { it.text }.reversed()
                        val page =
                            db
                                .messageDao()
                                .pagingSource(messagePagingQuery(room, spec, rules))
                                .load(PagingSource.LoadParams.Refresh(null, 50, true))
                                .requirePage()
                        assertEquals(expected, page.data.map { it.text })
                    }
                }
            }
        }

    @Test
    fun observeReplyTarget_keepsLocalParentThroughPromotionAndRedaction() =
        runTest {
            val dao = db.messageDao()
            val parentId =
                dao
                    .insertAll(
                        listOf(message(bufferId, "local parent", serverTime = 100, dedupKey = "pending", isSelf = true)),
                    ).single()
            val updates = Channel<MessageEntity?>(Channel.UNLIMITED)
            backgroundScope.launch {
                repository().observeReplyTarget(bufferId, parentId, null).collect { updates.send(it) }
            }
            val parent = checkNotNull(updates.receive())
            assertEquals(parentId, parent.id)
            assertEquals("local parent", parent.text)
            assertNull(parent.msgid)

            dao.update(parent.copy(msgid = "echo-id"))
            val promoted = checkNotNull(updates.receive())
            assertEquals(parentId, promoted.id)
            assertEquals("echo-id", promoted.msgid)

            dao.update(promoted.copy(kind = MessageKind.REDACTED, text = ""))
            val redacted = checkNotNull(updates.receive())
            assertEquals(parentId, redacted.id)
            assertEquals(MessageKind.REDACTED, redacted.kind)
            assertEquals("", redacted.text)

            dao.deleteById(parentId)
            assertNull(updates.receive())
        }

    @Test
    fun observeReplyTarget_prefersLocalParentAndScopesMissingReferenceFallback() =
        runTest {
            val dao = db.messageDao()
            val repository = repository()
            val missingId = 100L
            val updates = Channel<MessageEntity?>(Channel.UNLIMITED)
            backgroundScope.launch {
                repository.observeReplyTarget(bufferId, missingId, "late-parent").collect { updates.send(it) }
            }
            assertNull(updates.receive())
            val fallbackId =
                dao
                    .insertAll(
                        listOf(message(bufferId, "history parent", serverTime = 100, dedupKey = "late", msgid = "late-parent")),
                    ).single()
            assertEquals(fallbackId, updates.receive()?.id)
            assertEquals(fallbackId, repository.observeReplyTarget(bufferId, null, "late-parent").first()?.id)

            dao.insertAll(
                listOf(message(bufferId, "local parent", serverTime = 200, dedupKey = "local").copy(id = missingId)),
            )
            assertEquals(missingId, updates.receive()?.id)

            val otherRoom = db.bufferDao().insert(buffer(db.bufferDao().observeById(bufferId)!!.networkId, "#other"))
            val foreignId =
                dao
                    .insertAll(
                        listOf(message(otherRoom, "foreign parent", serverTime = 300, dedupKey = "foreign", msgid = "foreign-id")),
                    ).single()
            assertEquals(fallbackId, repository.observeReplyTarget(bufferId, foreignId, "late-parent").first()?.id)
            assertNull(repository.observeReplyTarget(bufferId, foreignId, "foreign-id").first())
            assertNull(repository.observeReplyTarget(bufferId, foreignId, null).first())
            assertNull(repository.observeReplyTarget(bufferId, null, null).first())
        }

    @Test
    fun observeReplyTarget_followsEventAndRoomRedirects() =
        runTest {
            val dao = db.messageDao()
            val repository = repository()
            val ids =
                dao.insertAll(
                    listOf(
                        message(bufferId, "optimistic parent", serverTime = 100, dedupKey = "pending"),
                        message(bufferId, "canonical parent", serverTime = 200, dedupKey = "canonical", msgid = "parent-id"),
                    ),
                )
            val winnerRoom = db.bufferDao().insert(buffer(db.bufferDao().observeById(bufferId)!!.networkId, "#winner"))
            val winnerId =
                dao
                    .insertAll(
                        listOf(message(winnerRoom, "merged parent", serverTime = 300, dedupKey = "merged", msgid = "parent-id")),
                    ).single()
            val updates = Channel<MessageEntity?>(Channel.UNLIMITED)
            backgroundScope.launch {
                repository.observeReplyTarget(bufferId, ids[0], "parent-id").collect { updates.send(it) }
            }
            assertEquals(ids[0], updates.receive()?.id)

            // Only the redirects table changes: the old row must not mask its canonical parent.
            db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(ids[0], ids[1]))
            assertEquals(ids[1], updates.receive()?.id)
            assertEquals(ids[1], repository.observeReplyTarget(bufferId, ids[0], null).first()?.id)

            // Only the room changes: the old canonical event is now outside the requested room.
            db.roomAliasDao().markRedirect(bufferId, winnerRoom)
            assertEquals(winnerId, updates.receive()?.id)
            assertNull(repository.observeReplyTarget(bufferId, ids[0], null).first())

            db.canonicalTimelineDao().upsertEventRedirect(EventRedirectEntity(ids[0], winnerId))
            assertEquals(winnerId, repository.observeReplyTarget(bufferId, ids[0], null).first()?.id)
        }

    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun pagingAttachesMediatorWithCanonicalRoomAndVisibilityContext() =
        runTest {
            // Mediator and PagingSource must use one coordinate space or hidden raw pages can be
            // mistaken for visible paging progress.
            var mediatorRoomId: Long? = null
            var mediatorVisibility: MessageVisibilitySpec? = null
            var mediatorIdentityRules: IrcIdentityRules? = null
            val repository =
                MessageRepositoryImpl(
                    db.bufferDao(),
                    db.networkIdentityDao(),
                    db,
                    db.reactionDao(),
                    ChatHistoryMediatorFactory { roomId, visibility, identityRules ->
                        mediatorRoomId = roomId
                        mediatorVisibility = visibility
                        mediatorIdentityRules = identityRules
                        object : RemoteMediator<Int, MessageEntity>() {
                            override suspend fun load(
                                loadType: LoadType,
                                state: PagingState<Int, MessageEntity>,
                            ) = MediatorResult.Success(endOfPaginationReached = true)
                        }
                    },
                    db.historyGapDao(),
                )

            val visibility = MessageVisibilitySpec(presenceMode = PresenceMode.HIDDEN)
            repository.messages(bufferId, visibility).first()

            assertEquals(bufferId, mediatorRoomId)
            assertEquals(visibility, mediatorVisibility)
            assertEquals(IrcIdentityRules(), mediatorIdentityRules)
        }

    @Test
    fun sameTimestampGapPresentsBothIslandsWithASeamBetweenThem() =
        runTest {
            // The sharpest shape of the retired clamp. Two rows share serverTime 100 and are told apart
            // only by their exact `(timelineOrder, id)` tuples, and a gap sits between them. The lower
            // boundary this used to derive was inclusive at the newer row, so the older row — durable,
            // intact, and the user's own history — was excluded from the presented window with nothing
            // on screen to say so.
            //
            // Nothing derives a boundary from a gap now, so BOTH rows are presented and the break between
            // them is rendered instead of applied: exactly one seam, in the newer row's slot.
            val olderId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(bufferId, "older", "alice", 100, "older", msgid = "older")),
                    ).single()
            val newerId =
                db
                    .messageDao()
                    .insertAll(
                        listOf(message(bufferId, "newer", "alice", 100, "newer", msgid = "newer")),
                    ).single()
            val older = checkNotNull(db.messageDao().byCanonicalId(olderId))
            val newer = checkNotNull(db.messageDao().byCanonicalId(newerId))
            db.historyGapDao().insert(
                HistoryGapEntity(
                    roomId = bufferId,
                    olderMsgid = "older",
                    olderServerTime = 100,
                    olderEventId = olderId,
                    olderTimelineOrder = older.timelineOrder,
                    newerMsgid = "newer",
                    newerServerTime = 100,
                    newerEventId = newerId,
                    newerTimelineOrder = newer.timelineOrder,
                ),
            )
            val repository = repository()
            // Exactly the query the shipped Pager builds: no boundary is derived from the gap at all,
            // which is what keeps the older equal-timestamp row on screen.
            val page =
                db
                    .messageDao()
                    .pagingSource(
                        messagePagingQuery(bufferId, MessageVisibilitySpec()),
                    ).load(
                        PagingSource.LoadParams.Refresh(null, 50, false),
                    ).requirePage()

            assertEquals(listOf(newerId, olderId), page.data.map { it.id })

            // The seam lands where the clamp used to cut, and only there: it takes the same projection
            // the old lower boundary took, so the cut is drawn in the position it was previously applied.
            val seams = repository.observeTimelineSeams(bufferId, MessageVisibilitySpec()).first()
            assertEquals(TimelineAnchor(100, newer.id, newer.timelineOrder), seams.single().position)
            val placements =
                page.data.mapIndexedNotNull { index, row ->
                    seamAbove(row, page.data.getOrNull(index + 1), seams)?.let { row.text to it.gapId }
                }
            assertEquals(listOf("newer" to seams.single().gapId), placements)
        }

    // Dense fixture seeding includes real SQLite/FTS work, not virtual-time delays.
    @Test
    fun fiftyThousandRowsKeepEntryRefreshSavedAndUnreadAnchorsExact() =
        runTest(timeout = 5.minutes) {
            val totalRows = 50_000
            // The fixture starts empty: seed canonical IDs/order directly instead of updating and
            // re-tokenizing every row through FTS after insertion.
            for (start in 1..totalRows step 500) {
                db.messageDao().insertAllRaw(
                    (start until minOf(start + 500, totalRows + 1)).map { ordinal ->
                        message(
                            bufferId = bufferId,
                            text = "row-$ordinal",
                            sender = if (ordinal % 17 == 0) "fool" else "person",
                            serverTime = ordinal.toLong(),
                            dedupKey = "row-$ordinal",
                            msgid = "row-$ordinal",
                            kind = if (ordinal % 19 == 0) MessageKind.JOIN else MessageKind.PRIVMSG,
                        ).copy(id = ordinal.toLong(), timelineOrder = ordinal.toLong())
                    },
                )
            }
            val spec =
                MessageVisibilitySpec(
                    presenceMode = PresenceMode.HIDDEN,
                    fools = setOf("fool"),
                    foolsMode = FoolsMode.HIDE,
                )
            val presentedOrdinals = (1..totalRows).filter { it % 17 != 0 && it % 19 != 0 }.asReversed()
            val deepIndex = presentedOrdinals.indexOf(12_347)
            val initialSize = MESSAGE_PAGING_CONFIG.initialLoadSize
            val targetIndices =
                listOf(
                    0,
                    initialSize - 2,
                    initialSize - 1,
                    initialSize,
                    initialSize + 1,
                    deepIndex,
                    presentedOrdinals.size - 51,
                    presentedOrdinals.size - 50,
                    presentedOrdinals.size - 49,
                    presentedOrdinals.lastIndex,
                )
            for (targetIndex in targetIndices) {
                val targetOrdinal = presentedOrdinals[targetIndex]
                val target = checkNotNull(db.messageDao().byMsgid(bufferId, "row-$targetOrdinal"))
                assertEquals(targetIndex, reader.countTimelineNewer(bufferId, target.serverTime, target.id, spec))
                assertEquals(
                    target.id,
                    reader.resolveSavedAnchor(bufferId, target.msgid, target.serverTime, target.id, spec)?.id,
                )
                val marker =
                    if (targetOrdinal == 1) {
                        TimelineAnchor(0, 0, Long.MIN_VALUE)
                    } else {
                        val row = checkNotNull(db.messageDao().byMsgid(bufferId, "row-${targetOrdinal - 1}"))
                        TimelineAnchor(row.serverTime, row.id, row.timelineOrder)
                    }
                val unread = checkNotNull(reader.firstVisibleUnreadAnchor(bufferId, marker, spec))
                assertEquals(target.id, unread.eventId)
                assertEquals(targetIndex, reader.countTimelineNewer(bufferId, unread, spec))
                val result =
                    db
                        .messageDao()
                        .pagingSource(messagePagingQuery(bufferId, spec))
                        .load(
                            PagingSource.LoadParams.Refresh(
                                key = entryAnchorPagingKey(targetIndex),
                                loadSize = MESSAGE_PAGING_CONFIG.initialLoadSize,
                                placeholdersEnabled = true,
                            ),
                        ).requirePage()

                val localTargetIndex = targetIndex - result.itemsBefore
                assertTrue("entry $targetIndex must be materialized", localTargetIndex in result.data.indices)
                assertEquals(target.id, result.data[localTargetIndex].id)
                assertEquals(
                    presentedOrdinals.subList(result.itemsBefore, result.itemsBefore + result.data.size).map { "row-$it" },
                    result.data.map { it.msgid },
                )
                assertEquals(MESSAGE_PAGING_CONFIG.initialLoadSize, result.data.size)
                assertEquals(presentedOrdinals.size, result.itemsBefore + result.data.size + result.itemsAfter)
                if (targetIndex > 0) {
                    assertEquals("row-${presentedOrdinals[targetIndex - 1]}", result.data[localTargetIndex - 1].msgid)
                }
                if (targetIndex >= MESSAGE_PAGING_CONFIG.initialLoadSize && targetIndex < presentedOrdinals.lastIndex) {
                    assertEquals("row-${presentedOrdinals[targetIndex + 1]}", result.data[localTargetIndex + 1].msgid)
                }
            }
        }

    // Dense fixture seeding includes real SQLite/FTS work, not virtual-time delays.
    @Test
    fun smartPresenceChurnKeepsUnreadEntrySavedAnchorsAndAcknowledgedRefreshExact() =
        runTest(timeout = 5.minutes) {
            val dao = db.messageDao()
            val totalRows = 50_000
            val base = 1_700_000_000_000L
            val presenceKinds = listOf(MessageKind.JOIN, MessageKind.PART, MessageKind.QUIT, MessageKind.AWAY, MessageKind.BACK, MessageKind.NICK)
            val conversationKinds = listOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)
            val expectedIds = mutableListOf<Long>()
            // Nearly six days of repeated silent-actor churn used to be rescanned for every
            // presence row by the seven-day common-chatter lookup, including each paging count.
            // Match the empty fixture's generated IDs without a second FTS write for each row.
            for (start in 1..totalRows step 500) {
                val ordinals = start until minOf(start + 500, totalRows + 1)
                val ids =
                    dao.insertAllRaw(
                        ordinals.map { ordinal ->
                            val conversation = ordinal % 5 == 0
                            message(
                                bufferId,
                                "row-$ordinal",
                                if (conversation) "speaker-${ordinal % 100}" else "lurker-${ordinal % 40}",
                                base + ordinal * 10_000L,
                                "row-$ordinal",
                                kind = if (conversation) conversationKinds[ordinal % 3] else presenceKinds[ordinal % 6],
                                msgid = "row-$ordinal",
                            ).copy(id = ordinal.toLong(), timelineOrder = ordinal.toLong())
                        },
                    )
                expectedIds += ordinals.zip(ids).filter { (ordinal, _) -> ordinal % 5 == 0 }.map { it.second }
            }
            val tail = base + totalRows * 10_000L + SMART_PRESENCE_WINDOW_MS
            val tailIds =
                dao.insertAll(
                    listOf(
                        // This actor's last speech is older than five minutes, but they are common.
                        message(bufferId, "common", "SPEAKER-0", tail + 10_000, "common", kind = MessageKind.BACK, msgid = "common")
                            .copy(normalizedActor = "speaker-0"),
                        message(bufferId, "join", "starter", tail + 20_000, "join", kind = MessageKind.JOIN, msgid = "join"),
                        message(bufferId, "part", "starter", tail + 20_000, "part", kind = MessageKind.PART, msgid = "part"),
                        message(bufferId, "speech", "starter", tail + 20_000 + SMART_PRESENCE_WINDOW_MS, "speech", msgid = "speech"),
                        message(bufferId, "own join", "me", tail + 30_000 + SMART_PRESENCE_WINDOW_MS, "own-join", kind = MessageKind.JOIN, isSelf = true),
                        message(bufferId, "aggregate", "", tail + 40_000 + SMART_PRESENCE_WINDOW_MS, "aggregate", kind = MessageKind.NETJOIN),
                        message(bufferId, "pending", "me", tail + 50_000 + SMART_PRESENCE_WINDOW_MS, "pending", isSelf = true, pendingLabel = "send-label"),
                    ),
                )
            expectedIds += listOf(0, 1, 3, 4, 5, 6).map { tailIds[it] }
            val presentedIds = expectedIds.asReversed()
            val spec = MessageVisibilitySpec(presenceMode = PresenceMode.SMART)
            val repository = repository()
            val marker = checkNotNull(dao.byMsgid(bufferId, "row-12345"))
            val unread = checkNotNull(reader.firstVisibleUnreadAnchor(bufferId, TimelineAnchor(marker.serverTime, marker.id, marker.timelineOrder), spec))
            val target = checkNotNull(dao.byMsgid(bufferId, "row-12350"))
            assertEquals(target.id, unread.eventId)
            val targetIndex = presentedIds.indexOf(target.id)
            assertEquals(7_536, targetIndex)
            assertEquals(targetIndex, repository.countNewerThan(bufferId, target.serverTime, target.id, spec))
            assertEquals(targetIndex, reader.countTimelineNewer(bufferId, unread, spec))
            assertEquals(target.id, reader.resolveSavedAnchor(bufferId, target.msgid, target.serverTime, target.id, spec)?.id)
            val common = checkNotNull(dao.byCanonicalId(tailIds[0]))
            assertEquals(common.id, reader.resolveSavedAnchor(bufferId, common.msgid, common.serverTime, common.id, spec)?.id)
            assertEquals(presentedIds, dao.rawMessages(messagePagingQuery(bufferId, spec)).map { it.id })

            val source = dao.pagingSource(messagePagingQuery(bufferId, spec))
            val page = source.load(PagingSource.LoadParams.Refresh(entryAnchorPagingKey(targetIndex), MESSAGE_PAGING_CONFIG.initialLoadSize, true)).requirePage()
            val localTargetIndex = targetIndex - page.itemsBefore
            assertEquals(target.id, page.data[localTargetIndex].id)
            assertEquals(presentedIds[targetIndex - 1], page.data[localTargetIndex - 1].id)
            assertEquals(presentedIds[targetIndex + 1], page.data[localTargetIndex + 1].id)
            assertEquals(presentedIds.subList(page.itemsBefore, page.itemsBefore + page.data.size), page.data.map { it.id })
            assertEquals(10_006, page.itemsBefore + page.data.size + page.itemsAfter)

            // Echo acknowledgement must reach a fresh Room page as the same canonical row.
            val pending = checkNotNull(dao.byCanonicalId(tailIds[6]))
            assertEquals("send-label", pending.pendingLabel)
            dao.update(pending.copy(pendingLabel = null, msgid = "confirmed"))
            assertTrue(source.invalid)
            val refreshed =
                dao
                    .pagingSource(messagePagingQuery(bufferId, spec))
                    .load(PagingSource.LoadParams.Refresh(0, MESSAGE_PAGING_CONFIG.initialLoadSize, true))
                    .requirePage()
            assertEquals(presentedIds.take(refreshed.data.size), refreshed.data.map { it.id })
            assertEquals(10_006, refreshed.itemsBefore + refreshed.data.size + refreshed.itemsAfter)
            assertEquals(pending.id, refreshed.data.first().id)
            assertEquals("confirmed", refreshed.data.first().msgid)
            assertNull(refreshed.data.first().pendingLabel)
            assertEquals(targetIndex, repository.countNewerThan(bufferId, target.serverTime, target.id, spec))
        }

    @Test
    fun entryIndexIsOneDomainAcrossTheRepositoryAndTheVisibilityReader() =
        runTest {
            // The normal-entry rule (preferredEntryTarget) compares three indices that arrive by two
            // different code paths: the unread anchor comes from MessageRepositoryImpl.countNewerThan,
            // the saved viewport and the furthest-displayed watermark from
            // MessageVisibilityReader.countTimelineNewer. They agree today because both funnel into
            // countTimelineNewerQuery with the same room resolution, identity rules, spec, and
            // (serverTime, timelineOrder, id) tie-break — and nothing but this test enforces that.
            //
            // If either grows a predicate the other lacks, the entry rule silently compares two
            // coordinate systems: the wrong anchor wins near ties, and entryPagingKey keys the Pager at
            // a position the entry target does not scroll to. No other test would fail, because every
            // other test exercises one path or the other, never both against each other.
            //
            // The list-position oracle is the third leg: it pins both paths to the ORDER the
            // PagingSource actually presents, so a predicate added to both at once still fails here.
            val repository = repository()
            (1..40).forEach { ordinal ->
                db.messageDao().insertAll(
                    listOf(
                        message(
                            bufferId = bufferId,
                            text = "row-$ordinal",
                            // Deliberate ties: consecutive rows share a millisecond in pairs, so the
                            // (timelineOrder, id) tie-break decides their order and any drift in it
                            // shows up as an off-by-one right where entry decisions are closest.
                            sender =
                                when {
                                    ordinal % 7 == 0 -> "fool"
                                    ordinal % 11 == 0 -> "me"
                                    else -> "person"
                                },
                            serverTime = (ordinal / 2).toLong() + 1,
                            dedupKey = "row-$ordinal",
                            msgid = "row-$ordinal",
                            kind = if (ordinal % 5 == 0) MessageKind.JOIN else MessageKind.PRIVMSG,
                            isSelf = ordinal % 11 == 0,
                        ),
                    ),
                )
            }
            val specs =
                listOf(
                    MessageVisibilitySpec(),
                    MessageVisibilitySpec(presenceMode = PresenceMode.HIDDEN),
                    MessageVisibilitySpec(fools = setOf("fool"), foolsMode = FoolsMode.HIDE),
                    MessageVisibilitySpec(
                        presenceMode = PresenceMode.HIDDEN,
                        fools = setOf("fool"),
                        foolsMode = FoolsMode.COLLAPSE,
                    ),
                )

            for (spec in specs) {
                val presented =
                    db
                        .messageDao()
                        .pagingSource(messagePagingQuery(bufferId, spec))
                        .load(PagingSource.LoadParams.Refresh(null, 100, false))
                        .requirePage()
                        .data
                for (ordinal in 1..40) {
                    val row = checkNotNull(db.messageDao().byMsgid(bufferId, "row-$ordinal"))
                    val fromRepository = repository.countNewerThan(bufferId, row.serverTime, row.id, spec)
                    val fromReader = reader.countTimelineNewer(bufferId, row.serverTime, row.id, spec)
                    assertEquals(
                        "row-$ordinal under $spec: entry indices must come from one domain",
                        fromReader,
                        fromRepository,
                    )
                    // Rows the spec hides have no position of their own; the shared count still has to
                    // name the slot they would occupy, which is where the presented list splits.
                    val presentedIndex = presented.indexOfFirst { it.id == row.id }
                    if (presentedIndex >= 0) {
                        assertEquals(
                            "row-$ordinal under $spec: the index must be its list position",
                            presentedIndex,
                            fromRepository,
                        )
                    }
                }
            }
        }

    @Test
    fun chatListUnreadCueAndEntryUnreadAnchorCountTheSameRows() =
        runTest {
            // The chat-list badge (observeChatList's unreadCount SQL in Daos.kt) and the entry divider
            // (firstVisibleUnreadQuery) are two statements of one promise: "N new messages" means entry
            // can land on the first of them. If either counts a row class the other lacks, the badge
            // shows N > 0 while entry resolves nothing and silently parks at the bottom — payload-bearing
            // DCC offers were exactly such a class. Enumerating the entry anchor row by row must
            // reproduce the cue count: for a read room from its marker, and for a never-read room from
            // the epoch anchor entry resolves with (matching the cue's COALESCE of the missing anchor
            // to time zero).
            val networkId = db.networkDao().insert(network("parity"))
            val readId = db.bufferDao().insert(buffer(networkId, "#read", readMarkerTime = 10))
            val neverReadId = db.bufferDao().insert(buffer(networkId, "#never-read"))
            val spec = MessageVisibilitySpec()

            // One of every row class either side counts, per buffer. Expected cue membership:
            // conversation kinds from someone else and payload-bearing incoming DCC offers; never self
            // rows, presence rows, or payload-less DCC records.
            suspend fun seed(roomId: Long): List<Long> {
                val counted =
                    db.messageDao().insertAll(
                        listOf(
                            message(roomId, "old chat", serverTime = 5, dedupKey = "old"),
                            message(roomId, "chat", serverTime = 11, dedupKey = "chat"),
                            message(roomId, "notice", serverTime = 12, dedupKey = "notice", kind = MessageKind.NOTICE),
                            message(roomId, "action", serverTime = 13, dedupKey = "action", kind = MessageKind.ACTION),
                            message(roomId, "offer", serverTime = 16, dedupKey = "offer", kind = MessageKind.DCC_TRANSFER)
                                .copy(eventPayload = "payload-v1"),
                        ),
                    )
                db.messageDao().insertAll(
                    listOf(
                        message(roomId, "quiet at tie", serverTime = 11, dedupKey = "quiet-tie")
                            .copy(timelineOrder = -1, suppressedSignals = SUPPRESS_UNREAD),
                        message(roomId, "quiet preview", serverTime = 19, dedupKey = "quiet-preview")
                            .copy(suppressedSignals = SUPPRESS_UNREAD, hasMention = true, directMention = true),
                        message(roomId, "own", serverTime = 14, dedupKey = "own", isSelf = true),
                        message(roomId, "join", serverTime = 15, dedupKey = "join", kind = MessageKind.JOIN),
                        message(roomId, "offer record", serverTime = 17, dedupKey = "record", kind = MessageKind.DCC_TRANSFER),
                        message(roomId, "own offer", serverTime = 18, dedupKey = "own-offer", kind = MessageKind.DCC_TRANSFER, isSelf = true)
                            .copy(eventPayload = "payload-v1"),
                    ),
                )
                return counted
            }

            suspend fun unreadAnchorWalk(
                roomId: Long,
                from: TimelineAnchor,
            ): List<Long> {
                val walked = mutableListOf<Long>()
                var anchor = from
                while (true) {
                    anchor = reader.firstVisibleUnreadAnchor(roomId, anchor, spec) ?: break
                    walked += anchor.eventId
                }
                return walked
            }
            val readCounted = seed(readId)
            val neverReadCounted = seed(neverReadId)
            val cue =
                db
                    .bufferDao()
                    .observeChatList()
                    .first()
                    .associateBy { it.bufferId }

            // Read room: the marker retires the serverTime-5 row on both sides.
            val readMarker =
                checkNotNull(
                    reader.effectiveLocalReadAnchor(buffer(networkId, "#read", readMarkerTime = 10).copy(id = readId)),
                )
            val readWalk = unreadAnchorWalk(readId, readMarker)
            assertEquals(readCounted.drop(1), readWalk)
            assertEquals(readWalk.size, cue.getValue(readId).unreadCount)

            // Never-read room: the cue counts every visible row, and entry's epoch anchor
            // (ChatViewModel.resolveEntryAnchors) enumerates exactly the same set.
            val neverReadWalk = unreadAnchorWalk(neverReadId, TimelineAnchor(0, 0, Long.MIN_VALUE))
            assertEquals(neverReadCounted, neverReadWalk)
            assertEquals(neverReadWalk.size, cue.getValue(neverReadId).unreadCount)

            val filteredSpec = spec.copy(showRedactedMessages = false)
            val rooms = listOf(Triple(readId, readMarker, readWalk), Triple(neverReadId, TimelineAnchor(0, 0, Long.MIN_VALUE), neverReadWalk))
            for ((roomId, marker, expected) in rooms) {
                val filtered = checkNotNull(reader.chatListRow(roomId, filteredSpec))
                assertEquals(expected.size, filtered.unreadCount)
                assertEquals(expected.size, reader.countVisibleUnreadInTimelinePrefix(roomId, 100, marker, 100, filteredSpec))
                for (row in listOf(cue.getValue(roomId), filtered)) {
                    assertEquals("quiet preview", row.lastMessageText)
                    assertEquals(1, row.mentionCount)
                }
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun echoDuringInitialRoomLoadHandoffInvalidatesThePendingPage() =
        runTest {
            val databaseTasks = ArrayDeque<Runnable>()
            val databaseDispatcher =
                object : CoroutineDispatcher() {
                    override fun dispatch(
                        context: CoroutineContext,
                        block: Runnable,
                    ) {
                        databaseTasks.addLast(block)
                    }
                }

            fun drainDatabase() {
                while (databaseTasks.isNotEmpty()) databaseTasks.removeFirst().run()
            }
            val databaseScope = CoroutineScope(SupervisorJob() + databaseDispatcher)
            var pageRead = false
            val racingDb =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MotdDatabase::class.java)
                    .allowMainThreadQueries()
                    .setQueryCoroutineContext(databaseDispatcher)
                    .setQueryCallback({ sql, _ ->
                        if (sql.startsWith("SELECT * FROM (") && sql.contains("messages")) pageRead = true
                    }, Runnable::run)
                    .build()

            fun readPageBeforeHandoff() {
                pageRead = false
                repeat(4) {
                    if (!pageRead) {
                        runCurrent()
                        drainDatabase()
                    }
                }
                assertTrue("Room must have read the page before confirmation", pageRead)
            }
            try {
                val setup =
                    databaseScope.async {
                        val networkId = racingDb.networkDao().insert(network())
                        val roomId = racingDb.bufferDao().insert(buffer(networkId, "#handoff"))
                        val id =
                            racingDb
                                .messageDao()
                                .insertAll(
                                    listOf(message(roomId, "same-ID echo", "me", 100, "send", isSelf = true, pendingLabel = "send-label")),
                                ).single()
                        roomId to checkNotNull(racingDb.messageDao().byCanonicalId(id))
                    }
                drainDatabase()
                val (roomId, pending) = setup.await()

                fun source() =
                    ViewportPagingSource(
                        racingDb.messageDao().pagingSource(messagePagingQuery(roomId, MessageVisibilitySpec())),
                        MutableStateFlow(ViewportRefreshAnchor.Newest),
                        racingDb.invalidationTracker,
                        bufferId = roomId,
                        ioDispatcher = databaseDispatcher,
                    ) { null }
                val source = source()
                val loading =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        source.load(PagingSource.LoadParams.Refresh(null, 50, true))
                    }
                // SQL and the IO-side checks have finished, but the wrapper's load continuation
                // has not resumed on its caller. Confirmation must still revoke that pending page.
                readPageBeforeHandoff()
                assertFalse(loading.isCompleted)
                val confirmation =
                    databaseScope.async {
                        val confirmed = pending.copy(msgid = "canonical-echo", pendingLabel = null)
                        racingDb.messageDao().update(confirmed)
                        checkNotNull(racingDb.messageDao().byCanonicalId(pending.id))
                    }
                drainDatabase()
                assertNull(confirmation.await().pendingLabel)
                assertTrue("Confirmation must invalidate the source before the caller resumes", source.invalid)
                assertFalse("The public load must still be waiting at its caller handoff", loading.isCompleted)
                runCurrent()
                val result = loading.await()
                assertTrue(
                    "The handoff must discard a page read before confirmation; got $result",
                    result is PagingSource.LoadResult.Invalid,
                )
                assertTrue(source.invalid)
                val refreshing =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        source().load(PagingSource.LoadParams.Refresh(null, 50, true))
                    }
                readPageBeforeHandoff()
                runCurrent()
                val presented =
                    refreshing
                        .await()
                        .requirePage()
                        .data
                        .single()
                assertEquals(pending.id, presented.id)
                assertEquals(pending.timelineOrder, presented.timelineOrder)
                assertEquals("canonical-echo", presented.msgid)
                assertNull(presented.pendingLabel)
            } finally {
                databaseScope.cancel()
                racingDb.close()
            }
        }

    @OptIn(ExperimentalPagingApi::class)
    @Test
    fun newSpeechInvalidatesSmartPagingAndRefreshRevealsJoinInSharedAnchorDomain() =
        runTest {
            val dao = db.messageDao()
            val repository = repository()
            val spec = MessageVisibilitySpec(presenceMode = PresenceMode.SMART)
            val ids =
                dao.insertAll(
                    listOf(
                        message(bufferId, "older", "bob", 100, "older", msgid = "older"),
                        message(bufferId, "join", "alice", 200, "join", kind = MessageKind.JOIN, msgid = "join"),
                        message(bufferId, "parked", "bob", 300, "parked", msgid = "parked"),
                    ),
                )
            val older = checkNotNull(dao.byCanonicalId(ids[0]))
            val join = checkNotNull(dao.byCanonicalId(ids[1]))
            val viewport = MutableStateFlow<ViewportRefreshAnchor?>(ViewportRefreshAnchor.Parked(older.id))

            // The same live Room source and viewport wrapper as the repository's Pager.
            fun freshSource(): ViewportPagingSource =
                ViewportPagingSource(dao.pagingSource(messagePagingQuery(bufferId, spec)), viewport, db.invalidationTracker, bufferId) { id ->
                    val row = dao.byCanonicalId(id) ?: return@ViewportPagingSource null
                    repository.countNewerThan(bufferId, row.serverTime, row.id, spec)
                }
            val source = freshSource()
            val initialPage =
                source.load(PagingSource.LoadParams.Refresh(null, MESSAGE_PAGING_CONFIG.initialLoadSize, true)).requirePage()
            assertEquals(listOf(ids[2], older.id), initialPage.data.map { it.id })
            assertEquals(2, initialPage.itemsBefore + initialPage.data.size + initialPage.itemsAfter)
            assertEquals(1, repository.countNewerThan(bufferId, older.serverTime, older.id, spec))
            assertEquals(older.id, reader.resolveSavedAnchor(bufferId, join.msgid, join.serverTime, join.id, spec)?.id)
            assertFalse(source.invalid)

            val speechId =
                dao
                    .insertAll(
                        listOf(
                            message(
                                bufferId,
                                "first speech",
                                "alice",
                                join.serverTime + SMART_PRESENCE_WINDOW_MS,
                                "speech",
                                msgid = "speech",
                            ),
                        ),
                    ).single()
            // No manual invalidate: committing the speech must invalidate the live generation.
            assertTrue(source.invalid)
            val refreshKey =
                source.getRefreshKey(
                    PagingState(
                        pages = listOf(initialPage),
                        anchorPosition = 1,
                        config = MESSAGE_PAGING_CONFIG,
                        leadingPlaceholderCount = initialPage.itemsBefore,
                    ),
                )
            assertEquals(0, refreshKey)
            val refreshed =
                freshSource()
                    .load(PagingSource.LoadParams.Refresh(refreshKey, MESSAGE_PAGING_CONFIG.initialLoadSize, true))
                    .requirePage()
            val presentedIds = refreshed.data.map { it.id }
            assertEquals(listOf(speechId, ids[2], join.id, older.id), presentedIds)
            assertEquals(4, refreshed.itemsBefore + refreshed.data.size + refreshed.itemsAfter)
            for (row in refreshed.data) {
                val position = presentedIds.indexOf(row.id) + refreshed.itemsBefore
                assertEquals(position, repository.countNewerThan(bufferId, row.serverTime, row.id, spec))
                assertEquals(position, reader.countTimelineNewer(bufferId, row.serverTime, row.id, spec))
                assertEquals(row.id, reader.resolveSavedAnchor(bufferId, row.msgid, row.serverTime, row.id, spec)?.id)
            }
            assertEquals(older.id, refreshed.data[3].id)
            assertEquals(3, reader.countTimelineNewer(bufferId, older.serverTime, older.id, spec))
        }

    @Test
    fun parkedRefreshPreservesGrownWindowAcrossCanonicalInsertAndDelete() =
        runTest {
            val dao = db.messageDao()
            val repository = repository()
            val spec = MessageVisibilitySpec()
            val ids =
                dao.insertAll(
                    (1L..1_600L).map { ordinal ->
                        message(bufferId, "row-$ordinal", serverTime = ordinal * 1_000, dedupKey = "row-$ordinal")
                    },
                )
            val viewport = MutableStateFlow<ViewportRefreshAnchor?>(ViewportRefreshAnchor.Parked(ids[849]))
            val refreshWindow = AtomicReference<ViewportRefreshWindow?>()

            fun freshSource() =
                ViewportPagingSource(
                    dao.pagingSource(messagePagingQuery(bufferId, spec)),
                    viewport,
                    db.invalidationTracker,
                    bufferId,
                    refreshWindow = refreshWindow,
                ) { id ->
                    val row = dao.byCanonicalId(id) ?: return@ViewportPagingSource null
                    repository.countNewerThan(bufferId, row.serverTime, row.id, spec)
                }

            fun refreshKey(
                source: ViewportPagingSource,
                pages: List<PagingSource.LoadResult.Page<Int, MessageEntity>>,
            ) = source.getRefreshKey(
                PagingState(
                    pages = pages,
                    anchorPosition = 950,
                    config = MESSAGE_PAGING_CONFIG,
                    leadingPlaceholderCount = pages.first().itemsBefore,
                ),
            )

            val source = freshSource()
            val pages =
                mutableListOf(
                    source.load(PagingSource.LoadParams.Refresh(200, MESSAGE_PAGING_CONFIG.initialLoadSize, true)).requirePage(),
                )
            repeat(6) {
                pages += source.load(PagingSource.LoadParams.Append(checkNotNull(pages.last().nextKey), 50, true)).requirePage()
            }
            val beforeIds = pages.flatMap { page -> page.data.map { it.id } }
            assertEquals(900, beforeIds.size)
            assertTrue(beforeIds.contains(ids[649]))

            val insertedId =
                dao
                    .insertAll(listOf(message(bufferId, "newest", serverTime = 1_601_000, dedupKey = "newest")))
                    .single()
            assertTrue(source.invalid)
            val afterInsert = freshSource()
            val insertedPage =
                afterInsert
                    .load(PagingSource.LoadParams.Refresh(refreshKey(source, pages), MESSAGE_PAGING_CONFIG.initialLoadSize, true))
                    .requirePage()
            assertEquals(201, insertedPage.itemsBefore)
            assertEquals(beforeIds, insertedPage.data.map { it.id })

            dao.deleteById(insertedId)
            assertTrue(afterInsert.invalid)
            val deletedPage =
                freshSource()
                    .load(
                        PagingSource.LoadParams.Refresh(
                            refreshKey(afterInsert, listOf(insertedPage)),
                            MESSAGE_PAGING_CONFIG.initialLoadSize,
                            true,
                        ),
                    ).requirePage()
            assertEquals(200, deletedPage.itemsBefore)
            assertEquals(beforeIds, deletedPage.data.map { it.id })

            // A new head can temporarily leave the old newest row parked at index one.
            // Preserve the grown width without excluding the new head from its initial window.
            viewport.value = ViewportRefreshAnchor.Parked(ids.last())
            val nearNewest = freshSource()
            val newestPages =
                mutableListOf(
                    nearNewest.load(PagingSource.LoadParams.Refresh(null, MESSAGE_PAGING_CONFIG.initialLoadSize, true)).requirePage(),
                )
            repeat(6) {
                newestPages += nearNewest.load(PagingSource.LoadParams.Append(checkNotNull(newestPages.last().nextKey), 50, true)).requirePage()
            }
            val latestId =
                dao
                    .insertAll(listOf(message(bufferId, "newest again", serverTime = 1_601_000, dedupKey = "newest-again")))
                    .single()
            assertTrue(nearNewest.invalid)
            val newestPage =
                freshSource()
                    .load(
                        PagingSource.LoadParams.Refresh(
                            refreshKey(nearNewest, newestPages),
                            MESSAGE_PAGING_CONFIG.initialLoadSize,
                            true,
                        ),
                    ).requirePage()
            assertEquals(0, newestPage.itemsBefore)
            assertEquals(900, newestPage.data.size)
            assertEquals(latestId, newestPage.data.first().id)
            assertEquals(ids.last(), newestPage.data[1].id)
        }

    @Test
    fun importingOlderHistoryAfterRecentPageKeepsNewestWindowInFront() =
        runTest {
            val recentIds =
                db.messageDao().insertAll(
                    (1..25).map { ordinal ->
                        message(
                            bufferId = bufferId,
                            text = "recent-$ordinal",
                            serverTime = 1_000L + ordinal,
                            dedupKey = "recent-$ordinal",
                            msgid = "recent-$ordinal",
                        )
                    },
                )
            val initialSource =
                db.messageDao().pagingSource(
                    messagePagingQuery(bufferId, MessageVisibilitySpec()),
                )
            val initialPage =
                initialSource
                    .load(
                        PagingSource.LoadParams.Refresh(null, 50, true),
                    ).requirePage()
            val initialNewestIds = initialPage.data.map { it.id }

            db.messageDao().insertAll(
                (1..513).map { ordinal ->
                    message(
                        bufferId = bufferId,
                        text = "history-$ordinal",
                        serverTime = ordinal.toLong(),
                        dedupKey = "history-$ordinal",
                    )
                },
            )
            initialSource.invalidate()
            assertTrue(initialSource.invalid)

            val reloadedPage =
                db
                    .messageDao()
                    .pagingSource(
                        messagePagingQuery(bufferId, MessageVisibilitySpec()),
                    ).load(
                        PagingSource.LoadParams.Refresh(null, 50, true),
                    ).requirePage()

            assertEquals(recentIds.reversed(), initialNewestIds)
            assertEquals(initialNewestIds, reloadedPage.data.take(initialNewestIds.size).map { it.id })
            assertEquals("history-513", reloadedPage.data[initialNewestIds.size].text)
            assertEquals(25 + 513, reloadedPage.itemsBefore + reloadedPage.data.size + reloadedPage.itemsAfter)
        }

    @Test
    fun foolSetPastBindLimitIsCompleteAndEmptySetProducesValidSql() =
        runTest {
            db.messageDao().insertAll(
                listOf(
                    message(bufferId, "good", sender = "person", serverTime = 1, dedupKey = "good"),
                    message(bufferId, "hidden", sender = "fool-1499", serverTime = 2, dedupKey = "hidden"),
                    message(
                        bufferId,
                        "own",
                        sender = "fool-1499",
                        serverTime = 3,
                        dedupKey = "own",
                        isSelf = true,
                    ),
                    message(
                        bufferId,
                        "quoted fool",
                        sender = "fool-' OR 1=1 --",
                        serverTime = 4,
                        dedupKey = "quoted-fool",
                    ).copy(normalizedActor = "fool-' or 1=1 --"),
                ),
            )
            val largeSpec =
                MessageVisibilitySpec(
                    fools =
                        buildSet {
                            repeat(1_500) { add("fool-$it") }
                            add("fool-' OR 1=1 --")
                        },
                    foolsMode = FoolsMode.HIDE,
                )
            val query = messagePagingQuery(bufferId, largeSpec)
            val largePage =
                db
                    .messageDao()
                    .pagingSource(query)
                    .load(
                        PagingSource.LoadParams.Refresh(null, 50, true),
                    ).requirePage()
            assertEquals(listOf("own", "good"), largePage.data.map { it.text })

            val emptyQuery =
                messagePagingQuery(
                    bufferId,
                    MessageVisibilitySpec(fools = emptySet(), foolsMode = FoolsMode.HIDE),
                )
            assertFalse(emptyQuery.sql.contains("IN ()"))
            val emptyPage =
                db
                    .messageDao()
                    .pagingSource(emptyQuery)
                    .load(
                        PagingSource.LoadParams.Refresh(null, 50, true),
                    ).requirePage()
            assertEquals(4, emptyPage.data.size)
        }

    @Test
    fun pagingSqlMatchesPolicyForNickAccountOwnSystemAndNullAccountRows() =
        runTest {
            val rows =
                listOf(
                    message(bufferId, "ordinary", "person", 1, "ordinary"),
                    message(bufferId, "nick fool", "[Alice", 2, "nick")
                        .copy(normalizedActor = "{alice"),
                    message(bufferId, "account fool", "new-nick", 3, "account")
                        .copy(senderAccount = "stable-account"),
                    message(bufferId, "own", "[Alice", 4, "own", isSelf = true)
                        .copy(normalizedActor = "{alice"),
                    message(bufferId, "join", "person", 5, "join", kind = MessageKind.JOIN),
                    message(bufferId, "system", "[Alice", 6, "system", kind = MessageKind.TOPIC)
                        .copy(normalizedActor = "{alice"),
                )
            db.messageDao().insertAll(rows)
            val spec =
                MessageVisibilitySpec(
                    presenceMode = PresenceMode.HIDDEN,
                    fools = setOf("[alice", "stable-account"),
                    foolsMode = FoolsMode.HIDE,
                )
            val page =
                db
                    .messageDao()
                    .pagingSource(
                        messagePagingQuery(bufferId, spec),
                    ).load(PagingSource.LoadParams.Refresh(null, 50, true))
                    .requirePage()

            val expected =
                rows
                    .asSequence()
                    .filter(MessageVisibilityPolicy(spec)::timeline)
                    .sortedByDescending { it.serverTime }
                    .map { it.text }
                    .toList()
            assertEquals(listOf("system", "own", "ordinary"), expected)
            assertEquals(expected, page.data.map { it.text })
        }

    @Test
    fun staleOffsetOverlapInvalidatesSourceBeforeTheDuplicatePageIsPresented() =
        runTest {
            val rows =
                (4L downTo 1L)
                    .map { id ->
                        message(bufferId, "row-$id", serverTime = id, dedupKey = "row-$id").copy(id = id)
                    }.toMutableList()

            fun roomSource() =
                object : PagingSource<Int, MessageEntity>() {
                    override fun getRefreshKey(state: PagingState<Int, MessageEntity>): Int? = null

                    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MessageEntity> {
                        val start = (params.key ?: 0).coerceIn(0, rows.size)
                        val end = (start + params.loadSize).coerceAtMost(rows.size)
                        return LoadResult.Page(
                            data = rows.subList(start, end).toList(),
                            prevKey = if (start == 0) null else 0,
                            nextKey = end.takeIf { it < rows.size },
                            itemsBefore = start,
                            itemsAfter = rows.size - end,
                        )
                    }
                }
            val room = roomSource()
            val source = ViewportPagingSource(room, kotlinx.coroutines.flow.MutableStateFlow(null), db.invalidationTracker, bufferId) { null }
            val first = source.load(PagingSource.LoadParams.Refresh(0, 3, true)).requirePage()
            assertEquals(listOf(4L, 3L, 2L), first.data.map { it.id })
            val initialAppend = source.load(PagingSource.LoadParams.Append(3, 1, true)).requirePage()
            assertEquals(listOf(4L, 3L, 2L, 1L), (first.data + initialAppend.data).map { it.id })
            assertEquals(4, initialAppend.itemsBefore + initialAppend.data.size + initialAppend.itemsAfter)

            // A dropped page can load again at the original offset without invalidating this source.
            assertEquals(
                first.data.map { it.id },
                source
                    .load(PagingSource.LoadParams.Refresh(0, 3, true))
                    .requirePage()
                    .data
                    .map { it.id },
            )
            assertFalse(source.invalid)

            // The same id now arrives in an append at another absolute offset after a newer insert.
            rows.add(0, message(bufferId, "row-5", serverTime = 5, dedupKey = "row-5").copy(id = 5))
            val overlapping = source.load(PagingSource.LoadParams.Append(3, 2, true))
            assertTrue(overlapping is PagingSource.LoadResult.Invalid)
            assertTrue(source.invalid)
            assertTrue(room.invalid)

            val freshSource =
                ViewportPagingSource(roomSource(), kotlinx.coroutines.flow.MutableStateFlow(null), db.invalidationTracker, bufferId) { null }
            val canonical = freshSource.load(PagingSource.LoadParams.Refresh(0, 5, true)).requirePage()
            val visibleIds = canonical.data.map { it.id }
            assertEquals(listOf(5L, 4L, 3L, 2L, 1L), visibleIds)
            assertEquals(visibleIds.size, visibleIds.toSet().size)
            assertEquals(5, canonical.itemsBefore + canonical.data.size + canonical.itemsAfter)
            val jumped = freshSource.load(PagingSource.LoadParams.Refresh(2, 2, true)).requirePage()
            assertEquals(listOf(3L, 2L), jumped.data.map { it.id })
            assertEquals(2, jumped.itemsBefore)
            assertFalse(freshSource.invalid)
        }

    private fun PagingSource.LoadResult<Int, MessageEntity>.requirePage() =
        when (this) {
            is PagingSource.LoadResult.Page -> {
                this
            }

            is PagingSource.LoadResult.Error -> {
                throw AssertionError("Paging load failed: ${throwable.message}", throwable)
            }

            is PagingSource.LoadResult.Invalid -> {
                throw AssertionError("Paging source invalidated before load")
            }
        }
}
