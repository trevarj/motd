package io.github.trevarj.motd.attachment

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.audio.MediaRouteResolver
import io.github.trevarj.motd.audio.NetworkMediaRoute
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ObfsMode
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.PinningTrustManager
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * A soju file-host upload authenticates with the network's SASL credential, so the advertised
 * `soju.im/FILEHOST` endpoint is bound to the host that credential belongs to before any request
 * is opened. Without that binding a server can name any third-party host and have the client
 * forward its Authorization header there — credential forwarding, with no pin and no consent.
 * A VLESS ingress explicitly configured for that network is also an authority, but no other host is.
 *
 * The probe socket below stands in for the advertised host so a leaked request is observable:
 * every connection attempt is counted, then dropped.
 */
@RunWith(RobolectricTestRunner::class)
class SojuFileHostBindingTest {
    private val probe = ConnectionProbe()
    private val releases = AtomicInteger()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = AttachmentPrefsImpl(context)

    @After fun tearDown() = probe.close()

    @Test fun singleAuthenticatedPostPersistsTheResolvedLocation() {
        val response =
            MockResponse()
                .setResponseCode(201)
                .setHeader("Location", "/files/paste.txt")
                .setHeader("Accept-Post", "image/png")
        withFileHost(response) { server, upload ->
            val record = runBlocking { (upload.last() as UploadProgress.Complete).record }
            server.assertPost()
            assertEquals(server.url("/files/paste.txt").toString(), record.url)
            assertEquals(server.url("/uploads").toString(), record.endpoint)
            assertEquals(AttachmentBackend.SOJU_FILEHOST, record.backend)
            assertEquals(5L, record.sizeBytes)
            assertEquals(record, runBlocking { prefs.recentUploads.first().single() })
        }
    }

    @Test fun unsupportedTypeExplainsOnlyTheFailedPostsAdvisoryHeaders() {
        val response =
            MockResponse()
                .setResponseCode(415)
                .addHeader("Accept-Post", "image/png")
                .addHeader("accept-post", "video/mp4")
                .addHeader("Accept-Post", "")
                .setBody("unsupported charset")
        withFileHost(response) { server, upload ->
            val message = server.rejection(upload)
            assertTrue(message, message.contains("HTTP 415): unsupported charset."))
            val types = message.substringAfter("The server says it accepts: ").removeSuffix(".").split(',')
            assertEquals(listOf("image/png", "video/mp4"), types.sorted())
        }
    }

    @Test fun redirectNeverForwardsTheAuthenticatedPost() {
        withFileHost(MockResponse().setResponseCode(307).setHeader("Location", "/elsewhere")) { server, upload ->
            assertTrue(server.rejection(upload).contains("HTTP 307"))
        }
    }

    @Test fun createdWithAnInsecureLocationDoesNotSaveAReceipt() {
        withFileHost(MockResponse().setResponseCode(201).setHeader("Location", "http://example.org/file")) { server, upload ->
            assertTrue(server.rejection(upload).contains("invalid HTTPS URL"))
        }
    }

