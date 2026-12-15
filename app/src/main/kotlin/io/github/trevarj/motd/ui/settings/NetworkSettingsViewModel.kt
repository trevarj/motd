package io.github.trevarj.motd.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.trevarj.motd.attachment.normalizeTrustedFileHost
import io.github.trevarj.motd.avatar.AvatarController
import io.github.trevarj.motd.avatar.AvatarPrefs
import io.github.trevarj.motd.avatar.SelfAvatarSetting
import io.github.trevarj.motd.avatar.validateAvatarUrl
import io.github.trevarj.motd.bouncer.ZncLoginForm
import io.github.trevarj.motd.bouncer.parseZncLogin
import io.github.trevarj.motd.data.db.HistoryPruneDao
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ObfsMode
import io.github.trevarj.motd.data.prefs.BouncerKindPrefs
import io.github.trevarj.motd.data.prefs.HistorySyncDepth
import io.github.trevarj.motd.data.prefs.NoopBouncerKindPrefs
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.data.sync.HistorySyncOutcome
import io.github.trevarj.motd.data.sync.HistoryWindowFetcher
import io.github.trevarj.motd.data.sync.estimateWindowFetch
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.obfs.VlessLink
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.ui.onboarding.AuthForm
import io.github.trevarj.motd.ui.onboarding.ServerForm
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class NetworkSettingsUiState(
    val loaded: Boolean = false,
    val entity: NetworkEntity? = null,
    /** Messages from this network held on the device; null until counted. */
    val storedMessages: Long? = null,
    /** Rough rows a manual fetch would add per window; null value = no estimate for that window. */
    val syncEstimates: Map<HistorySyncDepth, Long?> = emptyMap(),
    /** A manual fetch for this network is in flight. */
    val historySyncRunning: Boolean = false,
    // User-facing display name (alias). Editable so a bouncer root need not show its raw host/IP.
    val displayName: String = "",
    // Opt-in IRC-over-WebSocket URL; blank = default TCP/TLS transport.
    val wsUrl: String = "",
    /** Exact file-host authority that may receive this selected network's HTTP credentials. */
    val trustedFileHost: String = "",
    val onConnectCommands: String = "",
    // Opt-in obfuscation/proxy. NONE = direct; SOCKS5/REALITY reveal host/port;
    // TOR pins Orbot's 127.0.0.1:9050. Port kept as a string for text-field editing.
    val obfsMode: ObfsMode = ObfsMode.NONE,
    val proxyHost: String = "",
    val proxyPort: String = "",
    val obfsLink: String = "",
    val server: ServerForm = ServerForm(),
    val auth: AuthForm = AuthForm(),
    val initialAwayMessage: String = "",
    val isZnc: Boolean = false,
    val zncLogin: ZncLoginForm = ZncLoginForm(),
    // Round 5: live status + autoConnect editing.
    val connState: IrcClientState = IrcClientState.Disconnected,
    val autoConnect: Boolean = true,
    val autoRegainPreferredNick: Boolean = false,
    val routePrivateNoticesToServer: Boolean = false,
    val parentName: String? = null, // root name for a BOUNCER_CHILD's "Managed by" row
    /** A bouncer transport/login change can invalidate all locally imported child mirrors. */
    val pendingBouncerIdentityChange: BouncerIdentityChange? = null,
    val selfAvatar: SelfAvatarSetting? = null,
    val avatarPublishingAvailable: Boolean = false,
    val avatarSaving: Boolean = false,
    val avatarSaveFailed: Boolean = false,
) {
    val vlessLinkError: String?
        get() = if (obfsMode == ObfsMode.EMBEDDED_REALITY) vlessLinkValidationError(obfsLink) else null
    internal val hasFlagChanges: Boolean get() {
        val current = entity ?: return false
        return autoRegainPreferredNick != current.autoRegainPreferredNick || routePrivateNoticesToServer != current.routePrivateNoticesToServer
    }
    val hasUnsavedChanges: Boolean get() = hasFlagChanges || hasNetworkFormChanges
    internal val hasNetworkFormChanges: Boolean get() {
        val current = entity ?: return false
        return (displayName.isNotBlank() && displayName.trim() != current.name.trim()) ||
            wsUrl.trim().ifBlank { null } != current.wsUrl?.trim()?.ifBlank { null } ||
            normalizeTrustedFileHost(trustedFileHost) != current.trustedFileHost ||
            onConnectCommands != current.onConnectCommands ||
            obfsMode != (current.obfsMode ?: ObfsMode.NONE) ||
            (
                obfsMode == ObfsMode.SOCKS5 && (
                    proxyHost.trim().ifBlank { null } != current.proxyHost?.trim()?.ifBlank { null } ||
                        proxyPort.toIntOrNull() != current.proxyPort
                )
            ) ||
            (
                obfsMode == ObfsMode.EMBEDDED_REALITY &&
                    obfsLink.trim().ifBlank { null } != current.obfsLink?.trim()?.ifBlank { null }
            ) ||
            server != current.toServerForm() ||
            initialAwayMessage.trim().ifBlank { null } != current.initialAwayMessage?.trim()?.ifBlank { null } ||
            hasAuthChanges(current) || autoConnect != current.autoConnect
    }

    internal fun hasAuthChanges(current: NetworkEntity): Boolean =
        if (isZnc) {
            zncLogin != parseZncLogin(current.saslUser.orEmpty(), current.saslPassword.orEmpty())
        } else {
            auth != current.toAuthForm()
        }

    val initialAwayValid: Boolean get() = initialAwayValidationError(initialAwayMessage) == null
    val trustedFileHostError: String?
        get() = if (trustedFileHost.isBlank() || normalizeTrustedFileHost(trustedFileHost) != null) null else "invalid"
    val isValid: Boolean get() =
        server.isValid && (if (isZnc) zncLogin.isValid else auth.isValid) &&
            vlessLinkError == null && initialAwayValid && trustedFileHostError == null
    val canSave: Boolean get() = if (hasNetworkFormChanges) isValid else hasFlagChanges
}

