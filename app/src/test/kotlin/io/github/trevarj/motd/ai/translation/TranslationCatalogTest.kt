package io.github.trevarj.motd.ai.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationCatalogTest {
    @Test
    fun requiredLanguagesHaveDownloadableEnglishPacksInBothDirections() {
        val languages = listOf("ar", "bn", "es", "fr", "hi", "id", "ja", "pt", "ru", "ur", "zh-Hans", "zh-Hant")
        val splitVocabulary =
            setOf(
                TranslationDirection("en", "ja"),
                TranslationDirection("en", "zh-Hans"),
                TranslationDirection("en", "zh-Hant"),
                TranslationDirection("zh-Hant", "en"),
            )
        val packs = pinnedTranslationPacks.groupBy { it.pack.direction }
        for (language in languages) {
            for (direction in listOf(TranslationDirection("en", language), TranslationDirection(language, "en"))) {
                val pack = packs[direction].orEmpty()
                assertEquals("Download entries for ${direction.id}", 1, pack.size)
                val requiredAssets = listOf("lex.bin", "model.bin", "vocab.spm")
                val expected = if (direction in splitVocabulary) requiredAssets + "target-vocab.spm" else requiredAssets
                val assets = pack.single().assets
                assertEquals("Assets for ${direction.id}", expected.sorted(), assets.map { it.fileName }.sorted())
            }
        }
    }
}
