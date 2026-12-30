package io.github.trevarj.motd.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.MapColumn
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.SkipQueryVerification
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import io.github.trevarj.motd.data.prefs.CompactNickBrackets
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.repo.BLOCK_ACCOUNT_PREFIX
import io.github.trevarj.motd.data.repo.BLOCK_NICK_PREFIX
import io.github.trevarj.motd.data.repo.BLOCK_SCOPE_SQL
import io.github.trevarj.motd.data.repo.MESSAGE_NOT_BLOCKED
import io.github.trevarj.motd.data.repo.SUPPRESS_NOTIFICATIONS
import io.github.trevarj.motd.data.repo.SUPPRESS_UNREAD
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.search.SearchContentKind
import kotlinx.coroutines.flow.Flow

internal const val PENDING_CHAT_PLACEMENT_PREFIX = "pending-chat-placement:"
internal const val PENDING_CHAT_WALLPAPER_PREFIX = "pending-chat-wallpaper:"
internal const val CHAT_WALLPAPER_EDIT_PREFIX = "chat-wallpaper-edit"

private const val CHAT_WALLPAPER_ROWS =
    "type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL AND wallpaperOverrideEncoded IS NOT NULL"

private const val ELIGIBLE_LOCAL_CHAT =
    "buffers.type IN ('CHANNEL', 'QUERY') AND buffers.archived = 0 AND buffers.dismissed = 0 AND " +
        "buffers.pendingCloseAt IS NULL AND buffers.redirectToRoomId IS NULL AND trim(buffers.displayName) != '' AND networks.hiddenLocally = 0"

private const val OTHER_LOCAL_CHAT =
    "buffers.id IS NOT (SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :currentRoomId)"

private const val GESTURE_CHAT_COLUMNS =
    "buffers.id AS bufferId, buffers.displayName, networks.name AS networkName, " +
        "draft.roomId IS NOT NULL AS hasDraft, draft.replyToEventId IS NOT NULL AS hasReply"

data class GestureChatRow(
    val requestedId: Long,
    val bufferId: Long,
    val displayName: String,
    val networkName: String,
    val hasDraft: Boolean,
    val hasReply: Boolean,
)

data class QueuedComposerNetwork(
    val networkId: Long,
    val deadline: Long,
)

data class DirectShareRoomRow(
    val id: Long,
    val title: String,
    val network: String,
)

data class WallpaperUseRow(
    val encoded: String,
    val displayName: String?,
    val networkName: String?,
)

internal const val LOCAL_MESSAGE_SEARCH_LIMIT = 200

private const val SEARCH_COLUMNS =
    """SELECT m.*, b.displayName AS bufferDisplayName, n.name AS networkName,
              b.type AS bufferType, b.networkId AS networkId, b.avatarOverrideModel AS avatarOverrideModel,
              ni.caseMapping AS caseMapping, ni.chanTypes AS chanTypes,
              NULL AS activity_reaction_id, NULL AS activity_reaction_at, NULL AS activity_reaction_sender,
              NULL AS activity_reaction_account, NULL AS activity_reaction_emoji"""
private const val SEARCH_PROJECTION = "$SEARCH_COLUMNS FROM messages m"
private const val SEARCH_DCC_NAME =
    "CASE WHEN m.kind = 'DCC_TRANSFER' THEN (SELECT t.displayFilename FROM dcc_transfers t WHERE t.timelineEventId = m.id ORDER BY t.id LIMIT 1) END"
private const val SEARCH_FTS_JOIN = "JOIN messages_fts f ON m.id = f.rowid"
private const val SEARCH_ROOMS =
    """JOIN buffers b ON b.id = m.bufferId
       JOIN networks n ON n.id = b.networkId
       LEFT JOIN network_identity ni ON ni.networkId = b.networkId"""
private const val SEARCH_CANONICAL_BUFFER = "(SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = "
private const val SEARCH_KINDS = "m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION') AND $MESSAGE_NOT_BLOCKED"
private const val SEARCH_TIME_ORDER = "ORDER BY m.serverTime DESC"
private const val SEARCH_ID_LIMIT = "m.id DESC LIMIT $LOCAL_MESSAGE_SEARCH_LIMIT"

internal fun filteredMessageSearchQuery(
    match: String,
    bufferId: Long?,
    room: String?,
    networkNames: Set<String>?,
    senders: List<String>,
    startInclusive: Long? = null,
    endExclusive: Long? = null,
    contentKind: SearchContentKind? = null,
    before: MessageEntity? = null,
): SupportSQLiteQuery {
    val args = ArrayList<Any>()

    fun bind(value: Any): String {
        args += value
        return "?${args.size}"
    }
    val sql =
        buildString {
            val files = contentKind == SearchContentKind.FILES
            if (contentKind == null) {
                appendLine(SEARCH_PROJECTION)
            } else {
                val name = if (files) SEARCH_DCC_NAME else "NULL"
                appendLine("$SEARCH_COLUMNS, $name AS displayFilename FROM messages m")
            }
            if (match.isNotEmpty()) appendLine(SEARCH_FTS_JOIN)
            appendLine(SEARCH_ROOMS)
            if (contentKind == null) {
                append("WHERE $SEARCH_KINDS")
            } else {
                // Cheap necessary condition only. The gallery parser checks actual visible URLs.
                append("WHERE (($SEARCH_KINDS AND instr(COALESCE(m.ircFormattedText, m.text), ':') > 0)")
                if (files) append(" OR displayFilename IS NOT NULL")
                append(") AND b.type IN ('CHANNEL','QUERY') AND b.redirectToRoomId IS NULL AND b.pendingCloseAt IS NULL")
                append(" AND NOT EXISTS (SELECT 1 FROM event_redirects WHERE losingEventId = m.id)")
                if (before != null) {
                    if (bufferId == null) {
                        append(" AND (m.serverTime, m.id) < (${bind(before.serverTime)}, ${bind(before.id)})")
                    } else {
                        append(" AND (m.serverTime, m.timelineOrder, m.id) < (${bind(before.serverTime)}, ${bind(before.timelineOrder)}, ${bind(before.id)})")
                    }
                }
            }
            if (match.isNotEmpty()) append(" AND f.messages_fts MATCH ${bind(match)}")
            if (bufferId != null) {
                val scope = bind(bufferId)
                append(" AND m.bufferId = COALESCE($SEARCH_CANONICAL_BUFFER$scope), $scope)")
            }
            if (bufferId == null || contentKind != null) append(" AND n.hiddenLocally = 0")
            if (startInclusive != null) append(" AND m.serverTime >= ${bind(startInclusive)}")
            if (endExclusive != null) append(" AND m.serverTime < ${bind(endExclusive)}")
            val networkKeys = networkNames?.let { bind(packSearchKeys(it)) }
            if (networkKeys != null) append(" AND ${searchKeyIn(networkKeys, "n.name")}")
            if (room != null) {
                append(" AND m.bufferId IN (${searchRoomIds(bind(room), networkKeys)})")
            }
            if (senders.isNotEmpty()) {
                val unique = senders.toCollection(HashSet())

                fun packed(mapping: IrcCaseMapping): String = bind(packSearchKeys(unique.mapTo(HashSet(), mapping::normalize)))
                val keys =
                    "CASE $SEARCH_CASEMAPPING " +
                        "WHEN 'rfc1459' THEN ${packed(IrcCaseMapping.Rfc1459)} " +
                        "WHEN 'rfc1459-strict' THEN ${packed(IrcCaseMapping.Rfc1459Strict)} " +
                        "ELSE ${packed(IrcCaseMapping.Ascii)} END"
                append(" AND ${searchKeyIn(keys, ircIdentifierSqlFold("m.sender", SEARCH_CASEMAPPING))}")
            }
            appendLine()
            append("$SEARCH_TIME_ORDER, ")
            if (bufferId != null) append("m.timelineOrder DESC, ")
            append(SEARCH_ID_LIMIT)
        }
    return SimpleSQLiteQuery(sql, args.toTypedArray())
}

private const val SEARCH_CASEMAPPING = "COALESCE(ni.caseMapping, 'rfc1459') COLLATE NOCASE"

/** Resolve the qualifier once per network, before reading any candidate messages. */
private fun searchRoomIds(
    room: String,
    networkKeys: String?,
): String {
    val mapping = "COALESCE(ri.caseMapping, 'rfc1459') COLLATE NOCASE"
    val key = ircIdentifierSqlFold(room, mapping)
    val name = ircIdentifierSqlFold("requested.name", mapping)
    val display = ircIdentifierSqlFold("requested.displayName", mapping)
    val alias = ircIdentifierSqlFold("a.value", mapping)
    val networks = if (networkKeys == null) "" else "WHERE ${searchKeyIn(networkKeys, "rn.name")}"
    // Match BufferStore's exact normalized alias before considering historical refolded keys.
    // For equally exact nick aliases, the active verified nick wins over a provisional nick.
    // Without an alias, use the legacy room key (which may redirect) then canonical display.
    return """
        SELECT COALESCE(
            (SELECT canonical.id
             FROM room_aliases a
             JOIN buffers requested ON requested.id = a.roomId
             JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
             LEFT JOIN network_identity ri ON ri.networkId = a.networkId
             WHERE a.networkId = rn.id AND canonical.networkId = rn.id AND $alias = $key
               AND ((canonical.type = 'CHANNEL' AND a.namespace = 'CHANNEL')
                 OR (canonical.type = 'QUERY' AND a.namespace IN ('VERIFIED_NICK', 'PROVISIONAL_NICK'))
                 OR (canonical.type = 'SERVER' AND a.namespace = 'LEGACY_NAME'))
             ORDER BY (a.value = $key) DESC,
                      CASE a.namespace WHEN 'CHANNEL' THEN 0 WHEN 'VERIFIED_NICK' THEN 1
                                       WHEN 'PROVISIONAL_NICK' THEN 2 ELSE 3 END,
                      a.id
             LIMIT 1),
            (SELECT canonical.id
             FROM buffers requested
             JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
             LEFT JOIN network_identity ri ON ri.networkId = requested.networkId
             WHERE requested.networkId = rn.id AND canonical.networkId = rn.id
               AND ((instr(requested.name, char(0)) = 0 AND $name = $key)
                 OR (requested.redirectToRoomId IS NULL AND $display = $key))
             ORDER BY CASE WHEN requested.name = $key THEN 0 WHEN $name = $key THEN 1 ELSE 2 END,
                      canonical.id
             LIMIT 1)
        )
        FROM networks rn
        $networks
        """
}

internal fun ircIdentifierSqlFold(
    value: String,
    mapping: String,
): String {
    val brackets = """replace(replace(replace($value, '[', '{'), ']', '}'), '\', '|')"""
    val mapped =
        "CASE $mapping WHEN 'rfc1459' THEN replace($brackets, '~', '^') " +
            "WHEN 'rfc1459-strict' THEN $brackets ELSE $value END"
    // Android SQLite can use ICU lower(). Only use it on ASCII, pre-folding Turkish-sensitive I.
    // For mixed identifiers replace ASCII letters explicitly without changing other code points.
    return """
        CASE
            WHEN length($value) = length(CAST($value AS BLOB)) THEN lower(replace($mapped, 'I', 'i'))
            WHEN $value NOT GLOB '*[A-Z]*' THEN $mapped
            ELSE (
                WITH RECURSIVE ascii_fold(letter, folded) AS (
                    SELECT 65, $mapped
                    UNION ALL
                    SELECT letter + 1, replace(folded, char(letter), char(letter + 32))
                    FROM ascii_fold WHERE letter <= 90
                )
                SELECT folded FROM ascii_fold WHERE letter = 91
            )
        END
        """
}

// Hex has no commas, so membership is exact and each set uses one bind even for huge sender lists.
// Avoid JSON1: not all supported Android SQLite versions include it.
private fun packSearchKeys(keys: Set<String>): String =
    keys.joinToString(separator = ",", prefix = ",", postfix = ",") {
        it.encodeToByteArray().toHexString(HexFormat.UpperCase)
    }

private fun searchKeyIn(
    packedKeys: String,
    value: String,
): String = "instr($packedKeys, ',' || hex($value) || ',') > 0"

private const val BOUNCER_CHILD_ID =
    """SELECT child.id FROM networks child
       JOIN networks root ON root.id = child.parentId
       WHERE child.parentId = :rootId AND child.bouncerNetId = :netId
         AND root.role = 'BOUNCER_ROOT' AND child.role = 'BOUNCER_CHILD'
       ORDER BY child.id LIMIT 1"""

// Room is the authoritative boundary for fixed persistence queries. Prefer typed entity or
// projection methods here; keep raw SQL at callers only when predicates are genuinely dynamic.

@Dao
interface NetworkDao {
    // `ordering` is the user's manual drawer order (see NetworkDao.applyOrder). `id` is only a
    // tiebreak for rows that have not been ranked yet — a merge import can reuse a position — so the
    // list is never at the mercy of SQLite's arbitrary resolution of an all-ties sort.
    @Query("SELECT * FROM networks ORDER BY ordering, id")
    fun observeAll(): Flow<List<NetworkEntity>>

    @Query("SELECT * FROM networks WHERE hiddenLocally = 0 ORDER BY ordering, id")
    fun observeVisible(): Flow<List<NetworkEntity>>

    @Query("SELECT DISTINCT name FROM networks")
    suspend fun names(): List<String>

    @Query("SELECT * FROM networks WHERE id = :id")
    fun observeById(id: Long): Flow<NetworkEntity?>

    @Query("SELECT * FROM networks WHERE autoConnect = 1 AND hiddenLocally = 0")
    suspend fun connectable(): List<NetworkEntity>

    @Query("SELECT * FROM networks WHERE id = :id")
    suspend fun byId(id: Long): NetworkEntity?

    @Insert
    suspend fun insert(n: NetworkEntity): Long

    @Update
    suspend fun update(n: NetworkEntity)

    @Query("SELECT COALESCE(MAX(ordering), -1) FROM networks")
    suspend fun maxOrdering(): Int

    @Query("SELECT id FROM networks ORDER BY ordering, id")
    suspend fun idsInOrder(): List<Long>

    @Query("UPDATE networks SET serverIconUrl = :url WHERE id = :id")
    suspend fun setServerIconUrl(
        id: Long,
        url: String?,
    )

    @Query("SELECT routePrivateNoticesToServer FROM networks WHERE id = :id")
    suspend fun routePrivateNoticesToServer(id: Long): Boolean?

    @Query(
        """UPDATE networks SET
           autoRegainPreferredNick = COALESCE(:autoRegainPreferredNick, autoRegainPreferredNick),
           routePrivateNoticesToServer = COALESCE(:routePrivateNoticesToServer, routePrivateNoticesToServer)
           WHERE id = :id""",
    )
    suspend fun updateNetworkFlags(
        id: Long,
        autoRegainPreferredNick: Boolean?,
        routePrivateNoticesToServer: Boolean?,
    )

    @Query("UPDATE networks SET hiddenLocally = :hidden WHERE id = :id AND role = 'BOUNCER_CHILD'")
    suspend fun setBouncerChildHidden(
        id: Long,
        hidden: Boolean,
    )

    @Query("UPDATE networks SET ordering = :ordering WHERE id = :id")
    suspend fun setOrdering(
        id: Long,
        ordering: Int,
    )

    @Transaction
    suspend fun updateNetworkSettings(n: NetworkEntity) {
        val stored = byId(n.id) ?: return
        update(
            n.copy(
                ordering = stored.ordering,
                serverIconUrl = stored.serverIconUrl,
                bouncerNetworkName = stored.bouncerNetworkName,
                hiddenLocally = stored.hiddenLocally,
            ),
        )
    }

    /**
     * Insert [n] at the end of the manual order. New networks must land somewhere deterministic;
     * keeping the entity default (0) would drop every newly added network at the *top* of the
     * drawer once real positions exist.
     */
    @Transaction
    suspend fun insertLast(n: NetworkEntity): Long = insert(n.copy(ordering = maxOrdering() + 1))

    /**
     * Renumber the whole table so [orderedIds] becomes the stored order, in one transaction so a
     * reorder is all-or-nothing. Unknown ids are ignored and rows missing from [orderedIds] keep
     * their relative order after the listed ones — the drawer omits a child whose parent row is
     * gone, and an invisible row must not be able to renumber the visible ones.
     */
    @Transaction
    suspend fun applyOrder(orderedIds: List<Long>) {
        val known = idsInOrder()
        val requested = orderedIds.filterTo(LinkedHashSet(), known::contains)
        val full = requested + known.filterNot(requested::contains)
        full.forEachIndexed { index, id -> setOrdering(id, index) }
    }

    @Query(BOUNCER_CHILD_ID)
    suspend fun bouncerChildId(
        rootId: Long,
        netId: String,
    ): Long?

    @Query(
        """UPDATE networks
           SET host = COALESCE(:host, host),
               port = COALESCE(:port, port),
               nick = COALESCE(:nick, nick),
               bouncerNetworkName = COALESCE(:bouncerNetworkName, bouncerNetworkName)
           WHERE id = ($BOUNCER_CHILD_ID)
             AND ((:host IS NOT NULL AND host IS NOT :host)
               OR (:port IS NOT NULL AND port IS NOT :port)
               OR (:nick IS NOT NULL AND nick IS NOT :nick)
               OR (:bouncerNetworkName IS NOT NULL AND bouncerNetworkName IS NOT :bouncerNetworkName))""",
    )
    suspend fun updateBouncerConnection(
        rootId: Long,
        netId: String,
        host: String?,
        port: Int?,
        nick: String?,
        bouncerNetworkName: String?,
    ): Int

    @Query("SELECT * FROM networks WHERE parentId = :rootId")
    suspend fun childrenOf(rootId: Long): List<NetworkEntity>

    // A bouncer root and its local child mirrors are not linked by a SQLite FK: children inherit
    // the root transport at runtime, but deleting the root must still remove every local mirror
    // and its chat-list buffers in one transaction.
    @Query("SELECT id FROM networks WHERE id = :id OR parentId = :id")
    suspend fun localTreeIds(id: Long): List<Long>

    @Query("DELETE FROM members WHERE bufferId IN (SELECT id FROM buffers WHERE networkId IN (:networkIds))")
    suspend fun deleteMembersForNetworks(networkIds: List<Long>)

    @Query("DELETE FROM reactions WHERE bufferId IN (SELECT id FROM buffers WHERE networkId IN (:networkIds))")
    suspend fun deleteReactionsForNetworks(networkIds: List<Long>)

    @Query("DELETE FROM users WHERE networkId IN (:networkIds)")
    suspend fun deleteUsersForNetworks(networkIds: List<Long>)

    @Query("DELETE FROM app_state WHERE `key` GLOB :indexedPattern OR `key` GLOB :legacyPattern")
    suspend fun deletePendingChatPlacements(
        indexedPattern: String,
        legacyPattern: String,
    )

    @Query("DELETE FROM networks WHERE id IN (:networkIds)")
    suspend fun deleteNetworkRows(networkIds: List<Long>)

    /** Delete one direct/child row, or a bouncer root together with all of its local mirrors. */
    @Transaction
    suspend fun deleteLocalTree(id: Long): List<Long> {
        val networkIds = localTreeIds(id)
        if (networkIds.isEmpty()) return emptyList()
        // buffers/messages cascade off networks/buffers; these tables intentionally have no FKs.
        deleteMembersForNetworks(networkIds)
        deleteReactionsForNetworks(networkIds)
        deleteUsersForNetworks(networkIds)
        networkIds.forEach { networkId ->
            deletePendingChatPlacements(
                "$PENDING_CHAT_PLACEMENT_PREFIX$networkId:*",
                "$PENDING_CHAT_PLACEMENT_PREFIX{\"networkId\":$networkId,*",
            )
            deletePendingChatPlacements(
                "$PENDING_CHAT_WALLPAPER_PREFIX$networkId:*",
                "$CHAT_WALLPAPER_EDIT_PREFIX:$networkId:*",
            )
        }
        deleteNetworkRows(networkIds)
        return networkIds
    }

    // Snapshot of all rows for the app-level duplicate check in NetworkRepositoryImpl.addNetwork.
    // A one-shot read (not the observed Flow) so dedup is a simple suspend call; the networks
    // table is tiny (a handful of rows) so a full scan is cheap and avoids a per-identity index
    // that would need a schema bump (DB is v1, no migrations).
    @Query("SELECT * FROM networks")
    suspend fun allNow(): List<NetworkEntity>
}

@Dao
interface NetworkIdentityDao {
    @Query("SELECT * FROM network_identity ORDER BY networkId")
    fun observeAll(): Flow<List<NetworkIdentityEntity>>

    @Query("SELECT * FROM network_identity WHERE networkId = :networkId")
    fun observe(networkId: Long): Flow<NetworkIdentityEntity?>

    @Query("SELECT * FROM network_identity WHERE networkId = :networkId")
    suspend fun byNetwork(networkId: Long): NetworkIdentityEntity?

    /** Blocking [byNetwork] for chat-open reads that must not queue on Room's query executor. */
    @Query("SELECT * FROM network_identity WHERE networkId = :networkId")
    fun byNetworkNow(networkId: Long): NetworkIdentityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(identity: NetworkIdentityEntity)

