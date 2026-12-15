package io.github.trevarj.motd.ai

import io.github.trevarj.motd.ai.nemotron.NemotronRuntime
import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.ai.whisper.TinyAsrRuntime
import io.github.trevarj.motd.ai.whisper.TranscriptionRequest
import io.github.trevarj.motd.ai.whisper.WhisperAudioException
import io.github.trevarj.motd.ai.whisper.WhisperCorruptModelException
import io.github.trevarj.motd.ai.whisper.WhisperException
import io.github.trevarj.motd.ai.whisper.WhisperInvalidRequestException
import io.github.trevarj.motd.ai.whisper.WhisperModelMagicException
import io.github.trevarj.motd.ai.whisper.WhisperModelOpenException
import io.github.trevarj.motd.ai.whisper.WhisperNativeException
import io.github.trevarj.motd.ai.whisper.WhisperNoModelLoadedException
import io.github.trevarj.motd.ai.whisper.WhisperOutOfMemoryException
import io.github.trevarj.motd.ai.whisper.WhisperRuntime
import io.github.trevarj.motd.ai.whisper.WhisperTranscriptionException
import io.github.trevarj.motd.ai.whisper.WhisperTruncatedModelException
import io.github.trevarj.motd.ai.whisper.WhisperUnsupportedModelException
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.concurrent.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

data class AiTranscriptionRequest(
    val settings: TranscriptionSettings,
)

enum class AiRuntimeFailure {
    MODEL_OPEN,
    INVALID_FORMAT,
    TRUNCATED_MODEL,
    CORRUPT_MODEL,
    UNSUPPORTED_ARCHITECTURE,
    UNSUPPORTED_TEMPLATE,
    INPUT_TOO_LONG,
    INVALID_OUTPUT,
    NO_TEXT,
    INVALID_REQUEST,
    OUT_OF_MEMORY,
    INVALID_AUDIO,
    NO_MODEL_LOADED,
    INFERENCE,
    NATIVE,
}

class AiRuntimeException(
    val failure: AiRuntimeFailure,
    cause: Throwable? = null,
) : RuntimeException(failure.safeMessage, cause)

interface SpeechModelRuntime {
    suspend fun inspect(
        modelFile: File,
        capability: AiModelCapability,
    ): AiModelMetadata

    suspend fun load(
        modelFile: File,
        capability: AiModelCapability,
        tinyAsrOnly: Boolean = false,
    )

    suspend fun transcribe(
        pcmWav: File,
        request: AiTranscriptionRequest,
        onProgress: (Int) -> Unit,
    ): String

    suspend fun dictate(
        chunks: Flow<ShortArray>,
        settings: TranscriptionSettings,
        onUpdate: (DictationUpdate) -> Unit,
    ): String

    fun unload()
}

