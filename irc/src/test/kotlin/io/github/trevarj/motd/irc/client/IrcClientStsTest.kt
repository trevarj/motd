package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class IrcClientStsTest {
    private val config =
        IrcClientConfig(
            host = "IRC.example.org.",
            port = 6667,
            tls = false,
            nick = "motd",
            username = "motd",
            realname = "MOTD User",
            serverPassword = "server-secret",
            extraCaps = setOf("sts"),
        )

    @Test
    fun `only complete addressed LS opens registration and STS upgrades the same WebSocket route`() =
        runTest {
            val plaintext = FakeTransport(secure = false)
            val secure = FakeTransport()
            val session = RecordingPolicy()
            val route =
                config.copy(
                    tls = true,
                    wsUrl = "ws://Web.example.org:8080/a%2Fb?next=%2Firc%3Fx%3D0",
                    sasl = SaslMechanism.PLAIN,
                    saslUser = "alice",
                    saslPassword = "sasl-secret",
                )
            val dials = mutableListOf<Dial>()
            val factory =
                TransportFactory { host, port, tls, url, _ ->
                    dials += Dial(host, port, tls, url)
                    if (tls) secure else plaintext
                }
            val client = IrcClient(route, factory, backgroundScope, holdForAccountRegistration = true, stsPolicySession = session)
            client.start()
            runCurrent()
            plaintext.feed(":srv CAP other LS :sasl")
            plaintext.feed(":mallory!user@host CAP * LS :sasl")
            plaintext.feed("@batch=history :srv CAP * LS :sasl")
            plaintext.feed(":srv CAP * LS * :sts=port=7443,duration=31")
            plaintext.feed(":srv 421 * CAP :Unknown command")
            plaintext.feed(":srv CAP * LS *")
            plaintext.feed(":srv 001 motd :premature welcome")
            plaintext.feed(":srv 433 motd motd :nickname unavailable")
            plaintext.feed("AUTHENTICATE +")
            plaintext.feed("PING :probe")
            runCurrent()
            assertFalse(client.sendIfConnected(IrcMessage(command = "PASS", params = listOf("raw-secret"))))
            assertEquals(listOf("CAP LS 302", "PONG probe"), plaintext.sent)
            assertEquals(listOf(Dial("Web.example.org", 8080, false, route.wsUrl)), dials)
            assertEquals(listOf("lookup:web.example.org"), session.calls)

            plaintext.feed(":srv CAP * LS :sasl=PLAIN draft/account-registration=before-connect")
            runCurrent()
            assertTrue(plaintext.closed)
            assertEquals(listOf("CAP LS 302", "PONG probe"), plaintext.sent)
            assertEquals(Dial("Web.example.org", 7443, true, "wss://Web.example.org:7443/a%2Fb?next=%2Firc%3Fx%3D0"), dials.last())
            assertEquals(listOf("PASS server-secret", "CAP LS 302", "NICK motd", "USER motd 0 * :MOTD User"), secure.sent)
            assertEquals(IrcClientState.Registering, client.state.value)
            assertTrue(client.criticalEvents.drain().isEmpty())

            secure.feed(":srv CAP * LS * :sasl=PLAIN sts=port=9999,duration=42")
            secure.feed(":srv CAP motd LS :")
            secure.feed(":srv CAP motd ACK :sts sasl")
            secure.feed("AUTHENTICATE +")
            secure.feed(":srv 903 motd :authenticated")
            secure.feed(":srv 001 motd :welcome")
            runCurrent()
            assertTrue("CAP REQ :sasl" in secure.sent)
            assertTrue("AUTHENTICATE PLAIN" in secure.sent)
            assertFalse(secure.sent.any { it.startsWith("CAP REQ") && "sts" in it })
            assertEquals(setOf("sasl=PLAIN"), (client.state.value as IrcClientState.Ready).caps)
            assertTrue(client.criticalEvents.drain().single() is IrcEvent.Registered)
            assertEquals(
                listOf("lookup:web.example.org", "upgrade:web.example.org:7443", "lookup:web.example.org", "secure:web.example.org", "save:web.example.org:7443:42"),
                session.calls,
            )
            secure.eof()
            client.awaitTermination()
            assertEquals("close", session.calls.last())
        }

    @Test
    fun `secure STS LS fragment persists even if the server disconnects before the final fragment`() =
        runTest {
            val transport = FakeTransport()
            val session = RecordingPolicy()
            val client = IrcClient(config.copy(tls = true, port = 6697), transport.factory(), backgroundScope, stsPolicySession = session)
            client.start()
            runCurrent()
            transport.feed(":srv CAP * LS * :sts=duration=86400")
            runCurrent()
            assertEquals("save:irc.example.org:6697:86400", session.calls.last())
            transport.eof()
            client.awaitTermination()
            assertEquals("close", session.calls.last())
            assertFalse(transport.sent.any { it.startsWith("CAP REQ") || it == "CAP END" })
        }

    @Test
    fun `cached policy overrides even an explicitly secure port and insecure transport cannot register`() =
        runTest {
            val session = RecordingPolicy(cachedPort = 7443)
            val wrongTransport = FakeTransport(secure = false)
            val dials = mutableListOf<Dial>()
            val factory =
                TransportFactory { host, port, tls, url, _ ->
                    assertEquals(listOf("lookup:irc.example.org"), session.calls)
                    dials += Dial(host, port, tls, url)
                    wrongTransport
                }
            val client = IrcClient(config.copy(tls = true, port = 6697), factory, backgroundScope, stsPolicySession = session)
            client.start()
            client.awaitTermination()
            assertEquals(listOf(Dial(config.host, 7443, true, null)), dials)
            assertTrue((client.state.value as IrcClientState.Failed).fatal)
            assertTrue(wrongTransport.closed)
            assertTrue(wrongTransport.sent.isEmpty())
            assertEquals(listOf("lookup:irc.example.org"), session.calls)
            assertTrue(client.criticalEvents.drain().single() is IrcEvent.Disconnected)
        }

    @Test
    fun `failed STS handshake cannot downgrade even on restart without persistence`() =
        runTest {
            val plaintext = FakeTransport(secure = false)
            val failedTls = FakeTransport()
            val dials = mutableListOf<Dial>()
            val factory =
                TransportFactory { host, port, tls, url, _ ->
                    dials += Dial(host, port, tls, url)
                    when {
                        !tls -> {
                            plaintext
                        }

                        dials.size == 2 -> {
                            object : IrcTransport by failedTls {
                                override suspend fun connect() = throw IOException("handshake failed")
                            }
                        }

                        else -> {
                            FakeTransport()
                        }
                    }
                }
            val client = IrcClient(config, factory, backgroundScope)
            client.start()
            runCurrent()
            plaintext.feed(":srv CAP * LS :sts=port=6697")
            client.awaitTermination()
            assertFalse((client.state.value as IrcClientState.Failed).fatal)
            assertTrue(plaintext.closed)
            assertEquals(listOf("CAP LS 302"), plaintext.sent)
            assertTrue(failedTls.closed)
            assertTrue(failedTls.sent.isEmpty())
            assertTrue(client.criticalEvents.drain().single() is IrcEvent.Disconnected)

            client.start()
            runCurrent()
            assertEquals(listOf(false, true, true), dials.map(Dial::tls))
            assertEquals(listOf(6667, 6697, 6697), dials.map(Dial::port))
            assertTrue(dials.all { it.host == config.host })
        }

    @Test
    fun `CAP NEW applies only to its live recipient and DEL cannot clear policy`() =
        runTest {
            val transport = FakeTransport()
            val session = RecordingPolicy()
            val client = IrcClient(config.copy(tls = true, port = 6697), transport.factory(), backgroundScope, stsPolicySession = session)
            client.start()
            runCurrent()
            transport.feed(":srv CAP * LS :")
            transport.feed(":srv 001 motd :welcome")
            transport.feed(":srv CAP other NEW :sts=duration=11")
            transport.feed(":srv CAP * NEW :sts=duration=12")
            transport.feed(":mallory!user@host CAP motd NEW :sts=duration=13")
            transport.feed("@batch=replay :srv CAP motd NEW :sts=duration=14")
            transport.feed(":srv CAP motd NEW :sts=duration=-1")
            transport.feed(":srv CAP motd ACK :sts=duration=15")
            transport.feed(":srv CAP MoTD NEW :sts=duration=16,port=9999")
            transport.feed(":srv CAP motd DEL :sts=duration=0")
            runCurrent()
            assertEquals(listOf("save:irc.example.org:6697:16"), session.calls.filter { it.startsWith("save:") })
            assertTrue(client.criticalEvents.drain().single() is IrcEvent.Registered)
            assertFalse(transport.sent.any { it.startsWith("CAP REQ") })
            assertTrue(client.caps.isEmpty())

            transport.feed(":srv CAP motd NEW :sts=duration=0")
            runCurrent()
            assertEquals("save:irc.example.org:6697:0", session.calls.last())
            client.stop()
            client.awaitTermination()
            assertEquals(1, session.calls.count { it == "close" })
        }

    @Test
    fun `plaintext runtime upgrade disconnects once and requires TLS on restart`() =
        runTest {
            val plaintext = FakeTransport(secure = false)
            val secure = FakeTransport()
            val session = RecordingPolicy()
            val dials = mutableListOf<Dial>()
            val factory =
                TransportFactory { host, port, tls, url, _ ->
                    dials += Dial(host, port, tls, url)
                    if (tls) secure else plaintext
                }
            val client = IrcClient(config, factory, backgroundScope, stsPolicySession = session)
            client.start()
            runCurrent()
            plaintext.feed(":srv CAP * LS :server-time sts=duration=99,port=65536")
            plaintext.feed(":srv CAP motd ACK :server-time")
            plaintext.feed(":srv 001 motd :welcome")
            plaintext.feed(":srv 005 motd CHANTYPES=#! :supported")
            plaintext.feed(":motd!user@host JOIN #old")
            runCurrent()
            assertEquals(setOf("#old"), client.joinedChannels.value)
            assertEquals(setOf("server-time"), client.caps)
            assertEquals("#!", client.isupport["CHANTYPES"])
            assertFalse(session.calls.any { it.startsWith("save:") })
            client.criticalEvents.drain()

            plaintext.feed(":srv CAP motd NEW :sts=port=6697")
            client.awaitTermination()
            assertTrue(plaintext.closed)
            assertTrue(client.joinedChannels.value.isEmpty())
            assertEquals(IrcClientState.Disconnected, client.state.value)
            assertEquals(listOf(IrcEvent.Disconnected(null)), client.criticalEvents.drain())
            assertTrue(client.criticalEvents.tryReceive().isClosed)
            assertEquals(listOf(Dial(config.host, 6667, false, null)), dials)
            assertEquals(listOf("lookup:irc.example.org", "upgrade:irc.example.org:6697"), session.calls)

            client.start()
            runCurrent()
            assertEquals(listOf(Dial(config.host, 6667, false, null), Dial(config.host, 6697, true, null)), dials)
            assertTrue(client.caps.isEmpty())
            assertEquals(null, client.isupport["CHANTYPES"])
            assertEquals(IrcClientState.Registering, client.state.value)
            assertEquals("PASS server-secret", secure.sent.first())
            secure.feed(":srv CAP * LS :sts=duration=60")
            secure.feed(":srv 001 motd :welcome")
            runCurrent()
            assertTrue(client.criticalEvents.drain().single() is IrcEvent.Registered)
            assertEquals("save:irc.example.org:6697:60", session.calls.last())
        }

    @Test
    fun `legacy 421 CAP fallback opens plaintext only on an explicit server rejection`() =
        runTest {
            val transport = FakeTransport(secure = false)
            val client = IrcClient(config, transport.factory(), backgroundScope)
            client.start()
            runCurrent()
            transport.feed(":srv 421 * OTHER :Unknown command")
            transport.feed(":srv 421 other CAP :Unknown command")
            transport.feed(":mallory!user@host 421 * CAP :Unknown command")
            runCurrent()
            assertEquals(listOf("CAP LS 302"), transport.sent)

            transport.feed(":srv 421 * CAP :Unknown command")
            transport.feed(":srv 001 motd :welcome")
            runCurrent()
            assertEquals(listOf("CAP LS 302", "PASS server-secret", "NICK motd", "USER motd 0 * :MOTD User"), transport.sent)
            assertTrue(client.state.value is IrcClientState.Ready)
        }

    @Test
    fun `stop cancels suspended transport creation without publishing a disconnect from that attempt`() =
        runTest {
            var cancelled = false
            val factory =
                TransportFactory { _, _, _, _, _ ->
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled = true
                    }
                }
            val client = IrcClient(config, factory, backgroundScope)
            client.start()
            runCurrent()
            assertEquals(IrcClientState.Connecting, client.state.value)
            client.stop()
            client.awaitTermination()
            assertTrue(cancelled)
            assertEquals(IrcClientState.Disconnected, client.state.value)
            assertTrue(client.criticalEvents.drain().isEmpty())
        }

    private data class Dial(
        val host: String,
        val port: Int,
        val tls: Boolean,
        val wsUrl: String?,
    )

    private class RecordingPolicy(
        private val cachedPort: Int? = null,
    ) : StsPolicySession {
        val calls = mutableListOf<String>()

        override suspend fun portFor(host: String): Int? {
            calls += "lookup:$host"
            return cachedPort
        }

        override fun requireUpgrade(
            host: String,
            port: Int,
        ) {
            calls += "upgrade:$host:$port"
        }

        override fun secured(host: String) {
            calls += "secure:$host"
        }

        override suspend fun advertised(
            host: String,
            port: Int,
            durationSeconds: Long,
        ) {
            calls += "save:$host:$port:$durationSeconds"
        }

        override suspend fun disconnected() {
            calls += "close"
        }
    }

    private fun ReceiveChannel<IrcEvent>.drain(): List<IrcEvent> =
        buildList {
            while (true) add(tryReceive().getOrNull() ?: break)
        }
}
