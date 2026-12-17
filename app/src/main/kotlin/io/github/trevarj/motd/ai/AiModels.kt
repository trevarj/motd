package io.github.trevarj.motd.ai

import io.github.trevarj.motd.ai.nemotron.NemotronRuntime
import io.github.trevarj.motd.ai.nemotron.nemotronLocales
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.Locale

private val AI_MODEL_ID = Regex("[0-9a-f]{64}")

private const val MAX_TRANSCRIPTION_PROMPT_UTF8_BYTES = 65_536

internal const val TINYASR_ARCHITECTURE = "tinyasr"

internal val NEMOTRON_METADATA =
    AiModelMetadata(
        architecture = "nemotron-3.5-asr-streaming-0.6b",
        quantization = "Q4_K_M",
        maximumAudioSeconds = NemotronRuntime.MAX_AUDIO_SECONDS,
        maximumCpuThreads = NemotronRuntime.MAX_THREADS,
        isMultilingual = true,
    )

// Mirrors g_lang at pinned whisper.cpp commit 642b5d3260e020c2fc6f34a9569d10ddd7672963.
internal val WHISPER_LANGUAGE_CODES =
    """
    en zh de es ru ko fr ja pt tr pl ca nl ar sv it id hi fi vi
    he uk el ms cs ro da hu ta no th ur hr bg lt la mi ml cy sk
    te fa lv bn sr az sl kn et mk br eu is hy ne mn bs kk sq sw
    gl mr pa si km sn yo so af oc ka be tg sd gu am yi lo uz fo
    ht ps tk nn mt sa lb my bo tl mg as tt haw ln ha ba jw su yue
    """.trimIndent().split(Regex("\\s+")).toSet()

@Serializable
enum class AiFeature {
    DICTATION,
    TRANSCRIPTION,
    TEXT_TOOLS,
}

@Serializable
enum class AiModelCapability {
    DICTATION,
    TRANSCRIPTION,
    TEXT_TOOLS,
}

@Serializable
enum class AiModelFormat {
    WHISPER_GGML,
    QWEN35_GGUF,
    TINYASR_ENGLISH,
    NEMOTRON_GGUF,
}

val AiFeature.requiredCapability: AiModelCapability
    get() =
        when (this) {
            AiFeature.DICTATION -> AiModelCapability.DICTATION
            AiFeature.TRANSCRIPTION -> AiModelCapability.TRANSCRIPTION
            AiFeature.TEXT_TOOLS -> AiModelCapability.TEXT_TOOLS
        }

fun AiModelFormat.supports(capability: AiModelCapability): Boolean =
    when (this) {
        AiModelFormat.WHISPER_GGML,
        AiModelFormat.TINYASR_ENGLISH,
        -> capability == AiModelCapability.TRANSCRIPTION

        AiModelFormat.NEMOTRON_GGUF -> capability == AiModelCapability.DICTATION

        AiModelFormat.QWEN35_GGUF -> capability == AiModelCapability.TEXT_TOOLS
    }

@Serializable
data class AiModelMetadata(
    val architecture: String,
    val quantization: String,
    val maximumAudioSeconds: Int? = null,
    val maximumCpuThreads: Int? = null,
    val isMultilingual: Boolean? = null,
    val maximumContextTokens: Int? = null,
    val textTemplateId: String? = null,
) {
    init {
        require(architecture.isNotBlank()) { "Model architecture must not be blank" }
        require(quantization.isNotBlank()) { "Model quantization must not be blank" }
        require(maximumAudioSeconds == null || maximumAudioSeconds > 0) {
            "Maximum audio duration must be positive"
        }
        require(maximumCpuThreads == null || maximumCpuThreads > 0) {
            "Maximum CPU threads must be positive"
        }
        require(maximumContextTokens == null || maximumContextTokens > 0) {
            "Maximum context must be positive"
        }
    }
}

@Serializable
data class AiModelRecord(
    val id: String,
    val displayName: String,
    val sizeBytes: Long,
    val format: AiModelFormat,
    val capabilities: Set<AiModelCapability>,
    val metadata: AiModelMetadata,
    val importedAtEpochMillis: Long,
) {
    init {
        require(isValidAiModelId(id)) { "Model ID must be a lowercase SHA-256" }
        require(displayName.isNotBlank()) { "Model display name must not be blank" }
        require(sizeBytes > 0) { "Model size must be positive" }
        require(importedAtEpochMillis >= 0) { "Import time must not be negative" }
        require(capabilities.isNotEmpty()) { "Model must have at least one capability" }
        require(capabilities.all(format::supports)) { "Model format and capabilities do not match" }
    }
}

fun isValidAiModelId(id: String): Boolean = AI_MODEL_ID.matches(id)

