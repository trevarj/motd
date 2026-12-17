package io.github.trevarj.motd.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.ui.components.ComposerDictationActions
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class ChatDictationUi(
    val available: StateFlow<Boolean>,
    val foreground: Boolean,
    val state: StateFlow<DictationState>,
    val start: () -> Unit,
    val stop: () -> Unit,
    val cancel: () -> Unit,
    val consumeResult: () -> Unit,
    val lastVoiceInputMode: VoiceInputMode = VoiceInputMode.MESSAGE,
    val onSwitchToVoiceRecording: (() -> Unit)? = null,
    val draftTools: DictationDraftToolSettings? = null,
)

internal class DictationProjection(
    val actions: ComposerDictationActions?,
    val active: Boolean,
    val showDraftTools: Boolean,
    val dismissDraftTools: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberDictationProjection(
    bufferId: Long?,
    dictation: ChatDictationUi,
    value: TextFieldValue,
    eligible: Boolean,
    snackbar: SnackbarHostState,
    replyToId: Long? = null,
    offerDraftTools: Boolean = false,
    onSwitchToVoiceRecording: (() -> Unit)? = null,
    onCommit: (TextFieldValue) -> Unit,
): DictationProjection {
    val context = LocalContext.current
    val latestResources by rememberUpdatedState(LocalResources.current)
    val scope = rememberCoroutineScope()
    var anchor by remember(bufferId, replyToId) { mutableStateOf<TextFieldValue?>(null) }
    var awaitingPermission by remember(bufferId, replyToId) { mutableStateOf(false) }
    var grantedPermission by remember(bufferId, replyToId) { mutableStateOf(false) }
    var offeredDraft by remember(bufferId, replyToId) { mutableStateOf<String?>(null) }
    val latestDictation by rememberUpdatedState(dictation)
    val available by dictation.available.collectAsStateWithLifecycle()
    val state by dictation.state.collectAsStateWithLifecycle()
    val modelAvailable = eligible && available
    val foreground = dictation.foreground
    val displayedState = state
    val toolsEligible = modelAvailable && foreground && offerDraftTools

    fun dismissDraftTools() {
        offeredDraft = null
    }

    fun cancel() {
        dismissDraftTools()
        anchor = null
        awaitingPermission = false
        grantedPermission = false
        dictation.cancel()
    }

    fun startSession(): Boolean {
        dictation.start()
        val accepted = dictation.state.value is DictationState.Listening
        if (!accepted) anchor = null
        return accepted
    }

    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (awaitingPermission) {
                awaitingPermission = false
                if (granted) {
                    grantedPermission = true
                } else {
                    anchor = null
                    scope.launch { snackbar.showSnackbar(latestResources.getString(R.string.voice_record_permission_denied)) }
                }
            }
        }
    DisposableEffect(bufferId, replyToId) {
        onDispose { latestDictation.cancel() }
    }
    LaunchedEffect(toolsEligible, value.text) {
        if (!toolsEligible || offeredDraft != value.text) dismissDraftTools()
    }
    LaunchedEffect(modelAvailable, value.text, anchor?.text) {
        if (anchor != null && (!modelAvailable || anchor?.text != value.text)) cancel()
    }
    LaunchedEffect(grantedPermission, foreground, modelAvailable) {
        if (grantedPermission && foreground) {
            grantedPermission = false
            if (modelAvailable && anchor?.text == value.text && displayedState == DictationState.Idle) {
                startSession()
            }
        }
    }
    LaunchedEffect(displayedState) {
        when (displayedState) {
            is DictationState.Finished -> {
                val base = anchor
                anchor = null
                dictation.consumeResult()
                if (base != null && base.text == value.text && modelAvailable && foreground && displayedState.text.isNotBlank()) {
                    val committed = base.insertDictation(displayedState.text)
                    onCommit(committed)
                    if (toolsEligible) offeredDraft = committed.text
                }
            }

            DictationState.Failed -> {
                anchor = null
                dictation.consumeResult()
                snackbar.showSnackbar(latestResources.getString(R.string.composer_dictation_failed))
            }

            else -> {
                Unit
            }
        }
    }

    val listening = displayedState is DictationState.Listening
    val finishing = displayedState is DictationState.Finishing || (displayedState is DictationState.Finished && anchor != null)
    val active = listening || finishing
    // Back belongs to the IME first; only a subsequent Back discards the session.
    BackHandler(enabled = active && !WindowInsets.isImeVisible, onBack = ::cancel)
    val latestText =
        when (displayedState) {
            is DictationState.Listening -> displayedState.text
            is DictationState.Finishing -> displayedState.text
            is DictationState.Finished -> displayedState.text
            else -> ""
        }
    val base = anchor?.takeIf { active && it.text == value.text }
    val preview = remember(base, latestText) { base?.takeIf { latestText.isNotBlank() }?.insertDictation(latestText) }
    val partial = (displayedState as? DictationState.Listening)?.partial
    val provisionalText = if (base != null && partial != null) remember(partial) { partial.trim() } else ""
    val actions =
        if (!modelAvailable && !active) {
            null
        } else {
            ComposerDictationActions(
                onStart = {
                    if (modelAvailable && foreground && dictation.state.value == DictationState.Idle && !awaitingPermission && !grantedPermission) {
                        dismissDraftTools()
                        anchor = value.copy(composition = null)
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            startSession()
                        } else {
                            awaitingPermission = true
                            permission.launch(Manifest.permission.RECORD_AUDIO)
                            // A later grant starts hands-free, never a hold on the old pointer.
                            false
                        }
                    } else {
                        false
                    }
                },
                onStop = { if (dictation.state.value is DictationState.Listening) dictation.stop() },
                onCancel = ::cancel,
                listening = listening,
                finishing = finishing,
                provisionalText = provisionalText,
                preview = preview,
                onSwitchToVoice =
                    if (listening && modelAvailable && foreground && onSwitchToVoiceRecording != null) {
                        {
                            if (dictation.state.value is DictationState.Listening) {
                                cancel()
                                onSwitchToVoiceRecording()
                            }
                        }
                    } else {
                        null
                    },
            )
        }
    return DictationProjection(actions, active, toolsEligible && !active && offeredDraft == value.text, ::dismissDraftTools)
}

internal fun TextFieldValue.insertDictation(spokenText: String): TextFieldValue {
    val spoken = spokenText.trim()
    if (spoken.isEmpty()) return this
    val start = selection.min
    val end = selection.max
    val left = text.getOrNull(start - 1)
    val right = text.getOrNull(end)
    val leftSpace = left != null && !left.isWhitespace() && left !in "([{«“‘" && spoken.first() !in ".,!?;:)]}»”’…"
    val rightSpace = right != null && !right.isWhitespace() && right !in ".,!?;:)]}»”’…" && spoken.last() !in "([{«“‘"
    val insertEnd = start + spoken.length + if (leftSpace) 1 else 0
    return TextFieldValue(
        text =
            buildString(text.length - (end - start) + spoken.length + (if (leftSpace) 1 else 0) + (if (rightSpace) 1 else 0)) {
                append(text, 0, start)
                if (leftSpace) append(' ')
                append(spoken)
                if (rightSpace) append(' ')
                append(text, end, text.length)
            },
        selection = TextRange(insertEnd),
    )
}
