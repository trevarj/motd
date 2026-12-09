package io.github.trevarj.motd.call

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CallPrefsTest {
    @Test
    fun providerBasesPersistAndInvalidWritesDoNotReplaceThem() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val prefs = CallPrefs(context)

            prefs.setProviderBase(CallProvider.ELEMENT_CALL, " https://chat.example ")

            val reloaded = CallPrefs(context)
            assertEquals(mapOf(CallProvider.ELEMENT_CALL to "https://chat.example"), reloaded.providerBases.first())
            assertTrue(runCatching { prefs.setProviderBase(CallProvider.ELEMENT_CALL, "https://chat.example/?token=secret") }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { prefs.setProviderBase(CallProvider.LIVEKIT, "wss://sdk.example") }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(mapOf(CallProvider.ELEMENT_CALL to "https://chat.example"), reloaded.providerBases.first())

            prefs.setProviderBase(CallProvider.ELEMENT_CALL, null)
            assertEquals(emptyMap<CallProvider, String>(), reloaded.providerBases.first())
        }

    @Test
    fun voiceInvitesAreOffByDefaultAndBothToggleStatesPersist() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val prefs = CallPrefs(context)
            assertFalse(prefs.enabled.first())

            prefs.setEnabled(true)
            assertTrue(CallPrefs(context).enabled.first())

            prefs.setEnabled(false)
            assertFalse(CallPrefs(context).enabled.first())
        }
}
