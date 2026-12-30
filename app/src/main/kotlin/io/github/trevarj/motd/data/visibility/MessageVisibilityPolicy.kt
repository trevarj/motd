package io.github.trevarj.motd.data.visibility

import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.db.ircIdentifierSqlFold
import io.github.trevarj.motd.data.db.suppressesUnread
import io.github.trevarj.motd.data.prefs.DEFAULT_CUSTOM_PRESENCE_KINDS
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.prefs.SMART_PRESENCE_COMMON_GRACE_MS
import io.github.trevarj.motd.data.prefs.SMART_PRESENCE_COMMON_MIN_MESSAGES
import io.github.trevarj.motd.data.prefs.SMART_PRESENCE_COMMON_WINDOW_MS
import io.github.trevarj.motd.data.prefs.SMART_PRESENCE_WINDOW_MS
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.merge
import io.github.trevarj.motd.data.repo.MESSAGE_NOT_BLOCKED
import io.github.trevarj.motd.data.repo.SUPPRESS_UNREAD
import io.github.trevarj.motd.data.serviceBotNicks
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcIdentityRules

/**
 * Presence events attributable to one user. These carry that user's `normalizedActor`, which is what
 * makes the smart test ([PresenceMode.SMART]) possible: "is this actor a recent or common chatter here,
 * or do they speak shortly after joining".
 */
val ACTOR_PRESENCE_KINDS: Set<MessageKind> =
    setOf(
        MessageKind.JOIN,
        MessageKind.PART,
        MessageKind.QUIT,
        MessageKind.NICK,
        MessageKind.AWAY,
        MessageKind.BACK,
    )

/**
 * Netsplit/netjoin rows aggregate many users into a single condensed row and carry no single actor
 * (`normalizedActor` is empty), so the smart test cannot apply to them. They are already low-noise
 * by construction. [PresenceMode.HIDDEN] and unselected Custom types remove them.
 */
val AGGREGATE_PRESENCE_KINDS: Set<MessageKind> = setOf(MessageKind.NETSPLIT, MessageKind.NETJOIN)

/** Every non-conversation row governed by [MessageVisibilitySpec.presenceMode]. */
val PRESENCE_KINDS: Set<MessageKind> = ACTOR_PRESENCE_KINDS + AGGREGATE_PRESENCE_KINDS

val CONVERSATION_KINDS: Set<MessageKind> =
    setOf(MessageKind.PRIVMSG, MessageKind.NOTICE, MessageKind.ACTION)

data class MessageVisibilitySpec(
    val presenceMode: PresenceMode = PresenceMode.SMART,
    val customPresenceKinds: Set<MessageKind> = DEFAULT_CUSTOM_PRESENCE_KINDS,
    val showRedactedMessages: Boolean = true,
    /** Stored configured nicks; consumers normalize them with the room's IRC identity rules. */
    val fools: Set<String> = emptySet(),
    val foolsMode: FoolsMode = FoolsMode.DIMMED,
    val foolPreferences: Map<String, FoolPreferences> = emptyMap(),
    /** Chat-local escape hatch: reveal HIDE-mode rows without making them meaningful activity. */
    val revealHiddenFools: Boolean = false,
    /** Local network IDs to exact, authenticated IRC account names. */
    val foolAccounts: Map<Long, Map<String, FoolPreferences>> = emptyMap(),
    val showModeChanges: Boolean = true,
) {
    val hasFools: Boolean
        get() = fools.isNotEmpty() || foolAccounts.values.any { it.isNotEmpty() }

    /** Session reveal may share a native presenter; every other visibility choice is a cutover. */
    internal fun samePolicyExceptHiddenReveal(other: MessageVisibilitySpec): Boolean =
        presenceMode == other.presenceMode &&
            customPresenceKinds == other.customPresenceKinds &&
            showRedactedMessages == other.showRedactedMessages &&
            showModeChanges == other.showModeChanges &&
            fools == other.fools &&
            foolsMode == other.foolsMode &&
            foolPreferences == other.foolPreferences &&
            foolAccounts == other.foolAccounts

    companion object {
        /** [override] is the conversation's own presence choice; null inherits the global one. */
        fun from(
            settings: Settings,
            override: PresenceMode? = null,
            customOverride: Set<MessageKind>? = null,
            showModeChangesOverride: Boolean? = null,
        ): MessageVisibilitySpec =
            MessageVisibilitySpec(
                presenceMode = override ?: settings.presenceMode,
                customPresenceKinds = if (override == PresenceMode.CUSTOM) customOverride ?: settings.customPresenceKinds else settings.customPresenceKinds,
                showRedactedMessages = settings.showRedactedMessages,
                showModeChanges = showModeChangesOverride ?: settings.showModeChanges,
                fools = settings.fools,
                foolsMode = settings.foolsMode,
                foolPreferences = settings.foolPreferences,
                foolAccounts = settings.foolAccounts,
            )
    }
}

