package io.github.trevarj.motd.ui.components

import androidx.compose.runtime.compositionLocalOf
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.ConnectionActivitySnapshot
import io.github.trevarj.motd.service.ConnectionRouteOwner
import io.github.trevarj.motd.service.networkFingerprint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

internal val LocalLiberaLogoNetworks = compositionLocalOf<Set<Long>> { emptySet() }

// Exact IRC hostnames and TLS ports from https://libera.chat/guides/connect (including the Tor alias).
private val liberaHosts =
    setOf(
        "irc.libera.chat",
        "irc.eu.libera.chat",
        "irc.us.libera.chat",
        "irc.au.libera.chat",
        "irc.ea.libera.chat",
        "irc.ipv4.libera.chat",
        "irc.ipv6.libera.chat",
        "palladium.libera.chat",
    )

private fun isLiberaTlsEndpoint(
    host: String,
    port: Int,
): Boolean = (port == 6697 || port == 7000 || port == 7070) && host.trim().removeSuffix(".").lowercase() in liberaHosts

private class ChildRoute(
    val netId: String,
    val fingerprint: String,
)

private class RootChildren(
    val fingerprint: String,
    val routes: MutableMap<Long, ChildRoute> = mutableMapOf(),
)

private data class ChildEvidence(
    val cache: StateFlow<Map<String, Map<String, String>>>,
    val netIds: Map<Long, String>,
)

private data class LogoEvidence(
    val directIds: Set<Long>,
    val children: Map<Long, ChildEvidence>,
)

private class LogoCandidates(
    networks: List<NetworkEntity>,
) {
    private val directRoutes =
        buildMap {
            for (row in networks) {
                if (row.role == NetworkRole.DIRECT && row.wsUrl == null && row.tls && isLiberaTlsEndpoint(row.host, row.port)) {
                    put(row.id, networkFingerprint(row))
                }
            }
        }

    private val childrenByRoot =
        buildMap<Long, RootChildren> {
            val roots =
                buildMap {
                    for (row in networks) if (row.role == NetworkRole.BOUNCER_ROOT && row.id > 0) put(row.id, row)
                }
            for (row in networks) {
                if (row.role != NetworkRole.BOUNCER_CHILD) continue
                val rootId = row.parentId ?: continue
                val root = roots[rootId] ?: continue
                val netId = row.bouncerNetId ?: continue
                if (netId.isNotBlank() && netId != "*") {
                    getOrPut(rootId) { RootChildren(networkFingerprint(root)) }.routes[row.id] =
                        ChildRoute(netId, networkFingerprint(row, root))
                }
            }
        }

    fun bind(owners: Map<Long, ConnectionRouteOwner>): LogoEvidence {
        val directIds =
            buildSet {
                for ((id, fingerprint) in directRoutes) {
                    if (owners[id]?.matches(fingerprint) != false) add(id)
                }
            }
        val children =
            buildMap {
                for ((rootId, group) in childrenByRoot) {
                    val rootOwner = owners[rootId] ?: continue
                    if (!rootOwner.matches(group.fingerprint)) continue
                    val cache = rootOwner.bouncerNetworks ?: continue
                    val netIds =
                        buildMap {
                            for ((id, route) in group.routes) {
                                if (owners[id]?.matches(route.fingerprint) != false) put(id, route.netId)
                            }
                        }
                    if (netIds.isNotEmpty()) put(rootId, ChildEvidence(cache, netIds))
                }
            }
        return LogoEvidence(directIds, children)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeLiberaLogoNetworks(
    networks: Flow<List<NetworkEntity>>,
    activity: Flow<ConnectionActivitySnapshot>,
    owners: Flow<Map<Long, ConnectionRouteOwner>>,
): Flow<Set<Long>> =
    networks
        .map(::LogoCandidates)
        .combine(owners) { candidates, active -> candidates.bind(active) }
        .distinctUntilChanged()
        .flatMapLatest { evidence ->
            val childNetIds = buildMap { evidence.children.values.forEach { putAll(it.netIds) } }
            val upstream: List<Flow<Set<Long>>> =
                evidence.children.values.map { group ->
                    group.cache
                        .map { byNetId ->
                            buildSet {
                                for ((id, netId) in group.netIds) {
                                    if (byNetId[netId]?.isLiberaUpstream() == true) add(id)
                                }
                            }
                        }.distinctUntilChanged()
                }
            val eligibleIds =
                if (upstream.isEmpty()) {
                    flowOf(evidence.directIds)
                } else {
                    combine(upstream) { groups ->
                        buildSet {
                            addAll(evidence.directIds)
                            groups.forEach { addAll(it) }
                        }
                    }
                }
            eligibleIds.combine(activity) { eligible, snapshot ->
                var remaining: MutableSet<Long>? = null
                for (id in eligible) {
                    val support = (snapshot.states[id] as? IrcClientState.Ready)?.isupport ?: continue
                    val claimedNetwork = support["NETWORK"]
                    val expectedNetId = childNetIds[id]
                    val claimedNetId = if (expectedNetId != null) support["BOUNCER_NETID"] else null
                    if ((claimedNetwork != null && !claimedNetwork.equals("Libera.Chat", ignoreCase = true)) ||
                        (claimedNetId != null && claimedNetId != expectedNetId)
                    ) {
                        val filtered = remaining ?: eligible.toMutableSet().also { remaining = it }
                        filtered.remove(id)
                    }
                }
                remaining ?: eligible
            }
        }.distinctUntilChanged()

private fun Map<String, String>.isLiberaUpstream(): Boolean {
    val host = this["host"] ?: return false
    if (this["tls"] != "1") return false
    // Soju reports TLS explicitly but omits the port when the endpoint uses the protocol default.
    val port = this["port"]?.let { it.toIntOrNull() ?: return false } ?: 6697
    return isLiberaTlsEndpoint(host, port)
}
