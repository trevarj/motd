package io.github.trevarj.motd.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import coil.request.CachePolicy
import coil.request.ImageRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.audio.AutomaticMediaRequest
import io.github.trevarj.motd.audio.NetworkMediaHttp
import io.github.trevarj.motd.audio.networkMediaData
import io.github.trevarj.motd.data.prefs.ChannelAutoLoad
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.job
import javax.inject.Inject
import javax.inject.Singleton

enum class RemoteMediaNetwork {
    UNMETERED,
    METERED,
    UNAVAILABLE,
}

internal fun automaticRemoteMediaAllowed(
    network: RemoteMediaNetwork,
    config: ContentPreviewConfig,
): Boolean =
    when (network) {
        RemoteMediaNetwork.UNMETERED -> config.autoLoadOnUnmetered
        RemoteMediaNetwork.METERED -> config.autoLoadOnMetered
        RemoteMediaNetwork.UNAVAILABLE -> false
    }

internal fun classifyRemoteMediaNetwork(
    validatedInternet: Boolean,
    unmetered: Boolean,
    roaming: Boolean,
    dataRestricted: Boolean,
): RemoteMediaNetwork =
    when {
        !validatedInternet || roaming -> RemoteMediaNetwork.UNAVAILABLE
        unmetered -> RemoteMediaNetwork.UNMETERED
        dataRestricted -> RemoteMediaNetwork.UNAVAILABLE
        else -> RemoteMediaNetwork.METERED
    }

@Suppress("DEPRECATION")
private fun ConnectivityManager.isRoaming(
    network: Network,
    capabilities: NetworkCapabilities,
): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
    } else {
        // Oreo has no roaming capability. Ask about this network, not the default SIM.
        getNetworkInfo(network)?.isRoaming != false
    }

/** Active validated Android network, observed only while app UI collects it. */
@Singleton
class RemoteMediaNetworkMonitor
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val connectivity = context.getSystemService(ConnectivityManager::class.java)

        val network: Flow<RemoteMediaNetwork> =
            callbackFlow {
                // Both observers run on the main looper. Use the ordered capabilities from
                // the default callback; a synchronous activeNetwork lookup can race a handoff.
                var active: Network? = null
                var capabilities: NetworkCapabilities? = null
                var networkBlocked = false

                fun publish() {
                    val current = active
                    val caps = capabilities
                    if (current == null || caps == null || networkBlocked) {
                        trySend(RemoteMediaNetwork.UNAVAILABLE)
                        return
                    }
                    val unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    trySend(
                        classifyRemoteMediaNetwork(
                            validatedInternet =
                                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                            unmetered = unmetered,
                            roaming = connectivity.isRoaming(current, caps),
                            dataRestricted = !unmetered && connectivity.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
                        ),
                    )
                }

                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            active = network
                            capabilities = null
                            networkBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            publish()
                        }

                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            if (network != active) return
                            capabilities = networkCapabilities
                            publish()
                        }

                        override fun onBlockedStatusChanged(
                            network: Network,
                            blocked: Boolean,
                        ) {
                            if (network != active) return
                            networkBlocked = blocked
                            publish()
                        }

                        override fun onLost(network: Network) {
                            if (network != active) return
                            active = null
                            capabilities = null
                            publish()
                        }
                    }
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(
                            context: Context,
                            intent: Intent,
                        ) = publish()
                    }
                val filter = IntentFilter(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED)
                // On Oreo a roaming change can update NetworkInfo without changing capabilities.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION)
                }
                publish()
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                try {
                    connectivity.registerDefaultNetworkCallback(callback, Handler(context.mainLooper))
                    awaitClose { connectivity.unregisterNetworkCallback(callback) }
                } finally {
                    context.unregisterReceiver(receiver)
                }
            }.conflate().distinctUntilChanged()
    }

/** Fails closed in previews/tests unless app root supplies current automatic decision. */
val LocalAutomaticRemoteMedia = staticCompositionLocalOf { false }

/** Only a real channel timeline installs its enabled rule. */
internal val LocalChannelAutoLoad = staticCompositionLocalOf<ChannelAutoLoad?> { null }

/** Cancellation must also reach a response body that Coil is already copying to disk. */
@Composable
internal fun rememberAutomaticMediaRequest(
    url: String,
    networkId: Long?,
    rule: ChannelAutoLoad?,
): AutomaticMediaRequest =
    key(url, networkId, rule) {
        val scope = rememberCoroutineScope()
        remember(scope) { AutomaticMediaRequest(scope.coroutineContext.job, rule) }
    }

/** Routed media never falls back to the platform HTTP stack when this is absent. */
val LocalNetworkMediaHttp = staticCompositionLocalOf<NetworkMediaHttp?> { null }

internal data class RemoteMediaConsent(
    val granted: Boolean = false,
    val grant: () -> Unit = {},
)

internal val LocalLinkMediaConsent = staticCompositionLocalOf { RemoteMediaConsent() }

internal fun ImageRequest.Builder.routedRemoteMediaData(
    url: String,
    networkId: Long?,
    networkAllowed: Boolean,
    retry: Int = 0,
    automatic: AutomaticMediaRequest? = null,
): ImageRequest.Builder {
    networkMediaData(url, networkId, retry)
    if (automatic != null) {
        tag(AutomaticMediaRequest::class.java, automatic)
        // Coil's Compose model comparison ignores tags. Change the model, not the cache key.
        automatic.rule?.let { setParameter("channel-auto-load", it, memoryCacheKey = null) }
    }
    return networkCachePolicy(if (networkAllowed) CachePolicy.ENABLED else CachePolicy.DISABLED)
}
