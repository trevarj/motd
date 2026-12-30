package io.github.trevarj.motd.data.visibility

import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.trevarj.motd.data.db.ChatListRow
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.RetainedGalleryRow
import io.github.trevarj.motd.data.db.RoomEntity
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.identityRules
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class VisibleMessageAnchor(
    val id: Long,
    val msgid: String?,
    val serverTime: Long,
    val timelineOrder: Long = id,
)

/** Policy-backed targeted reads sharing the Room paging predicate. */
@Singleton
class MessageVisibilityReader
    @Inject
    constructor(
        private val db: MotdDatabase,
    ) {
        suspend fun effectiveLocalReadAnchor(buffer: RoomEntity): TimelineAnchor? {
            val local =
                buffer.localReadAnchorTime?.let { serverTime ->
                    val eventId = buffer.localReadAnchorEventId ?: 0L
                    val canonicalId = resolveCanonicalEventId(eventId)
                    val order = db.canonicalTimelineDao().eventById(canonicalId)?.timelineOrder ?: eventId
                    TimelineAnchor(serverTime, eventId, order)
                }
            val mute =
                buffer.localUnreadFloorTime?.let { serverTime ->
                    TimelineAnchor(serverTime, Long.MAX_VALUE, Long.MAX_VALUE)
                }
            return listOfNotNull(local, mute).maxOrNull()
        }

        fun observeLatestRawAnchor(bufferId: Long): Flow<TimelineAnchor?> =
            db.invalidationTracker
                .createFlow(
                    "messages",
                    "buffers",
                    emitInitialState = true,
                ).map { latestRawAnchor(bufferId) }
                .distinctUntilChanged()

        /** Emits only when event-id coalescence may require a live viewport re-anchor. */
        fun observeEventRedirects(): Flow<Unit> =
            db.invalidationTracker
                .createFlow(
                    "event_redirects",
                    emitInitialState = false,
                ).map { _: Set<String> -> }

        internal fun observeRetainedConversationLinkChanges(): Flow<Unit> =
            db.invalidationTracker
                .createFlow("messages", "buffers", "event_redirects", "dcc_transfers", emitInitialState = true)
                .map { _: Set<String> -> }

        /** Local candidates only; the caller applies body visibility before extracting links. */
        internal suspend fun retainedConversationLinkRows(
            bufferId: Long,
            before: TimelineAnchor?,
            limit: Int,
        ): List<RetainedGalleryRow> = if (limit <= 0) emptyList() else retainedConversationLinkRows(bufferId, before, "<", limit)

        /** Refresh possible URL bodies only, within the range the user has already paged through. */
        internal suspend fun retainedConversationLinkWindow(
            bufferId: Long,
            through: TimelineAnchor,
        ): List<RetainedGalleryRow> = retainedConversationLinkRows(bufferId, through, ">=", -1, possibleUrlsOnly = true)

        private suspend fun retainedConversationLinkRows(
            bufferId: Long,
            anchor: TimelineAnchor?,
            operator: String,
            limit: Int,
            possibleUrlsOnly: Boolean = false,
        ): List<RetainedGalleryRow> {
            val seek = if (anchor == null) "" else "AND (m.serverTime, m.timelineOrder, m.id) $operator (?, ?, ?) "
            // URI tokens require ':' even if IRC formatting later splits the visible token.
            val possibleUrls = if (possibleUrlsOnly) "AND (m.kind = 'DCC_TRANSFER' OR instr(COALESCE(m.ircFormattedText, m.text), ':') > 0) " else ""
            val args =
                if (anchor == null) {
                    arrayOf<Any>(bufferId, limit)
                } else {
                    arrayOf<Any>(bufferId, anchor.serverTime, anchor.timelineOrder, anchor.eventId, limit)
                }
            return db.messageDao().retainedGalleryRows(
                SimpleSQLiteQuery(
                    "SELECT m.*, CASE WHEN m.kind = 'DCC_TRANSFER' THEN " +
                        "(SELECT t.displayFilename FROM dcc_transfers t WHERE t.timelineEventId = m.id ORDER BY t.id LIMIT 1) END AS displayFilename " +
                        "FROM buffers requested " +
                        "JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id) " +
                        "JOIN messages m ON m.bufferId = canonical.id " +
                        "WHERE requested.id = ? AND canonical.type IN ('CHANNEL', 'QUERY') " +
                        "AND canonical.redirectToRoomId IS NULL AND canonical.pendingCloseAt IS NULL " +
                        "AND (m.kind IN ($CONVERSATION_KIND_SQL) OR displayFilename IS NOT NULL) " +
                        "AND NOT EXISTS (SELECT 1 FROM event_redirects WHERE losingEventId = m.id) " +
                        seek +
                        possibleUrls +
                        "ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT ?",
                    args,
                ),
            )
        }

        internal suspend fun firstRetainedConversationOnDay(
            roomId: Long,
            start: Long,
            end: Long,
            spec: MessageVisibilitySpec,
            rules: IrcIdentityRules,
        ): MessageEntity? =
            queryMessage(
                where =
                    "m.serverTime >= ? AND m.serverTime < ? AND m.kind IN ($CONVERSATION_KIND_SQL) " +
                        "AND NOT EXISTS (SELECT 1 FROM event_redirects WHERE losingEventId = m.id) " +
                        "AND EXISTS (SELECT 1 FROM buffers b WHERE b.id = m.bufferId AND b.type IN ('CHANNEL','QUERY') AND b.redirectToRoomId IS NULL AND b.pendingCloseAt IS NULL)",
                args = listOf(start, end),
                bufferId = roomId,
                visibility = MessageVisibilitySql(spec, rules).readableConversationBody(),
                order = "m.serverTime, m.timelineOrder, m.id",
            )

        suspend fun latestRawAnchor(bufferId: Long): TimelineAnchor? =
            db.messageDao().newestMessage(canonicalRoomId(bufferId))?.let {
                TimelineAnchor(it.serverTime, it.id, it.timelineOrder)
            }

        suspend fun countTimelineNewer(
            bufferId: Long,
            serverTime: Long,
            id: Long,
            spec: MessageVisibilitySpec,
        ): Int {
            val canonicalId = resolveCanonicalEventId(id)
            val timelineOrder = db.canonicalTimelineDao().eventById(canonicalId)?.timelineOrder ?: id
            return countTimelineNewer(
                bufferId,
                TimelineAnchor(serverTime, id, timelineOrder),
                spec,
            )
        }

        suspend fun countTimelineNewer(
            bufferId: Long,
            anchor: TimelineAnchor,
            spec: MessageVisibilitySpec,
        ): Int {
            val context = visibilityContext(bufferId)
            return db.messageDao().rawCount(
                countTimelineNewerQuery(
                    context.roomId,
                    anchor.serverTime,
                    anchor.eventId,
                    anchor.timelineOrder,
                    spec,
                    context.identityRules,
                ),
            )
        }

        suspend fun countVisibleUnreadInTimelinePrefix(
            bufferId: Long,
            beforeIndex: Int,
            after: TimelineAnchor,
            maxCount: Int,
            spec: MessageVisibilitySpec,
        ): Int {
            if (beforeIndex <= 0 || maxCount <= 0) return 0
            val context = visibilityContext(bufferId)
            return db.messageDao().rawCount(
                countVisibleUnreadInTimelinePrefixQuery(
                    context.roomId,
                    beforeIndex,
                    after,
                    maxCount,
                    spec,
                    context.identityRules,
                ),
            )
        }

        suspend fun firstVisibleUnreadAnchor(
            bufferId: Long,
            after: TimelineAnchor,
            spec: MessageVisibilitySpec,
        ): TimelineAnchor? {
            val context = visibilityContext(bufferId)
            return db
                .messageDao()
                .rawMessage(
                    firstVisibleUnreadQuery(context.roomId, after, spec, context.identityRules),
                )?.let { TimelineAnchor(it.serverTime, it.id, it.timelineOrder) }
        }

        /**
         * Lazy-list index of the nearest unread nick mention strictly below the viewport (the oldest
         * unread mention within the newest [beforeIndex] visible-timeline rows), or null if none.
         * Mirrors [countVisibleUnreadInTimelinePrefix] so the FAB can resolve a jump target with one
         * cheap DB read instead of scanning paged items during a fling.
         */
        suspend fun nearestUnreadMentionBelowIndex(
            bufferId: Long,
            beforeIndex: Int,
            after: TimelineAnchor,
            spec: MessageVisibilitySpec,
        ): Int? {
            if (beforeIndex <= 0) return null
            val target =
                nearestUnreadMentionBelow(
                    bufferId,
                    beforeIndex,
                    after,
                    spec,
                ) ?: return null
            return countTimelineNewer(bufferId, target.serverTime, target.id, spec)
        }

        suspend fun nearestUnreadMentionBelow(
            bufferId: Long,
            beforeIndex: Int,
            after: TimelineAnchor,
            spec: MessageVisibilitySpec,
        ): VisibleMessageAnchor? {
            if (beforeIndex <= 0) return null
            val context = visibilityContext(bufferId)
            return db
                .messageDao()
                .rawMessage(
                    nearestUnreadMentionInPrefixQuery(
                        context.roomId,
                        beforeIndex,
                        after,
                        spec,
                        context.identityRules,
                    ),
                )?.let { VisibleMessageAnchor(it.id, it.msgid, it.serverTime, it.timelineOrder) }
        }

        suspend fun resolveSavedAnchor(
            bufferId: Long,
            msgid: String?,
            serverTime: Long,
            id: Long,
            spec: MessageVisibilitySpec,
        ): VisibleMessageAnchor? {
            val context = visibilityContext(bufferId)
            val visibility = MessageVisibilitySql(spec, context.identityRules)
            val canonicalEventId = resolveCanonicalEventId(id)
            val savedOrder = db.canonicalTimelineDao().eventById(canonicalEventId)?.timelineOrder ?: id
            val exact =
                queryMessage(
                    where =
                        when {
                            msgid != null -> "m.msgid = ?"
                            canonicalEventId != id -> "m.id = ?"
                            else -> "m.serverTime = ? AND m.id = ?"
                        },
                    args =
                        when {
                            msgid != null -> listOf(msgid)
                            canonicalEventId != id -> listOf(canonicalEventId)
                            else -> listOf(serverTime, id)
                        },
                    bufferId = context.roomId,
                    visibility = visibility.anchor(),
                    order = "m.serverTime DESC, m.timelineOrder DESC, m.id DESC",
                )
            if (exact != null) return exact.toAnchor()

            // Prefer the first meaningful row at or behind the old viewport, then the nearest newer
            // row. This avoids surprising forward jumps while history is being read.
            val older =
                queryMessage(
                    where =
                        "m.serverTime < ? OR (m.serverTime = ? AND " +
                            "(m.timelineOrder < ? OR (m.timelineOrder = ? AND m.id < ?)))",
                    args = listOf(serverTime, serverTime, savedOrder, savedOrder, id),
                    bufferId = context.roomId,
                    visibility = visibility.anchor(),
                    order = "m.serverTime DESC, m.timelineOrder DESC, m.id DESC",
                )
            if (older != null) return older.toAnchor()
            return queryMessage(
                where =
                    "m.serverTime > ? OR (m.serverTime = ? AND " +
                        "(m.timelineOrder > ? OR (m.timelineOrder = ? AND m.id > ?)))",
                args = listOf(serverTime, serverTime, savedOrder, savedOrder, id),
                bufferId = context.roomId,
                visibility = visibility.anchor(),
                order = "m.serverTime ASC, m.timelineOrder ASC, m.id ASC",
            )?.toAnchor()
        }

        /** Newest row that can define effective bottom; ignored raw tails remain separately observed. */
        suspend fun latestEffectiveAnchor(
            bufferId: Long,
            spec: MessageVisibilitySpec,
        ): VisibleMessageAnchor? {
            val context = visibilityContext(bufferId)
            return queryMessage(
                where = "1",
                args = emptyList(),
                bufferId = context.roomId,
                visibility = MessageVisibilitySql(spec, context.identityRules).anchor(),
                order = "m.serverTime DESC, m.timelineOrder DESC, m.id DESC",
            )?.toAnchor()
        }

        private suspend fun canonicalRoomId(bufferId: Long): Long = db.bufferDao().canonicalId(bufferId) ?: bufferId

        private suspend fun visibilityContext(bufferId: Long): VisibilityContext {
            val room =
                db.bufferDao().observeById(bufferId)
                    ?: return VisibilityContext(bufferId, IrcIdentityRules())
            val identityRules =
                db.networkIdentityDao().byNetwork(room.networkId)?.identityRules
                    ?: IrcIdentityRules()
            return VisibilityContext(room.id, identityRules)
        }

        suspend fun resolveCanonicalEventId(eventId: Long): Long = db.canonicalTimelineDao().canonicalEventId(eventId)

        /** Entry already resolved the canonical room; reuse list policy without reading other rooms. */
        suspend fun chatListRow(
            roomId: Long,
            spec: MessageVisibilitySpec,
        ): ChatListRow? =
            // A plain read: a Flow would register an observer, and both that and the Flow query's
            // transaction can need the writer, which a history sync holds for seconds.
            resolveChatList(
                withContext(Dispatchers.IO) { db.bufferDao().chatListNow(roomId, showModeChanges = spec.showModeChanges) },
                spec,
            ).singleOrNull()

        /** Replace filtered chat-list state, then re-sort with the same keys as the Room projection. */
        suspend fun resolveChatList(
            rows: List<ChatListRow>,
            spec: MessageVisibilitySpec,
            messagesOnly: Boolean = false,
        ): List<ChatListRow> {
            if ((!spec.hasFools && spec.showRedactedMessages) || rows.isEmpty()) return rows
            val replacements =
                rows
                    .groupBy { row -> IrcIdentityRules.from(row.caseMapping, row.chanTypes) }
                    .values
                    .flatMap { group ->
                        val first = group.first()
                        db.messageDao().rawChatListVisibility(
                            chatListVisibilityQuery(
                                group,
                                spec,
                                IrcIdentityRules.from(first.caseMapping, first.chanTypes),
                                messagesOnly,
                            ),
                        )
                    }.associateBy { it.bufferId }
            val resolved =
                rows.mapNotNull { row ->
                    val replacement = replacements[row.bufferId] ?: return@mapNotNull null
                    row.copy(
                        lastMessageText = replacement.lastMessageText,
                        lastMessageSender = replacement.lastMessageSender,
                        lastMessageTime = replacement.lastMessageTime,
                        unreadCount = replacement.unreadCount,
                        mentionCount = replacement.mentionCount,
                        previewTime = replacement.previewTime,
                    )
                }
            return resolved.sortedWith(
                compareBy<ChatListRow> { it.anchorOrder == null }
                    .thenBy { it.anchorOrder }
                    .thenByDescending { it.pinned }
                    .thenByDescending {
                        val time = if (it.pinned || it.anchorOrder != null) it.lastMessageTime else it.previewTime
                        if (time == null || time == 0L) Long.MIN_VALUE else time
                    }.thenByDescending { it.bufferId },
            )
        }

        private fun chatListVisibilityQuery(
            rows: List<ChatListRow>,
            spec: MessageVisibilitySpec,
            identityRules: IrcIdentityRules,
            messagesOnly: Boolean,
        ): SimpleSQLiteQuery {
            val selectedIds = rows.joinToString(",") { it.bufferId.toString() }
            val visibility = MessageVisibilitySql(spec, identityRules, networkIdExpr = "b.networkId")
            val newestOrder = "ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 1"

            // Keep the activity clock independent of presentation. Seek a replacement only when
            // the newest activity is excluded from this room's preview, as in CHAT_LIST_SQL.
            val needsPreview =
                if (messagesOnly) {
                    "activity.kind NOT IN ($CONVERSATION_KIND_SQL)"
                } else {
                    "activity.kind = 'MODE' AND COALESCE(b.showModeChangesOverride, ${if (spec.showModeChanges) 1 else 0}) = 0"
                }

            fun previewColumn(column: String): String = "CASE WHEN $needsPreview THEN preview.$column ELSE activity.$column END"

            val previewJoin =
                " LEFT JOIN messages preview ON preview.id = CASE WHEN $needsPreview THEN (" +
                    "SELECT m.id FROM messages m WHERE m.bufferId = b.id AND ${visibility.preview(messagesOnly, excludeMode = true)} " +
                    "$newestOrder) END"
            // Android routes only statements that start with SELECT to reader connections; a leading WITH
            // would run on the writer's connection and wait out every history write.
            return SimpleSQLiteQuery(
                "SELECT * FROM (WITH selected AS (" +
                    "SELECT b.*, COALESCE(anchor.timelineOrder, COALESCE(b.localReadAnchorEventId, 0)) " +
                    "AS localReadAnchorOrder FROM buffers b " +
                    "LEFT JOIN messages anchor ON anchor.id = b.localReadAnchorEventId " +
                    "WHERE b.id IN ($selectedIds)) " +
                    "SELECT b.id AS bufferId, ${previewColumn("text")} AS lastMessageText, " +
                    "${previewColumn("sender")} AS lastMessageSender, ${previewColumn("serverTime")} AS previewTime, " +
                    "activity.serverTime AS lastMessageTime, " +
                    cappedChatListCountSql(visibility.visibleUnread(), mentionsOnly = false) + " AS unreadCount, " +
                    cappedChatListCountSql(visibility.mentionAttention("b.type"), mentionsOnly = true) + " AS mentionCount " +
                    "FROM selected b LEFT JOIN messages activity ON activity.id = (" +
                    "SELECT m.id FROM messages m WHERE m.bufferId = b.id AND ${visibility.preview()} " +
                    "$newestOrder)$previewJoin)",
            )
        }

        private fun cappedChatListCountSql(
            visibility: String,
            mentionsOnly: Boolean,
        ): String =
            "(SELECT COUNT(*) FROM (SELECT 1 FROM messages m WHERE m.bufferId = b.id AND (" +
                "m.serverTime > MAX(COALESCE(b.localReadAnchorTime, 0), COALESCE(b.localUnreadFloorTime, 0)) " +
                "OR (m.serverTime = b.localReadAnchorTime AND " +
                "COALESCE(b.localUnreadFloorTime, -9223372036854775808) < b.localReadAnchorTime AND (" +
                "m.timelineOrder > b.localReadAnchorOrder OR " +
                "(m.timelineOrder = b.localReadAnchorOrder AND m.id > COALESCE(b.localReadAnchorEventId, 0))))) " +
                "AND $visibility" + (if (mentionsOnly) " AND m.hasMention = 1" else "") +
                " LIMIT 1000))"

        private suspend fun queryMessage(
            where: String,
            args: List<Any>,
            bufferId: Long,
            visibility: String,
            order: String,
        ): MessageEntity? =
            db.messageDao().rawMessage(
                SimpleSQLiteQuery(
                    "SELECT m.* FROM messages m WHERE m.bufferId = ? AND ($where) " +
                        "AND $visibility ORDER BY $order LIMIT 1",
                    (listOf(bufferId) + args).toTypedArray(),
                ),
            )

        private fun MessageEntity.toAnchor() = VisibleMessageAnchor(id, msgid, serverTime, timelineOrder)

        private data class VisibilityContext(
            val roomId: Long,
            val identityRules: IrcIdentityRules,
        )
    }
