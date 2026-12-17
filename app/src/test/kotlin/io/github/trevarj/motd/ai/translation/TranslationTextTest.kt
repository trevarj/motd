package io.github.trevarj.motd.ai.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationTextTest {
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
