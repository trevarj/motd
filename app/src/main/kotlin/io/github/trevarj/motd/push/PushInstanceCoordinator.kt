package io.github.trevarj.motd.push

import android.util.Log
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.PushPrefs
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.di.ApplicationScope
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.DeliveryMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PushInstanceCoordinator
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val networkDao: NetworkDao,
        private val pushPrefs: PushPrefs,
        private val up: UnifiedPushApi,
        private val healthStore: PushHealthStore,
        private val connections: ConnectionManager,
        private val registrar: WebPushRegistrar,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val mutex = Mutex()
        private val endpointTimeouts = mutableMapOf<Long, Job>()
        private var previous: RegistrationPlan? = null
        private var started = false

        fun start() {
            if (started) return
            started = true
            scope.launch {
                combine(
                    settingsRepository.settings.map { it.deliveryMode }.distinctUntilChanged(),
                    networkDao.observeVisible().map(::pushEligibleNetworkIds).distinctUntilChanged(),
                    connections.connectionStates,
                ) { mode, ids, states ->
                    registrationPlan(mode, ids, states)
                }.distinctUntilChanged().collect { plan ->
                    try {
                        mutex.withLock { applyPlan(plan) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Push reconciliation failed", e)
                    }
                }
            }
        }

        suspend fun select(packageName: String) = retry(packageName)

        suspend fun retry() = retry(null)

        private suspend fun retry(selection: String?) =
            withContext(Dispatchers.IO) {
                connections.startAll()
                mutex.withLock {
                    if (settingsRepository.settings.first().deliveryMode != DeliveryMode.UNIFIED_PUSH) return@withLock
                    if (selection != null && selection != up.getSavedDistributor()) {
                        require(selection in up.getDistributors())
                        // Connector 3.x removes local instances synchronously. An app-initiated
                        // unregister never produces an onUnregistered callback.
                        up.removeDistributor()
                        for (id in heldNetworks()) forget(id)
                        up.saveDistributor(selection)
                    }
                    previous = null
                    reconcile(DeliveryMode.UNIFIED_PUSH, pushEligibleNetworkIds(networkDao.allNow()))
                }
            }

        internal suspend fun reconcile(
            mode: DeliveryMode,
            connectable: Set<Long>,
        ) = applyPlan(registrationPlan(mode, connectable, connections.connectionStates.value))

        private fun registrationPlan(
            mode: DeliveryMode,
            ids: Set<Long>,
            states: Map<Long, IrcClientState>,
        ): RegistrationPlan {
            if (mode == DeliveryMode.PERSISTENT_SOCKET && up.embeddedDistributor == null) {
                return RegistrationPlan(mode, ids, emptyMap())
            }
            val offers =
                buildMap {
                    for (id in ids) {
                        val state = states[id] as? IrcClientState.Ready ?: continue
                        val supported = state.caps.any { it.substringBefore('=') == WebPushRegistrar.WEBPUSH_CAP }
                        val key = if (supported && up.embeddedDistributor != null) state.vapidKey() else null
                        put(id, WebPushOffer(supported, key))
                    }
                }
            return RegistrationPlan(mode, ids, offers)
        }

        private suspend fun heldNetworks(): Set<Long> = pushPrefs.endpoints().keys + pushPrefs.embeddedInstances().keys + endpointTimeouts.keys

        private suspend fun applyPlan(plan: RegistrationPlan) {
            val prior = previous
            val refresh = prior == null || prior.mode != plan.mode || prior.ids != plan.ids
            if (plan.mode != DeliveryMode.UNIFIED_PUSH) {
                val embedded = up.embeddedDistributor
                if (embedded != null && plan.ids.any { plan.offers[it]?.vapid != null } &&
                    up.getSavedDistributor() == null && up.getDistributors().singleOrNull() == embedded &&
                    pushPrefs.enablePushIfUnset()
                ) {
                    return
                }
                if (refresh) {
                    for (id in heldNetworks()) unregister(id)
                }
                previous = plan
                return
            }

            if (refresh) {
                for (id in heldNetworks() - plan.ids) unregister(id)
                healthStore.retain(plan.ids)
            }
            if (plan.ids.isEmpty()) {
                previous = plan
                return
            }
            val saved = up.getSavedDistributor()
            val selected = saved ?: up.getDistributors().singleOrNull()?.takeIf { heldNetworks().isEmpty() }
            if (selected == null) {
                for (id in heldNetworks()) fallback(id, "DISTRIBUTOR_UNAVAILABLE")
                previous = plan
                connections.evaluatePushMode()
                return
            }
            val embedded = selected == up.embeddedDistributor
            val instances = pushPrefs.embeddedInstances()
            val endpoints = pushPrefs.endpoints()
            var needsSelection = saved == null
            for (id in plan.ids) {
                val offer = plan.offers[id]
                val changed = prior?.offers?.get(id) != offer
                val oldInstance = instances[id]
                if (embedded && offer == null) continue
                if (embedded && !changed && prior != null && id in prior.ids && prior.mode == plan.mode) continue
                if (!embedded && !refresh && !changed) continue
                if (offer != null && !offer.supported) {
                    registrar.cancelVerification(id)
                    healthStore.capability(id, supported = false)
                    if (embedded) {
                        endpointTimeouts.remove(id)?.cancel()
                        continue
                    }
                }
                val vapid = if (embedded) offer?.vapid else null
                if (embedded && vapid == null) {
                    fallback(id, "VAPID_REQUIRED")
                    continue
                }
                val instance = vapid?.let { embeddedInstance(id, it) }
                if (instance != oldInstance && (oldInstance != null || id in endpoints || id in endpointTimeouts)) {
                    unregister(id)
                    needsSelection = up.getSavedDistributor() == null
                }
                if (instance != null && oldInstance != instance) pushPrefs.setEmbeddedInstance(id, instance)
                if (needsSelection) {
                    up.saveDistributor(selected)
                    needsSelection = false
                }
                if (embedded || refresh) {
                    if (embedded || id !in endpoints || oldInstance != instance) armEndpointTimeout(id)
                    try {
                        up.registerApp(instance ?: id.toString(), vapid)
                    } catch (_: SecurityException) {
                        fallback(id, "DISTRIBUTOR_REGISTRATION_DENIED")
                        continue
                    }
                }
                if (!embedded && offer?.supported == true && oldInstance == null && id in endpoints) {
                    registrar.reRegisterIfNeeded(id)
                }
            }
            previous = plan
            connections.evaluatePushMode()
        }

        private suspend fun unregister(id: Long) {
            up.unregisterApp(pushPrefs.instanceFor(id))
            forget(id)
        }

        private suspend fun forget(id: Long) {
            endpointTimeouts.remove(id)?.cancel()
            registrar.onUnregisteredNetwork(id)
            if (id in pushPrefs.embeddedInstances()) pushPrefs.setEmbeddedInstance(id, null)
        }

        private suspend fun fallback(
            id: Long,
            code: String,
        ) {
            endpointTimeouts.remove(id)?.cancel()
            registrar.cancelVerification(id)
            healthStore.failed(id, code)
        }

        private suspend fun armEndpointTimeout(networkId: Long) {
            registrar.cancelVerification(networkId)
            healthStore.requestingEndpoint(networkId)
            endpointTimeouts.remove(networkId)?.cancel()
            endpointTimeouts[networkId] =
                scope.launch {
                    delay(ENDPOINT_TIMEOUT_MS)
                    mutex.withLock {
                        endpointTimeouts.remove(networkId)
                        fallback(networkId, "ENDPOINT_TIMEOUT")
                    }
                    connections.evaluatePushMode()
                }
        }

        internal suspend fun resolveInstance(instance: String): Long? {
            val decision = classifyInstance(instance) { networkDao.byId(it) }
            if (decision !is InstanceDecision.Known || pushPrefs.instanceFor(decision.networkId) != instance ||
                settingsRepository.settings.first().deliveryMode != DeliveryMode.UNIFIED_PUSH
            ) {
                up.unregisterApp(instance)
                return null
            }
            return decision.networkId
        }

        internal suspend fun onNewEndpoint(
            instance: String,
            endpoint: String,
        ) {
            mutex.withLock {
                val id = resolveInstance(instance) ?: return
                endpointTimeouts.remove(id)?.cancel()
                if (endpoint.isBlank() || (instance != id.toString() && !endpoint.isDirectGoogleEndpoint())) {
                    fallback(id, "ENDPOINT_INVALID")
                } else {
                    if (pushPrefs.endpointFor(id) == endpoint && healthStore.snapshot()[id]?.protects(endpoint) == true) return
                    registrar.onNewEndpoint(id, endpoint)
                }
            }
            connections.startAll()
            connections.evaluatePushMode()
        }

        internal suspend fun onFailure(
            instance: String,
            code: String,
        ) {
            mutex.withLock {
                val id = resolveInstance(instance) ?: return
                fallback(id, code)
            }
            connections.startAll()
            connections.evaluatePushMode()
        }

        internal suspend fun onUnregistered(instance: String) {
            mutex.withLock {
                val id = instance.substringBefore(':').toLongOrNull() ?: return
                if (pushPrefs.instanceFor(id) != instance) return
                forget(id)
                if (networkDao.byId(id)?.isPushEligible() == true) healthStore.failed(id, "DISTRIBUTOR_UNREGISTERED")
            }
            connections.startAll()
            connections.evaluatePushMode()
        }

        private companion object {
            const val TAG = "PushCoordinator"
            const val ENDPOINT_TIMEOUT_MS = 45_000L
        }
    }

