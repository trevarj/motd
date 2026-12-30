package io.github.trevarj.motd.data.repo

import android.os.Build
import android.os.Trace
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.InvalidationTracker
import androidx.room.RoomRawQuery
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteProgram
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.data.db.BufferDao
import io.github.trevarj.motd.data.db.HistoryGapDao
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkIdentityDao
import io.github.trevarj.motd.data.db.ReactionDao
import io.github.trevarj.motd.data.db.ReactionEntity
import io.github.trevarj.motd.data.db.TimeProvenance
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.identityRules
import io.github.trevarj.motd.data.history.GapAnchorResolver
import io.github.trevarj.motd.data.history.TimelineSeam
import io.github.trevarj.motd.data.history.timelineSeams
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.data.visibility.MessageVisibilitySql
import io.github.trevarj.motd.data.visibility.countTimelineNewerQuery
import io.github.trevarj.motd.data.visibility.messagePagingQuery
import io.github.trevarj.motd.data.visibility.newestPresentedMessageQuery
import io.github.trevarj.motd.di.IoDispatcher
import io.github.trevarj.motd.diagnostics.AutoFollowTrace
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

// Paging 3 stream backed by the local pagingSource, with a RemoteMediator supplied per buffer
// by the injected factory (WP1 no-op / WP5 CHATHISTORY-backed).
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MessageRepositoryImpl
    @Inject
    constructor(
        private val bufferDao: BufferDao,
        private val networkIdentityDao: NetworkIdentityDao,
        private val db: MotdDatabase,
        private val reactionDao: ReactionDao,
        private val mediatorFactory: ChatHistoryMediatorFactory,
        private val historyGapDao: HistoryGapDao,
        // Gap-edge geometry lives in :data.history and is shared with the mediator. It is a stateless
        // reader over messageDao, so the default keeps hand-built call sites (tests) unchanged while
        // Hilt supplies the same instance through GapAnchorResolver's own @Inject constructor.
        private val gapAnchors: GapAnchorResolver = GapAnchorResolver(db.messageDao()),
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : MessageRepository {
        private val messageDao = db.messageDao()

        @OptIn(ExperimentalPagingApi::class)
        override fun messages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
        ): Flow<PagingData<MessageEntity>> = messages(bufferId, visibility, initialKey = null)

        @OptIn(ExperimentalPagingApi::class)
        override fun messages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
            initialKey: Int?,
        ): Flow<PagingData<MessageEntity>> = messages(bufferId, visibility, initialKey, MutableStateFlow(null))

        @OptIn(ExperimentalPagingApi::class)
        override fun messages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
            initialKey: Int?,
            viewport: StateFlow<ViewportRefreshAnchor?>,
        ): Flow<PagingData<MessageEntity>> = messagePages(bufferId, visibility, initialKey, viewport)

        internal fun retainedMessages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
            initialKey: Int?,
            entry: ChatPageCache.Entry,
        ): Flow<PagingData<MessageEntity>> = messagePages(bufferId, visibility, initialKey, entry.viewport, entry)

        @OptIn(ExperimentalPagingApi::class)
        private fun messagePages(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
            initialKey: Int?,
            viewport: StateFlow<ViewportRefreshAnchor?>,
            entry: ChatPageCache.Entry? = null,
        ): Flow<PagingData<MessageEntity>> =
            pagingContextFlow(bufferId).flatMapLatest { context ->
                entry?.contextChanged(context)
                val refreshWindow = AtomicReference<ViewportRefreshWindow?>()
                Pager(
                    config = MESSAGE_PAGING_CONFIG,
                    // Initial entry retains its own computed key until the screen has a laid-out
                    // viewport. Later invalidations use that viewport instead of collapsed-row hints.
                    initialKey = initialKey?.coerceAtLeast(0),
                    remoteMediator =
                        mediatorFactory.create(context.roomId, visibility, context.identityRules).let { mediator ->
                            entry?.mediator(mediator) ?: mediator
                        },
                    pagingSourceFactory = {
                        val query = messagePagingQuery(context.roomId, visibility, context.identityRules)
                        lateinit var source: ViewportPagingSource

                        fun nativeSource(): PagingSource<Int, MessageEntity> =
                            if (entry == null) {
                                messageDao.pagingSource(query)
                            } else {
                                messageDao.pagingSource(
                                    RoomRawQuery(query.sql) { statement ->
                                        entry.requireQueryPermission(source)
                                        query.bindTo(PagingStatementBindings(statement))
                                    },
                                )
                            }
                        source =
                            ViewportPagingSource(
                                nativeSource(),
                                viewport,
                                db.invalidationTracker,
                                bufferId = context.roomId,
                                ioDispatcher = ioDispatcher,
                                cacheEntry = entry,
                                refreshWindow = refreshWindow,
                                freshRoom = if (entry == null) null else ::nativeSource,
                            ) { id ->
                                if (entry == null) {
                                    resolveParkedIndex(context, visibility, id)
                                } else {
                                    // Plain reads on a reader connection, so a busy writer cannot delay an open.
                                    entry.requireQueryPermission(source)
                                    resolveParkedIndex(context, visibility, id)
                                }
                            }
                        source.also { entry?.sourceCreated(it) }
                    },
                ).flow
            }

        // Blocking reads on [ioDispatcher]: outside a transaction they use a reader connection and
        // skip Room's query executor, so neither the writer nor queued Room work delays an open.
        private suspend fun resolveParkedIndex(
            context: PagingContext,
            visibility: MessageVisibilitySpec,
            id: Long,
        ): Int? =
            withContext(ioDispatcher) {
                parkedIndexNow(context, visibility, id)
            }

        private fun parkedIndexNow(
            context: PagingContext,
            visibility: MessageVisibilitySpec,
            id: Long,
        ): Int? {
            val row =
                messageDao.rawMessageNow(
                    SimpleSQLiteQuery(
                        "SELECT m.* FROM messages m WHERE m.id = ? AND m.bufferId = ? " +
                            "AND ${MessageVisibilitySql(visibility, context.identityRules).timeline()}",
                        arrayOf(id, context.roomId),
                    ),
                ) ?: return null
            return messageDao.rawCountNow(
                countTimelineNewerQuery(
                    context.roomId,
                    row.serverTime,
                    row.id,
                    row.timelineOrder,
                    visibility,
                    context.identityRules,
                ),
            )
        }

        // Kept for the frozen contract; scopes to a small, fixed msgid set (safe under 999 vars).
        override fun reactions(
            bufferId: Long,
            msgids: List<String>,
        ): Flow<List<ReactionEntity>> = canonicalRoomIdFlow(bufferId).flatMapLatest { reactionDao.observeFor(it, msgids) }

        override suspend fun byId(id: Long): MessageEntity? = messageDao.byCanonicalId(id)

        override suspend fun canonicalRoomId(bufferId: Long): Long = resolveRoomId(bufferId)

        override suspend fun byMsgid(
            bufferId: Long,
            msgid: String,
        ): MessageEntity? = messageDao.byMsgid(resolveRoomId(bufferId), msgid)

        override fun observeReplyTarget(
            bufferId: Long,
            eventId: Long?,
            msgid: String?,
        ): Flow<MessageEntity?> =
            canonicalRoomIdFlow(bufferId)
                .flatMapLatest { messageDao.observeReplyTarget(it, eventId, msgid) }
                .distinctUntilChanged()

        // Wait for the echo to promote a pending own row's msgid in place. observeMsgid emits the
        // current value immediately (null while pending) and again when the row updates, so first
        // non-null wins; withTimeoutOrNull bounds the wait so a lost echo can't hang the react forever.
        override suspend fun awaitMsgid(
            id: Long,
            timeoutMs: Long,
        ): String? =
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                messageDao.observeCanonicalMsgid(id).firstOrNull { it != null }
            }

        override suspend fun countNewerThan(
            bufferId: Long,
            serverTime: Long,
            id: Long,
            visibility: MessageVisibilitySpec,
        ): Int {
            val context = resolvePagingContext(bufferId)
            val timelineOrder = messageDao.byCanonicalId(id)?.timelineOrder ?: id
            return messageDao.rawCount(
                countTimelineNewerQuery(
                    context.roomId,
                    serverTime,
                    id,
                    timelineOrder,
                    visibility,
                    context.identityRules,
                ),
            )
        }

        override suspend fun deleteMessage(id: Long) {
            messageDao.deleteFailedWithAnchorFallback(id)?.let { bufferDao.refreshMonitorActivity(it) }
        }

        // Observe the room's stored gaps and resolve both edges against the local store, then project
        // them through the seam role and clamp them into the coordinate space of the list [visibility]
        // actually presents (see [timelineSeams]).
        //
        // Derived from pagingContextFlow so the clamp runs the SAME predicate as the PagingSource, down
        // to the network's identity rules — a clamp computed against a row the Pager hides would land
        // the seam back above every presented row, which is the defect this exists to close. That flow
        // is distinct-until-changed on (roomId, identityRules), so an unrelated room field changing
        // underneath still does not re-emit or re-subscribe anything here.
        override fun observeTimelineSeams(
            bufferId: Long,
            visibility: MessageVisibilitySpec,
        ): Flow<List<TimelineSeam>> =
            pagingContextFlow(bufferId)
                .flatMapLatest { context ->
                    historyGapDao.observeForRoom(context.roomId).flatMapLatest { gaps ->
                        if (gaps.isEmpty()) {
                            // No gap, no clamp to compute: the overwhelmingly common room never observes
                            // the messages table for this at all.
                            flowOf(emptyList())
                        } else {
                            newestPresentedAnchor(context, visibility).map { newestPresented ->
                                timelineSeams(gapAnchors.resolve(context.roomId, gaps), newestPresented)
                            }
                        }
                    }
                }.distinctUntilChanged()

        /** The presented list's ceiling, re-read whenever a write could have moved it. */
        private fun newestPresentedAnchor(
            context: PagingContext,
            visibility: MessageVisibilitySpec,
        ): Flow<TimelineAnchor?> =
            messageDao
                .observeRawMessage(
                    newestPresentedMessageQuery(context.roomId, visibility, context.identityRules),
                ).map { row -> row?.let { TimelineAnchor(it.serverTime, it.id, it.timelineOrder) } }
                .distinctUntilChanged()

        private fun canonicalRoomIdFlow(bufferId: Long): Flow<Long> =
            bufferDao
                .observe(bufferId)
                .map { it?.id ?: bufferId }
                .distinctUntilChanged()

        private fun pagingContextFlow(bufferId: Long): Flow<PagingContext> =
            bufferDao
                .observe(bufferId)
                .flatMapLatest { room ->
                    if (room == null) {
                        flowOf(PagingContext(bufferId, IrcIdentityRules()))
                    } else {
                        networkIdentityDao.observe(room.networkId).map { identity ->
                            PagingContext(room.id, identity?.identityRules ?: IrcIdentityRules(), room.networkId)
                        }
                    }
                }.distinctUntilChanged()

        internal suspend fun resolvePagingContext(bufferId: Long): PagingContext = withContext(ioDispatcher) { pagingContextNow(bufferId) }

        /** Blocking, for a caller already on IO; see [resolveParkedIndex] for why chat-open reads avoid Room's executors. */
        internal fun pagingContextNow(bufferId: Long): PagingContext {
            val room =
                bufferDao.canonicalNow(bufferId)
                    ?: return PagingContext(bufferId, IrcIdentityRules())
            val identityRules =
                networkIdentityDao.byNetworkNow(room.networkId)?.identityRules
                    ?: IrcIdentityRules()
            return PagingContext(room.id, identityRules, room.networkId)
        }

        private suspend fun resolveRoomId(bufferId: Long): Long = bufferDao.canonicalId(bufferId) ?: bufferId

        internal data class PagingContext(
            val roomId: Long,
            val identityRules: IrcIdentityRules,
            val networkId: Long? = null,
        )
    }

