package io.github.trevarj.motd.ai.whisper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TinyAsrDictationTranscriptTest {
    @Test
    fun `partial open and tail are replaced, not duplicated when committed`() {
        val transcript = TinyAsrDictationTranscript()
        val first = transcript.acceptJson("""[{"type":"partial","open":[{"text":"Call"}],"tail":[{"text":"Jo"}]}]""")
        assertEquals("Call Jo", first?.text)
        assertEquals(
            "Call Zoë",
            transcript.acceptJson("""[{"type":"partial","open":[{"text":"Call"}],"tail":[{"text":"Zoë"}]}]""")?.text,
        )
        assertNull(transcript.acceptJson("""[{"type":"partial","open":[{"text":"Call"}],"tail":[{"text":"Zoë"}]}]"""))
        assertNull(transcript.acceptJson("""[{"type":"eou","at":1.2,"p":0.7}]"""))

        val committed = transcript.acceptJson("""[{"type":"commit","words":[{"text":"Call"},{"text":"Zoë."}]}]""")
        assertEquals(TinyAsrDictationUpdate("Call Zoë.", ""), committed)
        assertEquals("Call Jo", first?.text)

        assertEquals(
            TinyAsrDictationUpdate("Call Zoë.", " Ask about tomorrow"),
            transcript.acceptJson(
                """[{"type":"partial","open":[{"text":"Ask"}],"tail":[{"text":"about"},{"text":"tomorrow"}]}]""",
            ),
        )
        val final =
            transcript.acceptJson(
                """[{"type":"commit","words":[{"text":"Ask"},{"text":"about"},{"text":"tomorrow."}]}]""",
                finishing = true,
            )
        assertEquals(TinyAsrDictationUpdate("Call Zoë. Ask about tomorrow.", ""), final)
        assertEquals(final?.text, transcript.committed)
    }

    @Test
    fun `join applies across committed open and tail boundaries`() {
        val transcript = TinyAsrDictationTranscript()
        val update =
            transcript.acceptJson(
                """[
                {"type":"commit","words":[{"text":"Hi"}]},
                {"type":"partial","open":[{"text":",","join":true}],"tail":[{"text":"friend"},{"text":"!","join":true}]}
                ]""",
            )
        assertEquals(TinyAsrDictationUpdate("Hi", ", friend!"), update)
        assertEquals("Hi, friend!", update?.text)
    }

    @Test
    fun `finishing without a final commit discards provisional words`() {
        val transcript = TinyAsrDictationTranscript()
        transcript.acceptJson(
            """[
                {"type":"commit","words":[{"text":"Draft."}]},
                {"type":"partial","open":[],"tail":[{"text":"Unfinished"}]}
            ]""",
        )
        assertEquals(TinyAsrDictationUpdate("Draft.", ""), transcript.accept(null, finishing = true))
    }

    @Test
    fun `finish replacement supersedes prior commits`() {
        val transcript = TinyAsrDictationTranscript()
        transcript.acceptJson("""[{"type":"commit","words":[{"text":"Draft."}]}]""")
        assertEquals(
            TinyAsrDictationUpdate("Revised.\nNext.", ""),
            transcript.acceptJson(
                """[
                    {"type":"commit","words":[{"text":"Next."}]},
                    {"type":"replace","words":[{"text":"Revised."},{"text":"\n","join":true},{"text":"Next.","join":true}]}
                ]""",
                finishing = true,
            ),
        )
    }

    @Test
    fun `invalid UTF8 and overlong transcript fail as transcription errors`() {
        assertThrows(WhisperTranscriptionException::class.java) {
            TinyAsrDictationTranscript().accept(byteArrayOf(0xc3.toByte(), 0x28))
        }
        val transcript = TinyAsrDictationTranscript()
        val exact = "a".repeat(1_048_575)
        transcript.acceptJson("""[{"type":"commit","words":[{"text":"$exact"}]}]""")
        assertThrows(WhisperTranscriptionException::class.java) {
            // The one remaining character of capacity must not let a space plus a word through.
            transcript.acceptJson("""[{"type":"partial","open":[{"text":"b"}],"tail":[]}]""")
        }
    }

    private fun TinyAsrDictationTranscript.acceptJson(
        json: String,
        finishing: Boolean = false,
    ): TinyAsrDictationUpdate? = accept(json.encodeToByteArray(), finishing)
}
