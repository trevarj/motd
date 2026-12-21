package io.github.trevarj.motd.ui.saved

import android.database.SQLException
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.AudioActivityTracker
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.CompletedVoiceRecording
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.VoicePrefs
import io.github.trevarj.motd.audio.VoiceRecorder
import io.github.trevarj.motd.data.saved.SavedVoiceNote
import io.github.trevarj.motd.data.saved.SavedVoiceNotesRepository
import io.github.trevarj.motd.ui.chat.VoiceMessageError
import io.github.trevarj.motd.ui.chat.VoiceMessageUiState
import io.github.trevarj.motd.ui.chat.VoiceRecordingSession
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
internal class SavedVoiceNotesViewModel
    @Inject
    constructor(
        private val repository: SavedVoiceNotesRepository,
        recorder: VoiceRecorder,
        prefs: VoicePrefs,
        activityTracker: AudioActivityTracker,
        private val playbackController: AudioPlaybackController,
    ) : ViewModel() {
        private val _state = MutableStateFlow(VoiceMessageUiState())
        val state: StateFlow<VoiceMessageUiState> = _state.asStateFlow()
        val playbackState: StateFlow<AudioPlaybackState> = playbackController.state
        private val capture =
            VoiceRecordingSession(viewModelScope, _state, recorder, prefs, activityTracker, playbackController) { config ->
                if (config.encryptionDefault || config.rememberedDestination != null) {
                    config.copy(encryptionDefault = false, rememberedDestination = null)
                } else {
                    config
                }
            }
        val lastInputMode: StateFlow<VoiceInputMode> = capture.lastInputMode
        val notes: Flow<List<SavedVoiceNote>> = repository.notes
        private val savedIds = Channel<String>(Channel.UNLIMITED)
        val savedId: Flow<String> = savedIds.receiveAsFlow()
        private val deleting = mutableSetOf<String>()
        private var cleared = false

        fun startRecording(locked: Boolean) = capture.start(locked)

        fun stopRecording() = capture.stop()

        fun cancelRecording() = capture.cancel()

        fun lockRecording() = capture.lock()

        fun stopForBackground() = capture.stop()

        fun recordingPermissionDenied() = capture.permissionDenied()

        fun clearError() = capture.clearError()

        fun clearNotice() = capture.clearNotice()

        fun deleteStaged() {
            if (_state.value.sending) return
            discardStaged()
            clearError()
        }

        fun saveStaged() {
            val current = _state.value
            val staged = current.staged ?: return
            if (current.sending) return
            _state.value = current.copy(sending = true, error = null)
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                // The repository copies our file. Keep it alive until the commit or rollback finishes,
                // even if clearing this ViewModel cancels its scope during the save.
                withContext(NonCancellable) {
                    var saved: SavedVoiceNote? = null
                    try {
                        storageAction(R.string.saved_notes_save_failed) {
                            saved =
                                repository.save(
                                    CompletedVoiceRecording(
                                        file = staged.file,
                                        durationMs = staged.durationMs,
                                        mimeType = staged.mimeType,
                                        extension = staged.extension,
                                        sizeBytes = staged.sizeBytes,
                                        waveform = staged.waveform,
                                    ),
                                )
                        }
                    } finally {
                        if (saved != null || cleared) discardStaged()
                        _state.update { it.copy(sending = false) }
                    }
                    saved?.let { savedIds.trySend(it.id) }
                }
            }
        }

        fun delete(note: SavedVoiceNote) {
            val id = attachment(note).playbackId
            if (!deleting.add(id)) return
            playbackController.dismiss(id)
            clearError()
            viewModelScope.launch {
                try {
                    storageAction(R.string.saved_notes_delete_failed) { repository.delete(note) }
                } finally {
                    deleting.remove(id)
                }
            }
        }

        fun attachment(note: SavedVoiceNote): AudioAttachment = repository.attachment(note)

        fun togglePlayback(attachment: AudioAttachment) {
            if (canPlay(attachment)) playbackController.toggle(AudioPlaybackRequest(attachment, networkId = null))
        }

        fun seekPlayback(
            attachment: AudioAttachment,
            positionMs: Long,
        ) {
            if (canPlay(attachment)) playbackController.seekTo(attachment.playbackId, positionMs)
        }

        override fun onCleared() {
            cleared = true
            savedIds.close()
            capture.cancel()
            if (_state.value.sending) {
                _state.value.staged?.let { playbackController.dismiss(it.playbackId) }
            } else {
                discardStaged()
            }
        }

        private fun canPlay(attachment: AudioAttachment): Boolean = attachment.url.startsWith("file:/") && attachment.playbackId !in deleting

        private fun discardStaged() {
            val staged = _state.value.staged ?: return
            playbackController.dismiss(staged.playbackId)
            staged.file.delete()
            _state.update { it.copy(staged = null) }
        }

        private suspend inline fun storageAction(
            @StringRes message: Int,
            action: () -> Unit,
        ) {
            try {
                action()
            } catch (failure: Exception) {
                when (failure) {
                    is IOException, is SQLException, is SecurityException -> {
                        if (!cleared) _state.update { it.copy(error = VoiceMessageError.Localized(message)) }
                    }

                    else -> {
                        throw failure
                    }
                }
            }
        }
    }
