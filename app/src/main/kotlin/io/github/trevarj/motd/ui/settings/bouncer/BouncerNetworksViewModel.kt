package io.github.trevarj.motd.ui.settings.bouncer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bouncer.BouncerServCapabilities
import io.github.trevarj.motd.bouncer.BouncerServClient
import io.github.trevarj.motd.bouncer.BouncerServCommand
import io.github.trevarj.motd.bouncer.BouncerServCommands
import io.github.trevarj.motd.bouncer.BouncerServResult
import io.github.trevarj.motd.bouncer.ChannelCommandFields
import io.github.trevarj.motd.bouncer.NetworkCommandFields
import io.github.trevarj.motd.bouncer.UserCommandFields
import io.github.trevarj.motd.data.db.BouncerTranscriptRow
import io.github.trevarj.motd.data.db.MessageDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.ui.settings.SettingsMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BouncerNetworksUiState(
    val root: NetworkEntity? = null,
    val rootState: IrcClientState = IrcClientState.Disconnected,
    val rows: List<BouncerNetRow> = emptyList(),
    val capabilities: BouncerServCapabilities = BouncerServCapabilities(),
    val transcript: List<BouncerTranscriptRow> = emptyList(),
    val channels: List<BouncerChannelRow> = emptyList(),
    val loading: Boolean = false,
    val listingLoaded: Boolean = false,
    val listingFailed: Boolean = false,
    val probing: Boolean = false,
    val commandBusy: Boolean = false,
    val busyNetIds: Set<String> = emptySet(),
    val notice: SettingsMessage? = null,
    val error: SettingsMessage? = null,
    val pendingUserDeletion: PendingUserDeletion? = null,
) {
    val canAdminister: Boolean
        get() = rootState is IrcClientState.Ready && capabilities.verified && capabilities.administrator

    val canDeleteUser: Boolean
        get() = canAdminister && !commandBusy && capabilities.supports("user delete")
}

/**
 * soju control center. Machine-readable BOUNCER state remains authoritative for network identity;
 * BouncerServ supplies the guided account/channel/admin actions and the persistent console.
 */
