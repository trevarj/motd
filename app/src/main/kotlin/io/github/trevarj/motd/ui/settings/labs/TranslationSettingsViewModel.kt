package io.github.trevarj.motd.ui.settings.labs

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiLabsException
import io.github.trevarj.motd.ai.translation.GoogleLanguagePackState
import io.github.trevarj.motd.ai.translation.TranslationBenchmarkResult
import io.github.trevarj.motd.ai.translation.TranslationDirection
import io.github.trevarj.motd.ai.translation.TranslationDownload
import io.github.trevarj.motd.ai.translation.TranslationRepository
import io.github.trevarj.motd.ai.translation.TranslationSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal sealed interface TranslationSettingsAction {
    data object RetryLoad : TranslationSettingsAction

    data class SelectGoogle(
        val selected: Boolean,
    ) : TranslationSettingsAction

    data class SetGoogleTarget(
        val language: String,
        val forDraft: Boolean,
    ) : TranslationSettingsAction

    data object CheckGooglePacks : TranslationSettingsAction

    data class ChangeGooglePack(
        val language: String,
        val remove: Boolean,
    ) : TranslationSettingsAction

    data class SetEnabled(
        val enabled: Boolean,
    ) : TranslationSettingsAction

    data class SetScope(
        val direction: TranslationDirection?,
        val forDraft: Boolean,
    ) : TranslationSettingsAction

    data class SetShowTools(
        val show: Boolean,
    ) : TranslationSettingsAction

    data class Install(
        val directions: List<TranslationDirection>,
    ) : TranslationSettingsAction

    data class CancelInstall(
        val direction: TranslationDirection,
    ) : TranslationSettingsAction

    data class Remove(
        val direction: TranslationDirection,
    ) : TranslationSettingsAction

    data class Benchmark(
        val direction: TranslationDirection,
    ) : TranslationSettingsAction

    data object CancelBenchmark : TranslationSettingsAction

    data object DismissError : TranslationSettingsAction
}

internal data class TranslationSettingsUiState(
    val settings: TranslationSettings = TranslationSettings(),
    val googlePacks: GoogleLanguagePackState? = null,
    val download: TranslationDownload? = null,
    val pending: Set<TranslationDirection> = emptySet(),
    val installing: TranslationDirection? = null,
    val removing: Set<TranslationDirection> = emptySet(),
    val packErrors: Map<TranslationDirection, Int> = emptyMap(),
    val benchmarking: TranslationDirection? = null,
    val benchmarks: Map<TranslationDirection, List<TranslationBenchmarkResult>> = emptyMap(),
    val benchmarkError: TranslationDirection? = null,
    @StringRes val settingsError: Int? = null,
)