    @Query("UPDATE network_identity SET selfNick = :selfNick WHERE networkId = :networkId")
    suspend fun updateSelfNick(
        networkId: Long,
        selfNick: String,
    ): Int

    /** Registration normally creates the row; retain a durable fallback for an orphan self-NICK. */
    @Transaction
    suspend fun setSelfNick(
        networkId: Long,
        selfNick: String,
    ) {
        if (updateSelfNick(networkId, selfNick) == 0) {
            upsert(NetworkIdentityEntity(networkId = networkId, selfNick = selfNick))
        }
    }
}

@Dao
interface NetworkIgnoreDao {
    @Query("SELECT * FROM network_ignores WHERE networkId = :networkId ORDER BY enabled DESC, createdAt DESC, id DESC")
    fun observeForNetwork(networkId: Long): Flow<List<NetworkIgnoreEntity>>

    @Query("SELECT * FROM network_ignores WHERE networkId = :networkId ORDER BY id")
    suspend fun allForNetwork(networkId: Long): List<NetworkIgnoreEntity>

    @Query(
        """SELECT * FROM network_ignores WHERE networkId = :networkId AND enabled = 1
             AND (instr(pattern, char(31)) = 0 OR (pattern NOT GLOB '$BLOCK_ACCOUNT_PREFIX*' AND pattern NOT GLOB '$BLOCK_NICK_PREFIX*')
                  OR substr(pattern, 1, instr(pattern, char(31))) IN (
                      '$BLOCK_ACCOUNT_PREFIX' || ($BLOCK_SCOPE_SQL :networkId) || char(31),
                      '$BLOCK_NICK_PREFIX' || ($BLOCK_SCOPE_SQL :networkId) || char(31)
                  ))
             ORDER BY id""",
    )
    suspend fun enabledForNetwork(networkId: Long): List<NetworkIgnoreEntity>

    @Query(BLOCK_SCOPE_SQL + ":networkId")
    suspend fun blockScope(networkId: Long): String?

    @Query("SELECT networkId FROM network_ignores WHERE id = :id")
    suspend fun networkIdFor(id: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(ignore: NetworkIgnoreEntity): Long

    @Query("UPDATE network_ignores SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(
        id: Long,
        enabled: Boolean,
    ): Int

    @Query("DELETE FROM network_ignores WHERE id = :id")
    suspend fun delete(id: Long): Int
}

@Dao
interface ChatFolderDao {
    @Query("SELECT * FROM chat_folders ORDER BY ordering, id")
    fun observeFolders(): Flow<List<ChatFolderEntity>>

    @Query("SELECT * FROM chat_folders ORDER BY ordering, id")
    suspend fun allFolders(): List<ChatFolderEntity>

    @Query("SELECT * FROM chat_folders WHERE id = :id")
    suspend fun folder(id: Long): ChatFolderEntity?

    @Query("SELECT * FROM chat_folders WHERE normalizedName = :normalizedName")
    suspend fun folderByName(normalizedName: String): ChatFolderEntity?

    @Insert
    suspend fun insertFolder(folder: ChatFolderEntity): Long

    @Update
    suspend fun updateFolder(folder: ChatFolderEntity)

    @Query("DELETE FROM chat_folders WHERE id = :id")
    suspend fun deleteFolder(id: Long): Int

    @Query("UPDATE chat_folders SET ordering = :ordering WHERE id = :id")
    suspend fun setOrdering(
        id: Long,
        ordering: Int,
    )

    @Query("UPDATE chat_folders SET expanded = :expanded WHERE id = :id")
    suspend fun setExpanded(
        id: Long,
        expanded: Boolean,
    ): Int

    @Query("UPDATE buffers SET folderId = :folderId WHERE id = COALESCE((SELECT redirectToRoomId FROM buffers WHERE id = :bufferId), :bufferId) AND type IN ('CHANNEL', 'QUERY')")
    suspend fun assign(
        bufferId: Long,
        folderId: Long?,
    ): Int

    @Query("SELECT * FROM buffers WHERE id = COALESCE((SELECT redirectToRoomId FROM buffers WHERE id = :bufferId), :bufferId)")
    suspend fun canonicalRoom(bufferId: Long): RoomEntity?

    @Query("SELECT * FROM buffers WHERE folderId IS NOT NULL AND type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL")
    suspend fun assignedRooms(): List<RoomEntity>

    @Query("SELECT folderId, id FROM buffers WHERE folderId IS NOT NULL AND type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL")
    fun observeMemberships(): Flow<
        Map<
            @MapColumn(columnName = "folderId")
            Long,
            List<
                @MapColumn(columnName = "id")
                Long,
            >,
        >,
    >

    @Query("SELECT COUNT(*) FROM buffers WHERE folderId = :folderId AND type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL")
    suspend fun assignedCount(folderId: Long): Int

    @Query("DELETE FROM ignored_auto_group_patterns")
    suspend fun clearIgnored()

    @Query("DELETE FROM ignored_auto_group_patterns WHERE networkId = :networkId AND normalizedPrefix = :normalizedPrefix")
    suspend fun deleteIgnored(
        networkId: Long,
        normalizedPrefix: String,
    ): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIgnored(pattern: IgnoredAutoGroupPatternEntity)

    @Query("SELECT * FROM ignored_auto_group_patterns ORDER BY networkId, normalizedPrefix")
    fun observeIgnored(): Flow<List<IgnoredAutoGroupPatternEntity>>

    @Query("SELECT * FROM ignored_auto_group_patterns ORDER BY networkId, normalizedPrefix")
    suspend fun allIgnored(): List<IgnoredAutoGroupPatternEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPending(assignment: PendingFolderAssignmentEntity)

    @Query("SELECT * FROM pending_folder_assignments ORDER BY networkId, chatType, identityKind, identityValue")
    suspend fun allPending(): List<PendingFolderAssignmentEntity>

    @Query("SELECT * FROM pending_folder_assignments WHERE networkId = :networkId AND chatType = :chatType AND identityKind = :identityKind AND identityValue = :identityValue")
    suspend fun pending(
        networkId: Long,
        chatType: BufferType,
        identityKind: FolderIdentityKind,
        identityValue: String,
    ): PendingFolderAssignmentEntity?

    @Query("DELETE FROM pending_folder_assignments WHERE networkId = :networkId AND chatType = :chatType AND identityKind = :identityKind AND identityValue = :identityValue")
    suspend fun deletePending(
        networkId: Long,
        chatType: BufferType,
        identityKind: FolderIdentityKind,
        identityValue: String,
    ): Int

    @Query("DELETE FROM pending_folder_assignments")
    suspend fun clearPending()

    @Query("UPDATE buffers SET folderId = NULL")
    suspend fun clearAssignments()

    @Query("DELETE FROM chat_folders")
    suspend fun clearFolders()
}

@Dao
interface BufferDao {
    // Chat-list projection: each non-SERVER buffer joins its newest activity row. Previews may
    // instead show only conversation messages; unread/mention policy is independent of that choice.
    // Counts are capped at 1000 (the badge renders 999+) so a buffer holding a huge unread
    // backlog cannot turn every invalidation into a full-buffer scan.
    // Entry can scope this same projection to one canonical room before any counts or previews run;
    // the default null roomId retains the whole chat list.
    // Anchors and pins retain their placement; other rows sort by the visible preview time.
    // `advertisedUnread` is a badge: the server says this room moved past
    // both the read floor and everything held locally, but the rows are not here yet. It carries no
    // number because discovery reports a timestamp, not a count, and it extinguishes itself when
    // the fetched page or a mark-read catches the room up. Compared at SECOND granularity, exactly
    // like `reachedAdvertisedTolerance` and the wave planner: stored server-time tags can carry
    // second precision while TARGETS advertises milliseconds, and a strict comparison here would
    // light the cue on rooms the pass has already proven converged. What no comparison can settle —
    // an advertisement replay never serves — is retired at the source by
    // `EventProcessor.clampAdvertisedActivity`.
    // No @Transaction: one SELECT already reads one snapshot, and Room would run the transaction on
    // the writer, so every refresh during a history sync would queue behind its pages.
    @Query(CHAT_LIST_SQL)
    fun observeChatList(
        roomId: Long? = null,
        messagesOnly: Boolean = false,
        showModeChanges: Boolean = true,
    ): Flow<List<ChatListRow>>

    /** One-shot [observeChatList] for a chat open, with no observer to register. Blocking; call it on IO. */
    @Query(CHAT_LIST_SQL)
    fun chatListNow(
        roomId: Long? = null,
        messagesOnly: Boolean = false,
        showModeChanges: Boolean = true,
    ): List<ChatListRow>

    // The draft writer runs on edits, including replies with no text. Keep its invalidations
    // separate from the expensive preview and unread queries; only membership matters here.
    @Query("SELECT roomId FROM composer_drafts ORDER BY roomId")
    fun observeDraftRoomIds(): Flow<List<Long>>

    // QUERY-only materialization keeps channel traffic from invalidating this always-on projection.
    @Query(
        """SELECT b.networkId AS networkId,
                  b.displayName AS displayName,
                  b.pinned AS pinned,
                  b.monitorActivityTime AS lastMessageTime
           FROM buffers b
           WHERE b.type = 'QUERY' AND b.dismissed = 0
             AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL""",
    )
    fun observeMonitorQueryRows(): Flow<List<MonitorQueryRow>>

    /** Recompute one QUERY's MONITOR rank after canonical insert/update/delete or room merge. */
    @Query(
        """UPDATE buffers SET monitorActivityTime = (
               SELECT m.serverTime FROM messages m
               WHERE m.bufferId = buffers.id
                 AND m.kind NOT IN ('JOIN', 'PART', 'QUIT', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')
               ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 1
           ) WHERE id = :bufferId AND type = 'QUERY'""",
    )
    suspend fun refreshMonitorActivity(bufferId: Long): Int

    @Query(
        """SELECT canonical.* FROM buffers requested
           JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
           WHERE requested.id = :id""",
    )
    fun observe(id: Long): Flow<BufferEntity?>

    // Point read for read-modify-write toggles (pin/mute); not part of the frozen surface.
    @Query(
        """SELECT canonical.* FROM buffers requested
           JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
           WHERE requested.id = :id""",
    )
    suspend fun observeById(id: Long): BufferEntity?

    /** Blocking [observeById] for chat-open reads that must not queue on Room's query executor. */
    @Query(
        """SELECT canonical.* FROM buffers requested
           JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
           WHERE requested.id = :id""",
    )
    fun canonicalNow(id: Long): BufferEntity?

    @Query("SELECT * FROM buffers WHERE id = :id")
    suspend fun rawById(id: RoomId): BufferEntity?

    @Query(
        """SELECT buffers.* FROM buffers JOIN networks ON networks.id = buffers.networkId
           WHERE buffers.id = :id AND $ELIGIBLE_LOCAL_CHAT""",
    )
    suspend fun directShareRoom(id: RoomId): RoomEntity?

    @Query(
        """SELECT buffers.id, buffers.displayName AS title, networks.name AS network
           FROM buffers JOIN networks ON networks.id = buffers.networkId
           WHERE $ELIGIBLE_LOCAL_CHAT
           ORDER BY (SELECT MAX(m.serverTime) FROM messages m WHERE m.bufferId = buffers.id) DESC, buffers.id DESC
           LIMIT 4""",
    )
    fun observeDirectShareRooms(): Flow<List<DirectShareRoomRow>>

    @Query(
        """SELECT requested.id AS requestedId, $GESTURE_CHAT_COLUMNS
           FROM buffers requested
           JOIN buffers ON buffers.id = COALESCE(requested.redirectToRoomId, requested.id)
           JOIN networks ON networks.id = buffers.networkId
           LEFT JOIN composer_drafts draft ON draft.roomId = buffers.id
           WHERE requested.id IN (:visitedIds) AND $ELIGIBLE_LOCAL_CHAT AND $OTHER_LOCAL_CHAT""",
    )
    suspend fun visitedChats(
        visitedIds: List<RoomId>,
        currentRoomId: RoomId?,
    ): List<GestureChatRow>

    @Query("SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :id")
    suspend fun canonicalId(id: RoomId): RoomId?

    @Query("UPDATE buffers SET notificationMuteUntil = :until WHERE id = :id AND (notificationMuteUntil IS NULL OR notificationMuteUntil < :until)")
    suspend fun extendNotificationMute(
        id: RoomId,
        until: Long,
    )

    @Query(
        """SELECT canonical.* FROM buffers requested
           JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
           WHERE requested.networkId = :nid AND requested.name = :normName""",
    )
    suspend fun byName(
        nid: Long,
        normName: String,
    ): BufferEntity?

    @Query("SELECT id FROM buffers WHERE networkId = :networkId AND type = 'CHANNEL' AND pendingCloseAt IS NULL")
    suspend fun channelIds(networkId: Long): List<Long>

    @Query("SELECT displayName FROM buffers WHERE networkId = :networkId AND type = 'CHANNEL' AND joined = 1 AND pendingCloseAt IS NULL ORDER BY id")
    suspend fun joinedChannelNames(networkId: Long): List<String>

    /** Authoritative self-JOIN persistence for channel-browser buttons, retaining server spelling. */
    @Query(
        """SELECT displayName FROM buffers WHERE networkId = :networkId AND type = 'CHANNEL' AND joined = 1
           AND pendingCloseAt IS NULL AND redirectToRoomId IS NULL ORDER BY id""",
    )
    fun observeJoinedChannelNames(networkId: Long): Flow<List<String>>

    /** Lightweight picker rows for outgoing IRC INVITE actions. */
    @Query(
        """SELECT id AS bufferId, networkId, displayName, avatarOverrideModel
           FROM buffers WHERE networkId = :networkId AND type = 'CHANNEL' AND joined = 1
             AND pendingCloseAt IS NULL AND redirectToRoomId IS NULL
           ORDER BY pinned DESC, displayName COLLATE NOCASE, id""",
    )
    fun observeJoinedChannels(networkId: Long): Flow<List<JoinedChannelRow>>

    /** Stored channels remain configurable while unjoined or archived. */
    @Query(
        """SELECT id AS bufferId, networkId, displayName, joined, archived, muted
           FROM buffers WHERE type = 'CHANNEL'
             AND pendingCloseAt IS NULL AND redirectToRoomId IS NULL
           ORDER BY networkId, displayName COLLATE NOCASE, id""",
    )
    fun observeNotificationChannels(): Flow<List<NotificationChannelRow>>

    /**
     * History-resync targets. The soju console is the one SERVER row soju answers CHATHISTORY for, so
     * it is admitted here — role-scoped, since elsewhere that nick is an ordinary user's query — and
     * carries its server spelling like any other conversation.
     */
    @Query(
        """SELECT id,
                  CASE WHEN type = 'SERVER' AND lower(name) != 'bouncerserv' THEN name ELSE displayName END AS name,
                  pinned
           FROM buffers WHERE networkId = :networkId
             AND (type != 'SERVER' OR (lower(name) = 'bouncerserv' AND EXISTS (
                   SELECT 1 FROM networks n WHERE n.id = buffers.networkId AND n.role = 'BOUNCER_ROOT')))
             AND pendingCloseAt IS NULL AND redirectToRoomId IS NULL ORDER BY id""",
    )
    suspend fun openTargets(networkId: Long): List<BufferTargetRow>

    @Query(
        """SELECT id AS roomId, historySyncModeOverride
           FROM buffers WHERE networkId = :networkId AND type IN ('CHANNEL', 'QUERY')
             AND pendingCloseAt IS NULL AND redirectToRoomId IS NULL
           ORDER BY id""",
    )
    fun observeHistorySyncOverrides(networkId: Long): Flow<List<HistorySyncOverrideRow>>

    @Query(
        """SELECT id AS bufferId, displayName AS displayName, type AS type, muted AS muted
           FROM buffers WHERE networkId = :networkId AND type IN ('CHANNEL', 'QUERY')
             AND dismissed = 0 AND pendingCloseAt IS NULL AND redirectToRoomId IS NULL
           ORDER BY muted DESC, displayName COLLATE NOCASE""",
    )
    fun observeNetworkBufferTools(networkId: Long): Flow<List<NetworkBufferToolRow>>

    @Query(
        """SELECT id FROM buffers WHERE networkId = :networkId AND pendingCloseAt IS NULL
           AND (name = :target COLLATE NOCASE OR displayName = :target COLLATE NOCASE) LIMIT 1""",
    )
    suspend fun idForTarget(
        networkId: Long,
        target: String,
    ): Long?

    @Query("SELECT * FROM buffers WHERE pendingCloseAt IS NOT NULL AND type = 'CHANNEL' ORDER BY pendingCloseAt, id")
    suspend fun pendingChannelCloses(): List<BufferEntity>

    /** Mark a CHANNEL for an asynchronous server-side close, preserving its first attempt time. */
    @Query(
        "UPDATE buffers SET pendingCloseAt = :timestamp, folderId = NULL " +
            "WHERE id = :id AND type = 'CHANNEL' AND pendingCloseAt IS NULL",
    )
    suspend fun markPendingClose(
        id: Long,
        timestamp: Long,
    ): Int

    @Query(
        """SELECT b.id AS bufferId,
                   CASE WHEN b.type = 'SERVER' THEN b.name ELSE b.displayName END AS target,
                  CASE
                    WHEN b.readMarkerTime IS NULL THEN candidate.serverTime
                    WHEN candidate.serverTime IS NULL THEN b.readMarkerTime
                    ELSE MAX(b.readMarkerTime, candidate.serverTime)
                  END AS timestamp,
                  candidate.id AS eventId
           FROM buffers b
           LEFT JOIN messages candidate ON candidate.id = (
               SELECT m.id FROM messages m
               WHERE m.bufferId = b.id AND m.serverTimeAuthoritative = 1
                 AND m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
                 AND b.localReadAnchorTime IS NOT NULL AND (
                     m.serverTime < b.localReadAnchorTime OR
                     (m.serverTime = b.localReadAnchorTime AND
                      (m.timelineOrder < COALESCE((SELECT timelineOrder FROM messages
                           WHERE id = b.localReadAnchorEventId), COALESCE(b.localReadAnchorEventId, 0))
                       OR (m.timelineOrder = COALESCE((SELECT timelineOrder FROM messages
                           WHERE id = b.localReadAnchorEventId), COALESCE(b.localReadAnchorEventId, 0))
                           AND m.id <= COALESCE(b.localReadAnchorEventId, 0))))
                 )
               ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 1
           )
           WHERE b.networkId = :networkId AND b.type != 'SERVER'
             AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL ORDER BY b.id""",
    )
    suspend fun storedReadMarkers(networkId: Long): List<BufferReadMarkerRow>

    @Query(
        """SELECT requested.id AS bufferId, canonical.readMarkerTime, canonical.localReadAnchorTime
           FROM buffers requested
           JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
           WHERE requested.id IN (:bufferIds)""",
    )
    fun observeReadMarkerProgress(bufferIds: List<Long>): Flow<List<ReadMarkerProgressRow>>

