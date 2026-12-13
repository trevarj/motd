package io.github.trevarj.motd.ai.whisper

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.function.Consumer
import java.util.function.IntConsumer
import java.util.function.Predicate

public object TinyAsrRuntime {
    public const val MAX_AUDIO_SECONDS: Int = WhisperRuntime.MAX_AUDIO_SECONDS
    public const val MAX_THREADS: Int = 4

    private const val MODEL_BYTES = 40_461_808L
    private val modelMagic = "TZF3".encodeToByteArray()
    private val modelSha256 = "226f266c092be2a3eb6ec049807e1fe92a3f39dc49fd6d1c6eb101773405892f".hexToByteArray()

    init {
        System.loadLibrary("motd_whisper")
    }

    /** Fast format probe; [load] verifies the pinned SHA-256 before parsing. */
    public suspend fun isModel(file: File): Boolean =
        withContext(Dispatchers.IO) {
            try {
                file.isFile && file.length() == MODEL_BYTES &&
                    file.inputStream().use { input -> modelMagic.all { input.read() == it.toInt() } }
            } catch (_: IOException) {
                false
            }
        }

    public suspend fun load(file: File) {
        var owner = 0L
        try {
            WhisperRuntime.nativeRequest { requestId ->
                owner = requestId
                nativeLoad(
                    requestId,
                    file.absolutePath.toByteArray(Charsets.UTF_8),
                    Predicate { model ->
                        val digest = MessageDigest.getInstance("SHA-256")
                        digest.update(model)
                        digest.digest().contentEquals(modelSha256)
                    },
                )
            }
        } catch (cancelled: CancellationException) {
            // Cancellation can win after nativeLoad publishes its model but before dispatch returns.
            if (owner != 0L) {
                try {
                    withContext(NonCancellable + Dispatchers.IO) { nativeUnload(owner) }
                } catch (cleanupFailure: Throwable) {
                    cancelled.addSuppressed(cleanupFailure)
                }
            }
            throw cancelled
        }
    }

    /** Transcribes mono 16 kHz PCM16 WAV in English using the native file-mode VAD. */
    public suspend fun transcribe(
        pcmWav: File,
        cpuThreads: Int,
        onProgress: (Int) -> Unit,
    ): String =
        WhisperRuntime.nativeRequest { requestId ->
            val transcript = StringBuilder()
            nativeTranscribe(
                requestId,
                pcmWav.absolutePath.toByteArray(Charsets.UTF_8),
                cpuThreads,
                IntConsumer(onProgress),
                Consumer { piece -> parseTinyAsrJson(piece) { transcript.appendTinyAsrWords(it) } },
            )
            transcript.toString()
        }

    /**
     * Recognizes English from mono 16 kHz PCM16 using the loaded model. Nonempty chunks must contain
     * at most 5,120 samples (320 ms). Normal flow completion finalizes the text; cancellation aborts.
     * [onUpdate] runs on the inference dispatcher and reports changes to the current transcript.
     */
    public suspend fun dictate(
        chunks: Flow<ShortArray>,
        cpuThreads: Int,
        onUpdate: (TinyAsrDictationUpdate) -> Unit,
    ): String =
        withContext(Dispatchers.IO) {
            val transcript = TinyAsrDictationTranscript()
            var owner = 0L
            try {
                WhisperRuntime.nativeRequest { requestId ->
                    owner = requestId
                    nativeStartDictation(requestId, cpuThreads)
                }
                chunks.collect { chunk ->
                    ensureActive()
                    if (chunk.isNotEmpty()) {
                        val events = nativePushDictation(owner, chunk)
                        ensureActive()
                        transcript.accept(events)?.let { update ->
                            ensureActive()
                            onUpdate(update)
                        }
                    }
                }
                ensureActive()
                val events = nativeFinishDictation(owner)
                ensureActive()
                transcript.accept(events, finishing = true)?.let { update ->
                    ensureActive()
                    onUpdate(update)
                }
                transcript.committed
            } finally {
                if (owner != 0L) nativeCloseDictation(owner)
            }
        }

    public fun unload(): Unit = nativeUnload(0L)

    private external fun nativeLoad(
        requestId: Long,
        modelPath: ByteArray,
        verify: Predicate<ByteBuffer>,
    )

    private external fun nativeTranscribe(
        requestId: Long,
        wavPath: ByteArray,
        threads: Int,
        progress: IntConsumer,
        piece: Consumer<ByteArray>,
    )

    private external fun nativeStartDictation(
        requestId: Long,
        threads: Int,
    )

    private external fun nativePushDictation(
        owner: Long,
        chunk: ShortArray,
    ): ByteArray?

    private external fun nativeFinishDictation(owner: Long): ByteArray?

    private external fun nativeCloseDictation(owner: Long)

    private external fun nativeUnload(owner: Long)
}
