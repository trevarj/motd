package io.github.trevarj.motd.service

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReadMarkerSessionTest {
    private class Session(
        val scheduler: TestCoroutineScheduler,
    ) {
        val events = MutableSharedFlow<IrcEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        var mapping: IrcCaseMapping = IrcCaseMapping.Rfc1459
        var current = true
        var normalizations = 0

        suspend fun run(
            markers: List<BufferReadMarker>,
            send: suspend (String, Long?) -> Unit,
        ) = collectReadMarkerFloors(
            markers = markers,
            events = events,
            caseMapping = { mapping },
            ownsConnection = { current },
            timeoutMs = 5_000,
            markRead = { target, timestamp -> send(target, timestamp) },
            fetchReadMarker = { target -> send(target, null) },
            nowMs = { scheduler.currentTime },
            normalize = { mapping, target ->
                normalizations++
                mapping.normalize(target)
            },
        )
    }

    @Test
    fun `ordered SET and GET catch immediate replies and ignore unsolicited future and duplicate replies`() =
        runTest {
            val session = Session(testScheduler)
            val markers = listOf(BufferReadMarker(1, "#motd", 123), BufferReadMarker(2, "Alice", null))
            val sent = mutableListOf<Pair<String, Long?>>()
            val floors =
                session.run(markers) { target, timestamp ->
                    sent.add(target to timestamp)
                    if (target == "#motd") {
                        session.events.emit(IrcEvent.ReadMarker("other", 1))
                        session.events.emit(IrcEvent.ReadMarker("alice", 2))
                        session.events.emit(IrcEvent.ReadMarker("#MOTD", 200))
                        session.events.emit(IrcEvent.ReadMarker("#motd", 300))
                    } else {
                        session.events.emit(IrcEvent.ReadMarker("alice", 400))
                    }
                }

            assertEquals(listOf("#motd" to 123L, "Alice" to null), sent)
            assertEquals(mapOf(1L to 200L, 2L to 400L), floors)
            assertEquals(0L, testScheduler.currentTime)
            assertEquals(0, session.events.subscriptionCount.value)
        }

    @Test
    fun `an unset reply settles without a floor or waiting for the deadline`() =
        runTest {
            val session = Session(testScheduler)
            val floors =
                session.run(listOf(BufferReadMarker(1, "alice", null))) { target, _ ->
                    session.events.emit(IrcEvent.ReadMarker(target, null))
                    session.events.emit(IrcEvent.ReadMarker(target, 100))
                }

            assertTrue(floors.isEmpty())
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun `256 reversed replies need one subscription and linear normalization without serial reply waits`() =
        runTest {
            val session = Session(testScheduler)
            val subscriptions = mutableListOf<Int>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                session.events.subscriptionCount.collect { subscriptions.add(it) }
            }
            val markers = (1L..256L).map { BufferReadMarker(it, "#room$it", null) }
            val floors =
                session.run(markers) { target, _ ->
                    if (target == markers.last().target) {
                        for (marker in markers.asReversed()) {
                            session.events.emit(IrcEvent.ReadMarker(marker.target, marker.bufferId + 100))
                        }
                    }
                }
            runCurrent()

            assertEquals(markers.associate { it.bufferId to it.bufferId + 100 }, floors)
            assertEquals(listOf(0, 1, 0), subscriptions)
            assertTrue(session.normalizations in markers.size..(2 * markers.size))
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun `RFC1459 collisions settle every armed spelling but not a later request for the same key`() =
        runTest {
            val session = Session(testScheduler)
            val markers =
                listOf(
                    BufferReadMarker(1, "#[A]", null),
                    BufferReadMarker(2, "#{a}", null),
                    BufferReadMarker(3, "#[a]", null),
                )
            val floors =
                session.run(markers) { target, _ ->
                    if (target == "#{a}") session.events.emit(IrcEvent.ReadMarker("#{A}", 10))
                    if (target == "#[a]") session.events.emit(IrcEvent.ReadMarker("#{A}", 20))
                }

            assertEquals(mapOf(1L to 10L, 2L to 10L, 3L to 20L), floors)
        }

    @Test
    fun `a changed case mapping splits already armed targets and never rearms answered targets`() =
        runTest {
            val session = Session(testScheduler)
            val markers = listOf(BufferReadMarker(1, "#[A]", null), BufferReadMarker(2, "#{A}", null))
            val floors =
                session.run(markers) { target, _ ->
                    if (target == "#{A}") {
                        session.mapping = IrcCaseMapping.Ascii
                        session.events.emit(IrcEvent.ReadMarker("#{a}", 10))
                        session.mapping = IrcCaseMapping.Rfc1459
                        session.events.emit(IrcEvent.ReadMarker("#{a}", 20))
                    }
                }

            assertEquals(mapOf(1L to 20L, 2L to 10L), floors)
        }

    @Test
    fun `a failed send discards its raced reply without losing a sibling or blocking later writes`() =
        runTest {
            val session = Session(testScheduler)
            val markers =
                listOf(
                    BufferReadMarker(1, "#[a]", null),
                    BufferReadMarker(2, "#{a}", 5),
                    BufferReadMarker(3, "other", null),
                )
            val floors =
                session.run(markers) { target, _ ->
                    if (target == "#{a}") {
                        session.events.emit(IrcEvent.ReadMarker(target, 10))
                        throw java.io.IOException("write failed")
                    }
                    if (target == "other") session.events.emit(IrcEvent.ReadMarker(target, 20))
                }

            assertEquals(mapOf(1L to 10L, 3L to 20L), floors)
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun `each deadline starts at its write and expired replies are ignored while later writes proceed`() =
        runTest {
            val session = Session(testScheduler)
            val markers =
                listOf(
                    BufferReadMarker(1, "#[a]", null),
                    BufferReadMarker(2, "#{a}", null),
                    BufferReadMarker(3, "missing", null),
                )
            val sentAt = mutableListOf<Long>()
            val floors =
                session.run(markers) { target, _ ->
                    sentAt.add(testScheduler.currentTime)
                    if (target == "#[a]") delay(4_000)
                    if (target == "#{a}") {
                        delay(1_000)
                        session.events.emit(IrcEvent.ReadMarker(target, 20))
                    }
                    if (target == "missing") delay(2_000)
                }

            assertEquals(listOf(0L, 4_000L, 5_000L), sentAt)
            assertEquals(mapOf(2L to 20L), floors)
            assertEquals(10_000L, testScheduler.currentTime)
            assertEquals(0, session.events.subscriptionCount.value)
        }

    @Test
    fun `a reply after writes wakes settlement without waiting for the unanswered deadline`() =
        runTest {
            val session = Session(testScheduler)
            val pass =
                async {
                    session.run(listOf(BufferReadMarker(1, "one", null), BufferReadMarker(2, "two", null))) { target, _ ->
                        if (target == "two") session.events.emit(IrcEvent.ReadMarker(target, 20))
                    }
                }
            runCurrent()
            assertTrue(pass.isActive)
            session.events.emit(IrcEvent.ReadMarker("one", 10))

            assertEquals(mapOf(1L to 10L, 2L to 20L), pass.await())
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun `a superseded client stops sending and cannot publish floors`() =
        runTest {
            val session = Session(testScheduler)
            val sent = mutableListOf<String>()
            val floors =
                session.run(listOf(BufferReadMarker(1, "one", null), BufferReadMarker(2, "two", null))) { target, _ ->
                    sent.add(target)
                    session.events.emit(IrcEvent.ReadMarker(target, 100))
                    session.current = false
                }

            assertEquals(listOf("one"), sent)
            assertTrue(floors.isEmpty())
            assertEquals(0, session.events.subscriptionCount.value)
        }

    @Test
    fun `send cancellation propagates and unsubscribes before the next write`() =
        runTest {
            val session = Session(testScheduler)
            val sent = mutableListOf<String>()
            val failure =
                runCatching {
                    session.run(listOf(BufferReadMarker(1, "one", null), BufferReadMarker(2, "two", null))) { target, _ ->
                        sent.add(target)
                        throw CancellationException("connection closed")
                    }
                }.exceptionOrNull()

            assertTrue(failure is CancellationException)
            assertEquals(listOf("one"), sent)
            assertEquals(0, session.events.subscriptionCount.value)
        }

    @Test
    fun `ending Ready cancels the subscription during an in-flight write or response wait`() =
        runTest {
            for (inFlight in listOf(true, false)) {
                val session = Session(testScheduler)
                val pass =
                    async {
                        session.run(listOf(BufferReadMarker(1, "one", null))) { _, _ ->
                            if (inFlight) awaitCancellation()
                        }
                    }
                runCurrent()
                assertEquals(1, session.events.subscriptionCount.value)
                pass.cancelAndJoin()
                assertEquals(0, session.events.subscriptionCount.value)
                assertEquals(0L, testScheduler.currentTime)
            }
        }
}
