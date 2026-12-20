package io.github.trevarj.motd.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioModelsTest {
    @Test fun parsesAudioLinksByExtensionAndSkipsInlineCode() {
        val attachments =
            parseAudioAttachments(
                "listen https://cdn.example/a/show.mp3 and `https://cdn.example/a/hidden.opus` plus https://cdn.example/a/take.opus?dl=1",
            )

        assertEquals(
            listOf("https://cdn.example/a/show.mp3", "https://cdn.example/a/take.opus?dl=1"),
            attachments.map { it.url },
        )
        assertEquals("audio/mpeg", attachments[0].mimeType)
        assertEquals("audio/ogg", attachments[1].mimeType)
    }

    @Test fun githubAudioUsesRawBytesWithoutChangingTheSharedLink() {
        val path = "release%2Fdemo/sounds/test%23one.wav"
        val url = "https://github.com/org/repo/blob/$path?raw=1#sample"
        val attachment = parseAudioAttachments(url).single()

        assertEquals("https://raw.githubusercontent.com/org/repo/$path#sample", attachment.url)
        assertEquals(url, attachment.displayUrl)
        assertEquals("test#one.wav", attachment.title)
        assertEquals("audio/wav", attachment.mimeType)
    }

    @Test fun leavesOtherDirectAudioUrlsUnchanged() {
        val path = "org/repo/blob/main/test.wav"
        listOf(
            "https://github.com.example/$path",
            "https://github.com:8443/$path",
            "https://github.com/other/release/download/v1/test.wav",
            "https://raw.githubusercontent.com/org/repo/main/test.wav?download=1",
        ).forEach { url ->
            assertEquals(url, parseAudioAttachments(url).single().url)
        }
    }

    @Test fun parsesCanonicalVoiceFallbackMetadata() {
        assertEquals(
            listOf(0L, 3_599_000L, 3_600_000L),
            listOf("0:00", "59:59", "1:00:00").map(::parseAudioDuration),
        )

        val waveform = AudioWaveform.fromAmplitudes(List(96) { it * 100 })
        val url =
            appendAudioWaveform(
                "https://files.example/voice.motdvoice#motd-key=abc",
                waveform,
            )
        val text = "[voice encrypted 1:00:00 audio/ogg expires=2026-08-28T12:00:00.123Z] $url"
        val attachment = parseAudioAttachments(text).single()

        assertTrue(isCanonicalVoiceFallback(text))
        assertTrue(attachment.voice)
        assertTrue(attachment.encrypted)
        assertEquals(3_600_000L, attachment.durationMs)
        assertEquals("audio/ogg", attachment.mimeType)
        assertEquals("2026-08-28T12:00:00.123Z", attachment.expiry)
        assertEquals(url, attachment.url)
        assertEquals(waveform, attachment.waveform)
        assertEquals("Voice message", attachment.title)
    }

    @Test fun keepsLegacyVoiceExpiryReadable() {
        listOf("72h", "3-100d").forEach { expiry ->
            val text = "[VOICE  0:01 audio/ogg expires=$expiry]  http://files.example/voice.ogg"
            val attachment = parseAudioAttachments(text).single()

            assertTrue(attachment.voice)
            assertEquals(expiry, attachment.expiry)
            assertFalse(isCanonicalVoiceFallback(text))
        }
    }

    @Test fun rejectsMalformedVoiceFallbackMetadata() {
        val malformed =
            listOf(
                "1:99 audio/ogg",
                "1:2 audio/ogg",
                "7 audio/ogg",
                "0:59:59 audio/ogg",
                "60:00 audio/ogg",
                "1:no:02 audio/ogg",
                "9223372036854775808:00 audio/ogg",
                "2562047788016:00:00 audio/ogg",
                "1:02 audio/ogg;",
                "1:02 audio/",
                "1:02 text/plain",
            ).map { metadata -> "[voice $metadata] https://files.example/voice.ogg" }

        malformed.forEach { text ->
            assertFalse(isCanonicalVoiceFallback(text))
            assertFalse(parseAudioAttachments(text).single().voice)
        }
        assertFalse(isCanonicalVoiceFallback("before [voice 0:01 audio/ogg] https://files.example/voice.ogg"))
    }

    @Test fun hidesPureVoiceFallbackText() {
        val text = "[voice 0:03 audio/mp4] https://files.example/voice.m4a"
        val attachments = parseAudioAttachments(text)

        assertEquals("", displayTextForAudioMessage(text, attachments))
        assertEquals("before $text", displayTextForAudioMessage("before $text", attachments))
    }

    @Test fun signedOggKeepsCanonicalUrlAndBodyUntilRenderTime() {
        val url = "https://files.example/voice.ogg?ex=abc&is=def&hm=123"
        listOf(url, "<$url>", "listen <$url>", "$url $url").forEach { text ->
            val attachment = parseAudioAttachments(text).single()
            assertEquals(url, attachment.url)
            assertEquals(url, attachment.displayUrl)
            assertEquals("audio/ogg", attachment.mimeType)
            assertFalse(attachment.voice)
            assertEquals(text, displayTextForAudioMessage(text, listOf(attachment)))
        }
        assertTrue(parseAudioAttachments("`$url`").isEmpty())
    }

    @Test fun findsOnlyExtensionlessHttpsHeadCandidates() {
        val candidates =
            extensionlessAudioCandidates(
                "https://files.example/abc http://files.example/def https://files.example/a.mp3 https://files.example/path/",
            )

        assertEquals(listOf("https://files.example/abc"), candidates)
        assertFalse(candidates.any { it.startsWith("http://") })
    }

    @Test fun ignores_audio_urls_nested_in_non_web_tokens() {
        val nonWeb =
            "IPFS://cid/voice.ogg ftps://files.test/track.opus " +
                "intent:https://files.test/hidden.mp3 other://https://files.test/extensionless"
        val real = "https://files.test/real"
        assertTrue(parseAudioAttachments(nonWeb).isEmpty())
        assertEquals(listOf(real), extensionlessAudioCandidates("$nonWeb $real"))
    }

    @Test fun downloadProgressUsesActualCachedBytes() {
        assertEquals(0.25f, audioDownloadFraction(cachedBytes = 250, totalBytes = 1_000))
        assertEquals(0f, audioDownloadFraction(cachedBytes = -1, totalBytes = 1_000))
        assertEquals(1f, audioDownloadFraction(cachedBytes = 2_000, totalBytes = 1_000))
        assertNull(audioDownloadFraction(cachedBytes = 250, totalBytes = -1))
    }
}
