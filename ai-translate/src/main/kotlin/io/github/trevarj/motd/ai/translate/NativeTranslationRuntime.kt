package io.github.trevarj.motd.ai.translate

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** Source-built, CPU-only inference for the app's verified Mozilla INT8 packs. */
public object NativeTranslationRuntime {
    private const val MAX_INPUT_BYTES = 4096

    // Keep JNI inference and its thread-local Ruy workspace on one worker. Requests are
    // serialized, and cancelling a running coroutine interrupts this worker's native decode.
    private val worker =
        lazy {
            Executors
                .newSingleThreadExecutor { task -> Thread(task, "motd-translate").apply { isDaemon = true } }
                .asCoroutineDispatcher()
        }
    private val library = lazy { System.loadLibrary("motd_translate") }

    /**
     * [packDirectory] must be an app-verified, immutable direction directory containing
     * `model.bin`, `vocab.spm`, optionally `lex.bin`, and `target-vocab.spm` for split vocabularies.
     * The runtime retains at most one pack. Call [trim] before replacing files in place.
     * Pass one sentence or short prose fragment; segment paragraphs before calling.
     * Input is limited to 4096 UTF-8 bytes; oversized text fails rather than truncating.
     */
    public suspend fun translate(
        packDirectory: File,
        text: String,
    ): String {
        require(text.length <= MAX_INPUT_BYTES) { "Translation input exceeds $MAX_INPUT_BYTES UTF-8 bytes" }
        if (text.isBlank()) return text
        val input = text.encodeToByteArray()
        require(input.size <= MAX_INPUT_BYTES) { "Translation input exceeds $MAX_INPUT_BYTES UTF-8 bytes" }
        return runInterruptible(worker.value) {
            library.value
            nativeTranslate(packDirectory.canonicalPath.encodeToByteArray(), input).decodeToString(throwOnInvalidSequence = true)
        }
    }

    /** Release the cached pack and transient inference workspace after queued requests. */
    public suspend fun trim() {
        if (!worker.isInitialized()) return
        withContext(worker.value) {
            if (library.isInitialized()) nativeTrim()
        }
    }

    private external fun nativeTranslate(
        packDirectory: ByteArray,
        input: ByteArray,
    ): ByteArray

    private external fun nativeTrim()
}
