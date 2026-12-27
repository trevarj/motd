package io.github.trevarj.motd.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.sync.HistoryMeasurement
import io.github.trevarj.motd.data.sync.HistoryPrunerImpl
import io.github.trevarj.motd.data.sync.HistoryResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistorySettingsViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val historyPruner: HistoryPrunerImpl,
    ) : ViewModel() {
        val settings = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
        val maintenance = historyPruner.maintenance
        private val refreshes = MutableStateFlow(0)

        @OptIn(ExperimentalCoroutinesApi::class)
        val measurement =
            combine(
                maintenance.map { it.revision to (it.progress == null) }.distinctUntilChanged(),
                refreshes,
            ) { (_, idle), _ -> idle }
                .transformLatest<Boolean, HistoryMeasurement?> { idle ->
                    if (idle) {
                        emit(null)
                        emit(historyPruner.measure())
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

        private val errors = MutableSharedFlow<Int>()
        val saveErrors = errors.asSharedFlow()

        fun refresh() = refreshes.update { it + 1 }

        fun applyLimits(policy: HistoryPolicy): Boolean = historyPruner.applyLimits(policy)

        fun compactDatabase(): Boolean = historyPruner.compact()

        fun retry(result: HistoryResult): Boolean = historyPruner.retry(result)

        fun dismiss(result: HistoryResult) = historyPruner.dismiss(result)

        fun setHistorySyncMode(mode: HistorySyncMode) = save(R.string.settings_history_sync_write_failed) { settingsRepository.setHistorySyncMode(mode) }

        fun setAutoCompactMb(mb: Int) {
            if (maintenance.value.progress == null) {
                save(R.string.history_auto_save_failed) { settingsRepository.setAutoCompactMb(mb) }
            }
        }

        private fun save(
            failure: Int,
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    errors.emit(failure)
                }
            }
        }
    }
