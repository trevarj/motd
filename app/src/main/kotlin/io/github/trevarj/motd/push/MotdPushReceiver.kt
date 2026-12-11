package io.github.trevarj.motd.push

import android.content.Context
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.service.ConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.MessagingReceiver
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * UnifiedPush entry point. Distributors deliver endpoint lifecycle callbacks and encrypted push
 * bodies here, one per-network `instance` string.
 *
 * Instance scheme: `instance = networkId.toString()`. Non-numeric instances and those for
 * missing or locally hidden networks are logged, ignored, and `unregisterApp`-ed as stale hygiene.
 *
 * Callback signatures:
 *   onNewEndpoint(context, endpoint: PushEndpoint, instance)
 *   onMessage(context, message: PushMessage, instance)
 *   onRegistrationFailed(context, reason: FailedReason, instance)
 *   onUnregistered(context, instance)
 *
 * `MessagingReceiver.onReceive` holds a wakelock for the duration of these callbacks, so each
 * callback runs its suspend work to completion with `runBlocking` on a background dispatcher.
 */
class MotdPushReceiver : MessagingReceiver() {
    /**
     * Connector callbacks include a server acknowledgement round trip. Move the connector's
     * synchronous dispatch off the main thread so a slow relay cannot freeze the application or
     * trigger an input ANR while registration is in progress.
     */
    override fun onReceive(
        context: Context,
        intent: android.content.Intent,
    ) {
        val pending = goAsync()
        launchUnifiedPushBroadcast(intent.action) {
            try {
                super.onReceive(context, intent)
            } finally {
                pending.finish()
            }
        }
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface PushEntryPoint {
        fun registrar(): WebPushRegistrar

        fun eventHandler(): PushEventHandler

        fun connectionManager(): ConnectionManager

        fun networkDao(): NetworkDao

        fun unifiedPush(): UnifiedPushApi

        fun pushHealthStore(): PushHealthStore

        fun pushDistributorController(): PushDistributorController
    }

    private fun entry(context: Context): PushEntryPoint = EntryPointAccessors.fromApplication(context.applicationContext, PushEntryPoint::class.java)

    override fun onNewEndpoint(
        context: Context,
        endpoint: PushEndpoint,
        instance: String,
    ) {
        val e = entry(context)
        runOnWakelock {
            val networkId = resolveInstance(e, instance) ?: return@runOnWakelock
            // Mode is user-driven and precedes registration; do NOT flip it here.
            e.registrar().onNewEndpoint(networkId, endpoint.url)
            // Endpoints now exist for this network; let the manager re-evaluate push teardown.
            e.connectionManager().evaluatePushMode()
        }
    }

    override fun onMessage(
        context: Context,
        message: PushMessage,
        instance: String,
    ) {
        val e = entry(context)
        runOnWakelock {
            val networkId = resolveInstance(e, instance) ?: return@runOnWakelock
            val keys = e.registrar().loadOrCreateKeys()
            e.eventHandler().handle(networkId, message.content, keys, message.decrypted)
        }
    }

    override fun onRegistrationFailed(
        context: Context,
        reason: FailedReason,
        instance: String,
    ) {
        val e = entry(context)
        runOnWakelock {
            val networkId = resolveInstance(e, instance) ?: return@runOnWakelock
            e.pushHealthStore().failed(networkId, "DISTRIBUTOR_REGISTRATION_${reason.name}")
            // Preserve the user's UnifiedPush choice, but immediately restore this network's
            // socket-backed fallback so a distributor problem never leaves it dark.
            e.connectionManager().startAll()
            e.connectionManager().evaluatePushMode()
        }
    }

    override fun onUnregistered(
        context: Context,
        instance: String,
    ) {
        val e = entry(context)
        runOnWakelock {
            val networkId = instance.toLongOrNull()
            if (networkId != null) {
                e.registrar().onUnregisteredNetwork(networkId)
                e.pushDistributorController().onUnregistered(networkId)
            } else {
                Log.w(TAG, "onUnregistered for non-numeric instance '$instance'; ignoring")
            }
            e.connectionManager().startAll()
            e.connectionManager().evaluatePushMode()
        }
    }

    /**
     * Map a UnifiedPush `instance` string to a visible network row id, unregistering stale instances.
     */
    private suspend fun resolveInstance(
        e: PushEntryPoint,
        instance: String,
    ): Long? =
        when (val decision = classifyInstance(instance) { id -> e.networkDao().byId(id) }) {
            is InstanceDecision.Known -> {
                decision.networkId
            }

            InstanceDecision.Stale -> {
                Log.w(TAG, "stale/unknown push instance '$instance'; unregistering")
                e.unifiedPush().unregisterApp(instance)
                null
            }
        }

    /**
     * Run [block] to completion inside the connector's wakelock window. The suspend work is
     * short (decrypt + event dispatch, or a few labeled REGISTER round-trips) so blocking the
     * receiver thread here is acceptable and keeps the callback correct without a bound scope.
     */
    private inline fun runOnWakelock(crossinline block: suspend () -> Unit) {
        runCatching { runBlocking(Dispatchers.Default) { block() } }
            .onFailure { Log.w(TAG, "push callback failed", it) }
    }

    private companion object {
        const val TAG = "MotdPushReceiver"
    }
}

private const val UNIFIED_PUSH_MESSAGE_ACTION = "org.unifiedpush.android.connector.MESSAGE"
private val receiverScope = CoroutineScope(SupervisorJob())
private val messageOrder = Mutex()

internal fun launchUnifiedPushBroadcast(
    action: String?,
    receive: () -> Unit,
): Job =
    if (action == UNIFIED_PUSH_MESSAGE_ACTION) {
        receiverScope.launch(start = CoroutineStart.UNDISPATCHED) {
            messageOrder.withLock {
                withContext(Dispatchers.IO) { receive() }
            }
        }
    } else {
        receiverScope.launch(Dispatchers.IO) { receive() }
    }

/** Outcome of classifying a UnifiedPush `instance` string. */
internal sealed interface InstanceDecision {
    data class Known(
        val networkId: Long,
    ) : InstanceDecision

    /** Non-numeric or refers to an absent or locally hidden network — should be unregistered. */
    data object Stale : InstanceDecision
}

/**
 * Pure classification of a UnifiedPush `instance` string (`instance = networkId.toString()`).
 * Non-numeric instances, or numeric instances whose row is absent or hidden, are [InstanceDecision.Stale].
 * Extracted from [MotdPushReceiver] so the stale-instance hygiene is unit-testable without an
 * Android context.
 */
internal suspend inline fun classifyInstance(
    instance: String,
    findNetwork: (Long) -> NetworkEntity?,
): InstanceDecision {
    val id = instance.toLongOrNull() ?: return InstanceDecision.Stale
    return if (findNetwork(id)?.hiddenLocally == false) InstanceDecision.Known(id) else InstanceDecision.Stale
}