/** One policy for every consumer that decides whether a stored message is meaningful. */
class MessageVisibilityPolicy(
    private val spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
    networkId: Long? = null,
) {
    private val actorPreferences = mutableMapOf<String, FoolPreferences>()
    private val accountPreferences = mutableMapOf<String, FoolPreferences>()
    private val scopedAccountPreferences = networkId?.let(spec.foolAccounts::get)

    init {
        for (configured in spec.fools) {
            val account = configured.trim()
            val actor = identityRules.normalize(account)
            val saved = spec.foolPreferences[configured] ?: FoolPreferences()
            val resolved = saved.copy(visibility = saved.visibility ?: spec.foolsMode)
            actorPreferences[actor] = actorPreferences[actor]?.merge(resolved, spec.foolsMode) ?: resolved
            accountPreferences[account] = accountPreferences[account]?.merge(resolved, spec.foolsMode) ?: resolved
        }
    }

    fun foolPreferences(
        senderAccount: String?,
        normalizedActor: String,
    ): FoolPreferences? {
        val actor = actorPreferences[normalizedActor]
        val account = senderAccount?.let(accountPreferences::get)
        val legacy =
            when {
                actor == null -> account
                account == null || account === actor -> actor
                else -> actor.merge(account, spec.foolsMode)
            }
        val scoped = if (senderAccount == null) null else scopedAccountPreferences?.get(senderAccount)
        if (scoped == null) return legacy
        return legacy?.merge(scoped, spec.foolsMode)
            ?: if (scoped.visibility == null) scoped.copy(visibility = spec.foolsMode) else scoped
    }

    fun foolPreferences(message: MessageEntity): FoolPreferences? =
        if (message.kind in CONVERSATION_KINDS && !message.isSelf) {
            foolPreferences(message.senderAccount, message.normalizedActor)
        } else {
            null
        }

    fun matchesFoolIdentity(
        senderAccount: String?,
        normalizedActor: String,
    ): Boolean = foolPreferences(senderAccount, normalizedActor) != null

    fun isFool(message: MessageEntity): Boolean = foolPreferences(message) != null

    fun allowsNotification(
        senderAccount: String?,
        normalizedActor: String,
        directMessage: Boolean,
        hasMention: Boolean,
    ): Boolean {
        val preferences = foolPreferences(senderAccount, normalizedActor) ?: return true
        return if (directMessage) preferences.notifyDirectMessages else hasMention && preferences.notifyMentions
    }

    fun mentionAttention(
        message: MessageEntity,
        directMessage: Boolean,
    ): Boolean =
        message.hasMention &&
            message.kind in CONVERSATION_KINDS &&
            !message.isSelf &&
            foolPreferences(message)?.visibility != FoolsMode.HIDE &&
            allowsNotification(message.senderAccount, message.normalizedActor, directMessage, message.hasMention)

    /**
     * Rows physically presented by the timeline. Collapse retains its expandable placeholder.
     *
     * The smart test is deliberately NOT re-applied here. It depends on neighboring rows, so
     * [MessageVisibilitySql] owns it and every row an in-memory consumer can see has already passed
     * it — re-deciding from a lone entity would hide rows that are on screen and corrupt the anchor
     * and effective-bottom scans that run over loaded pages. In-memory, SMART therefore admits the
     * same rows as [PresenceMode.ALL]; only [PresenceMode.HIDDEN] removes presence rows outright.
     */
    fun timeline(message: MessageEntity): Boolean =
        (spec.presenceMode != PresenceMode.HIDDEN || message.kind !in PRESENCE_KINDS) &&
            (spec.presenceMode != PresenceMode.CUSTOM || message.kind !in PRESENCE_KINDS || message.kind in spec.customPresenceKinds) &&
            (spec.showModeChanges || message.kind != MessageKind.MODE) &&
            (spec.showRedactedMessages || message.kind != MessageKind.REDACTED) &&
            (spec.revealHiddenFools || foolPreferences(message)?.visibility != FoolsMode.HIDE)

    /** Suppressing a mode preview does not move the underlying activity clock. */
    fun preview(message: MessageEntity): Boolean = (spec.showModeChanges || message.kind != MessageKind.MODE) && activity(message)

    fun activity(message: MessageEntity): Boolean =
        message.kind !in PRESENCE_KINDS &&
            (spec.showRedactedMessages || message.kind != MessageKind.REDACTED) &&
            !isFool(message)

    /**
     * Ordinary unread includes dimmed messages and collapsed placeholders, plus incoming file offers.
     * Mention attention is independently restricted by category permission and Hidden visibility.
     */
    fun visibleUnread(message: MessageEntity): Boolean =
        (
            message.kind in CONVERSATION_KINDS ||
                (message.kind == MessageKind.DCC_TRANSFER && message.eventPayload != null)
        ) &&
            !message.isSelf && !message.suppressesUnread && foolPreferences(message)?.visibility != FoolsMode.HIDE

    /** Hidden results stay excluded even during a temporary timeline reveal. */
    fun search(message: MessageEntity): Boolean =
        message.kind in CONVERSATION_KINDS &&
            foolPreferences(message)?.visibility != FoolsMode.HIDE

    /** Dimmed rows and collapsed placeholders can anchor the reader; revealed Hidden rows cannot. */
    fun anchor(message: MessageEntity): Boolean = timeline(message) && foolPreferences(message)?.visibility != FoolsMode.HIDE

    /** Ignored raw tails are already settled when the newest meaningful row is at the viewport. */
    fun effectiveBottom(message: MessageEntity): Boolean = anchor(message)
}

