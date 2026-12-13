package io.github.trevarj.motd.ai.whisper

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.function.Consumer
import java.util.function.IntConsumer
import java.util.function.Predicate

public object TinyAsrRuntime {
    public const val MAX_AUDIO_SECONDS: Int = WhisperRuntime.MAX_AUDIO_SECONDS
    public const val MAX_THREADS: Int = 4

    private const val MODEL_BYTES = 40_461_808L
    private const val MAX_TEXT_LENGTH = 1_048_576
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
                Consumer { piece -> appendPiece(transcript, piece) },
            )
            transcript.toString()
        }

    public fun unload(): Unit = nativeUnload(0L)

    private fun appendPiece(
        transcript: StringBuilder,
        piece: ByteArray,
    ) {
        try {
            for (entry in Json.parseToJsonElement(piece.decodeToString(throwOnInvalidSequence = true)).jsonArray) {
                val word = entry.jsonObject
                val text = requireNotNull(word["text"]).jsonPrimitive
                require(text.isString)
                if (text.content.isEmpty()) continue
                if (transcript.isNotEmpty() && word["join"]?.jsonPrimitive?.boolean != true) {
                    transcript.append(' ')
                }
                if (text.content.length > MAX_TEXT_LENGTH - transcript.length) {
                    throw WhisperTranscriptionException("TinyASR transcript exceeds limit")
                }
                transcript.append(text.content)
            }
        } catch (_: IllegalArgumentException) {
            throw WhisperTranscriptionException("TinyASR returned invalid transcript JSON")
        } catch (_: CharacterCodingException) {
            throw WhisperTranscriptionException("TinyASR returned invalid transcript UTF-8")
        }
    }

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

    private external fun nativeUnload(owner: Long)
}