/** User-safe validation copy for the VLESS field; never echoes a potentially sensitive URI. */
internal fun vlessLinkValidationError(link: String): String? = VlessLink.parse(link).exceptionOrNull()?.message

internal fun initialAwayValidationError(message: String): String? {
    val trimmed = message.trim()
    if (trimmed.isEmpty()) return null
    return runCatching {
        IrcMessage(command = "AWAY", params = listOf(trimmed)).serialize()
        null
    }.getOrElse { "invalid" }
}

/** Details displayed before changing the endpoint/credentials a bouncer's child mirrors inherit. */
data class BouncerIdentityChange(
    val localMirrorCount: Int,
)

/**
 * Whether two bouncer-root rows address the same inherited child transport/login identity.
 *
 * This deliberately excludes display and IRC identity fields (nick/user/realname), the SASL
 * password, and proxy/VLESS configuration: those edits do not make existing local mirrors refer
 * to a different bouncer account. Host comparison follows DNS semantics and treats incidental
 * whitespace in optional text fields as non-semantic.
 */
internal fun bouncerIdentityChanged(
    before: NetworkEntity,
    after: NetworkEntity,
): Boolean =
    normalizeBouncerHost(before.host) != normalizeBouncerHost(after.host) ||
        before.port != after.port ||
        before.tls != after.tls ||
        before.wsUrl.normalizedOptional() != after.wsUrl.normalizedOptional() ||
        before.saslMechanism != after.saslMechanism ||
        before.saslUser.normalizedOptional() != after.saslUser.normalizedOptional() ||
        before.clientCertAlias.normalizedOptional() != after.clientCertAlias.normalizedOptional()

private fun normalizeBouncerHost(host: String): String = host.trim().trimEnd('.').lowercase()

private fun String?.normalizedOptional(): String? = this?.trim()?.ifBlank { null }

