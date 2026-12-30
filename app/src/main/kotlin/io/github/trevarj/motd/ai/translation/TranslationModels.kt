package io.github.trevarj.motd.ai.translation

import androidx.annotation.DrawableRes
import java.util.Locale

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

data class TranslationBadge(
    @DrawableRes val light: Int,
    @DrawableRes val dark: Int = light,
)

data class GoogleTranslationSettings(
    val languages: Set<String>,
    val badge: TranslationBadge,
    val selected: Boolean = true,
    val incoming: String? = null,
    val drafts: String? = null,
) {
    fun target(
        forDraft: Boolean,
        locale: Locale,
    ): String {
        val saved = if (forDraft) drafts else incoming
        return saved ?: locale.toLanguageTag().substringBefore('-').takeIf { it in languages } ?: "en"
    }
}

enum class TranslationLoadState { LOADING, FAILED, READY }

data class TranslationSettings(
    val enabled: Boolean = false,
    val incoming: TranslationDirection? = null,
    val drafts: TranslationDirection? = null,
    val installed: Set<TranslationDirection> = emptySet(),
    val showToolsAfterDictation: Boolean = true,
    val google: GoogleTranslationSettings? = null,
    val loadState: TranslationLoadState = TranslationLoadState.READY,
) {
    val usesGoogle: Boolean get() = google?.selected == true

    fun direction(forDraft: Boolean): TranslationDirection? = if (forDraft) drafts else incoming

    fun available(forDraft: Boolean): Boolean = usesGoogle || enabled && direction(forDraft) in installed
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