    @Insert
    suspend fun insert(b: BufferEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(b: BufferEntity): Long

    @Update
    suspend fun update(b: BufferEntity)

    @Query("UPDATE buffers SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(
        id: Long,
        pinned: Boolean,
    )

    @Query("SELECT * FROM buffers WHERE anchorOrder IS NOT NULL AND type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL ORDER BY anchorOrder, id")
    suspend fun anchoredRooms(): List<RoomEntity>

    @Query("SELECT * FROM buffers WHERE type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL AND (pinned = 1 OR anchorOrder IS NOT NULL) ORDER BY id")
    suspend fun chatPlacementRooms(): List<RoomEntity>

    @Query("SELECT * FROM buffers WHERE " + CHAT_WALLPAPER_ROWS + " ORDER BY id")
    suspend fun chatWallpaperRooms(): List<RoomEntity>

    @Query(
        "SELECT b.wallpaperOverrideEncoded AS encoded, b.displayName, n.name AS networkName " +
            "FROM buffers b JOIN networks n ON n.id = b.networkId WHERE " + CHAT_WALLPAPER_ROWS +
            " UNION ALL SELECT `key`, NULL, NULL FROM app_state WHERE `key` GLOB :pendingPattern" +
            " ORDER BY networkName, displayName",
    )
    fun observeChatWallpaperEntries(pendingPattern: String): Flow<List<WallpaperUseRow>>

    /** Write only to a canonical channel/query, including through a stale route ID. */
    @Query(
        """UPDATE buffers SET wallpaperOverrideEncoded = :encoded
           WHERE type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL
             AND id = (SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :requestedId)""",
    )
    suspend fun setWallpaperOverride(
        requestedId: Long,
        encoded: String?,
    ): Int

    @Query("UPDATE buffers SET anchorOrder = :anchorOrder WHERE id = :id AND type IN ('CHANNEL', 'QUERY') AND redirectToRoomId IS NULL")
    suspend fun writeAnchorOrder(
        id: Long,
        anchorOrder: Int?,
    )

    /** Appends once, including anchors hidden by folders, archives, or network filters. */
    @Transaction
    suspend fun setAnchored(
        id: Long,
        anchored: Boolean,
    ) {
        val canonicalId = canonicalId(id) ?: return
        val room = rawById(canonicalId) ?: return
        if (!anchored) {
            writeAnchorOrder(canonicalId, null)
        } else if (room.anchorOrder == null) {
            val last = anchoredRooms().lastOrNull()?.anchorOrder
            writeAnchorOrder(canonicalId, (last ?: -1) + 1)
        }
    }

    /** Replaces only selected global slots; stale ids and duplicates cannot move hidden rooms. */
    @Transaction
    suspend fun reorderAnchored(orderedIds: List<Long>) {
        val rooms = anchoredRooms()
        val ranks = rooms.associate { it.id to checkNotNull(it.anchorOrder) }
        val selected = orderedIds.distinct().filter { it in ranks }
        val selectedIds = selected.toSet()
        val slots = rooms.filter { it.id in selectedIds }.map { checkNotNull(it.anchorOrder) }
        selected.forEachIndexed { index, id -> writeAnchorOrder(id, slots[index]) }
    }

    @Query("UPDATE buffers SET muted = :muted WHERE id = :id")
    suspend fun writeMuted(
        id: Long,
        muted: Boolean,
    )

    /** Archive through a stale redirect shell to the current canonical conversation. */
    @Query(
        """UPDATE buffers SET archived = :archived
           WHERE id = (SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :requestedId)
             AND type IN ('CHANNEL', 'QUERY')""",
    )
    suspend fun setArchived(
        requestedId: RoomId,
        archived: Boolean,
    ): Int

    /** A peer's live chat revives an unmuted conversation only. */
    @Query("UPDATE buffers SET archived = 0 WHERE id = :id AND muted = 0")
    suspend fun unarchiveIfUnmuted(id: RoomId): Int

    /**
     * Genuinely new peer activity delivered off the live socket (history catch-up, replay, push)
     * also revives an unmuted conversation, but only when the inserted row is unread and newer
     * than every other stored chat row — backfill, gap fills, and duplicate transports must
     * retain the user's choice.
     */
    @Query(
        """UPDATE buffers SET archived = 0
           WHERE id = :id AND archived = 1 AND muted = 0
             AND :serverTime > MAX(COALESCE(localReadAnchorTime, 0), COALESCE(localUnreadFloorTime, 0))
             AND NOT EXISTS(
                 SELECT 1 FROM messages m
                 WHERE m.bufferId = :id AND m.id != :eventId
                   AND m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
                   AND (COALESCE(m.suppressedSignals, 0) & $SUPPRESS_UNREAD) = 0
                   AND (m.serverTime > :serverTime
                        OR (m.serverTime = :serverTime AND m.timelineOrder > :timelineOrder)
                        OR (m.serverTime = :serverTime AND m.timelineOrder = :timelineOrder
                            AND m.id > :eventId)))""",
    )
    suspend fun unarchiveIfUnmutedForNewPeerActivity(
        id: RoomId,
        eventId: Long,
        serverTime: Long,
        timelineOrder: Long,
    ): Int

    /** Write via a stale redirect shell to its current canonical conversation. */
    @Query(
        """UPDATE buffers SET layoutDensityOverride = :layout
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           )""",
    )
    suspend fun setLayoutDensityOverride(
        requestedId: RoomId,
        layout: LayoutDensity?,
    ): Int

    @Query(
        """UPDATE buffers SET compactNickBracketsOverride = :brackets
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           )""",
    )
    suspend fun setCompactNickBracketsOverride(
        requestedId: RoomId,
        brackets: CompactNickBrackets?,
    ): Int

    /** Write via a stale redirect shell to its current canonical conversation. */
    @Query(
        """UPDATE buffers SET messageBackgroundOpacityOverride = :percent
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           )""",
    )
    suspend fun setMessageBackgroundOpacityOverride(
        requestedId: RoomId,
        percent: Int?,
    ): Int

    /** Write via a stale redirect shell to its current canonical conversation. */
    @Query(
        """UPDATE buffers SET messageBackgroundBlurOverride = :intensity
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           )""",
    )
    suspend fun setMessageBackgroundBlurOverride(
        requestedId: RoomId,
        intensity: Int?,
    ): Int

    /** Write via a stale redirect shell to its current canonical conversation. */
    @Query(
        """UPDATE buffers SET twoLineMessageBordersOverride = :enabled
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           )""",
    )
    suspend fun setTwoLineMessageBordersOverride(
        requestedId: RoomId,
        enabled: Boolean?,
    ): Int

    @Query(
        """UPDATE buffers SET showModeChangesOverride = :show
           WHERE id = (SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :requestedId)
             AND type = 'CHANNEL'""",
    )
    suspend fun setShowModeChangesOverride(
        requestedId: RoomId,
        show: Boolean?,
    ): Int

    /** Write via a stale redirect shell to its current canonical conversation. */
    @Query(
        """UPDATE buffers SET presenceModeOverride = :mode,
               presenceCustomKindsOverride = CASE
                   WHEN :mode = 'CUSTOM' THEN COALESCE(presenceCustomKindsOverride, :initialCustomKinds)
                   ELSE presenceCustomKindsOverride
               END
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           )""",
    )
    suspend fun setPresenceModeOverrideEncoded(
        requestedId: RoomId,
        mode: PresenceMode?,
        initialCustomKinds: String?,
    ): Int

    // Query collection parameters expand to SQL placeholders; encode this single TEXT value explicitly.
    suspend fun setPresenceModeOverride(
        requestedId: RoomId,
        mode: PresenceMode?,
        initialCustomKinds: Set<MessageKind>?,
    ): Int = setPresenceModeOverrideEncoded(requestedId, mode, Converters().presenceKindsToString(initialCustomKinds))

    /** Read-modify-write in one Room transaction so rapid checkbox taps retain every toggle. */
    @androidx.room.Transaction
    suspend fun togglePresenceCustomKind(
        requestedId: RoomId,
        kind: MessageKind,
        globalKinds: Set<MessageKind>,
    ): Int {
        val room = observeById(requestedId) ?: return 0
        val current = room.presenceCustomKindsOverride ?: globalKinds
        val next = if (kind in current) current - kind else current + kind
        return setPresenceCustomKindsEncoded(requestedId, PresenceMode.CUSTOM, requireNotNull(Converters().presenceKindsToString(next)))
    }

    @Query(
        """UPDATE buffers SET presenceModeOverride = :mode, presenceCustomKindsOverride = :customKinds
           WHERE id = (SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :requestedId)""",
    )
    suspend fun setPresenceCustomKindsEncoded(
        requestedId: RoomId,
        mode: PresenceMode,
        customKinds: String,
    ): Int

    /** Write through durable redirects; SERVER rows reject conversation history-sync overrides. */
    @Query(
        """UPDATE buffers SET historySyncModeOverride = :mode
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id)
               FROM buffers
               WHERE id = :requestedId
           ) AND type IN ('CHANNEL', 'QUERY')""",
    )
    suspend fun setHistorySyncModeOverride(
        requestedId: RoomId,
        mode: HistorySyncMode?,
    ): Int

    /** Write through durable redirects; SERVER rows reject conversation avatar overrides. */
    @Query(
        """UPDATE buffers SET avatarOverrideModel = :model
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :requestedId
           ) AND type IN ('CHANNEL', 'QUERY')""",
    )
    suspend fun setAvatarOverride(
        requestedId: RoomId,
        model: String?,
    ): Int

    @Query(
        """UPDATE buffers SET avatarOverrideModel = :model
           WHERE id = (
               SELECT COALESCE(redirectToRoomId, id) FROM buffers WHERE id = :requestedId
           ) AND type = 'CHANNEL' AND avatarOverrideModel = :expected""",
    )
    suspend fun replaceChannelAvatarOverride(
        requestedId: RoomId,
        expected: String,
        model: String,
    ): Int

    @Query("UPDATE buffers SET dickordChannelJson = :json WHERE id = :id AND type = 'CHANNEL'")
    suspend fun setDickordChannelJson(
        id: RoomId,
        json: String?,
    ): Int

    @Query("SELECT avatarOverrideModel FROM buffers WHERE avatarOverrideModel LIKE 'file://%'")
    suspend fun localAvatarModels(): List<String>

    @Query(
        """UPDATE buffers SET
               localReadAnchorTime = CASE WHEN dismissed = 1 THEN NULL ELSE localReadAnchorTime END,
               localReadAnchorEventId = CASE WHEN dismissed = 1 THEN NULL ELSE localReadAnchorEventId END,
               localUnreadFloorTime = CASE WHEN dismissed = 1 THEN NULL ELSE localUnreadFloorTime END,
               dismissed = 0
           WHERE id = :id AND type = 'QUERY'""",
    )
    suspend fun reviveQuery(id: RoomId): Int

    @Query(
        """INSERT OR IGNORE INTO discarded_message_ids(roomId, msgid)
           SELECT :id, msgid FROM messages WHERE bufferId = :id AND msgid IS NOT NULL""",
    )
    suspend fun rememberDiscardedMessageIds(id: RoomId)

    @Query(
        """SELECT EXISTS(
               SELECT 1 FROM discarded_message_ids WHERE roomId = :id AND msgid = :msgid
           )""",
    )
    suspend fun isDiscardedMessageId(
        id: RoomId,
        msgid: String,
    ): Boolean

    @Query(
        """INSERT OR IGNORE INTO discarded_message_ids(roomId, msgid)
           SELECT :toId, msgid FROM discarded_message_ids WHERE roomId = :fromId""",
    )
    suspend fun copyDiscardedMessageIds(
        fromId: RoomId,
        toId: RoomId,
    )

    @Query("DELETE FROM discarded_message_ids WHERE roomId = :id")
    suspend fun deleteDiscardedMessageIds(id: RoomId)

    @Query(
        """SELECT MAX(serverTime) FROM messages WHERE bufferId = :id
           AND isSelf = 0 AND kind IN ('PRIVMSG', 'NOTICE', 'ACTION')""",
    )
    suspend fun latestIncomingChatTime(id: Long): Long?

    @Query(
        """UPDATE buffers SET localUnreadFloorTime = :timestamp
           WHERE id = :id AND (
               localUnreadFloorTime IS NULL OR localUnreadFloorTime < :timestamp
           )""",
    )
    suspend fun advanceLocalUnreadFloor(
        id: Long,
        timestamp: Long,
    )

    /**
     * Backlog imported into a room with no prior durable content starts read: seed the floor once,
     * losing to any existing local anchor, floor, or server-derived marker already applied.
     */
    @Query(
        """UPDATE buffers SET localUnreadFloorTime = :floorTime
           WHERE id = :id AND localUnreadFloorTime IS NULL
             AND localReadAnchorTime IS NULL AND localReadAnchorEventId IS NULL""",
    )
    suspend fun seedHistoryUnreadFloor(
        id: RoomId,
        floorTime: Long,
    )

    /** Put the local floor back where [setMuted] found it; the undo half of unmute suppression. */
    @Query("UPDATE buffers SET localUnreadFloorTime = :timestamp WHERE id = :id")
    suspend fun restoreLocalUnreadFloor(
        id: Long,
        timestamp: Long?,
    )

    /**
     * Unmuting drops the backlog that piled up while muted: the local floor jumps to the newest
     * incoming chat so the badge does not dump messages the user muted away. That is deliberate but
     * lossy, so it returns a [MuteBacklogSuppression] whenever the advance actually hid unread
     * activity — callers surface it and route the undo through [restoreLocalUnreadFloor]. Null means
     * nothing visible changed (muting, or nothing unread above the effective floor).
     */
    @Transaction
    suspend fun setMuted(
        id: Long,
        muted: Boolean,
    ): MuteBacklogSuppression? {
        var suppression: MuteBacklogSuppression? = null
        if (!muted) {
            val before = rawById(id)
            val latest = latestIncomingChatTime(id)
            if (latest != null) {
                // Unread is counted above MAX(read anchor, floor), so only chat newer than that
                // effective floor is being hidden; a no-op advance must stay silent.
                val effectiveFloor =
                    maxOf(
                        before?.localReadAnchorTime ?: 0L,
                        before?.localUnreadFloorTime ?: 0L,
                    )
                if (latest > effectiveFloor) {
                    suppression = MuteBacklogSuppression(id, before?.localUnreadFloorTime)
                }
                advanceLocalUnreadFloor(id, latest)
            }
        }
        writeMuted(id, muted)
        return suppression
    }

    @Query("UPDATE buffers SET topic = :topic, topicSetBy = :setBy WHERE id = :id")
    suspend fun setTopic(
        id: Long,
        topic: String,
        setBy: String?,
    )

    @Query("UPDATE buffers SET joined = :joined WHERE id = :id")
    suspend fun setJoined(
        id: Long,
        joined: Boolean,
    )

    @Query(
        """UPDATE buffers SET name = :normalizedName, displayName = :displayName
           WHERE id = :id AND type = 'CHANNEL'""",
    )
    suspend fun renameChannel(
        id: RoomId,
        normalizedName: String,
        displayName: String,
    ): Int

    @Query("UPDATE buffers SET name = :normalizedName WHERE id = :id")
    suspend fun renameRoomKey(
        id: RoomId,
        normalizedName: String,
    ): Int

    @Query("UPDATE buffers SET membershipCycle = membershipCycle + 1 WHERE id = :id")
    suspend fun advanceMembershipCycle(id: RoomId)

    @Query("UPDATE buffers SET historyComplete = 1 WHERE id = :id")
    suspend fun markHistoryComplete(id: Long)

    @Query("UPDATE buffers SET oldestFetchedTime = :oldestFetchedTime WHERE id = :id")
    suspend fun setOldestFetchedTime(
        id: Long,
        oldestFetchedTime: Long?,
    )

    @Query("UPDATE buffers SET readMarkerTime = :ts WHERE id = :id AND (readMarkerTime IS NULL OR readMarkerTime < :ts)")
    suspend fun advanceReadMarker(
        id: Long,
        ts: Long,
    )

    /**
     * Forward-only high-water mark of what CHATHISTORY TARGETS advertised for this room.
     *
     * Guarded in SQL rather than by a read-modify-write: discovery pages from several passes (a
     * reconnect catch-up and the paced backfill) can report the same room out of order, and the
     * older report must not walk the sort key or the advertised-unread cue backwards.
     */
    @Query(
        """UPDATE buffers SET advertisedLatestTime = :ts
           WHERE id = :id AND (advertisedLatestTime IS NULL OR advertisedLatestTime < :ts)""",
    )
    suspend fun advanceAdvertisedLatest(
        id: RoomId,
        ts: Long,
    )

    /**
     * Clamp the advertised high-water mark down onto this room's newest VISIBLE row (null when it
     * has none) — the one downward move the column allows, and only for a caller holding a server
     * response that proves the room can never reach the advertisement (see
     * [io.github.trevarj.motd.data.sync.EventProcessor.clampAdvertisedActivity]).
     *
     * The subquery is `observeChatList`'s preview row, kind filter included, because the advertised
     * cue is defined against exactly that row: TARGETS timestamps the newest SERVER event, which is
     * routinely a JOIN or an event ingestion filters away, and a value stranded above the newest
     * previewable row is an unread dot for something the list can never show.
     *
     * [provenLatest] is what the caller's response actually settled, and the column is left alone
     * above it: a stored value from a newer discovery than this one has not been disproved by
     * anything, and lowering it would be the backwards walk [advanceAdvertisedLatest] exists to
     * prevent.
     *
     * The second-granularity guard is the cue's own comparison, so a room that is already converged
     * within stored-timestamp precision is not written at all — and, since Room invalidates on rows
     * actually updated, does not re-run the chat list for every settled target of every pass.
     */
    @Query(
        """UPDATE buffers SET advertisedLatestTime = (
               SELECT m.serverTime FROM messages m
               WHERE m.bufferId = :id
                 AND m.kind NOT IN ('JOIN', 'PART', 'QUIT', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')
               ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC
               LIMIT 1)
           WHERE id = :id AND advertisedLatestTime IS NOT NULL
             AND advertisedLatestTime <= :provenLatest
             AND advertisedLatestTime / 1000 > COALESCE((
               SELECT m.serverTime FROM messages m
               WHERE m.bufferId = :id
                 AND m.kind NOT IN ('JOIN', 'PART', 'QUIT', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')
               ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC
               LIMIT 1), 0) / 1000""",
    )
    suspend fun clampAdvertisedLatestToVisible(
        id: RoomId,
        provenLatest: Long,
    )

    @Query(
        """UPDATE buffers SET localReadAnchorTime = :serverTime, localReadAnchorEventId = :eventId
           WHERE id = :id AND (
               localReadAnchorTime IS NULL OR localReadAnchorTime < :serverTime OR
               (localReadAnchorTime = :serverTime AND (
                   COALESCE((SELECT timelineOrder FROM messages WHERE id = localReadAnchorEventId),
                       COALESCE(localReadAnchorEventId, 0)) <
                       COALESCE((SELECT timelineOrder FROM messages WHERE id = :eventId), :eventId)
                   OR (
                       COALESCE((SELECT timelineOrder FROM messages WHERE id = localReadAnchorEventId),
                           COALESCE(localReadAnchorEventId, 0)) =
                           COALESCE((SELECT timelineOrder FROM messages WHERE id = :eventId), :eventId)
                       AND COALESCE(localReadAnchorEventId, 0) < :eventId
                   )
               ))
           )""",
    )
    suspend fun advanceLocalReadAnchor(
        id: RoomId,
        serverTime: Long,
        eventId: TimelineEventId,
    )

    @Query(
        """UPDATE buffers SET localReadAnchorTime = :serverTime
           WHERE localReadAnchorEventId = :eventId""",
    )
    suspend fun retimeLocalReadAnchor(
        eventId: TimelineEventId,
        serverTime: Long,
    )

    @Query(
        """UPDATE buffers SET localReadAnchorTime = :serverTime, localReadAnchorEventId = :winnerId
           WHERE localReadAnchorEventId = :loserId OR localReadAnchorEventId = :winnerId""",
    )
    suspend fun repointLocalReadAnchors(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
        serverTime: Long,
    )

    // Delete a buffer and all of its content. messages (and their messages_fts rows via Room's
    // FTS sync triggers) cascade off the buffers->messages FK ON DELETE CASCADE. members and
    // reactions have no FK to buffers, so they are cleared explicitly here in one transaction to
    // avoid orphaned rows.
    @Query("DELETE FROM members WHERE bufferId = :id")
    suspend fun deleteMembersForBuffer(id: Long)

    @Query("DELETE FROM reactions WHERE bufferId = :id")
    suspend fun deleteReactionsForBuffer(id: Long)

    @Query("DELETE FROM buffers WHERE id = :id")
    suspend fun deleteBufferRow(id: Long)

    @Query("DELETE FROM buffers WHERE redirectToRoomId = :id")
    suspend fun deleteRedirectsTo(id: Long)

    @Query("DELETE FROM app_state WHERE `key` GLOB '$CHAT_WALLPAPER_EDIT_PREFIX:' || :networkId || ':' || :roomId || ':*'")
    suspend fun deleteChatWallpaperEdits(
        networkId: Long,
        roomId: Long,
    )

    @Query("DELETE FROM messages WHERE bufferId = :id")
    suspend fun deleteMessagesForBuffer(id: RoomId)

    @Query("DELETE FROM composer_drafts WHERE roomId = :id")
    suspend fun deleteDraftForBuffer(id: RoomId)

    @Query("SELECT * FROM history_cursors WHERE roomId = :id")
    suspend fun historyCursorForBuffer(id: RoomId): HistoryCursorEntity?

    @Query(
        """SELECT m.msgid,
                  CASE WHEN m.serverTimeAuthoritative = 1 THEN m.serverTime ELSE (
                      SELECT MAX(a.serverTime) FROM messages a
                      WHERE a.bufferId = :id AND a.serverTimeAuthoritative = 1
                  ) END AS serverTime
           FROM messages m
           WHERE m.bufferId = :id
             AND (m.msgid IS NOT NULL OR m.serverTimeAuthoritative = 1)
           ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 1""",
    )
    suspend fun latestBoundaryForBuffer(id: RoomId): MessageBoundaryRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistoryCursor(cursor: HistoryCursorEntity)

    @Transaction
    suspend fun deleteBuffer(id: Long) {
        val room = rawById(id) ?: return
        if (room.type == BufferType.QUERY) {
            dismissQuery(room)
            return
        }
        deleteMembersForBuffer(id)
        deleteReactionsForBuffer(id)
        deleteChatWallpaperEdits(room.networkId, id)
        deleteRedirectsTo(id)
        deleteBufferRow(id) // cascades to messages + messages_fts
    }

    /** Purge local query content while retaining enough identity and protocol state to detect DMs. */
    @Transaction
    suspend fun dismissQuery(room: BufferEntity) {
        val cursor = historyCursorForBuffer(room.id)
        val latest = latestBoundaryForBuffer(room.id)
        val candidates =
            listOf(
                room.historyDiscardedThroughMsgid to room.historyDiscardedThroughTime,
                cursor?.newestMsgid to cursor?.newestServerTime,
                latest?.msgid to latest?.serverTime,
                null to room.readMarkerTime,
            ).filter { (msgid, time) -> msgid != null || time != null }
        val floorTime = candidates.mapNotNull { it.second }.maxOrNull()
        val floorMsgid =
            candidates
                .asSequence()
                .filter { it.first != null }
                .maxByOrNull { it.second ?: Long.MIN_VALUE }
                ?.first

        update(
            room.copy(
                pinned = false,
                anchorOrder = null,
                muted = false,
                folderId = null,
                localReadAnchorTime = floorTime,
                localReadAnchorEventId = null,
                oldestFetchedTime = null,
                historyComplete = false,
                dismissed = true,
                historyDiscardedThroughMsgid = floorMsgid,
                historyDiscardedThroughTime = floorTime,
                monitorActivityTime = null,
            ),
        )
        deleteMembersForBuffer(room.id)
        deleteReactionsForBuffer(room.id)
        deleteDraftForBuffer(room.id)
        rememberDiscardedMessageIds(room.id)
        deleteMessagesForBuffer(room.id)
        deleteHistoryGapsForBuffer(room.id)
        upsertHistoryCursor(
            HistoryCursorEntity(
                roomId = room.id,
                newestMsgid = floorMsgid,
                newestServerTime = floorTime,
            ),
        )
    }

    @Query("DELETE FROM history_gaps WHERE roomId = :bufferId")
    suspend fun deleteHistoryGapsForBuffer(bufferId: RoomId)
}

data class HistorySyncOverrideRow(
    val roomId: RoomId,
    val historySyncModeOverride: HistorySyncMode?,
)

/** Minimal joined-channel projection for outgoing IRC invitations. */
data class JoinedChannelRow(
    val bufferId: Long,
    val networkId: Long,
    val displayName: String,
    val avatarOverrideModel: String? = null,
)

data class NotificationChannelRow(
    val bufferId: Long,
    val networkId: Long,
    val displayName: String,
    val joined: Boolean,
    val archived: Boolean,
    val muted: Boolean,
)

/** No payload or destination text. The owning chat row supplies the canonical room. */
data class ChatListSend(
    val eventId: Long,
    val serverTime: Long,
    val delivery: ComposerDelivery?,
) {
    val needsAttention: Boolean get() = delivery != ComposerDelivery.QUEUED
}

/** Projection for the chat list screen. */
data class ChatListRow(
    val bufferId: Long,
    val networkId: Long,
    val networkName: String,
    val displayName: String,
    val type: BufferType,
    val pinned: Boolean,
    val muted: Boolean,
    val lastMessageText: String?,
    val lastMessageSender: String?,
    /** Latest eligible stored activity, which may be newer than the displayed preview. */
    val lastMessageTime: Long?,
    val unreadCount: Int,
    val mentionCount: Int,
    val caseMapping: String? = null,
    val chanTypes: String? = null,
    val archived: Boolean = false,
    val avatarOverrideModel: String? = null,
    val folderId: Long? = null,
    val dickordChannelJson: String? = null,
    val unreadCountIncomplete: Boolean = false,
    val mentionCountIncomplete: Boolean = false,
    /**
     * CHATHISTORY TARGETS advertises activity newer than both the read floor and every row this
     * device holds: there is something unread here whose rows have not arrived yet. Count-less by
     * construction — discovery reports a timestamp, never a number. A badge only: the list sorts on
     * stored rows alone, because an advertisement can describe an event this device will never show
     * (a JOIN, a filtered event) and promoting on it bounces the row back down once the fetch
     * proves that.
     */
    val advertisedUnread: Boolean = false,
    val anchorOrder: Int? = null,
    val previewTime: Long? = lastMessageTime,
    /** Verified account alias for this query room, not inferred from its displayed nick. */
    val peerAccount: String? = null,
    @Embedded(prefix = "send_") val pendingSend: ChatListSend? = null,
    /** Enriched by the repository after resolving visible previews. */
    val hasDraft: Boolean = false,
)

/** Batched fool-aware replacement for chat-list preview and badge fields. */
data class ChatListVisibilityRow(
    val bufferId: Long,
    val lastMessageText: String?,
    val lastMessageSender: String?,
    val lastMessageTime: Long?,
    val unreadCount: Int,
    val mentionCount: Int,
    val previewTime: Long?,
)

/** Minimal query-buffer projection for MONITOR target selection. */
data class MonitorQueryRow(
    val networkId: Long,
    val displayName: String,
    val pinned: Boolean,
    val lastMessageTime: Long?,
)

/** Canonical invitation projection for the chat-list inbox. Payload decoding stays above Room. */
data class InvitationEventRow(
    val messageId: Long,
    val bufferId: Long,
    val networkId: Long,
    val networkName: String,
    val text: String,
    val eventPayload: String,
    val inviteState: InviteState,
    val serverTime: Long,
)

/** A history pass's open-buffer input; [pinned] is an ordering signal, not a filter. */
data class BufferTargetRow(
    val id: Long,
    val name: String,
    val pinned: Boolean = false,
)

data class NetworkBufferToolRow(
    val bufferId: Long,
    val displayName: String,
    val type: BufferType,
    val muted: Boolean,
)

data class ReadMarkerProgressRow(
    val bufferId: Long,
    val readMarkerTime: Long?,
    val localReadAnchorTime: Long?,
)

data class BufferReadMarkerRow(
    val bufferId: Long,
    val target: String,
    val timestamp: Long?,
    val eventId: TimelineEventId? = null,
)

/** Per-nick last-spoke time in a channel (PRIVMSG/NOTICE/ACTION, isSelf=0). Projection, not an entity. */
data class LastSpokeRow(
    val nick: String,
    val lastSpokeAt: Long,
)

/**
 * A backlog an unmute hid by advancing the local mute floor (see [BufferDao.setMuted]), reported so
 * the UI can say it happened and offer an undo. [previousFloorTime] is the floor to put back; null
 * means the buffer had no floor before the unmute.
 */
data class MuteBacklogSuppression(
    val bufferId: Long,
    val previousFloorTime: Long?,
)

@Dao
interface MessageDao {
    @Query(
        """SELECT m.sender FROM messages m JOIN buffers b ON b.id = m.bufferId
           WHERE b.networkId = :networkId AND m.senderAccount = :account
             AND m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION', 'NICK')
           GROUP BY m.sender ORDER BY MAX(m.serverTime) DESC, m.sender LIMIT 32""",
    )
    suspend fun recentAccountNicks(
        networkId: Long,
        account: String,
    ): List<String>

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId ORDER BY serverTime DESC, timelineOrder DESC, id DESC")
    fun pagingSource(bufferId: Long): PagingSource<Int, MessageEntity>

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId ORDER BY serverTime, timelineOrder, id")
    suspend fun historyRowsForMerge(bufferId: Long): List<MessageEntity>