@HiltViewModel
internal class TranslationSettingsViewModel
    @Inject
    constructor(
        private val repository: TranslationRepository,
    ) : ViewModel() {
        private val operations = MutableStateFlow(TranslationSettingsUiState())
        private var installJob: Job? = null
        private var benchmarkJob: Job? = null

        val packs get() = repository.packs
        val supported get() = repository.supported
        val state =
            combine(repository.state, repository.download, repository.googlePacks?.state ?: flowOf(null), operations) { settings, download, googlePacks, ui ->
                ui.copy(settings = settings, download = download, googlePacks = googlePacks)
            }.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                TranslationSettingsUiState(settings = repository.state.value, download = repository.download.value, googlePacks = repository.googlePacks?.state?.value),
            )

        fun dispatch(action: TranslationSettingsAction) {
            when (action) {
                TranslationSettingsAction.RetryLoad -> repository.retryLoad()
                is TranslationSettingsAction.SelectGoogle -> save { repository.selectGoogle(action.selected) }
                is TranslationSettingsAction.SetGoogleTarget -> save { repository.setGoogleTarget(action.language, action.forDraft) }
                TranslationSettingsAction.CheckGooglePacks -> viewModelScope.launch { repository.googlePacks?.refresh() }
                is TranslationSettingsAction.ChangeGooglePack -> repository.googlePacks?.change(action.language, action.remove)
                is TranslationSettingsAction.SetEnabled -> save { repository.setEnabled(action.enabled) }
                is TranslationSettingsAction.SetScope -> save { repository.setScope(action.direction, action.forDraft) }
                is TranslationSettingsAction.SetShowTools -> save { repository.setShowToolsAfterDictation(action.show) }
                is TranslationSettingsAction.Install -> install(action.directions)
                is TranslationSettingsAction.CancelInstall -> cancelInstall(action.direction)
                is TranslationSettingsAction.Remove -> remove(action.direction)
                is TranslationSettingsAction.Benchmark -> benchmark(action.direction)
                TranslationSettingsAction.CancelBenchmark -> benchmarkJob?.cancel()
                TranslationSettingsAction.DismissError -> operations.update { it.copy(settingsError = null) }
            }
        }

        private fun save(operation: suspend () -> Unit) {
            operations.update { it.copy(settingsError = null) }
            viewModelScope.launch {
                attempt(onFailure = {
                    operations.update { it.copy(settingsError = R.string.ai_translation_settings_error_save) }
                }, operation = operation)
            }
        }

        private fun install(directions: List<TranslationDirection>) {
            if (operations.value.pending.isNotEmpty()) return
            operations.update { it.copy(pending = directions.toSet(), packErrors = it.packErrors - directions) }
            viewModelScope.launch {
                while (true) {
                    val direction = operations.value.pending.firstOrNull() ?: break
                    operations.update { it.copy(installing = direction) }
                    val job =
                        launch {
                            attempt(onFailure = { failure ->
                                val message = (failure as? AiLabsException)?.aiLabsMessage() ?: R.string.ai_translation_settings_error_download
                                operations.update { it.copy(packErrors = it.packErrors + (direction to message)) }
                            }) { repository.install(direction) }
                        }
                    installJob = job
                    job.join()
                    installJob = null
                    operations.update { it.copy(installing = null, pending = it.pending - direction) }
                }
            }
        }

        private fun cancelInstall(direction: TranslationDirection) {
            if (operations.value.installing == direction) {
                installJob?.cancel()
            } else {
                operations.update { it.copy(pending = it.pending - direction) }
            }
        }

        private fun remove(direction: TranslationDirection) {
            val current = operations.value
            if (direction in current.removing || current.benchmarking == direction) return
            operations.update { it.copy(removing = it.removing + direction, packErrors = it.packErrors - direction) }
            viewModelScope.launch {
                try {
                    attempt(onFailure = {
                        operations.update { it.copy(packErrors = it.packErrors + (direction to R.string.ai_translation_settings_error_remove)) }
                    }) {
                        repository.remove(direction)
                        operations.update { it.copy(benchmarks = it.benchmarks - direction, benchmarkError = it.benchmarkError.takeUnless { failed -> failed == direction }) }
                    }
                } finally {
                    operations.update { it.copy(removing = it.removing - direction) }
                }
            }
        }

        private fun benchmark(direction: TranslationDirection) {
            val current = operations.value
            if (current.benchmarking != null || direction in current.removing) return
            operations.update { it.copy(benchmarking = direction, benchmarkError = null) }
            benchmarkJob =
                viewModelScope.launch {
                    try {
                        attempt(onFailure = { operations.update { it.copy(benchmarkError = direction) } }) {
                            val results = repository.runBenchmark(direction)
                            operations.update { it.copy(benchmarks = it.benchmarks + (direction to results)) }
                        }
                    } finally {
                        operations.update { it.copy(benchmarking = null) }
                    }
                }
        }

        private suspend fun attempt(
            onFailure: (Exception) -> Unit,
            operation: suspend () -> Unit,
        ) {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onFailure(failure)
            }
        }
    }
