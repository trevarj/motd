package io.github.trevarj.motd.di

import android.content.Context
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.push.NetworkPushHealth
import io.github.trevarj.motd.push.PushCapability
import io.github.trevarj.motd.push.PushHealthStore
import io.github.trevarj.motd.push.PushRegistrationState
import io.github.trevarj.motd.push.UnifiedPushApi
import io.github.trevarj.motd.push.WebPushRegistrar
import io.github.trevarj.motd.push.isPushEligible
import io.github.trevarj.motd.push.vapidKey
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.ui.settings.PushAvailability
import io.github.trevarj.motd.ui.settings.PushAvailabilityProvider
import io.github.trevarj.motd.ui.settings.PushDistributor
import io.github.trevarj.motd.ui.settings.PushSetupStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

class RealPushAvailabilityProvider(
    private val connectionManager: ConnectionManager,
    private val hasDistributor: () -> Boolean,
    private val networks: Flow<List<NetworkEntity>> = flowOf(emptyList()),
    private val health: Flow<Map<Long, NetworkPushHealth>> = flowOf(emptyMap()),
    private val distributors: () -> List<PushDistributor> = { emptyList() },
    private val selectedDistributor: () -> String? = { null },
    private val notificationPermission: StateFlow<Boolean> = MutableStateFlow(true),
    private val refreshNotificationPermission: () -> Unit = {},
) : PushAvailabilityProvider() {
    override fun refreshNotificationPermission() {
        refreshNotificationPermission.invoke()
    }

    /** Retained for focused unit tests and callers that only need live-cap availability. */
    constructor(
        connectionManager: ConnectionManager,
        hasDistributor: () -> Boolean,
    ) : this(
        connectionManager = connectionManager,
        hasDistributor = hasDistributor,
        networks = flowOf(emptyList()),
        health = flowOf(emptyMap()),
    )

    constructor(
        context: Context,
        connectionManager: ConnectionManager,
        networkDao: NetworkDao,
        healthStore: PushHealthStore,
        unifiedPush: UnifiedPushApi,
        notificationPermission: NotificationPermissionStatus,
    ) : this(
        connectionManager = connectionManager,
        hasDistributor = { unifiedPush.getDistributors().isNotEmpty() },
        networks = networkDao.observeAll(),
        health = healthStore.health,
        distributors = {
            unifiedPush.getDistributors().map { packageName ->
                val embedded = packageName == unifiedPush.embeddedDistributor
                val label = if (embedded) context.getString(R.string.settings_delivery_google_push) else context.applicationLabel(packageName)
                PushDistributor(packageName, label, embedded)
            }
        },
        selectedDistributor = unifiedPush::getSavedDistributor,
        notificationPermission = notificationPermission.granted,
        refreshNotificationPermission = notificationPermission::refresh,
    )

    override fun availability(): Flow<PushAvailability> =
        combine(
            connectionManager.connectionStates,
            networks,
            health,
            notificationPermission,
        ) { states, networkRows, healthByNetwork, notificationsGranted ->
            val installed = distributors()
            buildAvailability(
                states = states,
                networks = networkRows,
                health = healthByNetwork,
                installed = installed,
                selected = selectedDistributor(),
                hasDistributor = installed.isNotEmpty() || hasDistributor(),
                notificationsGranted = notificationsGranted,
            )
        }.distinctUntilChanged()

    private fun buildAvailability(
        states: Map<Long, IrcClientState>,
        networks: List<NetworkEntity>,
        health: Map<Long, NetworkPushHealth>,
        installed: List<PushDistributor>,
        selected: String?,
        hasDistributor: Boolean,
        notificationsGranted: Boolean,
    ): PushAvailability {
        val eligible = networks.filter(NetworkEntity::isPushEligible)
        val hiddenIds =
            networks
                .asSequence()
                .filter { it.hiddenLocally }
                .map { it.id }
                .toSet()
        val liveWebpush =
            states.any { (id, state) ->
                id !in hiddenIds && state is IrcClientState.Ready && state.caps.hasCap(WebPushRegistrar.WEBPUSH_CAP)
            }
        val durableWebpush = health.any { (id, entry) -> id !in hiddenIds && entry.capability == PushCapability.SUPPORTED }
        val embedded = installed.any { it.embedded && it.packageName == selected }
        val protected =
            eligible.count {
                val state = states[it.id]
                hasDistributor && selected != null &&
                    health[it.id]?.registrationState == PushRegistrationState.ACTIVE &&
                    (
                        state !is IrcClientState.Ready ||
                            state.caps.hasCap(WebPushRegistrar.WEBPUSH_CAP) && (!embedded || state.vapidKey() != null)
                    )
            }
        val latest =
            eligible
                .mapNotNull { row ->
                    health[row.id]?.let { maxOf(it.lastDeliveryAt ?: 0L, it.probeAt ?: 0L, it.registeredAt ?: 0L) }
                }.maxOrNull()
                ?.takeIf { it > 0L }
        val error = eligible.mapNotNull { health[it.id]?.errorCode }.firstOrNull()
        val status =
            when {
                selected == null && installed.size > 1 -> {
                    PushSetupStatus.CHOOSE_DISTRIBUTOR
                }

                !hasDistributor -> {
                    PushSetupStatus.CHOOSE_DISTRIBUTOR
                }

                eligible.isEmpty() -> {
                    PushSetupStatus.NEEDS_ATTENTION
                }

                eligible.any { health[it.id]?.registrationState == PushRegistrationState.VERIFYING } -> {
                    PushSetupStatus.VERIFYING
                }

                eligible.any { health[it.id]?.registrationState == PushRegistrationState.WAITING_FOR_SERVER } -> {
                    PushSetupStatus.WAITING_FOR_SERVER
                }

                protected == eligible.size -> {
                    PushSetupStatus.ACTIVE
                }

                protected > 0 -> {
                    PushSetupStatus.PARTIAL_FALLBACK
                }

                error != null -> {
                    PushSetupStatus.NEEDS_ATTENTION
                }

                else -> {
                    PushSetupStatus.REQUESTING_ENDPOINT
                }
            }
        return PushAvailability(
            bouncerWebpush = liveWebpush || durableWebpush,
            distributorInstalled = hasDistributor,
            distributors = installed,
            selectedDistributor = selected,
            setupStatus = status,
            protectedNetworks = protected,
            eligibleNetworks = eligible.size,
            lastSuccessAt = latest,
            errorCode = error,
            notificationsGranted = notificationsGranted,
        )
    }
}

private fun Set<String>.hasCap(cap: String): Boolean = any { it == cap || it.startsWith("$cap=") }

private fun Context.applicationLabel(packageName: String): String =
    runCatching {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString()
    }.getOrDefault(packageName)
