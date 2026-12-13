package io.github.trevarj.motd.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.trevarj.motd.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

private const val SAMPLE_RATE = 16_000
private const val PACKET_SAMPLES = 1_600
private const val READ_POLL_MS = 10L

// Up to 30 seconds (~0.96 MB) to cover a cold load, or fail instead of skipping speech.
private const val BUFFERED_PACKETS = 300

internal class PcmCaptureSession(
    scope: CoroutineScope,
    capture: suspend (emit: (ShortArray) -> Unit) -> Unit,
    capacity: Int = BUFFERED_PACKETS,
) {
    private val packets = Channel<ShortArray>(capacity)
    val chunks = packets.consumeAsFlow()

    private val producer =
        scope.launch {
            try {
                capture { packet ->
                    val sent = packets.trySend(packet)
                    if (sent.isFailure) throw sent.exceptionOrNull() ?: IOException("Microphone input exceeded the dictation buffer")
                }
            } finally {
                packets.close()
            }
        }

    suspend fun cancelAndJoin() {
        withContext(NonCancellable) {
            producer.cancelAndJoin()
            packets.cancel()
        }
    }
}

class DictationPcmCapture
    @Inject
    constructor(
        private val microphone: MicrophoneArbiter,
        private val activityTracker: AudioActivityTracker,
        @IoDispatcher private val io: CoroutineDispatcher,
    ) {
        // Chat requests RECORD_AUDIO before starting. Revocation is also handled by AudioRecord.
        @SuppressLint("MissingPermission")
        internal suspend fun capture(
            stop: Deferred<Unit>,
            emit: (ShortArray) -> Unit,
            onStarted: () -> Unit,
        ) = withContext(io) {
            if (stop.isCompleted) return@withContext
            val lease = microphone.tryAcquire() ?: throw IOException("Microphone is already in use")
            lease.use {
                activityTracker.setDictationRecording(true)
                try {
                    val minimumBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    if (minimumBytes <= 0) throw IOException("16 kHz microphone capture is unavailable")
                    val recorder =
                        AudioRecord(
                            MediaRecorder.AudioSource.VOICE_RECOGNITION,
                            SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            maxOf(minimumBytes, PACKET_SAMPLES * Short.SIZE_BYTES * 2),
                        )
                    try {
                        if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IOException("Microphone could not be initialized")
                        currentCoroutineContext().ensureActive()
                        if (stop.isCompleted) return@withContext
                        recorder.startRecording()
                        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("Microphone could not start")
                        try {
                            onStarted()
                            readPackets(stop, emit) { packet, offset ->
                                recorder.read(packet, offset, packet.size - offset, AudioRecord.READ_NON_BLOCKING)
                            }
                        } finally {
                            recorder.stop()
                        }
                    } finally {
                        recorder.release()
                    }
                } finally {
                    activityTracker.setDictationRecording(false)
                }
            }
        }
    }

internal suspend fun readPackets(
    stop: Deferred<Unit>,
    emit: (ShortArray) -> Unit,
    read: (ShortArray, Int) -> Int,
) {
    val context = currentCoroutineContext()
    var packet = ShortArray(PACKET_SAMPLES)
    var offset = 0
    while (!stop.isCompleted) {
        context.ensureActive()
        val count = read(packet, offset)
        if (count < 0) throw IOException("Microphone read failed ($count)")
        if (count == 0) {
            delay(READ_POLL_MS)
        } else {
            offset += count
            if (offset == packet.size) {
                emit(packet)
                packet = ShortArray(PACKET_SAMPLES)
                offset = 0
            }
        }
    }
    context.ensureActive()
    if (offset != 0) emit(packet.copyOf(offset))
}
