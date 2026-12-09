package io.github.trevarj.motd.audio

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioWaveformTest {
    @Test
    fun `recording waveform retains quarter second maxima and genuine partial bucket`() {
        val peaks = RecordingPeaks()
        listOf(500, null, 16_000, 20, null).forEach(peaks::sample)
        repeat(5) { peaks.sample(null) }
        repeat(5) { peaks.sample(0) }
        peaks.sample(4_000)
        peaks.sample(null)

        assertEquals(AudioWaveform.fromAmplitudes(listOf(16_000, 0, 4_000)), peaks.finish())
    }

    @Test
    fun `five-bit waveform round trips with fixed display peak count`() {
        val waveform = AudioWaveform(List(AudioWaveform.DISPLAY_PEAKS) { it % 32 })

        val decoded = AudioWaveform.decode(waveform.encode())

        assertEquals(waveform, decoded)
    }

    @Test
    fun `invalid waveform metadata is ignored`() {
        assertNull(AudioWaveform.decode("not-base64!"))
        assertNull(audioWaveformFromUrl("https://files.example/voice.ogg#motd-wave=broken"))
    }

    @Test
    fun `voice fallback carries waveform beside encryption key`() {
        val waveform = AudioWaveform.fromAmplitudes(List(96) { index -> index * 300 })
        val url =
            appendAudioWaveform(
                "https://files.example/voice.motdvoice#motd-key=secret",
                waveform,
            )

        val attachment = parseAudioAttachments("[voice encrypted 0:12 audio/ogg] $url").single()

        assertTrue(attachment.encrypted)
        assertEquals(waveform, attachment.waveform)
        assertTrue(attachment.url.contains("motd-key=secret&motd-wave="))
    }

    @Test
    fun `legacy voice config upgrades missing quality fields`() {
        val config =
            Json.decodeFromString<VoiceConfig>(
                """{"encryptionDefault":true,"rememberedDestination":null}""",
            )

        assertTrue(config.encryptionDefault)
        assertEquals(VoiceRecordingQuality.BALANCED, config.quality)
        assertTrue(config.noiseReduction)
    }

    @Test
    fun `recording quality maps codec bitrates`() {
        assertEquals(24_000, VoiceRecordingQuality.DATA_SAVER.bitRate(opus = true))
        assertEquals(32_000, VoiceRecordingQuality.DATA_SAVER.bitRate(opus = false))
        assertEquals(48_000, VoiceRecordingQuality.BALANCED.bitRate(opus = true))
        assertEquals(64_000, VoiceRecordingQuality.BALANCED.bitRate(opus = false))
        assertEquals(64_000, VoiceRecordingQuality.HIGH.bitRate(opus = true))
        assertEquals(96_000, VoiceRecordingQuality.HIGH.bitRate(opus = false))
    }
}
