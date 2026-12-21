package io.github.trevarj.motd.ui.chat

import android.os.SystemClock
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioActivityTracker
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.VOICE_AMPLITUDE_INTERVAL_MS
import io.github.trevarj.motd.audio.VoiceConfig
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.VoicePrefs
import io.github.trevarj.motd.audio.VoiceRecorder
import io.github.trevarj.motd.audio.VoiceRecordingProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** Main-thread capture and review state shared by chat voice messages and local voice notes. */
internal class VoiceRecordingSession(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<VoiceMessageUiState>,
    private val recorder: VoiceRecorder,
    private val prefs: VoicePrefs,
    private val activityTracker: AudioActivityTracker,
    private val playbackController: AudioPlaybackController,
    configForSession: (VoiceConfig) -> VoiceConfig = { it },
) {
    val lastInputMode = prefs.lastInputMode.stateIn(scope, SharingStarted.Eagerly, VoiceInputMode.MESSAGE)

    private var ownsCapture = false
    private var timerJob: Job? = null

    init {
        scope.launch {
            prefs.config.collect { config ->
                state.update { it.copy(config = configForSession(config)) }
            }
        }
    }

    fun start(locked: Boolean) {
        if (ownsCapture || state.value.staged != null) return
        playbackController.pause()
        activityTracker.stopReadingBeforeRecording()
        val config = state.value.config
        val active =
            try {
                recorder.start(VoiceRecordingProfile(quality = config.quality, noiseReduction = config.noiseReduction))
            } catch (error: Exception) {
                val message = error.message?.let { VoiceMessageError.Raw(it) } ?: VoiceMessageError.Localized(R.string.voice_record_start_failed)
                state.update { it.copy(error = message) }
                return
            }
        ownsCapture = true
        val amplitudes = MutableSharedFlow<Int>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        activityTracker.setRecording(true)
        state.update {
            it.copy(
                recording = VoiceRecordingUi(elapsedMs = 0L, locked = locked, amplitudes = amplitudes),
                uploadAccepted = false,
                error = null,
            )
        }
        scope.launch { prefs.rememberInputMode(VoiceInputMode.MESSAGE) }
        if (active.processingFallback) {
            scope.launch {
                if (prefs.takeNoiseFallbackNotice()) {
                    state.update { it.copy(notice = R.string.voice_record_noise_fallback) }
                }
            }
        }
        timerJob =
            scope.launch {
                while (true) {
                    delay(VOICE_AMPLITUDE_INTERVAL_MS)
                    val elapsed = SystemClock.elapsedRealtime() - active.startedAtMs
                    amplitudes.tryEmit(recorder.currentAmplitude() ?: 0)
                    if (elapsed >= MAX_RECORDING_MS) {
                        stop()
                        break
                    }
                    val displayedMs = elapsed / 1_000L * 1_000L
                    if (state.value.recording?.elapsedMs != displayedMs) {
                        state.update { it.copy(recording = it.recording?.copy(elapsedMs = displayedMs)) }
                    }
                }
            }
    }

    fun lock() {
        state.update { it.copy(recording = it.recording?.copy(locked = true)) }
    }

    fun stop() {
        if (!releaseCapture()) return
        val completed =
            try {
                recorder.stop()
            } catch (_: IOException) {
                state.update { it.copy(recording = null, error = VoiceMessageError.Localized(R.string.voice_record_finalize_failed)) }
                return
            }
        state.update { current ->
            current.copy(
                recording = null,
                staged =
                    completed?.let {
                        StagedVoiceMessage(
                            file = it.file,
                            durationMs = it.durationMs,
                            mimeType = it.mimeType,
                            extension = it.extension,
                            sizeBytes = it.sizeBytes,
                            encrypted = current.config.encryptionDefault,
                            destination = current.config.rememberedDestination,
                            waveform = it.waveform,
                        )
                    },
                error = if (completed == null) VoiceMessageError.Localized(R.string.voice_record_too_short) else null,
            )
        }
    }

    fun cancel() {
        // The injected recorder is shared; a failed start or an idle session owns nothing.
        if (releaseCapture()) recorder.cancel()
        state.update { it.copy(recording = null, error = null) }
    }

    fun clearError() {
        state.update { it.copy(error = null) }
    }

    fun permissionDenied() {
        state.update { it.copy(error = VoiceMessageError.Localized(R.string.voice_record_permission_denied)) }
    }

    fun clearNotice() {
        state.update { it.copy(notice = null) }
    }

    private fun releaseCapture(): Boolean {
        if (!ownsCapture) return false
        ownsCapture = false
        timerJob?.cancel()
        timerJob = null
        activityTracker.setRecording(false)
        return true
    }

    private companion object {
        const val MAX_RECORDING_MS = 30L * 60L * 1_000L
    }
}
