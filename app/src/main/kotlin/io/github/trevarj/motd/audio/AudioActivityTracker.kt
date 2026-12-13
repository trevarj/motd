package io.github.trevarj.motd.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioActivityTracker
    @Inject
    constructor() {
        private val _recording = MutableStateFlow(false)
        val recording: StateFlow<Boolean> = _recording.asStateFlow()
        internal var stopIncomingReading: (() -> Unit)? = null
        private val recordingLock = Any()
        private var voiceRecording = false
        private var dictationRecording = false

        fun stopReadingBeforeRecording() {
            stopIncomingReading?.invoke()
        }

        fun setRecording(active: Boolean) {
            synchronized(recordingLock) {
                voiceRecording = active
                _recording.value = voiceRecording || dictationRecording
            }
        }

        internal fun setDictationRecording(active: Boolean) {
            synchronized(recordingLock) {
                dictationRecording = active
                _recording.value = voiceRecording || dictationRecording
            }
        }
    }