    /** Dynamic visibility predicates must run inside Room so placeholder counts match page rows. */
    @RawQuery(observedEntities = [MessageEntity::class, NetworkIgnoreEntity::class])
    fun pagingSource(query: SupportSQLiteQuery): PagingSource<Int, MessageEntity>

    /**
     * A room's committed revision from [io.github.trevarj.motd.data.repo.ChatRoomRevisions], plus how
     * many tracking objects exist. A plain read, so it runs on a reader connection.
     */
    @SkipQueryVerification
    @Query(
        "SELECT s.token AS session, COALESCE(r.revision, 0) AS revision, (" +
            io.github.trevarj.motd.data.repo.ChatRoomRevisions.TRACKING_OBJECTS_SQL +
            ") AS trackingObjects FROM motd_room_revision_session s " +
            "LEFT JOIN motd_room_revision r ON r.roomId = :roomId WHERE s.id = 1",
    )
    fun roomRevision(roomId: Long): RoomRevisionRow?

    /** Retained paging binds its ownership guard at execution, including Room's COUNT query. */
    @RawQuery(observedEntities = [MessageEntity::class, NetworkIgnoreEntity::class])
    fun pagingSource(query: RoomRawQuery): PagingSource<Int, MessageEntity>

    /**
     * One keyset page of the global feed, same projection and joins as [search].
     * `GlobalFeedPagingSource` owns paging and observes the joined tables itself, so this stays a
     * plain read: no COUNT, no OFFSET.
     */
    @RawQuery
    suspend fun globalFeedPage(query: SupportSQLiteQuery): List<SearchHit>

    @RawQuery
    suspend fun rawMessage(query: SupportSQLiteQuery): MessageEntity?

    @RawQuery
    suspend fun rawMessages(query: SupportSQLiteQuery): List<MessageEntity>

    @RawQuery(
        observedEntities = [
            RoomEntity::class,
            NetworkEntity::class,
            NetworkIdentityEntity::class,
            NetworkIgnoreEntity::class,
            TimelineEventEntity::class,
            EventRedirectEntity::class,
            HistoryGapEntity::class,
        ],
    )
    fun observeChatPeek(query: SupportSQLiteQuery): Flow<List<ChatPeekRow>>

    @RawQuery
    suspend fun retainedGalleryRows(query: SupportSQLiteQuery): List<RetainedGalleryRow>

    /**
     * As [rawMessage], but re-run whenever the row set changes. Seam placement needs the newest
     * row a visibility predicate ADMITS, which moves on any insert rather than only on the gap
     * table's own writes.
     */
    @RawQuery(observedEntities = [MessageEntity::class, NetworkIgnoreEntity::class])
    fun observeRawMessage(query: SupportSQLiteQuery): Flow<MessageEntity?>

    @RawQuery
    suspend fun rawCount(query: SupportSQLiteQuery): Int

    /** Blocking raw reads for chat-open paths that must not queue on Room's query executor. */
    @RawQuery
    fun rawMessageNow(query: SupportSQLiteQuery): MessageEntity?

    @RawQuery
    fun rawCountNow(query: SupportSQLiteQuery): Int

    @RawQuery
    suspend fun rawChatListVisibility(query: SupportSQLiteQuery): List<ChatListVisibilityRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllRaw(msgs: List<MessageEntity>): List<Long>

    @Query("UPDATE messages SET timelineOrder = :eventId WHERE id = :eventId AND timelineOrder = 0")
    suspend fun initializeTimelineOrder(eventId: TimelineEventId)

    /** Keep direct/import insertion on the same stable tie-order invariant as canonical ingestion. */
    @Transaction
    suspend fun insertAll(msgs: List<MessageEntity>): List<Long> =
        insertAllRaw(msgs).also { ids ->
            ids.filter { it > 0 }.forEach { initializeTimelineOrder(it) }
        }

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): MessageEntity?

    @Query(
        """SELECT * FROM messages WHERE id = COALESCE(
               (SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :id),
               :id
           ) LIMIT 1""",
    )
    suspend fun byCanonicalId(id: Long): MessageEntity?

    @Query(
        """SELECT m.id AS requestedId, m.id AS eventId, m.msgid, m.serverTime, m.timelineOrder
           FROM messages m
           WHERE m.bufferId = :roomId AND m.id IN (:eventIds)
             AND NOT EXISTS (SELECT 1 FROM event_redirects r WHERE r.losingEventId = m.id)
           UNION ALL
           SELECT r.losingEventId AS requestedId, m.id AS eventId, m.msgid, m.serverTime, m.timelineOrder
           FROM event_redirects r JOIN messages m ON m.id = r.canonicalEventId
           WHERE m.bufferId = :roomId AND r.losingEventId IN (:eventIds)""",
    )
    suspend fun historyPageRows(
        roomId: RoomId,
        eventIds: List<TimelineEventId>,
    ): List<HistoryPageMessageRow>

    @Query(
        """SELECT m.id AS messageId, m.bufferId AS bufferId, b.networkId AS networkId,
                  n.name AS networkName, m.text AS text, m.eventPayload AS eventPayload,
                  m.inviteState AS inviteState, m.serverTime AS serverTime
           FROM messages m
           JOIN buffers b ON b.id = m.bufferId
           JOIN networks n ON n.id = b.networkId
           LEFT JOIN event_redirects redirect ON redirect.losingEventId = m.id
           WHERE m.kind = 'INVITE' AND m.eventPayload IS NOT NULL
             AND m.inviteState IN ('PENDING', 'JOINING', 'FAILED', 'JOINED', 'DISMISSED')
             AND $MESSAGE_NOT_BLOCKED
             AND n.hiddenLocally = 0
             AND redirect.losingEventId IS NULL
             AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL
           ORDER BY CASE m.inviteState
                      WHEN 'PENDING' THEN 0 WHEN 'JOINING' THEN 0 WHEN 'FAILED' THEN 0 ELSE 1
                    END,
                    m.serverTime DESC, m.timelineOrder DESC, m.id DESC""",
    )
    fun observeInvitations(): Flow<List<InvitationEventRow>>

    @Query("SELECT MIN(observedAt) FROM event_observations WHERE timelineEventId = :eventId")
    suspend fun firstObservedAt(eventId: TimelineEventId): Long?

    @Query(
        """SELECT m.* FROM messages m JOIN buffers b ON b.id = m.bufferId
           WHERE m.bufferId = :bufferId AND m.id != :excludeEventId AND $AFTER_NOTIFICATION_MUTE
              AND isSelf = 0 AND failed = 0 AND (
                  serverTime > :afterTime OR (serverTime = :afterTime AND (
                      timelineOrder > COALESCE((SELECT timelineOrder FROM messages WHERE id = :afterEventId), :afterEventId)
                      OR (timelineOrder = COALESCE((SELECT timelineOrder FROM messages WHERE id = :afterEventId), :afterEventId)
                          AND m.id > :afterEventId)
                  ))
              )
             AND kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
             AND notificationEligible = 1
             AND $MESSAGE_NOT_BLOCKED
             AND (COALESCE(suppressedSignals, 0) & $SUPPRESS_NOTIFICATIONS) = 0
             AND (:hasMention IS NULL OR (directMention = 1 OR keywordMatch IS 'ALERT') = :hasMention)
           ORDER BY serverTime DESC, timelineOrder DESC, m.id DESC
           LIMIT :limit""",
    )
    suspend fun recentNotifiable(
        bufferId: Long,
        afterTime: Long,
        afterEventId: TimelineEventId,
        excludeEventId: Long,
        limit: Int,
        hasMention: Boolean?,
    ): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId AND eventKey = :eventKey LIMIT 1")
    suspend fun byEventKey(
        bufferId: Long,
        eventKey: String,
    ): MessageEntity?

    @Query(
        """UPDATE messages SET inviteState = :toState
           WHERE id = :id AND inviteState = :fromState""",
    )
    suspend fun compareAndSetInviteState(
        id: Long,
        fromState: InviteState,
        toState: InviteState,
    ): Int

    @Query("UPDATE messages SET inviteState = :state WHERE id = :id")
    suspend fun setInviteState(
        id: Long,
        state: InviteState,
    )

    @Query(
        """UPDATE messages SET inviteState = 'DISMISSED'
           WHERE id = :id AND inviteState IN ('PENDING', 'JOINING', 'FAILED')""",
    )
    suspend fun dismissInvite(id: Long): Int

    @Query(
        """SELECT id FROM messages WHERE bufferId = :bufferId AND kind = 'INVITE'
           AND inviteState IN ('PENDING', 'JOINING', 'FAILED')""",
    )
    suspend fun actionableInviteIds(bufferId: Long): List<Long>

    @Query(
        """UPDATE messages SET inviteState = 'JOINED'
           WHERE bufferId = :bufferId AND kind = 'INVITE'
           AND inviteState IN ('PENDING', 'JOINING', 'FAILED')""",
    )
    suspend fun markInvitesJoined(bufferId: Long): Int

    @Query(
        """UPDATE messages SET inviteState = 'FAILED', text = text || ' — Join failed: ' || :reason
           WHERE id = :id AND kind = 'INVITE' AND inviteState = 'JOINING'""",
    )
    suspend fun failInvite(
        id: Long,
        reason: String,
    ): Int

    @Query(
        """UPDATE messages SET inviteState = 'FAILED', text = text || ' — Join failed: ' || :reason
           WHERE bufferId = :bufferId AND kind = 'INVITE' AND inviteState = 'JOINING'""",
    )
    suspend fun failJoiningInvites(
        bufferId: Long,
        reason: String,
    ): Int

    @Query(
        """UPDATE messages SET inviteState = 'FAILED', text = text || ' — Join failed: ' || :reason
           WHERE kind = 'INVITE' AND inviteState = 'JOINING'
           AND bufferId IN (SELECT id FROM buffers WHERE networkId = :networkId)""",
    )
    suspend fun failJoiningInvitesForNetwork(
        networkId: Long,
        reason: String,
    ): Int

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId AND pendingLabel = :label")
    suspend fun byPendingLabel(
        bufferId: Long,
        label: String,
    ): MessageEntity?

    @Query(
        """SELECT m.* FROM messages m
           JOIN buffers b ON b.id = m.bufferId
           WHERE b.networkId = :networkId
             AND m.pendingLabel = :label
             AND m.composerDelivery IS NOT 'QUEUED'
             AND m.msgid IS NULL
             AND m.failed = 0
           LIMIT 1""",
    )
    suspend fun pendingByNetworkLabel(
        networkId: Long,
        label: String,
    ): MessageEntity?

    @Query(
        """SELECT * FROM messages
           WHERE bufferId = :bufferId AND pendingLabel IS NOT NULL AND msgid IS NULL AND failed = 0
             AND composerDelivery IS NOT 'QUEUED'
           ORDER BY id DESC LIMIT 1""",
    )
    suspend fun latestPendingRow(bufferId: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE id IN (:eventIds) ORDER BY id")
    suspend fun byIds(eventIds: List<TimelineEventId>): List<MessageEntity>

    @Query(
        """UPDATE messages SET failed = 1,
               composerDelivery = CASE WHEN :uncertain AND composerDelivery = 'SENDING' THEN 'UNCERTAIN' ELSE NULL END
           WHERE bufferId = :bufferId AND pendingLabel = :label AND msgid IS NULL AND failed = 0
             AND composerDelivery IS NOT 'QUEUED'""",
    )
    suspend fun failIfStillPending(
        bufferId: Long,
        label: String,
        uncertain: Boolean = false,
    ): Int

    // Mark the most recent un-echoed self-send in this buffer failed. Used when the server
    // rejects a send with a "not in channel" / "cannot send" numeric (403/404/442) that
    // carries no label to correlate with a specific pending row.
    @Query(
        """UPDATE messages SET failed = 1, composerDelivery = NULL
           WHERE id = (
             SELECT id FROM messages
             WHERE bufferId = :bufferId AND pendingLabel IS NOT NULL AND msgid IS NULL AND failed = 0
               AND composerDelivery IS NOT 'QUEUED'
             ORDER BY id DESC LIMIT 1
           )""",
    )
    suspend fun failLatestPending(bufferId: Long): Int

    @Query(
        """UPDATE messages SET failed = 1
           WHERE id IN (:eventIds) AND pendingLabel IS NOT NULL AND msgid IS NULL
             AND composerDelivery IS NOT 'QUEUED'""",
    )
    suspend fun failPending(eventIds: List<TimelineEventId>): Int

    @Query(
        """UPDATE messages SET pendingLabel = :label, failed = 0,
               composerDelivery = CASE WHEN composerDestination IS NOT NULL THEN 'QUEUED' END,
               composerDeadline = :composerDeadline,
               composerMembershipCycle = CASE WHEN composerMembershipCycle IS NOT NULL
                   THEN (SELECT membershipCycle FROM buffers WHERE buffers.id = messages.bufferId) END
           WHERE id = :eventId AND isSelf = 1 AND failed = 1 AND msgid IS NULL""",
    )
    suspend fun beginRetry(
        eventId: TimelineEventId,
        label: String,
        composerDeadline: Long?,
    ): Int

    @Query(
        """SELECT DISTINCT b.networkId FROM messages m
           JOIN buffers b ON b.id = m.bufferId
           WHERE m.pendingLabel IS NOT NULL AND m.msgid IS NULL AND m.failed = 0
             AND m.composerDelivery IS NOT 'QUEUED'
           ORDER BY b.networkId""",
    )
    suspend fun pendingNetworkIds(): List<Long>

    @Query(
        """UPDATE messages SET failed = 1,
               composerDelivery = CASE WHEN composerDelivery = 'SENDING' THEN 'UNCERTAIN' END
           WHERE pendingLabel IS NOT NULL AND msgid IS NULL AND failed = 0 AND composerDelivery IS NOT 'QUEUED'
             AND bufferId IN (SELECT id FROM buffers WHERE networkId = :networkId)""",
    )
    suspend fun recoverInterruptedPending(networkId: Long): Int

    @Query(
        """UPDATE messages SET pendingLabel = NULL, failed = 0, composerDelivery = NULL, composerDeadline = NULL,
               composerDestination = NULL, composerMembershipCycle = NULL, composerOriginal = NULL
           WHERE bufferId = :bufferId AND pendingLabel = :label AND msgid IS NULL
             AND composerDelivery IS NOT 'QUEUED'""",
    )
    suspend fun confirmIfStillPending(
        bufferId: Long,
        label: String,
    ): Int

    @Query(
        """SELECT b.networkId, MIN(m.composerDeadline) AS deadline FROM messages m JOIN buffers b ON b.id = m.bufferId
           WHERE m.composerDelivery = 'QUEUED' GROUP BY b.networkId ORDER BY b.networkId""",
    )
    fun observeQueuedNetworks(): Flow<List<QueuedComposerNetwork>>

    @Query(
        """UPDATE messages SET composerDelivery = 'BLOCKED', failed = 1
           WHERE composerDelivery = 'QUEUED' AND composerDeadline <= :now""",
    )
    suspend fun expireQueued(now: Long)

    @Query(
        """SELECT m.* FROM messages m JOIN buffers b ON b.id = m.bufferId
           WHERE m.composerDelivery = 'QUEUED' AND b.networkId = :networkId ORDER BY m.id""",
    )
    fun observeQueuedMessages(networkId: Long): Flow<List<MessageEntity>>

    @Query(
        """UPDATE messages SET composerDelivery = 'SENDING', sender = :nick, normalizedActor = :normalizedNick
           WHERE id = :id AND pendingLabel = :label AND composerDelivery = 'QUEUED' AND composerDeadline > :now
             AND NOT EXISTS (
                 SELECT 1 FROM messages earlier WHERE earlier.composerDelivery = 'QUEUED'
                   AND earlier.bufferId = messages.bufferId AND earlier.id < :id
             )""",
    )
    suspend fun claimQueued(
        id: Long,
        label: String,
        nick: String,
        normalizedNick: String,
        now: Long,
    ): Int

    @Query(
        """UPDATE messages SET composerDelivery = 'QUEUED'
           WHERE id = :id AND pendingLabel = :label AND composerDelivery = 'SENDING'""",
    )
    suspend fun releaseUnwritten(
        id: Long,
        label: String,
    )

    @Query(
        """UPDATE messages SET composerDelivery = 'BLOCKED', failed = 1
           WHERE bufferId = :bufferId AND composerDelivery = 'QUEUED'
             AND (:label IS NULL OR pendingLabel = :label)""",
    )
    suspend fun blockQueued(
        bufferId: Long,
        label: String?,
    )

    @Update
    suspend fun update(m: MessageEntity)

    @Query("SELECT MAX(serverTime) FROM messages WHERE bufferId = :bufferId")
    suspend fun newestTime(bufferId: Long): Long?

    @Query(
        """SELECT normalizedActor AS nick, MAX(serverTime) AS lastSpokeAt
           FROM messages
           WHERE bufferId = :bufferId AND isSelf = 0
             AND kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
           GROUP BY normalizedActor""",
    )
    fun observeLastSpoke(bufferId: Long): Flow<List<LastSpokeRow>>

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1")
    suspend fun newestMessage(bufferId: RoomId): MessageEntity?

    @Query(
        """SELECT serverTime, id AS eventId, timelineOrder
           FROM messages WHERE bufferId = :bufferId AND serverTime > 0
             AND (serverTime, timelineOrder, id) <= (:serverTime, :timelineOrder, :eventId)
             AND (COALESCE(suppressedSignals, 0) & $SUPPRESS_UNREAD) = 0
           ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1""",
    )
    suspend fun viewportReadAnchorAtOrBefore(
        bufferId: RoomId,
        serverTime: Long,
        timelineOrder: Long,
        eventId: TimelineEventId,
    ): TimelineAnchor?

    @Query("SELECT MIN(serverTime) FROM messages WHERE bufferId = :bufferId")
    suspend fun oldestTime(bufferId: Long): Long?

    @Query(
        """SELECT m.msgid,
                  CASE WHEN m.serverTimeAuthoritative = 1 THEN m.serverTime ELSE NULL END AS serverTime
           FROM messages m
           WHERE m.bufferId = :bufferId
             AND (m.msgid IS NOT NULL OR m.serverTimeAuthoritative = 1)
           ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 1""",
    )
    suspend fun latestBoundary(bufferId: Long): MessageBoundaryRow?

    @Query(
        """SELECT m.msgid,
                  CASE WHEN m.serverTimeAuthoritative = 1 THEN m.serverTime ELSE NULL END AS serverTime
           FROM messages m
           WHERE m.bufferId = :bufferId
             AND (m.msgid IS NOT NULL OR m.serverTimeAuthoritative = 1)
           ORDER BY m.serverTime ASC, m.timelineOrder ASC, m.id ASC LIMIT 1""",
    )
    suspend fun oldestBoundary(bufferId: Long): MessageBoundaryRow?

    @Query("SELECT COUNT(*) FROM messages WHERE bufferId = :bufferId")
    suspend fun countForBuffer(bufferId: Long): Int

    @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE bufferId = :bufferId AND kind IN ('PRIVMSG', 'NOTICE', 'ACTION'))")
    suspend fun hasStoredChat(bufferId: Long): Boolean

