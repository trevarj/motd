package io.github.trevarj.motd.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.irc.client.AccountRegistrationResult
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.event.IrcClientState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

@RunWith(RobolectricTestRunner::class)
class AppTransportSecurityTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = DataStoreSettingsRepository(context)
    private val sts = StsPolicyStore(prefs)

    @Test
    fun `persisted policy dials the pinned TCP port instead of the configured plaintext port`() =
        runBlocking {
            val (tls, leaf) = serverCertificate()
            val loopback = InetAddress.getLoopbackAddress()
            val host = checkNotNull(loopback.hostAddress)
            tls.serverSocketFactory.createServerSocket(0, 1, loopback).use { server ->
                server.soTimeout = 5_000
                val seed = sts.session(StsUpgrade())
                seed.advertised(host, server.localPort, 60)
                seed.disconnected()
                prefs.pin(host, server.localPort, leaf)
                val peer =
                    async(Dispatchers.IO) {
                        server.accept().use { socket ->
                            socket.soTimeout = 5_000
                            val reader = socket.getInputStream().bufferedReader()
                            val writer = socket.getOutputStream().bufferedWriter()
                            while (true) {
                                val line = checkNotNull(reader.readLine())
                                val response =
                                    when (line) {
                                        "CAP LS 302" -> ":irc CAP * LS :sts=duration=120,port=1"
                                        "CAP END" -> ":irc 001 nick :Welcome"
                                        else -> continue
                                    }
                                writer.write("$response\r\n")
                                writer.flush()
                                if (line == "CAP END") break
                            }
                            reader.readLine()
                        }
                    }
                val lookups = mutableListOf<Pair<String, Int>>()
                val factory =
                    AppTransportFactory(
                        context,
                        pinnedFor = { name, port ->
                            lookups += name to port
                            prefs.pinnedFor(name, port)
                        },
                        clientCertAlias = null,
                    )
                val client =
                    IrcClient(
                        IrcClientConfig(host, 1, false, "nick", "nick", "Name"),
                        factory,
                        this,
                        stsPolicySession = sts.session(StsUpgrade()),
                    )
                try {
                    client.start()
                    withTimeout(5_000) { client.state.first { it is IrcClientState.Ready } }
                    assertEquals(listOf(host to server.localPort), lookups)
                    assertEquals(server.localPort, sts.session(StsUpgrade()).portFor(host))
                } finally {
                    client.stop()
                }
                peer.await()
            }
            Unit
        }

    @Test
    fun `WSS upgrade retains URL and certificate approval retries the same secure endpoint`() =
        runBlocking {
            val (tls, leaf) = serverCertificate()
            MockWebServer().use { plain ->
                MockWebServer().use { secure ->
                    secure.useHttps(tls.socketFactory, false)
                    secure.start()
                    plain.enqueue(ircWebSocket("sts=port=${secure.port}"))
                    plain.start()
                    secure.enqueue(ircWebSocket("sts=duration=120,port=1 draft/account-registration=before-connect"))
                    val host = plain.hostName
                    val path = "/irc/%2Fsocket?tenant=example&k=%2B"
                    prefs.pin(host, secure.port, "0".repeat(64))
                    val failure = CompletableDeferred<CertUntrustedException>()
                    val factory =
                        AppTransportFactory(
                            context,
                            prefs::pinnedFor,
                            clientCertAlias = null,
                            onCertUntrusted = { failure.complete(it) },
                        )
                    val config =
                        IrcClientConfig("unused.example", 1, false, "nick", "nick", "Name", wsUrl = "ws+insecure://$host:${plain.port}$path")
                    val route = StsUpgrade()
                    val lifetime = SupervisorJob(coroutineContext[Job])
                    val clientScope = CoroutineScope(coroutineContext + lifetime)
                    try {
                        val first = IrcClient(config, factory, clientScope, stsPolicySession = sts.session(route))
                        first.start()
                        val prompt = withTimeout(5_000) { failure.await() }
                        withTimeout(5_000) { first.awaitTermination() }
                        assertEquals(host, prompt.host)
                        assertEquals(secure.port, prompt.port)
                        assertEquals(leaf, prompt.sha256)
                        assertTrue(prompt.changed)
                        assertNull(sts.session(StsUpgrade()).portFor(host))

                        prefs.pin(prompt.host, prompt.port, prompt.sha256)
                        val approved =
                            IrcClient(
                                config,
                                factory,
                                clientScope,
                                holdForAccountRegistration = true,
                                stsPolicySession = sts.session(route),
                            )
                        approved.start()
                        withTimeout(5_000) { approved.preRegistrationAccount.first { it != null } }
                        assertTrue(approved.isSecureTransport)
                        val account = withTimeout(5_000) { approved.registerAccount("*", null, "test-password") }
                        assertEquals(AccountRegistrationResult.Success("nick", "Registered"), account)
                        withTimeout(5_000) { approved.state.first { it is IrcClientState.Ready } }
                        assertEquals(1, plain.requestCount)
                        assertEquals(path, plain.takeRequest(5, TimeUnit.SECONDS)?.path)
                        assertEquals(path, secure.takeRequest(5, TimeUnit.SECONDS)?.path)
                        assertEquals(secure.port, sts.session(StsUpgrade()).portFor(host))
                    } finally {
                        lifetime.cancelAndJoin()
                    }
                }
            }
        }

    private fun ircWebSocket(caps: String): MockResponse =
        MockResponse().withWebSocketUpgrade(
            object : WebSocketListener() {
                override fun onMessage(
                    webSocket: WebSocket,
                    text: String,
                ) {
                    when {
                        text == "CAP LS 302" -> webSocket.send(":irc CAP * LS :$caps")
                        text == "CAP REQ :draft/account-registration" -> webSocket.send(":irc CAP nick ACK :draft/account-registration")
                        text.startsWith("REGISTER ") -> webSocket.send(":irc REGISTER SUCCESS nick :Registered")
                        text == "CAP END" -> webSocket.send(":irc 001 nick :Welcome")
                    }
                }

                override fun onClosing(
                    webSocket: WebSocket,
                    code: Int,
                    reason: String,
                ) {
                    webSocket.close(code, null)
                }
            },
        )

    private fun serverCertificate(): Pair<SSLContext, String> {
        val password = "media-test".toCharArray()
        val keys = KeyStore.getInstance("PKCS12")
        javaClass.getResourceAsStream("/network-media.p12")!!.use { keys.load(it, password) }
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }
        val tls = SSLContext.getInstance("TLS").apply { init(manager.keyManagers, null, null) }
        return tls to PinningTrustManager.sha256Hex(keys.getCertificate("media") as X509Certificate)
    }
}
