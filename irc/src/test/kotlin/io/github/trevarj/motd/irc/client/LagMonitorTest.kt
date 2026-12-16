package io.github.trevarj.motd.irc.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LagMonitorTest {
    private fun TestScope.monitor(
        sent: MutableList<String> = mutableListOf(),
        registered: () -> Boolean = { true },
        clock: () -> Long = { testScheduler.currentTime },
        foreground: StateFlow<Boolean>? = null,
    ): Pair<LagMonitor, MutableStateFlow<Long?>> {
        val sink = MutableStateFlow<Long?>(null)
        return LagMonitor(
            scope = backgroundScope,
            sendPing = { payload -> sent += payload },
            isRegistered = registered,
            sink = sink,
            foreground = foreground,
            nowMs = clock,
        ) to sink
    }

    @Test
    fun `periodic probe sends a lag ping and pong records rtt`() =
        runTest {
            val sent = mutableListOf<String>()
            var clock = 0L
            val (monitor, _) = monitor(sent = sent, clock = { clock })
            monitor.start()

            // No probe before the first interval elapses.
            runCurrent()
            assertTrue(sent.isEmpty())

            advanceTimeBy(30_001)
            runCurrent()
            assertEquals(listOf("motd-lag-1"), sent)

            clock = 250L
            assertTrue(monitor.onPong(listOf("motd-lag-1")))
            assertEquals(250L, monitor.lag.value)

            monitor.stop()
        }

    @Test
    fun `initial background and repeated transitions keep deadlines anchored to the last tick`() =
        runTest {
            val foreground = MutableStateFlow(false)
            val sent = mutableListOf<String>()
            val (monitor, _) = monitor(sent = sent, foreground = foreground)
            monitor.start()

            advanceTimeBy(60_000)
            assertTrue(sent.isEmpty())
            runCurrent()
            assertEquals(listOf("motd-lag-1"), sent)

            advanceTimeBy(125)
            foreground.value = true
            runCurrent()
            assertTrue(monitor.onPong(listOf("motd-lag-1")))
            assertEquals(125L, monitor.lag.value)

            advanceTimeBy(9_875)
            foreground.value = false
            advanceTimeBy(10_000)
            foreground.value = true
            advanceTimeBy(9_999)
            foreground.value = false
            advanceTimeBy(30_001)
            assertEquals(listOf("motd-lag-1"), sent)
            runCurrent()
            assertEquals(listOf("motd-lag-1", "motd-lag-2"), sent)
            monitor.stop()
        }

    @Test
    fun `overdue resume sends one probe then waits a full foreground interval`() =
        runTest {
            val foreground = MutableStateFlow(false)
            val sent = mutableListOf<String>()
            val (monitor, _) = monitor(sent = sent, foreground = foreground)
            monitor.start()
            advanceTimeBy(45_000)
            foreground.value = true
            runCurrent()
            assertEquals(listOf("motd-lag-1"), sent)

            repeat(3) {
                foreground.value = false
                runCurrent()
                foreground.value = true
                runCurrent()
            }
            advanceTimeBy(30_000)
            assertEquals(listOf("motd-lag-1"), sent)
            runCurrent()
            assertEquals(listOf("motd-lag-1", "motd-lag-2"), sent)
            monitor.stop()
        }

    @Test
    fun `visibility changes preserve a suspended write and its original tick`() =
        runTest {
            val foreground = MutableStateFlow(true)
            val release = CompletableDeferred<Unit>()
            val sent = mutableListOf<String>()
            val monitor =
                LagMonitor(
                    scope = backgroundScope,
                    sendPing = {
                        release.await()
                        sent += it
                    },
                    isRegistered = { true },
                    sink = MutableStateFlow(null),
                    foreground = foreground,
                    nowMs = { testScheduler.currentTime },
                )
            monitor.start()
            advanceTimeBy(40_000)
            foreground.value = false
            runCurrent()
            release.complete(Unit)
            runCurrent()
            assertEquals(listOf("motd-lag-1"), sent)
            advanceTimeBy(50_000)
            assertEquals(listOf("motd-lag-1"), sent)
            runCurrent()
            assertEquals(listOf("motd-lag-1", "motd-lag-2"), sent)
            monitor.stop()
        }

    @Test
    fun `stop retires pending probes and restart observes current visibility only once`() =
        runTest {
            val foreground = MutableStateFlow(true)
            val sent = mutableListOf<String>()
            val (monitor, _) = monitor(sent = sent, foreground = foreground)
            monitor.start()
            advanceTimeBy(30_000)
            runCurrent()
            monitor.stop()
            foreground.value = false
            advanceTimeBy(60_000)
            runCurrent()
            assertFalse(monitor.onPong(listOf("motd-lag-1")))
            assertEquals(listOf("motd-lag-1"), sent)

            monitor.start()
            advanceTimeBy(60_000)
            assertEquals(listOf("motd-lag-1"), sent)
            runCurrent()
            assertEquals(listOf("motd-lag-1", "motd-lag-2"), sent)
            monitor.stop()
        }

    @Test
    fun `unmatched pong is not consumed and leaves lag unchanged`() =
        runTest {
            val sent = mutableListOf<String>()
            val (monitor, _) = monitor(sent = sent)
            monitor.start()
            advanceTimeBy(30_001)
            runCurrent()
            // A watchdog keepalive PONG (motd-<epoch>) must not match a lag probe.
            assertFalse(monitor.onPong(listOf("motd-1700000000000")))
            assertNull(monitor.lag.value)
            monitor.stop()
        }

    @Test
    fun `pong matches any param position`() =
        runTest {
            val sent = mutableListOf<String>()
            var clock = 0L
            val (monitor, _) = monitor(sent = sent, clock = { clock })
            monitor.start()
            advanceTimeBy(30_001)
            runCurrent()
            clock = 100L
            // Some servers prepend their name: PONG <server> <token>.
            assertTrue(monitor.onPong(listOf("irc.example.org", "motd-lag-1")))
            assertEquals(100L, monitor.lag.value)
            monitor.stop()
        }

    @Test
    fun `probes are skipped until registered`() =
        runTest {
            val sent = mutableListOf<String>()
            var registered = false
            val (monitor, _) = monitor(sent = sent, registered = { registered })
            monitor.start()
            advanceTimeBy(30_001)
            runCurrent()
            assertTrue(sent.isEmpty())

            registered = true
            advanceTimeBy(30_001)
            runCurrent()
            assertEquals(listOf("motd-lag-1"), sent)
            monitor.stop()
        }

    @Test
    fun `reset clears the published reading`() =
        runTest {
            var clock = 0L
            val (monitor, _) = monitor(clock = { clock })
            monitor.start()
            advanceTimeBy(30_001)
            runCurrent()
            clock = 500L
            assertTrue(monitor.onPong(listOf("motd-lag-1")))
            assertEquals(500L, monitor.lag.value)

            monitor.reset()
            assertNull(monitor.lag.value)
            monitor.stop()
        }

    @Test
    fun `implausibly large rtt is discarded`() =
        runTest {
            var clock = 0L
            val (monitor, _) = monitor(clock = { clock })
            monitor.start()
            advanceTimeBy(30_001)
            runCurrent()
            clock = 10 * 60 * 1000L // 10 minutes after send
            assertTrue(monitor.onPong(listOf("motd-lag-1")))
            // Beyond MAX_LAG_MS: the probe is retired but no reading is published.
            assertNull(monitor.lag.value)
            monitor.stop()
        }

    @Test
    fun `start resets a previously published reading`() =
        runTest {
            var clock = 0L
            val (monitor, sink) = monitor(clock = { clock })
            sink.value = 999L
            monitor.start()
            // start() clears the sink so a reused monitor does not surface a stale RTT.
            assertNull(monitor.lag.value)
            monitor.stop()
        }
}
