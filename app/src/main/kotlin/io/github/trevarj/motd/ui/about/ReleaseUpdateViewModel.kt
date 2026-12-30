package io.github.trevarj.motd.ui.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Lazy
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
import java.util.Optional
import javax.inject.Inject

internal sealed interface ReleaseUpdateUiState

internal data class GitHubUpdate(
    val hasChecked: Boolean = false,
    val availableVersion: String? = null,
    val checking: Boolean = false,
    val failed: Boolean = false,
) : ReleaseUpdateUiState

@HiltViewModel
internal class ReleaseUpdateViewModel
    @Inject
    constructor(
        private val repository: Lazy<ReleaseUpdateRepository>,
        flexibleUpdates: Optional<FlexibleUpdates>,
    ) : ViewModel() {
        private enum class Check { Idle, Checking, Failed }

        val play = if (BuildConfig.MOTD_PLAY) flexibleUpdates.get() else null
        private val installed = if (play == null) StableAppVersion.installed(BuildConfig.VERSION_NAME) else null
        private val check = MutableStateFlow(Check.Idle)

        val state: StateFlow<ReleaseUpdateUiState> =
            play?.state ?: combine(repository.get().latest, check) { latest, status ->
                val available = latest?.takeIf { installed != null && it > installed }
                GitHubUpdate(
                    hasChecked = latest != null && installed != null,
                    availableVersion = available?.toString(),
                    checking = status == Check.Checking,
                    failed = status == Check.Failed,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GitHubUpdate())

        fun checkForUpdates() {
            if (play != null) return play.check()
            if (check.value == Check.Checking) return
            if (installed == null) {
                check.value = Check.Failed
                return
            }
            check.value = Check.Checking
            viewModelScope.launch {
                check.value =
                    try {
                        repository.get().checkForUpdate()
                        Check.Idle
                    } catch (_: IOException) {
                        Check.Failed
                    }
            }
        }
    }