@Serializable
data class TranscriptionSettings(
    val language: String = "auto",
    val initialPrompt: String = "",
    val cpuThreads: Int = defaultAiCpuThreads(),
) {
    companion object {
        fun defaults(
            metadata: AiModelMetadata,
            availableProcessors: Int = Runtime.getRuntime().availableProcessors(),
        ): TranscriptionSettings =
            TranscriptionSettings(
                language = if (metadata.architecture == TINYASR_ARCHITECTURE) "en" else "auto",
                cpuThreads = defaultAiCpuThreads(availableProcessors),
            ).clampedTo(metadata, availableProcessors)
    }
}

fun defaultAiCpuThreads(availableProcessors: Int = Runtime.getRuntime().availableProcessors()): Int = minOf(4, maxOf(1, availableProcessors.coerceAtLeast(1) - 1))

fun TranscriptionSettings.clampedTo(
    metadata: AiModelMetadata,
    availableProcessors: Int = Runtime.getRuntime().availableProcessors(),
): TranscriptionSettings =
    copy(
        language = normalizedLanguage(metadata) ?: language.trim().lowercase(Locale.ROOT).ifEmpty { "auto" },
        cpuThreads = clampCpuThreads(cpuThreads, availableProcessors, metadata.maximumCpuThreads),
    )

internal fun TranscriptionSettings.normalizedLanguage(metadata: AiModelMetadata): String? {
    val normalized = language.trim().lowercase(Locale.ROOT)
    if (metadata.architecture == TINYASR_ARCHITECTURE) return normalized.takeIf { it == "en" }
    if (metadata.architecture == NEMOTRON_METADATA.architecture) {
        return if (normalized == "auto") "auto" else nemotronLocales.firstOrNull { it.equals(normalized, ignoreCase = true) }
    }
    return normalized.takeIf {
        it.isNotEmpty() &&
            (it == "auto" || it in WHISPER_LANGUAGE_CODES) &&
            (metadata.isMultilingual != false || it == "auto" || it == "en")
    }
}

internal fun TranscriptionSettings.isRuntimeCompatible(metadata: AiModelMetadata): Boolean =
    normalizedLanguage(metadata) != null &&
        if (metadata.architecture == TINYASR_ARCHITECTURE || metadata.architecture == NEMOTRON_METADATA.architecture) initialPrompt.isEmpty() else initialPrompt.isValidWhisperPrompt()

internal fun AiModelMetadata.isEnglishFastMetadata(): Boolean = architecture == TINYASR_ARCHITECTURE && isMultilingual == false && maximumAudioSeconds != null && maximumCpuThreads != null

private fun String.isValidWhisperPrompt(): Boolean {
    var bytes = 0
    var index = 0
    while (index < length) {
        val current = this[index]
        if (current == '\u0000') return false
        val width =
            when {
                current.code < 0x80 -> {
                    1
                }

                current.code < 0x800 -> {
                    2
                }

                current.isHighSurrogate() &&
                    index + 1 < length &&
                    this[index + 1].isLowSurrogate() -> {
                    index++
                    4
                }

                current.isSurrogate() -> {
                    1
                }

                else -> {
                    3
                }
            }
        if (bytes > MAX_TRANSCRIPTION_PROMPT_UTF8_BYTES - width) return false
        bytes += width
        index++
    }
    return true
}

// TinyASR's persisted capability is TRANSCRIPTION. Its live path shares the
// same authenticated model, unlike the dictation-only Nemotron pack.
internal fun AiModelRecord.supports(feature: AiFeature): Boolean = feature.requiredCapability in capabilities || (feature == AiFeature.DICTATION && format == AiModelFormat.TINYASR_ENGLISH)

internal fun AiLabsState.isModelReadyFor(
    model: AiModelRecord,
    feature: AiFeature,
): Boolean = model.supports(feature) && isModelReadyFor(model, model.capabilities.single())

fun AiLabsState.isModelReadyFor(
    model: AiModelRecord,
    capability: AiModelCapability,
): Boolean {
    if (capability !in model.capabilities || !model.format.supports(capability)) return false
    return when (capability) {
        AiModelCapability.DICTATION -> {
            model.metadata == NEMOTRON_METADATA && transcriptionSettingsFor(model.id)?.isRuntimeCompatible(model.metadata) == true
        }

        AiModelCapability.TRANSCRIPTION -> {
            val compatibleModel =
                if (model.format == AiModelFormat.TINYASR_ENGLISH) {
                    model.metadata.isEnglishFastMetadata()
                } else {
                    model.metadata.architecture != TINYASR_ARCHITECTURE && model.metadata.architecture != NEMOTRON_METADATA.architecture
                }
            compatibleModel && transcriptionSettingsFor(model.id)?.isRuntimeCompatible(model.metadata) == true
        }

        AiModelCapability.TEXT_TOOLS -> {
            model.metadata.architecture == "qwen35" &&
                (model.metadata.maximumContextTokens ?: 0) >= 4096 &&
                model.metadata.textTemplateId == "qwen35-nonthinking-v1"
        }
    }
}