/** SQL equivalent of [MessageVisibilityPolicy], shared by paging and positional reads. */
internal class MessageVisibilitySql(
    private val spec: MessageVisibilitySpec,
    private val identityRules: IrcIdentityRules = IrcIdentityRules(),
    private val networkIdExpr: String? = null,
) {
    private val defaultPreferences = FoolPreferences()

    private data class Identities(
        val legacy: String,
        val scoped: String,
    )

    private fun identities(include: (FoolPreferences) -> Boolean): Identities {
        val legacy = legacyIdentities(include)
        val scoped =
            if (spec.foolAccounts.isEmpty()) {
                ""
            } else {
                buildString {
                    for ((networkId, accounts) in spec.foolAccounts) {
                        for ((account, preferences) in accounts) {
                            if (!include(preferences)) continue
                            if (isNotEmpty()) append(',')
                            append("($networkId,${sqlBlobLiteral(account)})")
                        }
                    }
                }
            }
        return Identities(legacy, scoped)
    }

    private fun legacyIdentities(include: (FoolPreferences) -> Boolean): String {
        if (spec.fools.isEmpty()) return ""
        return spec.fools
            .asSequence()
            .filter { configured ->
                include(spec.foolPreferences[configured] ?: defaultPreferences)
            }.map { configured ->
                val account = configured.trim()
                identityRules.normalize(account) to account
            }.distinct()
            .sortedWith(compareBy<Pair<String, String>>({ it.first }, { it.second }))
            .joinToString(",") { (actor, account) ->
                val accountLiteral = if (account == actor) "NULL" else sqlBlobLiteral(account)
                "(${sqlBlobLiteral(actor)},$accountLiteral)"
            }
    }

    private val foolIdentities = identities { true }
    private val hiddenIdentities = identities { (it.visibility ?: spec.foolsMode) == FoolsMode.HIDE }
    private val mentionsDisabled = identities { !it.notifyMentions }
    private val directMessagesDisabled = identities { !it.notifyDirectMessages }
    private val defaultNotFoolPredicate = buildNotFoolPredicate(foolIdentities)

    fun readableConversationBody(): String = allOf(MESSAGE_NOT_BLOCKED, buildNotFoolPredicate(identities { (it.visibility ?: spec.foolsMode) != FoolsMode.DIMMED }))

    // Presentation queries consistently expose the candidate row as m, including viewport windows.
    fun timeline(): String =
        allOf(
            when (spec.presenceMode) {
                PresenceMode.ALL -> TRUE
                PresenceMode.HIDDEN -> notPresence("m")
                PresenceMode.CUSTOM -> customPresence("m")
                PresenceMode.SMART -> smartPresence("m")
            },
            if (spec.showModeChanges) TRUE else "m.kind != 'MODE'",
            redactionVisibility("m"),
            MESSAGE_NOT_BLOCKED,
            if (spec.revealHiddenFools) TRUE else notHidden("m"),
        )

    fun anchor(): String = allOf(timeline(), notHidden("m"))

    fun preview(
        messagesOnly: Boolean = false,
        excludeMode: Boolean = false,
    ): String =
        if (messagesOnly) {
            allOf("m.kind IN ($CONVERSATION_KIND_SQL)", MESSAGE_NOT_BLOCKED, notFool("m"))
        } else {
            allOf(notPresence("m"), if (excludeMode) "m.kind != 'MODE'" else TRUE, redactionVisibility("m"), MESSAGE_NOT_BLOCKED, notFool("m"))
        }

    // The DCC disjunct mirrors the chat-list unreadCount SQL in Daos.kt: a payload-bearing
    // incoming offer is counted by the cue, so the unread anchor must see the same row.
    fun visibleUnread(): String =
        allOf(
            "(m.kind IN ($CONVERSATION_KIND_SQL) " +
                "OR (m.kind = '${MessageKind.DCC_TRANSFER.name}' AND m.eventPayload IS NOT NULL))",
            "m.isSelf = 0",
            "(COALESCE(m.suppressedSignals, 0) & $SUPPRESS_UNREAD) = 0",
            MESSAGE_NOT_BLOCKED,
            notHidden("m"),
        )

    fun mentionAttention(bufferTypeExpr: String): String =
        allOf(
            "m.kind IN ($CONVERSATION_KIND_SQL)",
            "m.isSelf = 0",
            "m.hasMention = 1",
            MESSAGE_NOT_BLOCKED,
            attentionPermissions(bufferTypeExpr, "m"),
        )

    private fun attentionPermissions(
        bufferTypeExpr: String,
        alias: String,
        reaction: Boolean = false,
    ): String =
        allOf(
            buildNotFoolPredicate(hiddenIdentities, alias, reaction),
            "(($bufferTypeExpr = 'QUERY' AND ${buildNotFoolPredicate(directMessagesDisabled, alias, reaction)}) " +
                "OR ($bufferTypeExpr != 'QUERY' AND ${buildNotFoolPredicate(mentionsDisabled, alias, reaction)}))",
        )

    private fun notHidden(alias: String): String = buildNotFoolPredicate(hiddenIdentities, alias)

    private fun notPresence(alias: String): String = "${column(alias, "kind")} NOT IN ($PRESENCE_KIND_SQL)"

    private fun customPresence(alias: String): String {
        val hidden = PRESENCE_KINDS - spec.customPresenceKinds
        return if (hidden.isEmpty()) {
            TRUE
        } else {
            "${column(alias, "kind")} NOT IN (${hidden.sortedBy(MessageKind::name).joinToString(",") { "'${it.name}'" }})"
        }
    }

    private fun redactionVisibility(alias: String): String = if (spec.showRedactedMessages) TRUE else "${column(alias, "kind")} != '${MessageKind.REDACTED.name}'"

    /**
     * Keep an actor-attributable presence row for a recent or common chatter in the same room:
     * one conversation message within [SMART_PRESENCE_WINDOW_MS], or at least
     * [SMART_PRESENCE_COMMON_MIN_MESSAGES] within [SMART_PRESENCE_COMMON_WINDOW_MS] before the event.
     * Common chatters must also have spoken within [SMART_PRESENCE_COMMON_GRACE_MS] before the event.
     * All backward bounds are inclusive and event-relative; wall time never expires historical rows.
     * JOIN also becomes visible when that actor speaks after it within [SMART_PRESENCE_WINDOW_MS].
     * Other presence kinds never use later speech; same-time speech retains backward eligibility.
     *
     * Our own presence rows are always kept: "you joined" anchors a freshly opened buffer even
     * before anything has been said. Aggregate netsplit/netjoin rows have no single actor and are
     * left alone here; only HIDDEN drops them.
     *
     * The (bufferId, normalizedActor, kind, serverTime) covering index seeks conversation evidence
     * without scanning presence churn; the common-chatter seek stops at the five-message threshold.
     */
    private fun smartPresence(alias: String): String {
        val kind = column(alias, "kind")
        val serverTime = column(alias, "serverTime")
        // Recent speech is a subset of the hour grace window. Gate once on that superset so
        // hour-silent actors skip the guaranteed-failing recent seek and the common threshold.
        // Keep CASE lazy; widening the recent window beyond grace would invalidate this factoring.
        return "($kind NOT IN ($ACTOR_PRESENCE_KIND_SQL) " +
            "OR ${column(alias, "isSelf")} = 1 " +
            "OR CASE WHEN EXISTS (SELECT 1 FROM messages spoke " +
            "WHERE spoke.bufferId = ${column(alias, "bufferId")} " +
            "AND spoke.normalizedActor = ${column(alias, "normalizedActor")} " +
            "AND spoke.kind IN ($CONVERSATION_KIND_SQL) " +
            "AND spoke.serverTime <= $serverTime " +
            "AND spoke.serverTime >= $serverTime - $SMART_PRESENCE_COMMON_GRACE_MS) THEN " +
            "CASE WHEN EXISTS (SELECT 1 FROM messages spoke " +
            "WHERE spoke.bufferId = ${column(alias, "bufferId")} " +
            "AND spoke.normalizedActor = ${column(alias, "normalizedActor")} " +
            "AND spoke.kind IN ($CONVERSATION_KIND_SQL) " +
            "AND spoke.serverTime <= $serverTime " +
            "AND spoke.serverTime >= $serverTime - $SMART_PRESENCE_WINDOW_MS) THEN 1 ELSE " +
            "EXISTS (SELECT 1 FROM messages spoke " +
            "WHERE spoke.bufferId = ${column(alias, "bufferId")} " +
            "AND spoke.normalizedActor = ${column(alias, "normalizedActor")} " +
            "AND spoke.kind IN ($CONVERSATION_KIND_SQL) " +
            "AND spoke.serverTime <= $serverTime " +
            "AND spoke.serverTime >= $serverTime - $SMART_PRESENCE_COMMON_WINDOW_MS " +
            "LIMIT 1 OFFSET ${SMART_PRESENCE_COMMON_MIN_MESSAGES - 1}) END ELSE 0 END " +
            "OR ($kind = '${MessageKind.JOIN.name}' AND EXISTS (SELECT 1 FROM messages spoke " +
            "WHERE spoke.bufferId = ${column(alias, "bufferId")} " +
            "AND spoke.normalizedActor = ${column(alias, "normalizedActor")} " +
            "AND spoke.kind IN ($CONVERSATION_KIND_SQL) " +
            "AND spoke.serverTime > $serverTime " +
            "AND spoke.serverTime <= $serverTime + $SMART_PRESENCE_WINDOW_MS)))"
    }

    private fun notFool(alias: String): String = if (alias == "m") defaultNotFoolPredicate else buildNotFoolPredicate(foolIdentities, alias)

    private fun buildNotFoolPredicate(
        identities: Identities,
        alias: String = "m",
        reaction: Boolean = false,
    ): String {
        if (identities.legacy.isEmpty() && identities.scoped.isEmpty()) return TRUE
        val account = column(alias, if (reaction) "activityAccount" else "senderAccount")
        val legacy =
            if (identities.legacy.isEmpty()) {
                null
            } else {
                val actor =
                    if (reaction) {
                        // Activity snapshots preserve display spelling for later CASEMAPPING changes.
                        ircIdentifierSqlFold(column(alias, "activitySender"), "'${identityRules.caseMapping.rawName}' COLLATE NOCASE")
                    } else {
                        column(alias, "normalizedActor")
                    }
                "EXISTS (SELECT 1 FROM (VALUES ${identities.legacy}) AS fool " +
                    "WHERE fool.column1 = CAST($actor AS BLOB) " +
                    "OR ($account IS NOT NULL AND COALESCE(fool.column2, fool.column1) = CAST($account AS BLOB)))"
            }
        val scoped =
            if (identities.scoped.isEmpty()) {
                null
            } else {
                val network = networkIdExpr ?: "(SELECT networkId FROM buffers WHERE id = ${column(alias, "bufferId")})"
                "($account IS NOT NULL AND EXISTS (SELECT 1 FROM (VALUES ${identities.scoped}) AS fool " +
                    "WHERE fool.column2 = CAST($account AS BLOB) AND fool.column1 = $network))"
            }
        val matchingIdentity =
            if (legacy == null) {
                checkNotNull(scoped)
            } else if (scoped == null) {
                legacy
            } else {
                "($legacy OR $scoped)"
            }
        return if (reaction) {
            "NOT $matchingIdentity"
        } else {
            "NOT (${column(alias, "kind")} IN ($CONVERSATION_KIND_SQL) " +
                "AND ${column(alias, "isSelf")} = 0 AND $matchingIdentity)"
        }
    }

    companion object {
        /**
         * Fool exclusion across networks. There are exactly three foldings, so three fixed terms
         * keyed on [caseMappingExpr] cover every network and the SQL stays constant as the network
         * list changes. A missing identity row means CASEMAPPING was never advertised: RFC1459 by
         * protocol default.
         */
        fun notFoolAnyCasemap(
            spec: MessageVisibilitySpec,
            caseMappingExpr: String,
            alias: String = "m",
            networkIdExpr: String? = null,
        ): String = anyCasemap(spec, caseMappingExpr, networkIdExpr) { it.notFool(alias) }

        fun attentionPermissionsAnyCasemap(
            spec: MessageVisibilitySpec,
            caseMappingExpr: String,
            bufferTypeExpr: String,
            alias: String = "m",
            networkIdExpr: String? = null,
        ): String = anyCasemap(spec, caseMappingExpr, networkIdExpr) { it.attentionPermissions(bufferTypeExpr, alias) }

        fun reactionAttentionPermissionsAnyCasemap(
            spec: MessageVisibilitySpec,
            caseMappingExpr: String,
            bufferTypeExpr: String,
            networkIdExpr: String? = null,
        ): String =
            if (!spec.hasFools) {
                TRUE
            } else {
                anyCasemap(spec, caseMappingExpr, networkIdExpr, asciiCasemapName = true) {
                    it.attentionPermissions(bufferTypeExpr, "r", reaction = true)
                }
            }

        private fun anyCasemap(
            spec: MessageVisibilitySpec,
            caseMappingExpr: String,
            networkIdExpr: String?,
            asciiCasemapName: Boolean = false,
            predicate: (MessageVisibilitySql) -> String,
        ): String {
            // Account spelling is exact, independent of the network's nickname folding.
            if (spec.fools.isEmpty()) return predicate(MessageVisibilitySql(spec, networkIdExpr = networkIdExpr))
            val rfc1459 = IrcCaseMapping.Rfc1459.rawName
            val strict = IrcCaseMapping.Rfc1459Strict.rawName
            val storedCasemap = "COALESCE($caseMappingExpr,'$rfc1459')"
            val casemap = if (asciiCasemapName) "($storedCasemap COLLATE NOCASE)" else "LOWER($storedCasemap)"
            return listOf(
                "$casemap = '$rfc1459'" to IrcCaseMapping.Rfc1459,
                "$casemap = '$strict'" to IrcCaseMapping.Rfc1459Strict,
                // ASCII, plus every unrecognized advertisement.
                "$casemap NOT IN ('$rfc1459','$strict')" to IrcCaseMapping.Ascii,
            ).joinToString(separator = " OR ", prefix = "(", postfix = ")") { (test, mapping) ->
                "($test AND ${predicate(MessageVisibilitySql(spec, IrcIdentityRules(mapping), networkIdExpr))})"
            }
        }
    }
}

