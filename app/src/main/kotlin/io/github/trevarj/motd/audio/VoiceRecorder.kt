package io.github.trevarj.motd.audio

import android.os.SystemClock
import java.io.File

internal const val VOICE_AMPLITUDE_INTERVAL_MS = 50L

data class ActiveVoiceRecording(
    val file: File,
    val startedAtMs: Long,
    val mimeType: String,
    val extension: String,
    val processingFallback: Boolean = false,
)

data class CompletedVoiceRecording(
    val file: File,
    val durationMs: Long,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val waveform: AudioWaveform = AudioWaveform.EMPTY,
)

data class VoiceRecordingProfile(
    val quality: VoiceRecordingQuality = VoiceRecordingQuality.BALANCED,
    val noiseReduction: Boolean = true,
)

fun VoiceRecordingQuality.bitRate(opus: Boolean): Int =
    when (this) {
        VoiceRecordingQuality.DATA_SAVER -> if (opus) 24_000 else 32_000
        VoiceRecordingQuality.BALANCED -> if (opus) 48_000 else 64_000
        VoiceRecordingQuality.HIGH -> if (opus) 64_000 else 96_000
    }

interface VoiceRecorder {
    fun start(
        profile: VoiceRecordingProfile = VoiceRecordingProfile(),
        nowMs: Long = SystemClock.elapsedRealtime(),
    ): ActiveVoiceRecording

    fun currentAmplitude(): Int?

    fun stop(nowMs: Long = SystemClock.elapsedRealtime()): CompletedVoiceRecording?

    fun cancel()
}
