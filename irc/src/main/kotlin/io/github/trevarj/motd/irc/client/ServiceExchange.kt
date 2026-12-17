package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport
import io.github.trevarj.motd.irc.proto.Prefix
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** Only accept a complete, flat NAMES response naming self exactly once, with or without userhost-in-names. */
internal fun CorrelatedResponse.serviceSelfModes(
    server: String,
    nick: String,
    channel: String,
    support: Isupport,
): Set<Char>? {
    val opening = rootBatch ?: return null
    if (opening.params.getOrNull(1) != "labeled-response" || "batch" in opening.tags || "draft/chathistory-context" in opening.tags) return null
    val batch = opening.params[0].removePrefix("+")
    val rules = support.identityRules
    val self = rules.normalize(nick)
    val target = rules.normalize(channel)
    val prefix = support.prefixModes
    if (prefix.none { it.first == 'o' }) return null
    var result: Set<Char>? = null
    for ((index, line) in messages.withIndex()) {
        val source = line.source ?: return null
        if (source.nick != server || source.user != null || source.host != null || line.tags["batch"] != batch ||
            "draft/chathistory-context" in line.tags || "label" in line.tags ||
            line.params.firstOrNull()?.let(rules::normalize) != self
        ) {
            return null
        }
        if (index == messages.lastIndex) {
            return result.takeIf { line.command == "366" && line.params.getOrNull(1)?.let(rules::normalize) == target }
        }
        if (line.command != "353" || line.params.size != 4 || rules.normalize(line.params[2]) != target) return null
        for (entry in line.params[3].splitToSequence(' ')) {
            val raw = entry.substringBefore('!')
            val member = raw.dropWhile { glyph -> prefix.any { it.second == glyph } }
            if (rules.normalize(member) != self) continue
            if (result != null) return null
            val symbols = raw.take(raw.length - member.length)
            result = prefix.mapNotNullTo(mutableSetOf()) { (mode, glyph) -> mode.takeIf { glyph in symbols } }
        }
    }
    return null
}

/** Reference identity changes on every socket and every login/logout, including a re-login to the same account. */
class ServiceIdentity internal constructor(
    val server: String,
    val version: String,
    val account: String?,
)

enum class IrcService(
    val nick: String,
) {
    CHANNEL("ChanServ"),
    ACCOUNT("NickServ"),
    MEMO("MemoServ"),
}

enum class ServiceNetwork {
    ERGO,
    LIBERA,
    OFTC,
    ;

    fun supports(service: IrcService): Boolean = service != IrcService.MEMO || this == LIBERA

    internal fun matches(
        source: Prefix,
        service: IrcService,
    ): Boolean {
        if (!supports(service) || source.nick != service.nick) return false
        return when (this) {
            ERGO -> source.user == service.nick && source.host == "localhost"
            LIBERA -> source.user == service.nick && source.host == "services.libera.chat"
            OFTC -> source.user == "services" && source.host == "services.oftc.net"
        }
    }
}

class ServiceReply internal constructor(
    val lines: List<String>,
    val labeled: Boolean,
)

/**
 * One reader-owned exchange per socket. Do not feed generated service traffic to EventMapper:
 * in particular, private NOTICE routing to the server buffer is a user preference. Unlike
 * generic labeled commands, a service response can include an unrelated, live MODE change.
 */
internal class ServiceExchange {
    private val current = MutableStateFlow<ServiceIdentity?>(null)
    val identity = current.asStateFlow()
    private val mutex = Mutex()
    private var login: String? = null
    private var welcome: String? = null
    private var earlyLoginServer: String? = null
    private var earlyLoginConfirmed = false

    @Volatile private var pending: Request? = null
    private var disputed = false

    fun observes(msg: IrcMessage): Boolean =
        when (msg.command) {
            "001", "004", "900", "901", "903", "ACCOUNT", "NICK" -> true
            "BATCH" -> pending != null
            "NOTICE", "PRIVMSG" -> pending != null || msg.source?.nick?.endsWith("Serv", ignoreCase = true) == true
            else -> false
        }

