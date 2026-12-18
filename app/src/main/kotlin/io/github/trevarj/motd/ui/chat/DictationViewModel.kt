package io.github.trevarj.motd.ui.chat

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.ai.AiExecutionCoordinator
import io.github.trevarj.motd.ai.AiFeature
import io.github.trevarj.motd.ai.AiLabsRepository
import io.github.trevarj.motd.ai.AiLabsState
import io.github.trevarj.motd.ai.AiModelCapability
import io.github.trevarj.motd.ai.TranscriptionSettings
import io.github.trevarj.motd.ai.assignedModelId
import io.github.trevarj.motd.ai.isModelReadyFor
import io.github.trevarj.motd.ai.transcriptionSettingsFor
import io.github.trevarj.motd.ai.whisper.DictationUpdate
import io.github.trevarj.motd.audio.AudioActivityTracker
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.DictationPcmCapture
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.audio.VoicePrefs
import io.github.trevarj.motd.service.AppVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface DictationState {
    data object Idle : DictationState

    data class Listening(
        val committed: String,
        val partial: String,
    ) : DictationState {
        val text = committed + partial
    }

    data class Finishing(
        val text: String,
    ) : DictationState

    class Releasing internal constructor() : DictationState

    data class Finished(
        val text: String,
    ) : DictationState

    data object Failed : DictationState
}

@MainThread
internal suspend fun releaseDictationForVoice(
    state: MutableStateFlow<DictationState>,
    capture: Job,
    onReleased: () -> Unit,
) {
    val release = DictationState.Releasing()
    state.value = release
    try {
        capture.cancelAndJoin()
        if (state.value === release) onReleased()
    } finally {
        state.compareAndSet(release, DictationState.Idle)
    }
}

@HiltViewModel
class DictationViewModel
    @Inject
    constructor(
        private val repository: AiLabsRepository,
        private val coordinator: AiExecutionCoordinator,
        private val microphone: DictationPcmCapture,
        private val visibility: AppVisibility,
        private val playbackController: AudioPlaybackController,
        private val activityTracker: AudioActivityTracker,
        private val voicePrefs: VoicePrefs,
    ) : ViewModel() {
        private val _available = MutableStateFlow(repository.state.value.dictationConfiguration() != null)
        val available: StateFlow<Boolean> = _available.asStateFlow()

        private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
        val state: StateFlow<DictationState> = _state.asStateFlow()

        private class Session(
            val configuration: DictationConfiguration,
        ) {
            val stop = CompletableDeferred<Unit>()
        }

        private var session: Session? = null
        private var captureJob: Job? = null

        init {
            viewModelScope.launch {
                repository.state.collect { aiState ->
                    val configuration = aiState.dictationConfiguration()
                    _available.value = configuration != null
                    if (session?.let { it.configuration != configuration } == true) cancel()
                }
            }
            viewModelScope.launch {
                visibility.onScreen.collect { visible -> if (!visible) cancel() }
            }
        }

        @MainThread
        internal fun start(onAccepted: () -> Unit) {
            if (_state.value != DictationState.Idle || captureJob?.isCompleted == false || !visibility.onScreen.value) return
            val configuration = repository.state.value.dictationConfiguration() ?: return
            onAccepted()
            val active = Session(configuration)
            playbackController.pause()
            activityTracker.stopReadingBeforeRecording()
            session = active
            val job =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val text =
                            coordinator.dictate(
                                modelId = configuration.modelId,
                                modelFile = repository.modelFile(configuration.modelId),
                                capability = configuration.capability,
                                settings = configuration.settings,
                                isAuthorized = { isConfigurationCurrent(configuration) },
                                capture = { emit ->
                                    microphone.capture(active.stop, emit) {
                                        viewModelScope.launch {
                                            if (session === active) voicePrefs.rememberInputMode(VoiceInputMode.DICTATION)
                                        }
                                    }
                                },
                            ) { update ->
                                viewModelScope.launch { showUpdate(active, update) }
                            }
                        if (session === active) {
                            if (isConfigurationCurrent(configuration) && active.stop.isCompleted) {
                                _state.value = DictationState.Finished(text)
                            } else {
                                cancel()
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        if (session === active) cancel()
                        throw cancelled
                    } catch (_: Exception) {
                        if (session === active) {
                            if (isConfigurationCurrent(configuration)) _state.value = DictationState.Failed else cancel()
                        }
                    }
                }
            captureJob = job
            _state.value = DictationState.Listening("", "")
            job.start()
        }

        @MainThread
        fun stop() {
            val listening = _state.value as? DictationState.Listening ?: return
            _state.value = DictationState.Finishing(listening.text)
            session?.stop?.complete(Unit)
        }

        @MainThread
        fun cancel() {
            session = null
            captureJob?.cancel()
            _state.value = DictationState.Idle
        }

        internal val captureReleased: Boolean get() = captureJob?.isCompleted != false

        @MainThread
        internal suspend fun switchToVoice(start: () -> Unit) {
            val capture = captureJob ?: return
            if (_state.value !is DictationState.Listening) return
            session = null
            releaseDictationForVoice(_state, capture) {
                if (visibility.onScreen.value) start()
            }
        }

        @MainThread
        fun consumeResult() {
            if (_state.value is DictationState.Finished || _state.value == DictationState.Failed) cancel()
        }

        private fun showUpdate(
            active: Session,
            update: DictationUpdate,
        ) {
            if (session !== active || !isConfigurationCurrent(active.configuration)) return
            when (_state.value) {
                is DictationState.Listening -> _state.value = DictationState.Listening(update.committed, update.partial)
                is DictationState.Finishing -> _state.value = DictationState.Finishing(update.text)
                else -> Unit
            }
        }

        private fun isConfigurationCurrent(configuration: DictationConfiguration): Boolean = visibility.onScreen.value && repository.state.value.dictationConfiguration() == configuration
    }

internal data class DictationConfiguration(
    val modelId: String,
    val capability: AiModelCapability,
    val settings: TranscriptionSettings,
)

internal fun AiLabsState.dictationConfiguration(): DictationConfiguration? {
    if (AiFeature.DICTATION !in enabledFeatures) return null
    val id = assignedModelId(AiFeature.DICTATION) ?: return null
    val model = models.firstOrNull { it.id == id } ?: return null
    if (!isModelReadyFor(model, AiFeature.DICTATION)) return null
    val settings = checkNotNull(transcriptionSettingsFor(model.id))
    return DictationConfiguration(model.id, model.capabilities.single(), settings)
}
