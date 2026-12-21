package io.github.trevarj.motd.ui.saved

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.saved.SAVED_NOTE_MAX_LENGTH
import io.github.trevarj.motd.ui.chat.ChatDictationUi
import io.github.trevarj.motd.ui.chat.DictationProjection
import io.github.trevarj.motd.ui.chat.DictationViewModel
import io.github.trevarj.motd.ui.chat.LocalChatWindowActive
import io.github.trevarj.motd.ui.chat.VoiceRecordingPermissionGate
import io.github.trevarj.motd.ui.chat.rememberDictationProjection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

internal class SavedNoteCapture(
    val dictation: DictationProjection?,
    val lastInputMode: VoiceInputMode,
    val startRecording: (Boolean) -> Unit,
)

@Composable
internal fun rememberSavedNoteCapture(
    voiceViewModel: SavedVoiceNotesViewModel,
    dictationViewModel: DictationViewModel?,
    voiceAllowed: Boolean,
    dictationAllowed: Boolean,
    value: TextFieldValue,
    snackbar: SnackbarHostState,
    noticeId: Int?,
    onCommit: (TextFieldValue) -> Unit,
): SavedNoteCapture {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val windowActive = LocalChatWindowActive.current
    var resumed by remember { mutableStateOf(false) }
    val latestVoiceAllowed by rememberUpdatedState(voiceAllowed && windowActive)
    val foreground by rememberUpdatedState(resumed && windowActive)
    val lastInputMode by voiceViewModel.lastInputMode.collectAsStateWithLifecycle()
    val permissionGate =
        remember(context, voiceViewModel, dictationViewModel) {
            VoiceRecordingPermissionGate(
                permissionGranted = {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                },
                onStart = { locked ->
                    if (latestVoiceAllowed && dictationViewModel?.captureReleased != false) voiceViewModel.startRecording(locked)
                },
                onDenied = voiceViewModel::recordingPermissionDenied,
            )
        }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), permissionGate::onPermissionResult)
    val startRecording: (Boolean) -> Unit = { locked ->
        if (foreground && latestVoiceAllowed && permissionGate.start(locked)) permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    LifecycleResumeEffect(voiceViewModel, dictationViewModel, windowActive) {
        resumed = windowActive
        onPauseOrDispose {
            resumed = false
            voiceViewModel.stopForBackground()
            dictationViewModel?.cancel()
        }
    }
    val notice = noticeId?.let { stringResource(it) }
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            voiceViewModel.clearNotice()
        }
    }
    val projection =
        if (dictationViewModel == null) {
            null
        } else {
            val tooLong = stringResource(R.string.ai_error_input_too_long)
            val switchToVoice = {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    dictationViewModel.switchToVoice { startRecording(true) }
                }
                Unit
            }
            rememberDictationProjection(
                bufferId = null,
                dictation =
                    ChatDictationUi(
                        available = dictationViewModel.available,
                        foreground = foreground,
                        state = dictationViewModel.state,
                        start = {
                            val state = voiceViewModel.state.value
                            if (state.staged == null && !state.sending) {
                                dictationViewModel.start {
                                    if (state.recording != null) voiceViewModel.cancelRecording()
                                }
                            }
                        },
                        stop = dictationViewModel::stop,
                        cancel = dictationViewModel::cancel,
                        consumeResult = dictationViewModel::consumeResult,
                    ),
                value = value,
                eligible = dictationAllowed,
                snackbar = snackbar,
                onSwitchToVoiceRecording = switchToVoice.takeIf { voiceAllowed },
                onCommit = {
                    if (it.text.length <= SAVED_NOTE_MAX_LENGTH) onCommit(it) else scope.launch { snackbar.showSnackbar(tooLong) }
                },
            )
        }
    return SavedNoteCapture(projection, lastInputMode, startRecording)
}