@Singleton
class LocalSpeechModelRuntime
    @Inject
    constructor() : SpeechModelRuntime {
        private var format = AiModelFormat.WHISPER_GGML

        override suspend fun inspect(
            modelFile: File,
            capability: AiModelCapability,
        ): AiModelMetadata =
            speechCall {
                when {
                    capability == AiModelCapability.DICTATION -> {
                        format = AiModelFormat.NEMOTRON_GGUF
                        NemotronRuntime.load(modelFile)
                        NEMOTRON_METADATA
                    }

                    TinyAsrRuntime.isModel(modelFile) -> {
                        format = AiModelFormat.TINYASR_ENGLISH
                        TinyAsrRuntime.load(modelFile)
                        AiModelMetadata(
                            architecture = TINYASR_ARCHITECTURE,
                            quantization = "int4",
                            maximumAudioSeconds = TinyAsrRuntime.MAX_AUDIO_SECONDS,
                            maximumCpuThreads = TinyAsrRuntime.MAX_THREADS,
                            isMultilingual = false,
                        )
                    }

                    else -> {
                        format = AiModelFormat.WHISPER_GGML
                        WhisperRuntime.inspect(modelFile).toMetadata()
                    }
                }
            }

        override suspend fun load(
            modelFile: File,
            capability: AiModelCapability,
            tinyAsrOnly: Boolean,
        ) {
            speechCall {
                when {
                    capability == AiModelCapability.DICTATION -> {
                        format = AiModelFormat.NEMOTRON_GGUF
                        NemotronRuntime.load(modelFile)
                    }

                    tinyAsrOnly || TinyAsrRuntime.isModel(modelFile) -> {
                        format = AiModelFormat.TINYASR_ENGLISH
                        TinyAsrRuntime.load(modelFile)
                    }

                    else -> {
                        format = AiModelFormat.WHISPER_GGML
                        WhisperRuntime.load(modelFile)
                    }
                }
            }
        }

        override suspend fun transcribe(
            pcmWav: File,
            request: AiTranscriptionRequest,
            onProgress: (Int) -> Unit,
        ): String =
            speechCall {
                val settings = request.settings
                if (format == AiModelFormat.NEMOTRON_GGUF) throw AiRuntimeException(AiRuntimeFailure.INVALID_REQUEST)
                if (format == AiModelFormat.TINYASR_ENGLISH) {
                    if (settings.language != "en" || settings.initialPrompt.isNotEmpty()) {
                        throw AiRuntimeException(AiRuntimeFailure.INVALID_REQUEST)
                    }
                    TinyAsrRuntime.transcribe(pcmWav, settings.cpuThreads, onProgress)
                } else {
                    WhisperRuntime.transcribe(
                        pcmWav = pcmWav,
                        request =
                            TranscriptionRequest(
                                language = settings.language,
                                initialPrompt = settings.initialPrompt,
                                cpuThreads = settings.cpuThreads,
                            ),
                        onProgress = onProgress,
                    )
                }
            }

        override suspend fun dictate(
            chunks: Flow<ShortArray>,
            settings: TranscriptionSettings,
            onUpdate: (DictationUpdate) -> Unit,
        ): String =
            speechCall {
                when (format) {
                    AiModelFormat.TINYASR_ENGLISH -> TinyAsrRuntime.dictate(chunks, settings.cpuThreads, onUpdate)
                    AiModelFormat.NEMOTRON_GGUF -> NemotronRuntime.dictate(chunks, settings.cpuThreads, settings.language, onUpdate)
                    else -> throw AiRuntimeException(AiRuntimeFailure.INVALID_REQUEST)
                }
            }

        override fun unload() {
            speechCall {
                when (format) {
                    AiModelFormat.TINYASR_ENGLISH -> TinyAsrRuntime.unload()
                    AiModelFormat.NEMOTRON_GGUF -> NemotronRuntime.unload()
                    else -> WhisperRuntime.unload()
                }
            }
        }
    }

private fun io.github.trevarj.motd.ai.whisper.WhisperModelInfo.toMetadata(): AiModelMetadata =
    AiModelMetadata(
        architecture = modelType,
        quantization = quantization,
        maximumAudioSeconds = maxAudioSeconds,
        maximumCpuThreads = maxThreads,
        isMultilingual = isMultilingual,
    )

private inline fun <T> speechCall(block: () -> T): T =
    try {
        block()
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: WhisperException) {
        throw AiRuntimeException(
            when (failure) {
                is WhisperModelOpenException -> AiRuntimeFailure.MODEL_OPEN
                is WhisperModelMagicException -> AiRuntimeFailure.INVALID_FORMAT
                is WhisperTruncatedModelException -> AiRuntimeFailure.TRUNCATED_MODEL
                is WhisperCorruptModelException -> AiRuntimeFailure.CORRUPT_MODEL
                is WhisperUnsupportedModelException -> AiRuntimeFailure.UNSUPPORTED_ARCHITECTURE
                is WhisperAudioException -> AiRuntimeFailure.INVALID_AUDIO
                is WhisperInvalidRequestException -> AiRuntimeFailure.INVALID_REQUEST
                is WhisperNoModelLoadedException -> AiRuntimeFailure.NO_MODEL_LOADED
                is WhisperTranscriptionException -> AiRuntimeFailure.INFERENCE
                is WhisperOutOfMemoryException -> AiRuntimeFailure.OUT_OF_MEMORY
                is WhisperNativeException -> AiRuntimeFailure.NATIVE
            },
            failure,
        )
    }

