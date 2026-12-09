package io.github.trevarj.motd.ui.components

import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.ConnectionActivitySnapshot
import io.github.trevarj.motd.service.ConnectionRouteOwner
import io.github.trevarj.motd.service.networkFingerprint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelLogoNetworksTest {
    private val direct =
        NetworkEntity(
            id = 1,
            name = "Libera.Chat",
            role = NetworkRole.DIRECT,
            host = "irc.libera.chat",
            port = 6697,
            nick = "nick",
            username = "nick",
            realname = "Nick",
        )
    private val root = direct.copy(id = 100, role = NetworkRole.BOUNCER_ROOT, host = "bouncer.example")
    private val child = direct.copy(id = 200, role = NetworkRole.BOUNCER_CHILD, parentId = root.id, bouncerNetId = "7")
    private val liberaUpstream = mapOf("host" to "irc.us.libera.chat", "tls" to "1")

    @Test
    fun directNetworksRequireAnExactOfficialTlsEndpointWithoutWebSocket() =
        runTest {
            val official =
                listOf(
                    direct,
                    direct.copy(id = 2, host = " IRC.EU.LIBERA.CHAT. ", port = 7000),
                    direct.copy(id = 3, host = "irc.us.libera.chat", port = 7070),
                    direct.copy(id = 4, host = "irc.au.libera.chat"),
                    direct.copy(id = 5, host = "irc.ea.libera.chat"),
                    direct.copy(id = 6, host = "irc.ipv4.libera.chat"),
                    direct.copy(id = 7, host = "irc.ipv6.libera.chat"),
                    direct.copy(id = 8, host = "palladium.libera.chat"),
                )
            val lookalikes =
                listOf(
                    direct.copy(id = 11, host = "irc.libera.chat.example.org"),
                    direct.copy(id = 12, host = "custom.libera.chat"),
                    direct.copy(id = 13, host = "irc.example.org"),
                    direct.copy(id = 14, port = 6667),
                    direct.copy(id = 15, tls = false),
                    direct.copy(id = 16, wsUrl = "wss://irc.libera.chat/"),
                    direct.copy(id = 17, role = NetworkRole.BOUNCER_ROOT),
                    direct.copy(id = 18, host = "irc.libera.chat.."),
                )
            val claims = lookalikes.associate { it.id to ready("Libera.Chat") }
            val ids =
                observeLiberaLogoNetworks(
                    flowOf(official + lookalikes),
                    flowOf(ConnectionActivitySnapshot(states = claims)),
                    flowOf(emptyMap()),
                )
            assertEquals(official.map { it.id }.toSet(), ids.first())
        }

    @Test
    fun conflictingLiveNetworkVetoesEvenAConfiguredLiberaEndpointOrUpstream() =
        runTest {
            val activity = MutableStateFlow(ConnectionActivitySnapshot())
            val upstream = MutableStateFlow(mapOf("7" to liberaUpstream))
            val emissions = mutableListOf<Set<Long>>()
            backgroundScope.launch {
                observeLiberaLogoNetworks(flowOf(listOf(direct, root, child)), activity, flowOf(mapOf(root.id to owner(upstream))))
                    .collect { emissions += it }
            }
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(direct.id to ready("OtherNet"), child.id to ready("OtherNet")))
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(direct.id to ready()))
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(direct.id to ready("LIBERA.CHAT"), child.id to ready("Libera.Chat")))
            runCurrent()
            assertEquals(listOf(setOf(direct.id, child.id), emptySet(), setOf(direct.id, child.id)), emissions)
        }

    @Test
    fun liveBouncerNetIdVetoesOnlyTheBoundChildAndRequiresAnExactMatch() =
        runTest {
            val activity = MutableStateFlow(ConnectionActivitySnapshot())
            val upstream = MutableStateFlow(mapOf("7" to liberaUpstream))
            val emissions = mutableListOf<Set<Long>>()
            backgroundScope.launch {
                observeLiberaLogoNetworks(flowOf(listOf(direct, root, child)), activity, flowOf(mapOf(root.id to owner(upstream))))
                    .collect { emissions += it }
            }
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(direct.id to ready(netId = "07"), child.id to ready(netId = "07")))
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(child.id to ready(netId = "7")))
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(child.id to ready("Libera.Chat", netId = "8")))
            runCurrent()
            assertEquals(
                listOf(setOf(direct.id, child.id), setOf(direct.id), setOf(direct.id, child.id), setOf(direct.id)),
                emissions,
            )
        }

    @Test
    fun sojuRequiresUpstreamEvidenceFromTheExactParentAndBoundNetwork() =
        runTest {
            val wrongParent = direct.copy(id = 101, host = "bouncer.example")
            val otherRoot = root.copy(id = 102)
            val matchingRoot = root.copy(host = direct.host)
            val children =
                listOf(
                    child,
                    child.copy(id = 201, parentId = wrongParent.id),
                    child.copy(id = 202, parentId = otherRoot.id),
                    child.copy(id = 203, bouncerNetId = "07"),
                    child.copy(id = 204, bouncerNetId = null),
                    child.copy(id = 205, bouncerNetId = "alias", bouncerNetworkName = "Libera.Chat"),
                    child.copy(id = 206, bouncerNetId = "cleartext"),
                    child.copy(id = 207, bouncerNetId = "bad-port"),
                    child.copy(id = 208, bouncerNetId = "unknown-tls"),
                    child.copy(id = 209, bouncerNetId = "missing-host"),
                    child.copy(id = 210, bouncerNetId = "lookalike"),
                    child.copy(id = 211, bouncerNetId = "wrong-port"),
                    child.copy(id = 212, bouncerNetId = "missing-tls"),
                )
            val cache =
                MutableStateFlow(
                    mapOf(
                        "7" to liberaUpstream,
                        "alias" to mapOf("name" to "Libera.Chat", "host" to "other.example", "tls" to "1"),
                        "cleartext" to (liberaUpstream + ("tls" to "0")),
                        "bad-port" to (liberaUpstream + ("port" to "invalid")),
                        "unknown-tls" to (liberaUpstream + ("tls" to "yes")),
                        "missing-host" to (liberaUpstream - "host"),
                        "lookalike" to (liberaUpstream + ("host" to "irc.us.libera.chat.example.org")),
                        "wrong-port" to (liberaUpstream + ("port" to "6667")),
                        "missing-tls" to (liberaUpstream - "tls"),
                    ),
                )
            val claims = children.associate { it.id to ready("Libera.Chat") }
            val ids =
                observeLiberaLogoNetworks(
                    flowOf(listOf(matchingRoot, wrongParent, otherRoot) + children),
                    flowOf(ConnectionActivitySnapshot(states = claims)),
                    flowOf(mapOf(matchingRoot.id to owner(cache, matchingRoot))),
                )
            assertEquals(setOf(child.id), ids.first())
        }

    @Test
    fun cacheDiscoveryAndOwnerReplacementUpdateEligibilityWithoutActivityChanges() =
        runTest {
            val networks = MutableStateFlow(listOf(root, child))
            val activity = MutableStateFlow(ConnectionActivitySnapshot())
            val originalCache = MutableStateFlow(emptyMap<String, Map<String, String>>())
            val newCache = MutableStateFlow(mapOf("8" to (liberaUpstream + ("port" to "7070"))))
            val owners = MutableStateFlow(mapOf(root.id to owner(originalCache)))
            val emissions = mutableListOf<Set<Long>>()
            val subscriptions = mutableListOf<Int>()
            backgroundScope.launch { originalCache.subscriptionCount.collect { subscriptions += it } }
            backgroundScope.launch { observeLiberaLogoNetworks(networks, activity, owners).collect { emissions += it } }
            runCurrent()
            originalCache.value = mapOf("7" to liberaUpstream)
            runCurrent()
            activity.value = ConnectionActivitySnapshot(states = mapOf(999L to ready("OtherNet")))
            networks.value = listOf(child.copy(name = "new alias", host = "somewhere.example"), root)
            originalCache.value += "9" to liberaUpstream
            runCurrent()
            assertEquals(listOf(0, 1), subscriptions)
            assertEquals(listOf(emptySet(), setOf(child.id)), emissions)

            owners.value = mapOf(root.id to owner(newCache))
            runCurrent()
            originalCache.value = emptyMap()
            newCache.value += "7" to liberaUpstream
            runCurrent()
            newCache.value += "7" to (liberaUpstream + ("host" to "new-upstream.example"))
            runCurrent()
            networks.value = listOf(root, child.copy(bouncerNetId = "8"))
            runCurrent()
            assertEquals(listOf(emptySet(), setOf(child.id), emptySet(), setOf(child.id), emptySet(), setOf(child.id)), emissions)
            assertEquals(listOf(0, 1, 0), subscriptions)
        }

    @Test
    fun persistedRootHostOrAccountRepointVetoesTheStillOwnedOldCache() =
        runTest {
            val networks = MutableStateFlow(listOf(root, child))
            val upstream = MutableStateFlow(mapOf("7" to liberaUpstream))
            val owners = MutableStateFlow(mapOf(root.id to owner(upstream)))
            val emissions = mutableListOf<Set<Long>>()
            backgroundScope.launch {
                observeLiberaLogoNetworks(networks, flowOf(ConnectionActivitySnapshot()), owners).collect { emissions += it }
            }
            runCurrent()
            assertEquals(setOf(child.id), emissions.last())
            for (repointed in listOf(root.copy(host = "other-bouncer.example"), root.copy(saslUser = "other-account"))) {
                networks.value = listOf(repointed, child)
                runCurrent()
                assertEquals(emptySet<Long>(), emissions.last())
                // A new owner of the persisted route may report the same exact upstream.
                owners.value = mapOf(root.id to owner(MutableStateFlow(upstream.value), repointed))
                runCurrent()
                assertEquals(setOf(child.id), emissions.last())
                networks.value = listOf(root, child)
                owners.value = mapOf(root.id to owner(upstream))
                runCurrent()
            }
        }

    @Test
    fun reparentedChildWithTheSameNetIdWaitsForTheOldRouteOwnerToLeave() =
        runTest {
            val otherRoot = root.copy(id = 101, host = "other-bouncer.example")
            val movedChild = child.copy(parentId = otherRoot.id)
            val networks = MutableStateFlow(listOf(root, otherRoot, child))
            val activity = flowOf(ConnectionActivitySnapshot(states = mapOf(child.id to ready(netId = "7"))))
            val owners =
                MutableStateFlow(
                    mapOf(
                        root.id to owner(MutableStateFlow(mapOf("7" to (liberaUpstream + ("host" to "other.example"))))),
                        otherRoot.id to owner(MutableStateFlow(mapOf("7" to liberaUpstream)), otherRoot),
                        child.id to owner(row = child, parent = root),
                    ),
                )
            val emissions = mutableListOf<Set<Long>>()
            backgroundScope.launch { observeLiberaLogoNetworks(networks, activity, owners).collect { emissions += it } }
            runCurrent()
            networks.value = listOf(root, otherRoot, movedChild)
            runCurrent()
            assertEquals(listOf(emptySet<Long>()), emissions)

            owners.value += child.id to owner(row = movedChild, parent = otherRoot)
            runCurrent()
            owners.value -= child.id
            runCurrent()
            assertEquals(listOf(emptySet(), setOf(child.id)), emissions)
        }

    @Test
    fun repointedDirectNetworkWaitsForTheOldRouteOwnerToLeave() =
        runTest {
            val oldRoute = direct.copy(host = "other.example")
            val networks = MutableStateFlow(listOf(oldRoute))
            val activity = flowOf(ConnectionActivitySnapshot(states = mapOf(direct.id to ready())))
            val owners = MutableStateFlow(mapOf(direct.id to owner(row = oldRoute)))
            val emissions = mutableListOf<Set<Long>>()
            backgroundScope.launch { observeLiberaLogoNetworks(networks, activity, owners).collect { emissions += it } }
            runCurrent()
            networks.value = listOf(direct)
            runCurrent()
            assertEquals(listOf(emptySet<Long>()), emissions)

            owners.value = emptyMap()
            runCurrent()
            assertEquals(listOf(emptySet(), setOf(direct.id)), emissions)
        }

    private fun owner(
        cache: StateFlow<Map<String, Map<String, String>>>? = null,
        row: NetworkEntity = root,
        parent: NetworkEntity? = null,
    ) = ConnectionRouteOwner(networkFingerprint(row, parent), cache)

    private fun ready(
        network: String? = null,
        netId: String? = null,
    ) = IrcClientState.Ready(
        "nick",
        emptySet(),
        buildMap {
            if (network != null) put("NETWORK", network)
            if (netId != null) put("BOUNCER_NETID", netId)
        },
    )
}