    @Test fun cancellingWhileWaitingForPostResponseReleasesTheRoute() {
        withFileHost(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)) { server, upload ->
            runBlocking {
                val job =
                    launch(Dispatchers.IO) {
                        upload.collect { assertFalse(it is UploadProgress.Complete) }
                    }
                try {
                    server.assertPost()
                    assertEquals(0, releases.get())
                } finally {
                    withTimeout(5_000) { job.cancelAndJoin() }
                }
                assertTrue(prefs.recentUploads.first().isEmpty())
            }
        }
    }

    @Test fun offHostFileHostIsRefusedBeforeAnythingIsOpened() {
        val error =
            assertUploadFails(OffHostUploadException::class.java) {
                uploadText(advertised = "https://127.0.0.1:${probe.port}/uploads", networkHost = "irc.example")
            }
        // The refusal names the advertised host, so a misconfigured bouncer reads differently from
        // a hostile one.
        assertTrue(error.message, error.message.orEmpty().contains("127.0.0.1"))
        assertTrue(error.message, error.message.orEmpty().contains("irc.example"))
        assertEquals(0, probe.connections())
        assertEquals(1, releases.get())
    }

    @Test fun advertisedHostIsComparedCaseInsensitivelyAndIgnoringPort() {
        // soju serves IRC and the file host from one process on two ports, so the file host is
        // regularly on a different port than the IRC endpoint. That must still upload.
        val error =
            assertUploadFails(IOException::class.java) {
                uploadText(advertised = "https://127.0.0.1:${probe.port}/uploads", networkHost = "127.0.0.1")
            }
        // The probe speaks no TLS, so the request dies in the handshake — after it was made.
        assertFalse(error.message, error.message.orEmpty().contains("Refusing"))
        assertTrue("the upload never reached the advertised host", probe.connections() > 0)
    }

    @Test fun vlessIngressHostMayServeTheFileHost() {
        assertUploadFails(IOException::class.java) {
            uploadText(
                advertised = "https://127.0.0.1:${probe.port}/uploads",
                networkHost = "soju",
                vlessHost = "127.0.0.1",
            )
        }
        assertTrue("the upload never reached the configured VLESS host", probe.connections() > 0)
    }

    @Test fun explicitTrustedFileHostMayServeTheFileHostButAdjacentHostIsRefused() {
        assertUploadFails(IOException::class.java) {
            uploadText(
                advertised = "https://localhost:${probe.port}/uploads",
                networkHost = "soju",
                trustedFileHost = "localhost",
            )
        }
        // localhost resolves to the probe. Its TLS failure proves the upload reached the configured authority.
        val trustedConnections = probe.connections()
        assertTrue("the upload never reached the configured trusted host", trustedConnections > 0)

        assertUploadFails(UploadException::class.java) {
            uploadText(
                advertised = "https://adjacent.localhost:${probe.port}/uploads",
                networkHost = "soju",
                trustedFileHost = "localhost",
            )
        }
        assertEquals(trustedConnections, probe.connections())
    }

    @Test fun embeddedDirectNetworkRejectsUnboundAdvertisedFileHost() {
        assertUploadFails(UploadException::class.java) {
            uploadText(
                advertised = "https://127.0.0.1:${probe.port}/uploads",
                networkHost = "soju",
                vlessHost = "192.0.2.1",
            )
        }
        assertEquals(0, probe.connections())
    }

    @Test fun embeddedBouncerRejectsUnboundAdvertisedFileHost() {
        assertUploadFails(UploadException::class.java) {
            uploadText(
                advertised = "https://127.0.0.1:${probe.port}/uploads",
                networkHost = "soju",
                vlessHost = "192.0.2.1",
                role = NetworkRole.BOUNCER_ROOT,
            )
        }
        assertEquals(0, probe.connections())
    }

    @Test fun networkWithoutAFileHostIsRefusedWithoutNamingAHost() {
        val error =
            assertUploadFails(UploadException::class.java) {
                uploadText(advertised = null, networkHost = "irc.example")
            }
        assertEquals("This IRC network is not advertising a Soju file host.", error.message)
        assertEquals(0, probe.connections())
    }

    @Test fun confirmedFileHostChangeWhileResolvingRouteRefusesThePost() {
        val disclosed = "https://127.0.0.1:${probe.port}/uploads"
        val error =
            assertUploadFails(UploadException::class.java) {
                uploadText(
                    advertised = disclosed,
                    networkHost = "127.0.0.1",
                    expectedSojuFileHostUrl = disclosed,
                    advertisedAfterRouteLookup = "$disclosed/new-path",
                )
            }
        assertTrue(error.message, error.message.orEmpty().contains("file host changed"))
        assertEquals(0, probe.connections())
        assertEquals(1, releases.get())
    }

    private fun withFileHost(
        response: MockResponse,
        test: (MockWebServer, Flow<UploadProgress>) -> Unit,
    ) {
        val password = "media-test".toCharArray()
        val keys = KeyStore.getInstance("PKCS12")
        javaClass.getResourceAsStream("/network-media.p12")!!.use { keys.load(it, password) }
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }
        val tls = SSLContext.getInstance("TLS").apply { init(manager.keyManagers, null, null) }
        val pin = PinningTrustManager.sha256Hex(keys.getCertificate("media") as X509Certificate)
        runBlocking { prefs.clearUploadHistory() }
        MockWebServer().use { server ->
            server.useHttps(tls.socketFactory, false)
            server.start()
            server.enqueue(response)
            server.enqueue(MockResponse().setResponseCode(500))
            val url = server.url("/uploads")
            val upload = uploadText(url.toString(), url.host, expectedSojuFileHostUrl = url.toString(), pin = pin)
            test(server, upload)
            assertEquals(1, server.requestCount)
            assertEquals(1, releases.get())
        }
    }

    private fun MockWebServer.assertPost() {
        val request = checkNotNull(takeRequest(5, TimeUnit.SECONDS))
        assertEquals("POST", request.method)
        assertEquals("/uploads", request.path)
        assertEquals("Basic bWU6aHVudGVyMg==", request.getHeader("Authorization"))
        assertEquals("text/plain; charset=utf-8", request.getHeader("Content-Type"))
        assertEquals("5", request.getHeader("Content-Length"))
        assertEquals("hello", request.body.readUtf8())
    }

    private fun MockWebServer.rejection(upload: Flow<UploadProgress>): String {
        val failure = assertUploadFails(UploadException::class.java) { upload }
        assertPost()
        assertTrue(runBlocking { prefs.recentUploads.first().isEmpty() })
        return checkNotNull(failure.message)
    }

    private fun <T : Throwable> assertUploadFails(
        type: Class<T>,
        upload: () -> Flow<UploadProgress>,
    ): T = assertThrows(type) { runBlocking { upload().last() } }

    private fun uploadText(
        advertised: String?,
        networkHost: String,
        vlessHost: String? = null,
        trustedFileHost: String? = null,
        role: NetworkRole = NetworkRole.DIRECT,
        expectedSojuFileHostUrl: String? = null,
        advertisedAfterRouteLookup: String? = null,
        pin: String? = null,
    ): Flow<UploadProgress> {
        val isupport = advertised?.let { mapOf(SOJU_FILEHOST_TOKEN to it) }.orEmpty()
        val ready = IrcClientState.Ready("me", emptySet(), isupport)
        val manager = FakeConnectionManager(ready)
        val uploader =
            AttachmentUploaderImpl(
                context,
                manager,
                MediaRouteResolver { id ->
                    advertisedAfterRouteLookup?.let {
                        manager.connectionStates.value = mapOf(id to ready.copy(isupport = mapOf(SOJU_FILEHOST_TOKEN to it)))
                    }
                    route(id, networkHost, vlessHost, trustedFileHost, role, pin)
                },
                UploadMetadataSanitizer(context),
                prefs,
            )
        return uploader.upload(
            AttachmentSource.Text("hello"),
            PasteBackendConfig(backend = AttachmentBackend.SOJU_FILEHOST),
            AttachmentUploadContext(NETWORK_ID, expectedSojuFileHostUrl = expectedSojuFileHostUrl),
        )
    }

    private fun route(
        networkId: Long,
        host: String,
        vlessHost: String?,
        trustedFileHost: String?,
        role: NetworkRole,
        pin: String?,
    ) = NetworkMediaRoute(
        networkId = networkId,
        endpoint =
            NetworkEntity(
                id = networkId,
                name = "net",
                role = role,
                host = host,
                port = 6697,
                nick = "me",
                username = "me",
                realname = "me",
                saslMechanism = "PLAIN",
                saslUser = "me",
                saslPassword = "hunter2",
                obfsMode = vlessHost?.let { ObfsMode.EMBEDDED_REALITY },
                obfsLink =
                    vlessHost?.let {
                        "vless://123e4567-e89b-12d3-a456-426614174000@$it:443?" +
                            "type=tcp&security=reality&sni=example.com&pbk=key&sid=id"
                    },
            ),
        proxy = null,
        proxyError = null,
        authorizationHeader = "Basic bWU6aHVudGVyMg==",
        trustedFileHost = trustedFileHost,
        vlessIngressHost = vlessHost,
        endpointPinnedSha256 = pin,
        release = { releases.incrementAndGet() },
    )

    /** Counts every inbound connection, then drops it so a stalled handshake cannot hang the test. */
    private class ConnectionProbe : AutoCloseable {
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val count = AtomicInteger()
        private val accepting =
            Thread {
                while (true) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    count.incrementAndGet()
                    runCatching { client.close() }
                }
            }.apply {
                isDaemon = true
                start()
            }

        val port: Int get() = socket.localPort

        fun connections(): Int = count.get()

        override fun close() {
            runCatching { socket.close() }
            accepting.join(1_000)
        }
    }

    private class FakeConnectionManager(
        state: IrcClientState,
    ) : NoopConnectionManager() {
        override val connectionStates = MutableStateFlow(mapOf(NETWORK_ID to state))

        override suspend fun ensureQueryBuffer(
            networkId: Long,
            nick: String,
        ): Long = 0

        override suspend fun ensureServerBuffer(networkId: Long): Long = 0
    }

    private companion object {
        const val NETWORK_ID = 7L
    }
}