private val AiRuntimeFailure.safeMessage: String
    get() =
        when (this) {
            AiRuntimeFailure.MODEL_OPEN -> "The model file could not be opened"
            AiRuntimeFailure.INVALID_FORMAT -> "The file is not a supported model"
            AiRuntimeFailure.TRUNCATED_MODEL -> "The model file is incomplete"
            AiRuntimeFailure.CORRUPT_MODEL -> "The model file is corrupt"
            AiRuntimeFailure.UNSUPPORTED_ARCHITECTURE -> "The model architecture is unsupported"
            AiRuntimeFailure.UNSUPPORTED_TEMPLATE -> "The model template is unsupported"
            AiRuntimeFailure.INPUT_TOO_LONG -> "The text is too long"
            AiRuntimeFailure.INVALID_OUTPUT -> "The generated text is invalid"
            AiRuntimeFailure.NO_TEXT -> "No text to translate"
            AiRuntimeFailure.INVALID_REQUEST -> "The AI request is invalid"
            AiRuntimeFailure.OUT_OF_MEMORY -> "There is not enough memory to run this model"
            AiRuntimeFailure.INVALID_AUDIO -> "The audio input is unsupported"
            AiRuntimeFailure.NO_MODEL_LOADED -> "No matching model is loaded"
            AiRuntimeFailure.INFERENCE -> "The AI operation failed"
            AiRuntimeFailure.NATIVE -> "The local AI runtime failed"
        }

interface TextModelRuntime {
    suspend fun inspect(modelFile: File): AiModelMetadata

    suspend fun load(modelFile: File)

    suspend fun transform(request: io.github.trevarj.motd.ai.text.TextTransformRequest): io.github.trevarj.motd.ai.text.TextTransformResult

    fun unload()
}

@Singleton
class LlamaTextModelRuntime
    @Inject
    constructor() : TextModelRuntime {
        override suspend fun inspect(modelFile: File): AiModelMetadata =
            textCall {
                val info =
                    io.github.trevarj.motd.ai.text.TextRuntime
                        .inspect(modelFile)
                AiModelMetadata(
                    architecture = info.architecture,
                    quantization = info.quantization,
                    maximumCpuThreads = info.maximumCpuThreads,
                    maximumContextTokens = info.maximumContextTokens,
                    textTemplateId = info.templateId,
                )
            }

        override suspend fun load(modelFile: File) {
            textCall {
                io.github.trevarj.motd.ai.text.TextRuntime
                    .load(modelFile, defaultAiCpuThreads())
            }
        }

        override suspend fun transform(request: io.github.trevarj.motd.ai.text.TextTransformRequest): io.github.trevarj.motd.ai.text.TextTransformResult =
            textCall {
                io.github.trevarj.motd.ai.text.TextRuntime
                    .transform(request)
            }

        override fun unload() =
            textCall {
                io.github.trevarj.motd.ai.text.TextRuntime
                    .unload()
            }
    }

private inline fun <T> textCall(block: () -> T): T =
    try {
        block()
    } catch (failure: io.github.trevarj.motd.ai.text.TextException) {
        throw AiRuntimeException(
            when (failure.code) {
                1 -> AiRuntimeFailure.MODEL_OPEN
                2 -> AiRuntimeFailure.INVALID_FORMAT
                3 -> AiRuntimeFailure.CORRUPT_MODEL
                4 -> AiRuntimeFailure.UNSUPPORTED_ARCHITECTURE
                5 -> AiRuntimeFailure.UNSUPPORTED_TEMPLATE
                6 -> AiRuntimeFailure.INVALID_REQUEST
                7 -> AiRuntimeFailure.INPUT_TOO_LONG
                8 -> AiRuntimeFailure.OUT_OF_MEMORY
                9 -> AiRuntimeFailure.NO_MODEL_LOADED
                10 -> AiRuntimeFailure.INFERENCE
                11 -> AiRuntimeFailure.INVALID_OUTPUT
                else -> AiRuntimeFailure.NATIVE
            },
        )
    }