    @Synchronized
    fun reset() {
        current.value = null
        login = null
        welcome = null
        earlyLoginServer = null
        earlyLoginConfirmed = false
        disputed = false
        pending?.replies?.close()
        pending = null
    }

    @Synchronized
    fun receive(
        msg: IrcMessage,
        nick: String,
        rules: IrcIdentityRules,
    ): Boolean {
        if (disputed || "draft/chathistory-context" in msg.tags) return false
        val source = msg.source
        when (msg.command) {
            "NOTICE", "PRIVMSG" -> {
                // A live conflicting userhost defeats a reserved-name assumption for this socket.
                // Neither a labeled reply nor playback can establish or restore that assumption.
                if (source != null && "batch" !in msg.tags && "label" !in msg.tags &&
                    msg.params.firstOrNull()?.let(rules::normalize) == rules.normalize(nick)
                ) {
                    val service = IrcService.entries.firstOrNull { rules.normalize(it.nick) == rules.normalize(source.nick) }
                    val identity = current.value
                    if (service != null && identity != null) {
                        val network =
                            when {
                                identity.version.startsWith("ergo-2.") -> ServiceNetwork.ERGO
                                identity.server.endsWith(".oftc.net", true) -> ServiceNetwork.OFTC
                                else -> ServiceNetwork.LIBERA
                            }
                        if (network.supports(service) && !network.matches(source, service)) {
                            disputed = true
                            current.value = null
                            pending?.replies?.close()
                            return false
                        }
                    }
                }
            }

            "001", "004", "900", "901", "903" -> {
                if (!msg.isLiveNickReply() || source == null || "label" in msg.tags) return false
                val target = msg.params.firstOrNull() ?: return false
                // Ergo can authenticate before NICK has been accepted: 900 * * account,
                // 903 *, then the welcome. Never carry this wildcard past registration.
                if (welcome == null && current.value == null && target == "*") {
                    when (msg.command) {
                        "900" -> {
                            login = msg.params.getOrNull(2)?.takeIf { msg.params[1] == "*" && it.isNotBlank() && it != "*" }
                            earlyLoginServer = source.nick
                            earlyLoginConfirmed = false
                        }

                        "903" -> {
                            earlyLoginConfirmed = source.nick == earlyLoginServer
                        }

                        "901" -> {
                            login = null
                        }
                    }
                    return false
                }
                if (msg.command == "001") {
                    welcome = source.nick
                    if (earlyLoginServer != null && (!earlyLoginConfirmed || earlyLoginServer != welcome)) login = null
                    return false
                }
                if (rules.normalize(target) != rules.normalize(nick) || source.nick != welcome && welcome != null) return false
                if (msg.command == "004") {
                    if (msg.params.size >= 3 && msg.params[1] == source.nick && welcome == source.nick) {
                        current.value = ServiceIdentity(source.nick, msg.params[2], login)
                    }
                } else if (msg.command == "900" || msg.command == "901") {
                    if (msg.params
                            .getOrNull(1)
                            ?.substringBefore('!')
                            ?.let(rules::normalize) != rules.normalize(nick)
                    ) {
                        return false
                    }
                    login = msg.params.getOrNull(2)?.takeIf { msg.command == "900" && it.isNotBlank() && it != "*" }
                    current.value = current.value?.let { ServiceIdentity(it.server, it.version, login) }
                }
            }

            "ACCOUNT", "NICK" -> {
                if (source?.user != null && rules.normalize(source.nick) == rules.normalize(nick) && "batch" !in msg.tags) {
                    if (msg.command == "ACCOUNT") login = msg.params.singleOrNull()?.takeUnless { it.isBlank() || it == "*" }
                    current.value = current.value?.let { ServiceIdentity(it.server, it.version, login) }
                }
            }
        }
        val request = pending ?: return false
        return request.receive(msg, rules)
    }

