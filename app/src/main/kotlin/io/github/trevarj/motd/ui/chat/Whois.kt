package io.github.trevarj.motd.ui.chat

import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.NetworkDao
import io.github.trevarj.motd.data.db.NetworkIdentityDao
import io.github.trevarj.motd.data.db.NetworkIdentityEntity
import io.github.trevarj.motd.data.db.UserEntity
import io.github.trevarj.motd.data.notes.NickNoteKey
import io.github.trevarj.motd.data.notes.NickNoteKind
import io.github.trevarj.motd.data.prefs.FoolAccountStore
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.isFoolAccountName
import io.github.trevarj.motd.data.repo.NetworkIgnoreRepository
import io.github.trevarj.motd.data.repo.hasExactNickIgnore
import io.github.trevarj.motd.data.repo.isExactIgnoreNick
import io.github.trevarj.motd.dickord.isDickordRelayNick
import io.github.trevarj.motd.irc.client.IrcClient
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.service.ConnectionManager
import io.github.trevarj.motd.service.PresenceState
import io.github.trevarj.motd.ui.settings.FoolPreferencesEditor
import io.github.trevarj.motd.ui.settings.foolEditorPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Parsed WHOIS details for the nick sheet. Every field is optional because a server
 * may omit any numeric; the sheet renders only the lines it has.
 */
data class WhoisInfo(
    val nick: String,
    val username: String? = null,
    val host: String? = null,
    val realname: String? = null,
    val server: String? = null,
    val serverInfo: String? = null,
    val account: String? = null,
    val channels: List<String> = emptyList(),
    val idleSecs: Long? = null,
    val signonEpochSecs: Long? = null,
    val awayMessage: String? = null,
    val away: Boolean? = null,
    val isBot: Boolean? = null,
)

/** Nick-sheet state: the target nick plus its WHOIS details once they land. */
data class NickSheetState(
    val nick: String,
    val cached: UserEntity? = null,
    val whois: WhoisInfo? = null,
    val presence: PresenceState? = null,
    val ignore: NickIgnoreState? = null,
    val fool: NickFoolState? = null,
    val aliases: List<String> = emptyList(),
) {
    val details: WhoisInfo? get() = mergeUserDetails(nick, cached, whois)
}

sealed interface NickFoolTarget {
    val name: String

    data class Nickname(
        override val name: String,
        val rules: IrcIdentityRules,
    ) : NickFoolTarget

    data class Account(
        override val name: String,
        val networkId: Long,
    ) : NickFoolTarget
}

class NickFoolState internal constructor(
    val target: NickFoolTarget,
    val preferences: FoolPreferences?,
    val globalMode: FoolsMode,
    val networkName: String? = null,
    val saving: Boolean = false,
    val editing: Boolean = false,
)

class NickIgnoreState internal constructor(
    val ignored: Boolean,
    val saving: Boolean = false,
    val failed: Boolean = false,
)

internal fun isPrivateNoteNick(
    nick: String,
    rules: IrcIdentityRules,
): Boolean = isExactIgnoreNick(nick, rules) && !isDickordRelayNick(nick)

