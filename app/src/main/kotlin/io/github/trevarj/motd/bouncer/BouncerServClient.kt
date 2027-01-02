package io.github.trevarj.motd.bouncer

import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.irc.client.IrcDisconnectedException
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.service.ImmediateWireAcceptance
import io.github.trevarj.motd.service.SendAcceptance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** soju's service user, on a bouncer root only: see [isBouncerConsole]. */
const val BOUNCER_SERV_NICK = "BouncerServ"

/**
 * Bare nick test. Safe only where the network is already known to be a bouncer root; anywhere else a
 * real user can hold this nick, so use [isBouncerConsole].
 */
fun isBouncerServ(name: String): Boolean = name.equals(BOUNCER_SERV_NICK, ignoreCase = true)

/**
 * The console test for a name whose room does not exist yet. The network row is read only when the
 * nick matches.
 */
suspend fun NetworkDao.isBouncerConsole(
    networkId: Long,
    name: String,
): Boolean = isBouncerServ(name) && byId(networkId)?.role == NetworkRole.BOUNCER_ROOT

/**
 * The console test for a stored room. No role read: only a bouncer root ever types this nick SERVER
 * (BufferStore.getOrCreate and MIGRATION_35_36 are both role-scoped).
 */
val BufferEntity.isBouncerConsole: Boolean
    get() = type == BufferType.SERVER && isBouncerServ(ircTarget)

data class BouncerServCapabilities(
    val commandPaths: Set<String> = emptySet(),
    val verified: Boolean = false,
) {
    val administrator: Boolean get() = commandPaths.any { it.startsWith("server ") || it.startsWith("user create") }

    fun supports(path: String): Boolean = path.lowercase() in commandPaths
}

sealed interface BouncerServResult {
    val displayCommand: String

    data class Success(
        override val displayCommand: String,
        val replies: List<String>,
    ) : BouncerServResult

    data class Timeout(
        override val displayCommand: String,
        val replies: List<String>,
    ) : BouncerServResult

    data class Disconnected(
        override val displayCommand: String,
    ) : BouncerServResult

    data class Failed(
        override val displayCommand: String,
        val message: String,
    ) : BouncerServResult
}

interface BouncerServClient {
    /** Route-bound commands must never follow a reconnect or a network rename while waiting for the console. */
    suspend fun execute(
        rootNetworkId: Long,
        command: BouncerServCommand,
        routeIsCurrent: (() -> Boolean)? = null,
    ): BouncerServResult

    suspend fun deleteNetwork(
        rootNetworkId: Long,
        netId: String,
        expectedSession: Any,
        listingIsCurrent: () -> Boolean,
    ): BouncerServResult

    suspend fun probe(rootNetworkId: Long): BouncerServCapabilities
}

data class BouncerServSession(
    val token: Any,
    val events: Flow<IrcEvent>,
    val send: suspend (String) -> SendAcceptance,
    val sendCommand: suspend (IrcMessage, () -> Unit) -> Boolean,
    val isCurrent: () -> Boolean,
)

interface BouncerServSessionProvider {
    suspend fun session(rootNetworkId: Long): BouncerServSession?
}

@Singleton
class ConnectionBouncerServSessionProvider
    @Inject
    constructor(
        private val connections: io.github.trevarj.motd.service.ConnectionManager,
    ) : BouncerServSessionProvider {
        override suspend fun session(rootNetworkId: Long): BouncerServSession? {
            val client = connections.clientFor(rootNetworkId) ?: return null
            val isCurrent = {
                connections.clientFor(rootNetworkId) === client && client.state.value is IrcClientState.Ready
            }
            return BouncerServSession(
                token = client,
                events = client.broadcastEvents,
                send = { wire ->
                    val bufferId = connections.ensureQueryBuffer(rootNetworkId, BOUNCER_SERV_NICK)
                    connections.sendMessage(bufferId, wire)
                },
                // Keep the delete acknowledgement and NETWORK notification on the live event stream.
                sendCommand = { message, beforeWrite -> client.sendIfConnected(message, onWrite = beforeWrite) },
                isCurrent = isCurrent,
            )
        }
    }