private data class RegistrationPlan(
    val mode: DeliveryMode,
    val ids: Set<Long>,
    val offers: Map<Long, WebPushOffer>,
)

private data class WebPushOffer(
    val supported: Boolean,
    val vapid: String?,
)

internal fun IrcClientState.Ready.vapidKey(): String? {
    val encoded = isupport["VAPID"]?.removeSuffix("=") ?: return null
    if (encoded.length != 87) return null
    val bytes =
        try {
            WebPushCrypto.decodeB64Url(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
    return encoded.takeIf { bytes.size == 65 && bytes[0].toInt() == 4 && WebPushCrypto.encodeB64Url(bytes) == encoded }
}

internal fun embeddedInstance(
    id: Long,
    vapid: String,
): String = "$id:${fingerprintEndpoint(vapid)}"

private fun String.isDirectGoogleEndpoint(): Boolean {
    val prefix = "https://fcm.googleapis.com/fcm/send/"
    return startsWith(prefix) && length > prefix.length && none { it.isWhitespace() || it.isISOControl() }
}

internal fun NetworkEntity.isPushEligible(): Boolean = autoConnect && !hiddenLocally && role != NetworkRole.BOUNCER_ROOT

internal fun pushEligibleNetworkIds(networks: List<NetworkEntity>): Set<Long> =
    networks
        .asSequence()
        .filter(NetworkEntity::isPushEligible)
        .map { it.id }
        .toSet()
