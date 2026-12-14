package io.github.trevarj.motd.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.data.prefs.FoolAccountStore
import io.github.trevarj.motd.data.prefs.FoolNickRenamer
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.repo.NetworkRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Which curated nick list a [ManageNicksScreen] instance is editing. */
enum class NickListKind { FRIENDS, FOOLS, COLORS }

data class ManageNicksUiState(
    val kind: NickListKind = NickListKind.FRIENDS,
    val nicks: List<String> = emptyList(), // sorted ascending
    val overrides: Map<String, Int> = emptyMap(), // COLORS: nick -> hue or tagged exact color
    val foolsMode: FoolsMode = FoolsMode.DIMMED,
    val foolPreferences: Map<String, FoolPreferences> = emptyMap(),
    val foolAccounts: List<ManageFoolAccount> = emptyList(),
)

data class ManageFoolAccount(
    val networkId: Long,
    val networkName: String,
    val account: String,
    val preferences: FoolPreferences,
) {
    val key = "account:$networkId:$account"
}

/**
 * Backs all three manage-nick routes (friends / fools / nick-color overrides). The route picks the
 * [NickListKind] via [init]; the exposed [state] maps the settings flow accordingly and the
 * add/remove/setHue actions route to the matching [SettingsRepository] method.
 */
@HiltViewModel
class ManageNicksViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val foolNickRenamer: FoolNickRenamer,
        private val foolAccountStore: FoolAccountStore,
        private val networkRepository: NetworkRepository,
    ) : ViewModel() {
        private val kind = MutableStateFlow(NickListKind.FRIENDS)
        private val foolPreferencesEditor = FoolPreferencesEditor(settingsRepository)

        fun init(kind: NickListKind) {
            this.kind.value = kind
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        val state: StateFlow<ManageNicksUiState> =
            kind
                .flatMapLatest { k ->
                    when (k) {
                        NickListKind.FRIENDS -> {
                            settingsRepository.settings.map { ManageNicksUiState(k, it.friends.sorted()) }
                        }

                        NickListKind.FOOLS -> {
                            combine(settingsRepository.settings, networkRepository.observeNetworks()) { settings, networks ->
                                ManageNicksUiState(
                                    kind = k,
                                    nicks = settings.fools.sorted(),
                                    foolsMode = settings.foolsMode,
                                    foolPreferences = settings.foolPreferences,
                                    foolAccounts =
                                        buildList {
                                            for (network in networks) {
                                                val entries = settings.foolAccounts[network.id] ?: continue
                                                for ((account, preferences) in entries) {
                                                    add(ManageFoolAccount(network.id, network.name, account, preferences))
                                                }
                                            }
                                            sortWith(compareBy(ManageFoolAccount::networkName, ManageFoolAccount::account))
                                        },
                                )
                            }
                        }

                        NickListKind.COLORS -> {
                            settingsRepository.settings.map { settings ->
                                ManageNicksUiState(
                                    kind = k,
                                    nicks = settings.nickColorOverrides.keys.sorted(),
                                    overrides = settings.nickColorOverrides,
                                )
                            }
                        }
                    }
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = ManageNicksUiState(),
                )

        fun add(nick: String) =
            viewModelScope.launch {
                when (kind.value) {
                    NickListKind.FRIENDS -> settingsRepository.setFriend(nick, true)
                    NickListKind.FOOLS -> settingsRepository.setFool(nick, true)
                    NickListKind.COLORS -> Unit // override set once a swatch is picked
                }
            }

        fun remove(nick: String) =
            viewModelScope.launch {
                when (kind.value) {
                    NickListKind.FRIENDS -> settingsRepository.setFriend(nick, false)
                    NickListKind.FOOLS -> settingsRepository.setFool(nick, false)
                    NickListKind.COLORS -> settingsRepository.setNickColorOverride(nick, null)
                }
            }

        fun setColor(
            nick: String,
            value: Int,
        ) = viewModelScope.launch {
            settingsRepository.setNickColorOverride(nick, value)
        }

        suspend fun renameFool(
            nick: String,
            replacement: String,
        ): Boolean = foolPreferencesEditor.rename(nick, replacement, foolNickRenamer)

        fun removeFoolAccount(
            networkId: Long,
            account: String,
        ) = viewModelScope.launch { foolAccountStore.setFoolAccount(networkId, account, enabled = false) }

        fun updateFoolAccount(
            networkId: Long,
            account: String,
            transform: (FoolPreferences) -> FoolPreferences,
        ) = viewModelScope.launch { foolAccountStore.updateFoolAccount(networkId, account, transform) }

        fun updateFoolPreferences(
            nick: String,
            transform: (FoolPreferences) -> FoolPreferences,
        ) = viewModelScope.launch {
            foolPreferencesEditor.update(nick, transform = transform)
        }
    }