/** The PagingSource and its positional count deliberately share this exact timeline predicate. */
internal fun messagePagingQuery(
    bufferId: Long,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery =
    SimpleSQLiteQuery(
        "SELECT m.* FROM messages m WHERE m.bufferId = ? " +
            "AND ${MessageVisibilitySql(spec, identityRules).timeline()} " +
            "ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC",
        arrayOf(bufferId),
    )

/**
 * The single newest row [messagePagingQuery] would present, or none when the filter admits none.
 *
 * Deliberately the same predicate and the same ordering with `LIMIT 1`, because this IS the
 * presented list's ceiling: timeline seams clamp against it so a gap edge resolved in raw
 * message-store coordinates cannot come to rest above every row the reader can actually see.
 */
internal fun newestPresentedMessageQuery(
    bufferId: Long,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery =
    SimpleSQLiteQuery(
        "SELECT m.* FROM messages m WHERE m.bufferId = ? " +
            "AND ${MessageVisibilitySql(spec, identityRules).timeline()} " +
            "ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT 1",
        arrayOf(bufferId),
    )

/** Oldest row the same visibility-filtered PagingSource would present. */
internal fun oldestPresentedMessageQuery(
    bufferId: Long,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery =
    SimpleSQLiteQuery(
        "SELECT m.* FROM messages m WHERE m.bufferId = ? " +
            "AND ${MessageVisibilitySql(spec, identityRules).timeline()} " +
            "ORDER BY m.serverTime ASC, m.timelineOrder ASC, m.id ASC LIMIT 1",
        arrayOf(bufferId),
    )

internal fun countTimelineNewerQuery(
    bufferId: Long,
    serverTime: Long,
    id: Long,
    timelineOrder: Long,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery =
    SimpleSQLiteQuery(
        "SELECT COUNT(*) FROM messages m WHERE m.bufferId = ? " +
            "AND (m.serverTime > ? OR (m.serverTime = ? AND (m.timelineOrder > ? OR " +
            "(m.timelineOrder = ? AND m.id > ?)))) " +
            "AND ${MessageVisibilitySql(spec, identityRules).timeline()}",
        arrayOf(bufferId, serverTime, serverTime, timelineOrder, timelineOrder, id),
    )

/**
 * Count visible unread rows in the newest [beforeIndex] timeline positions. Paging placeholders and
 * max-size page drops do not participate: the same SQL predicate and ordering as the PagingSource
 * determine the viewport prefix. The outer limit bounds work once the UI's 99+ cap is reached.
 */
internal fun countVisibleUnreadInTimelinePrefixQuery(
    bufferId: Long,
    beforeIndex: Int,
    after: TimelineAnchor,
    maxCount: Int,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery {
    val visibility = MessageVisibilitySql(spec, identityRules)
    return SimpleSQLiteQuery(
        "SELECT COUNT(*) FROM (" +
            "SELECT 1 FROM (" +
            "SELECT m.* FROM messages m WHERE m.bufferId = ? " +
            "AND ${visibility.timeline()} ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT ?" +
            ") AS m WHERE (m.serverTime > ? OR " +
            "(m.serverTime = ? AND (m.timelineOrder > ? OR " +
            "(m.timelineOrder = ? AND m.id > ?)))) " +
            "AND ${visibility.visibleUnread()} LIMIT ?" +
            ") AS capped",
        arrayOf<Any>(
            bufferId,
            beforeIndex.coerceAtLeast(0),
            after.serverTime,
            after.serverTime,
            after.timelineOrder,
            after.timelineOrder,
            after.eventId,
            maxCount.coerceAtLeast(0),
        ),
    )
}

internal fun firstVisibleUnreadQuery(
    bufferId: Long,
    after: TimelineAnchor,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery =
    SimpleSQLiteQuery(
        "SELECT m.* FROM messages m WHERE m.bufferId = ? " +
            "AND (m.serverTime > ? OR (m.serverTime = ? AND (m.timelineOrder > ? OR " +
            "(m.timelineOrder = ? AND m.id > ?)))) " +
            "AND ${MessageVisibilitySql(spec, identityRules).visibleUnread()} " +
            "ORDER BY m.serverTime ASC, m.timelineOrder ASC, m.id ASC LIMIT 1",
        arrayOf<Any>(
            bufferId,
            after.serverTime,
            after.serverTime,
            after.timelineOrder,
            after.timelineOrder,
            after.eventId,
        ),
    )

/**
 * Oldest unread nick mention among the newest [beforeIndex] visible-timeline rows: the nearest
 * such mention sitting strictly below the viewport (reversed list, index < firstVisibleItemIndex).
 * Mention attention uses the message buffer's category permission, independently of ordinary unread.
 * Ordered ascending so the oldest (closest to the viewport edge) wins.
 */
internal fun nearestUnreadMentionInPrefixQuery(
    bufferId: Long,
    beforeIndex: Int,
    after: TimelineAnchor,
    spec: MessageVisibilitySpec,
    identityRules: IrcIdentityRules = IrcIdentityRules(),
): SimpleSQLiteQuery {
    val visibility = MessageVisibilitySql(spec, identityRules)
    return SimpleSQLiteQuery(
        "SELECT m.* FROM (" +
            "SELECT m.* FROM messages m WHERE m.bufferId = ? " +
            "AND ${visibility.timeline()} ORDER BY m.serverTime DESC, m.timelineOrder DESC, m.id DESC LIMIT ?" +
            ") AS m WHERE (m.serverTime > ? OR " +
            "(m.serverTime = ? AND (m.timelineOrder > ? OR " +
            "(m.timelineOrder = ? AND m.id > ?)))) " +
            "AND ${visibility.mentionAttention("(SELECT type FROM buffers WHERE id = m.bufferId)")} " +
            "ORDER BY m.serverTime ASC, m.timelineOrder ASC, m.id ASC LIMIT 1",
        arrayOf<Any>(
            bufferId,
            beforeIndex.coerceAtLeast(0),
            after.serverTime,
            after.serverTime,
            after.timelineOrder,
            after.timelineOrder,
            after.eventId,
        ),
    )
}

/**
 * Keyset cursor into the cross-buffer stream.
 *
 * Activity uses the reaction's canonical time instead of the parent's server time. The source kind keeps
 * IDs from different tables distinct on a time tie. `timelineOrder` is local to a buffer: history
 * settle rewrites it independently in each room, so it cannot order a cross-buffer stream.
 */
data class GlobalFeedKey(
    val serverTime: Long,
    val id: Long,
    val kind: GlobalFeedKind = GlobalFeedKind.MESSAGE,
)

enum class GlobalFeedKind(
    internal val sortOrder: Int,
) {
    MESSAGE(0),
    REACTION(1),
}

/** Which side of a [GlobalFeedKey] a page reads, and whether the key row itself is included. */
internal enum class GlobalFeedSeek { OLDER, OLDER_OR_AT, NEWER }

/** Stored attention provenance to include in Activity. */
enum class ActivityFilter { ALL, MENTIONS, KEYWORDS, REACTIONS }

internal val ActivityFilter?.includesReactions: Boolean
    get() = this == ActivityFilter.ALL || this == ActivityFilter.REACTIONS

/**
 * Cross-buffer reverse-chronological conversation stream, newest first.
 *
 * Lifecycle exclusions match [io.github.trevarj.motd.data.db.MessageDao.observeInvitations]; the
 * `event_redirects` anti-join is defensive only — `CanonicalTimelineStore.coalesce` already deletes
 * the losing row.
 *
 * Both streams exclude locally hidden networks. The ordinary feed also excludes archived buffers
 * and every fool. Activity includes archived buffers and applies attention permissions using each
 * row's own network casemap.
 *
 * [key] seeks one page without OFFSET; a null key reads the newest page. [GlobalFeedSeek.NEWER] is the
 * prepend direction and returns rows oldest-first, so the caller reverses them.
 */
internal fun globalFeedPagingQuery(
    spec: MessageVisibilitySpec,
    key: GlobalFeedKey? = null,
    seek: GlobalFeedSeek = GlobalFeedSeek.OLDER,
    limit: Int? = null,
    activityFilter: ActivityFilter? = null,
    hideBotSenders: Boolean = false,
): SimpleSQLiteQuery {
    val newer = key != null && seek == GlobalFeedSeek.NEWER
    val direction = if (newer) "ASC" else "DESC"
    val limitClause = if (limit == null) "" else " LIMIT ?"
    val mixed = activityFilter == ActivityFilter.ALL
    val reactionAnchor = key?.kind == GlobalFeedKind.REACTION && activityFilter.includesReactions
    val merge = mixed || reactionAnchor
    val messageSql =
        if (activityFilter != ActivityFilter.REACTIONS) {
            val mentions = "m.directMention = 1"
            val keywords = "m.keywordMatch IN ('SILENT','ALERT')"
            val provenance =
                when (activityFilter) {
                    null, ActivityFilter.REACTIONS -> ""
                    ActivityFilter.ALL -> "($mentions OR $keywords)"
                    ActivityFilter.MENTIONS -> mentions
                    ActivityFilter.KEYWORDS -> keywords
                }
            // The persisted aggregate bounds the Activity message branch to the sparse attention index.
            val attention = if (activityFilter == null) "" else "AND m.hasMention = 1 AND m.isSelf = 0 AND $provenance "
            val visibility =
                if (activityFilter == null) {
                    MessageVisibilitySql.notFoolAnyCasemap(spec, "ni.caseMapping", networkIdExpr = "b.networkId")
                } else {
                    MessageVisibilitySql.attentionPermissionsAnyCasemap(spec, "ni.caseMapping", "b.type", networkIdExpr = "b.networkId")
                }
            GLOBAL_FEED_PROJECTION +
                (if (mixed) MESSAGE_ACTIVITY_PROJECTION else "") +
                "FROM messages m $GLOBAL_FEED_ROOM_JOINS " +
                GLOBAL_FEED_ACTIVE_ROOM +
                (if (activityFilter == null) "AND b.archived = 0 " else "") +
                GLOBAL_FEED_ACTIVE_PARENT +
                attention +
                (if (activityFilter != null && hideBotSenders) NON_BOT_SENDERS else "") +
                "AND $MESSAGE_NOT_BLOCKED AND $visibility " +
                keysetPredicate(key, seek, GlobalFeedKind.MESSAGE, "m.serverTime", "m.id") +
                "ORDER BY m.serverTime $direction, m.id $direction" +
                limitClause
        } else {
            null
        }
    val reactionPage =
        if (activityFilter.includesReactions) {
            val visibility =
                MessageVisibilitySql.reactionAttentionPermissionsAnyCasemap(spec, "ni.caseMapping", "b.type", networkIdExpr = "b.networkId")
            val base =
                GLOBAL_FEED_PROJECTION +
                    REACTION_ACTIVITY_PROJECTION +
                    (if (merge) REACTION_ACTIVITY_SORT else "") +
                    "FROM reactions r CROSS JOIN messages m ON m.id = r.targetEventId AND m.bufferId = r.bufferId " +
                    "$GLOBAL_FEED_ROOM_JOINS " +
                    GLOBAL_FEED_ACTIVE_ROOM +
                    GLOBAL_FEED_ACTIVE_PARENT +
                    "AND m.isSelf = 1 AND r.activitySender IS NOT NULL AND $visibility " +
                    (if (hideBotSenders) NON_BOT_REACTORS else "")
            val order = "ORDER BY r.activityAt $direction, r.id $direction$limitClause"
            if (reactionAnchor) {
                // Older SQLite versions only seek the leading column of a tuple with a rowid
                // suffix. Split the equal-time ID range from the strict time range.
                val idComparison = seek.idComparison()
                val timeComparison = if (newer) ">" else "<"
                "SELECT * FROM ($base AND r.activityAt = ? AND r.id $idComparison ? $order) UNION ALL " +
                    "SELECT * FROM ($base AND r.activityAt $timeComparison ? $order)"
            } else {
                val reactionSeek =
                    if (key == null) {
                        "AND r.activityAt IS NOT NULL "
                    } else {
                        keysetPredicate(key, seek, GlobalFeedKind.REACTION, "r.activityAt", "r.id")
                    }
                val query = "$base$reactionSeek$order"
                if (merge) "SELECT * FROM ($query)" else query
            }
        } else {
            null
        }
    // Every input is capped independently; the merge sees at most three pages in one snapshot.
    val sql =
        if (merge) {
            val messagePage = if (messageSql == null) "" else "SELECT * FROM ($messageSql) UNION ALL "
            "$messagePage$reactionPage ORDER BY feedTime $direction, feedKind $direction, feedId $direction$limitClause"
        } else {
            messageSql ?: checkNotNull(reactionPage)
        }
    return SimpleSQLiteQuery(
        sql,
        buildList<Any> {
            if (messageSql != null) addFeedSeekArgs(key, limit, GlobalFeedKind.MESSAGE)
            if (reactionPage != null) {
                if (reactionAnchor) {
                    val anchor = checkNotNull(key)
                    add(anchor.serverTime)
                    add(anchor.id)
                    limit?.let { add(it) }
                    add(anchor.serverTime)
                    limit?.let { add(it) }
                } else {
                    addFeedSeekArgs(key, limit, GlobalFeedKind.REACTION)
                }
            }
            if (merge && limit != null) add(limit)
        }.toTypedArray(),
    )
}

private val SERVICE_BOT_NICK_SQL = serviceBotNicks.joinToString(",") { "'${it.replace("'", "''")}'" }
private val NON_BOT_SENDERS = "AND m.isBot = 0 AND m.sender COLLATE NOCASE NOT IN ($SERVICE_BOT_NICK_SQL) "
private val NON_BOT_REACTORS = "AND r.activityIsBot = 0 AND r.activitySender COLLATE NOCASE NOT IN ($SERVICE_BOT_NICK_SQL) "

private const val GLOBAL_FEED_PROJECTION =
    "SELECT m.*, b.displayName AS bufferDisplayName, n.name AS networkName, " +
        "b.type AS bufferType, b.networkId AS networkId, " +
        "b.avatarOverrideModel AS avatarOverrideModel, " +
        "ni.caseMapping AS caseMapping, ni.chanTypes AS chanTypes "

private val MESSAGE_ACTIVITY_PROJECTION =
    ", NULL AS activity_reaction_id, NULL AS activity_reaction_at, NULL AS activity_reaction_sender, " +
        "NULL AS activity_reaction_account, NULL AS activity_reaction_emoji, " +
        "m.serverTime AS feedTime, ${GlobalFeedKind.MESSAGE.sortOrder} AS feedKind, m.id AS feedId "

private const val REACTION_ACTIVITY_PROJECTION =
    ", r.id AS activity_reaction_id, r.activityAt AS activity_reaction_at, r.activitySender AS activity_reaction_sender, " +
        "r.activityAccount AS activity_reaction_account, " +
        "r.emoji AS activity_reaction_emoji "

private val REACTION_ACTIVITY_SORT = ", r.activityAt AS feedTime, ${GlobalFeedKind.REACTION.sortOrder} AS feedKind, r.id AS feedId "

// CROSS JOIN keeps the driving table in chronological index order instead of visiting rooms first.
private const val GLOBAL_FEED_ROOM_JOINS =
    "CROSS JOIN buffers b ON b.id = m.bufferId " +
        "JOIN networks n ON n.id = b.networkId " +
        "LEFT JOIN network_identity ni ON ni.networkId = b.networkId " +
        "LEFT JOIN event_redirects redirect ON redirect.losingEventId = m.id"

private const val GLOBAL_FEED_ACTIVE_ROOM = "WHERE b.type IN ('CHANNEL','QUERY') AND b.dismissed = 0 AND n.hiddenLocally = 0 "

private fun keysetPredicate(
    key: GlobalFeedKey?,
    seek: GlobalFeedSeek,
    kind: GlobalFeedKind,
    time: String,
    id: String,
): String {
    if (key == null) return ""
    val newer = seek == GlobalFeedSeek.NEWER
    val comparison = if (newer) ">" else "<"
    if (key.kind != kind) {
        // At an equal timestamp the entire other source is on the same side of the cursor.
        val includeEqual = (kind.sortOrder > key.kind.sortOrder) == newer
        val timeComparison = if (includeEqual) "$comparison=" else comparison
        return "AND $time $timeComparison ? "
    }
    return "AND $time $comparison= ? AND ($time $comparison ? OR $id ${seek.idComparison()} ?) "
}

private fun GlobalFeedSeek.idComparison(): String =
    when (this) {
        GlobalFeedSeek.OLDER -> "<"
        GlobalFeedSeek.OLDER_OR_AT -> "<="
        GlobalFeedSeek.NEWER -> ">"
    }

private fun MutableList<Any>.addFeedSeekArgs(
    key: GlobalFeedKey?,
    limit: Int?,
    kind: GlobalFeedKind,
) {
    if (key != null) {
        add(key.serverTime)
        if (key.kind == kind) {
            add(key.serverTime)
            add(key.id)
        }
    }
    if (limit != null) add(limit)
}

private fun allOf(vararg clauses: String): String =
    clauses
        .filterNot { it == TRUE }
        .distinct()
        .joinToString(" AND ")
        .ifEmpty { TRUE }

private fun column(
    alias: String,
    name: String,
): String = if (alias.isEmpty()) name else "$alias.$name"

/**
 * Fool sets can exceed SQLite's bind-variable limit. Every value is represented losslessly as a
 * UTF-8 blob literal instead of dropping values or allocating one bind slot per nick.
 */
private fun sqlBlobLiteral(value: String): String =
    buildString(value.length * 2 + 3) {
        append("X'")
        for (byte in value.encodeToByteArray()) {
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
        append('\'')
    }

private const val TRUE = "1"
private const val HEX = "0123456789abcdef"
private val PRESENCE_KIND_SQL = PRESENCE_KINDS.joinToString(",") { "'${it.name}'" }
private val ACTOR_PRESENCE_KIND_SQL = ACTOR_PRESENCE_KINDS.joinToString(",") { "'${it.name}'" }
internal val CONVERSATION_KIND_SQL = CONVERSATION_KINDS.joinToString(",") { "'${it.name}'" }
private val GLOBAL_FEED_ACTIVE_PARENT =
    "AND b.pendingCloseAt IS NULL AND b.redirectToRoomId IS NULL " +
        "AND redirect.losingEventId IS NULL AND m.kind IN ($CONVERSATION_KIND_SQL) "