    @Query(
        """SELECT b.id AS bufferId,
                   CASE WHEN b.type = 'SERVER' THEN b.name ELSE b.displayName END AS target,
                  m.serverTime AS timestamp, m.id AS eventId
           FROM buffers b JOIN messages m ON m.id = (
               SELECT newest.id FROM messages newest
               WHERE newest.bufferId = b.id AND newest.isSelf = 0
                 AND newest.kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
               ORDER BY newest.serverTime DESC, newest.timelineOrder DESC, newest.id DESC LIMIT 1
           )
           WHERE b.id IN (:bufferIds) AND b.type != 'SERVER'""",
    )
    suspend fun latestIncomingMarkers(bufferIds: List<Long>): List<BufferReadMarkerRow>

    @Query(
        """SELECT id AS eventId, serverTime AS timestamp
           FROM messages WHERE bufferId = :bufferId AND serverTimeAuthoritative = 1
             AND kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
             AND (serverTime < :serverTime OR (serverTime = :serverTime AND (
                 timelineOrder < COALESCE((SELECT timelineOrder FROM messages WHERE id = :eventId), :eventId)
                 OR (timelineOrder = COALESCE((SELECT timelineOrder FROM messages WHERE id = :eventId), :eventId)
                     AND id <= :eventId)
             )))
           ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1""",
    )
    suspend fun authoritativeChatAtOrBefore(
        bufferId: RoomId,
        serverTime: Long,
        eventId: TimelineEventId,
    ): TimelineBoundaryRow?

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId AND msgid = :msgid LIMIT 1")
    suspend fun byMsgid(
        bufferId: Long,
        msgid: String,
    ): MessageEntity?

    @Query("SELECT * FROM messages WHERE bufferId = :bufferId AND dedupKey = :dedupKey LIMIT 1")
    suspend fun byDedupKey(
        bufferId: Long,
        dedupKey: String,
    ): MessageEntity?

    /**
     * At most two durable incoming rows matching a msgid-less live representation. Account and
     * reply tags are deliberately excluded: bouncers may add or strip those optional tags between
     * live and history delivery. Returning two lets EventProcessor reject an ambiguous match
     * instead of merging legitimately repeated text.
     */
    @Query(
        """SELECT * FROM messages WHERE bufferId = :bufferId AND isSelf = 0 AND msgid IS NOT NULL
          AND sender = :sender AND kind = :kind AND text = :text
          AND serverTime BETWEEN :lo AND :hi
          ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 2""",
    )
    suspend fun findDurableIncomingCandidates(
        bufferId: Long,
        sender: String,
        kind: MessageKind,
        text: String,
        lo: Long,
        hi: Long,
    ): List<MessageEntity>

    /** Casefold fallback for servers that change nick casing between live and history delivery. */
    @Query(
        """SELECT * FROM messages WHERE bufferId = :bufferId AND isSelf = 0 AND msgid IS NOT NULL
          AND kind = :kind AND text = :text
          AND serverTime BETWEEN :lo AND :hi
          ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 8""",
    )
    suspend fun findDurableIncomingCandidatesByText(
        bufferId: Long,
        kind: MessageKind,
        text: String,
        lo: Long,
        hi: Long,
    ): List<MessageEntity>

    /** Prefer the canonical local reply target, falling back to a server msgid in the same room. */
    @Query(
        """SELECT m.* FROM messages m WHERE $MESSAGE_NOT_BLOCKED AND m.id = COALESCE(
               (SELECT id FROM messages WHERE bufferId = :bufferId AND id = COALESCE(
                   (SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId),
                   :eventId
               )),
               (SELECT id FROM messages WHERE bufferId = :bufferId AND msgid = :msgid LIMIT 1)
           ) LIMIT 1""",
    )
    fun observeReplyTarget(
        bufferId: Long,
        eventId: Long?,
        msgid: String?,
    ): Flow<MessageEntity?>

    /**
     * Observe a single local row's server msgid by primary key. Emits null while the row is still
     * pending (own optimistic send not yet echoed) and the durable msgid once the echo promotes it
     * in place. Drives the deferred-reaction queue: a react tapped on a still-pending own message
     * waits on this flow until its msgid lands, then sends the TAGMSG.
     */
    @Query("SELECT msgid FROM messages WHERE id = :id LIMIT 1")
    fun observeMsgid(id: Long): Flow<String?>

    @Query(
        """SELECT msgid FROM messages WHERE id = COALESCE(
               (SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :id),
               :id
           ) LIMIT 1""",
    )
    fun observeCanonicalMsgid(id: Long): Flow<String?>

    /**
     * Newest local self row for [bufferId] matching [text], to collapse an un-labeled echo into a
     * pending/confirmed-local row (echo heuristic). A still-pending row (pendingLabel set)
     * is a local send awaiting THIS echo, so it matches regardless of the [lo]..[hi] window — its
     * serverTime is a device timestamp and cannot be compared to the server's echo time under clock
     * skew (would otherwise duplicate the self-send). Confirmed rows must fall inside the window so
     * an old identical self message isn't matched. Pending rows rank first. A suspend @Query runs
     * off the main thread and is transaction-safe (live onChat + HistoryBatch withTransaction).
     */
    @Query(
        """SELECT * FROM messages WHERE bufferId = :bufferId AND isSelf = 1 AND text = :text
          AND composerDelivery IS NOT 'QUEUED' AND composerDelivery IS NOT 'BLOCKED'
          AND (pendingLabel IS NOT NULL OR serverTime BETWEEN :lo AND :hi)
          ORDER BY (pendingLabel IS NOT NULL) DESC, serverTime DESC, timelineOrder DESC, id DESC LIMIT 1""",
    )
    suspend fun findSelfEchoCandidate(
        bufferId: Long,
        text: String,
        lo: Long,
        hi: Long,
    ): MessageEntity?

    /**
     * Newest self row in [bufferId] matching [text] that still lacks a durable server msgid, used to
     * reconcile a msgid-BEARING self arrival (a CHATHISTORY replay, or a delayed echo) onto the local
     * row it belongs to when the plain time-window heuristic missed it. A msgid-less self row is one
     * whose confirming echo never carried a draft/msgid, so it is definitively still awaiting its
     * durable identity; matching by (isSelf, text) regardless of time is therefore safe — a genuinely
     * distinct second self-send would already carry its OWN msgid (its own echo confirmed it) and so
     * would not be returned here. This is the last-resort collapse before a fresh insert (goguma-style
     * msgid promotion). Suspend @Query → runs off the main thread and is transaction-safe.
     */
    @Query(
        """SELECT * FROM messages WHERE bufferId = :bufferId AND isSelf = 1 AND text = :text
          AND composerDelivery IS NOT 'QUEUED' AND composerDelivery IS NOT 'BLOCKED'
          AND msgid IS NULL ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1""",
    )
    suspend fun findSelfMsgidlessCandidate(
        bufferId: Long,
        text: String,
    ): MessageEntity?

    @Query(
        """UPDATE buffers SET
               localReadAnchorTime = (SELECT serverTime FROM messages
                   WHERE bufferId = buffers.id AND id != :id AND
                     (serverTime < :serverTime OR (serverTime = :serverTime AND (
                         timelineOrder < COALESCE((SELECT timelineOrder FROM messages WHERE id = :id), :id)
                         OR (timelineOrder = COALESCE((SELECT timelineOrder FROM messages WHERE id = :id), :id)
                             AND id < :id)
                     )))
                   ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1),
               localReadAnchorEventId = (SELECT id FROM messages
                   WHERE bufferId = buffers.id AND id != :id AND
                     (serverTime < :serverTime OR (serverTime = :serverTime AND (
                         timelineOrder < COALESCE((SELECT timelineOrder FROM messages WHERE id = :id), :id)
                         OR (timelineOrder = COALESCE((SELECT timelineOrder FROM messages WHERE id = :id), :id)
                             AND id < :id)
                     )))
                   ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1)
           WHERE localReadAnchorEventId = :id""",
    )
    suspend fun fallbackReadAnchorBeforeDelete(
        id: TimelineEventId,
        serverTime: Long,
    )

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Transaction
    suspend fun deleteFailedWithAnchorFallback(id: TimelineEventId): Long? {
        val event = byCanonicalId(id) ?: return null
        if (!event.isSelf || !event.failed || event.msgid != null) return null
        fallbackReadAnchorBeforeDelete(event.id, event.serverTime)
        deleteById(event.id)
        return event.bufferId
    }

    /** 0-based reverse-list index: strict complement of pagingSource ORDER BY serverTime DESC, timelineOrder DESC, id DESC. */
    @Query(
        """SELECT COUNT(*) FROM messages WHERE bufferId = :bufferId
          AND (serverTime > :serverTime OR (serverTime = :serverTime AND (
              timelineOrder > COALESCE((SELECT timelineOrder FROM messages WHERE id = :id), :id)
              OR (timelineOrder = COALESCE((SELECT timelineOrder FROM messages WHERE id = :id), :id)
                  AND id > :id)
          )))""",
    )
    suspend fun countNewerThan(
        bufferId: Long,
        serverTime: Long,
        id: Long,
    ): Int

    /**
     * Server time of the OLDEST message from someone else (isSelf = 0) newer than [after], or null
     * if none. Anchors the "new messages" divider + unread badge to real incoming messages: your own
     * sent messages must never trip the unread UI, since you have obviously read what you just sent.
     */
    @Query(
        """SELECT MIN(serverTime) FROM messages WHERE bufferId = :bufferId AND isSelf = 0 AND serverTime > :after
           AND (COALESCE(suppressedSignals, 0) & $SUPPRESS_UNREAD) = 0""",
    )
    suspend fun firstUnreadOtherTime(
        bufferId: Long,
        after: Long,
    ): Long?

    // FTS4 external-content search over (text, sender). The repository binds a sanitized prefix query.
    @Query(
        """
        $SEARCH_PROJECTION
        $SEARCH_FTS_JOIN
        $SEARCH_ROOMS
        WHERE f.messages_fts MATCH :query
          AND (:bufferId IS NULL OR m.bufferId = COALESCE($SEARCH_CANONICAL_BUFFER:bufferId), :bufferId))
          AND (:bufferId IS NOT NULL OR n.hiddenLocally = 0)
          AND $SEARCH_KINDS
        $SEARCH_TIME_ORDER, CASE WHEN :bufferId IS NOT NULL THEN m.timelineOrder END DESC, $SEARCH_ID_LIMIT
        """,
    )
    fun search(
        query: String,
        bufferId: Long?,
    ): Flow<List<SearchHit>>

    @RawQuery
    suspend fun searchFiltered(query: SupportSQLiteQuery): List<SearchHit>

    @RawQuery
    suspend fun searchContentCandidates(query: SupportSQLiteQuery): List<SearchContentCandidate>

    @Query(
        """SELECT m.id, m.sender, m.text, m.serverTime, m.isSelf,
                  EXISTS (SELECT 1 FROM event_observations o WHERE o.timelineEventId = m.id
                          AND o.origin IN ('LIVE', 'LOCAL_SEND')) AS live
           FROM messages m JOIN buffers b ON b.id = m.bufferId
           WHERE b.networkId = :networkId AND lower(b.name) = 'bouncerserv'
           ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 100""",
    )
    fun observeBouncerTranscript(networkId: Long): Flow<List<BouncerTranscriptRow>>
}

/**
 * One message plus its conversation tag and the identity columns needed to apply
 * [io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy] to a row from an unknown network.
 */
data class RetainedGalleryRow(
    @Embedded val message: MessageEntity,
    val displayFilename: String?,
)

data class SearchContentCandidate(
    @Embedded val hit: SearchHit,
    val displayFilename: String?,
)

data class SearchHit(
    @Embedded val message: MessageEntity,
    val bufferDisplayName: String,
    val networkName: String,
    val bufferType: BufferType,
    val networkId: Long,
    val avatarOverrideModel: String? = null,
    val caseMapping: String? = null,
    val chanTypes: String? = null,
    @Embedded(prefix = "activity_reaction_") val activityReaction: ActivityReaction? = null,
)

data class ActivityReaction(
    val id: Long,
    val at: Long,
    val sender: String,
    val account: String?,
    val emoji: String,
)

data class HistoryPageMessageRow(
    val requestedId: TimelineEventId,
    val eventId: TimelineEventId,
    val msgid: String?,
    val serverTime: Long,
    val timelineOrder: Long,
)

data class MessageBoundaryRow(
    val msgid: String?,
    val serverTime: Long?,
)

data class TimelineBoundaryRow(
    val eventId: TimelineEventId,
    val timestamp: Long,
)

data class BouncerTranscriptRow(
    val id: Long,
    val sender: String,
    val text: String,
    val serverTime: Long,
    val isSelf: Boolean,
    val live: Boolean,
)

@Dao
interface ComposerDraftDao {
    @Query("SELECT * FROM composer_drafts WHERE roomId = :roomId")
    fun observe(roomId: RoomId): Flow<ComposerDraftEntity?>

    @Query("SELECT * FROM composer_drafts WHERE roomId = :roomId")
    suspend fun byRoom(roomId: RoomId): ComposerDraftEntity?

    @Query(
        """SELECT draft.* FROM buffers requested
           JOIN buffers canonical ON canonical.id = COALESCE(requested.redirectToRoomId, requested.id)
           JOIN composer_drafts draft ON draft.roomId = canonical.id
           WHERE requested.id = :roomId AND NOT canonical.dismissed""",
    )
    suspend fun byActiveRoom(roomId: RoomId): ComposerDraftEntity?

    @Query(
        """SELECT buffers.id AS requestedId, $GESTURE_CHAT_COLUMNS
           FROM composer_drafts draft
           JOIN buffers ON buffers.id = draft.roomId
           JOIN networks ON networks.id = buffers.networkId
           WHERE $ELIGIBLE_LOCAL_CHAT AND $OTHER_LOCAL_CHAT
           ORDER BY draft.updatedAt DESC, draft.roomId DESC
           LIMIT :limit""",
    )
    suspend fun unfinishedReplies(
        currentRoomId: RoomId?,
        limit: Int,
    ): List<GestureChatRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: ComposerDraftEntity)

    @Query("DELETE FROM composer_drafts WHERE roomId = :roomId")
    suspend fun delete(roomId: RoomId): Int

    @Query(
        """DELETE FROM composer_drafts WHERE roomId = :roomId AND text = :text
           AND updatedAt = :updatedAt AND (
               replyToEventId = :replyToEventId OR
               (replyToEventId IS NULL AND :replyToEventId IS NULL)
           )""",
    )
    suspend fun deleteIfUnchanged(
        roomId: RoomId,
        text: String,
        replyToEventId: TimelineEventId?,
        updatedAt: Long,
    ): Int

    @Query(
        """UPDATE composer_drafts SET replyToEventId = :winnerId
           WHERE replyToEventId = :loserId""",
    )
    suspend fun repointReplies(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )
}

private const val NORMALIZED_MEMBER_NICK =
    """CASE :caseMapping
        WHEN 'rfc1459' THEN lower(replace(replace(replace(replace(members.nick, '[', '{'), ']', '}'), '\', '|'), '^', '~'))
        WHEN 'rfc1459-strict' THEN lower(replace(replace(replace(members.nick, '[', '{'), ']', '}'), '\', '|'))
        ELSE lower(members.nick)
       END"""

private const val VISIBLE_BOT_MEMBERSHIP =
    """SELECT 1 FROM members JOIN buffers ON buffers.id = members.bufferId
       WHERE buffers.networkId = :networkId AND members.isBot = 1 AND $NORMALIZED_MEMBER_NICK = :nick"""

@Dao
interface MemberDao {
    @Query("SELECT * FROM members WHERE bufferId = :bufferId")
    fun observe(bufferId: Long): Flow<List<MemberEntity>>

    // Nick-only projection. Mention coloring observes the roster eagerly on every chat open, so it
    // must not materialize whole member rows for a busy channel.
    @Query("SELECT nick FROM members WHERE bufferId = :bufferId")
    fun observeNicks(bufferId: Long): Flow<List<String>>

    @Query("SELECT * FROM members WHERE bufferId = :bufferId")
    suspend fun allNow(bufferId: Long): List<MemberEntity>

    // Wrapped to start with SELECT: Android sends any other leading keyword to the writer's connection.
    @Query(
        """SELECT * FROM (WITH candidates(nick) AS (
               SELECT m.nick FROM members m
               JOIN buffers b ON b.id = m.bufferId
               WHERE b.networkId = :networkId AND b.redirectToRoomId IS NULL
               UNION ALL
               SELECT b.displayName FROM buffers b
               WHERE b.networkId = :networkId AND b.type = 'QUERY'
                 AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL
           ), normalized(nick, identityKey) AS (
               SELECT nick,
                   CASE :caseMapping
                       WHEN 'rfc1459' THEN lower(replace(replace(replace(replace(nick, '[', '{'), ']', '}'), '\', '|'), '^', '~'))
                       WHEN 'rfc1459-strict' THEN lower(replace(replace(replace(nick, '[', '{'), ']', '}'), '\', '|'))
                       ELSE lower(nick)
                   END
               FROM candidates
           )
           SELECT MIN(nick) AS nick FROM normalized
           WHERE identityKey LIKE :pattern ESCAPE '\' AND identityKey != :selfKey
           GROUP BY identityKey
           ORDER BY identityKey, nick
           LIMIT :limit)""",
    )
    fun observeNickSuggestions(
        networkId: Long,
        pattern: String,
        selfKey: String,
        caseMapping: String,
        limit: Int,
    ): Flow<List<String>>

