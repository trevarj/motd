package io.github.trevarj.motd.service

import io.github.trevarj.motd.bouncer.BouncerServClientImpl
import io.github.trevarj.motd.bouncer.ConnectionBouncerServSessionProvider
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ObfsMode
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.client.NickServIdentifySyntax
import io.github.trevarj.motd.irc.client.SaslMechanism
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [buildChildConfig] (#40). A soju BOUNCER_CHILD is a *bound connection to the
 * bouncer*, not a direct socket to the upstream network: it must connect on the bouncer's
 * host/port/tls and authenticate with the root account's SASL credentials.
 */
class BuildChildConfigTest {
    private fun root() =
        NetworkEntity(
            id = 1,
            name = "soju",
            role = NetworkRole.BOUNCER_ROOT,
            host = "bouncer.example.org",
            port = 6697,
            tls = true,
            nick = "motd",
            username = "motd",
            realname = "motd",
            saslMechanism = SaslMechanism.PLAIN.name,
            saslUser = "motd",
            saslPassword = "s3cret",
        )

    /** Child materialized from a soju BOUNCER NETWORK notify: carries the UPSTREAM host/port. */
    private fun child() =
        NetworkEntity(
            id = 2,
            name = "libera",
            role = NetworkRole.BOUNCER_CHILD,
            parentId = 1,
            bouncerNetId = "7",
            bouncerNetworkName = "libera",
            // soju's BOUNCER NETWORK attrs report the upstream server here — the bug source.
            host = "irc.libera.chat",
            port = 6697,
            tls = true,
            nick = "motd",
            username = "motd",
            realname = "motd",
            // A wrongly-mirrored child could even carry NO SASL; the fix pulls creds from the root.
            saslMechanism = SaslMechanism.NONE.name,
            saslUser = null,
            saslPassword = null,
        )

    @Test
    fun `child connects to the bouncer endpoint, not the upstream host`() {
        val cfg = buildChildConfig(child(), root())
        assertEquals("bouncer.example.org", cfg.host)
        assertEquals(6697, cfg.port)
        assertEquals(true, cfg.tls)
    }

    @Test
    fun `child authenticates with the root account SASL creds`() {
        val cfg = buildChildConfig(child(), root())
        assertEquals(SaslMechanism.PLAIN, cfg.sasl)
        assertEquals("motd/libera", cfg.saslUser)
        assertEquals("s3cret", cfg.saslPassword)
    }

    @Test
    fun `child selects upstream network via SASL authcid not BOUNCER BIND`() {
        val cfg = buildChildConfig(child(), root())
        assertNull(cfg.bouncerNetId)
    }

    @Test
    fun `child ignores the local alias and reconnects when Soju renames the network`() {
        val root = root()
        val original = child()
        val aliased = original.copy(name = "Work IRC")
        val renamed = aliased.copy(bouncerNetworkName = "libera-new")

        assertEquals("motd/libera", buildChildConfig(aliased, root).saslUser)
        assertEquals(networkFingerprint(original, root), networkFingerprint(aliased, root))
        assertEquals("motd/libera-new", buildChildConfig(renamed, root).saslUser)
        assertNotEquals(networkFingerprint(aliased, root), networkFingerprint(renamed, root))
    }

    @Test
    fun `Soju names containing selector separators bind by ID instead`() {
        for (name in listOf("team@work", "team/work", "team\u0000work")) {
            val cfg = buildChildConfig(child().copy(bouncerNetworkName = name), root())
            assertEquals("motd", cfg.saslUser)
            assertEquals("7", cfg.bouncerNetId)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `EXTERNAL children bind their own stable ID on initial connect and reconnect`() =
        runTest {
            val root = root().copy(saslMechanism = SaslMechanism.EXTERNAL.name, clientCertAlias = "soju-device")
            assertNull(buildChildConfig(root, root = null).bouncerNetId)
            for ((name, id) in listOf("libera" to "1", "oftc" to "2")) {
                val child =
                    child().copy(
                        id = id.toLong() + 1,
                        name = "Local $name",
                        bouncerNetworkName = name,
                        bouncerNetId = id,
                        clientCertAlias = "not-the-root-cert",
                    )
                assertEquals("soju-device", child.connectionEndpoint(root)?.clientCertAlias)
                assertEquals("motd", buildChildConfig(child, root).saslUser)
                val sockets = ArrayDeque<RegistrationWire>()
                val factory =
                    TransportFactory { host, port, tls, _, _ ->
                        assertEquals(root.host, host)
                        assertEquals(root.port, port)
                        assertTrue(tls)
                        RegistrationWire().also(sockets::addLast)
                    }
                val actor =
                    ConnectionActor(
                        networkId = child.id,
                        scope = backgroundScope,
                        connectionFactory = { IrcClientConnection(IrcClient(buildChildConfig(child, root), factory, backgroundScope)) },
                        onState = { _, _ -> },
                        onEvents = { _, _, _ -> },
                        onReady = {},
                        random = { 0.0 },
                    )
                actor.start()
                repeat(2) { attempt ->
                    if (attempt > 0) actor.onNetworkAvailable(WakeCause.Foreground)
                    runCurrent()
                    val client = (actor.connection as IrcClientConnection).client
                    val wire = sockets.removeFirst()
                    wire.receive(":soju CAP * LS :sasl=PLAIN,EXTERNAL soju.im/bouncer-networks")
                    runCurrent()
                    assertTrue("CAP REQ :sasl soju.im/bouncer-networks" in wire.sent)
                    wire.receive(":soju CAP motd ACK :sasl soju.im/bouncer-networks")
                    wire.receive("AUTHENTICATE +")
                    runCurrent()
                    assertEquals(listOf("AUTHENTICATE EXTERNAL", "AUTHENTICATE +"), wire.registrationCommands())

                    wire.receive(":soju 903 motd :SASL successful")
                    runCurrent()
                    assertEquals(
                        listOf("AUTHENTICATE EXTERNAL", "AUTHENTICATE +", "BOUNCER BIND $id", "CAP END"),
                        wire.registrationCommands(),
                    )
                    wire.receive(":soju CAP motd NEW :sasl=PLAIN")
                    wire.receive(":soju 001 $name :Welcome")
                    runCurrent()
                    assertEquals(IrcClientState.Registering, client.state.value)
                    wire.receive(":soju 005 $name BOUNCER_NETID=$id CHANTYPES=# :are supported")
                    runCurrent()
                    val ready = client.state.value as IrcClientState.Ready
                    assertEquals(name, ready.nick)
                    assertEquals(id, ready.isupport["BOUNCER_NETID"])
                    assertEquals(listOf("AUTHENTICATE EXTERNAL", "AUTHENTICATE +"), wire.sent.filter { it.startsWith("AUTHENTICATE ") })

                    wire.close() // EOF; the actor must bind again when it redials.
                    runCurrent()
                    assertEquals(IrcClientState.Disconnected, client.state.value)
                }
                actor.stopAndJoin()
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `EXTERNAL child with missing or malformed ID fails before IRC registration`() =
        runTest {
            val root = root().copy(saslMechanism = SaslMechanism.EXTERNAL.name)
            for (id in listOf(null, "", "0", "bad ID")) {
                val wire = RegistrationWire()
                val config = buildChildConfig(child().copy(bouncerNetId = id), root)
                val client = IrcClient(config, TransportFactory { _, _, _, _, _ -> wire }, backgroundScope)
                client.start()
                runCurrent()
                val failed = client.state.value as IrcClientState.Failed
                assertTrue(failed.fatal)
                assertEquals("invalid bouncer network ID", failed.reason)
                assertTrue(wire.sent.isEmpty())
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun sojuChannelControlsRequireCurrentBindingAndUseOnlyTheRootConsole() =
        runTest {
            val root = root()
            val child = child().copy(name = "Local alias")
            val rootWire = RegistrationWire()
            val childWire = RegistrationWire()

            suspend fun connect(wire: RegistrationWire): IrcClient {
                val client =
                    IrcClient(
                        IrcClientConfig(root.host, root.port, true, "motd", "motd", "motd"),
                        TransportFactory { _, _, _, _, _ -> wire },
                        backgroundScope,
                    )
                client.start()
                runCurrent()
                wire.receive(":soju CAP * LS :")
                runCurrent()
                wire.receive(":soju 001 motd :Welcome")
                wire.receive(":soju 004 motd soju soju aiwroO OovaimnqpsrtklbeI")
                val binding = if (wire === childWire) " BOUNCER_NETID=7" else ""
                wire.receive(":soju 005 motd CHANTYPES=#$binding :supported")
                runCurrent()
                return client
            }

            val rootClient = connect(rootWire)
            val childClient = connect(childWire)
            rootWire.receive(":soju BOUNCER NETWORK 7 name=Remote\\sName;state=connected")
            childWire.receive(":motd!m@example JOIN #room")
            runCurrent()
            val connections =
                object : NoopConnectionManager() {
                    override fun clientFor(networkId: Long) =
                        when (networkId) {
                            root.id -> rootClient
                            child.id -> childClient
                            else -> null
                        }

                    override fun readyClientForRoute(
                        networkId: Long,
                        expectedFingerprint: String,
                    ) = clientFor(networkId)
                }
            val service = BouncerServClientImpl(ConnectionBouncerServSessionProvider(connections))
            val help = "PRIVMSG BouncerServ :help channel"
            val supported = ":BouncerServ!service@soju PRIVMSG motd :available commands: channel status, channel update"
            rootWire.sent.clear()
            childWire.sent.clear()
            assertNull(connections.sojuChannelClient(child.copy(role = NetworkRole.DIRECT)))
            assertNull(connections.sojuChannelClient(child.copy(bouncerNetId = "8")))
            for (invalid in listOf("#room/Other", "#room,#other", "#room -relay-detached message", "nick")) {
                assertEquals(false, connections.updateSojuChannel(service, child, root, invalid, true))
            }
            assertTrue(rootWire.sent.isEmpty())

            for (detach in listOf(true, false)) {
                val update = async { connections.updateSojuChannel(service, child, root, "#room", detach) }
                runCurrent()
                assertEquals(listOf(help), rootWire.sent)
                rootWire.receive(supported)
                advanceTimeBy(401)
                runCurrent()
                assertEquals(listOf(help, "PRIVMSG BouncerServ :channel update '#room/Remote Name' -detached $detach"), rootWire.sent)
                rootWire.receive(":BouncerServ!service@soju PRIVMSG motd :updated channel \"#room\"")
                assertTrue(update.await())
                assertEquals(detach, "#room" in childClient.joinedChannels.value)
                childWire.receive(if (detach) ":motd!m@example PART #room :Detach" else ":motd!m@example JOIN #room")
                runCurrent()
                assertEquals(!detach, "#room" in childClient.joinedChannels.value)
                rootWire.sent.clear()
            }

            val unsupported = async { connections.updateSojuChannel(service, child, root, "#room", true) }
            runCurrent()
            rootWire.receive(":BouncerServ!service@soju PRIVMSG motd :available commands: channel status")
            assertEquals(false, unsupported.await())
            val renamed = async { connections.updateSojuChannel(service, child, root, "#room", true) }
            runCurrent()
            rootWire.receive(supported)
            rootWire.receive(":soju BOUNCER NETWORK 7 name=Renamed")
            assertEquals(false, renamed.await())
            assertEquals(listOf(help, help), rootWire.sent)
            assertTrue(childWire.sent.isEmpty())
            childClient.stop()
            rootClient.stop()
        }

    @Test
    fun `child keeps its own nick and username identity`() {
        val cfg = buildChildConfig(child().copy(nick = "trev", username = "trev"), root())
        assertEquals("trev", cfg.nick)
        assertEquals("trev", cfg.username)
    }

    @Test
    fun `direct network uses its own fields and no bind`() {
        val direct =
            child().copy(
                role = NetworkRole.DIRECT,
                parentId = null,
                bouncerNetId = null,
                serverPassword = "motd/libera:secret",
            )
        val cfg = buildChildConfig(direct, root = null)
        assertEquals("irc.libera.chat", cfg.host)
        assertNull(cfg.bouncerNetId)
        assertEquals("motd/libera:secret", cfg.serverPassword)
    }

    @Test
    fun `direct non-SASL network threads NickServ fallback into client config`() {
        val direct =
            child().copy(
                role = NetworkRole.DIRECT,
                parentId = null,
                bouncerNetId = null,
                nickServPassword = "nick-secret",
                nickServIdentifySyntax = NickServIdentifySyntax.PASSWORD_NICK.name,
                nickServRecoveryEnabled = true,
                nickServRecoverySequence = "GHOST, REGAIN",
            )

        val cfg = buildChildConfig(direct, root = null)

        assertEquals("nick-secret", cfg.nickServPassword)
        assertEquals(NickServIdentifySyntax.PASSWORD_NICK, cfg.nickServIdentifySyntax)
        assertEquals(listOf("GHOST", "REGAIN"), cfg.nickServRecoveryCommands)
    }

    @Test
    fun `bouncer child never inherits NickServ fallback`() {
        val cfg =
            buildChildConfig(
                child().copy(
                    nickServPassword = "upstream-secret",
                    nickServRecoveryEnabled = true,
                    nickServRecoverySequence = "REGAIN",
                ),
                root().copy(nickServPassword = "root-secret", nickServRecoveryEnabled = true),
            )

        assertNull(cfg.nickServPassword)
        assertEquals(emptyList<String>(), cfg.nickServRecoveryCommands)
    }

    @Test
    fun `orphan child cannot create an upstream config`() {
        assertThrows(IllegalArgumentException::class.java) { buildChildConfig(child(), root = null) }
    }

    // -- WSS transport threading ------------------------------

    @Test
    fun `direct network threads its own wsUrl into the config`() {
        val direct =
            child().copy(
                role = NetworkRole.DIRECT,
                parentId = null,
                bouncerNetId = null,
                wsUrl = "wss://irc.example.org:443/",
            )
        val cfg = buildChildConfig(direct, root = null)
        assertEquals("wss://irc.example.org:443/", cfg.wsUrl)
    }

    @Test
    fun `child inherits the bouncer root's wsUrl, not its own`() {
        // The physical socket is the bouncer's, so the WSS URL follows the root endpoint.
        val cfg =
            buildChildConfig(
                child().copy(wsUrl = "wss://upstream.example:443/"),
                root().copy(wsUrl = "wss://bnc.example.org:443/"),
            )
        assertEquals("wss://bnc.example.org:443/", cfg.wsUrl)
    }

    @Test
    fun `null wsUrl leaves the config on the default TCP transport`() {
        val cfg = buildChildConfig(child(), root())
        assertNull(cfg.wsUrl)
    }

    @Test
    fun `initial away is taken from the edited network row`() {
        val cfg = buildChildConfig(child().copy(initialAwayMessage = "gone"), root())
        assertEquals("gone", cfg.initialAwayMessage)
    }

    @Test
    fun `fingerprint changes when wsUrl changes so the actor restarts`() {
        val base = root()
        val fp1 = networkFingerprint(base)
        val fp2 = networkFingerprint(base.copy(wsUrl = "wss://bnc.example.org:443/"))
        assertNotEquals(fp1, fp2)
        // Same wsUrl -> stable fingerprint (no spurious restart).
        assertEquals(fp2, networkFingerprint(base.copy(wsUrl = "wss://bnc.example.org:443/")))
    }

    @Test
    fun `child fingerprint follows every inherited root transport field`() {
        val child = child()
        val root = root()
        val baseline = networkFingerprint(child, root)

        val rootTransportChanges =
            listOf(
                root.copy(host = "new-bouncer.example.org"),
                root.copy(port = 443),
                root.copy(tls = false),
                root.copy(saslMechanism = SaslMechanism.EXTERNAL.name),
                root.copy(saslUser = "other-account"),
                root.copy(saslPassword = "changed-secret"),
                root.copy(serverPassword = "changed-server-secret"),
                root.copy(clientCertAlias = "client-cert"),
                root.copy(wsUrl = "wss://bnc.example.org:443/"),
                root.copy(obfsMode = ObfsMode.SOCKS5, proxyHost = "127.0.0.1", proxyPort = 1080),
                root.copy(obfsMode = ObfsMode.TOR),
            )

        rootTransportChanges.forEach { changedRoot ->
            assertNotEquals(baseline, networkFingerprint(child, changedRoot))
        }
        assertEquals(baseline, networkFingerprint(child, root))
    }

    @Test
    fun `fingerprint changes with NickServ fallback settings`() {
        val base = child().copy(role = NetworkRole.DIRECT, parentId = null)
        val baseline = networkFingerprint(base)
        listOf(
            base.copy(nickServPassword = "secret"),
            base.copy(nickServIdentifySyntax = NickServIdentifySyntax.PASSWORD_NICK.name),
            base.copy(nickServRecoveryEnabled = true),
            base.copy(nickServRecoverySequence = "GHOST,REGAIN"),
        ).forEach { changed -> assertNotEquals(baseline, networkFingerprint(changed)) }
    }

    @Test
    fun `fingerprint changes when initial away changes`() {
        val base = child()
        assertNotEquals(
            networkFingerprint(base, root()),
            networkFingerprint(base.copy(initialAwayMessage = "gone"), root()),
        )
    }

    private class RegistrationWire : IrcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED)
        override val incoming = inbound.consumeAsFlow()
        override val isSecure = true
        val sent = mutableListOf<String>()

        fun receive(line: String) {
            inbound.trySend(line).getOrThrow()
        }

        fun registrationCommands(): List<String> = sent.filter { it.startsWith("AUTHENTICATE ") || it.startsWith("BOUNCER ") || it == "CAP END" }

        override suspend fun connect() = Unit

        override suspend fun send(line: String) {
            sent.add(line)
        }

        override suspend fun close() {
            inbound.close()
        }
    }
}
