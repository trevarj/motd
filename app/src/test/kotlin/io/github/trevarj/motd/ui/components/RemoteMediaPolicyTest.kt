package io.github.trevarj.motd.ui.components

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.ContentPreviewConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class RemoteMediaPolicyTest {
    @Test
    fun automatic_policy_matrix_fails_closed_when_unavailable() {
        val both = ContentPreviewConfig()
        val neither = ContentPreviewConfig(autoLoadOnUnmetered = false, autoLoadOnMetered = false)
        val unmeteredOnly = ContentPreviewConfig(autoLoadOnMetered = false)
        val meteredOnly = ContentPreviewConfig(autoLoadOnUnmetered = false)

        assertTrue(automaticRemoteMediaAllowed(RemoteMediaNetwork.UNMETERED, both))
        assertTrue(automaticRemoteMediaAllowed(RemoteMediaNetwork.METERED, both))
        assertFalse(automaticRemoteMediaAllowed(RemoteMediaNetwork.UNAVAILABLE, both))
        assertFalse(automaticRemoteMediaAllowed(RemoteMediaNetwork.UNMETERED, neither))
        assertFalse(automaticRemoteMediaAllowed(RemoteMediaNetwork.METERED, neither))
        assertTrue(automaticRemoteMediaAllowed(RemoteMediaNetwork.UNMETERED, unmeteredOnly))
        assertFalse(automaticRemoteMediaAllowed(RemoteMediaNetwork.METERED, unmeteredOnly))
        assertFalse(automaticRemoteMediaAllowed(RemoteMediaNetwork.UNMETERED, meteredOnly))
        assertTrue(automaticRemoteMediaAllowed(RemoteMediaNetwork.METERED, meteredOnly))
    }

    @Test
    fun roaming_and_unvalidated_internet_block_both_classes_but_data_saver_only_restricts_metered() {
        for (unmetered in listOf(false, true)) {
            assertEquals(
                RemoteMediaNetwork.UNAVAILABLE,
                classifyRemoteMediaNetwork(validatedInternet = false, unmetered = unmetered, roaming = false, dataRestricted = false),
            )
            assertEquals(
                RemoteMediaNetwork.UNAVAILABLE,
                classifyRemoteMediaNetwork(validatedInternet = true, unmetered = unmetered, roaming = true, dataRestricted = false),
            )
            assertEquals(
                if (unmetered) RemoteMediaNetwork.UNMETERED else RemoteMediaNetwork.UNAVAILABLE,
                classifyRemoteMediaNetwork(validatedInternet = true, unmetered = unmetered, roaming = false, dataRestricted = true),
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [26])
    @Test
    fun oreoUsesTheSelectedNetworkInfoAndDoesNotAssumeAnUnknownNetworkIsAtHome() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Application>()
            // Robolectric doesn't grant the merged AndroidX signature permission used before API 33.
            shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val platform = shadowOf(manager)
            val existing = platform.networkCallbacks.toSet()
            val states = mutableListOf<RemoteMediaNetwork>()
            val observer = RemoteMediaNetworkMonitor(context).network.onEach { states.add(it) }.launchIn(backgroundScope)
            runCurrent()
            val callback = (platform.networkCallbacks - existing).single()
            val selected = requireNotNull(manager.activeNetwork)
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            callback.onAvailable(selected)
            callback.onCapabilitiesChanged(selected, caps)
            runCurrent()
            assertEquals(RemoteMediaNetwork.METERED, states.last())

            val unknown = ShadowNetwork.newInstance(53)
            callback.onAvailable(unknown)
            callback.onCapabilitiesChanged(unknown, caps)
            runCurrent()
            assertEquals(RemoteMediaNetwork.UNAVAILABLE, states.last())
            observer.cancelAndJoin()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [34])
    @Test
    fun defaultNetworkTracksDataSaverExemptionRoamingAndLossWithoutReusingOldCapabilities() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val platform = shadowOf(manager)
            val existing = platform.networkCallbacks.toSet()
            val states = mutableListOf<RemoteMediaNetwork>()
            val observer = RemoteMediaNetworkMonitor(context).network.onEach { states.add(it) }.launchIn(backgroundScope)
            runCurrent()
            val callback = (platform.networkCallbacks - existing).single()
            val first = ShadowNetwork.newInstance(51)
            val second = ShadowNetwork.newInstance(52)
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)

            fun expect(network: RemoteMediaNetwork) {
                runCurrent()
                assertEquals(network, states.last())
            }

            fun dataSaver(status: Int) {
                platform.setRestrictBackgroundStatus(status)
                context.sendBroadcast(Intent(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED))
                shadowOf(Looper.getMainLooper()).idle()
            }

            callback.onAvailable(first)
            callback.onCapabilitiesChanged(first, caps)
            callback.onBlockedStatusChanged(first, false)
            expect(RemoteMediaNetwork.METERED)
            dataSaver(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
            expect(RemoteMediaNetwork.UNAVAILABLE)
            dataSaver(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED)
            expect(RemoteMediaNetwork.METERED)
            callback.onAvailable(second)
            callback.onBlockedStatusChanged(second, false)
            callback.onCapabilitiesChanged(first, caps)
            expect(RemoteMediaNetwork.UNAVAILABLE)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            callback.onCapabilitiesChanged(second, caps)
            callback.onLost(first)
            expect(RemoteMediaNetwork.UNMETERED)
            shadowOf(caps).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
            callback.onCapabilitiesChanged(second, caps)
            expect(RemoteMediaNetwork.UNAVAILABLE)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
            callback.onCapabilitiesChanged(second, caps)
            expect(RemoteMediaNetwork.UNMETERED)
            callback.onLost(second)
            expect(RemoteMediaNetwork.UNAVAILABLE)
            observer.cancelAndJoin()
            assertFalse(callback in platform.networkCallbacks)
        }
}
