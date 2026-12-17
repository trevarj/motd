package io.github.trevarj.motd.ai.translation

const val TRANSLATION_PACK_SOURCE = "Mozilla Firefox"
const val TRANSLATION_PACK_LICENSE = "MPL 2.0"

data class TranslationDirection(
    val source: String,
    val target: String,
) {
    internal val id: String get() = "$source-$target"
}

data class TranslationPack(
    val direction: TranslationDirection,
    val sizeBytes: Long,
    val version: String,
)

data class TranslationSettings(
    val enabled: Boolean = false,
    val incoming: TranslationDirection? = null,
    val drafts: TranslationDirection? = null,
    val installed: Set<TranslationDirection> = emptySet(),
    val showToolsAfterDictation: Boolean = true,
    val lastDraftTool: String? = null,
) {
    fun direction(forDraft: Boolean): TranslationDirection? = if (forDraft) drafts else incoming

    fun available(forDraft: Boolean): Boolean = enabled && direction(forDraft) in installed
}

data class TranslationDownload(
    val direction: TranslationDirection,
    val bytesReceived: Long,
    val totalBytes: Long,
)

enum class TranslationSampleLength { SHORT, MEDIUM, LONG }

data class TranslationBenchmarkResult(
    val label: TranslationSampleLength,
    val coldMs: Long?,
    val warmMedianMs: Long,
    val warmP95Ms: Long,
)
