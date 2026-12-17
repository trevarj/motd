package io.github.trevarj.motd.service

import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ircTarget
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcService
import io.github.trevarj.motd.irc.client.ServiceIdentity
import io.github.trevarj.motd.irc.client.ServiceNetwork
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

internal sealed interface ServiceMenu {
    val networkId: Long
    val name: String

    data class Soju(
        override val networkId: Long,
        override val name: String,
    ) : ServiceMenu

    data class Guided(
        override val networkId: Long,
        override val name: String,
        val network: ServiceNetwork,
        val directMessage: IrcService?,
        val account: String?,
        val channels: List<String>,
        val session: Any,
        val request: suspend (ServiceTask) -> ServiceResult,
    ) : ServiceMenu
}

private fun BufferEntity.serviceQuery(): IrcService? = if (type == BufferType.QUERY) IrcService.entries.firstOrNull { it.nick.equals(ircTarget, ignoreCase = true) && ircTarget.all { c -> c.isLetter() && c < '\u0080' } } else null

internal fun BufferEntity.isServiceCandidate(): Boolean =
    pendingCloseAt == null && redirectToRoomId == null && !dismissed &&
        (type == BufferType.SERVER && ircTarget == ConnectionManagerImpl.SERVER_BUFFER_NAME || serviceQuery() != null)

internal fun serviceNetwork(
    row: NetworkEntity,
    secure: Boolean,
    server: String,
    version: String,
    support: Map<String, String>,
    upstream: Map<String, String>?,
): ServiceNetwork? {
    if (!secure || row.hiddenLocally) return null
    val network = support["NETWORK"]?.takeIf { it.isNotBlank() } ?: return null
    val binding = support["BOUNCER_NETID"]
    return when (row.role) {
        NetworkRole.BOUNCER_ROOT -> {
            null
        }

        NetworkRole.BOUNCER_CHILD -> {
            // No inference from Soju's editable network name, child host, or inherited credentials.
            if (version != "soju" || binding.isNullOrBlank() || binding == "*" || binding != row.bouncerNetId || upstream == null ||
                upstream["state"] != "connected" || upstream["tls"] != "1" || upstream["port"]?.let { it != "6697" } == true
            ) {
                return null
            }
            ServiceNetwork.LIBERA.takeIf {
                upstream["host"].equals("irc.libera.chat", true) && network.equals("Libera.Chat", true)
            }
        }

        NetworkRole.DIRECT -> {
            if (binding != null || row.wsUrl != null || !row.tls || row.parentId != null || row.bouncerNetId != null) return null
            when {
                row.isDirectLiberaEndpoint() -> {
                    ServiceNetwork.LIBERA.takeIf {
                        server.endsWith(".libera.chat", true) && version.startsWith("solanum-") && network.equals("Libera.Chat", true)
                    }
                }

                row.isDirectOftcEndpoint() -> {
                    ServiceNetwork.OFTC.takeIf { server.endsWith(".oftc.net", true) && network.equals("OFTC", true) }
                }

                version.startsWith("ergo-2.") -> {
                    ServiceNetwork.ERGO
                }

                else -> {
                    null
                }
            }
        }
    }
}

/** A review is valid only on the same socket, upstream session, identity and membership cycle. */
private data class Session(
    val identity: ServiceIdentity,
    val root: ServiceIdentity?,
    val nick: String,
    val rules: IrcIdentityRules,
    val membership: Any?,
    val network: ServiceNetwork,
)

@OptIn(ExperimentalCoroutinesApi::class)
internal fun ConnectionManager.serviceMenu(
    room: BufferEntity,
    networks: NetworkDao,
): Flow<ServiceMenu?> {
    if (!room.isServiceCandidate()) return flowOf(null)
    return networks.observeById(room.networkId).distinctUntilChanged().flatMapLatest { row ->
        if (row == null || row.hiddenLocally) return@flatMapLatest flowOf(null)
        if (row.role == NetworkRole.BOUNCER_ROOT) {
            return@flatMapLatest flowOf(ServiceMenu.Soju(row.id, row.name).takeIf { room.type == BufferType.SERVER })
        }
        val parent = row.parentId?.let { networks.observeById(it) } ?: flowOf(null)
        combine(parent, connectionStates) { root, _ ->
            val client = readyClientForRoute(row.id, networkFingerprint(row, root))
            val bouncer = root?.let { readyClientForRoute(it.id, networkFingerprint(it)) }
            Triple(root, client, bouncer)
        }.distinctUntilChanged().flatMapLatest live@{ (root, client, bouncer) ->
            if (client == null || row.role == NetworkRole.BOUNCER_CHILD && (root?.role != NetworkRole.BOUNCER_ROOT || bouncer == null)) {
                return@live flowOf(null)
            }
            val owner = ServiceOwner(this, networks, room, row, root, client, bouncer)
            val upstream =
                if (bouncer == null) {
                    flowOf(null)
                } else {
                    combine(bouncer.serviceIdentity, bouncer.bouncerNetworks) { identity, rows -> identity to rows[row.bouncerNetId] }
                }
            combine(client.state, client.serviceIdentity, client.joinedChannels, upstream) { _, _, _, _ -> owner.menu() }
        }
    }
}