@HiltViewModel
class BouncerNetworksViewModel
    @Inject
    constructor(
        private val networkRepository: NetworkRepository,
        private val connectionManager: ConnectionManager,
        private val bouncerServ: BouncerServClient,
        private val messageDao: MessageDao,
    ) : ViewModel() {
        private val _state = MutableStateFlow(BouncerNetworksUiState())
        val state: StateFlow<BouncerNetworksUiState> = _state.asStateFlow()

        private var rootNetworkId: Long = 0
        private var initialized = false
        private var autoImportPending = false
        private var listingGeneration = 0L

        fun init(
            rootNetworkId: Long,
            importAllByDefault: Boolean = false,
        ) {
            if (initialized) return
            initialized = true
            this.rootNetworkId = rootNetworkId
            autoImportPending = importAllByDefault
            viewModelScope.launch {
                val root = networkRepository.networkById(rootNetworkId)
                _state.update { current -> current.copy(root = root) }
                if (autoImportPending && _state.value.rootState is IrcClientState.Ready) refreshInline()
            }
            viewModelScope.launch {
                messageDao.observeBouncerTranscript(rootNetworkId).collectLatest { rows ->
                    _state.update { current -> current.copy(transcript = rows.asReversed()) }
                }
            }
            viewModelScope.launch {
                var readyRefresh: Job? = null
                connectionManager.connectionStates.collect { states ->
                    val connectionState = states[rootNetworkId] ?: IrcClientState.Disconnected
                    val previous = _state.value.rootState
                    if (connectionState == previous) return@collect
                    if (connectionState is IrcClientState.Ready) {
                        _state.update { it.copy(rootState = connectionState) }
                        if (previous !is IrcClientState.Ready) {
                            readyRefresh =
                                launch {
                                    refreshInline(showLoading = true)
                                    probeInline()
                                }
                        }
                    } else {
                        readyRefresh?.cancel()
                        ++listingGeneration
                        _state.update {
                            it.copy(
                                rootState = connectionState,
                                loading = false,
                                listingLoaded = false,
                                capabilities = BouncerServCapabilities(),
                                probing = false,
                                pendingUserDeletion = null,
                            )
                        }
                    }
                }
            }
        }

        fun connect() = viewModelScope.launch { connectionManager.connect(rootNetworkId) }

        fun disconnect() = viewModelScope.launch { connectionManager.disconnect(rootNetworkId) }

        fun clearFeedback() {
            _state.value = _state.value.copy(notice = null, error = null)
        }

        fun refresh() = viewModelScope.launch { refreshInline(showLoading = true) }

        fun probeCapabilities() = viewModelScope.launch { probeInline() }

        fun setNetworkShown(
            row: BouncerNetRow,
            shown: Boolean,
        ) = setShown(listOf(row), shown)

        fun setAllShown(shown: Boolean) = setShown(_state.value.rows, shown)

        private fun setShown(
            rows: List<BouncerNetRow>,
            shown: Boolean,
        ) = viewModelScope.launch {
            val root = _state.value.root ?: return@launch
            autoImportPending = false
            val children = networkRepository.childrenOf(root.id)
            val childrenByNetId = children.associateBy { it.bouncerNetId }
            for (row in rows) {
                val child = childrenByNetId[row.netId]
                if (child != null && child.hiddenLocally == shown) {
                    networkRepository.setBouncerChildShown(child.id, shown)
                }
            }
            if (shown) {
                missingBouncerChildren(root, rows, children).forEach { networkRepository.addNetwork(it) }
            }
            refreshInline()
        }

        fun createNetwork(fields: NetworkCommandFields) {
            buildAndExecute(refreshNetworks = true) { BouncerServCommands.networkCreate(fields) }
        }

        fun updateNetwork(
            row: BouncerNetRow,
            changed: NetworkCommandFields,
        ) {
            if (!listingIsCurrent(row)) return
            execute(BouncerServCommands.networkUpdate(row.name, changed), refreshNetworks = true)
        }

        fun deleteFromBouncer(row: BouncerNetRow) {
            if (_state.value.commandBusy) return
            viewModelScope.launch {
                _state.update { it.copy(commandBusy = true, notice = null, error = null) }
                val root = networkRepository.networkById(rootNetworkId)
                val listed = _state.value.rows.firstOrNull { it == row }
                val session = listed?.listingToken
                val result =
                    if (root?.role == NetworkRole.BOUNCER_ROOT && listed != null && session != null && listingIsCurrent(listed)) {
                        bouncerServ.deleteNetwork(root.id, listed.netId, session) { listingIsCurrent(listed) }
                    } else {
                        BouncerServResult.Disconnected("Delete soju network")
                    }
                if (result is BouncerServResult.Success && listed != null) {
                    val child = networkRepository.childrenOf(rootNetworkId).firstOrNull { it.bouncerNetId == listed.netId }
                    if (child != null && connectionManager.clientFor(rootNetworkId) === session) {
                        networkRepository.deleteNetwork(child.id)
                    }
                }
                _state.update {
                    when (result) {
                        is BouncerServResult.Success -> {
                            it.copy(
                                commandBusy = false,
                                rows = it.rows.filterNot { network -> network.netId == row.netId && network.listingToken === session },
                                notice = SettingsMessage.Resource(R.string.bouncer_delete_completed),
                            )
                        }

                        is BouncerServResult.Timeout -> {
                            it.copy(commandBusy = false, error = SettingsMessage.Resource(R.string.bouncer_delete_unconfirmed))
                        }

                        is BouncerServResult.Disconnected -> {
                            it.copy(commandBusy = false, error = SettingsMessage.Resource(R.string.bouncer_delete_disconnected))
                        }

                        is BouncerServResult.Failed -> {
                            it.copy(commandBusy = false, error = SettingsMessage.Resource(R.string.bouncer_delete_rejected, result.message))
                        }
                    }
                }
            }
        }

        private fun listingIsCurrent(row: BouncerNetRow): Boolean {
            val current = _state.value
            return current.rootState is IrcClientState.Ready &&
                current.listingLoaded && !current.listingFailed && row in current.rows &&
                connectionManager.clientFor(rootNetworkId) === row.listingToken
        }

        fun channelStatus(network: String) =
            executeWithResult(BouncerServCommands.channelStatus(network)) { result ->
                if (result is BouncerServResult.Success) {
                    _state.value = _state.value.copy(channels = parseChannelStatus(result.replies))
                }
            }

        fun createChannel(
            channel: String,
            network: String,
            fields: ChannelCommandFields,
        ) = execute(BouncerServCommands.channelCreate(channel, network, fields))

        fun updateChannel(
            channel: String,
            network: String,
            fields: ChannelCommandFields,
        ) = execute(BouncerServCommands.channelUpdate(channel, network, fields))

        fun deleteChannel(
            channel: String,
            network: String,
        ) = execute(BouncerServCommands.channelDelete(channel, network))

        fun updateAccount(
            nick: String?,
            realName: String?,
        ) = execute(BouncerServCommands.accountUpdate(nick, realName))

        fun saslStatus(network: String) = execute(BouncerServCommands.saslStatus(network))

        fun setSaslPlain(
            network: String,
            username: String,
            password: String,
        ) = execute(BouncerServCommands.saslSetPlain(network, username, password))

        fun resetSasl(network: String) = execute(BouncerServCommands.saslReset(network))

        fun generateCertFp(
            network: String,
            keyType: String,
        ) = execute(BouncerServCommands.certFpGenerate(network, keyType))

        fun showCertFp(network: String) = execute(BouncerServCommands.certFpFingerprint(network))

        fun userStatus(username: String?) = execute(BouncerServCommands.userStatus(username))

        fun createUser(
            username: String,
            password: String,
            administrator: Boolean,
            enabled: Boolean,
        ) = execute(BouncerServCommands.userCreate(username, password, administrator, enabled))

        fun updateUser(
            username: String?,
            changed: UserCommandFields,
        ) {
            val root = _state.value.root ?: return
            buildAndExecute {
                BouncerServCommands.userUpdate(
                    username = username,
                    currentUsername = root.username,
                    administrator = _state.value.capabilities.administrator,
                    changed = changed,
                )
            }
        }

        fun requestUserDeletion(username: String) {
            if (!_state.value.canDeleteUser) return
            val session = connectionManager.clientFor(rootNetworkId) ?: return
            executeWithResult(BouncerServCommands.userDelete(username)) { result ->
                val success = result as? BouncerServResult.Success ?: return@executeWithResult
                val token = extractUserDeletionToken(username, success.replies) ?: return@executeWithResult
                val current = _state.value
                if (current.canAdminister && current.capabilities.supports("user delete") && connectionManager.clientFor(rootNetworkId) === session) {
                    _state.update { it.copy(pendingUserDeletion = PendingUserDeletion(username, token)) }
                }
            }
        }

        fun confirmUserDeletion() {
            if (!_state.value.canDeleteUser) return
            val pending = _state.value.pendingUserDeletion ?: return
            _state.value = _state.value.copy(pendingUserDeletion = null)
            execute(BouncerServCommands.userDelete(pending.username, pending.token))
        }

        fun cancelUserDeletion() {
            _state.value = _state.value.copy(pendingUserDeletion = null)
        }

        fun runAsUser(
            username: String,
            nestedCommand: String,
        ) = buildAndExecute {
            BouncerServCommands.userRun(username, BouncerServCommand(nestedCommand))
        }

        fun serverStatus() = execute(BouncerServCommands.serverStatus())

        fun sendServerNotice(message: String) = execute(BouncerServCommands.serverNotice(message))

        fun setServerDebug(enabled: Boolean) = execute(BouncerServCommands.serverDebug(enabled))

        fun submitConsole(raw: String) {
            val command =
                runCatching { BouncerServCommand(raw) }.getOrElse {
                    _state.value = _state.value.copy(error = it.message?.let { message -> SettingsMessage.Raw(message) }, notice = null)
                    return
                }
            execute(command)
        }

        private fun execute(
            command: BouncerServCommand,
            refreshNetworks: Boolean = false,
        ) = executeWithResult(command, refreshNetworks) {}

        private fun buildAndExecute(
            refreshNetworks: Boolean = false,
            build: () -> BouncerServCommand,
        ) {
            val command =
                runCatching(build).getOrElse {
                    _state.value = _state.value.copy(error = it.message?.let { message -> SettingsMessage.Raw(message) }, notice = null)
                    return
                }
            execute(command, refreshNetworks)
        }

        private fun executeWithResult(
            command: BouncerServCommand,
            refreshNetworks: Boolean = false,
            onResult: suspend (BouncerServResult) -> Unit,
        ) {
            if (_state.value.commandBusy) return
            viewModelScope.launch {
                _state.value = _state.value.copy(commandBusy = true, notice = null, error = null)
                val result = bouncerServ.execute(rootNetworkId, command)
                onResult(result)
                val failed = result !is BouncerServResult.Success
                val summary = result.safeSummary()
                _state.value =
                    _state.value.copy(
                        commandBusy = false,
                        notice = summary.takeUnless { failed },
                        error = summary.takeIf { failed },
                    )
                if (refreshNetworks && result is BouncerServResult.Success) refreshInline()
                if (result.indicatesCapabilityDrift()) probeInline()
            }
        }

        private suspend fun probeInline() {
            if (_state.value.probing || _state.value.rootState !is IrcClientState.Ready) return
            val client = connectionManager.clientFor(rootNetworkId)
            _state.value = _state.value.copy(probing = true)
            val capabilities = bouncerServ.probe(rootNetworkId)
            if (_state.value.rootState is IrcClientState.Ready && connectionManager.clientFor(rootNetworkId) === client) {
                _state.update {
                    it.copy(
                        probing = false,
                        capabilities = capabilities,
                        pendingUserDeletion = it.pendingUserDeletion.takeIf { capabilities.administrator && capabilities.supports("user delete") },
                    )
                }
            }
        }

        private suspend fun refreshInline(showLoading: Boolean = false) {
            val generation = ++listingGeneration
            _state.update {
                if (showLoading) it.copy(loading = true, listingLoaded = false, error = null) else it.copy(listingLoaded = false)
            }
            val client = connectionManager.clientFor(rootNetworkId)
            val listing =
                if (client == null) {
                    emptyList()
                } else {
                    try {
                        client.bouncerListNetworks()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (listingGeneration == generation) {
                            _state.update { it.copy(loading = false, listingFailed = true, error = error.message?.let { message -> SettingsMessage.Raw(message) }) }
                        }
                        return
                    }
                }
            val children = networkRepository.childrenOf(rootNetworkId)
            var rows = mergeBouncerRows(listing, children, listingToken = client)
            val root = _state.value.root
            if (autoImportPending && rows.isNotEmpty() && root != null) {
                autoImportPending = false
                missingBouncerChildren(root, rows, children).forEach { networkRepository.addNetwork(it) }
                rows = mergeBouncerRows(listing, networkRepository.childrenOf(rootNetworkId), listingToken = client)
            }
            if (listingGeneration != generation) return
            if (client != null && (connectionManager.clientFor(rootNetworkId) !== client || client.state.value !is IrcClientState.Ready)) {
                _state.update { it.copy(loading = false, listingFailed = true, error = SettingsMessage.Resource(R.string.bouncer_listing_changed)) }
                return
            }
            _state.value =
                _state.value.copy(
                    loading = false,
                    listingLoaded = client != null,
                    listingFailed = false,
                    rows = rows,
                )
        }
    }

private fun BouncerServResult.indicatesCapabilityDrift(): Boolean {
    val replies =
        when (this) {
            is BouncerServResult.Success -> replies
            is BouncerServResult.Timeout -> replies
            else -> emptyList()
        }
    return replies.any { reply ->
        val lower = reply.lowercase()
        "command not found" in lower || "permission" in lower || "must be an admin" in lower
    }
}
