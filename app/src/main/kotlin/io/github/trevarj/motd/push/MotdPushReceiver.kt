package io.github.trevarj.motd.push

import android.content.Context
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.trevarj.motd.data.db.NetworkEntity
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
 * `MessagingReceiver.onReceive` holds a wakelock for the duration of these callbacks, so each
 * callback runs its suspend work to completion with `runBlocking` on a background dispatcher.
 */
class MotdPushReceiver : MessagingReceiver() {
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

        fun instances(): PushInstanceCoordinator
    }

    private fun entry(context: Context): PushEntryPoint = EntryPointAccessors.fromApplication(context.applicationContext, PushEntryPoint::class.java)

    override fun onNewEndpoint(
        context: Context,
        endpoint: PushEndpoint,
        instance: String,
    ) {
        runOnWakelock { entry(context).instances().onNewEndpoint(instance, endpoint.url) }
    }

    override fun onMessage(
        context: Context,
        message: PushMessage,
        instance: String,
    ) {
        val e = entry(context)
        runOnWakelock {
            val networkId = e.instances().resolveInstance(instance) ?: return@runOnWakelock
            val keys = e.registrar().loadOrCreateKeys()
            e.eventHandler().handle(networkId, message.content, keys, message.decrypted)
        }
    }

    override fun onRegistrationFailed(
        context: Context,
        reason: FailedReason,
        instance: String,
    ) {
        runOnWakelock { entry(context).instances().onFailure(instance, "DISTRIBUTOR_REGISTRATION_${reason.name}") }
    }

    override fun onUnregistered(
        context: Context,
        instance: String,
    ) {
        runOnWakelock { entry(context).instances().onUnregistered(instance) }
    }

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
private val registrationOrder = Mutex()

internal fun launchUnifiedPushBroadcast(
    action: String?,
    receive: () -> Unit,
): Job =
    receiverScope.launch(start = CoroutineStart.UNDISPATCHED) {
        val order = if (action == UNIFIED_PUSH_MESSAGE_ACTION) messageOrder else registrationOrder
        order.withLock {
            withContext(Dispatchers.IO) { receive() }
        }
    }

/** Outcome of classifying a UnifiedPush `instance` string. */
internal sealed interface InstanceDecision {
    data class Known(
        val networkId: Long,
    ) : InstanceDecision

    data object Stale : InstanceDecision
}

internal suspend inline fun classifyInstance(
    instance: String,
    findNetwork: (Long) -> NetworkEntity?,
): InstanceDecision {
    val id = instance.substringBefore(':').toLongOrNull() ?: return InstanceDecision.Stale
    return if (findNetwork(id)?.isPushEligible() == true) InstanceDecision.Known(id) else InstanceDecision.Stale
}
