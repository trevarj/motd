package io.github.trevarj.motd.push

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.PrefKeys
import io.github.trevarj.motd.data.prefs.settingsDataStore
import io.github.trevarj.motd.service.DeliveryMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PushPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun withCleanPushSettings(test: suspend (DataStoreSettingsRepository) -> Unit) =
        runTest {
            val store = context.settingsDataStore
            val keys = listOf(PrefKeys.DELIVERY_MODE, PrefKeys.PUSH_ENDPOINTS, PrefKeys.EMBEDDED_INSTANCES)
            val original = store.data.first()
            try {
                store.edit { prefs -> keys.forEach { prefs.remove(it) } }
                test(DataStoreSettingsRepository(context))
            } finally {
                store.edit { prefs ->
                    for (key in keys) {
                        val value = original[key]
                        if (value == null) prefs.remove(key) else prefs[key] = value
                    }
                }
            }
        }

    @Test
    fun automaticSelectionIsOneTimeAndNeverOverwritesAnExplicitOrImportedMode() =
        withCleanPushSettings { settings ->
            assertTrue(settings.enablePushIfUnset())
            assertEquals(DeliveryMode.UNIFIED_PUSH, settings.settings.first().deliveryMode)
            for (choice in DeliveryMode.entries) {
                settings.setDeliveryMode(choice)
                val reopened = DataStoreSettingsRepository(context)
                assertFalse(reopened.enablePushIfUnset())
                assertEquals(choice, reopened.settings.first().deliveryMode)
            }
        }

    @Test
    fun staleAcksAndRegistrationProbesCannotProtectARotatedOrFailedEndpoint() =
        runTest {
            val health = DataStorePushHealthStore(context)
            val old = "https://fcm.googleapis.com/fcm/send/first"
            val current = "https://fcm.googleapis.com/fcm/send/second"
            val id = (health.snapshot().keys.maxOrNull() ?: 0L) + 1
            try {
                health.endpointReceived(id, old)
                health.verifying(id)
                health.registered(id, old)
                health.probeDelivered(id)
                assertTrue(health.snapshot().getValue(id).protects(old))
                health.endpointReceived(id, current)
                health.verifying(id)
                health.registered(id, old)
                assertFalse(health.snapshot().getValue(id).protects(current))
                health.failed(id, "DISTRIBUTOR_UNAVAILABLE")
                health.registered(id, current)
                health.probeDelivered(id)
                assertFalse(DataStorePushHealthStore(context).snapshot().getValue(id).protects(current))
            } finally {
                health.clear(id)
            }
        }

    @Test
    fun existingExternalSubscriptionsAreNotAdoptedAsEmbeddedInstances() =
        withCleanPushSettings { settings ->
            settings.setEndpointFor(7, "https://push.example/legacy")
            assertFalse(settings.enablePushIfUnset())
            val instance = embeddedInstance(3, "bouncer-one")
            settings.setEmbeddedInstance(3, instance)
            val reopened = DataStoreSettingsRepository(context)
            assertEquals(instance, reopened.instanceFor(3))
            assertEquals("7", reopened.instanceFor(7))
            reopened.setEmbeddedInstance(3, null)
            assertEquals("3", reopened.instanceFor(3))
            assertEquals(mapOf(7L to "https://push.example/legacy"), reopened.endpoints())
        }
}