internal class NickSheetController(
    private val scope: CoroutineScope,
    private val connectionManager: ConnectionManager,
    private val identities: NetworkIdentityDao,
    private val networks: NetworkDao,
    private val ignores: NetworkIgnoreRepository,
    private val settingsRepository: SettingsRepository,
    private val foolAccounts: FoolAccountStore,
    private val currentRoom: () -> BufferEntity?,
) {
    private val connections = connectionManager.connectionStates
    private val editor = FoolPreferencesEditor(settingsRepository)
    private val _state = MutableStateFlow<NickSheetState?>(null)
    val state = _state.asStateFlow()
    private var session: Session? = null
    private var observation: Job? = null

    fun open(
        nick: String,
        loadIrcDetails: Boolean = true,
    ): Session {
        dismiss()
        val opened = Session(nick, currentRoom(), loadIrcDetails)
        session = opened
        _state.value = NickSheetState(nick)
        observation =
            scope.launch {
                if (opened.client != null) launch { opened.loadWhois() }
                opened.observeProfile()
            }
        return opened
    }

    fun dismiss() {
        observation?.cancel()
        observation = null
        session = null
        _state.value = null
    }

    fun setIgnored(expected: NickIgnoreState) {
        session?.setIgnored(expected)
    }

    fun networkFor(expected: NickIgnoreState): Long? = session?.networkFor(expected)

    fun toggleFool(expected: NickFoolState) {
        session?.toggleFool(expected)
    }

    fun editFool(expected: NickFoolState) {
        session?.editFool(expected)
    }

    fun updateFoolPreferences(
        target: NickFoolTarget,
        transform: (FoolPreferences) -> FoolPreferences,
    ) {
        session?.updateFoolPreferences(target, transform)
    }

    suspend fun privateNoteTarget(expectedNick: String): NickNoteTarget? = session?.privateNoteTarget(expectedNick)

    fun moderationAccount(expectedNick: String): String? = session?.moderationAccount(expectedNick)

    internal inner class Session(
        private val nick: String,
        private val room: BufferEntity?,
        loadIrcDetails: Boolean,
    ) {
        private val ircIdentity = loadIrcDetails && !isDickordRelayNick(nick)
        val networkId = room?.networkId
        val client = if (ircIdentity) networkId?.let(connectionManager::clientFor) else null
        private val generation = client?.criticalEvents
        private val initialRules = client?.isupport?.identityRules
        private var foolPending = client != null && client.state.value is IrcClientState.Ready && client.hasCap("account-tag")
        private var accountTarget: NickFoolTarget.Account? = null
        private var accountRules: IrcIdentityRules? = null
        private var foolSaving = false
        private var settings: Settings? = null
        private var networkName: String? = null
        private var persisted: NetworkIdentityEntity? = null
        private var configuredNick: String? = null
        private var observedRules: IrcIdentityRules? = null
        private var saving = false
        private var failed = false

        fun update(transform: (NickSheetState) -> NickSheetState) {
            if (session === this) _state.value = _state.value?.let(transform)
        }

        private fun sessionIsCurrent(): Boolean {
            val current = currentRoom() ?: return false
            return session === this && room != null && current.id == room.id && current.networkId == networkId && current.membershipCycle == room.membershipCycle
        }

        suspend fun privateNoteTarget(expectedNick: String): NickNoteTarget? {
            val target = room ?: return null
            if (expectedNick != nick || !sessionIsCurrent()) return null
            val networkId = target.networkId
            val persisted = identities.byNetwork(networkId)
            if (!sessionIsCurrent()) return null

            val client = connectionManager.clientFor(networkId)
            val ready = client?.state?.value as? IrcClientState.Ready
            val initialRules = identityRules(ready, persisted)
            if (!isPrivateNoteNick(nick, initialRules)) return null

            val generation = client?.criticalEvents
            val lines =
                if (client != null && ready != null) {
                    try {
                        client.whois(nick)
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            currentCoroutineContext().ensureActive()
            if (!sessionIsCurrent()) return null

            val lastReady = connectionManager.clientFor(networkId)?.state?.value as? IrcClientState.Ready
            val latestIdentity =
                if (ready != null && (lastReady?.isupport?.get("CASEMAPPING") == null || lastReady.isupport["CHANTYPES"] == null)) {
                    identities.byNetwork(networkId)
                } else {
                    persisted
                }
            if (!sessionIsCurrent()) return null
            val currentClient = connectionManager.clientFor(networkId)
            val currentReady = currentClient?.state?.value as? IrcClientState.Ready
            val rules = identityRules(currentReady, latestIdentity)
            if (!isPrivateNoteNick(nick, rules)) return null
            val normalizedNick = rules.normalize(nick)
            if (
                client != null &&
                currentClient === client &&
                currentReady != null &&
                client.criticalEvents === generation &&
                initialRules.caseMapping == rules.caseMapping
            ) {
                val account = confirmedWhoisAccount(lines, normalizedNick, rules)
                if (account != null) return NickNoteTarget(NickNoteKey(networkId, NickNoteKind.ACCOUNT, account), account)
            }
            return NickNoteTarget(NickNoteKey(networkId, NickNoteKind.NICKNAME, normalizedNick), nick)
        }

        private fun connectionIsCurrent() =
            networkId != null && client != null && connectionManager.clientFor(networkId) === client &&
                client.criticalEvents === generation && client.state.value is IrcClientState.Ready &&
                client.isupport.identityRules.caseMapping == initialRules?.caseMapping

        suspend fun loadWhois() {
            val client = client ?: return
            val networkId = networkId ?: return
            if (!connectionIsCurrent()) {
                foolPending = false
                refreshFool()
                return
            }
            val ready = client.state.value as? IrcClientState.Ready ?: return
            val identity = if (ready.isupport["CASEMAPPING"] == null) identities.byNetwork(networkId) else null
            val rules = identityRules(ready, identity)
            if (!connectionIsCurrent()) return
            coroutineScope {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    client.awaitTermination()
                    accountTarget = null
                    accountRules = null
                    foolPending = false
                    update { it.copy(whois = null, aliases = emptyList()) }
                    refreshFool()
                }
                val live = connectionManager.nickAliases(networkId, nick, null)
                if (connectionIsCurrent()) update { it.copy(aliases = live) }
                val lines =
                    scope
                        .async {
                            if (!connectionIsCurrent()) return@async null
                            runCatching { client.whois(nick) }.getOrElse {
                                if (it is CancellationException) throw it
                                emptyList()
                            }
                        }.await() ?: return@coroutineScope
                if (!connectionIsCurrent()) return@coroutineScope
                val info = parseWhois(lines)
                if (info != null) update { it.copy(whois = info) }
                val account = confirmedWhoisAccount(lines, rules.normalize(nick), rules)
                if (foolPending) {
                    if (account != null && client.hasCap("account-tag") && isPrivateNoteNick(nick, rules)) {
                        accountTarget = NickFoolTarget.Account(account, networkId)
                        accountRules = rules
                    }
                    foolPending = false
                    refreshFool()
                }
                if (account == null) return@coroutineScope
                val aliases = connectionManager.nickAliases(networkId, nick, account)
                if (connectionIsCurrent()) update { it.copy(aliases = aliases) }
            }
        }

        private fun eligibleRules(ready: IrcClientState.Ready?): IrcIdentityRules? {
            val configured = configuredNick ?: return null
            val rules = identityRules(ready, persisted)
            val selfNick = ready?.nick?.takeIf { it.isNotBlank() } ?: persisted?.selfNick?.takeIf { it.isNotBlank() } ?: configured
            return rules.takeIf { isExactIgnoreNick(nick, it) && it.normalize(nick) != it.normalize(selfNick) }
        }

        suspend fun observeProfile() {
            val networkId = networkId ?: return
            combine(
                connections.map { it[networkId] as? IrcClientState.Ready }.distinctUntilChanged(),
                identities.observe(networkId),
                if (ircIdentity) networks.observeById(networkId) else flowOf(null),
                if (ircIdentity) ignores.observeIgnores(networkId) else flowOf(emptyList()),
                settingsRepository.settings,
            ) { ready, identity, configured, rows, current ->
                persisted = identity
                configuredNick = configured?.nick
                networkName = configured?.name
                settings = current
                refreshFool()
                eligibleRules(ready)?.let { it to hasExactNickIgnore(rows, nick, it) }
            }.distinctUntilChanged().collect { observation ->
                observedRules = observation?.first
                update { sheet -> sheet.copy(ignore = observation?.let { NickIgnoreState(it.second, saving, failed) }) }
            }
        }

        private fun currentRules(): IrcIdentityRules {
            val ready = client?.state?.value as? IrcClientState.Ready ?: networkId?.let { connections.value[it] as? IrcClientState.Ready }
            return identityRules(ready, persisted)
        }

        private fun accountIsCurrent(rules: IrcIdentityRules): Boolean = connectionIsCurrent() && client?.hasCap("account-tag") == true && accountRules?.caseMapping == rules.caseMapping

        fun moderationAccount(expectedNick: String): String? = accountTarget?.name?.takeIf { nick == expectedNick && sessionIsCurrent() && accountIsCurrent(currentRules()) }

        private fun refreshFool() {
            val current = settings ?: return
            if (foolPending || !sessionIsCurrent()) return
            val account = accountTarget
            val rules = currentRules()
            if (account != null && !accountIsCurrent(rules)) {
                update { it.copy(fool = null) }
                return
            }
            val accountPreferences = account?.let { current.foolAccounts[it.networkId]?.get(it.name) }
            val nickPreferences =
                if (accountPreferences == null) {
                    foolEditorPreferences(nick, current.foolsMode, current.fools, current.foolPreferences, rules)
                } else {
                    null
                }
            val selected = if (account != null && nickPreferences == null) account else NickFoolTarget.Nickname(nick, rules)
            val preferences = accountPreferences ?: nickPreferences
            update { sheet ->
                val previous = sheet.fool
                val target = previous?.target?.takeIf { it == selected } ?: selected
                val editing = previous?.editing == true && previous.target === target && preferences != null
                sheet.copy(fool = NickFoolState(target, preferences, current.foolsMode, networkName, foolSaving, editing))
            }
        }

        private fun valid(target: NickFoolTarget): Boolean {
            if (!sessionIsCurrent() || foolSaving || _state.value?.fool?.target !== target) return false
            val rules = currentRules()
            if (accountTarget != null) {
                if (!accountIsCurrent(rules)) return false
            } else if (ircIdentity && networkId != null) {
                val live = connectionManager.clientFor(networkId)
                if (live?.state?.value is IrcClientState.Ready && !connectionIsCurrent()) return false
            }
            return target !is NickFoolTarget.Nickname || target.rules == rules
        }

        fun toggleFool(expected: NickFoolState) {
            if (_state.value?.fool !== expected || expected.editing || !valid(expected.target)) return
            foolSaving = true
            refreshFool()
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val enabled = expected.preferences == null
                    when (val target = expected.target) {
                        is NickFoolTarget.Account -> foolAccounts.setFoolAccount(target.networkId, target.name, enabled)
                        is NickFoolTarget.Nickname -> settingsRepository.setFool(target.name, enabled, target.rules)
                    }
                } finally {
                    foolSaving = false
                    refreshFool()
                }
            }
        }

        fun editFool(expected: NickFoolState) {
            if (_state.value?.fool !== expected || expected.preferences == null || !valid(expected.target)) return
            update { it.copy(fool = NickFoolState(expected.target, expected.preferences, expected.globalMode, networkName, editing = true)) }
        }

        fun updateFoolPreferences(
            target: NickFoolTarget,
            transform: (FoolPreferences) -> FoolPreferences,
        ) {
            if (_state.value?.fool?.editing != true || !valid(target)) return
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                when (target) {
                    is NickFoolTarget.Account -> foolAccounts.updateFoolAccount(target.networkId, target.name, transform)
                    is NickFoolTarget.Nickname -> editor.update(target.name, target.rules, transform)
                }
            }
        }

        fun networkFor(expected: NickIgnoreState): Long? {
            val target = room ?: return null
            val current = currentRoom() ?: return null
            if (session !== this || current.id != target.id || current.networkId != target.networkId || _state.value?.ignore !== expected) return null
            val liveRules = eligibleRules(connections.value[current.networkId] as? IrcClientState.Ready)
            return current.networkId.takeIf { liveRules != null && liveRules == observedRules }
        }

        fun setIgnored(expected: NickIgnoreState) {
            val networkId = networkFor(expected) ?: return
            val rules = observedRules ?: return
            if (saving) return
            saving = true
            failed = false
            update { it.copy(ignore = NickIgnoreState(expected.ignored, saving = true)) }
            scope.launch {
                val result = ignores.setExactNickIgnored(networkId, nick, rules, ignored = !expected.ignored)
                val error = result.exceptionOrNull()
                if (error is CancellationException) throw error
                saving = false
                failed = result.isFailure
                update { sheet -> sheet.copy(ignore = sheet.ignore?.let { NickIgnoreState(it.ignored, failed = failed) }) }
            }
        }
    }
}