    suspend fun exchange(
        network: ServiceNetwork,
        service: IrcService,
        nick: String,
        command: String,
        labels: Boolean,
        useAlias: Boolean,
        send: suspend (IrcMessage, arm: () -> Unit) -> Boolean,
    ): ServiceReply? {
        if (!network.supports(service) || !mutex.tryLock()) return null
        val request = Request(network, service, nick, command, if (labels) UUID.randomUUID().toString() else null)
        return try {
            val tags = request.label?.let { mapOf("label" to it) }.orEmpty()
            val message =
                if (useAlias) {
                    val arguments = if (network == ServiceNetwork.ERGO) command.split(' ') else listOf(command)
                    IrcMessage(tags, command = service.nick.uppercase(), params = arguments)
                } else {
                    IrcMessage(tags, command = "PRIVMSG", params = listOf(service.nick, command))
                }
            if (!send(message) { synchronized(this) { pending = request } }) return null
            // Dismissing a card cannot unsend a command. Keep the private receiver (and lock)
            // until the answer arrives or expires, even when the caller leaves the chat.
            withContext(NonCancellable) { withTimeoutOrNull(8_000L) { request.await() } }
        } finally {
            synchronized(this) { if (pending === request) pending = null }
            request.replies.close()
            mutex.unlock()
        }
    }

    private class Request(
        val network: ServiceNetwork,
        val service: IrcService,
        val nick: String,
        val command: String,
        val label: String?,
    ) {
        val replies = Channel<String?>(128)
        private var batch: String? = null

        @Volatile private var labeled = false

        fun receive(
            msg: IrcMessage,
            rules: IrcIdentityRules,
        ): Boolean {
            val tag = msg.tags["label"]
            val ref = msg.tags["batch"]
            if (tag != null && tag != label) return false
            if (msg.command == "BATCH" && ref == null) {
                val id = msg.params.firstOrNull() ?: return false
                if (tag != null && id.startsWith('+') && id.length > 1 && msg.params.getOrNull(1) == "labeled-response" && batch == null) {
                    batch = id.drop(1)
                    labeled = true
                    return true
                }
                if (batch != null && id == "-$batch") {
                    replies.trySend(null)
                    return true
                }
                return false
            }
            if (msg.command != "NOTICE" && msg.command != "PRIVMSG" || msg.params.size != 2) return false
            val source = msg.source ?: return false
            val target = rules.normalize(msg.params[0])
            val self = rules.normalize(nick)
            if (rules.normalize(source.nick) == self && target == rules.normalize(service.nick) && msg.params[1] == command) return true
            if (target != self || !network.matches(source, service) || ref != batch || msg.tags.keys.any { it.startsWith('+') }) return false
            if (network == ServiceNetwork.ERGO && label != null && ref == null && tag == null) return false
            if (tag != null) labeled = true
            if (replies.trySend(msg.params[1].replace("\u0002", "").trim()).isFailure) replies.close()
            if (tag != null && batch == null) replies.trySend(null)
            return true
        }

        suspend fun await(): ServiceReply? {
            val lines = mutableListOf<String>()
            while (lines.size < 128) {
                // External services (Atheme, OFTC) can reply independently of the IRCd's ACK.
                // A quiet interval only delimits a candidate; the caller must match its subject.
                val result =
                    if (lines.isEmpty() || labeled) {
                        replies.receiveCatching()
                    } else {
                        withTimeoutOrNull(500L) { replies.receiveCatching() } ?: break
                    }
                if (result.isClosed) return null
                val line = result.getOrNull() ?: break
                if (line.isNotEmpty()) lines.add(line)
            }
            return if (lines.isEmpty() || lines.size >= 128) null else ServiceReply(lines, labeled)
        }
    }
}
