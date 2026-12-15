package io.github.trevarj.motd.ai.nemotron

import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.ai.whisper.WhisperTranscriptionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer

class NemotronTranscriptTest {
    @Test
    fun `UTF-8 byte seams preserve provisional changes and authoritative final revisions`() {
        val transcript = NemotronTranscript()
        val prefix = "你好, José!"
        val first = packet(prefix, " Buenos")
        assertEquals(DictationUpdate(prefix, " Buenos"), transcript.accept(first))
        assertNull(transcript.accept(null))
        assertNull(transcript.accept(first))
        assertEquals("$prefix Buenas tardes.", transcript.accept(packet(prefix, " Buenas tardes."))?.text)
        assertEquals(prefix, transcript.committed)
        val final = "你好, Josefa! Buenas tardes."
        assertEquals(DictationUpdate(final, ""), transcript.accept(packet(final, ""), final = true))
        assertEquals(final, transcript.committed)
    }

    @Test
    fun `bad lengths split characters and missing or partial final are rejected`() {
        val transcript = NemotronTranscript()
        transcript.accept(packet("Hi", "!"))
        for (bad in listOf(byteArrayOf(0), byteArrayOf(0, 0, 0, 1), packet("é", "").apply { this[3] = 1 })) {
            assertThrows(WhisperTranscriptionException::class.java) { transcript.accept(bad) }
        }
        assertThrows(WhisperTranscriptionException::class.java) { transcript.accept(null, final = true) }
        assertThrows(WhisperTranscriptionException::class.java) { transcript.accept(packet("", "draft"), final = true) }
        assertEquals("Hi", transcript.committed)
        assertEquals("", transcript.accept(packet("", ""), final = true)?.text)
    }

    private fun packet(
        committed: String,
        partial: String,
    ): ByteArray = ByteBuffer.allocate(4).putInt(committed.encodeToByteArray().size).array() + (committed + partial).encodeToByteArray()
}