private class ServiceOwner(
    private val connections: ConnectionManager,
    private val networks: NetworkDao,
    private val room: BufferEntity,
    private val row: NetworkEntity,
    private val root: NetworkEntity?,
    private val client: IrcClient,
    private val bouncer: IrcClient?,
) {
    private val route = networkFingerprint(row, root)
    private val rootRoute = root?.let { networkFingerprint(it) }
    private val query = room.serviceQuery()

    private fun session(): Session? {
        if (connections.readyClientForRoute(row.id, route) !== client) return null
        if (root != null && (
                bouncer == null || !bouncer.isSecureTransport || bouncer.serviceIdentity.value == null ||
                    connections.readyClientForRoute(root.id, checkNotNull(rootRoute)) !== bouncer
            )
        ) {
            return null
        }
        val ready = client.state.value as? IrcClientState.Ready ?: return null
        val identity = client.serviceIdentity.value ?: return null
        val upstream = bouncer?.bouncerNetworks?.value?.get(row.bouncerNetId)
        val network = serviceNetwork(row, client.isSecureTransport, identity.server, identity.version, ready.isupport, upstream) ?: return null
        if (network == ServiceNetwork.ERGO && (!client.hasCap("labeled-response") || !client.hasCap("batch"))) return null
        val rules = client.isupport.identityRules
        if (query != null && (!network.supports(query) || rules.isChannel(query.nick) || rules.normalize(room.name) != rules.normalize(query.nick))) return null
        return Session(identity, bouncer?.serviceIdentity?.value, ready.nick, rules, client.latestSelfMembershipEvent, network)
    }

    private suspend fun savedRouteMatches(): Boolean {
        val latest = networks.byId(row.id) ?: return false
        val parent = latest.parentId?.let { networks.byId(it) }
        return !latest.hiddenLocally && latest.role == row.role && parent?.role == root?.role &&
            networkFingerprint(latest, parent) == route && parent?.let { networkFingerprint(it) } == rootRoute
    }

    fun menu(): ServiceMenu.Guided? {
        val session = session() ?: return null
        val joined =
            client.joinedChannels.value
                .filter { session.rules.isChannel(it) && validServiceChannel(it) }
                .sorted()
        return ServiceMenu.Guided(
            row.id,
            row.name,
            session.network,
            query,
            session.identity.account,
            joined,
            session,
        ) action@{ task ->
            if (query != null && query != task.service) return@action ServiceResult.Unconfirmed
            val channel = task.channel

            fun current(): Boolean =
                this@ServiceOwner.session() == session && client.latestSelfMembershipEvent === session.membership &&
                    (channel == null || channel in client.joinedChannels.value)
            val result =
                performServiceTask(session.network, session.rules, session.identity.account, task) { command ->
                    if (!savedRouteMatches()) return@performServiceTask null
                    client
                        .requestService(session.identity, session.network, task.service, command) {
                            current() && (task !is ServiceTask.Register || channel != null && 'o' in client.selfChannelModes.value[session.rules.normalize(channel)].orEmpty())
                        }?.takeIf { session.network != ServiceNetwork.ERGO || it.labeled }
                        ?.lines
                }
            if (result != ServiceResult.NotRegistered || session.identity.account == null || channel == null) return@action result
            if (!savedRouteMatches()) return@action ServiceResult.Unconfirmed
            when (client.serviceOperator(session.identity, channel, ::current)) {
                true -> ServiceResult.NotRegistered
                false -> ServiceResult.NeedsOperator
                null -> ServiceResult.Unconfirmed
            }
        }
    }
}