@HiltViewModel
class NetworkSettingsViewModel
    @Inject
    constructor(
        private val networkRepository: NetworkRepository,
        private val connectionManager: ConnectionManager,
        private val avatarPrefs: AvatarPrefs,
        private val avatarController: AvatarController,
        private val bouncerKindPrefs: BouncerKindPrefs = NoopBouncerKindPrefs,
        private val historyPruneDao: HistoryPruneDao? = null,
        private val windowFetcher: HistoryWindowFetcher? = null,
    ) : ViewModel() {
        private val _state = MutableStateFlow(NetworkSettingsUiState())
        val state: StateFlow<NetworkSettingsUiState> = _state.asStateFlow()

        private var networkId: Long = 0
        private var pendingBouncerUpdate: NetworkEntity? = null

        /** Outcomes of manual fetches for this network; the job itself lives in [HistoryWindowFetcher]. */
        val historySyncResults: Flow<HistorySyncOutcome> =
            (windowFetcher?.results ?: emptyFlow())
                .filter { (id, _) -> id == networkId }
                .map { (_, outcome) -> outcome }
                .onEach { refreshHistoryFigures() }

        /** Manual "fetch the last N days"; runs in the process scope so leaving this screen doesn't cancel it. */
        fun resyncHistory(depth: HistorySyncDepth) {
            windowFetcher?.fetch(networkId, depth.lookbackMs)
        }

        fun cancelResyncHistory() {
            windowFetcher?.cancel(networkId)
        }

        /** Stored-message count and per-window fetch estimates for the tools section and the sync sheet. */
        private fun refreshHistoryFigures() =
            viewModelScope.launch {
                val dao = historyPruneDao ?: return@launch
                val spans = dao.roomSpans(networkId)
                val now = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        storedMessages = dao.networkRows(networkId),
                        syncEstimates = HistorySyncDepth.entries.associateWith { depth -> estimateWindowFetch(spans, depth.lookbackMs?.let { ms -> now - ms }) },
                    )
                }
            }

        fun init(networkId: Long) {
            if (_state.value.loaded) return
            this.networkId = networkId
            refreshHistoryFigures()
            windowFetcher?.running?.let { running ->
                viewModelScope.launch { running.collect { ids -> _state.update { it.copy(historySyncRunning = networkId in ids) } } }
            }
            viewModelScope.launch {
                val n = networkRepository.networkById(networkId)
                val isZnc = networkId in bouncerKindPrefs.zncNetworkIds.first()
                val parentId = n?.takeIf { it.role == NetworkRole.BOUNCER_CHILD }?.parentId
                val parentName = parentId?.let { networkRepository.networkById(it)?.takeIf { parent -> parent.role == NetworkRole.BOUNCER_ROOT }?.name }
                _state.update { current ->
                    current.copy(
                        loaded = true,
                        entity = n,
                        displayName = n?.name.orEmpty(),
                        wsUrl = n?.wsUrl.orEmpty(),
                        trustedFileHost = n?.trustedFileHost.orEmpty(),
                        onConnectCommands = n?.onConnectCommands.orEmpty(),
                        obfsMode = n?.obfsMode ?: ObfsMode.NONE,
                        proxyHost = n?.proxyHost.orEmpty(),
                        proxyPort = n?.proxyPort?.toString().orEmpty(),
                        obfsLink = n?.obfsLink.orEmpty(),
                        server = n?.toServerForm() ?: ServerForm(),
                        auth = n?.toAuthForm() ?: AuthForm(),
                        initialAwayMessage = n?.initialAwayMessage.orEmpty(),
                        isZnc = isZnc,
                        zncLogin =
                            n?.takeIf { isZnc }?.let {
                                parseZncLogin(it.saslUser.orEmpty(), it.saslPassword.orEmpty())
                            } ?: ZncLoginForm(),
                        autoConnect = n?.autoConnect ?: true,
                        autoRegainPreferredNick = n?.autoRegainPreferredNick ?: false,
                        routePrivateNoticesToServer = n?.routePrivateNoticesToServer ?: false,
                        parentName = parentName,
                    )
                }
                if (parentId != null) {
                    networkRepository
                        .observeNetworks()
                        .map { rows -> rows.firstOrNull { it.id == parentId && it.role == NetworkRole.BOUNCER_ROOT }?.name }
                        .distinctUntilChanged()
                        .collect { name -> _state.update { it.copy(parentName = name) } }
                }
            }
            // Mirror this network's live connection state into the status header.
            viewModelScope.launch {
                connectionManager.connectionStates.collect { states ->
                    _state.value =
                        _state.value.copy(
                            connState = states[networkId] ?: IrcClientState.Disconnected,
                            avatarPublishingAvailable = avatarController.publishingAvailable(networkId),
                        )
                }
            }
            viewModelScope.launch {
                avatarPrefs.selfSetting(networkId).collect { setting ->
                    _state.update { it.copy(selfAvatar = setting) }
                }
            }
        }

        fun editServer(server: ServerForm) {
            _state.value = _state.value.copy(server = server)
        }

        fun editAuth(auth: AuthForm) {
            _state.value = _state.value.copy(auth = auth)
        }

        fun editZncLogin(login: ZncLoginForm) {
            _state.value = _state.value.copy(zncLogin = login)
        }

        fun editDisplayName(name: String) {
            _state.value = _state.value.copy(displayName = name)
        }

        fun editWsUrl(url: String) {
            _state.value = _state.value.copy(wsUrl = url)
        }

        fun editTrustedFileHost(host: String) {
            _state.value = _state.value.copy(trustedFileHost = host)
        }

        fun editOnConnectCommands(commands: String) {
            _state.value = _state.value.copy(onConnectCommands = commands)
        }

        fun editInitialAwayMessage(message: String) {
            _state.value = _state.value.copy(initialAwayMessage = message)
        }

        fun editObfsMode(mode: ObfsMode) {
            _state.value = _state.value.copy(obfsMode = mode)
        }

        fun editProxyHost(host: String) {
            _state.value = _state.value.copy(proxyHost = host)
        }

        fun editProxyPort(port: String) {
            _state.value = _state.value.copy(proxyPort = port.filter(Char::isDigit))
        }

        fun editObfsLink(link: String) {
            _state.value = _state.value.copy(obfsLink = link)
        }

        /** "Route via Tor (Orbot)" shortcut: pin SOCKS5 at 127.0.0.1:9050. */
        fun useTorShortcut() {
            _state.value =
                _state.value.copy(
                    obfsMode = ObfsMode.TOR,
                    proxyHost = "127.0.0.1",
                    proxyPort = "9050",
                )
        }

        fun connect() = viewModelScope.launch { connectionManager.connect(networkId) }

        fun disconnect() = viewModelScope.launch { connectionManager.disconnect(networkId) }

        /** Auto-connect is staged with the rest of the form so the labeled Save action is coherent. */
        fun setAutoConnect(enabled: Boolean) {
            _state.value = _state.value.copy(autoConnect = enabled)
        }

        fun setAutoRegainPreferredNick(enabled: Boolean) {
            _state.value = _state.value.copy(autoRegainPreferredNick = enabled)
        }

        fun setRoutePrivateNoticesToServer(enabled: Boolean) {
            _state.value = _state.value.copy(routePrivateNoticesToServer = enabled)
        }

        fun saveAvatar(url: String?) =
            updateAvatar {
                if (url != null && validateAvatarUrl(url) == null) false else avatarController.setSelfAvatar(networkId, url)
            }

        fun stopManagingAvatar() =
            updateAvatar {
                avatarController.stopManagingSelfAvatar(networkId)
                true
            }

        private fun updateAvatar(save: suspend () -> Boolean) =
            viewModelScope.launch {
                val current = _state.value
                if (current.entity == null || current.selfAvatar == null || current.avatarSaving) return@launch
                _state.update { it.copy(avatarSaving = true, avatarSaveFailed = false) }
                try {
                    if (!save()) _state.update { it.copy(avatarSaveFailed = true) }
                } catch (_: IOException) {
                    _state.update { it.copy(avatarSaveFailed = true) }
                } finally {
                    _state.update { it.copy(avatarSaving = false) }
                }
            }

        fun openServerBuffer(onOpen: (Long) -> Unit) =
            viewModelScope.launch {
                onOpen(connectionManager.ensureServerBuffer(networkId))
            }

        fun save(onDone: () -> Unit) =
            viewModelScope.launch {
                val state = _state.value
                val current = state.entity ?: return@launch
                if (!state.hasNetworkFormChanges) {
                    if (state.hasFlagChanges) {
                        networkRepository.updateNetworkFlags(
                            current.id,
                            autoRegainPreferredNick = state.autoRegainPreferredNick.takeIf { it != current.autoRegainPreferredNick },
                            routePrivateNoticesToServer = state.routePrivateNoticesToServer.takeIf { it != current.routePrivateNoticesToServer },
                        )
                    }
                    onDone()
                    return@launch
                }
                val updated = updatedNetwork(current)
                val children =
                    if (current.role == NetworkRole.BOUNCER_ROOT && bouncerIdentityChanged(current, updated)) {
                        networkRepository.childrenOf(current.id)
                    } else {
                        emptyList()
                    }
                if (children.isNotEmpty()) {
                    pendingBouncerUpdate = updated
                    _state.value =
                        _state.value.copy(
                            pendingBouncerIdentityChange = BouncerIdentityChange(children.size),
                        )
                } else {
                    networkRepository.updateNetwork(updated)
                    onDone()
                }
            }

        /** Keep child mirrors only when the user explicitly accepts their inherited identity change. */
        fun keepLocalMirrors(onDone: () -> Unit) =
            resolveBouncerIdentityChange(
                removeLocalMirrors = false,
                onDone = onDone,
            )

        /** Remove only local child mirrors/history; this never deletes bouncer-side networks. */
        fun removeLocalMirrors(onDone: () -> Unit) =
            resolveBouncerIdentityChange(
                removeLocalMirrors = true,
                onDone = onDone,
            )

        fun cancelBouncerIdentityChange() {
            pendingBouncerUpdate = null
            _state.value = _state.value.copy(pendingBouncerIdentityChange = null)
        }

        private fun resolveBouncerIdentityChange(
            removeLocalMirrors: Boolean,
            onDone: () -> Unit,
        ) = viewModelScope.launch {
            val updated = pendingBouncerUpdate ?: return@launch
            // Write the root first. Deleting a local child cascades only through its local Room
            // rows; it does not issue a bouncer-side network deletion command.
            networkRepository.updateNetwork(updated)
            if (removeLocalMirrors) {
                networkRepository.childrenOf(updated.id).forEach { child ->
                    connectionManager.disconnect(child.id)
                    avatarController.clearNetworkState(child.id)
                    networkRepository.deleteNetwork(child.id)
                }
            }
            pendingBouncerUpdate = null
            _state.value =
                _state.value.copy(
                    entity = updated,
                    pendingBouncerIdentityChange = null,
                )
            onDone()
        }

        private fun updatedNetwork(current: NetworkEntity): NetworkEntity {
            val state = _state.value
            val server =
                if (state.isZnc) {
                    state.server.copy(username = state.zncLogin.username.trim(), realname = state.server.nick.trim())
                } else {
                    state.server
                }
            val auth = if (state.isZnc) state.zncLogin.toAuthForm() else state.auth
            val keepImportState =
                !state.hasAuthChanges(current) &&
                    state.obfsLink.trim() == current.obfsLink.orEmpty().trim() &&
                    (current.obfsLink.isNullOrBlank() || state.obfsMode == current.obfsMode)
            return buildNetworkEntity(
                server = server,
                auth = auth,
                role = current.role,
                id = current.id,
                // A blank alias falls back to the existing name (never persist an empty display name).
                name =
                    _state.value.displayName
                        .trim()
                        .ifBlank { current.name },
                parentId = current.parentId,
                bouncerNetId = current.bouncerNetId,
                // Blank clears the WSS override, reverting to the default TCP/TLS transport.
                wsUrl =
                    _state.value.wsUrl
                        .trim()
                        .ifBlank { null },
                // Obfuscation/proxy.
                obfsMode = _state.value.obfsMode,
                proxyHost = _state.value.proxyHost,
                proxyPort = _state.value.proxyPort.toIntOrNull(),
                obfsLink = _state.value.obfsLink,
                // Persist the current autoConnect value alongside the form fields.
            ).copy(
                autoConnect = _state.value.autoConnect,
                pendingCredentialRequirements = current.pendingCredentialRequirements.takeIf { keepImportState },
                restoreAutoConnect = keepImportState && current.restoreAutoConnect,
                autoRegainPreferredNick = state.autoRegainPreferredNick,
                routePrivateNoticesToServer = state.routePrivateNoticesToServer,
                trustedFileHost = normalizeTrustedFileHost(_state.value.trustedFileHost),
                onConnectCommands = state.onConnectCommands,
                initialAwayMessage =
                    _state.value.initialAwayMessage
                        .trim()
                        .ifBlank { null },
            )
        }

        fun delete(onDone: () -> Unit) =
            viewModelScope.launch {
                _state.value.entity?.let { network ->
                    // A root owns local bouncer mirrors outside Room's foreign-key graph. Stop children
                    // before the root, then clear every local identity before the repository atomically
                    // removes the whole tree and its buffers/history.
                    val localTree =
                        (
                            if (network.role == NetworkRole.BOUNCER_ROOT) {
                                networkRepository.childrenOf(network.id).sortedBy { it.id }
                            } else {
                                emptyList()
                            }
                        ) + network
                    localTree.forEach { connectionManager.disconnect(it.id) }
                    localTree.forEach { avatarController.clearNetworkState(it.id) }
                    networkRepository.deleteNetwork(network.id)
                }
                onDone()
            }
    }
