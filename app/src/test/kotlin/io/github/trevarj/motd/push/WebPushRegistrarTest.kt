package io.github.trevarj.motd.push

import io.github.trevarj.motd.data.prefs.PushKeys
import io.github.trevarj.motd.data.prefs.PushPrefs
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.client.IrcClientConfig
import io.github.trevarj.motd.irc.transport.IrcTransport
import io.github.trevarj.motd.irc.transport.TransportFactory
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPushRegistrarTest {
    private class FakePushHealthStore : PushHealthStore {
        private val values = MutableStateFlow<Map<Long, NetworkPushHealth>>(emptyMap())
        override val health: Flow<Map<Long, NetworkPushHealth>> = values

        override suspend fun snapshot() = values.value

        override suspend fun requestingEndpoint(networkId: Long) {
            values.value += networkId to
                NetworkPushHealth(
                    registrationState = PushRegistrationState.WAITING_FOR_ENDPOINT,
                )
        }

        override suspend fun endpointReceived(
            networkId: Long,
            endpoint: String,
        ) {
            values.value += networkId to
                NetworkPushHealth(
                    endpointFingerprint = fingerprintEndpoint(endpoint),
                    registrationState = PushRegistrationState.WAITING_FOR_SERVER,
                )
        }

        override suspend fun waitingForServer(networkId: Long) {
            values.value += networkId to
                (values.value[networkId] ?: NetworkPushHealth()).copy(
                    registrationState = PushRegistrationState.WAITING_FOR_SERVER,
                )
        }

        override suspend fun capability(
            networkId: Long,
            supported: Boolean,
        ) = Unit

        override suspend fun verifying(networkId: Long) {
            values.value += networkId to values.value.getValue(networkId).copy(registrationState = PushRegistrationState.VERIFYING)
        }

        override suspend fun registered(
            networkId: Long,
            endpoint: String,
        ) {
            values.value += networkId to values.value.getValue(networkId).copy(registrationState = PushRegistrationState.ACTIVE)
        }

        override suspend fun probeDelivered(networkId: Long) {
            values.value += networkId to values.value.getValue(networkId).copy(probeAt = 1L)
        }

        override suspend fun messageDelivered(networkId: Long) = Unit

        override suspend fun failed(
            networkId: Long,
            code: String,
        ) = Unit

        override suspend fun warning(
            networkId: Long,
            code: String,
        ) = Unit

        override suspend fun clear(networkId: Long) {
            values.value -= networkId
        }

        override suspend fun retain(networkIds: Set<Long>) {
            values.value = values.value.filterKeys { it in networkIds }
        }
    }

    /** In-memory PushPrefs fake (per-network only). */
    private class FakePushPrefs : PushPrefs {
        var keys: PushKeys? = null
        private val perNetwork = mutableMapOf<Long, String>()
        private val instances = mutableMapOf<Long, String>()

        override suspend fun enablePushIfUnset(): Boolean = error("Registrar must not change delivery mode")

        override suspend fun embeddedInstances() = instances.toMap()

        override suspend fun setEmbeddedInstance(
            networkId: Long,
            instance: String?,
        ) {
            if (instance == null) instances.remove(networkId) else instances[networkId] = instance
        }

        override suspend fun endpoints(): Map<Long, String> = perNetwork.toMap()

        override suspend fun endpointFor(networkId: Long): String? = perNetwork[networkId]

        override suspend fun setEndpointFor(
            networkId: Long,
            endpoint: String?,
        ) {
            if (endpoint == null) perNetwork.remove(networkId) else perNetwork[networkId] = endpoint
        }

        override suspend fun clearEndpoints() {
            perNetwork.clear()
        }

        override suspend fun keys(): PushKeys? = keys

        override suspend fun setKeys(keys: PushKeys) {
            this.keys = keys
        }
    }

    /** ConnectionManager fake with no live clients (register loop is a no-op). */
    private open class FakeConnectionManager : NoopConnectionManager()

    @Test
    fun loadOrCreateKeys_generates_and_persists_once() =
        runTest {
            val prefs = FakePushPrefs()
            val registrar = WebPushRegistrar(prefs, FakeConnectionManager(), FakePushHealthStore(), backgroundScope)

            val first = registrar.loadOrCreateKeys()
            assertNotNull("keys persisted after first load", prefs.keys)
            assertEquals(65, first.publicUncompressed.size)
            assertEquals(16, first.auth.size)

            val second = registrar.loadOrCreateKeys()
            assertTrue(first.publicUncompressed.contentEquals(second.publicUncompressed))
            assertTrue(first.privateKey.contentEquals(second.privateKey))
            assertTrue(first.auth.contentEquals(second.auth))
        }

    @Test
    fun onNewEndpoint_persists_endpoint_keyed_by_network_and_keys() =
        runTest {
            val prefs = FakePushPrefs()
            val health = FakePushHealthStore()
            val registrar = WebPushRegistrar(prefs, FakeConnectionManager(), health, backgroundScope)

            val sent = registrar.onNewEndpoint(7L, "https://push.example/abc")

            assertFalse("no live client => nothing registered", sent)
            assertEquals("https://push.example/abc", prefs.endpointFor(7L))
            assertNull("endpoint keyed by network id only", prefs.endpointFor(8L))
            assertNotNull(prefs.keys)
            assertEquals(
                PushRegistrationState.WAITING_FOR_SERVER,
                health.snapshot()[7L]?.registrationState,
            )
        }

    @Test
    fun onUnregisteredNetwork_drops_only_that_network_and_keeps_keys() =
        runTest {
            val prefs = FakePushPrefs()
            val registrar = WebPushRegistrar(prefs, FakeConnectionManager(), FakePushHealthStore(), backgroundScope)
            registrar.onNewEndpoint(1L, "https://push.example/one")
            registrar.onNewEndpoint(2L, "https://push.example/two")
            val keysBefore = prefs.keys

            registrar.onUnregisteredNetwork(1L)

            assertNull("unregistered network endpoint dropped", prefs.endpointFor(1L))
            assertEquals("other network endpoint retained", "https://push.example/two", prefs.endpointFor(2L))
            assertEquals("key material retained across unregister", keysBefore, prefs.keys)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun rotatedEndpointAndBouncerKeyRequireTheirOwnAcknowledgements() =
        runTest {
            val wire = Channel<String>(Channel.UNLIMITED)
            val sent = mutableListOf<String>()
            val transport =
                object : IrcTransport {
                    override val isSecure = true
                    override val incoming = wire.consumeAsFlow()

                    override suspend fun connect() = Unit

                    override suspend fun send(line: String) {
                        sent += line
                    }

                    override suspend fun close() {
                        wire.close()
                    }
                }
            val client =
                IrcClient(
                    IrcClientConfig("irc.example", 6697, true, "me", "me", "Me"),
                    TransportFactory { _, _, _, _, _ -> transport },
                    backgroundScope,
                )
            val connections =
                object : FakeConnectionManager() {
                    override fun clientFor(networkId: Long) = client
                }
            val vapid = WebPushCrypto.encodeB64Url(WebPushCrypto.generateKeyMaterial().publicUncompressed)
            val prefs = FakePushPrefs()
            val health = FakePushHealthStore()
            val registrar = WebPushRegistrar(prefs, connections, health, backgroundScope)
            client.start()
            runCurrent()
            wire.send(":srv CAP * LS :message-tags soju.im/webpush")
            runCurrent()
            wire.send(":srv CAP me ACK :message-tags soju.im/webpush")
            wire.send(":srv 001 me :Welcome")
            wire.send(":srv 005 me VAPID=$vapid CHANTYPES=# :supported")
            runCurrent()
            val first = "https://fcm.googleapis.com/fcm/send/first"
            val second = "https://fcm.googleapis.com/fcm/send/second"
            prefs.setEmbeddedInstance(1L, embeddedInstance(1L, vapid))
            registrar.onNewEndpoint(1L, first)
            runCurrent()
            registrar.onNewEndpoint(1L, second)
            runCurrent()
            assertTrue(sent.any { it.startsWith("WEBPUSH REGISTER $second ") })
            assertTrue(sent.any { it.startsWith("WEBPUSH UNREGISTER $first") })
            wire.send(":srv WEBPUSH REGISTER $first")
            runCurrent()
            assertFalse(health.snapshot().getValue(1L).protects(second))
            wire.send(":srv WEBPUSH REGISTER $second")
            runCurrent()
            assertFalse(health.snapshot().getValue(1L).protects(second))
            health.probeDelivered(1L)
            runCurrent()
            assertTrue(health.snapshot().getValue(1L).protects(second))

            val nextKey = WebPushCrypto.encodeB64Url(WebPushCrypto.generateKeyMaterial().publicUncompressed)
            wire.send(":srv 005 me VAPID=$nextKey :supported")
            runCurrent()
            assertFalse(registrar.reRegisterIfNeeded(1L))
            assertFalse(health.snapshot().getValue(1L).protects(second))
            assertEquals(1, sent.count { it.startsWith("WEBPUSH REGISTER $second ") })
        }

    @Test
    fun reRegisterIfNeeded_returns_false_when_no_endpoint() =
        runTest {
            val prefs = FakePushPrefs()
            val registrar = WebPushRegistrar(prefs, FakeConnectionManager(), FakePushHealthStore(), backgroundScope)
            assertFalse(registrar.reRegisterIfNeeded(99L))
        }
}