private fun identityRules(
    ready: IrcClientState.Ready?,
    persisted: NetworkIdentityEntity?,
): IrcIdentityRules =
    IrcIdentityRules.from(
        ready?.isupport?.get("CASEMAPPING")
            ?: persisted?.caseMapping.takeUnless { ready?.removedIsupport?.contains("CASEMAPPING") == true },
        ready?.isupport?.get("CHANTYPES")
            ?: persisted?.chanTypes.takeUnless { ready?.removedIsupport?.contains("CHANTYPES") == true },
    )

private fun confirmedWhoisAccount(
    lines: List<IrcMessage>,
    normalizedNick: String,
    rules: IrcIdentityRules,
): String? {
    var ended = false
    var account: String? = null
    for (line in lines) {
        if (line.command == "FAIL" || (line.command.length == 3 && line.command.first() in '4'..'5')) return null
        if (line.params.getOrNull(1)?.let(rules::normalize) != normalizedNick) continue
        when (line.command) {
            "318" -> ended = true
            "330" -> if (!ended) account = line.params.getOrNull(2)
        }
    }
    return account?.takeIf { ended && isFoolAccountName(it) }
}

/** WHOIS is the fresher overlay; cached WHOX/NAMES data fills fields it did not return. */
fun mergeUserDetails(
    nick: String,
    cached: UserEntity?,
    whois: WhoisInfo?,
): WhoisInfo? {
    if (cached == null) return whois
    val cachedHost = cached.hostmask?.substringAfter('@', missingDelimiterValue = "")?.ifBlank { null }
    return (whois ?: WhoisInfo(nick)).copy(
        username = whois?.username ?: cached.username,
        host = whois?.host ?: cachedHost,
        realname = whois?.realname ?: cached.realname,
        account = whois?.account ?: cached.account,
        away = whois?.away ?: cached.away,
    )
}