@Singleton
class BouncerServClientImpl
    @Inject
    constructor(
        private val sessions: BouncerServSessionProvider,
    ) : BouncerServClient {
        private val locks = java.util.concurrent.ConcurrentHashMap<Long, Mutex>()

        override suspend fun execute(
            rootNetworkId: Long,
            command: BouncerServCommand,
            routeIsCurrent: (() -> Boolean)?,
        ): BouncerServResult =
            locks.getOrPut(rootNetworkId) { Mutex() }.withLock {
                val session =
                    sessions.session(rootNetworkId)
                        ?: return@withLock BouncerServResult.Disconnected(command.display)
                try {
                    coroutineScope {
                        val replies = Channel<String>(Channel.UNLIMITED)
                        val collector =
                            launch(start = CoroutineStart.UNDISPATCHED) {
                                session.events.collect { event ->
                                    if (!session.isCurrent()) return@collect
                                    val chat = event as? IrcEvent.ChatMessage ?: return@collect
                                    if (routeIsCurrent != null && (chat.ctx.batchId != null || chat.ctx.isHistoryContext)) return@collect
                                    if (chat.kind != IrcEvent.ChatKind.PRIVMSG ||
                                        !isBouncerServ(chat.source.nick)
                                    ) {
                                        return@collect
                                    }
                                    replies.send(chat.text)
                                }
                            }
                        try {
                            if (routeIsCurrent != null) {
                                // As for network deletion, validate under the socket write lock. These controls
                                // can only use the selected live route, never the durable message queue.
                                val request = IrcMessage(command = "PRIVMSG", params = listOf(BOUNCER_SERV_NICK, command.wire))
                                val written =
                                    session.sendCommand(request) {
                                        if (!session.isCurrent() || !routeIsCurrent()) throw IrcDisconnectedException(request.command, null)
                                    }
                                if (!written) return@coroutineScope BouncerServResult.Disconnected(command.display)
                            } else {
                                // The normal send path persists only the redacted display command and
                                // deduplicates its echo against that same safe text.
                                when (val acceptance = session.send(command.wire)) {
                                    is SendAcceptance.Rejected -> {
                                        return@coroutineScope BouncerServResult.Failed(
                                            command.display,
                                            "BouncerServ command was not accepted: ${acceptance.reason}",
                                        )
                                    }

                                    is SendAcceptance.Accepted -> {
                                        when (acceptance.wireOutcome.await()) {
                                            ImmediateWireAcceptance.ACCEPTED -> {}

                                            ImmediateWireAcceptance.DISCONNECTED, ImmediateWireAcceptance.QUEUED -> {
                                                return@coroutineScope BouncerServResult.Disconnected(command.display)
                                            }

                                            ImmediateWireAcceptance.FAILED -> {
                                                return@coroutineScope BouncerServResult.Failed(
                                                    command.display,
                                                    "BouncerServ command wire write failed",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            val lines = mutableListOf<String>()
                            if (!command.expectsReply) {
                                return@coroutineScope BouncerServResult.Success(command.display, lines)
                            }
                            val completed =
                                withTimeoutOrNull(HARD_LIMIT_MS) {
                                    val first =
                                        withTimeoutOrNull(FIRST_REPLY_MS) { replies.receive() }
                                            ?: return@withTimeoutOrNull false
                                    lines += first
                                    while (true) {
                                        val next = withTimeoutOrNull(QUIET_WINDOW_MS) { replies.receive() } ?: break
                                        lines += next
                                    }
                                    true
                                } == true
                            if (completed) {
                                BouncerServResult.Success(command.display, lines)
                            } else {
                                BouncerServResult.Timeout(command.display, lines)
                            }
                        } finally {
                            collector.cancel()
                            replies.close()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    BouncerServResult.Failed(command.display, error.message ?: "BouncerServ command failed")
                }
            }

        override suspend fun deleteNetwork(
            rootNetworkId: Long,
            netId: String,
            expectedSession: Any,
            listingIsCurrent: () -> Boolean,
        ): BouncerServResult =
            locks.getOrPut(rootNetworkId) { Mutex() }.withLock {
                val display = "Delete soju network"
                val id = netId.toLongOrNull()
                if (id == null || id <= 0 || id.toString() != netId) {
                    return@withLock BouncerServResult.Failed(display, "Invalid soju network ID")
                }
                val session = sessions.session(rootNetworkId)
                if (session == null || session.token !== expectedSession || !session.isCurrent() || !listingIsCurrent()) {
                    return@withLock BouncerServResult.Disconnected(display)
                }
                val request = IrcMessage(command = "BOUNCER", params = listOf("DELNETWORK", netId))
                try {
                    withTimeoutOrNull(FIRST_REPLY_MS) {
                        val reply =
                            async(start = CoroutineStart.UNDISPATCHED) {
                                session.events.first { event ->
                                    when (event) {
                                        is IrcEvent.Disconnected -> {
                                            true
                                        }

                                        is IrcEvent.Raw -> {
                                            event.message.command == request.command && event.message.params == request.params &&
                                                "batch" !in event.message.tags && "draft/chathistory-context" !in event.message.tags
                                        }

                                        is IrcEvent.StandardReply -> {
                                            event.severity == IrcEvent.StandardReplySeverity.FAIL &&
                                                event.commandName == request.command && event.context == request.params &&
                                                event.ctx.batchId == null && !event.ctx.isHistoryContext
                                        }

                                        else -> {
                                            false
                                        }
                                    }
                                }
                            }
                        try {
                            val written =
                                session.sendCommand(request) {
                                    if (!session.isCurrent() || !listingIsCurrent()) {
                                        throw IrcDisconnectedException(request.command, null)
                                    }
                                }
                            if (!written) return@withTimeoutOrNull BouncerServResult.Disconnected(display)
                            val outcome = reply.await()
                            when {
                                outcome is IrcEvent.Disconnected || !session.isCurrent() -> BouncerServResult.Disconnected(display)
                                outcome is IrcEvent.StandardReply -> BouncerServResult.Failed(display, "Soju rejected network deletion")
                                else -> BouncerServResult.Success(display, emptyList())
                            }
                        } finally {
                            reply.cancel()
                        }
                    } ?: if (session.isCurrent()) {
                        BouncerServResult.Timeout(display, emptyList())
                    } else {
                        BouncerServResult.Disconnected(display)
                    }
                } catch (_: IrcDisconnectedException) {
                    BouncerServResult.Disconnected(display)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    BouncerServResult.Failed(display, "Could not send network deletion")
                }
            }

        override suspend fun probe(rootNetworkId: Long): BouncerServCapabilities {
            val first = execute(rootNetworkId, BouncerServCommands.help())
            if (first !is BouncerServResult.Success) return BouncerServCapabilities()
            val rootPaths = parseAvailableCommandPaths(first.replies)
            if (rootPaths.isEmpty()) return BouncerServCapabilities()
            val paths = rootPaths.toMutableSet()
            // Probe command families advertised by the root help. A failed family probe does not erase
            // the root paths: guided actions remain version-gated by the advertised list.
            val families =
                rootPaths
                    .filter { ' ' in it }
                    .mapTo(linkedSetOf()) { it.substringBefore(' ') }
            for (family in families) {
                val result = execute(rootNetworkId, BouncerServCommands.help(family))
                if (result is BouncerServResult.Success) {
                    paths += parseAvailableCommandPaths(result.replies, family)
                }
            }
            return BouncerServCapabilities(paths, verified = true)
        }

        private companion object {
            const val FIRST_REPLY_MS = 5_000L
            const val QUIET_WINDOW_MS = 400L
            const val HARD_LIMIT_MS = 15_000L
        }
    }

fun parseAvailableCommandPaths(
    lines: List<String>,
    family: String? = null,
): Set<String> {
    val paths = linkedSetOf<String>()
    var inCommands = false
    for (line in lines) {
        val trimmed = line.trim()
        val markerIndex = trimmed.indexOf("available commands:", ignoreCase = true)
        val commandText =
            if (markerIndex >= 0) {
                inCommands = true
                trimmed.substring(markerIndex + "available commands:".length)
            } else {
                if (!inCommands) continue
                trimmed
            }
        for (entry in commandText.split(',')) {
            val candidate = entry.substringBefore("  ").substringBefore(" - ").trim()
            if (candidate.isBlank()) continue
            val words = candidate.split(Regex("\\s+")).take(2)
            if (words.all { it.matches(Regex("[a-z][a-z0-9-]*")) }) {
                val path = words.joinToString(" ").lowercase()
                paths +=
                    when {
                        family == null || path.startsWith("${family.lowercase()} ") -> path
                        else -> "${family.lowercase()} $path"
                    }
            }
        }
    }
    return paths
}
