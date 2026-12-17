package io.github.trevarj.motd.ai.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationTextTest {
    @Test
    fun everyShippingSourceHasItsOwnThreeBenchmarkLengths() {
        val sources = pinnedTranslationPacks.map { it.pack.direction.source }.toSet()
        val samplesBySource = sources.associateWith { source -> TranslationSampleLength.entries.map { translationSample(source, it) } }
        for ((source, samples) in samplesBySource) {
            val (short, medium, long) = samples
            assertTrue(
                "$source benchmark samples must grow by length",
                short.isNotBlank() && short.length < medium.length && medium.length < long.length,
            )
        }
        for (length in TranslationSampleLength.entries) {
            val samples = samplesBySource.values.map { it[length.ordinal] }
            assertEquals("$length benchmark samples must not fall back to another source", sources.size, samples.toSet().size)
        }
    }

    @Test
    fun chineseSentencesSplitWithoutSpacesAndKeepIrcTargets() =
        runTest {
            val sentences =
                listOf(
                    Triple("zh-Hans", "测试过了。", "可以发吗？"),
                    Triple("zh-Hant", "測試過了。", "可以發嗎？"),
                )
            for ((source, first, second) in sentences) {
                val translations = mapOf(first to "The test passed.", second to "Can I send it?")
                val translated = translateProse("$first$second\r\n@ana #testing", source) { translations.getValue(it) }
                assertEquals("The test passed.Can I send it?\r\n@ana #testing", translated)
            }
        }

    @Test
    fun longMessagesKeepEverySentenceAndPreserveLinksAndIrcTargets() =
        runTest {
            val source = "Keep two files. Do not send them.\n\nAsk @ana in #testing: https://example.org/a.b `--dry-run`"
            val translations =
                mapOf(
                    "Keep two files." to "Guarda dos archivos.",
                    "Do not send them." to "No los envíes.",
                    "Ask" to "Pregunta a",
                    "in" to "en",
                )
            val translated = translateProse(source, "en") { translations.getValue(it) }
            assertEquals("Guarda dos archivos. No los envíes.\n\nPregunta a @ana en #testing: https://example.org/a.b `--dry-run`", translated)
        }

    @Test
    fun cancellationBetweenSentencesDoesNotTranslateTheRest() =
        runTest {
            val visited = mutableListOf<String>()
            val result =
                runCatching {
                    translateProse("First sentence. Second sentence.", "en") {
                        visited += it
                        throw CancellationException()
                    }
                }
            assertTrue(result.exceptionOrNull() is CancellationException)
            assertEquals(listOf("First sentence."), visited)
        }
}
