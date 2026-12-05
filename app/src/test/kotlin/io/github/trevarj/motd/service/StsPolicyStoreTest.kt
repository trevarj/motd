package io.github.trevarj.motd.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StsPolicyStoreTest {
    private val prefs = DataStoreSettingsRepository(ApplicationProvider.getApplicationContext<Context>())
    private var now = 1_000L
    private val store = StsPolicyStore(prefs) { now }

    @Before
    fun clearPolicies() =
        runTest {
            prefs.updateStsPolicies { null }
        }

    @Test
    fun `legacy policy survives concurrent distinct-host updates and keeps its original deadline`() =
        runTest {
            prefs.updateStsPolicies { """[{"host":"Legacy.Example.","port":6697,"until":3000}]""" }
            val secondStore = StsPolicyStore(prefs) { now }
            awaitAll(
                async(Dispatchers.Default) { store.session(StsUpgrade()).advertised("first.example", 7001, 10) },
                async(Dispatchers.Default) { secondStore.session(StsUpgrade()).advertised("second.example", 7002, 10) },
            )
            val lookup = store.session(StsUpgrade())
            assertEquals(7001, lookup.portFor("first.example"))
            assertEquals(7002, lookup.portFor("second.example"))
            assertEquals(6697, lookup.portFor("legacy.EXAMPLE"))
            now = 3_000
            assertNull(lookup.portFor("legacy.example"))
            lookup.advertised("legacy.example", 6699, 6)
            lookup.disconnected()
            assertEquals(6699, secondStore.session(StsUpgrade()).portFor("LEGACY.EXAMPLE."))
        }

    @Test
    fun `long lived verified policy is enforced and cancelled close uses the last duration`() =
        runTest {
            val connection = store.session(StsUpgrade())
            val lookup = store.session(StsUpgrade())
            connection.advertised("irc.example", 6697, 100)
            now = 10_000
            connection.advertised("irc.example", 6697, 5)
            now = 100_000
            assertEquals(6697, lookup.portFor("irc.example"))

            val socket =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        connection.disconnected()
                    }
                }
            socket.cancelAndJoin()
            val persisted = StsPolicyStore(prefs) { now }.session(StsUpgrade())
            now = 104_999
            assertEquals(6697, persisted.portFor("irc.example"))
            now = 105_000
            assertNull(persisted.portFor("irc.example"))
        }

    @Test
    fun `older closes cannot refresh replace or resurrect the current policy`() =
        runTest {
            val old = store.session(StsUpgrade())
            val newer = store.session(StsUpgrade())
            val lookup = store.session(StsUpgrade())
            old.advertised("IRC.example", 6697, 100)
            newer.advertised("irc.example.", 7443, 5)
            now = 2_000
            old.disconnected()
            assertEquals(7443, lookup.portFor("irc.example"))
            newer.disconnected()
            now = 7_000
            assertNull(lookup.portFor("irc.example"))

            old.advertised("irc.example", 6697, 100)
            newer.advertised("irc.example", 7443, 0)
            old.disconnected()
            newer.disconnected()
            assertNull(lookup.portFor("irc.example"))
            assertNull(prefs.stsPolicies())
        }

    @Test
    fun `equivalent overlapping policies stay active until the last close unless deleted`() =
        runTest {
            val first = store.session(StsUpgrade())
            val second = store.session(StsUpgrade())
            val lookup = store.session(StsUpgrade())
            first.advertised("IRC.example", 6697, 5)
            now = 2_000
            second.advertised("irc.example.", 6697, 5)
            now = 3_000
            second.disconnected()
            now = 8_000
            assertEquals(6697, lookup.portFor("irc.example"))
            first.disconnected()
            now = 12_999
            assertEquals(6697, lookup.portFor("irc.example"))
            now = 13_000
            assertNull(lookup.portFor("irc.example"))

            first.advertised("irc.example", 6697, 5)
            second.advertised("irc.example", 6697, 5)
            lookup.advertised("irc.example", 6697, 0)
            assertNull(lookup.portFor("irc.example"))
            first.disconnected()
            second.disconnected()
            assertNull(lookup.portFor("irc.example"))
        }

    @Test
    fun `transient upgrades survive replacement sessions only for their route and host`() =
        runTest {
            val route = StsUpgrade()
            store.session(route).requireUpgrade("irc.example", 6697)
            val replacement = store.session(route)
            assertEquals(6697, replacement.portFor("IRC.example."))
            assertNull(replacement.portFor("other.example"))
            assertNull(store.session(StsUpgrade()).portFor("irc.example"))
            replacement.secured("other.example")
            assertEquals(6697, replacement.portFor("irc.example"))

            val verified = store.session(StsUpgrade())
            verified.advertised("irc.example", 7443, 5)
            assertEquals(7443, replacement.portFor("irc.example"))
            replacement.secured("irc.example")
            verified.advertised("irc.example", 7443, 0)
            assertNull(store.session(route).portFor("irc.example"))
        }

    @Test
    fun `duration saturation cannot downgrade and corrupt data cannot be overwritten`() =
        runTest {
            val connection = store.session(StsUpgrade())
            connection.advertised("irc.example", 6697, Long.MAX_VALUE)
            connection.disconnected()
            now = Long.MAX_VALUE - 1
            assertEquals(6697, connection.portFor("irc.example"))

            val corrupt = "[{not a valid policy}]"
            prefs.updateStsPolicies { corrupt }
            assertTrue(runCatching { connection.portFor("irc.example") }.exceptionOrNull() is SerializationException)
            assertTrue(runCatching { connection.advertised("irc.example", 7443, 3) }.exceptionOrNull() is SerializationException)
            assertEquals(corrupt, prefs.stsPolicies())
        }
}
