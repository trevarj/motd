package io.github.trevarj.motd.push

import io.github.trevarj.motd.data.prefs.PushKeys
import io.github.trevarj.motd.data.prefs.PushPrefs
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.irc.client.IrcCommandException
import io.github.trevarj.motd.irc.client.IrcDisconnectedException
import io.github.trevarj.motd.irc.client.IrcTimeoutException
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebPushRegistrar
    @Inject
    constructor(
        private val pushPrefs: PushPrefs,
        private val connectionManager: ConnectionManager,
        private val healthStore: PushHealthStore,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val keyLock = Mutex()
        private val verifications = ConcurrentHashMap<Long, Job>()

        companion object {
            const val WEBPUSH_CAP = "soju.im/webpush"
            private const val DELIVERY_PROOF_TIMEOUT_MS = 45_000L
        }

        suspend fun loadOrCreateKeys(): WebPushCrypto.KeyMaterial =
            keyLock.withLock {
                pushPrefs.keys()?.let { return it.toKeyMaterial() }
                val fresh = WebPushCrypto.generateKeyMaterial()
                pushPrefs.setKeys(fresh.toPushKeys())
                fresh
            }

        suspend fun onNewEndpoint(
            networkId: Long,
            endpoint: String,
        ): Boolean {
            cancelVerification(networkId)
            val previous = pushPrefs.endpointFor(networkId)
            pushPrefs.setEndpointFor(networkId, endpoint)
            healthStore.endpointReceived(networkId, endpoint)
            if (previous != null && previous != endpoint) unregisterFromServer(networkId, previous)
            return registerOn(networkId, endpoint, loadOrCreateKeys())
        }

        suspend fun reRegisterIfNeeded(networkId: Long): Boolean {
            val endpoint = pushPrefs.endpointFor(networkId) ?: return false
            cancelVerification(networkId)
            healthStore.waitingForServer(networkId)
            return registerOn(networkId, endpoint, loadOrCreateKeys())
        }

        internal fun cancelVerification(networkId: Long) {
            verifications.remove(networkId)?.cancel()
        }

        private suspend fun registerOn(
            networkId: Long,
            endpoint: String,
            keys: WebPushCrypto.KeyMaterial,
        ): Boolean {
            val client = connectionManager.clientFor(networkId) ?: return false
            val instance = pushPrefs.embeddedInstances()[networkId]

            fun matchesConnection(): Boolean {
                val state = client.state.value as? IrcClientState.Ready ?: return false
                if (connectionManager.clientFor(networkId) !== client || !client.hasCap(WEBPUSH_CAP)) return false
                return instance == null || state.vapidKey()?.let { embeddedInstance(networkId, it) } == instance
            }

            if (!matchesConnection()) {
                if (client.state.value is IrcClientState.Ready) {
                    if (!client.hasCap(WEBPUSH_CAP)) {
                        healthStore.capability(networkId, supported = false)
                    } else {
                        healthStore.failed(networkId, "VAPID_REQUIRED")
                    }
                }
                return false
            }
            healthStore.verifying(networkId)
            // WEBPUSH can take 30 seconds. Do not hold a broadcast or block a distributor change
            // while waiting for the acknowledgement on this particular connection.
            val verification =
                scope.launch {
                    try {
                        if (!matchesConnection()) return@launch
                        client.webpushRegister(endpoint, keys.publicUncompressed, keys.auth)
                        val delivered = instance == null || awaitDeliveryProof(networkId)
                        if (!matchesConnection() || pushPrefs.endpointFor(networkId) != endpoint) return@launch
                        if (delivered) {
                            healthStore.registered(networkId, endpoint)
                        } else {
                            healthStore.failed(networkId, "DELIVERY_TIMEOUT")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        healthStore.failed(networkId, e.toHealthErrorCode())
                    }
                    connectionManager.evaluatePushMode()
                }
            verifications[networkId] = verification
            verification.invokeOnCompletion { verifications.remove(networkId, verification) }
            return true
        }

        private suspend fun awaitDeliveryProof(networkId: Long): Boolean =
            withTimeoutOrNull(DELIVERY_PROOF_TIMEOUT_MS) {
                healthStore.health.first { entries ->
                    val health = entries[networkId]
                    health?.probeAt != null || health?.lastDeliveryAt != null
                }
            } != null

        suspend fun onUnregisteredNetwork(networkId: Long) {
            cancelVerification(networkId)
            val endpoint = pushPrefs.endpointFor(networkId)
            pushPrefs.setEndpointFor(networkId, null)
            healthStore.clear(networkId)
            if (endpoint != null) unregisterFromServer(networkId, endpoint)
        }

        private fun unregisterFromServer(
            networkId: Long,
            endpoint: String,
        ) {
            val client = connectionManager.clientFor(networkId) ?: return
            if (!client.hasCap(WEBPUSH_CAP)) return
            scope.launch {
                if (connectionManager.clientFor(networkId) === client && pushPrefs.endpointFor(networkId) != endpoint) {
                    runCatching { client.webpushUnregister(endpoint) }
                }
            }
        }
    }

private fun Exception.toHealthErrorCode(): String =
    when (this) {
        is IrcCommandException -> "SERVER_${code.uppercase().filter { it.isLetterOrDigit() || it == '_' }.take(40)}"
        is IrcTimeoutException -> "SERVER_TIMEOUT"
        is IrcDisconnectedException -> "NETWORK_DISCONNECTED"
        else -> "REGISTER_FAILED"
    }

private fun PushKeys.toKeyMaterial() =
    WebPushCrypto.KeyMaterial(
        privateKey = WebPushCrypto.decodeB64Url(privateKey),
        publicUncompressed = WebPushCrypto.decodeB64Url(publicUncompressed),
        auth = WebPushCrypto.decodeB64Url(auth),
    )

private fun WebPushCrypto.KeyMaterial.toPushKeys() =
    PushKeys(
        privateKey = WebPushCrypto.encodeB64Url(privateKey),
        publicUncompressed = WebPushCrypto.encodeB64Url(publicUncompressed),
        auth = WebPushCrypto.encodeB64Url(auth),
    )