/** Reuses the existing query's argument order/types without taking ownership of Room's statement. */
private class PagingStatementBindings(
    private val statement: SQLiteStatement,
) : SupportSQLiteProgram {
    override fun bindNull(index: Int) = statement.bindNull(index)

    override fun bindLong(
        index: Int,
        value: Long,
    ) = statement.bindLong(index, value)

    override fun bindDouble(
        index: Int,
        value: Double,
    ) = statement.bindDouble(index, value)

    override fun bindString(
        index: Int,
        value: String,
    ) = statement.bindText(index, value)

    override fun bindBlob(
        index: Int,
        value: ByteArray,
    ) = statement.bindBlob(index, value)

    override fun clearBindings() {
        error("Paging bindings must not clear Room-owned parameters")
    }

    override fun close() {
        error("Room owns the paging statement")
    }
}

internal data class ViewportRefreshWindow(
    val anchorId: Long,
    val rowsBeforeAnchor: Int,
    val rowCount: Int,
)

// Room owns pages/counts; parked refreshes preserve the already-loaded bounded window.
@OptIn(ExperimentalPagingApi::class)
internal class ViewportPagingSource(
    initialRoom: PagingSource<Int, MessageEntity>,
    private val viewport: StateFlow<ViewportRefreshAnchor?>,
    private val invalidationTracker: InvalidationTracker,
    private val bufferId: Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cacheEntry: ChatPageCache.Entry? = null,
    private val refreshWindow: AtomicReference<ViewportRefreshWindow?>? = null,
    private val freshRoom: (() -> PagingSource<Int, MessageEntity>)? = null,
    private val resolveParkedIndex: suspend (Long) -> Int?,
) : PagingSource<Int, MessageEntity>() {
    @Volatile
    private var room = initialRoom

    // ponytail: remember loaded offsets for this generation; Room owns the actual rows and counts.
    private val loadedOffsets = HashMap<Long, Int>()
    private val observing = AtomicBoolean(false)

    // Room reports commits per table, but sync commits to other rooms faster than a page can load and
    // reach the screen. A retained source asks its room-version counters instead: the bracket covers
    // an in-flight load, and a recheck refreshes only if this room really moved.
    private val loadLock = Any()
    private var loadsInFlight = 0
    private var changedDuringLoad = false
    private val observer =
        object : InvalidationTracker.Observer("messages", "network_ignores") {
            override fun onInvalidated(tables: Set<String>) {
                // Rule changes affect the projection without incrementing Room's per-room event counter.
                if ("network_ignores" in tables) {
                    invalidate()
                    return
                }
                val deferred =
                    synchronized(loadLock) {
                        if (cacheEntry != null && loadsInFlight > 0) {
                            changedDuringLoad = true
                            true
                        } else {
                            false
                        }
                    }
                when {
                    deferred -> Unit
                    cacheEntry == null -> invalidate()
                    else -> cacheEntry.recheckVersion(this@ViewportPagingSource)
                }
            }
        }

    init {
        watchRoom(initialRoom)
        registerInvalidatedCallback {
            AutoFollowTrace.record("paging_invalidated", bufferId)
            room.invalidate()
        }
    }

    private fun watchRoom(source: PagingSource<Int, MessageEntity>) {
        source.registerInvalidatedCallback {
            if (invalid) return@registerInvalidatedCallback
            when {
                // Room's source invalidates itself for any messages commit and cannot recover, so a
                // retained generation swaps it at the next load instead of losing its pages.
                cacheEntry != null && freshRoom != null -> {
                    cacheEntry.recheckVersion(this)
                }

                else -> {
                    invalidate()
                }
            }
        }
    }

    /** Next load's Room source: the current one, or a new one if an unrelated commit tripped it. */
    private fun currentRoom(): PagingSource<Int, MessageEntity> {
        val factory = freshRoom
        if (room.invalid && factory != null && !invalid) {
            room = factory().also(::watchRoom)
            if (invalid) room.invalidate()
        }
        return room
    }

    override val jumpingSupported: Boolean get() = room.jumpingSupported

    // Parked refresh resolves its current Room position in load, after intervening inserts.
    override fun getRefreshKey(state: PagingState<Int, MessageEntity>): Int? {
        val anchor = viewport.value
        if (refreshWindow != null) {
            var rowCount = 0
            var anchorOffset: Int? = null
            if (anchor is ViewportRefreshAnchor.Parked) {
                for (page in state.pages) {
                    if (anchorOffset == null) {
                        val offset = page.data.indexOfFirst { it.id == anchor.id }
                        if (offset >= 0) anchorOffset = rowCount + offset
                    }
                    rowCount += page.data.size
                }
            }
            refreshWindow.set(
                if (anchor is ViewportRefreshAnchor.Parked && anchorOffset != null) {
                    ViewportRefreshWindow(anchor.id, anchorOffset, rowCount)
                } else {
                    null
                },
            )
        }
        return if (anchor != null) 0 else room.getRefreshKey(state)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MessageEntity> {
        cacheEntry?.beginLoad()
        synchronized(loadLock) { loadsInFlight++ }
        try {
            // Room keeps its own read transaction; the short writer checks bracket the whole load.
            val result =
                withContext(ioDispatcher) {
                    try {
                        val before = cacheEntry?.readVersion(this@ViewportPagingSource)
                        if (before != null && cacheEntry.acceptsVersion(this@ViewportPagingSource, before) == false) {
                            invalidate()
                            return@withContext LoadResult.Invalid()
                        }
                        val result = loadPage(params)
                        if (result is LoadResult.Error && result.throwable is RevokedChatPageQuery) {
                            invalidate()
                            return@withContext LoadResult.Invalid()
                        }
                        if (result is LoadResult.Page && cacheEntry != null) {
                            val after = cacheEntry.readVersion(this@ViewportPagingSource)
                            if (!cacheEntry.loaded(this@ViewportPagingSource, params is LoadParams.Refresh, result, checkNotNull(before), after)) {
                                AutoFollowTrace.record("paging_load_rejected", bufferId) { "version_changed=${before != after}" }
                                invalidate()
                                return@withContext LoadResult.Invalid()
                            }
                        }
                        if (result is LoadResult.Error && params is LoadParams.Refresh) cacheEntry?.failed(this@ViewportPagingSource)
                        result
                    } catch (_: RevokedChatPageQuery) {
                        invalidate()
                        LoadResult.Invalid()
                    }
                }
            // An invalidation can arrive while the IO result waits to resume on its caller.
            return if (result is LoadResult.Page && invalid) LoadResult.Invalid() else result
        } finally {
            cacheEntry?.endLoad()
            // Finish cache accounting before the last concurrent load drains the notification.
            val recheck =
                synchronized(loadLock) {
                    loadsInFlight--
                    if (loadsInFlight == 0 && changedDuringLoad) {
                        changedDuringLoad = false
                        true
                    } else {
                        false
                    }
                }
            // A commit between the closing version read and here was not seen by the bracket.
            if (recheck) cacheEntry?.recheckVersion(this)
        }
    }

    private suspend fun loadPage(params: LoadParams<Int>): LoadResult<Int, MessageEntity> {
        AutoFollowTrace.record("paging_load_start", bufferId) {
            val type =
                when (params) {
                    is LoadParams.Refresh -> "refresh"
                    is LoadParams.Prepend -> "prepend"
                    is LoadParams.Append -> "append"
                }
            "type=$type key=${params.key} loadSize=${params.loadSize}"
        }
        // Room 2.8.5 drops invalidations until its first load returns to the caller. An echo can
        // commit after SQL finishes but before that handoff; observe it before any page is read.
        if (!observing.get()) {
            AutoFollowTrace.record("paging_observer_wait_start", bufferId) { "key=${params.key} loadSize=${params.loadSize}" }
            withContext(ioDispatcher) {
                if (observing.compareAndSet(false, true)) {
                    AutoFollowTrace.record("paging_observer_register_start", bufferId) { "key=${params.key}" }
                    invalidationTracker.addObserver(observer)
                    // Registration cleans up even if Room invalidated us while adding the observer.
                    registerInvalidatedCallback { invalidationTracker.removeObserver(observer) }
                    AutoFollowTrace.record("paging_observer_register_end", bufferId) { "key=${params.key}" }
                }
            }
            AutoFollowTrace.record("paging_observer_wait_end", bufferId) { "key=${params.key} loadSize=${params.loadSize}" }
        }
        val adoptedKey = if (params is LoadParams.Refresh) cacheEntry?.takeRefreshKey() else null
        val roomParams =
            if (params is LoadParams.Refresh && adoptedKey != null) {
                refreshWindow?.set(null)
                LoadParams.Refresh(adoptedKey, params.loadSize, params.placeholdersEnabled)
            } else if (params !is LoadParams.Refresh || (params.key != null && params.key != 0)) {
                if (params is LoadParams.Refresh) refreshWindow?.set(null)
                params
            } else {
                // ponytail: viewport invalidations use key zero; preserve explicit nonzero jumps/entries.
                var loadSize = params.loadSize
                val key =
                    when (val anchor = viewport.value) {
                        ViewportRefreshAnchor.Newest -> {
                            refreshWindow?.set(null)
                            0
                        }

                        is ViewportRefreshAnchor.Parked -> {
                            resolveParkedIndex(anchor.id)?.let { index ->
                                val entryKey = entryAnchorPagingKey(index)
                                val prior = refreshWindow?.get()?.takeIf { it.anchorId == anchor.id }
                                if (prior != null) {
                                    // Reuse only rows Paging already held, not a larger guessed margin.
                                    loadSize = maxOf(loadSize, prior.rowCount)
                                    // Near-newest parked rows still belong to the initial newest window.
                                    if (entryKey == null) 0 else (index - prior.rowsBeforeAnchor).coerceAtLeast(0)
                                } else {
                                    entryKey ?: 0
                                }
                            }
                        }

                        null -> {
                            null
                        }
                    } ?: params.key
                LoadParams.Refresh(key, loadSize, params.placeholdersEnabled)
            }
        AutoFollowTrace.record("paging_room_load_start", bufferId) {
            val type =
                when (roomParams) {
                    is LoadParams.Refresh -> "refresh"
                    is LoadParams.Prepend -> "prepend"
                    is LoadParams.Append -> "append"
                }
            "type=$type key=${roomParams.key} loadSize=${roomParams.loadSize} requestedKey=${params.key}"
        }
        var result =
            if (roomParams is LoadParams.Refresh && roomParams.key == 0 && adoptedKey == null) {
                loadCompactNewest(roomParams) ?: currentRoom().load(roomParams)
            } else {
                currentRoom().load(roomParams)
            }
        // A commit elsewhere can trip Room's source mid-load. The bracket still decides for this room,
        // and a fresh source's first load cannot be tripped, so one retry is enough.
        if (result is LoadResult.Invalid && freshRoom != null && !invalid) result = currentRoom().load(roomParams)
        AutoFollowTrace.record("paging_room_load_result", bufferId) {
            when (result) {
                is LoadResult.Page -> {
                    "key=${roomParams.key} result=page loaded=${result.data.size} before=${result.itemsBefore} after=${result.itemsAfter}"
                }

                is LoadResult.Error -> {
                    "key=${roomParams.key} result=error"
                }

                is LoadResult.Invalid -> {
                    "key=${roomParams.key} result=invalid"
                }
            }
        }
        synchronized(loadedOffsets) {
            if (invalid) {
                AutoFollowTrace.record("paging_load_result", bufferId) { "key=${params.key} result=invalid reason=invalidated" }
                return LoadResult.Invalid()
            }
            // Unknown counts have no absolute offsets; the production Pager always enables placeholders.
            if (result is LoadResult.Page && result.itemsBefore != LoadResult.Page.COUNT_UNDEFINED) {
                result.data.forEachIndexed { offset, message ->
                    val position = result.itemsBefore + offset
                    val previous = loadedOffsets.put(message.id, position)
                    if (previous != null && previous != position) {
                        invalidate()
                        AutoFollowTrace.record("paging_load_result", bufferId) { "key=${params.key} result=invalid reason=offset_overlap" }
                        return LoadResult.Invalid()
                    }
                }
            }
        }
        AutoFollowTrace.record("paging_load_result", bufferId) {
            when (result) {
                is LoadResult.Page -> {
                    "key=${params.key} result=page loaded=${result.data.size} before=${result.itemsBefore} after=${result.itemsAfter}"
                }

                is LoadResult.Error -> {
                    "key=${params.key} result=error"
                }

                is LoadResult.Invalid -> {
                    "key=${params.key} result=invalid"
                }
            }
        }
        return result
    }

    private fun MessageEntity.isMetadataOnlyConfirmation(fresh: MessageEntity): Boolean {
        if (id != fresh.id || kind != MessageKind.PRIVMSG || !isSelf || failed ||
            pendingLabel.isNullOrEmpty() || msgid != null || fresh.msgid.isNullOrEmpty() || fresh.pendingLabel != null ||
            serverTime != fresh.serverTime || (notificationEligibilityResolved && !fresh.notificationEligibilityResolved)
        ) {
            return false
        }
        val sameAuthority = serverTimeAuthoritative == fresh.serverTimeAuthoritative && timeProvenance == fresh.timeProvenance
        val gainsAuthority =
            !serverTimeAuthoritative && timeProvenance == TimeProvenance.LOCAL_CLOCK &&
                fresh.serverTimeAuthoritative && fresh.timeProvenance == TimeProvenance.SERVER_TAG
        return (sameAuthority || gainsAuthority) &&
            copy(
                msgid = fresh.msgid,
                pendingLabel = null,
                composerDelivery = null,
                composerDeadline = null,
                composerDestination = null,
                composerMembershipCycle = null,
                composerOriginal = null,
                serverTimeAuthoritative = fresh.serverTimeAuthoritative,
                timeProvenance = fresh.timeProvenance,
                notificationEligibilityResolved = fresh.notificationEligibilityResolved,
            ) == fresh
    }

    private fun traceCompactRefresh(reason: String) {
        AutoFollowTrace.record("paging_compact_refresh", bufferId) { "reason=$reason" }
        if (BuildConfig.BUILD_TYPE == "benchmark" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Trace.isEnabled()) {
            Trace.beginSection("motd compact $reason")
            Trace.endSection()
        }
    }

    private suspend fun loadCompactNewest(params: LoadParams.Refresh<Int>): LoadResult<Int, MessageEntity>? {
        fun fallback(reason: String): Nothing? {
            traceCompactRefresh(reason)
            return null
        }

        val entry = cacheEntry ?: return null
        val spec = entry.key.spec
        if (spec.hasFools) return fallback("visibility")
        val coverage = entry.compactNewestViewport() ?: return fallback("unmeasured")
        val pageSize = MESSAGE_PAGING_CONFIG.pageSize
        val prefetch = MESSAGE_PAGING_CONFIG.prefetchDistance

        fun terminatorFor(viewport: ChatPageCache.NewestViewport): Int? {
            var terminator = viewport.olderNeighborIndex
            if (terminator + prefetch >= pageSize || viewport.items.placeholdersBefore != 0) return fallback("coverage")
            val rows = viewport.items.items
            while (terminator < pageSize && rows.getOrNull(terminator)?.kind != MessageKind.PRIVMSG) terminator++
            return if (terminator == pageSize) fallback("terminator") else terminator
        }

        if (params.loadSize <= pageSize || coverage.items.size <= pageSize) return fallback("small")
        val initialTerminator = terminatorFor(coverage) ?: return null
        traceCompactRefresh("select")
        val candidate = currentRoom().load(LoadParams.Refresh(0, pageSize, params.placeholdersEnabled))
        if (candidate !is LoadResult.Page) return candidate
        if (candidate.itemsBefore != 0) return fallback("offset")
        val latest = entry.compactNewestViewport() ?: return fallback("revoked")
        val remeasured = latest !== coverage
        if (remeasured && (latest.leaseId != coverage.leaseId || latest.items !== coverage.items)) return fallback("replaced")
        val terminator = if (remeasured) terminatorFor(latest) ?: return null else initialTerminator
        var confirmed = false
        if (candidate.itemsAfter != 0) {
            val oldRows = latest.items.items
            val older = latest.olderNeighborIndex
            val newestId = oldRows.first().id
            val shift = candidate.data.indexOfFirst { it.id == newestId }
            if (shift < 0) return fallback("head")
            if (shift + older + prefetch >= candidate.data.size || shift + terminator >= candidate.data.size) return fallback("shift")
            if ((0 until shift).any { candidate.data[it].kind != MessageKind.PRIVMSG }) return fallback("insert_kind")
            for (index in 0..terminator) {
                val old = oldRows[index]
                val fresh = candidate.data[index + shift]
                if (old == fresh) continue
                if (confirmed || shift != 0 || candidate.itemsAfter + candidate.data.size != latest.items.size ||
                    !old.isMetadataOnlyConfirmation(fresh)
                ) {
                    return fallback(
                        if (old.id == fresh.id && old.pendingLabel != null && fresh.pendingLabel == null && old.serverTime != fresh.serverTime) {
                            "retimed"
                        } else {
                            "changed"
                        },
                    )
                }
                confirmed = true
            }
        }
        if (entry.compactNewestViewport() !== latest) return fallback("changed_again")
        traceCompactRefresh(
            when {
                confirmed -> "confirmed"
                remeasured -> "remeasured_hit"
                else -> "hit"
            },
        )
        return candidate
    }
}

internal val MESSAGE_PAGING_CONFIG =
    PagingConfig(
        pageSize = 50,
        prefetchDistance = 25,
        enablePlaceholders = true,
        initialLoadSize = 600,
        maxSize = 1_500,
        jumpThreshold = 250,
    )

/**
 * Pager initial key for an open-at-first-unread entry anchored at timeline offset [index].
 *
 * Room's paging source treats a refresh key as the load's START offset (end-clamping it only when
 * the key sits within `initialLoadSize` of the window end), so keying the Pager at the anchor
 * itself would materialize the anchor plus OLDER rows only — every newer row below it in the
 * reversed viewport would stay a placeholder until later prepend hints, which a regenerating
 * bounded window can starve. Shift the key back by `initialLoadSize - pageSize` so the first load
 * covers the anchor, a full viewport of newer rows below it, and one page of older rows above.
 * Anchors inside the selected newest load return null: the plain newest-first refresh already
 * materializes them, keeping first-open backfill behavior untouched.
 */
internal fun entryAnchorPagingKey(index: Int): Int? {
    if (index < MESSAGE_PAGING_CONFIG.initialLoadSize) return null
    return (index - (MESSAGE_PAGING_CONFIG.initialLoadSize - MESSAGE_PAGING_CONFIG.pageSize)).coerceAtLeast(0)
}
