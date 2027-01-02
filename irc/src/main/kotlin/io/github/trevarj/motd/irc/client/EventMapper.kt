package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.event.MessageContext
import io.github.trevarj.motd.irc.event.ServerTimeSource
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport
import io.github.trevarj.motd.irc.proto.Prefix
import io.github.trevarj.motd.irc.proto.parseIrcPrefix
import io.github.trevarj.motd.irc.proto.reactionValue
import io.github.trevarj.motd.irc.proto.replyReference
import io.github.trevarj.motd.irc.proto.unreactionValue
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Maps an inbound [IrcMessage] to a domain [IrcEvent].
 *
 * Stateful only for NAMES accumulation (353 lines collected until 366). Everything else is a
 * pure function of the message plus the current self-nick / isupport passed in from the client.
 */
class EventMapper(
    /** Returns the client's current nick (tracked through NICK changes). */
    private val selfNick: () -> String,
    private val isupport: () -> Isupport,
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * Whether `soju.im/read` is negotiated on this connection. Guards inbound `READ` lines so a
     * connection that never negotiated soju's extension cannot emit spurious [IrcEvent.ReadMarker]
     * events from stray `READ` traffic. `MARKREAD` (IRCv3) is mapped unconditionally, as before.
     */
    private val sojuReadCap: () -> Boolean = { true },
    private val maxPendingNamesChannels: Int = MAX_PENDING_NAMES_CHANNELS,
    private val maxPendingNamesMembers: Int = MAX_PENDING_NAMES_MEMBERS,
    private val clientVersion: String = "motd",
) {
    init {
        require(maxPendingNamesChannels > 0)
        require(maxPendingNamesMembers > 0)
    }

    // channel(normalized) -> accumulating members for a pending NAMES (353..366) run.
    private val namesBuffers = HashMap<String, MutableList<IrcEvent.Names.Member>>()
    private val namesDisplay = HashMap<String, String>()
    private var pendingNamesMembers = 0

    /** Drop connection-scoped accumulators before a new transport generation starts. */
    fun reset() {
        namesBuffers.clear()
        namesDisplay.clear()
        pendingNamesMembers = 0
    }

    private data class ParsedServerTime(
        val value: Long,
        val source: ServerTimeSource,
    )

    private fun ctx(
        msg: IrcMessage,
        batchId: String?,
        historical: Boolean,
    ): MessageContext {
        val parsedTime = parseServerTime(msg.tags["time"], historical)
        return MessageContext(
            // A valueless tag is not an identity shared by every such message on the network.
            msgid = msg.tags["msgid"]?.takeIf(String::isNotEmpty),
            serverTime = parsedTime.value,
            account = msg.tags["account"],
            batchId = batchId ?: msg.tags["batch"],
            label = msg.tags["label"],
            serverTimeSource = parsedTime.source,
            isHistoryContext = "draft/chathistory-context" in msg.tags,
            clientTags = msg.tags.filterKeys { it.startsWith('+') },
            wireSequence = msg.wireSequence,
        )
    }

    private fun parseServerTime(
        time: String?,
        historical: Boolean,
    ): ParsedServerTime {
        if (time == null) {
            return if (historical) {
                ParsedServerTime(UNKNOWN_HISTORY_TIME, ServerTimeSource.UNKNOWN)
            } else {
                ParsedServerTime(now(), ServerTimeSource.LOCAL)
            }
        }
        return try {
            ParsedServerTime(Instant.parse(time).toEpochMilli(), ServerTimeSource.TAG)
        } catch (_: DateTimeParseException) {
            if (historical) {
                ParsedServerTime(UNKNOWN_HISTORY_TIME, ServerTimeSource.UNKNOWN)
            } else {
                ParsedServerTime(now(), ServerTimeSource.LOCAL)
            }
        }
    }

    private fun isSelf(source: Prefix?): Boolean {
        val nick = source?.nick ?: return false
        return isupport().normalize(nick) == isupport().normalize(selfNick())
    }

    /**
     * Map one message. Returns null when the message produces no event yet (e.g. an
     * intermediate NAMES 353 line, or a CTCP that was auto-answered).
     *
     * [ctcpReply] is invoked (fire-and-forget) with a NOTICE line to answer CTCP VERSION.
     */
    fun map(
        msg: IrcMessage,
        batchId: String? = null,
        ctcpReply: (IrcMessage) -> Unit = {},
    ): IrcEvent? = map(msg, batchId, historical = false, ctcpReply = ctcpReply)

    fun map(
        msg: IrcMessage,
        batchId: String?,
        historical: Boolean,
        ctcpReply: (IrcMessage) -> Unit = {},
    ): IrcEvent? {
        val c = { ctx(msg, batchId, historical) }
        return when (msg.command) {
            "PRIVMSG", "NOTICE" -> {
                mapChat(msg, c(), ctcpReply)
            }

            "TAGMSG" -> {
                mapTagMessage(msg, c())
            }

            "REDACT" -> {
                val source = msg.source ?: return IrcEvent.Raw(msg)
                val target = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                val targetMsgid = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
                IrcEvent.MessageRedacted(c(), source, target, targetMsgid, msg.params.getOrNull(2))
            }

            "JOIN" -> {
                mapJoin(msg, c())
            }

            "PART" -> {
                val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
                val channel = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                IrcEvent.Parted(c(), nick, channel, msg.params.getOrNull(1), isSelf(msg.source))
            }

            "QUIT" -> {
                val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
                IrcEvent.Quit(c(), nick, msg.params.getOrNull(0))
            }

            "KICK" -> {
                val channel = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                val victim = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
                val by = msg.source?.nick ?: ""
                IrcEvent.Kicked(
                    c(),
                    victim,
                    channel,
                    by,
                    msg.params.getOrNull(2),
                    isSelf = isupport().normalize(victim) == isupport().normalize(selfNick()),
                )
            }

            "NICK" -> {
                val from = msg.source?.nick ?: return IrcEvent.Raw(msg)
                val to = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                IrcEvent.NickChanged(c(), from, to, isSelf(msg.source), msg.wireSequence)
            }

            "TOPIC" -> {
                val channel = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                IrcEvent.TopicChanged(c(), channel, msg.params.getOrNull(1).orEmpty(), msg.source?.nick)
            }

            "331", "332" -> {
                mapTopicSnapshot(msg)
            }

            "MODE" -> {
                val target = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                val modes = msg.params.getOrNull(1).orEmpty()
                IrcEvent.ModeChanged(c(), target, modes, msg.params.drop(2))
            }

            "RENAME" -> {
                val oldName = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                val newName = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
                IrcEvent.ChannelRenamed(c(), msg.source?.nick, oldName, newName, msg.params.getOrNull(2))
            }

            "INVITE" -> {
                val nick = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                val channel = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
                IrcEvent.Invited(c(), msg.source?.nick ?: "", nick, channel)
            }

            "AWAY" -> {
                val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
                IrcEvent.AwayChanged(nick, msg.params.getOrNull(0))
            }

            // 305 RPL_UNAWAY / 306 RPL_NOWAWAY confirm our own away state. params[0] is our nick;
            // drop it so the remaining text can be rendered verbatim.
            "305", "306" -> {
                IrcEvent.SelfAwayChanged(
                    isAway = msg.command == "306",
                    text =
                        msg.params
                            .drop(1)
                            .joinToString(" ")
                            .trim(),
                    ctx = c().takeIf { it.label != null },
                )
            }

            "ACCOUNT" -> {
                val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
                val acct = msg.params.getOrNull(0)
                IrcEvent.AccountChanged(nick, if (acct == null || acct == "*") null else acct)
            }

            "CHGHOST" -> {
                val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
                val user = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
                val host = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
                IrcEvent.HostChanged(nick, user, host)
            }

            "SETNAME" -> {
                val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
                IrcEvent.RealnameChanged(nick, msg.params.getOrNull(0).orEmpty())
            }

            "FAIL", "WARN", "NOTE" -> {
                mapStandardReply(msg, c())
            }

            "MARKREAD" -> {
                mapMarkRead(msg)
            }

            // soju.im/read uses the READ command with the same timestamp= shape as MARKREAD. Only
            // map it on connections that negotiated soju's extension; otherwise stray READ traffic
            // (e.g. a non-soju server) must not synthesize ReadMarker events.
            "READ" -> {
                if (sojuReadCap()) mapMarkRead(msg) else null
            }

            "BOUNCER" -> {
                mapBouncer(msg)
            }

            "ERROR" -> {
                IrcEvent.ServerError(
                    "ERROR",
                    msg.params,
                    msg.params.lastOrNull().orEmpty(),
                    c().takeIf { it.label != null },
                )
            }

            // NAMES accumulation.
            "353" -> {
                if (historical) return IrcEvent.Raw(msg)
                if (accumulateNames(msg)) {
                    val channel = msg.params.getOrNull(2) ?: msg.params.getOrNull(1).orEmpty()
                    IrcEvent.NamesStarted(channel)
                } else {
                    null
                }
            }

            "366" -> {
                if (historical) IrcEvent.Raw(msg) else finishNames(msg)
            }

            "352" -> {
                mapWho(msg)
            }

            "354" -> {
                mapWhox(msg)
            }

            "315" -> {
                IrcEvent.WhoxComplete(msg.params.getOrNull(1).orEmpty())
            }

            "730" -> {
                IrcEvent.MonitorOnline(
                    monitorTargets(msg).mapNotNull(::parseIrcPrefix),
                    wireSequence = msg.wireSequence,
                )
            }

            "731" -> {
                IrcEvent.MonitorOffline(monitorTargets(msg), msg.wireSequence)
            }

            "732" -> {
                IrcEvent.MonitorList(monitorTargets(msg))
            }

            "733" -> {
                IrcEvent.MonitorListEnd
            }

            "734" -> {
                IrcEvent.MonitorLimitExceeded(
                    limit = msg.params.getOrNull(1)?.toIntOrNull(),
                    targets =
                        msg.params
                            .getOrNull(2)
                            .orEmpty()
                            .split(',')
                            .filter(String::isNotBlank),
                    text = msg.params.lastOrNull().orEmpty(),
                )
            }

            else -> {
                mapNumericOrRaw(msg)
            }
        }
    }

    private companion object {
        /** Stable sentinel: unknown history sorts before timestamped chat instead of as "now". */
        const val UNKNOWN_HISTORY_TIME = 0L
        const val MAX_PENDING_NAMES_CHANNELS = 64
        const val MAX_PENDING_NAMES_MEMBERS = 10_000
    }

    private fun mapChat(
        msg: IrcMessage,
        ctx: MessageContext,
        ctcpReply: (IrcMessage) -> Unit,
    ): IrcEvent? {
        val source = msg.source ?: Prefix(nick = "")
        val target = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
        var text = msg.params.getOrNull(1).orEmpty()
        val kind: IrcEvent.ChatKind

        // CTCP handling: \x01 ... \x01
        if (text.length >= 2 && text.first() == '' && text.last() == '') {
            val inner = text.substring(1, text.length - 1)
            when {
                inner.startsWith("ACTION ") -> {
                    text = inner.removePrefix("ACTION ")
                    kind = IrcEvent.ChatKind.ACTION
                }

                inner == "ACTION" -> {
                    text = ""
                    kind = IrcEvent.ChatKind.ACTION
                }

                inner == "VERSION" && msg.command == "PRIVMSG" -> {
                    // Answer CTCP VERSION with a NOTICE; emit nothing.
                    ctcpReply(
                        IrcMessage(
                            command = "NOTICE",
                            params = listOf(source.nick, "\u0001VERSION $clientVersion\u0001"),
                        ),
                    )
                    return null
                }

                inner.startsWith("DCC") && msg.command == "PRIVMSG" -> {
                    return when (val dcc = parseDccPayload(inner)) {
                        is ParsedDcc.Send -> {
                            IrcEvent.DccSend(ctx, source, target, dcc.offer)
                        }

                        is ParsedDcc.Resume -> {
                            IrcEvent.DccResume(ctx, source, target, dcc.request)
                        }

                        is ParsedDcc.Accept -> {
                            IrcEvent.DccAccept(ctx, source, target, dcc.accepted)
                        }

                        is ParsedDcc.Unsupported -> {
                            IrcEvent.UnsupportedDcc(
                                ctx = ctx,
                                source = source,
                                target = target,
                                command = dcc.command,
                                reason = dcc.reason,
                                rawPayload = inner,
                            )
                        }

                        null -> {
                            null
                        }
                    }
                }

                else -> {
                    return null
                } // ignore other CTCP
            }
        } else {
            kind = if (msg.command == "NOTICE") IrcEvent.ChatKind.NOTICE else IrcEvent.ChatKind.PRIVMSG
        }

        return IrcEvent.ChatMessage(
            ctx = ctx,
            kind = kind,
            source = source,
            target = target,
            text = text,
            isSelf = isSelf(msg.source),
            replyToMsgid = msg.replyReference(),
            isBot = "bot" in msg.tags,
        )
    }

    private fun mapTagMessage(
        msg: IrcMessage,
        ctx: MessageContext,
    ): IrcEvent {
        val source = msg.source ?: Prefix(nick = "")
        val target = msg.params.getOrNull(0).orEmpty()
        val react = msg.reactionValue()
        val unreact = msg.unreactionValue()
        // Unreact travels as Raw so the app's sole Room writer owns the idempotent delete for both
        // live and CHATHISTORY paths without adding a second reaction-mutation boundary here.
        if (unreact != null) return IrcEvent.Raw(msg)
        val replyTag = msg.replyReference()
        return IrcEvent.TagMessage(
            ctx = ctx,
            source = source,
            target = target,
            typing = msg.tags["+typing"],
            reactEmoji = react,
            reactTargetMsgid = if (react != null) replyTag else null,
            isBot = "bot" in msg.tags,
        )
    }

    private fun mapJoin(
        msg: IrcMessage,
        ctx: MessageContext,
    ): IrcEvent {
        val nick = msg.source?.nick ?: return IrcEvent.Raw(msg)
        val channel = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
        // extended-join: JOIN <channel> <account> :<realname>
        val account = msg.params.getOrNull(1)?.let { if (it == "*") null else it }
        val realname = msg.params.getOrNull(2)
        val self = msg.selfNickAtRead?.let { isupport().normalize(it) == isupport().normalize(nick) } ?: isSelf(msg.source)
        return IrcEvent.Joined(ctx, nick, channel, account, realname, self, isBot = "bot" in msg.tags, wireSequence = msg.wireSequence)
    }

    private fun mapMarkRead(msg: IrcMessage): IrcEvent {
        val target = msg.params.getOrNull(0).orEmpty()
        val tsToken = msg.params.getOrNull(1) // "timestamp=<ISO>" or "timestamp=*"
        val value = tsToken?.substringAfter("timestamp=", "")
        val ts =
            when {
                value.isNullOrEmpty() || value == "*" -> {
                    null
                }

                else -> {
                    try {
                        Instant.parse(value).toEpochMilli()
                    } catch (_: DateTimeParseException) {
                        null
                    }
                }
            }
        return IrcEvent.ReadMarker(target, ts)
    }

    private fun mapStandardReply(
        msg: IrcMessage,
        ctx: MessageContext,
    ): IrcEvent {
        val commandName = msg.params.getOrNull(0) ?: return IrcEvent.Raw(msg)
        val code = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
        val description = msg.params.lastOrNull().orEmpty()
        val context =
            if (msg.params.size <= 3) {
                emptyList()
            } else {
                msg.params.subList(2, msg.params.lastIndex)
            }
        val severity =
            when (msg.command) {
                "FAIL" -> IrcEvent.StandardReplySeverity.FAIL
                "WARN" -> IrcEvent.StandardReplySeverity.WARN
                else -> IrcEvent.StandardReplySeverity.NOTE
            }
        if (severity == IrcEvent.StandardReplySeverity.FAIL &&
            commandName.equals("BATCH", ignoreCase = true) &&
            code in MULTILINE_REJECTION_CODES &&
            ctx.label != null
        ) {
            return IrcEvent.MultilineRejected(ctx, ctx.label, code, context, description)
        }
        return IrcEvent.StandardReply(ctx, severity, commandName, code, context, description)
    }

    private fun mapBouncer(msg: IrcMessage): IrcEvent {
        // BOUNCER NETWORK <netid> <attrs|*>
        if (msg.params.size != 3 || msg.params[0] != "NETWORK") return IrcEvent.Raw(msg)
        val netId = msg.params[1]
        if (netId.isBlank()) return IrcEvent.Raw(msg)
        val rawAttrs = msg.params[2]
        if (rawAttrs == "*") return IrcEvent.BouncerNetworkState(netId, emptyMap())
        val attrs = parseBouncerAttrs(rawAttrs) ?: return IrcEvent.Raw(msg)
        return IrcEvent.BouncerNetworkState(netId, attrs)
    }

    private fun accumulateNames(msg: IrcMessage): Boolean {
        // 353: <nick> <symbol> <channel> :<members>
        val channel = msg.params.getOrNull(2) ?: msg.params.getOrNull(1) ?: return false
        val key = isupport().normalize(channel)
        val started = key !in namesBuffers
        if (started && namesBuffers.size >= maxPendingNamesChannels) {
            throw IrcProtocolException("NAMES", "more than $maxPendingNamesChannels channels are pending")
        }
        namesDisplay[key] = channel
        val members = namesBuffers.getOrPut(key) { mutableListOf() }
        val list =
            msg.params
                .lastOrNull()
                .orEmpty()
                .split(' ')
                .filter { it.isNotEmpty() }
        val prefixChars = isupport().prefixModes.map { it.second }.toSet()
        for (entry in list) {
            var i = 0
            val prefixes = StringBuilder()
            while (i < entry.length && entry[i] in prefixChars) {
                prefixes.append(entry[i])
                i++
            }
            val rest = entry.substring(i)
            val identity = parseIrcPrefix(rest) ?: continue
            if (pendingNamesMembers >= maxPendingNamesMembers) {
                throw IrcProtocolException("NAMES", "more than $maxPendingNamesMembers members are pending")
            }
            members.add(
                IrcEvent.Names.Member(
                    identity.nick,
                    prefixes.toString(),
                    identity.user,
                    identity.host,
                ),
            )
            pendingNamesMembers++
        }
        return started
    }

    private fun finishNames(msg: IrcMessage): IrcEvent {
        val channel = msg.params.getOrNull(1) ?: msg.params.getOrNull(0).orEmpty()
        val key = isupport().normalize(channel)
        val members = namesBuffers.remove(key) ?: mutableListOf()
        pendingNamesMembers -= members.size
        val display = namesDisplay.remove(key) ?: channel
        return IrcEvent.Names(display, members, wireSequence = msg.wireSequence)
    }

    private fun mapWho(msg: IrcMessage): IrcEvent {
        val username = msg.params.getOrNull(2) ?: return IrcEvent.Raw(msg)
        val host = msg.params.getOrNull(3) ?: return IrcEvent.Raw(msg)
        val nick = msg.params.getOrNull(5)?.takeIf(String::isNotBlank) ?: return IrcEvent.Raw(msg)
        val flags = msg.params.getOrNull(6) ?: return IrcEvent.Raw(msg)
        if (!flags.startsWith('H') && !flags.startsWith('G')) return IrcEvent.Raw(msg)
        val realname = msg.params.getOrNull(7)?.substringAfter(' ', missingDelimiterValue = "")
        return IrcEvent.WhoRow(nick, username, host, flags, realname, msg)
    }

    private fun mapWhox(msg: IrcMessage): IrcEvent {
        // WHO <mask> %tuhnfar,<token> yields:
        // 354 <client> <token> <user> <host> <nick> <flags> <account> :<realname>
        val token =
            msg.params
                .getOrNull(1)
                ?.toIntOrNull()
                ?.takeIf { it in 0..999 }
                ?: return IrcEvent.Raw(msg)
        val username = msg.params.getOrNull(2)
        val host = msg.params.getOrNull(3)
        val nick = msg.params.getOrNull(4) ?: return IrcEvent.Raw(msg)
        val flags = msg.params.getOrNull(5)
        val accountRaw = msg.params.getOrNull(6)
        val realname = msg.params.getOrNull(7)
        val account = accountRaw?.takeUnless { it == "0" || it == "*" }
        return IrcEvent.WhoxRow(token, username, host, nick, account, flags, realname)
    }

    /** Map initial TOPIC replies without turning the join-time snapshot into a timeline event. */
    private fun mapTopicSnapshot(msg: IrcMessage): IrcEvent {
        // 331: <nick> <channel> :No topic is set
        // 332: <nick> <channel> :<topic>
        val channel = msg.params.getOrNull(1) ?: return IrcEvent.Raw(msg)
        val topic = if (msg.command == "331") "" else msg.params.getOrNull(2) ?: return IrcEvent.Raw(msg)
        return IrcEvent.TopicSnapshot(channel, topic)
    }

    private fun mapNumericOrRaw(msg: IrcMessage): IrcEvent {
        // Error numerics (4xx/5xx) surface as ServerError; everything else is Raw.
        val cmd = msg.command
        if (cmd.length == 3 && cmd.all { it.isDigit() } && (cmd[0] == '4' || cmd[0] == '5')) {
            val context = ctx(msg, null, false).takeIf { it.label != null }
            return IrcEvent.ServerError(cmd, msg.params, msg.params.lastOrNull().orEmpty(), context)
        }
        return IrcEvent.Raw(msg)
    }

    private fun monitorTargets(msg: IrcMessage): List<String> =
        msg.params
            .drop(1)
            .firstOrNull()
            .orEmpty()
            .split(',')
            .filter(String::isNotBlank)
}

private fun parseBouncerAttrs(raw: String): Map<String, String>? {
    if (raw.isEmpty()) return null
    val out = LinkedHashMap<String, String>()
    for (part in raw.splitToSequence(';')) {
        val eq = part.indexOf('=')
        if (part.isEmpty() || eq == 0 || part.any(Char::isWhitespace)) return null
        if (eq < 0) {
            out[part] = ""
        } else {
            out[part.substring(0, eq)] = unescapeAttrValue(part.substring(eq + 1))
        }
    }
    return out
}

private fun unescapeAttrValue(value: String): String {
    if (value.indexOf('\\') < 0) return value
    val sb = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        if (ch != '\\') {
            sb.append(ch)
            i++
            continue
        }
        if (i == value.length - 1) break
        when (val next = value[i + 1]) {
            ':' -> sb.append(';')
            's' -> sb.append(' ')
            '\\' -> sb.append('\\')
            'r' -> sb.append('\r')
            'n' -> sb.append('\n')
            else -> sb.append(next)
        }
        i += 2
    }
    return sb.toString()
}
