package io.github.trevarj.motd.ui.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.data.prefs.ReleaseUpdateRepository
import io.github.trevarj.motd.data.prefs.StableAppVersion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

internal data class ReleaseUpdateUiState(
    val hasChecked: Boolean = false,
    val availableVersion: String? = null,
    val checking: Boolean = false,
    val failed: Boolean = false,
)

@HiltViewModel
internal class ReleaseUpdateViewModel
    @Inject
    constructor(
        private val repository: ReleaseUpdateRepository,
    ) : ViewModel() {
        private enum class Check { Idle, Checking, Failed }

        private val installed = if (BuildConfig.MOTD_PLAY) null else StableAppVersion.installed(BuildConfig.VERSION_NAME)
        private val check = MutableStateFlow(Check.Idle)

        val state: StateFlow<ReleaseUpdateUiState> =
            combine(repository.latest, check) { latest, status ->
                val available = latest?.takeIf { installed != null && it > installed }
                ReleaseUpdateUiState(
                    hasChecked = latest != null && installed != null,
                    availableVersion = available?.toString(),
                    checking = status == Check.Checking,
                    failed = status == Check.Failed,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReleaseUpdateUiState())

        fun checkForUpdates() {
            if (BuildConfig.MOTD_PLAY || check.value == Check.Checking) return
            if (installed == null) {
                check.value = Check.Failed
                return
            }
            check.value = Check.Checking
            viewModelScope.launch {
                check.value =
                    try {
                        repository.checkForUpdate()
                        Check.Idle
                    } catch (_: IOException) {
                        Check.Failed
                    }
            }
        }
    }