@Serializable
data class AiFeatureAssignment(
    val feature: AiFeature,
    val modelId: String,
) {
    init {
        require(isValidAiModelId(modelId)) { "Assigned model ID must be a lowercase SHA-256" }
    }
}

@Serializable
data class AiTranscriptionSettingsRecord(
    val modelId: String,
    val settings: TranscriptionSettings,
) {
    init {
        require(isValidAiModelId(modelId)) { "Settings model ID must be a lowercase SHA-256" }
    }
}

sealed interface AiImportState {
    data object Idle : AiImportState

    data class Importing(
        val bytesCopied: Long,
        val totalBytes: Long?,
    ) : AiImportState
}

@Serializable
data class AiLabsState(
    val enabledFeatures: Set<AiFeature> = emptySet(),
    val models: List<AiModelRecord> = emptyList(),
    val assignments: List<AiFeatureAssignment> = emptyList(),
    val transcriptionSettings: List<AiTranscriptionSettingsRecord> = emptyList(),
    val customStyles: List<AiCustomStyle> = emptyList(),
    @SerialName("translationTarget") val writeTranslationTarget: AiTranslationTarget? = null,
    val readTranslationTarget: AiTranslationTarget? = null,
    val cacheTranscripts: Boolean = true,
    @Transient val importState: AiImportState = AiImportState.Idle,
)

fun AiLabsState.assignedModelId(feature: AiFeature): String? = assignments.firstOrNull { it.feature == feature }?.modelId

fun AiLabsState.transcriptionSettingsFor(modelId: String): TranscriptionSettings? = transcriptionSettings.firstOrNull { it.modelId == modelId }?.settings

@Serializable
data class AiCustomStyle(
    val id: String,
    val name: String,
    val instruction: String,
    val favorite: Boolean = false,
)

@Serializable
data class AiTranslationTarget(
    val code: String,
    val name: String,
)

val aiTranslationTargets: List<AiTranslationTarget> =
    listOf(
        "en" to "English",
        "ar" to "Arabic",
        "bn" to "Bengali",
        "zh-Hans" to "Chinese (Simplified)",
        "zh-Hant" to "Chinese (Traditional)",
        "cs" to "Czech",
        "nl" to "Dutch",
        "fr" to "French",
        "de" to "German",
        "el" to "Greek",
        "he" to "Hebrew",
        "hi" to "Hindi",
        "id" to "Indonesian",
        "it" to "Italian",
        "ja" to "Japanese",
        "ko" to "Korean",
        "ms" to "Malay",
        "fa" to "Persian",
        "pl" to "Polish",
        "pt" to "Portuguese",
        "ro" to "Romanian",
        "ru" to "Russian",
        "es" to "Spanish",
        "sv" to "Swedish",
        "th" to "Thai",
        "tr" to "Turkish",
        "uk" to "Ukrainian",
        "ur" to "Urdu",
        "vi" to "Vietnamese",
    ).map { (code, name) -> AiTranslationTarget(code, name) }

internal fun String.isValidAiText(maximumBytes: Int): Boolean {
    var index = 0
    while (index < length) {
        val char = this[index]
        if (char.isHighSurrogate()) {
            if (index + 1 >= length || !this[index + 1].isLowSurrogate()) return false
            index += 2
            continue
        }
        if (char.isSurrogate() || ((char.code < 32 || char.code in 127..159) && char != '\n' && char != '\t')) return false
        index++
    }
    return toByteArray(Charsets.UTF_8).size <= maximumBytes
}

internal fun AiCustomStyle.isValid(): Boolean = instruction.isNotBlank() && isValidStoredStyle()

// Older versions allowed all-whitespace instructions. Preserve them for editing or deletion.
internal fun AiCustomStyle.isValidStoredStyle(): Boolean =
    runCatching {
        java.util.UUID
            .fromString(id)
            .toString() == id
    }.getOrDefault(false) &&
        name == name.trim() && name.codePointCount(0, name.length) in 1..40 &&
        name.isValidAiText(160) && instruction.isNotEmpty() && instruction.isValidAiText(4096)

internal fun AiTranslationTarget.isValid(): Boolean =
    if (code != "other") {
        this in aiTranslationTargets
    } else {
        name == name.trim() && name.codePointCount(0, name.length) in 2..48 &&
            name.isValidAiText(128) &&
            name.codePoints().allMatch {
                Character.isLetter(it) || it == 32 || it == 45 || it == 39 || it == 40 || it == 41
            }
    }

private fun clampCpuThreads(
    value: Int,
    availableProcessors: Int,
    runtimeMaximum: Int?,
): Int {
    val maximum = minOf(availableProcessors.coerceAtLeast(1), runtimeMaximum ?: Int.MAX_VALUE)
    return value.coerceIn(1, maximum)
}
