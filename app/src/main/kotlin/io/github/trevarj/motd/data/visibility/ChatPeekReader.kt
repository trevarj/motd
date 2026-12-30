package io.github.trevarj.motd.data.visibility

import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.trevarj.motd.data.db.ChatPeekRow
import io.github.trevarj.motd.data.db.MotdDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

private const val RECENT_EVENT_LIMIT = 96
private const val EXCERPT_LIMIT = 6
private const val TEXT_LIMIT = 320

/** No timeline session, metadata lookups, history requests or read side effects. */
internal class ChatPeekReader
    @Inject
    constructor(
        private val db: MotdDatabase,
    ) {
        fun observe(
            bufferId: Long,
            spec: MessageVisibilitySpec,
        ): Flow<List<ChatPeekRow>> {
            // Same eligibility as the messages-only chat list, including exact network accounts.
            val notFool = MessageVisibilitySql.notFoolAnyCasemap(spec, "o.caseMapping", networkIdExpr = "o.networkId")
            // Bound even a presence-only tail. Select the six visible ids before touching any body;
            // the left join distinguishes a valid empty chat from a removed/hidden destination.
            val query =
                SimpleSQLiteQuery(
                    """SELECT * FROM (
                        WITH owner AS (
                            SELECT b.id AS roomId, b.displayName, b.networkId, n.name AS networkName, ni.caseMapping,
                                   ((b.historyComplete = 0 AND b.oldestFetchedTime IS NOT NULL)
                                    OR EXISTS (SELECT 1 FROM history_gaps g WHERE g.roomId = b.id)
                                    OR COALESCE(b.advertisedLatestTime, 0) / 1000 > COALESCE((
                                        SELECT MAX(serverTime) FROM messages WHERE bufferId = b.id
                                    ), 0) / 1000) AS historyPartial
                            FROM buffers requested
                            JOIN buffers b ON b.id = COALESCE(requested.redirectToRoomId, requested.id)
                            JOIN networks n ON n.id = b.networkId
                            LEFT JOIN network_identity ni ON ni.networkId = b.networkId
                            WHERE requested.id = ? AND b.type IN ('CHANNEL', 'QUERY') AND n.hiddenLocally = 0
                              AND b.redirectToRoomId IS NULL AND b.pendingCloseAt IS NULL AND b.dismissed = 0
                        ), recent AS (
                            SELECT id, bufferId, serverTime, timelineOrder, kind, isSelf, normalizedActor, senderAccount
                            FROM messages WHERE bufferId = (SELECT roomId FROM owner)
                            ORDER BY serverTime DESC, timelineOrder DESC, id DESC LIMIT $RECENT_EVENT_LIMIT
                        ), visible AS (
                            SELECT m.id FROM recent m CROSS JOIN owner o
                            WHERE m.kind IN ($CONVERSATION_KIND_SQL) AND $notFool
                              AND ${io.github.trevarj.motd.data.repo.MESSAGE_NOT_BLOCKED}
                              AND NOT EXISTS (SELECT 1 FROM event_redirects WHERE losingEventId = m.id)
                            ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT $EXCERPT_LIMIT
                        )
                        SELECT o.roomId, o.displayName, o.networkName, o.historyPartial, m.sender, m.kind, m.serverTime,
                               CASE WHEN substr(m.text, ${TEXT_LIMIT + 1}, 1) != ''
                                    THEN substr(m.text, 1, ${TEXT_LIMIT - 1}) || '…' ELSE m.text END AS text
                        FROM owner o LEFT JOIN visible v ON 1 LEFT JOIN messages m ON m.id = v.id
                        ORDER BY m.serverTime, m.timelineOrder, m.id
                    )""",
                    arrayOf(bufferId),
                )
            return db.messageDao().observeChatPeek(query).distinctUntilChanged()
        }
    }