/**
 * Fold WHOIS numerics from a labeled response into a [WhoisInfo]. Recognized numerics:
 *
 * - `311` RPL_WHOISUSER: params = [me, nick, user, host, "*", realname]
 * - `312` RPL_WHOISSERVER: params = [me, nick, server, serverInfo]
 * - `301` RPL_AWAY: params = [me, nick, awayMessage]
 * - `317` RPL_WHOISIDLE: params = [me, nick, idleSecs, (signon), ...]
 * - `319` RPL_WHOISCHANNELS: params = [me, nick, channelList]
 * - `330` RPL_WHOISACCOUNT: params = [me, nick, account, "is logged in as"]
 *
 * Returns null when neither a `311` nor a `318` (end-of-WHOIS) is present, i.e. the response does
 * not describe a real WHOIS.
 */
fun parseWhois(lines: List<IrcMessage>): WhoisInfo? {
    val has311 = lines.any { it.command == "311" }
    val has318 = lines.any { it.command == "318" }
    if (!has311 && !has318) return null

    // Nick comes from the 311/318 second param; fall back to any WHOIS numeric's nick param.
    val nick =
        lines.firstNotNullOfOrNull { it.params.getOrNull(1)?.takeIf { n -> n.isNotEmpty() } }
            ?: return null

    var info = WhoisInfo(nick = nick)
    for (msg in lines) {
        val p = msg.params
        when (msg.command) {
            "311" -> {
                info =
                    info.copy(
                        username = p.getOrNull(2),
                        host = p.getOrNull(3),
                        realname = p.getOrNull(5),
                    )
            }

            "312" -> {
                info = info.copy(server = p.getOrNull(2), serverInfo = p.getOrNull(3))
            }

            "301" -> {
                info = info.copy(awayMessage = p.getOrNull(2), away = true)
            }

            "317" -> {
                info =
                    info.copy(
                        idleSecs = p.getOrNull(2)?.toLongOrNull(),
                        signonEpochSecs = p.getOrNull(3)?.toLongOrNull(),
                    )
            }

            "319" -> {
                info =
                    info.copy(
                        channels =
                            p
                                .getOrNull(2)
                                ?.trim()
                                ?.split(' ')
                                ?.filter { it.isNotEmpty() }
                                .orEmpty(),
                    )
            }

            "330" -> {
                info = info.copy(account = p.getOrNull(2))
            }

            "335" -> {
                if (p.size >= 3) info = info.copy(isBot = true)
            }
        }
    }
    return info
}
