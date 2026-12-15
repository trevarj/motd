package io.github.trevarj.motd.ai.nemotron

import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.ai.whisper.WhisperAudioException
import io.github.trevarj.motd.ai.whisper.WhisperCorruptModelException
import io.github.trevarj.motd.ai.whisper.WhisperInvalidRequestException
import io.github.trevarj.motd.ai.whisper.WhisperModelOpenException
import io.github.trevarj.motd.ai.whisper.WhisperNoModelLoadedException
import io.github.trevarj.motd.ai.whisper.WhisperRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.function.BooleanSupplier
import kotlin.coroutines.CoroutineContext

// NVIDIA 24b151a: transcription-ready and broad-coverage locales only. The
// other eight tokenizer tags require fine-tuning. These are case-sensitive.
public val nemotronLocales: Set<String> =
    setOf(
        "en-US",
        "en-GB",
        "es-US",
        "es-ES",
        "fr-FR",
        "fr-CA",
        "it-IT",
        "pt-BR",
        "pt-PT",
        "nl-NL",
        "de-DE",
        "tr-TR",
        "ru-RU",
        "ar-AR",
        "hi-IN",
        "ja-JP",
        "ko-KR",
        "vi-VN",
        "uk-UA",
        "pl-PL",
        "sv-SE",
        "cs-CZ",
        "nb-NO",
        "da-DK",
        "bg-BG",
        "fi-FI",
        "hr-HR",
        "sk-SK",
        "zh-CN",
        "hu-HU",
        "ro-RO",
        "et-EE",
    )

/** A single authenticated resident model. Each dictation owns a fresh cache-aware session. */
public object NemotronRuntime {
    public const val MAX_THREADS: Int = 4
    public const val MAX_AUDIO_SECONDS: Int = WhisperRuntime.MAX_AUDIO_SECONDS

    private val ownership = Mutex()
    private var model = 0L

    init {
        System.loadLibrary("motd_nemotron")
    }

    public suspend fun load(file: File) {
        ownership.withLock {
            check(model == 0L)
            var loaded = 0L
            try {
                withContext(Dispatchers.IO) {
                    authenticate(file, coroutineContext)
                    ensureActive()
                    loaded = nativeLoad(file.absolutePath)
                }
                model = loaded
            } finally {
                // Cancellation can win the dispatch back after nativeLoad succeeds.
                if (loaded != 0L && model == 0L) withContext(NonCancellable + Dispatchers.IO) { nativeUnload(loaded) }
            }
        }
    }

    private fun authenticate(
        file: File,
        context: CoroutineContext,
    ) {
        if (file.length() != BuildConfig.NEMOTRON_MODEL_BYTES) throw WhisperCorruptModelException("Invalid dictation model size")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    context.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
        } catch (_: IOException) {
            throw WhisperModelOpenException("Could not read dictation model")
        }
        if (digest.digest().toHexString() != BuildConfig.NEMOTRON_MODEL_SHA256) throw WhisperCorruptModelException("Invalid dictation model checksum")
    }

    /** Mono signed PCM16 at 16 kHz. Only normal completion flushes pending right context. */
    public suspend fun dictate(
        chunks: Flow<ShortArray>,
        cpuThreads: Int,
        language: String,
        onUpdate: (DictationUpdate) -> Unit,
    ): String =
        withContext(Dispatchers.IO) {
            ownership.withLock {
                if (model == 0L) throw WhisperNoModelLoadedException("No dictation model loaded")
                if (cpuThreads !in 1..MAX_THREADS || (language != "auto" && language !in nemotronLocales)) {
                    throw WhisperInvalidRequestException("Unsupported dictation settings")
                }
                val active = BooleanSupplier { isActive }
                val transcript = NemotronTranscript()
                val session = nativeStart(model, cpuThreads, language)
                try {
                    var samples = 0
                    chunks.collect { chunk ->
                        ensureActive()
                        if (chunk.isEmpty()) return@collect
                        if (chunk.size > MAX_AUDIO_SECONDS * WhisperRuntime.SAMPLE_RATE - samples) throw WhisperAudioException("Dictation exceeds audio limit")
                        samples += chunk.size
                        val packet = nativeAdvance(session, chunk, active)
                        ensureActive()
                        transcript.accept(packet)?.let(onUpdate)
                    }
                    ensureActive()
                    if (samples > 0) {
                        val packet = nativeAdvance(session, null, active)
                        ensureActive()
                        transcript.accept(packet, final = true)?.let(onUpdate)
                    }
                    transcript.committed
                } finally {
                    nativeClose(session)
                }
            }
        }

    public fun unload() {
        // Coordinator joins the native worker (including nativeClose) before unloading.
        check(ownership.tryLock())
        try {
            if (model != 0L) nativeUnload(model)
            model = 0L
        } finally {
            ownership.unlock()
        }
    }

    private external fun nativeLoad(path: String): Long

    private external fun nativeStart(
        model: Long,
        threads: Int,
        language: String,
    ): Long

    private external fun nativeAdvance(
        session: Long,
        packet: ShortArray?,
        active: BooleanSupplier,
    ): ByteArray?

    private external fun nativeClose(session: Long)

    private external fun nativeUnload(model: Long)
}
