package io.github.trevarj.motd.audio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DictationPcmCaptureTest {
    @Test
    fun `stop completes buffered PCM in order without overwriting full packets or padding the tail`() =
        runTest {
            coroutineScope {
                val stop = CompletableDeferred<Unit>()
                val stopped = CompletableDeferred<Unit>()
                val capture =
                    PcmCaptureSession(this, capacity = 3, capture = { send ->
                        var read = 0
                        readPackets(stop, send) { packet, _ ->
                            when (read++) {
                                0 -> {
                                    packet.fill(11)
                                    packet.size
                                }

                                1 -> {
                                    packet.fill(22)
                                    packet.size
                                }

                                else -> {
                                    packet[0] = 33
                                    packet[1] = 44
                                    stop.complete(Unit)
                                    2
                                }
                            }
                        }
                        stopped.complete(Unit)
                    })
                stopped.await()
                val recorded = capture.chunks.toList()
                assertEquals(3, recorded.size)
                assertArrayEquals(ShortArray(1_600) { 11 }, recorded[0])
                assertArrayEquals(ShortArray(1_600) { 22 }, recorded[1])
                assertArrayEquals(shortArrayOf(33, 44), recorded[2])
            }
        }

    @Test
    fun `backpressure beyond capacity aborts capture instead of dropping samples or blocking the mic`() =
        runTest {
            val released = CompletableDeferred<Unit>()
            val failure =
                runCatching {
                    coroutineScope {
                        PcmCaptureSession(this, capacity = 1, capture = { send ->
                            try {
                                send(shortArrayOf(1))
                                send(shortArrayOf(2))
                                // A dropping queue would report the second send as successful.
                                error("Overloaded input was accepted")
                            } finally {
                                released.complete(Unit)
                            }
                        })
                        awaitCancellation()
                    }
                }.exceptionOrNull()
            assertTrue(failure is IOException)
            assertTrue(released.isCompleted)
        }
}