    @Query(
        """SELECT m.bufferId FROM members m
           JOIN buffers b ON b.id = m.bufferId
           WHERE b.networkId = :networkId AND m.nick = :nick""",
    )
    suspend fun bufferIdsForNick(
        networkId: Long,
        nick: String,
    ): List<Long>

    @Query("DELETE FROM members WHERE bufferId = :bufferId")
    suspend fun clear(bufferId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(members: List<MemberEntity>)

    // Atomic member snapshot swap (NAMES replay): clear then bulk-insert in one transaction.
    @Transaction
    suspend fun replaceAll(
        bufferId: Long,
        members: List<MemberEntity>,
    ) {
        clear(bufferId)
        insertAll(members)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(m: MemberEntity)

    @Query(
        """UPDATE members SET isBot = :isBot WHERE isBot != :isBot AND
           $NORMALIZED_MEMBER_NICK = :nick AND bufferId IN (SELECT id FROM buffers WHERE networkId = :networkId)""",
    )
    suspend fun setBot(
        networkId: Long,
        nick: String,
        caseMapping: String,
        isBot: Boolean,
    )

    @Query("UPDATE members SET isBot = 0 WHERE isBot = 1 AND bufferId IN (SELECT id FROM buffers WHERE networkId = :networkId)")
    suspend fun clearBots(networkId: Long)

    @Query("SELECT nick FROM members WHERE bufferId = :bufferId AND isBot = 1")
    suspend fun botNicks(bufferId: Long): List<String>

    @Query("SELECT EXISTS($VISIBLE_BOT_MEMBERSHIP)")
    suspend fun hasVisibleBot(
        networkId: Long,
        nick: String,
        caseMapping: String,
    ): Boolean

    @Query("DELETE FROM members WHERE bufferId = :bufferId AND nick = :nick")
    suspend fun remove(
        bufferId: Long,
        nick: String,
    )

    @Query("DELETE FROM members WHERE bufferId = :bufferId AND $NORMALIZED_MEMBER_NICK = :nick")
    suspend fun removeFolded(
        bufferId: Long,
        nick: String,
        caseMapping: String,
    )
}

@Dao
interface ReactionDao {
    @Query("SELECT * FROM reactions WHERE bufferId = :bufferId AND targetMsgid IN (:msgids)")
    fun observeFor(
        bufferId: Long,
        msgids: List<String>,
    ): Flow<List<ReactionEntity>>

    // Buffer-scoped observe with no per-msgid IN(...) list. Scrolling back accumulates >999 loaded
    // msgids, which would overflow SQLite's bind-variable limit in observeFor and crash; scoping by
    // bufferId keeps one stable query and the repository filters to the visible window in memory
    // . A buffer's reaction table is small relative to its message history.
    @Query("SELECT * FROM reactions WHERE bufferId = :bufferId")
    fun observeForBuffer(bufferId: Long): Flow<List<ReactionEntity>>

    @Query(
        """SELECT * FROM reactions
           WHERE bufferId = :bufferId AND targetMsgid = :targetMsgid
             AND actorKey IN (:actorKeys) AND emoji = :emoji
           ORDER BY id LIMIT 1""",
    )
    suspend fun find(
        bufferId: Long,
        targetMsgid: String,
        actorKeys: List<String>,
        emoji: String,
    ): ReactionEntity?

    @Query(
        """SELECT * FROM reactions
           WHERE bufferId = :roomId AND targetMsgid = :msgid AND actorKey = :actorKey AND emoji = :emoji""",
    )
    suspend fun findExact(
        roomId: RoomId,
        msgid: String,
        actorKey: String,
        emoji: String,
    ): ReactionEntity?

    @Query(
        """SELECT * FROM reactions
           WHERE bufferId = :roomId AND targetMsgid = :targetMsgid AND emoji = :emoji
             AND activityEventMsgid = :eventMsgid
             AND (targetEventId IS NULL OR :parentId IS NULL OR targetEventId = :parentId)
             AND ((actorKey LIKE 'nick:%' AND :actorKey LIKE 'account:%')
               OR (actorKey LIKE 'account:%' AND :actorKey LIKE 'nick:%'))
           ORDER BY id LIMIT 1""",
    )
    suspend fun findPromotedDelivery(
        roomId: RoomId,
        targetMsgid: String,
        emoji: String,
        eventMsgid: String,
        parentId: TimelineEventId?,
        actorKey: String,
    ): ReactionEntity?

    @Query(
        """SELECT * FROM reactions
           WHERE bufferId = :bufferId AND targetMsgid = :targetMsgid
             AND actorKey IN (:actorKey, :nickKey, :promotedKey) AND emoji = :emoji
           ORDER BY id""",
    )
    suspend fun matchingActors(
        bufferId: RoomId,
        targetMsgid: String,
        actorKey: String,
        nickKey: String,
        promotedKey: String?,
        emoji: String,
    ): List<ReactionEntity>

    @Insert
    suspend fun insert(reaction: ReactionEntity)

    @Update
    suspend fun update(reaction: ReactionEntity)

    @Query("DELETE FROM reactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Transaction
    suspend fun upsert(
        r: ReactionEntity,
        nickKey: String = r.actorKey,
    ) {
        val promoted = promotedDelivery(r, r.bufferId)
        val actorKey = if (promoted != null && r.actorKey.startsWith("nick:")) promoted.actorKey else r.actorKey
        val existing = matchingActors(r.bufferId, r.targetMsgid, actorKey, nickKey, promoted?.actorKey, r.emoji)
        if (existing.isEmpty()) {
            insert(r)
            return
        }
        var firstActivity: ReactionEntity? = null
        var latestActivity: ReactionEntity? = null
        for (row in existing) {
            if (row.activityAt == null || !r.sharesTargetWith(row)) continue
            if (firstActivity == null) firstActivity = row
            latestActivity = latestActivity?.latestOccurrence(row) ?: row
        }
        val retained = firstActivity ?: existing.firstOrNull { it.actorKey == actorKey } ?: existing.first()
        existing.forEach { if (it.id != retained.id) deleteById(it.id) }
        val activity = latestActivity?.latestOccurrence(r, arrivingLive = true) ?: r
        val updated = r.withTargetAndActivity(retained.id, r.targetEventId ?: retained.targetEventId, activity, actorKey)
        if (updated != retained) update(updated)
    }

    @Query("SELECT * FROM reactions WHERE bufferId = :bufferId ORDER BY id")
    suspend fun forRoom(bufferId: RoomId): List<ReactionEntity>

    /** Part of the caller's canonical room merge transaction. */
    suspend fun mergeRooms(
        loserId: RoomId,
        winnerId: RoomId,
    ) {
        forRoom(loserId).forEach { moveToRoom(it, winnerId) }
    }

    @Query(
        """SELECT * FROM reactions
           WHERE bufferId IN (SELECT id FROM buffers WHERE networkId = :networkId)
             AND ((targetMsgid = :msgid AND targetEventId IS NULL)
               OR (targetEventId = :parentId
                 AND (bufferId != :parentRoomId OR :redacted OR (NOT :eligible AND activityAt IS NOT NULL))))
           ORDER BY bufferId != :parentRoomId, id""",
    )
    suspend fun targetsToResolve(
        networkId: Long,
        msgid: String,
        parentId: TimelineEventId,
        parentRoomId: RoomId,
        eligible: Boolean,
        redacted: Boolean,
    ): List<ReactionEntity>

    /** Part of the caller's mutation transaction. Attach provisional rows only to their exact network target. */
    suspend fun resolveTarget(
        networkId: Long,
        msgid: String,
        parent: TimelineEventEntity,
    ) {
        val eligible = parent.canReceiveReactionActivity
        val redacted = parent.kind == MessageKind.REDACTED
        targetsToResolve(networkId, msgid, parent.id, parent.bufferId, eligible, redacted).forEach { row ->
            if (redacted) {
                deleteById(row.id)
            } else {
                val resolved = row.withTargetAndActivity(row.id, parent.id, row.takeIf { eligible })
                if (row.bufferId == parent.bufferId) {
                    update(resolved)
                } else {
                    moveToRoom(resolved, parent.bufferId, resolvingTarget = true)
                }
            }
        }
    }

    private suspend fun promotedDelivery(
        reaction: ReactionEntity,
        roomId: RoomId,
    ): ReactionEntity? {
        val eventMsgid = reaction.activityEventMsgid ?: return null
        return findPromotedDelivery(roomId, reaction.targetMsgid, reaction.emoji, eventMsgid, reaction.targetEventId, reaction.actorKey)
    }

    private suspend fun moveToRoom(
        original: ReactionEntity,
        roomId: RoomId,
        resolvingTarget: Boolean = false,
    ) {
        val duplicate = promotedDelivery(original, roomId)
        val incoming =
            if (duplicate == null) {
                original
            } else {
                // Only these two storage keys are backed by the same wire addition.
                val activity = if (original.id < duplicate.id) original.latestOccurrence(duplicate) else duplicate.latestOccurrence(original)
                val account = if (original.actorKey.startsWith("account:")) original else duplicate
                deleteById(if (activity.id == original.id) duplicate.id else original.id)
                account.withTargetAndActivity(activity.id, original.targetEventId ?: duplicate.targetEventId, activity)
            }
        val resident = findExact(roomId, incoming.targetMsgid, incoming.actorKey, incoming.emoji)?.takeUnless { it.id == incoming.id }
        if (resident == null) {
            update(incoming.copy(bufferId = roomId))
            return
        }
        // A provisional route must never transfer activity between two distinct attached targets.
        val sameTarget = incoming.sharesTargetWith(resident)
        if (!sameTarget && resolvingTarget) {
            deleteById(resident.id)
            update(incoming.copy(bufferId = roomId))
            return
        }
        val firstActivity =
            when {
                !sameTarget || incoming.activityAt == null -> resident.takeIf { it.activityAt != null }
                resident.activityAt == null || incoming.id < resident.id -> incoming
                else -> resident
            }
        val activity =
            if (sameTarget && firstActivity != null) {
                firstActivity.latestOccurrence(if (firstActivity.id == incoming.id) resident else incoming)
            } else {
                firstActivity
            }
        val retainedId = firstActivity?.id ?: resident.id
        deleteById(if (retainedId == resident.id) incoming.id else resident.id)
        val merged =
            resident.withTargetAndActivity(retainedId, resident.targetEventId ?: incoming.targetEventId, activity)
        if (merged != resident) update(merged)
    }

    @Query("DELETE FROM reactions WHERE bufferId = :bufferId AND targetMsgid = :targetMsgid")
    suspend fun deleteForTarget(
        bufferId: Long,
        targetMsgid: String,
    )

    @Query(
        """DELETE FROM reactions
           WHERE bufferId = :bufferId AND targetMsgid = :targetMsgid
             AND actorKey = :actorKey AND emoji = :emoji""",
    )
    suspend fun delete(
        bufferId: Long,
        targetMsgid: String,
        actorKey: String,
        emoji: String,
    ): Int

    @Query(
        """DELETE FROM reactions
           WHERE bufferId = :bufferId AND targetMsgid = :targetMsgid
             AND actorKey IN (:actorKey, :nickKey) AND emoji = :emoji
             AND (:live OR activityAt IS NULL OR (activityHasWireTime AND activityAt < :historicalTime))""",
    )
    suspend fun deleteFromWire(
        bufferId: RoomId,
        targetMsgid: String,
        actorKey: String,
        nickKey: String,
        emoji: String,
        live: Boolean,
        historicalTime: Long?,
    )

    @Query(
        """DELETE FROM reactions
           WHERE bufferId = :bufferId AND targetMsgid = :targetMsgid AND emoji = :emoji
             AND actorKey >= :legacyPrefix AND actorKey < :legacyUpperBound""",
    )
    suspend fun deleteActorAliases(
        bufferId: Long,
        targetMsgid: String,
        legacyPrefix: String,
        legacyUpperBound: String,
        emoji: String,
    ): Int
}

private fun ReactionEntity.sharesTargetWith(other: ReactionEntity): Boolean = targetEventId == null || other.targetEventId == null || targetEventId == other.targetEventId

/** An untimed live arrival needs distinct wire IDs before it can supersede a stored occurrence. */
private fun ReactionEntity.latestOccurrence(
    other: ReactionEntity,
    arrivingLive: Boolean = false,
): ReactionEntity {
    val after = other.activityAt ?: return this
    val firstId = activityEventMsgid
    val nextId = other.activityEventMsgid
    if (firstId != null && nextId != null) {
        if (firstId == nextId) return if (other.activityIsBot && !activityIsBot) copy(activityIsBot = true) else this
        if (arrivingLive && !other.activityHasWireTime) return other
    }
    val before = activityAt ?: return this
    return if (activityHasWireTime && other.activityHasWireTime && after > before) other else this
}

private fun ReactionEntity.withTargetAndActivity(
    id: Long,
    targetEventId: TimelineEventId?,
    source: ReactionEntity?,
    actorKey: String = this.actorKey,
): ReactionEntity =
    copy(
        id = id,
        actorKey = actorKey,
        targetEventId = targetEventId,
        activityAt = source?.activityAt,
        activitySender = source?.activitySender,
        activityHasWireTime = source?.activityHasWireTime == true,
        activityEventMsgid = source?.activityEventMsgid,
        activityAccount = source?.activityAccount,
        activityIsBot = source?.activityIsBot == true,
    )

@Dao
interface UserDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(u: UserEntity)

    @Query("SELECT * FROM users WHERE networkId = :nid AND nick = :nick")
    suspend fun byNick(
        nid: Long,
        nick: String,
    ): UserEntity?

    @Query("SELECT * FROM users WHERE networkId = :nid AND nick = :nick")
    fun observeByNick(
        nid: Long,
        nick: String,
    ): Flow<UserEntity?>

    @Query("SELECT EXISTS(SELECT 1 FROM users WHERE networkId = :nid AND nick = :nick AND isBot = 1)")
    suspend fun isBot(
        nid: Long,
        nick: String,
    ): Boolean

    @Query("UPDATE users SET isBot = 0 WHERE networkId = :nid AND nick = :nick AND isBot = 1")
    suspend fun clearBot(
        nid: Long,
        nick: String,
    )

    @Query(
        """UPDATE users SET isBot = 0 WHERE networkId = :networkId AND nick = :nick AND isBot = 1
           AND NOT EXISTS ($VISIBLE_BOT_MEMBERSHIP)""",
    )
    suspend fun clearBotIfUnshared(
        networkId: Long,
        nick: String,
        caseMapping: String,
    )

    @Query("UPDATE users SET isBot = 0 WHERE networkId = :nid AND isBot = 1")
    suspend fun clearBots(nid: Long)

    @Query("DELETE FROM users WHERE networkId = :nid AND nick = :nick")
    suspend fun delete(
        nid: Long,
        nick: String,
    )

    /** Carry the cached identity attached to a nick while retaining any richer destination fields. */
    @Transaction
    suspend fun rekey(
        nid: Long,
        from: String,
        to: String,
    ) {
        if (from == to) return
        val source = byNick(nid, from)
        if (source == null) {
            clearBot(nid, to)
            return
        }
        val destination = byNick(nid, to)
        upsert(
            source.copy(
                nick = to,
                username = source.username ?: destination?.username,
                account = source.account ?: destination?.account,
                hostmask = source.hostmask ?: destination?.hostmask,
                realname = source.realname ?: destination?.realname,
            ),
        )
        delete(nid, from)
    }
}

@Dao
interface RoomAliasDao {
    @Query(
        """SELECT * FROM room_aliases
           WHERE networkId = :networkId AND namespace = :namespace AND value = :value""",
    )
    suspend fun byValue(
        networkId: Long,
        namespace: RoomAliasNamespace,
        value: String,
    ): RoomAliasEntity?

    @Query("SELECT * FROM room_aliases WHERE roomId = :roomId")
    suspend fun forRoom(roomId: RoomId): List<RoomAliasEntity>

    @Query("SELECT * FROM room_aliases ORDER BY networkId, roomId, namespace, value")
    suspend fun allNow(): List<RoomAliasEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(alias: RoomAliasEntity): Long

    @Query(
        """DELETE FROM room_aliases WHERE roomId = :roomId
           AND namespace IN ('VERIFIED_NICK', 'PROVISIONAL_NICK')""",
    )
    suspend fun deleteQueryAliases(roomId: RoomId)

    @Query(
        """DELETE FROM room_aliases
           WHERE networkId = :networkId AND namespace = :namespace AND value = :value""",
    )
    suspend fun deleteAlias(
        networkId: Long,
        namespace: RoomAliasNamespace,
        value: String,
    ): Int

    @Query("UPDATE room_aliases SET roomId = :winnerId WHERE roomId = :loserId")
    suspend fun repoint(
        loserId: RoomId,
        winnerId: RoomId,
    )

    @Query("UPDATE messages SET bufferId = :winnerId WHERE bufferId = :loserId")
    suspend fun moveEvents(
        loserId: RoomId,
        winnerId: RoomId,
    )

    @Query(
        """INSERT OR IGNORE INTO members(bufferId, nick, prefixes)
           SELECT :winnerId, nick, prefixes FROM members WHERE bufferId = :loserId""",
    )
    suspend fun copyMembers(
        loserId: RoomId,
        winnerId: RoomId,
    )

    @Query("DELETE FROM members WHERE bufferId = :loserId")
    suspend fun deleteMembers(loserId: RoomId)

    @Query("UPDATE buffers SET redirectToRoomId = :winnerId WHERE redirectToRoomId = :loserId")
    suspend fun repointRedirects(
        loserId: RoomId,
        winnerId: RoomId,
    )

    @Query("UPDATE buffers SET redirectToRoomId = :winnerId, anchorOrder = NULL WHERE id = :loserId")
    suspend fun markRedirect(
        loserId: RoomId,
        winnerId: RoomId,
    )

    @Query(
        """UPDATE room_aliases SET roomId = :roomId, verified = 1
           WHERE networkId = :networkId AND namespace = 'VERIFIED_NICK' AND value = :value""",
    )
    suspend fun moveVerifiedNick(
        networkId: Long,
        value: String,
        roomId: RoomId,
    ): Int
}

private const val AFTER_NOTIFICATION_MUTE =
    """(b.notificationMuteUntil IS NULL OR b.notificationMuteUntil <=
        (SELECT MIN(o.observedAt) FROM event_observations o WHERE o.timelineEventId = m.id))"""

private const val RECOVERABLE_NOTIFICATION =
    """m.notificationHandled = 0 AND m.isSelf = 0 AND m.failed = 0 AND $MESSAGE_NOT_BLOCKED
       AND EXISTS (
           SELECT 1 FROM event_observations o
           WHERE o.timelineEventId = m.id AND o.origin IN ('LIVE', 'PUSH')
       )
       AND (
           (m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION') AND b.type != 'SERVER'
              AND $AFTER_NOTIFICATION_MUTE
              AND m.notificationEligibilityResolved = 1 AND m.notificationEligible = 1
              AND (COALESCE(m.suppressedSignals, 0) & $SUPPRESS_NOTIFICATIONS) = 0
              AND EXISTS (
                  SELECT 1 FROM event_observations o WHERE o.timelineEventId = m.id
                    AND (o.origin = 'LIVE' OR (o.origin = 'PUSH'
                         AND (b.type = 'QUERY' OR m.directMention = 1 OR m.keywordMatch = 'ALERT' OR m.notificationWatched = 1)))
              ))
           OR (m.kind = 'INVITE' AND m.inviteState IN ('PENDING', 'FAILED'))
           OR (m.kind = 'DCC_TRANSFER' AND m.eventPayload IS NOT NULL)
       )"""

data class PlaybackEventGroup(
    val id: TimelineEventId,
    val bufferId: RoomId,
    val serverTime: Long,
    val hasTie: Boolean,
)

@Dao
interface CanonicalTimelineDao {
    @Query(
        """SELECT m.* FROM event_aliases a
           JOIN messages m ON m.id = a.timelineEventId
           WHERE a.networkId = :networkId AND a.namespace = :namespace AND a.value = :value""",
    )
    suspend fun eventByAlias(
        networkId: Long,
        namespace: EventAliasNamespace,
        value: ByteArray,
    ): TimelineEventEntity?

    @Query(
        """SELECT a.* FROM event_aliases a
           WHERE a.networkId = :networkId AND a.namespace = :namespace AND a.value = :value""",
    )
    suspend fun aliasByValue(
        networkId: Long,
        namespace: EventAliasNamespace,
        value: ByteArray,
    ): EventAliasEntity?

    @Query("SELECT * FROM event_aliases WHERE timelineEventId = :eventId")
    suspend fun aliasesFor(eventId: TimelineEventId): List<EventAliasEntity>

    @Insert
    suspend fun insertEvent(event: TimelineEventEntity): TimelineEventId

    /**
     * The id AUTOINCREMENT will assign to the next messages row, so ingest can insert a row born
     * with timelineOrder = id. The FTS sync triggers run on every UPDATE, so the previous
     * insert-then-update re-tokenized messages_fts twice per message. sqlite_sequence never reuses
     * deleted ids (event_redirects depends on that) and explicit inserts advance it exactly like
     * generated ones; the table itself exists because messages requires a buffers row first.
     */
    @SkipQueryVerification
    @Query("SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'messages'), 0) + 1")
    suspend fun nextTimelineEventId(): TimelineEventId

    @Update
    suspend fun updateEvent(event: TimelineEventEntity)

    @Query("SELECT * FROM messages WHERE id = :eventId")
    suspend fun eventById(eventId: TimelineEventId): TimelineEventEntity?

    @Query("SELECT * FROM messages WHERE bufferId = :roomId ORDER BY id")
    suspend fun eventsForRoom(roomId: RoomId): List<TimelineEventEntity>

    @Query(
        """SELECT m.id, m.bufferId, m.serverTime, EXISTS (
               SELECT 1 FROM messages sibling
               WHERE sibling.bufferId = m.bufferId AND sibling.serverTime = m.serverTime AND sibling.id != m.id
           ) AS hasTie
           FROM messages m WHERE m.id IN (:eventIds)""",
    )
    suspend fun playbackEventGroups(eventIds: List<TimelineEventId>): List<PlaybackEventGroup>

    @Query(
        """UPDATE messages SET timelineOrder = 0, timelineOrderConfirmed = 1
           WHERE id IN (:eventIds) AND (timelineOrder != 0 OR timelineOrderConfirmed = 0)""",
    )
    suspend fun confirmSingletonPlaybackOrder(eventIds: List<TimelineEventId>)

    @Query(
        """SELECT * FROM messages
           WHERE bufferId = :roomId AND serverTime = :serverTime
           ORDER BY timelineOrder, id""",
    )
    suspend fun eventsAtTime(
        roomId: RoomId,
        serverTime: Long,
    ): List<TimelineEventEntity>

    @Query(
        """UPDATE messages
           SET timelineOrder = :timelineOrder,
               timelineOrderConfirmed = CASE
                   WHEN :confirmed THEN 1 ELSE timelineOrderConfirmed
               END
           WHERE id = :eventId
             AND (timelineOrder != :timelineOrder
                  OR (:confirmed = 1 AND timelineOrderConfirmed = 0))""",
    )
    suspend fun updateTimelineOrder(
        eventId: TimelineEventId,
        timelineOrder: Long,
        confirmed: Boolean,
    )

    @Query(
        """SELECT COUNT(*) > 0 AND COUNT(*) = COUNT(CASE WHEN origin = 'PUSH' THEN 1 END)
           FROM event_observations WHERE timelineEventId = :eventId""",
    )
    suspend fun hasOnlyPushObservations(eventId: TimelineEventId): Boolean

    @Query(
        """SELECT m.id FROM messages m
           WHERE m.bufferId = :roomId AND m.serverTime = :serverTime
             AND (m.timelineOrder > :timelineOrder OR (m.timelineOrder = :timelineOrder AND m.id > :eventId))
             AND EXISTS (
               SELECT 1 FROM event_observations o WHERE o.timelineEventId = m.id AND o.origin = 'LIVE'
             )
           ORDER BY m.timelineOrder DESC, m.id DESC LIMIT 1""",
    )
    suspend fun lastLiveTieAfter(
        roomId: RoomId,
        serverTime: Long,
        timelineOrder: Long,
        eventId: TimelineEventId,
    ): TimelineEventId?

    @Query(
        """SELECT batchExactOrdinal FROM event_observations
           WHERE timelineEventId = :eventId AND batchExactOrdinal IS NOT NULL
           ORDER BY id LIMIT 1""",
    )
    suspend fun batchExactOrdinal(eventId: TimelineEventId): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAliasIgnore(alias: EventAliasEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEventRedirect(redirect: EventRedirectEntity)

    @Query("UPDATE event_redirects SET canonicalEventId = :winnerId WHERE canonicalEventId = :loserId")
    suspend fun repointEventRedirects(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )

    @Query(
        "SELECT COALESCE((SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId), :eventId)",
    )
    suspend fun canonicalEventId(eventId: TimelineEventId): TimelineEventId

    @Query("SELECT losingEventId, canonicalEventId FROM event_redirects WHERE losingEventId IN (:eventIds)")
    suspend fun eventRedirectsFor(eventIds: List<TimelineEventId>): List<EventRedirectEntity>

    @Query("SELECT losingEventId FROM event_redirects WHERE canonicalEventId = :eventId")
    suspend fun losingEventIds(eventId: TimelineEventId): List<TimelineEventId>

    @Query(
        """DELETE FROM event_aliases
           WHERE networkId = :networkId AND namespace = :namespace AND value = :value
             AND timelineEventId = :eventId""",
    )
    suspend fun deleteOwnedAlias(
        networkId: Long,
        namespace: EventAliasNamespace,
        value: ByteArray,
        eventId: TimelineEventId,
    )

    @Query(
        """INSERT INTO event_observations(
               networkId, timelineEventId, origin, connectionGeneration, receiveOrder, batchId,
               timeProvenance, semanticFingerprint, batchExactOrdinal, observedAt
           ) SELECT :networkId, :eventId, :origin, :connectionGeneration, :receiveOrder, :batchId,
                    :timeProvenance, :semanticFingerprint, :batchExactOrdinal, :observedAt
           WHERE :keepForClassification OR NOT EXISTS (
               SELECT 1 FROM event_observations
               WHERE timelineEventId = :eventId AND origin = :origin AND timeProvenance = :timeProvenance
           ) OR (:batchExactOrdinal IS NOT NULL AND NOT EXISTS (
               SELECT 1 FROM event_observations
               WHERE timelineEventId = :eventId AND batchExactOrdinal IS NOT NULL
           ))""",
    )
    suspend fun insertObservationIfNovel(
        networkId: Long,
        eventId: TimelineEventId,
        origin: ObservationOrigin,
        connectionGeneration: Long?,
        receiveOrder: Long,
        batchId: String?,
        timeProvenance: TimeProvenance,
        semanticFingerprint: ByteArray,
        batchExactOrdinal: Int?,
        observedAt: Long,
        keepForClassification: Boolean,
    ): Long

    /** Keep origin/provenance and exact batch witnesses, plus reserve the first classification's id. */
    suspend fun insertObservation(
        observation: EventObservationEntity,
        keepForClassification: Boolean = false,
    ): Long =
        insertObservationIfNovel(
            observation.networkId,
            observation.timelineEventId,
            observation.origin,
            observation.connectionGeneration,
            observation.receiveOrder,
            observation.batchId,
            observation.timeProvenance,
            observation.semanticFingerprint,
            observation.batchExactOrdinal,
            observation.observedAt,
            keepForClassification,
        )

    @Query("SELECT COALESCE(MAX(receiveOrder), 0) + 1 FROM event_observations WHERE networkId = :networkId")
    suspend fun nextReceiveOrder(networkId: Long): Long

    @SkipQueryVerification
    @Query("SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'event_observations'), 0) + 1")
    suspend fun nextObservationId(): Long

    /**
     * Newest authoritative server time among rows that already existed (lower id) when [beforeEventId]
     * was staged. Used to floor a self send's promoted echo time so a bouncer echo whose origin-server
     * clock trails this device cannot re-sort the just-sent row before content that was on screen at
     * send. The floor is always a real origin-server timestamp already in the timeline, so it never
     * advances any serverTime past reality.
     */
    @Query(
        """SELECT MAX(m.serverTime) FROM messages m
           WHERE m.bufferId = :roomId
             AND m.serverTimeAuthoritative = 1
             AND m.id < :beforeEventId""",
    )
    suspend fun newestAuthoritativeServerTimeBefore(
        roomId: RoomId,
        beforeEventId: TimelineEventId,
    ): Long?

    @Query(
        """SELECT m.* FROM messages m
           WHERE m.bufferId = :roomId
             AND m.kind = :kind
             AND m.normalizedActor = :sender
             AND m.text = :text
             AND m.msgid IS NULL
             AND m.serverTimeAuthoritative = 0
             AND EXISTS (
                 SELECT 1 FROM event_observations o
                 WHERE o.timelineEventId = m.id
                   AND o.origin IN ('LIVE', 'PUSH')
                   AND o.timeProvenance = 'LOCAL_CLOCK'
             )
           ORDER BY m.id
           LIMIT 2""",
    )
    suspend fun provisionalCandidates(
        roomId: RoomId,
        kind: MessageKind,
        sender: String,
        text: String,
    ): List<TimelineEventEntity>

    @Query(
        """SELECT m.* FROM messages m
           WHERE m.bufferId = :roomId
             AND m.kind = :kind
             AND m.normalizedActor = :sender
             AND m.text = :text
             AND m.msgid IS NULL
             AND m.isSelf = 1
             AND m.composerDelivery IS NOT 'QUEUED' AND m.composerDelivery IS NOT 'BLOCKED'
             AND (
                 (m.serverTimeAuthoritative = 1 AND m.serverTime BETWEEN :lo AND :hi)
                 OR EXISTS (
                     SELECT 1 FROM event_observations o
                     WHERE o.timelineEventId = m.id
                       AND o.timeProvenance = 'LOCAL_CLOCK'
                 )
             )
           ORDER BY m.id
           LIMIT 2""",
    )
    suspend fun selfIdentityFreeCandidates(
        roomId: RoomId,
        kind: MessageKind,
        sender: String,
        text: String,
        lo: Long,
        hi: Long,
    ): List<TimelineEventEntity>

    @Query(
        """SELECT m.* FROM messages m
           WHERE m.bufferId = :roomId AND m.kind = 'JOIN' AND m.isSelf = 1
             AND m.eventKey IS NULL
             AND m.normalizedActor = :sender AND m.text = :text
             AND m.serverTime > COALESCE(
                 (SELECT MAX(d.serverTime) FROM messages d
                  WHERE d.bufferId = :roomId AND d.isSelf = 1 AND d.kind IN ('PART', 'KICK')),
                 -9223372036854775808
             )
           ORDER BY m.id
           LIMIT 2""",
    )
    suspend fun selfJoinCycleCandidates(
        roomId: RoomId,
        sender: String,
        text: String,
    ): List<TimelineEventEntity>

    @Query(
        """SELECT * FROM messages
           WHERE bufferId = :roomId AND kind = :kind AND isSelf = 1
             AND normalizedActor = :sender AND text = :text
             AND msgid IS NULL AND pendingLabel IS NOT NULL
             AND composerDelivery IS NOT 'QUEUED' AND composerDelivery IS NOT 'BLOCKED'
           ORDER BY failed, id
           LIMIT 2""",
    )
    suspend fun orderedSelfCandidates(
        roomId: RoomId,
        kind: MessageKind,
        sender: String,
        text: String,
    ): List<TimelineEventEntity>

    @Query(
        """SELECT * FROM messages
           WHERE bufferId = :roomId AND kind = :kind
             AND normalizedActor = :sender AND text = :text
             AND msgid IS NOT NULL AND serverTime BETWEEN :lowerTime AND :upperTime
           ORDER BY id
           LIMIT 2""",
    )
    suspend fun durableDeliveryCandidates(
        roomId: RoomId,
        kind: MessageKind,
        sender: String,
        text: String,
        lowerTime: Long,
        upperTime: Long,
    ): List<TimelineEventEntity>

    @Query("UPDATE event_aliases SET timelineEventId = :winnerId WHERE timelineEventId = :loserId")
    suspend fun repointAliases(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )

    @Query("UPDATE event_observations SET timelineEventId = :winnerId WHERE timelineEventId = :loserId")
    suspend fun repointObservations(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )

    @Query(
        """DELETE FROM event_observations
           WHERE timelineEventId = :eventId
             AND id NOT IN (
                 SELECT MIN(id) FROM event_observations
                 WHERE timelineEventId = :eventId GROUP BY origin, timeProvenance
             )
             AND id != COALESCE((
                 SELECT MIN(id) FROM event_observations
                 WHERE timelineEventId = :eventId AND batchExactOrdinal IS NOT NULL
             ), -1)""",
    )
    suspend fun compactObservations(eventId: TimelineEventId)

    @Query("UPDATE messages SET replyToEventId = :winnerId WHERE replyToEventId = :loserId")
    suspend fun repointReplies(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )

    @Query("UPDATE reactions SET targetEventId = :winnerId WHERE targetEventId = :loserId")
    suspend fun repointReactions(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )

    @Query("DELETE FROM messages WHERE id = :eventId")
    suspend fun deleteEvent(eventId: TimelineEventId)

    @Query(
        """UPDATE messages SET replyToEventId = :parentId
           WHERE bufferId = :bufferId AND replyToMsgid = :msgid AND replyToEventId IS NULL""",
    )
    suspend fun resolveReplies(
        bufferId: RoomId,
        msgid: String,
        parentId: TimelineEventId,
    )

    @Query(
        """UPDATE messages SET soundHandled = 1 WHERE id = :eventId AND soundHandled = 0
           AND (COALESCE(suppressedSignals, 0) & $SUPPRESS_NOTIFICATIONS) = 0
           AND id IN (SELECT m.id FROM messages m WHERE m.id = :eventId AND $MESSAGE_NOT_BLOCKED)""",
    )
    suspend fun claimSound(eventId: TimelineEventId): Int

    @Query(
        """UPDATE messages SET notificationClaimed = 1, notificationClaimOwner = :owner
           WHERE id = COALESCE(
               (SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId),
               :eventId
           ) AND notificationHandled = 0 AND notificationClaimed = 0
             AND (COALESCE(suppressedSignals, 0) & $SUPPRESS_NOTIFICATIONS) = 0
             AND id IN (SELECT m.id FROM messages m WHERE m.id = messages.id AND $MESSAGE_NOT_BLOCKED)""",
    )
    suspend fun claimNotification(
        eventId: TimelineEventId,
        owner: String,
    ): Int

    @Query(
        """UPDATE messages SET notificationHandled = 1, notificationClaimed = 0,
               notificationClaimOwner = NULL
           WHERE id = COALESCE(
               (SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId),
               :eventId
           )""",
    )
    suspend fun completeNotification(eventId: TimelineEventId)

    @Query(
        """UPDATE messages SET notificationClaimed = 0, notificationClaimOwner = NULL
           WHERE id = COALESCE(
               (SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId),
               :eventId
           ) AND notificationHandled = 0""",
    )
    suspend fun releaseNotification(eventId: TimelineEventId)

    @Query(
        """UPDATE messages SET notificationClaimed = 0, notificationClaimOwner = NULL
           WHERE id = COALESCE((SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId), :eventId)
             AND notificationHandled = 0 AND notificationClaimOwner = :owner""",
    )
    suspend fun releaseRecoveryNotification(
        eventId: TimelineEventId,
        owner: String,
    )

    // Both recovery scans are floored at the later of `newest event - :window` and the serverTime
    // of the :maxRows-th newest event (so at most :maxRows rows plus ties), walking a bounded index range instead of the whole
    // table: `notificationHandled` only ever flips to 1 one row at a time, so on a large archive
    // nearly every row matches the flag predicates and an unbounded scan costs seconds at every
    // process start. The row cap keeps a flooding channel from making the time window unbounded;
    // anchoring on stored serverTimes rather than the wall clock keeps the floor meaningful when the
    // device clock or the server's timestamps are off.
    @Query(
        """UPDATE messages SET notificationClaimed = 0, notificationClaimOwner = NULL
           WHERE serverTime >= MAX(
                     (SELECT MAX(serverTime) FROM messages) - :window,
                     COALESCE((SELECT serverTime FROM messages
                               ORDER BY serverTime DESC LIMIT 1 OFFSET :maxRows - 1), 0))
             AND notificationHandled = 0 AND notificationClaimed = 1
             AND (notificationClaimOwner IS NULL OR notificationClaimOwner != :currentOwner)""",
    )
    suspend fun releaseInterruptedNotificationClaims(
        currentOwner: String,
        window: Long,
        maxRows: Int,
    )

    @Query(
        """SELECT m.* FROM messages m
           JOIN buffers b ON b.id = m.bufferId
           WHERE m.serverTime >= MAX(
                     (SELECT MAX(serverTime) FROM messages) - :window,
                     COALESCE((SELECT serverTime FROM messages
                               ORDER BY serverTime DESC LIMIT 1 OFFSET :maxRows - 1), 0))
             AND m.notificationClaimed = 0
             AND """ + RECOVERABLE_NOTIFICATION +
            " ORDER BY m.serverTime, m.timelineOrder, m.id LIMIT :limit",
    )
    suspend fun pendingNotifications(
        limit: Int,
        window: Long,
        maxRows: Int,
    ): List<TimelineEventEntity>

    @Query(
        """SELECT m.* FROM messages m JOIN buffers b ON b.id = m.bufferId
           WHERE m.id = COALESCE((SELECT canonicalEventId FROM event_redirects WHERE losingEventId = :eventId), :eventId)
             AND m.notificationClaimed = 1 AND m.notificationClaimOwner = :owner
             AND """ + RECOVERABLE_NOTIFICATION,
    )
    suspend fun claimedRecoveryEvent(
        eventId: TimelineEventId,
        owner: String,
    ): TimelineEventEntity?

    @Query(
        """UPDATE messages SET notificationHandled = 1, notificationClaimed = 0, notificationClaimOwner = NULL
           WHERE id IN (
               SELECT m.id FROM messages m JOIN buffers b ON b.id = m.bufferId
               WHERE m.id = :eventId AND m.bufferId = :bufferId
                 AND m.notificationClaimed = 1 AND m.notificationClaimOwner = :owner
                 AND (m.directMention = 1 OR m.keywordMatch IS 'ALERT') = :alertMention
                 AND m.notificationWatched = :watched
                 AND """ + RECOVERABLE_NOTIFICATION + ")",
    )
    suspend fun completeRecoveryNotification(
        eventId: TimelineEventId,
        bufferId: RoomId,
        owner: String,
        alertMention: Boolean,
        watched: Boolean,
    ): Int
}

/** One room the pruner may trim: its network has completed a server-derived history sync. */
data class PruneTarget(
    val roomId: RoomId,
    val type: BufferType,
)

/** A prunable room's current size, for planning a cap. */
data class PrunableRoom(
    val type: BufferType,
    val rowCount: Int,
    val presenceRowCount: Int,
)

/** Row shape for [MessageDao.roomRevision]. */
data class RoomRevisionRow(
    val session: String,
    val revision: Long,
    val trackingObjects: Int,
)

/** One room's locally held history: how many rows and the span they cover. */
data class RoomSpan(
    val roomId: RoomId,
    val rowCount: Int,
    val oldest: Long?,
    val newest: Long?,
)

/**
 * Local history retention. Reopen paging for chat rows while the server still retains them;
 * older locally stored presence is not restored. Forgetting the old protocol cursor lets
 * `CHATHISTORY BEFORE` page below the oldest retained row without touching the dismiss floor.
 */
@Dao
interface HistoryPruneDao {
    @Query(
        """SELECT b.id AS roomId, b.type AS type FROM buffers b
           JOIN network_history_cursors c ON c.networkId = b.networkId AND c.serverDerived = 1
           WHERE b.type IN ('CHANNEL', 'QUERY') AND b.dismissed = 0 AND b.redirectToRoomId IS NULL
             AND (:networkId IS NULL OR b.networkId = :networkId)
           ORDER BY b.id""",
    )
    suspend fun targets(networkId: Long?): List<PruneTarget>

    /** Same eligibility as [targets], with each room's row count. */
    @Query(
        """SELECT b.type AS type, (SELECT COUNT(*) FROM messages m WHERE m.bufferId = b.id) AS rowCount,
                  (SELECT COUNT(*) FROM messages m WHERE m.bufferId = b.id
                   AND m.kind IN ('JOIN', 'PART', 'QUIT', 'NICK', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')) AS presenceRowCount
           FROM buffers b
           JOIN network_history_cursors c ON c.networkId = b.networkId AND c.serverDerived = 1
           WHERE b.type IN ('CHANNEL', 'QUERY') AND b.dismissed = 0 AND b.redirectToRoomId IS NULL
           ORDER BY b.id""",
    )
    suspend fun prunableRooms(): List<PrunableRoom>

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun totalRows(): Long

    @Query("SELECT COUNT(*) FROM messages m JOIN buffers b ON b.id = m.bufferId WHERE b.networkId = :networkId")
    suspend fun networkRows(networkId: Long): Long

    /** Every open chat on the network with what it holds, for sizing a manual history fetch. */
    @Query(
        """SELECT b.id AS roomId, COUNT(m.id) AS rowCount, MIN(m.serverTime) AS oldest, MAX(m.serverTime) AS newest
           FROM buffers b LEFT JOIN messages m ON m.bufferId = b.id
           WHERE b.networkId = :networkId AND b.type != 'SERVER' AND b.dismissed = 0
             AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL
           GROUP BY b.id ORDER BY b.id""",
    )
    suspend fun roomSpans(networkId: Long): List<RoomSpan>

    /**
     * Rows strictly older than this are past their presence or non-presence budget: the
     * serverTime of the row [keepOffset] places from that group's newest. Equal-time rows stay.
     */
    @Query(
        """SELECT serverTime FROM messages WHERE bufferId = :roomId
             AND (kind IN ('JOIN', 'PART', 'QUIT', 'NICK', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')) = :presence
           ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT 1 OFFSET :keepOffset""",
    )
    suspend fun pruneFloor(
        roomId: RoomId,
        keepOffset: Int,
        presence: Boolean,
    ): Long?

    /**
     * Delete one chunk of the oldest prunable rows. Unconfirmed/failed sends, in-flight
     * notifications, open invitations, and rows an active DCC transfer points at stay.
     */
    @Query(
        """DELETE FROM messages WHERE id IN (
               SELECT m.id FROM messages m
               WHERE m.bufferId = :roomId AND m.serverTime < :floor
                 AND (m.kind IN ('JOIN', 'PART', 'QUIT', 'NICK', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')) = :presence
                 AND m.pendingLabel IS NULL AND m.failed = 0 AND m.notificationClaimed = 0
                 AND (m.kind != 'INVITE' OR m.inviteState IS NULL OR m.inviteState NOT IN ('PENDING', 'JOINING'))
                 AND NOT EXISTS (
                     SELECT 1 FROM dcc_transfers t WHERE t.timelineEventId = m.id
                       AND t.state IN ('OFFERED', 'ACCEPTING', 'ACTIVE', 'PARTIAL')
                 )
               ORDER BY m.serverTime, m.timelineOrder, m.id
               LIMIT :chunk)""",
    )
    suspend fun deleteOldest(
        roomId: RoomId,
        floor: Long,
        presence: Boolean,
        chunk: Int,
    ): Int

    /** History below the oldest retained row is fetchable again; the room is no longer complete. */
    @Query(
        """UPDATE buffers SET historyComplete = 0,
               oldestFetchedTime = (SELECT MIN(serverTime) FROM messages WHERE bufferId = :roomId)
           WHERE id = :roomId""",
    )
    suspend fun reopenHistory(roomId: RoomId)

    /** A cursor older than the retained rows would make BEFORE paging skip the pruned interval. */
    @Query(
        """UPDATE history_cursors SET historyComplete = 0, oldestMsgid = NULL, oldestServerTime = NULL
           WHERE roomId = :roomId""",
    )
    suspend fun forgetOldestCursor(roomId: RoomId)

    /** Gaps below the oldest remaining boundary belong to the history ladder again. */
    @Query("DELETE FROM history_gaps WHERE roomId = :roomId AND olderServerTime < :floor")
    suspend fun dropGapsBelow(
        roomId: RoomId,
        floor: Long,
    )
}

@Dao
interface DccTransferDao {
    @Query("SELECT * FROM dcc_transfers WHERE id = :id")
    suspend fun byId(id: Long): DccTransferEntity?

    @Query("SELECT * FROM dcc_transfers WHERE networkId = :networkId AND offerKey = :offerKey LIMIT 1")
    suspend fun byOfferKey(
        networkId: Long,
        offerKey: String,
    ): DccTransferEntity?

    @Query("UPDATE dcc_transfers SET timelineEventId = :eventId WHERE networkId = :networkId AND offerKey = :offerKey AND timelineEventId IS NULL")
    suspend fun attachRestoredOffer(
        networkId: Long,
        offerKey: String,
        eventId: TimelineEventId,
    )

    @Query("UPDATE dcc_transfers SET timelineEventId = :winnerId WHERE timelineEventId = :loserId")
    suspend fun repointEvent(
        loserId: TimelineEventId,
        winnerId: TimelineEventId,
    )

    @Query("SELECT displayFilename FROM dcc_transfers WHERE timelineEventId = :eventId ORDER BY id LIMIT 1")
    fun observeDisplayFilename(eventId: TimelineEventId): Flow<String?>

    @Query("SELECT * FROM dcc_transfers WHERE timelineEventId = :timelineEventId LIMIT 1")
    fun observeByTimelineEventId(timelineEventId: TimelineEventId): Flow<DccTransferEntity?>

    @Query("SELECT * FROM dcc_transfers ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<DccTransferEntity>>

    @Query("SELECT * FROM dcc_transfers WHERE networkId = :networkId ORDER BY updatedAt DESC, id DESC")
    fun observeForNetwork(networkId: Long): Flow<List<DccTransferEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(transfer: DccTransferEntity): Long

    @Update
    suspend fun update(transfer: DccTransferEntity)
}

@Dao
interface HistoryCursorDao {
    @Query("SELECT * FROM history_cursors WHERE roomId = :roomId")
    suspend fun byRoom(roomId: RoomId): HistoryCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cursor: HistoryCursorEntity)

    @Query("DELETE FROM history_cursors WHERE roomId = :roomId")
    suspend fun delete(roomId: RoomId)

    @Query(
        """INSERT OR REPLACE INTO history_cursors(
               roomId, newestMsgid, newestServerTime, oldestMsgid, oldestServerTime, historyComplete
           ) VALUES (
               :roomId,
               (SELECT newestMsgid FROM history_cursors WHERE roomId = :roomId),
               (SELECT newestServerTime FROM history_cursors WHERE roomId = :roomId),
               (SELECT oldestMsgid FROM history_cursors WHERE roomId = :roomId),
               (SELECT oldestServerTime FROM history_cursors WHERE roomId = :roomId),
               1
           )""",
    )
    suspend fun markComplete(roomId: RoomId)

    @Query(
        """SELECT lastSuccessfulSync FROM network_history_cursors
           WHERE networkId = :networkId AND serverDerived = 1""",
    )
    suspend fun networkLastSuccessfulSync(networkId: Long): Long?

    @Query(
        "INSERT OR REPLACE INTO network_history_cursors(networkId, lastSuccessfulSync, serverDerived) " +
            "VALUES (:networkId, :timestamp, 1)",
    )
    suspend fun setNetworkLastSuccessfulSync(
        networkId: Long,
        timestamp: Long,
    )

    @Query("DELETE FROM network_history_cursors WHERE networkId = :networkId")
    suspend fun clearNetwork(networkId: Long)

    @Query("DELETE FROM history_cursors WHERE roomId = :roomId")
    suspend fun deleteRoom(roomId: RoomId)
}

@Dao
interface HistoryBackfillCursorDao {
    @Query("SELECT * FROM history_backfill_cursors WHERE networkId = :networkId")
    suspend fun byNetwork(networkId: Long): HistoryBackfillCursorEntity?

    /** First-sync seeding only: an existing cursor (earlier progress) always wins. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun seed(cursor: HistoryBackfillCursorEntity)

    /** Monotonic toward epoch; a replayed older page can never move the cursor back up. */
    @Query(
        """UPDATE history_backfill_cursors SET upperBound = :upperBound
           WHERE networkId = :networkId AND upperBound > :upperBound AND complete = 0""",
    )
    suspend fun advance(
        networkId: Long,
        upperBound: Long,
    )

    @Query("UPDATE history_backfill_cursors SET complete = 1 WHERE networkId = :networkId")
    suspend fun markComplete(networkId: Long)
}

data class HistorySyncGapRow(
    val roomId: RoomId,
    val gapId: Long,
    val historySyncModeOverride: HistorySyncMode?,
)

@Dao
interface HistoryGapDao {
    @Query("SELECT * FROM history_gaps WHERE roomId = :roomId ORDER BY olderServerTime")
    suspend fun forRoom(roomId: RoomId): List<HistoryGapEntity>

    @Query(
        """SELECT g.roomId, g.id AS gapId, b.historySyncModeOverride
           FROM history_gaps g JOIN buffers b ON b.id = g.roomId
           WHERE b.networkId = :networkId AND b.type IN ('CHANNEL', 'QUERY')
             AND g.recoverable = 1 AND b.dismissed = 0
             AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL
           ORDER BY g.roomId, g.id""",
    )
    fun observeSyncGaps(networkId: Long): Flow<List<HistorySyncGapRow>>

    @Query("SELECT * FROM history_gaps WHERE roomId = :roomId ORDER BY olderServerTime")
    fun observeForRoom(roomId: RoomId): Flow<List<HistoryGapEntity>>

    /** Live count of recorded missing intervals for one canonical room. */
    @Query("SELECT COUNT(*) FROM history_gaps WHERE roomId = :roomId")
    fun observeCount(roomId: RoomId): Flow<Int>

    @Insert
    suspend fun insert(gap: HistoryGapEntity): Long

    @Update
    suspend fun update(gap: HistoryGapEntity)

    @Query("DELETE FROM history_gaps WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM history_gaps WHERE roomId = :roomId")
    suspend fun deleteForRoom(roomId: RoomId)

    @Query("UPDATE history_gaps SET roomId = :winnerId WHERE roomId = :loserId")
    suspend fun moveToRoom(
        loserId: RoomId,
        winnerId: RoomId,
    )

    /** Keep exact gap endpoints canonical when an event is coalesced, retimed, or reordered. */
    @Query(
        """UPDATE history_gaps SET
               olderEventId = CASE WHEN olderEventId = :fromEventId THEN :toEventId ELSE olderEventId END,
               olderServerTime = CASE WHEN olderEventId = :fromEventId THEN :serverTime ELSE olderServerTime END,
               olderTimelineOrder = CASE WHEN olderEventId = :fromEventId THEN :timelineOrder ELSE olderTimelineOrder END,
               newerEventId = CASE WHEN newerEventId = :fromEventId THEN :toEventId ELSE newerEventId END,
               newerServerTime = CASE WHEN newerEventId = :fromEventId THEN :serverTime ELSE newerServerTime END,
               newerTimelineOrder = CASE WHEN newerEventId = :fromEventId THEN :timelineOrder ELSE newerTimelineOrder END
           WHERE olderEventId = :fromEventId OR newerEventId = :fromEventId""",
    )
    suspend fun repointEventBoundary(
        fromEventId: TimelineEventId,
        toEventId: TimelineEventId,
        serverTime: Long,
        timelineOrder: Long,
    )

    @Query(
        """UPDATE history_gaps SET
               olderServerTime = CASE WHEN olderEventId IN (:eventIds)
                   THEN (SELECT serverTime FROM messages WHERE id = history_gaps.olderEventId) ELSE olderServerTime END,
               olderTimelineOrder = CASE WHEN olderEventId IN (:eventIds) THEN 0 ELSE olderTimelineOrder END,
               newerServerTime = CASE WHEN newerEventId IN (:eventIds)
                   THEN (SELECT serverTime FROM messages WHERE id = history_gaps.newerEventId) ELSE newerServerTime END,
               newerTimelineOrder = CASE WHEN newerEventId IN (:eventIds) THEN 0 ELSE newerTimelineOrder END
           WHERE olderEventId IN (:eventIds) OR newerEventId IN (:eventIds)""",
    )
    suspend fun resetSingletonPlaybackBoundaries(eventIds: List<TimelineEventId>)
}

@Dao
interface ConnectionGenerationDao {
    @Query("SELECT generation FROM connection_generations WHERE networkId = :networkId")
    suspend fun current(networkId: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConnectionGenerationEntity)

    @Transaction
    suspend fun next(networkId: Long): Long {
        val next = (current(networkId) ?: 0L) + 1L
        upsert(ConnectionGenerationEntity(networkId, next))
        return next
    }
}

@Dao
interface AppStateDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(state: AppStateEntity): Long

    @Query("SELECT COUNT(*) FROM app_state WHERE `key` = :key")
    suspend fun contains(key: String): Int

    @Query("SELECT `key` FROM app_state WHERE `key` LIKE :pattern ORDER BY `key`")
    suspend fun keysLike(pattern: String): List<String>

    @Query("SELECT `key` FROM app_state WHERE `key` GLOB :pattern ORDER BY `key`")
    suspend fun keysGlob(pattern: String): List<String>

    @Query("DELETE FROM app_state WHERE `key` = :key")
    suspend fun delete(key: String)
}

// Presentation-only exclusions must not change lm, the activity clock used for advertised unread.
private const val NEEDS_PREVIEW_FALLBACK =
    """((:messagesOnly AND lm.kind NOT IN ('PRIVMSG', 'NOTICE', 'ACTION'))
        OR (lm.kind = 'MODE' AND NOT COALESCE(b.showModeChangesOverride, :showModeChanges)))"""

// Wrapped to start with SELECT: Android routes only SELECT statements to reader connections, and a
// leading WITH would run every chat-list read on the writer's connection.
internal const val CHAT_LIST_SQL =
    """SELECT * FROM (
    WITH visible_buffers AS (
        SELECT base.*,
               COALESCE(anchor.timelineOrder, COALESCE(base.localReadAnchorEventId, 0))
                   AS localReadAnchorOrder
        FROM buffers base
        LEFT JOIN messages anchor ON anchor.id = base.localReadAnchorEventId
        WHERE base.type != 'SERVER' AND base.dismissed = 0
          AND base.pendingCloseAt IS NULL AND base.redirectToRoomId IS NULL
          AND (:roomId IS NULL OR base.id = :roomId)
    )
    SELECT
        b.id AS bufferId,
        b.networkId AS networkId,
        n.name AS networkName,
        ni.caseMapping AS caseMapping,
        ni.chanTypes AS chanTypes,
        b.displayName AS displayName,
        b.type AS type,
        CASE WHEN b.type = 'QUERY' THEN (
            SELECT CASE WHEN COUNT(*) = 1 THEN MAX(a.value) END
            FROM room_aliases a
            WHERE a.roomId = b.id AND a.networkId = b.networkId AND a.namespace = 'ACCOUNT' AND a.verified = 1
        ) END AS peerAccount,
        b.pinned AS pinned,
        b.anchorOrder AS anchorOrder,
        b.muted AS muted,
        b.archived AS archived,
        b.avatarOverrideModel AS avatarOverrideModel,
        b.folderId AS folderId,
        b.dickordChannelJson AS dickordChannelJson,
        0 AS hasDraft,
        outgoing.id AS send_eventId,
        outgoing.serverTime AS send_serverTime,
        outgoing.composerDelivery AS send_delivery,
        CASE WHEN $NEEDS_PREVIEW_FALLBACK THEN preview.text ELSE lm.text END AS lastMessageText,
        CASE WHEN $NEEDS_PREVIEW_FALLBACK THEN preview.sender ELSE lm.sender END AS lastMessageSender,
        CASE WHEN $NEEDS_PREVIEW_FALLBACK THEN preview.serverTime ELSE lm.serverTime END AS previewTime,
        lm.serverTime AS lastMessageTime,
        (SELECT COUNT(*) FROM (SELECT 1 FROM messages m WHERE m.bufferId = b.id
            AND (
                m.serverTime > MAX(COALESCE(b.localReadAnchorTime, 0), COALESCE(b.localUnreadFloorTime, 0))
                OR (
                    m.serverTime = b.localReadAnchorTime
                    AND COALESCE(b.localUnreadFloorTime, -9223372036854775808) < b.localReadAnchorTime
                    AND (
                        m.timelineOrder > b.localReadAnchorOrder
                        OR (m.timelineOrder = b.localReadAnchorOrder
                            AND m.id > COALESCE(b.localReadAnchorEventId, 0))
                    )
                )
            )
            AND m.isSelf = 0
            AND $MESSAGE_NOT_BLOCKED
            AND (COALESCE(m.suppressedSignals, 0) & $SUPPRESS_UNREAD) = 0
            AND (
                m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
                OR (m.kind = 'DCC_TRANSFER' AND m.eventPayload IS NOT NULL)
            ) LIMIT 1000)) AS unreadCount,
        (SELECT COUNT(*) FROM (SELECT 1 FROM messages m WHERE m.bufferId = b.id
            AND (
                m.serverTime > MAX(COALESCE(b.localReadAnchorTime, 0), COALESCE(b.localUnreadFloorTime, 0))
                OR (
                    m.serverTime = b.localReadAnchorTime
                    AND COALESCE(b.localUnreadFloorTime, -9223372036854775808) < b.localReadAnchorTime
                    AND (
                        m.timelineOrder > b.localReadAnchorOrder
                        OR (m.timelineOrder = b.localReadAnchorOrder
                            AND m.id > COALESCE(b.localReadAnchorEventId, 0))
                    )
                )
            )
            AND m.isSelf = 0
            AND $MESSAGE_NOT_BLOCKED
            AND m.hasMention = 1
            AND m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION') LIMIT 1000)) AS mentionCount,
        EXISTS(SELECT 1 FROM history_gaps g WHERE g.roomId = b.id
            AND (g.newerServerTime > MAX(COALESCE(b.localReadAnchorTime, 0),
                COALESCE(b.localUnreadFloorTime, 0)) OR
                (g.newerServerTime = MAX(COALESCE(b.localReadAnchorTime, 0),
                    COALESCE(b.localUnreadFloorTime, 0)) AND
                 COALESCE(b.localUnreadFloorTime, -9223372036854775808) <
                     COALESCE(b.localReadAnchorTime, 0) AND
                 (g.recoverable = 0 AND g.olderServerTime = g.newerServerTime OR
                  g.newerEventId IS NULL OR g.newerTimelineOrder IS NULL OR
                  g.newerTimelineOrder > b.localReadAnchorOrder OR
                  (g.newerTimelineOrder = b.localReadAnchorOrder AND
                   g.newerEventId > COALESCE(b.localReadAnchorEventId, 0)))))) OR
        (b.historyComplete = 0 AND b.oldestFetchedTime >
            MAX(COALESCE(b.localReadAnchorTime, 0),
                COALESCE(b.localUnreadFloorTime, 0))) AS unreadCountIncomplete,
        EXISTS(SELECT 1 FROM history_gaps g WHERE g.roomId = b.id
            AND (g.newerServerTime > MAX(COALESCE(b.localReadAnchorTime, 0),
                COALESCE(b.localUnreadFloorTime, 0)) OR
                (g.newerServerTime = MAX(COALESCE(b.localReadAnchorTime, 0),
                    COALESCE(b.localUnreadFloorTime, 0)) AND
                 COALESCE(b.localUnreadFloorTime, -9223372036854775808) <
                     COALESCE(b.localReadAnchorTime, 0) AND
                 (g.recoverable = 0 AND g.olderServerTime = g.newerServerTime OR
                  g.newerEventId IS NULL OR g.newerTimelineOrder IS NULL OR
                  g.newerTimelineOrder > b.localReadAnchorOrder OR
                  (g.newerTimelineOrder = b.localReadAnchorOrder AND
                   g.newerEventId > COALESCE(b.localReadAnchorEventId, 0)))))) OR
        (b.historyComplete = 0 AND b.oldestFetchedTime >
            MAX(COALESCE(b.localReadAnchorTime, 0),
                COALESCE(b.localUnreadFloorTime, 0))) AS mentionCountIncomplete,
        (b.advertisedLatestTime IS NOT NULL
            AND b.advertisedLatestTime / 1000 > MAX(COALESCE(b.localReadAnchorTime, 0),
                COALESCE(b.localUnreadFloorTime, 0)) / 1000
            AND b.advertisedLatestTime / 1000 > COALESCE(lm.serverTime, 0) / 1000)
            AS advertisedUnread
    FROM visible_buffers b
    JOIN networks n ON n.id = b.networkId AND n.hiddenLocally = 0
    LEFT JOIN network_identity ni ON ni.networkId = b.networkId
    -- Failed attempts keep their label until confirmation. Seek only this room's non-null
    -- labels, never its timeline. Prioritize duplicate risk, then the oldest failed attempt.
    LEFT JOIN messages outgoing ON outgoing.id = (
        SELECT m.id FROM messages m INDEXED BY index_messages_bufferId_pendingLabel
        WHERE m.bufferId = b.id AND m.pendingLabel IS NOT NULL AND m.msgid IS NULL AND m.isSelf = 1
          AND (m.failed = 1 OR m.composerDelivery IN ('UNCERTAIN', 'QUEUED'))
        ORDER BY CASE WHEN m.composerDelivery = 'UNCERTAIN' THEN 0 WHEN m.failed = 1 THEN 1 ELSE 2 END,
                 m.id
        LIMIT 1
    )
    LEFT JOIN messages lm ON lm.id = (
        SELECT m.id FROM messages m
        WHERE m.bufferId = b.id
          AND $MESSAGE_NOT_BLOCKED
          AND m.kind NOT IN ('JOIN', 'PART', 'QUIT', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN')
        ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC
        LIMIT 1
    )
    LEFT JOIN messages preview ON preview.id = CASE
        WHEN :messagesOnly AND lm.kind NOT IN ('PRIVMSG', 'NOTICE', 'ACTION') THEN (
            SELECT m.id FROM messages m
            WHERE m.bufferId = b.id AND m.kind IN ('PRIVMSG', 'NOTICE', 'ACTION')
              AND $MESSAGE_NOT_BLOCKED
            ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC
            LIMIT 1
        )
        WHEN lm.kind = 'MODE' AND NOT COALESCE(b.showModeChangesOverride, :showModeChanges) THEN (
            SELECT m.id FROM messages m
            WHERE m.bufferId = b.id
              AND m.kind NOT IN ('JOIN', 'PART', 'QUIT', 'AWAY', 'BACK', 'NETSPLIT', 'NETJOIN', 'MODE')
              AND $MESSAGE_NOT_BLOCKED
            ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC
            LIMIT 1
        )
    END
    ORDER BY (b.anchorOrder IS NULL), b.anchorOrder, b.pinned DESC,
             NULLIF(CASE WHEN b.pinned OR b.anchorOrder IS NOT NULL THEN lastMessageTime ELSE previewTime END, 0) DESC,
             b.id DESC
    )"""
